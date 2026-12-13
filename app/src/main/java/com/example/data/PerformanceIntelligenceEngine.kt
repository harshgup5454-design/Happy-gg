package com.example.data

import java.util.Locale

enum class InsightDirection {
    IMPROVEMENT,
    DECLINE,
    STABLE,
    UNKNOWN
}

enum class InsightCompleteness {
    COMPLETE,
    PARTIAL,
    INSUFFICIENT_DATA
}

data class PerformanceInsight(
    val metricName: String,
    val title: String,
    val explanation: String,
    val direction: InsightDirection,
    val completeness: InsightCompleteness,
    val measuredValueSummary: String,
    val baselineValueSummary: String? = null
)

object PerformanceIntelligenceEngine {

    /**
     * Evaluates a current session report against an optional baseline session report
     * and produces structured, rule-based performance insights.
     */
    fun analyzeSession(
        current: BenchmarkSessionReport,
        baseline: BenchmarkSessionReport? = null
    ): List<PerformanceInsight> {
        val insights = mutableListOf<PerformanceInsight>()

        // 1. Battery Consumption Analysis
        insights.add(evaluateBatteryInsight(current, baseline))

        // 2. Temperature Analysis
        insights.add(evaluateTemperatureInsight(current, baseline))

        // 3. Network Latency Analysis
        insights.add(evaluateNetworkLatencyInsight(current, baseline))

        // 4. Network Jitter Analysis
        insights.add(evaluateNetworkJitterInsight(current, baseline))

        // 5. Thermal Status & Throttling Analysis
        insights.add(evaluateThermalInsight(current, baseline))

        // 6. User-Reported FPS Analysis (Strictly separated from hardware telemetry)
        insights.add(evaluateUserReportedFpsInsight(current, baseline))

        return insights
    }

    private fun evaluateBatteryInsight(
        current: BenchmarkSessionReport,
        baseline: BenchmarkSessionReport?
    ): PerformanceInsight {
        val curDrain = current.startBatteryLevel - current.endBatteryLevel
        val curDuration = current.durationSeconds

        if (curDuration <= 0 || current.startBatteryLevel <= 0 || current.endBatteryLevel <= 0 || curDrain < 0) {
            return PerformanceInsight(
                metricName = "Battery Consumption",
                title = "Battery Data Unavailable",
                explanation = "Session duration or battery level measurements were incomplete or device was charging.",
                direction = InsightDirection.UNKNOWN,
                completeness = InsightCompleteness.INSUFFICIENT_DATA,
                measuredValueSummary = "${current.startBatteryLevel}% → ${current.endBatteryLevel}% (${curDuration}s)"
            )
        }

        val curDrainPerHour = (curDrain.toFloat() / curDuration.toFloat()) * 3600f
        val curSummary = String.format(Locale.US, "%d%% drain (%.1f%%/hr)", curDrain, curDrainPerHour)

        if (baseline == null) {
            return PerformanceInsight(
                metricName = "Battery Consumption",
                title = "Battery Drain Recorded",
                explanation = "Consumed $curDrain% battery over ${curDuration / 60}m (${String.format(Locale.US, "%.1f", curDrainPerHour)}%/hr normalized).",
                direction = InsightDirection.STABLE,
                completeness = InsightCompleteness.COMPLETE,
                measuredValueSummary = curSummary
            )
        }

        val baseDrain = baseline.startBatteryLevel - baseline.endBatteryLevel
        val baseDuration = baseline.durationSeconds
        if (baseDuration <= 0 || baseline.startBatteryLevel <= 0 || baseline.endBatteryLevel <= 0 || baseDrain < 0) {
            return PerformanceInsight(
                metricName = "Battery Consumption",
                title = "Battery Drain Recorded",
                explanation = "Baseline session lacked valid battery discharge metrics. Current drain: $curSummary.",
                direction = InsightDirection.STABLE,
                completeness = InsightCompleteness.PARTIAL,
                measuredValueSummary = curSummary,
                baselineValueSummary = "Invalid / Incomplete baseline"
            )
        }

        val baseDrainPerHour = (baseDrain.toFloat() / baseDuration.toFloat()) * 3600f
        val baseSummary = String.format(Locale.US, "%d%% drain (%.1f%%/hr)", baseDrain, baseDrainPerHour)
        val delta = curDrainPerHour - baseDrainPerHour

        val (title, explanation, direction) = when {
            delta > 1.2f -> Triple(
                "Battery Consumption Increased",
                "Drain rate increased by ${String.format(Locale.US, "%.1f", delta)}%/hr compared to baseline session.",
                InsightDirection.DECLINE
            )
            delta < -1.2f -> Triple(
                "Battery Consumption Improved",
                "Drain rate decreased by ${String.format(Locale.US, "%.1f", -delta)}%/hr compared to baseline session.",
                InsightDirection.IMPROVEMENT
            )
            else -> Triple(
                "Battery Consumption Stable",
                "Battery discharge rate remained stable compared to baseline session.",
                InsightDirection.STABLE
            )
        }

        return PerformanceInsight(
            metricName = "Battery Consumption",
            title = title,
            explanation = explanation,
            direction = direction,
            completeness = InsightCompleteness.COMPLETE,
            measuredValueSummary = curSummary,
            baselineValueSummary = baseSummary
        )
    }

    private fun evaluateTemperatureInsight(
        current: BenchmarkSessionReport,
        baseline: BenchmarkSessionReport?
    ): PerformanceInsight {
        val curPeak = current.peakTempC
        if (curPeak <= 0f) {
            return PerformanceInsight(
                metricName = "Device Temperature",
                title = "Temperature Data Unavailable",
                explanation = "Battery thermal sensor readings were unavailable during this session.",
                direction = InsightDirection.UNKNOWN,
                completeness = InsightCompleteness.INSUFFICIENT_DATA,
                measuredValueSummary = "Unmeasured"
            )
        }

        val curSummary = String.format(Locale.US, "Peak %.1f°C", curPeak)

        if (baseline == null || baseline.peakTempC <= 0f) {
            val thermalNote = if (current.peakThermalStatus != "Normal") " (Status: ${current.peakThermalStatus})" else ""
            return PerformanceInsight(
                metricName = "Device Temperature",
                title = "Peak Temperature Recorded",
                explanation = "Reached peak battery temperature of ${String.format(Locale.US, "%.1f", curPeak)}°C$thermalNote.",
                direction = if (curPeak >= 40f) InsightDirection.DECLINE else InsightDirection.STABLE,
                completeness = if (baseline == null) InsightCompleteness.COMPLETE else InsightCompleteness.PARTIAL,
                measuredValueSummary = curSummary,
                baselineValueSummary = baseline?.let { "Invalid baseline" }
            )
        }

        val basePeak = baseline.peakTempC
        val baseSummary = String.format(Locale.US, "Peak %.1f°C", basePeak)
        val tempDelta = curPeak - basePeak

        val (title, explanation, direction) = when {
            tempDelta > 1.5f -> Triple(
                "Temperature Increased",
                "Peak temperature increased by ${String.format(Locale.US, "%.1f", tempDelta)}°C compared to baseline.",
                InsightDirection.DECLINE
            )
            tempDelta < -1.5f -> Triple(
                "Temperature Improved",
                "Peak temperature decreased by ${String.format(Locale.US, "%.1f", -tempDelta)}°C compared to baseline.",
                InsightDirection.IMPROVEMENT
            )
            else -> Triple(
                "Temperature Stable",
                "Peak battery temperature remained stable compared to baseline session.",
                InsightDirection.STABLE
            )
        }

        return PerformanceInsight(
            metricName = "Device Temperature",
            title = title,
            explanation = explanation,
            direction = direction,
            completeness = InsightCompleteness.COMPLETE,
            measuredValueSummary = curSummary,
            baselineValueSummary = baseSummary
        )
    }

    private fun evaluateNetworkLatencyInsight(
        current: BenchmarkSessionReport,
        baseline: BenchmarkSessionReport?
    ): PerformanceInsight {
        val curPing = current.avgPingMs
        if (curPing < 0) {
            return PerformanceInsight(
                metricName = "Network Latency",
                title = "Network Offline / Unavailable",
                explanation = "No active network connection detected during session.",
                direction = InsightDirection.UNKNOWN,
                completeness = InsightCompleteness.INSUFFICIENT_DATA,
                measuredValueSummary = "Offline"
            )
        }

        val curSummary = "$curPing ms avg"

        if (baseline == null || baseline.avgPingMs < 0) {
            return PerformanceInsight(
                metricName = "Network Latency",
                title = "Network Latency Recorded",
                explanation = "Average round-trip ping was $curPing ms.",
                direction = if (curPing > 100) InsightDirection.DECLINE else InsightDirection.STABLE,
                completeness = if (baseline == null) InsightCompleteness.COMPLETE else InsightCompleteness.PARTIAL,
                measuredValueSummary = curSummary
            )
        }

        val basePing = baseline.avgPingMs
        val baseSummary = "$basePing ms avg"
        val pingDelta = curPing - basePing

        val (title, explanation, direction) = when {
            pingDelta > 15 -> Triple(
                "Network Latency Increased",
                "Average ping increased by $pingDelta ms compared to baseline session.",
                InsightDirection.DECLINE
            )
            pingDelta < -15 -> Triple(
                "Network Latency Improved",
                "Average ping improved by ${-pingDelta} ms compared to baseline session.",
                InsightDirection.IMPROVEMENT
            )
            else -> Triple(
                "Network Latency Stable",
                "Network round-trip latency remained stable compared to baseline.",
                InsightDirection.STABLE
            )
        }

        return PerformanceInsight(
            metricName = "Network Latency",
            title = title,
            explanation = explanation,
            direction = direction,
            completeness = InsightCompleteness.COMPLETE,
            measuredValueSummary = curSummary,
            baselineValueSummary = baseSummary
        )
    }

    private fun evaluateNetworkJitterInsight(
        current: BenchmarkSessionReport,
        baseline: BenchmarkSessionReport?
    ): PerformanceInsight {
        val curJitter = current.avgJitterMs
        if (curJitter < 0) {
            return PerformanceInsight(
                metricName = "Network Jitter",
                title = "Jitter Data Unavailable",
                explanation = "Network packet jitter metrics were not recorded.",
                direction = InsightDirection.UNKNOWN,
                completeness = InsightCompleteness.INSUFFICIENT_DATA,
                measuredValueSummary = "N/A"
            )
        }

        val curSummary = "$curJitter ms jitter"

        val isUnstable = curJitter > 20
        if (baseline == null || baseline.avgJitterMs < 0) {
            return PerformanceInsight(
                metricName = "Network Jitter",
                title = if (isUnstable) "Network Jitter Unstable" else "Network Jitter Stable",
                explanation = if (isUnstable) "Average jitter of $curJitter ms indicates potential packet variance." else "Jitter remained stable at $curJitter ms.",
                direction = if (isUnstable) InsightDirection.DECLINE else InsightDirection.STABLE,
                completeness = if (baseline == null) InsightCompleteness.COMPLETE else InsightCompleteness.PARTIAL,
                measuredValueSummary = curSummary
            )
        }

        val baseJitter = baseline.avgJitterMs
        val baseSummary = "$baseJitter ms jitter"
        val jitterDelta = curJitter - baseJitter

        val (title, explanation, direction) = when {
            jitterDelta > 8 || curJitter > 25 -> Triple(
                "Network Jitter Increased",
                "Packet jitter increased by $jitterDelta ms (current $curJitter ms), indicating reduced network stability.",
                InsightDirection.DECLINE
            )
            jitterDelta < -8 -> Triple(
                "Network Jitter Improved",
                "Packet jitter decreased by ${-jitterDelta} ms, indicating improved connection consistency.",
                InsightDirection.IMPROVEMENT
            )
            else -> Triple(
                "Network Jitter Stable",
                "Network packet jitter remained stable compared to baseline session.",
                InsightDirection.STABLE
            )
        }

        return PerformanceInsight(
            metricName = "Network Jitter",
            title = title,
            explanation = explanation,
            direction = direction,
            completeness = InsightCompleteness.COMPLETE,
            measuredValueSummary = curSummary,
            baselineValueSummary = baseSummary
        )
    }

    private fun evaluateThermalInsight(
        current: BenchmarkSessionReport,
        baseline: BenchmarkSessionReport?
    ): PerformanceInsight {
        val throttled = current.throttlingObserved
        val status = current.peakThermalStatus

        val summary = if (throttled) "Throttling Observed ($status)" else "Normal ($status)"

        val (title, explanation, direction) = if (throttled) {
            Triple(
                "Thermal Throttling Detected",
                "OS thermal status reports active throttling ($status) during session execution.",
                InsightDirection.DECLINE
            )
        } else {
            Triple(
                "Thermal Margin Stable",
                "No active OS thermal throttling detected. Thermal status: $status.",
                InsightDirection.STABLE
            )
        }

        val baseSummary = baseline?.let { if (it.throttlingObserved) "Throttled" else "Normal" }

        return PerformanceInsight(
            metricName = "Thermal Margin",
            title = title,
            explanation = explanation,
            direction = direction,
            completeness = InsightCompleteness.COMPLETE,
            measuredValueSummary = summary,
            baselineValueSummary = baseSummary
        )
    }

    private fun evaluateUserReportedFpsInsight(
        current: BenchmarkSessionReport,
        baseline: BenchmarkSessionReport?
    ): PerformanceInsight {
        val userFps = current.userReportedFps
        if (userFps == null || userFps <= 0f) {
            return PerformanceInsight(
                metricName = "User-Reported FPS",
                title = "No User-Reported FPS",
                explanation = "No manual FPS value was entered for this session from Xiaomi Game Turbo or external overlays.",
                direction = InsightDirection.UNKNOWN,
                completeness = InsightCompleteness.INSUFFICIENT_DATA,
                measuredValueSummary = "Not Provided"
            )
        }

        val curSummary = String.format(Locale.US, "%.1f FPS (Reported)", userFps)
        val baseSummary = baseline?.userReportedFps?.let { String.format(Locale.US, "%.1f FPS", it) }

        val direction = if (baseline?.userReportedFps != null) {
            val delta = userFps - baseline.userReportedFps!!
            when {
                delta > 3f -> InsightDirection.IMPROVEMENT
                delta < -3f -> InsightDirection.DECLINE
                else -> InsightDirection.STABLE
            }
        } else {
            InsightDirection.STABLE
        }

        return PerformanceInsight(
            metricName = "User-Reported FPS",
            title = "User-Reported FPS Logged",
            explanation = "User logged an observed frame rate of ${String.format(Locale.US, "%.1f", userFps)} FPS. Stored separately from hardware telemetry.",
            direction = direction,
            completeness = InsightCompleteness.COMPLETE,
            measuredValueSummary = curSummary,
            baselineValueSummary = baseSummary
        )
    }
}
