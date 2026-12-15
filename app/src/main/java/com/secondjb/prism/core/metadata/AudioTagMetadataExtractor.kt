package com.secondjb.prism.core.metadata

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Extracted ReplayGain loudness and peak metadata tags from audio containers.
 */
data class ReplayGainTags(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null
) {
    val isEmpty: Boolean
        get() = trackGainDb == null && trackPeak == null && albumGainDb == null && albumPeak == null
}

data class ExtractedLibraryMetadata(
    val artists: List<String> = emptyList(),
    val albumArtist: String? = null,
    val lyrics: String? = null
)

private data class ExtractedTagMetadata(
    val lyrics: String? = null,
    val replayGain: ReplayGainTags = ReplayGainTags(),
    val artists: List<String> = emptyList(),
    val albumArtist: String? = null
)

private class ReplayGainAccumulator {
    var trackGainDb: Float? = null
    var trackPeak: Float? = null
    var albumGainDb: Float? = null
    var albumPeak: Float? = null
    private var r128TrackGainDb: Float? = null
    private var r128AlbumGainDb: Float? = null

    fun acceptTag(rawKey: String, rawValue: String, isOpus: Boolean = false) {
        val key = rawKey.trim().uppercase(Locale.ROOT)
        val value = rawValue.trim()
        if (key.isEmpty() || value.isEmpty()) return

        when (key) {
            "REPLAYGAIN_TRACK_GAIN", "TRACK_GAIN" -> {
                if (trackGainDb == null) {
                    trackGainDb = AudioTagMetadataExtractor.parseReplayGainDb(value)
                }
            }
            "REPLAYGAIN_TRACK_PEAK", "TRACK_PEAK" -> {
                if (trackPeak == null) {
                    trackPeak = AudioTagMetadataExtractor.parseReplayGainPeak(value)
                }
            }
            "REPLAYGAIN_ALBUM_GAIN", "ALBUM_GAIN" -> {
                if (albumGainDb == null) {
                    albumGainDb = AudioTagMetadataExtractor.parseReplayGainDb(value)
                }
            }
            "REPLAYGAIN_ALBUM_PEAK", "ALBUM_PEAK" -> {
                if (albumPeak == null) {
                    albumPeak = AudioTagMetadataExtractor.parseReplayGainPeak(value)
                }
            }
            "R128_TRACK_GAIN" -> {
                if (r128TrackGainDb == null) {
                    r128TrackGainDb = if (isOpus) {
                        AudioTagMetadataExtractor.parseOpusR128GainDb(value)
                    } else {
                        AudioTagMetadataExtractor.parseReplayGainDb(value)
                    }
                }
            }
            "R128_ALBUM_GAIN" -> {
                if (r128AlbumGainDb == null) {
                    r128AlbumGainDb = if (isOpus) {
                        AudioTagMetadataExtractor.parseOpusR128GainDb(value)
                    } else {
                        AudioTagMetadataExtractor.parseReplayGainDb(value)
                    }
                }
            }
        }
    }

    fun applyFallbackTrackGain(gainDb: Float?) {
        if (trackGainDb == null && gainDb != null && gainDb.isFinite()) {
            trackGainDb = gainDb
        }
    }

    fun build(): ReplayGainTags = ReplayGainTags(
        trackGainDb = trackGainDb ?: r128TrackGainDb,
        trackPeak = trackPeak,
        albumGainDb = albumGainDb ?: r128AlbumGainDb,
        albumPeak = albumPeak
    )
}

/**
 * Pure Kotlin audio metadata, ReplayGain, and lyrics extractor for FLAC, MP3, OGG/Opus, WAV, and MP4/M4A files.
 * Extracts embedded lyrics tags (Vorbis comment SYNCEDLYRICS/LYRICS/USLT, ID3v2 USLT/SYLT, MP4 \xa9lyr),
 * ReplayGain loudness/peak tags (Vorbis, Opus R128, ID3v2 TXXX/RVA2, APEv2, MP4 ----),
 * and sidecar .lrc files.
 */
object AudioTagMetadataExtractor {

    private val FLAC_MAGIC = byteArrayOf(0x66, 0x4C, 0x61, 0x43) // "fLaC"
    private val ID3_MAGIC = byteArrayOf(0x49, 0x44, 0x33)         // "ID3"
    private val OGG_MAGIC = byteArrayOf(0x4F, 0x67, 0x67, 0x53)  // "OggS"
    private val RIFF_MAGIC = byteArrayOf(0x52, 0x49, 0x46, 0x46) // "RIFF"
    private val APE_MAGIC = "APETAGEX".toByteArray(StandardCharsets.US_ASCII)

    private const val MAX_METADATA_BLOCK_BYTES = 16 * 1024 * 1024
    private const val MAX_OGG_COMMENT_BYTES = 4 * 1024 * 1024

    /**
     * Parses a ReplayGain dB string such as `"-7.42 dB"`, `"+2.10db"`, or `"-7,42"`.
     */
    fun parseReplayGainDb(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
            .replace("dB", "", ignoreCase = true)
            .replace(",", ".")
            .trim()
        val parsed = cleaned.toFloatOrNull() ?: return null
        return parsed.takeIf { it.isFinite() && it in -60f..60f }
    }

    /**
     * Parses a ReplayGain linear sample peak string such as `"0.988543"`.
     */
    fun parseReplayGainPeak(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().replace(",", ".")
        val parsed = cleaned.toFloatOrNull() ?: return null
        return parsed.takeIf { it.isFinite() && it > 0f && it <= 16f }
    }

    /**
     * Parses an Opus RFC 7845 `R128_TRACK_GAIN` / `R128_ALBUM_GAIN` tag.
     * Standard Opus R128 values are Q7.8 fixed-point integers relative to -23 LUFS,
     * converted here to the ReplayGain 2.0 (-18 LUFS) reference via `(q78 / 256.0f) + 5.0f`.
     * Explicit dB strings (containing `dB` or decimal points) are parsed directly as dB.
     */
    fun parseOpusR128GainDb(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.contains("db", ignoreCase = true) || trimmed.contains('.') || trimmed.contains(',')) {
            return parseReplayGainDb(trimmed)
        }
        val q78 = trimmed.toIntOrNull() ?: return null
        val gainDb = (q78 / 256.0f) + 5.0f
        return gainDb.takeIf { it.isFinite() && it in -60f..60f }
    }

    /**
     * Attempts to find sidecar .lrc or .txt lyrics in the same directory as [audioFile].
     */
    fun findSidecarLyrics(audioFile: File): String? {
        return try {
            val parent = audioFile.parentFile ?: return null
            val baseName = audioFile.nameWithoutExtension

            val lrcFile = File(parent, "$baseName.lrc")
            if (lrcFile.exists() && lrcFile.isFile && lrcFile.length() > 0) {
                return lrcFile.readText(StandardCharsets.UTF_8).trim().takeIf { it.isNotEmpty() }
            }

            val txtFile = File(parent, "$baseName.txt")
            if (txtFile.exists() && txtFile.isFile && txtFile.length() > 0) {
                val content = txtFile.readText(StandardCharsets.UTF_8).trim()
                if (content.contains("[0") || content.lines().size > 3) {
                    return content
                }
            }

            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Extracts multi-value artist tags, album artist, and embedded/sidecar lyrics in a single pass.
     */
    fun extractLibraryMetadata(file: File): ExtractedLibraryMetadata {
        if (!file.exists() || !file.canRead()) return ExtractedLibraryMetadata()
        val sidecar = findSidecarLyrics(file)
        val embedded = try {
            RandomAccessFile(file, "r").use { raf ->
                extractMetadataFromChannel(raf.channel, includeApeFallback = false)
            }
        } catch (_: Exception) {
            try {
                file.inputStream().use { stream ->
                    extractMetadataFromStream(stream)
                }
            } catch (_: Exception) {
                ExtractedTagMetadata()
            }
        }
        return ExtractedLibraryMetadata(
            artists = embedded.artists,
            albumArtist = embedded.albumArtist,
            lyrics = sidecar?.takeIf { it.isNotBlank() } ?: embedded.lyrics
        )
    }

    /**
     * Extracts multi-value artist tags, album artist, and embedded lyrics from an [InputStream].
     */
    fun extractLibraryMetadataFromStream(stream: InputStream): ExtractedLibraryMetadata {
        val meta = extractMetadataFromStream(stream)
        return ExtractedLibraryMetadata(
            artists = meta.artists,
            albumArtist = meta.albumArtist,
            lyrics = meta.lyrics
        )
    }

    /**
     * Extracts embedded lyrics from an audio file on disk, checking sidecar first then embedded tags.
     */
    fun extractLyrics(file: File): String? {
        if (!file.exists() || !file.canRead()) return null

        // 1. Try sidecar .lrc file first
        val sidecar = findSidecarLyrics(file)
        if (!sidecar.isNullOrBlank()) {
            return sidecar
        }

        // 2. Try embedded metadata tags (with seekable FileChannel support for large MP4 files)
        return try {
            RandomAccessFile(file, "r").use { raf ->
                extractMetadataFromChannel(raf.channel).lyrics
            }
        } catch (_: Exception) {
            try {
                file.inputStream().use { stream ->
                    extractFromStream(stream)
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    /**
     * Extracts embedded lyrics from an [InputStream].
     */
    fun extractFromStream(stream: InputStream): String? {
        return extractMetadataFromStream(stream).lyrics
    }

    /**
     * Extracts ReplayGain tags from an audio file on disk using seekable I/O
     * (supporting FLAC, Ogg Vorbis/Opus, MP3 ID3v2 + APEv2, WAV RIFF ID3, and MP4/M4A).
     */
    fun extractReplayGain(file: File): ReplayGainTags? {
        if (!file.exists() || !file.canRead()) return null
        return try {
            RandomAccessFile(file, "r").use { raf ->
                extractReplayGainFromChannel(raf.channel)
            }
        } catch (_: Exception) {
            try {
                file.inputStream().use { stream ->
                    extractReplayGainFromStream(stream)
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    /**
     * Extracts ReplayGain tags from a seekable [FileChannel] (e.g. `File` or `ParcelFileDescriptor`).
     */
    fun extractReplayGainFromChannel(channel: FileChannel): ReplayGainTags? {
        val tags = extractMetadataFromChannel(channel).replayGain
        return tags.takeIf { !it.isEmpty }
    }

    /**
     * Extracts ReplayGain tags from an [InputStream].
     */
    fun extractReplayGainFromStream(stream: InputStream): ReplayGainTags? {
        val tags = extractMetadataFromStream(stream).replayGain
        return tags.takeIf { !it.isEmpty }
    }

    private fun extractMetadataFromChannel(
        channel: FileChannel,
        includeApeFallback: Boolean = true
    ): ExtractedTagMetadata {
        val size = try {
            channel.size()
        } catch (_: Exception) {
            return ExtractedTagMetadata()
        }
        if (size < 4L) return ExtractedTagMetadata()

        val header = ByteArray(12)
        channel.position(0L)
        val headerRead = readChannelFully(channel, header, minOf(12, size.toInt()))
        if (headerRead < 4) return ExtractedTagMetadata()

        val meta = when {
            matchesPrefix(header, FLAC_MAGIC) -> {
                channel.position(0L)
                extractFlacVorbis(ChannelInputStream(channel))
            }
            matchesPrefix(header, OGG_MAGIC) -> {
                channel.position(0L)
                extractOggVorbisOrOpus(ChannelInputStream(channel))
            }
            matchesPrefix(header, ID3_MAGIC) -> {
                channel.position(0L)
                extractId3Metadata(ChannelInputStream(channel))
            }
            matchesPrefix(header, RIFF_MAGIC) && headerRead >= 12 &&
                header[8] == 'W'.code.toByte() && header[9] == 'A'.code.toByte() &&
                header[10] == 'V'.code.toByte() && header[11] == 'E'.code.toByte() -> {
                extractRiffWavId3FromChannel(channel, size)
            }
            isMp4Header(header, headerRead) -> {
                extractMp4FromChannel(channel, size)
            }
            else -> ExtractedTagMetadata()
        }

        if (!includeApeFallback || !meta.replayGain.isEmpty) {
            return meta
        }

        // MP3 / Musepack / WavPack files tagged by mp3gain or foobar2000 often store ReplayGain in APEv2 at EOF
        val apeRg = extractApeV2FromChannel(channel, size)
        return if (apeRg != null && !apeRg.isEmpty) {
            meta.copy(replayGain = apeRg)
        } else {
            meta
        }
    }

    private fun extractMetadataFromStream(stream: InputStream): ExtractedTagMetadata {
        val buffered = stream.buffered(65536)
        buffered.mark(16)
        val header = ByteArray(12)
        val read = readUpTo(buffered, header, 12)
        buffered.reset()

        if (read < 4) return ExtractedTagMetadata()

        return when {
            matchesPrefix(header, FLAC_MAGIC) -> extractFlacVorbis(buffered)
            matchesPrefix(header, OGG_MAGIC) -> extractOggVorbisOrOpus(buffered)
            matchesPrefix(header, ID3_MAGIC) -> extractId3Metadata(buffered)
            matchesPrefix(header, RIFF_MAGIC) && read >= 12 &&
                header[8] == 'W'.code.toByte() && header[9] == 'A'.code.toByte() &&
                header[10] == 'V'.code.toByte() && header[11] == 'E'.code.toByte() -> {
                extractRiffWavId3FromStream(buffered)
            }
            isMp4Header(header, read) -> extractMp4FromStream(buffered)
            else -> extractMp4LegacyScan(buffered)
        }
    }

    private fun matchesPrefix(data: ByteArray, prefix: ByteArray): Boolean {
        if (data.size < prefix.size) return false
        for (i in prefix.indices) {
            if (data[i] != prefix[i]) return false
        }
        return true
    }

    private fun isMp4Header(header: ByteArray, length: Int): Boolean {
        if (length < 8) return false
        return (header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()) ||
            (header[4] == 'm'.code.toByte() && header[5] == 'o'.code.toByte() &&
                header[6] == 'o'.code.toByte() && header[7] == 'v'.code.toByte()) ||
            (header[4] == 'f'.code.toByte() && header[5] == 'r'.code.toByte() &&
                header[6] == 'e'.code.toByte() && header[7] == 'e'.code.toByte()) ||
            (header[4] == 'w'.code.toByte() && header[5] == 'i'.code.toByte() &&
                header[6] == 'd'.code.toByte() && header[7] == 'e'.code.toByte()) ||
            (header[4] == 'm'.code.toByte() && header[5] == 'd'.code.toByte() &&
                header[6] == 'a'.code.toByte() && header[7] == 't'.code.toByte())
    }

    // =========================================================================
    // FLAC & Ogg Vorbis/Opus Vorbis Comments Extractor
    // =========================================================================

    private fun extractFlacVorbis(input: InputStream): ExtractedTagMetadata {
        val magic = ByteArray(4)
        if (!readExact(input, magic, 4) || !matchesPrefix(magic, FLAC_MAGIC)) {
            return ExtractedTagMetadata()
        }

        while (true) {
            val blockHeader = ByteArray(4)
            if (!readExact(input, blockHeader, 4)) break

            val isLast = (blockHeader[0].toInt() and 0x80) != 0
            val blockType = blockHeader[0].toInt() and 0x7F
            val length = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                ((blockHeader[2].toInt() and 0xFF) shl 8) or
                (blockHeader[3].toInt() and 0xFF)

            if (blockType == 4 && length in 8..MAX_METADATA_BLOCK_BYTES) { // VORBIS_COMMENT
                val data = ByteArray(length)
                if (readExact(input, data, length)) {
                    return parseVorbisCommentPayload(data, startOffset = 0, isOpus = false)
                }
                break
            } else {
                if (!skipFully(input, length.toLong())) break
            }

            if (isLast) break
        }

        return ExtractedTagMetadata()
    }

    private fun extractOggVorbisOrOpus(input: InputStream): ExtractedTagMetadata {
        val pageHeader = ByteArray(27)
        val packet1Out = ByteArrayOutputStream()
        var currentPacketIndex = 0

        while (true) {
            if (!readExact(input, pageHeader, 27)) break
            if (!matchesPrefix(pageHeader, OGG_MAGIC)) break

            val segCount = pageHeader[26].toInt() and 0xFF
            val segTable = ByteArray(segCount)
            if (!readExact(input, segTable, segCount)) break

            for (i in 0 until segCount) {
                val segLen = segTable[i].toInt() and 0xFF
                if (currentPacketIndex == 1) {
                    if (packet1Out.size() + segLen > MAX_OGG_COMMENT_BYTES) {
                        return ExtractedTagMetadata()
                    }
                    val segBytes = ByteArray(segLen)
                    if (!readExact(input, segBytes, segLen)) return ExtractedTagMetadata()
                    packet1Out.write(segBytes)
                } else {
                    if (!skipFully(input, segLen.toLong())) return ExtractedTagMetadata()
                }

                if (segLen < 255) {
                    if (currentPacketIndex == 1) {
                        val packet = packet1Out.toByteArray()
                        return when {
                            packet.size >= 7 &&
                                packet[0] == 0x03.toByte() &&
                                packet[1] == 'v'.code.toByte() &&
                                packet[2] == 'o'.code.toByte() &&
                                packet[3] == 'r'.code.toByte() &&
                                packet[4] == 'b'.code.toByte() &&
                                packet[5] == 'i'.code.toByte() &&
                                packet[6] == 's'.code.toByte() ->
                                parseVorbisCommentPayload(packet, startOffset = 7, isOpus = false)
                            packet.size >= 8 &&
                                String(packet, 0, 8, StandardCharsets.US_ASCII) == "OpusTags" ->
                                parseVorbisCommentPayload(packet, startOffset = 8, isOpus = true)
                            else -> ExtractedTagMetadata()
                        }
                    }
                    currentPacketIndex++
                }
            }
        }
        return ExtractedTagMetadata()
    }

    private fun parseVorbisCommentPayload(
        data: ByteArray,
        startOffset: Int,
        isOpus: Boolean
    ): ExtractedTagMetadata {
        if (startOffset < 0 || startOffset >= data.size) return ExtractedTagMetadata()

        var bestLyrics: String? = null
        var bestScore = 0
        val rg = ReplayGainAccumulator()
        val artistValues = mutableListOf<String>()
        val explicitArtistsValues = mutableListOf<String>()
        var albumArtist: String? = null

        val buffer = ByteBuffer.wrap(data, startOffset, data.size - startOffset)
            .order(ByteOrder.LITTLE_ENDIAN)
        if (buffer.remaining() < 4) return ExtractedTagMetadata()

        val vendorLen = buffer.int
        if (vendorLen < 0 || vendorLen > buffer.remaining()) return ExtractedTagMetadata()
        buffer.position(buffer.position() + vendorLen)

        if (buffer.remaining() < 4) return ExtractedTagMetadata()
        val commentCount = buffer.int
        if (commentCount < 0) return ExtractedTagMetadata()

        for (i in 0 until minOf(commentCount, 65536)) {
            if (buffer.remaining() < 4) break
            val commentLen = buffer.int
            if (commentLen < 0 || commentLen > buffer.remaining()) break

            val commentBytes = ByteArray(commentLen)
            buffer.get(commentBytes)
            val commentStr = String(commentBytes, StandardCharsets.UTF_8)
            val eqIdx = commentStr.indexOf('=')
            if (eqIdx > 0) {
                val key = commentStr.substring(0, eqIdx).trim().uppercase(Locale.ROOT)
                val value = commentStr.substring(eqIdx + 1).trim()

                rg.acceptTag(key, value, isOpus = isOpus)

                if (value.isNotBlank()) {
                    when (key) {
                        "ARTIST" -> artistValues.add(value)
                        "ARTISTS" -> explicitArtistsValues.add(value)
                        "ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST" -> {
                            if (albumArtist == null) albumArtist = value
                        }
                    }
                }

                val score = when (key) {
                    "SYNCEDLYRICS" -> 10
                    "LYRICS" -> 8
                    "UNSYNCEDLYRICS" -> 7
                    "USLT" -> 5
                    else -> if (key.contains("SYNCED") && !key.contains("UNSYNCED")) 9 else 0
                }
                if (score > bestScore && value.isNotBlank()) {
                    bestScore = score
                    bestLyrics = value
                }
            }
        }

        val resolvedArtists = when {
            explicitArtistsValues.size > 1 -> explicitArtistsValues
            artistValues.size > 1 -> artistValues
            explicitArtistsValues.isNotEmpty() -> explicitArtistsValues
            else -> artistValues
        }

        return ExtractedTagMetadata(
            lyrics = bestLyrics,
            replayGain = rg.build(),
            artists = resolvedArtists,
            albumArtist = albumArtist
        )
    }

    // =========================================================================
    // ID3v2 (MP3 / AIFF / WAV RIFF) Extractor
    // =========================================================================

    private fun extractId3Metadata(input: InputStream): ExtractedTagMetadata {
        val header = ByteArray(10)
        if (!readExact(input, header, 10)) return ExtractedTagMetadata()
        if (!matchesPrefix(header, ID3_MAGIC)) return ExtractedTagMetadata()

        val majorVersion = header[3].toInt() and 0xFF
        val headerFlags = header[5].toInt() and 0xFF
        val tagSize = decodeSynchsafe(header, 6)

        if (tagSize <= 0 || tagSize > MAX_METADATA_BLOCK_BYTES) return ExtractedTagMetadata()

        val tagData = ByteArray(tagSize)
        val totalRead = readUpTo(input, tagData, tagSize)
        return parseId3TagBody(tagData, totalRead, majorVersion, headerFlags)
    }

    private fun parseId3TagBody(
        rawTagData: ByteArray,
        rawLength: Int,
        majorVersion: Int,
        headerFlags: Int
    ): ExtractedTagMetadata {
        val globalUnsync = (headerFlags and 0x80) != 0
        val tagData: ByteArray
        val totalRead: Int
        if (globalUnsync && majorVersion < 4) {
            tagData = deunsynchronize(rawTagData, 0, rawLength)
            totalRead = tagData.size
        } else {
            tagData = rawTagData
            totalRead = rawLength
        }

        var offset = 0
        // Skip optional extended header (flag 0x40)
        if ((headerFlags and 0x40) != 0 && totalRead >= 4) {
            val extSize = if (majorVersion >= 4) {
                decodeSynchsafe(tagData, 0)
            } else {
                4 + decodeBigEndianInt(tagData, 0)
            }
            if (extSize in 4..totalRead) {
                offset = extSize
            }
        }

        var bestLyrics: String? = null
        var bestScore = 0
        val rg = ReplayGainAccumulator()
        val tpe1Artists = mutableListOf<String>()
        val txxxArtists = mutableListOf<String>()
        var albumArtist: String? = null

        while (offset + 10 <= totalRead) {
            if (tagData[offset] == 0.toByte()) break // padding reached
            val frameId = String(tagData, offset, 4, StandardCharsets.ISO_8859_1)
            offset += 4

            val frameSize = if (majorVersion >= 4) {
                decodeSynchsafe(tagData, offset)
            } else {
                decodeBigEndianInt(tagData, offset)
            }
            offset += 4
            val frameFlagsLow = tagData[offset + 1].toInt() and 0xFF
            offset += 2

            if (frameSize <= 0 || offset + frameSize > totalRead) break

            var payloadData = tagData
            var payloadOffset = offset
            var payloadSize = frameSize

            if (majorVersion >= 4) {
                val hasDataLenIndicator = (frameFlagsLow and 0x01) != 0
                val isFrameUnsync = (frameFlagsLow and 0x02) != 0
                if (hasDataLenIndicator && payloadSize >= 4) {
                    payloadOffset += 4
                    payloadSize -= 4
                }
                if (isFrameUnsync && payloadSize > 0) {
                    payloadData = deunsynchronize(payloadData, payloadOffset, payloadSize)
                    payloadOffset = 0
                    payloadSize = payloadData.size
                }
            }

            when (frameId) {
                "USLT" -> {
                    val lyrics = parseUsltFrame(payloadData, payloadOffset, payloadSize)
                    if (!lyrics.isNullOrBlank() && bestScore < 8) {
                        bestScore = 8
                        bestLyrics = lyrics
                    }
                }
                "SYLT" -> {
                    val lyrics = parseSyltFrame(payloadData, payloadOffset, payloadSize)
                    if (!lyrics.isNullOrBlank() && bestScore < 10) {
                        bestScore = 10
                        bestLyrics = lyrics
                    }
                }
                "TPE1" -> {
                    tpe1Artists.addAll(parseId3TextFrameValues(payloadData, payloadOffset, payloadSize))
                }
                "TPE2" -> {
                    if (albumArtist == null) {
                        val vals = parseId3TextFrameValues(payloadData, payloadOffset, payloadSize)
                        if (vals.isNotEmpty()) {
                            albumArtist = vals.joinToString(", ")
                        }
                    }
                }
                "TXXX" -> {
                    val (desc, text) = parseTxxxFrame(payloadData, payloadOffset, payloadSize)
                    if (!desc.isNullOrBlank() && !text.isNullOrBlank()) {
                        if (desc.equals("LYRICS", ignoreCase = true) ||
                            desc.equals("SYNCEDLYRICS", ignoreCase = true)
                        ) {
                            if (bestScore < 7) {
                                bestScore = 7
                                bestLyrics = text
                            }
                        } else if (desc.equals("ARTISTS", ignoreCase = true)) {
                            txxxArtists.addAll(parseTxxxMultiValues(payloadData, payloadOffset, payloadSize))
                        } else if ((desc.equals("ALBUMARTIST", ignoreCase = true) || desc.equals("ALBUM ARTIST", ignoreCase = true)) && albumArtist == null) {
                            albumArtist = text
                        }
                        rg.acceptTag(desc, text)
                    }
                }
                "RVA2" -> {
                    val rvaGain = parseRva2Frame(payloadData, payloadOffset, payloadSize)
                    rg.applyFallbackTrackGain(rvaGain)
                }
            }

            offset += frameSize
        }

        val resolvedArtists = when {
            txxxArtists.size > 1 -> txxxArtists
            tpe1Artists.size > 1 -> tpe1Artists
            txxxArtists.isNotEmpty() -> txxxArtists
            else -> tpe1Artists
        }

        return ExtractedTagMetadata(
            lyrics = bestLyrics,
            replayGain = rg.build(),
            artists = resolvedArtists,
            albumArtist = albumArtist
        )
    }

    private fun extractRiffWavId3FromChannel(channel: FileChannel, fileSize: Long): ExtractedTagMetadata {
        var pos = 12L
        val chunkHeader = ByteArray(8)
        while (pos + 8L <= fileSize) {
            channel.position(pos)
            if (readChannelFully(channel, chunkHeader, 8) != 8) break
            val chunkId = String(chunkHeader, 0, 4, StandardCharsets.US_ASCII)
            val chunkSize = decodeLittleEndianUInt(chunkHeader, 0 + 4)
            if (chunkSize < 0L || pos + 8L + chunkSize > fileSize) break
            if ((chunkId == "id3 " || chunkId == "ID3 ") && chunkSize in 10L..MAX_METADATA_BLOCK_BYTES.toLong()) {
                val bytes = ByteArray(chunkSize.toInt())
                if (readChannelFully(channel, bytes, bytes.size) == bytes.size) {
                    return extractId3Metadata(ByteArrayInputStream(bytes))
                }
                break
            }
            val padded = chunkSize + (chunkSize and 1L)
            pos += 8L + padded
        }
        return ExtractedTagMetadata()
    }

    private fun extractRiffWavId3FromStream(input: InputStream): ExtractedTagMetadata {
        val riffHeader = ByteArray(12)
        if (!readExact(input, riffHeader, 12)) return ExtractedTagMetadata()
        val chunkHeader = ByteArray(8)
        while (readExact(input, chunkHeader, 8)) {
            val chunkId = String(chunkHeader, 0, 4, StandardCharsets.US_ASCII)
            val chunkSize = decodeLittleEndianUInt(chunkHeader, 4)
            if (chunkSize < 0L || chunkSize > 256L * 1024 * 1024) break
            if ((chunkId == "id3 " || chunkId == "ID3 ") && chunkSize in 10L..MAX_METADATA_BLOCK_BYTES.toLong()) {
                val bytes = ByteArray(chunkSize.toInt())
                if (readExact(input, bytes, bytes.size)) {
                    return extractId3Metadata(ByteArrayInputStream(bytes))
                }
                break
            }
            val padded = chunkSize + (chunkSize and 1L)
            if (!skipFully(input, padded)) break
        }
        return ExtractedTagMetadata()
    }

    private fun parseRva2Frame(data: ByteArray, offset: Int, size: Int): Float? {
        if (size < 5) return null
        val end = offset + size
        var cursor = offset
        while (cursor < end && data[cursor] != 0.toByte()) {
            cursor++
        }
        if (cursor >= end) return null
        cursor++ // skip null terminator

        while (cursor + 4 <= end) {
            val channelType = data[cursor].toInt() and 0xFF
            val rawAdj = ((data[cursor + 1].toInt() shl 8) or (data[cursor + 2].toInt() and 0xFF)).toShort()
            val peakBits = data[cursor + 3].toInt() and 0xFF
            val peakBytes = (peakBits + 7) / 8
            cursor += 4 + peakBytes
            if (channelType == 1) { // Master volume
                return rawAdj / 512.0f
            }
        }
        return null
    }

    private fun parseUsltFrame(data: ByteArray, offset: Int, size: Int): String? {
        if (size < 5) return null
        val encodingByte = data[offset].toInt() and 0xFF
        val charset = getCharset(encodingByte)

        var cursor = offset + 4 // 1 byte enc + 3 bytes lang
        cursor = skipTerminatedString(data, cursor, offset + size, encodingByte)

        val lyricsLen = (offset + size) - cursor
        if (lyricsLen <= 0) return null

        return try {
            String(data, cursor, lyricsLen, charset).trim().trim('\u0000')
        } catch (_: Exception) {
            null
        }
    }

    private fun parseSyltFrame(data: ByteArray, offset: Int, size: Int): String? {
        if (size < 6) return null
        val encodingByte = data[offset].toInt() and 0xFF
        val charset = getCharset(encodingByte)
        var cursor = offset + 6
        cursor = skipTerminatedString(data, cursor, offset + size, encodingByte)

        val sb = StringBuilder()
        while (cursor < offset + size) {
            val textStart = cursor
            cursor = skipTerminatedString(data, cursor, offset + size, encodingByte)
            val lineText = String(data, textStart, cursor - textStart, charset).trim().trim('\u0000')
            if (cursor + 4 <= offset + size) {
                val timeMs = ((data[cursor].toLong() and 0xFF) shl 24) or
                    ((data[cursor + 1].toLong() and 0xFF) shl 16) or
                    ((data[cursor + 2].toLong() and 0xFF) shl 8) or
                    (data[cursor + 3].toLong() and 0xFF)
                cursor += 4
                val min = timeMs / 60000
                val sec = (timeMs % 60000) / 1000
                val frac = (timeMs % 1000) / 10
                sb.append(String.format(Locale.US, "[%02d:%02d.%02d]%s\n", min, sec, frac, lineText))
            } else {
                break
            }
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    private fun parseId3TextFrameValues(data: ByteArray, offset: Int, size: Int): List<String> {
        if (size < 2) return emptyList()
        val encodingByte = data[offset].toInt() and 0xFF
        val charset = getCharset(encodingByte)
        val raw = try {
            String(data, offset + 1, size - 1, charset)
        } catch (_: Exception) {
            return emptyList()
        }
        return raw.split('\u0000')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun parseTxxxMultiValues(data: ByteArray, offset: Int, size: Int): List<String> {
        if (size < 2) return emptyList()
        val encodingByte = data[offset].toInt() and 0xFF
        val charset = getCharset(encodingByte)
        val cursor = offset + 1
        val descEnd = skipTerminatedString(data, cursor, offset + size, encodingByte)
        val textLen = (offset + size) - descEnd
        if (textLen <= 0) return emptyList()
        val raw = try {
            String(data, descEnd, textLen, charset)
        } catch (_: Exception) {
            return emptyList()
        }
        return raw.split('\u0000')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun parseTxxxFrame(data: ByteArray, offset: Int, size: Int): Pair<String?, String?> {
        if (size < 2) return Pair(null, null)
        val encodingByte = data[offset].toInt() and 0xFF
        val charset = getCharset(encodingByte)
        val cursor = offset + 1
        val descEnd = skipTerminatedString(data, cursor, offset + size, encodingByte)
        val descLen = descEnd - cursor
        val desc = if (descLen > 0) String(data, cursor, descLen, charset).trim().trim('\u0000') else null
        val textLen = (offset + size) - descEnd
        val text = if (textLen > 0) String(data, descEnd, textLen, charset).trim().trim('\u0000') else null
        return Pair(desc, text)
    }

    private fun skipTerminatedString(data: ByteArray, start: Int, end: Int, encoding: Int): Int {
        var pos = start
        val isTwoByte = encoding == 1 || encoding == 2
        while (pos < end) {
            if (isTwoByte) {
                if (pos + 1 < end && data[pos] == 0.toByte() && data[pos + 1] == 0.toByte()) {
                    return pos + 2
                }
                pos += 2
            } else {
                if (data[pos] == 0.toByte()) {
                    return pos + 1
                }
                pos++
            }
        }
        return end
    }

    private fun getCharset(encoding: Int): Charset = when (encoding) {
        1 -> StandardCharsets.UTF_16
        2 -> StandardCharsets.UTF_16BE
        3 -> StandardCharsets.UTF_8
        else -> StandardCharsets.ISO_8859_1
    }

    private fun deunsynchronize(data: ByteArray, offset: Int, length: Int): ByteArray {
        val out = ByteArrayOutputStream(length)
        var i = 0
        while (i < length) {
            val b = data[offset + i]
            out.write(b.toInt() and 0xFF)
            if (b == 0xFF.toByte() && i + 1 < length && data[offset + i + 1] == 0.toByte()) {
                i += 2
            } else {
                i++
            }
        }
        return out.toByteArray()
    }

    // =========================================================================
    // APEv2 EOF Tag Extractor (MP3Gain / foobar2000)
    // =========================================================================

    private fun extractApeV2FromChannel(channel: FileChannel, fileSize: Long): ReplayGainTags? {
        if (fileSize < 32L) return null

        val candidateOffsets = mutableListOf(fileSize - 32L)
        if (fileSize >= 160L) {
            val id3v1Marker = ByteArray(3)
            channel.position(fileSize - 128L)
            if (readChannelFully(channel, id3v1Marker, 3) == 3 &&
                id3v1Marker[0] == 'T'.code.toByte() &&
                id3v1Marker[1] == 'A'.code.toByte() &&
                id3v1Marker[2] == 'G'.code.toByte()
            ) {
                candidateOffsets.add(0, fileSize - 160L)
            }
        }

        val footer = ByteArray(32)
        for (footerOffset in candidateOffsets) {
            if (footerOffset < 0L) continue
            channel.position(footerOffset)
            if (readChannelFully(channel, footer, 32) != 32) continue
            if (!matchesPrefix(footer, APE_MAGIC)) continue

            val buf = ByteBuffer.wrap(footer).order(ByteOrder.LITTLE_ENDIAN)
            val version = buf.getInt(8)
            val tagSize = buf.getInt(12).toLong() and 0xFFFFFFFFL // excludes optional header, includes footer
            val itemCount = buf.getInt(16)
            if (version != 2000 || tagSize < 32L || tagSize > MAX_METADATA_BLOCK_BYTES || itemCount !in 1..4096) {
                continue
            }

            val itemsSize = (tagSize - 32L).toInt()
            val itemsStart = footerOffset - itemsSize
            if (itemsStart < 0L || itemsSize <= 0) continue

            val itemsBytes = ByteArray(itemsSize)
            channel.position(itemsStart)
            if (readChannelFully(channel, itemsBytes, itemsSize) != itemsSize) continue

            val rg = parseApeV2Items(itemsBytes, itemCount)
            if (!rg.isEmpty) return rg
        }
        return null
    }

    private fun parseApeV2Items(data: ByteArray, itemCount: Int): ReplayGainTags {
        val rg = ReplayGainAccumulator()
        var pos = 0
        for (i in 0 until itemCount) {
            if (pos + 8 > data.size) break
            val valLen = decodeLittleEndianInt(data, pos)
            val flags = decodeLittleEndianInt(data, pos + 4)
            pos += 8

            val keyStart = pos
            while (pos < data.size && data[pos] != 0.toByte()) {
                pos++
            }
            if (pos >= data.size) break
            val key = String(data, keyStart, pos - keyStart, StandardCharsets.UTF_8)
            pos++ // skip null terminator

            if (valLen < 0 || pos + valLen > data.size) break
            val itemType = (flags ushr 1) and 0x03
            if (itemType == 0) { // UTF-8 text item
                val value = String(data, pos, valLen, StandardCharsets.UTF_8)
                rg.acceptTag(key, value)
            }
            pos += valLen
        }
        return rg.build()
    }

    // =========================================================================
    // MP4 / M4A Box Parser (\xa9lyr & ---- freeform ReplayGain atoms)
    // =========================================================================

    private fun extractMp4FromChannel(channel: FileChannel, fileSize: Long): ExtractedTagMetadata {
        val moovBounds = findMp4BoxInChannel(channel, 0L, fileSize, "moov") ?: return ExtractedTagMetadata()
        val udtaBounds = findMp4BoxInChannel(channel, moovBounds.first, moovBounds.second, "udta")
            ?: return ExtractedTagMetadata()
        val metaBounds = findMp4BoxInChannel(channel, udtaBounds.first, udtaBounds.second, "meta")
            ?: return ExtractedTagMetadata()
        val metaChildStart = resolveMp4MetaChildStartFromChannel(channel, metaBounds.first, metaBounds.second)
        val ilstBounds = findMp4BoxInChannel(channel, metaChildStart, metaBounds.second, "ilst")
            ?: return ExtractedTagMetadata()

        val ilstLen = (ilstBounds.second - ilstBounds.first).toInt()
        if (ilstLen <= 0 || ilstLen > MAX_METADATA_BLOCK_BYTES) return ExtractedTagMetadata()
        val ilstBytes = ByteArray(ilstLen)
        channel.position(ilstBounds.first)
        if (readChannelFully(channel, ilstBytes, ilstLen) != ilstLen) return ExtractedTagMetadata()
        return parseMp4IlstBytes(ilstBytes, 0, ilstLen)
    }

    private fun findMp4BoxInChannel(
        channel: FileChannel,
        start: Long,
        end: Long,
        targetType: String
    ): Pair<Long, Long>? {
        val hdr = ByteArray(16)
        var pos = start
        while (pos + 8L <= end) {
            channel.position(pos)
            if (readChannelFully(channel, hdr, 8) != 8) break
            val size32 = decodeBigEndianUInt(hdr, 0)
            val type = String(hdr, 4, 4, StandardCharsets.ISO_8859_1)
            val headerBytes: Long
            val boxSize: Long
            when (size32) {
                0L -> {
                    headerBytes = 8L
                    boxSize = end - pos
                }
                1L -> {
                    if (pos + 16L > end) break
                    if (readChannelFully(channel, hdr, 8) != 8) break
                    headerBytes = 16L
                    boxSize = ByteBuffer.wrap(hdr, 0, 8).order(ByteOrder.BIG_ENDIAN).long
                }
                else -> {
                    headerBytes = 8L
                    boxSize = size32
                }
            }
            if (boxSize < headerBytes || pos + boxSize > end) break
            val contentStart = pos + headerBytes
            val boxEnd = pos + boxSize
            if (type == targetType) {
                return Pair(contentStart, boxEnd)
            }
            pos = boxEnd
        }
        return null
    }

    private fun resolveMp4MetaChildStartFromChannel(channel: FileChannel, start: Long, end: Long): Long {
        if (start + 12L > end) return start
        val probe = ByteArray(8)
        channel.position(start)
        if (readChannelFully(channel, probe, 8) != 8) return start
        val directType = String(probe, 4, 4, StandardCharsets.ISO_8859_1)
        return if (directType == "hdlr" || directType == "ilst" || directType == "mhdr") {
            start
        } else {
            start + 4L
        }
    }

    private fun extractMp4FromStream(input: InputStream): ExtractedTagMetadata {
        val hdr = ByteArray(8)
        val ext = ByteArray(8)
        while (readExact(input, hdr, 8)) {
            val size32 = decodeBigEndianUInt(hdr, 0)
            val type = String(hdr, 4, 4, StandardCharsets.ISO_8859_1)
            val payloadSize: Long
            if (size32 == 1L) {
                if (!readExact(input, ext, 8)) break
                val full = ByteBuffer.wrap(ext).order(ByteOrder.BIG_ENDIAN).long
                payloadSize = full - 16L
            } else if (size32 == 0L) {
                // Unknown size running to EOF: read up to cap if moov, else stop
                if (type == "moov") {
                    val rest = readUpToCap(input, MAX_METADATA_BLOCK_BYTES) ?: return ExtractedTagMetadata()
                    return parseMp4MoovBytes(rest)
                }
                break
            } else {
                payloadSize = size32 - 8L
            }

            if (payloadSize < 0L) break
            if (type == "moov" && payloadSize <= MAX_METADATA_BLOCK_BYTES.toLong()) {
                val moovBytes = ByteArray(payloadSize.toInt())
                if (readExact(input, moovBytes, moovBytes.size)) {
                    return parseMp4MoovBytes(moovBytes)
                }
                break
            } else {
                if (!skipFully(input, payloadSize)) break
            }
        }
        return ExtractedTagMetadata()
    }

    private fun parseMp4MoovBytes(moov: ByteArray): ExtractedTagMetadata {
        val udta = findMp4BoxInBytes(moov, 0, moov.size, "udta") ?: return ExtractedTagMetadata()
        val meta = findMp4BoxInBytes(moov, udta.first, udta.second, "meta") ?: return ExtractedTagMetadata()
        val metaChildStart = if (meta.first + 8 <= meta.second) {
            val directType = String(moov, meta.first + 4, 4, StandardCharsets.ISO_8859_1)
            if (directType == "hdlr" || directType == "ilst" || directType == "mhdr") meta.first else meta.first + 4
        } else {
            meta.first
        }
        val ilst = findMp4BoxInBytes(moov, metaChildStart, meta.second, "ilst") ?: return ExtractedTagMetadata()
        return parseMp4IlstBytes(moov, ilst.first, ilst.second)
    }

    private fun parseMp4IlstBytes(data: ByteArray, start: Int, end: Int): ExtractedTagMetadata {
        var lyrics: String? = null
        val rg = ReplayGainAccumulator()
        val artistValues = mutableListOf<String>()
        val freeformArtists = mutableListOf<String>()
        var albumArtist: String? = null
        var pos = start

        while (pos + 8 <= end) {
            val size = decodeBigEndianUInt(data, pos)
            if (size < 8L || pos + size > end) break
            val boxEnd = (pos + size).toInt()
            val contentStart = pos + 8
            val isLyricsAtom = data[pos + 4] == 0xA9.toByte() &&
                data[pos + 5] == 'l'.code.toByte() &&
                data[pos + 6] == 'y'.code.toByte() &&
                data[pos + 7] == 'r'.code.toByte()
            val isArtistAtom = data[pos + 4] == 0xA9.toByte() &&
                data[pos + 5] == 'A'.code.toByte() &&
                data[pos + 6] == 'R'.code.toByte() &&
                data[pos + 7] == 'T'.code.toByte()
            val type = String(data, pos + 4, 4, StandardCharsets.ISO_8859_1)

            if (isLyricsAtom) {
                val values = parseMp4DataBoxStrings(data, contentStart, boxEnd)
                if (values.isNotEmpty()) {
                    lyrics = values.first()
                }
            } else if (isArtistAtom) {
                artistValues.addAll(parseMp4DataBoxStrings(data, contentStart, boxEnd))
            } else if (type == "aART") {
                if (albumArtist == null) {
                    albumArtist = parseMp4DataBoxStrings(data, contentStart, boxEnd).firstOrNull()
                }
            } else if (type == "----") {
                val nameBox = findMp4BoxInBytes(data, contentStart, boxEnd, "name")
                val dataBox = findMp4BoxInBytes(data, contentStart, boxEnd, "data")
                if (nameBox != null && dataBox != null &&
                    nameBox.first + 4 <= nameBox.second &&
                    dataBox.first + 8 <= dataBox.second
                ) {
                    val nameStr = String(
                        data,
                        nameBox.first + 4,
                        nameBox.second - (nameBox.first + 4),
                        StandardCharsets.UTF_8
                    ).trim()
                    val allDataValues = parseMp4DataBoxStrings(data, contentStart, boxEnd)
                    val valueStr = allDataValues.firstOrNull().orEmpty()
                    if (valueStr.isNotEmpty()) {
                        if (nameStr.equals("ARTISTS", ignoreCase = true)) {
                            freeformArtists.addAll(allDataValues.flatMap { it.split('\u0000') }.map { it.trim() }.filter { it.isNotEmpty() })
                        } else if ((nameStr.equals("ALBUMARTIST", ignoreCase = true) || nameStr.equals("ALBUM ARTIST", ignoreCase = true)) && albumArtist == null) {
                            albumArtist = valueStr
                        }
                        rg.acceptTag(nameStr, valueStr)
                    }
                }
            }

            pos = boxEnd
        }

        val resolvedArtists = when {
            freeformArtists.size > 1 -> freeformArtists
            artistValues.size > 1 -> artistValues
            freeformArtists.isNotEmpty() -> freeformArtists
            else -> artistValues
        }

        return ExtractedTagMetadata(
            lyrics = lyrics,
            replayGain = rg.build(),
            artists = resolvedArtists,
            albumArtist = albumArtist
        )
    }

    private fun parseMp4DataBoxStrings(data: ByteArray, start: Int, end: Int): List<String> {
        val values = mutableListOf<String>()
        var pos = start
        while (pos + 8 <= end) {
            val size32 = decodeBigEndianUInt(data, pos)
            if (size32 < 8L || pos + size32 > end) break
            val boxEnd = (pos + size32).toInt()
            val type = String(data, pos + 4, 4, StandardCharsets.ISO_8859_1)
            if (type == "data" && pos + 16 <= boxEnd) {
                val typeIndicator = data[pos + 11].toInt() and 0xFF
                val charset = if (typeIndicator == 2) StandardCharsets.UTF_16BE else StandardCharsets.UTF_8
                val textStart = pos + 16
                val textLen = boxEnd - textStart
                if (textLen > 0) {
                    val str = String(data, textStart, textLen, charset).trim().trim('\u0000')
                    if (str.isNotEmpty()) values.add(str)
                }
            }
            pos = boxEnd
        }
        return values
    }

    private fun findMp4BoxInBytes(data: ByteArray, start: Int, end: Int, targetType: String): Pair<Int, Int>? {
        var pos = start
        while (pos + 8 <= end) {
            val size32 = decodeBigEndianUInt(data, pos)
            val type = String(data, pos + 4, 4, StandardCharsets.ISO_8859_1)
            val headerBytes: Int
            val boxSize: Long
            when (size32) {
                0L -> {
                    headerBytes = 8
                    boxSize = (end - pos).toLong()
                }
                1L -> {
                    if (pos + 16 > end) break
                    headerBytes = 16
                    boxSize = ByteBuffer.wrap(data, pos + 8, 8).order(ByteOrder.BIG_ENDIAN).long
                }
                else -> {
                    headerBytes = 8
                    boxSize = size32
                }
            }
            if (boxSize < headerBytes || pos + boxSize > end) break
            val contentStart = pos + headerBytes
            val boxEnd = (pos + boxSize).toInt()
            if (type == targetType) {
                return Pair(contentStart, boxEnd)
            }
            pos = boxEnd
        }
        return null
    }

    private fun extractMp4LegacyScan(input: InputStream): ExtractedTagMetadata {
        val buffer = ByteArray(128 * 1024)
        val read = readUpTo(input, buffer, buffer.size)
        if (read < 16) return ExtractedTagMetadata()

        val needle = byteArrayOf(0xA9.toByte(), 0x6C, 0x79, 0x72)
        for (i in 0 until read - needle.size - 16) {
            var found = true
            for (j in needle.indices) {
                if (buffer[i + j] != needle[j]) {
                    found = false
                    break
                }
            }
            if (found) {
                val after = i + needle.size
                for (k in after until minOf(after + 32, read - 8)) {
                    if (buffer[k] == 'd'.code.toByte() &&
                        buffer[k + 1] == 'a'.code.toByte() &&
                        buffer[k + 2] == 't'.code.toByte() &&
                        buffer[k + 3] == 'a'.code.toByte()
                    ) {
                        val textStart = k + 12
                        val atomSize = decodeBigEndianInt(buffer, k - 4)
                        val textLen = maxOf(0, atomSize - 16)
                        if (textStart + textLen <= read) {
                            return ExtractedTagMetadata(
                                lyrics = String(buffer, textStart, textLen, StandardCharsets.UTF_8).trim()
                            )
                        }
                    }
                }
            }
        }
        return ExtractedTagMetadata()
    }

    // =========================================================================
    // Shared Binary I/O Helpers
    // =========================================================================

    private fun decodeSynchsafe(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0x7F) shl 21) or
            ((data[offset + 1].toInt() and 0x7F) shl 14) or
            ((data[offset + 2].toInt() and 0x7F) shl 7) or
            (data[offset + 3].toInt() and 0x7F)

    private fun decodeBigEndianInt(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)

    private fun decodeBigEndianUInt(data: ByteArray, offset: Int): Long =
        decodeBigEndianInt(data, offset).toLong() and 0xFFFFFFFFL

    private fun decodeLittleEndianInt(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    private fun decodeLittleEndianUInt(data: ByteArray, offset: Int): Long =
        decodeLittleEndianInt(data, offset).toLong() and 0xFFFFFFFFL

    private fun readUpTo(input: InputStream, dest: ByteArray, maxBytes: Int): Int {
        var total = 0
        while (total < maxBytes) {
            val r = input.read(dest, total, maxBytes - total)
            if (r <= 0) break
            total += r
        }
        return total
    }

    private fun readExact(input: InputStream, dest: ByteArray, length: Int): Boolean {
        return readUpTo(input, dest, length) == length
    }

    private fun readUpToCap(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val r = input.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (r <= 0) break
            out.write(buf, 0, r)
            total += r
        }
        return out.toByteArray()
    }

    private fun readChannelFully(channel: FileChannel, dest: ByteArray, length: Int): Int {
        val bb = ByteBuffer.wrap(dest, 0, length)
        var total = 0
        while (bb.hasRemaining()) {
            val r = channel.read(bb)
            if (r <= 0) break
            total += r
        }
        return total
    }

    private fun skipFully(input: InputStream, bytesToSkip: Long): Boolean {
        var remaining = bytesToSkip
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() == -1) return false
                remaining--
            }
        }
        return true
    }

    private class ChannelInputStream(private val channel: FileChannel) : InputStream() {
        private val single = ByteArray(1)

        override fun read(): Int {
            val n = read(single, 0, 1)
            return if (n == 1) single[0].toInt() and 0xFF else -1
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val bb = ByteBuffer.wrap(b, off, len)
            return channel.read(bb)
        }

        override fun skip(n: Long): Long {
            if (n <= 0L) return 0L
            val cur = channel.position()
            val size = channel.size()
            val target = minOf(size, cur + n)
            channel.position(target)
            return target - cur
        }
    }
}
