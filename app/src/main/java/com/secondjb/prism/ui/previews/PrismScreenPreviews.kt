package com.secondjb.prism.ui.previews

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.secondjb.prism.core.data.PairedDevice
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.core.stats.AggregatedStats
import com.secondjb.prism.core.stats.StatTopItem
import com.secondjb.prism.core.stats.StatsFilterRange
import com.secondjb.prism.core.stats.StatsMetric
import com.secondjb.prism.domain.model.Album
import com.secondjb.prism.domain.model.Artist
import com.secondjb.prism.domain.model.DemoDataProvider
import com.secondjb.prism.domain.model.ListeningStats
import com.secondjb.prism.domain.model.PlaybackState
import com.secondjb.prism.domain.model.Playlist
import com.secondjb.prism.ui.components.FloatingNowPlayingBar
import com.secondjb.prism.ui.screens.library.LibraryFilterChip
import com.secondjb.prism.ui.screens.library.LibraryScreen
import com.secondjb.prism.ui.screens.library.LibraryUiState
import com.secondjb.prism.ui.screens.main.MainScreen
import com.secondjb.prism.ui.screens.main.MainUiState
import com.secondjb.prism.ui.screens.player.CometSeekBar
import com.secondjb.prism.ui.screens.player.FullScreenLyricsPage
import com.secondjb.prism.ui.screens.player.PondReflectionBackground
import com.secondjb.prism.ui.screens.player.toPondScrimTint
import com.secondjb.prism.ui.screens.settings.SettingsScreen
import com.secondjb.prism.ui.screens.stats.StatsScreen
import com.secondjb.prism.ui.theme.PrismTheme

private fun previewMainUiState(): MainUiState {
    val tracks = DemoDataProvider.demoTracks
    val topSongs = tracks.mapIndexed { idx, track ->
        StatTopItem(
            name = track.title,
            count = 42 - idx * 7,
            listenedMs = (42 - idx * 7) * track.durationMs,
            subtitle = track.artist,
            album = track.album
        )
    }
    val topArtists = tracks.mapIndexed { idx, track ->
        StatTopItem(
            name = track.artist,
            count = 55 - idx * 9,
            listenedMs = (55 - idx * 9) * 180_000L
        )
    }
    val topAlbums = tracks.mapIndexed { idx, track ->
        StatTopItem(
            name = track.album,
            count = 35 - idx * 6,
            listenedMs = (35 - idx * 6) * 195_000L,
            subtitle = track.artist
        )
    }
    val aggregated = AggregatedStats(
        totalTracksPlayed = 184,
        totalListeningSeconds = 42_300L,
        topArtist = tracks.first().artist,
        topAlbum = tracks.first().album,
        topSong = tracks.first().title,
        topArtistsList = topArtists,
        topSongsList = topSongs,
        topAlbumsList = topAlbums,
        listeningHabitsHours = listOf(
            1, 0, 0, 0, 0, 0, 2, 5, 9, 12, 8, 6,
            10, 14, 11, 9, 15, 18, 22, 19, 16, 12, 7, 3
        )
    )
    return MainUiState(
        stats = ListeningStats(
            totalTracksPlayed = aggregated.totalTracksPlayed,
            totalListeningSeconds = aggregated.totalListeningSeconds,
            topArtist = aggregated.topArtist,
            topAlbum = aggregated.topAlbum,
            flacTracksCount = 3,
            hiResTracksCount = 2
        ),
        aggregatedStats = aggregated,
        selectedRange = StatsFilterRange.ALL_TIME,
        leaderboardMetric = StatsMetric.TIME,
        recentTracks = tracks,
        quickRecommendations = tracks.reversed(),
        isLoading = false
    )
}

@Preview(showBackground = true, device = Devices.PIXEL_7)
@Composable
fun MainScreenPreview() {
    PrismTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            MainScreen(
                uiState = previewMainUiState(),
                onTrackClick = { _, _ -> },
                onShuffleAllClick = {}
            )
        }
    }
}

@Preview(showBackground = true, device = Devices.PIXEL_7)
@Composable
fun LibraryScreenSongsPreview() {
    val tracks = DemoDataProvider.demoTracks
    val libraryState = LibraryUiState(
        selectedChip = LibraryFilterChip.ALL_SONGS,
        tracks = tracks,
        albums = tracks.mapIndexed { i, t ->
            Album(
                id = "alb_$i",
                title = t.album,
                artist = t.artist,
                artworkUri = t.artworkUri,
                trackCount = 1,
                year = t.year
            )
        },
        artists = tracks.mapIndexed { i, t ->
            Artist(
                id = "art_$i",
                name = t.artist,
                trackCount = 1,
                albumCount = 1
            )
        },
        playlists = listOf(
            Playlist(
                id = "pl_1",
                name = "Hi-Res Favorites",
                trackIds = tracks.take(2).map { it.id },
                isPinned = true
            )
        ),
        likedTrackIds = setOf(tracks.first().id)
    )
    PrismTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            LibraryScreen(
                uiState = libraryState,
                hasNowPlayingBar = true,
                onFilterSelect = {},
                onToggleViewMode = {},
                onSearchChange = {},
                onToggleSearch = {},
                onTogglePin = {},
                onCreatePlaylist = {},
                onTrackClick = { _, _ -> }
            )
        }
    }
}

@Preview(showBackground = true, device = Devices.PIXEL_7)
@Composable
fun StatsScreenPreview() {
    PrismTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            StatsScreen(
                uiState = previewMainUiState(),
                allTracks = DemoDataProvider.demoTracks,
                onBackClick = {},
                onTrackClick = { _, _ -> },
                onSelectStatsRange = {},
                onMetricChange = {},
                onGoToArtist = {},
                onGoToAlbum = {}
            )
        }
    }
}

@Preview(showBackground = true, device = Devices.PIXEL_7)
@Composable
fun SettingsScreenPreview() {
    val context = LocalContext.current
    val prefsRepo = remember(context) { PrismPreferencesRepository(context) }
    PrismTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            SettingsScreen(
                preferencesRepository = prefsRepo,
                totalTrackCount = DemoDataProvider.demoTracks.size,
                connectedDeviceName = "Prism Desktop",
                isDesktopConnected = true,
                pairedDevices = listOf(
                    PairedDevice(
                        id = "desktop-preview-1",
                        name = "Prism Desktop",
                        host = "192.168.1.42",
                        port = 9876,
                        token = "preview-token"
                    )
                )
            )
        }
    }
}

@Preview(showBackground = true, device = Devices.PIXEL_7)
@Composable
fun FullScreenLyricsPagePreview() {
    val sampleTrack = DemoDataProvider.demoTracks.first()
    val playbackState = PlaybackState(
        currentTrack = sampleTrack,
        isPlaying = true,
        positionMs = 15_000L,
        durationMs = sampleTrack.durationMs,
        queue = DemoDataProvider.demoTracks,
        queueIndex = 0
    )
    PrismTheme(darkTheme = true, dynamicColor = false) {
        FullScreenLyricsPage(
            track = sampleTrack,
            playbackState = playbackState,
            lyricsText = sampleTrack.lyrics,
            onSeek = {},
            onTogglePlayPause = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onDismiss = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
fun FloatingNowPlayingBarPreview() {
    val sampleTrack = DemoDataProvider.demoTracks.first()
    val playbackState = PlaybackState(
        currentTrack = sampleTrack,
        isPlaying = true,
        positionMs = 64_000L,
        durationMs = sampleTrack.durationMs,
        queue = DemoDataProvider.demoTracks,
        queueIndex = 0
    )
    PrismTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            FloatingNowPlayingBar(
                playbackState = playbackState,
                onTogglePlayPause = {},
                onSkipNext = {},
                onSkipPrevious = {},
                onBarClick = {}
            )
        }
    }
}

private fun createPreviewArtworkBitmap(sizePx: Int = 512): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = Paint().apply {
        isAntiAlias = true
    }
    val shader = LinearGradient(
        0f, 0f, sizePx.toFloat(), sizePx.toFloat(),
        intArrayOf(
            android.graphics.Color.parseColor("#FF5E62"),
            android.graphics.Color.parseColor("#FF9966"),
            android.graphics.Color.parseColor("#4E54C8"),
            android.graphics.Color.parseColor("#8F94FB")
        ),
        floatArrayOf(0f, 0.35f, 0.7f, 1f),
        Shader.TileMode.CLAMP
    )
    paint.shader = shader
    canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), paint)

    paint.shader = null
    paint.color = android.graphics.Color.argb(180, 255, 255, 255)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = sizePx * 0.04f
    canvas.drawCircle(sizePx * 0.5f, sizePx * 0.5f, sizePx * 0.28f, paint)

    paint.color = android.graphics.Color.argb(220, 255, 255, 255)
    paint.style = Paint.Style.FILL
    canvas.drawCircle(sizePx * 0.5f, sizePx * 0.5f, sizePx * 0.12f, paint)

    return bitmap
}

@Preview(showBackground = true, device = Devices.PIXEL_7)
@Composable
fun ColorOS17PondNowPlayingPreview() {
    val bitmap = remember { createPreviewArtworkBitmap() }
    PrismTheme(darkTheme = true, dynamicColor = false) {
        Box(modifier = Modifier.fillMaxSize()) {
            PondReflectionBackground(
                artwork = bitmap,
                scrimTint = MaterialTheme.colorScheme.primary.toPondScrimTint(),
                lyricsVisible = false,
                modifier = Modifier.fillMaxSize()
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.padding(top = 48.dp)
                ) {
                    Text(
                        text = "ColorOS 17 Pond Reflection",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                    Text(
                        text = "Normal Backdrop State",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CometSeekBar(
                        progress = 0.58f,
                        isPlaying = true,
                        onValueChange = {},
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, device = Devices.PIXEL_7)
@Composable
fun ColorOS17PondLyricsOverlayPreview() {
    val bitmap = remember { createPreviewArtworkBitmap() }
    val sampleLrc = """
        [00:05.00]I was a ghost, I was alone
        [00:10.00]Given the throne, I didn't know how to believe
        [00:15.00]This is what it sounds like
        [00:20.00]Singing through the static in the dark
        [00:25.00]Every single note lighting up the spark
    """.trimIndent()
    PrismTheme(darkTheme = true, dynamicColor = false) {
        Box(modifier = Modifier.fillMaxSize()) {
            PondReflectionBackground(
                artwork = bitmap,
                scrimTint = MaterialTheme.colorScheme.primary.toPondScrimTint(),
                lyricsVisible = true,
                modifier = Modifier.fillMaxSize()
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.padding(top = 48.dp)
                ) {
                    Text(
                        text = "What It Sounds Like",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                    Text(
                        text = "Album-Art Floating Lyrics Overlay",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                }

                com.secondjb.prism.ui.components.lyrics.AlbumArtLyricsOverlay(
                    lyricsText = sampleLrc,
                    currentPositionMs = 15_500L,
                    onSeek = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                )

                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CometSeekBar(
                        progress = 0.58f,
                        isPlaying = true,
                        onValueChange = {},
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, device = Devices.PIXEL_7)
@Composable
fun ColorOS17CometSeekBarStatesPreview() {
    PrismTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "CometSeekBar States",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(text = "Playing (62% progress)", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    CometSeekBar(
                        progress = 0.62f,
                        isPlaying = true,
                        onValueChange = {},
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(text = "Near-Start (12% progress)", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    CometSeekBar(
                        progress = 0.12f,
                        isPlaying = true,
                        onValueChange = {},
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(text = "Paused (isPlaying = false)", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    CometSeekBar(
                        progress = 0.62f,
                        isPlaying = false,
                        onValueChange = {},
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

