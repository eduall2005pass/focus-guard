package com.focusguard.essentials.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.R
import com.focusguard.essentials.data.model.*
import com.focusguard.essentials.data.repository.DailyEssentialsRepository
import com.focusguard.essentials.ui.components.MonthlyActivityCalendar
import com.focusguard.essentials.ui.components.MonthlyEventOverviewCard
import com.focusguard.essentials.ui.components.QazaBalanceDialog
import com.focusguard.essentials.ui.components.formatMinutesCompact
import com.focusguard.essentials.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

@Composable
fun MonthlyReportScreen(
    repository: DailyEssentialsRepository,
    selectedYearMonth: String,
    onYearMonthChanged: (String) -> Unit,
    onNavigateToToday: () -> Unit,
    onSelectDay: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val currentSelectedYearMonth by rememberUpdatedState(selectedYearMonth)

    var reportData by remember { mutableStateOf<MonthlyReportData?>(null) }
    var qazaSettings by remember { mutableStateOf(QazaSettings()) }
    var showQazaDialog by remember { mutableStateOf(false) }

    var today by remember { mutableStateOf(LocalDate.now()) }
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = LocalDate.now()
                if (now != today) {
                    today = now
                }
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(today) {
        val now = LocalDateTime.now()
        val nextMidnight = today.plusDays(1).atStartOfDay().plusSeconds(1)
        val delayMs = Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1000L)
        delay(delayMs)
        today = LocalDate.now()
    }

    val parsedYm = remember(selectedYearMonth, today) {
        try {
            YearMonth.parse(selectedYearMonth)
        } catch (e: Exception) {
            YearMonth.from(today)
        }
    }
    val safeYearMonth = remember(parsedYm) { parsedYm.toString() }
    val currentSafeYearMonth by rememberUpdatedState(safeYearMonth)

    suspend fun fetchMonthData(ym: String) {
        val data = repository.getMonthlyReport(ym)
        val settings = repository.getQazaSettings()
        if (currentSafeYearMonth == ym || currentSelectedYearMonth == ym) {
            reportData = data
            qazaSettings = settings
        }
    }

    LaunchedEffect(safeYearMonth, today, resumeTick) {
        fetchMonthData(safeYearMonth)
    }

    val monthNameText = remember(parsedYm) {
        val formatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
        parsedYm.format(formatter)
    }

    val isCurrentMonth = remember(parsedYm, today) {
        parsedYm == YearMonth.from(today)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(WarmIvoryBackground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ========================================================
        // TOP SWITCHER: [ Today ] [ Monthly Report (Active) ]
        // ========================================================
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .height(46.dp)
                .clip(RoundedCornerShape(23.dp))
                .background(WarmIvorySubtle)
                .padding(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Today Tab (Inactive)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onNavigateToToday() },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = "Today",
                            tint = MutedSlateText,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Today",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = MutedSlateText
                        )
                    }
                }

                // Monthly Report Tab (Active)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .background(DeepEmerald),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_chart_bars),
                            contentDescription = "Monthly Report",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Monthly Report",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // ========================================================
        // MONTH NAVIGATION BAR: < [ MMMM yyyy ] > [ Today ]
        // ========================================================
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(WarmIvorySurface)
                .border(1.dp, WarmCardBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = {
                    val prev = parsedYm.minusMonths(1).toString()
                    onYearMonthChanged(prev)
                },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ChevronLeft,
                    contentDescription = "Previous Month",
                    tint = DarkForestText
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = monthNameText,
                    fontFamily = IslamicSerifFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = DarkForestText
                )
                Text(
                    text = "Summary & Trends",
                    fontFamily = IslamicSansFont,
                    fontSize = 11.sp,
                    color = MutedSlateText
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!isCurrentMonth) {
                    IconButton(
                        onClick = {
                            val curr = YearMonth.now().toString()
                            onYearMonthChanged(curr)
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Today,
                            contentDescription = "Current Month",
                            tint = DeepEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                IconButton(
                    onClick = {
                        val next = parsedYm.plusMonths(1).toString()
                        onYearMonthChanged(next)
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "Next Month",
                        tint = DarkForestText
                    )
                }
            }
        }

        reportData?.let { data ->
            // ========================================================
            // 1. MONTHLY OVERVIEW
            // ========================================================
            val currentYm = YearMonth.from(today)
            val elapsedDays = when {
                parsedYm.isBefore(currentYm) -> data.daysInMonth
                parsedYm == currentYm -> today.dayOfMonth.coerceIn(1, data.daysInMonth)
                else -> 0
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(WarmIvorySurface)
                    .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Monthly Overview",
                            fontFamily = IslamicSerifFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = SageGreen
                        )
                        if (elapsedDays > 0) {
                            Text(
                                text = "$elapsedDays/${data.daysInMonth} days",
                                fontFamily = IslamicSansFont,
                                fontSize = 12.sp,
                                color = SageGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // 2x4 Metric Grid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricPill(
                            title = "Salah Completed",
                            value = "${data.totalSalahCompleted} / ${data.totalSalahPossible}",
                            subtitle = if (data.totalSalahPossible > 0) "${((data.totalSalahCompleted.toFloat() / data.totalSalahPossible) * 100f).toInt().coerceIn(0, 100)}%" else "0%",
                            avgText = "${formatDailyAvg(data.totalSalahCompleted, elapsedDays)} avg / day",
                            modifier = Modifier.weight(1f)
                        )
                        MetricPill(
                            title = "Book Reading",
                            value = "${data.totalReadingPages} pgs",
                            subtitle = "${data.bookSummaries.size} books active",
                            avgText = "${formatDailyAvg(data.totalReadingPages, elapsedDays)} pgs / day",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricPill(
                            title = "Quran Tilawat",
                            value = "${data.quranStudyAyahs} ayahs",
                            subtitle = "this month",
                            avgText = "${formatDailyAvg(data.quranStudyAyahs, elapsedDays)} ayahs / day",
                            modifier = Modifier.weight(1f)
                        )
                        MetricPill(
                            title = "Quran Memorize",
                            value = "${data.quranMemoAyahs} ayahs",
                            subtitle = "this month",
                            avgText = "${formatDailyAvg(data.quranMemoAyahs, elapsedDays)} ayahs / day",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricPill(
                            title = "Hadith Read",
                            value = "${data.hadithStudyCount}",
                            subtitle = "hadiths read",
                            avgText = "${formatDailyAvg(data.hadithStudyCount, elapsedDays)} avg / day",
                            modifier = Modifier.weight(1f)
                        )
                        MetricPill(
                            title = "Hadith Memorize",
                            value = "${data.hadithMemoCount}",
                            subtitle = "hadiths memorized",
                            avgText = "${formatDailyAvg(data.hadithMemoCount, elapsedDays)} avg / day",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricPill(
                            title = "Tafsir Pages",
                            value = "${data.quranStudyPages} pgs",
                            subtitle = "this month",
                            avgText = "${formatDailyAvg(data.quranStudyPages, elapsedDays)} pgs / day",
                            modifier = Modifier.weight(1f)
                        )
                        MetricPill(
                            title = "Tafsir Ayahs",
                            value = "${data.quranMemoPages} ayahs",
                            subtitle = "this month",
                            avgText = "${formatDailyAvg(data.quranMemoPages, elapsedDays)} ayahs / day",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // ========================================================
            // 2. SALAH CONSISTENCY
            // ========================================================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(WarmIvorySurface)
                    .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Salah Consistency",
                        fontFamily = IslamicSerifFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = DeepEmerald
                    )

                    data.salahConsistency.forEach { stat ->
                        val safePct = if (stat.percentage.isFinite()) stat.percentage.coerceIn(0f, 100f) else 0f
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stat.type.displayName,
                                    fontFamily = IslamicSansFont,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = DarkForestText
                                )
                                Text(
                                    text = "${stat.completedDays} / ${stat.totalDays} days (${safePct.toInt()}%)",
                                    fontFamily = IslamicSansFont,
                                    fontSize = 11.5.sp,
                                    color = MutedSlateText
                                )
                            }

                            LinearProgressIndicator(
                                progress = { (safePct / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = DeepEmerald,
                                trackColor = InputPillBackground
                            )
                        }
                    }
                }
            }

            // ========================================================
            // 3. READING HISTORY
            // ========================================================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(WarmIvorySurface)
                    .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Reading History",
                            fontFamily = IslamicSerifFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = Color(0xFF60A5FA)
                        )
                        Text(
                            text = "Total: ${data.totalReadingPages} pgs",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = DeepEmerald
                        )
                    }

                    if (data.bookSummaries.isEmpty()) {
                        Text(
                            text = "No book reading recorded in this month yet.",
                            fontFamily = IslamicSansFont,
                            fontSize = 12.sp,
                            color = MutedSlateText,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    } else {
                        data.bookSummaries.forEach { book ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(WarmIvorySubtle)
                                    .border(1.dp, WarmCardBorder, RoundedCornerShape(12.dp))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = book.bookTitle,
                                        fontFamily = IslamicSansFont,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        color = DarkForestText
                                    )
                                    Text(
                                        text = "Lifetime total: ${book.lifetimePages} pages",
                                        fontFamily = IslamicSansFont,
                                        fontSize = 11.sp,
                                        color = MutedSlateText
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SageGreenLight)
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "+${book.pagesThisMonth} pgs",
                                        fontFamily = IslamicSansFont,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        color = DeepEmerald
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ========================================================
            // 4. QAZA SALAH SUMMARY & CARRY FORWARD
            // ========================================================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(WarmIvorySurface)
                    .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Qaza Salah Summary",
                                fontFamily = IslamicSerifFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = MutedGold
                            )
                            Text(
                                text = "Remaining = Prior + Added - Completed",
                                fontFamily = IslamicSansFont,
                                fontSize = 11.sp,
                                color = MutedSlateText
                            )
                        }

                        TextButton(onClick = { showQazaDialog = true }) {
                            Text("Adjust", color = DeepEmerald, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Table
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(WarmIvorySubtle)
                            .border(1.dp, WarmCardBorder, RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Prayer",
                                modifier = Modifier.weight(1.25f).padding(end = 4.dp),
                                textAlign = TextAlign.Start,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = MutedSlateText
                            )
                            Text(
                                text = "Prior",
                                modifier = Modifier.weight(0.9f),
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = MutedSlateText
                            )
                            Text(
                                text = "Added",
                                modifier = Modifier.weight(0.85f),
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = MutedSlateText
                            )
                            Text(
                                text = "Done",
                                modifier = Modifier.weight(0.85f),
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = MutedSlateText
                            )
                            Text(
                                text = "Remaining",
                                modifier = Modifier.weight(1.1f),
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = DeepEmerald
                            )
                        }
                        HorizontalDivider(color = WarmDivider)

                        data.qazaSummary.prayers.forEach { (type, stat) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = type.displayName,
                                    modifier = Modifier.weight(1.25f).padding(end = 4.dp),
                                    textAlign = TextAlign.Start,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontFamily = IslamicSansFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 12.sp,
                                    color = DarkForestText
                                )
                                Text(
                                    text = "${stat.priorOutstanding}",
                                    modifier = Modifier.weight(0.9f),
                                    textAlign = TextAlign.End,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontFamily = IslamicSansFont,
                                    fontSize = 12.sp,
                                    color = DarkCharcoalText
                                )
                                Text(
                                    text = "+${stat.addedThisMonth}",
                                    modifier = Modifier.weight(0.85f),
                                    textAlign = TextAlign.End,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontFamily = IslamicSansFont,
                                    fontSize = 12.sp,
                                    color = MutedSlateText
                                )
                                Text(
                                    text = "-${stat.completedThisMonth}",
                                    modifier = Modifier.weight(0.85f),
                                    textAlign = TextAlign.End,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontFamily = IslamicSansFont,
                                    fontSize = 12.sp,
                                    color = AccentGreenHeart
                                )
                                Text(
                                    text = "${stat.remaining}",
                                    modifier = Modifier.weight(1.1f),
                                    textAlign = TextAlign.End,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontFamily = IslamicSansFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = DeepEmerald
                                )
                            }
                        }

                        HorizontalDivider(color = WarmDivider)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Total Outstanding",
                                modifier = Modifier.weight(3.0f).padding(end = 4.dp),
                                textAlign = TextAlign.Start,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = DarkForestText
                            )
                            Text(
                                text = "-${data.qazaSummary.totalCompletedThisMonth}",
                                modifier = Modifier.weight(0.85f),
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = AccentGreenHeart
                            )
                            Text(
                                text = "${data.qazaSummary.totalRemaining}",
                                modifier = Modifier.weight(1.1f),
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = DeepEmerald
                            )
                        }
                    }
                }
            }

            // ========================================================
            // 5. MONTHLY ACTIVITY CALENDAR (Heatmap)
            // ========================================================
            MonthlyActivityCalendar(
                yearMonth = safeYearMonth,
                activityIntensityMap = data.dailyActivityIntensity,
                selectedDate = "",
                onSelectDate = { tappedDate ->
                    onSelectDay(tappedDate)
                }
            )

            // ========================================================
            // 5B. MONTHLY SLEEP OVERVIEW
            // ========================================================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(WarmIvorySurface)
                    .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
                    .padding(14.dp)
            ) {
                val totalSleep = data.totalNightSleepMinutes + data.totalPowerNapMinutes
                val avgSleepPerDay = if (data.sleepLoggedDays > 0) totalSleep / data.sleepLoggedDays else 0
                val avgNightPerDay = if (data.sleepLoggedDays > 0) data.totalNightSleepMinutes / data.sleepLoggedDays else 0
                val avgNapPerDay = if (data.sleepLoggedDays > 0) data.totalPowerNapMinutes / data.sleepLoggedDays else 0
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Sleep Overview",
                            fontFamily = IslamicSerifFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = SageGreen
                        )
                        Text(
                            text = "${data.sleepLoggedDays}/${data.daysInMonth} days logged",
                            fontFamily = IslamicSansFont,
                            fontSize = 12.sp,
                            color = DeepEmerald,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AvgMetricPill(
                            title = "Night Sleep",
                            average = formatMinutesCompact(avgNightPerDay),
                            total = formatMinutesCompact(data.totalNightSleepMinutes),
                            accent = DeepEmerald,
                            modifier = Modifier.weight(1f)
                        )
                        AvgMetricPill(
                            title = "Power Nap",
                            average = formatMinutesCompact(avgNapPerDay),
                            total = formatMinutesCompact(data.totalPowerNapMinutes),
                            accent = DeepEmerald,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    AvgMetricPill(
                        title = "Total Sleep (Night + Nap)",
                        average = formatMinutesCompact(avgSleepPerDay),
                        total = formatMinutesCompact(totalSleep),
                        accent = DeepEmerald,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // ========================================================
            // 5C. MONTHLY WASTE OF TIME OVERVIEW
            // ========================================================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(WarmIvorySurface)
                    .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
                    .padding(14.dp)
            ) {
                val totalWaste = data.totalScreenTimeMinutes + data.totalOthersWasteMinutes
                val avgWastePerDay = if (data.wasteLoggedDays > 0) totalWaste / data.wasteLoggedDays else 0
                val avgScreenPerDay = if (data.wasteLoggedDays > 0) data.totalScreenTimeMinutes / data.wasteLoggedDays else 0
                val avgOthersPerDay = if (data.wasteLoggedDays > 0) data.totalOthersWasteMinutes / data.wasteLoggedDays else 0
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Waste of Time Overview",
                            fontFamily = IslamicSerifFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MutedGold
                        )
                        Text(
                            text = "${data.wasteLoggedDays}/${data.daysInMonth} days logged",
                            fontFamily = IslamicSansFont,
                            fontSize = 12.sp,
                            color = MutedGold,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AvgMetricPill(
                            title = "Screen Time",
                            average = formatMinutesCompact(avgScreenPerDay),
                            total = formatMinutesCompact(data.totalScreenTimeMinutes),
                            accent = MutedGold,
                            modifier = Modifier.weight(1f)
                        )
                        AvgMetricPill(
                            title = "Others",
                            average = formatMinutesCompact(avgOthersPerDay),
                            total = formatMinutesCompact(data.totalOthersWasteMinutes),
                            accent = MutedGold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    AvgMetricPill(
                        title = "Total Time Wasted",
                        average = formatMinutesCompact(avgWastePerDay),
                        total = formatMinutesCompact(totalWaste),
                        accent = MutedGold,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // ========================================================
            // 6. MONTHLY EVENT OVERVIEW
            // ========================================================
            MonthlyEventOverviewCard(
                repository = repository,
                yearMonth = safeYearMonth
            )

            // ========================================================
            // 7. STREAK REPORT
            // ========================================================
            MonthlyStreakReportCard(
                parsedYm = parsedYm,
                selectedYearMonth = safeYearMonth,
                today = today,
                refreshKey = resumeTick
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showQazaDialog) {
        QazaBalanceDialog(
            settings = qazaSettings,
            monthlySummary = reportData?.qazaSummary,
            onSaveSettings = { updated ->
                val targetYm = safeYearMonth
                coroutineScope.launch {
                    repository.saveQazaSettings(updated)
                    fetchMonthData(targetYm)
                }
            },
            onDismiss = { showQazaDialog = false }
        )
    }
}

/**
 * Pill that leads with the per-day average (large) and shows the month total underneath (small).
 */
@Composable
private fun AvgMetricPill(
    title: String,
    average: String,
    total: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(WarmIvorySubtle)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        Text(
            text = title,
            fontFamily = IslamicSansFont,
            fontSize = 11.sp,
            color = MutedSlateText
        )
        Spacer(modifier = Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = average,
                fontFamily = IslamicSansFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 22.sp,
                color = DarkForestText
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = "avg / day",
                fontFamily = IslamicSansFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                color = accent,
                modifier = Modifier.padding(bottom = 3.dp)
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "total $total",
            fontFamily = IslamicSansFont,
            fontSize = 11.sp,
            color = SubtleGrayText
        )
    }
}

private fun formatDailyAvg(total: Int, days: Int): String {
    if (days <= 0 || total <= 0) return "0"
    val avg = total.toFloat() / days
    return String.format(Locale.US, "%.1f", avg).removeSuffix(".0")
}

@Composable
private fun MetricPill(
    title: String,
    value: String,
    subtitle: String,
    avgText: String? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(WarmIvorySubtle)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        Text(
            text = title,
            fontFamily = IslamicSansFont,
            fontSize = 11.sp,
            color = MutedSlateText
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            fontFamily = IslamicSansFont,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = DarkForestText
        )
        Text(
            text = subtitle,
            fontFamily = IslamicSansFont,
            fontSize = 11.sp,
            color = DeepEmerald
        )
        if (avgText != null) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = avgText,
                fontFamily = IslamicSansFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                color = SageGreen
            )
        }
    }
}

@Composable
private fun MonthlyStreakReportCard(
    parsedYm: YearMonth,
    selectedYearMonth: String,
    today: LocalDate,
    refreshKey: Int
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("focus_guard_streak_prefs", Context.MODE_PRIVATE)
    }
    val startDate = remember(prefs, today, refreshKey) {
        val iso = prefs.getString("streak_start_date", null)
        if (iso != null) {
            try {
                LocalDate.parse(iso)
            } catch (_: Exception) {
                today
            }
        } else {
            today
        }
    }
    val resetDates = remember(prefs, refreshKey) {
        prefs.getStringSet("reset_dates", emptySet())?.toSet() ?: emptySet()
    }
    val originDate = remember(prefs, startDate, resetDates, today, refreshKey) {
        val originIso = prefs.getString("streak_origin_date", null)
        if (originIso != null) {
            try {
                LocalDate.parse(originIso)
            } catch (_: Exception) {
                startDate
            }
        } else {
            val candidates = mutableListOf(startDate)
            resetDates.forEach { raw ->
                try {
                    candidates.add(LocalDate.parse(raw))
                } catch (_: Exception) {
                }
            }
            candidates.minOrNull() ?: today
        }
    }
    val currentStreak = remember(startDate, today) {
        ChronoUnit.DAYS.between(startDate, today).toInt().coerceAtLeast(0)
    }
    val bestStreak = remember(prefs, currentStreak, refreshKey) {
        maxOf(prefs.getInt("best_streak", 0), currentStreak)
    }

    val firstDayOfMonth = remember(parsedYm) { parsedYm.atDay(1) }
    val lastDayOfMonth = remember(parsedYm) { parsedYm.atEndOfMonth() }
    val effectiveStart = remember(originDate, firstDayOfMonth) {
        if (originDate.isAfter(firstDayOfMonth)) originDate else firstDayOfMonth
    }
    val effectiveEnd = remember(today, lastDayOfMonth) {
        if (today.isBefore(lastDayOfMonth)) today else lastDayOfMonth
    }
    val elapsedDaysInMonth = remember(effectiveStart, effectiveEnd) {
        if (effectiveStart.isAfter(effectiveEnd)) {
            0
        } else {
            (ChronoUnit.DAYS.between(effectiveStart, effectiveEnd).toInt() + 1).coerceAtLeast(0)
        }
    }
    val crossedThisMonth = remember(selectedYearMonth, resetDates, effectiveStart, effectiveEnd) {
        if (effectiveStart.isAfter(effectiveEnd)) {
            0
        } else {
            resetDates.count { raw ->
                try {
                    val d = LocalDate.parse(raw)
                    !d.isBefore(effectiveStart) && !d.isAfter(effectiveEnd)
                } catch (_: Exception) {
                    false
                }
            }
        }
    }
    val cleanDaysInMonth = (elapsedDaysInMonth - crossedThisMonth).coerceAtLeast(0)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(WarmIvorySurface)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Streak Report",
                fontFamily = IslamicSerifFont,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = Color(0xFFFB7185)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricPill(
                    title = "Current Streak",
                    value = if (currentStreak == 1) "1 Day" else "$currentStreak Days",
                    subtitle = "active now",
                    modifier = Modifier.weight(1f)
                )
                MetricPill(
                    title = "Best Streak",
                    value = if (bestStreak == 1) "1 Day" else "$bestStreak Days",
                    subtitle = "all-time record",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricPill(
                    title = "Clean Days",
                    value = "$cleanDaysInMonth / $elapsedDaysInMonth",
                    subtitle = "this month",
                    modifier = Modifier.weight(1f)
                )
                MetricPill(
                    title = "Crossed (✕)",
                    value = "$crossedThisMonth",
                    subtitle = if (crossedThisMonth == 1) "reset day" else "reset days",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
