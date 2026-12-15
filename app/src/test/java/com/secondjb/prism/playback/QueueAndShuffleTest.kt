package com.secondjb.prism.playback

import com.secondjb.prism.core.playback.PlaybackQueueManager
import com.secondjb.prism.domain.model.RepeatMode
import com.secondjb.prism.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueAndShuffleTest {

    private fun buildLibrary(count: Int): List<Track> = (0 until count).map { i ->
        Track(
            id = "id-$i",
            uri = "content://media/external/audio/media/$i",
            title = "Song $i",
            artist = "Artist ${i % 10}",
            album = "Album ${i / 12}",
            durationMs = 180_000L + i * 100L,
            filePath = "/storage/emulated/0/Music/song_$i.flac"
        )
    }

    @Test
    fun testShuffleAllPlaysEntire250TrackLibraryWithoutSubsetting() {
        val library = buildLibrary(250)
        val manager = PlaybackQueueManager(Random(42))

        val first = manager.shufflePlay(library, playlistId = null)
        assertNotNull(first)
        assertTrue(manager.isShuffled)
        assertEquals(250, manager.contextQueue.size)
        assertEquals(library.map { it.id }, manager.originalQueue.map { it.id })
        assertEquals(0, manager.currentQueueIndex)

        val playedIds = mutableListOf(first!!.id)
        for (step in 1 until 250) {
            val next = manager.advanceNext(isUserInitiated = false)
            assertNotNull("Track at step $step should not be null", next)
            playedIds.add(next!!.id)
        }

        // Every single one of the 250 tracks must be visited once before stopping
        assertEquals(250, playedIds.toSet().size)
        assertFalse(manager.hasMoreAfterEnded())

        // Toggling shuffle OFF restores full original ordering and preserves current track index
        val stillShuffled = manager.toggleShuffle()
        assertFalse(stillShuffled)
        assertEquals(library.map { it.id }, manager.contextQueue.map { it.id })
        assertEquals(playedIds.last(), manager.contextQueue[manager.currentQueueIndex].id)
    }

    @Test
    fun testRepeatAllReshufflesOnCycleWrapAndMatchesGaplessPeekNext() {
        val library = buildLibrary(60)
        val manager = PlaybackQueueManager(Random(12345))

        manager.setRepeatMode(RepeatMode.ALL)
        val first = manager.shufflePlay(library)!!

        val cycle1 = mutableListOf(first.id)
        for (i in 1 until 60) {
            cycle1.add(manager.advanceNext(isUserInitiated = false)!!.id)
        }
        assertEquals(60, cycle1.toSet().size)
        assertEquals(59, manager.currentQueueIndex)

        // At last track, gapless peekNext prepares next cycle & avoids playing cycle1.last() twice in a row
        val peekedNextCycleFirst = manager.peekNext()!!
        assertNotEquals(cycle1.last(), peekedNextCycleFirst.id)

        // Advancing (like MEDIA_ITEM_TRANSITION_REASON_AUTO) must land on exact same peeked track
        val wrappedFirst = manager.advanceNext(isUserInitiated = false)!!
        assertEquals(peekedNextCycleFirst.id, wrappedFirst.id)
        assertEquals(0, manager.currentQueueIndex)

        val cycle2 = mutableListOf(wrappedFirst.id)
        for (i in 1 until 60) {
            cycle2.add(manager.advanceNext(isUserInitiated = false)!!.id)
        }
        assertEquals(60, cycle2.toSet().size)
        assertNotEquals("Cycle 2 should be a new permutation", cycle1, cycle2)
    }

    @Test
    fun testToggleShuffleDuringUserQueuePlaybackNeverCorruptsContextQueue() {
        val library = buildLibrary(15)
        val userTrack = Track(
            id = "user-next-up",
            uri = "content://media/external/audio/media/999",
            title = "Next Up Transient",
            artist = "Guest",
            album = "Single",
            durationMs = 150_000L
        )
        val manager = PlaybackQueueManager(Random(7))

        // Start on library[3], enqueue transient userTrack, then play it via userQueue
        manager.loadTrack(library[3], library, startIndex = 3)
        manager.playNext(userTrack)
        val popped = manager.playUserQueueIndex(0)
        assertEquals("user-next-up", popped?.id)
        assertTrue(manager.isPlayingFromUserQueue)

        // Toggling shuffle ON while transient userTrack plays must NOT delete a context track or insert userTrack
        assertTrue(manager.toggleShuffle())
        assertEquals("user-next-up", manager.currentTrack?.id)
        assertEquals(15, manager.contextQueue.size)
        assertFalse(manager.contextQueue.any { it.id == "user-next-up" })
        assertEquals(library.map { it.id }.toSet(), manager.contextQueue.map { it.id }.toSet())

        // Toggling shuffle OFF restores exact original contextQueue
        assertFalse(manager.toggleShuffle())
        assertEquals("user-next-up", manager.currentTrack?.id)
        assertEquals(library.map { it.id }, manager.contextQueue.map { it.id })
    }

    @Test
    fun testSyncFromRemotePreservesLargerLocalSupersetQueueAgainst100ItemSlice() {
        val fullLibrary = buildLibrary(220)
        val manager = PlaybackQueueManager(Random(99))
        manager.shufflePlay(fullLibrary)
        val fullOrder = manager.contextQueue.toList()

        // Prism Desktop p2pSync.ts caps serialized state.queue at 100 items.
        val remoteSlice100 = fullOrder.take(100)
        val trackAt160 = fullOrder[160]

        manager.syncFromRemote(
            currentTrack = trackAt160,
            queue = remoteSlice100,
            userQueue = emptyList(),
            remoteIsShuffled = true,
            remoteRepeatMode = RepeatMode.ALL
        )

        // Must retain full 220-song contextQueue and locate trackAt160 at index 160 (NOT -1 / 0..99 trap)
        assertEquals(220, manager.contextQueue.size)
        assertEquals(160, manager.currentQueueIndex)
        assertEquals(trackAt160.id, manager.currentTrack?.id)
        assertTrue(manager.isShuffled)
        assertEquals(RepeatMode.ALL, manager.repeatMode)
        assertEquals(fullOrder[161].id, manager.advanceNext(isUserInitiated = false)?.id)

        // Even on genuine queue replacement where currentTrack fell past remote's 100-item slice,
        // currentQueueIndex must never remain -1 (which would loop back to 0 on next transition).
        val newAlbumQueue = buildLibrary(120).map { it.copy(id = "other-${it.id}", title = "Other ${it.title}") }
        val outsideTrack = newAlbumQueue[110]
        manager.syncFromRemote(
            currentTrack = outsideTrack,
            queue = newAlbumQueue.take(50),
            userQueue = emptyList()
        )
        assertEquals(outsideTrack.id, manager.currentTrack?.id)
        assertTrue(manager.currentQueueIndex in manager.contextQueue.indices)
        assertEquals(outsideTrack.id, manager.contextQueue[manager.currentQueueIndex].id)
    }

    @Test
    fun testColdStartHydrationRestoresOriginalQueueAndPreferenceFlags() {
        val original = buildLibrary(20)
        val shuffled = original.reversed()
        val manager = PlaybackQueueManager(Random(5))

        // 1. Persisted shuffled queue + originalQueue
        val hydrated = manager.hydrate(
            persistedUserQueue = emptyList(),
            persistedContextQueue = shuffled,
            persistedOriginalQueue = original,
            persistedIndex = 99, // invalid stale index
            persistedCurrentTrackId = shuffled[4].id,
            persistedActivePlaylistId = "pl-1",
            persistedIsShuffled = true,
            persistedRepeatMode = RepeatMode.ALL,
            prefIsShuffled = false,
            prefRepeatMode = RepeatMode.OFF
        )
        assertTrue(hydrated)
        assertEquals(4, manager.currentQueueIndex)
        assertEquals(shuffled[4].id, manager.currentTrack?.id)
        assertTrue(manager.isShuffled)
        assertEquals(RepeatMode.ALL, manager.repeatMode)

        // Turning shuffle OFF restores persisted original order rather than staying shuffled
        assertFalse(manager.toggleShuffle())
        assertEquals(original.map { it.id }, manager.contextQueue.map { it.id })
        assertEquals(shuffled[4].id, manager.contextQueue[manager.currentQueueIndex].id)

        // 2. Cold start with NO persisted queue must honor SharedPreferences shuffle/repeat flags
        val freshManager = PlaybackQueueManager(Random(5))
        assertFalse(
            freshManager.hydrate(
                persistedUserQueue = emptyList(),
                persistedContextQueue = emptyList(),
                persistedOriginalQueue = emptyList(),
                persistedIndex = -1,
                persistedCurrentTrackId = null,
                persistedActivePlaylistId = null,
                persistedIsShuffled = null,
                persistedRepeatMode = null,
                prefIsShuffled = true,
                prefRepeatMode = RepeatMode.ALL
            )
        )
        assertTrue(freshManager.isShuffled)
        assertEquals(RepeatMode.ALL, freshManager.repeatMode)
    }

    @Test
    fun testReorderQueueUpdatesCurrentIndexAndRejectsNegativeContextOffsets() {
        val library = buildLibrary(6)
        val manager = PlaybackQueueManager()
        manager.loadTrack(library[2], library, startIndex = 2)
        assertEquals(2, manager.currentQueueIndex)

        // Move track 4 before current index (2 -> 1): currentQueueIndex shifts 2 -> 3
        assertTrue(manager.reorderQueue(fromIndex = 4, toIndex = 1))
        assertEquals(3, manager.currentQueueIndex)
        assertEquals("id-2", manager.contextQueue[manager.currentQueueIndex].id)

        // Context reorder offsets must reject negative values
        assertFalse(manager.reorderContextQueue(-1, 0))
        assertFalse(manager.reorderContextQueue(0, -1))
        // Upcoming tracks are indices 4 and 5 (offset 0 and 1 relative to currentQueueIndex + 1 = 4)
        assertTrue(manager.reorderContextQueue(0, 1))
        assertEquals("id-2", manager.contextQueue[manager.currentQueueIndex].id)
    }
}
