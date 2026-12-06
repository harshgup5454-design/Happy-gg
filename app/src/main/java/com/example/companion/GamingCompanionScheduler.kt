package com.example.companion

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object GamingCompanionScheduler {
    const val UNIQUE_WORK_SMART_REMINDER = "zerox_companion_smart_reminder_work"
    const val UNIQUE_WORK_DAILY_MOTIVATION = "zerox_companion_daily_motivation_work"
    const val WORK_TAG_COMPANION = "zerox_gaming_companion"
    const val KEY_NOTIFICATION_TYPE = "companion_notification_type"

    fun syncAllSchedules(
        context: Context,
        settings: GamingCompanionSettings,
        now: ZonedDateTime = ZonedDateTime.now()
    ) {
        val workManager = getWorkManagerOrNull(context) ?: return
        val hasPermission = GamingCompanionNotifier.hasNotificationPermission(context)
        val todayKey = GamingCompanionPolicy.formatDateKey(now.toLocalDate())

        if (settings.smartReminderEnabled && hasPermission &&
            settings.ignoredStreakCount < GamingCompanionSettings.MAX_IGNORED_STREAK
        ) {
            val delayMs = GamingCompanionPolicy.computeDelayMillis(
                targetHour = settings.smartReminderHour,
                targetMinute = settings.smartReminderMinute,
                settings = settings,
                now = now,
                alreadySentToday = settings.lastReminderSentDateKey == todayKey
            )
            enqueueUnique(
                workManager = workManager,
                uniqueWorkName = UNIQUE_WORK_SMART_REMINDER,
                type = CompanionNotificationType.SMART_REMINDER,
                delayMs = delayMs
            )
        } else {
            workManager.cancelUniqueWork(UNIQUE_WORK_SMART_REMINDER)
        }

        if (settings.dailyMotivationEnabled && hasPermission &&
            settings.ignoredStreakCount < GamingCompanionSettings.MAX_IGNORED_STREAK
        ) {
            val delayMs = GamingCompanionPolicy.computeDelayMillis(
                targetHour = settings.dailyMotivationHour,
                targetMinute = settings.dailyMotivationMinute,
                settings = settings,
                now = now,
                alreadySentToday = settings.lastMotivationSentDateKey == todayKey
            )
            enqueueUnique(
                workManager = workManager,
                uniqueWorkName = UNIQUE_WORK_DAILY_MOTIVATION,
                type = CompanionNotificationType.DAILY_MOTIVATION,
                delayMs = delayMs
            )
        } else {
            workManager.cancelUniqueWork(UNIQUE_WORK_DAILY_MOTIVATION)
        }
    }

    fun scheduleDeferredRetry(
        context: Context,
        type: CompanionNotificationType,
        settings: GamingCompanionSettings,
        now: ZonedDateTime = ZonedDateTime.now()
    ) {
        val workManager = getWorkManagerOrNull(context) ?: return
        if (!GamingCompanionNotifier.hasNotificationPermission(context)) {
            cancelWorkForType(context, type)
            return
        }

        val todayKey = GamingCompanionPolicy.formatDateKey(now.toLocalDate())
        val alreadySentToday = when (type) {
            CompanionNotificationType.SMART_REMINDER -> settings.lastReminderSentDateKey == todayKey
            CompanionNotificationType.DAILY_MOTIVATION -> settings.lastMotivationSentDateKey == todayKey
        }

        val delayMs = if (alreadySentToday) {
            val (hour, minute) = when (type) {
                CompanionNotificationType.SMART_REMINDER -> settings.smartReminderHour to settings.smartReminderMinute
                CompanionNotificationType.DAILY_MOTIVATION -> settings.dailyMotivationHour to settings.dailyMotivationMinute
            }
            GamingCompanionPolicy.computeDelayMillis(hour, minute, settings, now, alreadySentToday = true)
        } else if (GamingCompanionPolicy.isWithinQuietHours(now.toLocalTime(), settings)) {
            val afterQuiet = GamingCompanionPolicy.adjustOutOfQuietHours(now, settings)
            Duration.between(now, afterQuiet).toMillis().coerceAtLeast(60_000L)
        } else {
            // Active game session or anti-spam spacing wait: retry after spacing / cooldown
            TimeUnit.MINUTES.toMillis(30L)
        }

        val uniqueName = when (type) {
            CompanionNotificationType.SMART_REMINDER -> UNIQUE_WORK_SMART_REMINDER
            CompanionNotificationType.DAILY_MOTIVATION -> UNIQUE_WORK_DAILY_MOTIVATION
        }
        enqueueUnique(workManager, uniqueName, type, delayMs)
    }

    fun cancelWorkForType(context: Context, type: CompanionNotificationType) {
        val workManager = getWorkManagerOrNull(context) ?: return
        val name = when (type) {
            CompanionNotificationType.SMART_REMINDER -> UNIQUE_WORK_SMART_REMINDER
            CompanionNotificationType.DAILY_MOTIVATION -> UNIQUE_WORK_DAILY_MOTIVATION
        }
        workManager.cancelUniqueWork(name)
    }

    fun cancelAll(context: Context) {
        val workManager = getWorkManagerOrNull(context) ?: return
        workManager.cancelUniqueWork(UNIQUE_WORK_SMART_REMINDER)
        workManager.cancelUniqueWork(UNIQUE_WORK_DAILY_MOTIVATION)
    }

    private fun enqueueUnique(
        workManager: WorkManager,
        uniqueWorkName: String,
        type: CompanionNotificationType,
        delayMs: Long
    ) {
        val input = Data.Builder()
            .putString(KEY_NOTIFICATION_TYPE, type.name)
            .build()
        val request = OneTimeWorkRequestBuilder<GamingCompanionWorker>()
            .setInitialDelay(delayMs.coerceAtLeast(1_000L), TimeUnit.MILLISECONDS)
            .setInputData(input)
            .addTag(WORK_TAG_COMPANION)
            .addTag(type.name)
            .build()
        workManager.enqueueUniqueWork(
            uniqueWorkName,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun getWorkManagerOrNull(context: Context): WorkManager? {
        return try {
            WorkManager.getInstance(context.applicationContext)
        } catch (_: Throwable) {
            null
        }
    }
}
