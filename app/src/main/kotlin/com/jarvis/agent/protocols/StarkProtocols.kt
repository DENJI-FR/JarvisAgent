package com.jarvis.agent.protocols

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jarvis.agent.glyph.GlyphController
import com.jarvis.agent.service.JarvisAccessibilityService
import com.jarvis.agent.service.ShizukuManager
import com.jarvis.agent.service.WakeWordService
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale
import kotlin.math.roundToInt

enum class StarkProtocol(
    val id: String,
    val title: String,
    val shortDescription: String,
    val silentConfirmation: Boolean = false
) {
    HOUSE_PARTY(
        id = "house_party",
        title = "House Party Protocol",
        shortDescription = "Max brightness & volume, open music app, Glyph party show"
    ),
    CLEAN_SLATE(
        id = "clean_slate",
        title = "Clean Slate Protocol",
        shortDescription = "Wi-Fi/BT off, min brightness, Glyph off, lock screen"
    ),
    BARN_DOOR(
        id = "barn_door",
        title = "Barn Door Protocol",
        shortDescription = "Kill wake-word mic, mute audio, enable DND (silent confirm)",
        silentConfirmation = true
    ),
    VERONICA(
        id = "veronica",
        title = "Veronica Protocol",
        shortDescription = "Battery check, Glyph SOS, dim screen, emergency SMS draft"
    );

    companion object {
        fun fromId(raw: String): StarkProtocol? {
            val normalized = raw.trim().lowercase().replace('-', '_').replace(' ', '_')
            return when {
                normalized.contains("house") || normalized.contains("party") -> HOUSE_PARTY
                normalized.contains("clean") || normalized.contains("slate") -> CLEAN_SLATE
                normalized.contains("barn") || normalized.contains("door") || normalized.contains("privacy") -> BARN_DOOR
                normalized.contains("veronica") || normalized.contains("emergency") -> VERONICA
                else -> entries.firstOrNull { it.id == normalized }
            }
        }
    }
}

data class ProtocolExecutionResult(
    val protocol: StarkProtocol,
    val success: Boolean,
    val steps: List<String>,
    val reply: String,
    val silent: Boolean,
    val jsonOutput: JsonObject
)

/**
 * Mark-Series MCU suit protocol orchestrator combining AudioManager, NotificationManager (DND),
 * BatteryManager, optional LocationManager, WakeWordService, Shizuku, AccessibilityService,
 * and Nothing Phone (3a) Glyph controls with graceful fallbacks on every Android device.
 */
class StarkProtocols(
    private val context: Context,
    private val shizukuManager: ShizukuManager = ShizukuManager.getInstance(context),
    private val glyphController: GlyphController = GlyphController.getInstance(context)
) {

    suspend fun execute(protocol: StarkProtocol): ProtocolExecutionResult {
        return when (protocol) {
            StarkProtocol.HOUSE_PARTY -> runHouseParty()
            StarkProtocol.CLEAN_SLATE -> runCleanSlate()
            StarkProtocol.BARN_DOOR -> runBarnDoor()
            StarkProtocol.VERONICA -> runVeronica()
        }
    }

    private suspend fun runHouseParty(): ProtocolExecutionResult {
        val steps = mutableListOf<String>()
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

        // 1. Boost brightness (Shizuku or WRITE_SETTINGS, gracefully skipped if neither is granted)
        val brightOk = setScreenBrightness(percent = 100)
        steps.add(if (brightOk) "Brightness boosted to 100%" else "Brightness unchanged (grant Modify System Settings or Shizuku)")

        // 2. Max media volume
        val maxMedia = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val volOk = runCatching {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, maxMedia, AudioManager.FLAG_SHOW_UI)
        }.isSuccess
        steps.add(if (volOk) "Media volume set to 100%" else "Unable to raise media volume (DND/audio policy)")

        // 3. Synchronized multi-zone Glyph light show on Nothing Phone (3a)
        val glyphRes = glyphController.setPattern("house_party")
        steps.add(if (glyphRes.success) "Glyph party light show active" else "Glyph skipped (${glyphRes.message})")

        // 4. Open user's default music app (Spotify / YT Music / category APP_MUSIC fallback)
        val musicApp = launchDefaultMusicApp()
        steps.add(musicApp ?: "No music app found to launch")

        val reply = if (musicApp != null) {
            listOf(
                "House Party Protocol initiated, sir. Brightness boosted, volume maxed, and $musicApp is ready to rattle the windows.",
                "Unleashing the House Party Protocol, sir—maximum volume, full lumens, and $musicApp standing by. Try not to wake the neighbors.",
                "All systems switched to party calibration, sir. $musicApp is rolling and the lights are putting on a show."
            ).random()
        } else {
            listOf(
                "House Party Protocol engaged—volume maxed and lights live. Pick a track and I'll handle the ambiance, sir.",
                "Lighting and audio are at peak output, sir. Sadly I couldn't locate a music app, so you'll have to hum."
            ).random()
        }
        return buildResult(StarkProtocol.HOUSE_PARTY, true, steps, reply)
    }

    private suspend fun runCleanSlate(): ProtocolExecutionResult {
        val steps = mutableListOf<String>()

        // 1. Turn off Wi-Fi & Bluetooth via Shizuku (or open Settings panels if offline)
        val wifiOut = shizukuManager.executeShell("svc wifi disable")
        if (!wifiOut.startsWith("ERROR")) {
            steps.add("Wi-Fi disabled via Shizuku")
        } else {
            steps.add("Shizuku offline — opened Wi-Fi panel")
            openSettingsFallback(Settings.ACTION_WIFI_SETTINGS)
        }

        val btOut = shizukuManager.executeShell("svc bluetooth disable")
        if (!btOut.startsWith("ERROR")) {
            steps.add("Bluetooth disabled via Shizuku")
        } else {
            steps.add("Shizuku offline — Bluetooth toggle requires manual tap")
        }

        // 2. Drop brightness to ~5%
        val dimOk = setScreenBrightness(percent = 5)
        steps.add(if (dimOk) "Brightness dropped to 5%" else "Brightness unchanged (no WRITE_SETTINGS / Shizuku)")

        // 3. Turn off Glyph lights
        val glyphRes = glyphController.turnOff()
        steps.add(if (glyphRes.success) "Glyph lights powered down" else "Glyph already off / unsupported")

        // 4. Lock screen via AccessibilityService (or Shizuku keyevent fallback)
        val service = JarvisAccessibilityService.current
        val locked = if (service != null) {
            service.pressGlobal("LOCK_SCREEN")
        } else {
            !shizukuManager.executeShell("input keyevent 223").startsWith("ERROR")
        }
        steps.add(if (locked) "Screen locked" else "Enable Accessibility Service to auto-lock screen")

        val reply = listOf(
            "Clean Slate Protocol complete, sir. Lights dimmed, radios quiet, and the vault is sealed.",
            "Standing down all auxiliary systems, sir. Sleep well—I'll keep watch from the shadows.",
            "Clean Slate executed cleanly, sir. Minimal power draw, zero distractions, screen secured."
        ).random()
        return buildResult(StarkProtocol.CLEAN_SLATE, true, steps, reply)
    }

    private fun runBarnDoor(): ProtocolExecutionResult {
        val steps = mutableListOf<String>()

        // 1. Stop Wake Word foreground mic service immediately
        WakeWordService.stop(context)
        steps.add("Wake-word microphone service stopped")

        // 2. Mute media, notification, and ringer streams
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        runCatching {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0)
            audio.setStreamVolume(AudioManager.STREAM_RING, 0, 0)
        }
        steps.add("Media, ring, and notification streams muted")

        // 3. Enable Do Not Disturb if permitted, otherwise open DND access settings
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val dndEnabled = if (nm.isNotificationPolicyAccessGranted) {
            runCatching {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            }.isSuccess
        } else {
            false
        }
        if (dndEnabled) {
            steps.add("Do Not Disturb enabled")
        } else {
            steps.add("Opened DND access settings (grant permission for automatic DND)")
            openSettingsFallback(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        }

        // Silent text confirmation only (silent = true suppresses TTS)
        val reply = listOf(
            "Barn Door Protocol sealed silently, sir. Mic cut, audio muted—going dark.",
            "Going radio silent per your orders, sir. Wake word offline and sound zeroed out."
        ).random()
        return buildResult(StarkProtocol.BARN_DOOR, true, steps, reply)
    }

    private suspend fun runVeronica(): ProtocolExecutionResult {
        val steps = mutableListOf<String>()

        // 1. Read live battery %
        val batteryPct = readBatteryPercent()
        steps.add("Live battery: $batteryPct%")

        // 2. Trigger SOS Glyph blink pattern
        val glyphRes = glyphController.setPattern("sos")
        steps.add(if (glyphRes.success) "Glyph SOS beacon active" else "Glyph SOS skipped (${glyphRes.message})")

        // 3. Dim screen brightness for power saving (~20%)
        val dimOk = setScreenBrightness(percent = 20)
        steps.add(if (dimOk) "Brightness dimmed to 20% for power saving" else "Power-saving dim skipped (no WRITE_SETTINGS / Shizuku)")

        // 4. Last known location (strictly if permission is already granted)
        val locationText = readLastKnownLocationText()
        if (locationText != null) {
            steps.add("Last known location attached")
        } else {
            steps.add("Location unavailable (optional permission not granted)")
        }

        // 5. Open pre-filled emergency SMS draft
        val msgBody = buildString {
            append("Emergency check-in (Veronica Protocol): Battery is at $batteryPct%.")
            if (locationText != null) {
                append(" Last known location: $locationText")
            }
        }
        val draftOpened = openEmergencySmsDraft(msgBody)
        steps.add(if (draftOpened) "Opened pre-filled SMS emergency draft" else "No SMS app found for emergency draft")

        val reply = listOf(
            "Veronica deployed, sir. We're at $batteryPct% battery, SOS beacon is blinking, and your emergency draft is ready to send.",
            "Emergency recovery initiated, sir—power conserved at $batteryPct%, distress beacon active, and dispatch message queued."
        ).random()
        return buildResult(StarkProtocol.VERONICA, true, steps, reply)
    }

    private suspend fun setScreenBrightness(percent: Int): Boolean {
        val level = ((percent.coerceIn(1, 100) * 255f) / 100f).roundToInt().coerceIn(5, 255)
        if (Settings.System.canWrite(context)) {
            return runCatching {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, level)
            }.isSuccess
        }
        val out = shizukuManager.executeShell(
            "settings put system screen_brightness_mode 0 && settings put system screen_brightness $level"
        )
        return !out.startsWith("ERROR")
    }

    private fun launchDefaultMusicApp(): String? {
        val pm = context.packageManager
        val musicCategory = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_MUSIC)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (musicCategory.resolveActivity(pm) != null) {
            val label = runCatching {
                musicCategory.resolveActivityInfo(pm, 0)?.loadLabel(pm)?.toString()
            }.getOrNull() ?: "Music app"
            return runCatching {
                context.startActivity(musicCategory)
                label
            }.getOrNull()
        }

        val candidates = listOf(
            "com.spotify.music" to "Spotify",
            "com.google.android.apps.youtube.music" to "YouTube Music",
            "com.apple.android.music" to "Apple Music",
            "com.google.android.youtube" to "YouTube"
        )
        for ((pkg, label) in candidates) {
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { context.startActivity(launch) }.isSuccess) {
                    return label
                }
            }
        }
        return null
    }

    private fun readBatteryPercent(): Int {
        val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) {
            ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
        } else {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        }
    }

    @SuppressLint("MissingPermission")
    private fun readLastKnownLocationText(): String? {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = buildList {
            if (hasFine) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        val found = best ?: return null
        return String.format(
            Locale.US,
            "%.5f, %.5f (https://maps.google.com/?q=%.5f,%.5f)",
            found.latitude, found.longitude, found.latitude, found.longitude
        )
    }

    private fun openEmergencySmsDraft(body: String): Boolean {
        val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(smsIntent) }.isSuccess) return true

        val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=${Uri.encode(body)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(waIntent) }.isSuccess
    }

    private fun openSettingsFallback(action: String) {
        val intent = Intent(action).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun buildResult(
        protocol: StarkProtocol,
        success: Boolean,
        steps: List<String>,
        reply: String
    ): ProtocolExecutionResult {
        val json = buildJsonObject {
            put("success", success)
            put("protocol", protocol.id)
            put("title", protocol.title)
            put("silent", protocol.silentConfirmation)
            putJsonArray("steps") {
                steps.forEach { add(JsonPrimitive(it)) }
            }
        }
        return ProtocolExecutionResult(
            protocol = protocol,
            success = success,
            steps = steps,
            reply = reply,
            silent = protocol.silentConfirmation,
            jsonOutput = json
        )
    }
}
