package com.jarvis.agent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.agent.service.HandsFreeService
import com.jarvis.agent.service.JarvisAccessibilityService
import com.jarvis.agent.service.ShizukuManager
import com.jarvis.agent.ui.JarvisDashboard
import com.jarvis.agent.ui.JarvisViewModel
import com.jarvis.agent.ui.theme.JarvisTheme
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private val viewModel: JarvisViewModel by viewModels()
    private lateinit var shizukuManager: ShizukuManager

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady: Boolean = false
    private var pendingHandsFreeStart: Boolean = false

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingHandsFreeStart) {
                pendingHandsFreeStart = false
                requestNotificationsAndStartHandsFree()
            } else {
                beginVoiceCapture()
            }
        } else {
            pendingHandsFreeStart = false
            viewModel.postSystemNote("Microphone permission denied. Voice input requires RECORD_AUDIO access.")
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Foreground microphone service can still run even if notification display is declined.
        HandsFreeService.start(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        shizukuManager = ShizukuManager.getInstance(this).apply { initialize() }
        com.jarvis.agent.agent.JarvisSession.getInstance(this).prewarm()
        textToSpeech = TextToSpeech(this, this)

        setContent {
            JarvisTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val serviceInstance by JarvisAccessibilityService.instance.collectAsStateWithLifecycle()
                val shizukuRunning by shizukuManager.isShizukuRunning.collectAsStateWithLifecycle()
                val shizukuAuthorized by shizukuManager.hasPermission.collectAsStateWithLifecycle()
                val shizukuBound by shizukuManager.isServiceBound.collectAsStateWithLifecycle()

                var enabledInSettings by remember {
                    mutableStateOf(JarvisAccessibilityService.isEnabledInSettings(this@MainActivity))
                }
                var shizukuInstalled by remember {
                    mutableStateOf(isPackageInstalled(ShizukuManager.SHIZUKU_PACKAGE_NAME))
                }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            enabledInSettings = JarvisAccessibilityService.isEnabledInSettings(this@MainActivity)
                            shizukuInstalled = isPackageInstalled(ShizukuManager.SHIZUKU_PACKAGE_NAME)
                            shizukuManager.refreshStatus()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                JarvisDashboard(
                    state = state,
                    serviceConnected = serviceInstance != null,
                    serviceEnabledInSettings = enabledInSettings,
                    shizukuRunning = shizukuRunning,
                    shizukuAuthorized = shizukuAuthorized,
                    shizukuBound = shizukuBound,
                    shizukuInstalled = shizukuInstalled,
                    onOpenAccessibilitySettings = ::openAccessibilitySettings,
                    onRequestShizukuPermission = shizukuManager::requestPermission,
                    onBindShizukuService = shizukuManager::bindShellService,
                    onOpenShizukuApp = ::openShizukuApp,
                    onHandsFreeToggle = ::handleHandsFreeToggle,
                    onInputChange = viewModel::onInputChange,
                    onSendClick = { submitAndSpeak() },
                    onQuickPrompt = { prompt -> submitAndSpeak(prompt) },
                    onMicToggle = ::handleMicToggle,
                    onTtsToggle = ::handleTtsToggle,
                    onClearChat = {
                        stopSpeaking()
                        viewModel.clearConversation()
                    }
                )
            }
        }
    }

    private fun handleHandsFreeToggle(enable: Boolean) {
        if (!enable) {
            HandsFreeService.stop(this)
            return
        }
        stopVoiceCapture()
        stopSpeaking()
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (hasMic) {
            requestNotificationsAndStartHandsFree()
        } else {
            pendingHandsFreeStart = true
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun requestNotificationsAndStartHandsFree() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNotif = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasNotif) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        HandsFreeService.start(this)
    }

    private fun isPackageInstalled(packageName: String): Boolean {
        return packageManager.getLaunchIntentForPackage(packageName) != null
    }

    private fun openShizukuApp() {
        val intent = packageManager.getLaunchIntentForPackage(ShizukuManager.SHIZUKU_PACKAGE_NAME)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } else {
            viewModel.postSystemNote("Shizuku app is not installed on this device.")
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val langResult = textToSpeech?.setLanguage(Locale.getDefault())
            ttsReady = langResult != TextToSpeech.LANG_MISSING_DATA &&
                langResult != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) {
                textToSpeech?.setSpeechRate(TTS_SPEECH_RATE)
            }
        } else {
            ttsReady = false
        }
    }

    private fun submitAndSpeak(promptOverride: String? = null) {
        stopVoiceCapture()
        if (promptOverride != null) {
            viewModel.submitCommand(rawCommand = promptOverride, onSpeakReply = ::speakOut)
        } else {
            viewModel.submitCommand(onSpeakReply = ::speakOut)
        }
    }

    private fun handleTtsToggle() {
        val enabled = viewModel.toggleTts()
        if (!enabled) {
            stopSpeaking()
        }
    }

    private fun speakOut(message: String) {
        if (HandsFreeService.isServiceRunning) {
            HandsFreeService.speakText(this, message)
            return
        }
        if (!ttsReady) return
        val cleanText = message.replace(Regex("[*_`#]+"), "").trim()
        if (cleanText.isEmpty()) return
        textToSpeech?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "jarvis-reply")
    }

    private fun stopSpeaking() {
        textToSpeech?.stop()
    }

    private fun handleMicToggle() {
        if (HandsFreeService.isServiceRunning) {
            HandsFreeService.triggerCommand(this)
            return
        }
        if (viewModel.uiState.value.isListening) {
            stopVoiceCapture()
            return
        }
        stopSpeaking()
        val hasPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (hasPermission) {
            beginVoiceCapture()
        } else {
            pendingHandsFreeStart = false
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun beginVoiceCapture() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            viewModel.postSystemNote("No speech recognition service is available on this device.")
            return
        }

        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(voiceListener)
            }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        viewModel.setListening(true)
        speechRecognizer?.startListening(intent)
    }

    private fun stopVoiceCapture() {
        if (viewModel.uiState.value.isListening) {
            speechRecognizer?.stopListening()
            viewModel.setListening(false)
        }
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private val voiceListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            viewModel.setListening(true)
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            viewModel.setListening(false)
        }

        override fun onError(error: Int) {
            viewModel.setListening(false)
            val reason = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH -> null
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network error."
                SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                else -> "Voice recognition failed (code $error)."
            }
            if (reason != null) {
                viewModel.postSystemNote(reason)
            }
        }

        override fun onResults(results: Bundle?) {
            viewModel.setListening(false)
            val spoken = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                viewModel.submitCommand(rawCommand = spoken, onSpeakReply = ::speakOut)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
            if (!partial.isNullOrBlank()) {
                viewModel.onInputChange(partial)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        super.onDestroy()
    }

    companion object {
        private const val TTS_SPEECH_RATE = 1.1f
    }
}
