package com.jarvis.agent.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import com.jarvis.agent.ai.AiMatrix
import com.jarvis.agent.data.AppFontFamily

/**
 * Dynamic Stark-HUD palette combining the active AI Matrix (J.A.R.V.I.S. / F.R.I.D.A.Y. /
 * E.D.I.T.H. / U.L.T.R.O.N.) with optional user accent override (Color Wheel) or Material You
 * dynamic color (Android 12+).
 */
object JarvisColors {
    var activeMatrix by mutableStateOf(AiMatrix.JARVIS)
        internal set

    var overrideAccent by mutableStateOf<Color?>(null)
        internal set

    val Background: Color get() = activeMatrix.backgroundColor
    val Surface: Color get() = activeMatrix.surfaceColor
    val SurfaceElevated: Color get() = activeMatrix.surfaceElevatedColor
    val Border: Color get() = overrideAccent?.copy(alpha = 0.28f) ?: activeMatrix.borderColor
    val Accent: Color get() = overrideAccent ?: activeMatrix.primaryColor
    val AccentSoft: Color
        get() = overrideAccent?.let { lerp(it, Color.White, 0.35f) } ?: activeMatrix.secondaryColor
    val AccentMuted: Color
        get() = overrideAccent?.let { lerp(activeMatrix.backgroundColor, it, 0.20f) } ?: activeMatrix.mutedColor

    val ActiveGreen = Color(0xFF2EE6A6)
    val ActiveGreenBg = Color(0xFF07231C)
    val WarningAmber = Color(0xFFF59E0B)
    val WarningAmberBg = Color(0xFF2B1F0B)
    val ErrorRed = Color(0xFFFF6B6B)
    val ErrorRedBg = Color(0xFF2A1215)
    val TextPrimary = Color(0xFFEAF6FF)
    val TextSecondary = Color(0xFF8FA6BC)
}

@Composable
fun JarvisTheme(
    matrix: AiMatrix = JarvisColors.activeMatrix,
    customAccentArgb: Long? = null,
    useDynamicColor: Boolean = false,
    fontFamily: AppFontFamily = AppFontFamily.MODERN_SANS,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val dynamicScheme = if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { dynamicDarkColorScheme(context) }.getOrNull()
    } else null

    val effectiveOverride = runCatching {
        when {
            customAccentArgb != null -> Color(customAccentArgb.toInt())
            dynamicScheme != null -> dynamicScheme.primary
            else -> null
        }
    }.getOrNull()

    JarvisColors.activeMatrix = matrix
    JarvisColors.overrideAccent = effectiveOverride

    val primary = effectiveOverride ?: matrix.primaryColor
    val secondary = effectiveOverride?.let { lerp(it, Color.White, 0.32f) } ?: matrix.secondaryColor
    val container = effectiveOverride?.let { lerp(matrix.backgroundColor, it, 0.20f) } ?: matrix.mutedColor

    val colorScheme = (dynamicScheme ?: darkColorScheme()).copy(
        primary = primary,
        onPrimary = matrix.backgroundColor,
        primaryContainer = container,
        onPrimaryContainer = JarvisColors.TextPrimary,
        secondary = secondary,
        onSecondary = matrix.backgroundColor,
        background = matrix.backgroundColor,
        onBackground = JarvisColors.TextPrimary,
        surface = matrix.surfaceColor,
        onSurface = JarvisColors.TextPrimary,
        surfaceVariant = matrix.surfaceElevatedColor,
        onSurfaceVariant = JarvisColors.TextSecondary,
        outline = JarvisColors.Border,
        error = JarvisColors.ErrorRed,
        onError = matrix.backgroundColor
    )

    val safeTypography = runCatching { buildJarvisTypography(fontFamily) }
        .getOrElse { buildJarvisTypography(AppFontFamily.MODERN_SANS) }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = safeTypography,
        content = content
    )
}
