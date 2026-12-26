package com.focusguard.streakreport.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.focusguard.essentials.data.repository.DailyEssentialsRepository
import com.focusguard.policy.HighRiskHourGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.focusguard.streakreport.logic.*
import com.focusguard.streakreport.logic.StringsBn.t
import com.focusguard.streakreport.logic.StringsBn.tv
import com.focusguard.streakreport.model.AppData
import com.focusguard.streakreport.ui.theme.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun InsightsScreen(
    data: AppData,
    analysis: AnalysisResult,
    forecast: ForecastResult,
    today: LocalDate,
    onSetPeakNoti: (Boolean, Int) -> Unit
) {
    val lang = data.cfg.lang
    val locale = if (lang == "bn") Locale("bn", "BD") else Locale("en", "GB")
    val hr = analysis.highRisk
    val lab = analysis.recoveryLab
    var selectedHour by remember(hr.peakHour) { mutableStateOf(data.cfg.peakNotiHour) }
    var allFactorsExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 24-hour High-Risk Analysis + Native 30-min early warning notification
        item {
            SrCardBox {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(t(lang, "24-hour high-risk analysis", "২৪ ঘণ্টার ঝুঁকি বিশ্লেষণ"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    if (hr.preliminary) SrPill(t(lang, "Preliminary", "প্রাথমিক"))
                    else SrPill(t(lang, "Active", "সক্রিয়"), SrGreen)
                }
                val peakText = hr.peakHour?.let { "%02d:00 – %02d:00".format(it, (it + 1) % 24) } ?: t(lang, "No timed logs yet", "এখনো সময়ের তথ্য নেই")
                Text("${t(lang, "Peak risk hour:", "সবচেয়ে ঝুঁকিপূর্ণ সময়:")} $peakText", color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))

                // 24h Bar Chart Canvas
                val maxH = maxOf(1, hr.hours.maxOfOrNull { it.total } ?: 1)
                Canvas(modifier = Modifier.fillMaxWidth().height(72.dp)) {
                    val barW = size.width / 24f * 0.72f
                    val gap = size.width / 24f
                    hr.hours.forEachIndexed { idx, x ->
                        val ratio = x.total.toFloat() / maxH
                        val h = maxOf(4f, ratio * (size.height - 8f))
                        val color = when {
                            x.happened > 0 -> SrRed
                            x.handled > 0 -> SrGreen
                            else -> SrLine
                        }
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(idx * gap, size.height - h),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf("00", "06", "12", "18", "23").forEach { Text(it, color = SrMute, fontSize = 11.sp) }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("■ ${t(lang, "Happened", "হয়েছে")}", color = SrRed, fontSize = 12.sp)
                    Text("■ ${t(lang, "Handled", "সামলেছি")}", color = SrGreen, fontSize = 12.sp)
                }

                // Locked Hours Preview
                val lockCtx = LocalContext.current
                LaunchedEffect(Unit) { HighRiskHourGuard.ensureLoaded(lockCtx) }
                val lockEnabled = HighRiskHourGuard.isEnabled()
                val lockedPreviews = remember(hr) { HighRiskHourGuard.computeLockedHourPreviews(hr) }
                HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = t(lang, "Locked Hours Preview", "লক করা সময়ের প্রিভিউ"),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = SrText
                    )
                    SrPill(
                        text = when {
                            !lockEnabled -> t(lang, "Off", "বন্ধ")
                            lockedPreviews.isEmpty() -> t(lang, "No data", "তথ্য নেই")
                            else -> t(lang, "Active", "চালু")
                        },
                        color = if (lockEnabled && lockedPreviews.isNotEmpty()) SrRed else SrMute
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                if (lockedPreviews.isEmpty()) {
                    Text(
                        text = t(
                            lang,
                            "Log timed high-risk moments to automatically calculate your locked hours.",
                            "সময়সহ হাই-রিস্ক ইভেন্ট লগ করলে অটোমেটিক লক করা সময় এখানে দেখাবে।"
                        ),
                        color = SrMute,
                        fontSize = 12.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        lockedPreviews.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SrTile)
                                    .border(1.dp, SrLine, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = HighRiskHourGuard.formatHourRange12h(item.hour),
                                    color = SrText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${item.riskPercent}% ${t(lang, "Risk", "ঝুঁকি")}",
                                    color = if (item.riskPercent >= 80) SrRed else SrAmber,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
                Text(t(lang, "In bed vs. out of bed", "বিছানায় বনাম বাইরে"), color = SrMute, fontSize = 12.5.sp)
                if (hr.inBed.total > 0 || hr.outBed.total > 0) {
                    SrBarRow(t(lang, "In bed", "বিছানায়"), hr.inBed.happened, hr.inBed.total)
                    SrBarRow(t(lang, "Out of bed", "বাইরে"), hr.outBed.happened, hr.outBed.total)
                    if (hr.bedPreliminary) {
                        Text(
                            t(lang, "Shows % of logged moments that resulted in relapse. (Preliminary)", "লগ করা মুহূর্তের কত শতাংশ রিল্যাপ্স হয়েছে তা দেখায়। (প্রাথমিক)"),
                            color = SrMute, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                } else {
                    Text(t(lang, "Use \"Not feeling well\" to compare in-bed vs out-of-bed moments.", "বিছানায় বনাম বাইরে তুলনা দেখতে \"এখন ভালো লাগছে না\" ব্যবহার করুন।"), color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp))
                }

                HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
                Text(t(lang, "What helps you handle it most", "কোন কাজে সবচেয়ে বেশি সামলাতে পারেন"), color = SrMute, fontSize = 12.5.sp)
                if (hr.actions.isEmpty()) {
                    Text(t(lang, "No coping actions recorded yet.", "এখনো কোনো সামলানোর কাজ লেখা হয়নি।"), color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp))
                } else {
                    hr.actions.forEach { a ->
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(tv(lang, a.action), fontSize = 13.5.sp)
                            Text("${(a.rate * 100).toInt()}% (${a.handled}/${a.total})", color = SrGreen, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }
                }

                HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
                Text(t(lang, "30-minute early warning notification", "বিপদের সময়ের ৩০ মিনিট আগের নোটিফিকেশন"), color = SrMute, fontSize = 12.5.sp)
                Spacer(Modifier.height(6.dp))
                val hourOpts = (0..23).map { h ->
                    val rH = (h + 23) % 24
                    h.toString() to "%02d:00 (${t(lang, "alert at", "রিমাইন্ডার")} %02d:30)".format(h, rH)
                }
                SrDropdown("", hourOpts.firstOrNull { it.first == selectedHour.toString() }?.second ?: hourOpts.first().second, hourOpts) {
                    selectedHour = it.toIntOrNull() ?: 21
                    if (data.cfg.peakNotiEnabled) onSetPeakNoti(true, selectedHour)
                }
                Spacer(Modifier.height(8.dp))
                SrButton(
                    if (data.cfg.peakNotiEnabled) t(lang, "Early Alert: ON (Tap to turn off)", "আগাম সতর্কতা: চালু (বন্ধ করতে চাপুন)")
                    else t(lang, "Enable Auto Notification", "অটো নোটিফিকেশন চালু করুন"),
                    modifier = Modifier.fillMaxWidth(),
                    primary = !data.cfg.peakNotiEnabled,
                    active = data.cfg.peakNotiEnabled
                ) {
                    onSetPeakNoti(!data.cfg.peakNotiEnabled, selectedHour)
                }
            }
        }

        // 1b. Candlestick trend: relapsed days red, handled-only days green
        item {
            RelapsedDaysCandlestickCard(data = data, lang = lang, locale = locale)
        }

        // 2. Recovery Analytics
        item {
            fun f1(v: Double?): String = v?.let { "%.1f/5".format(it) } ?: "–"
            val rAvg = lab.avgReturnMin?.let { "${it.toInt()}m" } ?: "–"
            val restPct = if (lab.restTotal > 0) "${(lab.restEasy * 100 / lab.restTotal)}%" else "–"

            SrCardBox {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(t(lang, "Recovery Analytics", "রিকভারি বিশ্লেষণ"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    if (lab.preliminary) SrPill(t(lang, "Preliminary", "প্রাথমিক"))
                    else SrPill(t(lang, "7d+", "৭+ দিন"), SrGreen)
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(t(lang, "Avg Energy", "গড় শক্তি"), f1(lab.avgEnergy), "${t(lang, "Clarity", "স্পষ্টতা")}: ${f1(lab.avgClarity)}"),
                        Triple(t(lang, "Interest", "আগ্রহ"), f1(lab.avgInterest), "${t(lang, "Return avg", "ফেরার গড়")}: $rAvg"),
                        Triple(t(lang, "Rest→Return", "বিশ্রাম→ফেরা"), restPct, "${lab.restEasy}/${lab.restTotal} ${t(lang, "easy", "সহজে")}")
                    ).forEach { (a, b, c) ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(SrTile).padding(10.dp)) {
                            Text(a, color = SrMute, fontSize = 11.5.sp)
                            Text(b, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = SrText)
                            Text(c, color = SrMute, fontSize = 11.5.sp)
                        }
                    }
                }
                if (lab.topState != null) {
                    HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
                    Text(t(lang, "Most frequent low-activation state", "সবচেয়ে বেশি হওয়া অবস্থা"), color = SrMute, fontSize = 12.sp)
                    Text(tv(lang, lab.topState.label), fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                    val ctxText = lab.topContext?.let { " • ${t(lang, "Context", "পরিস্থিতি")}: ${tv(lang, it.label)} (${it.count})" } ?: ""
                    Text("${lab.topState.count} ${t(lang, "times", "বার")}$ctxText", color = SrMute, fontSize = 12.5.sp)
                }
                if (lab.preliminary) {
                    Text(t(lang, "At least 7 check-ins needed before drawing energy/interest trends.", "৭ দিনের check-in হলে energy ও আগ্রহের প্রাথমিক ধারা দেখানো হবে।"), color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp))
                } else {
                    if (lab.lowEnergyDays7 >= 4) Text(t(lang, "Energy was 2/5 or lower on 4+ of the last 7 check-ins. Consider discussing persistent fatigue with a doctor.", "শেষ ৭টি check-in-এর ৪+ দিনে শক্তি ২/৫ বা কম ছিল। দীর্ঘস্থায়ী ক্লান্তির জন্য চিকিৎসকের সাথে কথা বলুন।"), color = SrAmber, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp))
                    if (lab.unrefreshingSleep7 >= 3) Text(t(lang, "Tired even after sleep was logged 3+ times recently. Evaluating sleep quality may help.", "একাধিক দিনে ঘুমিয়েও ক্লান্ত লাগা নথিভুক্ত হয়েছে। ঘুমের মান দেখা উপকারী হতে পারে।"), color = SrAmber, fontSize = 12.5.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }

        // 3. Next-day risk forecast
        item { ForecastCard(data, analysis, forecast, today) }

        // 4. Patterns & Recommendations
        item {
            val recs = remember(analysis, forecast) { StreakAnalysis.recommendations(analysis, forecast) }
            val tr = analysis.trends
            val meaningful = analysis.factors.filter { it.direction != "uncertain" }

            SrCardBox {
                Text(t(lang, "Patterns & recommendations", "প্যাটার্ন ও পরামর্শ"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                recs.forEach { r ->
                    HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 8.dp))
                    val lbl = r.factor?.let { tv(lang, StreakAnalysis.LABELS[it] ?: it) } ?: t(lang, "General next step", "সাধারণ পরবর্তী পদক্ষেপ")
                    Text(lbl, color = SrMute, fontSize = 12.sp)
                    val actTxt = if (r.factor == "coping") {
                        t(lang, "Use your previously logged coping action: ", "আগে লেখা সামলানোর উপায়টি ব্যবহার করুন: ") + tv(lang, r.action.removePrefix("Use your previously logged coping action: "))
                    } else tv(lang, r.action)
                    Text(actTxt, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }

                HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
                Text(t(lang, "Recent 7-day clean rate", "শেষ ৭ দিনের clean হার"), color = SrMute, fontSize = 12.sp)
                val r7 = tr.recent7.cleanRate?.let { "${(it * 100).toInt()}%" } ?: "–"
                val r30 = tr.recent30.cleanRate?.let { "${(it * 100).toInt()}%" } ?: "–"
                Text("$r7 (${tr.recent7.clean}/${tr.recent7.recorded}) • ${t(lang, "30 days", "৩০ দিন")}: $r30", fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)

                if (meaningful.isNotEmpty()) {
                    meaningful.forEach { item ->
                        HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 8.dp))
                        Text(tv(lang, item.label), fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        SrBarRow(t(lang, "With", "আছে"), item.yes.falls, item.yes.total)
                        SrBarRow(t(lang, "Without", "নেই"), item.no.falls, item.no.total)
                    }
                }
                if (analysis.triggers.triggers.isNotEmpty()) {
                    HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 8.dp))
                    Text(t(lang, "Top triggers in relapse notes", "রিল্যাপ্স নোটের প্রধান কারণ"), color = SrMute, fontSize = 12.5.sp)
                    analysis.triggers.triggers.forEach { tg ->
                        Text("• ${tv(lang, tg.label)}: ${tg.count}/${analysis.triggers.noteCount}", fontSize = 13.5.sp, modifier = Modifier.padding(top = 3.dp))
                    }
                }
                HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
                Text(
                    t(lang, "▸ All paired factor comparisons (${analysis.pairedDays})", "▸ সব জোড়া তথ্যের তুলনা (${analysis.pairedDays})"),
                    color = SrMute, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().clickable { allFactorsExpanded = !allFactorsExpanded }
                )
                if (allFactorsExpanded) {
                    analysis.factors.forEach { f ->
                        Spacer(Modifier.height(8.dp))
                        Text(tv(lang, f.label), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        SrBarRow(t(lang, "With", "আছে"), f.yes.falls, f.yes.total)
                        SrBarRow(t(lang, "Without", "নেই"), f.no.falls, f.no.total)
                    }
                }
            }
        }

        // 5. Urges, coping & recovery
        item {
            val u = analysis.urges
            SrCardBox {
                Text(t(lang, "Urges, coping & recovery", "urge, coping ও recovery"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(bottom = 10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(t(lang, "Events", "ঘটনা"), "${u.totalEvents}", "${t(lang, "7d", "৭ দিন")}: ${u.count7}"),
                        Triple(t(lang, "Resisted", "সামলেছেন"), "${u.total}", "${t(lang, "30d", "৩০ দিন")}: ${u.resisted30}"),
                        Triple(t(lang, "Recovery", "রিকভারি"), u.recovery.medianDays?.let { "${it.toInt()}d" } ?: "–", t(lang, "median", "মধ্যক"))
                    ).forEach { (a, b, c) ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(SrTile).padding(10.dp)) {
                            Text(a, color = SrMute, fontSize = 11.5.sp)
                            Text(b, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = SrText)
                            Text(c, color = SrMute, fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }

        // 6. 30-Day Streak Trend Line Chart
        item {
            val runs = remember(data.days, today) { StreakAnalysis.runs(data.days, today) }
            val days30 = remember(today) { (0..29).map { today.minusDays((29 - it).toLong()) } }
            val vals = days30.map { runs.out[it.toString()] ?: 0 }
            val maxV = maxOf(4, vals.maxOrNull() ?: 4)
            val midV = (maxV + 1) / 2
            val xFmt = remember(locale) { DateTimeFormatter.ofPattern("d MMM", locale) }

            SrCardBox {
                Text("${t(lang, "Streak trend", "স্ট্রিকের ওঠানামা")}  ${t(lang, "last 30 days", "শেষ ৩০ দিন")}", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(bottom = 10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().height(116.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.width(24.dp).fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("$maxV", color = SrMute, fontSize = 11.sp)
                        Text("$midV", color = SrMute, fontSize = 11.sp)
                        Text("0", color = SrMute, fontSize = 11.sp)
                    }
                    Canvas(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        val padY = 8f
                        val usableH = size.height - padY * 2
                        listOf(padY, padY + usableH * (1f - midV.toFloat() / maxV), size.height - padY).forEach { gy ->
                            drawLine(color = SrLine, start = Offset(0f, gy), end = Offset(size.width, gy), strokeWidth = 1.5f)
                        }
                        val stepX = size.width / 29f
                        val linePath = Path()
                        val fillPath = Path()
                        vals.forEachIndexed { i, v ->
                            val x = i * stepX
                            val y = size.height - padY - (v.toFloat() / maxV) * usableH
                            if (i == 0) {
                                linePath.moveTo(x, y)
                                fillPath.moveTo(x, size.height - padY)
                                fillPath.lineTo(x, y)
                            } else {
                                linePath.lineTo(x, y)
                                fillPath.lineTo(x, y)
                            }
                        }
                        fillPath.lineTo(size.width, size.height - padY)
                        fillPath.close()
                        drawPath(fillPath, color = SrGreen.copy(alpha = 0.14f))
                        drawPath(linePath, color = SrGreen, style = Stroke(width = 4f, join = StrokeJoin.Round))
                        days30.forEachIndexed { i, d ->
                            if (data.days[d.toString()] == "x") {
                                drawCircle(color = SrRed, radius = 6f, center = Offset(i * stepX, size.height - padY))
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(days30.first().format(xFmt), color = SrMute, fontSize = 11.sp)
                    Text(days30[15].format(xFmt), color = SrMute, fontSize = 11.sp)
                    Text(days30.last().format(xFmt), color = SrMute, fontSize = 11.sp)
                }
                val proj = remember(data.days, today, data.recovery.bestDays) {
                    runCatching {
                        com.focusguard.streakreport.logic.RecoveryProjection.compute(
                            days = data.days,
                            today = today,
                            historicalBestDays = maxOf(28, data.recovery.bestDays, runs.best)
                        )
                    }.getOrNull()
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SrRed.copy(alpha = 0.08f))
                        .border(1.dp, SrRed.copy(alpha = 0.40f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 13.dp)
                ) {
                    if (proj == null || proj.currentStreak <= 0) {
                        Text(
                            "Start clean today — every day builds momentum.",
                            color = SrMute,
                            fontSize = 13.5.sp
                        )
                    } else {
                        val enFmt = remember { DateTimeFormatter.ofPattern("d MMM", Locale("en", "GB")) }
                        val k = proj.currentStreak
                        val fastDays = kotlin.math.round(proj.recoverCurrentGoodDays).toLong().coerceAtLeast(k.toLong())
                        val maxDays = kotlin.math.round(proj.recoverCurrentNowDays).toLong().coerceAtLeast(fastDays)
                        val maxDate = today.plusDays(maxDays).format(enFmt)
                        val body = buildAnnotatedString {
                            append("One slip resets you to Day 0. Rebuilding takes up to ")
                            withStyle(SpanStyle(color = SrRed, fontWeight = FontWeight.ExtraBold)) {
                                append("$maxDays ${if (maxDays == 1L) "day" else "days"}")
                            }
                            append(" (")
                            withStyle(SpanStyle(color = SrText, fontWeight = FontWeight.Bold)) {
                                append(maxDate)
                            }
                            append(").")
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "⚠ Protect your $k-day streak",
                                color = SrRed,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp
                            )
                            Text(
                                body,
                                color = SrText,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp
                            )
                        }
                    }
                }
            }
        }

        // 6B. 30-Day Sleep, Energy & Waste of Time Combined Trend Chart
        item {
            val context = LocalContext.current
            val days30 = remember(today) { (0..29).map { today.minusDays((29 - it).toLong()) } }
            val startIso = days30.first().toString()
            val endIso = days30.last().toString()
            var sleepDbMap by remember(startIso, endIso) { mutableStateOf<Map<String, Double>>(emptyMap()) }
            var wasteDbMap by remember(startIso, endIso) { mutableStateOf<Map<String, Double>>(emptyMap()) }

            LaunchedEffect(startIso, endIso) {
                val (sMap, wMap) = withContext(Dispatchers.IO) {
                    val repo = DailyEssentialsRepository(context)
                    repo.getSleepHoursMap(startIso, endIso) to repo.getWasteHoursMap(startIso, endIso)
                }
                sleepDbMap = sMap
                wasteDbMap = wMap
            }

            val sleepVals: List<Float?> = days30.map { d ->
                val k = d.toString()
                val v = sleepDbMap[k] ?: data.checkins[k]?.sleep
                v?.toFloat()
            }
            val energyVals: List<Float?> = days30.map { d ->
                val k = d.toString()
                val v = data.checkins[k]?.energy ?: data.recovery.dailyLogs[k]?.energy
                v?.toFloat()
            }
            val wasteVals: List<Float?> = days30.map { d ->
                val k = d.toString()
                wasteDbMap[k]?.toFloat()
            }

            val maxHours = maxOf(
                8f,
                kotlin.math.ceil(
                    maxOf(
                        sleepVals.filterNotNull().maxOrNull() ?: 0f,
                        wasteVals.filterNotNull().maxOrNull() ?: 0f
                    ).toDouble()
                ).toFloat()
            ).toInt()
            val midHours = (maxHours + 1) / 2
            val xFmt = remember(locale) { DateTimeFormatter.ofPattern("d MMM", locale) }

            val sleepColor = Color(0xFF38BDF8)
            val energyColor = SrGreen
            val wasteColor = SrAmber

            val avgSleep = sleepVals.filterNotNull().let { if (it.isEmpty()) null else it.average() }
            val avgEnergy = energyVals.filterNotNull().let { if (it.isEmpty()) null else it.average() }
            val avgWaste = wasteVals.filterNotNull().let { if (it.isEmpty()) null else it.average() }

            SrCardBox {
                Text(
                    text = "${t(lang, "Sleep, Energy & Waste trend", "ঘুম, শক্তি ও সময় নষ্টের ধারা")}  ${t(lang, "last 30 days", "শেষ ৩০ দিন")}",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("● ${t(lang, "Sleep (h)", "ঘুম (ঘণ্টা)")}", color = sleepColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text("● ${t(lang, "Energy (1–5)", "শক্তি (১–৫)")}", color = energyColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text("● ${t(lang, "Waste (h)", "নষ্ট (ঘণ্টা)")}", color = wasteColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(t(lang, "Avg Sleep", "গড় ঘুম"), avgSleep?.let { "%.1fh".format(it) } ?: "–", sleepColor),
                        Triple(t(lang, "Avg Energy", "গড় শক্তি"), avgEnergy?.let { "%.1f/5".format(it) } ?: "–", energyColor),
                        Triple(t(lang, "Avg Waste", "গড় নষ্ট"), avgWaste?.let { "%.1fh".format(it) } ?: "–", wasteColor)
                    ).forEach { (lbl, valStr, c) ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(SrTile).padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Text(lbl, color = SrMute, fontSize = 11.sp)
                            Text(valStr, color = c, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().height(124.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.width(28.dp).fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${maxHours}h", color = SrMute, fontSize = 10.5.sp)
                        Text("${midHours}h", color = SrMute, fontSize = 10.5.sp)
                        Text("0h", color = SrMute, fontSize = 10.5.sp)
                    }
                    Canvas(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        val padY = 8f
                        val usableH = size.height - padY * 2
                        listOf(padY, padY + usableH * (1f - midHours.toFloat() / maxHours), size.height - padY).forEach { gy ->
                            drawLine(color = SrLine, start = Offset(0f, gy), end = Offset(size.width, gy), strokeWidth = 1.5f)
                        }
                        val stepX = size.width / 29f

                        fun drawSeries(values: List<Float?>, maxScale: Float, color: Color) {
                            val path = Path()
                            var started = false
                            values.forEachIndexed { i, v ->
                                if (v != null) {
                                    val x = i * stepX
                                    val clamped = (v / maxScale).coerceIn(0f, 1f)
                                    val y = size.height - padY - clamped * usableH
                                    if (!started) {
                                        path.moveTo(x, y)
                                        started = true
                                    } else {
                                        path.lineTo(x, y)
                                    }
                                }
                            }
                            if (started) {
                                drawPath(path, color = color, style = Stroke(width = 3.5f, join = StrokeJoin.Round))
                                values.forEachIndexed { i, v ->
                                    if (v != null) {
                                        val x = i * stepX
                                        val clamped = (v / maxScale).coerceIn(0f, 1f)
                                        val y = size.height - padY - clamped * usableH
                                        drawCircle(color = color, radius = 4.5f, center = Offset(x, y))
                                    }
                                }
                            }
                        }

                        drawSeries(sleepVals, maxHours.toFloat(), sleepColor)
                        drawSeries(energyVals, 5f, energyColor)
                        drawSeries(wasteVals, maxHours.toFloat(), wasteColor)
                    }
                    Column(
                        modifier = Modifier.width(18.dp).fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End
                    ) {
                        Text("5", color = energyColor, fontSize = 10.5.sp)
                        Text("3", color = energyColor, fontSize = 10.5.sp)
                        Text("0", color = energyColor, fontSize = 10.5.sp)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 28.dp, end = 18.dp, top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(days30.first().format(xFmt), color = SrMute, fontSize = 11.sp)
                    Text(days30[15].format(xFmt), color = SrMute, fontSize = 11.sp)
                    Text(days30.last().format(xFmt), color = SrMute, fontSize = 11.sp)
                }
            }
        }

        // 7. 6-Month Heatmap
        item {
            SrCardBox {
                Text(t(lang, "Last 6 months", "শেষ ৬ মাস"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(bottom = 10.dp))
                val startDow = StreakAnalysis.jsDayOfWeek(today)
                val startDate = today.minusDays((startDow + 25 * 7).toLong())
                val weeks = (0..25).toList()
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    weeks.forEach { w ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            (0..6).forEach { r ->
                                val d = startDate.plusDays((w * 7 + r).toLong())
                                val v = if (!d.isAfter(today)) data.days[d.toString()] else null
                                Box(
                                    Modifier.size(11.dp).clip(RoundedCornerShape(2.dp)).background(
                                        when (v) { "c" -> SrGreen; "x" -> SrRed; else -> SrTile }
                                    )
                                )
                            }
                        }
                    }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("■ ${t(lang, "Clean", "ক্লিন")}", color = SrGreen, fontSize = 12.sp)
                    Text("■ ${t(lang, "Relapse", "রিল্যাপ্স")}", color = SrRed, fontSize = 12.sp)
                    Text("■ ${t(lang, "No entry", "খালি")}", color = SrMute, fontSize = 12.sp)
                }
            }
        }

        // 8. Clean rate by month & weekday + Milestones
        item {
            val todayStr = today.toString()
            val entries = data.days.entries.filter { it.key <= todayStr }
            val curYm = YearMonth.from(today)

            SrCardBox {
                Text(t(lang, "Clean rate by month", "মাস অনুযায়ী ক্লিন"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                (5 downTo 0).forEach { offset ->
                    val ym = curYm.minusMonths(offset.toLong())
                    val prefix = ym.toString()
                    val mEntries = entries.filter { it.key.startsWith(prefix) }
                    SrBarRow(ym.month.getDisplayName(TextStyle.SHORT, locale), mEntries.count { it.value == "c" }, mEntries.size)
                }
            }
        }

        item {
            val todayStr = today.toString()
            val entries = data.days.entries.filter { it.key <= todayStr }
            val wds = if (lang == "bn") listOf("রবি", "সোম", "মঙ্গল", "বুধ", "বৃহঃ", "শুক্র", "শনি") else listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
            SrCardBox {
                Text(t(lang, "Clean rate by weekday", "বার অনুযায়ী ক্লিন"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                wds.forEachIndexed { idx, name ->
                    val wEntries = entries.filter { StreakAnalysis.parseDate(it.key)?.let { d -> StreakAnalysis.jsDayOfWeek(d) == idx } == true }
                    SrBarRow(name, wEntries.count { it.value == "c" }, wEntries.size)
                }
            }
        }

        item {
            val best = remember(data.days, today) { StreakAnalysis.runs(data.days, today).best }
            SrCardBox {
                Text("${t(lang, "Milestones", "অর্জন")} (${t(lang, "days", "দিন")})", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(bottom = 10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(3, 7, 14, 30, 90, 365).forEach { m ->
                        val on = best >= m
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (on) SrGreen.copy(alpha = 0.1f) else Color.Transparent)
                                .border(1.dp, if (on) SrGreen else SrLine, RoundedCornerShape(10.dp))
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("$m", color = if (on) SrGreen else SrMute, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        }
                    }
                }
            }
        }
    }
}


private enum class CandleFilter { ALL, RELAPSED, HANDLED }

private data class CandleEvent(val minutesOfDay: Int?, val timeLabel: String, val isFail: Boolean, val intensity: Int?)

private data class RelapseDayCandle(
    val date: LocalDate,
    val isoDate: String,
    val isRelapsed: Boolean,
    val streakDay: Int?,
    val resistCount: Int,
    val failCount: Int,
    val events: List<CandleEvent>,
    val lowMin: Int?,
    val highMin: Int?,
    val openMin: Int?,
    val closeMin: Int?
)

private fun parseMinutesOfDay(timeRaw: String, fallbackHour: Int? = null): Int? {
    val match = Regex("""^(\d{1,2}):(\d{2})""").find(timeRaw.trim())
    if (match != null) {
        val h = match.groupValues[1].toIntOrNull() ?: return null
        val m = match.groupValues[2].toIntOrNull() ?: return null
        if (h in 0..23 && m in 0..59) return h * 60 + m
    }
    // A mistyped time such as "06:4p" still gives the hour
    val hour = Regex("""^(\d{1,2}):""").find(timeRaw.trim())?.groupValues?.get(1)?.toIntOrNull() ?: fallbackHour
    return hour?.takeIf { it in 0..23 }?.let { it * 60 }
}

private fun formatMinutesLabel(min: Int): String =
    "%02d:%02d".format((min / 60).coerceIn(0, 23), (min % 60).coerceIn(0, 59))

private fun buildRelapseDayCandles(data: AppData): Pair<List<RelapseDayCandle>, Int> {
    val streakDays = mutableMapOf<String, Int>()
    var run = 0
    var best = 0
    data.days.toSortedMap().forEach { (iso, status) ->
        if (status == "c") {
            run++
            streakDays[iso] = run
            best = maxOf(best, run)
        } else {
            streakDays[iso] = run + 1
            run = 0
        }
    }
    val relapsedIsoDates = linkedSetOf<String>()
    data.days.forEach { (iso, status) -> if (status == "x") relapsedIsoDates.add(iso) }
    data.log.forEach { relapsedIsoDates.add(it.date) }
    data.highrisk.forEach { relapsedIsoDates.add(it.date) }

    val logsByDate = data.log.groupBy { it.date }
    val hrByDate = data.highrisk.groupBy { it.date }

    val result = relapsedIsoDates.mapNotNull { iso ->
        val date = try { LocalDate.parse(iso) } catch (_: Exception) { return@mapNotNull null }
        val events = mutableListOf<CandleEvent>()
        var resist = 0
        var fail = 0

        fun addEvent(min: Int?, isFail: Boolean, intensity: Int?) {
            if (isFail) fail++ else resist++
            events.add(CandleEvent(min, min?.let { formatMinutesLabel(it) } ?: "—", isFail, intensity))
        }
        logsByDate[iso].orEmpty().forEach { addEvent(parseMinutesOfDay(it.time), it.type == "fall", it.intensity) }
        hrByDate[iso].orEmpty().forEach { addEvent(parseMinutesOfDay(it.time, it.hour), it.outcome == "happened", it.urge) }
        val relapsed = fail > 0 || data.days[iso] == "x"
        if (!relapsed && resist == 0) return@mapNotNull null

        val sorted = events.sortedWith(compareBy<CandleEvent> { it.minutesOfDay ?: 1441 }.thenBy { if (it.isFail) 1 else 0 })
        val timed = sorted.mapNotNull { it.minutesOfDay }
        val low = timed.minOrNull()
        val high = timed.maxOrNull()
        val open = if (relapsed) sorted.firstOrNull { !it.isFail && it.minutesOfDay != null }?.minutesOfDay ?: low else low
        val close = if (relapsed) sorted.lastOrNull { it.isFail && it.minutesOfDay != null }?.minutesOfDay ?: high else high

        RelapseDayCandle(date, iso, relapsed, streakDays[iso], resist, if (relapsed) maxOf(fail, 1) else 0, sorted, low, high, open, close)
    }.sortedBy { it.date }
    return result to best
}

@Composable
private fun RelapsedDaysCandlestickCard(data: AppData, lang: String, locale: Locale) {
    val (allCandles, best) = remember(data.days, data.log, data.highrisk) { buildRelapseDayCandles(data) }
    var filter by remember { mutableStateOf(CandleFilter.ALL) }
    val candles = remember(allCandles, filter) {
        allCandles.filter { filter == CandleFilter.ALL || it.isRelapsed == (filter == CandleFilter.RELAPSED) }
    }
    var selectedIso by remember(candles) { mutableStateOf(candles.lastOrNull()?.isoDate) }
    val selected = candles.firstOrNull { it.isoDate == selectedIso } ?: candles.lastOrNull()
    val dateFmt = remember(locale) { DateTimeFormatter.ofPattern("d MMM", locale) }

    SrCardBox {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(t(lang, "Candlestick trend", "ক্যান্ডেলস্টিক ট্রেন্ড"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            if (best > 0) SrPill("${t(lang, "Best", "সেরা")}: ${best}d", SrGreen)
        }
        Text(
            t(lang, "Green = handled-only day · Red = relapsed day · Time axis 00:00–24:00",
                "সবুজ = শুধু সামলানো দিন · লাল = রিল্যাপ্স দিন · সময় 00:00–24:00"),
            color = SrMute, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
        )

        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple(CandleFilter.ALL, t(lang, "All", "সব"), SrText),
                Triple(CandleFilter.RELAPSED, t(lang, "Relapsed", "রিল্যাপ্স"), SrRed),
                Triple(CandleFilter.HANDLED, t(lang, "Handled", "সামলানো"), SrGreen)
            ).forEach { (f, label, accent) ->
                Box(Modifier.clickable { filter = f }.padding(vertical = 6.dp)) {
                    SrPill(label, if (filter == f) accent else SrMute)
                }
            }
        }

        if (candles.isEmpty()) {
            Text(t(lang, "No matching days recorded yet.", "এখনো কোনো মিল থাকা দিন নেই।"), color = SrMute, fontSize = 12.5.sp)
        } else {
            val chartHeight = 164.dp
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                // Y-axis labels, aligned with the canvas
                Column(
                    modifier = Modifier.padding(top = 4.dp, end = 6.dp).height(chartHeight - 18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    listOf("24:00", "18:00", "12:00", "06:00", "00:00").forEach { Text(it, color = SrMute, fontSize = 10.sp) }
                }
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    candles.forEach { candle ->
                        val isSelected = candle.isoDate == selected?.isoDate
                        val candleColor = if (candle.isRelapsed) SrRed else SrGreen
                        Column(
                            modifier = Modifier
                                .width(54.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) SrTile else Color.Transparent)
                                .border(
                                    width = if (isSelected) 1.dp else 0.dp,
                                    color = if (isSelected) candleColor.copy(alpha = 0.5f) else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { selectedIso = candle.isoDate }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Canvas(modifier = Modifier.width(36.dp).height(chartHeight - 18.dp)) {
                                val w = size.width
                                val h = size.height
                                val cx = w / 2f
                                listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
                                    drawLine(SrLine.copy(alpha = 0.55f), Offset(0f, h * frac), Offset(w, h * frac), strokeWidth = 1f)
                                }
                                fun minToY(min: Int): Float = h - (min.coerceIn(0, 1440) / 1440f) * h

                                val low = candle.lowMin
                                val high = candle.highMin
                                if (low != null && high != null) {
                                    drawLine(candleColor.copy(alpha = 0.75f), Offset(cx, minToY(high)), Offset(cx, minToY(low)), strokeWidth = 3f)
                                    val o = candle.openMin ?: low
                                    val c = candle.closeMin ?: high
                                    val bodyTop = minOf(minToY(o), minToY(c))
                                    val bodyH = maxOf(10f, maxOf(minToY(o), minToY(c)) - bodyTop)
                                    drawRoundRect(
                                        color = candleColor.copy(alpha = 0.85f),
                                        topLeft = Offset(cx - 8f, bodyTop),
                                        size = Size(16f, bodyH),
                                        cornerRadius = CornerRadius(4f, 4f)
                                    )
                                    candle.events.forEach { ev ->
                                        val m = ev.minutesOfDay ?: return@forEach
                                        drawCircle(
                                            color = if (ev.isFail) SrRed else SrGreen,
                                            radius = if (ev.isFail) 5.5f else 4.5f,
                                            center = Offset(cx, minToY(m))
                                        )
                                    }
                                } else {
                                    drawRoundRect(
                                        color = candleColor.copy(alpha = 0.45f),
                                        topLeft = Offset(cx - 7f, h - 14f),
                                        size = Size(14f, 12f),
                                        cornerRadius = CornerRadius(3f, 3f)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                candle.date.format(dateFmt),
                                color = if (isSelected) SrText else SrMute,
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("● ${t(lang, "Resist", "সামলেছি")}", color = SrGreen, fontSize = 11.5.sp)
                Text("● ${t(lang, "Fail", "রিল্যাপ্স")}", color = SrRed, fontSize = 11.5.sp)
                Text("│ ${t(lang, "Time window", "সময়ের বিস্তার")}", color = SrMute, fontSize = 11.5.sp)
            }

            if (selected != null) {
                HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SrTile).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(selected.date.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale)), fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = SrText)
                        Text("${selected.resistCount} ${t(lang, "resist", "সামলানো")} · ${selected.failCount} ${t(lang, "fail", "রিল্যাপ্স")}", fontSize = 12.sp, color = SrMute)
                    }
                    val windowLabel = if (selected.lowMin != null && selected.highMin != null) {
                        "${formatMinutesLabel(selected.lowMin)} → ${formatMinutesLabel(selected.highMin)}"
                    } else {
                        t(lang, "No exact timestamps logged", "নির্দিষ্ট সময় লগ করা হয়নি")
                    }
                    Text("${t(lang, "Window:", "সময়ের পরিসর:")} $windowLabel", color = SrMute, fontSize = 12.sp)
                    selected.streakDay?.let { d ->
                        val risky = best >= 3 && d >= best - 1
                        val suffix = if (risky) " · ${t(lang, "Best-streak risk zone", "সেরা স্ট্রিক ঝুঁকি জোন")}" else ""
                        Text("${t(lang, "Streak day", "স্ট্রিক দিন")}: $d$suffix", color = if (risky) SrRed else SrMute, fontSize = 11.5.sp)
                    }
                    if (selected.events.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            selected.events.forEach { ev ->
                                val chipColor = if (ev.isFail) SrRed else SrGreen
                                Text(
                                    "${ev.timeLabel} ${if (ev.isFail) t(lang, "Fail", "ফেইল") else t(lang, "Resist", "সামলানো")}${ev.intensity?.let { " (I$it)" } ?: ""}",
                                    color = chipColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(chipColor.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
