package com.focusguard.streakreport.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.focusguard.R
import com.focusguard.streakreport.data.StreakRepository
import com.focusguard.streakreport.logic.StreakAnalysis
import com.focusguard.streakreport.logic.StringsBn.t
import com.focusguard.ui.MainActivity
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class TodaysAlertWidgetProvider : AppWidgetProvider() {

    companion object {
        const val EXTRA_SCREEN_MODE = "screen_mode"
        const val SCREEN_MODE_STREAK_REPORT = "streak_report"

        fun refreshAll(context: Context) {
            try {
                val appContext = context.applicationContext
                val mgr = AppWidgetManager.getInstance(appContext)
                val ids = mgr.getAppWidgetIds(ComponentName(appContext, TodaysAlertWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) {
                    ids.forEach { id -> updateWidget(appContext, mgr, id) }
                }
            } catch (_: Exception) {
            }
        }

        private fun updateWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_todays_alert)
            val data = StreakRepository(context).load()
            val lang = data.cfg.lang
            val today = LocalDate.now()
            val todayStr = today.toString()
            val nowTime = LocalTime.now()

            val analysis = StreakAnalysis.analyze(data, todayStr)
            val forecast = StreakAnalysis.forecast(
                today.plusDays(1).toString(),
                data.checkins[todayStr],
                data.days,
                analysis.observations
            )
            val alerts = StreakAnalysis.buildTodayAlerts(data, analysis, forecast, today, nowTime.hour)
            val runs = StreakAnalysis.runs(data.days, today)

            views.setTextViewText(R.id.tv_alert_title, t(lang, "Today's Alert", "আজকের সতর্কতা"))
            views.setTextViewText(
                R.id.tv_alert_streak,
                if (runs.cur == 1) t(lang, "1d streak", "১ দিন স্ট্রিক")
                else t(lang, "${runs.cur}d streak", "${runs.cur} দিন স্ট্রিক")
            )

            if (alerts.isNotEmpty()) {
                views.setTextViewText(R.id.tv_alert_badge, t(lang, "${alerts.size} Alert", "${alerts.size} সতর্কতা"))
                views.setTextColor(R.id.tv_alert_badge, 0xFFFBBF24.toInt())
                views.setInt(R.id.tv_alert_badge, "setBackgroundResource", R.drawable.bg_todays_alert_badge_amber)
                views.setTextViewText(R.id.tv_alert_line1, "• ${alerts[0]}")
                views.setTextColor(R.id.tv_alert_line1, 0xFFE2E8F0.toInt())

                if (alerts.size >= 2) {
                    views.setViewVisibility(R.id.tv_alert_line2, View.VISIBLE)
                    views.setTextViewText(R.id.tv_alert_line2, "• ${alerts[1]}")
                } else {
                    views.setViewVisibility(R.id.tv_alert_line2, View.GONE)
                }

                if (alerts.size >= 3) {
                    views.setViewVisibility(R.id.tv_alert_line3, View.VISIBLE)
                    views.setTextViewText(R.id.tv_alert_line3, "• ${alerts[2]}")
                } else {
                    views.setViewVisibility(R.id.tv_alert_line3, View.GONE)
                }
            } else {
                views.setTextViewText(R.id.tv_alert_badge, t(lang, "All Clear", "নিরাপদ"))
                views.setTextColor(R.id.tv_alert_badge, 0xFF34D399.toInt())
                views.setInt(R.id.tv_alert_badge, "setBackgroundResource", R.drawable.bg_todays_alert_badge_green)
                views.setTextViewText(
                    R.id.tv_alert_line1,
                    t(lang, "No active risk alerts right now. Stay steady.", "এখন কোনো ঝুঁকির সতর্কতা নেই। স্থির থাকুন।")
                )
                views.setTextColor(R.id.tv_alert_line1, 0xFF94A3B8.toInt())
                views.setViewVisibility(R.id.tv_alert_line2, View.GONE)
                views.setViewVisibility(R.id.tv_alert_line3, View.GONE)
            }

            val timeText = nowTime.format(DateTimeFormatter.ofPattern("HH:mm"))
            views.setTextViewText(R.id.tv_alert_updated, t(lang, "Updated $timeText", "আপডেট $timeText"))
            views.setTextViewText(R.id.tv_alert_open, t(lang, "Open StreakReport →", "StreakReport খুলুন →"))

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_SCREEN_MODE, SCREEN_MODE_STREAK_REPORT)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId + 4200,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_todays_alert_root, pendingIntent)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }
}
