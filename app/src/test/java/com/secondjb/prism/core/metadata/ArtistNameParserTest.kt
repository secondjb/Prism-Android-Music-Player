package com.secondjb.prism.core.metadata

import com.secondjb.prism.core.lyrics.LrclibClient
import com.secondjb.prism.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class ArtistNameParserTest {

    @Test
    fun `canonical comma-containing artist names are preserved unsplit`() {
        assertEquals(listOf("Tyler, The Creator"), ArtistNameParser.parseArtistString("Tyler, The Creator"))
        assertEquals(listOf("Earth, Wind & Fire"), ArtistNameParser.parseArtistString("Earth, Wind & Fire"))
        assertEquals(listOf("Crosby, Stills, Nash & Young"), ArtistNameParser.parseArtistString("Crosby, Stills, Nash & Young"))
        assertEquals(listOf("Black Country, New Road"), ArtistNameParser.parseArtistString("Black Country, New Road"))
        assertEquals(listOf("Portugal. The Man"), ArtistNameParser.parseArtistString("Portugal. The Man"))
        assertEquals(listOf("10,000 Maniacs"), ArtistNameParser.parseArtistString("10,000 Maniacs"))
    }

    @Test
    fun `multi-artist strings split cleanly while protecting canonical comma names`() {
        assertEquals(
            listOf("Tyler, The Creator", "Kali Uchis"),
            ArtistNameParser.parseArtistString("Tyler, The Creator, Kali Uchis")
        )
        assertEquals(
            listOf("Earth, Wind & Fire", "The Emotions"),
            ArtistNameParser.parseArtistString("Earth, Wind & Fire; The Emotions")
        )
        assertEquals(
            listOf("Daft Punk", "Pharrell Williams", "Nile Rodgers"),
            ArtistNameParser.parseArtistString("Daft Punk, Pharrell Williams; Nile Rodgers")
        )
    }

    @Test
    fun `multi-value metadata tags take precedence over comma splitting`() {
        val track = Track(
            id = "1",
            uri = "u1",
            title = "Collab",
            artist = "Unknown, Comma Band, Guest Artist",
            album = "Album",
            durationMs = 180_000L,
            artists = listOf("Unknown, Comma Band", "Guest Artist")
        )
        assertEquals(listOf("Unknown, Comma Band", "Guest Artist"), ArtistNameParser.resolveTrackArtists(track))
    }

    @Test
    fun `featured artists are extracted from bracketed and unbracketed titles`() {
        assertEquals(
            listOf("Rosalía"),
            ArtistNameParser.extractFeaturedArtistsFromTitle("Blinding Lights (feat. Rosalía)")
        )
        assertEquals(
            listOf("Drake", "21 Savage"),
            ArtistNameParser.extractFeaturedArtistsFromTitle("Song Title [ft. Drake & 21 Savage]")
        )
        assertEquals(
            listOf("Tyler, The Creator", "Pharrell Williams"),
            ArtistNameParser.extractFeaturedArtistsFromTitle("Track (featuring Tyler, The Creator, Pharrell Williams)")
        )
        assertEquals(
            listOf("Kendrick Lamar"),
            ArtistNameParser.extractFeaturedArtistsFromTitle("Goosebumps feat. Kendrick Lamar - Remastered")
        )

        val track = Track(
            id = "2",
            uri = "u2",
            title = "See You Again (feat. Kali Uchis)",
            artist = "Tyler, The Creator",
            album = "Flower Boy",
            durationMs = 180_000L
        )
        assertEquals(listOf("Tyler, The Creator", "Kali Uchis"), ArtistNameParser.resolveTrackArtists(track))
        assertTrue(ArtistNameParser.trackHasArtist(track, "Kali Uchis"))
        assertTrue(ArtistNameParser.trackHasArtist(track, "Tyler, The Creator"))
        assertFalse(ArtistNameParser.trackHasArtist(track, "Tyler"))
    }

    @Test
    fun `LrclibClient cleanTitle and cleanArtist handle featuring and canonical comma names`() {
        assertEquals("See You Again", LrclibClient.cleanTitle("01. See You Again (featuring Kali Uchis)"))
        assertEquals("Song Name", LrclibClient.cleanTitle("Song Name ft. Guest Artist (Deluxe Edition)"))
        assertEquals("Tyler, The Creator", LrclibClient.cleanArtist("Tyler, The Creator, Kali Uchis"))
    }

    @Test
    fun `AudioTagMetadataExtractor extracts multi-value Vorbis and ID3v24 artist tags`() {
        val flacBytes = buildFlacWithVorbisComments(
            listOf(
                "ARTIST=Tyler, The Creator",
                "ARTIST=Kali Uchis",
                "ALBUMARTIST=Tyler, The Creator",
                "LYRICS=Hello world"
            )
        )
        val flacMeta = AudioTagMetadataExtractor.extractLibraryMetadataFromStream(ByteArrayInputStream(flacBytes))
        assertEquals(listOf("Tyler, The Creator", "Kali Uchis"), flacMeta.artists)
        assertEquals("Tyler, The Creator", flacMeta.albumArtist)
        assertEquals("Hello world", flacMeta.lyrics)

        val id3Bytes = buildId3v24Tag(
            listOf(
                "TPE1" to "Artist One\u0000Artist, With Comma",
                "TPE2" to "Various Artists"
            )
        )
        val id3Meta = AudioTagMetadataExtractor.extractLibraryMetadataFromStream(ByteArrayInputStream(id3Bytes))
        assertEquals(listOf("Artist One", "Artist, With Comma"), id3Meta.artists)
        assertEquals("Various Artists", id3Meta.albumArtist)
    }

    private fun buildFlacWithVorbisComments(comments: List<String>): ByteArray {
        val payload = ByteArrayOutputStream()
        val vendor = "PrismTest".toByteArray(StandardCharsets.UTF_8)
        payload.write(intLe(vendor.size))
        payload.write(vendor)
        payload.write(intLe(comments.size))
        for (c in comments) {
            val bytes = c.toByteArray(StandardCharsets.UTF_8)
            payload.write(intLe(bytes.size))
            payload.write(bytes)
        }
        val body = payload.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(StandardCharsets.US_ASCII))
        out.write(0x84) // last block = true, type = 4 (VORBIS_COMMENT)
        out.write((body.size ushr 16) and 0xFF)
        out.write((body.size ushr 8) and 0xFF)
        out.write(body.size and 0xFF)
        out.write(body)
        return out.toByteArray()
    }

    private fun buildId3v24Tag(frames: List<Pair<String, String>>): ByteArray {
        val body = ByteArrayOutputStream()
        for ((id, text) in frames) {
            val textBytes = text.toByteArray(StandardCharsets.UTF_8)
            val frameSize = 1 + textBytes.size
            body.write(id.toByteArray(StandardCharsets.ISO_8859_1))
            body.write(synchsafe(frameSize))
            body.write(byteArrayOf(0, 0))
            body.write(3) // UTF-8
            body.write(textBytes)
        }
        val bodyBytes = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("ID3".toByteArray(StandardCharsets.US_ASCII))
        out.write(4) // v2.4
        out.write(0)
        out.write(0) // flags
        out.write(synchsafe(bodyBytes.size))
        out.write(bodyBytes)
        return out.toByteArray()
    }

    private fun intLe(v: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

    private fun synchsafe(v: Int): ByteArray = byteArrayOf(
        ((v ushr 21) and 0x7F).toByte(),
        ((v ushr 14) and 0x7F).toByte(),
        ((v ushr 7) and 0x7F).toByte(),
        (v and 0x7F).toByte()
    )
}
