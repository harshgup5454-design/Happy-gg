package com.example.companion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * Re-aligns Gaming Companion WorkManager schedules after device reboot,
 * timezone changes, manual clock changes, or app updates.
 */
class GamingCompanionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                handleSystemEvent(context.applicationContext, action)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED
        )

        suspend fun handleSystemEvent(
            context: Context,
            action: String,
            now: ZonedDateTime = ZonedDateTime.now()
        ) {
            if (action !in SUPPORTED_ACTIONS) return
            val settings = GamingCompanionPreferences.getSettings(context)
            if (settings.smartReminderEnabled || settings.dailyMotivationEnabled) {
                GamingCompanionNotifier.ensureNotificationChannels(context)
                GamingCompanionScheduler.syncAllSchedules(context, settings, now)
            } else {
                GamingCompanionScheduler.cancelAll(context)
            }
        }
    }
}
