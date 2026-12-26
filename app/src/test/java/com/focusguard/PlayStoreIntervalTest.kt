package com.focusguard

import com.focusguard.policy.PolicyConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class PlayStoreIntervalTest {

    private fun calAt(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int): Calendar {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(year, monthZeroBased, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    @Test
    fun intervalDays_allowsOnlyEveryNDaysInsideWindow() {
        val anchorCal = calAt(2026, Calendar.DECEMBER, 1, 21, 30)
        val anchorDay = PolicyConfig.localEpochDay(anchorCal)
        val cfg = PolicyConfig(
            playStoreScheduleEnabled = true,
            playStoreStartHour = 21,
            playStoreStartMinute = 0,
            playStoreEndHour = 22,
            playStoreEndMinute = 0,
            playStoreIntervalDays = 7,
            playStoreAnchorEpochDay = anchorDay
        )

        // Day 0 (anchor day), inside window -> allowed
        assertTrue(cfg.isPlayStoreAllowedNow(calAt(2026, Calendar.DECEMBER, 1, 21, 30)))
        // Day 0, outside window -> blocked
        assertFalse(cfg.isPlayStoreAllowedNow(calAt(2026, Calendar.DECEMBER, 1, 15, 0)))
        // Day 1..6, inside window -> blocked
        assertFalse(cfg.isPlayStoreAllowedNow(calAt(2026, Calendar.DECEMBER, 2, 21, 30)))
        assertFalse(cfg.isPlayStoreAllowedNow(calAt(2026, Calendar.DECEMBER, 7, 21, 30)))
        // Day 7, inside window -> allowed
        assertTrue(cfg.isPlayStoreAllowedNow(calAt(2026, Calendar.DECEMBER, 8, 21, 30)))
        // Day 14, inside window -> allowed
        assertTrue(cfg.isPlayStoreAllowedNow(calAt(2026, Calendar.DECEMBER, 15, 21, 30)))
    }

    @Test
    fun sanitized_rejectsUnsupportedIntervalAndDefaultsToOne() {
        val cfg = PolicyConfig(playStoreIntervalDays = 5).sanitized()
        assertEquals(1, cfg.playStoreIntervalDays)
        assertEquals(listOf(1, 3, 7, 14, 30), PolicyConfig.ALLOWED_PLAY_STORE_INTERVAL_DAYS)
    }
}
