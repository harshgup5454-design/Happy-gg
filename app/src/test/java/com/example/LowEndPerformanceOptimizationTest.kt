package com.example

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.service.GamingOverlayService
import com.example.service.HudPollingMode
import com.example.ui.components.ZeroXHomeHeroSection
import com.example.ui.components.setThermalOrLowMemoryMotionSuppression
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.GameBoostTheme
import com.example.viewmodel.GameBoostViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSettings
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LowEndPerformanceOptimizationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        setThermalOrLowMemoryMotionSuppression(false)
        ShadowSettings.setCanDrawOverlays(false)
        GamingOverlayService.stopOverlay(app)
        LowEndModeManager.resetForTesting(app)
        ZeroXSelfBenchmarkEngine.resetForTesting()
        SmartAimOptimizerEngine.stopSensors()
        SmartAimOptimizerEngine.setMasterEnabled(false)
        GamingOverlayService.testWindowManagerOverride = null
        DeviceMonitor.invalidateCache(includeStorageCache = true)
        GameSpaceManager.clearIconCache()
        setActivityManagerRam(totalGb = 8.0f, availGb = 4.5f, isLowRam = false, lowMemory = false)
    }

    @After
    fun tearDown() {
        SmartAimOptimizerEngine.stopSensors()
        SmartAimOptimizerEngine.setMasterEnabled(false)
        GamingOverlayService.stopOverlay(app)
        LowEndModeManager.resetForTesting(app)
        ZeroXSelfBenchmarkEngine.resetForTesting()
        setThermalOrLowMemoryMotionSuppression(false)
        ShadowSettings.setCanDrawOverlays(false)
        GamingOverlayService.testWindowManagerOverride = null
        DeviceMonitor.invalidateCache(includeStorageCache = true)
        GameSpaceManager.clearIconCache()
        setActivityManagerRam(totalGb = 8.0f, availGb = 4.5f, isLowRam = false, lowMemory = false)
    }

    private fun setActivityManagerRam(
        totalGb: Float,
        availGb: Float,
        isLowRam: Boolean,
        lowMemory: Boolean
    ) {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val shadowAm = Shadows.shadowOf(am)
        shadowAm.setIsLowRamDevice(isLowRam)
        shadowAm.setMemoryInfo(ActivityManager.MemoryInfo().apply {
            totalMem = (totalGb * 1024f * 1024f * 1024f).toLong()
            availMem = (availGb * 1024f * 1024f * 1024f).toLong()
            threshold = 512L * 1024L * 1024L
            this.lowMemory = lowMemory
        })
    }

    private fun noOpWindowManager(): WindowManager {
        return Proxy.newProxyInstance(
            WindowManager::class.java.classLoader,
            arrayOf(WindowManager::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "addView", "updateViewLayout", "removeView", "removeViewImmediate" -> null
                else -> null
            }
        } as WindowManager
    }

    private fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }

    @Test
    fun `lowEndModeAutoActivatesFor2Gb3Gb4GbAndTrimMemoryAndSupportsOverrides`() {
        listOf(2.0f, 3.0f, 4.0f).forEach { ramGb ->
            setActivityManagerRam(totalGb = ramGb, availGb = 1.2f, isLowRam = false, lowMemory = false)
            val state = LowEndModeManager.refresh(app, capabilityProfile = null, deviceStats = null)
            assertTrue("Expected LowEndMode active for ${ramGb}GB RAM", state.isActive)
            assertTrue(state.hardwareDetectedLowEnd)
            assertTrue(state.reduceAnimations)
            assertTrue(state.suppressHeavyBackdropBitmaps)
            assertTrue(state.telemetryPollingIntervalMs >= 25_000L)
            assertEquals(SensorManager.SENSOR_DELAY_UI, state.sensorSamplingPeriodUs)
            assertTrue(state.suspendedOptionalFeatures.isNotEmpty())
            assertTrue(state.preservedCoreFeatures.isNotEmpty())
        }

        // 8 GB flagship stays in Standard profile under AUTO
        setActivityManagerRam(totalGb = 8.0f, availGb = 4.2f, isLowRam = false, lowMemory = false)
        val standard = LowEndModeManager.refresh(app, capabilityProfile = null, deviceStats = null)
        assertFalse(standard.isActive)
        assertFalse(standard.reduceAnimations)
        assertEquals(10_000L, standard.telemetryPollingIntervalMs)

        // OS memory pressure activates Low-End Mode dynamically
        val trimmed = LowEndModeManager.setTrimMemoryPressure(app, active = true, capabilityProfile = null)
        assertTrue(trimmed.isActive)
        assertTrue(trimmed.activeMemoryPressure)
        assertTrue(trimmed.trimMemoryTriggered)

        // Manual overrides behave deterministically
        val forcedOff = LowEndModeManager.setPreference(app, LowEndModePreference.FORCE_OFF, capabilityProfile = null)
        assertFalse(forcedOff.isActive)
        val forcedOn = LowEndModeManager.setPreference(app, LowEndModePreference.FORCE_ON, capabilityProfile = null)
        assertTrue(forcedOn.isActive)
    }

    @Test
    fun `adaptivePolicyEnforcesLowEndCadenceAndThermalMonitorReusesPreFetchedStats`() {
        val baselineFetchBefore = DeviceMonitor.storageFetchCountForTesting
        val preFetched = DeviceStats(
            batteryTemperatureC = 36.2f,
            powerManagerThermalStatusCode = 0,
            powerManagerThermalStatus = "Normal (None)",
            thermalHeadroom = 0.72f
        )
        val reusedSnapshot = ThermalMonitor.getThermalSnapshot(app, preFetchedStats = preFetched)
        assertTrue(ZeroXWorkloadCounters.overlayThermalReuseSkips.get() >= 1L)
        assertEquals(36.2f, reusedSnapshot.batteryTemperatureC, 0.01f)
        assertEquals(baselineFetchBefore, DeviceMonitor.storageFetchCountForTesting)

        val policy = AdaptivePolicyEngine.evaluate(
            capabilityProfile = null,
            thermalSnapshot = reusedSnapshot,
            isLowMemory = false,
            availableRamGb = 1.4,
            isSessionActive = true,
            isHudExpanded = true,
            isReducedMotionActive = true,
            lowEndModeActive = true
        )
        assertTrue(policy.telemetryPollIntervalMs >= 25_000L)
        assertFalse(policy.enableHudAnimations)
        assertTrue(policy.reduceTelemetryCadence)
    }

    @Test
    fun `smartAimOptimizerAvoidsUnneededRegistrationUsesLowEndRateAndThrottlesStationarySamples`() {
        val sm = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val gyro = ShadowSensor.newInstance(Sensor.TYPE_GYROSCOPE)
        Shadows.shadowOf(sm).addSensor(gyro)

        // When master switch is OFF, initSensors must not register an active hardware listener
        SmartAimOptimizerEngine.setMasterEnabled(false)
        SmartAimOptimizerEngine.initSensors(app)
        assertFalse(
            "Gyro listener must not register when Smart Aim master switch is off",
            SmartAimOptimizerEngine.isGyroListenerRegisteredForTesting()
        )

        // Enable Low-End Mode (3 GB RAM) and turn master switch ON -> registers SENSOR_DELAY_UI
        setActivityManagerRam(totalGb = 3.0f, availGb = 1.0f, isLowRam = false, lowMemory = false)
        LowEndModeManager.refresh(app, capabilityProfile = null)
        SmartAimOptimizerEngine.setMasterEnabled(true)
        assertTrue(SmartAimOptimizerEngine.isGyroListenerRegisteredForTesting())
        assertEquals(
            SensorManager.SENSOR_DELAY_UI,
            SmartAimOptimizerEngine.registeredSamplingPeriodForTesting()
        )

        // Burst of 100 rapid stationary/micro-jitter gyro samples within 250ms
        ZeroXWorkloadCounters.reset()
        for (i in 0 until 100) {
            SmartAimOptimizerEngine.processGyroSample(
                x = 0.002f,
                y = 0.001f,
                z = 0.002f,
                elapsedMs = 1_000L + i * 2L
            )
        }
        val received = ZeroXWorkloadCounters.gyroSensorEventsReceived.get()
        val emitted = ZeroXWorkloadCounters.gyroStateEmissions.get()
        val skipped = ZeroXWorkloadCounters.gyroThrottledSkips.get()
        assertEquals(100L, received)
        assertTrue("Expected most redundant gyro events to be skipped (skipped=$skipped)", skipped >= 95L)
        assertTrue("Expected minimal StateFlow emissions under burst (emitted=$emitted)", emitted <= 5L)

        // Lifecycle stop cleanly unregisters listener
        SmartAimOptimizerEngine.stopSensors()
        assertFalse(SmartAimOptimizerEngine.isGyroListenerRegisteredForTesting())
    }

    @Test
    fun `viewModelCoalescesDuplicateRefreshCallsBatchesDbSeedingAndCleansUpInOnCleared`() = runBlocking {
        val db = GameBoostDatabase.getDatabase(app)
        withContext(Dispatchers.IO) {
            db.clearAllTables()
        }
        ZeroXWorkloadCounters.reset()

        val repo = GameSpaceRepository(app)
        repo.initializeDefaultsIfNeeded()
        assertTrue(
            "Default seeding should execute as a single batched transaction",
            ZeroXWorkloadCounters.dbBatchedProfileTransactions.get() >= 1L
        )
        assertTrue(db.gameSpaceDao().getAllGameProfiles().size >= 4)

        val store = ViewModelStore()
        val vm = GameBoostViewModel(app)
        store.put("test_vm", vm)

        // Concurrent/burst calls within stale window coalesce instead of stacking redundant scans
        vm.refreshStatsIfStale(app, minIntervalMs = 10_000L)
        vm.refreshStatsIfStale(app, minIntervalMs = 10_000L)
        vm.refreshStatsIfStale(app, minIntervalMs = 10_000L)
        waitUntil { vm.diagnosticReport.value != null }
        assertTrue(
            "Expected coalesced refreshStats skips >= 2, was ${ZeroXWorkloadCounters.refreshStatsCoalescedSkips.get()}",
            ZeroXWorkloadCounters.refreshStatsCoalescedSkips.get() >= 2
        )

        // Clearing ViewModelStore triggers onCleared -> cleans diagnostic & icon caches
        store.clear()
        assertNull(vm.diagnosticReport.value)
        assertNull(vm.storageData.value)
        assertTrue(vm.installedApps.value.isEmpty())
        assertEquals(0, GameSpaceManager.cachedIconCount())
    }

    @Test
    fun `overlayServiceGuardsDuplicateStartDeduplicatesNotificationsAndReleasesResourcesOnDestroy`() {
        ShadowSettings.setCanDrawOverlays(true)
        GamingOverlayService.testWindowManagerOverride = noOpWindowManager()
        ZeroXWorkloadCounters.reset()

        val controller = Robolectric.buildService(GamingOverlayService::class.java).create()
        val service = controller.get()

        try {
            assertTrue(GamingOverlayService.isServiceRunning.value)
            assertEquals(HudPollingMode.SUSPENDED, service.currentPollingModeForTesting())

            // Duplicate start call must be skipped safely when already running
            val dupStart = GamingOverlayService.startOverlay(app, autoStartedBySession = false)
            assertTrue(dupStart.started)
            assertTrue(dupStart.reason.contains("already active", ignoreCase = true))

            // Changing non-assist preference (opacity) must skip rebuilding foreground notification
            val initialUpdates = ZeroXWorkloadCounters.overlayNotificationUpdates.get()
            OverlayPreferences.update(app) { it.copy(panelOpacity = 0.78f) }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(initialUpdates, ZeroXWorkloadCounters.overlayNotificationUpdates.get())
            assertTrue(ZeroXWorkloadCounters.overlayNotificationSkips.get() >= 1L)
        } finally {
            controller.destroy()
        }

        assertFalse(GamingOverlayService.isServiceRunning.value)
        assertNull(service.attachedRootForTesting())
    }

    @Test
    fun `sessionRestorationRemainsIntactUnderLowEndMode`() = runBlocking {
        setActivityManagerRam(totalGb = 3.0f, availGb = 1.0f, isLowRam = true, lowMemory = false)
        LowEndModeManager.refresh(app, capabilityProfile = null)
        assertTrue(LowEndModeManager.state.value.isActive)

        val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        Shadows.shadowOf(appOps).setMode(
            AppOpsManager.OPSTR_WRITE_SETTINGS,
            Process.myUid(),
            app.packageName,
            AppOpsManager.MODE_ALLOWED
        )
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.WRITE_SETTINGS)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        Shadows.shadowOf(nm).setNotificationPolicyAccessGranted(true)
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 180)
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 30_000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        val db = GameBoostDatabase.getDatabase(app)
        DeviceControlEngine.applyProfileDetailed(app, ProfileType.SMOOTHNESS_FOCUS, db) {}
        val result = SessionRestorationCoordinator.restoreAllSessionSettings(app, db)
        assertTrue(result.restoredAny)
        assertTrue(result.clearedBaseline)
        assertNull(db.deviceControlDao().getSavedSystemState())
    }

    @Test
    fun `selfBenchmarkEngineMeasuresRealResourceSnapshotsWithoutFabricatedClaims`() {
        setActivityManagerRam(totalGb = 3.0f, availGb = 1.2f, isLowRam = false, lowMemory = false)
        val report = ZeroXSelfBenchmarkEngine.runSelfBenchmark(app)
        assertEquals(OverheadMetricProvenance.MEASURED, report.cpuAndWallProvenance)
        assertEquals(OverheadMetricProvenance.MEASURED, report.heapProvenance)
        assertEquals(OverheadMetricProvenance.ESTIMATED, report.batteryImpactProvenance)
        assertTrue(report.benchmarkDurationMs >= 0f)
        assertTrue(report.afterSnapshot.javaHeapUsedKb > 0L)
        assertTrue(report.lowEndModeState.isActive)
        assertTrue(report.batteryImpactSummary.contains("25s"))
    }

    @Test
    fun `lowEndModeSuppressesHeavyHeroBackdropBitmapAndRendersHonestSettingsBenchmarkUi`() {
        setActivityManagerRam(totalGb = 3.0f, availGb = 1.1f, isLowRam = false, lowMemory = false)
        val lowEndState = LowEndModeManager.refresh(app, capabilityProfile = null)
        ZeroXWorkloadCounters.reset()

        composeRule.setContent {
            GameBoostTheme {
                ZeroXHomeHeroSection(
                    isSessionActive = false,
                    isQuickBoostActive = false,
                    formattedSessionTime = "00:00",
                    onQuickBoostClick = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertTrue(
            "Expected ZeroXHomeHeroSection to skip decoding heavy backdrop bitmap under Low-End Mode",
            ZeroXWorkloadCounters.lowEndBackdropBitmapsSkipped.get() >= 1L
        )
        assertTrue(lowEndState.isActive)
    }

    @Test
    fun `settingsScreenDisplaysLowEndModeControlsAndSelfBenchmarkReport`() {
        setActivityManagerRam(totalGb = 4.0f, availGb = 1.6f, isLowRam = false, lowMemory = false)
        val initialState = LowEndModeManager.refresh(app, capabilityProfile = null)
        val stateHolder = androidx.compose.runtime.mutableStateOf(initialState)
        val reportHolder = androidx.compose.runtime.mutableStateOf<SelfOverheadBenchmarkReport?>(null)

        composeRule.setContent {
            GameBoostTheme {
                SettingsScreen(
                    lowEndModeState = stateHolder.value,
                    selfBenchmarkReport = reportHolder.value,
                    onSelectLowEndPreference = { pref ->
                        stateHolder.value = LowEndModeManager.setPreference(app, pref, capabilityProfile = null)
                    },
                    onRunSelfBenchmark = {
                        reportHolder.value = ZeroXSelfBenchmarkEngine.runSelfBenchmark(app)
                    }
                )
            }
        }

        composeRule.onNodeWithTag("settings_lazy_column").performScrollToNode(hasTestTag("settings_low_end_mode_card"))
        composeRule.onNodeWithTag("settings_low_end_mode_card").assertIsDisplayed()
        composeRule.onNodeWithText("ACTIVE").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_lazy_column").performScrollToNode(hasTestTag("settings_self_benchmark_card"))
        composeRule.onNodeWithTag("settings_run_self_benchmark_button").performClick()
        composeRule.waitForIdle()
        assertNotNull(reportHolder.value)
        composeRule.onNodeWithTag("settings_lazy_column").performScrollToNode(hasTestTag("settings_self_benchmark_report"))
        composeRule.onNodeWithTag("settings_self_benchmark_report").assertIsDisplayed()
    }
}
