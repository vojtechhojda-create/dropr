package com.example.core.transfer

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.Inet4Address
import java.net.NetworkInterface

/** Pure IP selection helper for binding the browser share server strictly to Wi-Fi IPv4. */
object LocalIpResolver {
    data class InterfaceCandidate(
        val name: String,
        val ip: String,
        val isLoopback: Boolean,
        val isUp: Boolean,
        val isSiteLocal: Boolean,
        val isIpv4: Boolean,
    )

    fun selectBestWifiIp(candidates: List<InterfaceCandidate>): String? {
        val valid = candidates.filter { it.isUp && !it.isLoopback && it.isIpv4 && it.isSiteLocal }
        if (valid.isEmpty()) return null
        val preferred = valid.firstOrNull { c ->
            val n = c.name.lowercase()
            n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("wifi")
        }
        return (preferred ?: valid.first()).ip
    }

    fun findLocalWifiIpv4(): String? {
        val candidates = mutableListOf<InterfaceCandidate>()
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull() ?: return null
        while (interfaces.hasMoreElements()) {
            val nif = interfaces.nextElement()
            val isUp = runCatching { nif.isUp && !nif.isLoopback }.getOrDefault(false)
            if (!isUp) continue
            val addrs = nif.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                val host = addr.hostAddress ?: continue
                candidates.add(
                    InterfaceCandidate(
                        name = nif.name ?: "",
                        ip = host,
                        isLoopback = addr.isLoopbackAddress,
                        isUp = true,
                        isSiteLocal = addr.isSiteLocalAddress,
                        isIpv4 = addr is Inet4Address,
                    )
                )
            }
        }
        return selectBestWifiIp(candidates)
    }
}

/**
 * Watches active Wi-Fi connectivity and triggers [onWifiLost] so temporary servers
 * shut down immediately when the user leaves the Wi-Fi network.
 */
class WifiWatcher(
    context: Context,
    private val onWifiLost: () -> Unit,
) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            if (!isWifiConnected()) {
                onWifiLost()
            }
        }
    }

    fun isWifiConnected(): Boolean {
        val manager = cm ?: return false
        val network = runCatching { manager.activeNetwork }.getOrNull() ?: return false
        val caps = runCatching { manager.getNetworkCapabilities(network) }.getOrNull() ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun start() {
        val manager = cm ?: return
        if (registered) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching {
            manager.registerNetworkCallback(request, callback)
            registered = true
        }
    }

    fun stop() {
        val manager = cm ?: return
        if (!registered) return
        runCatching { manager.unregisterNetworkCallback(callback) }
        registered = false
    }
}
