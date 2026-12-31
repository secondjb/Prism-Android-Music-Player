package com.secondjb.prism.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.secondjb.prism.ui.screens.player.CometSeekBar as ColorOS17CometSeekBar
import com.secondjb.prism.ui.theme.SeekbarStyle
import kotlin.math.PI
import kotlin.math.sin

private data class CometSparkle(
    val baseTrailOffset: Float, // 0f = right behind head, 1f = ~40dp behind
    val yOffsetFactor: Float,   // -1f..1f relative to vertical spread
    val radiusDp: Float,
    val baseAlpha: Float,
    val phaseShift: Float,
    val speedMultiplier: Float,
)

private val CometSparkles = listOf(
    CometSparkle(0.10f, -0.55f, 1.15f, 0.85f, 0.00f, 1.0f),
    CometSparkle(0.24f,  0.65f, 0.90f, 0.72f, 0.19f, 1.0f),
    CometSparkle(0.38f, -0.35f, 1.05f, 0.64f, 0.41f, 2.0f),
    CometSparkle(0.52f,  0.40f, 0.80f, 0.55f, 0.63f, 1.0f),
    CometSparkle(0.66f, -0.70f, 0.95f, 0.46f, 0.77f, 2.0f),
    CometSparkle(0.80f,  0.50f, 0.75f, 0.38f, 0.29f, 1.0f),
    CometSparkle(0.94f, -0.25f, 0.65f, 0.30f, 0.53f, 1.0f),
)

private fun formatSeekTime(ms: Long): String {
    val totalSecs = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSecs / 60L
    val secs = totalSecs % 60L
    return "%d:%02d".format(mins, secs)
}

@Composable
private fun rememberGatedPhase(
    active: Boolean,
    durationMillis: Int,
    label: String,
    targetValue: Float = 1f,
): State<Float> {
    return if (active) {
        val transition = rememberInfiniteTransition(label = label)
        transition.animateFloat(
            initialValue = 0f,
            targetValue = targetValue,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = durationMillis, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "${label}_phase",
        )
    } else {
        rememberUpdatedState(0f)
    }
}

private fun DrawScope.drawCometTrailAndHead(
    progress: Float,
    trackHeightPx: Float,
    glowRadiusPx: Float,
    coreRadiusPx: Float,
    trailWindowPx: Float,
    sparkleSpreadPx: Float,
    accentColor: Color,
    trackColor: Color,
    sparklePhase: Float,
    showSparkles: Boolean,
) {
    val width = size.width
    val centerY = size.height / 2f
    val clampedProgress = progress.coerceIn(0f, 1f)
    val headX = (clampedProgress * width).coerceIn(0f, width)
    val halfTrack = trackHeightPx / 2f
    val trackTop = centerY - halfTrack
    val corner = CornerRadius(halfTrack, halfTrack)

    // 1. Inactive translucent pill track
    drawRoundRect(
        color = trackColor,
        topLeft = Offset(0f, trackTop),
        size = Size(width, trackHeightPx),
        cornerRadius = corner,
    )

    if (headX <= 0.5f) return

    // 2. Active luminous comet bar gradient: tinted accent -> warm lighter accent -> pure white tip
    val midColor = lerp(accentColor, Color.White, 0.55f)
    val trailColors = listOf(
        accentColor.copy(alpha = 0.85f),
        midColor,
        Color.White,
    )
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = trailColors,
            startX = 0f,
            endX = headX.coerceAtLeast(1f),
        ),
        topLeft = Offset(0f, trackTop),
        size = Size(headX.coerceAtLeast(trackHeightPx.coerceAtMost(width)), trackHeightPx),
        cornerRadius = corner,
    )

    // 3. Deterministic star-trail micro-shimmer behind the comet tip (playing + foreground only)
    if (showSparkles && headX > 6f) {
        val effectiveTrail = minOf(trailWindowPx, headX)
        for (sparkle in CometSparkles) {
            val cycle = (sparklePhase * sparkle.speedMultiplier + sparkle.phaseShift) % 1f
            val drift = (sparkle.baseTrailOffset + cycle * 0.28f) % 1f
            val sx = headX - drift * effectiveTrail
            if (sx <= 0f) continue
            val twinkle = 0.35f + 0.65f * sin(cycle * PI.toFloat()).coerceIn(0f, 1f)
            val fadeOut = (1f - drift * 0.85f).coerceIn(0.1f, 1f)
            val sy = centerY + sparkle.yOffsetFactor * sparkleSpreadPx * (0.65f + 0.35f * drift)
            drawCircle(
                color = Color.White.copy(alpha = sparkle.baseAlpha * twinkle * fadeOut),
                radius = sparkle.radiusDp.dp.toPx(),
                center = Offset(sx, sy),
            )
        }
    }

    // 4. Wide horizontally-stretched comet wake / light bloom behind the rounded tip
    val bloomWidthPx = glowRadiusPx * 2.6f
    val glowX = (headX - bloomWidthPx * 0.22f).coerceAtLeast(0f)
    withTransform({
        scale(scaleX = 2.6f, scaleY = 1.0f, pivot = Offset(glowX, centerY))
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.42f),
                    accentColor.copy(alpha = 0.22f),
                    Color.Transparent,
                ),
                center = Offset(glowX, centerY),
                radius = glowRadiusPx,
            ),
            radius = glowRadiusPx,
            center = Offset(glowX, centerY),
        )
    }

    // 5. Tight white core highlight right at the rounded tip (no circular thumb dot)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.70f),
                Color.Transparent,
            ),
            center = Offset(headX, centerY),
            radius = coreRadiusPx,
        ),
        radius = coreRadiusPx,
        center = Offset(headX, centerY),
    )
}

/**
 * Interactive Comet / Star-Trail seekbar for Now Playing and Settings previews.
 */
@Composable
fun CometSeekBar(
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isAppForeground: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    isTranslucent: Boolean = false,
    trackKey: String? = null,
    showTimeLabels: Boolean = true,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color? = null,
) {
    val resolvedTrackColor = trackColor ?: if (isTranslucent) {
        Color.White.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.20f)
    }

    val boundedDurationMs = durationMs.coerceAtLeast(0L)
    val boundedPositionMs = if (boundedDurationMs > 0L) {
        positionMs.coerceIn(0L, boundedDurationMs)
    } else {
        positionMs.coerceAtLeast(0L)
    }

    var dragFraction by remember(trackKey) { mutableStateOf<Float?>(null) }

    val safeProgress = if (boundedDurationMs > 0L) {
        (boundedPositionMs.toFloat() / boundedDurationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val shownFraction = dragFraction ?: safeProgress

    val context = LocalContext.current
    val sharedPrefs = remember(context) {
        context.getSharedPreferences("prism_ui_prefs", android.content.Context.MODE_PRIVATE)
    }
    var showRemainingTime by remember {
        mutableStateOf(sharedPrefs.getBoolean("show_remaining_time", true))
    }
    val textColor = if (isTranslucent) {
        Color.White.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(modifier = modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            ColorOS17CometSeekBar(
                progress = shownFraction,
                isPlaying = isPlaying && isAppForeground,
                onValueChange = { newFrac ->
                    dragFraction = newFrac.coerceIn(0f, 1f)
                },
                onValueChangeFinished = {
                    val frac = dragFraction ?: return@ColorOS17CometSeekBar
                    dragFraction = null
                    if (boundedDurationMs > 0L) {
                        onSeek((frac * boundedDurationMs).toLong().coerceIn(0L, boundedDurationMs))
                    }
                },
                onValueChangeCancel = {
                    dragFraction = null
                },
                trackKey = trackKey,
                modifier = Modifier.fillMaxWidth(),
                accentColor = accentColor,
                inactiveTrackColor = resolvedTrackColor
            )
        }

        if (showTimeLabels) {
            Spacer(Modifier.height(4.dp))
            val shownMs = if (boundedDurationMs > 0L) {
                (shownFraction * boundedDurationMs).toLong().coerceIn(0L, boundedDurationMs)
            } else {
                boundedPositionMs
            }
            val remainingMs = (boundedDurationMs - shownMs).coerceAtLeast(0L)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = (-14).dp)
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (boundedDurationMs > 0L) formatSeekTime(shownMs) else "--:--",
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = when {
                        boundedDurationMs <= 0L -> "--:--"
                        showRemainingTime -> "\u2212${formatSeekTime(remainingMs)}"
                        else -> formatSeekTime(boundedDurationMs)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable {
                        showRemainingTime = !showRemainingTime
                        sharedPrefs.edit().putBoolean("show_remaining_time", showRemainingTime).apply()
                    }
                )
            }
        }
    }
}

/**
 * Compact non-interactive Comet progress bar for FloatingNowPlayingBar and Settings previews.
 */
@Composable
fun CometSeekBar(
    progress: Float,
    isPlaying: Boolean,
    isAppForeground: Boolean,
    accentColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 3.5.dp,
) {
    val showSparkles = isPlaying && isAppForeground
    val sparklePhaseState = rememberGatedPhase(
        active = showSparkles,
        durationMillis = 2400,
        label = "CometCompactSparkles",
    )
    val density = LocalDensity.current
    val trackHeightPx = with(density) { trackHeight.toPx() }
    val glowRadiusPx = with(density) { 9.dp.toPx() }
    val coreRadiusPx = with(density) { 5.dp.toPx() }
    val trailWindowPx = with(density) { 36.dp.toPx() }
    val sparkleSpreadPx = with(density) { 4.8.dp.toPx() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(5.dp),
    ) {
        drawCometTrailAndHead(
            progress = progress,
            trackHeightPx = trackHeightPx,
            glowRadiusPx = glowRadiusPx,
            coreRadiusPx = coreRadiusPx,
            trailWindowPx = trailWindowPx,
            sparkleSpreadPx = sparkleSpreadPx,
            accentColor = accentColor,
            trackColor = trackColor,
            sparklePhase = sparklePhaseState.value,
            showSparkles = showSparkles,
        )
    }
}

/**
 * Interactive Material 3 Expressive seekbar (6dp rounded pill track, 4dp gap, 4dp x 18dp pill thumb).
 */
@Composable
fun ExpressiveSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    isTranslucent: Boolean = false,
    trackKey: String? = null,
    showTimeLabels: Boolean = true,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color? = null,
) {
    val resolvedTrackColor = trackColor ?: if (isTranslucent) {
        Color.White.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    }

    InteractiveSeekBarContainer(
        positionMs = positionMs,
        durationMs = durationMs,
        onSeek = onSeek,
        modifier = modifier,
        isTranslucent = isTranslucent,
        trackKey = trackKey,
        showTimeLabels = showTimeLabels,
        touchHeight = 36.dp,
    ) { shownFraction, isDragging ->
        val thumbScale by animateFloatAsState(
            targetValue = if (isDragging) 1.18f else 1f,
            animationSpec = tween(durationMillis = 150),
            label = "ExpressiveThumbScale",
        )
        val density = LocalDensity.current
        val trackHeightPx = with(density) { 6.dp.toPx() }
        val gapPx = with(density) { 4.dp.toPx() }
        val thumbWidthPx = with(density) { 4.dp.toPx() }
        val thumbHeightPx = with(density) { 18.dp.toPx() } * thumbScale

        Canvas(modifier = Modifier.matchParentSize()) {
            val width = size.width
            val centerY = size.height / 2f
            val halfTrack = trackHeightPx / 2f
            val trackTop = centerY - halfTrack
            val corner = CornerRadius(halfTrack, halfTrack)
            val thumbX = (shownFraction.coerceIn(0f, 1f) * width).coerceIn(thumbWidthPx / 2f, width - thumbWidthPx / 2f)
            val halfThumb = thumbWidthPx / 2f

            // Active rounded segment (left of gap)
            val activeRight = (thumbX - halfThumb - gapPx).coerceAtLeast(0f)
            if (activeRight > 1f) {
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(0f, trackTop),
                    size = Size(activeRight, trackHeightPx),
                    cornerRadius = corner,
                )
            }

            // Inactive rounded segment (right of gap)
            val inactiveLeft = (thumbX + halfThumb + gapPx).coerceAtMost(width)
            if (width - inactiveLeft > 1f) {
                drawRoundRect(
                    color = resolvedTrackColor,
                    topLeft = Offset(inactiveLeft, trackTop),
                    size = Size(width - inactiveLeft, trackHeightPx),
                    cornerRadius = corner,
                )
            }

            // Crisp vertical pill thumb
            val thumbTop = centerY - thumbHeightPx / 2f
            drawRoundRect(
                color = if (isTranslucent) Color.White else accentColor,
                topLeft = Offset(thumbX - halfThumb, thumbTop),
                size = Size(thumbWidthPx, thumbHeightPx),
                cornerRadius = CornerRadius(halfThumb, halfThumb),
            )
        }
    }
}

/**
 * Compact non-interactive Material 3 Expressive progress bar.
 */
@Composable
fun ExpressiveSeekBar(
    progress: Float,
    accentColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 4.dp,
) {
    val density = LocalDensity.current
    val trackHeightPx = with(density) { trackHeight.toPx() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(trackHeight.coerceAtLeast(4.dp)),
    ) {
        val width = size.width
        val centerY = size.height / 2f
        val halfTrack = trackHeightPx / 2f
        val top = centerY - halfTrack
        val corner = CornerRadius(halfTrack, halfTrack)
        val activeWidth = (progress.coerceIn(0f, 1f) * width)

        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, top),
            size = Size(width, trackHeightPx),
            cornerRadius = corner,
        )
        if (activeWidth > 0.5f) {
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(0f, top),
                size = Size(activeWidth.coerceAtLeast(trackHeightPx.coerceAtMost(width)), trackHeightPx),
                cornerRadius = corner,
            )
        }
    }
}

/**
 * Interactive clean minimal linear seekbar (3dp track, 12dp circular thumb).
 */
@Composable
fun StandardSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    isTranslucent: Boolean = false,
    trackKey: String? = null,
    showTimeLabels: Boolean = true,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color? = null,
) {
    val resolvedTrackColor = trackColor ?: if (isTranslucent) {
        Color.White.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    }

    InteractiveSeekBarContainer(
        positionMs = positionMs,
        durationMs = durationMs,
        onSeek = onSeek,
        modifier = modifier,
        isTranslucent = isTranslucent,
        trackKey = trackKey,
        showTimeLabels = showTimeLabels,
        touchHeight = 32.dp,
    ) { shownFraction, isDragging ->
        val thumbScale by animateFloatAsState(
            targetValue = if (isDragging) 1.25f else 1f,
            animationSpec = tween(durationMillis = 140),
            label = "StandardThumbScale",
        )
        val density = LocalDensity.current
        val trackHeightPx = with(density) { 3.dp.toPx() }
        val thumbRadiusPx = with(density) { 6.dp.toPx() } * thumbScale

        Canvas(modifier = Modifier.matchParentSize()) {
            val width = size.width
            val centerY = size.height / 2f
            val halfTrack = trackHeightPx / 2f
            val top = centerY - halfTrack
            val corner = CornerRadius(halfTrack, halfTrack)
            val thumbX = (shownFraction.coerceIn(0f, 1f) * width).coerceIn(0f, width)

            drawRoundRect(
                color = resolvedTrackColor,
                topLeft = Offset(0f, top),
                size = Size(width, trackHeightPx),
                cornerRadius = corner,
            )
            if (thumbX > 0.5f) {
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(0f, top),
                    size = Size(thumbX, trackHeightPx),
                    cornerRadius = corner,
                )
            }
            drawCircle(
                color = if (isTranslucent) Color.White else accentColor,
                radius = thumbRadiusPx,
                center = Offset(thumbX, centerY),
            )
        }
    }
}

/**
 * Compact non-interactive crisp linear progress bar.
 */
@Composable
fun StandardSeekBar(
    progress: Float,
    accentColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 2.5.dp,
) {
    val density = LocalDensity.current
    val trackHeightPx = with(density) { trackHeight.toPx() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(trackHeight.coerceAtLeast(3.dp)),
    ) {
        val width = size.width
        val centerY = size.height / 2f
        val halfTrack = trackHeightPx / 2f
        val top = centerY - halfTrack
        val corner = CornerRadius(halfTrack, halfTrack)
        val activeWidth = progress.coerceIn(0f, 1f) * width

        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, top),
            size = Size(width, trackHeightPx),
            cornerRadius = corner,
        )
        if (activeWidth > 0.5f) {
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(0f, top),
                size = Size(activeWidth, trackHeightPx),
                cornerRadius = corner,
            )
        }
    }
}

@Composable
private fun CompactWavyProgressBar(
    progress: Float,
    isPlaying: Boolean,
    isAppForeground: Boolean,
    accentColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
) {
    val animateWave = isPlaying && isAppForeground
    val phaseState = rememberGatedPhase(
        active = animateWave,
        durationMillis = 1600,
        label = "CompactWavyProgress",
        targetValue = (2 * PI).toFloat(),
    )
    val density = LocalDensity.current
    val strokeWidthPx = with(density) { 2.4.dp.toPx() }
    val waveLengthPx = with(density) { 22.dp.toPx() }
    val maxAmpPx = with(density) { 2.6.dp.toPx() }
    val stepPx = with(density) { 2.dp.toPx() }
    val wavePath = remember { Path() }
    val waveStroke = remember(strokeWidthPx) {
        Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val width = size.width
        val centerY = size.height / 2f
        val activeWidth = progress.coerceIn(0f, 1f) * width

        // Inactive straight track
        drawLine(
            color = trackColor,
            start = Offset(activeWidth, centerY),
            end = Offset(width, centerY),
            strokeWidth = strokeWidthPx,
            cap = StrokeCap.Round,
        )

        if (activeWidth <= 0.5f) return@Canvas

        // Active mini sine wave (reused Path, zero allocations per frame)
        val amp = if (animateWave) maxAmpPx else maxAmpPx * 0.45f
        val invWavelength2Pi = (2 * PI / waveLengthPx).toFloat()
        val phase = phaseState.value
        wavePath.reset()
        wavePath.moveTo(0f, centerY + sin(-phase) * amp)
        var x = stepPx
        while (x < activeWidth) {
            val y = centerY + sin(x * invWavelength2Pi - phase) * amp
            wavePath.lineTo(x, y)
            x += stepPx
        }
        val endY = centerY + sin(activeWidth * invWavelength2Pi - phase) * amp
        wavePath.lineTo(activeWidth, endY)

        drawPath(
            path = wavePath,
            color = accentColor,
            style = waveStroke,
        )
    }
}

/**
 * Compact non-interactive progress indicator for FloatingNowPlayingBar and Settings live previews.
 */
@Composable
fun CompactProgressIndicator(
    style: SeekbarStyle,
    progress: Float,
    isPlaying: Boolean,
    isAppForeground: Boolean,
    accentColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
) {
    when (style) {
        SeekbarStyle.WAVY -> CompactWavyProgressBar(
            progress = progress,
            isPlaying = isPlaying,
            isAppForeground = isAppForeground,
            accentColor = accentColor,
            trackColor = trackColor,
            modifier = modifier,
        )
        SeekbarStyle.COMET -> CometSeekBar(
            progress = progress,
            isPlaying = isPlaying,
            isAppForeground = isAppForeground,
            accentColor = accentColor,
            trackColor = trackColor,
            modifier = modifier,
            trackHeight = 3.5.dp,
        )
        SeekbarStyle.EXPRESSIVE -> ExpressiveSeekBar(
            progress = progress,
            accentColor = accentColor,
            trackColor = trackColor,
            modifier = modifier,
            trackHeight = 4.dp,
        )
        SeekbarStyle.STANDARD -> StandardSeekBar(
            progress = progress,
            accentColor = accentColor,
            trackColor = trackColor,
            modifier = modifier,
            trackHeight = 2.5.dp,
        )
    }
}

/**
 * Interactive seekbar dispatcher for NowPlayingScreen and Settings live previews.
 */
@Composable
fun InteractivePrismSeekBar(
    style: SeekbarStyle,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isAppForeground: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    isTranslucent: Boolean = false,
    trackKey: String? = null,
    showTimeLabels: Boolean = true,
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    secondaryColor: Color = MaterialTheme.colorScheme.secondary,
    tertiaryColor: Color = MaterialTheme.colorScheme.tertiary,
) {
    when (style) {
        SeekbarStyle.WAVY -> WavySeekBar(
            positionMs = positionMs,
            durationMs = durationMs,
            isPlaying = isPlaying && isAppForeground,
            onSeek = onSeek,
            modifier = modifier,
            isTranslucent = isTranslucent,
            trackKey = trackKey,
            showTimeLabels = showTimeLabels,
            primaryColor = primaryColor,
            secondaryColor = secondaryColor,
            tertiaryColor = tertiaryColor,
        )
        SeekbarStyle.COMET -> CometSeekBar(
            positionMs = positionMs,
            durationMs = durationMs,
            isPlaying = isPlaying,
            isAppForeground = isAppForeground,
            onSeek = onSeek,
            modifier = modifier,
            isTranslucent = isTranslucent,
            trackKey = trackKey,
            showTimeLabels = showTimeLabels,
            accentColor = primaryColor,
        )
        SeekbarStyle.EXPRESSIVE -> ExpressiveSeekBar(
            positionMs = positionMs,
            durationMs = durationMs,
            onSeek = onSeek,
            modifier = modifier,
            isTranslucent = isTranslucent,
            trackKey = trackKey,
            showTimeLabels = showTimeLabels,
            accentColor = primaryColor,
        )
        SeekbarStyle.STANDARD -> StandardSeekBar(
            positionMs = positionMs,
            durationMs = durationMs,
            onSeek = onSeek,
            modifier = modifier,
            isTranslucent = isTranslucent,
            trackKey = trackKey,
            showTimeLabels = showTimeLabels,
            accentColor = primaryColor,
        )
    }
}

@Composable
private fun InteractiveSeekBarContainer(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    isTranslucent: Boolean = false,
    trackKey: String? = null,
    showTimeLabels: Boolean = true,
    touchHeight: Dp = 36.dp,
    content: @Composable androidx.compose.foundation.layout.BoxScope.(shownFraction: Float, isDragging: Boolean) -> Unit,
) {
    val boundedDurationMs = durationMs.coerceAtLeast(0L)
    val boundedPositionMs = if (boundedDurationMs > 0L) {
        positionMs.coerceIn(0L, boundedDurationMs)
    } else {
        positionMs.coerceAtLeast(0L)
    }

    var isDragging by remember(trackKey) { mutableStateOf(false) }
    var dragFraction by remember(trackKey) { mutableFloatStateOf(0f) }

    val latestDurationMs by rememberUpdatedState(boundedDurationMs)
    val latestOnSeek by rememberUpdatedState(onSeek)

    val shownFraction = if (isDragging) {
        dragFraction.coerceIn(0f, 1f)
    } else if (boundedDurationMs > 0L) {
        (boundedPositionMs.toDouble() / boundedDurationMs.toDouble()).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    val shownMs = if (boundedDurationMs > 0L) {
        (shownFraction * boundedDurationMs).toLong().coerceIn(0L, boundedDurationMs)
    } else {
        0L
    }

    val context = LocalContext.current
    val sharedPrefs = remember(context) {
        context.getSharedPreferences("prism_ui_prefs", android.content.Context.MODE_PRIVATE)
    }
    var showRemainingTime by remember {
        mutableStateOf(sharedPrefs.getBoolean("show_remaining_time", true))
    }
    val textColor = if (isTranslucent) {
        Color.White.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(modifier = modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(touchHeight)
                    .pointerInput(trackKey) {
                        detectTapGestures { offset ->
                            val dur = latestDurationMs
                            if (dur > 0L && size.width > 0) {
                                val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                latestOnSeek((frac * dur).toLong().coerceIn(0L, dur))
                            }
                        }
                    }
                    .pointerInput(trackKey) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                if (latestDurationMs > 0L && size.width > 0) {
                                    isDragging = true
                                    dragFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                }
                            },
                            onHorizontalDrag = { change, _ ->
                                if (isDragging && size.width > 0) {
                                    change.consume()
                                    dragFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                }
                            },
                            onDragEnd = {
                                if (isDragging) {
                                    val dur = latestDurationMs
                                    val target = (dragFraction.coerceIn(0f, 1f) * dur).toLong().coerceIn(0L, dur)
                                    isDragging = false
                                    if (dur > 0L) latestOnSeek(target)
                                }
                            },
                            onDragCancel = {
                                isDragging = false
                            },
                        )
                    },
            ) {
                content(shownFraction, isDragging)
            }

            if (showTimeLabels) {
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatSeekTime(shownMs),
                        style = if (isTranslucent) {
                            MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
                        } else {
                            MaterialTheme.typography.labelMedium
                        },
                        color = textColor,
                    )
                    Text(
                        text = if (boundedDurationMs > 0L) {
                            if (showRemainingTime) {
                                "−${formatSeekTime((boundedDurationMs - shownMs).coerceAtLeast(0L))}"
                            } else {
                                formatSeekTime(boundedDurationMs)
                            }
                        } else {
                            "--:--"
                        },
                        style = if (isTranslucent) {
                            MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
                        } else {
                            MaterialTheme.typography.labelMedium
                        },
                        color = textColor,
                        modifier = Modifier.clickable {
                            val next = !showRemainingTime
                            showRemainingTime = next
                            sharedPrefs.edit().putBoolean("show_remaining_time", next).apply()
                        },
                    )
                }
            }
        }
    }
}
