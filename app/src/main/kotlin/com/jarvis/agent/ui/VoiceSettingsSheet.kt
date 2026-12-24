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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import com.jarvis.agent.agent.VoiceOption
import com.jarvis.agent.agent.VoicePreset
import com.jarvis.agent.agent.VoiceSettings
import com.jarvis.agent.agent.VoiceSettingsStore
import com.jarvis.agent.glyph.GlyphController
import com.jarvis.agent.glyph.GlyphStatus
import com.jarvis.agent.service.ReactorMode
import com.jarvis.agent.service.ReactorTheme
import com.jarvis.agent.ui.theme.JarvisColors
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Voice Choice selector + live dotted Arc Reactor Wallpaper + exclusive Nothing Phone (3a)
 * Glyph Controls card. Shown as the dedicated "HUD" tab in JarvisRootShell.
 */
@Composable
fun VoiceHudScreen(
    voiceSettings: VoiceSettings,
    activeVoiceLabel: String,
    availableVoices: List<VoiceOption>,
    reactorTheme: ReactorTheme,
    reactorMode: ReactorMode,
    glyphSupported: Boolean,
    glyphStatus: GlyphStatus,
    glyphActivePattern: String,
    glyphNote: String,
    onSelectPreset: (VoicePreset) -> Unit,
    onSelectCustomVoice: (String) -> Unit,
    onPitchChange: (Float) -> Unit,
    onRateChange: (Float) -> Unit,
    onResetVoiceDefaults: () -> Unit,
    onPreviewVoice: () -> Unit,
    onReactorThemeChange: (ReactorTheme) -> Unit,
    onSetWallpaperClick: () -> Unit,
    onGlyphPatternClick: (pattern: String, brightness: Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(JarvisColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GlyphControlsCard(
            supported = glyphSupported,
            status = glyphStatus,
            activePattern = glyphActivePattern,
            note = glyphNote,
            onPatternClick = onGlyphPatternClick
        )

        ArcReactorWallpaperCard(
            theme = reactorTheme,
            mode = reactorMode,
            onThemeChange = onReactorThemeChange,
            onSetWallpaperClick = onSetWallpaperClick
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlyphControlsCard(
    supported: Boolean,
    status: GlyphStatus,
    activePattern: String,
    note: String,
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
private fun ArcReactorWallpaperCard(
    theme: ReactorTheme,
    mode: ReactorMode,
    onThemeChange: (ReactorTheme) -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Wallpaper,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Dotted Arc Reactor Wallpaper",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = JarvisColors.TextPrimary,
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
                    .height(172.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                ArcReactorMiniPreview(
                    theme = theme,
                    reactive = mode != ReactorMode.IDLE,
                    modifier = Modifier.fillMaxSize()
                )
                Text(
                    text = "AMOLED · 30 FPS · REACTIVE",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (theme == ReactorTheme.CYAN) {
                        JarvisColors.Accent.copy(alpha = 0.7f)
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

            Button(
                onClick = onSetWallpaperClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = JarvisColors.Accent,
                    contentColor = JarvisColors.Background
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Wallpaper,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Set Arc Reactor Wallpaper",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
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
