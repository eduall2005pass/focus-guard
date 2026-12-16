package com.focusguard.essentials.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.essentials.data.model.DailySleepRecord
import com.focusguard.essentials.ui.theme.*

internal fun formatMinutesCompact(totalMinutes: Int): String {
    val safe = totalMinutes.coerceAtLeast(0)
    val h = safe / 60
    val m = safe % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h 0m"
        else -> "${m}m"
    }
}

@Composable
fun SleepCard(
    record: DailySleepRecord,
    onSaveRecord: (DailySleepRecord) -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var isEditing by remember(record.date) { mutableStateOf(!record.hasData) }
    var nightH by remember(record.date) { mutableStateOf((record.nightSleepMinutes / 60).takeIf { it > 0 }?.toString() ?: "") }
    var nightM by remember(record.date) { mutableStateOf((record.nightSleepMinutes % 60).takeIf { it > 0 }?.toString() ?: "") }
    var napH by remember(record.date) { mutableStateOf((record.powerNapMinutes / 60).takeIf { it > 0 }?.toString() ?: "") }
    var napM by remember(record.date) { mutableStateOf((record.powerNapMinutes % 60).takeIf { it > 0 }?.toString() ?: "") }

    LaunchedEffect(record, isLoading) {
        if (!isLoading) {
            isEditing = !record.hasData
            nightH = (record.nightSleepMinutes / 60).takeIf { it > 0 }?.toString() ?: ""
            nightM = (record.nightSleepMinutes % 60).takeIf { it > 0 }?.toString() ?: ""
            napH = (record.powerNapMinutes / 60).takeIf { it > 0 }?.toString() ?: ""
            napM = (record.powerNapMinutes % 60).takeIf { it > 0 }?.toString() ?: ""
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(WarmIvorySurface)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
            .padding(14.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Bedtime,
                    contentDescription = "Sleep",
                    tint = DeepEmerald,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sleep",
                        fontFamily = IslamicSerifFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = DarkForestText
                    )
                    Text(
                        text = if (record.hasData && !isEditing) {
                            "Total: ${formatMinutesCompact(record.totalMinutes)}"
                        } else {
                            "Log night sleep & power nap"
                        },
                        fontFamily = IslamicSansFont,
                        fontSize = 11.5.sp,
                        color = if (record.hasData && !isEditing) DeepEmerald else MutedSlateText
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isEditing) DeepEmerald else DeepEmerald.copy(alpha = 0.1f))
                        .clickable {
                            if (isEditing) {
                                focusManager.clearFocus()
                                val nMins = ((nightH.toIntOrNull() ?: 0) * 60 + (nightM.toIntOrNull() ?: 0)).coerceIn(0, 24 * 60)
                                val pMins = ((napH.toIntOrNull() ?: 0) * 60 + (napM.toIntOrNull() ?: 0)).coerceIn(0, 24 * 60)
                                onSaveRecord(
                                    record.copy(
                                        nightSleepMinutes = nMins,
                                        powerNapMinutes = pMins,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                                isEditing = false
                                Toast.makeText(context, "Sleep saved", Toast.LENGTH_SHORT).show()
                            } else {
                                isEditing = true
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isEditing) Icons.Default.Check else Icons.Default.Edit,
                            contentDescription = null,
                            tint = if (isEditing) Color.White else DeepEmerald,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isEditing) "Save" else "Edit",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = if (isEditing) Color.White else DeepEmerald
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DurationBox(
                    label = "Night sleep",
                    accentColor = DeepEmerald,
                    isEditing = isEditing,
                    hours = nightH,
                    minutes = nightM,
                    totalMinutes = record.nightSleepMinutes,
                    onHoursChange = { nightH = it.filter { ch -> ch.isDigit() }.take(2).let { s -> if ((s.toIntOrNull() ?: 0) > 24) "24" else s } },
                    onMinutesChange = { nightM = it.filter { ch -> ch.isDigit() }.take(2).let { s -> if ((s.toIntOrNull() ?: 0) > 59) "59" else s } },
                    modifier = Modifier.weight(1f)
                )
                DurationBox(
                    label = "Power nap",
                    accentColor = MutedGold,
                    isEditing = isEditing,
                    hours = napH,
                    minutes = napM,
                    totalMinutes = record.powerNapMinutes,
                    onHoursChange = { napH = it.filter { ch -> ch.isDigit() }.take(2).let { s -> if ((s.toIntOrNull() ?: 0) > 24) "24" else s } },
                    onMinutesChange = { napM = it.filter { ch -> ch.isDigit() }.take(2).let { s -> if ((s.toIntOrNull() ?: 0) > 59) "59" else s } },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
internal fun DurationBox(
    label: String,
    accentColor: Color,
    isEditing: Boolean,
    hours: String,
    minutes: String,
    totalMinutes: Int,
    onHoursChange: (String) -> Unit,
    onMinutesChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(WarmIvorySubtle)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(14.dp))
            .padding(10.dp)
    ) {
        Text(
            text = label,
            fontFamily = IslamicSansFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.5.sp,
            color = accentColor
        )
        Spacer(modifier = Modifier.height(6.dp))
        if (isEditing) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactUnitInput(
                    value = hours,
                    unit = "h",
                    onValueChange = onHoursChange,
                    modifier = Modifier.weight(1f)
                )
                CompactUnitInput(
                    value = minutes,
                    unit = "m",
                    onValueChange = onMinutesChange,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Text(
                text = formatMinutesCompact(totalMinutes),
                fontFamily = IslamicSansFont,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = DarkForestText
            )
        }
    }
}

@Composable
private fun CompactUnitInput(
    value: String,
    unit: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(WarmIvorySurface)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(9.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = TextStyle(
                fontFamily = IslamicSansFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = DarkForestText
            ),
            cursorBrush = SolidColor(DeepEmerald),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(
                        text = "0",
                        fontFamily = IslamicSansFont,
                        fontSize = 14.sp,
                        color = MutedSlateText.copy(alpha = 0.6f)
                    )
                }
                inner()
            }
        )
        Text(
            text = unit,
            fontFamily = IslamicSansFont,
            fontSize = 12.sp,
            color = MutedSlateText
        )
    }
}
