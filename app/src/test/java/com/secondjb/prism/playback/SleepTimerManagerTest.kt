package com.secondjb.prism.playback

import com.secondjb.prism.core.playback.SleepTimerManager
import com.secondjb.prism.core.playback.SleepTimerMode
import com.secondjb.prism.core.playback.calculateCustomQueueRemainingSeconds
import com.secondjb.prism.core.playback.calculateTimeBasedSleepTimerSeconds
import com.secondjb.prism.core.playback.calculateTracksSleepTimerRemainingSeconds
import com.secondjb.prism.core.playback.formatSleepTimerEstimate
import com.secondjb.prism.core.playback.formatSleepTimerMinutes
import com.secondjb.prism.core.playback.formatSleepTimerTracks
import com.secondjb.prism.domain.model.PlaybackState
import com.secondjb.prism.domain.model.RepeatMode
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.domain.playback.PlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FakePlaybackController : PlaybackController {
    private val _playbackState = MutableStateFlow(PlaybackState())
    override val playbackState: StateFlow<PlaybackState> = _playbackState

    var pauseCalled = false
    var playCalled = false
    var advanceToNextPausedCalled = false
    val seekToPositions = mutableListOf<Long>()
    val queueList = mutableListOf<Track>()

    override fun playTrack(track: Track, queue: List<Track>, startIndex: Int) {
        queueList.clear()
        queueList.addAll(queue)
        _playbackState.value = _playbackState.value.copy(
            currentTrack = track,
            queue = queue,
            queueIndex = startIndex.coerceAtLeast(0),
            isPlaying = true
        )
    }

    override fun togglePlayPause() {}
    override fun play() { playCalled = true }
    override fun pause() {
        pauseCalled = true
        _playbackState.value = _playbackState.value.copy(isPlaying = false)
    }
    override fun seekTo(positionMs: Long) {
        seekToPositions.add(positionMs)
        _playbackState.value = _playbackState.value.copy(positionMs = positionMs)
    }
    override fun skipNext() {}
    override fun advanceToNextPaused() {
        advanceToNextPausedCalled = true
        pauseCalled = true
        val state = _playbackState.value
        val nextIdx = state.queueIndex + 1
        val nextTrack = state.userQueue.firstOrNull() ?: state.queue.getOrNull(nextIdx)
        _playbackState.value = if (nextTrack != null) {
            state.copy(
                currentTrack = nextTrack,
                queueIndex = if (state.userQueue.isEmpty()) nextIdx else state.queueIndex,
                userQueue = if (state.userQueue.isNotEmpty()) state.userQueue.drop(1) else state.userQueue,
                positionMs = 0L,
                durationMs = nextTrack.durationMs,
                isPlaying = false
            )
        } else {
            state.copy(positionMs = 0L, isPlaying = false)
        }
    }
    override fun skipPrevious() {}
    override fun setRepeatMode(mode: RepeatMode) {}
    override fun toggleShuffle() {}
    override fun setVolume(volume: Float) {}
    override fun addToQueue(track: Track) { queueList.add(track) }
    override fun playNext(track: Track) { queueList.add(0, track) }
    override fun removeFromQueue(index: Int) {}
    override fun reorderQueue(fromIndex: Int, toIndex: Int) {}
    override fun clearQueue() { queueList.clear() }

    fun transitionToTrack(track: Track) {
        _playbackState.value = _playbackState.value.copy(currentTrack = track)
    }

    fun updateState(transform: (PlaybackState) -> PlaybackState) {
        _playbackState.value = transform(_playbackState.value)
    }
}

class SleepTimerManagerTest {

    private lateinit var controller: FakePlaybackController
    private lateinit var manager: SleepTimerManager

    private val track1 = Track(id = "1", uri = "uri1", title = "Track 1", artist = "Artist", album = "Album", durationMs = 180000)
    private val track2 = Track(id = "2", uri = "uri2", title = "Track 2", artist = "Artist", album = "Album", durationMs = 200000)
    private val track3 = Track(id = "3", uri = "uri3", title = "Track 3", artist = "Artist", album = "Album", durationMs = 220000)

    @Before
    fun setup() {
        controller = FakePlaybackController()
        controller.playTrack(track1, listOf(track1, track2, track3))
        manager = SleepTimerManager(controller, CoroutineScope(Dispatchers.Unconfined))
    }

    @Test
    fun testStartTimerByMinutes() {
        manager.startTimerByMinutes(15, finishLastSong = true, playToEndOfQueue = false)
        val state = manager.timerState.value

        assertTrue(state.isActive)
        assertEquals(SleepTimerMode.TIME, state.mode)
        assertEquals(15 * 60L, state.remainingSeconds)
        assertTrue(state.finishLastSong)
        assertFalse(state.playToEndOfQueue)

        manager.cancelTimer()
        assertFalse(manager.timerState.value.isActive)
    }

    @Test
    fun testStartTimerByTracksCountdown() {
        manager.startTimerByTracks(2, finishLastSong = false, playToEndOfQueue = false)
        assertTrue(manager.timerState.value.isActive)
        assertEquals(2, manager.timerState.value.remainingTracks)

        // Simulate 1st track transition
        controller.transitionToTrack(track2)
        assertEquals(1, manager.timerState.value.remainingTracks)
        assertFalse(controller.pauseCalled)

        // Simulate 2nd track transition -> should stop!
        controller.transitionToTrack(track3)
        assertTrue(controller.pauseCalled)
        assertFalse(manager.timerState.value.isActive)
    }

    @Test
    fun testFinishLastSongWaitsForTrackTransition() {
        manager.startTimerByTracks(1, finishLastSong = true)
        controller.transitionToTrack(track2)
        assertTrue(controller.pauseCalled)
        assertFalse(manager.timerState.value.isActive)
    }

    @Test
    fun testCustomQueueRemainingCalculationIgnoresContextQueue() {
        // track1 has 180s total, 60s elapsed -> 120s remaining
        // userQueue has track2 (200s) -> total should be 320s (~5m), NOT including track3 in context queue
        val remainingSecs = calculateCustomQueueRemainingSeconds(
            userQueue = listOf(track2),
            currentTrackDurationMs = 180_000L,
            currentTrackPositionMs = 60_000L
        )
        assertEquals(320L, remainingSecs)
        assertEquals("~5m", formatSleepTimerEstimate(remainingSecs, includeTilde = true))
        assertEquals("5m", formatSleepTimerEstimate(remainingSecs, includeTilde = false, minimumOneMinuteWhenPositive = true))

        // Over 1 hour formatting
        assertEquals("~1h 15m", formatSleepTimerEstimate(4500L, includeTilde = true))
        assertEquals("1h 15m", formatSleepTimerEstimate(4500L, includeTilde = false, minimumOneMinuteWhenPositive = true))
    }

    @Test
    fun testZeroMinutesStartsEndOfCurrentSongWithoutImmediatePause() {
        manager.startTimerByMinutes(0, finishLastSong = false, playToEndOfQueue = false)

        val state = manager.timerState.value
        assertTrue(state.isActive)
        assertEquals(SleepTimerMode.TRACKS, state.mode)
        assertEquals(1, state.remainingTracks)
        assertFalse(controller.pauseCalled)

        controller.transitionToTrack(track2)
        assertTrue(controller.pauseCalled)
        assertFalse(manager.timerState.value.isActive)
    }

    @Test
    fun testStartTimerByMinutesWithPlayToEndOfQueueEntersEndOfQueueMode() {
        manager.startTimerByMinutes(5, finishLastSong = true, playToEndOfQueue = true)

        val state = manager.timerState.value
        assertTrue(state.isActive)
        assertEquals(SleepTimerMode.END_OF_QUEUE, state.mode)
        assertTrue(state.playToEndOfQueue)
        assertTrue(state.finishLastSong)
        assertFalse(controller.pauseCalled)
    }

    @Test
    fun testTimeBasedSleepTimerEstimationAccountsForFinishLastSong() {
        // track1 = 180s (60s elapsed -> 120s left), track2 = 200s, track3 = 220s
        val queue = listOf(track1, track2, track3)

        // When finishLastSong is false, returns raw remaining timer seconds (180s)
        val withoutFinishLast = calculateTimeBasedSleepTimerSeconds(
            remainingTimerSeconds = 180L,
            finishLastSong = false,
            waitingForLastSongToFinish = false,
            userQueue = emptyList(),
            queue = queue,
            queueIndex = 0,
            currentTrackDurationMs = 180_000L,
            currentTrackPositionMs = 60_000L
        )
        assertEquals(180L, withoutFinishLast)

        // When finishLastSong is true and 180s expires 60s into track2 (200s), total is 120s + 200s = 320s
        val withFinishLast = calculateTimeBasedSleepTimerSeconds(
            remainingTimerSeconds = 180L,
            finishLastSong = true,
            waitingForLastSongToFinish = false,
            userQueue = emptyList(),
            queue = queue,
            queueIndex = 0,
            currentTrackDurationMs = 180_000L,
            currentTrackPositionMs = 60_000L
        )
        assertEquals(320L, withFinishLast)

        // User queue takes precedence over context queue: track3 (220s) queued next -> 120s + 220s = 340s
        val withUserQueue = calculateTimeBasedSleepTimerSeconds(
            remainingTimerSeconds = 180L,
            finishLastSong = true,
            waitingForLastSongToFinish = false,
            userQueue = listOf(track3),
            queue = queue,
            queueIndex = 0,
            currentTrackDurationMs = 180_000L,
            currentTrackPositionMs = 60_000L
        )
        assertEquals(340L, withUserQueue)

        // When waitingForLastSongToFinish is true, returns remaining time of current track
        val waitingForFinish = calculateTimeBasedSleepTimerSeconds(
            remainingTimerSeconds = 0L,
            finishLastSong = true,
            waitingForLastSongToFinish = true,
            userQueue = emptyList(),
            queue = queue,
            queueIndex = 0,
            currentTrackDurationMs = 180_000L,
            currentTrackPositionMs = 90_000L
        )
        assertEquals(90L, waitingForFinish)

        // RepeatMode.ONE extends to end of repeated current track: 120s + 180s = 300s
        val repeatOne = calculateTimeBasedSleepTimerSeconds(
            remainingTimerSeconds = 200L,
            finishLastSong = true,
            waitingForLastSongToFinish = false,
            userQueue = emptyList(),
            queue = queue,
            queueIndex = 0,
            currentTrackDurationMs = 180_000L,
            currentTrackPositionMs = 60_000L,
            repeatMode = RepeatMode.ONE
        )
        assertEquals(300L, repeatOne)
    }

    @Test
    fun testTracksSleepTimerEstimationIncludesUserQueue() {
        // track1 has 120s remaining; userQueue has track3 (220s); 2 tracks -> 120 + 220 = 340s
        val secs = calculateTracksSleepTimerRemainingSeconds(
            remainingTracks = 2,
            userQueue = listOf(track3),
            queue = listOf(track1, track2),
            queueIndex = 0,
            currentTrackDurationMs = 180_000L,
            currentTrackPositionMs = 60_000L
        )
        assertEquals(340L, secs)
    }

    @Test
    fun testEndOfCustomQueueTracksUserQueueAdditionsAndStopsAfterLastCustomSong() {
        // Start with track1 playing and track2 in userQueue; context queue also has track3
        controller.updateState {
            it.copy(
                currentTrack = track1,
                queue = listOf(track1, track3),
                queueIndex = 0,
                userQueue = listOf(track2)
            )
        }
        manager.startTimerByMinutes(5, finishLastSong = false, playToEndOfQueue = true)
        assertEquals(SleepTimerMode.END_OF_QUEUE, manager.timerState.value.mode)

        // Transition to track2 (last custom queue song, userQueue now empty) -> must NOT stop yet
        controller.updateState {
            it.copy(currentTrack = track2, userQueue = emptyList(), positionMs = 0L)
        }
        assertFalse(controller.pauseCalled)
        assertTrue(manager.timerState.value.isActive)

        // Add another song before track2 finishes, then play it -> still stays active
        controller.updateState { it.copy(userQueue = listOf(track3)) }
        controller.updateState {
            it.copy(currentTrack = track3, userQueue = emptyList(), positionMs = 0L)
        }
        assertFalse(controller.pauseCalled)
        assertTrue(manager.timerState.value.isActive)

        // After the final custom queue track finishes and transitions back to context track1 -> stops!
        controller.updateState {
            it.copy(currentTrack = track1, queueIndex = 1, userQueue = emptyList(), positionMs = 0L)
        }
        assertTrue(controller.pauseCalled)
        assertFalse(manager.timerState.value.isActive)
    }

    @Test
    fun testRepeatOneSwitchesEndOfCustomQueueToFinishCurrentSongOnce() {
        controller.updateState {
            it.copy(
                currentTrack = track1,
                queue = listOf(track1, track2, track3),
                userQueue = listOf(track2, track3),
                durationMs = 180_000L,
                positionMs = 30_000L,
                repeatMode = RepeatMode.OFF
            )
        }
        manager.startTimerByMinutes(5, finishLastSong = false, playToEndOfQueue = true)
        assertEquals(SleepTimerMode.END_OF_QUEUE, manager.timerState.value.mode)

        // Turning on Repeat One switches END_OF_QUEUE to finish current song once
        controller.updateState { it.copy(repeatMode = RepeatMode.ONE) }

        val updated = manager.timerState.value
        assertTrue(updated.isActive)
        assertEquals(SleepTimerMode.TRACKS, updated.mode)
        assertEquals(1, updated.remainingTracks)
        assertFalse(updated.playToEndOfQueue)
        assertTrue(updated.switchedFromEndOfQueueByRepeatOne)
        assertFalse(controller.pauseCalled)

        // Simulate track reaching end (or wrapping on repeat one) -> stops after 1 play
        controller.updateState { it.copy(positionMs = 179_000L) }
        assertTrue(controller.pauseCalled)
        assertFalse(manager.timerState.value.isActive)
    }

    @Test
    fun testStartingEndOfCustomQueueWhileRepeatOneIsActiveSetsFinishCurrentSong() {
        controller.updateState {
            it.copy(
                currentTrack = track1,
                userQueue = listOf(track2),
                durationMs = 180_000L,
                positionMs = 60_000L,
                repeatMode = RepeatMode.ONE
            )
        }

        manager.startTimerByMinutes(10, finishLastSong = false, playToEndOfQueue = true)

        val state = manager.timerState.value
        assertTrue(state.isActive)
        assertEquals(SleepTimerMode.TRACKS, state.mode)
        assertEquals(1, state.remainingTracks)
        assertFalse(state.playToEndOfQueue)
        assertTrue(state.switchedFromEndOfQueueByRepeatOne)

        // Advancing into the pre-end cutoff window (within 1200ms of end) stops playback after 1 play
        controller.updateState { it.copy(positionMs = 179_000L, durationMs = 180_000L) }
        assertTrue(controller.pauseCalled)
        assertFalse(manager.timerState.value.isActive)
    }

    @Test
    fun testRepeatOneWraparoundStopsSingleTrackTimer() {
        controller = FakePlaybackController()
        controller.playTrack(track1, listOf(track1))
        controller.updateState {
            it.copy(
                repeatMode = RepeatMode.ONE,
                durationMs = 180_000L,
                positionMs = 177_500L
            )
        }
        manager = SleepTimerManager(controller, CoroutineScope(Dispatchers.Unconfined))
        manager.startTimerByTracks(1)
        assertFalse(controller.pauseCalled)

        // Simulate Repeat One wrapping position back to start without hitting the 1200ms cutoff
        controller.updateState { it.copy(positionMs = 200L) }

        assertTrue(controller.pauseCalled)
        assertFalse(manager.timerState.value.isActive)
    }

    @Test
    fun testSleepTimerHeaderFormattingPastSliderMax() {
        assertEquals("End of song", formatSleepTimerMinutes(0))
        assertEquals("1 minute", formatSleepTimerMinutes(1))
        assertEquals("5 minutes", formatSleepTimerMinutes(5))
        assertEquals("1 hour", formatSleepTimerMinutes(60))
        assertEquals("1 hr 1 min", formatSleepTimerMinutes(61))
        assertEquals("1 hr 30 mins", formatSleepTimerMinutes(90))
        assertEquals("2 hours", formatSleepTimerMinutes(120))

        assertEquals("Finish this track", formatSleepTimerTracks(1))
        assertEquals("3 tracks", formatSleepTimerTracks(3))
        assertEquals("35 tracks", formatSleepTimerTracks(35))
    }

    @Test
    fun testSingleSongTimerCutoffAdvancesToNextSongAtZeroWhilePaused() {
        controller.updateState {
            it.copy(
                currentTrack = track1,
                queue = listOf(track1, track2, track3),
                queueIndex = 0,
                durationMs = 180_000L,
                positionMs = 100_000L,
                isPlaying = true
            )
        }
        manager.startTimerByTracks(1, finishLastSong = true)

        // Advance into the near-end cutoff window (179_000ms of 180_000ms)
        controller.updateState { it.copy(positionMs = 179_000L) }

        assertTrue(controller.advanceToNextPausedCalled)
        assertTrue(controller.pauseCalled)
        assertFalse(controller.playbackState.value.isPlaying)
        assertEquals(track2.id, controller.playbackState.value.currentTrack?.id)
        assertEquals(0L, controller.playbackState.value.positionMs)
        assertFalse(manager.timerState.value.isActive)
    }

    @Test
    fun testSingleSongTimerTrackTransitionPausesAtZeroWithoutDoubleAdvancing() {
        controller.updateState {
            it.copy(
                currentTrack = track1,
                queue = listOf(track1, track2, track3),
                queueIndex = 0,
                durationMs = 180_000L,
                positionMs = 120_000L,
                isPlaying = true
            )
        }
        manager.startTimerByTracks(1, finishLastSong = true)

        // Simulate player auto-transitioning to track2 slightly past 0ms
        controller.updateState {
            it.copy(currentTrack = track2, queueIndex = 1, positionMs = 150L, durationMs = track2.durationMs)
        }

        assertFalse(controller.advanceToNextPausedCalled)
        assertTrue(controller.pauseCalled)
        assertEquals(listOf(0L), controller.seekToPositions)
        assertEquals(track2.id, controller.playbackState.value.currentTrack?.id)
        assertEquals(0L, controller.playbackState.value.positionMs)
        assertFalse(controller.playbackState.value.isPlaying)
    }
}
