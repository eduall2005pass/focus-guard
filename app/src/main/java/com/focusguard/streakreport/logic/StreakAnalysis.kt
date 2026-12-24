package com.focusguard.streakreport.logic

import com.focusguard.streakreport.model.*
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.*

data class RunsResult(val out: Map<String, Int>, val best: Int, val cur: Int)
data class GroupStat(val total: Int, val falls: Int, val rate: Double?)
data class FactorEvidence(
    val key: String,
    val label: String,
    val yes: GroupStat,
    val no: GroupStat,
    val relativeRisk: Double?,
    val direction: String,
    val confidence: String,
    val enough: Boolean,
    val preliminary: Boolean,
    val members: List<String> = emptyList()
)
data class Observation(val date: String, val checkinDate: String, val fall: Boolean, val features: Map<String, Boolean?>)
data class Effect(val key: String, val relativeRisk: Double, val exposed: Double, val unexposed: Double)
data class FitResult(val probability: Double, val baseline: Double, val effects: List<Effect>)
data class ReliabilityResult(val count: Int, val falls: Int, val modelBrier: Double?, val baselineBrier: Double?, val better: Boolean)
data class WindowStat(val width: Int, val recorded: Int, val falls: Int, val clean: Int, val cleanRate: Double?, val missing: Int)
data class TrendSummary(val recent7: WindowStat, val previous7: WindowStat, val recent30: WindowStat, val previous30: WindowStat, val change7: Double?, val change30: Double?)
data class CycleWindow(val lo: Int, val hi: Int, val since: Int?, val inWindow: Boolean, val repeatRate: Double, val repeatHigh: Boolean)
data class RiskyWeekday(val day: Int, val falls: Int, val total: Int, val rate: Double, val base: Double)
data class TriggerCount(val label: String, val count: Int, val share: Double)
data class TriggerAnalysis(val noteCount: Int, val triggers: List<TriggerCount>)
data class StrategyStat(val action: String, val resisted: Int, val fall: Int, val total: Int, val successRate: Double, val eligible: Boolean, val confidence: String)
data class RecoveryRecord(val from: String, val to: String, val days: Int)
data class RecoverySummary(val count: Int, val medianDays: Double?, val records: List<RecoveryRecord>)
data class UrgeAnalysisResult(
    val total: Int, val totalFalls: Int, val totalEvents: Int,
    val count7: Int, val resisted30: Int,
    val strategies: List<StrategyStat>, val recovery: RecoverySummary
)
data class HourStat(val hour: Int, val total: Int, val happened: Int, val handled: Int, val riskScore: Int)
data class BedStat(val total: Int, val happened: Int, val handled: Int, val rate: Double?)
data class ActionStat(val action: String, val handled: Int, val happened: Int, val total: Int, val rate: Double, val preliminary: Boolean)
data class HighRiskAnalysis(
    val totalEvents: Int, val timedCount: Int, val preliminary: Boolean,
    val hours: List<HourStat>, val peakHour: Int?,
    val inBed: BedStat, val outBed: BedStat, val bedPreliminary: Boolean,
    val actions: List<ActionStat>,
    val todayCount: Int, val avg7: Double?, val prevAvg7: Double?, val dailyTrend: String
)
data class LabelCount(val label: String, val count: Int)
data class RecoveryLabResult(
    val checkinDays: Int, val preliminary: Boolean,
    val avgEnergy: Double?, val avgClarity: Double?, val avgInterest: Double?,
    val lowEnergyDays7: Int, val unrefreshingSleep7: Int,
    val returnCount: Int, val avgReturnMin: Double?,
    val restTotal: Int, val restEasy: Int, val restHard: Int, val restFailed: Int,
    val topState: LabelCount?, val topContext: LabelCount?
)
data class AnalysisResult(
    val today: String, val outcomes: Int, val fallDays: Int, val cleanDays: Int,
    val observations: List<Observation>, val pairedDays: Int,
    val factors: List<FactorEvidence>, val weekdayPatterns: List<FactorEvidence>,
    val riskTimes: List<FactorEvidence>, val cycleGroups: List<FactorEvidence>,
    val combinations: List<FactorEvidence>, val comparisons: List<FactorEvidence>,
    val triggers: TriggerAnalysis, val trends: TrendSummary,
    val urges: UrgeAnalysisResult, val reliability: ReliabilityResult,
    val daysSinceLastFall: Int?, val cycleWindow: CycleWindow?, val riskyWeekday: RiskyWeekday?,
    val highRisk: HighRiskAnalysis, val recoveryLab: RecoveryLabResult
)
data class ForecastResult(
    val available: Boolean, val targetDate: String, val reason: String,
    val probability: Double = 0.0, val baseline: Double = 0.0,
    val effects: List<Effect> = emptyList(),
    val sampleSize: Int = 0, val fallCount: Int = 0, val cleanCount: Int = 0,
    val cycleDay: Int? = null, val level: String = "insufficient",
    val reliability: ReliabilityResult? = null,
    val features: Map<String, Boolean?> = emptyMap()
)
data class PredictionAccuracyResult(val count: Int, val missing: Int, val modelBrier: Double?, val baselineBrier: Double?, val better: Boolean)
data class RecommendationItem(val factor: String?, val action: String)

object StreakAnalysis {

    private val FACTOR_TESTS: List<Pair<String, (Checkin) -> Boolean?>> = listOf(
        "sleepShort" to { it.sleep < 6.0 },
        "stressHigh" to { it.stress >= 4 },
        "moodLow" to { it.mood <= 2 },
        "alone" to { it.alone },
        "lonely" to { it.lonely },
        "bored" to { it.bored },
        "phone" to { it.phone },
        "exam" to { it.exam },
        "exercise" to { it.exercise },
        "productive" to { it.productive }
    )

    private val COMBINATIONS = listOf(
        "sleepShort" to "stressHigh", "moodLow" to "alone", "moodLow" to "lonely",
        "bored" to "phone", "lonely" to "phone", "sleepShort" to "moodLow", "bored" to "alone"
    )

    private val ACTIONS = mapOf(
        "sleepShort" to "Make a plan for an earlier bedtime and protect your sleep window.",
        "stressHigh" to "Break the next task into a small step and schedule a short pause.",
        "moodLow" to "Choose one low-effort supportive activity and check in with someone you trust.",
        "alone" to "Plan time in a shared space or contact someone you trust.",
        "lonely" to "Arrange a brief conversation or supportive company ahead of time.",
        "bored" to "Choose a specific activity before the difficult time starts.",
        "phone" to "Leave the phone outside the bedroom or set a planned screen break.",
        "exam" to "Use a short study block with a planned break rather than staying up late.",
        "exercise" to "Try a short walk or gentle movement if it is suitable for you.",
        "productive" to "Schedule one small meaningful task before the difficult window.",
        "recentFall" to "After a fall, make the next day easier: reduce access to triggers and add support.",
        "cycleWindow" to "Use this historical timing as a reminder to prepare, not as a prediction."
    )

    val LABELS = mapOf(
        "bestStreak" to "Near or past your best streak",
        "urgePressure" to "Many urges handled recently",
        "thoughtGaze" to "Many thoughts or gaze slips today",
        "sleepShort" to "Under 6 hours of sleep", "stressHigh" to "High stress", "moodLow" to "Low mood",
        "alone" to "Being alone", "lonely" to "Feeling lonely", "bored" to "Boredom", "phone" to "Nighttime phone use",
        "exam" to "Exam pressure", "exercise" to "Exercise or walking", "productive" to "Productive activity",
        "recentFall" to "A fall in the previous 2 days", "cycleWindow" to "Usual cycle window",
        "cycle:0-2" to "0–2 days since previous fall", "cycle:3-7" to "3–7 days since previous fall",
        "cycle:8+" to "8+ days since previous fall"
    )

    fun parseDate(s: String): LocalDate? = try { LocalDate.parse(s) } catch (_: Exception) { null }
    fun shiftDay(s: String, n: Long): String = parseDate(s)?.plusDays(n)?.toString() ?: ""
    fun dayDiff(a: String, b: String): Int? {
        val x = parseDate(a) ?: return null
        val y = parseDate(b) ?: return null
        return ChronoUnit.DAYS.between(x, y).toInt()
    }
    // JS getDay(): 0=Sun..6=Sat
    fun jsDayOfWeek(d: LocalDate): Int = d.dayOfWeek.value % 7

    fun runs(days: Map<String, String>, today: LocalDate): RunsResult {
        val todayStr = today.toString()
        val out = mutableMapOf<String, Int>()
        val keys = days.keys.filter { parseDate(it) != null }.sorted()
        var best = 0
        var r = 0
        if (keys.isNotEmpty()) {
            var d = parseDate(keys.first())!!
            while (!d.isAfter(today)) {
                val k = d.toString()
                r = if (days[k] == "c") r + 1 else 0
                out[k] = r
                if (r > best) best = r
                d = d.plusDays(1)
            }
        }
        val cur = if (days[todayStr] != null) (out[todayStr] ?: 0) else (out[today.minusDays(1).toString()] ?: 0)
        return RunsResult(out, best, cur)
    }

    private fun validDays(days: Map<String, String>, today: String): List<Pair<String, String>> =
        days.entries.filter { (d, v) -> parseDate(d) != null && d <= today && (v == "c" || v == "x") }
            .sortedBy { it.key }.map { it.key to it.value }

    private fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val v = values.sorted()
        val mid = v.size / 2
        return if (v.size % 2 == 1) v[mid] else (v[mid - 1] + v[mid]) / 2.0
    }

    private fun evidence(yesTotal: Int, yesFalls: Int, noTotal: Int, noFalls: Int, key: String, label: String, members: List<String> = emptyList()): FactorEvidence {
        val yesRate = if (yesTotal > 0) yesFalls.toDouble() / yesTotal else null
        val noRate = if (noTotal > 0) noFalls.toDouble() / noTotal else null
        val sYes = if (yesTotal > 0) (yesFalls + 1.0) / (yesTotal + 2.0) else null
        val sNo = if (noTotal > 0) (noFalls + 1.0) / (noTotal + 2.0) else null
        val rr = if (sYes != null && sNo != null && sNo > 0) sYes / sNo else null
        val enough = yesTotal >= 5 && noTotal >= 5 && (yesFalls + noFalls) >= 3
        var direction = "uncertain"
        if (enough && rr != null && rr >= 1.4 && yesFalls >= 2) direction = "higher"
        if (yesTotal >= 8 && noTotal >= 8 && (yesFalls + noFalls) >= 5 && rr != null && rr <= 0.7 && noFalls >= 3) direction = "lower"
        val confidence = when {
            yesTotal >= 15 && noTotal >= 15 && (yesFalls + noFalls) >= 8 -> "high"
            yesTotal >= 8 && noTotal >= 8 && (yesFalls + noFalls) >= 4 -> "medium"
            else -> "low"
        }
        return FactorEvidence(
            key, label,
            GroupStat(yesTotal, yesFalls, yesRate),
            GroupStat(noTotal, noFalls, noRate),
            rr, direction, confidence, enough, !enough, members
        )
    }

    private fun featuresFor(ci: Checkin?, targetDate: String, priorFalls: List<String>): Pair<Map<String, Boolean?>, Int?> {
        val d = parseDate(targetDate) ?: return emptyMap<String, Boolean?>() to null
        val features = mutableMapOf<String, Boolean?>()
        if (ci != null) {
            for ((k, test) in FACTOR_TESTS) features[k] = test(ci)
        } else {
            for ((k, _) in FACTOR_TESTS) features[k] = null
        }
        val cycleDay = if (priorFalls.isNotEmpty()) dayDiff(priorFalls.last(), targetDate) else null
        features["recentFall"] = if (cycleDay == null) null else cycleDay <= 2
        val intervals = (1 until priorFalls.size).mapNotNull { i ->
            dayDiff(priorFalls[i - 1], priorFalls[i])?.takeIf { it > 0 }?.toDouble()
        }
        val typical = if (intervals.size >= 3) median(intervals) else null
        features["cycleWindow"] = if (typical != null && cycleDay != null) cycleDay >= typical * 0.75 && cycleDay <= typical * 1.25 else null
        if (cycleDay != null) {
            features["cycle:0-2"] = cycleDay <= 2
            features["cycle:3-7"] = cycleDay in 3..7
            features["cycle:8+"] = cycleDay >= 8
        } else {
            features["cycle:0-2"] = null; features["cycle:3-7"] = null; features["cycle:8+"] = null
        }
        val dow = jsDayOfWeek(d)
        for (i in 0..6) features["weekday:$i"] = (dow == i)
        val time = ci?.riskTime?.takeIf { it in listOf("0", "1", "2", "3") }
        for (i in 0..3) features["time:$i"] = if (time == null) null else (time == i.toString())
        return features to cycleDay
    }

    private fun buildObservations(days: Map<String, String>, checkins: Map<String, Checkin>, today: String): List<Observation> {
        val outcomes = validDays(days, today)
        val falls = outcomes.filter { it.second == "x" }.map { it.first }
        val byDate = outcomes.toMap()
        return checkins.entries.mapNotNull { (ciDate, ci) ->
            if (parseDate(ciDate) == null || ciDate > today) return@mapNotNull null
            val targetDate = shiftDay(ciDate, 1)
            val outcome = byDate[targetDate] ?: return@mapNotNull null
            val prior = falls.filter { it < targetDate }
            Observation(targetDate, ciDate, outcome == "x", featuresFor(ci, targetDate, prior).first)
        }.sortedBy { it.date }
    }

    fun fit(train: List<Observation>, features: Map<String, Boolean?>, targetDate: String): FitResult {
        var total = 0.0
        var fallWeight = 0.0
        for (o in train) {
            val age = max(0, dayDiff(o.date, targetDate) ?: 0)
            val w = 0.5.pow(age / 45.0)
            total += w
            if (o.fall) fallWeight += w
        }
        val base = (fallWeight + 1.0) / (total + 2.0)
        var odds = base / (1.0 - base)
        val effects = mutableListOf<Effect>()
        for ((name, on) in features) {
            if (on == null) continue
            if ((name.startsWith("weekday:") || name.startsWith("time:") || name.startsWith("cycle:")) && !on) continue
            var yes = 0.0; var yesFalls = 0.0; var no = 0.0; var noFalls = 0.0
            for (o in train) {
                val value = o.features[name] ?: continue
                if (name.startsWith("time:") && o.features.none { (k, v) -> k.startsWith("time:") && v == true }) continue
                val age = max(0, dayDiff(o.date, targetDate) ?: 0)
                val w = 0.5.pow(age / 45.0)
                if (value) { yes += w; if (o.fall) yesFalls += w } else { no += w; if (o.fall) noFalls += w }
            }
            if (yes <= 0.0 || no <= 0.0) continue
            val pYes = (yesFalls + 1.0) / (yes + 2.0)
            val pNo = (noFalls + 1.0) / (no + 2.0)
            val raw = max(0.4, min(2.5, pYes / pNo))
            val shrink = (yes / (yes + 4.0)) * (no / (no + 4.0))
            val rr = 1.0 + (raw - 1.0) * shrink
            odds *= if (on) rr else 1.0 / rr
            if (on && rr > 1.08) effects.add(Effect(name, rr, yes, no))
        }
        return FitResult(max(0.02, min(0.75, odds / (1.0 + odds))), base, effects.sortedByDescending { it.relativeRisk })
    }

    private fun maxPriorCleanStreak(days: Map<String, String>, beforeDate: String): Int {
        var best = 0
        var run = 0
        var prev: String? = null
        for ((iso, status) in validDays(days, beforeDate).filter { it.first < beforeDate }) {
            if (prev != null && iso != shiftDay(prev, 1)) run = 0
            run = if (status == "c") run + 1 else 0
            best = max(best, run)
            prev = iso
        }
        return best
    }

    /** Best-streak zone and recent handled-urge pressure, added on top of the fitted probability. */
    private fun applyBoosts(
        base: Double,
        date: String,
        days: Map<String, String>,
        log: List<LogEntry>,
        highrisk: List<HighRiskEntry>,
        recentThoughts: Int = 0,
        recentGazeSlips: Int = 0
    ): Pair<Double, List<Effect>> {
        val effects = mutableListOf<Effect>()
        var p = base
        fun add(key: String, boost: Double, count: Int) {
            val next = min(0.95, p + boost)
            effects.add(Effect(key, next / p, count.toDouble(), 0.0))
            p = next
        }

        val lastFall = validDays(days, date).filter { it.second == "x" && it.first < date }.lastOrNull()?.first
        val cycleDay = lastFall?.let { dayDiff(it, date) }
        val best = maxPriorCleanStreak(days, date)
        if (cycleDay != null && best >= 3) {
            val boost = when {
                cycleDay >= best -> 0.12
                cycleDay == best - 1 -> 0.07
                best >= 5 && cycleDay == best - 2 -> 0.04
                else -> 0.0
            }
            if (boost > 0) add("bestStreak", boost, best)
        }

        val yesterday = shiftDay(date, -1)
        val lastTwo = setOf(yesterday, shiftDay(date, -2))
        val urges = log.filter { it.type == "urge" && it.date in lastTwo }
        val handled = highrisk.filter { it.outcome == "handled" && it.date in lastTwo }
        val yTotal = urges.count { it.date == yesterday } + handled.count { it.date == yesterday }
        val intense = urges.count { it.date == yesterday && (it.intensity ?: 0) >= 4 } +
            handled.count { it.date == yesterday && (it.urge ?: 0) >= 4 }
        val twoDayTotal = urges.size + handled.size
        when {
            intense >= 2 || yTotal >= 3 -> add("urgePressure", 0.08, yTotal)
            yTotal >= 2 || twoDayTotal >= 4 -> add("urgePressure", 0.04, twoDayTotal)
        }
        val tgTotal = recentThoughts + recentGazeSlips
        val tgBoost = when {
            tgTotal >= 6 || recentThoughts >= 4 || recentGazeSlips >= 4 -> 0.07
            tgTotal >= 3 -> 0.04
            else -> 0.0
        }
        if (tgBoost > 0.0) add("thoughtGaze", tgBoost, tgTotal)
        return p to effects
    }

    private fun walkForward(
        observations: List<Observation>,
        adjust: (String, Double) -> Double = { _, p -> p }
    ): ReliabilityResult {
        var model = 0.0; var baseline = 0.0; var count = 0; var falls = 0
        val start = max(8, observations.size - 90)
        for (i in start until observations.size) {
            val sample = observations[i]
            val res = fit(observations.subList(0, i), sample.features, sample.date)
            val actual = if (sample.fall) 1.0 else 0.0
            model += (adjust(sample.date, res.probability) - actual).pow(2)
            baseline += (res.baseline - actual).pow(2)
            count++
            if (sample.fall) falls++
        }
        val mB = if (count > 0) model / count else null
        val bB = if (count > 0) baseline / count else null
        return ReliabilityResult(count, falls, mB, bB, count >= 10 && falls >= 2 && mB != null && bB != null && mB < bB - 0.01)
    }

    private fun comparisonRows(observations: List<Observation>, keys: List<Pair<String, String>>): List<FactorEvidence> =
        keys.map { (k, lbl) ->
            var yt = 0; var yf = 0; var nt = 0; var nf = 0
            for (o in observations) {
                val v = o.features[k] ?: continue
                if (v) { yt++; if (o.fall) yf++ } else { nt++; if (o.fall) nf++ }
            }
            evidence(yt, yf, nt, nf, k, lbl)
        }

    private fun windowSummary(days: Map<String, String>, today: String, width: Int): WindowStat {
        val from = shiftDay(today, (-width + 1).toLong())
        val values = validDays(days, today).filter { it.first >= from }
        val falls = values.count { it.second == "x" }
        val clean = values.count { it.second == "c" }
        return WindowStat(width, values.size, falls, clean, if (values.isNotEmpty()) clean.toDouble() / values.size else null, max(0, width - values.size))
    }

    fun analyzeHighRisk(highrisk: List<HighRiskEntry>, log: List<LogEntry>, days: Map<String, String>, today: String): HighRiskAnalysis {
        val hr = highrisk.filter { parseDate(it.date) != null && it.date <= today }
        val lg = log.filter { parseDate(it.date) != null && it.date <= today }
        val totals = IntArray(24); val happeneds = IntArray(24); val handleds = IntArray(24); val scores = IntArray(24)
        var timedCount = 0

        fun parseHour(hour: Int?, time: String): Int? {
            if (hour != null && hour in 0..23) return hour
            if (Regex("^\\d{2}:\\d{2}$").matches(time)) return time.substring(0, 2).toIntOrNull()
            return null
        }

        for (e in hr) {
            val h = parseHour(e.hour, e.time) ?: continue
            timedCount++; totals[h]++
            when (e.outcome) {
                "happened" -> { happeneds[h]++; scores[h] += 2 }
                "handled" -> { handleds[h]++; scores[h] += 1 }
                else -> scores[h] += 1
            }
        }
        for (e in lg) {
            val h = parseHour(null, e.time) ?: continue
            timedCount++; totals[h]++
            if (e.type == "fall") { happeneds[h]++; scores[h] += 2 } else { handleds[h]++; scores[h] += 1 }
        }
        val hours = (0..23).map { HourStat(it, totals[it], happeneds[it], handleds[it], scores[it]) }
        val peakHour = hours.filter { it.total > 0 }
            .sortedWith(compareByDescending<HourStat> { it.happened }.thenByDescending { it.riskScore }.thenByDescending { it.total })
            .firstOrNull()?.hour

        var inBedT = 0; var inBedH = 0; var inBedOk = 0
        var outBedT = 0; var outBedH = 0; var outBedOk = 0
        val actMap = mutableMapOf<String, Pair<Int, Int>>() // handled to happened

        for (e in hr) {
            if (e.outcome != "happened" && e.outcome != "handled") continue
            if (e.inBed != null) {
                if (e.inBed) { inBedT++; if (e.outcome == "happened") inBedH++ else inBedOk++ }
                else { outBedT++; if (e.outcome == "happened") outBedH++ else outBedOk++ }
            }
            if (e.action.isNotBlank()) {
                val cur = actMap[e.action] ?: (0 to 0)
                actMap[e.action] = if (e.outcome == "handled") (cur.first + 1 to cur.second) else (cur.first to cur.second + 1)
            }
        }
        for (e in lg) {
            if (e.place.isNotEmpty()) {
                val isBed = e.place.contains("Bed")
                if (isBed) { inBedT++; if (e.type == "fall") inBedH++ else inBedOk++ }
                else { outBedT++; if (e.type == "fall") outBedH++ else outBedOk++ }
            }
            for (act in e.act) {
                if (act.isBlank()) continue
                val cur = actMap[act] ?: (0 to 0)
                actMap[act] = if (e.type == "urge") (cur.first + 1 to cur.second) else (cur.first to cur.second + 1)
            }
        }
        val actions = actMap.entries.map { (a, p) ->
            val tot = p.first + p.second
            ActionStat(a, p.first, p.second, tot, if (tot > 0) p.first.toDouble() / tot else 0.0, tot < 4)
        }.sortedWith(compareByDescending<ActionStat> { it.rate }.thenByDescending { it.handled }).take(5)

        fun countOnDay(d: String): Int {
            val hc = hr.count { it.date == d && it.outcome == "happened" }
            val lf = lg.count { it.date == d && it.type == "fall" }
            return if (hc > 0) hc else lf
        }
        val todayCount = countOnDay(today)
        var s7 = 0; var d7 = 0; var sp7 = 0; var dp7 = 0
        for (i in 0..6) {
            val d1 = shiftDay(today, (-i).toLong()); val c1 = countOnDay(d1)
            if (c1 > 0 || days[d1] == "c" || days[d1] == "x") { s7 += c1; d7++ }
            val d2 = shiftDay(today, (-7 - i).toLong()); val c2 = countOnDay(d2)
            if (c2 > 0 || days[d2] == "c" || days[d2] == "x") { sp7 += c2; dp7++ }
        }
        val avg7 = if (d7 > 0) s7.toDouble() / d7 else null
        val prevAvg7 = if (dp7 > 0) sp7.toDouble() / dp7 else null
        val dailyTrend = if (avg7 != null && prevAvg7 != null) {
            when {
                avg7 < prevAvg7 - 0.15 -> "improving"
                avg7 > prevAvg7 + 0.15 -> "worsening"
                else -> "steady"
            }
        } else "none"

        return HighRiskAnalysis(
            hr.size, timedCount, timedCount < 5, hours, peakHour,
            BedStat(inBedT, inBedH, inBedOk, if (inBedT > 0) inBedH.toDouble() / inBedT else null),
            BedStat(outBedT, outBedH, outBedOk, if (outBedT > 0) outBedH.toDouble() / outBedT else null),
            inBedT < 3 || outBedT < 3, actions, todayCount, avg7, prevAvg7, dailyTrend
        )
    }

    fun analyzeRecoveryLab(checkins: Map<String, Checkin>, highrisk: List<HighRiskEntry>, rests: List<RestEntry>, returns: List<ReturnEntry>, today: String): RecoveryLabResult {
        val ciList = checkins.entries.filter { parseDate(it.key) != null && it.key <= today }.sortedBy { it.key }.map { it.value }
        val last7 = ciList.takeLast(7)
        fun meanInt(list: List<Int?>): Double? {
            val vals = list.filterNotNull()
            return if (vals.isNotEmpty()) vals.average() else null
        }
        val returnMins = returns.map { it.minutes.toDouble() }
        val stateCounts = mutableMapOf<String, Int>()
        val contextCounts = mutableMapOf<String, Int>()
        for (e in highrisk) {
            if (e.state.isNotBlank()) stateCounts[e.state] = (stateCounts[e.state] ?: 0) + 1
            if (e.context.isNotBlank()) contextCounts[e.context] = (contextCounts[e.context] ?: 0) + 1
        }
        val topState = stateCounts.entries.maxByOrNull { it.value }?.let { LabelCount(it.key, it.value) }
        val topContext = contextCounts.entries.maxByOrNull { it.value }?.let { LabelCount(it.key, it.value) }
        return RecoveryLabResult(
            checkinDays = ciList.size,
            preliminary = ciList.size < 7,
            avgEnergy = meanInt(ciList.map { it.energy }),
            avgClarity = meanInt(ciList.map { it.clarity }),
            avgInterest = meanInt(ciList.map { it.interest }),
            lowEnergyDays7 = last7.count { (it.energy ?: 99) <= 2 },
            unrefreshingSleep7 = last7.count { it.sleepQuality == "Tired even after sleep" },
            returnCount = returnMins.size,
            avgReturnMin = if (returnMins.isNotEmpty()) returnMins.average() else null,
            restTotal = rests.size,
            restEasy = rests.count { it.result == "Easily" },
            restHard = rests.count { it.result == "With some effort" },
            restFailed = rests.count { it.result == "Could not return" },
            topState = topState,
            topContext = topContext
        )
    }

    fun analyze(data: AppData, today: String): AnalysisResult {
        val outcomes = validDays(data.days, today)
        val falls = outcomes.filter { it.second == "x" }.map { it.first }
        val observations = buildObservations(data.days, data.checkins, today)
        val factors = comparisonRows(observations, FACTOR_TESTS.map { it.first to (LABELS[it.first] ?: it.first) })
        val wdNames = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
        val weekdays = comparisonRows(observations, (0..6).map { "weekday:$it" to wdNames[it] })
        val timeNames = listOf("12 AM–6 AM", "6 AM–12 PM", "12 PM–6 PM", "6 PM–12 AM")
        val riskTimes = comparisonRows(observations, (0..3).map { "time:$it" to timeNames[it] })
        val cycleGroups = comparisonRows(observations, listOf("0-2", "3-7", "8+").map { "cycle:$it" to (LABELS["cycle:$it"] ?: it) })

        val combos = COMBINATIONS.mapNotNull { (a, b) ->
            var yt = 0; var yf = 0; var nt = 0; var nf = 0
            for (o in observations) {
                val x = o.features[a]; val y = o.features[b]
                if (x == null || y == null) continue
                if (x && y) { yt++; if (o.fall) yf++ } else { nt++; if (o.fall) nf++ }
            }
            val ev = evidence(yt, yf, nt, nf, "$a+$b", "${LABELS[a]} + ${LABELS[b]}", listOf(a, b))
            if (ev.yes.total >= 5 && ev.no.total >= 5 && (ev.yes.falls + ev.no.falls) >= 3) ev else null
        }.sortedByDescending { abs(ln(it.relativeRisk ?: 1.0)) }.take(4)

        val fallNotes = data.log.filter { it.type == "fall" && data.days[it.date] == "x" }
        val trigNotes = fallNotes.filter { it.trig.isNotEmpty() }
        val trigCounts = mutableMapOf<String, Int>()
        for (n in trigNotes) for (t in n.trig.distinct()) trigCounts[t] = (trigCounts[t] ?: 0) + 1
        val triggers = TriggerAnalysis(
            trigNotes.size,
            trigCounts.entries.map { TriggerCount(it.key, it.value, if (trigNotes.isNotEmpty()) it.value.toDouble() / trigNotes.size else 0.0) }
                .sortedByDescending { it.count }.take(6)
        )

        val gaps = (1 until falls.size).mapNotNull { i -> dayDiff(falls[i - 1], falls[i])?.takeIf { it > 0 } }
        val lastFall = falls.lastOrNull()
        val daysSinceLastFall = lastFall?.let { dayDiff(it, today) }
        val cycleWindow = if (gaps.size >= 4) {
            val g = gaps.sorted()
            val lo = g[((g.size - 1) * 0.25).roundToInt()]
            val hi = g[((g.size - 1) * 0.75).roundToInt()]
            val chain = gaps.count { it <= 2 }
            CycleWindow(lo, hi, daysSinceLastFall, daysSinceLastFall != null && daysSinceLastFall in lo..hi && daysSinceLastFall > 0, chain.toDouble() / gaps.size, chain >= 3 && chain.toDouble() / gaps.size >= 0.4)
        } else null

        val riskyWeekday = if (falls.size >= 5 && outcomes.size >= 10) {
            val base = falls.size.toDouble() / outcomes.size
            (0..6).mapNotNull { i ->
                val d = outcomes.filter { parseDate(it.first)?.let { ld -> jsDayOfWeek(ld) == i } == true }
                val f = d.count { it.second == "x" }
                val rate = if (d.isNotEmpty()) f.toDouble() / d.size else 0.0
                if (f >= 3 && rate >= base * 1.5) RiskyWeekday(i, f, d.size, rate, base) else null
            }.maxByOrNull { it.rate }
        } else null

        val recent7 = windowSummary(data.days, today, 7)
        val prev7 = windowSummary(data.days, shiftDay(today, -7), 7)
        val recent30 = windowSummary(data.days, today, 30)
        val prev30 = windowSummary(data.days, shiftDay(today, -30), 30)
        val trends = TrendSummary(
            recent7, prev7, recent30, prev30,
            if (recent7.cleanRate != null && prev7.cleanRate != null) recent7.cleanRate - prev7.cleanRate else null,
            if (recent30.cleanRate != null && prev30.cleanRate != null) recent30.cleanRate - prev30.cleanRate else null
        )

        // Urges
        val events = data.log.filter { (it.type == "fall" || it.type == "urge") && parseDate(it.date) != null && it.date <= today }
        val urgesList = events.filter { it.type == "urge" }
        val stratMap = mutableMapOf<String, Pair<Int, Int>>()
        for (e in events) for (a in e.act.distinct()) {
            val cur = stratMap[a] ?: (0 to 0)
            stratMap[a] = if (e.type == "urge") (cur.first + 1 to cur.second) else (cur.first to cur.second + 1)
        }
        val strategies = stratMap.entries.map { (a, p) ->
            val n = p.first + p.second; val elig = p.first >= 5 && p.second >= 5
            StrategyStat(a, p.first, p.second, n, (p.first + 1.0) / (n + 2.0), elig, if (elig) "medium" else "low")
        }.sortedByDescending { it.successRate }.take(6)

        val recList = mutableListOf<RecoveryRecord>()
        var nextClean: String? = null
        for (i in outcomes.indices.reversed()) {
            val (d, st) = outcomes[i]
            if (st == "c") nextClean = d
            else if (st == "x" && nextClean != null) dayDiff(d, nextClean)?.let { recList.add(RecoveryRecord(d, nextClean!!, it)) }
        }
        recList.reverse()
        val recoverySummary = RecoverySummary(recList.size, median(recList.map { it.days.toDouble() }), recList.takeLast(8))

        val urgeRes = UrgeAnalysisResult(
            urgesList.size, events.count { it.type == "fall" }, events.size,
            events.count { it.date >= shiftDay(today, -6) },
            urgesList.count { it.date >= shiftDay(today, -29) },
            strategies, recoverySummary
        )

        return AnalysisResult(
            today, outcomes.size, falls.size, outcomes.size - falls.size,
            observations, observations.size, factors, weekdays, riskTimes, cycleGroups, combos,
            factors + weekdays + riskTimes + cycleGroups,
            triggers, trends, urgeRes, walkForward(observations),
            daysSinceLastFall, cycleWindow, riskyWeekday,
            analyzeHighRisk(data.highrisk, data.log, data.days, today),
            analyzeRecoveryLab(data.checkins, data.highrisk, data.rests, data.returns, today)
        )
    }

    fun forecast(targetDate: String, checkin: Checkin?, days: Map<String, String>, observations: List<Observation>,
        log: List<LogEntry> = emptyList(),
        highrisk: List<HighRiskEntry> = emptyList(),
        recentThoughts: Int = 0,
        recentGazeSlips: Int = 0
    ): ForecastResult {
        if (parseDate(targetDate) == null || checkin == null) return ForecastResult(false, targetDate, "missing-checkin")
        val train = observations.filter { it.date < targetDate }
        val allFalls = validDays(days, targetDate).filter { it.second == "x" }.map { it.first }
        val prior = allFalls.filter { it < targetDate }
        val (features, cycleDay) = featuresFor(checkin, targetDate, prior)
        val fitResult = fit(train, features, targetDate)
        val (probability, boosts) = applyBoosts(fitResult.probability, targetDate, days, log, highrisk, recentThoughts, recentGazeSlips)
        val fallCount = train.count { it.fall }
        val cleanCount = train.size - fallCount
        val enough = train.size >= 21 && fallCount >= 3 && cleanCount >= 7
        val level = when {
            !enough -> "insufficient"
            // At or past the best streak is always shown as high risk
            boosts.any { it.key == "bestStreak" && cycleDay != null && cycleDay >= it.exposed } -> "high"
            probability >= 0.35 -> "high"
            probability >= 0.18 -> "moderate"
            else -> "low"
        }
        return ForecastResult(
            enough, targetDate, if (enough) "" else "insufficient-sample",
            probability, fitResult.baseline, boosts + fitResult.effects,
            train.size, fallCount, cleanCount, cycleDay, level,
            walkForward(observations) { date, p -> applyBoosts(p, date, days, log, highrisk).first }, features
        )
    }

    fun syncPredictions(existing: Map<String, Prediction>, days: Map<String, String>, pred: ForecastResult?): Pair<Map<String, Prediction>, Boolean> {
        val next = existing.toMutableMap()
        var changed = false
        for ((d, item) in next.entries.toList()) {
            val actual = days[d]?.takeIf { it == "c" || it == "x" }
            if (item.actual != actual) {
                next[d] = item.copy(actual = actual)
                changed = true
            }
        }
        if (pred != null && pred.available && days[pred.targetDate] == null && !next.containsKey(pred.targetDate)) {
            next[pred.targetDate] = Prediction(pred.targetDate, pred.probability, pred.baseline, pred.level, Instant.now().toString(), null)
            changed = true
        }
        return next to changed
    }

    fun predictionAccuracy(predictions: Map<String, Prediction>, days: Map<String, String>): PredictionAccuracyResult {
        val scored = predictions.values.filter { days[it.targetDate] == "c" || days[it.targetDate] == "x" }
        if (scored.isEmpty()) return PredictionAccuracyResult(0, predictions.size, null, null, false)
        var m = 0.0; var b = 0.0
        for (p in scored) {
            val actual = if (days[p.targetDate] == "x") 1.0 else 0.0
            m += (p.probability - actual).pow(2)
            b += (p.baseline - actual).pow(2)
        }
        val mB = m / scored.size; val bB = b / scored.size
        return PredictionAccuracyResult(scored.size, predictions.size - scored.size, mB, bB, scored.size >= 10 && mB < bB - 0.01)
    }

    fun recommendations(analysis: AnalysisResult, forecast: ForecastResult): List<RecommendationItem> {
        val active = forecast.effects.map { it.key }.toSet()
        val recs = analysis.factors
            .filter { it.direction == "higher" && it.confidence != "low" && it.key in active && ACTIONS.containsKey(it.key) }
            .sortedByDescending { it.relativeRisk ?: 0.0 }
            .mapNotNull { x -> ACTIONS[x.key]?.let { RecommendationItem(x.key, it) } }
            .take(3).toMutableList()

        val fv = forecast.features
        val combo = analysis.combinations.firstOrNull { x ->
            x.direction == "higher" && x.confidence != "low" && x.members.all { fv[it] == true }
        }
        if (combo != null && recs.size < 3) {
            val act = combo.members.firstNotNullOfOrNull { ACTIONS[it] }
            if (act != null) recs.add(RecommendationItem(combo.key, act))
        }
        val timing = (analysis.riskTimes + analysis.weekdayPatterns)
            .filter { it.direction == "higher" && it.confidence != "low" && it.key in active }
            .maxByOrNull { it.relativeRisk ?: 0.0 }
        if (timing != null && recs.size < 3) {
            recs.add(RecommendationItem(
                timing.key,
                if (timing.key.startsWith("time:")) "Plan support and a brief activity before this historically harder time window."
                else "Add support and plan a manageable activity for this historically harder weekday."
            ))
        }
        if ((fv["exercise"] == false || fv["productive"] == false) && recs.size < 3) {
            val habit = analysis.factors.firstOrNull { it.direction == "lower" && it.confidence != "low" && fv[it.key] == false && ACTIONS.containsKey(it.key) }
            if (habit != null) recs.add(RecommendationItem(habit.key, ACTIONS[habit.key]!!))
        }
        analysis.urges.strategies.filter { it.eligible && it.successRate >= 0.65 }.take(1).forEach { s ->
            if (recs.size < 3) recs.add(RecommendationItem("coping", "Use your previously logged coping action: ${s.action}."))
        }
        if (forecast.available && forecast.level == "high" && recs.none { it.factor == "recentFall" }) {
            val latest = forecast.effects.firstOrNull { it.key == "recentFall" || it.key == "cycleWindow" }
            if (latest != null && ACTIONS.containsKey(latest.key)) recs.add(RecommendationItem(latest.key, ACTIONS[latest.key]!!))
        }
        return if (recs.isNotEmpty()) recs else listOf(RecommendationItem(null, "Keep recording both clean and fall days. No individual recommendation is supported by enough comparable data yet."))
    }

    fun buildTodayAlerts(
        data: AppData,
        analysis: AnalysisResult,
        forecast: ForecastResult,
        today: LocalDate = LocalDate.now(),
        curHour: Int = java.time.LocalTime.now().hour
    ): List<String> {
        val lang = data.cfg.lang
        val todayStr = today.toString()
        val runs = runs(data.days, today)
        val out = mutableListOf<String>()
        if (analysis.cycleWindow != null && runs.cur >= analysis.cycleWindow.lo && runs.cur <= analysis.cycleWindow.hi) {
            out.add(StringsBn.t(lang, "You are in your usual cycle window (${analysis.cycleWindow.lo}–${analysis.cycleWindow.hi} days).", "আপনার সাধারণ চক্রের সময় চলছে (${analysis.cycleWindow.lo}–${analysis.cycleWindow.hi} দিন)।"))
        }
        if (analysis.riskyWeekday != null && jsDayOfWeek(today) == analysis.riskyWeekday.day) {
            val wdList = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
            val wd = StringsBn.tv(lang, wdList[analysis.riskyWeekday.day])
            out.add(StringsBn.t(lang, "Historically, $wd has had a higher relapse rate.", "আগের তথ্যে $wd-এ রিল্যাপ্সের হার বেশি দেখা গেছে।"))
        }
        val hr = analysis.highRisk
        if (hr.peakHour != null && !hr.preliminary) {
            val diff = (hr.peakHour - curHour + 24) % 24
            if (diff <= 1) {
                out.add(StringsBn.t(lang, "Approaching your high-risk hour (${"%02d".format(hr.peakHour)}:00). Keep your phone away and stay out of bed.", "আপনার ঝুঁকিপূর্ণ সময় (${"%02d".format(hr.peakHour)}:00) কাছাকাছি। ফোন দূরে রাখুন এবং বিছানায় থাকবেন না।"))
            }
        }
        if (forecast.available && forecast.level == "high") {
            out.add(StringsBn.t(lang, "Tomorrow’s estimated risk is High (${(forecast.probability * 100).toInt()}%). Prepare your if–then plan tonight.", "আগামীকালের ঝুঁকি বেশি (${(forecast.probability * 100).toInt()}%)। আজ রাতেই পরিকল্পনা ঠিক রাখুন।"))
        }
        return out
    }

}
