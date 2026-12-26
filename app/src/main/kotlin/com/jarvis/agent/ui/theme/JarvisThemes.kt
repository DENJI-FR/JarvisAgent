package com.jarvis.agent.ui.theme

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jarvis.agent.ai.AiMatrix
import com.jarvis.agent.data.CustomizationState
import com.jarvis.agent.data.JarvisThemePreset
import com.jarvis.agent.data.OneUiGradientPreset

val NOTHING_SIGNATURE_RED = Color(0xFFD71921)

/**
 * Resolved visual design tokens produced by the v3.00 Multi-Theme Engine.
 * Supports Default Stark HUD, One UI 9 Vibrant, and Nothing OS 5.0 Frosted Glass
 * with live per-user glass blur, translucency, corner roundness, accent color,
 * and optional vibrant gradient glow controls.
 */
@Immutable
data class ThemeEngineSpec(
    val preset: JarvisThemePreset = JarvisThemePreset.STARK_HUD,
    val gradientPreset: OneUiGradientPreset = OneUiGradientPreset.ELECTRIC_BLUE,
    val background: Color = AiMatrix.JARVIS.backgroundColor,
    val surface: Color = AiMatrix.JARVIS.surfaceColor,
    val surfaceElevated: Color = AiMatrix.JARVIS.surfaceElevatedColor,
    val border: Color = AiMatrix.JARVIS.borderColor,
    val hairlineBorder: Color = AiMatrix.JARVIS.borderColor,
    val accent: Color = AiMatrix.JARVIS.primaryColor,
    val accentSecondary: Color = AiMatrix.JARVIS.secondaryColor,
    val accentMuted: Color = AiMatrix.JARVIS.mutedColor,
    val textPrimary: Color = Color(0xFFEAF6FF),
    val textSecondary: Color = Color(0xFF8FA6BC),
    val cardOpacity: Float = 0.84f,
    val glassBlurIntensityDp: Float = 6f,
    val cornerRadiusDp: Float = 16f,
    val vibrantGradientGlow: Boolean = false,
    val useDotMatrixTypography: Boolean = false,
    val useCapsulePills: Boolean = false,
    val oneHandBottomWeighted: Boolean = false,
    val elevationDp: Float = 0f
) {
    val isNothingGlass: Boolean get() = preset == JarvisThemePreset.NOTHING_FROSTED_GLASS
    val isOneUiVibrant: Boolean get() = preset == JarvisThemePreset.ONE_UI_VIBRANT

    val supportsHardwareBlur: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun cornerShape(scale: Float = 1f, minDp: Float = 4f, maxDp: Float = 36f): RoundedCornerShape {
        val r = (cornerRadiusDp * scale).coerceIn(minDp, maxDp)
        return RoundedCornerShape(r.dp)
    }

    fun pillShape(): RoundedCornerShape =
        if (useCapsulePills || isOneUiVibrant) RoundedCornerShape(999.dp)
        else cornerShape(scale = 0.85f)

    fun accentGradientBrush(alpha: Float = 1f): Brush = Brush.linearGradient(
        colors = listOf(
            accent.copy(alpha = alpha),
            accentSecondary.copy(alpha = alpha)
        )
    )
}

val LocalJarvisThemeSpec = staticCompositionLocalOf { ThemeEngineSpec() }

fun resolveThemeEngineSpec(
    matrix: AiMatrix,
    customization: CustomizationState,
    dynamicPrimary: Color? = null
): ThemeEngineSpec {
    val preset = customization.themePreset
    val gradient = customization.gradientPreset
    val userOverride = customization.customAccentArgb?.let {
        runCatching { Color(it.toInt()) }.getOrNull()
    } ?: dynamicPrimary

    val cardOpacity = customization.cardOpacity.coerceIn(0.22f, 1.0f)
    val blurDp = customization.glassBlurIntensityDp.coerceIn(0f, 28f)
    val cornerDp = customization.cornerRadiusDp.coerceIn(4f, 36f)
    val glowEnabled = customization.vibrantGradientGlow

    return when (preset) {
        JarvisThemePreset.STARK_HUD -> {
            val accent = userOverride ?: matrix.primaryColor
            val secondary = userOverride?.let { lerp(it, Color.White, 0.32f) } ?: matrix.secondaryColor
            val muted = userOverride?.let { lerp(matrix.backgroundColor, it, 0.20f) } ?: matrix.mutedColor
            val border = accent.copy(alpha = 0.28f)
            ThemeEngineSpec(
                preset = preset,
                gradientPreset = gradient,
                background = matrix.backgroundColor,
                surface = matrix.surfaceColor,
                surfaceElevated = matrix.surfaceElevatedColor,
                border = border,
                hairlineBorder = border,
                accent = accent,
                accentSecondary = secondary,
                accentMuted = muted,
                textPrimary = Color(0xFFEAF6FF),
                textSecondary = Color(0xFF8FA6BC),
                cardOpacity = cardOpacity,
                glassBlurIntensityDp = blurDp,
                cornerRadiusDp = cornerDp,
                vibrantGradientGlow = glowEnabled,
                useDotMatrixTypography = false,
                useCapsulePills = false,
                oneHandBottomWeighted = false,
                elevationDp = 0f
            )
        }

        JarvisThemePreset.ONE_UI_VIBRANT -> {
            val bg = Color(0xFF0A0F1C)
            val surface = Color(0xFF141C2F)
            val surfaceElev = Color(0xFF1D2740)
            val gradPrimary = Color(gradient.primaryArgb.toInt())
            val gradSecondary = Color(gradient.secondaryArgb.toInt())
            val accent = userOverride ?: gradPrimary
            val secondary = userOverride?.let { lerp(it, gradSecondary, 0.45f) } ?: gradSecondary
            val muted = lerp(bg, accent, 0.24f)
            ThemeEngineSpec(
                preset = preset,
                gradientPreset = gradient,
                background = bg,
                surface = surface,
                surfaceElevated = surfaceElev,
                border = if (glowEnabled) accent.copy(alpha = 0.36f) else Color(0xFF2B3857),
                hairlineBorder = Color.White.copy(alpha = 0.12f),
                accent = accent,
                accentSecondary = secondary,
                accentMuted = muted,
                textPrimary = Color(0xFFF3F7FF),
                textSecondary = Color(0xFF9EB0CC),
                cardOpacity = cardOpacity,
                glassBlurIntensityDp = blurDp,
                cornerRadiusDp = cornerDp,
                vibrantGradientGlow = glowEnabled,
                useDotMatrixTypography = false,
                useCapsulePills = true,
                oneHandBottomWeighted = true,
                elevationDp = 8f
            )
        }

        JarvisThemePreset.NOTHING_FROSTED_GLASS -> {
            val bg = Color(0xFF070708)
            val surface = Color(0xFF141416)
            val surfaceElev = Color(0xFF1E1E22)
            val accent = userOverride ?: NOTHING_SIGNATURE_RED
            val secondary = Color(0xFFEAEAEF)
            val muted = lerp(bg, accent, 0.22f)
            val hairline = Color.White.copy(alpha = 0.20f)
            ThemeEngineSpec(
                preset = preset,
                gradientPreset = gradient,
                background = bg,
                surface = surface,
                surfaceElevated = surfaceElev,
                border = hairline,
                hairlineBorder = hairline,
                accent = accent,
                accentSecondary = secondary,
                accentMuted = muted,
                textPrimary = Color(0xFFF6F6F7),
                textSecondary = Color(0xFFA0A0A8),
                cardOpacity = cardOpacity,
                glassBlurIntensityDp = blurDp,
                cornerRadiusDp = cornerDp,
                vibrantGradientGlow = glowEnabled,
                useDotMatrixTypography = true,
                useCapsulePills = true,
                oneHandBottomWeighted = false,
                elevationDp = 2f
            )
        }
    }
}

/**
 * Applies hardware RenderEffect blur on Android 12+ (API 31+) ONLY to background/ambient
 * layers behind frosted glass surfaces so foreground text remains razor sharp.
 * Safely falls back to a clean unblurred layer on API 26–30.
 */
fun Modifier.jarvisGlassBackdropBlur(blurDp: Float): Modifier {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurDp > 0.5f) {
        this.blur(blurDp.dp)
    } else {
        this
    }
}

/**
 * Builds a theme-aware BorderStroke supporting crisp 1dp Nothing OS 5.0 hairlines,
 * vibrant gradient glow accents for One UI 9, and standard Stark HUD borders.
 */
fun resolveSurfaceBorder(
    spec: ThemeEngineSpec,
    tint: Color = spec.accent,
    highlighted: Boolean = false,
    widthDp: Dp? = null
): BorderStroke {
    val strokeWidth = widthDp ?: when {
        highlighted -> 1.5.dp
        spec.isNothingGlass -> 1.dp
        else -> 1.dp
    }
    return when {
        highlighted && spec.vibrantGradientGlow -> BorderStroke(
            strokeWidth,
            Brush.linearGradient(listOf(tint, spec.accentSecondary))
        )
        highlighted -> BorderStroke(strokeWidth, tint.copy(alpha = 0.85f))
        spec.isNothingGlass -> BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
        spec.vibrantGradientGlow -> BorderStroke(
            strokeWidth,
            Brush.linearGradient(listOf(tint.copy(alpha = 0.42f), spec.accentSecondary.copy(alpha = 0.28f)))
        )
        else -> BorderStroke(strokeWidth, tint.copy(alpha = 0.30f))
    }
}

/**
 * Multi-layer frosted glass / elevated squircle / Stark HUD card container.
 * Uses specular frost gradients for Nothing OS 5.0, soft shadows + gradient glow for One UI 9,
 * and translucent obsidian framing for Stark HUD.
 */
@Composable
fun JarvisThemedCardBox(
    modifier: Modifier = Modifier,
    spec: ThemeEngineSpec = LocalJarvisThemeSpec.current,
    cornerRadiusDp: Dp = spec.cornerRadiusDp.dp,
    opacityOverride: Float? = null,
    tintColor: Color = spec.accent,
    highlighted: Boolean = false,
    glowEnabled: Boolean = spec.vibrantGradientGlow,
    fillOverride: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadiusDp)
    val effectiveAlpha = (opacityOverride ?: spec.cardOpacity).coerceIn(0.18f, 1.0f)
    val baseFill = fillOverride ?: spec.surface.copy(alpha = effectiveAlpha)

    val elevatedMod = if (spec.isOneUiVibrant && spec.elevationDp > 0f) {
        modifier.shadow(
            elevation = spec.elevationDp.dp,
            shape = shape,
            ambientColor = tintColor.copy(alpha = 0.22f),
            spotColor = if (glowEnabled) spec.accentSecondary.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.35f)
        )
    } else {
        modifier
    }

    val borderStroke = resolveSurfaceBorder(
        spec = spec.copy(vibrantGradientGlow = glowEnabled),
        tint = tintColor,
        highlighted = highlighted
    )

    val overlayBrush = when {
        spec.isNothingGlass -> Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.12f * (1.25f - effectiveAlpha * 0.55f)).coerceIn(0.05f, 0.16f)),
                Color.White.copy(alpha = 0.02f),
                Color.White.copy(alpha = 0.05f)
            )
        )
        glowEnabled -> Brush.linearGradient(
            colors = listOf(
                tintColor.copy(alpha = 0.11f),
                Color.Transparent,
                spec.accentSecondary.copy(alpha = 0.08f)
            )
        )
        else -> null
    }

    Box(
        modifier = elevatedMod
            .clip(shape)
            .background(baseFill, shape)
            .then(
                if (overlayBrush != null) Modifier.background(overlayBrush, shape)
                else Modifier
            )
            .border(borderStroke, shape),
        content = content
    )
}
