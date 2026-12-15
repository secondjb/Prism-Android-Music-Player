package com.secondjb.prism.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.secondjb.prism.domain.model.Track
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * SQLite WAL cache for local MediaStore tracks, enabling instant cold-start hydration
 * while MediaStore diffs are synced in the background.
 */
class LibraryCacheDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS cached_tracks (
                id TEXT PRIMARY KEY,
                uri TEXT NOT NULL,
                title TEXT NOT NULL,
                artist TEXT NOT NULL,
                album TEXT NOT NULL,
                duration_ms INTEGER NOT NULL,
                sample_rate INTEGER NOT NULL,
                bit_depth INTEGER NOT NULL,
                channels INTEGER NOT NULL,
                bit_rate_kbps INTEGER,
                format TEXT NOT NULL,
                artwork_uri TEXT,
                file_path TEXT,
                genre TEXT,
                year INTEGER,
                track_number INTEGER,
                disc_number INTEGER,
                date_added INTEGER NOT NULL,
                album_artist TEXT,
                artists_json TEXT,
                lyrics TEXT
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS cached_tracks")
        onCreate(db)
    }

    fun loadCachedTracks(): List<Track> {
        val result = mutableListOf<Track>()
        val db = readableDatabase
        var offset = 0
        while (true) {
            var rowsInPage = 0
            db.rawQuery(
                "SELECT id, uri, title, artist, album, duration_ms, sample_rate, bit_depth, channels, bit_rate_kbps, format, artwork_uri, file_path, genre, year, track_number, disc_number, date_added, album_artist, artists_json, lyrics FROM cached_tracks ORDER BY title COLLATE NOCASE ASC LIMIT ? OFFSET ?",
                arrayOf(CACHE_PAGE_SIZE.toString(), offset.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    rowsInPage++
                    val artistsJson = if (cursor.isNull(19)) null else cursor.getString(19)
                    val parsedArtists = if (!artistsJson.isNullOrBlank()) {
                        try {
                            cacheJson.decodeFromString<List<String>>(artistsJson)
                        } catch (_: Exception) {
                            emptyList()
                        }
                    } else {
                        emptyList()
                    }
                    result.add(
                        Track(
                            id = cursor.getString(0),
                            uri = cursor.getString(1),
                            title = cursor.getString(2),
                            artist = cursor.getString(3),
                            album = cursor.getString(4),
                            durationMs = cursor.getLong(5),
                            sampleRate = cursor.getInt(6),
                            bitDepth = cursor.getInt(7),
                            channels = cursor.getInt(8),
                            bitRateKbps = if (cursor.isNull(9)) null else cursor.getInt(9),
                            format = cursor.getString(10),
                            artworkUri = if (cursor.isNull(11)) null else cursor.getString(11),
                            filePath = if (cursor.isNull(12)) null else cursor.getString(12),
                            genre = if (cursor.isNull(13)) null else cursor.getString(13),
                            year = if (cursor.isNull(14)) null else cursor.getInt(14),
                            trackNumber = if (cursor.isNull(15)) null else cursor.getInt(15),
                            discNumber = if (cursor.isNull(16)) null else cursor.getInt(16),
                            dateAdded = cursor.getLong(17),
                            albumArtist = if (cursor.isNull(18)) null else cursor.getString(18),
                            artists = parsedArtists,
                            lyrics = if (cursor.isNull(20)) null else cursor.getString(20)
                        )
                    )
                }
            }
            if (rowsInPage < CACHE_PAGE_SIZE) break
            offset += rowsInPage
        }
        return result
    }

    fun replaceCachedTracks(tracks: List<Track>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("cached_tracks", null, null)
            val values = ContentValues()
            for (t in tracks) {
                values.clear()
                values.put("id", t.id)
                values.put("uri", t.uri)
                values.put("title", t.title)
                values.put("artist", t.artist)
                values.put("album", t.album)
                values.put("duration_ms", t.durationMs)
                values.put("sample_rate", t.sampleRate)
                values.put("bit_depth", t.bitDepth)
                values.put("channels", t.channels)
                if (t.bitRateKbps != null) values.put("bit_rate_kbps", t.bitRateKbps) else values.putNull("bit_rate_kbps")
                values.put("format", t.format)
                if (t.artworkUri != null) values.put("artwork_uri", t.artworkUri) else values.putNull("artwork_uri")
                if (t.filePath != null) values.put("file_path", t.filePath) else values.putNull("file_path")
                if (t.genre != null) values.put("genre", t.genre) else values.putNull("genre")
                if (t.year != null) values.put("year", t.year) else values.putNull("year")
                if (t.trackNumber != null) values.put("track_number", t.trackNumber) else values.putNull("track_number")
                if (t.discNumber != null) values.put("disc_number", t.discNumber) else values.putNull("disc_number")
                values.put("date_added", t.dateAdded)
                if (t.albumArtist != null) values.put("album_artist", t.albumArtist) else values.putNull("album_artist")
                if (t.artists.isNotEmpty()) values.put("artists_json", cacheJson.encodeToString(t.artists)) else values.putNull("artists_json")
                val cachedLyrics = t.lyrics?.takeIf { it.isNotBlank() }?.take(MAX_CACHED_LYRICS_CHARS)
                if (cachedLyrics != null) values.put("lyrics", cachedLyrics) else values.putNull("lyrics")
                db.insertWithOnConflict("cached_tracks", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearCache() {
        writableDatabase.delete("cached_tracks", null, null)
    }

    companion object {
        private const val DB_NAME = "prism_library_cache.db"
        private const val DB_VERSION = 2
        private const val CACHE_PAGE_SIZE = 100
        private const val MAX_CACHED_LYRICS_CHARS = 32_768
        private val cacheJson = Json { ignoreUnknownKeys = true; isLenient = true }
    }
}

fun hasLibraryChanged(cached: List<Track>, scanned: List<Track>): Boolean {
    if (cached.size != scanned.size) return true
    for (i in cached.indices) {
        val a = cached[i]
        val b = scanned[i]
        if (a.id != b.id ||
            a.title != b.title ||
            a.artist != b.artist ||
            a.album != b.album ||
            a.albumArtist != b.albumArtist ||
            a.artists != b.artists ||
            a.durationMs != b.durationMs ||
            a.filePath != b.filePath ||
            a.dateAdded != b.dateAdded ||
            a.year != b.year ||
            a.trackNumber != b.trackNumber ||
            a.lyrics != b.lyrics
        ) {
            return true
        }
    }
    return false
}
