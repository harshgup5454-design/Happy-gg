package com.example.overlay

import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.Process
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.BenchmarkRepository
import com.example.data.DeviceControlEngine
import com.example.data.GameBoostDatabase
import com.example.data.ProfileType
import com.example.data.QuickBoostEngine
import com.example.data.SessionRestorationCoordinator
import com.example.service.GamingOverlayService
import com.example.smartgaming.SmartGamingManager
import com.example.viewmodel.GameBoostViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HideHudVsEndSessionTest {

    private lateinit var app: Application
    private lateinit var db: GameBoostDatabase
    private var activeViewModel: GameBoostViewModel? = null

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(Looper.getMainLooper()).idle()
        db = Room.inMemoryDatabaseBuilder(app, GameBoostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DeviceControlEngine.restoreOrderHook = null
        GamingOverlayService.forceStandaloneEndSessionForTesting = false
        runBlocking {
            val sharedDb = GameBoostDatabase.getDatabase(app)
            SmartGamingManager.stopSmartGamingSession(app, sharedDb)
            SessionRestorationCoordinator.restoreAllSessionSettings(app, sharedDb)
            delay(50L)
            shadowOf(Looper.getMainLooper()).idle()
        }
        QuickBoostEngine.resetForTesting(app)
        BenchmarkRepository.clearHistory()
        setWriteSettingsAccess(true)
        setDndAccess(true)
        ShadowSettings.setCanDrawOverlays(true)

        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 190)
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 30_000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    @After
    fun tearDown() {
        activeViewModel?.pauseBenchmarkPolling()
        activeViewModel = null
        DeviceControlEngine.restoreOrderHook = null
        GamingOverlayService.forceStandaloneEndSessionForTesting = false
        runBlocking {
            shadowOf(Looper.getMainLooper()).idle()
            SmartGamingManager.stopSmartGamingSession(app, db)
            SessionRestorationCoordinator.restoreAllSessionSettings(app, GameBoostDatabase.getDatabase(app))
        }
        QuickBoostEngine.resetForTesting(app)
        BenchmarkRepository.clearHistory()
        GamingOverlayService.stopOverlay(app)
        GamingOverlayService.setViewModelTelemetryActive(false)
        ShadowSettings.setCanDrawOverlays(false)
        setWriteSettingsAccess(false)
        setDndAccess(false)
        db.close()
    }

    private fun setWriteSettingsAccess(granted: Boolean) {
        val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (granted) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_IGNORED
        shadowOf(appOps).setMode(
            AppOpsManager.OPSTR_WRITE_SETTINGS,
            Process.myUid(),
            app.packageName,
            mode
        )
        if (granted) {
            shadowOf(app).grantPermissions(android.Manifest.permission.WRITE_SETTINGS)
        }
    }

    private fun setDndAccess(granted: Boolean) {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(nm).setNotificationPolicyAccessGranted(granted)
    }

    private suspend fun waitUntil(timeoutMs: Long = 3_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            delay(30L)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun hideHudPreservesActiveSettingsQuickBoostAndRoomBaselineWhilePausingPolling() = runBlocking {
        val cr = app.contentResolver
        val sharedDb = GameBoostDatabase.getDatabase(app)
        val viewModel = GameBoostViewModel(app).also { activeViewModel = it }

        SmartGamingManager.startSmartGamingSession(
            context = app,
            profileType = ProfileType.SMOOTHNESS_FOCUS,
            database = sharedDb,
            wasAutoDetected = false,
            onPermissionRequired = {}
        )
        QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)
        viewModel.startBenchmarkSession(
            context = app,
            label = "Hide HUD Session",
            gameTitle = "Free Fire India",
            graphicsSettings = "Smooth"
        )
        waitUntil { viewModel.snapshotCountForTesting() >= 1 }

        val controller = Robolectric.buildService(GamingOverlayService::class.java).create()
        assertTrue(GamingOverlayService.isServiceRunning.value)
        assertTrue(viewModel.isBenchmarkJobActiveForTesting())
        assertTrue(GamingOverlayService.isViewModelTelemetryActive.value)
        val baselineBeforeHide = sharedDb.deviceControlDao().getSavedSystemState()
        assertNotNull(baselineBeforeHide)
        val snapshotsBeforeHide = viewModel.snapshotCountForTesting()

        // Act: Hide HUD (and simulate Android calling service.onDestroy)
        viewModel.hideHud(app)
        controller.destroy()
        shadowOf(Looper.getMainLooper()).idle()

        // Assert: overlay stopped & unnecessary benchmark polling paused
        assertFalse(GamingOverlayService.isServiceRunning.value)
        assertFalse(viewModel.isBenchmarkJobActiveForTesting())
        assertTrue(viewModel.isBenchmarkPollingPaused.value)
        assertFalse(GamingOverlayService.isViewModelTelemetryActive.value)

        // Assert: session, accumulated snapshots, Quick Boost, system settings, and Room baseline preserved
        assertTrue(viewModel.isBenchmarking.value)
        assertTrue(SmartGamingManager.autopilotState.value.isSessionActive)
        assertEquals(snapshotsBeforeHide, viewModel.snapshotCountForTesting())
        assertTrue(QuickBoostEngine.hasActiveChanges(app))
        assertEquals(
            QuickBoostEngine.TARGET_BRIGHTNESS_LEVEL,
            Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS)
        )
        assertEquals(1_800_000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(0, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        assertNotNull(sharedDb.deviceControlDao().getSavedSystemState())
    }

    @Test
    fun endSessionCancelsBenchmarkJobClearsTelemetryOwnershipSavesReportAndRestoresSettings() = runBlocking {
        val cr = app.contentResolver
        val sharedDb = GameBoostDatabase.getDatabase(app)
        val viewModel = GameBoostViewModel(app).also { activeViewModel = it }

        SmartGamingManager.startSmartGamingSession(
            context = app,
            profileType = ProfileType.SMOOTHNESS_FOCUS,
            database = sharedDb,
            wasAutoDetected = false,
            onPermissionRequired = {}
        )
        QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)
        viewModel.startBenchmarkSession(
            context = app,
            label = "End Session Check",
            gameTitle = "Free Fire India",
            graphicsSettings = "Smooth"
        )
        waitUntil { viewModel.snapshotCountForTesting() >= 1 }
        assertTrue(viewModel.isBenchmarkJobActiveForTesting())
        assertTrue(GamingOverlayService.isViewModelTelemetryActive.value)

        // Act: End Session
        viewModel.endSession(app)

        assertFalse(viewModel.isBenchmarkJobActiveForTesting())
        assertFalse(GamingOverlayService.isViewModelTelemetryActive.value)

        waitUntil {
            !viewModel.isRestoringSession.value &&
                !SmartGamingManager.autopilotState.value.isSessionActive &&
                sharedDb.gameSpaceDao().getAllSessionReports().any { it.sessionLabel == "End Session Check" }
        }

        assertFalse(viewModel.isBenchmarking.value)
        assertFalse(SmartGamingManager.autopilotState.value.isSessionActive)
        assertFalse(QuickBoostEngine.hasActiveChanges(app))
        assertFalse(DeviceControlEngine.isWifiLockHeldForTesting())
        assertEquals(190, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(30_000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        assertNull(sharedDb.deviceControlDao().getSavedSystemState())
        assertTrue(sharedDb.gameSpaceDao().getAllSessionReports().any { it.sessionLabel == "End Session Check" })
    }

    @Test
    fun restorationExecutesQuickBoostBeforeDeviceControlAndReleasesWifiLock() = runBlocking {
        val observedOrder = mutableListOf<String>()
        DeviceControlEngine.restoreOrderHook = { step ->
            synchronized(observedOrder) { observedOrder.add(step) }
        }

        DeviceControlEngine.applyProfileDetailed(app, ProfileType.SMOOTHNESS_FOCUS, db) {}
        QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)

        val result = SessionRestorationCoordinator.restoreAllSessionSettings(app, db)

        assertTrue(result.restoredAny)
        assertTrue(result.clearedBaseline)
        assertEquals(listOf("quick_boost", "device_control", "wifi_lock"), observedOrder)
        assertFalse(DeviceControlEngine.isWifiLockHeldForTesting())
        assertFalse(QuickBoostEngine.hasActiveChanges(app))
        assertEquals(190, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(30_000, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT))
        assertNull(db.deviceControlDao().getSavedSystemState())
    }

    @Test
    fun repeatedEndSessionRequestsAreIdempotentAndPreserveUserModifiedSettings() = runBlocking {
        val cr = app.contentResolver
        SmartGamingManager.startSmartGamingSession(
            context = app,
            profileType = ProfileType.SMOOTHNESS_FOCUS,
            database = db,
            wasAutoDetected = false,
            onPermissionRequired = {}
        )
        // User manually changes brightness during session -> must never be overwritten by repeated restores
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 235)

        val results = (0 until 5).map {
            async(Dispatchers.Default) {
                SessionRestorationCoordinator.endSessionStandalone(app, db)
            }
        }.awaitAll()

        // Subsequent repeated call after completion is a clean no-op
        val extra = SessionRestorationCoordinator.endSessionStandalone(app, db)
        assertFalse(extra.restoredAny)
        assertFalse(extra.clearedBaseline)

        // Exactly one restoration call actually cleared the baseline
        assertEquals(1, results.count { it.clearedBaseline })
        assertEquals(235, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(30_000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        assertFalse(SmartGamingManager.autopilotState.value.isSessionActive)
        assertNull(db.deviceControlDao().getSavedSystemState())
    }

    @Test
    fun recoverySucceedsWithoutViewModelCollectorAfterSimulatedServiceAndProcessLoss() = runBlocking {
        val cr = app.contentResolver
        val sharedDb = GameBoostDatabase.getDatabase(app)

        // Apply profile + Quick Boost while overlay service is alive
        DeviceControlEngine.applyProfileDetailed(app, ProfileType.SMOOTHNESS_FOCUS, sharedDb) {}
        QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)
        val controller = Robolectric.buildService(GamingOverlayService::class.java).create()

        // Simulate service destruction (no ViewModel collector registered) -> Room baseline survives
        controller.destroy()
        assertNotNull(sharedDb.deviceControlDao().getSavedSystemState())
        assertTrue(QuickBoostEngine.hasActiveChanges(app))
        assertEquals(
            QuickBoostEngine.TARGET_BRIGHTNESS_LEVEL,
            Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS)
        )

        // Trigger End Session directly from overlay static path with zero ViewModel subscribers
        GamingOverlayService.forceStandaloneEndSessionForTesting = true
        val standaloneJob = GamingOverlayService.requestEndSession(app)
        assertNotNull("Expected standalone fallback job when no ViewModel collector is active", standaloneJob)
        kotlinx.coroutines.withTimeout(10_000L) {
            standaloneJob!!.join()
        }

        assertFalse(QuickBoostEngine.hasActiveChanges(app))
        assertFalse(DeviceControlEngine.isWifiLockHeldForTesting())
        assertEquals(190, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(30_000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        assertNull(sharedDb.deviceControlDao().getSavedSystemState())
    }
}
