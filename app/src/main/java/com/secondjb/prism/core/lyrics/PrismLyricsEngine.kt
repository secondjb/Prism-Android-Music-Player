package com.secondjb.prism.core.lyrics

import android.content.Context
import android.net.Uri
import com.secondjb.prism.core.metadata.AudioTagMetadataExtractor
import com.secondjb.prism.domain.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/**
 * Robust 3-tier lyrics engine for Prism Android:
 * 1. Checks sidecar .lrc/.txt files in track directory
 * 2. Extracts embedded Vorbis/ID3/MP4 metadata tags
 * 3. Fallbacks to LRCLIB online API (if online auto-fetch is enabled)
 */
class PrismLyricsEngine(context: Context) {

    private val appContext = context.applicationContext

    private fun cacheKey(track: Track): String = "${track.id}|${track.title}|${track.artist}"

    suspend fun resolveLyrics(
        track: Track,
        allowOnlineFetch: Boolean = true
    ): String? = withContext(Dispatchers.IO) {
        val key = cacheKey(track)
        // 0. Cache hit
        synchronized(sharedLyricsCache) { sharedLyricsCache[key] }?.let { return@withContext it }

        // 1. In-memory track model lyrics
        if (!track.lyrics.isNullOrBlank()) {
            synchronized(sharedLyricsCache) { sharedLyricsCache[key] = track.lyrics }
            return@withContext track.lyrics
        }

        // 2. Direct filesystem inspection (Sidecar .lrc or embedded tags)
        val path = track.filePath
        if (!path.isNullOrBlank()) {
            val audioFile = File(path)
            if (audioFile.exists()) {
                val extracted = AudioTagMetadataExtractor.extractLyrics(audioFile)
                if (!extracted.isNullOrBlank()) {
                    synchronized(sharedLyricsCache) { sharedLyricsCache[key] = extracted }
                    return@withContext extracted
                }
            }
        }

        // 3. Fallback: stream from ContentResolver Uri for embedded tags
        try {
            val uri = Uri.parse(track.uri)
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                val embedded = AudioTagMetadataExtractor.extractFromStream(stream)
                if (!embedded.isNullOrBlank()) {
                    synchronized(sharedLyricsCache) { sharedLyricsCache[key] = embedded }
                    return@withContext embedded
                }
            }
        } catch (_: Exception) {}

        // 4. Online LRCLIB Fetch (if explicitly enabled)
        if (allowOnlineFetch) {
            val online = LrclibClient.fetchLyrics(
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationSecs = track.durationSecs
            )
            if (!online.isNullOrBlank()) {
                synchronized(sharedLyricsCache) { sharedLyricsCache[key] = online }
                return@withContext online
            }
        }

        null
    }

    fun clearCache() {
        synchronized(sharedLyricsCache) { sharedLyricsCache.clear() }
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 64
        private val sharedLyricsCache: MutableMap<String, String> = Collections.synchronizedMap(
            object : LinkedHashMap<String, String>(MAX_CACHE_ENTRIES, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
                    return size > MAX_CACHE_ENTRIES
                }
            }
        )
    }
}
