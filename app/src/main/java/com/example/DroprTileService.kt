package com.example

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.core.transfer.DroprPowerController

/**
 * Android Quick Settings tile (top notification shade) letting users turn Dropr off (sleep)
 * or wake it up straight from the system panel, synchronized with home screen widgets.
 */
class DroprTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? DroprApplication
        if (app != null) {
            app.powerController.toggle()
        } else {
            val next = !DroprPowerController.isAwakePersisted(this)
            if (next) {
                TransferForegroundService.startDiscoverable(this)
            } else {
                TransferForegroundService.stop(this)
            }
        }
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val awake = DroprPowerController.isAwakePersisted(this)
        tile.state = if (awake) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_dropr_label)
        tile.subtitle = getString(
            if (awake) R.string.tile_state_awake else R.string.tile_state_sleeping
        )
        runCatching { tile.updateTile() }
    }

    companion object {
        fun requestTileUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, DroprTileService::class.java),
                )
            }
        }
    }
}
