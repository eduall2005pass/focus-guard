package com.focusguard.essentials.data.backup

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

data class BackupSchedule(val nextScheduledMillis: Long, val delayMillis: Long)

object BackupScheduleCalculator {
    val BACKUP_TIME: LocalTime = LocalTime.of(22, 40)

    fun calculate(nowMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): BackupSchedule {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        var target = now.toLocalDate().atTime(BACKUP_TIME).atZone(zoneId)
        if (!now.isBefore(target)) {
            target = target.plusDays(1)
        }
        val nextMillis = target.toInstant().toEpochMilli()
        return BackupSchedule(nextMillis, (nextMillis - nowMillis).coerceAtLeast(0L))
    }

    fun timezoneChanged(savedTimezoneId: String?, currentTimezoneId: String): Boolean =
        savedTimezoneId != null && savedTimezoneId != currentTimezoneId
}
