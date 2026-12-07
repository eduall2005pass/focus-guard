package com.focusguard.data.repository

import android.content.Context
import android.os.UserManager
import android.util.Log
import com.focusguard.data.model.AppCategory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class ApprovedAppEntry(
    val packageName: String,
    val displayName: String,
    val category: AppCategory,
    val isPredefined: Boolean = false,
    val isCustomAdded: Boolean = false,
    val isEssential: Boolean = false,
    val addedTimestamp: Long = System.currentTimeMillis(),
    val expectedSigningCertificateSha256: String? = null,
    val isCurrentlyInstalled: Boolean = false,
    val note: String? = null
)

class ApprovedAppRegistry(private val context: Context) {

    private val appContext: Context = context.applicationContext

    private val storageDir: File by lazy {
        try {
            appContext.createDeviceProtectedStorageContext().filesDir
        } catch (_: Exception) {
            appContext.filesDir
        }
    }

    private val registryFile: File by lazy {
        File(storageDir, REGISTRY_FILE_NAME)
    }

    companion object {
        private const val TAG = "FocusGuard_Registry"
        private const val REGISTRY_FILE_NAME = "approved_app_registry.json"
        private const val KEY_ENTRIES = "entries"
        private const val KEY_REMOVED_PREDEFINED = "removed_predefined"

        private val FILE_LOCK = Any()

        @Volatile
        private var ceMigrationChecked = false

        fun getPredefinedEntries(): List<ApprovedAppEntry> = listOf(
            // Communication
            ApprovedAppEntry("com.whatsapp", "WhatsApp", AppCategory.COMMUNICATION, isPredefined = true, note = "Communities guarded"),
            ApprovedAppEntry("com.whatsapp.w4b", "WhatsApp Business", AppCategory.COMMUNICATION, isPredefined = true, note = "Communities guarded"),
            ApprovedAppEntry("com.brilliant.connect.com.bd", "Brilliant Connect", AppCategory.COMMUNICATION, isPredefined = true, note = "IP Telephony & Communication"),

            // Banking & Payments
            ApprovedAppEntry("com.ibbl.cellfin", "Cellfin", AppCategory.BANKING_PAYMENTS, isPredefined = true),
            ApprovedAppEntry("com.ionicframework.icellular894076", "IBBL iSmart", AppCategory.BANKING_PAYMENTS, isPredefined = true),
            ApprovedAppEntry("com.ibbl.ibbl_ismart", "iSmart (IBBL)", AppCategory.BANKING_PAYMENTS, isPredefined = true),
            ApprovedAppEntry("com.ibbl.ismart", "iSmart", AppCategory.BANKING_PAYMENTS, isPredefined = true),
            ApprovedAppEntry("com.ibbl.mcash", "mCash (IBBL)", AppCategory.BANKING_PAYMENTS, isPredefined = true),
            ApprovedAppEntry("com.bKash.customerapp", "bKash", AppCategory.BANKING_PAYMENTS, isPredefined = true),
            ApprovedAppEntry("com.konasl.nagad", "Nagad", AppCategory.BANKING_PAYMENTS, isPredefined = true),
            ApprovedAppEntry("com.dbbl.mbs.apps.main", "Rocket", AppCategory.BANKING_PAYMENTS, isPredefined = true),
            ApprovedAppEntry("bd.com.ucb.upay", "Upay", AppCategory.BANKING_PAYMENTS, isPredefined = true),

            // Transportation, Delivery & Rides
            ApprovedAppEntry("com.google.android.apps.maps", "Google Maps", AppCategory.TRANSPORTATION, isPredefined = true),
            ApprovedAppEntry("com.bd.rapidpass.app", "Rapid Pass", AppCategory.TRANSPORTATION, isPredefined = true),
            ApprovedAppEntry("bd.gov.dmtcl.rapidpass", "Rapid Pass (DMTCL)", AppCategory.TRANSPORTATION, isPredefined = true),
            ApprovedAppEntry("bd.gov.rapidpass", "Rapid Pass Portal", AppCategory.TRANSPORTATION, isPredefined = true),
            ApprovedAppEntry("com.shohoz.dtrainpwa", "Rail Sheba", AppCategory.TRANSPORTATION, isPredefined = true, note = "Bangladesh Railway Official E-Ticket"),
            ApprovedAppEntry("com.shohoz.rail", "Bangladesh Railway", AppCategory.TRANSPORTATION, isPredefined = true, note = "Bangladesh Railway Official App"),
            ApprovedAppEntry("com.pathao.user", "Pathao", AppCategory.TRANSPORTATION, isPredefined = true, note = "Ride, Food & Delivery"),
            ApprovedAppEntry("com.ubercab", "Uber", AppCategory.TRANSPORTATION, isPredefined = true, note = "Rides & Transit"),
            ApprovedAppEntry("com.global.foodpanda.android", "Foodpanda", AppCategory.TRANSPORTATION, isPredefined = true, note = "Food & Grocery Delivery"),
            ApprovedAppEntry("com.usbangla.foodi", "Foodi", AppCategory.TRANSPORTATION, isPredefined = true, note = "Food Delivery by US-Bangla"),
            ApprovedAppEntry("com.foodiBd", "Foodi (Alt)", AppCategory.TRANSPORTATION, isPredefined = true),
            ApprovedAppEntry("com.daraz.android", "Daraz", AppCategory.TRANSPORTATION, isPredefined = true, note = "Online Shopping & Delivery"),
            ApprovedAppEntry("com.chaldal.poached", "Chaldal", AppCategory.TRANSPORTATION, isPredefined = true, note = "Online Grocery Delivery"),

            // AI & Study
            ApprovedAppEntry("com.openai.chatgpt", "ChatGPT", AppCategory.AI_STUDY, isPredefined = true),
            ApprovedAppEntry("com.anthropic.claude", "Claude", AppCategory.AI_STUDY, isPredefined = true),
            ApprovedAppEntry("com.google.android.apps.bard", "Gemini", AppCategory.AI_STUDY, isPredefined = true),
            ApprovedAppEntry("com.google.android.apps.labs.language.tailwind", "NotebookLM", AppCategory.AI_STUDY, isPredefined = true),
            ApprovedAppEntry("com.google.android.apps.notebooklm", "NotebookLM (Alt)", AppCategory.AI_STUDY, isPredefined = true),
            ApprovedAppEntry("com.livemcq.livemcq", "Live MCQ", AppCategory.AI_STUDY, isPredefined = true, note = "Competitive exam preparation"),
            ApprovedAppEntry("com.google.android.keep", "Google Keep Notes", AppCategory.AI_STUDY, isPredefined = true),
            ApprovedAppEntry("com.github.android", "GitHub", AppCategory.AI_STUDY, isPredefined = true),
            ApprovedAppEntry("com.google.android.apps.pdfviewer", "Google PDF Viewer", AppCategory.AI_STUDY, isPredefined = true),
            ApprovedAppEntry("com.adobe.reader", "Adobe Acrobat", AppCategory.AI_STUDY, isPredefined = true),
            ApprovedAppEntry("com.samsung.android.app.notes", "Samsung Notes", AppCategory.AI_STUDY, isPredefined = true),
            ApprovedAppEntry("com.tos.namajtime", "Muslim Bangla", AppCategory.AI_STUDY, isPredefined = true, note = "Prayer Times & Quran"),
            ApprovedAppEntry("com.muslimbangla", "Muslim Bangla (Alt)", AppCategory.AI_STUDY, isPredefined = true, note = "Prayer Times & Islamic Tools"),
            ApprovedAppEntry("com.ihadis.ihadis", "iHadis", AppCategory.AI_STUDY, isPredefined = true, note = "Authentic Hadith Collection"),
            ApprovedAppEntry("com.mahfil.app", "Mahfil", AppCategory.AI_STUDY, isPredefined = true, note = "Islamic Discussions & Waz"),
            ApprovedAppEntry("com.greentech.quran", "Al Quran (Tafsir & by Word)", AppCategory.AI_STUDY, isPredefined = true, note = "Quran Study & Tafsir"),
            ApprovedAppEntry("com.a3d4medical.completeanatomy", "Complete Anatomy", AppCategory.AI_STUDY, isPredefined = true, note = "3D Anatomy & Medical Learning"),
            ApprovedAppEntry("com.elsevier.threeD4Medical.CompleteAnatomy", "Complete Anatomy (Alt)", AppCategory.AI_STUDY, isPredefined = true, note = "3D Anatomy by Elsevier"),

            // Google Productivity
            ApprovedAppEntry("com.google.android.apps.translate", "Google Translate", AppCategory.GOOGLE_PRODUCTIVITY, isPredefined = true),
            ApprovedAppEntry("com.boimate.app", "BoiMate", AppCategory.AI_STUDY, isPredefined = true),
            ApprovedAppEntry("com.google.android.apps.authenticator2", "Google Authenticator", AppCategory.GOOGLE_PRODUCTIVITY, isPredefined = true),
            ApprovedAppEntry("com.google.android.gm", "Gmail", AppCategory.GOOGLE_PRODUCTIVITY, isPredefined = true, note = "Email & Communication"),
            ApprovedAppEntry("com.google.android.apps.docs", "Google Drive", AppCategory.GOOGLE_PRODUCTIVITY, isPredefined = true),
            ApprovedAppEntry("com.google.android.apps.docs.editors.docs", "Google Docs", AppCategory.GOOGLE_PRODUCTIVITY, isPredefined = true),
            ApprovedAppEntry("com.google.android.apps.docs.editors.sheets", "Google Sheets", AppCategory.GOOGLE_PRODUCTIVITY, isPredefined = true),
            ApprovedAppEntry("com.google.android.apps.photos", "Google Photos", AppCategory.GOOGLE_PRODUCTIVITY, isPredefined = true),

            // Keyboards
            ApprovedAppEntry("ridmik.keyboard", "Ridmik Keyboard", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, note = "Bangla Keyboard"),
            ApprovedAppEntry("net.ridmik.keyboard", "Ridmik Keyboard", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, note = "Bangla Keyboard"),

            // Essential System Applications
            ApprovedAppEntry("ru.zdevs.zarchiver", "ZArchiver", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, note = "Archive manager"),
            ApprovedAppEntry("com.google.android.apps.credentialmanager", "Google Password Manager", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.android.credentialmanager", "Credential Manager", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.apps.adm", "Find Hub", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.webview", "Android System WebView", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.gms", "Google Play Services", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.gsf", "Google Services Framework", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.android.vending", "Google Play Store", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.dialer", "Phone (Google)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.android.dialer", "Phone (AOSP)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.samsung.android.dialer", "Phone (Samsung)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.apps.messaging", "Messages (Google)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.samsung.android.messaging", "Messages (Samsung)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.contacts", "Contacts", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.samsung.android.app.contacts", "Contacts (Samsung)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.GoogleCamera", "Camera (Google)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.sec.android.app.camera", "Camera (Samsung)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.sec.android.gallery3d", "Gallery (Samsung)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.samsung.android.calendar", "Calendar (Samsung)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.sec.android.app.voicenote", "Voice Recorder (Samsung)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.apps.nbu.files", "Files by Google", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.sec.android.app.myfiles", "My Files (Samsung)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.deskclock", "Clock", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.sec.android.app.clockpackage", "Clock (Samsung)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.calculator", "Calculator", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.sec.android.app.popupcalculator", "Calculator (Samsung)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.inputmethod.latin", "Gboard Keyboard", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.samsung.android.honeyboard", "Samsung Keyboard", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.touchtype.swiftkey", "SwiftKey", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.android.providers.downloads", "Download Manager", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.sec.android.app.music", "Samsung Music", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, note = "Local audio player"),
            ApprovedAppEntry("teletalk.teletalkcustomerapp", "My Teletalk", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, note = "Teletalk carrier self-care"),
            ApprovedAppEntry("com.teletalk.myteletalk", "My Teletalk (Alt)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true),
            ApprovedAppEntry("bd.gov.teletalk.myteletalk", "My Teletalk (Gov)", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true),
            ApprovedAppEntry("com.samsung.android.samsungpass", "Samsung Pass", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true, note = "Biometric credentials & passkeys"),
            ApprovedAppEntry("com.samsung.android.samsungpassautofill", "Samsung Pass Autofill", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.samsung.android.authfw", "Samsung Authentication Framework", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.samsung.android.biometrics.app.setting", "Samsung Biometrics & Passkeys", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.samsung.android.spay", "Samsung Wallet / Pass", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.samsung.android.spaymini", "Samsung Pay Mini", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.samsung.android.mobileservice", "Samsung Experience Service", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.osp.app.signin", "Samsung Account", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.sec.android.app.samsungapps.una2", "Samsung Update Agent", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.wssyncmldm", "Samsung FOTA Update", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.sec.android.soagent", "Samsung OS Update Agent", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.samsung.android.app.omcagent", "Samsung Carrier Agent", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.google.android.modulemetadata", "Google Play System Updates", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true),
            ApprovedAppEntry("com.focusguard", "Focus Guard DPC", AppCategory.ESSENTIAL_SYSTEM, isPredefined = true, isEssential = true)
        )
    }

    private fun ensureMigratedFromCeIfUnlockedLocked() {
        if (ceMigrationChecked) return
        try {
            val um = appContext.getSystemService(UserManager::class.java)
            if (um != null && um.isUserUnlocked) {
                ceMigrationChecked = true
                val ceFile = File(appContext.filesDir, REGISTRY_FILE_NAME)
                val deFile = registryFile
                if (!deFile.exists() && ceFile.exists() && ceFile.canonicalPath != deFile.canonicalPath) {
                    deFile.parentFile?.mkdirs()
                    val tempFile = File(deFile.parentFile, "$REGISTRY_FILE_NAME.migrate.tmp")
                    ceFile.copyTo(tempFile, overwrite = true)
                    if (!tempFile.renameTo(deFile)) {
                        ceFile.copyTo(deFile, overwrite = true)
                        tempFile.delete()
                    }
                    Log.i(TAG, "Migrated approved app registry from CE storage to DE storage.")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "CE-to-DE registry migration notice: ${e.message}")
        }
    }

    /**
     * Initializes the approved application registry with pre-approved packages
     * if the registry does not already exist.
     */
    fun initializeRegistryIfNotExists(): Int {
        synchronized(FILE_LOCK) {
            ensureMigratedFromCeIfUnlockedLocked()
            if (registryFile.exists()) {
                val count = loadRegistryInternalLocked().first.size
                Log.i(TAG, "Approved app registry already exists with $count packages.")
                return count
            }

            val predefinedEntries = getPredefinedEntries()
            saveRegistryLocked(predefinedEntries, emptySet())
            Log.i(TAG, "Initialized Approved App Registry with ${predefinedEntries.size} packages.")
            return predefinedEntries.size
        }
    }

    /**
     * Loads all entries in the approved registry.
     */
    fun loadRegistry(): Map<String, ApprovedAppEntry> {
        return synchronized(FILE_LOCK) {
            loadRegistryInternalLocked().first
        }
    }

    private fun loadRegistryInternalLocked(): Pair<MutableMap<String, ApprovedAppEntry>, MutableSet<String>> {
        ensureMigratedFromCeIfUnlockedLocked()
        if (!registryFile.exists()) {
            val predefinedEntries = getPredefinedEntries()
            saveRegistryLocked(predefinedEntries, emptySet())
            Log.i(TAG, "Initialized Approved App Registry with ${predefinedEntries.size} packages.")
        }
        val result = mutableMapOf<String, ApprovedAppEntry>()
        val removedPredefined = mutableSetOf<String>()
        try {
            val jsonString = registryFile.readText().trim()
            val array: JSONArray = if (jsonString.startsWith("{")) {
                val root = JSONObject(jsonString)
                val removedArr = root.optJSONArray(KEY_REMOVED_PREDEFINED)
                if (removedArr != null) {
                    for (i in 0 until removedArr.length()) {
                        val pkg = removedArr.optString(i, "").trim()
                        if (pkg.isNotEmpty()) removedPredefined.add(pkg)
                    }
                }
                root.optJSONArray(KEY_ENTRIES) ?: JSONArray()
            } else {
                JSONArray(jsonString)
            }

            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val catStr = obj.optString("category", AppCategory.CUSTOM_ALLOWED.name)
                val category = try {
                    AppCategory.valueOf(catStr)
                } catch (e: Exception) {
                    AppCategory.CUSTOM_ALLOWED
                }

                val entry = ApprovedAppEntry(
                    packageName = obj.getString("packageName"),
                    displayName = obj.getString("displayName"),
                    category = category,
                    isPredefined = obj.optBoolean("isPredefined", false),
                    isCustomAdded = obj.optBoolean("isCustomAdded", false),
                    isEssential = obj.optBoolean("isEssential", false),
                    addedTimestamp = obj.optLong("addedTimestamp", System.currentTimeMillis()),
                    expectedSigningCertificateSha256 = if (obj.isNull("expectedSigningCertificateSha256")) null else obj.getString("expectedSigningCertificateSha256"),
                    isCurrentlyInstalled = obj.optBoolean("isCurrentlyInstalled", false),
                    note = if (obj.isNull("note")) null else obj.getString("note")
                )
                result[entry.packageName] = entry
            }

            // Ensure restricted packages (YouTube, Chrome, etc.) are purged from registry
            val restrictedToPurge = setOf(
                "com.google.android.youtube",
                "com.google.android.apps.youtube.music",
                "com.google.android.apps.tachyon",
                "com.android.chrome"
            )
            var modified = false
            for (pkg in restrictedToPurge) {
                if (result.remove(pkg) != null) {
                    modified = true
                }
            }

            // Ensure all predefined entries exist in registry unless explicitly removed (non-essential only)
            for (pre in getPredefinedEntries()) {
                if (!result.containsKey(pre.packageName) &&
                    (!removedPredefined.contains(pre.packageName) || pre.isEssential)
                ) {
                    result[pre.packageName] = pre
                    modified = true
                }
            }

            if (modified) {
                saveRegistryLocked(result.values.toList(), removedPredefined)
                Log.i(TAG, "Synchronized approved registry with predefined entries.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading approved app registry", e)
        }
        return Pair(result, removedPredefined)
    }

    fun isApproved(packageName: String): Boolean {
        return loadRegistry().containsKey(packageName)
    }

    /**
     * Verifies whether an installed package's signing certificate matches the expected
     * certificate recorded in the approved registry.
     * Returns false if the package is not approved or if a pinned expected certificate
     * does not match actualCertSha256.
     */
    fun isSigningCertValid(packageName: String, actualCertSha256: String?): Boolean {
        val entry = loadRegistry()[packageName] ?: return false
        val expected = entry.expectedSigningCertificateSha256?.takeIf { it.isNotBlank() } ?: return true
        val actual = actualCertSha256?.takeIf { it.isNotBlank() } ?: run {
            Log.w(TAG, "Missing actual signing certificate for $packageName while expected=$expected")
            return false
        }
        val matches = expected.equals(actual, ignoreCase = true)
        if (!matches) {
            Log.w(TAG, "Signing certificate mismatch for $packageName! Expected=$expected, Actual=$actual")
        }
        return matches
    }

    fun getApprovedPackages(): Set<String> {
        return loadRegistry().keys
    }

    /**
     * Adds an application to the persistent approved registry.
     */
    fun addApprovedPackage(
        packageName: String,
        displayName: String? = null,
        category: AppCategory = AppCategory.CUSTOM_ALLOWED,
        certSha256: String? = null
    ): Boolean {
        synchronized(FILE_LOCK) {
            val trimmed = packageName.trim()
            if (trimmed.isEmpty()) return false

            val (currentMap, removedPredefined) = loadRegistryInternalLocked()
            removedPredefined.remove(trimmed)
            val finalName = displayName ?: trimmed
            val entry = ApprovedAppEntry(
                packageName = trimmed,
                displayName = finalName,
                category = category,
                isCustomAdded = true,
                expectedSigningCertificateSha256 = certSha256?.takeIf { it.isNotBlank() },
                isCurrentlyInstalled = true
            )
            currentMap[trimmed] = entry
            saveRegistryLocked(currentMap.values.toList(), removedPredefined)
            Log.i(TAG, "Permanently approved package $trimmed in registry.")
            return true
        }
    }

    /**
     * Removes an administrator-added or non-essential predefined package from the registry.
     * Essential packages cannot be removed.
     */
    fun removeApprovedPackage(packageName: String): Boolean {
        synchronized(FILE_LOCK) {
            val (currentMap, removedPredefined) = loadRegistryInternalLocked()
            val entry = currentMap[packageName] ?: return false
            if (entry.isEssential) {
                Log.w(TAG, "Cannot remove essential package $packageName from registry.")
                return false
            }
            currentMap.remove(packageName)
            val isPredefinedPkg = entry.isPredefined || getPredefinedEntries().any { it.packageName == packageName }
            if (isPredefinedPkg) {
                removedPredefined.add(packageName)
            }
            saveRegistryLocked(currentMap.values.toList(), removedPredefined)
            Log.i(TAG, "Removed package $packageName from approved registry (predefined=$isPredefinedPkg).")
            return true
        }
    }

    /**
     * Updates the installed state of an approved package.
     * Crucial: When an app is uninstalled, its record remains in the registry!
     * Only isCurrentlyInstalled is toggled to false, so it remains reinstallable at any time.
     * If an expected signing certificate is already pinned, it will NOT be overwritten by a mismatched cert.
     */
    fun markInstalledState(packageName: String, isInstalled: Boolean, certSha256: String? = null) {
        synchronized(FILE_LOCK) {
            val (currentMap, removedPredefined) = loadRegistryInternalLocked()
            val entry = currentMap[packageName] ?: return
            val existingCert = entry.expectedSigningCertificateSha256?.takeIf { it.isNotBlank() }
            val incomingCert = certSha256?.takeIf { it.isNotBlank() }
            val resolvedCert = when {
                existingCert != null -> {
                    if (incomingCert != null && !existingCert.equals(incomingCert, ignoreCase = true)) {
                        Log.w(
                            TAG,
                            "Refusing to overwrite pinned signing certificate for $packageName! Expected=$existingCert, Incoming=$incomingCert"
                        )
                    }
                    existingCert
                }
                incomingCert != null -> incomingCert
                else -> entry.expectedSigningCertificateSha256
            }
            val updated = entry.copy(
                isCurrentlyInstalled = isInstalled,
                expectedSigningCertificateSha256 = resolvedCert
            )
            currentMap[packageName] = updated
            saveRegistryLocked(currentMap.values.toList(), removedPredefined)
            Log.i(TAG, "Updated installed status for $packageName: isInstalled=$isInstalled")
        }
    }

    private fun saveRegistry(entries: List<ApprovedAppEntry>, removedPredefined: Set<String> = emptySet()) {
        synchronized(FILE_LOCK) {
            saveRegistryLocked(entries, removedPredefined)
        }
    }

    private fun saveRegistryLocked(entries: List<ApprovedAppEntry>, removedPredefined: Set<String>) {
        val array = JSONArray()
        for (entry in entries) {
            val obj = JSONObject().apply {
                put("packageName", entry.packageName)
                put("displayName", entry.displayName)
                put("category", entry.category.name)
                put("isPredefined", entry.isPredefined)
                put("isCustomAdded", entry.isCustomAdded)
                put("isEssential", entry.isEssential)
                put("addedTimestamp", entry.addedTimestamp)
                put("expectedSigningCertificateSha256", entry.expectedSigningCertificateSha256)
                put("isCurrentlyInstalled", entry.isCurrentlyInstalled)
                put("note", entry.note)
            }
            array.put(obj)
        }
        val removedArray = JSONArray()
        for (pkg in removedPredefined.sorted()) {
            removedArray.put(pkg)
        }
        val root = JSONObject().apply {
            put(KEY_ENTRIES, array)
            put(KEY_REMOVED_PREDEFINED, removedArray)
        }

        val target = registryFile
        target.parentFile?.mkdirs()
        val tmpFile = File(target.parentFile, "${target.name}.tmp")
        val bytes = root.toString(2).toByteArray(Charsets.UTF_8)
        FileOutputStream(tmpFile).use { fos ->
            fos.write(bytes)
            fos.fd.sync()
        }
        if (!tmpFile.renameTo(target)) {
            tmpFile.copyTo(target, overwrite = true)
            tmpFile.delete()
        }
    }
}
