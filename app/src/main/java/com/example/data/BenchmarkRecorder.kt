package com.example.data

data class TelemetrySnapshot(
    val elapsedSeconds: Int,
    val batteryTempC: Float,
    val thermalStatus: String,
    val availRamGb: Float,
    val pingMs: Int,
    val jitterMs: Int,
    val refreshRateHz: Float
)

data class BenchmarkSessionReport(
    val id: String,
    val sessionLabel: String,
    val gameTitle: String,
    val packageName: String = "",
    val graphicsSettings: String = "Not Specified",
    val startTimeMs: Long = System.currentTimeMillis(),
    val endTimeMs: Long = System.currentTimeMillis(),
    val autopilotMode: String = "Manual",
    val durationSeconds: Int,
    val startTempC: Float,
    val peakTempC: Float,
    val startBatteryLevel: Int = 100,
    val endBatteryLevel: Int = 100,
    val startThermalStatus: String = "Normal",
    val peakThermalStatus: String = "Normal",
    val avgAvailRamGb: Float,
    val minAvailRamGb: Float,
    val avgPingMs: Int,
    val avgJitterMs: Int,
    val displayRefreshRateHz: Float,
    val fpsMeasurementSource: String = "None (FPS Unavailable)",
    val measuredAvgFps: Float? = null, // null = FPS Unavailable
    val measuredMinFps: Float? = null, // null = Unavailable
    val measuredFrameTimeMs: Float? = null, // null = Unavailable
    val userReportedFps: Float? = null, // null = User-reported FPS not provided
    val throttlingObserved: Boolean = false,
    val testNotes: String = "",
    val conclusion: String,
    val snapshots: List<TelemetrySnapshot> = emptyList()
) {
    val estimatedBatteryDeltaPercent: Int
        get() = startBatteryLevel - endBatteryLevel

    companion object {
        const val MAX_PERSISTED_SNAPSHOTS = 60
        const val IN_MEMORY_COMPACTION_THRESHOLD = 120

        /**
         * Uniformly downsamples [snapshots] to at most [maxCount] entries while preserving:
         * - chronological order (ascending elapsedSeconds)
         * - no duplicate elapsedSeconds samples
         * - start (first) and end (last) snapshots
         * - peak batteryTempC (> 0f) snapshot
         * - minimum availRamGb (> 0f) snapshot
         */
        fun downsampleSnapshots(
            snapshots: List<TelemetrySnapshot>,
            maxCount: Int = MAX_PERSISTED_SNAPSHOTS
        ): List<TelemetrySnapshot> {
            if (snapshots.isEmpty() || maxCount <= 0) return emptyList()

            val sorted = snapshots.sortedBy { it.elapsedSeconds }
            val deduped = ArrayList<TelemetrySnapshot>(sorted.size)
            for (snap in sorted) {
                if (deduped.isEmpty() || deduped.last().elapsedSeconds != snap.elapsedSeconds) {
                    deduped.add(snap)
                } else {
                    val prev = deduped.last()
                    if (snap.batteryTempC > prev.batteryTempC ||
                        (snap.batteryTempC == prev.batteryTempC && snap.availRamGb < prev.availRamGb)
                    ) {
                        deduped[deduped.lastIndex] = snap
                    }
                }
            }

            if (deduped.size <= maxCount) return deduped
            if (maxCount == 1) return listOf(deduped.first())

            val lastIdx = deduped.lastIndex
            val selected = LinkedHashSet<Int>(maxCount)
            selected.add(0)
            selected.add(lastIdx)

            var peakTempIdx = -1
            var peakTemp = 0f
            var minRamIdx = -1
            var minRam = Float.MAX_VALUE
            for (i in deduped.indices) {
                val s = deduped[i]
                if (s.batteryTempC > 0f && s.batteryTempC > peakTemp) {
                    peakTemp = s.batteryTempC
                    peakTempIdx = i
                }
                if (s.availRamGb > 0f && s.availRamGb < minRam) {
                    minRam = s.availRamGb
                    minRamIdx = i
                }
            }
            if (peakTempIdx >= 0 && selected.size < maxCount) {
                selected.add(peakTempIdx)
            }
            if (minRamIdx >= 0 && selected.size < maxCount) {
                selected.add(minRamIdx)
            }

            val remaining = maxCount - selected.size
            if (remaining > 0 && lastIdx > 1) {
                val step = lastIdx.toDouble() / (remaining + 1).toDouble()
                for (i in 1..remaining) {
                    val target = kotlin.math.round(i * step).toInt().coerceIn(1, lastIdx - 1)
                    if (selected.add(target)) continue
                    var delta = 1
                    while (target - delta >= 1 || target + delta <= lastIdx - 1) {
                        if (target + delta <= lastIdx - 1 && selected.add(target + delta)) break
                        if (target - delta >= 1 && selected.add(target - delta)) break
                        delta++
                    }
                }
            }

            return selected.sorted().map { deduped[it] }
        }

        fun serializeSnapshots(snapshots: List<TelemetrySnapshot>): String {
            if (snapshots.isEmpty()) return ""
            return downsampleSnapshots(snapshots, MAX_PERSISTED_SNAPSHOTS).joinToString(";") { s ->
                "${s.elapsedSeconds}|${s.batteryTempC}|${s.thermalStatus.replace("|", " ").replace(";", " ")}|${s.availRamGb}|${s.pingMs}|${s.jitterMs}|${s.refreshRateHz}"
            }
        }

        fun deserializeSnapshots(raw: String): List<TelemetrySnapshot> {
            if (raw.isBlank()) return emptyList()
            return raw.split(";").mapNotNull { item ->
                val parts = item.split("|")
                if (parts.size < 7) null
                else try {
                    TelemetrySnapshot(
                        elapsedSeconds = parts[0].toInt(),
                        batteryTempC = parts[1].toFloat(),
                        thermalStatus = parts[2],
                        availRamGb = parts[3].toFloat(),
                        pingMs = parts[4].toInt(),
                        jitterMs = parts[5].toInt(),
                        refreshRateHz = parts[6].toFloat()
                    )
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
}

data class SessionAggregateSummary(
    val dailySessionCount: Int,
    val dailyTotalDurationSec: Int,
    val weeklySessionCount: Int,
    val weeklyTotalDurationSec: Int,
    val averageDurationSec: Int,
    val averageEstimatedDrainPercent: Float?,
    val averagePeakTempC: Float?
)

object SessionAnalyticsAggregator {
    fun summarize(
        sessions: List<BenchmarkSessionReport>,
        nowMs: Long = System.currentTimeMillis()
    ): SessionAggregateSummary {
        if (sessions.isEmpty()) {
            return SessionAggregateSummary(0, 0, 0, 0, 0, null, null)
        }
        val oneDayMs = 24L * 60L * 60L * 1000L
        val sevenDaysMs = 7L * oneDayMs

        val daily = sessions.filter { nowMs - it.endTimeMs <= oneDayMs }
        val weekly = sessions.filter { nowMs - it.endTimeMs <= sevenDaysMs }

        val avgDuration = sessions.map { it.durationSeconds }.average().toInt()
        val discharging = sessions.filter { it.startBatteryLevel >= it.endBatteryLevel }
        val avgDrain = if (discharging.isNotEmpty()) {
            discharging.map { (it.startBatteryLevel - it.endBatteryLevel).toFloat() }.average().toFloat()
        } else null
        val avgPeakTemp = sessions.filter { it.peakTempC > 0f }
            .takeIf { it.isNotEmpty() }
            ?.map { it.peakTempC }
            ?.average()
            ?.toFloat()

        return SessionAggregateSummary(
            dailySessionCount = daily.size,
            dailyTotalDurationSec = daily.sumOf { it.durationSeconds },
            weeklySessionCount = weekly.size,
            weeklyTotalDurationSec = weekly.sumOf { it.durationSeconds },
            averageDurationSec = avgDuration,
            averageEstimatedDrainPercent = avgDrain,
            averagePeakTempC = avgPeakTemp
        )
    }
}

sealed class ManualFpsValidationResult {
    data class Valid(val fps: Float) : ManualFpsValidationResult()
    data class Invalid(val errorMessage: String) : ManualFpsValidationResult()
}

object ManualFpsValidator {
    const val MIN_FPS = 1.0f
    const val MAX_FPS = 240.0f

    fun validateInput(rawInput: String): ManualFpsValidationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return ManualFpsValidationResult.Invalid("Enter a valid numeric FPS value between 1 and 240.")
        }
        val parsed = trimmed.toFloatOrNull()
            ?: return ManualFpsValidationResult.Invalid("Enter a valid number (for example, 59.5 or 60).")
        return validateNumber(parsed)
    }

    fun validateNumber(value: Float?): ManualFpsValidationResult {
        if (value == null) {
            return ManualFpsValidationResult.Invalid("Enter a valid numeric FPS value between 1 and 240.")
        }
        if (value.isNaN() || value.isInfinite()) {
            return ManualFpsValidationResult.Invalid("FPS cannot be NaN or infinite.")
        }
        if (value <= 0f) {
            return ManualFpsValidationResult.Invalid("FPS must be greater than 0.")
        }
        if (value < MIN_FPS || value > MAX_FPS) {
            return ManualFpsValidationResult.Invalid("Supported manual FPS range is 1 to 240 FPS.")
        }
        return ManualFpsValidationResult.Valid(value)
    }

    fun formatFps(fps: Float): String {
        val roundedInt = kotlin.math.round(fps)
        return if (kotlin.math.abs(fps - roundedInt) < 0.05f) {
            roundedInt.toInt().toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", fps)
        }
    }
}

object BenchmarkRepository {
    private val sessions = mutableListOf<BenchmarkSessionReport>()

    fun getAllSessions(): List<BenchmarkSessionReport> = sessions.toList()

    fun addSession(report: BenchmarkSessionReport) {
        sessions.add(0, report)
    }

    fun updateUserReportedFps(sessionId: String, userReportedFps: Float?): Boolean {
        val idx = sessions.indexOfFirst { it.id == sessionId }
        if (idx < 0) return false
        sessions[idx] = sessions[idx].copy(userReportedFps = userReportedFps)
        return true
    }

    fun clearHistory() {
        sessions.clear()
    }
}

/**
 * Keeps session snapshots bounded in RAM while maintaining exact running scalar
 * aggregates across every recorded sample (even after in-memory compaction).
 */
internal class BoundedSessionSnapshotBuffer(
    private val maxRetained: Int = BenchmarkSessionReport.MAX_PERSISTED_SNAPSHOTS,
    private val compactionThreshold: Int = BenchmarkSessionReport.IN_MEMORY_COMPACTION_THRESHOLD
) {
    private val items = mutableListOf<TelemetrySnapshot>()

    var startTempC: Float = 0f
        private set
    var peakTempC: Float = 0f
        private set
    var peakThermalStatus: String? = null
        private set
    private var ramSum: Double = 0.0
    private var ramCount: Int = 0
    var minRamGb: Float? = null
        private set
    private var pingSum: Long = 0L
    private var pingCount: Int = 0
    private var jitterSum: Long = 0L
    private var jitterCount: Int = 0
    var totalSamplesRecorded: Int = 0
        private set

    fun clear() {
        items.clear()
        startTempC = 0f
        peakTempC = 0f
        peakThermalStatus = null
        ramSum = 0.0
        ramCount = 0
        minRamGb = null
        pingSum = 0L
        pingCount = 0
        jitterSum = 0L
        jitterCount = 0
        totalSamplesRecorded = 0
    }

    fun isEmpty(): Boolean = items.isEmpty()

    fun size(): Int = items.size

    fun lastElapsedSeconds(): Int? = items.lastOrNull()?.elapsedSeconds

    fun add(snapshot: TelemetrySnapshot) {
        if (totalSamplesRecorded == 0) {
            startTempC = snapshot.batteryTempC
            peakTempC = snapshot.batteryTempC
            peakThermalStatus = snapshot.thermalStatus
        } else if (snapshot.batteryTempC > peakTempC) {
            peakTempC = snapshot.batteryTempC
            peakThermalStatus = snapshot.thermalStatus
        }
        ramSum += snapshot.availRamGb
        ramCount++
        val currentMinRam = minRamGb
        if (currentMinRam == null || snapshot.availRamGb < currentMinRam) {
            minRamGb = snapshot.availRamGb
        }
        if (snapshot.pingMs > 0) {
            pingSum += snapshot.pingMs
            pingCount++
        }
        if (snapshot.jitterMs >= 0) {
            jitterSum += snapshot.jitterMs
            jitterCount++
        }
        totalSamplesRecorded++

        if (items.isNotEmpty() && items.last().elapsedSeconds == snapshot.elapsedSeconds) {
            val prev = items.last()
            if (snapshot.batteryTempC > prev.batteryTempC ||
                (snapshot.batteryTempC == prev.batteryTempC && snapshot.availRamGb < prev.availRamGb)
            ) {
                items[items.lastIndex] = snapshot
            }
        } else {
            items.add(snapshot)
        }

        if (items.size > compactionThreshold) {
            val compacted = BenchmarkSessionReport.downsampleSnapshots(items, maxRetained)
            items.clear()
            items.addAll(compacted)
        }
    }

    fun avgRamGb(): Float = if (ramCount > 0) (ramSum / ramCount).toFloat() else 0f

    fun avgPingMs(): Int = if (pingCount > 0) (pingSum / pingCount).toInt() else -1

    fun avgJitterMs(): Int = if (jitterCount > 0) (jitterSum / jitterCount).toInt() else 0

    fun exportDownsampled(): List<TelemetrySnapshot> =
        BenchmarkSessionReport.downsampleSnapshots(items, maxRetained)
}

