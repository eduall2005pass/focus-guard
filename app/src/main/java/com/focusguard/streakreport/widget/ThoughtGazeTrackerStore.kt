package com.focusguard.streakreport.widget

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

data class ThoughtGazeCounts(
    val dateIso: String,
    val thoughts: Int = 0,
    val gazeSlips: Int = 0,
    val resisted: Int = 0
)

object ThoughtGazeTrackerStore {

    private const val PREFS_NAME = "focus_guard_thought_gaze_prefs"
    private const val KEY_HISTORY = "daily_history_json"
    private const val KEY_LAST_FIELD = "last_tapped_field"
    private const val KEY_LAST_DATE = "last_tapped_date"

    const val FIELD_THOUGHT = "thought"
    const val FIELD_GAZE = "gaze"
    const val FIELD_RESISTED = "resisted"

    fun todayCounts(context: Context): ThoughtGazeCounts = countsForDate(context, LocalDate.now().toString())

    fun countsForDate(context: Context, dateIso: String): ThoughtGazeCounts {
        val obj = loadRoot(context).optJSONObject(dateIso) ?: return ThoughtGazeCounts(dateIso)
        return ThoughtGazeCounts(
            dateIso = dateIso,
            thoughts = obj.optInt(FIELD_THOUGHT, 0),
            gazeSlips = obj.optInt(FIELD_GAZE, 0),
            resisted = obj.optInt(FIELD_RESISTED, 0)
        )
    }

    fun increment(context: Context, field: String): ThoughtGazeCounts {
        val today = LocalDate.now().toString()
        val root = loadRoot(context)
        val obj = root.optJSONObject(today) ?: JSONObject()
        obj.put(field, (obj.optInt(field, 0) + 1).coerceAtLeast(0))
        root.put(today, obj)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_HISTORY, root.toString())
            .putString(KEY_LAST_FIELD, field)
            .putString(KEY_LAST_DATE, today)
            .apply()
        return countsForDate(context, today)
    }

    fun undoLast(context: Context): ThoughtGazeCounts {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val lastField = prefs.getString(KEY_LAST_FIELD, null)
        val lastDate = prefs.getString(KEY_LAST_DATE, null)
        if (lastField.isNullOrBlank() || lastDate != today) {
            return countsForDate(context, today)
        }
        val root = loadRoot(context)
        val obj = root.optJSONObject(today) ?: return countsForDate(context, today)
        obj.put(lastField, (obj.optInt(lastField, 0) - 1).coerceAtLeast(0))
        root.put(today, obj)
        prefs.edit()
            .putString(KEY_HISTORY, root.toString())
            .remove(KEY_LAST_FIELD)
            .apply()
        return countsForDate(context, today)
    }

    private fun loadRoot(context: Context): JSONObject {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_HISTORY, null) ?: return JSONObject()
        return try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
    }
}
