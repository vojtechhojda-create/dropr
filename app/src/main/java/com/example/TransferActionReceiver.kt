package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.core.transfer.NotificationHelper

class TransferActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? DroprApplication ?: return
        when (intent.action) {
            NotificationHelper.ACTION_ACCEPT -> {
                app.notificationHelper.cancelIncomingRequest()
                app.p2pEngine.respondIncomingOffer(true)
            }
            NotificationHelper.ACTION_DECLINE -> {
                app.notificationHelper.cancelIncomingRequest()
                app.p2pEngine.respondIncomingOffer(false)
            }
            NotificationHelper.ACTION_CANCEL -> {
                app.notificationHelper.cancelIncomingRequest()
                app.p2pEngine.cancelActiveTransfer()
                TransferForegroundService.stop(context)
            }
        }
    }
}
