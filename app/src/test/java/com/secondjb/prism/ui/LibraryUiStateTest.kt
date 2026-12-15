package com.secondjb.prism.ui

import com.secondjb.prism.core.data.AllSongsQuickAction
import com.secondjb.prism.domain.model.Album
import com.secondjb.prism.domain.model.Artist
import com.secondjb.prism.domain.model.Playlist
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.playback.FakePlaybackController
import com.secondjb.prism.ui.navigation.Screen
import com.secondjb.prism.ui.screens.library.AlbumSortOption
import com.secondjb.prism.ui.screens.library.ArtistSortOption
import com.secondjb.prism.ui.screens.library.LibraryFilterChip
import com.secondjb.prism.ui.screens.library.LibraryUiState
import com.secondjb.prism.ui.screens.library.PlaylistSortOption
import com.secondjb.prism.ui.screens.library.QuickActionFeedbackTracker
import com.secondjb.prism.ui.screens.library.SongSortOption
import com.secondjb.prism.ui.screens.library.dispatchAllSongsQuickAction
import com.secondjb.prism.ui.screens.library.getAlbumScrollBubbleLabel
import com.secondjb.prism.ui.screens.library.getArtistScrollBubbleLabel
import com.secondjb.prism.ui.screens.library.getPlaylistScrollBubbleLabel
import com.secondjb.prism.ui.screens.library.getTrackScrollBubbleLabel
import com.secondjb.prism.ui.screens.library.isAlbumScrollBubbleEnabled
import com.secondjb.prism.ui.screens.library.isArtistScrollBubbleEnabled
import com.secondjb.prism.ui.screens.library.isPagerOffsetMisaligned
import com.secondjb.prism.ui.screens.library.isPlaylistScrollBubbleEnabled
import com.secondjb.prism.ui.screens.library.isTrackScrollBubbleEnabled
import com.secondjb.prism.ui.screens.library.resolveInitialFilterChip
import com.secondjb.prism.ui.screens.library.shouldSyncPagerPageToChip
import com.secondjb.prism.ui.screens.library.startupScreenToFilterChip
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryUiStateTest {

    @Test
    fun testTrackSearchFiltering() {
        val tracks = listOf(
            Track("1", "u1", "Midnight City", "M83", "Hurry Up", 240000L),
            Track("2", "u2", "Wait", "M83", "Hurry Up", 200000L),
            Track("3", "u3", "Strobe", "deadmau5", "For Lack of a Better Name", 600000L)
        )

        val state = LibraryUiState(
            tracks = tracks,
            searchQuery = "m83"
        )

        val filtered = state.filteredTracks
        assertEquals(2, filtered.size)
        assertTrue(filtered.all { it.artist == "M83" })
    }

    @Test
    fun testAlbumAndArtistSearchFiltering() {
        val albums = listOf(
            Album("1", "Discovery", "Daft Punk"),
            Album("2", "Random Access Memories", "Daft Punk"),
            Album("3", "Cross", "Justice")
        )
        val artists = listOf(
            Artist("1", "Daft Punk"),
            Artist("2", "Justice")
        )

        val state = LibraryUiState(
            albums = albums,
            artists = artists,
            searchQuery = "justice"
        )

        assertEquals(1, state.filteredAlbums.size)
        assertEquals("Cross", state.filteredAlbums[0].title)

        assertEquals(1, state.filteredArtists.size)
        assertEquals("Justice", state.filteredArtists[0].name)
    }

    @Test
    fun testNavigationScreenDefinitions() {
        assertEquals("main", Screen.Main.route)
        assertEquals("Home", Screen.Main.title)
        assertEquals("library", Screen.Library.route)
        assertEquals("settings", Screen.Settings.route)
        assertEquals(3, Screen.bottomNavItems.size)
    }

    @Test
    fun testFilterChipLabels() {
        assertEquals("Playlists", LibraryFilterChip.PLAYLISTS.label)
        assertEquals("Artists", LibraryFilterChip.ARTISTS.label)
        assertEquals("All Songs", LibraryFilterChip.ALL_SONGS.label)
        assertEquals("Albums", LibraryFilterChip.ALBUMS.label)
    }

    @Test
    fun testSortAwareTrackScrollBubbleLabel() {
        val track = Track(
            id = "t1",
            uri = "u1",
            title = "Zebra Song",
            artist = "Miles Davis",
            album = "Kind of Blue",
            durationMs = 225_000L, // 3:45
            year = 1959
        )

        assertTrue(isTrackScrollBubbleEnabled(SongSortOption.TITLE_ASC))
        assertEquals("Z", getTrackScrollBubbleLabel(track, SongSortOption.TITLE_ASC))
        assertEquals("Z", getTrackScrollBubbleLabel(track, SongSortOption.TITLE_DESC))

        // Artist sort must come from artist, not title
        assertTrue(isTrackScrollBubbleEnabled(SongSortOption.ARTIST_ASC))
        assertEquals("M", getTrackScrollBubbleLabel(track, SongSortOption.ARTIST_ASC))
        assertEquals("M", getTrackScrollBubbleLabel(track, SongSortOption.ARTIST_DESC))

        // Album sort must come from album, not title
        assertTrue(isTrackScrollBubbleEnabled(SongSortOption.ALBUM_ASC))
        assertEquals("K", getTrackScrollBubbleLabel(track, SongSortOption.ALBUM_ASC))
        assertEquals("K", getTrackScrollBubbleLabel(track, SongSortOption.ALBUM_DESC))

        // Duration sort shows rounded formatted duration (nearest 10s)
        assertTrue(isTrackScrollBubbleEnabled(SongSortOption.DURATION_DESC))
        assertEquals("3:50", getTrackScrollBubbleLabel(track, SongSortOption.DURATION_DESC))
        assertEquals("3:50", getTrackScrollBubbleLabel(track, SongSortOption.DURATION_ASC))

        // Year sort shows year when present
        assertTrue(isTrackScrollBubbleEnabled(SongSortOption.YEAR_DESC))
        assertEquals("1959", getTrackScrollBubbleLabel(track, SongSortOption.YEAR_DESC))
        assertNull(getTrackScrollBubbleLabel(track.copy(year = null), SongSortOption.YEAR_ASC))

        // Date Added hides the bubble completely
        assertFalse(isTrackScrollBubbleEnabled(SongSortOption.DATE_ADDED_DESC))
        assertFalse(isTrackScrollBubbleEnabled(SongSortOption.DATE_ADDED_ASC))
        assertNull(getTrackScrollBubbleLabel(track, SongSortOption.DATE_ADDED_DESC))
        assertNull(getTrackScrollBubbleLabel(track, SongSortOption.DATE_ADDED_ASC))

        // Device Family Order hides the bubble
        assertFalse(isTrackScrollBubbleEnabled(SongSortOption.DEVICE_FAMILY_ORDER_DESC))
        assertNull(getTrackScrollBubbleLabel(track, SongSortOption.DEVICE_FAMILY_ORDER_ASC))
    }

    @Test
    fun testSortAwareAlbumArtistPlaylistScrollBubbleLabels() {
        val album = Album(id = "a1", title = "Discovery", artist = "Daft Punk", year = 2001, trackCount = 14)
        assertEquals("D", getAlbumScrollBubbleLabel(album, AlbumSortOption.TITLE_ASC))
        assertEquals("D", getAlbumScrollBubbleLabel(album.copy(title = "Random"), AlbumSortOption.ARTIST_ASC))
        assertEquals("2001", getAlbumScrollBubbleLabel(album, AlbumSortOption.YEAR_DESC))
        assertFalse(isAlbumScrollBubbleEnabled(AlbumSortOption.TRACK_COUNT_DESC))
        assertNull(getAlbumScrollBubbleLabel(album, AlbumSortOption.TRACK_COUNT_DESC))

        val artist = Artist(id = "ar1", name = "Justice")
        assertTrue(isArtistScrollBubbleEnabled(ArtistSortOption.NAME_ASC))
        assertEquals("J", getArtistScrollBubbleLabel(artist, ArtistSortOption.NAME_ASC))
        assertFalse(isArtistScrollBubbleEnabled(ArtistSortOption.TRACK_COUNT_DESC))
        assertNull(getArtistScrollBubbleLabel(artist, ArtistSortOption.TRACK_COUNT_DESC))

        val playlist = Playlist(id = "p1", name = "Workout")
        assertTrue(isPlaylistScrollBubbleEnabled(PlaylistSortOption.NAME_ASC))
        assertEquals("W", getPlaylistScrollBubbleLabel(playlist, PlaylistSortOption.NAME_ASC))
        assertFalse(isPlaylistScrollBubbleEnabled(PlaylistSortOption.TRACK_COUNT_DESC))
        assertNull(getPlaylistScrollBubbleLabel(playlist, PlaylistSortOption.TRACK_COUNT_DESC))
    }

    @Test
    fun testAllSongsQuickActionDispatchesToCorrectControllerAction() {
        val track1 = Track("1", "u1", "First", "Artist", "Album", 180_000L)
        val track2 = Track("2", "u2", "Second", "Artist", "Album", 180_000L)
        val controller = FakePlaybackController()
        var toggledTrackId: String? = null

        dispatchAllSongsQuickAction(
            action = AllSongsQuickAction.FAVORITE,
            track = track1,
            onToggleLike = { toggledTrackId = it },
            onAddToQueue = { controller.addToQueue(it) },
            onPlayNext = { controller.playNext(it) }
        )
        assertEquals("1", toggledTrackId)
        assertTrue(controller.queueList.isEmpty())

        dispatchAllSongsQuickAction(
            action = AllSongsQuickAction.ADD_TO_QUEUE,
            track = track1,
            onToggleLike = { toggledTrackId = it },
            onAddToQueue = { controller.addToQueue(it) },
            onPlayNext = { controller.playNext(it) }
        )
        assertEquals(listOf(track1), controller.queueList)

        dispatchAllSongsQuickAction(
            action = AllSongsQuickAction.PLAY_NEXT,
            track = track2,
            onToggleLike = { toggledTrackId = it },
            onAddToQueue = { controller.addToQueue(it) },
            onPlayNext = { controller.playNext(it) }
        )
        assertEquals(listOf(track2, track1), controller.queueList)
    }

    @Test
    fun testStartupFilterChipResolutionAndPagerGuards() {
        assertEquals(LibraryFilterChip.PLAYLISTS, startupScreenToFilterChip("Library: Playlists"))
        assertEquals(LibraryFilterChip.ALL_SONGS, startupScreenToFilterChip("Library: Songs"))
        assertEquals(LibraryFilterChip.ALBUMS, startupScreenToFilterChip("Library: Albums"))
        assertEquals(LibraryFilterChip.ARTISTS, startupScreenToFilterChip("Library: Artists"))
        assertNull(startupScreenToFilterChip("Home"))
        assertNull(startupScreenToFilterChip("Settings"))

        // Explicit Library startup screen overrides stale persisted chip
        assertEquals(
            LibraryFilterChip.PLAYLISTS,
            resolveInitialFilterChip(
                persistedChipName = LibraryFilterChip.ALL_SONGS.name,
                initialFilterChip = LibraryFilterChip.PLAYLISTS,
                preferInitialFilterChip = true
            )
        )
        // Non-Library startup screen honors persisted chip (and handles invalid strings)
        assertEquals(
            LibraryFilterChip.ARTISTS,
            resolveInitialFilterChip(
                persistedChipName = LibraryFilterChip.ARTISTS.name,
                initialFilterChip = LibraryFilterChip.ALL_SONGS,
                preferInitialFilterChip = false
            )
        )
        assertEquals(
            LibraryFilterChip.ALL_SONGS,
            resolveInitialFilterChip(
                persistedChipName = "UNKNOWN_CHIP",
                initialFilterChip = LibraryFilterChip.ALL_SONGS,
                preferInitialFilterChip = false
            )
        )

        assertTrue(shouldSyncPagerPageToChip(programmaticTargetPage = null))
        assertFalse(shouldSyncPagerPageToChip(programmaticTargetPage = 0))

        assertTrue(isPagerOffsetMisaligned(isScrollInProgress = false, currentPageOffsetFraction = 0.25f))
        assertTrue(isPagerOffsetMisaligned(isScrollInProgress = false, currentPageOffsetFraction = -0.15f))
        assertFalse(isPagerOffsetMisaligned(isScrollInProgress = false, currentPageOffsetFraction = 0.0f))
        assertFalse(isPagerOffsetMisaligned(isScrollInProgress = true, currentPageOffsetFraction = 0.25f))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun testQuickActionFeedbackTrackerSupportsRepeatedTapsAndTimerReset() = runTest {
        val tracker = QuickActionFeedbackTracker(scope = this, durationMs = 1300L)

        assertFalse(tracker.isConfirmed("t1"))
        tracker.trigger("t1")
        runCurrent()
        assertTrue(tracker.isConfirmed("t1"))
        assertFalse(tracker.isConfirmed("t2"))

        // Tap again at 800ms before expiry — timer must reset for another 1300ms
        advanceTimeBy(800L)
        runCurrent()
        assertTrue(tracker.isConfirmed("t1"))
        tracker.trigger("t1")
        runCurrent()

        // At 800 + 700 = 1500ms (past original 1300ms), checkmark must still be active
        advanceTimeBy(700L)
        runCurrent()
        assertTrue(tracker.isConfirmed("t1"))

        // After remaining 600ms (total 1300ms since second tap), checkmark clears
        advanceTimeBy(600L)
        runCurrent()
        assertFalse(tracker.isConfirmed("t1"))

        tracker.trigger("t2")
        runCurrent()
        assertTrue(tracker.isConfirmed("t2"))
        tracker.clear()
        assertFalse(tracker.isConfirmed("t2"))
    }
}
