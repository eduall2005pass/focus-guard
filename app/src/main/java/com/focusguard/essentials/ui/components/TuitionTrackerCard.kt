package com.focusguard.essentials.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.essentials.data.repository.DailyEssentialsRepository
import com.focusguard.essentials.ui.theme.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val RedRingColor = Color(0xFFEF4444)
private val RedCircleBg = Color(0xFF2A1B1D)
private val RedSoftText = Color(0xFFFCA5A5)
private val GoldBright = Color(0xFFF3D578)
private val EmeraldGlow = Color(0xFF34D399)

private fun formatShortDate(isoDate: String): String {
    return try {
        val d = LocalDate.parse(isoDate)
        d.format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))
    } catch (_: Exception) {
        isoDate
    }
}

private fun formatDayNumber(isoDate: String): String {
    return try {
        LocalDate.parse(isoDate).dayOfMonth.toString()
    } catch (_: Exception) {
        isoDate.takeLast(2)
    }
}

private fun formatShortMonth(isoDate: String): String {
    return try {
        LocalDate.parse(isoDate)
            .format(DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH))
            .uppercase(Locale.ENGLISH)
    } catch (_: Exception) {
        ""
    }
}

@Composable
fun TuitionTrackerCard(
    repository: DailyEssentialsRepository,
    selectedDate: String,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val yearMonth = remember(selectedDate) { selectedDate.take(7) }
    val dayNum = remember(selectedDate) { formatDayNumber(selectedDate) }
    val monShort = remember(selectedDate) { formatShortMonth(selectedDate) }
    val selectedShortDate = remember(selectedDate) { formatShortDate(selectedDate) }

    var tuitions by remember { mutableStateOf<List<DailyEssentialsRepository.TuitionEntry>>(emptyList()) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }
    var newTuitionName by remember { mutableStateOf("") }
    var isAddingTuition by remember { mutableStateOf(false) }
    var isUpdatingSalary by remember { mutableStateOf(false) }
    var isDeletingTuition by remember { mutableStateOf(false) }
    var salaryConfirmTarget by remember { mutableStateOf<DailyEssentialsRepository.TuitionEntry?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<DailyEssentialsRepository.TuitionEntry?>(null) }

    LaunchedEffect(yearMonth, refreshNonce) {
        tuitions = repository.getTuitionsForMonth(yearMonth)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(WarmIvorySurface)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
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
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SageGreenLight)
                        .border(1.dp, SageGreenBorder, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.School,
                        contentDescription = "Tuition",
                        tint = EmeraldGlow,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tuition Tracker",
                        fontFamily = IslamicSerifFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = DarkForestText
                    )
                    Text(
                        text = "Tap date when taught · Tap ৳ for salary",
                        fontFamily = IslamicSansFont,
                        fontSize = 11.sp,
                        color = MutedSlateText
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(SageGreenLight)
                        .border(1.dp, SageGreenBorder, RoundedCornerShape(12.dp))
                        .clickable {
                            newTuitionName = ""
                            isAddingTuition = false
                            showAddDialog = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Tuition",
                            tint = EmeraldGlow,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Add",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = EmeraldGlow
                        )
                    }
                }
            }

            // Content
            if (tuitions.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(WarmIvorySubtle)
                        .border(1.dp, WarmCardBorder, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No tuitions added yet. Tap + Add to track classes taught and salary dates.",
                        fontFamily = IslamicSansFont,
                        fontSize = 12.sp,
                        color = MutedSlateText
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tuitions.forEach { item ->
                        val taughtToday = item.taughtDatesInMonth.contains(selectedDate)
                        val lastSalary = item.salaryDatesInMonth.lastOrNull()
                        val isPaid = lastSalary != null

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(WarmIvorySubtle)
                                .border(1.dp, WarmCardBorder, RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = item.name,
                                        fontFamily = IslamicSansFont,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = DarkForestText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (isPaid) Color(0xFF1A3A2B) else MutedGoldLight)
                                            .border(
                                                width = 1.dp,
                                                color = if (isPaid) EmeraldGlow.copy(alpha = 0.55f) else MutedGold.copy(alpha = 0.6f),
                                                shape = RoundedCornerShape(50)
                                            )
                                            .clickable {
                                                isUpdatingSalary = false
                                                salaryConfirmTarget = item
                                            }
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (isPaid) "৳ Paid" else "৳",
                                            fontFamily = IslamicSansFont,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            color = if (isPaid) EmeraldGlow else GoldBright
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val daysLabel = if (item.taughtDatesInMonth.size == 1) {
                                        "1 day this month"
                                    } else {
                                        "${item.taughtDatesInMonth.size} days this month"
                                    }
                                    val salaryNote = if (lastSalary != null) {
                                        "· ৳ ${formatShortDate(lastSalary)}"
                                    } else {
                                        "· Salary pending"
                                    }

                                    Text(
                                        text = "$daysLabel $salaryNote",
                                        fontFamily = IslamicSansFont,
                                        fontSize = 11.sp,
                                        color = MutedSlateText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )

                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Remove tuition",
                                        tint = SubtleGrayText,
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clickable {
                                                isDeletingTuition = false
                                                deleteConfirmTarget = item
                                            }
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            // Taught Today Circle Toggle
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(if (taughtToday) EmeraldMedium else RedCircleBg)
                                    .border(
                                        width = 2.dp,
                                        color = if (taughtToday) EmeraldGlow else RedRingColor,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        val targetDate = selectedDate
                                        coroutineScope.launch {
                                            repository.toggleTuitionTaught(item.id, targetDate)
                                            refreshNonce++
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    if (taughtToday) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Taught",
                                            tint = Color.White,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = dayNum,
                                            fontFamily = IslamicSansFont,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            color = Color.White
                                        )
                                    } else {
                                        Text(
                                            text = dayNum,
                                            fontFamily = IslamicSansFont,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 14.sp,
                                            color = RedSoftText,
                                            lineHeight = 14.sp
                                        )
                                        Text(
                                            text = monShort,
                                            fontFamily = IslamicSansFont,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 9.sp,
                                            color = RedSoftText.copy(alpha = 0.9f),
                                            lineHeight = 10.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Add Tuition Dialog
    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!isAddingTuition) showAddDialog = false
            },
            title = {
                Text(
                    text = "Add Tuition",
                    fontFamily = IslamicSerifFont,
                    fontWeight = FontWeight.Bold,
                    color = DarkForestText
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter student or batch name to track classes and salary dates.",
                        fontFamily = IslamicSansFont,
                        fontSize = 12.5.sp,
                        color = MutedSlateText
                    )
                    OutlinedTextField(
                        value = newTuitionName,
                        onValueChange = { newTuitionName = it },
                        label = { Text("Tuition Name") },
                        placeholder = { Text("e.g. HSC Bio — Tanvir") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newTuitionName.trim()
                        if (trimmed.isNotEmpty() && !isAddingTuition) {
                            isAddingTuition = true
                            coroutineScope.launch {
                                try {
                                    repository.addTuition(trimmed)
                                    refreshNonce++
                                    showAddDialog = false
                                    newTuitionName = ""
                                } finally {
                                    isAddingTuition = false
                                }
                            }
                        }
                    },
                    enabled = newTuitionName.trim().isNotEmpty() && !isAddingTuition,
                    colors = ButtonDefaults.buttonColors(containerColor = DeepEmerald),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = if (isAddingTuition) "Adding..." else "Add",
                        color = Color(0xFF0F1713),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!isAddingTuition) showAddDialog = false
                    }
                ) {
                    Text("Cancel", color = MutedSlateText)
                }
            },
            containerColor = WarmIvorySurface,
            shape = RoundedCornerShape(18.dp)
        )
    }

    // Salary Confirmation / Undo Dialog
    salaryConfirmTarget?.let { target ->
        val paidOnSelectedDate = target.salaryDatesInMonth.contains(selectedDate)
        val lastSalaryDate = target.salaryDatesInMonth.lastOrNull()

        AlertDialog(
            onDismissRequest = {
                if (!isUpdatingSalary) salaryConfirmTarget = null
            },
            title = {
                Text(
                    text = if (paidOnSelectedDate) "Undo Salary Payment (৳)" else "Confirm Salary Received (৳)",
                    fontFamily = IslamicSerifFont,
                    fontWeight = FontWeight.Bold,
                    color = DarkForestText
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        paidOnSelectedDate -> {
                            Text(
                                text = "Salary for '${target.name}' is marked paid on $selectedShortDate. Do you want to unmark/undo this payment?",
                                fontFamily = IslamicSansFont,
                                fontSize = 13.sp,
                                color = MutedSlateText
                            )
                        }
                        lastSalaryDate != null -> {
                            Text(
                                text = "Salary for '${target.name}' was already recorded on ${formatShortDate(lastSalaryDate)}. Confirm to also record payment on $selectedShortDate, or undo the previous payment.",
                                fontFamily = IslamicSansFont,
                                fontSize = 13.sp,
                                color = MutedSlateText
                            )
                            TextButton(
                                onClick = {
                                    if (!isUpdatingSalary) {
                                        isUpdatingSalary = true
                                        coroutineScope.launch {
                                            try {
                                                repository.removeTuitionSalary(target.id, lastSalaryDate)
                                                refreshNonce++
                                                salaryConfirmTarget = null
                                            } finally {
                                                isUpdatingSalary = false
                                            }
                                        }
                                    }
                                },
                                enabled = !isUpdatingSalary
                            ) {
                                Text(
                                    text = "Undo ${formatShortDate(lastSalaryDate)} payment",
                                    color = RedSoftText,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        else -> {
                            Text(
                                text = "Confirm that you received salary for '${target.name}' on $selectedShortDate? This date will be recorded in your Monthly Tuition Overview.",
                                fontFamily = IslamicSansFont,
                                fontSize = 13.sp,
                                color = MutedSlateText
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!isUpdatingSalary) {
                            isUpdatingSalary = true
                            val targetDate = selectedDate
                            coroutineScope.launch {
                                try {
                                    if (paidOnSelectedDate) {
                                        repository.removeTuitionSalary(target.id, targetDate)
                                    } else {
                                        repository.recordTuitionSalary(target.id, targetDate)
                                    }
                                    refreshNonce++
                                    salaryConfirmTarget = null
                                } finally {
                                    isUpdatingSalary = false
                                }
                            }
                        }
                    },
                    enabled = !isUpdatingSalary,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (paidOnSelectedDate) RedCircleBg else DeepEmerald
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = if (paidOnSelectedDate) "Undo Paid" else "Confirm ৳",
                        color = if (paidOnSelectedDate) RedSoftText else Color(0xFF0F1713),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!isUpdatingSalary) salaryConfirmTarget = null
                    }
                ) {
                    Text("Cancel", color = MutedSlateText)
                }
            },
            containerColor = WarmIvorySurface,
            shape = RoundedCornerShape(18.dp)
        )
    }

    // Delete Tuition Confirmation Dialog
    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = {
                if (!isDeletingTuition) deleteConfirmTarget = null
            },
            title = {
                Text(
                    text = "Remove Tuition?",
                    fontFamily = IslamicSerifFont,
                    fontWeight = FontWeight.Bold,
                    color = DarkForestText
                )
            },
            text = {
                Text(
                    text = "Remove '${target.name}' and its attendance/salary records?",
                    fontFamily = IslamicSansFont,
                    fontSize = 13.sp,
                    color = MutedSlateText
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (!isDeletingTuition) {
                            isDeletingTuition = true
                            coroutineScope.launch {
                                try {
                                    repository.deleteTuition(target.id)
                                    refreshNonce++
                                    deleteConfirmTarget = null
                                } finally {
                                    isDeletingTuition = false
                                }
                            }
                        }
                    },
                    enabled = !isDeletingTuition
                ) {
                    Text(if (isDeletingTuition) "Removing..." else "Remove", color = RedSoftText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!isDeletingTuition) deleteConfirmTarget = null
                    },
                    enabled = !isDeletingTuition
                ) {
                    Text("Cancel", color = MutedSlateText)
                }
            },
            containerColor = WarmIvorySurface,
            shape = RoundedCornerShape(18.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonthlyTuitionOverviewCard(
    repository: DailyEssentialsRepository,
    yearMonth: String,
    modifier: Modifier = Modifier
) {
    var tuitions by remember { mutableStateOf<List<DailyEssentialsRepository.TuitionEntry>>(emptyList()) }

    LaunchedEffect(yearMonth) {
        tuitions = repository.getTuitionsForMonth(yearMonth)
    }

    if (tuitions.isEmpty()) return

    val totalDays = tuitions.sumOf { it.taughtDatesInMonth.size }
    val paidCount = tuitions.count { it.salaryDatesInMonth.isNotEmpty() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(WarmIvorySurface)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Tuition Overview",
                fontFamily = IslamicSerifFont,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = DarkForestText
            )

            // Summary Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(WarmIvorySubtle)
                        .border(1.dp, WarmCardBorder, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "Classes Taught",
                        fontFamily = IslamicSansFont,
                        fontSize = 11.sp,
                        color = MutedSlateText
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (totalDays == 1) "1 day" else "$totalDays days",
                        fontFamily = IslamicSansFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = EmeraldGlow
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(WarmIvorySubtle)
                        .border(1.dp, WarmCardBorder, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "Salary Collected",
                        fontFamily = IslamicSansFont,
                        fontSize = 11.sp,
                        color = MutedSlateText
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "$paidCount / ${tuitions.size}",
                        fontFamily = IslamicSansFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = GoldBright
                    )
                }
            }

            // Per-Tuition Breakdown
            tuitions.forEach { item ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(WarmIvorySubtle)
                        .border(1.dp, WarmCardBorder, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.name,
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = DarkForestText
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF1A3A2B))
                                .border(1.dp, EmeraldGlow.copy(alpha = 0.45f), RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${item.taughtDatesInMonth.size} days",
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = EmeraldGlow
                            )
                        }
                    }

                    Text(
                        text = "TAUGHT DATES",
                        fontFamily = IslamicSansFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                        letterSpacing = 0.5.sp,
                        color = SubtleGrayText
                    )

                    if (item.taughtDatesInMonth.isEmpty()) {
                        Text(
                            text = "No classes logged this month",
                            fontFamily = IslamicSansFont,
                            fontSize = 11.5.sp,
                            color = MutedSlateText
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            item.taughtDatesInMonth.forEach { dateStr ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF143626))
                                        .border(1.dp, Color(0xFF265941), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = formatShortDate(dateStr),
                                        fontFamily = IslamicSansFont,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.sp,
                                        color = Color(0xFFB8F2D5)
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = "SALARY RECEIVED",
                        fontFamily = IslamicSansFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                        letterSpacing = 0.5.sp,
                        color = SubtleGrayText
                    )

                    if (item.salaryDatesInMonth.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(RedCircleBg)
                                .border(1.dp, RedRingColor.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Not collected yet",
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                color = RedSoftText
                            )
                        }
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            item.salaryDatesInMonth.forEach { salDate ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MutedGoldLight)
                                        .border(1.dp, MutedGold.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "৳ ${formatShortDate(salDate)}",
                                        fontFamily = IslamicSansFont,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        color = GoldBright
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
