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
        DeviceMonitor.invalidateCache()
        DeviceMonitor.storageFetchCountForTesting = 0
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

        // After invalidateCache, StatFs re-reads once
        DeviceMonitor.invalidateCache()
        DeviceMonitor.getDeviceStatsCached(context)
        assertEquals(2, DeviceMonitor.storageFetchCountForTesting)
    }

    @Test
    fun relaxedSessionMonitoringIntervalsAreApplied() {
        assertEquals(20_000L, SmartGamingManager.getIntervalForProfile(ProfileType.SMOOTHNESS_FOCUS))
        assertEquals(30_000L, SmartGamingManager.getIntervalForProfile(ProfileType.BALANCED))
        assertEquals(45_000L, SmartGamingManager.getIntervalForProfile(ProfileType.BATTERY_FRIENDLY))
    }
}
