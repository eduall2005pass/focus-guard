package com.focusguard.policy

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.focusguard.ui.MainActivity
import java.util.Calendar

object DowntimeScheduler {

    private const val TAG = "FocusGuard_DowntimeSched"
    private const val REQ_START = 5201
    private const val REQ_END = 5202
    private const val REQ_PLAYSTORE_START = 5203
    private const val REQ_PLAYSTORE_END = 5204
    private const val REQ_SHOW_OFFSET = 100
    const val ACTION_DOWNTIME_START = "com.focusguard.action.DOWNTIME_START"
    const val ACTION_DOWNTIME_END = "com.focusguard.action.DOWNTIME_END"
    const val ACTION_PLAYSTORE_START = "com.focusguard.action.PLAYSTORE_START"
    const val ACTION_PLAYSTORE_END = "com.focusguard.action.PLAYSTORE_END"

    fun scheduleNextTransitions(context: Context) {
        val appCtx = context.applicationContext
        val cfg = PolicyConfigRepository.getInstance(appCtx).getConfig()
        if (!cfg.downtimeEnabled) {
            cancelDailyAlarm(appCtx, ACTION_DOWNTIME_START, REQ_START)
            cancelDailyAlarm(appCtx, ACTION_DOWNTIME_END, REQ_END)
        } else {
            scheduleDailyAlarm(appCtx, cfg.downtimeStartHour, cfg.downtimeStartMinute, ACTION_DOWNTIME_START, REQ_START)
            scheduleDailyAlarm(appCtx, cfg.downtimeEndHour, cfg.downtimeEndMinute, ACTION_DOWNTIME_END, REQ_END)
        }
        if (!cfg.playStoreScheduleEnabled) {
            cancelDailyAlarm(appCtx, ACTION_PLAYSTORE_START, REQ_PLAYSTORE_START)
            cancelDailyAlarm(appCtx, ACTION_PLAYSTORE_END, REQ_PLAYSTORE_END)
        } else {
            scheduleDailyAlarm(appCtx, cfg.playStoreStartHour, cfg.playStoreStartMinute, ACTION_PLAYSTORE_START, REQ_PLAYSTORE_START)
            scheduleDailyAlarm(appCtx, cfg.playStoreEndHour, cfg.playStoreEndMinute, ACTION_PLAYSTORE_END, REQ_PLAYSTORE_END)
        }
    }

    private fun cancelDailyAlarm(context: Context, action: String, requestCode: Int) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, DowntimeAlarmReceiver::class.java).apply {
                this.action = action
            }
            val pi = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        } catch (_: Exception) {
        }
    }

    private fun scheduleDailyAlarm(
        context: Context,
        hourOfDay: Int,
        minute: Int,
        action: String,
        requestCode: Int
    ) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val target = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hourOfDay)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis() + 1000L) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            val intent = Intent(context, DowntimeAlarmReceiver::class.java).apply {
                this.action = action
            }
            val pi = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val showIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val showPi = PendingIntent.getActivity(
                context,
                requestCode + REQ_SHOW_OFFSET,
                showIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            if (canExact) {
                try {
                    val info = AlarmManager.AlarmClockInfo(target.timeInMillis, showPi)
                    alarmManager.setAlarmClock(info, pi)
                } catch (_: Exception) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target.timeInMillis, pi)
                }
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target.timeInMillis, pi)
            }
            Log.i(TAG, "Scheduled $action at ${target.time}")
        } catch (e: Exception) {
            Log.w(TAG, "Could not schedule downtime alarm ($action): ${e.message}")
        }
    }
}
