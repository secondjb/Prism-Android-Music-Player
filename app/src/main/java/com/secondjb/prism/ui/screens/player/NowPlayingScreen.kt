package com.secondjb.prism.ui.screens.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.basicMarquee
import com.secondjb.prism.ui.icons.PrismIcons
import androidx.compose.runtime.collectAsState
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.ui.components.lyrics.LyricDisplayMode
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.secondjb.prism.R
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.secondjb.prism.core.data.PairedDevice
import com.secondjb.prism.core.lyrics.PrismLyricsEngine
import com.secondjb.prism.domain.model.DeviceNode
import com.secondjb.prism.domain.model.PlaybackState
import com.secondjb.prism.domain.model.RepeatMode
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.components.FluidArtworkBackground
import com.secondjb.prism.ui.components.InteractivePrismSeekBar
import com.secondjb.prism.ui.components.PondReflectionBackdrop
import com.secondjb.prism.ui.components.lyrics.ModernLyricsView
import com.secondjb.prism.ui.theme.ArtworkDisplayMode
import com.secondjb.prism.ui.theme.LyricsPresentationMode
import com.secondjb.prism.ui.theme.PillShape
import com.secondjb.prism.ui.theme.SeekbarStyle

/**
 * Full-Screen Now Playing view modeled after PixelPlayer and LastWave.
 * Supports swipe-down dismissal, fluid blurred artwork backdrop, LastWave wavy seekbar,
 * audio quality badges, device handover modal, queue sheet, and synced lyrics.
 */
import com.secondjb.prism.core.playback.SleepTimerMode
import com.secondjb.prism.core.playback.SleepTimerState
import com.secondjb.prism.core.playback.calculateCustomQueueRemainingSeconds
import com.secondjb.prism.core.playback.calculateTimeBasedSleepTimerSeconds
import com.secondjb.prism.core.playback.calculateTracksSleepTimerRemainingSeconds
import com.secondjb.prism.core.playback.formatSleepTimerEstimate
import com.secondjb.prism.ui.screens.player.SleepTimerModal

@Composable
fun NowPlayingScreen(
    playbackState: PlaybackState,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onDismiss: () -> Unit,
    onSelectQueueIndex: (Int) -> Unit = {},
    onSelectUserQueueIndex: (Int) -> Unit = {},
    onRemoveQueueIndex: (Int) -> Unit = {},
    onRemoveUserQueueIndex: (Int) -> Unit = {},
    onReorderUserQueue: (Int, Int) -> Unit = { _, _ -> },
    onReorderContextQueue: (Int, Int) -> Unit = { _, _ -> },
    onReshuffleUpcoming: () -> Unit = {},
    onClearQueue: () -> Unit = {},
    onAddToQueue: (Track) -> Unit = {},
    onPlayNext: (Track) -> Unit = {},
    allLibraryTracks: List<Track> = emptyList(),
    playlists: List<com.secondjb.prism.domain.model.Playlist> = emptyList(),
    onPlayAllSongs: (() -> Unit)? = null,
    onPlayPlaylist: ((com.secondjb.prism.domain.model.Playlist) -> Unit)? = null,
    onPairQrClick: () -> Unit = {},
    sleepTimerState: SleepTimerState = SleepTimerState(),
    onStartSleepTimerMinutes: (Int, Boolean, Boolean) -> Unit = { _, _, _ -> },
    onStartSleepTimerTracks: (Int, Boolean, Boolean) -> Unit = { _, _, _ -> },
    onCancelSleepTimer: () -> Unit = {},
    isDesktopConnected: Boolean = false,
    isDesktopOutputEnabled: Boolean = false,
    isLocalOutputEnabled: Boolean = true,
    isBluetoothConnected: Boolean = false,
    bluetoothDeviceName: String? = null,
    isStatsOnlyMode: Boolean = false,
    connectedDeviceName: String? = null,
    connectedEndpointInfo: String? = null,
    availableDiscoveredDevices: List<DeviceNode> = emptyList(),
    pairedDevices: List<PairedDevice> = emptyList(),
    starredDeviceId: String = "desktop",
    onSetStarredDevice: (String) -> Unit = {},
    onToggleDesktopOutput: (Boolean) -> Unit = {},
    onToggleLocalOutput: (Boolean) -> Unit = {},
    onConnectToDevice: (DeviceNode) -> Unit = {},
    onConnectToPairedDevice: (PairedDevice) -> Unit = {},
    onDeletePairing: (PairedDevice) -> Unit = {},
    onDisconnect: () -> Unit = {},
    artistSplitSnapshot: com.secondjb.prism.core.data.ArtistSplitSnapshot = com.secondjb.prism.core.data.ArtistSplitSnapshot(),
    onGoToArtist: (String) -> Unit = {},
    preferencesRepository: PrismPreferencesRepository? = null,
    positionMsFlow: kotlinx.coroutines.flow.StateFlow<Long>? = null,
    isAppForeground: Boolean = true,
    deepOpenRequest: Pair<com.secondjb.prism.ui.theme.NavShortcutAction, Int>? = null,
    modifier: Modifier = Modifier
) {
    var cachedTrack by remember { mutableStateOf(playbackState.currentTrack) }
    LaunchedEffect(playbackState.currentTrack) {
        if (playbackState.currentTrack != null) {
            cachedTrack = playbackState.currentTrack
        }
    }
    val track = playbackState.currentTrack ?: cachedTrack ?: return
    val resolvedTrackArtists = remember(track, artistSplitSnapshot) {
        com.secondjb.prism.core.data.MediaStoreAudioRepository.resolveArtistsForTrack(track, artistSplitSnapshot)
    }

    var showQueueSheet by remember { mutableStateOf(false) }
    var showDeviceSheet by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }
    var isLyricsFullscreen by remember { mutableStateOf(false) }
    var isImmersiveLyricsOpen by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val prefsRepo = preferencesRepository ?: remember { PrismPreferencesRepository(context) }
    val userPreferences by prefsRepo.preferences.collectAsState()
    val artworkDisplayMode = remember(userPreferences.nowPlayingArtworkMode) {
        ArtworkDisplayMode.fromKey(userPreferences.nowPlayingArtworkMode)
    }
    val seekbarStyle = remember(userPreferences.nowPlayingSeekbarStyle) {
        SeekbarStyle.fromKey(userPreferences.nowPlayingSeekbarStyle)
    }
    val lyricsPresentationMode = remember(userPreferences.lyricsPresentationMode) {
        LyricsPresentationMode.fromKey(userPreferences.lyricsPresentationMode)
    }
    val lyricsRomanizationMode = remember(userPreferences.lyricsRomanizationMode) {
        LyricDisplayMode.fromString(userPreferences.lyricsRomanizationMode)
    }
    val lyricsTranslationMode = remember(userPreferences.lyricsTranslationMode) {
        LyricDisplayMode.fromString(userPreferences.lyricsTranslationMode)
    }
    val lyricsFontScale = userPreferences.lyricsFontScale
    val scope = rememberCoroutineScope()
    val lyricsEngine = remember { PrismLyricsEngine(context) }
    var resolvedLyrics by remember(track.id) { mutableStateOf(track.lyrics) }

    LaunchedEffect(track.id, userPreferences.lrclibAutoFetch) {
        if (resolvedLyrics.isNullOrBlank() || userPreferences.preferOnlineLyrics) {
            val fetched = lyricsEngine.resolveLyrics(track, allowOnlineFetch = true)
            if (!fetched.isNullOrBlank()) {
                resolvedLyrics = fetched
            }
        }
    }

    LaunchedEffect(deepOpenRequest) {
        val action = deepOpenRequest?.first ?: return@LaunchedEffect
        when (action) {
            com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_SLEEP_TIMER -> showSleepTimer = true
            com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_QUEUE -> showQueueSheet = true
            com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_DEVICE_SWITCHER -> showDeviceSheet = true
            com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_LYRICS -> {
                if (lyricsPresentationMode == LyricsPresentationMode.IMMERSIVE_OVER_ART) {
                    isImmersiveLyricsOpen = true
                } else {
                    isLyricsFullscreen = true
                }
            }
            else -> Unit
        }
    }

    BackHandler(enabled = true) {
        when {
            isLyricsFullscreen -> isLyricsFullscreen = false
            isImmersiveLyricsOpen -> isImmersiveLyricsOpen = false
            else -> onDismiss()
        }
    }

    if (isLyricsFullscreen) {
        FullScreenLyricsPage(
            track = track,
            playbackState = playbackState,
            positionMsFlow = positionMsFlow,
            lyricsText = resolvedLyrics,
            onSeek = onSeek,
            onTogglePlayPause = onTogglePlayPause,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            onDismiss = { isLyricsFullscreen = false },
            initialRomanizationMode = lyricsRomanizationMode,
            initialTranslationMode = lyricsTranslationMode,
            initialFontScale = lyricsFontScale,
            onUpdateRomanizationMode = { mode ->
                prefsRepo.setLyricsRomanizationMode(mode.name)
            },
            onUpdateTranslationMode = { mode ->
                prefsRepo.setLyricsTranslationMode(mode.name)
            },
            onUpdateFontScale = { scale ->
                prefsRepo.setLyricsFontScale(scale)
            },
            onFetchOnlineLyrics = {
                scope.launch {
                    val fetched = lyricsEngine.resolveLyrics(track, allowOnlineFetch = true)
                    if (!fetched.isNullOrBlank()) {
                        resolvedLyrics = fetched
                    }
                }
            },
            resolvedArtists = resolvedTrackArtists,
            onGoToArtist = { artistName ->
                isLyricsFullscreen = false
                onGoToArtist(artistName)
            },
            onSwitchToImmersiveMode = {
                prefsRepo.setLyricsPresentationMode(LyricsPresentationMode.IMMERSIVE_OVER_ART)
                isLyricsFullscreen = false
                isImmersiveLyricsOpen = true
            }
        )
        return
    }

    val scrollState = rememberScrollState()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0C0C10))
            .pointerInput(Unit) {
                var totalDragY = 0f
                detectVerticalDragGestures(
                    onDragEnd = {
                        if (totalDragY > 150f) {
                            onDismiss()
                        }
                        totalDragY = 0f
                    },
                    onDragCancel = { totalDragY = 0f },
                    onVerticalDrag = { _, dragAmount ->
                        totalDragY += dragAmount
                    }
                )
            }
    ) {
        val pondArtSpacerHeight = (maxHeight * 0.20f + maxWidth - 84.dp).coerceAtLeast(0.dp)

        // Artwork Backdrop (Pond Reflection or Classic blurred canvas)
        if (artworkDisplayMode == ArtworkDisplayMode.POND_REFLECTION) {
            val primaryColor = MaterialTheme.colorScheme.primary
            val pondScrimColor = remember(primaryColor) { primaryColor.toPondScrimTint() }
            PondReflectionBackdrop(
                artworkUri = track.artworkUri,
                isImmersiveLyricsActive = isImmersiveLyricsOpen,
                scrimColor = pondScrimColor
            )
        } else {
            FluidArtworkBackground(artworkUri = track.artworkUri)
        }

        AnimatedVisibility(
            visible = !isImmersiveLyricsOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(scrollState),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(36.dp))

            // Top Bar (Swipe Down Chevron + Title)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = PrismIcons.Default.KeyboardArrowDown,
                        contentDescription = "Swipe Down to Dismiss",
                        tint = Color.White,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "PLAYING FROM LIBRARY",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.7f),
                        fontWeight = FontWeight.Bold
                    )
                    StableSingleLineTextSlot(
                        text = track.album,
                        style = MaterialTheme.typography.bodySmall,
                        slotHeightSp = 18.sp,
                        color = Color.White,
                        enableMarquee = true
                    )
                }

                // Placeholder to balance chevron width
                Spacer(Modifier.size(48.dp))
            }

            if (artworkDisplayMode == ArtworkDisplayMode.POND_REFLECTION) {
                // Align title/artist cleanly below PondReflectionBackground's 1:1 artwork (artTopFraction = 0.20f)
                Spacer(Modifier.height(pondArtSpacerHeight))
                Spacer(Modifier.height(16.dp))
            } else {
                Spacer(Modifier.height(16.dp))

                // Large Album Art taking as much space as it can with a little bit of padding
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .aspectRatio(1f)
                        .shadow(24.dp, RoundedCornerShape(24.dp))
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    AsyncImage(
                        model = track.artworkUri,
                        contentDescription = "Album Art",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }

                Spacer(Modifier.height(16.dp))
            }

            // Track Title & Artist in fixed-height slots so CJK/non-Latin font metrics
            // never shift downstream elements vertically across track transitions.
            StableSingleLineTextSlot(
                text = track.title,
                style = MaterialTheme.typography.headlineMedium,
                slotHeightSp = 44.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.fillMaxWidth(0.92f)
            )
            Spacer(Modifier.height(2.dp))
            StableSingleLineArtistSlot(
                artists = resolvedTrackArtists,
                fallbackArtist = track.artist,
                onArtistClick = onGoToArtist,
                style = MaterialTheme.typography.titleMedium,
                slotHeightSp = 26.sp,
                color = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.fillMaxWidth(0.85f)
            )

            Spacer(Modifier.height(10.dp))

            // Audio Format Badge
            Surface(
                shape = PillShape,
                color = Color.White.copy(alpha = 0.15f),
                modifier = Modifier.padding(vertical = 4.dp)
            ) {
                Text(
                    text = track.audioFormatInfo.displayBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }

            Spacer(Modifier.height(20.dp))

            // Selectable Seekbar (isolated from NowPlayingScreen recompositions)
            NowPlayingSeekBarSection(
                seekbarStyle = seekbarStyle,
                positionMsFlow = positionMsFlow,
                fallbackPositionMs = playbackState.positionMs,
                durationMs = playbackState.durationMs,
                isPlaying = playbackState.isPlaying,
                isAppForeground = isAppForeground,
                onSeek = onSeek,
                trackKey = track.id
            )

            Spacer(Modifier.height(12.dp))

            // Transport Controls Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Shuffle Toggle
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        imageVector = PrismIcons.Default.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (playbackState.isShuffled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.6f)
                    )
                }

                // Previous Track
                IconButton(
                    onClick = onSkipPrevious,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = PrismIcons.Default.SkipPrevious,
                        contentDescription = "Previous",
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                }

                // Play / Pause Prominent Button
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(72.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = if (playbackState.isPlaying) PrismIcons.Default.Pause else PrismIcons.Default.PlayArrow,
                        contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(36.dp)
                    )
                }

                // Next Track
                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = PrismIcons.Default.SkipNext,
                        contentDescription = "Next",
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                }

                // Repeat Mode Toggle
                IconButton(onClick = onCycleRepeatMode) {
                    val icon = when (playbackState.repeatMode) {
                        RepeatMode.ONE -> PrismIcons.Default.RepeatOne
                        else -> PrismIcons.Default.Repeat
                    }
                    val tint = when (playbackState.repeatMode) {
                        RepeatMode.OFF -> Color.White.copy(alpha = 0.6f)
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = "Repeat",
                        tint = tint
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Reordered Icon-Only Bottom Action Row: Lyrics, Queue, Devices, Sleep Timer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Lyrics Button (opens Standalone or Immersive based on preference)
                IconButton(
                    onClick = {
                        if (lyricsPresentationMode == LyricsPresentationMode.IMMERSIVE_OVER_ART) {
                            isImmersiveLyricsOpen = true
                        } else {
                            isLyricsFullscreen = true
                        }
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_karaoke_mic),
                        contentDescription = "Lyrics",
                        tint = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Queue Drawer Button
                IconButton(
                    onClick = { showQueueSheet = true },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = PrismIcons.AutoMirrored.QueueMusic,
                        contentDescription = "Queue",
                        tint = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Devices / Bluetooth Indicator Button
                IconButton(
                    onClick = { showDeviceSheet = true },
                    modifier = Modifier.size(44.dp)
                ) {
                    val isLocal = isStatsOnlyMode || playbackState.activeDeviceId == "local"
                    val deviceIcon = when {
                        isLocal && isBluetoothConnected -> PrismIcons.Default.BluetoothAudio
                        isLocal -> PrismIcons.Default.Devices
                        else -> PrismIcons.Default.Computer
                    }
                    Icon(
                        imageVector = deviceIcon,
                        contentDescription = "Devices",
                        tint = if (!isLocal || isBluetoothConnected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Sleep Timer Button with compact plain countdown text ONLY when active
                NowPlayingSleepTimerSection(
                    sleepTimerState = sleepTimerState,
                    positionMsFlow = positionMsFlow,
                    fallbackPositionMs = playbackState.positionMs,
                    durationMs = playbackState.durationMs,
                    userQueue = playbackState.userQueue,
                    queue = playbackState.queue,
                    queueIndex = playbackState.queueIndex,
                    repeatMode = playbackState.repeatMode,
                    onClick = { showSleepTimer = true }
                )
            }

            Spacer(Modifier.height(24.dp))

            // Scroll down to see Lyrics Card
            NowPlayingLyricsCardSection(
                positionMsFlow = positionMsFlow,
                fallbackPositionMs = playbackState.positionMs,
                isPlaying = playbackState.isPlaying,
                lyricsText = resolvedLyrics,
                onSeek = onSeek,
                onToggleFullScreen = { isLyricsFullscreen = true },
                fontScale = lyricsFontScale,
                romanizationMode = lyricsRomanizationMode,
                translationMode = lyricsTranslationMode
            )

            Spacer(Modifier.height(36.dp))
        }
        }

        // Immersive Lyrics Overlay floating cleanly over the darkened pond-reflected canvas
        AnimatedVisibility(
            visible = isImmersiveLyricsOpen,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 6 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 6 }),
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
            ) {
                Spacer(Modifier.height(38.dp))

                // Compact top bar: mini art + title + mode switch + dismiss
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AsyncImage(
                        model = track.artworkUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                        )
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                        )
                    }
                    // Switch to Standalone Lyrics Page
                    IconButton(
                        onClick = {
                            prefsRepo.setLyricsPresentationMode(LyricsPresentationMode.STANDALONE_PAGE)
                            isImmersiveLyricsOpen = false
                            isLyricsFullscreen = true
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = PrismIcons.Default.AutoAwesome,
                            contentDescription = "Switch to Standalone Lyrics Page",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { isImmersiveLyricsOpen = false },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = PrismIcons.Default.Close,
                            contentDescription = "Dismiss Immersive Lyrics",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Crisp white floating lyrics stream
                ModernLyricsView(
                    lyricsText = resolvedLyrics,
                    currentPositionMs = playbackState.positionMs,
                    onSeek = onSeek,
                    isFullScreen = false,
                    onToggleFullScreen = {
                        prefsRepo.setLyricsPresentationMode(LyricsPresentationMode.STANDALONE_PAGE)
                        isImmersiveLyricsOpen = false
                        isLyricsFullscreen = true
                    },
                    fontScale = lyricsFontScale,
                    romanizationMode = lyricsRomanizationMode,
                    translationMode = lyricsTranslationMode,
                    isPlaying = playbackState.isPlaying,
                    positionMsFlow = positionMsFlow,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))

                // Compact bottom seekbar & transport
                NowPlayingSeekBarSection(
                    seekbarStyle = seekbarStyle,
                    positionMsFlow = positionMsFlow,
                    fallbackPositionMs = playbackState.positionMs,
                    durationMs = playbackState.durationMs,
                    isPlaying = playbackState.isPlaying,
                    isAppForeground = isAppForeground,
                    onSeek = onSeek,
                    trackKey = track.id
                )

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 24.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onSkipPrevious, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = PrismIcons.Default.SkipPrevious,
                            contentDescription = "Previous",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    FilledIconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier.size(56.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) PrismIcons.Default.Pause else PrismIcons.Default.PlayArrow,
                            contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    IconButton(onClick = onSkipNext, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = PrismIcons.Default.SkipNext,
                            contentDescription = "Next",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }
        }
    }

    // Queue Bottom Sheet
    if (showQueueSheet) {
        QueueBottomSheet(
            currentTrack = playbackState.currentTrack,
            userQueue = playbackState.userQueue,
            contextQueue = playbackState.queue,
            currentIndex = playbackState.queueIndex,
            onSelectIndex = {
                onSelectQueueIndex(it)
            },
            onSelectUserQueueIndex = {
                onSelectUserQueueIndex(it)
            },
            onRemoveUserQueueIndex = onRemoveUserQueueIndex,
            onRemoveIndex = onRemoveQueueIndex,
            onReorderUserQueue = onReorderUserQueue,
            onReorderContextQueue = onReorderContextQueue,
            onReshuffleUpcoming = onReshuffleUpcoming,
            onClearQueue = onClearQueue,
            onAddToQueue = onAddToQueue,
            onPlayNext = onPlayNext,
            allLibraryTracks = allLibraryTracks,
            playlists = playlists,
            onPlayAllSongs = onPlayAllSongs,
            onPlayPlaylist = onPlayPlaylist,
            onDismiss = { showQueueSheet = false }
        )
    }

    // Device Switcher Bottom Sheet
    if (showDeviceSheet) {
        DeviceSwitcherSheet(
            isDesktopConnected = isDesktopConnected && !isStatsOnlyMode,
            isDesktopOutputEnabled = if (isStatsOnlyMode) false else isDesktopOutputEnabled,
            isLocalOutputEnabled = if (isStatsOnlyMode) true else isLocalOutputEnabled,
            isBluetoothConnected = isBluetoothConnected,
            bluetoothDeviceName = bluetoothDeviceName,
            isStatsOnlyMode = isStatsOnlyMode,
            connectedServerName = if (isStatsOnlyMode) null else connectedDeviceName,
            connectedEndpointInfo = if (isStatsOnlyMode) null else connectedEndpointInfo,
            availableDiscoveredDevices = if (isStatsOnlyMode) emptyList() else availableDiscoveredDevices,
            pairedDevices = if (isStatsOnlyMode) emptyList() else pairedDevices,
            starredDeviceId = starredDeviceId,
            onSetStarredDevice = onSetStarredDevice,
            onToggleDesktopOutput = onToggleDesktopOutput,
            onToggleLocalOutput = onToggleLocalOutput,
            onConnectToDevice = onConnectToDevice,
            onConnectToPairedDevice = onConnectToPairedDevice,
            onDeletePairing = onDeletePairing,
            onDisconnect = onDisconnect,
            onPairQrClick = {
                showDeviceSheet = false
                onPairQrClick()
            },
            onDismiss = { showDeviceSheet = false }
        )
    }

    // Sleep Timer Modal
    if (showSleepTimer) {
        val currentPosForTimer = positionMsFlow?.value ?: playbackState.positionMs
        SleepTimerModal(
            timerState = sleepTimerState,
            currentQueue = playbackState.queue,
            currentQueueIndex = playbackState.queueIndex,
            userQueue = playbackState.userQueue,
            currentTrackDurationMs = playbackState.durationMs,
            currentTrackPositionMs = currentPosForTimer,
            repeatMode = playbackState.repeatMode,
            defaultFinishLastSong = userPreferences.sleepTimerFinishLastSong,
            onFinishLastSongChanged = { prefsRepo.setSleepTimerFinishLastSong(it) },
            onStartMinutes = onStartSleepTimerMinutes,
            onStartTracks = onStartSleepTimerTracks,
            onCancelTimer = onCancelSleepTimer,
            onDismiss = { showSleepTimer = false }
        )
    }
}

@Composable
private fun NowPlayingSeekBarSection(
    seekbarStyle: SeekbarStyle,
    positionMsFlow: kotlinx.coroutines.flow.StateFlow<Long>?,
    fallbackPositionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isAppForeground: Boolean,
    onSeek: (Long) -> Unit,
    trackKey: String
) {
    val liveSeekPosMs by (positionMsFlow?.collectAsState() ?: androidx.compose.runtime.rememberUpdatedState(fallbackPositionMs))
    InteractivePrismSeekBar(
        style = seekbarStyle,
        positionMs = liveSeekPosMs,
        durationMs = durationMs,
        isPlaying = isPlaying,
        isAppForeground = isAppForeground,
        onSeek = onSeek,
        isTranslucent = true,
        trackKey = trackKey,
        primaryColor = MaterialTheme.colorScheme.primary,
        secondaryColor = MaterialTheme.colorScheme.secondary,
        tertiaryColor = MaterialTheme.colorScheme.tertiary
    )
}

@Composable
private fun NowPlayingSleepTimerSection(
    sleepTimerState: SleepTimerState,
    positionMsFlow: kotlinx.coroutines.flow.StateFlow<Long>?,
    fallbackPositionMs: Long,
    durationMs: Long,
    userQueue: List<Track>,
    queue: List<Track>,
    queueIndex: Int,
    repeatMode: com.secondjb.prism.domain.model.RepeatMode = com.secondjb.prism.domain.model.RepeatMode.OFF,
    onClick: () -> Unit
) {
    val sleepTimerText: String? = if (sleepTimerState.isActive) {
        when (sleepTimerState.mode) {
            SleepTimerMode.TIME -> {
                if (sleepTimerState.waitingForLastSongToFinish) {
                    val livePosMs by (positionMsFlow?.collectAsState() ?: androidx.compose.runtime.rememberUpdatedState(fallbackPositionMs))
                    val remSecs = calculateTimeBasedSleepTimerSeconds(
                        remainingTimerSeconds = 0L,
                        finishLastSong = true,
                        waitingForLastSongToFinish = true,
                        userQueue = userQueue,
                        queue = queue,
                        queueIndex = queueIndex,
                        currentTrackDurationMs = durationMs,
                        currentTrackPositionMs = livePosMs,
                        repeatMode = repeatMode
                    )
                    val estStr = formatSleepTimerEstimate(
                        totalSeconds = remSecs,
                        includeTilde = true,
                        minimumOneMinuteWhenPositive = true
                    )
                    "Last song ($estStr)"
                } else if (sleepTimerState.finishLastSong) {
                    val livePosMs by (positionMsFlow?.collectAsState() ?: androidx.compose.runtime.rememberUpdatedState(fallbackPositionMs))
                    val mins = maxOf(1, ((sleepTimerState.remainingSeconds + 59) / 60).toInt())
                    val estSecs = calculateTimeBasedSleepTimerSeconds(
                        remainingTimerSeconds = sleepTimerState.remainingSeconds,
                        finishLastSong = true,
                        waitingForLastSongToFinish = false,
                        userQueue = userQueue,
                        queue = queue,
                        queueIndex = queueIndex,
                        currentTrackDurationMs = durationMs,
                        currentTrackPositionMs = livePosMs,
                        repeatMode = repeatMode
                    )
                    if (estSecs > sleepTimerState.remainingSeconds) {
                        val estStr = formatSleepTimerEstimate(
                            totalSeconds = estSecs,
                            includeTilde = true,
                            minimumOneMinuteWhenPositive = true
                        )
                        "${mins}m ($estStr)"
                    } else {
                        "$mins ${if (mins == 1) "minute" else "minutes"}"
                    }
                } else {
                    val mins = maxOf(1, ((sleepTimerState.remainingSeconds + 59) / 60).toInt())
                    "$mins ${if (mins == 1) "minute" else "minutes"}"
                }
            }
            SleepTimerMode.TRACKS -> {
                val livePosMs by (positionMsFlow?.collectAsState() ?: androidx.compose.runtime.rememberUpdatedState(fallbackPositionMs))
                val totalSecs = calculateTracksSleepTimerRemainingSeconds(
                    remainingTracks = sleepTimerState.remainingTracks,
                    userQueue = userQueue,
                    queue = queue,
                    queueIndex = queueIndex,
                    currentTrackDurationMs = durationMs,
                    currentTrackPositionMs = livePosMs
                )
                val estStr = formatSleepTimerEstimate(
                    totalSeconds = totalSecs,
                    includeTilde = false,
                    minimumOneMinuteWhenPositive = true
                )
                val tracks = sleepTimerState.remainingTracks
                if (tracks == 1) "End of song ($estStr)" else "$tracks tracks ($estStr)"
            }
            SleepTimerMode.END_OF_QUEUE -> {
                val livePosMs by (positionMsFlow?.collectAsState() ?: androidx.compose.runtime.rememberUpdatedState(fallbackPositionMs))
                val totalSecs = calculateCustomQueueRemainingSeconds(
                    userQueue = userQueue,
                    currentTrackDurationMs = durationMs,
                    currentTrackPositionMs = livePosMs
                )
                val estimateStr = formatSleepTimerEstimate(
                    totalSeconds = totalSecs,
                    includeTilde = false,
                    minimumOneMinuteWhenPositive = true
                )
                "End of queue ($estimateStr)"
            }
        }
    } else {
        null
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        if (sleepTimerText != null) {
            Text(
                text = sleepTimerText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = onClick,
            modifier = Modifier.size(44.dp)
        ) {
            Icon(
                imageVector = PrismIcons.Outlined.Timer,
                contentDescription = "Sleep Timer",
                tint = if (sleepTimerText != null) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.88f),
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun NowPlayingLyricsCardSection(
    positionMsFlow: kotlinx.coroutines.flow.StateFlow<Long>?,
    fallbackPositionMs: Long,
    isPlaying: Boolean,
    lyricsText: String?,
    onSeek: (Long) -> Unit,
    onToggleFullScreen: () -> Unit,
    fontScale: Float,
    romanizationMode: LyricDisplayMode,
    translationMode: LyricDisplayMode
) {
    ModernLyricsView(
        lyricsText = lyricsText,
        currentPositionMs = fallbackPositionMs,
        onSeek = onSeek,
        isFullScreen = false,
        onToggleFullScreen = onToggleFullScreen,
        fontScale = fontScale,
        romanizationMode = romanizationMode,
        translationMode = translationMode,
        isPlaying = isPlaying,
        positionMsFlow = positionMsFlow,
        modifier = Modifier
            .fillMaxWidth()
            .height(420.dp)
    )
}

/**
 * Renders a single-line metadata label inside a fixed font-scaled vertical slot so
 * non-Latin / CJK fallback font metrics cannot alter container height across tracks.
 */
@Composable
private fun StableSingleLineTextSlot(
    text: String,
    style: TextStyle,
    slotHeightSp: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    enableMarquee: Boolean = true
) {
    val slotHeight: Dp = with(LocalDensity.current) { slotHeightSp.toDp() }
    val normalizedStyle = style.copy(
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both
        )
    )
    Box(
        modifier = modifier.height(slotHeight),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = normalizedStyle,
            fontWeight = fontWeight,
            color = color,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (enableMarquee) {
                Modifier
                    .fillMaxWidth()
                    .basicMarquee(iterations = Int.MAX_VALUE)
            } else {
                Modifier.fillMaxWidth()
            }
        )
    }
}

@Composable
private fun StableSingleLineArtistSlot(
    artists: List<String>,
    fallbackArtist: String,
    onArtistClick: (String) -> Unit,
    style: TextStyle,
    slotHeightSp: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null
) {
    val slotHeight: Dp = with(LocalDensity.current) { slotHeightSp.toDp() }
    val normalizedStyle = style.copy(
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both
        ),
        textAlign = TextAlign.Center
    )
    Box(
        modifier = modifier.height(slotHeight),
        contentAlignment = Alignment.Center
    ) {
        com.secondjb.prism.ui.components.ClickableArtistLinks(
            artists = artists,
            fallbackText = fallbackArtist,
            onArtistClick = onArtistClick,
            style = normalizedStyle,
            fontWeight = fontWeight,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .basicMarquee(iterations = Int.MAX_VALUE)
        )
    }
}
