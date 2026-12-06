package com.example.companion

import java.util.Locale

enum class CompanionNotificationType(val channelId: String, val notificationId: Int) {
    SMART_REMINDER(
        channelId = "zerox_companion_smart_reminders",
        notificationId = 2101
    ),
    DAILY_MOTIVATION(
        channelId = "zerox_companion_daily_motivation",
        notificationId = 2102
    )
}

data class GamingCompanionSettings(
    val hasOptedIn: Boolean = false,
    val smartReminderEnabled: Boolean = false,
    val smartReminderHour: Int = DEFAULT_REMINDER_HOUR,
    val smartReminderMinute: Int = DEFAULT_REMINDER_MINUTE,
    val dailyMotivationEnabled: Boolean = false,
    val dailyMotivationHour: Int = DEFAULT_MOTIVATION_HOUR,
    val dailyMotivationMinute: Int = DEFAULT_MOTIVATION_MINUTE,
    val quietHoursEnabled: Boolean = true,
    val quietStartHour: Int = DEFAULT_QUIET_START_HOUR,
    val quietStartMinute: Int = DEFAULT_QUIET_START_MINUTE,
    val quietEndHour: Int = DEFAULT_QUIET_END_HOUR,
    val quietEndMinute: Int = DEFAULT_QUIET_END_MINUTE,
    val lastSentDateKey: String = "",
    val dailySentCount: Int = 0,
    val lastReminderSentDateKey: String = "",
    val lastMotivationSentDateKey: String = "",
    val lastSentTimestampMs: Long = 0L,
    val lastMotivationMessageIndex: Int = -1,
    val ignoredStreakCount: Int = 0,
    val awaitingInteractionAck: Boolean = false
) {
    companion object {
        const val DEFAULT_REMINDER_HOUR = 19 // 7:00 PM
        const val DEFAULT_REMINDER_MINUTE = 0
        const val DEFAULT_MOTIVATION_HOUR = 17 // 5:00 PM
        const val DEFAULT_MOTIVATION_MINUTE = 0
        const val DEFAULT_QUIET_START_HOUR = 22 // 10:00 PM
        const val DEFAULT_QUIET_START_MINUTE = 0
        const val DEFAULT_QUIET_END_HOUR = 7 // 7:00 AM
        const val DEFAULT_QUIET_END_MINUTE = 0
        const val MAX_DAILY_NOTIFICATIONS = 2
        const val MIN_SPACING_MINUTES = 90L
        const val MAX_IGNORED_STREAK = 3

        fun optInDefaults(): GamingCompanionSettings = GamingCompanionSettings(
            hasOptedIn = true,
            smartReminderEnabled = true,
            smartReminderHour = DEFAULT_REMINDER_HOUR,
            smartReminderMinute = DEFAULT_REMINDER_MINUTE,
            dailyMotivationEnabled = true,
            dailyMotivationHour = DEFAULT_MOTIVATION_HOUR,
            dailyMotivationMinute = DEFAULT_MOTIVATION_MINUTE,
            quietHoursEnabled = true,
            quietStartHour = DEFAULT_QUIET_START_HOUR,
            quietStartMinute = DEFAULT_QUIET_START_MINUTE,
            quietEndHour = DEFAULT_QUIET_END_HOUR,
            quietEndMinute = DEFAULT_QUIET_END_MINUTE
        )
    }
}

sealed class DeliveryDecision {
    data object Allowed : DeliveryDecision()
    data class Blocked(val reason: String, val shouldReschedule: Boolean) : DeliveryDecision()
}

fun formatCompanionTime(hour: Int, minute: Int): String {
    val safeHour = hour.coerceIn(0, 23)
    val safeMin = minute.coerceIn(0, 59)
    val amPm = if (safeHour < 12) "AM" else "PM"
    val displayHour = when {
        safeHour == 0 -> 12
        safeHour > 12 -> safeHour - 12
        else -> safeHour
    }
    return String.format(Locale.US, "%d:%02d %s", displayHour, safeMin, amPm)
}
