package com.secondjb.prism.core.sync.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.secondjb.prism.domain.model.DeviceNode
import com.secondjb.prism.domain.model.DeviceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors

/**
 * Dual-stack LAN discovery manager combining Android NsdManager (_prism._tcp.)
 * with MulticastLock lifecycle management and fast UDP LAN discovery on port 45872.
 */
class NsdDiscoveryManager(
    private val context: Context,
    private val localDeviceIdProvider: () -> String = { "" },
    private val localDeviceName: String = "Prism Android"
) {

    private val appContext = context.applicationContext
    private val nsdManager: NsdManager? = try {
        appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    } catch (_: Exception) {
        null
    }
    private val wifiManager: WifiManager? = try {
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    } catch (_: Exception) {
        null
    }

    private val multicastLock: WifiManager.MulticastLock? by lazy {
        try {
            wifiManager?.createMulticastLock("PrismLanDiscovery")?.apply {
                setReferenceCounted(false)
            }
        } catch (_: Exception) {
            null
        }
    }

    private val serviceType = "_prism._tcp."
    private val discoveryScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val callbackExecutor = Executors.newSingleThreadExecutor()

    private val _discoveredDevices = MutableStateFlow<List<DeviceNode>>(emptyList())
    val discoveredDevices: StateFlow<List<DeviceNode>> = _discoveredDevices.asStateFlow()

    private val lockGuard = Any()
    private var multicastSafetyTimeoutJob: Job? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val activeServiceCallbacks = ConcurrentHashMap<String, NsdManager.ServiceInfoCallback>()

    @Volatile
    private var isResolving = false

    @Volatile
    private var isDiscovering = false

    private val udpListener = UdpDiscoveryListener(
        localDeviceIdProvider = localDeviceIdProvider,
        localDeviceName = localDeviceName,
        onPeerDiscovered = { node -> recordDiscoveredNode(node) }
    )

    fun startDiscovery() {
        synchronized(lockGuard) {
            if (isDiscovering) return
            isDiscovering = true
            acquireMulticastLock()
        }

        udpListener.start(discoveryScope)
        startMdnsDiscovery()
    }

    private fun startMdnsDiscovery() {
        val mgr = nsdManager ?: return
        if (discoveryListener != null) return

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("prism", ignoreCase = true)) {
                    resolveDiscoveredService(service)
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                val lostName = service.serviceName
                unregisterServiceInfoCallback(lostName)
                _discoveredDevices.update { list ->
                    list.filterNot { it.name.equals(lostName, ignoreCase = true) }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                if (discoveryListener === this) {
                    discoveryListener = null
                }
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                try {
                    mgr.stopServiceDiscovery(this)
                } catch (_: Exception) {}
                if (discoveryListener === this) {
                    discoveryListener = null
                }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (discoveryListener === this) {
                    discoveryListener = null
                }
            }
        }

        discoveryListener = listener
        try {
            mgr.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "NsdManager discoverServices failed: ${e.message}")
            if (discoveryListener === listener) {
                discoveryListener = null
            }
        }
    }

    private fun resolveDiscoveredService(serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            registerModernServiceCallback(serviceInfo)
        } else {
            enqueueLegacyResolve(serviceInfo)
        }
    }

    private fun registerModernServiceCallback(serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val mgr = nsdManager ?: return
        val key = serviceInfo.serviceName
        if (activeServiceCallbacks.containsKey(key)) return

        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                activeServiceCallbacks.remove(key)
            }

            override fun onServiceUpdated(updatedInfo: NsdServiceInfo) {
                val preferredHost = selectPreferredHostAddress(updatedInfo.hostAddresses)
                extractNodeFromNsdInfo(
                    serviceName = updatedInfo.serviceName,
                    hostAddress = preferredHost,
                    servicePort = updatedInfo.port,
                    attributes = updatedInfo.attributes ?: emptyMap()
                )?.let { recordDiscoveredNode(it) }
            }

            override fun onServiceLost() {
                activeServiceCallbacks.remove(key)
            }

            override fun onServiceInfoCallbackUnregistered() {
                activeServiceCallbacks.remove(key)
            }
        }

        activeServiceCallbacks[key] = callback
        try {
            mgr.registerServiceInfoCallback(serviceInfo, callbackExecutor, callback)
        } catch (e: Exception) {
            activeServiceCallbacks.remove(key)
            Log.w(TAG, "registerServiceInfoCallback failed, falling back: ${e.message}")
            enqueueLegacyResolve(serviceInfo)
        }
    }

    private fun unregisterServiceInfoCallback(serviceName: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val mgr = nsdManager ?: return
        val cb = activeServiceCallbacks.remove(serviceName) ?: return
        try {
            mgr.unregisterServiceInfoCallback(cb)
        } catch (_: Exception) {}
    }

    private fun enqueueLegacyResolve(serviceInfo: NsdServiceInfo) {
        resolveQueue.add(serviceInfo)
        processNextResolve()
    }

    @Suppress("DEPRECATION")
    @Synchronized
    private fun processNextResolve() {
        if (isResolving || !isDiscovering) return
        val next = resolveQueue.poll() ?: return
        isResolving = true

        try {
            nsdManager?.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    isResolving = false
                    processNextResolve()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    val host = serviceInfo.host?.hostAddress
                    extractNodeFromNsdInfo(
                        serviceName = serviceInfo.serviceName,
                        hostAddress = host,
                        servicePort = serviceInfo.port,
                        attributes = serviceInfo.attributes ?: emptyMap()
                    )?.let { recordDiscoveredNode(it) }

                    isResolving = false
                    processNextResolve()
                }
            })
        } catch (_: Exception) {
            isResolving = false
            processNextResolve()
        }
    }

    internal fun recordDiscoveredNode(node: DeviceNode) {
        val selfId = localDeviceIdProvider()
        if (selfId.isNotBlank() && node.id == selfId) return
        _discoveredDevices.update { current ->
            upsertDiscoveredNode(current, node)
        }
    }

    private fun acquireMulticastLock() {
        try {
            multicastLock?.let { lock ->
                if (!lock.isHeld) {
                    lock.acquire()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire MulticastLock: ${e.message}")
        }
        multicastSafetyTimeoutJob?.cancel()
        multicastSafetyTimeoutJob = discoveryScope.launch {
            delay(MAX_MULTICAST_LOCK_MS)
            releaseMulticastLock()
        }
    }

    private fun releaseMulticastLock() {
        multicastSafetyTimeoutJob?.cancel()
        multicastSafetyTimeoutJob = null
        try {
            multicastLock?.let { lock ->
                if (lock.isHeld) {
                    lock.release()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not release MulticastLock: ${e.message}")
        }
    }

    fun stopDiscovery() {
        synchronized(lockGuard) {
            isDiscovering = false
            releaseMulticastLock()
        }
        udpListener.stop()
        resolveQueue.clear()
        isResolving = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val keys = activeServiceCallbacks.keys.toList()
            for (key in keys) {
                unregisterServiceInfoCallback(key)
            }
        }

        discoveryListener?.let { listener ->
            try {
                nsdManager?.stopServiceDiscovery(listener)
            } catch (_: Exception) {}
            discoveryListener = null
        }
    }

    companion object {
        private const val TAG = "PrismNsdDiscovery"
        private const val MAX_MULTICAST_LOCK_MS = 30_000L

        internal fun selectPreferredHostAddress(addresses: List<InetAddress>): String? {
            if (addresses.isEmpty()) return null
            val ipv4 = addresses.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            if (ipv4 != null) return ipv4.hostAddress
            val nonLinkLocal = addresses.firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            return (nonLinkLocal ?: addresses.firstOrNull())?.hostAddress
        }

        internal fun extractNodeFromNsdInfo(
            serviceName: String,
            hostAddress: String?,
            servicePort: Int,
            attributes: Map<String, ByteArray?>
        ): DeviceNode? {
            val host = hostAddress?.trim()?.takeIf { it.isNotEmpty() } ?: return null

            fun attr(vararg keys: String): String? {
                for (key in keys) {
                    val matchedKey = attributes.keys.firstOrNull { it.equals(key, ignoreCase = true) } ?: continue
                    val raw = attributes[matchedKey] ?: continue
                    val value = raw.toString(Charsets.UTF_8).trim()
                    if (value.isNotEmpty()) return value
                }
                return null
            }

            val txtDeviceId = attr("deviceId", "device_id", "id")
            val txtDeviceName = attr("deviceName", "name")
            val txtPort = attr("port", "wsPort")?.toIntOrNull()?.takeIf { it in 1..65535 }

            val resolvedPort = servicePort.takeIf { it in 1..65535 } ?: txtPort ?: 9876
            val resolvedId = txtDeviceId ?: "$host:$resolvedPort"
            val resolvedName = txtDeviceName ?: serviceName.ifBlank { "Prism Desktop" }

            return DeviceNode(
                id = resolvedId,
                name = resolvedName,
                type = DeviceType.WINDOWS_DESKTOP,
                ipAddress = host,
                port = resolvedPort
            )
        }

        fun upsertDiscoveredNode(current: List<DeviceNode>, node: DeviceNode): List<DeviceNode> {
            val filtered = current.filterNot { existing ->
                val sameStableId = existing.id == node.id
                val sameEndpointWithLegacyId =
                    existing.ipAddress == node.ipAddress &&
                        existing.port == node.port &&
                        (existing.id.contains(':') || node.id.contains(':'))
                sameStableId || sameEndpointWithLegacyId
            }
            return filtered + node
        }
    }
}
