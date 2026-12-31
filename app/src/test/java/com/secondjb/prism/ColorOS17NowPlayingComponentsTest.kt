package com.secondjb.prism

import androidx.compose.ui.graphics.Color
import com.secondjb.prism.ui.screens.player.PondReflectionConfig
import com.secondjb.prism.ui.screens.player.derivePondScrimHsl
import com.secondjb.prism.ui.screens.player.toPondScrimTint
import com.secondjb.prism.ui.screens.player.CometSeekBarConfig
import com.secondjb.prism.ui.screens.player.computeCometWakeGeometry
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

    @Test
    fun cometSeekBarConfig_matchesSpecDefaults() {
        val config = CometSeekBarConfig()
        assertEquals(4.5f, config.idleBarHeight.value, 0.001f)
        assertEquals(6.5f, config.draggingBarHeight.value, 0.001f)
        assertEquals(64f, config.canvasHeight.value, 0.001f)
        assertEquals(180, config.barExpandDurationMs)
        assertEquals(380, config.barShrinkDurationMs)
        assertEquals(170, config.wakeFadeOutDurationMs)
        assertEquals(440, config.wakeFadeInDurationMs)
        assertEquals(35, config.wakeReleaseDelayMs)
        assertEquals(14.3f, config.wakeLengthInBarHeights, 0.001f)
        assertEquals(3.6f, config.wakeMaxWingInBarHeights, 0.001f)
        assertEquals(0.45f, config.wakeTipInsetInHalfBars, 0.001f)
        assertEquals(1.25f, config.wakeTipWidthInHalfBars, 0.001f)
        assertEquals(0.015f, config.wakeOnsetStop, 0.001f)
        assertEquals(0.96f, config.wakePeakOpacity, 0.001f)
        assertEquals(1.75f, config.wakeTailFadeExponent, 0.001f)
        assertEquals(0.32f, config.wakeEdgeInnerStop, 0.001f)
        assertEquals(1.02f, config.wakeEdgeOuterStop, 0.001f)
        assertEquals(0.55f, config.wakeVerticalGaussian, 0.001f)
        assertEquals(0.35f, config.wakeCoreBoost, 0.001f)
        assertEquals(0.48f, config.wakeTipWhiteMix, 0.001f)
        assertEquals(0.18f, config.idleWhiteTipFraction, 0.001f)
        assertEquals(0.08f, config.dragExtraWhiteTipFraction, 0.001f)
        assertEquals(0.45f, config.dragHaloMaxAlpha, 0.001f)
        assertEquals(1.45f, config.dragHaloBlurMultiplier, 0.001f)
        assertEquals(0.26f, config.dragSheenMaxAlpha, 0.001f)
    }

    @Test
    fun cometWakeGeometry_scalesInBarHeightUnitsNotTrackWidth() {
        val config = CometSeekBarConfig()
        val idleH = 10f
        val fullExpected = idleH * 14.3f

        // Case 1: activeW >= fullTrail
        val geom1 = computeCometWakeGeometry(300f, idleH, config)
        assertEquals(fullExpected, geom1.fullTrailPx, 0.001f)
        assertEquals(fullExpected, geom1.trailLenPx, 0.001f)
        assertEquals(idleH * 3.6f, geom1.maxWingHPx, 0.001f)
        assertEquals(idleH * 0.45f, geom1.halfBarPx, 0.001f)

        // Case 2: activeW < fullTrail (e.g. 50f)
        val geom2 = computeCometWakeGeometry(50f, idleH, config)
        assertEquals(fullExpected, geom2.fullTrailPx, 0.001f)
        assertEquals(50f, geom2.trailLenPx, 0.001f)
        assertEquals((idleH * 3.6f) * (50f / fullExpected), geom2.maxWingHPx, 0.001f)

        // Case 3: activeW <= 0f
        val geom3 = computeCometWakeGeometry(-10f, idleH, config)
        assertEquals(0f, geom3.fullTrailPx, 0.001f)
        assertEquals(0f, geom3.trailLenPx, 0.001f)
        assertEquals(0f, geom3.maxWingHPx, 0.001f)
        assertEquals(0f, geom3.halfBarPx, 0.001f)

        // Case 4: idleH <= 0f or NaN
        val geom4 = computeCometWakeGeometry(300f, 0f, config)
        assertEquals(0f, geom4.trailLenPx, 0.001f)
        val geom5 = computeCometWakeGeometry(Float.NaN, idleH, config)
        assertEquals(0f, geom5.trailLenPx, 0.001f)
    }

    @Test
    fun derivePondScrimHsl_clampsSaturationAndHandlesAchromaticAndNegativeHue() {
        // Gray (achromatic, s = 0) clamps up to min saturation 0.20f
        val grayHsl = derivePondScrimHsl(0.5f, 0.5f, 0.5f, 1.05f, 0.095f)
        assertEquals(0.20f, grayHsl[1], 0.001f)

        // Fully saturated red (s = 1.0 * 1.05) clamps down to max saturation 0.86f
        val redHsl = derivePondScrimHsl(1f, 0f, 0f, 1.05f, 0.095f)
        assertEquals(0.86f, redHsl[1], 0.001f)

        // Negative hue wraps cleanly in hslToRgb without producing NaN or out-of-range values
        val (r, g, b) = com.secondjb.prism.ui.screens.player.hslToRgb(-30f, 0.5f, 0.1f)
        assertTrue(r in 0f..1f && g in 0f..1f && b in 0f..1f)
    }

    @Test
    fun findActiveLyricIndex_handlesEmptyBoundsExactAndMidLineTimestamps() {
        val lines = listOf(
            com.secondjb.prism.ui.components.lyrics.LyricLine(timestampMs = 5_000L, text = "Line 1"),
            com.secondjb.prism.ui.components.lyrics.LyricLine(timestampMs = 10_000L, text = "Line 2"),
            com.secondjb.prism.ui.components.lyrics.LyricLine(timestampMs = 10_000L, text = "Line 2b"),
            com.secondjb.prism.ui.components.lyrics.LyricLine(timestampMs = 20_000L, text = "Line 3")
        )

        assertEquals(-1, com.secondjb.prism.ui.components.lyrics.findActiveLyricIndex(emptyList(), 0L))
        assertEquals(0, com.secondjb.prism.ui.components.lyrics.findActiveLyricIndex(lines, 0L))
        assertEquals(0, com.secondjb.prism.ui.components.lyrics.findActiveLyricIndex(lines, 5_000L))
        assertEquals(0, com.secondjb.prism.ui.components.lyrics.findActiveLyricIndex(lines, 9_999L))
        // Duplicate timestamp picks the last matching line (consistent with indexOfLast)
        assertEquals(2, com.secondjb.prism.ui.components.lyrics.findActiveLyricIndex(lines, 10_000L))
        assertEquals(2, com.secondjb.prism.ui.components.lyrics.findActiveLyricIndex(lines, 19_999L))
        assertEquals(3, com.secondjb.prism.ui.components.lyrics.findActiveLyricIndex(lines, 25_000L))
    }

    @Test
    fun computeCenterScrollOffset_returnsHalfPositiveHeight() {
        assertEquals(0, com.secondjb.prism.ui.components.lyrics.computeCenterScrollOffset(-10))
        assertEquals(0, com.secondjb.prism.ui.components.lyrics.computeCenterScrollOffset(0))
        assertEquals(42, com.secondjb.prism.ui.components.lyrics.computeCenterScrollOffset(84))
    }
}

