package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.hardware.SensorManager
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LowEndModePreference(val label: String) {
    AUTO("Automatic (2–4 GB RAM / Memory Pressure)"),
    FORCE_ON("Always On"),
    FORCE_OFF("Always Off")
}

data class LowEndModeState(
    val isActive: Boolean = false,
    val preference: LowEndModePreference = LowEndModePreference.AUTO,
    val hardwareDetectedLowEnd: Boolean = false,
    val activeMemoryPressure: Boolean = false,
    val trimMemoryTriggered: Boolean = false,
    val totalRamGb: Float = 0f,
    val availableRamGb: Float = 0f,
    val isLowRamDevice: Boolean = false,
    val tierReason: String = "Standard hardware profile",
    val reduceAnimations: Boolean = false,
    val suppressHeavyBackdropBitmaps: Boolean = false,
    val telemetryPollingIntervalMs: Long = 10_000L,
    val sensorSamplingPeriodUs: Int = SensorManager.SENSOR_DELAY_GAME,
    val suspendedOptionalFeatures: List<String> = emptyList(),
    val preservedCoreFeatures: List<String> = listOf(
        "Device IQ & honest hardware diagnostics",
        "PowerManager thermal & battery safety monitoring",
        "Game Preparation & SessionRestorationCoordinator recovery",
        "Zero-overhead No-HUD gaming mode"
    )
)

/**
 * Intelligent Low-End Device Mode controller for Android devices with 2 GB, 3 GB, and 4 GB RAM
 * or active OS memory pressure.
 *
 * Strictly deterministic and transparent:
 * - Never claims to "boost FPS" or fake RAM cleaning.
 * - Reduces ZeroX Boost's own animation, large raster backdrop bitmap, sensor, and polling overhead.
 * - Keeps all essential diagnostics, safety alerts, permissions, and settings restoration active.
 */
object LowEndModeManager {

    private const val PREFS_NAME = "zerox_low_end_mode_prefs"
    private const val KEY_PREFERENCE = "low_end_mode_preference"

    /** Covers 2 GB, 3 GB, and 4 GB phones (which commonly report 3.5–4.1 GB usable totalMem). */
    internal const val LOW_END_RAM_CEILING_GB = 4.25f
    internal const val LOW_FREE_RAM_THRESHOLD_GB = 0.85f
    internal const val LOW_END_POLL_INTERVAL_MS = 25_000L
    internal const val STANDARD_POLL_INTERVAL_MS = 10_000L

    private val lock = Any()
    private val _state = MutableStateFlow(LowEndModeState())
    val state: StateFlow<LowEndModeState> = _state.asStateFlow()

    @Volatile
    private var trimMemoryPressureFlag: Boolean = false

    @Volatile
    private var preferenceLoaded: Boolean = false

    @Volatile
    private var currentPreference: LowEndModePreference = LowEndModePreference.AUTO

    private fun ensurePreferenceLoaded(context: Context): LowEndModePreference {
        if (preferenceLoaded) return currentPreference
        synchronized(lock) {
            if (!preferenceLoaded) {
                val saved = try {
                    val raw = context.applicationContext
                        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getString(KEY_PREFERENCE, LowEndModePreference.AUTO.name)
                    LowEndModePreference.entries.firstOrNull { it.name == raw } ?: LowEndModePreference.AUTO
                } catch (_: Throwable) {
                    LowEndModePreference.AUTO
                }
                currentPreference = saved
                preferenceLoaded = true
            }
            return currentPreference
        }
    }

    fun getPreference(context: Context): LowEndModePreference = ensurePreferenceLoaded(context)

    fun setPreference(
        context: Context,
        preference: LowEndModePreference,
        capabilityProfile: DeviceCapabilityProfile? = DeviceCapabilityProbe.getCachedProfile(),
        deviceStats: DeviceStats? = null
    ): LowEndModeState {
        synchronized(lock) {
            currentPreference = preference
            preferenceLoaded = true
            try {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_PREFERENCE, preference.name)
                    .apply()
            } catch (_: Throwable) {}
        }
        return refresh(context, capabilityProfile = capabilityProfile, deviceStats = deviceStats)
    }

    fun setTrimMemoryPressure(
        context: Context,
        active: Boolean,
        capabilityProfile: DeviceCapabilityProfile? = DeviceCapabilityProbe.getCachedProfile(),
        deviceStats: DeviceStats? = null
    ): LowEndModeState {
        trimMemoryPressureFlag = active
        return refresh(context, capabilityProfile = capabilityProfile, deviceStats = deviceStats)
    }

    fun refresh(
        context: Context,
        capabilityProfile: DeviceCapabilityProfile? = DeviceCapabilityProbe.getCachedProfile(),
        deviceStats: DeviceStats? = null,
        isSystemLowMemoryOverride: Boolean? = null
    ): LowEndModeState {
        val pref = ensurePreferenceLoaded(context)

        var totalRamGb = capabilityProfile?.ram?.totalRamGb?.takeIf { it > 0f }
            ?: deviceStats?.totalMemoryGb?.takeIf { it > 0f }
            ?: 0f
        var availRamGb = deviceStats?.availableMemoryGb?.takeIf { it > 0f }
            ?: capabilityProfile?.ram?.availableRamGb?.takeIf { it > 0f }
            ?: 0f
        var isLowRamDevice = capabilityProfile?.ram?.isLowRamDevice == true
        var systemLowMemory = isSystemLowMemoryOverride
            ?: (deviceStats?.isLowMemory == true || capabilityProfile?.ram?.isLowMemory == true)

        if (totalRamGb <= 0f || (!isLowRamDevice && capabilityProfile == null)) {
            try {
                val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am != null) {
                    if (am.isLowRamDevice) isLowRamDevice = true
                    val memInfo = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(memInfo)
                    if (memInfo.totalMem > 0L && totalRamGb <= 0f) {
                        totalRamGb = memInfo.totalMem.toFloat() / (1024f * 1024f * 1024f)
                    }
                    if (memInfo.availMem > 0L && availRamGb <= 0f) {
                        availRamGb = memInfo.availMem.toFloat() / (1024f * 1024f * 1024f)
                    }
                    if (memInfo.lowMemory) systemLowMemory = true
                }
            } catch (_: Throwable) {}
        }

        val evaluated = evaluateForSpecs(
            preference = pref,
            totalRamGb = totalRamGb,
            availableRamGb = availRamGb,
            isLowRamDevice = isLowRamDevice,
            isSystemLowMemory = systemLowMemory,
            trimMemoryTriggered = trimMemoryPressureFlag,
            capabilityTier = capabilityProfile?.tier ?: CapabilityTier.UNKNOWN
        )
        _state.value = evaluated
        return evaluated
    }

    fun evaluateForSpecs(
        preference: LowEndModePreference,
        totalRamGb: Float,
        availableRamGb: Float,
        isLowRamDevice: Boolean,
        isSystemLowMemory: Boolean,
        trimMemoryTriggered: Boolean,
        capabilityTier: CapabilityTier
    ): LowEndModeState {
        val ramWithin2To4Gb = totalRamGb in 0.1f..LOW_END_RAM_CEILING_GB
        val hardwareLowEnd = isLowRamDevice || ramWithin2To4Gb || capabilityTier == CapabilityTier.LOW_END
        val memoryPressure = isSystemLowMemory || trimMemoryTriggered || (availableRamGb in 0.01f..LOW_FREE_RAM_THRESHOLD_GB)

        val active = when (preference) {
            LowEndModePreference.FORCE_ON -> true
            LowEndModePreference.FORCE_OFF -> false
            LowEndModePreference.AUTO -> hardwareLowEnd || memoryPressure
        }

        val reason = when {
            preference == LowEndModePreference.FORCE_ON ->
                "Enabled manually to minimize ZeroX Boost memory and background overhead"
            preference == LowEndModePreference.FORCE_OFF ->
                "Disabled manually by user (standard visual & polling cadence)"
            isLowRamDevice ->
                "Auto-enabled: Android Go / low-RAM device class detected"
            ramWithin2To4Gb ->
                String.format(
                    java.util.Locale.US,
                    "Auto-enabled for %.1f GB RAM device (2–4 GB lightweight profile)",
                    totalRamGb
                )
            capabilityTier == CapabilityTier.LOW_END ->
                "Auto-enabled: Device IQ classified hardware as Low-End tier"
            memoryPressure ->
                "Auto-enabled due to active Android low-memory pressure"
            else ->
                if (totalRamGb > 0f) {
                    String.format(java.util.Locale.US, "Standard profile (%.1f GB total RAM)", totalRamGb)
                } else {
                    "Standard profile"
                }
        }

        val suspended = if (active) {
            listOf(
                "Infinite skeleton & ambient card shimmer animations disabled",
                "Large hero & character backdrop raster bitmaps replaced with flat gradients",
                "Background telemetry intervals extended (25s+) and overlay idle work paused",
                "Gyroscope sampling throttled to UI cadence with stationary deadband filter"
            )
        } else {
            emptyList()
        }

        return LowEndModeState(
            isActive = active,
            preference = preference,
            hardwareDetectedLowEnd = hardwareLowEnd,
            activeMemoryPressure = memoryPressure,
            trimMemoryTriggered = trimMemoryTriggered,
            totalRamGb = totalRamGb,
            availableRamGb = availableRamGb,
            isLowRamDevice = isLowRamDevice,
            tierReason = reason,
            reduceAnimations = active,
            suppressHeavyBackdropBitmaps = active,
            telemetryPollingIntervalMs = if (active) LOW_END_POLL_INTERVAL_MS else STANDARD_POLL_INTERVAL_MS,
            sensorSamplingPeriodUs = if (active) SensorManager.SENSOR_DELAY_UI else SensorManager.SENSOR_DELAY_GAME,
            suspendedOptionalFeatures = suspended
        )
    }

    @VisibleForTesting
    internal fun resetForTesting(context: Context? = null) {
        synchronized(lock) {
            trimMemoryPressureFlag = false
            preferenceLoaded = false
            currentPreference = LowEndModePreference.AUTO
            _state.value = LowEndModeState()
            if (context != null) {
                try {
                    context.applicationContext
                        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .clear()
                        .commit()
                } catch (_: Throwable) {}
            }
        }
    }
}
