package com.example.replayear

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The app's palette. One accent color on a near-black blue-grey base. */
object ReplayColors {
    val Background = Color(0xFF0B0F14)
    val Surface = Color(0xFF121923)
    val SurfaceHigh = Color(0xFF1A2330)
    val Outline = Color(0xFF263241)
    val TextPrimary = Color(0xFFE6EDF3)
    val TextMuted = Color(0xFF8B98A8)
    val Accent = Color(0xFF2DE2A6)
    val OnAccent = Color(0xFF04120C)
    val Danger = Color(0xFFFF6B7A)
}

private val ReplayScheme = darkColorScheme(
    primary = ReplayColors.Accent,
    onPrimary = ReplayColors.OnAccent,
    background = ReplayColors.Background,
    onBackground = ReplayColors.TextPrimary,
    surface = ReplayColors.Surface,
    onSurface = ReplayColors.TextPrimary,
    surfaceVariant = ReplayColors.SurfaceHigh,
    onSurfaceVariant = ReplayColors.TextMuted,
    outline = ReplayColors.Outline,
    error = ReplayColors.Danger
)

private val ReplayTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.5).sp
    ),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        letterSpacing = 1.2.sp
    )
)

@Composable
fun ReplayEarTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ReplayScheme,
        typography = ReplayTypography,
        content = content
    )
}
