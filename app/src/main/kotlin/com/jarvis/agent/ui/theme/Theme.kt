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
    val Background = Color(0xFF05080D)
    val Surface = Color(0xFF0B111A)
    val SurfaceElevated = Color(0xFF101925)
    val Border = Color(0xFF1B2B3C)
    val Accent = Color(0xFF00E5FF)
    val AccentSoft = Color(0xFF67F0FF)
    val AccentMuted = Color(0xFF082733)
    val ActiveGreen = Color(0xFF2EE6A6)
    val ActiveGreenBg = Color(0xFF07231C)
    val WarningAmber = Color(0xFFF59E0B)
    val WarningAmberBg = Color(0xFF2B1F0B)
    val ErrorRed = Color(0xFFFF6B6B)
    val ErrorRedBg = Color(0xFF2A1215)
    val TextPrimary = Color(0xFFEAF6FF)
    val TextSecondary = Color(0xFF7D95AB)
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
        letterSpacing = 2.0.sp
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
        letterSpacing = 0.25.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.4.sp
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
