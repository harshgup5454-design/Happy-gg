package com.example

import com.example.data.BenchmarkSessionReport
import com.example.data.BoundedSessionSnapshotBuffer
import com.example.data.TelemetrySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Gate0SnapshotDownsamplingTest {

    @Test
    fun downsamplePreservesStartEndPeakTempMinRamChronologyAndUniqueness() {
        val input = (0 until 500).map { idx ->
            val temp = when (idx) {
                342 -> 43.7f // Distinct peak battery temperature
                else -> 33.0f + (idx % 5) * 0.4f
            }
            val ram = when (idx) {
                189 -> 0.65f // Distinct minimum free RAM
                else -> 2.1f + (idx % 4) * 0.1f
            }
            TelemetrySnapshot(
                elapsedSeconds = idx * 3,
                batteryTempC = temp,
                thermalStatus = if (idx == 342) "Moderate" else "Normal",
                availRamGb = ram,
                pingMs = 35,
                jitterMs = 4,
                refreshRateHz = 60f
            )
        }

        val result = BenchmarkSessionReport.downsampleSnapshots(input, maxCount = 60)

        assertEquals(60, result.size)
        assertEquals(0, result.first().elapsedSeconds)
        assertEquals(499 * 3, result.last().elapsedSeconds)
        assertTrue("Peak temperature sample must be preserved", result.any { it.elapsedSeconds == 342 * 3 && it.batteryTempC == 43.7f })
        assertTrue("Min RAM sample must be preserved", result.any { it.elapsedSeconds == 189 * 3 && it.availRamGb == 0.65f })

        // Strictly ascending, zero duplicate timestamps
        for (i in 1 until result.size) {
            assertTrue(
                "Expected strictly ascending timestamps at $i: ${result[i - 1].elapsedSeconds} < ${result[i].elapsedSeconds}",
                result[i].elapsedSeconds > result[i - 1].elapsedSeconds
            )
        }
    }

    @Test
    fun serializeSnapshotsUsesDownsamplingAcrossFullLongSession() {
        val input = (0 until 200).map { idx ->
            TelemetrySnapshot(
                elapsedSeconds = idx * 10,
                batteryTempC = if (idx == 180) 41.2f else 35.0f,
                thermalStatus = "Normal",
                availRamGb = 2.0f,
                pingMs = 40,
                jitterMs = 5,
                refreshRateHz = 60f
            )
        }

        val encoded = BenchmarkSessionReport.serializeSnapshots(input)
        val decoded = BenchmarkSessionReport.deserializeSnapshots(encoded)

        assertEquals(60, decoded.size)
        assertEquals(0, decoded.first().elapsedSeconds)
        assertEquals(1990, decoded.last().elapsedSeconds)
        assertTrue(decoded.any { it.elapsedSeconds == 1800 && it.batteryTempC == 41.2f })
    }

    @Test
    fun downsampleDeduplicatesIdenticalTimestampsKeepingPeak() {
        val input = listOf(
            TelemetrySnapshot(0, 32.0f, "Normal", 2.5f, 30, 2, 60f),
            TelemetrySnapshot(10, 34.0f, "Normal", 2.2f, 30, 2, 60f),
            TelemetrySnapshot(10, 39.5f, "Light", 2.0f, 30, 2, 60f),
            TelemetrySnapshot(20, 35.0f, "Normal", 2.1f, 30, 2, 60f)
        )

        val result = BenchmarkSessionReport.downsampleSnapshots(input, maxCount = 60)
        assertEquals(3, result.size)
        assertEquals(39.5f, result[1].batteryTempC, 0.01f)
    }

    @Test
    fun boundedBufferCapsMemoryAndPreservesExactRunningStats() {
        val buffer = BoundedSessionSnapshotBuffer(maxRetained = 60, compactionThreshold = 120)
        var ramSum = 0.0
        for (i in 0 until 400) {
            val temp = if (i == 250) 44.1f else 34.0f
            val ram = if (i == 175) 0.55f else 2.5f
            ramSum += ram
            buffer.add(
                TelemetrySnapshot(
                    elapsedSeconds = i * 5,
                    batteryTempC = temp,
                    thermalStatus = if (i == 250) "Severe" else "Normal",
                    availRamGb = ram,
                    pingMs = if (i % 2 == 0) 40 else 60,
                    jitterMs = 6,
                    refreshRateHz = 60f
                )
            )
            assertTrue("In-memory buffer must stay <= 120 items", buffer.size() <= 120)
        }

        assertEquals(400, buffer.totalSamplesRecorded)
        assertEquals(34.0f, buffer.startTempC, 0.01f)
        assertEquals(44.1f, buffer.peakTempC, 0.01f)
        assertEquals("Severe", buffer.peakThermalStatus)
        assertEquals(0.55f, buffer.minRamGb ?: -1f, 0.01f)
        assertEquals((ramSum / 400.0).toFloat(), buffer.avgRamGb(), 0.001f)
        assertEquals(50, buffer.avgPingMs())
        assertEquals(6, buffer.avgJitterMs())

        val exported = buffer.exportDownsampled()
        assertEquals(60, exported.size)
        assertEquals(0, exported.first().elapsedSeconds)
        assertEquals(399 * 5, exported.last().elapsedSeconds)
        assertTrue(exported.any { it.elapsedSeconds == 250 * 5 && it.batteryTempC == 44.1f })
        assertTrue(exported.any { it.elapsedSeconds == 175 * 5 && it.availRamGb == 0.55f })
    }
}
