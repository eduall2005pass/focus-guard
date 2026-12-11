package com.focusguard.streakreport.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.focusguard.ui.MainActivity
import com.focusguard.streakreport.data.StreakRepository
import java.time.LocalDate
import java.util.Calendar

object ReminderScheduler {
    const val CHANNEL_ID = "streakreport_reminders"
    const val REQ_DAILY = 4101
    const val REQ_PEAK = 4102
    const val REQ_STOP_MODE_END = 4103
    const val EXTRA_TYPE = "reminder_type"
    const val EXTRA_OPEN_DAILY_CHECKIN = "open_daily_checkin"
    const val NOTI_ID_DAILY = 2001
    const val NOTI_ID_PEAK = 2002

    fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Daily & High-Risk Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Daily check-in and 30-minute early high-risk alerts"
            }
            mgr.createNotificationChannel(ch)
        }
    }

    fun syncAlarms(context: Context) {
        val data = StreakRepository(context).load()
        if (data.cfg.dailyNotiEnabled) {
            scheduleDaily(context, REQ_DAILY, 22, 40, "daily")
        } else {
            cancel(context, REQ_DAILY, "daily")
        }
        if (data.cfg.peakNotiEnabled) {
            val rHour = (data.cfg.peakNotiHour + 23) % 24
            scheduleDaily(context, REQ_PEAK, rHour, 30, "peak")
        } else {
            cancel(context, REQ_PEAK, "peak")
        }
    }

    private fun scheduleDaily(context: Context, reqCode: Int, hour: Int, minute: Int, type: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, StreakReminderReceiver::class.java).putExtra(EXTRA_TYPE, type)
        val pi = PendingIntent.getBroadcast(
            context, reqCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_MONTH, 1)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        }
    }

    fun scheduleStopModeEnd(context: Context, untilMs: Long) {
        if (untilMs <= System.currentTimeMillis()) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, StreakReminderReceiver::class.java).putExtra(EXTRA_TYPE, "stop_end")
        val pi = PendingIntent.getBroadcast(
            context, REQ_STOP_MODE_END, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, untilMs, pi)
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, untilMs, pi)
        }
    }

    fun cancelDailyNotification(context: Context) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.cancel(NOTI_ID_DAILY)
    }

    private fun cancel(context: Context, reqCode: Int, type: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, StreakReminderReceiver::class.java).putExtra(EXTRA_TYPE, type)
        val pi = PendingIntent.getBroadcast(
            context, reqCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(pi)
    }
}

class StreakReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReminderScheduler.ensureChannel(context)
        val type = intent.getStringExtra(ReminderScheduler.EXTRA_TYPE) ?: "daily"
        if (type == "stop_end") {
            val pending = goAsync()
            Thread {
                try {
                    if (!StreakRepository(context).isStopModeOrResetActive()) {
                        com.focusguard.dpc.DevicePolicyController(context.applicationContext)
                            .enforceEmergencyRestrictedPolicy(false)
                    }
                } finally {
                    pending.finish()
                }
            }.start()
            return
        }
        val data = StreakRepository(context).load()
        val bn = data.cfg.lang == "bn"

        if (type == "daily" && data.checkins.containsKey(LocalDate.now().toString())) {
            ReminderScheduler.syncAlarms(context)
            return
        }

        val (title, body, id) = if (type == "peak") {
            Triple(
                if (bn) "StreakReport: ৩০ মিনিট পর ঝুঁকিপূর্ণ সময়" else "StreakReport: High-risk window in 30 min",
                if (bn) "বিছানা ছাড়ুন, ফোন দূরে রাখুন এবং ছোট একটি কাজ শুরু করুন।" else "Leave the bed, put your phone away, and start a small task.",
                ReminderScheduler.NOTI_ID_PEAK
            )
        } else {
            Triple(
                if (bn) "রাত ১০:৪০ ডেইলি চেক-ইন (আবশ্যক)" else "10:40 PM Daily Check-in (Required)",
                if (bn) "আজকের ঘুম, চাপ, মন ও দিনের তথ্য এখনই পূরণ করুন।" else "Fill in today's sleep, stress, mood and context now.",
                ReminderScheduler.NOTI_ID_DAILY
            )
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (type == "daily") putExtra(ReminderScheduler.EXTRA_OPEN_DAILY_CHECKIN, true)
        }
        val pi = PendingIntent.getActivity(
            context, id, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isDaily = type == "daily"
        val noti = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(isDaily)
            .setAutoCancel(!isDaily)
            .setContentIntent(pi)
            .build()

        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.notify(id, noti)

        // Reschedule for tomorrow
        ReminderScheduler.syncAlarms(context)
    }
}

class StreakBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            ReminderScheduler.syncAlarms(context)
        }
    }
}
