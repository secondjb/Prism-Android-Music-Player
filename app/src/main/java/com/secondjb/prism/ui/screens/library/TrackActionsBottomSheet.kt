package com.secondjb.prism.ui.screens.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.secondjb.prism.core.metadata.ArtistNameParser
import com.secondjb.prism.core.stats.EntityListeningStats
import com.secondjb.prism.core.stats.ListeningStatsRepository
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.components.ClickableArtistLinks
import com.secondjb.prism.ui.icons.PrismIcons
import com.secondjb.prism.ui.theme.DefaultTrackActionRows
import com.secondjb.prism.ui.theme.DefaultTrackActionsOrder
import com.secondjb.prism.ui.theme.EmptyTrackActionSlot
import com.secondjb.prism.ui.theme.PillShape
import java.text.NumberFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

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
    actionRows: List<List<String>>? = null,
    hiddenActionIds: Set<String> = emptySet()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Options, 1 = Info
    var showEditSplitDialog by remember { mutableStateOf(false) }
    var loadedStats by remember(track.id) { mutableStateOf(trackStats) }
    val effectiveArtists = remember(track, resolvedArtists) {
        if (resolvedArtists.isNotEmpty()) resolvedArtists else ArtistNameParser.resolveTrackArtists(track)
    }

    LaunchedEffect(track.id, trackStats) {
        if (trackStats != null) {
            loadedStats = trackStats
        } else {
            loadedStats = ListeningStatsRepository(context).getTrackStats(track.title, track.artist)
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

            // Animated Tab Content (bounded so bottom Options | Info bar is ALWAYS pinned on-screen)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
            ) {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                    label = "trackSheetTab"
                ) { tab ->
                    if (tab == 0) {
                        TrackOptionsTab(
                            isInPlaylist = isInPlaylist,
                            visibleActionIds = visibleActionIds,
                            actionRows = actionRows,
                            hiddenActionIds = hiddenActionIds,
                            onPlayNow = onPlayNow,
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue,
                            onAddToPlaylist = onAddToPlaylist,
                            onRemoveFromPlaylist = onRemoveFromPlaylist,
                            onGoToQueue = onGoToQueue,
                            onGoToAlbum = { onGoToAlbum(track.album) },
                            onGoToArtist = {
                                effectiveArtists.firstOrNull()?.let(onGoToArtist)
                            },
                            onDismiss = onDismiss
                        )
                    } else {
                        TrackInfoTab(
                            track = track,
                            trackStats = loadedStats,
                            hasManualSplitOverride = hasManualSplitOverride,
                            effectiveArtists = effectiveArtists,
                            onOpenTrackStats = onOpenTrackStats,
                            onGoToAlbum = onGoToAlbum,
                            onEditArtistSplit = if (onSaveArtistSplit != null && track.artist.isNotBlank()) {
                                { showEditSplitDialog = true }
                            } else null,
                            onDismiss = onDismiss
                        )
                    }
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

internal data class TrackActionTileSpec(
    val id: String,
    val icon: ImageVector,
    val label: String,
    val shortLabel: String,
    val containerColor: Color,
    val contentColor: Color
)

@Composable
internal fun resolveTrackActionSpec(rawId: String): TrackActionTileSpec? {
    val id = rawId.lowercase(Locale.ROOT)
    return when (id) {
        "play_now" -> TrackActionTileSpec(
            id = "play_now",
            icon = PrismIcons.Default.PlayArrow,
            label = "Play Now",
            shortLabel = "Play",
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
        "play_next" -> TrackActionTileSpec(
            id = "play_next",
            icon = PrismIcons.Default.SkipNext,
            label = "Play Next",
            shortLabel = "Next",
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        )
        "add_to_playlist" -> TrackActionTileSpec(
            id = "add_to_playlist",
            icon = PrismIcons.Default.PlaylistAdd,
            label = "Add to Playlist",
            shortLabel = "Playlist",
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
        )
        "add_to_queue" -> TrackActionTileSpec(
            id = "add_to_queue",
            icon = PrismIcons.AutoMirrored.QueueMusic,
            label = "Add to Queue",
            shortLabel = "Queue",
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
        "remove_from_playlist", "delete" -> TrackActionTileSpec(
            id = id,
            icon = PrismIcons.Default.Delete,
            label = "Remove",
            shortLabel = "Remove",
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        )
        "go_to_queue" -> TrackActionTileSpec(
            id = "go_to_queue",
            icon = PrismIcons.AutoMirrored.List,
            label = "Go to Queue",
            shortLabel = "Go Queue",
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
        "go_to_album" -> TrackActionTileSpec(
            id = "go_to_album",
            icon = PrismIcons.Default.Album,
            label = "Go to Album",
            shortLabel = "Album",
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
        "go_to_artist" -> TrackActionTileSpec(
            id = "go_to_artist",
            icon = PrismIcons.Default.Person,
            label = "Go to Artist",
            shortLabel = "Artist",
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
        else -> null
    }
}

@Composable
fun TrackActionGrid(
    actionIds: List<String>,
    hiddenIds: Set<String> = emptySet(),
    isInPlaylist: Boolean = false,
    onActionClick: (String) -> Unit,
    onActionDoubleClick: ((String) -> Unit)? = null,
    selectedActionId: String? = null,
    modifier: Modifier = Modifier
) {
    val rows = remember(actionIds) { actionIds.chunked(2) }
    TrackActionGrid(
        rows = rows,
        hiddenIds = hiddenIds,
        isInPlaylist = isInPlaylist,
        onActionClick = onActionClick,
        onActionDoubleClick = onActionDoubleClick,
        selectedActionId = selectedActionId,
        modifier = modifier
    )
}

@JvmName("TrackActionGridByRows")
@Composable
fun TrackActionGrid(
    rows: List<List<String>>,
    hiddenIds: Set<String> = emptySet(),
    isInPlaylist: Boolean = false,
    onActionClick: (String) -> Unit,
    onActionDoubleClick: ((String) -> Unit)? = null,
    selectedActionId: String? = null,
    modifier: Modifier = Modifier
) {
    val normalizedHidden = remember(hiddenIds) { hiddenIds.map { it.lowercase(Locale.ROOT) }.toSet() }
    val normalizedSelected = selectedActionId?.lowercase(Locale.ROOT)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        rows.forEach { rawRow ->
            val seen = mutableSetOf<String>()
            val rowSlots = rawRow.take(4).map { rawId ->
                val id = rawId.lowercase(Locale.ROOT)
                if (rawId.equals(EmptyTrackActionSlot, ignoreCase = true)) {
                    null
                } else if (seen.add(id) &&
                    id !in normalizedHidden &&
                    ((id != "remove_from_playlist" && id != "delete") || isInPlaylist)
                ) {
                    resolveTrackActionSpec(id)
                } else {
                    null
                }
            }

            if (rowSlots.any { it != null }) {
                val isCompact = rowSlots.size >= 3
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (isCompact) 8.dp else 10.dp)
                ) {
                    rowSlots.forEach { spec ->
                        if (spec == null) {
                            Spacer(modifier = Modifier.weight(1f))
                        } else {
                            ExpressiveActionTile(
                                icon = spec.icon,
                                label = if (isCompact) spec.shortLabel else spec.label,
                                containerColor = spec.containerColor,
                                contentColor = spec.contentColor,
                                selected = normalizedSelected == spec.id,
                                compact = isCompact,
                                onClick = { onActionClick(spec.id) },
                                onDoubleClick = onActionDoubleClick?.let { cb -> { cb(spec.id) } },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackOptionsTab(
    isInPlaylist: Boolean,
    visibleActionIds: List<String>,
    actionRows: List<List<String>>?,
    hiddenActionIds: Set<String>,
    onPlayNow: (() -> Unit)?,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRemoveFromPlaylist: (() -> Unit)?,
    onGoToQueue: () -> Unit,
    onGoToAlbum: () -> Unit,
    onGoToArtist: () -> Unit,
    onDismiss: () -> Unit
) {
    val effectiveRows = remember(actionRows, visibleActionIds, isInPlaylist, onRemoveFromPlaylist) {
        val baseRows = when {
            !actionRows.isNullOrEmpty() -> actionRows
            visibleActionIds.isNotEmpty() -> visibleActionIds.chunked(2)
            else -> DefaultTrackActionRows
        }
        val hasRemove = baseRows.flatten().any {
            it.equals("remove_from_playlist", ignoreCase = true) || it.equals("delete", ignoreCase = true)
        }
        if (isInPlaylist && onRemoveFromPlaylist != null && !hasRemove) {
            baseRows + listOf(listOf("remove_from_playlist"))
        } else {
            baseRows
        }
    }

    TrackActionGrid(
        rows = effectiveRows,
        hiddenIds = hiddenActionIds,
        isInPlaylist = isInPlaylist && onRemoveFromPlaylist != null,
        onActionClick = { actionId ->
            when (actionId.lowercase(Locale.ROOT)) {
                "play_now" -> {
                    onPlayNow?.invoke() ?: onPlayNext()
                    onDismiss()
                }
                "play_next" -> {
                    onPlayNext()
                    onDismiss()
                }
                "add_to_playlist" -> {
                    onDismiss()
                    onAddToPlaylist()
                }
                "add_to_queue" -> {
                    onAddToQueue()
                    onDismiss()
                }
                "remove_from_playlist", "delete" -> {
                    onDismiss()
                    onRemoveFromPlaylist?.invoke()
                }
                "go_to_queue" -> {
                    onDismiss()
                    onGoToQueue()
                }
                "go_to_album" -> {
                    onDismiss()
                    onGoToAlbum()
                }
                "go_to_artist" -> {
                    onDismiss()
                    onGoToArtist()
                }
            }
        },
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExpressiveActionTile(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    selected: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(if (compact) 16.dp else 20.dp)
    Surface(
        shape = shape,
        color = containerColor,
        modifier = modifier
            .height(if (compact) 76.dp else 84.dp)
            .clip(shape)
            .then(
                if (selected) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
                } else Modifier
            )
            .combinedClickable(
                onClick = onClick,
                onDoubleClick = onDoubleClick
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 6.dp else 12.dp, vertical = if (compact) 8.dp else 10.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(if (compact) 22.dp else 24.dp)
            )
            Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
            Text(
                text = label,
                style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val statsShortDateParser: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
private val statsShortDateOutput: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)

private fun formatShortStatDate(raw: String?): String {
    if (raw.isNullOrBlank()) return "—"
    return try {
        LocalDateTime.parse(raw, statsShortDateParser)
            .atZone(ZoneOffset.UTC)
            .withZoneSameInstant(ZoneId.systemDefault())
            .format(statsShortDateOutput)
    } catch (_: Exception) {
        raw.take(10)
    }
}

private fun formatListenedDuration(totalSeconds: Long): String {
    if (totalSeconds <= 0L) return "0m"
    val totalMinutes = totalSeconds / 60L
    return when {
        totalMinutes >= 60L -> {
            val hours = totalMinutes / 60L
            val mins = totalMinutes % 60L
            "${hours}h ${mins}m"
        }
        totalMinutes > 0L -> "${totalMinutes}m"
        else -> "${totalSeconds}s"
    }
}

@Composable
private fun StatMetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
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
    onGoToAlbum: (String) -> Unit,
    onEditArtistSplit: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val scrollState = rememberScrollState()
    val numberFormatter = remember { NumberFormat.getIntegerInstance(Locale.US) }
    val playsText = numberFormatter.format(trackStats?.totalPlays ?: 0)
    val timeText = formatListenedDuration(trackStats?.totalSeconds ?: 0L)
    val firstPlayedText = formatShortStatDate(trackStats?.firstPlayedAt)
    val lastPlayedText = formatShortStatDate(trackStats?.lastPlayedAt)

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

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(androidx.compose.foundation.layout.IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SpecMiniTile(
                            label = "Format",
                            value = track.format.uppercase(),
                            modifier = Modifier
                                .weight(0.82f)
                                .fillMaxHeight()
                        )
                        SpecMiniTile(
                            label = "Sample Rate",
                            value = if (track.sampleRate % 1000 == 0) "${track.sampleRate / 1000} kHz" else "${track.sampleRate} Hz",
                            modifier = Modifier
                                .weight(1.24f)
                                .fillMaxHeight()
                        )
                        SpecMiniTile(
                            label = "Bit Depth",
                            value = if (track.bitDepth > 0) "${track.bitDepth}-bit" else "Standard",
                            modifier = Modifier
                                .weight(0.94f)
                                .fillMaxHeight()
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(androidx.compose.foundation.layout.IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SpecMiniTile(
                            label = "Bitrate",
                            value = if (track.bitRateKbps != null && track.bitRateKbps > 0) "${track.bitRateKbps} kbps" else "Lossless / VBR",
                            modifier = Modifier
                                .weight(1.15f)
                                .fillMaxHeight()
                        )
                        SpecMiniTile(
                            label = "Channels",
                            value = if (track.channels == 2) "Stereo" else "${track.channels} ch",
                            modifier = Modifier
                                .weight(0.85f)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }

        // Card 2: Listening Stats (2x2 real stats grid, clickable when onOpenTrackStats != null)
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = PrismIcons.Default.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Listening Stats",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    if (onOpenTrackStats != null) {
                        Icon(
                            imageVector = PrismIcons.Default.ChevronRight,
                            contentDescription = "Open track stats",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatMetricCell(
                        label = "Streams",
                        value = playsText,
                        modifier = Modifier.weight(1f)
                    )
                    StatMetricCell(
                        label = "Time listened",
                        value = timeText,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatMetricCell(
                        label = "First played",
                        value = firstPlayedText,
                        modifier = Modifier.weight(1f)
                    )
                    StatMetricCell(
                        label = "Last played",
                        value = lastPlayedText,
                        modifier = Modifier.weight(1f)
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onDismiss()
                                onGoToAlbum(track.album)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Album",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = track.album,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = PrismIcons.Default.ChevronRight,
                            contentDescription = "Open album",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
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
private fun SpecMiniTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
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
