package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class OverheadMetricProvenance(val badgeLabel: String) {
    MEASURED("Measured"),
    ESTIMATED("Estimated"),
    UNAVAILABLE("Unavailable")
}

data class WorkloadCounterSnapshot(
    val refreshStatsExecutions: Int = 0,
    val refreshStatsCoalescedSkips: Int = 0,
    val gyroSensorEventsReceived: Long = 0L,
    val gyroStateEmissions: Long = 0L,
    val gyroThrottledSkips: Long = 0L,
    val overlayPollIterations: Long = 0L,
    val overlayThermalReuseSkips: Long = 0L,
    val overlayNotificationUpdates: Long = 0L,
    val overlayNotificationSkips: Long = 0L,
    val dbBatchedProfileTransactions: Long = 0L,
    val lowEndBackdropBitmapsSkipped: Long = 0L
)

/**
 * Lightweight lock-free operational counters tracking ZeroX Boost's own runtime work
 * without allocating objects in hot paths.
 */
object ZeroXWorkloadCounters {
    val refreshStatsExecutions = AtomicInteger(0)
    val refreshStatsCoalescedSkips = AtomicInteger(0)
    val gyroSensorEventsReceived = AtomicLong(0L)
    val gyroStateEmissions = AtomicLong(0L)
    val gyroThrottledSkips = AtomicLong(0L)
    val overlayPollIterations = AtomicLong(0L)
    val overlayThermalReuseSkips = AtomicLong(0L)
    val overlayNotificationUpdates = AtomicLong(0L)
    val overlayNotificationSkips = AtomicLong(0L)
    val dbBatchedProfileTransactions = AtomicLong(0L)
    val lowEndBackdropBitmapsSkipped = AtomicLong(0L)

    fun snapshot(): WorkloadCounterSnapshot = WorkloadCounterSnapshot(
        refreshStatsExecutions = refreshStatsExecutions.get(),
        refreshStatsCoalescedSkips = refreshStatsCoalescedSkips.get(),
        gyroSensorEventsReceived = gyroSensorEventsReceived.get(),
        gyroStateEmissions = gyroStateEmissions.get(),
        gyroThrottledSkips = gyroThrottledSkips.get(),
        overlayPollIterations = overlayPollIterations.get(),
        overlayThermalReuseSkips = overlayThermalReuseSkips.get(),
        overlayNotificationUpdates = overlayNotificationUpdates.get(),
        overlayNotificationSkips = overlayNotificationSkips.get(),
        dbBatchedProfileTransactions = dbBatchedProfileTransactions.get(),
        lowEndBackdropBitmapsSkipped = lowEndBackdropBitmapsSkipped.get()
    )

    @VisibleForTesting
    internal fun reset() {
        refreshStatsExecutions.set(0)
        refreshStatsCoalescedSkips.set(0)
        gyroSensorEventsReceived.set(0L)
        gyroStateEmissions.set(0L)
        gyroThrottledSkips.set(0L)
        overlayPollIterations.set(0L)
        overlayThermalReuseSkips.set(0L)
        overlayNotificationUpdates.set(0L)
        overlayNotificationSkips.set(0L)
        dbBatchedProfileTransactions.set(0L)
        lowEndBackdropBitmapsSkipped.set(0L)
    }
}

data class ProcessResourceSnapshot(
    val javaHeapUsedKb: Long,
    val javaHeapMaxKb: Long,
    val nativeHeapAllocatedKb: Long,
    val processTotalPssKb: Int?,
    val processElapsedCpuMs: Long,
    val threadCpuNanos: Long,
    val wallClockNanos: Long,
    val pssProvenance: OverheadMetricProvenance
)

data class SelfOverheadBenchmarkReport(
    val beforeSnapshot: ProcessResourceSnapshot,
    val afterSnapshot: ProcessResourceSnapshot,
    val benchmarkDurationMs: Float,
    val threadCpuTimeDeltaMs: Float,
    val processCpuDeltaMs: Long,
    val javaHeapDeltaKb: Long,
    val nativeHeapDeltaKb: Long,
    val workloadCounters: WorkloadCounterSnapshot,
    val lowEndModeState: LowEndModeState,
    val cpuAndWallProvenance: OverheadMetricProvenance = OverheadMetricProvenance.MEASURED,
    val heapProvenance: OverheadMetricProvenance = OverheadMetricProvenance.MEASURED,
    val batteryImpactProvenance: OverheadMetricProvenance = OverheadMetricProvenance.ESTIMATED,
    val batteryImpactSummary: String,
    val honestyNote: String = "Measured using Runtime, Debug.getNativeHeapAllocatedSize, Debug.MemoryInfo, Process.getElapsedCpuTime, Debug.threadCpuTimeNanos, and SystemClock.elapsedRealtimeNanos. Battery savings percentages are never fabricated."
)

/**
 * Internal engineering self-benchmark utility measuring ZeroX Boost's own heap, native memory,
 * CPU time, wall-clock latency, and live subsystem workload counters using standard Android APIs.
 */
object ZeroXSelfBenchmarkEngine {

    private val _lastReport = MutableStateFlow<SelfOverheadBenchmarkReport?>(null)
    val lastReport: StateFlow<SelfOverheadBenchmarkReport?> = _lastReport.asStateFlow()

    fun captureProcessSnapshot(context: Context): ProcessResourceSnapshot {
        val runtime = Runtime.getRuntime()
        val javaUsedKb = ((runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)) / 1024L
        val javaMaxKb = (runtime.maxMemory().coerceAtLeast(0L)) / 1024L
        val nativeAllocatedKb = (Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L)) / 1024L

        val pssKb: Int? = try {
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val procPss = am?.getProcessMemoryInfo(intArrayOf(Process.myPid()))?.firstOrNull()?.totalPss
            if (procPss != null && procPss > 0) {
                procPss
            } else {
                val dbgInfo = Debug.MemoryInfo()
                Debug.getMemoryInfo(dbgInfo)
                dbgInfo.totalPss.takeIf { it > 0 }
            }
        } catch (_: Throwable) {
            null
        }

        val elapsedCpuMs = try {
            Process.getElapsedCpuTime()
        } catch (_: Throwable) {
            0L
        }
        val threadCpu = try {
            Debug.threadCpuTimeNanos().coerceAtLeast(0L)
        } catch (_: Throwable) {
            0L
        }
        val wallNanos = SystemClock.elapsedRealtimeNanos()

        return ProcessResourceSnapshot(
            javaHeapUsedKb = javaUsedKb,
            javaHeapMaxKb = javaMaxKb,
            nativeHeapAllocatedKb = nativeAllocatedKb,
            processTotalPssKb = pssKb,
            processElapsedCpuMs = elapsedCpuMs,
            threadCpuNanos = threadCpu,
            wallClockNanos = wallNanos,
            pssProvenance = if (pssKb != null) OverheadMetricProvenance.MEASURED else OverheadMetricProvenance.UNAVAILABLE
        )
    }

    fun runSelfBenchmark(
        context: Context,
        deviceStatsOverride: DeviceStats? = null
    ): SelfOverheadBenchmarkReport {
        val appContext = context.applicationContext
        val before = captureProcessSnapshot(appContext)

        // Representative ZeroX telemetry + policy + intelligence evaluation cycle
        val stats = deviceStatsOverride ?: DeviceMonitor.getDeviceStatsCached(
            context = appContext,
            maxAgeMs = 5_000L,
            includeThermalHeadroom = false
        )
        val thermal = ThermalMonitor.getThermalSnapshot(appContext, preFetchedStats = stats)
        val profile = DeviceCapabilityProbe.getCachedProfile()
        val lowEnd = LowEndModeManager.refresh(
            context = appContext,
            capabilityProfile = profile,
            deviceStats = stats
        )
        AdaptivePolicyEngine.evaluate(
            capabilityProfile = profile,
            thermalSnapshot = thermal,
            isLowMemory = stats.isLowMemory,
            availableRamGb = stats.availableMemoryGb.toDouble(),
            isSessionActive = false,
            isHudExpanded = false,
            isReducedMotionActive = lowEnd.reduceAnimations,
            lowEndModeActive = lowEnd.isActive
        )
        GamingProtectionEngine.evaluate(stats = stats, sessionSeconds = 0, longSessionThresholdMinutes = 45)
        if (profile != null) {
            ZeroXDeviceIqEngine.evaluate(profile = profile, stats = stats, thermalSnapshot = thermal)
        }

        val after = captureProcessSnapshot(appContext)
        val wallDeltaMs = ((after.wallClockNanos - before.wallClockNanos).coerceAtLeast(0L)) / 1_000_000f
        val threadCpuDeltaMs = ((after.threadCpuNanos - before.threadCpuNanos).coerceAtLeast(0L)) / 1_000_000f
        val procCpuDeltaMs = (after.processElapsedCpuMs - before.processElapsedCpuMs).coerceAtLeast(0L)
        val javaHeapDeltaKb = after.javaHeapUsedKb - before.javaHeapUsedKb
        val nativeHeapDeltaKb = after.nativeHeapAllocatedKb - before.nativeHeapAllocatedKb

        val batteryNote = if (lowEnd.isActive) {
            String.format(
                Locale.US,
                "Low-End Mode extends idle polling to %ds and pauses animations/large backdrop decodes (estimated workload reduction; OS battery mAh draw is unavailable without privileged power profiler).",
                lowEnd.telemetryPollingIntervalMs / 1000L
            )
        } else {
            String.format(
                Locale.US,
                "Standard mode active (%ds poll cadence when HUD expanded; collapsed HUD & background screens remain suspended).",
                lowEnd.telemetryPollingIntervalMs / 1000L
            )
        }

        val report = SelfOverheadBenchmarkReport(
            beforeSnapshot = before,
            afterSnapshot = after,
            benchmarkDurationMs = wallDeltaMs,
            threadCpuTimeDeltaMs = threadCpuDeltaMs,
            processCpuDeltaMs = procCpuDeltaMs,
            javaHeapDeltaKb = javaHeapDeltaKb,
            nativeHeapDeltaKb = nativeHeapDeltaKb,
            workloadCounters = ZeroXWorkloadCounters.snapshot(),
            lowEndModeState = lowEnd,
            batteryImpactSummary = batteryNote
        )
        _lastReport.value = report
        return report
    }

    @VisibleForTesting
    internal fun resetForTesting() {
        _lastReport.value = null
        ZeroXWorkloadCounters.reset()
    }
}
