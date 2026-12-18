package com.secondjb.prism.ui.screens.sync

import android.content.Context
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Environment
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.secondjb.prism.core.data.PairedDevice
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.domain.model.DeviceNode
import com.secondjb.prism.core.sync.discovery.NsdDiscoveryManager
import com.secondjb.prism.core.sync.protocol.CommandAction
import com.secondjb.prism.core.sync.discovery.DeviceEndpointResolver
import com.secondjb.prism.core.sync.protocol.ManifestTrackEntry
import com.secondjb.prism.core.sync.protocol.SyncPlaylistDto
import com.secondjb.prism.core.sync.protocol.SyncTrackKeyDto
import com.secondjb.prism.core.sync.protocol.SyncFrame
import com.secondjb.prism.core.sync.qr.QrPairingParser
import com.secondjb.prism.core.sync.transport.ConnectionEndpoint
import com.secondjb.prism.core.sync.transport.LanWebSocketSyncTransport
import com.secondjb.prism.core.sync.transport.SyncTransport
import com.secondjb.prism.core.sync.transport.TransportConnectionState
import com.secondjb.prism.domain.model.PlaybackState
import com.secondjb.prism.domain.model.Track
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class TrackNotFoundEvent(
    val title: String,
    val artist: String,
    val filename: String
)

enum class ConnectionSpeedTier(val label: String, val approxSpeedMBps: Double) {
    USB_REVERSE("USB Cable (High-Speed)", 35.0),
    WIFI_HOTSPOT("Wi-Fi Hotspot / Tether", 16.0),
    WIFI_LAN("Wi-Fi Local Network", 9.0)
}

data class FileSyncManifestDiff(
    val missingOnPhone: List<ManifestTrackEntry> = emptyList(),
    val missingOnDesktop: List<ManifestTrackEntry> = emptyList(),
    val syncedCount: Int = 0,
    val totalMissingBytesPhone: Long = 0L,
    val totalMissingBytesDesktop: Long = 0L,
    val connectionTier: ConnectionSpeedTier = ConnectionSpeedTier.WIFI_LAN,
    val estimatedTimeSecondsPhone: Long = 0L,
    val estimatedTimeSecondsDesktop: Long = 0L,
    val isAnalyzing: Boolean = false,
    val isSyncing: Boolean = false,
    val currentSyncTrack: String? = null,
    val syncProgressPercent: Float = 0f,
    val syncStatusMessage: String? = null
)

class SyncViewModel(
    val transport: SyncTransport = LanWebSocketSyncTransport(),
    val discoveryManager: NsdDiscoveryManager? = null,
    private val localTracksProvider: (suspend () -> List<Track>)? = null,
    private val preferencesRepository: PrismPreferencesRepository? = null,
    private val statsRepository: com.secondjb.prism.core.stats.ListeningStatsRepository? = null,
    private val playlistRepository: com.secondjb.prism.core.data.PlaylistRepository? = null,
    private val cacheDir: File? = null,
    private val context: Context? = null,
    discoveredDevicesFlow: StateFlow<List<DeviceNode>>? = discoveryManager?.discoveredDevices,
    private val endpointResolverOverride: DeviceEndpointResolver? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val localDeviceId: String by lazy {
        preferencesRepository?.getOrCreateLocalDeviceId() ?: ""
    }

    private val localDeviceName: String by lazy {
        val model = try {
            android.os.Build.MODEL?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
        if (model != null) "Prism Android ($model)" else "Prism Android Companion"
    }

    private val endpointResolver by lazy {
        endpointResolverOverride ?: context?.let {
            DeviceEndpointResolver(
                context = it,
                discoveryManager = discoveryManager,
                localDeviceIdProvider = { localDeviceId },
                localDeviceName = localDeviceName
            )
        }
    }

    val connectionState: StateFlow<TransportConnectionState> = transport.connectionState
    val discoveredDevices: StateFlow<List<DeviceNode>> = discoveredDevicesFlow ?: MutableStateFlow(emptyList())
    val pairedDevices: StateFlow<List<PairedDevice>> = preferencesRepository?.pairedDevices ?: MutableStateFlow(emptyList())

    private val _localStatsOnly = MutableStateFlow(preferencesRepository?.preferences?.value?.statsOnlySync ?: false)
    val localStatsOnly: StateFlow<Boolean> = _localStatsOnly.asStateFlow()

    private val _peerStatsOnly = MutableStateFlow(false)
    val peerStatsOnly: StateFlow<Boolean> = _peerStatsOnly.asStateFlow()

    private val _effectiveStatsOnly = MutableStateFlow(_localStatsOnly.value)
    val effectiveStatsOnly: StateFlow<Boolean> = _effectiveStatsOnly.asStateFlow()

    private val _statsOnlyStatusMessage = MutableStateFlow<String?>(null)
    val statsOnlyStatusMessage: StateFlow<String?> = _statsOnlyStatusMessage.asStateFlow()

    private val _pendingFamilyPairingDevice = MutableStateFlow<PairedDevice?>(null)
    val pendingFamilyPairingDevice: StateFlow<PairedDevice?> = _pendingFamilyPairingDevice.asStateFlow()

    private val _isDesktopOutputEnabled = MutableStateFlow(false)
    val isDesktopOutputEnabled: StateFlow<Boolean> = _isDesktopOutputEnabled.asStateFlow()

    private val _isLocalOutputEnabled = MutableStateFlow(true)
    val isLocalOutputEnabled: StateFlow<Boolean> = _isLocalOutputEnabled.asStateFlow()

    // Routing snapshot saved when entering stats-only isolation so exiting restores prior routing immediately.
    private var preStatsOnlyDesktopOutputEnabled: Boolean? = null
    private var preStatsOnlyLocalOutputEnabled: Boolean? = null
    private var preStatsOnlyActiveDeviceId: String? = null

    private val _starredDeviceId = MutableStateFlow("desktop")
    val starredDeviceId: StateFlow<String> = _starredDeviceId.asStateFlow()

    private val _connectedServerName = MutableStateFlow<String?>("Windows PC")
    val connectedServerName: StateFlow<String?> = _connectedServerName.asStateFlow()

    private val _connectedEndpoint = MutableStateFlow<ConnectionEndpoint?>(null)
    val connectedEndpoint: StateFlow<ConnectionEndpoint?> = _connectedEndpoint.asStateFlow()

    private val _activeDeviceId = MutableStateFlow("local")
    val activeDeviceId: StateFlow<String> = _activeDeviceId.asStateFlow()

    private val _remotePlaybackState = MutableStateFlow<PlaybackState?>(null)
    val remotePlaybackState: StateFlow<PlaybackState?> = _remotePlaybackState.asStateFlow()

    private val _remotePositionMsFlow = MutableStateFlow(0L)
    val remotePositionMsFlow: StateFlow<Long> = _remotePositionMsFlow.asStateFlow()

    private val _lastPairingError = MutableStateFlow<String?>(null)
    val lastPairingError: StateFlow<String?> = _lastPairingError.asStateFlow()

    private val _trackNotFoundPrompt = MutableStateFlow<TrackNotFoundEvent?>(null)
    val trackNotFoundPrompt: StateFlow<TrackNotFoundEvent?> = _trackNotFoundPrompt.asStateFlow()

    private val _fileSyncState = MutableStateFlow(FileSyncManifestDiff())
    val fileSyncState: StateFlow<FileSyncManifestDiff> = _fileSyncState.asStateFlow()

    private class LocalTrackIndex(
        val tracks: List<Track>,
        val byTitleArtist: Map<String, Track>,
        val byFilename: Map<String, Track>,
        val byFilenameNoExt: Map<String, Track>,
        val byTitle: Map<String, List<Track>>
    ) {
        companion object {
            fun empty() = LocalTrackIndex(emptyList(), emptyMap(), emptyMap(), emptyMap(), emptyMap())

            fun build(tracks: List<Track>): LocalTrackIndex {
                val byTitleArtist = HashMap<String, Track>(tracks.size)
                val byFilename = HashMap<String, Track>(tracks.size)
                val byFilenameNoExt = HashMap<String, Track>(tracks.size)
                val byTitle = HashMap<String, MutableList<Track>>(tracks.size)
                for (t in tracks) {
                    val titleNorm = t.title.trim().lowercase()
                    val artistNorm = t.artist.trim().lowercase()
                    if (titleNorm.isNotEmpty()) {
                        byTitleArtist.putIfAbsent("$titleNorm||$artistNorm", t)
                        byTitle.getOrPut(titleNorm) { ArrayList(1) }.add(t)
                    }
                    val fn = (t.filePath ?: t.uri).substringAfterLast('/').substringAfterLast('\\').trim().lowercase()
                    if (fn.isNotEmpty()) {
                        byFilename.putIfAbsent(fn, t)
                        val fnNoExt = fn.substringBeforeLast('.', fn)
                        if (fnNoExt.isNotEmpty()) {
                            byFilenameNoExt.putIfAbsent(fnNoExt, t)
                        }
                    }
                }
                return LocalTrackIndex(tracks, byTitleArtist, byFilename, byFilenameNoExt, byTitle)
            }
        }
    }

    @Volatile
    private var cachedLocalTracks: List<Track> = emptyList()
    @Volatile
    private var localTrackIndex: LocalTrackIndex = LocalTrackIndex.empty()
    private var lastSyncRealtime: Long = 0L
    private var basePositionMs: Long = 0L
    private var lastPairingToken: String = ""
    @Volatile
    private var manifestRequestedThisSession: Boolean = false
    @Volatile
    private var lastManifestRequestRealtime: Long = 0L

    var onRemoteStateReconciled: ((PlaybackState) -> Unit)? = null

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var autoReconnectJob: Job? = null
    private var connectJob: Job? = null
    private var incomingFramesJob: Job? = null
    private var connectionStateJob: Job? = null
    private var discoveryObserverJob: Job? = null
    private var statsOnlyPrefObserverJob: Job? = null
    private var statsAutoPushObserverJob: Job? = null
    private var livenessVerifyJob: Job? = null
    private val connectMutex = Mutex()
    @Volatile
    private var isConnectingOrResolving: Boolean = false
    @Volatile
    private var rejectedTokenForSession: String? = null

    private fun updateLocalTrackCache(tracks: List<Track>) {
        cachedLocalTracks = tracks
        localTrackIndex = LocalTrackIndex.build(tracks)
    }

    init {
        triggerBurstDiscovery()
        observeIncomingFrames()
        observeConnectionState()
        observeStatsOnlyPreference()
        observeLocalStatsEvents()
        preloadLocalTracks()
        startPositionTicker()
        registerNetworkCallback()
        startAutoReconnectLoop()
        autoConnectRecentPairedDevice()
        observeDiscoveredDevices()
    }

    private fun buildEndpointWithIdentity(
        host: String,
        port: Int,
        authToken: String? = null,
        fingerprint: String? = null,
        deviceId: String? = null
    ): ConnectionEndpoint = ConnectionEndpoint(
        host = host,
        port = port,
        authToken = authToken,
        fingerprint = fingerprint,
        deviceId = deviceId,
        localDeviceId = localDeviceId.takeIf { it.isNotBlank() },
        localDeviceName = localDeviceName,
        localStatsOnly = _localStatsOnly.value
    )

    private fun observeStatsOnlyPreference() {
        val repo = preferencesRepository ?: return
        statsOnlyPrefObserverJob = viewModelScope.launch {
            repo.preferences
                .map { it.statsOnlySync }
                .distinctUntilChanged()
                .collect { prefEnabled ->
                    if (prefEnabled != _localStatsOnly.value) {
                        applyLocalStatsOnlyChange(prefEnabled, sendFrames = true)
                    }
                }
        }
    }

    private fun observeLocalStatsEvents() {
        val repo = statsRepository ?: return
        statsAutoPushObserverJob = viewModelScope.launch(ioDispatcher) {
            repo.localEventLoggedTrigger
                .drop(1)
                .collect {
                    if (connectionState.value is TransportConnectionState.Connected &&
                        preferencesRepository?.preferences?.value?.autoSyncStats != false
                    ) {
                        val events = repo.fetchAllEventsForSync()
                        if (events.isNotEmpty()) {
                            transport.sendFrame(SyncFrame.StatsSync(events))
                        }
                    }
                }
        }
    }

    fun setStatsOnlySync(enabled: Boolean) {
        preferencesRepository?.setStatsOnlySync(enabled)
        applyLocalStatsOnlyChange(enabled, sendFrames = true)
    }

    private fun applyLocalStatsOnlyChange(enabled: Boolean, sendFrames: Boolean) {
        _localStatsOnly.value = enabled
        recomputeEffectiveStatsOnly()

        if (sendFrames && connectionState.value is TransportConnectionState.Connected) {
            viewModelScope.launch(ioDispatcher) {
                val senderId = localDeviceId.takeIf { it.isNotBlank() }
                if (enabled) {
                    transport.sendFrame(
                        SyncFrame.SyncModeUpdate(
                            statsOnly = true,
                            senderDeviceId = senderId
                        )
                    )
                } else {
                    transport.sendFrame(
                        SyncFrame.SyncModeUpdate(
                            statsOnly = false,
                            senderDeviceId = senderId
                        )
                    )
                    transport.sendFrame(
                        SyncFrame.SyncModeQuery(
                            senderDeviceId = senderId
                        )
                    )
                }
            }
        }
    }

    private fun recomputeEffectiveStatsOnly() {
        val effective = _localStatsOnly.value || _peerStatsOnly.value
        val wasEffective = _effectiveStatsOnly.value
        if (effective && !wasEffective) {
            snapshotRoutingBeforeStatsOnly()
        }
        _effectiveStatsOnly.value = effective
        _statsOnlyStatusMessage.value = if (_peerStatsOnly.value && !_localStatsOnly.value) {
            "Peer has Stats-Only Sync enabled"
        } else {
            null
        }
        if (effective) {
            enterStatsOnlyIsolation()
        } else if (wasEffective) {
            exitStatsOnlyIsolation()
        }
    }

    private fun snapshotRoutingBeforeStatsOnly() {
        if (preStatsOnlyDesktopOutputEnabled == null) {
            preStatsOnlyDesktopOutputEnabled = _isDesktopOutputEnabled.value
            preStatsOnlyLocalOutputEnabled = _isLocalOutputEnabled.value
            preStatsOnlyActiveDeviceId = _activeDeviceId.value
        }
    }

    private fun clearPreStatsOnlyRoutingSnapshot() {
        preStatsOnlyDesktopOutputEnabled = null
        preStatsOnlyLocalOutputEnabled = null
        preStatsOnlyActiveDeviceId = null
    }

    private fun enterStatsOnlyIsolation() {
        _isDesktopOutputEnabled.value = false
        _isLocalOutputEnabled.value = true
        _activeDeviceId.value = "local"
        _remotePlaybackState.value = null
        _remotePositionMsFlow.value = 0L
        _trackNotFoundPrompt.value = null
    }

    private fun exitStatsOnlyIsolation() {
        val savedDesktop = preStatsOnlyDesktopOutputEnabled
        val savedLocal = preStatsOnlyLocalOutputEnabled
        val savedActive = preStatsOnlyActiveDeviceId
        clearPreStatsOnlyRoutingSnapshot()

        if (connectionState.value is TransportConnectionState.Connected) {
            val useDesktop = savedDesktop ?: (_starredDeviceId.value == "desktop")
            val useLocal = if (savedLocal != null) {
                savedLocal
            } else {
                !useDesktop
            }
            val safeLocal = if (!useDesktop && !useLocal) true else useLocal
            _isDesktopOutputEnabled.value = useDesktop
            _isLocalOutputEnabled.value = safeLocal
            _activeDeviceId.value = when {
                useDesktop -> "remote"
                !savedActive.isNullOrBlank() && savedActive != "local" -> savedActive
                else -> "local"
            }

            viewModelScope.launch(ioDispatcher) {
                transport.sendFrame(SyncFrame.ManifestRequest())
            }
        } else {
            _isDesktopOutputEnabled.value = false
            _isLocalOutputEnabled.value = true
            _activeDeviceId.value = "local"
            if (!isManuallyDisconnected && isAppForeground) {
                triggerBurstDiscovery()
                autoConnectRecentPairedDevice()
            }
        }
    }

    private fun matchesPairedDeviceNode(node: DeviceNode, paired: PairedDevice): Boolean {
        val pairedStableId = paired.deviceId?.takeIf { it.isNotBlank() }
            ?: paired.id.takeIf { it.isNotBlank() && !it.contains(':') }
        val nodeHasStableId = !node.id.contains(':')
        if (pairedStableId != null && nodeHasStableId) {
            return node.id == pairedStableId
        }
        return node.ipAddress == paired.host || DeviceEndpointResolver.matchesDeviceName(node.name, paired.name)
    }

    private fun observeDiscoveredDevices() {
        discoveryObserverJob = viewModelScope.launch {
            discoveredDevices.collect { nodes ->
                if (nodes.isEmpty()) return@collect
                val pairedList = preferencesRepository?.pairedDevices?.value ?: emptyList()

                // Update stored IP/port/deviceId for any discovered paired device whose address changed
                var matchedForConnect: Pair<PairedDevice, DeviceNode>? = null
                for (paired in pairedList) {
                    val node = nodes.firstOrNull { matchesPairedDeviceNode(it, paired) } ?: continue
                    val resolvedDeviceId = node.id.takeIf { !it.contains(':') } ?: paired.deviceId
                    val needsUpdate = node.ipAddress != paired.host ||
                        node.port != paired.port ||
                        (resolvedDeviceId != null && resolvedDeviceId != paired.deviceId)
                    val updatedPaired = if (needsUpdate) {
                        val copy = paired.copy(
                            id = resolvedDeviceId ?: paired.id,
                            deviceId = resolvedDeviceId,
                            host = node.ipAddress,
                            port = node.port
                        )
                        preferencesRepository?.savePairedDevice(copy)
                        copy
                    } else {
                        paired
                    }
                    if (matchedForConnect == null) {
                        matchedForConnect = updatedPaired to node
                    }
                }

                val currentConn = connectionState.value
                val currentEndpoint = _connectedEndpoint.value
                val target = matchedForConnect
                if (!isManuallyDisconnected && target != null) {
                    val (pairedMatch, node) = target
                    val isConnectingToStaleIp = currentConn is TransportConnectionState.Connecting &&
                        currentEndpoint != null &&
                        (currentEndpoint.host != node.ipAddress || currentEndpoint.port != node.port)
                    val shouldConnect = (!isConnectingOrResolving &&
                        currentConn !is TransportConnectionState.Connected &&
                        currentConn !is TransportConnectionState.Connecting) || isConnectingToStaleIp

                    if (shouldConnect && (pairedMatch.token.isBlank() || pairedMatch.token != rejectedTokenForSession)) {
                        Log.i("PrismSync", "Discovered paired device (${pairedMatch.name}) at ${node.ipAddress}:${node.port}! Connecting...")
                        if (isConnectingToStaleIp) {
                            connectJob?.cancel()
                        }
                        connectJob = viewModelScope.launch(ioDispatcher) {
                            connectMutex.withLock {
                                val latestConn = connectionState.value
                                val latestEndpoint = _connectedEndpoint.value
                                val stillStaleConnecting = latestConn is TransportConnectionState.Connecting &&
                                    latestEndpoint != null &&
                                    (latestEndpoint.host != node.ipAddress || latestEndpoint.port != node.port)
                                if (!isManuallyDisconnected &&
                                    latestConn !is TransportConnectionState.Connected &&
                                    (latestConn !is TransportConnectionState.Connecting || stillStaleConnecting)
                                ) {
                                    connectToResolvedEndpoint(
                                        endpoint = buildEndpointWithIdentity(
                                            host = node.ipAddress,
                                            port = node.port,
                                            authToken = pairedMatch.token,
                                            deviceId = node.id.takeIf { !it.contains(':') } ?: pairedMatch.deviceId
                                        ),
                                        displayName = pairedMatch.name,
                                        token = pairedMatch.token
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun registerNetworkCallback() {
        val ctx = context ?: return
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Log.i("PrismSync", "Wi-Fi/LAN network available! Checking sync connection...")
                reconnectAttempt = 0
                if (connectionState.value is TransportConnectionState.Connected) {
                    verifyConnectionLivenessAndRecover()
                } else if (!isManuallyDisconnected) {
                    autoConnectRecentPairedDevice()
                    if (isAppForeground) {
                        triggerBurstDiscovery()
                        startAutoReconnectLoop()
                    }
                }
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) {
                reconnectAttempt = 0
                if (connectionState.value is TransportConnectionState.Connected) {
                    verifyConnectionLivenessAndRecover()
                } else if (!isManuallyDisconnected && isAppForeground) {
                    triggerBurstDiscovery()
                    autoConnectRecentPairedDevice()
                }
            }

            override fun onLost(network: Network) {
                if (connectionState.value is TransportConnectionState.Connected) {
                    val host = _connectedEndpoint.value?.host
                    if (host != "127.0.0.1" && host != "localhost") {
                        verifyConnectionLivenessAndRecover()
                    }
                }
            }
        }
        networkCallback = callback
        try {
            cm.registerNetworkCallback(request, callback)
        } catch (e: Exception) {
            Log.w("PrismSync", "Could not register network callback: ${e.message}")
        }
    }

    var isManuallyDisconnected: Boolean = false
        private set

    @Volatile
    private var isAppForeground: Boolean = true
    @Volatile
    private var reconnectAttempt: Int = 0
    private var burstDiscoveryJob: Job? = null

    fun setAppForeground(isForeground: Boolean) {
        if (isAppForeground == isForeground) return
        isAppForeground = isForeground
        if (isForeground) {
            reconnectAttempt = 0
            startPositionTicker()
            startAutoReconnectLoop()
            if (connectionState.value is TransportConnectionState.Connected) {
                verifyConnectionLivenessAndRecover()
            } else if (!isManuallyDisconnected) {
                triggerBurstDiscovery()
                autoConnectRecentPairedDevice()
            }
        } else {
            burstDiscoveryJob?.cancel()
            discoveryManager?.stopDiscovery()
            positionTickerJob?.cancel()
            autoReconnectJob?.cancel()
        }
    }

    private fun verifyConnectionLivenessAndRecover() {
        livenessVerifyJob?.cancel()
        livenessVerifyJob = viewModelScope.launch(ioDispatcher) {
            val alive = try {
                transport.verifyLiveness()
            } catch (_: Exception) {
                false
            }
            if (!alive && !isManuallyDisconnected) {
                Log.w("PrismSync", "Detected stale WebSocket after idle/network change; tearing down and reconnecting")
                disconnectTransportAndReset(manual = false, cancelLivenessJob = false)
                if (isAppForeground) {
                    triggerBurstDiscovery()
                    startAutoReconnectLoop()
                }
                autoConnectRecentPairedDevice()
            }
        }
    }

    fun triggerBurstDiscovery(durationMs: Long = 10_000L) {
        val dm = discoveryManager ?: return
        if (!isAppForeground || connectionState.value is TransportConnectionState.Connected) return
        burstDiscoveryJob?.cancel()
        burstDiscoveryJob = viewModelScope.launch {
            dm.startDiscovery()
            delay(durationMs)
            dm.stopDiscovery()
        }
    }

    private fun startAutoReconnectLoop() {
        autoReconnectJob?.cancel()
        if (!isAppForeground) return
        autoReconnectJob = viewModelScope.launch(ioDispatcher) {
            while (isActive && isAppForeground) {
                val waitMs = computeReconnectDelayMs(reconnectAttempt)
                delay(waitMs)
                if (!isActive || !isAppForeground) break
                val currentConn = connectionState.value
                val isBusy = isConnectingOrResolving ||
                    currentConn is TransportConnectionState.Connected ||
                    currentConn is TransportConnectionState.Connecting
                if (!isBusy && !isManuallyDisconnected) {
                    val devices = preferencesRepository?.pairedDevices?.value ?: emptyList()
                    if (devices.isNotEmpty()) {
                        val mostRecent = devices.maxByOrNull { it.lastConnectedTimeMs } ?: devices.first()
                        if (mostRecent.token.isBlank() || mostRecent.token != rejectedTokenForSession) {
                            reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(10)
                            attemptConnectToPairedDevice(mostRecent, userInitiated = false)
                        }
                    }
                }
            }
        }
    }

    private fun autoConnectRecentPairedDevice() {
        val currentConn = connectionState.value
        if (isConnectingOrResolving ||
            isManuallyDisconnected ||
            currentConn is TransportConnectionState.Connected ||
            currentConn is TransportConnectionState.Connecting
        ) {
            return
        }
        viewModelScope.launch(ioDispatcher) {
            val devices = preferencesRepository?.pairedDevices?.value ?: return@launch
            if (devices.isNotEmpty()) {
                val mostRecent = devices.maxByOrNull { it.lastConnectedTimeMs } ?: devices.first()
                if (mostRecent.token.isNotBlank() && mostRecent.token == rejectedTokenForSession) {
                    return@launch
                }
                Log.i("PrismSync", "Auto-connecting to previously paired device: ${mostRecent.name} (${mostRecent.host}:${mostRecent.port})")
                attemptConnectToPairedDevice(mostRecent, userInitiated = false)
            }
        }
    }

    private fun preloadLocalTracks() {
        viewModelScope.launch(Dispatchers.IO) {
            localTracksProvider?.let {
                try {
                    updateLocalTrackCache(it())
                    Log.d("PrismSync", "Preloaded ${cachedLocalTracks.size} local tracks for companion pairing")
                } catch (e: Exception) {
                    Log.w("PrismSync", "Failed to preload local tracks: ${e.message}")
                }
            }
        }
    }

    fun refreshLocalTracks() {
        preloadLocalTracks()
    }

    private var positionTickerJob: Job? = null

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        if (!isAppForeground) return
        positionTickerJob = viewModelScope.launch(Dispatchers.Default) {
            while (isActive && isAppForeground) {
                delay(250L)
                val currentRemote = _remotePlaybackState.value
                if (currentRemote != null && currentRemote.isPlaying && lastSyncRealtime > 0L) {
                    val elapsed = SystemClock.elapsedRealtime() - lastSyncRealtime
                    val interpolatedPos = (basePositionMs + elapsed).coerceAtMost(currentRemote.durationMs)
                    _remotePositionMsFlow.value = interpolatedPos
                    com.secondjb.prism.core.service.MediaSessionBridge.remotePositionMs = interpolatedPos
                }
            }
        }
    }

    private fun observeConnectionState() {
        connectionStateJob = viewModelScope.launch {
            connectionState.collect { state ->
                when (state) {
                    is TransportConnectionState.Connected -> {
                        reconnectAttempt = 0
                        manifestRequestedThisSession = false
                        burstDiscoveryJob?.cancel()
                        discoveryManager?.stopDiscovery()
                        _lastPairingError.value = null
                        if (_effectiveStatsOnly.value) {
                            enterStatsOnlyIsolation()
                        } else if (_starredDeviceId.value == "desktop") {
                            _isDesktopOutputEnabled.value = true
                            _isLocalOutputEnabled.value = false
                        } else {
                            _isDesktopOutputEnabled.value = false
                            _isLocalOutputEnabled.value = true
                        }
                    }
                    is TransportConnectionState.Error -> {
                        manifestRequestedThisSession = false
                        clearPreStatsOnlyRoutingSnapshot()
                        _peerStatsOnly.value = false
                        recomputeEffectiveStatsOnly()
                        _lastPairingError.value = state.message
                        _isDesktopOutputEnabled.value = false
                        _isLocalOutputEnabled.value = true
                        _activeDeviceId.value = "local"
                    }
                    is TransportConnectionState.Disconnected -> {
                        manifestRequestedThisSession = false
                        clearPreStatsOnlyRoutingSnapshot()
                        _peerStatsOnly.value = false
                        recomputeEffectiveStatsOnly()
                        _isDesktopOutputEnabled.value = false
                        _isLocalOutputEnabled.value = true
                        _activeDeviceId.value = "local"
                    }
                    else -> {}
                }
            }
        }
    }

    private fun observeIncomingFrames() {
        incomingFramesJob = viewModelScope.launch(ioDispatcher) {
            transport.incomingFrames.collect { frame ->
                when (frame) {
                    is SyncFrame.Disconnect -> {
                        Log.i("PrismSync", "Received disconnect frame from server: ${frame.reason}")
                        if (frame.reason == "host_unpaired") {
                            rejectedTokenForSession = lastPairingToken.takeIf { it.isNotBlank() }
                            _lastPairingError.value = "This device was unpaired by the desktop host. Scan QR code to re-pair."
                        }
                        disconnectTransportOnly(manual = false)
                    }
                    is SyncFrame.SyncModeUpdate -> {
                        _peerStatsOnly.value = frame.statsOnly
                        recomputeEffectiveStatsOnly()
                    }
                    is SyncFrame.SyncModeQuery -> {
                        val senderId = localDeviceId.takeIf { it.isNotBlank() }
                        viewModelScope.launch(ioDispatcher) {
                            transport.sendFrame(
                                SyncFrame.SyncModeUpdate(
                                    statsOnly = _localStatsOnly.value,
                                    senderDeviceId = senderId
                                )
                            )
                        }
                    }
                    is SyncFrame.StateSync -> {
                        if (_effectiveStatsOnly.value) return@collect
                        val incoming = frame.playbackState
                        val reconciled = reconcilePlaybackState(incoming)

                        basePositionMs = incoming.positionMs
                        lastSyncRealtime = SystemClock.elapsedRealtime()
                        _remotePositionMsFlow.value = incoming.positionMs

                        _remotePlaybackState.value = reconciled
                        _activeDeviceId.value = "remote"
                        if (preferencesRepository?.pcTrackOrderFlow?.value?.isEmpty() != false) {
                            val now = SystemClock.elapsedRealtime()
                            if (!manifestRequestedThisSession || now - lastManifestRequestRealtime > 30_000L) {
                                manifestRequestedThisSession = true
                                lastManifestRequestRealtime = now
                                viewModelScope.launch(ioDispatcher) {
                                    transport.sendFrame(SyncFrame.ManifestRequest())
                                }
                            }
                        }
                        onRemoteStateReconciled?.invoke(reconciled)
                    }
                    is SyncFrame.QueueSync -> {
                        if (_effectiveStatsOnly.value) return@collect
                    }
                    is SyncFrame.PlaybackCommand -> {
                        if (_effectiveStatsOnly.value) return@collect
                    }
                    is SyncFrame.SwapDeviceTarget -> {
                        if (_effectiveStatsOnly.value) return@collect
                        _activeDeviceId.value = frame.targetDeviceId
                    }
                    is SyncFrame.HandshakeResponse -> {
                        Log.i("PrismSync", "HandshakeResponse: isApproved=${frame.isApproved}, statsOnly=${frame.statsOnly}, deviceId=${frame.deviceId}")
                        if (frame.isApproved) {
                            rejectedTokenForSession = null
                            _lastPairingError.value = null
                            _peerStatsOnly.value = (frame.statsOnly == true)
                            recomputeEffectiveStatsOnly()

                            if (frame.serverDeviceName.isNotBlank()) {
                                _connectedServerName.value = frame.serverDeviceName
                            }

                            if (_effectiveStatsOnly.value) {
                                enterStatsOnlyIsolation()
                            } else {
                                _activeDeviceId.value = "remote"
                                viewModelScope.launch(ioDispatcher) {
                                    transport.sendFrame(SyncFrame.ManifestRequest())
                                }
                                if (_starredDeviceId.value == "desktop") {
                                    _isDesktopOutputEnabled.value = true
                                    _isLocalOutputEnabled.value = false
                                } else {
                                    _isDesktopOutputEnabled.value = false
                                    _isLocalOutputEnabled.value = true
                                }
                            }

                            // Persist paired device by stable deviceId + token for seamless automatic reconnection
                            preferencesRepository?.let { repo ->
                                val endpoint = _connectedEndpoint.value
                                val tokenToSave = lastPairingToken.ifBlank { endpoint?.authToken.orEmpty() }
                                if (endpoint != null && tokenToSave.isNotBlank()) {
                                    val resolvedDeviceId = frame.deviceId?.takeIf { it.isNotBlank() }
                                        ?: endpoint.deviceId?.takeIf { it.isNotBlank() }
                                    val pairedId = resolvedDeviceId ?: "${endpoint.host}:${endpoint.port}"
                                    val existing = repo.pairedDevices.value.find {
                                        (resolvedDeviceId != null && (it.deviceId == resolvedDeviceId || it.id == resolvedDeviceId)) ||
                                            (tokenToSave.isNotBlank() && it.token == tokenToSave) ||
                                            it.id == pairedId ||
                                            (it.host == endpoint.host && it.port == endpoint.port)
                                    }
                                    val resolvedName = frame.serverDeviceName.ifBlank {
                                        existing?.name?.ifBlank { "Prism Desktop" } ?: "Prism Desktop"
                                    }
                                    if (existing == null) {
                                        val newPaired = PairedDevice(
                                            id = pairedId,
                                            deviceId = resolvedDeviceId,
                                            name = resolvedName,
                                            host = endpoint.host,
                                            port = endpoint.port,
                                            token = tokenToSave,
                                            isFamilyMember = false,
                                            lastConnectedTimeMs = System.currentTimeMillis()
                                        )
                                        _pendingFamilyPairingDevice.value = newPaired
                                        repo.savePairedDevice(newPaired)
                                    } else {
                                        val updated = existing.copy(
                                            id = resolvedDeviceId ?: existing.id,
                                            deviceId = resolvedDeviceId ?: existing.deviceId,
                                            name = resolvedName,
                                            host = endpoint.host,
                                            port = endpoint.port,
                                            token = tokenToSave,
                                            lastConnectedTimeMs = System.currentTimeMillis()
                                        )
                                        repo.savePairedDevice(updated)
                                        if (updated.isFamilyMember && !_effectiveStatsOnly.value) {
                                            sendPlaylistSync()
                                        }
                                    }
                                }
                            }

                            // Automatically synchronize listening stats if enabled (kept active even in stats-only mode!)
                            if (preferencesRepository?.preferences?.value?.autoSyncStats != false) {
                                statsRepository?.let { repo ->
                                    viewModelScope.launch(ioDispatcher) {
                                        val localEvents = repo.fetchAllEventsForSync()
                                        if (localEvents.isNotEmpty()) {
                                            Log.i("PrismSync", "Auto-syncing ${localEvents.size} listening events to desktop companion")
                                            transport.sendFrame(SyncFrame.StatsSync(localEvents))
                                        }
                                    }
                                }
                            }
                        } else {
                            rejectedTokenForSession = lastPairingToken.takeIf { it.isNotBlank() }
                            _lastPairingError.value = "Pairing rejected by desktop: invalid or rotated token. Re-scan QR code to pair again."
                            disconnectTransportOnly(manual = false)
                        }
                    }
                    is SyncFrame.TrackNotFound -> {
                        if (_effectiveStatsOnly.value) return@collect
                        Log.w("PrismSync", "Remote track not found on desktop: ${frame.trackTitle}")
                        _trackNotFoundPrompt.value = TrackNotFoundEvent(
                            title = frame.trackTitle,
                            artist = frame.trackArtist,
                            filename = frame.trackFilename
                        )
                    }
                    is SyncFrame.ManifestResponse -> {
                        handleManifestResponse(frame.tracks)
                    }
                    is SyncFrame.FileChunk -> {
                        handleIncomingFileChunk(frame)
                    }
                    is SyncFrame.OutputRoutingSync -> {
                        if (_effectiveStatsOnly.value) return@collect
                        _isDesktopOutputEnabled.value = frame.isDesktopEnabled
                        _isLocalOutputEnabled.value = frame.isCompanionEnabled
                        if (frame.starredDeviceId != null) {
                            _starredDeviceId.value = frame.starredDeviceId
                        }
                    }
                    is SyncFrame.StatsSync -> {
                        statsRepository?.let { repo ->
                            viewModelScope.launch(ioDispatcher) {
                                val inserted = repo.insertSyncedEvents(frame.events)
                                Log.i("PrismSync", "Received and synced ${inserted} new listening events from desktop companion")
                            }
                        }
                    }
                    is SyncFrame.PlaylistSync -> {
                        handleIncomingPlaylistSync(frame.playlists)
                    }
                    else -> {}
                }
            }
        }
    }

    private fun reconcilePlaybackState(state: PlaybackState): PlaybackState {
        val index = localTrackIndex
        val reconciledTrack = state.currentTrack?.let { reconcileTrack(it, index) }
        val reconciledQueue = state.queue.map { reconcileTrack(it, index) }
        val reconciledUserQueue = state.userQueue.map { reconcileTrack(it, index) }
        return state.copy(
            currentTrack = reconciledTrack,
            queue = reconciledQueue,
            userQueue = reconciledUserQueue
        )
    }

    private fun findLocalMatchInIndex(remoteTrack: Track, index: LocalTrackIndex): Track? {
        val titleNorm = remoteTrack.title.trim().lowercase()
        val artistNorm = remoteTrack.artist.trim().lowercase()
        if (titleNorm.isNotEmpty()) {
            index.byTitleArtist["$titleNorm||$artistNorm"]?.let { return it }
        }

        val remoteFilename = remoteTrack.uri.substringAfterLast('/').substringAfterLast('\\').trim().lowercase()
        if (remoteFilename.isNotEmpty()) {
            index.byFilename[remoteFilename]?.let { return it }
        }

        if (titleNorm.isNotEmpty()) {
            index.byTitle[titleNorm]?.firstOrNull { local ->
                kotlin.math.abs(local.durationMs - remoteTrack.durationMs) <= 3000L
            }?.let { return it }
        }

        return null
    }

    private fun reconcileTrack(remoteTrack: Track, index: LocalTrackIndex): Track {
        val match = findLocalMatchInIndex(remoteTrack, index)

        if (match != null) {
            return remoteTrack.copy(
                artworkUri = match.artworkUri ?: remoteTrack.artworkUri,
                lyrics = if (!match.lyrics.isNullOrBlank()) match.lyrics else remoteTrack.lyrics,
                filePath = match.filePath ?: remoteTrack.filePath
            )
        }

        val rawArt = remoteTrack.artworkUri
        if (rawArt != null && rawArt.startsWith("data:image")) {
            val fileArtUri = cacheBase64ArtworkToFile(remoteTrack.id, rawArt)
            if (fileArtUri != null) {
                return remoteTrack.copy(artworkUri = fileArtUri)
            }
        }

        return remoteTrack
    }

    private fun cacheBase64ArtworkToFile(trackId: String, dataUri: String): String? {
        val baseDir = cacheDir ?: return null
        return try {
            val artDir = File(baseDir, "synced_art").apply { if (!exists()) mkdirs() }
            val cleanId = trackId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val targetFile = File(artDir, "art_${cleanId}.jpg")
            if (!targetFile.exists() || targetFile.length() == 0L) {
                val base64Part = dataUri.substringAfter("base64,")
                val bytes = Base64.decode(base64Part, Base64.DEFAULT)
                FileOutputStream(targetFile).use { it.write(bytes) }
            }
            "file://${targetFile.absolutePath}"
        } catch (e: Exception) {
            Log.w("PrismSync", "Failed to cache base64 artwork to file: ${e.message}")
            null
        }
    }

    fun toggleDesktopOutput(enabled: Boolean) {
        if (_effectiveStatsOnly.value) return
        if (!enabled && !_isLocalOutputEnabled.value) {
            _isLocalOutputEnabled.value = true
        }
        _isDesktopOutputEnabled.value = enabled
        if (!enabled) {
            sendRemoteCommand(CommandAction.PAUSE)
        } else {
            sendRemoteCommand(CommandAction.PLAY)
        }
        sendOutputRoutingSync()
    }

    fun toggleLocalOutput(enabled: Boolean) {
        if (_effectiveStatsOnly.value) return
        if (!enabled && !_isDesktopOutputEnabled.value) {
            return
        }
        _isLocalOutputEnabled.value = enabled
        if (!enabled && _isDesktopOutputEnabled.value) {
            sendRemoteCommand(CommandAction.PLAY)
        }
        sendOutputRoutingSync()
    }

    fun setStarredDevice(deviceId: String) {
        if (_effectiveStatsOnly.value) return
        _starredDeviceId.value = deviceId
        // Default output follows the newly starred device
        if (deviceId == "desktop") {
            _isDesktopOutputEnabled.value = true
            _isLocalOutputEnabled.value = false
            sendRemoteCommand(CommandAction.PLAY)
        } else {
            _isDesktopOutputEnabled.value = false
            _isLocalOutputEnabled.value = true
            sendRemoteCommand(CommandAction.PAUSE)
        }
        sendOutputRoutingSync()
    }

    fun sendSleepTimerCommand(mode: String, value: Long) {
        if (_effectiveStatsOnly.value) return
        viewModelScope.launch(ioDispatcher) {
            val frame = SyncFrame.PlaybackCommand(
                action = CommandAction.SET_SLEEP_TIMER,
                sleepTimerMode = mode,
                sleepTimerValue = value
            )
            transport.sendFrame(frame)
        }
    }

    fun sendCancelSleepTimerCommand() {
        if (_effectiveStatsOnly.value) return
        viewModelScope.launch(ioDispatcher) {
            val frame = SyncFrame.PlaybackCommand(
                action = CommandAction.CANCEL_SLEEP_TIMER
            )
            transport.sendFrame(frame)
        }
    }

    private fun sendOutputRoutingSync() {
        if (_effectiveStatsOnly.value) return
        viewModelScope.launch(ioDispatcher) {
            try {
                transport.sendFrame(
                    SyncFrame.OutputRoutingSync(
                        isDesktopEnabled = _isDesktopOutputEnabled.value,
                        isCompanionEnabled = _isLocalOutputEnabled.value,
                        starredDeviceId = _starredDeviceId.value
                    )
                )
            } catch (e: Exception) {
                Log.w("PrismSync", "Failed to send output routing sync: ${e.message}")
            }
        }
    }

    fun pairWithQrCode(rawCode: String, onConnected: () -> Unit = {}) {
        val result = QrPairingParser.parse(rawCode)
        result.onSuccess { pairing ->
            isManuallyDisconnected = false
            rejectedTokenForSession = null
            reconnectAttempt = 0
            _lastPairingError.value = null
            val enrichedEndpoint = buildEndpointWithIdentity(
                host = pairing.endpoint.host,
                port = pairing.endpoint.port,
                authToken = pairing.endpoint.authToken,
                fingerprint = pairing.endpoint.fingerprint,
                deviceId = pairing.endpoint.deviceId
            )
            _connectedEndpoint.value = enrichedEndpoint
            _connectedServerName.value = pairing.peerName
            lastPairingToken = enrichedEndpoint.authToken ?: ""
            viewModelScope.launch(ioDispatcher) {
                transport.connect(enrichedEndpoint)
                    .onFailure { err ->
                        _lastPairingError.value = "Connection setup failed: ${err.message}"
                    }
            }
        }.onFailure { err ->
            _lastPairingError.value = "Invalid pairing code: ${err.message}"
        }
    }

    fun disconnect() {
        disconnectTransportOnly(manual = true)
    }

    private fun resetSessionUiState() {
        _connectedEndpoint.value = null
        _connectedServerName.value = null
        _peerStatsOnly.value = false
        recomputeEffectiveStatsOnly()
        enterStatsOnlyIsolation()
    }

    private fun disconnectTransportOnly(manual: Boolean, cancelLivenessJob: Boolean = true) {
        if (manual) {
            isManuallyDisconnected = true
        }
        connectJob?.cancel()
        if (cancelLivenessJob) {
            livenessVerifyJob?.cancel()
        }
        viewModelScope.launch(ioDispatcher) {
            try {
                transport.disconnect()
            } catch (e: Exception) {
                Log.w("PrismSync", "Error disconnecting: ${e.message}")
            }
        }
        resetSessionUiState()
    }

    private suspend fun disconnectTransportAndReset(manual: Boolean, cancelLivenessJob: Boolean = true) {
        if (manual) {
            isManuallyDisconnected = true
        }
        connectJob?.cancel()
        if (cancelLivenessJob) {
            livenessVerifyJob?.cancel()
        }
        try {
            transport.disconnect()
        } catch (e: Exception) {
            Log.w("PrismSync", "Error disconnecting: ${e.message}")
        }
        resetSessionUiState()
    }

    fun connectToPairedDevice(device: PairedDevice) {
        isManuallyDisconnected = false
        rejectedTokenForSession = null
        reconnectAttempt = 0
        connectJob?.cancel()
        connectJob = viewModelScope.launch(ioDispatcher) {
            attemptConnectToPairedDevice(device, userInitiated = true)
        }
    }

    private suspend fun attemptConnectToPairedDevice(device: PairedDevice, userInitiated: Boolean) {
        if (!userInitiated && device.token.isNotBlank() && device.token == rejectedTokenForSession) {
            return
        }
        connectMutex.withLock {
            val currentConn = connectionState.value
            if (!userInitiated && (currentConn is TransportConnectionState.Connected || currentConn is TransportConnectionState.Connecting)) {
                return
            }
            isConnectingOrResolving = true
            try {
                if (userInitiated) {
                    _lastPairingError.value = null
                }
                val resolver = endpointResolver
                val resolvedEndpoint = if (resolver != null) {
                    val found = resolver.resolveEndpoint(device) { updatedIp, updatedPort, updatedDeviceId ->
                        preferencesRepository?.savePairedDevice(
                            device.copy(
                                id = updatedDeviceId ?: device.id,
                                deviceId = updatedDeviceId ?: device.deviceId,
                                host = updatedIp,
                                port = updatedPort,
                                lastConnectedTimeMs = System.currentTimeMillis()
                            )
                        )
                    }
                    if (found == null && device.host != "127.0.0.1" && device.host != "localhost") {
                        if (userInitiated) {
                            _lastPairingError.value = "Could not find ${device.name} on your local network."
                        }
                        return
                    }
                    found ?: ConnectionEndpoint(
                        host = device.host,
                        port = device.port,
                        authToken = device.token,
                        deviceId = device.deviceId
                    )
                } else {
                    ConnectionEndpoint(
                        host = device.host,
                        port = device.port,
                        authToken = device.token,
                        deviceId = device.deviceId
                    )
                }

                val enrichedEndpoint = buildEndpointWithIdentity(
                    host = resolvedEndpoint.host,
                    port = resolvedEndpoint.port,
                    authToken = resolvedEndpoint.authToken ?: device.token,
                    fingerprint = resolvedEndpoint.fingerprint,
                    deviceId = resolvedEndpoint.deviceId ?: device.deviceId
                )
                connectToResolvedEndpoint(
                    endpoint = enrichedEndpoint,
                    displayName = device.name,
                    token = device.token
                )
            } finally {
                isConnectingOrResolving = false
            }
        }
    }

    private suspend fun connectToResolvedEndpoint(
        endpoint: ConnectionEndpoint,
        displayName: String,
        token: String
    ) {
        _connectedEndpoint.value = endpoint
        _connectedServerName.value = displayName
        lastPairingToken = token
        transport.connect(endpoint)
            .onFailure { err ->
                _lastPairingError.value = "Failed to connect to $displayName: ${err.message}"
            }
    }

    fun deletePairing(device: PairedDevice) {
        preferencesRepository?.removePairedDevice(device.deviceId ?: device.id)
        disconnect()
    }

    fun connectToDevice(device: DeviceNode) {
        isManuallyDisconnected = false
        rejectedTokenForSession = null
        reconnectAttempt = 0
        val matchedPaired = pairedDevices.value.firstOrNull { matchesPairedDeviceNode(device, it) }
        val resolvedToken = matchedPaired?.token?.takeIf { it.isNotBlank() }
        val resolvedDeviceId = device.id.takeIf { !it.contains(':') } ?: matchedPaired?.deviceId
        val endpoint = buildEndpointWithIdentity(
            host = device.ipAddress,
            port = device.port,
            authToken = resolvedToken,
            deviceId = resolvedDeviceId
        )
        _connectedEndpoint.value = endpoint
        _connectedServerName.value = device.name
        lastPairingToken = resolvedToken ?: ""
        viewModelScope.launch(ioDispatcher) {
            transport.connect(endpoint)
                .onFailure { err ->
                    _lastPairingError.value = "Failed to connect to ${device.name}: ${err.message}"
                }
        }
    }

    fun swapToLocalDevice() {
        if (_effectiveStatsOnly.value) return
        _activeDeviceId.value = "local"
        viewModelScope.launch(ioDispatcher) {
            transport.sendFrame(SyncFrame.SwapDeviceTarget(targetDeviceId = "local"))
        }
    }

    fun sendPlayTrackCommand(
        trackTitle: String,
        trackArtist: String,
        trackFilename: String,
        trackUri: String,
        queueFilenames: List<String>? = null,
        seekPositionMs: Long? = null
    ) {
        if (_effectiveStatsOnly.value) return
        lastSyncRealtime = SystemClock.elapsedRealtime()
        basePositionMs = seekPositionMs ?: 0L
        _remotePositionMsFlow.value = basePositionMs
        _remotePlaybackState.update { it?.copy(isPlaying = true, positionMs = seekPositionMs ?: 0L) }

        viewModelScope.launch(ioDispatcher) {
            val command = SyncFrame.PlaybackCommand(
                action = CommandAction.PLAY_TRACK,
                trackTitle = trackTitle,
                trackArtist = trackArtist,
                trackFilename = trackFilename,
                trackUri = trackUri,
                queueFilenames = queueFilenames,
                seekPositionMs = seekPositionMs
            )
            transport.sendFrame(command)
        }
    }

    fun sendPlayNextCommand(track: Track) {
        if (_effectiveStatsOnly.value) return
        val filename = (track.filePath ?: track.uri).substringAfterLast('/').substringAfterLast('\\')
        _remotePlaybackState.update { state ->
            if (state == null) null
            else {
                val currentQ = state.queue.toMutableList()
                val currentIdx = currentQ.indexOfFirst { it.id == state.currentTrack?.id }
                val insertIdx = if (currentIdx != -1) currentIdx + 1 else 0
                currentQ.add(insertIdx.coerceIn(0, currentQ.size), track)
                state.copy(queue = currentQ)
            }
        }
        viewModelScope.launch(ioDispatcher) {
            val command = SyncFrame.PlaybackCommand(
                action = CommandAction.PLAY_NEXT,
                trackTitle = track.title,
                trackArtist = track.artist,
                trackFilename = filename,
                trackUri = track.uri
            )
            transport.sendFrame(command)
        }
    }

    fun sendAddToQueueCommand(track: Track) {
        if (_effectiveStatsOnly.value) return
        val filename = (track.filePath ?: track.uri).substringAfterLast('/').substringAfterLast('\\')
        _remotePlaybackState.update { state ->
            if (state == null) null
            else {
                val currentUQ = state.userQueue.toMutableList()
                currentUQ.add(track)
                state.copy(userQueue = currentUQ)
            }
        }
        viewModelScope.launch(ioDispatcher) {
            val command = SyncFrame.PlaybackCommand(
                action = CommandAction.ADD_TO_QUEUE,
                trackTitle = track.title,
                trackArtist = track.artist,
                trackFilename = filename,
                trackUri = track.uri
            )
            transport.sendFrame(command)
        }
    }

    fun sendRemoveQueueIndexCommand(index: Int) {
        if (_effectiveStatsOnly.value) return
        _remotePlaybackState.update { state ->
            if (state == null) null
            else {
                val q = state.queue.toMutableList()
                if (index in q.indices) {
                    q.removeAt(index)
                    state.copy(queue = q)
                } else state
            }
        }
        viewModelScope.launch(ioDispatcher) {
            transport.sendFrame(
                SyncFrame.PlaybackCommand(
                    action = CommandAction.REMOVE_FROM_QUEUE,
                    index = index
                )
            )
        }
    }

    fun sendRemoveUserQueueIndexCommand(index: Int) {
        if (_effectiveStatsOnly.value) return
        _remotePlaybackState.update { state ->
            if (state == null) null
            else {
                val uq = state.userQueue.toMutableList()
                if (index in uq.indices) {
                    uq.removeAt(index)
                    state.copy(userQueue = uq)
                } else state
            }
        }
        viewModelScope.launch(ioDispatcher) {
            transport.sendFrame(
                SyncFrame.PlaybackCommand(
                    action = CommandAction.REMOVE_FROM_USER_QUEUE,
                    index = index
                )
            )
        }
    }

    fun sendReorderUserQueueCommand(fromIndex: Int, toIndex: Int) {
        if (_effectiveStatsOnly.value) return
        _remotePlaybackState.update { state ->
            if (state == null) null
            else {
                val uq = state.userQueue.toMutableList()
                if (fromIndex in uq.indices && toIndex in uq.indices) {
                    val item = uq.removeAt(fromIndex)
                    uq.add(toIndex, item)
                    state.copy(userQueue = uq)
                } else state
            }
        }
        viewModelScope.launch(ioDispatcher) {
            transport.sendFrame(
                SyncFrame.PlaybackCommand(
                    action = CommandAction.REORDER_USER_QUEUE,
                    fromIndex = fromIndex,
                    toIndex = toIndex
                )
            )
        }
    }

    fun sendReorderContextQueueCommand(fromOffset: Int, toOffset: Int) {
        if (_effectiveStatsOnly.value) return
        _remotePlaybackState.update { state ->
            if (state == null) null
            else {
                val base = if (state.queueIndex in state.queue.indices) state.queueIndex + 1 else 0
                val fromIdx = base + fromOffset
                val toIdx = base + toOffset
                val q = state.queue.toMutableList()
                if (fromIdx in q.indices && toIdx in q.indices) {
                    val item = q.removeAt(fromIdx)
                    q.add(toIdx, item)
                    state.copy(queue = q)
                } else state
            }
        }
        viewModelScope.launch(ioDispatcher) {
            transport.sendFrame(
                SyncFrame.PlaybackCommand(
                    action = CommandAction.REORDER_CONTEXT_QUEUE,
                    fromIndex = fromOffset,
                    toIndex = toOffset
                )
            )
        }
    }

    fun sendClearQueueCommand() {
        if (_effectiveStatsOnly.value) return
        _remotePlaybackState.update { state ->
            state?.copy(queue = emptyList(), userQueue = emptyList())
        }
        viewModelScope.launch(ioDispatcher) {
            transport.sendFrame(
                SyncFrame.PlaybackCommand(
                    action = CommandAction.CLEAR_QUEUE
                )
            )
        }
    }

    fun findLocalMatch(remoteTrack: Track): Track? {
        return findLocalMatchInIndex(remoteTrack, localTrackIndex)
    }

    fun getAllLocalTracks(): List<Track> = cachedLocalTracks

    fun sendRemoteCommand(action: CommandAction, seekMs: Long? = null, volume: Float? = null, repeatMode: com.secondjb.prism.domain.model.RepeatMode? = null) {
        if (_effectiveStatsOnly.value) return
        when (action) {
            CommandAction.PAUSE -> {
                val currentPos = _remotePositionMsFlow.value
                basePositionMs = currentPos
                _remotePlaybackState.update { it?.copy(isPlaying = false, positionMs = currentPos) }
            }
            CommandAction.PLAY -> {
                val currentPos = _remotePositionMsFlow.value
                basePositionMs = currentPos
                lastSyncRealtime = SystemClock.elapsedRealtime()
                _remotePlaybackState.update { it?.copy(isPlaying = true) }
            }
            CommandAction.TOGGLE_PLAY_PAUSE -> {
                val currentPlaying = _remotePlaybackState.value?.isPlaying == true
                val currentPos = _remotePositionMsFlow.value
                basePositionMs = currentPos
                lastSyncRealtime = SystemClock.elapsedRealtime()
                _remotePlaybackState.update { state ->
                    if (state == null) null
                    else if (currentPlaying) state.copy(isPlaying = false, positionMs = currentPos)
                    else state.copy(isPlaying = true)
                }
            }
            CommandAction.SEEK -> {
                if (seekMs != null) {
                    basePositionMs = seekMs
                    lastSyncRealtime = SystemClock.elapsedRealtime()
                    _remotePositionMsFlow.value = seekMs
                    _remotePlaybackState.update { it?.copy(positionMs = seekMs) }
                }
            }
            CommandAction.SET_REPEAT -> {
                if (repeatMode != null) {
                    _remotePlaybackState.update { it?.copy(repeatMode = repeatMode) }
                }
            }
            else -> {}
        }

        viewModelScope.launch(ioDispatcher) {
            val command = SyncFrame.PlaybackCommand(
                action = action,
                seekPositionMs = seekMs,
                volume = volume,
                repeatMode = repeatMode
            )
            transport.sendFrame(command)
        }
    }

    fun clearPairingError() {
        _lastPairingError.value = null
    }

    fun clearTrackNotFoundPrompt() {
        _trackNotFoundPrompt.value = null
    }

    fun requestManifestDiff() {
        val host = _connectedEndpoint.value?.host ?: ""
        val tier = when {
            host == "127.0.0.1" || host == "localhost" -> ConnectionSpeedTier.USB_REVERSE
            host.startsWith("192.168.43.") -> ConnectionSpeedTier.WIFI_HOTSPOT
            else -> ConnectionSpeedTier.WIFI_LAN
        }
        _fileSyncState.update {
            it.copy(
                isAnalyzing = true,
                connectionTier = tier,
                syncStatusMessage = "Analyzing remote desktop library manifest..."
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            transport.sendFrame(SyncFrame.ManifestRequest())
        }
    }

    private fun handleManifestResponse(remoteTracks: List<ManifestTrackEntry>) {
        if (remoteTracks.isNotEmpty()) {
            val orderList = remoteTracks.map { track ->
                val fn = track.filename.trim()
                val title = track.title.trim()
                val artist = track.artist.trim()
                "$fn|$title|$artist"
            }
            preferencesRepository?.savePcTrackOrderList(orderList)
            Log.i("PrismSync", "Received and saved PC library order with ${orderList.size} tracks")
        }
        val normalize = { s: String? -> (s ?: "").trim().lowercase() }
        val index = localTrackIndex
        val localList = index.tracks

        val missingOnPhone = remoteTracks.filter { remote ->
            val remoteFn = normalize(remote.filename)
            val remoteTitle = normalize(remote.title)
            val remoteArtist = normalize(remote.artist)

            val fnMatch = remoteFn.isNotBlank() && index.byFilename.containsKey(remoteFn)
            val titleArtistMatch = !fnMatch && remoteTitle.isNotBlank() && (index.byTitle[remoteTitle]?.any { local ->
                val la = normalize(local.artist)
                remoteArtist.isBlank() || la.contains(remoteArtist) || remoteArtist.contains(la)
            } == true)

            !fnMatch && !titleArtistMatch
        }

        val remoteByFilename = HashSet<String>(remoteTracks.size)
        val remoteByTitle = HashMap<String, MutableList<String>>(remoteTracks.size)
        for (remote in remoteTracks) {
            val rFn = normalize(remote.filename)
            if (rFn.isNotBlank()) remoteByFilename.add(rFn)
            val rTitle = normalize(remote.title)
            if (rTitle.isNotBlank()) {
                remoteByTitle.getOrPut(rTitle) { ArrayList(1) }.add(normalize(remote.artist))
            }
        }

        val missingOnDesktop = localList.filter { local ->
            val localFn = normalize((local.filePath ?: local.uri).substringAfterLast('/').substringAfterLast('\\'))
            val localTitle = normalize(local.title)
            val localArtist = normalize(local.artist)

            val fnMatch = localFn.isNotBlank() && remoteByFilename.contains(localFn)
            val titleArtistMatch = !fnMatch && localTitle.isNotBlank() && (remoteByTitle[localTitle]?.any { rArtist ->
                rArtist.isBlank() || rArtist.contains(localArtist) || localArtist.contains(rArtist)
            } == true)

            !fnMatch && !titleArtistMatch
        }.map { local ->
            ManifestTrackEntry(
                filename = (local.filePath ?: local.uri).substringAfterLast('/').substringAfterLast('\\'),
                title = local.title,
                artist = local.artist,
                sizeBytes = 25_000_000L,
                durationSecs = (local.durationMs / 1000.0)
            )
        }

        val totalBytesPhone = missingOnPhone.sumOf { it.sizeBytes.takeIf { s -> s > 0 } ?: 25_000_000L }
        val totalBytesDesktop = missingOnDesktop.sumOf { it.sizeBytes }

        val tier = _fileSyncState.value.connectionTier
        val speedBytesPerSec = tier.approxSpeedMBps * 1024 * 1024
        val estSecondsPhone = Math.max(1L, (totalBytesPhone / speedBytesPerSec).toLong())
        val estSecondsDesktop = Math.max(1L, (totalBytesDesktop / speedBytesPerSec).toLong())

        _fileSyncState.update {
            it.copy(
                missingOnPhone = missingOnPhone,
                missingOnDesktop = missingOnDesktop,
                syncedCount = remoteTracks.size - missingOnPhone.size,
                totalMissingBytesPhone = totalBytesPhone,
                totalMissingBytesDesktop = totalBytesDesktop,
                estimatedTimeSecondsPhone = estSecondsPhone,
                estimatedTimeSecondsDesktop = estSecondsDesktop,
                isAnalyzing = false,
                syncStatusMessage = null
            )
        }
    }

    fun startSyncDownload() {
        val missing = _fileSyncState.value.missingOnPhone
        if (missing.isEmpty()) return

        _fileSyncState.update { it.copy(isSyncing = true, syncProgressPercent = 0f, syncStatusMessage = "Starting safe download...") }

        viewModelScope.launch(Dispatchers.IO) {
            for ((index, track) in missing.withIndex()) {
                val progress = (index.toFloat() / missing.size.toFloat())
                _fileSyncState.update {
                    it.copy(
                        currentSyncTrack = "${track.title} - ${track.artist}",
                        syncProgressPercent = progress,
                        syncStatusMessage = "Syncing ${index + 1} of ${missing.size}: ${track.title}"
                    )
                }

                transport.sendFrame(
                    SyncFrame.PlaybackCommand(
                        action = CommandAction.REQUEST_FILE_DOWNLOAD,
                        trackFilename = track.filename,
                        trackTitle = track.title
                    )
                )

                delay(600)
            }

            _fileSyncState.update {
                it.copy(
                    isSyncing = false,
                    syncProgressPercent = 1f,
                    syncStatusMessage = "Sync completed! All missing tracks saved safely."
                )
            }
        }
    }

    private fun handleIncomingFileChunk(chunk: SyncFrame.FileChunk) {
        try {
            val baseDir = cacheDir ?: return
            val downloadDir = File(baseDir, "sync_incoming").apply { if (!exists()) mkdirs() }
            val tmpFile = File(downloadDir, "${chunk.fileId}.tmp")

            val bytes = Base64.decode(chunk.dataBase64, Base64.DEFAULT)
            FileOutputStream(tmpFile, true).use { it.write(bytes) }

            if (chunk.isLast) {
                val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                val targetDir = File(musicDir, "Prism").apply { if (!exists()) mkdirs() }
                val targetFile = File(targetDir, chunk.fileId)

                // Never overwrite existing files!
                if (!targetFile.exists()) {
                    tmpFile.renameTo(targetFile)
                    context?.let { ctx ->
                        MediaScannerConnection.scanFile(ctx, arrayOf(targetFile.absolutePath), null, null)
                    }
                } else {
                    tmpFile.delete()
                }
            }
        } catch (e: Exception) {
            Log.e("PrismSync", "Error handling file chunk for ${chunk.fileId}: ${e.message}")
        }
    }

    fun sendSingleTrackToDesktop(track: Track, onComplete: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val filename = (track.filePath ?: track.uri).substringAfterLast('/').substringAfterLast('\\')
                val path = track.filePath
                val file = if (path != null) File(path) else null

                if (file != null && file.exists()) {
                    val totalSize = file.length()
                    val chunkSize = 512 * 1024
                    val totalChunks = if (totalSize == 0L) 0 else ((totalSize + chunkSize - 1L) / chunkSize).toInt()
                    val buffer = ByteArray(chunkSize)

                    FileInputStream(file).use { fis ->
                        var chunkIndex = 0
                        while (true) {
                            var offset = 0
                            while (offset < chunkSize) {
                                val read = fis.read(buffer, offset, chunkSize - offset)
                                if (read == -1) break
                                offset += read
                            }
                            if (offset == 0) break
                            val b64 = Base64.encodeToString(buffer, 0, offset, Base64.NO_WRAP)

                            transport.sendFrame(
                                SyncFrame.FileChunk(
                                    fileId = filename,
                                    chunkIndex = chunkIndex,
                                    totalChunks = totalChunks,
                                    dataBase64 = b64,
                                    sizeBytes = totalSize,
                                    isLast = chunkIndex == totalChunks - 1
                                )
                            )
                            chunkIndex++
                        }
                    }
                }
                withContext(Dispatchers.Main) {
                    onComplete()
                }
            } catch (e: Exception) {
                Log.e("PrismSync", "Failed to send track to desktop: ${e.message}")
            }
        }
    }

    fun syncStatsNow() {
        val repo = statsRepository ?: return
        viewModelScope.launch(ioDispatcher) {
            val localEvents = repo.fetchAllEventsForSync()
            if (localEvents.isNotEmpty()) {
                Log.i("PrismSync", "Manual sync: sending ${localEvents.size} events to desktop companion")
                transport.sendFrame(SyncFrame.StatsSync(localEvents))
            }
        }
    }

    internal fun sendStatsEventsForTest(events: List<com.secondjb.prism.core.sync.protocol.SyncListeningEventItem>) {
        if (events.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            transport.sendFrame(SyncFrame.StatsSync(events))
        }
    }

    private fun handleIncomingPlaylistSync(playlists: List<SyncPlaylistDto>) {
        val repo = playlistRepository ?: return
        viewModelScope.launch(Dispatchers.IO) {
            if (localTrackIndex.tracks.isEmpty()) {
                try {
                    localTracksProvider?.invoke()?.let { updateLocalTrackCache(it) }
                } catch (_: Exception) {}
            }
            val index = localTrackIndex

            val mappedPlaylists = playlists.map { syncPl ->
                val localTrackIds = syncPl.tracks.mapNotNull { trackKey ->
                    if (index.tracks.isEmpty()) return@mapNotNull null
                    val fnNorm = trackKey.filename.trim().lowercase()
                    val fnNoExt = fnNorm.substringBeforeLast('.', fnNorm)
                    val titleNorm = trackKey.title.trim().lowercase()

                    val match = (if (fnNorm.isNotEmpty()) {
                        index.byFilename[fnNorm] ?: index.byFilenameNoExt[fnNoExt]
                    } else null) ?: (if (titleNorm.isNotEmpty()) {
                        index.byTitle[titleNorm]?.firstOrNull { local ->
                            trackKey.artist.isBlank() ||
                                local.artist.contains(trackKey.artist, ignoreCase = true) ||
                                trackKey.artist.contains(local.artist, ignoreCase = true)
                        }
                    } else null)
                    match?.id
                }

                val resolvedCoverUri = when {
                    syncPl.customCoverUri.isNullOrBlank() -> null
                    syncPl.customCoverUri.startsWith("color:") -> syncPl.customCoverUri
                    syncPl.customCoverUri.startsWith("data:image/") -> {
                        try {
                            val base64Data = syncPl.customCoverUri.substringAfter("base64,")
                            val bytes = android.util.Base64.decode(base64Data, android.util.Base64.DEFAULT)
                            val coversDir = File(context?.filesDir, "playlist_covers").apply { if (!exists()) mkdirs() }
                            val destFile = File(coversDir, "pl_${syncPl.id}.jpg")
                            destFile.writeBytes(bytes)
                            "file://${destFile.absolutePath}"
                        } catch (e: Exception) {
                            syncPl.customCoverUri
                        }
                    }
                    else -> syncPl.customCoverUri
                }

                com.secondjb.prism.domain.model.Playlist(
                    id = syncPl.id,
                    name = syncPl.name,
                    description = syncPl.description,
                    trackIds = localTrackIds,
                    isPinned = syncPl.isPinned,
                    createdAt = syncPl.createdAt,
                    customCoverUri = resolvedCoverUri
                )
            }
            repo.syncIncomingPlaylists(mappedPlaylists)
            Log.i("PrismSync", "Synchronized ${mappedPlaylists.size} playlists from peer device")
        }
    }

    fun sendPlaylistSync() {
        val repo = playlistRepository ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val localTracks = if (cachedLocalTracks.isNotEmpty()) {
                    cachedLocalTracks
                } else {
                    try {
                        localTracksProvider?.invoke()?.also { updateLocalTrackCache(it) } ?: emptyList()
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
                if (localTracks.isEmpty()) {
                    Log.w("PrismSync", "Skipping sendPlaylistSync: local tracks not loaded yet")
                    return@launch
                }
                val localTracksMap = localTracks.associateBy { it.id }
                val currentPlaylists = repo.playlists.value
                val dtos = currentPlaylists.map { pl ->
                    val trackDtos = pl.trackIds.mapNotNull { tid ->
                        val t = localTracksMap[tid] ?: return@mapNotNull null
                        val fn = (t.filePath ?: t.uri).substringAfterLast('/').substringAfterLast('\\')
                        SyncTrackKeyDto(
                            filename = fn,
                            title = t.title,
                            artist = t.artist,
                            durationMs = t.durationMs
                        )
                    }
                    val syncCoverUri = when {
                        pl.customCoverUri.isNullOrBlank() -> ""
                        pl.customCoverUri.startsWith("color:") -> pl.customCoverUri
                        pl.customCoverUri.startsWith("data:") -> pl.customCoverUri
                        pl.customCoverUri.startsWith("file://") || pl.customCoverUri.startsWith("/") -> {
                            try {
                                val localPath = pl.customCoverUri.removePrefix("file://")
                                val f = File(localPath)
                                if (f.exists() && f.length() > 0L) {
                                    val bytes = f.readBytes()
                                    val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                                    "data:image/jpeg;base64,$b64"
                                } else ""
                            } catch (e: Exception) {
                                ""
                            }
                        }
                        else -> ""
                    }

                    SyncPlaylistDto(
                        id = pl.id,
                        name = pl.name,
                        description = pl.description,
                        isPinned = pl.isPinned,
                        tracks = trackDtos,
                        createdAt = pl.createdAt,
                        customCoverUri = syncCoverUri
                    )
                }
                transport.sendFrame(SyncFrame.PlaylistSync(dtos))
                Log.i("PrismSync", "Broadcasted ${dtos.size} playlists to peer devices")
            } catch (e: Exception) {
                Log.w("PrismSync", "Failed to send playlist sync: ${e.message}")
            }
        }
    }

    fun confirmAddToDeviceFamily(device: PairedDevice, addToFamily: Boolean) {
        viewModelScope.launch {
            preferencesRepository?.let { repo ->
                repo.savePairedDevice(device.copy(isFamilyMember = addToFamily))
                if (addToFamily) {
                    repo.setDeviceFamilyEnabled(true)
                    if (!_effectiveStatsOnly.value) {
                        sendPlaylistSync()
                    }
                }
            }
            _pendingFamilyPairingDevice.value = null
        }
    }

    fun dismissFamilyPairingPrompt() {
        _pendingFamilyPairingDevice.value = null
    }

    fun cleanup() {
        autoReconnectJob?.cancel()
        connectJob?.cancel()
        livenessVerifyJob?.cancel()
        burstDiscoveryJob?.cancel()
        positionTickerJob?.cancel()
        incomingFramesJob?.cancel()
        connectionStateJob?.cancel()
        discoveryObserverJob?.cancel()
        statsOnlyPrefObserverJob?.cancel()
        statsAutoPushObserverJob?.cancel()
        networkCallback?.let { cb ->
            try {
                val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {}
            networkCallback = null
        }
        discoveryManager?.stopDiscovery()
        CoroutineScope(ioDispatcher).launch {
            try {
                transport.disconnect()
            } catch (_: Exception) {}
        }
    }

    override fun onCleared() {
        cleanup()
        super.onCleared()
    }
}

fun computeReconnectDelayMs(attempt: Int): Long {
    val clamped = attempt.coerceIn(0, 4)
    return (3_500L shl clamped).coerceAtMost(30_000L)
}
