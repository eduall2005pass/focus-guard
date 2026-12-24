package com.focusguard.streakreport.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.ui.components.CompactNavBar
import com.focusguard.ui.components.CompactNavItem
import com.focusguard.streakreport.data.StreakRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.focusguard.streakreport.logic.StreakAnalysis
import com.focusguard.streakreport.logic.StringsBn.t
import com.focusguard.streakreport.model.*
import com.focusguard.streakreport.notifications.ReminderScheduler
import com.focusguard.streakreport.ui.theme.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun StreakReportHost(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repo = remember(context) { StreakRepository(context) }
    var data by remember { mutableStateOf(repo.load()) }
    var activeTab by remember { mutableStateOf("home") }
    var today by remember { mutableStateOf(LocalDate.now()) }
    var viewMonth by remember { mutableStateOf(YearMonth.from(today)) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = LocalDate.now()
                if (now != today) {
                    val oldYm = YearMonth.from(today)
                    today = now
                    if (viewMonth == oldYm) viewMonth = YearMonth.from(now)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(today) {
        val now = LocalDateTime.now()
        val nextMidnight = today.plusDays(1).atStartOfDay().plusSeconds(1)
        val delayMs = Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1000L)
        delay(delayMs)
        val newToday = LocalDate.now()
        if (newToday != today) {
            val oldYm = YearMonth.from(today)
            today = newToday
            if (viewMonth == oldYm) viewMonth = YearMonth.from(newToday)
        }
    }

    var showNotWell by remember { mutableStateOf(false) }
    var logFormType by remember { mutableStateOf<String?>(null) }
    var showSos by remember { mutableStateOf(false) }
    var showPlanSheet by remember { mutableStateOf(false) }
    var detailDate by remember { mutableStateOf<String?>(null) }
    val srUiPrefs = remember(context) { context.getSharedPreferences("streakreport_ui_prefs", android.content.Context.MODE_PRIVATE) }
    var showPinSheet by remember {
        mutableStateOf(data.cfg.pinHash == null && !srUiPrefs.getBoolean("pin_prompted_once", false))
    }
    var locked by remember { mutableStateOf(data.cfg.pinHash != null) }

    LaunchedEffect(Unit) {
        ReminderScheduler.ensureChannel(context)
        ReminderScheduler.syncAlarms(context)
    }

    BackHandler {
        when {
            showNotWell -> showNotWell = false
            logFormType != null -> logFormType = null
            showSos -> showSos = false
            showPlanSheet -> showPlanSheet = false
            detailDate != null -> detailDate = null
            showPinSheet -> showPinSheet = false
            activeTab != "home" -> activeTab = "home"
            else -> onBack()
        }
    }

    fun updateData(transform: (AppData) -> AppData) {
        val prevStop = data.recovery.stopModeUntil
        val next = transform(data)
        data = next
        repo.save(next)
        if (next.recovery.stopModeUntil != prevStop || next.recovery.stopModeUntil > System.currentTimeMillis()) {
            com.focusguard.streakreport.dangerzone.DangerZoneVibrateService.syncWithState(context)
        }
    }

    val dpc = remember(context) { DevicePolicyController(context.applicationContext) }
    val hostScope = rememberCoroutineScope()

    fun activateStopAndRecovery(cur: AppData, dateStr: String): AppData {
        val rec = cur.recovery
        val newBest = if (rec.startDate != null) {
            val elapsed = ((StreakAnalysis.dayDiff(rec.startDate, dateStr) ?: 0) + 1).coerceIn(1, 7)
            maxOf(rec.bestDays, elapsed)
        } else rec.bestDays
        val untilMs = System.currentTimeMillis() + 2 * 3600_000L
        ReminderScheduler.scheduleStopModeEnd(context, untilMs)
        hostScope.launch(Dispatchers.IO) { dpc.enforceEmergencyRestrictedPolicy(true) }
        return cur.copy(
            recovery = rec.copy(
                startDate = dateStr,
                bestDays = newBest,
                stopModeUntil = untilMs,
                stopChecks = listOf(false, false, false)
            )
        )
    }

    val notiPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) ReminderScheduler.syncAlarms(context)
    }
    fun requestNotiPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notiPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { it.write(repo.exportBackupJson(data).toByteArray()) }
                Toast.makeText(context, t(data.cfg.lang, "Backup saved.", "ব্যাকআপ সেভ হয়েছে।"), Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {}
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                val merged = repo.importBackupJson(data, raw)
                if (merged != null) {
                    data = merged
                    repo.save(merged)
                    Toast.makeText(context, t(data.cfg.lang, "Backup restored.", "ব্যাকআপ ফিরে এসেছে।"), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Not a valid StreakReport backup.", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {}
        }
    }

    val todayStr = today.toString()
    val analysis = remember(data, todayStr) { StreakAnalysis.analyze(data, todayStr) }
    var nowTime by remember { mutableStateOf(LocalTime.now()) }
    val tgCounts = remember(todayStr, nowTime) {
        com.focusguard.streakreport.widget.ThoughtGazeTrackerStore.countsForDate(context, todayStr)
    }
    val forecast = remember(data, analysis, todayStr, tgCounts) {
        val target = today.plusDays(1).toString()
        StreakAnalysis.forecast(target, data.checkins[todayStr], data.days, analysis.observations, data.log, data.highrisk, tgCounts.thoughts, tgCounts.gazeSlips)
    }

    // Same rule DailyEssentialsMainHost uses to open StreakReport for the 10:40 PM check-in.
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowTime = LocalTime.now()
        }
    }
    val requiresDailyCheckin = data.cfg.dailyNotiEnabled &&
        !nowTime.isBefore(LocalTime.of(22, 40)) &&
        !data.checkins.containsKey(todayStr)

    val lang = data.cfg.lang
    val actsList = data.cfg.acts.ifEmpty { Constants.ACTS }
    val locale = if (lang == "bn") Locale("bn", "BD") else Locale("en", "GB")
    val dateHeader = remember(today, lang) { today.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale)) }

    StreakReportTheme {
        Box(modifier.fillMaxSize().background(SrBg)) {
            Scaffold(
                containerColor = SrBg,
                topBar = {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = SrText)
                            }
                            Column {
                                Text("StreakReport", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SrText)
                                Text(dateHeader, color = SrMute, fontSize = 12.sp)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            SrButton(t(lang, "বাংলা", "English"), pill = true, compact = true) {
                                updateData { it.copy(cfg = it.cfg.copy(lang = if (lang == "en") "bn" else "en")) }
                            }
                            SrButton(
                                t(lang, "Urge help", "সাহায্য"),
                                amber = true,
                                pill = true,
                                compact = true,
                                leadingIcon = Icons.Outlined.Schedule
                            ) { showSos = true }
                        }
                    }
                },
                bottomBar = {
                    Column(Modifier.background(SrCard)) {
                        HorizontalDivider(color = SrLine, thickness = 1.dp)
                        CompactNavBar(containerColor = SrCard) {
                            val items = listOf(
                                Triple("home", t(lang, "Today", "আজ"), Icons.Outlined.Home),
                                Triple("insights", t(lang, "Insights", "বিশ্লেষণ"), Icons.Outlined.BarChart),
                                Triple("notes", t(lang, "Notes", "নোট"), Icons.Outlined.Description),
                                Triple("settings", t(lang, "Settings", "সেটিংস"), Icons.Outlined.Settings)
                            )
                            items.forEach { (id, lbl, icon) ->
                                CompactNavItem(
                                    selected = activeTab == id,
                                    onClick = { activeTab = id },
                                    label = lbl,
                                    selectedColor = SrGreen,
                                    unselectedColor = SrMute
                                ) {
                                    Icon(icon, contentDescription = null)
                                }
                            }
                        }
                    }
                }
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    when (activeTab) {
                        "home" -> HomeScreen(
                            data = data, analysis = analysis, forecast = forecast,
                            today = today, viewMonth = viewMonth, onChangeMonth = { viewMonth = it },
                            onToggleDay = { k, v ->
                                updateData { cur ->
                                    val nextDays = cur.days.toMutableMap()
                                    if (v == null) nextDays.remove(k) else nextDays[k] = v
                                    var next = cur.copy(days = nextDays)
                                    if (v == "x" && k == todayStr) next = activateStopAndRecovery(next, k)
                                    next
                                }
                            },
                            onOpenRelapseForm = { logFormType = "fall" },
                            onOpenNotWell = { showNotWell = true },
                            onToggleStopCheck = { idx ->
                                updateData { cur ->
                                    val chks = cur.recovery.stopChecks.toMutableList()
                                    while (chks.size <= idx) chks.add(false)
                                    chks[idx] = !chks[idx]
                                    cur.copy(recovery = cur.recovery.copy(stopChecks = chks))
                                }
                            },
                            onStartRecovery = { updateData { it.copy(recovery = it.recovery.copy(startDate = todayStr)) } },
                            onSetRecoveryEnergy = { e ->
                                updateData { cur ->
                                    val dl = cur.recovery.dailyLogs.toMutableMap()
                                    val existing = dl[todayStr] ?: RecoveryDailyLog()
                                    dl[todayStr] = existing.copy(energy = e)
                                    cur.copy(recovery = cur.recovery.copy(dailyLogs = dl))
                                }
                            },
                            onToggleRecoveryTask = { idx ->
                                updateData { cur ->
                                    val dl = cur.recovery.dailyLogs.toMutableMap()
                                    val existing = dl[todayStr] ?: RecoveryDailyLog()
                                    val ts = existing.tasks.toMutableList()
                                    while (ts.size <= idx) ts.add(false)
                                    ts[idx] = !ts[idx]
                                    dl[todayStr] = existing.copy(tasks = ts)
                                    cur.copy(recovery = cur.recovery.copy(dailyLogs = dl))
                                }
                            },
                            onSaveCheckin = { ci ->
                                updateData { cur -> cur.copy(checkins = cur.checkins + (todayStr to ci)) }
                                ReminderScheduler.cancelDailyNotification(context)
                            },
                            onToggleDailyNoti = {
                                requestNotiPermissionIfNeeded()
                                updateData { cur -> cur.copy(cfg = cur.cfg.copy(dailyNotiEnabled = !cur.cfg.dailyNotiEnabled)) }
                                ReminderScheduler.syncAlarms(context)
                            },
                            onLogReturn = { task, mins, target ->
                                updateData { cur -> cur.copy(returns = cur.returns + ReturnEntry(java.time.Instant.now().toString(), task, mins, target)) }
                            },
                            onLogRest = { reason, result ->
                                updateData { cur -> cur.copy(rests = cur.rests + RestEntry(java.time.Instant.now().toString(), reason, result)) }
                            },
                            onOpenDayDetails = { d -> detailDate = d }
                        )
                        "insights" -> InsightsScreen(
                            data = data, analysis = analysis, forecast = forecast, today = today,
                            onSetPeakNoti = { enabled, hour ->
                                if (enabled) requestNotiPermissionIfNeeded()
                                updateData { cur -> cur.copy(cfg = cur.cfg.copy(peakNotiEnabled = enabled, peakNotiHour = hour)) }
                                ReminderScheduler.syncAlarms(context)
                            }
                        )
                        "notes" -> NotesScreen(
                            data = data,
                            onAddFall = { logFormType = "fall" },
                            onAddUrge = { logFormType = "urge" },
                            onDeleteNote = { id -> updateData { cur -> cur.copy(log = cur.log.filterNot { it.id == id }) } }
                        )
                        "settings" -> SettingsScreen(
                            data = data,
                            onOpenPlanSheet = { showPlanSheet = true },
                            onOpenPinSheet = { showPinSheet = true },
                            onExportBackup = { exportLauncher.launch("streakreport-backup.json") },
                            onImportBackup = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            onAddPlanRule = { rule -> updateData { cur -> cur.copy(cfg = cur.cfg.copy(plans = cur.cfg.plans + rule)) } },
                            onDeletePlanRule = { idx -> updateData { cur -> cur.copy(cfg = cur.cfg.copy(plans = cur.cfg.plans.filterIndexed { i, _ -> i != idx })) } }
                        )
                    }
                }
            }

            if (showNotWell) {
                NotFeelingWellSheet(
                    lang = lang,
                    onStartResetTimer = {
                        val resetUntil = System.currentTimeMillis() + 10 * 60_000L
                        srUiPrefs.edit().putLong("urge_reset_until", resetUntil).apply()
                        ReminderScheduler.scheduleStopModeEnd(context, resetUntil)
                        com.focusguard.streakreport.dangerzone.DangerZoneVibrateService.syncWithState(context)
                        hostScope.launch(Dispatchers.IO) { dpc.enforceEmergencyRestrictedPolicy(true) }
                        dpc.lockDeviceNow()
                    },
                    onEndResetTimer = {
                        srUiPrefs.edit().putLong("urge_reset_until", 0L).apply()
                        com.focusguard.streakreport.dangerzone.DangerZoneVibrateService.syncWithState(context)
                        hostScope.launch(Dispatchers.IO) {
                            if (!repo.isStopModeOrResetActive()) {
                                dpc.enforceEmergencyRestrictedPolicy(false)
                            }
                        }
                    },
                    onDismiss = { showNotWell = false },
                    onFinish = { entry ->
                        showNotWell = false
                        updateData { cur ->
                            var next = cur.copy(highrisk = cur.highrisk + entry)
                            if (entry.outcome == "happened") {
                                next = next.copy(days = next.days + (entry.date to "x"))
                                next = activateStopAndRecovery(next, entry.date)
                            }
                            next
                        }
                    }
                )
            }
            if (logFormType != null) {
                LogFormSheet(
                    lang = lang, type = logFormType!!, actsList = actsList,
                    onDismiss = { logFormType = null },
                    onSave = { entry ->
                        val tType = logFormType
                        logFormType = null
                        updateData { cur ->
                            var next = cur.copy(log = cur.log + entry)
                            if (tType == "fall") {
                                next = next.copy(days = next.days + (entry.date to "x"))
                                next = activateStopAndRecovery(next, entry.date)
                            }
                            next
                        }
                    }
                )
            }
            if (showSos) {
                SosHelpSheet(
                    lang = lang, actsList = actsList, letter = data.cfg.letter,
                    onClose = { showSos = false },
                    onGotThrough = { showSos = false; logFormType = "urge" }
                )
            }
            if (showPlanSheet) {
                UrgePlanSheet(
                    lang = lang, actsList = actsList, letter = data.cfg.letter,
                    onCancel = { showPlanSheet = false },
                    onSave = { newActs, newLetter ->
                        showPlanSheet = false
                        updateData { cur -> cur.copy(cfg = cur.cfg.copy(acts = newActs, letter = newLetter)) }
                    }
                )
            }
            if (showPinSheet) {
                PinSetupSheet(
                    lang = lang, hasPin = data.cfg.pinHash != null,
                    onCancel = {
                        srUiPrefs.edit().putBoolean("pin_prompted_once", true).apply()
                        showPinSheet = false
                    },
                    onTurnOff = {
                        srUiPrefs.edit().putBoolean("pin_prompted_once", true).apply()
                        showPinSheet = false
                        updateData { cur -> cur.copy(cfg = cur.cfg.copy(pinHash = null)) }
                    },
                    onSavePin = { pin ->
                        srUiPrefs.edit().putBoolean("pin_prompted_once", true).apply()
                        showPinSheet = false
                        updateData { cur -> cur.copy(cfg = cur.cfg.copy(pinHash = StreakRepository.sha256Pin(pin))) }
                    }
                )
            }
            if (requiresDailyCheckin && !locked) {
                MandatoryCheckinSheet(
                    lang = lang,
                    onSave = { ci ->
                        updateData { cur -> cur.copy(checkins = cur.checkins + (todayStr to ci)) }
                        ReminderScheduler.cancelDailyNotification(context)
                    }
                )
            }
            val targetDetailDate = detailDate
            if (targetDetailDate != null) {
                DayDetailSheet(
                    lang = lang,
                    dateStr = targetDetailDate,
                    dayStatus = data.days[targetDetailDate],
                    checkin = data.checkins[targetDetailDate],
                    logs = data.log.filter { it.date == targetDetailDate },
                    highRisks = data.highrisk.filter { it.date == targetDetailDate },
                    onDismiss = { detailDate = null }
                )
            }
            val pinHash = data.cfg.pinHash
            if (locked && pinHash != null) {
                LockOverlay(lang = lang, pinHash = pinHash) { locked = false }
            }
        }
    }
}
