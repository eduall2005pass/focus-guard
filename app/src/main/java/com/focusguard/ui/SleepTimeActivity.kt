package com.focusguard.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessAlarm
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.R
import com.focusguard.policy.DowntimeManager
import com.focusguard.policy.HighRiskHourGuard
import com.focusguard.policy.PolicyConfig
import com.focusguard.policy.PolicyConfigRepository
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class SleepTimeActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_BLOCKED_APP = "extra_blocked_app"

        fun launch(context: Context, blockedPackage: String? = null) {
            try {
                val intent = Intent(context, SleepTimeActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                    if (!blockedPackage.isNullOrBlank()) {
                        putExtra(EXTRA_BLOCKED_APP, blockedPackage)
                    }
                }
                context.startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    private var blockedAppLabel by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DowntimeManager.ensureConfigLoaded(applicationContext)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setTurnScreenOn(false)
        setShowWhenLocked(false)
        enableEdgeToEdge()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!DowntimeManager.isDowntimeActive(applicationContext)) {
                    isEnabled = false
                    finish()
                }
            }
        })

        blockedAppLabel = extractBlockedAppLabel(intent)

        setContent {
            SleepTimeScreen(
                blockedAppName = blockedAppLabel,
                onDowntimeEnded = {
                    if (!isFinishing && !isDestroyed) {
                        finish()
                    }
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (!DowntimeManager.isDowntimeActive(applicationContext)) {
            finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        blockedAppLabel = extractBlockedAppLabel(intent)
    }

    private fun extractBlockedAppLabel(intent: Intent?): String? {
        val blockedPkg = intent?.getStringExtra(Intent.EXTRA_PACKAGE_NAME)
            ?: intent?.getStringExtra(EXTRA_BLOCKED_APP)
        return resolveAppLabel(blockedPkg)
    }

    private fun resolveAppLabel(packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            packageName
        }
    }
}

private data class NightAppShortcut(
    val label: String,
    val packages: List<String>,
    val icon: ImageVector,
    val accent: Color
)

private val KNOWN_NIGHT_SHORTCUTS: Map<String, NightAppShortcut> = mapOf(
    "com.greentech.quran" to NightAppShortcut(
        label = "Quran",
        packages = listOf("com.greentech.quran"),
        icon = Icons.Rounded.AutoStories,
        accent = Color(0xFF2DD4BF)
    ),
    "com.google.android.apps.maps" to NightAppShortcut(
        label = "Maps",
        packages = listOf("com.google.android.apps.maps"),
        icon = Icons.Rounded.LocationOn,
        accent = Color(0xFF38BDF8)
    ),
    "com.ubercab" to NightAppShortcut(
        label = "Uber",
        packages = listOf("com.ubercab"),
        icon = Icons.Rounded.DirectionsCar,
        accent = Color(0xFFE2E8F0)
    ),
    "com.brilliant.connect.com.bd" to NightAppShortcut(
        label = "Brilliant",
        packages = listOf("com.brilliant.connect.com.bd"),
        icon = Icons.Rounded.ChatBubbleOutline,
        accent = Color(0xFFA78BFA)
    )
)

private val ESSENTIAL_PHONE_PACKAGES = listOf(
    "com.samsung.android.dialer",
    "com.google.android.dialer",
    "com.android.dialer"
)

private val ESSENTIAL_CLOCK_PACKAGES = listOf(
    "com.sec.android.app.clockpackage",
    "com.google.android.deskclock",
    "com.android.deskclock"
)

private fun buildNightAppShortcuts(
    context: Context,
    allowedPackages: Set<String>
): List<NightAppShortcut> {
    val shortcuts = mutableListOf(
        NightAppShortcut(
            label = "Phone",
            packages = ESSENTIAL_PHONE_PACKAGES,
            icon = Icons.Rounded.Call,
            accent = Color(0xFF34D399)
        ),
        NightAppShortcut(
            label = "Clock",
            packages = ESSENTIAL_CLOCK_PACKAGES,
            icon = Icons.Rounded.AccessAlarm,
            accent = Color(0xFFFBBF24)
        )
    )

    val essentialCovered = (ESSENTIAL_PHONE_PACKAGES + ESSENTIAL_CLOCK_PACKAGES + context.packageName).toSet()
    val pm = context.packageManager

    val orderedAllowed = buildList {
        KNOWN_NIGHT_SHORTCUTS.keys.forEach { pkg ->
            if (pkg in allowedPackages) add(pkg)
        }
        allowedPackages.forEach { pkg ->
            if (pkg !in KNOWN_NIGHT_SHORTCUTS && pkg !in essentialCovered) {
                add(pkg)
            }
        }
    }

    for (pkg in orderedAllowed) {
        val known = KNOWN_NIGHT_SHORTCUTS[pkg]
        if (known != null) {
            shortcuts.add(known)
        } else {
            val label = try {
                val info = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(info).toString().ifBlank { pkg.substringAfterLast('.') }
            } catch (_: Exception) {
                pkg.substringAfterLast('.')
            }
            shortcuts.add(
                NightAppShortcut(
                    label = label,
                    packages = listOf(pkg),
                    icon = Icons.Rounded.Apps,
                    accent = Color(0xFF93C5FD)
                )
            )
        }
    }

    return shortcuts
}

private fun formatHourMinute12(hour: Int, minute: Int): String {
    val ap = if (hour >= 12) "PM" else "AM"
    val h12 = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    return String.format(Locale.US, "%d:%02d %s", h12, minute, ap)
}

@Composable
private fun SleepTimeScreen(
    blockedAppName: String?,
    onDowntimeEnded: () -> Unit
) {
    val context = LocalContext.current
    remember(context) { PolicyConfigRepository.getInstance(context) }
    val policyConfig by PolicyConfigRepository.configFlow.collectAsState()

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(30_000L)
        }
    }

    LaunchedEffect(nowMillis, policyConfig) {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        if (!DowntimeManager.isDowntimeActive(context, cal)) {
            onDowntimeEnded()
        }
    }

    val clockText = remember(nowMillis) {
        SimpleDateFormat("h:mm a", Locale.US).format(Date(nowMillis))
    }

    val nowCal = remember(nowMillis) { Calendar.getInstance().apply { timeInMillis = nowMillis } }
    val isNightlyActive = remember(nowMillis, policyConfig) {
        DowntimeManager.isNightlyDowntimeActive(nowCal)
    }
    val isHighRiskOnly = remember(nowMillis, policyConfig) {
        !isNightlyActive && DowntimeManager.isHighRiskHourActive(context, nowCal)
    }
    val activeHighRiskBlock = remember(nowMillis, isHighRiskOnly) {
        if (isHighRiskOnly) computeActiveHighRiskBlock(nowCal) else null
    }
    val (remainingLabel, progressFraction) = remember(nowMillis, policyConfig, isHighRiskOnly) {
        if (isHighRiskOnly) {
            computeHighRiskProgress(nowMillis)
        } else {
            computeSleepProgress(nowMillis, policyConfig)
        }
    }
    val scheduleBadgeText = if (isHighRiskOnly && activeHighRiskBlock != null) {
        "${formatHourMinute12(activeHighRiskBlock.first, 0)} – ${formatHourMinute12(activeHighRiskBlock.second % 24, 0)}"
    } else {
        "${formatHourMinute12(policyConfig.downtimeStartHour, policyConfig.downtimeStartMinute)} – ${formatHourMinute12(policyConfig.downtimeEndHour, policyConfig.downtimeEndMinute)}"
    }
    val pausedUntilText = if (isHighRiskOnly && activeHighRiskBlock != null) {
        formatHourMinute12(activeHighRiskBlock.second % 24, 0)
    } else {
        formatHourMinute12(policyConfig.downtimeEndHour, policyConfig.downtimeEndMinute)
    }
    val modeTitle = if (isHighRiskOnly) "High-Risk Hour Protection Active" else "Sleep Time" 

    val nightApps = remember(policyConfig.downtimeAllowedPackages, context) {
        buildNightAppShortcuts(context, policyConfig.downtimeAllowedPackages)
    }

    val bgColor = Color(0xFF070912)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(360.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.bg_night_sleep),
                contentDescription = "Night Sky",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0x1A070912),
                            0.50f to Color(0x00070912),
                            0.85f to Color(0xBF070912),
                            1.0f to bgColor
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0x99080D1C),
                    modifier = Modifier.border(
                        width = 1.dp,
                        color = Color(0x33A5B4FC),
                        shape = RoundedCornerShape(50)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFCD34D))
                        )
                        Text(
                            text = scheduleBadgeText,
                            color = Color(0xFFE0E7FF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (!blockedAppName.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xBF0B1020),
                        modifier = Modifier.border(
                            width = 1.dp,
                            color = Color(0x4DFCD34D),
                            shape = RoundedCornerShape(50)
                        )
                    ) {
                        Text(
                            text = "$blockedAppName paused until $pausedUntilText",
                            color = Color(0xFFFEF3C7),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(64.dp))
                Text(
                    text = clockText,
                    color = Color.White,
                    fontSize = 52.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-1.2).sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = modeTitle,
                    color = Color(0xFFE2E8F0),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(18.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x2E94A3B8))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progressFraction.coerceIn(0.03f, 1.0f))
                                .height(5.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color(0xFF818CF8), Color(0xFFFCD34D))
                                    )
                                )
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = remainingLabel,
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color(0xB30F1426))
                    .border(
                        width = 1.dp,
                        color = Color(0x1AFFFFFF),
                        shape = RoundedCornerShape(26.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 14.dp)
            ) {
                val dockModifier = if (nightApps.size > 6) {
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                } else {
                    Modifier.fillMaxWidth()
                }
                val dockArrangement = if (nightApps.size > 6) {
                    Arrangement.spacedBy(8.dp)
                } else {
                    Arrangement.SpaceEvenly
                }

                Row(
                    modifier = dockModifier,
                    horizontalArrangement = dockArrangement
                ) {
                    nightApps.forEach { app ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { launchNightApp(context, app) }
                                .padding(vertical = 4.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(app.accent.copy(alpha = 0.16f))
                                    .border(
                                        width = 1.dp,
                                        color = app.accent.copy(alpha = 0.3f),
                                        shape = RoundedCornerShape(14.dp)
                                    )
                            ) {
                                Icon(
                                    imageVector = app.icon,
                                    contentDescription = app.label,
                                    tint = app.accent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                text = app.label,
                                color = Color(0xFFCBD5E1),
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun launchNightApp(context: Context, app: NightAppShortcut) {
    val pm = context.packageManager
    for (pkg in app.packages) {
        try {
            val launchIntent = pm.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                return
            }
        } catch (_: Exception) {
        }
    }
    if (app.label == "Phone") {
        try {
            val dialIntent = Intent(Intent.ACTION_DIAL).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(dialIntent)
            return
        } catch (_: Exception) {
        }
    }
    try {
        Toast.makeText(context, "${app.label} is not available", Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
    }
}

private fun computeActiveHighRiskBlock(cal: Calendar): Pair<Int, Int> {
    val lockedHours = HighRiskHourGuard.getLockedHours()
    val currentHour = cal.get(Calendar.HOUR_OF_DAY)
    if (currentHour !in lockedHours) return currentHour to ((currentHour + 1) % 24)
    var start = currentHour
    var guard = 0
    while (guard < 24 && ((start + 23) % 24) in lockedHours) {
        start = (start + 23) % 24
        guard++
    }
    var end = (currentHour + 1) % 24
    guard = 0
    while (guard < 24 && end in lockedHours) {
        end = (end + 1) % 24
        guard++
    }
    return start to end
}

private fun computeHighRiskProgress(nowMillis: Long): Pair<String, Float> {
    val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val (startHour, endHour) = computeActiveHighRiskBlock(cal)
    val nowMins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    val startMins = startHour * 60
    val endMins = endHour * 60
    val totalMins = (if (startMins < endMins) endMins - startMins else (1440 - startMins) + endMins).coerceAtLeast(1)
    val elapsed = if (startMins < endMins) {
        (nowMins - startMins).coerceIn(0, totalMins)
    } else {
        (if (nowMins >= startMins) nowMins - startMins else (1440 - startMins) + nowMins).coerceIn(0, totalMins)
    }
    val remainingMins = (totalMins - elapsed).coerceAtLeast(0)
    val rh = remainingMins / 60
    val rm = remainingMins % 60
    val label = when {
        remainingMins == 0 -> "Unlocking now"
        rh > 0 -> "${rh}h ${rm}m left"
        else -> "${rm}m left"
    }
    val fraction = (elapsed.toFloat() / totalMins.toFloat()).coerceIn(0.0f, 1.0f)
    return label to fraction
}

private fun computeSleepProgress(nowMillis: Long, config: PolicyConfig): Pair<String, Float> {
    val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    if (!DowntimeManager.isDowntimeActive(cal)) {
        return "Unlocked" to 1.0f
    }

    val nowMins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    val startMins = config.downtimeStartHour * 60 + config.downtimeStartMinute
    val endMins = config.downtimeEndHour * 60 + config.downtimeEndMinute

    if (startMins == endMins) {
        return "Unlocked" to 1.0f
    }

    val totalDowntimeMins = (if (startMins <= endMins) {
        endMins - startMins
    } else {
        (1440 - startMins) + endMins
    }).coerceAtLeast(1)

    val rawElapsed = if (startMins <= endMins) {
        (nowMins - startMins).coerceIn(0, totalDowntimeMins)
    } else {
        val elapsed = if (nowMins >= startMins) {
            nowMins - startMins
        } else {
            (1440 - startMins) + nowMins
        }
        elapsed.coerceIn(0, totalDowntimeMins)
    }

    val remainingMins = (totalDowntimeMins - rawElapsed).coerceAtLeast(0)
    val rh = remainingMins / 60
    val rm = remainingMins % 60
    val label = when {
        remainingMins == 0 -> "Unlocking now"
        rh > 0 -> "${rh}h ${rm}m left"
        else -> "${rm}m left"
    }
    val fraction = (rawElapsed.toFloat() / totalDowntimeMins.toFloat()).coerceIn(0.0f, 1.0f)
    return label to fraction
}
