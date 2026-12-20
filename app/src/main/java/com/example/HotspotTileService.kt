package com.example

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.core.crypto.TransferCrypto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Quick Settings tile (Step 9) to quickly toggle Dropr's offline LocalOnlyHotspot
 * from the system shade without digging through menus.
 */
class HotspotTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? DroprApplication ?: return
        val currentlyActive = app.hotspotManager.state.value.isActive ||
            app.hotspotManager.state.value.isStarting
        if (currentlyActive) {
            app.hotspotManager.stopHotspot()
            syncTile()
        } else {
            tileScope.launch(Dispatchers.IO) {
                val port = app.p2pEngine.startServer() ?: return@launch
                val token = TransferCrypto.generateOneTimeToken().take(12)
                tileScope.launch(Dispatchers.Main.immediate) {
                    app.hotspotManager.startHostHotspot(
                        port = port,
                        certFingerprintHex = app.identityHolder.snapshot.fullFingerprintHex,
                        token = token,
                    )
                    syncTile()
                }
            }
        }
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val app = application as? DroprApplication ?: return
        val active = app.hotspotManager.state.value.isActive ||
            app.hotspotManager.state.value.isStarting
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_hotspot_label)
        tile.subtitle = if (active) {
            getString(R.string.tile_hotspot_on)
        } else {
            getString(R.string.tile_state_off)
        }
        runCatching { tile.updateTile() }
    }

    override fun onDestroy() {
        tileScope.cancel()
        super.onDestroy()
    }
}
