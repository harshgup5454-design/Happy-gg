package com.example.data

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ui.screens.GamePreparationIntroDialog
import com.example.ui.screens.GamePreparationScreen
import com.example.ui.theme.GameBoostTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GamePreparationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: GameBoostDatabase
    private lateinit var nm: NotificationManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, GameBoostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        DeviceControlEngine.systemIntWriteOverrideForTesting = null
        DeviceControlEngine.restoreOrderHook = null
        GamePreparationManager.resetForTesting(app)
        SessionLifecycleMarker.resetForTesting(app)
        QuickBoostEngine.resetForTesting(app)
        app.getSharedPreferences("gameboost_applied_targets", Context.MODE_PRIVATE).edit().clear().commit()

        ShadowSettings.setCanDrawOverlays(true)
        val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        shadowOf(appOps).setMode(
            android.app.AppOpsManager.OPSTR_WRITE_SETTINGS,
            android.os.Process.myUid(),
            app.packageName,
            android.app.AppOpsManager.MODE_ALLOWED
        )
        shadowOf(app.contentResolver) // touch cr
        Shadows.shadowOf(nm).setNotificationPolicyAccessGranted(true)

        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 100)
        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000)
        Settings.System.putInt(app.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    @After
    fun tearDown() {
        DeviceControlEngine.systemIntWriteOverrideForTesting = null
        DeviceControlEngine.restoreOrderHook = null
        GamePreparationManager.resetForTesting(app)
        SessionLifecycleMarker.resetForTesting(app)
        QuickBoostEngine.resetForTesting(app)
        db.close()
    }

    @Test
    fun firstTimeOnboardingPersistsCompletionAndNeverInterruptsAgain() {
        assertTrue(GamePreparationManager.shouldShowFirstTimeIntro(app))
        assertFalse(GamePreparationManager.isIntroCompleted(app))

        var prepareClicks = 0
        var customizeClicks = 0
        var skipClicks = 0

        composeTestRule.setContent {
            GameBoostTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    GamePreparationIntroDialog(
                        onPrepareMyPhone = {
                            prepareClicks++
                            GamePreparationManager.setIntroCompleted(app, true)
                        },
                        onCustomizeSettings = { customizeClicks++ },
                        onSkipForNow = { skipClicks++ }
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Before you jump in").assertIsDisplayed()
        composeTestRule.onNodeWithTag("game_prep_intro_prepare_button").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("game_prep_intro_customize_button").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("game_prep_intro_skip_button").performScrollTo().assertIsDisplayed().performClick()

        assertEquals(1, prepareClicks)
        assertEquals(1, customizeClicks)
        assertEquals(1, skipClicks)
        assertTrue(GamePreparationManager.isIntroCompleted(app))
        assertFalse(GamePreparationManager.shouldShowFirstTimeIntro(app))
    }

    @Test
    fun permissionsDeniedReportsPermissionRequiredAndCreatesNoSystemBaseline() = runBlocking {
        withTimeout(10_000L) {
            val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
            shadowOf(appOps).setMode(
                android.app.AppOpsManager.OPSTR_WRITE_SETTINGS,
                android.os.Process.myUid(),
                app.packageName,
                android.app.AppOpsManager.MODE_IGNORED
            )
            Shadows.shadowOf(nm).setNotificationPolicyAccessGranted(false)

            var suspended = false
            val result = GamePreparationManager.applyPreparation(
                context = app,
                database = db,
                config = GamePreparationConfig(
                    enableDnd = true,
                    adjustBrightness = true,
                    targetBrightnessLevel = 160,
                    adjustScreenTimeout = true,
                    targetTimeoutMs = 300_000,
                    reduceZeroXBackgroundWorkload = true
                ),
                onSuspendZeroXWorkload = { suspended = true }
            )

            val byKey = result.results.associateBy { it.key }
            assertEquals(PreparationSettingStatus.PERMISSION_REQUIRED, byKey[PreparationSettingKey.DO_NOT_DISTURB]?.status)
            assertEquals(PreparationSettingStatus.PERMISSION_REQUIRED, byKey[PreparationSettingKey.SCREEN_BRIGHTNESS]?.status)
            assertEquals(PreparationSettingStatus.PERMISSION_REQUIRED, byKey[PreparationSettingKey.SCREEN_TIMEOUT]?.status)
            assertEquals(PreparationSettingStatus.APPLIED, byKey[PreparationSettingKey.BACKGROUND_WORKLOAD]?.status)
            assertTrue(suspended)
            assertFalse(result.hasRestorableBaseline)
            assertNull(db.deviceControlDao().getSavedSystemState())
            assertEquals(60_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))
            assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
        }
    }

    @Test
    fun allSupportedSettingsApplyAndRestoreCleanlyViaSingleOwner() = runBlocking {
        withTimeout(10_000L) {
            var suspended = false
            val config = GamePreparationConfig(
                enableDnd = true,
                dndFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                adjustBrightness = true,
                targetBrightnessLevel = 180,
                adjustScreenTimeout = true,
                targetTimeoutMs = 600_000,
                reduceZeroXBackgroundWorkload = true
            )

            val applyResult = GamePreparationManager.applyPreparation(
                context = app,
                database = db,
                config = config,
                onSuspendZeroXWorkload = { suspended = true }
            )

            assertEquals(4, applyResult.appliedCount)
            assertTrue(suspended)
            assertTrue(applyResult.hasRestorableBaseline)
            assertTrue(GamePreparationManager.isPreparationActive(app))
            assertTrue(GamePreparationManager.isBackgroundWorkloadSuspended.value)
            assertEquals(BaselineOwner.GAME_PREPARATION, SessionLifecycleMarker.getProfileBaselineOwner(app))

            assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
            assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE))
            assertEquals(180, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS))
            assertEquals(600_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))

            val restoreResult = SessionRestorationCoordinator.restoreAllSessionSettings(app, db)
            assertTrue(restoreResult.clearedBaseline)
            assertTrue(restoreResult.failedRetryable.isEmpty())
            assertTrue(restoreResult.permissionUnavailable.isEmpty())
            assertNull(db.deviceControlDao().getSavedSystemState())
            assertFalse(GamePreparationManager.isPreparationActive(app))
            assertFalse(GamePreparationManager.isBackgroundWorkloadSuspended.value)

            assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
            assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE))
            assertEquals(100, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS))
            assertEquals(60_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))
        }
    }

    @Test
    fun userModifiedSettingsDuringSessionArePreservedOnRestore() = runBlocking {
        withTimeout(10_000L) {
            GamePreparationManager.applyPreparation(
                context = app,
                database = db,
                config = GamePreparationConfig(
                    enableDnd = true,
                    dndFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                    adjustBrightness = true,
                    targetBrightnessLevel = 170,
                    adjustScreenTimeout = true,
                    targetTimeoutMs = 300_000,
                    reduceZeroXBackgroundWorkload = false
                )
            )

            // User manually adjusts brightness and DND mid-session
            Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 220)
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)

            val restoreResult = SessionRestorationCoordinator.restoreAllSessionSettings(app, db)
            assertTrue(restoreResult.clearedBaseline)
            assertTrue(restoreResult.skippedUserModified.contains("Screen Brightness"))
            assertTrue(restoreResult.skippedUserModified.contains("Do Not Disturb"))
            assertTrue(restoreResult.restoredSettings.contains("Screen Timeout"))

            // Manual choices remain untouched; untouched timeout restored
            assertEquals(220, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS))
            assertEquals(NotificationManager.INTERRUPTION_FILTER_ALARMS, nm.currentInterruptionFilter)
            assertEquals(60_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))
        }
    }

    @Test
    fun failedRestorationRetainsBaselineAndSucceedsOnRetry() = runBlocking {
        withTimeout(10_000L) {
            GamePreparationManager.applyPreparation(
                context = app,
                database = db,
                config = GamePreparationConfig(
                    enableDnd = true,
                    adjustBrightness = false,
                    adjustScreenTimeout = true,
                    targetTimeoutMs = 300_000,
                    reduceZeroXBackgroundWorkload = true
                )
            )

            // Simulate transient write failure for WRITE_SETTINGS during restore
            DeviceControlEngine.systemIntWriteOverrideForTesting = { _, _ -> false }
            val failedAttempt = SessionRestorationCoordinator.restoreAllSessionSettings(app, db)
            assertFalse(failedAttempt.clearedBaseline)
            assertTrue(failedAttempt.failedRetryable.contains("Modify System Settings"))
            assertNotNull(db.deviceControlDao().getSavedSystemState())
            assertTrue(GamePreparationManager.isPreparationActive(app))

            // DND was already restored cleanly and cleared from remaining baseline
            assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)

            // Now allow writes again and retry via SessionRestorationCoordinator
            DeviceControlEngine.systemIntWriteOverrideForTesting = null
            val retryAttempt = SessionRestorationCoordinator.restoreAllSessionSettings(app, db)
            assertTrue(retryAttempt.clearedBaseline)
            assertTrue(retryAttempt.failedRetryable.isEmpty())
            assertNull(db.deviceControlDao().getSavedSystemState())
            assertFalse(GamePreparationManager.isPreparationActive(app))
            assertFalse(GamePreparationManager.isBackgroundWorkloadSuspended.value)
            assertEquals(60_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))
        }
    }

    @Test
    fun processDeathRecoveryDetectsAndRestoresAbandonedPreparationBaseline() = runBlocking {
        withTimeout(10_000L) {
            GamePreparationManager.applyPreparation(
                context = app,
                database = db,
                config = GamePreparationConfig(
                    enableDnd = true,
                    adjustBrightness = false,
                    adjustScreenTimeout = true,
                    targetTimeoutMs = 600_000,
                    reduceZeroXBackgroundWorkload = true
                )
            )
            assertFalse(SessionLifecycleMarker.isProfileBaselineFromPreviousProcess(app))

            // Simulate process death & cold-start recreation
            SessionLifecycleMarker.simulateProcessRecreationForTesting()
            assertTrue(SessionLifecycleMarker.isProfileBaselineFromPreviousProcess(app))
            assertEquals(BaselineOwner.GAME_PREPARATION, SessionLifecycleMarker.getProfileBaselineOwner(app))
            assertNotNull(db.deviceControlDao().getSavedSystemState())

            // Standalone recovery restores settings and clears baseline
            val recovered = SessionRestorationCoordinator.endSessionStandalone(app, db)
            assertTrue(recovered.clearedBaseline)
            assertNull(db.deviceControlDao().getSavedSystemState())
            assertEquals(BaselineOwner.NONE, SessionLifecycleMarker.getProfileBaselineOwner(app))
            assertEquals(60_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))
            assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
        }
    }

    @Test
    fun noDuplicateRestorationOwnershipWhenExistingSessionOwnsBaseline() = runBlocking {
        withTimeout(10_000L) {
            // Existing active gaming session writes original timeout 60_000 -> 120_000
            DeviceControlEngine.applyProfileDetailed(app, ProfileType.BALANCED, db) {}
            SessionLifecycleMarker.recordProfileBaselineOwner(app, BaselineOwner.GAMING_SESSION)

            // User also runs Game Preparation raising timeout to 600_000
            GamePreparationManager.applyPreparation(
                context = app,
                database = db,
                config = GamePreparationConfig(
                    enableDnd = false,
                    adjustBrightness = false,
                    adjustScreenTimeout = true,
                    targetTimeoutMs = 600_000,
                    reduceZeroXBackgroundWorkload = false
                )
            )

            // Stronger GAMING_SESSION owner must NOT be overwritten, and original 60_000 must be preserved!
            assertEquals(BaselineOwner.GAMING_SESSION, SessionLifecycleMarker.getProfileBaselineOwner(app))
            val saved = db.deviceControlDao().getSavedSystemState()
            assertNotNull(saved)
            assertEquals(60_000, saved?.originalScreenTimeoutMs)

            // Single restore brings timeout all the way back to original 60_000
            val restored = SessionRestorationCoordinator.restoreAllSessionSettings(app, db)
            assertTrue(restored.clearedBaseline)
            assertEquals(60_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))
        }
    }

    @Test
    fun preparationConfirmationCancellationDoesNotApplyChanges() {
        var applied = 0
        val games = listOf(
            GameProfile(id = "ff", name = "Free Fire India", packageName = "com.dts.freefireth", isInstalled = true)
        )

        composeTestRule.setContent {
            GameBoostTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    GamePreparationScreen(
                        uiState = GamePreparationUiState(
                            snapshot = GamePreparationDeviceSnapshot(
                                availableRamGb = 1.8f,
                                totalRamGb = 4.0f,
                                isMemoryAvailable = true,
                                isPowerSaveMode = false,
                                isPowerSaveAvailable = true,
                                batteryLevelPercent = 28,
                                canWriteSettings = true,
                                canAccessDnd = true
                            )
                        ),
                        availableGames = games,
                        noHudModeEnabled = true,
                        openConfirmationInitially = true,
                        onRefreshSnapshot = {},
                        onUpdateConfig = {},
                        onConfirmApply = { applied++ },
                        onRestoreSettings = {},
                        onLaunchGame = {},
                        onOpenDndSettings = {},
                        onOpenWriteSettings = {},
                        onOpenDeveloperOptions = { false },
                        onBackClick = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("game_prep_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("game_prep_confirm_cancel_button").performClick()
        assertEquals(0, applied)
        // Verify No-HUD compatibility badge is shown cleanly
        composeTestRule.onNodeWithText("No-HUD Mode").assertIsDisplayed()
    }

    @Test
    fun developerOptionsGuidanceIncludesDrawbacksAndSafeIntentFallback() {
        assertTrue(GamePreparationManager.developerOptionsGuidance.isNotEmpty())
        assertTrue(GamePreparationManager.developerOptionsGuidance.all { it.possibleDrawback.isNotBlank() })
        // Unresolved in default Robolectric environment -> returns false gracefully without throwing
        assertFalse(GamePreparationManager.openDeveloperOptions(app))
    }

    @Test
    fun workloadOnlyAndUserModifiedPreparationClearsCleanlyOnStopSmartGamingSession() = runBlocking {
        withTimeout(10_000L) {
            GamePreparationManager.applyPreparation(
                context = app,
                database = db,
                config = GamePreparationConfig(
                    enableDnd = false,
                    adjustBrightness = false,
                    adjustScreenTimeout = false,
                    reduceZeroXBackgroundWorkload = true
                )
            )
            assertTrue(GamePreparationManager.isPreparationActive(app))
            assertTrue(GamePreparationManager.isBackgroundWorkloadSuspended.value)

            // Even without a Room SavedSystemState baseline, standalone restore clears preparation & workload flags
            val workloadRestore = SessionRestorationCoordinator.endSessionStandalone(app, db)
            assertTrue(workloadRestore.failedRetryable.isEmpty())
            assertTrue(workloadRestore.permissionUnavailable.isEmpty())
            assertFalse(GamePreparationManager.isPreparationActive(app))
            assertFalse(GamePreparationManager.isBackgroundWorkloadSuspended.value)

            // Now apply with a setting that the user manually overrides, then stop an active session
            GamePreparationManager.applyPreparation(
                context = app,
                database = db,
                config = GamePreparationConfig(
                    enableDnd = false,
                    adjustBrightness = false,
                    adjustScreenTimeout = true,
                    targetTimeoutMs = 300_000,
                    reduceZeroXBackgroundWorkload = true
                )
            )
            com.example.smartgaming.SmartGamingManager.startSmartGamingSession(
                context = app,
                profileType = ProfileType.BALANCED,
                database = db,
                onPermissionRequired = {}
            )
            Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 600_000)

            val stopResult = com.example.smartgaming.SmartGamingManager.stopSmartGamingSession(app, db)
            assertTrue(stopResult.skippedUserModified.contains("Screen Timeout"))
            assertFalse(GamePreparationManager.isPreparationActive(app))
            assertFalse(GamePreparationManager.isBackgroundWorkloadSuspended.value)
        }
    }

    @Test
    fun viewModelEndSessionBenchmarkStopAndPendingRecoveryClearGamePreparationState() {
        val singletonDb = GameBoostDatabase.getDatabase(app)
        runBlocking { singletonDb.deviceControlDao().clearSavedSystemState() }

        val viewModel = com.example.viewmodel.GameBoostViewModel(app)
        try {
            fun waitUntil(timeoutMs: Long = 4_000L, predicate: () -> Boolean) {
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    shadowOf(android.os.Looper.getMainLooper()).idle()
                    if (predicate()) return
                    Thread.sleep(20)
                }
                shadowOf(android.os.Looper.getMainLooper()).idle()
                assertTrue("Condition was not met within ${timeoutMs}ms", predicate())
            }

            // 1. Apply preparation -> active & suspended -> endSession() clears both
            viewModel.applyGamePreparation(app)
            waitUntil {
                viewModel.gamePreparationState.value.isActive &&
                    viewModel.gamePreparationState.value.isBackgroundWorkloadSuspended &&
                    !viewModel.gamePreparationState.value.isApplying
            }
            assertTrue(GamePreparationManager.isPreparationActive(app))

            viewModel.endSession(app)
            waitUntil {
                !viewModel.isRestoringSession.value &&
                    !GamePreparationManager.isPreparationActive(app) &&
                    !viewModel.gamePreparationState.value.isActive
            }
            assertFalse(GamePreparationManager.isBackgroundWorkloadSuspended.value)
            assertFalse(viewModel.gamePreparationState.value.isBackgroundWorkloadSuspended)

            // 2. Apply preparation + benchmark session -> stopBenchmarkSession() clears both
            viewModel.applyGamePreparation(app)
            waitUntil {
                viewModel.gamePreparationState.value.isActive &&
                    viewModel.gamePreparationState.value.isBackgroundWorkloadSuspended &&
                    !viewModel.gamePreparationState.value.isApplying
            }
            viewModel.startBenchmarkSession(
                context = app,
                label = "Prep Stop Test",
                gameTitle = "Free Fire India"
            )
            assertTrue(viewModel.isBenchmarking.value)
            viewModel.stopBenchmarkSession(app)
            waitUntil {
                !viewModel.isBenchmarking.value &&
                    !viewModel.isRestoringSession.value &&
                    !GamePreparationManager.isPreparationActive(app) &&
                    !viewModel.gamePreparationState.value.isActive
            }
            assertFalse(GamePreparationManager.isBackgroundWorkloadSuspended.value)
            assertFalse(viewModel.gamePreparationState.value.isBackgroundWorkloadSuspended)

            // 3. Apply preparation -> simulate process death -> restorePendingRecovery() clears both
            viewModel.applyGamePreparation(app)
            waitUntil {
                viewModel.gamePreparationState.value.isActive &&
                    viewModel.gamePreparationState.value.isBackgroundWorkloadSuspended &&
                    !viewModel.gamePreparationState.value.isApplying
            }
            SessionLifecycleMarker.simulateProcessRecreationForTesting()
            viewModel.checkPendingRecoveryOnResume(app)
            waitUntil { viewModel.pendingRecoveryState.value.hasUnfinishedBaseline }

            viewModel.restorePendingRecovery(app)
            waitUntil {
                !viewModel.pendingRecoveryState.value.hasUnfinishedBaseline &&
                    !viewModel.isRestoringSession.value &&
                    !GamePreparationManager.isPreparationActive(app) &&
                    !viewModel.gamePreparationState.value.isActive
            }
            assertFalse(GamePreparationManager.isBackgroundWorkloadSuspended.value)
            assertFalse(viewModel.gamePreparationState.value.isBackgroundWorkloadSuspended)
        } finally {
            viewModel.pauseBenchmarkPolling()
            runBlocking { singletonDb.deviceControlDao().clearSavedSystemState() }
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
    }
}
