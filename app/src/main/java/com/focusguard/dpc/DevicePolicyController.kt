package com.focusguard.dpc

import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.app.admin.SystemUpdatePolicy
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.focusguard.accessibility.AccessibilityWatchdogService
import com.focusguard.data.model.DeviceOwnerStatus
import com.focusguard.data.model.PolicyEnforcementResult
import com.focusguard.accessibility.SpinBrowserGuard
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.data.repository.ApprovedAppRegistry
import com.focusguard.data.repository.BaselineInventoryManager
import com.focusguard.policy.AppUsageLimitManager
import com.focusguard.policy.DowntimeManager
import com.focusguard.policy.DowntimeScheduler
import com.focusguard.policy.PolicyConfig
import com.focusguard.policy.PolicyConfigRepository
import com.focusguard.policy.TamperPenaltyManager
import com.focusguard.receiver.FocusGuardDeviceAdminReceiver
import com.focusguard.study.filter.StudyCoolingOffManager

class DevicePolicyController(private val context: Context) {

    private val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
    private val adminComponent = ComponentName(context, FocusGuardDeviceAdminReceiver::class.java)

    @Volatile
    private var _repository: AllowlistRepository? = null

    val baselineManager = BaselineInventoryManager(context)
    val approvedAppRegistry = ApprovedAppRegistry(context)

    private val parentalControlPrefs: SharedPreferences = run {
        val appCtx = context.applicationContext
        val dpCtx = appCtx.createDeviceProtectedStorageContext()
        ensureParentalPrefsMigrated(appCtx, dpCtx)
        dpCtx.getSharedPreferences(PREFS_PARENTAL_CONTROL, Context.MODE_PRIVATE)
    }

    fun isUserUnlocked(): Boolean {
        return try {
            userManager.isUserUnlocked
        } catch (_: Exception) {
            true
        }
    }

    private fun getRepositoryIfUnlocked(): AllowlistRepository? {
        if (!isUserUnlocked()) return null
        return _repository ?: synchronized(this) {
            _repository ?: AllowlistRepository(context.applicationContext).also {
                _repository = it
            }
        }
    }

    companion object {
        private const val TAG = "FocusGuard_DPC"

        private val parentalPrefsMigrationLock = Any()

        @Volatile
        private var parentalPrefsMigrated = false

        private fun ensureParentalPrefsMigrated(appCtx: Context, dpCtx: Context) {
            if (parentalPrefsMigrated) return
            synchronized(parentalPrefsMigrationLock) {
                if (parentalPrefsMigrated) return
                val unlocked = try {
                    appCtx.getSystemService(UserManager::class.java)?.isUserUnlocked ?: true
                } catch (_: Exception) {
                    false
                }
                if (!unlocked) return
                try {
                    dpCtx.moveSharedPreferencesFrom(appCtx, PREFS_PARENTAL_CONTROL)
                    parentalPrefsMigrated = true
                } catch (e: Exception) {
                    Log.w(TAG, "Deferred SharedPreferences migration for $PREFS_PARENTAL_CONTROL: ${e.message}")
                }
            }
        }
        const val KAHF_GUARD_DNS_HOST = "high.kahfguard.com"
        const val GALAXY_STORE_PACKAGE = "com.sec.android.app.samsungapps"
        const val PLAY_STORE_PACKAGE = "com.android.vending"
        val SCHEDULED_STORE_PACKAGES = setOf(PLAY_STORE_PACKAGE, GALAXY_STORE_PACKAGE)
        const val KNOX_SERVICE_PLUGIN_PACKAGE = "com.samsung.android.knox.ksp"
        const val PARENTAL_CARE_PACKAGE = "com.samsung.android.app.parentalcare"
        const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"
        const val GEMINI_BARD_PACKAGE = "com.google.android.apps.bard"
        const val SECURE_FOLDER_PACKAGE = "com.samsung.knox.securefolder"
        const val PREFS_PARENTAL_CONTROL = "focusguard_parental_control_prefs"
        const val KEY_PARENTAL_CONTROL_BLOCKED = "key_parental_control_blocked"
        const val KEY_FACTORY_RESET_BLOCKED = "key_factory_reset_blocked"
        const val KEY_ADB_DEBUGGING_BLOCKED = "key_adb_debugging_blocked"

        // Protected set: packages that MUST NEVER be hidden under any condition
        val CRITICAL_SYSTEM_PACKAGES = setOf(
            // Core Android OS & System Services
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.providers.settings",
            "com.android.keychain",

            // Webview & Google Play Services Framework
            "com.google.android.webview",
            "com.android.webview",
            "com.google.android.trichromelibrary",
            "com.google.android.webview.beta",
            "com.google.android.webview.dev",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.vending",
            "com.google.android.modulemetadata",

            // Package Installers & Permission Controllers
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller",
            "com.samsung.android.permissioncontroller",

            // Telephony, In-Call UI & Emergency Services (Never lock out emergency/calling)
            "com.android.phone",
            "com.android.server.telecom",
            "com.samsung.android.incallui",
            "com.samsung.android.dialer",
            "com.google.android.dialer",
            "com.android.dialer",
            "com.android.emergency",
            "com.samsung.android.emergency",
            "com.sec.android.emergencymode.service",
            "com.samsung.android.app.telephonyui",

            // Home Screen Launchers (Samsung One UI, Pixel, AOSP) - Critical: NEVER hide Home Screen
            "com.sec.android.app.launcher",
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher3",

            // Keyboards / Input Methods (Must remain available to unlock & type)
            "com.samsung.android.honeyboard",
            "com.google.android.inputmethod.latin",
            "com.touchtype.swiftkey",
            "ridmik.keyboard",
            "net.ridmik.keyboard",

            // Samsung Pass, Autofill, Biometrics, Credentials & Account components
            "com.samsung.android.samsungpass",
            "com.samsung.android.samsungpassautofill",
            "com.samsung.android.authfw",
            "com.samsung.android.biometrics.app.setting",
            "com.samsung.android.spay",
            "com.samsung.android.spaymini",
            "com.samsung.android.mobileservice",
            "com.osp.app.signin",

            // Samsung essential update & firmware maintenance components
            "com.sec.android.app.samsungapps.una2",
            "com.wssyncmldm",
            "com.sec.android.soagent",
            "com.samsung.android.app.omcagent",
            "com.sec.android.provider.badge",
            "com.samsung.android.app.smartcapture",

            // Samsung Cloud, Smart Switch & Backup Services (Must NEVER be restricted)
            "com.samsung.android.scloud",
            "com.samsung.android.scloud.backup",
            "com.samsung.android.scloud.sync",
            "com.samsung.android.scloud.developer",
            "com.samsung.android.scloud.auth",
            "com.samsung.android.shortcutbackupservice",
            "com.samsung.android.brightnessbackupservice",
            "com.samsung.android.visual.cloudcore",
            "com.samsung.android.messageguardsync",
            "com.samsung.android.smartswitchassistant",
            "com.sec.android.easyMover",
            "com.sec.android.easyMover.Agent",
            "com.samsung.android.rubin.app",
            "com.samsung.android.fmm",
            "com.android.calllogbackup",
            "com.android.wallpaperbackup",
            "com.google.android.health.connect.backuprestore",
            "com.google.android.syncadapters.calendar",
            "com.google.android.apps.restore",
            "com.google.android.backuptransport",
            "com.android.backupconfirm",
            "com.android.sharedstoragebackup",
            "com.samsung.android.knox.ksp",

            // Accessibility / Screen Reader Services
            "com.samsung.android.accessibility.talkback",
            "com.google.android.marvin.talkback",

            // Gmail: keep available through standard and emergency enforcement
            "com.google.android.gm",

            // Storage, Media, Documents & Core System Providers (CRITICAL: NEVER HIDE)
            "com.android.externalstorage",
            "com.android.providers.media",
            "com.android.providers.media.module",
            "com.google.android.providers.media.module",
            "com.android.providers.downloads",
            "com.android.providers.downloads.ui",
            "com.android.providers.contacts",
            "com.android.providers.calendar",
            "com.android.providers.telephony",
            "com.android.providers.userdictionary",
            "com.android.storagemanager",
            "com.google.android.storagemanager",
            "com.android.documentsui",
            "com.sec.android.app.myfiles",
            "com.android.mtp",
            "com.android.bluetooth",
            "com.android.nfc",
            "com.android.networkstack",
            "com.android.networkstack.tethering",
            "com.google.android.networkstack",
            "com.google.android.networkstack.tethering",
            "com.android.cellbroadcastreceiver",
            "com.android.carrierconfig",
            "com.samsung.android.lool",
            "com.samsung.android.sm.policy",
            "com.samsung.android.sdms",
            "com.sec.android.app.soundalive",
            "com.sec.android.app.camera"
        )

        // System and preinstalled packages that MUST be hidden/suspended if found on the device
        val RESTRICTED_SYSTEM_PACKAGES = setOf(
            // Browsers
            "com.android.chrome",
            "com.sec.android.app.sbrowser",
            "com.sec.android.app.sbrowser.beta",
            "com.sec.android.app.sbrowser.lite",
            "org.mozilla.firefox",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.microsoft.emmx",
            "com.brave.browser",
            "com.duckduckgo.mobile.android",
            "com.google.android.browser",
            "com.mi.globalbrowser",
            "com.coloros.browser",
            "com.vivo.browser",
            "com.transsion.phoenix",
            "com.android.browser",
            "com.UCMobile.intl",
            "com.uc.browser.en",
            "com.kiwibrowser.browser",
            "org.cromite.cromite",
            "com.vivaldi.browser",
            "com.yandex.browser",
            "com.ecosia.android",
            "mark.via.gp",
            "org.adblockplus.browser",
            "com.alohamobile.browser",

            // Google Apps & Assistants
            "com.google.android.apps.googleassistant",
            "com.google.android.apps.tachyon",

            // Video & Entertainment
            "com.google.android.youtube",
            "com.google.android.apps.youtube.music",
            "com.google.android.apps.youtube.kids",
            "com.netflix.mediaclient",
            "com.amazon.avod.thirdpartyclient",

            // Social & Feeds
            "com.facebook.katana",
            "com.facebook.lite",
            "com.facebook.orca",
            "com.facebook.services",
            "com.facebook.appmanager",
            "com.facebook.system",
            "com.instagram.android",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.twitter.android",
            "com.snapchat.android",
            "com.reddit.frontpage",
            "com.pinterest",

            // Third-party App Store / Update Managers (non-essential) & Cloud
            "com.microsoft.appmanager",
            "com.microsoft.skydrive",
            "com.amazon.appmanager",

            // Game Hub / Launchers & Bloatware
            "com.samsung.android.game.gamehome",
            "com.samsung.android.game.gametools",
            "com.samsung.android.game.gos",
            "com.samsung.android.kidsinstaller",
            "com.samsung.android.aremoji",
            "com.samsung.android.aremojieditor",
            "com.sec.android.app.chromecustomizations"
        )

        // Emergency Allowed Packages during 1-Hour Cooling-Off
        val ACCESSIBILITY_DEPENDENT_PACKAGES: Set<String> = setOf(
            SpinBrowserGuard.SPIN_BROWSER_PACKAGE,
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.telegram.messenger.beta",
            "xyz.nextalone.nagram",
            "nu.gpu.nagram"
        )

        val EMERGENCY_ALLOWED_PACKAGES = setOf(
            // 1. Phone
            "com.samsung.android.dialer",
            "com.samsung.android.incallui",
            "com.android.phone",
            "com.android.server.telecom",
            "com.google.android.dialer",
            "com.android.dialer",

            // 2. SMS / Messaging
            "com.samsung.android.messaging",
            "com.google.android.apps.messaging",
            "com.android.mms",

            // 3. Maps
            "com.google.android.apps.maps",

            // 4. Notes
            "com.samsung.android.app.notes",
            "com.google.android.keep",

            // 5. File Manager
            "com.sec.android.app.myfiles",
            "com.google.android.apps.nbu.files",
            "com.android.documentsui",

            // 6. Local Audio & Media Player
            "com.sec.android.app.music",

            // 7. Islamic & Quran/Hadith Spiritual Apps
            "com.tos.namajtime",
            "com.muslimbangla",
            "com.ihadis.ihadis",
            "com.hadithbd",
            "com.greentech.quran",
            "com.quran.labs.androidquran"
        )
    }

    /**
     * Fail-safe lock: if Focus Guard's Accessibility Service is disabled or unbound,
     * immediately suspend SPIN Safe Browser, Telegram, and Nagram so they cannot be
     * used unfiltered. When Accessibility is active again, restore only eligible apps.
     */
    fun ensureAccessibilityServicePermitted() {
        if (!isDeviceOwner()) return
        try {
            dpm.setPermittedAccessibilityServices(adminComponent, listOf(context.packageName))
        } catch (e: Exception) {
            Log.d(TAG, "setPermittedAccessibilityServices skipped: ${e.message}")
        }
    }

    fun syncAccessibilityDependentApps(accessibilityActive: Boolean) {
        if (!isDeviceOwner()) return
        try {
            val penaltyActive = try {
                TamperPenaltyManager.getInstance(context).isPenaltyActive()
            } catch (_: Exception) {
                false
            }
            if (!accessibilityActive || penaltyActive) {
                val toSuspend = ACCESSIBILITY_DEPENDENT_PACKAGES.filter { pkg ->
                    isPackageInstalled(pkg) && !isPackageCurrentlySuspended(pkg)
                }
                if (toSuspend.isNotEmpty()) {
                    dpm.setPackagesSuspended(adminComponent, toSuspend.toTypedArray(), true)
                    val why = if (!accessibilityActive) "Accessibility inactive" else "Tamper penalty active"
                    Log.w(TAG, "$why — suspended fail-safe apps: $toSuspend")
                }
                return
            }

            val downtimeActive = DowntimeManager.isDowntimeActive(context)
            val coolingOffActive = try {
                StudyCoolingOffManager.getInstance(context).isCoolingOffActive()
            } catch (_: Exception) {
                false
            }
            val usageManager = AppUsageLimitManager(context)
            val toUnsuspend = mutableListOf<String>()
            for (pkg in ACCESSIBILITY_DEPENDENT_PACKAGES) {
                if (!isPackageInstalled(pkg)) continue
                if (!isPackageAllowed(pkg)) continue
                if (usageManager.isPackageLimitExceeded(pkg)) continue
                if (coolingOffActive) continue
                if (downtimeActive && !DowntimeManager.isPackageAllowedDuringDowntime(context, pkg)) continue
                if (!isPackageCurrentlySuspended(pkg, defaultOnError = true)) continue
                toUnsuspend.add(pkg)
            }
            if (toUnsuspend.isNotEmpty()) {
                dpm.setPackagesSuspended(adminComponent, toUnsuspend.toTypedArray(), false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "syncAccessibilityDependentApps error: ${e.message}")
        }
    }

    private fun isPackageCurrentlySuspended(pkg: String, defaultOnError: Boolean = false): Boolean {
        return try {
            dpm.isPackageSuspended(adminComponent, pkg)
        } catch (e: Exception) {
            Log.w(TAG, "isPackageSuspended check failed for $pkg (fallback=$defaultOnError): ${e.message}")
            defaultOnError
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun ensureSpinBrowserUninstallBlocked() {
        if (!isDeviceOwner()) return
        try {
            if (!dpm.isUninstallBlocked(adminComponent, SpinBrowserGuard.SPIN_BROWSER_PACKAGE)) {
                dpm.setUninstallBlocked(adminComponent, SpinBrowserGuard.SPIN_BROWSER_PACKAGE, true)
                Log.i(TAG, "Blocked uninstall for SPIN Safe Browser.")
            }
        } catch (e: Exception) {
            Log.d(TAG, "Could not block uninstall for SPIN Safe Browser: ${e.message}")
        }
    }

    fun isDeviceOwner(): Boolean {
        return dpm.isDeviceOwnerApp(context.packageName)
    }

    fun isDeviceAdmin(): Boolean {
        return dpm.isAdminActive(adminComponent)
    }

    fun isParentalControlAccessBlocked(): Boolean {
        return parentalControlPrefs.getBoolean(KEY_PARENTAL_CONTROL_BLOCKED, false)
    }

    fun setParentalControlAccessBlocked(blocked: Boolean): Boolean {
        if (!isDeviceOwner()) return false
        return try {
            val success = if (blocked) {
                dpm.setApplicationHidden(adminComponent, PARENTAL_CARE_PACKAGE, false)
                val failed = dpm.setPackagesSuspended(adminComponent, arrayOf(PARENTAL_CARE_PACKAGE), true)
                failed.isEmpty()
            } else {
                val failed = dpm.setPackagesSuspended(adminComponent, arrayOf(PARENTAL_CARE_PACKAGE), false)
                dpm.setApplicationHidden(adminComponent, PARENTAL_CARE_PACKAGE, false)
                failed.isEmpty()
            }
            if (success) {
                parentalControlPrefs.edit().putBoolean(KEY_PARENTAL_CONTROL_BLOCKED, blocked).apply()
            }
            success
        } catch (e: Exception) {
            Log.e(TAG, "Error updating parental control restriction", e)
            false
        }
    }

    fun isFactoryResetBlocked(): Boolean {
        return parentalControlPrefs.getBoolean(KEY_FACTORY_RESET_BLOCKED, false)
    }

    fun setFactoryResetBlocked(blocked: Boolean): Boolean {
        if (!isDeviceOwner()) return false
        return try {
            if (blocked) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)
            }
            parentalControlPrefs.edit().putBoolean(KEY_FACTORY_RESET_BLOCKED, blocked).apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error updating factory reset restriction", e)
            false
        }
    }

    fun isAdbDebuggingBlocked(): Boolean {
        return parentalControlPrefs.getBoolean(KEY_ADB_DEBUGGING_BLOCKED, true)
    }

    fun setAdbDebuggingBlocked(blocked: Boolean): Boolean {
        if (!isDeviceOwner()) return false
        return try {
            if (blocked) {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES)
                try {
                    Settings.Global.putInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0)
                } catch (_: Exception) {
                }
            } else {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES)
            }
            parentalControlPrefs.edit().putBoolean(KEY_ADB_DEBUGGING_BLOCKED, blocked).apply()
            Log.i(TAG, "ADB debugging restriction set: blocked=$blocked")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error updating ADB debugging restriction", e)
            false
        }
    }

    fun checkAndRemediateSafeMode(): Boolean {
        if (context.packageManager.isSafeMode) {
            Log.e(TAG, "CRITICAL: Safe Mode detected on device! Forcing reboot back to normal mode.")
            rebootToNormalMode()
            return true
        }
        return false
    }

    fun rebootToNormalMode() {
        if (!isDeviceOwner()) return
        try {
            Log.w(TAG, "Rebooting device via Device Policy Controller...")
            dpm.reboot(adminComponent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to execute device reboot: ${e.message}", e)
        }
    }

    fun lockDeviceNow() {
        if (!isDeviceAdmin() && !isDeviceOwner()) return
        try {
            Log.w(TAG, "Locking device screen immediately via DevicePolicyManager...")
            dpm.lockNow()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to lock device: ${e.message}", e)
        }
    }

    fun clearInstallRestrictionForUpdate(): Boolean {
        if (!isDeviceOwner()) return false
        return try {
            Log.i(TAG, "Temporarily clearing install restrictions for maintenance/update...")
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_APPS)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
            }
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_APPS_CONTROL)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_UNINSTALL_APPS)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES)
            parentalControlPrefs.edit().putBoolean(KEY_ADB_DEBUGGING_BLOCKED, false).apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear install restrictions: ${e.message}", e)
            false
        }
    }

    fun getHomeLauncherPackages(): Set<String> {
        return try {
            val pm = context.packageManager
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
            }
            val result = mutableSetOf<String>()

            // Include the active default launcher so the user is never locked out of Home
            val defaultResolve = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(homeIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            defaultResolve?.activityInfo?.packageName?.takeIf { it.isNotBlank() && it != "android" }?.let {
                result.add(it)
            }

            // Only include system launchers, never arbitrary 3rd-party apps declaring CATEGORY_HOME
            val resolvers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(homeIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(homeIntent, 0)
            }
            for (resolveInfo in resolvers) {
                val activityInfo = resolveInfo.activityInfo ?: continue
                val appInfo = activityInfo.applicationInfo
                val isSystem = appInfo != null && (
                    (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                )
                if (isSystem && activityInfo.packageName.isNotBlank()) {
                    result.add(activityInfo.packageName)
                }
            }
            result
        } catch (e: Exception) {
            Log.w(TAG, "Error querying home launcher packages: ${e.message}")
            emptySet()
        }
    }

    fun getInputMethodPackages(): Set<String> {
        return try {
            val pm = context.packageManager
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            val enabledImes = imm?.enabledInputMethodList ?: emptyList()
            enabledImes.mapNotNull { ime ->
                val pkg = ime.packageName
                val appInfo = ime.serviceInfo?.applicationInfo ?: try {
                    pm.getApplicationInfo(pkg, 0)
                } catch (_: Exception) {
                    null
                }
                val isSystem = appInfo != null && (
                    (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                )
                if (isSystem) pkg else null
            }.toSet()
        } catch (e: Exception) {
            Log.w(TAG, "Error querying enabled input method packages: ${e.message}")
            emptySet()
        }
    }

    fun isCriticalOrProtectedPackage(pkgName: String): Boolean {
        return isCriticalOrProtectedPackageInternal(
            pkgName = pkgName,
            homeLaunchers = null,
            inputMethods = null,
            policyCfg = PolicyConfigRepository.getInstance(context).getConfig(),
            repo = getRepositoryIfUnlocked()
        )
    }

    private fun isCriticalOrProtectedPackageInternal(
        pkgName: String,
        homeLaunchers: Set<String>?,
        inputMethods: Set<String>?,
        policyCfg: PolicyConfig,
        repo: AllowlistRepository?
    ): Boolean {
        if (pkgName == PARENTAL_CARE_PACKAGE || pkgName == GEMINI_BARD_PACKAGE || pkgName == SECURE_FOLDER_PACKAGE) {
            return false
        }
        if (SCHEDULED_STORE_PACKAGES.contains(pkgName) && policyCfg.playStoreScheduleEnabled) {
            return false
        }
        if (pkgName == context.packageName ||
            CRITICAL_SYSTEM_PACKAGES.contains(pkgName) ||
            pkgName.startsWith("com.google.android.trichromelibrary") ||
            pkgName.startsWith("com.google.android.webview") ||
            pkgName == "com.android.webview"
        ) {
            return true
        }

        // Check blocklists, overrides, and usage-monitored apps BEFORE launchers/IMEs
        if (RESTRICTED_SYSTEM_PACKAGES.contains(pkgName) ||
            policyCfg.blockedOverrides.contains(pkgName) ||
            AppUsageLimitManager.isMonitoredPackage(pkgName)
        ) {
            return false
        }

        val launchers = homeLaunchers ?: getHomeLauncherPackages()
        val imes = inputMethods ?: getInputMethodPackages()
        if (launchers.contains(pkgName) || imes.contains(pkgName)) {
            return true
        }

        try {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                PackageManager.MATCH_UNINSTALLED_PACKAGES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_UNINSTALLED_PACKAGES
            }
            val appInfo = pm.getApplicationInfo(pkgName, flags)
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            if (isSystem) {
                val isCoreOsPrefix = pkgName.startsWith("android.") ||
                    pkgName.startsWith("com.android.internal") ||
                    pkgName.startsWith("com.android.server") ||
                    pkgName.startsWith("com.android.providers.") ||
                    pkgName.startsWith("com.android.networkstack") ||
                    pkgName.startsWith("com.google.android.networkstack") ||
                    pkgName.startsWith("com.android.telephony") ||
                    pkgName.startsWith("com.android.phone") ||
                    pkgName == "com.android.dialer" ||
                    pkgName == "com.google.android.dialer" ||
                    pkgName == "com.samsung.android.dialer" ||
                    pkgName.startsWith("com.android.settings") ||
                    pkgName == "com.android.packageinstaller" ||
                    pkgName == "com.google.android.packageinstaller" ||
                    pkgName == "com.samsung.android.packageinstaller" ||
                    pkgName == "com.android.permissioncontroller" ||
                    pkgName == "com.google.android.permissioncontroller" ||
                    pkgName == "com.samsung.android.permissioncontroller"
                if (isCoreOsPrefix) {
                    return true
                }
                val isExplicitlyBlocked = repo?.isExplicitlyBlocked(pkgName) == true
                val cannotExemptNoLaunchIntent = RESTRICTED_SYSTEM_PACKAGES.contains(pkgName) ||
                    policyCfg.blockedOverrides.contains(pkgName) ||
                    isExplicitlyBlocked ||
                    pkgName == SECURE_FOLDER_PACKAGE
                if (!cannotExemptNoLaunchIntent && pm.getLaunchIntentForPackage(pkgName) == null) {
                    return true
                }
            }
        } catch (_: Exception) {
        }

        return false
    }

    fun getDeviceOwnerStatus(): DeviceOwnerStatus {
        val isDO = isDeviceOwner()
        val isDA = isDeviceAdmin()
        val activeRestrictions = mutableListOf<String>()

        var privateDnsMode = 0
        var privateDnsHost: String? = null
        var isPrivateDnsLocked = false
        var isVpnRestricted = false
        var isSafeBootDisallowed = false
        var isUnknownSourcesBlocked = false
        var isUninstallBlocked = false
        var isAppsControlDisallowed = false

        if (isDO) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    privateDnsMode = dpm.getGlobalPrivateDnsMode(adminComponent)
                    privateDnsHost = dpm.getGlobalPrivateDnsHost(adminComponent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read Private DNS mode via DPM", e)
            }

            try {
                val sysHost = Settings.Global.getString(context.contentResolver, "private_dns_specifier")
                val sysMode = Settings.Global.getString(context.contentResolver, "private_dns_mode")
                if (privateDnsHost.isNullOrBlank() && !sysHost.isNullOrBlank()) {
                    privateDnsHost = sysHost
                }
                if (privateDnsMode == 0 && sysMode == "hostname") {
                    privateDnsMode = 3
                }
            } catch (_: Exception) {
            }

            try {
                val bundle = dpm.getUserRestrictions(adminComponent)
                for (key in bundle.keySet()) {
                    if (bundle.getBoolean(key)) {
                        activeRestrictions.add(key)
                    }
                }
                isPrivateDnsLocked = activeRestrictions.contains(UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
                isVpnRestricted = activeRestrictions.contains(UserManager.DISALLOW_CONFIG_VPN)
                isSafeBootDisallowed = activeRestrictions.contains(UserManager.DISALLOW_SAFE_BOOT)
                isUnknownSourcesBlocked = activeRestrictions.contains(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
                isAppsControlDisallowed = activeRestrictions.contains(UserManager.DISALLOW_APPS_CONTROL)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read user restrictions", e)
            }

            try {
                isUninstallBlocked = dpm.isUninstallBlocked(adminComponent, context.packageName)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read uninstall blocked status", e)
            }
        }

        val isAdbDebuggingBlocked = activeRestrictions.contains(UserManager.DISALLOW_DEBUGGING_FEATURES)
        val isPolicyPermanentlyLocked = isDO && isAdbDebuggingBlocked &&
            isUninstallBlocked && isAppsControlDisallowed
        val baselineCount = baselineManager.loadBaseline().size

        return DeviceOwnerStatus(
            isDeviceOwner = isDO,
            isDeviceAdmin = isDA,
            adminComponent = adminComponent.flattenToShortString(),
            privateDnsMode = privateDnsMode,
            privateDnsHost = privateDnsHost,
            isPrivateDnsLocked = isPrivateDnsLocked,
            isVpnRestricted = isVpnRestricted,
            isUninstallBlocked = isUninstallBlocked,
            isSafeBootDisallowed = isSafeBootDisallowed,
            isUnknownSourcesBlocked = isUnknownSourcesBlocked,
            isAppsControlDisallowed = isAppsControlDisallowed,
            isAdbDebuggingBlocked = isAdbDebuggingBlocked,
            isPolicyPermanentlyLocked = isPolicyPermanentlyLocked,
            baselinePackageCount = baselineCount,
            activeRestrictions = activeRestrictions
        )
    }

    fun configureKnoxServicePlugin(): Boolean {
        if (!isDeviceOwner()) return false
        return try {
            context.packageManager.getPackageInfo(KNOX_SERVICE_PLUGIN_PACKAGE, 0)

            val kspRestrictions = Bundle().apply {
                val appPolicies = Bundle().apply {
                    putBoolean("enableApplicationManagementPolicies", true)
                    putString("showGalaxyStoreApp", "Hide")
                }
                putBundle("applicationManagementPolicies", appPolicies)

                val deviceSettings = Bundle().apply {
                    putBoolean("enableDeviceSettingsPolicy", true)
                    putBoolean("hideSettingsBackupAndReset", false)
                }
                putBundle("deviceSettingsPolicy", deviceSettings)
            }

            dpm.setApplicationRestrictions(adminComponent, KNOX_SERVICE_PLUGIN_PACKAGE, kspRestrictions)
            Log.i(TAG, "Successfully applied Knox Service Plugin OEMConfig for Galaxy Store isolation without restricting Samsung Cloud.")
            true
        } catch (e: PackageManager.NameNotFoundException) {
            Log.d(TAG, "Knox Service Plugin not installed. Scoped presentation interceptor will guard Galaxy Store.")
            false
        } catch (e: Exception) {
            Log.w(TAG, "Failed to apply KSP restrictions: ${e.message}", e)
            false
        }
    }

    fun ensureAccessibilityServiceEnabled() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && isDeviceOwner()) {
            try {
                dpm.setPermissionGrantState(
                    adminComponent,
                    context.packageName,
                    android.Manifest.permission.POST_NOTIFICATIONS,
                    DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
                )
            } catch (_: Exception) {
            }
        }

        try {
            Settings.Secure.putInt(context.contentResolver, "touch_and_hold_to_search", 0)
            Settings.Secure.putString(context.contentResolver, "accessibility_button_targets", "")
        } catch (_: Exception) {
        }

        try {
            val serviceComponent = "${context.packageName}/com.focusguard.accessibility.WhatsAppCommunityAccessibilityService"
            val shortServiceComponent = "${context.packageName}/.accessibility.WhatsAppCommunityAccessibilityService"
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: ""

            val filteredServices = enabledServices.split(":")
                .filter {
                    it.isNotBlank() &&
                        !it.contains("TextSpotlightService") &&
                        !it.contains("AssistantMenuService") &&
                        !it.contains("SelectToSpeakService")
                }
            val hasOurService = filteredServices.any { it == serviceComponent || it == shortServiceComponent }
            val finalServices = if (hasOurService) {
                filteredServices
            } else {
                filteredServices + serviceComponent
            }
            val updated = finalServices.joinToString(":")
            if (updated != enabledServices) {
                Settings.Secure.putString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    updated
                )
            }
            Settings.Secure.putInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                1
            )
            Log.i(TAG, "Focus Guard Accessibility Service enabled & floating buttons disabled via Secure Settings.")
        } catch (e: Exception) {
            Log.w(TAG, "Notice setting accessibility service: ${e.message}")
        }

        if (isDeviceOwner()) {
            try {
                dpm.setPermittedAccessibilityServices(adminComponent, listOf(context.packageName))
            } catch (e: Exception) {
                Log.w(TAG, "Could not set permitted accessibility services: ${e.message}")
            }
        }

        try {
            val appCtx = context.applicationContext
            AccessibilityWatchdogService.scheduleAlarm(appCtx)
            AccessibilityWatchdogService.start(appCtx)
        } catch (e: Exception) {
            Log.w(TAG, "Could not start accessibility watchdog: ${e.message}")
        }
    }

    fun enforcePrivateDns(): String {
        return enforcePrivateDnsInternal().first
    }

    private fun enforcePrivateDnsInternal(): Pair<String, Boolean> {
        if (!isDeviceOwner()) return "Requires Device Owner" to false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
            } catch (_: Exception) {
            }
        }

        val policyCfg = PolicyConfigRepository.getInstance(context).getConfig()
        if (!policyCfg.privateDnsEnabled) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    dpm.setGlobalPrivateDnsModeOpportunistic(adminComponent)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed setGlobalPrivateDnsModeOpportunistic: ${e.message}")
                }
            }
            try {
                dpm.setGlobalSetting(adminComponent, "private_dns_mode", "opportunistic")
                dpm.setGlobalSetting(adminComponent, "private_dns_specifier", "")
            } catch (_: Exception) {
            }
            try {
                Settings.Global.putString(context.contentResolver, "private_dns_mode", "opportunistic")
                Settings.Global.putString(context.contentResolver, "private_dns_specifier", "")
            } catch (_: Exception) {
            }
            return "Disabled by Admin (Opportunistic)" to false
        }

        val activeDnsHost = PolicyConfig.sanitizePrivateDnsHost(policyCfg.privateDnsHost)
        var globalSettingsApplied = false

        try {
            dpm.setGlobalSetting(adminComponent, "private_dns_mode", "hostname")
            dpm.setGlobalSetting(adminComponent, "private_dns_specifier", activeDnsHost)
            globalSettingsApplied = true
        } catch (e: Exception) {
            Log.w(TAG, "Failed setGlobalSetting for Private DNS: ${e.message}")
        }

        try {
            Settings.Global.putString(context.contentResolver, "private_dns_mode", "hostname")
            Settings.Global.putString(context.contentResolver, "private_dns_specifier", activeDnsHost)
            globalSettingsApplied = true
        } catch (e: Exception) {
            Log.w(TAG, "Failed Settings.Global.putString for Private DNS: ${e.message}")
        }

        var dpmDnsApplied = false
        var restrictionLocked = false
        var status = if (globalSettingsApplied) {
            "Enforced via Global Settings ($activeDnsHost)"
        } else {
            "Error: Failed to apply Private DNS ($activeDnsHost)"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val dnsResult = dpm.setGlobalPrivateDnsModeSpecifiedHost(adminComponent, activeDnsHost)
                when (dnsResult) {
                    DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR -> {
                        dpmDnsApplied = true
                        status = "Enforced ($activeDnsHost)"
                    }
                    DevicePolicyManager.PRIVATE_DNS_SET_ERROR_HOST_NOT_SERVING -> {
                        status = if (globalSettingsApplied) {
                            "Warning: Host not serving TLS on 853 ($activeDnsHost) - Enforced via Global Settings"
                        } else {
                            "Error: Host not serving TLS on 853 ($activeDnsHost)"
                        }
                    }
                    DevicePolicyManager.PRIVATE_DNS_SET_ERROR_FAILURE_SETTING -> {
                        status = if (globalSettingsApplied) {
                            "Error: Failure applying Private DNS setting - Enforced via Global Settings"
                        } else {
                            "Error: Failure applying Private DNS setting"
                        }
                    }
                    else -> {
                        status = if (globalSettingsApplied) {
                            "Status code: $dnsResult (Enforced via Global Settings)"
                        } else {
                            "Error: Private DNS status code $dnsResult"
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed setGlobalPrivateDnsModeSpecifiedHost: ${e.message}")
            }

            try {
                dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
                restrictionLocked = true
            } catch (e: Exception) {
                Log.w(TAG, "Failed to lock private DNS restriction: ${e.message}")
            }
        }

        val enforcementSucceeded = restrictionLocked && (dpmDnsApplied || globalSettingsApplied)
        return status to enforcementSucceeded
    }

    fun enforceAllPolicies(
        customAllowed: Set<String>,
        blockNewAppInstalls: Boolean = false
    ): PolicyEnforcementResult {
        if (!isDeviceOwner()) {
            return PolicyEnforcementResult(
                errors = listOf("Application is not provisioned as Device Owner. Run provisioning commands first.")
            )
        }

        val errors = mutableListOf<String>()
        val appliedRestrictions = mutableListOf<String>()
        var hiddenCount = 0
        var suspendedCount = 0
        var protectedCount = 0

        // 1. Enforce Focus Guard Self-Protection (Prevent Uninstall & User Control)
        try {
            dpm.setUninstallBlocked(adminComponent, context.packageName, true)
            protectedCount++
        } catch (e: Exception) {
            errors.add("Failed to lock uninstall for Focus Guard: ${e.message}")
        }

        // Prevent uninstalling SPIN Safe Browser (default study browser) when installed
        try {
            dpm.setUninstallBlocked(adminComponent, SpinBrowserGuard.SPIN_BROWSER_PACKAGE, true)
            protectedCount++
        } catch (e: Exception) {
            Log.d(TAG, "SPIN Safe Browser uninstall lock skipped: ${e.message}")
        }

        // Restrict permitted accessibility services strictly to Focus Guard
        ensureAccessibilityServicePermitted()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                dpm.setUserControlDisabledPackages(adminComponent, listOf(context.packageName))
                Log.i(TAG, "User control disabled for Focus Guard (Force Stop & Clear Data locked).")
            } catch (e: Exception) {
                Log.w(TAG, "Could not lock user control for Focus Guard: ${e.message}")
            }
        }

        try {
            dpm.setShortSupportMessage(
                adminComponent,
                "Action not allowed. Focus Guard protection is managed by your device administrator."
            )
        } catch (_: Exception) {
        }

        // 2. Initialize Permanent Approved App Registry & Baseline Inventory
        try {
            val registryCount = approvedAppRegistry.initializeRegistryIfNotExists()
            val baselineCount = baselineManager.createBaselineIfNotExists()
            Log.i(TAG, "Approved registry active ($registryCount packages). Baseline active ($baselineCount packages).")
        } catch (e: Exception) {
            errors.add("Failed to initialize app registry/baseline: ${e.message}")
        }

        // 3. Configure Automatic Samsung OTA Firmware Updates
        try {
            dpm.setSystemUpdatePolicy(
                adminComponent,
                SystemUpdatePolicy.createAutomaticInstallPolicy()
            )
            Log.i(TAG, "Automatic Samsung OTA update policy enforced.")
        } catch (e: Exception) {
            Log.w(TAG, "Could not set automatic system update policy: ${e.message}")
        }

        // 4. Configure Knox Service Plugin (OEMConfig)
        configureKnoxServicePlugin()

        // 4.5. Ensure Accessibility Service is active if configured
        val config = PolicyConfigRepository.getInstance(context).getConfig()
        if (config.lockAccessibilityService) {
            ensureAccessibilityServiceEnabled()
        } else {
            try {
                dpm.setPermittedAccessibilityServices(adminComponent, null)
            } catch (e: Exception) {
                Log.w(TAG, "Could not clear permitted accessibility services: ${e.message}")
            }
        }

        // 5. Enforce System User Restrictions
        @Suppress("DEPRECATION")
        val standardRestrictions = mutableListOf(
            UserManager.DISALLOW_NETWORK_RESET,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_USER_SWITCH,
            UserManager.DISALLOW_CONFIG_DATE_TIME,
            UserManager.DISALLOW_ADD_MANAGED_PROFILE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            standardRestrictions.add("no_add_clone_profile")
        }

        fun toggleRest(enabled: Boolean, key: String) {
            if (enabled) {
                standardRestrictions.add(key)
            } else {
                try {
                    dpm.clearUserRestriction(adminComponent, key)
                } catch (_: Exception) {
                }
            }
        }

        toggleRest(config.blockVpnConfig, UserManager.DISALLOW_CONFIG_VPN)
        toggleRest(config.blockSafeBoot, UserManager.DISALLOW_SAFE_BOOT)
        toggleRest(config.blockSideloading, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        toggleRest(config.blockSideloading, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
        if (Build.VERSION.SDK_INT >= 35) {
            toggleRest(config.blockPrivateSpace, "no_add_private_profile")
        }

        try {
            dpm.setPackagesSuspended(
                adminComponent,
                arrayOf(SECURE_FOLDER_PACKAGE),
                config.blockSecureFolder
            )
        } catch (_: Exception) {
        }

        if (isFactoryResetBlocked()) {
            standardRestrictions.add(UserManager.DISALLOW_FACTORY_RESET)
        } else {
            try {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)
            } catch (_: Exception) {
            }
        }

        if (blockNewAppInstalls) {
            standardRestrictions.add(UserManager.DISALLOW_INSTALL_APPS)
        } else {
            try {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_APPS)
            } catch (_: Exception) {
            }
        }

        try {
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_APPS_CONTROL)
        } catch (_: Exception) {
        }

        try {
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_UNINSTALL_APPS)
        } catch (_: Exception) {
        }

        if (isAdbDebuggingBlocked()) {
            standardRestrictions.add(UserManager.DISALLOW_DEBUGGING_FEATURES)
        } else {
            try {
                dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES)
            } catch (_: Exception) {
            }
        }

        for (restriction in standardRestrictions) {
            try {
                dpm.addUserRestriction(adminComponent, restriction)
                appliedRestrictions.add(restriction)
            } catch (e: Exception) {
                errors.add("Failed to apply restriction $restriction: ${e.message}")
            }
        }

        // 6. Configure Private DNS
        val (dnsStatus, privateDnsEnforcedAndLocked) = enforcePrivateDnsInternal()
        if (privateDnsEnforcedAndLocked) {
            appliedRestrictions.add(UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
        } else if (config.privateDnsEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            errors.add("Failed to enforce/lock Private DNS restriction: $dnsStatus")
        }

        // 6.5. Controlled Google App Policy
        disableGoogleDiscoverFeed()
        disableGoogleSearchWidgetComponents()

        // 6.6. Register RestrictedAuthWebViewActivity as Persistent Preferred Web Handler
        try {
            val filter = IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("http")
                addDataScheme("https")
            }
            val targetActivity = ComponentName(context, "com.focusguard.study.ui.RestrictedAuthWebViewActivity")
            dpm.addPersistentPreferredActivity(adminComponent, filter, targetActivity)
            Log.i(TAG, "Registered RestrictedAuthWebViewActivity as persistent preferred web handler for auth/logins.")
        } catch (e: Exception) {
            Log.w(TAG, "Notice setting persistent preferred activity: ${e.message}")
        }

        // 7. Enforce Application Allowlist / Blocklist on all installed packages
        val pm = context.packageManager
        val packageFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PackageManager.GET_META_DATA or PackageManager.MATCH_UNINSTALLED_PACKAGES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_META_DATA or PackageManager.GET_UNINSTALLED_PACKAGES
        }
        val installedPackages = pm.getInstalledPackages(packageFlags)
        val homeLaunchers = getHomeLauncherPackages()
        val inputMethods = getInputMethodPackages()
        val appUsageLimitManager = AppUsageLimitManager(context)
        val repo = getRepositoryIfUnlocked()

        for (pkgInfo in installedPackages) {
            val pkgName = pkgInfo.packageName

            if (pkgName == PARENTAL_CARE_PACKAGE) {
                if (isParentalControlAccessBlocked()) {
                    try {
                        dpm.setApplicationHidden(adminComponent, pkgName, false)
                        val failed = dpm.setPackagesSuspended(adminComponent, arrayOf(pkgName), true)
                        if (failed.isEmpty()) suspendedCount++
                    } catch (_: Exception) {
                    }
                } else {
                    try {
                        dpm.setPackagesSuspended(adminComponent, arrayOf(pkgName), false)
                        dpm.setApplicationHidden(adminComponent, pkgName, false)
                    } catch (_: Exception) {
                    }
                }
                continue
            }

            if (pkgName == SECURE_FOLDER_PACKAGE) {
                try {
                    if (config.blockSecureFolder) {
                        val failed = dpm.setPackagesSuspended(adminComponent, arrayOf(pkgName), true)
                        if (failed.isEmpty()) suspendedCount++
                    } else {
                        dpm.setApplicationHidden(adminComponent, pkgName, false)
                        dpm.setPackagesSuspended(adminComponent, arrayOf(pkgName), false)
                    }
                } catch (_: Exception) {
                }
                continue
            }

            if (isCriticalOrProtectedPackageInternal(pkgName, homeLaunchers, inputMethods, config, repo)) {
                try {
                    dpm.setApplicationHidden(adminComponent, pkgName, false)
                    dpm.setPackagesSuspended(adminComponent, arrayOf(pkgName), false)
                    dpm.setUninstallBlocked(adminComponent, pkgName, pkgName == context.packageName || pkgName == SpinBrowserGuard.SPIN_BROWSER_PACKAGE)
                    if (pkgName == context.packageName) protectedCount++
                } catch (_: Exception) {
                }
                continue
            }

            if (SCHEDULED_STORE_PACKAGES.contains(pkgName)) {
                try {
                    val shouldBlock = shouldBlockScheduledStore(pkgName, config)
                    val ok = applyStoreRestriction(pkgName, shouldBlock)
                    if (shouldBlock && ok) suspendedCount++
                } catch (_: Exception) {
                }
                continue
            }

            if (pkgName == GOOGLE_APP_PACKAGE || pkgName == GEMINI_BARD_PACKAGE) {
                try {
                    dpm.setApplicationHidden(adminComponent, pkgName, false)
                    val shouldSuspend = config.blockedOverrides.contains(pkgName) ||
                        (pkgName == GEMINI_BARD_PACKAGE && appUsageLimitManager.isPackageLimitExceeded(pkgName))
                    val failed = dpm.setPackagesSuspended(adminComponent, arrayOf(pkgName), shouldSuspend)
                    if (shouldSuspend && failed.isEmpty()) suspendedCount++
                    dpm.setUninstallBlocked(adminComponent, pkgName, false)
                } catch (_: Exception) {
                }
                continue
            }

            if (RESTRICTED_SYSTEM_PACKAGES.contains(pkgName) &&
                !config.allowedOverrides.contains(pkgName)
            ) {
                try {
                    dpm.setUninstallBlocked(adminComponent, pkgName, false)
                    val suspendFailed = dpm.setPackagesSuspended(adminComponent, arrayOf(pkgName), true)
                    val hidden = dpm.setApplicationHidden(adminComponent, pkgName, true)
                    if (hidden) {
                        hiddenCount++
                    } else if (suspendFailed.isEmpty()) {
                        suspendedCount++
                    } else {
                        errors.add("Failed to hide or suspend restricted system package $pkgName")
                    }
                } catch (e: Exception) {
                    try {
                        val suspendFailed = dpm.setPackagesSuspended(adminComponent, arrayOf(pkgName), true)
                        if (suspendFailed.isEmpty()) {
                            suspendedCount++
                        } else {
                            errors.add("Failed to suspend restricted system package $pkgName")
                        }
                    } catch (e2: Exception) {
                        errors.add("Failed to restrict system package $pkgName: ${e2.message}")
                    }
                }
                continue
            }

            val isApproved = approvedAppRegistry.isApproved(pkgName)
            val isAllowed = repo?.isExplicitlyAllowed(pkgName, customAllowed) ?: customAllowed.contains(pkgName)
            val isExplicitlyBlocked = repo?.isExplicitlyBlocked(pkgName) ?: false
            val isEssential = repo?.isEssential(pkgName) ?: (pkgName == context.packageName)

            val shouldAllow = when {
                config.blockedOverrides.contains(pkgName) -> false
                config.allowedOverrides.contains(pkgName) -> true
                repo == null -> isApproved || isAllowed || isEssential
                config.autoSuspendNewInstalls || isExplicitlyBlocked ->
                    (isApproved || isAllowed || isEssential) && !isExplicitlyBlocked
                else -> true
            }

            if (shouldAllow) {
                try {
                    if (dpm.isApplicationHidden(adminComponent, pkgName)) {
                        val unhidden = dpm.setApplicationHidden(adminComponent, pkgName, false)
                        if (!unhidden) {
                            Log.w(TAG, "setApplicationHidden(false) returned false for allowed app $pkgName")
                        }
                    }
                    val limitExceeded = appUsageLimitManager.isPackageLimitExceeded(pkgName)
                    dpm.setPackagesSuspended(adminComponent, arrayOf(pkgName), limitExceeded)
                    dpm.setUninstallBlocked(adminComponent, pkgName, pkgName == SpinBrowserGuard.SPIN_BROWSER_PACKAGE)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not unhide allowed app $pkgName: ${e.message}")
                }
            } else {
                try {
                    dpm.setUninstallBlocked(adminComponent, pkgName, false)
                } catch (_: Exception) {
                }
                try {
                    dpm.setApplicationHidden(adminComponent, pkgName, false)
                } catch (_: Exception) {
                }
                try {
                    val suspendResult = dpm.setPackagesSuspended(adminComponent, arrayOf(pkgName), true)
                    if (suspendResult.isEmpty()) {
                        suspendedCount++
                    } else {
                        errors.add("Could not suspend $pkgName")
                    }
                } catch (e: Exception) {
                    errors.add("Failed to suspend $pkgName: ${e.message}")
                }
            }
        }

        // 8. Schedule downtime transitions and enforce active downtime / cooling-off
        try {
            DowntimeScheduler.scheduleNextTransitions(context.applicationContext)
            if (DowntimeManager.isDowntimeActive()) {
                enforceNightlyDowntimePolicy(customAllowed)
            } else if (
                StudyCoolingOffManager(context).isCoolingOffActive() ||
                com.focusguard.streakreport.data.StreakRepository(context).isStopModeOrResetActive()
            ) {
                enforceEmergencyRestrictedPolicy(true, customAllowed)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Downtime/CoolingOff enforcement notice: ${e.message}")
        }

        return PolicyEnforcementResult(
            totalPackagesScanned = installedPackages.size,
            packagesHidden = hiddenCount,
            packagesSuspended = suspendedCount,
            packagesProtected = protectedCount,
            restrictionsApplied = appliedRestrictions,
            privateDnsStatus = dnsStatus,
            errors = errors
        )
    }

    fun enforceNightlyDowntimePolicy(customAllowed: Set<String> = emptySet()) {
        if (!isDeviceOwner()) return
        val cachedConfig = PolicyConfigRepository.getInstance(context).getConfig()
        val active = DowntimeManager.isDowntimeActive()
        Log.i(TAG, "enforceNightlyDowntimePolicy(active=$active)")
        if (!active) {
            enforceAllPolicies(customAllowed)
            return
        }

        try {
            val pm = context.packageManager
            val packageFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                PackageManager.MATCH_UNINSTALLED_PACKAGES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_UNINSTALLED_PACKAGES
            }
            val installedPackages = pm.getInstalledPackages(packageFlags)
            val homeLaunchers = getHomeLauncherPackages()
            val inputMethods = getInputMethodPackages()
            val toSuspend = mutableListOf<String>()
            val toUnsuspend = mutableListOf<String>()
            val appUsageLimitManager = AppUsageLimitManager(context)
            val isCoolingOff = try {
                StudyCoolingOffManager(context).isCoolingOffActive()
            } catch (_: Exception) {
                false
            }
            val repo = getRepositoryIfUnlocked()

            for (pkgInfo in installedPackages) {
                val pkgName = pkgInfo.packageName
                if (pkgName == PARENTAL_CARE_PACKAGE && isParentalControlAccessBlocked()) {
                    toSuspend.add(pkgName)
                    continue
                }
                if (pkgName == SECURE_FOLDER_PACKAGE && cachedConfig.blockSecureFolder) {
                    toSuspend.add(pkgName)
                    continue
                }
                if ((pkgName == "com.google.android.gm" || pkgName == "com.android.vending") &&
                    !cachedConfig.downtimeAllowedPackages.contains(pkgName)
                ) {
                    toSuspend.add(pkgName)
                    continue
                }
                if (isCriticalOrProtectedPackageInternal(pkgName, homeLaunchers, inputMethods, cachedConfig, repo)) {
                    toUnsuspend.add(pkgName)
                    continue
                }

                val flags = pkgInfo.applicationInfo?.flags ?: 0
                val isSystem = (flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                if (DowntimeManager.isPackageAllowedDuringDowntime(pkgName, isSystem)) {
                    val isBlockedOverride = cachedConfig.blockedOverrides.contains(pkgName)
                    val isRestrictedSystem = RESTRICTED_SYSTEM_PACKAGES.contains(pkgName) &&
                        !cachedConfig.allowedOverrides.contains(pkgName)
                    val isExplicitlyBlocked = (repo?.isExplicitlyBlocked(pkgName) == true) &&
                        !cachedConfig.allowedOverrides.contains(pkgName)
                    val isApprovedOrAllowed = approvedAppRegistry.isApproved(pkgName) ||
                        (repo?.isExplicitlyAllowed(pkgName, customAllowed) ?: customAllowed.contains(pkgName)) ||
                        (repo?.isEssential(pkgName) ?: (pkgName == context.packageName))
                    val isUnapprovedNew = !isSystem &&
                        !cachedConfig.allowedOverrides.contains(pkgName) &&
                        (repo == null || cachedConfig.autoSuspendNewInstalls) &&
                        !isApprovedOrAllowed
                    val isLimitExceeded = try {
                        appUsageLimitManager.isPackageLimitExceeded(pkgName)
                    } catch (_: Exception) {
                        false
                    }
                    val isBlockedByCoolingOff = isCoolingOff && !EMERGENCY_ALLOWED_PACKAGES.contains(pkgName)

                    if (isBlockedOverride || isRestrictedSystem || isExplicitlyBlocked ||
                        isUnapprovedNew || isLimitExceeded || isBlockedByCoolingOff
                    ) {
                        toSuspend.add(pkgName)
                    } else {
                        toUnsuspend.add(pkgName)
                    }
                } else {
                    toSuspend.add(pkgName)
                }
            }

            if (toUnsuspend.isNotEmpty()) {
                try {
                    dpm.setPackagesSuspended(adminComponent, toUnsuspend.toTypedArray(), false)
                } catch (e: Exception) {
                    Log.w(TAG, "Error unsuspending downtime-allowed packages: ${e.message}")
                }
            }

            if (toSuspend.isNotEmpty()) {
                try {
                    dpm.setPackagesSuspended(adminComponent, toSuspend.toTypedArray(), true)
                    Log.i(TAG, "Nightly Downtime OS-suspended ${toSuspend.size} packages until 6:00 AM.")
                } catch (e: Exception) {
                    Log.w(TAG, "Error suspending downtime packages: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in enforceNightlyDowntimePolicy", e)
        }
    }

    fun suspendPackageForDailyLimit(packageName: String): Boolean {
        if (!isDeviceOwner() ||
            packageName.isBlank() ||
            isCriticalOrProtectedPackage(packageName) ||
            packageName == GOOGLE_APP_PACKAGE ||
            packageName == context.packageName
        ) {
            return false
        }
        return try {
            dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), true)
            Log.i(TAG, "Daily limit OS-suspended $packageName until next day.")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not OS-suspend $packageName for daily limit: ${e.message}")
            false
        }
    }

    fun enforceEmergencyRestrictedPolicy(enabled: Boolean, customAllowed: Set<String> = emptySet()) {
        if (!isDeviceOwner()) return
        Log.i(TAG, "enforceEmergencyRestrictedPolicy(enabled=$enabled)")

        try {
            val pm = context.packageManager
            val packageFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                PackageManager.MATCH_UNINSTALLED_PACKAGES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_UNINSTALLED_PACKAGES
            }
            val installedPackages = pm.getInstalledPackages(packageFlags)

            if (enabled) {
                val toSuspend = mutableListOf<String>()
                val toUnsuspend = mutableListOf<String>()
                val homeLaunchers = getHomeLauncherPackages()
                val inputMethods = getInputMethodPackages()
                val policyCfg = PolicyConfigRepository.getInstance(context).getConfig()
                val repo = getRepositoryIfUnlocked()

                for (pkgInfo in installedPackages) {
                    val pkgName = pkgInfo.packageName

                    if (pkgName == "com.google.android.gm" || pkgName == "com.android.vending") {
                        toSuspend.add(pkgName)
                        continue
                    }

                    if (isCriticalOrProtectedPackageInternal(pkgName, homeLaunchers, inputMethods, policyCfg, repo)) {
                        toUnsuspend.add(pkgName)
                        try {
                            dpm.setApplicationHidden(adminComponent, pkgName, false)
                        } catch (_: Exception) {
                        }
                        continue
                    }

                    if (EMERGENCY_ALLOWED_PACKAGES.contains(pkgName)) {
                        val isBlockedOverride = policyCfg.blockedOverrides.contains(pkgName)
                        val isExplicitlyBlocked = (repo?.isExplicitlyBlocked(pkgName) == true) &&
                            !policyCfg.allowedOverrides.contains(pkgName)
                        if (isBlockedOverride || isExplicitlyBlocked) {
                            toSuspend.add(pkgName)
                        } else {
                            toUnsuspend.add(pkgName)
                            try {
                                dpm.setApplicationHidden(adminComponent, pkgName, false)
                            } catch (_: Exception) {
                            }
                        }
                        continue
                    }

                    if (pkgName == GALAXY_STORE_PACKAGE) {
                        continue
                    }

                    toSuspend.add(pkgName)
                }

                if (toUnsuspend.isNotEmpty()) {
                    try {
                        dpm.setPackagesSuspended(adminComponent, toUnsuspend.toTypedArray(), false)
                    } catch (e: Exception) {
                        Log.w(TAG, "Error unsuspending emergency packages: ${e.message}")
                    }
                }

                if (toSuspend.isNotEmpty()) {
                    try {
                        dpm.setPackagesSuspended(adminComponent, toSuspend.toTypedArray(), true)
                    } catch (e: Exception) {
                        Log.w(TAG, "Error suspending non-emergency packages: ${e.message}")
                    }
                }
                Log.w(TAG, "Emergency Restricted Mode ENFORCED: ${toUnsuspend.size} emergency packages allowed, ${toSuspend.size} packages suspended.")
            } else {
                enforceAllPolicies(customAllowed)
                Log.i(TAG, "Emergency Restricted Mode REVERTED: Standard policy restored.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply emergency restricted policy: ${e.message}", e)
        }
    }

    fun disableGoogleDiscoverFeed() {
        try {
            Settings.System.putInt(context.contentResolver, "page_minus_one_type", 0)
            Settings.Secure.putInt(context.contentResolver, "assistant_screen_type", 0)
            Settings.Secure.putInt(context.contentResolver, "assistant_screen_type_left_enable", 0)
            Settings.Secure.putInt(context.contentResolver, "touch_and_hold_to_search", 0)
            try {
                Settings.Secure.putString(context.contentResolver, "contextual_search_package", "")
            } catch (_: Exception) {
            }
            Log.i(TAG, "Enforced Samsung One UI: page_minus_one_type = 0 (Discover Feed Off), touch_and_hold_to_search = 0 (CTS Off)")
        } catch (e: Exception) {
            Log.d(TAG, "Notice setting page_minus_one_type / assistant screens: ${e.message}")
        }
    }

    fun disableGoogleSearchWidgetComponents() {
        val widgetProviders = listOf(
            "com.google.android.googlequicksearchbox.SearchWidgetProvider",
            "com.google.android.apps.gsa.staticplugins.widget.SearchWidgetProvider",
            "com.google.android.apps.gsa.staticplugins.widget.GoogleAppWidgetProvider",
            "com.google.android.apps.gsa.widget.SearchWidgetProvider"
        )
        val pm = context.packageManager
        for (provider in widgetProviders) {
            try {
                val component = ComponentName(GOOGLE_APP_PACKAGE, provider)
                pm.setComponentEnabledSetting(
                    component,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
                Log.i(TAG, "Disabled Google Search Widget component: $provider")
            } catch (e: Exception) {
                Log.d(TAG, "Notice setting widget component state: ${e.message}")
            }
        }
    }

    fun evaluatePackage(packageName: String, customAllowed: Set<String>) {
        if (!isDeviceOwner()) return
        if (packageName == PARENTAL_CARE_PACKAGE) {
            try {
                if (isParentalControlAccessBlocked()) {
                    dpm.setApplicationHidden(adminComponent, packageName, false)
                    dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), true)
                } else {
                    dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), false)
                    dpm.setApplicationHidden(adminComponent, packageName, false)
                }
            } catch (_: Exception) {
            }
            return
        }
        val cachedConfig = PolicyConfigRepository.getInstance(context).getConfig()
        if (packageName == SECURE_FOLDER_PACKAGE) {
            try {
                if (cachedConfig.blockSecureFolder) {
                    dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), true)
                } else {
                    dpm.setApplicationHidden(adminComponent, packageName, false)
                    dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), false)
                }
            } catch (_: Exception) {
            }
            return
        }
        if (SCHEDULED_STORE_PACKAGES.contains(packageName) && cachedConfig.playStoreScheduleEnabled) {
            enforcePlayStoreSchedulePolicy()
            return
        }

        val repo = getRepositoryIfUnlocked()
        if (packageName == context.packageName ||
            CRITICAL_SYSTEM_PACKAGES.contains(packageName) ||
            packageName == GALAXY_STORE_PACKAGE ||
            isCriticalOrProtectedPackageInternal(packageName, null, null, cachedConfig, repo)
        ) return

        val isApproved = approvedAppRegistry.isApproved(packageName)
        val isAllowed = repo?.isExplicitlyAllowed(packageName, customAllowed) ?: customAllowed.contains(packageName)
        val isExplicitlyBlocked = repo?.isExplicitlyBlocked(packageName) ?: false
        val isEssential = repo?.isEssential(packageName) ?: (packageName == context.packageName)
        val isRestrictedSystem = RESTRICTED_SYSTEM_PACKAGES.contains(packageName)

        val shouldAllow = when {
            cachedConfig.blockedOverrides.contains(packageName) -> false
            cachedConfig.allowedOverrides.contains(packageName) -> true
            isRestrictedSystem || isExplicitlyBlocked -> false
            repo == null -> isApproved || isAllowed || isEssential
            else -> !cachedConfig.autoSuspendNewInstalls || isApproved || isAllowed || isEssential
        }

        if (shouldAllow) {
            val certSha256 = baselineManager.getInstalledCertificateSha256(packageName)
            if (isApproved) {
                approvedAppRegistry.markInstalledState(packageName, isInstalled = true, certSha256 = certSha256)
            }
            val limitExceeded = try {
                AppUsageLimitManager(context).isPackageLimitExceeded(packageName)
            } catch (_: Exception) {
                false
            }
            val downtimeBlocked = try {
                DowntimeManager.isDowntimeActive(context) && !DowntimeManager.isPackageAllowedDuringDowntime(context, packageName)
            } catch (_: Exception) {
                false
            }
            val coolingOffBlocked = try {
                StudyCoolingOffManager.getInstance(context).isCoolingOffActive() && !EMERGENCY_ALLOWED_PACKAGES.contains(packageName)
            } catch (_: Exception) {
                false
            }
            val mustRemainSuspended = limitExceeded || downtimeBlocked || coolingOffBlocked
            Log.i(TAG, "Approved/allowed application $packageName verified (install/update permitted, mustRemainSuspended=$mustRemainSuspended).")
            try {
                dpm.setApplicationHidden(adminComponent, packageName, false)
                dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), mustRemainSuspended)
                dpm.setUninstallBlocked(adminComponent, packageName, false)
            } catch (e: Exception) {
                Log.w(TAG, "Error ensuring unhidden state for allowed package $packageName: ${e.message}")
            }
            return
        }

        val isSavedAsBlocked = cachedConfig.blockedOverrides.contains(packageName) ||
            isExplicitlyBlocked ||
            isRestrictedSystem

        if (isRestrictedSystem || baselineManager.isLegitimateBaselineUpdate(packageName)) {
            Log.i(TAG, "Update to unapproved baseline package $packageName detected. Keeping suspended and hidden.")
            try {
                val suspendFailed = dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), true)
                if (suspendFailed.isNotEmpty()) {
                    Log.w(TAG, "setPackagesSuspended(true) rejected for $packageName: ${suspendFailed.joinToString()}")
                }
                val hidden = dpm.setApplicationHidden(adminComponent, packageName, true)
                if (!hidden) {
                    Log.w(TAG, "setApplicationHidden(true) returned false for $packageName; relying on suspension.")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error keeping unapproved baseline package hidden: ${e.message}")
            }
            if (isSavedAsBlocked) {
                uninstallSilentlyIfBlocked(packageName)
            }
            return
        }

        Log.w(TAG, "UNAUTHORIZED APPLICATION DETECTED: $packageName! Immediate suspension initiated (manual uninstall allowed).")
        try {
            dpm.setUninstallBlocked(adminComponent, packageName, false)
        } catch (_: Exception) {
        }

        try {
            dpm.setApplicationHidden(adminComponent, packageName, false)
        } catch (_: Exception) {
        }

        try {
            dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), true)
            Log.i(TAG, "Suspended unauthorized package $packageName successfully.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to suspend unauthorized package $packageName", e)
        }

        if (isSavedAsBlocked) {
            uninstallSilentlyIfBlocked(packageName)
        }

        Handler(Looper.getMainLooper()).post {
            val appLabel = try {
                val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
                context.packageManager.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                packageName
            }
            try {
                Toast.makeText(
                    context.applicationContext,
                    "Focus Guard: '$appLabel' is not allowed and has been suspended. You can uninstall it anytime.",
                    Toast.LENGTH_LONG
                ).show()
            } catch (_: Exception) {
            }
        }
    }

    fun onPackageUninstalled(packageName: String) {
        if (!isDeviceOwner()) return
        if (approvedAppRegistry.isApproved(packageName)) {
            Log.i(TAG, "Approved package $packageName uninstalled. Record preserved in registry for future reinstallation.")
            approvedAppRegistry.markInstalledState(packageName, isInstalled = false)
        }
    }

    fun isPackageAllowed(packageName: String): Boolean {
        if (packageName.isBlank()) return true
        if (packageName == PARENTAL_CARE_PACKAGE) {
            return !isParentalControlAccessBlocked()
        }
        val policyCfg = PolicyConfigRepository.getInstance(context).getConfig()
        if (packageName == SECURE_FOLDER_PACKAGE) {
            return !policyCfg.blockSecureFolder
        }
        if (SCHEDULED_STORE_PACKAGES.contains(packageName) && policyCfg.playStoreScheduleEnabled) {
            return policyCfg.isPlayStoreAllowedNow()
        }
        val repo = getRepositoryIfUnlocked()
        if (packageName == context.packageName ||
            CRITICAL_SYSTEM_PACKAGES.contains(packageName) ||
            packageName == GALAXY_STORE_PACKAGE ||
            isCriticalOrProtectedPackageInternal(packageName, null, null, policyCfg, repo)
        ) {
            return true
        }

        if (policyCfg.blockedOverrides.contains(packageName)) {
            return false
        }
        if (packageName == GOOGLE_APP_PACKAGE ||
            packageName == GEMINI_BARD_PACKAGE ||
            policyCfg.allowedOverrides.contains(packageName)
        ) {
            return true
        }

        if (RESTRICTED_SYSTEM_PACKAGES.contains(packageName)) {
            return false
        }
        if (repo == null) {
            return approvedAppRegistry.isApproved(packageName)
        }
        val isExplicitlyBlocked = repo.isExplicitlyBlocked(packageName)
        if (isExplicitlyBlocked) {
            return false
        }
        if (!policyCfg.autoSuspendNewInstalls) {
            return true
        }

        if (approvedAppRegistry.isApproved(packageName) ||
            repo.isPredefinedAllowed(packageName) ||
            repo.isCustomAllowedCached(packageName) ||
            repo.isEssential(packageName)
        ) {
            return true
        }

        return false
    }

    private fun shouldBlockScheduledStore(storePkg: String, cfg: PolicyConfig): Boolean {
        val coolingOffBlocked = try {
            StudyCoolingOffManager.getInstance(context).isCoolingOffActive()
        } catch (_: Exception) {
            false
        }
        val stopModeBlocked = try {
            com.focusguard.streakreport.data.StreakRepository(context).isStopModeOrResetActive()
        } catch (_: Exception) {
            false
        }
        val downtimeBlocked = try {
            DowntimeManager.isDowntimeActive(context) && !cfg.downtimeAllowedPackages.contains(storePkg)
        } catch (_: Exception) {
            false
        }
        return downtimeBlocked || coolingOffBlocked || stopModeBlocked ||
            (cfg.playStoreScheduleEnabled && !cfg.isPlayStoreAllowedNow())
    }

    private fun applyStoreRestriction(storePkg: String, shouldBlock: Boolean): Boolean {
        return if (shouldBlock) {
            val failed = dpm.setPackagesSuspended(adminComponent, arrayOf(storePkg), true)
            val hidden = dpm.setApplicationHidden(adminComponent, storePkg, true)
            if (failed.isNotEmpty()) {
                Log.w(TAG, "Store schedule suspend rejected for $storePkg: ${failed.joinToString()}")
            }
            if (!hidden) {
                Log.w(TAG, "Store schedule hide rejected for $storePkg")
            }
            failed.isEmpty() || hidden
        } else {
            // Unhide first, then unsuspend so the store returns cleanly during allowed windows.
            val unhidden = dpm.setApplicationHidden(adminComponent, storePkg, false)
            val failed = dpm.setPackagesSuspended(adminComponent, arrayOf(storePkg), false)
            if (failed.isNotEmpty()) {
                Log.w(TAG, "Store schedule unsuspend rejected for $storePkg: ${failed.joinToString()}")
            }
            unhidden && failed.isEmpty()
        }
    }

    fun enforcePlayStoreSchedulePolicy(): Boolean {
        if (!isDeviceOwner()) return false
        val cfg = PolicyConfigRepository.getInstance(context).getConfig()
        var allOk = true
        for (storePkg in SCHEDULED_STORE_PACKAGES) {
            val shouldBlock = shouldBlockScheduledStore(storePkg, cfg)
            try {
                val ok = applyStoreRestriction(storePkg, shouldBlock)
                if (!ok) {
                    allOk = false
                } else {
                    Log.i(TAG, "Store schedule enforced for $storePkg: blocked(hide+suspend)=$shouldBlock")
                }
            } catch (e: Exception) {
                allOk = false
                Log.e(TAG, "Failed to enforce store schedule policy for $storePkg", e)
            }
        }
        return allOk
    }

    fun suspendImmediatelyIfUnauthorized(packageName: String): Boolean {
        if (!isDeviceOwner() || packageName.isBlank()) return false
        if (isPackageAllowed(packageName)) return false

        return try {
            val isRestrictedSystem = RESTRICTED_SYSTEM_PACKAGES.contains(packageName)
            if (!isRestrictedSystem) {
                try {
                    dpm.setUninstallBlocked(adminComponent, packageName, false)
                } catch (_: Exception) {
                }
                try {
                    dpm.setApplicationHidden(adminComponent, packageName, false)
                } catch (_: Exception) {
                }
            } else {
                try {
                    dpm.setUninstallBlocked(adminComponent, packageName, false)
                } catch (_: Exception) {
                }
            }

            val failed = dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), true)
            if (isRestrictedSystem) {
                try {
                    val hidden = dpm.setApplicationHidden(adminComponent, packageName, true)
                    if (!hidden) {
                        Log.w(TAG, "FAST SUSPEND: setApplicationHidden(true) returned false for $packageName; relying on suspension.")
                    }
                } catch (_: Exception) {
                }
            }
            if (failed.isEmpty()) {
                Log.i(TAG, "FAST SUSPEND: Package $packageName suspended instantly (restrictedSystem=$isRestrictedSystem).")
                true
            } else {
                Log.w(TAG, "FAST SUSPEND: OS rejected suspension for $packageName (failed=${failed.joinToString()}).")
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "FAST SUSPEND: Failed to suspend package $packageName", e)
            false
        }
    }

    private fun uninstallSilentlyIfBlocked(packageName: String) {
        if (!isDeviceOwner() || packageName.isBlank()) return
        if (packageName == context.packageName ||
            CRITICAL_SYSTEM_PACKAGES.contains(packageName) ||
            SCHEDULED_STORE_PACKAGES.contains(packageName) ||
            packageName == GOOGLE_APP_PACKAGE ||
            packageName == GEMINI_BARD_PACKAGE ||
            packageName == PARENTAL_CARE_PACKAGE ||
            packageName == SECURE_FOLDER_PACKAGE
        ) {
            return
        }
        try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isUpdatedSystem = (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            // Base system APKs cannot be uninstalled; they remain suspended and hidden.
            if (isSystem && !isUpdatedSystem) return

            dpm.setUninstallBlocked(adminComponent, packageName, false)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                packageName.hashCode(),
                Intent("com.focusguard.action.SILENT_UNINSTALL_RESULT").setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            pm.packageInstaller.uninstall(packageName, pendingIntent.intentSender)
            Log.w(TAG, "Silent auto-uninstall requested for explicitly blocked package: $packageName")
        } catch (e: Exception) {
            Log.w(TAG, "Silent auto-uninstall skipped/failed for $packageName: ${e.message}")
        }
    }
}
