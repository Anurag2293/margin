package com.anurag.margin.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class Palette(
    val background: Color,
    val foreground: Color,
    val card: Color,
    val primary: Color,
    val primaryFg: Color,
    val muted: Color,
    val mutedFg: Color,
    val accent: Color,
    val accentFg: Color,
    val border: Color,
    val destructive: Color,
    val dark: Boolean,
)

val LightPalette = Palette(
    background = Color(0xFFFFFFFF),
    foreground = Color(0xFF0F1419),
    card = Color(0xFFFFFFFF),
    primary = Color(0xFF1D9BF0),
    primaryFg = Color(0xFFFFFFFF),
    muted = Color(0xFFF7F9F9),
    mutedFg = Color(0xFF536471),
    accent = Color(0xFFE8F5FD),
    accentFg = Color(0xFF0F1419),
    border = Color(0xFFE1E8ED),
    destructive = Color(0xFFD3222A),
    dark = false,
)

val DarkPalette = Palette(
    background = Color(0xFF000000),
    foreground = Color(0xFFE7E9EA),
    card = Color(0xFF000000),
    primary = Color(0xFF1D9BF0),
    primaryFg = Color(0xFFFFFFFF),
    muted = Color(0xFF16181C),
    mutedFg = Color(0xFF71767B),
    accent = Color(0xFF0A1B29),
    accentFg = Color(0xFFE7E9EA),
    border = Color(0xFF2F3336),
    destructive = Color(0xFFF4212E),
    dark = true,
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

object Margin {
    val colors: Palette
        @Composable get() = LocalPalette.current
}

@Composable
fun MarginTheme(content: @Composable () -> Unit) {
    val palette = if (isSystemInDarkTheme()) DarkPalette else LightPalette
    val scheme = if (palette.dark) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.primaryFg,
            background = palette.background,
            onBackground = palette.foreground,
            surface = palette.card,
            onSurface = palette.foreground,
            surfaceVariant = palette.muted,
            onSurfaceVariant = palette.mutedFg,
            surfaceContainerLow = palette.card,
            surfaceContainer = palette.card,
            surfaceContainerHigh = palette.card,
            outline = palette.border,
            outlineVariant = palette.border,
            error = palette.destructive,
            scrim = Color.Black,
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.primaryFg,
            background = palette.background,
            onBackground = palette.foreground,
            surface = palette.card,
            onSurface = palette.foreground,
            surfaceVariant = palette.muted,
            onSurfaceVariant = palette.mutedFg,
            surfaceContainerLow = palette.card,
            surfaceContainer = palette.card,
            surfaceContainerHigh = palette.card,
            outline = palette.border,
            outlineVariant = palette.border,
            error = palette.destructive,
            scrim = Color.Black,
        )
    }
    val base = TextStyle()
    val typography = Typography(
        bodyLarge = base.copy(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = base.copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = base.copy(fontSize = 12.sp, lineHeight = 16.sp),
        labelLarge = base.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
        labelMedium = base.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
        titleMedium = base.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = base.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    )
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
