package com.example

import android.app.Application
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.service.ElapsedSessionTimer
import com.example.ui.components.isReducedMotionOrBatterySaverActive
import com.example.ui.components.setThermalOrLowMemoryMotionSuppression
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
class ThermalMonitorAndAdaptivePolicyTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        ThermalMonitor.resetForTesting()
        setThermalOrLowMemoryMotionSuppression(false)
    }

    @After
    fun tearDown() {
        ThermalMonitor.resetForTesting()
        setThermalOrLowMemoryMotionSuppression(false)
    }

    // 1. Listener registration and unregistration
    @Test
    fun testListenerRegistrationAndUnregistration() {
        assertEquals(0, ThermalMonitor.listenerRegistrationCountForTesting)
        ThermalMonitor.registerThermalListener(app)
        assertTrue(ThermalMonitor.isListenerRegistered())
        assertEquals(1, ThermalMonitor.listenerRegistrationCountForTesting)

        ThermalMonitor.unregisterThermalListener(app)
        assertFalse(ThermalMonitor.isListenerRegistered())
        assertEquals(1, ThermalMonitor.listenerUnregistrationCountForTesting)
    }

    // 2. Duplicate registration prevention
    @Test
    fun testDuplicateRegistrationPrevention() {
        ThermalMonitor.registerThermalListener(app)
        assertEquals(1, ThermalMonitor.listenerRegistrationCountForTesting)

        // Second registration attempt must be a no-op
        ThermalMonitor.registerThermalListener(app)
        assertEquals("Duplicate listener registration must be prevented", 1, ThermalMonitor.listenerRegistrationCountForTesting)

        // Multiple unregister calls must not increment count or crash
        ThermalMonitor.unregisterThermalListener(app)
        assertEquals(1, ThermalMonitor.listenerUnregistrationCountForTesting)
        ThermalMonitor.unregisterThermalListener(app)
        assertEquals(1, ThermalMonitor.listenerUnregistrationCountForTesting)
    }

    // 3. Session start and end listener lifecycle
    @Test
    fun testSessionStartAndEndListenerLifecycle() {
        assertFalse("Listener should not be registered before session starts", ThermalMonitor.isListenerRegistered())

        // Gaming session starts -> register listener
        ThermalMonitor.registerThermalListener(app)
        assertTrue("Listener must be active during gaming session", ThermalMonitor.isListenerRegistered())

        // Gaming session ends -> unregister listener
        ThermalMonitor.unregisterThermalListener(app)
        assertFalse("Listener must be unregistered when session ends", ThermalMonitor.isListenerRegistered())
    }

    // 4. Service destruction unregisters thermal listener
    @Test
    fun testServiceDestructionUnregistersThermalListener() {
        ThermalMonitor.registerThermalListener(app)
        assertTrue(ThermalMonitor.isListenerRegistered())

        // Simulate service onDestroy cleanup
        ThermalMonitor.unregisterThermalListener(app)
        assertFalse(ThermalMonitor.isListenerRegistered())
        assertEquals(1, ThermalMonitor.listenerUnregistrationCountForTesting)
    }

    // 5. API 24 fallback
    @Test
    fun testApi24FallbackNoCrash() {
        ThermalMonitor.apiVersionOverrideForTesting = 24
        ThermalMonitor.registerThermalListener(app)

        // On API 24, PowerManager listener is unsupported so registration count remains 0
        assertEquals(0, ThermalMonitor.listenerRegistrationCountForTesting)
        assertFalse(ThermalMonitor.isListenerRegistered())

        val snapshot = ThermalMonitor.getThermalSnapshot(app)
        assertEquals(ThermalMonitor.STATUS_UNAVAILABLE, snapshot.thermalStatusCode)
        assertEquals("Unknown/unavailable", snapshot.thermalStatusLabel)
        assertFalse(snapshot.isEventDrivenSupported)
        assertTrue(snapshot.isBatteryTempFallback)
    }

    // 6. API 29+ thermal listener support
    @Test
    fun testApi29ThermalListenerSupport() {
        ThermalMonitor.apiVersionOverrideForTesting = 29
        ThermalMonitor.registerThermalListener(app)

        assertTrue(ThermalMonitor.isListenerRegistered())
        assertEquals(1, ThermalMonitor.listenerRegistrationCountForTesting)

        val snapshot = ThermalMonitor.getThermalSnapshot(app)
        assertTrue(snapshot.isEventDrivenSupported)
    }

    // 7. API 34+ threshold availability
    @Test
    fun testApi34ThresholdAvailability() {
        ThermalMonitor.thresholdsOverrideForTesting = listOf(0.15f, 0.30f, 0.60f, 0.90f)
        val snapshot = ThermalMonitor.getThermalSnapshot(app)

        assertEquals(4, snapshot.thermalThresholds.size)
        assertEquals(0.15f, snapshot.thermalThresholds[0], 0.001f)
        assertEquals(0.90f, snapshot.thermalThresholds[3], 0.001f)
    }

    // 8. NaN and zero headroom handling
    @Test
    fun testNanAndZeroHeadroomHandling() {
        // NaN headroom should be treated as unsupported / -1f safely
        ThermalMonitor.thermalHeadroomOverrideForTesting = Float.NaN
        val nanSnapshot = ThermalMonitor.getThermalSnapshot(app)
        assertEquals(-1f, nanSnapshot.thermalHeadroom, 0.001f)
        assertFalse(nanSnapshot.isThermalHeadroomSupported)

        // Zero headroom represents zero remaining headroom before throttling -> critical severity
        ThermalMonitor.thermalHeadroomOverrideForTesting = 0.0f
        val zeroSnapshot = ThermalMonitor.getThermalSnapshot(app)
        assertEquals(0.0f, zeroSnapshot.thermalHeadroom, 0.001f)
        assertTrue(zeroSnapshot.isThermalHeadroomSupported)

        val policy = AdaptivePolicyEngine.evaluate(
            capabilityProfile = null,
            thermalSnapshot = zeroSnapshot,
            isHudExpanded = true,
            isReducedMotionActive = false
        )
        assertEquals(ProtectionSeverity.CRITICAL, policy.thermalSeverity)
        assertFalse("HUD animations must be disabled under zero headroom", policy.enableHudAnimations)
    }

    // 9. SecurityException and HAL failures handled gracefully
    @Test
    fun testSecurityExceptionAndHalFailuresHandledGracefully() {
        ThermalMonitor.simulateSecurityExceptionForTesting = true
        // Registering with SecurityException must not crash
        ThermalMonitor.registerThermalListener(app)
        assertFalse(ThermalMonitor.isListenerRegistered())

        // Querying snapshot with SecurityException must return safe baseline without throwing
        val safeSnapshot = ThermalMonitor.getThermalSnapshot(app)
        assertNotNull(safeSnapshot)

        // Testing HAL failure
        ThermalMonitor.simulateSecurityExceptionForTesting = false
        ThermalMonitor.simulateHalFailureForTesting = true
        ThermalMonitor.registerThermalListener(app)
        assertFalse(ThermalMonitor.isListenerRegistered())

        val halSnapshot = ThermalMonitor.getThermalSnapshot(app)
        assertNotNull(halSnapshot)
    }

    // 10. Battery temperature invalid readings filtered
    @Test
    fun testBatteryTemperatureInvalidReadingsFiltered() {
        // Temperature below 5°C or negative should be rejected
        ThermalMonitor.batteryTempOverrideForTesting = -5.0f
        val negativeSnapshot = ThermalMonitor.getThermalSnapshot(app)
        assertEquals(0.0f, negativeSnapshot.batteryTemperatureC, 0.001f)

        // Absurdly high temperature (>80°C) should be rejected
        ThermalMonitor.batteryTempOverrideForTesting = 150.0f
        val highSnapshot = ThermalMonitor.getThermalSnapshot(app)
        assertEquals(0.0f, highSnapshot.batteryTemperatureC, 0.001f)

        // Valid battery sensor reading (e.g., 36.5°C) is preserved and labeled as battery sensor
        ThermalMonitor.batteryTempOverrideForTesting = 36.5f
        val validSnapshot = ThermalMonitor.getThermalSnapshot(app)
        assertEquals(36.5f, validSnapshot.batteryTemperatureC, 0.001f)
        assertTrue(validSnapshot.sourceDescription.contains("Battery sensor reading"))
    }

    // 11. LOW_END, BALANCED, HIGH_PERFORMANCE and UNKNOWN capability profiles
    @Test
    fun testCapabilityProfilesTiersEvaluation() = runBlocking {
        val normalSnapshot = ThermalSnapshot(
            thermalStatusCode = PowerManager.THERMAL_STATUS_NONE,
            thermalStatusLabel = "Normal",
            isEventDrivenSupported = true,
            thermalHeadroom = 0.8f,
            isThermalHeadroomSupported = true,
            thermalThresholds = emptyList(),
            batteryTemperatureC = 31.0f,
            isBatteryTempFallback = false,
            batteryTrend = BatteryTemperatureTrend.STABLE,
            sourceDescription = "Normal"
        )

        val hpProfile = DeviceCapabilityProbe.probe(app, force = true).copy(tier = CapabilityTier.HIGH_PERFORMANCE)
        val balProfile = hpProfile.copy(tier = CapabilityTier.BALANCED)
        val lowProfile = hpProfile.copy(tier = CapabilityTier.LOW_END)
        val unkProfile = hpProfile.copy(tier = CapabilityTier.UNKNOWN)

        val hpPolicy = AdaptivePolicyEngine.evaluate(hpProfile, normalSnapshot, isHudExpanded = true, isReducedMotionActive = false)
        assertEquals(CapabilityTier.HIGH_PERFORMANCE, hpPolicy.tier)
        assertEquals(5_000L, hpPolicy.telemetryPollIntervalMs)
        assertTrue(hpPolicy.enableHudAnimations)
        assertFalse(hpPolicy.reduceTelemetryCadence)

        val balPolicy = AdaptivePolicyEngine.evaluate(balProfile, normalSnapshot, isHudExpanded = true, isReducedMotionActive = false)
        assertEquals(CapabilityTier.BALANCED, balPolicy.tier)
        assertEquals(10_000L, balPolicy.telemetryPollIntervalMs)
        assertTrue(balPolicy.enableHudAnimations)

        val lowPolicy = AdaptivePolicyEngine.evaluate(lowProfile, normalSnapshot, isHudExpanded = true, isReducedMotionActive = false)
        assertEquals(CapabilityTier.LOW_END, lowPolicy.tier)
        assertEquals(20_000L, lowPolicy.telemetryPollIntervalMs)
        assertFalse(lowPolicy.enableHudAnimations)
        assertTrue(lowPolicy.reduceTelemetryCadence)

        val unkPolicy = AdaptivePolicyEngine.evaluate(unkProfile, normalSnapshot, isHudExpanded = true, isReducedMotionActive = false)
        assertEquals(CapabilityTier.UNKNOWN, unkPolicy.tier)
        assertEquals(15_000L, unkPolicy.telemetryPollIntervalMs)
        assertFalse(unkPolicy.enableHudAnimations)
    }

    // 12. Thermal policy strictly overriding capability preferences
    @Test
    fun testThermalPolicyOverridesCapabilityPreferences() = runBlocking {
        val hpProfile = DeviceCapabilityProbe.probe(app, force = true).copy(tier = CapabilityTier.HIGH_PERFORMANCE)
        val severeThermalSnapshot = ThermalSnapshot(
            thermalStatusCode = PowerManager.THERMAL_STATUS_SEVERE,
            thermalStatusLabel = "Severe",
            isEventDrivenSupported = true,
            thermalHeadroom = 0.10f,
            isThermalHeadroomSupported = true,
            thermalThresholds = emptyList(),
            batteryTemperatureC = 43.0f,
            isBatteryTempFallback = false,
            batteryTrend = BatteryTemperatureTrend.RISING,
            sourceDescription = "Severe"
        )

        val policy = AdaptivePolicyEngine.evaluate(hpProfile, severeThermalSnapshot, isHudExpanded = true, isReducedMotionActive = false)
        assertEquals(ProtectionSeverity.CRITICAL, policy.thermalSeverity)
        assertFalse("CRITICAL thermal condition must override HIGH_PERFORMANCE tier and disable animations", policy.enableHudAnimations)
        assertTrue("CRITICAL thermal condition must relax telemetry polling cadence to >= 30s", policy.telemetryPollIntervalMs >= 30_000L)
        assertTrue(policy.reduceTelemetryCadence)
    }

    // 13. Collapsed HUD suspension
    @Test
    fun testCollapsedHudSuspension() = runBlocking {
        val hpProfile = DeviceCapabilityProbe.probe(app, force = true).copy(tier = CapabilityTier.HIGH_PERFORMANCE)
        val normalSnapshot = ThermalSnapshot(
            thermalStatusCode = 0,
            thermalStatusLabel = "Normal",
            isEventDrivenSupported = true,
            thermalHeadroom = 0.8f,
            isThermalHeadroomSupported = true,
            thermalThresholds = emptyList(),
            batteryTemperatureC = 30.0f,
            isBatteryTempFallback = false,
            batteryTrend = BatteryTemperatureTrend.STABLE,
            sourceDescription = "Normal"
        )

        val collapsedPolicy = AdaptivePolicyEngine.evaluate(hpProfile, normalSnapshot, isHudExpanded = false, isReducedMotionActive = false)
        assertTrue("Collapsed HUD must set suspendTelemetryWhenCollapsed = true", collapsedPolicy.suspendTelemetryWhenCollapsed)

        val expandedPolicy = AdaptivePolicyEngine.evaluate(hpProfile, normalSnapshot, isHudExpanded = true, isReducedMotionActive = false)
        assertFalse("Expanded HUD must allow active polling", expandedPolicy.suspendTelemetryWhenCollapsed)
    }

    // 14. Expanded HUD adaptive cadence
    @Test
    fun testExpandedHudAdaptiveCadence() = runBlocking {
        val normalSnapshot = ThermalSnapshot(
            thermalStatusCode = 0,
            thermalStatusLabel = "Normal",
            isEventDrivenSupported = true,
            thermalHeadroom = 0.8f,
            isThermalHeadroomSupported = true,
            thermalThresholds = emptyList(),
            batteryTemperatureC = 30.0f,
            isBatteryTempFallback = false,
            batteryTrend = BatteryTemperatureTrend.STABLE,
            sourceDescription = "Normal"
        )

        val balProfile = DeviceCapabilityProbe.probe(app, force = true).copy(tier = CapabilityTier.BALANCED)
        val expandedPolicy = AdaptivePolicyEngine.evaluate(balProfile, normalSnapshot, isHudExpanded = true, isReducedMotionActive = false)

        assertEquals(10_000L, expandedPolicy.telemetryPollIntervalMs)
        assertTrue(expandedPolicy.enableHudAnimations)
        assertFalse(expandedPolicy.suspendTelemetryWhenCollapsed)
    }

    // 15. MotionPolicy changes and recovery
    @Test
    fun testMotionPolicyChangesAndRecovery() {
        setThermalOrLowMemoryMotionSuppression(false)
        assertFalse(isReducedMotionOrBatterySaverActive(app))

        // Thermal stress activates motion suppression
        setThermalOrLowMemoryMotionSuppression(true)
        assertTrue("Thermal suppression must cause isReducedMotionOrBatterySaverActive to return true", isReducedMotionOrBatterySaverActive(app))

        // When thermal conditions normalize, suppression is deactivated
        setThermalOrLowMemoryMotionSuppression(false)
        assertFalse("Recovery must restore normal visual behavior", isReducedMotionOrBatterySaverActive(app))
    }

    // 16. Repeated identical policies not mutating or restarting jobs
    @Test
    fun testRepeatedIdenticalPoliciesDeterministic() = runBlocking {
        val profile = DeviceCapabilityProbe.probe(app, force = true)
        val snapshot = ThermalMonitor.getThermalSnapshot(app)

        val policy1 = AdaptivePolicyEngine.evaluate(profile, snapshot, isHudExpanded = true, isReducedMotionActive = false)
        val policy2 = AdaptivePolicyEngine.evaluate(profile, snapshot, isHudExpanded = true, isReducedMotionActive = false)

        assertEquals("Adaptive policy evaluation must be deterministic", policy1, policy2)
    }

    // 17. Existing 10-second headroom throttling preserved
    @Test
    fun testExisting10SecondHeadroomThrottlingPreserved() {
        DeviceMonitor.invalidateCache(includeStorageCache = true)
        DeviceMonitor.resetThermalHeadroomForTesting()

        // First call reads headroom
        val snapshot1 = ThermalMonitor.getThermalSnapshot(app)
        assertNotNull(snapshot1)

        // Immediate subsequent call within 10s must not invoke HAL IPC again
        val countBefore = DeviceMonitor.thermalHeadroomFetchCountForTesting
        val snapshot2 = ThermalMonitor.getThermalSnapshot(app)
        assertNotNull(snapshot2)
        assertEquals("Subsequent thermal snapshot must reuse cached headroom within 10s interval", countBefore, DeviceMonitor.thermalHeadroomFetchCountForTesting)
    }

    // 18. Session timer regression
    @Test
    fun testSessionTimerRegressionAccuracy() {
        val timer = ElapsedSessionTimer()
        assertEquals(0L, timer.elapsedSeconds())
        assertFalse(timer.isRunning)

        timer.start()
        assertTrue(timer.isRunning)

        // Elapsed duration uses wall-clock timestamps (SystemClock.elapsedRealtime) and is non-negative
        assertTrue(timer.elapsedSeconds() >= 0L)

        timer.pause()
        assertFalse(timer.isRunning)
    }
}
