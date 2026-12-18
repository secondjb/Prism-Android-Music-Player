package com.secondjb.prism.ui.screens.player

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.secondjb.prism.core.playback.SleepTimerMode
import com.secondjb.prism.core.playback.SleepTimerState
import com.secondjb.prism.core.playback.calculateCustomQueueRemainingSeconds
import com.secondjb.prism.core.playback.calculateTimeBasedSleepTimerSeconds
import com.secondjb.prism.core.playback.calculateTracksSleepTimerRemainingSeconds
import com.secondjb.prism.core.playback.formatSleepTimerEstimate
import com.secondjb.prism.core.playback.formatSleepTimerMinutes
import com.secondjb.prism.core.playback.formatSleepTimerTracks
import com.secondjb.prism.domain.model.RepeatMode
import com.secondjb.prism.domain.model.Track
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerModal(
    timerState: SleepTimerState,
    currentQueue: List<Track> = emptyList(),
    currentQueueIndex: Int = -1,
    userQueue: List<Track> = emptyList(),
    currentTrackDurationMs: Long = 0L,
    currentTrackPositionMs: Long = 0L,
    repeatMode: RepeatMode = RepeatMode.OFF,
    defaultFinishLastSong: Boolean = timerState.finishLastSong,
    onFinishLastSongChanged: (Boolean) -> Unit = {},
    onStartMinutes: (Int, Boolean, Boolean) -> Unit,
    onStartTracks: (Int, Boolean, Boolean) -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    var isTrackMode by remember { mutableStateOf(timerState.mode == SleepTimerMode.TRACKS) }

    // Defaults: 5 mins for time (0-60 slider where 0 = end of song), 3 tracks for tracks (1-20 slider where 1 = finish this track)
    // True custom values may exceed slider bounds; slider thumb clamps visually while preserving the full value.
    var selectedMinutes by remember {
        mutableIntStateOf(
            if (timerState.isActive && timerState.mode == SleepTimerMode.TIME) {
                if (timerState.waitingForLastSongToFinish) 0
                else maxOf(1, ((timerState.remainingSeconds + 59) / 60).toInt())
            } else {
                5
            }
        )
    }
    var selectedTracks by remember {
        mutableIntStateOf(
            if (timerState.isActive && timerState.mode == SleepTimerMode.TRACKS) {
                maxOf(1, timerState.remainingTracks)
            } else {
                3
            }
        )
    }

    var finishLastSong by remember {
        mutableStateOf(if (timerState.isActive) timerState.finishLastSong else defaultFinishLastSong)
    }
    var playToEndOfQueue by remember { mutableStateOf(timerState.playToEndOfQueue) }
    var isSeekbarExpandedOverQueue by remember { mutableStateOf(false) }

    var showCustomMinutesDialog by remember { mutableStateOf(false) }
    var customMinutesInput by remember { mutableStateOf("") }
    var showCustomTracksDialog by remember { mutableStateOf(false) }
    var customTracksInput by remember { mutableStateOf("") }

    LaunchedEffect(
        timerState.isActive,
        timerState.switchedFromEndOfQueueByRepeatOne,
        timerState.mode,
        timerState.remainingTracks
    ) {
        if (timerState.isActive && timerState.switchedFromEndOfQueueByRepeatOne && timerState.mode == SleepTimerMode.TRACKS) {
            playToEndOfQueue = false
            isSeekbarExpandedOverQueue = false
            isTrackMode = true
            selectedTracks = maxOf(1, timerState.remainingTracks)
        }
    }

    fun estimateTrackDuration(count: Int): String {
        val totalSecs = calculateTracksSleepTimerRemainingSeconds(
            remainingTracks = count,
            userQueue = userQueue,
            queue = currentQueue,
            queueIndex = currentQueueIndex,
            currentTrackDurationMs = currentTrackDurationMs,
            currentTrackPositionMs = currentTrackPositionMs
        )
        return formatSleepTimerEstimate(totalSecs, includeTilde = true, minimumOneMinuteWhenPositive = true)
    }

    // Custom Queue estimation (strictly userQueue tracks PLUS current track progress, NOT the general playlist)
    val userQueueCount = userQueue.size
    val userQueueEstimateStr = remember(userQueue, currentTrackDurationMs, currentTrackPositionMs) {
        val totalSecs = calculateCustomQueueRemainingSeconds(
            userQueue = userQueue,
            currentTrackDurationMs = currentTrackDurationMs,
            currentTrackPositionMs = currentTrackPositionMs
        )
        formatSleepTimerEstimate(totalSecs, includeTilde = true)
    }

    fun triggerAutoStart() {
        if (isTrackMode) {
            onStartTracks(selectedTracks, finishLastSong, playToEndOfQueue)
        } else {
            onStartMinutes(selectedMinutes, finishLastSong, playToEndOfQueue)
        }
    }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val navBarBottomPx = with(density) {
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().toPx()
    }
    val bottomPeekPaddingPx = with(density) { 16.dp.toPx() }
    val contentScrollState = rememberScrollState()

    var fullSheetHeightPx by remember { mutableFloatStateOf(0f) }
    var handleHeightPx by remember { mutableFloatStateOf(0f) }
    var primarySectionHeightPx by remember { mutableFloatStateOf(0f) }
    var isExpanded by remember { mutableStateOf(false) }
    var isDismissing by remember { mutableStateOf(false) }
    var hasAnimatedIn by remember { mutableStateOf(false) }

    val collapsedOffsetPx = (
        fullSheetHeightPx - (handleHeightPx + primarySectionHeightPx + bottomPeekPaddingPx + navBarBottomPx)
        ).coerceAtLeast(0f)

    val offsetY = remember { Animatable(2000f) }
    val scrimAlpha = remember { Animatable(0f) }

    fun dismissWithAnimation() {
        if (isDismissing) return
        isDismissing = true
        scope.launch {
            launch {
                scrimAlpha.animateTo(0f, animationSpec = tween(220))
            }
            val target = if (fullSheetHeightPx > 0f) fullSheetHeightPx else 2000f
            offsetY.animateTo(
                targetValue = target,
                animationSpec = tween(240, easing = FastOutSlowInEasing)
            )
            onDismiss()
        }
    }

    LaunchedEffect(fullSheetHeightPx, handleHeightPx, primarySectionHeightPx) {
        if (isDismissing || fullSheetHeightPx <= 0f || primarySectionHeightPx <= 0f) return@LaunchedEffect
        val targetOffset = if (isExpanded) 0f else collapsedOffsetPx
        if (!hasAnimatedIn) {
            hasAnimatedIn = true
            offsetY.snapTo(fullSheetHeightPx)
            launch {
                scrimAlpha.animateTo(1f, animationSpec = tween(240))
            }
            offsetY.animateTo(
                targetValue = targetOffset,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        } else {
            offsetY.animateTo(
                targetValue = targetOffset,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
    }

    fun settleSheet(velocity: Float) {
        if (isDismissing || fullSheetHeightPx <= 0f) return
        val current = offsetY.value
        val dismissThreshold = collapsedOffsetPx +
            ((fullSheetHeightPx - collapsedOffsetPx) * 0.35f).coerceAtLeast(1f)
        when {
            velocity < -600f && collapsedOffsetPx > 0f -> {
                isExpanded = true
                scope.launch {
                    offsetY.animateTo(0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
                }
            }
            velocity > 600f -> {
                if (isExpanded && current < collapsedOffsetPx && collapsedOffsetPx > 0f) {
                    isExpanded = false
                    scope.launch {
                        offsetY.animateTo(collapsedOffsetPx, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
                    }
                } else {
                    dismissWithAnimation()
                }
            }
            current < collapsedOffsetPx * 0.5f && collapsedOffsetPx > 0f -> {
                isExpanded = true
                scope.launch {
                    offsetY.animateTo(0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
                }
            }
            current > dismissThreshold -> {
                dismissWithAnimation()
            }
            else -> {
                isExpanded = false
                scope.launch {
                    offsetY.animateTo(collapsedOffsetPx, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
                }
            }
        }
    }

    val currentFullSheetHeightPx by rememberUpdatedState(fullSheetHeightPx)
    val currentCollapsedOffsetPx by rememberUpdatedState(collapsedOffsetPx)
    val currentIsDismissing by rememberUpdatedState(isDismissing)
    val currentSettleSheet by rememberUpdatedState(::settleSheet)

    // Coordinates inner verticalScroll with sheet dragging so dragging anywhere in the middle
    // of the expanded sheet collapses or dismisses it when scrolled to the top.
    val sheetNestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || currentIsDismissing || currentFullSheetHeightPx <= 0f) {
                    return Offset.Zero
                }
                val delta = available.y
                if (delta < 0f && offsetY.value > 0f) {
                    val next = (offsetY.value + delta).coerceIn(0f, currentFullSheetHeightPx)
                    val consumed = next - offsetY.value
                    scope.launch { offsetY.snapTo(next) }
                    return Offset(0f, consumed)
                }
                if (delta > 0f && contentScrollState.value == 0) {
                    val next = (offsetY.value + delta).coerceIn(0f, currentFullSheetHeightPx)
                    val consumed = next - offsetY.value
                    scope.launch { offsetY.snapTo(next) }
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || currentIsDismissing || currentFullSheetHeightPx <= 0f) {
                    return Offset.Zero
                }
                val delta = available.y
                if (delta > 0f && contentScrollState.value == 0) {
                    val next = (offsetY.value + delta).coerceIn(0f, currentFullSheetHeightPx)
                    val applied = next - offsetY.value
                    scope.launch { offsetY.snapTo(next) }
                    return Offset(0f, applied)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (currentIsDismissing || currentFullSheetHeightPx <= 0f) return Velocity.Zero
                if (offsetY.value > 0f || (contentScrollState.value == 0 && available.y > 0f)) {
                    currentSettleSheet(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val draggableState = rememberDraggableState { delta ->
        if (!isDismissing && fullSheetHeightPx > 0f) {
            scope.launch {
                val next = (offsetY.value + delta).coerceIn(0f, fullSheetHeightPx)
                offsetY.snapTo(next)
            }
        }
    }

    Dialog(
        onDismissRequest = { dismissWithAnimation() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Scrim background
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BottomSheetDefaults.ScrimColor.copy(alpha = BottomSheetDefaults.ScrimColor.alpha * scrimAlpha.value))
                    .pointerInput(Unit) {
                        detectTapGestures { dismissWithAnimation() }
                    }
            )

            // Expandable modal sheet anchored at bottom
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .offset { IntOffset(x = 0, y = offsetY.value.roundToInt()) }
                    .onSizeChanged { size ->
                        fullSheetHeightPx = size.height.toFloat()
                    }
                    .nestedScroll(sheetNestedScrollConnection)
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = draggableState,
                        onDragStopped = { velocity ->
                            settleSheet(velocity)
                        }
                    ),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    // Drag handle (tap to toggle collapsed/expanded)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { size ->
                                handleHeightPx = size.height.toFloat()
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (collapsedOffsetPx > 0f) {
                                    isExpanded = !isExpanded
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        BottomSheetDefaults.DragHandle()
                    }

                    // Full sheet content (no interior scroll on normal portrait heights)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(contentScrollState, enabled = isExpanded)
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Primary visible group when collapsed: Header + optional Active Banner + Slider Card
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { size ->
                                    primarySectionHeightPx = size.height.toFloat()
                                },
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
            // Header Row: Title, Mode toggle switch ("Time" vs "Tracks"), Action icon button (check or trash), Close icon
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sleep Timer",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Mode Toggle Switch (Time icon vs LibraryMusic icon)
                    Switch(
                        checked = isTrackMode,
                        onCheckedChange = {
                            isTrackMode = it
                            // Do not automatically start timer upon switching views;
                            // only trigger on slider interaction or bottom switch toggles.
                        },
                        thumbContent = {
                            Icon(
                                imageVector = if (isTrackMode) Icons.Filled.LibraryMusic else Icons.Default.Schedule,
                                contentDescription = if (isTrackMode) "Track based" else "Time based",
                                modifier = Modifier.size(SwitchDefaults.IconSize)
                            )
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.primary,
                            checkedTrackColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    )

                    // Action Button & Close Button: no colored background circles, moved close together
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (timerState.isActive) {
                            IconButton(
                                onClick = onCancelTimer,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Clear sleep timer",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    triggerAutoStart()
                                    dismissWithAnimation()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = "Confirm sleep timer",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = { dismissWithAnimation() },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

                // Status Banner if active
                if (timerState.isActive) {
                    ElevatedCard(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val activeMsg = when (timerState.mode) {
                                    SleepTimerMode.TIME -> {
                                        if (timerState.waitingForLastSongToFinish) {
                                            "Finishing current song"
                                        } else {
                                            val mins = maxOf(1L, (timerState.remainingSeconds + 59) / 60)
                                            if (mins == 1L) "Stops in 1 minute" else "Stops in $mins minutes"
                                        }
                                    }
                                    SleepTimerMode.TRACKS -> {
                                        val count = timerState.remainingTracks
                                        if (count == 1) "Stops after current track" else "Stops after $count tracks"
                                    }
                                    SleepTimerMode.END_OF_QUEUE -> "Stops at end of custom queue"
                                }
                                Text(
                                    text = "Active Timer",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                                Text(
                                    text = activeMsg,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                if (timerState.mode == SleepTimerMode.TIME && (timerState.finishLastSong || timerState.waitingForLastSongToFinish)) {
                                    val estSecs = calculateTimeBasedSleepTimerSeconds(
                                        remainingTimerSeconds = timerState.remainingSeconds,
                                        finishLastSong = timerState.finishLastSong,
                                        waitingForLastSongToFinish = timerState.waitingForLastSongToFinish,
                                        userQueue = userQueue,
                                        queue = currentQueue,
                                        queueIndex = currentQueueIndex,
                                        currentTrackDurationMs = currentTrackDurationMs,
                                        currentTrackPositionMs = currentTrackPositionMs,
                                        repeatMode = repeatMode
                                    )
                                    val subtitleText = if (timerState.waitingForLastSongToFinish && estSecs > 0L) {
                                        "Est. ${formatSleepTimerEstimate(estSecs, includeTilde = true, minimumOneMinuteWhenPositive = true)} remaining"
                                    } else {
                                        "Will finish last song"
                                    }
                                    Text(
                                        text = subtitleText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                                    )
                                } else if (timerState.mode == SleepTimerMode.TRACKS && timerState.switchedFromEndOfQueueByRepeatOne) {
                                    Text(
                                        text = "Switched from custom queue (Repeat One is on)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                                    )
                                }
                            }

                            IconButton(
                                onClick = onCancelTimer,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Cancel Timer", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                // Discrete Slider Section (collapses cleanly when overridden by custom queue; tap to reopen)
                val isSeekbarCollapsed = playToEndOfQueue && !isSeekbarExpandedOverQueue
                if (isSeekbarCollapsed) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize()
                            .alpha(0.68f)
                            .clickable { isSeekbarExpandedOverQueue = true },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (isTrackMode) Icons.Filled.LibraryMusic else Icons.Default.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                val currentSummary = if (isTrackMode) {
                                    formatSleepTimerTracks(selectedTracks)
                                } else {
                                    formatSleepTimerMinutes(selectedMinutes)
                                }
                                Text(
                                    text = "Timer slider ($currentSummary)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Overridden by custom queue • Tap to reopen",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = "Reopen timer slider",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize()
                            .heightIn(min = 156.dp)
                            .alpha(if (playToEndOfQueue) 0.58f else 1f),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (isTrackMode) {
                                val isTracksPastMax = selectedTracks > 20
                                val estLabel = estimateTrackDuration(selectedTracks)
                                Text(
                                    text = formatSleepTimerTracks(selectedTracks),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clickable {
                                            customTracksInput = selectedTracks.toString()
                                            showCustomTracksDialog = true
                                        }
                                        .padding(vertical = 2.dp)
                                )
                                val trackSubtitle = when {
                                    isTracksPastMax -> "Est. $estLabel • Tap tracks for custom"
                                    selectedTracks == 1 -> "Stops after current track ($estLabel) • Tap for custom"
                                    selectedTracks == 2 -> "This + next track ($estLabel) • Tap for custom"
                                    else -> "Est. $estLabel • Tap tracks for custom"
                                }
                                Text(
                                    text = trackSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Spacer(Modifier.height(8.dp))

                                val sliderAccentColor = if (isTracksPastMax) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                                Slider(
                                    value = selectedTracks.coerceIn(1, 20).toFloat(),
                                    onValueChange = { selectedTracks = it.roundToInt() },
                                    onValueChangeFinished = {
                                        playToEndOfQueue = false
                                        isSeekbarExpandedOverQueue = false
                                        onStartTracks(selectedTracks, finishLastSong, false)
                                    },
                                    valueRange = 1f..20f,
                                    steps = 18, // 1 track increments from 1 to 20
                                    colors = SliderDefaults.colors(
                                        thumbColor = sliderAccentColor,
                                        activeTrackColor = sliderAccentColor
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (isTracksPastMax) 0.42f else 1f)
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (isTracksPastMax) 0.42f else 1f),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("This track", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("10 tracks", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("20 tracks", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                val isMinutesPastMax = selectedMinutes > 60
                                // Press time to enter custom time!
                                Text(
                                    text = formatSleepTimerMinutes(selectedMinutes),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clickable {
                                            customMinutesInput = if (selectedMinutes > 0) selectedMinutes.toString() else "5"
                                            showCustomMinutesDialog = true
                                        }
                                        .padding(vertical = 2.dp)
                                )
                                val estimatedSecs = if (selectedMinutes > 0 && finishLastSong && !playToEndOfQueue && currentTrackDurationMs > 0L) {
                                    calculateTimeBasedSleepTimerSeconds(
                                        remainingTimerSeconds = selectedMinutes * 60L,
                                        finishLastSong = true,
                                        waitingForLastSongToFinish = false,
                                        userQueue = userQueue,
                                        queue = currentQueue,
                                        queueIndex = currentQueueIndex,
                                        currentTrackDurationMs = currentTrackDurationMs,
                                        currentTrackPositionMs = currentTrackPositionMs,
                                        repeatMode = repeatMode
                                    )
                                } else {
                                    0L
                                }
                                val timeSubtitle = when {
                                    selectedMinutes <= 0 -> "Stops after current song (${estimateTrackDuration(1)})"
                                    isMinutesPastMax && estimatedSecs > selectedMinutes * 60L ->
                                        "Est. ${formatSleepTimerEstimate(estimatedSecs, includeTilde = true)} with last song • Tap for custom"
                                    isMinutesPastMax -> "Tap time to enter custom minutes"
                                    estimatedSecs > selectedMinutes * 60L ->
                                        "Est. ${formatSleepTimerEstimate(estimatedSecs, includeTilde = true)} with last song • Tap for custom"
                                    else -> "Tap time to enter custom minutes"
                                }
                                Text(
                                    text = timeSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Spacer(Modifier.height(8.dp))

                                val sliderAccentColor = if (isMinutesPastMax) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                                // Discrete 1-min increments from 0 (End of song) to 60 mins
                                Slider(
                                    value = selectedMinutes.coerceIn(0, 60).toFloat(),
                                    onValueChange = { selectedMinutes = it.roundToInt() },
                                    onValueChangeFinished = {
                                        playToEndOfQueue = false
                                        isSeekbarExpandedOverQueue = false
                                        onStartMinutes(selectedMinutes, finishLastSong, false)
                                    },
                                    valueRange = 0f..60f,
                                    steps = 59, // 61 positions (0..60) -> 59 intermediate steps
                                    colors = SliderDefaults.colors(
                                        thumbColor = sliderAccentColor,
                                        activeTrackColor = sliderAccentColor
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (isMinutesPastMax) 0.42f else 1f)
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (isMinutesPastMax) 0.42f else 1f),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("End", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("15m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("30m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("60m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                        } // End primary visible group (collapsed height)

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // Options: End of Custom Queue (top) & Finish Last Song Before Stopping (bottom)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Switch 1: Play to End of Custom Queue (Uses userQueue!)
                    val togglePlayToEndOfQueue: (Boolean) -> Unit = { enabled ->
                        playToEndOfQueue = enabled
                        isSeekbarExpandedOverQueue = false
                        triggerAutoStart()
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { togglePlayToEndOfQueue(!playToEndOfQueue) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Play to end of custom queue",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val queueText = when {
                                    repeatMode == RepeatMode.ONE ->
                                        "Repeat One is on — will finish current song once"
                                    userQueueCount > 0 ->
                                        "Stop after custom queue ends ($userQueueCount tracks remaining, $userQueueEstimateStr)"
                                    else ->
                                        "Custom queue is empty (add songs via 'Play Next' or 'Add to Queue')"
                                }
                                Text(
                                    text = queueText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = playToEndOfQueue,
                                onCheckedChange = togglePlayToEndOfQueue,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.primary,
                                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer
                                )
                            )
                        }
                    }

                    // Switch 2 (Bottom): Finish Last Song Before Stopping (persisted; grayed out when overridden by end of custom queue)
                    val isFinishLastSongOverridden = playToEndOfQueue
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (isFinishLastSongOverridden) 0.52f else 1f)
                            .clickable {
                                val next = !finishLastSong
                                finishLastSong = next
                                onFinishLastSongChanged(next)
                                triggerAutoStart()
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Finish last song before stopping",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isFinishLastSongOverridden) {
                                        "Overridden by end of custom queue"
                                    } else {
                                        "Let current song play out completely before turning off"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = if (isFinishLastSongOverridden) 1 else 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = finishLastSong,
                                onCheckedChange = {
                                    finishLastSong = it
                                    onFinishLastSongChanged(it)
                                    triggerAutoStart()
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.primary,
                                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer
                                )
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
    }

    if (showCustomMinutesDialog) {
        CustomNumberInputDialog(
            title = "Set Custom Minutes",
            label = "Minutes",
            value = customMinutesInput,
            onValueChange = { customMinutesInput = it.filter { ch -> ch.isDigit() } },
            onConfirm = {
                val parsed = customMinutesInput.toIntOrNull()
                if (parsed != null && parsed > 0) {
                    selectedMinutes = parsed
                    playToEndOfQueue = false
                    isSeekbarExpandedOverQueue = false
                    onStartMinutes(parsed, finishLastSong, false)
                    showCustomMinutesDialog = false
                    onDismiss()
                }
            },
            onDismiss = { showCustomMinutesDialog = false }
        )
    }

    if (showCustomTracksDialog) {
        CustomNumberInputDialog(
            title = "Set Custom Tracks",
            label = "Tracks",
            value = customTracksInput,
            onValueChange = { customTracksInput = it.filter { ch -> ch.isDigit() } },
            onConfirm = {
                val parsed = customTracksInput.toIntOrNull()
                if (parsed != null && parsed > 0) {
                    selectedTracks = parsed
                    playToEndOfQueue = false
                    isSeekbarExpandedOverQueue = false
                    onStartTracks(parsed, finishLastSong, false)
                    showCustomTracksDialog = false
                    onDismiss()
                }
            },
            onDismiss = { showCustomTracksDialog = false }
        )
    }
}

@Composable
private fun CustomNumberInputDialog(
    title: String,
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(label) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Start")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
