package com.focusguard.policy

import android.content.Context
import android.content.SharedPreferences
import com.focusguard.dpc.DevicePolicyController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class PolicyConfigRepository private constructor(context: Context) {

    private val prefs: SharedPreferences = run {
        val appCtx = context.applicationContext
        val dpCtx = appCtx.createDeviceProtectedStorageContext()
        try {
            dpCtx.moveSharedPreferencesFrom(appCtx, PREFS_NAME)
        } catch (_: Exception) {
        }
        dpCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    init {
        val loaded = loadFromPrefs()
        cachedConfig = loaded
        _configFlow.value = loaded
    }

    fun getConfig(): PolicyConfig = cachedConfig

    @Synchronized
    fun saveConfig(config: PolicyConfig) {
        val sanitized = config.sanitized()
        cachedConfig = sanitized
        _configFlow.value = sanitized
        prefs.edit().putString(KEY_CONFIG_JSON, toJson(sanitized).toString()).apply()
    }

    @Synchronized
    fun updateConfig(transform: (PolicyConfig) -> PolicyConfig): PolicyConfig {
        val updated = transform(cachedConfig).sanitized()
        saveConfig(updated)
        return updated
    }

    fun exportJson(): String = toJson(cachedConfig).toString(2)

    @Synchronized
    fun importJson(rawJson: String): Boolean {
        return try {
            val parsed = fromJson(JSONObject(rawJson))
            saveConfig(parsed)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun loadFromPrefs(): PolicyConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null) ?: return PolicyConfig()
        return try {
            fromJson(JSONObject(raw))
        } catch (_: Exception) {
            PolicyConfig()
        }
    }

    private fun toJson(c: PolicyConfig): JSONObject {
        val obj = JSONObject()
        obj.put("autoSuspendNewInstalls", c.autoSuspendNewInstalls)
        obj.put("blockSideloading", c.blockSideloading)
        obj.put("allowedOverrides", JSONArray(c.allowedOverrides.toList()))
        obj.put("blockedOverrides", JSONArray(c.blockedOverrides.toList()))
        val limitsObj = JSONObject()
        for ((k, v) in c.dailyLimitsMinutes) {
            limitsObj.put(k, v)
        }
        obj.put("dailyLimitsMinutes", limitsObj)
        obj.put("downtimeEnabled", c.downtimeEnabled)
        obj.put("downtimeStartHour", c.downtimeStartHour)
        obj.put("downtimeStartMinute", c.downtimeStartMinute)
        obj.put("downtimeEndHour", c.downtimeEndHour)
        obj.put("downtimeEndMinute", c.downtimeEndMinute)
        obj.put("downtimeAllowedPackages", JSONArray(c.downtimeAllowedPackages.toList()))
        obj.put("inputFilterEnabled", c.inputFilterEnabled)
        obj.put("coolingOffThreshold", c.coolingOffThreshold)
        obj.put("coolingOffDurationMinutes", c.coolingOffDurationMinutes)
        obj.put("blockGoogleSearchLens", c.blockGoogleSearchLens)
        obj.put("blockWhatsAppChannels", c.blockWhatsAppChannels)
        obj.put("privateDnsEnabled", c.privateDnsEnabled)
        obj.put("privateDnsHost", c.privateDnsHost)
        obj.put("blockSafeBoot", c.blockSafeBoot)
        obj.put("blockVpnConfig", c.blockVpnConfig)
        obj.put("blockPrivateSpace", c.blockPrivateSpace)
        obj.put("blockSecureFolder", c.blockSecureFolder)
        obj.put("lockAccessibilityService", c.lockAccessibilityService)
        obj.put("playStoreScheduleEnabled", c.playStoreScheduleEnabled)
        obj.put("playStoreStartHour", c.playStoreStartHour)
        obj.put("playStoreStartMinute", c.playStoreStartMinute)
        obj.put("playStoreEndHour", c.playStoreEndHour)
        obj.put("playStoreEndMinute", c.playStoreEndMinute)
        obj.put("playStoreIntervalDays", c.playStoreIntervalDays)
        obj.put("playStoreAnchorEpochDay", c.playStoreAnchorEpochDay)
        return obj
    }

    private fun fromJson(obj: JSONObject): PolicyConfig {
        fun readSet(key: String, default: Set<String>): Set<String> {
            val arr = obj.optJSONArray(key) ?: return default
            val out = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val v = arr.optString(i, "").trim()
                if (v.isNotEmpty()) {
                    out.add(v)
                }
            }
            return out
        }

        val limitsMap = LinkedHashMap<String, Int>()
        val limitsObj = obj.optJSONObject("dailyLimitsMinutes")
        if (limitsObj != null) {
            val keys = limitsObj.keys()
            while (keys.hasNext()) {
                val rawKey = keys.next()
                val k = rawKey.trim()
                val v = limitsObj.optInt(rawKey, 60).coerceIn(5, 720)
                if (k.isNotEmpty()) {
                    limitsMap[k] = v
                }
            }
        } else {
            limitsMap.putAll(PolicyConfig.DEFAULT_DAILY_LIMITS)
        }

        val rawDnsHost = obj.optString("privateDnsHost", DevicePolicyController.KAHF_GUARD_DNS_HOST)
        val privateDnsHost = PolicyConfig.sanitizePrivateDnsHost(rawDnsHost)
        val blockedOverrides = readSet("blockedOverrides", emptySet())
        val allowedOverrides = readSet("allowedOverrides", emptySet())
            .filterTo(LinkedHashSet()) { !blockedOverrides.contains(it) }

        return PolicyConfig(
            autoSuspendNewInstalls = obj.optBoolean("autoSuspendNewInstalls", true),
            blockSideloading = obj.optBoolean("blockSideloading", true),
            allowedOverrides = allowedOverrides,
            blockedOverrides = blockedOverrides,
            dailyLimitsMinutes = limitsMap,
            downtimeEnabled = obj.optBoolean("downtimeEnabled", true),
            downtimeStartHour = obj.optInt("downtimeStartHour", 23).coerceIn(0, 23),
            downtimeStartMinute = obj.optInt("downtimeStartMinute", 0).coerceIn(0, 59),
            downtimeEndHour = obj.optInt("downtimeEndHour", 6).coerceIn(0, 23),
            downtimeEndMinute = obj.optInt("downtimeEndMinute", 0).coerceIn(0, 59),
            downtimeAllowedPackages = readSet("downtimeAllowedPackages", PolicyConfig.DEFAULT_DOWNTIME_ALLOWED),
            inputFilterEnabled = obj.optBoolean("inputFilterEnabled", true),
            coolingOffThreshold = obj.optInt("coolingOffThreshold", 10).coerceIn(3, 30),
            coolingOffDurationMinutes = obj.optInt("coolingOffDurationMinutes", 60).coerceIn(5, 240),
            blockGoogleSearchLens = obj.optBoolean("blockGoogleSearchLens", true),
            blockWhatsAppChannels = obj.optBoolean("blockWhatsAppChannels", true),
            privateDnsEnabled = obj.optBoolean("privateDnsEnabled", true),
            privateDnsHost = privateDnsHost,
            blockSafeBoot = obj.optBoolean("blockSafeBoot", true),
            blockVpnConfig = obj.optBoolean("blockVpnConfig", true),
            blockPrivateSpace = obj.optBoolean("blockPrivateSpace", true),
            blockSecureFolder = obj.optBoolean("blockSecureFolder", true),
            lockAccessibilityService = obj.optBoolean("lockAccessibilityService", true),
            playStoreScheduleEnabled = obj.optBoolean("playStoreScheduleEnabled", false),
            playStoreStartHour = obj.optInt("playStoreStartHour", 21).coerceIn(0, 23),
            playStoreStartMinute = obj.optInt("playStoreStartMinute", 0).coerceIn(0, 59),
            playStoreEndHour = obj.optInt("playStoreEndHour", 22).coerceIn(0, 23),
            playStoreEndMinute = obj.optInt("playStoreEndMinute", 0).coerceIn(0, 59),
            playStoreIntervalDays = obj.optInt("playStoreIntervalDays", 1),
            playStoreAnchorEpochDay = obj.optLong("playStoreAnchorEpochDay", 0L).coerceAtLeast(0L)
        ).sanitized()
    }

    companion object {
        private const val PREFS_NAME = "focus_guard_policy_config"
        private const val KEY_CONFIG_JSON = "policy_config_v1"

        private val _configFlow = MutableStateFlow(PolicyConfig())
        val configFlow: StateFlow<PolicyConfig> = _configFlow.asStateFlow()

        @Volatile
        var cachedConfig: PolicyConfig = PolicyConfig()
            private set

        @Volatile
        private var instance: PolicyConfigRepository? = null

        fun getInstance(context: Context): PolicyConfigRepository {
            return instance ?: synchronized(this) {
                instance ?: PolicyConfigRepository(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
