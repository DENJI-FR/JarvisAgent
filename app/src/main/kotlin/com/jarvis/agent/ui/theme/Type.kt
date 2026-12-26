package com.jarvis.agent.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.jarvis.agent.data.AppFontFamily
import com.jarvis.agent.data.JarvisThemePreset

/**
 * Resolves a live Material 3 Typography scale for the user's selected font family
 * and active theme preset (Stark HUD / One UI 9 Vibrant / Nothing OS 5.0 Frosted Glass).
 */
fun resolveComposeFontFamily(choice: AppFontFamily): FontFamily = when (choice) {
    AppFontFamily.DOT_MATRIX -> FontFamily.Monospace
    AppFontFamily.MODERN_SANS -> FontFamily.SansSerif
    AppFontFamily.SHARP_CONDENSED -> FontFamily.SansSerif
    AppFontFamily.CLASSIC_MONO -> FontFamily.Monospace
    AppFontFamily.ROUNDED_FRIENDLY -> FontFamily.SansSerif
}

fun buildJarvisTypography(
    choice: AppFontFamily,
    themePreset: JarvisThemePreset = JarvisThemePreset.STARK_HUD
): Typography {
    val isNothing = themePreset == JarvisThemePreset.NOTHING_FROSTED_GLASS
    val isOneUi = themePreset == JarvisThemePreset.ONE_UI_VIBRANT

    val effectiveChoice = if (isNothing && choice == AppFontFamily.MODERN_SANS) {
        AppFontFamily.DOT_MATRIX
    } else {
        choice
    }
    val bodyFamily = resolveComposeFontFamily(effectiveChoice)
    val titleFamily = when {
        isNothing -> FontFamily.Monospace
        isOneUi -> FontFamily.SansSerif
        else -> bodyFamily
    }
    val titleWeight = when {
        isOneUi -> FontWeight.ExtraBold
        isNothing -> FontWeight.Bold
        else -> FontWeight.SemiBold
    }
    val titleSpacing = when {
        isNothing -> 2.6.sp
        isOneUi -> (-0.2).sp
        effectiveChoice == AppFontFamily.DOT_MATRIX -> 2.8.sp
        effectiveChoice == AppFontFamily.SHARP_CONDENSED -> 1.2.sp
        effectiveChoice == AppFontFamily.CLASSIC_MONO -> 1.8.sp
        effectiveChoice == AppFontFamily.ROUNDED_FRIENDLY -> 0.8.sp
        else -> 1.8.sp
    }
    val bodySpacing = when {
        isNothing -> 0.35.sp
        isOneUi -> 0.1.sp
        effectiveChoice == AppFontFamily.DOT_MATRIX -> 0.6.sp
        effectiveChoice == AppFontFamily.SHARP_CONDENSED -> (-0.15).sp
        effectiveChoice == AppFontFamily.CLASSIC_MONO -> 0.25.sp
        effectiveChoice == AppFontFamily.ROUNDED_FRIENDLY -> 0.2.sp
        else -> 0.sp
    }
    val bodyWeight = when {
        isOneUi -> FontWeight.Medium
        effectiveChoice == AppFontFamily.SHARP_CONDENSED -> FontWeight.Medium
        else -> FontWeight.Normal
    }

    return Typography(
        headlineSmall = TextStyle(
            fontFamily = titleFamily,
            fontWeight = titleWeight,
            fontSize = if (isOneUi) 26.sp else 22.sp,
            letterSpacing = if (isNothing) 2.0.sp else 0.sp
        ),
        titleMedium = TextStyle(
            fontFamily = titleFamily,
            fontWeight = titleWeight,
            fontSize = when {
                isOneUi -> 20.sp
                isNothing -> 16.sp
                effectiveChoice == AppFontFamily.DOT_MATRIX -> 16.sp
                else -> 18.sp
            },
            letterSpacing = titleSpacing
        ),
        bodyMedium = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = bodyWeight,
            fontSize = if (effectiveChoice == AppFontFamily.CLASSIC_MONO || isNothing) 13.5.sp else 15.sp,
            lineHeight = if (isOneUi) 22.sp else 21.sp,
            letterSpacing = bodySpacing
        ),
        labelMedium = TextStyle(
            fontFamily = if (isNothing) FontFamily.Monospace else bodyFamily,
            fontWeight = if (isOneUi) FontWeight.SemiBold else FontWeight.Medium,
            fontSize = 12.sp,
            letterSpacing = if (isNothing) 0.75.sp else 0.25.sp
        ),
        labelSmall = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = if (isNothing) FontWeight.SemiBold else FontWeight.Medium,
            fontSize = 11.sp,
            letterSpacing = if (isNothing || effectiveChoice == AppFontFamily.DOT_MATRIX) 0.9.sp else 0.4.sp
        )
    )
}
