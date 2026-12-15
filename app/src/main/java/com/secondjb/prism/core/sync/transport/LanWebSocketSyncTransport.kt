package com.secondjb.prism.core.sync.transport

import android.util.Log
import com.secondjb.prism.core.network.PrismHttpClient
import com.secondjb.prism.core.sync.protocol.SyncFrame
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.atomic.AtomicLong

/**
 * Local Area Network WebSocket transport implementation of SyncTransport.
 * Establishes real-time bi-directional synchronization with handshake verification,
 * race-free connection generations, and active liveness verification on wake.
 */
class LanWebSocketSyncTransport(
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    private val client: OkHttpClient = PrismHttpClient.webSocketClient,
    private val handshakeTimeoutMs: Long = 6_000L
) : SyncTransport {

    override val transportId: String = "LAN_WEBSOCKET"

    private val _connectionState = MutableStateFlow<TransportConnectionState>(TransportConnectionState.Disconnected)
    override val connectionState: StateFlow<TransportConnectionState> = _connectionState.asStateFlow()

    private val _incomingFrames = MutableSharedFlow<SyncFrame>(extraBufferCapacity = 64)
    override val incomingFrames: SharedFlow<SyncFrame> = _incomingFrames.asSharedFlow()

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true }
    private val incomingChannel = Channel<SyncFrame>(Channel.UNLIMITED)
    private val connectionGeneration = AtomicLong(0L)
    private val socketLock = Any()

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var handshakeTimeoutJob: Job? = null

    @Volatile
    private var currentLocalDeviceId: String? = null

    @Volatile
    private var peerSupportsSyncModeProtocol: Boolean = false

    @Volatile
    private var pendingLivenessProbe: CompletableDeferred<Boolean>? = null

    init {
        scope.launch {
            for (frame in incomingChannel) {
                _incomingFrames.emit(frame)
            }
        }
    }

    override suspend fun connect(endpoint: ConnectionEndpoint): Result<Unit> = runCatching {
        closeActiveSocket(sendDisconnectFrame = false, resetStateToDisconnected = false)

        val attemptId = connectionGeneration.incrementAndGet()
        currentLocalDeviceId = endpoint.localDeviceId
        peerSupportsSyncModeProtocol = false

        val url = "ws://${endpoint.host}:${endpoint.port}/prism-sync"
        Log.i("PrismSync", "Initiating WebSocket connection to $url with token: ${endpoint.authToken?.take(6)}...")
        _connectionState.value = TransportConnectionState.Connecting(url)

        val request = Request.Builder()
            .url(url)
            .apply {
                if (!endpoint.authToken.isNullOrBlank()) {
                    addHeader("X-Prism-Auth-Token", endpoint.authToken)
                }
            }
            .build()

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (attemptId != connectionGeneration.get()) {
                    webSocket.cancel()
                    return
                }
                synchronized(socketLock) {
                    if (attemptId != connectionGeneration.get()) {
                        webSocket.cancel()
                        return
                    }
                    activeWebSocket = webSocket
                }
                Log.i("PrismSync", "WebSocket opened to $url (HTTP ${response.code}); awaiting handshake approval")
                scheduleHandshakeTimeout(attemptId, webSocket)
                scope.launch {
                    val handshake = SyncFrame.HandshakeRequest(
                        clientToken = endpoint.authToken ?: "",
                        deviceName = endpoint.localDeviceName?.takeIf { it.isNotBlank() } ?: "Prism Android Companion",
                        deviceId = endpoint.localDeviceId,
                        statsOnly = endpoint.localStatsOnly
                    )
                    sendFrame(handshake)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (attemptId != connectionGeneration.get()) return
                pendingLivenessProbe?.complete(true)
                try {
                    val frame = json.decodeFromString<SyncFrame>(text)
                    Log.d("PrismSync", "Received sync frame: ${frame::class.simpleName}")
                    when (frame) {
                        is SyncFrame.HandshakeResponse -> {
                            handshakeTimeoutJob?.cancel()
                            handshakeTimeoutJob = null
                            if (frame.statsOnly != null || frame.deviceId != null) {
                                peerSupportsSyncModeProtocol = true
                            }
                            if (frame.isApproved) {
                                _connectionState.value = TransportConnectionState.Connected(
                                    peerName = frame.serverDeviceName.ifBlank { "Prism Desktop (${endpoint.host})" },
                                    endpoint = url
                                )
                                incomingChannel.trySend(frame)
                            } else {
                                _connectionState.value = TransportConnectionState.Error(
                                    "Pairing rejected by desktop: invalid or rotated token"
                                )
                                incomingChannel.trySend(frame)
                                connectionGeneration.incrementAndGet()
                                closeSocketQuietly(webSocket, sendDisconnectFrame = false, code = 1000, reason = "Auth rejected")
                            }
                        }
                        is SyncFrame.SyncModeUpdate, is SyncFrame.SyncModeQuery -> {
                            peerSupportsSyncModeProtocol = true
                            incomingChannel.trySend(frame)
                        }
                        else -> incomingChannel.trySend(frame)
                    }
                } catch (e: Exception) {
                    Log.e("PrismSync", "Failed to deserialize frame: ${e.message}", e)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (attemptId != connectionGeneration.get()) return
                handshakeTimeoutJob?.cancel()
                handshakeTimeoutJob = null
                pendingLivenessProbe?.complete(false)
                synchronized(socketLock) {
                    if (activeWebSocket === webSocket) {
                        activeWebSocket = null
                    }
                }
                Log.w("PrismSync", "WebSocket closed ($code: $reason)")
                if (_connectionState.value !is TransportConnectionState.Error) {
                    _connectionState.value = TransportConnectionState.Disconnected
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (attemptId != connectionGeneration.get()) return
                handshakeTimeoutJob?.cancel()
                handshakeTimeoutJob = null
                pendingLivenessProbe?.complete(false)
                synchronized(socketLock) {
                    if (activeWebSocket === webSocket) {
                        activeWebSocket = null
                    }
                }
                val msg = t.message ?: "Connection failed"
                Log.e("PrismSync", "WebSocket failure connecting to $url: $msg (HTTP ${response?.code})", t)
                _connectionState.value = TransportConnectionState.Error(msg)
            }
        }

        val socket = client.newWebSocket(request, listener)
        synchronized(socketLock) {
            if (attemptId == connectionGeneration.get()) {
                activeWebSocket = socket
            } else {
                socket.cancel()
            }
        }
    }

    private fun scheduleHandshakeTimeout(attemptId: Long, webSocket: WebSocket) {
        handshakeTimeoutJob?.cancel()
        handshakeTimeoutJob = scope.launch {
            delay(handshakeTimeoutMs)
            if (attemptId == connectionGeneration.get() && _connectionState.value is TransportConnectionState.Connecting) {
                Log.w("PrismSync", "Handshake timed out after ${handshakeTimeoutMs}ms")
                _connectionState.value = TransportConnectionState.Error("Handshake timed out")
                connectionGeneration.incrementAndGet()
                closeSocketQuietly(webSocket, sendDisconnectFrame = false, code = 1001, reason = "Handshake timeout")
            }
        }
    }

    override suspend fun sendFrame(frame: SyncFrame): Result<Unit> = runCatching {
        val ws = activeWebSocket ?: throw IllegalStateException("Failed to send frame over WebSocket: transport disconnected")
        val serialized = json.encodeToString(frame)
        val sent = ws.send(serialized)
        if (!sent) {
            throw IllegalStateException("Failed to send frame over WebSocket: transport disconnected")
        }
    }

    override suspend fun verifyLiveness(timeoutMs: Long): Boolean {
        val ws = activeWebSocket
        if (ws == null || _connectionState.value !is TransportConnectionState.Connected) {
            return false
        }

        val deferred = CompletableDeferred<Boolean>()
        pendingLivenessProbe = deferred

        val probeResult = sendFrame(SyncFrame.SyncModeQuery(senderDeviceId = currentLocalDeviceId))
        if (probeResult.isFailure) {
            pendingLivenessProbe = null
            closeActiveSocket(sendDisconnectFrame = false, resetStateToDisconnected = true)
            return false
        }

        if (!peerSupportsSyncModeProtocol) {
            // Legacy peers silently ignore sync_mode_query; successful socket queue means stream is open
            pendingLivenessProbe = null
            return true
        }

        val alive = withTimeoutOrNull(timeoutMs) {
            deferred.await()
        } ?: false
        pendingLivenessProbe = null

        if (!alive) {
            Log.w("PrismSync", "Liveness check timed out; tearing down stale WebSocket")
            closeActiveSocket(sendDisconnectFrame = false, resetStateToDisconnected = true)
        }
        return alive
    }

    override suspend fun disconnect() {
        closeActiveSocket(sendDisconnectFrame = true, resetStateToDisconnected = true)
    }

    private fun closeActiveSocket(sendDisconnectFrame: Boolean, resetStateToDisconnected: Boolean) {
        connectionGeneration.incrementAndGet()
        handshakeTimeoutJob?.cancel()
        handshakeTimeoutJob = null
        pendingLivenessProbe?.complete(false)
        pendingLivenessProbe = null

        val socketToClose = synchronized(socketLock) {
            val s = activeWebSocket
            activeWebSocket = null
            s
        }
        if (socketToClose != null) {
            closeSocketQuietly(socketToClose, sendDisconnectFrame = sendDisconnectFrame)
        }
        if (resetStateToDisconnected) {
            _connectionState.value = TransportConnectionState.Disconnected
        }
    }

    private fun closeSocketQuietly(
        webSocket: WebSocket,
        sendDisconnectFrame: Boolean,
        code: Int = 1000,
        reason: String = "User disconnected"
    ) {
        if (sendDisconnectFrame) {
            try {
                webSocket.send("""{"type":"disconnect","reason":"user_disconnect"}""")
            } catch (_: Exception) {}
        }
        try {
            webSocket.close(code, reason)
        } catch (_: Exception) {}
        try {
            webSocket.cancel()
        } catch (_: Exception) {}
    }
}
