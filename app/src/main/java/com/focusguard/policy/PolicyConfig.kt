package com.focusguard.policy

import com.focusguard.dpc.DevicePolicyController

data class PolicyConfig(
    val autoSuspendNewInstalls: Boolean = true,
    val blockSideloading: Boolean = true,
    val allowedOverrides: Set<String> = emptySet(),
    val blockedOverrides: Set<String> = emptySet(),
    val dailyLimitsMinutes: Map<String, Int> = DEFAULT_DAILY_LIMITS,
    val downtimeEnabled: Boolean = true,
    val downtimeStartHour: Int = 23,
    val downtimeStartMinute: Int = 0,
    val downtimeEndHour: Int = 6,
    val downtimeEndMinute: Int = 0,
    val downtimeAllowedPackages: Set<String> = DEFAULT_DOWNTIME_ALLOWED,
    val inputFilterEnabled: Boolean = true,
    val coolingOffThreshold: Int = 10,
    val coolingOffDurationMinutes: Int = 60,
    val blockGoogleSearchLens: Boolean = true,
    val blockWhatsAppChannels: Boolean = true,
    val privateDnsEnabled: Boolean = true,
    val privateDnsHost: String = DevicePolicyController.KAHF_GUARD_DNS_HOST,
    val blockSafeBoot: Boolean = true,
    val blockVpnConfig: Boolean = true,
    val blockPrivateSpace: Boolean = true,
    val blockSecureFolder: Boolean = true,
    val lockAccessibilityService: Boolean = true
) {
    fun sanitized(): PolicyConfig {
        val cleanBlocked = blockedOverrides
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toCollection(LinkedHashSet())
        val cleanAllowed = allowedOverrides
            .map { it.trim() }
            .filter { it.isNotEmpty() && !cleanBlocked.contains(it) }
            .toCollection(LinkedHashSet())
        val cleanDowntimeAllowed = downtimeAllowedPackages
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toCollection(LinkedHashSet())
        val cleanLimits = LinkedHashMap<String, Int>()
        for ((pkg, minutes) in dailyLimitsMinutes) {
            val trimmedPkg = pkg.trim()
            if (trimmedPkg.isNotEmpty()) {
                cleanLimits[trimmedPkg] = minutes.coerceIn(5, 720)
            }
        }
        val cleanDnsHost = sanitizePrivateDnsHost(privateDnsHost)
        return copy(
            allowedOverrides = cleanAllowed,
            blockedOverrides = cleanBlocked,
            dailyLimitsMinutes = cleanLimits,
            downtimeStartHour = downtimeStartHour.coerceIn(0, 23),
            downtimeStartMinute = downtimeStartMinute.coerceIn(0, 59),
            downtimeEndHour = downtimeEndHour.coerceIn(0, 23),
            downtimeEndMinute = downtimeEndMinute.coerceIn(0, 59),
            downtimeAllowedPackages = cleanDowntimeAllowed,
            coolingOffThreshold = coolingOffThreshold.coerceIn(3, 30),
            coolingOffDurationMinutes = coolingOffDurationMinutes.coerceIn(5, 240),
            privateDnsHost = cleanDnsHost
        )
    }

    companion object {
        private val HOSTNAME_LABEL_REGEX = Regex("^[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$")

        fun isValidPrivateDnsHost(host: String): Boolean {
            val trimmed = host.trim()
            if (trimmed.isEmpty() || trimmed.length > 253) return false
            val labels = trimmed.split('.')
            if (labels.size < 2) return false
            if (labels.any { !HOSTNAME_LABEL_REGEX.matches(it) }) return false
            if (labels.last().all { it.isDigit() }) return false
            return true
        }

        fun sanitizePrivateDnsHost(host: String): String {
            val trimmed = host.trim().lowercase()
            return if (isValidPrivateDnsHost(trimmed)) {
                trimmed
            } else {
                DevicePolicyController.KAHF_GUARD_DNS_HOST
            }
        }

        val DEFAULT_DAILY_LIMITS: Map<String, Int> = mapOf(
            "com.whatsapp" to 60,
            "com.whatsapp.w4b" to 60,
            "com.mahfil.app" to 60,
            "com.openai.chatgpt" to 60,
            DevicePolicyController.GEMINI_BARD_PACKAGE to 90,
            "com.anthropic.claude" to 90
        )

        val DEFAULT_DOWNTIME_ALLOWED: Set<String> = setOf(
            "com.greentech.quran",
            "com.google.android.apps.maps",
            "com.ubercab",
            "com.brilliant.connect.com.bd"
        )
    }
}
