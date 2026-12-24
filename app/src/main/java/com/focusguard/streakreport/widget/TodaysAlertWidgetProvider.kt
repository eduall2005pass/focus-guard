package com.focusguard.streakreport.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import com.focusguard.R
import com.focusguard.streakreport.data.StreakRepository
import com.focusguard.streakreport.logic.StreakAnalysis
import com.focusguard.streakreport.logic.StringsBn.t
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class TodaysAlertWidgetProvider : LiveStreakWidgetProvider() {

    companion object {
        fun render(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_todays_alert)
            val data = StreakRepository(context).load()
            val lang = data.cfg.lang
            val today = LocalDate.now()
            val todayStr = today.toString()
            val nowTime = LocalTime.now()

            val analysis = StreakAnalysis.analyze(data, todayStr)
            val tg = ThoughtGazeTrackerStore.countsForDate(context, todayStr)
            val forecast = StreakAnalysis.forecast(
                today.plusDays(1).toString(),
                data.checkins[todayStr],
                data.days,
                analysis.observations,
                data.log,
                data.highrisk,
                tg.thoughts,
                tg.gazeSlips
            )
            val alerts = StreakAnalysis.buildTodayAlerts(data, analysis, forecast, today, nowTime.hour)
            val runs = StreakAnalysis.runs(data.days, today)

            views.setTextViewText(R.id.tv_alert_title, t(lang, "Today's Alert", "আজকের সতর্কতা"))
            views.setTextViewText(R.id.tv_alert_streak, "${runs.cur}")
            views.setTextViewText(
                R.id.tv_alert_streak_label,
                t(lang, "day streak • best ${runs.best}", "দিনের স্ট্রিক • সেরা ${runs.best}")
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

            val timeText = nowTime.format(DateTimeFormatter.ofPattern("h:mm a"))
            views.setTextViewText(R.id.tv_alert_updated, t(lang, "Updated $timeText", "আপডেট $timeText"))
            views.setTextViewText(R.id.tv_alert_open, t(lang, "Open →", "খুলুন →"))
            views.setOnClickPendingIntent(R.id.tv_alert_refresh, StreakWidgets.refreshIntent(context, 9103))
            StreakWidgets.openStreakReport(context, views, R.id.widget_todays_alert_root, appWidgetId + 4200)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
