package com.focusguard.policy

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import java.util.Calendar
import java.util.Locale

object DowntimeManager {

    const val DOWNTIME_START_HOUR = 23 // 11:00 PM
    const val DOWNTIME_END_HOUR = 6    // 6:00 AM

    val DOWNTIME_ALLOWED_PACKAGES: Set<String> = setOf(
        "com.google.android.apps.maps",
        "com.greentech.quran",
        "com.brilliant.connect.com.bd",
        "com.samsung.android.dialer",
        "com.android.phone",
        "com.android.server.telecom",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.incallui",
        "com.ubercab",
        "com.sec.android.app.clockpackage",
        "com.google.android.deskclock",
        "com.android.deskclock",
        "com.focusguard",
        "com.android.systemui",
        "com.sec.android.app.launcher",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "ridmik.keyboard",
        "net.ridmik.keyboard"
    )

    private val SYSTEM_ESSENTIAL_DOWNTIME_PACKAGES: Set<String> = setOf(
        "com.samsung.android.dialer",
        "com.android.phone",
        "com.android.server.telecom",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.incallui",
        "com.sec.android.app.clockpackage",
        "com.google.android.deskclock",
        "com.android.deskclock",
        "com.focusguard",
        "com.android.systemui",
        "com.sec.android.app.launcher",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard"
    )

    fun ensureConfigLoaded(context: Context) {
        try {
            PolicyConfigRepository.getInstance(context.applicationContext)
            HighRiskHourGuard.ensureLoaded(context.applicationContext)
        } catch (_: Exception) {
        }
    }

    fun isDowntimeActive(context: Context, calendar: Calendar = Calendar.getInstance()): Boolean {
        ensureConfigLoaded(context)
        return isDowntimeActive(calendar)
    }

    fun isNightlyDowntimeActive(calendar: Calendar = Calendar.getInstance()): Boolean {
        val cfg = PolicyConfigRepository.cachedConfig
        if (!cfg.downtimeEnabled) {
            return false
        }
        val nowMins = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        val startMins = cfg.downtimeStartHour * 60 + cfg.downtimeStartMinute
        val endMins = cfg.downtimeEndHour * 60 + cfg.downtimeEndMinute
        return if (startMins <= endMins) {
            nowMins in startMins until endMins
        } else {
            nowMins >= startMins || nowMins < endMins
        }
    }

    fun isHighRiskHourActive(calendar: Calendar = Calendar.getInstance()): Boolean {
        return HighRiskHourGuard.isHighRiskHourActiveCached(calendar)
    }

    fun isHighRiskHourActive(context: Context, calendar: Calendar = Calendar.getInstance()): Boolean {
        ensureConfigLoaded(context)
        return HighRiskHourGuard.isHighRiskHourActiveCached(calendar)
    }

    /**
     * Returns true when a daytime High-Risk Hour lock is active outside the scheduled Nightly Downtime window.
     */
    fun isHighRiskOnlyActive(calendar: Calendar = Calendar.getInstance()): Boolean {
        return !isNightlyDowntimeActive(calendar) && HighRiskHourGuard.isHighRiskHourActiveCached(calendar)
    }

    fun isHighRiskOnlyActive(context: Context, calendar: Calendar = Calendar.getInstance()): Boolean {
        ensureConfigLoaded(context)
        return isHighRiskOnlyActive(calendar)
    }

    fun isDowntimeActive(calendar: Calendar = Calendar.getInstance()): Boolean {
        return isNightlyDowntimeActive(calendar) || HighRiskHourGuard.isHighRiskHourActiveCached(calendar)
    }

    fun isPackageAllowedDuringDowntime(pkg: String, isSystemApp: Boolean = false): Boolean {
        val cfg = PolicyConfigRepository.cachedConfig
        if (cfg.downtimeAllowedPackages.contains(pkg) || SYSTEM_ESSENTIAL_DOWNTIME_PACKAGES.contains(pkg)) {
            return true
        }
        if (isSystemApp) {
            val lower = pkg.lowercase(Locale.ROOT)
            if (lower.contains("dialer") ||
                lower.contains("incallui") ||
                lower.contains("telecom") ||
                lower.contains("clockpackage") ||
                lower.contains("deskclock")
            ) {
                return true
            }
        }
        return false
    }

    fun isPackageAllowedDuringDowntime(context: Context, pkg: String): Boolean {
        ensureConfigLoaded(context)
        val isSystemApp = try {
            val appInfo = context.packageManager.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        } catch (_: Exception) {
            false
        }
        return isPackageAllowedDuringDowntime(pkg, isSystemApp)
    }
}
