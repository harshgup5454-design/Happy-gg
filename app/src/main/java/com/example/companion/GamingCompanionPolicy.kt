package com.example.companion

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Pure deterministic policy engine for Gaming Companion:
 * - Quiet hours checks (including overnight intervals such as 22:00 -> 07:00)
 * - Next eligible trigger calculation respecting quiet hours
 * - Daily max notification cap (2/day)
 * - Per-type daily deduplication (never duplicate on the same day)
 * - Minimum spacing between reminder & motivation to prevent notification spam
 * - Ignored streak backoff & active gaming session protection
 */
object GamingCompanionPolicy {

    private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun formatDateKey(date: LocalDate): String = date.format(DATE_FORMATTER)

    fun isWithinQuietHours(
        time: LocalTime,
        settings: GamingCompanionSettings
    ): Boolean {
        if (!settings.quietHoursEnabled) return false
        val currentMinutes = time.hour * 60 + time.minute
        val startMinutes = settings.quietStartHour.coerceIn(0, 23) * 60 + settings.quietStartMinute.coerceIn(0, 59)
        val endMinutes = settings.quietEndHour.coerceIn(0, 23) * 60 + settings.quietEndMinute.coerceIn(0, 59)

        if (startMinutes == endMinutes) return false

        return if (startMinutes < endMinutes) {
            currentMinutes in startMinutes until endMinutes
        } else {
            // Overnight range, e.g., 22:00 (1320) -> 07:00 (420)
            currentMinutes >= startMinutes || currentMinutes < endMinutes
        }
    }

    /**
     * Adjusts a candidate ZonedDateTime out of quiet hours if quiet hours are enabled.
     */
    fun adjustOutOfQuietHours(
        candidate: ZonedDateTime,
        settings: GamingCompanionSettings
    ): ZonedDateTime {
        if (!isWithinQuietHours(candidate.toLocalTime(), settings)) {
            return candidate
        }
        val endHour = settings.quietEndHour.coerceIn(0, 23)
        val endMinute = settings.quietEndMinute.coerceIn(0, 59)
        val startMinutes = settings.quietStartHour.coerceIn(0, 23) * 60 + settings.quietStartMinute.coerceIn(0, 59)
        val endMinutes = endHour * 60 + endMinute
        val currentMinutes = candidate.hour * 60 + candidate.minute

        val adjustedDate = if (startMinutes > endMinutes && currentMinutes >= startMinutes) {
            // Example: 22:30 during 22:00-07:00 -> next morning 07:00
            candidate.toLocalDate().plusDays(1)
        } else {
            candidate.toLocalDate()
        }
        return candidate
            .with(adjustedDate)
            .withHour(endHour)
            .withMinute(endMinute)
            .withSecond(0)
            .withNano(0)
    }

    /**
     * Computes the next eligible schedule target for WorkManager initialDelay calculation.
     */
    fun computeNextTriggerDateTime(
        targetHour: Int,
        targetMinute: Int,
        settings: GamingCompanionSettings,
        now: ZonedDateTime,
        alreadySentToday: Boolean = false
    ): ZonedDateTime {
        val safeHour = targetHour.coerceIn(0, 23)
        val safeMinute = targetMinute.coerceIn(0, 59)
        var candidate = now
            .withHour(safeHour)
            .withMinute(safeMinute)
            .withSecond(0)
            .withNano(0)

        if (alreadySentToday || !candidate.isAfter(now)) {
            candidate = candidate.plusDays(1)
        }

        candidate = adjustOutOfQuietHours(candidate, settings)
        if (!candidate.isAfter(now)) {
            candidate = adjustOutOfQuietHours(candidate.plusDays(1), settings)
        }
        return candidate
    }

    fun computeDelayMillis(
        targetHour: Int,
        targetMinute: Int,
        settings: GamingCompanionSettings,
        now: ZonedDateTime,
        alreadySentToday: Boolean = false
    ): Long {
        val next = computeNextTriggerDateTime(targetHour, targetMinute, settings, now, alreadySentToday)
        return Duration.between(now, next).toMillis().coerceAtLeast(1_000L)
    }

    fun areSchedulesTooClose(settings: GamingCompanionSettings): Boolean {
        if (!settings.smartReminderEnabled || !settings.dailyMotivationEnabled) return false
        val remMin = settings.smartReminderHour * 60 + settings.smartReminderMinute
        val motMin = settings.dailyMotivationHour * 60 + settings.dailyMotivationMinute
        val directDiff = kotlin.math.abs(remMin - motMin)
        val wrapDiff = 24 * 60 - directDiff
        return minOf(directDiff, wrapDiff) < GamingCompanionSettings.MIN_SPACING_MINUTES
    }

    fun evaluateDelivery(
        type: CompanionNotificationType,
        settings: GamingCompanionSettings,
        now: ZonedDateTime,
        hasNotificationPermission: Boolean,
        isActiveGamingSession: Boolean
    ): DeliveryDecision {
        if (!hasNotificationPermission) {
            return DeliveryDecision.Blocked("Notification permission not granted", shouldReschedule = false)
        }

        val isTypeEnabled = when (type) {
            CompanionNotificationType.SMART_REMINDER -> settings.smartReminderEnabled
            CompanionNotificationType.DAILY_MOTIVATION -> settings.dailyMotivationEnabled
        }
        if (!isTypeEnabled) {
            return DeliveryDecision.Blocked("${type.name} is disabled", shouldReschedule = false)
        }

        if (settings.ignoredStreakCount >= GamingCompanionSettings.MAX_IGNORED_STREAK) {
            return DeliveryDecision.Blocked(
                "Paused automatically after ${settings.ignoredStreakCount} ignored notifications",
                shouldReschedule = false
            )
        }

        if (isActiveGamingSession) {
            return DeliveryDecision.Blocked(
                "Deferred so active gaming session is not interrupted",
                shouldReschedule = true
            )
        }

        if (isWithinQuietHours(now.toLocalTime(), settings)) {
            return DeliveryDecision.Blocked(
                "Inside quiet hours window",
                shouldReschedule = true
            )
        }

        val todayKey = formatDateKey(now.toLocalDate())
        val alreadySentThisTypeToday = when (type) {
            CompanionNotificationType.SMART_REMINDER -> settings.lastReminderSentDateKey == todayKey
            CompanionNotificationType.DAILY_MOTIVATION -> settings.lastMotivationSentDateKey == todayKey
        }
        if (alreadySentThisTypeToday) {
            return DeliveryDecision.Blocked(
                "Already delivered ${type.name} for $todayKey",
                shouldReschedule = true
            )
        }

        val sentCountToday = if (settings.lastSentDateKey == todayKey) settings.dailySentCount else 0
        if (sentCountToday >= GamingCompanionSettings.MAX_DAILY_NOTIFICATIONS) {
            return DeliveryDecision.Blocked(
                "Daily limit of ${GamingCompanionSettings.MAX_DAILY_NOTIFICATIONS} notifications reached",
                shouldReschedule = true
            )
        }

        val nowMs = now.toInstant().toEpochMilli()
        if (settings.lastSentDateKey == todayKey && settings.lastSentTimestampMs > 0L) {
            val minutesSinceLast = (nowMs - settings.lastSentTimestampMs) / 60_000L
            if (minutesSinceLast in 0 until GamingCompanionSettings.MIN_SPACING_MINUTES) {
                return DeliveryDecision.Blocked(
                    "Spacing check: waiting ${GamingCompanionSettings.MIN_SPACING_MINUTES - minutesSinceLast}m after previous companion notification",
                    shouldReschedule = true
                )
            }
        }

        return DeliveryDecision.Allowed
    }
}
