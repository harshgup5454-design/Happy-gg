package com.example.companion

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.gamingCompanionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gaming_companion_prefs"
)

object GamingCompanionPreferences {
    private val KEY_OPTED_IN = booleanPreferencesKey("gc_opted_in")
    private val KEY_REMINDER_ENABLED = booleanPreferencesKey("gc_reminder_enabled")
    private val KEY_REMINDER_HOUR = intPreferencesKey("gc_reminder_hour")
    private val KEY_REMINDER_MINUTE = intPreferencesKey("gc_reminder_minute")
    private val KEY_MOTIVATION_ENABLED = booleanPreferencesKey("gc_motivation_enabled")
    private val KEY_MOTIVATION_HOUR = intPreferencesKey("gc_motivation_hour")
    private val KEY_MOTIVATION_MINUTE = intPreferencesKey("gc_motivation_minute")
    private val KEY_QUIET_ENABLED = booleanPreferencesKey("gc_quiet_enabled")
    private val KEY_QUIET_START_HOUR = intPreferencesKey("gc_quiet_start_hour")
    private val KEY_QUIET_START_MINUTE = intPreferencesKey("gc_quiet_start_minute")
    private val KEY_QUIET_END_HOUR = intPreferencesKey("gc_quiet_end_hour")
    private val KEY_QUIET_END_MINUTE = intPreferencesKey("gc_quiet_end_minute")
    private val KEY_LAST_SENT_DATE = stringPreferencesKey("gc_last_sent_date")
    private val KEY_DAILY_SENT_COUNT = intPreferencesKey("gc_daily_sent_count")
    private val KEY_LAST_REMINDER_DATE = stringPreferencesKey("gc_last_reminder_date")
    private val KEY_LAST_MOTIVATION_DATE = stringPreferencesKey("gc_last_motivation_date")
    private val KEY_LAST_SENT_TS = longPreferencesKey("gc_last_sent_ts")
    private val KEY_LAST_MOTIVATION_MSG_IDX = intPreferencesKey("gc_last_motivation_msg_idx")
    private val KEY_IGNORED_STREAK = intPreferencesKey("gc_ignored_streak")
    private val KEY_AWAITING_ACK = booleanPreferencesKey("gc_awaiting_ack")

    fun settingsFlow(context: Context): Flow<GamingCompanionSettings> {
        val appContext = context.applicationContext
        return appContext.gamingCompanionDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { prefs -> mapFromPreferences(prefs) }
    }

    suspend fun getSettings(context: Context): GamingCompanionSettings {
        return settingsFlow(context).first()
    }

    suspend fun updateSettings(
        context: Context,
        transform: (GamingCompanionSettings) -> GamingCompanionSettings
    ): GamingCompanionSettings {
        val appContext = context.applicationContext
        var updatedResult = GamingCompanionSettings()
        appContext.gamingCompanionDataStore.edit { prefs ->
            val current = mapFromPreferences(prefs)
            val next = transform(current)
            updatedResult = next
            writeToPreferences(prefs, next)
        }
        return updatedResult
    }

    suspend fun recordDelivery(
        context: Context,
        type: CompanionNotificationType,
        dateKey: String,
        timestampMs: Long,
        motivationIndex: Int? = null
    ): GamingCompanionSettings {
        return updateSettings(context) { current ->
            val currentDayCount = if (current.lastSentDateKey == dateKey) current.dailySentCount else 0
            val nextIgnoredStreak = if (current.awaitingInteractionAck) {
                (current.ignoredStreakCount + 1).coerceAtMost(GamingCompanionSettings.MAX_IGNORED_STREAK)
            } else {
                0
            }
            current.copy(
                lastSentDateKey = dateKey,
                dailySentCount = (currentDayCount + 1).coerceAtMost(GamingCompanionSettings.MAX_DAILY_NOTIFICATIONS),
                lastReminderSentDateKey = if (type == CompanionNotificationType.SMART_REMINDER) dateKey else current.lastReminderSentDateKey,
                lastMotivationSentDateKey = if (type == CompanionNotificationType.DAILY_MOTIVATION) dateKey else current.lastMotivationSentDateKey,
                lastSentTimestampMs = timestampMs,
                lastMotivationMessageIndex = motivationIndex ?: current.lastMotivationMessageIndex,
                ignoredStreakCount = nextIgnoredStreak,
                awaitingInteractionAck = true
            )
        }
    }

    suspend fun recordUserInteraction(context: Context): GamingCompanionSettings {
        return updateSettings(context) { current ->
            current.copy(
                ignoredStreakCount = 0,
                awaitingInteractionAck = false
            )
        }
    }

    suspend fun restoreDefaults(context: Context, keepOptIn: Boolean = true): GamingCompanionSettings {
        return updateSettings(context) { current ->
            val base = if (keepOptIn && current.hasOptedIn) {
                GamingCompanionSettings.optInDefaults()
            } else {
                GamingCompanionSettings()
            }
            base.copy(
                lastSentDateKey = current.lastSentDateKey,
                dailySentCount = current.dailySentCount,
                lastReminderSentDateKey = current.lastReminderSentDateKey,
                lastMotivationSentDateKey = current.lastMotivationSentDateKey,
                lastSentTimestampMs = current.lastSentTimestampMs,
                lastMotivationMessageIndex = current.lastMotivationMessageIndex,
                ignoredStreakCount = 0,
                awaitingInteractionAck = false
            )
        }
    }

    suspend fun clearForTesting(context: Context) {
        context.applicationContext.gamingCompanionDataStore.edit { it.clear() }
    }

    private fun mapFromPreferences(prefs: Preferences): GamingCompanionSettings {
        return GamingCompanionSettings(
            hasOptedIn = prefs[KEY_OPTED_IN] ?: false,
            smartReminderEnabled = prefs[KEY_REMINDER_ENABLED] ?: false,
            smartReminderHour = (prefs[KEY_REMINDER_HOUR] ?: GamingCompanionSettings.DEFAULT_REMINDER_HOUR).coerceIn(0, 23),
            smartReminderMinute = (prefs[KEY_REMINDER_MINUTE] ?: GamingCompanionSettings.DEFAULT_REMINDER_MINUTE).coerceIn(0, 59),
            dailyMotivationEnabled = prefs[KEY_MOTIVATION_ENABLED] ?: false,
            dailyMotivationHour = (prefs[KEY_MOTIVATION_HOUR] ?: GamingCompanionSettings.DEFAULT_MOTIVATION_HOUR).coerceIn(0, 23),
            dailyMotivationMinute = (prefs[KEY_MOTIVATION_MINUTE] ?: GamingCompanionSettings.DEFAULT_MOTIVATION_MINUTE).coerceIn(0, 59),
            quietHoursEnabled = prefs[KEY_QUIET_ENABLED] ?: true,
            quietStartHour = (prefs[KEY_QUIET_START_HOUR] ?: GamingCompanionSettings.DEFAULT_QUIET_START_HOUR).coerceIn(0, 23),
            quietStartMinute = (prefs[KEY_QUIET_START_MINUTE] ?: GamingCompanionSettings.DEFAULT_QUIET_START_MINUTE).coerceIn(0, 59),
            quietEndHour = (prefs[KEY_QUIET_END_HOUR] ?: GamingCompanionSettings.DEFAULT_QUIET_END_HOUR).coerceIn(0, 23),
            quietEndMinute = (prefs[KEY_QUIET_END_MINUTE] ?: GamingCompanionSettings.DEFAULT_QUIET_END_MINUTE).coerceIn(0, 59),
            lastSentDateKey = prefs[KEY_LAST_SENT_DATE] ?: "",
            dailySentCount = (prefs[KEY_DAILY_SENT_COUNT] ?: 0).coerceAtLeast(0),
            lastReminderSentDateKey = prefs[KEY_LAST_REMINDER_DATE] ?: "",
            lastMotivationSentDateKey = prefs[KEY_LAST_MOTIVATION_DATE] ?: "",
            lastSentTimestampMs = prefs[KEY_LAST_SENT_TS] ?: 0L,
            lastMotivationMessageIndex = prefs[KEY_LAST_MOTIVATION_MSG_IDX] ?: -1,
            ignoredStreakCount = (prefs[KEY_IGNORED_STREAK] ?: 0).coerceAtLeast(0),
            awaitingInteractionAck = prefs[KEY_AWAITING_ACK] ?: false
        )
    }

    private fun writeToPreferences(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        settings: GamingCompanionSettings
    ) {
        prefs[KEY_OPTED_IN] = settings.hasOptedIn
        prefs[KEY_REMINDER_ENABLED] = settings.smartReminderEnabled
        prefs[KEY_REMINDER_HOUR] = settings.smartReminderHour.coerceIn(0, 23)
        prefs[KEY_REMINDER_MINUTE] = settings.smartReminderMinute.coerceIn(0, 59)
        prefs[KEY_MOTIVATION_ENABLED] = settings.dailyMotivationEnabled
        prefs[KEY_MOTIVATION_HOUR] = settings.dailyMotivationHour.coerceIn(0, 23)
        prefs[KEY_MOTIVATION_MINUTE] = settings.dailyMotivationMinute.coerceIn(0, 59)
        prefs[KEY_QUIET_ENABLED] = settings.quietHoursEnabled
        prefs[KEY_QUIET_START_HOUR] = settings.quietStartHour.coerceIn(0, 23)
        prefs[KEY_QUIET_START_MINUTE] = settings.quietStartMinute.coerceIn(0, 59)
        prefs[KEY_QUIET_END_HOUR] = settings.quietEndHour.coerceIn(0, 23)
        prefs[KEY_QUIET_END_MINUTE] = settings.quietEndMinute.coerceIn(0, 59)
        prefs[KEY_LAST_SENT_DATE] = settings.lastSentDateKey
        prefs[KEY_DAILY_SENT_COUNT] = settings.dailySentCount
        prefs[KEY_LAST_REMINDER_DATE] = settings.lastReminderSentDateKey
        prefs[KEY_LAST_MOTIVATION_DATE] = settings.lastMotivationSentDateKey
        prefs[KEY_LAST_SENT_TS] = settings.lastSentTimestampMs
        prefs[KEY_LAST_MOTIVATION_MSG_IDX] = settings.lastMotivationMessageIndex
        prefs[KEY_IGNORED_STREAK] = settings.ignoredStreakCount
        prefs[KEY_AWAITING_ACK] = settings.awaitingInteractionAck
    }
}
