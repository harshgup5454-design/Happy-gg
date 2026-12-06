package com.example

import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.Process
import android.provider.Settings
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.BenchmarkRepository
import com.example.data.DeviceControlEngine
import com.example.data.DeviceStats
import com.example.data.GameBoostDatabase
import com.example.data.NetworkStats
import com.example.data.OverlayPreferences
import com.example.data.ProfileType
import com.example.data.QuickBoostEngine
import com.example.data.QuickBoostRestoreStatus
import com.example.data.SessionLifecycleMarker
import com.example.data.SessionRestorationCoordinator
import com.example.service.GamingOverlayService
import com.example.smartgaming.SmartGamingManager
import com.example.ui.screens.DashboardScreen
import com.example.ui.theme.GameBoostTheme
import com.example.viewmodel.GameBoostViewModel
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Gate0FinalReliabilityRepairsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var singletonDb: GameBoostDatabase
    private var activeViewModel: GameBoostViewModel? = null

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        singletonDb = GameBoostDatabase.getDatabase(app)
        DeviceControlEngine.restoreOrderHook = null
        OverlayPreferences.resetForTesting(app)
        QuickBoostEngine.resetForTesting(app)
        SessionLifecycleMarker.resetForTesting(app)
        GamingOverlayService.setViewModelTelemetryActive(false)
        GamingOverlayService.stopOverlay(app)
        ShadowSettings.setCanDrawOverlays(false)
        setWriteSettingsAccess(false)
        setDndAccess(false)
        runBlocking {
            if (SmartGamingManager.autopilotState.value.isSessionActive) {
                setWriteSettingsAccess(true)
                setDndAccess(true)
                SmartGamingManager.stopSmartGamingSession(app, singletonDb)
                setWriteSettingsAccess(false)
                setDndAccess(false)
            }
            singletonDb.deviceControlDao().clearSavedSystemState()
        }
        drainMainLooper()
    }

    @After
    fun tearDown() {
        activeViewModel?.pauseBenchmarkPolling()
        activeViewModel = null
        DeviceControlEngine.restoreOrderHook = null
        runBlocking {
            setWriteSettingsAccess(true)
            setDndAccess(true)
            if (SmartGamingManager.autopilotState.value.isSessionActive) {
                SmartGamingManager.stopSmartGamingSession(app, singletonDb)
            }
            singletonDb.deviceControlDao().clearSavedSystemState()
        }
        setWriteSettingsAccess(false)
        setDndAccess(false)
        ShadowSettings.setCanDrawOverlays(false)
        QuickBoostEngine.resetForTesting(app)
        OverlayPreferences.resetForTesting(app)
        SessionLifecycleMarker.resetForTesting(app)
        GamingOverlayService.setViewModelTelemetryActive(false)
        GamingOverlayService.stopOverlay(app)
        BenchmarkRepository.clearHistory()
        drainMainLooper()
    }

    private fun setWriteSettingsAccess(allowed: Boolean) {
        val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        shadowOf(appOps).setMode(
            AppOpsManager.OPSTR_WRITE_SETTINGS,
            Process.myUid(),
            app.packageName,
            if (allowed) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_IGNORED
        )
    }

    private fun setDndAccess(allowed: Boolean) {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(nm).setNotificationPolicyAccessGranted(allowed)
    }

    private fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun settleAsync(delayMs: Long = 80L) {
        drainMainLooper()
        Thread.sleep(delayMs)
        drainMainLooper()
    }

    private fun waitUntil(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            drainMainLooper()
            if (predicate()) return
            Thread.sleep(20)
        }
        drainMainLooper()
        assertTrue("Condition was not met within ${timeoutMs}ms", predicate())
    }

    @Test
    fun activeNoHudSession_doesNotShowAbandonedRecoveryAndExposesExplicitEndSession() {
        setWriteSettingsAccess(true)
        setDndAccess(true)
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        val viewModel = GameBoostViewModel(app).also { activeViewModel = it }
        viewModel.startGamingSessionNoHud(
            context = app,
            selectedProfile = null,
            selectedGameTitle = "Free Fire India",
            profileType = ProfileType.SMOOTHNESS_FOCUS,
            allowWithoutGameLaunch = true
        )
        waitUntil { SmartGamingManager.autopilotState.value.isSessionActive }
        assertEquals(1800000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(0, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))

        // Simulate user returning to ZeroX Boost while the No-HUD session is still active
        viewModel.checkPendingRecoveryOnResume(app)
        settleAsync()

        assertFalse(viewModel.pendingRecoveryState.value.hasUnfinishedBaseline)
        // Must NOT auto-restore active No-HUD session settings
        assertEquals(1800000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(0, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))

        composeTestRule.setContent {
            GameBoostTheme {
                val recoveryState by viewModel.pendingRecoveryState.collectAsState()
                val isNoHudActive by viewModel.isNoHudSessionActive.collectAsState()
                val autopilot by viewModel.autopilotState.collectAsState()
                DashboardScreen(
                    stats = DeviceStats(),
                    networkStats = NetworkStats(),
                    bottleneckAnalysis = null,
                    autopilotState = autopilot,
                    pendingRecoveryState = recoveryState,
                    isNoHudSessionActive = isNoHudActive,
                    onEndActiveSession = { viewModel.endSession(app) },
                    onRestorePendingRecovery = { viewModel.restorePendingRecovery(app) },
                    onRunScanClick = {},
                    onOpenChecklistClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cold_start_recovery_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_active_non_hud_session_card"))
        composeTestRule.onNodeWithText("No-HUD Session Active").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_end_active_session_button").performClick()

        waitUntil { !SmartGamingManager.autopilotState.value.isSessionActive && !viewModel.isRestoringSession.value }
        assertFalse(viewModel.isNoHudSessionActive.value)
        assertEquals(60000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        assertNull(runBlocking { singletonDb.deviceControlDao().getSavedSystemState() })
    }

    @Test
    fun genuineProcessRecreation_stillTriggersRecoveryBannerAndProtectsManualUserChanges() {
        setWriteSettingsAccess(true)
        setDndAccess(true)
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        val priorVm = GameBoostViewModel(app).also { activeViewModel = it }
        priorVm.startGamingSessionNoHud(
            context = app,
            selectedProfile = null,
            selectedGameTitle = "Free Fire India",
            profileType = ProfileType.SMOOTHNESS_FOCUS,
            allowWithoutGameLaunch = true
        )
        waitUntil { SmartGamingManager.autopilotState.value.isSessionActive }

        // User manually changes timeout while gaming before OS kills ZeroX Boost
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 300000)

        // Simulate genuine OS process death & recreation (in-memory state cleared, Room persists)
        SmartGamingManager.resetInMemoryStateForProcessDeathTest()
        SessionLifecycleMarker.simulateProcessRecreationForTesting()

        val newVm = GameBoostViewModel(app).also { activeViewModel = it }
        newVm.checkPendingRecoveryOnResume(app)
        waitUntil { newVm.pendingRecoveryState.value.hasUnfinishedBaseline }

        // User explicitly restores via coordinator
        newVm.restorePendingRecovery(app)
        waitUntil { !newVm.pendingRecoveryState.value.hasUnfinishedBaseline && !newVm.isRestoringSession.value }

        // Manual timeout preserved, unmodified auto-rotate restored
        assertEquals(300000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        assertNull(runBlocking { singletonDb.deviceControlDao().getSavedSystemState() })
    }

    @Test
    fun activeStandaloneAutopilot_isNotTreatedAsAbandoned() {
        setWriteSettingsAccess(true)
        setDndAccess(true)
        ShadowSettings.setCanDrawOverlays(false) // Standalone Autopilot without overlay
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        val viewModel = GameBoostViewModel(app).also { activeViewModel = it }
        viewModel.setAutopilotMasterEnabled(true)
        viewModel.startAutopilotSession(app, ProfileType.SMOOTHNESS_FOCUS)
        waitUntil { SmartGamingManager.autopilotState.value.isSessionActive }
        assertFalse(GamingOverlayService.isServiceRunning.value)

        viewModel.checkPendingRecoveryOnResume(app)
        settleAsync()
        assertFalse(viewModel.pendingRecoveryState.value.hasUnfinishedBaseline)
        assertEquals(1800000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
    }

    @Test
    fun intentionalStandaloneQuickBoostAndManualProfile_doNotTriggerFalseRecoveryWarnings() {
        setWriteSettingsAccess(true)
        setDndAccess(true)
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 180)
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        val viewModel = GameBoostViewModel(app).also { activeViewModel = it }

        // 1. Intentional standalone Quick Boost in the current process -> no false recovery warning
        QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)
        assertTrue(QuickBoostEngine.hasActiveChanges(app))
        viewModel.checkPendingRecoveryOnResume(app)
        settleAsync()
        assertFalse(viewModel.pendingRecoveryState.value.hasUnfinishedBaseline)

        // After genuine process recreation, orphaned Quick Boost DOES trigger recovery
        SessionLifecycleMarker.simulateProcessRecreationForTesting()
        viewModel.checkPendingRecoveryOnResume(app)
        waitUntil { viewModel.pendingRecoveryState.value.hasUnfinishedBaseline }

        // Restore cleans it up
        viewModel.restorePendingRecovery(app)
        waitUntil { !viewModel.pendingRecoveryState.value.hasUnfinishedBaseline && !viewModel.isRestoringSession.value }
        assertFalse(QuickBoostEngine.hasActiveChanges(app))

        // 2. Intentional manual profile application via Device Control Screen -> no false recovery warning
        viewModel.applyOptimizationProfile(app, ProfileType.BALANCED) {}
        waitUntil { runBlocking { singletonDb.deviceControlDao().getSavedSystemState() } != null }
        viewModel.checkPendingRecoveryOnResume(app)
        settleAsync()
        assertFalse(viewModel.pendingRecoveryState.value.hasUnfinishedBaseline)
    }

    @Test
    fun failedBrightnessRestoration_preservesBaselineAndClearsOnRetry() {
        setWriteSettingsAccess(true)
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 195)

        val applied = QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)
        assertTrue(applied.isBrightnessReduced)
        assertEquals(QuickBoostEngine.TARGET_BRIGHTNESS_LEVEL, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))

        // Simulate OEM rejecting the brightness restore write even though permission is granted
        QuickBoostEngine.writeBrightnessOverride = { _, _, _ -> false }
        val failedDetail = QuickBoostEngine.restoreIfActiveDetailed(app)
        assertEquals(QuickBoostRestoreStatus.FAILED_RETRYABLE, failedDetail.status)
        assertFalse(failedDetail.restoredAny)
        assertTrue(failedDetail.hasRemainingBaseline)
        assertTrue(failedDetail.failedRetryable.contains("Reduce Brightness"))
        assertTrue(QuickBoostEngine.hasActiveChanges(app))
        // Boolean helper must NOT claim success on failure
        assertFalse(QuickBoostEngine.restoreIfActive(app))

        // Clear simulated failure and retry -> restores original 195 and clears baseline
        QuickBoostEngine.writeBrightnessOverride = null
        val retryDetail = QuickBoostEngine.restoreIfActiveDetailed(app)
        assertEquals(QuickBoostRestoreStatus.RESTORED, retryDetail.status)
        assertTrue(retryDetail.restoredAny)
        assertFalse(retryDetail.hasRemainingBaseline)
        assertFalse(QuickBoostEngine.hasActiveChanges(app))
        assertEquals(195, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
    }

    @Test
    fun failedDndRestoration_preservesBaselineAndClearsOnRetry() {
        setDndAccess(true)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)

        val applied = QuickBoostEngine.applyQuickBoost(app, enableDnd = true, reduceBrightness = false)
        assertTrue(applied.isDndApplied)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)

        QuickBoostEngine.writeDndOverride = { _, _ -> false }
        val failedDetail = QuickBoostEngine.restoreIfActiveDetailed(app)
        assertEquals(QuickBoostRestoreStatus.FAILED_RETRYABLE, failedDetail.status)
        assertFalse(failedDetail.restoredAny)
        assertTrue(failedDetail.hasRemainingBaseline)
        assertTrue(failedDetail.failedRetryable.contains("Do Not Disturb"))
        assertTrue(QuickBoostEngine.hasActiveChanges(app))
        assertFalse(QuickBoostEngine.restoreIfActive(app))

        // Retry after transient failure disappears -> restores INTERRUPTION_FILTER_ALL and clears baseline
        QuickBoostEngine.writeDndOverride = null
        assertTrue(QuickBoostEngine.restoreIfActive(app))
        assertFalse(QuickBoostEngine.hasActiveChanges(app))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
    }

    @Test
    fun failedAutoRotateRestoration_preservesBaselineAndClearsOnRetry() {
        setWriteSettingsAccess(true)
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        val applied = QuickBoostEngine.applyQuickBoost(
            context = app,
            enableDnd = false,
            reduceBrightness = false,
            lockAutoRotate = true
        )
        assertTrue(applied.isAutoRotateLocked)
        assertEquals(0, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))

        QuickBoostEngine.writeAutoRotateOverride = { _, _ -> false }
        val failedDetail = QuickBoostEngine.restoreIfActiveDetailed(app)
        assertEquals(QuickBoostRestoreStatus.FAILED_RETRYABLE, failedDetail.status)
        assertFalse(failedDetail.restoredAny)
        assertTrue(failedDetail.hasRemainingBaseline)
        assertTrue(failedDetail.failedRetryable.contains("Lock Screen Rotation"))
        assertTrue(QuickBoostEngine.hasActiveChanges(app))

        // Coordinator propagation must also report restoredAny = false and failedRetryable non-empty
        val memDb = Room.inMemoryDatabaseBuilder(app, GameBoostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val coordFail = runBlocking { SessionRestorationCoordinator.restoreAllSessionSettings(app, memDb) }
            assertFalse(coordFail.restoredAny)
            assertFalse(coordFail.clearedBaseline)
            assertTrue(coordFail.failedRetryable.contains("Lock Screen Rotation"))
            assertTrue(QuickBoostEngine.hasActiveChanges(app))

            // Retry through SessionRestorationCoordinator succeeds and clears baseline
            QuickBoostEngine.writeAutoRotateOverride = null
            val coordOk = runBlocking { SessionRestorationCoordinator.restoreAllSessionSettings(app, memDb) }
            assertTrue(coordOk.restoredAny)
            assertTrue(coordOk.clearedBaseline)
            assertFalse(QuickBoostEngine.hasActiveChanges(app))
            assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        } finally {
            memDb.close()
        }
    }

    @Test
    fun restoreIfActive_accuratelyDistinguishesNoOpPermissionUnavailableAndManualUserChanges() {
        // 1. Nothing active -> NO_ACTIVE_CHANGES / false
        assertEquals(QuickBoostRestoreStatus.NO_ACTIVE_CHANGES, QuickBoostEngine.restoreIfActiveDetailed(app).status)
        assertFalse(QuickBoostEngine.restoreIfActive(app))

        // 2. Permission revoked -> PERMISSION_UNAVAILABLE / false, baseline preserved
        setWriteSettingsAccess(true)
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 210)
        QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)

        setWriteSettingsAccess(false)
        val permResult = QuickBoostEngine.restoreIfActiveDetailed(app)
        assertEquals(QuickBoostRestoreStatus.PERMISSION_UNAVAILABLE, permResult.status)
        assertFalse(permResult.restoredAny)
        assertTrue(permResult.hasRemainingBaseline)
        assertTrue(permResult.permissionUnavailable.contains("Reduce Brightness"))
        assertFalse(QuickBoostEngine.restoreIfActive(app))
        assertTrue(QuickBoostEngine.hasActiveChanges(app))

        // 3. User manually modified brightness after permission restored -> ALREADY_RESTORED_OR_USER_MODIFIED / false, manual value preserved, baseline cleared
        setWriteSettingsAccess(true)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 244)
        val skippedResult = QuickBoostEngine.restoreIfActiveDetailed(app)
        assertEquals(QuickBoostRestoreStatus.ALREADY_RESTORED_OR_USER_MODIFIED, skippedResult.status)
        assertFalse(skippedResult.restoredAny)
        assertFalse(skippedResult.hasRemainingBaseline)
        assertTrue(skippedResult.skippedUserModified.contains("Reduce Brightness"))
        assertEquals(244, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertFalse(QuickBoostEngine.hasActiveChanges(app))
    }
}
