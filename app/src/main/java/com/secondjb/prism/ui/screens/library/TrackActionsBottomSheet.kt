package com.secondjb.prism.ui.screens.library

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.secondjb.prism.core.metadata.ArtistNameParser
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.components.ClickableArtistLinks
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
    onClearArtistSplit: ((Track) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showInfoDialog by remember { mutableStateOf(false) }
    var showEditSplitDialog by remember { mutableStateOf(false) }
    val effectiveArtists = remember(track, resolvedArtists) {
        if (resolvedArtists.isNotEmpty()) resolvedArtists else ArtistNameParser.resolveTrackArtists(track)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 36.dp)
        ) {
            // Track Header with Big Album Art
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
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
                    if (track.album.isNotBlank()) {
                        Text(
                            text = track.album,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                    ) {
                        Text(
                            text = track.audioFormatInfo.displayBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = DividerDefaults.color.copy(alpha = 0.5f)
            )

            // Actions List
            Column(modifier = Modifier.fillMaxWidth()) {
                ActionRowItem(
                    icon = Icons.Default.SkipNext,
                    title = "Play Next",
                    subtitle = "Insert track next in current queue",
                    onClick = {
                        onPlayNext()
                        onDismiss()
                    }
                )

                ActionRowItem(
                    icon = Icons.AutoMirrored.Filled.QueueMusic,
                    title = "Add to Queue",
                    subtitle = "Append track to custom playback queue",
                    onClick = {
                        onAddToQueue()
                        onDismiss()
                    }
                )

                ActionRowItem(
                    icon = Icons.Default.PlaylistAdd,
                    title = "Add to Playlist",
                    subtitle = "Save to favorites or custom playlists",
                    onClick = {
                        onDismiss()
                        onAddToPlaylist()
                    }
                )

                if (isInPlaylist && onRemoveFromPlaylist != null) {
                    ActionRowItem(
                        icon = Icons.Default.Delete,
                        title = "Remove from Playlist",
                        subtitle = "Remove this song from the current playlist",
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = {
                            onDismiss()
                            onRemoveFromPlaylist()
                        }
                    )
                }

                ActionRowItem(
                    icon = Icons.AutoMirrored.Filled.List,
                    title = "Go to Queue",
                    subtitle = "View and manage active playback queue",
                    onClick = {
                        onDismiss()
                        onGoToQueue()
                    }
                )

                if (track.album.isNotBlank()) {
                    ActionRowItem(
                        icon = Icons.Default.Album,
                        title = "Go to Album",
                        subtitle = track.album,
                        onClick = {
                            onDismiss()
                            onGoToAlbum(track.album)
                        }
                    )
                }

                if (effectiveArtists.isNotEmpty() && track.artist.isNotBlank()) {
                    if (effectiveArtists.size == 1) {
                        ActionRowItem(
                            icon = Icons.Default.Person,
                            title = "Go to Artist",
                            subtitle = effectiveArtists.first(),
                            onClick = {
                                onDismiss()
                                onGoToArtist(effectiveArtists.first())
                            }
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Person,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.width(16.dp))
                                Text(
                                    text = "Go to Artist",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 56.dp, top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                effectiveArtists.forEach { artistName ->
                                    SuggestionChip(
                                        onClick = {
                                            onDismiss()
                                            onGoToArtist(artistName)
                                        },
                                        label = {
                                            Text(
                                                text = artistName,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (onSaveArtistSplit != null && track.artist.isNotBlank()) {
                    ActionRowItem(
                        icon = Icons.Default.Edit,
                        title = "Edit Artist Split",
                        subtitle = if (hasManualSplitOverride) {
                            "Custom: ${effectiveArtists.joinToString(" • ")}"
                        } else {
                            "Adjust how multi-artist / comma names are split"
                        },
                        onClick = {
                            showEditSplitDialog = true
                        }
                    )
                }

                ActionRowItem(
                    icon = Icons.Default.Info,
                    title = "Song Info / Audio Details",
                    subtitle = "Codec, bit depth, sample rate & tags",
                    onClick = {
                        showInfoDialog = true
                    }
                )
            }
        }
    }

    if (showInfoDialog) {
        SongInfoDialog(
            track = track,
            resolvedArtists = effectiveArtists,
            onGoToArtist = { artistName ->
                showInfoDialog = false
                onDismiss()
                onGoToArtist(artistName)
            },
            onEditArtistSplit = if (onSaveArtistSplit != null) {
                {
                    showInfoDialog = false
                    showEditSplitDialog = true
                }
            } else null,
            onDismiss = {
                showInfoDialog = false
                onDismiss()
            }
        )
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
private fun ActionRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = tint
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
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
