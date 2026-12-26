package com.focusguard.policy

import com.focusguard.streakreport.logic.BedStat
import com.focusguard.streakreport.logic.HighRiskAnalysis
import com.focusguard.streakreport.logic.HourStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighRiskHourGuardTest {

    private fun makeAnalysis(hours: List<HourStat>, peakHour: Int?): HighRiskAnalysis {
        return HighRiskAnalysis(
            totalEvents = hours.sumOf { it.total },
            timedCount = hours.sumOf { it.total },
            preliminary = false,
            hours = hours,
            peakHour = peakHour,
            inBed = BedStat(0, 0, 0, null),
            outBed = BedStat(0, 0, 0, null),
            bedPreliminary = true,
            actions = emptyList(),
            todayCount = 0,
            avg7 = null,
            prevAvg7 = null,
            dailyTrend = "flat"
        )
    }

    @Test
    fun computeLockedHours_returnsEmptyWhenNoEvents() {
        val empty = makeAnalysis(emptyList(), null)
        assertTrue(HighRiskHourGuard.computeLockedHours(empty).isEmpty())
    }

    @Test
    fun computeLockedHours_selectsTopThreeRiskHours() {
        val stats = listOf(
            HourStat(hour = 22, total = 5, happened = 4, handled = 1, riskScore = 100),
            HourStat(hour = 21, total = 4, happened = 3, handled = 1, riskScore = 85),
            HourStat(hour = 14, total = 4, happened = 3, handled = 1, riskScore = 80),
            HourStat(hour = 13, total = 3, happened = 2, handled = 1, riskScore = 76),
            HourStat(hour = 9, total = 1, happened = 0, handled = 1, riskScore = 10)
        )
        val locked = HighRiskHourGuard.computeLockedHours(makeAnalysis(stats, peakHour = 22))
        assertEquals(setOf(22, 21, 14), locked)
        val previews = HighRiskHourGuard.computeLockedHourPreviews(makeAnalysis(stats, peakHour = 22))
        assertEquals(14, previews[0].hour)
        assertEquals(80, previews[0].riskPercent)
        assertEquals("2 PM – 3 PM", HighRiskHourGuard.formatHourRange12h(14))
        assertEquals("9 PM – 10 PM", HighRiskHourGuard.formatHourRange12h(21))
    }
}
