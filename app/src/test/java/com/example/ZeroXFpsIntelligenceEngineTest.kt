package com.example

import android.app.Application
import android.os.Looper
import android.os.PowerManager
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
class ZeroXFpsIntelligenceEngineTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DeviceCapabilityProbe.resetAllTestOverrides(app)
        BenchmarkRepository.clearHistory()
    }

    @After
    fun tearDown() {
        DeviceCapabilityProbe.resetAllTestOverrides(app)
        BenchmarkRepository.clearHistory()
    }

    private fun buildDeviceIqReport(
        ramGb: Float = 8f,
        availRamGb: Float = 4.2f,
        isLowRamDevice: Boolean = false,
        isLowMemory: Boolean = false,
        glRenderer: String? = "Adreno (TM) 740",
        glVendor: String? = "Qualcomm",
        isGpuProbeSuccess: Boolean = true,
        maxHz: Float = 120f,
        supportedHz: List<Float> = listOf(60f, maxHz).distinct().sorted(),
        thermalStatusCode: Int = PowerManager.THERMAL_STATUS_NONE,
        batteryTempC: Float = 33.5f,
        isBatterySaverOn: Boolean = false
    ): DeviceIqReport {
        val (gpuFamily, gpuTier) = if (isGpuProbeSuccess && glRenderer != null) {
            DeviceCapabilityProbe.classifyGpu(glRenderer, glVendor)
        } else {
            GpuFamily.UNKNOWN to GpuPerformanceTier.UNKNOWN
        }
        val ram = RamCapability(ramGb, availRamGb, isLowMemory, isLowRamDevice, 256, 512, "RAM")
        val cpu = CpuCapability(
            socModel = "Snapdragon 8 Gen 2",
            socManufacturer = "Qualcomm",
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            availableProcessors = 8,
            cpuFrequencyInfoAvailable = true,
            summary = "8 cores",
            peakReadableMaxMhz = 3200
        )
        val gpu = GpuCapability(
            glRenderer = glRenderer,
            glVendor = glVendor,
            glVersion = if (isGpuProbeSuccess) "OpenGL ES 3.2" else null,
            vulkanHardwareLevel = "Vulkan 1.3 (Level 1)",
            isProbeSuccess = isGpuProbeSuccess,
            probeError = if (isGpuProbeSuccess) null else "EGL unavailable",
            summary = glRenderer ?: "Unavailable",
            gpuFamily = gpuFamily,
            gpuTier = gpuTier,
            isVulkanSupported = true,
            vulkanLevelInt = 1,
            vulkanVersionText = "Vulkan 1.3"
        )
        val display = DisplayCapability(
            currentRefreshRateHz = supportedHz.firstOrNull() ?: maxHz,
            supportedRefreshRates = supportedHz,
            resolutionPx = "1080 x 2400 px",
            summary = "${maxHz.toInt()} Hz",
            maxRefreshRateHz = maxHz
        )
        val thermal = ThermalCapability(
            currentThermalStatus = thermalStatusCode,
            currentThermalStatusLabel = ThermalMonitor.formatStatusLabel(thermalStatusCode),
            isThermalHeadroomSupported = true,
            thermalHeadroom = 0.25f,
            thermalThresholds = emptyList(),
            supportState = "SUPPORTED",
            summary = "Thermal"
        )
        val (tier, conf, evidence) = DeviceCapabilityProbe.classifyDevice(ram, cpu, gpu, display, thermal)
        val profile = DeviceCapabilityProfile(
            buildFingerprint = "test/device/1",
            tier = tier,
            confidenceScore = conf,
            classificationEvidence = evidence,
            ram = ram,
            cpu = cpu,
            gpu = gpu,
            display = display,
            thermal = thermal,
            oemGamingApps = emptyList(),
            probedAtMs = 1000L
        )
        val stats = DeviceStats(
            totalMemoryGb = ramGb,
            availableMemoryGb = availRamGb,
            isLowMemory = isLowMemory,
            isPowerSaveMode = isBatterySaverOn,
            powerManagerThermalStatusCode = thermalStatusCode,
            powerManagerThermalStatus = ThermalMonitor.formatStatusLabel(thermalStatusCode),
            isThermalStatusSupported = true,
            batteryTemperatureC = batteryTempC,
            displayRefreshRate = maxHz,
            totalStorageGb = 256f,
            availableStorageGb = 120f
        )
        val thermalSnap = ThermalSnapshot(
            thermalStatusCode = thermalStatusCode,
            thermalStatusLabel = ThermalMonitor.formatStatusLabel(thermalStatusCode),
            isEventDrivenSupported = true,
            thermalHeadroom = 0.25f,
            isThermalHeadroomSupported = true,
            thermalThresholds = emptyList(),
            batteryTemperatureC = batteryTempC,
            isBatteryTempFallback = false,
            batteryTrend = BatteryTemperatureTrend.STABLE,
            sourceDescription = "Test Thermal"
        )
        return ZeroXDeviceIqEngine.evaluate(
            profile = profile,
            stats = stats,
            thermalSnapshot = thermalSnap,
            isBatterySaverOn = isBatterySaverOn
        )
    }

    private fun sampleSession(
        id: String = "s1",
        label: String = "Ranked Match",
        gameTitle: String = "BGMI",
        packageName: String = "com.pubg.imobile",
        fpsMeasurementSource: String = "None (FPS Unavailable)",
        measuredAvgFps: Float? = null,
        measuredMinFps: Float? = null,
        userReportedFps: Float? = null,
        throttlingObserved: Boolean = false,
        endTimeMs: Long = 2000L
    ): BenchmarkSessionReport = BenchmarkSessionReport(
        id = id,
        sessionLabel = label,
        gameTitle = gameTitle,
        packageName = packageName,
        durationSeconds = 180,
        startTempC = 32.0f,
        peakTempC = 36.0f,
        avgAvailRamGb = 4.0f,
        minAvailRamGb = 3.5f,
        avgPingMs = 24,
        avgJitterMs = 4,
        displayRefreshRateHz = 120f,
        startTimeMs = 1000L,
        endTimeMs = endTimeMs,
        fpsMeasurementSource = fpsMeasurementSource,
        measuredAvgFps = measuredAvgFps,
        measuredMinFps = measuredMinFps,
        userReportedFps = userReportedFps,
        throttlingObserved = throttlingObserved,
        conclusion = "Test session"
    )

    // =========================================================================
    // A. Measured FPS Separation
    // =========================================================================

    @Test
    fun `measured pillar defaults external game FPS to unavailable and isolates internal canvas benchmark`() {
        val canvasRun = BenchmarkLabRunResult(
            id = "canvas_1",
            timestamp = 5_000L,
            deviceModel = "Pixel Test",
            androidVersion = "14",
            workloadType = WorkloadType.GRAPHICS_CANVAS.displayName,
            durationMs = 3_000L,
            scoreOrOpsPerSec = 59.4,
            startBatteryTempC = 31f,
            peakBatteryTempC = 32f,
            startThermalStatus = "None",
            peakThermalStatus = "None",
            detailsSummary = "Canvas pass",
            wasAbortedDueToThermal = false
        )
        val abortedCanvasRun = canvasRun.copy(
            id = "canvas_aborted",
            timestamp = 6_000L,
            scoreOrOpsPerSec = 10.0,
            wasAbortedDueToThermal = true
        )

        val iq = buildDeviceIqReport()
        val report = ZeroXFpsIntelligenceEngine.evaluate(
            gameTitle = "BGMI",
            deviceIqReport = iq,
            sessions = listOf(sampleSession(userReportedFps = 60f)),
            benchmarkLabResults = listOf(canvasRun, abortedCanvasRun)
        )

        val measured = report.measuredPillar
        assertEquals(FpsProvenance.UNAVAILABLE, measured.provenance)
        assertEquals(FpsAvailability.UNAVAILABLE, measured.availability)
        assertNull(measured.externalGameFpsAvg)
        assertNull(measured.externalGameFpsMin)
        assertNull(measured.externalFrameTimeMs)

        val internal = measured.internalBenchmarkFps
        assertNotNull(internal)
        assertEquals(59.4f, internal!!.canvasFps, 0.01f)
        assertTrue(internal.scopeDisclaimer.contains("internal UI canvas", ignoreCase = true))
        assertTrue(internal.scopeDisclaimer.contains("not third-party game FPS", ignoreCase = true))
    }

    @Test
    fun `measured pillar accepts genuine ADB or Perfetto source and isolates ambiguous legacy rows`() {
        val legacyPowerManager = sampleSession(
            id = "legacy_1",
            fpsMeasurementSource = "PowerManager Thermal Telemetry",
            measuredAvgFps = 58f,
            endTimeMs = 10_000L
        )
        val legacyOemOverlay = sampleSession(
            id = "legacy_2",
            fpsMeasurementSource = "OEM Overlay",
            measuredAvgFps = 59f,
            endTimeMs = 12_000L
        )

        val legacyOnlyReport = ZeroXFpsIntelligenceEngine.evaluate(
            gameTitle = "BGMI",
            deviceIqReport = buildDeviceIqReport(),
            sessions = listOf(legacyPowerManager, legacyOemOverlay)
        )
        assertEquals(FpsAvailability.UNAVAILABLE, legacyOnlyReport.measuredPillar.availability)
        assertNull(legacyOnlyReport.measuredPillar.externalGameFpsAvg)
        assertEquals(2, legacyOnlyReport.measuredPillar.ambiguousLegacySessionCount)
        assertNotNull(legacyOnlyReport.measuredPillar.ambiguousLegacyNote)
        assertTrue(ZeroXFpsIntelligenceEngine.isAmbiguousLegacyMeasuredRow(legacyPowerManager))
        assertTrue(ZeroXFpsIntelligenceEngine.isAmbiguousLegacyMeasuredRow(legacyOemOverlay))

        val genuineAdb = sampleSession(
            id = "adb_1",
            fpsMeasurementSource = "ADB gfxinfo / Perfetto",
            measuredAvgFps = 57.2f,
            measuredMinFps = 49.0f,
            endTimeMs = 15_000L
        )
        val genuineReport = ZeroXFpsIntelligenceEngine.evaluate(
            gameTitle = "BGMI",
            deviceIqReport = buildDeviceIqReport(),
            sessions = listOf(legacyPowerManager, genuineAdb)
        )
        assertEquals(FpsProvenance.MEASURED, genuineReport.measuredPillar.provenance)
        assertEquals(FpsAvailability.AVAILABLE, genuineReport.measuredPillar.availability)
        assertEquals(57.2f, genuineReport.measuredPillar.externalGameFpsAvg!!, 0.01f)
        assertEquals(49.0f, genuineReport.measuredPillar.externalGameFpsMin!!, 0.01f)
        assertEquals(1, genuineReport.measuredPillar.ambiguousLegacySessionCount)
    }

    // =========================================================================
    // B. User-Reported FPS & Telemetry Integrity (ViewModel + Room)
    // =========================================================================

    @Test
    fun `stopBenchmarkSession routes manual FPS to userReportedFps and never measuredAvgFps`() = runBlocking {
        val viewModel = GameBoostViewModel(app)
        val uniqueLabel = "Prompt3_StopRouting_${System.currentTimeMillis()}"

        viewModel.startBenchmarkSession(
            context = app,
            label = uniqueLabel,
            gameTitle = "BGMI",
            packageName = "com.pubg.imobile",
            graphicsSettings = "Smooth + Extreme",
            fpsSource = "PowerManager Telemetry",
            testNotes = "Initial test"
        )
        assertTrue(viewModel.isBenchmarking.value)

        viewModel.stopBenchmarkSession(
            context = app,
            finalObservedAvgFps = 58.5f,
            finalObservedMinFps = 45.0f
        )
        assertFalse(viewModel.isBenchmarking.value)

        val dao = GameBoostDatabase.getDatabase(app).gameSpaceDao()
        var saved = dao.getAllSessionReports().map { it.toDomain() }
            .firstOrNull { it.sessionLabel == uniqueLabel }
        val deadline = System.currentTimeMillis() + 3_000L
        while (saved == null && System.currentTimeMillis() < deadline) {
            delay(50L)
            shadowOf(Looper.getMainLooper()).idle()
            saved = dao.getAllSessionReports().map { it.toDomain() }
                .firstOrNull { it.sessionLabel == uniqueLabel }
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertNotNull("Expected saved session report", saved)
        val report = saved!!
        assertEquals(58.5f, report.userReportedFps!!, 0.01f)
        assertNull(report.measuredAvgFps)
        assertNull(report.measuredMinFps)
        assertNull(report.measuredFrameTimeMs)
        assertEquals("None (FPS Unavailable)", report.fpsMeasurementSource)
        assertTrue(report.testNotes.contains("45"))
    }

    @Test
    fun `stopBenchmarkSession ignores invalid observed FPS numbers`() = runBlocking {
        val viewModel = GameBoostViewModel(app)
        val uniqueLabel = "Prompt3_InvalidStop_${System.currentTimeMillis()}"

        viewModel.startBenchmarkSession(
            context = app,
            label = uniqueLabel,
            gameTitle = "Free Fire MAX",
            fpsSource = "None (FPS Unavailable)"
        )
        viewModel.stopBenchmarkSession(
            context = app,
            finalObservedAvgFps = 420f, // Invalid (>240)
            finalObservedMinFps = -5f   // Invalid (<1)
        )

        val dao = GameBoostDatabase.getDatabase(app).gameSpaceDao()
        var saved = dao.getAllSessionReports().map { it.toDomain() }
            .firstOrNull { it.sessionLabel == uniqueLabel }
        val deadline = System.currentTimeMillis() + 3_000L
        while (saved == null && System.currentTimeMillis() < deadline) {
            delay(50L)
            shadowOf(Looper.getMainLooper()).idle()
            saved = dao.getAllSessionReports().map { it.toDomain() }
                .firstOrNull { it.sessionLabel == uniqueLabel }
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(saved)
        assertNull(saved!!.userReportedFps)
        assertNull(saved.measuredAvgFps)
        assertFalse(saved.testNotes.contains("-5"))
    }

    @Test
    fun `userReported pillar aggregates valid entries and ignores invalid values`() {
        val sessions = listOf(
            sampleSession(id = "u1", label = "S1", userReportedFps = 58.0f, endTimeMs = 1000L),
            sampleSession(id = "u2", label = "S2", userReportedFps = 999f, endTimeMs = 2000L),
            sampleSession(id = "u3", label = "S3", userReportedFps = 60.0f, endTimeMs = 3000L),
            sampleSession(id = "u4", label = "S4", userReportedFps = null, endTimeMs = 4000L)
        )
        val pillar = ZeroXFpsIntelligenceEngine.evaluateUserReportedPillar(sessions)
        assertEquals(FpsProvenance.USER_REPORTED, pillar.provenance)
        assertEquals(FpsAvailability.AVAILABLE, pillar.availability)
        assertTrue(pillar.hasEntries)
        assertEquals(2, pillar.entriesCount)
        assertEquals("u3", pillar.latestEntry?.sessionId)
        assertEquals(59.0f, pillar.averageReportedFps!!, 0.01f)
        assertEquals(58.0f, pillar.minReportedFps!!, 0.01f)
        assertEquals(60.0f, pillar.maxReportedFps!!, 0.01f)
    }

    // =========================================================================
    // C. Estimated Stability Risk
    // =========================================================================

    @Test
    fun `low end with severe thermal throttling evaluates to HIGH_RISK without numeric FPS fabrication`() {
        val iq = buildDeviceIqReport(
            ramGb = 3.0f,
            availRamGb = 0.8f,
            isLowRamDevice = true,
            isLowMemory = true,
            glRenderer = "Mali-G52",
            glVendor = "ARM",
            maxHz = 60f,
            thermalStatusCode = PowerManager.THERMAL_STATUS_SEVERE,
            batteryTempC = 43.2f
        )
        val report = ZeroXFpsIntelligenceEngine.evaluate(
            gameTitle = "Genshin Impact",
            deviceIqReport = iq
        )
        val stability = report.stabilityPillar
        assertEquals(FpsProvenance.ESTIMATED, stability.provenance)
        assertEquals(FrameStabilityRisk.HIGH_RISK, stability.risk)
        val numericFpsRegex = Regex("\\b\\d{2,3}\\s*FPS\\b", RegexOption.IGNORE_CASE)
        assertFalse(numericFpsRegex.containsMatchIn(stability.headline))
        assertFalse(numericFpsRegex.containsMatchIn(stability.explanation))
    }

    @Test
    fun `high end device with Battery Saver and moderate thermals never yields LOW_RISK`() {
        val iq = buildDeviceIqReport(
            ramGb = 12f,
            availRamGb = 6f,
            glRenderer = "Adreno (TM) 740",
            glVendor = "Qualcomm",
            maxHz = 120f,
            thermalStatusCode = PowerManager.THERMAL_STATUS_MODERATE,
            batteryTempC = 40.5f,
            isBatterySaverOn = true
        )
        val report = ZeroXFpsIntelligenceEngine.evaluate(
            gameTitle = "BGMI",
            deviceIqReport = iq
        )
        assertTrue(
            report.stabilityPillar.risk == FrameStabilityRisk.ELEVATED_RISK ||
                report.stabilityPillar.risk == FrameStabilityRisk.HIGH_RISK
        )
        assertNotEquals(FrameStabilityRisk.LOW_RISK, report.stabilityPillar.risk)
    }

    @Test
    fun `high end device with cool thermals healthy RAM and Battery Saver off evaluates to LOW_RISK`() {
        val iq = buildDeviceIqReport(
            ramGb = 12f,
            availRamGb = 7.5f,
            glRenderer = "Adreno (TM) 740",
            glVendor = "Qualcomm",
            maxHz = 120f,
            thermalStatusCode = PowerManager.THERMAL_STATUS_NONE,
            batteryTempC = 32.0f,
            isBatterySaverOn = false
        )
        val report = ZeroXFpsIntelligenceEngine.evaluate(
            gameTitle = "BGMI",
            deviceIqReport = iq
        )
        assertEquals(FrameStabilityRisk.LOW_RISK, report.stabilityPillar.risk)
    }

    @Test
    fun `high RAM with Entry GPU on heavy game is blocked from LOW_RISK`() {
        val iq = buildDeviceIqReport(
            ramGb = 12f,
            availRamGb = 6.5f,
            glRenderer = "PowerVR Rogue GE8320",
            glVendor = "Imagination Technologies",
            maxHz = 90f,
            thermalStatusCode = PowerManager.THERMAL_STATUS_NONE,
            batteryTempC = 33.0f,
            isBatterySaverOn = false
        )
        val report = ZeroXFpsIntelligenceEngine.evaluate(
            gameTitle = "Genshin Impact",
            deviceIqReport = iq
        )
        assertEquals(GameWorkloadClass.HEAVY_3D_OPEN_WORLD, report.stabilityPillar.workloadClass)
        assertTrue(
            report.stabilityPillar.risk == FrameStabilityRisk.ELEVATED_RISK ||
                report.stabilityPillar.risk == FrameStabilityRisk.HIGH_RISK
        )
    }

    @Test
    fun `unknown GPU caps stability conservatively and missing telemetry yields INSUFFICIENT_DATA`() {
        val unknownGpuIq = buildDeviceIqReport(
            ramGb = 8f,
            glRenderer = null,
            glVendor = null,
            isGpuProbeSuccess = false,
            thermalStatusCode = PowerManager.THERMAL_STATUS_NONE,
            batteryTempC = 34.0f
        )
        val conservative = ZeroXFpsIntelligenceEngine.evaluate(
            gameTitle = "BGMI",
            deviceIqReport = unknownGpuIq
        )
        assertNotEquals(FrameStabilityRisk.LOW_RISK, conservative.stabilityPillar.risk)

        val emptyReport = ZeroXFpsIntelligenceEngine.evaluate(
            gameTitle = "BGMI",
            deviceIqReport = null,
            deviceStats = DeviceStats(
                totalMemoryGb = 0f,
                availableMemoryGb = 0f,
                batteryTemperatureC = 0f,
                powerManagerThermalStatusCode = -1,
                isThermalStatusSupported = false,
                displayRefreshRate = 0f
            )
        )
        assertEquals(FrameStabilityRisk.INSUFFICIENT_DATA, emptyReport.stabilityPillar.risk)
        assertEquals(FpsProvenance.UNAVAILABLE, emptyReport.stabilityPillar.provenance)
    }

    // =========================================================================
    // D. Game & Device-Supported FPS Limits
    // =========================================================================

    @Test
    fun `60Hz display with BGMI on mid-range GPU respects 60Hz ceiling`() {
        val iq = buildDeviceIqReport(
            ramGb = 6f,
            glRenderer = "Adreno (TM) 710",
            glVendor = "Qualcomm",
            maxHz = 60f,
            supportedHz = listOf(60f)
        )
        val limits = SupportedFpsLimitsEvaluator.evaluate(
            gameTitle = "BGMI",
            packageName = "com.pubg.imobile",
            deviceIqReport = iq,
            deviceStats = DeviceStats(displayRefreshRate = 60f)
        )
        assertEquals(GameFpsSupportStatus.KNOWN_CATALOGUED, limits.gameSupportStatus)
        assertEquals(listOf(30, 40, 60), limits.verifiedOverlapFpsOptions)
        assertEquals(60, limits.recommendedTargetFps)
    }

    @Test
    fun `90Hz display with Free Fire MAX capped at 60 FPS never promotes ungrounded 90 FPS`() {
        val iq = buildDeviceIqReport(
            ramGb = 8f,
            glRenderer = "Adreno (TM) 730",
            glVendor = "Qualcomm",
            maxHz = 90f,
            supportedHz = listOf(60f, 90f)
        )
        val limits = SupportedFpsLimitsEvaluator.evaluate(
            gameTitle = "Free Fire MAX",
            packageName = "com.dts.freefiremax",
            deviceIqReport = iq,
            deviceStats = DeviceStats(displayRefreshRate = 90f)
        )
        assertEquals(listOf(30, 60), limits.knownGameFpsOptions)
        assertEquals(listOf(30, 60), limits.verifiedOverlapFpsOptions)
        assertTrue((limits.recommendedTargetFps ?: 999) <= 60)
    }

    @Test
    fun `120Hz display with Entry GPU on Genshin recommends conservative 30 FPS`() {
        val iq = buildDeviceIqReport(
            ramGb = 4f,
            glRenderer = "Mali-G52",
            glVendor = "ARM",
            maxHz = 120f,
            supportedHz = listOf(60f, 90f, 120f)
        )
        val limits = SupportedFpsLimitsEvaluator.evaluate(
            gameTitle = "Genshin Impact",
            packageName = "com.miHoYo.GenshinImpact",
            deviceIqReport = iq,
            deviceStats = DeviceStats(displayRefreshRate = 120f)
        )
        assertEquals(30, limits.deviceSupportedCeilingFps)
        assertEquals(30, limits.recommendedTargetFps)
    }

    @Test
    fun `Battery Saver and thermal pressure temporarily lower recommended FPS target`() {
        val iq = buildDeviceIqReport(
            ramGb = 8f,
            glRenderer = "Adreno (TM) 740",
            glVendor = "Qualcomm",
            maxHz = 120f,
            supportedHz = listOf(60f, 120f),
            thermalStatusCode = PowerManager.THERMAL_STATUS_SEVERE,
            batteryTempC = 43.0f,
            isBatterySaverOn = true
        )
        val limits = SupportedFpsLimitsEvaluator.evaluate(
            gameTitle = "Call of Duty: Mobile",
            packageName = "com.activision.callofduty.shooter",
            deviceIqReport = iq,
            deviceStats = DeviceStats(
                displayRefreshRate = 120f,
                isPowerSaveMode = true,
                powerManagerThermalStatusCode = PowerManager.THERMAL_STATUS_SEVERE,
                batteryTemperatureC = 43.0f
            )
        )
        assertEquals(30, limits.recommendedTargetFps)
        assertTrue(limits.recommendedTargetSummary.contains("thermal", ignoreCase = true))
        assertTrue(limits.explicitUnknownsAndLimits.any { it.contains("Battery Saver", ignoreCase = true) })
    }

    @Test
    fun `unknown game marks options unverified instead of guessing`() {
        val iq = buildDeviceIqReport(maxHz = 120f)
        val limits = SupportedFpsLimitsEvaluator.evaluate(
            gameTitle = "Obscure Indie Quest 2099",
            packageName = "com.obscure.indie",
            deviceIqReport = iq,
            deviceStats = DeviceStats(displayRefreshRate = 120f)
        )
        assertEquals(GameFpsSupportStatus.UNVERIFIED_OR_UNKNOWN_GAME, limits.gameSupportStatus)
        assertTrue(limits.knownGameFpsOptions.isEmpty())
        assertTrue(limits.verifiedOverlapFpsOptions.isEmpty())
        assertTrue(limits.explicitUnknownsAndLimits.any { it.contains("not in ZeroX Boost", ignoreCase = true) })
    }
}
