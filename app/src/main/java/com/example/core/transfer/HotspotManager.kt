package com.example.core.transfer

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Handler
import android.os.Looper
import com.example.core.pairing.HotspotTicket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class HotspotState(
    val isActive: Boolean = false,
    val isStarting: Boolean = false,
    val ticket: HotspotTicket? = null,
    val secondsRemaining: Int = 0,
    val errorReasonCode: Int? = null,
    val usesDefaultBandNotice: Boolean = true,
)

/**
 * Wraps Android's public [WifiManager.startLocalOnlyHotspot] and [WifiNetworkSpecifier] APIs.
 * - Never persists or logs SSID/passphrase.
 * - Uses default band on API 33–35 (surfaces clear notice in UI).
 * - Automatically shuts down after [TransferStateMachine.HOTSPOT_IDLE_SECONDS] without a client.
 */
class HotspotManager(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var idleTimerJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val _state = MutableStateFlow(HotspotState())
    val state: StateFlow<HotspotState> = _state.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startHostHotspot(
        port: Int,
        certFingerprintHex: String,
        token: String,
    ) {
        stopHotspot()
        val wm = wifiManager ?: run {
            _state.value = HotspotState(errorReasonCode = -2)
            return
        }
        _state.value = HotspotState(isStarting = true, usesDefaultBandNotice = true)
        runCatching {
            wm.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation) {
                        reservation = res
                        val cfg = runCatching { res.softApConfiguration }.getOrNull()
                        val ssid = cfg?.ssid.orEmpty()
                        val pass = cfg?.passphrase.orEmpty()
                        if (ssid.isBlank() || pass.isBlank()) {
                            stopHotspot()
                            _state.value = HotspotState(errorReasonCode = -1)
                            return
                        }
                        val ticket = HotspotTicket(
                            ssid = ssid,
                            password = pass,
                            port = port,
                            certFingerprintHex = certFingerprintHex,
                            token = token,
                        )
                        _state.value = HotspotState(
                            isActive = true,
                            isStarting = false,
                            ticket = ticket,
                            secondsRemaining = TransferStateMachine.HOTSPOT_IDLE_SECONDS,
                            usesDefaultBandNotice = true,
                        )
                        startIdleCountdown()
                    }

                    override fun onStopped() {
                        cleanupState()
                    }

                    override fun onFailed(reason: Int) {
                        reservation = null
                        _state.value = HotspotState(
                            isActive = false,
                            isStarting = false,
                            errorReasonCode = reason,
                        )
                    }
                },
                mainHandler,
            )
        }.onFailure {
            _state.value = HotspotState(
                isActive = false,
                isStarting = false,
                errorReasonCode = -2,
            )
        }
    }

    private fun startIdleCountdown() {
        idleTimerJob?.cancel()
        idleTimerJob = scope.launch(Dispatchers.Default) {
            var remaining = TransferStateMachine.HOTSPOT_IDLE_SECONDS
            while (remaining > 0 && reservation != null) {
                delay(1_000L)
                remaining -= 1
                _state.value = _state.value.copy(secondsRemaining = remaining)
            }
            if (reservation != null) {
                stopHotspot()
            }
        }
    }

    fun cancelIdleTimerOnClientConnected() {
        idleTimerJob?.cancel()
        idleTimerJob = null
    }

    /** Receiver-side helper connecting via system dialog with [WifiNetworkSpecifier]. */
    fun connectToHostHotspot(
        ticket: HotspotTicket,
        onConnected: (Network) -> Unit,
        onUnavailable: () -> Unit,
    ) {
        disconnectPeerHotspot()
        val cm = connectivityManager ?: run {
            onUnavailable()
            return
        }
        val specifier = WifiNetworkSpecifier.Builder()
            .setSsid(ticket.ssid)
            .setWpa2Passphrase(ticket.password)
            .build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runCatching { cm.bindProcessToNetwork(network) }
                onConnected(network)
            }

            override fun onUnavailable() {
                onUnavailable()
            }
        }
        networkCallback = callback
        runCatching {
            cm.requestNetwork(request, callback, 30_000)
        }.onFailure { onUnavailable() }
    }

    fun disconnectPeerHotspot() {
        val cm = connectivityManager ?: run {
            networkCallback = null
            return
        }
        runCatching { cm.bindProcessToNetwork(null) }
        networkCallback?.let { cb ->
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
    }

    fun stopHotspot() {
        idleTimerJob?.cancel()
        idleTimerJob = null
        runCatching { reservation?.close() }
        reservation = null
        disconnectPeerHotspot()
        cleanupState()
    }

    private fun cleanupState() {
        _state.value = HotspotState()
    }
}
