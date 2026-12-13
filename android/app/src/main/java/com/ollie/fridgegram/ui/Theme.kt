package com.ollie.fridgegram.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Ink = Color(0xFF000000)
val Paper = Color(0xFFF3F3F3)
val Muted = Color(0xFF8C8C8C)
val Faint = Color(0xFF4A4A4A)
val Surface = Color(0xFF0B0B0B)
val Raised = Color(0xFF161616)
val Hairline = Color(0xFF262626)
val Accent = Color(0xFFFFFFFF)

private val Monochrome = darkColorScheme(
    primary = Accent,
    onPrimary = Ink,
    primaryContainer = Raised,
    onPrimaryContainer = Paper,
    secondary = Paper,
    onSecondary = Ink,
    secondaryContainer = Raised,
    onSecondaryContainer = Paper,
    tertiary = Paper,
    onTertiary = Ink,
    background = Ink,
    onBackground = Paper,
    surface = Ink,
    onSurface = Paper,
    surfaceVariant = Raised,
    onSurfaceVariant = Muted,
    outline = Hairline,
    outlineVariant = Color(0xFF1A1A1A),
    error = Color(0xFFE8B4B4),
    onError = Ink,
    errorContainer = Color(0xFF2A1212),
    onErrorContainer = Color(0xFFF3C9C9),
)

private val FridgeType = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontSize = 44.sp,
        letterSpacing = (-1.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = 0.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 19.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        letterSpacing = 1.2.sp,
    ),
)

@Composable
fun FridgegramTheme(content: @Composable () -> Unit) {
    // The product is monochrome by design; the light/dark preference only
    // changes how much black there is, never the hue.
    val dark = isSystemInDarkTheme() || true
    MaterialTheme(
        colorScheme = if (dark) Monochrome else Monochrome,
        typography = FridgeType,
        content = content,
    )
}
