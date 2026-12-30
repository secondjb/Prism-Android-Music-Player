package com.secondjb.prism.ui.screens.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.secondjb.prism.core.metadata.ArtistNameParser
import com.secondjb.prism.core.stats.EntityListeningStats
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.components.ClickableArtistLinks
import com.secondjb.prism.ui.icons.PrismIcons
import com.secondjb.prism.ui.theme.DefaultTrackActionsOrder
import com.secondjb.prism.ui.theme.PillShape

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackActionsBottomSheet(
    track: Track,
    isInPlaylist: Boolean = false,
    resolvedArtists: List<String> = emptyList(),
    hasManualSplitOverride: Boolean = false,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onGoToQueue: () -> Unit = {},
    onGoToAlbum: (String) -> Unit = {},
    onGoToArtist: (String) -> Unit = {},
    onSaveArtistSplit: ((Track, List<String>, Boolean) -> Unit)? = null,
    onClearArtistSplit: ((Track) -> Unit)? = null,
    onPlayNow: (() -> Unit)? = null,
    onOpenTrackStats: ((Track) -> Unit)? = null,
    trackStats: EntityListeningStats? = null,
    visibleActionIds: List<String> = DefaultTrackActionsOrder,
    hiddenActionIds: Set<String> = emptySet()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Options, 1 = Info
    var showEditSplitDialog by remember { mutableStateOf(false) }
    val effectiveArtists = remember(track, resolvedArtists) {
        if (resolvedArtists.isNotEmpty()) resolvedArtists else ArtistNameParser.resolveTrackArtists(track)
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
                .padding(bottom = 24.dp)
        ) {
            // Clean Track Header (NO Edit / Share buttons)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    AsyncImage(
                        model = track.artworkUri,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }

                Spacer(Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                    )
                    ClickableArtistLinks(
                        artists = effectiveArtists,
                        fallbackText = track.artist,
                        onArtistClick = { artistName ->
                            onDismiss()
                            onGoToArtist(artistName)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = track.audioFormatInfo.displayBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Animated Tab Content
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                },
                label = "trackSheetTab"
            ) { tab ->
                if (tab == 0) {
                    TrackOptionsTab(
                        track = track,
                        effectiveArtists = effectiveArtists,
                        isInPlaylist = isInPlaylist,
                        onPlayNext = onPlayNext,
                        onAddToQueue = onAddToQueue,
                        onAddToPlaylist = onAddToPlaylist,
                        onRemoveFromPlaylist = onRemoveFromPlaylist,
                        onGoToQueue = onGoToQueue,
                        onGoToAlbum = onGoToAlbum,
                        onGoToArtist = onGoToArtist,
                        onDismiss = onDismiss,
                        hiddenActionIds = hiddenActionIds
                    )
                } else {
                    TrackInfoTab(
                        track = track,
                        trackStats = trackStats,
                        hasManualSplitOverride = hasManualSplitOverride,
                        effectiveArtists = effectiveArtists,
                        onOpenTrackStats = onOpenTrackStats,
                        onEditArtistSplit = if (onSaveArtistSplit != null && track.artist.isNotBlank()) {
                            { showEditSplitDialog = true }
                        } else null,
                        onDismiss = onDismiss
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Bottom Recessed Segmented Toggle Pill
            Surface(
                shape = PillShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SheetSegmentButton(
                        label = "Options",
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.weight(1f)
                    )
                    SheetSegmentButton(
                        label = "Info",
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (showEditSplitDialog && onSaveArtistSplit != null) {
        ArtistSplitOverrideDialog(
            track = track,
            currentArtists = effectiveArtists,
            hasManualOverride = hasManualSplitOverride,
            onSave = { newArtists, applyToAll ->
                onSaveArtistSplit(track, newArtists, applyToAll)
                showEditSplitDialog = false
                onDismiss()
            },
            onReset = if (onClearArtistSplit != null) {
                {
                    onClearArtistSplit(track)
                    showEditSplitDialog = false
                    onDismiss()
                }
            } else null,
            onDismiss = {
                showEditSplitDialog = false
            }
        )
    }
}

@Composable
private fun SheetSegmentButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = tween(180),
        label = "segmentBg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(180),
        label = "segmentFg"
    )
    Surface(
        shape = PillShape,
        color = bgColor,
        modifier = modifier
            .fillMaxSize()
            .clip(PillShape)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackOptionsTab(
    track: Track,
    effectiveArtists: List<String>,
    isInPlaylist: Boolean,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRemoveFromPlaylist: (() -> Unit)?,
    onGoToQueue: () -> Unit,
    onGoToAlbum: (String) -> Unit,
    onGoToArtist: (String) -> Unit,
    onDismiss: () -> Unit,
    hiddenActionIds: Set<String>
) {
    val showPlayNext = "PLAY_NEXT" !in hiddenActionIds
    val showAddToQueue = "ADD_TO_QUEUE" !in hiddenActionIds
    val showAddToPlaylist = "ADD_TO_PLAYLIST" !in hiddenActionIds
    val showRemove = isInPlaylist && onRemoveFromPlaylist != null && "DELETE" !in hiddenActionIds
    val showAlbum = track.album.isNotBlank() && "GO_TO_ALBUM" !in hiddenActionIds
    val showArtist = effectiveArtists.isNotEmpty() && track.artist.isNotBlank() && "GO_TO_ARTIST" !in hiddenActionIds

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Row 1 (Primary): Play Next + Add to Queue
        if (showPlayNext || showAddToQueue) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (showPlayNext) {
                    ExpressiveActionTile(
                        icon = PrismIcons.Default.SkipNext,
                        label = "Play Next",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = {
                            onPlayNext()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (showAddToQueue) {
                    ExpressiveActionTile(
                        icon = PrismIcons.AutoMirrored.QueueMusic,
                        label = "Add to Queue",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        onClick = {
                            onAddToQueue()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Row 2 (Library): Add to Playlist + Go to Queue / Remove from Playlist
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showAddToPlaylist) {
                ExpressiveActionTile(
                    icon = PrismIcons.Default.PlaylistAdd,
                    label = "Add to Playlist",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = {
                        onDismiss()
                        onAddToPlaylist()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
            if (showRemove) {
                ExpressiveActionTile(
                    icon = PrismIcons.Default.Delete,
                    label = "Remove",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    onClick = {
                        onDismiss()
                        onRemoveFromPlaylist?.invoke()
                    },
                    modifier = Modifier.weight(1f)
                )
            } else {
                ExpressiveActionTile(
                    icon = PrismIcons.AutoMirrored.List,
                    label = "Go to Queue",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        onDismiss()
                        onGoToQueue()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Row 3 (Navigation Pills): Album + Artist(s)
        if (showAlbum || showArtist) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showAlbum) {
                    NavPillButton(
                        icon = PrismIcons.Default.Album,
                        label = track.album,
                        onClick = {
                            onDismiss()
                            onGoToAlbum(track.album)
                        }
                    )
                }
                if (showArtist) {
                    effectiveArtists.forEach { artistName ->
                        NavPillButton(
                            icon = PrismIcons.Default.Person,
                            label = artistName,
                            onClick = {
                                onDismiss()
                                onGoToArtist(artistName)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpressiveActionTile(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        modifier = modifier
            .height(84.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NavPillButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = PillShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .clip(PillShape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackInfoTab(
    track: Track,
    trackStats: EntityListeningStats?,
    hasManualSplitOverride: Boolean,
    effectiveArtists: List<String>,
    onOpenTrackStats: ((Track) -> Unit)?,
    onEditArtistSplit: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Card 1: Audio Specs
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = PrismIcons.Default.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Audio Specs",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SpecMiniTile(label = "Format", value = track.format.uppercase())
                    SpecMiniTile(
                        label = "Sample Rate",
                        value = if (track.sampleRate % 1000 == 0) "${track.sampleRate / 1000} kHz" else "${track.sampleRate} Hz"
                    )
                    SpecMiniTile(
                        label = "Bit Depth",
                        value = if (track.bitDepth > 0) "${track.bitDepth}-bit" else "Standard"
                    )
                    SpecMiniTile(
                        label = "Bitrate",
                        value = if (track.bitRateKbps != null && track.bitRateKbps > 0) "${track.bitRateKbps} kbps" else "Lossless / VBR"
                    )
                    SpecMiniTile(
                        label = "Channels",
                        value = if (track.channels == 2) "Stereo" else "${track.channels} ch"
                    )
                }
            }
        }

        // Card 2: Listening Stats (clickable when onOpenTrackStats != null)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .then(
                    if (onOpenTrackStats != null) {
                        Modifier.clickable {
                            onDismiss()
                            onOpenTrackStats(track)
                        }
                    } else Modifier
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = PrismIcons.Default.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Listening Stats",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (trackStats != null && trackStats.totalPlays > 0) {
                        val totalMins = trackStats.totalSeconds / 60L
                        val timeText = if (totalMins >= 60) "${totalMins / 60}h ${totalMins % 60}m" else "${totalMins}m"
                        val lastText = trackStats.lastPlayedAt?.let { " • Last: $it" } ?: ""
                        Text(
                            text = "${trackStats.totalPlays} play${if (trackStats.totalPlays != 1) "s" else ""} • $timeText$lastText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = "No plays logged yet",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (onOpenTrackStats != null) {
                    Icon(
                        imageVector = PrismIcons.Default.ChevronRight,
                        contentDescription = "Open track stats",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Card 3: Track & File Metadata
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = PrismIcons.Default.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Track & File",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (track.album.isNotBlank()) {
                    InfoField(label = "Album", value = track.album)
                }
                InfoField(
                    label = "Duration",
                    value = "${track.durationSecs / 60}:${(track.durationSecs % 60).toString().padStart(2, '0')}"
                )
                if (!track.filePath.isNullOrBlank()) {
                    Column {
                        Text(
                            text = "File Path",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = track.filePath,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (onEditArtistSplit != null) {
                    Spacer(Modifier.height(2.dp))
                    FilledTonalButton(
                        onClick = onEditArtistSplit,
                        shape = PillShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = PrismIcons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (hasManualSplitOverride) {
                                "Edit Artist Split (${effectiveArtists.size})"
                            } else {
                                "Edit Artist Split"
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpecMiniTile(label: String, value: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SongInfoDialog(
    track: Track,
    resolvedArtists: List<String> = emptyList(),
    onGoToArtist: ((String) -> Unit)? = null,
    onEditArtistSplit: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val scrollState = rememberScrollState()
    val effectiveArtists = remember(track, resolvedArtists) {
        if (resolvedArtists.isNotEmpty()) resolvedArtists else ArtistNameParser.resolveTrackArtists(track)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(PrismIcons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Song Info", style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                InfoField(label = "Title", value = track.title)
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (effectiveArtists.size > 1) "Artists" else "Artist",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (onEditArtistSplit != null) {
                            TextButton(
                                onClick = onEditArtistSplit,
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("Edit Split", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    if (onGoToArtist != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            effectiveArtists.forEach { artistName ->
                                SuggestionChip(
                                    onClick = { onGoToArtist(artistName) },
                                    label = { Text(artistName) }
                                )
                            }
                        }
                    } else {
                        Text(
                            text = effectiveArtists.joinToString(", "),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                if (!track.albumArtist.isNullOrBlank()) {
                    InfoField(label = "Album Artist", value = track.albumArtist)
                }
                InfoField(label = "Album", value = track.album)
                InfoField(
                    label = "Duration",
                    value = "${track.durationSecs / 60}:${(track.durationSecs % 60).toString().padStart(2, '0')}"
                )
                InfoField(label = "Format / Codec", value = track.format.uppercase())
                InfoField(
                    label = "Sample Rate",
                    value = if (track.sampleRate % 1000 == 0) "${track.sampleRate / 1000} kHz" else "${track.sampleRate} Hz"
                )
                InfoField(label = "Bit Depth", value = if (track.bitDepth > 0) "${track.bitDepth}-bit" else "Standard")
                InfoField(
                    label = "Bitrate",
                    value = if (track.bitRateKbps != null && track.bitRateKbps > 0) "${track.bitRateKbps} kbps" else "Variable / Lossless"
                )
                InfoField(label = "Channels", value = if (track.channels == 2) "Stereo (2 ch)" else "${track.channels} ch")
                if (track.year != null && track.year > 0) {
                    InfoField(label = "Year", value = "${track.year}")
                }
                if (track.genre != null && track.genre.isNotBlank()) {
                    InfoField(label = "Genre", value = track.genre)
                }
                if (track.filePath != null && track.filePath.isNotBlank()) {
                    InfoField(label = "File Path", value = track.filePath)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun ArtistSplitOverrideDialog(
    track: Track,
    currentArtists: List<String>,
    hasManualOverride: Boolean,
    onSave: (artists: List<String>, applyToAllWithSameRawArtist: Boolean) -> Unit,
    onReset: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var editorText by remember(track.id, currentArtists) {
        mutableStateOf(currentArtists.joinToString("\n"))
    }
    var applyToAll by remember(track.id) { mutableStateOf(true) }

    val parsedPreview = remember(editorText) {
        editorText
            .split('\n', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
        title = { Text("Edit Artist Split") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Raw tag: ${track.artist}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Enter one artist per line (or separate with ';') so names containing commas stay intact.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { editorText = track.artist.trim() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Single Artist", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            editorText = ArtistNameParser.parseArtistString(track.artist).joinToString("\n")
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Auto Split", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                OutlinedTextField(
                    value = editorText,
                    onValueChange = { editorText = it },
                    label = { Text("Artists (1 per line)") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { applyToAll = !applyToAll }
                ) {
                    Checkbox(
                        checked = applyToAll,
                        onCheckedChange = { applyToAll = it }
                    )
                    Text(
                        text = "Apply to all songs with this exact artist tag",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasManualOverride && onReset != null) {
                    TextButton(onClick = onReset) {
                        Text("Reset")
                    }
                }
                Button(
                    onClick = {
                        if (parsedPreview.isNotEmpty()) {
                            onSave(parsedPreview, applyToAll)
                        }
                    },
                    enabled = parsedPreview.isNotEmpty()
                ) {
                    Text("Save")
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
private fun InfoField(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}
