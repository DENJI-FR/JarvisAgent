package com.jarvis.agent.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.jarvis.agent.service.ReactorMode
import com.jarvis.agent.service.ReactorTheme
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Animated dotted Arc Reactor rendered directly behind the in-app Chat message list.
 * Caps updates at ~30 fps and reacts to LISTENING, PROCESSING, and SPEAKING states
 * with faster counter-rotation and brighter core pulses.
 */
@Composable
fun ArcReactorChatBackground(
    theme: ReactorTheme,
    mode: ReactorMode,
    opacity: Float,
    modifier: Modifier = Modifier
) {
    var tick by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(mode) {
        val step = when (mode) {
            ReactorMode.IDLE -> 0.028f
            ReactorMode.LISTENING -> 0.072f
            ReactorMode.PROCESSING -> 0.115f
            ReactorMode.SPEAKING -> 0.092f
        }
        while (true) {
            tick += step
            delay(33L) // ~30 fps cap
        }
    }

    val safeOpacity = opacity.coerceIn(0.15f, 1.0f)
    val modeBoost = when (mode) {
        ReactorMode.IDLE -> 1.0f
        ReactorMode.LISTENING -> 1.25f
        ReactorMode.PROCESSING -> 1.38f
        ReactorMode.SPEAKING -> 1.30f
    }

    val dotColor = if (theme == ReactorTheme.CYAN) Color(0xFF00E5FF) else Color(0xFFEAF6FF)
    val coreColor = if (theme == ReactorTheme.CYAN) Color(0xFFAEFAFF) else Color.White

    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height * 0.45f
        val baseR = min(size.width, size.height) * 0.40f
        val breath = 0.5f + 0.5f * sin((tick * 1.45f).toDouble()).toFloat()

        // Subtle ambient radial core glow
        val glowAlpha = ((0.20f + breath * 0.10f) * safeOpacity * modeBoost).coerceIn(0f, 0.72f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    coreColor.copy(alpha = glowAlpha),
                    dotColor.copy(alpha = glowAlpha * 0.42f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = baseR * 1.08f
            ),
            radius = baseR * 1.08f,
            center = Offset(cx, cy)
        )

        // Outer reference tick ring (slow clockwise)
        val outerRot = tick * 10f
        val outerCount = 60
        for (i in 0 until outerCount) {
            val rad = Math.toRadians((outerRot + i * (360f / outerCount)).toDouble())
            val isMajor = i % 5 == 0
            val a = ((if (isMajor) 0.62f else 0.24f) * safeOpacity * modeBoost).coerceIn(0f, 1f)
            drawCircle(
                color = dotColor.copy(alpha = a),
                radius = (if (isMajor) 2.2f else 1.25f).dp.toPx(),
                center = Offset(
                    cx + cos(rad).toFloat() * baseR,
                    cy + sin(rad).toFloat() * baseR
                )
            )
        }

        // 10-segment dot-matrix coil ring (counter-clockwise)
        val coilRot = -tick * 18f
        for (seg in 0 until 10) {
            val baseAngle = coilRot + seg * 36f
            for (row in 0 until 3) {
                val r = baseR * (0.68f + row * 0.09f)
                val rowAlpha = ((0.36f + row * 0.13f + breath * 0.08f) * safeOpacity * modeBoost)
                    .coerceIn(0f, 1f)
                for (col in -1..1) {
                    val rad = Math.toRadians((baseAngle + col * 3.6f).toDouble())
                    drawCircle(
                        color = dotColor.copy(alpha = rowAlpha),
                        radius = (1.65f + row * 0.2f).dp.toPx(),
                        center = Offset(
                            cx + cos(rad).toFloat() * r,
                            cy + sin(rad).toFloat() * r
                        )
                    )
                }
            }
        }

        // Inner high-energy dotted ring (clockwise, faster)
        val innerRot = tick * 28f
        val innerCount = 24
        for (i in 0 until innerCount) {
            val rad = Math.toRadians((innerRot + i * (360f / innerCount)).toDouble())
            val a = ((0.52f + breath * 0.22f) * safeOpacity * modeBoost).coerceIn(0f, 1f)
            drawCircle(
                color = coreColor.copy(alpha = a),
                radius = 1.85.dp.toPx(),
                center = Offset(
                    cx + cos(rad).toFloat() * baseR * 0.44f,
                    cy + sin(rad).toFloat() * baseR * 0.44f
                )
            )
        }

        // Hexagonal core ring + bright center dot
        val coreDotAlpha = ((0.65f + breath * 0.25f) * safeOpacity * modeBoost).coerceIn(0f, 1f)
        for (i in 0 until 6) {
            val rad = Math.toRadians(i * 60.0 + tick * 16.0)
            drawCircle(
                color = coreColor.copy(alpha = coreDotAlpha * 0.85f),
                radius = 2.0.dp.toPx(),
                center = Offset(
                    cx + cos(rad).toFloat() * baseR * 0.17f,
                    cy + sin(rad).toFloat() * baseR * 0.17f
                )
            )
        }
        drawCircle(
            color = coreColor.copy(alpha = coreDotAlpha),
            radius = (3.4f + breath * 1.1f).dp.toPx(),
            center = Offset(cx, cy)
        )
    }
}
