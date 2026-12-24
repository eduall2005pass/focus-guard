package com.focusguard.streakreport.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Not exported: only this app's widget buttons can change the counts. */
class ThoughtGazeActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_INC_THOUGHT -> ThoughtGazeTrackerStore.increment(context, ThoughtGazeTrackerStore.FIELD_THOUGHT)
            ACTION_INC_GAZE -> ThoughtGazeTrackerStore.increment(context, ThoughtGazeTrackerStore.FIELD_GAZE)
            ACTION_INC_RESISTED -> ThoughtGazeTrackerStore.increment(context, ThoughtGazeTrackerStore.FIELD_RESISTED)
            ACTION_UNDO_LAST -> ThoughtGazeTrackerStore.undoLast(context)
            else -> return
        }
        ThoughtGazeWidgetProvider.refreshAll(context)
        // Keep Today's Alert widget forecast in sync with new thought/gaze counts
        try { StreakWidgets.refreshAll(context) } catch (_: Exception) {}
    }

    companion object {
        const val ACTION_INC_THOUGHT = "com.focusguard.action.TG_INC_THOUGHT"
        const val ACTION_INC_GAZE = "com.focusguard.action.TG_INC_GAZE"
        const val ACTION_INC_RESISTED = "com.focusguard.action.TG_INC_RESISTED"
        const val ACTION_UNDO_LAST = "com.focusguard.action.TG_UNDO_LAST"
    }
}
