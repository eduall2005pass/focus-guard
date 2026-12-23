package com.focusguard.essentials.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.essentials.ui.theme.*
import com.focusguard.study.filter.StudyCoolingOffManager
import com.focusguard.study.filter.StudySiteLockoutManager
import com.focusguard.study.model.ApprovedWebsite
import com.focusguard.study.repository.StudyWebsiteRegistry
import com.focusguard.study.ui.formatCoolingOffTime
import com.focusguard.study.ui.isGtcWebsite
import kotlinx.coroutines.delay

@Composable
fun StudyResourcesCard(
    modifier: Modifier = Modifier,
    websiteRegistry: StudyWebsiteRegistry? = null,
    onOpenWebsite: (ApprovedWebsite) -> Unit,
    onOpenAllSites: () -> Unit
) {
    val context = LocalContext.current
    val actualRegistry = websiteRegistry ?: remember(context) { StudyWebsiteRegistry(context) }
    val coolingOffManager = remember(context) { StudyCoolingOffManager.getInstance(context) }
    val siteLockoutManager = remember(context) { StudySiteLockoutManager.getInstance(context) }
    var websitesList by remember(actualRegistry) { mutableStateOf(actualRegistry.loadWebsites()) }
    var showAddDialog by remember { mutableStateOf(false) }
    var isCoolingOffActive by remember { mutableStateOf(coolingOffManager.isCoolingOffActive()) }
    var remainingMillis by remember { mutableLongStateOf(coolingOffManager.getRemainingMillis()) }
    var isSiteLockoutActive by remember { mutableStateOf(siteLockoutManager.isLocked()) }
    var siteLockoutRemainingMillis by remember { mutableLongStateOf(siteLockoutManager.getRemainingMillis()) }

    LaunchedEffect(coolingOffManager, siteLockoutManager) {
        while (true) {
            val active = coolingOffManager.isCoolingOffActive()
            isCoolingOffActive = active
            remainingMillis = if (active) coolingOffManager.getRemainingMillis() else 0L

            val siteLocked = siteLockoutManager.isLocked()
            isSiteLockoutActive = siteLocked
            siteLockoutRemainingMillis = if (siteLocked) siteLockoutManager.getRemainingMillis() else 0L

            if ((active || siteLocked) && showAddDialog) {
                showAddDialog = false
            }
            delay(1000L)
        }
    }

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
                        .background(SageGreenLight, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.School,
                        contentDescription = null,
                        tint = DeepEmerald,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Study Resources & Approved Sites",
                        fontFamily = IslamicSerifFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = DarkForestText
                    )
                    Text(
                        text = when {
                            isSiteLockoutActive -> "Study Sites locked (${StudySiteLockoutManager.formatRemainingTime(siteLockoutRemainingMillis)}) · Delete only"
                            isCoolingOffActive -> "Cooling-off active (${formatCoolingOffTime(remainingMillis)}) · Only GTC available"
                            else -> "${websitesList.size} approved study portals · DU Services, BoiMate, GTC"
                        },
                        fontFamily = IslamicSansFont,
                        fontSize = 11.sp,
                        color = if (isSiteLockoutActive) Color(0xFFDC2626) else if (isCoolingOffActive) Color(0xFFD97706) else MutedSlateText
                    )
                }
            }

            // Quick Resource Grid (Top 4 resources)
            val previewWebsites = websitesList.take(4)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                previewWebsites.chunked(2).forEach { rowSites ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowSites.forEach { site ->
                            val isLockedForCoolingOff = (isCoolingOffActive && !isGtcWebsite(site)) || isSiteLockoutActive
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .alpha(if (isLockedForCoolingOff) 0.58f else 1f)
                                    .background(WarmIvorySubtle)
                                    .border(0.8.dp, SageGreenBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (siteLockoutManager.isLocked()) {
                                            val remaining = StudySiteLockoutManager.formatRemainingTime(siteLockoutManager.getRemainingMillis())
                                            Toast.makeText(
                                                context,
                                                "Study Sites locked ($remaining remaining) — Only deleting sites is allowed.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                            onOpenAllSites()
                                        } else if (coolingOffManager.isCoolingOffActive() && !isGtcWebsite(site)) {
                                            val remaining = formatCoolingOffTime(coolingOffManager.getRemainingMillis())
                                            Toast.makeText(
                                                context,
                                                "Cooling-off active ($remaining remaining) — Only Guess The Case (GTC) is available",
                                                Toast.LENGTH_LONG
                                            ).show()
                                            onOpenAllSites()
                                        } else {
                                            onOpenWebsite(site)
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isLockedForCoolingOff) Icons.Default.Lock else getSiteIcon(site.iconName),
                                        contentDescription = null,
                                        tint = if (isLockedForCoolingOff) Color(0xFFD97706) else SageGreen,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = site.title,
                                            fontFamily = IslamicSansFont,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            color = DarkForestText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isLockedForCoolingOff) {
                                                "Cooling off · ${formatCoolingOffTime(remainingMillis)}"
                                            } else {
                                                site.domain
                                            },
                                            fontFamily = IslamicSansFont,
                                            fontSize = 10.sp,
                                            color = if (isLockedForCoolingOff) Color(0xFFD97706) else SubtleGrayText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                        if (rowSites.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // Action Buttons (Open All Sites & Add Site)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onOpenAllSites,
                    colors = ButtonDefaults.buttonColors(containerColor = DeepEmerald),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("View All Sites", color = Color(0xFFF3F7F5), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = {
                        if (siteLockoutManager.isLocked()) {
                            isSiteLockoutActive = true
                            siteLockoutRemainingMillis = siteLockoutManager.getRemainingMillis()
                            val remaining = StudySiteLockoutManager.formatRemainingTime(siteLockoutRemainingMillis)
                            Toast.makeText(
                                context,
                                "Study Sites locked ($remaining remaining) — Adding sites is disabled",
                                Toast.LENGTH_LONG
                            ).show()
                        } else if (coolingOffManager.isCoolingOffActive()) {
                            isCoolingOffActive = true
                            remainingMillis = coolingOffManager.getRemainingMillis()
                            val remaining = formatCoolingOffTime(remainingMillis)
                            Toast.makeText(
                                context,
                                "Cooling-off active ($remaining remaining) — Adding sites is disabled",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            showAddDialog = true
                        }
                    },
                    enabled = !isCoolingOffActive && !isSiteLockoutActive,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DarkForestText),
                    border = ButtonDefaults.outlinedButtonBorder.copy(
                        brush = androidx.compose.ui.graphics.SolidColor(SageGreenBorder)
                    )
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp), tint = DeepEmerald)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Site", fontSize = 12.sp)
                }
            }
        }
    }

    if (showAddDialog && !isCoolingOffActive && !isSiteLockoutActive) {
        AddStudySiteDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { title, url, note ->
                if (coolingOffManager.isCoolingOffActive()) {
                    isCoolingOffActive = true
                    remainingMillis = coolingOffManager.getRemainingMillis()
                    showAddDialog = false
                    val remaining = formatCoolingOffTime(remainingMillis)
                    Toast.makeText(
                        context,
                        "Cooling-off active ($remaining remaining) — Adding sites is disabled",
                        Toast.LENGTH_LONG
                    ).show()
                    return@AddStudySiteDialog
                }
                val result = actualRegistry.addWebsite(title, url, note)
                if (result.isSuccess) {
                    websitesList = actualRegistry.loadWebsites()
                    showAddDialog = false
                    Toast.makeText(context, "$title added successfully", Toast.LENGTH_SHORT).show()
                } else {
                    if (siteLockoutManager.isLocked()) {
                        isSiteLockoutActive = true
                        siteLockoutRemainingMillis = siteLockoutManager.getRemainingMillis()
                        showAddDialog = false
                    }
                    val errMsg = result.exceptionOrNull()?.message ?: "Could not add site"
                    Toast.makeText(context, errMsg, Toast.LENGTH_LONG).show()
                }
            }
        )
    }
}

@Composable
private fun AddStudySiteDialog(
    onDismiss: () -> Unit,
    onAdd: (String, String, String?) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Add Educational Website",
                fontFamily = IslamicSerifFont,
                fontWeight = FontWeight.Bold,
                color = DarkForestText
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Add an approved study website. Social media and restricted sites remain automatically blocked.",
                    fontFamily = IslamicSansFont,
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedSlateText
                )

                OutlinedTextField(colors = essentialsFieldColors(),
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Website Title") },
                    placeholder = { Text("e.g. BoiMate or Medscape") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(colors = essentialsFieldColors(),
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL / Domain") },
                    placeholder = { Text("e.g. boimate.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(colors = essentialsFieldColors(),
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note / Category (Optional)") },
                    placeholder = { Text("e.g. Islamic & Academic Books") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank() && url.isNotBlank()) {
                        onAdd(title.trim(), url.trim(), note.trim().ifBlank { null })
                    }
                },
                enabled = title.isNotBlank() && url.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = DeepEmerald),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Add", color = Color(0xFFF3F7F5))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MutedSlateText)
            }
        },
        containerColor = EssentialsDialogSurface,
        shape = RoundedCornerShape(16.dp)
    )
}

private fun getSiteIcon(iconName: String): ImageVector {
    return when (iconName) {
        "account_balance" -> Icons.Default.AccountBalance
        "menu_book" -> Icons.Default.MenuBook
        "medical_services" -> Icons.Default.MedicalServices
        "psychology" -> Icons.Default.Psychology
        "folder_shared" -> Icons.Default.FolderShared
        "auto_stories" -> Icons.Default.AutoStories
        "quiz" -> Icons.Default.Quiz
        "science" -> Icons.Default.Science
        "biotech" -> Icons.Default.Biotech
        else -> Icons.Default.Public
    }
}
