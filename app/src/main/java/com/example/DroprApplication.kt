package com.example

import android.app.Application
import com.example.core.haptics.HapticsController
import com.example.core.identity.DroprIdentityHolder
import com.example.core.identity.DroprKeystoreIdentity
import com.example.core.prefs.DroprPreferences
import com.example.core.storage.DroprDatabase
import com.example.core.storage.DroprRepository
import com.example.core.transfer.BrowserShareServer
import com.example.core.transfer.DroprPowerController
import com.example.core.transfer.FileSaver
import com.example.core.transfer.HotspotManager
import com.example.core.transfer.NotificationHelper
import com.example.core.transfer.NsdDiscoveryManager
import com.example.core.transfer.P2PTransferEngine
import com.example.core.transfer.ShareIntentParser
import com.example.core.transfer.WifiWatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Simple manual dependency container for Dropr (no heavy DI framework required).
 */
class DroprApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var identityHolder: DroprIdentityHolder
        private set
    lateinit var repository: DroprRepository
        private set
    lateinit var fileSaver: FileSaver
        private set
    lateinit var haptics: HapticsController
        private set
    lateinit var notificationHelper: NotificationHelper
        private set
    lateinit var browserServer: BrowserShareServer
        private set
    lateinit var hotspotManager: HotspotManager
        private set
    lateinit var nsdManager: NsdDiscoveryManager
        private set
    lateinit var p2pEngine: P2PTransferEngine
        private set
    lateinit var wifiWatcher: WifiWatcher
        private set
    lateinit var powerController: DroprPowerController
        private set

    override fun onCreate() {
        super.onCreate()
        val keystore = DroprKeystoreIdentity()
        identityHolder = DroprIdentityHolder(
            keystore = keystore,
            snapshot = keystore.getOrCreateIdentity(),
        )
        val db = DroprDatabase.get(this)
        val prefs = DroprPreferences(this)
        repository = DroprRepository(db.pairedDeviceDao(), db.receivedFileDao(), prefs)
        fileSaver = FileSaver(this)
        fileSaver.clearStaleTempFiles()
        haptics = HapticsController(this)
        notificationHelper = NotificationHelper(this)
        notificationHelper.ensureChannels()

        browserServer = BrowserShareServer(appScope)
        hotspotManager = HotspotManager(this, appScope)
        powerController = DroprPowerController(this)

        var currentName = android.os.Build.MODEL.ifBlank { "Android" }
        nsdManager = NsdDiscoveryManager(
            context = this,
            ownDroprId = identityHolder.snapshot.droprId,
            ownNameProvider = { currentName },
        )

        p2pEngine = P2PTransferEngine(
            context = this,
            scope = appScope,
            repository = repository,
            fileSaver = fileSaver,
            identityProvider = { identityHolder },
            onIncomingOfferNotification = { sender, file, size ->
                notificationHelper.showIncomingRequest(sender, file, size)
            },
            onHaptic = { kind ->
                appScope.launch {
                    val enabled = repository.preferences.first().hapticsEnabled
                    when (kind) {
                        P2PTransferEngine.HapticKind.TICK -> haptics.tick(enabled)
                        P2PTransferEngine.HapticKind.CLICK -> haptics.click(enabled)
                        P2PTransferEngine.HapticKind.SUCCESS -> haptics.success(enabled)
                        P2PTransferEngine.HapticKind.ERROR -> haptics.error(enabled)
                        P2PTransferEngine.HapticKind.INCOMING -> haptics.incoming(enabled)
                    }
                }
            },
        )

        wifiWatcher = WifiWatcher(this) {
            browserServer.stop()
            nsdManager.stopAll()
        }

        appScope.launch {
            repository.preferences.collect { currentName = it.deviceName }
        }
        appScope.launch {
            repository.pairedDevices.collect { devices ->
                nsdManager.updatePairedDevices(devices)
                ShareIntentParser.syncDirectShareShortcuts(this@DroprApplication, devices)
            }
        }
        appScope.launch {
            var lastCompletedUri: String? = null
            p2pEngine.phase.collect { phase ->
                when (phase) {
                    is com.example.core.transfer.TransferPhase.Transferring -> {
                        TransferForegroundService.startForTransfer(this@DroprApplication)
                    }
                    is com.example.core.transfer.TransferPhase.Finished -> {
                        notificationHelper.cancelIncomingRequest()
                        if (phase.outcome == com.example.core.transfer.TransferOutcome.COMPLETED &&
                            phase.savedUri != null &&
                            phase.savedUri != lastCompletedUri
                        ) {
                            lastCompletedUri = phase.savedUri
                            notificationHelper.showCompletedReceived(
                                fileName = phase.fileName ?: "file",
                                senderName = phase.peerName,
                                savedLocationLabel = phase.savedLocationLabel ?: "Dropr",
                                savedUri = phase.savedUri,
                                mimeType = "*/*",
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}
