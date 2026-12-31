package com.secondjb.prism.ui.components.lyrics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlin.math.abs

private const val USER_SCROLL_RESUME_DELAY_MS = 2500L
private const val INSTANT_JUMP_LINE_THRESHOLD = 6

/**
 * O(log N) binary search for the active lyric line at [positionMs].
 * Assumes [lines] are ordered by ascending [LyricLine.timestampMs].
 * Returns -1 if [lines] is empty, or 0 if [positionMs] precedes the first line.
 */
internal fun findActiveLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
    if (lines.isEmpty()) return -1
    if (positionMs < lines.first().timestampMs) return 0
    var low = 0
    var high = lines.lastIndex
    var result = 0
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (lines[mid].timestampMs <= positionMs) {
            result = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return result
}

/**
 * Computes the LazyColumn scrollOffset (used with `contentPadding(vertical = viewportHeight / 2)`)
 * that places the vertical center of an item of [itemHeightPx] at the exact vertical midpoint.
 */
internal fun computeCenterScrollOffset(itemHeightPx: Int): Int =
    (itemHeightPx.coerceAtLeast(0)) / 2

/**
 * Minimal, floating synchronized lyrics overlay rendered directly over the 1:1 album artwork.
 *
 * - Keeps the active lyric line centered in the exact vertical middle of the album art while
 *   surrounding lines fill the remaining space and fade softly at the top/bottom art edges.
 * - Uses a subtle drop shadow so white lyrics remain legible over bright artwork without a card.
 * - Collects [positionMsFlow] internally and uses O(log N) binary search + shared [LrcParser]
 *   caching so outer Now Playing controls never recompose on playback ticks.
 */
@Composable
fun AlbumArtLyricsOverlay(
    lyricsText: String?,
    currentPositionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    fontScale: Float = 1.0f,
    romanizationMode: LyricDisplayMode = LyricDisplayMode.OFF,
    translationMode: LyricDisplayMode = LyricDisplayMode.OFF,
    positionMsFlow: StateFlow<Long>? = null
) {
    val activeShadow = remember {
        Shadow(
            color = Color.Black.copy(alpha = 0.52f),
            offset = Offset(0f, 1.5f),
            blurRadius = 6f
        )
    }
    val inactiveShadow = remember {
        Shadow(
            color = Color.Black.copy(alpha = 0.38f),
            offset = Offset(0f, 1f),
            blurRadius = 4f
        )
    }

    if (lyricsText.isNullOrBlank()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No lyrics available",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.SansSerif,
                    shadow = activeShadow
                ),
                color = Color.White.copy(alpha = 0.82f),
                textAlign = TextAlign.Center
            )
        }
        return
    }

    val posState = positionMsFlow?.collectAsState() ?: rememberUpdatedState(currentPositionMs)

    val parsedLines by produceState(
        initialValue = LrcParser.getCached(lyricsText).orEmpty(),
        key1 = lyricsText
    ) {
        value = withContext(Dispatchers.Default) {
            LrcParser.parseCached(lyricsText)
        }
    }

    val activeIndex by remember(parsedLines) {
        derivedStateOf { findActiveLyricIndex(parsedLines, posState.value) }
    }

    val listState = rememberLazyListState()
    val isDragged by listState.interactionSource.collectIsDraggedAsState()
    var autoScrollPaused by remember { mutableStateOf(false) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var lastCenteredIndex by remember(lyricsText) { mutableIntStateOf(-1) }

    LaunchedEffect(isDragged) {
        if (isDragged) {
            autoScrollPaused = true
        } else if (autoScrollPaused) {
            delay(USER_SCROLL_RESUME_DELAY_MS)
            autoScrollPaused = false
        }
    }

    val density = LocalDensity.current
    val estimatedHalfLinePx = remember(density, fontScale) {
        with(density) { (22.dp * fontScale).roundToPx() }
    }

    // Keep the active line vertically centered in the exact middle of the album art.
    LaunchedEffect(activeIndex, viewportHeightPx, autoScrollPaused, parsedLines.size) {
        if (autoScrollPaused || viewportHeightPx <= 0 || activeIndex !in parsedLines.indices) {
            return@LaunchedEffect
        }
        val measuredHeight = listState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.index == activeIndex }
            ?.size
        val centerOffset = computeCenterScrollOffset(measuredHeight ?: estimatedHalfLinePx)
        val jumpDistance = if (lastCenteredIndex < 0) Int.MAX_VALUE else abs(activeIndex - lastCenteredIndex)

        if (jumpDistance > INSTANT_JUMP_LINE_THRESHOLD) {
            listState.scrollToItem(index = activeIndex, scrollOffset = centerOffset)
            // Fine-tune once the newly jumped item is measured in layoutInfo.
            val postJumpHeight = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == activeIndex }
                ?.size
            if (postJumpHeight != null) {
                val exactOffset = computeCenterScrollOffset(postJumpHeight)
                if (abs(exactOffset - centerOffset) > 2) {
                    listState.scrollToItem(index = activeIndex, scrollOffset = exactOffset)
                }
            }
        } else {
            listState.animateScrollToItem(index = activeIndex, scrollOffset = centerOffset)
        }
        lastCenteredIndex = activeIndex
    }

    val halfViewportDp = remember(viewportHeightPx, density) {
        with(density) { (viewportHeightPx / 2f).toDp() }
    }
    val edgeFadeBrush = remember {
        Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.16f to Color.Black,
            0.84f to Color.Black,
            1.0f to Color.Transparent
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewportHeightPx = it.height }
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                drawRect(brush = edgeFadeBrush, blendMode = BlendMode.DstIn)
            }
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = halfViewportDp,
                bottom = halfViewportDp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            itemsIndexed(
                items = parsedLines,
                key = { index, line -> "$index-${line.timestampMs}" }
            ) { index, line ->
                val isActive = index == activeIndex
                val hasWordSync = line.hasExplicitSyllables && line.hasSyllables
                // Only the active word-synced line reads posState so inactive rows stay static.
                val rowPositionMs = if (isActive && hasWordSync) posState.value else 0L

                val alpha by animateFloatAsState(
                    targetValue = if (isActive) 1.0f else 0.56f,
                    animationSpec = tween(durationMillis = 220),
                    label = "artLyricAlpha"
                )
                val scale by animateFloatAsState(
                    targetValue = if (isActive) 1.0f else 0.88f,
                    animationSpec = tween(durationMillis = 220),
                    label = "artLyricScale"
                )

                val hasTranslation = !line.translation.isNullOrBlank()
                val hasRomanized = !line.romanized.isNullOrBlank()
                val isTranslationReplacing = translationMode == LyricDisplayMode.REPLACE && hasTranslation
                val isRomanizationReplacing = !isTranslationReplacing && romanizationMode == LyricDisplayMode.REPLACE && hasRomanized

                val displayText = when {
                    isTranslationReplacing -> line.translation!!
                    isRomanizationReplacing -> line.romanized!!
                    else -> line.text
                }

                val activeFontSize = (20f * fontScale).coerceIn(14f, 30f)
                val sublineFontSize = (13.5f * fontScale).coerceIn(11f, 20f)
                val lineShadow = if (isActive) activeShadow else inactiveShadow

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSeek(line.timestampMs) }
                        .graphicsLayer {
                            this.alpha = alpha
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin.Center
                        }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (hasWordSync && !isTranslationReplacing) {
                        val annotated = if (isRomanizationReplacing) {
                            WordSyncedLyricsHelper.buildRomanizedSyncedAnnotatedString(
                                line = line,
                                currentPosMs = rowPositionMs,
                                isActive = isActive,
                                activeColor = Color.White,
                                upcomingColor = Color.White.copy(alpha = 0.55f),
                                inactiveColor = Color.White,
                                fontSize = activeFontSize.sp,
                                fontWeightNormal = FontWeight.Bold,
                                fontWeightCurrent = FontWeight.Bold
                            )
                        } else {
                            WordSyncedLyricsHelper.buildSyllableSyncedAnnotatedString(
                                syllables = line.syllables,
                                currentPosMs = rowPositionMs,
                                isActive = isActive,
                                useRomanized = false,
                                activeColor = Color.White,
                                upcomingColor = Color.White.copy(alpha = 0.55f),
                                inactiveColor = Color.White,
                                fontSize = activeFontSize.sp,
                                fontWeightNormal = FontWeight.Bold,
                                fontWeightCurrent = FontWeight.Bold
                            )
                        }
                        Text(
                            text = annotated,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = activeFontSize.sp,
                                lineHeight = (activeFontSize * 1.28f).sp,
                                fontFamily = FontFamily.SansSerif,
                                shadow = lineShadow
                            ),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = displayText,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = activeFontSize.sp,
                                lineHeight = (activeFontSize * 1.28f).sp,
                                fontFamily = FontFamily.SansSerif,
                                shadow = lineShadow
                            ),
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    val showRomanizationBelow =
                        (romanizationMode == LyricDisplayMode.BELOW ||
                            (romanizationMode == LyricDisplayMode.REPLACE && isTranslationReplacing)) && hasRomanized
                    if (showRomanizationBelow) {
                        Text(
                            text = line.romanized!!,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = sublineFontSize.sp,
                                fontFamily = FontFamily.SansSerif,
                                shadow = inactiveShadow
                            ),
                            color = Color.White.copy(alpha = 0.82f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp)
                        )
                    }

                    val showTranslationBelow = translationMode == LyricDisplayMode.BELOW && hasTranslation
                    if (showTranslationBelow) {
                        Text(
                            text = line.translation!!,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = sublineFontSize.sp,
                                fontFamily = FontFamily.SansSerif,
                                shadow = inactiveShadow
                            ),
                            color = Color.White.copy(alpha = 0.78f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp)
                        )
                    }
                }
            }
        }
    }
}
