package com.focusguard.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.focusguard.accessibility.WhatsAppCommunityAccessibilityService
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.data.repository.ApprovedAppRegistry
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.policy.AppUsageLimitManager
import com.focusguard.policy.DowntimeScheduler
import com.focusguard.policy.HighRiskHourGuard
import com.focusguard.policy.PolicyConfig
import com.focusguard.policy.PolicyConfigRepository
import com.focusguard.study.filter.AddFilterResult
import com.focusguard.study.filter.CustomBlockedFilterRepository
import com.focusguard.study.filter.StudyCoolingOffManager
import com.focusguard.study.model.ApprovedWebsite
import com.focusguard.study.repository.StudyWebsiteRegistry
import com.focusguard.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class AdminTab(val title: String) {
    APPS("Apps & Installs"),
    TIMERS("App Timers"),
    DOWNTIME("Downtime"),
    WEBSITES("Websites"),
    SAFETY("Safety & System")
}

private data class ScannedApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val isProtected: Boolean
)

private fun formatMinutesLabel(mins: Int): String {
    if (mins >= 60) {
        val h = mins / 60
        val m = mins % 60
        return if (m > 0) "${h}h ${m}m" else "${h}h"
    }
    return "${mins}m"
}

private fun formatTime24(hour: Int, minute: Int): String {
    val amPm = if (hour >= 12) "PM" else "AM"
    val h12 = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    return String.format(Locale.US, "%d:%02d %s", h12, minute, amPm)
}

@Composable
fun AdminConsoleDialog(
    dpcController: DevicePolicyController,
    onChangePin: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val policyRepo = remember(context) { PolicyConfigRepository.getInstance(context) }
    val websiteRegistry = remember(context) { StudyWebsiteRegistry(context) }

    var draft by remember { mutableStateOf(policyRepo.getConfig()) }
    var highRiskLockEnabled by remember {
        HighRiskHourGuard.ensureLoaded(context)
        mutableStateOf(HighRiskHourGuard.isEnabled())
    }
    val highRiskLockedHours = remember(highRiskLockEnabled) {
        HighRiskHourGuard.ensureLoaded(context)
        HighRiskHourGuard.getLockedHours().sorted()
    }
    var selectedTab by remember { mutableStateOf(AdminTab.APPS) }
    var isSaving by remember { mutableStateOf(false) }

    var scannedApps by remember { mutableStateOf<List<ScannedApp>>(emptyList()) }
    var isScanning by remember { mutableStateOf(true) }

    var isParentalBlocked by remember { mutableStateOf(dpcController.isParentalControlAccessBlocked()) }
    var isResetBlocked by remember { mutableStateOf(dpcController.isFactoryResetBlocked()) }
    var isAdbBlocked by remember { mutableStateOf(dpcController.isAdbDebuggingBlocked()) }

    var showTimerAppPicker by remember { mutableStateOf(false) }
    var showDowntimeAppPicker by remember { mutableStateOf(false) }

    fun rescanApps() {
        isScanning = true
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                scanInstalledApps(context, dpcController)
            }
            scannedApps = list
            isScanning = false
        }
    }

    fun saveAndApply(dismissAfter: Boolean = false) {
        if (isSaving) return
        isSaving = true
        val currentDraft = draft
        val currentHighRiskLock = highRiskLockEnabled
        val labelByPkg = scannedApps.associate { it.packageName to it.label }
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    policyRepo.saveConfig(currentDraft)
                    val approvedRegistry = ApprovedAppRegistry(context)
                    val allowlistRepo = AllowlistRepository(context)
                    for (pkg in currentDraft.allowedOverrides) {
                        approvedRegistry.addApprovedPackage(pkg, displayName = labelByPkg[pkg])
                        allowlistRepo.addCustomAllowedPackage(pkg)
                    }
                    for (pkg in currentDraft.blockedOverrides) {
                        allowlistRepo.removeCustomAllowedPackage(pkg)
                    }
                    HighRiskHourGuard.setEnabled(context, currentHighRiskLock)
                    DowntimeScheduler.scheduleNextTransitions(context)
                    dpcController.enforcePlayStoreSchedulePolicy()
                    if (dpcController.isDeviceOwner()) {
                        val customAllowed = try {
                            allowlistRepo.customAllowedPackagesFlow.first()
                        } catch (_: Exception) {
                            emptySet()
                        } + currentDraft.allowedOverrides
                        dpcController.enforceAllPolicies(customAllowed)
                        for (pkg in currentDraft.allowedOverrides) {
                            dpcController.evaluatePackage(pkg, customAllowed)
                        }
                    }
                }
                Toast.makeText(context, "All policies saved & applied.", Toast.LENGTH_SHORT).show()
                if (dismissAfter) {
                    onDismiss()
                }
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    "Failed to apply policies: ${e.message ?: "Unknown error"}",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isSaving = false
            }
        }
    }

    fun handleLockAndDismiss() {
        if (isSaving) return
        if (draft != policyRepo.getConfig()) {
            saveAndApply(dismissAfter = true)
        } else {
            onDismiss()
        }
    }

    fun persistTimerChangeAndEvaluate(
        pkg: String,
        updatedLimits: Map<String, Int>,
        resetUsage: Boolean = false,
        onApplied: () -> Unit = {}
    ) {
        draft = draft.copy(dailyLimitsMinutes = updatedLimits)
        scope.launch {
            withContext(Dispatchers.IO) {
                val liveConfig = policyRepo.getConfig()
                policyRepo.saveConfig(liveConfig.copy(dailyLimitsMinutes = updatedLimits))
                if (resetUsage) {
                    AppUsageLimitManager(context).resetTodayUsage(pkg)
                }
                if (dpcController.isDeviceOwner()) {
                    val customAllowed = try {
                        AllowlistRepository(context).customAllowedPackagesFlow.first()
                    } catch (_: Exception) {
                        emptySet()
                    }
                    dpcController.evaluatePackage(pkg, customAllowed)
                }
            }
            onApplied()
        }
    }

    LaunchedEffect(Unit) {
        val list = withContext(Dispatchers.IO) {
            scanInstalledApps(context, dpcController)
        }
        scannedApps = list
        isScanning = false
    }

    Dialog(
        onDismissRequest = { handleLockAndDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let { w ->
                WindowCompat.setDecorFitsSystemWindows(w, false)
                w.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT
                )
                w.setDimAmount(0f)
            }
        }

        val density = LocalDensity.current
        val (safeTopDp, safeBottomDp) = remember(context, density) {
            var hostActivity: Activity? = null
            var cur: Context? = context
            while (cur is ContextWrapper) {
                if (cur is Activity) {
                    hostActivity = cur
                    break
                }
                cur = cur.baseContext
            }
            val rootInsets = hostActivity?.window?.decorView?.let { ViewCompat.getRootWindowInsets(it) }
            val sysBars = rootInsets?.getInsets(WindowInsetsCompat.Type.systemBars())
            val topPx = sysBars?.top ?: 0
            val bottomPx = sysBars?.bottom ?: 0
            val topDp = with(density) { topPx.toDp() }.coerceAtLeast(16.dp) + 8.dp
            val bottomDp = with(density) { bottomPx.toDp() }.coerceAtLeast(32.dp) + 16.dp
            topDp to bottomDp
        }

        FocusGuardTheme {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = DarkBackground
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .padding(
                            start = 16.dp,
                            top = safeTopDp,
                            end = 16.dp,
                            bottom = safeBottomDp
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AdminPanelSettings,
                                contentDescription = null,
                                tint = GuardGreenText,
                                modifier = Modifier.size(26.dp)
                            )
                            Column {
                                Text(
                                    text = "Admin Console",
                                    color = TextPrimary,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "PIN Unlocked · v3.2.6 · All Policies",
                                    color = GuardGreenText,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = { handleLockAndDismiss() },
                            enabled = !isSaving,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = GuardRedText),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Lock",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Tab bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AdminTab.values().forEach { tab ->
                            val active = tab == selectedTab
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (active) GuardGreenContainer else DarkSurfaceElevated)
                                    .border(
                                        width = 1.dp,
                                        color = if (active) GuardGreen else DarkBorder,
                                        shape = RoundedCornerShape(50)
                                    )
                                    .clickable { selectedTab = tab }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = tab.title,
                                    color = if (active) GuardGreenText else TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Active Tab Body
                    Box(modifier = Modifier.weight(1f)) {
                        when (selectedTab) {
                            AdminTab.APPS -> AppsAndInstallsTab(
                                draft = draft,
                                scannedApps = scannedApps,
                                isScanning = isScanning,
                                dpcController = dpcController,
                                onRefresh = { rescanApps() },
                                onUpdate = { draft = it }
                            )
                            AdminTab.TIMERS -> AppTimersTab(
                                draft = draft,
                                scannedApps = scannedApps,
                                onApplyTimer = { pkg, updatedLimits, resetUsage, onApplied ->
                                    persistTimerChangeAndEvaluate(
                                        pkg = pkg,
                                        updatedLimits = updatedLimits,
                                        resetUsage = resetUsage,
                                        onApplied = onApplied
                                    )
                                },
                                onOpenPicker = { showTimerAppPicker = true }
                            )
                            AdminTab.DOWNTIME -> DowntimeTab(
                                draft = draft,
                                scannedApps = scannedApps,
                                highRiskLockEnabled = highRiskLockEnabled,
                                highRiskLockedHours = highRiskLockedHours,
                                onToggleHighRiskLock = { highRiskLockEnabled = it },
                                onUpdate = { draft = it },
                                onOpenPicker = { showDowntimeAppPicker = true }
                            )
                            AdminTab.WEBSITES -> WebsitesTab(
                                websiteRegistry = websiteRegistry
                            )
                            AdminTab.SAFETY -> SafetyAndSystemTab(
                                draft = draft,
                                isParentalBlocked = isParentalBlocked,
                                isResetBlocked = isResetBlocked,
                                isAdbBlocked = isAdbBlocked,
                                onToggleParental = { target ->
                                    if (dpcController.setParentalControlAccessBlocked(target)) {
                                        isParentalBlocked = target
                                    } else {
                                        Toast.makeText(context, "Device Owner permission required.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onToggleReset = { target ->
                                    if (dpcController.setFactoryResetBlocked(target)) {
                                        isResetBlocked = target
                                    } else {
                                        Toast.makeText(context, "Device Owner permission required.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onToggleAdb = { target ->
                                    if (dpcController.setAdbDebuggingBlocked(target)) {
                                        isAdbBlocked = target
                                    } else {
                                        Toast.makeText(context, "Device Owner permission required.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onChangePin = onChangePin,
                                onUpdate = { draft = it }
                            )
                        }
                    }

                    // Bottom Save & Apply Button
                    Button(
                        onClick = { saveAndApply(dismissAfter = false) },
                        enabled = !isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = GuardGreen)
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Applying Policies...",
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Save & Apply All Policies",
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTimerAppPicker) {
        val candidates = scannedApps.filter {
            !it.isProtected && !draft.dailyLimitsMinutes.containsKey(it.packageName)
        }
        InstalledAppPickerDialog(
            title = "Add Daily App Timer",
            apps = candidates,
            onSelect = { app ->
                val updatedMap = draft.dailyLimitsMinutes.toMutableMap()
                updatedMap[app.packageName] = 60
                persistTimerChangeAndEvaluate(
                    pkg = app.packageName,
                    updatedLimits = updatedMap
                )
                Toast.makeText(context, "Added 1h daily limit for ${app.label}", Toast.LENGTH_SHORT).show()
                showTimerAppPicker = false
            },
            onDismiss = { showTimerAppPicker = false }
        )
    }

    if (showDowntimeAppPicker) {
        val candidates = scannedApps.filter {
            !draft.downtimeAllowedPackages.contains(it.packageName)
        }
        InstalledAppPickerDialog(
            title = "Allow App During Downtime",
            apps = candidates,
            onSelect = { app ->
                draft = draft.copy(downtimeAllowedPackages = draft.downtimeAllowedPackages + app.packageName)
                showDowntimeAppPicker = false
            },
            onDismiss = { showDowntimeAppPicker = false }
        )
    }
}

private fun scanInstalledApps(
    context: Context,
    controller: DevicePolicyController
): List<ScannedApp> {
    val pm = context.packageManager
    val packages = try {
        pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES)
    } catch (_: Exception) {
        emptyList()
    }
    val allowlistRepo = AllowlistRepository(context)
    val policyCfg = PolicyConfigRepository.getInstance(context).getConfig()
    val result = mutableListOf<ScannedApp>()

    for (pkgInfo in packages) {
        val appInfo = pkgInfo.applicationInfo ?: continue
        val packageName = pkgInfo.packageName ?: continue
        val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val hasLauncher = pm.getLaunchIntentForPackage(packageName) != null
        val isKnownManagedSystem =
            DevicePolicyController.RESTRICTED_SYSTEM_PACKAGES.contains(packageName) ||
                allowlistRepo.isExplicitlyBlocked(packageName) ||
                policyCfg.blockedOverrides.contains(packageName) ||
                policyCfg.allowedOverrides.contains(packageName)

        if (!isSystem || hasLauncher || isKnownManagedSystem) {
            val label = try {
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                packageName
            }
            val isProtected = packageName == context.packageName ||
                packageName.startsWith("com.google.android.webview") ||
                packageName.startsWith("com.google.android.trichromelibrary") ||
                packageName == "com.android.systemui" ||
                packageName == "com.android.settings"
            result.add(
                ScannedApp(
                    packageName = packageName,
                    label = label,
                    isSystem = isSystem,
                    isProtected = isProtected
                )
            )
        }
    }

    return result.sortedWith(
        compareBy<ScannedApp> { it.isSystem }.thenBy { it.label.lowercase(Locale.ROOT) }
    )
}

@Composable
private fun AppsAndInstallsTab(
    draft: PolicyConfig,
    scannedApps: List<ScannedApp>,
    isScanning: Boolean,
    dpcController: DevicePolicyController,
    onRefresh: () -> Unit,
    onUpdate: (PolicyConfig) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf(0) }

    fun isCurrentlyAllowed(app: ScannedApp): Boolean {
        if (app.isProtected) return true
        if (draft.blockedOverrides.contains(app.packageName)) return false
        if (draft.allowedOverrides.contains(app.packageName)) return true
        return dpcController.isPackageAllowed(app.packageName)
    }

    val filtered = remember(scannedApps, search, filterMode, draft.allowedOverrides, draft.blockedOverrides) {
        scannedApps.filter { app ->
            val matchesQuery = search.isBlank() ||
                app.label.contains(search, ignoreCase = true) ||
                app.packageName.contains(search, ignoreCase = true)
            val allowed = isCurrentlyAllowed(app)
            val matchesFilter = when (filterMode) {
                1 -> allowed
                2 -> !allowed
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 12.dp)
    ) {
        item(key = "install_policy_card") {
            AdminCard(title = "New App Installation Policy") {
                AdminSwitchRow(
                    title = "Auto-Suspend New Installs",
                    subtitle = "Lock unauthorized apps immediately until approved here",
                    checked = draft.autoSuspendNewInstalls,
                    onCheckedChange = { onUpdate(draft.copy(autoSuspendNewInstalls = it)) }
                )
                AdminSwitchRow(
                    title = "Block APK Sideloading",
                    subtitle = "Disallow unknown APK sources globally",
                    checked = draft.blockSideloading,
                    onCheckedChange = { onUpdate(draft.copy(blockSideloading = it)) }
                )
            }
        }

        if (draft.blockedOverrides.isNotEmpty()) {
            item(key = "saved_blocked_apps") {
                AdminCard(title = "Saved Blocked Apps (${draft.blockedOverrides.size})") {
                    Text(
                        text = "Apps listed here are uninstalled automatically if installed again. " +
                            "Remove an entry, then save, to stop that.",
                        color = TextMuted,
                        fontSize = 11.5.sp
                    )
                    draft.blockedOverrides.sorted().forEach { pkg ->
                        val resolvedName = scannedApps.firstOrNull { it.packageName == pkg }?.label
                            ?: formatFriendlyAppName(pkg)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(DarkSurfaceElevated)
                                .border(1.dp, DarkBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = resolvedName,
                                    color = TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = pkg,
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Remove",
                                color = GuardRedText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable { onUpdate(draft.copy(blockedOverrides = draft.blockedOverrides - pkg)) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Text(
                        text = "Clear all",
                        color = GuardGreenText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { onUpdate(draft.copy(blockedOverrides = emptySet())) }
                            .padding(vertical = 8.dp)
                    )
                }
            }
        }

        item(key = "app_search_bar") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Search installed apps (${scannedApps.size})...",
                            color = TextMuted
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = TextMuted
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = GuardGreenText,
                        unfocusedBorderColor = DarkBorder
                    ),
                    shape = RoundedCornerShape(12.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("All", "Allowed", "Blocked").forEachIndexed { idx, label ->
                            val active = filterMode == idx
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (active) GuardGreenContainer else DarkSurfaceElevated)
                                    .border(
                                        width = 1.dp,
                                        color = if (active) GuardGreen else DarkBorder,
                                        shape = RoundedCornerShape(50)
                                    )
                                    .clickable { filterMode = idx }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = if (active) GuardGreenText else TextSecondary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onRefresh,
                        enabled = !isScanning,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh installed apps",
                            tint = if (isScanning) TextMuted else GuardGreenText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        if (isScanning) {
            item(key = "scanning_indicator") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        color = GuardGreenText
                    )
                }
            }
        } else {
            items(filtered, key = { it.packageName }) { app ->
                val allowed = isCurrentlyAllowed(app)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DarkSurface)
                        .border(1.dp, DarkBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = app.label,
                            color = TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = app.packageName,
                            color = TextMuted,
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (app.isProtected) {
                        Text(
                            text = "Protected",
                            color = GuardGreenText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Switch(
                            checked = allowed,
                            onCheckedChange = { nowAllowed ->
                                val newAllowed = draft.allowedOverrides.toMutableSet()
                                val newBlocked = draft.blockedOverrides.toMutableSet()
                                if (nowAllowed) {
                                    newAllowed.add(app.packageName)
                                    newBlocked.remove(app.packageName)
                                } else {
                                    newBlocked.add(app.packageName)
                                    newAllowed.remove(app.packageName)
                                }
                                onUpdate(
                                    draft.copy(
                                        allowedOverrides = newAllowed,
                                        blockedOverrides = newBlocked
                                    )
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppTimersTab(
    draft: PolicyConfig,
    scannedApps: List<ScannedApp>,
    onApplyTimer: (pkg: String, updatedLimits: Map<String, Int>, resetUsage: Boolean, onApplied: () -> Unit) -> Unit,
    onOpenPicker: () -> Unit
) {
    val context = LocalContext.current
    val usageManager = remember(context) { AppUsageLimitManager(context) }
    val labelMap = remember(scannedApps) {
        scannedApps.associate { it.packageName to it.label }
    }
    val entries = draft.dailyLimitsMinutes.entries.toList()
    var usageMap by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(entries, refreshTrigger) {
        val loaded = withContext(Dispatchers.IO) {
            entries.associate { (pkg, _) ->
                pkg to try { usageManager.getTodayUsageMillis(pkg) } catch (_: Exception) { 0L }
            }
        }
        usageMap = loaded
    }

    fun applyTimerForPackage(pkg: String, updatedLimits: Map<String, Int>, resetUsage: Boolean = false) {
        onApplyTimer(pkg, updatedLimits, resetUsage) {
            refreshTrigger++
            if (resetUsage) {
                Toast.makeText(
                    context,
                    "Reset today's timer for ${labelMap[pkg] ?: AppUsageLimitManager.getDisplayName(context, pkg)}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AdminCard(title = "Daily App Time Limits (Resets at 12:00 AM)") {
            if (entries.isEmpty()) {
                Text(
                    text = "No daily app timers configured. Tap below to add an app.",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
            entries.forEach { (pkg, mins) ->
                val usedMillis = usageMap[pkg] ?: 0L
                val usedMins = (usedMillis / 60_000L).toInt()
                val limitExceeded = usedMins >= mins
                val progress = if (mins > 0) (usedMins.toFloat() / mins.toFloat()).coerceIn(0f, 1f) else 0f
                val displayName = labelMap[pkg] ?: AppUsageLimitManager.getDisplayName(context, pkg)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DarkSurfaceElevated)
                        .border(
                            1.dp,
                            if (limitExceeded) GuardRed else DarkBorder,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayName,
                                color = TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (limitExceeded) {
                                    "Used ${formatMinutesLabel(usedMins)} / ${formatMinutesLabel(mins)} · LOCKED"
                                } else {
                                    "Used ${formatMinutesLabel(usedMins)} / ${formatMinutesLabel(mins)} per day"
                                },
                                color = if (limitExceeded) GuardRedText else GuardAmberText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    val step = if (mins <= 30) 5 else 15
                                    val next = (mins - step).coerceAtLeast(5)
                                    val m = draft.dailyLimitsMinutes.toMutableMap()
                                    m[pkg] = next
                                    applyTimerForPackage(pkg, m)
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Remove,
                                    contentDescription = "Decrease limit",
                                    tint = TextPrimary
                                )
                            }
                            IconButton(
                                onClick = {
                                    val step = if (mins < 30) 5 else 15
                                    val next = (mins + step).coerceAtMost(720)
                                    val m = draft.dailyLimitsMinutes.toMutableMap()
                                    m[pkg] = next
                                    applyTimerForPackage(pkg, m)
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Increase limit",
                                    tint = GuardGreenText
                                )
                            }
                            IconButton(
                                onClick = {
                                    applyTimerForPackage(pkg, draft.dailyLimitsMinutes, resetUsage = true)
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Reset today's usage",
                                    tint = TextSecondary
                                )
                            }
                            IconButton(
                                onClick = {
                                    val m = draft.dailyLimitsMinutes.toMutableMap()
                                    m.remove(pkg)
                                    applyTimerForPackage(pkg, m)
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Remove timer",
                                    tint = GuardRedText
                                )
                            }
                        }
                    }

                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = if (limitExceeded) GuardRed else GuardGreen,
                        trackColor = DarkBorder
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenPicker,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = GuardGreenText)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Add Timer from Installed Apps",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun DowntimeTab(
    draft: PolicyConfig,
    scannedApps: List<ScannedApp>,
    highRiskLockEnabled: Boolean,
    highRiskLockedHours: List<Int>,
    onToggleHighRiskLock: (Boolean) -> Unit,
    onUpdate: (PolicyConfig) -> Unit,
    onOpenPicker: () -> Unit
) {
    val labelMap = remember(scannedApps) {
        scannedApps.associate { it.packageName to it.label }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AdminCard(title = "High-Risk Hour Lock") {
            AdminSwitchRow(
                title = "Enable High-Risk Hour Lock",
                subtitle = "Auto-suspend apps like Downtime during peak risk hours from Streak Report (Admin PIN protected).",
                checked = highRiskLockEnabled,
                onCheckedChange = onToggleHighRiskLock
            )
            if (highRiskLockEnabled && highRiskLockedHours.isNotEmpty()) {
                Text(
                    text = "Locked hours: " + highRiskLockedHours.joinToString(", ") {
                        HighRiskHourGuard.formatHourRange12h(it)
                    },
                    color = GuardAmberText,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
            } else if (highRiskLockEnabled) {
                Text(
                    text = "No peak risk hours logged yet. Streak Report will populate them automatically.",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        }

        AdminCard(title = "Nightly Downtime Schedule") {
            AdminSwitchRow(
                title = "Enable Scheduled Downtime",
                subtitle = "OS-level suspension during sleep hours",
                checked = draft.downtimeEnabled,
                onCheckedChange = { onUpdate(draft.copy(downtimeEnabled = it)) }
            )
            TimeAdjustRow(
                label = "Start Time",
                hour = draft.downtimeStartHour,
                minute = draft.downtimeStartMinute,
                onChange = { h, m ->
                    onUpdate(draft.copy(downtimeStartHour = h, downtimeStartMinute = m))
                }
            )
            TimeAdjustRow(
                label = "End Time",
                hour = draft.downtimeEndHour,
                minute = draft.downtimeEndMinute,
                onChange = { h, m ->
                    onUpdate(draft.copy(downtimeEndHour = h, downtimeEndMinute = m))
                }
            )
        }

        AdminCard(title = "App Stores Allowed Window") {
            AdminSwitchRow(
                title = "Limit Play Store & Galaxy Store Hours",
                subtitle = "Outside this window both stores stay suspended. Play Services & OS updates stay active.",
                checked = draft.playStoreScheduleEnabled,
                onCheckedChange = { onUpdate(draft.copy(playStoreScheduleEnabled = it)) }
            )
            TimeAdjustRow(
                label = "Allowed From",
                hour = draft.playStoreStartHour,
                minute = draft.playStoreStartMinute,
                onChange = { h, m ->
                    onUpdate(draft.copy(playStoreStartHour = h, playStoreStartMinute = m))
                }
            )
            TimeAdjustRow(
                label = "Allowed Until",
                hour = draft.playStoreEndHour,
                minute = draft.playStoreEndMinute,
                onChange = { h, m ->
                    onUpdate(draft.copy(playStoreEndHour = h, playStoreEndMinute = m))
                }
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Visible Every (Days)",
                color = TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PolicyConfig.ALLOWED_PLAY_STORE_INTERVAL_DAYS.forEach { days ->
                    val selected = draft.playStoreIntervalDays == days
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) GuardGreenContainer else DarkSurfaceElevated)
                            .border(
                                width = 1.dp,
                                color = if (selected) GuardGreenText.copy(alpha = 0.7f) else DarkBorder,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                onUpdate(
                                    draft.copy(
                                        playStoreIntervalDays = days,
                                        playStoreAnchorEpochDay = PolicyConfig.localEpochDay()
                                    )
                                )
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${days}d",
                            color = if (selected) GuardGreenText else TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
            Text(
                text = if (draft.playStoreIntervalDays <= 1) {
                    "Visible every day during the window above."
                } else {
                    "Visible every ${draft.playStoreIntervalDays} days during the window above."
                },
                color = TextMuted,
                fontSize = 11.sp
            )
        }

        AdminCard(title = "Allowed Apps During Downtime") {
            Text(
                text = "Phone, Default Clock, Recents & Focus Guard stay active automatically.",
                color = TextMuted,
                fontSize = 11.sp
            )

            draft.downtimeAllowedPackages.forEach { pkg ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DarkSurfaceElevated)
                        .border(1.dp, DarkBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = labelMap[pkg] ?: pkg,
                        modifier = Modifier.weight(1f),
                        color = TextPrimary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(
                        onClick = {
                            onUpdate(draft.copy(downtimeAllowedPackages = draft.downtimeAllowedPackages - pkg))
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Remove",
                            tint = GuardRedText,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onOpenPicker,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = GuardGreenText)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Add Allowed Downtime App",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun TimeAdjustRow(
    label: String,
    hour: Int,
    minute: Int,
    onChange: (Int, Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(DarkSurfaceElevated)
            .border(1.dp, DarkBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text(
                text = label,
                color = TextMuted,
                fontSize = 11.sp
            )
            Text(
                text = formatTime24(hour, minute),
                color = GuardAmberText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(
                onClick = { onChange((hour + 23) % 24, minute) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(text = "-1h", fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = { onChange((hour + 1) % 24, minute) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(text = "+1h", fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = {
                    val total = (hour * 60 + minute + 15) % 1440
                    onChange(total / 60, total % 60)
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(text = "+15m", fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun WebsitesTab(websiteRegistry: StudyWebsiteRegistry) {
    val context = LocalContext.current
    var siteTitle by remember { mutableStateOf("") }
    var siteUrl by remember { mutableStateOf("") }
    var websites by remember { mutableStateOf(websiteRegistry.loadWebsites()) }
    var editingSite by remember { mutableStateOf<ApprovedWebsite?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var editUrl by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AdminCard(title = "Add Approved Study Website") {
            OutlinedTextField(
                value = siteTitle,
                onValueChange = { siteTitle = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Site Title") },
                placeholder = { Text("e.g. Khan Academy") }
            )
            OutlinedTextField(
                value = siteUrl,
                onValueChange = { siteUrl = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Website URL") },
                placeholder = { Text("https://www.khanacademy.org") }
            )
            Button(
                onClick = {
                    val t = siteTitle.trim()
                    val u = siteUrl.trim()
                    if (t.isNotEmpty() && u.isNotEmpty()) {
                        val res = websiteRegistry.addWebsite(t, u)
                        if (res.isSuccess) {
                            websites = websiteRegistry.loadWebsites()
                            siteTitle = ""
                            siteUrl = ""
                            Toast.makeText(context, "Website added.", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(
                                context,
                                res.exceptionOrNull()?.message ?: "Could not add site",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = GuardGreen)
            ) {
                Text(
                    text = "Add Website",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        AdminCard(title = "Approved Study Portals (${websites.size})") {
            websites.forEach { site ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DarkSurfaceElevated)
                        .border(1.dp, DarkBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = site.title,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = site.domain,
                            color = TextMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = {
                                editingSite = site
                                editTitle = site.title
                                editUrl = site.url
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit",
                                tint = GuardGreenText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                websiteRegistry.removeWebsite(site.id)
                                websites = websiteRegistry.loadWebsites()
                                Toast.makeText(context, "Website removed.", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete",
                                tint = GuardRedText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    editingSite?.let { target ->
        FocusGuardTheme {
            AlertDialog(
                onDismissRequest = { editingSite = null },
                containerColor = DarkSurface,
                title = {
                    Text(
                        text = "Edit Study Website",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = editTitle,
                            onValueChange = { editTitle = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Site Title") }
                        )
                        OutlinedTextField(
                            value = editUrl,
                            onValueChange = { editUrl = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Website URL") }
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val res = websiteRegistry.updateWebsite(target.id, editTitle, editUrl)
                            if (res.isSuccess) {
                                websites = websiteRegistry.loadWebsites()
                                editingSite = null
                                Toast.makeText(context, "Website updated.", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(
                                    context,
                                    res.exceptionOrNull()?.message ?: "Could not update site",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = GuardGreen)
                    ) {
                        Text("Save", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { editingSite = null }) {
                        Text("Cancel", color = TextMuted)
                    }
                }
            )
        }
    }
}

@Composable
private fun SafetyAndSystemTab(
    draft: PolicyConfig,
    isParentalBlocked: Boolean,
    isResetBlocked: Boolean,
    isAdbBlocked: Boolean,
    onToggleParental: (Boolean) -> Unit,
    onToggleReset: (Boolean) -> Unit,
    onToggleAdb: (Boolean) -> Unit,
    onChangePin: () -> Unit,
    onUpdate: (PolicyConfig) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val coolingOffManager = remember(context) { StudyCoolingOffManager.getInstance(context) }
    var isCoolingOffActive by remember { mutableStateOf(coolingOffManager.isCoolingOffActive()) }
    var isClearingCoolingOff by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AdminCard(title = "Input Filter & Cooling-Off") {
            AdminSwitchRow(
                title = "Real-Time Input Filter",
                subtitle = "Clear restricted keywords across apps",
                checked = draft.inputFilterEnabled,
                onCheckedChange = { onUpdate(draft.copy(inputFilterEnabled = it)) }
            )
            AdminStepperRow(
                label = "Trigger Threshold (10m window)",
                valueText = "${draft.coolingOffThreshold} hits",
                onDecrement = {
                    onUpdate(draft.copy(coolingOffThreshold = (draft.coolingOffThreshold - 1).coerceAtLeast(3)))
                },
                onIncrement = {
                    onUpdate(draft.copy(coolingOffThreshold = (draft.coolingOffThreshold + 1).coerceAtMost(30)))
                }
            )
            AdminStepperRow(
                label = "Cooling-Off Duration",
                valueText = "${draft.coolingOffDurationMinutes} min",
                onDecrement = {
                    onUpdate(draft.copy(coolingOffDurationMinutes = (draft.coolingOffDurationMinutes - 15).coerceAtLeast(15)))
                },
                onIncrement = {
                    onUpdate(draft.copy(coolingOffDurationMinutes = (draft.coolingOffDurationMinutes + 15).coerceAtMost(180)))
                }
            )
            AdminSwitchRow(
                title = "Block Google Search & Lens",
                subtitle = "Keep Gemini active while blocking Google Search/Lens",
                checked = draft.blockGoogleSearchLens,
                onCheckedChange = { onUpdate(draft.copy(blockGoogleSearchLens = it)) }
            )
            AdminSwitchRow(
                title = "Block WhatsApp Channels & Updates",
                subtitle = "Keep WhatsApp chats active, block Updates/Channels",
                checked = draft.blockWhatsAppChannels,
                onCheckedChange = { onUpdate(draft.copy(blockWhatsAppChannels = it)) }
            )
            if (isCoolingOffActive) {
                val remMins = ((coolingOffManager.getRemainingMillis() / 60_000L).toInt() + 1).coerceAtLeast(1)
                Button(
                    onClick = {
                        if (isClearingCoolingOff) return@Button
                        isClearingCoolingOff = true
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                coolingOffManager.adminClearLockout()
                            }
                            isCoolingOffActive = coolingOffManager.isCoolingOffActive()
                            isClearingCoolingOff = false
                            Toast.makeText(
                                context,
                                "Cooling-off cleared. Normal policies restored.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    enabled = !isClearingCoolingOff,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = GuardRed)
                ) {
                    Text(
                        text = if (isClearingCoolingOff) {
                            "Clearing Cooling-Off..."
                        } else {
                            "Clear Active Cooling-Off (${remMins}m left)"
                        },
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        AdminBlockedFiltersCard()

        AdminCard(title = "Private DNS (DNS-over-TLS)") {
            AdminSwitchRow(
                title = "Enforce Private DNS",
                subtitle = "Lock DNS-over-TLS host at OS level",
                checked = draft.privateDnsEnabled,
                onCheckedChange = { onUpdate(draft.copy(privateDnsEnabled = it)) }
            )
            OutlinedTextField(
                value = draft.privateDnsHost,
                onValueChange = { onUpdate(draft.copy(privateDnsHost = it.trim())) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("DNS Hostname") },
                placeholder = { Text(DevicePolicyController.KAHF_GUARD_DNS_HOST) }
            )
        }

        AdminCard(title = "Device & System Protections") {
            AdminSwitchRow(
                title = "Block Parental Control Settings",
                subtitle = "Prevent opening Parental Control",
                checked = isParentalBlocked,
                onCheckedChange = onToggleParental
            )
            AdminSwitchRow(
                title = "Block Factory Reset",
                subtitle = "Disallow device reset from Settings",
                checked = isResetBlocked,
                onCheckedChange = onToggleReset
            )
            AdminSwitchRow(
                title = "Block USB Debugging (ADB)",
                subtitle = "Disallow developer ADB access",
                checked = isAdbBlocked,
                onCheckedChange = onToggleAdb
            )
            AdminSwitchRow(
                title = "Block Safe Boot",
                subtitle = "Prevent booting into Safe Mode",
                checked = draft.blockSafeBoot,
                onCheckedChange = { onUpdate(draft.copy(blockSafeBoot = it)) }
            )
            AdminSwitchRow(
                title = "Lock VPN Settings",
                subtitle = "Disallow unapproved VPN profiles",
                checked = draft.blockVpnConfig,
                onCheckedChange = { onUpdate(draft.copy(blockVpnConfig = it)) }
            )
            AdminSwitchRow(
                title = "Block Android 15 Private Space",
                subtitle = "Disallow creating private profiles",
                checked = draft.blockPrivateSpace,
                onCheckedChange = { onUpdate(draft.copy(blockPrivateSpace = it)) }
            )
            AdminSwitchRow(
                title = "Block Samsung Secure Folder",
                subtitle = "Keep Secure Folder suspended",
                checked = draft.blockSecureFolder,
                onCheckedChange = { onUpdate(draft.copy(blockSecureFolder = it)) }
            )
            AdminSwitchRow(
                title = "Lock Accessibility Service",
                subtitle = "Auto-restore Focus Guard accessibility",
                checked = draft.lockAccessibilityService,
                onCheckedChange = { onUpdate(draft.copy(lockAccessibilityService = it)) }
            )
            OutlinedButton(
                onClick = onChangePin,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = GuardGreenText)
            ) {
                Icon(
                    imageVector = Icons.Default.Key,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Change Security PIN",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun AdminCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DarkSurface)
            .border(1.dp, DarkBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        content()
    }
}

@Composable
private fun AdminSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(DarkSurfaceElevated)
            .border(1.dp, DarkBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        ) {
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = TextMuted,
                fontSize = 11.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun AdminStepperRow(
    label: String,
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(DarkSurfaceElevated)
            .border(1.dp, DarkBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text(
                text = label,
                color = TextMuted,
                fontSize = 11.5.sp
            )
            Text(
                text = valueText,
                color = GuardAmberText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Row {
            IconButton(
                onClick = onDecrement,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = "Decrease",
                    tint = TextPrimary
                )
            }
            IconButton(
                onClick = onIncrement,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Increase",
                    tint = GuardGreenText
                )
            }
        }
    }
}

@Composable
private fun InstalledAppPickerDialog(
    title: String,
    apps: List<ScannedApp>,
    onSelect: (ScannedApp) -> Unit,
    onDismiss: () -> Unit
) {
    var q by remember { mutableStateOf("") }
    val filtered = remember(apps, q) {
        if (q.isBlank()) {
            apps
        } else {
            apps.filter {
                it.label.contains(q, ignoreCase = true) ||
                    it.packageName.contains(q, ignoreCase = true)
            }
        }
    }

    FocusGuardTheme {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = DarkSurface,
            title = {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = q,
                        onValueChange = { q = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("Search installed apps...") }
                    )
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DarkSurfaceElevated)
                                    .clickable { onSelect(app) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = app.label,
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = app.packageName,
                                    color = TextMuted,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(text = "Close", color = TextMuted)
                }
            }
        )
    }
}

@Composable
private fun AdminBlockedFiltersCard() {
    val context = LocalContext.current
    val filterRepo = remember(context) { CustomBlockedFilterRepository(context) }

    DisposableEffect(Unit) {
        WhatsAppCommunityAccessibilityService.enterFilterEntryDialog()
        onDispose {
            WhatsAppCommunityAccessibilityService.exitFilterEntryDialog()
        }
    }

    var revealList by remember { mutableStateOf(false) }
    var keywords by remember { mutableStateOf(filterRepo.getCustomKeywords().sorted()) }
    var domains by remember { mutableStateOf(filterRepo.getCustomDomains().sorted()) }
    var newKeyword by remember { mutableStateOf("") }
    var newDomain by remember { mutableStateOf("") }

    AdminCard(title = "Blocked Keywords & Domains (Admin)") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${keywords.size} custom keywords · ${domains.size} custom domains",
                color = TextMuted,
                fontSize = 11.5.sp
            )
            OutlinedButton(
                onClick = { revealList = !revealList },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = GuardAmberText),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (revealList) "Hide List" else "Reveal List",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = newKeyword,
                onValueChange = { newKeyword = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("Add blocked keyword...", fontSize = 12.sp) }
            )
            Button(
                onClick = {
                    val res = filterRepo.addKeyword(newKeyword)
                    if (res is AddFilterResult.Success) {
                        newKeyword = ""
                        keywords = filterRepo.getCustomKeywords().sorted()
                    }
                    val msg = when (res) {
                        is AddFilterResult.Success -> res.message
                        is AddFilterResult.AlreadyExists -> res.message
                        is AddFilterResult.Error -> res.message
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = GuardGreen)
            ) {
                Text(
                    text = "Add",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = newDomain,
                onValueChange = { newDomain = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("Add blocked domain...", fontSize = 12.sp) }
            )
            Button(
                onClick = {
                    val res = filterRepo.addDomain(newDomain)
                    if (res is AddFilterResult.Success) {
                        newDomain = ""
                        domains = filterRepo.getCustomDomains().sorted()
                    }
                    val msg = when (res) {
                        is AddFilterResult.Success -> res.message
                        is AddFilterResult.AlreadyExists -> res.message
                        is AddFilterResult.Error -> res.message
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = GuardGreen)
            ) {
                Text(
                    text = "Add",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (revealList) {
            if (keywords.isNotEmpty()) {
                Text(
                    text = "Custom Keywords:",
                    color = TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
                keywords.forEach { kw ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(DarkSurfaceElevated)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = kw,
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                        IconButton(
                            onClick = {
                                filterRepo.removeKeyword(kw)
                                keywords = filterRepo.getCustomKeywords().sorted()
                            },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Remove",
                                tint = GuardRedText,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            if (domains.isNotEmpty()) {
                Text(
                    text = "Custom Blocked Domains:",
                    color = TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
                domains.forEach { dom ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(DarkSurfaceElevated)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = dom,
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                        IconButton(
                            onClick = {
                                filterRepo.removeDomain(dom)
                                domains = filterRepo.getCustomDomains().sorted()
                            },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Remove",
                                tint = GuardRedText,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            if (keywords.isEmpty() && domains.isEmpty()) {
                Text(
                    text = "No custom keywords or domains added yet.",
                    color = TextMuted,
                    fontSize = 11.5.sp
                )
            }
        }
    }
}

private val KNOWN_BLOCKED_APP_LABELS = mapOf(
    "com.sec.android.app.sbrowser" to "Samsung Internet",
    "com.sec.android.app.sbrowser.beta" to "Samsung Internet Beta",
    "com.sec.android.app.sbrowser.lite" to "Samsung Internet Lite",
    "com.android.chrome" to "Google Chrome",
    "com.chrome.beta" to "Chrome Beta",
    "com.chrome.dev" to "Chrome Dev",
    "com.chrome.canary" to "Chrome Canary",
    "com.brave.browser" to "Brave Browser",
    "org.mozilla.firefox" to "Firefox",
    "org.mozilla.firefox_beta" to "Firefox Beta",
    "org.mozilla.fenix" to "Firefox Nightly",
    "com.opera.browser" to "Opera Browser",
    "com.opera.mini.native" to "Opera Mini",
    "com.opera.gx" to "Opera GX",
    "com.microsoft.emmx" to "Microsoft Edge",
    "com.duckduckgo.mobile.android" to "DuckDuckGo Browser",
    "com.kiwibrowser.browser" to "Kiwi Browser",
    "com.vivaldi.browser" to "Vivaldi Browser",
    "com.yandex.browser" to "Yandex Browser",
    "com.uc.browser.en" to "UC Browser",
    "com.mi.globalbrowser" to "Mi Browser",
    "com.coloros.browser" to "OPPO Browser",
    "com.vivo.browser" to "vivo Browser",
    "com.alohamobile.browser" to "Aloha Browser",
    "org.torproject.torbrowser" to "Tor Browser",
    "com.nationaledtech.spinbrowser" to "SPIN Safe Browser",
    "com.facebook.katana" to "Facebook",
    "com.facebook.lite" to "Facebook Lite",
    "com.facebook.orca" to "Messenger",
    "com.instagram.android" to "Instagram",
    "com.instagram.lite" to "Instagram Lite",
    "com.zhiliaoapp.musically" to "TikTok",
    "com.ss.android.ugc.trill" to "TikTok",
    "com.google.android.youtube" to "YouTube",
    "com.reddit.frontpage" to "Reddit",
    "com.twitter.android" to "X (Twitter)",
    "com.snapchat.android" to "Snapchat",
    "com.pinterest" to "Pinterest",
    "org.telegram.messenger" to "Telegram",
    "com.discord" to "Discord",
    "com.netflix.mediaclient" to "Netflix",
    "com.android.vending" to "Google Play Store",
    "com.sec.android.app.samsungapps" to "Galaxy Store"
)

private fun formatFriendlyAppName(packageName: String): String {
    KNOWN_BLOCKED_APP_LABELS[packageName]?.let { return it }
    val rawLast = packageName.substringAfterLast('.')
        .replace('_', ' ')
        .replace('-', ' ')
        .trim()
    if (rawLast.isEmpty() || rawLast.length < 2) return packageName
    return rawLast.split(' ')
        .filter { it.isNotBlank() }
        .joinToString(" ") { part ->
            part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
}
