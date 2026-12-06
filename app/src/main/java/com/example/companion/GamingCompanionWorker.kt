package com.example.companion

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.service.GamingOverlayService
import com.example.smartgaming.SmartGamingManager
import java.time.ZonedDateTime

class GamingCompanionWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val rawType = inputData.getString(GamingCompanionScheduler.KEY_NOTIFICATION_TYPE)
        val type = runCatching { CompanionNotificationType.valueOf(rawType.orEmpty()) }
            .getOrNull() ?: return Result.failure()

        val now = currentClockProvider()
        val outcome = executeForType(applicationContext, type, now)
        return if (outcome.success) Result.success() else Result.success()
    }

    data class ExecutionOutcome(
        val delivered: Boolean,
        val reason: String,
        val success: Boolean = true
    )

    companion object {
        @Volatile
        internal var currentClockProvider: () -> ZonedDateTime = { ZonedDateTime.now() }

        @Volatile
        internal var activeSessionChecker: () -> Boolean = {
            SmartGamingManager.autopilotState.value.isSessionActive ||
                GamingOverlayService.isServiceRunning.value
        }

        suspend fun executeForType(
            context: Context,
            type: CompanionNotificationType,
            now: ZonedDateTime = currentClockProvider(),
            hasPermissionOverride: Boolean? = null,
            isActiveSessionOverride: Boolean? = null,
            shouldRescheduleNext: Boolean = true
        ): ExecutionOutcome {
            val settings = GamingCompanionPreferences.getSettings(context)
            val hasPerm = hasPermissionOverride ?: GamingCompanionNotifier.hasNotificationPermission(context)
            val isSessionActive = isActiveSessionOverride ?: activeSessionChecker()

            val decision = GamingCompanionPolicy.evaluateDelivery(
                type = type,
                settings = settings,
                now = now,
                hasNotificationPermission = hasPerm,
                isActiveGamingSession = isSessionActive
            )

            return when (decision) {
                is DeliveryDecision.Allowed -> {
                    val todayKey = GamingCompanionPolicy.formatDateKey(now.toLocalDate())
                    val nowMs = now.toInstant().toEpochMilli()
                    var pickedMotivationIdx: Int? = null

                    val (title, body) = when (type) {
                        CompanionNotificationType.SMART_REMINDER -> {
                            val titleSeed = now.dayOfYear
                            GamingCompanionMessages.buildSmartReminderTitle(titleSeed) to
                                GamingCompanionMessages.buildSmartReminderBody(
                                    settings.smartReminderHour,
                                    settings.smartReminderMinute
                                )
                        }
                        CompanionNotificationType.DAILY_MOTIVATION -> {
                            val idx = GamingCompanionMessages.pickNextMotivationIndex(
                                settings.lastMotivationMessageIndex
                            )
                            pickedMotivationIdx = idx
                            "Daily Gaming Motivation" to GamingCompanionMessages.getMotivationMessage(idx)
                        }
                    }

                    val dispatch = GamingCompanionNotifier.postNotification(
                        context = context,
                        type = type,
                        title = title,
                        body = body,
                        isTestPreview = false
                    )

                    val updatedSettings = if (dispatch.posted) {
                        GamingCompanionPreferences.recordDelivery(
                            context = context,
                            type = type,
                            dateKey = todayKey,
                            timestampMs = nowMs,
                            motivationIndex = pickedMotivationIdx
                        )
                    } else {
                        settings
                    }

                    if (shouldRescheduleNext) {
                        GamingCompanionScheduler.syncAllSchedules(context, updatedSettings, now)
                    }

                    ExecutionOutcome(
                        delivered = dispatch.posted,
                        reason = dispatch.message
                    )
                }
                is DeliveryDecision.Blocked -> {
                    if (shouldRescheduleNext) {
                        if (decision.shouldReschedule) {
                            GamingCompanionScheduler.scheduleDeferredRetry(context, type, settings, now)
                        } else {
                            GamingCompanionScheduler.cancelWorkForType(context, type)
                        }
                    }
                    ExecutionOutcome(
                        delivered = false,
                        reason = decision.reason
                    )
                }
            }
        }
    }
}
