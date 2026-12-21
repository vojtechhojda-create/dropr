package com.example.core.transfer

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.example.core.protocol.DroprProtocol
import com.example.core.storage.DeviceKind
import com.example.core.storage.PairedDeviceEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

/**
 * Discovers and advertises Dropr devices on the local Wi-Fi network using mDNS/NSD (_dropr._tcp).
 *
 * Key reliability improvements:
 * - Serialized resolve queue prevents Android's FAILURE_ALREADY_ACTIVE drops when multiple peers appear at once.
 * - Automatic retry on transient resolve failures.
 * - Accurate serviceName -> droprId mapping so onServiceLost handles conflict-renamed mDNS entries.
 * - Non-flickering rescans (existing live devices stay visible while refreshing).
 * - Room TXT attribute support for Dropr Labs group rooms.
 */
class NsdDiscoveryManager(
    context: Context,
    private val ownDroprId: String,
    private val ownNameProvider: () -> String,
) {
    companion object {
        const val SERVICE_TYPE = DroprProtocol.SERVICE_TYPE
        const val PROTOCOL_VERSION = "${DroprProtocol.VERSION}"
        private const val MAX_RESOLVE_RETRIES = 2
    }

    private data class QueuedResolve(
        val serviceInfo: NsdServiceInfo,
        val attemptsLeft: Int = MAX_RESOLVE_RETRIES,
    )

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val rawDevices = ConcurrentHashMap<String, DiscoveredDevice>()
    private val serviceNameToId = ConcurrentHashMap<String, String>()
    private val _discovered = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val discovered: StateFlow<List<DiscoveredDevice>> = _discovered.asStateFlow()

    private val resolveLock = Any()
    private val resolveQueue = ArrayDeque<QueuedResolve>()
    private var isResolving = false

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var pairedSnapshot: Map<String, PairedDeviceEntity> = emptyMap()

    @Volatile
    private var activeRoomCode: String? = null

    fun updatePairedDevices(devices: List<PairedDeviceEntity>) {
        pairedSnapshot = devices.associateBy { it.droprId }
        publishSorted()
    }

    fun setActiveRoomCode(roomCode: String?) {
        activeRoomCode = roomCode?.replace("-", "")?.uppercase()?.takeIf { it.length == 6 }
        publishSorted()
    }

    fun registerService(port: Int) {
        val manager = nsdManager ?: return
        if (port !in 1..65535) return
        unregisterService()
        val info = NsdServiceInfo().apply {
            serviceName = "dropr-$ownDroprId"
            serviceType = SERVICE_TYPE
            this.port = port
            setAttribute("v", PROTOCOL_VERSION)
            setAttribute("id", ownDroprId)
            setAttribute("name", ownNameProvider().take(32))
            setAttribute("caps", DroprProtocol.serializeCapabilities())
            activeRoomCode?.let { setAttribute("room", it) }
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo?) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo?) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) = Unit
        }
        runCatching {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            registrationListener = listener
        }
    }

    fun unregisterService() {
        val manager = nsdManager ?: return
        val listener = registrationListener ?: return
        registrationListener = null
        runCatching { manager.unregisterService(listener) }
    }

    fun startDiscovery(clearExisting: Boolean = false) {
        val manager = nsdManager ?: return
        stopDiscovery()
        if (clearExisting) {
            rawDevices.clear()
            serviceNameToId.clear()
            publishSorted()
        }
        synchronized(resolveLock) {
            resolveQueue.clear()
            isResolving = false
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                stopDiscovery()
            }

            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
            override fun onDiscoveryStarted(serviceType: String?) = Unit
            override fun onDiscoveryStopped(serviceType: String?) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType?.contains("_dropr._tcp") != true) return
                enqueueResolve(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val svcName = serviceInfo.serviceName.orEmpty()
                val mappedId = serviceNameToId.remove(svcName)
                    ?: svcName.removePrefix("dropr-").substringBefore(" (")
                if (mappedId.isNotBlank()) {
                    rawDevices.remove(mappedId)
                    publishSorted()
                }
            }
        }
        runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            discoveryListener = listener
        }
    }

    private fun enqueueResolve(serviceInfo: NsdServiceInfo) {
        val targetName = serviceInfo.serviceName.orEmpty()
        synchronized(resolveLock) {
            // Avoid queuing duplicate unresolved entries for the same service name
            if (targetName.isNotEmpty() && resolveQueue.any { it.serviceInfo.serviceName == targetName }) {
                return
            }
            resolveQueue.addLast(QueuedResolve(serviceInfo))
            if (!isResolving) {
                resolveNextLocked()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNextLocked() {
        val manager = nsdManager ?: run {
            isResolving = false
            return
        }
        val next = resolveQueue.pollFirst() ?: run {
            isResolving = false
            return
        }
        isResolving = true
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo?, errorCode: Int) {
                synchronized(resolveLock) {
                    if (next.attemptsLeft > 0) {
                        resolveQueue.addLast(next.copy(attemptsLeft = next.attemptsLeft - 1))
                    }
                    resolveNextLocked()
                }
            }

            override fun onServiceResolved(info: NsdServiceInfo) {
                handleResolvedService(info)
                synchronized(resolveLock) {
                    resolveNextLocked()
                }
            }
        }
        val started = runCatching {
            manager.resolveService(next.serviceInfo, listener)
        }.isSuccess
        if (!started) {
            isResolving = false
            resolveNextLocked()
        }
    }

    @Suppress("DEPRECATION")
    private fun handleResolvedService(info: NsdServiceInfo) {
        val attrs = runCatching { info.attributes }.getOrNull().orEmpty()
        val id = attrs["id"]?.let { String(it, Charsets.UTF_8) }
            ?.takeIf { it.isNotBlank() }
            ?: info.serviceName?.removePrefix("dropr-")?.substringBefore(" (")
            ?: return
        if (id == ownDroprId) return
        if (info.port !in 1..65535) return

        val name = attrs["name"]?.let { String(it, Charsets.UTF_8) }
            ?.takeIf { it.isNotBlank() }
            ?: id
        val room = attrs["room"]?.let { String(it, Charsets.UTF_8) }
            ?.replace("-", "")
            ?.uppercase()
            ?.takeIf { it.length == 6 }

        val host = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching { info.hostAddresses.firstOrNull()?.hostAddress }.getOrNull()
        } else {
            runCatching { info.host?.hostAddress }.getOrNull()
        } ?: return

        info.serviceName?.takeIf { it.isNotBlank() }?.let { svcName ->
            serviceNameToId[svcName] = id
        }

        val paired = pairedSnapshot[id]
        rawDevices[id] = DiscoveredDevice(
            droprId = id,
            name = paired?.name ?: name,
            host = host,
            port = info.port,
            deviceKind = paired?.deviceKind?.let {
                runCatching { DeviceKind.valueOf(it) }.getOrNull()
            } ?: DeviceKind.PHONE,
            isPaired = paired != null,
            lastSeenMs = paired?.lastSeenMs ?: 0L,
            roomCode = room,
        )
        publishSorted()
    }

    fun stopDiscovery() {
        val manager = nsdManager ?: return
        val listener = discoveryListener ?: return
        discoveryListener = null
        synchronized(resolveLock) {
            resolveQueue.clear()
            isResolving = false
        }
        runCatching { manager.stopServiceDiscovery(listener) }
    }

    fun stopAll() {
        stopDiscovery()
        unregisterService()
    }

    private fun publishSorted() {
        val currentRoom = activeRoomCode
        _discovered.value = rawDevices.values.map { dev ->
            val paired = pairedSnapshot[dev.droprId]
            if (paired != null) {
                dev.copy(
                    isPaired = true,
                    name = paired.name,
                    lastSeenMs = paired.lastSeenMs,
                )
            } else {
                dev.copy(isPaired = false, lastSeenMs = 0L)
            }
        }.sortedWith(
            compareByDescending<DiscoveredDevice> {
                currentRoom != null && it.roomCode == currentRoom
            }
                .thenByDescending { it.isPaired }
                .thenByDescending { if (it.isPaired) it.lastSeenMs else 0L }
                .thenBy { it.name.lowercase() }
        )
    }
}
