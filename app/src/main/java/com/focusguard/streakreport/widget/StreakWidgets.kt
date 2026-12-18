package com.focusguard.streakreport.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import com.focusguard.ui.MainActivity
import java.time.LocalDate
import java.time.ZoneId

/** Shared live-refresh logic for the StreakReport home screen widgets. */
object StreakWidgets {
    const val ACTION_REFRESH = "com.focusguard.action.REFRESH_STREAK_WIDGETS"
    private const val TAG = "StreakWidgets"
    private const val REQ_PERIODIC = 9101
    private const val REQ_MIDNIGHT = 9102

    fun refreshAllAsync(context: Context) {
        val app = context.applicationContext
        Thread { refreshAll(app) }.apply {
            name = "StreakWidgetsRefresh"
            isDaemon = true
            start()
        }
    }

    fun refreshAll(context: Context) {
        val app = context.applicationContext
        try {
            val mgr = AppWidgetManager.getInstance(app)
            ids(app, mgr, TodaysAlertWidgetProvider::class.java).forEach { id ->
                try {
                    TodaysAlertWidgetProvider.render(app, mgr, id)
                } catch (error: Throwable) {
                    Log.e(TAG, "Could not refresh Today's Alert widget $id", error)
                }
            }
            ids(app, mgr, StreakTrendWidgetProvider::class.java).forEach { id ->
                try {
                    StreakTrendWidgetProvider.render(app, mgr, id)
                } catch (error: Throwable) {
                    Log.e(TAG, "Could not refresh Streak Trend widget $id", error)
                }
            }
        } catch (error: Throwable) {
            Log.e(TAG, "Could not refresh widgets", error)
        }
    }

    /** Every ~15 minutes while the device is awake, and once just after midnight. */
    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        alarms.setInexactRepeating(
            AlarmManager.RTC,
            System.currentTimeMillis() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
            AlarmManager.INTERVAL_FIFTEEN_MINUTES,
            refreshIntent(context, REQ_PERIODIC)
        )
        val midnight = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault())
            .toInstant().toEpochMilli() + 5_000L
        alarms.set(AlarmManager.RTC, midnight, refreshIntent(context, REQ_MIDNIGHT))
    }

    fun cancelIfUnused(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        if (ids(context, mgr, TodaysAlertWidgetProvider::class.java).isNotEmpty() ||
            ids(context, mgr, StreakTrendWidgetProvider::class.java).isNotEmpty()
        ) return
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        alarms.cancel(refreshIntent(context, REQ_PERIODIC))
        alarms.cancel(refreshIntent(context, REQ_MIDNIGHT))
    }

    fun refreshIntent(context: Context, requestCode: Int): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode,
        Intent(context, TodaysAlertWidgetProvider::class.java).setAction(ACTION_REFRESH),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun openStreakReport(context: Context, views: RemoteViews, viewId: Int, requestCode: Int) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("screen_mode", "streak_report")
        }
        views.setOnClickPendingIntent(
            viewId,
            PendingIntent.getActivity(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
    }

    private fun ids(context: Context, mgr: AppWidgetManager, cls: Class<*>): IntArray =
        mgr.getAppWidgetIds(ComponentName(context, cls)) ?: IntArray(0)
}

abstract class LiveStreakWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            StreakWidgets.ACTION_REFRESH,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                StreakWidgets.refreshAll(context)
                StreakWidgets.schedule(context)
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        StreakWidgets.refreshAll(context)
        StreakWidgets.schedule(context)
    }

    override fun onDisabled(context: Context) {
        StreakWidgets.cancelIfUnused(context)
    }
}
