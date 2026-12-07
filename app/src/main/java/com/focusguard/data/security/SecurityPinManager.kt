package com.focusguard.data.security

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class SecurityPinManager(
    private val prefs: SharedPreferences
) {
    private var appContext: Context? = null
    private var isDirectBootLockedUnmigrated: Boolean = false
    private var currentBootCount: Int = -1

    constructor(context: Context) : this(createSecurePrefs(context)) {
        val appCtx = context.applicationContext
        appContext = appCtx
        isDirectBootLockedUnmigrated = isDirectBootLockedWithoutMigration(appCtx, prefs)
        currentBootCount = readBootCount(appCtx)
    }

    companion object {
        private const val PREFS_NAME = "focusguard_security_pin_prefs"
        private const val KEY_PIN_HASH = "security_pin_hash"
        private const val KEY_PIN_SALT = "security_pin_salt"
        private const val KEY_PIN_MIGRATED = "security_pin_migrated"
        private const val KEY_FAILED_ATTEMPTS = "security_pin_failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "security_pin_lockout_until"
        private const val KEY_LOCKOUT_UNTIL_ELAPSED = "security_pin_lockout_until_elapsed"
        private const val KEY_LOCKOUT_BOOT_COUNT = "security_pin_lockout_boot_count"
        private const val KEY_LOCKOUT_COUNT = "security_pin_lockout_count"
        private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
        private const val PBKDF2_ITERATIONS = 100000
        private const val PBKDF2_KEY_LENGTH_BITS = 256
        private const val PBKDF2_PREFIX = "pbkdf2_sha256$100000$"
        const val MIN_PIN_LENGTH = 4
        const val MAX_PIN_LENGTH = 8
        const val MAX_FAILED_ATTEMPTS = 5
        private const val BASE_LOCKOUT_MS = 30_000L
        private const val MAX_LOCKOUT_MS = 300_000L
        private const val SESSION_TIMEOUT_MS = 5 * 60_000L

        @Volatile
        private var isSessionUnlocked: Boolean = false

        @Volatile
        private var sessionUnlockedAtElapsed: Long = 0L

        private fun elapsedNow(): Long {
            return try {
                SystemClock.elapsedRealtime()
            } catch (_: Throwable) {
                0L
            }
        }

        fun unlockSession() {
            sessionUnlockedAtElapsed = elapsedNow()
            isSessionUnlocked = true
        }

        fun lockSession() {
            isSessionUnlocked = false
            sessionUnlockedAtElapsed = 0L
        }

        fun isSessionUnlocked(): Boolean {
            if (!isSessionUnlocked) return false
            val now = elapsedNow()
            val elapsedSinceUnlock = now - sessionUnlockedAtElapsed
            if (elapsedSinceUnlock < 0L || elapsedSinceUnlock >= SESSION_TIMEOUT_MS) {
                lockSession()
                return false
            }
            return true
        }

        private fun readBootCount(context: Context): Int {
            return try {
                Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
            } catch (_: Exception) {
                -1
            }
        }

        private fun isDirectBootLockedWithoutMigration(
            appCtx: Context,
            dpPrefs: SharedPreferences
        ): Boolean {
            val userManager = appCtx.getSystemService(UserManager::class.java)
            val isLocked = userManager != null && !userManager.isUserUnlocked
            if (!isLocked) return false
            val hasHash = dpPrefs.contains(KEY_PIN_HASH) && !dpPrefs.getString(KEY_PIN_HASH, null).isNullOrBlank()
            val migrated = dpPrefs.getBoolean(KEY_PIN_MIGRATED, false)
            return !hasHash && !migrated
        }

        private fun createSecurePrefs(context: Context): SharedPreferences {
            val appCtx = context.applicationContext
            val dpCtx = appCtx.createDeviceProtectedStorageContext()
            val userManager = appCtx.getSystemService(UserManager::class.java)
            val isLocked = userManager != null && !userManager.isUserUnlocked
            if (!isLocked) {
                try {
                    val dpPrefs = dpCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    if (!dpPrefs.contains(KEY_PIN_HASH)) {
                        dpCtx.moveSharedPreferencesFrom(appCtx, PREFS_NAME)
                    }
                    val migratedPrefs = dpCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    if (!migratedPrefs.getBoolean(KEY_PIN_MIGRATED, false)) {
                        migratedPrefs.edit().putBoolean(KEY_PIN_MIGRATED, true).apply()
                    }
                } catch (_: Exception) {
                }
            }
            return dpCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    private fun refreshMigrationStateIfUnlocked() {
        if (!isDirectBootLockedUnmigrated) return
        val ctx = appContext ?: return
        val userManager = ctx.getSystemService(UserManager::class.java)
        if (userManager == null || userManager.isUserUnlocked) {
            createSecurePrefs(ctx)
            isDirectBootLockedUnmigrated = false
        }
    }

    fun isPinSet(): Boolean {
        refreshMigrationStateIfUnlocked()
        if (isDirectBootLockedUnmigrated) {
            return true
        }
        return prefs.contains(KEY_PIN_HASH) && !prefs.getString(KEY_PIN_HASH, null).isNullOrBlank()
    }

    fun isLockedOut(): Boolean {
        return getRemainingLockoutMillis() > 0L
    }

    fun getRemainingLockoutMillis(): Long {
        val lockoutUntilWall = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)
        val lockoutUntilElapsed = prefs.getLong(KEY_LOCKOUT_UNTIL_ELAPSED, 0L)
        val savedBootCount = prefs.getInt(KEY_LOCKOUT_BOOT_COUNT, -1)
        val nowWall = System.currentTimeMillis()
        val nowElapsed = elapsedNow()

        val sameBoot = when {
            savedBootCount >= 0 && currentBootCount >= 0 -> savedBootCount == currentBootCount
            else -> lockoutUntilElapsed > 0L && nowElapsed > 0L && (lockoutUntilElapsed - nowElapsed) <= MAX_LOCKOUT_MS
        }

        val remainingElapsed = if (sameBoot && lockoutUntilElapsed > 0L && nowElapsed > 0L) {
            (lockoutUntilElapsed - nowElapsed).coerceAtLeast(0L)
        } else {
            0L
        }

        val remainingWall = if (lockoutUntilWall > nowWall) {
            val raw = lockoutUntilWall - nowWall
            if (raw > MAX_LOCKOUT_MS) {
                prefs.edit().putLong(KEY_LOCKOUT_UNTIL, nowWall + MAX_LOCKOUT_MS).apply()
                MAX_LOCKOUT_MS
            } else {
                raw
            }
        } else {
            0L
        }

        return maxOf(remainingElapsed, remainingWall).coerceAtMost(MAX_LOCKOUT_MS)
    }

    fun getRemainingLockoutSeconds(): Int {
        val remainingMs = getRemainingLockoutMillis()
        if (remainingMs <= 0L) {
            return 0
        }
        return ((remainingMs + 999L) / 1000L).toInt()
    }

    fun getFailedAttempts(): Int {
        return prefs.getInt(KEY_FAILED_ATTEMPTS, 0)
    }

    fun verifyPin(inputPin: String): Boolean {
        refreshMigrationStateIfUnlocked()
        if (isLockedOut()) {
            return false
        }
        val storedHash = prefs.getString(KEY_PIN_HASH, null) ?: return false
        val storedSalt = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val trimmed = inputPin.trim()
        val valid = if (storedHash.startsWith(PBKDF2_PREFIX)) {
            val computedHash = PBKDF2_PREFIX + hashPinPbkdf2(trimmed, storedSalt)
            constantTimeEquals(storedHash, computedHash)
        } else {
            val legacyHash = hashPinLegacySha256(trimmed, storedSalt)
            val matchesLegacy = constantTimeEquals(storedHash, legacyHash)
            if (matchesLegacy) {
                upgradeLegacyHash(trimmed)
            }
            matchesLegacy
        }
        if (valid) {
            resetLockoutState()
            unlockSession()
        } else {
            recordFailedAttempt()
        }
        return valid
    }

    fun setPin(newPin: String): Boolean {
        if (isPinSet() && !isSessionUnlocked()) {
            return false
        }
        val trimmed = newPin.trim()
        if (trimmed.length < MIN_PIN_LENGTH || trimmed.length > MAX_PIN_LENGTH || !trimmed.all { it.isDigit() }) {
            return false
        }
        val salt = generateSalt()
        val hash = PBKDF2_PREFIX + hashPinPbkdf2(trimmed, salt)
        val success = prefs.edit()
            .putString(KEY_PIN_HASH, hash)
            .putString(KEY_PIN_SALT, salt)
            .putBoolean(KEY_PIN_MIGRATED, true)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putInt(KEY_LOCKOUT_COUNT, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .putLong(KEY_LOCKOUT_UNTIL_ELAPSED, 0L)
            .putInt(KEY_LOCKOUT_BOOT_COUNT, -1)
            .commit()
        if (success) {
            isDirectBootLockedUnmigrated = false
            unlockSession()
        }
        return success
    }

    fun changePin(oldPin: String, newPin: String): Boolean {
        if (!verifyPin(oldPin)) {
            return false
        }
        return setPin(newPin)
    }

    private fun upgradeLegacyHash(plainPin: String) {
        try {
            val newSalt = generateSalt()
            val newHash = PBKDF2_PREFIX + hashPinPbkdf2(plainPin, newSalt)
            prefs.edit()
                .putString(KEY_PIN_HASH, newHash)
                .putString(KEY_PIN_SALT, newSalt)
                .apply()
        } catch (_: Exception) {
        }
    }

    private fun recordFailedAttempt() {
        val attempts = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        if (attempts >= MAX_FAILED_ATTEMPTS) {
            val lockoutCount = prefs.getInt(KEY_LOCKOUT_COUNT, 0) + 1
            val shift = (lockoutCount - 1).coerceIn(0, 4)
            val multiplier = (1 shl shift).toLong()
            val lockoutDurationMs = (BASE_LOCKOUT_MS * multiplier).coerceAtMost(MAX_LOCKOUT_MS)
            val lockoutUntilWall = System.currentTimeMillis() + lockoutDurationMs
            val nowElapsed = elapsedNow()
            val lockoutUntilElapsed = if (nowElapsed > 0L) nowElapsed + lockoutDurationMs else 0L
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putInt(KEY_LOCKOUT_COUNT, lockoutCount)
                .putLong(KEY_LOCKOUT_UNTIL, lockoutUntilWall)
                .putLong(KEY_LOCKOUT_UNTIL_ELAPSED, lockoutUntilElapsed)
                .putInt(KEY_LOCKOUT_BOOT_COUNT, currentBootCount)
                .apply()
            return
        }
        prefs.edit().putInt(KEY_FAILED_ATTEMPTS, attempts).apply()
    }

    private fun resetLockoutState() {
        prefs.edit()
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putInt(KEY_LOCKOUT_COUNT, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .putLong(KEY_LOCKOUT_UNTIL_ELAPSED, 0L)
            .putInt(KEY_LOCKOUT_BOOT_COUNT, -1)
            .apply()
    }

    private fun generateSalt(): String {
        val random = SecureRandom()
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { String.format(Locale.US, "%02x", it) }
    }

    private fun hashPinPbkdf2(pin: String, salt: String): String {
        val spec = PBEKeySpec(
            pin.toCharArray(),
            salt.toByteArray(Charsets.UTF_8),
            PBKDF2_ITERATIONS,
            PBKDF2_KEY_LENGTH_BITS
        )
        return try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            val bytes = factory.generateSecret(spec).encoded
            bytes.joinToString("") { String.format(Locale.US, "%02x", it) }
        } finally {
            spec.clearPassword()
        }
    }

    private fun hashPinLegacySha256(pin: String, salt: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val input = "$salt:$pin:$salt"
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { String.format(Locale.US, "%02x", it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(Charsets.UTF_8),
            b.toByteArray(Charsets.UTF_8)
        )
    }
}
