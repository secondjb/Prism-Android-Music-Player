package com.secondjb.prism.ui.screens.library

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import coil.request.ImageRequest
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.Context
import android.util.Log
import com.secondjb.prism.ui.icons.PrismIcons
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.io.FileOutputStream
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.secondjb.prism.core.data.AllSongsQuickAction
import com.secondjb.prism.core.data.ArtistSplitSnapshot
import com.secondjb.prism.core.data.MediaStoreAudioRepository
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.core.metadata.ArtistNameParser
import com.secondjb.prism.domain.model.Album
import com.secondjb.prism.domain.model.Artist
import com.secondjb.prism.domain.model.Playlist
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.components.ClickableArtistLinks
import com.secondjb.prism.ui.components.FastScrollbar
import com.secondjb.prism.ui.components.getSectionHeader
import com.secondjb.prism.ui.theme.CollectionViewStyle
import com.secondjb.prism.ui.theme.PillShape
import com.secondjb.prism.ui.theme.SongsViewStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

internal fun shouldSyncPagerPageToChip(programmaticTargetPage: Int?): Boolean =
    programmaticTargetPage == null

internal fun isPagerOffsetMisaligned(
    isScrollInProgress: Boolean,
    currentPageOffsetFraction: Float
): Boolean = !isScrollInProgress && abs(currentPageOffsetFraction) > 0.001f

/**
 * Tracks temporary checkmark confirmations per track row for non-toggle quick actions
 * (Add to Queue / Play Next), resetting the timer on repeated taps so users can queue
 * the same track multiple times consecutively.
 */
internal class QuickActionFeedbackTracker(
    private val scope: CoroutineScope,
    private val durationMs: Long = 750L
) {
    val confirmedIds = mutableStateMapOf<String, Boolean>()
    private val resetJobs = mutableMapOf<String, Job>()

    fun trigger(trackId: String) {
        resetJobs[trackId]?.cancel()
        confirmedIds[trackId] = true
        resetJobs[trackId] = scope.launch {
            delay(durationMs)
            confirmedIds.remove(trackId)
            resetJobs.remove(trackId)
        }
    }

    fun isConfirmed(trackId: String): Boolean = confirmedIds[trackId] == true

    fun clear() {
        resetJobs.values.forEach { it.cancel() }
        resetJobs.clear()
        confirmedIds.clear()
    }
}

internal fun libraryTabKeyToChip(key: String): LibraryFilterChip? = when (key.trim().uppercase()) {
    "PLAYLISTS" -> LibraryFilterChip.PLAYLISTS
    "ARTISTS" -> LibraryFilterChip.ARTISTS
    "SONGS", "ALL_SONGS" -> LibraryFilterChip.ALL_SONGS
    "ALBUMS" -> LibraryFilterChip.ALBUMS
    else -> null
}

internal fun formatCollectionMeta(trackCount: Int, totalDurationMs: Long): String {
    val trackWord = if (trackCount == 1) "track" else "tracks"
    return if (totalDurationMs > 0L) {
        "$trackCount $trackWord • ${formatTotalDuration(totalDurationMs)}"
    } else {
        "$trackCount $trackWord"
    }
}

@Composable
internal fun LibraryTopTabBar(
    tabs: List<LibraryFilterChip>,
    selectedTab: LibraryFilterChip,
    onSelectTab: (LibraryFilterChip) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEach { chip ->
            val isSelected = selectedTab == chip
            val icon = when (chip) {
                LibraryFilterChip.PLAYLISTS -> PrismIcons.AutoMirrored.QueueMusic
                LibraryFilterChip.ARTISTS -> PrismIcons.Default.Person
                LibraryFilterChip.ALL_SONGS -> PrismIcons.Default.MusicNote
                LibraryFilterChip.ALBUMS -> PrismIcons.Default.Album
            }
            val indicatorWidth by animateDpAsState(
                targetValue = if (isSelected) 28.dp else 0.dp,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "TabIndicatorWidth"
            )
            val contentTint by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                label = "TabIconTint"
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectTab(chip) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = chip.label,
                    tint = contentTint,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width(indicatorWidth)
                        .height(3.5.dp)
                        .clip(PillShape)
                        .background(contentTint)
                )
            }
        }
    }
}

@Composable
fun LibraryScreen(
    uiState: LibraryUiState,
    hasNowPlayingBar: Boolean = false,
    preferencesRepository: PrismPreferencesRepository? = null,
    onFilterSelect: (LibraryFilterChip) -> Unit,
    onToggleViewMode: () -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleSearch: (Boolean) -> Unit,
    onTogglePin: (String) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onOpenPlaylist: (Playlist?) -> Unit = {},
    onOpenAlbum: (Album?) -> Unit = {},
    onOpenArtist: (Artist?) -> Unit = {},
    onSetSongSort: (SongSortOption) -> Unit = {},
    onSetAlbumSort: (AlbumSortOption) -> Unit = {},
    onSetArtistSort: (ArtistSortOption) -> Unit = {},
    onSetPlaylistSort: (PlaylistSortOption) -> Unit = {},
    onDeletePlaylist: (String) -> Unit = {},
    onDeletePlaylists: (Set<String>) -> Unit = { ids -> ids.forEach(onDeletePlaylist) },
    onClearPlaylist: (String) -> Unit = {},
    onAddTrackToPlaylist: (String, String) -> Unit = { _, _ -> },
    onRemoveTrackFromPlaylist: (String, String) -> Unit = { _, _ -> },
    onToggleLikeTrack: (String) -> Unit = {},
    onPlayNext: (Track) -> Unit = {},
    onAddToQueue: (Track) -> Unit = {},
    onGoToQueue: () -> Unit = {},
    onGoToAlbum: (String) -> Unit = {},
    onGoToArtist: (String) -> Unit = {},
    onUpdatePlaylistCover: (String, String?) -> Unit = { _, _ -> },
    onSaveArtistSplit: (Track, List<String>, Boolean) -> Unit = { _, _, _ -> },
    onClearArtistSplit: (Track) -> Unit = {},
    onAddTracksToPlaylist: (String, List<String>) -> Unit = { playlistId, trackIds ->
        trackIds.forEach { onAddTrackToPlaylist(playlistId, it) }
    },
    onPlayNow: ((Track) -> Unit)? = null,
    onReorderPlaylistTracks: ((String, List<String>) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var pendingPlaylistCoverUri by remember { mutableStateOf<Uri?>(null) }
    var pendingOpenPlaylistName by remember { mutableStateOf<String?>(null) }
    var pendingOpenPlaylistCoverUri by remember { mutableStateOf<Uri?>(null) }
    var trackForPlaylistDialog by remember { mutableStateOf<Track?>(null) }
    var savedTrackForPlaylistDialog by remember { mutableStateOf<Track?>(null) }
    var savedBatchAddToPlaylist by remember { mutableStateOf(false) }
    var reopenAddToPlaylistAfterCreate by remember { mutableStateOf(false) }
    var createdPlaylistIdToPreselect by remember { mutableStateOf<String?>(null) }
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    var actionTrackIsInPlaylist by remember { mutableStateOf(false) }
    var selectedTrackIds by remember { mutableStateOf(emptySet<String>()) }
    var showMultiSelectMenu by remember { mutableStateOf(false) }
    var showBatchAddToPlaylistDialog by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showDisplayStyleSheet by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val preferencesRepository = preferencesRepository ?: remember(context) { PrismPreferencesRepository(context) }
    val prefs by preferencesRepository.preferences.collectAsState()
    val currentSongsViewStyle = remember(prefs.songsViewStyle) {
        SongsViewStyle.fromKey(prefs.songsViewStyle)
    }
    val currentArtistsViewStyle = remember(prefs.artistsViewStyle) {
        CollectionViewStyle.fromKey(prefs.artistsViewStyle, CollectionViewStyle.COMFORTABLE_LIST)
    }
    val currentAlbumsViewStyle = remember(prefs.albumsViewStyle) {
        CollectionViewStyle.fromKey(prefs.albumsViewStyle, CollectionViewStyle.GRID_2COL)
    }
    val currentPlaylistsViewStyle = remember(prefs.playlistsViewStyle) {
        CollectionViewStyle.fromKey(prefs.playlistsViewStyle, CollectionViewStyle.GRID_2COL)
    }
    val showFormatBadgeInLibrary = prefs.showFormatBadgeInLibrary

    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusRequester = remember { FocusRequester() }
    val trackArtMap = remember(uiState.tracks) { uiState.tracks.associate { it.id to it.artworkUri } }
    val trackDurationMap = remember(uiState.tracks) { uiState.tracks.associate { it.id to it.durationMs } }
    val albumDurationMap = remember(uiState.tracks) {
        val sums = HashMap<String, Long>()
        uiState.tracks.forEach { t ->
            val key = t.album.trim().lowercase()
            if (key.isNotEmpty()) {
                sums[key] = (sums[key] ?: 0L) + t.durationMs
            }
        }
        sums
    }
    val artistDurationMap = remember(uiState.tracks) {
        val sums = HashMap<String, Long>()
        uiState.tracks.forEach { t ->
            uiState.resolvedArtistsFor(t).forEach { artistName ->
                val key = artistName.trim().lowercase()
                if (key.isNotEmpty()) {
                    sums[key] = (sums[key] ?: 0L) + t.durationMs
                }
            }
        }
        sums
    }
    val keyboardController = LocalSoftwareKeyboardController.current

    // Immediately open newly created playlist & apply any picked custom cover image
    LaunchedEffect(uiState.playlists, pendingOpenPlaylistName) {
        val targetName = pendingOpenPlaylistName ?: return@LaunchedEffect
        val created = uiState.playlists.lastOrNull { it.name.equals(targetName, ignoreCase = true) }
        if (created != null) {
            val coverUri = pendingOpenPlaylistCoverUri
            pendingOpenPlaylistName = null
            pendingOpenPlaylistCoverUri = null
            if (coverUri != null) {
                val localPath = copyPlaylistImageToAppStorage(context, coverUri, created.id)
                if (localPath != null) {
                    onUpdatePlaylistCover(created.id, localPath)
                }
            }
            if (reopenAddToPlaylistAfterCreate) {
                reopenAddToPlaylistAfterCreate = false
                createdPlaylistIdToPreselect = created.id
                if (savedBatchAddToPlaylist) {
                    savedBatchAddToPlaylist = false
                    showBatchAddToPlaylistDialog = true
                } else {
                    trackForPlaylistDialog = savedTrackForPlaylistDialog
                    savedTrackForPlaylistDialog = null
                }
            } else {
                onOpenPlaylist(created)
            }
        }
    }

    LaunchedEffect(uiState.isSearchActive) {
        if (uiState.isSearchActive) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val handleAddTrackToPlaylistWithUndo: (String, String) -> Unit = { playlistId, trackId ->
        onAddTrackToPlaylist(playlistId, trackId)
        val plName = uiState.playlists.find { it.id == playlistId }?.name ?: "Playlist"
        coroutineScope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "Added to $plName",
                actionLabel = "Undo",
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                onRemoveTrackFromPlaylist(playlistId, trackId)
            }
        }
    }

    // Intercept back gesture if in search mode
    BackHandler(enabled = uiState.isSearchActive) {
        keyboardController?.hide()
        onToggleSearch(false)
        onSearchChange("")
    }

    // Intercept back gesture if in multi-select mode
    BackHandler(enabled = selectedTrackIds.isNotEmpty()) {
        selectedTrackIds = emptySet()
    }

    val chips = remember(prefs.libraryTabOrder, prefs.hiddenLibraryTabs) {
        val hiddenChips = prefs.hiddenLibraryTabs.mapNotNull { libraryTabKeyToChip(it) }.toSet()
        val ordered = prefs.libraryTabOrder
            .mapNotNull { libraryTabKeyToChip(it) }
            .distinct()
        val remaining = LibraryFilterChip.entries.filterNot { it in ordered }
        (ordered + remaining)
            .filterNot { it in hiddenChips }
            .ifEmpty { listOf(LibraryFilterChip.ALL_SONGS) }
    }
    val initialPageIndex = remember {
        chips.indexOf(uiState.selectedChip).coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(
        initialPage = initialPageIndex,
        pageCount = { chips.size }
    )
    var programmaticTargetPage by remember { mutableStateOf<Int?>(null) }
    val currentSelectedChip = chips.getOrElse(programmaticTargetPage ?: pagerState.currentPage) {
        uiState.selectedChip
    }

    // Snap away any residual fractional offset if the pager ever comes to rest between pages
    // (e.g. after state restoration or an interrupted scroll). Only observe isScrollInProgress
    // so we do zero per-frame snapshot work during active swipes.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }
            .collect { scrolling ->
                if (!scrolling && isPagerOffsetMisaligned(false, pagerState.currentPageOffsetFraction)) {
                    pagerState.scrollToPage(pagerState.currentPage)
                }
            }
    }

    // Sync user swipes to the filter chip once settled, avoiding mid-swipe recompositions
    // and ignoring intermediate pages during programmatic multi-page chip jumps.
    LaunchedEffect(pagerState.settledPage) {
        if (shouldSyncPagerPageToChip(programmaticTargetPage)) {
            val newChip = chips.getOrElse(pagerState.settledPage) { uiState.selectedChip }
            if (uiState.selectedChip != newChip) {
                onFilterSelect(newChip)
            }
            if (newChip != LibraryFilterChip.ALL_SONGS && selectedTrackIds.isNotEmpty()) {
                selectedTrackIds = emptySet()
            }
        }
    }

    // Sync external filter chip selection to pager without letting intermediate pages cancel the animation.
    val targetPageFromState = chips.indexOf(uiState.selectedChip).coerceAtLeast(0)
    LaunchedEffect(targetPageFromState) {
        if (programmaticTargetPage != targetPageFromState &&
            (pagerState.currentPage != targetPageFromState ||
                isPagerOffsetMisaligned(pagerState.isScrollInProgress, pagerState.currentPageOffsetFraction))
        ) {
            programmaticTargetPage = targetPageFromState
            try {
                pagerState.animateScrollToPage(targetPageFromState)
            } finally {
                if (programmaticTargetPage == targetPageFromState) {
                    programmaticTargetPage = null
                }
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 4.dp)
        ) {
            // Top Header — replaced cleanly with inline search bar when active
            AnimatedContent(
                targetState = uiState.isSearchActive,
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) },
                label = "LibraryHeaderSearch"
            ) { searchActive ->
                if (searchActive) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                keyboardController?.hide()
                                onToggleSearch(false)
                                onSearchChange("")
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = PrismIcons.AutoMirrored.ArrowBack,
                                contentDescription = "Close search"
                            )
                        }
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = onSearchChange,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester),
                            placeholder = { Text("Search songs, artists, albums...") },
                            trailingIcon = if (uiState.searchQuery.isNotEmpty()) {
                                {
                                    IconButton(
                                        onClick = { onSearchChange("") },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = PrismIcons.Default.Close,
                                            contentDescription = "Clear search",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            } else null,
                            shape = PillShape,
                            singleLine = true
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Your Library",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { showSortSheet = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = PrismIcons.AutoMirrored.Sort,
                                    contentDescription = "Sort Options"
                                )
                            }
                            IconButton(
                                onClick = { onToggleSearch(true) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = PrismIcons.Default.Search,
                                    contentDescription = "Search"
                                )
                            }
                            IconButton(
                                onClick = { showCreatePlaylistDialog = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(PrismIcons.Default.Add, contentDescription = "Add Playlist")
                            }
                        }
                    }
                }
            }

            // Dynamic Top Tab Switcher driven by prefs.libraryTabOrder & prefs.hiddenLibraryTabs
            LibraryTopTabBar(
                tabs = chips,
                selectedTab = currentSelectedChip,
                onSelectTab = { chip ->
                    val idx = chips.indexOf(chip)
                    if (idx >= 0) {
                        if (uiState.selectedChip != chip) {
                            onFilterSelect(chip)
                        }
                        if (chip != LibraryFilterChip.ALL_SONGS && selectedTrackIds.isNotEmpty()) {
                            selectedTrackIds = emptySet()
                        }
                        if (pagerState.currentPage != idx ||
                            isPagerOffsetMisaligned(
                                pagerState.isScrollInProgress,
                                pagerState.currentPageOffsetFraction
                            )
                        ) {
                            programmaticTargetPage = idx
                            coroutineScope.launch {
                                try {
                                    pagerState.animateScrollToPage(idx)
                                } finally {
                                    if (programmaticTargetPage == idx) {
                                        programmaticTargetPage = null
                                    }
                                }
                            }
                        }
                    }
                }
            )

            // Controls bar: normal count & view toggle OR multi-select toolbar
            if (selectedTrackIds.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${selectedTrackIds.size} selected",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TextButton(
                            onClick = {
                                selectedTrackIds = uiState.filteredTracks.map { it.id }.toSet()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("Select All", style = MaterialTheme.typography.labelMedium)
                        }

                        TextButton(
                            onClick = {
                                selectedTrackIds = emptySet()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("Deselect", style = MaterialTheme.typography.labelMedium)
                        }

                        Box {
                            IconButton(
                                onClick = { showMultiSelectMenu = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    PrismIcons.Default.MoreVert,
                                    contentDescription = "Batch Actions",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            DropdownMenu(
                                expanded = showMultiSelectMenu,
                                onDismissRequest = { showMultiSelectMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Play Next") },
                                    leadingIcon = {
                                        Icon(PrismIcons.AutoMirrored.QueueMusic, contentDescription = null, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        showMultiSelectMenu = false
                                        val selectedTracks = uiState.filteredTracks.filter { selectedTrackIds.contains(it.id) }
                                        selectedTracks.reversed().forEach { track ->
                                            onPlayNext(track)
                                        }
                                        selectedTrackIds = emptySet()
                                    }
                                )

                                DropdownMenuItem(
                                    text = { Text("Add to Queue") },
                                    leadingIcon = {
                                        Icon(PrismIcons.AutoMirrored.PlaylistAdd, contentDescription = null, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        showMultiSelectMenu = false
                                        val selectedTracks = uiState.filteredTracks.filter { selectedTrackIds.contains(it.id) }
                                        selectedTracks.forEach { track ->
                                            onAddToQueue(track)
                                        }
                                        selectedTrackIds = emptySet()
                                    }
                                )

                                DropdownMenuItem(
                                    text = { Text("Add to Playlist") },
                                    leadingIcon = {
                                        Icon(PrismIcons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        showMultiSelectMenu = false
                                        showBatchAddToPlaylistDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val countText = when (currentSelectedChip) {
                        LibraryFilterChip.ALL_SONGS -> "${uiState.filteredTracks.size} songs"
                        LibraryFilterChip.PLAYLISTS -> "${uiState.filteredPlaylists.size} playlists"
                        LibraryFilterChip.ALBUMS -> "${uiState.filteredAlbums.size} albums"
                        LibraryFilterChip.ARTISTS -> "${uiState.filteredArtists.size} artists"
                    }
                    Text(
                        text = countText,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val isGridIcon = when (currentSelectedChip) {
                        LibraryFilterChip.ALL_SONGS -> currentSongsViewStyle == SongsViewStyle.GRID_2COL
                        LibraryFilterChip.PLAYLISTS -> currentPlaylistsViewStyle == CollectionViewStyle.GRID_2COL || currentPlaylistsViewStyle == CollectionViewStyle.GRID_3COL
                        LibraryFilterChip.ALBUMS -> currentAlbumsViewStyle == CollectionViewStyle.GRID_2COL || currentAlbumsViewStyle == CollectionViewStyle.GRID_3COL
                        LibraryFilterChip.ARTISTS -> currentArtistsViewStyle == CollectionViewStyle.GRID_2COL || currentArtistsViewStyle == CollectionViewStyle.GRID_3COL
                    }
                    IconButton(onClick = { showDisplayStyleSheet = true }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (isGridIcon) {
                                PrismIcons.Default.GridView
                            } else {
                                PrismIcons.AutoMirrored.ViewList
                            },
                            contentDescription = "Display Style",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Full screen swipeable content area across all tabs
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                when (chips[page]) {
                    LibraryFilterChip.ALL_SONGS -> {
                        if (currentSongsViewStyle == SongsViewStyle.GRID_2COL) {
                            TrackGridView(
                                tracks = uiState.filteredTracks,
                                songSortOption = uiState.songSortOption,
                                pinnedIds = uiState.pinnedIds,
                                selectedTrackIds = selectedTrackIds,
                                searchQuery = uiState.searchQuery,
                                resolveArtists = uiState::resolvedArtistsFor,
                                onArtistClick = onGoToArtist,
                                onToggleSelectTrack = { id ->
                                    selectedTrackIds = if (selectedTrackIds.contains(id)) {
                                        selectedTrackIds - id
                                    } else {
                                        selectedTrackIds + id
                                    }
                                },
                                onTogglePin = onTogglePin,
                                onMoreClick = {
                                    actionTrack = it
                                    actionTrackIsInPlaylist = false
                                },
                                onTrackClick = onTrackClick
                            )
                        } else {
                            val isDeviceFamily = uiState.songSortOption == SongSortOption.DEVICE_FAMILY_ORDER_DESC ||
                                uiState.songSortOption == SongSortOption.DEVICE_FAMILY_ORDER_ASC ||
                                uiState.songSortOption == SongSortOption.DEVICE_FAMILY_ORDER
                            TrackListView(
                                tracks = uiState.filteredTracks,
                                songSortOption = uiState.songSortOption,
                                viewStyle = currentSongsViewStyle,
                                showFormatBadge = showFormatBadgeInLibrary,
                                quickAction = uiState.allSongsQuickAction,
                                pinnedIds = uiState.pinnedIds,
                                likedTrackIds = uiState.likedTrackIds,
                                selectedTrackIds = selectedTrackIds,
                                searchQuery = uiState.searchQuery,
                                isDeviceFamilyOrder = isDeviceFamily,
                                pcIndexMap = uiState.pcIndexMap,
                                getTrackPcIndex = { track, map -> uiState.getTrackPcIndex(track, map) },
                                resolveArtists = uiState::resolvedArtistsFor,
                                onArtistClick = onGoToArtist,
                                onToggleSelectTrack = { id ->
                                    selectedTrackIds = if (selectedTrackIds.contains(id)) {
                                        selectedTrackIds - id
                                    } else {
                                        selectedTrackIds + id
                                    }
                                },
                                onTogglePin = onTogglePin,
                                onToggleLike = onToggleLikeTrack,
                                onAddToQueue = onAddToQueue,
                                onPlayNext = onPlayNext,
                                onAddToPlaylist = { trackForPlaylistDialog = it },
                                onMoreClick = {
                                    actionTrack = it
                                    actionTrackIsInPlaylist = false
                                },
                                onTrackClick = onTrackClick
                            )
                        }
                    }
                    LibraryFilterChip.PLAYLISTS -> {
                        PlaylistView(
                            playlists = uiState.filteredPlaylists,
                            playlistSortOption = uiState.playlistSortOption,
                            viewStyle = currentPlaylistsViewStyle,
                            searchQuery = uiState.searchQuery,
                            allTracks = uiState.tracks,
                            trackArtMap = trackArtMap,
                            pinnedIds = uiState.pinnedIds,
                            onTogglePin = onTogglePin,
                            onSelectPlaylist = onOpenPlaylist,
                            onDeletePlaylists = onDeletePlaylists,
                            onPlayPlaylist = { pl ->
                                val plTracks = uiState.tracks.filter { pl.trackIds.contains(it.id) }
                                if (plTracks.isNotEmpty()) {
                                    onTrackClick(plTracks.first(), plTracks)
                                }
                            }
                        )
                    }
                    LibraryFilterChip.ALBUMS -> {
                        AlbumGridView(
                            albums = uiState.filteredAlbums,
                            albumSortOption = uiState.albumSortOption,
                            viewStyle = currentAlbumsViewStyle,
                            searchQuery = uiState.searchQuery,
                            albumDurationMap = albumDurationMap,
                            pinnedIds = uiState.pinnedIds,
                            onTogglePin = onTogglePin,
                            onSelectAlbum = onOpenAlbum
                        )
                    }
                    LibraryFilterChip.ARTISTS -> {
                        ArtistListView(
                            artists = uiState.filteredArtists,
                            artistSortOption = uiState.artistSortOption,
                            viewStyle = currentArtistsViewStyle,
                            searchQuery = uiState.searchQuery,
                            artistDurationMap = artistDurationMap,
                            pinnedIds = uiState.pinnedIds,
                            onTogglePin = onTogglePin,
                            onSelectArtist = onOpenArtist
                        )
                    }
                }
            }
        }

        // Overlay for Playlist Detail (keeps main library composed underneath so scroll position is preserved)
        if (uiState.activePlaylist != null) {
            BackHandler {
                onOpenPlaylist(null)
            }
            Surface(
                modifier = Modifier.fillMaxSize().zIndex(2f),
                color = MaterialTheme.colorScheme.background
            ) {
                PlaylistDetailScreen(
                    playlist = uiState.activePlaylist,
                    tracks = uiState.activePlaylistTracks,
                    allLibraryTracks = uiState.tracks,
                    onBack = { onOpenPlaylist(null) },
                    onPlayTrack = onTrackClick,
                    onPlayAll = { tracks ->
                        if (tracks.isNotEmpty()) onTrackClick(tracks.first(), tracks)
                    },
                    onShuffleAll = { tracks ->
                        if (tracks.isNotEmpty()) {
                            val shuffled = tracks.shuffled()
                            onTrackClick(shuffled.first(), shuffled)
                        }
                    },
                    onAddTrackToPlaylist = { trackId ->
                        onAddTrackToPlaylist(uiState.activePlaylist.id, trackId)
                    },
                    onRemoveTrack = { trackId ->
                        onRemoveTrackFromPlaylist(uiState.activePlaylist.id, trackId)
                    },
                    onReorderTracks = { newIds ->
                        onReorderPlaylistTracks?.invoke(uiState.activePlaylist.id, newIds)
                    },
                    onDeletePlaylist = {
                        onDeletePlaylist(uiState.activePlaylist.id)
                    },
                    onClearPlaylist = {
                        onClearPlaylist(uiState.activePlaylist.id)
                    },
                    onUpdateCover = { uri ->
                        onUpdatePlaylistCover(uiState.activePlaylist.id, uri)
                    },
                    resolveArtists = uiState::resolvedArtistsFor,
                    onArtistClick = onGoToArtist,
                    onMoreClick = { track ->
                        actionTrack = track
                        actionTrackIsInPlaylist = true
                    }
                )
            }
        }

        // Overlay for Album Detail
        if (uiState.activeAlbum != null) {
            BackHandler {
                onOpenAlbum(null)
            }
            Surface(
                modifier = Modifier.fillMaxSize().zIndex(2f),
                color = MaterialTheme.colorScheme.background
            ) {
                AlbumDetailScreen(
                    album = uiState.activeAlbum,
                    tracks = uiState.activeAlbumTracks,
                    onBack = { onOpenAlbum(null) },
                    onPlayTrack = onTrackClick,
                    onPlayAll = { tracks ->
                        if (tracks.isNotEmpty()) onTrackClick(tracks.first(), tracks)
                    },
                    onShuffleAll = { tracks ->
                        if (tracks.isNotEmpty()) {
                            val shuffled = tracks.shuffled()
                            onTrackClick(shuffled.first(), shuffled)
                        }
                    },
                    artistSplitSnapshot = uiState.artistSplitSnapshot,
                    resolveArtists = uiState::resolvedArtistsFor,
                    onArtistClick = onGoToArtist,
                    onMoreClick = { track ->
                        actionTrack = track
                        actionTrackIsInPlaylist = false
                    }
                )
            }
        }

        // Overlay for Artist Detail
        if (uiState.activeArtist != null) {
            BackHandler {
                onOpenArtist(null)
            }
            Surface(
                modifier = Modifier.fillMaxSize().zIndex(2f),
                color = MaterialTheme.colorScheme.background
            ) {
                ArtistDetailScreen(
                    artist = uiState.activeArtist,
                    tracks = uiState.activeArtistTracks,
                    onBack = { onOpenArtist(null) },
                    onPlayTrack = onTrackClick,
                    onPlayAll = { tracks ->
                        if (tracks.isNotEmpty()) onTrackClick(tracks.first(), tracks)
                    },
                    onShuffleAll = { tracks ->
                        if (tracks.isNotEmpty()) {
                            val shuffled = tracks.shuffled()
                            onTrackClick(shuffled.first(), shuffled)
                        }
                    },
                    resolveArtists = uiState::resolvedArtistsFor,
                    onArtistClick = onGoToArtist,
                    onMoreClick = { track ->
                        actionTrack = track
                        actionTrackIsInPlaylist = false
                    }
                )
            }
        }

        val snackbarBottomPadding by animateDpAsState(
            targetValue = if (hasNowPlayingBar) 84.dp else 16.dp,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "SnackbarPadding"
        )

        // Themed Snackbar Host
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = snackbarBottomPadding)
                .padding(horizontal = 24.dp)
                .zIndex(4f)
        ) { data ->
            Surface(
                shape = PillShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = data.visuals.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    data.visuals.actionLabel?.let { actionLabel ->
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            onClick = { data.performAction() },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 24.dp)
                        ) {
                            Text(
                                text = actionLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDisplayStyleSheet) {
        when (currentSelectedChip) {
            LibraryFilterChip.ALL_SONGS -> {
                val previewTracks = remember(uiState.filteredTracks, uiState.tracks) {
                    val pool = uiState.filteredTracks.ifEmpty { uiState.tracks }
                    pool.filter {
                        it.artist.isNotBlank() && it.album.isNotBlank() && !it.artworkUri.isNullOrBlank()
                    }.take(2).ifEmpty { pool.take(2) }
                }
                LibraryDisplayStyleSheet(
                    currentStyle = currentSongsViewStyle,
                    previewTracks = previewTracks,
                    showFormatBadge = showFormatBadgeInLibrary,
                    onToggleShowFormatBadge = { enabled ->
                        preferencesRepository.setShowFormatBadgeInLibrary(enabled)
                    },
                    onSelectStyle = { style ->
                        preferencesRepository.setSongsViewStyle(style)
                    },
                    onDismiss = { showDisplayStyleSheet = false }
                )
            }
            LibraryFilterChip.ARTISTS -> {
                val previewArtists = remember(uiState.filteredArtists, artistDurationMap) {
                    uiState.filteredArtists.take(3).map { artist ->
                        val durMs = artistDurationMap[artist.name.trim().lowercase()] ?: 0L
                        CollectionPreviewItem(
                            title = artist.name,
                            subtitle = "${artist.albumCount} ${if (artist.albumCount == 1) "album" else "albums"}",
                            metaText = formatCollectionMeta(artist.trackCount, durMs),
                            artworkUri = artist.artworkUri,
                            isCircular = true
                        )
                    }
                }
                LibraryCollectionDisplayStyleSheet(
                    title = "Artists",
                    currentStyle = currentArtistsViewStyle,
                    previewItems = previewArtists,
                    fallbackIcon = PrismIcons.Default.Person,
                    onSelectStyle = { preferencesRepository.setArtistsViewStyle(it) },
                    onDismiss = { showDisplayStyleSheet = false }
                )
            }
            LibraryFilterChip.ALBUMS -> {
                val previewAlbums = remember(uiState.filteredAlbums, albumDurationMap) {
                    uiState.filteredAlbums.take(3).map { album ->
                        val durMs = albumDurationMap[album.title.trim().lowercase()] ?: 0L
                        CollectionPreviewItem(
                            title = album.title,
                            subtitle = album.artist,
                            metaText = formatCollectionMeta(album.trackCount, durMs),
                            artworkUri = album.artworkUri,
                            isCircular = false
                        )
                    }
                }
                LibraryCollectionDisplayStyleSheet(
                    title = "Albums",
                    currentStyle = currentAlbumsViewStyle,
                    previewItems = previewAlbums,
                    fallbackIcon = PrismIcons.Default.Album,
                    onSelectStyle = { preferencesRepository.setAlbumsViewStyle(it) },
                    onDismiss = { showDisplayStyleSheet = false }
                )
            }
            LibraryFilterChip.PLAYLISTS -> {
                val previewPlaylists = remember(uiState.filteredPlaylists, trackArtMap, trackDurationMap) {
                    uiState.filteredPlaylists.take(3).map { pl ->
                        val art = pl.customCoverUri?.takeUnless { it.startsWith("color:") }
                            ?: pl.trackIds.firstNotNullOfOrNull { trackArtMap[it] }
                        val durMs = pl.trackIds.sumOf { trackDurationMap[it] ?: 0L }
                        CollectionPreviewItem(
                            title = pl.name,
                            subtitle = if (pl.name.equals("Favorites", ignoreCase = true)) "Liked songs" else "Playlist",
                            metaText = formatCollectionMeta(pl.trackIds.size, durMs),
                            artworkUri = art,
                            isCircular = false
                        )
                    }
                }
                LibraryCollectionDisplayStyleSheet(
                    title = "Playlists",
                    currentStyle = currentPlaylistsViewStyle,
                    previewItems = previewPlaylists,
                    fallbackIcon = PrismIcons.AutoMirrored.QueueMusic,
                    onSelectStyle = { preferencesRepository.setPlaylistsViewStyle(it) },
                    onDismiss = { showDisplayStyleSheet = false }
                )
            }
        }
    }

    if (showSortSheet) {
        LibrarySortBottomSheet(
            selectedChip = currentSelectedChip,
            songSort = uiState.songSortOption,
            albumSort = uiState.albumSortOption,
            artistSort = uiState.artistSortOption,
            playlistSort = uiState.playlistSortOption,
            onSelectSongSort = { onSetSongSort(it) },
            onSelectAlbumSort = { onSetAlbumSort(it) },
            onSelectArtistSort = { onSetArtistSort(it) },
            onSelectPlaylistSort = { onSetPlaylistSort(it) },
            onDismiss = { showSortSheet = false }
        )
    }

    // Add Playlist Dialog (compact with artwork picker)
    if (showCreatePlaylistDialog) {
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }
        val createCoverPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent()
        ) { uri: Uri? ->
            if (uri != null) pendingPlaylistCoverUri = uri
        }
        AlertDialog(
            onDismissRequest = {
                showCreatePlaylistDialog = false
                pendingPlaylistCoverUri = null
                if (reopenAddToPlaylistAfterCreate) {
                    reopenAddToPlaylistAfterCreate = false
                    if (savedBatchAddToPlaylist) {
                        savedBatchAddToPlaylist = false
                        showBatchAddToPlaylistDialog = true
                    } else {
                        trackForPlaylistDialog = savedTrackForPlaylistDialog
                        savedTrackForPlaylistDialog = null
                    }
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(
                    text = "Create New Playlist",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable { createCoverPicker.launch("image/*") },
                        contentAlignment = Alignment.Center
                    ) {
                        if (pendingPlaylistCoverUri != null) {
                            AsyncImage(
                                model = pendingPlaylistCoverUri,
                                contentDescription = "Selected playlist cover",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(
                                imageVector = PrismIcons.Default.Add,
                                contentDescription = "Choose cover image",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        label = { Text("Playlist name") },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = newPlaylistName.trim()
                        if (trimmed.isNotEmpty()) {
                            pendingOpenPlaylistName = trimmed
                            pendingOpenPlaylistCoverUri = pendingPlaylistCoverUri
                            onCreatePlaylist(trimmed)
                            newPlaylistName = ""
                            pendingPlaylistCoverUri = null
                            showCreatePlaylistDialog = false
                        }
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showCreatePlaylistDialog = false
                        pendingPlaylistCoverUri = null
                        if (reopenAddToPlaylistAfterCreate) {
                            reopenAddToPlaylistAfterCreate = false
                            if (savedBatchAddToPlaylist) {
                                savedBatchAddToPlaylist = false
                                showBatchAddToPlaylistDialog = true
                            } else {
                                trackForPlaylistDialog = savedTrackForPlaylistDialog
                                savedTrackForPlaylistDialog = null
                            }
                        }
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // Add Track to Playlist Bottom Sheet
    trackForPlaylistDialog?.let { track ->
        val preselected = remember(uiState.playlists, track.id, createdPlaylistIdToPreselect) {
            val base = uiState.playlists.filter { track.id in it.trackIds }.map { it.id }.toSet()
            createdPlaylistIdToPreselect?.let { base + it } ?: base
        }
        AddToPlaylistBottomSheet(
            title = "Add to playlist",
            playlists = uiState.playlists,
            allTracks = uiState.tracks,
            preselectedPlaylistIds = preselected,
            onDismiss = {
                trackForPlaylistDialog = null
                createdPlaylistIdToPreselect = null
            },
            onConfirmPlaylists = { selected ->
                selected.forEach { pl ->
                    handleAddTrackToPlaylistWithUndo(pl.id, track.id)
                }
                createdPlaylistIdToPreselect = null
            },
            onCreateNewPlaylistClick = {
                savedTrackForPlaylistDialog = track
                savedBatchAddToPlaylist = false
                reopenAddToPlaylistAfterCreate = true
                trackForPlaylistDialog = null
                showCreatePlaylistDialog = true
            }
        )
    }

    actionTrack?.let { currTrack ->
        val snap = uiState.artistSplitSnapshot
        val hasManualOverride = snap.trackOverrides.containsKey(currTrack.id) ||
            snap.artistStringOverrides.containsKey(currTrack.artist.trim().lowercase())
        TrackActionsBottomSheet(
            track = currTrack,
            isInPlaylist = actionTrackIsInPlaylist,
            resolvedArtists = uiState.resolvedArtistsFor(currTrack),
            hasManualSplitOverride = hasManualOverride,
            onDismiss = { actionTrack = null },
            onPlayNow = { onPlayNow?.invoke(currTrack) ?: onTrackClick(currTrack, uiState.filteredTracks) },
            actionRows = prefs.trackActionRows,
            onPlayNext = { onPlayNext(currTrack) },
            onAddToQueue = { onAddToQueue(currTrack) },
            onAddToPlaylist = { trackForPlaylistDialog = currTrack },
            onRemoveFromPlaylist = if (actionTrackIsInPlaylist && uiState.activePlaylist != null) {
                { onRemoveTrackFromPlaylist(uiState.activePlaylist.id, currTrack.id) }
            } else null,
            onGoToQueue = onGoToQueue,
            onGoToAlbum = onGoToAlbum,
            onGoToArtist = onGoToArtist,
            onSaveArtistSplit = onSaveArtistSplit,
            onClearArtistSplit = onClearArtistSplit,
            visibleActionIds = prefs.trackActionsOrder,
            hiddenActionIds = prefs.trackActionsHidden
        )
    }

    if (showBatchAddToPlaylistDialog) {
        val selectedTracks = uiState.filteredTracks.filter { selectedTrackIds.contains(it.id) }
        val selectedIds = selectedTracks.map { it.id }
        val preselectedBatch = remember(createdPlaylistIdToPreselect) {
            createdPlaylistIdToPreselect?.let { setOf(it) } ?: emptySet()
        }
        AddToPlaylistBottomSheet(
            title = "Add ${selectedTracks.size} ${if (selectedTracks.size == 1) "song" else "songs"} to playlist",
            playlists = uiState.playlists,
            allTracks = uiState.tracks,
            preselectedPlaylistIds = preselectedBatch,
            onDismiss = {
                showBatchAddToPlaylistDialog = false
                createdPlaylistIdToPreselect = null
            },
            onConfirmPlaylists = { selected ->
                selected.forEach { pl ->
                    onAddTracksToPlaylist(pl.id, selectedIds)
                }
                if (selected.isNotEmpty()) {
                    val label = if (selected.size == 1) selected.first().name else "${selected.size} playlists"
                    val trackWord = if (selectedTracks.size == 1) "track" else "tracks"
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("Added ${selectedTracks.size} $trackWord to $label", duration = SnackbarDuration.Short)
                    }
                }
                createdPlaylistIdToPreselect = null
                selectedTrackIds = emptySet()
            },
            onCreateNewPlaylistClick = {
                savedBatchAddToPlaylist = true
                savedTrackForPlaylistDialog = null
                reopenAddToPlaylistAfterCreate = true
                showBatchAddToPlaylistDialog = false
                showCreatePlaylistDialog = true
            }
        )
    }
}

@Composable
private fun PlaylistCover(
    playlist: Playlist,
    tracks: List<Track>,
    modifier: Modifier = Modifier,
    trackArtMap: Map<String, String?>? = null
) {
    val context = LocalContext.current
    if (!playlist.customCoverUri.isNullOrBlank()) {
        if (playlist.customCoverUri.startsWith("color:")) {
            val hex = playlist.customCoverUri.removePrefix("color:")
            val color = try {
                androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(hex))
            } catch (_: Exception) {
                MaterialTheme.colorScheme.primaryContainer
            }
            Box(
                modifier = modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(color),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = PrismIcons.AutoMirrored.QueueMusic,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        } else {
            val customCoverRequest = remember(context, playlist.customCoverUri) {
                ImageRequest.Builder(context)
                    .data(playlist.customCoverUri)
                    .size(256)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = customCoverRequest,
                contentDescription = playlist.name,
                modifier = modifier.clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop
            )
        }
        return
    }

    val uniqueArtworks = remember(playlist.id, playlist.trackIds, tracks, trackArtMap) {
        val arts = mutableListOf<String>()
        if (trackArtMap != null) {
            for (id in playlist.trackIds) {
                val art = trackArtMap[id]
                if (!art.isNullOrBlank() && art !in arts) {
                    arts.add(art)
                    if (arts.size == 4) break
                }
            }
        } else {
            val trackMap = tracks.associateBy { it.id }
            for (id in playlist.trackIds) {
                val art = trackMap[id]?.artworkUri
                if (!art.isNullOrBlank() && art !in arts) {
                    arts.add(art)
                    if (arts.size == 4) break
                }
            }
        }
        arts
    }

    val tileRequests = remember(context, uniqueArtworks) {
        if (uniqueArtworks.size >= 2) {
            listOf(
                uniqueArtworks[0],
                uniqueArtworks[1],
                uniqueArtworks.getOrElse(2) { uniqueArtworks[0] },
                uniqueArtworks.getOrElse(3) { uniqueArtworks[1] }
            ).map { uri ->
                ImageRequest.Builder(context).data(uri).size(160).crossfade(true).build()
            }
        } else {
            emptyList()
        }
    }
    val singleRequest = remember(context, uniqueArtworks) {
        if (uniqueArtworks.size == 1) {
            ImageRequest.Builder(context).data(uniqueArtworks[0]).size(256).crossfade(true).build()
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        when {
            uniqueArtworks.size >= 2 && tileRequests.size == 4 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        AsyncImage(
                            model = tileRequests[0],
                            contentDescription = null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentScale = ContentScale.Crop
                        )
                        AsyncImage(
                            model = tileRequests[1],
                            contentDescription = null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        AsyncImage(
                            model = tileRequests[2],
                            contentDescription = null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentScale = ContentScale.Crop
                        )
                        AsyncImage(
                            model = tileRequests[3],
                            contentDescription = null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
            }
            uniqueArtworks.size == 1 && singleRequest != null -> {
                AsyncImage(
                    model = singleRequest,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
            else -> {
                Icon(
                    imageVector = PrismIcons.AutoMirrored.QueueMusic,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private suspend fun copyPlaylistImageToAppStorage(context: Context, uri: Uri, playlistId: String): String? =
    withContext(Dispatchers.IO) {
        try {
            val coversDir = File(context.filesDir, "playlist_covers")
            if (!coversDir.exists()) coversDir.mkdirs()
            val destFile = File(coversDir, "pl_${playlistId}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
            "file://${destFile.absolutePath}"
        } catch (e: Exception) {
            Log.e("PlaylistArt", "Failed to copy playlist image to internal storage: ${e.message}")
            null
        }
    }

private enum class PlaylistTrackSortOption(val label: String) {
    OLDEST_ADDED("Oldest Added"),
    NEWEST_ADDED("Newest Added"),
    TITLE_ASC("Title (A–Z)"),
    CUSTOM_ORDER("Custom Order")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistDetailScreen(
    playlist: Playlist,
    tracks: List<Track>,
    allLibraryTracks: List<Track> = emptyList(),
    onBack: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onPlayAll: (List<Track>) -> Unit,
    onShuffleAll: (List<Track>) -> Unit,
    onAddTrackToPlaylist: (String) -> Unit = {},
    onRemoveTrack: (String) -> Unit,
    onReorderTracks: (List<String>) -> Unit = {},
    onDeletePlaylist: () -> Unit,
    onClearPlaylist: () -> Unit = {},
    onUpdateCover: (String?) -> Unit = {},
    resolveArtists: (Track) -> List<String> = { ArtistNameParser.resolveTrackArtists(it) },
    onArtistClick: (String) -> Unit = {},
    onMoreClick: (Track) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showCoverOptionsDialog by remember { mutableStateOf(false) }
    var showAddSongsPanel by remember { mutableStateOf(false) }
    var addSongsQuery by remember { mutableStateOf("") }
    var addSongsFilter by remember { mutableStateOf("ALL") } // "ALL" or "RECENT"
    var sessionAddedIds by remember(playlist.id) { mutableStateOf(emptySet<String>()) }
    var sessionRemovedIds by remember(playlist.id) { mutableStateOf(emptySet<String>()) }
    var optimisticRemovedIds by remember(playlist.id) { mutableStateOf(emptySet<String>()) }
    var trackSortOption by remember(playlist.id) { mutableStateOf(PlaylistTrackSortOption.OLDEST_ADDED) }
    var showSortMenu by remember { mutableStateOf(false) }
    var isReorderMode by remember(playlist.id) { mutableStateOf(false) }
    var reorderableTracks by remember(playlist.id, tracks) { mutableStateOf(tracks) }

    val existingTrackIds = remember(tracks, playlist.trackIds, sessionAddedIds, optimisticRemovedIds) {
        (tracks.map { it.id }.toSet() + playlist.trackIds + sessionAddedIds) - optimisticRemovedIds
    }
    val hasSessionChanges = sessionAddedIds.isNotEmpty() || sessionRemovedIds.isNotEmpty()
    val displayedTracks = remember(tracks, trackSortOption, isReorderMode, reorderableTracks) {
        if (isReorderMode) {
            reorderableTracks
        } else {
            when (trackSortOption) {
                PlaylistTrackSortOption.OLDEST_ADDED,
                PlaylistTrackSortOption.CUSTOM_ORDER -> tracks
                PlaylistTrackSortOption.NEWEST_ADDED -> tracks.asReversed()
                PlaylistTrackSortOption.TITLE_ASC -> tracks.sortedBy { it.title.lowercase() }
            }
        }
    }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val localPath = copyPlaylistImageToAppStorage(context, uri, playlist.id)
                if (localPath != null) {
                    onUpdateCover(localPath)
                }
            }
        }
    }
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        if (!isReorderMode) return@rememberReorderableLazyListState
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        val fromIdx = reorderableTracks.indexOfFirst { it.id == fromKey }
        val toIdx = reorderableTracks.indexOfFirst { it.id == toKey }
        if (fromIdx != -1 && toIdx != -1 && fromIdx != toIdx) {
            reorderableTracks = reorderableTracks.toMutableList().apply {
                add(toIdx, removeAt(fromIdx))
            }
        }
    }

    val playlistHeaderContent: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top Actions Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onBack) {
                    Icon(PrismIcons.AutoMirrored.ArrowBack, contentDescription = "Back")
                }
                if (playlist.id != "favorites") {
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(PrismIcons.Default.Delete, contentDescription = "Delete Playlist", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            // Playlist Header with Cover + Info + Play All / Shuffle side-by-side
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(130.dp)) {
                    PlaylistCover(
                        playlist = playlist,
                        tracks = tracks,
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .size(32.dp)
                            .clickable {
                                showCoverOptionsDialog = true
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = PrismIcons.Default.Edit,
                                contentDescription = "Edit Cover",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                Spacer(Modifier.width(16.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(130.dp)
                ) {
                    Text(
                        text = playlist.name,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(bottom = 28.dp)
                            .basicMarquee(iterations = Int.MAX_VALUE)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomStart),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (tracks.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(enabled = tracks.isNotEmpty()) { onPlayAll(displayedTracks) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    PrismIcons.Default.PlayArrow,
                                    contentDescription = "Play all",
                                    tint = if (tracks.isNotEmpty()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(enabled = tracks.isNotEmpty()) { onShuffleAll(displayedTracks) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    PrismIcons.Default.Shuffle,
                                    contentDescription = "Shuffle all",
                                    tint = if (tracks.isNotEmpty()) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        if (allLibraryTracks.isNotEmpty()) {
                            val addIconRotation by animateFloatAsState(
                                targetValue = if (showAddSongsPanel) 45f else 0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                label = "AddSongsRotation"
                            )
                            val addContainerColor by animateColorAsState(
                                targetValue = if (showAddSongsPanel) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.secondaryContainer
                                },
                                label = "AddSongsContainerColor"
                            )
                            Surface(
                                shape = CircleShape,
                                color = addContainerColor,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        if (!showAddSongsPanel) {
                                            sessionAddedIds = emptySet()
                                            sessionRemovedIds = emptySet()
                                            optimisticRemovedIds = emptySet()
                                            isReorderMode = false
                                        }
                                        showAddSongsPanel = !showAddSongsPanel
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        PrismIcons.Default.Add,
                                        contentDescription = if (showAddSongsPanel) "Close add songs" else "Add songs",
                                        tint = if (showAddSongsPanel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .graphicsLayer { rotationZ = addIconRotation }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (!showAddSongsPanel && tracks.isNotEmpty()) {
                val totalMs = remember(tracks) { tracks.sumOf { it.durationMs } }
                val songWord = if (tracks.size == 1) "song" else "songs"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${tracks.size} $songWord • ${formatTotalDuration(totalMs)}",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isReorderMode) {
                        Button(
                            onClick = {
                                onReorderTracks(reorderableTracks.map { it.id })
                                trackSortOption = PlaylistTrackSortOption.CUSTOM_ORDER
                                isReorderMode = false
                            },
                            shape = PillShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("Done", style = MaterialTheme.typography.labelMedium)
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .clip(PillShape)
                                    .clickable { showSortMenu = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = PrismIcons.AutoMirrored.Sort,
                                        contentDescription = "Sort playlist",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = trackSortOption.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                            if (trackSortOption == PlaylistTrackSortOption.CUSTOM_ORDER) {
                                IconButton(
                                    onClick = {
                                        reorderableTracks = tracks
                                        isReorderMode = true
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = PrismIcons.Default.Edit,
                                        contentDescription = "Reorder songs",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (tracks.isEmpty() && !showAddSongsPanel) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No tracks in this playlist yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showAddSongsPanel) {
        val candidateTracks = remember(allLibraryTracks, addSongsQuery, addSongsFilter) {
            val base = if (addSongsFilter == "RECENT") {
                allLibraryTracks.sortedByDescending { it.dateAdded }
            } else {
                allLibraryTracks
            }
            val q = addSongsQuery.trim()
            if (q.isEmpty()) base else base.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.artist.contains(q, ignoreCase = true) ||
                    it.album.contains(q, ignoreCase = true)
            }
        }
        val addSongsListState = rememberLazyListState()
        LaunchedEffect(addSongsQuery, addSongsFilter) {
            // Jump straight to the Add Songs header (index 1) when filtering/searching if already scrolled down
            if (addSongsListState.firstVisibleItemIndex > 1) {
                addSongsListState.scrollToItem(1)
            }
        }
        // Single unified LazyColumn: playlist header scrolls smoothly away at top,
        // and scrolling continues seamlessly through all candidate songs.
        LazyColumn(
            state = addSongsListState,
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp)
        ) {
            item(key = "playlist_header") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                ) {
                    playlistHeaderContent()
                }
            }
            item(key = "add_songs_header") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 2.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Add songs",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(
                                    onClick = { showClearConfirm = true },
                                    enabled = hasSessionChanges
                                ) {
                                    Icon(
                                        imageVector = PrismIcons.Default.Refresh,
                                        contentDescription = "Revert session changes",
                                        tint = if (hasSessionChanges) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                    )
                                }
                                Button(
                                    onClick = {
                                        showAddSongsPanel = false
                                        addSongsQuery = ""
                                        sessionAddedIds = emptySet()
                                        sessionRemovedIds = emptySet()
                                        optimisticRemovedIds = emptySet()
                                    },
                                    shape = PillShape,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                                ) {
                                    Text("Done")
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        OutlinedTextField(
                            value = addSongsQuery,
                            onValueChange = { addSongsQuery = it },
                            placeholder = { Text("Search library songs...") },
                            leadingIcon = {
                                Icon(PrismIcons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            trailingIcon = if (addSongsQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { addSongsQuery = "" }) {
                                        Icon(PrismIcons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                                    }
                                }
                            } else null,
                            shape = PillShape,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(Modifier.height(8.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = addSongsFilter == "ALL",
                                onClick = { addSongsFilter = "ALL" },
                                label = { Text("All Songs") },
                                shape = PillShape
                            )
                            FilterChip(
                                selected = addSongsFilter == "RECENT",
                                onClick = { addSongsFilter = "RECENT" },
                                label = { Text("Recent") },
                                shape = PillShape
                            )
                        }
                    }
                }
            }
            if (candidateTracks.isEmpty()) {
                item(key = "add_songs_empty") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 2.dp
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No matching songs found.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(candidateTracks.size, key = { idx -> "add_${candidateTracks[idx].id}" }) { idx ->
                    val candidate = candidateTracks[idx]
                    val isLast = idx == candidateTracks.lastIndex
                    val isAdded = existingTrackIds.contains(candidate.id)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        shape = if (isLast) RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp) else RoundedCornerShape(0.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 2.dp
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 3.dp,
                                    bottom = if (isLast) 16.dp else 3.dp
                                )
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                    ) {
                                        AsyncImage(
                                            model = candidate.artworkUri,
                                            contentDescription = null,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = candidate.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = candidate.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isAdded) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        },
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                if (isAdded) {
                                                    if (candidate.id in sessionAddedIds) {
                                                        sessionAddedIds = sessionAddedIds - candidate.id
                                                    } else {
                                                        sessionRemovedIds = sessionRemovedIds + candidate.id
                                                    }
                                                    optimisticRemovedIds = optimisticRemovedIds + candidate.id
                                                    onRemoveTrack(candidate.id)
                                                } else {
                                                    if (candidate.id in sessionRemovedIds) {
                                                        sessionRemovedIds = sessionRemovedIds - candidate.id
                                                    } else {
                                                        sessionAddedIds = sessionAddedIds + candidate.id
                                                    }
                                                    optimisticRemovedIds = optimisticRemovedIds - candidate.id
                                                    onAddTrackToPlaylist(candidate.id)
                                                }
                                            }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (isAdded) PrismIcons.Default.Check else PrismIcons.Default.Add,
                                                contentDescription = if (isAdded) "Added" else "Add to playlist",
                                                tint = if (isAdded) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                },
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        Box(modifier = modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    playlistHeaderContent()
                }
                items(displayedTracks, key = { it.id }) { track ->
                    if (isReorderMode) {
                        ReorderableItem(reorderableState, key = track.id) { isDragging ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = if (isDragging) {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                tonalElevation = if (isDragging) 6.dp else 0.dp
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 4.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        modifier = Modifier.draggableHandle(),
                                        onClick = {}
                                    ) {
                                        Icon(
                                            imageVector = PrismIcons.Default.DragHandle,
                                            contentDescription = "Drag to reorder",
                                            tint = if (isDragging) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                            },
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                    ) {
                                        AsyncImage(
                                            model = track.artworkUri,
                                            contentDescription = null,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = track.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlayTrack(track, displayedTracks) },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    AsyncImage(
                                        model = track.artworkUri,
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val rowArtists = remember(track, resolveArtists) { resolveArtists(track) }
                                    ClickableArtistLinks(
                                        artists = rowArtists,
                                        fallbackText = track.artist,
                                        onArtistClick = onArtistClick,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onMoreClick(track) }) {
                                    Icon(PrismIcons.Default.MoreVert, contentDescription = "More Options", modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { onRemoveTrack(track.id) }) {
                                    Icon(PrismIcons.Default.Close, contentDescription = "Remove", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            FastScrollbar(
                state = listState,
                itemCount = tracks.size + 1,
                sectionLabel = { index ->
                    if (index == 0) null else getSectionHeader(tracks.getOrNull(index - 1)?.title)
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(bottom = 120.dp)
            )
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(
                    text = "Revert Session Changes",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Text(
                    text = "Revert all changes from this session?",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        sessionAddedIds.forEach { id -> onRemoveTrack(id) }
                        sessionRemovedIds.forEach { id -> onAddTrackToPlaylist(id) }
                        optimisticRemovedIds = (optimisticRemovedIds + sessionAddedIds) - sessionRemovedIds
                        sessionAddedIds = emptySet()
                        sessionRemovedIds = emptySet()
                        showClearConfirm = false
                    }
                ) {
                    Text("Revert", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showSortMenu) {
        ModalBottomSheet(
            onDismissRequest = { showSortMenu = false }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Sort by",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = { showSortMenu = false },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = PrismIcons.Default.Close,
                            contentDescription = "Close sort options"
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SortGridTile(
                        label = PlaylistTrackSortOption.OLDEST_ADDED.label,
                        isSelected = trackSortOption == PlaylistTrackSortOption.OLDEST_ADDED,
                        directionLabel = "↑ Oldest",
                        modifier = Modifier.weight(1f),
                        onClick = { trackSortOption = PlaylistTrackSortOption.OLDEST_ADDED }
                    )
                    SortGridTile(
                        label = PlaylistTrackSortOption.NEWEST_ADDED.label,
                        isSelected = trackSortOption == PlaylistTrackSortOption.NEWEST_ADDED,
                        directionLabel = "↓ Newest",
                        modifier = Modifier.weight(1f),
                        onClick = { trackSortOption = PlaylistTrackSortOption.NEWEST_ADDED }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SortGridTile(
                        label = PlaylistTrackSortOption.TITLE_ASC.label,
                        isSelected = trackSortOption == PlaylistTrackSortOption.TITLE_ASC,
                        directionLabel = "↑ A–Z",
                        modifier = Modifier.weight(1f),
                        onClick = { trackSortOption = PlaylistTrackSortOption.TITLE_ASC }
                    )
                    SortGridTile(
                        label = PlaylistTrackSortOption.CUSTOM_ORDER.label,
                        isSelected = trackSortOption == PlaylistTrackSortOption.CUSTOM_ORDER,
                        directionLabel = "Drag to reorder",
                        modifier = Modifier.weight(1f),
                        onClick = { trackSortOption = PlaylistTrackSortOption.CUSTOM_ORDER }
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(
                    text = "Delete Playlist",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = { Text("Are you sure you want to delete '${playlist.name}'?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeletePlaylist()
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showCoverOptionsDialog) {
        val themeColorHex = String.format("#%06X", (0xFFFFFF and MaterialTheme.colorScheme.primaryContainer.toArgb()))
        AlertDialog(
            onDismissRequest = { showCoverOptionsDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(
                    text = "Playlist Artwork",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Choose how to display artwork for this playlist:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(4.dp))

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showCoverOptionsDialog = false
                                imagePickerLauncher.launch("image/*")
                            }
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(PrismIcons.Default.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Text("Upload custom image", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showCoverOptionsDialog = false
                                onUpdateCover("color:$themeColorHex")
                            }
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(PrismIcons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Spacer(Modifier.width(12.dp))
                            Text("Use theme color", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        }
                    }

                    if (!playlist.customCoverUri.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showCoverOptionsDialog = false
                                    onUpdateCover(null)
                                }
                        ) {
                            Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(PrismIcons.Default.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Text("Reset to default collage", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showCoverOptionsDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AddToPlaylistDialog(
    track: Track,
    playlists: List<Playlist>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (Playlist) -> Unit,
    onCreateNewPlaylist: (String) -> Unit
) {
    var isCreatingNew by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
        title = { Text("Add to Playlist") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "${track.title} • ${track.artist}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(12.dp))

                if (isCreatingNew) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("New Playlist Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LazyColumn(modifier = Modifier.height(200.dp)) {
                        items(playlists) { pl ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectPlaylist(pl) }
                                    .padding(vertical = 4.dp),
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(PrismIcons.AutoMirrored.PlaylistAdd, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(text = pl.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isCreatingNew) {
                TextButton(
                    onClick = {
                        if (newName.isNotBlank()) {
                            onCreateNewPlaylist(newName.trim())
                            isCreatingNew = false
                            newName = ""
                        }
                    }
                ) {
                    Text("Create & Add")
                }
            } else {
                TextButton(onClick = { isCreatingNew = true }) {
                    Text("New Playlist")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackListView(
    tracks: List<Track>,
    songSortOption: SongSortOption = SongSortOption.TITLE_ASC,
    viewStyle: SongsViewStyle = SongsViewStyle.COMFORTABLE_LIST,
    showFormatBadge: Boolean = true,
    quickAction: AllSongsQuickAction = AllSongsQuickAction.FAVORITE,
    pinnedIds: Set<String>,
    likedTrackIds: Set<String> = emptySet(),
    selectedTrackIds: Set<String> = emptySet(),
    searchQuery: String = "",
    isDeviceFamilyOrder: Boolean = false,
    pcIndexMap: Map<String, Int> = emptyMap(),
    getTrackPcIndex: ((Track, Map<String, Int>) -> Int?)? = null,
    resolveArtists: (Track) -> List<String> = { ArtistNameParser.resolveTrackArtists(it) },
    onArtistClick: (String) -> Unit = {},
    onToggleSelectTrack: (String) -> Unit = {},
    onTogglePin: (String) -> Unit,
    onToggleLike: (String) -> Unit = {},
    onAddToQueue: (Track) -> Unit = {},
    onPlayNext: (Track) -> Unit = {},
    onAddToPlaylist: (Track) -> Unit = {},
    onMoreClick: (Track) -> Unit = {},
    onTrackClick: (Track, List<Track>) -> Unit
) {
    val sortedTracks = remember(tracks, pinnedIds) {
        tracks.sortedByDescending { pinnedIds.contains(it.id) }
    }
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val quickActionScope = rememberCoroutineScope()
    val quickActionFeedback = remember(quickActionScope) {
        QuickActionFeedbackTracker(quickActionScope)
    }

    LaunchedEffect(quickAction) {
        quickActionFeedback.clear()
    }

    LaunchedEffect(searchQuery) {
        listState.scrollToItem(0)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(
                when (viewStyle) {
                    SongsViewStyle.COMPACT_LIST -> 6.dp
                    SongsViewStyle.EDITORIAL_CARD -> 10.dp
                    else -> 8.dp
                }
            )
        ) {
            items(sortedTracks, key = { it.id }) { track ->
                val isPinned = pinnedIds.contains(track.id)
                val isLiked = likedTrackIds.contains(track.id)
                val isSelected = selectedTrackIds.contains(track.id)
                val isMultiSelectMode = selectedTrackIds.isNotEmpty()
                val isEditorial = viewStyle == SongsViewStyle.EDITORIAL_CARD
                val isCompact = viewStyle == SongsViewStyle.COMPACT_LIST
                val artSize = when (viewStyle) {
                    SongsViewStyle.COMPACT_LIST -> 44.dp
                    SongsViewStyle.EDITORIAL_CARD -> 84.dp
                    else -> 52.dp
                }
                val rowPadding = when (viewStyle) {
                    SongsViewStyle.COMPACT_LIST -> 6.dp
                    SongsViewStyle.EDITORIAL_CARD -> 10.dp
                    else -> 8.dp
                }

                if (isEditorial) {
                    EditorialSongCard(
                        track = track,
                        showFormatBadge = showFormatBadge,
                        quickAction = quickAction,
                        isLiked = isLiked,
                        onPlayNext = {
                            dispatchAllSongsQuickAction(
                                action = quickAction,
                                track = track,
                                onToggleLike = onToggleLike,
                                onAddToQueue = onAddToQueue,
                                onPlayNext = onPlayNext
                            )
                        },
                        onMoreClick = { onMoreClick(track) },
                        onClick = {
                            if (isMultiSelectMode) {
                                onToggleSelectTrack(track.id)
                            } else {
                                onTrackClick(track, tracks)
                            }
                        },
                        isSelected = isSelected,
                        isPlaying = false,
                        onLongClick = { onToggleSelectTrack(track.id) }
                    )
                } else {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .then(
                            if (isSelected) {
                                Modifier.border(
                                    width = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = MaterialTheme.shapes.medium
                                )
                            } else Modifier
                        )
                        .combinedClickable(
                            onClick = {
                                if (isMultiSelectMode) {
                                    onToggleSelectTrack(track.id)
                                } else {
                                    onTrackClick(track, tracks)
                                }
                            },
                            onLongClick = {
                                onToggleSelectTrack(track.id)
                            }
                        ),
                    shape = MaterialTheme.shapes.medium,
                    color = when {
                        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        isPinned -> MaterialTheme.colorScheme.surfaceContainerHigh
                        else -> MaterialTheme.colorScheme.surfaceContainer
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(rowPadding),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(artSize)
                                .clip(RoundedCornerShape(if (isEditorial) 12.dp else 8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            AsyncImage(
                                model = track.artworkUri,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }

                        Spacer(Modifier.width(if (isEditorial) 14.dp else 12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = if (isEditorial) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isEditorial) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = if (isEditorial) 2 else 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val rowArtists = remember(track, resolveArtists) { resolveArtists(track) }
                                ClickableArtistLinks(
                                    artists = rowArtists,
                                    fallbackText = track.artist,
                                    onArtistClick = onArtistClick,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            if (isEditorial) {
                                if (track.album.isNotBlank()) {
                                    Text(
                                        text = track.album,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (showFormatBadge) {
                                        val fmt = track.format.ifBlank { "AUDIO" }.uppercase()
                                        Surface(
                                            shape = PillShape,
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = fmt,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable { onTrackClick(track, tracks) }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = PrismIcons.Default.PlayArrow,
                                                contentDescription = "Play",
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable { onAddToQueue(track) }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = PrismIcons.AutoMirrored.QueueMusic,
                                                contentDescription = "Add to queue",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Configurable Trailing Quick Action (Favorite, Add to Queue, or Play Next)
                        val isQueueQuickAction =
                            quickAction == AllSongsQuickAction.ADD_TO_QUEUE ||
                                quickAction == AllSongsQuickAction.PLAY_NEXT
                        val isActionConfirmed = isQueueQuickAction && quickActionFeedback.isConfirmed(track.id)

                        IconButton(
                            onClick = {
                                dispatchAllSongsQuickAction(
                                    action = quickAction,
                                    track = track,
                                    onToggleLike = onToggleLike,
                                    onAddToQueue = onAddToQueue,
                                    onPlayNext = onPlayNext
                                )
                                if (isQueueQuickAction) {
                                    quickActionFeedback.trigger(track.id)
                                }
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            when (quickAction) {
                                AllSongsQuickAction.FAVORITE -> Icon(
                                    imageVector = if (isLiked) PrismIcons.Default.Favorite else PrismIcons.Default.FavoriteBorder,
                                    contentDescription = "Like",
                                    tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                AllSongsQuickAction.ADD_TO_QUEUE,
                                AllSongsQuickAction.PLAY_NEXT -> {
                                    AnimatedContent(
                                        targetState = isActionConfirmed,
                                        transitionSpec = {
                                            (fadeIn(tween(150)) + scaleIn(initialScale = 0.75f, animationSpec = tween(150)))
                                                .togetherWith(fadeOut(tween(120)) + scaleOut(targetScale = 0.75f, animationSpec = tween(120)))
                                        },
                                        label = "QuickActionCheckmark"
                                    ) { confirmed ->
                                        if (confirmed) {
                                            Icon(
                                                imageVector = PrismIcons.Default.Check,
                                                contentDescription = if (quickAction == AllSongsQuickAction.ADD_TO_QUEUE) {
                                                    "Added to Queue"
                                                } else {
                                                    "Playing Next"
                                                },
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        } else if (quickAction == AllSongsQuickAction.ADD_TO_QUEUE) {
                                            Icon(
                                                imageVector = PrismIcons.AutoMirrored.QueueMusic,
                                                contentDescription = "Add to Queue",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = PrismIcons.AutoMirrored.PlaylistPlay,
                                                contentDescription = "Play Next",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // More Options Button
                        IconButton(
                            onClick = { onMoreClick(track) },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = PrismIcons.Default.MoreVert,
                                contentDescription = "More options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                }
            }
        }

        val showScrollBubble = isTrackScrollBubbleEnabled(songSortOption)
        FastScrollbar(
            state = listState,
            itemCount = sortedTracks.size,
            sectionLabel = if (showScrollBubble) {
                { index -> getTrackScrollBubbleLabel(sortedTracks.getOrNull(index), songSortOption) }
            } else null,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, bottom = 120.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackGridView(
    tracks: List<Track>,
    songSortOption: SongSortOption = SongSortOption.TITLE_ASC,
    pinnedIds: Set<String>,
    selectedTrackIds: Set<String> = emptySet(),
    searchQuery: String = "",
    resolveArtists: (Track) -> List<String> = { ArtistNameParser.resolveTrackArtists(it) },
    onArtistClick: (String) -> Unit = {},
    onToggleSelectTrack: (String) -> Unit = {},
    onTogglePin: (String) -> Unit,
    onMoreClick: (Track) -> Unit = {},
    onTrackClick: (Track, List<Track>) -> Unit
) {
    val sortedTracks = remember(tracks, pinnedIds) {
        tracks.sortedByDescending { pinnedIds.contains(it.id) }
    }
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }

    LaunchedEffect(searchQuery) {
        gridState.scrollToItem(0)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(sortedTracks, key = { it.id }) { track ->
                val isPinned = pinnedIds.contains(track.id)
                val isSelected = selectedTrackIds.contains(track.id)
                val isMultiSelectMode = selectedTrackIds.isNotEmpty()

                ElevatedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .then(
                            if (isSelected) {
                                Modifier.border(
                                    width = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = MaterialTheme.shapes.large
                                )
                            } else Modifier
                        )
                        .combinedClickable(
                            onClick = {
                                if (isMultiSelectMode) {
                                    onToggleSelectTrack(track.id)
                                } else {
                                    onTrackClick(track, tracks)
                                }
                            },
                            onLongClick = {
                                onToggleSelectTrack(track.id)
                            }
                        ),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = when {
                            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            isPinned -> MaterialTheme.colorScheme.surfaceContainerHigh
                            else -> MaterialTheme.colorScheme.surfaceContainer
                        }
                    )
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            AsyncImage(
                                model = track.artworkUri,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            IconButton(
                                onClick = { onTogglePin(track.id) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(28.dp)
                                    .zIndex(1f)
                            ) {
                                Icon(
                                    imageVector = if (isPinned) PrismIcons.Filled.PushPin else PrismIcons.Outlined.PushPin,
                                    contentDescription = null,
                                    tint = if (isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val rowArtists = remember(track, resolveArtists) { resolveArtists(track) }
                                ClickableArtistLinks(
                                    artists = rowArtists,
                                    fallbackText = track.artist,
                                    onArtistClick = onArtistClick,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onMoreClick(track) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = PrismIcons.Default.MoreVert,
                                    contentDescription = "More options",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        val showScrollBubble = isTrackScrollBubbleEnabled(songSortOption)
        FastScrollbar(
            state = gridState,
            itemCount = sortedTracks.size,
            sectionLabel = if (showScrollBubble) {
                { index -> getTrackScrollBubbleLabel(sortedTracks.getOrNull(index), songSortOption) }
            } else null,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, bottom = 120.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistView(
    playlists: List<Playlist>,
    playlistSortOption: PlaylistSortOption = PlaylistSortOption.NAME_ASC,
    viewStyle: CollectionViewStyle = CollectionViewStyle.GRID_2COL,
    searchQuery: String = "",
    allTracks: List<Track>,
    trackArtMap: Map<String, String?>,
    pinnedIds: Set<String>,
    onTogglePin: (String) -> Unit,
    onSelectPlaylist: (Playlist) -> Unit = {},
    onDeletePlaylists: (Set<String>) -> Unit = {},
    onPlayPlaylist: (Playlist) -> Unit = {}
) {
    var selectedPlaylistIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteSelectedPlaylistsConfirm by remember { mutableStateOf(false) }
    val selectablePlaylists = remember(playlists) {
        playlists.filterNot { it.name.equals("Favorites", ignoreCase = true) }
    }
    val isMultiSelectMode = selectedPlaylistIds.isNotEmpty()

    BackHandler(enabled = isMultiSelectMode) {
        selectedPlaylistIds = emptySet()
    }

    if (showDeleteSelectedPlaylistsConfirm) {
        val count = selectedPlaylistIds.size
        val plWord = if (count == 1) "playlist" else "playlists"
        AlertDialog(
            onDismissRequest = { showDeleteSelectedPlaylistsConfirm = false },
            title = {
                Text(
                    text = "Delete $count $plWord?",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = { Text("This action cannot be undone. Songs in your library will not be deleted.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeletePlaylists(selectedPlaylistIds)
                        selectedPlaylistIds = emptySet()
                        showDeleteSelectedPlaylistsConfirm = false
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSelectedPlaylistsConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val isGrid = viewStyle == CollectionViewStyle.GRID_2COL || viewStyle == CollectionViewStyle.GRID_3COL
    val gridColumns = if (viewStyle == CollectionViewStyle.GRID_3COL) 3 else 2
    val isCompact = viewStyle == CollectionViewStyle.COMPACT_LIST

    Column(modifier = Modifier.fillMaxSize()) {
        if (isMultiSelectMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${selectedPlaylistIds.size} selected",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(
                        onClick = {
                            selectedPlaylistIds = selectablePlaylists.map { it.id }.toSet()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("Select all", style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(
                        onClick = { showDeleteSelectedPlaylistsConfirm = true },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = PrismIcons.Default.Delete,
                            contentDescription = "Delete selected playlists",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    IconButton(
                        onClick = { selectedPlaylistIds = emptySet() },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = PrismIcons.Default.Close,
                            contentDescription = "Close selection",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (isGrid) {
            val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
            LaunchedEffect(searchQuery) {
                gridState.scrollToItem(0)
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(gridColumns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (gridColumns == 3) 10.dp else 14.dp),
                    verticalArrangement = Arrangement.spacedBy(if (gridColumns == 3) 10.dp else 14.dp)
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        val isFavorites = playlist.name.equals("Favorites", ignoreCase = true)
                        val isSelected = selectedPlaylistIds.contains(playlist.id)
                        ElevatedCard(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.elevatedCardColors(
                                containerColor = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.large)
                                .then(
                                    if (isSelected) {
                                        Modifier.border(
                                            width = 2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = MaterialTheme.shapes.large
                                        )
                                    } else Modifier
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (isMultiSelectMode) {
                                            if (!isFavorites) {
                                                selectedPlaylistIds = if (isSelected) {
                                                    selectedPlaylistIds - playlist.id
                                                } else {
                                                    selectedPlaylistIds + playlist.id
                                                }
                                            }
                                        } else {
                                            onSelectPlaylist(playlist)
                                        }
                                    },
                                    onLongClick = {
                                        if (!isFavorites) {
                                            selectedPlaylistIds = if (isSelected) {
                                                selectedPlaylistIds - playlist.id
                                            } else {
                                                selectedPlaylistIds + playlist.id
                                            }
                                        }
                                    }
                                )
                        ) {
                            Column(modifier = Modifier.padding(if (gridColumns == 3) 8.dp else 10.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(if (gridColumns == 3) 96.dp else 130.dp)
                                ) {
                                    PlaylistCover(
                                        playlist = playlist,
                                        tracks = allTracks,
                                        trackArtMap = trackArtMap,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = playlist.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${playlist.trackIds.size} songs",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { onPlayPlaylist(playlist) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = PrismIcons.Default.PlayArrow,
                                            contentDescription = "Play Playlist",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val showScrollBubble = isPlaylistScrollBubbleEnabled(playlistSortOption)
                FastScrollbar(
                    state = gridState,
                    itemCount = playlists.size,
                    sectionLabel = if (showScrollBubble) {
                        { index -> getPlaylistScrollBubbleLabel(playlists.getOrNull(index), playlistSortOption) }
                    } else null,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, bottom = 120.dp)
                )
            }
        } else {
            val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
            LaunchedEffect(searchQuery) {
                listState.scrollToItem(0)
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(playlists, key = { it.id }) { playlist ->
                        val isFavorites = playlist.name.equals("Favorites", ignoreCase = true)
                        val isSelected = selectedPlaylistIds.contains(playlist.id)
                        if (viewStyle == CollectionViewStyle.EDITORIAL_CARD && !isSelected) {
                            val coverUri = playlist.customCoverUri?.takeUnless { it.startsWith("color:") }
                                ?: playlist.trackIds.firstNotNullOfOrNull { trackArtMap[it] }
                            val totalDurMs = remember(playlist.trackIds, allTracks) {
                                val idSet = playlist.trackIds.toSet()
                                allTracks.sumOf { if (it.id in idSet) it.durationMs else 0L }
                            }
                            EditorialCollectionCard(
                                title = playlist.name,
                                subtitle = if (isFavorites) "Liked songs" else "Playlist",
                                metaText = formatCollectionMeta(playlist.trackIds.size, totalDurMs),
                                artworkUri = coverUri,
                                isCircular = false,
                                fallbackIcon = PrismIcons.AutoMirrored.QueueMusic,
                                onClick = {
                                    if (isMultiSelectMode) {
                                        if (!isFavorites) {
                                            selectedPlaylistIds = selectedPlaylistIds + playlist.id
                                        }
                                    } else {
                                        onSelectPlaylist(playlist)
                                    }
                                },
                                onLongClick = {
                                    if (!isFavorites) {
                                        selectedPlaylistIds = selectedPlaylistIds + playlist.id
                                    }
                                }
                            )
                        } else {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .then(
                                    if (isSelected) {
                                        Modifier.border(
                                            width = 2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = MaterialTheme.shapes.medium
                                        )
                                    } else Modifier
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (isMultiSelectMode) {
                                            if (!isFavorites) {
                                                selectedPlaylistIds = if (isSelected) {
                                                    selectedPlaylistIds - playlist.id
                                                } else {
                                                    selectedPlaylistIds + playlist.id
                                                }
                                            }
                                        } else {
                                            onSelectPlaylist(playlist)
                                        }
                                    },
                                    onLongClick = {
                                        if (!isFavorites) {
                                            selectedPlaylistIds = if (isSelected) {
                                                selectedPlaylistIds - playlist.id
                                            } else {
                                                selectedPlaylistIds + playlist.id
                                            }
                                        }
                                    }
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(if (isCompact) 6.dp else 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.size(if (isCompact) 42.dp else 50.dp)) {
                                    PlaylistCover(
                                        playlist = playlist,
                                        tracks = allTracks,
                                        trackArtMap = trackArtMap,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = playlist.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${playlist.trackIds.size} songs",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { onPlayPlaylist(playlist) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = PrismIcons.Default.PlayArrow,
                                        contentDescription = "Play Playlist",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        }
                    }
                }

                val showScrollBubble = isPlaylistScrollBubbleEnabled(playlistSortOption)
                FastScrollbar(
                    state = listState,
                    itemCount = playlists.size,
                    sectionLabel = if (showScrollBubble) {
                        { index -> getPlaylistScrollBubbleLabel(playlists.getOrNull(index), playlistSortOption) }
                    } else null,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, bottom = 120.dp)
                )
            }
        }
    }
}

@Composable
private fun AlbumGridView(
    albums: List<Album>,
    albumSortOption: AlbumSortOption = AlbumSortOption.TITLE_ASC,
    viewStyle: CollectionViewStyle = CollectionViewStyle.GRID_2COL,
    searchQuery: String = "",
    albumDurationMap: Map<String, Long> = emptyMap(),
    pinnedIds: Set<String>,
    onTogglePin: (String) -> Unit,
    onSelectAlbum: (Album) -> Unit = {}
) {
    val isGrid = viewStyle == CollectionViewStyle.GRID_2COL || viewStyle == CollectionViewStyle.GRID_3COL
    val gridColumns = if (viewStyle == CollectionViewStyle.GRID_3COL) 3 else 2
    val isCompact = viewStyle == CollectionViewStyle.COMPACT_LIST
    if (!isGrid) {
        val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
        LaunchedEffect(searchQuery, albumSortOption) {
            listState.scrollToItem(0)
        }
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 8.dp)
            ) {
                items(albums, key = { it.id }) { album ->
                    if (viewStyle == CollectionViewStyle.EDITORIAL_CARD) {
                        val durMs = albumDurationMap[album.title.trim().lowercase()] ?: 0L
                        EditorialCollectionCard(
                            title = album.title,
                            subtitle = album.artist,
                            metaText = formatCollectionMeta(album.trackCount, durMs),
                            artworkUri = album.artworkUri,
                            fallbackIcon = PrismIcons.Default.Album,
                            onClick = { onSelectAlbum(album) }
                        )
                    } else {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { onSelectAlbum(album) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(if (isCompact) 6.dp else 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(if (isCompact) 42.dp else 52.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    AsyncImage(
                                        model = album.artworkUri,
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = album.title,
                                        style = if (isCompact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = album.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
            val showScrollBubble = isAlbumScrollBubbleEnabled(albumSortOption)
            FastScrollbar(
                state = listState,
                itemCount = albums.size,
                sectionLabel = if (showScrollBubble) {
                    { index -> getAlbumScrollBubbleLabel(albums.getOrNull(index), albumSortOption) }
                } else null,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, bottom = 120.dp)
            )
        }
        return
    }
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    LaunchedEffect(searchQuery, albumSortOption) {
        gridState.scrollToItem(0)
    }
    Box(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(gridColumns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
            horizontalArrangement = Arrangement.spacedBy(if (gridColumns == 3) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (gridColumns == 3) 10.dp else 14.dp)
        ) {
            items(albums, key = { it.id }) { album ->
                ElevatedCard(
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .clickable { onSelectAlbum(album) }
                ) {
                    Column(modifier = Modifier.padding(if (gridColumns == 3) 8.dp else 10.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (gridColumns == 3) 96.dp else 130.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            AsyncImage(
                                model = album.artworkUri,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = album.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = album.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        val showScrollBubble = isAlbumScrollBubbleEnabled(albumSortOption)
        FastScrollbar(
            state = gridState,
            itemCount = albums.size,
            sectionLabel = if (showScrollBubble) {
                { index -> getAlbumScrollBubbleLabel(albums.getOrNull(index), albumSortOption) }
            } else null,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, bottom = 120.dp)
        )
    }
}

@Composable
private fun ArtistListView(
    artists: List<Artist>,
    artistSortOption: ArtistSortOption = ArtistSortOption.NAME_ASC,
    viewStyle: CollectionViewStyle = CollectionViewStyle.COMFORTABLE_LIST,
    searchQuery: String = "",
    artistDurationMap: Map<String, Long> = emptyMap(),
    pinnedIds: Set<String>,
    onTogglePin: (String) -> Unit,
    onSelectArtist: (Artist) -> Unit = {}
) {
    val isGrid = viewStyle == CollectionViewStyle.GRID_2COL || viewStyle == CollectionViewStyle.GRID_3COL
    val gridColumns = if (viewStyle == CollectionViewStyle.GRID_3COL) 3 else 2
    val isCompact = viewStyle == CollectionViewStyle.COMPACT_LIST
    if (isGrid) {
        val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
        LaunchedEffect(searchQuery, artistSortOption) {
            gridState.scrollToItem(0)
        }
        Box(modifier = Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(gridColumns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(if (gridColumns == 3) 10.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (gridColumns == 3) 10.dp else 14.dp)
            ) {
                items(artists, key = { it.id }) { artist ->
                    ElevatedCard(
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.large)
                            .clickable { onSelectArtist(artist) }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(if (gridColumns == 3) 8.dp else 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(if (gridColumns == 3) 68.dp else 96.dp)
                            ) {
                                if (!artist.artworkUri.isNullOrBlank()) {
                                    AsyncImage(
                                        model = artist.artworkUri,
                                        contentDescription = artist.name,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = artist.name.take(1).uppercase(),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = artist.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "${artist.trackCount} tracks",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            val showScrollBubble = isArtistScrollBubbleEnabled(artistSortOption)
            FastScrollbar(
                state = gridState,
                itemCount = artists.size,
                sectionLabel = if (showScrollBubble) {
                    { index -> getArtistScrollBubbleLabel(artists.getOrNull(index), artistSortOption) }
                } else null,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, bottom = 120.dp)
            )
        }
        return
    }
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    LaunchedEffect(searchQuery, artistSortOption) {
        listState.scrollToItem(0)
    }
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 8.dp)
        ) {
            items(artists, key = { it.id }) { artist ->
                if (viewStyle == CollectionViewStyle.EDITORIAL_CARD) {
                    val durMs = artistDurationMap[artist.name.trim().lowercase()] ?: 0L
                    EditorialCollectionCard(
                        title = artist.name,
                        subtitle = "${artist.albumCount} ${if (artist.albumCount == 1) "album" else "albums"}",
                        metaText = formatCollectionMeta(artist.trackCount, durMs),
                        artworkUri = artist.artworkUri,
                        isCircular = true,
                        fallbackIcon = PrismIcons.Default.Person,
                        onClick = { onSelectArtist(artist) }
                    )
                } else {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { onSelectArtist(artist) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(if (isCompact) 8.dp else 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(if (isCompact) 38.dp else 44.dp)
                        ) {
                            if (!artist.artworkUri.isNullOrBlank()) {
                                AsyncImage(
                                    model = artist.artworkUri,
                                    contentDescription = artist.name,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = artist.name.take(1).uppercase(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = artist.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${artist.trackCount} tracks • ${artist.albumCount} albums",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                }
            }
        }

        val showScrollBubble = isArtistScrollBubbleEnabled(artistSortOption)
        FastScrollbar(
            state = listState,
            itemCount = artists.size,
            sectionLabel = if (showScrollBubble) {
                { index -> getArtistScrollBubbleLabel(artists.getOrNull(index), artistSortOption) }
            } else null,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, bottom = 120.dp)
        )
    }
}

private fun formatDuration(durationMs: Long): String {
    val totalSecs = durationMs / 1000
    val minutes = totalSecs / 60
    val seconds = totalSecs % 60
    return "%d:%02d".format(minutes, seconds)
}

private fun formatTotalDuration(durationMs: Long): String {
    val totalSecs = durationMs / 1000
    val hours = totalSecs / 3600
    val minutes = (totalSecs % 3600) / 60
    return when {
        hours > 0 -> "${hours} hr ${minutes} min"
        minutes > 0 -> "${minutes} min"
        else -> "${totalSecs} sec"
    }
}

@Composable
private fun BatchAddToPlaylistDialog(
    tracksCount: Int,
    playlists: List<Playlist>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (Playlist) -> Unit,
    onCreateNewPlaylist: (String) -> Unit
) {
    var isCreatingNew by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
        title = { Text("Add to Playlist") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Add $tracksCount songs to playlist",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))

                if (isCreatingNew) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("New Playlist Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LazyColumn(modifier = Modifier.height(200.dp)) {
                        items(playlists) { pl ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectPlaylist(pl) }
                                    .padding(vertical = 4.dp),
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(PrismIcons.AutoMirrored.PlaylistAdd, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(text = pl.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isCreatingNew) {
                TextButton(
                    onClick = {
                        if (newName.isNotBlank()) {
                            onCreateNewPlaylist(newName.trim())
                            isCreatingNew = false
                            newName = ""
                        }
                    }
                ) {
                    Text("Create")
                }
            } else {
                TextButton(onClick = { isCreatingNew = true }) {
                    Text("New Playlist")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun AlbumDetailScreen(
    album: Album,
    tracks: List<Track>,
    onBack: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onPlayAll: (List<Track>) -> Unit,
    onShuffleAll: (List<Track>) -> Unit,
    artistSplitSnapshot: ArtistSplitSnapshot = ArtistSplitSnapshot(),
    resolveArtists: (Track) -> List<String> = { MediaStoreAudioRepository.resolveArtistsForTrack(it, artistSplitSnapshot) },
    onArtistClick: (String) -> Unit = {},
    onMoreClick: (Track) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Back Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(PrismIcons.AutoMirrored.ArrowBack, contentDescription = "Back")
                        }
                    }

                    // Album Info Header
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(160.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            AsyncImage(
                                model = album.artworkUri,
                                contentDescription = album.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        Text(
                            text = album.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        val albumArtists = remember(album.artist, artistSplitSnapshot) {
                            ArtistNameParser.parseArtistString(
                                rawArtist = album.artist,
                                extraProtectedArtists = artistSplitSnapshot.verifiedSingleArtists,
                                manualOverride = artistSplitSnapshot.artistStringOverrides[album.artist.trim().lowercase()]
                            )
                        }
                        ClickableArtistLinks(
                            artists = albumArtists,
                            fallbackText = album.artist,
                            onArtistClick = onArtistClick,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        val infoText = buildString {
                            val yr = album.year ?: 0
                            if (yr > 0) append("$yr • ")
                            append("${tracks.size} songs")
                        }
                        Text(
                            text = infoText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Play All / Shuffle Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onPlayAll(tracks) },
                            modifier = Modifier.weight(1f),
                            shape = PillShape,
                            enabled = tracks.isNotEmpty()
                        ) {
                            Icon(PrismIcons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play All")
                        }

                        FilledTonalButton(
                            onClick = { onShuffleAll(tracks) },
                            modifier = Modifier.weight(1f),
                            shape = PillShape,
                            enabled = tracks.isNotEmpty()
                        ) {
                            Icon(PrismIcons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Shuffle")
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    if (tracks.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(100.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No tracks found in this album.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            items(tracks, key = { it.id }) { track ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayTrack(track, tracks) },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            AsyncImage(
                                model = track.artworkUri,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val rowArtists = remember(track, resolveArtists) { resolveArtists(track) }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (rowArtists.size > 1 || !track.artist.equals(album.artist, ignoreCase = true)) {
                                    ClickableArtistLinks(
                                        artists = rowArtists,
                                        fallbackText = track.artist,
                                        onArtistClick = onArtistClick,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Text(
                                        text = "• ${formatDuration(track.durationMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Text(
                                        text = formatDuration(track.durationMs),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { onMoreClick(track) }) {
                            Icon(PrismIcons.Default.MoreVert, contentDescription = "More Options", modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }

        FastScrollbar(
            state = listState,
            itemCount = tracks.size + 1,
            sectionLabel = { index ->
                if (index == 0) null else getSectionHeader(tracks.getOrNull(index - 1)?.title)
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(bottom = 120.dp)
        )
    }
}

@Composable
private fun ArtistDetailScreen(
    artist: Artist,
    tracks: List<Track>,
    onBack: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onPlayAll: (List<Track>) -> Unit,
    onShuffleAll: (List<Track>) -> Unit,
    resolveArtists: (Track) -> List<String> = { ArtistNameParser.resolveTrackArtists(it) },
    onArtistClick: (String) -> Unit = {},
    onMoreClick: (Track) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Back Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(PrismIcons.AutoMirrored.ArrowBack, contentDescription = "Back")
                        }
                    }

                    // Artist Info Header
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(110.dp)
                        ) {
                            if (!artist.artworkUri.isNullOrBlank()) {
                                AsyncImage(
                                    model = artist.artworkUri,
                                    contentDescription = artist.name,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = artist.name.take(1).uppercase(),
                                        style = MaterialTheme.typography.displaySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Text(
                            text = artist.name,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = "${tracks.size} songs • ${artist.albumCount} albums",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Play All / Shuffle Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onPlayAll(tracks) },
                            modifier = Modifier.weight(1f),
                            shape = PillShape,
                            enabled = tracks.isNotEmpty()
                        ) {
                            Icon(PrismIcons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play All")
                        }

                        FilledTonalButton(
                            onClick = { onShuffleAll(tracks) },
                            modifier = Modifier.weight(1f),
                            shape = PillShape,
                            enabled = tracks.isNotEmpty()
                        ) {
                            Icon(PrismIcons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Shuffle")
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    if (tracks.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(100.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No tracks found for this artist.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            items(tracks, key = { it.id }) { track ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayTrack(track, tracks) },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            AsyncImage(
                                model = track.artworkUri,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val rowArtists = remember(track, resolveArtists) { resolveArtists(track) }
                            Text(
                                text = "${track.album} • ${formatDuration(track.durationMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rowArtists.size > 1) {
                                ClickableArtistLinks(
                                    artists = rowArtists,
                                    fallbackText = track.artist,
                                    onArtistClick = onArtistClick,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(onClick = { onMoreClick(track) }) {
                            Icon(PrismIcons.Default.MoreVert, contentDescription = "More Options", modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }

        FastScrollbar(
            state = listState,
            itemCount = tracks.size + 1,
            sectionLabel = { index ->
                if (index == 0) null else getSectionHeader(tracks.getOrNull(index - 1)?.title)
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(bottom = 120.dp)
        )
    }
}

@Composable
private fun SortGridTile(
    label: String,
    isSelected: Boolean,
    directionLabel: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = PrismIcons.AutoMirrored.Sort,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = directionLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SortCategoryItem(
    label: String,
    isSelected: Boolean,
    directionLabel: String?,
    onClick: () -> Unit
) {
    SortGridTile(
        label = label,
        isSelected = isSelected,
        directionLabel = directionLabel ?: "",
        onClick = onClick
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibrarySortBottomSheet(
    selectedChip: LibraryFilterChip,
    songSort: SongSortOption,
    albumSort: AlbumSortOption,
    artistSort: ArtistSortOption,
    playlistSort: PlaylistSortOption,
    onSelectSongSort: (SongSortOption) -> Unit,
    onSelectAlbumSort: (AlbumSortOption) -> Unit,
    onSelectArtistSort: (ArtistSortOption) -> Unit,
    onSelectPlaylistSort: (PlaylistSortOption) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sort by",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = PrismIcons.Default.Close,
                        contentDescription = "Close sort options"
                    )
                }
            }

            when (selectedChip) {
                LibraryFilterChip.ALL_SONGS -> {
                    val isDeviceFamily = songSort == SongSortOption.DEVICE_FAMILY_ORDER_DESC ||
                        songSort == SongSortOption.DEVICE_FAMILY_ORDER_ASC ||
                        songSort == SongSortOption.DEVICE_FAMILY_ORDER
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SortGridTile(
                            label = "Title",
                            isSelected = songSort == SongSortOption.TITLE_ASC || songSort == SongSortOption.TITLE_DESC,
                            directionLabel = if (songSort == SongSortOption.TITLE_DESC) "↓ Z–A" else "↑ A–Z",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectSongSort(
                                    if (songSort == SongSortOption.TITLE_ASC) SongSortOption.TITLE_DESC else SongSortOption.TITLE_ASC
                                )
                            }
                        )
                        SortGridTile(
                            label = "Date Added",
                            isSelected = songSort == SongSortOption.DATE_ADDED_DESC || songSort == SongSortOption.DATE_ADDED_ASC,
                            directionLabel = if (songSort == SongSortOption.DATE_ADDED_ASC) "↑ Oldest" else "↓ Newest",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectSongSort(
                                    if (songSort == SongSortOption.DATE_ADDED_DESC) SongSortOption.DATE_ADDED_ASC else SongSortOption.DATE_ADDED_DESC
                                )
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SortGridTile(
                            label = "Artist",
                            isSelected = songSort == SongSortOption.ARTIST_ASC || songSort == SongSortOption.ARTIST_DESC,
                            directionLabel = if (songSort == SongSortOption.ARTIST_DESC) "↓ Z–A" else "↑ A–Z",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectSongSort(
                                    if (songSort == SongSortOption.ARTIST_ASC) SongSortOption.ARTIST_DESC else SongSortOption.ARTIST_ASC
                                )
                            }
                        )
                        SortGridTile(
                            label = "Album",
                            isSelected = songSort == SongSortOption.ALBUM_ASC || songSort == SongSortOption.ALBUM_DESC,
                            directionLabel = if (songSort == SongSortOption.ALBUM_DESC) "↓ Z–A" else "↑ A–Z",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectSongSort(
                                    if (songSort == SongSortOption.ALBUM_ASC) SongSortOption.ALBUM_DESC else SongSortOption.ALBUM_ASC
                                )
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SortGridTile(
                            label = "Duration",
                            isSelected = songSort == SongSortOption.DURATION_DESC || songSort == SongSortOption.DURATION_ASC,
                            directionLabel = if (songSort == SongSortOption.DURATION_ASC) "↑ Shortest" else "↓ Longest",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectSongSort(
                                    if (songSort == SongSortOption.DURATION_DESC) SongSortOption.DURATION_ASC else SongSortOption.DURATION_DESC
                                )
                            }
                        )
                        SortGridTile(
                            label = "Year",
                            isSelected = songSort == SongSortOption.YEAR_DESC || songSort == SongSortOption.YEAR_ASC,
                            directionLabel = if (songSort == SongSortOption.YEAR_ASC) "↑ Oldest" else "↓ Newest",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectSongSort(
                                    if (songSort == SongSortOption.YEAR_DESC) SongSortOption.YEAR_ASC else SongSortOption.YEAR_DESC
                                )
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SortGridTile(
                            label = "Most Played",
                            isSelected = songSort == SongSortOption.MOST_PLAYED_PLAYS,
                            directionLabel = "↓ Streams",
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectSongSort(SongSortOption.MOST_PLAYED_PLAYS) }
                        )
                        SortGridTile(
                            label = "Most Played",
                            isSelected = songSort == SongSortOption.MOST_PLAYED_TIME,
                            directionLabel = "↓ Time",
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectSongSort(SongSortOption.MOST_PLAYED_TIME) }
                        )
                    }
                    SortGridTile(
                        label = "Device Order",
                        isSelected = isDeviceFamily,
                        directionLabel = if (songSort == SongSortOption.DEVICE_FAMILY_ORDER_ASC) "↑ 1 → N" else "↓ N → 1",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val next = if (songSort == SongSortOption.DEVICE_FAMILY_ORDER_DESC || songSort == SongSortOption.DEVICE_FAMILY_ORDER) {
                                SongSortOption.DEVICE_FAMILY_ORDER_ASC
                            } else {
                                SongSortOption.DEVICE_FAMILY_ORDER_DESC
                            }
                            onSelectSongSort(next)
                        }
                    )
                }
                LibraryFilterChip.ALBUMS -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SortGridTile(
                            label = "Album",
                            isSelected = albumSort == AlbumSortOption.TITLE_ASC || albumSort == AlbumSortOption.TITLE_DESC,
                            directionLabel = if (albumSort == AlbumSortOption.TITLE_DESC) "↓ Z–A" else "↑ A–Z",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectAlbumSort(
                                    if (albumSort == AlbumSortOption.TITLE_ASC) AlbumSortOption.TITLE_DESC else AlbumSortOption.TITLE_ASC
                                )
                            }
                        )
                        SortGridTile(
                            label = "Artist",
                            isSelected = albumSort == AlbumSortOption.ARTIST_ASC || albumSort == AlbumSortOption.ARTIST_DESC,
                            directionLabel = if (albumSort == AlbumSortOption.ARTIST_DESC) "↓ Z–A" else "↑ A–Z",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectAlbumSort(
                                    if (albumSort == AlbumSortOption.ARTIST_ASC) AlbumSortOption.ARTIST_DESC else AlbumSortOption.ARTIST_ASC
                                )
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SortGridTile(
                            label = "Year",
                            isSelected = albumSort == AlbumSortOption.YEAR_DESC || albumSort == AlbumSortOption.YEAR_ASC,
                            directionLabel = if (albumSort == AlbumSortOption.YEAR_ASC) "↑ Oldest" else "↓ Newest",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectAlbumSort(
                                    if (albumSort == AlbumSortOption.YEAR_DESC) AlbumSortOption.YEAR_ASC else AlbumSortOption.YEAR_DESC
                                )
                            }
                        )
                        SortGridTile(
                            label = "Track Count",
                            isSelected = albumSort == AlbumSortOption.TRACK_COUNT_DESC || albumSort == AlbumSortOption.TRACK_COUNT_ASC,
                            directionLabel = if (albumSort == AlbumSortOption.TRACK_COUNT_ASC) "↑ Least" else "↓ Most",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectAlbumSort(
                                    if (albumSort == AlbumSortOption.TRACK_COUNT_DESC) AlbumSortOption.TRACK_COUNT_ASC else AlbumSortOption.TRACK_COUNT_DESC
                                )
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SortGridTile(
                            label = "Most Played",
                            isSelected = albumSort == AlbumSortOption.MOST_PLAYED_PLAYS,
                            directionLabel = "↓ Streams",
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectAlbumSort(AlbumSortOption.MOST_PLAYED_PLAYS) }
                        )
                        SortGridTile(
                            label = "Most Played",
                            isSelected = albumSort == AlbumSortOption.MOST_PLAYED_TIME,
                            directionLabel = "↓ Time",
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectAlbumSort(AlbumSortOption.MOST_PLAYED_TIME) }
                        )
                    }
                }
                LibraryFilterChip.ARTISTS -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SortGridTile(
                            label = "Artist",
                            isSelected = artistSort == ArtistSortOption.NAME_ASC || artistSort == ArtistSortOption.NAME_DESC,
                            directionLabel = if (artistSort == ArtistSortOption.NAME_DESC) "↓ Z–A" else "↑ A–Z",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectArtistSort(
                                    if (artistSort == ArtistSortOption.NAME_ASC) ArtistSortOption.NAME_DESC else ArtistSortOption.NAME_ASC
                                )
                            }
                        )
                        SortGridTile(
                            label = "Track Count",
                            isSelected = artistSort == ArtistSortOption.TRACK_COUNT_DESC || artistSort == ArtistSortOption.TRACK_COUNT_ASC,
                            directionLabel = if (artistSort == ArtistSortOption.TRACK_COUNT_ASC) "↑ Least" else "↓ Most",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectArtistSort(
                                    if (artistSort == ArtistSortOption.TRACK_COUNT_DESC) ArtistSortOption.TRACK_COUNT_ASC else ArtistSortOption.TRACK_COUNT_DESC
                                )
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SortGridTile(
                            label = "Most Played",
                            isSelected = artistSort == ArtistSortOption.MOST_PLAYED_PLAYS,
                            directionLabel = "↓ Streams",
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectArtistSort(ArtistSortOption.MOST_PLAYED_PLAYS) }
                        )
                        SortGridTile(
                            label = "Most Played",
                            isSelected = artistSort == ArtistSortOption.MOST_PLAYED_TIME,
                            directionLabel = "↓ Time",
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectArtistSort(ArtistSortOption.MOST_PLAYED_TIME) }
                        )
                    }
                    SortGridTile(
                        label = "Albums",
                        isSelected = artistSort == ArtistSortOption.ALBUM_COUNT_DESC || artistSort == ArtistSortOption.ALBUM_COUNT_ASC,
                        directionLabel = if (artistSort == ArtistSortOption.ALBUM_COUNT_ASC) "↑ Least" else "↓ Most",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            onSelectArtistSort(
                                if (artistSort == ArtistSortOption.ALBUM_COUNT_DESC) ArtistSortOption.ALBUM_COUNT_ASC else ArtistSortOption.ALBUM_COUNT_DESC
                            )
                        }
                    )
                }
                LibraryFilterChip.PLAYLISTS -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SortGridTile(
                            label = "Name",
                            isSelected = playlistSort == PlaylistSortOption.NAME_ASC || playlistSort == PlaylistSortOption.NAME_DESC,
                            directionLabel = if (playlistSort == PlaylistSortOption.NAME_DESC) "↓ Z–A" else "↑ A–Z",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectPlaylistSort(
                                    if (playlistSort == PlaylistSortOption.NAME_ASC) PlaylistSortOption.NAME_DESC else PlaylistSortOption.NAME_ASC
                                )
                            }
                        )
                        SortGridTile(
                            label = "Track Count",
                            isSelected = playlistSort == PlaylistSortOption.TRACK_COUNT_DESC || playlistSort == PlaylistSortOption.TRACK_COUNT_ASC,
                            directionLabel = if (playlistSort == PlaylistSortOption.TRACK_COUNT_ASC) "↑ Least" else "↓ Most",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onSelectPlaylistSort(
                                    if (playlistSort == PlaylistSortOption.TRACK_COUNT_DESC) PlaylistSortOption.TRACK_COUNT_ASC else PlaylistSortOption.TRACK_COUNT_DESC
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}
