package com.example

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.core.transfer.NotificationHelper
import com.example.core.transfer.TransferPhase
import com.example.core.transfer.formatByteSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Short-lived foreground service (`connectedDevice`) that keeps active transfers reliable
 * even when the user switches apps or locks the screen, and supports Quick Settings nearby
 * receive mode. Automatically calls stopSelf() as soon as the transfer finishes or is cancelled.
 */
class TransferForegroundService : Service() {
    companion object {
        const val ACTION_START_TRANSFER = "com.example.fgs.START_TRANSFER"
        const val ACTION_START_DISCOVERABLE = "com.example.fgs.START_DISCOVERABLE"
        const val ACTION_STOP = "com.example.fgs.STOP"

        fun startForTransfer(context: Context) {
            val intent = Intent(context, TransferForegroundService::class.java).apply {
                action = ACTION_START_TRANSFER
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun startDiscoverable(context: Context) {
            val intent = Intent(context, TransferForegroundService::class.java).apply {
                action = ACTION_START_DISCOVERABLE
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, TransferForegroundService::class.java))
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing = false
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? DroprApplication ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                app.nsdManager.unregisterService()
                stopSelfAndClear()
                return START_NOT_STICKY
            }
            ACTION_START_DISCOVERABLE -> {
                promoteForeground(
                    title = getString(R.string.notif_discoverable_title),
                    subtitle = getString(R.string.notif_discoverable_body),
                    progress = null,
                    showCancel = true,
                )
                serviceScope.launch(Dispatchers.IO) {
                    val port = app.p2pEngine.startServer()
                    if (port != null && app.wifiWatcher.isWifiConnected()) {
                        app.nsdManager.registerService(port)
                    }
                }
            }
            else -> {
                acquireWifiLock()
                promoteForeground(
                    title = getString(R.string.notif_active_title),
                    subtitle = getString(R.string.notif_active_preparing),
                    progress = 0,
                    showCancel = true,
                )
                observeTransferProgress(app)
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteForeground(
        title: String,
        subtitle: String,
        progress: Int?,
        showCancel: Boolean,
    ) {
        val app = application as? DroprApplication ?: return
        val notification = app.notificationHelper.buildActiveTransferNotification(
            title = title,
            subtitle = subtitle,
            progressPercent = progress,
            showCancelAction = showCancel,
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NotificationHelper.NOTIFICATION_ID_ACTIVE,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                )
            } else {
                startForeground(NotificationHelper.NOTIFICATION_ID_ACTIVE, notification)
            }
        }
    }

    private fun observeTransferProgress(app: DroprApplication) {
        if (observing) return
        observing = true
        serviceScope.launch {
            app.p2pEngine.phase.collect { phase ->
                when (phase) {
                    is TransferPhase.Transferring -> {
                        val title = if (phase.isIncoming) {
                            getString(R.string.sheet_receiving_from, phase.peerName)
                        } else {
                            getString(R.string.sheet_sending_to, phase.peerName)
                        }
                        val sub = if (phase.isCancelling) {
                            getString(R.string.transfer_cancelling)
                        } else {
                            val etaText = phase.etaSeconds?.let { " · ${com.example.core.transfer.formatEta(it)}" }.orEmpty()
                            "${phase.percent}% · ${formatByteSize(phase.speedBytesPerSec)}/s$etaText"
                        }
                        app.notificationHelper.updateActiveTransfer(title, sub, phase.percent)
                    }
                    is TransferPhase.WaitingAcceptance -> {
                        val title = getString(R.string.notif_active_title)
                        val sub = getString(
                            R.string.sheet_waiting_for,
                            phase.peerName,
                            phase.secondsRemaining,
                        )
                        app.notificationHelper.updateActiveTransfer(title, sub, null)
                    }
                    is TransferPhase.Finished, TransferPhase.Idle -> {
                        if (app.hotspotManager.state.value.isActive) {
                            app.hotspotManager.stopHotspot()
                        }
                        stopSelfAndClear()
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun acquireWifiLock() {
        if (wifiLock?.isHeld == true) return
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = wm.createWifiLock(mode, "dropr:active_transfer").apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
    }

    private fun releaseWifiLock() {
        wifiLock?.let { lock ->
            if (lock.isHeld) {
                runCatching { lock.release() }
            }
        }
        wifiLock = null
    }

    private fun stopSelfAndClear() {
        releaseWifiLock()
        val app = application as? DroprApplication
        app?.notificationHelper?.cancelActiveTransfer()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        releaseWifiLock()
        serviceScope.cancel()
        super.onDestroy()
    }
}
