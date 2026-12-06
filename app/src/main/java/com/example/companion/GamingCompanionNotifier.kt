package com.example.companion

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

data class NotificationDispatchResult(
    val posted: Boolean,
    val message: String
)

object GamingCompanionNotifier {
    const val EXTRA_COMPANION_OPENED = "extra_companion_notification_opened"
    const val EXTRA_TARGET_ROUTE = "extra_target_route"
    const val ROUTE_GAMES = "space"
    const val ROUTE_SETTINGS = "settings"

    fun hasNotificationPermission(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return try {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        } catch (_: Throwable) {
            true
        }
    }

    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val remindersChannel = NotificationChannel(
            CompanionNotificationType.SMART_REMINDER.channelId,
            "Smart Gaming Reminders",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Scheduled reminders at your preferred gaming window"
            setShowBadge(true)
        }

        val motivationChannel = NotificationChannel(
            CompanionNotificationType.DAILY_MOTIVATION.channelId,
            "Daily Gaming Motivation",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "One daily motivational gaming message"
            setShowBadge(false)
        }

        manager.createNotificationChannel(remindersChannel)
        manager.createNotificationChannel(motivationChannel)
    }

    fun buildContentIntent(
        context: Context,
        type: CompanionNotificationType
    ): PendingIntent {
        val targetRoute = when (type) {
            CompanionNotificationType.SMART_REMINDER -> ROUTE_GAMES
            CompanionNotificationType.DAILY_MOTIVATION -> ROUTE_SETTINGS
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TARGET_ROUTE, targetRoute)
            putExtra(EXTRA_COMPANION_OPENED, true)
        }
        return PendingIntent.getActivity(
            context,
            type.notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun postNotification(
        context: Context,
        type: CompanionNotificationType,
        title: String,
        body: String,
        isTestPreview: Boolean = false
    ): NotificationDispatchResult {
        if (!hasNotificationPermission(context)) {
            return NotificationDispatchResult(
                posted = false,
                message = "Notification permission is not granted."
            )
        }

        ensureNotificationChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return NotificationDispatchResult(false, "NotificationManager unavailable.")

        val contentIntent = buildContentIntent(context, type)
        val notification = NotificationCompat.Builder(context, type.channelId)
            .setSmallIcon(R.drawable.ic_notification_gamepad)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(
                if (type == CompanionNotificationType.SMART_REMINDER) {
                    NotificationCompat.CATEGORY_REMINDER
                } else {
                    NotificationCompat.CATEGORY_RECOMMENDATION
                }
            )
            .build()

        val notificationId = if (isTestPreview) type.notificationId + 100 else type.notificationId
        return try {
            manager.notify(notificationId, notification)
            NotificationDispatchResult(
                posted = true,
                message = if (isTestPreview) "Test notification sent." else "Notification delivered."
            )
        } catch (se: SecurityException) {
            NotificationDispatchResult(false, "Notification permission denied: ${se.message}")
        } catch (t: Throwable) {
            NotificationDispatchResult(false, "Unable to show notification: ${t.message}")
        }
    }

    fun sendTestNotification(
        context: Context,
        settings: GamingCompanionSettings,
        preferredType: CompanionNotificationType = CompanionNotificationType.SMART_REMINDER
    ): NotificationDispatchResult {
        val (title, body) = when (preferredType) {
            CompanionNotificationType.SMART_REMINDER -> {
                "Test: ${GamingCompanionMessages.buildSmartReminderTitle(0)}" to
                    GamingCompanionMessages.buildSmartReminderBody(
                        settings.smartReminderHour,
                        settings.smartReminderMinute
                    )
            }
            CompanionNotificationType.DAILY_MOTIVATION -> {
                val nextIdx = GamingCompanionMessages.pickNextMotivationIndex(settings.lastMotivationMessageIndex)
                "Test: Daily Gaming Motivation" to GamingCompanionMessages.getMotivationMessage(nextIdx)
            }
        }
        return postNotification(
            context = context,
            type = preferredType,
            title = title,
            body = body,
            isTestPreview = true
        )
    }
}
