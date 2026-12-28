package com.focusguard.study.filter

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Battery- and data-friendly weekly updater for enabled blocklist URL subscriptions.
 * Runs only on unmetered Wi-Fi when battery is not low, never polling or holding wakelocks.
 */
class BlocklistUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val repo = DomainBlocklistRepository.getInstance(applicationContext)
            val ok = repo.updateAllEnabledSourcesBlocking()
            if (ok) Result.success() else Result.retry()
        } catch (e: Exception) {
            Log.w(TAG, "Scheduled blocklist update notice: ${e.message}")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "FocusGuard_BlocklistWk"
        private const val UNIQUE_WORK_NAME = "focus_guard_weekly_blocklist_update"

        fun ensureScheduled(context: Context) {
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresBatteryNotLow(true)
                    .build()

                val request = PeriodicWorkRequestBuilder<BlocklistUpdateWorker>(
                    7, TimeUnit.DAYS
                )
                    .setConstraints(constraints)
                    .build()

                WorkManager.getInstance(context.applicationContext ?: context)
                    .enqueueUniquePeriodicWork(
                        UNIQUE_WORK_NAME,
                        ExistingPeriodicWorkPolicy.KEEP,
                        request
                    )
            } catch (e: Exception) {
                Log.w(TAG, "Could not schedule weekly blocklist update: ${e.message}")
            }
        }
    }
}
