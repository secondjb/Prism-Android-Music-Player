package com.secondjb.prism

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.secondjb.prism.ui.icons.PrismIcons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.secondjb.prism.core.data.MediaStoreAudioRepository
import com.secondjb.prism.core.data.PlaylistRepository
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.core.playback.LocalPlaybackEngine
import com.secondjb.prism.core.update.UpdateChecker
import com.secondjb.prism.core.update.UpdateResult
import com.secondjb.prism.core.sync.discovery.NsdDiscoveryManager
import com.secondjb.prism.core.sync.protocol.CommandAction
import com.secondjb.prism.core.sync.transport.TransportConnectionState
import com.secondjb.prism.core.util.AudioPermissionManager
import com.secondjb.prism.domain.model.DemoDataProvider
import com.secondjb.prism.domain.model.PlaybackState
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.domain.playback.PlaybackController
import com.secondjb.prism.ui.components.FloatingNowPlayingBar
import com.secondjb.prism.ui.navigation.Screen
import com.secondjb.prism.ui.screens.library.LibraryScreen
import com.secondjb.prism.ui.screens.library.LibraryViewModel
import com.secondjb.prism.ui.screens.main.MainScreen
import com.secondjb.prism.ui.screens.main.MainViewModel
import com.secondjb.prism.ui.screens.stats.StatsScreen
import com.secondjb.prism.ui.screens.player.NowPlayingScreen
import com.secondjb.prism.ui.screens.settings.SettingsScreen
import com.secondjb.prism.ui.screens.sync.QrScannerDialog
import com.secondjb.prism.ui.screens.sync.SmartFileSyncSheet
import com.secondjb.prism.ui.screens.sync.SyncViewModel
import com.secondjb.prism.ui.screens.sync.TrackNotFoundSheet
import com.secondjb.prism.ui.theme.PrismDynamicThemeProvider
import com.secondjb.prism.ui.theme.PrismTheme

class MainActivity : ComponentActivity() {

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		enableEdgeToEdge()

		setContent {
			val context = LocalContext.current
			val appContext = context.applicationContext
			val preferencesRepository = remember { PrismPreferencesRepository(appContext) }
			val artistSplitRepository = remember { com.secondjb.prism.core.data.ArtistSplitRepository(appContext) }
			val repository = remember { MediaStoreAudioRepository(appContext, preferencesRepository, artistSplitRepository) }
			val playlistRepository = remember { PlaylistRepository(appContext) }
			val statsRepository = remember { com.secondjb.prism.core.stats.ListeningStatsRepository(appContext) }
			val playbackEngine = remember { LocalPlaybackEngine(appContext, statsRepository, preferencesRepository) }
			val audioOutputHelper = remember { com.secondjb.prism.core.util.AudioOutputDeviceHelper(appContext) }
			val isBluetoothConnected by audioOutputHelper.isBluetoothConnected.collectAsState()
			val bluetoothDeviceName by audioOutputHelper.bluetoothDeviceName.collectAsState()
			val sleepTimerManager = remember {
				com.secondjb.prism.core.playback.SleepTimerManager(playbackEngine).apply {
					isDrivenExternally = true
				}
			}
			val sleepTimerState by sleepTimerManager.timerState.collectAsState()
			val discoveryManager = remember {
				NsdDiscoveryManager(
					context = appContext,
					localDeviceIdProvider = { preferencesRepository.getOrCreateLocalDeviceId() },
					localDeviceName = android.os.Build.MODEL?.takeIf { it.isNotBlank() }?.let { "Prism Android ($it)" }
						?: "Prism Android Companion"
				)
			}
			val syncViewModel = remember {
				SyncViewModel(
					discoveryManager = discoveryManager,
					localTracksProvider = { repository.loadAllTracks() },
					preferencesRepository = preferencesRepository,
					statsRepository = statsRepository,
					playlistRepository = playlistRepository,
					cacheDir = appContext.cacheDir,
					context = appContext
				)
			}

			val mainViewModel = remember { MainViewModel(repository, statsRepository) }
			val artistImageRepository = remember { com.secondjb.prism.core.data.ArtistImageRepository(appContext, preferencesRepository) }
			val libraryViewModel = remember {
				val initialStartupScreen = preferencesRepository.preferences.value.defaultStartupScreen
				val startupChip = com.secondjb.prism.ui.screens.library.startupScreenToFilterChip(initialStartupScreen)
				LibraryViewModel(
					repository = repository,
					playlistRepository = playlistRepository,
					artistImageRepository = artistImageRepository,
					preferencesRepository = preferencesRepository,
					artistSplitRepository = artistSplitRepository,
					statsRepository = statsRepository,
					initialFilterChip = startupChip ?: com.secondjb.prism.ui.screens.library.LibraryFilterChip.ALL_SONGS,
					preferInitialFilterChip = startupChip != null
				)
			}

			LaunchedEffect(Unit) {
				libraryViewModel.onTrackAddedToPlaylist = { track, playlistId ->
					playbackEngine.addTrackToActivePlaylist(track, playlistId)
				}
				libraryViewModel.onPlaylistsChanged = {
					if (!syncViewModel.effectiveStatsOnly.value) {
						syncViewModel.sendPlaylistSync()
					}
				}
				syncViewModel.onRemoteStateReconciled = { remoteState ->
					if (!syncViewModel.effectiveStatsOnly.value) {
						val localState = playbackEngine.playbackState.value
						val isDesktopConnectedNow = syncViewModel.connectionState.value is TransportConnectionState.Connected
						val isDesktopOut = syncViewModel.isDesktopOutputEnabled.value
						val isLocalOut = syncViewModel.isLocalOutputEnabled.value
						val desktopIsAuthority = isDesktopConnectedNow && isDesktopOut
						val phoneIsMoreRecent = localState.isPlaying || (localState.lastActionTimestampMs > remoteState.lastActionTimestampMs && localState.currentTrack != null)

						if ((desktopIsAuthority || !phoneIsMoreRecent) && remoteState.currentTrack != null) {
							lifecycleScope.launch(Dispatchers.Default) {
								val localMatch = syncViewModel.findLocalMatch(remoteState.currentTrack) ?: remoteState.currentTrack
								val matchedQueue = if (isLocalOut) {
									remoteState.queue.map { syncViewModel.findLocalMatch(it) ?: it }
								} else {
									remoteState.queue
								}
								val matchedUserQueue = if (isLocalOut) {
									remoteState.userQueue.map { syncViewModel.findLocalMatch(it) ?: it }
								} else {
									remoteState.userQueue
								}
								kotlinx.coroutines.withContext(Dispatchers.Main) {
									playbackEngine.syncFromRemoteQueue(
										currentTrack = localMatch,
										queue = matchedQueue,
										userQueue = matchedUserQueue,
										positionMs = remoteState.positionMs,
										isPlaying = remoteState.isPlaying,
										loadToPlayer = isLocalOut,
										remoteIsShuffled = remoteState.isShuffled,
										remoteRepeatMode = remoteState.repeatMode
									)
								}
							}
						}
					}
				}
			}

			val userPreferences by preferencesRepository.preferences.collectAsState()

			val localPlaybackState by playbackEngine.playbackState.collectAsState()
			val remotePlaybackState by syncViewModel.remotePlaybackState.collectAsState()
			val activeDeviceId by syncViewModel.activeDeviceId.collectAsState()

			val connectionState by syncViewModel.connectionState.collectAsState()
			val effectiveStatsOnly by syncViewModel.effectiveStatsOnly.collectAsState()
			val statsOnlyStatusMessage by syncViewModel.statsOnlyStatusMessage.collectAsState()
			val isTransportConnected = connectionState is TransportConnectionState.Connected
			val isDesktopConnected = isTransportConnected && !effectiveStatsOnly
			val isDesktopOutputEnabled by syncViewModel.isDesktopOutputEnabled.collectAsState()
			val isLocalOutputEnabled by syncViewModel.isLocalOutputEnabled.collectAsState()
			val connectedServerName by syncViewModel.connectedServerName.collectAsState()
			val connectedEndpoint by syncViewModel.connectedEndpoint.collectAsState()
			val pairingError by syncViewModel.lastPairingError.collectAsState()
			val discoveredDevices by syncViewModel.discoveredDevices.collectAsState()
			val pairedDevices by syncViewModel.pairedDevices.collectAsState()
			val starredDeviceId by syncViewModel.starredDeviceId.collectAsState()
			val scope = rememberCoroutineScope()
			var sleepTimerJustPaused by remember { mutableStateOf(false) }

			// Effective playback state prefers remote companion state when desktop output is active
			val effectivePlaybackState = if (isDesktopConnected && isDesktopOutputEnabled && remotePlaybackState != null) {
				remotePlaybackState!!
			} else {
				localPlaybackState
			}
			val activePositionMsFlow = if (isDesktopConnected && isDesktopOutputEnabled && remotePlaybackState != null) {
				syncViewModel.remotePositionMsFlow
			} else {
				playbackEngine.positionMsFlow
			}

			val isRemoteOnlyActive = isDesktopConnected && isDesktopOutputEnabled && !isLocalOutputEnabled
			val shouldShowRemoteInNotification = isDesktopConnected && isDesktopOutputEnabled && (
				!isLocalOutputEnabled || (remotePlaybackState?.isPlaying == true && !localPlaybackState.isPlaying && localPlaybackState.currentTrack == null)
			)

			var lastKnownRemoteState by remember { mutableStateOf<PlaybackState?>(null) }
			var skipNextDisconnectHandoff by remember { mutableStateOf(false) }
			var wasStatsOnlyMode by remember { mutableStateOf(effectiveStatsOnly) }
			LaunchedEffect(remotePlaybackState, effectiveStatsOnly) {
				if (!effectiveStatsOnly && remotePlaybackState != null) {
					lastKnownRemoteState = remotePlaybackState
				}
			}

			LaunchedEffect(isDesktopConnected, effectiveStatsOnly) {
				val exitedStatsOnly = !effectiveStatsOnly && wasStatsOnlyMode
				wasStatsOnlyMode = effectiveStatsOnly

				if (effectiveStatsOnly) {
					// Never run disconnect handoff when entering/staying in stats-only mode:
					// doing so could start phantom local playback or load an unplayable remote URI.
					lastKnownRemoteState = null
					skipNextDisconnectHandoff = false
					playbackEngine.isRemoteOnlyActive = false
					playbackEngine.restoreLocalOutput()
					com.secondjb.prism.core.service.MediaSessionBridge.isRemoteActive = false
					com.secondjb.prism.core.service.MediaSessionBridge.isRemotePlaying = false
					com.secondjb.prism.core.service.MediaSessionBridge.onStateChanged?.invoke()
					return@LaunchedEffect
				}

				if (exitedStatsOnly) {
					// Exiting stats-only mode should cleanly resume normal sync without a fake disconnect handoff.
					skipNextDisconnectHandoff = false
					lastKnownRemoteState = null
					playbackEngine.isRemoteOnlyActive = isRemoteOnlyActive
					if (isRemoteOnlyActive) {
						playbackEngine.silenceLocalOutput()
					} else {
						playbackEngine.restoreLocalOutput()
					}
					return@LaunchedEffect
				}

				if (!isDesktopConnected) {
					playbackEngine.restoreLocalOutput()
					playbackEngine.isRemoteOnlyActive = false
					if (skipNextDisconnectHandoff) {
						skipNextDisconnectHandoff = false
						lastKnownRemoteState = null
					} else {
						val lastRemote = lastKnownRemoteState
						lastKnownRemoteState = null
						if (lastRemote?.currentTrack != null) {
							val remotePos = syncViewModel.remotePositionMsFlow.value.takeIf { it > 0L } ?: lastRemote.positionMs
							val matchedTrack = syncViewModel.findLocalMatch(lastRemote.currentTrack) ?: lastRemote.currentTrack
							val matchedQueue = lastRemote.queue.map { syncViewModel.findLocalMatch(it) ?: it }
							val matchedUserQueue = lastRemote.userQueue.map { syncViewModel.findLocalMatch(it) ?: it }
							playbackEngine.handoffFromRemote(
								track = matchedTrack,
								queue = if (matchedQueue.isNotEmpty()) matchedQueue else listOf(matchedTrack),
								positionMs = remotePos,
								isPlaying = lastRemote.isPlaying,
								userQueue = matchedUserQueue,
								remoteIsShuffled = lastRemote.isShuffled,
								remoteRepeatMode = lastRemote.repeatMode
							)
						}
					}
				}
			}

			LaunchedEffect(isRemoteOnlyActive, userPreferences.preventDoubleCounting, userPreferences.isStatsCollectionEnabled) {
				playbackEngine.isRemoteOnlyActive = isRemoteOnlyActive
				playbackEngine.preventDoubleCounting = userPreferences.preventDoubleCounting
				playbackEngine.isStatsCollectionEnabled = userPreferences.isStatsCollectionEnabled
			}

			// Immediately pause local audio when local output is toggled off; restore when toggled on
			LaunchedEffect(isLocalOutputEnabled) {
				if (!isLocalOutputEnabled) {
					playbackEngine.silenceLocalOutput()
				} else {
					playbackEngine.restoreLocalOutput()
				}
			}

			// Wire up SleepTimerManager callbacks for local pause & remote desktop sync
			LaunchedEffect(sleepTimerManager, isDesktopConnected, isDesktopOutputEnabled) {
				sleepTimerManager.onStopPlaybackCallback = {
					sleepTimerJustPaused = true
					scope.launch {
						kotlinx.coroutines.delay(3000L)
						sleepTimerJustPaused = false
					}
					if (isDesktopConnected && isDesktopOutputEnabled) {
						syncViewModel.sendRemoteCommand(CommandAction.PAUSE)
					}
					if (playbackEngine.playbackState.value.isPlaying) {
						playbackEngine.pause()
					}
				}
				sleepTimerManager.onStartSleepTimerCallback = { mode, value ->
					if (isDesktopConnected && mode == com.secondjb.prism.core.playback.SleepTimerMode.TIME) {
						syncViewModel.sendSleepTimerCommand("time", value)
					}
				}
				sleepTimerManager.onCancelSleepTimerCallback = {
					if (isDesktopConnected) {
						syncViewModel.sendCancelSleepTimerCommand()
					}
				}
			}

			// Keep Android Quick Settings & Lockscreen media notification in sync with PC track
			LaunchedEffect(
				remotePlaybackState?.currentTrack?.title,
				remotePlaybackState?.isPlaying,
				shouldShowRemoteInNotification,
				isDesktopConnected
			) {
				if (shouldShowRemoteInNotification) {
					val remote = remotePlaybackState ?: return@LaunchedEffect
					val remoteTrack = remote.currentTrack ?: return@LaunchedEffect
					val localMatch = syncViewModel.findLocalMatch(remoteTrack)
					val playableUri = localMatch?.uri ?: syncViewModel.getAllLocalTracks().firstOrNull()?.uri ?: remoteTrack.uri

					com.secondjb.prism.core.service.MediaSessionBridge.isRemotePlaying = remote.isPlaying
					com.secondjb.prism.core.service.MediaSessionBridge.remotePositionMs = remote.positionMs
					com.secondjb.prism.core.service.MediaSessionBridge.remoteDurationMs = remote.durationMs
					com.secondjb.prism.core.service.MediaSessionBridge.onStateChanged?.invoke()

					playbackEngine.syncRemoteMetadata(
						remoteTrack = remoteTrack,
						playableUri = playableUri,
						isPlaying = remote.isPlaying,
						positionMs = remote.positionMs,
						serverName = connectedServerName?.ifBlank { "Desktop" } ?: "Desktop"
					)
				} else if (isLocalOutputEnabled) {
					com.secondjb.prism.core.service.MediaSessionBridge.isRemoteActive = false
					com.secondjb.prism.core.service.MediaSessionBridge.onStateChanged?.invoke()
					playbackEngine.restoreLocalOutput()
				}
			}

			// Multi-room synchronization: when both Windows and Phone outputs are enabled, keep them in sync!
			LaunchedEffect(remotePlaybackState?.currentTrack?.title, remotePlaybackState?.isPlaying, isDesktopOutputEnabled, isLocalOutputEnabled, isDesktopConnected, sleepTimerJustPaused) {
				if (!isDesktopConnected || !isDesktopOutputEnabled || !isLocalOutputEnabled || sleepTimerJustPaused) return@LaunchedEffect
				val remote = remotePlaybackState ?: return@LaunchedEffect
				val remoteTrack = remote.currentTrack ?: return@LaunchedEffect
				val localState = playbackEngine.playbackState.value

				val phoneJustActed = (System.currentTimeMillis() - localState.lastActionTimestampMs) < 2500L
				if (phoneJustActed && localState.currentTrack != null) {
					return@LaunchedEffect
				}

				val isSameTrack = localState.currentTrack != null && (
					localState.currentTrack?.title.equals(remoteTrack.title, ignoreCase = true) ||
					(localState.currentTrack?.filePath ?: localState.currentTrack?.uri)?.substringAfterLast('/')?.equals(
						remoteTrack.uri.substringAfterLast('/'), ignoreCase = true
					) == true
				)

				if (!isSameTrack) {
					val match = syncViewModel.findLocalMatch(remoteTrack) ?: remoteTrack
					val matchedQueue = remote.queue.map { syncViewModel.findLocalMatch(it) ?: it }
					val matchedUserQueue = remote.userQueue.map { syncViewModel.findLocalMatch(it) ?: it }
					playbackEngine.handoffFromRemote(
						track = match,
						queue = if (matchedQueue.isNotEmpty()) matchedQueue else listOf(match),
						positionMs = remote.positionMs,
						isPlaying = remote.isPlaying,
						userQueue = matchedUserQueue,
						remoteIsShuffled = remote.isShuffled,
						remoteRepeatMode = remote.repeatMode
					)
				} else {
					if (remote.isPlaying && !localState.isPlaying) {
						playbackEngine.play()
					} else if (!remote.isPlaying && localState.isPlaying) {
						playbackEngine.pause()
					}

					val remotePos = syncViewModel.remotePositionMsFlow.value
					val localPos = playbackEngine.positionMsFlow.value
					val drift = Math.abs(remotePos - localPos)
					val isNearEnd = remote.durationMs > 0L && remotePos >= (remote.durationMs - 3000L)
					if (drift > 1500L && !isNearEnd) {
						playbackEngine.seekTo(remotePos)
					}
				}
			}


			// Unified command handlers for single or simultaneous dual output
			val handlePlayTrack: (Track, List<Track>) -> Unit = { track, queue ->
				val activePlaylistId = libraryViewModel.uiState.value.activePlaylist?.id
				val desktopActive = isDesktopConnected && isDesktopOutputEnabled
				val localActive = isLocalOutputEnabled
				val filename = (track.filePath ?: track.uri).substringAfterLast('/').substringAfterLast('\\')

				if (isDesktopConnected) {
					val queueFns = queue.take(500).map {
						(it.filePath ?: it.uri).substringAfterLast('/').substringAfterLast('\\')
					}
					syncViewModel.sendPlayTrackCommand(
						trackTitle = track.title,
						trackArtist = track.artist,
						trackFilename = filename,
						trackUri = track.uri,
						queueFilenames = queueFns
					)
					if (!desktopActive) {
						// Keep PC in sync with track/queue, but paused so PC audio stays quiet
						syncViewModel.sendRemoteCommand(CommandAction.PAUSE)
					}
				}

				if (localActive || !isDesktopConnected) {
					playbackEngine.restoreLocalOutput()
					playbackEngine.playTrack(track, queue, activePlaylistId)
				}
			}

			val handleShuffleAll: (List<Track>) -> Unit = { tracks ->
				if (tracks.isNotEmpty()) {
					val activePlaylistId = libraryViewModel.uiState.value.activePlaylist?.id
					val desktopActive = isDesktopConnected && isDesktopOutputEnabled
					val localActive = isLocalOutputEnabled

					val queueToSync: List<Track>
					val firstTrack: Track
					if (localActive || !isDesktopConnected) {
						playbackEngine.restoreLocalOutput()
						playbackEngine.shufflePlay(tracks, activePlaylistId)
						val st = playbackEngine.playbackState.value
						queueToSync = st.queue.ifEmpty { tracks }
						firstTrack = st.currentTrack ?: queueToSync.first()
					} else {
						queueToSync = tracks.shuffled()
						firstTrack = queueToSync.first()
					}

					if (isDesktopConnected) {
						val filename = (firstTrack.filePath ?: firstTrack.uri).substringAfterLast('/').substringAfterLast('\\')
						val queueFns = queueToSync.take(500).map {
							(it.filePath ?: it.uri).substringAfterLast('/').substringAfterLast('\\')
						}
						syncViewModel.sendPlayTrackCommand(
							trackTitle = firstTrack.title,
							trackArtist = firstTrack.artist,
							trackFilename = filename,
							trackUri = firstTrack.uri,
							queueFilenames = queueFns
						)
						if (!desktopActive) {
							syncViewModel.sendRemoteCommand(CommandAction.PAUSE)
						}
					}
				}
			}

			val handleTogglePlayPause: () -> Unit = {
				val desktopActive = isDesktopConnected && isDesktopOutputEnabled
				val localActive = isLocalOutputEnabled

				if (desktopActive && localActive) {
					// Multi-room synchronization: align both devices to the same target state
					val shouldPlay = !effectivePlaybackState.isPlaying
					if (shouldPlay) {
						syncViewModel.sendRemoteCommand(CommandAction.PLAY)
						playbackEngine.restoreLocalOutput()
						playbackEngine.play()
					} else {
						syncViewModel.sendRemoteCommand(CommandAction.PAUSE)
						playbackEngine.pause()
					}
				} else if (desktopActive) {
					syncViewModel.sendRemoteCommand(CommandAction.TOGGLE_PLAY_PAUSE)
				} else if (localActive || !isDesktopConnected) {
					playbackEngine.restoreLocalOutput()
					playbackEngine.togglePlayPause()
				}
			}

			val handleSeek: (Long) -> Unit = { pos ->
				val desktopActive = isDesktopConnected && isDesktopOutputEnabled
				val localActive = isLocalOutputEnabled

				if (desktopActive) {
					syncViewModel.sendRemoteCommand(CommandAction.SEEK, seekMs = pos)
				}
				if (localActive || !isDesktopConnected) {
					playbackEngine.restoreLocalOutput()
					playbackEngine.seekTo(pos)
				}
			}

			val handleSkipNext: () -> Unit = {
				val desktopActive = isDesktopConnected && isDesktopOutputEnabled
				val localActive = isLocalOutputEnabled

				if (desktopActive) {
					syncViewModel.sendRemoteCommand(CommandAction.SKIP_NEXT)
				} else if (localActive || !isDesktopConnected) {
					playbackEngine.restoreLocalOutput()
					playbackEngine.skipNext()
				}
			}

			val handleSkipPrevious: () -> Unit = {
				val desktopActive = isDesktopConnected && isDesktopOutputEnabled
				val localActive = isLocalOutputEnabled

				if (desktopActive) {
					syncViewModel.sendRemoteCommand(CommandAction.SKIP_PREVIOUS)
				} else if (localActive || !isDesktopConnected) {
					playbackEngine.restoreLocalOutput()
					playbackEngine.skipPrevious()
				}
			}

			val handleToggleShuffle: () -> Unit = {
				val desktopActive = isDesktopConnected && isDesktopOutputEnabled
				val localActive = isLocalOutputEnabled

				if (desktopActive) {
					syncViewModel.sendRemoteCommand(CommandAction.TOGGLE_SHUFFLE)
				} else if (localActive || !isDesktopConnected) {
					playbackEngine.restoreLocalOutput()
					playbackEngine.toggleShuffle()
				}
			}

			val handleCycleRepeatMode: () -> Unit = {
				val nextMode = effectivePlaybackState.repeatMode.next()
				val desktopActive = isDesktopConnected && isDesktopOutputEnabled
				val localActive = isLocalOutputEnabled

				if (desktopActive) {
					syncViewModel.sendRemoteCommand(CommandAction.SET_REPEAT, repeatMode = nextMode)
				} else if (localActive || !isDesktopConnected) {
					playbackEngine.restoreLocalOutput()
					playbackEngine.setRepeatMode(nextMode)
				}
			}

			val handlePlayNext: (Track) -> Unit = { track ->
				playbackEngine.playNext(track)
				if (isDesktopConnected) {
					syncViewModel.sendPlayNextCommand(track)
				}
			}

			val handlePlayNowPreservingQueue: (Track) -> Unit = { track ->
				handlePlayNext(track)
				handleSkipNext()
			}

			val handleAddToQueue: (Track) -> Unit = { track ->
				playbackEngine.addToQueue(track)
				if (isDesktopConnected) {
					syncViewModel.sendAddToQueueCommand(track)
				}
			}

			val handleToggleDesktopOutput: (Boolean) -> Unit = { enabled ->
				val wasDesktopActive = isDesktopOutputEnabled
				val wasLocalActive = isLocalOutputEnabled
				syncViewModel.toggleDesktopOutput(enabled)

				if (enabled && !wasDesktopActive) {
					// Handoff to Desktop: transfer local phone's current track, queue, and seek position to PC!
					val local = playbackEngine.playbackState.value
					val localTrack = local.currentTrack
					if (localTrack != null) {
						val filename = (localTrack.filePath ?: localTrack.uri).substringAfterLast('/').substringAfterLast('\\')
						val queueFns = local.queue.take(500).map {
							(it.filePath ?: it.uri).substringAfterLast('/').substringAfterLast('\\')
						}
						syncViewModel.sendPlayTrackCommand(
							trackTitle = localTrack.title,
							trackArtist = localTrack.artist,
							trackFilename = filename,
							trackUri = localTrack.uri,
							queueFilenames = queueFns,
							seekPositionMs = playbackEngine.positionMsFlow.value
						)
						if (!local.isPlaying) {
							syncViewModel.sendRemoteCommand(CommandAction.PAUSE)
						}
					}
					if (!syncViewModel.isLocalOutputEnabled.value) {
						playbackEngine.silenceLocalOutput()
					}
				} else if (!enabled && wasDesktopActive) {
					// Desktop toggled OFF: handoff to local phone without restarting track or queue!
					playbackEngine.restoreLocalOutput()
					val remote = remotePlaybackState
					val remoteTrack = remote?.currentTrack
					if (remote != null && remoteTrack != null) {
						val localMatch = syncViewModel.findLocalMatch(remoteTrack) ?: remoteTrack
						val matchedQueue = remote.queue.map { syncViewModel.findLocalMatch(it) ?: it }.ifEmpty { listOf(localMatch) }
						val matchedUserQueue = remote.userQueue.map { syncViewModel.findLocalMatch(it) ?: it }
						playbackEngine.handoffFromRemote(
							track = localMatch,
							queue = matchedQueue,
							positionMs = syncViewModel.remotePositionMsFlow.value,
							isPlaying = remote.isPlaying,
							userQueue = matchedUserQueue,
							remoteIsShuffled = remote.isShuffled,
							remoteRepeatMode = remote.repeatMode
						)
					}
				}
			}

			val handleToggleLocalOutput: (Boolean) -> Unit = { enabled ->
				val wasLocalActive = isLocalOutputEnabled
				val wasDesktopActive = isDesktopOutputEnabled
				syncViewModel.toggleLocalOutput(enabled)

				if (enabled && !wasLocalActive) {
					// Handoff to Phone: take over seamlessly from PC's current track, position, and queue!
					playbackEngine.restoreLocalOutput()
					val remote = remotePlaybackState
					val remoteTrack = remote?.currentTrack
					if (remote != null && remoteTrack != null) {
						val localMatch = syncViewModel.findLocalMatch(remoteTrack) ?: remoteTrack
						val matchedQueue = remote.queue.map { syncViewModel.findLocalMatch(it) ?: it }.ifEmpty { listOf(localMatch) }
						val matchedUserQueue = remote.userQueue.map { syncViewModel.findLocalMatch(it) ?: it }
						playbackEngine.handoffFromRemote(
							track = localMatch,
							queue = matchedQueue,
							positionMs = syncViewModel.remotePositionMsFlow.value,
							isPlaying = remote.isPlaying,
							userQueue = matchedUserQueue,
							remoteIsShuffled = remote.isShuffled,
							remoteRepeatMode = remote.repeatMode
						)
						if (!syncViewModel.isDesktopOutputEnabled.value) {
							syncViewModel.sendRemoteCommand(CommandAction.PAUSE)
						}
					}
				} else if (!enabled && wasLocalActive) {
					// Local Phone toggled OFF
					playbackEngine.silenceLocalOutput()
					if (syncViewModel.isDesktopOutputEnabled.value && !wasDesktopActive) {
						val local = playbackEngine.playbackState.value
						val localTrack = local.currentTrack
						if (localTrack != null) {
							val filename = (localTrack.filePath ?: localTrack.uri).substringAfterLast('/').substringAfterLast('\\')
							val queueFns = local.queue.take(500).map {
								(it.filePath ?: it.uri).substringAfterLast('/').substringAfterLast('\\')
							}
							syncViewModel.sendPlayTrackCommand(
								trackTitle = localTrack.title,
								trackArtist = localTrack.artist,
								trackFilename = filename,
								trackUri = localTrack.uri,
								queueFilenames = queueFns,
								seekPositionMs = playbackEngine.positionMsFlow.value
							)
						}
					}
				}
			}

			LaunchedEffect(shouldShowRemoteInNotification, connectedServerName, isDesktopConnected, isDesktopOutputEnabled, isLocalOutputEnabled) {
				com.secondjb.prism.core.service.MediaSessionBridge.isRemoteActive = shouldShowRemoteInNotification
				com.secondjb.prism.core.service.MediaSessionBridge.remoteServerName = connectedServerName?.ifBlank { "Desktop" } ?: "Desktop"
				com.secondjb.prism.core.service.MediaSessionBridge.onRemotePlay = {
					syncViewModel.sendRemoteCommand(CommandAction.PLAY)
				}
				com.secondjb.prism.core.service.MediaSessionBridge.onRemotePause = {
					syncViewModel.sendRemoteCommand(CommandAction.PAUSE)
				}
				com.secondjb.prism.core.service.MediaSessionBridge.onRemoteSkipNext = {
					syncViewModel.sendRemoteCommand(CommandAction.SKIP_NEXT)
				}
				com.secondjb.prism.core.service.MediaSessionBridge.onRemoteSkipPrevious = {
					syncViewModel.sendRemoteCommand(CommandAction.SKIP_PREVIOUS)
				}
				com.secondjb.prism.core.service.MediaSessionBridge.onRemoteSeek = { pos ->
					syncViewModel.sendRemoteCommand(CommandAction.SEEK, seekMs = pos)
				}
				com.secondjb.prism.core.service.MediaSessionBridge.onLocalPlay = {
					if (isDesktopConnected && isDesktopOutputEnabled && isLocalOutputEnabled) {
						syncViewModel.sendRemoteCommand(CommandAction.PLAY)
					}
				}
				com.secondjb.prism.core.service.MediaSessionBridge.onLocalPause = {
					if (isDesktopConnected && isDesktopOutputEnabled && isLocalOutputEnabled) {
						syncViewModel.sendRemoteCommand(CommandAction.PAUSE)
					}
				}
				com.secondjb.prism.core.service.MediaSessionBridge.onAudioBecomingNoisy = {
					if (isDesktopConnected && isDesktopOutputEnabled && isLocalOutputEnabled) {
						syncViewModel.sendRemoteCommand(CommandAction.PAUSE)
						playbackEngine.pause()
					} else if (isLocalOutputEnabled) {
						playbackEngine.pause()
					}
				}
			}

			var isNowPlayingExpanded by remember { mutableStateOf(false) }
			var showQrPairingDialog by remember { mutableStateOf(false) }
			var showSmartFileSyncSheet by remember { mutableStateOf(false) }
			val trackNotFoundEvent by syncViewModel.trackNotFoundPrompt.collectAsState()
			val fileSyncState by syncViewModel.fileSyncState.collectAsState()

			// Fallback demo tracks if device library is empty initially - ALWAYS start in paused state
			LaunchedEffect(Unit) {
				val tracks = repository.loadAllTracks()
				if (tracks.isEmpty() && playbackEngine.playbackState.value.currentTrack == null) {
					val demoTrack = DemoDataProvider.demoTracks.first()
					playbackEngine.prepareTrack(demoTrack, DemoDataProvider.demoTracks)
				}
			}



			// Automatic GitHub Update Check on Launch
			var updateBannerInfo by remember { mutableStateOf<UpdateResult.UpdateAvailable?>(null) }
			LaunchedEffect(userPreferences.checkUpdatesOnStartup) {
				if (userPreferences.checkUpdatesOnStartup) {
					val result = UpdateChecker.checkForUpdates()
					if (result is UpdateResult.UpdateAvailable) {
						updateBannerInfo = result
					}
				}
			}
			LaunchedEffect(updateBannerInfo) {
				if (updateBannerInfo != null) {
					delay(12000L)
					updateBannerInfo = null
				}
			}

			// Request audio permission on first launch
			val permissionLauncher = rememberLauncherForActivityResult(
				contract = ActivityResultContracts.RequestPermission()
			) { isGranted ->
				if (isGranted) {
					mainViewModel.loadDashboard()
					libraryViewModel.loadLibrary()
				}
			}

			LaunchedEffect(Unit) {
				if (!AudioPermissionManager.hasAudioPermission(context)) {
					permissionLauncher.launch(AudioPermissionManager.getRequiredAudioPermission())
				}
			}

			DisposableEffect(playbackEngine, audioOutputHelper, sleepTimerManager, syncViewModel) {
				onDispose {
					playbackEngine.release()
					audioOutputHelper.unregister()
					sleepTimerManager.release()
					syncViewModel.cleanup()
				}
			}

			var isAppForeground by remember { mutableStateOf(true) }
			val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
			DisposableEffect(lifecycleOwner, syncViewModel, playbackEngine) {
				val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
					when (event) {
						androidx.lifecycle.Lifecycle.Event.ON_START -> {
							isAppForeground = true
							syncViewModel.setAppForeground(true)
							playbackEngine.setAppForeground(true)
						}
						androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
							isAppForeground = false
							syncViewModel.setAppForeground(false)
							playbackEngine.setAppForeground(false)
						}
						else -> Unit
					}
				}
				lifecycleOwner.lifecycle.addObserver(observer)
				onDispose {
					lifecycleOwner.lifecycle.removeObserver(observer)
				}
			}

			// Feed effective playback state to sleepTimerManager so both local and remote tracks count down and pause properly
			val latestEffectivePlaybackState by androidx.compose.runtime.rememberUpdatedState(effectivePlaybackState)
			LaunchedEffect(latestEffectivePlaybackState) {
				sleepTimerManager.handlePlaybackStateUpdate(
					latestEffectivePlaybackState.copy(positionMs = activePositionMsFlow.value)
				)
			}
			LaunchedEffect(activePositionMsFlow) {
				activePositionMsFlow.collect { posMs ->
					sleepTimerManager.handlePlaybackStateUpdate(latestEffectivePlaybackState.copy(positionMs = posMs))
				}
			}

			// Retain last valid artwork URI so dynamic theme colors never flash or revert to default
			var lastValidArtworkUri by remember { mutableStateOf<String?>(null) }
			LaunchedEffect(effectivePlaybackState.currentTrack?.artworkUri) {
				val uri = effectivePlaybackState.currentTrack?.artworkUri
				if (!uri.isNullOrBlank()) {
					lastValidArtworkUri = uri
				}
			}
			val activeArtworkData = if (userPreferences.isDynamicThemingEnabled) {
				effectivePlaybackState.currentTrack?.artworkUri ?: lastValidArtworkUri
			} else null

			var libraryNavNonce by remember { mutableStateOf(0) }
			var deepOpenRequest by remember { mutableStateOf<Pair<com.secondjb.prism.ui.theme.NavShortcutAction, Int>?>(null) }
			var deepOpenNonce by remember { mutableStateOf(0) }
			val navStatePrefs = remember { getSharedPreferences("prism_nav_state", android.content.Context.MODE_PRIVATE) }
			var lastUsedPlaylistId by remember { mutableStateOf(navStatePrefs.getString("last_used_playlist_id", null)) }
			val libraryUiStateForRecent by libraryViewModel.uiState.collectAsState()
			LaunchedEffect(libraryUiStateForRecent.activePlaylist?.id) {
				val activeId = libraryUiStateForRecent.activePlaylist?.id
				if (!activeId.isNullOrBlank()) {
					lastUsedPlaylistId = activeId
					navStatePrefs.edit().putString("last_used_playlist_id", activeId).apply()
				}
			}
			val navigateToArtistInLibrary: (String) -> Unit = { artistName ->
				isNowPlayingExpanded = false
				val state = libraryViewModel.uiState.value
				val match = state.artists.firstOrNull { it.name.equals(artistName, ignoreCase = true) }
				if (match != null) {
					libraryViewModel.setFilterChip(com.secondjb.prism.ui.screens.library.LibraryFilterChip.ARTISTS)
					libraryViewModel.openArtist(match)
				} else {
					libraryViewModel.openArtist(null)
					libraryViewModel.setFilterChip(com.secondjb.prism.ui.screens.library.LibraryFilterChip.ARTISTS)
					libraryViewModel.setSearchQuery(artistName)
				}
				libraryNavNonce++
			}

			// Dynamic Palette Provider adapts all screens to active album art!
			PrismDynamicThemeProvider(
				artworkData = activeArtworkData,
				themeMode = com.secondjb.prism.ui.theme.ThemeMode.fromKey(userPreferences.themeMode),
				oledBlack = userPreferences.oledBlack,
				colorSource = com.secondjb.prism.ui.theme.ColorSource.fromKey(userPreferences.colorSource),
				customSeedColorArgb = userPreferences.customSeedColorArgb
			) {
				Box(modifier = Modifier.fillMaxSize()) {
					PrismAppRoot(
						mainViewModel = mainViewModel,
						libraryViewModel = libraryViewModel,
						preferencesRepository = preferencesRepository,
						playbackState = effectivePlaybackState,
						playbackEngine = playbackEngine,
						positionMsFlow = activePositionMsFlow,
						navigateToLibraryNonce = libraryNavNonce,
						isAppForeground = isAppForeground,
						miniPlayerSeekbarStyle = com.secondjb.prism.ui.theme.SeekbarStyle.fromKey(userPreferences.miniPlayerSeekbarStyle),
						showStatsNavTab = userPreferences.showStatsNavTab,
						homeDoubleTapAction = com.secondjb.prism.ui.theme.NavShortcutAction.fromKey(userPreferences.homeDoubleTapAction),
						libraryDoubleTapAction = com.secondjb.prism.ui.theme.NavShortcutAction.fromKey(userPreferences.libraryDoubleTapAction),
						settingsDoubleTapAction = com.secondjb.prism.ui.theme.NavShortcutAction.fromKey(userPreferences.settingsDoubleTapAction),
						onPlayTrack = handlePlayTrack,
						onPlayNow = handlePlayNowPreservingQueue,
						onPlayNext = handlePlayNext,
						onAddToQueue = handleAddToQueue,
						onTogglePlayPause = handleTogglePlayPause,
						onSkipNext = handleSkipNext,
						onSkipPrevious = handleSkipPrevious,
						onShuffleAll = {
							val tracks = libraryViewModel.uiState.value.tracks.ifEmpty { DemoDataProvider.demoTracks }
							handleShuffleAll(tracks)
						},
						onExpandNowPlaying = {
							deepOpenRequest = null
							isNowPlayingExpanded = true
						},
						onDeepOpenShortcut = { action ->
							isNowPlayingExpanded = true
							deepOpenRequest = action to (++deepOpenNonce)
						},
						lastUsedPlaylistId = lastUsedPlaylistId,
						onOpenQrPairing = {
							showQrPairingDialog = true
						},
						onRescanLibrary = {
							repository.invalidateCache()
							libraryViewModel.loadLibrary(forceRefresh = true)
							syncViewModel.refreshLocalTracks()
						},
						isRemoteActive = isRemoteOnlyActive,
						isBluetoothActive = isBluetoothConnected && !isRemoteOnlyActive,
						bluetoothDeviceName = bluetoothDeviceName,
						remoteDeviceName = if (effectiveStatsOnly) "Desktop" else (connectedServerName?.ifBlank { "Desktop" } ?: "Desktop"),
						connectedDeviceName = connectedServerName,
						connectedDeviceId = connectedEndpoint?.deviceId,
						isDesktopConnected = isTransportConnected,
						isStatsOnlyActive = effectiveStatsOnly,
						statsOnlyStatusMessage = statsOnlyStatusMessage,
						onToggleStatsOnlySync = { syncViewModel.setStatsOnlySync(it) },
						pairedDevices = pairedDevices,
						onConnectToPairedDevice = { syncViewModel.connectToPairedDevice(it) },
						onDeletePairedDevice = { syncViewModel.deletePairing(it) },
						onOpenSmartFileSync = {
							syncViewModel.requestManifestDiff()
							showSmartFileSyncSheet = true
						},
						onSyncStatsNow = {
							syncViewModel.syncStatsNow()
						},
						onClearStatsHistory = {
							scope.launch { statsRepository.clearHistory() }
						},
						defaultStartupScreen = userPreferences.defaultStartupScreen
					)

					// BackHandler collapses now playing before exiting app
					BackHandler(enabled = isNowPlayingExpanded) {
						deepOpenRequest = null
						isNowPlayingExpanded = false
					}

					var lastKnownTrack by remember { mutableStateOf<Track?>(null) }
					LaunchedEffect(effectivePlaybackState.currentTrack) {
						if (effectivePlaybackState.currentTrack != null) {
							lastKnownTrack = effectivePlaybackState.currentTrack
						}
					}
					val activeTrackForNowPlaying = effectivePlaybackState.currentTrack ?: lastKnownTrack

					// Full-Screen Now Playing View (PixelPlayer & LastWave inspired)
					AnimatedVisibility(
						visible = isNowPlayingExpanded && activeTrackForNowPlaying != null,
						enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
						exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
					) {
						val stateForNowPlaying = if (effectivePlaybackState.currentTrack == null && activeTrackForNowPlaying != null) {
							effectivePlaybackState.copy(currentTrack = activeTrackForNowPlaying)
						} else {
							effectivePlaybackState
						}
						val artistSplitSnapshot by artistSplitRepository.snapshot.collectAsState()
						val libraryStateForQueue by libraryViewModel.uiState.collectAsState()
						NowPlayingScreen(
							playbackState = stateForNowPlaying,
							allLibraryTracks = libraryStateForQueue.tracks,
							playlists = libraryStateForQueue.playlists,
							onPlayAllSongs = {
								val tracks = libraryStateForQueue.tracks
								if (tracks.isNotEmpty()) {
									handlePlayTrack(tracks.first(), tracks)
								}
							},
							onPlayPlaylist = { playlist ->
								val playlistTracks = playlist.trackIds.mapNotNull { id ->
									libraryStateForQueue.tracks.firstOrNull { it.id == id }
								}
								if (playlistTracks.isNotEmpty()) {
									handlePlayTrack(playlistTracks.first(), playlistTracks)
								}
							},
							preferencesRepository = preferencesRepository,
							artistSplitSnapshot = artistSplitSnapshot,
							onGoToArtist = navigateToArtistInLibrary,
							positionMsFlow = activePositionMsFlow,
							deepOpenRequest = deepOpenRequest,
							onTogglePlayPause = handleTogglePlayPause,
							onSeek = handleSeek,
							onSkipNext = handleSkipNext,
							onSkipPrevious = handleSkipPrevious,
							onToggleShuffle = handleToggleShuffle,
							onCycleRepeatMode = handleCycleRepeatMode,
							onDismiss = {
								deepOpenRequest = null
								isNowPlayingExpanded = false
							},
							onSelectQueueIndex = { index ->
								if (index in effectivePlaybackState.queue.indices) {
									val targetTrack = effectivePlaybackState.queue[index]
									val desktopActive = isDesktopConnected && isDesktopOutputEnabled
									val localActive = isLocalOutputEnabled

									if (isDesktopConnected) {
										val filename = (targetTrack.filePath ?: targetTrack.uri).substringAfterLast('/').substringAfterLast('\\')
										syncViewModel.sendPlayTrackCommand(
											trackTitle = targetTrack.title,
											trackArtist = targetTrack.artist,
											trackFilename = filename,
											trackUri = targetTrack.uri,
											queueFilenames = null,
											seekPositionMs = 0L
										)
										if (!desktopActive) {
											syncViewModel.sendRemoteCommand(CommandAction.PAUSE)
										}
									}

									if (localActive || !isDesktopConnected) {
										playbackEngine.restoreLocalOutput()
										playbackEngine.playQueueIndex(index)
									}
								}
							},
							onSelectUserQueueIndex = { index ->
								if (index in effectivePlaybackState.userQueue.indices) {
									val targetTrack = effectivePlaybackState.userQueue[index]
									val desktopActive = isDesktopConnected && isDesktopOutputEnabled
									val localActive = isLocalOutputEnabled

									if (isDesktopConnected) {
										val filename = (targetTrack.filePath ?: targetTrack.uri).substringAfterLast('/').substringAfterLast('\\')
										syncViewModel.sendPlayTrackCommand(
											trackTitle = targetTrack.title,
											trackArtist = targetTrack.artist,
											trackFilename = filename,
											trackUri = targetTrack.uri,
											queueFilenames = null,
											seekPositionMs = 0L
										)
										if (!desktopActive) {
											syncViewModel.sendRemoteCommand(CommandAction.PAUSE)
										}
									}

									if (localActive || !isDesktopConnected) {
										playbackEngine.restoreLocalOutput()
										playbackEngine.playUserQueueIndex(index)
									}
								}
							},
							onReorderUserQueue = { from, to ->
								if (isDesktopConnected && isDesktopOutputEnabled) {
									syncViewModel.sendReorderUserQueueCommand(from, to)
								}
								if (isLocalOutputEnabled || !isDesktopConnected) {
									playbackEngine.reorderUserQueue(from, to)
								}
							},
							onReorderContextQueue = { fromOffset, toOffset ->
								if (isDesktopConnected && isDesktopOutputEnabled) {
									syncViewModel.sendReorderContextQueueCommand(fromOffset, toOffset)
								}
								if (isLocalOutputEnabled || !isDesktopConnected) {
									playbackEngine.reorderContextQueue(fromOffset, toOffset)
								}
							},
							onRemoveQueueIndex = { index ->
								if (isDesktopConnected && isDesktopOutputEnabled) {
									syncViewModel.sendRemoveQueueIndexCommand(index)
								}
								if (isLocalOutputEnabled || !isDesktopConnected) {
									playbackEngine.removeFromQueue(index)
								}
							},
							onRemoveUserQueueIndex = { index ->
								if (isDesktopConnected && isDesktopOutputEnabled) {
									syncViewModel.sendRemoveUserQueueIndexCommand(index)
								}
								if (isLocalOutputEnabled || !isDesktopConnected) {
									playbackEngine.removeFromUserQueue(index)
								}
							},
							onClearQueue = {
								if (isDesktopConnected && isDesktopOutputEnabled) {
									syncViewModel.sendClearQueueCommand()
								}
								if (isLocalOutputEnabled || !isDesktopConnected) {
									playbackEngine.clearQueue()
								}
							},
							onAddToQueue = { track ->
								if (isDesktopConnected && isDesktopOutputEnabled) {
									syncViewModel.sendAddToQueueCommand(track)
								}
								if (isLocalOutputEnabled || !isDesktopConnected) {
									playbackEngine.addToQueue(track)
								}
							},
							onPlayNext = { track ->
								if (isDesktopConnected && isDesktopOutputEnabled) {
									syncViewModel.sendPlayNextCommand(track)
								}
								if (isLocalOutputEnabled || !isDesktopConnected) {
									playbackEngine.playNext(track)
								}
							},
							onReshuffleUpcoming = {
								val desktopActive = isDesktopConnected && isDesktopOutputEnabled
								if (desktopActive) {
									syncViewModel.sendRemoteCommand(CommandAction.RESHUFFLE_UPCOMING)
								}
								if (isLocalOutputEnabled || !isDesktopConnected) {
									playbackEngine.reshuffleUpcomingContext()
								}
							},
							onPairQrClick = {
								showQrPairingDialog = true
							},
							isDesktopConnected = isDesktopConnected,
							isDesktopOutputEnabled = if (effectiveStatsOnly) false else isDesktopOutputEnabled,
							isLocalOutputEnabled = if (effectiveStatsOnly) true else isLocalOutputEnabled,
							isBluetoothConnected = isBluetoothConnected,
							bluetoothDeviceName = bluetoothDeviceName,
							isStatsOnlyMode = effectiveStatsOnly,
							connectedDeviceName = if (effectiveStatsOnly) null else connectedServerName,
							connectedEndpointInfo = if (effectiveStatsOnly) null else connectedEndpoint?.let { "ws://${it.host}:${it.port}" },
							availableDiscoveredDevices = if (effectiveStatsOnly) emptyList() else discoveredDevices,
							pairedDevices = if (effectiveStatsOnly) emptyList() else pairedDevices,
							starredDeviceId = starredDeviceId,
							onSetStarredDevice = { syncViewModel.setStarredDevice(it) },
							onToggleDesktopOutput = handleToggleDesktopOutput,
							onToggleLocalOutput = handleToggleLocalOutput,
							onConnectToDevice = { syncViewModel.connectToDevice(it) },
							onConnectToPairedDevice = { syncViewModel.connectToPairedDevice(it) },
							onDeletePairing = { syncViewModel.deletePairing(it) },
							onDisconnect = {
								val currentRemote = remotePlaybackState
								if (currentRemote?.currentTrack != null) {
									val matchedTrack = syncViewModel.findLocalMatch(currentRemote.currentTrack) ?: currentRemote.currentTrack
									val matchedQueue = currentRemote.queue.map { syncViewModel.findLocalMatch(it) ?: it }
									val matchedUserQueue = currentRemote.userQueue.map { syncViewModel.findLocalMatch(it) ?: it }
									playbackEngine.handoffFromRemote(
										track = matchedTrack,
										queue = if (matchedQueue.isNotEmpty()) matchedQueue else listOf(matchedTrack),
										positionMs = syncViewModel.remotePositionMsFlow.value,
										isPlaying = currentRemote.isPlaying,
										userQueue = matchedUserQueue,
										remoteIsShuffled = currentRemote.isShuffled,
										remoteRepeatMode = currentRemote.repeatMode
									)
								}
								lastKnownRemoteState = null
								skipNextDisconnectHandoff = true
								syncViewModel.disconnect()
							},
							sleepTimerState = sleepTimerState,
							onStartSleepTimerMinutes = { mins, finishLast, endOfQ ->
								sleepTimerManager.startTimerByMinutes(mins, finishLast, endOfQ)
							},
							onStartSleepTimerTracks = { count, finishLast, endOfQ ->
								sleepTimerManager.startTimerByTracks(count, finishLast, endOfQ)
							},
							onCancelSleepTimer = { sleepTimerManager.cancelTimer() }
						)
					}

					// Offline QR Code Scanner & Pairing Dialog
					if (showQrPairingDialog) {
						QrScannerDialog(
							connectionState = connectionState,
							errorMessage = pairingError,
							onPair = { rawQr ->
								syncViewModel.pairWithQrCode(rawQr)
							},
							onDismiss = {
								syncViewModel.clearPairingError()
								showQrPairingDialog = false
							}
						)
					}

					// Device Family First-Pairing Invitation Dialog (suppressed in Stats-Only Sync mode)
					val pendingFamilyDevice by syncViewModel.pendingFamilyPairingDevice.collectAsState()
					if (!effectiveStatsOnly) {
						pendingFamilyDevice?.let { dev ->
							AlertDialog(
								onDismissRequest = { syncViewModel.dismissFamilyPairingPrompt() },
								title = {
									Text(
										text = "Add to Device Family?",
										style = MaterialTheme.typography.titleMedium,
										fontWeight = FontWeight.Bold
									)
								},
								text = {
									Text(
										text = "Would you like to add '${dev.name}' to your Device Family? Playlists, queues, and listening statistics will automatically synchronize between both devices.",
										style = MaterialTheme.typography.bodyMedium
									)
								},
								confirmButton = {
									Button(
										onClick = { syncViewModel.confirmAddToDeviceFamily(dev, true) }
									) {
										Text("Add to Family")
									}
								},
								dismissButton = {
									TextButton(
										onClick = { syncViewModel.confirmAddToDeviceFamily(dev, false) }
									) {
										Text("Not Now")
									}
								}
							)
						}
					}

					// Smart Library File Sync Dialog
					if (showSmartFileSyncSheet) {
						SmartFileSyncSheet(
							syncState = fileSyncState,
							onStartSync = { syncViewModel.startSyncDownload() },
							onDismiss = { showSmartFileSyncSheet = false }
						)
					}

					// Track Not Found on PC Sheet
					trackNotFoundEvent?.let { event ->
						TrackNotFoundSheet(
							event = event,
							onPlayLocally = {
								syncViewModel.toggleLocalOutput(true)
								scope.launch {
									val tracks = repository.loadAllTracks()
									val match = tracks.firstOrNull {
										it.title.equals(event.title, ignoreCase = true) ||
										(it.filePath ?: it.uri).endsWith(event.filename, ignoreCase = true)
									} ?: syncViewModel.findLocalMatch(
										Track(
											id = "local_direct",
											uri = "",
											title = event.title,
											artist = event.artist,
											album = "",
											durationMs = 0L,
											format = "FLAC"
										)
									)
									if (match != null) {
										playbackEngine.playTrack(match, tracks.ifEmpty { syncViewModel.getAllLocalTracks() })
									}
								}
								syncViewModel.clearTrackNotFoundPrompt()
							},
							onSendToDesktop = {
								scope.launch {
									val tracks = repository.loadAllTracks()
									val match = tracks.firstOrNull {
										it.title.equals(event.title, ignoreCase = true) ||
										(it.filePath ?: it.uri).endsWith(event.filename, ignoreCase = true)
									}
									if (match != null) {
										android.widget.Toast.makeText(context, "Sending ${match.title} to PC...", android.widget.Toast.LENGTH_SHORT).show()
										syncViewModel.sendSingleTrackToDesktop(match) {
											android.widget.Toast.makeText(context, "Transferred ${match.title} to PC", android.widget.Toast.LENGTH_SHORT).show()
											syncViewModel.sendPlayTrackCommand(
												trackTitle = event.title,
												trackArtist = event.artist,
												trackFilename = event.filename,
												trackUri = match.uri
											)
										}
									}
								}
								syncViewModel.clearTrackNotFoundPrompt()
							},
							onStreamToDesktop = {
								scope.launch {
									val tracks = repository.loadAllTracks()
									val match = tracks.firstOrNull {
										it.title.equals(event.title, ignoreCase = true) ||
										(it.filePath ?: it.uri).endsWith(event.filename, ignoreCase = true)
									}
									if (match != null) {
										android.widget.Toast.makeText(context, "Streaming ${match.title} to PC...", android.widget.Toast.LENGTH_SHORT).show()
										syncViewModel.sendSingleTrackToDesktop(match) {
											syncViewModel.sendPlayTrackCommand(
												trackTitle = match.title,
												trackArtist = match.artist,
												trackFilename = event.filename,
												trackUri = match.uri
											)
										}
									}
								}
								syncViewModel.clearTrackNotFoundPrompt()
							},
							onDismiss = {
								syncViewModel.clearTrackNotFoundPrompt()
							}
						)
					}

					// App Update Notification Toast
					AnimatedVisibility(
						visible = updateBannerInfo != null,
						enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
						exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
						modifier = Modifier
							.align(Alignment.TopCenter)
							.statusBarsPadding()
							.padding(horizontal = 16.dp, vertical = 12.dp)
					) {
						updateBannerInfo?.let { update ->
							UpdateToastBanner(
								latestVersion = update.latestVersion,
								releaseName = update.releaseName,
								onOpenRelease = {
									val intent = Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)).apply {
										flags = Intent.FLAG_ACTIVITY_NEW_TASK
									}
									try {
										context.startActivity(intent)
									} catch (_: Exception) {}
									updateBannerInfo = null
								},
								onDismiss = {
									updateBannerInfo = null
								}
							)
						}
					}
				}
			}
		}
	}
}

@Composable
private fun UpdateToastBanner(
	latestVersion: String,
	releaseName: String,
	onOpenRelease: () -> Unit,
	onDismiss: () -> Unit,
	modifier: Modifier = Modifier
) {
	Surface(
		modifier = modifier
			.fillMaxWidth()
			.clickable(onClick = onOpenRelease),
		shape = RoundedCornerShape(20.dp),
		color = MaterialTheme.colorScheme.surfaceContainerHighest,
		shadowElevation = 8.dp,
		border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
	) {
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.padding(horizontal = 16.dp, vertical = 12.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(14.dp)
		) {
			Surface(
				shape = CircleShape,
				color = MaterialTheme.colorScheme.primaryContainer,
				modifier = Modifier.size(40.dp)
			) {
				Box(contentAlignment = Alignment.Center) {
					Icon(
						imageVector = PrismIcons.Default.CloudDownload,
						contentDescription = null,
						tint = MaterialTheme.colorScheme.onPrimaryContainer,
						modifier = Modifier.size(22.dp)
					)
				}
			}

			Column(modifier = Modifier.weight(1f)) {
				Text(
					text = "Prism Update Available",
					style = MaterialTheme.typography.titleSmall,
					fontWeight = FontWeight.Bold,
					color = MaterialTheme.colorScheme.onSurface
				)
				Text(
					text = "Version ${latestVersion.removePrefix("v")} is ready • Tap to view",
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.primary,
					fontWeight = FontWeight.Medium
				)
			}

			IconButton(
				onClick = onDismiss,
				modifier = Modifier.size(32.dp)
			) {
				Icon(
					imageVector = PrismIcons.Default.Close,
					contentDescription = "Dismiss",
					tint = MaterialTheme.colorScheme.onSurfaceVariant,
					modifier = Modifier.size(18.dp)
				)
			}
		}
	}
}

@Composable
fun PrismAppRoot(
	mainViewModel: MainViewModel,
	libraryViewModel: LibraryViewModel,
	preferencesRepository: PrismPreferencesRepository,
	playbackState: PlaybackState,
	playbackEngine: PlaybackController,
	positionMsFlow: kotlinx.coroutines.flow.StateFlow<Long>? = null,
	onPlayTrack: (Track, List<Track>) -> Unit,
	onPlayNow: ((Track) -> Unit)? = null,
	onPlayNext: (Track) -> Unit = { playbackEngine.playNext(it) },
	onAddToQueue: (Track) -> Unit = { playbackEngine.addToQueue(it) },
	onTogglePlayPause: () -> Unit = { playbackEngine.togglePlayPause() },
	onSkipNext: () -> Unit = { playbackEngine.skipNext() },
	onSkipPrevious: () -> Unit = { playbackEngine.skipPrevious() },
	onShuffleAll: () -> Unit,
	onExpandNowPlaying: () -> Unit,
	onDeepOpenShortcut: (com.secondjb.prism.ui.theme.NavShortcutAction) -> Unit = {},
	lastUsedPlaylistId: String? = null,
	onOpenQrPairing: () -> Unit,
	onRescanLibrary: () -> Unit = {},
	isRemoteActive: Boolean = false,
	isBluetoothActive: Boolean = false,
	bluetoothDeviceName: String? = null,
	remoteDeviceName: String = "Desktop",
	connectedDeviceName: String? = null,
	connectedDeviceId: String? = null,
	isDesktopConnected: Boolean = false,
	isStatsOnlyActive: Boolean = false,
	statsOnlyStatusMessage: String? = null,
	onToggleStatsOnlySync: (Boolean) -> Unit = { preferencesRepository.setStatsOnlySync(it) },
	pairedDevices: List<com.secondjb.prism.core.data.PairedDevice> = emptyList(),
	onConnectToPairedDevice: (com.secondjb.prism.core.data.PairedDevice) -> Unit = {},
	onDeletePairedDevice: (com.secondjb.prism.core.data.PairedDevice) -> Unit = {},
	onOpenSmartFileSync: () -> Unit = {},
	onSyncStatsNow: () -> Unit = {},
	onClearStatsHistory: () -> Unit = {},
	navigateToLibraryNonce: Int = 0,
	defaultStartupScreen: String = "Home",
	isAppForeground: Boolean = true,
	miniPlayerSeekbarStyle: com.secondjb.prism.ui.theme.SeekbarStyle = com.secondjb.prism.ui.theme.SeekbarStyle.COMET,
	showStatsNavTab: Boolean = false,
	homeDoubleTapAction: com.secondjb.prism.ui.theme.NavShortcutAction = com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_STATS,
	libraryDoubleTapAction: com.secondjb.prism.ui.theme.NavShortcutAction = com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_NOW_PLAYING,
	settingsDoubleTapAction: com.secondjb.prism.ui.theme.NavShortcutAction = com.secondjb.prism.ui.theme.NavShortcutAction.NONE
) {
	val navController = rememberNavController()
	val navBackStackEntry by navController.currentBackStackEntryAsState()
	val currentDestination = navBackStackEntry?.destination

	LaunchedEffect(navigateToLibraryNonce) {
		if (navigateToLibraryNonce > 0) {
			navController.navigate(Screen.Library.route) {
				popUpTo(navController.graph.findStartDestination().id) { saveState = true }
				launchSingleTop = true
				restoreState = true
			}
		}
	}

	val startRoute = remember(defaultStartupScreen) {
		when (defaultStartupScreen) {
			"Library: Songs", "Library: Playlists", "Library: Albums", "Library: Artists" -> Screen.Library.route
			"Settings" -> Screen.Settings.route
			else -> Screen.Main.route
		}
	}

	LaunchedEffect(defaultStartupScreen) {
		com.secondjb.prism.ui.screens.library.startupScreenToFilterChip(defaultStartupScreen)?.let { chip ->
			if (libraryViewModel.uiState.value.selectedChip != chip) {
				libraryViewModel.setFilterChip(chip)
			}
		}
	}

	var settingsResetNonce by remember { mutableStateOf(0) }
	var isSettingsInSubPage by remember { mutableStateOf(false) }

	val navItems = remember(showStatsNavTab) {
		if (showStatsNavTab) {
			listOf(Screen.Main, Screen.Library, Screen.Stats, Screen.Settings)
		} else {
			Screen.bottomNavItems
		}
	}

	val handleNavShortcut: (com.secondjb.prism.ui.theme.NavShortcutAction) -> Unit = { action ->
		when (action) {
			com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_NOW_PLAYING -> {
				onExpandNowPlaying()
			}
			com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_LYRICS,
			com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_QUEUE,
			com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_SLEEP_TIMER,
			com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_DEVICE_SWITCHER -> {
				onDeepOpenShortcut(action)
			}
			com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_STATS -> {
				navController.navigate(Screen.Stats.route) {
					popUpTo(navController.graph.findStartDestination().id) { saveState = true }
					launchSingleTop = true
					restoreState = true
				}
			}
			com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_RECENT_PLAYLIST -> {
				libraryViewModel.setFilterChip(com.secondjb.prism.ui.screens.library.LibraryFilterChip.PLAYLISTS)
				val playlists = libraryViewModel.uiState.value.playlists
				val recent = playlists.firstOrNull { it.id == lastUsedPlaylistId }
					?: playlists.firstOrNull { !it.name.equals("Favorites", ignoreCase = true) }
					?: playlists.firstOrNull()
				recent?.let { libraryViewModel.openPlaylist(it) }
				navController.navigate(Screen.Library.route) {
					popUpTo(navController.graph.findStartDestination().id) { saveState = true }
					launchSingleTop = true
					restoreState = true
				}
			}
			com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_ARTISTS -> {
				libraryViewModel.setFilterChip(com.secondjb.prism.ui.screens.library.LibraryFilterChip.ARTISTS)
				navController.navigate(Screen.Library.route) {
					popUpTo(navController.graph.findStartDestination().id) { saveState = true }
					launchSingleTop = true
					restoreState = true
				}
			}
			com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_ALBUMS -> {
				libraryViewModel.setFilterChip(com.secondjb.prism.ui.screens.library.LibraryFilterChip.ALBUMS)
				navController.navigate(Screen.Library.route) {
					popUpTo(navController.graph.findStartDestination().id) { saveState = true }
					launchSingleTop = true
					restoreState = true
				}
			}
			com.secondjb.prism.ui.theme.NavShortcutAction.OPEN_SEARCH -> {
				libraryViewModel.setFilterChip(com.secondjb.prism.ui.screens.library.LibraryFilterChip.ALL_SONGS)
				libraryViewModel.toggleSearchActive(true)
				navController.navigate(Screen.Library.route) {
					popUpTo(navController.graph.findStartDestination().id) { saveState = true }
					launchSingleTop = true
					restoreState = true
				}
			}
			com.secondjb.prism.ui.theme.NavShortcutAction.NONE -> Unit
		}
	}

	Scaffold(
		modifier = Modifier.fillMaxSize(),
		bottomBar = {
			NavigationBar(
				containerColor = MaterialTheme.colorScheme.surfaceContainerLow
			) {
				navItems.forEach { screen ->
					androidx.compose.runtime.key(screen.route) {
					val isSelected = currentDestination?.route == screen.route
					val iconScale by androidx.compose.animation.core.animateFloatAsState(
						targetValue = if (isSelected) 1.12f else 1f,
						animationSpec = androidx.compose.animation.core.spring(
							dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
							stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
						),
						label = "navIconScale_${screen.route}"
					)
					val iconLiftDp by androidx.compose.animation.core.animateFloatAsState(
						targetValue = if (isSelected) -2f else 0f,
						animationSpec = androidx.compose.animation.core.spring(
							dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
							stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
						),
						label = "navIconLift_${screen.route}"
					)
					NavigationBarItem(
						selected = isSelected,
						onClick = {
							if (isSelected) {
								val libState = libraryViewModel.uiState.value
								val isLibraryInSubPage = libState.activePlaylist != null || libState.activeAlbum != null || libState.activeArtist != null
								if (screen == Screen.Library && isLibraryInSubPage) {
									libraryViewModel.openPlaylist(null)
									libraryViewModel.openAlbum(null)
									libraryViewModel.openArtist(null)
								} else if (screen == Screen.Settings && isSettingsInSubPage) {
									settingsResetNonce++
								} else {
									val shortcut = when (screen) {
										Screen.Main -> homeDoubleTapAction
										Screen.Library -> libraryDoubleTapAction
										Screen.Settings -> settingsDoubleTapAction
										Screen.Stats -> com.secondjb.prism.ui.theme.NavShortcutAction.NONE
									}
									handleNavShortcut(shortcut)
								}
							} else {
								val popped = navController.popBackStack(screen.route, inclusive = false)
								if (!popped) {
									navController.navigate(screen.route) {
										popUpTo(navController.graph.findStartDestination().id) {
											saveState = false
										}
										launchSingleTop = true
										restoreState = false
									}
								}
							}
						},
						icon = {
							androidx.compose.animation.Crossfade(
								targetState = isSelected,
								animationSpec = androidx.compose.animation.core.tween(180),
								label = "navIconCrossfade_${screen.route}",
								modifier = Modifier.graphicsLayer {
									scaleX = iconScale
									scaleY = iconScale
									translationY = iconLiftDp * density
								}
							) { selected ->
								Icon(
									imageVector = if (selected) screen.selectedIcon else screen.unselectedIcon,
									contentDescription = screen.title
								)
							}
						},
						label = {
							Text(
								text = if (screen == Screen.Stats) "Stats" else screen.title,
								fontWeight = if (isSelected) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal
							)
						},
						colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
							selectedIconColor = MaterialTheme.colorScheme.primary,
							selectedTextColor = MaterialTheme.colorScheme.primary,
							indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
							unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
							unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
						)
					)
					}
				}
			}
		}
	) { innerPadding ->
		Box(
			modifier = Modifier
				.fillMaxSize()
				.statusBarsPadding()
				.padding(
					top = 4.dp,
					bottom = innerPadding.calculateBottomPadding()
				)
		) {
			NavHost(
				navController = navController,
				startDestination = startRoute,
				enterTransition = { fadeIn(animationSpec = androidx.compose.animation.core.tween(120)) },
				exitTransition = { fadeOut(animationSpec = androidx.compose.animation.core.tween(90)) },
				modifier = Modifier.fillMaxSize()
			) {
				composable(Screen.Main.route) {
					val mainState by mainViewModel.uiState.collectAsState()
					MainScreen(
						uiState = mainState,
						onTrackClick = onPlayTrack,
						onShuffleAllClick = onShuffleAll,
						onSelectStatsRange = { mainViewModel.setStatsRange(it) },
						onOpenStatsClick = { navController.navigate(Screen.Stats.route) }
					)
				}

				composable(Screen.Stats.route) {
					val mainState by mainViewModel.uiState.collectAsState()
					val libraryState by libraryViewModel.uiState.collectAsState()
					StatsScreen(
						uiState = mainState,
						allTracks = libraryState.tracks,
						onBackClick = { navController.popBackStack() },
						onTrackClick = onPlayTrack,
						onSelectStatsRange = { mainViewModel.setStatsRange(it) },
						onStepStatsPeriod = { mainViewModel.stepStatsPeriod(it) },
						onMetricChange = { mainViewModel.setLeaderboardMetric(it) },
						onGoToArtist = { artistName ->
							navController.popBackStack()
							val match = libraryState.artists.firstOrNull { it.name.equals(artistName, ignoreCase = true) }
							libraryViewModel.setFilterChip(com.secondjb.prism.ui.screens.library.LibraryFilterChip.ARTISTS)
							if (match != null) {
								libraryViewModel.openArtist(match)
							} else {
								libraryViewModel.openArtist(null)
								libraryViewModel.setSearchQuery(artistName)
							}
							navController.navigate(Screen.Library.route) {
								popUpTo(navController.graph.findStartDestination().id) { saveState = true }
								launchSingleTop = true
								restoreState = true
							}
						},
						onGoToAlbum = { albumName ->
							navController.popBackStack()
							libraryViewModel.setFilterChip(com.secondjb.prism.ui.screens.library.LibraryFilterChip.ALBUMS)
							libraryViewModel.setSearchQuery(albumName)
							navController.navigate(Screen.Library.route) {
								popUpTo(navController.graph.findStartDestination().id) { saveState = true }
								launchSingleTop = true
								restoreState = true
							}
						}
					)
				}

				composable(Screen.Library.route) {
					val libraryState by libraryViewModel.uiState.collectAsState()
					LibraryScreen(
						uiState = libraryState,
						hasNowPlayingBar = playbackState.currentTrack != null,
						preferencesRepository = preferencesRepository,
						onFilterSelect = libraryViewModel::setFilterChip,
						onToggleViewMode = libraryViewModel::toggleViewMode,
						onSearchChange = libraryViewModel::setSearchQuery,
						onToggleSearch = libraryViewModel::toggleSearchActive,
						onTogglePin = libraryViewModel::togglePin,
						onCreatePlaylist = libraryViewModel::createPlaylist,
						onTrackClick = onPlayTrack,
						onOpenPlaylist = libraryViewModel::openPlaylist,
						onOpenAlbum = libraryViewModel::openAlbum,
						onOpenArtist = libraryViewModel::openArtist,
						onSetSongSort = libraryViewModel::setSongSort,
						onSetAlbumSort = libraryViewModel::setAlbumSort,
						onSetArtistSort = libraryViewModel::setArtistSort,
						onSetPlaylistSort = libraryViewModel::setPlaylistSort,
						onDeletePlaylist = libraryViewModel::deletePlaylist,
						onDeletePlaylists = { ids -> libraryViewModel.deletePlaylists(ids) },
						onClearPlaylist = { id -> libraryViewModel.clearPlaylistTracks(id) },
						onAddTrackToPlaylist = libraryViewModel::addTrackToPlaylist,
						onRemoveTrackFromPlaylist = libraryViewModel::removeTrackFromPlaylist,
						onToggleLikeTrack = libraryViewModel::toggleLikeTrack,
						onPlayNext = onPlayNext,
						onPlayNow = onPlayNow,
						onAddToQueue = onAddToQueue,
						onReorderPlaylistTracks = { id, ids -> libraryViewModel.reorderPlaylistTracks(id, ids) },
						onGoToQueue = onExpandNowPlaying,
						onGoToAlbum = { albumName ->
							val match = libraryState.albums.firstOrNull { it.title.equals(albumName, ignoreCase = true) }
							if (match != null) {
								libraryViewModel.openAlbum(match)
							} else {
								libraryViewModel.setFilterChip(com.secondjb.prism.ui.screens.library.LibraryFilterChip.ALBUMS)
								libraryViewModel.setSearchQuery(albumName)
							}
						},
						onGoToArtist = { artistName ->
							val match = libraryState.artists.firstOrNull { it.name.equals(artistName, ignoreCase = true) }
							if (match != null) {
								libraryViewModel.openArtist(match)
							} else {
								libraryViewModel.openArtist(null)
								libraryViewModel.setFilterChip(com.secondjb.prism.ui.screens.library.LibraryFilterChip.ARTISTS)
								libraryViewModel.setSearchQuery(artistName)
							}
						},
						onUpdatePlaylistCover = libraryViewModel::updatePlaylistCover,
						onSaveArtistSplit = libraryViewModel::saveArtistSplitOverride,
						onClearArtistSplit = libraryViewModel::clearArtistSplitOverride
					)
				}

				composable(Screen.Settings.route) {
					val libraryState by libraryViewModel.uiState.collectAsState()
					SettingsScreen(
						preferencesRepository = preferencesRepository,
						totalTrackCount = libraryState.tracks.size,
						onRescanLibrary = onRescanLibrary,
						onScanQrClick = onOpenQrPairing,
						connectedDeviceName = connectedDeviceName,
						connectedDeviceId = connectedDeviceId,
						isDesktopConnected = isDesktopConnected,
						isStatsOnlyActive = isStatsOnlyActive,
						statsOnlyStatusMessage = statsOnlyStatusMessage,
						pairedDevices = pairedDevices,
						onConnectToPairedDevice = onConnectToPairedDevice,
						onDeletePairedDevice = onDeletePairedDevice,
						onStartFileSync = onOpenSmartFileSync,
						onSyncStatsNow = onSyncStatsNow,
						onClearStatsHistory = onClearStatsHistory,
						onToggleStatsOnlySync = onToggleStatsOnlySync,
						resetToHubNonce = settingsResetNonce,
						onSubPageStateChange = { isSettingsInSubPage = it }
					)
				}
			}

			// Spotify-style Floating Now Playing Bar floating seamlessly above the navigation bar
			FloatingNowPlayingBar(
				playbackState = playbackState,
				onTogglePlayPause = onTogglePlayPause,
				onSkipNext = onSkipNext,
				onSkipPrevious = onSkipPrevious,
				onBarClick = onExpandNowPlaying,
				isRemoteActive = isRemoteActive,
				remoteDeviceName = remoteDeviceName,
				isBluetoothActive = isBluetoothActive,
				bluetoothDeviceName = bluetoothDeviceName,
				positionMsFlow = positionMsFlow,
				seekbarStyle = miniPlayerSeekbarStyle,
				isAppForeground = isAppForeground,
				modifier = Modifier
					.align(Alignment.BottomCenter)
					.padding(bottom = 6.dp)
			)
		}
	}
}

/**
 * Pixel device preview demonstrating the Full-Screen Player with sample track & synced lyrics.
 */
@Preview(showBackground = true, device = Devices.PIXEL_7)
@Composable
fun NowPlayingScreenPixelPreview() {
	val sampleTrack = DemoDataProvider.demoTracks.first()
	val sampleState = PlaybackState(
		currentTrack = sampleTrack,
		isPlaying = true,
		positionMs = 12000L,
		durationMs = sampleTrack.durationMs,
		queue = DemoDataProvider.demoTracks,
		queueIndex = 0
	)
	PrismTheme(artworkData = sampleTrack.artworkUri) {
		NowPlayingScreen(
			playbackState = sampleState,
			onTogglePlayPause = {},
			onSeek = {},
			onSkipNext = {},
			onSkipPrevious = {},
			onToggleShuffle = {},
			onCycleRepeatMode = {},
			onDismiss = {}
		)
	}
}
