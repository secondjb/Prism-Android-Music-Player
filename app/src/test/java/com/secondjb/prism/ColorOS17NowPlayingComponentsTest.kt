package com.secondjb.prism

import androidx.compose.ui.graphics.Color
import com.secondjb.prism.ui.screens.player.PondReflectionConfig
import com.secondjb.prism.ui.screens.player.derivePondScrimHsl
import com.secondjb.prism.ui.screens.player.toPondScrimTint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorOS17NowPlayingComponentsTest {

    @Test
    fun pondReflectionConfig_matchesSpecDefaults() {
        val config = PondReflectionConfig()
        assertEquals(0.20f, config.artTopFraction, 0.001f)
        assertEquals(0.034f, config.maxBlurWidthFraction, 0.001f)
        assertEquals(1.06f, config.bottomBlurMultiplier, 0.001f)
        assertEquals(1.15f, config.blurExponent, 0.001f)
        assertEquals(0.030f, config.seamFeatherWidthFraction, 0.001f)
        assertEquals(0.50f, config.topScrimAlpha, 0.001f)
        assertEquals(0.56f, config.bottomScrimAlpha, 0.001f)
        assertEquals(0.85f, config.scrimExponent, 0.001f)
        assertEquals(0.052f, config.lyricsBlurWidthFraction, 0.001f)
        assertEquals(0.46f, config.lyricsScrimAlpha, 0.001f)
        assertEquals(380, config.lyricsTransitionMs)
        assertEquals(1.05f, config.scrimSaturationMultiplier, 0.001f)
        assertEquals(0.095f, config.scrimLightness, 0.001f)
    }

    @Test
    fun toPondScrimTint_derivesDeepTone10Tint() {
        val testColor = Color(0xFFF7B2B7)
        val hsl = derivePondScrimHsl(testColor.red, testColor.green, testColor.blue, 1.05f, 0.095f)
        assertEquals(0.095f, hsl[2], 0.001f)
        assertTrue(hsl[1] in 0.20f..0.86f)

        val tint = testColor.toPondScrimTint(1.05f, 0.095f)
        assertTrue(tint.red >= 0f && tint.red <= 1f)
        assertTrue(tint.green >= 0f && tint.green <= 1f)
        assertTrue(tint.blue >= 0f && tint.blue <= 1f)
        assertEquals(1.0f, tint.alpha, 0.001f)

        val extremeHslLow = derivePondScrimHsl(0.5f, 0.5f, 0.5f, 1.05f, 0.01f)
        assertEquals(0.04f, extremeHslLow[2], 0.001f)

        val extremeHslHigh = derivePondScrimHsl(0.5f, 0.5f, 0.5f, 1.05f, 0.99f)
        assertEquals(0.25f, extremeHslHigh[2], 0.001f)
    }
}
