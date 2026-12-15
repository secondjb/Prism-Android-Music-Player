package com.secondjb.prism.core.sync.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.secondjb.prism.core.data.PairedDevice
import com.secondjb.prism.core.sync.transport.ConnectionEndpoint
import com.secondjb.prism.domain.model.DeviceNode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import kotlin.coroutines.resume

/**
 * Auto-healing endpoint resolver that finds paired Prism devices across restarts and DHCP IP changes.
 * 1. Matches already-discovered mDNS / UDP peers by stable deviceId first.
 * 2. Probes the last-known cached IP in parallel with an active UDP port-45872 LAN discovery probe.
 * 3. Checks updated mDNS discoveries.
 * 4. Falls back to bounded local subnet TCP scanning only if multicast and UDP broadcast are blocked.
 */
class DeviceEndpointResolver(
    private val context: Context,
    private val discoveryManager: NsdDiscoveryManager? = null,
    private val localDeviceIdProvider: () -> String = { "" },
    private val localDeviceName: String = "Prism Android"
) {
    suspend fun resolveEndpoint(
        device: PairedDevice,
        onEndpointUpdated: (suspend (host: String, port: Int, deviceId: String?) -> Unit)? = null
    ): ConnectionEndpoint? = withContext(Dispatchers.IO) {
        val candidatePorts = listOfNotNull(
            device.port.takeIf { it > 0 },
            9876.takeIf { it != device.port },
            8765.takeIf { it != device.port && it != 9876 }
        )

        // 0. Loopback USB ADB reverse fast-path
        if (device.host == "127.0.0.1" || device.host == "localhost") {
            for (port in candidatePorts) {
                if (isReachable(device.host, port, timeoutMs = 600)) {
                    return@withContext ConnectionEndpoint(
                        host = device.host,
                        port = port,
                        authToken = device.token,
                        deviceId = device.deviceId
                    )
                }
            }
            return@withContext null
        }

        // 1. Check already-discovered mDNS / UDP peers first (matched by stable deviceId before name)
        val initialMatch = selectBestDiscoveredMatch(
            nodes = discoveryManager?.discoveredDevices?.value ?: emptyList(),
            device = device
        )
        if (initialMatch != null && isReachable(initialMatch.ipAddress, initialMatch.port, timeoutMs = 750)) {
            val resolvedId = initialMatch.id.takeIf { !it.contains(':') } ?: device.deviceId
            if (initialMatch.ipAddress != device.host || initialMatch.port != device.port || resolvedId != device.deviceId) {
                onEndpointUpdated?.invoke(initialMatch.ipAddress, initialMatch.port, resolvedId)
            }
            return@withContext ConnectionEndpoint(
                host = initialMatch.ipAddress,
                port = initialMatch.port,
                authToken = device.token,
                deviceId = resolvedId
            )
        }

        // 2. Run optimistic cached IP check IN PARALLEL with active UDP 45872 discovery probe
        val (cachedReachablePort, udpDiscoveredNodes) = coroutineScope {
            val cachedJob = async {
                if (device.host.isNotBlank()) {
                    candidatePorts.firstOrNull { port -> isReachable(device.host, port, timeoutMs = 750) }
                } else {
                    null
                }
            }
            val udpJob = async {
                UdpLanDiscovery.probeLanPeers(
                    localDeviceId = localDeviceIdProvider(),
                    localDeviceName = localDeviceName,
                    timeoutMs = 950L,
                    onPeerFound = { node -> discoveryManager?.recordDiscoveredNode(node) }
                )
            }
            cachedJob.await() to udpJob.await()
        }

        // Prefer a deviceId-verified UDP discovery result if it reports an updated IP/port
        val udpMatch = selectBestDiscoveredMatch(udpDiscoveredNodes, device)
        if (udpMatch != null && isReachable(udpMatch.ipAddress, udpMatch.port, timeoutMs = 750)) {
            val resolvedId = udpMatch.id.takeIf { !it.contains(':') } ?: device.deviceId
            Log.i(TAG, "Resolved ${device.name} via UDP LAN probe at ${udpMatch.ipAddress}:${udpMatch.port}")
            if (udpMatch.ipAddress != device.host || udpMatch.port != device.port || resolvedId != device.deviceId) {
                onEndpointUpdated?.invoke(udpMatch.ipAddress, udpMatch.port, resolvedId)
            }
            return@withContext ConnectionEndpoint(
                host = udpMatch.ipAddress,
                port = udpMatch.port,
                authToken = device.token,
                deviceId = resolvedId
            )
        }

        if (cachedReachablePort != null) {
            Log.d(TAG, "Cached IP ${device.host}:$cachedReachablePort is alive and reachable.")
            if (cachedReachablePort != device.port) {
                onEndpointUpdated?.invoke(device.host, cachedReachablePort, device.deviceId)
            }
            return@withContext ConnectionEndpoint(
                host = device.host,
                port = cachedReachablePort,
                authToken = device.token,
                deviceId = device.deviceId
            )
        }

        // 3. Re-check mDNS discoveries in case NsdManager resolved during UDP probe
        val mdnsMatch = selectBestDiscoveredMatch(
            nodes = discoveryManager?.discoveredDevices?.value ?: emptyList(),
            device = device
        )
        if (mdnsMatch != null && isReachable(mdnsMatch.ipAddress, mdnsMatch.port, timeoutMs = 750)) {
            val resolvedId = mdnsMatch.id.takeIf { !it.contains(':') } ?: device.deviceId
            Log.i(TAG, "Found ${device.name} via mDNS at ${mdnsMatch.ipAddress}:${mdnsMatch.port}")
            onEndpointUpdated?.invoke(mdnsMatch.ipAddress, mdnsMatch.port, resolvedId)
            return@withContext ConnectionEndpoint(
                host = mdnsMatch.ipAddress,
                port = mdnsMatch.port,
                authToken = device.token,
                deviceId = resolvedId
            )
        }

        // 4. Last-resort subnet prefix discovery (if router blocks both mDNS multicast and UDP broadcast)
        val subnetPrefixes = LinkedHashSet<String>()
        val localIp = getLocalWifiIpAddress()
        if (localIp != null && localIp.count { it == '.' } == 3) {
            subnetPrefixes.add(localIp.substringBeforeLast('.'))
        }
        if (device.host.count { it == '.' } == 3) {
            subnetPrefixes.add(device.host.substringBeforeLast('.'))
        }

        val lastKnownHostNum = device.host.substringAfterLast('.', "").toIntOrNull()
        for (prefix in subnetPrefixes) {
            for (port in candidatePorts) {
                val discoveredHost = scanSubnetForPort(prefix, port, lastKnownHostNum)
                if (discoveredHost != null) {
                    Log.i(TAG, "Subnet sweep discovered server for ${device.name} at $discoveredHost:$port")
                    onEndpointUpdated?.invoke(discoveredHost, port, device.deviceId)
                    return@withContext ConnectionEndpoint(
                        host = discoveredHost,
                        port = port,
                        authToken = device.token,
                        deviceId = device.deviceId
                    )
                }
            }
        }

        Log.w(TAG, "Could not resolve live endpoint for ${device.name}.")
        null
    }

    private suspend fun isReachable(host: String, port: Int, timeoutMs: Int): Boolean =
        suspendCancellableCoroutine { cont ->
            val socket = Socket()
            cont.invokeOnCancellation {
                try {
                    socket.close()
                } catch (_: Exception) {}
            }
            try {
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                try {
                    socket.close()
                } catch (_: Exception) {}
                if (cont.isActive) cont.resume(true)
            } catch (_: Exception) {
                try {
                    socket.close()
                } catch (_: Exception) {}
                if (cont.isActive) cont.resume(false)
            }
        }

    private suspend fun scanSubnetForPort(
        subnetPrefix: String,
        port: Int,
        lastKnownHostNum: Int? = null
    ): String? = coroutineScope {
        val allHosts = (1..254).toList()
        val prioritizedHosts = if (lastKnownHostNum != null && lastKnownHostNum in 1..254) {
            val nearby = (maxOf(1, lastKnownHostNum - 15)..minOf(254, lastKnownHostNum + 15)).toList()
            val remaining = allHosts.filterNot { it in nearby }
            nearby + remaining
        } else {
            allHosts
        }

        val foundIp = CompletableDeferred<String>()
        val semaphore = Semaphore(24)

        val sweepJobs = prioritizedHosts.map { hostNum ->
            val targetIp = "$subnetPrefix.$hostNum"
            launch(Dispatchers.IO) {
                if (foundIp.isCompleted) return@launch
                semaphore.withPermit {
                    if (foundIp.isCompleted) return@launch
                    if (isReachable(targetIp, port, timeoutMs = 300)) {
                        foundIp.complete(targetIp)
                    }
                }
            }
        }

        val result = withTimeoutOrNull(2200L) {
            foundIp.await()
        }
        sweepJobs.forEach { it.cancel() }
        result
    }

    private fun getLocalWifiIpAddress(): String? {
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) {
                val activeNetwork = cm.activeNetwork
                if (activeNetwork != null) {
                    val caps = cm.getNetworkCapabilities(activeNetwork)
                    if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        val linkProps = cm.getLinkProperties(activeNetwork)
                        val wifiIp = linkProps?.linkAddresses?.map { it.address }
                            ?.firstOrNull { it is java.net.Inet4Address && !it.isLoopbackAddress }
                            ?.hostAddress
                        if (!wifiIp.isNullOrBlank()) {
                            return wifiIp
                        }
                    }
                }
            }
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList() ?: emptyList()
            val sortedIntfs = interfaces.sortedByDescending {
                it.name.contains("wlan", ignoreCase = true) || it.name.contains("wifi", ignoreCase = true)
            }
            for (intf in sortedIntfs) {
                if (intf.isLoopback || !intf.isUp) continue
                val addrs = intf.inetAddresses ?: continue
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress && addr is java.net.Inet4Address) {
                        val host = addr.hostAddress
                        if (host != null && (host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("172."))) {
                            return host
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to determine local Wi-Fi IP address: ${e.message}")
        }
        return null
    }

    companion object {
        private const val TAG = "EndpointResolver"

        fun selectBestDiscoveredMatch(nodes: List<DeviceNode>, device: PairedDevice): DeviceNode? {
            if (nodes.isEmpty()) return null

            val targetStableId = device.deviceId?.takeIf { it.isNotBlank() }
                ?: device.id.takeIf { it.isNotBlank() && !it.contains(':') }

            // 1. Exact stable deviceId match
            if (targetStableId != null) {
                nodes.firstOrNull { it.id == targetStableId }?.let { return it }
            }

            // 2. Fallback only among nodes without a conflicting stable deviceId
            val compatibleNodes = if (targetStableId != null) {
                nodes.filter { it.id.contains(':') }
            } else {
                nodes
            }

            compatibleNodes.firstOrNull { it.ipAddress == device.host && it.port == device.port }?.let { return it }
            compatibleNodes.firstOrNull { matchesDeviceName(it.name, device.name) }?.let { return it }
            return if (compatibleNodes.size == 1 && targetStableId == null) compatibleNodes.first() else null
        }

        fun matchesDeviceName(discoveredName: String, pairedName: String): Boolean {
            if (discoveredName.equals(pairedName, ignoreCase = true)) return true
            if (discoveredName.contains(pairedName, ignoreCase = true) || pairedName.contains(discoveredName, ignoreCase = true)) return true
            val normDiscovered = discoveredName.replace("Prism-Windows-", "", ignoreCase = true)
                .replace("Prism Desktop", "", ignoreCase = true)
                .replace(Regex("[()_-]"), "")
                .trim()
            val normPaired = pairedName.replace("Prism-Windows-", "", ignoreCase = true)
                .replace("Prism Desktop", "", ignoreCase = true)
                .replace(Regex("[()_-]"), "")
                .trim()
            if (normDiscovered.isNotBlank() && normPaired.isNotBlank()) {
                if (normDiscovered.equals(normPaired, ignoreCase = true) ||
                    normDiscovered.contains(normPaired, ignoreCase = true) ||
                    normPaired.contains(normDiscovered, ignoreCase = true)
                ) {
                    return true
                }
            }
            return false
        }
    }
}
