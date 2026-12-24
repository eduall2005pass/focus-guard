package com.focusguard.streakreport.dangerzone

import android.content.Context
import android.location.Location

data class DangerZoneConfig(
    val enabled: Boolean = false,
    val hasLocation: Boolean = false,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val radiusMeters: Int = 30,
    val savedAtMillis: Long = 0L
)

object DangerZonePrefs {

    private const val PREFS_NAME = "focus_guard_danger_zone_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HAS_LOC = "has_location"
    private const val KEY_LAT = "latitude"
    private const val KEY_LNG = "longitude"
    private const val KEY_ACC = "accuracy_meters"
    private const val KEY_RADIUS = "radius_meters"
    private const val KEY_SAVED_AT = "saved_at_millis"

    // 30m+ matches realistic indoor/outdoor GPS accuracy without misleading 10m/20m labels
    val RADIUS_OPTIONS = listOf(30, 50, 100)

    /** A room location is only saved from a fix at least this accurate. */
    const val MAX_SAVE_ACCURACY_M = 30f

    fun load(context: Context): DangerZoneConfig {
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val radius = p.getInt(KEY_RADIUS, 30).let { if (it in RADIUS_OPTIONS) it else 30 }
        return DangerZoneConfig(
            enabled = p.getBoolean(KEY_ENABLED, false),
            hasLocation = p.getBoolean(KEY_HAS_LOC, false),
            latitude = Double.fromBits(p.getLong(KEY_LAT, 0L)),
            longitude = Double.fromBits(p.getLong(KEY_LNG, 0L)),
            accuracyMeters = p.getFloat(KEY_ACC, 0f),
            radiusMeters = radius,
            savedAtMillis = p.getLong(KEY_SAVED_AT, 0L)
        )
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun setRadiusMeters(context: Context, radiusMeters: Int) {
        val safe = if (radiusMeters in RADIUS_OPTIONS) radiusMeters else 30
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt(KEY_RADIUS, safe)
            .apply()
    }

    fun saveLocation(context: Context, lat: Double, lng: Double, accuracyMeters: Float) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_HAS_LOC, true)
            .putLong(KEY_LAT, lat.toRawBits())
            .putLong(KEY_LNG, lng.toRawBits())
            .putFloat(KEY_ACC, accuracyMeters)
            .putLong(KEY_SAVED_AT, System.currentTimeMillis())
            .apply()
    }

    fun clearLocation(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_HAS_LOC, false)
            .remove(KEY_LAT)
            .remove(KEY_LNG)
            .remove(KEY_ACC)
            .remove(KEY_SAVED_AT)
            .apply()
    }

    /**
     * Rejects weak fixes (accuracy > radius * 1.1) so noisy GPS cannot trigger false buzzes.
     */
    fun evaluateZone(config: DangerZoneConfig, lat: Double, lng: Double, accuracyMeters: Float): Boolean? {
        if (!config.hasLocation) return null
        val maxAcceptableAccuracy = maxOf(config.radiusMeters * 1.1f, 30f)
        if (accuracyMeters <= 0f || accuracyMeters > maxAcceptableAccuracy) return null

        val out = FloatArray(1)
        Location.distanceBetween(config.latitude, config.longitude, lat, lng, out)
        return out[0] <= config.radiusMeters.toFloat()
    }
}
