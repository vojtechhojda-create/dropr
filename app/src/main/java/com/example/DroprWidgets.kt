package com.example

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.core.transfer.DroprPowerController

/**
 * Shared helper rendering and refreshing both Dropr home screen widgets
 * (compact Power toggle & Quick Actions bar).
 */
object DroprWidgets {
    const val ACTION_TOGGLE_POWER = "com.example.widget.ACTION_TOGGLE_POWER"
    const val EXTRA_OPEN_QR_SCANNER = "com.example.extra.OPEN_QR_SCANNER"
    const val EXTRA_OPEN_SEND_PICKER = "com.example.extra.OPEN_SEND_PICKER"

    fun updateAllWidgets(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val awake = DroprPowerController.isAwakePersisted(context)

        val powerIds = manager.getAppWidgetIds(ComponentName(context, DroprPowerWidgetProvider::class.java))
        powerIds.forEach { id ->
            manager.updateAppWidget(id, buildPowerViews(context, awake))
        }

        val actionIds = manager.getAppWidgetIds(ComponentName(context, DroprQuickActionsWidgetProvider::class.java))
        actionIds.forEach { id ->
            manager.updateAppWidget(id, buildQuickActionViews(context, awake))
        }
    }

    private fun buildPowerViews(context: Context, awake: Boolean): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_dropr_power).apply {
            setImageViewResource(
                R.id.widget_power_dot,
                if (awake) R.drawable.bg_widget_dot_on else R.drawable.bg_widget_dot_off,
            )
            setTextViewText(
                R.id.widget_power_status,
                context.getString(if (awake) R.string.tile_state_on else R.string.tile_state_off),
            )
            setTextViewText(
                R.id.widget_power_toggle,
                context.getString(if (awake) R.string.widget_action_sleep else R.string.widget_action_wake),
            )
            setInt(
                R.id.widget_power_toggle,
                "setBackgroundResource",
                if (awake) R.drawable.bg_widget_btn_active else R.drawable.bg_widget_btn_muted,
            )
            setOnClickPendingIntent(R.id.widget_power_root, openAppIntent(context, 1001))
            setOnClickPendingIntent(R.id.widget_power_toggle, toggleBroadcastIntent(context))
        }

    private fun buildQuickActionViews(context: Context, awake: Boolean): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_dropr_actions).apply {
            setImageViewResource(
                R.id.widget_actions_dot,
                if (awake) R.drawable.bg_widget_dot_on else R.drawable.bg_widget_dot_off,
            )
            setTextViewText(
                R.id.widget_actions_status,
                context.getString(if (awake) R.string.tile_state_on else R.string.tile_state_off),
            )
            setTextViewText(
                R.id.widget_actions_toggle,
                context.getString(if (awake) R.string.widget_action_sleep else R.string.widget_action_wake),
            )
            setInt(
                R.id.widget_actions_toggle,
                "setBackgroundResource",
                if (awake) R.drawable.bg_widget_btn_active else R.drawable.bg_widget_btn_muted,
            )
            setOnClickPendingIntent(R.id.widget_actions_header, openAppIntent(context, 1002))
            setOnClickPendingIntent(R.id.widget_actions_toggle, toggleBroadcastIntent(context))
            setOnClickPendingIntent(
                R.id.widget_actions_scan,
                openAppIntent(context, 1003, extraFlag = EXTRA_OPEN_QR_SCANNER),
            )
            setOnClickPendingIntent(
                R.id.widget_actions_send,
                openAppIntent(context, 1004, extraFlag = EXTRA_OPEN_SEND_PICKER),
            )
        }

    private fun toggleBroadcastIntent(context: Context): PendingIntent {
        val intent = Intent(context, DroprPowerWidgetProvider::class.java).apply {
            action = ACTION_TOGGLE_POWER
        }
        return PendingIntent.getBroadcast(
            context,
            2001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openAppIntent(
        context: Context,
        requestCode: Int,
        extraFlag: String? = null,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (extraFlag != null) putExtra(extraFlag, true)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/** Compact 3x1 home screen widget to turn Dropr off (sleep) or wake it up. */
class DroprPowerWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        DroprWidgets.updateAllWidgets(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == DroprWidgets.ACTION_TOGGLE_POWER) {
            val app = context.applicationContext as? DroprApplication
            if (app != null) {
                app.powerController.toggle()
            } else {
                DroprWidgets.updateAllWidgets(context)
            }
        }
    }
}

/** 4x1 home screen widget with Wake/Sleep toggle, QR scanner shortcut, and in-app Send shortcut. */
class DroprQuickActionsWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        DroprWidgets.updateAllWidgets(context)
    }
}
