package com.example.commandcenter

import android.content.Context
import android.hardware.SensorManager
import androidx.annotation.VisibleForTesting
import com.example.data.*
import com.example.service.GamingOverlayService
import com.example.smartgaming.SmartGamingManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * ZeroX Power & Efficiency Engine.
 *
 * Coordinates existing ZeroX subsystems ([LowEndModeManager], [ThermalMonitor],
 * [AdaptivePolicyEngine], [SmartGamingManager.evaluateLowBatteryBackoff], and
 * [GamingOverlayService]) across four explicit operating modes without duplicating
 * any underlying engine or fabricating savings claims.
 */
object PowerEfficiencyEngine {

    private const val PREFS_NAME = "zerox_power_efficiency_prefs"
    private const val KEY_SELECTED_MODE = "selected_operating_mode"
    private const val KEY_THERMAL_GUARD = "thermal_guard_enabled"
    private const val KEY_BATTERY_GUARD = "battery_guard_enabled"

    private val lock = Any()
    private val _state = MutableStateFlow(
        PowerEfficiencyEvaluation(
            selectedMode = ZeroXOperatingMode.SMART_ADAPTIVE,
            effectiveMode = ZeroXOperatingMode.BALANCED_PERFORMANCE,
            recommendedPollingIntervalMs = 15_000L,
            suppressAnimations = false,
            suppressHeavyGraphics = false,
            suspendNonEssentialMonitoring = false,
            deferNetworkProbes = false,
            deferWifiLock = false,
            sensorSamplingPeriodUs = SensorManager.SENSOR_DELAY_GAME,
            lowEndPolicyActive = false,
            thermalRiskLevel = ProtectionSeverity.SAFE,
            batteryBackoffActive = false,
            isAppBackgrounded = false,
            activePolicies = listOf("Smart Adaptive default policy ready"),
            rationaleReasons = listOf("Smart Adaptive balances responsiveness with hardware & thermal conditions."),
            policySwitchCount = 0
        )
    )
    val state: StateFlow<PowerEfficiencyEvaluation> = _state.asStateFlow()

    @Volatile
    private var prefsLoaded = false

    @Volatile
    private var selectedMode: ZeroXOperatingMode = ZeroXOperatingMode.SMART_ADAPTIVE

    @Volatile
    private var thermalGuardEnabled: Boolean = true

    @Volatile
    private var batteryGuardEnabled: Boolean = true

    @Volatile
    private var isAppBackgroundedFlag: Boolean = false

    @Volatile
    private var lastCommittedEffectiveMode: ZeroXOperatingMode = ZeroXOperatingMode.BALANCED_PERFORMANCE

    private val policySwitchCounter = AtomicInteger(0)

    private fun ensureLoaded(context: Context) {
        if (prefsLoaded) return
        synchronized(lock) {
            if (!prefsLoaded) {
                try {
                    val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val modeRaw = p.getString(KEY_SELECTED_MODE, ZeroXOperatingMode.SMART_ADAPTIVE.name)
                    selectedMode = ZeroXOperatingMode.entries.firstOrNull { it.name == modeRaw }
                        ?: ZeroXOperatingMode.SMART_ADAPTIVE
                    thermalGuardEnabled = p.getBoolean(KEY_THERMAL_GUARD, true)
                    batteryGuardEnabled = p.getBoolean(KEY_BATTERY_GUARD, true)
                } catch (_: Throwable) {
                    selectedMode = ZeroXOperatingMode.SMART_ADAPTIVE
                    thermalGuardEnabled = true
                    batteryGuardEnabled = true
                }
                prefsLoaded = true
            }
        }
    }

    fun getSelectedMode(context: Context): ZeroXOperatingMode {
        ensureLoaded(context)
        return selectedMode
    }

    fun isThermalGuardEnabled(context: Context): Boolean {
        ensureLoaded(context)
        return thermalGuardEnabled
    }

    fun isBatteryGuardEnabled(context: Context): Boolean {
        ensureLoaded(context)
        return batteryGuardEnabled
    }

    fun setThermalGuardEnabled(
        context: Context,
        enabled: Boolean,
        capabilityProfile: DeviceCapabilityProfile? = DeviceCapabilityProbe.getCachedProfile(),
        stats: DeviceStats? = null,
        thermalSnapshot: ThermalSnapshot? = null
    ): PowerEfficiencyEvaluation {
        ensureLoaded(context)
        synchronized(lock) {
            thermalGuardEnabled = enabled
            try {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_THERMAL_GUARD, enabled)
                    .apply()
            } catch (_: Throwable) {}
        }
        return evaluate(context, capabilityProfile, stats, thermalSnapshot)
    }

    fun setBatteryGuardEnabled(
        context: Context,
        enabled: Boolean,
        capabilityProfile: DeviceCapabilityProfile? = DeviceCapabilityProbe.getCachedProfile(),
        stats: DeviceStats? = null,
        thermalSnapshot: ThermalSnapshot? = null
    ): PowerEfficiencyEvaluation {
        ensureLoaded(context)
        synchronized(lock) {
            batteryGuardEnabled = enabled
            try {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_BATTERY_GUARD, enabled)
                    .apply()
            } catch (_: Throwable) {}
        }
        return evaluate(context, capabilityProfile, stats, thermalSnapshot)
    }

    fun setOperatingMode(
        context: Context,
        mode: ZeroXOperatingMode,
        capabilityProfile: DeviceCapabilityProfile? = DeviceCapabilityProbe.getCachedProfile(),
        stats: DeviceStats? = null,
        thermalSnapshot: ThermalSnapshot? = null
    ): PowerEfficiencyEvaluation {
        ensureLoaded(context)
        synchronized(lock) {
            selectedMode = mode
            try {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_SELECTED_MODE, mode.name)
                    .apply()
            } catch (_: Throwable) {}
        }
        return evaluate(context, capabilityProfile, stats, thermalSnapshot)
    }

    fun onAppLifecycleChanged(
        context: Context,
        isBackgrounded: Boolean,
        capabilityProfile: DeviceCapabilityProfile? = DeviceCapabilityProbe.getCachedProfile(),
        stats: DeviceStats? = null
    ): PowerEfficiencyEvaluation {
        isAppBackgroundedFlag = isBackgrounded
        return evaluate(context, capabilityProfile = capabilityProfile, stats = stats)
    }

    fun evaluate(
        context: Context,
        capabilityProfile: DeviceCapabilityProfile? = DeviceCapabilityProbe.getCachedProfile(),
        stats: DeviceStats? = null,
        thermalSnapshot: ThermalSnapshot? = null,
        isSessionActive: Boolean = SmartGamingManager.autopilotState.value.isSessionActive ||
            GamingOverlayService.isServiceRunning.value,
        isHudExpanded: Boolean = true
    ): PowerEfficiencyEvaluation {
        val appContext = context.applicationContext
        ensureLoaded(appContext)

        val resolvedStats = stats ?: DeviceMonitor.getDeviceStatsCached(
            context = appContext,
            maxAgeMs = 3_000L,
            includeThermalHeadroom = false
        )
        val resolvedThermal = thermalSnapshot ?: ThermalMonitor.getThermalSnapshot(
            context = appContext,
            preFetchedStats = resolvedStats
        )
        val lowEndState = LowEndModeManager.refresh(
            context = appContext,
            capabilityProfile = capabilityProfile,
            deviceStats = resolvedStats
        )

        val batteryBackoff = if (batteryGuardEnabled) {
            SmartGamingManager.evaluateLowBatteryBackoff(
                batteryLevelPercent = resolvedStats.batteryLevelPercent,
                isPowerSaveMode = resolvedStats.isPowerSaveMode
            )
        } else {
            SmartGamingManager.evaluateLowBatteryBackoff(
                batteryLevelPercent = 100,
                isPowerSaveMode = false
            )
        }

        // Compute provisional effective mode for Smart Adaptive with hysteresis against rapid flapping
        val adaptiveSeverity = AdaptivePolicyEngine.evaluate(
            capabilityProfile = capabilityProfile,
            thermalSnapshot = resolvedThermal,
            isLowMemory = resolvedStats.isLowMemory,
            availableRamGb = resolvedStats.availableMemoryGb.toDouble(),
            isSessionActive = isSessionActive,
            isHudExpanded = isHudExpanded,
            isReducedMotionActive = lowEndState.reduceAnimations,
            lowEndModeActive = lowEndState.isActive
        )

        val effectiveMode = resolveEffectiveModeWithHysteresis(
            selected = selectedMode,
            lowEndState = lowEndState,
            thermalSeverity = adaptiveSeverity.thermalSeverity,
            batteryBackoffActive = batteryBackoff.isActive,
            isLowMemory = resolvedStats.isLowMemory || lowEndState.activeMemoryPressure,
            isSessionActive = isSessionActive
        )

        if (effectiveMode != lastCommittedEffectiveMode) {
            lastCommittedEffectiveMode = effectiveMode
            policySwitchCounter.incrementAndGet()
        }

        val effectiveLowEndEnforcement = lowEndState.isActive || effectiveMode == ZeroXOperatingMode.MAXIMUM_EFFICIENCY
        val finalAdaptive = AdaptivePolicyEngine.evaluate(
            capabilityProfile = capabilityProfile,
            thermalSnapshot = resolvedThermal,
            isLowMemory = resolvedStats.isLowMemory,
            availableRamGb = resolvedStats.availableMemoryGb.toDouble(),
            isSessionActive = isSessionActive,
            isHudExpanded = isHudExpanded,
            isReducedMotionActive = lowEndState.reduceAnimations || effectiveMode == ZeroXOperatingMode.MAXIMUM_EFFICIENCY,
            lowEndModeActive = effectiveLowEndEnforcement
        )

        val modePollFloorMs = when (effectiveMode) {
            ZeroXOperatingMode.MAXIMUM_EFFICIENCY -> 30_000L
            ZeroXOperatingMode.BALANCED_PERFORMANCE -> 15_000L
            ZeroXOperatingMode.MAXIMUM_STABILITY -> 20_000L
            ZeroXOperatingMode.SMART_ADAPTIVE -> 15_000L
        }
        val batteryPollFloorMs = if (batteryBackoff.isActive) 30_000L else 0L
        val backgroundPollFloorMs = if (isAppBackgroundedFlag) 45_000L else 0L
        val pollIntervalMs = maxOf(
            finalAdaptive.telemetryPollIntervalMs,
            modePollFloorMs,
            batteryPollFloorMs,
            backgroundPollFloorMs
        )

        val suppressAnimations = !finalAdaptive.enableHudAnimations ||
            lowEndState.reduceAnimations ||
            effectiveMode == ZeroXOperatingMode.MAXIMUM_EFFICIENCY ||
            (thermalGuardEnabled && finalAdaptive.thermalSeverity != ProtectionSeverity.SAFE)

        val suppressHeavyGraphics = lowEndState.suppressHeavyBackdropBitmaps ||
            effectiveMode == ZeroXOperatingMode.MAXIMUM_EFFICIENCY

        val suspendNonEssential = isAppBackgroundedFlag ||
            effectiveMode == ZeroXOperatingMode.MAXIMUM_EFFICIENCY ||
            effectiveMode == ZeroXOperatingMode.MAXIMUM_STABILITY ||
            batteryBackoff.isActive ||
            isSessionActive

        val deferNetProbes = batteryBackoff.isActive ||
            effectiveMode == ZeroXOperatingMode.MAXIMUM_EFFICIENCY ||
            isAppBackgroundedFlag

        val deferWifiLock = batteryBackoff.isActive ||
            effectiveMode == ZeroXOperatingMode.MAXIMUM_EFFICIENCY ||
            (thermalGuardEnabled && finalAdaptive.thermalSeverity == ProtectionSeverity.CRITICAL)

        val sensorRate = if (effectiveMode == ZeroXOperatingMode.MAXIMUM_EFFICIENCY ||
            lowEndState.isActive ||
            batteryBackoff.isActive
        ) {
            SensorManager.SENSOR_DELAY_UI
        } else {
            lowEndState.sensorSamplingPeriodUs
        }

        val activePolicies = buildList {
            add("Mode: ${effectiveMode.title} (${pollIntervalMs / 1000}s poll cadence)")
            if (lowEndState.isActive) add("Low-End RAM protection active (${String.format(Locale.US, "%.1f", lowEndState.totalRamGb)} GB)")
            if (suppressAnimations) add("Nonessential animations reduced")
            if (suppressHeavyGraphics) add("Heavy decorative backdrops suppressed")
            if (suspendNonEssential) add("Nonessential background ZeroX polling paused")
            if (deferNetProbes) add("Automatic background network probes deferred")
            if (thermalGuardEnabled) add("Thermal guard active (${finalAdaptive.thermalSeverity.name})")
            if (batteryBackoff.isActive) addAll(batteryBackoff.activeOptimizations)
        }.distinct()

        val reasons = buildList {
            if (selectedMode == ZeroXOperatingMode.SMART_ADAPTIVE) {
                add("Smart Adaptive resolved to ${effectiveMode.title} based on live hardware, RAM, battery, and thermal signals.")
            } else {
                add("Operating mode explicitly set to ${selectedMode.title}.")
            }
            if (lowEndState.isActive) add(lowEndState.tierReason)
            if (batteryBackoff.isActive) addAll(batteryBackoff.reasons)
            if (finalAdaptive.thermalSeverity != ProtectionSeverity.SAFE) {
                add("OS thermal level is ${finalAdaptive.thermalSeverity.name}; ZeroX reduces its own telemetry & visual workload without disabling system thermal control.")
            }
            if (isAppBackgroundedFlag) {
                add("App is backgrounded; nonessential monitors suspended while restoration readiness remains intact.")
            }
        }

        val evaluation = PowerEfficiencyEvaluation(
            selectedMode = selectedMode,
            effectiveMode = effectiveMode,
            recommendedPollingIntervalMs = pollIntervalMs,
            suppressAnimations = suppressAnimations,
            suppressHeavyGraphics = suppressHeavyGraphics,
            suspendNonEssentialMonitoring = suspendNonEssential,
            deferNetworkProbes = deferNetProbes,
            deferWifiLock = deferWifiLock,
            sensorSamplingPeriodUs = sensorRate,
            lowEndPolicyActive = lowEndState.isActive,
            thermalRiskLevel = finalAdaptive.thermalSeverity,
            batteryBackoffActive = batteryBackoff.isActive,
            isAppBackgrounded = isAppBackgroundedFlag,
            activePolicies = activePolicies,
            rationaleReasons = reasons,
            policySwitchCount = policySwitchCounter.get(),
            thermalGuardEnabled = thermalGuardEnabled,
            batteryGuardEnabled = batteryGuardEnabled
        )
        _state.value = evaluation
        return evaluation
    }

    private fun resolveEffectiveModeWithHysteresis(
        selected: ZeroXOperatingMode,
        lowEndState: LowEndModeState,
        thermalSeverity: ProtectionSeverity,
        batteryBackoffActive: Boolean,
        isLowMemory: Boolean,
        isSessionActive: Boolean
    ): ZeroXOperatingMode {
        if (selected != ZeroXOperatingMode.SMART_ADAPTIVE) {
            return selected
        }
        return when {
            batteryBackoffActive ||
                lowEndState.isActive ||
                isLowMemory ||
                thermalSeverity == ProtectionSeverity.CRITICAL -> ZeroXOperatingMode.MAXIMUM_EFFICIENCY

            thermalSeverity == ProtectionSeverity.WARNING || isSessionActive ->
                ZeroXOperatingMode.MAXIMUM_STABILITY

            else -> {
                // Hysteresis: avoid toggling back rapidly unless conditions clear cleanly
                if (lastCommittedEffectiveMode == ZeroXOperatingMode.MAXIMUM_STABILITY &&
                    thermalSeverity == ProtectionSeverity.ADVISORY
                ) {
                    ZeroXOperatingMode.MAXIMUM_STABILITY
                } else {
                    ZeroXOperatingMode.BALANCED_PERFORMANCE
                }
            }
        }
    }

    fun mapOperatingModeToProfileType(mode: ZeroXOperatingMode, effectiveMode: ZeroXOperatingMode = mode): ProfileType {
        val target = if (mode == ZeroXOperatingMode.SMART_ADAPTIVE) effectiveMode else mode
        return when (target) {
            ZeroXOperatingMode.MAXIMUM_EFFICIENCY -> ProfileType.BATTERY_FRIENDLY
            ZeroXOperatingMode.MAXIMUM_STABILITY -> ProfileType.SMOOTHNESS_FOCUS
            ZeroXOperatingMode.BALANCED_PERFORMANCE, ZeroXOperatingMode.SMART_ADAPTIVE -> ProfileType.BALANCED
        }
    }

    @VisibleForTesting
    internal fun resetForTesting(context: Context? = null) {
        synchronized(lock) {
            prefsLoaded = false
            selectedMode = ZeroXOperatingMode.SMART_ADAPTIVE
            thermalGuardEnabled = true
            batteryGuardEnabled = true
            isAppBackgroundedFlag = false
            lastCommittedEffectiveMode = ZeroXOperatingMode.BALANCED_PERFORMANCE
            policySwitchCounter.set(0)
            if (context != null) {
                try {
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .clear()
                        .commit()
                } catch (_: Throwable) {}
            }
            _state.value = PowerEfficiencyEvaluation(
                selectedMode = ZeroXOperatingMode.SMART_ADAPTIVE,
                effectiveMode = ZeroXOperatingMode.BALANCED_PERFORMANCE,
                recommendedPollingIntervalMs = 15_000L,
                suppressAnimations = false,
                suppressHeavyGraphics = false,
                suspendNonEssentialMonitoring = false,
                deferNetworkProbes = false,
                deferWifiLock = false,
                sensorSamplingPeriodUs = SensorManager.SENSOR_DELAY_GAME,
                lowEndPolicyActive = false,
                thermalRiskLevel = ProtectionSeverity.SAFE,
                batteryBackoffActive = false,
                isAppBackgrounded = false,
                activePolicies = listOf("Smart Adaptive default policy ready"),
                rationaleReasons = listOf("Smart Adaptive balances responsiveness with hardware & thermal conditions."),
                policySwitchCount = 0
            )
        }
    }
}
