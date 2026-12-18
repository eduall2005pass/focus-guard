package com.focusguard.essentials.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.essentials.data.model.DailyWasteOfTimeRecord
import com.focusguard.essentials.data.usage.DigitalWellbeingHelper
import com.focusguard.essentials.ui.theme.*

@Composable
fun WasteOfTimeCard(
    record: DailyWasteOfTimeRecord,
    onSaveRecord: (DailyWasteOfTimeRecord) -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    onSyncAuto: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var isEditing by remember(record.date) { mutableStateOf(!record.hasData) }
    var screenH by remember(record.date) { mutableStateOf((record.screenTimeMinutes / 60).takeIf { it > 0 }?.toString() ?: "") }
    var screenM by remember(record.date) { mutableStateOf((record.screenTimeMinutes % 60).takeIf { it > 0 }?.toString() ?: "") }
    var othersH by remember(record.date) { mutableStateOf((record.othersMinutes / 60).takeIf { it > 0 }?.toString() ?: "") }
    var othersM by remember(record.date) { mutableStateOf((record.othersMinutes % 60).takeIf { it > 0 }?.toString() ?: "") }

    LaunchedEffect(record, isLoading) {
        if (!isLoading) {
            isEditing = !record.hasData
            screenH = (record.screenTimeMinutes / 60).takeIf { it > 0 }?.toString() ?: ""
            screenM = (record.screenTimeMinutes % 60).takeIf { it > 0 }?.toString() ?: ""
            othersH = (record.othersMinutes / 60).takeIf { it > 0 }?.toString() ?: ""
            othersM = (record.othersMinutes % 60).takeIf { it > 0 }?.toString() ?: ""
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
                    imageVector = Icons.Default.HourglassBottom,
                    contentDescription = "Waste of time",
                    tint = MutedGold,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Waste of time",
                        fontFamily = IslamicSerifFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = DarkForestText
                    )
                    Text(
                        text = if (record.hasData && !isEditing) {
                            "Total: ${formatMinutesCompact(record.totalMinutes)} • Excludes Quran/Hadith/Study"
                        } else {
                            "Excludes Quran, Hadith, Samsung Notes & Study"
                        },
                        fontFamily = IslamicSansFont,
                        fontSize = 11.5.sp,
                        color = if (record.hasData && !isEditing) MutedGold else MutedSlateText
                    )
                }

                val hasUsage = remember { DigitalWellbeingHelper.hasUsageAccess(context) }
                if (onSyncAuto != null) {
                    Box(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MutedGold.copy(alpha = 0.14f))
                            .clickable {
                                if (DigitalWellbeingHelper.hasUsageAccess(context)) {
                                    onSyncAuto()
                                    Toast.makeText(context, "Screen time synced", Toast.LENGTH_SHORT).show()
                                } else {
                                    DigitalWellbeingHelper.openUsageAccessSettings(context)
                                    Toast.makeText(context, "Allow Usage Access for Focus Guard", Toast.LENGTH_LONG).show()
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (hasUsage) "Auto" else "Enable",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.5.sp,
                            color = MutedGold
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isEditing) DeepEmerald else DeepEmerald.copy(alpha = 0.1f))
                        .clickable {
                            if (isEditing) {
                                focusManager.clearFocus()
                                val sMins = ((screenH.toIntOrNull() ?: 0) * 60 + (screenM.toIntOrNull() ?: 0)).coerceIn(0, 24 * 60)
                                val oMins = ((othersH.toIntOrNull() ?: 0) * 60 + (othersM.toIntOrNull() ?: 0)).coerceIn(0, 24 * 60)
                                onSaveRecord(
                                    record.copy(
                                        screenTimeMinutes = sMins,
                                        othersMinutes = oMins,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                                isEditing = false
                                Toast.makeText(context, "Waste of time saved", Toast.LENGTH_SHORT).show()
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
                    label = "Screen time",
                    accentColor = Color(0xFFE07A5F),
                    isEditing = isEditing,
                    hours = screenH,
                    minutes = screenM,
                    totalMinutes = record.screenTimeMinutes,
                    onHoursChange = { screenH = it.filter { ch -> ch.isDigit() }.take(2).let { s -> if ((s.toIntOrNull() ?: 0) > 24) "24" else s } },
                    onMinutesChange = { screenM = it.filter { ch -> ch.isDigit() }.take(2).let { s -> if ((s.toIntOrNull() ?: 0) > 59) "59" else s } },
                    modifier = Modifier.weight(1f)
                )
                DurationBox(
                    label = "Others",
                    accentColor = MutedGold,
                    isEditing = isEditing,
                    hours = othersH,
                    minutes = othersM,
                    totalMinutes = record.othersMinutes,
                    onHoursChange = { othersH = it.filter { ch -> ch.isDigit() }.take(2).let { s -> if ((s.toIntOrNull() ?: 0) > 24) "24" else s } },
                    onMinutesChange = { othersM = it.filter { ch -> ch.isDigit() }.take(2).let { s -> if ((s.toIntOrNull() ?: 0) > 59) "59" else s } },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
