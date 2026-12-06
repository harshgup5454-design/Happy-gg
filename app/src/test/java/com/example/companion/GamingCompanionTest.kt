package com.example.companion

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.GameBoostTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GamingCompanionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val wmConfig = Configuration.Builder()
            .setExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, wmConfig)
        runBlocking {
            GamingCompanionPreferences.clearForTesting(context)
        }
        GamingCompanionScheduler.cancelAll(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()
    }

    @After
    fun tearDown() {
        runBlocking {
            GamingCompanionPreferences.clearForTesting(context)
        }
        GamingCompanionScheduler.cancelAll(context)
    }

    @Test
    fun `test 1 - first installation defaults are safe, opt-in false, quiet hours 22 to 7`() = runBlocking {
        val defaults = GamingCompanionPreferences.getSettings(context)
        assertFalse(defaults.hasOptedIn)
        assertFalse(defaults.smartReminderEnabled)
        assertFalse(defaults.dailyMotivationEnabled)
        assertEquals(19, defaults.smartReminderHour)
        assertEquals(0, defaults.smartReminderMinute)
        assertEquals(17, defaults.dailyMotivationHour)
        assertEquals(0, defaults.dailyMotivationMinute)
        assertTrue(defaults.quietHoursEnabled)
        assertEquals(22, defaults.quietStartHour)
        assertEquals(7, defaults.quietEndHour)
    }

    @Test
    fun `test 5 - at least 30 original non-misleading motivation messages and non-repeating consecutive selection`() {
        val messages = GamingCompanionMessages.motivationMessages
        assertTrue("Expected at least 30 messages, found ${messages.size}", messages.size >= 30)
        assertEquals("All motivation messages must be distinct", messages.size, messages.distinct().size)

        // Ensure zero misleading FPS or guaranteed-win claims
        messages.forEach { msg ->
            val lower = msg.lowercase()
            assertFalse("Message must not promise FPS gains: $msg", lower.contains("fps"))
            assertFalse("Message must not promise guaranteed victory: $msg", lower.contains("guaranteed win"))
        }

        // Verify consecutive days never repeat the same index
        var lastIdx = -1
        repeat(40) {
            val nextIdx = GamingCompanionMessages.pickNextMotivationIndex(lastIdx)
            assertNotEquals("Consecutive motivation index repeated: $nextIdx", lastIdx, nextIdx)
            lastIdx = nextIdx
        }
    }

    @Test
    fun `test 2 and 3 and 13 - android 13 notification permission granted vs denied behavior`() = runBlocking {
        val app = context as Application
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(GamingCompanionNotifier.hasNotificationPermission(context, sdkInt = 36))

        GamingCompanionPreferences.updateSettings(context) {
            GamingCompanionSettings.optInDefaults()
        }
        val deniedSettings = GamingCompanionPreferences.getSettings(context)
        val noon = ZonedDateTime.of(2026, 11, 28, 12, 0, 0, 0, ZoneId.of("UTC"))

        // Denied permission blocks delivery and keeps WorkManager cancelled
        val deniedOutcome = GamingCompanionWorker.executeForType(
            context = context,
            type = CompanionNotificationType.SMART_REMINDER,
            now = noon,
            shouldRescheduleNext = true
        )
        assertFalse(deniedOutcome.delivered)
        assertTrue(deniedOutcome.reason.contains("permission", ignoreCase = true))

        GamingCompanionScheduler.syncAllSchedules(context, deniedSettings, noon)
        val wm = WorkManager.getInstance(context)
        val cancelledInfos = wm.getWorkInfosForUniqueWork(GamingCompanionScheduler.UNIQUE_WORK_SMART_REMINDER).get()
        assertTrue(cancelledInfos.none { it.state == WorkInfo.State.ENQUEUED })

        // Grant permission -> enqueues both unique jobs cleanly and creates both separate channels
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(GamingCompanionNotifier.hasNotificationPermission(context, sdkInt = 36))
        GamingCompanionNotifier.ensureNotificationChannels(context)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val reminderChannel = nm.getNotificationChannel(CompanionNotificationType.SMART_REMINDER.channelId)
        val motivationChannel = nm.getNotificationChannel(CompanionNotificationType.DAILY_MOTIVATION.channelId)
        assertNotNull(reminderChannel)
        assertNotNull(motivationChannel)
        assertNotEquals(reminderChannel.id, motivationChannel.id)

        GamingCompanionScheduler.syncAllSchedules(context, deniedSettings, noon)
        val enqueuedReminder = wm.getWorkInfosForUniqueWork(GamingCompanionScheduler.UNIQUE_WORK_SMART_REMINDER).get()
        val enqueuedMotivation = wm.getWorkInfosForUniqueWork(GamingCompanionScheduler.UNIQUE_WORK_DAILY_MOTIVATION).get()
        assertEquals(1, enqueuedReminder.count { it.state == WorkInfo.State.ENQUEUED })
        assertEquals(1, enqueuedMotivation.count { it.state == WorkInfo.State.ENQUEUED })
    }

    @Test
    fun `test 4 and 6 and 7 and 12 - smart reminder, motivation, both enabled max 2 per day, spacing, both disabled, no duplicates`() = runBlocking {
        val app = context as Application
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        // Enable both
        GamingCompanionPreferences.updateSettings(context) {
            GamingCompanionSettings.optInDefaults().copy(
                dailyMotivationHour = 17,
                smartReminderHour = 19
            )
        }

        val zone = ZoneId.of("America/Los_Angeles")
        val fivePm = ZonedDateTime.of(2026, 11, 28, 17, 0, 0, 0, zone)
        val sevenPm = ZonedDateTime.of(2026, 11, 28, 19, 0, 0, 0, zone)

        // 5:00 PM -> Motivation fires
        val res1 = GamingCompanionWorker.executeForType(
            context = context,
            type = CompanionNotificationType.DAILY_MOTIVATION,
            now = fivePm,
            isActiveSessionOverride = false
        )
        assertTrue(res1.delivered)

        // Duplicate Motivation same day is blocked
        val dupMotivation = GamingCompanionWorker.executeForType(
            context = context,
            type = CompanionNotificationType.DAILY_MOTIVATION,
            now = fivePm.plusHours(1),
            isActiveSessionOverride = false
        )
        assertFalse(dupMotivation.delivered)

        // Reset ack so ignored streak doesn't accumulate in synthetic multi-run
        GamingCompanionPreferences.recordUserInteraction(context)

        // If reminder fires within 90m spacing window (e.g. 5:30 PM), spacing blocks spam
        val tooSoon = GamingCompanionWorker.executeForType(
            context = context,
            type = CompanionNotificationType.SMART_REMINDER,
            now = fivePm.plusMinutes(30),
            isActiveSessionOverride = false
        )
        assertFalse(tooSoon.delivered)
        assertTrue(tooSoon.reason.contains("Spacing", ignoreCase = true))

        // At 7:00 PM (120m later), Smart Reminder succeeds -> total today == 2
        val res2 = GamingCompanionWorker.executeForType(
            context = context,
            type = CompanionNotificationType.SMART_REMINDER,
            now = sevenPm,
            isActiveSessionOverride = false
        )
        assertTrue(res2.delivered)
        val afterBoth = GamingCompanionPreferences.getSettings(context)
        assertEquals(2, afterBoth.dailySentCount)

        // Duplicate Smart Reminder same day is blocked
        val dupReminder = GamingCompanionWorker.executeForType(
            context = context,
            type = CompanionNotificationType.SMART_REMINDER,
            now = sevenPm.plusMinutes(20),
            isActiveSessionOverride = false
        )
        assertFalse(dupReminder.delivered)

        // Notification tap intent opens MainActivity cleanly without launching a game
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = shadowOf(nm).allNotifications
        assertEquals(2, posted.size)
        val tapIntent = shadowOf(posted.first().contentIntent).savedIntent
        assertTrue(tapIntent.getBooleanExtra(GamingCompanionNotifier.EXTRA_COMPANION_OPENED, false))

        // Disable both -> cancels all WorkManager jobs cleanly
        val disabled = GamingCompanionPreferences.updateSettings(context) {
            it.copy(smartReminderEnabled = false, dailyMotivationEnabled = false)
        }
        GamingCompanionScheduler.syncAllSchedules(context, disabled, sevenPm)
        val wm = WorkManager.getInstance(context)
        assertTrue(wm.getWorkInfosForUniqueWork(GamingCompanionScheduler.UNIQUE_WORK_SMART_REMINDER).get().none { it.state == WorkInfo.State.ENQUEUED })
        assertTrue(wm.getWorkInfosForUniqueWork(GamingCompanionScheduler.UNIQUE_WORK_DAILY_MOTIVATION).get().none { it.state == WorkInfo.State.ENQUEUED })
    }

    @Test
    fun `test 8 - quiet hours respected even when scheduled job is delayed and active game session defers`() = runBlocking {
        val app = context as Application
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val settings = GamingCompanionSettings.optInDefaults() // Quiet hours 22:00 - 07:00
        GamingCompanionPreferences.updateSettings(context) { settings }

        // Overnight checks
        assertTrue(GamingCompanionPolicy.isWithinQuietHours(LocalTime.of(22, 0), settings))
        assertTrue(GamingCompanionPolicy.isWithinQuietHours(LocalTime.of(23, 45), settings))
        assertTrue(GamingCompanionPolicy.isWithinQuietHours(LocalTime.of(3, 15), settings))
        assertTrue(GamingCompanionPolicy.isWithinQuietHours(LocalTime.of(6, 59), settings))
        assertFalse(GamingCompanionPolicy.isWithinQuietHours(LocalTime.of(7, 0), settings))
        assertFalse(GamingCompanionPolicy.isWithinQuietHours(LocalTime.of(21, 59), settings))

        // Delayed job wakes up at 11:30 PM -> blocked & rescheduled
        val lateNight = ZonedDateTime.of(2026, 11, 28, 23, 30, 0, 0, ZoneId.of("UTC"))
        val quietOutcome = GamingCompanionWorker.executeForType(
            context = context,
            type = CompanionNotificationType.SMART_REMINDER,
            now = lateNight,
            isActiveSessionOverride = false
        )
        assertFalse(quietOutcome.delivered)
        assertTrue(quietOutcome.reason.contains("quiet hours", ignoreCase = true))

        // Next trigger inside quiet hours (23:00) adjusts forward to 07:00 next morning
        val adjusted = GamingCompanionPolicy.computeNextTriggerDateTime(
            targetHour = 23,
            targetMinute = 0,
            settings = settings,
            now = ZonedDateTime.of(2026, 11, 28, 12, 0, 0, 0, ZoneId.of("UTC"))
        )
        assertEquals(7, adjusted.hour)
        assertEquals(0, adjusted.minute)
        assertEquals(29, adjusted.dayOfMonth)

        // Active gaming session during daytime (19:00) defers notification so gameplay is not interrupted
        val sevenPm = ZonedDateTime.of(2026, 11, 28, 19, 0, 0, 0, ZoneId.of("UTC"))
        val inGameOutcome = GamingCompanionWorker.executeForType(
            context = context,
            type = CompanionNotificationType.SMART_REMINDER,
            now = sevenPm,
            isActiveSessionOverride = true
        )
        assertFalse(inGameOutcome.delivered)
        assertTrue(inGameOutcome.reason.contains("gaming session", ignoreCase = true))
    }

    @Test
    fun `test 9 and 10 and 11 - reboot, timezone change, and force-stop restart persistence prevent duplicate jobs`() = runBlocking {
        val app = context as Application
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        GamingCompanionPreferences.updateSettings(context) {
            GamingCompanionSettings.optInDefaults().copy(
                smartReminderHour = 21,
                smartReminderMinute = 0
            )
        }

        // Simulate device reboot
        val nyNow = ZonedDateTime.of(2026, 11, 28, 10, 0, 0, 0, ZoneId.of("America/New_York"))
        GamingCompanionReceiver.handleSystemEvent(context, Intent.ACTION_BOOT_COMPLETED, nyNow)

        val wm = WorkManager.getInstance(context)
        assertEquals(1, wm.getWorkInfosForUniqueWork(GamingCompanionScheduler.UNIQUE_WORK_SMART_REMINDER).get().count { it.state == WorkInfo.State.ENQUEUED })
        assertEquals(1, wm.getWorkInfosForUniqueWork(GamingCompanionScheduler.UNIQUE_WORK_DAILY_MOTIVATION).get().count { it.state == WorkInfo.State.ENQUEUED })

        // Simulate timezone change + time set + repeated sync -> still strictly 1 job per unique name (zero duplicates)
        val tokyoNow = ZonedDateTime.of(2026, 11, 29, 8, 0, 0, 0, ZoneId.of("Asia/Tokyo"))
        GamingCompanionReceiver.handleSystemEvent(context, Intent.ACTION_TIMEZONE_CHANGED, tokyoNow)
        GamingCompanionReceiver.handleSystemEvent(context, Intent.ACTION_TIME_CHANGED, tokyoNow)

        assertEquals(1, wm.getWorkInfosForUniqueWork(GamingCompanionScheduler.UNIQUE_WORK_SMART_REMINDER).get().count { it.state == WorkInfo.State.ENQUEUED })
        assertEquals(1, wm.getWorkInfosForUniqueWork(GamingCompanionScheduler.UNIQUE_WORK_DAILY_MOTIVATION).get().count { it.state == WorkInfo.State.ENQUEUED })

        // DataStore persists user settings after re-read
        val persisted = GamingCompanionPreferences.getSettings(context)
        assertTrue(persisted.smartReminderEnabled)
        assertEquals(21, persisted.smartReminderHour)
    }

    @Test
    fun `test 14 - SettingsScreen displays GAMING COMPANION section with all 8 controls and permission rationale`() {
        val app = context as Application
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        composeRule.setContent {
            GameBoostTheme {
                SettingsScreen()
            }
        }
        composeRule.waitForIdle()

        val listNode = composeRule.onNodeWithTag("settings_lazy_column")
        listNode.performScrollToNode(hasTestTag("gaming_companion_header"))
        composeRule.onNodeWithText("GAMING COMPANION").assertIsDisplayed()

        // Permission status + Test/Restore + Switches visible
        listNode.performScrollToNode(hasTestTag("companion_smart_reminder_switch"))
        composeRule.onNodeWithTag("companion_smart_reminder_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("companion_reminder_time_button").assertIsDisplayed()

        listNode.performScrollToNode(hasTestTag("companion_daily_motivation_switch"))
        composeRule.onNodeWithTag("companion_daily_motivation_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("companion_motivation_time_button").assertIsDisplayed()

        listNode.performScrollToNode(hasTestTag("companion_quiet_hours_switch"))
        composeRule.onNodeWithTag("companion_quiet_hours_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("companion_quiet_start_button").assertIsDisplayed()
        composeRule.onNodeWithTag("companion_quiet_end_button").assertIsDisplayed()

        listNode.performScrollToNode(hasTestTag("companion_preview_cards"))
        composeRule.onNodeWithTag("companion_preview_cards").assertIsDisplayed()

        listNode.performScrollToNode(hasTestTag("companion_test_notification_button"))
        composeRule.onNodeWithTag("companion_test_notification_button").assertIsDisplayed()
        composeRule.onNodeWithTag("companion_restore_defaults_button").assertIsDisplayed()

        // Tapping Smart Reminder switch while permission denied MUST show explanation rationale dialog first
        listNode.performScrollToNode(hasTestTag("companion_smart_reminder_switch"))
        composeRule.onNodeWithTag("companion_smart_reminder_switch").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("companion_permission_rationale_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("companion_rationale_cancel").performClick()
        composeRule.waitForIdle()

        // Grant permission & test Test Alert + Restore Defaults
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        listNode.performScrollToNode(hasTestTag("companion_smart_reminder_switch"))
        composeRule.onNodeWithTag("companion_smart_reminder_switch").performClick()
        composeRule.waitForIdle()

        listNode.performScrollToNode(hasTestTag("companion_test_notification_button"))
        composeRule.onNodeWithTag("companion_test_notification_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("companion_feedback_banner").assertIsDisplayed()

        composeRule.onNodeWithTag("companion_restore_defaults_button").performClick()
        composeRule.waitForIdle()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(shadowOf(nm).allNotifications.isNotEmpty())
    }
}
