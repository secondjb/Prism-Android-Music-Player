package com.secondjb.prism.core.playback

import com.secondjb.prism.domain.model.PlaybackState
import com.secondjb.prism.domain.model.RepeatMode
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.domain.playback.PlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class SleepTimerMode {
    TIME,
    TRACKS,
    END_OF_QUEUE
}

data class SleepTimerState(
    val isActive: Boolean = false,
    val mode: SleepTimerMode = SleepTimerMode.TIME,
    val remainingSeconds: Long = 0L,
    val totalSeconds: Long = 0L,
    val remainingTracks: Int = 0,
    val finishLastSong: Boolean = false,
    val playToEndOfQueue: Boolean = false,
    val waitingForLastSongToFinish: Boolean = false,
    val switchedFromEndOfQueueByRepeatOne: Boolean = false
)

class SleepTimerManager(
    private val playbackController: PlaybackController,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
) {
    private val _timerState = MutableStateFlow(SleepTimerState())
    val timerState: StateFlow<SleepTimerState> = _timerState.asStateFlow()

    private var countdownJob: Job? = null
    private var cutoffJob: Job? = null
    private var scheduledCutoffTrackKey: String? = null
    private var scheduledCutoffTargetMs: Long = 0L
    private var lastObservedTrackKey: String? = null
    private var lastObservedPositionMs: Long = 0L
    private var lastObservedDurationMs: Long = 0L
    private var lastObservedState: PlaybackState? = null

    var isDrivenExternally: Boolean = false

    var onStopPlaybackCallback: (() -> Unit)? = null
    var onStartSleepTimerCallback: ((SleepTimerMode, Long) -> Unit)? = null
    var onCancelSleepTimerCallback: (() -> Unit)? = null

    init {
        // Observe playback controller state changes (active for standalone use & unit tests)
        scope.launch {
            playbackController.playbackState.collect { state ->
                if (!isDrivenExternally) {
                    handlePlaybackStateUpdate(state)
                }
            }
        }
    }

    private fun getTrackKey(track: Track?): String? {
        if (track == null) return null
        var title = track.title.trim().lowercase()
        title = title.replace(TRACK_PREFIX_REGEX, "")
        if (title.isNotEmpty()) {
            return title
        }
        val uriFilename = (track.filePath ?: track.uri).substringAfterLast('/').substringAfterLast('\\').trim().lowercase()
        val cleanFilename = uriFilename.replace(TRACK_PREFIX_REGEX, "")
        if (cleanFilename.isNotEmpty()) {
            return cleanFilename
        }
        return track.id
    }

    private fun isOnLastTrackForTimer(state: PlaybackState, timer: SleepTimerState): Boolean {
        if (!timer.isActive) return false
        if (timer.waitingForLastSongToFinish) return true
        if (timer.mode == SleepTimerMode.TRACKS && timer.remainingTracks <= 1) return true
        if (timer.mode == SleepTimerMode.END_OF_QUEUE) {
            return state.userQueue.isEmpty()
        }
        return false
    }

    private fun switchEndOfQueueToFinishCurrentSong(state: PlaybackState, finishLastSong: Boolean = _timerState.value.finishLastSong) {
        lastObservedTrackKey = getTrackKey(state.currentTrack)
        lastObservedPositionMs = state.positionMs
        lastObservedDurationMs = state.durationMs
        _timerState.value = SleepTimerState(
            isActive = true,
            mode = SleepTimerMode.TRACKS,
            remainingTracks = 1,
            finishLastSong = finishLastSong,
            playToEndOfQueue = false,
            switchedFromEndOfQueueByRepeatOne = true
        )
        onStartSleepTimerCallback?.invoke(SleepTimerMode.TRACKS, 1L)
    }

    private fun scheduleCutoffTimerIfNeeded(
        state: PlaybackState,
        trackKey: String?,
        timer: SleepTimerState
    ) {
        if (!timer.isActive || !state.isPlaying || !isOnLastTrackForTimer(state, timer) || state.durationMs <= 0L || trackKey == null) {
            cutoffJob?.cancel()
            cutoffJob = null
            scheduledCutoffTrackKey = null
            scheduledCutoffTargetMs = 0L
            return
        }

        val remainingToCutoffMs = (state.durationMs - 1200L - state.positionMs).coerceAtLeast(0L)
        if (remainingToCutoffMs == 0L) {
            stopPlayback(advanceToNextPaused = true)
            return
        }

        val nowMs = System.nanoTime() / 1_000_000L
        val targetMs = nowMs + remainingToCutoffMs
        if (cutoffJob?.isActive == true &&
            scheduledCutoffTrackKey == trackKey &&
            kotlin.math.abs(targetMs - scheduledCutoffTargetMs) <= 800L
        ) {
            return
        }

        cutoffJob?.cancel()
        scheduledCutoffTrackKey = trackKey
        scheduledCutoffTargetMs = targetMs
        cutoffJob = scope.launch {
            delay(remainingToCutoffMs)
            if (isActive && _timerState.value.isActive) {
                stopPlayback(advanceToNextPaused = true)
            }
        }
    }

    fun handlePlaybackStateUpdate(state: PlaybackState) {
        val prevState = lastObservedState
        lastObservedState = state

        val activeBeforeRepeatCheck = _timerState.value
        if (activeBeforeRepeatCheck.isActive &&
            activeBeforeRepeatCheck.mode == SleepTimerMode.END_OF_QUEUE &&
            state.repeatMode == RepeatMode.ONE
        ) {
            switchEndOfQueueToFinishCurrentSong(state)
        }

        val currentTrack = state.currentTrack ?: return
        val currentTrackKey = getTrackKey(currentTrack) ?: return

        val current = _timerState.value
        if (current.isActive && isOnLastTrackForTimer(state, current)) {
            // If song is within 1200ms of finishing, advance to next song paused before transition leaks audio
            if (state.durationMs > 0 && state.positionMs >= (state.durationMs - 1200L).coerceAtLeast(0L)) {
                stopPlayback(advanceToNextPaused = true)
                return
            }
        }

        val trackChanged = lastObservedTrackKey != null && lastObservedTrackKey != currentTrackKey
        val repeatOneWrapped = !trackChanged &&
            lastObservedTrackKey == currentTrackKey &&
            state.repeatMode == RepeatMode.ONE &&
            state.isPlaying &&
            lastObservedDurationMs > 5000L &&
            lastObservedPositionMs >= (lastObservedDurationMs - 3000L) &&
            state.positionMs < 1500L
        if (trackChanged || repeatOneWrapped) {
            onTrackFinished(prevState, didTrackChange = trackChanged)
        }
        lastObservedTrackKey = currentTrackKey
        lastObservedPositionMs = state.positionMs
        lastObservedDurationMs = state.durationMs
        scheduleCutoffTimerIfNeeded(state, currentTrackKey, _timerState.value)
    }

    fun startTimerByMinutes(
        minutes: Int,
        finishLastSong: Boolean = false,
        playToEndOfQueue: Boolean = false
    ) {
        if (playToEndOfQueue) {
            cancelTimer()
            val currentState = lastObservedState ?: playbackController.playbackState.value
            lastObservedState = currentState
            lastObservedTrackKey = getTrackKey(currentState.currentTrack)
            lastObservedPositionMs = currentState.positionMs
            lastObservedDurationMs = currentState.durationMs
            if (currentState.repeatMode == RepeatMode.ONE) {
                switchEndOfQueueToFinishCurrentSong(currentState, finishLastSong = finishLastSong)
                scheduleCutoffTimerIfNeeded(currentState, lastObservedTrackKey, _timerState.value)
                return
            }
            _timerState.value = SleepTimerState(
                isActive = true,
                mode = SleepTimerMode.END_OF_QUEUE,
                finishLastSong = finishLastSong,
                playToEndOfQueue = true
            )
            scheduleCutoffTimerIfNeeded(currentState, lastObservedTrackKey, _timerState.value)
            return
        }

        if (minutes <= 0) {
            startTimerByTracks(tracksCount = 1, finishLastSong = finishLastSong, playToEndOfQueue = false)
            return
        }

        cancelTimer()
        val totalSecs = (minutes * 60).toLong()

        _timerState.value = SleepTimerState(
            isActive = true,
            mode = SleepTimerMode.TIME,
            remainingSeconds = totalSecs,
            totalSeconds = totalSecs,
            finishLastSong = finishLastSong,
            playToEndOfQueue = false
        )
        onStartSleepTimerCallback?.invoke(SleepTimerMode.TIME, minutes.toLong())

        countdownJob = scope.launch {
            while (isActive && _timerState.value.remainingSeconds > 0) {
                delay(1000L)
                _timerState.update { curr ->
                    if (curr.remainingSeconds > 1) {
                        curr.copy(remainingSeconds = curr.remainingSeconds - 1)
                    } else {
                        curr.copy(remainingSeconds = 0)
                    }
                }
            }

            // Time reached 0
            val current = _timerState.value
            if (current.finishLastSong) {
                _timerState.update { it.copy(waitingForLastSongToFinish = true) }
                val state = lastObservedState ?: playbackController.playbackState.value
                scheduleCutoffTimerIfNeeded(state, getTrackKey(state.currentTrack), _timerState.value)
            } else {
                stopPlayback()
            }
        }
    }

    fun startTimerByTracks(
        tracksCount: Int,
        finishLastSong: Boolean = false,
        playToEndOfQueue: Boolean = false
    ) {
        cancelTimer()

        // Snapshot current track key so we only count down when a track actually finishes
        val currentState = lastObservedState ?: playbackController.playbackState.value
        lastObservedState = currentState
        val currentTrack = currentState.currentTrack
        lastObservedTrackKey = getTrackKey(currentTrack)
        lastObservedPositionMs = currentState.positionMs
        lastObservedDurationMs = currentState.durationMs

        if (playToEndOfQueue && currentState.repeatMode == RepeatMode.ONE) {
            switchEndOfQueueToFinishCurrentSong(currentState, finishLastSong = finishLastSong)
            scheduleCutoffTimerIfNeeded(currentState, lastObservedTrackKey, _timerState.value)
            return
        }

        _timerState.value = SleepTimerState(
            isActive = true,
            mode = if (playToEndOfQueue) SleepTimerMode.END_OF_QUEUE else SleepTimerMode.TRACKS,
            remainingTracks = tracksCount,
            finishLastSong = finishLastSong,
            playToEndOfQueue = playToEndOfQueue
        )
        onStartSleepTimerCallback?.invoke(SleepTimerMode.TRACKS, tracksCount.toLong())
        scheduleCutoffTimerIfNeeded(currentState, lastObservedTrackKey, _timerState.value)
    }

    fun cancelTimer() {
        countdownJob?.cancel()
        countdownJob = null
        cutoffJob?.cancel()
        cutoffJob = null
        scheduledCutoffTrackKey = null
        scheduledCutoffTargetMs = 0L
        lastObservedTrackKey = null
        lastObservedPositionMs = 0L
        lastObservedDurationMs = 0L
        _timerState.value = SleepTimerState()
        onCancelSleepTimerCallback?.invoke()
    }

    private fun onTrackFinished(prevState: PlaybackState?, didTrackChange: Boolean = true) {
        val current = _timerState.value
        if (!current.isActive) return

        if (current.waitingForLastSongToFinish) {
            stopPlayback(advanceToNextPaused = !didTrackChange, resetPositionToZero = didTrackChange)
            return
        }

        if (current.mode == SleepTimerMode.TRACKS) {
            val updatedTracks = current.remainingTracks - 1
            if (updatedTracks <= 0) {
                stopPlayback(advanceToNextPaused = !didTrackChange, resetPositionToZero = didTrackChange)
            } else {
                _timerState.update { it.copy(remainingTracks = updatedTracks) }
            }
            return
        }

        if (current.mode == SleepTimerMode.END_OF_QUEUE || current.playToEndOfQueue) {
            // If userQueue was already empty before this transition, the last custom-queue track just finished.
            if (prevState == null || prevState.userQueue.isEmpty()) {
                stopPlayback(advanceToNextPaused = !didTrackChange, resetPositionToZero = didTrackChange)
                return
            }
        }
    }

    private fun stopPlayback(
        advanceToNextPaused: Boolean = false,
        resetPositionToZero: Boolean = false
    ) {
        cancelTimer()
        when {
            advanceToNextPaused -> playbackController.advanceToNextPaused()
            resetPositionToZero -> {
                playbackController.pause()
                playbackController.seekTo(0L)
            }
            else -> playbackController.pause()
        }
        onStopPlaybackCallback?.invoke()
    }

    fun release() {
        countdownJob?.cancel()
        countdownJob = null
        cutoffJob?.cancel()
        cutoffJob = null
        scope.cancel()
    }

    companion object {
        private val TRACK_PREFIX_REGEX = Regex("""^\d{1,3}[\s.\-_]+""")
    }
}

/**
 * Calculates remaining playback duration in seconds for the custom queue (`userQueue`)
 * plus the remaining time of the currently playing track.
 */
fun calculateCustomQueueRemainingSeconds(
    userQueue: List<Track>,
    currentTrackDurationMs: Long,
    currentTrackPositionMs: Long
): Long {
    val currentTrackRemainingSecs =
        (currentTrackDurationMs - currentTrackPositionMs).coerceAtLeast(0L) / 1000L
    return currentTrackRemainingSecs + userQueue.sumOf { it.durationSecs }
}

/**
 * Calculates estimated remaining playback duration in seconds for a track-count sleep timer,
 * accounting for the current track's remaining duration, `userQueue`, and upcoming `queue` tracks.
 */
fun calculateTracksSleepTimerRemainingSeconds(
    remainingTracks: Int,
    userQueue: List<Track>,
    queue: List<Track>,
    queueIndex: Int,
    currentTrackDurationMs: Long,
    currentTrackPositionMs: Long,
    fallbackTrackDurationSecs: Long = 210L
): Long {
    if (remainingTracks <= 0) return 0L
    val currentTrackRemainingSecs = if (currentTrackDurationMs > 0L) {
        (currentTrackDurationMs - currentTrackPositionMs).coerceAtLeast(0L) / 1000L
    } else {
        fallbackTrackDurationSecs
    }
    if (remainingTracks == 1) return currentTrackRemainingSecs

    val upcomingNeeded = remainingTracks - 1
    val contextUpcoming = if (queueIndex >= 0) queue.drop(queueIndex + 1) else queue
    val upcomingPool = userQueue + contextUpcoming
    val taken = upcomingPool.take(upcomingNeeded)
    var totalSecs = currentTrackRemainingSecs + taken.sumOf {
        if (it.durationSecs > 0L) it.durationSecs else fallbackTrackDurationSecs
    }
    if (taken.size < upcomingNeeded) {
        totalSecs += (upcomingNeeded - taken.size) * fallbackTrackDurationSecs
    }
    return totalSecs
}

/**
 * Estimates total seconds until playback actually stops for a time-based sleep timer.
 * When [finishLastSong] is true (or [waitingForLastSongToFinish] is true), extends the estimate
 * to the end of whichever track will be playing when the countdown expires.
 */
fun calculateTimeBasedSleepTimerSeconds(
    remainingTimerSeconds: Long,
    finishLastSong: Boolean,
    waitingForLastSongToFinish: Boolean,
    userQueue: List<Track>,
    queue: List<Track>,
    queueIndex: Int,
    currentTrackDurationMs: Long,
    currentTrackPositionMs: Long,
    repeatMode: RepeatMode = RepeatMode.OFF
): Long {
    val currentRemainingSecs = if (currentTrackDurationMs > 0L) {
        (currentTrackDurationMs - currentTrackPositionMs).coerceAtLeast(0L) / 1000L
    } else {
        0L
    }

    if (waitingForLastSongToFinish) {
        return currentRemainingSecs
    }
    if (!finishLastSong) {
        return if (remainingTimerSeconds <= 0L) currentRemainingSecs else remainingTimerSeconds
    }
    if (remainingTimerSeconds <= 0L) {
        return currentRemainingSecs
    }
    if (currentTrackDurationMs <= 0L) {
        return remainingTimerSeconds
    }

    var elapsedSecs = currentRemainingSecs
    if (elapsedSecs >= remainingTimerSeconds) {
        return elapsedSecs
    }

    if (repeatMode == RepeatMode.ONE) {
        val trackSecs = currentTrackDurationMs / 1000L
        if (trackSecs <= 0L) return remainingTimerSeconds
        val needed = remainingTimerSeconds - elapsedSecs
        val cycles = (needed + trackSecs - 1L) / trackSecs
        return elapsedSecs + cycles * trackSecs
    }

    val contextUpcoming = if (queueIndex >= 0) queue.drop(queueIndex + 1) else emptyList()
    val upcoming = userQueue + contextUpcoming
    for (track in upcoming) {
        val secs = track.durationSecs
        if (secs > 0L) {
            elapsedSecs += secs
            if (elapsedSecs >= remainingTimerSeconds) return elapsedSecs
        }
    }

    if (repeatMode == RepeatMode.ALL && queue.isNotEmpty()) {
        val queueTotalSecs = queue.sumOf { it.durationSecs }
        if (queueTotalSecs > 0L) {
            val remainingNeeded = remainingTimerSeconds - elapsedSecs
            val fullCycles = remainingNeeded / queueTotalSecs
            elapsedSecs += fullCycles * queueTotalSecs
            if (elapsedSecs >= remainingTimerSeconds) return elapsedSecs
            for (track in queue) {
                val secs = track.durationSecs
                if (secs > 0L) {
                    elapsedSecs += secs
                    if (elapsedSecs >= remainingTimerSeconds) return elapsedSecs
                }
            }
        }
    }

    return maxOf(remainingTimerSeconds, elapsedSecs)
}

/**
 * Formats an estimated sleep timer duration in seconds into a compact display label (e.g. "~5m", "1h 15m").
 */
fun formatSleepTimerEstimate(
    totalSeconds: Long,
    includeTilde: Boolean = true,
    minimumOneMinuteWhenPositive: Boolean = false
): String {
    if (totalSeconds <= 0L) return "0m"
    val rawMins = (totalSeconds + 30L) / 60L
    val mins = if (minimumOneMinuteWhenPositive) maxOf(1L, rawMins) else rawMins
    val prefix = if (includeTilde) "~" else ""
    return if (mins < 60L) {
        "${prefix}${mins}m"
    } else {
        val hrs = mins / 60L
        val rem = mins % 60L
        if (rem == 0L) "${prefix}${hrs}h" else "${prefix}${hrs}h ${rem}m"
    }
}

/**
 * Formats a minute duration for the Sleep Timer slider/modal header (e.g. "End of song", "5 minutes", "1 hr 30 mins").
 */
fun formatSleepTimerMinutes(minutes: Int): String = when {
    minutes <= 0 -> "End of song"
    minutes == 1 -> "1 minute"
    minutes < 60 -> "$minutes minutes"
    else -> {
        val hrs = minutes / 60
        val rem = minutes % 60
        if (rem == 0) {
            if (hrs == 1) "1 hour" else "$hrs hours"
        } else {
            val minUnit = if (rem == 1) "min" else "mins"
            "$hrs hr $rem $minUnit"
        }
    }
}

/**
 * Formats a track count for the Sleep Timer slider/modal header (e.g. "Finish this track", "3 tracks").
 */
fun formatSleepTimerTracks(tracks: Int): String =
    if (tracks <= 1) "Finish this track" else "$tracks tracks"
