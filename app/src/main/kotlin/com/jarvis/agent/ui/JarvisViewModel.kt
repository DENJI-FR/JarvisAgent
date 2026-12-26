package com.jarvis.agent.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.agent.agent.AppLanguage
import com.jarvis.agent.agent.CommandAlias
import com.jarvis.agent.agent.CommandAliasStore
import com.jarvis.agent.agent.JarvisSession
import com.jarvis.agent.agent.JarvisUiState
import com.jarvis.agent.ai.AiMatrix
import com.jarvis.agent.data.AppFontFamily
import com.jarvis.agent.data.CustomizationState
import com.jarvis.agent.data.EssentialKeyTriggerMode
import com.jarvis.agent.data.GlyphVibe
import com.jarvis.agent.data.MicSensitivity
import com.jarvis.agent.data.ModeAndKeyPreferences
import com.jarvis.agent.data.ModesAndKeyState
import com.jarvis.agent.data.ThemePreferences
import com.jarvis.agent.protocols.StarkProtocol
import com.jarvis.agent.security.ApiKeyManager
import com.jarvis.agent.security.ApiKeyState
import com.jarvis.agent.security.AppEncryptionState
import com.jarvis.agent.security.VerificationOutcome
import com.jarvis.agent.security.VoiceLockState
import com.jarvis.agent.security.VoiceVerifier
import com.jarvis.agent.service.ShizukuManager
import com.jarvis.agent.service.WakeWordService
import com.jarvis.agent.updater.AppUpdater
import com.jarvis.agent.updater.ReleaseInfo
import com.jarvis.agent.updater.UpdateStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class JarvisViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val session = JarvisSession.getInstance(application)
    private val voiceVerifier = VoiceVerifier.getInstance(application)
    private val apiKeyManager = ApiKeyManager.getInstance(application)
    private val aliasStore = CommandAliasStore.getInstance(application)
    private val appUpdater = AppUpdater.getInstance(application)
    private val themePreferences = ThemePreferences.getInstance(application)
    private val modeAndKeyPrefs = ModeAndKeyPreferences.getInstance(application)
    private val proactivePrefs = com.jarvis.agent.data.ProactivePreferences.getInstance(application)
    private val morningBriefingManager = com.jarvis.agent.proactive.MorningBriefingManager.getInstance(application)
    private val canvasStore = com.jarvis.agent.ui.canvas.CanvasWidgetStore.getInstance(application)
    private val shizukuManager = ShizukuManager.getInstance(application)

    val uiState: StateFlow<JarvisUiState> = session.uiState
    val activeMatrix: StateFlow<AiMatrix> = session.activeMatrix
    val encryptionState: StateFlow<AppEncryptionState> = session.encryptionState
    val userMemories: StateFlow<Map<String, String>> = session.userMemories
    val customization: StateFlow<CustomizationState> = themePreferences.state
    val modesState: StateFlow<ModesAndKeyState> = modeAndKeyPrefs.state
    val proactiveState: StateFlow<com.jarvis.agent.data.ProactiveState> = proactivePrefs.state
    val canvasState: StateFlow<com.jarvis.agent.ui.canvas.HudCanvasState> = canvasStore.state
    val batteryDiagnostics: StateFlow<com.jarvis.agent.monitor.BatteryDiagnostics> =
        com.jarvis.agent.monitor.SystemWatchdogService.diagnostics
    val briefingGenerating: StateFlow<Boolean> = morningBriefingManager.isGenerating
    val lastBriefingText: StateFlow<String> = morningBriefingManager.lastBriefingText
    val openScanEvents: SharedFlow<Unit> = session.openScanEvents
    val voiceLockState: StateFlow<VoiceLockState> = voiceVerifier.state
    val apiKeyState: StateFlow<ApiKeyState> = apiKeyManager.state
    val customAliases: StateFlow<List<CommandAlias>> = aliasStore.customAliases
    val updateStatus: StateFlow<UpdateStatus> = appUpdater.status
    val silentUpdateCheck: StateFlow<Boolean> = appUpdater.silentCheckOnLaunch

    private val _essentialShizukuNote = MutableStateFlow("")
    val essentialShizukuNote: StateFlow<String> = _essentialShizukuNote.asStateFlow()

    private val _apiKeyValidating = MutableStateFlow(false)
    val apiKeyValidating: StateFlow<Boolean> = _apiKeyValidating.asStateFlow()

    private val _apiKeyFeedback = MutableStateFlow<Pair<String, Boolean>?>(null)
    val apiKeyFeedback: StateFlow<Pair<String, Boolean>?> = _apiKeyFeedback.asStateFlow()

    fun toggleCanvasLayoutLock() = canvasStore.toggleLayoutLock()
    fun updateCanvasSettings(transform: (com.jarvis.agent.ui.canvas.HudLayoutSettings) -> com.jarvis.agent.ui.canvas.HudLayoutSettings) =
        canvasStore.updateSettings(transform)
    fun moveCanvasTabOrder(tab: com.jarvis.agent.ui.canvas.AppTabId, delta: Int) =
        canvasStore.moveTabOrder(tab, delta)
    fun addCanvasWidget(
        type: com.jarvis.agent.ui.canvas.CanvasWidgetType,
        imagePath: String? = null,
        title: String = "",
        shortcutCommand: String = ""
    ) = canvasStore.addWidget(type, imagePath, title, shortcutCommand)
    fun updateCanvasWidget(
        id: String,
        persistImmediately: Boolean,
        transform: (com.jarvis.agent.ui.canvas.CanvasWidgetItem) -> com.jarvis.agent.ui.canvas.CanvasWidgetItem
    ) = canvasStore.updateWidget(id, persistImmediately, transform)
    fun commitCanvasState() = canvasStore.commitCurrentState()
    fun bringCanvasWidgetToFront(id: String) = canvasStore.bringToFront(id)
    fun removeCanvasWidget(id: String) = canvasStore.removeWidget(id)
    suspend fun importCanvasImage(uri: android.net.Uri): String? = canvasStore.importImageFromUri(uri)
    fun resetCanvasDefaultLayout() = canvasStore.resetDefaultLayout()

    fun setMorningBriefingEnabled(enabled: Boolean) = proactivePrefs.setMorningBriefingEnabled(enabled)
    fun setMorningWindow(startHour: Int, endHour: Int) = proactivePrefs.setMorningWindow(startHour, endHour)
    fun triggerManualBriefing(onSpeakReply: (String) -> Unit = {}) =
        morningBriefingManager.triggerManualBriefing(onSpeakReply)
    fun setWatchdogEnabled(enabled: Boolean) = proactivePrefs.setWatchdogEnabled(enabled)
    fun setTempThresholdCelsius(threshold: Float) = proactivePrefs.setTempThresholdCelsius(threshold)
    fun coolDownNow() {
        viewModelScope.launch {
            com.jarvis.agent.monitor.SystemWatchdogService.performCoolDown(appContext)
        }
    }
    fun refreshDiagnosticsSnapshot() =
        com.jarvis.agent.monitor.SystemWatchdogService.refreshSnapshot(appContext)
    fun setRepeatCallerBreakthrough(enabled: Boolean) = proactivePrefs.setRepeatCallerBreakthrough(enabled)
    fun addVipContact(entry: String) = proactivePrefs.addVipContact(entry)
    fun removeVipContact(entry: String) = proactivePrefs.removeVipContact(entry)

    fun deleteUserMemory(key: String) = session.deleteUserMemory(key)
    fun clearAllUserMemories() = session.clearAllUserMemories()
    fun setVoiceBargeInEnabled(enabled: Boolean) = modeAndKeyPrefs.setVoiceBargeInEnabled(enabled)
    fun addStudyBlockedPackage(pkg: String) = modeAndKeyPrefs.addBlockedPackage(pkg)
    fun removeStudyBlockedPackage(pkg: String) = modeAndKeyPrefs.removeBlockedPackage(pkg)
    fun resetStudyBlockedPackages() = modeAndKeyPrefs.resetBlockedPackages()
    fun setEssentialKeyEnabled(enabled: Boolean) = modeAndKeyPrefs.setEssentialKeyEnabled(enabled)
    fun setEssentialKeyOnlyMode(onlyMode: Boolean) {
        modeAndKeyPrefs.setEssentialKeyOnlyMode(onlyMode)
        if (onlyMode) {
            WakeWordService.stop(appContext)
        }
    }
    fun setEssentialKeyTriggerMode(mode: EssentialKeyTriggerMode) = modeAndKeyPrefs.setEssentialKeyTriggerMode(mode)
    fun startDetectingEssentialKey() = modeAndKeyPrefs.startDetectingEssentialKey()
    fun cancelDetectingEssentialKey() = modeAndKeyPrefs.cancelDetectingEssentialKey()
    fun clearDetectedEssentialKey() = modeAndKeyPrefs.clearDetectedEssentialKey()

    fun freeEssentialKeyViaShizuku() {
        viewModelScope.launch {
            _essentialShizukuNote.value = "Running pm disable-user via Shizuku…"
            val (_, msg) = shizukuManager.freeEssentialKey()
            _essentialShizukuNote.value = msg
        }
    }

    fun restoreEssentialSpaceViaShizuku() {
        viewModelScope.launch {
            _essentialShizukuNote.value = "Running pm enable via Shizuku…"
            val (_, msg) = shizukuManager.restoreEssentialSpace()
            _essentialShizukuNote.value = msg
        }
    }

    fun setEncryptionEnabled(enabled: Boolean) = session.setEncryptionEnabled(enabled)
    fun setBlockScreenshots(enabled: Boolean) = session.setBlockScreenshots(enabled)
    fun wipeEncryptedHistory() = session.wipeEncryptedHistory()

    fun selectThemePreset(preset: com.jarvis.agent.data.JarvisThemePreset) = themePreferences.selectThemePreset(preset)
    fun setGradientPreset(gradient: com.jarvis.agent.data.OneUiGradientPreset) = themePreferences.setGradientPreset(gradient)
    fun setGlassBlurIntensity(blurDp: Float) = themePreferences.setGlassBlurIntensity(blurDp)
    fun setCardOpacity(opacity: Float) = themePreferences.setCardOpacity(opacity)
    fun setCornerRadius(radiusDp: Float) = themePreferences.setCornerRadius(radiusDp)
    fun setVibrantGradientGlow(enabled: Boolean) = themePreferences.setVibrantGradientGlow(enabled)
    fun setCustomAccent(argb: Long?) = themePreferences.setCustomAccent(argb)
    fun setUseDynamicColor(enabled: Boolean) = themePreferences.setUseDynamicColor(enabled)
    fun setFontFamily(font: AppFontFamily) = themePreferences.setFontFamily(font)
    fun setMicSensitivity(s: MicSensitivity) = themePreferences.setMicSensitivity(s)
    fun setPauseWakeOnLowBattery(enabled: Boolean) = themePreferences.setPauseWakeOnLowBattery(enabled)
    fun setReactiveGlyphEnabled(enabled: Boolean) = themePreferences.setReactiveGlyphEnabled(enabled)
    fun setGlyphVibe(vibe: GlyphVibe) = themePreferences.setGlyphVibe(vibe)
    fun resetToMatrixDefault() = themePreferences.resetToMatrixDefault()

    fun submitCommandCandidates(
        candidates: List<String>,
        onSpeakReply: (String) -> Unit = {}
    ) = session.submitCommandCandidates(
        candidates = candidates,
        onSpeakReply = onSpeakReply
    )

    fun selectMatrix(matrix: AiMatrix) {
        session.selectMatrix(matrix)
    }

    fun triggerProtocol(protocol: StarkProtocol, onSpeakReply: (String) -> Unit = {}) {
        session.triggerProtocol(protocol, onSpeakReply)
    }

    suspend fun analyzeDiagnosticFrame(jpegBase64: String): Result<String> {
        return session.analyzeDiagnosticFrame(jpegBase64)
    }

    fun addAlias(phrase: String, target: String) {
        aliasStore.addAliasAsync(phrase, target)
    }

    fun removeAlias(phrase: String) {
        aliasStore.removeAliasAsync(phrase)
    }

    fun setSilentUpdateCheck(enabled: Boolean) {
        appUpdater.setSilentCheckOnLaunch(enabled)
    }

    fun checkForUpdates(silent: Boolean = false) {
        viewModelScope.launch {
            appUpdater.checkForUpdates(silent = silent)
        }
    }

    fun downloadAndInstallUpdate(release: ReleaseInfo) {
        viewModelScope.launch {
            appUpdater.downloadAndInstall(release)
        }
    }

    fun installDownloadedUpdate(apkFile: java.io.File) {
        appUpdater.launchInstaller(apkFile)
    }

    fun openReleasesPage() {
        appUpdater.openReleasesPage()
    }

    fun clearApiKeyFeedback() {
        _apiKeyFeedback.value = null
    }

    fun validateAndSaveApiKey(rawKey: String, onSaved: () -> Unit = {}) {
        if (_apiKeyValidating.value) return
        viewModelScope.launch {
            _apiKeyValidating.value = true
            _apiKeyFeedback.value = null
            val trimmed = rawKey.trim()
            val result = apiKeyManager.validateApiKey(trimmed)
            if (result.isValid) {
                try {
                    apiKeyManager.saveApiKey(trimmed)
                    _apiKeyFeedback.value = (result.message to false)
                    onSaved()
                } catch (_: Exception) {
                    _apiKeyFeedback.value = ("Failed to encrypt and save key on this device." to true)
                }
            } else {
                _apiKeyFeedback.value = (result.message to true)
            }
            _apiKeyValidating.value = false
        }
    }

    fun wipeApiKey() {
        viewModelScope.launch {
            apiKeyManager.clearApiKey()
            _apiKeyFeedback.value = ("Encrypted API key wiped from this device." to false)
        }
    }

    fun isOnboardingCompleted(): Boolean = session.isOnboardingCompleted()

    fun markOnboardingCompleted() = session.markOnboardingCompleted()

    fun setLanguage(language: AppLanguage) = session.setLanguage(language)

    fun onInputChange(newText: String) = session.onInputChange(newText)

    fun setListening(listening: Boolean) = session.setListening(listening)

    fun setVerifyingVoice(verifying: Boolean) = session.setVerifyingVoice(verifying)

    fun toggleTts(): Boolean = session.toggleTts()

    fun postSystemNote(note: String) = session.postSystemNote(note)

    fun clearConversation() = session.clearConversation()

    fun submitCommand(
        rawCommand: String = uiState.value.inputText,
        onSpeakReply: (String) -> Unit = {}
    ) = session.submitCommand(
        rawCommand = rawCommand,
        onSpeakReply = onSpeakReply
    )

    fun isVoiceLockActive(): Boolean = voiceVerifier.isVoiceLockActive()

    fun setVoiceLockEnabled(enabled: Boolean) = voiceVerifier.setEnabled(enabled)

    fun setVoiceLockThreshold(threshold: Float) = voiceVerifier.setThreshold(threshold)

    fun resetVoiceprint() = voiceVerifier.resetVoiceprint()

    fun enrollVoiceSample(onPauseMic: () -> Unit, onResumeMic: () -> Unit) {
        viewModelScope.launch {
            onPauseMic()
            try {
                voiceVerifier.enrollSample()
            } finally {
                onResumeMic()
            }
        }
    }

    fun testVoice(onPauseMic: () -> Unit, onResumeMic: () -> Unit) {
        viewModelScope.launch {
            onPauseMic()
            try {
                voiceVerifier.runLiveVoiceTest()
            } finally {
                onResumeMic()
            }
        }
    }

    fun verifyLiveSpeaker(
        onPauseMic: () -> Unit,
        onResumeMic: () -> Unit,
        onResult: (VerificationOutcome) -> Unit
    ) {
        viewModelScope.launch {
            setVerifyingVoice(true)
            onPauseMic()
            val outcome = try {
                voiceVerifier.verifyLiveBeforeCommand()
            } finally {
                setVerifyingVoice(false)
            }
            if (!outcome.accepted) {
                onResumeMic()
            }
            onResult(outcome)
        }
    }
}
