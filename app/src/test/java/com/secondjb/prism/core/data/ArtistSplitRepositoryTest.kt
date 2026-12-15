package com.secondjb.prism.core.data

import com.secondjb.prism.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class ArtistSplitRepositoryTest {

    @Test
    fun `manual track and artist-string overrides persist and affect library grouping`() {
        val tmpDir = createTempDirectory("prism_artist_split_test").toFile()
        try {
            val storage = File(tmpDir, "artist_split_overrides.json")
            val repo = ArtistSplitRepository(storageFile = storage, networkAvailabilityCheck = { false })

            repo.setArtistStringOverride("Doe, John", listOf("Doe, John"))
            repo.setTrackOverride("t2", listOf("Alpha", "Beta, Gamma"))

            // Reload from disk to verify persistence
            val reloaded = ArtistSplitRepository(storageFile = storage, networkAvailabilityCheck = { false })
            assertEquals(listOf("Doe, John"), reloaded.getOverrideFor("t1", "Doe, John"))
            assertEquals(listOf("Alpha", "Beta, Gamma"), reloaded.getOverrideFor("t2", "Ignored"))

            val tracks = listOf(
                Track("t1", "u1", "Track One", "Doe, John", "Self Titled", 180_000L),
                Track("t2", "u2", "Track Two", "Alpha, Beta, Gamma", "Collab LP", 200_000L)
            )
            val artists = MediaStoreAudioRepository.buildArtistsFromTracks(tracks, reloaded.snapshot.value)
            val artistNames = artists.map { it.name }.toSet()
            assertEquals(setOf("Doe, John", "Alpha", "Beta, Gamma"), artistNames)

            reloaded.clearOverride("t2", "Alpha, Beta, Gamma")
            assertNull(reloaded.getOverrideFor("t2", "Alpha, Beta, Gamma"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `albums group by albumArtist so featured tracks do not fragment albums`() {
        val tracks = listOf(
            Track("1", "u1", "Intro", "Daft Punk", "Random Access Memories", 120_000L, albumArtist = "Daft Punk"),
            Track("2", "u2", "Get Lucky (feat. Pharrell Williams)", "Daft Punk, Pharrell Williams", "Random Access Memories", 240_000L, albumArtist = "Daft Punk")
        )
        val albums = MediaStoreAudioRepository.buildAlbumsFromTracks(tracks)
        assertEquals(1, albums.size)
        assertEquals("Random Access Memories", albums[0].title)
        assertEquals("Daft Punk", albums[0].artist)
        assertEquals(2, albums[0].trackCount)

        val artists = MediaStoreAudioRepository.buildArtistsFromTracks(tracks)
        assertEquals(listOf("Daft Punk", "Pharrell Williams"), artists.map { it.name })
    }

    @Test
    fun `public API JSON parsers extract artist names from iTunes and MusicBrainz responses`() {
        val itunesJson = """
            {
              "resultCount": 2,
              "results": [
                {"wrapperType": "artist", "artistName": "Black Country, New Road"},
                {"wrapperType": "artist", "artistName": "Other Artist"}
              ]
            }
        """.trimIndent()
        assertEquals(
            listOf("Black Country, New Road", "Other Artist"),
            ArtistSplitRepository.parseItunesArtistNames(itunesJson)
        )

        val mbJson = """
            {
              "artists": [
                {"id": "123", "name": "Crosby, Stills, Nash & Young"},
                {"id": "456", "name": "Crosby, Stills & Nash"}
              ]
            }
        """.trimIndent()
        val mbNames = ArtistSplitRepository.parseMusicBrainzArtistNames(mbJson)
        assertTrue(mbNames.contains("Crosby, Stills, Nash & Young"))
        assertTrue(mbNames.contains("Crosby, Stills & Nash"))
    }
}
