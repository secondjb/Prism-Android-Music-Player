package com.secondjb.prism.core.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class AudioTagMetadataExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testFindSidecarLrcFile() {
        val audio = tempFolder.newFile("test_track.flac")
        val lrc = File(tempFolder.root, "test_track.lrc")
        lrc.writeText("[00:10.00]Sidecar lyric line 1\n[00:20.00]Sidecar lyric line 2", Charsets.UTF_8)

        val extracted = AudioTagMetadataExtractor.findSidecarLyrics(audio)
        assertNotNull(extracted)
        assertEquals("[00:10.00]Sidecar lyric line 1\n[00:20.00]Sidecar lyric line 2", extracted)
    }

    @Test
    fun testFindSidecarTxtFileWhenLrcAbsent() {
        val audio = tempFolder.newFile("song.mp3")
        val txt = File(tempFolder.root, "song.txt")
        txt.writeText("[00:05.00]Lyrics in txt file\n[00:15.00]Line two", Charsets.UTF_8)

        val extracted = AudioTagMetadataExtractor.findSidecarLyrics(audio)
        assertNotNull(extracted)
        assertEquals("[00:05.00]Lyrics in txt file\n[00:15.00]Line two", extracted)
    }

    @Test
    fun testExtractFlacVorbisCommentLyrics() {
        // Build a mock FLAC stream with Vorbis comment block containing SYNCEDLYRICS
        val baos = ByteArrayOutputStream()
        baos.write(byteArrayOf(0x66, 0x4C, 0x61, 0x43)) // "fLaC"

        val vorbisPayload = ByteArrayOutputStream()
        // Vendor length (4 bytes little endian) + vendor string
        val vendor = "reference libFLAC 1.4.3".toByteArray(StandardCharsets.UTF_8)
        vorbisPayload.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(vendor.size).array())
        vorbisPayload.write(vendor)

        // Comment count = 1
        vorbisPayload.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(1).array())

        // Comment: "SYNCEDLYRICS=[00:01.00]Hello FLAC"
        val comment = "SYNCEDLYRICS=[00:01.00]Hello FLAC".toByteArray(StandardCharsets.UTF_8)
        vorbisPayload.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(comment.size).array())
        vorbisPayload.write(comment)

        val vorbisBytes = vorbisPayload.toByteArray()

        // Block header: byte 0 = isLast(0x80) | blockType(4) = 0x84
        val blockHeader = byteArrayOf(
            0x84.toByte(),
            ((vorbisBytes.size shr 16) and 0xFF).toByte(),
            ((vorbisBytes.size shr 8) and 0xFF).toByte(),
            (vorbisBytes.size and 0xFF).toByte()
        )
        baos.write(blockHeader)
        baos.write(vorbisBytes)

        val stream = baos.toByteArray().inputStream()
        val lyrics = AudioTagMetadataExtractor.extractFromStream(stream)

        assertNotNull(lyrics)
        assertEquals("[00:01.00]Hello FLAC", lyrics)
    }

    @Test
    fun testExtractId3v2UsltLyrics() {
        // Build mock ID3v2.3 tag with USLT frame
        val framePayload = ByteArrayOutputStream()
        framePayload.write(0) // ISO-8859-1
        framePayload.write("eng".toByteArray(StandardCharsets.ISO_8859_1)) // 3 bytes lang
        framePayload.write(0) // null terminated descriptor
        framePayload.write("Never gonna give you up\nNever gonna let you down".toByteArray(StandardCharsets.ISO_8859_1))

        val frameBytes = framePayload.toByteArray()
        val tagPayload = ByteArrayOutputStream()
        tagPayload.write("USLT".toByteArray(StandardCharsets.ISO_8859_1))
        tagPayload.write(ByteBuffer.allocate(4).putInt(frameBytes.size).array())
        tagPayload.write(byteArrayOf(0, 0)) // 2 bytes flags
        tagPayload.write(frameBytes)

        val tagBytes = tagPayload.toByteArray()

        val fullTag = ByteArrayOutputStream()
        fullTag.write("ID3".toByteArray(StandardCharsets.ISO_8859_1))
        fullTag.write(byteArrayOf(3, 0, 0)) // v2.3, rev 0, flags 0
        // synchsafe tag size
        val s = tagBytes.size
        fullTag.write(byteArrayOf(
            ((s shr 21) and 0x7F).toByte(),
            ((s shr 14) and 0x7F).toByte(),
            ((s shr 7) and 0x7F).toByte(),
            (s and 0x7F).toByte()
        ))
        fullTag.write(tagBytes)

        val stream = fullTag.toByteArray().inputStream()
        val lyrics = AudioTagMetadataExtractor.extractFromStream(stream)

        assertNotNull(lyrics)
        assertEquals("Never gonna give you up\nNever gonna let you down", lyrics)
    }

    @Test
    fun testExtractFlacVorbisReplayGainTags() {
        val comments = listOf(
            "REPLAYGAIN_TRACK_GAIN=-7.42 dB",
            "REPLAYGAIN_TRACK_PEAK=0.988543",
            "replaygain_album_gain=+1,25 db",
            "REPLAYGAIN_ALBUM_PEAK=0.995"
        )
        val baos = ByteArrayOutputStream()
        baos.write("fLaC".toByteArray(StandardCharsets.US_ASCII))
        val vorbisPayload = buildVorbisCommentBlock("libFLAC 1.4.3", comments)
        baos.write(
            byteArrayOf(
                0x84.toByte(),
                ((vorbisPayload.size shr 16) and 0xFF).toByte(),
                ((vorbisPayload.size shr 8) and 0xFF).toByte(),
                (vorbisPayload.size and 0xFF).toByte()
            )
        )
        baos.write(vorbisPayload)

        val tags = AudioTagMetadataExtractor.extractReplayGainFromStream(baos.toByteArray().inputStream())
        assertNotNull(tags)
        assertEquals(-7.42f, tags!!.trackGainDb!!, 0.001f)
        assertEquals(0.988543f, tags.trackPeak!!, 0.0001f)
        assertEquals(1.25f, tags.albumGainDb!!, 0.001f)
        assertEquals(0.995f, tags.albumPeak!!, 0.0001f)
    }

    @Test
    fun testExtractId3v24TxxxAndRva2ReplayGainTags() {
        val frames = ByteArrayOutputStream()
        frames.write(buildId3TxxxFrame("REPLAYGAIN_TRACK_GAIN", "-8.50 dB", synchsafe = true))
        frames.write(buildId3TxxxFrame("REPLAYGAIN_TRACK_PEAK", "0.9123", synchsafe = true))
        frames.write(buildId3TxxxFrame("REPLAYGAIN_ALBUM_GAIN", "-6.00 dB", synchsafe = true))

        val id3Stream = wrapId3v2Tag(versionMajor = 4, body = frames.toByteArray())
        val tags = AudioTagMetadataExtractor.extractReplayGainFromStream(id3Stream.inputStream())
        assertNotNull(tags)
        assertEquals(-8.50f, tags!!.trackGainDb!!, 0.001f)
        assertEquals(0.9123f, tags.trackPeak!!, 0.0001f)
        assertEquals(-6.00f, tags.albumGainDb!!, 0.001f)

        // Verify RVA2 fallback when no TXXX track gain exists (-512 -> -1.0 dB; peak 32768 -> ~0.5)
        val rva2Payload = ByteArrayOutputStream().apply {
            write("track\u0000".toByteArray(StandardCharsets.ISO_8859_1))
            write(1) // master volume channel
            write(byteArrayOf(0xFE.toByte(), 0x00)) // -512 / 512 = -1.0 dB
            write(16) // 16 peak bits
            write(byteArrayOf(0x80.toByte(), 0x00)) // 32768 / 65536 = 0.5
        }.toByteArray()
        val rva2Frame = ByteArrayOutputStream().apply {
            write("RVA2".toByteArray(StandardCharsets.ISO_8859_1))
            write(encodeSynchsafe32(rva2Payload.size))
            write(byteArrayOf(0, 0))
            write(rva2Payload)
        }.toByteArray()
        val rva2Tags = AudioTagMetadataExtractor.extractReplayGainFromStream(
            wrapId3v2Tag(versionMajor = 4, body = rva2Frame).inputStream()
        )
        assertNotNull(rva2Tags)
        assertEquals(-1.0f, rva2Tags!!.trackGainDb!!, 0.001f)
    }

    @Test
    fun testExtractOggOpusR128GainTags() {
        val opusHead = ByteArray(19).apply {
            "OpusHead".toByteArray(StandardCharsets.US_ASCII).copyInto(this, 0)
            this[8] = 1
            this[9] = 2
        }
        val opusTags = ByteArrayOutputStream().apply {
            write("OpusTags".toByteArray(StandardCharsets.US_ASCII))
            write(
                buildVorbisCommentBlock(
                    "libopus 1.5",
                    listOf("R128_TRACK_GAIN=-2560", "R128_ALBUM_GAIN=-1280")
                )
            )
        }.toByteArray()

        val oggStream = ByteArrayOutputStream().apply {
            write(buildOggPage(pageSeq = 0, payload = opusHead))
            write(buildOggPage(pageSeq = 1, payload = opusTags))
        }.toByteArray()

        val tags = AudioTagMetadataExtractor.extractReplayGainFromStream(oggStream.inputStream())
        assertNotNull(tags)
        // RFC 7845 Q7.8 relative to -23 LUFS converted to -18 LUFS: (q78 / 256) + 5
        assertEquals(-5.0f, tags!!.trackGainDb!!, 0.001f)
        assertEquals(0.0f, tags.albumGainDb!!, 0.001f)
    }

    @Test
    fun testExtractRiffWavId3ReplayGainTags() {
        val txxx = buildId3TxxxFrame("REPLAYGAIN_TRACK_GAIN", "-4.25 dB", synchsafe = false)
        val id3Bytes = wrapId3v2Tag(versionMajor = 3, body = txxx)

        val fmtChunk = ByteArray(16)
        val wavBody = ByteArrayOutputStream().apply {
            write("WAVE".toByteArray(StandardCharsets.US_ASCII))
            write("fmt ".toByteArray(StandardCharsets.US_ASCII))
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(fmtChunk.size).array())
            write(fmtChunk)
            write("id3 ".toByteArray(StandardCharsets.US_ASCII))
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(id3Bytes.size).array())
            write(id3Bytes)
            if (id3Bytes.size % 2 != 0) write(0)
        }.toByteArray()

        val riff = ByteArrayOutputStream().apply {
            write("RIFF".toByteArray(StandardCharsets.US_ASCII))
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(wavBody.size).array())
            write(wavBody)
        }.toByteArray()

        val tags = AudioTagMetadataExtractor.extractReplayGainFromStream(riff.inputStream())
        assertNotNull(tags)
        assertEquals(-4.25f, tags!!.trackGainDb!!, 0.001f)
    }

    @Test
    fun testExtractApeV2FooterAndMp4IlstFreeformViaFileChannel() {
        // 1. APEv2 footer + trailing 128-byte ID3v1 tag on an MP3 file without ID3v2 header
        val mp3File = tempFolder.newFile("ape_tagged.mp3")
        val apeItems = ByteArrayOutputStream().apply {
            writeApeTextItem("REPLAYGAIN_TRACK_GAIN", "-9.10 dB")
            writeApeTextItem("REPLAYGAIN_TRACK_PEAK", "0.8765")
        }.toByteArray()
        val totalApeSizeWithFooter = apeItems.size + 32
        val apeFooter = buildApeHeaderOrFooter(itemCount = 2, tagSizeWithFooter = totalApeSizeWithFooter, isHeader = false)
        val id3v1 = ByteArray(128).apply {
            "TAG".toByteArray(StandardCharsets.US_ASCII).copyInto(this, 0)
        }
        mp3File.writeBytes(ByteArray(256) { 0xFF.toByte() } + apeItems + apeFooter + id3v1)

        val mp3Tags = AudioTagMetadataExtractor.extractReplayGain(mp3File)
        assertNotNull(mp3Tags)
        assertEquals(-9.10f, mp3Tags!!.trackGainDb!!, 0.001f)
        assertEquals(0.8765f, mp3Tags.trackPeak!!, 0.0001f)

        // 2. MP4/M4A with moov -> udta -> meta -> ilst -> ---- placed after large mdat
        val m4aFile = tempFolder.newFile("tagged_moov_end.m4a")
        val ftyp = wrapMp4Atom("ftyp", "M4A \u0000\u0000\u0000\u0000M4A mp42".toByteArray(StandardCharsets.ISO_8859_1))
        val mdat = wrapMp4Atom("mdat", ByteArray(64 * 1024))
        val freeform1 = buildMp4FreeformAtom("com.apple.iTunes", "REPLAYGAIN_TRACK_GAIN", "-3.75 dB")
        val freeform2 = buildMp4FreeformAtom("com.apple.iTunes", "REPLAYGAIN_ALBUM_PEAK", "0.9412")
        val ilst = wrapMp4Atom("ilst", freeform1 + freeform2)
        val meta = wrapMp4Atom("meta", ByteArray(4) + ilst) // FullBox version+flags + ilst
        val udta = wrapMp4Atom("udta", meta)
        val moov = wrapMp4Atom("moov", udta)
        m4aFile.writeBytes(ftyp + mdat + moov)

        val m4aTags = AudioTagMetadataExtractor.extractReplayGain(m4aFile)
        assertNotNull(m4aTags)
        assertEquals(-3.75f, m4aTags!!.trackGainDb!!, 0.001f)
        assertEquals(0.9412f, m4aTags.albumPeak!!, 0.0001f)
    }

    private fun buildVorbisCommentBlock(vendor: String, comments: List<String>): ByteArray {
        val out = ByteArrayOutputStream()
        val vendorBytes = vendor.toByteArray(StandardCharsets.UTF_8)
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(vendorBytes.size).array())
        out.write(vendorBytes)
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(comments.size).array())
        for (comment in comments) {
            val cBytes = comment.toByteArray(StandardCharsets.UTF_8)
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(cBytes.size).array())
            out.write(cBytes)
        }
        return out.toByteArray()
    }

    private fun buildId3TxxxFrame(desc: String, value: String, synchsafe: Boolean): ByteArray {
        val payload = ByteArrayOutputStream().apply {
            write(3) // UTF-8
            write(desc.toByteArray(StandardCharsets.UTF_8))
            write(0)
            write(value.toByteArray(StandardCharsets.UTF_8))
        }.toByteArray()
        return ByteArrayOutputStream().apply {
            write("TXXX".toByteArray(StandardCharsets.ISO_8859_1))
            write(
                if (synchsafe) encodeSynchsafe32(payload.size)
                else ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(payload.size).array()
            )
            write(byteArrayOf(0, 0))
            write(payload)
        }.toByteArray()
    }

    private fun wrapId3v2Tag(versionMajor: Int, body: ByteArray): ByteArray {
        return ByteArrayOutputStream().apply {
            write("ID3".toByteArray(StandardCharsets.ISO_8859_1))
            write(byteArrayOf(versionMajor.toByte(), 0, 0))
            write(encodeSynchsafe32(body.size))
            write(body)
        }.toByteArray()
    }

    private fun encodeSynchsafe32(value: Int): ByteArray = byteArrayOf(
        ((value shr 21) and 0x7F).toByte(),
        ((value shr 14) and 0x7F).toByte(),
        ((value shr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte()
    )

    private fun buildOggPage(pageSeq: Int, payload: ByteArray): ByteArray {
        val segments = mutableListOf<Byte>()
        var remaining = payload.size
        while (remaining >= 255) {
            segments.add(255.toByte())
            remaining -= 255
        }
        segments.add(remaining.toByte())

        return ByteArrayOutputStream().apply {
            write("OggS".toByteArray(StandardCharsets.US_ASCII))
            write(0) // version
            write(if (pageSeq == 0) 2 else 0) // bos flag on first page
            write(ByteArray(8)) // granule pos
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(1).array()) // serial
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(pageSeq).array())
            write(ByteArray(4)) // checksum
            write(segments.size)
            write(segments.toByteArray())
            write(payload)
        }.toByteArray()
    }

    private fun ByteArrayOutputStream.writeApeTextItem(key: String, value: String) {
        val valBytes = value.toByteArray(StandardCharsets.UTF_8)
        write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(valBytes.size).array())
        write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(0).array()) // UTF-8 flags
        write(key.toByteArray(StandardCharsets.UTF_8))
        write(0)
        write(valBytes)
    }

    private fun buildApeHeaderOrFooter(itemCount: Int, tagSizeWithFooter: Int, isHeader: Boolean): ByteArray {
        return ByteArrayOutputStream().apply {
            write("APETAGEX".toByteArray(StandardCharsets.US_ASCII))
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(2000).array())
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(tagSizeWithFooter).array())
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(itemCount).array())
            val flags = if (isHeader) (1 shl 29) else 0
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(flags).array())
            write(ByteArray(8))
        }.toByteArray()
    }

    private fun buildMp4FreeformAtom(mean: String, name: String, value: String): ByteArray {
        val meanAtom = wrapMp4Atom("mean", ByteArray(4) + mean.toByteArray(StandardCharsets.UTF_8))
        val nameAtom = wrapMp4Atom("name", ByteArray(4) + name.toByteArray(StandardCharsets.UTF_8))
        val dataPayload = ByteArray(8).apply { this[3] = 1 } + value.toByteArray(StandardCharsets.UTF_8)
        val dataAtom = wrapMp4Atom("data", dataPayload)
        return wrapMp4Atom("----", meanAtom + nameAtom + dataAtom)
    }

    private fun wrapMp4Atom(type: String, payload: ByteArray): ByteArray {
        val totalSize = 8 + payload.size
        return ByteArrayOutputStream().apply {
            write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(totalSize).array())
            write(type.toByteArray(StandardCharsets.ISO_8859_1))
            write(payload)
        }.toByteArray()
    }
}
