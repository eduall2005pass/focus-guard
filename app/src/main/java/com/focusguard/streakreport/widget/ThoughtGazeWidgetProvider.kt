package com.focusguard.streakreport.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.focusguard.R

class ThoughtGazeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildViews(context))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
            refreshAll(context)
        }
    }

    private fun buildViews(context: Context): RemoteViews {
        val counts = ThoughtGazeTrackerStore.todayCounts(context)
        val views = RemoteViews(context.packageName, R.layout.widget_thought_gaze)
        views.setTextViewText(R.id.tv_thought_count, counts.thoughts.toString())
        views.setTextViewText(R.id.tv_gaze_count, counts.gazeSlips.toString())
        views.setTextViewText(R.id.tv_resisted_count, counts.resisted.toString())

        views.setOnClickPendingIntent(R.id.btn_thought, makeActionIntent(context, ThoughtGazeActionReceiver.ACTION_INC_THOUGHT, 9101))
        views.setOnClickPendingIntent(R.id.btn_gaze, makeActionIntent(context, ThoughtGazeActionReceiver.ACTION_INC_GAZE, 9102))
        views.setOnClickPendingIntent(R.id.btn_resisted, makeActionIntent(context, ThoughtGazeActionReceiver.ACTION_INC_RESISTED, 9103))
        views.setOnClickPendingIntent(R.id.btn_undo_last, makeActionIntent(context, ThoughtGazeActionReceiver.ACTION_UNDO_LAST, 9104))
        return views
    }

    private fun makeActionIntent(context: Context, action: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, ThoughtGazeActionReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        fun refreshAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, ThoughtGazeWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                ThoughtGazeWidgetProvider().onUpdate(context, mgr, ids)
            }
        }
    }
}
