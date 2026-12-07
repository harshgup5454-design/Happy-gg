package com.example

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceControlEngine
import com.example.data.DeviceStats
import com.example.data.OverlayPreferences
import com.example.service.GamingOverlayService
import com.example.service.HudPollingMode
import com.example.smartgaming.SmartGamingManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PerformancePhase2Test {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        OverlayPreferences.resetForTesting(context)
    }

    @After
    fun tearDown() {
        OverlayPreferences.resetForTesting(context)
    }

    @Test
    fun `resolvePollingDelayMs respects configured profile intervals instead of clamping to 12s`() {
        assertEquals(
            20_000L,
            GamingOverlayService.resolvePollingDelayMs(
                mode = HudPollingMode.FULL_SIDEBAR,
                profileIntervalMs = 20_000L,
                isLowBatteryBackoff = false
            )
        )
        assertEquals(
            30_000L,
            GamingOverlayService.resolvePollingDelayMs(
                mode = HudPollingMode.FULL_SIDEBAR,
                profileIntervalMs = 30_000L,
                isLowBatteryBackoff = false
            )
        )
        assertEquals(
            45_000L,
            GamingOverlayService.resolvePollingDelayMs(
                mode = HudPollingMode.COMPACT_PILL,
                profileIntervalMs = 45_000L,
                isLowBatteryBackoff = false
            )
        )
    }

    @Test
    fun `resolvePollingDelayMs backs off automatically during low battery or Battery Saver`() {
        assertEquals(
            45_000L,
            GamingOverlayService.resolvePollingDelayMs(
                mode = HudPollingMode.FULL_SIDEBAR,
                profileIntervalMs = 20_000L,
                isLowBatteryBackoff = true
            )
        )
        assertEquals(
            60_000L,
            GamingOverlayService.resolvePollingDelayMs(
                mode = HudPollingMode.COMPACT_PILL,
                profileIntervalMs = 20_000L,
                isLowBatteryBackoff = true
            )
        )
    }

    @Test
    fun `resolveSessionTimerTickMs slows redraws in compact pill and low-battery backoff`() {
        assertEquals(1_000L, GamingOverlayService.resolveSessionTimerTickMs(HudPollingMode.FULL_SIDEBAR, false))
        assertEquals(5_000L, GamingOverlayService.resolveSessionTimerTickMs(HudPollingMode.FULL_SIDEBAR, true))
        assertEquals(5_000L, GamingOverlayService.resolveSessionTimerTickMs(HudPollingMode.COMPACT_PILL, false))
        assertEquals(10_000L, GamingOverlayService.resolveSessionTimerTickMs(HudPollingMode.COMPACT_PILL, true))
    }

    @Test
    fun `shouldRunAutoPingProbe suspends network probes during low-battery backoff`() {
        assertFalse(
            GamingOverlayService.shouldRunAutoPingProbe(
                alertsEnabled = true,
                isSidebarOpen = true,
                lastRefreshElapsedMs = 0L,
                nowElapsedMs = 120_000L,
                isScreenInteractive = true,
                isLowBatteryBackoff = true
            )
        )
    }

    @Test
    fun `evaluateLowBatteryBackoff reports transparent reasons and optimizations at 28 percent or Battery Saver`() {
        val normal = SmartGamingManager.evaluateLowBatteryBackoff(
            batteryLevelPercent = 72,
            isPowerSaveMode = false,
            thresholdPercent = 30
        )
        assertFalse(normal.isActive)
        assertTrue(normal.activeOptimizations.isEmpty())

        val lowBatt = SmartGamingManager.evaluateLowBatteryBackoff(
            batteryLevelPercent = 28,
            isPowerSaveMode = false,
            thresholdPercent = 30
        )
        assertTrue(lowBatt.isActive)
        assertTrue(lowBatt.reasons.any { it.contains("28%") })
        assertTrue(lowBatt.activeOptimizations.any { it.contains("restoration", ignoreCase = true) })

        val powerSave = SmartGamingManager.evaluateLowBatteryBackoff(
            batteryLevelPercent = 85,
            isPowerSaveMode = true,
            thresholdPercent = 30
        )
        assertTrue(powerSave.isActive)
        assertTrue(powerSave.reasons.any { it.contains("Battery Saver") })
    }

    @Test
    fun `updateSessionTelemetry publishes low-battery backoff state to autopilotState`() {
        SmartGamingManager.updateSessionTelemetry(
            stats = DeviceStats(batteryLevelPercent = 28, isPowerSaveMode = false),
            sessionSeconds = 90
        )
        assertTrue(SmartGamingManager.autopilotState.value.isLowBatteryBackoffActive)
        assertTrue(SmartGamingManager.autopilotState.value.activeLowBatteryOptimizations.isNotEmpty())

        SmartGamingManager.updateSessionTelemetry(
            stats = DeviceStats(batteryLevelPercent = 65, isPowerSaveMode = false),
            sessionSeconds = 120
        )
        assertFalse(SmartGamingManager.autopilotState.value.isLowBatteryBackoffActive)
    }

    @Test
    fun `OverlayPreferences persists and clamps lowBatteryThresholdPercent`() {
        OverlayPreferences.update(context) { it.copy(lowBatteryThresholdPercent = 25) }
        assertEquals(25, OverlayPreferences.config.value.lowBatteryThresholdPercent)

        OverlayPreferences.update(context) { it.copy(lowBatteryThresholdPercent = 5) }
        // Reload from SharedPreferences to verify clamping on read/write
        val prefs = context.getSharedPreferences("gameboost_overlay_prefs", Context.MODE_PRIVATE)
        assertEquals(10, prefs.getInt("low_battery_threshold_percent", -1))
    }

    @Test
    fun `shouldDeferWifiLockForPower returns true under Battery Saver or low battery`() {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val shadowPm = Shadows.shadowOf(pm)
        shadowPm.setIsPowerSaveMode(true)
        assertTrue(DeviceControlEngine.shouldDeferWifiLockForPower(context, thresholdPercent = 30))

        shadowPm.setIsPowerSaveMode(false)
        @Suppress("DEPRECATION")
        context.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 28)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
            }
        )
        assertTrue(DeviceControlEngine.shouldDeferWifiLockForPower(context, thresholdPercent = 30))
        assertFalse(DeviceControlEngine.shouldDeferWifiLockForPower(context, thresholdPercent = 20))
    }
}
