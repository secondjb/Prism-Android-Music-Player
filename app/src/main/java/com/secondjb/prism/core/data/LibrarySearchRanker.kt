package com.secondjb.prism.core.data

import com.secondjb.prism.core.metadata.ArtistNameParser
import com.secondjb.prism.domain.model.Album
import com.secondjb.prism.domain.model.Artist
import com.secondjb.prism.domain.model.Playlist
import com.secondjb.prism.domain.model.Track
import java.text.Normalizer

/**
 * Relevance-tier search scorer for Prism Android library search.
 *
 * Strict track priority order:
 * 1. Title match (exact > prefix > word-boundary > substring > multi-token/fuzzy)
 * 2. Artist match (exact > prefix > word-boundary > substring > multi-token/fuzzy)
 * 3. Album match (exact > prefix > word-boundary > substring > multi-token/fuzzy)
 * 4. Lyrics match (word-boundary > substring > multi-token)
 *
 * Tier gaps guarantee lyrics matches NEVER rank above title, artist, or album matches.
 */
object LibrarySearchRanker {

    private val LRC_TIMESTAMP_REGEX = Regex("""\[[^\]]*\]|<[^>]*>""")
    private val COMBINING_MARKS_REGEX = Regex("""\p{Mn}+""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val WORD_SPLIT_REGEX = Regex("""[^\p{L}\p{N}]+""")

    private enum class FieldTier(val baseScore: Int) {
        TITLE(6_000),
        ARTIST(3_000),
        ALBUM(1_500),
        LYRICS(100)
    }

    private enum class MatchStrength(val titleScore: Int, val artistScore: Int, val albumScore: Int, val lyricsScore: Int) {
        EXACT(10_000, 5_000, 2_500, 500),
        PREFIX(9_000, 4_500, 2_250, 500),
        WORD_BOUNDARY(8_000, 4_000, 2_000, 500),
        SUBSTRING(7_000, 3_500, 1_750, 300),
        FUZZY(6_000, 3_000, 1_500, 150)
    }

    data class ScoredTrack(
        val track: Track,
        val score: Int,
        val tieLength: Int
    )

    class IndexedTrack(
        val track: Track,
        val normTitle: String,
        val normArtists: List<String>,
        val normAlbum: String,
        val normLyrics: String?
    )

    class IndexedAlbum(
        val album: Album,
        val normTitle: String,
        val normArtist: String
    )

    class IndexedArtist(
        val artist: Artist,
        val normName: String
    )

    class IndexedPlaylist(
        val playlist: Playlist,
        val normName: String
    )

    fun buildTrackIndex(
        tracks: List<Track>,
        splitSnapshot: ArtistSplitSnapshot? = null
    ): List<IndexedTrack> {
        val result = ArrayList<IndexedTrack>(tracks.size)
        for (track in tracks) {
            result.add(indexTrack(track, splitSnapshot))
        }
        return result
    }

    private fun indexTrack(
        track: Track,
        splitSnapshot: ArtistSplitSnapshot?
    ): IndexedTrack {
        val normTitle = normalizeForSearch(track.title)
        val resolvedArtists = if (track.artists.isNotEmpty() || splitSnapshot != null) {
            MediaStoreAudioRepository.resolveArtistsForTrack(track, splitSnapshot)
        } else {
            ArtistNameParser.resolveTrackArtists(track)
        }
        val normArtists = ArrayList<String>(1 + resolvedArtists.size)
        val primaryNorm = normalizeForSearch(track.artist)
        if (primaryNorm.isNotEmpty()) {
            normArtists.add(primaryNorm)
        }
        for (artist in resolvedArtists) {
            val norm = normalizeForSearch(artist)
            if (norm.isNotEmpty() && !normArtists.contains(norm)) {
                normArtists.add(norm)
            }
        }
        val normAlbum = normalizeForSearch(track.album)
        val normLyrics = track.lyrics?.takeIf { it.isNotBlank() }?.let { rawLyrics ->
            normalizeForSearch(stripLrcTimestamps(rawLyrics)).ifEmpty { null }
        }
        return IndexedTrack(
            track = track,
            normTitle = normTitle,
            normArtists = normArtists,
            normAlbum = normAlbum,
            normLyrics = normLyrics
        )
    }

    fun buildAlbumIndex(albums: List<Album>): List<IndexedAlbum> {
        val result = ArrayList<IndexedAlbum>(albums.size)
        for (album in albums) {
            result.add(
                IndexedAlbum(
                    album = album,
                    normTitle = normalizeForSearch(album.title),
                    normArtist = normalizeForSearch(album.artist)
                )
            )
        }
        return result
    }

    fun buildArtistIndex(artists: List<Artist>): List<IndexedArtist> {
        val result = ArrayList<IndexedArtist>(artists.size)
        for (artist in artists) {
            result.add(IndexedArtist(artist = artist, normName = normalizeForSearch(artist.name)))
        }
        return result
    }

    fun buildPlaylistIndex(playlists: List<Playlist>): List<IndexedPlaylist> {
        val result = ArrayList<IndexedPlaylist>(playlists.size)
        for (playlist in playlists) {
            result.add(IndexedPlaylist(playlist = playlist, normName = normalizeForSearch(playlist.name)))
        }
        return result
    }

    fun rankIndexedTracks(
        index: List<IndexedTrack>,
        query: String,
        fallbackComparator: Comparator<Track>? = null
    ): List<Track> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return index.map { it.track }
        val queryTokens = if (normQuery.indexOf(' ') >= 0) {
            normQuery.split(' ').filter { it.isNotEmpty() }
        } else {
            listOf(normQuery)
        }

        val scored = ArrayList<ScoredTrack>()
        for (entry in index) {
            val result = scoreIndexedTrack(entry, normQuery, queryTokens)
            if (result != null) {
                scored.add(result)
            }
        }

        return sortAndExtractTracks(scored, fallbackComparator)
    }

    fun rankTracks(
        tracks: List<Track>,
        query: String,
        splitSnapshot: ArtistSplitSnapshot? = null,
        fallbackComparator: Comparator<Track>? = null
    ): List<Track> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return tracks
        val queryTokens = if (normQuery.indexOf(' ') >= 0) {
            normQuery.split(' ').filter { it.isNotEmpty() }
        } else {
            listOf(normQuery)
        }

        val scored = ArrayList<ScoredTrack>()
        for (track in tracks) {
            val result = scoreIndexedTrack(indexTrack(track, splitSnapshot), normQuery, queryTokens)
            if (result != null) {
                scored.add(result)
            }
        }

        return sortAndExtractTracks(scored, fallbackComparator)
    }

    private fun sortAndExtractTracks(
        scored: ArrayList<ScoredTrack>,
        fallbackComparator: Comparator<Track>?
    ): List<Track> {
        scored.sortWith { a, b ->
            val cmp = b.score.compareTo(a.score)
            if (cmp != 0) return@sortWith cmp
            val lenCmp = a.tieLength.compareTo(b.tieLength)
            if (lenCmp != 0) return@sortWith lenCmp
            if (fallbackComparator != null) {
                val fb = fallbackComparator.compare(a.track, b.track)
                if (fb != 0) return@sortWith fb
            }
            a.track.title.lowercase().compareTo(b.track.title.lowercase())
        }

        val result = ArrayList<Track>(scored.size)
        for (item in scored) {
            result.add(item.track)
        }
        return result
    }

    fun scoreTrack(
        track: Track,
        query: String,
        splitSnapshot: ArtistSplitSnapshot? = null
    ): Int? {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return null
        val queryTokens = if (normQuery.indexOf(' ') >= 0) {
            normQuery.split(' ').filter { it.isNotEmpty() }
        } else {
            listOf(normQuery)
        }
        return scoreIndexedTrack(indexTrack(track, splitSnapshot), normQuery, queryTokens)?.score
    }

    private fun scoreIndexedTrack(
        entry: IndexedTrack,
        normQuery: String,
        queryTokens: List<String>
    ): ScoredTrack? {
        val normTitle = entry.normTitle
        val titleMatch = matchField(normTitle, normQuery, queryTokens, allowFuzzy = true)

        var bestArtistMatch: MatchStrength? = null
        var bestArtistLen = Int.MAX_VALUE
        for (normArtist in entry.normArtists) {
            val m = matchField(normArtist, normQuery, queryTokens, allowFuzzy = true)
            if (m != null && (bestArtistMatch == null || m.artistScore > bestArtistMatch.artistScore)) {
                bestArtistMatch = m
                bestArtistLen = normArtist.length
            }
        }

        val normAlbum = entry.normAlbum
        val albumMatch = matchField(normAlbum, normQuery, queryTokens, allowFuzzy = true)

        val lyricsMatch = entry.normLyrics?.let { cleaned ->
            matchField(cleaned, normQuery, queryTokens, allowFuzzy = false)
        }

        val primaryScore: Int
        val tieLength: Int
        when {
            titleMatch != null -> {
                val secondaryBonus = ((bestArtistMatch?.artistScore ?: 0) / 100) + ((albumMatch?.albumScore ?: 0) / 200)
                primaryScore = titleMatch.titleScore + secondaryBonus.coerceAtMost(99)
                tieLength = normTitle.length
            }
            bestArtistMatch != null -> {
                val secondaryBonus = (albumMatch?.albumScore ?: 0) / 100
                primaryScore = bestArtistMatch.artistScore + secondaryBonus.coerceAtMost(99)
                tieLength = bestArtistLen
            }
            albumMatch != null -> {
                primaryScore = albumMatch.albumScore
                tieLength = normAlbum.length
            }
            lyricsMatch != null -> {
                primaryScore = lyricsMatch.lyricsScore
                tieLength = normTitle.length
            }
            else -> return null
        }

        return ScoredTrack(track = entry.track, score = primaryScore, tieLength = tieLength)
    }

    fun rankIndexedAlbums(
        index: List<IndexedAlbum>,
        query: String,
        fallbackComparator: Comparator<Album>? = null
    ): List<Album> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return index.map { it.album }
        val queryTokens = if (normQuery.indexOf(' ') >= 0) {
            normQuery.split(' ').filter { it.isNotEmpty() }
        } else {
            listOf(normQuery)
        }

        val scored = ArrayList<Triple<Album, Int, Int>>()
        for (entry in index) {
            val titleMatch = matchField(entry.normTitle, normQuery, queryTokens, allowFuzzy = true)
            val artistMatch = matchField(entry.normArtist, normQuery, queryTokens, allowFuzzy = true)
            val score = when {
                titleMatch != null -> titleMatch.titleScore + ((artistMatch?.artistScore ?: 0) / 100).coerceAtMost(99)
                artistMatch != null -> artistMatch.artistScore
                else -> continue
            }
            scored.add(Triple(entry.album, score, entry.normTitle.length))
        }
        scored.sortWith { a, b ->
            val cmp = b.second.compareTo(a.second)
            if (cmp != 0) return@sortWith cmp
            val lenCmp = a.third.compareTo(b.third)
            if (lenCmp != 0) return@sortWith lenCmp
            fallbackComparator?.compare(a.first, b.first)
                ?: a.first.title.lowercase().compareTo(b.first.title.lowercase())
        }
        return scored.map { it.first }
    }

    fun rankAlbums(
        albums: List<Album>,
        query: String,
        fallbackComparator: Comparator<Album>? = null
    ): List<Album> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return albums
        return rankIndexedAlbums(buildAlbumIndex(albums), query, fallbackComparator)
    }

    fun rankIndexedArtists(
        index: List<IndexedArtist>,
        query: String,
        fallbackComparator: Comparator<Artist>? = null
    ): List<Artist> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return index.map { it.artist }
        val queryTokens = if (normQuery.indexOf(' ') >= 0) {
            normQuery.split(' ').filter { it.isNotEmpty() }
        } else {
            listOf(normQuery)
        }

        val scored = ArrayList<Triple<Artist, Int, Int>>()
        for (entry in index) {
            val m = matchField(entry.normName, normQuery, queryTokens, allowFuzzy = true) ?: continue
            scored.add(Triple(entry.artist, m.titleScore, entry.normName.length))
        }
        scored.sortWith { a, b ->
            val cmp = b.second.compareTo(a.second)
            if (cmp != 0) return@sortWith cmp
            val lenCmp = a.third.compareTo(b.third)
            if (lenCmp != 0) return@sortWith lenCmp
            fallbackComparator?.compare(a.first, b.first)
                ?: a.first.name.lowercase().compareTo(b.first.name.lowercase())
        }
        return scored.map { it.first }
    }

    fun rankArtists(
        artists: List<Artist>,
        query: String,
        fallbackComparator: Comparator<Artist>? = null
    ): List<Artist> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return artists
        return rankIndexedArtists(buildArtistIndex(artists), query, fallbackComparator)
    }

    fun rankIndexedPlaylists(
        index: List<IndexedPlaylist>,
        query: String,
        fallbackComparator: Comparator<Playlist>? = null
    ): List<Playlist> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return index.map { it.playlist }
        val queryTokens = if (normQuery.indexOf(' ') >= 0) {
            normQuery.split(' ').filter { it.isNotEmpty() }
        } else {
            listOf(normQuery)
        }

        val scored = ArrayList<Triple<Playlist, Int, Int>>()
        for (entry in index) {
            val m = matchField(entry.normName, normQuery, queryTokens, allowFuzzy = true) ?: continue
            scored.add(Triple(entry.playlist, m.titleScore, entry.normName.length))
        }
        scored.sortWith { a, b ->
            val cmp = b.second.compareTo(a.second)
            if (cmp != 0) return@sortWith cmp
            val lenCmp = a.third.compareTo(b.third)
            if (lenCmp != 0) return@sortWith lenCmp
            fallbackComparator?.compare(a.first, b.first)
                ?: a.first.name.lowercase().compareTo(b.first.name.lowercase())
        }
        return scored.map { it.first }
    }

    fun rankPlaylists(
        playlists: List<Playlist>,
        query: String,
        fallbackComparator: Comparator<Playlist>? = null
    ): List<Playlist> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return playlists
        return rankIndexedPlaylists(buildPlaylistIndex(playlists), query, fallbackComparator)
    }

    private fun matchField(
        normField: String,
        normQuery: String,
        queryTokens: List<String>,
        allowFuzzy: Boolean
    ): MatchStrength? {
        if (normField.isEmpty()) return null
        if (normField == normQuery) return MatchStrength.EXACT
        if (normField.startsWith(normQuery)) return MatchStrength.PREFIX
        val idx = normField.indexOf(normQuery)
        if (idx >= 0) {
            return if (hasWordBoundaryMatchFrom(normField, normQuery, idx)) {
                MatchStrength.WORD_BOUNDARY
            } else {
                MatchStrength.SUBSTRING
            }
        }

        if (queryTokens.size > 1 && queryTokens.all { normField.contains(it) }) {
            return MatchStrength.FUZZY
        }

        if (allowFuzzy && normQuery.length >= 4 && queryTokens.size == 1) {
            val maxDist = if (normQuery.length >= 7) 2 else 1
            val words = normField.split(WORD_SPLIT_REGEX).filter { it.length >= 3 }
            for (word in words) {
                if (kotlin.math.abs(word.length - normQuery.length) <= maxDist &&
                    levenshteinWithin(word, normQuery, maxDist)
                ) {
                    return MatchStrength.FUZZY
                }
            }
        }

        return null
    }

    private fun hasWordBoundaryMatchFrom(text: String, query: String, firstIdx: Int): Boolean {
        var idx = firstIdx
        while (idx >= 0) {
            if (idx == 0 || !text[idx - 1].isLetterOrDigit()) {
                return true
            }
            idx = text.indexOf(query, idx + 1)
        }
        return false
    }

    private fun levenshteinWithin(a: String, b: String, maxDist: Int): Boolean {
        val n = a.length
        val m = b.length
        if (kotlin.math.abs(n - m) > maxDist) return false
        var prev = IntArray(m + 1) { it }
        var curr = IntArray(m + 1)
        for (i in 1..n) {
            curr[0] = i
            var rowMin = curr[0]
            for (j in 1..m) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    prev[j] + 1,
                    curr[j - 1] + 1,
                    prev[j - 1] + cost
                )
                if (curr[j] < rowMin) rowMin = curr[j]
            }
            if (rowMin > maxDist) return false
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[m] <= maxDist
    }

    internal fun stripLrcTimestamps(raw: String): String {
        return LRC_TIMESTAMP_REGEX.replace(raw, " ")
    }

    internal fun normalizeForSearch(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val hasNonAscii = trimmed.any { it.code > 127 }
        val folded = if (hasNonAscii) {
            val nfd = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
            COMBINING_MARKS_REGEX.replace(nfd, "")
        } else {
            trimmed
        }
        return WHITESPACE_REGEX.replace(folded.lowercase(), " ").trim()
    }
}
