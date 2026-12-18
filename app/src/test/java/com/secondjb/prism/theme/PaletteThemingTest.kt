package com.secondjb.prism.theme

import androidx.compose.ui.graphics.Color
import com.secondjb.prism.ui.theme.DefaultPrismGradientStops
import com.secondjb.prism.ui.theme.PrismAlbumPalette
import com.secondjb.prism.ui.theme.buildDynamicColorScheme
import com.secondjb.prism.ui.theme.computePrismGradientStops
import com.secondjb.prism.ui.theme.contrastContentColor
import com.secondjb.prism.ui.theme.extractPaletteFromPixels
import com.secondjb.prism.ui.theme.toHsl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteThemingTest {

    @Test
    fun testPrismGradientStopsGeneration() {
        val testPalette = PrismAlbumPalette(
            primary = Color(0xFF7E57C2),
            secondary = Color(0xFF26A69A),
            tertiary = Color(0xFFFFB74D),
            dominant = Color(0xFF311B92),
            surface = Color(0xFF121212),
            onPrimary = Color.White,
            onSurface = Color.White
        )

        assertEquals(6, testPalette.gradientStops.size)
        assertEquals(6, DefaultPrismGradientStops.size)

        val computed = computePrismGradientStops(Color(0xFF6366F1))
        assertEquals(6, computed.size)
    }

    @Test
    fun testContrastContentColor() {
        val darkBackground = Color(0xFF101010)
        val lightBackground = Color(0xFFF0F0F0)

        assertEquals(Color(0xFFFFFFFF), darkBackground.contrastContentColor())
        assertEquals(Color(0xFF121212), lightBackground.contrastContentColor())
    }

    @Test
    fun testBuildDynamicColorSchemeDarkAndLight() {
        val testPalette = PrismAlbumPalette(
            primary = Color(0xFF7E57C2),
            secondary = Color(0xFF26A69A),
            tertiary = Color(0xFFFFB74D),
            dominant = Color(0xFF311B92),
            surface = Color(0xFF121212),
            onPrimary = Color.White,
            onSurface = Color.White
        )

        val darkScheme = buildDynamicColorScheme(testPalette, isDark = true)
        assertNotNull(darkScheme)
        assertNotNull(darkScheme.primary)
        assertNotNull(darkScheme.surface)
        assertEquals(darkScheme.primary, darkScheme.error)
        assertEquals(darkScheme.onPrimary, darkScheme.onError)
        assertEquals(darkScheme.primaryContainer, darkScheme.errorContainer)
        assertEquals(darkScheme.onPrimaryContainer, darkScheme.onErrorContainer)

        val lightScheme = buildDynamicColorScheme(testPalette, isDark = false)
        assertNotNull(lightScheme)
        assertNotNull(lightScheme.primary)
        assertNotNull(lightScheme.surface)
        assertEquals(lightScheme.primary, lightScheme.error)
        assertEquals(lightScheme.onPrimary, lightScheme.onError)
        assertEquals(lightScheme.primaryContainer, lightScheme.errorContainer)
        assertEquals(lightScheme.onPrimaryContainer, lightScheme.onErrorContainer)
    }

    @Test
    fun testBlueCoverWithSmallGreenAccentPicksBlue() {
        val totalPixels = 64 * 64
        val blueArgb = 0xFF1E40AF.toInt() // Deep vivid blue
        val greenSpeckArgb = 0xFF00FF66.toInt() // Tiny loud green accent (5% of image)
        val pixels = IntArray(totalPixels) { idx ->
            if (idx < (totalPixels * 0.05).toInt()) greenSpeckArgb else blueArgb
        }

        val palette = extractPaletteFromPixels(pixels)
        val primaryHue = palette.primary.toHsl()[0]
        // Blue lives roughly in [200°, 265°]; green lives in [80°, 170°]
        assertTrue(
            "Expected blue primary hue (200..265°), got $primaryHue°",
            primaryHue in 200f..265f
        )
        assertTrue(
            "Expected blue channel to dominate green channel",
            palette.primary.blue > palette.primary.green
        )

        val darkScheme = buildDynamicColorScheme(palette, isDark = true)
        assertTrue(
            "Expected dark scheme primary blue > green",
            darkScheme.primary.blue > darkScheme.primary.green
        )
    }

    @Test
    fun testWarmCoverPicksWarmHue() {
        val redArgb = 0xFFD9381E.toInt()
        val pixels = IntArray(32 * 32) { redArgb }

        val palette = extractPaletteFromPixels(pixels)
        val primaryHue = palette.primary.toHsl()[0]
        assertTrue(
            "Expected warm red/orange hue, got $primaryHue°",
            primaryHue < 45f || primaryHue > 330f
        )
        assertTrue(palette.primary.red > palette.primary.blue)
    }

    @Test
    fun testMonochromeAndEmptyCoversFallbackCleanly() {
        val grayPixels = IntArray(32 * 32) { 0xFF808080.toInt() }
        val grayPalette = extractPaletteFromPixels(grayPixels)
        assertEquals(6, grayPalette.gradientStops.size)

        val emptyPalette = extractPaletteFromPixels(IntArray(0))
        assertEquals(6, emptyPalette.gradientStops.size)
        assertNotNull(buildDynamicColorScheme(emptyPalette, isDark = true).primary)
        assertNotNull(buildDynamicColorScheme(emptyPalette, isDark = false).primary)
    }
}
