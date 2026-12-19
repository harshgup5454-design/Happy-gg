package com.example.ui

import android.app.Application
import android.os.PowerManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.ui.screens.BenchmarkReportCard
import com.example.ui.screens.GameDetailScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.ZeroXFpsIntelligenceCard
import com.example.ui.theme.GameBoostTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FpsIntelligenceUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun sampleDeviceIq(
        glRenderer: String = "Adreno (TM) 740",
        maxHz: Float = 120f
    ): DeviceIqReport {
        val ram = RamCapability(8f, 4.5f, false, false, 256, 512, "8 GB")
        val cpu = CpuCapability("Snapdragon 8 Gen 2", "Qualcomm", listOf("arm64-v8a"), 8, true, "8 cores", peakReadableMaxMhz = 3200)
        val (fam, tier) = DeviceCapabilityProbe.classifyGpu(glRenderer, "Qualcomm")
        val gpu = GpuCapability(glRenderer, "Qualcomm", "OpenGL ES 3.2", "Vulkan 1.3 (Level 1)", true, null, glRenderer, fam, tier, true, 1, "Vulkan 1.3")
        val display = DisplayCapability(60f, listOf(60f, maxHz).distinct(), "1080 x 2400 px", "${maxHz.toInt()} Hz", maxRefreshRateHz = maxHz)
        val thermal = ThermalCapability(PowerManager.THERMAL_STATUS_NONE, "None", true, 0.2f, emptyList(), "SUPPORTED", "Thermal")
        val (capTier, conf, ev) = DeviceCapabilityProbe.classifyDevice(ram, cpu, gpu, display, thermal)
        val profile = DeviceCapabilityProfile("fp", capTier, conf, ev, ram, cpu, gpu, display, thermal, emptyList(), 1000L)
        return ZeroXDeviceIqEngine.evaluate(
            profile = profile,
            stats = DeviceStats(totalMemoryGb = 8f, availableMemoryGb = 4.5f, batteryTemperatureC = 33.0f, displayRefreshRate = maxHz, isThermalStatusSupported = true)
        )
    }

    @Test
    fun zeroXFpsIntelligenceCard_rendersFourDistinctPillarsAndCanvasIsolation() {
        val canvasRun = BenchmarkLabRunResult(
            id = "c1",
            timestamp = 5000L,
            deviceModel = "Test",
            androidVersion = "14",
            workloadType = WorkloadType.GRAPHICS_CANVAS.displayName,
            durationMs = 2000L,
            scoreOrOpsPerSec = 58.6,
            startBatteryTempC = 31f,
            peakBatteryTempC = 32f,
            startThermalStatus = "None",
            peakThermalStatus = "None",
            detailsSummary = "OK",
            wasAbortedDueToThermal = false
        )
        val legacySession = BenchmarkSessionReport(
            id = "s_leg",
            sessionLabel = "Legacy Run",
            gameTitle = "BGMI",
            packageName = "com.pubg.imobile",
            durationSeconds = 120,
            startTempC = 32.0f,
            peakTempC = 37.0f,
            avgAvailRamGb = 4.2f,
            minAvailRamGb = 3.8f,
            avgPingMs = 25,
            avgJitterMs = 4,
            displayRefreshRateHz = 120f,
            fpsMeasurementSource = "PowerManager Thermal Telemetry",
            measuredAvgFps = 55.0f,
            userReportedFps = 59.5f,
            conclusion = "Legacy run"
        )
        val report = ZeroXFpsIntelligenceEngine.evaluate(
            gameTitle = "BGMI",
            packageName = "com.pubg.imobile",
            deviceIqReport = sampleDeviceIq(),
            sessions = listOf(legacySession),
            benchmarkLabResults = listOf(canvasRun)
        )

        composeTestRule.setContent {
            GameBoostTheme {
                Box(
                    modifier = Modifier
                        .width(680.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    ZeroXFpsIntelligenceCard(
                        report = report,
                        isWideLayout = true,
                        canEditUserReportedFps = true,
                        onAddOrEditUserReportedFps = {},
                        onOpenDeviceIq = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("fps_intelligence_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_measured").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_measured_unavailable_value").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_internal_canvas_box").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_measured_legacy_note").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("fps_pillar_user_reported").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_user_reported_value").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("fps_pillar_stability").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_stability_toggle_details").performScrollTo().assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("fps_pillar_stability_toggle_details").performClick()

        composeTestRule.onNodeWithTag("fps_pillar_supported_limits").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_supported_toggle_details").performScrollTo().assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("fps_pillar_supported_toggle_details").performClick()
        composeTestRule.waitForIdle()
    }

    @Test
    fun reportsScreen_stopDialogValidatesAndRoutesManualFpsProperly() {
        var capturedAvg: Float? = -1f
        var capturedMin: Float? = -1f
        val session = BenchmarkSessionReport(
            id = "s1",
            sessionLabel = "Clean Run",
            gameTitle = "BGMI",
            packageName = "com.pubg.imobile",
            durationSeconds = 200,
            startTempC = 31.0f,
            peakTempC = 35.5f,
            avgAvailRamGb = 4.5f,
            minAvailRamGb = 4.0f,
            avgPingMs = 22,
            avgJitterMs = 3,
            fpsMeasurementSource = "None (FPS Unavailable)",
            measuredAvgFps = null,
            userReportedFps = null,
            displayRefreshRateHz = 120f,
            conclusion = "Clean run"
        )

        composeTestRule.setContent {
            GameBoostTheme {
                ReportsScreen(
                    stats = DeviceStats(deviceModel = "Test Phone", displayRefreshRate = 120f),
                    isBenchmarking = true,
                    benchmarkSeconds = 25,
                    benchmarkSessions = listOf(session),
                    deviceIqReport = sampleDeviceIq(),
                    onStartBenchmark = { _, _, _, _, _ -> },
                    onStopBenchmark = { avg, min ->
                        capturedAvg = avg
                        capturedMin = min
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        // 4-Pillar FPS Intelligence Card is visible in ReportsScreen
        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("fps_intelligence_card"))
        composeTestRule.onNodeWithTag("fps_intelligence_card").assertIsDisplayed()

        // Scroll to Stop & Save dialog trigger
        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("reports_stop_benchmark_button"))
        composeTestRule.onNodeWithTag("reports_stop_benchmark_button").performClick()
        composeTestRule.waitForIdle()

        // Invalid input (0) triggers validation error and does not stop session
        composeTestRule.onNodeWithTag("stop_dialog_user_fps_input").performTextInput("0")
        composeTestRule.onNodeWithTag("stop_dialog_save_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stop_dialog_validation_error").assertIsDisplayed()
        assertEquals(-1f, capturedAvg)

        // Valid input routes cleanly to callback
        composeTestRule.onNodeWithTag("stop_dialog_user_fps_input").performTextClearance()
        composeTestRule.onNodeWithTag("stop_dialog_user_fps_input").performTextInput("57.5")
        composeTestRule.onNodeWithTag("stop_dialog_save_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(57.5f, capturedAvg!!, 0.01f)
        assertNull(capturedMin)
    }

    @Test
    fun benchmarkReportCard_labelsUnavailableAndAmbiguousLegacySourcesHonestly() {
        val cleanReport = BenchmarkSessionReport(
            id = "clean_1",
            sessionLabel = "Clean Session",
            gameTitle = "BGMI",
            durationSeconds = 120,
            startTempC = 31.0f,
            peakTempC = 35.0f,
            avgAvailRamGb = 4.0f,
            minAvailRamGb = 3.8f,
            avgPingMs = 20,
            avgJitterMs = 3,
            fpsMeasurementSource = "None (FPS Unavailable)",
            measuredAvgFps = null,
            displayRefreshRateHz = 90f,
            conclusion = "Clean"
        )
        val legacyReport = BenchmarkSessionReport(
            id = "legacy_1",
            sessionLabel = "Legacy Session",
            gameTitle = "BGMI",
            durationSeconds = 120,
            startTempC = 32.0f,
            peakTempC = 36.5f,
            avgAvailRamGb = 4.0f,
            minAvailRamGb = 3.7f,
            avgPingMs = 24,
            avgJitterMs = 5,
            fpsMeasurementSource = "PowerManager Thermal Telemetry",
            measuredAvgFps = 55.0f,
            displayRefreshRateHz = 90f,
            conclusion = "Legacy"
        )

        composeTestRule.setContent {
            GameBoostTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    BenchmarkReportCard(report = cleanReport)
                    BenchmarkReportCard(report = legacyReport)
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Unavailable").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("55.0 FPS?").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Legacy Unverified Source").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun gameDetailScreen_rendersFourPillarIntelligenceAndUpdatesUserReportedFpsInWideAndPortrait() {
        val game = GameProfile(
            id = "g_ff",
            name = "Free Fire MAX",
            packageName = "com.dts.freefiremax",
            isInstalled = true,
            performanceMode = PerformanceMode.BALANCED
        )
        val initialSession = BenchmarkSessionReport(
            id = "ff_s1",
            sessionLabel = "Clash Squad",
            gameTitle = "Free Fire MAX",
            packageName = "com.dts.freefiremax",
            durationSeconds = 300,
            startTempC = 32.0f,
            peakTempC = 37.5f,
            avgAvailRamGb = 4.2f,
            minAvailRamGb = 3.9f,
            avgPingMs = 26,
            avgJitterMs = 4,
            displayRefreshRateHz = 90f,
            startTimeMs = 10_000L,
            endTimeMs = 11_000L,
            userReportedFps = null,
            conclusion = "Initial"
        )

        composeTestRule.setContent {
            GameBoostTheme {
                var sessions by remember { mutableStateOf(listOf(initialSession)) }
                Box(modifier = Modifier.fillMaxSize()) {
                    GameDetailScreen(
                        game = game,
                        recordedSessions = sessions,
                        noHudModeEnabled = false,
                        isHudRunning = false,
                        deviceStats = DeviceStats(totalMemoryGb = 8f, availableMemoryGb = 4.5f, displayRefreshRate = 90f),
                        deviceIqReport = sampleDeviceIq(maxHz = 90f),
                        onUpdateUserReportedFps = { id, newFps ->
                            sessions = sessions.map { if (it.id == id) it.copy(userReportedFps = newFps) else it }
                        },
                        onLaunchGame = {},
                        onToggleFavorite = {},
                        onSelectPerformanceMode = { _, _ -> },
                        onOpenHudSettings = {},
                        onRemoveFromLibrary = {},
                        onBackClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("game_detail_portrait_list")
            .performScrollToNode(hasTestTag("fps_intelligence_card"))
        composeTestRule.onNodeWithTag("fps_intelligence_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_measured").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_user_reported").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_stability").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_supported_limits").performScrollTo().assertIsDisplayed()

        // Open ManualUserFpsDialog from Pillar 2 action button and save 59.5
        composeTestRule.onNodeWithTag("game_detail_portrait_list")
            .performScrollToNode(hasTestTag("fps_pillar_user_fps_action_button"))
        composeTestRule.onNodeWithTag("fps_pillar_user_fps_action_button").performScrollTo().assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("fps_pillar_user_fps_action_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("manual_fps_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("manual_fps_input").performTextInput("59.5")
        composeTestRule.onNodeWithTag("manual_fps_save_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("fps_pillar_user_reported_value").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("59.5 FPS").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w720dp-h800dp")
    fun gameDetailScreen_wideLayoutDisplaysFourPillarIntelligenceCard() {
        val game = GameProfile(
            id = "g_genshin",
            name = "Genshin Impact",
            packageName = "com.miHoYo.GenshinImpact",
            isInstalled = true,
            performanceMode = PerformanceMode.PERFORMANCE_ASSISTANT
        )
        composeTestRule.setContent {
            GameBoostTheme {
                GameDetailScreen(
                    game = game,
                    recordedSessions = emptyList(),
                    noHudModeEnabled = false,
                    isHudRunning = false,
                    deviceStats = DeviceStats(totalMemoryGb = 8f, availableMemoryGb = 4.5f, displayRefreshRate = 120f),
                    deviceIqReport = sampleDeviceIq(maxHz = 120f),
                    onLaunchGame = {},
                    onToggleFavorite = {},
                    onSelectPerformanceMode = { _, _ -> },
                    onOpenHudSettings = {},
                    onRemoveFromLibrary = {},
                    onBackClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("game_detail_right_list")
            .performScrollToNode(hasTestTag("fps_intelligence_card"))
        composeTestRule.onNodeWithTag("fps_intelligence_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fps_pillar_supported_limits").performScrollTo().assertIsDisplayed()
    }
}
