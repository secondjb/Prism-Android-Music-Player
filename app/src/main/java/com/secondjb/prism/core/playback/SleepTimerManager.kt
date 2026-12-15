package com.secondjb.prism.core.playback

import com.secondjb.prism.domain.model.PlaybackState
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
    val waitingForLastSongToFinish: Boolean = false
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
            val localEngine = playbackController as? LocalPlaybackEngine
            val hasCustomQueue = (localEngine?.customQueueIds?.isNotEmpty() == true) || state.userQueue.isNotEmpty()
            val customQueueRemaining = if (hasCustomQueue) {
                state.userQueue.size + 1
            } else {
                (state.queue.size - state.queueIndex).coerceAtLeast(1)
            }
            if (customQueueRemaining <= 1) return true
        }
        return false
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
            stopPlayback()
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
                stopPlayback()
            }
        }
    }

    fun handlePlaybackStateUpdate(state: PlaybackState) {
        lastObservedState = state
        val currentTrack = state.currentTrack ?: return
        val currentTrackKey = getTrackKey(currentTrack) ?: return

        val current = _timerState.value
        if (current.isActive && isOnLastTrackForTimer(state, current)) {
            // If song is within 1200ms of finishing, stop playback before transition leaks audio
            if (state.durationMs > 0 && state.positionMs >= (state.durationMs - 1200L).coerceAtLeast(0L)) {
                stopPlayback()
                return
            }
        }

        if (lastObservedTrackKey != null && lastObservedTrackKey != currentTrackKey) {
            // Track transitioned!
            onTrackFinished()
        }
        lastObservedTrackKey = currentTrackKey
        scheduleCutoffTimerIfNeeded(state, currentTrackKey, _timerState.value)
    }

    fun startTimerByMinutes(
        minutes: Int,
        finishLastSong: Boolean = false,
        playToEndOfQueue: Boolean = false
    ) {
        cancelTimer()
        val totalSecs = (minutes * 60).toLong()

        _timerState.value = SleepTimerState(
            isActive = true,
            mode = if (playToEndOfQueue) SleepTimerMode.END_OF_QUEUE else SleepTimerMode.TIME,
            remainingSeconds = totalSecs,
            totalSeconds = totalSecs,
            finishLastSong = finishLastSong,
            playToEndOfQueue = playToEndOfQueue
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
        val currentTrack = currentState.currentTrack
        lastObservedTrackKey = getTrackKey(currentTrack)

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
        _timerState.value = SleepTimerState()
        onCancelSleepTimerCallback?.invoke()
    }

    private fun onTrackFinished() {
        val current = _timerState.value
        if (!current.isActive) return

        if (current.waitingForLastSongToFinish) {
            stopPlayback()
            return
        }

        if (current.mode == SleepTimerMode.TRACKS) {
            val updatedTracks = current.remainingTracks - 1
            if (updatedTracks <= 0) {
                stopPlayback()
            } else {
                _timerState.update { it.copy(remainingTracks = updatedTracks) }
            }
            return
        }

        if (current.playToEndOfQueue) {
            val localEngine = playbackController as? LocalPlaybackEngine
            val queue = playbackController.playbackState.value.queue
            val queueIdx = playbackController.playbackState.value.queueIndex

            // If user added specific custom queue tracks and we're at or past the end of the custom queue
            if (localEngine != null && localEngine.customQueueIds.isNotEmpty()) {
                val currentTrack = playbackController.playbackState.value.currentTrack
                if (currentTrack != null && !localEngine.customQueueIds.contains(currentTrack.id)) {
                    stopPlayback()
                    return
                }
            } else if (queueIdx >= queue.lastIndex) {
                stopPlayback()
                return
            }
        }
    }

    private fun stopPlayback() {
        cancelTimer()
        playbackController.pause()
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
