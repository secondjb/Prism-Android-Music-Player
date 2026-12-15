package com.secondjb.prism.core.sync.discovery

import android.util.Log
import com.secondjb.prism.domain.model.DeviceNode
import com.secondjb.prism.domain.model.DeviceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

@Serializable
data class PrismUdpDiscoveryPacket(
    val magic: String = MAGIC_V1,
    val deviceId: String = "",
    val deviceName: String = "",
    val wsPort: Int = 9876,
    val platform: String = "android",
    val type: String? = null
) {
    companion object {
        const val MAGIC_V1 = "prism-discover-v1"
        const val PORT = 45872
    }
}

/**
 * Lightweight UDP LAN discovery fallback on port 45872.
 * Complements mDNS/DNS-SD when routers, firewalls, or Windows sleep/wake drop multicast DNS.
 */
object UdpLanDiscovery {
    private const val TAG = "PrismUdpDiscovery"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true }

    fun encodeProbePacket(deviceId: String, deviceName: String): String {
        return json.encodeToString(
            PrismUdpDiscoveryPacket(
                magic = PrismUdpDiscoveryPacket.MAGIC_V1,
                deviceId = deviceId,
                deviceName = deviceName,
                wsPort = 0,
                platform = "android"
            )
        )
    }

    fun parseDiscoveryPacket(
        rawPayload: String,
        senderIp: String,
        selfDeviceId: String? = null
    ): DeviceNode? {
        if (rawPayload.isBlank() || senderIp.isBlank()) return null
        val packet = try {
            json.decodeFromString<PrismUdpDiscoveryPacket>(rawPayload.trim())
        } catch (_: Exception) {
            return null
        }

        if (packet.magic != PrismUdpDiscoveryPacket.MAGIC_V1) return null
        if (!selfDeviceId.isNullOrBlank() && packet.deviceId == selfDeviceId) return null

        val isDesktop = packet.platform.equals("desktop", ignoreCase = true)
        if (!isDesktop && packet.wsPort <= 0) {
            // Ignore Android client probes that do not host a WebSocket server
            return null
        }

        val resolvedPort = when {
            packet.wsPort in 1..65535 -> packet.wsPort
            isDesktop -> 9876
            else -> return null
        }

        val stableId = packet.deviceId.trim().takeIf { it.isNotEmpty() } ?: "$senderIp:$resolvedPort"
        val displayName = packet.deviceName.trim().ifBlank { "Prism Desktop" }

        return DeviceNode(
            id = stableId,
            name = displayName,
            type = if (isDesktop) DeviceType.WINDOWS_DESKTOP else DeviceType.ANDROID,
            ipAddress = senderIp,
            port = resolvedPort
        )
    }

    fun collectBroadcastAddresses(): List<InetAddress> {
        val addresses = LinkedHashSet<InetAddress>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList() ?: emptyList()
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                for (ifaceAddr in intf.interfaceAddresses) {
                    val broadcast = ifaceAddr.broadcast
                    if (broadcast != null && !broadcast.isLoopbackAddress) {
                        addresses.add(broadcast)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to enumerate interface broadcast addresses: ${e.message}")
        }
        try {
            addresses.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {}
        return addresses.toList()
    }

    suspend fun probeLanPeers(
        localDeviceId: String,
        localDeviceName: String = "Prism Android",
        timeoutMs: Long = 950L,
        targetPort: Int = PrismUdpDiscoveryPacket.PORT,
        targetAddresses: List<InetAddress> = emptyList(),
        onPeerFound: ((DeviceNode) -> Unit)? = null
    ): List<DeviceNode> = withContext(Dispatchers.IO) {
        val discovered = LinkedHashMap<String, DeviceNode>()
        val probeBytes = encodeProbePacket(localDeviceId, localDeviceName).toByteArray(Charsets.UTF_8)
        val destinations = targetAddresses.ifEmpty { collectBroadcastAddresses() }

        var probeSocket: DatagramSocket? = null
        var listenerSocket: DatagramSocket? = null
        try {
            probeSocket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 200
            }

            // Also bind port 45872 if free so broadcast replies (not just unicast replies) are caught
            listenerSocket = try {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 200
                    bind(InetSocketAddress(targetPort))
                }
            } catch (_: Exception) {
                null
            }

            fun sendProbeBurst() {
                for (addr in destinations) {
                    try {
                        val packet = DatagramPacket(probeBytes, probeBytes.size, addr, targetPort)
                        probeSocket.send(packet)
                    } catch (_: Exception) {}
                }
            }

            val incoming = Channel<DeviceNode>(Channel.UNLIMITED)
            coroutineScope {
                val recvJobs = listOfNotNull(probeSocket, listenerSocket).map { sock ->
                    launch(Dispatchers.IO) {
                        val buf = ByteArray(2048)
                        while (isActive && !sock.isClosed) {
                            try {
                                val pkt = DatagramPacket(buf, buf.size)
                                sock.receive(pkt)
                                val senderIp = pkt.address?.hostAddress ?: continue
                                val raw = String(pkt.data, pkt.offset, pkt.length, Charsets.UTF_8)
                                val node = parseDiscoveryPacket(raw, senderIp, localDeviceId)
                                if (node != null) {
                                    incoming.trySend(node)
                                }
                            } catch (_: SocketTimeoutException) {
                                // Loop until overall timeout cancels us
                            } catch (_: Exception) {
                                break
                            }
                        }
                    }
                }

                val senderJob = launch(Dispatchers.IO) {
                    sendProbeBurst()
                    delay(200L)
                    if (isActive) {
                        sendProbeBurst()
                    }
                }

                withTimeoutOrNull(timeoutMs) {
                    for (node in incoming) {
                        val isNewOrUpdated = discovered[node.id]?.let {
                            it.ipAddress != node.ipAddress || it.port != node.port || it.name != node.name
                        } ?: true
                        discovered[node.id] = node
                        if (isNewOrUpdated) {
                            onPeerFound?.invoke(node)
                        }
                    }
                }

                senderJob.cancel()
                recvJobs.forEach { it.cancel() }
                incoming.close()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "UDP discovery probe failed: ${e.message}")
        } finally {
            try { probeSocket?.close() } catch (_: Exception) {}
            try { listenerSocket?.close() } catch (_: Exception) {}
        }

        discovered.values.toList()
    }
}

/**
 * Active UDP listener + periodic probe broadcaster running during discovery bursts.
 */
class UdpDiscoveryListener(
    private val localDeviceIdProvider: () -> String,
    private val localDeviceName: String = "Prism Android",
    private val port: Int = PrismUdpDiscoveryPacket.PORT,
    private val onPeerDiscovered: (DeviceNode) -> Unit
) {
    private var listenJob: Job? = null
    @Volatile
    private var listenerSocket: DatagramSocket? = null
    @Volatile
    private var probeSocket: DatagramSocket? = null

    fun start(scope: CoroutineScope) {
        if (listenJob?.isActive == true) return
        listenJob = scope.launch(Dispatchers.IO) {
            var boundSocket: DatagramSocket? = null
            var senderSocket: DatagramSocket? = null
            try {
                boundSocket = try {
                    DatagramSocket(null).apply {
                        reuseAddress = true
                        broadcast = true
                        soTimeout = 500
                        bind(InetSocketAddress(port))
                    }
                } catch (_: Exception) {
                    null
                }
                listenerSocket = boundSocket

                senderSocket = DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 500
                }
                probeSocket = senderSocket

                val probeJob = launch(Dispatchers.IO) {
                    while (isActive) {
                        val deviceId = localDeviceIdProvider()
                        val bytes = UdpLanDiscovery.encodeProbePacket(deviceId, localDeviceName)
                            .toByteArray(Charsets.UTF_8)
                        for (addr in UdpLanDiscovery.collectBroadcastAddresses()) {
                            try {
                                senderSocket.send(DatagramPacket(bytes, bytes.size, addr, port))
                            } catch (_: Exception) {}
                        }
                        delay(2_500L)
                    }
                }

                val listenJobs = listOfNotNull(boundSocket, senderSocket).map { sock ->
                    launch(Dispatchers.IO) {
                        val buf = ByteArray(2048)
                        while (isActive && !sock.isClosed) {
                            try {
                                val pkt = DatagramPacket(buf, buf.size)
                                sock.receive(pkt)
                                val senderIp = pkt.address?.hostAddress ?: continue
                                val raw = String(pkt.data, pkt.offset, pkt.length, Charsets.UTF_8)
                                val node = UdpLanDiscovery.parseDiscoveryPacket(
                                    rawPayload = raw,
                                    senderIp = senderIp,
                                    selfDeviceId = localDeviceIdProvider()
                                )
                                if (node != null) {
                                    onPeerDiscovered(node)
                                }
                            } catch (_: SocketTimeoutException) {
                                // Continue polling while active
                            } catch (_: Exception) {
                                break
                            }
                        }
                    }
                }

                probeJob.join()
                listenJobs.forEach { it.join() }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w("PrismUdpListener", "UDP listener error: ${e.message}")
            } finally {
                try { boundSocket?.close() } catch (_: Exception) {}
                try { senderSocket?.close() } catch (_: Exception) {}
                listenerSocket = null
                probeSocket = null
            }
        }
    }

    fun stop() {
        listenJob?.cancel()
        listenJob = null
        try { listenerSocket?.close() } catch (_: Exception) {}
        try { probeSocket?.close() } catch (_: Exception) {}
        listenerSocket = null
        probeSocket = null
    }
}
