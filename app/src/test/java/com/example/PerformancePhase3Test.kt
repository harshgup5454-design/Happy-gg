package com.example

import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ads.InterstitialAdController
import com.example.ads.InterstitialBlockReason
import com.example.ads.InterstitialEligibilityContext
import com.example.data.DeviceControlEngine
import com.example.data.DeviceMonitor
import com.example.data.GameSpaceManager
import com.example.data.ProfileType
import com.example.service.GamingOverlayService
import com.example.viewmodel.GameBoostViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PerformancePhase3Test {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DeviceControlEngine.sustainedPerformanceSupportOverrideForTesting = null
        DeviceControlEngine.clearSustainedPerformanceMode(null)
    }

    @After
    fun tearDown() {
        DeviceControlEngine.clearSustainedPerformanceMode(null)
        DeviceControlEngine.sustainedPerformanceSupportOverrideForTesting = null
        GameSpaceManager.clearIconCache()
    }

    @Test
    fun `clearSustainedPerformanceMode is safe when never enabled or activity is null`() {
        assertFalse(DeviceControlEngine.isSustainedPerformanceModeActive())
        assertFalse(DeviceControlEngine.clearSustainedPerformanceMode(null))
        assertFalse(DeviceControlEngine.applySustainedPerformanceMode(null, true))
    }

    @Test
    fun `applySustainedPerformanceMode tracks state and clears safely when supported`() {
        val controller = Robolectric.buildActivity(Activity::class.java).create().resume()
        try {
            val activity = controller.get()
            DeviceControlEngine.sustainedPerformanceSupportOverrideForTesting = true

            val enabled = DeviceControlEngine.applySustainedPerformanceMode(activity, true)
            assertTrue(enabled)
            assertTrue(DeviceControlEngine.isSustainedPerformanceModeActive())

            val cleared = DeviceControlEngine.clearSustainedPerformanceMode(activity)
            assertTrue(cleared)
            assertFalse(DeviceControlEngine.isSustainedPerformanceModeActive())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `trimTransientCachesForMemoryLevel evicts icon and monitor caches on background or low memory`() {
        DeviceMonitor.invalidateCache()
        DeviceMonitor.statsFetchCountForTesting = 0
        DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 60_000L, includeThermalHeadroom = false)
        assertEquals(1, DeviceMonitor.statsFetchCountForTesting)

        assertFalse(MainActivity.trimTransientCachesForMemoryLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertTrue(MainActivity.trimTransientCachesForMemoryLevel(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertEquals(0, GameSpaceManager.cachedIconCount())

        DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 60_000L, includeThermalHeadroom = false)
        assertEquals(2, DeviceMonitor.statsFetchCountForTesting)

        assertTrue(MainActivity.trimTransientCachesForMemoryLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertTrue(MainActivity.trimTransientCachesForMemoryLevel(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
    }

    @Test
    fun `startGamingSessionNoHud isolates against benchmark polling and overlay service`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = GameBoostViewModel(app)
        val started = vm.startGamingSessionNoHud(
            context = app,
            selectedProfile = null,
            selectedGameTitle = "Free Fire India",
            profileType = ProfileType.SMOOTHNESS_FOCUS,
            allowWithoutGameLaunch = true
        )

        assertTrue(started)
        assertTrue(vm.isNoHudSessionActive.value)
        assertFalse(vm.isBenchmarkJobActiveForTesting())
        assertFalse(vm.isBenchmarking.value)
        assertFalse(GamingOverlayService.isServiceRunning.value)
    }

    @Test
    fun `interstitial ads stay blocked during active gaming, No-HUD, and HUD sessions`() {
        val controller = InterstitialAdController()

        val activeGame = controller.evaluateEligibility(
            InterstitialEligibilityContext(isGamingSessionActive = true, isAppInForeground = true),
            requireLoadedAd = false
        )
        assertNotEquals(InterstitialBlockReason.ELIGIBLE, activeGame)

        val activeNoHud = controller.evaluateEligibility(
            InterstitialEligibilityContext(isNoHudSessionActive = true, isAppInForeground = true),
            requireLoadedAd = false
        )
        assertNotEquals(InterstitialBlockReason.ELIGIBLE, activeNoHud)

        val activeHud = controller.evaluateEligibility(
            InterstitialEligibilityContext(isOverlayHudRunning = true, isAppInForeground = true),
            requireLoadedAd = false
        )
        assertNotEquals(InterstitialBlockReason.ELIGIBLE, activeHud)
    }
}
