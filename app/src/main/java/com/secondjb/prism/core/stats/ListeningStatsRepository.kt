package com.secondjb.prism.core.stats

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.secondjb.prism.core.sync.protocol.SyncListeningEventItem
import com.secondjb.prism.domain.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

/**
 * Listening event representing a played song, interoperable with Prism Windows listening_stats.db.
 */
data class ListeningEventRecord(
    val id: Long = 0,
    val songTitle: String,
    val artistName: String,
    val albumName: String?,
    val genre: String?,
    val durationMs: Long,
    val playedAt: String
)

data class StatTopItem(
    val name: String,
    val count: Int,
    val listenedMs: Long,
    val subtitle: String? = null,
    val artworkUri: String? = null,
    val album: String? = null
)

enum class StatsFilterRange {
    ALL_TIME,
    YEAR,
    THIRTY_DAYS,
    SEVEN_DAYS,
    TODAY
}

enum class StatsMetric {
    TIME,
    PLAYS
}

data class DailyStatPoint(
    val dateLabel: String,
    val streams: Int,
    val minutes: Long
)

data class EntityListeningStats(
    val title: String,
    val subtitle: String? = null,
    val totalPlays: Int = 0,
    val totalSeconds: Long = 0L,
    val firstPlayedAt: String? = null,
    val lastPlayedAt: String? = null,
    val hourlyStreams: List<Int> = List(24) { 0 },
    val hourlyMinutes: List<Long> = List(24) { 0L }
)

data class AggregatedStats(
    val totalTracksPlayed: Int = 0,
    val totalListeningSeconds: Long = 0L,
    val topArtist: String? = null,
    val topAlbum: String? = null,
    val topSong: String? = null,
    val topArtistsList: List<StatTopItem> = emptyList(),
    val topSongsList: List<StatTopItem> = emptyList(),
    val topAlbumsList: List<StatTopItem> = emptyList(),
    val listeningHabitsHours: List<Int> = List(24) { 0 },
    val listeningMinutesByHour: List<Long> = List(24) { 0L },
    val uniqueDaysStreamed: Int = 0,
    val uniqueTracksCount: Int = 0,
    val uniqueAlbumsCount: Int = 0,
    val uniqueArtistsCount: Int = 0,
    val avgStreamsPerDay: Double = 0.0,
    val avgMinutesPerDay: Double = 0.0,
    val dailySeries: List<DailyStatPoint> = emptyList()
)

private val statsIsoFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
private val statsMonthYearFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)
private val statsMonthDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)

/**
 * Formats a human-readable label for a stats filter range and period offset.
 * `periodOffset == 0` is the current period, `-1` is the previous period, etc.
 */
fun formatPeriodLabel(
    range: StatsFilterRange,
    periodOffset: Int = 0,
    now: LocalDate = LocalDate.now()
): String {
    return when (range) {
        StatsFilterRange.ALL_TIME -> "Lifetime"
        StatsFilterRange.TODAY -> when (periodOffset) {
            0 -> "Today"
            -1 -> "Yesterday"
            else -> now.plusDays(periodOffset.toLong()).format(statsMonthDayFormatter)
        }
        StatsFilterRange.SEVEN_DAYS -> when (periodOffset) {
            0 -> "This Week"
            -1 -> "Last Week"
            else -> {
                val end = now.plusDays(periodOffset.toLong() * 7L)
                val start = end.minusDays(6L)
                "${start.format(statsMonthDayFormatter)} – ${end.format(statsMonthDayFormatter)}"
            }
        }
        StatsFilterRange.THIRTY_DAYS -> {
            val target = YearMonth.from(now).plusMonths(periodOffset.toLong())
            target.format(statsMonthYearFormatter)
        }
        StatsFilterRange.YEAR -> {
            (now.year + periodOffset).toString()
        }
    }
}

private class MutableStatAccumulator(
    val name: String,
    val subtitle: String? = null,
    val album: String? = null,
    var count: Int = 0,
    var listenedMs: Long = 0L,
    var artworkUri: String? = null
) {
    fun toStatTopItem() = StatTopItem(
        name = name,
        count = count,
        listenedMs = listenedMs,
        subtitle = subtitle,
        artworkUri = artworkUri,
        album = album
    )
}

/**
 * Pure-Kotlin aggregation engine for computing rich [AggregatedStats] from raw [ListeningEventRecord]s.
 */
fun computeAggregatedStatsFromEvents(
    events: List<ListeningEventRecord>,
    metric: StatsMetric = StatsMetric.TIME,
    libraryTracks: List<Track> = emptyList(),
    zoneId: ZoneId = ZoneId.systemDefault()
): AggregatedStats {
    if (events.isEmpty()) {
        return AggregatedStats()
    }

    val totalPlays = events.size
    var totalMs = 0L

    val artBySong = HashMap<String, String?>(libraryTracks.size)
    val artByAlbum = HashMap<String, String?>(libraryTracks.size)
    val artByArtist = HashMap<String, String?>(libraryTracks.size)
    for (track in libraryTracks) {
        val artistLower = track.artist.lowercase()
        artBySong.putIfAbsent("${track.title.lowercase()}::$artistLower", track.artworkUri)
        if (track.album.isNotBlank()) {
            artByAlbum.putIfAbsent("${track.album.lowercase()}::$artistLower", track.artworkUri)
        }
        if (track.artist.isNotBlank()) {
            artByArtist.putIfAbsent(artistLower, track.artworkUri)
        }
    }

    val artistMap = HashMap<String, MutableStatAccumulator>()
    val songMap = HashMap<String, MutableStatAccumulator>()
    val albumMap = HashMap<String, MutableStatAccumulator>()
    val habits = IntArray(24) { 0 }
    val hourDurationMs = LongArray(24) { 0L }
    val dailyStreams = HashMap<LocalDate, Int>()
    val dailyDurationMs = HashMap<LocalDate, Long>()

    for (e in events) {
        totalMs += e.durationMs
        val artistLower = e.artistName.lowercase()

        val artistAcc = artistMap.getOrPut(e.artistName) {
            MutableStatAccumulator(
                name = e.artistName,
                subtitle = "Artist",
                artworkUri = artByArtist[artistLower]
            )
        }
        artistAcc.count++
        artistAcc.listenedMs += e.durationMs
        if (artistAcc.artworkUri == null) {
            artistAcc.artworkUri = artByArtist[artistLower]
        }

        val songKey = "${e.songTitle} - ${e.artistName}"
        val songLookupKey = "${e.songTitle.lowercase()}::$artistLower"
        val songAcc = songMap.getOrPut(songKey) {
            MutableStatAccumulator(
                name = e.songTitle,
                subtitle = e.artistName,
                album = e.albumName,
                artworkUri = artBySong[songLookupKey]
            )
        }
        songAcc.count++
        songAcc.listenedMs += e.durationMs
        if (songAcc.artworkUri == null) {
            songAcc.artworkUri = artBySong[songLookupKey]
        }

        if (!e.albumName.isNullOrBlank()) {
            val albumKey = "${e.albumName} - ${e.artistName}"
            val albumLookupKey = "${e.albumName.lowercase()}::$artistLower"
            val albumAcc = albumMap.getOrPut(albumKey) {
                MutableStatAccumulator(
                    name = e.albumName,
                    subtitle = e.artistName,
                    artworkUri = artByAlbum[albumLookupKey]
                )
            }
            albumAcc.count++
            albumAcc.listenedMs += e.durationMs
            if (albumAcc.artworkUri == null) {
                albumAcc.artworkUri = artByAlbum[albumLookupKey]
            }
        }

        try {
            val localZoned = LocalDateTime.parse(e.playedAt, statsIsoFormatter)
                .atZone(ZoneOffset.UTC)
                .withZoneSameInstant(zoneId)
            val hour = localZoned.hour
            if (hour in 0..23) {
                habits[hour]++
                hourDurationMs[hour] += e.durationMs
            }
            val date = localZoned.toLocalDate()
            dailyStreams[date] = (dailyStreams[date] ?: 0) + 1
            dailyDurationMs[date] = (dailyDurationMs[date] ?: 0L) + e.durationMs
        } catch (_: Exception) {}
    }

    val comparator = if (metric == StatsMetric.TIME) {
        compareByDescending<StatTopItem> { it.listenedMs }.thenByDescending { it.count }
    } else {
        compareByDescending<StatTopItem> { it.count }.thenByDescending { it.listenedMs }
    }

    val topArtists = artistMap.values.map { it.toStatTopItem() }.sortedWith(comparator)
    val topSongs = songMap.values.map { it.toStatTopItem() }.sortedWith(comparator)
    val topAlbums = albumMap.values.map { it.toStatTopItem() }.sortedWith(comparator)

    val uniqueDays = dailyStreams.size
    val totalMinutes = totalMs / 60_000.0
    val dailySeries = dailyStreams.keys.sorted().map { date ->
        DailyStatPoint(
            dateLabel = date.toString(),
            streams = dailyStreams[date] ?: 0,
            minutes = (dailyDurationMs[date] ?: 0L) / 60_000L
        )
    }

    return AggregatedStats(
        totalTracksPlayed = totalPlays,
        totalListeningSeconds = totalMs / 1000L,
        topArtist = topArtists.firstOrNull()?.name,
        topAlbum = topAlbums.firstOrNull()?.name,
        topSong = topSongs.firstOrNull()?.name,
        topArtistsList = topArtists,
        topSongsList = topSongs,
        topAlbumsList = topAlbums,
        listeningHabitsHours = habits.toList(),
        listeningMinutesByHour = hourDurationMs.map { it / 60_000L },
        uniqueDaysStreamed = uniqueDays,
        uniqueTracksCount = songMap.size,
        uniqueAlbumsCount = albumMap.size,
        uniqueArtistsCount = artistMap.size,
        avgStreamsPerDay = if (uniqueDays > 0) totalPlays.toDouble() / uniqueDays else 0.0,
        avgMinutesPerDay = if (uniqueDays > 0) totalMinutes / uniqueDays else 0.0,
        dailySeries = dailySeries
    )
}

/**
 * Pure-Kotlin helper to compute [EntityListeningStats] for a filtered list of events.
 */
fun computeEntityStatsFromEvents(
    title: String,
    subtitle: String? = null,
    events: List<ListeningEventRecord>,
    zoneId: ZoneId = ZoneId.systemDefault()
): EntityListeningStats {
    if (events.isEmpty()) {
        return EntityListeningStats(title = title, subtitle = subtitle)
    }
    var totalMs = 0L
    var firstPlayed: String? = null
    var lastPlayed: String? = null
    val hourlyStreams = IntArray(24) { 0 }
    val hourlyMs = LongArray(24) { 0L }

    for (e in events) {
        totalMs += e.durationMs
        if (firstPlayed == null || e.playedAt < firstPlayed) firstPlayed = e.playedAt
        if (lastPlayed == null || e.playedAt > lastPlayed) lastPlayed = e.playedAt
        try {
            val hour = LocalDateTime.parse(e.playedAt, statsIsoFormatter)
                .atZone(ZoneOffset.UTC)
                .withZoneSameInstant(zoneId)
                .hour
            if (hour in 0..23) {
                hourlyStreams[hour]++
                hourlyMs[hour] += e.durationMs
            }
        } catch (_: Exception) {}
    }

    return EntityListeningStats(
        title = title,
        subtitle = subtitle,
        totalPlays = events.size,
        totalSeconds = totalMs / 1000L,
        firstPlayedAt = firstPlayed,
        lastPlayedAt = lastPlayed,
        hourlyStreams = hourlyStreams.toList(),
        hourlyMinutes = hourlyMs.map { it / 60_000L }
    )
}

class ListeningStatsDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context, "listening_stats.db", null, 3) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS listening_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                song_title TEXT NOT NULL,
                artist_name TEXT NOT NULL,
                album_name TEXT,
                genre TEXT,
                duration_ms INTEGER NOT NULL,
                played_at DATETIME DEFAULT CURRENT_TIMESTAMP
            )
            """.trimIndent()
        )
        createIndexes(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            db.execSQL(
                """
                DELETE FROM listening_events
                WHERE id NOT IN (
                    SELECT MIN(id) FROM listening_events
                    GROUP BY song_title, artist_name, duration_ms, played_at
                )
                """.trimIndent()
            )
            db.execSQL("DROP INDEX IF EXISTS idx_listening_events_dedup")
            createIndexes(db)
        }
    }

    private fun createIndexes(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_listening_events_played_at ON listening_events(played_at)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_listening_events_dedup ON listening_events(song_title, artist_name, duration_ms, played_at)")
    }
}

class ListeningStatsRepository(context: Context) {
    private val dbHelper = ListeningStatsDatabaseHelper(context.applicationContext)
    private val isoFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val localZone: ZoneId = ZoneId.systemDefault()

    private val _statsUpdateTrigger = MutableStateFlow(0L)
    val statsUpdateTrigger: StateFlow<Long> = _statsUpdateTrigger.asStateFlow()

    private val _localEventLoggedTrigger = MutableStateFlow(0L)
    val localEventLoggedTrigger: StateFlow<Long> = _localEventLoggedTrigger.asStateFlow()

    suspend fun logListeningEvent(
        track: Track,
        durationMs: Long
    ) = withContext(Dispatchers.IO) {
        try {
            val db = dbHelper.writableDatabase
            val values = ContentValues().apply {
                put("song_title", track.title)
                put("artist_name", track.artist)
                put("album_name", track.album)
                put("genre", track.genre)
                put("duration_ms", durationMs)
                put("played_at", isoFormatter.format(Instant.now().atOffset(ZoneOffset.UTC)))
            }
            db.insert("listening_events", null, values)
            val now = System.currentTimeMillis()
            _statsUpdateTrigger.value = now
            _localEventLoggedTrigger.value = now
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun fetchListeningEvents(
        range: StatsFilterRange = StatsFilterRange.ALL_TIME,
        periodOffset: Int = 0
    ): List<ListeningEventRecord> =
        withContext(Dispatchers.IO) {
            val list = mutableListOf<ListeningEventRecord>()
            try {
                val db = dbHelper.readableDatabase
                val (whereClause, whereArgs) = getWhereClauseForRange(range, periodOffset)

                val cursor = db.query(
                    "listening_events",
                    arrayOf("id", "song_title", "artist_name", "album_name", "genre", "duration_ms", "played_at"),
                    whereClause,
                    whereArgs,
                    null,
                    null,
                    "id DESC"
                )

                cursor.use { c ->
                    val idCol = c.getColumnIndexOrThrow("id")
                    val titleCol = c.getColumnIndexOrThrow("song_title")
                    val artistCol = c.getColumnIndexOrThrow("artist_name")
                    val albumCol = c.getColumnIndexOrThrow("album_name")
                    val genreCol = c.getColumnIndexOrThrow("genre")
                    val durCol = c.getColumnIndexOrThrow("duration_ms")
                    val dateCol = c.getColumnIndexOrThrow("played_at")

                    while (c.moveToNext()) {
                        list.add(
                            ListeningEventRecord(
                                id = c.getLong(idCol),
                                songTitle = c.getString(titleCol),
                                artistName = c.getString(artistCol),
                                albumName = if (c.isNull(albumCol)) null else c.getString(albumCol),
                                genre = if (c.isNull(genreCol)) null else c.getString(genreCol),
                                durationMs = c.getLong(durCol),
                                playedAt = c.getString(dateCol)
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            list
        }

    /**
     * Seeds realistic listening history based on the user's music library when the database is empty.
     * Matches the behaviour of Prism Windows `generateMockListeningEvents`.
     */
    suspend fun seedMockEventsIfEmpty(libraryTracks: List<Track> = emptyList()) = withContext(Dispatchers.IO) {
        try {
            val db = dbHelper.writableDatabase
            val countCursor = db.rawQuery("SELECT COUNT(*) FROM listening_events", null)
            val count = countCursor.use { if (it.moveToFirst()) it.getInt(0) else 0 }
            if (count > 0) return@withContext

            val sampleArtists = listOf(
                Triple("Queen", "Who Wants To Live Forever", "A Kind of Magic"),
                Triple("IU", "Dear my crazy soulmate", "Love poem"),
                Triple("JENNIE", "Less than a Lover", "Ruby"),
                Triple("Chance Emerson", "Doing A Number", "The Raspberry Men"),
                Triple("Olivia Rodrigo", "drop dead", "GUTS"),
                Triple("ITZY", "Asylum (LIA)", "GOLD"),
                Triple("fun.", "Some Nights", "Some Nights"),
                Triple("Yuqi", "I Like You", "YUQ1"),
                Triple("TUIDE", "SUN KISS", "SUN KISS"),
                Triple("JISOO", "CLICK", "ME"),
                Triple("NMIXX", "Blue Valentine", "Fe3O4: BREAK"),
                Triple("BLACKPINK", "Fxxkboy", "BORN PINK")
            )

            val pool: List<Triple<String, String, String>> = if (libraryTracks.size >= 3) {
                libraryTracks.map {
                    Triple(
                        it.artist.ifBlank { "Unknown Artist" },
                        it.title.ifBlank { "Untitled" },
                        it.album.ifBlank { "Unknown Album" }
                    )
                }
            } else {
                sampleArtists
            }

            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
            val nowMs = System.currentTimeMillis()

            db.beginTransaction()
            try {
                for (i in 0 until 120) {
                    val item = pool[i % pool.size]
                    val dayOffset = Random.nextInt(0, 28)
                    val hour = if (Random.nextFloat() < 0.75f) 14 + Random.nextInt(0, 9) else Random.nextInt(0, 24)
                    val minute = Random.nextInt(0, 60)
                    val durationMs = (Random.nextInt(150, 320)) * 1000L

                    cal.timeInMillis = nowMs
                    cal.add(Calendar.DAY_OF_YEAR, -dayOffset)
                    cal.set(Calendar.HOUR_OF_DAY, hour % 24)
                    cal.set(Calendar.MINUTE, minute)
                    cal.set(Calendar.SECOND, Random.nextInt(0, 60))

                    val playedAtStr = isoFormatter.format(Instant.ofEpochMilli(cal.timeInMillis).atOffset(ZoneOffset.UTC))

                    val values = ContentValues().apply {
                        put("song_title", item.second)
                        put("artist_name", item.first)
                        put("album_name", item.third)
                        put("genre", "Pop")
                        put("duration_ms", durationMs)
                        put("played_at", playedAtStr)
                    }
                    db.insert("listening_events", null, values)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            _statsUpdateTrigger.value = System.currentTimeMillis()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun getAggregatedStats(
        range: StatsFilterRange = StatsFilterRange.ALL_TIME,
        metric: StatsMetric = StatsMetric.TIME,
        libraryTracks: List<Track> = emptyList(),
        periodOffset: Int = 0
    ): AggregatedStats = withContext(Dispatchers.IO) {
        val events = fetchListeningEvents(range, periodOffset)
        computeAggregatedStatsFromEvents(
            events = events,
            metric = metric,
            libraryTracks = libraryTracks,
            zoneId = localZone
        )
    }

    suspend fun getTrackStats(title: String, artist: String): EntityListeningStats =
        withContext(Dispatchers.IO) {
            val events = queryEvents(
                selection = "LOWER(song_title) = LOWER(?) AND LOWER(artist_name) = LOWER(?)",
                selectionArgs = arrayOf(title, artist)
            )
            computeEntityStatsFromEvents(title = title, subtitle = artist, events = events, zoneId = localZone)
        }

    suspend fun getArtistStats(artist: String): EntityListeningStats =
        withContext(Dispatchers.IO) {
            val events = queryEvents(
                selection = "LOWER(artist_name) = LOWER(?)",
                selectionArgs = arrayOf(artist)
            )
            computeEntityStatsFromEvents(title = artist, subtitle = "Artist", events = events, zoneId = localZone)
        }

    suspend fun getAlbumStats(album: String): EntityListeningStats =
        withContext(Dispatchers.IO) {
            val events = queryEvents(
                selection = "LOWER(album_name) = LOWER(?)",
                selectionArgs = arrayOf(album)
            )
            val subtitle = events.firstOrNull()?.artistName ?: "Album"
            computeEntityStatsFromEvents(title = album, subtitle = subtitle, events = events, zoneId = localZone)
        }

    suspend fun getPlaylistStats(
        trackKeys: List<Pair<String, String>>,
        playlistName: String
    ): EntityListeningStats = withContext(Dispatchers.IO) {
        if (trackKeys.isEmpty()) {
            return@withContext EntityListeningStats(title = playlistName, subtitle = "Playlist")
        }
        val keySet = trackKeys.map { "${it.first.lowercase()}::${it.second.lowercase()}" }.toSet()
        val filtered = fetchListeningEvents(StatsFilterRange.ALL_TIME).filter {
            "${it.songTitle.lowercase()}::${it.artistName.lowercase()}" in keySet
        }
        computeEntityStatsFromEvents(
            title = playlistName,
            subtitle = "Playlist",
            events = filtered,
            zoneId = localZone
        )
    }

    private fun queryEvents(
        selection: String?,
        selectionArgs: Array<String>?
    ): List<ListeningEventRecord> {
        val list = mutableListOf<ListeningEventRecord>()
        try {
            val db = dbHelper.readableDatabase
            val cursor = db.query(
                "listening_events",
                arrayOf("id", "song_title", "artist_name", "album_name", "genre", "duration_ms", "played_at"),
                selection,
                selectionArgs,
                null,
                null,
                "id DESC"
            )
            cursor.use { c ->
                val idCol = c.getColumnIndexOrThrow("id")
                val titleCol = c.getColumnIndexOrThrow("song_title")
                val artistCol = c.getColumnIndexOrThrow("artist_name")
                val albumCol = c.getColumnIndexOrThrow("album_name")
                val genreCol = c.getColumnIndexOrThrow("genre")
                val durCol = c.getColumnIndexOrThrow("duration_ms")
                val dateCol = c.getColumnIndexOrThrow("played_at")

                while (c.moveToNext()) {
                    list.add(
                        ListeningEventRecord(
                            id = c.getLong(idCol),
                            songTitle = c.getString(titleCol),
                            artistName = c.getString(artistCol),
                            albumName = if (c.isNull(albumCol)) null else c.getString(albumCol),
                            genre = if (c.isNull(genreCol)) null else c.getString(genreCol),
                            durationMs = c.getLong(durCol),
                            playedAt = c.getString(dateCol)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    /**
     * Inserts listening events received from companion desktop sync with deduplication.
     * Uses a UNIQUE deduplication index and INSERT OR IGNORE inside a transaction.
     */
    suspend fun insertSyncedEvents(events: List<SyncListeningEventItem>): Int = withContext(Dispatchers.IO) {
        if (events.isEmpty()) return@withContext 0
        var inserted = 0
        try {
            val db = dbHelper.writableDatabase
            val stmt = db.compileStatement(
                """
                INSERT OR IGNORE INTO listening_events
                (song_title, artist_name, album_name, genre, duration_ms, played_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """.trimIndent()
            )
            db.beginTransaction()
            try {
                for (ev in events) {
                    stmt.clearBindings()
                    stmt.bindString(1, ev.songTitle)
                    stmt.bindString(2, ev.artistName)
                    if (ev.albumName != null) stmt.bindString(3, ev.albumName) else stmt.bindNull(3)
                    if (ev.genre != null) stmt.bindString(4, ev.genre) else stmt.bindNull(4)
                    stmt.bindLong(5, ev.durationMs)
                    stmt.bindString(6, ev.playedAt)
                    if (stmt.executeInsert() != -1L) {
                        inserted++
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
                stmt.close()
            }
            if (inserted > 0) {
                _statsUpdateTrigger.value = System.currentTimeMillis()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        inserted
    }

    /**
     * Fetches all events formatted for P2P sync to desktop companion (no limit).
     */
    suspend fun fetchAllEventsForSync(limit: Int? = null): List<SyncListeningEventItem> = withContext(Dispatchers.IO) {
        val list = mutableListOf<SyncListeningEventItem>()
        try {
            val db = dbHelper.readableDatabase
            val cursor = db.query(
                "listening_events",
                arrayOf("song_title", "artist_name", "album_name", "genre", "duration_ms", "played_at"),
                null,
                null,
                null,
                null,
                "played_at DESC",
                limit?.toString()
            )
            cursor.use { c ->
                val titleCol = c.getColumnIndexOrThrow("song_title")
                val artistCol = c.getColumnIndexOrThrow("artist_name")
                val albumCol = c.getColumnIndexOrThrow("album_name")
                val genreCol = c.getColumnIndexOrThrow("genre")
                val durCol = c.getColumnIndexOrThrow("duration_ms")
                val dateCol = c.getColumnIndexOrThrow("played_at")

                while (c.moveToNext()) {
                    list.add(
                        SyncListeningEventItem(
                            songTitle = c.getString(titleCol),
                            artistName = c.getString(artistCol),
                            albumName = if (c.isNull(albumCol)) null else c.getString(albumCol),
                            genre = if (c.isNull(genreCol)) null else c.getString(genreCol),
                            durationMs = c.getLong(durCol),
                            playedAt = c.getString(dateCol)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        list
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        try {
            dbHelper.writableDatabase.delete("listening_events", null, null)
            _statsUpdateTrigger.value = System.currentTimeMillis()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun getWhereClauseForRange(
        range: StatsFilterRange,
        periodOffset: Int = 0
    ): Pair<String?, Array<String>?> {
        if (range == StatsFilterRange.ALL_TIME) return null to null

        if (periodOffset == 0) {
            return when (range) {
                StatsFilterRange.TODAY -> "played_at >= datetime('now', 'start of day')" to null
                StatsFilterRange.SEVEN_DAYS -> "played_at >= datetime('now', '-7 days')" to null
                StatsFilterRange.THIRTY_DAYS -> "played_at >= datetime('now', '-30 days')" to null
                StatsFilterRange.YEAR -> {
                    val startOfYear = LocalDate.now(ZoneOffset.UTC).withDayOfYear(1).atStartOfDay()
                    "played_at >= ?" to arrayOf(isoFormatter.format(startOfYear))
                }
                StatsFilterRange.ALL_TIME -> null to null
            }
        }

        val todayUtc = LocalDate.now(ZoneOffset.UTC)
        val (startDateTime, endDateTime) = when (range) {
            StatsFilterRange.TODAY -> {
                val day = todayUtc.plusDays(periodOffset.toLong())
                day.atStartOfDay() to day.plusDays(1L).atStartOfDay()
            }
            StatsFilterRange.SEVEN_DAYS -> {
                val endDay = todayUtc.plusDays(periodOffset.toLong() * 7L).plusDays(1L)
                endDay.minusDays(7L).atStartOfDay() to endDay.atStartOfDay()
            }
            StatsFilterRange.THIRTY_DAYS -> {
                val ym = YearMonth.from(todayUtc).plusMonths(periodOffset.toLong())
                ym.atDay(1).atStartOfDay() to ym.plusMonths(1L).atDay(1).atStartOfDay()
            }
            StatsFilterRange.YEAR -> {
                val year = todayUtc.year + periodOffset
                LocalDate.of(year, 1, 1).atStartOfDay() to LocalDate.of(year + 1, 1, 1).atStartOfDay()
            }
            StatsFilterRange.ALL_TIME -> return null to null
        }

        return "played_at >= ? AND played_at < ?" to arrayOf(
            isoFormatter.format(startDateTime),
            isoFormatter.format(endDateTime)
        )
    }
}
