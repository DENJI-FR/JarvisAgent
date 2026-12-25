package com.jarvis.agent.ui

import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.data.AppFontFamily
import com.jarvis.agent.data.CustomizationState
import com.jarvis.agent.ui.theme.JarvisColors
import com.jarvis.agent.ui.theme.resolveComposeFontFamily
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

private val PRESET_SWATCHES = listOf(
    "Cyan" to Color(0xFF00E5FF),
    "Crimson" to Color(0xFFFF1744),
    "Gold" to Color(0xFFFFD54F),
    "Neon Green" to Color(0xFF00E676),
    "Electric Violet" to Color(0xFFB388FF),
    "Crisp White" to Color(0xFFFFFFFF)
)

/**
 * Material 3 "Customize Look" card featuring an interactive HSV Color Wheel + lightness slider,
 * quick preset swatches, Material You dynamic color toggle, Matrix Default reset button,
 * and live Font Family selector.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomizeLookCard(
    customization: CustomizationState,
    onCustomAccentChange: (Long?) -> Unit,
    onDynamicColorToggle: (Boolean) -> Unit,
    onFontSelected: (AppFontFamily) -> Unit,
    onResetToMatrixDefault: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    val initialHsv = remember(customization.customAccentArgb) {
        val colorInt = customization.customAccentArgb?.toInt() ?: JarvisColors.Accent.toArgb()
        FloatArray(3).also { AndroidColor.colorToHSV(colorInt, it) }
    }
    var hue by remember(customization.customAccentArgb) { mutableFloatStateOf(initialHsv[0]) }
    var sat by remember(customization.customAccentArgb) { mutableFloatStateOf(initialHsv[1]) }
    var value by remember(customization.customAccentArgb) { mutableFloatStateOf(initialHsv[2].coerceAtLeast(0.35f)) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Palette,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Customize Look",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = "${customization.fontFamily.label} · ${if (customization.customAccentArgb != null) "Custom Accent" else if (customization.useDynamicColor) "Material You" else "Matrix Default"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(JarvisColors.Accent)
                        .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = JarvisColors.TextSecondary
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Material You dynamic color",
                                style = MaterialTheme.typography.labelMedium,
                                color = JarvisColors.TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = customization.useDynamicColor,
                                onCheckedChange = onDynamicColorToggle,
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

                    // Interactive HSV Color Wheel
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        HsvColorWheel(
                            hue = hue,
                            saturation = sat,
                            value = value,
                            onPick = { newH, newS ->
                                hue = newH
                                sat = newS
                                val argb = AndroidColor.HSVToColor(floatArrayOf(newH, newS, value))
                                onCustomAccentChange(argb.toLong() and 0xFFFFFFFFL)
                            },
                            modifier = Modifier.size(188.dp)
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Brightness / Lightness",
                            style = MaterialTheme.typography.labelMedium,
                            color = JarvisColors.TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = String.format("#%06X", JarvisColors.Accent.toArgb() and 0xFFFFFF),
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.Accent
                        )
                    }
                    Slider(
                        value = value,
                        onValueChange = { newV ->
                            value = newV
                            val argb = AndroidColor.HSVToColor(floatArrayOf(hue, sat, newV))
                            onCustomAccentChange(argb.toLong() and 0xFFFFFFFFL)
                        },
                        valueRange = 0.35f..1.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = JarvisColors.Accent,
                            activeTrackColor = JarvisColors.Accent,
                            inactiveTrackColor = JarvisColors.SurfaceElevated
                        )
                    )

                    // Quick Preset Swatches
                    Text(
                        text = "Quick Swatches",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PRESET_SWATCHES.forEach { (label, color) ->
                            val swatchArgb = color.toArgb().toLong() and 0xFFFFFFFFL
                            val isSelected = customization.customAccentArgb == swatchArgb
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = JarvisColors.Background,
                                border = BorderStroke(
                                    if (isSelected) 1.5.dp else 1.dp,
                                    if (isSelected) color else JarvisColors.Border
                                ),
                                modifier = Modifier.clickable { onCustomAccentChange(swatchArgb) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(color)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JarvisColors.TextPrimary
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onResetToMatrixDefault,
                        border = BorderStroke(1.dp, JarvisColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            tint = JarvisColors.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Use Matrix Default",
                            style = MaterialTheme.typography.labelMedium,
                            color = JarvisColors.TextPrimary
                        )
                    }

                    // Font Family Selector
                    Text(
                        text = "Font Style",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppFontFamily.entries.forEach { font ->
                            val selected = font == customization.fontFamily
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) JarvisColors.AccentMuted else JarvisColors.Background,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) JarvisColors.Accent else JarvisColors.Border
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onFontSelected(font) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = font.label,
                                            fontFamily = resolveComposeFontFamily(font),
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            color = if (selected) JarvisColors.Accent else JarvisColors.TextPrimary
                                        )
                                        Text(
                                            text = font.sample,
                                            fontFamily = resolveComposeFontFamily(font),
                                            fontSize = 11.sp,
                                            color = JarvisColors.TextSecondary
                                        )
                                    }
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Selected",
                                            tint = JarvisColors.Accent,
                                            modifier = Modifier.size(16.dp)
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
private fun HsvColorWheel(
    hue: Float,
    saturation: Float,
    value: Float,
    onPick: (hue: Float, saturation: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    fun pickAt(pos: Offset, width: Float, height: Float) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy)
        val dx = pos.x - cx
        val dy = pos.y - cy
        val dist = hypot(dx, dy)
        val angleDeg = ((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI) + 360.0) % 360.0
        val newSat = (dist / r).coerceIn(0f, 1f)
        onPick(angleDeg.toFloat(), newSat)
    }

    val hueSweep = remember {
        listOf(
            Color(0xFFFF0000),
            Color(0xFFFFFF00),
            Color(0xFF00FF00),
            Color(0xFF00FFFF),
            Color(0xFF0000FF),
            Color(0xFFFF00FF),
            Color(0xFFFF0000)
        )
    }

    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        pickAt(offset, size.width.toFloat(), size.height.toFloat())
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        pickAt(change.position, size.width.toFloat(), size.height.toFloat())
                    }
                }
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = min(cx, cy)
            if (radius <= 0f) return@Canvas

            drawCircle(
                brush = Brush.sweepGradient(hueSweep, center = Offset(cx, cy)),
                radius = radius,
                center = Offset(cx, cy)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, Color.Transparent),
                    center = Offset(cx, cy),
                    radius = radius
                ),
                radius = radius,
                center = Offset(cx, cy)
            )
            if (value < 0.99f) {
                drawCircle(
                    color = Color.Black.copy(alpha = (1f - value).coerceIn(0f, 0.72f)),
                    radius = radius,
                    center = Offset(cx, cy)
                )
            }

            // Selection indicator ring
            val selRad = Math.toRadians(hue.toDouble())
            val selR = radius * saturation.coerceIn(0f, 1f)
            val selCenter = Offset(
                cx + cos(selRad).toFloat() * selR,
                cy + sin(selRad).toFloat() * selR
            )
            drawCircle(
                color = Color.White,
                radius = 9.dp.toPx(),
                center = selCenter,
                style = Stroke(width = 2.5.dp.toPx())
            )
            drawCircle(
                color = Color.Black.copy(alpha = 0.5f),
                radius = 10.5.dp.toPx(),
                center = selCenter,
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }
}
