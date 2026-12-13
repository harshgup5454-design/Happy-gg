package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.service.GamingOverlayService
import com.example.service.HudPollingMode
import com.example.smartgaming.SmartGamingManager
import com.example.ui.components.isReducedMotionOrBatterySaverActive
import com.example.ui.components.setThermalOrLowMemoryMotionSuppression
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4ELowRamEdgeGuardOemTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        OverlayPreferences.resetForTesting(app)
        ThermalMonitor.resetForTesting()
        setThermalOrLowMemoryMotionSuppression(false)
        ShadowSettings.setCanDrawOverlays(false)
        GamingOverlayService.setAppForeground(false)
        GamingOverlayService.setVerifiedForegroundPackage(null)
        GamingOverlayService.stopOverlay(app)
    }

    @After
    fun tearDown() {
        val db = GameBoostDatabase.getDatabase(app)
        runBlocking {
            if (SmartGamingManager.autopilotState.value.isSessionActive) {
                SmartGamingManager.stopSmartGamingSession(app, db)
            }
            db.deviceControlDao().clearSavedSystemState()
        }
        GamingOverlayService.stopOverlay(app)
        ShadowLooper.idleMainLooper()
        OverlayPreferences.resetForTesting(app)
        ThermalMonitor.resetForTesting()
        setThermalOrLowMemoryMotionSuppression(false)
        ShadowSettings.setCanDrawOverlays(false)
        GamingOverlayService.setAppForeground(false)
        GamingOverlayService.setVerifiedForegroundPackage(null)
    }

    // 1. All device capability tiers
    @Test
    fun testAllCapabilityTiersProduceExpectedAdaptivePolicies() = runBlocking {
        val baseSnapshot = ThermalSnapshot(
            thermalStatusCode = PowerManager.THERMAL_STATUS_NONE,
            thermalStatusLabel = "Normal",
            isEventDrivenSupported = true,
            thermalHeadroom = 0.85f,
            isThermalHeadroomSupported = true,
            thermalThresholds = emptyList(),
            batteryTemperatureC = 31.0f,
            isBatteryTempFallback = false,
            batteryTrend = BatteryTemperatureTrend.STABLE,
            sourceDescription = "Normal"
        )
        val baseProfile = DeviceCapabilityProbe.probe(app, force = true)

        val lowEnd = AdaptivePolicyEngine.evaluate(baseProfile.copy(tier = CapabilityTier.LOW_END), baseSnapshot, isHudExpanded = true)
        assertEquals(20_000L, lowEnd.telemetryPollIntervalMs)
        assertFalse(lowEnd.enableHudAnimations)
        assertTrue(lowEnd.reduceTelemetryCadence)

        val balanced = AdaptivePolicyEngine.evaluate(baseProfile.copy(tier = CapabilityTier.BALANCED), baseSnapshot, isHudExpanded = true)
        assertEquals(10_000L, balanced.telemetryPollIntervalMs)
        assertTrue(balanced.enableHudAnimations)
        assertFalse(balanced.reduceTelemetryCadence)

        val highPerf = AdaptivePolicyEngine.evaluate(baseProfile.copy(tier = CapabilityTier.HIGH_PERFORMANCE), baseSnapshot, isHudExpanded = true)
        assertEquals(5_000L, highPerf.telemetryPollIntervalMs)
        assertTrue(highPerf.enableHudAnimations)
        assertFalse(highPerf.reduceTelemetryCadence)

        val unknown = AdaptivePolicyEngine.evaluate(baseProfile.copy(tier = CapabilityTier.UNKNOWN), baseSnapshot, isHudExpanded = true)
        assertEquals(15_000L, unknown.telemetryPollIntervalMs)
        assertFalse(unknown.enableHudAnimations)
        assertTrue(unknown.reduceTelemetryCadence)
    }

    // 2. Collapsed HUD polling suspension
    @Test
    fun testCollapsedHudPollingSuspendedInService() {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(GamingOverlayService::class.java)
        val service = controller.create().get()

        // By default overlay starts collapsed -> telemetry & 1Hz timer polling must be suspended
        assertEquals(HudPollingMode.SUSPENDED, service.currentPollingModeForTesting())
        assertFalse(service.isTelemetryPollingActiveForTesting())
        assertFalse(service.isSessionTimerTickActiveForTesting())

        // Expand -> active polling; collapse -> suspended immediately
        service.expandSidebarForTesting()
        assertNotEquals(HudPollingMode.SUSPENDED, service.currentPollingModeForTesting())
        service.collapseSidebarForTesting()
        assertEquals(HudPollingMode.SUSPENDED, service.currentPollingModeForTesting())
        assertFalse(service.isTelemetryPollingActiveForTesting())

        controller.destroy()
    }

    // 3. Thermal overrides
    @Test
    fun testThermalStressOverridesCapabilityTierAndSuppressesAnimations() = runBlocking {
        val hpProfile = DeviceCapabilityProbe.probe(app, force = true).copy(tier = CapabilityTier.HIGH_PERFORMANCE)
        val criticalSnapshot = ThermalSnapshot(
            thermalStatusCode = PowerManager.THERMAL_STATUS_CRITICAL,
            thermalStatusLabel = "Critical",
            isEventDrivenSupported = true,
            thermalHeadroom = 0.05f,
            isThermalHeadroomSupported = true,
            thermalThresholds = emptyList(),
            batteryTemperatureC = 43.0f,
            isBatteryTempFallback = false,
            batteryTrend = BatteryTemperatureTrend.RISING,
            sourceDescription = "Critical"
        )
        val policy = AdaptivePolicyEngine.evaluate(hpProfile, criticalSnapshot, isHudExpanded = true)
        assertEquals(ProtectionSeverity.CRITICAL, policy.thermalSeverity)
        assertFalse(policy.enableHudAnimations)
        assertTrue(policy.telemetryPollIntervalMs >= 30_000L)
        assertTrue(isReducedMotionOrBatterySaverActive(app))
    }

    // 4. Low-memory behavior
    @Test
    fun testLowMemoryTrimSuppressesMotionAndUpdatesServiceState() {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(GamingOverlayService::class.java)
        val service = controller.create().get()

        assertFalse(service.isSystemLowMemoryForTesting())
        @Suppress("DEPRECATION")
        service.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)

        assertTrue(service.isSystemLowMemoryForTesting())
        assertTrue(isReducedMotionOrBatterySaverActive(app))

        controller.destroy()
    }

    // 5. Edge Guard manual activation and deactivation
    @Test
    fun testEdgeGuardManualActivationAndDeactivation() {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(GamingOverlayService::class.java)
        val service = controller.create().get()

        // Start a session without verified foreground package
        val db = GameBoostDatabase.getDatabase(app)
        SmartGamingManager.setTargetGame("Free Fire", "com.dts.freefireth")
        runBlocking {
            SmartGamingManager.startSmartGamingSession(app, ProfileType.BALANCED, db) {}
        }
        GamingOverlayService.setAppForeground(false)
        GamingOverlayService.setVerifiedForegroundPackage(null)
        ShadowLooper.idleMainLooper()

        // Initially disabled
        assertFalse(service.hasEdgeGuardWindowsForTesting())

        // Manual user confirmation activates Edge Guard cleanly without Accessibility/UsageStats
        OverlayPreferences.update(app) {
            it.copy(edgeTouchGuardEnabled = true, edgeTouchGuardManualConfirmed = true)
        }
        ShadowLooper.idleMainLooper()
        assertTrue("Manual confirmation must attach Edge Guard during active game session", service.hasEdgeGuardWindowsForTesting())

        // Manual deactivation detaches Edge Guard immediately
        OverlayPreferences.update(app) {
            it.copy(edgeTouchGuardEnabled = false, edgeTouchGuardManualConfirmed = false)
        }
        ShadowLooper.idleMainLooper()
        assertFalse(service.hasEdgeGuardWindowsForTesting())

        controller.destroy()
    }

    // 6. Edge Guard default-disabled & cold-start safety
    @Test
    fun testEdgeGuardDefaultDisabledAndClearedOnProcessRecreation() {
        val defaultCfg = OverlayConfig()
        assertFalse("Edge Guard must be disabled by default", defaultCfg.edgeTouchGuardEnabled)
        assertFalse("Manual confirmation must be false by default", defaultCfg.edgeTouchGuardManualConfirmed)

        // Simulate user having left Edge Guard enabled in SharedPreferences before process death
        app.getSharedPreferences("gameboost_overlay_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("edge_guard_enabled", true)
            .putBoolean("edge_guard_manual_confirmed", true)
            .commit()

        // Force fresh cold load (simulating process recreation)
        val field = OverlayPreferences::class.java.getDeclaredField("loaded")
        field.isAccessible = true
        field.setBoolean(OverlayPreferences, false)

        OverlayPreferences.load(app)
        assertFalse("Cold load must reset edgeTouchGuardEnabled", OverlayPreferences.config.value.edgeTouchGuardEnabled)
        assertFalse("Cold load must reset edgeTouchGuardManualConfirmed", OverlayPreferences.config.value.edgeTouchGuardManualConfirmed)
    }

    // 7. Quick-disable behavior
    @Test
    fun testQuickDisableTurnsOffEdgeGuardAndCrosshairImmediately() {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(GamingOverlayService::class.java)
        val service = controller.create().get()

        val db = GameBoostDatabase.getDatabase(app)
        SmartGamingManager.setTargetGame("Free Fire", "com.dts.freefireth")
        runBlocking {
            SmartGamingManager.startSmartGamingSession(app, ProfileType.BALANCED, db) {}
        }
        GamingOverlayService.setAppForeground(false)
        OverlayPreferences.update(app) {
            it.copy(
                crosshairEnabled = true,
                edgeTouchGuardEnabled = true,
                edgeTouchGuardManualConfirmed = true
            )
        }
        ShadowLooper.idleMainLooper()
        assertTrue(service.hasCrosshairWindowForTesting())
        assertTrue(service.hasEdgeGuardWindowsForTesting())

        // Invoke notification quick-disable intent
        service.onStartCommand(
            Intent(app, GamingOverlayService::class.java).apply {
                action = GamingOverlayService.ACTION_DISABLE_ASSIST_TOOLS
            },
            0,
            1
        )
        ShadowLooper.idleMainLooper()

        assertFalse(OverlayPreferences.config.value.crosshairEnabled)
        assertFalse(OverlayPreferences.config.value.edgeTouchGuardEnabled)
        assertFalse(OverlayPreferences.config.value.edgeTouchGuardManualConfirmed)
        assertFalse(service.hasCrosshairWindowForTesting())
        assertFalse(service.hasEdgeGuardWindowsForTesting())

        controller.destroy()
    }

    // 8. Session-end cleanup
    @Test
    fun testSessionEndDisablesEdgeGuardAndCleansUpOverlay() {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(GamingOverlayService::class.java)
        val service = controller.create().get()

        val db = GameBoostDatabase.getDatabase(app)
        SmartGamingManager.setTargetGame("Free Fire", "com.dts.freefireth")
        runBlocking {
            SmartGamingManager.startSmartGamingSession(app, ProfileType.BALANCED, db) {}
            OverlayPreferences.update(app) {
                it.copy(edgeTouchGuardEnabled = true, edgeTouchGuardManualConfirmed = true)
            }
            ShadowLooper.idleMainLooper()
            assertTrue(service.hasEdgeGuardWindowsForTesting())

            SessionRestorationCoordinator.endSessionStandalone(app, db)
        }
        ShadowLooper.idleMainLooper()

        assertFalse(SmartGamingManager.autopilotState.value.isSessionActive)
        assertFalse(OverlayPreferences.config.value.edgeTouchGuardEnabled)
        assertFalse(OverlayPreferences.config.value.edgeTouchGuardManualConfirmed)

        controller.destroy()
    }

    // 9. Overlay permission revocation
    @Test
    fun testOverlayPermissionRevocationStopsServiceAndDetachesViews() {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(GamingOverlayService::class.java)
        val service = controller.create().get()

        assertTrue(GamingOverlayService.isServiceRunning.value)
        assertNotNull(service.attachedRootForTesting())

        // Revoke permission while running
        ShadowSettings.setCanDrawOverlays(false)
        service.onConfigurationChanged(Configuration(app.resources.configuration))

        assertFalse("Service must stop when overlay permission is revoked", GamingOverlayService.isServiceRunning.value)
        assertNull("Overlay root container must be detached when permission is revoked", service.attachedRootForTesting())
    }

    // 10. Orientation changes
    @Test
    fun testOrientationChangePreservesSingleRootViewWithoutDuplication() {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(GamingOverlayService::class.java)
        val service = controller.create().get()

        val rootBefore = service.attachedRootForTesting()
        assertNotNull(rootBefore)

        val landscapeConfig = Configuration(app.resources.configuration).apply {
            orientation = Configuration.ORIENTATION_LANDSCAPE
        }
        service.onConfigurationChanged(landscapeConfig)
        val rootAfter = service.attachedRootForTesting()

        assertSame("Orientation change must reuse root container rather than duplicating windows", rootBefore, rootAfter)
        assertTrue(GamingOverlayService.isServiceRunning.value)

        controller.destroy()
    }

    // 11. Duplicate attachment prevention
    @Test
    fun testDuplicateAttachmentPreventedAcrossRepeatedOnStartCommand() {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(GamingOverlayService::class.java)
        val service = controller.create().get()

        val firstRoot = service.attachedRootForTesting()
        assertNotNull(firstRoot)

        service.onStartCommand(Intent(app, GamingOverlayService::class.java), 0, 1)
        service.onStartCommand(Intent(app, GamingOverlayService::class.java), 0, 2)

        assertSame("Repeated onStartCommand must never attach duplicate overlay roots", firstRoot, service.attachedRootForTesting())
        controller.destroy()
    }

    // 12. Crosshair default-disabled behavior
    @Test
    fun testCrosshairDisabledByDefault() {
        val defaultCfg = OverlayConfig()
        assertFalse("Crosshair must remain disabled by default", defaultCfg.crosshairEnabled)
        assertFalse("Crosshair must remain disabled in OverlayPreferences default state", OverlayPreferences.config.value.crosshairEnabled)
    }

    // 13. OEM intent resolution and fallback
    @Test
    fun testOemIntentResolutionAndFallbackGuidance() {
        val xiaomiTurbo = OemGamingFeature(
            name = "Xiaomi Game Turbo",
            packageName = OemGamingLauncher.XIAOMI_GAME_TURBO_PACKAGE,
            activityName = null,
            isAvailable = true
        )

        // When unavailable on test device -> intent is null, launch returns false, guidance is helpful
        assertNull(OemGamingLauncher.getLaunchIntentForOemTool(app, xiaomiTurbo))
        assertFalse(OemGamingLauncher.launchOemTool(app, xiaomiTurbo))
        assertTrue(OemGamingLauncher.getGuidanceForOem(xiaomiTurbo).contains("Security App > Game Turbo"))

        // Register launchable activity in Robolectric PackageManager -> intent resolves cleanly
        val pmShadow = shadowOf(app.packageManager)
        val component = ComponentName(OemGamingLauncher.XIAOMI_GAME_TURBO_PACKAGE, "com.miui.gamebooster.ui.MainActivity")
        pmShadow.addActivityIfNotPresent(component)
        pmShadow.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        )

        val resolvedIntent = OemGamingLauncher.getLaunchIntentForOemTool(app, xiaomiTurbo)
        assertNotNull("Registered OEM tool must resolve launch intent", resolvedIntent)
    }

    // 14. Session restoration safety & idempotency
    @Test
    fun testSessionRestorationSafetyAndIdempotency() {
        ShadowSettings.setCanDrawOverlays(false)
        val db = GameBoostDatabase.getDatabase(app)

        OverlayPreferences.update(app) {
            it.copy(edgeTouchGuardEnabled = true, edgeTouchGuardManualConfirmed = true)
        }

        val firstRestore = runBlocking { SessionRestorationCoordinator.restoreAllSessionSettings(app, db) }
        val secondRestore = runBlocking { SessionRestorationCoordinator.restoreAllSessionSettings(app, db) }

        assertNotNull(firstRestore)
        assertFalse("Repeated restoration must be idempotent and not report new restorations", secondRestore.restoredAny)
        assertFalse("Overlay windows must not start without permission", GamingOverlayService.isServiceRunning.value)
        assertFalse("Edge Guard must be disabled after restoration", OverlayPreferences.config.value.edgeTouchGuardEnabled)
    }

    // 15. Rapid enable/disable operations
    @Test
    fun testRapidEnableDisableOperationsRemainStable() {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(GamingOverlayService::class.java)
        val service = controller.create().get()

        val db = GameBoostDatabase.getDatabase(app)
        SmartGamingManager.setTargetGame("Free Fire", "com.dts.freefireth")
        runBlocking {
            SmartGamingManager.startSmartGamingSession(app, ProfileType.BALANCED, db) {}
        }
        GamingOverlayService.setAppForeground(false)

        // Rapidly toggle Edge Guard and Crosshair 10 times without crashing or leaking
        repeat(10) { i ->
            val enable = (i % 2 == 0)
            OverlayPreferences.update(app) {
                it.copy(
                    crosshairEnabled = enable,
                    edgeTouchGuardEnabled = enable,
                    edgeTouchGuardManualConfirmed = enable
                )
            }
            ShadowLooper.idleMainLooper()
        }

        // Last iteration i=9 -> enable=false
        assertFalse(service.hasCrosshairWindowForTesting())
        assertFalse(service.hasEdgeGuardWindowsForTesting())
        assertTrue(GamingOverlayService.isServiceRunning.value)

        controller.destroy()
        assertFalse(service.hasCrosshairWindowForTesting())
        assertFalse(service.hasEdgeGuardWindowsForTesting())
    }
}
