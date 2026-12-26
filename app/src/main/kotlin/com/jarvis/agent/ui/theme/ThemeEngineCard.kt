package com.jarvis.agent.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.data.CustomizationState
import com.jarvis.agent.data.JarvisThemePreset
import com.jarvis.agent.data.OneUiGradientPreset
import kotlin.math.roundToInt

private val THEME_QUICK_ACCENTS: List<Pair<String, Color>> = listOf(
    "Cyan" to Color(0xFF00E5FF),
    "Nothing Red" to NOTHING_SIGNATURE_RED,
    "Electric" to Color(0xFF3B82F6),
    "Coral" to Color(0xFFFF5E6C),
    "Violet" to Color(0xFF8B5CF6),
    "Emerald" to Color(0xFF10B981),
    "Gold" to Color(0xFFFFD54F),
    "White" to Color(0xFFFFFFFF)
)

/**
 * Full Theme Engine control panel for HUD Settings: live preset switcher
 * (Default Stark HUD / One UI 9 Vibrant / Nothing OS 5.0 Frosted Glass),
 * vibrant gradient palette selector, glass blur intensity, card translucency,
 * corner roundness (squircle to sharp), accent swatches, and gradient glow toggle.
 */
@Composable
fun ThemeEngineCard(
    customization: CustomizationState,
    onSelectPreset: (JarvisThemePreset) -> Unit,
    onSelectGradient: (OneUiGradientPreset) -> Unit,
    onBlurChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onCornerRadiusChange: (Float) -> Unit,
    onGradientGlowToggle: (Boolean) -> Unit,
    onCustomAccentChange: (Long?) -> Unit,
    onResetDefaults: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = LocalJarvisThemeSpec.current
    JarvisThemedCardBox(
        spec = spec,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = spec.accent.copy(alpha = 0.16f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = spec.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (spec.isNothingGlass) "THEME ENGINE" else "Theme Engine",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = spec.textPrimary
                    )
                    Text(
                        text = "${customization.themePreset.displayName} · ${customization.cornerRadiusDp.roundToInt()}dp · ${(customization.cardOpacity * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = spec.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = spec.accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, spec.accent.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = customization.themePreset.badge,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = spec.accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            ThemeEngineControlsBody(
                customization = customization,
                spec = spec,
                onSelectPreset = onSelectPreset,
                onSelectGradient = onSelectGradient,
                onBlurChange = onBlurChange,
                onOpacityChange = onOpacityChange,
                onCornerRadiusChange = onCornerRadiusChange,
                onGradientGlowToggle = onGradientGlowToggle,
                onCustomAccentChange = onCustomAccentChange,
                onResetDefaults = onResetDefaults
            )
        }
    }
}

/**
 * Compact live Theme & Frosted Glass picker opened right from HUD Canvas Edit Mode.
 */
@Composable
fun ThemeQuickSheetDialog(
    customization: CustomizationState,
    onDismiss: () -> Unit,
    onSelectPreset: (JarvisThemePreset) -> Unit,
    onSelectGradient: (OneUiGradientPreset) -> Unit,
    onBlurChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onCornerRadiusChange: (Float) -> Unit,
    onGradientGlowToggle: (Boolean) -> Unit,
    onCustomAccentChange: (Long?) -> Unit,
    onResetDefaults: () -> Unit
) {
    val spec = LocalJarvisThemeSpec.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = spec.surface.copy(alpha = 0.96f),
        titleContentColor = spec.textPrimary,
        textContentColor = spec.textSecondary,
        shape = spec.cornerShape(scale = 1.0f),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.BlurOn, contentDescription = null, tint = spec.accent, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (spec.isNothingGlass) "THEME & GLASS" else "Theme & Glass Controls",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp)
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ThemeEngineControlsBody(
                    customization = customization,
                    spec = spec,
                    onSelectPreset = onSelectPreset,
                    onSelectGradient = onSelectGradient,
                    onBlurChange = onBlurChange,
                    onOpacityChange = onOpacityChange,
                    onCornerRadiusChange = onCornerRadiusChange,
                    onGradientGlowToggle = onGradientGlowToggle,
                    onCustomAccentChange = onCustomAccentChange,
                    onResetDefaults = onResetDefaults
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = spec.accent, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeEngineControlsBody(
    customization: CustomizationState,
    spec: ThemeEngineSpec,
    onSelectPreset: (JarvisThemePreset) -> Unit,
    onSelectGradient: (OneUiGradientPreset) -> Unit,
    onBlurChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onCornerRadiusChange: (Float) -> Unit,
    onGradientGlowToggle: (Boolean) -> Unit,
    onCustomAccentChange: (Long?) -> Unit,
    onResetDefaults: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        JarvisThemePreset.entries.forEach { preset ->
            val selected = preset == customization.themePreset
            val previewBg = when (preset) {
                JarvisThemePreset.STARK_HUD -> Color(0xFF05080D)
                JarvisThemePreset.ONE_UI_VIBRANT -> Color(0xFF141C2F)
                JarvisThemePreset.NOTHING_FROSTED_GLASS -> Color(0xFF161618)
            }
            val previewBrush = when (preset) {
                JarvisThemePreset.STARK_HUD -> Brush.linearGradient(listOf(Color(0xFF00E5FF), Color(0xFF4FC3F7)))
                JarvisThemePreset.ONE_UI_VIBRANT -> Brush.linearGradient(
                    listOf(
                        Color(customization.gradientPreset.primaryArgb.toInt()),
                        Color(customization.gradientPreset.secondaryArgb.toInt())
                    )
                )
                JarvisThemePreset.NOTHING_FROSTED_GLASS -> Brush.linearGradient(listOf(NOTHING_SIGNATURE_RED, Color.White))
            }
            val tileBorder by animateColorAsState(
                targetValue = if (selected) spec.accent else spec.hairlineBorder,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "presetBorder"
            )
            val tileCorner = when (preset) {
                JarvisThemePreset.ONE_UI_VIBRANT -> 22.dp
                JarvisThemePreset.NOTHING_FROSTED_GLASS -> 18.dp
                JarvisThemePreset.STARK_HUD -> 12.dp
            }

            Surface(
                shape = RoundedCornerShape(tileCorner),
                color = if (selected) spec.accentMuted.copy(alpha = 0.72f) else spec.background.copy(alpha = 0.65f),
                border = BorderStroke(if (selected) 1.5.dp else 1.dp, tileBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectPreset(preset) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(if (preset == JarvisThemePreset.ONE_UI_VIBRANT) 14.dp else 10.dp))
                            .background(previewBg)
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(if (preset == JarvisThemePreset.ONE_UI_VIBRANT) 14.dp else 10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (preset == JarvisThemePreset.NOTHING_FROSTED_GLASS) 12.dp else 18.dp)
                                .clip(CircleShape)
                                .background(previewBrush)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = preset.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) spec.accent else spec.textPrimary
                        )
                        Text(
                            text = preset.subtitle,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = spec.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(spec.accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Active",
                                tint = spec.background,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }

        // One UI 9 Vibrant gradient palette chips (also usable anytime gradient glow is enabled).
        if (customization.themePreset == JarvisThemePreset.ONE_UI_VIBRANT || customization.vibrantGradientGlow) {
            Text(
                text = "Vibrant Gradient Accent",
                style = MaterialTheme.typography.labelSmall,
                color = spec.textSecondary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OneUiGradientPreset.entries.forEach { grad ->
                    val active = customization.gradientPreset == grad && customization.customAccentArgb == null
                    val brush = Brush.linearGradient(
                        listOf(Color(grad.primaryArgb.toInt()), Color(grad.secondaryArgb.toInt()))
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (active) spec.accentMuted else spec.background.copy(alpha = 0.7f),
                        border = BorderStroke(
                            if (active) 1.5.dp else 1.dp,
                            if (active) brush else Brush.linearGradient(listOf(spec.hairlineBorder, spec.hairlineBorder))
                        ),
                        modifier = Modifier.clickable { onSelectGradient(grad) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(brush)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = grad.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = spec.textPrimary
                            )
                        }
                    }
                }
            }
        }

        // Frosted Glass & Surface Controls
        Surface(
            shape = spec.cornerShape(scale = 0.75f),
            color = spec.background.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, spec.hairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (spec.isNothingGlass) "FROSTED GLASS & SURFACES" else "Frosted Glass & Surface Controls",
                    style = MaterialTheme.typography.labelSmall,
                    color = spec.accent,
                    fontWeight = FontWeight.SemiBold
                )

                val blurNote = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "RenderEffect" else "Frost fallback"
                SurfaceSliderRow(
                    label = "Glass Blur ($blurNote)",
                    valueText = "${customization.glassBlurIntensityDp.roundToInt()}dp",
                    value = customization.glassBlurIntensityDp,
                    range = 0f..28f,
                    accent = spec.accent,
                    onValueChange = onBlurChange
                )

                SurfaceSliderRow(
                    label = "Card Translucency / Opacity",
                    valueText = "${(customization.cardOpacity * 100).roundToInt()}%",
                    value = customization.cardOpacity,
                    range = 0.22f..1.0f,
                    accent = spec.accent,
                    onValueChange = onOpacityChange
                )

                val shapeLabel = when {
                    customization.cornerRadiusDp >= 26f -> "Squircle"
                    customization.cornerRadiusDp <= 8f -> "Sharp"
                    else -> "Rounded"
                }
                SurfaceSliderRow(
                    label = "Corner Roundness ($shapeLabel)",
                    valueText = "${customization.cornerRadiusDp.roundToInt()}dp",
                    value = customization.cornerRadiusDp,
                    range = 4f..36f,
                    accent = spec.accent,
                    onValueChange = onCornerRadiusChange
                )

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Vibrant Gradient Glow",
                        style = MaterialTheme.typography.labelMedium,
                        color = spec.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = customization.vibrantGradientGlow,
                        onCheckedChange = onGradientGlowToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = spec.background,
                            checkedTrackColor = spec.accent,
                            uncheckedThumbColor = spec.textSecondary,
                            uncheckedTrackColor = spec.background,
                            uncheckedBorderColor = spec.hairlineBorder
                        )
                    )
                }
            }
        }

        // Quick Accent Picker (complementing the full HSV Color Wheel in Customize Look).
        Text(
            text = "Accent Color",
            style = MaterialTheme.typography.labelSmall,
            color = spec.textSecondary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            THEME_QUICK_ACCENTS.forEach { (label, color) ->
                val argb = color.toArgb().toLong() and 0xFFFFFFFFL
                val selected = customization.customAccentArgb == argb
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) spec.accentMuted else spec.background.copy(alpha = 0.65f),
                    border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) color else spec.hairlineBorder),
                    modifier = Modifier.clickable { onCustomAccentChange(argb) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(0.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = spec.textPrimary
                        )
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onResetDefaults,
            border = BorderStroke(1.dp, spec.hairlineBorder),
            shape = spec.pillShape(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Rounded.RestartAlt,
                contentDescription = null,
                tint = spec.textSecondary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Reset Theme Surface Defaults",
                style = MaterialTheme.typography.labelSmall,
                color = spec.textPrimary
            )
        }
    }
}

@Composable
private fun SurfaceSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    onValueChange: (Float) -> Unit
) {
    val spec = LocalJarvisThemeSpec.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = spec.textSecondary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = valueText,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = accent
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = spec.surfaceElevated
            ),
            modifier = Modifier.height(28.dp)
        )
    }
}
