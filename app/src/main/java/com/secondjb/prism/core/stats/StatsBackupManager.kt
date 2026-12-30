package com.secondjb.prism.core.stats

import android.content.Context
import android.net.Uri
import com.secondjb.prism.core.sync.protocol.SyncListeningEventItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Atomic rolling JSON backup manager for Prism Android listening stats.
 *
 * Writes to a temporary file inside `filesDir/backups/` and atomically renames it to
 * `prism_stats_backup.json`, pruning any stale `.tmp` / `.bak` files so storage never grows.
 */
object StatsBackupManager {
    private const val BACKUP_DIR_NAME = "backups"
    private const val BACKUP_FILE_NAME = "prism_stats_backup.json"
    private const val TEMP_FILE_NAME = "prism_stats_backup.json.tmp"

    private fun backupDir(context: Context): File =
        File(context.applicationContext.filesDir, BACKUP_DIR_NAME)

    private fun backupFile(context: Context): File =
        File(backupDir(context), BACKUP_FILE_NAME)

    suspend fun backupStats(
        context: Context,
        repository: ListeningStatsRepository
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = backupDir(context)
            if (!dir.exists() && !dir.mkdirs()) {
                throw IllegalStateException("Unable to create backups directory")
            }

            val events = repository.fetchAllEventsForSync()
            val eventsArray = JSONArray()
            for (ev in events) {
                eventsArray.put(
                    JSONObject().apply {
                        put("song_title", ev.songTitle)
                        put("artist_name", ev.artistName)
                        if (ev.albumName != null) put("album_name", ev.albumName) else put("album_name", JSONObject.NULL)
                        if (ev.genre != null) put("genre", ev.genre) else put("genre", JSONObject.NULL)
                        put("duration_ms", ev.durationMs)
                        put("played_at", ev.playedAt)
                    }
                )
            }

            val root = JSONObject().apply {
                put("version", 1)
                put("backed_up_at_ms", System.currentTimeMillis())
                put("event_count", events.size)
                put("events", eventsArray)
            }

            val tmpFile = File(dir, TEMP_FILE_NAME)
            val targetFile = File(dir, BACKUP_FILE_NAME)

            tmpFile.writeText(root.toString(), Charsets.UTF_8)

            // Replace existing backup atomically when supported, falling back to delete + rename.
            if (!tmpFile.renameTo(targetFile)) {
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tmpFile.renameTo(targetFile)) {
                    targetFile.writeText(root.toString(), Charsets.UTF_8)
                    tmpFile.delete()
                }
            }

            // Clean up any stale .bak / .tmp files so storage is never wasted.
            dir.listFiles()?.forEach { file ->
                if (file.name != BACKUP_FILE_NAME &&
                    (file.name.endsWith(".bak") || file.name.endsWith(".tmp"))
                ) {
                    file.delete()
                }
            }

            targetFile
        }
    }

    suspend fun restoreStatsFromJson(
        jsonText: String,
        repository: ListeningStatsRepository
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject(jsonText)
            val eventsArray = root.optJSONArray("events")
                ?: throw IllegalArgumentException("Invalid backup file: missing 'events' array")
            val parsed = ArrayList<SyncListeningEventItem>(eventsArray.length())
            for (i in 0 until eventsArray.length()) {
                val obj = eventsArray.optJSONObject(i) ?: continue
                val songTitle = obj.optString("song_title").trim()
                val artistName = obj.optString("artist_name").trim()
                val playedAt = obj.optString("played_at").trim()
                if (songTitle.isEmpty() || artistName.isEmpty() || playedAt.isEmpty()) continue
                val albumName = if (obj.isNull("album_name")) null else obj.optString("album_name").takeIf { it.isNotBlank() }
                val genre = if (obj.isNull("genre")) null else obj.optString("genre").takeIf { it.isNotBlank() }
                val durationMs = obj.optLong("duration_ms", 0L)
                parsed.add(
                    SyncListeningEventItem(
                        songTitle = songTitle,
                        artistName = artistName,
                        albumName = albumName,
                        genre = genre,
                        durationMs = durationMs,
                        playedAt = playedAt
                    )
                )
            }
            repository.insertSyncedEvents(parsed)
        }
    }

    suspend fun restoreStatsFromUri(
        context: Context,
        uri: Uri,
        repository: ListeningStatsRepository
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.applicationContext.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            } ?: throw IllegalStateException("Unable to read selected backup file")
            restoreStatsFromJson(raw, repository).getOrThrow()
        }
    }

    suspend fun restoreLatestBackup(
        context: Context,
        repository: ListeningStatsRepository
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val file = backupFile(context)
            if (!file.exists() || file.length() == 0L) {
                throw IllegalStateException("No local backup found")
            }
            restoreStatsFromJson(file.readText(Charsets.UTF_8), repository).getOrThrow()
        }
    }

    fun getLastBackupSummary(context: Context): String? {
        val file = backupFile(context)
        if (!file.exists() || file.length() == 0L) return null
        return try {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            val eventCount = json.optInt("event_count", 0)
            val timestampMs = json.optLong("backed_up_at_ms", file.lastModified())
            val formatter = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
            val formattedTime = formatter.format(Date(timestampMs))
            "$formattedTime • $eventCount events"
        } catch (_: Exception) {
            val formatter = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
            formatter.format(Date(file.lastModified()))
        }
    }
}
