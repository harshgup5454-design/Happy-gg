package com.example

import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Process
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.viewmodel.GameBoostViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase3IntelligenceAndQuickBoostTest {

    private lateinit var app: Application
    private lateinit var db: GameBoostDatabase

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, GameBoostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        ZeroXSmartIntelligenceEngine.clearHistoryForTesting(app)
        QuickBoostEngine.resetForTesting(app)
        setWriteSettingsAccess(false)
        setDndAccess(false)
    }

    @After
    fun tearDown() {
        runBlocking {
            DeviceControlEngine.restoreOriginalSettingsDetailed(app, db)
        }
        ZeroXSmartIntelligenceEngine.clearHistoryForTesting(app)
        QuickBoostEngine.resetForTesting(app)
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

    private fun healthyStats() = DeviceStats(
        totalMemoryGb = 8.0f,
        availableMemoryGb = 4.2f,
        memoryUsagePercent = 48,
        memoryThresholdGb = 0.5f,
        isLowMemory = false,
        batteryLevelPercent = 82,
        batteryTemperatureC = 33.4f,
        isCharging = false,
        powerSource = "Battery",
        batteryHealth = "Good",
        powerManagerThermalStatus = "Normal (No OS throttling)",
        powerManagerThermalStatusCode = 0,
        isThermalStatusSupported = true,
        isThermalHeadroomSupported = true,
        thermalHeadroom = 0.35f,
        totalStorageGb = 128.0f,
        availableStorageGb = 54.0f,
        storageUsagePercent = 58,
        displayRefreshRate = 120f,
        isPowerSaveMode = false
    )

    private fun healthyNetwork() = NetworkStats(
        isConnected = true,
        connectionType = "Wi-Fi",
        wifiBandLabel = "5 GHz",
        pingMs = 24,
        jitterMs = 3,
        packetLossPercent = 0,
        timeoutCount = 0
    )

    @Test
    fun `health score is deterministic sums factor points transparently and never guarantees FPS`() {
        val stats = healthyStats()
        val net = healthyNetwork()

        val first = ZeroXSmartIntelligenceEngine.evaluateCondition(stats = stats, netStats = net, evaluatedAtMs = 1000L)
        val second = ZeroXSmartIntelligenceEngine.evaluateCondition(stats = stats, netStats = net, evaluatedAtMs = 1000L)

        assertEquals(first.score, second.score)
        assertEquals(first.factors, second.factors)
        assertEquals(first.factors.sumOf { it.earnedPoints }, first.score)
        assertEquals(100, first.factors.sumOf { it.maxPoints })
        assertTrue(first.score in 90..100)
        assertEquals(DeviceConditionTier.OPTIMAL, first.conditionTier)
        assertTrue(first.missingSensors.isEmpty())
        assertTrue(first.scoreDisclaimer.contains("never guarantees", ignoreCase = true))
        assertTrue(first.networkAssessment.scopeNote.contains("not game-specific", ignoreCase = true))
    }

    @Test
    fun `missing sensors are tracked as unavailable without crashing or faking 100 percent`() {
        val missingStats = DeviceStats(
            totalMemoryGb = 0f,
            availableMemoryGb = 0f,
            memoryUsagePercent = 0,
            batteryLevelPercent = -1,
            batteryTemperatureC = 0f,
            isCharging = false,
            powerManagerThermalStatus = "Unavailable",
            powerManagerThermalStatusCode = -1,
            isThermalStatusSupported = false,
            totalStorageGb = 0f,
            availableStorageGb = 0f,
            storageUsagePercent = 0
        )
        val untestedNet = NetworkStats(
            isConnected = true,
            connectionType = "Wi-Fi",
            pingMs = -1
        )

        val report = ZeroXSmartIntelligenceEngine.evaluateCondition(stats = missingStats, netStats = untestedNet)

        assertTrue(report.score < 85)
        assertEquals(MeasurementKind.UNAVAILABLE, report.thermalAssessment.measurementKind)
        assertEquals(MeasurementKind.UNAVAILABLE, report.memoryAssessment.measurementKind)
        assertEquals(MeasurementKind.UNAVAILABLE, report.storageAssessment.measurementKind)
        assertEquals(MeasurementKind.UNAVAILABLE, report.networkAssessment.measurementKind)
        assertEquals(MeasurementKind.UNAVAILABLE, report.batteryDrain.measurementKind)
        assertTrue(report.missingSensors.size >= 4)
        assertTrue(report.recommendations.any { it.id == "REC_MISSING_SENSORS" })
    }

    @Test
    fun `thermal warnings and charging heat sharply penalize thermal factor and surface critical advisories`() {
        val hotStats = healthyStats().copy(
            batteryTemperatureC = 43.2f,
            isCharging = true,
            powerSource = "USB / AC",
            powerManagerThermalStatus = "Severe Thermal Load (Level 3)",
            powerManagerThermalStatusCode = 3,
            thermalHeadroom = 1.05f
        )

        val report = ZeroXSmartIntelligenceEngine.evaluateCondition(stats = hotStats, netStats = healthyNetwork())
        val thermalFactor = report.factors.first { it.id == "thermals" }

        assertEquals(ProtectionSeverity.CRITICAL, report.thermalAssessment.severity)
        assertTrue(thermalFactor.earnedPoints <= 5)
        assertTrue(thermalFactor.penaltyPoints >= 25)
        assertNotEquals(DeviceConditionTier.OPTIMAL, report.conditionTier)
        assertTrue(report.recommendations.any {
            it.category == "Thermals" && it.priority == IntelligencePriority.CRITICAL
        })
    }

    @Test
    fun `battery drain tracker computes accurate discharge rate from history pauses while charging and rejects short windows`() {
        val t0 = 1_700_000_000_000L

        // Insufficient window (< 60s)
        val shortSamples = listOf(
            BatterySample(timestampMs = t0, levelPercent = 80, isCharging = false),
            BatterySample(timestampMs = t0 + 30_000L, levelPercent = 79, isCharging = false)
        )
        val tooShort = ZeroXSmartIntelligenceEngine.estimateBatteryDrain(shortSamples, currentIsCharging = false)
        assertFalse(tooShort.hasEstimate)
        assertEquals(MeasurementKind.UNAVAILABLE, tooShort.measurementKind)

        // Pre-charge segment must be ignored; latest discharging segment is 90% -> 81% over 30m (= 18.0%/hr)
        val realisticHistory = listOf(
            BatterySample(timestampMs = t0, levelPercent = 50, isCharging = false),
            BatterySample(timestampMs = t0 + 600_000L, levelPercent = 90, isCharging = true),
            BatterySample(timestampMs = t0 + 900_000L, levelPercent = 90, isCharging = false),
            BatterySample(timestampMs = t0 + 1_800_000L, levelPercent = 86, isCharging = false),
            BatterySample(timestampMs = t0 + 2_700_000L, levelPercent = 81, isCharging = false)
        )
        val estimate = ZeroXSmartIntelligenceEngine.estimateBatteryDrain(realisticHistory, currentIsCharging = false)
        assertTrue(estimate.hasEstimate)
        assertEquals(MeasurementKind.ESTIMATED, estimate.measurementKind)
        assertEquals(9, estimate.batteryDropPercent)
        assertEquals(30, estimate.observationWindowMinutes)
        assertEquals(18.0f, estimate.drainPercentPerHour!!, 0.2f)
        assertTrue((estimate.estimatedMinutesRemaining ?: 0) in 260..280)

        // Charging pauses drain estimate
        val paused = ZeroXSmartIntelligenceEngine.estimateBatteryDrain(realisticHistory, currentIsCharging = true)
        assertFalse(paused.hasEstimate)
        assertTrue(paused.isCharging)

        // History persists via SharedPreferences helper
        realisticHistory.forEach { ZeroXSmartIntelligenceEngine.recordBatterySample(app, it) }
        val loaded = ZeroXSmartIntelligenceEngine.getRecordedBatterySamples(app)
        assertEquals(5, loaded.size)
    }

    @Test
    fun `low memory and storage pressure conditions deduct points and distinguish available RAM from freeable RAM`() {
        val constrainedStats = healthyStats().copy(
            totalMemoryGb = 4.0f,
            availableMemoryGb = 0.42f,
            memoryUsagePercent = 90,
            memoryThresholdGb = 0.35f,
            isLowMemory = true,
            totalStorageGb = 64.0f,
            availableStorageGb = 1.1f,
            storageUsagePercent = 98
        )
        val unstableNet = NetworkStats(
            isConnected = true,
            connectionType = "Wi-Fi",
            wifiBandLabel = "2.4 GHz",
            pingMs = 135,
            jitterMs = 36,
            packetLossPercent = 12,
            timeoutCount = 1
        )

        val report = ZeroXSmartIntelligenceEngine.evaluateCondition(stats = constrainedStats, netStats = unstableNet)
        val ramFactor = report.factors.first { it.id == "memory" }
        val storageFactor = report.factors.first { it.id == "storage" }
        val netFactor = report.factors.first { it.id == "network" }

        assertTrue(report.memoryAssessment.isSystemLowMemory)
        assertEquals(DeviceConditionTier.CONSTRAINED, report.memoryAssessment.pressureLevel)
        assertTrue(report.memoryAssessment.explanation.contains("not 'freeable RAM'", ignoreCase = true))
        assertTrue(ramFactor.earnedPoints <= 4)
        assertEquals(DeviceConditionTier.CONSTRAINED, report.storageAssessment.pressureLevel)
        assertTrue(storageFactor.earnedPoints <= 2)
        assertTrue(netFactor.earnedPoints <= 2)
        assertTrue(report.recommendations.any { it.id == PerformanceAdvisorEngine.RULE_HIGH_MEMORY_PRESSURE })
        assertTrue(report.recommendations.any { it.id == PerformanceAdvisorEngine.RULE_LOW_STORAGE })
        assertTrue(report.recommendations.any { it.id == "REC_WIFI_24GHZ" })
    }

    @Test
    fun `Quick Boost 2 selects supported reversible actions reports skipped reasons and explains when no useful action is available`() {
        setWriteSettingsAccess(true)
        setDndAccess(true)

        val cr = app.contentResolver
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Already optimal state: DND active, manual brightness <= 90, auto-rotate locked
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 75)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0)

        val analysis = QuickBoostEngine.analyzeConditions(app, healthyStats(), healthyNetwork())
        assertTrue(analysis.dndAlreadyActive)
        assertTrue(analysis.brightnessAlreadyOptimal)
        assertTrue(analysis.autoRotateAlreadyLocked)
        assertTrue(analysis.recommendedActionIds.isEmpty())
        assertNotNull(analysis.noUsefulActionReason)

        val nothingToApply = QuickBoostEngine.applyQuickBoost(
            context = app,
            enableDnd = true,
            reduceBrightness = true,
            lockAutoRotate = true,
            statsOverride = healthyStats(),
            netStatsOverride = healthyNetwork()
        )
        assertFalse(nothingToApply.hasActiveReversibleChanges)
        assertTrue(nothingToApply.actionResults.all { it.outcome == QuickBoostOutcome.SKIPPED })
        assertNotNull(nothingToApply.noUsefulActionReason)
        assertTrue(nothingToApply.noUsefulActionReason!!.contains("No useful action", ignoreCase = true))

        // Partial case: Auto brightness (215), auto-rotate ON (1), DND already on -> applies 2, skips DND
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 215)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        val partial = QuickBoostEngine.applyQuickBoost(
            context = app,
            enableDnd = true,
            reduceBrightness = true,
            lockAutoRotate = true,
            statsOverride = healthyStats().copy(batteryTemperatureC = 40.5f, isCharging = true),
            netStatsOverride = healthyNetwork()
        )
        assertTrue(partial.hasActiveReversibleChanges)
        assertEquals(QuickBoostOutcome.SKIPPED, partial.actionResults.first { it.id == "dnd" }.outcome)
        assertEquals(QuickBoostOutcome.APPLIED, partial.actionResults.first { it.id == "brightness" }.outcome)
        assertEquals(QuickBoostOutcome.APPLIED, partial.actionResults.first { it.id == "auto_rotate" }.outcome)
        assertTrue(partial.advisories.any { it.category == QuickBoostAdvisoryCategory.THERMAL })
        assertTrue(partial.advisories.none { it.detail.contains("kill", ignoreCase = true) && !it.detail.contains("never kills", ignoreCase = true) })

        val restored = QuickBoostEngine.restoreQuickBoost(app, statsOverride = healthyStats(), netStatsOverride = healthyNetwork())
        assertFalse(restored.hasActiveReversibleChanges)
        assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE))
        assertEquals(215, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        // Pre-existing user DND was skipped, so it stays unchanged
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
    }

    @Test
    fun `Quick Boost 2 reports permission failures clearly when permissions are denied or revoked mid-session`() {
        val noPerm = QuickBoostEngine.applyQuickBoost(
            context = app,
            enableDnd = true,
            reduceBrightness = true,
            lockAutoRotate = true,
            statsOverride = healthyStats(),
            netStatsOverride = healthyNetwork()
        )
        assertFalse(noPerm.hasAnySupportedAction)
        assertTrue(noPerm.permissionFailures.size >= 2)
        assertNotNull(noPerm.noUsefulActionReason)
        assertTrue(noPerm.actionResults.all { it.outcome == QuickBoostOutcome.UNAVAILABLE })

        // Grant -> Apply auto-rotate & brightness -> Revoke -> Restore reports failure explicitly
        setWriteSettingsAccess(true)
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 200)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)

        val applied = QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true, lockAutoRotate = true)
        assertTrue(applied.isBrightnessReduced)
        assertTrue(applied.isAutoRotateLocked)

        setWriteSettingsAccess(false)
        val failedRestore = QuickBoostEngine.restoreQuickBoost(app)
        assertTrue(failedRestore.permissionFailures.isNotEmpty())
        assertEquals(QuickBoostOutcome.UNAVAILABLE, failedRestore.actionResults.first { it.id == "brightness" }.outcome)
        assertEquals(QuickBoostOutcome.UNAVAILABLE, failedRestore.actionResults.first { it.id == "auto_rotate" }.outcome)
    }

    @Test
    fun `shared restoration baseline stays intact across Quick Boost and DeviceControlEngine profile handoffs`() = runBlocking {
        setWriteSettingsAccess(true)
        setDndAccess(true)

        val cr = app.contentResolver
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 225)
        Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)
        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 30000)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)

        // 1. User enables Quick Boost first (dims 225->90, locks auto-rotate 1->0, DND->PRIORITY)
        val qb = QuickBoostEngine.applyQuickBoost(app, enableDnd = true, reduceBrightness = true, lockAutoRotate = true)
        assertTrue(qb.hasActiveReversibleChanges)

        // 2. Then user activates Balanced Profile via DeviceControlEngine (handoff preserves 225 / 1 / ALL)
        DeviceControlEngine.applyProfileDetailed(app, ProfileType.BALANCED, db) {}
        assertFalse(QuickBoostEngine.hasActiveChanges(app))

        // 3. Restoring session returns all values to original pre-QuickBoost baseline
        val restoreResult = DeviceControlEngine.restoreOriginalSettingsDetailed(app, db)
        assertTrue(restoreResult.restoredAny)
        assertEquals(225, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(1, Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
    }

    @Test
    fun `GameBoostViewModel refreshStats populates unified deviceHealthReport`() = runBlocking {
        val viewModel = GameBoostViewModel(app)
        assertNull(viewModel.deviceHealthReport.value)

        viewModel.refreshStats(app)
        // Wait briefly for IO coroutine to emit
        var attempts = 0
        while (viewModel.deviceHealthReport.value == null && attempts < 40) {
            delay(50L)
            attempts++
        }

        val report = viewModel.deviceHealthReport.value
        assertNotNull(report)
        assertTrue(report!!.score in 0..100)
        assertEquals(report.factors.sumOf { it.earnedPoints }, report.score)
    }
}
