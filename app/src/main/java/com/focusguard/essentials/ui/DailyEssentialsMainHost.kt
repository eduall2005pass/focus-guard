package com.focusguard.essentials.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.R
import com.focusguard.data.security.SecurityPinManager
import com.focusguard.essentials.data.backup.DailyBackupScheduler
import com.focusguard.essentials.data.backup.FocusGuardBackupManager
import com.focusguard.essentials.data.backup.LocalAutoBackupManager
import com.focusguard.essentials.data.backup.MediaStoreBackupStorage
import com.focusguard.essentials.data.model.QazaSettings
import com.focusguard.essentials.data.repository.DailyEssentialsRepository
import com.focusguard.essentials.ui.components.ExplicitFilterCard
import com.focusguard.essentials.ui.components.QazaBalanceDialog
import com.focusguard.essentials.ui.components.StudyResourcesCard
import com.focusguard.essentials.ui.components.EventTrackerCard
import com.focusguard.essentials.ui.screens.DailyEssentialsScreen
import com.focusguard.essentials.ui.screens.MonthlyReportScreen
import com.focusguard.essentials.ui.screens.ReadingLibraryScreen
import com.focusguard.streakreport.ui.StreakReportHost
import com.focusguard.essentials.ui.theme.*
import com.focusguard.study.model.ApprovedWebsite
import com.focusguard.ui.components.EnterSecurityPinDialog
import com.focusguard.ui.components.SecurityThreeDotMenu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.focusguard.essentials.ui.components.EssentialsDialogSurface
import com.focusguard.essentials.ui.components.essentialsFieldColors

enum class EssentialsNavigationTab {
    HOME,
    REPORT,
    LIBRARY,
    PROFILE,
    STREAK_REPORT
}

@Composable
fun DailyEssentialsMainHost(
    repository: DailyEssentialsRepository,
    onOpenFocusGuardStatus: () -> Unit,
    onOpenStudyWebsite: (ApprovedWebsite) -> Unit = {},
    onOpenStudySitesTab: () -> Unit = {},
    pinManager: SecurityPinManager? = null,
    modifier: Modifier = Modifier,
    initialTab: EssentialsNavigationTab = EssentialsNavigationTab.HOME,
    onInitialTabConsumed: () -> Unit = {}
) {
    var currentTab by remember { mutableStateOf(initialTab) }
    LaunchedEffect(initialTab) {
        // Also handles widget taps while the app is already running (onNewIntent)
        if (initialTab != EssentialsNavigationTab.HOME) currentTab = initialTab
        onInitialTabConsumed()
    }
    var selectedDate by remember {
        mutableStateOf(LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE))
    }
    var selectedYearMonth by remember {
        mutableStateOf(YearMonth.now().toString())
    }

    var showSettingsSheet by remember { mutableStateOf(false) }
    var showQazaSetupDialog by remember { mutableStateOf(false) }
    var qazaSettings by remember { mutableStateOf(QazaSettings()) }

    val context = androidx.compose.ui.platform.LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        qazaSettings = repository.getQazaSettings()
        com.focusguard.streakreport.notifications.ReminderScheduler.ensureChannel(context)
        com.focusguard.streakreport.notifications.ReminderScheduler.syncAlarms(context)
        val srData = com.focusguard.streakreport.data.StreakRepository(context).load()
        val todayIso = LocalDate.now().toString()
        val past1040 = !java.time.LocalTime.now().isBefore(java.time.LocalTime.of(22, 40))
        if (srData.cfg.dailyNotiEnabled && past1040 && !srData.checkins.containsKey(todayIso)) {
            currentTab = EssentialsNavigationTab.STREAK_REPORT
        }
    }

    androidx.activity.compose.BackHandler(enabled = currentTab != EssentialsNavigationTab.HOME) {
        currentTab = EssentialsNavigationTab.HOME
    }

    Scaffold(
        bottomBar = {
            if (currentTab != EssentialsNavigationTab.STREAK_REPORT) EssentialsBottomNavBar(
                currentTab = currentTab,
                onTabSelected = { tab ->
                    currentTab = tab
                }
            )
        },
        containerColor = WarmIvoryBackground,
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                EssentialsNavigationTab.HOME -> {
                    DailyEssentialsScreen(
                        repository = repository,
                        selectedDate = selectedDate,
                        onDateChanged = { newDate ->
                            selectedDate = newDate
                            selectedYearMonth = newDate.take(7)
                        },
                        onNavigateToMonthlyReport = {
                            selectedYearMonth = selectedDate.take(7)
                            currentTab = EssentialsNavigationTab.REPORT
                        },
                        onOpenSettings = {
                            showSettingsSheet = true
                        },
                        onOpenStreakReport = {
                            currentTab = EssentialsNavigationTab.STREAK_REPORT
                        }
                    )
                }

                EssentialsNavigationTab.REPORT -> {
                    MonthlyReportScreen(
                        repository = repository,
                        selectedYearMonth = selectedYearMonth,
                        onYearMonthChanged = { newYm ->
                            selectedYearMonth = newYm
                        },
                        onNavigateToToday = {
                            selectedDate = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
                            selectedYearMonth = selectedDate.take(7)
                            currentTab = EssentialsNavigationTab.HOME
                        },
                        onSelectDay = { targetDate ->
                            selectedDate = targetDate
                            selectedYearMonth = targetDate.take(7)
                            currentTab = EssentialsNavigationTab.HOME
                        }
                    )
                }

                EssentialsNavigationTab.LIBRARY -> {
                    ReadingLibraryScreen(
                        repository = repository
                    )
                }

                EssentialsNavigationTab.PROFILE -> {
                    StreakPinGate {
                        EssentialsProfileScreen(
                            repository = repository,
                            onOpenFocusGuardAdmin = onOpenFocusGuardStatus,
                            onOpenQazaSetup = { showQazaSetupDialog = true },
                            onOpenStudyWebsite = onOpenStudyWebsite,
                            onOpenAllStudySites = onOpenStudySitesTab,
                            onDataRestored = {
                                coroutineScope.launch {
                                    qazaSettings = repository.getQazaSettings()
                                }
                            },
                            pinManager = pinManager
                        )
                    }
                }

                EssentialsNavigationTab.STREAK_REPORT -> {
                    StreakReportHost(
                        onBack = { currentTab = EssentialsNavigationTab.HOME }
                    )
                }
            }
        }
    }

    // Settings Quick Menu Dialog
    if (showSettingsSheet) {
        AlertDialog(
            onDismissRequest = { showSettingsSheet = false },
            title = {
                Text(
                    text = "Daily Essentials Settings",
                    fontFamily = IslamicSerifFont,
                    fontWeight = FontWeight.Bold,
                    color = DarkForestText
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            showSettingsSheet = false
                            selectedDate = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
                            selectedYearMonth = selectedDate.substring(0, 7)
                            currentTab = EssentialsNavigationTab.HOME
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Jump to Today", color = DeepEmerald, fontWeight = FontWeight.SemiBold)
                    }

                    TextButton(
                        onClick = {
                            showSettingsSheet = false
                            showQazaSetupDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Adjust Starting Qaza Balances", color = DeepEmerald, fontWeight = FontWeight.SemiBold)
                    }

                    TextButton(
                        onClick = {
                            showSettingsSheet = false
                            currentTab = EssentialsNavigationTab.PROFILE
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Study Resources & Sites", color = DeepEmerald, fontWeight = FontWeight.SemiBold)
                    }

                    TextButton(
                        onClick = {
                            showSettingsSheet = false
                            currentTab = EssentialsNavigationTab.PROFILE
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Explicit Filter & Blocklist", color = DeepEmerald, fontWeight = FontWeight.SemiBold)
                    }

                    TextButton(
                        onClick = {
                            showSettingsSheet = false
                            onOpenFocusGuardStatus()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open Focus Guard Status", color = DeepEmerald, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showSettingsSheet = false },
                    colors = ButtonDefaults.buttonColors(containerColor = DeepEmerald)
                ) {
                    Text("Close", color = Color(0xFF042217), fontWeight = FontWeight.SemiBold)
                }
            },
            containerColor = EssentialsDialogSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (showQazaSetupDialog) {
        QazaBalanceDialog(
            settings = qazaSettings,
            monthlySummary = null,
            onSaveSettings = { updated ->
                coroutineScope.launch {
                    repository.saveQazaSettings(updated)
                    qazaSettings = updated
                    showQazaSetupDialog = false
                }
            },
            onDismiss = { showQazaSetupDialog = false }
        )
    }
}

@Composable
private fun EssentialsBottomNavBar(
    currentTab: EssentialsNavigationTab,
    onTabSelected: (EssentialsNavigationTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = WarmIvorySurface,
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .border(width = 0.8.dp, color = WarmCardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            // 1. Home
            EssentialsNavItem(
                icon = { tint ->
                    Icon(
                        imageVector = if (currentTab == EssentialsNavigationTab.HOME) Icons.Filled.Home else Icons.Outlined.Home,
                        contentDescription = "Home",
                        tint = tint,
                        modifier = Modifier.size(22.dp)
                    )
                },
                label = "Home",
                isSelected = currentTab == EssentialsNavigationTab.HOME,
                onClick = { onTabSelected(EssentialsNavigationTab.HOME) }
            )

            // 2. Report
            EssentialsNavItem(
                icon = { tint ->
                    Icon(
                        painter = painterResource(id = R.drawable.ic_chart_bars),
                        contentDescription = "Report",
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                },
                label = "Report",
                isSelected = currentTab == EssentialsNavigationTab.REPORT,
                onClick = { onTabSelected(EssentialsNavigationTab.REPORT) }
            )

            // 3. Library
            EssentialsNavItem(
                icon = { tint ->
                    Icon(
                        painter = painterResource(id = R.drawable.ic_book_open),
                        contentDescription = "Library",
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                },
                label = "Library",
                isSelected = currentTab == EssentialsNavigationTab.LIBRARY,
                onClick = { onTabSelected(EssentialsNavigationTab.LIBRARY) }
            )

            // 4. Profile
            EssentialsNavItem(
                icon = { tint ->
                    Icon(
                        imageVector = if (currentTab == EssentialsNavigationTab.PROFILE) Icons.Filled.Person else Icons.Outlined.Person,
                        contentDescription = "Profile",
                        tint = tint,
                        modifier = Modifier.size(22.dp)
                    )
                },
                label = "Profile",
                isSelected = currentTab == EssentialsNavigationTab.PROFILE,
                onClick = { onTabSelected(EssentialsNavigationTab.PROFILE) }
            )
        }
    }
}

@Composable
private fun RowScope.EssentialsNavItem(
    icon: @Composable (Color) -> Unit,
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val tint = if (isSelected) DeepEmerald else MutedSlateText
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        icon(tint)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontFamily = IslamicSansFont,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 11.sp,
            color = tint
        )
    }
}

/** Asks for the StreakReport PIN (not the Admin Console PIN) before showing [content]. */
@Composable
private fun StreakPinGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val repo = remember(context) { com.focusguard.streakreport.data.StreakRepository(context) }
    var locked by remember { mutableStateOf(repo.load().cfg.pinHash != null) }
    var opened by remember { mutableStateOf(!locked) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current

    // Lock again whenever the app goes to the background.
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                locked = repo.load().cfg.pinHash != null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(Modifier.fillMaxSize()) {
        // Kept composed after the first unlock so file picker results are not lost.
        if (opened) content()
        val data = if (locked) repo.load() else null
        val pinHash = data?.cfg?.pinHash
        if (data != null && pinHash != null) {
            com.focusguard.streakreport.ui.theme.StreakReportTheme {
                com.focusguard.streakreport.ui.LockOverlay(lang = data.cfg.lang, pinHash = pinHash) {
                    locked = false
                    opened = true
                }
            }
        }
    }
}

@Composable
private fun EssentialsProfileScreen(
    repository: DailyEssentialsRepository,
    onOpenFocusGuardAdmin: () -> Unit,
    onOpenQazaSetup: () -> Unit,
    onOpenStudyWebsite: (ApprovedWebsite) -> Unit,
    onOpenAllStudySites: () -> Unit,
    onDataRestored: () -> Unit,
    pinManager: SecurityPinManager?
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var isBackingUp by remember { mutableStateOf(false) }
    var isRestoring by remember { mutableStateOf(false) }
    var isLocalBackupRunning by remember { mutableStateOf(false) }
    var isLocalRestoreRunning by remember { mutableStateOf(false) }
    var showLocalNewerDialog by remember { mutableStateOf(false) }
    var showRestorePinDialog by remember { mutableStateOf(false) }
    var showStreakPinDialog by remember { mutableStateOf(false) }
    val srRepo = remember(context) { com.focusguard.streakreport.data.StreakRepository(context) }
    var hasStreakPin by remember { mutableStateOf(srRepo.load().cfg.pinHash != null) }
    var lastBackupMillis by remember {
        mutableLongStateOf(FocusGuardBackupManager.getLastBackupTimeMillis(context))
    }
    var autoBackupEnabled by remember { mutableStateOf(LocalAutoBackupManager.isEnabled(context)) }
    var backupInfoVersion by remember { mutableIntStateOf(0) }
    val localBackupPrefs = remember(context) { LocalAutoBackupManager.preferences(context) }
    DisposableEffect(localBackupPrefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            backupInfoVersion++
        }
        localBackupPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { localBackupPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val backupCreateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            isBackingUp = true
            val result = withContext(Dispatchers.IO) {
                FocusGuardBackupManager.exportBackupToUri(context, uri)
            }
            isBackingUp = false
            result.onSuccess { summary ->
                lastBackupMillis = summary.timestampMillis
                Toast.makeText(
                    context,
                    "Backup saved (${summary.totalDatabaseRows} records, ${summary.studyWebsitesCount} sites)",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    "Backup failed: ${err.message ?: "Unknown error"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val backupRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            isRestoring = true
            val result = withContext(Dispatchers.IO) {
                FocusGuardBackupManager.restoreBackupFromUri(context, uri)
            }
            isRestoring = false
            result.onSuccess { summary ->
                onDataRestored()
                Toast.makeText(
                    context,
                    "Restored ${summary.totalDatabaseRows} records, ${summary.studyWebsitesCount} sites",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    "Restore failed: ${err.message ?: "Invalid backup file"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val lastBackupLabel = remember(lastBackupMillis) {
        if (lastBackupMillis <= 0L) {
            "No backup created yet"
        } else {
            val formatted = Instant.ofEpochMilli(lastBackupMillis)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a", Locale.getDefault()))
            "Last backup: $formatted"
        }
    }

    val cardShape = RoundedCornerShape(14.dp)
    val cardBorder = BorderStroke(1.dp, WarmCardBorder)
    val isBusy = isBackingUp || isRestoring || isLocalBackupRunning || isLocalRestoreRunning

    fun refreshLocalBackupInfo() {
        backupInfoVersion++
        autoBackupEnabled = LocalAutoBackupManager.isEnabled(context)
    }

    fun restoreLocalBackup(forceOverwriteNewerData: Boolean) {
        coroutineScope.launch {
            isLocalRestoreRunning = true
            val result = withContext(Dispatchers.IO) {
                LocalAutoBackupManager.restoreLocalBackup(context, forceOverwriteNewerData)
            }
            isLocalRestoreRunning = false
            result.onSuccess {
                onDataRestored()
                refreshLocalBackupInfo()
                Toast.makeText(context, "Local backups restored", Toast.LENGTH_LONG).show()
            }.onFailure { error ->
                Toast.makeText(context, "Local restore failed: ${error.message ?: "Unknown error"}", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmIvoryBackground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Profile & Settings",
                fontFamily = IslamicSansFont,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                color = DarkForestText
            )
            SecurityThreeDotMenu(
                pinManager = pinManager,
                tint = DarkForestText
            )
        }

        // 1. Study Resources Card (BoiMate, Medical Study, GTC, Approved Sites)
        StudyResourcesCard(
            onOpenWebsite = onOpenStudyWebsite,
            onOpenAllSites = onOpenAllStudySites
        )

        // 2. Explicit Filter & Blocklist Card (Zero PIN required!)
        EventTrackerCard(
            repository = repository,
            selectedDate = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
        )

        ExplicitFilterCard()

        // 3. Unified local and Google Drive backup & restore card
        Card(
            shape = cardShape,
            colors = CardDefaults.cardColors(containerColor = WarmIvorySurface),
            border = cardBorder,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(SageGreenLight, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudUpload,
                            contentDescription = null,
                            tint = DeepEmerald,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Backup & Restore",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = DarkForestText
                        )
                        Text(
                            text = "Daily local backups for Focus Guard and StreakReport",
                            fontFamily = IslamicSansFont,
                            fontSize = 12.sp,
                            color = MutedSlateText
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-backup 10:40 PM",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = DarkForestText
                        )
                        Text(
                            text = "Saves both files to ${MediaStoreBackupStorage.FOLDER_PATH}",
                            fontFamily = IslamicSansFont,
                            fontSize = 11.sp,
                            color = MutedSlateText
                        )
                    }
                    Switch(
                        checked = autoBackupEnabled,
                        onCheckedChange = { enabled ->
                            autoBackupEnabled = enabled
                            try {
                                LocalAutoBackupManager.setEnabled(context, enabled)
                                refreshLocalBackupInfo()
                            } catch (e: Exception) {
                                Toast.makeText(context, "Could not update schedule: ${e.message}", Toast.LENGTH_LONG).show()
                                autoBackupEnabled = LocalAutoBackupManager.isEnabled(context)
                            }
                        }
                    )
                }

                backupInfoVersion
                val localStatus = localBackupPrefs.getString(LocalAutoBackupManager.KEY_STATUS, "SCHEDULED") ?: "SCHEDULED"
                val focusSize = localBackupPrefs.getLong(LocalAutoBackupManager.KEY_LAST_BACKUP_SIZE_BYTES, 0L)
                val streakSize = localBackupPrefs.getLong(LocalAutoBackupManager.KEY_LAST_STREAK_BACKUP_SIZE_BYTES, 0L)
                val localLast = localBackupPrefs.getLong(LocalAutoBackupManager.KEY_LAST_SUCCESS_MILLIS, 0L)
                val nextBackup = localBackupPrefs.getLong(LocalAutoBackupManager.KEY_NEXT_SCHEDULED_MILLIS, 0L)
                val backupError = localBackupPrefs.getString(LocalAutoBackupManager.KEY_LAST_ERROR, "").orEmpty()
                fun formatLocalTime(millis: Long): String =
                    if (millis <= 0L) "Not available" else Instant.ofEpochMilli(millis)
                        .atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a", Locale.getDefault()))
                fun formatBackupSize(bytes: Long): String =
                    if (bytes <= 0L) "Not available" else String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WarmIvorySubtle, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Folder: ${MediaStoreBackupStorage.FOLDER_PATH}", fontSize = 11.sp, color = MutedSlateText)
                    Text("Status: $localStatus", fontSize = 11.sp, color = DarkForestText)
                    Text("Focus Guard: ${formatBackupSize(focusSize)} | StreakReport: ${formatBackupSize(streakSize)}", fontSize = 11.sp, color = DarkForestText)
                    Text("Last backup: ${formatLocalTime(localLast)}", fontSize = 11.sp, color = DarkForestText)
                    Text("Next scheduled: ${formatLocalTime(nextBackup)}", fontSize = 11.sp, color = DarkForestText)
                    if (backupError.isNotBlank()) {
                        Text("Last error: $backupError", fontSize = 11.sp, color = Color(0xFFB42318))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            coroutineScope.launch {
                                isLocalBackupRunning = true
                                try {
                                    withContext(Dispatchers.IO) {
                                        LocalAutoBackupManager.performLocalBackup(context)
                                    }
                                    refreshLocalBackupInfo()
                                    Toast.makeText(context, "Both local backups overwritten", Toast.LENGTH_LONG).show()
                                } catch (e: Exception) {
                                    LocalAutoBackupManager.markStatus(context, "FAILED", e.message)
                                    refreshLocalBackupInfo()
                                    Toast.makeText(context, "Backup failed: ${e.message ?: "Unknown error"}", Toast.LENGTH_LONG).show()
                                } finally {
                                    isLocalBackupRunning = false
                                }
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = DeepEmerald, contentColor = Color(0xFF042217))
                    ) {
                        Text(if (isLocalBackupRunning) "Backing up..." else "Backup Now (Overwrite Both)", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            coroutineScope.launch {
                                try {
                                    val inspection = withContext(Dispatchers.IO) {
                                        LocalAutoBackupManager.inspectLocalBackup(context)
                                    }
                                    if (inspection.localDataNewer) showLocalNewerDialog = true
                                    else restoreLocalBackup(false)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Could not inspect local backup: ${e.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isLocalRestoreRunning) "Restoring..." else "Restore Local", fontSize = 12.sp)
                    }
                }

                Text(
                    text = lastBackupLabel,
                    fontFamily = IslamicSansFont,
                    fontSize = 11.sp,
                    color = SubtleGrayText
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            try {
                                backupCreateLauncher.launch(FocusGuardBackupManager.suggestedFileName())
                            } catch (e: Exception) {
                                Toast.makeText(
                                    context,
                                    "Could not open file picker: ${e.message ?: "No document provider available"}",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DeepEmerald,
                            contentColor = Color(0xFF042217),
                            disabledContainerColor = WarmIvorySubtle,
                            disabledContentColor = SubtleGrayText
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isBackingUp) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = DeepEmerald
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Creating Backup...",
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                maxLines = 1
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.CloudUpload,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Save to Drive",
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                maxLines = 1
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val actualPinMgr = pinManager ?: SecurityPinManager(context)
                            if (!actualPinMgr.isPinSet()) {
                                Toast.makeText(context, "Set a Focus Guard Security PIN first", Toast.LENGTH_SHORT).show()
                            } else {
                                showRestorePinDialog = true
                            }
                        },
                        enabled = !isBusy,
                        border = BorderStroke(1.dp, WarmCardBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = WarmIvorySubtle,
                            contentColor = DarkForestText,
                            disabledContentColor = SubtleGrayText
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isRestoring) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = DeepEmerald
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Restoring Backup...",
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                maxLines = 1
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.CloudDownload,
                                contentDescription = null,
                                tint = SageGreen,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Restore from Google Drive / File",
                                fontFamily = IslamicSansFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                maxLines = 1
                            )
                        }

                    }
                }
            }
        }

        if (showLocalNewerDialog) {
            AlertDialog(
                onDismissRequest = { showLocalNewerDialog = false },
                title = { Text("Local Data Is Newer") },
                text = { Text("The data on this device is newer than the local backup. Overwrite it with the backup anyway?") },
                confirmButton = {
                    TextButton(onClick = {
                        showLocalNewerDialog = false
                        restoreLocalBackup(true)
                    }) { Text("Overwrite") }
                },
                dismissButton = {
                    TextButton(onClick = { showLocalNewerDialog = false }) { Text("Cancel") }
                }
            )
        }

        // 4. Focus Guard Protection Card
        Card(
            shape = cardShape,
            colors = CardDefaults.cardColors(containerColor = WarmIvorySurface),
            border = cardBorder,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(SageGreenLight, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Shield,
                            contentDescription = null,
                            tint = DeepEmerald,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Focus Guard Protection",
                            fontFamily = IslamicSansFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = DarkForestText
                        )
                        Text(
                            text = "Device Owner protection, Private DNS & Accessibility active",
                            fontFamily = IslamicSansFont,
                            fontSize = 12.sp,
                            color = MutedSlateText
                        )
                    }
                }
                Button(
                    onClick = onOpenFocusGuardAdmin,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DeepEmerald,
                        contentColor = Color(0xFF042217)
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Open Focus Guard Status",
                        fontFamily = IslamicSansFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
            }
        }

        // 4b. StreakReport PIN Card (Separate from Admin Console PIN)
        Card(
            shape = cardShape,
            colors = CardDefaults.cardColors(containerColor = WarmIvorySurface),
            border = cardBorder,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "StreakReport PIN",
                    fontFamily = IslamicSansFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = DarkForestText
                )
                Text(
                    text = if (hasStreakPin)
                        "PIN is active. Separate from Admin Console PIN — protects your StreakReport section."
                    else
                        "No PIN set yet. Separate from Admin Console PIN — set a personal PIN for StreakReport.",
                    fontFamily = IslamicSansFont,
                    fontSize = 12.sp,
                    color = MutedSlateText
                )
                OutlinedButton(
                    onClick = { showStreakPinDialog = true },
                    border = BorderStroke(1.dp, WarmCardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = WarmIvorySubtle,
                        contentColor = DarkForestText
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = if (hasStreakPin) "Change / Remove StreakReport PIN" else "Setup StreakReport PIN",
                        fontFamily = IslamicSansFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
            }
        }

        // 5. Qaza Salah Balances Card
        Card(
            shape = cardShape,
            colors = CardDefaults.cardColors(containerColor = WarmIvorySurface),
            border = cardBorder,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Qaza Salah Initial Balances",
                    fontFamily = IslamicSansFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = DarkForestText
                )
                Text(
                    text = "Configure your baseline outstanding Qaza count to calculate carry-forward accurately each month.",
                    fontFamily = IslamicSansFont,
                    fontSize = 12.sp,
                    color = MutedSlateText
                )
                OutlinedButton(
                    onClick = onOpenQazaSetup,
                    border = BorderStroke(1.dp, WarmCardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = WarmIvorySubtle,
                        contentColor = DarkForestText
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "Configure Qaza Balances",
                        fontFamily = IslamicSansFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }

    if (showRestorePinDialog) {
        EnterSecurityPinDialog(
            pinManager = pinManager ?: SecurityPinManager(context),
            onPinVerified = {
                showRestorePinDialog = false
                try {
                    backupRestoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                } catch (e: Exception) {
                    Toast.makeText(
                        context,
                        "Could not open file picker: ${e.message ?: "No document provider available"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            },
            onCancel = { showRestorePinDialog = false }
        )
    }

    if (showStreakPinDialog) {
        StreakReportPinDialog(
            currentPinHash = srRepo.load().cfg.pinHash,
            onDismiss = { showStreakPinDialog = false },
            onSavePin = { newPin ->
                val cur = srRepo.load()
                val nextHash = newPin?.let { com.focusguard.streakreport.data.StreakRepository.sha256Pin(it) }
                srRepo.save(cur.copy(cfg = cur.cfg.copy(pinHash = nextHash)))
                context.getSharedPreferences("streakreport_ui_prefs", android.content.Context.MODE_PRIVATE)
                    .edit().putBoolean("pin_prompted_once", true).apply()
                hasStreakPin = nextHash != null
                showStreakPinDialog = false
                Toast.makeText(
                    context,
                    if (nextHash != null) "StreakReport PIN saved" else "StreakReport PIN removed",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }
}

@Composable
private fun StreakReportPinDialog(
    currentPinHash: String?,
    onDismiss: () -> Unit,
    onSavePin: (String?) -> Unit
) {
    var oldPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = EssentialsDialogSurface,
        title = {
            Text(
                text = if (currentPinHash != null) "Change StreakReport PIN" else "Setup StreakReport PIN",
                fontFamily = IslamicSerifFont,
                fontWeight = FontWeight.Bold,
                color = DarkForestText
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "This is your personal StreakReport PIN (separate from Admin Console PIN).",
                    fontFamily = IslamicSansFont,
                    fontSize = 12.sp,
                    color = MutedSlateText
                )
                if (currentPinHash != null) {
                    OutlinedTextField(
                        value = oldPin,
                        onValueChange = { if (it.length <= 8) { oldPin = it; errorMsg = "" } },
                        label = { Text("Current PIN") },
                        colors = essentialsFieldColors(),
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 8) { newPin = it; errorMsg = "" } },
                    label = { Text("New 4–8 digit PIN") },
                    colors = essentialsFieldColors(),
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 8) { confirmPin = it; errorMsg = "" } },
                    label = { Text("Confirm new PIN") },
                    colors = essentialsFieldColors(),
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg.isNotBlank()) {
                    Text(
                        text = errorMsg,
                        color = Color(0xFFF87171),
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (currentPinHash != null) {
                    TextButton(
                        onClick = {
                            if (com.focusguard.streakreport.data.StreakRepository.sha256Pin(oldPin) != currentPinHash) {
                                errorMsg = "Current PIN is incorrect."
                            } else {
                                onSavePin(null)
                            }
                        }
                    ) {
                        Text("Remove PIN", color = Color(0xFFF87171))
                    }
                }
                TextButton(
                    onClick = {
                        if (currentPinHash != null &&
                            com.focusguard.streakreport.data.StreakRepository.sha256Pin(oldPin) != currentPinHash
                        ) {
                            errorMsg = "Current PIN is incorrect."
                            return@TextButton
                        }
                        if (!Regex("^\\d{4,8}$").matches(newPin)) {
                            errorMsg = "Enter a 4 to 8 digit PIN."
                            return@TextButton
                        }
                        if (newPin != confirmPin) {
                            errorMsg = "New PINs do not match."
                            return@TextButton
                        }
                        onSavePin(newPin)
                    }
                ) {
                    Text("Save", color = DeepEmerald, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MutedSlateText)
            }
        }
    )
}
