package com.secondjb.prism.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.secondjb.prism.core.data.AllSongsQuickAction
import com.secondjb.prism.core.data.MediaStoreAudioRepository
import com.secondjb.prism.core.data.PlaylistRepository
import com.secondjb.prism.domain.model.Album
import com.secondjb.prism.domain.model.Artist
import com.secondjb.prism.domain.model.Playlist
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.components.formatScrollbarDuration
import com.secondjb.prism.ui.components.getSectionHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    TRACK_COUNT_ASC("Tracks (Least)")
}

enum class ArtistSortOption(val label: String) {
    NAME_ASC("Artist (A-Z)"),
    NAME_DESC("Artist (Z-A)"),
    TRACK_COUNT_DESC("Tracks (Most)"),
    TRACK_COUNT_ASC("Tracks (Least)"),
    ALBUM_COUNT_DESC("Albums (Most)"),
    ALBUM_COUNT_ASC("Albums (Least)")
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
        SongSortOption.DEVICE_FAMILY_ORDER_DESC,
        SongSortOption.DEVICE_FAMILY_ORDER_ASC,
        SongSortOption.DEVICE_FAMILY_ORDER -> null
    }
}

fun isAlbumScrollBubbleEnabled(sortOption: AlbumSortOption): Boolean {
    return sortOption != AlbumSortOption.TRACK_COUNT_DESC && sortOption != AlbumSortOption.TRACK_COUNT_ASC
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
        AlbumSortOption.TRACK_COUNT_ASC -> null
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
    val isLoading: Boolean = false
) {
    val filteredTracks: List<Track> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val base = if (searchQuery.isBlank()) {
            tracks
        } else {
            tracks.filter {
                it.title.contains(searchQuery, ignoreCase = true) ||
                it.artist.contains(searchQuery, ignoreCase = true) ||
                it.album.contains(searchQuery, ignoreCase = true)
            }
        }
        when (songSortOption) {
            SongSortOption.TITLE_ASC -> base.sortedBy { it.title.lowercase() }
            SongSortOption.TITLE_DESC -> base.sortedByDescending { it.title.lowercase() }
            SongSortOption.ARTIST_ASC -> base.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
            SongSortOption.ARTIST_DESC -> base.sortedWith(compareByDescending<Track> { it.artist.lowercase() }.thenBy { it.title.lowercase() })
            SongSortOption.ALBUM_ASC -> base.sortedWith(compareBy({ it.album.lowercase() }, { it.trackNumber ?: 0 }, { it.title.lowercase() }))
            SongSortOption.ALBUM_DESC -> base.sortedWith(compareByDescending<Track> { it.album.lowercase() }.thenBy { it.trackNumber ?: 0 }.thenBy { it.title.lowercase() })
            SongSortOption.DATE_ADDED_DESC -> base.sortedByDescending { it.dateAdded }
            SongSortOption.DATE_ADDED_ASC -> base.sortedBy { it.dateAdded }
            SongSortOption.DURATION_DESC -> base.sortedWith(compareByDescending<Track> { it.durationMs }.thenBy { it.title.lowercase() })
            SongSortOption.DURATION_ASC -> base.sortedWith(compareBy<Track> { it.durationMs }.thenBy { it.title.lowercase() })
            SongSortOption.YEAR_DESC -> base.sortedWith(compareByDescending<Track> { it.year ?: 0 }.thenBy { it.title.lowercase() })
            SongSortOption.YEAR_ASC -> base.sortedWith(compareBy<Track> { it.year ?: 9999 }.thenBy { it.title.lowercase() })
            SongSortOption.DEVICE_FAMILY_ORDER_DESC,
            SongSortOption.DEVICE_FAMILY_ORDER -> {
                val map = pcIndexMap
                base.sortedWith(compareByDescending<Track> { getTrackPcIndex(it, map) ?: -1 }.thenBy { it.title.lowercase() })
            }
            SongSortOption.DEVICE_FAMILY_ORDER_ASC -> {
                val map = pcIndexMap
                base.sortedWith(compareBy<Track> { getTrackPcIndex(it, map) ?: Int.MAX_VALUE }.thenBy { it.title.lowercase() })
            }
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

    val filteredAlbums: List<Album> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val base = if (searchQuery.isBlank()) {
            albums
        } else {
            albums.filter {
                it.title.contains(searchQuery, ignoreCase = true) ||
                it.artist.contains(searchQuery, ignoreCase = true)
            }
        }
        when (albumSortOption) {
            AlbumSortOption.TITLE_ASC -> base.sortedBy { it.title.lowercase() }
            AlbumSortOption.TITLE_DESC -> base.sortedByDescending { it.title.lowercase() }
            AlbumSortOption.ARTIST_ASC -> base.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
            AlbumSortOption.ARTIST_DESC -> base.sortedWith(compareByDescending<Album> { it.artist.lowercase() }.thenBy { it.title.lowercase() })
            AlbumSortOption.YEAR_DESC -> base.sortedWith(compareByDescending<Album> { it.year ?: 0 }.thenBy { it.title.lowercase() })
            AlbumSortOption.YEAR_ASC -> base.sortedWith(compareBy<Album> { it.year ?: 9999 }.thenBy { it.title.lowercase() })
            AlbumSortOption.TRACK_COUNT_DESC -> base.sortedByDescending { it.trackCount }
            AlbumSortOption.TRACK_COUNT_ASC -> base.sortedBy { it.trackCount }
        }
    }

    val filteredArtists: List<Artist> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val base = if (searchQuery.isBlank()) {
            artists
        } else {
            artists.filter { it.name.contains(searchQuery, ignoreCase = true) }
        }
        when (artistSortOption) {
            ArtistSortOption.NAME_ASC -> base.sortedBy { it.name.lowercase() }
            ArtistSortOption.NAME_DESC -> base.sortedByDescending { it.name.lowercase() }
            ArtistSortOption.TRACK_COUNT_DESC -> base.sortedByDescending { it.trackCount }
            ArtistSortOption.TRACK_COUNT_ASC -> base.sortedBy { it.trackCount }
            ArtistSortOption.ALBUM_COUNT_DESC -> base.sortedByDescending { it.albumCount }
            ArtistSortOption.ALBUM_COUNT_ASC -> base.sortedBy { it.albumCount }
        }
    }

    val filteredPlaylists: List<Playlist> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val base = if (searchQuery.isBlank()) {
            playlists
        } else {
            playlists.filter { it.name.contains(searchQuery, ignoreCase = true) }
        }
        when (playlistSortOption) {
            PlaylistSortOption.NAME_ASC -> base.sortedBy { it.name.lowercase() }
            PlaylistSortOption.NAME_DESC -> base.sortedByDescending { it.name.lowercase() }
            PlaylistSortOption.TRACK_COUNT_DESC -> base.sortedByDescending { it.trackIds.size }
            PlaylistSortOption.TRACK_COUNT_ASC -> base.sortedBy { it.trackIds.size }
        }
    }

    val activePlaylistTracks: List<Track> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val pl = activePlaylist ?: return@lazy emptyList()
        val idSet = pl.trackIds.toSet()
        tracks.filter { idSet.contains(it.id) }
    }

    val activeAlbumTracks: List<Track> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val alb = activeAlbum ?: return@lazy emptyList()
        tracks.filter { it.album.equals(alb.title, ignoreCase = true) && it.artist.equals(alb.artist, ignoreCase = true) }
            .sortedWith(compareBy({ it.trackNumber ?: 0 }, { it.title.lowercase() }))
    }

    val activeArtistTracks: List<Track> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val art = activeArtist ?: return@lazy emptyList()
        tracks.filter { it.artist.equals(art.name, ignoreCase = true) }
            .sortedWith(compareBy({ it.album.lowercase() }, { it.trackNumber ?: 0 }, { it.title.lowercase() }))
    }
}

class LibraryViewModel(
    private val repository: MediaStoreAudioRepository,
    private val playlistRepository: PlaylistRepository? = null,
    private val artistImageRepository: com.secondjb.prism.core.data.ArtistImageRepository? = null,
    private val preferencesRepository: com.secondjb.prism.core.data.PrismPreferencesRepository? = null,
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
                pcTrackOrderList = pcOrder
            )
        }
    )
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    init {
        loadLibrary()
        playlistRepository?.let { plRepo ->
            viewModelScope.launch {
                plRepo.playlists.collect { plList ->
                    _uiState.update { it.copy(playlists = plList) }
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
            // Pre-warm lazy sorted lists off the main thread so first Library navigation is instant
            kotlinx.coroutines.withContext(Dispatchers.Default) {
                nextState.filteredTracks
                nextState.filteredAlbums
                nextState.filteredArtists
            }
            _uiState.value = nextState
        }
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
    }

    fun toggleSearchActive(active: Boolean) {
        _uiState.update { it.copy(isSearchActive = active, searchQuery = if (!active) "" else it.searchQuery) }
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
        _uiState.update { it.copy(songSortOption = sort) }
        preferencesRepository?.setSongSortOption(sort.name)
    }

    fun setAlbumSort(sort: AlbumSortOption) {
        _uiState.update { it.copy(albumSortOption = sort) }
        preferencesRepository?.setAlbumSortOption(sort.name)
    }

    fun setArtistSort(sort: ArtistSortOption) {
        _uiState.update { it.copy(artistSortOption = sort) }
        preferencesRepository?.setArtistSortOption(sort.name)
    }

    fun setPlaylistSort(sort: PlaylistSortOption) {
        _uiState.update { it.copy(playlistSortOption = sort) }
        preferencesRepository?.setPlaylistSortOption(sort.name)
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
        playlistRepository?.let {
            viewModelScope.launch {
                it.deletePlaylist(playlistId)
                if (_uiState.value.activePlaylist?.id == playlistId) {
                    _uiState.update { s -> s.copy(activePlaylist = null) }
                }
                onPlaylistsChanged?.invoke()
            }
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
