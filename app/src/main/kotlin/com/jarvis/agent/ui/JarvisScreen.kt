package com.jarvis.agent.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.BuildConfig
import com.jarvis.agent.agent.AppLanguage
import com.jarvis.agent.agent.ChatEntry
import com.jarvis.agent.agent.CommandAlias
import com.jarvis.agent.agent.JarvisUiState
import com.jarvis.agent.agent.ToolCallRecord
import com.jarvis.agent.agent.VoiceOption
import com.jarvis.agent.agent.VoicePreset
import com.jarvis.agent.agent.VoiceSettings
import com.jarvis.agent.agent.WakeWordPhase
import com.jarvis.agent.ai.AiMatrix
import com.jarvis.agent.data.AppFontFamily
import com.jarvis.agent.data.CustomizationState
import com.jarvis.agent.data.EssentialKeyTriggerMode
import com.jarvis.agent.data.GlyphVibe
import com.jarvis.agent.data.MicSensitivity
import com.jarvis.agent.data.ModesAndKeyState
import com.jarvis.agent.glyph.GlyphStatus
import com.jarvis.agent.protocols.StarkProtocol
import com.jarvis.agent.security.AppEncryptionState
import com.jarvis.agent.security.VoiceLockState
import com.jarvis.agent.service.ReactorMode
import com.jarvis.agent.service.ReactorTheme
import com.jarvis.agent.service.ShizukuManager
import com.jarvis.agent.ui.theme.JarvisColors
import com.jarvis.agent.updater.ReleaseInfo
import com.jarvis.agent.updater.UpdateStatus
import java.io.File

enum class AppTab(val label: String) {
    CHAT("Chat"),
    CANVAS("Canvas"),
    VOICE_LOCK("Lock"),
    VOICE_HUD("HUD")
}

private enum class PillTone {
    POSITIVE,
    ACCENT,
    WARNING,
    MUTED
}

private val SAMPLE_PROMPTS = listOf(
    "Lockdown",
    "What's on my screen?",
    "Any new messages?",
    "Battery kitni hai?"
)

@Composable
fun JarvisRootShell(
    state: JarvisUiState,
    activeMatrix: AiMatrix,
    encryptionState: AppEncryptionState,
    modesState: ModesAndKeyState,
    proactiveState: com.jarvis.agent.data.ProactiveState,
    batteryDiagnostics: com.jarvis.agent.monitor.BatteryDiagnostics,
    briefingGenerating: Boolean,
    lastBriefingText: String,
    canvasState: com.jarvis.agent.ui.canvas.HudCanvasState,
    userMemories: Map<String, String>,
    essentialShizukuNote: String,
    customization: CustomizationState,
    voiceLockState: VoiceLockState,
    voiceSettings: VoiceSettings,
    activeVoiceLabel: String,
    availableVoices: List<VoiceOption>,
    reactorTheme: ReactorTheme,
    reactorMode: ReactorMode,
    reactorChatOpacity: Float,
    nowBarRunning: Boolean,
    overlayPermissionGranted: Boolean,
    notifListenerEnabled: Boolean,
    notifCachedCount: Int,
    customAliases: List<CommandAlias>,
    updateStatus: UpdateStatus,
    silentUpdateCheck: Boolean,
    glyphSupported: Boolean,
    glyphStatus: GlyphStatus,
    glyphActivePattern: String,
    glyphNote: String,
    serviceConnected: Boolean,
    serviceEnabledInSettings: Boolean,
    shizukuRunning: Boolean,
    shizukuAuthorized: Boolean,
    shizukuBound: Boolean,
    shizukuInstalled: Boolean,
    onToggleCanvasLock: () -> Unit,
    onUpdateCanvasSettings: ((com.jarvis.agent.ui.canvas.HudLayoutSettings) -> com.jarvis.agent.ui.canvas.HudLayoutSettings) -> Unit,
    onMoveCanvasTabOrder: (com.jarvis.agent.ui.canvas.AppTabId, Int) -> Unit,
    onAddCanvasWidget: (com.jarvis.agent.ui.canvas.CanvasWidgetType, String?, String, String) -> Unit,
    onUpdateCanvasWidget: (String, Boolean, (com.jarvis.agent.ui.canvas.CanvasWidgetItem) -> com.jarvis.agent.ui.canvas.CanvasWidgetItem) -> Unit,
    onCommitCanvasState: () -> Unit,
    onBringCanvasWidgetToFront: (String) -> Unit,
    onRemoveCanvasWidget: (String) -> Unit,
    onImportCanvasImage: suspend (android.net.Uri) -> String?,
    onResetCanvasDefaultLayout: () -> Unit,
    onMorningBriefingToggle: (Boolean) -> Unit,
    onMorningWindowChange: (Int, Int) -> Unit,
    onTestMorningBriefing: () -> Unit,
    onWatchdogToggle: (Boolean) -> Unit,
    onTempThresholdChange: (Float) -> Unit,
    onCoolDownNow: () -> Unit,
    onRepeatCallerToggle: (Boolean) -> Unit,
    onAddVipContact: (String) -> Unit,
    onRemoveVipContact: (String) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onClearAllMemories: () -> Unit,
    onVoiceBargeInToggle: (Boolean) -> Unit,
    onEncryptionToggle: (Boolean) -> Unit,
    onBlockScreenshotsToggle: (Boolean) -> Unit,
    onWipeEncryptedHistory: () -> Unit,
    onAddBlockedPackage: (String) -> Unit,
    onRemoveBlockedPackage: (String) -> Unit,
    onResetBlockedPackages: () -> Unit,
    onEssentialKeyEnabledToggle: (Boolean) -> Unit,
    onEssentialKeyOnlyToggle: (Boolean) -> Unit,
    onEssentialKeyTriggerModeChange: (EssentialKeyTriggerMode) -> Unit,
    onDetectEssentialKeyClick: () -> Unit,
    onCancelDetectEssentialKeyClick: () -> Unit,
    onClearDetectedEssentialKey: () -> Unit,
    onFreeEssentialKeyClick: () -> Unit,
    onRestoreEssentialSpaceClick: () -> Unit,
    onSelectMatrix: (AiMatrix) -> Unit,
    onCustomAccentChange: (Long?) -> Unit,
    onDynamicColorToggle: (Boolean) -> Unit,
    onFontSelected: (AppFontFamily) -> Unit,
    onResetToMatrixDefault: () -> Unit,
    onMicSensitivityChange: (MicSensitivity) -> Unit,
    onPauseLowBatteryChange: (Boolean) -> Unit,
    onReactiveGlyphToggle: (Boolean) -> Unit,
    onGlyphVibeSelected: (GlyphVibe) -> Unit,
    onTriggerProtocol: (StarkProtocol) -> Unit,
    onOpenDiagnosticScan: () -> Unit,
    onOpenApiKeySettings: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onBindShizukuService: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onWakeWordToggle: (Boolean) -> Unit,
    onLanguageSelected: (AppLanguage) -> Unit,
    onInputChange: (String) -> Unit,
    onSendClick: () -> Unit,
    onQuickPrompt: (String) -> Unit,
    onMicToggle: () -> Unit,
    onTtsToggle: () -> Unit,
    onClearChat: () -> Unit,
    onVoiceLockToggle: (Boolean) -> Unit,
    onEnrollSample: () -> Unit,
    onTestVoice: () -> Unit,
    onThresholdChange: (Float) -> Unit,
    onResetVoiceprint: () -> Unit,
    onSelectVoicePreset: (VoicePreset) -> Unit,
    onSelectCustomVoice: (String) -> Unit,
    onVoicePitchChange: (Float) -> Unit,
    onVoiceRateChange: (Float) -> Unit,
    onResetVoiceDefaults: () -> Unit,
    onPreviewVoice: () -> Unit,
    onReactorThemeChange: (ReactorTheme) -> Unit,
    onReactorOpacityChange: (Float) -> Unit,
    onSetWallpaperClick: () -> Unit,
    onNowBarToggle: (Boolean) -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onAddAlias: (String, String) -> Unit,
    onRemoveAlias: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onSilentUpdateCheckChange: (Boolean) -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit,
    onInstallUpdate: (File) -> Unit,
    onOpenReleasesPage: () -> Unit,
    onGlyphPatternClick: (pattern: String, brightness: Int?) -> Unit
) {
    var activeTab by remember { mutableStateOf(AppTab.CHAT) }
    val parallax by rememberHudParallaxState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        DashboardHeader(
            matrixTitle = activeMatrix.displayName,
            modelName = "${reactorMode.label} // ${state.modelName}",
            selectedLanguage = state.selectedLanguage,
            apiKeyConfigured = state.apiKeyConfigured,
            voiceLockEnabled = voiceLockState.enabled,
            ttsEnabled = state.ttsEnabled,
            hasMessages = state.entries.isNotEmpty(),
            showChatControls = activeTab == AppTab.CHAT,
            showStatusRow = canvasState.settings.showHeaderStatusRow,
            showModelTelemetry = canvasState.settings.showModelTelemetryLine,
            isLayoutLocked = canvasState.settings.isLayoutLocked,
            parallax = parallax,
            onToggleLayoutLock = onToggleCanvasLock,
            onOpenApiKeySettings = onOpenApiKeySettings,
            onOpenSetup = onOpenSetup,
            onLanguageSelected = onLanguageSelected,
            onTtsToggle = onTtsToggle,
            onClearChat = onClearChat
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (activeTab == AppTab.CHAT) {
                HudDotMatrixBackground(modifier = Modifier.fillMaxSize())
                ArcReactorChatBackground(
                    theme = reactorTheme,
                    mode = reactorMode,
                    opacity = reactorChatOpacity,
                    matrix = activeMatrix,
                    parallax = parallax,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                HudDotMatrixBackground(modifier = Modifier.fillMaxSize())
            }
            when (activeTab) {
                AppTab.CHAT -> ChatTabContent(
                    state = state,
                    serviceConnected = serviceConnected,
                    serviceEnabledInSettings = serviceEnabledInSettings,
                    shizukuRunning = shizukuRunning,
                    shizukuAuthorized = shizukuAuthorized,
                    shizukuBound = shizukuBound,
                    shizukuInstalled = shizukuInstalled,
                    voiceLockEnabled = voiceLockState.enabled,
                    onOpenDiagnosticScan = onOpenDiagnosticScan,
                    onOpenApiKeySettings = onOpenApiKeySettings,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onRequestShizukuPermission = onRequestShizukuPermission,
                    onBindShizukuService = onBindShizukuService,
                    onOpenShizukuApp = onOpenShizukuApp,
                    onWakeWordToggle = onWakeWordToggle,
                    onInputChange = onInputChange,
                    onSendClick = onSendClick,
                    onQuickPrompt = onQuickPrompt,
                    onMicToggle = onMicToggle
                )

                AppTab.CANVAS -> com.jarvis.agent.ui.canvas.HudCanvasScreen(
                    canvasState = canvasState,
                    reactorMode = reactorMode,
                    isListening = state.isListening,
                    batteryDiagnostics = batteryDiagnostics,
                    userMemories = userMemories,
                    accessibilityConnected = serviceConnected,
                    shizukuReady = shizukuRunning && shizukuAuthorized && shizukuBound,
                    onToggleLock = onToggleCanvasLock,
                    onUpdateSettings = onUpdateCanvasSettings,
                    onMoveTabOrder = onMoveCanvasTabOrder,
                    onAddWidget = onAddCanvasWidget,
                    onUpdateWidget = onUpdateCanvasWidget,
                    onCommitCanvas = onCommitCanvasState,
                    onBringToFront = onBringCanvasWidgetToFront,
                    onRemoveWidget = onRemoveCanvasWidget,
                    onImportImage = onImportCanvasImage,
                    onResetDefaultLayout = onResetCanvasDefaultLayout,
                    onMicToggle = onMicToggle,
                    onCoolDownNow = onCoolDownNow,
                    onTriggerProtocol = onTriggerProtocol,
                    onQuickPrompt = { cmd ->
                        onQuickPrompt(cmd)
                        activeTab = AppTab.CHAT
                    },
                    onGlyphTorchClick = { onGlyphPatternClick("torch", 85) },
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onRequestShizukuPermission = onRequestShizukuPermission
                )

                AppTab.VOICE_LOCK -> VoiceLockScreen(
                    state = voiceLockState,
                    onToggleEnabled = onVoiceLockToggle,
                    onRecordSample = onEnrollSample,
                    onTestVoice = onTestVoice,
                    onThresholdChange = onThresholdChange,
                    onResetVoiceprint = onResetVoiceprint
                )

                AppTab.VOICE_HUD -> VoiceHudScreen(
                    activeMatrix = activeMatrix,
                    encryptionState = encryptionState,
                    modesState = modesState,
                    proactiveState = proactiveState,
                    batteryDiagnostics = batteryDiagnostics,
                    briefingGenerating = briefingGenerating,
                    lastBriefingText = lastBriefingText,
                    canvasWidgetCount = canvasState.widgets.size,
                    canvasLayoutLocked = canvasState.settings.isLayoutLocked,
                    userMemories = userMemories,
                    accessibilityConnected = serviceConnected,
                    shizukuReady = shizukuRunning && shizukuAuthorized && shizukuBound,
                    shizukuInstalled = shizukuInstalled,
                    essentialShizukuNote = essentialShizukuNote,
                    customization = customization,
                    voiceSettings = voiceSettings,
                    activeVoiceLabel = activeVoiceLabel,
                    availableVoices = availableVoices,
                    reactorTheme = reactorTheme,
                    reactorMode = reactorMode,
                    reactorChatOpacity = reactorChatOpacity,
                    nowBarRunning = nowBarRunning,
                    overlayPermissionGranted = overlayPermissionGranted,
                    notifListenerEnabled = notifListenerEnabled,
                    notifCachedCount = notifCachedCount,
                    customAliases = customAliases,
                    updateStatus = updateStatus,
                    silentUpdateCheck = silentUpdateCheck,
                    glyphSupported = glyphSupported,
                    glyphStatus = glyphStatus,
                    glyphActivePattern = glyphActivePattern,
                    glyphNote = glyphNote,
                    onToggleCanvasLock = onToggleCanvasLock,
                    onResetCanvasLayout = onResetCanvasDefaultLayout,
                    onMorningBriefingToggle = onMorningBriefingToggle,
                    onMorningWindowChange = onMorningWindowChange,
                    onTestMorningBriefing = onTestMorningBriefing,
                    onWatchdogToggle = onWatchdogToggle,
                    onTempThresholdChange = onTempThresholdChange,
                    onCoolDownNow = onCoolDownNow,
                    onRepeatCallerToggle = onRepeatCallerToggle,
                    onAddVipContact = onAddVipContact,
                    onRemoveVipContact = onRemoveVipContact,
                    onDeleteMemory = onDeleteMemory,
                    onClearAllMemories = onClearAllMemories,
                    onVoiceBargeInToggle = onVoiceBargeInToggle,
                    onOpenShizukuApp = onOpenShizukuApp,
                    onEncryptionToggle = onEncryptionToggle,
                    onBlockScreenshotsToggle = onBlockScreenshotsToggle,
                    onWipeEncryptedHistory = onWipeEncryptedHistory,
                    onAddBlockedPackage = onAddBlockedPackage,
                    onRemoveBlockedPackage = onRemoveBlockedPackage,
                    onResetBlockedPackages = onResetBlockedPackages,
                    onEssentialKeyEnabledToggle = onEssentialKeyEnabledToggle,
                    onEssentialKeyOnlyToggle = onEssentialKeyOnlyToggle,
                    onEssentialKeyTriggerModeChange = onEssentialKeyTriggerModeChange,
                    onDetectEssentialKeyClick = onDetectEssentialKeyClick,
                    onCancelDetectEssentialKeyClick = onCancelDetectEssentialKeyClick,
                    onClearDetectedEssentialKey = onClearDetectedEssentialKey,
                    onFreeEssentialKeyClick = onFreeEssentialKeyClick,
                    onRestoreEssentialSpaceClick = onRestoreEssentialSpaceClick,
                    onSelectMatrix = onSelectMatrix,
                    onCustomAccentChange = onCustomAccentChange,
                    onDynamicColorToggle = onDynamicColorToggle,
                    onFontSelected = onFontSelected,
                    onResetToMatrixDefault = onResetToMatrixDefault,
                    onMicSensitivityChange = onMicSensitivityChange,
                    onPauseLowBatteryChange = onPauseLowBatteryChange,
                    onReactiveGlyphToggle = onReactiveGlyphToggle,
                    onGlyphVibeSelected = onGlyphVibeSelected,
                    onTriggerProtocol = onTriggerProtocol,
                    onOpenDiagnosticScan = onOpenDiagnosticScan,
                    onSelectPreset = onSelectVoicePreset,
                    onSelectCustomVoice = onSelectCustomVoice,
                    onPitchChange = onVoicePitchChange,
                    onRateChange = onVoiceRateChange,
                    onResetVoiceDefaults = onResetVoiceDefaults,
                    onPreviewVoice = onPreviewVoice,
                    onReactorThemeChange = onReactorThemeChange,
                    onReactorOpacityChange = onReactorOpacityChange,
                    onSetWallpaperClick = onSetWallpaperClick,
                    onNowBarToggle = onNowBarToggle,
                    onOpenNotificationAccess = onOpenNotificationAccess,
                    onAddAlias = onAddAlias,
                    onRemoveAlias = onRemoveAlias,
                    onCheckUpdates = onCheckUpdates,
                    onSilentUpdateCheckChange = onSilentUpdateCheckChange,
                    onDownloadUpdate = onDownloadUpdate,
                    onInstallUpdate = onInstallUpdate,
                    onOpenReleasesPage = onOpenReleasesPage,
                    onGlyphPatternClick = onGlyphPatternClick
                )
            }

            if (canvasState.settings.showQuickMicFab && activeTab != AppTab.CHAT) {
                Surface(
                    shape = CircleShape,
                    color = if (state.isListening) JarvisColors.ErrorRed else JarvisColors.Accent,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .align(
                            if (canvasState.settings.quickMicFabOnLeft) Alignment.BottomStart
                            else Alignment.BottomEnd
                        )
                        .padding(
                            start = if (canvasState.settings.quickMicFabOnLeft) 16.dp else 0.dp,
                            end = if (canvasState.settings.quickMicFabOnLeft) 0.dp else 16.dp,
                            bottom = if (activeTab == AppTab.CANVAS && !canvasState.settings.isLayoutLocked) 74.dp else 16.dp
                        )
                        .size(52.dp)
                        .clickable { onMicToggle() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Quick Mic",
                            tint = JarvisColors.Background,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }

        NavigationBar(
            containerColor = JarvisColors.Surface,
            tonalElevation = 0.dp
        ) {
            canvasState.settings.normalizedTabOrder().forEach { tabId ->
                val targetTab = when (tabId) {
                    com.jarvis.agent.ui.canvas.AppTabId.CHAT -> AppTab.CHAT
                    com.jarvis.agent.ui.canvas.AppTabId.CANVAS -> AppTab.CANVAS
                    com.jarvis.agent.ui.canvas.AppTabId.VOICE_LOCK -> AppTab.VOICE_LOCK
                    com.jarvis.agent.ui.canvas.AppTabId.VOICE_HUD -> AppTab.VOICE_HUD
                }
                val isSelected = activeTab == targetTab
                val isLockActiveGreen = targetTab == AppTab.VOICE_LOCK && voiceLockState.enabled
                val icon = when (targetTab) {
                    AppTab.CHAT -> Icons.Rounded.ChatBubbleOutline
                    AppTab.CANVAS -> Icons.Rounded.GridView
                    AppTab.VOICE_LOCK -> if (voiceLockState.enabled) Icons.Rounded.Lock else Icons.Rounded.Fingerprint
                    AppTab.VOICE_HUD -> Icons.Rounded.RecordVoiceOver
                }
                NavigationBarItem(
                    selected = isSelected,
                    onClick = { activeTab = targetTab },
                    icon = { Icon(imageVector = icon, contentDescription = targetTab.label) },
                    label = { Text(targetTab.label, maxLines = 1, softWrap = false) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = if (isLockActiveGreen) JarvisColors.ActiveGreen else JarvisColors.Accent,
                        selectedTextColor = if (isLockActiveGreen) JarvisColors.ActiveGreen else JarvisColors.Accent,
                        indicatorColor = if (isLockActiveGreen) JarvisColors.ActiveGreenBg else JarvisColors.AccentMuted,
                        unselectedIconColor = JarvisColors.TextSecondary,
                        unselectedTextColor = JarvisColors.TextSecondary
                    )
                )
            }
        }
    }
}

@Composable
private fun HudDotMatrixBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val spacing = 22.dp.toPx()
        val dotRadius = 1.dp.toPx()
        val dotColor = JarvisColors.Accent.copy(alpha = 0.065f)
        var y = spacing * 0.5f
        while (y < size.height) {
            var x = spacing * 0.5f
            while (x < size.width) {
                drawCircle(color = dotColor, radius = dotRadius, center = Offset(x, y))
                x += spacing
            }
            y += spacing
        }
    }
}

@Composable
private fun ChatTabContent(
    state: JarvisUiState,
    serviceConnected: Boolean,
    serviceEnabledInSettings: Boolean,
    shizukuRunning: Boolean,
    shizukuAuthorized: Boolean,
    shizukuBound: Boolean,
    shizukuInstalled: Boolean,
    voiceLockEnabled: Boolean,
    onOpenDiagnosticScan: () -> Unit,
    onOpenApiKeySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onBindShizukuService: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onWakeWordToggle: (Boolean) -> Unit,
    onInputChange: (String) -> Unit,
    onSendClick: () -> Unit,
    onQuickPrompt: (String) -> Unit,
    onMicToggle: () -> Unit
) {
    val listState = rememberLazyListState()
    val totalRows = state.entries.size + if (state.isRunning) 1 else 0
    var showShizukuDialog by remember { mutableStateOf(false) }

    LaunchedEffect(totalRows, state.liveToolCalls.size) {
        if (totalRows > 0) {
            listState.animateScrollToItem(totalRows - 1)
        }
    }

    if (showShizukuDialog) {
        ShizukuSetupDialog(
            shizukuInstalled = shizukuInstalled,
            onOpenShizukuApp = {
                showShizukuDialog = false
                onOpenShizukuApp()
            },
            onDismiss = { showShizukuDialog = false }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CompactStatusPill(
                title = "Accessibility",
                subtitle = when {
                    serviceConnected -> "Active"
                    serviceEnabledInSettings -> "Awaiting bind"
                    else -> "Disabled"
                },
                tone = if (serviceConnected) PillTone.POSITIVE else PillTone.WARNING,
                onClick = onOpenAccessibilitySettings,
                modifier = Modifier.weight(1f)
            )

            CompactStatusPill(
                title = if (!shizukuRunning) "Power-user add-on" else "Shizuku",
                subtitle = when {
                    !shizukuRunning -> "Shizuku: Optional"
                    !shizukuAuthorized -> "Tap to Authorize"
                    shizukuBound -> "Connected"
                    else -> "Binding…"
                },
                tone = when {
                    shizukuRunning && shizukuAuthorized && shizukuBound -> PillTone.POSITIVE
                    shizukuRunning -> PillTone.ACCENT
                    else -> PillTone.MUTED
                },
                onClick = {
                    when {
                        !shizukuRunning -> showShizukuDialog = true
                        !shizukuAuthorized -> onRequestShizukuPermission()
                        !shizukuBound -> onBindShizukuService()
                    }
                },
                modifier = Modifier.weight(1f)
            )
        }

        WakeWordToggleBar(
            enabled = state.wakeWordEnabled,
            phase = state.wakeWordPhase,
            isPushToTalkListening = state.isListening,
            engineLabel = state.wakeEngineLabel,
            voiceLockEnabled = voiceLockEnabled,
            onToggle = onWakeWordToggle,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        if (!state.apiKeyConfigured) {
            ApiKeyWarningBanner(
                onClick = onOpenApiKeySettings,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (state.entries.isEmpty() && !state.isRunning) {
                EmptyWelcomePane(
                    onPromptPicked = onQuickPrompt,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(items = state.entries, key = { it.id }) { entry ->
                        when (entry) {
                            is ChatEntry.User -> UserBubble(text = entry.text)
                            is ChatEntry.Assistant -> AssistantBubble(
                                entry = entry,
                                onReenterApiKey = onOpenApiKeySettings
                            )
                        }
                    }

                    if (state.isRunning) {
                        item(key = "active-run-indicator") {
                            LiveProgressBubble(
                                status = state.statusLine.ifBlank { "Running…" },
                                toolCalls = state.liveToolCalls
                            )
                        }
                    }
                }
            }
        }

        CommandInputBar(
            value = state.inputText,
            isRunning = state.isRunning,
            isListening = state.isListening || state.wakeWordPhase == WakeWordPhase.CAPTURING_COMMAND,
            isVerifyingVoice = state.isVerifyingVoice,
            onValueChange = onInputChange,
            onSendClick = onSendClick,
            onMicToggle = onMicToggle,
            onScanClick = onOpenDiagnosticScan
        )
    }
}

@Composable
private fun DashboardHeader(
    matrixTitle: String,
    modelName: String,
    selectedLanguage: AppLanguage,
    apiKeyConfigured: Boolean,
    voiceLockEnabled: Boolean,
    ttsEnabled: Boolean,
    hasMessages: Boolean,
    showChatControls: Boolean,
    showStatusRow: Boolean,
    showModelTelemetry: Boolean,
    isLayoutLocked: Boolean,
    parallax: ParallaxState,
    onToggleLayoutLock: () -> Unit,
    onOpenApiKeySettings: () -> Unit,
    onOpenSetup: () -> Unit,
    onLanguageSelected: (AppLanguage) -> Unit,
    onTtsToggle: () -> Unit,
    onClearChat: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (voiceLockEnabled) JarvisColors.ActiveGreen else JarvisColors.Accent)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer {
                        translationX = -parallax.normalizedX * 4.dp.toPx()
                        translationY = -parallax.normalizedY * 2.dp.toPx()
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = matrixTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, letterSpacing = 1.6.sp),
                    color = JarvisColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = JarvisColors.AccentMuted,
                    border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.Accent,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }

            IconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleLayoutLock()
                },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = if (isLayoutLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    contentDescription = if (isLayoutLocked) "Unlock HUD layout (Edit Mode)" else "Lock HUD layout",
                    tint = if (isLayoutLocked) JarvisColors.TextSecondary else JarvisColors.Accent,
                    modifier = Modifier.size(20.dp)
                )
            }

            IconButton(
                onClick = onOpenApiKeySettings,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = "API Key Settings",
                    tint = if (apiKeyConfigured) JarvisColors.ActiveGreen else JarvisColors.WarningAmber,
                    modifier = Modifier.size(20.dp)
                )
            }

            IconButton(
                onClick = onOpenSetup,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Setup & Permissions",
                    tint = JarvisColors.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }

            if (showChatControls) {
                IconButton(
                    onClick = onTtsToggle,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = if (ttsEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                        contentDescription = if (ttsEnabled) "Mute spoken replies" else "Speak replies aloud",
                        tint = if (ttsEnabled) JarvisColors.Accent else JarvisColors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onClearChat,
                    enabled = hasMessages,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Clear conversation",
                        tint = if (hasMessages) JarvisColors.TextSecondary else JarvisColors.Border,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (showStatusRow) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 10.dp, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (showModelTelemetry) {
                    Text(
                        text = modelName,
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                Spacer(modifier = Modifier.width(8.dp))
                LanguageSelectorPill(
                    selected = selectedLanguage,
                    onSelected = onLanguageSelected
                )
            }
        }
    }
}

@Composable
private fun LanguageSelectorPill(
    selected: AppLanguage,
    onSelected: (AppLanguage) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = JarvisColors.SurfaceElevated,
            border = BorderStroke(1.dp, JarvisColors.Border),
            modifier = Modifier.clickable { expanded = true }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Language,
                    contentDescription = "Select language",
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = selected.shortLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = JarvisColors.Surface
        ) {
            AppLanguage.entries.forEach { lang ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = lang.displayLabel,
                            color = if (lang == selected) JarvisColors.Accent else JarvisColors.TextPrimary,
                            fontWeight = if (lang == selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelected(lang)
                    }
                )
            }
        }
    }
}

@Composable
private fun WakeWordToggleBar(
    enabled: Boolean,
    phase: WakeWordPhase,
    isPushToTalkListening: Boolean,
    engineLabel: String,
    voiceLockEnabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val listeningCommand = isPushToTalkListening || phase == WakeWordPhase.CAPTURING_COMMAND
    val badgeText = when {
        listeningCommand -> "Listening (Command)"
        enabled && phase == WakeWordPhase.IDLE_OFFLINE -> "Standby (Offline)"
        enabled && phase == WakeWordPhase.PROCESSING -> "Processing"
        enabled && phase == WakeWordPhase.SPEAKING -> "Speaking"
        enabled && phase == WakeWordPhase.REJECTED -> "Standby (Offline)"
        enabled -> "Standby (Offline)"
        else -> "Mic Off"
    }
    val activeAccent = when {
        listeningCommand -> JarvisColors.Accent
        phase == WakeWordPhase.PROCESSING || phase == WakeWordPhase.SPEAKING -> JarvisColors.Accent
        phase == WakeWordPhase.REJECTED -> JarvisColors.ErrorRed
        enabled -> JarvisColors.ActiveGreen
        else -> JarvisColors.TextSecondary
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onToggle(!enabled) },
        shape = RoundedCornerShape(14.dp),
        color = if (enabled || listeningCommand) JarvisColors.SurfaceElevated else JarvisColors.Surface,
        border = BorderStroke(1.dp, if (enabled || listeningCommand) activeAccent.copy(alpha = 0.45f) else JarvisColors.Border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (enabled || listeningCommand) Icons.Rounded.GraphicEq else Icons.Rounded.MicOff,
                contentDescription = null,
                tint = activeAccent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (voiceLockEnabled) "Wake Word · Lock ON" else "Wake Word",
                        style = MaterialTheme.typography.labelMedium,
                        color = JarvisColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = activeAccent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = activeAccent,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = if (enabled && phase == WakeWordPhase.IDLE_OFFLINE && !listeningCommand) {
                        engineLabel
                    } else if (listeningCommand) {
                        "Single-shot mic open — closes after command"
                    } else {
                        "RAM-only wake gating · Push-to-talk still works"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = JarvisColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = JarvisColors.Background,
                    checkedTrackColor = JarvisColors.ActiveGreen,
                    uncheckedThumbColor = JarvisColors.TextSecondary,
                    uncheckedTrackColor = JarvisColors.Background,
                    uncheckedBorderColor = JarvisColors.Border
                )
            )
        }
    }
}

@Composable
private fun CompactStatusPill(
    title: String,
    subtitle: String,
    tone: PillTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (bgColor, tintColor, borderAlpha) = when (tone) {
        PillTone.POSITIVE -> Triple(JarvisColors.ActiveGreenBg, JarvisColors.ActiveGreen, 0.35f)
        PillTone.ACCENT -> Triple(JarvisColors.AccentMuted, JarvisColors.Accent, 0.4f)
        PillTone.WARNING -> Triple(JarvisColors.WarningAmberBg, JarvisColors.WarningAmber, 0.45f)
        PillTone.MUTED -> Triple(JarvisColors.SurfaceElevated, JarvisColors.TextSecondary, 0.45f)
    }

    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(
            1.dp,
            if (tone == PillTone.MUTED) JarvisColors.Border else tintColor.copy(alpha = borderAlpha)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(tintColor)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (tone == PillTone.MUTED) JarvisColors.TextPrimary else tintColor,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ShizukuSetupDialog(
    shizukuInstalled: Boolean,
    onOpenShizukuApp: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JarvisColors.Surface,
        titleContentColor = JarvisColors.TextPrimary,
        textContentColor = JarvisColors.TextSecondary,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Terminal,
                contentDescription = null,
                tint = JarvisColors.Accent
            )
        },
        title = {
            Text(
                text = "Shizuku: Optional Add-on",
                style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 0.2.sp)
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Jarvis already works without Shizuku! For Wi-Fi, Bluetooth, or Private DNS toggles, Jarvis automatically opens the exact Android Settings panel. Power users who want silent background toggles or ADB shell commands can start Shizuku via PC USB debugging:",
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 13.sp,
                    color = JarvisColors.TextSecondary
                )
                ShizukuCommandsBlock(
                    shizukuInstalled = shizukuInstalled,
                    onOpenShizukuApp = onOpenShizukuApp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Close", color = JarvisColors.Accent)
            }
        }
    )
}

@Composable
private fun ApiKeyWarningBanner(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = JarvisColors.WarningAmber.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, JarvisColors.WarningAmber.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = JarvisColors.WarningAmber,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Offline controls only — tap to add your Gemini API key",
                style = MaterialTheme.typography.labelMedium,
                color = JarvisColors.WarningAmber,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EmptyWelcomePane(
    onPromptPicked: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = JarvisColors.AccentMuted,
            border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.4f))
        ) {
            Text(
                text = "SYS // ALL SYSTEMS ONLINE",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.Accent,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "At your service, sir.",
            style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 0.6.sp),
            color = JarvisColors.TextPrimary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "English, Hindi, or Hinglish — voice, Screen Vision, or notifications. Customize HUD & updates in the HUD tab.",
            style = MaterialTheme.typography.bodyMedium,
            color = JarvisColors.TextSecondary,
            fontSize = 13.5.sp
        )
        Spacer(modifier = Modifier.height(20.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SAMPLE_PROMPTS.forEach { suggestion ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = JarvisColors.SurfaceElevated.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.25f)),
                    modifier = Modifier.clickable { onPromptPicked(suggestion) }
                ) {
                    Text(
                        text = suggestion,
                        style = MaterialTheme.typography.labelMedium,
                        color = JarvisColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 290.dp),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp),
            color = JarvisColors.AccentMuted.copy(alpha = 0.74f),
            border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.34f))
        ) {
            SelectionContainer {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = JarvisColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantBubble(
    entry: ChatEntry.Assistant,
    onReenterApiKey: () -> Unit
) {
    val borderColor = if (entry.isError) {
        JarvisColors.ErrorRed.copy(alpha = 0.42f)
    } else {
        JarvisColors.Border.copy(alpha = 0.85f)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start
    ) {
        if (entry.toolCalls.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                entry.toolCalls.forEach { call ->
                    CollapsibleToolChip(record = call)
                }
            }
        }

        Surface(
            modifier = Modifier.widthIn(max = 320.dp),
            shape = RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
            color = if (entry.isError) {
                JarvisColors.ErrorRedBg.copy(alpha = 0.84f)
            } else {
                JarvisColors.Surface.copy(alpha = 0.74f)
            },
            border = BorderStroke(1.dp, borderColor)
        ) {
            Column {
                val clipboard = LocalClipboardManager.current
                var copiedDraft by remember(entry.id) { mutableStateOf(false) }
                val hasActionRow = entry.needsApiKeyAction || !entry.copyableText.isNullOrBlank()
                SelectionContainer {
                    Text(
                        text = entry.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (entry.isError) JarvisColors.ErrorRed else JarvisColors.TextPrimary,
                        modifier = Modifier.padding(
                            start = 14.dp,
                            end = 14.dp,
                            top = 10.dp,
                            bottom = if (hasActionRow) 6.dp else 10.dp
                        )
                    )
                }
                if (hasActionRow) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 12.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!entry.copyableText.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(entry.copyableText))
                                    copiedDraft = true
                                },
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.55f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(
                                    imageVector = if (copiedDraft) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    tint = JarvisColors.Accent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (copiedDraft) "Copied!" else "Copy",
                                    color = JarvisColors.Accent,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        if (entry.needsApiKeyAction) {
                            Button(
                                onClick = onReenterApiKey,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = JarvisColors.Accent,
                                    contentColor = JarvisColors.Background
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Re-enter API Key",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveProgressBubble(
    status: String,
    toolCalls: List<ToolCallRecord>
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start
    ) {
        if (toolCalls.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                toolCalls.forEach { call ->
                    CollapsibleToolChip(record = call, showInlineSummary = true)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = JarvisColors.Surface,
            border = BorderStroke(1.dp, JarvisColors.Border)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = JarvisColors.Accent
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun CollapsibleToolChip(
    record: ToolCallRecord,
    showInlineSummary: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }
    val statusColor = if (record.success) JarvisColors.ActiveGreen else JarvisColors.ErrorRed

    Column {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = JarvisColors.SurfaceElevated,
            border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
            modifier = Modifier.clickable { expanded = !expanded }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (record.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = if (showInlineSummary && record.resultSummary.isNotBlank()) {
                        "${record.name} · ${record.resultSummary}"
                    } else {
                        record.name
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = if (showInlineSummary) 240.dp else 180.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse tool details" else "Expand tool details",
                    tint = JarvisColors.TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Surface(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .widthIn(max = 310.dp),
                shape = RoundedCornerShape(10.dp),
                color = JarvisColors.Surface,
                border = BorderStroke(1.dp, JarvisColors.Border)
            ) {
                SelectionContainer {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = record.resultSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "ARGS",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.TextSecondary
                        )
                        Text(
                            text = record.argsJson,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = JarvisColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "OUTPUT",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.TextSecondary
                        )
                        Text(
                            text = record.rawResultJson.take(900),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = JarvisColors.TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CommandInputBar(
    value: String,
    isRunning: Boolean,
    isListening: Boolean,
    isVerifyingVoice: Boolean,
    onValueChange: (String) -> Unit,
    onSendClick: () -> Unit,
    onMicToggle: () -> Unit,
    onScanClick: () -> Unit
) {
    Surface(
        color = JarvisColors.Surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Surface(
                shape = CircleShape,
                color = JarvisColors.SurfaceElevated,
                border = BorderStroke(1.dp, JarvisColors.Border),
                modifier = Modifier
                    .size(44.dp)
                    .clickable(onClick = onScanClick)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.CenterFocusStrong,
                        contentDescription = "Diagnostic Scan",
                        tint = JarvisColors.Accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = when {
                            isVerifyingVoice -> "Verifying your voice…"
                            isListening -> "Listening…"
                            else -> "Ask (EN/Hinglish/हिंदी)"
                        },
                        color = JarvisColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                maxLines = 4,
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = JarvisColors.Accent,
                    unfocusedBorderColor = JarvisColors.Border,
                    focusedContainerColor = JarvisColors.Background,
                    unfocusedContainerColor = JarvisColors.Background,
                    focusedTextColor = JarvisColors.TextPrimary,
                    unfocusedTextColor = JarvisColors.TextPrimary,
                    cursorColor = JarvisColors.Accent
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSendClick() })
            )

            Spacer(modifier = Modifier.width(6.dp))

            val micBusy = isListening || isVerifyingVoice
            val micBg = when {
                isVerifyingVoice -> JarvisColors.WarningAmber
                isListening -> JarvisColors.ErrorRed
                else -> JarvisColors.SurfaceElevated
            }
            val micIconColor = if (micBusy) JarvisColors.Background else JarvisColors.Accent
            Surface(
                shape = CircleShape,
                color = micBg,
                border = if (micBusy) null else BorderStroke(1.dp, JarvisColors.Border),
                modifier = Modifier
                    .size(44.dp)
                    .clickable(enabled = !isRunning && !isVerifyingVoice, onClick = onMicToggle)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isVerifyingVoice) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = JarvisColors.Background
                        )
                    } else {
                        Icon(
                            imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = if (isListening) "Stop listening" else "Push to talk",
                            tint = micIconColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            val canSend = value.isNotBlank() && !isRunning
            Surface(
                shape = CircleShape,
                color = if (canSend) JarvisColors.Accent else JarvisColors.SurfaceElevated,
                modifier = Modifier
                    .size(44.dp)
                    .clickable(enabled = canSend, onClick = onSendClick)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send command",
                        tint = if (canSend) JarvisColors.Background else JarvisColors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
