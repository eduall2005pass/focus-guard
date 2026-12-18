package com.focusguard.streakreport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.streakreport.logic.*
import com.focusguard.streakreport.logic.StringsBn.t
import com.focusguard.streakreport.logic.StringsBn.tv
import com.focusguard.streakreport.model.*
import com.focusguard.streakreport.ui.theme.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    data: AppData,
    analysis: AnalysisResult,
    forecast: ForecastResult,
    today: LocalDate,
    viewMonth: YearMonth,
    onChangeMonth: (YearMonth) -> Unit,
    onToggleDay: (String, String?) -> Unit,
    onOpenRelapseForm: () -> Unit,
    onOpenNotWell: () -> Unit,
    onToggleStopCheck: (Int) -> Unit,
    onStartRecovery: () -> Unit,
    onSetRecoveryEnergy: (Int) -> Unit,
    onToggleRecoveryTask: (Int) -> Unit,
    onSaveCheckin: (Checkin) -> Unit,
    onToggleDailyNoti: () -> Unit,
    onLogReturn: (String, Int, Int) -> Unit,
    onLogRest: (String, String) -> Unit,
    onOpenDayDetails: (String) -> Unit = {}
) {
    val haptic = LocalHapticFeedback.current
    val lang = data.cfg.lang
    val todayStr = today.toString()
    val runs = remember(data.days, todayStr) { StreakAnalysis.runs(data.days, today) }
    val locale = if (lang == "bn") Locale("bn", "BD") else Locale("en", "GB")

    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(data.recovery.stopModeUntil) {
        while (data.recovery.stopModeUntil > System.currentTimeMillis()) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    // Small return timer state
    var activeReturnTask by remember { mutableStateOf<String?>(null) }
    var activeReturnTarget by remember { mutableStateOf(5) }
    var activeReturnStartMs by remember { mutableStateOf(0L) }
    var returnStatusMsg by remember { mutableStateOf("") }
    var selectedMicroTask by remember { mutableStateOf(Constants.MICRO_TASKS.first()) }
    var selectedReturnMin by remember { mutableStateOf(5) }
    var returnExpanded by remember { mutableStateOf(false) }

    // Rest-to-return state
    var restExpanded by remember { mutableStateOf(false) }
    var restReason by remember { mutableStateOf(Constants.REST_REASONS.first()) }
    var restResult by remember { mutableStateOf(Constants.REST_RESULTS.first()) }
    var restMsg by remember { mutableStateOf("") }

    // Check-in form state
    val savedCi = data.checkins[todayStr]
    var ciSleep by remember(todayStr, savedCi) { mutableStateOf(savedCi?.sleep?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: "") }
    val hsContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(todayStr, savedCi) {
        if (ciSleep.isBlank()) {
            val homeSleepHours = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val rec = com.focusguard.essentials.data.repository.DailyEssentialsRepository(hsContext).getSleepRecord(todayStr)
                    if (rec.totalMinutes > 0) rec.totalMinutes / 60.0 else null
                } catch (_: Exception) {
                    null
                }
            }
            if (homeSleepHours != null) {
                ciSleep = if (homeSleepHours % 1.0 == 0.0) {
                    homeSleepHours.toInt().toString()
                } else {
                    String.format(java.util.Locale.US, "%.1f", homeSleepHours)
                }
            }
        }
    }
    var ciStress by remember(todayStr, savedCi) { mutableStateOf(savedCi?.stress?.toString() ?: "") }
    var ciMood by remember(todayStr, savedCi) { mutableStateOf(savedCi?.mood?.toString() ?: "") }
    var ciAlone by remember(todayStr, savedCi) { mutableStateOf(savedCi?.alone?.let { if (it) "yes" else "no" } ?: "") }
    var ciLonely by remember(todayStr, savedCi) { mutableStateOf(savedCi?.lonely?.let { if (it) "yes" else "no" } ?: "") }
    var ciBored by remember(todayStr, savedCi) { mutableStateOf(savedCi?.bored?.let { if (it) "yes" else "no" } ?: "") }
    var ciPhone by remember(todayStr, savedCi) { mutableStateOf(savedCi?.phone?.let { if (it) "yes" else "no" } ?: "") }
    var ciExam by remember(todayStr, savedCi) { mutableStateOf(savedCi?.exam?.let { if (it) "yes" else "no" } ?: "") }
    var ciTime by remember(todayStr, savedCi) { mutableStateOf(savedCi?.riskTime ?: "unknown") }
    var ciExercise by remember(todayStr, savedCi) { mutableStateOf(savedCi?.exercise?.let { if (it) "yes" else "no" } ?: "") }
    var ciProductive by remember(todayStr, savedCi) { mutableStateOf(savedCi?.productive?.let { if (it) "yes" else "no" } ?: "") }
    var ciEnergy by remember(todayStr, savedCi) { mutableStateOf(savedCi?.energy?.toString() ?: "") }
    var ciClarity by remember(todayStr, savedCi) { mutableStateOf(savedCi?.clarity?.toString() ?: "") }
    var ciInterest by remember(todayStr, savedCi) { mutableStateOf(savedCi?.interest?.toString() ?: "") }
    var ciSleepQuality by remember(todayStr, savedCi) { mutableStateOf(savedCi?.sleepQuality ?: "") }
    var ciBedTime by remember(todayStr, savedCi) { mutableStateOf(savedCi?.bedTime ?: "") }
    var ciErrors by remember { mutableStateOf<Set<String>>(emptySet()) }
    var ciStatusErr by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Stop Right Here 2-hour mode
        val remMs = data.recovery.stopModeUntil - nowMs
        if (remMs > 0) {
            item {
                val hrs = (remMs / 3600000).toInt()
                val mins = ((remMs % 3600000) / 60000).toInt()
                val secs = ((remMs % 60000) / 1000).toInt()
                val clock = "%02d:%02d:%02d".format(hrs, mins, secs)
                val items = listOf(
                    t(lang, "Take a shower", "গোসল করুন"),
                    t(lang, "Eat or drink water", "কিছু খান বা পানি পান করুন"),
                    t(lang, "Go outside for 10 min", "১০ মিনিটের জন্য বাইরে যান")
                )
                SrCardBox(borderColor = SrRed.copy(alpha = 0.45f), bgColor = SrRed.copy(alpha = 0.08f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(t(lang, "Stop Right Here mode", "এখানেই থামি মোড"), color = SrRed, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(clock, color = SrRed, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    Text(t(lang, "2-hour protection active. Break the chain—do not repeat today.", "২ ঘণ্টার সুরক্ষা চলছে। চক্রটি এখানেই ভাঙুন—আজ আর নয়।"), color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items.forEachIndexed { idx, lbl ->
                            SrTaskRow(lbl, data.recovery.stopChecks.getOrElse(idx) { false }) { onToggleStopCheck(idx) }
                        }
                    }

                }
            }
        }

        // 2. Today's Warnings
        val warnings = buildList {
            val dSince = analysis.daysSinceLastFall
            if (dSince != null && dSince in 0..3) {
                add(t(lang, "A relapse happened within the last 3 days—repeat risk is highest right now.", "গত ৩ দিনের মধ্যে রিল্যাপ্স হয়েছে—এখন আবার হওয়ার ঝুঁকি সবচেয়ে বেশি।"))
            } else if (dSince != null && dSince in 4..7) {
                add(t(lang, "Day $dSince of the 7-day post-relapse recovery window. Protect your energy and stay out of bed when tired.", "রিল্যাপ্সের পর ৭ দিনের রিকভারি উইন্ডোর $dSince নম্বর দিন। ক্লান্ত থাকলে বিছানা ছাড়ুন।"))
            }
            if (analysis.cycleWindow?.inWindow == true) {
                add(t(lang, "You are in your usual cycle window (${analysis.cycleWindow.lo}–${analysis.cycleWindow.hi} days).", "আপনার সাধারণ চক্রের সময় চলছে (${analysis.cycleWindow.lo}–${analysis.cycleWindow.hi} দিন)।"))
            }
            if (analysis.riskyWeekday != null && StreakAnalysis.jsDayOfWeek(today) == analysis.riskyWeekday.day) {
                val wdList = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
                val wd = tv(lang, wdList[analysis.riskyWeekday.day])
                add(t(lang, "Historically, $wd has had a higher relapse rate.", "আগের তথ্যে $wd-এ রিল্যাপ্সের হার বেশি দেখা গেছে।"))
            }
            val hr = analysis.highRisk
            if (hr.peakHour != null && !hr.preliminary) {
                val curH = java.time.LocalTime.now().hour
                val diff = (hr.peakHour - curH + 24) % 24
                if (diff <= 1) {
                    add(t(lang, "Approaching your high-risk hour (${"%02d".format(hr.peakHour)}:00). Keep your phone away and stay out of bed.", "আপনার ঝুঁকিপূর্ণ সময় (${"%02d".format(hr.peakHour)}:00) কাছাকাছি। ফোন দূরে রাখুন এবং বিছানায় থাকবেন না।"))
                }
            }
            if (forecast.available && forecast.level == "high") {
                add(t(lang, "Tomorrow’s estimated risk is High (${(forecast.probability * 100).toInt()}%). Prepare your if–then plan tonight.", "আগামীকালের ঝুঁকি বেশি (${(forecast.probability * 100).toInt()}%)। আজ রাতেই পরিকল্পনা ঠিক রাখুন।"))
            }
        }
        if (warnings.isNotEmpty()) {
            item {
                SrCardBox(borderColor = SrAmber.copy(alpha = 0.4f), bgColor = SrAmber.copy(alpha = 0.07f)) {
                    Text(t(lang, "Today’s alerts", "আজকের সতর্কতা"), color = SrAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    warnings.forEach { w ->
                        Text("• $w", color = SrText, fontSize = 13.5.sp, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
        }

        // 3. Streak Card
        item {
            val entries = data.days.entries.filter { it.key <= todayStr }
            val msg = when {
                entries.isEmpty() -> t(lang, "Mark today, or tap past dates in the calendar.", "আজকের দিন বসান, বা ক্যালেন্ডারে আগের তারিখে ট্যাপ করুন।")
                runs.cur > 0 && runs.cur >= runs.best -> t(lang, "This is your best streak so far.", "এটাই এখন পর্যন্ত আপনার সেরা স্ট্রিক।")
                runs.cur > 0 -> t(lang, "${runs.best - runs.cur + 1} days to beat your best of ${runs.best}.", "সেরা ${runs.best} দিন পার করতে আর ${runs.best - runs.cur + 1} দিন।")
                else -> t(lang, "Best streak: ${runs.best} days. The next clean day starts a new one.", "সেরা স্ট্রিক ${runs.best} দিন। পরের ক্লিন দিন থেকে নতুন শুরু।")
            }
            SrCardBox {
                Text(t(lang, "Current streak", "চলমান স্ট্রিক"), color = SrMute, fontSize = 12.5.sp)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${runs.cur}", fontSize = 52.sp, fontWeight = FontWeight.Bold, color = SrText, lineHeight = 56.sp)
                    Text(t(lang, "days", "দিন"), color = SrMute, fontSize = 15.sp, modifier = Modifier.padding(bottom = 10.dp))
                }
                val ratio = if (runs.best > 0) (runs.cur.toFloat() / runs.best).coerceIn(0f, 1f) else 0f
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(9.dp)).background(SrTile)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).background(SrGreen))
                }
                Text(msg, color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 6.dp))

                // 7-day strip (Mon..Sun)
                val dowMon0 = (today.dayOfWeek.value - 1)
                val monday = today.minusDays(dowMon0.toLong())
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (0..6).forEach { i ->
                        val d = monday.plusDays(i.toLong())
                        val k = d.toString()
                        val v = data.days[k]
                        val isToday = k == todayStr
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SrTile)
                                .then(if (isToday) Modifier.border(1.dp, SrMute, RoundedCornerShape(10.dp)) else Modifier)
                                .padding(vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(d.dayOfWeek.getDisplayName(TextStyle.NARROW, locale), color = SrMute, fontSize = 11.5.sp)
                            Spacer(Modifier.height(5.dp))
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(if (v == "c") SrGreen else Color.Transparent)
                                    .border(1.5.dp, when (v) { "c" -> SrGreen; "x" -> SrRed; else -> Color(0xFF3B4553) }, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    when (v) { "c" -> "✓"; "x" -> "✕"; else -> "" },
                                    color = if (v == "c") Color.White else SrRed,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SrButton(
                        t(lang, "Clean today", "আজ ক্লিন"),
                        modifier = Modifier.weight(1f),
                        primary = data.days[todayStr] == "c",
                        leadingIcon = Icons.Default.Check
                    ) {
                        onToggleDay(todayStr, if (data.days[todayStr] == "c") null else "c")
                    }
                    SrButton(
                        t(lang, "Relapsed", "রিল্যাপ্স"),
                        modifier = Modifier.weight(1f),
                        danger = data.days[todayStr] == "x",
                        leadingIcon = Icons.Default.Close
                    ) {
                        val was = data.days[todayStr] == "x"
                        onToggleDay(todayStr, if (was) null else "x")
                        if (!was) onOpenRelapseForm()
                    }
                }
                Spacer(Modifier.height(10.dp))
                SrButton(
                    t(lang, "Not feeling well right now", "এখন ভালো লাগছে না"),
                    modifier = Modifier.fillMaxWidth(),
                    amber = true
                ) { onOpenNotWell() }

                val hr = analysis.highRisk
                if (hr.todayCount > 0 || hr.avg7 != null) {
                    HorizontalDivider(color = SrLine, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        val avgStr = hr.avg7?.let { " • ${t(lang, "7d avg:", "৭ দিনের গড়:")} ${"%.1f".format(it)}" } ?: ""
                        Text("${t(lang, "Episodes today:", "আজকের সংখ্যা:")} ${hr.todayCount}$avgStr", color = SrMute, fontSize = 12.5.sp)
                        when (hr.dailyTrend) {
                            "improving" -> SrPill(t(lang, "Decreasing ↓", "কমছে ↓"), SrGreen)
                            "worsening" -> SrPill(t(lang, "Higher ↑", "বাড়ছে ↑"), SrRed)
                        }
                    }
                }
            }
        }

        // 4. 7-day Recovery Card
        item {
            val rec = data.recovery
            SrCardBox {
                if (rec.startDate == null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(t(lang, "7-day recovery", "৭ দিনের রিকভারি"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        SrButton(t(lang, "Start Day 1/7", "দিন ১/৭ শুরু")) { onStartRecovery() }
                    }
                    Text(t(lang, "After a relapse, the first 7 days are the hardest. Track energy and 3 small tasks here.", "রিল্যাপ্সের পরের ৭ দিন সবচেয়ে কঠিন। এখানে প্রতিদিন শক্তি ও ছোট ৩টি কাজ ট্র্যাক করুন।"), color = SrMute, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                } else {
                    val diff = (StreakAnalysis.dayDiff(rec.startDate, todayStr) ?: 0) + 1
                    val dayNum = maxOf(1, diff)
                    val shownDay = minOf(7, dayNum)
                    val todayLog = rec.dailyLogs[todayStr] ?: RecoveryDailyLog()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(t(lang, "7-day recovery", "৭ দিনের রিকভারি"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        if (dayNum > 7) SrPill(t(lang, "7/7 Completed!", "৭/৭ সম্পন্ন!"), SrGreen)
                        else SrPill(t(lang, "Day $shownDay/7", "দিন $shownDay/৭"), SrAmber)
                    }
                    Text(t(lang, "Best record: ${maxOf(rec.bestDays, shownDay)}/7 days", "আগের সেরা রেকর্ড: ${maxOf(rec.bestDays, shownDay)}/৭ দিন"), color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp))
                    Text(t(lang, "Today’s energy (1–5)", "আজকের শক্তি (১–৫)"), color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                    SrScaleRow(todayLog.energy) { onSetRecoveryEnergy(it) }
                    Spacer(Modifier.height(10.dp))
                    val tasks = listOf(
                        t(lang, "Get out of bed within 15 min", "ঘুম ভেঙে ১৫ মিনিটে বিছানা ছাড়া"),
                        t(lang, "Go outside or walk 10 min", "বাইরে যাওয়া বা ১০ মিনিট হাঁটা"),
                        t(lang, "Keep phone away during weak hours", "দুর্বল সময়ে ফোন দূরে রাখা")
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tasks.forEachIndexed { idx, lbl ->
                            SrTaskRow(lbl, todayLog.tasks.getOrElse(idx) { false }) { onToggleRecoveryTask(idx) }
                        }
                    }
                }
            }
        }

        // 5. Small Return & Rest Card
        item {
            val lab = analysis.recoveryLab
            val rAvg = lab.avgReturnMin?.let { "${it.toInt()}m" } ?: "–"
            SrCardBox {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(t(lang, "Small Return & Rest", "ছোট ফেরা ও বিশ্রাম"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    if (lab.returnCount > 0) Text("${t(lang, "Avg return: ", "ফেরার গড়: ")}$rAvg", color = SrMute, fontSize = 12.5.sp)
                }
                Text(t(lang, "Take one tiny transition step or log how rest helped you return.", "ছোট একটি পদক্ষেপ নিন অথবা বিশ্রামের পর কাজে ফেরা ট্র্যাক করুন।"), color = SrMute, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))

                HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
                Text(
                    t(lang, "▸ Small Return Plan (transition step)", "▸ ছোট Return Plan (কাজে ফেরার ধাপ)"),
                    color = SrMute, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp,
                    modifier = Modifier.fillMaxWidth().clickable { returnExpanded = !returnExpanded }
                )
                if (returnExpanded) {
                    Spacer(Modifier.height(8.dp))
                    SrDropdown(
                        t(lang, "Which small step will you take?", "আমি কোন ছোট কাজটি করব?"),
                        tv(lang, selectedMicroTask),
                        Constants.MICRO_TASKS.map { it to tv(lang, it) }
                    ) { selectedMicroTask = it }
                    Spacer(Modifier.height(8.dp))
                    SrDropdown(
                        t(lang, "Target time (minutes)", "কাজে ফেরার সময় (মিনিট)"),
                        "$selectedReturnMin ${t(lang, "min", "মিনিট")}",
                        Constants.RETURN_TIMES.map { it.toString() to "$it ${t(lang, "min", "মিনিট")}" }
                    ) { selectedReturnMin = it.toIntOrNull() ?: 5 }
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SrButton(t(lang, "Start small step", "ছোট পদক্ষেপ শুরু"), modifier = Modifier.weight(1f), primary = true) {
                            activeReturnTask = selectedMicroTask
                            activeReturnTarget = selectedReturnMin
                            activeReturnStartMs = System.currentTimeMillis()
                            returnStatusMsg = t(lang, "Started: ", "শুরু হয়েছে: ") + tv(lang, selectedMicroTask) + " — " + t(lang, "go at your own pace.", "নিজের গতিতে করুন।")
                        }
                        SrButton(t(lang, "Done", "করে ফেলেছি"), modifier = Modifier.weight(1f), enabled = activeReturnTask != null) {
                            val tsk = activeReturnTask ?: return@SrButton
                            val mins = maxOf(0, ((System.currentTimeMillis() - activeReturnStartMs) / 60000L).toInt())
                            onLogReturn(tsk, mins, activeReturnTarget)
                            activeReturnTask = null
                            returnStatusMsg = t(lang, "Done ($mins min). Even a small step is progress.", "সম্পন্ন ($mins মিনিট)। ছোট পদক্ষেপটিও অগ্রগতি।")
                        }
                    }
                    if (returnStatusMsg.isNotBlank()) Text(returnStatusMsg, color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 6.dp))
                }

                HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
                Text(
                    t(lang, "▸ Rest-to-Return log", "▸ বিশ্রাম ও কাজে ফেরা (Rest & Return)"),
                    color = SrMute, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp,
                    modifier = Modifier.fillMaxWidth().clickable { restExpanded = !restExpanded }
                )
                if (restExpanded) {
                    Spacer(Modifier.height(8.dp))
                    SrDropdown(
                        t(lang, "Reason for rest", "বিশ্রামের কারণ"),
                        tv(lang, restReason),
                        Constants.REST_REASONS.map { it to tv(lang, it) }
                    ) { restReason = it }
                    Spacer(Modifier.height(8.dp))
                    SrDropdown(
                        t(lang, "Could you return to work after rest?", "বিশ্রামের পর কাজে ফিরতে পারলাম?"),
                        tv(lang, restResult),
                        Constants.REST_RESULTS.map { it to tv(lang, it) }
                    ) { restResult = it }
                    Spacer(Modifier.height(10.dp))
                    SrButton(t(lang, "Log rest", "Rest log করুন"), modifier = Modifier.fillMaxWidth(), primary = true) {
                        onLogRest(restReason, restResult)
                        restMsg = t(lang, "Rest logged.", "বিশ্রামের তথ্য সেভ হয়েছে।")
                    }
                    if (restMsg.isNotBlank()) Text(restMsg, color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }

        // 6. Next-day risk card
        item {
            ForecastCard(data, analysis, forecast, today)
        }

        // 7. Active if-then plans
        if (data.cfg.plans.isNotEmpty()) {
            item {
                val matches = if (savedCi != null) data.cfg.plans.filter { p ->
                    when (p.whenKey) {
                        "alone" -> savedCi.alone
                        "lonely" -> savedCi.lonely == true
                        "bored" -> savedCi.bored == true
                        "phone" -> savedCi.phone
                        "stress" -> savedCi.stress >= 4
                        "sleep" -> savedCi.sleep < 6.0
                        "mood" -> savedCi.mood <= 2
                        "exam" -> savedCi.exam
                        else -> false
                    }
                } else emptyList()
                val toShow = if (matches.isNotEmpty()) matches else data.cfg.plans.take(3)
                val title = if (matches.isNotEmpty()) t(lang, "Active if–then plan for today", "আজকের সক্রিয় যদি–তাহলে পরিকল্পনা") else t(lang, "Your if–then plans", "আপনার যদি–তাহলে পরিকল্পনা")
                val names = mapOf(
                    "alone" to t(lang, "I am alone", "একা থাকি"),
                    "lonely" to t(lang, "I feel lonely", "নিঃসঙ্গ লাগে"),
                    "bored" to t(lang, "I feel bored", "বোর লাগে"),
                    "phone" to t(lang, "I use my phone at night", "রাতে ফোন ব্যবহার করি"),
                    "stress" to t(lang, "Stress is high", "চাপ বেশি থাকে"),
                    "sleep" to t(lang, "I slept under 6 hours", "৬ ঘণ্টার কম ঘুমাই"),
                    "mood" to t(lang, "My mood is low", "মন খারাপ থাকে"),
                    "exam" to t(lang, "I have exam pressure", "পরীক্ষার চাপ থাকে")
                )
                SrCardBox {
                    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(bottom = 6.dp))
                    toShow.forEach { p ->
                        Text("${t(lang, "If", "যদি")} ${names[p.whenKey] ?: p.whenKey} → ${p.thenText}", fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }

        // 8. Daily Check-in Card (all 16 fields + native Daily 9 PM Notification toggle)
        item {
            val scaleOpts = listOf("" to t(lang, "Choose", "বাছুন")) + (1..5).map { it.toString() to it.toString() }
            val ynOpts = listOf("" to t(lang, "Choose", "বাছুন"), "yes" to t(lang, "Yes", "হ্যাঁ"), "no" to t(lang, "No", "না"))
            val timeOpts = listOf(
                "unknown" to t(lang, "Not sure", "নিশ্চিত নই"),
                "0" to tv(lang, "12 AM–6 AM"),
                "1" to tv(lang, "6 AM–12 PM"),
                "2" to tv(lang, "12 PM–6 PM"),
                "3" to tv(lang, "6 PM–12 AM")
            )
            val sqOpts = listOf("" to t(lang, "Choose", "বাছুন")) + Constants.SLEEP_QUALITY_OPTS.map { it to tv(lang, it) }
            val btOpts = listOf("" to t(lang, "Choose", "বাছুন")) + Constants.BED_TIME_OPTS.map { it to tv(lang, it) }

            SrCardBox {
                Text("${t(lang, "Daily check-in", "প্রতিদিনের চেক-ইন")}  ${t(lang, "about 30 seconds", "প্রায় ৩০ সেকেন্ড")}", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(bottom = 10.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(t(lang, "Sleep (hours)", "ঘুম (ঘণ্টা)"), color = SrMute, fontSize = 12.5.sp)
                        OutlinedTextField(
                            value = ciSleep,
                            onValueChange = { ciSleep = it; ciErrors = ciErrors - "sleep" },
                            singleLine = true,
                            isError = "sleep" in ciErrors,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine,
                                errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText
                            )
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Stress (1–5)", "চাপ (১–৫)"), ciStress.ifBlank { t(lang, "Choose", "বাছুন") }, scaleOpts, "stress" in ciErrors) {
                            ciStress = it; ciErrors = ciErrors - "stress"
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Mood (1–5)", "মন (১–৫)"), ciMood.ifBlank { t(lang, "Choose", "বাছুন") }, scaleOpts, "mood" in ciErrors) {
                            ciMood = it; ciErrors = ciErrors - "mood"
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Alone today?", "আজ একা ছিলেন?"), ynOpts.firstOrNull { it.first == ciAlone }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts, "alone" in ciErrors) {
                            ciAlone = it; ciErrors = ciErrors - "alone"
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Felt lonely?", "নিঃসঙ্গ লেগেছে?"), ynOpts.firstOrNull { it.first == ciLonely }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts) { ciLonely = it }
                    }
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Felt bored?", "বোর লেগেছে?"), ynOpts.firstOrNull { it.first == ciBored }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts) { ciBored = it }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Phone at night?", "রাতে ফোন?"), ynOpts.firstOrNull { it.first == ciPhone }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts, "phone" in ciErrors) {
                            ciPhone = it; ciErrors = ciErrors - "phone"
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Exam pressure?", "পরীক্ষার চাপ?"), ynOpts.firstOrNull { it.first == ciExam }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts, "exam" in ciErrors) {
                            ciExam = it; ciErrors = ciErrors - "exam"
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Hardest time tomorrow?", "কঠিন সময়?"), timeOpts.firstOrNull { it.first == ciTime }?.second ?: t(lang, "Not sure", "নিশ্চিত নই"), timeOpts) { ciTime = it }
                    }
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Walked / exercised?", "হাঁটা বা ব্যায়াম?"), ynOpts.firstOrNull { it.first == ciExercise }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts) { ciExercise = it }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Useful activity?", "কাজের কাজ?"), ynOpts.firstOrNull { it.first == ciProductive }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts) { ciProductive = it }
                    }
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Energy (1–5)", "শক্তি (১–৫)"), ciEnergy.ifBlank { t(lang, "Choose", "বাছুন") }, scaleOpts) { ciEnergy = it }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Mental clarity (1–5)", "মনোযোগ (১–৫)"), ciClarity.ifBlank { t(lang, "Choose", "বাছুন") }, scaleOpts) { ciClarity = it }
                    }
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Interest (1–5)", "আগ্রহ (১–৫)"), ciInterest.ifBlank { t(lang, "Choose", "বাছুন") }, scaleOpts) { ciInterest = it }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Sleep quality", "ঘুমের মান"), if (ciSleepQuality.isBlank()) t(lang, "Choose", "বাছুন") else tv(lang, ciSleepQuality), sqOpts) { ciSleepQuality = it }
                    }
                    Box(Modifier.weight(1f)) {
                        SrDropdown(t(lang, "Inactive in bed", "বিছানায় সময়"), if (ciBedTime.isBlank()) t(lang, "Choose", "বাছুন") else tv(lang, ciBedTime), btOpts) { ciBedTime = it }
                    }
                }

                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SrButton(t(lang, "Save check-in", "চেক-ইন সেভ"), modifier = Modifier.weight(1f), primary = true) {
                        val errs = mutableSetOf<String>()
                        val sl = ciSleep.toDoubleOrNull()
                        if (sl == null || sl < 0 || sl > 24) errs.add("sleep")
                        val st = ciStress.toIntOrNull(); if (st == null || st !in 1..5) errs.add("stress")
                        val md = ciMood.toIntOrNull(); if (md == null || md !in 1..5) errs.add("mood")
                        if (ciAlone.isBlank()) errs.add("alone")
                        if (ciPhone.isBlank()) errs.add("phone")
                        if (ciExam.isBlank()) errs.add("exam")
                        ciErrors = errs
                        if (errs.isNotEmpty()) {
                            ciStatusErr = t(lang, "Please fill in the highlighted fields (Sleep, Stress, Mood, Alone, Phone, Exam).", "লাল চিহ্নিত ঘরগুলো পূরণ করুন (ঘুম, চাপ, মন, একা, ফোন, পরীক্ষা)।")
                            return@SrButton
                        }
                        ciStatusErr = ""
                        onSaveCheckin(
                            Checkin(
                                sleep = sl!!, stress = st!!, mood = md!!,
                                alone = ciAlone == "yes", phone = ciPhone == "yes", exam = ciExam == "yes",
                                riskTime = ciTime,
                                lonely = if (ciLonely.isBlank()) null else ciLonely == "yes",
                                bored = if (ciBored.isBlank()) null else ciBored == "yes",
                                exercise = if (ciExercise.isBlank()) null else ciExercise == "yes",
                                productive = if (ciProductive.isBlank()) null else ciProductive == "yes",
                                energy = ciEnergy.toIntOrNull(),
                                clarity = ciClarity.toIntOrNull(),
                                interest = ciInterest.toIntOrNull(),
                                sleepQuality = ciSleepQuality,
                                bedTime = ciBedTime
                            )
                        )
                    }
                    SrButton(
                        if (data.cfg.dailyNotiEnabled) t(lang, "10:40 PM Alert: ON", "রাত ১০:৪০: চালু") else t(lang, "10:40 PM Alert: OFF", "রাত ১০:৪০: বন্ধ"),
                        modifier = Modifier.weight(1f),
                        active = data.cfg.dailyNotiEnabled
                    ) { onToggleDailyNoti() }
                }
                if (ciStatusErr.isNotBlank()) {
                    Text(ciStatusErr, color = SrRed, fontSize = 12.5.sp, modifier = Modifier.padding(top = 6.dp))
                } else {
                    Text(
                        if (savedCi != null) t(lang, "Today’s check-in is saved.", "আজকের চেক-ইন সেভ হয়েছে।")
                        else t(lang, "Check in even on clean days so the comparison is meaningful.", "তুলনাটি কাজে লাগাতে ক্লিন দিনেও চেক-ইন করুন।"),
                        color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }

        // 9. Summary Tiles
        item {
            val entries = data.days.entries.filter { it.key <= todayStr }
            val mk = todayStr.substring(0, 7)
            val inM = entries.count { it.key.startsWith(mk) && it.value == "c" }
            val totalClean = entries.count { it.value == "c" }
            val succ = if (entries.isNotEmpty()) (totalClean * 100 / entries.size) else 0
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    Triple(t(lang, "Best", "সেরা"), "${runs.best}", t(lang, "days", "দিন")),
                    Triple(t(lang, "This month", "এই মাস"), "$inM/${today.dayOfMonth}", t(lang, "clean days", "দিন ক্লিন")),
                    Triple(t(lang, "Success", "সফলতা"), "$succ%", t(lang, "of entries", "লেখা দিনের"))
                ).forEach { (a, b, c) ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(SrCard).border(1.dp, SrLine, RoundedCornerShape(14.dp)).padding(12.dp)
                    ) {
                        Text(a, color = SrMute, fontSize = 12.sp)
                        Text(b, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = SrText)
                        Text(c, color = SrMute, fontSize = 12.sp)
                    }
                }
            }
        }

        // 10. Interactive Monthly Calendar
        item {
            val firstDay = viewMonth.atDay(1)
            val firstDow = StreakAnalysis.jsDayOfWeek(firstDay)
            val daysInMonth = viewMonth.lengthOfMonth()
            val curYm = YearMonth.from(today)

            SrCardBox {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    SrButton("‹") { onChangeMonth(viewMonth.minusMonths(1)) }
                    Text(
                        "${viewMonth.month.getDisplayName(TextStyle.FULL, locale)} ${viewMonth.year}",
                        fontWeight = FontWeight.SemiBold, fontSize = 16.sp
                    )
                    SrButton("›", enabled = viewMonth < curYm) { onChangeMonth(viewMonth.plusMonths(1)) }
                }
                Spacer(Modifier.height(10.dp))
                val headers = if (lang == "bn") listOf("র", "সো", "ম", "বু", "বৃ", "শু", "শ") else listOf("S", "M", "T", "W", "T", "F", "S")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    headers.forEach { h ->
                        Text(h, color = SrMute, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(6.dp))
                val cells = firstDow + daysInMonth
                val rows = (cells + 6) / 7
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (r in 0 until rows) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (c in 0..6) {
                                val idx = r * 7 + c
                                val dayNum = idx - firstDow + 1
                                if (dayNum !in 1..daysInMonth) {
                                    Spacer(Modifier.weight(1f).aspectRatio(1f))
                                } else {
                                    val d = viewMonth.atDay(dayNum)
                                    val k = d.toString()
                                    val v = data.days[k]
                                    val future = d.isAfter(today)
                                    val isToday = k == todayStr
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(when (v) { "c" -> SrGreen; "x" -> SrRed.copy(alpha = 0.16f); else -> SrTile })
                                            .then(
                                                when {
                                                    v == "x" && isToday -> Modifier.border(2.dp, SrRed, RoundedCornerShape(10.dp))
                                                    isToday -> Modifier.border(2.dp, SrText, RoundedCornerShape(10.dp))
                                                    v == "x" -> Modifier.border(1.dp, SrRed, RoundedCornerShape(10.dp))
                                                    else -> Modifier
                                                }
                                            )
                                            .combinedClickable(
                                                enabled = !future,
                                                onClick = {
                                                    val nextV = when (v) { null -> "c"; "c" -> "x"; else -> null }
                                                    onToggleDay(k, nextV)
                                                },
                                                onLongClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    onOpenDayDetails(k)
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "$dayNum",
                                            color = when {
                                                future -> SrMute.copy(alpha = 0.35f)
                                                v == "c" -> Color(0xFF04251A)
                                                v == "x" -> SrRed
                                                else -> SrText
                                            },
                                            fontWeight = if (v == "c") FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 13.5.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Text(t(lang, "Tap a date to switch status • Hold a date to view details.", "তারিখে ট্যাপ করলে স্ট্যাটাস বদলাবে • ধরে রাখলে ওই দিনের সব তথ্য দেখাবে।"), color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}

@Composable
fun ForecastCard(data: AppData, analysis: AnalysisResult, forecast: ForecastResult, today: LocalDate) {
    val lang = data.cfg.lang
    val savedCi = data.checkins[today.toString()]
    var relExpanded by remember { mutableStateOf(false) }

    SrCardBox {
        Text(t(lang, "Next-day risk", "পরের দিনের ঝুঁকি"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Spacer(Modifier.height(6.dp))
        when {
            savedCi == null -> Text(t(lang, "Save a daily check-in to estimate the following day.", "পরের দিনের হিসাবের জন্য প্রতিদিনের check-in সেভ করুন।"), color = SrMute, fontSize = 13.5.sp)
            !forecast.available -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t(lang, "Not enough comparable data for a risk estimate.", "ঝুঁকি হিসাবের জন্য তুলনাযোগ্য তথ্য কম."), fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                    SrPill(t(lang, "Preliminary", "প্রাথমিক"))
                }
                Text(
                    "${forecast.sampleSize} ${t(lang, "paired days", "টি জোড়া দিন")} (${forecast.fallCount} fall, ${forecast.cleanCount} clean). ${t(lang, "Need 21 paired days, 3 falls and 7 clean days.", "অন্তত ২১টি জোড়া দিন, ৩টি fall ও ৭টি clean দিন দরকার।")}",
                    color = SrMute, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)
                )
            }
            else -> {
                val lvl = when (forecast.level) {
                    "high" -> t(lang, "High", "বেশি")
                    "moderate" -> t(lang, "Moderate", "মাঝারি")
                    else -> t(lang, "Low", "কম")
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(lvl, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = SrText)
                    Text("${(forecast.probability * 100).toInt()}% ${t(lang, "estimated", "আনুমানিক")}", color = SrMute, fontSize = 13.5.sp, modifier = Modifier.padding(bottom = 4.dp))
                }
                forecast.effects.take(3).forEach { eff ->
                    val lbl = tv(lang, StreakAnalysis.LABELS[eff.key] ?: eff.key)
                    Text("• $lbl — ${"%.1f".format(eff.relativeRisk)}×", fontSize = 13.5.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
        Text(
            t(lang, "▸ Prediction reliability", "▸ পূর্বাভাসের নির্ভরযোগ্যতা"),
            color = SrMute, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth().clickable { relExpanded = !relExpanded }
        )
        if (relExpanded) {
            val q = forecast.reliability ?: analysis.reliability
            val walk = if (q.count > 0 && q.modelBrier != null && q.baselineBrier != null)
                "Walk-forward: n=${q.count}, model ${"%.3f".format(q.modelBrier)}, baseline ${"%.3f".format(q.baselineBrier)}"
            else t(lang, "Not enough historical pairs to test predictions.", "পূর্বাভাস যাচাইয়ের মতো জোড়া তথ্য নেই।")
            Text(walk, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
