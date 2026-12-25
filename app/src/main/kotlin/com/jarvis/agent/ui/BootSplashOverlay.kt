package com.jarvis.agent.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.ai.AiMatrix
import com.jarvis.agent.ui.theme.JarvisColors
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class BootDiagnosticItem(
    val subsystem: String,
    val status: String,
    val ok: Boolean = true
)

/**
 * Skippable ~1.5-second Stark holographic boot-up sequence on cold launch.
 * Spins the dotted Arc Reactor from 0% -> 100% power and reveals live subsystem ticks
 * sequentially before smoothly fading straight into the main Chat HUD.
 */
@Composable
fun BootSplashOverlay(
    matrix: AiMatrix,
    diagnostics: List<BootDiagnosticItem>,
    onTriggerGlyphSweep: () -> Unit,
    onBootComplete: () -> Unit
) {
    var progress by remember { mutableFloatStateOf(0f) }
    var visibleCount by remember { mutableIntStateOf(0) }
    var spin by remember { mutableFloatStateOf(0f) }

    val smoothProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "boot-progress"
    )

    LaunchedEffect(Unit) {
        onTriggerGlyphSweep()
        val totalDurationMs = 1480L
        val tickIntervalMs = 33L
        val totalSteps = (totalDurationMs / tickIntervalMs).toInt()
        for (i in 1..totalSteps) {
            val fraction = i.toFloat() / totalSteps.toFloat()
            progress = fraction
            spin += 0.14f + fraction * 0.24f
            visibleCount = ((fraction * (diagnostics.size + 0.6f)).toInt()).coerceIn(0, diagnostics.size)
            delay(tickIntervalMs)
        }
        visibleCount = diagnostics.size
        progress = 1f
        delay(120L)
        onBootComplete()
    }

    val interactionSource = remember { MutableInteractionSource() }
    val primary = matrix.primaryColor
    val secondary = matrix.secondaryColor

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(matrix.backgroundColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onBootComplete
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.size(210.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val baseR = min(size.width, size.height) * 0.44f
                    if (baseR <= 0f) return@Canvas
                    val p = smoothProgress.coerceIn(0.05f, 1f)

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                primary.copy(alpha = 0.36f * p),
                                secondary.copy(alpha = 0.12f * p),
                                Color.Transparent
                            ),
                            center = Offset(cx, cy),
                            radius = baseR * 1.1f
                        ),
                        radius = baseR * 1.1f,
                        center = Offset(cx, cy)
                    )

                    val outerCount = 48
                    val activeOuter = (outerCount * p).toInt()
                    for (i in 0 until outerCount) {
                        val rad = Math.toRadians((spin * 18f + i * (360f / outerCount)).toDouble())
                        val lit = i <= activeOuter
                        drawCircle(
                            color = (if (lit) primary else primary.copy(alpha = 0.12f))
                                .copy(alpha = if (lit) 0.85f else 0.12f),
                            radius = (if (i % 6 == 0) 2.5f else 1.4f).dp.toPx(),
                            center = Offset(
                                cx + cos(rad).toFloat() * baseR,
                                cy + sin(rad).toFloat() * baseR
                            )
                        )
                    }

                    val innerCount = 24
                    for (i in 0 until innerCount) {
                        val rad = Math.toRadians((-spin * 28f + i * (360f / innerCount)).toDouble())
                        drawCircle(
                            color = secondary.copy(alpha = 0.25f + 0.65f * p),
                            radius = 1.9.dp.toPx(),
                            center = Offset(
                                cx + cos(rad).toFloat() * baseR * 0.62f,
                                cy + sin(rad).toFloat() * baseR * 0.62f
                            )
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${(smoothProgress * 100f).roundToInt()}%",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = matrix.displayName,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        letterSpacing = 2.sp,
                        color = primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            LinearProgressIndicator(
                progress = { smoothProgress },
                color = primary,
                trackColor = matrix.borderColor,
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(3.dp)
            )

            Spacer(modifier = Modifier.height(20.dp))

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = matrix.surfaceColor.copy(alpha = 0.88f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    diagnostics.forEachIndexed { idx, item ->
                        val shown = idx < visibleCount
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (shown) 1f else 0.16f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "[${if (shown) "OK" else ".."}]",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = when {
                                    !shown -> JarvisColors.TextSecondary
                                    item.ok -> JarvisColors.ActiveGreen
                                    else -> JarvisColors.WarningAmber
                                },
                                modifier = Modifier.width(38.dp)
                            )
                            Text(
                                text = item.subsystem,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = JarvisColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = item.status,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                color = primary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "TAP ANYWHERE TO SKIP",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.TextSecondary.copy(alpha = 0.68f),
                letterSpacing = 1.6.sp
            )
        }
    }
}
