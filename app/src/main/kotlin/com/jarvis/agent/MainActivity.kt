package com.jarvis.agent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.agent.agent.AppLanguage
import com.jarvis.agent.agent.JarvisSession
import com.jarvis.agent.service.JarvisAccessibilityService
import com.jarvis.agent.service.ShizukuManager
import com.jarvis.agent.service.WakeWordService
import com.jarvis.agent.ui.JarvisRootShell
import com.jarvis.agent.ui.JarvisViewModel
import com.jarvis.agent.ui.OnboardingScreen
import com.jarvis.agent.ui.OnboardingStatus
import com.jarvis.agent.ui.theme.JarvisTheme

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private val viewModel: JarvisViewModel by viewModels()
    private lateinit var shizukuManager: ShizukuManager

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady: Boolean = false
    private var pendingMicAction: PendingMicAction = PendingMicAction.NONE
    private var permissionsRevision = mutableIntStateOf(0)

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionsRevision.intValue++
        val action = pendingMicAction
        pendingMicAction = PendingMicAction.NONE
        if (!granted) {
            if (action != PendingMicAction.ONBOARDING_ONLY) {
                viewModel.postSystemNote("Microphone permission denied. Voice features require RECORD_AUDIO access.")
            }
            return@registerForActivityResult
        }
        when (action) {
            PendingMicAction.WAKE_WORD_START -> requestNotificationsAndStartWakeWord()
            PendingMicAction.PUSH_TO_TALK -> startPushToTalkWithOptionalVoiceLock()
            PendingMicAction.ENROLL_VOICE -> enrollVoiceSample()
            PendingMicAction.TEST_VOICE -> testVoiceSample()
            PendingMicAction.ONBOARDING_ONLY, PendingMicAction.NONE -> Unit
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        permissionsRevision.intValue++
        WakeWordService.start(this)
    }

    private val onboardingPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        permissionsRevision.intValue++
    }

    private val onboardingMultiPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        permissionsRevision.intValue++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        shizukuManager = ShizukuManager.getInstance(this).apply { initialize() }
        JarvisSession.getInstance(this).prewarm()
        textToSpeech = TextToSpeech(this, this)

        setContent {
            JarvisTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val voiceLockState by viewModel.voiceLockState.collectAsStateWithLifecycle()
                val serviceInstance by JarvisAccessibilityService.instance.collectAsStateWithLifecycle()
                val shizukuRunning by shizukuManager.isShizukuRunning.collectAsStateWithLifecycle()
                val shizukuAuthorized by shizukuManager.hasPermission.collectAsStateWithLifecycle()
                val shizukuBound by shizukuManager.isServiceBound.collectAsStateWithLifecycle()
                val permTick by permissionsRevision

                var showOnboarding by remember {
                    mutableStateOf(!viewModel.isOnboardingCompleted())
                }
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
                            permissionsRevision.intValue++
                            shizukuManager.refreshStatus()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                if (showOnboarding) {
                    val onboardingStatus = remember(
                        permTick,
                        serviceInstance,
                        enabledInSettings,
                        shizukuRunning,
                        shizukuAuthorized,
                        shizukuBound,
                        shizukuInstalled
                    ) {
                        OnboardingStatus(
                            hasMicPermission = hasMicPermission(),
                            hasContactsPermission = hasContactsPermission(),
                            hasNotificationsPermission = hasNotificationsPermission(),
                            accessibilityConnected = serviceInstance != null,
                            accessibilityEnabledInSettings = enabledInSettings,
                            shizukuRunning = shizukuRunning,
                            shizukuAuthorized = shizukuAuthorized,
                            shizukuBound = shizukuBound,
                            shizukuInstalled = shizukuInstalled
                        )
                    }

                    OnboardingScreen(
                        status = onboardingStatus,
                        onRequestMic = {
                            pendingMicAction = PendingMicAction.ONBOARDING_ONLY
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onRequestContacts = {
                            onboardingPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                        },
                        onRequestNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                onboardingPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onRequestAllCore = ::requestAllCorePermissions,
                        onOpenAccessibilitySettings = ::openAccessibilitySettings,
                        onOpenAppInfoSettings = ::openAppInfoSettings,
                        onRequestShizukuPermission = shizukuManager::requestPermission,
                        onOpenShizukuApp = ::openShizukuApp,
                        onFinish = {
                            viewModel.markOnboardingCompleted()
                            showOnboarding = false
                        }
                    )
                } else {
                    JarvisRootShell(
                        state = state,
                        voiceLockState = voiceLockState,
                        serviceConnected = serviceInstance != null,
                        serviceEnabledInSettings = enabledInSettings,
                        shizukuRunning = shizukuRunning,
                        shizukuAuthorized = shizukuAuthorized,
                        shizukuBound = shizukuBound,
                        shizukuInstalled = shizukuInstalled,
                        onOpenSetup = { showOnboarding = true },
                        onOpenAccessibilitySettings = ::openAccessibilitySettings,
                        onRequestShizukuPermission = shizukuManager::requestPermission,
                        onBindShizukuService = shizukuManager::bindShellService,
                        onOpenShizukuApp = ::openShizukuApp,
                        onWakeWordToggle = ::handleWakeWordToggle,
                        onLanguageSelected = viewModel::setLanguage,
                        onInputChange = viewModel::onInputChange,
                        onSendClick = { submitAndSpeak() },
                        onQuickPrompt = { prompt -> submitAndSpeak(prompt) },
                        onMicToggle = ::handleMicToggle,
                        onTtsToggle = ::handleTtsToggle,
                        onClearChat = {
                            stopSpeaking()
                            viewModel.clearConversation()
                        },
                        onVoiceLockToggle = viewModel::setVoiceLockEnabled,
                        onEnrollSample = ::handleEnrollSampleClick,
                        onTestVoice = ::handleTestVoiceClick,
                        onThresholdChange = viewModel::setVoiceLockThreshold,
                        onResetVoiceprint = viewModel::resetVoiceprint
                    )
                }
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val langResult = textToSpeech?.setLanguage(AppLanguage.LOCALE_EN_IN)
            ttsReady = langResult != TextToSpeech.LANG_MISSING_DATA &&
                langResult != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) {
                textToSpeech?.setSpeechRate(TTS_SPEECH_RATE)
            }
        } else {
            ttsReady = false
        }
    }

    private fun handleWakeWordToggle(enable: Boolean) {
        if (!enable) {
            WakeWordService.stop(this)
            return
        }
        stopVoiceCapture()
        stopSpeaking()
        if (hasMicPermission()) {
            requestNotificationsAndStartWakeWord()
        } else {
            pendingMicAction = PendingMicAction.WAKE_WORD_START
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun requestNotificationsAndStartWakeWord() {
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
        WakeWordService.start(this)
    }

    private fun handleMicToggle() {
        if (viewModel.uiState.value.isListening) {
            stopVoiceCapture()
            WakeWordService.resumeAfterExternalMic(this)
            return
        }
        stopSpeaking()
        if (hasMicPermission()) {
            startPushToTalkWithOptionalVoiceLock()
        } else {
            pendingMicAction = PendingMicAction.PUSH_TO_TALK
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startPushToTalkWithOptionalVoiceLock() {
        if (!viewModel.isVoiceLockActive()) {
            WakeWordService.pauseForExternalMic(this)
            beginVoiceCapture()
            return
        }

        viewModel.verifyLiveSpeaker(
            onPauseMic = { WakeWordService.pauseForExternalMic(this) },
            onResumeMic = { WakeWordService.resumeAfterExternalMic(this) },
            onResult = { outcome ->
                if (outcome.accepted) {
                    beginVoiceCapture()
                } else {
                    viewModel.postSystemNote(outcome.message)
                }
            }
        )
    }

    private fun handleEnrollSampleClick() {
        if (hasMicPermission()) {
            enrollVoiceSample()
        } else {
            pendingMicAction = PendingMicAction.ENROLL_VOICE
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun handleTestVoiceClick() {
        if (hasMicPermission()) {
            testVoiceSample()
        } else {
            pendingMicAction = PendingMicAction.TEST_VOICE
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun enrollVoiceSample() {
        stopVoiceCapture()
        viewModel.enrollVoiceSample(
            onPauseMic = { WakeWordService.pauseForExternalMic(this) },
            onResumeMic = { WakeWordService.resumeAfterExternalMic(this) }
        )
    }

    private fun testVoiceSample() {
        stopVoiceCapture()
        viewModel.testVoice(
            onPauseMic = { WakeWordService.pauseForExternalMic(this) },
            onResumeMic = { WakeWordService.resumeAfterExternalMic(this) }
        )
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasContactsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasNotificationsPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestAllCorePermissions() {
        val missing = buildList {
            if (!hasMicPermission()) add(Manifest.permission.RECORD_AUDIO)
            if (!hasContactsPermission()) add(Manifest.permission.READ_CONTACTS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationsPermission()) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (missing.isNotEmpty()) {
            onboardingMultiPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun openAppInfoSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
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

    private fun submitAndSpeak(promptOverride: String? = null) {
        stopVoiceCapture()
        WakeWordService.resumeAfterExternalMic(this)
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
        if (WakeWordService.isServiceRunning) {
            WakeWordService.speakText(this, message)
            return
        }
        val tts = textToSpeech
        if (!ttsReady || tts == null) return
        val cleanText = message.replace(Regex("[*_`#]+"), "").trim()
        if (cleanText.isEmpty()) return

        val targetLocale = AppLanguage.resolveTtsLocale(
            replyText = cleanText,
            selected = viewModel.uiState.value.selectedLanguage
        )
        val langResult = tts.setLanguage(targetLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(AppLanguage.LOCALE_EN_IN)
        }
        tts.setSpeechRate(TTS_SPEECH_RATE)
        tts.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "jarvis-reply")
    }

    private fun stopSpeaking() {
        textToSpeech?.stop()
    }

    private fun beginVoiceCapture() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            viewModel.postSystemNote("No speech recognition service is available on this device.")
            WakeWordService.resumeAfterExternalMic(this)
            return
        }

        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(voiceListener)
            }
        }

        val language = viewModel.uiState.value.selectedLanguage
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.sttLocaleTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.sttLocaleTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        viewModel.setListening(true)
        speechRecognizer?.startListening(intent)
    }

    private fun stopVoiceCapture() {
        if (viewModel.uiState.value.isListening) {
            speechRecognizer?.cancel()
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
            WakeWordService.resumeAfterExternalMic(this@MainActivity)
            val reason = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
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
            } else {
                WakeWordService.resumeAfterExternalMic(this@MainActivity)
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

    private enum class PendingMicAction {
        NONE,
        ONBOARDING_ONLY,
        WAKE_WORD_START,
        PUSH_TO_TALK,
        ENROLL_VOICE,
        TEST_VOICE
    }

    companion object {
        private const val TTS_SPEECH_RATE = 1.1f
    }
}
