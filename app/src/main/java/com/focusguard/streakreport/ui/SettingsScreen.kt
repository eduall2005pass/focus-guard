package com.focusguard.streakreport.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.streakreport.logic.StringsBn.t
import com.focusguard.streakreport.model.AppData
import com.focusguard.streakreport.model.Constants
import com.focusguard.streakreport.model.PlanRule
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.focusguard.policy.HighRiskHourGuard
import com.focusguard.streakreport.dangerzone.DangerZonePrefs
import com.focusguard.streakreport.dangerzone.DangerZoneVibrateService
import kotlinx.coroutines.delay
import com.focusguard.streakreport.ui.theme.*

@Composable
fun SettingsScreen(
    data: AppData,
    onOpenPlanSheet: () -> Unit,
    onOpenPinSheet: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onAddPlanRule: (PlanRule) -> Unit,
    onDeletePlanRule: (Int) -> Unit
) {
    val lang = data.cfg.lang
    var planWhen by remember { mutableStateOf("alone") }
    var planThen by remember { mutableStateOf("") }
    var planMsg by remember { mutableStateOf("") }
    var planErr by remember { mutableStateOf(false) }

    val whenLabels = mapOf(
        "alone" to t(lang, "I am alone", "আমি একা"),
        "lonely" to t(lang, "I feel lonely", "আমার নিঃসঙ্গ লাগে"),
        "bored" to t(lang, "I feel bored", "আমার বোর লাগে"),
        "phone" to t(lang, "I use my phone at night", "আমি রাতে ফোন ব্যবহার করি"),
        "stress" to t(lang, "Stress is high", "চাপ বেশি"),
        "sleep" to t(lang, "I slept under 6 hours", "৬ ঘণ্টার কম ঘুমিয়েছি"),
        "mood" to t(lang, "My mood is low", "মন খারাপ"),
        "exam" to t(lang, "I have exam pressure", "পরীক্ষার চাপ")
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SrCardBox(modifier = Modifier) {
                @Composable
                fun rowBtn(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(icon, contentDescription = title, tint = SrText, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp, color = SrText)
                            Text(sub, color = SrMute, fontSize = 12.5.sp)
                        }
                    }
                }
                rowBtn(Icons.Outlined.Schedule, t(lang, "Urge help plan", "ইচ্ছা সামলানোর প্ল্যান"), t(lang, "Your actions and a message to yourself", "কী করবেন, আর নিজের জন্য বার্তা"), onOpenPlanSheet)
                HorizontalDivider(color = SrLine)
                rowBtn(Icons.Outlined.Lock, t(lang, "PIN lock", "PIN লক"), t(lang, "Keep others out of this page", "অন্য কেউ যেন খুলতে না পারে"), onOpenPinSheet)
                HorizontalDivider(color = SrLine)
                rowBtn(Icons.Outlined.Download, t(lang, "Export backup", "ব্যাকআপ নামান"), t(lang, "Save days and notes to a file", "দিন ও নোট ফাইলে রাখুন"), onExportBackup)
                HorizontalDivider(color = SrLine)
                rowBtn(Icons.Outlined.Upload, t(lang, "Import backup", "ব্যাকআপ ফিরিয়ে আনুন"), t(lang, "Restore from a file", "ফাইল থেকে ফেরত আনুন"), onImportBackup)
            }
        }

        item {
            val ctx = LocalContext.current
            var highRiskEnabled by remember { mutableStateOf(HighRiskHourGuard.isEnabled()) }
            var lockedHours by remember { mutableStateOf(HighRiskHourGuard.getLockedHours().sorted()) }
            LaunchedEffect(Unit) {
                HighRiskHourGuard.ensureLoaded(ctx)
                highRiskEnabled = HighRiskHourGuard.isEnabled()
                lockedHours = HighRiskHourGuard.getLockedHours().sorted()
            }
            SrCardBox(modifier = Modifier) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = t(lang, "High-Risk Hour Lock", "হাই-রিস্ক আওয়ার লক"),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = SrText
                        )
                        Text(
                            text = t(
                                lang,
                                "Managed in Admin Console → Downtime (Admin PIN required)",
                                "Admin Console → Downtime থেকে পরিবর্তন করুন (Admin PIN প্রয়োজন)"
                            ),
                            color = SrMute,
                            fontSize = 12.5.sp
                        )
                    }
                    Text(
                        text = if (highRiskEnabled) t(lang, "ON", "চালু") else t(lang, "OFF", "বন্ধ"),
                        color = if (highRiskEnabled) SrGreen else SrMute,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (highRiskEnabled) SrGreen.copy(alpha = 0.14f) else SrTile)
                            .border(1.dp, if (highRiskEnabled) SrGreen.copy(alpha = 0.5f) else SrLine, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                if (highRiskEnabled && lockedHours.isNotEmpty()) {
                    Text(
                        text = t(lang, "Active locked hours: ", "লক থাকা সময়: ") +
                            lockedHours.joinToString(", ") { HighRiskHourGuard.formatHourRange12h(it) },
                        color = SrAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }

        item {
            val ctx = LocalContext.current
            var dzCfg by remember { mutableStateOf(DangerZonePrefs.load(ctx)) }
            var dzStatus by remember { mutableStateOf("") }
            var dzLoading by remember { mutableStateOf(false) }
            var cancelCapture by remember { mutableStateOf<(() -> Unit)?>(null) }
            var stopActive by remember { mutableStateOf(DangerZoneVibrateService.isStopModeOrResetActiveSafe(ctx)) }

            // Stop Mode and the 10-minute reset both start and expire on their own.
            LaunchedEffect(data.recovery.stopModeUntil) {
                while (true) {
                    stopActive = DangerZoneVibrateService.isStopModeOrResetActiveSafe(ctx)
                    delay(2_000L)
                }
            }
            DisposableEffect(Unit) { onDispose { cancelCapture?.invoke() } }

            fun lockedNow(): Boolean {
                stopActive = DangerZoneVibrateService.isStopModeOrResetActiveSafe(ctx)
                return stopActive
            }

            @SuppressLint("MissingPermission")
            fun captureFreshLocation() {
                val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: run {
                    dzStatus = t(lang, "Location service unavailable.", "Location সার্ভিস পাওয়া যায়নি।")
                    return
                }
                cancelCapture?.invoke()
                val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                    .filter { it in lm.allProviders && lm.isProviderEnabled(it) }
                if (providers.isEmpty()) {
                    dzStatus = t(lang, "Turn on location and try again.", "Location চালু করে আবার চেষ্টা করুন।")
                    return
                }
                dzLoading = true
                dzStatus = t(lang, "Getting fresh GPS fix...", "নতুন GPS লোকেশন নেওয়া হচ্ছে...")

                val maxAcc = DangerZonePrefs.MAX_SAVE_ACCURACY_M
                val handler = Handler(Looper.getMainLooper())
                var bestAcc = Float.MAX_VALUE
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (!location.hasAccuracy()) return
                        bestAcc = minOf(bestAcc, location.accuracy)
                        if (location.accuracy > maxAcc) return
                        cancelCapture?.invoke()
                        if (lockedNow()) return
                        DangerZonePrefs.saveLocation(ctx, location.latitude, location.longitude, location.accuracy)
                        dzCfg = DangerZonePrefs.load(ctx)
                        dzStatus = t(lang, "Saved fresh fix (±${location.accuracy.toInt()}m)", "নতুন লোকেশন সেভ হয়েছে (±${location.accuracy.toInt()}m)")
                        DangerZoneVibrateService.syncWithState(ctx)
                    }
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                }
                val timeout = Runnable {
                    cancelCapture?.invoke()
                    val got = if (bestAcc == Float.MAX_VALUE) "-" else "±${bestAcc.toInt()}m"
                    dzStatus = t(lang, "Not saved: GPS too weak ($got, need ±${maxAcc.toInt()}m). Try near a window.", "সেভ হয়নি: GPS দুর্বল ($got, দরকার ±${maxAcc.toInt()}m)। জানালার কাছে চেষ্টা করুন।")
                }
                cancelCapture = {
                    handler.removeCallbacks(timeout)
                    lm.removeUpdates(listener)
                    dzLoading = false
                    cancelCapture = null
                }
                try {
                    providers.forEach { lm.requestLocationUpdates(it, 1_000L, 0f, listener, Looper.getMainLooper()) }
                    handler.postDelayed(timeout, 30_000L)
                } catch (_: Exception) {
                    cancelCapture?.invoke()
                    dzStatus = t(lang, "Could not request location.", "লোকেশন চাওয়া যায়নি।")
                }
            }

            val permLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                if (grants[android.Manifest.permission.ACCESS_FINE_LOCATION] == true) {
                    captureFreshLocation()
                } else {
                    dzStatus = t(lang, "Location permission required.", "Location permission প্রয়োজন।")
                }
            }

            SrCardBox {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(t(lang, "Danger Zone Guard (Room / Bed)", "ডেঞ্জার জোন গার্ড (রুম / বিছানা)"), fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp)
                        Text(
                            if (stopActive) t(lang, "Locked while Stop Mode is active", "Stop Mode চালু থাকায় লক আছে")
                            else t(lang, "Vibrates only when Stop Mode ON + Screen unlocked + inside radius", "Stop Mode চালু + Screen unlocked + দূরত্বের ভেতরে হলেই vibrate করবে"),
                            color = if (stopActive) SrRed else SrMute,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = dzCfg.enabled,
                        enabled = !stopActive,
                        onCheckedChange = { on ->
                            if (!lockedNow()) {
                                DangerZonePrefs.setEnabled(ctx, on)
                                dzCfg = DangerZonePrefs.load(ctx)
                                DangerZoneVibrateService.syncWithState(ctx)
                            }
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = SrGreen)
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(t(lang, "Safe distance radius", "সুরক্ষা দূরত্ব"), color = SrMute, fontSize = 11.5.sp)
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DangerZonePrefs.RADIUS_OPTIONS.forEach { m ->
                        val active = dzCfg.radiusMeters == m
                        Text(
                            text = "${m}m",
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) SrGreen else SrMute,
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) SrGreen.copy(alpha = 0.16f) else SrTile)
                                .border(1.dp, if (active) SrGreen else SrLine, RoundedCornerShape(9.dp))
                                .clickable(enabled = !stopActive) {
                                    if (!lockedNow()) {
                                        DangerZonePrefs.setRadiusMeters(ctx, m)
                                        dzCfg = DangerZonePrefs.load(ctx)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SrButton(
                        if (dzLoading) t(lang, "Locating...", "খুঁজছে...") else t(lang, "Save My Room Location", "আমার রুম লোকেশন সেভ করুন"),
                        modifier = Modifier.weight(1f),
                        primary = true
                    ) {
                        if (dzLoading || lockedNow()) return@SrButton
                        val granted = ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (granted) captureFreshLocation()
                        else permLauncher.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
                    }
                    if (dzCfg.hasLocation && !stopActive) {
                        SrButton(t(lang, "Clear", "মুছুন")) {
                            if (!lockedNow()) {
                                DangerZonePrefs.clearLocation(ctx)
                                dzCfg = DangerZonePrefs.load(ctx)
                                dzStatus = ""
                                DangerZoneVibrateService.syncWithState(ctx)
                            }
                        }
                    }
                }

                val infoText = when {
                    dzStatus.isNotEmpty() -> dzStatus
                    dzCfg.hasLocation -> t(lang, "Saved (±${dzCfg.accuracyMeters.toInt()}m, radius ${dzCfg.radiusMeters}m)", "সেভ করা আছে (±${dzCfg.accuracyMeters.toInt()}m, ব্যাসার্ধ ${dzCfg.radiusMeters}m)")
                    else -> t(lang, "No location saved yet.", "এখনো লোকেশন সেভ করা হয়নি।")
                }
                Text(infoText, color = SrMute, fontSize = 11.5.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }

        item {
            SrCardBox {
                Text(t(lang, "If–then plans", "যদি–তাহলে পরিকল্পনা"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(t(lang, "Add a plan for a situation that may raise your risk.", "ঝুঁকি বাড়াতে পারে এমন পরিস্থিতির জন্য পরিকল্পনা লিখুন।"), color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))

                SrDropdown(
                    t(lang, "If this applies", "যদি এটি ঘটে"),
                    whenLabels[planWhen] ?: planWhen,
                    Constants.PLAN_WHEN_KEYS.map { it to (whenLabels[it] ?: it) }
                ) { planWhen = it }

                Spacer(Modifier.height(10.dp))
                Text(t(lang, "Then I will", "তাহলে আমি করব"), color = SrMute, fontSize = 12.5.sp)
                OutlinedTextField(
                    value = planThen,
                    onValueChange = { planThen = it.take(160); planErr = false },
                    placeholder = { Text(t(lang, "Put my phone in another room", "ফোন অন্য ঘরে রাখব"), color = SrMute) },
                    singleLine = true,
                    isError = planErr,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine,
                        errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText
                    )
                )
                Spacer(Modifier.height(10.dp))
                SrButton(t(lang, "Save plan", "পরিকল্পনা সেভ"), modifier = Modifier.fillMaxWidth(), primary = true) {
                    val th = planThen.trim()
                    if (th.isBlank()) {
                        planErr = true
                        planMsg = t(lang, "Write the action for your plan.", "পরিকল্পনার কাজটি লিখুন।")
                        return@SrButton
                    }
                    onAddPlanRule(PlanRule(planWhen, th))
                    planThen = ""
                    planErr = false
                    planMsg = t(lang, "Plan saved.", "পরিকল্পনা সেভ হয়েছে।")
                }
                if (planMsg.isNotBlank()) {
                    Text(planMsg, color = if (planErr) SrRed else SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 6.dp))
                }

                data.cfg.plans.forEachIndexed { idx, p ->
                    HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
                    Text("${t(lang, "If", "যদি")} ${whenLabels[p.whenKey] ?: p.whenKey}", color = SrMute, fontSize = 12.5.sp)
                    Text(p.thenText, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, modifier = Modifier.padding(vertical = 4.dp))
                    SrButton(t(lang, "Delete", "মুছুন"), compact = true) { onDeletePlanRule(idx) }
                }
            }
        }

        item {
            BlocklistFiltersCard(lang = lang)
        }

        item {
            Text(
                t(lang, "Your data stays offline on this device only.", "আপনার তথ্য সম্পূর্ণ অফলাইনে এই ডিভাইসেই থাকে।"),
                color = SrMute, fontSize = 12.5.sp
            )
        }
    }
}
