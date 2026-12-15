package com.secondjb.prism.core.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.secondjb.prism.core.network.PrismHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder

@Serializable
data class ArtistSplitSnapshot(
    val trackOverrides: Map<String, List<String>> = emptyMap(),
    val artistStringOverrides: Map<String, List<String>> = emptyMap(),
    val verifiedSingleArtists: Set<String> = emptySet(),
    val unverifiedCache: Set<String> = emptySet()
)

/**
 * Persists user-defined artist split overrides and API-verified comma-containing single artist names
 * (via iTunes Search API and MusicBrainz fallback) in app-private storage.
 */
class ArtistSplitRepository internal constructor(
    private val storageFile: File,
    private val client: OkHttpClient = PrismHttpClient.client,
    private val networkAvailabilityCheck: (() -> Boolean)? = null
) {
    constructor(
        context: Context,
        client: OkHttpClient = PrismHttpClient.client
    ) : this(
        storageFile = File(context.applicationContext.filesDir, STORAGE_FILENAME),
        client = client,
        networkAvailabilityCheck = { hasNetworkConnection(context.applicationContext) }
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = false }
    private val fileLock = Any()
    private val lookupMutex = Mutex()

    private val _snapshot = MutableStateFlow(loadSnapshot())
    val snapshot: StateFlow<ArtistSplitSnapshot> = _snapshot.asStateFlow()

    fun getOverrideFor(trackId: String, rawArtist: String): List<String>? {
        val current = _snapshot.value
        current.trackOverrides[trackId]?.takeIf { it.isNotEmpty() }?.let { return it }
        val normKey = rawArtist.trim().lowercase()
        if (normKey.isNotEmpty()) {
            current.artistStringOverrides[normKey]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    fun getProtectedArtists(): Set<String> = _snapshot.value.verifiedSingleArtists

    fun setTrackOverride(trackId: String, artists: List<String>) {
        val cleaned = artists.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        if (cleaned.isEmpty()) return
        updateSnapshot { curr ->
            curr.copy(trackOverrides = curr.trackOverrides + (trackId to cleaned))
        }
    }

    fun setArtistStringOverride(rawArtist: String, artists: List<String>) {
        val key = rawArtist.trim().lowercase()
        val cleaned = artists.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        if (key.isEmpty() || cleaned.isEmpty()) return
        updateSnapshot { curr ->
            curr.copy(artistStringOverrides = curr.artistStringOverrides + (key to cleaned))
        }
    }

    fun clearOverride(trackId: String, rawArtist: String) {
        val key = rawArtist.trim().lowercase()
        updateSnapshot { curr ->
            curr.copy(
                trackOverrides = curr.trackOverrides - trackId,
                artistStringOverrides = if (key.isNotEmpty()) curr.artistStringOverrides - key else curr.artistStringOverrides
            )
        }
    }

    /**
     * Checks unknown comma-containing artist strings against iTunes Search API and MusicBrainz
     * to verify whether they represent a single real artist (e.g. "Black Country, New Road").
     * Persists both verified and negative results locally to prevent repeated API calls.
     *
     * @return true if one or more new single-artist names were verified and saved.
     */
    suspend fun resolveUnknownCommaArtists(candidates: List<String>): Boolean = withContext(Dispatchers.IO) {
        if (candidates.isEmpty()) return@withContext false
        if (networkAvailabilityCheck?.invoke() == false) return@withContext false

        lookupMutex.withLock {
            val current = _snapshot.value
            val verifiedLower = current.verifiedSingleArtists.map { it.lowercase() }.toSet()
            val pending = candidates
                .map { it.trim() }
                .filter { it.contains(',') }
                .distinctBy { it.lowercase() }
                .filter { cand ->
                    val lower = cand.lowercase()
                    lower !in verifiedLower &&
                        lower !in current.unverifiedCache &&
                        !current.artistStringOverrides.containsKey(lower)
                }
                .take(MAX_LOOKUPS_PER_PASS)

            if (pending.isEmpty()) return@withContext false

            val newlyVerified = linkedSetOf<String>()
            val newlyUnverified = linkedSetOf<String>()

            for (candidate in pending) {
                val matched = lookupSingleArtistOnline(candidate)
                if (matched != null) {
                    newlyVerified.add(matched)
                } else {
                    newlyUnverified.add(candidate.lowercase())
                }
            }

            if (newlyVerified.isNotEmpty() || newlyUnverified.isNotEmpty()) {
                updateSnapshot { snap ->
                    snap.copy(
                        verifiedSingleArtists = snap.verifiedSingleArtists + newlyVerified,
                        unverifiedCache = snap.unverifiedCache + newlyUnverified
                    )
                }
            }

            newlyVerified.isNotEmpty()
        }
    }

    internal fun lookupSingleArtistOnline(candidate: String): String? {
        val target = candidate.trim()
        if (target.isEmpty()) return null

        // 1. iTunes Search API (fast, unthrottled JSON)
        try {
            val encoded = URLEncoder.encode(target, "UTF-8")
            val itunesReq = Request.Builder()
                .url("https://itunes.apple.com/search?term=$encoded&entity=musicArtist&limit=5")
                .build()
            client.newCall(itunesReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string()
                    if (!body.isNullOrBlank()) {
                        val names = parseItunesArtistNames(body)
                        names.firstOrNull { it.equals(target, ignoreCase = true) }?.let { return it }
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "iTunes artist lookup skipped for '$target': ${e.message}")
        }

        // 2. MusicBrainz API fallback
        try {
            val escaped = target.replace("\"", "\\\"")
            val encodedQuery = URLEncoder.encode("artist:\"$escaped\"", "UTF-8")
            val mbReq = Request.Builder()
                .url("https://musicbrainz.org/ws/2/artist/?query=$encodedQuery&fmt=json&limit=5")
                .header("User-Agent", "PrismAndroid/1.0 (https://github.com/secondjb/Prism-Android-Music-Player)")
                .build()
            client.newCall(mbReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string()
                    if (!body.isNullOrBlank()) {
                        val names = parseMusicBrainzArtistNames(body)
                        names.firstOrNull { it.equals(target, ignoreCase = true) }?.let { return it }
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "MusicBrainz artist lookup skipped for '$target': ${e.message}")
        }

        return null
    }

    private inline fun updateSnapshot(transform: (ArtistSplitSnapshot) -> ArtistSplitSnapshot) {
        synchronized(fileLock) {
            val updated = transform(_snapshot.value)
            _snapshot.value = updated
            persistSnapshot(updated)
        }
    }

    private fun loadSnapshot(): ArtistSplitSnapshot {
        return synchronized(fileLock) {
            if (!storageFile.exists() || storageFile.length() == 0L) {
                return ArtistSplitSnapshot()
            }
            try {
                json.decodeFromString<ArtistSplitSnapshot>(storageFile.readText())
            } catch (_: Exception) {
                ArtistSplitSnapshot()
            }
        }
    }

    private fun persistSnapshot(snapshot: ArtistSplitSnapshot) {
        try {
            storageFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tempFile.writeText(json.encodeToString(snapshot))
            if (!tempFile.renameTo(storageFile)) {
                storageFile.writeText(tempFile.readText())
                tempFile.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist artist split overrides: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "ArtistSplitRepo"
        private const val STORAGE_FILENAME = "artist_split_overrides.json"
        private const val MAX_LOOKUPS_PER_PASS = 12

        private val apiJson = Json { ignoreUnknownKeys = true; isLenient = true }

        fun parseItunesArtistNames(jsonBody: String): List<String> {
            return try {
                val root = apiJson.parseToJsonElement(jsonBody).jsonObject
                val results = root["results"]?.jsonArray ?: return emptyList()
                results.mapNotNull { elem ->
                    elem.jsonObject["artistName"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun parseMusicBrainzArtistNames(jsonBody: String): List<String> {
            return try {
                val root = apiJson.parseToJsonElement(jsonBody).jsonObject
                val artists = root["artists"]?.jsonArray ?: return emptyList()
                artists.mapNotNull { elem ->
                    elem.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        private fun hasNetworkConnection(context: Context): Boolean {
            return try {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
                val network = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(network) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } catch (_: Exception) {
                false
            }
        }
    }
}
