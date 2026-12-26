package com.jarvis.agent.proactive

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import com.jarvis.agent.agent.AppLanguage
import com.jarvis.agent.agent.GeminiAgentClient
import com.jarvis.agent.agent.JarvisSession
import com.jarvis.agent.data.ProactivePreferences
import com.jarvis.agent.memory.UserMemoryStore
import com.jarvis.agent.service.JarvisNotificationListener
import com.jarvis.agent.service.JarvisNowBarService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class BriefingContextSnapshot(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val temperatureC: Float,
    val unreadCount: Int,
    val topSenders: List<String>,
    val notificationsAvailable: Boolean,
    val memoryNotes: Map<String, String>
)

/**
 * Proactive once-per-day Morning & First-Unlock Briefing.
 * Triggered by ACTION_USER_PRESENT inside the user-configured morning window (default 6:00–11:00).
 * Respects Do Not Disturb / silent mode when deciding whether to speak aloud via TTS.
 */
class MorningBriefingManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val proactivePrefs = ProactivePreferences.getInstance(appContext)
    private val memoryStore = UserMemoryStore.getInstance(appContext)

    private val _lastBriefingText = MutableStateFlow("")
    val lastBriefingText: StateFlow<String> = _lastBriefingText.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    @Volatile
    private var triggerInFlight = false

    /**
     * Called on Intent.ACTION_USER_PRESENT. Fires strictly once per calendar day within
     * [morningStartHour, morningEndHour) when enabled.
     */
    fun onUserPresent() {
        scope.launch {
            runCatching { proactivePrefs.initialize() }
            val state = proactivePrefs.state.value
            if (!state.morningBriefingEnabled) return@launch
            if (!isHourInWindow(currentHour(), state.morningStartHour, state.morningEndHour)) return@launch

            val today = todayIsoDate()
            if (state.lastBriefingDate == today || triggerInFlight) return@launch
            triggerInFlight = true
            try {
                proactivePrefs.markBriefingDelivered(today)
                deliverBriefing(isManualTest = false)
            } finally {
                triggerInFlight = false
            }
        }
    }

    /**
     * Manually triggers a live briefing preview from the HUD card (ignores once-per-day gate).
     */
    fun triggerManualBriefing(onSpeakReply: ((String) -> Unit)? = null) {
        scope.launch {
            deliverBriefing(isManualTest = true, onSpeakReply = onSpeakReply)
        }
    }

    private suspend fun deliverBriefing(
        isManualTest: Boolean,
        onSpeakReply: ((String) -> Unit)? = null
    ) {
        _isGenerating.value = true
        try {
            runCatching { memoryStore.initialize() }
            val session = JarvisSession.getInstance(appContext)
            val snap = gatherLiveContext()
            val summary = formatContextForLlm(snap)
            val language = session.uiState.value.selectedLanguage

            val generated = if (GeminiAgentClient.isOnline(appContext)) {
                session.generateMorningBriefing(summary, language).getOrNull()
            } else {
                null
            }
            val briefing = generated?.takeIf { it.isNotBlank() }
                ?: buildLocalTemplateBriefing(snap, language)

            _lastBriefingText.value = briefing
            session.postSystemNote(briefing, isError = false)

            val canSpeakOut = isManualTest || !isDeviceSilencedOrDnd()
            if (canSpeakOut && onSpeakReply != null) {
                onSpeakReply(briefing)
            }

            // Show floating Now Bar briefing pill when overlay permission is granted.
            JarvisNowBarService.showBriefingBanner(
                context = appContext,
                text = briefing,
                speak = canSpeakOut && onSpeakReply == null
            )
        } finally {
            _isGenerating.value = false
        }
    }

    private fun gatherLiveContext(): BriefingContextSnapshot {
        val batteryIntent = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).roundToInt().coerceIn(0, 100) else 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempTenths / 10f

        val notifEnabled = runCatching {
            JarvisNotificationListener.isEnabledInSettings(appContext)
        }.getOrDefault(false)
        val activeNotifs = if (notifEnabled) {
            JarvisNotificationListener.getRecent().filter { it.isActive }
        } else {
            emptyList()
        }
        val topSenders = activeNotifs
            .map { it.sender.ifBlank { it.appLabel } }
            .filter { it.isNotBlank() }
            .distinct()
            .take(3)

        return BriefingContextSnapshot(
            batteryPercent = pct,
            isCharging = charging,
            temperatureC = tempC,
            unreadCount = activeNotifs.size,
            topSenders = topSenders,
            notificationsAvailable = notifEnabled,
            memoryNotes = memoryStore.memories.value
        )
    }

    private fun formatContextForLlm(snap: BriefingContextSnapshot): String = buildString {
        appendLine("Current time: ${SimpleDateFormat("h:mm a, EEEE", Locale.getDefault()).format(Date())}")
        appendLine(
            "Battery: ${snap.batteryPercent}% (${if (snap.isCharging) "charging" else "on battery"}, ${"%.1f".format(Locale.US, snap.temperatureC)}°C)"
        )
        if (snap.notificationsAvailable) {
            if (snap.unreadCount > 0) {
                appendLine("Unread notifications: ${snap.unreadCount}; top senders: ${snap.topSenders.joinToString(", ")}")
            } else {
                appendLine("Unread notifications: 0 (inbox clear)")
            }
        } else {
            appendLine("Notifications: access not granted (skip unread count)")
        }
        if (snap.memoryNotes.isNotEmpty()) {
            val formattedNotes = snap.memoryNotes.entries
                .take(4)
                .joinToString("; ") { "${it.key.replace('_', ' ')}: ${it.value}" }
            appendLine("Saved user notes/reminders: $formattedNotes")
        }
    }

    private fun buildLocalTemplateBriefing(snap: BriefingContextSnapshot, language: AppLanguage): String {
        val chargeNote = if (snap.isCharging) "and charging nicely" else "and running free"
        if (language == AppLanguage.HINDI_IN) {
            val notifLine = when {
                !snap.notificationsAvailable -> ""
                snap.unreadCount == 0 -> " कोई अनरीड नोटिफिकेशन नहीं है।"
                else -> " ${snap.unreadCount} नए संदेश हैं${if (snap.topSenders.isNotEmpty()) " (${snap.topSenders.joinToString(", ")})" else ""}।"
            }
            val noteLine = snap.memoryNotes.entries.firstOrNull()?.let {
                " याद दिलाना: ${it.key.replace('_', ' ')} — ${it.value}।"
            }.orEmpty()
            return "सुप्रभात, सर। बैटरी ${snap.batteryPercent}% पर है (${"%.1f".format(Locale.US, snap.temperatureC)}°C)।" +
                notifLine + noteLine
        }

        val notifSentence = when {
            !snap.notificationsAvailable -> "All local systems are standing by."
            snap.unreadCount == 0 -> "Your notification tray is spotless—enjoy the quiet while it lasts."
            snap.topSenders.isNotEmpty() ->
                "You have ${snap.unreadCount} unread alert(s), starting with ${snap.topSenders.joinToString(", ")}."
            else -> "You have ${snap.unreadCount} unread alert(s) waiting for review."
        }
        val reminderSentence = snap.memoryNotes.entries.firstOrNull()?.let {
            " Quick note from memory: ${it.key.replace('_', ' ')} is ${it.value}."
        }.orEmpty()

        return "Good morning, sir. Battery stands at ${snap.batteryPercent}% $chargeNote (${"%.1f".format(Locale.US, snap.temperatureC)}°C). " +
            notifSentence + reminderSentence
    }

    private fun isDeviceSilencedOrDnd(): Boolean {
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val dndActive = nm != null && nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val silentOrVibrate = am != null && am.ringerMode != AudioManager.RINGER_MODE_NORMAL
        return dndActive || silentOrVibrate
    }

    private fun currentHour(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    private fun todayIsoDate(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun isHourInWindow(hour: Int, startHour: Int, endHour: Int): Boolean {
        if (startHour == endHour) return true
        return if (startHour < endHour) {
            hour in startHour until endHour
        } else {
            hour >= startHour || hour < endHour
        }
    }

    companion object {
        @Volatile
        private var instance: MorningBriefingManager? = null

        fun getInstance(context: Context): MorningBriefingManager {
            return instance ?: synchronized(this) {
                instance ?: MorningBriefingManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
