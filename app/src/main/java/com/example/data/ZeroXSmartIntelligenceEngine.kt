package com.example.data

import android.content.Context
import android.os.BatteryManager
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

enum class MeasurementKind(val badgeLabel: String) {
    MEASURED("Measured"),
    ESTIMATED("Estimated"),
    UNAVAILABLE("Unavailable")
}

enum class DeviceConditionTier(val label: String) {
    OPTIMAL("Optimal"),
    GOOD("Good"),
    CAUTION("Caution"),
    CONSTRAINED("Constrained")
}

enum class IntelligencePriority {
    INFO,
    WARNING,
    CRITICAL
}

data class BatterySample(
    val timestampMs: Long,
    val levelPercent: Int,
    val isCharging: Boolean,
    val batteryTempC: Float = 0f,
    val currentMa: Int? = null
)

data class BatteryDrainEstimate(
    val hasEstimate: Boolean,
    val drainPercentPerHour: Float?,
    val estimatedMinutesRemaining: Int?,
    val sampleCount: Int,
    val observationWindowMinutes: Int,
    val batteryDropPercent: Int,
    val isCharging: Boolean,
    val measurementKind: MeasurementKind,
    val summaryText: String
)

data class ThermalConditionAssessment(
    val batteryTempC: Float,
    val hasBatteryTempSensor: Boolean,
    val thermalStatusCode: Int,
    val thermalStatusLabel: String,
    val isThermalStatusSupported: Boolean,
    val thermalHeadroom: Float,
    val isThermalHeadroomSupported: Boolean,
    val severity: ProtectionSeverity,
    val measurementKind: MeasurementKind,
    val summary: String
)

data class MemoryPressureAssessment(
    val totalRamGb: Float,
    val availableRamGb: Float,       // ActivityManager.MemoryInfo.availMem (NOT "freeable RAM")
    val lowMemoryThresholdGb: Float, // ActivityManager.MemoryInfo.threshold
    val usagePercent: Int,
    val isSystemLowMemory: Boolean,
    val pressureLevel: DeviceConditionTier,
    val measurementKind: MeasurementKind,
    val explanation: String
)

data class StoragePressureAssessment(
    val totalStorageGb: Float,
    val availableStorageGb: Float,
    val usagePercent: Int,
    val pressureLevel: DeviceConditionTier,
    val measurementKind: MeasurementKind,
    val explanation: String
)

data class NetworkIntelligenceAssessment(
    val isConnected: Boolean,
    val connectionType: String,
    val wifiBandLabel: String?,
    val gatewayPingMs: Int,
    val jitterMs: Int,
    val packetLossPercent: Int,
    val timeoutCount: Int,
    val measurementKind: MeasurementKind,
    val summary: String,
    val scopeNote: String = "Measures gateway/resolver TCP latency (8.8.8.8:53); not game-specific server ping."
)

data class HealthScoreFactor(
    val id: String,
    val category: String,
    val title: String,
    val earnedPoints: Int,
    val maxPoints: Int,
    val penaltyPoints: Int,
    val statusText: String,
    val detail: String,
    val measurementKind: MeasurementKind,
    val isHealthy: Boolean
)

data class SmartDeviceRecommendation(
    val id: String,
    val category: String,
    val title: String,
    val reason: String,
    val action: String,
    val priority: IntelligencePriority,
    val measurementKind: MeasurementKind
)

data class DeviceHealthReport(
    val score: Int,
    val conditionTier: DeviceConditionTier,
    val summaryHeadline: String,
    val factors: List<HealthScoreFactor>,
    val thermalAssessment: ThermalConditionAssessment,
    val batteryDrain: BatteryDrainEstimate,
    val memoryAssessment: MemoryPressureAssessment,
    val storageAssessment: StoragePressureAssessment,
    val networkAssessment: NetworkIntelligenceAssessment,
    val missingSensors: List<String>,
    val recommendations: List<SmartDeviceRecommendation>,
    val protectionStatus: GamingProtectionStatus,
    val scoreDisclaimer: String = "Deterministic score from available sensors and historical estimates (thermals, power, RAM, storage, connectivity). A high score never guarantees higher in-game FPS.",
    val evaluatedAtMs: Long = System.currentTimeMillis(),
    val evaluatedAdvisorRules: List<AdvisorRecommendation> = emptyList()
)

/**
 * Unified offline intelligence engine integrating DeviceMonitor, DeviceDiagnosticsEngine,
 * NetworkMonitor, GamingProtectionEngine, and PerformanceAdvisorEngine.
 *
 * Strictly deterministic: never fabricates sensor values, never confuses available RAM with
 * "freeable RAM", distinguishes measured values from estimates and unavailable sensors, and
 * never claims high health scores or optimizations guarantee higher FPS.
 */
object ZeroXSmartIntelligenceEngine {

    private const val PREFS_NAME = "zerox_smart_intelligence_prefs"
    private const val KEY_BATTERY_SAMPLES = "battery_history_samples"
    private const val MAX_HISTORY_SAMPLES = 48
    private const val MIN_SAMPLE_INTERVAL_MS = 15_000L
    private const val MAX_SEGMENT_GAP_MS = 4L * 60L * 60L * 1000L // 4h continuity bound
    const val DEFAULT_MIN_DRAIN_WINDOW_MS = 60_000L

    private val historyLock = Any()
    private val batteryHistory = mutableListOf<BatterySample>()
    @Volatile
    private var historyLoadedFromPrefs = false
    @Volatile
    private var lastPersistedSerialized: String? = null

    @androidx.annotation.VisibleForTesting
    @Volatile
    internal var batteryPrefsWriteCountForTesting: Int = 0

    fun collectAndEvaluate(
        context: Context,
        existingNetworkStats: NetworkStats? = null,
        sessionSeconds: Int = 0,
        longSessionThresholdMinutes: Int = 45,
        nowMs: Long = System.currentTimeMillis(),
        statsOverride: DeviceStats? = null,
        precomputedProtection: GamingProtectionStatus? = null,
        reuseExistingNetworkStats: Boolean = false,
        precomputedAdvisorRules: List<AdvisorRecommendation>? = null
    ): DeviceHealthReport {
        val stats = statsOverride ?: DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 1500L)
        val mergedNet = if (reuseExistingNetworkStats && existingNetworkStats != null) {
            existingNetworkStats
        } else {
            val liveNet = NetworkMonitor.getNetworkStats(context)
            if (existingNetworkStats != null && existingNetworkStats.pingMs >= 0 && liveNet.isConnected) {
                liveNet.copy(
                    pingMs = existingNetworkStats.pingMs,
                    secondaryPingMs = existingNetworkStats.secondaryPingMs,
                    minPingMs = existingNetworkStats.minPingMs,
                    maxPingMs = existingNetworkStats.maxPingMs,
                    jitterMs = existingNetworkStats.jitterMs,
                    dnsResolutionMs = existingNetworkStats.dnsResolutionMs,
                    packetLossPercent = existingNetworkStats.packetLossPercent,
                    timeoutCount = existingNetworkStats.timeoutCount,
                    connectionSuccessRate = existingNetworkStats.connectionSuccessRate,
                    stabilityRating = existingNetworkStats.stabilityRating
                )
            } else {
                liveNet
            }
        }
        val currentMa = readBatteryCurrentMaSafely(context)
        recordBatterySample(
            context = context,
            stats = stats,
            timestampMs = nowMs,
            currentMa = currentMa
        )
        return evaluateCondition(
            stats = stats,
            netStats = mergedNet,
            batterySamples = getRecordedBatterySamples(context),
            sessionSeconds = sessionSeconds,
            longSessionThresholdMinutes = longSessionThresholdMinutes,
            evaluatedAtMs = nowMs,
            precomputedProtection = precomputedProtection,
            precomputedAdvisorRules = precomputedAdvisorRules
        )
    }

    fun recordBatterySample(
        context: Context?,
        stats: DeviceStats,
        timestampMs: Long = System.currentTimeMillis(),
        currentMa: Int? = null
    ) {
        if (stats.batteryLevelPercent !in 0..100) return
        val sample = BatterySample(
            timestampMs = timestampMs,
            levelPercent = stats.batteryLevelPercent,
            isCharging = stats.isCharging,
            batteryTempC = if (stats.batteryTemperatureC > 0f) stats.batteryTemperatureC else 0f,
            currentMa = currentMa
        )
        recordBatterySample(context, sample)
    }

    fun recordBatterySample(context: Context?, sample: BatterySample) {
        if (sample.levelPercent !in 0..100) return
        synchronized(historyLock) {
            ensureHistoryLoadedLocked(context)
            val last = batteryHistory.lastOrNull()
            val shouldAppend = when {
                last == null -> true
                sample.timestampMs < last.timestampMs -> false
                sample.isCharging != last.isCharging -> true
                sample.levelPercent != last.levelPercent -> true
                (sample.timestampMs - last.timestampMs) >= MIN_SAMPLE_INTERVAL_MS -> true
                else -> false
            }
            if (!shouldAppend) return

            batteryHistory.add(sample)
            if (batteryHistory.size > MAX_HISTORY_SAMPLES) {
                val overflow = batteryHistory.size - MAX_HISTORY_SAMPLES
                repeat(overflow) { batteryHistory.removeAt(0) }
            }
            persistHistoryLocked(context)
        }
    }

    fun getRecordedBatterySamples(context: Context? = null): List<BatterySample> {
        synchronized(historyLock) {
            ensureHistoryLoadedLocked(context)
            return batteryHistory.toList()
        }
    }

    fun clearHistoryForTesting(context: Context? = null) {
        synchronized(historyLock) {
            batteryHistory.clear()
            historyLoadedFromPrefs = false
            lastPersistedSerialized = null
            batteryPrefsWriteCountForTesting = 0
            if (context != null) {
                try {
                    context.applicationContext
                        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .clear()
                        .commit()
                } catch (_: Exception) {}
            }
        }
    }

    /**
     * Computes discharge drain rate purely from actual historical BatteryManager samples.
     * Never fabricates rates from single snapshots or guessed OEM constants.
     */
    fun estimateBatteryDrain(
        samples: List<BatterySample>,
        currentIsCharging: Boolean = samples.lastOrNull()?.isCharging ?: false,
        minWindowMs: Long = DEFAULT_MIN_DRAIN_WINDOW_MS
    ): BatteryDrainEstimate {
        if (currentIsCharging) {
            return BatteryDrainEstimate(
                hasEstimate = false,
                drainPercentPerHour = null,
                estimatedMinutesRemaining = null,
                sampleCount = samples.size,
                observationWindowMinutes = 0,
                batteryDropPercent = 0,
                isCharging = true,
                measurementKind = MeasurementKind.MEASURED,
                summaryText = "Device is charging — discharge drain estimate paused."
            )
        }

        val sorted = samples.sortedBy { it.timestampMs }
        if (sorted.size < 2) {
            return BatteryDrainEstimate(
                hasEstimate = false,
                drainPercentPerHour = null,
                estimatedMinutesRemaining = null,
                sampleCount = sorted.size,
                observationWindowMinutes = 0,
                batteryDropPercent = 0,
                isCharging = false,
                measurementKind = MeasurementKind.UNAVAILABLE,
                summaryText = "Need at least 2 discharging readings to estimate battery drain rate."
            )
        }

        // Extract most recent contiguous discharging segment without charging breaks or stale multi-hour gaps
        val segment = mutableListOf<BatterySample>()
        for (i in sorted.indices.reversed()) {
            val item = sorted[i]
            if (item.isCharging) break
            val prevNewer = segment.firstOrNull()
            if (prevNewer != null && (prevNewer.timestampMs - item.timestampMs) > MAX_SEGMENT_GAP_MS) {
                break
            }
            segment.add(0, item)
        }

        if (segment.size < 2) {
            return BatteryDrainEstimate(
                hasEstimate = false,
                drainPercentPerHour = null,
                estimatedMinutesRemaining = null,
                sampleCount = segment.size,
                observationWindowMinutes = 0,
                batteryDropPercent = 0,
                isCharging = false,
                measurementKind = MeasurementKind.UNAVAILABLE,
                summaryText = "Collecting continuous discharging history after unplugging."
            )
        }

        val first = segment.first()
        val last = segment.last()
        val elapsedMs = (last.timestampMs - first.timestampMs).coerceAtLeast(0L)
        if (elapsedMs < minWindowMs) {
            return BatteryDrainEstimate(
                hasEstimate = false,
                drainPercentPerHour = null,
                estimatedMinutesRemaining = null,
                sampleCount = segment.size,
                observationWindowMinutes = 0,
                batteryDropPercent = 0,
                isCharging = false,
                measurementKind = MeasurementKind.UNAVAILABLE,
                summaryText = "Awaiting >= 1 min between discharging samples for drain rate estimate."
            )
        }

        val windowMins = (elapsedMs / 60_000L).toInt().coerceAtLeast(1)
        if (last.levelPercent > first.levelPercent) {
            return BatteryDrainEstimate(
                hasEstimate = false,
                drainPercentPerHour = null,
                estimatedMinutesRemaining = null,
                sampleCount = segment.size,
                observationWindowMinutes = windowMins,
                batteryDropPercent = 0,
                isCharging = false,
                measurementKind = MeasurementKind.UNAVAILABLE,
                summaryText = "Battery percentage ticked up (+${last.levelPercent - first.levelPercent}%); awaiting steady trend."
            )
        }

        val dropPercent = (first.levelPercent - last.levelPercent).coerceAtLeast(0)
        val elapsedHours = elapsedMs.toDouble() / 3_600_000.0
        val rawRate = if (elapsedHours > 0.0) dropPercent.toDouble() / elapsedHours else 0.0
        val ratePerHour = ((rawRate * 10.0).roundToInt() / 10.0).toFloat()

        val estMinutes = if (ratePerHour >= 1.0f && last.levelPercent > 0) {
            ((last.levelPercent.toDouble() / ratePerHour.toDouble()) * 60.0).roundToInt().coerceAtLeast(1)
        } else {
            null
        }

        val summary = if (dropPercent == 0) {
            "Est. < 1% change over ${windowMins}m (${segment.size} readings)"
        } else {
            val etaPart = if (estMinutes != null) {
                val h = estMinutes / 60
                val m = estMinutes % 60
                if (h > 0) " • ~${h}h ${m}m est. left" else " • ~${m}m est. left"
            } else ""
            "Est. ${String.format(Locale.US, "%.1f", ratePerHour)}%/hr drain (-${dropPercent}% over ${windowMins}m)$etaPart"
        }

        return BatteryDrainEstimate(
            hasEstimate = true,
            drainPercentPerHour = ratePerHour,
            estimatedMinutesRemaining = estMinutes,
            sampleCount = segment.size,
            observationWindowMinutes = windowMins,
            batteryDropPercent = dropPercent,
            isCharging = false,
            measurementKind = MeasurementKind.ESTIMATED,
            summaryText = summary
        )
    }

    /**
     * Pure deterministic health evaluation from DeviceStats, NetworkStats, and optional BatterySample history.
     * Integrates GamingProtectionEngine & PerformanceAdvisorEngine rather than duplicating rules.
     */
    fun evaluateCondition(
        stats: DeviceStats,
        netStats: NetworkStats = NetworkStats(),
        batterySamples: List<BatterySample> = emptyList(),
        sessionSeconds: Int = 0,
        longSessionThresholdMinutes: Int = 45,
        minDrainWindowMs: Long = DEFAULT_MIN_DRAIN_WINDOW_MS,
        evaluatedAtMs: Long = System.currentTimeMillis(),
        precomputedProtection: GamingProtectionStatus? = null,
        precomputedAdvisorRules: List<AdvisorRecommendation>? = null
    ): DeviceHealthReport {
        val missingSensors = mutableListOf<String>()
        val protectionStatus = precomputedProtection ?: GamingProtectionEngine.evaluate(
            stats = stats,
            sessionSeconds = sessionSeconds,
            longSessionThresholdMinutes = longSessionThresholdMinutes
        )
        val drainEstimate = estimateBatteryDrain(
            samples = batterySamples,
            currentIsCharging = stats.isCharging,
            minWindowMs = minDrainWindowMs
        )

        // 1. THERMAL ASSESSMENT (Max 30 pts)
        val hasBatteryTemp = stats.batteryTemperatureC > 0f
        val hasOsThermal = stats.isThermalStatusSupported && stats.powerManagerThermalStatusCode >= 0
        val thermalMax = 30
        val thermalAssessment: ThermalConditionAssessment
        val thermalFactor: HealthScoreFactor

        if (!hasBatteryTemp && !hasOsThermal) {
            missingSensors.add("Battery temperature & OS Thermal API")
            thermalAssessment = ThermalConditionAssessment(
                batteryTempC = 0f,
                hasBatteryTempSensor = false,
                thermalStatusCode = stats.powerManagerThermalStatusCode,
                thermalStatusLabel = stats.powerManagerThermalStatus.ifBlank { "Unavailable" },
                isThermalStatusSupported = false,
                thermalHeadroom = stats.thermalHeadroom,
                isThermalHeadroomSupported = stats.isThermalHeadroomSupported,
                severity = ProtectionSeverity.ADVISORY,
                measurementKind = MeasurementKind.UNAVAILABLE,
                summary = "Thermal sensors unavailable on this device/environment."
            )
            thermalFactor = HealthScoreFactor(
                id = "thermals",
                category = "Thermals",
                title = "Thermal Headroom",
                earnedPoints = 20,
                maxPoints = thermalMax,
                penaltyPoints = 10,
                statusText = "Sensors Unavailable",
                detail = "Both battery temperature sensor and PowerManager thermal API are unavailable; awarded unverified neutral baseline (20/30).",
                measurementKind = MeasurementKind.UNAVAILABLE,
                isHealthy = false
            )
        } else {
            if (!hasBatteryTemp) missingSensors.add("Battery temperature sensor")
            if (!hasOsThermal) missingSensors.add("PowerManager thermal API (Android 10+)")

            val osPenalty = if (hasOsThermal) {
                when {
                    stats.powerManagerThermalStatusCode >= 4 -> 28
                    stats.powerManagerThermalStatusCode == 3 -> 22
                    stats.powerManagerThermalStatusCode == 2 -> 14
                    stats.powerManagerThermalStatusCode == 1 -> 5
                    else -> 0
                }
            } else 0

            val tempPenalty = if (hasBatteryTemp) {
                when {
                    stats.batteryTemperatureC >= 43.0f -> 24
                    stats.batteryTemperatureC >= 41.0f -> 16
                    stats.batteryTemperatureC >= 39.5f -> 10
                    stats.batteryTemperatureC >= 37.5f && stats.isCharging -> 7
                    stats.batteryTemperatureC >= 38.0f -> 4
                    else -> 0
                }
            } else 0

            val headroomPenalty = if (stats.isThermalHeadroomSupported && stats.thermalHeadroom >= 0f) {
                when {
                    stats.thermalHeadroom >= 1.0f -> 8
                    stats.thermalHeadroom >= 0.85f -> 4
                    else -> 0
                }
            } else 0

            val overlapPenalty = if (osPenalty > 0 && tempPenalty > 0) min(6, min(osPenalty, tempPenalty) / 2) else 0
            val totalThermalPenalty = (maxOf(osPenalty, tempPenalty) + headroomPenalty + overlapPenalty).coerceIn(0, thermalMax)
            val earned = (thermalMax - totalThermalPenalty).coerceIn(0, thermalMax)

            val thermalSeverity = when {
                (hasOsThermal && stats.powerManagerThermalStatusCode >= 3) || (hasBatteryTemp && stats.batteryTemperatureC >= 42.0f) ->
                    ProtectionSeverity.CRITICAL
                (hasOsThermal && stats.powerManagerThermalStatusCode == 2) || (hasBatteryTemp && stats.batteryTemperatureC >= 39.5f) ->
                    ProtectionSeverity.WARNING
                (hasOsThermal && stats.powerManagerThermalStatusCode == 1) || (hasBatteryTemp && stats.batteryTemperatureC >= 38.0f) ->
                    ProtectionSeverity.ADVISORY
                else -> ProtectionSeverity.SAFE
            }

            val tempLabel = if (hasBatteryTemp) "${stats.batteryTemperatureC}°C" else "Temp N/A"
            val osLabel = if (hasOsThermal) "OS Level ${stats.powerManagerThermalStatusCode}" else "OS Thermal N/A"
            val headroomPart = if (stats.isThermalHeadroomSupported && stats.thermalHeadroom >= 0f) {
                " • Headroom ${stats.thermalHeadroom}"
            } else ""

            val summaryText = "$tempLabel • $osLabel$headroomPart"
            thermalAssessment = ThermalConditionAssessment(
                batteryTempC = if (hasBatteryTemp) stats.batteryTemperatureC else 0f,
                hasBatteryTempSensor = hasBatteryTemp,
                thermalStatusCode = stats.powerManagerThermalStatusCode,
                thermalStatusLabel = stats.powerManagerThermalStatus,
                isThermalStatusSupported = hasOsThermal,
                thermalHeadroom = stats.thermalHeadroom,
                isThermalHeadroomSupported = stats.isThermalHeadroomSupported,
                severity = thermalSeverity,
                measurementKind = MeasurementKind.MEASURED,
                summary = summaryText
            )
            thermalFactor = HealthScoreFactor(
                id = "thermals",
                category = "Thermals",
                title = "Thermal Headroom",
                earnedPoints = earned,
                maxPoints = thermalMax,
                penaltyPoints = totalThermalPenalty,
                statusText = when (thermalSeverity) {
                    ProtectionSeverity.CRITICAL -> "Throttling / Hot ($tempLabel)"
                    ProtectionSeverity.WARNING -> "Elevated Heat ($tempLabel)"
                    ProtectionSeverity.ADVISORY -> "Warming ($tempLabel)"
                    ProtectionSeverity.SAFE -> "Cool ($tempLabel)"
                },
                detail = "Measured via ${if (hasBatteryTemp) "BatteryManager ($tempLabel)" else "BatteryManager N/A"} & ${if (hasOsThermal) stats.powerManagerThermalStatus else "PowerManager N/A"}.",
                measurementKind = MeasurementKind.MEASURED,
                isHealthy = totalThermalPenalty <= 5
            )
        }

        // 2. BATTERY & POWER ASSESSMENT (Max 25 pts)
        val batteryMax = 25
        val hasBatteryLevel = stats.batteryLevelPercent in 0..100
        val batteryFactor = if (!hasBatteryLevel) {
            missingSensors.add("Battery Level Sensor")
            HealthScoreFactor(
                id = "battery_power",
                category = "Battery & Power",
                title = "Battery & Drain Stability",
                earnedPoints = 16,
                maxPoints = batteryMax,
                penaltyPoints = 9,
                statusText = "Battery Sensor N/A",
                detail = "Battery level telemetry unavailable; neutral baseline (16/25) applied.",
                measurementKind = MeasurementKind.UNAVAILABLE,
                isHealthy = false
            )
        } else {
            var battPenalty = 0
            battPenalty += when {
                !stats.isCharging && stats.batteryLevelPercent <= 10 -> 20
                !stats.isCharging && stats.batteryLevelPercent <= 15 -> 15
                !stats.isCharging && stats.batteryLevelPercent <= 25 -> 8
                !stats.isCharging && stats.batteryLevelPercent <= 40 -> 3
                stats.isCharging && hasBatteryTemp && stats.batteryTemperatureC >= 39.5f -> 8
                stats.isCharging && hasBatteryTemp && stats.batteryTemperatureC >= 37.0f -> 4
                else -> 0
            }
            if (stats.isPowerSaveMode) battPenalty += 5
            if (stats.batteryHealth in setOf("Overheat", "Dead", "Over Voltage", "Failure")) {
                battPenalty += 10
            }
            if (drainEstimate.hasEstimate && drainEstimate.drainPercentPerHour != null) {
                battPenalty += when {
                    drainEstimate.drainPercentPerHour >= 28f -> 6
                    drainEstimate.drainPercentPerHour >= 20f -> 3
                    else -> 0
                }
            }
            val clampedPenalty = battPenalty.coerceIn(0, batteryMax)
            val earned = (batteryMax - clampedPenalty).coerceIn(0, batteryMax)
            val kind = if (drainEstimate.hasEstimate) MeasurementKind.ESTIMATED else MeasurementKind.MEASURED

            val statusLabel = buildString {
                append("${stats.batteryLevelPercent}%")
                if (stats.isCharging) append(" Charging")
                if (stats.isPowerSaveMode) append(" • Power Saver")
                if (drainEstimate.hasEstimate && drainEstimate.drainPercentPerHour != null && drainEstimate.batteryDropPercent > 0) {
                    append(" • ~${String.format(Locale.US, "%.1f", drainEstimate.drainPercentPerHour)}%/hr")
                }
            }
            val detailText = buildString {
                append("Measured level ${stats.batteryLevelPercent}% (${stats.powerSource}, Health: ${stats.batteryHealth}). ")
                append(drainEstimate.summaryText)
            }
            HealthScoreFactor(
                id = "battery_power",
                category = "Battery & Power",
                title = "Battery & Drain Stability",
                earnedPoints = earned,
                maxPoints = batteryMax,
                penaltyPoints = clampedPenalty,
                statusText = statusLabel,
                detail = detailText,
                measurementKind = kind,
                isHealthy = clampedPenalty <= 4
            )
        }

        // 3. RAM HEADROOM ASSESSMENT (Max 20 pts) — Available RAM != Freeable RAM
        val ramMax = 20
        val hasRamMetrics = stats.totalMemoryGb > 0f
        val memoryAssessment: MemoryPressureAssessment
        val ramFactor: HealthScoreFactor

        if (!hasRamMetrics) {
            missingSensors.add("System RAM Telemetry (ActivityManager)")
            memoryAssessment = MemoryPressureAssessment(
                totalRamGb = 0f,
                availableRamGb = 0f,
                lowMemoryThresholdGb = 0f,
                usagePercent = 0,
                isSystemLowMemory = false,
                pressureLevel = DeviceConditionTier.CAUTION,
                measurementKind = MeasurementKind.UNAVAILABLE,
                explanation = "ActivityManager memory telemetry is unavailable; cannot evaluate available RAM headroom."
            )
            ramFactor = HealthScoreFactor(
                id = "memory",
                category = "RAM Headroom",
                title = "Available System Memory",
                earnedPoints = 13,
                maxPoints = ramMax,
                penaltyPoints = 7,
                statusText = "RAM Sensor N/A",
                detail = memoryAssessment.explanation,
                measurementKind = MeasurementKind.UNAVAILABLE,
                isHealthy = false
            )
        } else {
            val ramPenalty = when {
                stats.isLowMemory -> 16
                stats.availableMemoryGb < 0.7f || stats.memoryUsagePercent >= 92 -> 13
                stats.availableMemoryGb < 1.2f || stats.memoryUsagePercent >= 85 -> 8
                stats.availableMemoryGb < 2.0f || stats.memoryUsagePercent >= 78 -> 4
                else -> 0
            }
            val earned = (ramMax - ramPenalty).coerceIn(0, ramMax)
            val tier = when {
                ramPenalty >= 13 -> DeviceConditionTier.CONSTRAINED
                ramPenalty >= 8 -> DeviceConditionTier.CAUTION
                ramPenalty >= 4 -> DeviceConditionTier.GOOD
                else -> DeviceConditionTier.OPTIMAL
            }
            val explanation = "Android ActivityManager reports ${stats.availableMemoryGb} GB available out of ${stats.totalMemoryGb} GB total (${stats.memoryUsagePercent}% used; LMK threshold ${stats.memoryThresholdGb} GB). Available RAM reflects current kernel headroom, not 'freeable RAM' from killing apps."
            memoryAssessment = MemoryPressureAssessment(
                totalRamGb = stats.totalMemoryGb,
                availableRamGb = stats.availableMemoryGb,
                lowMemoryThresholdGb = stats.memoryThresholdGb,
                usagePercent = stats.memoryUsagePercent,
                isSystemLowMemory = stats.isLowMemory,
                pressureLevel = tier,
                measurementKind = MeasurementKind.MEASURED,
                explanation = explanation
            )
            ramFactor = HealthScoreFactor(
                id = "memory",
                category = "RAM Headroom",
                title = "Available System Memory",
                earnedPoints = earned,
                maxPoints = ramMax,
                penaltyPoints = ramPenalty,
                statusText = "${stats.availableMemoryGb} GB Avail (${stats.memoryUsagePercent}% used)",
                detail = explanation,
                measurementKind = MeasurementKind.MEASURED,
                isHealthy = ramPenalty <= 4
            )
        }

        // 4. STORAGE PRESSURE ASSESSMENT (Max 15 pts)
        val storageMax = 15
        val hasStorageMetrics = stats.totalStorageGb > 0f
        val storageAssessment: StoragePressureAssessment
        val storageFactor: HealthScoreFactor

        if (!hasStorageMetrics) {
            missingSensors.add("Internal Storage Metrics (StatFs)")
            storageAssessment = StoragePressureAssessment(
                totalStorageGb = 0f,
                availableStorageGb = 0f,
                usagePercent = 0,
                pressureLevel = DeviceConditionTier.CAUTION,
                measurementKind = MeasurementKind.UNAVAILABLE,
                explanation = "Internal storage telemetry unavailable."
            )
            storageFactor = HealthScoreFactor(
                id = "storage",
                category = "Storage Headroom",
                title = "Internal Storage Space",
                earnedPoints = 10,
                maxPoints = storageMax,
                penaltyPoints = 5,
                statusText = "Storage N/A",
                detail = storageAssessment.explanation,
                measurementKind = MeasurementKind.UNAVAILABLE,
                isHealthy = false
            )
        } else {
            val storagePenalty = when {
                stats.availableStorageGb < 1.5f || stats.storageUsagePercent >= 96 -> 13
                stats.availableStorageGb < 3.0f || stats.storageUsagePercent >= 92 -> 9
                stats.availableStorageGb < 6.0f || stats.storageUsagePercent >= 85 -> 4
                else -> 0
            }
            val earned = (storageMax - storagePenalty).coerceIn(0, storageMax)
            val tier = when {
                storagePenalty >= 13 -> DeviceConditionTier.CONSTRAINED
                storagePenalty >= 9 -> DeviceConditionTier.CAUTION
                storagePenalty >= 4 -> DeviceConditionTier.GOOD
                else -> DeviceConditionTier.OPTIMAL
            }
            val explanation = "StatFs reports ${stats.availableStorageGb} GB free / ${stats.totalStorageGb} GB total (${stats.storageUsagePercent}% used) for shaders and game caches."
            storageAssessment = StoragePressureAssessment(
                totalStorageGb = stats.totalStorageGb,
                availableStorageGb = stats.availableStorageGb,
                usagePercent = stats.storageUsagePercent,
                pressureLevel = tier,
                measurementKind = MeasurementKind.MEASURED,
                explanation = explanation
            )
            storageFactor = HealthScoreFactor(
                id = "storage",
                category = "Storage Headroom",
                title = "Internal Storage Space",
                earnedPoints = earned,
                maxPoints = storageMax,
                penaltyPoints = storagePenalty,
                statusText = "${stats.availableStorageGb} GB Free (${stats.storageUsagePercent}%)",
                detail = explanation,
                measurementKind = MeasurementKind.MEASURED,
                isHealthy = storagePenalty <= 4
            )
        }

        // 5. NETWORK READINESS (Max 10 pts — never claims game-specific ping)
        val netMax = 10
        val networkAssessment: NetworkIntelligenceAssessment
        val netFactor: HealthScoreFactor

        when {
            !netStats.isConnected -> {
                networkAssessment = NetworkIntelligenceAssessment(
                    isConnected = false,
                    connectionType = netStats.connectionType.ifBlank { "Offline" },
                    wifiBandLabel = null,
                    gatewayPingMs = -1,
                    jitterMs = 0,
                    packetLossPercent = 0,
                    timeoutCount = 0,
                    measurementKind = MeasurementKind.MEASURED,
                    summary = "Offline — local games unaffected; online multiplayer unavailable."
                )
                netFactor = HealthScoreFactor(
                    id = "network",
                    category = "Connectivity",
                    title = "Gateway Network Stability",
                    earnedPoints = 4,
                    maxPoints = netMax,
                    penaltyPoints = 6,
                    statusText = "Offline",
                    detail = networkAssessment.summary,
                    measurementKind = MeasurementKind.MEASURED,
                    isHealthy = false
                )
            }
            netStats.pingMs < 0 -> {
                val band = if (netStats.wifiBandLabel != null) " (${netStats.wifiBandLabel})" else ""
                val summary = "${netStats.connectionType}$band active — gateway probe not run yet."
                networkAssessment = NetworkIntelligenceAssessment(
                    isConnected = true,
                    connectionType = netStats.connectionType,
                    wifiBandLabel = netStats.wifiBandLabel,
                    gatewayPingMs = -1,
                    jitterMs = netStats.jitterMs,
                    packetLossPercent = netStats.packetLossPercent,
                    timeoutCount = netStats.timeoutCount,
                    measurementKind = MeasurementKind.UNAVAILABLE,
                    summary = summary
                )
                netFactor = HealthScoreFactor(
                    id = "network",
                    category = "Connectivity",
                    title = "Gateway Network Stability",
                    earnedPoints = 7,
                    maxPoints = netMax,
                    penaltyPoints = 3,
                    statusText = "${netStats.connectionType}$band (Untested)",
                    detail = "$summary ${networkAssessment.scopeNote}",
                    measurementKind = MeasurementKind.UNAVAILABLE,
                    isHealthy = true
                )
            }
            else -> {
                var netPenalty = 0
                netPenalty += when {
                    netStats.packetLossPercent >= 20 || netStats.timeoutCount >= 2 -> 6
                    netStats.packetLossPercent > 0 || netStats.timeoutCount > 0 -> 3
                    else -> 0
                }
                netPenalty += when {
                    netStats.jitterMs > 30 -> 3
                    netStats.jitterMs > 15 -> 1
                    else -> 0
                }
                netPenalty += when {
                    netStats.pingMs > 120 -> 3
                    netStats.pingMs > 75 -> 1
                    else -> 0
                }
                val clampedNetPenalty = netPenalty.coerceIn(0, netMax)
                val earned = (netMax - clampedNetPenalty).coerceIn(0, netMax)
                val band = if (netStats.wifiBandLabel != null) " ${netStats.wifiBandLabel}" else ""
                val summary = "${netStats.connectionType}$band • Gateway ${netStats.pingMs}ms, Jitter ${netStats.jitterMs}ms, Loss ${netStats.packetLossPercent}%"
                networkAssessment = NetworkIntelligenceAssessment(
                    isConnected = true,
                    connectionType = netStats.connectionType,
                    wifiBandLabel = netStats.wifiBandLabel,
                    gatewayPingMs = netStats.pingMs,
                    jitterMs = netStats.jitterMs,
                    packetLossPercent = netStats.packetLossPercent,
                    timeoutCount = netStats.timeoutCount,
                    measurementKind = MeasurementKind.MEASURED,
                    summary = summary
                )
                netFactor = HealthScoreFactor(
                    id = "network",
                    category = "Connectivity",
                    title = "Gateway Network Stability",
                    earnedPoints = earned,
                    maxPoints = netMax,
                    penaltyPoints = clampedNetPenalty,
                    statusText = "GW ${netStats.pingMs}ms ±${netStats.jitterMs}ms",
                    detail = "$summary. ${networkAssessment.scopeNote}",
                    measurementKind = MeasurementKind.MEASURED,
                    isHealthy = clampedNetPenalty <= 2
                )
            }
        }

        val factors = listOf(thermalFactor, batteryFactor, ramFactor, storageFactor, netFactor)
        val totalScore = factors.sumOf { it.earnedPoints }.coerceIn(0, 100)

        val tier = when {
            totalScore >= 85 && protectionStatus.overallSeverity != ProtectionSeverity.CRITICAL -> DeviceConditionTier.OPTIMAL
            totalScore >= 68 && protectionStatus.overallSeverity != ProtectionSeverity.CRITICAL -> DeviceConditionTier.GOOD
            totalScore >= 45 -> DeviceConditionTier.CAUTION
            else -> DeviceConditionTier.CONSTRAINED
        }

        val headline = when (tier) {
            DeviceConditionTier.OPTIMAL -> "Device Conditions Optimal ($totalScore/100)"
            DeviceConditionTier.GOOD -> "Stable Gaming Conditions ($totalScore/100)"
            DeviceConditionTier.CAUTION -> "Thermal or Resource Caution ($totalScore/100)"
            DeviceConditionTier.CONSTRAINED -> "Constrained Conditions ($totalScore/100)"
        }

        // Evaluate PerformanceAdvisorEngine once per cycle (fpsAvailable=false superset) and reuse
        val evaluatedAdvisorRules = precomputedAdvisorRules ?: PerformanceAdvisorEngine.evaluateAllRules(
            stats = stats,
            netStats = netStats,
            fpsAvailable = false,
            dismissedRuleIds = emptySet()
        )
        val recommendations = buildActionableRecommendations(
            stats = stats,
            netStats = netStats,
            drainEstimate = drainEstimate,
            missingSensors = missingSensors,
            advisorRules = evaluatedAdvisorRules.filter { it.ruleId != PerformanceAdvisorEngine.RULE_FPS_UNAVAILABLE_SANDBOX }
        )

        return DeviceHealthReport(
            score = totalScore,
            conditionTier = tier,
            summaryHeadline = headline,
            factors = factors,
            thermalAssessment = thermalAssessment,
            batteryDrain = drainEstimate,
            memoryAssessment = memoryAssessment,
            storageAssessment = storageAssessment,
            networkAssessment = networkAssessment,
            missingSensors = missingSensors.distinct(),
            recommendations = recommendations,
            protectionStatus = protectionStatus,
            evaluatedAtMs = evaluatedAtMs,
            evaluatedAdvisorRules = evaluatedAdvisorRules
        )
    }

    private fun buildActionableRecommendations(
        stats: DeviceStats,
        netStats: NetworkStats,
        drainEstimate: BatteryDrainEstimate,
        missingSensors: List<String>,
        advisorRules: List<AdvisorRecommendation>
    ): List<SmartDeviceRecommendation> {
        val list = mutableListOf<SmartDeviceRecommendation>()

        for (rule in advisorRules) {
            val priority = when (rule.severity) {
                RuleSeverity.CRITICAL -> IntelligencePriority.CRITICAL
                RuleSeverity.WARNING -> IntelligencePriority.WARNING
                RuleSeverity.INFO -> IntelligencePriority.INFO
            }
            val kind = if (rule.confidenceLabel.contains("ESTIMATE", ignoreCase = true)) {
                MeasurementKind.ESTIMATED
            } else {
                MeasurementKind.MEASURED
            }
            list.add(
                SmartDeviceRecommendation(
                    id = rule.ruleId,
                    category = when (rule.ruleId) {
                        PerformanceAdvisorEngine.RULE_THERMAL_THROTTLE,
                        PerformanceAdvisorEngine.RULE_CHARGING_HIGH_TEMP,
                        PerformanceAdvisorEngine.RULE_HIGH_BATTERY_TEMP -> "Thermals"
                        PerformanceAdvisorEngine.RULE_LOW_BATTERY_GAMING,
                        PerformanceAdvisorEngine.RULE_HIGH_REFRESH_RATE_POWER -> "Battery"
                        PerformanceAdvisorEngine.RULE_HIGH_MEMORY_PRESSURE -> "RAM"
                        PerformanceAdvisorEngine.RULE_LOW_STORAGE -> "Storage"
                        PerformanceAdvisorEngine.RULE_UNSTABLE_NETWORK_JITTER -> "Connectivity"
                        else -> "System"
                    },
                    title = rule.title,
                    reason = rule.measuredFact,
                    action = rule.suggestedAction,
                    priority = priority,
                    measurementKind = kind
                )
            )
        }

        if (stats.isPowerSaveMode) {
            list.add(
                SmartDeviceRecommendation(
                    id = "REC_POWER_SAVER",
                    category = "Battery",
                    title = "System Battery Saver Active",
                    reason = "Android PowerManager reports Battery Saver is turned on.",
                    action = "Disable System Battery Saver only when battery is above 25% if higher display refresh rate is preferred.",
                    priority = IntelligencePriority.INFO,
                    measurementKind = MeasurementKind.MEASURED
                )
            )
        }

        if (drainEstimate.hasEstimate && drainEstimate.drainPercentPerHour != null && drainEstimate.drainPercentPerHour >= 22f) {
            list.add(
                SmartDeviceRecommendation(
                    id = "REC_HIGH_BATTERY_DRAIN",
                    category = "Battery",
                    title = "Elevated Battery Drain Rate",
                    reason = drainEstimate.summaryText,
                    action = "Lower screen brightness or cap in-game frame rate if you need longer unplugged playtime.",
                    priority = IntelligencePriority.WARNING,
                    measurementKind = MeasurementKind.ESTIMATED
                )
            )
        }

        if (netStats.isConnected && netStats.wifiBandLabel == "2.4 GHz") {
            list.add(
                SmartDeviceRecommendation(
                    id = "REC_WIFI_24GHZ",
                    category = "Connectivity",
                    title = "2.4 GHz Wi-Fi Band Detected",
                    reason = "Wi-Fi frequency indicates 2.4 GHz, which is prone to Bluetooth/neighbor channel interference.",
                    action = "Switch to 5 GHz or 6 GHz Wi-Fi if your router supports it for steadier gateway packet pacing.",
                    priority = IntelligencePriority.INFO,
                    measurementKind = MeasurementKind.MEASURED
                )
            )
        }

        if (missingSensors.isNotEmpty()) {
            list.add(
                SmartDeviceRecommendation(
                    id = "REC_MISSING_SENSORS",
                    category = "Telemetry",
                    title = "Partial Sensor Availability",
                    reason = "Unavailable sensors: ${missingSensors.joinToString(", ")}.",
                    action = "ZeroX Boost keeps unavailable metrics unverified instead of estimating fake hardware values.",
                    priority = IntelligencePriority.INFO,
                    measurementKind = MeasurementKind.UNAVAILABLE
                )
            )
        }

        return list
    }

    private fun readBatteryCurrentMaSafely(context: Context): Int? {
        return try {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return null
            val currentProp = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            if (currentProp != 0 && currentProp != Int.MIN_VALUE && currentProp != Int.MAX_VALUE) {
                if (kotlin.math.abs(currentProp) > 10_000) currentProp / 1000 else currentProp
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureHistoryLoadedLocked(context: Context?) {
        if (historyLoadedFromPrefs || context == null) return
        historyLoadedFromPrefs = true
        try {
            val raw = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_BATTERY_SAMPLES, null) ?: return
            val parsed = raw.split(";")
                .mapNotNull { entry ->
                    val parts = entry.split(",")
                    if (parts.size < 3) return@mapNotNull null
                    val ts = parts[0].toLongOrNull() ?: return@mapNotNull null
                    val lvl = parts[1].toIntOrNull() ?: return@mapNotNull null
                    val chg = parts[2] == "1"
                    val temp = parts.getOrNull(3)?.toFloatOrNull() ?: 0f
                    BatterySample(ts, lvl, chg, temp)
                }
                .sortedBy { it.timestampMs }
                .takeLast(MAX_HISTORY_SAMPLES)
            batteryHistory.clear()
            batteryHistory.addAll(parsed)
        } catch (_: Exception) {}
    }

    private fun persistHistoryLocked(context: Context?) {
        if (context == null) return
        try {
            val serialized = batteryHistory.takeLast(MAX_HISTORY_SAMPLES).joinToString(";") { s ->
                "${s.timestampMs},${s.levelPercent},${if (s.isCharging) "1" else "0"},${s.batteryTempC}"
            }
            if (serialized == lastPersistedSerialized) return
            lastPersistedSerialized = serialized
            batteryPrefsWriteCountForTesting++
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_BATTERY_SAMPLES, serialized)
                .apply()
        } catch (_: Exception) {}
    }
}
