package com.focusguard.essentials.data.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.time.ZoneId
import java.util.concurrent.TimeUnit

object DailyBackupScheduler {
    const val UNIQUE_WORK_NAME = "focus_guard_daily_downloads_backup"

    fun ensureScheduled(context: Context) {
        val appCtx = context.applicationContext
        if (!LocalAutoBackupManager.isEnabled(appCtx)) {
            cancelScheduled(appCtx)
            return
        }
        val prefs = LocalAutoBackupManager.preferences(appCtx)
        val now = System.currentTimeMillis()
        val nextMillis = prefs.getLong(LocalAutoBackupManager.KEY_NEXT_SCHEDULED_MILLIS, 0L)
        val zoneId = ZoneId.systemDefault().id
        val replace = BackupScheduleCalculator.timezoneChanged(
            prefs.getString(LocalAutoBackupManager.KEY_LAST_TIMEZONE_ID, null),
            zoneId
        ) || nextMillis <= now
        enqueue(appCtx, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)
    }

    fun scheduleNextDayBackup(context: Context) {
        val appCtx = context.applicationContext
        if (!LocalAutoBackupManager.isEnabled(appCtx)) {
            cancelScheduled(appCtx)
            return
        }
        enqueue(appCtx, ExistingWorkPolicy.REPLACE)
    }

    fun rescheduleForTimeOrZoneChange(context: Context) {
        scheduleNextDayBackup(context.applicationContext)
    }

    fun cancelScheduled(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }

    private fun enqueue(context: Context, policy: ExistingWorkPolicy) {
        val prefs = LocalAutoBackupManager.preferences(context)
        val schedule = BackupScheduleCalculator.calculate(System.currentTimeMillis())
        val request = OneTimeWorkRequestBuilder<DailyBackupWorker>()
            .setInitialDelay(schedule.delayMillis, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        prefs.edit()
            .putLong(LocalAutoBackupManager.KEY_NEXT_SCHEDULED_MILLIS, schedule.nextScheduledMillis)
            .putString(LocalAutoBackupManager.KEY_LAST_TIMEZONE_ID, ZoneId.systemDefault().id)
            .apply()
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_WORK_NAME, policy, request)
    }
}
