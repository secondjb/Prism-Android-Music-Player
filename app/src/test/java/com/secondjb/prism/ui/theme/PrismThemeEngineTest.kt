package com.secondjb.prism.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PrismThemeEngineTest {

    @Test
    fun buildSeedColorScheme_darkMode_tintsAllSurfacesToSeedHue() {
        val sapphireArgb = 0xFF4D8BFF.toInt()
        val scheme = buildSeedColorScheme(seedArgb = sapphireArgb, isDark = true, oledBlack = false)

        // Surfaces should NOT be flat neutral grey (r == g == b)
        assertTrue(
            "Expected background to be tinted for Sapphire seed, got ${scheme.background}",
            colorChromaSpread(scheme.background) > 0.01f
        )
        assertTrue(
            "Expected surfaceContainer to be tinted for Sapphire seed, got ${scheme.surfaceContainer}",
            colorChromaSpread(scheme.surfaceContainer) > 0.01f
        )
        assertTrue(
            "Expected surfaceContainerHigh to be tinted for Sapphire seed, got ${scheme.surfaceContainerHigh}",
            colorChromaSpread(scheme.surfaceContainerHigh) > 0.01f
        )
        assertNotEquals(Color.Black, scheme.background)
        // Blue channel should dominate for Sapphire seed
        assertTrue(scheme.surfaceContainer.blue > scheme.surfaceContainer.red)
    }

    @Test
    fun buildSeedColorScheme_darkModeOledBlack_setsPureBlackBaseAndTintedContainers() {
        val roseArgb = 0xFFF43F5E.toInt()
        val scheme = buildSeedColorScheme(seedArgb = roseArgb, isDark = true, oledBlack = true)

        assertEquals(Color.Black, scheme.background)
        assertEquals(Color.Black, scheme.surface)
        assertEquals(Color.Black, scheme.surfaceContainerLowest)
        assertNotEquals(Color.Black, scheme.surfaceContainer)
        assertNotEquals(Color.Black, scheme.surfaceContainerHigh)
        assertTrue(
            "Expected elevated surfaceContainerHigh to remain tinted in OLED mode",
            colorChromaSpread(scheme.surfaceContainerHigh) > 0.01f
        )
    }

    @Test
    fun buildSeedColorScheme_lightMode_tintsSurfacesToSeedHue() {
        val emeraldArgb = 0xFF10B981.toInt()
        val scheme = buildSeedColorScheme(seedArgb = emeraldArgb, isDark = false, oledBlack = false)

        assertTrue(
            "Expected light background to be subtly tinted, got ${scheme.background}",
            colorChromaSpread(scheme.background) > 0.005f
        )
        assertTrue(
            "Expected light surfaceContainer to be tinted, got ${scheme.surfaceContainer}",
            colorChromaSpread(scheme.surfaceContainer) > 0.01f
        )
    }

    @Test
    fun buildSeedColorScheme_differentSeedsProduceDifferentSurfaces() {
        val sapphire = buildSeedColorScheme(0xFF4D8BFF.toInt(), isDark = true, oledBlack = false)
        val rose = buildSeedColorScheme(0xFFF43F5E.toInt(), isDark = true, oledBlack = false)

        assertNotEquals(sapphire.surfaceContainer, rose.surfaceContainer)
        assertNotEquals(sapphire.primary, rose.primary)
    }

    @Test
    fun allThemeEnums_parseSafelyWithFallbackDefaults() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey("invalid"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromKey(null))
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey("dark"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey("LIGHT"))

        assertEquals(ColorSource.CURRENT_SONG, ColorSource.fromKey("unknown"))
        assertEquals(ColorSource.CUSTOM, ColorSource.fromKey("custom"))

        assertEquals(SeekbarStyle.WAVY, SeekbarStyle.fromKey("unknown"))
        assertEquals(SeekbarStyle.COMET, SeekbarStyle.fromKey("COMET"))
        assertEquals(SeekbarStyle.EXPRESSIVE, SeekbarStyle.fromKey("expressive"))
        assertEquals(SeekbarStyle.STANDARD, SeekbarStyle.fromKey("STANDARD"))

        assertEquals(ArtworkDisplayMode.POND_REFLECTION, ArtworkDisplayMode.fromKey("unknown"))
        assertEquals(ArtworkDisplayMode.CLASSIC, ArtworkDisplayMode.fromKey("classic"))

        assertEquals(LyricsPresentationMode.STANDALONE_PAGE, LyricsPresentationMode.fromKey("unknown"))
        assertEquals(LyricsPresentationMode.IMMERSIVE_OVER_ART, LyricsPresentationMode.fromKey("immersive_over_art"))

        assertEquals(NavShortcutAction.NONE, NavShortcutAction.fromKey("unknown"))
        assertEquals(NavShortcutAction.OPEN_STATS, NavShortcutAction.fromKey("unknown", NavShortcutAction.OPEN_STATS))
        assertEquals(NavShortcutAction.OPEN_NOW_PLAYING, NavShortcutAction.fromKey("OPEN_NOW_PLAYING"))

        assertEquals(SongsViewStyle.COMFORTABLE_LIST, SongsViewStyle.fromKey("unknown"))
        assertEquals(SongsViewStyle.GRID_2COL, SongsViewStyle.fromKey("grid_2col"))
    }

    private fun colorChromaSpread(color: Color): Float {
        return maxOf(
            abs(color.red - color.green),
            abs(color.green - color.blue),
            abs(color.red - color.blue)
        )
    }
}
