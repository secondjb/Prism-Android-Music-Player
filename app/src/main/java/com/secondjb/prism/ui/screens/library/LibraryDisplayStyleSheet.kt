package com.secondjb.prism.ui.screens.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.secondjb.prism.core.data.AllSongsQuickAction
import com.secondjb.prism.domain.model.Album
import com.secondjb.prism.domain.model.Artist
import com.secondjb.prism.domain.model.Playlist
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.icons.PrismIcons
import com.secondjb.prism.ui.theme.CollectionViewStyle
import com.secondjb.prism.ui.theme.PillShape
import com.secondjb.prism.ui.theme.SongsViewStyle
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryDisplayStyleSheet(
    currentStyle: SongsViewStyle,
    previewTracks: List<Track> = emptyList(),
    quickAction: AllSongsQuickAction = AllSongsQuickAction.FAVORITE,
    showFormatBadge: Boolean = true,
    onToggleShowFormatBadge: (Boolean) -> Unit = {},
    onSelectStyle: (SongsViewStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val previewTrackObjects = remember(previewTracks) {
        val real = previewTracks.take(2)
        when (real.size) {
            2 -> real
            1 -> listOf(
                real[0],
                Track(
                    id = "preview_2",
                    title = "Glass Horizon",
                    artist = "Kenji Sato",
                    album = "Still Water",
                    durationMs = 215000L,
                    uri = "",
                    format = "WAV"
                )
            )
            else -> listOf(
                Track(
                    id = "preview_1",
                    title = "Midnight Echoes",
                    artist = "Luna Vance",
                    album = "Velvet Transit",
                    durationMs = 242000L,
                    uri = "",
                    format = "FLAC"
                ),
                Track(
                    id = "preview_2",
                    title = "Glass Horizon",
                    artist = "Kenji Sato",
                    album = "Still Water",
                    durationMs = 215000L,
                    uri = "",
                    format = "WAV"
                )
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Display Style",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(14.dp))

            // Live Preview Card using EXACT shared Library composables
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "LIVE PREVIEW",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Spacer(Modifier.height(10.dp))

                    AnimatedContent(
                        targetState = Pair(currentStyle, showFormatBadge),
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "DisplayStylePreview"
                    ) { (style, showBadge) ->
                        when (style) {
                            SongsViewStyle.COMPACT_LIST -> {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    previewTrackObjects.forEach { track ->
                                        SongListRow(
                                            track = track,
                                            isCompact = true,
                                            quickAction = quickAction,
                                            isLiked = false,
                                            isConfirmed = false,
                                            isSelected = false,
                                            isPinned = false,
                                            onQuickAction = {},
                                            onMoreClick = {},
                                            onClick = {}
                                        )
                                    }
                                }
                            }
                            SongsViewStyle.COMFORTABLE_LIST -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    previewTrackObjects.forEach { track ->
                                        SongListRow(
                                            track = track,
                                            isCompact = false,
                                            quickAction = quickAction,
                                            isLiked = false,
                                            isConfirmed = false,
                                            isSelected = false,
                                            isPinned = false,
                                            onQuickAction = {},
                                            onMoreClick = {},
                                            onClick = {}
                                        )
                                    }
                                }
                            }
                            SongsViewStyle.EDITORIAL_CARD -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    previewTrackObjects.forEach { track ->
                                        EditorialSongCard(
                                            track = track,
                                            showFormatBadge = showBadge,
                                            quickAction = quickAction,
                                            onPlayNext = {},
                                            onMoreClick = {},
                                            onClick = {}
                                        )
                                    }
                                }
                            }
                            SongsViewStyle.GRID_2COL -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    previewTrackObjects.forEach { track ->
                                        SongGridCard(
                                            track = track,
                                            isSelected = false,
                                            onClick = {},
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SongsViewStyle.entries.forEach { style ->
                    val selected = style == currentStyle
                    val icon = when (style) {
                        SongsViewStyle.COMPACT_LIST -> PrismIcons.AutoMirrored.ViewList
                        SongsViewStyle.COMFORTABLE_LIST -> PrismIcons.AutoMirrored.ViewList
                        SongsViewStyle.EDITORIAL_CARD -> PrismIcons.Default.MusicNote
                        SongsViewStyle.GRID_2COL -> PrismIcons.Default.GridView
                    }
                    DisplayStyleOptionRow(
                        label = style.label,
                        icon = icon,
                        selected = selected,
                        onClick = { onSelectStyle(style) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Spacer(Modifier.height(8.dp))

            val formatBadgeEnabled = currentStyle == SongsViewStyle.EDITORIAL_CARD
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (formatBadgeEnabled) 1f else 0.4f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = formatBadgeEnabled) { onToggleShowFormatBadge(!showFormatBadge) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Show format badge",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Switch(
                    checked = showFormatBadge,
                    onCheckedChange = onToggleShowFormatBadge,
                    enabled = formatBadgeEnabled
                )
            }
        }
    }
}

@Composable
fun LibraryAlbumDisplayStyleSheet(
    currentStyle: CollectionViewStyle,
    previewAlbums: List<Album>,
    albumDurationMap: Map<String, Long> = emptyMap(),
    onSelectStyle: (CollectionViewStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val resolvedAlbums = remember(previewAlbums) {
        val placeholders = listOf(
            Album(id = "preview_alb_1", title = "Velvet Transit", artist = "Luna Vance", trackCount = 12, year = 2024),
            Album(id = "preview_alb_2", title = "Still Water", artist = "Kenji Sato", trackCount = 9, year = 2023),
            Album(id = "preview_alb_3", title = "Nightfall", artist = "Various Artists", trackCount = 14, year = 2022)
        )
        when {
            previewAlbums.size >= 3 -> previewAlbums.take(3)
            previewAlbums.size == 2 -> listOf(previewAlbums[0], previewAlbums[1], placeholders[2])
            previewAlbums.size == 1 -> listOf(previewAlbums[0], placeholders[1], placeholders[2])
            else -> placeholders
        }
    }

    CollectionDisplayStyleSheetChrome(
        title = "Albums",
        currentStyle = currentStyle,
        onSelectStyle = onSelectStyle,
        onDismiss = onDismiss
    ) { style ->
        when (style) {
            CollectionViewStyle.COMPACT_LIST -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    resolvedAlbums.take(2).forEach { album ->
                        AlbumListRow(
                            album = album,
                            isCompact = true,
                            onClick = {}
                        )
                    }
                }
            }
            CollectionViewStyle.COMFORTABLE_LIST -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    resolvedAlbums.take(2).forEach { album ->
                        AlbumListRow(
                            album = album,
                            isCompact = false,
                            onClick = {}
                        )
                    }
                }
            }
            CollectionViewStyle.EDITORIAL_CARD -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    resolvedAlbums.take(2).forEach { album ->
                        val durMs = albumDurationMap[album.title.trim().lowercase()] ?: 0L
                        EditorialCollectionCard(
                            title = album.title,
                            subtitle = album.artist,
                            metaText = formatCollectionMeta(album.trackCount, durMs),
                            artworkUri = album.artworkUri,
                            fallbackIcon = PrismIcons.Default.Album,
                            onClick = {}
                        )
                    }
                }
            }
            CollectionViewStyle.GRID_2COL -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    resolvedAlbums.take(2).forEach { album ->
                        AlbumGridCard(
                            album = album,
                            is3Col = false,
                            onClick = {},
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            CollectionViewStyle.GRID_3COL -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    resolvedAlbums.take(3).forEach { album ->
                        AlbumGridCard(
                            album = album,
                            is3Col = true,
                            onClick = {},
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryArtistDisplayStyleSheet(
    currentStyle: CollectionViewStyle,
    previewArtists: List<Artist>,
    artistDurationMap: Map<String, Long> = emptyMap(),
    onSelectStyle: (CollectionViewStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val resolvedArtists = remember(previewArtists) {
        val placeholders = listOf(
            Artist(id = "preview_art_1", name = "Luna Vance", albumCount = 3, trackCount = 24),
            Artist(id = "preview_art_2", name = "Kenji Sato", albumCount = 2, trackCount = 16),
            Artist(id = "preview_art_3", name = "Nora Halen", albumCount = 1, trackCount = 9)
        )
        when {
            previewArtists.size >= 3 -> previewArtists.take(3)
            previewArtists.size == 2 -> listOf(previewArtists[0], previewArtists[1], placeholders[2])
            previewArtists.size == 1 -> listOf(previewArtists[0], placeholders[1], placeholders[2])
            else -> placeholders
        }
    }

    CollectionDisplayStyleSheetChrome(
        title = "Artists",
        currentStyle = currentStyle,
        onSelectStyle = onSelectStyle,
        onDismiss = onDismiss
    ) { style ->
        when (style) {
            CollectionViewStyle.COMPACT_LIST -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    resolvedArtists.take(2).forEach { artist ->
                        ArtistListRow(
                            artist = artist,
                            isCompact = true,
                            onClick = {}
                        )
                    }
                }
            }
            CollectionViewStyle.COMFORTABLE_LIST -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    resolvedArtists.take(2).forEach { artist ->
                        ArtistListRow(
                            artist = artist,
                            isCompact = false,
                            onClick = {}
                        )
                    }
                }
            }
            CollectionViewStyle.EDITORIAL_CARD -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    resolvedArtists.take(2).forEach { artist ->
                        val durMs = artistDurationMap[artist.name.trim().lowercase()] ?: 0L
                        EditorialCollectionCard(
                            title = artist.name,
                            subtitle = "${artist.albumCount} ${if (artist.albumCount == 1) "album" else "albums"}",
                            metaText = formatCollectionMeta(artist.trackCount, durMs),
                            artworkUri = artist.artworkUri,
                            isCircular = true,
                            fallbackIcon = PrismIcons.Default.Person,
                            onClick = {}
                        )
                    }
                }
            }
            CollectionViewStyle.GRID_2COL -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    resolvedArtists.take(2).forEach { artist ->
                        ArtistGridCard(
                            artist = artist,
                            is3Col = false,
                            onClick = {},
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            CollectionViewStyle.GRID_3COL -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    resolvedArtists.take(3).forEach { artist ->
                        ArtistGridCard(
                            artist = artist,
                            is3Col = true,
                            onClick = {},
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryPlaylistDisplayStyleSheet(
    currentStyle: CollectionViewStyle,
    previewPlaylists: List<Playlist>,
    trackArtMap: Map<String, String?> = emptyMap(),
    trackDurationMap: Map<String, Long> = emptyMap(),
    onSelectStyle: (CollectionViewStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val resolvedPlaylists = remember(previewPlaylists) {
        val placeholders = listOf(
            Playlist(id = "preview_pl_1", name = "Favorites", trackIds = emptyList()),
            Playlist(id = "preview_pl_2", name = "Late Night", trackIds = emptyList()),
            Playlist(id = "preview_pl_3", name = "Focus Mix", trackIds = emptyList())
        )
        when {
            previewPlaylists.size >= 3 -> previewPlaylists.take(3)
            previewPlaylists.size == 2 -> listOf(previewPlaylists[0], previewPlaylists[1], placeholders[2])
            previewPlaylists.size == 1 -> listOf(previewPlaylists[0], placeholders[1], placeholders[2])
            else -> placeholders
        }
    }

    CollectionDisplayStyleSheetChrome(
        title = "Playlists",
        currentStyle = currentStyle,
        onSelectStyle = onSelectStyle,
        onDismiss = onDismiss
    ) { style ->
        when (style) {
            CollectionViewStyle.COMPACT_LIST -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    resolvedPlaylists.take(2).forEach { pl ->
                        val coverUri = pl.customCoverUri?.takeUnless { it.startsWith("color:") }
                            ?: pl.trackIds.firstNotNullOfOrNull { trackArtMap[it] }
                        PlaylistListRow(
                            playlist = pl,
                            coverUri = coverUri,
                            isCompact = true,
                            isSelected = false,
                            onPlayClick = {},
                            onClick = {}
                        )
                    }
                }
            }
            CollectionViewStyle.COMFORTABLE_LIST -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    resolvedPlaylists.take(2).forEach { pl ->
                        val coverUri = pl.customCoverUri?.takeUnless { it.startsWith("color:") }
                            ?: pl.trackIds.firstNotNullOfOrNull { trackArtMap[it] }
                        PlaylistListRow(
                            playlist = pl,
                            coverUri = coverUri,
                            isCompact = false,
                            isSelected = false,
                            onPlayClick = {},
                            onClick = {}
                        )
                    }
                }
            }
            CollectionViewStyle.EDITORIAL_CARD -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    resolvedPlaylists.take(2).forEach { pl ->
                        val coverUri = pl.customCoverUri?.takeUnless { it.startsWith("color:") }
                            ?: pl.trackIds.firstNotNullOfOrNull { trackArtMap[it] }
                        val durMs = pl.trackIds.sumOf { trackDurationMap[it] ?: 0L }
                        val isFavorites = pl.name.equals("Favorites", ignoreCase = true)
                        EditorialCollectionCard(
                            title = pl.name,
                            subtitle = if (isFavorites) "Liked songs" else "Playlist",
                            metaText = formatCollectionMeta(pl.trackIds.size, durMs),
                            artworkUri = coverUri,
                            isCircular = false,
                            fallbackIcon = PrismIcons.AutoMirrored.QueueMusic,
                            onClick = {}
                        )
                    }
                }
            }
            CollectionViewStyle.GRID_2COL -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    resolvedPlaylists.take(2).forEach { pl ->
                        val coverUri = pl.customCoverUri?.takeUnless { it.startsWith("color:") }
                            ?: pl.trackIds.firstNotNullOfOrNull { trackArtMap[it] }
                        PlaylistGridCard(
                            playlist = pl,
                            coverUri = coverUri,
                            is3Col = false,
                            isSelected = false,
                            onPlayClick = {},
                            onClick = {},
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            CollectionViewStyle.GRID_3COL -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    resolvedPlaylists.take(3).forEach { pl ->
                        val coverUri = pl.customCoverUri?.takeUnless { it.startsWith("color:") }
                            ?: pl.trackIds.firstNotNullOfOrNull { trackArtMap[it] }
                        PlaylistGridCard(
                            playlist = pl,
                            coverUri = coverUri,
                            is3Col = true,
                            isSelected = false,
                            onPlayClick = {},
                            onClick = {},
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollectionDisplayStyleSheetChrome(
    title: String,
    currentStyle: CollectionViewStyle,
    onSelectStyle: (CollectionViewStyle) -> Unit,
    onDismiss: () -> Unit,
    previewContent: @Composable (CollectionViewStyle) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "$title Display Style",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(14.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "LIVE PREVIEW",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Spacer(Modifier.height(10.dp))

                    AnimatedContent(
                        targetState = currentStyle,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "CollectionDisplayStylePreview"
                    ) { style ->
                        previewContent(style)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CollectionViewStyle.entries.forEach { style ->
                    val icon = when (style) {
                        CollectionViewStyle.COMPACT_LIST -> PrismIcons.AutoMirrored.ViewList
                        CollectionViewStyle.COMFORTABLE_LIST -> PrismIcons.AutoMirrored.ViewList
                        CollectionViewStyle.EDITORIAL_CARD -> PrismIcons.Default.MusicNote
                        CollectionViewStyle.GRID_2COL -> PrismIcons.Default.GridView
                        CollectionViewStyle.GRID_3COL -> PrismIcons.Default.GridView
                    }
                    DisplayStyleOptionRow(
                        label = style.label,
                        icon = icon,
                        selected = style == currentStyle,
                        onClick = { onSelectStyle(style) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DisplayStyleOptionRow(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
        } else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = selected,
                onClick = onClick
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = PrismIcons.Default.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewArtwork(
    artworkUri: String?,
    fallbackIcon: ImageVector = PrismIcons.Default.MusicNote,
    isCircular: Boolean = false,
    iconSize: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    val shape = if (isCircular) CircleShape else RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        if (!artworkUri.isNullOrBlank()) {
            AsyncImage(
                model = artworkUri,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

// =============================================================================
// Exact Shared Composables — used by BOTH Live Previews and LibraryScreen.kt
// =============================================================================

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongListRow(
    track: Track,
    isCompact: Boolean,
    quickAction: AllSongsQuickAction,
    isLiked: Boolean,
    isConfirmed: Boolean,
    isSelected: Boolean,
    isPinned: Boolean,
    onQuickAction: () -> Unit,
    onMoreClick: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    subtitleContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val artSize = if (isCompact) 44.dp else 52.dp
    val rowPadding = if (isCompact) 6.dp else 8.dp
    val isQueueQuickAction =
        quickAction == AllSongsQuickAction.ADD_TO_QUEUE ||
            quickAction == AllSongsQuickAction.PLAY_NEXT

    Surface(
        modifier = modifier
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
                onClick = onClick,
                onLongClick = onLongClick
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
            PreviewArtwork(
                artworkUri = track.artworkUri,
                fallbackIcon = PrismIcons.Default.MusicNote,
                iconSize = artSize * 0.45f,
                modifier = Modifier.size(artSize)
            )

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title.ifBlank { "Untitled" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitleContent != null) {
                    subtitleContent()
                } else {
                    Text(
                        text = track.artist.ifBlank { "Unknown Artist" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onQuickAction,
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
                            targetState = isQueueQuickAction && isConfirmed,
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

            IconButton(
                onClick = onMoreClick,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongGridCard(
    track: Track,
    isSelected: Boolean = false,
    isPinned: Boolean = false,
    onTogglePin: (() -> Unit)? = null,
    onMoreClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    subtitleContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        modifier = modifier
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
                onClick = onClick,
                onLongClick = onLongClick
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
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                PreviewArtwork(
                    artworkUri = track.artworkUri,
                    fallbackIcon = PrismIcons.Default.MusicNote,
                    iconSize = 32.dp,
                    modifier = Modifier.fillMaxSize()
                )
                if (onTogglePin != null) {
                    IconButton(
                        onClick = onTogglePin,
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
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title.ifBlank { "Untitled" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitleContent != null) {
                        subtitleContent()
                    } else {
                        Text(
                            text = track.artist.ifBlank { "Unknown Artist" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (onMoreClick != null) {
                    IconButton(
                        onClick = onMoreClick,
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

@Composable
fun AlbumListRow(
    album: Album,
    isCompact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (isCompact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PreviewArtwork(
                artworkUri = album.artworkUri,
                fallbackIcon = PrismIcons.Default.Album,
                iconSize = if (isCompact) 20.dp else 24.dp,
                modifier = Modifier.size(if (isCompact) 42.dp else 52.dp)
            )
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

@Composable
fun AlbumGridCard(
    album: Album,
    is3Col: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(if (is3Col) 8.dp else 10.dp)) {
            PreviewArtwork(
                artworkUri = album.artworkUri,
                fallbackIcon = PrismIcons.Default.Album,
                iconSize = if (is3Col) 24.dp else 32.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            )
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

@Composable
fun ArtistListRow(
    artist: Artist,
    isCompact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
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
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artist.name,
                    style = if (isCompact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${artist.trackCount} tracks • ${artist.albumCount} albums",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun ArtistGridCard(
    artist: Artist,
    is3Col: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (is3Col) 8.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(if (is3Col) 68.dp else 96.dp)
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistListRow(
    playlist: Playlist,
    coverUri: String?,
    isCompact: Boolean,
    isSelected: Boolean = false,
    onPlayClick: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    coverContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        modifier = modifier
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
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (isCompact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(if (isCompact) 42.dp else 50.dp)) {
                if (coverContent != null) {
                    coverContent()
                } else {
                    PreviewArtwork(
                        artworkUri = coverUri,
                        fallbackIcon = PrismIcons.AutoMirrored.QueueMusic,
                        iconSize = if (isCompact) 20.dp else 24.dp,
                        modifier = Modifier.fillMaxSize()
                    )
                }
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onPlayClick,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistGridCard(
    playlist: Playlist,
    coverUri: String?,
    is3Col: Boolean,
    isSelected: Boolean = false,
    onPlayClick: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    coverContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        modifier = modifier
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
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Column(modifier = Modifier.padding(if (is3Col) 8.dp else 10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            ) {
                if (coverContent != null) {
                    coverContent()
                } else {
                    PreviewArtwork(
                        artworkUri = coverUri,
                        fallbackIcon = PrismIcons.AutoMirrored.QueueMusic,
                        iconSize = if (is3Col) 24.dp else 32.dp,
                        modifier = Modifier.fillMaxSize()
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
                        text = playlist.name,
                        style = if (is3Col) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${playlist.trackIds.size} songs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onPlayClick,
                    modifier = Modifier.size(if (is3Col) 28.dp else 36.dp)
                ) {
                    Icon(
                        imageVector = PrismIcons.Default.PlayArrow,
                        contentDescription = "Play Playlist",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(if (is3Col) 18.dp else 24.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EditorialSongCard(
    track: Track,
    showFormatBadge: Boolean,
    onPlayNext: () -> Unit,
    onMoreClick: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    quickAction: AllSongsQuickAction = AllSongsQuickAction.PLAY_NEXT,
    isLiked: Boolean = false,
    isSelected: Boolean = false,
    isPlaying: Boolean = false,
    onLongClick: (() -> Unit)? = null
) {
    val cardShape = RoundedCornerShape(18.dp)
    val bgColor = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        isPlaying -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Surface(
        shape = cardShape,
        color = bgColor,
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PreviewArtwork(
                artworkUri = track.artworkUri,
                fallbackIcon = PrismIcons.Default.MusicNote,
                iconSize = 32.dp,
                modifier = Modifier.size(80.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = track.title.ifBlank { "Untitled" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track.artist.ifBlank { "Unknown Artist" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (showFormatBadge) {
                    val fmt = track.format.ifBlank { "FLAC" }.uppercase()
                    Spacer(Modifier.height(4.dp))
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
            }
            Spacer(Modifier.width(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                var feedbackNonce by remember { mutableStateOf(0) }
                var showCheck by remember { mutableStateOf(false) }
                LaunchedEffect(feedbackNonce) {
                    if (feedbackNonce > 0) {
                        showCheck = true
                        delay(750L)
                        showCheck = false
                    }
                }
                val isQueueFeedbackAction =
                    quickAction == AllSongsQuickAction.ADD_TO_QUEUE ||
                    quickAction == AllSongsQuickAction.PLAY_NEXT
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (isQueueFeedbackAction) {
                                feedbackNonce++
                            }
                            onPlayNext()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val quickIcon = when {
                        isQueueFeedbackAction && showCheck -> PrismIcons.Default.Check
                        quickAction == AllSongsQuickAction.FAVORITE -> {
                            if (isLiked) PrismIcons.Default.Favorite else PrismIcons.Default.FavoriteBorder
                        }
                        quickAction == AllSongsQuickAction.ADD_TO_QUEUE -> PrismIcons.AutoMirrored.QueueMusic
                        else -> PrismIcons.AutoMirrored.PlaylistAdd
                    }
                    val quickTint = when {
                        isQueueFeedbackAction && showCheck -> MaterialTheme.colorScheme.primary
                        quickAction == AllSongsQuickAction.FAVORITE && isLiked -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val quickDesc = when (quickAction) {
                        AllSongsQuickAction.FAVORITE -> if (isLiked) "Remove from favorites" else "Add to favorites"
                        AllSongsQuickAction.ADD_TO_QUEUE -> "Add to queue"
                        AllSongsQuickAction.PLAY_NEXT -> "Play next"
                    }
                    Icon(
                        imageVector = quickIcon,
                        contentDescription = quickDesc,
                        tint = quickTint,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onMoreClick),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = PrismIcons.Default.MoreVert,
                        contentDescription = "More options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EditorialCollectionCard(
    title: String,
    subtitle: String,
    metaText: String? = null,
    artworkUri: String? = null,
    isCircular: Boolean = false,
    fallbackIcon: ImageVector = PrismIcons.Default.MusicNote,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null
) {
    val cardShape = RoundedCornerShape(18.dp)
    Surface(
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PreviewArtwork(
                artworkUri = artworkUri,
                fallbackIcon = fallbackIcon,
                isCircular = isCircular,
                iconSize = 30.dp,
                modifier = Modifier.size(76.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = title.ifBlank { "Untitled" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!metaText.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}
