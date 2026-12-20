package com.example.core.transfer

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.TransferActionReceiver

/**
 * Interactive notification manager with 3 dedicated channels:
 * 1. Incoming requests (high priority, Accept/Decline actions, permission-gated full-screen intent)
 * 2. Active transfers (low priority silent live progress bar + Cancel action)
 * 3. Completed files (default priority, direct Open & Show in folder actions)
 */
class NotificationHelper(private val context: Context) {
    companion object {
        const val CHANNEL_REQUESTS = "dropr_incoming_requests"
        const val CHANNEL_ACTIVE = "dropr_active_transfers"
        const val CHANNEL_COMPLETED = "dropr_completed_transfers"

        const val NOTIFICATION_ID_INCOMING = 4101
        const val NOTIFICATION_ID_ACTIVE = 4102
        const val NOTIFICATION_ID_COMPLETED_BASE = 4200

        const val ACTION_ACCEPT = "com.example.action.ACCEPT_TRANSFER"
        const val ACTION_DECLINE = "com.example.action.DECLINE_TRANSFER"
        const val ACTION_CANCEL = "com.example.action.CANCEL_TRANSFER"
    }

    private val manager: NotificationManager? = context.getSystemService(NotificationManager::class.java)

    fun ensureChannels() {
        val nm = manager ?: return
        val requests = NotificationChannel(
            CHANNEL_REQUESTS,
            context.getString(R.string.notif_channel_requests),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notif_channel_requests_desc)
            enableVibration(true)
        }
        val active = NotificationChannel(
            CHANNEL_ACTIVE,
            context.getString(R.string.notif_channel_active),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_active_desc)
            setShowBadge(false)
        }
        val completed = NotificationChannel(
            CHANNEL_COMPLETED,
            context.getString(R.string.notif_channel_completed),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notif_channel_completed_desc)
        }
        runCatching { nm.createNotificationChannels(listOf(requests, active, completed)) }
    }

    fun canUseFullScreenIntent(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching { manager?.canUseFullScreenIntent() == true }.getOrDefault(false)
        } else {
            true
        }

    private fun openAppPendingIntent(): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun actionBroadcastIntent(requestCode: Int, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, TransferActionReceiver::class.java).apply { this.action = action },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    @SuppressLint("MissingPermission")
    fun showIncomingRequest(senderName: String, fileName: String, sizeBytes: Long) {
        ensureChannels()
        val openIntent = openAppPendingIntent()
        val acceptIntent = actionBroadcastIntent(1, ACTION_ACCEPT)
        val declineIntent = actionBroadcastIntent(2, ACTION_DECLINE)

        val fullScreenAllowed = canUseFullScreenIntent()
        val text = if (fullScreenAllowed) {
            context.getString(R.string.notif_incoming_body, senderName, formatByteSize(sizeBytes))
        } else {
            context.getString(R.string.notif_incoming_body_no_fsi, senderName, formatByteSize(sizeBytes))
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_REQUESTS)
            .setSmallIcon(R.drawable.ic_dropr_waves)
            .setContentTitle(context.getString(R.string.notif_incoming_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setTimeoutAfter(TransferStateMachine.REQUEST_TIMEOUT_SECONDS * 1000L)
            .addAction(0, context.getString(R.string.action_decline), declineIntent)
            .addAction(0, context.getString(R.string.action_accept), acceptIntent)

        if (fullScreenAllowed) {
            builder.setFullScreenIntent(openIntent, true)
        }
        runCatching { manager?.notify(NOTIFICATION_ID_INCOMING, builder.build()) }
    }

    /** Builds the foreground service notification for active transfers or brief nearby receive mode. */
    fun buildActiveTransferNotification(
        title: String,
        subtitle: String,
        progressPercent: Int?,
        showCancelAction: Boolean = true,
    ): Notification {
        ensureChannels()
        val builder = NotificationCompat.Builder(context, CHANNEL_ACTIVE)
            .setSmallIcon(R.drawable.ic_dropr_waves)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAppPendingIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (progressPercent != null) {
            builder.setProgress(100, progressPercent.coerceIn(0, 100), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        if (showCancelAction) {
            builder.addAction(
                0,
                context.getString(R.string.action_cancel),
                actionBroadcastIntent(3, ACTION_CANCEL),
            )
        }
        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun updateActiveTransfer(title: String, subtitle: String, progressPercent: Int?) {
        val notif = buildActiveTransferNotification(title, subtitle, progressPercent)
        runCatching { manager?.notify(NOTIFICATION_ID_ACTIVE, notif) }
    }

    @SuppressLint("MissingPermission")
    fun showCompletedReceived(
        fileName: String,
        senderName: String,
        savedLocationLabel: String,
        savedUri: String,
        mimeType: String,
    ) {
        val nm = manager ?: return
        ensureChannels()
        val notifId = NOTIFICATION_ID_COMPLETED_BASE + ((System.currentTimeMillis() and 0xFF).toInt())
        val openFilePending = runCatching {
            PendingIntent.getActivity(
                context,
                notifId,
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(savedUri), mimeType.ifBlank { "*/*" })
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull() ?: return
        val openFolderPending = PendingIntent.getActivity(
            context,
            notifId + 1000,
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "vnd.android.document/directory",
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_COMPLETED)
            .setSmallIcon(R.drawable.ic_dropr_waves)
            .setContentTitle(context.getString(R.string.notif_completed_title))
            .setContentText(context.getString(R.string.notif_completed_body, senderName, savedLocationLabel))
            .setContentIntent(openFilePending)
            .setAutoCancel(true)
            .addAction(0, context.getString(R.string.action_open), openFilePending)
            .addAction(0, context.getString(R.string.action_show_in_folder), openFolderPending)
            .build()

        runCatching { nm.notify(notifId, notif) }
    }

    fun cancelIncomingRequest() {
        runCatching { manager?.cancel(NOTIFICATION_ID_INCOMING) }
    }

    fun cancelActiveTransfer() {
        runCatching { manager?.cancel(NOTIFICATION_ID_ACTIVE) }
    }
}
