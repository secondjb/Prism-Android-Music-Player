package com.secondjb.prism.ui.screens.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.secondjb.prism.core.stats.EntityListeningStats
import com.secondjb.prism.core.stats.ListeningStatsRepository
import com.secondjb.prism.core.stats.StatsFilterRange
import com.secondjb.prism.core.stats.StatsMetric
import com.secondjb.prism.core.stats.formatPeriodLabel
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.icons.PrismIcons
import com.secondjb.prism.ui.screens.main.MainUiState
import com.secondjb.prism.ui.theme.PillShape
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val statsIntFormat: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)
private fun formatCount(value: Int): String = statsIntFormat.format(value)
private fun formatCount(value: Long): String = statsIntFormat.format(value)

private fun formatStatsDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0L)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    return when {
        hours > 0 -> "${hours}h ${minutes}m"
        minutes > 0 -> "${minutes}m"
        else -> "${totalSeconds}s"
    }
}

private enum class StatsSectionTab(val label: String) {
    OVERVIEW("Overview"),
    TRACKS("Tracks"),
    ARTISTS("Artists"),
    ALBUMS("Albums")
}

private data class SelectedEntitySheetTarget(
    val type: String, // "track" | "artist" | "album"
    val title: String,
    val subtitle: String?,
    val artworkUri: String?,
    val matchedTrack: Track? = null,
    val fallbackPlays: Int = 0,
    val fallbackSeconds: Long = 0L
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    uiState: MainUiState,
    allTracks: List<Track>,
    onBackClick: () -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onSelectStatsRange: (StatsFilterRange) -> Unit,
    onMetricChange: (StatsMetric) -> Unit,
    onGoToArtist: (String) -> Unit,
    onGoToAlbum: (String) -> Unit,
    modifier: Modifier = Modifier,
    onStepStatsPeriod: (Int) -> Unit = {},
    statsRepository: ListeningStatsRepository? = null
) {
    val stats = uiState.aggregatedStats
    var selectedTab by remember { mutableStateOf(StatsSectionTab.OVERVIEW) }
    var sheetTarget by remember { mutableStateOf<SelectedEntitySheetTarget?>(null) }
    var timeFormatIndex by remember { mutableIntStateOf(0) } // 0=Hours, 1=Minutes, 2=Days, 3=% of year
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val switchTab: (StatsSectionTab) -> Unit = { tab ->
        selectedTab = tab
        coroutineScope.launch { listState.scrollToItem(0) }
    }

    val trackByTitleArtist = remember(allTracks) {
        HashMap<String, Track>(allTracks.size).apply {
            for (t in allTracks) {
                putIfAbsent("${t.title.lowercase()}\u0000${t.artist.lowercase()}", t)
            }
        }
    }
    val trackByTitle = remember(allTracks) {
        HashMap<String, Track>(allTracks.size).apply {
            for (t in allTracks) {
                putIfAbsent(t.title.lowercase(), t)
            }
        }
    }
    val artistArtMap = remember(allTracks) {
        HashMap<String, String>().apply {
            for (t in allTracks) {
                val art = t.artworkUri
                if (!art.isNullOrBlank()) putIfAbsent(t.artist.lowercase(), art)
            }
        }
    }
    val albumArtMap = remember(allTracks) {
        HashMap<String, String>().apply {
            for (t in allTracks) {
                val art = t.artworkUri
                if (!art.isNullOrBlank()) putIfAbsent(t.album.lowercase(), art)
            }
        }
    }

    val isTimeMetric = uiState.leaderboardMetric == StatsMetric.TIME
    val hourlyStreamValues = remember(stats.listeningHabitsHours) {
        stats.listeningHabitsHours.map { it.toFloat() }
    }
    val hourlyMinuteValues = remember(stats.listeningMinutesByHour) {
        stats.listeningMinutesByHour.map { it.toFloat() }
    }

    val totalHours = stats.totalListeningSeconds / 3600.0
    val totalMinutes = stats.totalListeningSeconds / 60L
    val totalDays = stats.totalListeningSeconds / 86400.0
    val percentOfYear = (stats.totalListeningSeconds / (365.25 * 86400.0)) * 100.0
    val (heroDurationValue, heroDurationLabel) = when (timeFormatIndex % 4) {
        0 -> String.format(Locale.US, "%,.1f", totalHours) to "Hours streamed"
        1 -> formatCount(totalMinutes) to "Minutes streamed"
        2 -> String.format(Locale.US, "%,.1f", totalDays) to "Days streamed"
        else -> {
            val formatted = if (percentOfYear < 1.0) {
                String.format(Locale.US, "%.2f%%", percentOfYear)
            } else {
                String.format(Locale.US, "%,.1f%%", percentOfYear)
            }
            formatted to "Of a year"
        }
    }

    val maxTrackValue = remember(stats.topSongsList, isTimeMetric) {
        stats.topSongsList.maxOfOrNull { if (isTimeMetric) it.listenedMs else it.count.toLong() }?.coerceAtLeast(1L) ?: 1L
    }
    val maxArtistValue = remember(stats.topArtistsList, isTimeMetric) {
        stats.topArtistsList.maxOfOrNull { if (isTimeMetric) it.listenedMs else it.count.toLong() }?.coerceAtLeast(1L) ?: 1L
    }
    val maxAlbumValue = remember(stats.topAlbumsList, isTimeMetric) {
        stats.topAlbumsList.maxOfOrNull { if (isTimeMetric) it.listenedMs else it.count.toLong() }?.coerceAtLeast(1L) ?: 1L
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Top Bar
            item(key = "stats_top_bar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(onClick = onBackClick) {
                            Icon(
                                imageVector = PrismIcons.AutoMirrored.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                        Text(
                            text = "Stats",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    // Compact Time | Plays segmented toggle pill
                    Surface(
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                    ) {
                        Row(
                            modifier = Modifier.padding(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(PillShape)
                                    .background(if (isTimeMetric) MaterialTheme.colorScheme.primary else Color.Transparent)
                                    .clickable { onMetricChange(StatsMetric.TIME) }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Time",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isTimeMetric) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(PillShape)
                                    .background(if (!isTimeMetric) MaterialTheme.colorScheme.primary else Color.Transparent)
                                    .clickable { onMetricChange(StatsMetric.PLAYS) }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Plays",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (!isTimeMetric) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 2. Internal Navigation Pill Tabs
            item(key = "stats_nav_tabs") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(StatsSectionTab.values()) { tab ->
                        val isSelected = selectedTab == tab
                        Surface(
                            onClick = { switchTab(tab) },
                            shape = PillShape,
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            // 3. Period Scrubber (scrolls naturally at top of content)
            item(key = "stats_period_scrubber") {
                PeriodScrubberBar(
                    selectedRange = uiState.selectedRange,
                    periodOffset = uiState.periodOffset,
                    onSelectRange = onSelectStatsRange,
                    onStepPeriod = onStepStatsPeriod
                )
            }

            when (selectedTab) {
                StatsSectionTab.OVERVIEW -> {
                    // 2-Column Hero Bento Stat Tiles
                    item(key = "hero_bento_row_1") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HeroBentoTile(
                                value = heroDurationValue,
                                label = heroDurationLabel,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onClick = { timeFormatIndex = (timeFormatIndex + 1) % 4 },
                                modifier = Modifier.weight(1f)
                            )
                            HeroBentoTile(
                                value = formatCount(stats.uniqueAlbumsCount),
                                label = "Different albums",
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    item(key = "hero_bento_row_2") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HeroBentoTile(
                                value = formatCount(stats.uniqueDaysStreamed),
                                label = "Days streamed",
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            HeroBentoTile(
                                value = formatCount(stats.totalTracksPlayed),
                                label = "Total streams",
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    item(key = "hero_bento_row_3") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HeroBentoTile(
                                value = formatCount(stats.avgStreamsPerDay.roundToInt()),
                                label = "Avg streams / day",
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.weight(1f)
                            )
                            HeroBentoTile(
                                value = formatCount(stats.avgMinutesPerDay.roundToInt()),
                                label = "Avg minutes / day",
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Daily Activity Bar Chart
                    item(key = "daily_activity_chart") {
                        DailyActivityBarChart(
                            dailySeries = stats.dailySeries,
                            showMinutes = isTimeMetric,
                            accentColor = if (isTimeMetric) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                        )
                    }

                    // Top Artists horizontal avatar strip
                    if (stats.topArtistsList.isNotEmpty()) {
                        item(key = "quick_top_artists") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Top artists",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Text(
                                        text = "See all",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clip(PillShape)
                                            .clickable { switchTab(StatsSectionTab.ARTISTS) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    itemsIndexed(
                                        items = stats.topArtistsList.take(8),
                                        key = { idx, item -> "quick_artist_${idx}_${item.name}" }
                                    ) { idx, item ->
                                        val art = item.artworkUri ?: artistArtMap[item.name.lowercase()]
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .width(74.dp)
                                                .clickable {
                                                    sheetTarget = SelectedEntitySheetTarget(
                                                        type = "artist",
                                                        title = item.name,
                                                        subtitle = "Artist",
                                                        artworkUri = art,
                                                        fallbackPlays = item.count,
                                                        fallbackSeconds = item.listenedMs / 1000L
                                                    )
                                                }
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(64.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (!art.isNullOrBlank()) {
                                                    AsyncImage(
                                                        model = art,
                                                        contentDescription = item.name,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = PrismIcons.Default.Person,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(28.dp)
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = "${idx + 1}. ${item.name}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Top 5 Tracks preview
                    if (stats.topSongsList.isNotEmpty()) {
                        item(key = "quick_top_tracks_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Top tracks",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "See all",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(PillShape)
                                        .clickable { switchTab(StatsSectionTab.TRACKS) }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        itemsIndexed(
                            items = stats.topSongsList.take(5),
                            key = { idx, item -> "quick_track_${idx}_${item.name}_${item.subtitle.orEmpty()}" }
                        ) { idx, item ->
                            val matched = if (item.subtitle != null) {
                                trackByTitleArtist["${item.name.lowercase()}\u0000${item.subtitle.lowercase()}"]
                            } else {
                                trackByTitle[item.name.lowercase()]
                            }
                            val art = item.artworkUri ?: matched?.artworkUri
                            val value = if (isTimeMetric) item.listenedMs else item.count.toLong()
                            LeaderboardProgressRow(
                                rank = idx + 1,
                                title = item.name,
                                subtitle = item.subtitle ?: "Unknown Artist",
                                artworkUri = art,
                                isCircle = false,
                                progressFraction = (value.toFloat() / maxTrackValue.toFloat()).coerceIn(0f, 1f),
                                primaryMetric = if (isTimeMetric) formatStatsDuration(item.listenedMs) else "${formatCount(item.count)} plays",
                                secondaryMetric = if (isTimeMetric) "${formatCount(item.count)} plays" else formatStatsDuration(item.listenedMs),
                                onClick = {
                                    sheetTarget = SelectedEntitySheetTarget(
                                        type = "track",
                                        title = item.name,
                                        subtitle = item.subtitle,
                                        artworkUri = art,
                                        matchedTrack = matched,
                                        fallbackPlays = item.count,
                                        fallbackSeconds = item.listenedMs / 1000L
                                    )
                                }
                            )
                        }
                    }

                    // 24h Radial Listening Clocks (full width, one per row, at bottom of Overview)
                    item(key = "listening_clocks_section") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "Listening clocks",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(top = 6.dp, start = 2.dp)
                            )
                            ListeningClockCanvas(
                                title = "Streams",
                                values = hourlyStreamValues,
                                accentColor = MaterialTheme.colorScheme.primary,
                                unitLabel = "streams",
                                modifier = Modifier.fillMaxWidth()
                            )
                            ListeningClockCanvas(
                                title = "Minutes streamed",
                                values = hourlyMinuteValues,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                unitLabel = "min",
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                StatsSectionTab.TRACKS -> {
                    if (stats.topSongsList.isEmpty()) {
                        item(key = "tracks_empty") {
                            EmptyLeaderboardState("No tracks played in this period")
                        }
                    } else {
                        itemsIndexed(
                            items = stats.topSongsList,
                            key = { idx, item -> "track_${idx}_${item.name}_${item.subtitle.orEmpty()}" }
                        ) { idx, item ->
                            val matched = if (item.subtitle != null) {
                                trackByTitleArtist["${item.name.lowercase()}\u0000${item.subtitle.lowercase()}"]
                            } else {
                                trackByTitle[item.name.lowercase()]
                            }
                            val art = item.artworkUri ?: matched?.artworkUri
                            val value = if (isTimeMetric) item.listenedMs else item.count.toLong()
                            LeaderboardProgressRow(
                                rank = idx + 1,
                                title = item.name,
                                subtitle = item.subtitle ?: "Unknown Artist",
                                artworkUri = art,
                                isCircle = false,
                                progressFraction = (value.toFloat() / maxTrackValue.toFloat()).coerceIn(0f, 1f),
                                primaryMetric = if (isTimeMetric) formatStatsDuration(item.listenedMs) else "${formatCount(item.count)} plays",
                                secondaryMetric = if (isTimeMetric) "${formatCount(item.count)} plays" else formatStatsDuration(item.listenedMs),
                                onClick = {
                                    sheetTarget = SelectedEntitySheetTarget(
                                        type = "track",
                                        title = item.name,
                                        subtitle = item.subtitle,
                                        artworkUri = art,
                                        matchedTrack = matched,
                                        fallbackPlays = item.count,
                                        fallbackSeconds = item.listenedMs / 1000L
                                    )
                                }
                            )
                        }
                    }
                }

                StatsSectionTab.ARTISTS -> {
                    if (stats.topArtistsList.isEmpty()) {
                        item(key = "artists_empty") {
                            EmptyLeaderboardState("No artists played in this period")
                        }
                    } else {
                        itemsIndexed(
                            items = stats.topArtistsList,
                            key = { idx, item -> "artist_${idx}_${item.name}" }
                        ) { idx, item ->
                            val art = item.artworkUri ?: artistArtMap[item.name.lowercase()]
                            val value = if (isTimeMetric) item.listenedMs else item.count.toLong()
                            LeaderboardProgressRow(
                                rank = idx + 1,
                                title = item.name,
                                subtitle = "Artist",
                                artworkUri = art,
                                isCircle = true,
                                progressFraction = (value.toFloat() / maxArtistValue.toFloat()).coerceIn(0f, 1f),
                                primaryMetric = if (isTimeMetric) formatStatsDuration(item.listenedMs) else "${formatCount(item.count)} plays",
                                secondaryMetric = if (isTimeMetric) "${formatCount(item.count)} plays" else formatStatsDuration(item.listenedMs),
                                onClick = {
                                    sheetTarget = SelectedEntitySheetTarget(
                                        type = "artist",
                                        title = item.name,
                                        subtitle = "Artist",
                                        artworkUri = art,
                                        fallbackPlays = item.count,
                                        fallbackSeconds = item.listenedMs / 1000L
                                    )
                                }
                            )
                        }
                    }
                }

                StatsSectionTab.ALBUMS -> {
                    if (stats.topAlbumsList.isEmpty()) {
                        item(key = "albums_empty") {
                            EmptyLeaderboardState("No albums played in this period")
                        }
                    } else {
                        itemsIndexed(
                            items = stats.topAlbumsList,
                            key = { idx, item -> "album_${idx}_${item.name}_${item.subtitle.orEmpty()}" }
                        ) { idx, item ->
                            val art = item.artworkUri ?: albumArtMap[item.name.lowercase()]
                            val value = if (isTimeMetric) item.listenedMs else item.count.toLong()
                            LeaderboardProgressRow(
                                rank = idx + 1,
                                title = item.name,
                                subtitle = item.subtitle ?: "Album",
                                artworkUri = art,
                                isCircle = false,
                                progressFraction = (value.toFloat() / maxAlbumValue.toFloat()).coerceIn(0f, 1f),
                                primaryMetric = if (isTimeMetric) formatStatsDuration(item.listenedMs) else "${formatCount(item.count)} plays",
                                secondaryMetric = if (isTimeMetric) "${formatCount(item.count)} plays" else formatStatsDuration(item.listenedMs),
                                onClick = {
                                    sheetTarget = SelectedEntitySheetTarget(
                                        type = "album",
                                        title = item.name,
                                        subtitle = item.subtitle,
                                        artworkUri = art,
                                        fallbackPlays = item.count,
                                        fallbackSeconds = item.listenedMs / 1000L
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // Individual Entity Stats Sheet
    val activeTarget = sheetTarget
    if (activeTarget != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var entityStats by remember(activeTarget) { mutableStateOf<EntityListeningStats?>(null) }

        LaunchedEffect(activeTarget, statsRepository) {
            entityStats = if (statsRepository != null) {
                when (activeTarget.type) {
                    "track" -> statsRepository.getTrackStats(activeTarget.title, activeTarget.subtitle.orEmpty())
                    "artist" -> statsRepository.getArtistStats(activeTarget.title)
                    "album" -> statsRepository.getAlbumStats(activeTarget.title)
                    else -> null
                }
            } else {
                null
            }
        }

        ModalBottomSheet(
            onDismissRequest = { sheetTarget = null },
            sheetState = sheetState,
            shape = RoundedCornerShape(28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            val plays = entityStats?.totalPlays ?: activeTarget.fallbackPlays
            val totalSeconds = entityStats?.totalSeconds ?: activeTarget.fallbackSeconds
            val hourlyVals = remember(entityStats) {
                entityStats?.hourlyStreams?.map { it.toFloat() } ?: List(24) { 0f }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    val shape = if (activeTarget.type == "artist") CircleShape else RoundedCornerShape(14.dp)
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(shape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!activeTarget.artworkUri.isNullOrBlank()) {
                            AsyncImage(
                                model = activeTarget.artworkUri,
                                contentDescription = activeTarget.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = when (activeTarget.type) {
                                    "artist" -> PrismIcons.Default.Person
                                    "album" -> PrismIcons.Default.Album
                                    else -> PrismIcons.Default.MusicNote
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeTarget.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!activeTarget.subtitle.isNullOrBlank()) {
                            Text(
                                text = activeTarget.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Total plays & time tiles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HeroBentoTile(
                        value = formatCount(plays),
                        label = "Total streams",
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    HeroBentoTile(
                        value = formatStatsDuration(totalSeconds * 1000L),
                        label = "Time listened",
                        accentColor = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                }

                // First / Last played timestamps
                val firstPlayed = entityStats?.firstPlayedAt?.take(10)
                val lastPlayed = entityStats?.lastPlayedAt?.take(10)
                if (firstPlayed != null || lastPlayed != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "First played",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = firstPlayed ?: "—",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Last played",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = lastPlayed ?: "—",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // Entity 24h Listening Clock
                ListeningClockCanvas(
                    title = "Listening clock (24h)",
                    values = hourlyVals,
                    accentColor = MaterialTheme.colorScheme.primary,
                    unitLabel = "streams",
                    modifier = Modifier.fillMaxWidth()
                )

                // Quick actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (activeTarget.type) {
                        "track" -> {
                            val track = activeTarget.matchedTrack
                            if (track != null) {
                                Button(
                                    onClick = {
                                        sheetTarget = null
                                        onTrackClick(track, allTracks)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = PillShape
                                ) {
                                    Icon(
                                        imageVector = PrismIcons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Play")
                                }
                            }
                            if (!activeTarget.subtitle.isNullOrBlank()) {
                                FilledTonalButton(
                                    onClick = {
                                        val artist = activeTarget.subtitle
                                        sheetTarget = null
                                        onGoToArtist(artist)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = PillShape
                                ) {
                                    Text("Go to Artist", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        "artist" -> {
                            Button(
                                onClick = {
                                    val artist = activeTarget.title
                                    sheetTarget = null
                                    onGoToArtist(artist)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = PillShape
                            ) {
                                Text("Go to Artist")
                            }
                        }
                        "album" -> {
                            Button(
                                onClick = {
                                    val album = activeTarget.title
                                    sheetTarget = null
                                    onGoToAlbum(album)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = PillShape
                            ) {
                                Text("Go to Album")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBentoTile(
    value: String,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            content = content
        )
    } else {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            content = content
        )
    }
}

@Composable
private fun LeaderboardProgressRow(
    rank: Int,
    title: String,
    subtitle: String,
    artworkUri: String?,
    isCircle: Boolean,
    progressFraction: Float,
    primaryMetric: String,
    secondaryMetric: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Proportional tonal background bar
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .align(Alignment.CenterStart)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                        .background(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
                            shape = RoundedCornerShape(16.dp)
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                ) {
                    Text(
                        text = rank.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        color = if (rank <= 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(24.dp)
                    )

                    Spacer(Modifier.width(8.dp))

                    val artShape = if (isCircle) CircleShape else RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(artShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!artworkUri.isNullOrBlank()) {
                            AsyncImage(
                                model = artworkUri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = if (isCircle) PrismIcons.Default.Person else PrismIcons.Default.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = primaryMetric,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = secondaryMetric,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLeaderboardState(message: String) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 36.dp, horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PeriodScrubberBar(
    selectedRange: StatsFilterRange,
    periodOffset: Int,
    onSelectRange: (StatsFilterRange) -> Unit,
    onStepPeriod: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val isLifetime = selectedRange == StatsFilterRange.ALL_TIME
    val canStepBack = !isLifetime
    val canStepForward = !isLifetime && periodOffset < 0

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            // Period stepper row: < | label | >
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = { onStepPeriod(-1) },
                    enabled = canStepBack,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = PrismIcons.Default.ChevronRight,
                        contentDescription = "Previous period",
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = 180f }
                    )
                }

                Text(
                    text = formatPeriodLabel(selectedRange, periodOffset),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                IconButton(
                    onClick = { onStepPeriod(1) },
                    enabled = canStepForward,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = PrismIcons.Default.ChevronRight,
                        contentDescription = "Next period",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Range selector row: Day | Week | Month | Year | Lifetime
            val ranges = remember {
                listOf(
                    StatsFilterRange.TODAY to "Day",
                    StatsFilterRange.SEVEN_DAYS to "Week",
                    StatsFilterRange.THIRTY_DAYS to "Month",
                    StatsFilterRange.YEAR to "Year",
                    StatsFilterRange.ALL_TIME to "Lifetime"
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ranges.forEach { (range, label) ->
                    val isSelected = selectedRange == range
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(PillShape)
                            .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .clickable { onSelectRange(range) }
                            .padding(vertical = 5.dp, horizontal = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
