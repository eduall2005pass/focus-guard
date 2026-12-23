package com.focusguard.study.ui

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.study.filter.CoolingOffEvent
import com.focusguard.study.filter.FocusInputFilter
import com.focusguard.study.filter.StudyCoolingOffManager
import com.focusguard.study.filter.StudySiteLockoutManager
import com.focusguard.study.model.ApprovedWebsite
import com.focusguard.study.repository.StudyWebsiteRegistry
import com.focusguard.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Locale

fun isGtcWebsite(site: ApprovedWebsite): Boolean {
    if (site.isPredefined && site.id.equals("gtc", ignoreCase = true)) {
        return true
    }
    val normalizedHost = try {
        android.net.Uri.parse(site.url.trim()).host?.trim()?.lowercase(Locale.US)?.removePrefix("www.")
    } catch (_: Exception) {
        null
    }
    val normalizedDomain = site.domain.trim().lowercase(Locale.US).removePrefix("www.")
    return normalizedHost == "guessthecase.eu.org" &&
        (normalizedDomain.isEmpty() || normalizedDomain == "guessthecase.eu.org")
}

fun formatCoolingOffTime(remainingMillis: Long): String {
    val clamped = remainingMillis.coerceAtLeast(0L)
    val totalMinutes = clamped / 60_000L
    val seconds = (clamped % 60_000L) / 1_000L
    return String.format(Locale.US, "%02d:%02d", totalMinutes, seconds)
}

@Composable
fun StudySitesScreen(
    websiteRegistry: StudyWebsiteRegistry,
    onOpenWebsite: (ApprovedWebsite) -> Unit,
    onOpenTelegram: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var websitesList by remember { mutableStateOf(websiteRegistry.loadWebsites()) }
    val context = LocalContext.current
    var showAddDialog by remember { mutableStateOf(false) }
    var editingSite by remember { mutableStateOf<ApprovedWebsite?>(null) }
    var coolingOffDialogSite by remember { mutableStateOf<ApprovedWebsite?>(null) }

    val coolingOffManager = remember(context) { StudyCoolingOffManager.getInstance(context) }
    var isCoolingOffActive by remember { mutableStateOf(coolingOffManager.isCoolingOffActive()) }
    var remainingMillis by remember { mutableLongStateOf(coolingOffManager.getRemainingMillis()) }

    val siteLockoutManager = remember(context) { StudySiteLockoutManager.getInstance(context) }
    var isSiteLockoutActive by remember { mutableStateOf(siteLockoutManager.isLocked()) }
    var siteLockoutRemainingMillis by remember { mutableLongStateOf(siteLockoutManager.getRemainingMillis()) }
    var siteLockoutReason by remember { mutableStateOf(siteLockoutManager.getLockoutReason()) }

    LaunchedEffect(coolingOffManager, siteLockoutManager) {
        while (true) {
            val active = coolingOffManager.isCoolingOffActive()
            isCoolingOffActive = active
            remainingMillis = if (active) coolingOffManager.getRemainingMillis() else 0L

            val siteLocked = siteLockoutManager.isLocked()
            isSiteLockoutActive = siteLocked
            siteLockoutRemainingMillis = if (siteLocked) siteLockoutManager.getRemainingMillis() else 0L
            siteLockoutReason = if (siteLocked) siteLockoutManager.getLockoutReason() else ""

            if (active || siteLocked) {
                if (showAddDialog) showAddDialog = false
                if (editingSite != null) {
                    editingSite = null
                }
            }
            if (!active) {
                coolingOffDialogSite = null
            }
            delay(1000L)
        }
    }

    val remainingFormatted = formatCoolingOffTime(remainingMillis)
    val gtcWebsite = remember(websitesList) { websitesList.firstOrNull { isGtcWebsite(it) } }

    val filteredWebsites = remember(websitesList, searchQuery) {
        if (searchQuery.isBlank()) websitesList
        else websitesList.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.domain.contains(searchQuery, ignoreCase = true) ||
                (it.note?.contains(searchQuery, ignoreCase = true) == true)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBackground)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Study Resources",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                )
                Text(
                    text = "BoiMate, Medical Contents & Approved Sites",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                )
            }

            Button(
                onClick = {
                    if (!isCoolingOffActive && !isSiteLockoutActive) {
                        showAddDialog = true
                    }
                },
                enabled = !isCoolingOffActive && !isSiteLockoutActive,
                colors = ButtonDefaults.buttonColors(
                    containerColor = GuardGreenContainer,
                    contentColor = GuardGreenText,
                    disabledContainerColor = DarkSurface,
                    disabledContentColor = TextMuted
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Site", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Cooling-Off Active Banner
        if (isCoolingOffActive) {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2B1D0E)),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = SolidColor(Color(0xFFFFB74D).copy(alpha = 0.5f))
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.HourglassEmpty,
                        contentDescription = "Cooling-Off Active",
                        tint = Color(0xFFFFB74D),
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Cooling-Off Active",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFFB74D)
                            )
                        )
                        Text(
                            text = "$remainingFormatted remaining — Only Guess The Case (GTC) is available during cooling-off",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = Color(0xFFFDE68A),
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        )
                    }
                }
            }
        }

        // Study Sites Frequent-Add Lockout Banner (only deleting custom sites allowed)
        if (isSiteLockoutActive) {
            val lockoutFormatted = StudySiteLockoutManager.formatRemainingTime(siteLockoutRemainingMillis)
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2B1215)),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = SolidColor(GuardRed.copy(alpha = 0.6f))
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Study Sites Locked",
                        tint = GuardRedText,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Study Sites Locked · $lockoutFormatted",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                color = GuardRedText
                            )
                        )
                        Text(
                            text = siteLockoutReason.ifBlank {
                                "Too many sites added recently. Only deleting custom sites is allowed until the timer ends."
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = Color(0xFFFCA5A5),
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        )
                    }
                }
            }
        }

        // Search Input
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { input ->
                val hit = FocusInputFilter.explicitHit(input)
                if (hit != null) {
                    val result = coolingOffManager.recordViolation(hit)
                    searchQuery = ""
                    when (result) {
                        is CoolingOffEvent.Warning -> {
                            Toast.makeText(
                                context,
                                "Blocked input cleared (${result.currentAttempts}/10, ${result.remainingUntilLock} left before cooling-off)",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        is CoolingOffEvent.Triggered -> {
                            isCoolingOffActive = true
                            remainingMillis = coolingOffManager.getRemainingMillis()
                            showAddDialog = false
                            editingSite = null
                            Toast.makeText(
                                context,
                                "1-hour cooling-off mode activated.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                } else {
                    searchQuery = input
                }
            },
            placeholder = { Text("Search study sites...", color = TextMuted) },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted)
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted)
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = GuardGreen,
                unfocusedBorderColor = DarkBorder,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary
            )
        )

        // Websites Grid (2 columns)
        // Featured Telegram Web K (Study Mode) Card inside Study Sites
        Card(
            onClick = {
                if (isCoolingOffActive) {
                    Toast.makeText(
                        context,
                        "Cooling-off active (${formatCoolingOffTime(remainingMillis)} left). Only GTC is available.",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    onOpenTelegram()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isCoolingOffActive) DarkSurface.copy(alpha = 0.65f) else DarkSurface
            ),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = SolidColor(if (isCoolingOffActive) DarkBorder else AccentBlue.copy(alpha = 0.45f))
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(
                            if (isCoolingOffActive) DarkSurfaceElevated else AccentBlueContainer,
                            RoundedCornerShape(10.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isCoolingOffActive) Icons.Default.Lock else Icons.Default.Send,
                        contentDescription = null,
                        tint = if (isCoolingOffActive) TextMuted else AccentBlue,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Telegram Web (Study Mode)",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = if (isCoolingOffActive) TextMuted else TextPrimary
                        )
                    )
                    Text(
                        text = if (isCoolingOffActive) {
                            "Locked · ${formatCoolingOffTime(remainingMillis)} remaining"
                        } else {
                            "In-channel search active · Global search & random joins blocked"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.sp,
                            color = if (isCoolingOffActive) GuardAmberText else TextSecondary
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }



        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(filteredWebsites, key = { it.id }) { site ->
                val isGtc = isGtcWebsite(site)
                val isLockedForCoolingOff = isCoolingOffActive && !isGtc
                val isLockedForSiteBurst = isSiteLockoutActive
                val isAnyLocked = isLockedForCoolingOff || isLockedForSiteBurst
                val lockoutFormatted = StudySiteLockoutManager.formatRemainingTime(siteLockoutRemainingMillis)
                StudySiteCard(
                    website = site,
                    isLockedForCoolingOff = isAnyLocked,
                    coolingOffBadgeText = when {
                        isLockedForSiteBurst -> "Locked · $lockoutFormatted"
                        isLockedForCoolingOff -> "Cooling off · $remainingFormatted"
                        else -> null
                    },
                    isGtcAvailableDuringCoolingOff = !isLockedForSiteBurst && isCoolingOffActive && isGtc,
                    onClick = {
                        if (isLockedForSiteBurst) {
                            Toast.makeText(
                                context,
                                "Study Sites locked ($lockoutFormatted remaining) — Only deleting sites is allowed.",
                                Toast.LENGTH_LONG
                            ).show()
                        } else if (isLockedForCoolingOff) {
                            coolingOffDialogSite = site
                        } else {
                            onOpenWebsite(site)
                        }
                    },
                    onLongClick = {
                        if (!isCoolingOffActive && !isSiteLockoutActive) {
                            editingSite = site
                        }
                    },
                    onDelete = if (isCoolingOffActive || site.isPredefined) {
                        null
                    } else {
                        {
                            websiteRegistry.removeWebsite(site.id)
                            websitesList = websiteRegistry.loadWebsites()
                            Toast.makeText(context, "Removed ${site.title}", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
    }

    coolingOffDialogSite?.let { blockedSite ->
        AlertDialog(
            onDismissRequest = { coolingOffDialogSite = null },
            containerColor = DarkSurface,
            textContentColor = TextPrimary,
            icon = {
                Icon(
                    imageVector = Icons.Default.HourglassEmpty,
                    contentDescription = null,
                    tint = Color(0xFFFFB74D),
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "Cooling-Off Active",
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "${blockedSite.title} is temporarily locked during 1-hour cooling-off mode.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        textAlign = TextAlign.Center
                    )
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = DarkBackground),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Time Remaining",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = remainingFormatted,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFFB74D)
                                )
                            )
                        }
                    }
                    Text(
                        text = "Only Guess The Case (GTC) is available during cooling-off.",
                        style = MaterialTheme.typography.bodySmall,
                        color = GuardGreenText,
                        textAlign = TextAlign.Center
                    )
                }
            },
            confirmButton = {
                if (gtcWebsite != null) {
                    Button(
                        onClick = {
                            coolingOffDialogSite = null
                            onOpenWebsite(gtcWebsite)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GuardGreenContainer,
                            contentColor = GuardGreenText
                        )
                    ) {
                        Text("Open GTC", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { coolingOffDialogSite = null }) {
                    Text("Close", color = TextMuted)
                }
            }
        )
    }

    if (showAddDialog && !isCoolingOffActive && !isSiteLockoutActive) {
        AddStudySiteDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { title, url, note ->
                val result = websiteRegistry.addWebsite(title, url, note)
                if (result.isSuccess) {
                    websitesList = websiteRegistry.loadWebsites()
                    showAddDialog = false
                    Toast.makeText(context, "Added ${title.trim()} successfully", Toast.LENGTH_SHORT).show()
                } else {
                    if (siteLockoutManager.isLocked()) {
                        isSiteLockoutActive = true
                        siteLockoutRemainingMillis = siteLockoutManager.getRemainingMillis()
                        siteLockoutReason = siteLockoutManager.getLockoutReason()
                        showAddDialog = false
                    }
                    Toast.makeText(context, result.exceptionOrNull()?.message ?: "Failed to add website", Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    editingSite?.let { target ->
        if (isCoolingOffActive || isSiteLockoutActive) {
            editingSite = null
            return@let
        }
        var editTitle by remember(target.id) { mutableStateOf(target.title) }

        AlertDialog(
            onDismissRequest = { editingSite = null },
            containerColor = DarkSurface,
            title = {
                Text(
                    text = "Rename Website",
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = { Text("Site Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = target.url,
                        onValueChange = {},
                        readOnly = true,
                        enabled = false,
                        label = { Text("Website URL (Locked)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val res = websiteRegistry.updateWebsite(target.id, editTitle, target.url)
                        if (res.isSuccess) {
                            websitesList = websiteRegistry.loadWebsites()
                            editingSite = null
                            Toast.makeText(context, "Updated ${editTitle.trim()}", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(
                                context,
                                res.exceptionOrNull()?.message ?: "Could not update website",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GuardGreen)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold, color = Color.White)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!target.isPredefined) {
                        TextButton(
                            onClick = {
                                websiteRegistry.removeWebsite(target.id)
                                websitesList = websiteRegistry.loadWebsites()
                                editingSite = null
                                Toast.makeText(context, "Removed ${target.title}", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("Delete", color = GuardRedText)
                        }
                    }
                    TextButton(onClick = { editingSite = null }) {
                        Text("Cancel", color = TextMuted)
                    }
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StudySiteCard(
    website: ApprovedWebsite,
    isLockedForCoolingOff: Boolean = false,
    coolingOffBadgeText: String? = null,
    isGtcAvailableDuringCoolingOff: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onDelete: (() -> Unit)? = null
) {
    val borderColor = when {
        isGtcAvailableDuringCoolingOff -> GuardGreen
        isLockedForCoolingOff -> Color(0xFFFFB74D).copy(alpha = 0.35f)
        else -> DarkBorder
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkSurface),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(borderColor)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(145.dp)
            .alpha(if (isLockedForCoolingOff) 0.58f else 1f)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(
                            when (website.id) {
                                "du_portal" -> Color(0xFF064E3B)
                                "boimate" -> Color(0xFF1E3A8A)
                                "medical_contents" -> Color(0xFF065F46)
                                "gtc" -> Color(0xFF7C2D12)
                                "notebooklm" -> Color(0xFF4C1D95)
                                "gemini" -> Color(0xFF1E293B)
                                else -> GuardGreenContainer
                            },
                            RoundedCornerShape(10.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isLockedForCoolingOff) Icons.Default.Lock else getSiteIcon(website.iconName, website.id),
                        contentDescription = null,
                        tint = if (isLockedForCoolingOff) {
                            Color(0xFFFFB74D)
                        } else {
                            when (website.id) {
                                "du_portal" -> Color(0xFFA7F3D0)
                                "boimate" -> Color(0xFF93C5FD)
                                "medical_contents" -> Color(0xFF6EE7B7)
                                "gtc" -> Color(0xFFFDBA74)
                                "notebooklm" -> Color(0xFFD8B4FE)
                                "gemini" -> Color(0xFF93C5FD)
                                else -> GuardGreenText
                            }
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }

                if (isLockedForCoolingOff && coolingOffBadgeText != null) {
                    Box(
                        modifier = Modifier
                            .background(Color(0xFF3A240E), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = coolingOffBadgeText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFFB74D)
                            )
                        )
                    }
                } else if (isGtcAvailableDuringCoolingOff) {
                    Box(
                        modifier = Modifier
                            .background(GuardGreenContainer, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "AVAILABLE",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = GuardGreenText
                            )
                        )
                    }
                } else if (website.isPredefined) {
                    Box(
                        modifier = Modifier
                            .background(GuardGreenContainer.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "OFFICIAL",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = GuardGreenText
                            )
                        )
                    }
                } else if (onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Remove",
                            tint = Color(0xFFFF8A80),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = website.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        fontSize = 13.sp
                    )
                )

                Text(
                    text = website.domain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = if (isLockedForCoolingOff) TextMuted else GuardGreenText,
                        fontSize = 10.sp
                    )
                )

                if (website.note != null) {
                    Text(
                        text = website.note,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = TextMuted,
                            fontSize = 10.sp,
                            lineHeight = 13.sp
                        )
                    )
                }
            }
        }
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
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Add an approved study website or portal. Search engines, social media, and restricted sites are automatically rejected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Website Title") },
                    placeholder = { Text("e.g. Medscape or Osmosis") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL / Domain") },
                    placeholder = { Text("e.g. medscape.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Description / Note (Optional)") },
                    placeholder = { Text("e.g. Clinical references") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank() && url.isNotBlank()) {
                        onAdd(title, url, note.takeIf { it.isNotBlank() })
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = GuardGreen,
                    contentColor = DarkBackground
                ),
                enabled = title.isNotBlank() && url.isNotBlank()
            ) {
                Text("Add Website", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextMuted)
            }
        },
        containerColor = Color(0xFF1C222B),
        textContentColor = TextPrimary
    )
}

private fun getSiteIcon(iconName: String, siteId: String): ImageVector {
    return when {
        siteId == "du_portal" || iconName == "account_balance" -> Icons.Default.AccountBalance
        siteId == "boimate" -> Icons.Default.MenuBook
        siteId == "medical_contents" -> Icons.Default.FolderShared
        siteId == "gtc" -> Icons.Default.MedicalServices
        siteId == "notebooklm" || siteId == "gemini" -> Icons.Default.Psychology
        siteId == "livemcq" -> Icons.Default.Quiz
        siteId == "muslimbangla" -> Icons.Default.Mosque
        siteId == "ihadis" -> Icons.Default.AutoStories
        iconName == "medical_services" -> Icons.Default.MedicalServices
        iconName == "folder_shared" -> Icons.Default.FolderShared
        iconName == "menu_book" -> Icons.Default.MenuBook
        iconName == "psychology" -> Icons.Default.Psychology
        iconName == "quiz" -> Icons.Default.Quiz
        iconName == "mosque" -> Icons.Default.Mosque
        iconName == "auto_stories" -> Icons.Default.AutoStories
        else -> Icons.Default.Language
    }
}
