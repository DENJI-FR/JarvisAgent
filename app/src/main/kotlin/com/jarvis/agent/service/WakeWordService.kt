package com.jarvis.agent.service

import ai.picovoice.porcupine.Porcupine
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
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
import com.jarvis.agent.BuildConfig
import com.jarvis.agent.MainActivity
import com.jarvis.agent.R
import com.jarvis.agent.agent.AppLanguage
import com.jarvis.agent.agent.JarvisSession
import com.jarvis.agent.agent.VoiceSettingsStore
import com.jarvis.agent.agent.WakeWordPhase
import com.jarvis.agent.glyph.GlyphController
import com.jarvis.agent.security.VoiceVerifier
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Offline wake-word foreground service.
 *
 * Unlike a continuous SpeechRecognizer loop, idle audio is captured purely in memory
 * via AudioRecord and processed locally using Picovoice Porcupine ("Jarvis" / "Hey Jarvis")
 * when PICOVOICE_ACCESS_KEY is configured, or a local energy + zero-crossing speech-onset
 * fallback detector otherwise. Raw audio is immediately discarded and never uploaded
 * or persisted. Single-shot SpeechRecognizer runs ONLY after a wake trigger (and optional
 * Voice Lock verification), then immediately destroys/releases the microphone.
 */
class WakeWordService : Service(), TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var session: JarvisSession
    private lateinit var voiceVerifier: VoiceVerifier
    private lateinit var glyphController: GlyphController
    private lateinit var notificationManager: NotificationManager

    private var porcupine: Porcupine? = null
    private var usingPorcupineEngine = false

    private val serviceActive = AtomicBoolean(false)
    private val wakeLoopRunning = AtomicBoolean(false)
    private val externallyPaused = AtomicBoolean(false)
    private var wakeThread: Thread? = null

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var isSpeaking = false
    private var isCapturingCommand = false
    private var isRunningCommand = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var toneGenerator: ToneGenerator? = null

    private var ttsWatchdogRunnable: Runnable? = null
    private var pendingAfterSpeak: (() -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        session = JarvisSession.getInstance(this)
        voiceVerifier = VoiceVerifier.getInstance(this)
        glyphController = GlyphController.getInstance(this).apply { initialize() }
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JarvisAgent::WakeWordWork")
            .apply { setReferenceCounted(false) }

        toneGenerator = try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
        } catch (_: Throwable) {
            null
        }

        textToSpeech = TextToSpeech(this, this)
        initPorcupineIfConfigured()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopWakeService()
                return START_NOT_STICKY
            }

            ACTION_PAUSE_MIC -> {
                externallyPaused.set(true)
                stopWakeLoopBlocking()
                releaseCommandRecognizer()
                return START_NOT_STICKY
            }

            ACTION_RESUME_MIC -> {
                externallyPaused.set(false)
                if (serviceActive.get() && !isCapturingCommand && !isRunningCommand && !isSpeaking) {
                    startWakeLoop()
                }
                return START_NOT_STICKY
            }

            ACTION_SPEAK_TEXT -> {
                val text = intent.getStringExtra(EXTRA_SPEAK_TEXT).orEmpty()
                if (serviceActive.get() && text.isNotBlank() && !isRunningCommand && !isCapturingCommand) {
                    stopWakeLoopBlocking()
                    speakAndThen(text) {
                        if (serviceActive.get() && !externallyPaused.get()) {
                            updatePhase(WakeWordPhase.IDLE_OFFLINE)
                            startWakeLoop()
                        }
                    }
                }
                return START_NOT_STICKY
            }

            else -> {
                startInForeground(engineStatusText())
                serviceActive.set(true)
                externallyPaused.set(false)
                isServiceRunning = true
                session.setWakeEngineLabel(engineLabel())
                updatePhase(WakeWordPhase.IDLE_OFFLINE)
                startWakeLoop()
                return START_NOT_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val langStatus = textToSpeech?.setLanguage(AppLanguage.LOCALE_EN_IN)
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

    private fun initPorcupineIfConfigured() {
        val key = BuildConfig.PICOVOICE_ACCESS_KEY.trim()
        if (key.isEmpty() || key == PLACEHOLDER_PICOVOICE_KEY) {
            usingPorcupineEngine = false
            return
        }
        try {
            porcupine = Porcupine.Builder()
                .setAccessKey(key)
                .setKeyword(Porcupine.BuiltInKeyword.JARVIS)
                .setSensitivity(PORCUPINE_SENSITIVITY)
                .build(applicationContext)
            usingPorcupineEngine = true
        } catch (_: Throwable) {
            porcupine = null
            usingPorcupineEngine = false
        }
    }

    private fun engineLabel(): String =
        if (usingPorcupineEngine) "Standby (Offline) · \"Hey Jarvis\" / \"Jarvis\"" else "Standby (Offline) · Local onset fallback"

    private fun engineStatusText(): String =
        "Standby (Offline) · ${if (usingPorcupineEngine) "Porcupine" else "Local fallback"}"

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
            session.postSystemNote("Could not start Wake Word service: ${e.message}")
            stopSelf()
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.wakeword_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.wakeword_channel_description)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            200,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            201,
            Intent(this, WakeWordService::class.java).apply { action = ACTION_STOP },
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
                getString(R.string.wakeword_stop),
                stopIntent
            )
            .build()
    }

    private fun updatePhase(phase: WakeWordPhase, customText: String? = null) {
        session.setWakeWordState(enabled = serviceActive.get(), phase = phase)
        ArcReactorState.setMode(
            when (phase) {
                WakeWordPhase.CAPTURING_COMMAND -> ReactorMode.LISTENING
                WakeWordPhase.PROCESSING -> ReactorMode.PROCESSING
                WakeWordPhase.SPEAKING -> ReactorMode.SPEAKING
                else -> ReactorMode.IDLE
            }
        )
        when (phase) {
            WakeWordPhase.CAPTURING_COMMAND -> glyphController.onListeningStarted()
            WakeWordPhase.PROCESSING -> glyphController.onThinkingStarted()
            WakeWordPhase.SPEAKING -> glyphController.onSpeakingStarted()
            WakeWordPhase.REJECTED -> glyphController.onActionCompleted(success = false)
            WakeWordPhase.IDLE_OFFLINE, WakeWordPhase.OFF -> glyphController.onIdle()
        }
        if (serviceActive.get()) {
            val notifText = customText ?: when (phase) {
                WakeWordPhase.IDLE_OFFLINE -> engineStatusText()
                else -> phase.label
            }
            notificationManager.notify(NOTIFICATION_ID, buildNotification(notifText))
        }
    }

    @SuppressLint("MissingPermission")
    private fun startWakeLoop() {
        if (!serviceActive.get() || externallyPaused.get() || !wakeLoopRunning.compareAndSet(false, true)) {
            return
        }

        val engine = porcupine
        val frameLength = engine?.frameLength ?: FALLBACK_FRAME_SIZE
        val sampleRate = engine?.sampleRate ?: VoiceVerifier.SAMPLE_RATE

        val worker = Thread {
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                wakeLoopRunning.set(false)
                mainHandler.post {
                    session.postSystemNote("Wake Word failed: audio hardware returned invalid buffer size.")
                    stopWakeService()
                }
                return@Thread
            }

            val audioRecord = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf * 2, frameLength * 8)
                )
            } catch (_: Throwable) {
                wakeLoopRunning.set(false)
                mainHandler.post {
                    session.postSystemNote("Wake Word stopped: RECORD_AUDIO permission required.")
                    stopWakeService()
                }
                return@Thread
            }

            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                audioRecord.release()
                wakeLoopRunning.set(false)
                mainHandler.post {
                    session.postSystemNote("Wake Word could not initialize the microphone.")
                    stopWakeService()
                }
                return@Thread
            }

            val frame = ShortArray(frameLength)
            // Tiny RAM-only rolling buffer (~1.6s) discarded immediately on trigger or stop.
            val ringCapacity = (sampleRate * 16) / 10
            val ringBuffer = ShortArray(ringCapacity)
            var ringCursor = 0
            var ringFilled = false

            // Adaptive local noise floor state for zero-key speech-onset fallback detector.
            var ambientRms = 140.0
            var voicedStreakMs = 0L
            val frameDurationMs = (frameLength * 1000L) / sampleRate
            var triggeredSnapshot: ShortArray? = null

            try {
                audioRecord.startRecording()
                while (wakeLoopRunning.get() && serviceActive.get() && !externallyPaused.get()) {
                    var readTotal = 0
                    while (readTotal < frameLength && wakeLoopRunning.get()) {
                        val read = audioRecord.read(frame, readTotal, frameLength - readTotal)
                        if (read <= 0) break
                        readTotal += read
                    }
                    if (readTotal < frameLength || !wakeLoopRunning.get()) break

                    // Write frame into circular RAM buffer (overwrites old audio immediately).
                    for (i in 0 until frameLength) {
                        ringBuffer[ringCursor] = frame[i]
                        ringCursor++
                        if (ringCursor >= ringCapacity) {
                            ringCursor = 0
                            ringFilled = true
                        }
                    }

                    val detected = if (engine != null) {
                        try {
                            engine.process(frame) >= 0
                        } catch (_: Throwable) {
                            false
                        }
                    } else {
                        val (rms, zcr) = analyzeFrame(frame)
                        val isSpeechLike = rms > maxOf(ambientRms * 3.8, 700.0) && zcr in 0.02..0.38
                        if (isSpeechLike) {
                            voicedStreakMs += frameDurationMs
                        } else {
                            ambientRms = ambientRms * 0.96 + rms * 0.04
                            voicedStreakMs = (voicedStreakMs - frameDurationMs).coerceAtLeast(0L)
                        }
                        if (voicedStreakMs >= FALLBACK_TRIGGER_MS) {
                            voicedStreakMs = 0L
                            true
                        } else {
                            false
                        }
                    }

                    if (detected) {
                        triggeredSnapshot = snapshotAndClearRing(ringBuffer, ringCursor, ringFilled)
                        break
                    }
                }
            } catch (_: Throwable) {
                // Loop exited due to service teardown or audio error.
            } finally {
                try {
                    audioRecord.stop()
                } catch (_: Throwable) {
                    // Ignore if already stopped.
                }
                audioRecord.release()
                ringBuffer.fill(0)
                wakeLoopRunning.set(false)
            }

            val snapshot = triggeredSnapshot
            if (snapshot != null && serviceActive.get() && !externallyPaused.get()) {
                mainHandler.post { handleWakeTriggered(snapshot) }
            }
        }.apply {
            isDaemon = true
            name = "JarvisWakeWordLoop"
            start()
        }
        wakeThread = worker
    }

    private fun stopWakeLoopBlocking() {
        wakeLoopRunning.set(false)
        val thread = wakeThread
        if (thread != null && thread !== Thread.currentThread()) {
            try {
                thread.join(350L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        wakeThread = null
    }

    private fun snapshotAndClearRing(
        ring: ShortArray,
        cursor: Int,
        filled: Boolean
    ): ShortArray {
        val out = if (filled) {
            ShortArray(ring.size).also { dest ->
                val tail = ring.size - cursor
                System.arraycopy(ring, cursor, dest, 0, tail)
                System.arraycopy(ring, 0, dest, tail, cursor)
            }
        } else {
            ring.copyOf(cursor)
        }
        ring.fill(0)
        return out
    }

    private fun analyzeFrame(frame: ShortArray): Pair<Double, Double> {
        var sumSq = 0.0
        var crossings = 0
        var prev = frame[0]
        for (i in frame.indices) {
            val s = frame[i]
            sumSq += s.toDouble() * s.toDouble()
            if (i > 0 && ((s >= 0 && prev < 0) || (s < 0 && prev >= 0))) crossings++
            prev = s
        }
        val rms = sqrt(sumSq / frame.size)
        val zcr = crossings.toDouble() / frame.size
        return rms to zcr
    }

    private fun handleWakeTriggered(wakePcm: ShortArray) {
        if (!serviceActive.get() || externallyPaused.get() || isCapturingCommand || isRunningCommand) {
            wakePcm.fill(0)
            return
        }

        // Gate with on-device Voice Lock before activating SpeechRecognizer or Gemini.
        if (voiceVerifier.isVoiceLockActive()) {
            val outcome = voiceVerifier.verifyPcm(wakePcm)
            wakePcm.fill(0)
            if (!outcome.accepted) {
                playTone(ToneGenerator.TONE_PROP_NACK, 160)
                session.postSystemNote(outcome.message)
                updatePhase(WakeWordPhase.REJECTED, outcome.message)
                mainHandler.postDelayed({
                    if (serviceActive.get() && !externallyPaused.get() && !isCapturingCommand) {
                        updatePhase(WakeWordPhase.IDLE_OFFLINE)
                        startWakeLoop()
                    }
                }, REJECT_COOLDOWN_MS)
                return
            }
        } else {
            wakePcm.fill(0)
        }

        acquireWorkWakeLock()
        playTone(ToneGenerator.TONE_PROP_BEEP, 120)
        // Brief pause after chime so the beep doesn't leak into SpeechRecognizer.
        mainHandler.postDelayed({ startSingleShotCommandRecognizer() }, POST_CHIME_DELAY_MS)
    }

    private fun startSingleShotCommandRecognizer() {
        if (!serviceActive.get() || externallyPaused.get()) {
            releaseWorkWakeLock()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            session.postSystemNote("No speech recognition service available on this device.")
            releaseWorkWakeLock()
            updatePhase(WakeWordPhase.IDLE_OFFLINE)
            startWakeLoop()
            return
        }

        releaseCommandRecognizer()
        val language = session.uiState.value.selectedLanguage
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.sttLocaleTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.sttLocaleTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        isCapturingCommand = true
        updatePhase(WakeWordPhase.CAPTURING_COMMAND)
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(commandListener)
            startListening(intent)
        }
    }

    private fun releaseCommandRecognizer() {
        isCapturingCommand = false
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Throwable) {
            // Safe to ignore on teardown.
        }
        speechRecognizer = null
    }

    private fun executeCapturedCommand(command: String) {
        releaseCommandRecognizer()
        session.onInputChange("")
        isRunningCommand = true
        updatePhase(WakeWordPhase.PROCESSING, "Running: ${command.take(40)}")

        session.submitCommand(
            rawCommand = command,
            forceSpeak = true,
            onFinished = { reply ->
                isRunningCommand = false
                if (!serviceActive.get()) {
                    releaseWorkWakeLock()
                    return@submitCommand
                }
                if (reply.isNotBlank()) {
                    speakAndThen(reply) {
                        releaseWorkWakeLock()
                        if (serviceActive.get() && !externallyPaused.get()) {
                            updatePhase(WakeWordPhase.IDLE_OFFLINE)
                            startWakeLoop()
                        }
                    }
                } else {
                    releaseWorkWakeLock()
                    if (!externallyPaused.get()) {
                        updatePhase(WakeWordPhase.IDLE_OFFLINE)
                        startWakeLoop()
                    }
                }
            }
        )
    }

    private fun speakAndThen(rawMessage: String, onDone: () -> Unit) {
        val cleanText = rawMessage.replace(Regex("[*_`#]+"), "").trim()
        val tts = textToSpeech
        if (!ttsReady || tts == null || cleanText.isEmpty()) {
            onDone()
            return
        }

        VoiceSettingsStore.getInstance(this).applyToTts(
            tts = tts,
            replyText = cleanText,
            selectedLanguage = session.uiState.value.selectedLanguage
        )

        isSpeaking = true
        pendingAfterSpeak = onDone
        updatePhase(WakeWordPhase.SPEAKING)

        val utteranceId = "jarvis-ww-${UUID.randomUUID()}"
        cancelTtsWatchdog()
        val fallbackMs = (cleanText.length * 90L + 3_000L).coerceIn(4_000L, 35_000L)
        ttsWatchdogRunnable = Runnable { handleSpeechFinished() }
            .also { mainHandler.postDelayed(it, fallbackMs) }

        val queued = tts.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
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

    private fun playTone(toneType: Int, durationMs: Int) {
        try {
            toneGenerator?.startTone(toneType, durationMs)
        } catch (_: Throwable) {
            // Non-critical chime.
        }
    }

    private fun acquireWorkWakeLock() {
        try {
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(WORK_WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (_: Throwable) {
            // Safe to continue.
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

    private fun stopWakeService() {
        serviceActive.set(false)
        isServiceRunning = false
        pendingAfterSpeak = null
        isSpeaking = false
        isRunningCommand = false
        cancelTtsWatchdog()
        stopWakeLoopBlocking()
        releaseCommandRecognizer()
        textToSpeech?.stop()
        releaseWorkWakeLock()
        session.setWakeWordState(enabled = false, phase = WakeWordPhase.OFF)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        serviceActive.set(false)
        isServiceRunning = false
        cancelTtsWatchdog()
        stopWakeLoopBlocking()
        releaseCommandRecognizer()
        try {
            porcupine?.delete()
        } catch (_: Throwable) {
            // Ignore teardown errors.
        }
        porcupine = null
        toneGenerator?.release()
        toneGenerator = null
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        releaseWorkWakeLock()
        session.setWakeWordState(enabled = false, phase = WakeWordPhase.OFF)
        super.onDestroy()
    }

    private val commandListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            releaseCommandRecognizer()
            session.onInputChange("")
            releaseWorkWakeLock()
            if (serviceActive.get() && !externallyPaused.get() && !isRunningCommand) {
                updatePhase(WakeWordPhase.IDLE_OFFLINE)
                startWakeLoop()
            }
        }

        override fun onResults(results: Bundle?) {
            val spoken = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                executeCapturedCommand(spoken)
            } else {
                releaseCommandRecognizer()
                session.onInputChange("")
                releaseWorkWakeLock()
                if (serviceActive.get() && !externallyPaused.get()) {
                    updatePhase(WakeWordPhase.IDLE_OFFLINE)
                    startWakeLoop()
                }
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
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
        const val PLACEHOLDER_PICOVOICE_KEY = "YOUR_PICOVOICE_ACCESS_KEY_HERE"

        private const val CHANNEL_ID = "jarvis_wake_word"
        private const val NOTIFICATION_ID = 2042
        private const val ACTION_START = "com.jarvis.agent.action.WAKE_WORD_START"
        private const val ACTION_STOP = "com.jarvis.agent.action.WAKE_WORD_STOP"
        private const val ACTION_PAUSE_MIC = "com.jarvis.agent.action.WAKE_WORD_PAUSE_MIC"
        private const val ACTION_RESUME_MIC = "com.jarvis.agent.action.WAKE_WORD_RESUME_MIC"
        private const val ACTION_SPEAK_TEXT = "com.jarvis.agent.action.WAKE_WORD_SPEAK"
        private const val EXTRA_SPEAK_TEXT = "extra_speak_text"

        private const val PORCUPINE_SENSITIVITY = 0.65f
        private const val FALLBACK_FRAME_SIZE = 512
        private const val FALLBACK_TRIGGER_MS = 320L
        private const val POST_CHIME_DELAY_MS = 180L
        private const val REJECT_COOLDOWN_MS = 1_200L
        private const val TTS_SPEECH_RATE = 1.1f
        private const val WORK_WAKE_LOCK_TIMEOUT_MS = 45_000L

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, WakeWordService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            if (!isServiceRunning) return
            val intent = Intent(context, WakeWordService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }

        fun pauseForExternalMic(context: Context) {
            if (!isServiceRunning) return
            val intent = Intent(context, WakeWordService::class.java).apply { action = ACTION_PAUSE_MIC }
            context.startService(intent)
        }

        fun resumeAfterExternalMic(context: Context) {
            if (!isServiceRunning) return
            val intent = Intent(context, WakeWordService::class.java).apply { action = ACTION_RESUME_MIC }
            context.startService(intent)
        }

        fun speakText(context: Context, text: String) {
            if (!isServiceRunning || text.isBlank()) return
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_SPEAK_TEXT
                putExtra(EXTRA_SPEAK_TEXT, text)
            }
            context.startService(intent)
        }
    }
}
