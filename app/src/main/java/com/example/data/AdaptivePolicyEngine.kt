package com.example.data

import com.example.ui.components.setThermalOrLowMemoryMotionSuppression
import java.util.Locale

data class AdaptivePolicy(
    val tier: CapabilityTier,
    val telemetryPollIntervalMs: Long,
    val enableHudAnimations: Boolean,
    val reduceTelemetryCadence: Boolean,
    val suspendTelemetryWhenCollapsed: Boolean,
    val thermalSeverity: ProtectionSeverity,
    val isLowMemoryActive: Boolean,
    val summary: String
)

object AdaptivePolicyEngine {

    fun evaluate(
        capabilityProfile: DeviceCapabilityProfile?,
        thermalSnapshot: ThermalSnapshot,
        isLowMemory: Boolean = false,
        availableRamGb: Double = 4.0,
        isSessionActive: Boolean = true,
        isHudExpanded: Boolean = true,
        isReducedMotionActive: Boolean = false,
        lowEndModeActive: Boolean = false
    ): AdaptivePolicy {
        val tier = capabilityProfile?.tier ?: CapabilityTier.UNKNOWN
        val hasLowMemoryPressure = isLowMemory || availableRamGb < 0.8

        // Determine thermal severity override
        val thermalSeverity = when {
            thermalSnapshot.thermalStatusCode >= 3 ||
                (thermalSnapshot.isThermalHeadroomSupported && thermalSnapshot.thermalHeadroom in 0f..0.15f) ||
                thermalSnapshot.batteryTemperatureC >= 42.0f ->
                ProtectionSeverity.CRITICAL

            thermalSnapshot.thermalStatusCode == 2 ||
                (thermalSnapshot.isThermalHeadroomSupported && thermalSnapshot.thermalHeadroom in 0.15f..0.30f) ||
                thermalSnapshot.batteryTemperatureC >= 39.5f ->
                ProtectionSeverity.WARNING

            thermalSnapshot.thermalStatusCode == 1 ||
                thermalSnapshot.batteryTemperatureC >= 37.0f ->
                ProtectionSeverity.ADVISORY

            else ->
                ProtectionSeverity.SAFE
        }

        val hasThermalPressure = thermalSeverity != ProtectionSeverity.SAFE

        // Base intervals and visual options by capability tier
        var pollInterval = when (tier) {
            CapabilityTier.HIGH_PERFORMANCE -> 5_000L
            CapabilityTier.BALANCED -> 10_000L
            CapabilityTier.LOW_END -> 20_000L
            CapabilityTier.UNKNOWN -> 15_000L
        }

        var enableAnimations = when (tier) {
            CapabilityTier.HIGH_PERFORMANCE -> true
            CapabilityTier.BALANCED -> true
            CapabilityTier.LOW_END -> false
            CapabilityTier.UNKNOWN -> false
        }

        var reduceCadence = when (tier) {
            CapabilityTier.HIGH_PERFORMANCE -> false
            CapabilityTier.BALANCED -> false
            CapabilityTier.LOW_END -> true
            CapabilityTier.UNKNOWN -> true
        }

        if (lowEndModeActive) {
            pollInterval = maxOf(pollInterval, LowEndModeManager.LOW_END_POLL_INTERVAL_MS)
            enableAnimations = false
            reduceCadence = true
        }

        // Thermal stress strictly overrides performance-tier preferences
        when (thermalSeverity) {
            ProtectionSeverity.CRITICAL -> {
                pollInterval = maxOf(pollInterval, 30_000L)
                enableAnimations = false
                reduceCadence = true
            }
            ProtectionSeverity.WARNING -> {
                pollInterval = maxOf(pollInterval, 20_000L)
                enableAnimations = false
                reduceCadence = true
            }
            ProtectionSeverity.ADVISORY -> {
                pollInterval = maxOf(pollInterval, 15_000L)
                if (tier != CapabilityTier.HIGH_PERFORMANCE) {
                    enableAnimations = false
                }
            }
            ProtectionSeverity.SAFE -> {
                // Tier defaults apply
            }
        }

        // Low-memory condition overrides
        if (hasLowMemoryPressure) {
            enableAnimations = false
            reduceCadence = true
            pollInterval = maxOf(pollInterval, 20_000L)
        }

        // Reduced-motion accessibility overrides
        if (isReducedMotionActive) {
            enableAnimations = false
        }

        // Keep collapsed HUD fully suspended
        val suspendWhenCollapsed = !isHudExpanded

        // Sync with MotionPolicy so app-wide UI suppresses decorative infinite animations
        val shouldSuppressAppWideMotion = !enableAnimations && (hasThermalPressure || hasLowMemoryPressure || lowEndModeActive)
        setThermalOrLowMemoryMotionSuppression(shouldSuppressAppWideMotion)

        val summary = String.format(
            Locale.US,
            "Tier: %s • Poll: %ds • Anims: %s • Thermal: %s • LowMem: %s • LowEndMode: %s • Suspended: %s",
            tier.name,
            pollInterval / 1000,
            if (enableAnimations) "ON" else "OFF",
            thermalSeverity.name,
            if (hasLowMemoryPressure) "YES" else "NO",
            if (lowEndModeActive) "ON" else "OFF",
            if (suspendWhenCollapsed) "YES" else "NO"
        )

        return AdaptivePolicy(
            tier = tier,
            telemetryPollIntervalMs = pollInterval,
            enableHudAnimations = enableAnimations,
            reduceTelemetryCadence = reduceCadence,
            suspendTelemetryWhenCollapsed = suspendWhenCollapsed,
            thermalSeverity = thermalSeverity,
            isLowMemoryActive = hasLowMemoryPressure,
            summary = summary
        )
    }
}
