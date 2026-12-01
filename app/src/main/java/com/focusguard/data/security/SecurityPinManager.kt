package com.focusguard.data.security

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class SecurityPinManager(
    private val prefs: SharedPreferences
) {
    constructor(context: Context) : this(createSecurePrefs(context))

    companion object {
        private const val PREFS_NAME = "focusguard_security_pin_prefs"
        private const val KEY_PIN_HASH = "security_pin_hash"
        private const val KEY_PIN_SALT = "security_pin_salt"
        private const val KEY_FAILED_ATTEMPTS = "security_pin_failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "security_pin_lockout_until"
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

        @Volatile
        private var isSessionUnlocked: Boolean = false

        fun unlockSession() {
            isSessionUnlocked = true
        }

        fun lockSession() {
            isSessionUnlocked = false
        }

        fun isSessionUnlocked(): Boolean = isSessionUnlocked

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
                } catch (_: Exception) {
                }
            }
            return dpCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun isPinSet(): Boolean {
        return prefs.contains(KEY_PIN_HASH) && !prefs.getString(KEY_PIN_HASH, null).isNullOrBlank()
    }

    fun isLockedOut(): Boolean {
        return getRemainingLockoutMillis() > 0L
    }

    fun getRemainingLockoutMillis(): Long {
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)
        val now = System.currentTimeMillis()
        if (lockoutUntil <= now) {
            return 0L
        }
        val remaining = lockoutUntil - now
        if (remaining > MAX_LOCKOUT_MS) {
            prefs.edit().putLong(KEY_LOCKOUT_UNTIL, now + MAX_LOCKOUT_MS).apply()
            return MAX_LOCKOUT_MS
        }
        return remaining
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
        val trimmed = newPin.trim()
        if (trimmed.length < MIN_PIN_LENGTH || trimmed.length > MAX_PIN_LENGTH || !trimmed.all { it.isDigit() }) {
            return false
        }
        val salt = generateSalt()
        val hash = PBKDF2_PREFIX + hashPinPbkdf2(trimmed, salt)
        val success = prefs.edit()
            .putString(KEY_PIN_HASH, hash)
            .putString(KEY_PIN_SALT, salt)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putInt(KEY_LOCKOUT_COUNT, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .commit()
        if (success) {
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
            val lockoutUntil = System.currentTimeMillis() + lockoutDurationMs
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putInt(KEY_LOCKOUT_COUNT, lockoutCount)
                .putLong(KEY_LOCKOUT_UNTIL, lockoutUntil)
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
