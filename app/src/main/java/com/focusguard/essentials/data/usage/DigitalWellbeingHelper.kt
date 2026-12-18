package com.focusguard.essentials.data.usage

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Reads daily foreground app screen time from Android's UsageStatsManager
 * (same source as Digital Wellbeing), excluding Quran, Hadith, Samsung Notes,
 * Focus Guard / study essentials, and system/launcher utilities.
 */
object DigitalWellbeingHelper {

    private val EXCLUDED_EXACT_PACKAGES = setOf(
        "com.samsung.android.app.notes",
        "com.samsung.android.app.snotes",
        "com.google.android.keep",
        "com.google.android.apps.docs",
        "com.google.android.apps.docs.editors.docs",
        "com.google.android.apps.docs.editors.sheets",
        "com.google.android.apps.docs.editors.slides",
        "com.google.android.apps.classroom",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.samsung.android.incallui",
        "com.android.settings",
        "com.android.systemui",
        "com.sec.android.app.launcher",
        "com.google.android.apps.nexuslauncher",
        "com.android.launcher",
        "com.android.launcher3",
        "com.samsung.android.calendar",
        "com.google.android.calendar",
        "com.sec.android.app.popupcalculator",
        "com.google.android.calculator",
        "com.sec.android.app.clockpackage",
        "com.google.android.deskclock",
        "com.google.android.apps.wellbeing",
        "com.samsung.android.forest"
    )

    private val EXCLUDED_KEYWORDS = listOf(
        "quran", "alquran", "mushaf", "tarteel", "ayah",
        "hadith", "hadees", "bukhari", "sunnah", "islamqa", "islam360",
        "snotes", "samsung notes", "samsung.android.app.notes",
        "focusguard", "study", "anki", "obsidian", "notion",
        "khanacademy", "coursera", "udemy", "duolingo",
        "dictionary", "ebook", "pdfreader", "launcher", "systemui", "inputmethod"
    )

    fun hasUsageAccess(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    fun openUsageAccessSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val fallback = Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            } catch (_: Exception) {}
        }
    }

    fun isExcludedApp(context: Context, packageName: String, labelCache: MutableMap<String, String>): Boolean {
        val pkg = packageName.lowercase()
        if (pkg == context.packageName.lowercase()) return true
        if (pkg in EXCLUDED_EXACT_PACKAGES) return true
        if (EXCLUDED_KEYWORDS.any { pkg.contains(it) }) return true

        val label = labelCache.getOrPut(pkg) {
            try {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getApplicationInfo(pkg, 0)
                }
                context.packageManager.getApplicationLabel(info).toString().lowercase()
            } catch (_: Exception) {
                ""
            }
        }
        if (label.isNotEmpty() && EXCLUDED_KEYWORDS.any { label.contains(it) }) return true
        return false
    }

    /**
     * Returns wasted foreground screen time (in minutes) for [dateIso] (yyyy-MM-dd),
     * or `null` if Usage Access permission is not granted or stats cannot be queried.
     */
    fun getWastedScreenTimeMinutes(context: Context, dateIso: String): Int? {
        if (!hasUsageAccess(context)) return null
        val mgr = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        return try {
            val date = LocalDate.parse(dateIso)
            val zone = ZoneId.systemDefault()
            val startMs = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val endOfDayMs = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val nowMs = System.currentTimeMillis()
            val endMs = minOf(endOfDayMs, nowMs)
            if (endMs <= startMs) return 0

            val events = mgr.queryEvents(startMs, endMs) ?: return 0
            val event = UsageEvents.Event()
            val activeStart = mutableMapOf<String, Long>()
            val perAppMs = mutableMapOf<String, Long>()

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        activeStart[pkg] = event.timeStamp
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED -> {
                        val s = activeStart.remove(pkg)
                        if (s != null && event.timeStamp > s) {
                            perAppMs[pkg] = (perAppMs[pkg] ?: 0L) + (event.timeStamp - s)
                        }
                    }
                }
            }
            // Close any app still open right now (for today's date)
            activeStart.forEach { (pkg, s) ->
                if (endMs > s) {
                    perAppMs[pkg] = (perAppMs[pkg] ?: 0L) + (endMs - s)
                }
            }

            val labelCache = mutableMapOf<String, String>()
            val wastedMs = perAppMs.entries
                .filter { (pkg, ms) -> ms > 0L && !isExcludedApp(context, pkg, labelCache) }
                .sumOf { it.value }

            (wastedMs / 60_000.0).roundToInt().coerceIn(0, 24 * 60)
        } catch (_: Exception) {
            null
        }
    }
}
