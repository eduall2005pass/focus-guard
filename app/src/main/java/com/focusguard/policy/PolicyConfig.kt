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
    companion object {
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
