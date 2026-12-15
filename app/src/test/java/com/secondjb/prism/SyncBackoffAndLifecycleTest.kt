package com.secondjb.prism

import com.secondjb.prism.core.data.PairedDevice
import com.secondjb.prism.core.data.PrismPreferencesRepository
import com.secondjb.prism.core.sync.protocol.SyncFrame
import com.secondjb.prism.core.sync.transport.ConnectionEndpoint
import com.secondjb.prism.core.sync.transport.LanWebSocketSyncTransport
import com.secondjb.prism.core.sync.transport.SyncTransport
import com.secondjb.prism.core.sync.transport.TransportConnectionState
import com.secondjb.prism.ui.screens.sync.SyncViewModel
import com.secondjb.prism.ui.screens.sync.computeReconnectDelayMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@OptIn(ExperimentalCoroutinesApi::class)
class SyncBackoffAndLifecycleTest {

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

    @Test
    fun `computeReconnectDelayMs applies exponential backoff capped at 30 seconds`() {
        assertEquals(3_500L, computeReconnectDelayMs(-1))
        assertEquals(3_500L, computeReconnectDelayMs(0))
        assertEquals(7_000L, computeReconnectDelayMs(1))
        assertEquals(14_000L, computeReconnectDelayMs(2))
        assertEquals(28_000L, computeReconnectDelayMs(3))
        assertEquals(30_000L, computeReconnectDelayMs(4))
        assertEquals(30_000L, computeReconnectDelayMs(10))
    }

    @Test
    fun `LanWebSocketSyncTransport stays Connecting until HandshakeResponse approves and updates to Connected`() = runBlocking {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val receivedHandshake = StringBuilder()
        val serverThread = thread(isDaemon = true) {
            server.use { srv ->
                srv.accept().use { sock ->
                    val input = sock.getInputStream()
                    val output = sock.getOutputStream()
                    val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
                    var wsKey = ""
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Sec-WebSocket-Key:", ignoreCase = true)) {
                            wsKey = line.substringAfter(':').trim()
                        }
                    }
                    val accept = Base64.getEncoder().encodeToString(
                        MessageDigest.getInstance("SHA-1")
                            .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.UTF_8))
                    )
                    val httpResp = "HTTP/1.1 101 Switching Protocols\r\n" +
                        "Upgrade: websocket\r\n" +
                        "Connection: Upgrade\r\n" +
                        "Sec-WebSocket-Accept: $accept\r\n\r\n"
                    output.write(httpResp.toByteArray(Charsets.UTF_8))
                    output.flush()

                    // Read client's handshake_req frame
                    val clientMsg = readSingleWsTextFrame(input)
                    receivedHandshake.append(clientMsg)

                    // Reply with handshake_resp approval
                    val respJson = """{"type":"handshake_resp","isApproved":true,"serverDeviceName":"Loopback PC","sessionId":"s1","deviceId":"desktop-uuid-loopback","statsOnly":false}"""
                    writeWsTextFrame(output, respJson)

                    // Wait for liveness query if sent
                    val second = readSingleWsTextFrame(input)
                    if (second.contains("sync_mode_query")) {
                        writeWsTextFrame(output, """{"type":"sync_mode_update","statsOnly":false,"senderDeviceId":"desktop-uuid-loopback"}""")
                    }
                    Thread.sleep(200)
                }
            }
        }

        val client = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
        val transport = LanWebSocketSyncTransport(client = client, handshakeTimeoutMs = 3_000L)
        try {
            transport.connect(
                ConnectionEndpoint(
                    host = "127.0.0.1",
                    port = server.localPort,
                    authToken = "tok-loop",
                    localDeviceId = "android-uuid-loop",
                    localDeviceName = "Test Phone",
                    localStatsOnly = true
                )
            )

            val deadline = System.currentTimeMillis() + 3_000L
            while (transport.connectionState.value !is TransportConnectionState.Connected && System.currentTimeMillis() < deadline) {
                Thread.sleep(25)
            }

            assertTrue(transport.connectionState.value is TransportConnectionState.Connected)
            assertTrue(receivedHandshake.toString().contains("android-uuid-loop"))
            assertTrue(receivedHandshake.toString().contains("\"statsOnly\":true"))
            assertTrue(transport.verifyLiveness(timeoutMs = 2_000L))
        } finally {
            transport.disconnect()
            serverThread.join(1_000)
        }
    }

    @Test
    fun `LanWebSocketSyncTransport rejects unapproved handshake without falsely entering Connected`() = runBlocking {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(isDaemon = true) {
            server.use { srv ->
                srv.accept().use { sock ->
                    val input = sock.getInputStream()
                    val output = sock.getOutputStream()
                    val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
                    var wsKey = ""
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Sec-WebSocket-Key:", ignoreCase = true)) {
                            wsKey = line.substringAfter(':').trim()
                        }
                    }
                    val accept = Base64.getEncoder().encodeToString(
                        MessageDigest.getInstance("SHA-1")
                            .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.UTF_8))
                    )
                    output.write(
                        ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n")
                            .toByteArray(Charsets.UTF_8)
                    )
                    output.flush()
                    readSingleWsTextFrame(input)
                    writeWsTextFrame(
                        output,
                        """{"type":"handshake_resp","isApproved":false,"serverDeviceName":"Loopback PC","sessionId":""}"""
                    )
                    Thread.sleep(200)
                }
            }
        }

        val client = OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).build()
        val transport = LanWebSocketSyncTransport(client = client, handshakeTimeoutMs = 3_000L)
        try {
            transport.connect(ConnectionEndpoint(host = "127.0.0.1", port = server.localPort, authToken = "wrong-token"))
            val deadline = System.currentTimeMillis() + 3_000L
            while (transport.connectionState.value !is TransportConnectionState.Error && System.currentTimeMillis() < deadline) {
                Thread.sleep(25)
            }
            assertTrue(transport.connectionState.value is TransportConnectionState.Error)
        } finally {
            transport.disconnect()
            serverThread.join(1_000)
        }
    }

    @Test
    fun `rejected token prevents repeated auto-connect loops until user re-pairs`() = runTest {
        val prefs = PrismPreferencesRepository(LifecycleInMemorySharedPreferences(), tempFolder.root)
        prefs.savePairedDevice(
            PairedDevice(
                id = "desktop-uuid-1",
                deviceId = "desktop-uuid-1",
                name = "Studio PC",
                host = "192.168.1.50",
                port = 9876,
                token = "stale-token"
            )
        )
        val transport = CountingSyncTransport()
        val vm = SyncViewModel(
            transport = transport,
            preferencesRepository = prefs,
            ioDispatcher = testDispatcher
        )
        try {
            assertEquals(1, transport.connectCount)
            transport.emitIncoming(
                SyncFrame.HandshakeResponse(
                    isApproved = false,
                    serverDeviceName = "Studio PC",
                    sessionId = ""
                )
            )
            assertFalse(vm.lastPairingError.value.isNullOrBlank())

            // Resuming foreground should NOT keep hammering with the rejected token
            vm.setAppForeground(false)
            vm.setAppForeground(true)
            assertEquals(1, transport.connectCount)

            // Re-pairing via QR clears rejection and connects immediately
            vm.pairWithQrCode("prism://pair?host=192.168.1.50&port=9876&token=fresh-token&name=Studio-PC&deviceId=desktop-uuid-1")
            assertEquals(2, transport.connectCount)
        } finally {
            vm.cleanup()
        }
    }

    private fun readSingleWsTextFrame(input: InputStream): String {
        val b0 = input.read()
        if (b0 == -1) return ""
        val b1 = input.read()
        if (b1 == -1) return ""
        val masked = (b1 and 0x80) != 0
        var len = b1 and 0x7F
        if (len == 126) {
            len = ((input.read() and 0xFF) shl 8) or (input.read() and 0xFF)
        }
        val mask = if (masked) ByteArray(4) { input.read().toByte() } else null
        val payload = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = input.read(payload, read, len - read)
            if (n <= 0) break
            read += n
        }
        if (mask != null) {
            for (i in 0 until read) {
                payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            }
        }
        return String(payload, 0, read, Charsets.UTF_8)
    }

    private fun writeWsTextFrame(output: java.io.OutputStream, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        out.write(0x81) // FIN + Text
        if (bytes.size < 126) {
            out.write(bytes.size)
        } else {
            out.write(126)
            out.write((bytes.size shr 8) and 0xFF)
            out.write(bytes.size and 0xFF)
        }
        out.write(bytes)
        output.write(out.toByteArray())
        output.flush()
    }
}

private class CountingSyncTransport : SyncTransport {
    override val transportId: String = "COUNTING"
    private val _state = MutableStateFlow<TransportConnectionState>(TransportConnectionState.Disconnected)
    override val connectionState = _state.asStateFlow()
    private val _frames = MutableSharedFlow<SyncFrame>(extraBufferCapacity = 16)
    override val incomingFrames = _frames.asSharedFlow()
    var connectCount = 0

    override suspend fun connect(endpoint: ConnectionEndpoint): Result<Unit> {
        connectCount++
        _state.value = TransportConnectionState.Connecting("ws://${endpoint.host}:${endpoint.port}/prism-sync")
        return Result.success(Unit)
    }

    suspend fun emitIncoming(frame: SyncFrame) {
        _frames.emit(frame)
    }

    override suspend fun sendFrame(frame: SyncFrame): Result<Unit> = Result.success(Unit)
    override suspend fun disconnect() {
        _state.value = TransportConnectionState.Disconnected
    }
}

private class LifecycleInMemorySharedPreferences : android.content.SharedPreferences {
    private val data = LinkedHashMap<String, Any?>()
    override fun getAll(): MutableMap<String, *> = HashMap(data)
    override fun getString(key: String?, defValue: String?) = data[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?) = (data[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int) = data[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long) = data[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float) = data[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean) = data[key] as? Boolean ?: defValue
    override fun contains(key: String?) = data.containsKey(key)
    override fun edit(): android.content.SharedPreferences.Editor = EditorImpl()
    override fun registerOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
    private inner class EditorImpl : android.content.SharedPreferences.Editor {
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
