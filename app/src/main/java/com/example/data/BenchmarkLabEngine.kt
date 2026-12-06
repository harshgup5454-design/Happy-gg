package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.yield
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

enum class WorkloadType(val displayName: String, val description: String) {
    CPU_MATH("CPU Floating-Point & Math Workload", "Measures core arithmetic throughput using repeatable prime number and vector calculations."),
    MEMORY_BANDWIDTH("Memory Allocation & Bandwidth", "Allocates safe memory buffers, tests read/write throughput, and verifies immediate release."),
    GRAPHICS_CANVAS("App UI Canvas Rendering Benchmark", "Measures ZeroX Boost internal UI canvas draw loop render times (Strictly App UI, not game FPS).")
}

data class BenchmarkLabRunResult(
    val id: String,
    val timestamp: Long,
    val deviceModel: String,
    val androidVersion: String,
    val workloadType: String,
    val durationMs: Long,
    val scoreOrOpsPerSec: Double, // e.g. MFLOPS or MB/s or FPS render speed
    val startBatteryTempC: Float,
    val peakBatteryTempC: Float,
    val startThermalStatus: String,
    val peakThermalStatus: String,
    val detailsSummary: String,
    val wasAbortedDueToThermal: Boolean
) {
    fun toEntity(): BenchmarkLabResultEntity = BenchmarkLabResultEntity(
        id = id,
        timestamp = timestamp,
        deviceModel = deviceModel,
        androidVersion = androidVersion,
        workloadType = workloadType,
        durationMs = durationMs,
        scoreOrOpsPerSec = scoreOrOpsPerSec,
        startBatteryTempC = startBatteryTempC,
        peakBatteryTempC = peakBatteryTempC,
        startThermalStatus = startThermalStatus,
        peakThermalStatus = peakThermalStatus,
        detailsSummary = detailsSummary,
        wasAbortedDueToThermal = wasAbortedDueToThermal
    )

    companion object {
        fun fromEntity(entity: BenchmarkLabResultEntity): BenchmarkLabRunResult = BenchmarkLabRunResult(
            id = entity.id,
            timestamp = entity.timestamp,
            deviceModel = entity.deviceModel,
            androidVersion = entity.androidVersion,
            workloadType = entity.workloadType,
            durationMs = entity.durationMs,
            scoreOrOpsPerSec = entity.scoreOrOpsPerSec,
            startBatteryTempC = entity.startBatteryTempC,
            peakBatteryTempC = entity.peakBatteryTempC,
            startThermalStatus = entity.startThermalStatus,
            peakThermalStatus = entity.peakThermalStatus,
            detailsSummary = entity.detailsSummary,
            wasAbortedDueToThermal = entity.wasAbortedDueToThermal
        )
    }
}

object BenchmarkLabEngine {

    private fun checkThermalSafety(stats: DeviceStats): Pair<Boolean, String> {
        if (stats.powerManagerThermalStatusCode >= 2) {
            return Pair(true, "Aborted: Android PowerManager reported thermal throttling (${stats.powerManagerThermalStatus}).")
        }
        if (stats.batteryTemperatureC >= 42.0f) {
            return Pair(true, "Aborted: Battery temperature reached ${stats.batteryTemperatureC}°C (exceeds safe 42°C threshold).")
        }
        return Pair(false, "Normal")
    }

    private fun checkThermalSafety(context: Context): Pair<Boolean, String> =
        checkThermalSafety(DeviceMonitor.getDeviceStats(context))

    private fun monotonicMs(): Long = System.nanoTime() / 1_000_000L

    @androidx.annotation.VisibleForTesting
    internal fun computeOpsPerSec(operationsCount: Long, elapsedMs: Long): Double {
        if (operationsCount <= 0L) return 0.0
        val safeMs = elapsedMs.coerceAtLeast(1L)
        return operationsCount.toDouble() / (safeMs.toDouble() / 1000.0)
    }

    @androidx.annotation.VisibleForTesting
    internal fun computeEffectiveCanvasFps(framesRendered: Long, totalFrameTimeNs: Long): Double {
        if (framesRendered <= 0L || totalFrameTimeNs <= 0L) return 0.0
        val avgFrameTimeMs = (totalFrameTimeNs.toDouble() / framesRendered.toDouble()) / 1_000_000.0
        return if (avgFrameTimeMs > 0.0) 1000.0 / avgFrameTimeMs else 0.0
    }

    suspend fun runCpuBenchmark(
        context: Context,
        onProgress: (Float) -> Unit,
        onTelemetryUpdate: (Float, String) -> Unit
    ): BenchmarkLabRunResult {
        val startTime = SystemClock.elapsedRealtime()
        val initialStats = DeviceMonitor.getDeviceStats(context)
        var peakTemp = initialStats.batteryTemperatureC
        var thermalStatus = initialStats.powerManagerThermalStatus

        val (isUnsafe, unsafeReason) = checkThermalSafety(initialStats)
        if (isUnsafe) {
            val duration = SystemClock.elapsedRealtime() - startTime
            return BenchmarkLabRunResult(
                id = "bench_cpu_${System.currentTimeMillis()}",
                timestamp = System.currentTimeMillis(),
                deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
                androidVersion = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                workloadType = WorkloadType.CPU_MATH.displayName,
                durationMs = duration,
                scoreOrOpsPerSec = 0.0,
                startBatteryTempC = initialStats.batteryTemperatureC,
                peakBatteryTempC = peakTemp,
                startThermalStatus = initialStats.powerManagerThermalStatus,
                peakThermalStatus = thermalStatus,
                detailsSummary = unsafeReason,
                wasAbortedDueToThermal = true
            )
        }

        val testDurationMs = 3000L // 3 seconds controlled workload
        val loopStartTime = monotonicMs()
        var operationsCount = 0L

        while (monotonicMs() - loopStartTime < testDurationMs) {
            if (!coroutineContext.isActive) break
            
            // Repeatable CPU math calculation (prime / sqrt / vector loop)
            var acc = 0.0
            for (i in 1..2500) {
                acc += sqrt(i.toDouble()) * (i % 7)
            }
            operationsCount += 2500L

            val elapsed = (monotonicMs() - loopStartTime).coerceAtLeast(0L)
            val progress = (elapsed.toFloat() / testDurationMs.toFloat()).coerceIn(0f, 1f)
            onProgress(progress)

            if (operationsCount % 25000L == 0L) {
                val currentStats = DeviceMonitor.getDeviceStats(context)
                if (currentStats.batteryTemperatureC > peakTemp) peakTemp = currentStats.batteryTemperatureC
                thermalStatus = currentStats.powerManagerThermalStatus
                onTelemetryUpdate(currentStats.batteryTemperatureC, thermalStatus)

                val (unsafe, reason) = checkThermalSafety(currentStats)
                if (unsafe) {
                    val abortDuration = (monotonicMs() - loopStartTime).coerceAtLeast(1L)
                    return BenchmarkLabRunResult(
                        id = "bench_cpu_${System.currentTimeMillis()}",
                        timestamp = System.currentTimeMillis(),
                        deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
                        androidVersion = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                        workloadType = WorkloadType.CPU_MATH.displayName,
                        durationMs = abortDuration,
                        scoreOrOpsPerSec = computeOpsPerSec(operationsCount, elapsed),
                        startBatteryTempC = initialStats.batteryTemperatureC,
                        peakBatteryTempC = peakTemp,
                        startThermalStatus = initialStats.powerManagerThermalStatus,
                        peakThermalStatus = thermalStatus,
                        detailsSummary = reason,
                        wasAbortedDueToThermal = true
                    )
                }
            }
            delay(1L)
        }

        val totalDuration = (monotonicMs() - loopStartTime).coerceAtLeast(1L)
        val opsPerSec = computeOpsPerSec(operationsCount, totalDuration)

        return BenchmarkLabRunResult(
            id = "bench_cpu_${System.currentTimeMillis()}",
            timestamp = System.currentTimeMillis(),
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
            workloadType = WorkloadType.CPU_MATH.displayName,
            durationMs = totalDuration,
            scoreOrOpsPerSec = opsPerSec,
            startBatteryTempC = initialStats.batteryTemperatureC,
            peakBatteryTempC = peakTemp,
            startThermalStatus = initialStats.powerManagerThermalStatus,
            peakThermalStatus = thermalStatus,
            detailsSummary = "Completed ${operationsCount} arithmetic operations successfully at ${String.format(java.util.Locale.US, "%.1f", opsPerSec / 1000.0)}k ops/sec. Thermal status remained stable.",
            wasAbortedDueToThermal = false
        )
    }

    suspend fun runMemoryBenchmark(
        context: Context,
        onProgress: (Float) -> Unit,
        onTelemetryUpdate: (Float, String) -> Unit
    ): BenchmarkLabRunResult {
        val startTime = SystemClock.elapsedRealtime()
        val initialStats = DeviceMonitor.getDeviceStats(context)
        var peakTemp = initialStats.batteryTemperatureC
        var thermalStatus = initialStats.powerManagerThermalStatus

        val (isUnsafe, unsafeReason) = checkThermalSafety(context)
        if (isUnsafe) {
            return BenchmarkLabRunResult(
                id = "bench_mem_${System.currentTimeMillis()}",
                timestamp = System.currentTimeMillis(),
                deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
                androidVersion = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                workloadType = WorkloadType.MEMORY_BANDWIDTH.displayName,
                durationMs = SystemClock.elapsedRealtime() - startTime,
                scoreOrOpsPerSec = 0.0,
                startBatteryTempC = initialStats.batteryTemperatureC,
                peakBatteryTempC = peakTemp,
                startThermalStatus = initialStats.powerManagerThermalStatus,
                peakThermalStatus = thermalStatus,
                detailsSummary = unsafeReason,
                wasAbortedDueToThermal = true
            )
        }

        var totalBytesProcessed = 0L
        var bandwidthScore = 0.0
        var allocationSuccessful = true

        try {
            onProgress(0.15f)
            val runtime = Runtime.getRuntime()
            val usedHeap = runtime.totalMemory() - runtime.freeMemory()
            val availHeap = (runtime.maxMemory() - usedHeap).coerceAtLeast(1024L * 1024L)
            // Keep peak allocation small (at most 1 MB or 10% of available heap, whichever is smaller)
            val maxBudgetBytes = (availHeap / 10L).coerceIn(256L * 1024L, 1024L * 1024L)
            val chunkInts = (maxBudgetBytes / 4L).toInt().coerceAtLeast(64 * 1024)
            var chunkBuffer: IntArray? = IntArray(chunkInts)
            val passes = 8
            val progressSpan = 0.75f

            val startNs = System.nanoTime()
            var checksum = 0L
            for (pass in 0 until passes) {
                val arr = chunkBuffer ?: break
                val seed = pass * 31
                for (i in 0 until chunkInts) {
                    arr[i] = i xor seed
                }
                for (i in 0 until chunkInts) {
                    checksum += arr[i]
                }
                totalBytesProcessed += chunkInts.toLong() * 4L * 2L // full write pass + full read pass
                onProgress(0.15f + progressSpan * ((pass + 1).toFloat() / passes.toFloat()))
                if (pass % 2 == 1) {
                    val sample = DeviceMonitor.getDeviceStats(context)
                    if (sample.batteryTemperatureC > peakTemp) {
                        peakTemp = sample.batteryTemperatureC
                    }
                    thermalStatus = sample.powerManagerThermalStatus
                    onTelemetryUpdate(sample.batteryTemperatureC, thermalStatus)
                    val (unsafeMid, _) = checkThermalSafety(context)
                    if (unsafeMid) break
                }
                yield()
            }
            val elapsedNs = (System.nanoTime() - startNs).coerceAtLeast(1L)
            // Prevent dead-code elimination of checksum without forcing GC
            if (checksum == Long.MIN_VALUE) {
                totalBytesProcessed += 0L
            }

            val totalTimeSec = elapsedNs.toDouble() / 1_000_000_000.0
            bandwidthScore = (totalBytesProcessed.toDouble() / (1024.0 * 1024.0)) /
                (if (totalTimeSec > 0.0) totalTimeSec else 0.001)

            // Drop reference cleanly and let ART/JVM reclaim naturally without System.gc()
            chunkBuffer = null
            onProgress(1.0f)
        } catch (_: OutOfMemoryError) {
            allocationSuccessful = false
        } catch (_: Exception) {
            allocationSuccessful = false
        }

        val totalDuration = SystemClock.elapsedRealtime() - startTime
        val currentStats = DeviceMonitor.getDeviceStats(context)

        return BenchmarkLabRunResult(
            id = "bench_mem_${System.currentTimeMillis()}",
            timestamp = System.currentTimeMillis(),
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
            workloadType = WorkloadType.MEMORY_BANDWIDTH.displayName,
            durationMs = totalDuration,
            scoreOrOpsPerSec = if (allocationSuccessful) bandwidthScore else 0.0,
            startBatteryTempC = initialStats.batteryTemperatureC,
            peakBatteryTempC = currentStats.batteryTemperatureC,
            startThermalStatus = initialStats.powerManagerThermalStatus,
            peakThermalStatus = currentStats.powerManagerThermalStatus,
            detailsSummary = if (allocationSuccessful) "Allocated safe buffer, tested read/write throughput (~${String.format(java.util.Locale.US, "%.1f", bandwidthScore)} MB/s), and released references immediately." else "Allocation handled safely without crash.",
            wasAbortedDueToThermal = false
        )
    }

    suspend fun runGraphicsCanvasBenchmark(
        context: Context,
        onProgress: (Float) -> Unit,
        onTelemetryUpdate: (Float, String) -> Unit
    ): BenchmarkLabRunResult {
        val startTime = SystemClock.elapsedRealtime()
        val initialStats = DeviceMonitor.getDeviceStats(context)
        var peakTemp = initialStats.batteryTemperatureC

        val (isUnsafe, unsafeReason) = checkThermalSafety(context)
        if (isUnsafe) {
            return BenchmarkLabRunResult(
                id = "bench_gfx_${System.currentTimeMillis()}",
                timestamp = System.currentTimeMillis(),
                deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
                androidVersion = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                workloadType = WorkloadType.GRAPHICS_CANVAS.displayName,
                durationMs = SystemClock.elapsedRealtime() - startTime,
                scoreOrOpsPerSec = 0.0,
                startBatteryTempC = initialStats.batteryTemperatureC,
                peakBatteryTempC = peakTemp,
                startThermalStatus = initialStats.powerManagerThermalStatus,
                peakThermalStatus = initialStats.powerManagerThermalStatus,
                detailsSummary = unsafeReason,
                wasAbortedDueToThermal = true
            )
        }

        // Controlled Canvas rendering workload measurement
        val width = 512
        val height = 512
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply {
            color = 0xFF00FFCC.toInt()
            isAntiAlias = true
        }

        val testDurationMs = 2500L
        val loopStart = monotonicMs()
        var framesRendered = 0L
        var totalFrameTimeNs = 0L

        try {
            while (monotonicMs() - loopStart < testDurationMs) {
                if (!coroutineContext.isActive) break
                val frameStart = System.nanoTime()

                canvas.drawColor(0xFF0F172A.toInt())
                for (i in 0..40) {
                    val cx = (i * 12f + (framesRendered % 50)) % width
                    val cy = (i * 10f) % height
                    canvas.drawCircle(cx, cy, 24f, paint)
                }

                val frameTime = (System.nanoTime() - frameStart).coerceAtLeast(0L)
                totalFrameTimeNs += frameTime
                framesRendered++

                val elapsed = (monotonicMs() - loopStart).coerceAtLeast(0L)
                onProgress((elapsed.toFloat() / testDurationMs.toFloat()).coerceIn(0f, 1f))
                delay(16L) // ~60fps target pacing
            }
        } finally {
            // Release bitmap resources immediately even if cancelled mid-benchmark
            if (!bitmap.isRecycled) bitmap.recycle()
        }

        val totalDuration = (monotonicMs() - loopStart).coerceAtLeast(1L)
        val avgFrameTimeMs = if (framesRendered > 0) (totalFrameTimeNs.toDouble() / framesRendered.toDouble()) / 1_000_000.0 else 0.0
        val effectiveFps = computeEffectiveCanvasFps(framesRendered, totalFrameTimeNs)
        val currentStats = DeviceMonitor.getDeviceStats(context)
        val summary = if (framesRendered == 0L) {
            "App Canvas Render Test cancelled before rendering any frames (unavailable)."
        } else {
            "App Canvas Render Test: Average frame render time ${String.format(java.util.Locale.US, "%.2f", avgFrameTimeMs)} ms (~${String.format(java.util.Locale.US, "%.1f", effectiveFps)} FPS app render speed). Note: Measures ZeroX Boost UI canvas workload only, not third-party game FPS."
        }

        return BenchmarkLabRunResult(
            id = "bench_gfx_${System.currentTimeMillis()}",
            timestamp = System.currentTimeMillis(),
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
            workloadType = WorkloadType.GRAPHICS_CANVAS.displayName,
            durationMs = totalDuration,
            scoreOrOpsPerSec = effectiveFps,
            startBatteryTempC = initialStats.batteryTemperatureC,
            peakBatteryTempC = currentStats.batteryTemperatureC,
            startThermalStatus = initialStats.powerManagerThermalStatus,
            peakThermalStatus = currentStats.powerManagerThermalStatus,
            detailsSummary = summary,
            wasAbortedDueToThermal = false
        )
    }
}
