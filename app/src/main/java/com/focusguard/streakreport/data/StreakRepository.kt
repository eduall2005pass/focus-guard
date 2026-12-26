package com.focusguard.streakreport.data

import android.content.Context
import com.focusguard.streakreport.logic.StreakAnalysis
import com.focusguard.streakreport.model.*
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

class StreakRepository(private val context: Context) {
    private val file: File get() = File(context.filesDir, "streakreport_data.json")

    fun load(): AppData {
        val base = if (!file.exists()) {
            AppData()
        } else {
            try {
                fromJson(file.readText())
            } catch (_: Exception) {
                AppData()
            }
        }
        return mergeFromStreakPrefs(base)
    }

    fun isStopModeOrResetActive(): Boolean {
        val now = System.currentTimeMillis()
        val resetUntil = context.getSharedPreferences("streakreport_ui_prefs", Context.MODE_PRIVATE)
            .getLong("urge_reset_until", 0L)
        if (resetUntil > now) return true
        return load().recovery.stopModeUntil > now
    }

    fun save(data: AppData) {
        try {
            file.writeText(toJson(data, includePinAndPrefs = true))
            syncToStreakPrefs(data)
            com.focusguard.policy.HighRiskHourGuard.refreshFromStreakData(context)
            com.focusguard.streakreport.widget.StreakWidgets.refreshAll(context)
        } catch (_: Exception) {}
    }

    private fun mergeFromStreakPrefs(data: AppData): AppData {
        val prefs = context.getSharedPreferences(PREFS_STREAK, Context.MODE_PRIVATE)
        val resetDates = prefs.getStringSet(KEY_RESET_DATES, emptySet())?.toSet() ?: emptySet()
        val originIso = prefs.getString(KEY_ORIGIN_DATE, null) ?: prefs.getString(KEY_START_DATE, null)
        val today = LocalDate.now()
        val todayStr = today.toString()

        val merged = data.days.toMutableMap()
        var changed = false

        resetDates.forEach { d ->
            if (Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(d) && d <= todayStr && merged[d] == null) {
                merged[d] = "x"
                changed = true
            }
        }

        val originDate = originIso?.let { StreakAnalysis.parseDate(it) }
        if (originDate != null && !originDate.isAfter(today)) {
            var cur: LocalDate = originDate
            while (cur.isBefore(today)) {
                val iso = cur.toString()
                if (merged[iso] == null && iso !in resetDates) {
                    merged[iso] = "c"
                    changed = true
                }
                cur = cur.plusDays(1)
            }
        }

        return if (changed) data.copy(days = merged) else data
    }

    private fun syncToStreakPrefs(data: AppData) {
        val prefs = context.getSharedPreferences(PREFS_STREAK, Context.MODE_PRIVATE)
        val today = LocalDate.now()
        val todayStr = today.toString()
        val validEntries = data.days.filterKeys { Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(it) && it <= todayStr }

        val resetDates = validEntries.filterValues { it == "x" }.keys.toSet()
        val lastRelapse = resetDates.maxOrNull()?.let { StreakAnalysis.parseDate(it) }
        val earliestDate = validEntries.keys.minOrNull()?.let { StreakAnalysis.parseDate(it) }

        val existingOrigin = prefs.getString(KEY_ORIGIN_DATE, null)?.let { StreakAnalysis.parseDate(it) }
        val originDate = listOfNotNull(existingOrigin, earliestDate).minOrNull() ?: today

        val startDate = when {
            lastRelapse != null -> lastRelapse
            earliestDate != null -> earliestDate.minusDays(1)
            else -> prefs.getString(KEY_START_DATE, null)?.let { StreakAnalysis.parseDate(it) } ?: today
        }

        val runs = StreakAnalysis.runs(validEntries, today)
        val best = maxOf(prefs.getInt(KEY_BEST_STREAK, 0), runs.best)

        prefs.edit()
            .putString(KEY_START_DATE, startDate.toString())
            .putString(KEY_ORIGIN_DATE, originDate.toString())
            .putInt(KEY_BEST_STREAK, best)
            .putStringSet(KEY_RESET_DATES, resetDates)
            .apply()
    }

    fun exportBackupJson(data: AppData): String = toJson(data, includePinAndPrefs = false)

    fun importBackupJson(current: AppData, raw: String): AppData? {
        return try {
            val imported = fromJson(raw)
            if (
                imported.days.isEmpty() && imported.log.isEmpty() &&
                imported.highrisk.isEmpty() && imported.checkins.isEmpty() &&
                imported.cfg.plans.isEmpty() && imported.cfg.acts.isEmpty() &&
                imported.cfg.letter.isBlank() && imported.rests.isEmpty() && imported.returns.isEmpty()
            ) {
                return null
            }
            val mergedDays = current.days + imported.days
            val mergedLog = (current.log + imported.log).associateBy { it.id }.values.toList()
            val mergedCheckins = current.checkins + imported.checkins
            val mergedPredictions = current.predictions + imported.predictions
            val mergedHighrisk = (current.highrisk + imported.highrisk).associateBy { it.id }.values.toList()
            val mergedRests = current.rests + imported.rests
            val mergedReturns = current.returns + imported.returns
            val mergedRecovery = RecoveryState(
                startDate = current.recovery.startDate ?: imported.recovery.startDate,
                bestDays = maxOf(current.recovery.bestDays, imported.recovery.bestDays),
                completedCycles = maxOf(current.recovery.completedCycles, imported.recovery.completedCycles),
                stopModeUntil = current.recovery.stopModeUntil,
                stopChecks = current.recovery.stopChecks,
                dailyLogs = imported.recovery.dailyLogs + current.recovery.dailyLogs
            )
            val mergedCfg = current.cfg.copy(
                acts = if (current.cfg.acts.isEmpty()) imported.cfg.acts else current.cfg.acts,
                letter = current.cfg.letter.ifBlank { imported.cfg.letter },
                plans = if (current.cfg.plans.isEmpty()) imported.cfg.plans else current.cfg.plans
            )
            AppData(
                days = mergedDays,
                log = mergedLog,
                checkins = mergedCheckins,
                predictions = mergedPredictions,
                highrisk = mergedHighrisk,
                recovery = mergedRecovery,
                rests = mergedRests,
                returns = mergedReturns,
                cfg = mergedCfg
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun toJson(data: AppData, includePinAndPrefs: Boolean): String {
        val root = JSONObject()
        root.put("days", JSONObject().apply { data.days.forEach { (k, v) -> put(k, v) } })
        root.put("log", JSONArray().apply {
            data.log.forEach { e ->
                put(JSONObject().apply {
                    put("id", e.id); put("type", e.type); put("date", e.date); put("time", e.time)
                    put("place", JSONArray(e.place)); put("feel", JSONArray(e.feel))
                    put("trig", JSONArray(e.trig)); put("act", JSONArray(e.act))
                    if (e.intensity != null) put("intensity", e.intensity) else put("intensity", JSONObject.NULL)
                    if (e.duration != null) put("duration", e.duration) else put("duration", JSONObject.NULL)
                    put("note", e.note); put("plan", e.plan)
                })
            }
        })
        root.put("checkins", JSONObject().apply {
            data.checkins.forEach { (k, ci) ->
                put(k, JSONObject().apply {
                    put("sleep", ci.sleep); put("stress", ci.stress); put("mood", ci.mood)
                    put("alone", ci.alone); put("phone", ci.phone); put("exam", ci.exam)
                    put("riskTime", ci.riskTime)
                    if (ci.lonely != null) put("lonely", ci.lonely)
                    if (ci.bored != null) put("bored", ci.bored)
                    if (ci.exercise != null) put("exercise", ci.exercise)
                    if (ci.productive != null) put("productive", ci.productive)
                    if (ci.energy != null) put("energy", ci.energy)
                    if (ci.clarity != null) put("clarity", ci.clarity)
                    if (ci.interest != null) put("interest", ci.interest)
                    if (ci.sleepQuality.isNotBlank()) put("sleepQuality", ci.sleepQuality)
                    if (ci.bedTime.isNotBlank()) put("bedTime", ci.bedTime)
                })
            }
        })
        root.put("predictions", JSONObject().apply {
            data.predictions.forEach { (k, p) ->
                put(k, JSONObject().apply {
                    put("targetDate", p.targetDate); put("probability", p.probability)
                    put("baseline", p.baseline); put("level", p.level); put("createdAt", p.createdAt)
                    if (p.actual != null) put("actual", p.actual) else put("actual", JSONObject.NULL)
                })
            }
        })
        root.put("highrisk", JSONArray().apply {
            data.highrisk.forEach { e ->
                put(JSONObject().apply {
                    put("id", e.id); put("date", e.date); put("time", e.time)
                    if (e.hour != null) put("hour", e.hour)
                    put("energy", e.energy)
                    if (e.inBed != null) put("inBed", e.inBed)
                    put("action", e.action); put("state", e.state); put("context", e.context)
                    if (e.urge != null) put("urge", e.urge)
                    put("outcome", e.outcome)
                })
            }
        })
        root.put("recovery", JSONObject().apply {
            if (data.recovery.startDate != null) put("startDate", data.recovery.startDate)
            put("bestDays", data.recovery.bestDays)
            put("completedCycles", data.recovery.completedCycles)
            put("stopModeUntil", data.recovery.stopModeUntil)
            put("stopChecks", JSONArray(data.recovery.stopChecks))
            put("dailyLogs", JSONObject().apply {
                data.recovery.dailyLogs.forEach { (k, dl) ->
                    put(k, JSONObject().apply {
                        if (dl.energy != null) put("energy", dl.energy)
                        put("tasks", JSONArray(dl.tasks))
                    })
                }
            })
        })
        root.put("rests", JSONArray().apply {
            data.rests.forEach { r ->
                put(JSONObject().apply { put("at", r.at); put("reason", r.reason); put("result", r.result) })
            }
        })
        root.put("returns", JSONArray().apply {
            data.returns.forEach { r ->
                put(JSONObject().apply { put("at", r.at); put("task", r.task); put("minutes", r.minutes); put("target", r.target) })
            }
        })
        if (data.cfg.acts.isNotEmpty()) root.put("acts", JSONArray(data.cfg.acts))
        if (data.cfg.letter.isNotBlank()) root.put("letter", data.cfg.letter)
        root.put("plans", JSONArray().apply {
            data.cfg.plans.forEach { p ->
                put(JSONObject().apply { put("when", p.whenKey); put("then", p.thenText) })
            }
        })
        if (includePinAndPrefs) {
            if (data.cfg.pinHash != null) root.put("pinHash", data.cfg.pinHash)
            root.put("lang", data.cfg.lang)
            root.put("dailyNotiEnabled", data.cfg.dailyNotiEnabled)
            root.put("peakNotiEnabled", data.cfg.peakNotiEnabled)
            root.put("peakNotiHour", data.cfg.peakNotiHour)
        }
        return root.toString()
    }

    private fun fromJson(raw: String): AppData {
        val j = JSONObject(raw)
        val daysObj = j.optJSONObject("days") ?: j
        val days = mutableMapOf<String, String>()
        daysObj.keys().forEach { k ->
            val v = daysObj.optString(k, "")
            if (Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(k) && (v == "c" || v == "x")) days[k] = v
        }

        fun JSONArray?.toStrList(): List<String> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it, "").takeIf { s -> s.isNotBlank() } }

        val logArr = j.optJSONArray("log")
        val logs = mutableListOf<LogEntry>()
        if (logArr != null) {
            for (i in 0 until logArr.length()) {
                val o = logArr.optJSONObject(i) ?: continue
                val type = o.optString("type", "")
                val date = o.optString("date", "")
                if ((type == "fall" || type == "urge") && Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(date)) {
                    logs.add(LogEntry(
                        id = o.optString("id", "").ifBlank { newId() },
                        type = type, date = date, time = o.optString("time", ""),
                        place = o.optJSONArray("place").toStrList(),
                        feel = o.optJSONArray("feel").toStrList(),
                        trig = o.optJSONArray("trig").toStrList(),
                        act = o.optJSONArray("act").toStrList(),
                        intensity = if (o.isNull("intensity")) null else o.optInt("intensity").takeIf { it in 1..5 },
                        duration = if (o.isNull("duration")) null else o.optInt("duration").takeIf { it in 0..1440 },
                        note = o.optString("note", ""),
                        plan = o.optString("plan", "")
                    ))
                }
            }
        }

        val ciObj = j.optJSONObject("checkins")
        val checkins = mutableMapOf<String, Checkin>()
        ciObj?.keys()?.forEach { k ->
            val o = ciObj.optJSONObject(k) ?: return@forEach
            if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(k)) return@forEach
            val sleep = o.optDouble("sleep", -1.0)
            val stress = o.optInt("stress", 0)
            val mood = o.optInt("mood", 0)
            if (sleep in 0.0..24.0 && stress in 1..5 && mood in 1..5 && o.has("alone") && o.has("phone") && o.has("exam")) {
                checkins[k] = Checkin(
                    sleep = sleep, stress = stress, mood = mood,
                    alone = o.optBoolean("alone"), phone = o.optBoolean("phone"), exam = o.optBoolean("exam"),
                    riskTime = o.optString("riskTime", "unknown"),
                    lonely = if (o.has("lonely") && !o.isNull("lonely")) o.optBoolean("lonely") else null,
                    bored = if (o.has("bored") && !o.isNull("bored")) o.optBoolean("bored") else null,
                    exercise = if (o.has("exercise") && !o.isNull("exercise")) o.optBoolean("exercise") else null,
                    productive = if (o.has("productive") && !o.isNull("productive")) o.optBoolean("productive") else null,
                    energy = if (o.has("energy") && !o.isNull("energy")) o.optInt("energy").takeIf { it in 1..5 } else null,
                    clarity = if (o.has("clarity") && !o.isNull("clarity")) o.optInt("clarity").takeIf { it in 1..5 } else null,
                    interest = if (o.has("interest") && !o.isNull("interest")) o.optInt("interest").takeIf { it in 1..5 } else null,
                    sleepQuality = o.optString("sleepQuality", ""),
                    bedTime = o.optString("bedTime", "")
                )
            }
        }

        val hrArr = j.optJSONArray("highrisk")
        val highrisk = mutableListOf<HighRiskEntry>()
        if (hrArr != null) {
            for (i in 0 until hrArr.length()) {
                val o = hrArr.optJSONObject(i) ?: continue
                val date = o.optString("date", "")
                val out = o.optString("outcome", "")
                if (Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(date) && (out == "handled" || out == "happened")) {
                    highrisk.add(HighRiskEntry(
                        id = o.optString("id", "").ifBlank { newId() },
                        date = date, time = o.optString("time", ""),
                        hour = if (o.has("hour") && !o.isNull("hour")) o.optInt("hour").takeIf { it in 0..23 } else null,
                        energy = o.optInt("energy", 3).coerceIn(1, 5),
                        inBed = if (o.has("inBed") && !o.isNull("inBed")) o.optBoolean("inBed") else null,
                        action = o.optString("action", ""),
                        state = o.optString("state", ""),
                        context = o.optString("context", ""),
                        urge = if (o.has("urge") && !o.isNull("urge")) o.optInt("urge").takeIf { it in 1..5 } else null,
                        outcome = out
                    ))
                }
            }
        }

        val recObj = j.optJSONObject("recovery")
        val recovery = if (recObj != null) {
            val dlObj = recObj.optJSONObject("dailyLogs")
            val dlMap = mutableMapOf<String, RecoveryDailyLog>()
            dlObj?.keys()?.forEach { k ->
                val o = dlObj.optJSONObject(k) ?: return@forEach
                val tArr = o.optJSONArray("tasks")
                val tasks = (0..2).map { idx -> tArr?.optBoolean(idx, false) ?: false }
                dlMap[k] = RecoveryDailyLog(
                    energy = if (o.has("energy") && !o.isNull("energy")) o.optInt("energy").takeIf { it in 1..5 } else null,
                    tasks = tasks
                )
            }
            val scArr = recObj.optJSONArray("stopChecks")
            RecoveryState(
                startDate = recObj.optString("startDate", "").takeIf { Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(it) },
                bestDays = recObj.optInt("bestDays", 0).coerceAtLeast(0),
                completedCycles = recObj.optInt("completedCycles", 0).coerceAtLeast(0),
                stopModeUntil = recObj.optLong("stopModeUntil", 0L),
                stopChecks = (0..2).map { idx -> scArr?.optBoolean(idx, false) ?: false },
                dailyLogs = dlMap
            )
        } else RecoveryState()

        val restsArr = j.optJSONArray("rests")
        val rests = mutableListOf<RestEntry>()
        if (restsArr != null) {
            for (i in 0 until restsArr.length()) {
                val o = restsArr.optJSONObject(i) ?: continue
                rests.add(RestEntry(o.optString("at", ""), o.optString("reason", ""), o.optString("result", "")))
            }
        }

        val retArr = j.optJSONArray("returns")
        val returns = mutableListOf<ReturnEntry>()
        if (retArr != null) {
            for (i in 0 until retArr.length()) {
                val o = retArr.optJSONObject(i) ?: continue
                returns.add(ReturnEntry(o.optString("at", ""), o.optString("task", ""), o.optInt("minutes", 0), o.optInt("target", 5)))
            }
        }

        val plansArr = j.optJSONArray("plans")
        val plans = mutableListOf<PlanRule>()
        if (plansArr != null) {
            for (i in 0 until plansArr.length()) {
                val o = plansArr.optJSONObject(i) ?: continue
                val w = o.optString("when", "")
                val th = o.optString("then", "")
                if (w in Constants.PLAN_WHEN_KEYS && th.isNotBlank()) plans.add(PlanRule(w, th.take(160)))
            }
        }

        val cfg = AppConfig(
            acts = j.optJSONArray("acts").toStrList(),
            letter = j.optString("letter", ""),
            pinHash = j.optString("pinHash", "").takeIf { it.isNotBlank() },
            plans = plans,
            lang = if (j.optString("lang", "en") == "bn") "bn" else "en",
            dailyNotiEnabled = j.optBoolean("dailyNotiEnabled", true),
            peakNotiEnabled = j.optBoolean("peakNotiEnabled", false),
            peakNotiHour = j.optInt("peakNotiHour", 21).coerceIn(0, 23)
        )

        return AppData(days = days, log = logs, checkins = checkins, highrisk = highrisk, recovery = recovery, rests = rests, returns = returns, cfg = cfg)
    }

    companion object {
        private const val PREFS_STREAK = "focus_guard_streak_prefs"
        private const val KEY_START_DATE = "streak_start_date"
        private const val KEY_BEST_STREAK = "best_streak"
        private const val KEY_RESET_DATES = "reset_dates"
        private const val KEY_ORIGIN_DATE = "streak_origin_date"

        fun newId(): String = java.lang.Long.toString(System.currentTimeMillis(), 36) + (1000..9999).random().toString(36)
        fun sha256Pin(pin: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(("streakreport:$pin").toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
