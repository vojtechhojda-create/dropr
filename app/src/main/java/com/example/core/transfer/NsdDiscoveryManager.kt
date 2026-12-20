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
import java.util.concurrent.ConcurrentHashMap

/**
 * Discovers and advertises Dropr devices on the local Wi-Fi network using mDNS/NSD (_dropr._tcp).
 * TXT records contain only non-sensitive metadata: protocol version (v), short Dropr ID (id),
 * and display name (name). Never runs as a permanent background service.
 */
class NsdDiscoveryManager(
    context: Context,
    private val ownDroprId: String,
    private val ownNameProvider: () -> String,
) {
    companion object {
        const val SERVICE_TYPE = DroprProtocol.SERVICE_TYPE
        const val PROTOCOL_VERSION = "${DroprProtocol.VERSION}"
    }

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val rawDevices = ConcurrentHashMap<String, DiscoveredDevice>()
    private val _discovered = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val discovered: StateFlow<List<DiscoveredDevice>> = _discovered.asStateFlow()

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var pairedSnapshot: Map<String, PairedDeviceEntity> = emptyMap()

    fun updatePairedDevices(devices: List<PairedDeviceEntity>) {
        pairedSnapshot = devices.associateBy { it.droprId }
        publishSorted()
    }

    @Volatile
    private var activeRoomCode: String? = null

    fun setActiveRoomCode(roomCode: String?) {
        activeRoomCode = roomCode?.replace("-", "")?.uppercase()?.takeIf { it.length == 6 }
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

    fun startDiscovery() {
        val manager = nsdManager ?: return
        stopDiscovery()
        rawDevices.clear()
        publishSorted()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                stopDiscovery()
            }

            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
            override fun onDiscoveryStarted(serviceType: String?) = Unit
            override fun onDiscoveryStopped(serviceType: String?) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType?.contains("_dropr._tcp") != true) return
                resolveService(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val id = serviceInfo.serviceName?.removePrefix("dropr-") ?: return
                rawDevices.remove(id)
                publishSorted()
            }
        }
        runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            discoveryListener = listener
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveService(serviceInfo: NsdServiceInfo) {
        val manager = nsdManager ?: return
        val resolveListener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo?, errorCode: Int) = Unit

            override fun onServiceResolved(info: NsdServiceInfo) {
                val attrs = runCatching { info.attributes }.getOrNull().orEmpty()
                val id = attrs["id"]?.let { String(it, Charsets.UTF_8) }
                    ?.takeIf { it.isNotBlank() }
                    ?: info.serviceName?.removePrefix("dropr-")
                    ?: return
                if (id == ownDroprId) return
                if (info.port !in 1..65535) return

                val name = attrs["name"]?.let { String(it, Charsets.UTF_8) }
                    ?.takeIf { it.isNotBlank() }
                    ?: id
                val host = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    runCatching { info.hostAddresses.firstOrNull()?.hostAddress }.getOrNull()
                } else {
                    runCatching { info.host?.hostAddress }.getOrNull()
                } ?: return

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
                )
                publishSorted()
            }
        }
        runCatching { manager.resolveService(serviceInfo, resolveListener) }
    }

    fun stopDiscovery() {
        val manager = nsdManager ?: return
        val listener = discoveryListener ?: return
        discoveryListener = null
        runCatching { manager.stopServiceDiscovery(listener) }
    }

    fun stopAll() {
        stopDiscovery()
        unregisterService()
    }

    private fun publishSorted() {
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
        }.sortedForDropr()
    }
}
