package com.secondjb.prism.core.metadata

import com.secondjb.prism.domain.model.Track
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure-Kotlin parser and resolver for artist metadata, featured-artist title credits,
 * multi-value tag precedence, and canonical comma-containing artist names.
 */
object ArtistNameParser {

    /**
     * Curated canonical artist names that legitimately contain commas (or special delimiters)
     * and must never be split on commas. Sorted longest-first at lookup time for greedy matching.
     */
    val CANONICAL_PROTECTED_ARTISTS: List<String> = listOf(
        "Crosby, Stills, Nash & Young",
        "You, Me, and Everyone We Know",
        "Tyler, The Creator",
        "Earth, Wind & Fire",
        "Black Country, New Road",
        "Crosby, Stills & Nash",
        "Emerson, Lake & Palmer",
        "Blood, Sweat & Tears",
        "Peter, Paul and Mary",
        "Peter, Bjorn and John",
        "Up, Bustle and Out",
        "Me, Myself and I",
        "Me, Myself & I",
        "Now, Now",
        "Oh, Sleeper",
        "Oh, Flamingo!",
        "Hello, Sailor",
        "Hey, Hello!",
        "10,000 Maniacs",
        "Portugal. The Man",
        "AC/DC"
    ).sortedByDescending { it.length }

    private val CANONICAL_MAP: Map<String, String> =
        CANONICAL_PROTECTED_ARTISTS.associateBy { it.lowercase() }

    private val CANONICAL_PROTECTED_PATTERNS: List<Pair<String, Regex>> =
        CANONICAL_PROTECTED_ARTISTS.map { name -> name to compileProtectedPattern(name) }

    private val extraProtectedPatternCache = ConcurrentHashMap<String, Regex>()

    private fun compileProtectedPattern(protectedName: String): Regex {
        val escaped = Regex.escape(protectedName)
        return Regex("(?i)(?<![\\p{L}\\p{N}])$escaped(?![\\p{L}\\p{N}])")
    }

    private fun getProtectedPattern(protectedName: String): Regex {
        val key = protectedName.lowercase()
        return extraProtectedPatternCache.getOrPut(key) {
            compileProtectedPattern(protectedName)
        }
    }

    private val BRACKETED_FEATURE_REGEX = Regex(
        """\s*[\(\[]\s*(?:feat\.?|ft\.?|featuring|with)\s+([^\)\]]+?)[\)\]]""",
        RegexOption.IGNORE_CASE
    )

    // Unbracketed trailing feature clause, stopping before trailing remix/remaster/live/deluxe suffixes.
    private val UNBRACKETED_FEATURE_REGEX = Regex(
        """(?i)(?:^|\s)(?:feat\.?|ft\.?|featuring)\s+(.+?)(?=\s*[\(\[]|\s*-\s*(?:remaster(?:ed)?|deluxe|bonus|live|official|radio|edit|remix|acoustic|instrumental|version|mono|stereo)\b|$)"""
    )

    private val INLINE_FEATURE_SPLIT_REGEX = Regex(
        """(?i)\s+(?:feat\.?|ft\.?|featuring)\s+"""
    )

    private val FEATURE_LIST_SEPARATOR_REGEX = Regex(
        """(?i)\s*(?:;|,|&|\band\b|\bx\b|/)\s*"""
    )

    private val DELIMITER_SPLIT_REGEX = Regex("""\s*[;,]\s*""")

    private val SEMICOLON_SPLIT_REGEX = Regex("""\s*;\s*""")

    private val NUMERIC_COMMA_REGEX = Regex("""(\d),(\d)""")
    private const val NUMERIC_COMMA_TOKEN = "__PRISM_NUM_COMMA__"

    private val LEADING_TRACK_NUM_REGEX = Regex("^\\d+[\\s.-]+")
    private val BRACKETED_TITLE_FEATURE_STRIP_REGEX = Regex(
        "\\s*[\\(\\[](feat\\.?|ft\\.?|featuring|with|prod\\.)[^\\)\\]]*[\\)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val BRACKETED_EDITION_STRIP_REGEX = Regex(
        "\\s*[\\(\\[](remaster(ed)?|deluxe|bonus|anniversary|live|explicit|official\\s*(video|audio|music\\s*video)?|mv|lyrics?|audio)[^\\)\\]]*[\\)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_DASH_EDITION_STRIP_REGEX = Regex(
        "\\s*-\\s*(remaster(ed)?|deluxe|bonus|live|official\\s*(video|audio)?).*$",
        RegexOption.IGNORE_CASE
    )

    /**
     * Extracts featured artist names from a track [title], supporting bracketed `(feat. ...)`,
     * `[ft. ...]`, `(featuring ...)`, `(with ...)`, and unbracketed `feat. ...` / `ft. ...` / `featuring ...`.
     */
    fun extractFeaturedArtistsFromTitle(
        title: String,
        extraProtectedArtists: Set<String> = emptySet()
    ): List<String> {
        if (title.isBlank()) return emptyList()
        if (!title.contains("feat", ignoreCase = true) &&
            !title.contains("ft", ignoreCase = true) &&
            !title.contains("with", ignoreCase = true)
        ) {
            return emptyList()
        }

        val capturedClauses = mutableListOf<String>()
        var remaining = title

        BRACKETED_FEATURE_REGEX.findAll(title).forEach { match ->
            val clause = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (clause.isNotEmpty()) {
                capturedClauses.add(clause)
            }
        }
        remaining = remaining.replace(BRACKETED_FEATURE_REGEX, " ")

        UNBRACKETED_FEATURE_REGEX.findAll(remaining).forEach { match ->
            val clause = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (clause.isNotEmpty()) {
                capturedClauses.add(clause)
            }
        }

        if (capturedClauses.isEmpty()) return emptyList()

        val result = mutableListOf<String>()
        for (clause in capturedClauses) {
            result.addAll(
                splitWithProtected(
                    raw = clause,
                    splitRegex = FEATURE_LIST_SEPARATOR_REGEX,
                    extraProtectedArtists = extraProtectedArtists
                )
            )
        }
        return deduplicateArtists(result)
    }

    /**
     * Strips `feat.` / `ft.` / `featuring` / `with` / `prod.` clauses and edition tags from [title]
     * for external lookups (e.g. LRCLIB) while preserving the core track name.
     */
    fun stripFeaturedFromTitle(title: String): String {
        if (title.isBlank()) return ""
        return title
            .replace(LEADING_TRACK_NUM_REGEX, "")
            .replace(BRACKETED_TITLE_FEATURE_STRIP_REGEX, "")
            .replace(UNBRACKETED_FEATURE_REGEX, "")
            .replace(BRACKETED_EDITION_STRIP_REGEX, "")
            .replace(TRAILING_DASH_EDITION_STRIP_REGEX, "")
            .trim()
    }

    /**
     * Splits a single raw artist string into individual artists, preserving canonical and
     * API-verified comma-containing artist names and numeric commas (e.g. `10,000 Maniacs`).
     */
    fun parseArtistString(
        rawArtist: String,
        extraProtectedArtists: Set<String> = emptySet(),
        manualOverride: List<String>? = null
    ): List<String> {
        if (!manualOverride.isNullOrEmpty()) {
            val cleaned = deduplicateArtists(manualOverride)
            if (cleaned.isNotEmpty()) return cleaned
        }

        val trimmed = rawArtist.trim()
        if (trimmed.isBlank() || trimmed.equals("<unknown>", ignoreCase = true) || trimmed.equals("Unknown Artist", ignoreCase = true)) {
            return listOf("Unknown Artist")
        }

        // Fast-path: no possible split delimiters or inline feature markers
        if (!trimmed.contains(',') &&
            !trimmed.contains(';') &&
            !trimmed.contains("feat", ignoreCase = true) &&
            !trimmed.contains("ft", ignoreCase = true)
        ) {
            return listOf(trimmed)
        }

        // Fast exact canonical/protected match
        findExactProtectedMatch(trimmed, extraProtectedArtists)?.let {
            return listOf(it)
        }

        val featureSplitParts = if (trimmed.contains("feat", ignoreCase = true) || trimmed.contains("ft", ignoreCase = true)) {
            splitWithProtected(
                raw = trimmed,
                splitRegex = INLINE_FEATURE_SPLIT_REGEX,
                extraProtectedArtists = extraProtectedArtists
            )
        } else {
            listOf(trimmed)
        }

        val parsed = mutableListOf<String>()
        for (part in featureSplitParts) {
            parsed.addAll(
                splitWithProtected(
                    raw = part,
                    splitRegex = DELIMITER_SPLIT_REGEX,
                    extraProtectedArtists = extraProtectedArtists
                )
            )
        }

        val deduped = deduplicateArtists(parsed)
        return if (deduped.isNotEmpty()) deduped else listOf(trimmed)
    }

    /**
     * Resolves the ordered list of individual artists for a [Track]:
     * 1. [manualOverride] if configured by the user.
     * 2. Multi-value embedded metadata tags ([tagArtists], e.g. multiple FLAC VORBIS `ARTIST` entries or ID3v2.4 null-separated `TPE1`).
     * 3. Delimiter/canonical parsing of [rawArtist].
     * 4. Any featured artists parsed from [title] (`feat.`, `ft.`, `featuring`, `with`).
     */
    fun resolveTrackArtists(
        track: Track,
        extraProtectedArtists: Set<String> = emptySet(),
        manualOverride: List<String>? = null
    ): List<String> {
        return resolveTrackArtists(
            title = track.title,
            rawArtist = track.artist,
            tagArtists = track.artists,
            extraProtectedArtists = extraProtectedArtists,
            manualOverride = manualOverride
        )
    }

    fun resolveTrackArtists(
        title: String,
        rawArtist: String,
        tagArtists: List<String> = emptyList(),
        extraProtectedArtists: Set<String> = emptySet(),
        manualOverride: List<String>? = null
    ): List<String> {
        if (!manualOverride.isNullOrEmpty()) {
            val cleaned = deduplicateArtists(manualOverride)
            if (cleaned.isNotEmpty()) return cleaned
        }

        val baseArtists = if (tagArtists.size > 1) {
            val fromTags = mutableListOf<String>()
            for (entry in tagArtists) {
                val cleanedEntry = entry.trim()
                if (cleanedEntry.isEmpty()) continue
                // Respect multi-value tag entries directly, only splitting inline `feat.`/`ft.`/`featuring` or `;`
                if (findExactProtectedMatch(cleanedEntry, extraProtectedArtists) != null) {
                    fromTags.add(cleanedEntry)
                } else if (INLINE_FEATURE_SPLIT_REGEX.containsMatchIn(cleanedEntry) || cleanedEntry.contains(';')) {
                    val featParts = splitWithProtected(cleanedEntry, INLINE_FEATURE_SPLIT_REGEX, extraProtectedArtists)
                    for (fp in featParts) {
                        fromTags.addAll(splitWithProtected(fp, SEMICOLON_SPLIT_REGEX, extraProtectedArtists))
                    }
                } else {
                    fromTags.add(cleanedEntry)
                }
            }
            deduplicateArtists(fromTags)
        } else {
            val singleInput = tagArtists.firstOrNull()?.takeIf { it.isNotBlank() } ?: rawArtist
            parseArtistString(singleInput, extraProtectedArtists = extraProtectedArtists)
        }

        val featuredFromTitle = extractFeaturedArtistsFromTitle(title, extraProtectedArtists)
        if (featuredFromTitle.isEmpty()) {
            return baseArtists.ifEmpty { listOf("Unknown Artist") }
        }

        val combined = deduplicateArtists(
            baseArtists.filterNot { it.equals("Unknown Artist", ignoreCase = true) } + featuredFromTitle
        )
        return combined.ifEmpty { listOf("Unknown Artist") }
    }

    /**
     * Checks whether [track] credits [artistName] (case-insensitively) across parsed/tag/featured artists.
     */
    fun trackHasArtist(
        track: Track,
        artistName: String,
        extraProtectedArtists: Set<String> = emptySet(),
        manualOverride: List<String>? = null
    ): Boolean {
        val target = artistName.trim()
        if (target.isEmpty()) return false
        if (track.artist.equals(target, ignoreCase = true)) return true
        return resolveTrackArtists(
            track = track,
            extraProtectedArtists = extraProtectedArtists,
            manualOverride = manualOverride
        ).any { it.equals(target, ignoreCase = true) }
    }

    /**
     * Returns true if [rawArtist] contains a comma, did not originate from multi-value tags,
     * and is not already covered by canonical rules or numeric commas.
     */
    fun isCandidateForSingleArtistLookup(
        rawArtist: String,
        tagArtists: List<String> = emptyList(),
        extraProtectedArtists: Set<String> = emptySet()
    ): Boolean {
        if (tagArtists.size > 1) return false
        val trimmed = rawArtist.trim()
        if (!trimmed.contains(',')) return false
        if (trimmed.contains(';') || INLINE_FEATURE_SPLIT_REGEX.containsMatchIn(trimmed)) return false
        if (findExactProtectedMatch(trimmed, extraProtectedArtists) != null) return false
        val withoutNumeric = NUMERIC_COMMA_REGEX.replace(trimmed, "$1$2")
        return withoutNumeric.contains(',')
    }

    private fun findExactProtectedMatch(value: String, extraProtectedArtists: Set<String>): String? {
        val lower = value.trim().lowercase()
        CANONICAL_MAP[lower]?.let { return it }
        return extraProtectedArtists.firstOrNull { it.trim().equals(value.trim(), ignoreCase = true) }?.trim()
    }

    private fun splitWithProtected(
        raw: String,
        splitRegex: Regex,
        extraProtectedArtists: Set<String>
    ): List<String> {
        var working = raw.trim()
        if (working.isEmpty()) return emptyList()

        val placeholders = LinkedHashMap<String, String>()
        var tokenIndex = 0

        // Combine canonical + verified extra names, longest first so e.g.
        // "Crosby, Stills, Nash & Young" matches before "Crosby, Stills & Nash".
        val patterns: List<Pair<String, Regex>> = if (extraProtectedArtists.isEmpty()) {
            CANONICAL_PROTECTED_PATTERNS
        } else {
            val combinedNames = buildList {
                addAll(extraProtectedArtists.map { it.trim() }.filter { it.isNotEmpty() })
                addAll(CANONICAL_PROTECTED_ARTISTS)
            }.distinctBy { it.lowercase() }.sortedByDescending { it.length }
            combinedNames.map { name -> name to (CANONICAL_PROTECTED_PATTERNS.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second ?: getProtectedPattern(name)) }
        }

        for ((protectedName, pattern) in patterns) {
            if (!working.contains(protectedName, ignoreCase = true)) continue
            working = pattern.replace(working) { match ->
                val token = "__PRISM_ARTIST_${tokenIndex++}__"
                placeholders[token] = match.value.trim()
                token
            }
        }

        // Preserve commas inside numbers such as "10,000 Maniacs"
        working = NUMERIC_COMMA_REGEX.replace(working, "$1$NUMERIC_COMMA_TOKEN$2")

        return working.split(splitRegex)
            .mapNotNull { segment ->
                var restored = segment.replace(NUMERIC_COMMA_TOKEN, ",")
                for ((token, original) in placeholders) {
                    restored = restored.replace(token, original)
                }
                val cleaned = restored.trim().trim(',', ';').trim()
                cleaned.takeIf { it.isNotEmpty() }
            }
    }

    private fun deduplicateArtists(artists: List<String>): List<String> {
        val seen = HashSet<String>()
        val result = ArrayList<String>(artists.size)
        for (artist in artists) {
            val trimmed = artist.trim()
            if (trimmed.isEmpty()) continue
            val key = trimmed.lowercase()
            if (seen.add(key)) {
                result.add(trimmed)
            }
        }
        return result
    }
}
