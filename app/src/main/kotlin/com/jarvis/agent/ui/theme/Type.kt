package com.jarvis.agent.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.jarvis.agent.data.AppFontFamily

/**
 * Resolves a live Material 3 Typography scale for the user's selected font family.
 */
fun resolveComposeFontFamily(choice: AppFontFamily): FontFamily = when (choice) {
    AppFontFamily.DOT_MATRIX -> FontFamily.Monospace
    AppFontFamily.MODERN_SANS -> FontFamily.SansSerif
    AppFontFamily.SHARP_CONDENSED -> FontFamily.SansSerif
    AppFontFamily.CLASSIC_MONO -> FontFamily.Monospace
    AppFontFamily.ROUNDED_FRIENDLY -> FontFamily.SansSerif
}

fun buildJarvisTypography(choice: AppFontFamily): Typography {
    val bodyFamily = resolveComposeFontFamily(choice)
    val titleSpacing = when (choice) {
        AppFontFamily.DOT_MATRIX -> 2.8.sp
        AppFontFamily.SHARP_CONDENSED -> 1.2.sp
        AppFontFamily.CLASSIC_MONO -> 1.8.sp
        AppFontFamily.ROUNDED_FRIENDLY -> 0.8.sp
        AppFontFamily.MODERN_SANS -> 1.8.sp
    }
    val bodySpacing = when (choice) {
        AppFontFamily.DOT_MATRIX -> 0.6.sp
        AppFontFamily.SHARP_CONDENSED -> (-0.15).sp
        AppFontFamily.CLASSIC_MONO -> 0.25.sp
        AppFontFamily.ROUNDED_FRIENDLY -> 0.2.sp
        AppFontFamily.MODERN_SANS -> 0.sp
    }
    val bodyWeight = when (choice) {
        AppFontFamily.SHARP_CONDENSED -> FontWeight.Medium
        else -> FontWeight.Normal
    }

    return Typography(
        titleMedium = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (choice == AppFontFamily.DOT_MATRIX) 16.sp else 18.sp,
            letterSpacing = titleSpacing
        ),
        bodyMedium = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = bodyWeight,
            fontSize = if (choice == AppFontFamily.CLASSIC_MONO || choice == AppFontFamily.DOT_MATRIX) 13.5.sp else 15.sp,
            lineHeight = 21.sp,
            letterSpacing = bodySpacing
        ),
        labelMedium = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            letterSpacing = if (choice == AppFontFamily.DOT_MATRIX) 0.7.sp else 0.25.sp
        ),
        labelSmall = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            letterSpacing = if (choice == AppFontFamily.DOT_MATRIX) 0.8.sp else 0.4.sp
        )
    )
}
