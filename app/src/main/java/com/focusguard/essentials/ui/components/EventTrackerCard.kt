@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.focusguard.essentials.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.essentials.data.repository.DailyEssentialsRepository
import com.focusguard.essentials.data.repository.EventKinds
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

private fun formatTaka(amount: Long): String {
    return "৳ " + String.format(Locale.ENGLISH, "%,d", amount)
}

private fun kindIcon(kind: String): ImageVector = when (kind) {
    EventKinds.WALKING -> Icons.AutoMirrored.Filled.DirectionsWalk
    EventKinds.TOUR -> Icons.Default.Explore
    EventKinds.CUSTOM -> Icons.Default.Event
    else -> Icons.Default.School
}

private fun namePlaceholder(kind: String): String = when (kind) {
    EventKinds.WALKING -> "e.g. Morning walk"
    EventKinds.TOUR -> "e.g. Cox's Bazar trip"
    EventKinds.CUSTOM -> "e.g. Gym, Seminar, Family visit"
    else -> "e.g. HSC Bio — Tanvir"
}

private fun nameLabel(kind: String): String =
    if (EventKinds.isIncome(kind)) "Tuition Name" else "Event Name"

private fun kindHint(kind: String): String =
    if (EventKinds.isIncome(kind)) {
        "Tap a date when you taught. Tap ৳ to record salary received."
    } else {
        "Tap a date when it happened. Tap ৳ to record what it cost you."
    }

@Composable
fun EventTrackerCard(
    repository: DailyEssentialsRepository,
    selectedDate: String,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val yearMonth = remember(selectedDate) { selectedDate.take(7) }
    val dayNum = remember(selectedDate) { formatDayNumber(selectedDate) }
    val monShort = remember(selectedDate) { formatShortMonth(selectedDate) }
    val selectedShortDate = remember(selectedDate) { formatShortDate(selectedDate) }

    var events by remember { mutableStateOf<List<DailyEssentialsRepository.EventEntry>>(emptyList()) }
    var refreshNonce by remember { mutableIntStateOf(0) }

    var showAddDialog by remember { mutableStateOf(false) }
    var newKind by remember { mutableStateOf(EventKinds.TUITION) }
    var newName by remember { mutableStateOf("") }
    var isAdding by remember { mutableStateOf(false) }

    var paymentTargetId by remember { mutableStateOf<String?>(null) }
    var amountText by remember { mutableStateOf("") }
    var isSavingPayment by remember { mutableStateOf(false) }

    var deleteConfirmTarget by remember { mutableStateOf<DailyEssentialsRepository.EventEntry?>(null) }
    var isDeleting by remember { mutableStateOf(false) }

    LaunchedEffect(yearMonth, refreshNonce) {
        events = repository.getEventsForMonth(yearMonth)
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
                        imageVector = Icons.Default.Event,
                        contentDescription = "Events",
                        tint = EmeraldGlow,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Event Tracker",
                        fontFamily = IslamicSerifFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = DarkForestText
                    )
                    Text(
                        text = "Tap date when done · Tap ৳ for salary / cost",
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
                            newKind = EventKinds.TUITION
                            newName = ""
                            isAdding = false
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
                            contentDescription = "Add Event",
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
            if (events.isEmpty()) {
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
                        text = "No events added yet. Tap + Add to track tuition, walking, tours or anything you do regularly.",
                        fontFamily = IslamicSansFont,
                        fontSize = 12.sp,
                        color = MutedSlateText
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    events.forEach { item ->
                        val doneToday = item.doneDatesInMonth.contains(selectedDate)
                        val hasPayment = item.paymentDatesInMonth.isNotEmpty()
                        val total = item.totalAmount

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
                                    Icon(
                                        imageVector = kindIcon(item.kind),
                                        contentDescription = EventKinds.label(item.kind),
                                        tint = EmeraldGlow,
                                        modifier = Modifier.size(15.dp)
                                    )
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

                                    val paidIncome = item.isIncome && hasPayment
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (paidIncome) Color(0xFF1A3A2B) else MutedGoldLight)
                                            .border(
                                                width = 1.dp,
                                                color = if (paidIncome) EmeraldGlow.copy(alpha = 0.55f) else MutedGold.copy(alpha = 0.6f),
                                                shape = RoundedCornerShape(50)
                                            )
                                            .clickable {
                                                isSavingPayment = false
                                                amountText = item.amountByDate[selectedDate]?.toString() ?: ""
                                                paymentTargetId = item.id
                                            }
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = when {
                                                item.isIncome && hasPayment -> "৳ Paid"
                                                !item.isIncome && total > 0L -> formatTaka(total)
                                                else -> "৳"
                                            },
                                            fontFamily = IslamicSansFont,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            color = if (paidIncome) EmeraldGlow else GoldBright
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val count = item.doneDatesInMonth.size
                                    val daysLabel = if (count == 1) "1 day this month" else "$count days this month"
                                    val paymentNote = if (item.isIncome) {
                                        when {
                                            !hasPayment -> "· Salary pending"
                                            total > 0L -> "· ${formatTaka(total)} received"
                                            else -> "· ৳ ${formatShortDate(item.paymentDatesInMonth.last())}"
                                        }
                                    } else {
                                        if (total > 0L) "· Cost ${formatTaka(total)}" else "· No cost yet"
                                    }

                                    Text(
                                        text = "$daysLabel $paymentNote",
                                        fontFamily = IslamicSansFont,
                                        fontSize = 11.sp,
                                        color = MutedSlateText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )

                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Remove event",
                                        tint = SubtleGrayText,
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clickable {
                                                isDeleting = false
                                                deleteConfirmTarget = item
                                            }
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            // Done Today Circle Toggle
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(if (doneToday) EmeraldMedium else RedCircleBg)
                                    .border(
                                        width = 2.dp,
                                        color = if (doneToday) EmeraldGlow else RedRingColor,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        val targetDate = selectedDate
                                        coroutineScope.launch {
                                            repository.toggleEventDone(item.id, targetDate)
                                            refreshNonce++
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    if (doneToday) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Done",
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

    // Add Event Dialog
    if (showAddDialog) {
        val canAdd = !isAdding && (
            newName.trim().isNotEmpty() ||
                newKind == EventKinds.WALKING ||
                newKind == EventKinds.TOUR
            )

        AlertDialog(
            onDismissRequest = {
                if (!isAdding) showAddDialog = false
            },
            title = {
                Text(
                    text = "Add Event",
                    fontFamily = IslamicSerifFont,
                    fontWeight = FontWeight.Bold,
                    color = DarkForestText
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Pick what kind of event this is.",
                        fontFamily = IslamicSansFont,
                        fontSize = 12.5.sp,
                        color = MutedSlateText
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EventKinds.all.forEach { kind ->
                            val selected = kind == newKind
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) SageGreenLight else EssentialsFieldContainer)
                                    .border(
                                        1.dp,
                                        if (selected) DeepEmerald else EssentialsFieldBorder,
                                        RoundedCornerShape(50)
                                    )
                                    .clickable { newKind = kind }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = kindIcon(kind),
                                    contentDescription = null,
                                    tint = if (selected) EmeraldGlow else MutedSlateText,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = EventKinds.label(kind),
                                    fontFamily = IslamicSansFont,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    color = if (selected) EmeraldGlow else MutedSlateText
                                )
                            }
                        }
                    }

                    Text(
                        text = kindHint(newKind),
                        fontFamily = IslamicSansFont,
                        fontSize = 11.5.sp,
                        color = MutedSlateText
                    )

                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text(nameLabel(newKind)) },
                        placeholder = { Text(namePlaceholder(newKind)) },
                        singleLine = true,
                        colors = essentialsFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (canAdd) {
                            isAdding = true
                            val kind = newKind
                            val finalName = newName.trim().ifEmpty { EventKinds.label(kind) }
                            coroutineScope.launch {
                                try {
                                    repository.addEvent(finalName, kind)
                                    refreshNonce++
                                    showAddDialog = false
                                    newName = ""
                                } finally {
                                    isAdding = false
                                }
                            }
                        }
                    },
                    enabled = canAdd,
                    colors = ButtonDefaults.buttonColors(containerColor = DeepEmerald),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = if (isAdding) "Adding..." else "Add",
                        color = Color(0xFF0F1713),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!isAdding) showAddDialog = false
                    }
                ) {
                    Text("Cancel", color = MutedSlateText)
                }
            },
            containerColor = EssentialsDialogSurface,
            shape = RoundedCornerShape(18.dp)
        )
    }

    // Salary (tuition) / Cost (other events) Dialog
    val paymentTarget = events.firstOrNull { it.id == paymentTargetId }
    paymentTarget?.let { target ->
        val income = target.isIncome
        val paidOnSelectedDate = target.paymentDatesInMonth.contains(selectedDate)
        val parsedAmount = amountText.toLongOrNull()
        val canSave = !isSavingPayment && (income || (parsedAmount != null && parsedAmount > 0L))

        AlertDialog(
            onDismissRequest = {
                if (!isSavingPayment) paymentTargetId = null
            },
            title = {
                Text(
                    text = if (income) "Salary Received (৳)" else "Add Cost (৳)",
                    fontFamily = IslamicSerifFont,
                    fontWeight = FontWeight.Bold,
                    color = DarkForestText
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (income) {
                            "Record salary for '${target.name}' on $selectedShortDate. The amount is optional."
                        } else {
                            "Record what '${target.name}' cost you on $selectedShortDate."
                        },
                        fontFamily = IslamicSansFont,
                        fontSize = 13.sp,
                        color = MutedSlateText
                    )

                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { value -> amountText = value.filter { ch -> ch.isDigit() }.take(9) },
                        label = { Text(if (income) "Amount (৳, optional)" else "Cost (৳)") },
                        placeholder = { Text("e.g. 500") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = essentialsFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (target.paymentDatesInMonth.isNotEmpty()) {
                        Text(
                            text = if (income) "RECEIVED THIS MONTH" else "COSTS THIS MONTH",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp,
                            letterSpacing = 0.5.sp,
                            color = SubtleGrayText
                        )
                        target.paymentDatesInMonth.forEach { payDate ->
                            val payAmount = target.amountByDate[payDate]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (payAmount != null) {
                                        "${formatShortDate(payDate)} · ${formatTaka(payAmount)}"
                                    } else {
                                        "${formatShortDate(payDate)} · no amount"
                                    },
                                    fontFamily = IslamicSansFont,
                                    fontSize = 12.5.sp,
                                    color = DarkForestText
                                )
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Remove entry",
                                    tint = RedSoftText,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable {
                                            if (!isSavingPayment) {
                                                coroutineScope.launch {
                                                    repository.removeEventPayment(target.id, payDate)
                                                    if (payDate == selectedDate) amountText = ""
                                                    refreshNonce++
                                                }
                                            }
                                        }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (canSave) {
                            isSavingPayment = true
                            val targetDate = selectedDate
                            val amount = parsedAmount
                            coroutineScope.launch {
                                try {
                                    repository.recordEventPayment(target.id, targetDate, amount)
                                    refreshNonce++
                                    paymentTargetId = null
                                } finally {
                                    isSavingPayment = false
                                }
                            }
                        }
                    },
                    enabled = canSave,
                    colors = ButtonDefaults.buttonColors(containerColor = DeepEmerald),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = when {
                            paidOnSelectedDate -> "Update"
                            income -> "Confirm ৳"
                            else -> "Save cost"
                        },
                        color = Color(0xFF0F1713),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!isSavingPayment) paymentTargetId = null
                    }
                ) {
                    Text("Close", color = MutedSlateText)
                }
            },
            containerColor = EssentialsDialogSurface,
            shape = RoundedCornerShape(18.dp)
        )
    }

    // Delete Event Confirmation Dialog
    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = {
                if (!isDeleting) deleteConfirmTarget = null
            },
            title = {
                Text(
                    text = "Remove Event?",
                    fontFamily = IslamicSerifFont,
                    fontWeight = FontWeight.Bold,
                    color = DarkForestText
                )
            },
            text = {
                Text(
                    text = "Remove '${target.name}' and all its dates, salary and cost records?",
                    fontFamily = IslamicSansFont,
                    fontSize = 13.sp,
                    color = MutedSlateText
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (!isDeleting) {
                            isDeleting = true
                            coroutineScope.launch {
                                try {
                                    repository.deleteEvent(target.id)
                                    refreshNonce++
                                    deleteConfirmTarget = null
                                } finally {
                                    isDeleting = false
                                }
                            }
                        }
                    },
                    enabled = !isDeleting
                ) {
                    Text(if (isDeleting) "Removing..." else "Remove", color = RedSoftText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!isDeleting) deleteConfirmTarget = null
                    },
                    enabled = !isDeleting
                ) {
                    Text("Cancel", color = MutedSlateText)
                }
            },
            containerColor = EssentialsDialogSurface,
            shape = RoundedCornerShape(18.dp)
        )
    }
}

@Composable
private fun OverviewPill(
    title: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    subtitle: String? = null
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
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontFamily = IslamicSansFont,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            color = valueColor
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                fontFamily = IslamicSansFont,
                fontSize = 11.sp,
                color = MutedSlateText
            )
        }
    }
}

@Composable
fun MonthlyEventOverviewCard(
    repository: DailyEssentialsRepository,
    yearMonth: String,
    modifier: Modifier = Modifier
) {
    var events by remember { mutableStateOf<List<DailyEssentialsRepository.EventEntry>>(emptyList()) }

    LaunchedEffect(yearMonth) {
        events = repository.getEventsForMonth(yearMonth)
    }

    if (events.isEmpty()) return

    val tuitions = events.filter { it.isIncome }
    val costEvents = events.filter { !it.isIncome }
    val totalDone = events.sumOf { it.doneDatesInMonth.size }
    val paidCount = tuitions.count { it.paymentDatesInMonth.isNotEmpty() }
    val salaryTotal = tuitions.sumOf { it.totalAmount }
    val costTotal = costEvents.sumOf { it.totalAmount }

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
                text = "Event Overview",
                fontFamily = IslamicSerifFont,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = Color(0xFFA78BFA)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OverviewPill(
                    title = "Total Done",
                    value = if (totalDone == 1) "1 day" else "$totalDone days",
                    valueColor = EmeraldGlow,
                    modifier = Modifier.weight(1f)
                )
                if (tuitions.isNotEmpty()) {
                    OverviewPill(
                        title = "Salary Collected",
                        value = "$paidCount / ${tuitions.size}",
                        valueColor = GoldBright,
                        subtitle = if (salaryTotal > 0L) formatTaka(salaryTotal) else null,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (costEvents.isNotEmpty()) {
                OverviewPill(
                    title = "Total Cost (${costEvents.size} ${if (costEvents.size == 1) "event" else "events"})",
                    value = formatTaka(costTotal),
                    valueColor = RedSoftText,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            events.forEach { item ->
                val total = item.totalAmount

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
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = kindIcon(item.kind),
                                contentDescription = EventKinds.label(item.kind),
                                tint = EmeraldGlow,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = item.name,
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = DarkForestText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF1A3A2B))
                                .border(1.dp, EmeraldGlow.copy(alpha = 0.45f), RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${item.doneDatesInMonth.size} days",
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = EmeraldGlow
                            )
                        }
                    }

                    Text(
                        text = if (item.isIncome) "TAUGHT DATES" else "DONE DATES",
                        fontFamily = IslamicSansFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                        letterSpacing = 0.5.sp,
                        color = SubtleGrayText
                    )

                    if (item.doneDatesInMonth.isEmpty()) {
                        Text(
                            text = if (item.isIncome) "No classes logged this month" else "Nothing logged this month",
                            fontFamily = IslamicSansFont,
                            fontSize = 11.5.sp,
                            color = MutedSlateText
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            item.doneDatesInMonth.forEach { dateStr ->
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
                        text = if (item.isIncome) "SALARY RECEIVED" else "COST",
                        fontFamily = IslamicSansFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                        letterSpacing = 0.5.sp,
                        color = SubtleGrayText
                    )

                    if (item.paymentDatesInMonth.isEmpty()) {
                        if (item.isIncome) {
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
                            Text(
                                text = "No cost recorded",
                                fontFamily = IslamicSansFont,
                                fontSize = 11.5.sp,
                                color = MutedSlateText
                            )
                        }
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            item.paymentDatesInMonth.forEach { payDate ->
                                val payAmount = item.amountByDate[payDate]
                                val chipText = if (item.isIncome) {
                                    if (payAmount != null) {
                                        "৳ ${formatShortDate(payDate)} · ${formatTaka(payAmount)}"
                                    } else {
                                        "৳ ${formatShortDate(payDate)}"
                                    }
                                } else {
                                    if (payAmount != null) {
                                        "${formatShortDate(payDate)} · ${formatTaka(payAmount)}"
                                    } else {
                                        formatShortDate(payDate)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MutedGoldLight)
                                        .border(1.dp, MutedGold.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = chipText,
                                        fontFamily = IslamicSansFont,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        color = GoldBright
                                    )
                                }
                            }
                        }

                        if (total > 0L) {
                            Text(
                                text = if (item.isIncome) "Total received: ${formatTaka(total)}" else "Total cost: ${formatTaka(total)}",
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = if (item.isIncome) EmeraldGlow else RedSoftText
                            )
                        }
                    }
                }
            }
        }
    }
}
