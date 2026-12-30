package com.secondjb.prism.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Default smooth, rich Prism color stops (Indigo -> Purple -> Pink -> Fuchsia -> Blue -> Violet)
 * identical to Desktop Windows theme stops.
 */
val DefaultPrismGradientStops: List<Color> = listOf(
    Color(0xFF6366F1), // Indigo
    Color(0xFF8B5CF6), // Purple
    Color(0xFFEC4899), // Pink
    Color(0xFFD946EF), // Fuchsia
    Color(0xFF3B82F6), // Blue
    Color(0xFF818CF8)  // Light Indigo
)

/**
 * Calculates 6 harmonic, vivid color stops centered around the active album art palette,
 * mirroring the Windows desktop colorExtractor implementation.
 */
fun computePrismGradientStops(
    primaryColor: Color,
    secondaryColor: Color? = null,
    tertiaryColor: Color? = null
): List<Color> {
    val (h, s, l) = primaryColor.toHsl()
    val normSat = (s * 1.15f).coerceIn(0.55f, 0.88f)
    val normLight = l.coerceIn(0.46f, 0.62f)

    val stop1 = hslToColor(h, normSat, normLight)
    val stop2 = if (secondaryColor != null) {
        val (secH, secS, secL) = secondaryColor.toHsl()
        hslToColor(secH, (secS * 1.1f).coerceIn(0.50f, 0.85f), secL.coerceIn(0.45f, 0.60f))
    } else {
        hslToColor((h + 25f) % 360f, normSat * 0.95f, normLight)
    }
    val stop3 = if (tertiaryColor != null) {
        val (tertH, tertS, tertL) = tertiaryColor.toHsl()
        hslToColor(tertH, (tertS * 1.1f).coerceIn(0.50f, 0.85f), tertL.coerceIn(0.45f, 0.60f))
    } else {
        hslToColor((h - 30f + 360f) % 360f, normSat * 0.90f, (normLight * 1.05f).coerceIn(0f, 1f))
    }
    val stop4 = hslToColor((h + 50f) % 360f, normSat * 0.85f, (normLight * 1.08f).coerceIn(0f, 0.65f))
    val stop5 = hslToColor((h - 45f + 360f) % 360f, normSat * 0.90f, (normLight * 0.92f).coerceAtLeast(0.42f))
    val stop6 = hslToColor((h + 15f) % 360f, (normSat * 1.05f).coerceIn(0f, 0.90f), (normLight * 1.12f).coerceIn(0f, 0.68f))

    return listOf(stop1, stop2, stop3, stop4, stop5, stop6)
}

/**
 * Encapsulates vibrant and dominant swatches extracted from music album art,
 * including dynamic gradient stops for brand headers and logo refraction waves.
 */
data class PrismAlbumPalette(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val dominant: Color,
    val surface: Color,
    val onPrimary: Color,
    val onSurface: Color,
    val gradientStops: List<Color> = computePrismGradientStops(primary, secondary, tertiary)
)

private const val DEFAULT_SEED_ARGB: Int = 0xFF8B5CF6.toInt() // Fallback vibrant Prism purple
private const val DEFAULT_DOMINANT_ARGB: Int = 0xFF6750A4.toInt()

/**
 * Extracts key perceptual swatches from ARGB pixels using Material Color Utilities
 * ([QuantizerCelebi] in CIE LAB space + [Score] HCT hue-window weighting),
 * matching the MaterialKolor pipeline used by Grit.
 *
 * Pure JVM function so unit tests can verify color selection directly on pixel arrays.
 */
fun extractPaletteFromPixels(pixels: IntArray): PrismAlbumPalette {
    val opaquePixels = pixels.filter { (it ushr 24) >= 250 }.toIntArray()
    val quantInput = if (opaquePixels.isNotEmpty()) opaquePixels else pixels

    val quantized: Map<Int, Int> = if (quantInput.isNotEmpty()) {
        QuantizerCelebi.quantize(quantInput, maxColors = 128)
    } else {
        emptyMap()
    }

    val rankedSeeds: List<Int> = if (quantized.isNotEmpty()) {
        Score.score(
            colorsToPopulation = quantized,
            desired = 4,
            fallbackColorArgb = DEFAULT_SEED_ARGB,
            filter = true
        )
    } else {
        listOf(DEFAULT_SEED_ARGB)
    }

    val seedArgb = rankedSeeds.firstOrNull() ?: DEFAULT_SEED_ARGB
    val dominantArgb = quantized.maxByOrNull { it.value }?.key ?: seedArgb

    val seedHct = Hct.fromInt(seedArgb)
    val dominantColor = Color(dominantArgb)

    // Keep source hue intact in perceptual HCT space (avoids RGB/HSL hue drift into green on blue covers)
    val primaryChroma = when {
        seedHct.chroma < 12.0 -> seedHct.chroma // respect near-monochrome covers
        else -> seedHct.chroma.coerceIn(36.0, 88.0)
    }
    val primaryTone = seedHct.tone.coerceIn(42.0, 68.0)
    val primaryColor = Color(Hct.from(seedHct.hue, primaryChroma, primaryTone).toInt())

    // Secondary: same perceptual hue family, calmer chroma
    val secondaryColor = Color(
        Hct.from(
            hue = seedHct.hue,
            chroma = (primaryChroma * 0.45).coerceIn(10.0, 32.0),
            tone = 52.0
        ).toInt()
    )

    // Tertiary: cohesive analogous shift (+28° in HCT) preserving pleasant harmony
    val tertiaryColor = Color(
        Hct.from(
            hue = (seedHct.hue + 28.0) % 360.0,
            chroma = (primaryChroma * 0.72).coerceIn(14.0, 56.0),
            tone = 58.0
        ).toInt()
    )

    val surfaceColor = Color(Hct.from(seedHct.hue, (primaryChroma * 0.18).coerceAtMost(12.0), 10.0).toInt())

    return PrismAlbumPalette(
        primary = primaryColor,
        secondary = secondaryColor,
        tertiary = tertiaryColor,
        dominant = dominantColor,
        surface = surfaceColor,
        onPrimary = primaryColor.contrastContentColor(),
        onSurface = Color.White
    )
}

/**
 * Extracts key perceptual swatches from a [Bitmap] using [extractPaletteFromPixels].
 */
fun extractPaletteFromBitmap(bitmap: Bitmap): PrismAlbumPalette {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) {
        return extractPaletteFromPixels(IntArray(0))
    }
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    return extractPaletteFromPixels(pixels)
}

/**
 * Builds a deeply-tinted Material 3 Expressive ColorScheme from a single ARGB seed color
 * using perceptual HCT tones. All surface roles (`background`, `surface`, `surfaceDim`,
 * `surfaceBright`, `surfaceContainerLowest..Highest`, `surfaceVariant`, `onSurface`,
 * `onSurfaceVariant`, `outline`, `outlineVariant`) are tinted to match the seed hue.
 *
 * When [isDark] and [oledBlack] are both true, `background`, `surface`, and
 * `surfaceContainerLowest` are pure [Color.Black], while elevated containers remain
 * subtly tinted so cards and sheets stay visually distinguishable.
 */
fun buildSeedColorScheme(
    seedArgb: Int,
    isDark: Boolean,
    oledBlack: Boolean = false
): ColorScheme {
    val seedHct = Hct.fromInt(seedArgb)
    val hue = seedHct.hue
    val isMono = seedHct.chroma < 12.0
    val primaryChroma = if (isMono) seedHct.chroma.coerceAtLeast(4.0) else seedHct.chroma.coerceIn(36.0, 88.0)
    val secondaryChroma = if (isMono) 6.0 else (primaryChroma * 0.45).coerceIn(12.0, 32.0)
    val tertiaryHue = (hue + 28.0) % 360.0
    val tertiaryChroma = if (isMono) 8.0 else (primaryChroma * 0.72).coerceIn(16.0, 56.0)
    // Richly tinted neutral chroma for PixelPlayer-style sapphire/rose/emerald surfaces
    val neutralChroma = if (isMono) 2.0 else (primaryChroma * 0.24).coerceIn(8.0, 18.0)
    val neutralVariantChroma = if (isMono) 3.0 else (primaryChroma * 0.30).coerceIn(10.0, 22.0)

    return if (isDark) {
        val primary = Color(Hct.from(hue, primaryChroma, 80.0).toInt())
        val onPrimary = Color(Hct.from(hue, primaryChroma, 20.0).toInt())
        val primaryContainer = Color(Hct.from(hue, (primaryChroma * 0.85).coerceAtLeast(8.0), 30.0).toInt())
        val onPrimaryContainer = Color(Hct.from(hue, (primaryChroma * 0.65).coerceAtLeast(8.0), 92.0).toInt())

        val secondary = Color(Hct.from(hue, secondaryChroma, 80.0).toInt())
        val onSecondary = Color(Hct.from(hue, secondaryChroma, 20.0).toInt())
        val secondaryContainer = Color(Hct.from(hue, secondaryChroma, 30.0).toInt())
        val onSecondaryContainer = Color(Hct.from(hue, secondaryChroma, 90.0).toInt())

        val tertiary = Color(Hct.from(tertiaryHue, tertiaryChroma, 80.0).toInt())
        val onTertiary = Color(Hct.from(tertiaryHue, tertiaryChroma, 20.0).toInt())
        val tertiaryContainer = Color(Hct.from(tertiaryHue, tertiaryChroma, 30.0).toInt())
        val onTertiaryContainer = Color(Hct.from(tertiaryHue, tertiaryChroma, 90.0).toInt())

        val tintedBg = Color(Hct.from(hue, neutralChroma, 6.5).toInt())
        val background = if (oledBlack) Color.Black else tintedBg
        val surface = if (oledBlack) Color.Black else tintedBg
        val surfaceDim = if (oledBlack) Color.Black else Color(Hct.from(hue, neutralChroma, 5.5).toInt())
        val surfaceBright = Color(Hct.from(hue, neutralChroma, if (oledBlack) 18.0 else 24.0).toInt())
        val surfaceContainerLowest = if (oledBlack) Color.Black else Color(Hct.from(hue, neutralChroma, 4.0).toInt())
        val surfaceContainerLow = Color(Hct.from(hue, neutralChroma, if (oledBlack) 7.0 else 10.5).toInt())
        val surfaceContainer = Color(Hct.from(hue, neutralChroma, if (oledBlack) 10.0 else 13.5).toInt())
        val surfaceContainerHigh = Color(Hct.from(hue, neutralChroma, if (oledBlack) 14.0 else 17.5).toInt())
        val surfaceContainerHighest = Color(Hct.from(hue, neutralChroma, if (oledBlack) 18.0 else 22.0).toInt())
        val surfaceVariant = Color(Hct.from(hue, neutralVariantChroma, 28.0).toInt())
        val onSurface = Color(Hct.from(hue, (neutralChroma * 0.45).coerceAtMost(8.0), 92.0).toInt())
        val onSurfaceVariant = Color(Hct.from(hue, (neutralVariantChroma * 0.7).coerceAtMost(14.0), 80.0).toInt())
        val outline = Color(Hct.from(hue, (neutralVariantChroma * 0.6).coerceAtMost(12.0), 58.0).toInt())
        val outlineVariant = Color(Hct.from(hue, (neutralVariantChroma * 0.6).coerceAtMost(12.0), 28.0).toInt())

        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = onTertiary,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            background = background,
            onBackground = onSurface,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurfaceVariant,
            surfaceDim = surfaceDim,
            surfaceBright = surfaceBright,
            surfaceContainerLowest = surfaceContainerLowest,
            surfaceContainerLow = surfaceContainerLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,
            outline = outline,
            outlineVariant = outlineVariant,
            error = primary,
            onError = onPrimary,
            errorContainer = primaryContainer,
            onErrorContainer = onPrimaryContainer
        )
    } else {
        val primary = Color(Hct.from(hue, primaryChroma.coerceAtLeast(if (isMono) 4.0 else 40.0), 40.0).toInt())
        val onPrimary = Color(Hct.from(hue, primaryChroma, 100.0).toInt())
        val primaryContainer = Color(Hct.from(hue, (primaryChroma * 0.85).coerceAtLeast(8.0), 90.0).toInt())
        val onPrimaryContainer = Color(Hct.from(hue, (primaryChroma * 0.85).coerceAtLeast(8.0), 12.0).toInt())

        val secondary = Color(Hct.from(hue, secondaryChroma, 40.0).toInt())
        val onSecondary = Color(Hct.from(hue, secondaryChroma, 100.0).toInt())
        val secondaryContainer = Color(Hct.from(hue, secondaryChroma, 90.0).toInt())
        val onSecondaryContainer = Color(Hct.from(hue, secondaryChroma, 12.0).toInt())

        val tertiary = Color(Hct.from(tertiaryHue, tertiaryChroma, 40.0).toInt())
        val onTertiary = Color(Hct.from(tertiaryHue, tertiaryChroma, 100.0).toInt())
        val tertiaryContainer = Color(Hct.from(tertiaryHue, tertiaryChroma, 90.0).toInt())
        val onTertiaryContainer = Color(Hct.from(tertiaryHue, tertiaryChroma, 12.0).toInt())

        val tintedLightBg = Color(Hct.from(hue, neutralChroma, 97.5).toInt())
        val onSurface = Color(Hct.from(hue, (neutralChroma * 0.6).coerceAtMost(10.0), 12.0).toInt())
        val onSurfaceVariant = Color(Hct.from(hue, (neutralVariantChroma * 0.7).coerceAtMost(14.0), 30.0).toInt())

        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = onTertiary,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            background = tintedLightBg,
            onBackground = onSurface,
            surface = tintedLightBg,
            onSurface = onSurface,
            surfaceVariant = Color(Hct.from(hue, neutralVariantChroma, 90.0).toInt()),
            onSurfaceVariant = onSurfaceVariant,
            surfaceDim = Color(Hct.from(hue, neutralChroma, 87.5).toInt()),
            surfaceBright = Color(Hct.from(hue, neutralChroma, 98.5).toInt()),
            surfaceContainerLowest = Color(Hct.from(hue, (neutralChroma * 0.5).coerceAtMost(6.0), 99.5).toInt()),
            surfaceContainerLow = Color(Hct.from(hue, neutralChroma, 96.0).toInt()),
            surfaceContainer = Color(Hct.from(hue, neutralChroma, 93.5).toInt()),
            surfaceContainerHigh = Color(Hct.from(hue, neutralChroma, 91.0).toInt()),
            surfaceContainerHighest = Color(Hct.from(hue, neutralChroma, 88.5).toInt()),
            outline = Color(Hct.from(hue, (neutralVariantChroma * 0.6).coerceAtMost(12.0), 48.0).toInt()),
            outlineVariant = Color(Hct.from(hue, (neutralVariantChroma * 0.6).coerceAtMost(12.0), 80.0).toInt()),
            error = primary,
            onError = onPrimary,
            errorContainer = primaryContainer,
            onErrorContainer = onPrimaryContainer
        )
    }
}

/**
 * Builds a harmonious, deeply-tinted Material 3 ColorScheme from album art swatches
 * using perceptual HCT tones.
 */
fun buildDynamicColorScheme(
    palette: PrismAlbumPalette,
    isDark: Boolean,
    oledBlack: Boolean = false
): ColorScheme {
    return buildSeedColorScheme(
        seedArgb = palette.primary.toArgb(),
        isDark = isDark,
        oledBlack = oledBlack
    )
}

/**
 * Smoothly animates every token in a ColorScheme with a 350ms tween.
 */
@Composable
fun animateColorScheme(target: ColorScheme): ColorScheme {
    val duration = 350
    val primary by animateColorAsState(target.primary, tween(duration), label = "primary")
    val onPrimary by animateColorAsState(target.onPrimary, tween(duration), label = "onPrimary")
    val primaryContainer by animateColorAsState(target.primaryContainer, tween(duration), label = "primaryContainer")
    val onPrimaryContainer by animateColorAsState(target.onPrimaryContainer, tween(duration), label = "onPrimaryContainer")
    val secondary by animateColorAsState(target.secondary, tween(duration), label = "secondary")
    val onSecondary by animateColorAsState(target.onSecondary, tween(duration), label = "onSecondary")
    val secondaryContainer by animateColorAsState(target.secondaryContainer, tween(duration), label = "secondaryContainer")
    val onSecondaryContainer by animateColorAsState(target.onSecondaryContainer, tween(duration), label = "onSecondaryContainer")
    val tertiary by animateColorAsState(target.tertiary, tween(duration), label = "tertiary")
    val onTertiary by animateColorAsState(target.onTertiary, tween(duration), label = "onTertiary")
    val background by animateColorAsState(target.background, tween(duration), label = "background")
    val onBackground by animateColorAsState(target.onBackground, tween(duration), label = "onBackground")
    val surface by animateColorAsState(target.surface, tween(duration), label = "surface")
    val onSurface by animateColorAsState(target.onSurface, tween(duration), label = "onSurface")
    val surfaceVariant by animateColorAsState(target.surfaceVariant, tween(duration), label = "surfaceVariant")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, tween(duration), label = "onSurfaceVariant")
    val error by animateColorAsState(target.error, tween(duration), label = "error")
    val onError by animateColorAsState(target.onError, tween(duration), label = "onError")
    val errorContainer by animateColorAsState(target.errorContainer, tween(duration), label = "errorContainer")
    val onErrorContainer by animateColorAsState(target.onErrorContainer, tween(duration), label = "onErrorContainer")

    return target.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer
    )
}

/**
 * Smoothly animates the 6 harmonic Prism color stops with a 350ms tween
 * to seamlessly transition brand text and logo refraction when album art changes.
 */
@Composable
fun rememberAnimatedPrismGradient(
    palette: PrismAlbumPalette? = LocalPrismPalette.current
): List<Color> {
    val targetStops = palette?.gradientStops?.takeIf { it.size == 6 } ?: DefaultPrismGradientStops
    val duration = 350
    val c0 by animateColorAsState(targetStops[0], tween(duration), label = "grad0")
    val c1 by animateColorAsState(targetStops[1], tween(duration), label = "grad1")
    val c2 by animateColorAsState(targetStops[2], tween(duration), label = "grad2")
    val c3 by animateColorAsState(targetStops[3], tween(duration), label = "grad3")
    val c4 by animateColorAsState(targetStops[4], tween(duration), label = "grad4")
    val c5 by animateColorAsState(targetStops[5], tween(duration), label = "grad5")

    return remember(c0, c1, c2, c3, c4, c5) {
        listOf(c0, c1, c2, c3, c4, c5)
    }
}

private val paletteCache = LruCache<String, PrismAlbumPalette>(64)
private const val PALETTE_PREFS_NAME = "prism_palette_cache"
private const val PALETTE_CACHE_VERSION_KEY = "__cache_version__"
private const val PALETTE_CACHE_VERSION = 2
private const val LAST_PALETTE_KEY = "__last_active_palette__"

private fun encodePalette(p: PrismAlbumPalette): String =
    "${p.primary.toArgb()},${p.secondary.toArgb()},${p.tertiary.toArgb()},${p.dominant.toArgb()},${p.surface.toArgb()},${p.onPrimary.toArgb()},${p.onSurface.toArgb()}"

private fun decodePalette(raw: String?): PrismAlbumPalette? {
    if (raw.isNullOrBlank()) return null
    val parts = raw.split(',')
    if (parts.size != 7) return null
    return try {
        val primary = Color(parts[0].toInt())
        val secondary = Color(parts[1].toInt())
        val tertiary = Color(parts[2].toInt())
        PrismAlbumPalette(
            primary = primary,
            secondary = secondary,
            tertiary = tertiary,
            dominant = Color(parts[3].toInt()),
            surface = Color(parts[4].toInt()),
            onPrimary = Color(parts[5].toInt()),
            onSurface = Color(parts[6].toInt())
        )
    } catch (_: Exception) {
        null
    }
}

private fun loadPersistedPalette(context: Context, key: String?, allowLastFallback: Boolean = false): PrismAlbumPalette? {
    return try {
        val prefs = context.applicationContext.getSharedPreferences(PALETTE_PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getInt(PALETTE_CACHE_VERSION_KEY, 0) != PALETTE_CACHE_VERSION) {
            // Invalidate stale palettes generated by the legacy RGB median-cut extractor
            paletteCache.evictAll()
            prefs.edit().clear().putInt(PALETTE_CACHE_VERSION_KEY, PALETTE_CACHE_VERSION).apply()
            return null
        }
        val exactRaw = key?.let { prefs.getString(it, null) }
        if (exactRaw != null) {
            return decodePalette(exactRaw)?.also { decoded ->
                if (key != null) paletteCache.put(key, decoded)
            }
        }
        if (allowLastFallback) {
            decodePalette(prefs.getString(LAST_PALETTE_KEY, null))
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }
}

private fun savePersistedPalette(context: Context, key: String, palette: PrismAlbumPalette) {
    try {
        val prefs = context.applicationContext.getSharedPreferences(PALETTE_PREFS_NAME, Context.MODE_PRIVATE)
        val encoded = encodePalette(palette)
        val editor = prefs.edit()
        if (prefs.getInt(PALETTE_CACHE_VERSION_KEY, 0) != PALETTE_CACHE_VERSION || prefs.all.size > 180) {
            editor.clear()
        }
        editor.putInt(PALETTE_CACHE_VERSION_KEY, PALETTE_CACHE_VERSION)
        editor.putString(key, encoded)
        editor.putString(LAST_PALETTE_KEY, encoded)
        editor.apply()
    } catch (_: Exception) {
        // Ignore preference write failures
    }
}

/**
 * Composable hook to asynchronously load artwork and extract its perceptual palette via Coil and
 * Material Color Utilities ([QuantizerCelebi] + [Score] + HCT).
 * Checks both in-memory LruCache and versioned disk SharedPreferences so cold starts apply the theme on frame 1.
 */
@Composable
fun rememberAlbumPalette(artworkData: Any?): PrismAlbumPalette? {
    val context = LocalContext.current
    val cacheKey = artworkData?.toString()

    // Initialize synchronously from memory cache, exact disk cache, or last active palette on frame 1
    var palette by remember {
        mutableStateOf<PrismAlbumPalette?>(
            (cacheKey?.let { paletteCache.get(it) })
                ?: loadPersistedPalette(context, cacheKey, allowLastFallback = true)
        )
    }

    LaunchedEffect(artworkData) {
        if (artworkData == null) {
            return@LaunchedEffect
        }

        val key = artworkData.toString()
        val cached = paletteCache.get(key)
            ?: withContext(Dispatchers.IO) { loadPersistedPalette(context, key, allowLastFallback = false) }
        if (cached != null) {
            palette = cached
            return@LaunchedEffect
        }

        withContext(Dispatchers.IO) {
            try {
                val imageLoader = context.imageLoader
                val request = ImageRequest.Builder(context)
                    .data(artworkData)
                    .allowHardware(false) // required to access pixel buffer for Palette
                    .size(64) // downscale to 64px for instantaneous palette generation
                    .build()

                val result = imageLoader.execute(request)
                if (result is SuccessResult) {
                    val bitmap = result.drawable.toBitmap(64, 64)
                    val extracted = extractPaletteFromBitmap(bitmap)
                    paletteCache.put(key, extracted)
                    savePersistedPalette(context, key, extracted)
                    withContext(Dispatchers.Main) {
                        palette = extracted
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep previous palette on error
            }
        }
    }

    return palette
}
