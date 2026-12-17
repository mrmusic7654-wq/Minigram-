package com.minigram.skydive.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val SkyDiveColorScheme = darkColorScheme(
    primary = Teal,
    onPrimary = Color(0xFF04211E),
    primaryContainer = TealDim,
    onPrimaryContainer = Color(0xFFB9F5EE),
    secondary = Cyan,
    onSecondary = Color(0xFF062A33),
    secondaryContainer = Color(0xFF0F2C36),
    onSecondaryContainer = Color(0xFFBFF3FF),
    tertiary = Amber,
    onTertiary = Color(0xFF2B1B00),
    background = DeepSpace,
    onBackground = TextPrimary,
    surface = Panel,
    onSurface = TextPrimary,
    surfaceVariant = PanelHigh,
    onSurfaceVariant = TextSecondary,
    surfaceTint = Teal,
    outline = OutlineDim,
    outlineVariant = OutlineDim,
    error = Danger,
    onError = Color(0xFF2B0A0A),
    errorContainer = Color(0xFF3A1414),
    onErrorContainer = Color(0xFFFFB4AB),
    scrim = Color(0xCC000000),
)

private val SkyDiveTypography = Typography()

@Composable
fun SkyDiveTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SkyDiveColorScheme,
        typography = SkyDiveTypography,
        content = content,
    )
}
