package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.data.BenchmarkSessionReport
import com.example.data.DeviceStats
import com.example.ui.screens.PerformanceIntelligenceDashboardCard
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SessionComparisonAndChartCard
import com.example.ui.screens.evaluateSessionCompatibility
import com.example.ui.screens.resolveSessionSelection
import com.example.ui.theme.GameBoostTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PerformanceIntelligenceDashboardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testEmptyInsightStateWhenNoSessions() {
        composeTestRule.setContent {
            GameBoostTheme {
                PerformanceIntelligenceDashboardCard(
                    sessions = emptyList(),
                    primarySession = null,
                    baselineSession = null,
                    candidates = emptyList(),
                    deviceStats = DeviceStats(
                        isThermalHeadroomSupported = false,
                        isThermalStatusSupported = true
                    )
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("performance_intelligence_dashboard_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("performance_intelligence_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not enough data for insights yet").assertIsDisplayed()
        composeTestRule.onNodeWithText("AWAITING DATA").assertIsDisplayed()
        composeTestRule.onNodeWithText("Thermal Headroom API: Unsupported", substring = true).assertIsDisplayed()
    }

    @Test
    fun testImprovementDeclineStableAndUnknownInsightStates() {
        val baseline = sampleReport(
            id = "base_1",
            label = "Baseline Run",
            startBatt = 90,
            endBatt = 75, // 180%/hr
            durationSec = 300,
            peakTemp = 35.0f,
            avgPing = 30,
            avgJitter = 4,
            userFps = null
        )
        val current = sampleReport(
            id = "cur_1",
            label = "Current Run",
            startBatt = 95,
            endBatt = 90, // 60%/hr -> IMPROVEMENT
            durationSec = 300,
            peakTemp = 39.5f, // +4.5C -> DECLINE
            avgPing = 31, // +1ms -> STABLE
            avgJitter = -1, // Missing -> UNKNOWN
            userFps = null // Unavailable -> MUST NOT appear
        )
        val selection = resolveSessionSelection(listOf(current, baseline), current.id, baseline.id)

        composeTestRule.setContent {
            GameBoostTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PerformanceIntelligenceDashboardCard(
                        sessions = listOf(current, baseline),
                        primarySession = selection.primary,
                        baselineSession = selection.baseline,
                        candidates = selection.candidates,
                        deviceStats = DeviceStats(isThermalHeadroomSupported = true, thermalHeadroom = 0.72f)
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("VS BASELINE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("insight_card_battery_consumption").assertExists()
        composeTestRule.onNodeWithText("Battery Consumption Improved").assertExists()
        composeTestRule.onNodeWithText("Temperature Increased").assertExists()
        composeTestRule.onNodeWithText("Network Latency Stable").assertExists()
        composeTestRule.onNodeWithText("Jitter Data Unavailable").assertExists()
        // Provenance tags distinguish measured vs estimated vs unavailable
        assertTrue(composeTestRule.onAllNodesWithText("Estimated").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Measured").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Improved").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Declined").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Stable").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Unknown").fetchSemanticsNodes().isNotEmpty())
        // User-reported FPS must stay hidden when null
        composeTestRule.onNodeWithTag("insight_card_user_reported_fps").assertDoesNotExist()
        composeTestRule.onNodeWithText("User-reported").assertDoesNotExist()
    }

    @Test
    fun testUserReportedFpsDisplayedWithProvenanceWhenPresent() {
        val current = sampleReport(
            id = "fps_run",
            label = "Game Turbo Log",
            userFps = 59.5f
        )
        val selection = resolveSessionSelection(listOf(current), current.id, null)

        composeTestRule.setContent {
            GameBoostTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PerformanceIntelligenceDashboardCard(
                        sessions = listOf(current),
                        primarySession = selection.primary,
                        baselineSession = selection.baseline,
                        candidates = selection.candidates,
                        deviceStats = DeviceStats()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("insight_card_user_reported_fps").assertExists()
        composeTestRule.onNodeWithText("User-Reported FPS Logged").assertExists()
        composeTestRule.onNodeWithText("59.5 FPS (Reported)").assertExists()
        assertTrue(composeTestRule.onAllNodesWithText("User-reported").fetchSemanticsNodes().size >= 2)
    }

    @Test
    fun testMissingChargingAndUnsupportedMetricsHandledHonestly() {
        val chargingRun = sampleReport(
            id = "chg_1",
            label = "Plugged Run",
            startBatt = 45,
            endBatt = 68, // charging
            durationSec = 300,
            peakTemp = -1f, // missing sensor temp
            avgPing = -1, // offline
            avgJitter = -1,
            userFps = null
        )
        val selection = resolveSessionSelection(listOf(chargingRun), chargingRun.id, null)

        composeTestRule.setContent {
            GameBoostTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PerformanceIntelligenceDashboardCard(
                        sessions = listOf(chargingRun),
                        primarySession = selection.primary,
                        baselineSession = selection.baseline,
                        candidates = selection.candidates,
                        deviceStats = DeviceStats(isThermalHeadroomSupported = false)
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Charging detected during run", substring = true).assertExists()
        composeTestRule.onNodeWithText("Battery Data Unavailable").assertExists()
        composeTestRule.onNodeWithText("Temperature Data Unavailable").assertExists()
        composeTestRule.onNodeWithText("Network Offline / Unavailable").assertExists()
        composeTestRule.onNodeWithText("Thermal Headroom API unsupported on device", substring = true).assertExists()
    }

    @Test
    fun testSessionCompatibilityEvaluationRules() {
        val primary = sampleReport(id = "p1", gameTitle = "BGMI", packageName = "com.pubg.imobile", durationSec = 300)
        val sameId = primary.copy()
        val sameGame = sampleReport(id = "p2", gameTitle = "BGMI", packageName = "COM.PUBG.IMOBILE", durationSec = 420)
        val diffPkg = sampleReport(id = "p3", gameTitle = "Free Fire MAX", packageName = "com.dts.freefiremax", durationSec = 300)
        val diffTitleNoPkg = sampleReport(id = "p4", gameTitle = "COD Mobile", packageName = "", durationSec = 300)
        val zeroDuration = sampleReport(id = "p5", gameTitle = "BGMI", packageName = "com.pubg.imobile", durationSec = 0)
        val noMetrics = sampleReport(
            id = "p6",
            gameTitle = "BGMI",
            packageName = "com.pubg.imobile",
            durationSec = 180,
            startBatt = 50,
            endBatt = 70,
            peakTemp = -1f,
            avgPing = -1,
            userFps = null
        )
        val chargingWithTemp = sampleReport(
            id = "p7",
            gameTitle = "BGMI",
            packageName = "com.pubg.imobile",
            durationSec = 240,
            startBatt = 50,
            endBatt = 70,
            peakTemp = 39.2f,
            avgPing = 28
        )

        assertFalse(evaluateSessionCompatibility(primary, sameId).isCompatible)
        assertTrue(evaluateSessionCompatibility(primary, sameGame).isCompatible)
        assertFalse(evaluateSessionCompatibility(primary, diffPkg).isCompatible)
        assertFalse(evaluateSessionCompatibility(primary.copy(packageName = ""), diffTitleNoPkg).isCompatible)
        assertFalse(evaluateSessionCompatibility(primary, zeroDuration).isCompatible)
        assertFalse(evaluateSessionCompatibility(primary, noMetrics).isCompatible)
        assertTrue(evaluateSessionCompatibility(primary, chargingWithTemp).isCompatible)
    }

    @Test
    fun testComparisonSelectsCompatibleSessionAndExcludesIncompatible() {
        val s1 = sampleReport(id = "s1", label = "BGMI Latest", gameTitle = "BGMI", packageName = "com.pubg.imobile", userFps = 60f)
        val s2 = sampleReport(id = "s2", label = "Free Fire Run", gameTitle = "Free Fire MAX", packageName = "com.dts.freefiremax")
        val s3 = sampleReport(id = "s3", label = "BGMI Baseline A", gameTitle = "BGMI", packageName = "com.pubg.imobile", peakTemp = 37.5f)
        val s4 = sampleReport(id = "s4", label = "BGMI Baseline B", gameTitle = "BGMI", packageName = "com.pubg.imobile", peakTemp = 34.5f)
        val sessions = listOf(s1, s2, s3, s4)

        var lastSelectedBaseline: String? = null
        composeTestRule.setContent {
            GameBoostTheme {
                var selectedPrimaryId by remember { mutableStateOf(s1.id) }
                var selectedBaselineId by remember { mutableStateOf<String?>(null) }
                val resolved = resolveSessionSelection(sessions, selectedPrimaryId, selectedBaselineId)
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SessionComparisonAndChartCard(
                        sessions = sessions,
                        selectedPrimaryId = resolved.primary?.id,
                        selectedBaselineId = resolved.baseline?.id,
                        onSelectPrimaryId = {
                            selectedPrimaryId = it
                            selectedBaselineId = null
                        },
                        onSelectBaselineId = {
                            selectedBaselineId = it
                            lastSelectedBaseline = it
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Incompatible Free Fire session must not appear as a baseline selection chip
        composeTestRule.onNodeWithTag("compare_session_chip_s2").assertDoesNotExist()
        composeTestRule.onNodeWithTag("incompatible_sessions_notice").assertExists()
        composeTestRule.onNodeWithTag("compare_session_chip_s3").assertExists()
        composeTestRule.onNodeWithTag("compare_session_chip_s4").assertExists()

        // Selecting baseline s4 updates selection
        composeTestRule.onNodeWithTag("compare_session_chip_s4").performClick()
        composeTestRule.waitForIdle()
        assertEquals("s4", lastSelectedBaseline)
    }

    @Test
    fun testComparisonEmptyStateWhenNoCompatibleBaselineExists() {
        val bgmi = sampleReport(id = "bgmi_1", label = "BGMI Solo", gameTitle = "BGMI", packageName = "com.pubg.imobile")
        val ff = sampleReport(id = "ff_1", label = "FF Solo", gameTitle = "Free Fire MAX", packageName = "com.dts.freefiremax")

        composeTestRule.setContent {
            GameBoostTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SessionComparisonAndChartCard(
                        sessions = listOf(bgmi, ff)
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("comparison_empty_state").assertExists()
        composeTestRule.onNodeWithTag("incompatible_sessions_notice").assertExists()
    }

    @Test
    fun testSmallScreenAndLargeFontScaleReportsLayout() {
        val s1 = sampleReport(id = "r1", label = "Morning Match", userFps = 58.0f)
        val s2 = sampleReport(id = "r2", label = "Evening Match", peakTemp = 40.5f, userFps = 52.0f)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1.5f)) {
                Box(modifier = Modifier.width(320.dp)) {
                    GameBoostTheme {
                        ReportsScreen(
                            stats = DeviceStats(deviceModel = "Redmi A7", isThermalHeadroomSupported = false),
                            isBenchmarking = false,
                            benchmarkSeconds = 0,
                            benchmarkSessions = listOf(s1, s2),
                            onStartBenchmark = { _, _, _, _, _ -> },
                            onStopBenchmark = { _, _ -> }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("performance_intelligence_dashboard_card"))
        composeTestRule.onNodeWithTag("performance_intelligence_dashboard_card").assertExists()

        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("insight_card_user_reported_fps"))
        composeTestRule.onNodeWithTag("insight_card_user_reported_fps")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("reports_lazy_column")
            .performScrollToNode(hasTestTag("reports_comparison_chart_card"))
        composeTestRule.onNodeWithTag("reports_comparison_chart_card")
            .performScrollTo()
            .assertIsDisplayed()
    }

    private fun sampleReport(
        id: String,
        label: String = "Test Session",
        gameTitle: String = "Free Fire MAX",
        packageName: String = "com.dts.freefiremax",
        startBatt: Int = 90,
        endBatt: Int = 82,
        durationSec: Int = 300,
        peakTemp: Float = 36.5f,
        avgPing: Int = 28,
        avgJitter: Int = 4,
        throttled: Boolean = false,
        thermalStatus: String = "Normal",
        userFps: Float? = null
    ): BenchmarkSessionReport {
        return BenchmarkSessionReport(
            id = id,
            sessionLabel = label,
            gameTitle = gameTitle,
            packageName = packageName,
            durationSeconds = durationSec,
            startTempC = 32.0f,
            peakTempC = peakTemp,
            startBatteryLevel = startBatt,
            endBatteryLevel = endBatt,
            startThermalStatus = "Normal",
            peakThermalStatus = thermalStatus,
            avgAvailRamGb = 3.2f,
            minAvailRamGb = 2.8f,
            avgPingMs = avgPing,
            avgJitterMs = avgJitter,
            displayRefreshRateHz = 90f,
            userReportedFps = userFps,
            throttlingObserved = throttled,
            conclusion = "Stable"
        )
    }
}
