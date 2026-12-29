package com.angus.dylite.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.angus.dylite.core.auth.ThemeMode

/**
 * Bloom Grass (草色) x Apple Glass dual-track palette (hue 160 light / hue 165 dark).
 * - Readable track (accent): text links, active states, primary buttons (WCAG AA >= 4.5:1).
 * - Morandi aura track (rgb 128, 196, 166): ONLY low-alpha specular rims & subtle dividers.
 */
@Immutable
data class BloomTokens(
    val isDark: Boolean,
    val bgBase: Color,
    val bgSidebar: Color,
    val bgLayer1: Color,
    val bgLayer2: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val morandi: Color,
    val glassBorderTop: Color,
    val glassBorderBottom: Color,
)

private val BloomDarkTokens = BloomTokens(
    isDark = true,
    bgBase = Color(0xFF121514),       // oklch(19% 0.006 165)
    bgSidebar = Color(0xFF101312),    // oklch(18% 0.006 165)
    bgLayer1 = Color(0xFF1C201E),     // oklch(24% 0.006 165)
    bgLayer2 = Color(0xFF242927),     // oklch(28% 0.006 165)
    textPrimary = Color(0xFFEFF5F2),  // oklch(96% 0.008 160)
    textSecondary = Color(0xFFA4B0AA),// oklch(74% 0.010 160)
    accent = Color(0xFF7AD6AE),       // oklch(82% 0.12 160)
    onAccent = Color(0xFF0E1A15),
    morandi = Color(0xFF80C4A6),      // rgb(128, 196, 166)
    glassBorderTop = Color(0x26FFFFFF),
    glassBorderBottom = Color(0x1E80C4A6),
)

private val BloomLightTokens = BloomTokens(
    isDark = false,
    bgBase = Color(0xFFF6F8F7),       // oklch(97.6% 0.004 160)
    bgSidebar = Color(0xFFF0F3F2),    // oklch(95.9% 0.004 160)
    bgLayer1 = Color(0xFFFBFCFB),     // oklch(99.1% 0.004 160)
    bgLayer2 = Color(0xFFEEF1F0),     // oklch(95.4% 0.004 160)
    textPrimary = Color(0xFF1D2320),  // oklch(24% 0.015 165)
    textSecondary = Color(0xFF535E58),// oklch(44% 0.014 165)
    accent = Color(0xFF2E7D5E),       // oklch(51% 0.10 160)
    onAccent = Color(0xFFFFFFFF),
    morandi = Color(0xFF80C4A6),
    glassBorderTop = Color(0xB3FFFFFF),
    glassBorderBottom = Color(0x2480C4A6),
)

val LocalBloomTokens = staticCompositionLocalOf { BloomDarkTokens }

private val BloomDarkColorScheme = darkColorScheme(
    primary = BloomDarkTokens.accent,
    onPrimary = BloomDarkTokens.onAccent,
    primaryContainer = Color(0xFF20382E),
    onPrimaryContainer = Color(0xFFD6F5E7),
    secondary = Color(0xFFA7C4B7),
    onSecondary = Color(0xFF14271F),
    secondaryContainer = Color(0xFF22332C),
    onSecondaryContainer = Color(0xFFD6F5E7),
    background = BloomDarkTokens.bgBase,
    onBackground = BloomDarkTokens.textPrimary,
    surface = BloomDarkTokens.bgBase,
    onSurface = BloomDarkTokens.textPrimary,
    surfaceContainerLowest = Color(0xFF0D100F),
    surfaceContainerLow = BloomDarkTokens.bgSidebar,
    surfaceContainer = BloomDarkTokens.bgLayer1,
    surfaceContainerHigh = BloomDarkTokens.bgLayer2,
    surfaceContainerHighest = Color(0xFF2C3230),
    surfaceVariant = BloomDarkTokens.bgLayer1,
    onSurfaceVariant = BloomDarkTokens.textSecondary,
    outline = Color(0xFF434E49),
    outlineVariant = Color(0xFF2B3330),
)

private val BloomLightColorScheme = lightColorScheme(
    primary = BloomLightTokens.accent,
    onPrimary = BloomLightTokens.onAccent,
    primaryContainer = Color(0xFFD7EFE4),
    onPrimaryContainer = Color(0xFF0E3324),
    secondary = Color(0xFF4E635A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3EEE9),
    onSecondaryContainer = Color(0xFF152921),
    background = BloomLightTokens.bgBase,
    onBackground = BloomLightTokens.textPrimary,
    surface = BloomLightTokens.bgBase,
    onSurface = BloomLightTokens.textPrimary,
    surfaceContainerLow = BloomLightTokens.bgSidebar,
    surfaceContainer = BloomLightTokens.bgLayer1,
    surfaceContainerHigh = BloomLightTokens.bgLayer2,
    surfaceVariant = BloomLightTokens.bgLayer2,
    onSurfaceVariant = BloomLightTokens.textSecondary,
    outline = Color(0xFF7B8781),
    outlineVariant = Color(0xFFD6DFDB),
)

@Composable
fun DyLiteTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val context = LocalContext.current
    val tokens = if (darkTheme) BloomDarkTokens else BloomLightTokens
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> BloomDarkColorScheme
        else -> BloomLightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalBloomTokens provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
