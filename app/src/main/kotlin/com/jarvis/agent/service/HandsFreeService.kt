package com.jarvis.agent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.jarvis.agent.MainActivity
import com.jarvis.agent.R
import com.jarvis.agent.agent.HandsFreePhase
import com.jarvis.agent.agent.JarvisSession
import java.util.Locale
import java.util.UUID

/**
 * Foreground microphone service providing hands-free wake-word ("Hey Jarvis" / "Jarvis")
 * listening, Gemini execution, and spoken TTS replies with acoustic self-trigger protection.
 */
class HandsFreeService : Service(), TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var session: JarvisSession
    private lateinit var notificationManager: NotificationManager

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var wakeLock: PowerManager.WakeLock? = null

    private var serviceActive = false
    private var isListeningNow = false
    private var isBusyWithCommand = false
    private var isSpeaking = false
    private var awaitingCommandUntilMs = 0L
    private var consecutiveBusyErrors = 0

    private var pendingRestartRunnable: Runnable? = null
    private var ttsWatchdogRunnable: Runnable? = null
    private var pendingAfterSpeak: (() -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        session = JarvisSession.getInstance(this)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JarvisAgent::HandsFreeWork")
            .apply { setReferenceCounted(false) }

        textToSpeech = TextToSpeech(this, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopHandsFree()
                return START_NOT_STICKY
            }

            ACTION_TRIGGER_COMMAND -> {
                if (serviceActive) {
                    enterCommandWindow(speakPrompt = false)
                }
                return START_NOT_STICKY
            }

            ACTION_SPEAK_TEXT -> {
                val text = intent.getStringExtra(EXTRA_SPEAK_TEXT).orEmpty()
                if (serviceActive && text.isNotBlank() && !isBusyWithCommand) {
                    pauseListening()
                    speakAndThen(text) {
                        updatePhase(currentIdlePhase())
                        scheduleRestartListening(POST_TTS_TAIL_DELAY_MS)
                    }
                }
                return START_NOT_STICKY
            }

            else -> {
                startInForeground(HandsFreePhase.LISTENING_WAKE.label)
                if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                    session.postSystemNote("No speech recognition service is available for Hands-Free mode.")
                    stopHandsFree()
                    return START_NOT_STICKY
                }
                serviceActive = true
                isServiceRunning = true
                updatePhase(HandsFreePhase.LISTENING_WAKE)
                scheduleRestartListening(INITIAL_LISTEN_DELAY_MS)
                return START_NOT_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val langStatus = textToSpeech?.setLanguage(Locale.getDefault())
            ttsReady = langStatus != TextToSpeech.LANG_MISSING_DATA &&
                langStatus != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) {
                textToSpeech?.setSpeechRate(TTS_SPEECH_RATE)
            }
            textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    mainHandler.post { handleSpeechFinished() }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post { handleSpeechFinished() }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    mainHandler.post { handleSpeechFinished() }
                }
            })
        } else {
            ttsReady = false
        }
    }

    private fun startInForeground(statusText: String) {
        val notification = buildNotification(statusText)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
        } catch (e: Exception) {
            session.postSystemNote("Could not start Hands-Free microphone service: ${e.message}")
            stopSelf()
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.handsfree_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.handsfree_channel_description)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, HandsFreeService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.handsfree_stop),
                stopIntent
            )
            .build()
    }

    private fun updatePhase(phase: HandsFreePhase, customLabel: String? = null) {
        val label = customLabel ?: phase.label
        session.setHandsFreeState(enabled = serviceActive, phase = phase)
        if (serviceActive) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(label))
        }
    }

    private fun currentIdlePhase(): HandsFreePhase {
        return if (System.currentTimeMillis() < awaitingCommandUntilMs) {
            HandsFreePhase.AWAITING_COMMAND
        } else {
            HandsFreePhase.LISTENING_WAKE
        }
    }

    private fun scheduleRestartListening(delayMs: Long) {
        cancelPendingRestart()
        if (!serviceActive || isBusyWithCommand || isSpeaking) return

        val runnable = Runnable {
            if (!serviceActive || isBusyWithCommand || isSpeaking) return@Runnable
            startListening()
        }
        pendingRestartRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingRestart() {
        pendingRestartRunnable?.let(mainHandler::removeCallbacks)
        pendingRestartRunnable = null
    }

    private fun ensureRecognizer(): SpeechRecognizer {
        val existing = speechRecognizer
        if (existing != null) return existing
        return SpeechRecognizer.createSpeechRecognizer(this).also { created ->
            created.setRecognitionListener(listener)
            speechRecognizer = created
        }
    }

    private fun recreateRecognizer() {
        try {
            speechRecognizer?.destroy()
        } catch (_: Throwable) {
            // Safe to ignore during teardown.
        }
        speechRecognizer = null
        isListeningNow = false
    }

    private fun startListening() {
        if (!serviceActive || isListeningNow || isBusyWithCommand || isSpeaking) return
        try {
            val recognizer = ensureRecognizer()
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            isListeningNow = true
            updatePhase(currentIdlePhase())
            recognizer.startListening(intent)
        } catch (_: Exception) {
            isListeningNow = false
            recreateRecognizer()
            scheduleRestartListening(RETRY_ERROR_DELAY_MS)
        }
    }

    private fun pauseListening() {
        cancelPendingRestart()
        isListeningNow = false
        try {
            speechRecognizer?.cancel()
        } catch (_: Throwable) {
            // Ignore cancel errors if recognizer was idle.
        }
    }

    private fun enterCommandWindow(speakPrompt: Boolean) {
        pauseListening()
        awaitingCommandUntilMs = System.currentTimeMillis() + COMMAND_WINDOW_MS
        if (speakPrompt) {
            speakAndThen("Yes?") {
                updatePhase(HandsFreePhase.AWAITING_COMMAND)
                scheduleRestartListening(POST_TTS_TAIL_DELAY_MS)
            }
        } else {
            updatePhase(HandsFreePhase.AWAITING_COMMAND)
            scheduleRestartListening(SHORT_RESTART_DELAY_MS)
        }
    }

    private fun handleRecognizedAlternatives(alternatives: List<String>) {
        if (!serviceActive || isBusyWithCommand || isSpeaking) return

        val inCommandWindow = System.currentTimeMillis() < awaitingCommandUntilMs
        if (inCommandWindow) {
            val command = alternatives.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            awaitingCommandUntilMs = 0L
            if (command.isNotEmpty()) {
                val stripped = extractWakeCommand(command)?.ifBlank { command } ?: command
                executeVoiceCommand(stripped)
            } else {
                scheduleRestartListening(SHORT_RESTART_DELAY_MS)
            }
            return
        }

        for (candidate in alternatives) {
            val trailingCommand = extractWakeCommand(candidate) ?: continue
            if (trailingCommand.isBlank()) {
                enterCommandWindow(speakPrompt = true)
            } else {
                executeVoiceCommand(trailingCommand)
            }
            return
        }

        scheduleRestartListening(SHORT_RESTART_DELAY_MS)
    }

    private fun extractWakeCommand(rawText: String): String? {
        val cleaned = rawText.trim()
        val match = WAKE_PHRASE_REGEX.find(cleaned) ?: return null
        return match.groupValues[1].trim()
    }

    private fun executeVoiceCommand(command: String) {
        pauseListening()
        isBusyWithCommand = true
        awaitingCommandUntilMs = 0L
        acquireWorkWakeLock()
        updatePhase(HandsFreePhase.PROCESSING, "Running: ${command.take(40)}")

        session.submitCommand(
            rawCommand = command,
            forceSpeak = true,
            onFinished = { reply ->
                isBusyWithCommand = false
                if (!serviceActive) {
                    releaseWorkWakeLock()
                    return@submitCommand
                }
                if (reply.isNotBlank()) {
                    speakAndThen(reply) {
                        releaseWorkWakeLock()
                        updatePhase(HandsFreePhase.LISTENING_WAKE)
                        scheduleRestartListening(POST_TTS_TAIL_DELAY_MS)
                    }
                } else {
                    releaseWorkWakeLock()
                    updatePhase(HandsFreePhase.LISTENING_WAKE)
                    scheduleRestartListening(SHORT_RESTART_DELAY_MS)
                }
            }
        )
    }

    private fun speakAndThen(rawMessage: String, onDone: () -> Unit) {
        val cleanText = rawMessage.replace(Regex("[*_`#]+"), "").trim()
        if (!ttsReady || textToSpeech == null || cleanText.isEmpty()) {
            onDone()
            return
        }

        isSpeaking = true
        pendingAfterSpeak = onDone
        updatePhase(HandsFreePhase.SPEAKING)

        val utteranceId = "jarvis-hf-${UUID.randomUUID()}"
        cancelTtsWatchdog()
        val fallbackMs = (cleanText.length * 90L + 3_000L).coerceIn(4_000L, 35_000L)
        ttsWatchdogRunnable = Runnable {
            handleSpeechFinished()
        }.also { mainHandler.postDelayed(it, fallbackMs) }

        val queued = textToSpeech?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (queued == TextToSpeech.ERROR) {
            handleSpeechFinished()
        }
    }

    private fun handleSpeechFinished() {
        cancelTtsWatchdog()
        if (!isSpeaking) return
        isSpeaking = false
        val callback = pendingAfterSpeak
        pendingAfterSpeak = null
        callback?.invoke()
    }

    private fun cancelTtsWatchdog() {
        ttsWatchdogRunnable?.let(mainHandler::removeCallbacks)
        ttsWatchdogRunnable = null
    }

    private fun acquireWorkWakeLock() {
        try {
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(WORK_WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (_: Throwable) {
            // Safe to continue if wake lock fails.
        }
    }

    private fun releaseWorkWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Throwable) {
            // Ignore already-released lock.
        }
    }

    private fun stopHandsFree() {
        serviceActive = false
        isServiceRunning = false
        awaitingCommandUntilMs = 0L
        pendingAfterSpeak = null
        isSpeaking = false
        isBusyWithCommand = false
        cancelPendingRestart()
        cancelTtsWatchdog()
        recreateRecognizer()
        textToSpeech?.stop()
        releaseWorkWakeLock()
        session.setHandsFreeState(enabled = false, phase = HandsFreePhase.OFF)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        serviceActive = false
        isServiceRunning = false
        cancelPendingRestart()
        cancelTtsWatchdog()
        recreateRecognizer()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        releaseWorkWakeLock()
        session.setHandsFreeState(enabled = false, phase = HandsFreePhase.OFF)
        super.onDestroy()
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            consecutiveBusyErrors = 0
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            isListeningNow = false
        }

        override fun onError(error: Int) {
            isListeningNow = false
            if (!serviceActive || isBusyWithCommand || isSpeaking) return

            val delayMs = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    consecutiveBusyErrors = 0
                    if (System.currentTimeMillis() >= awaitingCommandUntilMs) {
                        updatePhase(HandsFreePhase.LISTENING_WAKE)
                    }
                    NO_MATCH_RETRY_DELAY_MS
                }

                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    consecutiveBusyErrors++
                    if (consecutiveBusyErrors >= 2) {
                        recreateRecognizer()
                        consecutiveBusyErrors = 0
                    }
                    BUSY_RETRY_DELAY_MS
                }

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    session.postSystemNote("Hands-Free stopped: RECORD_AUDIO permission is required.")
                    stopHandsFree()
                    return
                }

                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> NETWORK_RETRY_DELAY_MS

                else -> RETRY_ERROR_DELAY_MS
            }
            scheduleRestartListening(delayMs)
        }

        override fun onResults(results: Bundle?) {
            isListeningNow = false
            consecutiveBusyErrors = 0
            val matches = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.filter { it.isNotBlank() }
                .orEmpty()
            handleRecognizedAlternatives(matches)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (System.currentTimeMillis() >= awaitingCommandUntilMs) return
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
            if (!partial.isNullOrBlank()) {
                session.onInputChange(partial)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    companion object {
        private const val CHANNEL_ID = "jarvis_handsfree"
        private const val NOTIFICATION_ID = 2042
        private const val ACTION_START = "com.jarvis.agent.action.HANDS_FREE_START"
        private const val ACTION_STOP = "com.jarvis.agent.action.HANDS_FREE_STOP"
        private const val ACTION_TRIGGER_COMMAND = "com.jarvis.agent.action.HANDS_FREE_TRIGGER"
        private const val ACTION_SPEAK_TEXT = "com.jarvis.agent.action.HANDS_FREE_SPEAK"
        private const val EXTRA_SPEAK_TEXT = "extra_speak_text"

        private const val TTS_SPEECH_RATE = 1.1f
        private const val COMMAND_WINDOW_MS = 10_000L
        private const val WORK_WAKE_LOCK_TIMEOUT_MS = 45_000L
        private const val INITIAL_LISTEN_DELAY_MS = 150L
        private const val SHORT_RESTART_DELAY_MS = 180L
        private const val NO_MATCH_RETRY_DELAY_MS = 380L
        private const val POST_TTS_TAIL_DELAY_MS = 300L
        private const val RETRY_ERROR_DELAY_MS = 900L
        private const val BUSY_RETRY_DELAY_MS = 1_100L
        private const val NETWORK_RETRY_DELAY_MS = 2_500L

        private val WAKE_PHRASE_REGEX = Regex(
            pattern = "^(?:(?:hey|ok|okay|hi|yo)[,\\s]+)?jarvis\\b[\\s,.:!?-]*(.*)$",
            option = RegexOption.IGNORE_CASE
        )

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, HandsFreeService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            if (!isServiceRunning) return
            val intent = Intent(context, HandsFreeService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun triggerCommand(context: Context) {
            if (!isServiceRunning) return
            val intent = Intent(context, HandsFreeService::class.java).apply {
                action = ACTION_TRIGGER_COMMAND
            }
            context.startService(intent)
        }

        fun speakText(context: Context, text: String) {
            if (!isServiceRunning || text.isBlank()) return
            val intent = Intent(context, HandsFreeService::class.java).apply {
                action = ACTION_SPEAK_TEXT
                putExtra(EXTRA_SPEAK_TEXT, text)
            }
            context.startService(intent)
        }
    }
}
