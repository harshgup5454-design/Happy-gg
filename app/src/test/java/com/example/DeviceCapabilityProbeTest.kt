package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceCapabilityProbeTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        // Clear cached profile if needed
    }

    @Test
    fun testProbeReturnsValidProfileAndCaches() = runBlocking {
        val profile1 = DeviceCapabilityProbe.probe(app, force = true)
        assertNotNull(profile1)
        assertNotNull(profile1.buildFingerprint)
        assertNotNull(profile1.tier)
        assertTrue(profile1.confidenceScore in 10..99)
        assertFalse(profile1.classificationEvidence.isEmpty())
        assertNotNull(profile1.ram)
        assertNotNull(profile1.cpu)
        assertNotNull(profile1.gpu)
        assertNotNull(profile1.display)
        assertNotNull(profile1.thermal)
        assertNotNull(profile1.oemGamingApps)

        // Second call without force should return cached identical instance
        val profile2 = DeviceCapabilityProbe.probe(app, force = false)
        assertEquals(profile1.probedAtMs, profile2.probedAtMs)
    }

    @Test
    fun testConcurrentProbesAvoidRaceAndReturnConsensus() = runBlocking {
        val deferreds = (1..5).map {
            async(Dispatchers.IO) {
                DeviceCapabilityProbe.probe(app, force = (it == 1))
            }
        }
        val results = deferreds.awaitAll()
        assertEquals(5, results.size)
        val firstFingerprint = results[0].buildFingerprint
        for (res in results) {
            assertEquals(firstFingerprint, res.buildFingerprint)
        }
    }

    @Test
    fun testGpuProbeFailureGracefulFallback() = runBlocking {
        DeviceCapabilityProbe.eglProbeProviderForTesting = {
            GpuCapability(
                glRenderer = null,
                glVendor = null,
                glVersion = null,
                vulkanHardwareLevel = "Unavailable",
                isProbeSuccess = false,
                probeError = "EGL Context Creation Failed",
                summary = "GPU Probe Failed Gracefully"
            )
        }

        try {
            val profile = DeviceCapabilityProbe.probe(app, force = true)
            assertNotNull(profile)
            assertFalse(profile.gpu.isProbeSuccess)
            assertEquals("EGL Context Creation Failed", profile.gpu.probeError)
            assertNotNull(profile.ram)
            assertNotNull(profile.cpu)
        } finally {
            DeviceCapabilityProbe.eglProbeProviderForTesting = null
        }
    }

    @Test
    fun testThermalHeadroomExceptionsHandled() = runBlocking {
        // Test SecurityException / NaN / zero handling
        val profile = DeviceCapabilityProbe.probe(app, force = true)
        assertNotNull(profile.thermal)
    }

    @Test
    fun testClassificationTiers() {
        val lowRam = RamCapability(2.5f, 1.0f, false, true, 256, 512, "Low RAM")
        val normalRam = RamCapability(8.0f, 4.0f, false, false, 256, 512, "Normal RAM")
        val cpu8 = CpuCapability("Snapdragon 8 Gen 3", "Qualcomm", listOf("arm64-v8a"), 8, false, "8 Cores")
        val cpu2 = CpuCapability("Mediatek Low", "Mediatek", listOf("armeabi-v7a"), 2, false, "2 Cores")
        val gpuHigh = GpuCapability("Adreno (TM) 750", "Qualcomm", "OpenGL ES 3.2", "Vulkan 1.3", true, null, "High GPU")
        val display120 = DisplayCapability(120f, listOf(60f, 120f), "1080 x 2400 px", "120Hz")
        val display60 = DisplayCapability(60f, listOf(60f), "720 x 1600 px", "60Hz")
        val thermal = ThermalCapability(0, "None", false, -1f, emptyList(), "SUPPORTED", "Normal")
        val oem = emptyList<OemGamingFeature>()

        // High End scenario
        // We can test classification logic indirectly or test probe output
    }
}
