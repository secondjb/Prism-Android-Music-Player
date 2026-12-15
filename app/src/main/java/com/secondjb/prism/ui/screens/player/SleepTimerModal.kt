package com.secondjb.prism.ui.screens.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.secondjb.prism.core.playback.SleepTimerMode
import com.secondjb.prism.core.playback.SleepTimerState
import com.secondjb.prism.core.playback.calculateCustomQueueRemainingSeconds
import com.secondjb.prism.core.playback.calculateTimeBasedSleepTimerSeconds
import com.secondjb.prism.core.playback.calculateTracksSleepTimerRemainingSeconds
import com.secondjb.prism.core.playback.formatSleepTimerEstimate
import com.secondjb.prism.domain.model.RepeatMode
import com.secondjb.prism.domain.model.Track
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isTrackMode by remember { mutableStateOf(timerState.mode == SleepTimerMode.TRACKS) }

    // Defaults: 5 mins for time (0-60 where 0 = end of song), 3 tracks for tracks (1-20 where 1 = finish this track)
    var minutesSlider by remember {
        mutableFloatStateOf(
            if (timerState.isActive && timerState.mode == SleepTimerMode.TIME) {
                if (timerState.waitingForLastSongToFinish) 0f
                else ((timerState.remainingSeconds + 59) / 60).toFloat().coerceIn(1f, 60f)
            } else {
                5f
            }
        )
    }
    var tracksSlider by remember {
        mutableFloatStateOf(
            if (timerState.isActive && timerState.mode == SleepTimerMode.TRACKS) {
                timerState.remainingTracks.toFloat().coerceIn(1f, 20f)
            } else {
                3f
            }
        )
    }

    var finishLastSong by remember {
        mutableStateOf(if (timerState.isActive) timerState.finishLastSong else defaultFinishLastSong)
    }
    var playToEndOfQueue by remember { mutableStateOf(timerState.playToEndOfQueue) }

    var showCustomInputDialog by remember { mutableStateOf(false) }
    var customMinutesInput by remember { mutableStateOf("") }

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
            onStartTracks(tracksSlider.roundToInt(), finishLastSong, playToEndOfQueue)
        } else {
            onStartMinutes(minutesSlider.roundToInt(), finishLastSong, playToEndOfQueue)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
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
                                    onDismiss()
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
                            onClick = onDismiss,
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

            // Scrollable body capped so only the seekbar (plus active banner if active) shows initially,
            // and the user scrolls to reveal the additional options below.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (timerState.isActive) 292.dp else 200.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                                    val subtitleText = when {
                                        timerState.waitingForLastSongToFinish && estSecs > 0L ->
                                            "Est. ${formatSleepTimerEstimate(estSecs, includeTilde = true, minimumOneMinuteWhenPositive = true)} remaining"
                                        estSecs > timerState.remainingSeconds ->
                                            "Will finish current song (est. ${formatSleepTimerEstimate(estSecs, includeTilde = true)} total)"
                                        else -> "Will finish current song"
                                    }
                                    Text(
                                        text = subtitleText,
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

                // Discrete Slider Section with fixed minHeight to eliminate layout shift when toggling
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 162.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (isTrackMode) {
                            val currentTracks = tracksSlider.roundToInt()
                            val estLabel = estimateTrackDuration(currentTracks)
                            Text(
                                text = if (currentTracks == 1) "Finish this track" else "$currentTracks tracks",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                            val trackSubtitle = when (currentTracks) {
                                1 -> "Stops after current track ($estLabel)"
                                2 -> "This + next track ($estLabel)"
                                else -> "Estimated duration: $estLabel"
                            }
                            Text(
                                text = trackSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(Modifier.height(8.dp))

                            Slider(
                                value = tracksSlider,
                                onValueChange = { tracksSlider = it },
                                onValueChangeFinished = {
                                    onStartTracks(tracksSlider.roundToInt(), finishLastSong, playToEndOfQueue)
                                },
                                valueRange = 1f..20f,
                                steps = 18, // 1 track increments from 1 to 20
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("This track", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("10 tracks", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("20 tracks", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            val currentMins = minutesSlider.roundToInt()
                            val formattedTime = when {
                                currentMins <= 0 -> "End of song"
                                currentMins == 1 -> "1 minute"
                                currentMins < 60 -> "$currentMins minutes"
                                else -> {
                                    val hrs = currentMins / 60
                                    val rem = currentMins % 60
                                    if (rem == 0) if (hrs == 1) "1 hour" else "$hrs hours" else "$hrs hr $rem mins"
                                }
                            }

                            // Press time to enter custom time!
                            Text(
                                text = formattedTime,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clickable {
                                        customMinutesInput = if (currentMins > 0) currentMins.toString() else "5"
                                        showCustomInputDialog = true
                                    }
                                    .padding(vertical = 2.dp)
                            )
                            val timeSubtitle = if (currentMins <= 0) {
                                "Stops after current song (${estimateTrackDuration(1)})"
                            } else if (finishLastSong && !playToEndOfQueue && currentTrackDurationMs > 0L) {
                                val estimatedSecs = calculateTimeBasedSleepTimerSeconds(
                                    remainingTimerSeconds = currentMins * 60L,
                                    finishLastSong = true,
                                    waitingForLastSongToFinish = false,
                                    userQueue = userQueue,
                                    queue = currentQueue,
                                    queueIndex = currentQueueIndex,
                                    currentTrackDurationMs = currentTrackDurationMs,
                                    currentTrackPositionMs = currentTrackPositionMs,
                                    repeatMode = repeatMode
                                )
                                if (estimatedSecs > currentMins * 60L) {
                                    "Est. ${formatSleepTimerEstimate(estimatedSecs, includeTilde = true)} with last song • Tap for custom"
                                } else {
                                    "Tap time to enter custom minutes"
                                }
                            } else {
                                "Tap time to enter custom minutes"
                            }
                            Text(
                                text = timeSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(Modifier.height(8.dp))

                            // Discrete 1-min increments from 0 (End of song) to 60 mins
                            Slider(
                                value = minutesSlider,
                                onValueChange = { minutesSlider = it },
                                onValueChangeFinished = {
                                    onStartMinutes(minutesSlider.roundToInt(), finishLastSong, playToEndOfQueue)
                                },
                                valueRange = 0f..60f,
                                steps = 59, // 61 positions (0..60) -> 59 intermediate steps
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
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

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // Options: End of Custom Queue (top) & Finish Last Song Before Stopping (bottom)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Switch 1: Play to End of Custom Queue (Uses userQueue!)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                playToEndOfQueue = !playToEndOfQueue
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
                                    text = "Play to end of custom queue",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val queueText = if (userQueueCount > 0) {
                                    "Stop after custom queue ends ($userQueueCount tracks remaining, $userQueueEstimateStr)"
                                } else {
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
                                onCheckedChange = {
                                    playToEndOfQueue = it
                                    triggerAutoStart()
                                },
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

                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showCustomInputDialog) {
        AlertDialog(
            onDismissRequest = { showCustomInputDialog = false },
            title = { Text("Set Custom Minutes") },
            text = {
                OutlinedTextField(
                    value = customMinutesInput,
                    onValueChange = { customMinutesInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Minutes") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = customMinutesInput.toIntOrNull()
                        if (parsed != null && parsed > 0) {
                            minutesSlider = parsed.coerceIn(1, 60).toFloat()
                            onStartMinutes(parsed, finishLastSong, playToEndOfQueue)
                            showCustomInputDialog = false
                            onDismiss()
                        }
                    }
                ) {
                    Text("Start")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomInputDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
