package com.example.core.transfer

import android.content.Context
import android.content.SharedPreferences
import com.example.DroprApplication
import com.example.DroprTileService
import com.example.DroprWidgets
import com.example.TransferForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared persistent awake/sleep controller for Dropr.
 * Synchronizes the in-app status bar, Quick Settings tile, foreground service, and home screen widgets.
 */
class DroprPowerController(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _isAwake = MutableStateFlow(prefs.getBoolean(KEY_IS_AWAKE, true))
    val isAwake: StateFlow<Boolean> = _isAwake.asStateFlow()

    fun setAwake(awake: Boolean, startForegroundService: Boolean = true) {
        if (_isAwake.value != awake) {
            _isAwake.value = awake
        }
        prefs.edit().putBoolean(KEY_IS_AWAKE, awake).apply()

        val app = appContext as? DroprApplication
        if (awake) {
            if (startForegroundService) {
                TransferForegroundService.startDiscoverable(appContext)
            }
        } else {
            app?.browserServer?.stop()
            app?.hotspotManager?.stopHotspot()
            app?.nsdManager?.stopAll()
            app?.p2pEngine?.cancelActiveTransfer()
            TransferForegroundService.stop(appContext)
        }
        syncExternalSurfaces(appContext)
    }

    fun toggle(): Boolean {
        val next = !_isAwake.value
        setAwake(awake = next, startForegroundService = next)
        return next
    }

    companion object {
        private const val PREFS_NAME = "dropr_power_state"
        private const val KEY_IS_AWAKE = "dropr_is_awake"

        fun isAwakePersisted(context: Context): Boolean =
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_IS_AWAKE, true)

        fun syncExternalSurfaces(context: Context) {
            DroprTileService.requestTileUpdate(context)
            DroprWidgets.updateAllWidgets(context)
        }
    }
}
