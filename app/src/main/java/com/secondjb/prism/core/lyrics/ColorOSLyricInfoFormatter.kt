package com.secondjb.prism.core.lyrics

import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.components.lyrics.LrcParser
import com.secondjb.prism.ui.components.lyrics.LyricLine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

data class ColorOSLyricPayload(
    val json: String,
    val hasTranslation: Boolean
)

/**
 * Formats Prism's parsed lyrics (line-timed LRC, word-timed LRC, TTML, and translations)
 * into the ColorOS SystemUI / ColorOS-Live-Lyrics-Bridge `MediaMetadata["lyricInfo"]` JSON contract.
 */
object ColorOSLyricInfoFormatter {

    private val TIMED_LRC_LINE_REGEX = Regex("""\[\d{1,2}:\d{2}(?:[.:]\d{2,3})?].*""")
    private const val MAX_TTML_CHARS = 150_000
    private const val MAX_JSON_BYTES = 400_000

    fun buildTrackKey(track: Track): String {
        return "${track.id}|${track.title.lowercase(Locale.ROOT)}|${track.artist.lowercase(Locale.ROOT)}|${track.durationSecs}"
    }

    fun format(
        track: Track,
        rawLyrics: String?,
        sessionGeneration: Long
    ): ColorOSLyricPayload? {
        if (rawLyrics.isNullOrBlank()) return null

        val isTtml = LrcParser.isTtmlContent(rawLyrics)
        val hasTimedTags = isTtml || rawLyrics.lineSequence().any { TIMED_LRC_LINE_REGEX.matches(it.trim()) }
        if (!hasTimedTags) return null

        val parsedLines = LrcParser.parse(rawLyrics).filter { it.text.isNotBlank() }
        if (parsedLines.isEmpty()) return null

        val normalizedLines = normalizeTimestamps(parsedLines)
        val lyricLrc = buildLineTimedLrc(normalizedLines)
        if (lyricLrc.isBlank()) return null

        val hasWordTiming = normalizedLines.any { it.second.hasExplicitSyllables && it.second.syllables.isNotEmpty() }
        val rawLyricLrc = if (hasWordTiming) buildWordTimedLrc(normalizedLines) else null

        val translationLrc = buildTranslationLrc(normalizedLines)
        val hasTranslation = !translationLrc.isNullOrBlank()

        val compactedTtml = if (
            isTtml &&
            rawLyrics.length <= MAX_TTML_CHARS &&
            !rawLyrics.contains("lyricOffset", ignoreCase = true)
        ) {
            rawLyrics.replace(Regex(">\\s+<"), "><").trim()
        } else {
            null
        }

        var serialized = buildPayloadJson(
            track = track,
            trackKey = buildTrackKey(track),
            sessionGeneration = sessionGeneration.coerceAtLeast(1L),
            lyric = lyricLrc,
            rawLyric = rawLyricLrc,
            translationLyric = translationLrc,
            ttml = compactedTtml
        ).toString()

        if (serialized.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES && compactedTtml != null) {
            serialized = buildPayloadJson(
                track = track,
                trackKey = buildTrackKey(track),
                sessionGeneration = sessionGeneration.coerceAtLeast(1L),
                lyric = lyricLrc,
                rawLyric = rawLyricLrc,
                translationLyric = translationLrc,
                ttml = null
            ).toString()
        }
        if (serialized.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES && rawLyricLrc != null) {
            serialized = buildPayloadJson(
                track = track,
                trackKey = buildTrackKey(track),
                sessionGeneration = sessionGeneration.coerceAtLeast(1L),
                lyric = lyricLrc,
                rawLyric = null,
                translationLyric = translationLrc,
                ttml = null
            ).toString()
        }
        if (serialized.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES) {
            return null
        }

        return ColorOSLyricPayload(
            json = serialized,
            hasTranslation = hasTranslation
        )
    }

    private fun buildPayloadJson(
        track: Track,
        trackKey: String,
        sessionGeneration: Long,
        lyric: String,
        rawLyric: String?,
        translationLyric: String?,
        ttml: String?
    ): JsonObject = buildJsonObject {
        put("songName", track.title)
        put("artist", track.artist)
        if (track.album.isNotBlank()) {
            put("album", track.album)
        }
        put("songId", track.id)
        put("lyricType", 0)
        put("lyric", lyric)
        if (!rawLyric.isNullOrBlank()) {
            put("rawLyric", rawLyric)
        }
        if (!translationLyric.isNullOrBlank()) {
            put("translationLyric", translationLyric)
        }
        if (!ttml.isNullOrBlank()) {
            put("ttml", ttml)
        }
        put("provider", "com.secondjb.prism")
        put("source", "com.secondjb.prism-android")
        put("trackKey", trackKey)
        put("sessionGeneration", sessionGeneration)
        put("noLyric", false)
    }

    private fun normalizeTimestamps(lines: List<LyricLine>): List<Pair<Long, LyricLine>> {
        var lastTimeMs = 0L
        return lines.map { line ->
            val clamped = line.timestampMs.coerceAtLeast(lastTimeMs)
            lastTimeMs = clamped
            clamped to line
        }
    }

    private fun buildLineTimedLrc(lines: List<Pair<Long, LyricLine>>): String {
        val sb = StringBuilder()
        for ((timeMs, line) in lines) {
            sb.append('[').append(formatTimestamp(timeMs)).append(']').append(line.text.trim()).append('\n')
        }
        return sb.toString()
    }

    private fun buildWordTimedLrc(lines: List<Pair<Long, LyricLine>>): String {
        val sb = StringBuilder()
        for ((lineTimeMs, line) in lines) {
            sb.append('[').append(formatTimestamp(lineTimeMs)).append(']')
            if (line.hasExplicitSyllables && line.syllables.isNotEmpty()) {
                var prevWordTime = lineTimeMs
                for (i in line.syllables.indices) {
                    val syl = line.syllables[i]
                    val wordTime = syl.timeMs.coerceAtLeast(prevWordTime)
                    prevWordTime = wordTime
                    sb.append('<').append(formatTimestamp(wordTime)).append('>').append(syl.text)
                    if (i < line.syllables.lastIndex && syl.hasTrailingSpace) {
                        sb.append(' ')
                    }
                }
                val lastSyl = line.syllables.last()
                val terminalTime = (lastSyl.timeMs + lastSyl.durationMs).coerceAtLeast(prevWordTime)
                sb.append('<').append(formatTimestamp(terminalTime)).append('>')
            } else {
                sb.append('<').append(formatTimestamp(lineTimeMs)).append('>').append(line.text.trim())
            }
            sb.append('\n')
        }
        return sb.toString()
    }

    private fun buildTranslationLrc(lines: List<Pair<Long, LyricLine>>): String? {
        val sb = StringBuilder()
        for ((timeMs, line) in lines) {
            val trans = line.translation?.trim()
            if (!trans.isNullOrBlank() && trans != line.text.trim()) {
                sb.append('[').append(formatTimestamp(timeMs)).append(']').append(trans).append('\n')
            }
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    internal fun formatTimestamp(timeMs: Long): String {
        val safeMs = timeMs.coerceAtLeast(0L)
        val minutes = safeMs / 60_000L
        val seconds = (safeMs % 60_000L) / 1_000L
        val millis = safeMs % 1_000L
        return String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, millis)
    }
}
