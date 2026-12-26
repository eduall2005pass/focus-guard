package com.focusguard.essentials.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.accessibility.WhatsAppCommunityAccessibilityService
import com.focusguard.essentials.ui.theme.*
import com.focusguard.filter.AddFilterResult
import com.focusguard.filter.CustomBlockedFilterRepository

@Composable
fun ExplicitFilterCard(
    modifier: Modifier = Modifier,
    customFilterRepository: CustomBlockedFilterRepository? = null
) {
    val context = LocalContext.current
    val actualRepo = customFilterRepository ?: remember(context) { CustomBlockedFilterRepository(context) }
    var blockedKeywordCount by remember(actualRepo) { mutableIntStateOf(actualRepo.getTotalKeywordCount()) }
    var customKeywordCount by remember(actualRepo) { mutableIntStateOf(actualRepo.getCustomKeywordCount()) }

    var showAddKeywordDialog by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = WarmIvorySurface),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = androidx.compose.ui.graphics.SolidColor(WarmCardBorder)
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(Color(0xFF381522), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Shield,
                        contentDescription = null,
                        tint = Color(0xFFF472B6),
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Explicit Filter & Blocklist",
                        fontFamily = IslamicSerifFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = DarkForestText
                    )
                    Text(
                        text = "Filtered items are kept hidden for privacy",
                        fontFamily = IslamicSansFont,
                        fontSize = 11.sp,
                        color = MutedSlateText
                    )
                }
            }

            // Metric Counters
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Blocked Keywords Metric
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = WarmIvorySubtle),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Blocked Keywords",
                            fontFamily = IslamicSansFont,
                            style = MaterialTheme.typography.labelSmall.copy(color = MutedSlateText)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "$blockedKeywordCount",
                            fontFamily = IslamicSansFont,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFF8A80)
                            )
                        )
                        if (customKeywordCount > 0) {
                            Text(
                                text = "Custom: $customKeywordCount",
                                fontFamily = IslamicSansFont,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp, color = SubtleGrayText)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { showAddKeywordDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DarkForestText),
                    border = ButtonDefaults.outlinedButtonBorder.copy(
                        brush = androidx.compose.ui.graphics.SolidColor(SageGreenBorder)
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp), tint = Color(0xFFFF8A80))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Keyword", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    // Add Blocked Keyword Dialog
    if (showAddKeywordDialog) {
        DisposableEffect(Unit) {
            WhatsAppCommunityAccessibilityService.enterFilterEntryDialog()
            onDispose {
                WhatsAppCommunityAccessibilityService.exitFilterEntryDialog()
            }
        }
        var newKeyword by remember { mutableStateOf("") }
        var keywordError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showAddKeywordDialog = false },
            icon = { Icon(Icons.Default.Shield, contentDescription = null, tint = Color(0xFFFF8A80)) },
            title = {
                Text(
                    text = "Add Blocked Keyword",
                    fontFamily = IslamicSerifFont,
                    fontWeight = FontWeight.Bold,
                    color = DarkForestText
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter a keyword to block from typing or search. Once added, it is permanently filtered and cannot be removed from the app.",
                        fontFamily = IslamicSansFont,
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedSlateText
                    )
                    OutlinedTextField(colors = essentialsFieldColors(),
                        value = newKeyword,
                        onValueChange = {
                            newKeyword = it
                            keywordError = null
                        },
                        label = { Text("Blocked keyword") },
                        placeholder = { Text("e.g. offensive word") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    keywordError?.let { errorMsg ->
                        Text(
                            text = errorMsg,
                            color = if (errorMsg.contains("Already")) Color(0xFFFFB74D) else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val result = actualRepo.addKeyword(newKeyword)
                        when (result) {
                            is AddFilterResult.AlreadyExists -> {
                                keywordError = result.message
                                Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                            }
                            is AddFilterResult.Error -> {
                                keywordError = result.message
                            }
                            is AddFilterResult.Success -> {
                                blockedKeywordCount = actualRepo.getTotalKeywordCount()
                                customKeywordCount = actualRepo.getCustomKeywordCount()
                                showAddKeywordDialog = false
                                Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DeepEmerald),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Block Permanently", color = Color(0xFFF3F7F5))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddKeywordDialog = false }) {
                    Text("Cancel", color = MutedSlateText)
                }
            },
            containerColor = EssentialsDialogSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }
}
