package com.focusguard.streakreport.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.widget.RemoteViews
import com.focusguard.R
import com.focusguard.streakreport.data.StreakRepository
import com.focusguard.streakreport.logic.RecoveryProjection
import com.focusguard.streakreport.logic.StreakAnalysis
import com.focusguard.streakreport.logic.StringsBn.t
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min

/** Home screen version of the "Streak trend, last 30 days" chart in Insights. */
class StreakTrendWidgetProvider : LiveStreakWidgetProvider() {

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        render(context, appWidgetManager, appWidgetId)
    }

    companion object {
        fun render(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            val data = StreakRepository(context).load()
            val lang = data.cfg.lang
            val today = LocalDate.now()
            val runs = StreakAnalysis.runs(data.days, today)
            val days = (29 downTo 0).map { today.minusDays(it.toLong()) }
            val values = days.map { runs.out[it.toString()] ?: 0 }
            val relapses = days.map { data.days[it.toString()] == "x" }
            val recorded = days.count { data.days[it.toString()] != null }
            val clean = days.count { data.days[it.toString()] == "c" }
            val rate = if (recorded == 0) "–" else "${clean * 100 / recorded}%"

            val views = RemoteViews(context.packageName, R.layout.widget_streak_trend)
            views.setTextViewText(R.id.tv_trend_title, t(lang, "Streak trend", "স্ট্রিকের ওঠানামা"))
            views.setTextViewText(R.id.tv_trend_current, t(lang, "${runs.cur}d", "${runs.cur} দিন"))
            views.setTextViewText(
                R.id.tv_trend_summary,
                t(
                    lang,
                    "Best ${runs.best}d • 30-day clean $rate",
                    "সেরা ${runs.best} দিন • ৩০ দিনে clean $rate"
                )
            )

            val locale = if (lang == "bn") Locale("bn", "BD") else Locale("en", "GB")
            val format = DateTimeFormatter.ofPattern("d MMM", locale)
            val proj = runCatching {
                RecoveryProjection.compute(
                    days = data.days,
                    today = today,
                    historicalBestDays = maxOf(28, data.recovery.bestDays, runs.best)
                )
            }.getOrNull()
            val projText: CharSequence = if (proj == null || proj.currentStreak <= 0) {
                ""
            } else {
                val enFmt = DateTimeFormatter.ofPattern("d MMM", Locale("en", "GB"))
                val k = proj.currentStreak
                val fastDays = kotlin.math.round(proj.recoverCurrentGoodDays).toLong().coerceAtLeast(k.toLong())
                val maxDays = kotlin.math.round(proj.recoverCurrentNowDays).toLong().coerceAtLeast(fastDays)
                val maxDateStr = today.plusDays(maxDays).format(enFmt)
                val dayToken = "${maxDays}d"
                val prefix = "⚠ Slip resets ${k}d → "
                val full = "$prefix$dayToken to recover ($maxDateStr)"
                SpannableString(full).apply {
                    setSpan(ForegroundColorSpan(0xFFFBBF24.toInt()), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    val dStart = prefix.length
                    val dEnd = dStart + dayToken.length
                    setSpan(ForegroundColorSpan(0xFFF87171.toInt()), dStart, dEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(StyleSpan(Typeface.BOLD), dStart, dEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            views.setTextViewText(R.id.tv_trend_projection, projText)

            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 300
            val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 180
            views.setImageViewBitmap(
                R.id.iv_trend_chart,
                drawChart(
                    context,
                    (widthDp - 28).coerceAtLeast(120),
                    (heightDp - 98).coerceAtLeast(50),
                    values,
                    relapses,
                    days.first().format(format),
                    days.last().format(format)
                )
            )
            StreakWidgets.openStreakReport(context, views, R.id.widget_trend_root, appWidgetId + 8400)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun drawChart(
            context: Context,
            widthDp: Int,
            heightDp: Int,
            values: List<Int>,
            relapses: List<Boolean>,
            firstLabel: String,
            lastLabel: String
        ): Bitmap {
            // Capped so the bitmap stays well within the RemoteViews memory limit.
            val scale = min(
                context.resources.displayMetrics.density,
                min(1000f / widthDp, 600f / heightDp)
            )
            val safeScale = if (scale.isFinite() && scale > 0f) scale else 1f
            val wPx = (widthDp * safeScale).toInt().coerceAtLeast(1)
            val hPx = (heightDp * safeScale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.scale(safeScale, safeScale)

            val max = maxOf(4, values.maxOrNull() ?: 0)
            val mid = (max + 1) / 2
            val left = 18f
            val right = widthDp - 5f
            val top = 6f
            val bottom = heightDp - 17f
            fun x(i: Int) = left + (right - left) * i / (values.size - 1)
            fun y(v: Int) = bottom - (bottom - top) * v / max

            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF8D9AAE.toInt()
                textSize = 9.5f
            }
            val grid = Paint().apply {
                color = 0xFF242A32.toInt()
                strokeWidth = 1f
            }
            listOf(0, mid, max).forEach { v ->
                canvas.drawLine(left, y(v), right, y(v), grid)
                canvas.drawText("$v", 0f, y(v) + 3.5f, text)
            }

            val line = Path()
            values.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
            val area = Path(line).apply {
                lineTo(right, bottom)
                lineTo(left, bottom)
                close()
            }
            canvas.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, top, 0f, bottom, 0x5510B981, 0x0010B981, Shader.TileMode.CLAMP
                )
            })
            canvas.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF10B981.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 2f
                strokeJoin = Paint.Join.ROUND
            })
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF87171.toInt() }
            relapses.forEachIndexed { i, relapsed -> if (relapsed) canvas.drawCircle(x(i), bottom, 3f, dot) }

            canvas.drawText(firstLabel, left, heightDp - 3f, text)
            text.textAlign = Paint.Align.RIGHT
            canvas.drawText(lastLabel, right, heightDp - 3f, text)
            return bitmap
        }
    }
}
