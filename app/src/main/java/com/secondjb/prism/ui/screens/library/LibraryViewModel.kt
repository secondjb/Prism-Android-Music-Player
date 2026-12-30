package com.secondjb.prism.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.secondjb.prism.core.data.AllSongsQuickAction
import com.secondjb.prism.core.data.ArtistSplitRepository
import com.secondjb.prism.core.data.ArtistSplitSnapshot
import com.secondjb.prism.core.data.LibrarySearchRanker
import com.secondjb.prism.core.data.MediaStoreAudioRepository
import com.secondjb.prism.core.data.PlaylistRepository
import com.secondjb.prism.core.metadata.ArtistNameParser
import com.secondjb.prism.domain.model.Album
import com.secondjb.prism.domain.model.Artist
import com.secondjb.prism.domain.model.Playlist
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.components.formatScrollbarDuration
import com.secondjb.prism.ui.components.getSectionHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val TRACK_PREFIX_REGEX = Regex("^\\d+\\s*-\\s*")

enum class LibraryFilterChip(val label: String) {
    PLAYLISTS("Playlists"),
    ARTISTS("Artists"),
    ALL_SONGS("All Songs"),
    ALBUMS("Albums")
}

enum class SongSortOption(val label: String) {
    TITLE_ASC("Title (A-Z)"),
    TITLE_DESC("Title (Z-A)"),
    ARTIST_ASC("Artist (A-Z)"),
    ARTIST_DESC("Artist (Z-A)"),
    ALBUM_ASC("Album (A-Z)"),
    ALBUM_DESC("Album (Z-A)"),
    DATE_ADDED_DESC("Date Added (Newest)"),
    DATE_ADDED_ASC("Date Added (Oldest)"),
    DURATION_DESC("Duration (Longest)"),
    DURATION_ASC("Duration (Shortest)"),
    YEAR_DESC("Year (Newest)"),
    YEAR_ASC("Year (Oldest)"),
    MOST_PLAYED_PLAYS("Most Played (Streams)"),
    MOST_PLAYED_PLAYS_ASC("Least Played (Streams)"),
    MOST_PLAYED_TIME("Most Played (Time)"),
    MOST_PLAYED_TIME_ASC("Least Played (Time)"),
    DEVICE_FAMILY_ORDER_DESC("Device Family Order (Desc)"),
    DEVICE_FAMILY_ORDER_ASC("Device Family Order (Asc)"),
    DEVICE_FAMILY_ORDER("Device Family Order")
}

enum class AlbumSortOption(val label: String) {
    TITLE_ASC("Album (A-Z)"),
    TITLE_DESC("Album (Z-A)"),
    ARTIST_ASC("Artist (A-Z)"),
    ARTIST_DESC("Artist (Z-A)"),
    YEAR_DESC("Year (Newest)"),
    YEAR_ASC("Year (Oldest)"),
    TRACK_COUNT_DESC("Tracks (Most)"),
    TRACK_COUNT_ASC("Tracks (Least)"),
    MOST_PLAYED_PLAYS("Most Played (Streams)"),
    MOST_PLAYED_PLAYS_ASC("Least Played (Streams)"),
    MOST_PLAYED_TIME("Most Played (Time)"),
    MOST_PLAYED_TIME_ASC("Least Played (Time)")
}

enum class ArtistSortOption(val label: String) {
    NAME_ASC("Artist (A-Z)"),
    NAME_DESC("Artist (Z-A)"),
    TRACK_COUNT_DESC("Tracks (Most)"),
    TRACK_COUNT_ASC("Tracks (Least)"),
    ALBUM_COUNT_DESC("Albums (Most)"),
    ALBUM_COUNT_ASC("Albums (Least)"),
    MOST_PLAYED_PLAYS("Most Played (Streams)"),
    MOST_PLAYED_PLAYS_ASC("Least Played (Streams)"),
    MOST_PLAYED_TIME("Most Played (Time)"),
    MOST_PLAYED_TIME_ASC("Least Played (Time)")
}

enum class PlaylistSortOption(val label: String) {
    NAME_ASC("Name (A-Z)"),
    NAME_DESC("Name (Z-A)"),
    TRACK_COUNT_DESC("Tracks (Most)"),
    TRACK_COUNT_ASC("Tracks (Least)")
}

/**
 * Returns whether the fast-scroller bubble should be displayed for the active [SongSortOption].
 */
fun isTrackScrollBubbleEnabled(sortOption: SongSortOption): Boolean {
    return when (sortOption) {
        SongSortOption.DATE_ADDED_DESC,
        SongSortOption.DATE_ADDED_ASC,
        SongSortOption.MOST_PLAYED_PLAYS,
        SongSortOption.MOST_PLAYED_PLAYS_ASC,
        SongSortOption.MOST_PLAYED_TIME,
        SongSortOption.MOST_PLAYED_TIME_ASC,
        SongSortOption.DEVICE_FAMILY_ORDER_DESC,
        SongSortOption.DEVICE_FAMILY_ORDER_ASC,
        SongSortOption.DEVICE_FAMILY_ORDER -> false
        else -> true
    }
}

/**
 * Computes an O(1) fast-scroller bubble label matching the active [SongSortOption].
 * Uses title, artist, album, duration, or year depending on sort mode, and returns null for date added.
 */
fun getTrackScrollBubbleLabel(track: Track?, sortOption: SongSortOption): String? {
    if (track == null) return null
    return when (sortOption) {
        SongSortOption.TITLE_ASC,
        SongSortOption.TITLE_DESC -> getSectionHeader(track.title)
        SongSortOption.ARTIST_ASC,
        SongSortOption.ARTIST_DESC -> getSectionHeader(track.artist)
        SongSortOption.ALBUM_ASC,
        SongSortOption.ALBUM_DESC -> getSectionHeader(track.album)
        SongSortOption.DURATION_ASC,
        SongSortOption.DURATION_DESC -> formatScrollbarDuration(track.durationMs)
        SongSortOption.YEAR_ASC,
        SongSortOption.YEAR_DESC -> track.year?.takeIf { it > 0 }?.toString()
        SongSortOption.DATE_ADDED_DESC,
        SongSortOption.DATE_ADDED_ASC,
        SongSortOption.MOST_PLAYED_PLAYS,
        SongSortOption.MOST_PLAYED_PLAYS_ASC,
        SongSortOption.MOST_PLAYED_TIME,
        SongSortOption.MOST_PLAYED_TIME_ASC,
        SongSortOption.DEVICE_FAMILY_ORDER_DESC,
        SongSortOption.DEVICE_FAMILY_ORDER_ASC,
        SongSortOption.DEVICE_FAMILY_ORDER -> null
    }
}

fun isAlbumScrollBubbleEnabled(sortOption: AlbumSortOption): Boolean {
    return sortOption != AlbumSortOption.TRACK_COUNT_DESC &&
        sortOption != AlbumSortOption.TRACK_COUNT_ASC &&
        sortOption != AlbumSortOption.MOST_PLAYED_PLAYS &&
        sortOption != AlbumSortOption.MOST_PLAYED_PLAYS_ASC &&
        sortOption != AlbumSortOption.MOST_PLAYED_TIME &&
        sortOption != AlbumSortOption.MOST_PLAYED_TIME_ASC
}

fun getAlbumScrollBubbleLabel(album: Album?, sortOption: AlbumSortOption): String? {
    if (album == null) return null
    return when (sortOption) {
        AlbumSortOption.TITLE_ASC,
        AlbumSortOption.TITLE_DESC -> getSectionHeader(album.title)
        AlbumSortOption.ARTIST_ASC,
        AlbumSortOption.ARTIST_DESC -> getSectionHeader(album.artist)
        AlbumSortOption.YEAR_ASC,
        AlbumSortOption.YEAR_DESC -> album.year?.takeIf { it > 0 }?.toString()
        AlbumSortOption.TRACK_COUNT_DESC,
        AlbumSortOption.TRACK_COUNT_ASC,
        AlbumSortOption.MOST_PLAYED_PLAYS,
        AlbumSortOption.MOST_PLAYED_PLAYS_ASC,
        AlbumSortOption.MOST_PLAYED_TIME,
        AlbumSortOption.MOST_PLAYED_TIME_ASC -> null
    }
}

fun isArtistScrollBubbleEnabled(sortOption: ArtistSortOption): Boolean {
    return sortOption == ArtistSortOption.NAME_ASC || sortOption == ArtistSortOption.NAME_DESC
}

fun getArtistScrollBubbleLabel(artist: Artist?, sortOption: ArtistSortOption): String? {
    if (artist == null) return null
    return when (sortOption) {
        ArtistSortOption.NAME_ASC,
        ArtistSortOption.NAME_DESC -> getSectionHeader(artist.name)
        else -> null
    }
}

fun isPlaylistScrollBubbleEnabled(sortOption: PlaylistSortOption): Boolean {
    return sortOption == PlaylistSortOption.NAME_ASC || sortOption == PlaylistSortOption.NAME_DESC
}

fun getPlaylistScrollBubbleLabel(playlist: Playlist?, sortOption: PlaylistSortOption): String? {
    if (playlist == null) return null
    return when (sortOption) {
        PlaylistSortOption.NAME_ASC,
        PlaylistSortOption.NAME_DESC -> getSectionHeader(playlist.name)
        else -> null
    }
}

/**
 * Maps a persisted `defaultStartupScreen` key to its corresponding [LibraryFilterChip],
 * or returns null when the startup screen is not a specific Library tab.
 */
fun startupScreenToFilterChip(defaultStartupScreen: String): LibraryFilterChip? {
    return when (defaultStartupScreen) {
        "Library: Songs" -> LibraryFilterChip.ALL_SONGS
        "Library: Playlists" -> LibraryFilterChip.PLAYLISTS
        "Library: Albums" -> LibraryFilterChip.ALBUMS
        "Library: Artists" -> LibraryFilterChip.ARTISTS
        else -> null
    }
}

/**
 * Resolves the initial [LibraryFilterChip] on ViewModel creation.
 * When [preferInitialFilterChip] is true (explicit Library startup screen), [initialFilterChip]
 * takes precedence over the last persisted chip so the pager opens directly on that tab.
 */
fun resolveInitialFilterChip(
    persistedChipName: String?,
    initialFilterChip: LibraryFilterChip,
    preferInitialFilterChip: Boolean
): LibraryFilterChip {
    if (preferInitialFilterChip) return initialFilterChip
    return persistedChipName?.let {
        try {
            LibraryFilterChip.valueOf(it)
        } catch (_: Exception) {
            initialFilterChip
        }
    } ?: initialFilterChip
}

/**
 * Dispatches the configured trailing quick action on an All Songs row.
 */
fun dispatchAllSongsQuickAction(
    action: AllSongsQuickAction,
    track: Track,
    onToggleLike: (String) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onPlayNext: (Track) -> Unit
) {
    when (action) {
        AllSongsQuickAction.FAVORITE -> onToggleLike(track.id)
        AllSongsQuickAction.ADD_TO_QUEUE -> onAddToQueue(track)
        AllSongsQuickAction.PLAY_NEXT -> onPlayNext(track)
    }
}

data class LibraryUiState(
    val selectedChip: LibraryFilterChip = LibraryFilterChip.ALL_SONGS,
    val isGridView: Boolean = false,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val likedTrackIds: Set<String> = emptySet(),
    val activePlaylist: Playlist? = null,
    val activeAlbum: Album? = null,
    val activeArtist: Artist? = null,
    val songSortOption: SongSortOption = SongSortOption.TITLE_ASC,
    val albumSortOption: AlbumSortOption = AlbumSortOption.TITLE_ASC,
    val artistSortOption: ArtistSortOption = ArtistSortOption.NAME_ASC,
    val playlistSortOption: PlaylistSortOption = PlaylistSortOption.NAME_ASC,
    val allSongsQuickAction: AllSongsQuickAction = AllSongsQuickAction.FAVORITE,
    val pcTrackOrderList: List<String> = emptyList(),
    val pinnedIds: Set<String> = emptySet(),
    val artistSplitSnapshot: ArtistSplitSnapshot = ArtistSplitSnapshot(),
    val songPlaysMap: Map<String, Int> = emptyMap(),
    val songTimeMap: Map<String, Long> = emptyMap(),
    val albumPlaysMap: Map<String, Int> = emptyMap(),
    val albumTimeMap: Map<String, Long> = emptyMap(),
    val artistPlaysMap: Map<String, Int> = emptyMap(),
    val artistTimeMap: Map<String, Long> = emptyMap(),
    val isLoading: Boolean = false,
    internal val precomputedFilteredTracks: List<Track>? = null,
    internal val precomputedFilteredAlbums: List<Album>? = null,
    internal val precomputedFilteredArtists: List<Artist>? = null,
    internal val precomputedFilteredPlaylists: List<Playlist>? = null
) {
    fun resolvedArtistsFor(track: Track): List<String> =
        MediaStoreAudioRepository.resolveArtistsForTrack(track, artistSplitSnapshot)

    internal val activeSongComparator: Comparator<Track> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        when (songSortOption) {
            SongSortOption.TITLE_ASC -> compareBy { it.title.lowercase() }
            SongSortOption.TITLE_DESC -> compareByDescending { it.title.lowercase() }
            SongSortOption.ARTIST_ASC -> compareBy({ it.artist.lowercase() }, { it.title.lowercase() })
            SongSortOption.ARTIST_DESC -> compareByDescending<Track> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
            SongSortOption.ALBUM_ASC -> compareBy({ it.album.lowercase() }, { it.trackNumber ?: 0 }, { it.title.lowercase() })
            SongSortOption.ALBUM_DESC -> compareByDescending<Track> { it.album.lowercase() }.thenBy { it.trackNumber ?: 0 }.thenBy { it.title.lowercase() }
            SongSortOption.DATE_ADDED_DESC -> compareByDescending<Track> { it.dateAdded }
                .thenByDescending { (it.filePath ?: it.uri).lowercase() }
                .thenBy { it.title.lowercase() }
            SongSortOption.DATE_ADDED_ASC -> compareBy<Track> { it.dateAdded }
                .thenBy { (it.filePath ?: it.uri).lowercase() }
                .thenBy { it.title.lowercase() }
            SongSortOption.DURATION_DESC -> compareByDescending<Track> { it.durationMs }.thenBy { it.title.lowercase() }
            SongSortOption.DURATION_ASC -> compareBy<Track> { it.durationMs }.thenBy { it.title.lowercase() }
            SongSortOption.YEAR_DESC -> compareByDescending<Track> { it.year ?: 0 }.thenBy { it.title.lowercase() }
            SongSortOption.YEAR_ASC -> compareBy<Track> { it.year ?: 9999 }.thenBy { it.title.lowercase() }
            SongSortOption.MOST_PLAYED_PLAYS -> compareByDescending<Track> {
                songPlaysMap["${it.title.lowercase()}::${it.artist.lowercase()}"] ?: 0
            }.thenBy { it.title.lowercase() }
            SongSortOption.MOST_PLAYED_PLAYS_ASC -> compareBy<Track> {
                songPlaysMap["${it.title.lowercase()}::${it.artist.lowercase()}"] ?: 0
            }.thenBy { it.title.lowercase() }
            SongSortOption.MOST_PLAYED_TIME -> compareByDescending<Track> {
                songTimeMap["${it.title.lowercase()}::${it.artist.lowercase()}"] ?: 0L
            }.thenBy { it.title.lowercase() }
            SongSortOption.MOST_PLAYED_TIME_ASC -> compareBy<Track> {
                songTimeMap["${it.title.lowercase()}::${it.artist.lowercase()}"] ?: 0L
            }.thenBy { it.title.lowercase() }
            SongSortOption.DEVICE_FAMILY_ORDER_DESC,
            SongSortOption.DEVICE_FAMILY_ORDER -> {
                val map = pcIndexMap
                compareByDescending<Track> { getTrackPcIndex(it, map) ?: -1 }.thenBy { it.title.lowercase() }
            }
            SongSortOption.DEVICE_FAMILY_ORDER_ASC -> {
                val map = pcIndexMap
                compareBy<Track> { getTrackPcIndex(it, map) ?: Int.MAX_VALUE }.thenBy { it.title.lowercase() }
            }
        }
    }

    val filteredTracks: List<Track> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        precomputedFilteredTracks ?: if (searchQuery.isBlank()) {
            tracks.sortedWith(activeSongComparator)
        } else {
            LibrarySearchRanker.rankTracks(
                tracks = tracks,
                query = searchQuery,
                splitSnapshot = artistSplitSnapshot,
                fallbackComparator = activeSongComparator
            )
        }
    }

    val pcIndexMap: Map<String, Int> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val map = HashMap<String, Int>()
        pcTrackOrderList.forEachIndexed { idx, entry ->
            val parts = entry.split('|')
            val fn = parts.getOrNull(0)?.trim()?.lowercase() ?: ""
            val title = parts.getOrNull(1)?.trim()?.lowercase() ?: ""
            val artist = parts.getOrNull(2)?.trim()?.lowercase() ?: ""

            fun putKey(k: String) {
                if (k.isNotBlank() && !map.containsKey(k)) {
                    map[k] = idx
                }
            }

            if (fn.isNotBlank()) {
                putKey(fn)
                val noExt = fn.substringBeforeLast('.')
                putKey(noExt)
                putKey(noExt.replace(TRACK_PREFIX_REGEX, "").trim())
            }

            if (title.isNotBlank()) {
                putKey(title)
                putKey(title.replace(TRACK_PREFIX_REGEX, "").trim())
            }

            if (artist.isNotBlank() && title.isNotBlank()) {
                putKey("$artist - $title")
                putKey("$title - $artist")
                val cleanTitle = title.replace(TRACK_PREFIX_REGEX, "").trim()
                putKey("$artist - $cleanTitle")
            }

            val raw = entry.trim().lowercase()
            putKey(raw)
            val rawNoExt = raw.substringBeforeLast('.')
            putKey(rawNoExt)
            putKey(rawNoExt.replace(TRACK_PREFIX_REGEX, "").trim())
        }
        map
    }

    fun getTrackPcIndex(track: Track, map: Map<String, Int>): Int? {
        val fullPath = (track.filePath ?: track.uri).trim()
        val filename = fullPath.substringAfterLast('/').substringAfterLast('\\').trim().lowercase()
        val filenameNoExt = filename.substringBeforeLast('.')
        val cleanFilename = filenameNoExt.replace(TRACK_PREFIX_REGEX, "").trim()
        val title = track.title.trim().lowercase()
        val cleanTitle = title.replace(TRACK_PREFIX_REGEX, "").trim()
        val artist = track.artist.trim().lowercase()

        return map[filename]
            ?: map[filenameNoExt]
            ?: map[cleanFilename]
            ?: map[title]
            ?: map[cleanTitle]
            ?: map["$artist - $title"]
            ?: map["$artist - $cleanTitle"]
            ?: map["$title - $artist"]
    }

    internal val activeAlbumComparator: Comparator<Album> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        when (albumSortOption) {
            AlbumSortOption.TITLE_ASC -> compareBy { it.title.lowercase() }
            AlbumSortOption.TITLE_DESC -> compareByDescending { it.title.lowercase() }
            AlbumSortOption.ARTIST_ASC -> compareBy({ it.artist.lowercase() }, { it.title.lowercase() })
            AlbumSortOption.ARTIST_DESC -> compareByDescending<Album> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
            AlbumSortOption.YEAR_DESC -> compareByDescending<Album> { it.year ?: 0 }.thenBy { it.title.lowercase() }
            AlbumSortOption.YEAR_ASC -> compareBy<Album> { it.year ?: 9999 }.thenBy { it.title.lowercase() }
            AlbumSortOption.TRACK_COUNT_DESC -> compareByDescending<Album> { it.trackCount }.thenBy { it.title.lowercase() }
            AlbumSortOption.TRACK_COUNT_ASC -> compareBy<Album> { it.trackCount }.thenBy { it.title.lowercase() }
            AlbumSortOption.MOST_PLAYED_PLAYS -> compareByDescending<Album> {
                albumPlaysMap["${it.title.lowercase()}::${it.artist.lowercase()}"]
                    ?: albumPlaysMap[it.title.lowercase()] ?: 0
            }.thenBy { it.title.lowercase() }
            AlbumSortOption.MOST_PLAYED_PLAYS_ASC -> compareBy<Album> {
                albumPlaysMap["${it.title.lowercase()}::${it.artist.lowercase()}"]
                    ?: albumPlaysMap[it.title.lowercase()] ?: 0
            }.thenBy { it.title.lowercase() }
            AlbumSortOption.MOST_PLAYED_TIME -> compareByDescending<Album> {
                albumTimeMap["${it.title.lowercase()}::${it.artist.lowercase()}"]
                    ?: albumTimeMap[it.title.lowercase()] ?: 0L
            }.thenBy { it.title.lowercase() }
            AlbumSortOption.MOST_PLAYED_TIME_ASC -> compareBy<Album> {
                albumTimeMap["${it.title.lowercase()}::${it.artist.lowercase()}"]
                    ?: albumTimeMap[it.title.lowercase()] ?: 0L
            }.thenBy { it.title.lowercase() }
        }
    }

    val filteredAlbums: List<Album> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        precomputedFilteredAlbums ?: if (searchQuery.isBlank()) {
            albums.sortedWith(activeAlbumComparator)
        } else {
            LibrarySearchRanker.rankAlbums(albums, searchQuery, activeAlbumComparator)
        }
    }

    internal val activeArtistComparator: Comparator<Artist> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        when (artistSortOption) {
            ArtistSortOption.NAME_ASC -> compareBy { it.name.lowercase() }
            ArtistSortOption.NAME_DESC -> compareByDescending { it.name.lowercase() }
            ArtistSortOption.TRACK_COUNT_DESC -> compareByDescending { it.trackCount }
            ArtistSortOption.TRACK_COUNT_ASC -> compareBy { it.trackCount }
            ArtistSortOption.ALBUM_COUNT_DESC -> compareByDescending { it.albumCount }
            ArtistSortOption.ALBUM_COUNT_ASC -> compareBy { it.albumCount }
            ArtistSortOption.MOST_PLAYED_PLAYS -> compareByDescending<Artist> {
                artistPlaysMap[it.name.lowercase()] ?: 0
            }.thenBy { it.name.lowercase() }
            ArtistSortOption.MOST_PLAYED_PLAYS_ASC -> compareBy<Artist> {
                artistPlaysMap[it.name.lowercase()] ?: 0
            }.thenBy { it.name.lowercase() }
            ArtistSortOption.MOST_PLAYED_TIME -> compareByDescending<Artist> {
                artistTimeMap[it.name.lowercase()] ?: 0L
            }.thenBy { it.name.lowercase() }
            ArtistSortOption.MOST_PLAYED_TIME_ASC -> compareBy<Artist> {
                artistTimeMap[it.name.lowercase()] ?: 0L
            }.thenBy { it.name.lowercase() }
        }
    }

    val filteredArtists: List<Artist> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        precomputedFilteredArtists ?: if (searchQuery.isBlank()) {
            artists.sortedWith(activeArtistComparator)
        } else {
            LibrarySearchRanker.rankArtists(artists, searchQuery, activeArtistComparator)
        }
    }

    internal val activePlaylistComparator: Comparator<Playlist> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        when (playlistSortOption) {
            PlaylistSortOption.NAME_ASC -> compareBy { it.name.lowercase() }
            PlaylistSortOption.NAME_DESC -> compareByDescending { it.name.lowercase() }
            PlaylistSortOption.TRACK_COUNT_DESC -> compareByDescending { it.trackIds.size }
            PlaylistSortOption.TRACK_COUNT_ASC -> compareBy { it.trackIds.size }
        }
    }

    val filteredPlaylists: List<Playlist> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        precomputedFilteredPlaylists ?: if (searchQuery.isBlank()) {
            playlists.sortedWith(activePlaylistComparator)
        } else {
            LibrarySearchRanker.rankPlaylists(playlists, searchQuery, activePlaylistComparator)
        }
    }

    val activePlaylistTracks: List<Track> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val pl = activePlaylist ?: return@lazy emptyList()
        val trackMap = tracks.associateBy { it.id }
        pl.trackIds.mapNotNull { trackMap[it] }
    }

    val activeAlbumTracks: List<Track> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val alb = activeAlbum ?: return@lazy emptyList()
        val normalizedAlbumTitle = alb.title.trim().ifBlank { "Unknown Album" }
        tracks.filter {
            it.album.trim().ifBlank { "Unknown Album" }.equals(normalizedAlbumTitle, ignoreCase = true)
        }.sortedWith(compareBy({ it.trackNumber ?: 0 }, { it.title.lowercase() }))
    }

    val activeArtistTracks: List<Track> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val art = activeArtist ?: return@lazy emptyList()
        tracks.filter { track ->
            MediaStoreAudioRepository.resolveArtistsForTrack(track, artistSplitSnapshot)
                .any { it.equals(art.name, ignoreCase = true) }
        }.sortedWith(compareBy({ it.album.lowercase() }, { it.trackNumber ?: 0 }, { it.title.lowercase() }))
    }
}

class LibraryViewModel(
    private val repository: MediaStoreAudioRepository,
    private val playlistRepository: PlaylistRepository? = null,
    private val artistImageRepository: com.secondjb.prism.core.data.ArtistImageRepository? = null,
    private val preferencesRepository: com.secondjb.prism.core.data.PrismPreferencesRepository? = null,
    private val artistSplitRepository: ArtistSplitRepository? = null,
    private val statsRepository: com.secondjb.prism.core.stats.ListeningStatsRepository? = null,
    initialFilterChip: LibraryFilterChip = LibraryFilterChip.ALL_SONGS,
    preferInitialFilterChip: Boolean = false
) : ViewModel() {

    var onTrackAddedToPlaylist: ((Track, String) -> Unit)? = null
    var onPlaylistsChanged: (() -> Unit)? = null

    private val _uiState = MutableStateFlow(
        run {
            val chip = resolveInitialFilterChip(
                persistedChipName = preferencesRepository?.preferences?.value?.libraryFilterChip,
                initialFilterChip = initialFilterChip,
                preferInitialFilterChip = preferInitialFilterChip
            )
            val songSort = preferencesRepository?.preferences?.value?.songSortOption?.let {
                try { SongSortOption.valueOf(it) } catch (e: Exception) { SongSortOption.TITLE_ASC }
            } ?: SongSortOption.TITLE_ASC
            val albumSort = preferencesRepository?.preferences?.value?.albumSortOption?.let {
                try { AlbumSortOption.valueOf(it) } catch (e: Exception) { AlbumSortOption.TITLE_ASC }
            } ?: AlbumSortOption.TITLE_ASC
            val artistSort = preferencesRepository?.preferences?.value?.artistSortOption?.let {
                try { ArtistSortOption.valueOf(it) } catch (e: Exception) { ArtistSortOption.NAME_ASC }
            } ?: ArtistSortOption.NAME_ASC
            val playlistSort = preferencesRepository?.preferences?.value?.playlistSortOption?.let {
                try { PlaylistSortOption.valueOf(it) } catch (e: Exception) { PlaylistSortOption.NAME_ASC }
            } ?: PlaylistSortOption.NAME_ASC
            val quickAction = AllSongsQuickAction.fromKey(preferencesRepository?.preferences?.value?.allSongsQuickAction)
            val pcOrder = preferencesRepository?.getPcTrackOrderList() ?: emptyList()

            LibraryUiState(
                selectedChip = chip,
                songSortOption = songSort,
                albumSortOption = albumSort,
                artistSortOption = artistSort,
                playlistSortOption = playlistSort,
                allSongsQuickAction = quickAction,
                pcTrackOrderList = pcOrder,
                artistSplitSnapshot = artistSplitRepository?.snapshot?.value ?: ArtistSplitSnapshot()
            )
        }
    )
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    @Volatile
    private var trackSearchIndex: List<LibrarySearchRanker.IndexedTrack> = emptyList()
    @Volatile
    private var albumSearchIndex: List<LibrarySearchRanker.IndexedAlbum> = emptyList()
    @Volatile
    private var artistSearchIndex: List<LibrarySearchRanker.IndexedArtist> = emptyList()
    @Volatile
    private var playlistSearchIndex: List<LibrarySearchRanker.IndexedPlaylist> = emptyList()

    private var indexedTracksRef: List<Track> = emptyList()
    private var indexedAlbumsRef: List<Album> = emptyList()
    private var indexedArtistsRef: List<Artist> = emptyList()
    private var indexedPlaylistsRef: List<Playlist> = emptyList()
    private var indexedSplitSnapshot: ArtistSplitSnapshot? = null

    private var filterJob: Job? = null

    private fun scheduleFilterRecompute(debounceMs: Long = 0L) {
        filterJob?.cancel()
        filterJob = viewModelScope.launch {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            val snapshot = _uiState.value
            val query = snapshot.searchQuery
            val tracks = snapshot.tracks
            val albums = snapshot.albums
            val artists = snapshot.artists
            val playlists = snapshot.playlists
            val splitSnap = snapshot.artistSplitSnapshot

            val (ft, fa, far, fpl) = withContext(Dispatchers.Default) {
                if (tracks !== indexedTracksRef || splitSnap != indexedSplitSnapshot) {
                    trackSearchIndex = LibrarySearchRanker.buildTrackIndex(tracks, splitSnap)
                    indexedTracksRef = tracks
                    indexedSplitSnapshot = splitSnap
                }
                if (albums !== indexedAlbumsRef) {
                    albumSearchIndex = LibrarySearchRanker.buildAlbumIndex(albums)
                    indexedAlbumsRef = albums
                }
                if (artists !== indexedArtistsRef) {
                    artistSearchIndex = LibrarySearchRanker.buildArtistIndex(artists)
                    indexedArtistsRef = artists
                }
                if (playlists !== indexedPlaylistsRef) {
                    playlistSearchIndex = LibrarySearchRanker.buildPlaylistIndex(playlists)
                    indexedPlaylistsRef = playlists
                }

                if (query.isBlank()) {
                    listOf(
                        tracks.sortedWith(snapshot.activeSongComparator),
                        albums.sortedWith(snapshot.activeAlbumComparator),
                        artists.sortedWith(snapshot.activeArtistComparator),
                        playlists.sortedWith(snapshot.activePlaylistComparator)
                    )
                } else {
                    listOf(
                        LibrarySearchRanker.rankIndexedTracks(trackSearchIndex, query, snapshot.activeSongComparator),
                        LibrarySearchRanker.rankIndexedAlbums(albumSearchIndex, query, snapshot.activeAlbumComparator),
                        LibrarySearchRanker.rankIndexedArtists(artistSearchIndex, query, snapshot.activeArtistComparator),
                        LibrarySearchRanker.rankIndexedPlaylists(playlistSearchIndex, query, snapshot.activePlaylistComparator)
                    )
                }
            }

            @Suppress("UNCHECKED_CAST")
            _uiState.update { curr ->
                if (curr.searchQuery != query ||
                    curr.tracks !== tracks ||
                    curr.albums !== albums ||
                    curr.artists !== artists ||
                    curr.playlists !== playlists
                ) {
                    curr
                } else {
                    curr.copy(
                        precomputedFilteredTracks = ft as List<Track>,
                        precomputedFilteredAlbums = fa as List<Album>,
                        precomputedFilteredArtists = far as List<Artist>,
                        precomputedFilteredPlaylists = fpl as List<Playlist>
                    )
                }
            }
        }
    }

    init {
        loadLibrary()
        artistSplitRepository?.let { splitRepo ->
            viewModelScope.launch {
                splitRepo.snapshot.collect { snap ->
                    val currTracks = _uiState.value.tracks
                    if (currTracks.isEmpty()) {
                        _uiState.update { it.copy(artistSplitSnapshot = snap) }
                    } else {
                        val (rebuiltAlbums, rebuiltArtists) = kotlinx.coroutines.withContext(Dispatchers.Default) {
                            val existingArtMap = _uiState.value.artists.associate { it.name.lowercase() to it.artworkUri }
                            val albs = MediaStoreAudioRepository.buildAlbumsFromTracks(currTracks, snap)
                            val arts = MediaStoreAudioRepository.buildArtistsFromTracks(currTracks, snap).map { a ->
                                val existingArt = existingArtMap[a.name.lowercase()]
                                if (existingArt != null) a.copy(artworkUri = existingArt) else a
                            }
                            albs to arts
                        }
                        _uiState.update { curr ->
                            val updatedActiveArtist = curr.activeArtist?.let { act ->
                                rebuiltArtists.firstOrNull { it.name.equals(act.name, ignoreCase = true) } ?: act
                            }
                            curr.copy(
                                artistSplitSnapshot = snap,
                                albums = rebuiltAlbums,
                                artists = rebuiltArtists,
                                activeArtist = updatedActiveArtist
                            )
                        }
                        scheduleFilterRecompute()
                    }
                }
            }
        }
        playlistRepository?.let { plRepo ->
            viewModelScope.launch {
                plRepo.playlists.collect { plList ->
                    _uiState.update { curr ->
                        val updatedActive = curr.activePlaylist?.let { act ->
                            plList.find { it.id == act.id } ?: act
                        }
                        curr.copy(playlists = plList, activePlaylist = updatedActive)
                    }
                    scheduleFilterRecompute()
                }
            }
            viewModelScope.launch {
                plRepo.likedTrackIds.collect { likedSet ->
                    _uiState.update { it.copy(likedTrackIds = likedSet) }
                }
            }
        }
        preferencesRepository?.let { prefsRepo ->
            viewModelScope.launch {
                prefsRepo.pcTrackOrderFlow.collect { pcOrder ->
                    _uiState.update { it.copy(pcTrackOrderList = pcOrder) }
                    scheduleFilterRecompute()
                }
            }
            viewModelScope.launch {
                prefsRepo.preferences
                    .map { AllSongsQuickAction.fromKey(it.allSongsQuickAction) }
                    .distinctUntilChanged()
                    .collect { action ->
                        _uiState.update { it.copy(allSongsQuickAction = action) }
                    }
            }
        }
        statsRepository?.let { statsRepo ->
            viewModelScope.launch {
                statsRepo.statsUpdateTrigger.collect {
                    refreshStatsMaps(statsRepo)
                }
            }
        }
    }

    private data class StatsSortMaps(
        val songPlays: Map<String, Int>,
        val songTime: Map<String, Long>,
        val albumPlays: Map<String, Int>,
        val albumTime: Map<String, Long>,
        val artistPlays: Map<String, Int>,
        val artistTime: Map<String, Long>
    )

    private suspend fun refreshStatsMaps(statsRepo: com.secondjb.prism.core.stats.ListeningStatsRepository) {
        val maps = withContext(Dispatchers.IO) {
            val events = statsRepo.fetchListeningEvents(
                range = com.secondjb.prism.core.stats.StatsFilterRange.ALL_TIME
            )
            val songPlays = HashMap<String, Int>()
            val songTime = HashMap<String, Long>()
            val albumPlays = HashMap<String, Int>()
            val albumTime = HashMap<String, Long>()
            val artistPlays = HashMap<String, Int>()
            val artistTime = HashMap<String, Long>()
            for (e in events) {
                val artistLower = e.artistName.lowercase()
                val songKey = "${e.songTitle.lowercase()}::$artistLower"
                songPlays[songKey] = (songPlays[songKey] ?: 0) + 1
                songTime[songKey] = (songTime[songKey] ?: 0L) + e.durationMs

                artistPlays[artistLower] = (artistPlays[artistLower] ?: 0) + 1
                artistTime[artistLower] = (artistTime[artistLower] ?: 0L) + e.durationMs

                val alb = e.albumName
                if (!alb.isNullOrBlank()) {
                    val albLower = alb.lowercase()
                    val albArtistKey = "$albLower::$artistLower"
                    albumPlays[albArtistKey] = (albumPlays[albArtistKey] ?: 0) + 1
                    albumTime[albArtistKey] = (albumTime[albArtistKey] ?: 0L) + e.durationMs
                    albumPlays[albLower] = (albumPlays[albLower] ?: 0) + 1
                    albumTime[albLower] = (albumTime[albLower] ?: 0L) + e.durationMs
                }
            }
            StatsSortMaps(songPlays, songTime, albumPlays, albumTime, artistPlays, artistTime)
        }
        _uiState.update { curr ->
            curr.copy(
                songPlaysMap = maps.songPlays,
                songTimeMap = maps.songTime,
                albumPlaysMap = maps.albumPlays,
                albumTimeMap = maps.albumTime,
                artistPlaysMap = maps.artistPlays,
                artistTimeMap = maps.artistTime
            )
        }
        scheduleFilterRecompute()
    }

    fun loadLibrary(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val (tracks, albums, artists) = kotlinx.coroutines.withContext(Dispatchers.IO) {
                Triple(repository.loadAllTracks(forceRefresh = forceRefresh), repository.loadAlbums(), repository.loadArtists())
            }
            val nextState = _uiState.value.copy(
                tracks = tracks,
                albums = albums,
                artists = artists,
                isLoading = false
            )
            // Build search indices and pre-warm sorted lists off the main thread
            val (ft, fa, far, fpl) = withContext(Dispatchers.Default) {
                trackSearchIndex = LibrarySearchRanker.buildTrackIndex(tracks, nextState.artistSplitSnapshot)
                indexedTracksRef = tracks
                indexedSplitSnapshot = nextState.artistSplitSnapshot
                albumSearchIndex = LibrarySearchRanker.buildAlbumIndex(albums)
                indexedAlbumsRef = albums
                artistSearchIndex = LibrarySearchRanker.buildArtistIndex(artists)
                indexedArtistsRef = artists
                playlistSearchIndex = LibrarySearchRanker.buildPlaylistIndex(nextState.playlists)
                indexedPlaylistsRef = nextState.playlists

                val query = nextState.searchQuery
                if (query.isBlank()) {
                    listOf(
                        tracks.sortedWith(nextState.activeSongComparator),
                        albums.sortedWith(nextState.activeAlbumComparator),
                        artists.sortedWith(nextState.activeArtistComparator),
                        nextState.playlists.sortedWith(nextState.activePlaylistComparator)
                    )
                } else {
                    listOf(
                        LibrarySearchRanker.rankIndexedTracks(trackSearchIndex, query, nextState.activeSongComparator),
                        LibrarySearchRanker.rankIndexedAlbums(albumSearchIndex, query, nextState.activeAlbumComparator),
                        LibrarySearchRanker.rankIndexedArtists(artistSearchIndex, query, nextState.activeArtistComparator),
                        LibrarySearchRanker.rankIndexedPlaylists(playlistSearchIndex, query, nextState.activePlaylistComparator)
                    )
                }
            }
            @Suppress("UNCHECKED_CAST")
            _uiState.value = nextState.copy(
                precomputedFilteredTracks = ft as List<Track>,
                precomputedFilteredAlbums = fa as List<Album>,
                precomputedFilteredArtists = far as List<Artist>,
                precomputedFilteredPlaylists = fpl as List<Playlist>
            )

            // Background lookup for unknown comma-containing artist names via iTunes / MusicBrainz
            artistSplitRepository?.let { splitRepo ->
                val protected = splitRepo.getProtectedArtists()
                val candidates = tracks.mapNotNull { track ->
                    if (ArtistNameParser.isCandidateForSingleArtistLookup(track.artist, track.artists, protected)) {
                        track.artist
                    } else {
                        null
                    }
                }
                if (candidates.isNotEmpty()) {
                    viewModelScope.launch(Dispatchers.IO) {
                        splitRepo.resolveUnknownCommaArtists(candidates)
                    }
                }
            }
        }
    }

    fun saveArtistSplitOverride(
        track: Track,
        artists: List<String>,
        applyToAllWithSameRawArtist: Boolean
    ) {
        val repo = artistSplitRepository ?: return
        if (applyToAllWithSameRawArtist) {
            repo.setArtistStringOverride(track.artist, artists)
        } else {
            repo.setTrackOverride(track.id, artists)
        }
    }

    fun clearArtistSplitOverride(track: Track) {
        artistSplitRepository?.clearOverride(track.id, track.artist)
    }

    private var hasResolvedArtistArt = false
    fun resolveArtistImagesIfNeeded() {
        if (hasResolvedArtistArt) return
        hasResolvedArtistArt = true
        artistImageRepository?.let { artistRepo ->
            viewModelScope.launch(Dispatchers.IO) {
                val currentArtists = _uiState.value.artists
                val updatedMap = mutableMapOf<String, String>()
                for (artist in currentArtists) {
                    val art = artistRepo.getArtistArtworkUri(artist.name)
                    if (art != null && art != artist.artworkUri) {
                        updatedMap[artist.id] = art
                    }
                }
                if (updatedMap.isNotEmpty()) {
                    _uiState.update { curr ->
                        val updatedArtists = curr.artists.map { a ->
                            val newArt = updatedMap[a.id]
                            if (newArt != null) a.copy(artworkUri = newArt) else a
                        }
                        val updatedActive = curr.activeArtist?.let { act ->
                            updatedMap[act.id]?.let { act.copy(artworkUri = it) } ?: act
                        }
                        curr.copy(artists = updatedArtists, activeArtist = updatedActive)
                    }
                }
            }
        }
    }

    fun refreshPcTrackOrder() {
        val pcOrder = preferencesRepository?.getPcTrackOrderList() ?: emptyList()
        _uiState.update { it.copy(pcTrackOrderList = pcOrder) }
        scheduleFilterRecompute()
    }

    fun setFilterChip(chip: LibraryFilterChip) {
        _uiState.update { it.copy(selectedChip = chip, activePlaylist = null) }
        preferencesRepository?.setLibraryFilterChip(chip.name)
        if (chip == LibraryFilterChip.ARTISTS) {
            resolveArtistImagesIfNeeded()
        }
    }

    fun toggleViewMode() {
        _uiState.update { it.copy(isGridView = !it.isGridView) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        scheduleFilterRecompute(debounceMs = if (query.isBlank()) 0L else 60L)
    }

    fun toggleSearchActive(active: Boolean) {
        val clearing = !active
        _uiState.update { it.copy(isSearchActive = active, searchQuery = if (clearing) "" else it.searchQuery) }
        if (clearing) {
            scheduleFilterRecompute(debounceMs = 0L)
        }
    }

    fun openPlaylist(playlist: Playlist?) {
        _uiState.update { it.copy(activePlaylist = playlist, activeAlbum = null, activeArtist = null) }
    }

    fun openAlbum(album: Album?) {
        _uiState.update { it.copy(activeAlbum = album, activePlaylist = null, activeArtist = null) }
    }

    fun openArtist(artist: Artist?) {
        _uiState.update { it.copy(activeArtist = artist, activeAlbum = null, activePlaylist = null) }
        if (artist != null && artist.artworkUri == null) {
            artistImageRepository?.let { repo ->
                viewModelScope.launch(Dispatchers.IO) {
                    val art = repo.getArtistArtworkUri(artist.name)
                    if (art != null) {
                        _uiState.update { curr ->
                            val updatedArtists = curr.artists.map { a ->
                                if (a.id == artist.id) a.copy(artworkUri = art) else a
                            }
                            val updatedActive = if (curr.activeArtist?.id == artist.id) curr.activeArtist.copy(artworkUri = art) else curr.activeArtist
                            curr.copy(artists = updatedArtists, activeArtist = updatedActive)
                        }
                    }
                }
            }
        }
    }

    fun setSongSort(sort: SongSortOption) {
        _uiState.update { it.copy(songSortOption = sort, precomputedFilteredTracks = null) }
        preferencesRepository?.setSongSortOption(sort.name)
        scheduleFilterRecompute()
    }

    fun setAlbumSort(sort: AlbumSortOption) {
        _uiState.update { it.copy(albumSortOption = sort, precomputedFilteredAlbums = null) }
        preferencesRepository?.setAlbumSortOption(sort.name)
        scheduleFilterRecompute()
    }

    fun setArtistSort(sort: ArtistSortOption) {
        _uiState.update { it.copy(artistSortOption = sort, precomputedFilteredArtists = null) }
        preferencesRepository?.setArtistSortOption(sort.name)
        scheduleFilterRecompute()
    }

    fun setPlaylistSort(sort: PlaylistSortOption) {
        _uiState.update { it.copy(playlistSortOption = sort, precomputedFilteredPlaylists = null) }
        preferencesRepository?.setPlaylistSortOption(sort.name)
        scheduleFilterRecompute()
    }

    fun togglePin(id: String) {
        playlistRepository?.let {
            viewModelScope.launch { it.togglePinPlaylist(id) }
        } ?: run {
            _uiState.update {
                val updated = if (it.pinnedIds.contains(id)) it.pinnedIds - id else it.pinnedIds + id
                it.copy(pinnedIds = updated)
            }
        }
    }

    fun createPlaylist(name: String, description: String? = null) {
        playlistRepository?.let {
            viewModelScope.launch {
                it.createPlaylist(name, description)
                onPlaylistsChanged?.invoke()
            }
        } ?: run {
            val newPlaylist = Playlist(
                id = "pl_${System.currentTimeMillis()}",
                name = name,
                description = description
            )
            _uiState.update { it.copy(playlists = it.playlists + newPlaylist) }
            onPlaylistsChanged?.invoke()
        }
    }

    fun deletePlaylist(playlistId: String) {
        if (playlistId == PlaylistRepository.FAVORITES_ID) return
        _uiState.update { s ->
            s.copy(
                playlists = s.playlists.filterNot { it.id == playlistId },
                activePlaylist = if (s.activePlaylist?.id == playlistId) null else s.activePlaylist,
                precomputedFilteredPlaylists = null
            )
        }
        playlistRepository?.let {
            viewModelScope.launch {
                it.deletePlaylist(playlistId)
                onPlaylistsChanged?.invoke()
            }
        } ?: run {
            onPlaylistsChanged?.invoke()
        }
    }

    fun deletePlaylists(playlistIds: Set<String>) {
        val toDelete = playlistIds - PlaylistRepository.FAVORITES_ID
        if (toDelete.isEmpty()) return
        _uiState.update { s ->
            s.copy(
                playlists = s.playlists.filterNot { it.id in toDelete },
                activePlaylist = if (s.activePlaylist?.id in toDelete) null else s.activePlaylist,
                precomputedFilteredPlaylists = null
            )
        }
        playlistRepository?.let {
            viewModelScope.launch {
                it.deletePlaylists(toDelete)
                onPlaylistsChanged?.invoke()
            }
        } ?: run {
            onPlaylistsChanged?.invoke()
        }
    }

    fun clearPlaylistTracks(playlistId: String) {
        _uiState.update { s ->
            s.copy(
                playlists = s.playlists.map { if (it.id == playlistId) it.copy(trackIds = emptyList()) else it },
                activePlaylist = if (s.activePlaylist?.id == playlistId) s.activePlaylist.copy(trackIds = emptyList()) else s.activePlaylist,
                likedTrackIds = if (playlistId == PlaylistRepository.FAVORITES_ID) emptySet() else s.likedTrackIds,
                precomputedFilteredPlaylists = null
            )
        }
        playlistRepository?.let {
            viewModelScope.launch {
                it.clearPlaylistTracks(playlistId)
                onPlaylistsChanged?.invoke()
            }
        } ?: run {
            onPlaylistsChanged?.invoke()
        }
    }

    fun addTrackToPlaylist(playlistId: String, trackId: String) {
        playlistRepository?.let {
            viewModelScope.launch {
                it.addTrackToPlaylist(playlistId, trackId)
                val track = _uiState.value.tracks.find { t -> t.id == trackId }
                if (track != null) {
                    onTrackAddedToPlaylist?.invoke(track, playlistId)
                }
                onPlaylistsChanged?.invoke()
            }
        }
    }

    fun addTracksToPlaylist(playlistId: String, trackIds: List<String>) {
        if (trackIds.isEmpty()) return
        playlistRepository?.let {
            viewModelScope.launch {
                it.addTracksToPlaylist(playlistId, trackIds)
                val trackMap = _uiState.value.tracks.associateBy { t -> t.id }
                for (trackId in trackIds) {
                    trackMap[trackId]?.let { track ->
                        onTrackAddedToPlaylist?.invoke(track, playlistId)
                    }
                }
                onPlaylistsChanged?.invoke()
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        playlistRepository?.let {
            viewModelScope.launch {
                it.removeTrackFromPlaylist(playlistId, trackId)
                onPlaylistsChanged?.invoke()
            }
        }
    }

    fun reorderPlaylistTracks(playlistId: String, newTrackIds: List<String>) {
        _uiState.update { curr ->
            curr.copy(
                playlists = curr.playlists.map { if (it.id == playlistId) it.copy(trackIds = newTrackIds) else it },
                activePlaylist = if (curr.activePlaylist?.id == playlistId) curr.activePlaylist.copy(trackIds = newTrackIds) else curr.activePlaylist
            )
        }
        playlistRepository?.let {
            viewModelScope.launch {
                it.reorderPlaylistTracks(playlistId, newTrackIds)
                onPlaylistsChanged?.invoke()
            }
        } ?: run {
            onPlaylistsChanged?.invoke()
        }
    }

    fun updatePlaylistCover(playlistId: String, coverUri: String?) {
        playlistRepository?.let {
            viewModelScope.launch {
                it.updatePlaylistCover(playlistId, coverUri)
                _uiState.update { curr ->
                    val updatedActive = if (curr.activePlaylist?.id == playlistId) {
                        curr.activePlaylist.copy(customCoverUri = coverUri)
                    } else curr.activePlaylist
                    curr.copy(activePlaylist = updatedActive)
                }
                onPlaylistsChanged?.invoke()
            }
        }
    }

    fun toggleLikeTrack(trackId: String) {
        playlistRepository?.let {
            viewModelScope.launch { it.toggleLikeTrack(trackId) }
        }
    }
}
