package com.secondjb.prism.core.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.secondjb.prism.core.metadata.ArtistNameParser
import com.secondjb.prism.core.metadata.AudioTagMetadataExtractor
import com.secondjb.prism.domain.model.Album
import com.secondjb.prism.domain.model.Artist
import com.secondjb.prism.domain.model.ListeningStats
import com.secondjb.prism.domain.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Scans local storage audio files and album artwork via Android MediaStore.
 */
class MediaStoreAudioRepository(
    private val context: Context,
    private val preferencesRepository: PrismPreferencesRepository? = null,
    private val artistSplitRepository: ArtistSplitRepository? = null
) {

    private val albumArtUriBase = Uri.parse("content://media/external/audio/albumart")
    private var cachedTracks: List<Track>? = null
    @Volatile
    private var diskCacheInvalidated: Boolean = false
    private var inFlightLoad: CompletableDeferred<List<Track>>? = null
    private val cacheMutex = Mutex()
    private val cacheDb: LibraryCacheDatabase? by lazy {
        try {
            LibraryCacheDatabase(context.applicationContext)
        } catch (_: Exception) {
            null
        }
    }

    fun invalidateCache() {
        cachedTracks = null
        diskCacheInvalidated = true
    }

    suspend fun loadAllTracks(forceRefresh: Boolean = false): List<Track> = withContext(Dispatchers.IO) {
        var existingInFlight: CompletableDeferred<List<Track>>? = null
        var ownedDeferred: CompletableDeferred<List<Track>>? = null

        cacheMutex.withLock {
            if (!forceRefresh && !diskCacheInvalidated) {
                cachedTracks?.let { return@withContext it }
            }
            val currentInFlight = inFlightLoad
            if (currentInFlight != null && currentInFlight.isActive && !forceRefresh) {
                existingInFlight = currentInFlight
            } else {
                val newDeferred = CompletableDeferred<List<Track>>()
                inFlightLoad = newDeferred
                ownedDeferred = newDeferred
            }
        }

        if (existingInFlight != null) {
            return@withContext existingInFlight!!.await()
        }

        val deferred = ownedDeferred!!
        try {
            if (diskCacheInvalidated) {
                try {
                    cacheDb?.clearCache()
                } catch (_: Exception) {}
            } else if (!forceRefresh) {
                val diskCached = try {
                    cacheDb?.loadCachedTracks().orEmpty()
                } catch (_: Exception) {
                    emptyList()
                }
                if (diskCached.isNotEmpty()) {
                    cacheMutex.withLock {
                        cachedTracks = diskCached
                    }
                    deferred.complete(diskCached)
                    return@withContext diskCached
                }
            }

            val tracks = mutableListOf<Track>()
            val prefs = preferencesRepository?.preferences?.value
            val included = prefs?.includedFolders ?: emptySet()
            val excluded = prefs?.excludedFolders ?: emptySet()
            val minDurationMs = (prefs?.minDurationSeconds ?: 10) * 1000L
            val enabledFormats = prefs?.enabledFormats
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }

            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.MIME_TYPE,
                MediaStore.Audio.Media.YEAR,
                MediaStore.Audio.Media.TRACK,
                MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.DATE_MODIFIED,
                MediaStore.Audio.Media.DATA,
                "album_artist"
            )

            val selection = if (minDurationMs > 0) {
                "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= $minDurationMs"
            } else {
                "${MediaStore.Audio.Media.IS_MUSIC} != 0"
            }
            val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

            try {
                context.contentResolver.query(collection, projection, selection, null, sortOrder)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                    val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                    val yearCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
                    val trackCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                    val dateModifiedCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
                    val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                    val albumArtistCol = cursor.getColumnIndex("album_artist")

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val contentUri = ContentUris.withAppendedId(collection, id).toString()
                        val title = cursor.getString(titleCol) ?: "Unknown Title"
                        val mediaStoreArtist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" && it.isNotBlank() } ?: "Unknown Artist"
                        val album = cursor.getString(albumCol)?.takeIf { it != "<unknown>" } ?: "Unknown Album"
                        val albumId = cursor.getLong(albumIdCol)
                        val artworkUri = ContentUris.withAppendedId(albumArtUriBase, albumId).toString()
                        val durationMs = cursor.getLong(durationCol)
                        val mimeType = cursor.getString(mimeCol) ?: ""
                        val year = cursor.getInt(yearCol).takeIf { it > 0 }
                        val trackNum = cursor.getInt(trackCol).takeIf { it > 0 }
                        val rawDateAdded = cursor.getLong(dateCol)
                        val rawDateModified = if (dateModifiedCol != -1) cursor.getLong(dateModifiedCol) else 0L
                        val filePath = if (dataCol != -1) cursor.getString(dataCol) else null
                        val mediaStoreAlbumArtist = if (albumArtistCol != -1) {
                            cursor.getString(albumArtistCol)?.takeIf { it != "<unknown>" && it.isNotBlank() }
                        } else null

                        val format = resolveFormatFromMime(mimeType, filePath)
                        if (durationMs < minDurationMs) continue
                        if (!isFormatEnabled(format, enabledFormats)) continue

                        if (filePath != null) {
                            if (included.isNotEmpty() && included.none { inc -> filePath.contains(inc, ignoreCase = true) || filePath.startsWith(inc, ignoreCase = true) }) {
                                continue
                            }
                            if (excluded.isNotEmpty() && excluded.any { exc -> filePath.contains(exc, ignoreCase = true) || filePath.startsWith(exc, ignoreCase = true) }) {
                                continue
                            }
                        }

                        val audioFile = filePath?.let { File(it) }
                        val fileLastModifiedMs = if (audioFile != null && audioFile.exists()) {
                            audioFile.lastModified()
                        } else {
                            0L
                        }
                        val effectiveDateAddedMs = resolveEffectiveDateAddedMs(
                            dateAddedRaw = rawDateAdded,
                            dateModifiedRaw = rawDateModified,
                            fileLastModifiedMs = fileLastModifiedMs
                        )

                        val tagMeta = if (audioFile != null && audioFile.exists() && audioFile.canRead()) {
                            AudioTagMetadataExtractor.extractLibraryMetadata(audioFile)
                        } else {
                            null
                        }

                        val tagArtists = tagMeta?.artists.orEmpty()
                        val displayArtist = when {
                            tagArtists.size > 1 -> tagArtists.joinToString(", ")
                            mediaStoreArtist == "Unknown Artist" && tagArtists.isNotEmpty() -> tagArtists.first()
                            else -> mediaStoreArtist
                        }
                        val resolvedAlbumArtist = tagMeta?.albumArtist?.takeIf { it.isNotBlank() } ?: mediaStoreAlbumArtist

                        tracks.add(
                            Track(
                                id = id.toString(),
                                uri = contentUri,
                                title = title,
                                artist = displayArtist,
                                album = album,
                                durationMs = durationMs,
                                sampleRate = if (format == "FLAC") 96000 else 44100,
                                bitDepth = if (format == "FLAC") 24 else 16,
                                channels = 2,
                                bitRateKbps = if (format == "FLAC") 1411 else 320,
                                format = format,
                                artworkUri = artworkUri,
                                lyrics = tagMeta?.lyrics,
                                filePath = filePath,
                                year = year,
                                trackNumber = trackNum,
                                dateAdded = effectiveDateAddedMs,
                                albumArtist = resolvedAlbumArtist,
                                artists = tagArtists
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                // Return whatever was read or empty
            }

            val wasDiskInvalidated = diskCacheInvalidated
            diskCacheInvalidated = false
            val prevCached = cacheMutex.withLock {
                val prev = cachedTracks
                cachedTracks = tracks
                prev
            }
            if (forceRefresh || wasDiskInvalidated || prevCached == null || hasLibraryChanged(prevCached, tracks)) {
                try {
                    cacheDb?.replaceCachedTracks(tracks)
                } catch (_: Exception) {
                    // Ignore cache write errors on restricted contexts
                }
            }
            deferred.complete(tracks)
            tracks
        } catch (t: Throwable) {
            deferred.completeExceptionally(t)
            throw t
        } finally {
            cacheMutex.withLock {
                if (inFlightLoad === deferred) {
                    inFlightLoad = null
                }
            }
        }
    }

    suspend fun loadAlbums(): List<Album> = withContext(Dispatchers.IO) {
        buildAlbumsFromTracks(loadAllTracks(), artistSplitRepository?.snapshot?.value)
    }

    suspend fun loadArtists(): List<Artist> = withContext(Dispatchers.IO) {
        buildArtistsFromTracks(loadAllTracks(), artistSplitRepository?.snapshot?.value)
    }

    fun computeStats(tracks: List<Track>): ListeningStats {
        val totalSecs = tracks.sumOf { it.durationMs } / 1000
        val flacCount = tracks.count { it.format.equals("FLAC", ignoreCase = true) }
        val hiResCount = tracks.count { it.audioFormatInfo.isHiRes }
        val splitSnap = artistSplitRepository?.snapshot?.value
        val artistCounts = HashMap<String, Int>()
        val artistDisplay = HashMap<String, String>()
        for (t in tracks) {
            val resolved = resolveArtistsForTrack(t, splitSnap)
            for (name in resolved) {
                val key = name.lowercase()
                artistDisplay.putIfAbsent(key, name)
                artistCounts[key] = (artistCounts[key] ?: 0) + 1
            }
        }
        val topArtistKey = artistCounts.maxByOrNull { it.value }?.key
        val topArtist = topArtistKey?.let { artistDisplay[it] }

        val topAlbum = tracks.groupBy { it.album }
            .maxByOrNull { it.value.size }?.key

        return ListeningStats(
            totalTracksPlayed = tracks.size,
            totalListeningSeconds = totalSecs,
            topArtist = topArtist,
            topAlbum = topAlbum,
            flacTracksCount = flacCount,
            hiResTracksCount = hiResCount
        )
    }

    private fun isFormatEnabled(format: String, enabledFormats: Set<String>?): Boolean {
        if (enabledFormats == null) return true
        if (enabledFormats.contains(format)) return true
        if (format.equals("AAC", ignoreCase = true) || format.equals("M4A", ignoreCase = true)) {
            return enabledFormats.contains("M4A") || enabledFormats.contains("AAC")
        }
        return false
    }

    private fun resolveFormatFromMime(mime: String, filePath: String? = null): String = when {
        mime.contains("flac", ignoreCase = true) || filePath?.endsWith(".flac", ignoreCase = true) == true -> "FLAC"
        mime.contains("wav", ignoreCase = true) || filePath?.endsWith(".wav", ignoreCase = true) == true -> "WAV"
        mime.contains("opus", ignoreCase = true) || filePath?.endsWith(".opus", ignoreCase = true) == true -> "OPUS"
        mime.contains("ogg", ignoreCase = true) || filePath?.endsWith(".ogg", ignoreCase = true) == true -> "OGG"
        mime.contains("m4a", ignoreCase = true) || mime.contains("mp4", ignoreCase = true) || filePath?.endsWith(".m4a", ignoreCase = true) == true -> "M4A"
        mime.contains("aac", ignoreCase = true) || filePath?.endsWith(".aac", ignoreCase = true) == true -> "AAC"
        else -> "MP3"
    }

    companion object {
        private const val MILLIS_THRESHOLD = 100_000_000_000L

        /**
         * Resolves an effective `dateAdded` timestamp in epoch milliseconds.
         * MediaStore `DATE_ADDED` reflects when Android indexed/copied the file (e.g., via Syncthing or USB),
         * whereas `DATE_MODIFIED` / `File.lastModified()` preserves the original file `mtime`.
         * Taking the earliest valid positive timestamp avoids copy-time skew while normalizing seconds to ms.
         */
        fun resolveEffectiveDateAddedMs(
            dateAddedRaw: Long,
            dateModifiedRaw: Long,
            fileLastModifiedMs: Long
        ): Long {
            val candidates = listOfNotNull(
                normalizeToMillis(dateAddedRaw),
                normalizeToMillis(dateModifiedRaw),
                fileLastModifiedMs.takeIf { it > 0L }
            )
            return candidates.minOrNull() ?: 0L
        }

        private fun normalizeToMillis(raw: Long): Long? {
            if (raw <= 0L) return null
            return if (raw < MILLIS_THRESHOLD) raw * 1000L else raw
        }

        fun resolveArtistsForTrack(
            track: Track,
            splitSnapshot: ArtistSplitSnapshot? = null
        ): List<String> {
            val override = splitSnapshot?.let { snap ->
                snap.trackOverrides[track.id]?.takeIf { it.isNotEmpty() }
                    ?: snap.artistStringOverrides[track.artist.trim().lowercase()]?.takeIf { it.isNotEmpty() }
            }
            val protected = splitSnapshot?.verifiedSingleArtists ?: emptySet()
            return ArtistNameParser.resolveTrackArtists(
                track = track,
                extraProtectedArtists = protected,
                manualOverride = override
            )
        }

        fun resolveAlbumArtistName(
            track: Track,
            splitSnapshot: ArtistSplitSnapshot? = null
        ): String {
            val explicitAlbumArtist = track.albumArtist?.trim()?.takeIf {
                it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true)
            }
            if (explicitAlbumArtist != null) return explicitAlbumArtist
            return resolveArtistsForTrack(track, splitSnapshot).firstOrNull() ?: track.artist
        }

        fun buildAlbumsFromTracks(
            tracks: List<Track>,
            splitSnapshot: ArtistSplitSnapshot? = null
        ): List<Album> {
            return tracks.groupBy {
                it.album.trim().ifBlank { "Unknown Album" }.lowercase()
            }
                .values
                .map { albumTracks ->
                    val displayTitle = albumTracks.firstNotNullOfOrNull {
                        it.album.trim().takeIf { a -> a.isNotEmpty() }
                    } ?: "Unknown Album"
                    val distinctAlbumArtists = albumTracks.mapNotNull {
                        it.albumArtist?.trim()?.takeIf { aa ->
                            aa.isNotEmpty() && !aa.equals("<unknown>", ignoreCase = true)
                        }
                    }.distinctBy { it.lowercase() }
                    val distinctTrackArtists = albumTracks.map {
                        it.artist.trim().ifBlank { "Unknown Artist" }
                    }.distinctBy { it.lowercase() }
                    val displayArtist = when {
                        distinctAlbumArtists.size == 1 -> distinctAlbumArtists.first()
                        distinctTrackArtists.size == 1 -> distinctTrackArtists.first()
                        else -> "Various Artists"
                    }
                    Album(
                        id = displayTitle.lowercase().hashCode().toString(),
                        title = displayTitle,
                        artist = displayArtist,
                        artworkUri = albumTracks.firstNotNullOfOrNull { it.artworkUri?.takeIf { u -> u.isNotBlank() } },
                        trackCount = albumTracks.size,
                        year = albumTracks.mapNotNull { it.year }.minOrNull()
                    )
                }
                .sortedBy { it.title.lowercase() }
        }

        fun buildArtistsFromTracks(
            tracks: List<Track>,
            splitSnapshot: ArtistSplitSnapshot? = null
        ): List<Artist> {
            class ArtistAccumulator(
                var displayName: String,
                val trackIds: MutableSet<String> = linkedSetOf(),
                val albumKeys: MutableSet<String> = linkedSetOf(),
                var artworkUri: String? = null
            )

            val grouped = LinkedHashMap<String, ArtistAccumulator>()
            for (track in tracks) {
                val resolvedArtists = resolveArtistsForTrack(track, splitSnapshot)
                for (artistName in resolvedArtists) {
                    val key = artistName.trim().lowercase()
                    if (key.isEmpty()) continue
                    val acc = grouped.getOrPut(key) { ArtistAccumulator(displayName = artistName.trim()) }
                    acc.trackIds.add(track.id)
                    acc.albumKeys.add("${track.album.trim().lowercase()}|${resolveAlbumArtistName(track, splitSnapshot).lowercase()}")
                    if (acc.artworkUri == null && !track.artworkUri.isNullOrBlank()) {
                        acc.artworkUri = track.artworkUri
                    }
                }
            }

            return grouped.values.map { acc ->
                Artist(
                    id = acc.displayName.lowercase().hashCode().toString(),
                    name = acc.displayName,
                    trackCount = acc.trackIds.size,
                    albumCount = acc.albumKeys.size,
                    artworkUri = acc.artworkUri
                )
            }.sortedBy { it.name.lowercase() }
        }
    }
}
