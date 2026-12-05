package com.venusta.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.venusta.app.data.AppBaseTheme
import com.venusta.app.data.AppColorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePaletteTest {
    @Test
    fun everyColourChoiceHasItsOwnGlowAndAccentButNeutralGlass() {
        listOf(false, true).forEach { dark ->
            val palettes = AppColorTheme.entries.map { themeAccentPalette(it, dark) }
            assertEquals(AppColorTheme.entries.size, palettes.map { it.glowA }.toSet().size)
            assertEquals(AppColorTheme.entries.size, palettes.map { it.gradientStart }.toSet().size)
            // Glass and QR codes stay neutral, so every choice reads the same way.
            assertEquals(1, palettes.map { it.glass }.toSet().size)
            assertEquals(1, palettes.map { it.qrForeground }.toSet().size)
        }
    }

    @Test
    fun heroAndNavigationTextKeepReadableContrastInEveryAppearance() {
        listOf(false, true).forEach { dark ->
            AppColorTheme.entries.forEach { theme ->
                val palette = themeAccentPalette(theme, dark)
                listOf(palette.heroStart, palette.heroMiddle, palette.heroEnd, palette.navigationIndicator).forEach { background ->
                    assertTrue("$theme dark=$dark contrast was ${contrast(palette.heroContent, background)}", contrast(palette.heroContent, background) >= 4.5f)
                }
            }
        }
    }

    @Test
    fun baseThemeResolutionHonoursSystemLightAndDark() {
        assertEquals(false, resolveDarkTheme(AppBaseTheme.SYSTEM, systemDark = false))
        assertEquals(true, resolveDarkTheme(AppBaseTheme.SYSTEM, systemDark = true))
        assertEquals(false, resolveDarkTheme(AppBaseTheme.LIGHT, systemDark = true))
        assertEquals(true, resolveDarkTheme(AppBaseTheme.DARK, systemDark = false))
    }

    @Test
    fun everyAccentRemainsReadableOnBothBaseThemes() {
        listOf(false, true).forEach { dark ->
            AppColorTheme.entries.forEach { theme ->
                val colors = themeColorScheme(theme, dark)
                assertTrue("$theme dark=$dark primary contrast", contrast(colors.onPrimary, colors.primary) >= 4.5f)
                assertTrue("$theme dark=$dark surface contrast", contrast(colors.onSurface, colors.surface) >= 4.5f)
                assertTrue("$theme dark=$dark background contrast", contrast(colors.onBackground, colors.background) >= 4.5f)
            }
        }
    }

    private fun contrast(foreground: Color, background: Color): Float {
        val lighter = maxOf(foreground.luminance(), background.luminance())
        val darker = minOf(foreground.luminance(), background.luminance())
        return (lighter + .05f) / (darker + .05f)
    }
}
