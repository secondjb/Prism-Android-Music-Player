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

    fun rankTracks(
        tracks: List<Track>,
        query: String,
        splitSnapshot: ArtistSplitSnapshot? = null,
        fallbackComparator: Comparator<Track>? = null
    ): List<Track> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return tracks
        val queryTokens = normQuery.split(' ').filter { it.isNotEmpty() }

        val scored = ArrayList<ScoredTrack>()
        for (track in tracks) {
            val result = scoreTrack(track, normQuery, queryTokens, splitSnapshot)
            if (result != null) {
                scored.add(result)
            }
        }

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

        return scored.map { it.track }
    }

    fun scoreTrack(
        track: Track,
        query: String,
        splitSnapshot: ArtistSplitSnapshot? = null
    ): Int? {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return null
        val queryTokens = normQuery.split(' ').filter { it.isNotEmpty() }
        return scoreTrack(track, normQuery, queryTokens, splitSnapshot)?.score
    }

    private fun scoreTrack(
        track: Track,
        normQuery: String,
        queryTokens: List<String>,
        splitSnapshot: ArtistSplitSnapshot?
    ): ScoredTrack? {
        val normTitle = normalizeForSearch(track.title)
        val titleMatch = matchField(normTitle, normQuery, queryTokens, allowFuzzy = true)

        val resolvedArtists = if (track.artists.isNotEmpty() || splitSnapshot != null) {
            MediaStoreAudioRepository.resolveArtistsForTrack(track, splitSnapshot)
        } else {
            ArtistNameParser.resolveTrackArtists(track)
        }
        val artistCandidates = buildList {
            add(track.artist)
            addAll(resolvedArtists)
        }.distinctBy { it.lowercase() }

        var bestArtistMatch: MatchStrength? = null
        var bestArtistLen = Int.MAX_VALUE
        for (artistCandidate in artistCandidates) {
            val normArtist = normalizeForSearch(artistCandidate)
            val m = matchField(normArtist, normQuery, queryTokens, allowFuzzy = true)
            if (m != null && (bestArtistMatch == null || m.artistScore > bestArtistMatch.artistScore)) {
                bestArtistMatch = m
                bestArtistLen = normArtist.length
            }
        }

        val normAlbum = normalizeForSearch(track.album)
        val albumMatch = matchField(normAlbum, normQuery, queryTokens, allowFuzzy = true)

        val lyricsMatch = track.lyrics?.takeIf { it.isNotBlank() }?.let { rawLyrics ->
            val cleaned = normalizeForSearch(stripLrcTimestamps(rawLyrics))
            if (cleaned.isEmpty()) null else matchField(cleaned, normQuery, queryTokens, allowFuzzy = false)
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

        return ScoredTrack(track = track, score = primaryScore, tieLength = tieLength)
    }

    fun rankAlbums(
        albums: List<Album>,
        query: String,
        fallbackComparator: Comparator<Album>? = null
    ): List<Album> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return albums
        val queryTokens = normQuery.split(' ').filter { it.isNotEmpty() }

        return albums.mapNotNull { album ->
            val normTitle = normalizeForSearch(album.title)
            val normArtist = normalizeForSearch(album.artist)
            val titleMatch = matchField(normTitle, normQuery, queryTokens, allowFuzzy = true)
            val artistMatch = matchField(normArtist, normQuery, queryTokens, allowFuzzy = true)
            val score = when {
                titleMatch != null -> titleMatch.titleScore + ((artistMatch?.artistScore ?: 0) / 100).coerceAtMost(99)
                artistMatch != null -> artistMatch.artistScore
                else -> return@mapNotNull null
            }
            Triple(album, score, normTitle.length)
        }.sortedWith { a, b ->
            val cmp = b.second.compareTo(a.second)
            if (cmp != 0) return@sortedWith cmp
            val lenCmp = a.third.compareTo(b.third)
            if (lenCmp != 0) return@sortedWith lenCmp
            fallbackComparator?.compare(a.first, b.first)
                ?: a.first.title.lowercase().compareTo(b.first.title.lowercase())
        }.map { it.first }
    }

    fun rankArtists(
        artists: List<Artist>,
        query: String,
        fallbackComparator: Comparator<Artist>? = null
    ): List<Artist> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return artists
        val queryTokens = normQuery.split(' ').filter { it.isNotEmpty() }

        return artists.mapNotNull { artist ->
            val normName = normalizeForSearch(artist.name)
            val m = matchField(normName, normQuery, queryTokens, allowFuzzy = true) ?: return@mapNotNull null
            Triple(artist, m.titleScore, normName.length)
        }.sortedWith { a, b ->
            val cmp = b.second.compareTo(a.second)
            if (cmp != 0) return@sortedWith cmp
            val lenCmp = a.third.compareTo(b.third)
            if (lenCmp != 0) return@sortedWith lenCmp
            fallbackComparator?.compare(a.first, b.first)
                ?: a.first.name.lowercase().compareTo(b.first.name.lowercase())
        }.map { it.first }
    }

    fun rankPlaylists(
        playlists: List<Playlist>,
        query: String,
        fallbackComparator: Comparator<Playlist>? = null
    ): List<Playlist> {
        val normQuery = normalizeForSearch(query)
        if (normQuery.isEmpty()) return playlists
        val queryTokens = normQuery.split(' ').filter { it.isNotEmpty() }

        return playlists.mapNotNull { pl ->
            val normName = normalizeForSearch(pl.name)
            val m = matchField(normName, normQuery, queryTokens, allowFuzzy = true) ?: return@mapNotNull null
            Triple(pl, m.titleScore, normName.length)
        }.sortedWith { a, b ->
            val cmp = b.second.compareTo(a.second)
            if (cmp != 0) return@sortedWith cmp
            val lenCmp = a.third.compareTo(b.third)
            if (lenCmp != 0) return@sortedWith lenCmp
            fallbackComparator?.compare(a.first, b.first)
                ?: a.first.name.lowercase().compareTo(b.first.name.lowercase())
        }.map { it.first }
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
        if (hasWordBoundaryMatch(normField, normQuery)) return MatchStrength.WORD_BOUNDARY
        if (normField.contains(normQuery)) return MatchStrength.SUBSTRING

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

    private fun hasWordBoundaryMatch(text: String, query: String): Boolean {
        var idx = text.indexOf(query)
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
