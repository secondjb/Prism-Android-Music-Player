package com.secondjb.prism.ui.screens.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.icons.PrismIcons
import com.secondjb.prism.ui.theme.CollectionViewStyle
import com.secondjb.prism.ui.theme.PillShape
import com.secondjb.prism.ui.theme.SongsViewStyle

data class CollectionPreviewItem(
    val title: String,
    val subtitle: String,
    val artworkUri: String? = null,
    val isCircular: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryDisplayStyleSheet(
    currentStyle: SongsViewStyle,
    previewTracks: List<Track> = emptyList(),
    showFormatBadge: Boolean = true,
    onToggleShowFormatBadge: (Boolean) -> Unit = {},
    onSelectStyle: (SongsViewStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val previewItems = remember(previewTracks) {
        val real = previewTracks.take(2)
        when (real.size) {
            2 -> real.map {
                PreviewTrackData(
                    title = it.title.ifBlank { "Untitled" },
                    artist = it.artist.ifBlank { "Unknown Artist" },
                    album = it.album.ifBlank { "Single" },
                    format = it.format.ifBlank { "FLAC" }.uppercase(),
                    artworkUri = it.artworkUri
                )
            }
            1 -> listOf(
                real[0].let {
                    PreviewTrackData(
                        title = it.title.ifBlank { "Untitled" },
                        artist = it.artist.ifBlank { "Unknown Artist" },
                        album = it.album.ifBlank { "Single" },
                        format = it.format.ifBlank { "FLAC" }.uppercase(),
                        artworkUri = it.artworkUri
                    )
                },
                PreviewTrackData("Glass Horizon", "Kenji Sato", "Still Water", "WAV", null)
            )
            else -> listOf(
                PreviewTrackData("Midnight Echoes", "Luna Vance", "Velvet Transit", "FLAC", null),
                PreviewTrackData("Glass Horizon", "Kenji Sato", "Still Water", "WAV", null)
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

            // Live Preview Card (no style name pill above preview)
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
                                    previewItems.forEach { item ->
                                        PreviewListRow(
                                            title = item.title,
                                            subtitle = item.artist,
                                            artworkUri = item.artworkUri,
                                            artSize = 40.dp,
                                            compact = true
                                        )
                                    }
                                }
                            }
                            SongsViewStyle.COMFORTABLE_LIST -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    previewItems.forEach { item ->
                                        PreviewListRow(
                                            title = item.title,
                                            subtitle = item.artist,
                                            artworkUri = item.artworkUri,
                                            artSize = 52.dp,
                                            compact = false
                                        )
                                    }
                                }
                            }
                            SongsViewStyle.EDITORIAL_CARD -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    previewItems.forEach { item ->
                                        PreviewEditorialCard(
                                            title = item.title,
                                            artist = item.artist,
                                            album = item.album,
                                            format = item.format,
                                            artworkUri = item.artworkUri,
                                            showFormatBadge = showBadge
                                        )
                                    }
                                }
                            }
                            SongsViewStyle.GRID_2COL -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    previewItems.forEach { item ->
                                        PreviewGridCard(
                                            title = item.title,
                                            subtitle = item.artist,
                                            artworkUri = item.artworkUri,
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

            // Options List (no AI subtitles — crisp title + icon only)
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

            // Show format badge toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onToggleShowFormatBadge(!showFormatBadge) }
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
                    onCheckedChange = onToggleShowFormatBadge
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryCollectionDisplayStyleSheet(
    title: String,
    currentStyle: CollectionViewStyle,
    previewItems: List<CollectionPreviewItem>,
    fallbackIcon: ImageVector,
    onSelectStyle: (CollectionViewStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val resolvedItems = remember(previewItems) {
        when {
            previewItems.size >= 2 -> previewItems.take(2)
            previewItems.size == 1 -> listOf(
                previewItems[0],
                CollectionPreviewItem("Favorites", "12 tracks", null, previewItems[0].isCircular)
            )
            else -> listOf(
                CollectionPreviewItem("Midnight Mix", "18 tracks", null, false),
                CollectionPreviewItem("Still Water", "9 tracks", null, false)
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
                text = "$title Display Style",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(14.dp))

            // Live Preview Card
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
                        when (style) {
                            CollectionViewStyle.COMPACT_LIST -> {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    resolvedItems.forEach { item ->
                                        PreviewListRow(
                                            title = item.title,
                                            subtitle = item.subtitle,
                                            artworkUri = item.artworkUri,
                                            artSize = 40.dp,
                                            compact = true,
                                            isCircular = item.isCircular,
                                            fallbackIcon = fallbackIcon
                                        )
                                    }
                                }
                            }
                            CollectionViewStyle.COMFORTABLE_LIST -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    resolvedItems.forEach { item ->
                                        PreviewListRow(
                                            title = item.title,
                                            subtitle = item.subtitle,
                                            artworkUri = item.artworkUri,
                                            artSize = 52.dp,
                                            compact = false,
                                            isCircular = item.isCircular,
                                            fallbackIcon = fallbackIcon
                                        )
                                    }
                                }
                            }
                            CollectionViewStyle.GRID_2COL -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    resolvedItems.forEach { item ->
                                        PreviewGridCard(
                                            title = item.title,
                                            subtitle = item.subtitle,
                                            artworkUri = item.artworkUri,
                                            isCircular = item.isCircular,
                                            fallbackIcon = fallbackIcon,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                            CollectionViewStyle.GRID_3COL -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    resolvedItems.forEach { item ->
                                        PreviewGridCard(
                                            title = item.title,
                                            subtitle = item.subtitle,
                                            artworkUri = item.artworkUri,
                                            isCircular = item.isCircular,
                                            fallbackIcon = fallbackIcon,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CollectionViewStyle.entries.forEach { style ->
                    val icon = when (style) {
                        CollectionViewStyle.COMPACT_LIST -> PrismIcons.AutoMirrored.ViewList
                        CollectionViewStyle.COMFORTABLE_LIST -> PrismIcons.AutoMirrored.ViewList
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

private data class PreviewTrackData(
    val title: String,
    val artist: String,
    val album: String,
    val format: String,
    val artworkUri: String?
)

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

@Composable
private fun PreviewListRow(
    title: String,
    subtitle: String,
    artworkUri: String?,
    artSize: Dp,
    compact: Boolean,
    isCircular: Boolean = false,
    fallbackIcon: ImageVector = PrismIcons.Default.MusicNote
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compact) 6.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PreviewArtwork(
                artworkUri = artworkUri,
                fallbackIcon = fallbackIcon,
                isCircular = isCircular,
                iconSize = artSize * 0.45f,
                modifier = Modifier.size(artSize)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = PrismIcons.Default.MoreVert,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun PreviewEditorialCard(
    title: String,
    artist: String,
    album: String,
    format: String,
    artworkUri: String?,
    showFormatBadge: Boolean
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PreviewArtwork(
                artworkUri = artworkUri,
                fallbackIcon = PrismIcons.Default.MusicNote,
                iconSize = 28.dp,
                modifier = Modifier.size(64.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$artist • $album",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (showFormatBadge) {
                        Surface(
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = format,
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
                        modifier = Modifier.size(24.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = PrismIcons.Default.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = PrismIcons.AutoMirrored.QueueMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewGridCard(
    title: String,
    subtitle: String,
    artworkUri: String?,
    isCircular: Boolean = false,
    fallbackIcon: ImageVector = PrismIcons.Default.MusicNote,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            PreviewArtwork(
                artworkUri = artworkUri,
                fallbackIcon = fallbackIcon,
                isCircular = isCircular,
                iconSize = 28.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
