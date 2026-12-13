package com.example

import com.example.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PerformanceIntelligenceEngineTest {

    @Test
    fun testIncreasedBatteryConsumption() {
        val baseline = createReport(startBatt = 95, endBatt = 85, durationSec = 300) // 10% in 300s -> 120%/hr
        val current = createReport(startBatt = 90, endBatt = 75, durationSec = 300)  // 15% in 300s -> 180%/hr

        val insights = PerformanceIntelligenceEngine.analyzeSession(current, baseline)
        val batteryInsight = insights.first { it.metricName == "Battery Consumption" }
        assertEquals(InsightDirection.DECLINE, batteryInsight.direction)
        assertTrue(batteryInsight.title.contains("Increased"))
    }

    @Test
    fun testReducedBatteryConsumption() {
        val baseline = createReport(startBatt = 90, endBatt = 75, durationSec = 300)  // 15% in 300s -> 180%/hr
        val current = createReport(startBatt = 95, endBatt = 90, durationSec = 300)   // 5% in 300s -> 60%/hr

        val insights = PerformanceIntelligenceEngine.analyzeSession(current, baseline)
        val batteryInsight = insights.first { it.metricName == "Battery Consumption" }
        assertEquals(InsightDirection.IMPROVEMENT, batteryInsight.direction)
        assertTrue(batteryInsight.title.contains("Improved"))
    }

    @Test
    fun testTemperatureChanges() {
        val baseline = createReport(peakTemp = 35.0f)
        val current = createReport(peakTemp = 38.5f)

        val insights = PerformanceIntelligenceEngine.analyzeSession(current, baseline)
        val tempInsight = insights.first { it.metricName == "Device Temperature" }
        assertEquals(InsightDirection.DECLINE, tempInsight.direction)
        assertTrue(tempInsight.title.contains("Increased"))
    }

    @Test
    fun testThermalHeadroomUnavailableOrNormal() {
        val current = createReport(throttled = false, thermalStatus = "Normal")
        val insights = PerformanceIntelligenceEngine.analyzeSession(current, null)
        val thermalInsight = insights.first { it.metricName == "Thermal Margin" }
        assertEquals(InsightDirection.STABLE, thermalInsight.direction)
    }

    @Test
    fun testNetworkJitterInstability() {
        val baseline = createReport(avgPing = 25, avgJitter = 3)
        val current = createReport(avgPing = 28, avgJitter = 22)

        val insights = PerformanceIntelligenceEngine.analyzeSession(current, baseline)
        val jitterInsight = insights.first { it.metricName == "Network Jitter" }
        assertEquals(InsightDirection.DECLINE, jitterInsight.direction)
        assertTrue(jitterInsight.title.contains("Increased"))
    }

    @Test
    fun testStableSessions() {
        val baseline = createReport(startBatt = 90, endBatt = 85, durationSec = 300, peakTemp = 36.0f, avgPing = 30, avgJitter = 5)
        val current = createReport(startBatt = 90, endBatt = 85, durationSec = 300, peakTemp = 36.1f, avgPing = 31, avgJitter = 5)

        val insights = PerformanceIntelligenceEngine.analyzeSession(current, baseline)
        for (insight in insights) {
            if (insight.metricName != "User-Reported FPS") {
                assertEquals(InsightDirection.STABLE, insight.direction)
            }
        }
    }

    @Test
    fun testMissingMeasurements() {
        val current = createReport(startBatt = 100, endBatt = 100, durationSec = 0, peakTemp = -1f, avgPing = -1, avgJitter = -1)
        val insights = PerformanceIntelligenceEngine.analyzeSession(current, null)

        val battery = insights.first { it.metricName == "Battery Consumption" }
        assertEquals(InsightCompleteness.INSUFFICIENT_DATA, battery.completeness)

        val temp = insights.first { it.metricName == "Device Temperature" }
        assertEquals(InsightCompleteness.INSUFFICIENT_DATA, temp.completeness)

        val net = insights.first { it.metricName == "Network Latency" }
        assertEquals(InsightCompleteness.INSUFFICIENT_DATA, net.completeness)
    }

    @Test
    fun testUserReportedFpsSeparation() {
        val current = createReport(userFps = 59.5f)
        val insights = PerformanceIntelligenceEngine.analyzeSession(current, null)
        val fpsInsight = insights.first { it.metricName == "User-Reported FPS" }
        assertEquals(InsightCompleteness.COMPLETE, fpsInsight.completeness)
        assertTrue(fpsInsight.measuredValueSummary.contains("59.5"))
    }

    private fun createReport(
        startBatt: Int = 90,
        endBatt: Int = 80,
        durationSec: Int = 300,
        peakTemp: Float = 36.0f,
        avgPing: Int = 25,
        avgJitter: Int = 4,
        throttled: Boolean = false,
        thermalStatus: String = "Normal",
        userFps: Float? = null
    ): BenchmarkSessionReport {
        return BenchmarkSessionReport(
            id = "test_rep_${System.nanoTime()}",
            sessionLabel = "Test Run",
            gameTitle = "Free Fire",
            durationSeconds = durationSec,
            startTempC = 32.0f,
            peakTempC = peakTemp,
            startBatteryLevel = startBatt,
            endBatteryLevel = endBatt,
            startThermalStatus = "Normal",
            peakThermalStatus = thermalStatus,
            avgAvailRamGb = 3.5f,
            minAvailRamGb = 3.0f,
            avgPingMs = avgPing,
            avgJitterMs = avgJitter,
            displayRefreshRateHz = 90f,
            userReportedFps = userFps,
            throttlingObserved = throttled,
            conclusion = "Stable"
        )
    }
}
