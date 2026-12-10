package com.focusguard.ui.screens

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.data.model.DeviceOwnerStatus
import com.focusguard.data.model.PolicyEnforcementResult
import com.focusguard.data.security.SecurityPinManager
import com.focusguard.ui.components.EnterSecurityPinDialog
import com.focusguard.policy.AppUsageLimitManager
import com.focusguard.policy.PolicyConfigRepository
import com.focusguard.study.filter.StudyCoolingOffManager
import com.focusguard.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import android.widget.Toast

@Composable
fun StatusScreen(
    status: DeviceOwnerStatus,
    isEnforcing: Boolean,
    lastResult: PolicyEnforcementResult?,
    onEnforceClicked: () -> Unit
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val pinManager = remember(context) { SecurityPinManager(context) }
    var showIrreversibleConfirmationDialog by remember { mutableStateOf(false) }
    var showEnforcePinDialog by remember { mutableStateOf(false) }
    var showAccessibilityPinDialog by remember { mutableStateOf(false) }
    var isStartingBlock by remember { mutableStateOf(false) }

    remember(context) { PolicyConfigRepository.getInstance(context) }
    val livePolicyConfig by PolicyConfigRepository.configFlow.collectAsState()
    val coolingOffThreshold = livePolicyConfig.coolingOffThreshold.coerceAtLeast(1)
    val coolingOffDurationMinutes = livePolicyConfig.coolingOffDurationMinutes.coerceAtLeast(1)

    var recentAttempts by remember { mutableIntStateOf(0) }
    var totalViolations by remember { mutableIntStateOf(0) }
    var isCoolingOffActive by remember { mutableStateOf(false) }
    var remainingMillis by remember { mutableLongStateOf(0L) }

    // Real-time live attempt tracker updating every second off the main thread
    LaunchedEffect(context) {
        while (isActive) {
            val snapshot = withContext(Dispatchers.IO) {
                val mgr = StudyCoolingOffManager.getInstance(context)
                arrayOf<Any>(
                    mgr.getRecentAttemptsCount(),
                    mgr.getTotalViolationsCount(),
                    mgr.isCoolingOffActive(),
                    mgr.getRemainingMillis()
                )
            }
            recentAttempts = snapshot[0] as Int
            totalViolations = snapshot[1] as Int
            isCoolingOffActive = snapshot[2] as Boolean
            remainingMillis = snapshot[3] as Long
            delay(1000L)
        }
    }

    val remainingBeforeLock = (coolingOffThreshold - recentAttempts).coerceAtLeast(0)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Main Protection Status Banner
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (status.isDeviceOwner) DarkSurface else Color(0xFF1E1719)
            ),
            shape = RoundedCornerShape(16.dp),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = SolidColor(
                    if (status.isPolicyPermanentlyLocked) GuardGreen.copy(alpha = 0.8f)
                    else if (status.isDeviceOwner) AccentBlue.copy(alpha = 0.5f)
                    else GuardRed.copy(alpha = 0.5f)
                )
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = if (status.isPolicyPermanentlyLocked) Icons.Default.Lock
                        else if (status.isDeviceOwner) Icons.Default.Shield
                        else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (status.isPolicyPermanentlyLocked) GuardGreen
                        else if (status.isDeviceOwner) AccentBlue
                        else GuardRed,
                        modifier = Modifier.size(32.dp)
                    )
                    Column {
                        Text(
                            text = if (status.isPolicyPermanentlyLocked) "Permanent Restriction Active"
                            else if (status.isDeviceOwner) "Device Owner Provisioned"
                            else "Device Owner Required",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        )
                        Text(
                            text = if (status.isPolicyPermanentlyLocked) "Irreversible • Reversal only via Factory Reset"
                            else if (status.isDeviceOwner) "Ready to lock down device"
                            else "Not provisioned as Device Owner",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = if (status.isPolicyPermanentlyLocked) GuardGreenText else TextSecondary
                            )
                        )
                    }
                }

                if (!status.isDeviceOwner) {
                    Text(
                        text = "Focus Guard requires Device Owner provisioning via ADB or QR provisioning to enforce app allowlists and web restrictions. Visit the Admin tab for instructions.",
                        style = MaterialTheme.typography.bodySmall.copy(color = GuardAmberText),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GuardAmberContainer.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    )
                } else if (status.isPolicyPermanentlyLocked) {
                    Text(
                        text = "Device restrictions are permanently locked. USB debugging (ADB) is disabled. Focus Guard cannot be turned off, modified, or uninstalled. Only a full device factory reset can restore unrestricted access.",
                        style = MaterialTheme.typography.bodySmall.copy(color = GuardGreenText),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GuardGreenContainer.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    )
                }

                Button(
                    onClick = {
                        if (status.isDeviceOwner) {
                            if (!pinManager.isPinSet()) {
                                Toast.makeText(context, "Set a Focus Guard Security PIN first", Toast.LENGTH_SHORT).show()
                            } else {
                                showEnforcePinDialog = true
                            }
                        }
                    },
                    enabled = !isEnforcing && status.isDeviceOwner,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (status.isPolicyPermanentlyLocked) GuardGreenContainer else GuardGreen,
                        contentColor = if (status.isPolicyPermanentlyLocked) GuardGreenText else DarkBackground,
                        disabledContainerColor = DarkSurfaceElevated,
                        disabledContentColor = TextMuted
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    if (isEnforcing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = DarkBackground,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Enforcing Restrictions...")
                    } else {
                        Icon(
                            imageVector = if (status.isPolicyPermanentlyLocked) Icons.Default.Lock else Icons.Default.Shield,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (status.isPolicyPermanentlyLocked) "Re-Assert Permanent Policies"
                            else if (status.isDeviceOwner) "Enforce Irreversible Lock Now"
                            else "Device Owner Required",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Last Enforcement Result Card
        if (lastResult != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Last Enforcement Execution",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatItem(label = "Scanned", value = "${lastResult.totalPackagesScanned}")
                        StatItem(label = "Hidden", value = "${lastResult.packagesHidden}")
                        StatItem(label = "Protected", value = "${lastResult.packagesProtected}")
                    }

                    HorizontalDivider(color = DarkBorder, modifier = Modifier.padding(vertical = 4.dp))

                    Text(
                        text = "Private DNS: ${lastResult.privateDnsStatus}",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary)
                    )

                    if (lastResult.errors.isNotEmpty()) {
                        Text(
                            text = "Errors (${lastResult.errors.size}):",
                            style = MaterialTheme.typography.labelSmall.copy(color = GuardRedText)
                        )
                        lastResult.errors.take(3).forEach { err ->
                            Text(
                                text = "• $err",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = GuardRedText,
                                    fontSize = 11.sp
                                )
                            )
                        }
                    }
                }
            }
        }

        // Live Input Filter & Explicit Block Attempts Card
        // Instant Focus Block (1h / 2h / 3h) — Zero PIN to start, Admin PIN to unlock early
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = DarkSurface),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(
                1.dp,
                if (isCoolingOffActive) GuardAmber.copy(alpha = 0.65f) else DarkBorder
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (isCoolingOffActive) Icons.Default.HourglassBottom else Icons.Default.Timer,
                            contentDescription = null,
                            tint = if (isCoolingOffActive) GuardAmberText else GuardGreenText,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = "Instant Focus Block",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                            )
                            Text(
                                text = if (isCoolingOffActive) {
                                    "Only essential apps & GTC available"
                                } else {
                                    "1-tap lock without PIN · Only Admin Console can turn off early"
                                },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextSecondary,
                                    fontSize = 11.5.sp
                                )
                            )
                        }
                    }
                    if (isCoolingOffActive) {
                        val totalSec = (remainingMillis / 1000L).coerceAtLeast(0L)
                        val hrs = totalSec / 3600L
                        val mins = (totalSec % 3600L) / 60L
                        val secs = totalSec % 60L
                        val countdown = if (hrs > 0L) {
                            String.format("%d:%02d:%02d", hrs, mins, secs)
                        } else {
                            String.format("%02d:%02d", mins, secs)
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = GuardAmberContainer
                        ) {
                            Text(
                                text = countdown,
                                color = GuardAmberText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                if (isCoolingOffActive) {
                    Text(
                        text = "Locked until timer ends. To turn off early, enter Admin Console (⋮ → Safety & System).",
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = GuardAmberText,
                            fontSize = 11.5.sp
                        )
                    )
                } else {
                    val blockOptions = listOf(
                        60 to "1 Hour",
                        120 to "2 Hours",
                        180 to "3 Hours",
                        360 to "6 Hours"
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        blockOptions.chunked(2).forEach { rowOptions ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowOptions.forEach { (mins, label) ->
                            Button(
                                onClick = {
                                    if (isStartingBlock) return@Button
                                    isStartingBlock = true
                                    scope.launch {
                                        val (activated, actualRemaining) = withContext(Dispatchers.IO) {
                                            val mgr = StudyCoolingOffManager.getInstance(context)
                                            mgr.activateManualFocusBlock(mins)
                                            mgr.isCoolingOffActive() to mgr.getRemainingMillis()
                                        }
                                        isCoolingOffActive = activated
                                        remainingMillis = actualRemaining
                                        isStartingBlock = false
                                        if (activated) {
                                            Toast.makeText(
                                                context,
                                                "Instant Focus Block active for $label (only essential apps & GTC available).",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Could not activate Instant Focus Block. Please try again.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                },
                                enabled = !isStartingBlock,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = GuardGreenContainer,
                                    contentColor = GuardGreenText
                                ),
                                contentPadding = PaddingValues(vertical = 10.dp)
                            ) {
                                Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                                }
                            }
                        }
                    }
                }
            }
        }



        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = DarkSurface),
            shape = RoundedCornerShape(14.dp),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = SolidColor(
                    if (isCoolingOffActive) GuardRed.copy(alpha = 0.7f)
                    else if (recentAttempts > 0) GuardAmber.copy(alpha = 0.7f)
                    else GuardGreen.copy(alpha = 0.3f)
                )
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(
                                if (isCoolingOffActive) GuardRedContainer
                                else if (recentAttempts > 0) GuardAmberContainer
                                else GuardGreenContainer,
                                RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isCoolingOffActive) Icons.Default.Warning else Icons.Default.Shield,
                            contentDescription = null,
                            tint = if (isCoolingOffActive) GuardRedText
                            else if (recentAttempts > 0) GuardAmberText
                            else GuardGreenText,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Live Block Monitor",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(
                                        if (isCoolingOffActive) GuardRed
                                        else if (recentAttempts > 0) GuardAmber
                                        else GuardGreen,
                                        RoundedCornerShape(4.dp)
                                    )
                            )
                        }
                        Text(
                            text = "Real-time input safety monitor (10-minute window)",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.sp,
                                color = TextMuted
                            )
                        )
                    }
                }

                // Two Metric Boxes: Recent Attempts vs Total Blocked
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = DarkBackground),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "10m Triggers",
                                style = MaterialTheme.typography.labelSmall.copy(color = TextMuted)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "$recentAttempts / $coolingOffThreshold",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCoolingOffActive || recentAttempts >= (coolingOffThreshold / 2).coerceAtLeast(1)) GuardRedText
                                    else if (recentAttempts > 0) GuardAmberText
                                    else GuardGreenText
                                )
                            )
                            Text(
                                text = if (recentAttempts == 0) "All Clear" else "$remainingBeforeLock left before lock",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 10.sp,
                                    color = TextMuted
                                )
                            )
                        }
                    }

                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = DarkBackground),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Total Blocked",
                                style = MaterialTheme.typography.labelSmall.copy(color = TextMuted)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "$totalViolations",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF60A5FA)
                                )
                            )
                            Text(
                                text = "All-time filter log",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 10.sp,
                                    color = TextMuted
                                )
                            )
                        }
                    }
                }

                // Progress Bar toward cooling-off threshold
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { (recentAttempts / coolingOffThreshold.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = if (isCoolingOffActive || recentAttempts >= ((coolingOffThreshold * 7) / 10).coerceAtLeast(1)) GuardRed
                        else if (recentAttempts >= ((coolingOffThreshold * 3) / 10).coerceAtLeast(1)) GuardAmber
                        else GuardGreen,
                        trackColor = DarkBorder
                    )
                }

                // Dynamic Status Notice
                if (isCoolingOffActive) {
                    val remainingMinutes = ((remainingMillis + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GuardRedContainer.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "Cooling-off mode active ($remainingMinutes min remaining). Only essential apps are available.",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.sp,
                                color = GuardRedText,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                } else if (recentAttempts > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GuardAmberContainer.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "Warning: $recentAttempts blocked inputs in the last 10 minutes. Reaching $coolingOffThreshold triggers a $coolingOffDurationMinutes-minute cooling-off lock.",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.sp,
                                color = GuardAmberText
                            )
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GuardGreenContainer.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "Device input filter active & clear: no blocked inputs in the last 10 minutes.",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.sp,
                                color = GuardGreenText
                            )
                        )
                    }
                }
            }
        }

        // Daily App Usage Limits Card
        DailyAppLimitsStatusCard(context = context)

        // Collapsible Protection Rules Section
        var rulesExpanded by remember { mutableStateOf(false) }
        val ruleStates = remember(status) {
            listOf(
                status.isDeviceOwner,
                status.isAdbDebuggingBlocked,
                status.baselinePackageCount > 0,
                status.isPolicyPermanentlyLocked,
                status.isPrivateDnsLocked || status.privateDnsHost != null,
                status.isVpnRestricted,
                status.isUninstallBlocked,
                status.isUnknownSourcesBlocked,
                status.isSafeBootDisallowed,
                isAccessibilityServiceEnabled(context)
            )
        }
        val activeRulesCount = ruleStates.count { it }
        val totalRulesCount = ruleStates.size

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { rulesExpanded = !rulesExpanded },
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSurface),
            border = BorderStroke(1.dp, DarkBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = GuardGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Protection Rules",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        )
                        Text(
                            text = "$activeRulesCount / $totalRulesCount Active • Tap to ${if (rulesExpanded) "hide" else "expand"}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.5.sp,
                                color = TextSecondary
                            )
                        )
                    }
                }
                Icon(
                    imageVector = if (rulesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (rulesExpanded) "Collapse" else "Expand",
                    tint = TextSecondary
                )
            }
        }

        AnimatedVisibility(visible = rulesExpanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SubsystemStatusItem(
                    icon = Icons.Default.AdminPanelSettings,
                    title = "Device Policy Controller (DPC)",
                    subtitle = if (status.isDeviceOwner) "Fully Managed Device Owner" else "Inactive (Requires ADB)",
                    isActive = status.isDeviceOwner
                )

                SubsystemStatusItem(
                    icon = Icons.Default.Terminal,
                    title = "ADB & USB Debugging Access",
                    subtitle = if (status.isAdbDebuggingBlocked) "Permanently Disabled (DISALLOW_DEBUGGING_FEATURES)" else "Active (Will be blocked upon enforcement)",
                    isActive = status.isAdbDebuggingBlocked
                )

                SubsystemStatusItem(
                    icon = Icons.Default.Fingerprint,
                    title = "Cryptographic App Baseline",
                    subtitle = if (status.baselinePackageCount > 0) "${status.baselinePackageCount} pre-existing packages baseline-verified (SHA-256)" else "Baseline ready to record upon enforcement",
                    isActive = status.baselinePackageCount > 0
                )

                SubsystemStatusItem(
                    icon = Icons.Default.Shop,
                    title = "Samsung Galaxy Store & Updates",
                    subtitle = "UI Browsing Isolated • Samsung Background Service Updates Active",
                    isActive = status.isPolicyPermanentlyLocked
                )

                SubsystemStatusItem(
                    icon = Icons.Default.SystemUpdate,
                    title = "Samsung OTA & Security Updates",
                    subtitle = "Automatic OTA Updates Enforced (System services preserved)",
                    isActive = status.isPolicyPermanentlyLocked
                )

                SubsystemStatusItem(
                    icon = Icons.Default.Dns,
                    title = "Global Private DNS (DoT)",
                    subtitle = if (status.privateDnsHost != null) "Locked to ${status.privateDnsHost}" else PolicyConfigRepository.cachedConfig.privateDnsHost,
                    isActive = status.isPrivateDnsLocked || status.privateDnsHost != null
                )

                SubsystemStatusItem(
                    icon = Icons.Default.VpnKeyOff,
                    title = "VPN & Proxy Restrictions",
                    subtitle = if (status.isVpnRestricted) "VPN bypass blocked (DISALLOW_CONFIG_VPN)" else "Configurable",
                    isActive = status.isVpnRestricted
                )

                SubsystemStatusItem(
                    icon = Icons.Default.Lock,
                    title = "App Tamper Protection",
                    subtitle = if (status.isUninstallBlocked) "Focus Guard uninstall locked & protected" else "Unlocked",
                    isActive = status.isUninstallBlocked
                )

                SubsystemStatusItem(
                    icon = Icons.Default.InstallMobile,
                    title = "Sideloading Block",
                    subtitle = if (status.isUnknownSourcesBlocked) "Unknown APK install disallowed" else "Allowed",
                    isActive = status.isUnknownSourcesBlocked
                )

                SubsystemStatusItem(
                    icon = Icons.Default.RestartAlt,
                    title = "Safe Boot Restriction",
                    subtitle = if (status.isSafeBootDisallowed) "Safe Mode bypass blocked" else "Allowed",
                    isActive = status.isSafeBootDisallowed
                )

                SubsystemStatusItem(
                    icon = Icons.AutoMirrored.Filled.Chat,
                    title = "Device Input & Safety Guard",
                    subtitle = if (isAccessibilityServiceEnabled(context))
                        "Active • $recentAttempts/$coolingOffThreshold attempts in 10m • $totalViolations total blocked"
                    else "Inactive (Enable in Accessibility Settings)",
                    isActive = isAccessibilityServiceEnabled(context),
                    actionText = if (!isAccessibilityServiceEnabled(context)) "Enable in Settings" else null,
                    onAction = {
                        if (!pinManager.isPinSet()) {
                            Toast.makeText(context, "Set a Focus Guard Security PIN first", Toast.LENGTH_SHORT).show()
                        } else {
                            showAccessibilityPinDialog = true
                        }
                    }
                )
            }
        }
    }

    if (showIrreversibleConfirmationDialog) {
        AlertDialog(
            onDismissRequest = { showIrreversibleConfirmationDialog = false },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = GuardRed)
                    Text("Permanent Restriction Lock", color = TextPrimary, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "WARNING: THIS ACTION CANNOT BE REVERSED FROM THIS PHONE OR VIA A COMPUTER.",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = GuardRedText
                        )
                    )
                    Text(
                        "Once you confirm:\n" +
                                "• USB Debugging (ADB) will be permanently shut off.\n" +
                                "• Focus Guard cannot be uninstalled or turned off.\n" +
                                "• App data/cache clearing, disabling, and force-stopping from Settings will be blocked across apps.\n" +
                                "• Browsers, social media, and unapproved apps will be hidden.\n" +
                                "• Private DNS will be enforced to ${livePolicyConfig.privateDnsHost}.\n" +
                                "• Sideloading APKs will be blocked.\n\n" +
                                "The ONLY escape route to remove these restrictions is a full device Factory Reset.",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary, fontSize = 12.sp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showIrreversibleConfirmationDialog = false
                        onEnforceClicked()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GuardRed,
                        contentColor = TextPrimary
                    )
                ) {
                    Text("Lock & Enforce Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { showIrreversibleConfirmationDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = DarkSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (showEnforcePinDialog) {
        EnterSecurityPinDialog(
            pinManager = pinManager,
            onPinVerified = {
                showEnforcePinDialog = false
                showIrreversibleConfirmationDialog = true
            },
            onCancel = { showEnforcePinDialog = false }
        )
    }

    if (showAccessibilityPinDialog) {
        EnterSecurityPinDialog(
            pinManager = pinManager,
            onPinVerified = {
                showAccessibilityPinDialog = false
                try {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (e: Exception) {
                    Toast.makeText(
                        context,
                        "Unable to open Accessibility Settings: ${e.message ?: "Unavailable"}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onCancel = { showAccessibilityPinDialog = false }
        )
    }
}

@Composable
private fun DailyAppLimitsStatusCard(context: Context) {
    val usageManager = remember(context) { AppUsageLimitManager(context) }
    val liveConfig by PolicyConfigRepository.configFlow.collectAsState()

    val appEntries = remember(liveConfig.dailyLimitsMinutes) {
        liveConfig.dailyLimitsMinutes.keys
            .filter { it != "com.whatsapp.w4b" }
            .map { pkg ->
                val label = try {
                    val info = context.packageManager.getApplicationInfo(pkg, 0)
                    context.packageManager.getApplicationLabel(info).toString()
                } catch (_: Exception) {
                    AppUsageLimitManager.getDisplayName(pkg)
                }
                pkg to label
            }
    }

    var usageByPackage by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }

    LaunchedEffect(appEntries) {
        while (isActive) {
            val freshUsage = withContext(Dispatchers.IO) {
                appEntries.associate { (pkg, _) ->
                    val usage = try {
                        usageManager.getTodayUsageMillis(pkg)
                    } catch (_: Exception) {
                        0L
                    }
                    pkg to usage
                }
            }
            usageByPackage = freshUsage
            delay(15_000L)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DarkSurface),
        border = BorderStroke(1.dp, DarkBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Daily App Limits",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                )
                Text(
                    text = "Resets at 12:00 AM",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                )
            }

            appEntries.forEach { (pkg, name) ->
                val limitMins = AppUsageLimitManager.getLimitMinutes(pkg)
                val limitMillis = AppUsageLimitManager.getLimitMillis(pkg).coerceAtLeast(1L)
                val usedMillis = usageByPackage[pkg] ?: 0L
                val remainingMillis = (limitMillis - usedMillis).coerceAtLeast(0L)
                val remainingMins = (remainingMillis / 60000L).toInt()
                val usedFraction = (usedMillis.toFloat() / limitMillis.toFloat()).coerceIn(0f, 1f)
                val isExceeded = remainingMillis <= 0L

                val limitFormatted = if (limitMins >= 60) {
                    val h = limitMins / 60
                    val m = limitMins % 60
                    if (m > 0) "${h}h ${m}m" else "${h}h"
                } else {
                    "${limitMins}m"
                }

                val remainingFormatted = when {
                    isExceeded -> "Limit reached"
                    remainingMins >= 60 -> {
                        val h = remainingMins / 60
                        val m = remainingMins % 60
                        if (m > 0) "${h}h ${m}m left" else "${h}h left"
                    }
                    else -> "${remainingMins}m left"
                }

                val barColor = when {
                    isExceeded -> GuardRed
                    remainingMins <= 15 -> Color(0xFFF59E0B)
                    else -> GuardGreen
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        )
                        Text(
                            text = "$remainingFormatted  /  $limitFormatted",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (isExceeded) GuardRedText else TextSecondary
                            )
                        )
                    }

                    LinearProgressIndicator(
                        progress = { 1f - usedFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = barColor,
                        trackColor = DarkBackground
                    )
                }
            }
        }
    }
}

@Composable
private fun StatItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                color = GuardGreenText
            )
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(color = TextMuted)
        )
    }
}

@Composable
private fun SubsystemStatusItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isActive: Boolean,
    actionText: String? = null,
    onAction: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DarkSurface),
        shape = RoundedCornerShape(12.dp),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(DarkBorder)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isActive) GuardGreenContainer.copy(alpha = 0.5f) else DarkSurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isActive) GuardGreenText else TextMuted,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary),
                    fontSize = 12.sp
                )
            }

            if (actionText != null && onAction != null) {
                TextButton(onClick = onAction) {
                    Text(text = actionText, style = MaterialTheme.typography.labelSmall.copy(color = AccentBlue))
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (isActive) GuardGreen else TextMuted)
                )
            }
        }
    }
}

private fun isAccessibilityServiceEnabled(context: Context): Boolean {
    // 1. Direct query to AccessibilityManager for active registered service
    val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    val isRunning = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        ?.any { it.resolveInfo.serviceInfo.packageName == context.packageName } == true
    if (isRunning) return true

    // 2. Fallback check via secure settings string
    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false

    val fullComponent = "${context.packageName}/com.focusguard.accessibility.WhatsAppCommunityAccessibilityService"
    val shortComponent = "${context.packageName}/.accessibility.WhatsAppCommunityAccessibilityService"
    return enabledServices.contains(fullComponent) ||
            enabledServices.contains(shortComponent) ||
            enabledServices.contains(context.packageName)
}
