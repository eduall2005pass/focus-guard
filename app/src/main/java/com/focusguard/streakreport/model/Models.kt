package com.focusguard.streakreport.model

object Constants {
    val PLACES = listOf("Room", "Bed", "Bathroom", "Study desk", "Outside")
    val FEEL = listOf("Stressed", "Lonely", "Bored", "Tired", "Angry", "Low", "Could not sleep", "Fine")
    val TRIG = listOf("Phone at night", "Social media", "Idle time", "Study pressure", "Argument", "Staying up late", "Something else")
    val ACTS = listOf("Leave the room", "Put the phone away", "Make wudu", "Walk or exercise", "Call someone", "Start a small task", "Take slow breaths")
    val HR_ACTS = listOf("Leave the room", "Put the phone away", "Wash face / Wudu", "Go outside", "Drink water")
    val MICRO_TASKS = listOf(
        "Sit up from bed", "Drink a glass of water", "Open curtains or window",
        "Wash face", "Walk for 2 min", "Message someone trusted", "Write a tiny task"
    )
    val RETURN_TIMES = listOf(2, 5, 10, 15)
    val REST_REASONS = listOf("Body tired", "Low focus", "Need sleep", "Stress or overthinking", "Not sure")
    val REST_RESULTS = listOf("Easily", "With some effort", "Could not return", "Have not tried yet")
    val HR_STATES = listOf(
        "Nothing feels worth starting", "Know what to do, cannot start", "Hard to shift focus",
        "Short-term reward feels stronger", "Just need rest", "Multiple at once"
    )
    val HR_CONTEXTS = listOf("In bed", "Using phone", "After waking up", "Alone", "Other / unsure")
    val SLEEP_QUALITY_OPTS = listOf("Refreshed", "Okay", "Tired even after sleep", "Irregular sleep")
    val BED_TIME_OPTS = listOf("<1h", "1-3h", "3-5h", ">5h")
    val PLAN_WHEN_KEYS = listOf("alone", "lonely", "bored", "phone", "stress", "sleep", "mood", "exam")
}

data class LogEntry(
    val id: String,
    val type: String, // "fall" or "urge"
    val date: String,
    val time: String = "",
    val place: List<String> = emptyList(),
    val feel: List<String> = emptyList(),
    val trig: List<String> = emptyList(),
    val act: List<String> = emptyList(),
    val intensity: Int? = null,
    val duration: Int? = null,
    val note: String = "",
    val plan: String = ""
)

data class Checkin(
    val sleep: Double,
    val stress: Int,
    val mood: Int,
    val alone: Boolean,
    val phone: Boolean,
    val exam: Boolean,
    val riskTime: String = "unknown",
    val lonely: Boolean? = null,
    val bored: Boolean? = null,
    val exercise: Boolean? = null,
    val productive: Boolean? = null,
    val energy: Int? = null,
    val clarity: Int? = null,
    val interest: Int? = null,
    val sleepQuality: String = "",
    val bedTime: String = ""
)

data class Prediction(
    val targetDate: String,
    val probability: Double,
    val baseline: Double,
    val level: String,
    val createdAt: String = "",
    val actual: String? = null
)

data class HighRiskEntry(
    val id: String,
    val date: String,
    val time: String = "",
    val hour: Int? = null,
    val energy: Int = 3,
    val inBed: Boolean? = null,
    val action: String = "",
    val state: String = "",
    val context: String = "",
    val urge: Int? = null,
    val outcome: String // "handled" or "happened"
)

data class RecoveryDailyLog(
    val energy: Int? = null,
    val tasks: List<Boolean> = listOf(false, false, false)
)

data class RecoveryState(
    val startDate: String? = null,
    val bestDays: Int = 0,
    val completedCycles: Int = 0,
    val stopModeUntil: Long = 0L,
    val stopChecks: List<Boolean> = listOf(false, false, false),
    val dailyLogs: Map<String, RecoveryDailyLog> = emptyMap()
)

data class RestEntry(
    val at: String,
    val reason: String,
    val result: String
)

data class ReturnEntry(
    val at: String,
    val task: String,
    val minutes: Int,
    val target: Int
)

data class PlanRule(
    val whenKey: String,
    val thenText: String
)

data class AppConfig(
    val acts: List<String> = emptyList(),
    val letter: String = "",
    val pinHash: String? = null,
    val plans: List<PlanRule> = emptyList(),
    val lang: String = "en",
    val dailyNotiEnabled: Boolean = false,
    val peakNotiEnabled: Boolean = false,
    val peakNotiHour: Int = 21
)

data class AppData(
    val days: Map<String, String> = emptyMap(),
    val log: List<LogEntry> = emptyList(),
    val checkins: Map<String, Checkin> = emptyMap(),
    val predictions: Map<String, Prediction> = emptyMap(),
    val highrisk: List<HighRiskEntry> = emptyList(),
    val recovery: RecoveryState = RecoveryState(),
    val rests: List<RestEntry> = emptyList(),
    val returns: List<ReturnEntry> = emptyList(),
    val cfg: AppConfig = AppConfig()
)
