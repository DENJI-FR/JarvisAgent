package com.jarvis.agent.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.jarvis.agent.ai.AiMatrix
import com.jarvis.agent.data.AppFontFamily
import com.jarvis.agent.data.CustomizationState
import com.jarvis.agent.data.JarvisThemePreset

/**
 * Dynamic multi-theme palette combining the active Theme Engine preset
 * (Stark HUD / One UI 9 Vibrant / Nothing OS 5.0 Frosted Glass), active AI Matrix
 * (J.A.R.V.I.S. / F.R.I.D.A.Y. / E.D.I.T.H. / U.L.T.R.O.N.), optional user accent override,
 * and Material You dynamic color (Android 12+).
 */
object JarvisColors {
    var activeMatrix by mutableStateOf(AiMatrix.JARVIS)
        internal set

    var overrideAccent by mutableStateOf<Color?>(null)
        internal set

    var activeSpec by mutableStateOf(ThemeEngineSpec())
        internal set

    val Background: Color get() = activeSpec.background
    val Surface: Color get() = activeSpec.surface
    val SurfaceElevated: Color get() = activeSpec.surfaceElevated
    val Border: Color get() = activeSpec.border
    val Accent: Color get() = activeSpec.accent
    val AccentSoft: Color get() = activeSpec.accentSecondary
    val AccentMuted: Color get() = activeSpec.accentMuted

    val ActiveGreen = Color(0xFF2EE6A6)
    val ActiveGreenBg = Color(0xFF07231C)
    val WarningAmber = Color(0xFFF59E0B)
    val WarningAmberBg = Color(0xFF2B1F0B)
    val ErrorRed = Color(0xFFFF6B6B)
    val ErrorRedBg = Color(0xFF2A1215)
    val TextPrimary: Color get() = activeSpec.textPrimary
    val TextSecondary: Color get() = activeSpec.textSecondary
}

@Composable
fun JarvisTheme(
    matrix: AiMatrix = JarvisColors.activeMatrix,
    customization: CustomizationState = CustomizationState(),
    customAccentArgb: Long? = customization.customAccentArgb,
    useDynamicColor: Boolean = customization.useDynamicColor,
    fontFamily: AppFontFamily = customization.fontFamily,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val dynamicScheme = if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { dynamicDarkColorScheme(context) }.getOrNull()
    } else null

    val effectiveCustomization = customization.copy(
        customAccentArgb = customAccentArgb,
        useDynamicColor = useDynamicColor,
        fontFamily = fontFamily
    )

    val spec = runCatching {
        resolveThemeEngineSpec(
            matrix = matrix,
            customization = effectiveCustomization,
            dynamicPrimary = dynamicScheme?.primary
        )
    }.getOrElse { ThemeEngineSpec() }

    JarvisColors.activeMatrix = matrix
    JarvisColors.overrideAccent = when {
        customAccentArgb != null -> runCatching { Color(customAccentArgb.toInt()) }.getOrNull()
        dynamicScheme != null -> dynamicScheme.primary
        else -> null
    }
    JarvisColors.activeSpec = spec

    val colorScheme = (dynamicScheme ?: darkColorScheme()).copy(
        primary = spec.accent,
        onPrimary = spec.background,
        primaryContainer = spec.accentMuted,
        onPrimaryContainer = spec.textPrimary,
        secondary = spec.accentSecondary,
        onSecondary = spec.background,
        background = spec.background,
        onBackground = spec.textPrimary,
        surface = spec.surface,
        onSurface = spec.textPrimary,
        surfaceVariant = spec.surfaceElevated,
        onSurfaceVariant = spec.textSecondary,
        outline = spec.border,
        error = JarvisColors.ErrorRed,
        onError = spec.background
    )

    val safeTypography = runCatching { buildJarvisTypography(fontFamily, spec.preset) }
        .getOrElse { buildJarvisTypography(AppFontFamily.MODERN_SANS, JarvisThemePreset.STARK_HUD) }

    CompositionLocalProvider(LocalJarvisThemeSpec provides spec) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = safeTypography,
            content = content
        )
    }
}
