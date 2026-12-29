package com.comicunlimited.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Los colores de la app (los mismos que en el iPhone: Theme.swift). */
data class Palette(
    val paper: Color,
    val card: Color,
    val ink: Color,
    val ink2: Color,
    val line: Color,
    val chip: Color,
    val cyan: Color,
    val accent: Color,
    val onAccent: Color,
    val star: Color,
    val dark: Boolean,
)

private fun palette(dark: Boolean, accent: Accent) = if (dark) Palette(
    paper = Color(0xFF121419), card = Color(0xFF1C1F26), ink = Color(0xFFEEF1F4), ink2 = Color(0xFF9AA1AE),
    line = Color(0xFF2B2F38), chip = Color(0xFF262A33), cyan = Color(0xFF3CC3F0),
    accent = Color(accent.dark), onAccent = Color(0xFF14101A), star = Color(0xFFFFD400), dark = true,
) else Palette(
    paper = Color(0xFFEEF2F4), card = Color(0xFFFFFFFF), ink = Color(0xFF17191E), ink2 = Color(0xFF5B6170),
    line = Color(0xFFD5DCE1), chip = Color(0xFFE1E7EB), cyan = Color(0xFF0090C4),
    accent = Color(accent.light), onAccent = Color(0xFFFFFFFF), star = Color(0xFFE8A800), dark = false,
)

private val LocalPalette = staticCompositionLocalOf { palette(false, Accent.MAGENTA) }

/** Para usar los colores: `AppColors.ink`, `AppColors.accent`… */
object AppColors {
    val current: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
    val paper @Composable @ReadOnlyComposable get() = current.paper
    val card @Composable @ReadOnlyComposable get() = current.card
    val ink @Composable @ReadOnlyComposable get() = current.ink
    val ink2 @Composable @ReadOnlyComposable get() = current.ink2
    val line @Composable @ReadOnlyComposable get() = current.line
    val chip @Composable @ReadOnlyComposable get() = current.chip
    val accent @Composable @ReadOnlyComposable get() = current.accent
    val onAccent @Composable @ReadOnlyComposable get() = current.onAccent
    /** Rojo para "Borrar" y otras acciones que no se deshacen. */
    val danger @Composable @ReadOnlyComposable get() = if (current.dark) Color(0xFFFF6B6B) else Color(0xFFD32F2F)
}

@Composable
fun AppTheme(forceDark: Boolean = false, content: @Composable () -> Unit) {
    val dark = forceDark || when (Settings.colorMode) {
        ColorMode.AUTO -> isSystemInDarkTheme()
        ColorMode.LIGHT -> false
        ColorMode.DARK -> true
    }
    val p = palette(dark, Settings.accent)
    val scheme = if (dark) darkColorScheme(
        primary = p.accent, onPrimary = p.onAccent, background = p.paper, onBackground = p.ink,
        surface = p.card, onSurface = p.ink, onSurfaceVariant = p.ink2, outline = p.line,
        surfaceVariant = p.chip, secondaryContainer = p.chip, onSecondaryContainer = p.ink,
    ) else lightColorScheme(
        primary = p.accent, onPrimary = p.onAccent, background = p.paper, onBackground = p.ink,
        surface = p.card, onSurface = p.ink, onSurfaceVariant = p.ink2, outline = p.line,
        surfaceVariant = p.chip, secondaryContainer = p.chip, onSecondaryContainer = p.ink,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
