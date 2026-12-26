package com.jarvis.agent.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.BuildConfig
import com.jarvis.agent.agent.CommandAlias
import com.jarvis.agent.agent.CommandAliasStore
import com.jarvis.agent.agent.VoiceOption
import com.jarvis.agent.agent.VoicePreset
import com.jarvis.agent.agent.VoiceSettings
import com.jarvis.agent.agent.VoiceSettingsStore
import com.jarvis.agent.ai.AiMatrix
import com.jarvis.agent.data.AppFontFamily
import com.jarvis.agent.data.CustomizationState
import com.jarvis.agent.data.EssentialKeyTriggerMode
import com.jarvis.agent.data.GlyphVibe
import com.jarvis.agent.data.MicSensitivity
import com.jarvis.agent.data.ModesAndKeyState
import com.jarvis.agent.glyph.GlyphController
import com.jarvis.agent.glyph.GlyphStatus
import com.jarvis.agent.protocols.StarkProtocol
import com.jarvis.agent.security.AppEncryptionState
import com.jarvis.agent.service.ArcReactorState
import com.jarvis.agent.service.ReactorMode
import com.jarvis.agent.service.ReactorTheme
import com.jarvis.agent.ui.theme.JarvisColors
import com.jarvis.agent.updater.ReleaseInfo
import com.jarvis.agent.updater.UpdateStatus
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * HUD Tab: App Encryption & Privacy, Smart Modes (Gaming / Study Focus), Nothing Phone (3a)
 * Essential Key Trigger, AI Matrix Switcher, Material 3 Customize Look (Color Wheel & Fonts),
 * Mark-Series Suit Protocols, Diagnostic Scan HUD, Arc Reactor Chat Background,
 * Mic & Battery Care, Now Bar Pill, Notification Reader, Custom Aliases, OTA Updater,
 * Toggleable Lively Glyph Animations, and Voice Choice selector.
 */
@Composable
fun VoiceHudScreen(
    activeMatrix: AiMatrix,
    encryptionState: AppEncryptionState,
    modesState: ModesAndKeyState,
    proactiveState: com.jarvis.agent.data.ProactiveState,
    batteryDiagnostics: com.jarvis.agent.monitor.BatteryDiagnostics,
    briefingGenerating: Boolean,
    lastBriefingText: String,
    canvasWidgetCount: Int,
    canvasLayoutLocked: Boolean,
    userMemories: Map<String, String>,
    accessibilityConnected: Boolean,
    shizukuReady: Boolean,
    shizukuInstalled: Boolean,
    essentialShizukuNote: String,
    customization: CustomizationState,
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
    onToggleCanvasLock: () -> Unit,
    onResetCanvasLayout: () -> Unit,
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
    onOpenShizukuApp: () -> Unit,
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
    onSelectThemePreset: (com.jarvis.agent.data.JarvisThemePreset) -> Unit,
    onSelectGradientPreset: (com.jarvis.agent.data.OneUiGradientPreset) -> Unit,
    onGlassBlurChange: (Float) -> Unit,
    onCardOpacityChange: (Float) -> Unit,
    onCornerRadiusChange: (Float) -> Unit,
    onGradientGlowToggle: (Boolean) -> Unit,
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
    onSelectPreset: (VoicePreset) -> Unit,
    onSelectCustomVoice: (String) -> Unit,
    onPitchChange: (Float) -> Unit,
    onRateChange: (Float) -> Unit,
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
    onGlyphPatternClick: (pattern: String, brightness: Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        com.jarvis.agent.ui.theme.ThemeEngineCard(
            customization = customization,
            onSelectPreset = onSelectThemePreset,
            onSelectGradient = onSelectGradientPreset,
            onBlurChange = onGlassBlurChange,
            onOpacityChange = onCardOpacityChange,
            onCornerRadiusChange = onCornerRadiusChange,
            onGradientGlowToggle = onGradientGlowToggle,
            onCustomAccentChange = onCustomAccentChange,
            onResetDefaults = onResetToMatrixDefault
        )

        com.jarvis.agent.ui.canvas.HudCanvasSettingsCard(
            widgetCount = canvasWidgetCount,
            isLocked = canvasLayoutLocked,
            onToggleLock = onToggleCanvasLock,
            onResetDefaultLayout = onResetCanvasLayout
        )

        MorningBriefingCard(
            proactiveState = proactiveState,
            isGenerating = briefingGenerating,
            lastBriefingPreview = lastBriefingText,
            onToggleEnabled = onMorningBriefingToggle,
            onWindowChange = onMorningWindowChange,
            onTestBriefing = onTestMorningBriefing
        )

        DiagnosticsWatchdogCard(
            proactiveState = proactiveState,
            diagnostics = batteryDiagnostics,
            onToggleEnabled = onWatchdogToggle,
            onThresholdChange = onTempThresholdChange,
            onCoolDownNow = onCoolDownNow
        )

        VipGatekeeperCard(
            proactiveState = proactiveState,
            notifListenerEnabled = notifListenerEnabled,
            onRepeatCallerToggle = onRepeatCallerToggle,
            onAddVip = onAddVipContact,
            onRemoveVip = onRemoveVipContact,
            onOpenNotificationAccess = onOpenNotificationAccess
        )

        JarvisMemoryCard(
            memories = userMemories,
            onDeleteMemory = onDeleteMemory,
            onClearAll = onClearAllMemories
        )

        VoiceBargeInCard(
            enabled = modesState.voiceBargeInEnabled,
            onToggle = onVoiceBargeInToggle
        )

        if (!shizukuReady) {
            ShizukuSetupHelperCard(
                shizukuInstalled = shizukuInstalled,
                onOpenShizukuApp = onOpenShizukuApp
            )
        }

        AppEncryptionCard(
            encryptionState = encryptionState,
            aliasCount = customAliases.size,
            onEncryptionToggle = onEncryptionToggle,
            onBlockScreenshotsToggle = onBlockScreenshotsToggle,
            onWipeHistory = onWipeEncryptedHistory
        )

        SmartModesCard(
            modesState = modesState,
            onTriggerProtocol = onTriggerProtocol,
            onAddBlockedPackage = onAddBlockedPackage,
            onRemoveBlockedPackage = onRemoveBlockedPackage,
            onResetBlockedPackages = onResetBlockedPackages
        )

        EssentialKeyCard(
            modesState = modesState,
            accessibilityConnected = accessibilityConnected,
            shizukuReady = shizukuReady,
            essentialShizukuNote = essentialShizukuNote,
            onEnabledToggle = onEssentialKeyEnabledToggle,
            onOnlyModeToggle = onEssentialKeyOnlyToggle,
            onTriggerModeChange = onEssentialKeyTriggerModeChange,
            onDetectClick = onDetectEssentialKeyClick,
            onCancelDetectClick = onCancelDetectEssentialKeyClick,
            onClearDetectedKey = onClearDetectedEssentialKey,
            onFreeEssentialKeyClick = onFreeEssentialKeyClick,
            onRestoreEssentialSpaceClick = onRestoreEssentialSpaceClick
        )

        AiMatrixSwitcherCard(
            activeMatrix = activeMatrix,
            onSelectMatrix = onSelectMatrix
        )

        CustomizeLookCard(
            customization = customization,
            onCustomAccentChange = onCustomAccentChange,
            onDynamicColorToggle = onDynamicColorToggle,
            onFontSelected = onFontSelected,
            onResetToMatrixDefault = onResetToMatrixDefault
        )

        StarkProtocolsCard(
            onTriggerProtocol = onTriggerProtocol,
            onOpenDiagnosticScan = onOpenDiagnosticScan
        )

        MicAndBatteryCareCard(
            sensitivity = customization.micSensitivity,
            pauseOnLowBattery = customization.pauseWakeOnLowBattery,
            onSensitivityChange = onMicSensitivityChange,
            onPauseOnLowBatteryChange = onPauseLowBatteryChange
        )

        ArcReactorChatBackgroundCard(
            theme = reactorTheme,
            mode = reactorMode,
            opacity = reactorChatOpacity,
            onThemeChange = onReactorThemeChange,
            onOpacityChange = onReactorOpacityChange,
            onSetWallpaperClick = onSetWallpaperClick
        )

        NowBarOverlayCard(
            running = nowBarRunning,
            permissionGranted = overlayPermissionGranted,
            onToggle = onNowBarToggle
        )

        NotificationReaderCard(
            enabled = notifListenerEnabled,
            cachedCount = notifCachedCount,
            onOpenSettings = onOpenNotificationAccess
        )

        CustomAliasesCard(
            customAliases = customAliases,
            onAddAlias = onAddAlias,
            onRemoveAlias = onRemoveAlias
        )

        AppUpdatesCard(
            status = updateStatus,
            silentCheckOnLaunch = silentUpdateCheck,
            onCheckUpdates = onCheckUpdates,
            onSilentCheckChange = onSilentUpdateCheckChange,
            onDownloadUpdate = onDownloadUpdate,
            onInstallUpdate = onInstallUpdate,
            onOpenReleasesPage = onOpenReleasesPage
        )

        GlyphControlsCard(
            supported = glyphSupported,
            status = glyphStatus,
            activePattern = glyphActivePattern,
            note = glyphNote,
            reactiveEnabled = customization.reactiveGlyphEnabled,
            selectedVibe = customization.glyphVibe,
            onReactiveToggle = onReactiveGlyphToggle,
            onVibeSelected = onGlyphVibeSelected,
            onPatternClick = onGlyphPatternClick
        )

        VoiceProfileCard(
            settings = voiceSettings,
            activeVoiceLabel = activeVoiceLabel,
            availableVoices = availableVoices,
            onSelectPreset = onSelectPreset,
            onSelectCustomVoice = onSelectCustomVoice
        )

        VoiceTuningCard(
            settings = voiceSettings,
            onPitchChange = onPitchChange,
            onRateChange = onRateChange,
            onResetDefaults = onResetVoiceDefaults,
            onPreviewVoice = onPreviewVoice
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun MicAndBatteryCareCard(
    sensitivity: MicSensitivity,
    pauseOnLowBattery: Boolean,
    onSensitivityChange: (MicSensitivity) -> Unit,
    onPauseOnLowBatteryChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Far-Field Mic & Battery Saver",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = JarvisColors.TextPrimary
            )
            Text(
                text = "Mic Sensitivity (VOICE_RECOGNITION + AGC)",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.TextSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MicSensitivity.entries.forEach { option ->
                    val selected = option == sensitivity
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) JarvisColors.AccentMuted else JarvisColors.Background,
                        border = BorderStroke(1.dp, if (selected) JarvisColors.Accent else JarvisColors.Border),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSensitivityChange(option) }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = if (selected) JarvisColors.Accent else JarvisColors.TextSecondary,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Pause Wake Word when Battery < 20%",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = pauseOnLowBattery,
                    onCheckedChange = onPauseOnLowBatteryChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = JarvisColors.Background,
                        checkedTrackColor = JarvisColors.Accent,
                        uncheckedThumbColor = JarvisColors.TextSecondary,
                        uncheckedTrackColor = JarvisColors.Background,
                        uncheckedBorderColor = JarvisColors.Border
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlyphControlsCard(
    supported: Boolean,
    status: GlyphStatus,
    activePattern: String,
    note: String,
    reactiveEnabled: Boolean,
    selectedVibe: GlyphVibe,
    onReactiveToggle: (Boolean) -> Unit,
    onVibeSelected: (GlyphVibe) -> Unit,
    onPatternClick: (pattern: String, brightness: Int?) -> Unit
) {
    var previewOnOtherDevice by remember { mutableStateOf(false) }
    var torchBrightness by remember { mutableFloatStateOf(85f) }
    var copiedDebug by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val showGrid = supported || previewOnOtherDevice

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(
            1.dp,
            if (supported && status == GlyphStatus.READY) {
                JarvisColors.Accent.copy(alpha = 0.45f)
            } else {
                JarvisColors.Border
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = if (supported) JarvisColors.Accent else JarvisColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Nothing Phone (3a) Glyph",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = status.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            status == GlyphStatus.READY -> JarvisColors.ActiveGreen
                            status == GlyphStatus.AUTH_FAILED -> JarvisColors.WarningAmber
                            else -> JarvisColors.TextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!supported) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Preview",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.TextSecondary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(
                            checked = previewOnOtherDevice,
                            onCheckedChange = { previewOnOtherDevice = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = JarvisColors.Background,
                                checkedTrackColor = JarvisColors.Accent,
                                uncheckedThumbColor = JarvisColors.TextSecondary,
                                uncheckedTrackColor = JarvisColors.Background,
                                uncheckedBorderColor = JarvisColors.Border
                            )
                        )
                    }
                }
            }

            if (showGrid) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Reactive Glyph Animations",
                            style = MaterialTheme.typography.labelMedium,
                            color = JarvisColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Lively ripples on Listen, Think & Speak",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = JarvisColors.TextSecondary
                        )
                    }
                    Switch(
                        checked = reactiveEnabled,
                        onCheckedChange = onReactiveToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = JarvisColors.Background,
                            checkedTrackColor = JarvisColors.Accent,
                            uncheckedThumbColor = JarvisColors.TextSecondary,
                            uncheckedTrackColor = JarvisColors.Background,
                            uncheckedBorderColor = JarvisColors.Border
                        )
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GlyphVibe.entries.forEach { vibe ->
                        val chosen = vibe == selectedVibe
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (chosen) JarvisColors.AccentMuted else JarvisColors.Background,
                            border = BorderStroke(1.dp, if (chosen) JarvisColors.Accent else JarvisColors.Border),
                            modifier = Modifier.clickable {
                                onVibeSelected(vibe)
                                onPatternClick(vibe.id, null)
                            }
                        ) {
                            Text(
                                text = vibe.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (chosen) JarvisColors.Accent else JarvisColors.TextSecondary,
                                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                if (!supported) {
                    Text(
                        text = "Preview mode — taps safely report unsupported on non-3a devices.",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                } else if (note.isNotBlank()) {
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.Accent
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Torch Brightness",
                        style = MaterialTheme.typography.labelMedium,
                        color = JarvisColors.TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${torchBrightness.roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.Accent
                    )
                }
                Slider(
                    value = torchBrightness,
                    onValueChange = { torchBrightness = it },
                    valueRange = 10f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = JarvisColors.Accent,
                        activeTrackColor = JarvisColors.Accent,
                        inactiveTrackColor = JarvisColors.SurfaceElevated
                    )
                )

                val buttons = listOf(
                    "Torch" to ("torch" to torchBrightness.roundToInt()),
                    "Dim" to ("dim" to 18),
                    "Arc Pulse" to ("arc_pulse" to null),
                    "Wave" to ("wave" to null),
                    "Breathe" to ("breathe" to null),
                    "SOS" to ("sos" to null),
                    "Double Blink" to ("double_blink" to null),
                    "Battery Bar" to ("battery" to null),
                    "Off" to ("off" to 0)
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    buttons.forEach { (label, spec) ->
                        val (pattern, bright) = spec
                        val isActive = activePattern.startsWith(pattern) && pattern != "off"
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isActive) JarvisColors.AccentMuted else JarvisColors.Background,
                            border = BorderStroke(
                                1.dp,
                                if (isActive) JarvisColors.Accent else JarvisColors.Border
                            ),
                            modifier = Modifier.clickable { onPatternClick(pattern, bright) }
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isActive) JarvisColors.Accent else JarvisColors.TextPrimary,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                if (status == GlyphStatus.AUTH_FAILED || (supported && status != GlyphStatus.READY)) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = JarvisColors.Background,
                        border = BorderStroke(1.dp, JarvisColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Debug key tip (if using default NothingKey=test):",
                                style = MaterialTheme.typography.labelSmall,
                                color = JarvisColors.TextSecondary
                            )
                            SelectionContainer {
                                Text(
                                    text = GlyphController.ADB_DEBUG_COMMAND,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = JarvisColors.Accent
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(GlyphController.ADB_DEBUG_COMMAND))
                                    copiedDebug = true
                                },
                                border = BorderStroke(1.dp, JarvisColors.Border)
                            ) {
                                Icon(
                                    imageVector = if (copiedDebug) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    tint = JarvisColors.Accent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (copiedDebug) "Copied!" else "Copy ADB Debug Command",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisColors.TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiMatrixSwitcherCard(
    activeMatrix: AiMatrix,
    onSelectMatrix: (AiMatrix) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, activeMatrix.primaryColor.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = activeMatrix.primaryColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Switch A.I. Matrix",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = "Swaps persona, theme color, Arc Reactor core, TTS pitch & Glyph style",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AiMatrix.entries.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { matrix ->
                            val selected = matrix == activeMatrix
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) matrix.mutedColor else JarvisColors.Background,
                                border = BorderStroke(
                                    if (selected) 1.5.dp else 1.dp,
                                    if (selected) matrix.primaryColor else JarvisColors.Border
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onSelectMatrix(matrix) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(matrix.primaryColor)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = matrix.displayName,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) matrix.primaryColor else JarvisColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = matrix.tagline,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                        color = JarvisColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StarkProtocolsCard(
    onTriggerProtocol: (StarkProtocol) -> Unit,
    onOpenDiagnosticScan: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Mark-Series Suit Protocols",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = JarvisColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StarkProtocol.entries.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { protocol ->
                            val isEmergency = protocol == StarkProtocol.VERONICA
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isEmergency) JarvisColors.ErrorRedBg.copy(alpha = 0.65f) else JarvisColors.Background,
                                border = BorderStroke(
                                    1.dp,
                                    if (isEmergency) JarvisColors.ErrorRed.copy(alpha = 0.45f) else JarvisColors.Accent.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onTriggerProtocol(protocol) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = protocol.title.removeSuffix(" Protocol"),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isEmergency) JarvisColors.ErrorRed else JarvisColors.Accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = protocol.shortDescription,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 12.sp),
                                        color = JarvisColors.TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onOpenDiagnosticScan,
                colors = ButtonDefaults.buttonColors(
                    containerColor = JarvisColors.Accent,
                    contentColor = JarvisColors.Background
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.CenterFocusStrong,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Launch Diagnostic Scan HUD",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun ArcReactorChatBackgroundCard(
    theme: ReactorTheme,
    mode: ReactorMode,
    opacity: Float,
    onThemeChange: (ReactorTheme) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onSetWallpaperClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Chat Background: Dotted Arc Reactor",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = JarvisColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = mode.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.Accent
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(152.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(JarvisColors.Background),
                contentAlignment = Alignment.Center
            ) {
                ArcReactorChatBackground(
                    theme = theme,
                    mode = mode,
                    opacity = opacity,
                    modifier = Modifier.fillMaxSize()
                )
                Text(
                    text = "IN-APP CHAT · 30 FPS · REACTIVE",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (theme == ReactorTheme.CYAN) {
                        JarvisColors.Accent.copy(alpha = 0.72f)
                    } else {
                        Color.White.copy(alpha = 0.65f)
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReactorTheme.entries.forEach { option ->
                    val selected = option == theme
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) JarvisColors.AccentMuted else JarvisColors.Background,
                        border = BorderStroke(
                            1.dp,
                            if (selected) JarvisColors.Accent else JarvisColors.Border
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onThemeChange(option) }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) JarvisColors.Accent else JarvisColors.TextSecondary,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Background Opacity",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${(opacity * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.Accent
                )
            }
            Slider(
                value = opacity,
                onValueChange = onOpacityChange,
                valueRange = ArcReactorState.MIN_CHAT_OPACITY..ArcReactorState.MAX_CHAT_OPACITY,
                colors = SliderDefaults.colors(
                    thumbColor = JarvisColors.Accent,
                    activeTrackColor = JarvisColors.Accent,
                    inactiveTrackColor = JarvisColors.SurfaceElevated
                )
            )

            TextButton(
                onClick = onSetWallpaperClick,
                modifier = Modifier.align(Alignment.End)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Wallpaper,
                    contentDescription = null,
                    tint = JarvisColors.TextSecondary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Also set as phone live wallpaper (optional)",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun NowBarOverlayCard(
    running: Boolean,
    permissionGranted: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(
            1.dp,
            if (running) JarvisColors.Accent.copy(alpha = 0.5f) else JarvisColors.Border
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Layers,
                contentDescription = null,
                tint = if (running) JarvisColors.Accent else JarvisColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Now Bar Floating Pill",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = JarvisColors.TextPrimary
                )
                Text(
                    text = when {
                        running -> "Active over other apps — tap pill to talk or drag"
                        !permissionGranted -> "Requires 'Display over other apps' permission"
                        else -> "Sleek draggable pill overlay + Quick Settings Tile"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (running) JarvisColors.ActiveGreen else JarvisColors.TextSecondary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = running,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = JarvisColors.Background,
                    checkedTrackColor = JarvisColors.Accent,
                    uncheckedThumbColor = JarvisColors.TextSecondary,
                    uncheckedTrackColor = JarvisColors.Background,
                    uncheckedBorderColor = JarvisColors.Border
                )
            )
        }
    }
}

@Composable
private fun NotificationReaderCard(
    enabled: Boolean,
    cachedCount: Int,
    onOpenSettings: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(
            1.dp,
            if (enabled) JarvisColors.ActiveGreen.copy(alpha = 0.4f) else JarvisColors.Border
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = if (enabled) JarvisColors.ActiveGreen else JarvisColors.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Notification Reader & Smart Reply",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = if (enabled) {
                            "Active · $cachedCount recent message(s) in RAM buffer (max 15)"
                        } else {
                            "Optional · Read & reply to WhatsApp/SMS hands-free"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (enabled) JarvisColors.ActiveGreen else JarvisColors.TextSecondary
                    )
                }
            }
            OutlinedButton(
                onClick = onOpenSettings,
                border = BorderStroke(1.dp, if (enabled) JarvisColors.ActiveGreen.copy(alpha = 0.45f) else JarvisColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (enabled) "Manage Notification Access" else "Enable Notification Access",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (enabled) JarvisColors.ActiveGreen else JarvisColors.Accent
                )
            }
        }
    }
}

@Composable
private fun CustomAliasesCard(
    customAliases: List<CommandAlias>,
    onAddAlias: (String, String) -> Unit,
    onRemoveAlias: (String) -> Unit
) {
    var phraseInput by remember { mutableStateOf("") }
    var targetInput by remember { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Custom Command Aliases",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = "Built-in lock: \"lockdown\", \"screen band karo\", \"lock phone\"",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
            }

            if (customAliases.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    customAliases.forEach { alias ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = JarvisColors.Background,
                            border = BorderStroke(1.dp, JarvisColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "\"${alias.phrase}\"  →  \"${alias.targetCommand}\"",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onRemoveAlias(alias.phrase) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove alias",
                                        tint = JarvisColors.TextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = phraseInput,
                    onValueChange = { phraseInput = it },
                    placeholder = { Text("Say…", fontSize = 12.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisColors.Accent,
                        unfocusedBorderColor = JarvisColors.Border,
                        focusedTextColor = JarvisColors.TextPrimary,
                        unfocusedTextColor = JarvisColors.TextPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = targetInput,
                    onValueChange = { targetInput = it },
                    placeholder = { Text("Action…", fontSize = 12.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisColors.Accent,
                        unfocusedBorderColor = JarvisColors.Border,
                        focusedTextColor = JarvisColors.TextPrimary,
                        unfocusedTextColor = JarvisColors.TextPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = {
                    val p = phraseInput.trim()
                    val t = targetInput.trim()
                    if (p.isNotEmpty() && t.isNotEmpty()) {
                        onAddAlias(p, t)
                        phraseInput = ""
                        targetInput = ""
                    }
                },
                enabled = phraseInput.isNotBlank() && targetInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = JarvisColors.Accent,
                    contentColor = JarvisColors.Background
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Save Alias",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun AppUpdatesCard(
    status: UpdateStatus,
    silentCheckOnLaunch: Boolean,
    onCheckUpdates: () -> Unit,
    onSilentCheckChange: (Boolean) -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit,
    onInstallUpdate: (File) -> Unit,
    onOpenReleasesPage: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(
            1.dp,
            if (status is UpdateStatus.UpdateAvailable || status is UpdateStatus.ReadyToInstall) {
                JarvisColors.ActiveGreen.copy(alpha = 0.55f)
            } else {
                JarvisColors.Border
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "In-App Updates (OTA)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = "Current: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Silent check on launch",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = silentCheckOnLaunch,
                    onCheckedChange = onSilentCheckChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = JarvisColors.Background,
                        checkedTrackColor = JarvisColors.Accent,
                        uncheckedThumbColor = JarvisColors.TextSecondary,
                        uncheckedTrackColor = JarvisColors.Background,
                        uncheckedBorderColor = JarvisColors.Border
                    )
                )
            }

            when (status) {
                is UpdateStatus.Idle -> Unit

                is UpdateStatus.Checking -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = JarvisColors.Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Checking GitHub Releases…",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.Accent
                        )
                    }
                }

                is UpdateStatus.UpToDate -> {
                    Text(
                        text = "You're up to date (v${status.currentVersion}), sir.",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.ActiveGreen
                    )
                }

                is UpdateStatus.UpdateAvailable -> {
                    val release = status.release
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = JarvisColors.Background,
                        border = BorderStroke(1.dp, JarvisColors.ActiveGreen.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Update available: ${release.tagName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = JarvisColors.ActiveGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = release.changelog.take(280),
                                style = MaterialTheme.typography.labelSmall,
                                color = JarvisColors.TextSecondary
                            )
                            Button(
                                onClick = { onDownloadUpdate(release) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = JarvisColors.ActiveGreen,
                                    contentColor = JarvisColors.Background
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Download & Install ${release.tagName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                is UpdateStatus.Downloading -> {
                    val pct = (status.progress * 100f).roundToInt()
                    val mb = status.downloadedBytes / (1024f * 1024f)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Downloading ${status.release.apkName}… $pct% (%.1f MB)".format(Locale.US, mb),
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.Accent
                        )
                        LinearProgressIndicator(
                            progress = { status.progress },
                            color = JarvisColors.Accent,
                            trackColor = JarvisColors.SurfaceElevated,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                is UpdateStatus.ReadyToInstall -> {
                    Button(
                        onClick = { onInstallUpdate(status.apkFile) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisColors.ActiveGreen,
                            contentColor = JarvisColors.Background
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Install ${status.release.tagName}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                is UpdateStatus.Error -> {
                    Text(
                        text = status.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.WarningAmber
                    )
                    if (status.showOpenReleases) {
                        OutlinedButton(
                            onClick = onOpenReleasesPage,
                            border = BorderStroke(1.dp, JarvisColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Open GitHub Releases",
                                style = MaterialTheme.typography.labelMedium,
                                color = JarvisColors.Accent
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onCheckUpdates,
                enabled = status !is UpdateStatus.Checking && status !is UpdateStatus.Downloading,
                border = BorderStroke(1.dp, JarvisColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Check for Updates",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun ArcReactorMiniPreview(
    theme: ReactorTheme,
    reactive: Boolean,
    modifier: Modifier = Modifier
) {
    var tick by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(reactive) {
        while (true) {
            tick += if (reactive) 0.085f else 0.035f
            delay(33L)
        }
    }

    val dotColor = if (theme == ReactorTheme.CYAN) Color(0xFF00E5FF) else Color(0xFFE8F5FF)
    val coreColor = if (theme == ReactorTheme.CYAN) Color(0xFFA8F9FF) else Color.White

    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height * 0.46f
        val baseR = min(size.width, size.height) * 0.36f
        val breath = 0.5f + 0.5f * sin((tick * 1.4f).toDouble()).toFloat()

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    coreColor.copy(alpha = 0.38f + breath * 0.14f),
                    dotColor.copy(alpha = 0.12f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = baseR * 0.9f
            ),
            radius = baseR * 0.9f,
            center = Offset(cx, cy)
        )

        val outerRot = tick * 12f
        for (i in 0 until 48) {
            val rad = Math.toRadians((outerRot + i * (360f / 48f)).toDouble())
            val highlight = i % 6 == 0
            drawCircle(
                color = dotColor.copy(alpha = if (highlight) 0.72f else 0.34f),
                radius = if (highlight) 2.2.dp.toPx() else 1.4.dp.toPx(),
                center = Offset(cx + cos(rad).toFloat() * baseR, cy + sin(rad).toFloat() * baseR)
            )
        }

        val coilRot = -tick * 22f
        for (s in 0 until 10) {
            val angle = coilRot + s * 36f
            for (row in 0 until 3) {
                val r = baseR * (0.68f + row * 0.10f)
                for (col in -1..1) {
                    val rad = Math.toRadians((angle + col * 3.5f).toDouble())
                    drawCircle(
                        color = dotColor.copy(alpha = 0.55f + row * 0.14f),
                        radius = 1.9.dp.toPx(),
                        center = Offset(cx + cos(rad).toFloat() * r, cy + sin(rad).toFloat() * r)
                    )
                }
            }
        }

        val innerRot = tick * 34f
        for (i in 0 until 20) {
            val rad = Math.toRadians((innerRot + i * 18f).toDouble())
            drawCircle(
                color = coreColor.copy(alpha = 0.70f + breath * 0.25f),
                radius = 1.9.dp.toPx(),
                center = Offset(
                    cx + cos(rad).toFloat() * baseR * 0.42f,
                    cy + sin(rad).toFloat() * baseR * 0.42f
                )
            )
        }

        drawCircle(
            color = coreColor.copy(alpha = 0.85f + breath * 0.15f),
            radius = 3.2.dp.toPx(),
            center = Offset(cx, cy)
        )
        for (i in 0 until 6) {
            val rad = Math.toRadians(i * 60.0 + tick * 20.0)
            drawCircle(
                color = coreColor.copy(alpha = 0.78f),
                radius = 2.0.dp.toPx(),
                center = Offset(
                    cx + cos(rad).toFloat() * baseR * 0.16f,
                    cy + sin(rad).toFloat() * baseR * 0.16f
                )
            )
        }
    }
}

@Composable
private fun VoiceProfileCard(
    settings: VoiceSettings,
    activeVoiceLabel: String,
    availableVoices: List<VoiceOption>,
    onSelectPreset: (VoicePreset) -> Unit,
    onSelectCustomVoice: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.RecordVoiceOver,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Voice Choice",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = activeVoiceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.Accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            VoicePreset.entries.forEach { preset ->
                val selected = settings.preset == preset
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) JarvisColors.AccentMuted else JarvisColors.Background,
                    border = BorderStroke(
                        1.dp,
                        if (selected) JarvisColors.Accent.copy(alpha = 0.7f) else JarvisColors.Border
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectPreset(preset) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = if (selected) JarvisColors.Accent else JarvisColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                color = JarvisColors.TextPrimary,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                            Text(
                                text = preset.subtitle,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = JarvisColors.TextSecondary
                            )
                        }
                    }
                }
            }

            if (settings.preset == VoicePreset.CUSTOM) {
                if (availableVoices.isEmpty()) {
                    Text(
                        text = "No English/Hindi TTS voices reported by the device engine yet.",
                        style = MaterialTheme.typography.labelMedium,
                        color = JarvisColors.TextSecondary
                    )
                } else {
                    Text(
                        text = "Installed TTS Voices (${availableVoices.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        availableVoices.take(24).forEach { voice ->
                            val isChosen = voice.name == settings.customVoiceName
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isChosen) JarvisColors.AccentMuted else JarvisColors.Background,
                                border = BorderStroke(
                                    1.dp,
                                    if (isChosen) JarvisColors.Accent else JarvisColors.Border
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectCustomVoice(voice.name) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = voice.displayLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isChosen) JarvisColors.Accent else JarvisColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isChosen) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = JarvisColors.Accent,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceTuningCard(
    settings: VoiceSettings,
    onPitchChange: (Float) -> Unit,
    onRateChange: (Float) -> Unit,
    onResetDefaults: () -> Unit,
    onPreviewVoice: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Pitch",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "%.2f".format(Locale.US, settings.pitch),
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.Accent
                )
            }
            Slider(
                value = settings.pitch,
                onValueChange = onPitchChange,
                valueRange = VoiceSettingsStore.MIN_PITCH..VoiceSettingsStore.MAX_PITCH,
                colors = SliderDefaults.colors(
                    thumbColor = JarvisColors.Accent,
                    activeTrackColor = JarvisColors.Accent,
                    inactiveTrackColor = JarvisColors.SurfaceElevated
                )
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Speech Rate",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "%.2fx".format(Locale.US, settings.speechRate),
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.Accent
                )
            }
            Slider(
                value = settings.speechRate,
                onValueChange = onRateChange,
                valueRange = VoiceSettingsStore.MIN_RATE..VoiceSettingsStore.MAX_RATE,
                colors = SliderDefaults.colors(
                    thumbColor = JarvisColors.Accent,
                    activeTrackColor = JarvisColors.Accent,
                    inactiveTrackColor = JarvisColors.SurfaceElevated
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPreviewVoice,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisColors.Accent,
                        contentColor = JarvisColors.Background
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Preview Voice",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onResetDefaults,
                    border = BorderStroke(1.dp, JarvisColors.Border)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = "Reset defaults",
                        tint = JarvisColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Reset",
                        style = MaterialTheme.typography.labelMedium,
                        color = JarvisColors.TextSecondary
                    )
                }
            }
        }
    }
}
