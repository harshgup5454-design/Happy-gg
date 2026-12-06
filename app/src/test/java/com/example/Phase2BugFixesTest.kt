package com.example

import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.Process
import android.provider.Settings
import androidx.compose.ui.geometry.Offset
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.companion.CompanionNotificationType
import com.example.companion.GamingCompanionPreferences
import com.example.companion.GamingCompanionSettings
import com.example.data.*
import com.example.service.GamingOverlayService
import com.example.smartgaming.SmartGamingManager
import com.example.ui.components.resolveLoadedNativeAdForState
import com.example.ui.screens.detectEdgesHit
import com.example.ui.screens.evaluateRotationCalibrationSwipe
import com.example.viewmodel.GameBoostViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2BugFixesTest {

    private lateinit var app: Application
    private lateinit var db: GameBoostDatabase

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, GameBoostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        QuickBoostEngine.resetForTesting(app)
        BenchmarkRepository.clearHistory()
        setWriteSettingsAccess(false)
        setDndAccess(false)
    }

    @After
    fun tearDown() {
        runBlocking {
            SmartGamingManager.stopSmartGamingSession(app, db)
            GamingCompanionPreferences.clearForTesting(app)
        }
        QuickBoostEngine.resetForTesting(app)
        com.example.data.BenchmarkRepository.clearHistory()
        GamingOverlayService.stopOverlay(app)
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

    @Test
    fun `fix 1 - advisor_recommendations uses deterministic rule IDs and prunes legacy duplicates`() = runBlocking {
        val dao = db.gameSpaceDao()
        // Seed legacy timestamped duplicates
        dao.insertAdvisorRecommendation(
            AdvisorRecommendationEntity(
                id = "rec_${PerformanceAdvisorEngine.RULE_HIGH_BATTERY_TEMP}_1000",
                ruleId = PerformanceAdvisorEngine.RULE_HIGH_BATTERY_TEMP,
                title = "Old 1",
                measuredFact = "41.5°C",
                possibleCausesAndOutcomes = "Warm",
                suggestedAction = "Cool",
                severity = "WARNING",
                timestamp = 1000L,
                isDismissed = false
            )
        )
        dao.insertAdvisorRecommendation(
            AdvisorRecommendationEntity(
                id = "rec_${PerformanceAdvisorEngine.RULE_HIGH_BATTERY_TEMP}_2000",
                ruleId = PerformanceAdvisorEngine.RULE_HIGH_BATTERY_TEMP,
                title = "Old 2",
                measuredFact = "41.8°C",
                possibleCausesAndOutcomes = "Warm",
                suggestedAction = "Cool",
                severity = "WARNING",
                timestamp = 2000L,
                isDismissed = false
            )
        )

        val hotStats = DeviceStats(batteryTemperatureC = 42.0f, isCharging = false)
        val netStats = NetworkStats(isConnected = true)

        repeat(5) {
            val recs = PerformanceAdvisorEngine.evaluateAllRules(hotStats, netStats, fpsAvailable = false)
            recs.forEach { rec ->
                dao.deleteDuplicateRecommendationsForRule(rec.ruleId, rec.id)
                dao.insertAdvisorRecommendation(rec.toEntity())
            }
        }

        val stored = dao.getAllAdvisorRecommendations()
        val distinctRules = stored.map { it.ruleId }.distinct()
        assertEquals(distinctRules.size, stored.size)
        assertTrue(stored.any { it.id == "rec_${PerformanceAdvisorEngine.RULE_HIGH_BATTERY_TEMP}" })
        assertEquals(1, stored.count { it.ruleId == PerformanceAdvisorEngine.RULE_HIGH_BATTERY_TEMP })
    }

    @Test
    fun `fix 2 - short gaming and benchmark sessions are saved cleanly instead of discarded`() = runBlocking<Unit> {
        val viewModel = GameBoostViewModel(app)
        viewModel.startBenchmarkSession(
            context = app,
            label = "Short Burst Test",
            gameTitle = "Free Fire MAX",
            graphicsSettings = "Smooth",
            fpsSource = "PowerManager Telemetry",
            testNotes = "Immediate stop check"
        )
        assertTrue(viewModel.isBenchmarking.value)

        // Stop immediately before the periodic 3s-15s cadence delay fires
        viewModel.stopBenchmarkSession(app, finalObservedAvgFps = null, finalObservedMinFps = null)
        assertFalse(viewModel.isBenchmarking.value)

        // Let viewModelScope coroutines (IO telemetry read + Room insert) complete across main-looper hops
        val dao = GameBoostDatabase.getDatabase(app).gameSpaceDao()
        var savedReports = dao.getAllSessionReports()
        val deadlineMs = System.currentTimeMillis() + 2_500L
        while (
            savedReports.none { it.sessionLabel == "Short Burst Test" && it.gameTitle == "Free Fire MAX" } &&
            System.currentTimeMillis() < deadlineMs
        ) {
            delay(50L)
            shadowOf(Looper.getMainLooper()).idle()
            savedReports = dao.getAllSessionReports()
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(
            "Expected short session to be saved instead of discarded",
            savedReports.any { it.sessionLabel == "Short Burst Test" && it.gameTitle == "Free Fire MAX" }
        )
        val report = savedReports.first { it.sessionLabel == "Short Burst Test" }.toDomain()
        assertTrue(report.durationSeconds >= 1)
        assertTrue(report.snapshots.isNotEmpty())
    }

    @Test
    fun `fix 3 - Quick Boost and Autopilot baseline handoff preserves pre-session user settings`() = runBlocking<Unit> {
        setWriteSettingsAccess(true)
        setDndAccess(true)
        val cr = app.contentResolver
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // True pre-gaming baseline
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 215)
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 120000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)

        // Order A: Quick Boost runs first (dims to 90, DND to PRIORITY), then Autopilot applies SMOOTHNESS_FOCUS (204, ALARMS)
        val qb = QuickBoostEngine.applyQuickBoost(app, enableDnd = true, reduceBrightness = true)
        assertTrue(qb.hasActiveReversibleChanges)
        assertEquals(QuickBoostEngine.TARGET_BRIGHTNESS_LEVEL, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))

        DeviceControlEngine.applyProfile(app, ProfileType.SMOOTHNESS_FOCUS, db) {}
        assertFalse(QuickBoostEngine.hasActiveChanges(app))
        val savedBaseline = db.deviceControlDao().getSavedSystemState()
        assertNotNull(savedBaseline)
        // Must have inherited 215/Auto/ALL instead of capturing Quick Boost's 90/Manual/PRIORITY
        assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC, savedBaseline?.originalBrightnessMode)
        assertEquals(215, savedBaseline?.originalBrightnessLevel)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, savedBaseline?.originalDndFilter)

        // Restore must bring back original 215 / Auto / ALL
        val restoreA = DeviceControlEngine.restoreOriginalSettingsDetailed(app, db)
        assertTrue(restoreA.clearedBaseline)
        assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE))
        assertEquals(215, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)

        // Order B: Autopilot applies SMOOTHNESS_FOCUS (204), Quick Boost dims mid-session (90),
        // then DeviceControlEngine restores directly without losing original 215
        DeviceControlEngine.applyProfile(app, ProfileType.SMOOTHNESS_FOCUS, db) {}
        QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)
        assertEquals(QuickBoostEngine.TARGET_BRIGHTNESS_LEVEL, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))

        val restoreB = DeviceControlEngine.restoreOriginalSettingsDetailed(app, db)
        assertTrue(restoreB.clearedBaseline)
        assertEquals(215, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE))
        assertFalse(QuickBoostEngine.hasActiveChanges(app))
    }

    @Test
    fun `fix 4 and 6 - live profile switch applies DeviceControlEngine and never fabricates unauthorized success`() = runBlocking<Unit> {
        // Without permissions, SmartGamingManager must NOT emit fake "applied" strings
        setWriteSettingsAccess(false)
        setDndAccess(false)
        val unauthorizedOk = SmartGamingManager.startSmartGamingSession(app, ProfileType.SMOOTHNESS_FOCUS, db) {}
        assertFalse(unauthorizedOk)
        val unauthorizedState = SmartGamingManager.autopilotState.value
        assertFalse(unauthorizedState.appliedSettings.any { it.contains("Display brightness", ignoreCase = true) })
        assertFalse(unauthorizedState.appliedSettings.any { it.contains("Do Not Disturb policy applied", ignoreCase = true) })
        assertTrue(unauthorizedState.missingPermissions.isNotEmpty())
        SmartGamingManager.stopSmartGamingSession(app, db)

        // With permissions, switching profile from overlay/sidebar applies real DeviceControlEngine settings & keeps baseline
        setWriteSettingsAccess(true)
        setDndAccess(true)
        val cr = app.contentResolver
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 190)
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 60000)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)

        SmartGamingManager.startSmartGamingSession(app, ProfileType.BALANCED, db) {}
        assertEquals(120000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))

        val switchRes = SmartGamingManager.switchActiveProfile(app, ProfileType.SMOOTHNESS_FOCUS, db)
        assertFalse(switchRes.brightnessApplied) // Keep Current default (80% lock is explicit opt-in)
        assertEquals(190, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertTrue(switchRes.timeoutApplied)
        assertTrue(switchRes.autoRotateApplied)
        assertTrue(switchRes.dndApplied)
        assertEquals(1800000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(0, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALARMS, nm.currentInterruptionFilter)

        // Explicit opt-in enables 204/255 brightness lock on SMOOTHNESS_FOCUS
        OverlayPreferences.update(app) { it.copy(smoothnessBrightnessOptIn = true) }
        try {
            val optInSwitch = SmartGamingManager.switchActiveProfile(app, ProfileType.SMOOTHNESS_FOCUS, db)
            assertTrue(optInSwitch.brightnessApplied)
            assertEquals(204, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        } finally {
            OverlayPreferences.resetForTesting(app)
        }

        // Baseline must still reflect pre-session 60000ms and Auto-Rotate=1
        SmartGamingManager.stopSmartGamingSession(app, db)
        assertEquals(60000, Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT))
        assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
    }

    @Test
    fun `fix 5 - normal MainActivity resume clears Gaming Companion awaitingInteractionAck`() = runBlocking<Unit> {
        GamingCompanionPreferences.updateSettings(app) {
            GamingCompanionSettings.optInDefaults()
        }
        GamingCompanionPreferences.recordDelivery(
            context = app,
            type = CompanionNotificationType.SMART_REMINDER,
            dateKey = "2026-11-28",
            timestampMs = 1_764_350_000_000L
        )
        val beforeResume = GamingCompanionPreferences.getSettings(app)
        assertTrue(beforeResume.awaitingInteractionAck)

        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        var afterResume = GamingCompanionPreferences.getSettings(app)
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idle()
            afterResume = GamingCompanionPreferences.getSettings(app)
            if (!afterResume.awaitingInteractionAck && afterResume.ignoredStreakCount == 0) {
                return@repeat
            }
            delay(50L)
        }
        assertFalse(
            "Opening the app normally must acknowledge companion notifications so active users are not auto-paused",
            afterResume.awaitingInteractionAck
        )
        assertEquals(0, afterResume.ignoredStreakCount)
        controller.pause().stop().destroy()
        Unit
    }

    @Test
    fun `fix 8 - disposed native ad rejects late callbacks and destroys incoming NativeAd`() {
        val destroyedIds = mutableListOf<String>()
        val fakeCurrent = "ad_current"
        val fakeIncoming = "ad_incoming"
        val disposedFlag = AtomicBoolean(true)

        val result = resolveLoadedNativeAdForState(
            isDisposed = disposedFlag,
            currentAd = fakeCurrent,
            incomingAd = fakeIncoming,
            destroyAd = { destroyedIds.add(it) }
        )
        assertNull(result)
        assertEquals(listOf("ad_incoming"), destroyedIds)

        // Active (non-disposed) state swaps out previous ad cleanly
        destroyedIds.clear()
        val activeFlag = AtomicBoolean(false)
        val accepted = resolveLoadedNativeAdForState(
            isDisposed = activeFlag,
            currentAd = fakeCurrent,
            incomingAd = fakeIncoming,
            destroyAd = { destroyedIds.add(it) }
        )
        assertSame(fakeIncoming, accepted)
        assertEquals(listOf("ad_current"), destroyedIds)
    }

    @Test
    fun `fix 9 - rotation calibration and touch edge threshold scale consistently across DPI densities`() {
        // Equivalent physical swipe: 120 dp in 500ms (= 240 dp/s -> Balanced Rotation)
        val mdpiAttempt = evaluateRotationCalibrationSwipe(
            distancePx = 120f * 1.0f,
            netDxPx = 115f * 1.0f,
            durationMs = 500L,
            density = 1.0f,
            timestamp = 1L
        )
        val xxhdpiAttempt = evaluateRotationCalibrationSwipe(
            distancePx = 120f * 3.0f,
            netDxPx = 115f * 3.0f,
            durationMs = 500L,
            density = 3.0f,
            timestamp = 2L
        )
        assertNotNull(mdpiAttempt)
        assertNotNull(xxhdpiAttempt)
        assertEquals(mdpiAttempt!!.recommendedStyle, xxhdpiAttempt!!.recommendedStyle)
        assertEquals(mdpiAttempt.recommendedGeneralSensitivity, xxhdpiAttempt.recommendedGeneralSensitivity)
        assertEquals("Balanced Rotation", xxhdpiAttempt.recommendedStyle)

        // Sub-10dp jitter rejected on both 1.0f and 3.0f densities (25px on 3.0f is only 8.3dp!)
        assertNull(evaluateRotationCalibrationSwipe(8f, 8f, 100L, density = 1.0f))
        assertNull(evaluateRotationCalibrationSwipe(25f, 25f, 100L, density = 3.0f))

        // TouchTestCanvas edge threshold uses 24.dp.toPx() (= 72px on 3x density, instead of old 36px cutoff)
        val edgePx3x = 24f * 3.0f
        val hitsAt50px = detectEdgesHit(
            position = Offset(50f, 300f),
            canvasWidth = 900f,
            canvasHeight = 780f,
            edgeThresholdPx = edgePx3x
        )
        assertTrue(hitsAt50px.contains("left"))
    }

    @Test
    fun `fix 10 - MemoryBenchmark runs cleanly with bounded chunks and accurate throughput without System gc`() = runBlocking<Unit> {
        val result = BenchmarkLabEngine.runMemoryBenchmark(
            context = app,
            onProgress = {},
            onTelemetryUpdate = { _, _ -> }
        )
        assertFalse(result.wasAbortedDueToThermal)
        assertTrue(result.scoreOrOpsPerSec > 0.0)
        assertTrue(result.detailsSummary.contains("MB/s"))
    }
}
