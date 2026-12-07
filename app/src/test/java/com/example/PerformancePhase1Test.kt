package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceMonitor
import com.example.data.DeviceStats
import com.example.data.GamingProtectionEngine
import com.example.smartgaming.SmartGamingManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PerformancePhase1Test {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DeviceMonitor.invalidateCache()
        DeviceMonitor.thermalHeadroomFetchCountForTesting = 0
        DeviceMonitor.statsFetchCountForTesting = 0
        GamingProtectionEngine.evaluateCountForTesting = 0
    }

    @Test
    fun `getDeviceStatsCached skips thermal headroom HAL when includeThermalHeadroom is false`() {
        val stats = DeviceMonitor.getDeviceStatsCached(
            context = context,
            maxAgeMs = 5_000L,
            includeThermalHeadroom = false
        )

        assertEquals(0, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(1, DeviceMonitor.statsFetchCountForTesting)
        assertFalse(stats.isThermalHeadroomSupported)
        assertEquals(-1f, stats.thermalHeadroom)
    }

    @Test
    fun `getDeviceStatsCached reuses minimal cache for repeated minimal callers`() {
        val first = DeviceMonitor.getDeviceStatsCached(
            context = context,
            maxAgeMs = 10_000L,
            includeThermalHeadroom = false
        )
        val second = DeviceMonitor.getDeviceStatsCached(
            context = context,
            maxAgeMs = 10_000L,
            includeThermalHeadroom = false
        )

        assertSame(first, second)
        assertEquals(1, DeviceMonitor.statsFetchCountForTesting)
        assertEquals(0, DeviceMonitor.thermalHeadroomFetchCountForTesting)
    }

    @Test
    fun `getDeviceStatsCached upgrades minimal cache when full headroom snapshot is requested`() {
        DeviceMonitor.getDeviceStatsCached(
            context = context,
            maxAgeMs = 10_000L,
            includeThermalHeadroom = false
        )
        assertEquals(0, DeviceMonitor.thermalHeadroomFetchCountForTesting)

        DeviceMonitor.getDeviceStatsCached(
            context = context,
            maxAgeMs = 10_000L,
            includeThermalHeadroom = true
        )
        assertEquals(2, DeviceMonitor.statsFetchCountForTesting)
        assertEquals(1, DeviceMonitor.thermalHeadroomFetchCountForTesting)
    }

    @Test
    fun `getDeviceStatsCached reuses full cache for minimal caller within TTL`() {
        val full = DeviceMonitor.getDeviceStatsCached(
            context = context,
            maxAgeMs = 10_000L,
            includeThermalHeadroom = true
        )
        val minimal = DeviceMonitor.getDeviceStatsCached(
            context = context,
            maxAgeMs = 10_000L,
            includeThermalHeadroom = false
        )

        assertSame(full, minimal)
        assertEquals(1, DeviceMonitor.statsFetchCountForTesting)
        assertEquals(1, DeviceMonitor.thermalHeadroomFetchCountForTesting)
    }

    @Test
    fun `updateSessionTelemetry avoids duplicate evaluation when precomputedProtection is supplied`() {
        val sample = DeviceStats(
            batteryLevelPercent = 52,
            batteryTemperatureC = 36.5f,
            availableMemoryGb = 1.8f,
            totalMemoryGb = 4.0f
        )

        val precomputed = GamingProtectionEngine.evaluate(
            stats = sample,
            sessionSeconds = 120,
            longSessionThresholdMinutes = 45
        )
        assertEquals(1, GamingProtectionEngine.evaluateCountForTesting)

        SmartGamingManager.updateSessionTelemetry(
            stats = sample,
            sessionSeconds = 120,
            longSessionReminderMinutes = 45,
            precomputedProtection = precomputed
        )

        assertEquals(1, GamingProtectionEngine.evaluateCountForTesting)
        assertEquals(precomputed, SmartGamingManager.autopilotState.value.protectionStatus)
        assertEquals(120, SmartGamingManager.autopilotState.value.sessionDurationSeconds)
    }

    @Test
    fun `updateSessionTelemetry still evaluates protection when precomputedProtection is null`() {
        val sample = DeviceStats(
            batteryLevelPercent = 24,
            batteryTemperatureC = 39.0f,
            isPowerSaveMode = true
        )

        SmartGamingManager.updateSessionTelemetry(
            stats = sample,
            sessionSeconds = 60,
            longSessionReminderMinutes = 45
        )

        assertEquals(1, GamingProtectionEngine.evaluateCountForTesting)
        assertEquals(24, SmartGamingManager.autopilotState.value.batteryLevel)
    }
}
