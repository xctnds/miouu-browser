package com.miouu.browser.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object BrowserColors {
    val Background = Color(0xFFFFFFFF)
    val SurfaceMuted = Color(0xFFF7F8FA)
    val SurfacePressed = Color(0xFFECEFF3)
    val TextPrimary = Color(0xFF111827)
    val TextSecondary = Color(0xFF6B7280)
    val TextDisabled = Color(0xFFD1D5DB)
    val Border = Color(0xFFE5E7EB)
    val ProgressTrack = Color(0xFFF3F4F6)
    val ProgressIndicator = Color(0xFF111827)
    val IncognitoBg = Color(0xFF111827)
    val IncognitoText = Color(0xFFFFFFFF)
    val Danger = Color(0xFFDC2626)
}

private val MinimalLightColorScheme = lightColorScheme(
    primary = BrowserColors.TextPrimary,
    onPrimary = BrowserColors.Background,
    secondary = BrowserColors.TextSecondary,
    onSecondary = BrowserColors.Background,
    background = BrowserColors.Background,
    onBackground = BrowserColors.TextPrimary,
    surface = BrowserColors.Background,
    onSurface = BrowserColors.TextPrimary,
    surfaceVariant = BrowserColors.SurfaceMuted,
    onSurfaceVariant = BrowserColors.TextSecondary,
    outline = BrowserColors.Border,
    outlineVariant = BrowserColors.Border,
    error = BrowserColors.Danger,
    onError = BrowserColors.Background,
)

private val MinimalTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

@Composable
fun BrowserTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MinimalLightColorScheme,
        typography = MinimalTypography,
        content = content,
    )
}
