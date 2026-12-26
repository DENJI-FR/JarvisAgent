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
    private var glyphJob: Job? = null
    private var safetyTimeoutJob: Job? = null

    @Volatile
    private var lastVoiceActiveRefreshMs: Long = 0L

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
            stopAll(forceClearManual = true)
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
        stopAll(forceClearManual = true)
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
        stopAll(forceClearManual = true)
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

    // ---- Reactive lifecycle hooks (strictly gated by active voice state) ----

    @Volatile
    var preferredPulseStyle: String = "arc_pulse"

    @Volatile
    var reactiveGlyphEnabled: Boolean = true

    @Volatile
    var preferredVibe: String = "arc_ripple"

    private enum class VoiceGlyphMode { IDLE, LISTENING, SPEAKING }

    @Volatile
    private var activeVoiceMode: VoiceGlyphMode = VoiceGlyphMode.IDLE

    /**
     * Single-source-of-truth voice-state gate for Nothing Phone (3a) Glyph LEDs.
     * - [isSpeaking] == true -> cancels any prior loop, runs Speaking equalizer/bounce pattern.
     * - [isListening] == true -> cancels any prior loop, runs Listening pattern.
     * - Both false (silence) -> immediately calls [stopAll] to kill any active loop and turn LEDs off.
     * Armed with a 15-second safety timeout so orphaned states can never leave LEDs glowing.
     */
    fun syncWithVoiceState(isListening: Boolean, isSpeaking: Boolean) {
        if (!isSupportedDevice) return
        if (manualHoldActive) return

        synchronized(lock) {
            if (isSpeaking) {
                if (!reactiveGlyphEnabled || !ensureSessionOpen()) {
                    stopAllLocked(forceClearManual = false)
                    return
                }
                lastVoiceActiveRefreshMs = System.currentTimeMillis()
                if (activeVoiceMode == VoiceGlyphMode.SPEAKING && glyphJob?.isActive == true) {
                    return
                }
                activeVoiceMode = VoiceGlyphMode.SPEAKING
                cancelAnimationLocked()
                when {
                    preferredPulseStyle == "ultron_flash" -> startUltronFlash(durationMs = VOICE_SAFETY_TIMEOUT_MS, isManual = false)
                    preferredVibe == "comet_sweep" -> startCometSweep(maxLoops = 24, isManual = false)
                    preferredVibe == "arc_ripple" -> startSpeakingPulse()
                    else -> startEqualizerBounce(label = "speaking", isManual = false)
                }
                armSafetyTimeoutLocked()
            } else if (isListening) {
                if (!reactiveGlyphEnabled || !ensureSessionOpen()) {
                    stopAllLocked(forceClearManual = false)
                    return
                }
                lastVoiceActiveRefreshMs = System.currentTimeMillis()
                if (activeVoiceMode == VoiceGlyphMode.LISTENING && glyphJob?.isActive == true) {
                    return
                }
                activeVoiceMode = VoiceGlyphMode.LISTENING
                cancelAnimationLocked()
                when {
                    preferredPulseStyle == "ultron_flash" -> startUltronFlash(durationMs = VOICE_SAFETY_TIMEOUT_MS, isManual = false)
                    preferredVibe == "arc_ripple" -> startArcRipple(durationMs = VOICE_SAFETY_TIMEOUT_MS, isManual = false)
                    preferredVibe == "comet_sweep" -> startCometSweep(maxLoops = 20, isManual = false)
                    preferredVibe == "equalizer_bounce" -> startEqualizerBounce(label = "listening", isManual = false)
                    preferredPulseStyle == "wave" -> startCometSweep(maxLoops = 20, isManual = false)
                    preferredPulseStyle == "double_blink" -> startDoubleBlink(brightnessPct = 95, isManual = false)
                    else -> startArcPulse(durationMs = VOICE_SAFETY_TIMEOUT_MS, isManual = false, label = "listening")
                }
                armSafetyTimeoutLocked()
            } else {
                // Immediately cancel any active loop and clear every Glyph LED to 0 — no stray fade loop.
                stopAllLocked(forceClearManual = false)
            }
        }
    }

    /**
     * Immediately stops any active animation coroutine and safety timer, zeroes all 36 Glyph
     * zones, calls [GlyphManager.turnOff], and sets [activePattern] to "off".
     */
    fun stopAll(forceClearManual: Boolean = false) {
        synchronized(lock) {
            stopAllLocked(forceClearManual)
        }
    }

    private fun stopAllLocked(forceClearManual: Boolean) {
        activeVoiceMode = VoiceGlyphMode.IDLE
        if (forceClearManual) {
            manualHoldActive = false
        }
        cancelAnimationLocked()
        cancelSafetyTimeoutLocked()
        if (!forceClearManual && manualHoldActive) return
        clearHardwareFrame()
        _activePattern.value = "off"
    }

    private fun clearHardwareFrame() {
        val gm = glyphManager ?: return
        if (!sessionOpen) return
        runCatching { gm.setFrameColors(IntArray(PHONE_3A_CHANNEL_COUNT)) }
        runCatching { gm.turnOff() }
    }

    private fun armSafetyTimeoutLocked() {
        cancelSafetyTimeoutLocked()
        safetyTimeoutJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                val elapsed = System.currentTimeMillis() - lastVoiceActiveRefreshMs
                if (elapsed >= VOICE_SAFETY_TIMEOUT_MS) {
                    stopAll(forceClearManual = false)
                    break
                }
            }
        }
    }

    private fun cancelSafetyTimeoutLocked() {
        safetyTimeoutJob?.cancel()
        safetyTimeoutJob = null
    }

    fun onScreenOff(isVoiceActive: Boolean) {
        if (!isVoiceActive) {
            stopAll(forceClearManual = false)
        }
    }

    fun onListeningStarted() {
        syncWithVoiceState(isListening = true, isSpeaking = false)
    }

    fun onThinkingStarted() {
        if (!isSupportedDevice || !reactiveGlyphEnabled || !ensureSessionOpen() || manualHoldActive) return
        synchronized(lock) {
            activeVoiceMode = VoiceGlyphMode.IDLE
            lastVoiceActiveRefreshMs = System.currentTimeMillis()
            cancelAnimationLocked()
            when {
                preferredPulseStyle == "ultron_flash" -> startUltronFlash(durationMs = 12_000L, isManual = false)
                else -> startCometSweep(maxLoops = 24, isManual = false)
            }
            armSafetyTimeoutLocked()
        }
    }

    fun onSpeakingStarted() {
        syncWithVoiceState(isListening = false, isSpeaking = true)
    }

    fun onActionCompleted(success: Boolean) {
        if (!isSupportedDevice || !reactiveGlyphEnabled || !ensureSessionOpen() || manualHoldActive) return
        synchronized(lock) {
            activeVoiceMode = VoiceGlyphMode.IDLE
            lastVoiceActiveRefreshMs = System.currentTimeMillis()
            cancelAnimationLocked()
            startDoubleBlink(brightnessPct = if (success) 85 else 100, isManual = false)
            armSafetyTimeoutLocked()
        }
    }

    fun onIdle() {
        syncWithVoiceState(isListening = false, isSpeaking = false)
    }

    fun triggerBootSweep(): Boolean {
        if (!isSupportedDevice || !ensureSessionOpen()) return false
        startBootSweep()
        return true
    }

    /**
     * Brief subtle 3-beat amber-style warning pulse on the Nothing Phone (3a) Glyph strip
     * when the Thermal Watchdog detects rising battery temperature.
     */
    fun triggerThermalWarningPulse(): Boolean {
        if (!isSupportedDevice || !ensureSessionOpen() || manualHoldActive) return false
        synchronized(lock) {
            activeVoiceMode = VoiceGlyphMode.IDLE
            lastVoiceActiveRefreshMs = System.currentTimeMillis()
            cancelAnimationLocked()
            val gm = glyphManager ?: return false
            glyphJob = scope.launch {
                val frame = IntArray(PHONE_3A_CHANNEL_COUNT)
                for (i in B_START..B_END) frame[i] = (MAX_LIGHT * 0.65f).roundToInt()
                for (i in A_START..A_END) frame[i] = (MAX_LIGHT * 0.35f).roundToInt()
                val off = IntArray(PHONE_3A_CHANNEL_COUNT)
                repeat(3) {
                    if (!isActive) return@launch
                    runCatching { gm.setFrameColors(frame) }
                    delay(180L)
                    runCatching { gm.setFrameColors(off) }
                    delay(200L)
                }
                clearHardwareFrame()
                _activePattern.value = "off"
            }
            armSafetyTimeoutLocked()
        }
        return true
    }

    /**
     * Distinct high-priority rapid triple-double flash used when a VIP contact or repeat
     * caller breaks through Gaming Mode / Study Mode / DND.
     */
    fun triggerPriorityAlertFlash(): Boolean {
        if (!isSupportedDevice || !ensureSessionOpen()) return false
        synchronized(lock) {
            activeVoiceMode = VoiceGlyphMode.IDLE
            lastVoiceActiveRefreshMs = System.currentTimeMillis()
            cancelAnimationLocked()
            val gm = glyphManager ?: return false
            glyphJob = scope.launch {
                val allOn = IntArray(PHONE_3A_CHANNEL_COUNT) { MAX_LIGHT }
                val halfOff = IntArray(PHONE_3A_CHANNEL_COUNT)
                repeat(3) {
                    if (!isActive) return@launch
                    runCatching { gm.setFrameColors(allOn) }
                    delay(110L)
                    runCatching { gm.setFrameColors(halfOff) }
                    delay(90L)
                    runCatching { gm.setFrameColors(allOn) }
                    delay(110L)
                    runCatching { gm.setFrameColors(halfOff) }
                    delay(320L)
                }
                if (!manualHoldActive) {
                    clearHardwareFrame()
                    _activePattern.value = "off"
                }
            }
            armSafetyTimeoutLocked()
        }
        return true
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
            "arc_ripple", "ripple" -> {
                if (!checkReadyOrError("arc_ripple").success) return checkReadyOrError("arc_ripple")
                startArcRipple(durationMs = 12_000L, isManual = true)
                GlyphActionResult(true, "Glyph arc ripple active.", pattern = "arc_ripple")
            }
            "equalizer_bounce", "equalizer", "eq" -> {
                if (!checkReadyOrError("equalizer_bounce").success) return checkReadyOrError("equalizer_bounce")
                startEqualizerBounce(label = "equalizer_bounce", isManual = true)
                GlyphActionResult(true, "Glyph equalizer bounce active.", pattern = "equalizer_bounce")
            }
            "comet_sweep", "comet" -> {
                if (!checkReadyOrError("comet_sweep").success) return checkReadyOrError("comet_sweep")
                startCometSweep(maxLoops = 12, isManual = true)
                GlyphActionResult(true, "Glyph comet sweep active.", pattern = "comet_sweep")
            }
            "arc_pulse", "pulse", "classic_pulse", "listening" -> {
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
            "house_party", "party", "light_show" -> {
                if (!checkReadyOrError("house_party").success) return checkReadyOrError("house_party")
                startHousePartyShow()
                GlyphActionResult(true, "Multi-zone Glyph party light show engaged.", pattern = "house_party")
            }
            "ultron_flash", "crimson_flash" -> {
                if (!checkReadyOrError("ultron_flash").success) return checkReadyOrError("ultron_flash")
                startUltronFlash(durationMs = 10_000L, isManual = true)
                GlyphActionResult(true, "Ultron jagged flash pattern active.", pattern = "ultron_flash")
            }
            "boot_sweep", "sweep" -> {
                if (!checkReadyOrError("boot_sweep").success) return checkReadyOrError("boot_sweep")
                startBootSweep()
                GlyphActionResult(true, "Glyph boot sweep triggered.", pattern = "boot_sweep")
            }
            "torch", "solid", "on" -> setSolidLight(100, label = "torch")
            "dim", "night", "night_light" -> setSolidLight(18, label = "dim")
            "sos" -> startSos()
            "off" -> turnOff()
            else -> GlyphActionResult(
                success = false,
                message = "Unknown Glyph pattern \"$pattern\". Use arc_pulse, wave, breathe, double_blink, house_party, ultron_flash, torch, dim, sos, or off.",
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
        glyphJob = scope.launch {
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
        glyphJob = scope.launch {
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
        glyphJob = scope.launch {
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
        glyphJob = scope.launch {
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

    private fun startArcRipple(durationMs: Long, isManual: Boolean) {
        val gm = glyphManager ?: return
        cancelAnimation()
        manualHoldActive = isManual
        _activePattern.value = "arc_ripple"
        glyphJob = scope.launch {
            val deadline = System.currentTimeMillis() + durationMs
            val center = (C_END - C_START) / 2
            var radius = 0
            while (isActive && System.currentTimeMillis() < deadline) {
                val frame = IntArray(PHONE_3A_CHANNEL_COUNT)
                for (i in C_START..C_END) {
                    val dist = kotlin.math.abs((i - C_START) - center)
                    val delta = kotlin.math.abs(dist - radius)
                    if (delta <= 2) {
                        val falloff = 1f - delta * 0.32f
                        frame[i] = (MAX_LIGHT * falloff).roundToInt()
                    }
                }
                val outerWave = (radius.toFloat() / 10f).coerceIn(0f, 1f)
                val abPwm = (MAX_LIGHT * (0.18f + 0.72f * outerWave)).roundToInt()
                for (i in A_START..A_END) frame[i] = abPwm
                for (i in B_START..B_END) frame[i] = abPwm
                runCatching { gm.setFrameColors(frame) }
                radius = (radius + 1) % 11
                delay(75L)
            }
            if (isManual) manualHoldActive = false
            runCatching { gm.turnOff() }
            _activePattern.value = "off"
        }
    }

    private fun startEqualizerBounce(label: String, isManual: Boolean = false) {
        val gm = glyphManager ?: return
        cancelAnimation()
        manualHoldActive = isManual
        _activePattern.value = label
        glyphJob = scope.launch {
            var step = 0
            val deadline = if (isManual) System.currentTimeMillis() + 8_000L else Long.MAX_VALUE
            while (isActive && System.currentTimeMillis() < deadline) {
                val frame = IntArray(PHONE_3A_CHANNEL_COUNT)
                val leftBars = (2 + ((kotlin.math.sin(step * 0.85) + 1.0) * 4.0)).roundToInt().coerceIn(1, 9)
                val rightBars = (2 + ((kotlin.math.cos(step * 1.15) + 1.0) * 4.0)).roundToInt().coerceIn(1, 9)
                for (i in 0 until leftBars) frame[C_START + i] = MAX_LIGHT
                for (i in 0 until rightBars) frame[C_END - i] = MAX_LIGHT
                val aVal = (MAX_LIGHT * (0.25f + 0.7f * ((step % 3) / 2f))).roundToInt()
                val bVal = (MAX_LIGHT * (0.35f + 0.65f * (((step + 1) % 3) / 2f))).roundToInt()
                for (i in A_START..A_END) frame[i] = aVal
                for (i in B_START..B_END) frame[i] = bVal
                runCatching { gm.setFrameColors(frame) }
                step++
                delay(90L)
            }
            if (isManual) {
                manualHoldActive = false
                runCatching { gm.turnOff() }
                _activePattern.value = "off"
            }
        }
    }

    private fun startCometSweep(maxLoops: Int, isManual: Boolean) {
        val gm = glyphManager ?: return
        cancelAnimation()
        manualHoldActive = isManual
        _activePattern.value = "comet_sweep"
        glyphJob = scope.launch {
            val totalPositions = (C_END - C_START + 1)
            for (loop in 0 until maxLoops) {
                if (!isActive) break
                for (head in 0 until totalPositions) {
                    if (!isActive) break
                    val frame = IntArray(PHONE_3A_CHANNEL_COUNT)
                    for (tail in 0..6) {
                        val idx = (head - tail + totalPositions) % totalPositions
                        val fade = (1f - tail * 0.14f).coerceAtLeast(0.05f)
                        frame[C_START + idx] = (MAX_LIGHT * fade).roundToInt()
                    }
                    val bIdx = B_START + (head % (B_END - B_START + 1))
                    frame[bIdx] = MAX_LIGHT
                    runCatching { gm.setFrameColors(frame) }
                    delay(36L)
                }
            }
            if (isManual) manualHoldActive = false
            runCatching { gm.turnOff() }
            _activePattern.value = "off"
        }
    }

    private fun startHousePartyShow() {
        val gm = glyphManager ?: return
        cancelAnimation()
        manualHoldActive = true
        _activePattern.value = "house_party"
        glyphJob = scope.launch {
            val totalSteps = 56
            for (step in 0 until totalSteps) {
                if (!isActive) break
                val frame = IntArray(PHONE_3A_CHANNEL_COUNT)
                val beat = step % 4
                val cPos = (step * 2) % (C_END - C_START + 1)
                val cPosOpp = (cPos + 10) % (C_END - C_START + 1)
                for (d in 0..3) {
                    frame[C_START + ((cPos + d) % (C_END - C_START + 1))] = (MAX_LIGHT * (1f - d * 0.22f)).roundToInt()
                    frame[C_START + ((cPosOpp + d) % (C_END - C_START + 1))] = (MAX_LIGHT * (0.9f - d * 0.2f)).roundToInt()
                }
                val aVal = if (beat == 0 || beat == 2) MAX_LIGHT else (MAX_LIGHT * 0.2f).roundToInt()
                val bVal = if (beat == 1 || beat == 3) MAX_LIGHT else (MAX_LIGHT * 0.25f).roundToInt()
                for (i in A_START..A_END) frame[i] = aVal
                for (i in B_START..B_END) frame[i] = bVal
                runCatching { gm.setFrameColors(frame) }
                delay(120L)
            }
            manualHoldActive = false
            runCatching { gm.turnOff() }
            _activePattern.value = "off"
        }
    }

    private fun startUltronFlash(durationMs: Long, isManual: Boolean) {
        val gm = glyphManager ?: return
        cancelAnimation()
        manualHoldActive = isManual
        _activePattern.value = "ultron_flash"
        glyphJob = scope.launch {
            val deadline = System.currentTimeMillis() + durationMs
            val sequence = listOf(80L, 55L, 45L, 110L, 50L, 180L)
            var idx = 0
            while (isActive && System.currentTimeMillis() < deadline) {
                val frame = IntArray(PHONE_3A_CHANNEL_COUNT)
                val high = (idx % 2 == 0)
                if (high) {
                    for (i in A_START..A_END) frame[i] = if ((i + idx) % 2 == 0) MAX_LIGHT else (MAX_LIGHT * 0.15f).roundToInt()
                    for (i in B_START..B_END) frame[i] = MAX_LIGHT
                    for (i in C_START..C_END) frame[i] = if (i % 3 == idx % 3) MAX_LIGHT else (MAX_LIGHT * 0.1f).roundToInt()
                }
                runCatching { gm.setFrameColors(frame) }
                delay(sequence[idx % sequence.size])
                idx++
            }
            if (isManual) manualHoldActive = false
            runCatching { gm.turnOff() }
            _activePattern.value = "off"
        }
    }

    private fun startBootSweep() {
        val gm = glyphManager ?: return
        cancelAnimation()
        _activePattern.value = "boot_sweep"
        glyphJob = scope.launch {
            val steps = 16
            for (s in 0..steps) {
                if (!isActive) break
                val progress = s.toFloat() / steps.toFloat()
                val frame = IntArray(PHONE_3A_CHANNEL_COUNT)
                val aCount = ((A_END - A_START + 1) * progress).roundToInt()
                val bCount = ((B_END - B_START + 1) * progress).roundToInt()
                val cCount = ((C_END - C_START + 1) * progress).roundToInt()
                for (i in 0 until aCount) frame[A_START + i] = MAX_LIGHT
                for (i in 0 until bCount) frame[B_START + i] = MAX_LIGHT
                for (i in 0 until cCount) frame[C_START + i] = MAX_LIGHT
                runCatching { gm.setFrameColors(frame) }
                delay(70L)
            }
            delay(180L)
            runCatching { gm.turnOff() }
            _activePattern.value = "off"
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
        glyphJob = scope.launch {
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
        glyphJob = scope.launch {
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
        synchronized(lock) {
            cancelAnimationLocked()
            cancelSafetyTimeoutLocked()
        }
    }

    private fun cancelAnimationLocked() {
        glyphJob?.cancel()
        glyphJob = null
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
        private const val VOICE_SAFETY_TIMEOUT_MS = 15_000L

        @Volatile
        private var instance: GlyphController? = null

        fun getInstance(context: Context): GlyphController {
            return instance ?: synchronized(this) {
                instance ?: GlyphController(context.applicationContext).also { instance = it }
            }
        }
    }
}
