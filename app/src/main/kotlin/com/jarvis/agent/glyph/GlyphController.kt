package com.jarvis.agent.glyph

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import com.nothing.ketchum.Common
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphException
import com.nothing.ketchum.GlyphManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class GlyphStatus(val label: String) {
    UNSUPPORTED("Unsupported device (Nothing Phone 3a only)"),
    DISCONNECTED("Disconnected"),
    CONNECTING("Connecting to Glyph service…"),
    READY("Ready · DEVICE_24111"),
    AUTH_FAILED("Auth needed — enable Glyph debug mode"),
    ERROR("Glyph service error")
}

data class GlyphActionResult(
    val success: Boolean,
    val message: String,
    val pattern: String = "off",
    val brightness: Int? = null,
    val supported: Boolean = true
)

/**
 * Exclusive Nothing Phone (3a) / (3a) Pro Glyph Interface controller using the official
 * Nothing Glyph Developer Kit (Ketchum / GlyphManager, DEVICE_24111, 36 LED channels:
 * A_1..A_11 = 20..30, B_1..B_5 = 31..35, C_1..C_20 = 0..19).
 *
 * Gracefully reports unsupported on non-Nothing devices without crashing.
 */
class GlyphController private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val isSupportedDevice: Boolean = detectNothingPhone3a()
    val deviceSummary: String = "${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})"

    private val _status = MutableStateFlow(
        if (isSupportedDevice) GlyphStatus.DISCONNECTED else GlyphStatus.UNSUPPORTED
    )
    val status: StateFlow<GlyphStatus> = _status.asStateFlow()

    private val _activePattern = MutableStateFlow("off")
    val activePattern: StateFlow<String> = _activePattern.asStateFlow()

    private val _lastNote = MutableStateFlow("")
    val lastNote: StateFlow<String> = _lastNote.asStateFlow()

    private val lock = Any()
    private var glyphManager: GlyphManager? = null
    private var serviceConnected = false
    private var sessionOpen = false
    private var initialized = false
    private var animationJob: Job? = null

    @Volatile
    private var manualHoldActive = false

    private val callback = object : GlyphManager.Callback {
        override fun onServiceConnected(componentName: ComponentName?) {
            val gm = glyphManager ?: return
            serviceConnected = true
            try {
                val registered = runCatching { gm.register(Glyph.DEVICE_24111) }
                    .getOrElse { false } || runCatching { gm.register() }.getOrElse { false }
                if (!registered) {
                    _status.value = GlyphStatus.AUTH_FAILED
                    _lastNote.value = "Run: $ADB_DEBUG_COMMAND"
                    return
                }
                gm.openSession()
                sessionOpen = true
                _status.value = GlyphStatus.READY
                _lastNote.value = "Glyph Interface ready (36 channels)."
            } catch (e: GlyphException) {
                sessionOpen = false
                _status.value = GlyphStatus.ERROR
                _lastNote.value = e.message ?: "GlyphException while opening session."
            } catch (t: Throwable) {
                sessionOpen = false
                _status.value = GlyphStatus.ERROR
                _lastNote.value = t.message ?: "Unexpected Glyph initialization error."
            }
        }

        override fun onServiceDisconnected(componentName: ComponentName?) {
            serviceConnected = false
            sessionOpen = false
            cancelAnimation()
            _activePattern.value = "off"
            _status.value = if (isSupportedDevice) GlyphStatus.DISCONNECTED else GlyphStatus.UNSUPPORTED
        }
    }

    fun initialize() {
        if (!isSupportedDevice) {
            _status.value = GlyphStatus.UNSUPPORTED
            return
        }
        synchronized(lock) {
            if (initialized) return
            initialized = true
        }
        _status.value = GlyphStatus.CONNECTING
        try {
            val gm = GlyphManager.getInstance(appContext)
            glyphManager = gm
            gm.init(callback)
        } catch (t: Throwable) {
            _status.value = GlyphStatus.ERROR
            _lastNote.value = t.message ?: "Failed to bind Glyph service."
        }
    }

    fun ensureSessionOpen(): Boolean {
        if (!isSupportedDevice) return false
        val gm = glyphManager ?: return false
        if (!serviceConnected) return false
        if (sessionOpen) return true
        return try {
            gm.openSession()
            sessionOpen = true
            _status.value = GlyphStatus.READY
            true
        } catch (e: GlyphException) {
            _status.value = GlyphStatus.ERROR
            _lastNote.value = e.message ?: "Unable to open Glyph session."
            false
        } catch (_: Throwable) {
            false
        }
    }

    fun closeSession() {
        if (!isSupportedDevice) return
        cancelAnimation()
        val gm = glyphManager ?: return
        try {
            if (sessionOpen) {
                gm.turnOff()
                gm.closeSession()
            }
        } catch (_: Throwable) {
            // Safe teardown.
        } finally {
            sessionOpen = false
            _activePattern.value = "off"
            manualHoldActive = false
        }
    }

    fun release() {
        if (!isSupportedDevice) return
        closeSession()
        val gm = glyphManager
        glyphManager = null
        serviceConnected = false
        synchronized(lock) { initialized = false }
        try {
            gm?.unInit()
        } catch (_: Throwable) {
            // Safe teardown.
        }
        _status.value = GlyphStatus.DISCONNECTED
    }

    // ---- Reactive lifecycle hooks (ignored when a user manually holds torch/SOS/breathe/battery) ----

    fun onListeningStarted() {
        if (!isSupportedDevice || !ensureSessionOpen() || manualHoldActive) return
        startArcPulse(durationMs = 20_000L, isManual = false, label = "listening")
    }

    fun onThinkingStarted() {
        if (!isSupportedDevice || !ensureSessionOpen() || manualHoldActive) return
        startWave(maxLoops = 40, isManual = false, label = "thinking")
    }

    fun onSpeakingStarted() {
        if (!isSupportedDevice || !ensureSessionOpen() || manualHoldActive) return
        startSpeakingPulse()
    }

    fun onActionCompleted(success: Boolean) {
        if (!isSupportedDevice || !ensureSessionOpen() || manualHoldActive) return
        startDoubleBlink(brightnessPct = if (success) 85 else 100, isManual = false)
    }

    fun onIdle() {
        if (!isSupportedDevice || manualHoldActive) return
        cancelAnimation()
        val gm = glyphManager ?: return
        if (sessionOpen) {
            runCatching { gm.turnOff() }
        }
        _activePattern.value = "off"
    }

    // ---- Explicit user/tool commands ----

    fun setLightState(state: String, brightnessPercent: Int? = null): GlyphActionResult {
        val normalized = state.trim().lowercase()
        val pct = (brightnessPercent ?: if (normalized == "on") 100 else 85).coerceIn(1, 100)
        return when (normalized) {
            "on", "solid", "torch" -> setSolidLight(pct, label = if (pct <= 25) "dim" else "torch")
            "off" -> turnOff()
            "pulse" -> setPattern("arc_pulse")
            "progress" -> showBatteryOnGlyph()
            "sos" -> startSos()
            "blink", "flash" -> setPattern("double_blink")
            else -> GlyphActionResult(
                success = false,
                message = "Unknown Glyph state \"$state\". Use on, off, pulse, progress, sos, or blink.",
                supported = isSupportedDevice
            )
        }
    }

    fun setPattern(pattern: String): GlyphActionResult {
        val normalized = pattern.trim().lowercase()
        return when (normalized) {
            "arc_pulse", "pulse", "listening" -> {
                if (!checkReadyOrError("arc_pulse").success) return checkReadyOrError("arc_pulse")
                startArcPulse(durationMs = 60_000L, isManual = true, label = "arc_pulse")
                GlyphActionResult(true, "Glyph arc pulse active.", pattern = "arc_pulse")
            }
            "wave", "thinking", "chase" -> {
                if (!checkReadyOrError("wave").success) return checkReadyOrError("wave")
                startWave(maxLoops = 24, isManual = true, label = "wave")
                GlyphActionResult(true, "Glyph chasing wave active.", pattern = "wave")
            }
            "breathe", "breathing" -> {
                if (!checkReadyOrError("breathe").success) return checkReadyOrError("breathe")
                startBreathingLoop()
                GlyphActionResult(true, "Glyph breathing loop active.", pattern = "breathe")
            }
            "double_blink", "blink", "flash" -> {
                if (!checkReadyOrError("double_blink").success) return checkReadyOrError("double_blink")
                startDoubleBlink(brightnessPct = 100, isManual = false)
                GlyphActionResult(true, "Glyph double-blink triggered.", pattern = "double_blink")
            }
            "torch", "solid", "on" -> setSolidLight(100, label = "torch")
            "dim", "night", "night_light" -> setSolidLight(18, label = "dim")
            "sos" -> startSos()
            "off" -> turnOff()
            else -> GlyphActionResult(
                success = false,
                message = "Unknown Glyph pattern \"$pattern\". Use arc_pulse, wave, breathe, double_blink, torch, dim, sos, or off.",
                supported = isSupportedDevice
            )
        }
    }

    fun showBatteryOnGlyph(): GlyphActionResult {
        val batteryIntent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) {
            ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
        } else {
            val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        }
        return showProgress(pct, label = "battery")
    }

    fun showProgress(percent: Int, label: String = "progress"): GlyphActionResult {
        val check = checkReadyOrError(label)
        if (!check.success) return check
        val gm = glyphManager ?: return check
        val clamped = percent.coerceIn(0, 100)
        cancelAnimation()
        manualHoldActive = true

        return try {
            val frame = gm.glyphFrameBuilder
                .buildChannelC()
                .build()
            gm.displayProgress(frame, clamped, false)
            _activePattern.value = "$label ($clamped%)"
            GlyphActionResult(
                success = true,
                message = "Displayed $label at $clamped% on Nothing Phone (3a) Glyph bar.",
                pattern = label,
                brightness = clamped
            )
        } catch (e: GlyphException) {
            GlyphActionResult(false, "Glyph progress error: ${e.message}")
        } catch (t: Throwable) {
            GlyphActionResult(false, "Glyph progress failed: ${t.message}")
        }
    }

    fun turnOff(): GlyphActionResult {
        manualHoldActive = false
        cancelAnimation()
        if (!isSupportedDevice) return unsupportedResult("off")
        val gm = glyphManager ?: return GlyphActionResult(false, "Glyph service not connected yet.")
        return try {
            if (sessionOpen) gm.turnOff()
            _activePattern.value = "off"
            GlyphActionResult(true, "Glyph lights powered off.", pattern = "off", brightness = 0)
        } catch (t: Throwable) {
            GlyphActionResult(false, "Failed to turn off Glyph lights: ${t.message}")
        }
    }

    private fun setSolidLight(brightnessPercent: Int, label: String): GlyphActionResult {
        val check = checkReadyOrError(label)
        if (!check.success) return check
        val gm = glyphManager ?: return check
        val pct = brightnessPercent.coerceIn(1, 100)
        val pwm = ((MAX_LIGHT * pct) / 100f).roundToInt().coerceIn(1, MAX_LIGHT)
        cancelAnimation()
        manualHoldActive = true

        return try {
            val channels = IntArray(PHONE_3A_CHANNEL_COUNT) { pwm }
            gm.setFrameColors(channels)
            _activePattern.value = label
            GlyphActionResult(
                success = true,
                message = "Glyph $label set to $pct%.",
                pattern = label,
                brightness = pct
            )
        } catch (_: Throwable) {
            try {
                val frame = gm.glyphFrameBuilder
                    .buildChannelA()
                    .buildChannelB()
                    .buildChannelC()
                    .build()
                gm.toggle(frame)
                _activePattern.value = label
                GlyphActionResult(true, "Glyph $label enabled.", pattern = label, brightness = pct)
            } catch (e: Throwable) {
                GlyphActionResult(false, "Glyph solid light failed: ${e.message}")
            }
        }
    }

    private fun startArcPulse(durationMs: Long, isManual: Boolean, label: String) {
        val gm = glyphManager ?: return
        cancelAnimation()
        manualHoldActive = isManual
        _activePattern.value = label
        animationJob = scope.launch {
            val deadline = System.currentTimeMillis() + durationMs
            var phase = 0f
            while (isActive && System.currentTimeMillis() < deadline) {
                val wave = (0.5f + 0.5f * kotlin.math.sin(phase.toDouble()).toFloat())
                val aPwm = (MAX_LIGHT * (0.20f + 0.78f * wave)).roundToInt()
                val bPwm = (MAX_LIGHT * (0.12f + 0.60f * wave)).roundToInt()
                val cPwm = (MAX_LIGHT * (0.08f + 0.35f * wave)).roundToInt()
                val frame = IntArray(PHONE_3A_CHANNEL_COUNT)
                for (i in C_START..C_END) frame[i] = cPwm
                for (i in A_START..A_END) frame[i] = aPwm
                for (i in B_START..B_END) frame[i] = bPwm
                runCatching { gm.setFrameColors(frame) }
                phase += 0.28f
                delay(ANIM_FRAME_MS)
            }
            if (!isManual) {
                runCatching { gm.turnOff() }
                _activePattern.value = "off"
            }
        }
    }

    private fun startWave(maxLoops: Int, isManual: Boolean, label: String) {
        val gm = glyphManager ?: return
        cancelAnimation()
        manualHoldActive = isManual
        _activePattern.value = label
        animationJob = scope.launch {
            val totalPositions = (C_END - C_START + 1)
            for (loop in 0 until maxLoops) {
                if (!isActive) break
                for (head in 0 until totalPositions) {
                    if (!isActive) break
                    val frame = IntArray(PHONE_3A_CHANNEL_COUNT)
                    for (offset in 0..4) {
                        val idx = (head - offset + totalPositions) % totalPositions
                        val fade = 1f - offset * 0.2f
                        frame[C_START + idx] = (MAX_LIGHT * fade).roundToInt()
                    }
                    val aIdx = A_START + (head * (A_END - A_START + 1) / totalPositions)
                    if (aIdx in A_START..A_END) frame[aIdx] = (MAX_LIGHT * 0.75f).roundToInt()
                    runCatching { gm.setFrameColors(frame) }
                    delay(50L)
                }
            }
            if (isManual) {
                manualHoldActive = false
            }
            runCatching { gm.turnOff() }
            _activePattern.value = "off"
        }
    }

    private fun startSpeakingPulse() {
        val gm = glyphManager ?: return
        cancelAnimation()
        _activePattern.value = "speaking"
        animationJob = scope.launch {
            var step = 0
            while (isActive) {
                val frame = IntArray(PHONE_3A_CHANNEL_COUNT)
                val high = (step % 2 == 0)
                val cPwm = if (high) (MAX_LIGHT * 0.72f).roundToInt() else (MAX_LIGHT * 0.25f).roundToInt()
                val bPwm = if (high) (MAX_LIGHT * 0.90f).roundToInt() else (MAX_LIGHT * 0.35f).roundToInt()
                val aPwm = if (high) (MAX_LIGHT * 0.50f).roundToInt() else (MAX_LIGHT * 0.18f).roundToInt()
                val half = 10
                val spread = 3 + (step % 7)
                for (d in -spread..spread) {
                    val idx = half + d
                    if (idx in C_START..C_END) frame[idx] = cPwm
                }
                for (i in B_START..B_END) frame[i] = bPwm
                for (i in A_START..A_END) frame[i] = aPwm
                runCatching { gm.setFrameColors(frame) }
                step++
                delay(110L)
            }
        }
    }

    private fun startBreathingLoop() {
        val gm = glyphManager ?: return
        cancelAnimation()
        manualHoldActive = true
        _activePattern.value = "breathe"
        animationJob = scope.launch {
            runCatching {
                val frame = gm.glyphFrameBuilder
                    .buildChannelA()
                    .buildChannelB()
                    .buildChannelC()
                    .buildPeriod(2400)
                    .buildInterval(300)
                    .buildCycles(120)
                    .build()
                gm.animate(frame)
            }.onFailure {
                // Smooth fallback if animate() isn't accepted in a specific firmware build.
                startArcPulse(durationMs = 120_000L, isManual = true, label = "breathe")
            }
        }
    }

    private fun startSos(): GlyphActionResult {
        val check = checkReadyOrError("sos")
        if (!check.success) return check
        val gm = glyphManager ?: return check
        cancelAnimation()
        manualHoldActive = true
        _activePattern.value = "sos"

        val dotMs = 160L
        val dashMs = 460L
        val gapMs = 150L
        val sequence = listOf(
            dotMs, dotMs, dotMs,
            dashMs, dashMs, dashMs,
            dotMs, dotMs, dotMs
        )
        animationJob = scope.launch {
            val allOn = IntArray(PHONE_3A_CHANNEL_COUNT) { MAX_LIGHT }
            val allOff = IntArray(PHONE_3A_CHANNEL_COUNT)
            for (cycle in 0 until 4) {
                for (onMs in sequence) {
                    if (!isActive) break
                    runCatching { gm.setFrameColors(allOn) }
                    delay(onMs)
                    runCatching { gm.setFrameColors(allOff) }
                    delay(gapMs)
                }
                delay(650L)
            }
            manualHoldActive = false
            runCatching { gm.turnOff() }
            _activePattern.value = "off"
        }
        return GlyphActionResult(true, "Glyph SOS signal engaged.", pattern = "sos", brightness = 100)
    }

    private fun startDoubleBlink(brightnessPct: Int, isManual: Boolean) {
        val gm = glyphManager ?: return
        cancelAnimation()
        manualHoldActive = isManual
        _activePattern.value = "double_blink"
        val pwm = ((MAX_LIGHT * brightnessPct.coerceIn(1, 100)) / 100f).roundToInt()
        animationJob = scope.launch {
            val onFrame = IntArray(PHONE_3A_CHANNEL_COUNT) { pwm }
            val offFrame = IntArray(PHONE_3A_CHANNEL_COUNT)
            repeat(2) {
                if (!isActive) return@launch
                runCatching { gm.setFrameColors(onFrame) }
                delay(140L)
                runCatching { gm.setFrameColors(offFrame) }
                delay(120L)
            }
            _activePattern.value = "off"
        }
    }

    private fun cancelAnimation() {
        animationJob?.cancel()
        animationJob = null
    }

    private fun checkReadyOrError(pattern: String): GlyphActionResult {
        if (!isSupportedDevice) return unsupportedResult(pattern)
        if (_status.value == GlyphStatus.AUTH_FAILED) {
            return GlyphActionResult(
                success = false,
                message = "Nothing Glyph authorization required. Enable debug mode via ADB: $ADB_DEBUG_COMMAND",
                pattern = pattern,
                supported = true
            )
        }
        if (!ensureSessionOpen()) {
            initialize()
            return GlyphActionResult(
                success = false,
                message = "Glyph service is still connecting (${_status.value.label}). Try again in a moment.",
                pattern = pattern,
                supported = true
            )
        }
        return GlyphActionResult(true, "ok", pattern = pattern)
    }

    private fun unsupportedResult(pattern: String) = GlyphActionResult(
        success = false,
        message = "Glyph unsupported on this device (exclusive to Nothing Phone (3a) / (3a) Pro).",
        pattern = pattern,
        supported = false
    )

    private fun detectNothingPhone3a(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val isNothing = Build.MANUFACTURER.contains("Nothing", ignoreCase = true)
        if (!isNothing) return false
        val modelMatch = Build.MODEL.contains("A059", ignoreCase = true) ||
            Build.MODEL.contains("Phone (3a)", ignoreCase = true) ||
            Build.MODEL.contains("3a", ignoreCase = true)
        val sdkMatch = runCatching { Common.is24111() }.getOrElse { false }
        return modelMatch || sdkMatch
    }

    companion object {
        const val ADB_DEBUG_COMMAND =
            "adb shell settings put global nt_glyph_interface_debug_enable 1"

        private const val PHONE_3A_CHANNEL_COUNT = 36
        private const val C_START = 0
        private const val C_END = 19
        private const val A_START = 20
        private const val A_END = 30
        private const val B_START = 31
        private const val B_END = 35
        private const val MAX_LIGHT = 4000
        private const val ANIM_FRAME_MS = 55L

        @Volatile
        private var instance: GlyphController? = null

        fun getInstance(context: Context): GlyphController {
            return instance ?: synchronized(this) {
                instance ?: GlyphController(context.applicationContext).also { instance = it }
            }
        }
    }
}
