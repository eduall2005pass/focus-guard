package com.focusguard

import com.focusguard.essentials.data.backup.BackupScheduleCalculator
import com.focusguard.essentials.data.backup.LocalAutoBackupManager
import com.focusguard.essentials.data.backup.MediaStoreBackupStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

class DailyLocalBackupTest {
    @Test
    fun backupFilesUseStablePublicDownloadPaths() {
        assertEquals("Download/FocusGuard/", MediaStoreBackupStorage.FOLDER_PATH)
        assertEquals("focus_guard_backup.json", MediaStoreBackupStorage.FOCUS_GUARD_FILE_NAME)
        assertEquals("streak_report_backup.json", MediaStoreBackupStorage.STREAK_REPORT_FILE_NAME)
    }

    @Test
    fun schedulesAt2240OnTheSameDayWhenStillBeforeTarget() {
        val zone = ZoneId.of("America/New_York")
        val now = LocalDate.of(2026, 12, 23).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val schedule = BackupScheduleCalculator.calculate(now, zone)
        val expected = LocalDate.of(2026, 12, 23).atTime(22, 40).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, schedule.nextScheduledMillis)
        assertEquals(expected - now, schedule.delayMillis)
    }

    @Test
    fun schedulesForNextDayAtOrAfter2240() {
        val zone = ZoneId.of("Asia/Dhaka")
        val now = LocalDate.of(2026, 12, 23).atTime(22, 40).atZone(zone).toInstant().toEpochMilli()
        val schedule = BackupScheduleCalculator.calculate(now, zone)
        val expected = LocalDate.of(2026, 12, 24).atTime(22, 40).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, schedule.nextScheduledMillis)
        assertEquals(expected - now, schedule.delayMillis)
    }

    @Test
    fun detectsTimezoneChanges() {
        assertTrue(BackupScheduleCalculator.timezoneChanged("UTC", "Asia/Dhaka"))
        assertFalse(BackupScheduleCalculator.timezoneChanged("Asia/Dhaka", "Asia/Dhaka"))
        assertFalse(BackupScheduleCalculator.timezoneChanged(null, "Asia/Dhaka"))
    }

    @Test
    fun validatesBothBackupJsonFormats() {
        val focusGuard = JSONObject()
            .put("app", "FocusGuard")
            .put("schemaVersion", 1)
            .put("exportedAtMillis", 123L)
            .put("database", JSONObject())
            .toString()
        val streakReport = JSONObject()
            .put("days", JSONObject())
            .put("cfg", JSONObject())
            .toString()

        assertTrue(MediaStoreBackupStorage.isValidFocusGuardJson(focusGuard))
        assertFalse(MediaStoreBackupStorage.isValidFocusGuardJson("{"))
        assertTrue(MediaStoreBackupStorage.isValidStreakReportJson(streakReport))
        assertFalse(MediaStoreBackupStorage.isValidStreakReportJson("""{"days":{}}"""))
    }

    @Test
    fun acceptsTheShapeStreakRepositoryExports() {
        val exported = """{"days":{},"log":[],"checkins":{},"predictions":{},"highrisk":[],"recovery":{},"rests":[],"returns":[],"plans":[]}"""
        assertTrue(MediaStoreBackupStorage.isValidStreakReportJson(exported))
    }

    @Test
    fun blocksRestoreOnlyWhenLocalDataIsNewerAndNotForced() {
        assertTrue(LocalAutoBackupManager.shouldBlockRestore(200L, 100L, false))
        assertFalse(LocalAutoBackupManager.shouldBlockRestore(100L, 100L, false))
        assertFalse(LocalAutoBackupManager.shouldBlockRestore(200L, 100L, true))
    }
}
