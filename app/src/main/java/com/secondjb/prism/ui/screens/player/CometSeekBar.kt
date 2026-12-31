package com.secondjb.prism.ui.screens.player

import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

@Immutable
data class CometSeekBarConfig(
    // Pill geometry & touch/canvas bounds
    val idleBarHeight: Dp = 4.5.dp,
    val draggingBarHeight: Dp = 6.5.dp,
    val canvasHeight: Dp = 64.dp,

    // Animation timings
    val barExpandDurationMs: Int = 180,
    val barShrinkDurationMs: Int = 380,
    val wakeFadeOutDurationMs: Int = 170,
    val wakeFadeInDurationMs: Int = 440,
    val wakeReleaseDelayMs: Int = 35,

    // V-cone water-wake geometry (in idleBarHeight / dp units for mobile & desktop parity)
    val wakeLengthInBarHeights: Float = 14.3f,
    val wakeMaxWingInBarHeights: Float = 3.6f,
    val wakeTipInsetInHalfBars: Float = 0.45f,
    val wakeTipWidthInHalfBars: Float = 1.25f,
    val wakeOnsetStop: Float = 0.015f,

    // V-cone falloff & color
    val wakePeakOpacity: Float = 0.96f,
    val wakeTailFadeExponent: Float = 1.75f,
    val wakeEdgeInnerStop: Float = 0.32f,
    val wakeEdgeOuterStop: Float = 1.02f,
    val wakeVerticalGaussian: Float = 0.55f,
    val wakeCoreBoost: Float = 0.35f,
    val wakeTipWhiteMix: Float = 0.48f,

    // Active pill white tip & luminous drag styling
    val idleWhiteTipFraction: Float = 0.18f,
    val dragExtraWhiteTipFraction: Float = 0.08f,
    val dragHaloMaxAlpha: Float = 0.45f,
    val dragHaloBlurMultiplier: Float = 1.45f,
    val dragSheenMaxAlpha: Float = 0.26f
)

internal data class CometWakeGeometry(
    val fullTrailPx: Float,
    val trailLenPx: Float,
    val maxWingHPx: Float,
    val halfBarPx: Float
)

internal fun computeCometWakeGeometry(
    activeW: Float,
    idleH: Float,
    config: CometSeekBarConfig = CometSeekBarConfig()
): CometWakeGeometry {
    if (activeW <= 0f || idleH <= 0f || activeW.isNaN() || idleH.isNaN()) {
        return CometWakeGeometry(0f, 0f, 0f, 0f)
    }
    val fullTrail = idleH * config.wakeLengthInBarHeights
    val trailLen = activeW.coerceAtMost(fullTrail)
    val maxWing = (idleH * config.wakeMaxWingInBarHeights) * (trailLen / fullTrail.coerceAtLeast(1f))
    val halfBar = idleH * 0.45f
    return CometWakeGeometry(
        fullTrailPx = fullTrail,
        trailLenPx = trailLen,
        maxWingHPx = maxWing,
        halfBarPx = halfBar
    )
}

// Straight-line V-cone water-wake AGSL shader (API 33+)
private const val VCONE_WAKE_AGSL = """
uniform float tipX;
uniform float centerY;
uniform float trailLen;
uniform float halfBar;
uniform float tipInsetMult;
uniform float tipWidthMult;
uniform float onsetStop;
uniform float maxWingH;
uniform float intensity;
uniform float tailFadeExp;
uniform float edgeInner;
uniform float edgeOuter;
uniform float vertGauss;
uniform float coreBoost;
uniform float tipWhiteMix;
uniform float4 accentColor;

half4 main(float2 fragCoord) {
    float dx = (tipX - halfBar * tipInsetMult) - fragCoord.x;
    if (dx <= 0.0 || dx >= trailLen) {
        return half4(0.0);
    }
    float u = dx / max(1.0, trailLen); // 0 right behind white tip -> 1 at open tail
    float oneMinusU = max(1.0 - u, 0.0001);

    // Immediate onset right at cap shoulder + smooth horizontal tail fade
    float horiz = smoothstep(0.0, onsetStop, u) * pow(oneMinusU, tailFadeExp);

    // Pure straight-line V-cone (linear in u — sharp diagonal wake edges)
    float coneH = halfBar * tipWidthMult + maxWingH * u;
    float ny = abs(fragCoord.y - centerY) / max(1.0, coneH);

    // Defined luminous V-cone body with crisp diagonal edges
    float edge = 1.0 - smoothstep(edgeInner, edgeOuter, ny);
    float vert = edge * exp(-vertGauss * ny * ny);
    float core = oneMinusU * exp(-4.5 * ny * ny) * coreBoost;
    float a = clamp((horiz * vert + horiz * core) * intensity, 0.0, 1.0);

    // White-hot near tip/centerline, preserving rich accent hue along outer wings
    float whiteMix = pow(oneMinusU, 2.2) * tipWhiteMix
        + clamp(1.0 - ny * 1.8, 0.0, 1.0) * 0.28 * (1.0 - u * 0.6);
    half3 rgb = mix(half3(accentColor.rgb), half3(1.0), half(clamp(whiteMix, 0.0, 1.0)));
    return half4(rgb * half(a), half(a)); // Premultiplied alpha
}
"""

private class CometDrawCache {
    var lastConfig: CometSeekBarConfig? = null
    var lastAccentColor: Color = Color.Unspecified
    var lastWakeBlurRadius: Float = -1f
    var wakeBlurFilter: BlurMaskFilter? = null
    var lastHaloBlurRadius: Float = -1f
    var haloBlurFilter: BlurMaskFilter? = null
}

@Composable
fun CometSeekBar(
    progress: Float, // 0f..1f
    isPlaying: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color = Color.White.copy(alpha = 0.22f),
    config: CometSeekBarConfig = CometSeekBarConfig(),
    trackKey: Any? = null,
    onValueChangeCancel: () -> Unit = {}
) {
    var isDragging by remember { mutableStateOf(false) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    val currentOnValueChangeCancel by rememberUpdatedState(onValueChangeCancel)

    LaunchedEffect(trackKey) {
        isDragging = false
    }

    val barHeight by animateDpAsState(
        targetValue = if (isDragging) config.draggingBarHeight else config.idleBarHeight,
        animationSpec = tween(
            durationMillis = if (isDragging) config.barExpandDurationMs else config.barShrinkDurationMs,
            easing = FastOutSlowInEasing
        ),
        label = "barHeight"
    )

    val showComet = isPlaying && !isDragging
    val cometAlpha by animateFloatAsState(
        targetValue = if (showComet) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (showComet) config.wakeFadeInDurationMs else config.wakeFadeOutDurationMs,
            delayMillis = if (showComet) config.wakeReleaseDelayMs else 0,
            easing = FastOutSlowInEasing
        ),
        label = "cometAlpha"
    )

    val wakeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(VCONE_WAKE_AGSL) else null
    }
    val wakeNativePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                blendMode = android.graphics.BlendMode.SCREEN
            }
        }
    }
    val drawCache = remember { CometDrawCache() }
    val fallbackPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val fallbackPath = remember { Path() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(config.canvasHeight)
            .pointerInput(trackKey) {
                detectTapGestures(
                    onTap = { offset ->
                        val w = size.width.coerceAtLeast(1)
                        currentOnValueChange((offset.x / w).coerceIn(0f, 1f))
                        currentOnValueChangeFinished()
                    }
                )
            }
            .pointerInput(trackKey) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        val w = size.width.coerceAtLeast(1)
                        currentOnValueChange((offset.x / w).coerceIn(0f, 1f))
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val w = size.width.coerceAtLeast(1)
                        currentOnValueChange((change.position.x / w).coerceIn(0f, 1f))
                    },
                    onDragEnd = {
                        isDragging = false
                        currentOnValueChangeFinished()
                    },
                    onDragCancel = {
                        isDragging = false
                        currentOnValueChangeCancel()
                    }
                )
            }
    ) {
        if (size.width <= 0f) return@Canvas
        val cy = size.height / 2f
        val barH = barHeight.toPx()
        val idleH = config.idleBarHeight.toPx()
        val dragH = config.draggingBarHeight.toPx()
        val dragFrac = ((barH - idleH) / (dragH - idleH).coerceAtLeast(0.5f)).coerceIn(0f, 1f)
        val radius = CornerRadius(barH / 2f, barH / 2f)
        val clamped = progress.coerceIn(0f, 1f)
        val activeW = (size.width * clamped).coerceIn(barH.coerceAtMost(size.width), size.width)
        val tipX = activeW

        // 1. Inactive pill track
        drawRoundRect(
            color = inactiveTrackColor,
            topLeft = Offset(0f, cy - barH / 2f),
            size = Size(size.width, barH),
            cornerRadius = radius
        )

        // 2. Open V-Cone Water-Wake Comet Trail (drawn behind active pill)
        if (cometAlpha > 0.005f && activeW > barH) {
            val geom = computeCometWakeGeometry(activeW, idleH, config)
            val trailLen = geom.trailLenPx
            val maxWingH = geom.maxWingHPx
            val intensity = (config.wakePeakOpacity * cometAlpha).coerceIn(0f, 1f)
            val halfBar = geom.halfBarPx

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && wakeShader != null) {
                if (drawCache.lastConfig != config) {
                    wakeShader.setFloatUniform("tipInsetMult", config.wakeTipInsetInHalfBars)
                    wakeShader.setFloatUniform("tipWidthMult", config.wakeTipWidthInHalfBars)
                    wakeShader.setFloatUniform("onsetStop", config.wakeOnsetStop)
                    wakeShader.setFloatUniform("tailFadeExp", config.wakeTailFadeExponent)
                    wakeShader.setFloatUniform("edgeInner", config.wakeEdgeInnerStop)
                    wakeShader.setFloatUniform("edgeOuter", config.wakeEdgeOuterStop)
                    wakeShader.setFloatUniform("vertGauss", config.wakeVerticalGaussian)
                    wakeShader.setFloatUniform("coreBoost", config.wakeCoreBoost)
                    wakeShader.setFloatUniform("tipWhiteMix", config.wakeTipWhiteMix)
                    drawCache.lastConfig = config
                }
                if (drawCache.lastAccentColor != accentColor) {
                    wakeShader.setFloatUniform(
                        "accentColor",
                        accentColor.red, accentColor.green, accentColor.blue, 1f
                    )
                    drawCache.lastAccentColor = accentColor
                }
                wakeShader.setFloatUniform("tipX", tipX)
                wakeShader.setFloatUniform("centerY", cy)
                wakeShader.setFloatUniform("trailLen", trailLen)
                wakeShader.setFloatUniform("halfBar", halfBar)
                wakeShader.setFloatUniform("maxWingH", maxWingH)
                wakeShader.setFloatUniform("intensity", intensity)

                // Re-assign shader explicitly so Android Paint rebinds updated RuntimeShader uniforms on API 33+.
                wakeNativePaint.shader = wakeShader
                val wakeLeft = (tipX - trailLen).coerceAtLeast(0f)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(wakeLeft, 0f, wakeLeft + trailLen, size.height, wakeNativePaint)
                }
            } else {
                // API < 33 fallback: open triangular V-fan with cached BlurMaskFilter
                drawIntoCanvas { canvas ->
                    val vertexX = tipX - halfBar * config.wakeTipInsetInHalfBars
                    val tailX = (vertexX - trailLen).coerceAtLeast(0f)
                    val tipY = halfBar * config.wakeTipWidthInHalfBars
                    val wakeBlurRadius = (idleH * 1.15f).coerceAtLeast(0.5f)
                    if (drawCache.lastWakeBlurRadius != wakeBlurRadius) {
                        drawCache.wakeBlurFilter = BlurMaskFilter(wakeBlurRadius, BlurMaskFilter.Blur.NORMAL)
                        drawCache.lastWakeBlurRadius = wakeBlurRadius
                    }
                    // Reset paint alpha/color so prior drag-halo alpha never dims the LinearGradient shader.
                    fallbackPaint.color = android.graphics.Color.WHITE
                    fallbackPaint.alpha = 255
                    fallbackPaint.maskFilter = drawCache.wakeBlurFilter
                    fallbackPaint.shader = LinearGradient(
                        tailX, cy, vertexX, cy,
                        intArrayOf(
                            accentColor.copy(alpha = 0f).toArgb(),
                            accentColor.copy(alpha = 0.55f * intensity).toArgb(),
                            Color.White.copy(alpha = 0.88f * intensity).toArgb()
                        ),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    fallbackPath.reset()
                    fallbackPath.moveTo(vertexX, cy - tipY)
                    fallbackPath.lineTo(tailX, cy - (tipY + maxWingH))
                    fallbackPath.lineTo(tailX, cy + (tipY + maxWingH))
                    fallbackPath.lineTo(vertexX, cy + tipY)
                    fallbackPath.close()
                    canvas.nativeCanvas.drawPath(fallbackPath, fallbackPaint)
                }
            }
        }

        // 3. Tight ambient halo while dragging (off when idle so V-cone stays crisp)
        if (dragFrac > 0.02f) {
            drawIntoCanvas { canvas ->
                fallbackPaint.shader = null
                fallbackPaint.color = accentColor.copy(alpha = config.dragHaloMaxAlpha * dragFrac).toArgb()
                val haloRadius = (barH * config.dragHaloBlurMultiplier * dragFrac).coerceAtLeast(0.5f)
                if (abs(drawCache.lastHaloBlurRadius - haloRadius) > 0.25f) {
                    drawCache.haloBlurFilter = BlurMaskFilter(haloRadius, BlurMaskFilter.Blur.NORMAL)
                    drawCache.lastHaloBlurRadius = haloRadius
                }
                fallbackPaint.maskFilter = drawCache.haloBlurFilter
                canvas.nativeCanvas.drawRoundRect(
                    0f, cy - barH / 2f, activeW, cy + barH / 2f,
                    barH / 2f, barH / 2f, fallbackPaint
                )
            }
        }

        // 4. Active pill bar with silky multi-stop accent -> pure white leading tip ramp
        val whiteRampLen = size.width * (config.idleWhiteTipFraction + config.dragExtraWhiteTipFraction * dragFrac)
        val rampStartFrac = ((activeW - whiteRampLen) / activeW).coerceIn(0f, 0.94f)
        val midStop1 = (rampStartFrac + (1f - rampStartFrac) * 0.36f).coerceAtMost(0.97f)
        val midStop2 = (rampStartFrac + (1f - rampStartFrac) * 0.72f).coerceAtMost(0.99f)

        drawRoundRect(
            brush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0f to accentColor,
                    rampStartFrac to lerp(accentColor, Color.White, 0.08f),
                    midStop1 to lerp(accentColor, Color.White, 0.38f),
                    midStop2 to lerp(accentColor, Color.White, 0.82f),
                    1f to Color.White
                ),
                startX = 0f,
                endX = activeW
            ),
            topLeft = Offset(0f, cy - barH / 2f),
            size = Size(activeW, barH),
            cornerRadius = radius
        )

        // 5. Subtle glass top-edge sheen on the thickened pill while dragging
        if (dragFrac > 0.02f) {
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to Color.White.copy(alpha = config.dragSheenMaxAlpha * dragFrac),
                        0.55f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.10f * dragFrac)
                    ),
                    startY = cy - barH / 2f,
                    endY = cy + barH / 2f
                ),
                topLeft = Offset(0f, cy - barH / 2f),
                size = Size(activeW, barH),
                cornerRadius = radius
            )
        }
    }
}

@Composable
fun CompactCometProgressBar(
    progress: Float,
    isPlaying: Boolean,
    accentColor: Color,
    inactiveTrackColor: Color,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 3.5.dp,
    canvasHeight: Dp = 14.dp,
) {
    val config = remember(trackHeight, canvasHeight) {
        CometSeekBarConfig(
            idleBarHeight = trackHeight,
            draggingBarHeight = trackHeight,
            canvasHeight = canvasHeight,
            wakeLengthInBarHeights = 12.5f,
            wakeMaxWingInBarHeights = 1.65f
        )
    }

    val cometAlpha by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isPlaying) 440 else 170,
            easing = FastOutSlowInEasing
        ),
        label = "compactCometAlpha"
    )

    val wakeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(VCONE_WAKE_AGSL) else null
    }
    val wakeNativePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                blendMode = android.graphics.BlendMode.SCREEN
            }
        }
    }
    val drawCache = remember { CometDrawCache() }
    val fallbackPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val fallbackPath = remember { Path() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(config.canvasHeight)
    ) {
        if (size.width <= 0f) return@Canvas
        val cy = size.height / 2f
        val barH = config.idleBarHeight.toPx()
        val idleH = barH
        val radius = CornerRadius(barH / 2f, barH / 2f)
        val clamped = progress.coerceIn(0f, 1f)
        val activeW = (size.width * clamped).coerceIn(barH.coerceAtMost(size.width), size.width)
        val tipX = activeW

        // 1. Inactive pill track
        drawRoundRect(
            color = inactiveTrackColor,
            topLeft = Offset(0f, cy - barH / 2f),
            size = Size(size.width, barH),
            cornerRadius = radius
        )

        // 2. Open V-Cone Water-Wake Comet Trail (drawn behind active pill)
        if (cometAlpha > 0.005f && activeW > barH) {
            val geom = computeCometWakeGeometry(activeW, idleH, config)
            val trailLen = geom.trailLenPx
            val maxWingH = geom.maxWingHPx
            val intensity = (config.wakePeakOpacity * cometAlpha).coerceIn(0f, 1f)
            val halfBar = geom.halfBarPx

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && wakeShader != null) {
                if (drawCache.lastConfig != config) {
                    wakeShader.setFloatUniform("tipInsetMult", config.wakeTipInsetInHalfBars)
                    wakeShader.setFloatUniform("tipWidthMult", config.wakeTipWidthInHalfBars)
                    wakeShader.setFloatUniform("onsetStop", config.wakeOnsetStop)
                    wakeShader.setFloatUniform("tailFadeExp", config.wakeTailFadeExponent)
                    wakeShader.setFloatUniform("edgeInner", config.wakeEdgeInnerStop)
                    wakeShader.setFloatUniform("edgeOuter", config.wakeEdgeOuterStop)
                    wakeShader.setFloatUniform("vertGauss", config.wakeVerticalGaussian)
                    wakeShader.setFloatUniform("coreBoost", config.wakeCoreBoost)
                    wakeShader.setFloatUniform("tipWhiteMix", config.wakeTipWhiteMix)
                    drawCache.lastConfig = config
                }
                if (drawCache.lastAccentColor != accentColor) {
                    wakeShader.setFloatUniform(
                        "accentColor",
                        accentColor.red, accentColor.green, accentColor.blue, 1f
                    )
                    drawCache.lastAccentColor = accentColor
                }
                wakeShader.setFloatUniform("tipX", tipX)
                wakeShader.setFloatUniform("centerY", cy)
                wakeShader.setFloatUniform("trailLen", trailLen)
                wakeShader.setFloatUniform("halfBar", halfBar)
                wakeShader.setFloatUniform("maxWingH", maxWingH)
                wakeShader.setFloatUniform("intensity", intensity)

                wakeNativePaint.shader = wakeShader
                val wakeLeft = (tipX - trailLen).coerceAtLeast(0f)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(wakeLeft, 0f, wakeLeft + trailLen, size.height, wakeNativePaint)
                }
            } else {
                drawIntoCanvas { canvas ->
                    val vertexX = tipX - halfBar * config.wakeTipInsetInHalfBars
                    val tailX = (vertexX - trailLen).coerceAtLeast(0f)
                    val tipY = halfBar * config.wakeTipWidthInHalfBars
                    val wakeBlurRadius = (idleH * 1.15f).coerceAtLeast(0.5f)
                    if (drawCache.lastWakeBlurRadius != wakeBlurRadius) {
                        drawCache.wakeBlurFilter = BlurMaskFilter(wakeBlurRadius, BlurMaskFilter.Blur.NORMAL)
                        drawCache.lastWakeBlurRadius = wakeBlurRadius
                    }
                    fallbackPaint.color = android.graphics.Color.WHITE
                    fallbackPaint.alpha = 255
                    fallbackPaint.maskFilter = drawCache.wakeBlurFilter
                    fallbackPaint.shader = LinearGradient(
                        tailX, cy, vertexX, cy,
                        intArrayOf(
                            accentColor.copy(alpha = 0f).toArgb(),
                            accentColor.copy(alpha = 0.55f * intensity).toArgb(),
                            Color.White.copy(alpha = 0.88f * intensity).toArgb()
                        ),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    fallbackPath.reset()
                    fallbackPath.moveTo(vertexX, cy - tipY)
                    fallbackPath.lineTo(tailX, cy - (tipY + maxWingH))
                    fallbackPath.lineTo(tailX, cy + (tipY + maxWingH))
                    fallbackPath.lineTo(vertexX, cy + tipY)
                    fallbackPath.close()
                    canvas.nativeCanvas.drawPath(fallbackPath, fallbackPaint)
                }
            }
        }

        // 3. Active pill bar with silky multi-stop accent -> pure white leading tip ramp
        val whiteRampLen = size.width * config.idleWhiteTipFraction
        val rampStartFrac = ((activeW - whiteRampLen) / activeW).coerceIn(0f, 0.94f)
        val midStop1 = (rampStartFrac + (1f - rampStartFrac) * 0.36f).coerceAtMost(0.97f)
        val midStop2 = (rampStartFrac + (1f - rampStartFrac) * 0.72f).coerceAtMost(0.99f)

        drawRoundRect(
            brush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0f to accentColor,
                    rampStartFrac to lerp(accentColor, Color.White, 0.08f),
                    midStop1 to lerp(accentColor, Color.White, 0.38f),
                    midStop2 to lerp(accentColor, Color.White, 0.82f),
                    1f to Color.White
                ),
                startX = 0f,
                endX = activeW
            ),
            topLeft = Offset(0f, cy - barH / 2f),
            size = Size(activeW, barH),
            cornerRadius = radius
        )
    }
}

