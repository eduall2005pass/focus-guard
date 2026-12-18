package com.focusguard.streakreport.logic

import java.time.LocalDate
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Dynamic recovery time probability model computed directly from the logged
 * streak chart (`data.days`).
 *
 * Uses:
 * - Empirical daily relapse rate q_H from the last 30 logged days
 * - Good-form benchmark q_L derived from the user's best historical run (min 28d baseline)
 * - Exact Markov transition rates (C->C, C->R, R->C, R->R) over the 30-day window
 * - Two-regime Bayesian update for good-form probability w
 * - Exact DP median (50% chance) and closed-form mean expected hitting times
 * - Slip recovery cost T(k) = (p^(-k) - 1) / q
 */
data class RecoveryProjectionResult(
    val hasEnoughData: Boolean,
    val recorded30: Int,
    val clean30: Int,
    val relapses30: Int,
    val currentStreak: Int,
    val bestStreak: Int,
    val targetDays: Int,
    val remainingDays: Int,
    val qCurrent: Double,
    val qGood: Double,
    val goodFormProb: Double,
    val slipFreeHitProb: Double,
    val targetRiskFor50: Double,
    val bestCaseDate: LocalDate,
    val medianDaysGood: Int,
    val medianDateGood: LocalDate,
    val meanDaysGood: Int,
    val meanDateGood: LocalDate,
    val recoverCurrentGoodDays: Double,
    val recoverCurrentNowDays: Double,
    val markovCleanToRelapse: Double?,
    val markovRelapseToRelapse: Double?
)

object RecoveryProjection {
    private const val DEFAULT_PRIOR_W0 = 0.20
    private const val DEFAULT_GOOD_BENCHMARK_DAYS = 28
    private val MILESTONES = listOf(28, 30, 45, 60, 90, 120, 180, 365)

    fun nextTarget(currentStreak: Int, bestStreak: Int): Int {
        val floor = maxOf(DEFAULT_GOOD_BENCHMARK_DAYS, bestStreak)
        if (currentStreak < floor) return floor
        return MILESTONES.firstOrNull { it > currentStreak } ?: (currentStreak + 30)
    }

    fun compute(
        days: Map<String, String>,
        today: LocalDate = LocalDate.now(),
        targetOverride: Int? = null,
        priorW0: Double = DEFAULT_PRIOR_W0,
        historicalBestDays: Int = DEFAULT_GOOD_BENCHMARK_DAYS
    ): RecoveryProjectionResult {
        val runs = StreakAnalysis.runs(days, today)
        val k = runs.cur
        val best = runs.best
        val target = targetOverride ?: nextTarget(k, best)
        val remaining = (target - k).coerceAtLeast(0)

        val window30 = (29 downTo 0).map { today.minusDays(it.toLong()) }
        val recordedEntries = window30.mapNotNull { d ->
            val v = days[d.toString()]
            if (v == "c" || v == "x") d to v else null
        }
        val recorded30 = recordedEntries.size
        val clean30 = recordedEntries.count { it.second == "c" }
        val relapses30 = recordedEntries.count { it.second == "x" }
        val qCurrent = if (recorded30 > 0) relapses30.toDouble() / recorded30 else 0.0

        val goodBenchmark = maxOf(DEFAULT_GOOD_BENCHMARK_DAYS, best, historicalBestDays)
        val qGood = 1.0 / (goodBenchmark + 1.0)
        val pGood = 1.0 - qGood
        val pCurrent = (1.0 - qCurrent).coerceIn(0.01, 0.999)

        // Exact Markov transitions over consecutive recorded entries in the 30-day window
        var cc = 0
        var cr = 0
        var rc = 0
        var rr = 0
        for (i in 0 until recordedEntries.size - 1) {
            val (d1, v1) = recordedEntries[i]
            val (d2, v2) = recordedEntries[i + 1]
            if (d1.plusDays(1) != d2) continue
            when {
                v1 == "c" && v2 == "c" -> cc++
                v1 == "c" && v2 == "x" -> cr++
                v1 == "x" && v2 == "c" -> rc++
                v1 == "x" && v2 == "x" -> rr++
            }
        }
        val pCR = if (cc + cr > 0) cr.toDouble() / (cc + cr) else null
        val pRR = if (rc + rr > 0) rr.toDouble() / (rc + rr) else null

        // Two-regime Bayes update for good-form probability w
        val w = when {
            remaining == 0 -> 1.0
            recorded30 == 0 -> priorW0
            qCurrent <= qGood -> 1.0
            else -> {
                val lrClean = (pGood / pCurrent).coerceAtLeast(1.0)
                val lrRelapse = (qGood / qCurrent.coerceAtLeast(1e-6)).coerceAtMost(1.0)
                val odds0 = priorW0 / (1.0 - priorW0)
                val odds = if (k > 0) {
                    odds0 * lrClean.pow(k)
                } else {
                    odds0 * lrRelapse
                }
                (odds / (1.0 + odds)).coerceIn(0.0, 1.0)
            }
        }

        val slipFreeProb = if (remaining == 0) {
            1.0
        } else {
            (w * pGood.pow(remaining) + (1.0 - w) * pCurrent.pow(remaining)).coerceIn(0.0, 1.0)
        }

        val targetRisk50 = if (remaining > 0) 1.0 - 0.5.pow(1.0 / remaining) else 1.0

        val meanGood = if (remaining > 0) expectedHittingTime(k, target, qGood) else 0.0
        val medianGood = if (remaining > 0) medianHittingTime(k, target, qGood) else 0
        val meanDaysGood = meanGood.roundToInt()

        val recoverGood = if (k > 0) expectedHittingTime(0, k, qGood) else 0.0
        val recoverNow = if (k > 0 && qCurrent > 0.0) expectedHittingTime(0, k, qCurrent) else k.toDouble()

        return RecoveryProjectionResult(
            hasEnoughData = recorded30 >= 5,
            recorded30 = recorded30,
            clean30 = clean30,
            relapses30 = relapses30,
            currentStreak = k,
            bestStreak = best,
            targetDays = target,
            remainingDays = remaining,
            qCurrent = qCurrent,
            qGood = qGood,
            goodFormProb = w,
            slipFreeHitProb = slipFreeProb,
            targetRiskFor50 = targetRisk50,
            bestCaseDate = today.plusDays(remaining.toLong()),
            medianDaysGood = medianGood,
            medianDateGood = today.plusDays(medianGood.toLong()),
            meanDaysGood = meanDaysGood,
            meanDateGood = today.plusDays(meanDaysGood.toLong()),
            recoverCurrentGoodDays = recoverGood,
            recoverCurrentNowDays = recoverNow,
            markovCleanToRelapse = pCR,
            markovRelapseToRelapse = pRR
        )
    }

    /** Closed-form expected days to grow from streak `k` to streak `n` with IID relapse risk `q`. */
    fun expectedHittingTime(k: Int, n: Int, q: Double): Double {
        if (n <= k) return 0.0
        if (q <= 1e-9) return (n - k).toDouble()
        val p = (1.0 - q).coerceIn(1e-6, 1.0 - 1e-9)
        val raw = (p.pow(-n) - p.pow(-k)) / q
        return if (raw.isFinite() && raw >= 0.0) raw.coerceAtMost(99999.0) else 99999.0
    }

    /** Exact DP median days (50% cumulative probability) to hit streak `n` starting from `k`. */
    fun medianHittingTime(k: Int, n: Int, q: Double, maxDays: Int = 1000): Int {
        if (n <= k) return 0
        if (q <= 1e-9) return n - k
        val p = (1.0 - q).coerceIn(0.0, 1.0)
        var probs = DoubleArray(n + 1)
        probs[k.coerceIn(0, n)] = 1.0
        var t = 0
        while (probs[n] < 0.5 && t < maxDays) {
            val next = DoubleArray(n + 1)
            next[n] = probs[n]
            for (s in 0 until n) {
                val cur = probs[s]
                if (cur == 0.0) continue
                next[s + 1] += cur * p
                next[0] += cur * q
            }
            probs = next
            t++
        }
        return t
    }
}
