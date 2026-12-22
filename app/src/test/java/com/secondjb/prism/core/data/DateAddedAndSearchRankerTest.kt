package com.secondjb.prism.core.data

import com.secondjb.prism.domain.model.Album
import com.secondjb.prism.domain.model.Artist
import com.secondjb.prism.domain.model.Playlist
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.screens.library.LibraryUiState
import com.secondjb.prism.ui.screens.library.SongSortOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DateAddedAndSearchRankerTest {

    @Test
    fun `resolveEffectiveDateAddedMs normalizes seconds and uses mtime over Syncthing copy time`() {
        val oldMtimeSec = 1_650_000_000L // April 2022
        val syncthingCopySec = 1_797_000_000L // Dec 2026
        assertEquals(
            oldMtimeSec * 1000L,
            MediaStoreAudioRepository.resolveEffectiveDateAddedMs(
                dateAddedRaw = syncthingCopySec,
                dateModifiedRaw = oldMtimeSec,
                fileLastModifiedMs = oldMtimeSec * 1000L
            )
        )

        // Tag edit later on device should not make an old track look brand new
        val originalAddedSec = 1_680_000_000L
        val editedMtimeSec = 1_797_000_000L
        assertEquals(
            originalAddedSec * 1000L,
            MediaStoreAudioRepository.resolveEffectiveDateAddedMs(
                dateAddedRaw = originalAddedSec,
                dateModifiedRaw = editedMtimeSec,
                fileLastModifiedMs = editedMtimeSec * 1000L
            )
        )

        // Fallback when MediaStore date columns are 0
        assertEquals(
            1_600_000_123_000L,
            MediaStoreAudioRepository.resolveEffectiveDateAddedMs(
                dateAddedRaw = 0L,
                dateModifiedRaw = 0L,
                fileLastModifiedMs = 1_600_000_123_000L
            )
        )
    }

    @Test
    fun `date added sorting uses path tie-breaker matching Desktop initial scan order`() {
        val tracks = listOf(
            Track("1", "u1", "Zebra", "Artist", "Album", 100_000L, filePath = "/Music/03_zebra.flac", dateAdded = 1_700_000_000_000L),
            Track("2", "u2", "Alpha", "Artist", "Album", 100_000L, filePath = "/Music/01_alpha.flac", dateAdded = 1_700_000_000_000L),
            Track("3", "u3", "Newest", "Artist", "Album", 100_000L, filePath = "/Music/02_newest.flac", dateAdded = 1_750_000_000_000L)
        )

        val asc = LibraryUiState(tracks = tracks, songSortOption = SongSortOption.DATE_ADDED_ASC).filteredTracks
        assertEquals(listOf("2", "1", "3"), asc.map { it.id })

        val desc = LibraryUiState(tracks = tracks, songSortOption = SongSortOption.DATE_ADDED_DESC).filteredTracks
        assertEquals(listOf("3", "1", "2"), desc.map { it.id })
    }

    @Test
    fun `search relevance ranks exact, prefix, word-boundary, substring, artist, album, and lyrics strictly`() {
        val tracks = listOf(
            Track("lyrics", "u1", "Unrelated Song", "Random Band", "Other LP", 180_000L, lyrics = "[00:10.00]star star star in the sky"),
            Track("album", "u2", "Track Nine", "Some Singer", "Starlight Anthology", 180_000L),
            Track("artist", "u3", "Track Eight", "Starship", "Greatest Hits", 180_000L),
            Track("title_sub", "u4", "Superstar", "Other", "Other", 180_000L),
            Track("title_word", "u5", "Shooting Star", "Other", "Other", 180_000L),
            Track("title_prefix", "u6", "Starlight", "Other", "Other", 180_000L),
            Track("title_exact", "u7", "Star", "Other", "Other", 180_000L)
        )

        val ranked = LibrarySearchRanker.rankTracks(tracks, "star")
        assertEquals(
            listOf("title_exact", "title_prefix", "title_word", "title_sub", "artist", "album", "lyrics"),
            ranked.map { it.id }
        )
    }

    @Test
    fun `lyrics matches never outrank title, artist, or album and ignore LRC timestamps`() {
        val tracks = listOf(
            Track("lyric_only", "u1", "Different", "Other", "Other", 180_000L, lyrics = "[00:12.34]hello hello hello"),
            Track("album_match", "u2", "Track", "Band", "Hello World", 180_000L),
            Track("ts_only", "u3", "No Match", "Other", "Other", 180_000L, lyrics = "[00:12.34]Nothing matching numbers")
        )

        val rankedHello = LibrarySearchRanker.rankTracks(tracks, "hello")
        assertEquals(listOf("album_match", "lyric_only"), rankedHello.map { it.id })

        // Searching "12" must not match LRC timestamp [00:12.34]
        val rankedTs = LibrarySearchRanker.rankTracks(tracks, "12")
        assertTrue(rankedTs.isEmpty())
    }

    @Test
    fun `search normalizes diacritics and uses relevance ranking in LibraryUiState`() {
        val tracks = listOf(
            Track("1", "u1", "Motomami", "Rosalía", "Motomami", 180_000L),
            Track("2", "u2", "Rosalía Tribute", "Cover Band", "Covers", 180_000L)
        )
        val state = LibraryUiState(
            tracks = tracks,
            searchQuery = "rosalia",
            songSortOption = SongSortOption.TITLE_ASC
        )
        // Title prefix match ("Rosalía Tribute") ranks above Artist exact match ("Rosalía")
        assertEquals(listOf("2", "1"), state.filteredTracks.map { it.id })
    }

    @Test
    fun `precomputed search indices produce identical rankings for tracks albums artists and playlists`() {
        val tracks = listOf(
            Track("lyrics", "u1", "Other", "Band", "LP", 180_000L, lyrics = "[00:05.00]neon lights"),
            Track("artist", "u2", "Song", "Rosalía", "Album", 180_000L),
            Track("title", "u3", "Neon Sky", "Other", "LP", 180_000L)
        )
        val albums = listOf(
            Album("a1", "Neon Dreams", "Artist A"),
            Album("a2", "Night", "Neon Band")
        )
        val artists = listOf(
            Artist("ar1", "Neon"),
            Artist("ar2", "The Neon Lights")
        )
        val playlists = listOf(
            Playlist("p1", "Neon Vibes"),
            Playlist("p2", "Chill Mix")
        )

        val trackIdx = LibrarySearchRanker.buildTrackIndex(tracks)
        assertEquals(
            LibrarySearchRanker.rankTracks(tracks, "neon").map { it.id },
            LibrarySearchRanker.rankIndexedTracks(trackIdx, "neon").map { it.id }
        )
        assertEquals(
            LibrarySearchRanker.rankTracks(tracks, "rosalia").map { it.id },
            LibrarySearchRanker.rankIndexedTracks(trackIdx, "rosalia").map { it.id }
        )
        assertTrue(LibrarySearchRanker.rankIndexedTracks(trackIdx, "05").isEmpty())

        val albumIdx = LibrarySearchRanker.buildAlbumIndex(albums)
        assertEquals(
            LibrarySearchRanker.rankAlbums(albums, "neon").map { it.id },
            LibrarySearchRanker.rankIndexedAlbums(albumIdx, "neon").map { it.id }
        )

        val artistIdx = LibrarySearchRanker.buildArtistIndex(artists)
        assertEquals(
            LibrarySearchRanker.rankArtists(artists, "neon").map { it.id },
            LibrarySearchRanker.rankIndexedArtists(artistIdx, "neon").map { it.id }
        )

        val playlistIdx = LibrarySearchRanker.buildPlaylistIndex(playlists)
        assertEquals(
            LibrarySearchRanker.rankPlaylists(playlists, "neon").map { it.id },
            LibrarySearchRanker.rankIndexedPlaylists(playlistIdx, "neon").map { it.id }
        )
    }
}
