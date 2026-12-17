package com.minigram.skydive.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.minigram.skydive.core.settings.AppTheme

/**
 * Theme extras that don't map onto Material 3 slots: the accent colors the orb, log
 * and chips use, plus whether the cyberpunk scanline texture is active.
 */
data class ExtraColors(
    val green: Color,
    val violet: Color,
    val cyan: Color,
    val glow: Color,
    val scanlines: Boolean,
)

val LocalExtra = staticCompositionLocalOf {
    ExtraColors(green = Green, violet = Violet, cyan = Cyan, glow = Teal, scanlines = false)
}

// ---------------------------------------------------------------------------------------------
// Palettes
// ---------------------------------------------------------------------------------------------

private fun schemeFor(theme: AppTheme): ColorScheme = when (theme) {
    AppTheme.CYBERPUNK -> darkColorScheme(
        primary = Color(0xFFFF2E9A),              // hot magenta
        onPrimary = Color(0xFF21000F),
        primaryContainer = Color(0xFF450B2E),
        onPrimaryContainer = Color(0xFFFFD9EC),
        secondary = Color(0xFF00F0FF),            // electric cyan
        onSecondary = Color(0xFF003338),
        secondaryContainer = Color(0xFF004A52),
        onSecondaryContainer = Color(0xFFB8F8FF),
        tertiary = Color(0xFFFFE31A),             // acid yellow
        onTertiary = Color(0xFF2B2300),
        tertiaryContainer = Color(0xFF423700),
        onTertiaryContainer = Color(0xFFFFEFA1),
        background = Color(0xFF0A0410),           // purple-black
        onBackground = Color(0xFFF2E9FF),
        surface = Color(0xFF150A22),
        onSurface = Color(0xFFF2E9FF),
        surfaceVariant = Color(0xFF221038),
        onSurfaceVariant = Color(0xFFB9A6D6),
        outline = Color(0xFF4A2E6B),
        outlineVariant = Color(0xFF4A2E6B),
        error = Color(0xFFFF3B5C),
        onError = Color(0xFF2A0008),
        errorContainer = Color(0xFF4A0018),
        onErrorContainer = Color(0xFFFFD9DE),
        scrim = Color(0xCC000000),
    )

    AppTheme.DEEP_SEA -> darkColorScheme(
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
        tertiaryContainer = Color(0xFF3A2A00),
        onTertiaryContainer = Color(0xFFFFE3B0),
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

    AppTheme.SYNTHWAVE -> darkColorScheme(
        primary = Color(0xFFFF6EC7),              // sunset pink
        onPrimary = Color(0xFF3B0025),
        primaryContainer = Color(0xFF59003A),
        onPrimaryContainer = Color(0xFFFFD9EF),
        secondary = Color(0xFF7DF9FF),            // ice cyan
        onSecondary = Color(0xFF00363A),
        secondaryContainer = Color(0xFF004C52),
        onSecondaryContainer = Color(0xFFC6F8FF),
        tertiary = Color(0xFFFFB800),             // gold
        onTertiary = Color(0xFF2E2000),
        tertiaryContainer = Color(0xFF453000),
        onTertiaryContainer = Color(0xFFFFE0A3),
        background = Color(0xFF120423),
        onBackground = Color(0xFFFFE9F7),
        surface = Color(0xFF1D0B33),
        onSurface = Color(0xFFFFE9F7),
        surfaceVariant = Color(0xFF2E1349),
        onSurfaceVariant = Color(0xFFD3B6E8),
        outline = Color(0xFF5A3680),
        outlineVariant = Color(0xFF5A3680),
        error = Color(0xFFFF5C7A),
        onError = Color(0xFF3B000D),
        errorContainer = Color(0xFF5A0018),
        onErrorContainer = Color(0xFFFFD9DE),
        scrim = Color(0xCC000000),
    )

    AppTheme.TERMINAL -> darkColorScheme(
        primary = Color(0xFF33FF66),              // phosphor green
        onPrimary = Color(0xFF003311),
        primaryContainer = Color(0xFF004D1E),
        onPrimaryContainer = Color(0xFFB4FFCA),
        secondary = Color(0xFFA8FFC0),
        onSecondary = Color(0xFF00391B),
        secondaryContainer = Color(0xFF005227),
        onSecondaryContainer = Color(0xFFC8FFD5),
        tertiary = Color(0xFFFFC800),
        onTertiary = Color(0xFF302500),
        tertiaryContainer = Color(0xFF473900),
        onTertiaryContainer = Color(0xFFFFE9A8),
        background = Color(0xFF020604),
        onBackground = Color(0xFFD7FFDF),
        surface = Color(0xFF0A120C),
        onSurface = Color(0xFFD7FFDF),
        surfaceVariant = Color(0xFF122016),
        onSurfaceVariant = Color(0xFF8FB89A),
        outline = Color(0xFF28402F),
        outlineVariant = Color(0xFF28402F),
        error = Color(0xFFFF5555),
        onError = Color(0xFF3B0000),
        errorContainer = Color(0xFF5A0000),
        onErrorContainer = Color(0xFFFFD9DE),
        scrim = Color(0xCC000000),
    )
}

private fun extraFor(theme: AppTheme): ExtraColors = when (theme) {
    AppTheme.CYBERPUNK -> ExtraColors(
        green = Color(0xFF39FF14),
        violet = Color(0xFFB26BFF),
        cyan = Color(0xFF00F0FF),
        glow = Color(0xFFFF2E9A),
        scanlines = true,
    )
    AppTheme.DEEP_SEA -> ExtraColors(
        green = Green,
        violet = Violet,
        cyan = Cyan,
        glow = Teal,
        scanlines = false,
    )
    AppTheme.SYNTHWAVE -> ExtraColors(
        green = Color(0xFF5DFF9F),
        violet = Color(0xFFC77DFF),
        cyan = Color(0xFF7DF9FF),
        glow = Color(0xFFFF6EC7),
        scanlines = false,
    )
    AppTheme.TERMINAL -> ExtraColors(
        green = Color(0xFF33FF66),
        violet = Color(0xFF66FFCC),
        cyan = Color(0xFF66FFE0),
        glow = Color(0xFF33FF66),
        scanlines = true,
    )
}

/** 3 colors (background, primary, accent) used by the theme picker previews. */
fun previewPalette(theme: AppTheme): List<Color> {
    val s = schemeFor(theme)
    val e = extraFor(theme)
    return listOf(s.background, s.primary, e.cyan)
}

// ---------------------------------------------------------------------------------------------

@Composable
fun SkyDiveTheme(
    theme: AppTheme = AppTheme.CYBERPUNK,
    content: @Composable () -> Unit,
) {
    val scheme = remember(theme) { schemeFor(theme) }
    val extra = remember(theme) { extraFor(theme) }
    MaterialTheme(
        colorScheme = scheme,
        typography = Typography(),
    ) {
        CompositionLocalProvider(LocalExtra provides extra, content = content)
    }
}
