package com.focusguard.data.repository

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import android.util.Log
import com.focusguard.data.model.BaselineAppRecord
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

class BaselineInventoryManager(private val context: Context) {

    private val appContext: Context = context.applicationContext

    private val storageDir: File by lazy {
        try {
            appContext.createDeviceProtectedStorageContext().filesDir
        } catch (_: Exception) {
            appContext.filesDir
        }
    }

    private val baselineFile: File by lazy {
        File(storageDir, BASELINE_FILE_NAME)
    }

    companion object {
        private const val TAG = "FocusGuard_Baseline"
        private const val BASELINE_FILE_NAME = "baseline_inventory.json"
        private val FILE_LOCK = Any()

        @Volatile
        private var ceMigrationChecked = false
    }

    private fun ensureMigratedFromCeIfUnlockedLocked() {
        if (ceMigrationChecked) return
        try {
            val um = appContext.getSystemService(UserManager::class.java)
            if (um != null && um.isUserUnlocked) {
                ceMigrationChecked = true
                val ceFile = File(appContext.filesDir, BASELINE_FILE_NAME)
                val deFile = baselineFile
                if (!deFile.exists() && ceFile.exists() && ceFile.canonicalPath != deFile.canonicalPath) {
                    deFile.parentFile?.mkdirs()
                    val tempFile = File(deFile.parentFile, "$BASELINE_FILE_NAME.migrate.tmp")
                    ceFile.copyTo(tempFile, overwrite = true)
                    if (!tempFile.renameTo(deFile)) {
                        ceFile.copyTo(deFile, overwrite = true)
                        tempFile.delete()
                    }
                    Log.i(TAG, "Migrated baseline inventory from CE storage to DE storage.")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "CE-to-DE baseline migration notice: ${e.message}")
        }
    }

    /**
     * Initializes the baseline inventory during initial provisioning.
     * Records package names, version codes, system status, install sources,
     * and cryptographic signing certificate fingerprints.
     */
    fun createBaselineIfNotExists(): Int {
        synchronized(FILE_LOCK) {
            ensureMigratedFromCeIfUnlockedLocked()
            if (baselineFile.exists()) {
                val existing = loadBaselineLocked()
                Log.i(TAG, "Baseline inventory already exists with ${existing.size} packages.")
                return existing.size
            }
            return forceRefreshBaseline()
        }
    }

    /**
     * Scans and stores all currently installed packages as the baseline.
     */
    fun forceRefreshBaseline(): Int {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_META_DATA
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES or PackageManager.GET_META_DATA
        }

        val installedPackages = pm.getInstalledPackages(flags)
        val baselineList = mutableListOf<BaselineAppRecord>()

        for (pkg in installedPackages) {
            val pkgName = pkg.packageName
            val isSystem = (pkg.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM != 0
            val certSha256 = extractSigningCertificateSha256(pkg)
            val installer = getInstallingPackage(pkgName)
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkg.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkg.versionCode.toLong()
            }

            baselineList.add(
                BaselineAppRecord(
                    packageName = pkgName,
                    initialVersionCode = versionCode,
                    initialVersionName = pkg.versionName ?: "unknown",
                    isSystemApp = isSystem,
                    installingPackageName = installer,
                    signingCertificateSha256 = certSha256
                )
            )
        }

        saveBaseline(baselineList)
        Log.i(TAG, "Successfully created cryptographic baseline of ${baselineList.size} packages.")
        return baselineList.size
    }

    /**
     * Loads the baseline inventory from protected local storage.
     */
    fun loadBaseline(): Map<String, BaselineAppRecord> {
        return synchronized(FILE_LOCK) {
            ensureMigratedFromCeIfUnlockedLocked()
            loadBaselineLocked()
        }
    }

    private fun loadBaselineLocked(): Map<String, BaselineAppRecord> {
        if (!baselineFile.exists()) return emptyMap()
        val result = mutableMapOf<String, BaselineAppRecord>()
        try {
            val jsonString = baselineFile.readText()
            val jsonArray = JSONArray(jsonString)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val record = BaselineAppRecord(
                    packageName = obj.getString("packageName"),
                    initialVersionCode = obj.getLong("initialVersionCode"),
                    initialVersionName = obj.optString("initialVersionName", "unknown"),
                    isSystemApp = obj.getBoolean("isSystemApp"),
                    installingPackageName = if (obj.isNull("installingPackageName")) null else obj.getString("installingPackageName"),
                    signingCertificateSha256 = obj.getString("signingCertificateSha256"),
                    timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                )
                result[record.packageName] = record
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read baseline inventory", e)
        }
        return result
    }

    /**
     * Validates whether a package event is a legitimate update to an existing baseline app.
     * Validates that:
     * 1. Package exists in the baseline.
     * 2. The new APK's signing certificate matches the baseline certificate SHA-256
     *    (or appears in the rotated signingCertificateHistory on API 28+).
     */
    fun isLegitimateBaselineUpdate(packageName: String): Boolean {
        val baseline = loadBaseline()
        val baselineRecord = baseline[packageName] ?: return false

        val expectedCert = baselineRecord.signingCertificateSha256
        val currentCert = getInstalledCertificateSha256(packageName)
        if (currentCert.isEmpty() || expectedCert.isEmpty()) {
            return false
        }

        if (expectedCert.equals(currentCert, ignoreCase = true)) {
            return true
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val pkgInfo = context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                val history = pkgInfo.signingInfo?.signingCertificateHistory
                if (!history.isNullOrEmpty()) {
                    val md = MessageDigest.getInstance("SHA-256")
                    val matchedInHistory = history.any { sig ->
                        val hash = md.digest(sig.toByteArray()).joinToString("") { "%02X".format(it) }
                        expectedCert.equals(hash, ignoreCase = true)
                    }
                    if (matchedInHistory) return true
                }
            } catch (_: Exception) {
            }
        }

        Log.w(TAG, "Certificate mismatch for update to $packageName! Baseline: $expectedCert, New: $currentCert")
        return false
    }

    /**
     * Checks if a package is in the baseline inventory.
     */
    fun isInBaseline(packageName: String): Boolean {
        return loadBaseline().containsKey(packageName)
    }

    private fun saveBaseline(records: List<BaselineAppRecord>) {
        synchronized(FILE_LOCK) {
            ensureMigratedFromCeIfUnlockedLocked()
            val jsonArray = JSONArray()
            for (record in records) {
                val obj = JSONObject().apply {
                    put("packageName", record.packageName)
                    put("initialVersionCode", record.initialVersionCode)
                    put("initialVersionName", record.initialVersionName)
                    put("isSystemApp", record.isSystemApp)
                    put("installingPackageName", record.installingPackageName)
                    put("signingCertificateSha256", record.signingCertificateSha256)
                    put("timestamp", record.timestamp)
                }
                jsonArray.put(obj)
            }
            val target = baselineFile
            target.parentFile?.mkdirs()
            val tmpFile = File(target.parentFile, "${target.name}.tmp")
            val bytes = jsonArray.toString(2).toByteArray(Charsets.UTF_8)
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

    fun extractSigningCertificateSha256(packageInfo: PackageInfo): String {
        val signerBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = packageInfo.signingInfo
            val signer = when {
                signingInfo == null -> null
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners?.firstOrNull()
                else -> signingInfo.signingCertificateHistory?.lastOrNull()
                    ?: signingInfo.apkContentsSigners?.firstOrNull()
            }
            signer?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            packageInfo.signatures?.firstOrNull()?.toByteArray()
        }
        if (signerBytes == null || signerBytes.isEmpty()) return ""

        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val digest = md.digest(signerBytes)
            digest.joinToString("") { "%02X".format(it) }
        } catch (e: Exception) {
            Log.e(TAG, "Error calculating certificate hash for ${packageInfo.packageName}", e)
            ""
        }
    }

    fun getInstalledCertificateSha256(packageName: String): String {
        return try {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val pkgInfo = context.packageManager.getPackageInfo(packageName, flags)
            extractSigningCertificateSha256(pkgInfo)
        } catch (e: Exception) {
            ""
        }
    }

    fun getInstallingPackage(packageName: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.packageManager.getInstallSourceInfo(packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(packageName)
            }
        } catch (e: Exception) {
            null
        }
    }
}
