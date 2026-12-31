package com.secondjb.prism.ui.screens.player

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class PondReflectionConfig(
    val artTopFraction: Float = 0.20f,
    val maxBlurWidthFraction: Float = 0.034f,
    val bottomBlurMultiplier: Float = 1.06f,
    val blurExponent: Float = 1.15f,
    val seamFeatherWidthFraction: Float = 0.030f,
    val topScrimAlpha: Float = 0.50f,
    val bottomScrimAlpha: Float = 0.56f,
    val scrimExponent: Float = 0.85f,
    val lyricsBlurWidthFraction: Float = 0.052f,
    val lyricsScrimAlpha: Float = 0.46f,
    val lyricsTransitionMs: Int = 380,
    val scrimSaturationMultiplier: Float = 1.05f,
    val scrimLightness: Float = 0.095f
)

private fun createBlurredPondBitmap(source: Bitmap, targetSize: Int = 96, radius: Int = 5): Bitmap {
    val srcBmp = if (source.config == Bitmap.Config.ARGB_8888) source else source.copy(Bitmap.Config.ARGB_8888, true)
    val scaled = Bitmap.createScaledBitmap(srcBmp, targetSize, targetSize, true)
    val mutableScaled = if (scaled.isMutable) scaled else scaled.copy(Bitmap.Config.ARGB_8888, true)

    val w = targetSize
    val h = targetSize
    val pixels = IntArray(w * h)
    mutableScaled.getPixels(pixels, 0, w, 0, 0, w, h)

    var r = IntArray(w * h)
    var g = IntArray(w * h)
    var b = IntArray(w * h)
    var a = IntArray(w * h)

    for (i in pixels.indices) {
        val p = pixels[i]
        a[i] = (p ushr 24) and 0xFF
        r[i] = (p ushr 16) and 0xFF
        g[i] = (p ushr 8) and 0xFF
        b[i] = p and 0xFF
    }

    val tempR = IntArray(w * h)
    val tempG = IntArray(w * h)
    val tempB = IntArray(w * h)
    val tempA = IntArray(w * h)
    val destR = IntArray(w * h)
    val destG = IntArray(w * h)
    val destB = IntArray(w * h)
    val destA = IntArray(w * h)

    val rad = radius.coerceAtLeast(1)
    val div = rad * 2 + 1

    repeat(3) {
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var sumR = 0
                var sumG = 0
                var sumB = 0
                var sumA = 0
                for (dx in -rad..rad) {
                    val nx = (x + dx).coerceIn(0, w - 1)
                    val idx = row + nx
                    sumR += r[idx]
                    sumG += g[idx]
                    sumB += b[idx]
                    sumA += a[idx]
                }
                val destIdx = row + x
                tempR[destIdx] = sumR / div
                tempG[destIdx] = sumG / div
                tempB[destIdx] = sumB / div
                tempA[destIdx] = sumA / div
            }
        }

        for (x in 0 until w) {
            for (y in 0 until h) {
                var sumR = 0
                var sumG = 0
                var sumB = 0
                var sumA = 0
                for (dy in -rad..rad) {
                    val ny = (y + dy).coerceIn(0, h - 1)
                    val idx = ny * w + x
                    sumR += tempR[idx]
                    sumG += tempG[idx]
                    sumB += tempB[idx]
                    sumA += tempA[idx]
                }
                val destIdx = y * w + x
                destR[destIdx] = sumR / div
                destG[destIdx] = sumG / div
                destB[destIdx] = sumB / div
                destA[destIdx] = sumA / div
            }
        }

        r = destR
        g = destG
        b = destB
        a = destA
    }

    val outPixels = IntArray(w * h)
    for (i in 0 until w * h) {
        outPixels[i] = (a[i] shl 24) or (r[i] shl 16) or (g[i] shl 8) or b[i]
    }

    val blurredBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    blurredBmp.setPixels(outPixels, 0, w, 0, 0, w, h)
    return blurredBmp
}

private const val POND_REFLECTION_AGSL = """
uniform shader artwork;
uniform shader blurredArtwork;
uniform float2 resolution;
uniform float artTopY;
uniform float artBottomY;
uniform float maxBlurPx;
uniform float bottomBlurMult;
uniform float blurPower;
uniform float seamFeatherPx;
uniform float4 tintColor;
uniform float topScrimAlpha;
uniform float bottomScrimAlpha;
uniform float scrimPower;
uniform float lyricsBlurPx;
uniform float lyricsScrimAlpha;
uniform float lyricsMix;

// Mirror Y strictly around [artTopY, artBottomY] so both 1:1 and non-square covers
// reflect cleanly at the exact top/bottom seams with zero unblurred interior duplicate.
float2 mirrorCoord(float2 coord) {
    float span = max(1.0, artBottomY - artTopY);
    float relY = (coord.y - artTopY) / span;
    float period = mod(relY, 2.0);
    if (period < 0.0) {
        period += 2.0;
    }
    float mirrored = period <= 1.0 ? period : (2.0 - period);
    return float2(coord.x, artTopY + mirrored * span);
}

// Smooth 2-fetch blend using pre-blurred artwork shader
half4 sampleProgressiveBlur(float2 fragCoord, float radius) {
    float2 mc = mirrorCoord(fragCoord);
    half4 sharp = artwork.eval(mc);
    if (radius < 0.35) {
        return sharp;
    }
    float blurAmt = clamp(radius / max(1.0, maxBlurPx), 0.0, 1.0);
    half4 soft = blurredArtwork.eval(mc);
    return mix(sharp, soft, half(blurAmt));
}

half4 main(float2 fragCoord) {
    float y = fragCoord.y;
    float radius = 0.0;
    float scrim = 0.0;

    if (y < artTopY + seamFeatherPx) {
        float d = clamp((artTopY + seamFeatherPx - y) / max(1.0, artTopY + seamFeatherPx), 0.0, 1.0);
        if (d > 0.0) {
            radius = maxBlurPx * pow(max(d, 0.0001), blurPower);
            scrim = topScrimAlpha * pow(max(d, 0.0001), scrimPower);
        }
    } else if (y > artBottomY - seamFeatherPx) {
        float denom = max(seamFeatherPx, resolution.y - (artBottomY - seamFeatherPx));
        float d = clamp((y - (artBottomY - seamFeatherPx)) / max(1.0, denom), 0.0, 1.0);
        if (d > 0.0) {
            radius = (maxBlurPx * bottomBlurMult) * pow(max(d, 0.0001), blurPower);
            scrim = bottomScrimAlpha * pow(max(d, 0.0001), scrimPower);
        }
    }

    // Smoothly deepen blur + scrim when live lyrics overlay is active
    radius = mix(radius, max(radius, lyricsBlurPx), lyricsMix);

    half3 rgb = sampleProgressiveBlur(fragCoord, radius).rgb;

    // ColorOS 17 SrcOver vertical gradient of the album's M3 dark seed color
    rgb = mix(rgb, half3(tintColor.rgb), half(scrim));
    rgb = mix(rgb, half3(tintColor.rgb), half(lyricsScrimAlpha * lyricsMix));
    return half4(rgb, 1.0);
}
"""

internal fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    var h = 0f
    var s = 0f
    val l = (max + min) / 2f

    if (max != min) {
        val d = max - min
        s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
        h = when (max) {
            r -> (g - b) / d + (if (g < b) 6f else 0f)
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        }
        h /= 6f
    }
    return floatArrayOf(h * 360f, s, l)
}

internal fun hslToRgb(h: Float, s: Float, l: Float): Triple<Float, Float, Float> {
    val hue = (((h % 360f) + 360f) % 360f) / 360f
    if (s == 0f) {
        val clampedL = l.coerceIn(0f, 1f)
        return Triple(clampedL, clampedL, clampedL)
    }
    val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
    val p = 2f * l - q
    val r = hueToRgb(p, q, hue + 1f / 3f).coerceIn(0f, 1f)
    val g = hueToRgb(p, q, hue).coerceIn(0f, 1f)
    val b = hueToRgb(p, q, hue - 1f / 3f).coerceIn(0f, 1f)
    return Triple(r, g, b)
}

private fun hueToRgb(p: Float, q: Float, t: Float): Float {
    var tc = t
    if (tc < 0f) tc += 1f
    if (tc > 1f) tc -= 1f
    if (tc < 1f / 6f) return p + (q - p) * 6f * tc
    if (tc < 1f / 2f) return q
    if (tc < 2f / 3f) return p + (q - p) * (2f / 3f - tc) * 6f
    return p
}

internal fun derivePondScrimHsl(
    red: Float,
    green: Float,
    blue: Float,
    saturationMultiplier: Float = 1.05f,
    lightness: Float = 0.095f
): FloatArray {
    val hsl = rgbToHsl(red, green, blue)
    hsl[1] = (hsl[1] * saturationMultiplier).coerceIn(0.20f, 0.86f)
    hsl[2] = lightness.coerceIn(0.04f, 0.25f)
    return hsl
}

/**
 * Derives ColorOS 17's deep pond scrim color directly from your M3 Expressive
 * dynamic accent.
 */
fun Color.toPondScrimTint(
    saturationMultiplier: Float = 1.05f,
    lightness: Float = 0.095f
): Color {
    val hsl = derivePondScrimHsl(this.red, this.green, this.blue, saturationMultiplier, lightness)
    val (r, g, b) = hslToRgb(hsl[0], hsl[1], hsl[2])
    return Color(r, g, b, 1f)
}

@Composable
fun PondReflectionBackground(
    artwork: Bitmap,
    modifier: Modifier = Modifier,
    config: PondReflectionConfig = PondReflectionConfig(),
    scrimTint: Color = Color.Unspecified,
    lyricsVisible: Boolean = false
) {
    val resolvedScrimTint = if (scrimTint != Color.Unspecified) {
        scrimTint
    } else {
        val primary = MaterialTheme.colorScheme.primary
        remember(primary, config.scrimSaturationMultiplier, config.scrimLightness) {
            primary.toPondScrimTint(
                saturationMultiplier = config.scrimSaturationMultiplier,
                lightness = config.scrimLightness
            )
        }
    }

    if (artwork.isRecycled || artwork.width <= 0 || artwork.height <= 0) {
        Box(modifier = modifier.fillMaxSize().background(resolvedScrimTint))
        return
    }

    val lyricsMix by animateFloatAsState(
        targetValue = if (lyricsVisible) 1f else 0f,
        animationSpec = tween(durationMillis = config.lyricsTransitionMs),
        label = "lyricsMix"
    )

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        PondReflectionAgsl(
            artwork = artwork,
            scrimTint = resolvedScrimTint,
            config = config,
            lyricsMix = lyricsMix,
            modifier = modifier
        )
    } else {
        PondReflectionFallback(
            artwork = artwork,
            scrimTint = resolvedScrimTint,
            config = config,
            lyricsMix = lyricsMix,
            modifier = modifier
        )
    }
}

private class PondAgslCache {
    var lastArtwork: Bitmap? = null
    var lastBlurredArtwork: Bitmap? = null
    var lastWidth: Float = -1f
    var lastHeight: Float = -1f
    var lastConfig: PondReflectionConfig? = null
    var lastScrimTint: Color = Color.Unspecified
    var lastLyricsMix: Float = -1f
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun PondReflectionAgsl(
    artwork: Bitmap,
    scrimTint: Color,
    config: PondReflectionConfig,
    lyricsMix: Float,
    modifier: Modifier = Modifier
) {
    val runtimeShader = remember { RuntimeShader(POND_REFLECTION_AGSL) }
    val nativePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val bitmapShader = remember(artwork) {
        BitmapShader(artwork, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    val matrix = remember { Matrix() }

    val blurredArtwork by produceState<Bitmap?>(initialValue = null, key1 = artwork) {
        value = withContext(Dispatchers.Default) {
            if (artwork.isRecycled || artwork.width <= 0 || artwork.height <= 0) null
            else createBlurredPondBitmap(artwork)
        }
    }
    val effectiveBlurred = blurredArtwork ?: artwork
    val blurredBitmapShader = remember(effectiveBlurred) {
        BitmapShader(effectiveBlurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    val blurredMatrix = remember { Matrix() }
    val cache = remember { PondAgslCache() }

    Canvas(modifier = modifier.fillMaxSize()) {
        if (size.width <= 0f || size.height <= 0f || artwork.isRecycled) return@Canvas

        var dirty = false
        val geometryChanged = cache.lastArtwork !== artwork ||
            cache.lastBlurredArtwork !== effectiveBlurred ||
            cache.lastWidth != size.width ||
            cache.lastHeight != size.height ||
            cache.lastConfig != config

        if (geometryChanged) {
            val artTopY = size.height * config.artTopFraction
            val artSize = size.width
            val artBottomY = artTopY + artSize

            // Center-crop non-square covers into the exact 1:1 square slot;
            // for 1:1 covers this is identical to scale = artSize / artwork.width with dx = 0, dy = 0.
            val bmpW = artwork.width.coerceAtLeast(1).toFloat()
            val bmpH = artwork.height.coerceAtLeast(1).toFloat()
            val scale = maxOf(artSize / bmpW, artSize / bmpH)
            val dx = (artSize - bmpW * scale) * 0.5f
            val dy = (artSize - bmpH * scale) * 0.5f

            matrix.reset()
            matrix.setScale(scale, scale)
            matrix.postTranslate(dx, artTopY + dy)
            bitmapShader.setLocalMatrix(matrix)

            val blurBmpW = effectiveBlurred.width.coerceAtLeast(1).toFloat()
            val blurBmpH = effectiveBlurred.height.coerceAtLeast(1).toFloat()
            val blurScale = maxOf(artSize / blurBmpW, artSize / blurBmpH)
            val blurDx = (artSize - blurBmpW * blurScale) * 0.5f
            val blurDy = (artSize - blurBmpH * blurScale) * 0.5f

            blurredMatrix.reset()
            blurredMatrix.setScale(blurScale, blurScale)
            blurredMatrix.postTranslate(blurDx, artTopY + blurDy)
            blurredBitmapShader.setLocalMatrix(blurredMatrix)

            runtimeShader.setInputShader("artwork", bitmapShader)
            runtimeShader.setInputShader("blurredArtwork", blurredBitmapShader)
            runtimeShader.setFloatUniform("resolution", size.width, size.height)
            runtimeShader.setFloatUniform("artTopY", artTopY)
            runtimeShader.setFloatUniform("artBottomY", artBottomY)
            runtimeShader.setFloatUniform("maxBlurPx", size.width * config.maxBlurWidthFraction)
            runtimeShader.setFloatUniform("bottomBlurMult", config.bottomBlurMultiplier)
            runtimeShader.setFloatUniform("blurPower", config.blurExponent)
            runtimeShader.setFloatUniform("seamFeatherPx", size.width * config.seamFeatherWidthFraction)
            runtimeShader.setFloatUniform("topScrimAlpha", config.topScrimAlpha)
            runtimeShader.setFloatUniform("bottomScrimAlpha", config.bottomScrimAlpha)
            runtimeShader.setFloatUniform("scrimPower", config.scrimExponent)
            runtimeShader.setFloatUniform("lyricsBlurPx", size.width * config.lyricsBlurWidthFraction)
            runtimeShader.setFloatUniform("lyricsScrimAlpha", config.lyricsScrimAlpha)

            cache.lastArtwork = artwork
            cache.lastBlurredArtwork = effectiveBlurred
            cache.lastWidth = size.width
            cache.lastHeight = size.height
            cache.lastConfig = config
            dirty = true
        }

        if (cache.lastScrimTint != scrimTint) {
            runtimeShader.setFloatUniform("tintColor", scrimTint.red, scrimTint.green, scrimTint.blue, 1f)
            cache.lastScrimTint = scrimTint
            dirty = true
        }

        if (cache.lastLyricsMix != lyricsMix) {
            runtimeShader.setFloatUniform("lyricsMix", lyricsMix)
            cache.lastLyricsMix = lyricsMix
            dirty = true
        }

        if (dirty || nativePaint.shader !== runtimeShader) {
            // Re-assign shader explicitly so Android Paint rebinds updated RuntimeShader uniforms on API 33+.
            nativePaint.shader = runtimeShader
        }

        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, nativePaint)
        }
    }
}

@Composable
private fun PondReflectionFallback(
    artwork: Bitmap,
    scrimTint: Color,
    config: PondReflectionConfig,
    lyricsMix: Float,
    modifier: Modifier = Modifier
) {
    val bmp = remember(artwork) { artwork.asImageBitmap() }
    val supportsRenderBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    Box(modifier = modifier.fillMaxSize().background(scrimTint)) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .then(if (supportsRenderBlur) Modifier.blur(26.dp) else Modifier)
                .graphicsLayer { alpha = if (supportsRenderBlur) 0.55f else 0.35f }
        )
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxSize()
                .then(if (supportsRenderBlur && lyricsMix > 0.01f) Modifier.blur((20f * lyricsMix).dp) else Modifier)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.20f to Color.Black,
                            0.65f to Color.Black,
                            0.85f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        )
        // Top/bottom Tone-10 vertical scrim + lyrics darkening scrim across all API < 33 versions
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to scrimTint.copy(alpha = config.topScrimAlpha),
                        0.22f to Color.Transparent,
                        0.66f to Color.Transparent,
                        1.0f to scrimTint.copy(alpha = config.bottomScrimAlpha)
                    )
                )
        )
        if (lyricsMix > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimTint.copy(alpha = (config.lyricsScrimAlpha * lyricsMix).coerceIn(0f, 1f)))
            )
        }
    }
}
