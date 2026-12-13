package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceMonitor
import com.example.data.ProfileType
import com.example.smartgaming.SmartGamingManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Gate0DeviceMonitorCacheTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DeviceMonitor.invalidateCache(includeStorageCache = true)
        DeviceMonitor.resetThermalHeadroomForTesting()
        DeviceMonitor.storageFetchCountForTesting = 0
    }

    @org.junit.After
    fun tearDown() {
        DeviceMonitor.resetThermalHeadroomForTesting()
        DeviceMonitor.invalidateCache(includeStorageCache = true)
    }

    @Test
    fun getDeviceStatsCachedReusesSnapshotWithin5sTtlAndCachesStatFs() {
        val first = DeviceMonitor.getDeviceStatsCached(context)
        val second = DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 5_000L)

        assertSame("Expected cached DeviceStats instance within 5s TTL", first, second)
        assertEquals("StatFs should run only once within 5-minute TTL", 1, DeviceMonitor.storageFetchCountForTesting)

        // Direct getDeviceStats bypasses snapshot cache but should still reuse StatFs cache
        DeviceMonitor.getDeviceStats(context)
        assertEquals("StatFs cache should remain warm across direct getDeviceStats calls", 1, DeviceMonitor.storageFetchCountForTesting)

        // Default invalidateCache preserves StatFs cache
        DeviceMonitor.invalidateCache()
        DeviceMonitor.getDeviceStatsCached(context)
        assertEquals("Default invalidateCache must preserve StatFs cache", 1, DeviceMonitor.storageFetchCountForTesting)

        // Explicit storage invalidation refreshes StatFs once
        DeviceMonitor.invalidateStorageCache()
        DeviceMonitor.getDeviceStatsCached(context)
        assertEquals(2, DeviceMonitor.storageFetchCountForTesting)
    }

    @Test
    fun thermalHeadroomEnforces10SecondIntervalAndReusesCacheEvenAcrossInvalidateCache() {
        var nowMs = 1_000L
        var halValue = 0.78f
        DeviceMonitor.elapsedRealtimeProviderForTesting = { nowMs }
        DeviceMonitor.thermalHeadroomProviderForTesting = { _, _ -> halValue }

        val first = DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 5_000L, includeThermalHeadroom = true)
        assertEquals(1, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(0.78f, first.thermalHeadroom, 0.001f)
        org.junit.Assert.assertTrue(first.isThermalHeadroomSupported)

        // Calling invalidateCache() + maxAgeMs = 0L within 10s must STILL reuse cached headroom
        nowMs = 6_000L
        halValue = 0.99f
        DeviceMonitor.invalidateCache()
        val throttledAfterInvalidate = DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 0L, includeThermalHeadroom = true)
        assertEquals(1, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(0.78f, throttledAfterInvalidate.thermalHeadroom, 0.001f)
        org.junit.Assert.assertTrue(throttledAfterInvalidate.isThermalHeadroomSupported)

        // Direct getDeviceStats() within 10s must ALSO stay throttled
        nowMs = 10_500L
        val directThrottled = DeviceMonitor.getDeviceStats(context, includeThermalHeadroom = true)
        assertEquals(1, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(0.78f, directThrottled.thermalHeadroom, 0.001f)

        // Once 10,000 ms have elapsed, a fresh HAL call is allowed
        nowMs = 11_000L
        val refreshed = DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 0L, includeThermalHeadroom = true)
        assertEquals(2, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(0.99f, refreshed.thermalHeadroom, 0.001f)
        org.junit.Assert.assertTrue(refreshed.isThermalHeadroomSupported)
    }

    @Test
    fun thermalHeadroomHandlesInitialNaNAndTransientInvalidWithoutMarkingUnsupported() {
        var nowMs = 1_000L
        var halValue = Float.NaN
        DeviceMonitor.elapsedRealtimeProviderForTesting = { nowMs }
        DeviceMonitor.thermalHeadroomProviderForTesting = { _, _ -> halValue }

        // Initial NaN (e.g., HAL warming up) surfaces unavailable (-1f) without permanently marking UNSUPPORTED_HAL
        val initial = DeviceMonitor.getDeviceStats(context, includeThermalHeadroom = true)
        assertEquals(1, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(-1f, initial.thermalHeadroom, 0.001f)
        org.junit.Assert.assertFalse(initial.isThermalHeadroomSupported)
        org.junit.Assert.assertNotEquals(
            DeviceMonitor.ThermalHeadroomSupportState.UNSUPPORTED_HAL,
            DeviceMonitor.thermalHeadroomSupportState
        )

        // Repeated calls < 10s must not trigger HAL or push consecutive NaN into UNSUPPORTED_HAL
        nowMs = 4_000L
        val tooSoon = DeviceMonitor.getDeviceStats(context, includeThermalHeadroom = true)
        assertEquals(1, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(-1f, tooSoon.thermalHeadroom, 0.001f)
        org.junit.Assert.assertNotEquals(
            DeviceMonitor.ThermalHeadroomSupportState.UNSUPPORTED_HAL,
            DeviceMonitor.thermalHeadroomSupportState
        )

        // After >= 10s, valid HAL reading recovers cleanly
        nowMs = 12_000L
        halValue = 0.64f
        val recovered = DeviceMonitor.getDeviceStats(context, includeThermalHeadroom = true)
        assertEquals(2, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(0.64f, recovered.thermalHeadroom, 0.001f)
        org.junit.Assert.assertTrue(recovered.isThermalHeadroomSupported)
        assertEquals(
            DeviceMonitor.ThermalHeadroomSupportState.SUPPORTED,
            DeviceMonitor.thermalHeadroomSupportState
        )

        // A transient NaN later on already-supported hardware does not permanently mark unsupported
        nowMs = 23_000L
        halValue = Float.NaN
        val transientInvalid = DeviceMonitor.getDeviceStats(context, includeThermalHeadroom = true)
        assertEquals(3, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(-1f, transientInvalid.thermalHeadroom, 0.001f)
        org.junit.Assert.assertFalse(transientInvalid.isThermalHeadroomSupported)
        assertEquals(
            DeviceMonitor.ThermalHeadroomSupportState.SUPPORTED,
            DeviceMonitor.thermalHeadroomSupportState
        )
    }

    @Test
    fun thermalHeadroomDetectsGenuineUnsupportedHardwareCleanly() {
        var nowMs = 1_000L
        DeviceMonitor.elapsedRealtimeProviderForTesting = { nowMs }
        DeviceMonitor.thermalHeadroomProviderForTesting = { _, _ ->
            throw UnsupportedOperationException("Thermal headroom unsupported")
        }

        val first = DeviceMonitor.getDeviceStats(context, includeThermalHeadroom = true)
        assertEquals(1, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(-1f, first.thermalHeadroom, 0.001f)
        org.junit.Assert.assertFalse(first.isThermalHeadroomSupported)
        assertEquals(
            DeviceMonitor.ThermalHeadroomSupportState.UNSUPPORTED_HAL,
            DeviceMonitor.thermalHeadroomSupportState
        )

        // Subsequent calls after 10s skip HAL IPC once hardware non-support is confirmed
        nowMs = 25_000L
        val second = DeviceMonitor.getDeviceStats(context, includeThermalHeadroom = true)
        assertEquals(1, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(-1f, second.thermalHeadroom, 0.001f)
        org.junit.Assert.assertFalse(second.isThermalHeadroomSupported)
    }

    @Test
    fun thermalHeadroomRepeatedSpacedNaNTransitionsToUnsupportedAfterThreshold() {
        var nowMs = 1_000L
        DeviceMonitor.elapsedRealtimeProviderForTesting = { nowMs }
        DeviceMonitor.thermalHeadroomProviderForTesting = { _, _ -> Float.NaN }

        val first = DeviceMonitor.getDeviceStats(context, includeThermalHeadroom = true)
        assertEquals(1, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(-1f, first.thermalHeadroom, 0.001f)
        org.junit.Assert.assertNotEquals(
            DeviceMonitor.ThermalHeadroomSupportState.UNSUPPORTED_HAL,
            DeviceMonitor.thermalHeadroomSupportState
        )

        nowMs = 12_000L
        val second = DeviceMonitor.getDeviceStats(context, includeThermalHeadroom = true)
        assertEquals(2, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(-1f, second.thermalHeadroom, 0.001f)
        assertEquals(
            DeviceMonitor.ThermalHeadroomSupportState.UNSUPPORTED_HAL,
            DeviceMonitor.thermalHeadroomSupportState
        )

        nowMs = 30_000L
        val third = DeviceMonitor.getDeviceStats(context, includeThermalHeadroom = true)
        assertEquals(2, DeviceMonitor.thermalHeadroomFetchCountForTesting)
        assertEquals(-1f, third.thermalHeadroom, 0.001f)
    }

    @Test
    fun relaxedSessionMonitoringIntervalsAreApplied() {
        assertEquals(20_000L, SmartGamingManager.getIntervalForProfile(ProfileType.SMOOTHNESS_FOCUS))
        assertEquals(30_000L, SmartGamingManager.getIntervalForProfile(ProfileType.BALANCED))
        assertEquals(45_000L, SmartGamingManager.getIntervalForProfile(ProfileType.BATTERY_FRIENDLY))
    }
}
