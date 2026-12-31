package com.secondjb.prism.ui.screens.player

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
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
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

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

private const val POND_REFLECTION_AGSL = """
uniform shader artwork;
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

// 13-tap disc blur at arbitrary progressive radius
half4 sampleProgressiveBlur(float2 fragCoord, float radius) {
    if (radius < 0.35) {
        return artwork.eval(fragCoord);
    }
    half4 acc = artwork.eval(fragCoord) * 0.16;
    float r1 = radius * 0.55;
    float r2 = radius;

    acc += artwork.eval(fragCoord + float2( r1,  0.0)) * 0.10;
    acc += artwork.eval(fragCoord + float2(-r1,  0.0)) * 0.10;
    acc += artwork.eval(fragCoord + float2( 0.0,  r1)) * 0.10;
    acc += artwork.eval(fragCoord + float2( 0.0, -r1)) * 0.10;

    float d2 = r2 * 0.7071;
    acc += artwork.eval(fragCoord + float2( r2,  0.0)) * 0.055;
    acc += artwork.eval(fragCoord + float2(-r2,  0.0)) * 0.055;
    acc += artwork.eval(fragCoord + float2( 0.0,  r2)) * 0.055;
    acc += artwork.eval(fragCoord + float2( 0.0, -r2)) * 0.055;
    acc += artwork.eval(fragCoord + float2( d2,  d2)) * 0.055;
    acc += artwork.eval(fragCoord + float2(-d2,  d2)) * 0.055;
    acc += artwork.eval(fragCoord + float2( d2, -d2)) * 0.055;
    acc += artwork.eval(fragCoord + float2(-d2, -d2)) * 0.055;
    return acc;
}

half4 main(float2 fragCoord) {
    float y = fragCoord.y;
    float radius = 0.0;
    float scrim = 0.0;

    if (y < artTopY + seamFeatherPx) {
        float d = clamp((artTopY + seamFeatherPx - y) / max(1.0, artTopY + seamFeatherPx), 0.0, 1.0);
        radius = maxBlurPx * pow(d, blurPower);
        scrim = topScrimAlpha * pow(d, scrimPower);
    } else if (y > artBottomY - seamFeatherPx) {
        float d = clamp((y - (artBottomY - seamFeatherPx)) / max(1.0, resolution.y - (artBottomY - seamFeatherPx)), 0.0, 1.0);
        radius = (maxBlurPx * bottomBlurMult) * pow(d, blurPower);
        scrim = bottomScrimAlpha * pow(d, scrimPower);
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
    scrimTint: Color = MaterialTheme.colorScheme.primary.toPondScrimTint(
        saturationMultiplier = config.scrimSaturationMultiplier,
        lightness = config.scrimLightness
    ),
    lyricsVisible: Boolean = false
) {
    val lyricsMix by animateFloatAsState(
        targetValue = if (lyricsVisible) 1f else 0f,
        animationSpec = tween(durationMillis = config.lyricsTransitionMs),
        label = "lyricsMix"
    )

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        PondReflectionAgsl(
            artwork = artwork,
            scrimTint = scrimTint,
            config = config,
            lyricsMix = lyricsMix,
            modifier = modifier
        )
    } else {
        PondReflectionFallback(
            artwork = artwork,
            scrimTint = scrimTint,
            lyricsMix = lyricsMix,
            modifier = modifier
        )
    }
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
    val bitmapShader = remember(artwork) {
        BitmapShader(artwork, Shader.TileMode.CLAMP, Shader.TileMode.MIRROR)
    }
    val matrix = remember { Matrix() }

    Canvas(modifier = modifier.fillMaxSize()) {
        val artTopY = size.height * config.artTopFraction
        val artSize = size.width
        val artBottomY = artTopY + artSize

        val scale = artSize / artwork.width.coerceAtLeast(1).toFloat()
        matrix.reset()
        matrix.setScale(scale, scale)
        matrix.postTranslate(0f, artTopY)
        bitmapShader.setLocalMatrix(matrix)

        runtimeShader.setInputShader("artwork", bitmapShader)
        runtimeShader.setFloatUniform("resolution", size.width, size.height)
        runtimeShader.setFloatUniform("artTopY", artTopY)
        runtimeShader.setFloatUniform("artBottomY", artBottomY)
        runtimeShader.setFloatUniform("maxBlurPx", size.width * config.maxBlurWidthFraction)
        runtimeShader.setFloatUniform("bottomBlurMult", config.bottomBlurMultiplier)
        runtimeShader.setFloatUniform("blurPower", config.blurExponent)
        runtimeShader.setFloatUniform("seamFeatherPx", size.width * config.seamFeatherWidthFraction)
        runtimeShader.setFloatUniform("tintColor", scrimTint.red, scrimTint.green, scrimTint.blue, 1f)
        runtimeShader.setFloatUniform("topScrimAlpha", config.topScrimAlpha)
        runtimeShader.setFloatUniform("bottomScrimAlpha", config.bottomScrimAlpha)
        runtimeShader.setFloatUniform("scrimPower", config.scrimExponent)
        runtimeShader.setFloatUniform("lyricsBlurPx", size.width * config.lyricsBlurWidthFraction)
        runtimeShader.setFloatUniform("lyricsScrimAlpha", config.lyricsScrimAlpha)
        runtimeShader.setFloatUniform("lyricsMix", lyricsMix)

        drawRect(brush = ShaderBrush(runtimeShader))
    }
}

@Composable
private fun PondReflectionFallback(
    artwork: Bitmap,
    scrimTint: Color,
    lyricsMix: Float,
    modifier: Modifier = Modifier
) {
    val bmp = remember(artwork) { artwork.asImageBitmap() }
    Box(modifier = modifier.fillMaxSize().background(scrimTint)) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .blur(26.dp)
                .graphicsLayer { alpha = 0.55f }
        )
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxSize()
                .blur((20f * lyricsMix).dp)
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
    }
}
