package com.jarvis.agent

import android.Manifest
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.agent.agent.JarvisSession
import com.jarvis.agent.agent.VoiceOption
import com.jarvis.agent.agent.VoicePreset
import com.jarvis.agent.agent.VoiceSettingsStore
import com.jarvis.agent.glyph.GlyphController
import com.jarvis.agent.security.ApiKeyManager
import com.jarvis.agent.security.CrashLogger
import com.jarvis.agent.service.ArcReactorState
import com.jarvis.agent.service.ArcReactorWallpaperService
import com.jarvis.agent.service.EssentialVoiceController
import com.jarvis.agent.service.JarvisAccessibilityService
import com.jarvis.agent.service.JarvisNotificationListener
import com.jarvis.agent.service.JarvisNowBarService
import com.jarvis.agent.service.ReactorMode
import com.jarvis.agent.service.ReactorTheme
import com.jarvis.agent.service.ShizukuManager
import com.jarvis.agent.service.WakeWordService
import com.jarvis.agent.ui.ApiKeySetupScreen
import com.jarvis.agent.ui.BootDiagnosticItem
import com.jarvis.agent.ui.BootSplashOverlay
import com.jarvis.agent.ui.DiagnosticScanScreen
import com.jarvis.agent.ui.JarvisRootShell
import com.jarvis.agent.ui.JarvisViewModel
import com.jarvis.agent.ui.OnboardingScreen
import com.jarvis.agent.ui.OnboardingStatus
import com.jarvis.agent.ui.theme.JarvisColors
import com.jarvis.agent.ui.theme.JarvisTheme

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private val viewModel: JarvisViewModel by viewModels()
    private lateinit var shizukuManager: ShizukuManager
    private lateinit var voiceSettingsStore: VoiceSettingsStore
    private lateinit var glyphController: GlyphController

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady: Boolean = false
    private val stopMainTtsCallback: () -> Unit = {
        runCatching { textToSpeech?.stop() }
        ArcReactorState.setMode(ReactorMode.IDLE)
        runCatching { if (::glyphController.isInitialized) glyphController.onIdle() }
    }
    private var pendingMicAction: PendingMicAction = PendingMicAction.NONE
    private var permissionsRevision = mutableIntStateOf(0)
    private var availableVoicesState = mutableStateOf<List<VoiceOption>>(emptyList())
    private var activeVoiceLabelState = mutableStateOf("Initializing voice engine…")

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        permissionsRevision.intValue++
    }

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
        CrashLogger.install(this)
        runCatching {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            )
        }

        shizukuManager = ShizukuManager.getInstance(this).apply { runCatching { initialize() } }
        voiceSettingsStore = VoiceSettingsStore.getInstance(this)
        glyphController = GlyphController.getInstance(this).apply { runCatching { initialize() } }
        runCatching { ArcReactorState.loadTheme(this) }
        runCatching { JarvisSession.getInstance(this).prewarm() }
        textToSpeech = runCatching { TextToSpeech(this, this) }.getOrNull()
        EssentialVoiceController.registerTtsStopper(stopMainTtsCallback)

        if (runCatching { viewModel.silentUpdateCheck.value }.getOrDefault(false)) {
            runCatching { viewModel.checkForUpdates(silent = true) }
        }
        if (intent?.getBooleanExtra(EXTRA_AUTO_LISTEN, false) == true) {
            window.decorView.post {
                if (hasMicPermission()) startPushToTalkWithOptionalVoiceLock()
            }
        }

        setContent {
            val activeMatrix by viewModel.activeMatrix.collectAsStateWithLifecycle()
            val encryptionState by viewModel.encryptionState.collectAsStateWithLifecycle()
            val modesState by viewModel.modesState.collectAsStateWithLifecycle()
            val essentialShizukuNote by viewModel.essentialShizukuNote.collectAsStateWithLifecycle()
            val customization by viewModel.customization.collectAsStateWithLifecycle()

            // Dynamically apply/clear FLAG_SECURE so chats & commands stay hidden in Recents/screenshots when enabled.
            LaunchedEffect(encryptionState.encryptionEnabled, encryptionState.blockScreenshots) {
                val shouldSecure = encryptionState.encryptionEnabled && encryptionState.blockScreenshots
                if (shouldSecure) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            JarvisTheme(
                matrix = activeMatrix,
                customization = customization,
                customAccentArgb = customization.customAccentArgb,
                useDynamicColor = customization.useDynamicColor,
                fontFamily = customization.fontFamily
            ) {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val voiceLockState by viewModel.voiceLockState.collectAsStateWithLifecycle()
                val apiKeyState by viewModel.apiKeyState.collectAsStateWithLifecycle()
                val apiKeyValidating by viewModel.apiKeyValidating.collectAsStateWithLifecycle()
                val apiKeyFeedback by viewModel.apiKeyFeedback.collectAsStateWithLifecycle()
                val customAliases by viewModel.customAliases.collectAsStateWithLifecycle()
                val updateStatus by viewModel.updateStatus.collectAsStateWithLifecycle()
                val silentUpdateCheck by viewModel.silentUpdateCheck.collectAsStateWithLifecycle()
                val voiceSettings by voiceSettingsStore.settings.collectAsStateWithLifecycle()
                val reactorTheme by ArcReactorState.theme.collectAsStateWithLifecycle()
                val reactorMode by ArcReactorState.mode.collectAsStateWithLifecycle()
                val reactorChatOpacity by ArcReactorState.chatOpacity.collectAsStateWithLifecycle()
                val nowBarRunning by JarvisNowBarService.isRunning.collectAsStateWithLifecycle()
                val notifSnapshot by JarvisNotificationListener.snapshot.collectAsStateWithLifecycle()
                val glyphStatus by glyphController.status.collectAsStateWithLifecycle()
                val glyphPattern by glyphController.activePattern.collectAsStateWithLifecycle()
                val glyphNote by glyphController.lastNote.collectAsStateWithLifecycle()
                val serviceInstance by JarvisAccessibilityService.instance.collectAsStateWithLifecycle()
                val shizukuRunning by shizukuManager.isShizukuRunning.collectAsStateWithLifecycle()
                val shizukuAuthorized by shizukuManager.hasPermission.collectAsStateWithLifecycle()
                val shizukuBound by shizukuManager.isServiceBound.collectAsStateWithLifecycle()
                val permTick by permissionsRevision
                val availableVoices by availableVoicesState
                val activeVoiceLabel by activeVoiceLabelState

                var lastCrashReport by remember { mutableStateOf(CrashLogger.readLastCrash(this@MainActivity)) }
                var showBootSplash by remember { mutableStateOf(true) }
                var showDiagnosticScan by remember { mutableStateOf(false) }
                var offlineOnlyMode by remember { mutableStateOf(false) }
                var showApiKeySettings by remember { mutableStateOf(false) }
                var showOnboarding by remember {
                    mutableStateOf(runCatching { !viewModel.isOnboardingCompleted() }.getOrDefault(false))
                }
                var enabledInSettings by remember {
                    mutableStateOf(runCatching { JarvisAccessibilityService.isEnabledInSettings(this@MainActivity) }.getOrDefault(false))
                }
                var overlayGranted by remember {
                    mutableStateOf(runCatching { Settings.canDrawOverlays(this@MainActivity) }.getOrDefault(false))
                }
                var notifListenerEnabled by remember {
                    mutableStateOf(runCatching { JarvisNotificationListener.isEnabledInSettings(this@MainActivity) }.getOrDefault(false))
                }
                var shizukuInstalled by remember {
                    mutableStateOf(runCatching { isPackageInstalled(ShizukuManager.SHIZUKU_PACKAGE_NAME) }.getOrDefault(false))
                }

                LaunchedEffect(Unit) {
                    viewModel.openScanEvents.collect {
                        showDiagnosticScan = true
                    }
                }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            enabledInSettings = runCatching { JarvisAccessibilityService.isEnabledInSettings(this@MainActivity) }.getOrDefault(false)
                            overlayGranted = runCatching { Settings.canDrawOverlays(this@MainActivity) }.getOrDefault(false)
                            notifListenerEnabled = runCatching { JarvisNotificationListener.isEnabledInSettings(this@MainActivity) }.getOrDefault(false)
                            shizukuInstalled = runCatching { isPackageInstalled(ShizukuManager.SHIZUKU_PACKAGE_NAME) }.getOrDefault(false)
                            permissionsRevision.intValue++
                            runCatching { shizukuManager.refreshStatus() }
                            runCatching { viewModel.refreshDiagnosticsSnapshot() }
                            refreshVoiceMetadata()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                if (lastCrashReport != null) {
                    val reportText = lastCrashReport.orEmpty()
                    val clipboard = LocalClipboardManager.current
                    AlertDialog(
                        onDismissRequest = { lastCrashReport = null },
                        containerColor = JarvisColors.Surface,
                        titleContentColor = JarvisColors.ErrorRed,
                        textContentColor = JarvisColors.TextSecondary,
                        title = { Text("Last Crash Report") },
                        text = {
                            Box(
                                modifier = Modifier
                                    .heightIn(max = 320.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                Text(
                                    text = reportText,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = JarvisColors.TextPrimary
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(reportText))
                            }) {
                                Text("Copy", color = JarvisColors.Accent)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                CrashLogger.clearLastCrash(this@MainActivity)
                                lastCrashReport = null
                            }) {
                                Text("Dismiss & Clear", color = JarvisColors.TextSecondary)
                            }
                        }
                    )
                }

                Box(modifier = Modifier.fillMaxSize()) {

                when {
                    !apiKeyState.loaded -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(JarvisColors.Background),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = JarvisColors.Accent)
                        }
                    }

                    showApiKeySettings || (!apiKeyState.hasKey && !offlineOnlyMode) -> {
                        ApiKeySetupScreen(
                            apiKeyState = apiKeyState,
                            isValidating = apiKeyValidating,
                            feedbackMessage = apiKeyFeedback?.first,
                            feedbackIsError = apiKeyFeedback?.second == true,
                            canDismiss = showApiKeySettings && (apiKeyState.hasKey || offlineOnlyMode),
                            onBack = {
                                viewModel.clearApiKeyFeedback()
                                showApiKeySettings = false
                            },
                            onGetFreeKey = ::openAiStudioKeyPage,
                            onValidateAndSave = { enteredKey ->
                                viewModel.validateAndSaveApiKey(enteredKey) {
                                    offlineOnlyMode = false
                                    showApiKeySettings = false
                                }
                            },
                            onWipeKey = {
                                viewModel.wipeApiKey()
                                offlineOnlyMode = true
                            },
                            onSkipToOffline = {
                                viewModel.clearApiKeyFeedback()
                                offlineOnlyMode = true
                                showApiKeySettings = false
                            }
                        )
                    }

                    showOnboarding -> {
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
                    }

                    else -> {
                        JarvisRootShell(
                            state = state,
                            activeMatrix = activeMatrix,
                            encryptionState = encryptionState,
                            modesState = modesState,
                            proactiveState = viewModel.proactiveState.collectAsStateWithLifecycle().value,
                            batteryDiagnostics = viewModel.batteryDiagnostics.collectAsStateWithLifecycle().value,
                            briefingGenerating = viewModel.briefingGenerating.collectAsStateWithLifecycle().value,
                            lastBriefingText = viewModel.lastBriefingText.collectAsStateWithLifecycle().value,
                            canvasState = viewModel.canvasState.collectAsStateWithLifecycle().value,
                            userMemories = viewModel.userMemories.collectAsStateWithLifecycle().value,
                            essentialShizukuNote = essentialShizukuNote,
                            customization = customization,
                            voiceLockState = voiceLockState,
                            voiceSettings = voiceSettings,
                            activeVoiceLabel = activeVoiceLabel,
                            availableVoices = availableVoices,
                            reactorTheme = reactorTheme,
                            reactorMode = reactorMode,
                            reactorChatOpacity = reactorChatOpacity,
                            nowBarRunning = nowBarRunning,
                            overlayPermissionGranted = overlayGranted,
                            notifListenerEnabled = notifListenerEnabled,
                            notifCachedCount = notifSnapshot.size,
                            customAliases = customAliases,
                            updateStatus = updateStatus,
                            silentUpdateCheck = silentUpdateCheck,
                            glyphSupported = glyphController.isSupportedDevice,
                            glyphStatus = glyphStatus,
                            glyphActivePattern = glyphPattern,
                            glyphNote = glyphNote,
                            serviceConnected = serviceInstance != null,
                            serviceEnabledInSettings = enabledInSettings,
                            shizukuRunning = shizukuRunning,
                            shizukuAuthorized = shizukuAuthorized,
                            shizukuBound = shizukuBound,
                            shizukuInstalled = shizukuInstalled,
                            onToggleCanvasLock = { viewModel.toggleCanvasLayoutLock() },
                            onUpdateCanvasSettings = viewModel::updateCanvasSettings,
                            onMoveCanvasTabOrder = viewModel::moveCanvasTabOrder,
                            onAddCanvasWidget = viewModel::addCanvasWidget,
                            onUpdateCanvasWidget = viewModel::updateCanvasWidget,
                            onCommitCanvasState = viewModel::commitCanvasState,
                            onBringCanvasWidgetToFront = viewModel::bringCanvasWidgetToFront,
                            onRemoveCanvasWidget = viewModel::removeCanvasWidget,
                            onImportCanvasImage = viewModel::importCanvasImage,
                            onResetCanvasDefaultLayout = viewModel::resetCanvasDefaultLayout,
                            onMorningBriefingToggle = viewModel::setMorningBriefingEnabled,
                            onMorningWindowChange = viewModel::setMorningWindow,
                            onTestMorningBriefing = {
                                viewModel.triggerManualBriefing(onSpeakReply = ::speakOut)
                            },
                            onWatchdogToggle = { enabled ->
                                viewModel.setWatchdogEnabled(enabled)
                                if (enabled) {
                                    com.jarvis.agent.monitor.SystemWatchdogService.start(this@MainActivity)
                                } else {
                                    com.jarvis.agent.monitor.SystemWatchdogService.stop(this@MainActivity)
                                }
                            },
                            onTempThresholdChange = viewModel::setTempThresholdCelsius,
                            onCoolDownNow = viewModel::coolDownNow,
                            onRepeatCallerToggle = viewModel::setRepeatCallerBreakthrough,
                            onAddVipContact = viewModel::addVipContact,
                            onRemoveVipContact = viewModel::removeVipContact,
                            onDeleteMemory = viewModel::deleteUserMemory,
                            onClearAllMemories = viewModel::clearAllUserMemories,
                            onVoiceBargeInToggle = viewModel::setVoiceBargeInEnabled,
                            onEncryptionToggle = viewModel::setEncryptionEnabled,
                            onBlockScreenshotsToggle = viewModel::setBlockScreenshots,
                            onWipeEncryptedHistory = {
                                stopSpeaking()
                                viewModel.wipeEncryptedHistory()
                            },
                            onAddBlockedPackage = viewModel::addStudyBlockedPackage,
                            onRemoveBlockedPackage = viewModel::removeStudyBlockedPackage,
                            onResetBlockedPackages = viewModel::resetStudyBlockedPackages,
                            onEssentialKeyEnabledToggle = viewModel::setEssentialKeyEnabled,
                            onEssentialKeyOnlyToggle = viewModel::setEssentialKeyOnlyMode,
                            onEssentialKeyTriggerModeChange = viewModel::setEssentialKeyTriggerMode,
                            onDetectEssentialKeyClick = viewModel::startDetectingEssentialKey,
                            onCancelDetectEssentialKeyClick = viewModel::cancelDetectingEssentialKey,
                            onClearDetectedEssentialKey = viewModel::clearDetectedEssentialKey,
                            onFreeEssentialKeyClick = viewModel::freeEssentialKeyViaShizuku,
                            onRestoreEssentialSpaceClick = viewModel::restoreEssentialSpaceViaShizuku,
                            onSelectMatrix = { chosen ->
                                viewModel.selectMatrix(chosen)
                                refreshVoiceMetadata()
                            },
                            onSelectThemePreset = viewModel::selectThemePreset,
                            onSelectGradientPreset = viewModel::setGradientPreset,
                            onGlassBlurChange = viewModel::setGlassBlurIntensity,
                            onCardOpacityChange = viewModel::setCardOpacity,
                            onCornerRadiusChange = viewModel::setCornerRadius,
                            onGradientGlowToggle = viewModel::setVibrantGradientGlow,
                            onCustomAccentChange = viewModel::setCustomAccent,
                            onDynamicColorToggle = viewModel::setUseDynamicColor,
                            onFontSelected = viewModel::setFontFamily,
                            onResetToMatrixDefault = viewModel::resetToMatrixDefault,
                            onMicSensitivityChange = viewModel::setMicSensitivity,
                            onPauseLowBatteryChange = viewModel::setPauseWakeOnLowBattery,
                            onReactiveGlyphToggle = viewModel::setReactiveGlyphEnabled,
                            onGlyphVibeSelected = viewModel::setGlyphVibe,
                            onTriggerProtocol = { protocol ->
                                viewModel.triggerProtocol(protocol, onSpeakReply = ::speakOut)
                            },
                            onOpenDiagnosticScan = { showDiagnosticScan = true },
                            onOpenApiKeySettings = {
                                viewModel.clearApiKeyFeedback()
                                showApiKeySettings = true
                            },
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
                            onResetVoiceprint = viewModel::resetVoiceprint,
                            onSelectVoicePreset = { preset ->
                                voiceSettingsStore.setPreset(preset)
                                refreshVoiceMetadata()
                            },
                            onSelectCustomVoice = { voiceName ->
                                voiceSettingsStore.setCustomVoice(voiceName)
                                refreshVoiceMetadata()
                            },
                            onVoicePitchChange = voiceSettingsStore::setPitch,
                            onVoiceRateChange = voiceSettingsStore::setSpeechRate,
                            onResetVoiceDefaults = {
                                voiceSettingsStore.resetDefaults()
                                refreshVoiceMetadata()
                            },
                            onPreviewVoice = ::previewVoice,
                            onReactorThemeChange = { newTheme ->
                                ArcReactorState.setTheme(this@MainActivity, newTheme)
                            },
                            onReactorOpacityChange = { newOpacity ->
                                ArcReactorState.setChatOpacity(this@MainActivity, newOpacity)
                            },
                            onSetWallpaperClick = ::launchArcReactorWallpaperPicker,
                            onNowBarToggle = ::handleNowBarToggle,
                            onOpenNotificationAccess = ::openNotificationAccessSettings,
                            onAddAlias = viewModel::addAlias,
                            onRemoveAlias = viewModel::removeAlias,
                            onCheckUpdates = { viewModel.checkForUpdates(silent = false) },
                            onSilentUpdateCheckChange = viewModel::setSilentUpdateCheck,
                            onDownloadUpdate = viewModel::downloadAndInstallUpdate,
                            onInstallUpdate = viewModel::installDownloadedUpdate,
                            onOpenReleasesPage = viewModel::openReleasesPage,
                            onGlyphPatternClick = { pattern, brightness ->
                                val res = if (brightness != null && (pattern == "torch" || pattern == "on")) {
                                    glyphController.setLightState("on", brightness)
                                } else if (pattern == "battery") {
                                    glyphController.showBatteryOnGlyph()
                                } else {
                                    glyphController.setPattern(pattern)
                                }
                                if (!res.success) {
                                    viewModel.postSystemNote(res.message)
                                }
                            }
                        )
                    }
                }

                if (showDiagnosticScan) {
                    val hasCam = remember(permTick) {
                        ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                    }
                    DiagnosticScanScreen(
                        matrix = activeMatrix,
                        hasCameraPermission = hasCam,
                        onRequestCameraPermission = {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        onAnalyzeFrame = viewModel::analyzeDiagnosticFrame,
                        onClose = { showDiagnosticScan = false }
                    )
                }

                AnimatedVisibility(
                    visible = showBootSplash,
                    exit = fadeOut()
                ) {
                    val diagnostics = remember(
                        activeMatrix,
                        serviceInstance,
                        shizukuRunning,
                        shizukuBound,
                        glyphStatus
                    ) {
                        buildBootDiagnostics(
                            matrixName = activeMatrix.displayName,
                            accessibilityOk = serviceInstance != null,
                            shizukuOk = shizukuRunning && shizukuBound,
                            glyphLabel = if (glyphController.isSupportedDevice) "PHONE 3A" else "N/A",
                            glyphOk = glyphController.isSupportedDevice
                        )
                    }
                    BootSplashOverlay(
                        matrix = activeMatrix,
                        diagnostics = diagnostics,
                        onTriggerGlyphSweep = { runCatching { glyphController.triggerBootSweep() } },
                        onBootComplete = { showBootSplash = false }
                    )
                }
                }
            }
        }
    }

    private fun buildBootDiagnostics(
        matrixName: String,
        accessibilityOk: Boolean,
        shizukuOk: Boolean,
        glyphLabel: String,
        glyphOk: Boolean
    ): List<BootDiagnosticItem> {
        val batteryPct = runCatching {
            val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) (level * 100) / scale else 0
        }.getOrDefault(0)

        val online = runCatching {
            val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager
            val netCaps = cm?.getNetworkCapabilities(cm.activeNetwork)
            netCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }.getOrDefault(false)

        return listOf(
            BootDiagnosticItem("CORE", "ONLINE", ok = true),
            BootDiagnosticItem("BATTERY", "$batteryPct%", ok = batteryPct >= 15),
            BootDiagnosticItem("NETWORK", if (online) "LINKED" else "OFFLINE", ok = online),
            BootDiagnosticItem("ACCESSIBILITY", if (accessibilityOk) "ACTIVE" else "STANDBY", ok = accessibilityOk),
            BootDiagnosticItem("SHIZUKU", if (shizukuOk) "BOUND" else "OPTIONAL", ok = shizukuOk),
            BootDiagnosticItem("GLYPH", glyphLabel, ok = glyphOk),
            BootDiagnosticItem("AI MATRIX", matrixName, ok = true)
        )
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val prefs = com.jarvis.agent.data.ModeAndKeyPreferences.getInstance(this)
        val state = prefs.state.value
        if (state.detectingEssentialKey) {
            android.util.Log.d(
                "JarvisKeyDebug",
                "dispatchKeyEvent(app): keyCode=${event.keyCode} scanCode=${event.scanCode} action=${event.action}"
            )
            prefs.recordLastKeyEvent(
                source = "app",
                keyCode = event.keyCode,
                scanCode = event.scanCode,
                action = event.action
            )
            val ignored = event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP ||
                event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN ||
                event.keyCode == android.view.KeyEvent.KEYCODE_POWER ||
                event.keyCode == android.view.KeyEvent.KEYCODE_BACK
            if (!ignored && event.action == android.view.KeyEvent.ACTION_DOWN) {
                prefs.saveDetectedEssentialKey(event.keyCode, event.scanCode)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_AUTO_LISTEN, false)) {
            if (hasMicPermission()) {
                startPushToTalkWithOptionalVoiceLock()
            } else {
                pendingMicAction = PendingMicAction.PUSH_TO_TALK
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    private fun handleNowBarToggle(enable: Boolean) {
        if (!enable) {
            JarvisNowBarService.stop(this)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                startActivity(intent)
            } catch (_: Exception) {
                viewModel.postSystemNote("Allow 'Display over other apps' in Settings to enable the Now Bar pill.")
            }
            return
        }
        JarvisNowBarService.start(this, autoListen = false)
    }

    private fun openNotificationAccessSettings() {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            viewModel.postSystemNote("Open Notification Access in Android Settings to enable JarvisAgent Notifications.")
        }
    }

    private fun openAiStudioKeyPage() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(ApiKeyManager.AI_STUDIO_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            viewModel.postSystemNote("Open ${ApiKeyManager.AI_STUDIO_URL} in your browser to create a free Gemini API key.")
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    EssentialVoiceController.notifyVoiceState(
                        listening = EssentialVoiceController.isListening.value,
                        speaking = true
                    )
                    ArcReactorState.setMode(ReactorMode.SPEAKING)
                    glyphController.syncWithVoiceState(
                        isListening = EssentialVoiceController.isListening.value,
                        isSpeaking = true
                    )
                    val bargeInOn = viewModel.modesState.value.voiceBargeInEnabled
                    EssentialVoiceController.startBargeInMonitor(this@MainActivity, bargeInOn) {
                        glyphController.syncWithVoiceState(isListening = false, isSpeaking = false)
                        if (hasMicPermission()) {
                            WakeWordService.pauseForExternalMic(this@MainActivity)
                            beginVoiceCapture()
                        }
                    }
                }

                override fun onDone(utteranceId: String?) {
                    EssentialVoiceController.stopBargeInMonitor()
                    EssentialVoiceController.notifyVoiceState(
                        listening = EssentialVoiceController.isListening.value,
                        speaking = false
                    )
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    glyphController.syncWithVoiceState(
                        isListening = EssentialVoiceController.isListening.value,
                        isSpeaking = false
                    )
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    EssentialVoiceController.stopBargeInMonitor()
                    EssentialVoiceController.notifyVoiceState(
                        listening = EssentialVoiceController.isListening.value,
                        speaking = false
                    )
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    glyphController.syncWithVoiceState(
                        isListening = EssentialVoiceController.isListening.value,
                        isSpeaking = false
                    )
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    EssentialVoiceController.stopBargeInMonitor()
                    EssentialVoiceController.notifyVoiceState(
                        listening = EssentialVoiceController.isListening.value,
                        speaking = false
                    )
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    glyphController.syncWithVoiceState(
                        isListening = EssentialVoiceController.isListening.value,
                        isSpeaking = false
                    )
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    EssentialVoiceController.stopBargeInMonitor()
                    EssentialVoiceController.notifyVoiceState(
                        listening = EssentialVoiceController.isListening.value,
                        speaking = false
                    )
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    glyphController.syncWithVoiceState(
                        isListening = EssentialVoiceController.isListening.value,
                        isSpeaking = false
                    )
                }
            })
            refreshVoiceMetadata()
            textToSpeech?.let { tts ->
                voiceSettingsStore.applyToTts(
                    tts = tts,
                    replyText = VoiceSettingsStore.PREVIEW_LINE,
                    selectedLanguage = viewModel.uiState.value.selectedLanguage
                )
            }
        } else {
            ttsReady = false
            activeVoiceLabelState.value = "TTS engine unavailable"
        }
    }

    private fun refreshVoiceMetadata() {
        val tts = textToSpeech
        if (!ttsReady || tts == null) return
        availableVoicesState.value = VoiceSettingsStore.enumerateVoiceOptions(tts)
        activeVoiceLabelState.value = voiceSettingsStore.resolveActiveLabel(tts)
    }

    private fun handleWakeWordToggle(enable: Boolean) {
        if (!enable) {
            WakeWordService.stop(this)
            return
        }
        if (viewModel.modesState.value.essentialKeyOnlyMode) {
            viewModel.setEssentialKeyOnlyMode(false)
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

        voiceSettingsStore.applyToTts(
            tts = tts,
            replyText = cleanText,
            selectedLanguage = viewModel.uiState.value.selectedLanguage
        )
        ArcReactorState.setMode(ReactorMode.SPEAKING)
        glyphController.onSpeakingStarted()
        val queued = tts.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "jarvis-reply")
        if (queued == TextToSpeech.ERROR) {
            ArcReactorState.setMode(ReactorMode.IDLE)
            glyphController.onIdle()
        }
    }

    private fun previewVoice() {
        val tts = textToSpeech
        if (!ttsReady || tts == null) {
            viewModel.postSystemNote("Text-to-speech engine is not ready yet, sir.")
            return
        }
        voiceSettingsStore.applyToTts(
            tts = tts,
            replyText = VoiceSettingsStore.PREVIEW_LINE,
            selectedLanguage = viewModel.uiState.value.selectedLanguage
        )
        ArcReactorState.setMode(ReactorMode.SPEAKING)
        glyphController.onSpeakingStarted()
        val queued = tts.speak(
            VoiceSettingsStore.PREVIEW_LINE,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "jarvis-preview"
        )
        if (queued == TextToSpeech.ERROR) {
            ArcReactorState.setMode(ReactorMode.IDLE)
            glyphController.onIdle()
        }
    }

    private fun launchArcReactorWallpaperPicker() {
        val directIntent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(this@MainActivity, ArcReactorWallpaperService::class.java)
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(directIntent)
        } catch (_: Exception) {
            try {
                startActivity(
                    Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            } catch (e: Exception) {
                viewModel.postSystemNote("Unable to open live wallpaper picker on this device: ${e.message}")
            }
        }
    }

    private fun stopSpeaking() {
        EssentialVoiceController.stopBargeInMonitor()
        EssentialVoiceController.notifyVoiceState(
            listening = EssentialVoiceController.isListening.value,
            speaking = false
        )
        textToSpeech?.stop()
        ArcReactorState.setMode(ReactorMode.IDLE)
        glyphController.syncWithVoiceState(
            isListening = EssentialVoiceController.isListening.value,
            isSpeaking = false
        )
    }

    private fun beginVoiceCapture() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            viewModel.postSystemNote("No speech recognition service is available on this device.")
            WakeWordService.resumeAfterExternalMic(this)
            return
        }

        // Strict single-shot lifecycle: destroy any prior instance before opening the mic.
        releasePushToTalkRecognizer()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(voiceListener)
            EssentialVoiceController.registerActiveRecognizer(this)
        }

        val language = viewModel.uiState.value.selectedLanguage
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.sttLocaleTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.sttLocaleTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                    arrayListOf("en-IN", "hi-IN")
                )
            }
        }

        EssentialVoiceController.notifyVoiceState(listening = true, speaking = false)
        viewModel.setListening(true)
        ArcReactorState.setMode(ReactorMode.LISTENING)
        glyphController.syncWithVoiceState(isListening = true, isSpeaking = false)
        speechRecognizer?.startListening(intent)
    }

    private fun stopVoiceCapture() {
        if (viewModel.uiState.value.isListening || speechRecognizer != null) {
            releasePushToTalkRecognizer()
            EssentialVoiceController.notifyVoiceState(
                listening = false,
                speaking = EssentialVoiceController.isSpeaking.value
            )
            viewModel.setListening(false)
            ArcReactorState.setMode(ReactorMode.IDLE)
            glyphController.syncWithVoiceState(
                isListening = false,
                isSpeaking = EssentialVoiceController.isSpeaking.value
            )
        }
    }

    private fun releasePushToTalkRecognizer() {
        val sr = speechRecognizer ?: return
        speechRecognizer = null
        EssentialVoiceController.clearActiveRecognizer(sr)
        try {
            sr.stopListening()
            sr.cancel()
            sr.destroy()
        } catch (_: Throwable) {
            // Safe teardown.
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
            EssentialVoiceController.notifyVoiceState(listening = true, speaking = false)
            viewModel.setListening(true)
            ArcReactorState.setMode(ReactorMode.LISTENING)
            glyphController.syncWithVoiceState(isListening = true, isSpeaking = false)
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            EssentialVoiceController.notifyVoiceState(
                listening = false,
                speaking = EssentialVoiceController.isSpeaking.value
            )
            viewModel.setListening(false)
            glyphController.syncWithVoiceState(
                isListening = false,
                isSpeaking = EssentialVoiceController.isSpeaking.value
            )
        }

        override fun onError(error: Int) {
            releasePushToTalkRecognizer()
            EssentialVoiceController.notifyVoiceState(
                listening = false,
                speaking = EssentialVoiceController.isSpeaking.value
            )
            viewModel.setListening(false)
            ArcReactorState.setMode(ReactorMode.IDLE)
            glyphController.syncWithVoiceState(
                isListening = false,
                isSpeaking = EssentialVoiceController.isSpeaking.value
            )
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
            releasePushToTalkRecognizer()
            EssentialVoiceController.notifyVoiceState(
                listening = false,
                speaking = EssentialVoiceController.isSpeaking.value
            )
            viewModel.setListening(false)
            glyphController.syncWithVoiceState(
                isListening = false,
                isSpeaking = EssentialVoiceController.isSpeaking.value
            )
            val candidates = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            if (candidates.isNotEmpty()) {
                viewModel.submitCommandCandidates(candidates = candidates, onSpeakReply = ::speakOut)
            } else {
                ArcReactorState.setMode(ReactorMode.IDLE)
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
        EssentialVoiceController.stopBargeInMonitor()
        EssentialVoiceController.unregisterTtsStopper(stopMainTtsCallback)
        EssentialVoiceController.notifyVoiceState(listening = false, speaking = false)
        releasePushToTalkRecognizer()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        glyphController.stopAll(forceClearManual = false)
        glyphController.release()
        ArcReactorState.setMode(ReactorMode.IDLE)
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
        const val EXTRA_AUTO_LISTEN = "com.jarvis.agent.extra.AUTO_LISTEN"
        private const val TTS_SPEECH_RATE = 1.1f
    }
}
