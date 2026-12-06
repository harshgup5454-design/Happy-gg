package com.example

import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.os.Looper
import android.os.Process
import android.provider.Settings
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.BenchmarkRepository
import com.example.data.DeviceControlEngine
import com.example.data.DeviceStats
import com.example.data.GameBoostDatabase
import com.example.data.GameProfile
import com.example.data.NetworkStats
import com.example.data.OverlayPreferences
import com.example.data.PerformanceMode
import com.example.data.ProfileType
import com.example.data.QuickBoostEngine
import com.example.data.SavedSystemStateEntity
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
class NoHudLaunchTest {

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
        com.example.data.SessionLifecycleMarker.resetForTesting(app)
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
        com.example.data.SessionLifecycleMarker.resetForTesting(app)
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

    private fun registerFakeLaunchableGame(packageName: String) {
        val shadowPm = shadowOf(app.packageManager)
        val pkgInfo = PackageInfo().apply {
            this.packageName = packageName
        }
        shadowPm.installPackage(pkgInfo)
        val component = ComponentName(packageName, "$packageName.MainActivity")
        shadowPm.addActivityIfNotPresent(component)
        val filter = IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        shadowPm.addIntentFilterForActivity(component, filter)
        shadowPm.addOrUpdateActivity(
            ActivityInfo().apply {
                this.packageName = packageName
                this.name = component.className
                this.exported = true
            }
        )
    }

    @Test
    fun noHudLaunch_startsNoOverlayNoBenchmarkNoNetworkProbesAndReleasesCaches() {
        setWriteSettingsAccess(true)
        setDndAccess(true)
        ShadowSettings.setCanDrawOverlays(false) // Overlay permission NOT required for No-HUD

        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 140)
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        val fakePkg = "com.example.testgame.nohud"
        registerFakeLaunchableGame(fakePkg)
        val gameProfile = GameProfile(
            id = "fake_1",
            name = "Test Arena",
            packageName = fakePkg,
            isInstalled = true,
            isInLibrary = true,
            performanceMode = PerformanceMode.PERFORMANCE_ASSISTANT
        )

        OverlayPreferences.update(app) { it.copy(noHudModeEnabled = true) }
        val viewModel = GameBoostViewModel(app).also { activeViewModel = it }
        shadowOf(app).clearStartedServices()
        shadowOf(app).clearNextStartedActivities()

        val launched = viewModel.startGamingSessionWithOverlay(
            context = app,
            selectedProfile = gameProfile,
            selectedGameTitle = gameProfile.name,
            profileType = ProfileType.SMOOTHNESS_FOCUS,
            allowWithoutOverlay = false,
            allowWithoutGameLaunch = false
        )

        assertTrue(launched)
        assertNull(viewModel.sessionLaunchPrompt.value)
        // 1. No overlay service started
        assertNull(shadowOf(app).nextStartedService)
        assertFalse(GamingOverlayService.isServiceRunning.value)
        // 2. No benchmark polling started
        assertFalse(viewModel.isBenchmarking.value)
        assertFalse(viewModel.isBenchmarkJobActiveForTesting())
        assertFalse(GamingOverlayService.isViewModelTelemetryActive.value)
        // 3. Automatic network probes remain disabled
        assertFalse(OverlayPreferences.config.value.livePingAlertsEnabled)
        // 4. Transient UI caches released before game launch
        assertTrue(viewModel.transientCacheReleaseCount >= 1)
        val startedActivity = shadowOf(app).nextStartedActivity
        assertNotNull(startedActivity)
        assertEquals(fakePkg, startedActivity?.component?.packageName ?: startedActivity?.`package`)

        // 5. Authorized reversible gaming settings applied; brightness kept current by default
        waitUntil { SmartGamingManager.autopilotState.value.isSessionActive }
        assertEquals(1800000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(0, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        assertEquals(140, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertTrue(
            SmartGamingManager.autopilotState.value.skippedSettings.any {
                it.contains("No-HUD mode", ignoreCase = true)
            }
        )
    }

    @Test
    fun smoothnessFocus_defaultsToKeepCurrentBrightnessAndApplies204OnlyOnExplicitOptIn() = runBlocking {
        setWriteSettingsAccess(true)
        setDndAccess(true)
        val cr = app.contentResolver
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)

        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 135)
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        val memDb = Room.inMemoryDatabaseBuilder(app, GameBoostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            // Default: Keep Current (smoothnessBrightnessOptIn == false)
            assertFalse(OverlayPreferences.config.value.smoothnessBrightnessOptIn)
            val defaultResult = DeviceControlEngine.applyProfileDetailed(
                context = app,
                profileType = ProfileType.SMOOTHNESS_FOCUS,
                database = memDb,
                onPermissionRequired = {}
            )
            assertFalse(defaultResult.brightnessApplied)
            assertTrue(defaultResult.timeoutApplied)
            assertTrue(defaultResult.autoRotateApplied)
            assertTrue(defaultResult.dndApplied)
            assertEquals(135, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
            assertEquals(
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE)
            )
            val savedDefault = memDb.deviceControlDao().getSavedSystemState()
            assertNotNull(savedDefault)
            assertEquals(-1, savedDefault?.originalBrightnessMode)
            assertEquals(-1, savedDefault?.originalBrightnessLevel)

            DeviceControlEngine.restoreOriginalSettingsDetailed(app, memDb)
            assertEquals(135, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
            assertEquals(60000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))

            // Explicit opt-in: applies 204/255 (~80% manual)
            OverlayPreferences.update(app) { it.copy(smoothnessBrightnessOptIn = true) }
            val optInResult = DeviceControlEngine.applyProfileDetailed(
                context = app,
                profileType = ProfileType.SMOOTHNESS_FOCUS,
                database = memDb,
                onPermissionRequired = {}
            )
            assertTrue(optInResult.brightnessApplied)
            assertEquals(
                DeviceControlEngine.SMOOTHNESS_OPT_IN_BRIGHTNESS_LEVEL,
                Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS)
            )
            val savedOptIn = memDb.deviceControlDao().getSavedSystemState()
            assertEquals(135, savedOptIn?.originalBrightnessLevel)

            // User-modified brightness protection still works with opt-in
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 240)
            val restoreOptIn = DeviceControlEngine.restoreOriginalSettingsDetailed(app, memDb)
            assertTrue(restoreOptIn.clearedBaseline)
            assertTrue(restoreOptIn.skippedUserModified.contains("Screen Brightness"))
            assertEquals(240, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
            assertEquals(60000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
            assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        } finally {
            memDb.close()
        }
    }

    @Test
    fun coldStartRecoveryBanner_displaysExactMessageAndRestoresPreservingManualChanges() {
        setWriteSettingsAccess(true)
        setDndAccess(true)
        val cr = app.contentResolver
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        // Apply profile directly to persist Room baseline & applied targets, simulating prior process death
        runBlocking {
            DeviceControlEngine.applyProfileDetailed(app, ProfileType.SMOOTHNESS_FOCUS, singletonDb) {}
        }
        assertFalse(SmartGamingManager.autopilotState.value.isSessionActive)

        // User manually modified timeout while ZeroX was dead
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 300000)

        val viewModel = GameBoostViewModel(app).also { activeViewModel = it }
        composeTestRule.setContent {
            GameBoostTheme {
                val recoveryState by viewModel.pendingRecoveryState.collectAsState()
                DashboardScreen(
                    stats = DeviceStats(),
                    networkStats = NetworkStats(),
                    bottleneckAnalysis = null,
                    pendingRecoveryState = recoveryState,
                    onRestorePendingRecovery = { viewModel.restorePendingRecovery(app) },
                    onRunScanClick = {},
                    onOpenChecklistClick = {}
                )
            }
        }

        // Cold-start / ON_RESUME detection shows exact banner text without auto-restoring
        viewModel.checkPendingRecoveryOnResume(app)
        waitUntil { viewModel.pendingRecoveryState.value.hasUnfinishedBaseline }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("cold_start_recovery_banner").assertIsDisplayed()
        composeTestRule
            .onNodeWithText("Previous gaming settings may still be active — Restore now.")
            .assertIsDisplayed()
        // Must NOT have auto-restored before user taps Restore
        assertEquals(0, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))

        val order = mutableListOf<String>()
        DeviceControlEngine.restoreOrderHook = { step -> order.add(step) }

        composeTestRule.onNodeWithTag("cold_start_recovery_restore_button").performClick()
        waitUntil { !viewModel.pendingRecoveryState.value.hasUnfinishedBaseline && !viewModel.isRestoringSession.value }
        composeTestRule.waitForIdle()

        assertEquals(listOf("quick_boost", "device_control", "wifi_lock"), order)
        // Manual timeout preserved, unmodified auto-rotate restored
        assertEquals(300000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
        val remaining = runBlocking { singletonDb.deviceControlDao().getSavedSystemState() }
        assertNull(remaining)
    }

    @Test
    fun coldStartRecovery_retainsBaselineOnPermissionRevokedAndSucceedsOnRetry() {
        val cr = app.contentResolver
        setWriteSettingsAccess(true)
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)
        runBlocking {
            singletonDb.deviceControlDao().saveSystemState(
                SavedSystemStateEntity(
                    id = "original_state",
                    timestamp = 1_000L,
                    originalBrightnessMode = -1,
                    originalBrightnessLevel = -1,
                    originalScreenTimeoutMs = 60000,
                    originalAutoRotate = 1,
                    originalDndFilter = -1,
                    appliedProfileName = "Smoothness Focus Profile",
                    lastAppliedTimestamp = 1_000L
                )
            )
            Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 1800000)
            Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0)
        }

        // Revoke WRITE_SETTINGS before recovery attempt
        setWriteSettingsAccess(false)

        val viewModel = GameBoostViewModel(app).also { activeViewModel = it }
        viewModel.checkPendingRecoveryOnResume(app)
        waitUntil { viewModel.pendingRecoveryState.value.hasUnfinishedBaseline }

        // First Restore attempt fails to write due to missing permission -> retains baseline & banner
        viewModel.restorePendingRecovery(app)
        waitUntil { !viewModel.isRestoringSession.value && viewModel.pendingRecoveryState.value.retryHint != null }
        assertTrue(viewModel.pendingRecoveryState.value.hasUnfinishedBaseline)
        val retained = runBlocking { singletonDb.deviceControlDao().getSavedSystemState() }
        assertNotNull(retained)
        assertEquals(60000, retained?.originalScreenTimeoutMs)

        // Re-grant WRITE_SETTINGS and retry Restore -> succeeds & clears baseline + banner
        setWriteSettingsAccess(true)
        viewModel.restorePendingRecovery(app)
        waitUntil { !viewModel.pendingRecoveryState.value.hasUnfinishedBaseline && !viewModel.isRestoringSession.value }

        val cleared = runBlocking { singletonDb.deviceControlDao().getSavedSystemState() }
        assertNull(cleared)
        assertEquals(60000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
    }

    @Test
    fun coldStartRecovery_triggersAfterProcessRecreationAndHandlesRepeatedRequestsIdempotently() {
        setWriteSettingsAccess(true)
        setDndAccess(true)
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        runBlocking {
            SmartGamingManager.startSmartGamingSession(
                context = app,
                profileType = ProfileType.SMOOTHNESS_FOCUS,
                database = singletonDb,
                isNoHudMode = true,
                onPermissionRequired = {}
            )
        }
        assertTrue(SmartGamingManager.autopilotState.value.isSessionActive)

        // While the No-HUD session is genuinely active in this process, recovery banner must NOT appear
        val liveViewModel = GameBoostViewModel(app).also { activeViewModel = it }
        liveViewModel.checkPendingRecoveryOnResume(app)
        drainMainLooper()
        Thread.sleep(60)
        drainMainLooper()
        assertFalse(liveViewModel.pendingRecoveryState.value.hasUnfinishedBaseline)

        // Simulate genuine OS process death & recreation (in-memory state reset, Room & marker survive)
        SmartGamingManager.resetInMemoryStateForProcessDeathTest()
        com.example.data.SessionLifecycleMarker.simulateProcessRecreationForTesting()

        val recreatedViewModel = GameBoostViewModel(app).also { activeViewModel = it }
        recreatedViewModel.checkPendingRecoveryOnResume(app)
        waitUntil { recreatedViewModel.pendingRecoveryState.value.hasUnfinishedBaseline }

        // Fire repeated recovery requests back-to-back (must be serialized / idempotent)
        recreatedViewModel.restorePendingRecovery(app)
        recreatedViewModel.restorePendingRecovery(app)
        waitUntil { !recreatedViewModel.pendingRecoveryState.value.hasUnfinishedBaseline && !recreatedViewModel.isRestoringSession.value }

        assertFalse(SmartGamingManager.autopilotState.value.isSessionActive)
        assertNull(runBlocking { singletonDb.deviceControlDao().getSavedSystemState() })
        assertEquals(60000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))

        // Calling again when already clean is a safe no-op
        recreatedViewModel.restorePendingRecovery(app)
        waitUntil { !recreatedViewModel.isRestoringSession.value }
        assertFalse(recreatedViewModel.pendingRecoveryState.value.hasUnfinishedBaseline)
    }
}
