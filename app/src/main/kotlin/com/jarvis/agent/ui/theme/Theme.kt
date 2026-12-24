package com.jarvis.agent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object JarvisColors {
    val Background = Color(0xFF090C10)
    val Surface = Color(0xFF11161D)
    val SurfaceElevated = Color(0xFF18202B)
    val Border = Color(0xFF253040)
    val Accent = Color(0xFF38BDF8)
    val AccentMuted = Color(0xFF133043)
    val ActiveGreen = Color(0xFF34D399)
    val ActiveGreenBg = Color(0xFF0D2821)
    val WarningAmber = Color(0xFFF59E0B)
    val WarningAmberBg = Color(0xFF2B1F0B)
    val ErrorRed = Color(0xFFF87171)
    val ErrorRedBg = Color(0xFF2E1416)
    val TextPrimary = Color(0xFFE6EDF3)
    val TextSecondary = Color(0xFF8B98A9)
}

private val JarvisDarkColorScheme = darkColorScheme(
    primary = JarvisColors.Accent,
    onPrimary = JarvisColors.Background,
    primaryContainer = JarvisColors.AccentMuted,
    onPrimaryContainer = JarvisColors.TextPrimary,
    secondary = JarvisColors.ActiveGreen,
    onSecondary = JarvisColors.Background,
    background = JarvisColors.Background,
    onBackground = JarvisColors.TextPrimary,
    surface = JarvisColors.Surface,
    onSurface = JarvisColors.TextPrimary,
    surfaceVariant = JarvisColors.SurfaceElevated,
    onSurfaceVariant = JarvisColors.TextSecondary,
    outline = JarvisColors.Border,
    error = JarvisColors.ErrorRed,
    onError = JarvisColors.Background
)

private val JarvisTypography = Typography(
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        letterSpacing = 1.4.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp
    )
)

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JarvisDarkColorScheme,
        typography = JarvisTypography,
        content = content
    )
}
