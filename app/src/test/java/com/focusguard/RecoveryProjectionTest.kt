package com.focusguard

import com.focusguard.streakreport.logic.RecoveryProjection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RecoveryProjectionTest {

    @Test
    fun matchesVerifiedDecember2026Dataset() {
        val today = LocalDate.of(2026, 12, 18)
        // Nov 30 - Dec 18: 6 clean, 1 x, 3 clean, 1 x, 1 clean, 3 x, 4 clean (14 clean, 5 relapse)
        val seq = listOf(
            "c", "c", "c", "c", "c", "c",
            "x",
            "c", "c", "c",
            "x",
            "c",
            "x", "x", "x",
            "c", "c", "c", "c"
        )
        val start = LocalDate.of(2026, 11, 30)
        val days = seq.mapIndexed { idx, v -> start.plusDays(idx.toLong()).toString() to v }.toMap()

        val res = RecoveryProjection.compute(days, today)

        assertTrue(res.hasEnoughData)
        assertEquals(19, res.recorded30)
        assertEquals(14, res.clean30)
        assertEquals(5, res.relapses30)
        assertEquals(4, res.currentStreak)
        assertEquals(6, res.bestStreak)
        assertEquals(28, res.targetDays)
        assertEquals(24, res.remainingDays)
        assertEquals(LocalDate.of(2027, 1, 11), res.bestCaseDate)
        assertEquals(34, res.medianDaysGood)
        assertEquals(LocalDate.of(2027, 1, 21), res.medianDateGood)
        assertEquals(44, res.meanDaysGood)
        assertEquals(LocalDate.of(2027, 1, 31), res.meanDateGood)
        assertEquals(0.4243, res.goodFormProb, 0.005)
        assertEquals(0.183, res.slipFreeHitProb, 0.005)
        assertEquals(0.0285, res.targetRiskFor50, 0.001)
        assertEquals(4.37, res.recoverCurrentGoodDays, 0.05)
        assertEquals(9.09, res.recoverCurrentNowDays, 0.1)
        assertEquals(3.0 / 13.0, res.markovCleanToRelapse!!, 0.001)
        assertEquals(2.0 / 5.0, res.markovRelapseToRelapse!!, 0.001)
    }

    @Test
    fun handlesEmptyDataGracefully() {
        val today = LocalDate.of(2026, 12, 18)
        val res = RecoveryProjection.compute(emptyMap(), today)
        assertEquals(0, res.recorded30)
        assertEquals(28, res.targetDays)
        assertEquals(28, res.remainingDays)
    }
}
