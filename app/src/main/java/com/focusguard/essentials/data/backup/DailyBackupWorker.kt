package com.focusguard.essentials.data.backup

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DailyBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (!LocalAutoBackupManager.isEnabled(applicationContext)) {
            LocalAutoBackupManager.markStatus(applicationContext, "DISABLED")
            return Result.success()
        }

        return try {
            withContext(Dispatchers.IO) {
                LocalAutoBackupManager.performLocalBackup(applicationContext)
            }
            DailyBackupScheduler.scheduleNextDayBackup(applicationContext)
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < MAX_RETRIES) {
                LocalAutoBackupManager.markStatus(
                    applicationContext,
                    "RETRYING",
                    e.message ?: e.javaClass.simpleName
                )
                Result.retry()
            } else {
                LocalAutoBackupManager.markStatus(
                    applicationContext,
                    "FAILED",
                    e.message ?: e.javaClass.simpleName
                )
                DailyBackupScheduler.scheduleNextDayBackup(applicationContext)
                Result.failure()
            }
        }
    }

    companion object {
        private const val MAX_RETRIES = 3
    }
}
