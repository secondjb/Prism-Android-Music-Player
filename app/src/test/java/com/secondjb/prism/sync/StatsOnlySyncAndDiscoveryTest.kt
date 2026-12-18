package com.secondjb.prism.sync

import android.content.SharedPreferences
import com.secondjb.prism.core.data.PairedDevice
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.core.sync.discovery.DeviceEndpointResolver
import com.secondjb.prism.core.sync.discovery.NsdDiscoveryManager
import com.secondjb.prism.core.sync.discovery.PrismUdpDiscoveryPacket
import com.secondjb.prism.core.sync.discovery.UdpLanDiscovery
import com.secondjb.prism.core.sync.protocol.CommandAction
import com.secondjb.prism.core.sync.protocol.SyncFrame
import com.secondjb.prism.core.sync.protocol.SyncListeningEventItem
import com.secondjb.prism.core.sync.transport.ConnectionEndpoint
import com.secondjb.prism.core.sync.transport.SyncTransport
import com.secondjb.prism.core.sync.transport.TransportConnectionState
import com.secondjb.prism.domain.model.DeviceNode
import com.secondjb.prism.domain.model.DeviceType
import com.secondjb.prism.domain.model.PlaybackState
import com.secondjb.prism.domain.model.Track
import com.secondjb.prism.ui.screens.sync.SyncViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

@OptIn(ExperimentalCoroutinesApi::class)
class StatsOnlySyncAndDiscoveryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createTrack(id: String = "t1", title: String = "Song A") = Track(
        id = id,
        uri = "content://media/external/audio/media/1",
        title = title,
        artist = "Artist A",
        album = "Album A",
        durationMs = 180_000L,
        filePath = "/storage/emulated/0/Music/Song A.flac",
        format = "FLAC"
    )

    private inline fun withVm(vm: SyncViewModel, block: () -> Unit) {
        try {
            block()
        } finally {
            vm.cleanup()
        }
    }

    @Test
    fun `handshake with peer statsOnly true immediately enforces effectiveStatsOnly and ignores playback frames`() = runTest {
        val prefs = PrismPreferencesRepository(TestInMemorySharedPreferences(), tempFolder.root)
        val transport = FakeSyncTransport()
        val vm = SyncViewModel(
            transport = transport,
            preferencesRepository = prefs,
            ioDispatcher = testDispatcher
        )

        withVm(vm) {
            var reconciledCount = 0
            vm.onRemoteStateReconciled = { reconciledCount++ }

            transport.simulateConnect("192.168.1.50", 9876, "tok-1")
            transport.emitIncoming(
                SyncFrame.HandshakeResponse(
                    isApproved = true,
                    serverDeviceName = "Prism Desktop (PC)",
                    sessionId = "sess-1",
                    deviceId = "desktop-uuid-1",
                    statsOnly = true
                )
            )

            assertTrue(vm.peerStatsOnly.value)
            assertTrue(vm.effectiveStatsOnly.value)
            assertFalse(vm.isDesktopOutputEnabled.value)
            assertTrue(vm.isLocalOutputEnabled.value)
            assertEquals("Peer has Stats-Only Sync enabled", vm.statsOnlyStatusMessage.value)

            // Incoming playback frames must be ignored
            transport.emitIncoming(
                SyncFrame.StateSync(
                    PlaybackState(
                        currentTrack = createTrack(),
                        isPlaying = true,
                        positionMs = 12_000L,
                        durationMs = 180_000L,
                        activeDeviceId = "desktop"
                    )
                )
            )
            transport.emitIncoming(
                SyncFrame.OutputRoutingSync(
                    isDesktopEnabled = true,
                    isCompanionEnabled = false,
                    starredDeviceId = "desktop"
                )
            )
            transport.emitIncoming(SyncFrame.SwapDeviceTarget("desktop"))

            assertNull(vm.remotePlaybackState.value)
            assertEquals(0, reconciledCount)
            assertFalse(vm.isDesktopOutputEnabled.value)
            assertTrue(vm.isLocalOutputEnabled.value)
            assertEquals("local", vm.activeDeviceId.value)

            // Outbound playback commands must be suppressed
            transport.sentFrames.clear()
            vm.sendRemoteCommand(CommandAction.PLAY)
            vm.sendPlayTrackCommand("Song", "Artist", "song.flac", "uri")
            vm.toggleDesktopOutput(true)
            assertTrue(transport.sentFrames.isEmpty())
        }
    }

    @Test
    fun `turning localStatsOnly on sends sync_mode_update and isolates playback while preserving stats sync`() = runTest {
        val prefs = PrismPreferencesRepository(TestInMemorySharedPreferences(), tempFolder.root)
        val transport = FakeSyncTransport()
        val vm = SyncViewModel(
            transport = transport,
            preferencesRepository = prefs,
            ioDispatcher = testDispatcher
        )

        withVm(vm) {
            transport.simulateConnect("192.168.1.50", 9876, "tok-1")
            transport.emitIncoming(
                SyncFrame.HandshakeResponse(
                    isApproved = true,
                    serverDeviceName = "Studio PC",
                    sessionId = "sess-1",
                    deviceId = "desktop-uuid-1",
                    statsOnly = false
                )
            )
            transport.emitIncoming(
                SyncFrame.StateSync(
                    PlaybackState(
                        currentTrack = createTrack(),
                        isPlaying = true,
                        positionMs = 5_000L,
                        durationMs = 180_000L
                    )
                )
            )
            assertNotNull(vm.remotePlaybackState.value)

            transport.sentFrames.clear()
            vm.setStatsOnlySync(true)

            assertTrue(prefs.preferences.value.statsOnlySync)
            assertTrue(vm.localStatsOnly.value)
            assertTrue(vm.effectiveStatsOnly.value)
            assertNull(vm.remotePlaybackState.value)
            assertFalse(vm.isDesktopOutputEnabled.value)
            assertTrue(vm.isLocalOutputEnabled.value)
            assertTrue(
                transport.sentFrames.any {
                    it is SyncFrame.SyncModeUpdate && it.statsOnly
                }
            )

            // Stats frames must still pass when effectiveStatsOnly is true
            transport.sentFrames.clear()
            vm.sendStatsEventsForTest(
                listOf(
                    SyncListeningEventItem(
                        songTitle = "Song A",
                        artistName = "Artist A",
                        durationMs = 180_000L,
                        playedAt = "2026-12-15 12:00:00"
                    )
                )
            )
            assertTrue(transport.sentFrames.any { it is SyncFrame.StatsSync })
        }
    }

    @Test
    fun `turning localStatsOnly off sends sync_mode_query and only resumes when peer also disables statsOnly`() = runTest {
        val prefs = PrismPreferencesRepository(TestInMemorySharedPreferences(), tempFolder.root)
        prefs.setStatsOnlySync(true)
        val transport = FakeSyncTransport()
        val vm = SyncViewModel(
            transport = transport,
            preferencesRepository = prefs,
            ioDispatcher = testDispatcher
        )

        withVm(vm) {
            transport.simulateConnect("192.168.1.50", 9876, "tok-1")
            transport.emitIncoming(
                SyncFrame.HandshakeResponse(
                    isApproved = true,
                    serverDeviceName = "Studio PC",
                    sessionId = "sess-1",
                    deviceId = "desktop-uuid-1",
                    statsOnly = true
                )
            )
            assertTrue(vm.effectiveStatsOnly.value)

            // User turns localStatsOnly OFF
            transport.sentFrames.clear()
            vm.setStatsOnlySync(false)

            assertFalse(vm.localStatsOnly.value)
            assertTrue(transport.sentFrames.any { it is SyncFrame.SyncModeQuery })
            // Peer is still true -> effectiveStatsOnly remains true
            assertTrue(vm.effectiveStatsOnly.value)

            // Peer responds that its localStatsOnly is still true
            transport.emitIncoming(SyncFrame.SyncModeUpdate(statsOnly = true, senderDeviceId = "desktop-uuid-1"))
            assertTrue(vm.effectiveStatsOnly.value)
            assertEquals("Peer has Stats-Only Sync enabled", vm.statsOnlyStatusMessage.value)

            // Peer turns its localStatsOnly OFF and sends sync_mode_update { statsOnly: false }
            transport.emitIncoming(SyncFrame.SyncModeUpdate(statsOnly = false, senderDeviceId = "desktop-uuid-1"))
            assertFalse(vm.effectiveStatsOnly.value)
            assertFalse(vm.peerStatsOnly.value)
            assertNull(vm.statsOnlyStatusMessage.value)

            // Playback sync resumes
            transport.emitIncoming(
                SyncFrame.StateSync(
                    PlaybackState(
                        currentTrack = createTrack(),
                        isPlaying = true,
                        positionMs = 1_000L,
                        durationMs = 180_000L
                    )
                )
            )
            assertNotNull(vm.remotePlaybackState.value)

            // Incoming sync_mode_query replies with localStatsOnly
            transport.sentFrames.clear()
            transport.emitIncoming(SyncFrame.SyncModeQuery(senderDeviceId = "desktop-uuid-1"))
            assertTrue(
                transport.sentFrames.any {
                    it is SyncFrame.SyncModeUpdate && !it.statsOnly
                }
            )
        }
    }

    @Test
    fun `matches discovered device by stable deviceId across DHCP IP and hostname changes`() = runTest {
        val prefs = PrismPreferencesRepository(TestInMemorySharedPreferences(), tempFolder.root)
        val paired = PairedDevice(
            id = "desktop-uuid-stable-99",
            deviceId = "desktop-uuid-stable-99",
            name = "Prism Desktop (OLD-NAME)",
            host = "192.168.1.10",
            port = 9876,
            token = "secret-token-32-chars-xxxxxxxxxxxx"
        )
        prefs.savePairedDevice(paired)

        val transport = FakeSyncTransport()
        val discoveredFlow = MutableStateFlow<List<DeviceNode>>(emptyList())
        val vm = SyncViewModel(
            transport = transport,
            discoveredDevicesFlow = discoveredFlow,
            preferencesRepository = prefs,
            ioDispatcher = testDispatcher
        )

        withVm(vm) {
            // Week later: IP changed from .10 to .205 and mDNS name is Prism-Windows-NEWNAME
            discoveredFlow.value = listOf(
                DeviceNode(
                    id = "desktop-uuid-stable-99",
                    name = "Prism-Windows-NEWNAME",
                    type = DeviceType.WINDOWS_DESKTOP,
                    ipAddress = "192.168.1.205",
                    port = 9876
                )
            )

            assertNotNull(transport.lastConnectEndpoint)
            assertEquals("192.168.1.205", transport.lastConnectEndpoint?.host)
            assertEquals(9876, transport.lastConnectEndpoint?.port)
            assertEquals("secret-token-32-chars-xxxxxxxxxxxx", transport.lastConnectEndpoint?.authToken)
            assertEquals("desktop-uuid-stable-99", transport.lastConnectEndpoint?.deviceId)
            assertEquals("192.168.1.205", prefs.pairedDevices.value.first().host)
        }
    }

    @Test
    fun `re-pairing updates rotated token and server shutdown disconnect keeps auto-reconnect alive`() = runTest {
        val prefs = PrismPreferencesRepository(TestInMemorySharedPreferences(), tempFolder.root)
        prefs.savePairedDevice(
            PairedDevice(
                id = "desktop-uuid-1",
                deviceId = "desktop-uuid-1",
                name = "Studio PC",
                host = "192.168.1.50",
                port = 9876,
                token = "old-rotated-token"
            )
        )
        val transport = FakeSyncTransport()
        val vm = SyncViewModel(
            transport = transport,
            preferencesRepository = prefs,
            ioDispatcher = testDispatcher
        )

        withVm(vm) {
            // Pair via QR with new rotated token on same device/host
            vm.pairWithQrCode("prism://pair?host=192.168.1.50&port=9876&token=brand-new-token&name=Studio-PC&deviceId=desktop-uuid-1")
            transport.simulateConnect("192.168.1.50", 9876, "brand-new-token")
            transport.emitIncoming(
                SyncFrame.HandshakeResponse(
                    isApproved = true,
                    serverDeviceName = "Studio PC",
                    sessionId = "sess-2",
                    deviceId = "desktop-uuid-1"
                )
            )

            val updated = prefs.pairedDevices.value.first()
            assertEquals("brand-new-token", updated.token)

            // Server shutdown disconnect should NOT mark isManuallyDisconnected = true
            transport.emitIncoming(SyncFrame.Disconnect(reason = "server_shutdown"))
            assertFalse(vm.isManuallyDisconnected)

            // Host unpair SHOULD stop auto-reconnect and report message
            transport.simulateConnect("192.168.1.50", 9876, "brand-new-token")
            transport.emitIncoming(SyncFrame.Disconnect(reason = "host_unpaired"))
            assertTrue(vm.lastPairingError.value?.contains("unpaired", ignoreCase = true) == true)
        }
    }

    @Test
    fun `stale socket detection on foreground resume disconnects dead socket and reconnects`() = runTest {
        val prefs = PrismPreferencesRepository(TestInMemorySharedPreferences(), tempFolder.root)
        prefs.savePairedDevice(
            PairedDevice(
                id = "desktop-uuid-1",
                deviceId = "desktop-uuid-1",
                name = "Studio PC",
                host = "192.168.1.50",
                port = 9876,
                token = "valid-token"
            )
        )
        val transport = FakeSyncTransport()
        val vm = SyncViewModel(
            transport = transport,
            preferencesRepository = prefs,
            ioDispatcher = testDispatcher
        )

        withVm(vm) {
            transport.simulateConnect("192.168.1.50", 9876, "valid-token")
            transport.emitIncoming(
                SyncFrame.HandshakeResponse(
                    isApproved = true,
                    serverDeviceName = "Studio PC",
                    sessionId = "sess-1",
                    deviceId = "desktop-uuid-1"
                )
            )
            assertTrue(vm.connectionState.value is TransportConnectionState.Connected)

            // Simulate app backgrounded for a long idle period (e.g. days/week) and socket went stale
            vm.setAppForeground(false)
            transport.livenessResult = false
            transport.connectCount = 0

            vm.setAppForeground(true)

            assertTrue("Stale socket should trigger disconnect and fresh reconnect", transport.connectCount >= 1)
            assertFalse(vm.isManuallyDisconnected)
        }
    }

    @Test
    fun `DeviceEndpointResolver selectBestDiscoveredMatch prefers deviceId and rejects mismatched deviceIds`() {
        val paired = PairedDevice(
            id = "desktop-uuid-target",
            deviceId = "desktop-uuid-target",
            name = "Prism Desktop (Studio)",
            host = "192.168.1.10",
            port = 9876,
            token = "tok"
        )
        val wrongPeer = DeviceNode(
            id = "desktop-uuid-other",
            name = "Prism Desktop (Studio)", // even same name!
            type = DeviceType.WINDOWS_DESKTOP,
            ipAddress = "192.168.1.10",
            port = 9876
        )
        val rightPeer = DeviceNode(
            id = "desktop-uuid-target",
            name = "Prism-Windows-Renamed",
            type = DeviceType.WINDOWS_DESKTOP,
            ipAddress = "192.168.1.222",
            port = 9876
        )

        assertNull(DeviceEndpointResolver.selectBestDiscoveredMatch(listOf(wrongPeer), paired))
        val matched = DeviceEndpointResolver.selectBestDiscoveredMatch(listOf(wrongPeer, rightPeer), paired)
        assertNotNull(matched)
        assertEquals("192.168.1.222", matched?.ipAddress)
    }

    @Test
    fun `NsdDiscoveryManager extracts TXT records and merges updates by stable deviceId`() {
        val attrs = mapOf(
            "deviceId" to "desktop-uuid-1".toByteArray(),
            "deviceName" to "Studio Workstation".toByteArray(),
            "wsPort" to "9876".toByteArray()
        )
        val parsed = NsdDiscoveryManager.extractNodeFromNsdInfo(
            serviceName = "Prism-Windows-STUDIO",
            hostAddress = "192.168.1.77",
            servicePort = 0,
            attributes = attrs
        )
        assertNotNull(parsed)
        assertEquals("desktop-uuid-1", parsed!!.id)
        assertEquals("Studio Workstation", parsed.name)
        assertEquals("192.168.1.77", parsed.ipAddress)
        assertEquals(9876, parsed.port)

        val initial = listOf(
            DeviceNode(
                id = "desktop-uuid-1",
                name = "Studio Workstation",
                type = DeviceType.WINDOWS_DESKTOP,
                ipAddress = "192.168.1.10",
                port = 9876
            )
        )
        val merged = NsdDiscoveryManager.upsertDiscoveredNode(initial, parsed)
        assertEquals(1, merged.size)
        assertEquals("192.168.1.77", merged.first().ipAddress)
    }

    @Test
    fun `disabling statsOnly locally restores desktop routing snapshot and resumes commands immediately`() = runTest {
        val prefs = PrismPreferencesRepository(TestInMemorySharedPreferences(), tempFolder.root)
        val transport = FakeSyncTransport()
        val vm = SyncViewModel(
            transport = transport,
            preferencesRepository = prefs,
            ioDispatcher = testDispatcher
        )

        withVm(vm) {
            transport.simulateConnect("192.168.1.50", 9876, "tok-1")
            transport.emitIncoming(
                SyncFrame.HandshakeResponse(
                    isApproved = true,
                    serverDeviceName = "Studio PC",
                    sessionId = "sess-1",
                    deviceId = "desktop-uuid-1",
                    statsOnly = false
                )
            )
            // Switch output routing to Desktop-only before toggling Stats-Only Sync
            transport.emitIncoming(
                SyncFrame.OutputRoutingSync(
                    isDesktopEnabled = true,
                    isCompanionEnabled = false,
                    starredDeviceId = "desktop"
                )
            )
            assertTrue(vm.isDesktopOutputEnabled.value)
            assertFalse(vm.isLocalOutputEnabled.value)

            // Enable stats-only locally -> isolates to local playback
            vm.setStatsOnlySync(true)
            assertTrue(vm.effectiveStatsOnly.value)
            assertFalse(vm.isDesktopOutputEnabled.value)
            assertTrue(vm.isLocalOutputEnabled.value)
            assertEquals("local", vm.activeDeviceId.value)
            assertNull(vm.remotePlaybackState.value)

            // Disable stats-only locally -> restores Desktop routing snapshot immediately and requests manifest
            transport.sentFrames.clear()
            vm.setStatsOnlySync(false)

            assertFalse(vm.effectiveStatsOnly.value)
            assertTrue(vm.isDesktopOutputEnabled.value)
            assertFalse(vm.isLocalOutputEnabled.value)
            assertEquals("remote", vm.activeDeviceId.value)
            assertTrue(transport.sentFrames.any { it is SyncFrame.SyncModeUpdate && !it.statsOnly })
            assertTrue(transport.sentFrames.any { it is SyncFrame.SyncModeQuery })
            assertTrue(transport.sentFrames.any { it is SyncFrame.ManifestRequest })

            // Outbound playback commands and incoming StateSync must work immediately without restart
            transport.sentFrames.clear()
            vm.sendRemoteCommand(CommandAction.SKIP_NEXT)
            assertTrue(transport.sentFrames.any { it is SyncFrame.PlaybackCommand && it.action == CommandAction.SKIP_NEXT })

            var reconciledCount = 0
            vm.onRemoteStateReconciled = { reconciledCount++ }
            transport.emitIncoming(
                SyncFrame.StateSync(
                    PlaybackState(
                        currentTrack = createTrack(id = "t2", title = "Song B"),
                        isPlaying = true,
                        positionMs = 4_000L,
                        durationMs = 200_000L,
                        activeDeviceId = "desktop"
                    )
                )
            )
            assertEquals(1, reconciledCount)
            assertEquals("Song B", vm.remotePlaybackState.value?.currentTrack?.title)
        }
    }

    @Test
    fun `peer toggling statsOnly on and off isolates then immediately restores routing and sync`() = runTest {
        val prefs = PrismPreferencesRepository(TestInMemorySharedPreferences(), tempFolder.root)
        val transport = FakeSyncTransport()
        val vm = SyncViewModel(
            transport = transport,
            preferencesRepository = prefs,
            ioDispatcher = testDispatcher
        )

        withVm(vm) {
            transport.simulateConnect("192.168.1.50", 9876, "tok-1")
            transport.emitIncoming(
                SyncFrame.HandshakeResponse(
                    isApproved = true,
                    serverDeviceName = "Studio PC",
                    sessionId = "sess-1",
                    deviceId = "desktop-uuid-1",
                    statsOnly = false
                )
            )
            transport.emitIncoming(
                SyncFrame.OutputRoutingSync(
                    isDesktopEnabled = true,
                    isCompanionEnabled = false,
                    starredDeviceId = "desktop"
                )
            )
            assertTrue(vm.isDesktopOutputEnabled.value)

            // Peer enables stats-only mode -> isolates cleanly without leaving remote state
            transport.emitIncoming(SyncFrame.SyncModeUpdate(statsOnly = true, senderDeviceId = "desktop-uuid-1"))
            assertTrue(vm.effectiveStatsOnly.value)
            assertFalse(vm.isDesktopOutputEnabled.value)
            assertTrue(vm.isLocalOutputEnabled.value)
            assertEquals("local", vm.activeDeviceId.value)
            assertNull(vm.remotePlaybackState.value)

            // Peer disables stats-only mode -> restores desktop routing snapshot immediately
            transport.sentFrames.clear()
            transport.emitIncoming(SyncFrame.SyncModeUpdate(statsOnly = false, senderDeviceId = "desktop-uuid-1"))
            assertFalse(vm.effectiveStatsOnly.value)
            assertTrue(vm.isDesktopOutputEnabled.value)
            assertFalse(vm.isLocalOutputEnabled.value)
            assertEquals("remote", vm.activeDeviceId.value)
            assertTrue(transport.sentFrames.any { it is SyncFrame.ManifestRequest })

            // Subsequent StateSync is reconciled immediately
            var reconciledCount = 0
            vm.onRemoteStateReconciled = { reconciledCount++ }
            transport.emitIncoming(
                SyncFrame.StateSync(
                    PlaybackState(
                        currentTrack = createTrack(id = "t3", title = "Song C"),
                        isPlaying = true,
                        positionMs = 9_000L,
                        durationMs = 210_000L,
                        activeDeviceId = "desktop"
                    )
                )
            )
            assertEquals(1, reconciledCount)
            assertEquals("Song C", vm.remotePlaybackState.value?.currentTrack?.title)
        }
    }

    @Test
    fun `disabling statsOnly while disconnected stays local and triggers reconnect`() = runTest {
        val prefs = PrismPreferencesRepository(TestInMemorySharedPreferences(), tempFolder.root)
        prefs.setStatsOnlySync(true)
        prefs.savePairedDevice(
            PairedDevice(
                id = "desktop-uuid-1",
                deviceId = "desktop-uuid-1",
                name = "Studio PC",
                host = "192.168.1.50",
                port = 9876,
                token = "valid-token"
            )
        )
        val transport = FakeSyncTransport()
        val vm = SyncViewModel(
            transport = transport,
            preferencesRepository = prefs,
            ioDispatcher = testDispatcher
        )

        withVm(vm) {
            assertTrue(vm.effectiveStatsOnly.value)
            transport.disconnect()
            transport.connectCount = 0

            vm.setStatsOnlySync(false)

            assertFalse(vm.effectiveStatsOnly.value)
            assertFalse(vm.isDesktopOutputEnabled.value)
            assertTrue(vm.isLocalOutputEnabled.value)
            assertEquals("local", vm.activeDeviceId.value)
            assertTrue("Exiting stats-only while disconnected should attempt reconnect", transport.connectCount >= 1)
        }
    }

    @Test
    fun `UdpLanDiscovery probeLanPeers discovers desktop responder over loopback UDP`() = runTest {
        val responder = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        val testPort = responder.localPort
        val responderJob = launch(Dispatchers.IO) {
            try {
                val buf = ByteArray(1024)
                val pkt = DatagramPacket(buf, buf.size)
                responder.soTimeout = 2000
                responder.receive(pkt)
                val responseJson = """{"magic":"${PrismUdpDiscoveryPacket.MAGIC_V1}","deviceId":"desktop-uuid-udp","deviceName":"Prism Desktop (UDP)","wsPort":9876,"platform":"desktop"}"""
                val replyBytes = responseJson.toByteArray(Charsets.UTF_8)
                responder.send(DatagramPacket(replyBytes, replyBytes.size, pkt.address, pkt.port))
            } finally {
                responder.close()
            }
        }

        val peers = UdpLanDiscovery.probeLanPeers(
            localDeviceId = "android-uuid-test",
            localDeviceName = "Test Android",
            timeoutMs = 1500L,
            targetPort = testPort,
            targetAddresses = listOf(InetAddress.getByName("127.0.0.1"))
        )
        responderJob.join()

        assertEquals(1, peers.size)
        assertEquals("desktop-uuid-udp", peers.first().id)
        assertEquals("127.0.0.1", peers.first().ipAddress)
        assertEquals(9876, peers.first().port)
    }
}

private class FakeSyncTransport : SyncTransport {
    override val transportId: String = "FAKE_WS"
    private val _connectionState = MutableStateFlow<TransportConnectionState>(TransportConnectionState.Disconnected)
    override val connectionState: StateFlow<TransportConnectionState> = _connectionState.asStateFlow()

    private val _incomingFrames = MutableSharedFlow<SyncFrame>(extraBufferCapacity = 64)
    override val incomingFrames: SharedFlow<SyncFrame> = _incomingFrames.asSharedFlow()

    val sentFrames = mutableListOf<SyncFrame>()
    var lastConnectEndpoint: ConnectionEndpoint? = null
    var connectCount: Int = 0
    var livenessResult: Boolean = true

    override suspend fun connect(endpoint: ConnectionEndpoint): Result<Unit> {
        lastConnectEndpoint = endpoint
        connectCount++
        _connectionState.value = TransportConnectionState.Connecting("ws://${endpoint.host}:${endpoint.port}/prism-sync")
        return Result.success(Unit)
    }

    fun simulateConnect(host: String, port: Int, token: String?) {
        _connectionState.value = TransportConnectionState.Connected(
            peerName = "Prism Desktop ($host)",
            endpoint = "ws://$host:$port/prism-sync"
        )
    }

    suspend fun emitIncoming(frame: SyncFrame) {
        _incomingFrames.emit(frame)
    }

    override suspend fun sendFrame(frame: SyncFrame): Result<Unit> {
        sentFrames.add(frame)
        return Result.success(Unit)
    }

    override suspend fun verifyLiveness(timeoutMs: Long): Boolean {
        return livenessResult
    }

    override suspend fun disconnect() {
        _connectionState.value = TransportConnectionState.Disconnected
    }
}

private class TestInMemorySharedPreferences : SharedPreferences {
    private val data = LinkedHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = HashMap(data)
    override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (data[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
    override fun contains(key: String?): Boolean = data.containsKey(key)
    override fun edit(): SharedPreferences.Editor = EditorImpl()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    private inner class EditorImpl : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private var clearAll = false

        override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values?.toSet() }
        override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
        override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
        override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
        override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
        override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
        override fun clear() = apply { clearAll = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            if (clearAll) data.clear()
            for ((k, v) in pending) if (v == null) data.remove(k) else data[k] = v
        }
    }
}
