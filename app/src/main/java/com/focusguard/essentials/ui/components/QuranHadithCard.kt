package com.focusguard.essentials.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.R
import com.focusguard.essentials.data.model.QuranHadithRecord
import com.focusguard.essentials.ui.theme.*

@Composable
fun QuranHadithCard(
    record: QuranHadithRecord,
    onUpdateRecord: (QuranHadithRecord) -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var isEditing by remember(record.date) {
        mutableStateOf(!record.hasData)
    }

    var qTilawatAyahs by remember(record.date) {
        mutableStateOf(if (record.quranStudyAyahs > 0) record.quranStudyAyahs.toString() else "")
    }
    var qMemoAyahs by remember(record.date) {
        mutableStateOf(if (record.quranMemoAyahs > 0) record.quranMemoAyahs.toString() else "")
    }
    var hReadCount by remember(record.date) {
        mutableStateOf(if (record.hadithStudyCount > 0) record.hadithStudyCount.toString() else "")
    }
    var hMemoCount by remember(record.date) {
        mutableStateOf(if (record.hadithMemoCount > 0) record.hadithMemoCount.toString() else "")
    }
    var tPages by remember(record.date) {
        mutableStateOf(if (record.quranStudyPages > 0) record.quranStudyPages.toString() else "")
    }
    var tAyahs by remember(record.date) {
        mutableStateOf(if (record.quranMemoPages > 0) record.quranMemoPages.toString() else "")
    }

    fun syncFieldsFromRecord(source: QuranHadithRecord) {
        qTilawatAyahs = if (source.quranStudyAyahs > 0) source.quranStudyAyahs.toString() else ""
        qMemoAyahs = if (source.quranMemoAyahs > 0) source.quranMemoAyahs.toString() else ""
        hReadCount = if (source.hadithStudyCount > 0) source.hadithStudyCount.toString() else ""
        hMemoCount = if (source.hadithMemoCount > 0) source.hadithMemoCount.toString() else ""
        tPages = if (source.quranStudyPages > 0) source.quranStudyPages.toString() else ""
        tAyahs = if (source.quranMemoPages > 0) source.quranMemoPages.toString() else ""
    }

    LaunchedEffect(record, isLoading) {
        if (!isLoading) {
            syncFieldsFromRecord(record)
            isEditing = !record.hasData
        }
    }

    fun saveAll() {
        if (isLoading) return
        val updated = record.copy(
            quranStudyPages = tPages.toIntOrNull() ?: 0,
            quranStudyAyahs = qTilawatAyahs.toIntOrNull() ?: 0,
            quranMemoPages = tAyahs.toIntOrNull() ?: 0,
            quranMemoAyahs = qMemoAyahs.toIntOrNull() ?: 0,
            hadithStudyCount = hReadCount.toIntOrNull() ?: 0,
            hadithMemoCount = hMemoCount.toIntOrNull() ?: 0,
            updatedAt = System.currentTimeMillis()
        )
        onUpdateRecord(updated)
        focusManager.clearFocus()
        Toast.makeText(context, "Saved!", Toast.LENGTH_SHORT).show()
        isEditing = false
    }

    val tafsirAccent = Color(0xFF38BDF8)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(WarmIvorySurface)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(20.dp))
            .padding(14.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_quran_rehal),
                    contentDescription = "Quran, Hadith & Tafsir",
                    tint = DeepEmerald,
                    modifier = Modifier.size(26.dp)
                )

                Spacer(modifier = Modifier.width(10.dp))

                Column {
                    Text(
                        text = "Quran, Hadith & Tafsir",
                        fontFamily = IslamicSerifFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = DarkForestText
                    )
                    Text(
                        text = when {
                            isLoading -> "Loading..."
                            isEditing -> "Enter daily count"
                            record.hasData -> "Saved for today"
                            else -> "No progress logged"
                        },
                        fontFamily = IslamicSansFont,
                        fontSize = 11.sp,
                        color = if (!isLoading && !isEditing && record.hasData) EmeraldMedium else MutedSlateText
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                if (isEditing && !isLoading) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(DeepEmerald)
                            .clickable { saveAll() }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Save",
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Save",
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = Color.White
                            )
                        }
                    }
                } else if (!isLoading) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(SageGreenLight)
                            .border(1.dp, SageGreenBorder, RoundedCornerShape(12.dp))
                            .clickable {
                                syncFieldsFromRecord(record)
                                isEditing = true
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit",
                                tint = EmeraldMedium,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Edit",
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                color = EmeraldMedium
                            )
                        }
                    }
                }
            }

            if (isEditing) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StudySectionInputGroup(
                        title = "QURAN (AYAHS)",
                        accent = SageGreen,
                        leftLabel = "Tilawat",
                        leftValue = qTilawatAyahs,
                        leftPlaceholder = "Ayahs",
                        onLeftChange = { qTilawatAyahs = it },
                        rightLabel = "Memorize",
                        rightValue = qMemoAyahs,
                        rightPlaceholder = "Ayahs",
                        onRightChange = { qMemoAyahs = it },
                        onDone = { saveAll() }
                    )

                    StudySectionInputGroup(
                        title = "HADITH (COUNT)",
                        accent = MutedGold,
                        leftLabel = "Read",
                        leftValue = hReadCount,
                        leftPlaceholder = "Hadiths",
                        onLeftChange = { hReadCount = it },
                        rightLabel = "Memorize",
                        rightValue = hMemoCount,
                        rightPlaceholder = "Hadiths",
                        onRightChange = { hMemoCount = it },
                        onDone = { saveAll() }
                    )

                    StudySectionInputGroup(
                        title = "TAFSIR",
                        accent = tafsirAccent,
                        leftLabel = "Pages",
                        leftValue = tPages,
                        leftPlaceholder = "Pages",
                        onLeftChange = { tPages = it },
                        rightLabel = "Ayahs",
                        rightValue = tAyahs,
                        rightPlaceholder = "Ayahs",
                        onRightChange = { tAyahs = it },
                        onDone = { saveAll() }
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SavedMetricTile(
                            label = "Quran Tilawat",
                            value = "${record.quranStudyAyahs} Ayahs",
                            accent = SageGreen,
                            modifier = Modifier.weight(1f)
                        )
                        SavedMetricTile(
                            label = "Quran Memorize",
                            value = "${record.quranMemoAyahs} Ayahs",
                            accent = SageGreen,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SavedMetricTile(
                            label = "Hadith Read",
                            value = "${record.hadithStudyCount} Hadiths",
                            accent = MutedGold,
                            modifier = Modifier.weight(1f)
                        )
                        SavedMetricTile(
                            label = "Hadith Memorize",
                            value = "${record.hadithMemoCount} Hadiths",
                            accent = MutedGold,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SavedMetricTile(
                            label = "Tafsir Pages",
                            value = "${record.quranStudyPages} Pages",
                            accent = tafsirAccent,
                            modifier = Modifier.weight(1f)
                        )
                        SavedMetricTile(
                            label = "Tafsir Ayahs",
                            value = "${record.quranMemoPages} Ayahs",
                            accent = tafsirAccent,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudySectionInputGroup(
    title: String,
    accent: Color,
    leftLabel: String,
    leftValue: String,
    leftPlaceholder: String,
    onLeftChange: (String) -> Unit,
    rightLabel: String,
    rightValue: String,
    rightPlaceholder: String,
    onRightChange: (String) -> Unit,
    onDone: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(WarmIvorySubtle)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            fontFamily = IslamicSansFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            letterSpacing = 0.6.sp,
            color = accent
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = leftLabel,
                    fontFamily = IslamicSansFont,
                    fontSize = 11.sp,
                    color = MutedSlateText
                )
                NumericPillField(
                    value = leftValue,
                    onValueChange = onLeftChange,
                    placeholder = leftPlaceholder,
                    onDone = onDone,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = rightLabel,
                    fontFamily = IslamicSansFont,
                    fontSize = 11.sp,
                    color = MutedSlateText
                )
                NumericPillField(
                    value = rightValue,
                    onValueChange = onRightChange,
                    placeholder = rightPlaceholder,
                    onDone = onDone,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun SavedMetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(WarmIvorySubtle)
            .border(1.dp, WarmCardBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            fontFamily = IslamicSansFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 10.5.sp,
            color = accent
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontFamily = IslamicSansFont,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = DarkForestText
        )
    }
}

@Composable
private fun NumericPillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(WarmIvoryBackground)
            .border(1.dp, InputPillBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                fontFamily = IslamicSansFont,
                fontSize = 13.sp,
                color = InputPillPlaceholder
            )
        }
        BasicTextField(
            value = value,
            onValueChange = { input ->
                onValueChange(input.filter { it.isDigit() })
            },
            textStyle = TextStyle(
                fontFamily = IslamicSansFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = DarkForestText
            ),
            singleLine = true,
            cursorBrush = SolidColor(EmeraldMedium),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
