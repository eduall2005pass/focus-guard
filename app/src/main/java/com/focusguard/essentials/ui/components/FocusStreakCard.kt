package com.focusguard.essentials.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.focusguard.essentials.ui.theme.*
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private const val PREFS_STREAK = "focus_guard_streak_prefs"
private const val KEY_START_DATE = "streak_start_date"
private const val KEY_BEST_STREAK = "best_streak"
private const val KEY_RESET_DATES = "reset_dates"
private const val KEY_ORIGIN_DATE = "streak_origin_date"

@Composable
fun FocusStreakCard(
    selectedDate: String,
    onOpenFullReport: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences(PREFS_STREAK, Context.MODE_PRIVATE)
    }

    var today by remember { mutableStateOf(LocalDate.now()) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = LocalDate.now()
                if (now != today) {
                    today = now
                }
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

    val todayIso = remember(today) { today.format(DateTimeFormatter.ISO_LOCAL_DATE) }

    var startDateIso by remember {
        mutableStateOf(
            prefs.getString(KEY_START_DATE, null) ?: todayIso.also {
                prefs.edit().putString(KEY_START_DATE, it).apply()
            }
        )
    }

    var bestStreak by remember {
        mutableIntStateOf(prefs.getInt(KEY_BEST_STREAK, 0))
    }

    var resetDates by remember {
        mutableStateOf(
            prefs.getStringSet(KEY_RESET_DATES, emptySet())?.toSet() ?: emptySet()
        )
    }

    val originDateIso = remember {
        prefs.getString(KEY_ORIGIN_DATE, null) ?: run {
            val candidates = mutableListOf<LocalDate>()
            prefs.getString(KEY_START_DATE, null)?.let {
                try {
                    candidates.add(LocalDate.parse(it))
                } catch (_: Exception) {
                }
            }
            prefs.getStringSet(KEY_RESET_DATES, emptySet())?.forEach {
                try {
                    candidates.add(LocalDate.parse(it))
                } catch (_: Exception) {
                }
            }
            val earliest = candidates.minOrNull() ?: today
            val iso = earliest.format(DateTimeFormatter.ISO_LOCAL_DATE)
            prefs.edit().putString(KEY_ORIGIN_DATE, iso).apply()
            iso
        }
    }

    var showConfirmReset by remember { mutableStateOf(false) }

    val startDate = remember(startDateIso, today) {
        try {
            LocalDate.parse(startDateIso)
        } catch (_: Exception) {
            today
        }
    }

    val originDate = remember(originDateIso, startDate) {
        try {
            LocalDate.parse(originDateIso)
        } catch (_: Exception) {
            startDate
        }
    }

    val currentStreak = remember(startDate, today) {
        ChronoUnit.DAYS.between(startDate, today).toInt().coerceAtLeast(0)
    }

    LaunchedEffect(currentStreak) {
        if (currentStreak > bestStreak) {
            bestStreak = currentStreak
            prefs.edit().putInt(KEY_BEST_STREAK, bestStreak).apply()
        }
    }

    val isTodayMarkedCross = resetDates.contains(todayIso)
    val mondayOfWeek = remember(today) { today.with(DayOfWeek.MONDAY) }
    val dayLetters = remember { listOf("M", "T", "W", "T", "F", "S", "S") }

    val crossBg = Color(0xFF2A1B1D)
    val crossBorder = Color(0x66F87171)
    val crossTint = Color(0xFFFCA5A5)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(WarmIvorySurface)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
            .clickable { onOpenFullReport() }
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SageGreenLight)
                        .border(1.dp, SageGreenBorder, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocalFireDepartment,
                        contentDescription = "Streak",
                        tint = EmeraldMedium,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .padding(horizontal = 10.dp)
                        .width(1.dp)
                        .height(34.dp)
                        .background(WarmDivider)
                )

                Column {
                    Text(
                        text = "Streak",
                        fontFamily = IslamicSerifFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = DarkForestText
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "$currentStreak",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp,
                            color = DarkForestText
                        )
                        Text(
                            text = if (currentStreak == 1) " Day" else " Days",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp,
                            color = MutedSlateText,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                        Text(
                            text = "  •  Best $bestStreak",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            color = MutedGold,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // Reset / Cross Button
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (isTodayMarkedCross) crossBg else WarmIvorySubtle)
                        .border(
                            width = 1.dp,
                            color = if (isTodayMarkedCross) crossBorder else WarmCardBorder,
                            shape = CircleShape
                        )
                        .clickable(enabled = !isTodayMarkedCross) {
                            showConfirmReset = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Reset",
                        tint = if (isTodayMarkedCross) crossTint else MutedSlateText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // 7-Day Weekly Strip (Mon..Sun)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                for (i in 0 until 7) {
                    val dayDate = mondayOfWeek.plusDays(i.toLong())
                    val dayIso = dayDate.format(DateTimeFormatter.ISO_LOCAL_DATE)
                    val isTodayCell = dayDate == today
                    val isFuture = dayDate.isAfter(today)
                    val isCross = resetDates.contains(dayIso)
                    val isCleanAuto = !isFuture && !isCross && !dayDate.isBefore(originDate)

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isTodayCell) SageGreenLight else WarmIvorySubtle)
                            .border(
                                width = 1.dp,
                                color = when {
                                    isCross -> crossBorder
                                    isTodayCell -> EmeraldMedium.copy(alpha = 0.65f)
                                    else -> WarmCardBorder
                                },
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable(enabled = isTodayCell && !isTodayMarkedCross) {
                                showConfirmReset = true
                            }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = dayLetters[i],
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 10.sp,
                            color = if (isTodayCell) DarkForestText else SubtleGrayText
                        )

                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isCross -> crossBg
                                        isCleanAuto -> DeepEmerald
                                        else -> Color.Transparent
                                    }
                                )
                                .border(
                                    width = 1.dp,
                                    color = when {
                                        isCross -> crossBorder
                                        isCleanAuto -> EmeraldMedium
                                        else -> CheckboxUncheckedRing
                                    },
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                isCross -> {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Cross",
                                        tint = crossTint,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                isCleanAuto -> {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Auto",
                                        tint = Color.White,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showConfirmReset) {
                AlertDialog(
                    onDismissRequest = { showConfirmReset = false },
                    title = {
                        Text(
                            text = "Confirm Reset",
                            fontFamily = IslamicSerifFont,
                            fontWeight = FontWeight.Bold,
                            color = DarkForestText
                        )
                    },
                    text = {
                        Text(
                            text = "Reset streak to Day 0? Once confirmed, today cannot be edited or uncrossed.",
                            fontFamily = IslamicSansFont,
                            fontSize = 13.5.sp,
                            color = MutedSlateText
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                val updatedResetDates = resetDates + todayIso
                                // Preserve the streak being ended before it is wiped,
                                // otherwise Best Streak can miss it (e.g. app not opened
                                // since the streak last grew).
                                val finishedStreak = currentStreak
                                if (finishedStreak > bestStreak) {
                                    bestStreak = finishedStreak
                                }
                                resetDates = updatedResetDates
                                startDateIso = todayIso
                                prefs.edit()
                                    .putString(KEY_START_DATE, todayIso)
                                    .putInt(KEY_BEST_STREAK, bestStreak)
                                    .putStringSet(KEY_RESET_DATES, updatedResetDates)
                                    .apply()
                                val srRepo = com.focusguard.streakreport.data.StreakRepository(context)
                                val srData = srRepo.load()
                                val untilMs = System.currentTimeMillis() + 2 * 3600_000L
                                val rec = srData.recovery
                                val updatedSr = srData.copy(
                                    days = srData.days + (todayIso to "x"),
                                    recovery = rec.copy(
                                        startDate = todayIso,
                                        stopModeUntil = untilMs,
                                        stopChecks = listOf(false, false, false)
                                    )
                                )
                                srRepo.save(updatedSr)
                                com.focusguard.streakreport.notifications.ReminderScheduler.scheduleStopModeEnd(context, untilMs)
                                com.focusguard.streakreport.dangerzone.DangerZoneVibrateService.syncWithState(context)
                                Thread {
                                    com.focusguard.dpc.DevicePolicyController(context.applicationContext)
                                        .enforceEmergencyRestrictedPolicy(true)
                                }.start()
                                showConfirmReset = false
                            }
                        ) {
                            Text(
                                text = "Confirm",
                                color = crossTint,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showConfirmReset = false }) {
                            Text(
                                text = "Cancel",
                                color = MutedSlateText
                            )
                        }
                    },
                    containerColor = EssentialsDialogSurface,
                    shape = RoundedCornerShape(18.dp)
                )
            }
        }
    }
}
