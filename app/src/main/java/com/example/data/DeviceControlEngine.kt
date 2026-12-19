package com.example.data

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.view.WindowManager
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// ==========================================
// 1. DATA MODELS
// ==========================================

data class OemGamingSpaceInfo(
    val name: String,
    val packageName: String,
    val activityName: String? = null,
    val isAvailable: Boolean = false,
    val note: String = "ZeroX Boost does not control OEM features directly; it provides direct 1-tap launching to the official manufacturer utility."
)

data class DeviceCapabilities(
    val androidVersion: String = Build.VERSION.RELEASE,
    val sdkInt: Int = Build.VERSION.SDK_INT,
    val manufacturer: String = Build.MANUFACTURER,
    val model: String = Build.MODEL,
    val currentRefreshRateHz: Float = 60f,
    val supportedRefreshRates: List<Float> = listOf(60f),
    val isBatterySaverOn: Boolean = false,
    val thermalStatusDesc: String = "Normal",
    val thermalStatusCode: Int = 0,
    val totalRamGb: Float = 0f,
    val availRamGb: Float = 0f,
    val canWriteSettings: Boolean = false,
    val canAccessDnd: Boolean = false,
    val isIgnoringBatteryOptimizations: Boolean = false,
    val isSustainedPerformanceSupported: Boolean = false,
    val isWifiLockSupported: Boolean = true,
    val oemGamingSpace: OemGamingSpaceInfo? = null
)

data class SystemControlState(
    val brightnessMode: Int = Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
    val brightnessLevel: Int = 128,
    val screenTimeoutMs: Int = 60000,
    val autoRotate: Int = 1,
    val dndFilter: Int = NotificationManager.INTERRUPTION_FILTER_ALL,
    val isWifiLockAcquired: Boolean = false
)

enum class ProfileType(val displayName: String, val autopilotTitle: String) {
    BALANCED("Balanced Profile", "Balanced Gaming"),
    SMOOTHNESS_FOCUS("Smoothness Focus Profile", "Maximum Stability"),
    BATTERY_FRIENDLY("Battery Friendly Profile", "Battery Friendly")
}

data class RestoreResult(
    val restoredAny: Boolean,
    val restoredSettings: List<String> = emptyList(),
    val skippedUserModified: List<String> = emptyList(),
    val clearedBaseline: Boolean = false,
    val permissionUnavailable: List<String> = emptyList(),
    val failedRetryable: List<String> = emptyList()
)

data class ProfileApplyResult(
    val profileType: ProfileType,
    val allAuthorizedApplied: Boolean,
    val missingPermissions: List<String> = emptyList(),
    val brightnessApplied: Boolean = false,
    val timeoutApplied: Boolean = false,
    val autoRotateApplied: Boolean = false,
    val dndApplied: Boolean = false,
    val wifiLockHeld: Boolean = false,
    val wifiLockDeferredForBattery: Boolean = false,
    val failedOperations: List<String> = emptyList()
)

data class OptimizationProfile(
    val type: ProfileType,
    val displayName: String,
    val description: String,
    val targetBrightnessMode: Int,
    val targetBrightnessLevel: Int,
    val targetTimeoutMs: Int,
    val targetAutoRotate: Int,
    val targetDndFilter: Int,
    val enableWifiLock: Boolean,
    val appliedAuthorizedSettings: List<String>,
    val manualRecommendations: List<String>
)

// ==========================================
// 2. DEVICE CONTROL ENGINE IMPLEMENTATION
// ==========================================

object DeviceControlEngine {

    const val BRIGHTNESS_KEEP_CURRENT = -1
    const val SMOOTHNESS_OPT_IN_BRIGHTNESS_LEVEL = 204

    private var wifiLock: WifiManager.WifiLock? = null

    @VisibleForTesting
    internal var restoreOrderHook: ((String) -> Unit)? = null

    @VisibleForTesting
    internal var systemIntWriteOverrideForTesting: ((String, Int) -> Boolean)? = null

    private fun putSystemInt(cr: android.content.ContentResolver, key: String, value: Int): Boolean {
        val override = systemIntWriteOverrideForTesting
        return override?.invoke(key, value) ?: Settings.System.putInt(cr, key, value)
    }

    data class CustomPreparationApplyResult(
        val results: List<GamePreparationSettingResult>,
        val hasRestorableBaseline: Boolean
    )

    @VisibleForTesting
    internal fun isWifiLockHeldForTesting(): Boolean = wifiLock?.isHeld == true
    private const val PREFS_APPLIED_TARGETS = "gameboost_applied_targets"
    private const val KEY_APPLIED_BRIGHTNESS_MODE = "applied_brightness_mode"
    private const val KEY_APPLIED_BRIGHTNESS_LEVEL = "applied_brightness_level"
    private const val KEY_APPLIED_TIMEOUT_MS = "applied_timeout_ms"
    private const val KEY_APPLIED_AUTO_ROTATE = "applied_auto_rotate"
    private const val KEY_APPLIED_DND_FILTER = "applied_dnd_filter"

    fun mapGamePerformanceModeToProfile(mode: PerformanceMode): ProfileType = when (mode) {
        PerformanceMode.PERFORMANCE_ASSISTANT -> ProfileType.SMOOTHNESS_FOCUS
        PerformanceMode.BATTERY_SAVER, PerformanceMode.THERMAL_PROTECTION -> ProfileType.BATTERY_FRIENDLY
        PerformanceMode.BALANCED -> ProfileType.BALANCED
    }

    fun mapProfileToGamePerformanceMode(profile: ProfileType): PerformanceMode = when (profile) {
        ProfileType.SMOOTHNESS_FOCUS -> PerformanceMode.PERFORMANCE_ASSISTANT
        ProfileType.BALANCED -> PerformanceMode.BALANCED
        ProfileType.BATTERY_FRIENDLY -> PerformanceMode.BATTERY_SAVER
    }

    // Known OEM Gaming Mode packages and launcher entry points
    private val KNOWN_OEM_PACKAGES = listOf(
        Triple("Samsung Game Launcher", "com.samsung.android.game.gamehome", null),
        Triple("Xiaomi Game Turbo", "com.miui.securitycenter", "com.miui.gamebooster.ui.GameBoosterMainLaunchActivity"),
        Triple("OnePlus / OPPO Game Space", "com.heos.gameSpace", null),
        Triple("ColorOS / Realme Games", "com.coloros.gamespace", null),
        Triple("Vivo Game Cube", "com.vivo.gamecube", null),
        Triple("ASUS ROG Armoury Crate", "com.asus.armourycrate", null),
        Triple("Motorola Game Time", "com.motorola.gametime", null),
        Triple("RedMagic Game Space", "com.cn.redmagic.gamecenter", null),
        Triple("ZTE Game Space", "com.redmagic.gamespace", null)
    )

    fun detectCapabilities(context: Context): DeviceCapabilities {
        var currentHz = 60f
        var supportedRates = listOf(60f)
        try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            if (display != null) {
                currentHz = display.refreshRate
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val modeRates = display.supportedModes.map { it.refreshRate.toInt().toFloat() }
                    if (modeRates.isNotEmpty()) {
                        supportedRates = modeRates.distinct().sortedDescending()
                    }
                } else {
                    supportedRates = listOf(currentHz, 60f).distinct().sortedDescending()
                }
            }
        } catch (_: Exception) {
            currentHz = 60f
            supportedRates = listOf(60f)
        }

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isBatterySaverOn = powerManager?.isPowerSaveMode ?: false

        var thermalStatusCode = 0
        var thermalStatusDesc = "Normal (No OS throttling)"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
            try {
                thermalStatusCode = powerManager.currentThermalStatus
                thermalStatusDesc = when (thermalStatusCode) {
                    PowerManager.THERMAL_STATUS_NONE -> "Normal (Level 0)"
                    PowerManager.THERMAL_STATUS_LIGHT -> "Light Thermal Load (Level 1)"
                    PowerManager.THERMAL_STATUS_MODERATE -> "Moderate Load (Level 2)"
                    PowerManager.THERMAL_STATUS_SEVERE -> "Severe Thermal Load (Level 3)"
                    PowerManager.THERMAL_STATUS_CRITICAL -> "Critical Throttling (Level 4)"
                    PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency Cooling (Level 5)"
                    PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown Imminent (Level 6)"
                    else -> "Thermal Level $thermalStatusCode"
                }
            } catch (_: Exception) {}
        }

        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        var totalRamGb = 0f
        var availRamGb = 0f
        if (activityManager != null) {
            try {
                activityManager.getMemoryInfo(memInfo)
                totalRamGb = memInfo.totalMem / (1024f * 1024f * 1024f)
                availRamGb = memInfo.availMem / (1024f * 1024f * 1024f)
            } catch (_: Exception) {}
        }

        val canWriteSettings = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.System.canWrite(context)
            } else true
        } catch (_: Exception) { false }

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val canAccessDnd = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && notificationManager != null) {
                notificationManager.isNotificationPolicyAccessGranted
            } else true
        } catch (_: Exception) { false }

        val isIgnoringBatteryOptimizations = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && powerManager != null) {
                powerManager.isIgnoringBatteryOptimizations(context.packageName)
            } else true
        } catch (_: Exception) { false }

        val isSustainedPerformanceSupported = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && powerManager != null) {
                powerManager.isSustainedPerformanceModeSupported
            } else false
        } catch (_: Exception) { false }

        val oemInfo = detectOemGamingSpace(context)

        return DeviceCapabilities(
            androidVersion = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            currentRefreshRateHz = currentHz,
            supportedRefreshRates = supportedRates,
            isBatterySaverOn = isBatterySaverOn,
            thermalStatusDesc = thermalStatusDesc,
            thermalStatusCode = thermalStatusCode,
            totalRamGb = totalRamGb,
            availRamGb = availRamGb,
            canWriteSettings = canWriteSettings,
            canAccessDnd = canAccessDnd,
            isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
            isSustainedPerformanceSupported = isSustainedPerformanceSupported,
            isWifiLockSupported = true,
            oemGamingSpace = oemInfo
        )
    }

    @Volatile
    private var sustainedPerformanceActive: Boolean = false

    @androidx.annotation.VisibleForTesting
    @Volatile
    internal var sustainedPerformanceSupportOverrideForTesting: Boolean? = null

    fun isSustainedPerformanceModeActive(): Boolean = sustainedPerformanceActive

    fun applySustainedPerformanceMode(activity: android.app.Activity?, enabled: Boolean): Boolean {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        return try {
            val pm = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val supported = sustainedPerformanceSupportOverrideForTesting
                ?: (pm?.isSustainedPerformanceModeSupported == true)
            if (supported) {
                activity.window?.setSustainedPerformanceMode(enabled)
                sustainedPerformanceActive = enabled
                true
            } else {
                if (!enabled) sustainedPerformanceActive = false
                false
            }
        } catch (_: Exception) {
            if (!enabled) sustainedPerformanceActive = false
            false
        }
    }

    /**
     * Safely disables window-scoped sustained performance mode if previously enabled by ZeroX
     * (e.g., on Activity ON_PAUSE / ON_DESTROY or session exit).
     */
    fun clearSustainedPerformanceMode(activity: android.app.Activity?): Boolean {
        if (!sustainedPerformanceActive) return false
        val cleared = applySustainedPerformanceMode(activity, false)
        sustainedPerformanceActive = false
        return cleared
    }

    private fun detectOemGamingSpace(context: Context): OemGamingSpaceInfo? {
        val pm = context.packageManager
        for ((name, pkg, activity) in KNOWN_OEM_PACKAGES) {
            try {
                if (activity != null) {
                    val intent = Intent().setClassName(pkg, activity)
                    if (intent.resolveActivity(pm) != null) {
                        return OemGamingSpaceInfo(name, pkg, activity, true)
                    }
                }
                val launchIntent = pm.getLaunchIntentForPackage(pkg)
                if (launchIntent != null) {
                    return OemGamingSpaceInfo(name, pkg, null, true)
                }
            } catch (_: Exception) {}
        }
        return null
    }

    fun launchOemGamingSpace(context: Context, info: OemGamingSpaceInfo): Boolean {
        if (!info.isAvailable) return false
        val pm = context.packageManager
        try {
            if (info.activityName != null) {
                val intent = Intent().apply {
                    setClassName(info.packageName, info.activityName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (intent.resolveActivity(pm) != null) {
                    context.startActivity(intent)
                    return true
                }
            }
            val launchIntent = pm.getLaunchIntentForPackage(info.packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null) {
                context.startActivity(launchIntent)
                return true
            }
        } catch (_: Exception) {}
        return false
    }

    fun getCurrentControlState(context: Context): SystemControlState {
        val contentResolver = context.contentResolver

        val brightnessMode = try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE)
        } catch (_: Exception) {
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        }

        val brightnessLevel = try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        } catch (_: Exception) {
            128
        }

        val timeoutMs = try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_OFF_TIMEOUT)
        } catch (_: Exception) {
            60000
        }

        val autoRotate = try {
            Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION)
        } catch (_: Exception) {
            1
        }

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val dndFilter = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && notificationManager != null && notificationManager.isNotificationPolicyAccessGranted) {
                notificationManager.currentInterruptionFilter
            } else {
                NotificationManager.INTERRUPTION_FILTER_ALL
            }
        } catch (_: Exception) {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }

        return SystemControlState(
            brightnessMode = brightnessMode,
            brightnessLevel = brightnessLevel,
            screenTimeoutMs = timeoutMs,
            autoRotate = autoRotate,
            dndFilter = dndFilter,
            isWifiLockAcquired = wifiLock?.isHeld == true
        )
    }

    fun getProfileDefinition(
        type: ProfileType,
        applySmoothnessBrightness: Boolean = OverlayPreferences.config.value.smoothnessBrightnessOptIn
    ): OptimizationProfile {
        return when (type) {
            ProfileType.BALANCED -> OptimizationProfile(
                type = ProfileType.BALANCED,
                displayName = "Balanced Profile",
                description = "Optimized balance between display clarity, notification moderation, and battery longevity.",
                targetBrightnessMode = Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
                targetBrightnessLevel = 150,
                targetTimeoutMs = 120000, // 2 minutes
                targetAutoRotate = 1, // Auto-rotate ON
                targetDndFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                enableWifiLock = false,
                appliedAuthorizedSettings = listOf(
                    "Set Screen Timeout to 2 Minutes",
                    "Enable Automatic Screen Brightness",
                    "Enable Accelerometer Auto-Rotate",
                    "Set Do Not Disturb to Priority Notifications"
                ),
                manualRecommendations = listOf(
                    "In Game Menu: Set graphics to Medium/High with 60 FPS cap.",
                    "Developer Options: Set Window & Transition animation scales to 0.5x."
                )
            )

            ProfileType.SMOOTHNESS_FOCUS -> OptimizationProfile(
                type = ProfileType.SMOOTHNESS_FOCUS,
                displayName = "Smoothness Focus Profile",
                description = if (applySmoothnessBrightness) {
                    "Maximum gameplay stability: locks screen rotation, extends screen timeout to 30 minutes, locks display brightness at 80% (opt-in), enables strict DND, and locks High-Performance Wi-Fi."
                } else {
                    "Maximum gameplay stability: keeps current display brightness, locks screen rotation, extends screen timeout to 30 minutes, enables strict DND, and locks High-Performance Wi-Fi."
                },
                targetBrightnessMode = if (applySmoothnessBrightness) {
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                } else {
                    BRIGHTNESS_KEEP_CURRENT
                },
                targetBrightnessLevel = if (applySmoothnessBrightness) {
                    SMOOTHNESS_OPT_IN_BRIGHTNESS_LEVEL // ~80% explicit opt-in
                } else {
                    BRIGHTNESS_KEEP_CURRENT
                },
                targetTimeoutMs = 1800000, // 30 minutes
                targetAutoRotate = 0, // Auto-rotate LOCKED
                targetDndFilter = NotificationManager.INTERRUPTION_FILTER_ALARMS,
                enableWifiLock = true,
                appliedAuthorizedSettings = listOf(
                    "Lock Screen Timeout to 30 Minutes (Prevents screen off during long matches)",
                    if (applySmoothnessBrightness) {
                        "Lock Display Brightness at 80% (204/255, opt-in)"
                    } else {
                        "Keep Current Display Brightness (80% lock is opt-in)"
                    },
                    "Lock Orientation / Disable Auto-Rotate (Prevents accidental tilt rotation)",
                    "Enable Strict Do Not Disturb (Blocks non-alarm popups)",
                    "Acquire High-Performance Wi-Fi Low Latency Lock"
                ),
                manualRecommendations = listOf(
                    "In Game Menu: Enable Target High Frame Rate in Graphics Settings.",
                    "Device Display Settings: Select highest available panel refresh rate (90Hz / 120Hz).",
                    "Developer Options: Set Animation Scale to 0.5x; Set USB to Charging Only."
                )
            )

            ProfileType.BATTERY_FRIENDLY -> OptimizationProfile(
                type = ProfileType.BATTERY_FRIENDLY,
                displayName = "Battery Friendly Profile",
                description = "Extends gaming session time: lowers screen brightness to 35%, sets 1-minute timeout, and disables unnecessary locks.",
                targetBrightnessMode = Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                targetBrightnessLevel = 90, // ~35%
                targetTimeoutMs = 60000, // 1 minute
                targetAutoRotate = 0,
                targetDndFilter = NotificationManager.INTERRUPTION_FILTER_ALL,
                enableWifiLock = false,
                appliedAuthorizedSettings = listOf(
                    "Set Screen Brightness to 35% Manual",
                    "Set Screen Timeout to 1 Minute",
                    "Disable Auto-Rotate",
                    "Restore Normal Notifications",
                    "Release Wi-Fi Low-Latency Lock"
                ),
                manualRecommendations = listOf(
                    "In Game Menu: Lower Graphic Resolution and Cap FPS to 30/45 FPS.",
                    "Android System Settings: Enable System Battery Saver Mode."
                )
            )
        }
    }

    suspend fun applyProfile(
        context: Context,
        profileType: ProfileType,
        database: GameBoostDatabase,
        applySmoothnessBrightness: Boolean = OverlayPreferences.config.value.smoothnessBrightnessOptIn,
        onPermissionRequired: (String) -> Unit
    ): Boolean = applyProfileDetailed(
        context = context,
        profileType = profileType,
        database = database,
        applySmoothnessBrightness = applySmoothnessBrightness,
        onPermissionRequired = onPermissionRequired
    ).allAuthorizedApplied

    suspend fun applyProfileDetailed(
        context: Context,
        profileType: ProfileType,
        database: GameBoostDatabase,
        applySmoothnessBrightness: Boolean = OverlayPreferences.config.value.smoothnessBrightnessOptIn,
        onPermissionRequired: (String) -> Unit
    ): ProfileApplyResult {
        val result = withContext(Dispatchers.IO) {
            SystemSettingsLock.mutex.withLock {
            val qbHandoff = QuickBoostEngine.consumeOriginalsForProfileHandoff(context)
            val currentState = getCurrentControlState(context)
            val dao = database.deviceControlDao()
            val profile = getProfileDefinition(profileType, applySmoothnessBrightness)

            val canWrite = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.System.canWrite(context) else true
            } catch (_: Exception) { false }

            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val canDnd = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && notificationManager != null) {
                    notificationManager.isNotificationPolicyAccessGranted
                } else true
            } catch (_: Exception) { false }

            val willChangeBrightnessMode = profile.targetBrightnessMode != BRIGHTNESS_KEEP_CURRENT
            val willChangeBrightnessLevel = willChangeBrightnessMode &&
                profile.targetBrightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL &&
                profile.targetBrightnessLevel != BRIGHTNESS_KEEP_CURRENT
            val effectiveOrigBrightnessMode = if (qbHandoff?.brightnessApplied == true && qbHandoff.origBrightnessMode != -1) {
                qbHandoff.origBrightnessMode
            } else {
                currentState.brightnessMode
            }
            val effectiveOrigBrightnessLevel = if (qbHandoff?.brightnessApplied == true && qbHandoff.origBrightnessLevel != -1) {
                qbHandoff.origBrightnessLevel
            } else {
                currentState.brightnessLevel
            }
            val effectiveOrigDnd = if (qbHandoff?.dndApplied == true && qbHandoff.origDndFilter != -1) {
                qbHandoff.origDndFilter
            } else {
                currentState.dndFilter
            }
            val effectiveOrigAutoRotate = if (qbHandoff?.autoRotateApplied == true && qbHandoff.origAutoRotate != -1) {
                qbHandoff.origAutoRotate
            } else {
                currentState.autoRotate
            }

            // 1. Record original baseline ONLY for settings GAMEBOOST will actually modify
            val existingSavedState = dao.getSavedSystemState()
            val existingTargets = readAppliedTargets(context)
            val recordBrightnessMode = canWrite && (willChangeBrightnessMode || qbHandoff?.brightnessApplied == true)
            val recordBrightnessLevel = canWrite && (willChangeBrightnessLevel || qbHandoff?.brightnessApplied == true)
            val baselineState = if (existingSavedState == null) {
                SavedSystemStateEntity(
                    id = "original_state",
                    timestamp = System.currentTimeMillis(),
                    originalBrightnessMode = if (recordBrightnessMode) effectiveOrigBrightnessMode else -1,
                    originalBrightnessLevel = if (recordBrightnessLevel) effectiveOrigBrightnessLevel else -1,
                    originalScreenTimeoutMs = if (canWrite) currentState.screenTimeoutMs else -1,
                    originalAutoRotate = if (canWrite) effectiveOrigAutoRotate else -1,
                    originalDndFilter = if (canDnd && notificationManager != null) effectiveOrigDnd else -1,
                    appliedProfileName = profileType.displayName,
                    lastAppliedTimestamp = System.currentTimeMillis()
                )
            } else {
                // Preserve existing original baselines and backfill any newly authorized fields
                existingSavedState.copy(
                    originalBrightnessMode = if (existingSavedState.originalBrightnessMode != -1) existingSavedState.originalBrightnessMode else if (recordBrightnessMode) effectiveOrigBrightnessMode else -1,
                    originalBrightnessLevel = if (existingSavedState.originalBrightnessLevel != -1) existingSavedState.originalBrightnessLevel else if (recordBrightnessLevel) effectiveOrigBrightnessLevel else -1,
                    originalScreenTimeoutMs = if (existingSavedState.originalScreenTimeoutMs != -1) existingSavedState.originalScreenTimeoutMs else if (canWrite) currentState.screenTimeoutMs else -1,
                    originalAutoRotate = if (existingSavedState.originalAutoRotate != -1) existingSavedState.originalAutoRotate else if (canWrite) effectiveOrigAutoRotate else -1,
                    originalDndFilter = if (existingSavedState.originalDndFilter != -1) existingSavedState.originalDndFilter else if (canDnd && notificationManager != null) effectiveOrigDnd else -1,
                    appliedProfileName = profileType.displayName,
                    lastAppliedTimestamp = System.currentTimeMillis()
                )
            }
            dao.saveSystemState(baselineState)

            var allApplied = true
            val missingPerms = mutableListOf<String>()
            val failedOps = mutableListOf<String>()
            var appliedBrightnessMode = -1
            var appliedBrightnessLevel = -1
            var appliedTimeoutMs = -1
            var appliedAutoRotate = -1
            var appliedDndFilter = -1

            var brightnessApplied = false
            var timeoutApplied = false
            var autoRotateApplied = false
            var dndApplied = false
            var wifiLockHeld = false

            // 2. Apply WRITE_SETTINGS adjustments if authorized and verify putInt return values
            if (canWrite) {
                try {
                    val cr = context.contentResolver
                    if (willChangeBrightnessMode) {
                        val modeOk = Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, profile.targetBrightnessMode)
                        if (modeOk) {
                            appliedBrightnessMode = profile.targetBrightnessMode
                        } else {
                            allApplied = false
                            failedOps.add("Screen Brightness Mode")
                        }

                        val levelOk = if (willChangeBrightnessLevel) {
                            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, profile.targetBrightnessLevel).also { ok ->
                                if (ok) {
                                    appliedBrightnessLevel = profile.targetBrightnessLevel
                                } else {
                                    allApplied = false
                                    failedOps.add("Screen Brightness Level")
                                }
                            }
                        } else {
                            true
                        }
                        brightnessApplied = modeOk && levelOk
                    } else {
                        // Keep Current brightness: do not modify system brightness or mark apply as failed
                        brightnessApplied = false
                    }

                    timeoutApplied = Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, profile.targetTimeoutMs)
                    if (timeoutApplied) {
                        appliedTimeoutMs = profile.targetTimeoutMs
                    } else {
                        allApplied = false
                        failedOps.add("Screen Timeout")
                    }

                    autoRotateApplied = Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, profile.targetAutoRotate)
                    if (autoRotateApplied) {
                        appliedAutoRotate = profile.targetAutoRotate
                    } else {
                        allApplied = false
                        failedOps.add("Auto-Rotate")
                    }
                } catch (_: Exception) {
                    allApplied = false
                    failedOps.add("System Settings Write")
                }
            } else {
                allApplied = false
                missingPerms.add("android.permission.WRITE_SETTINGS")
            }

            // 3. Apply DND Policy adjustments if authorized
            if (canDnd && notificationManager != null) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        notificationManager.setInterruptionFilter(profile.targetDndFilter)
                        appliedDndFilter = profile.targetDndFilter
                        dndApplied = true
                    }
                } catch (_: Exception) {
                    allApplied = false
                    failedOps.add("Do Not Disturb")
                }
            } else if (!canDnd) {
                allApplied = false
                missingPerms.add("android.permission.ACCESS_NOTIFICATION_POLICY")
            }

            saveAppliedTargets(
                context = context,
                brightnessMode = if (appliedBrightnessMode != -1) appliedBrightnessMode else existingTargets.brightnessMode,
                brightnessLevel = if (appliedBrightnessLevel != -1) appliedBrightnessLevel else existingTargets.brightnessLevel,
                timeoutMs = appliedTimeoutMs,
                autoRotate = appliedAutoRotate,
                dndFilter = appliedDndFilter
            )

            // 4. Wi-Fi Low Latency Lock (process-scoped ZeroX lock only; never modifies user Wi-Fi settings)
            var wifiLockDeferred = false
            if (profile.enableWifiLock) {
                val shouldDeferLock = shouldDeferWifiLockForPower(context)
                if (shouldDeferLock) {
                    releaseWifiLock()
                    wifiLockHeld = false
                    wifiLockDeferred = true
                } else {
                    wifiLockHeld = acquireWifiLock(context)
                    if (!wifiLockHeld) {
                        allApplied = false
                        failedOps.add("Wi-Fi Low-Latency Lock")
                    }
                }
            } else {
                releaseWifiLock()
                wifiLockHeld = false
            }

            ProfileApplyResult(
                profileType = profileType,
                allAuthorizedApplied = allApplied,
                missingPermissions = missingPerms.distinct(),
                brightnessApplied = brightnessApplied,
                timeoutApplied = timeoutApplied,
                autoRotateApplied = autoRotateApplied,
                dndApplied = dndApplied,
                wifiLockHeld = wifiLockHeld,
                wifiLockDeferredForBattery = wifiLockDeferred,
                failedOperations = failedOps.distinct()
            )
            }
        }

        if (result.missingPermissions.isNotEmpty()) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                result.missingPermissions.forEach { onPermissionRequired(it) }
            } else {
                withContext(Dispatchers.Main) {
                    result.missingPermissions.forEach { onPermissionRequired(it) }
                }
            }
        }

        return result
    }

    /**
     * Applies user-selected settings from [GamePreparationConfig] under the single
     * [SystemSettingsLock.mutex] and persists originals into the shared Room
     * `SavedSystemStateEntity("original_state")` so [SessionRestorationCoordinator]
     * remains the sole restoration owner across Quick Boost, Autopilot, and Game Preparation.
     */
    suspend fun applyCustomPreparationSettings(
        context: Context,
        database: GameBoostDatabase,
        config: GamePreparationConfig
    ): CustomPreparationApplyResult = withContext(Dispatchers.IO) {
        SystemSettingsLock.mutex.withLock {
            val safe = config.normalized()
            val qbHandoff = QuickBoostEngine.consumeOriginalsForProfileHandoff(context)
            val currentState = getCurrentControlState(context)
            val existingTargets = readAppliedTargets(context)
            val dao = database.deviceControlDao()
            val existingSavedState = dao.getSavedSystemState()

            val canWrite = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.System.canWrite(context) else true
            } catch (_: Exception) {
                false
            }
            val nm = try {
                context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            } catch (_: Exception) {
                null
            }
            val isDndSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && nm != null
            val canDnd = try {
                if (isDndSupported && nm != null) nm.isNotificationPolicyAccessGranted else false
            } catch (_: Exception) {
                false
            }

            val effOrigBrightnessMode = if (qbHandoff?.brightnessApplied == true && qbHandoff.origBrightnessMode != -1) {
                qbHandoff.origBrightnessMode
            } else {
                currentState.brightnessMode
            }
            val effOrigBrightnessLevel = if (qbHandoff?.brightnessApplied == true && qbHandoff.origBrightnessLevel != -1) {
                qbHandoff.origBrightnessLevel
            } else {
                currentState.brightnessLevel
            }
            val effOrigDnd = if (qbHandoff?.dndApplied == true && qbHandoff.origDndFilter != -1) {
                qbHandoff.origDndFilter
            } else {
                currentState.dndFilter
            }
            val effOrigAutoRotate = if (qbHandoff?.autoRotateApplied == true && qbHandoff.origAutoRotate != -1) {
                qbHandoff.origAutoRotate
            } else {
                currentState.autoRotate
            }

            val results = mutableListOf<GamePreparationSettingResult>()
            var appliedBrightnessMode = existingTargets.brightnessMode
            var appliedBrightnessLevel = existingTargets.brightnessLevel
            var appliedTimeoutMs = existingTargets.timeoutMs
            val appliedAutoRotate = existingTargets.autoRotate
            var appliedDndFilter = existingTargets.dndFilter

            var didApplyBrightness = false
            var didApplyTimeout = false
            var didApplyDnd = false

            // A. Do Not Disturb
            if (safe.enableDnd) {
                if (!isDndSupported || nm == null) {
                    results.add(
                        GamePreparationSettingResult(
                            key = PreparationSettingKey.DO_NOT_DISTURB,
                            title = "Do Not Disturb",
                            summary = "Not supported on this Android version",
                            status = PreparationSettingStatus.UNSUPPORTED,
                            detail = "Notification Policy access requires Android 6.0 or newer."
                        )
                    )
                } else if (!canDnd) {
                    results.add(
                        GamePreparationSettingResult(
                            key = PreparationSettingKey.DO_NOT_DISTURB,
                            title = "Do Not Disturb",
                            summary = "Notification Policy access required",
                            status = PreparationSettingStatus.PERMISSION_REQUIRED,
                            detail = "Grant Do Not Disturb access in Android Settings to mute non-priority interruptions."
                        )
                    )
                } else {
                    try {
                        nm.setInterruptionFilter(safe.dndFilter)
                        appliedDndFilter = safe.dndFilter
                        didApplyDnd = true
                        results.add(
                            GamePreparationSettingResult(
                                key = PreparationSettingKey.DO_NOT_DISTURB,
                                title = "Do Not Disturb",
                                summary = GamePreparationManager.formatDndLabel(safe.dndFilter),
                                status = PreparationSettingStatus.APPLIED,
                                detail = "Original state saved (${GamePreparationManager.formatDndLabel(effOrigDnd)})."
                            )
                        )
                    } catch (e: Exception) {
                        results.add(
                            GamePreparationSettingResult(
                                key = PreparationSettingKey.DO_NOT_DISTURB,
                                title = "Do Not Disturb",
                                summary = "Could not apply DND filter",
                                status = PreparationSettingStatus.FAILED,
                                detail = e.message ?: "System declined Notification Policy change."
                            )
                        )
                    }
                }
            } else {
                results.add(
                    GamePreparationSettingResult(
                        key = PreparationSettingKey.DO_NOT_DISTURB,
                        title = "Do Not Disturb",
                        summary = "Not selected",
                        status = PreparationSettingStatus.SKIPPED,
                        detail = "Kept current notification policy."
                    )
                )
            }

            val cr = context.contentResolver

            // B. Screen Brightness (optional, opt-in)
            if (safe.adjustBrightness) {
                if (!canWrite) {
                    results.add(
                        GamePreparationSettingResult(
                            key = PreparationSettingKey.SCREEN_BRIGHTNESS,
                            title = "Screen Brightness",
                            summary = "Modify System Settings access required",
                            status = PreparationSettingStatus.PERMISSION_REQUIRED,
                            detail = "Grant Modify System Settings permission so ZeroX can adjust and later restore brightness."
                        )
                    )
                } else {
                    try {
                        val modeOk = putSystemInt(
                            cr,
                            Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                        )
                        val levelOk = if (modeOk) {
                            putSystemInt(cr, Settings.System.SCREEN_BRIGHTNESS, safe.targetBrightnessLevel)
                        } else {
                            false
                        }
                        if (modeOk && levelOk) {
                            appliedBrightnessMode = Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                            appliedBrightnessLevel = safe.targetBrightnessLevel
                            didApplyBrightness = true
                            val pct = GamePreparationManager.brightnessToPercent(safe.targetBrightnessLevel)
                            results.add(
                                GamePreparationSettingResult(
                                    key = PreparationSettingKey.SCREEN_BRIGHTNESS,
                                    title = "Screen Brightness",
                                    summary = "Manual $pct%",
                                    status = PreparationSettingStatus.APPLIED,
                                    detail = "Original brightness saved for restoration."
                                )
                            )
                        } else {
                            results.add(
                                GamePreparationSettingResult(
                                    key = PreparationSettingKey.SCREEN_BRIGHTNESS,
                                    title = "Screen Brightness",
                                    summary = "System write declined",
                                    status = PreparationSettingStatus.FAILED,
                                    detail = "Android did not accept the brightness update."
                                )
                            )
                        }
                    } catch (e: Exception) {
                        results.add(
                            GamePreparationSettingResult(
                                key = PreparationSettingKey.SCREEN_BRIGHTNESS,
                                title = "Screen Brightness",
                                summary = "Could not update brightness",
                                status = PreparationSettingStatus.FAILED,
                                detail = e.message ?: "System write error."
                            )
                        )
                    }
                }
            } else {
                results.add(
                    GamePreparationSettingResult(
                        key = PreparationSettingKey.SCREEN_BRIGHTNESS,
                        title = "Screen Brightness",
                        summary = "Keep current",
                        status = PreparationSettingStatus.SKIPPED,
                        detail = "Current brightness preserved."
                    )
                )
            }

            // C. Screen Timeout
            if (safe.adjustScreenTimeout) {
                if (!canWrite) {
                    results.add(
                        GamePreparationSettingResult(
                            key = PreparationSettingKey.SCREEN_TIMEOUT,
                            title = "Screen Timeout",
                            summary = "Modify System Settings access required",
                            status = PreparationSettingStatus.PERMISSION_REQUIRED,
                            detail = "Grant Modify System Settings permission so ZeroX can adjust and restore screen timeout."
                        )
                    )
                } else {
                    try {
                        val ok = putSystemInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, safe.targetTimeoutMs)
                        if (ok) {
                            appliedTimeoutMs = safe.targetTimeoutMs
                            didApplyTimeout = true
                            results.add(
                                GamePreparationSettingResult(
                                    key = PreparationSettingKey.SCREEN_TIMEOUT,
                                    title = "Screen Timeout",
                                    summary = GamePreparationManager.formatTimeoutLabel(safe.targetTimeoutMs),
                                    status = PreparationSettingStatus.APPLIED,
                                    detail = "Original timeout saved (${GamePreparationManager.formatTimeoutLabel(currentState.screenTimeoutMs)})."
                                )
                            )
                        } else {
                            results.add(
                                GamePreparationSettingResult(
                                    key = PreparationSettingKey.SCREEN_TIMEOUT,
                                    title = "Screen Timeout",
                                    summary = "System write declined",
                                    status = PreparationSettingStatus.FAILED,
                                    detail = "Android did not accept the timeout update."
                                )
                            )
                        }
                    } catch (e: Exception) {
                        results.add(
                            GamePreparationSettingResult(
                                key = PreparationSettingKey.SCREEN_TIMEOUT,
                                title = "Screen Timeout",
                                summary = "Could not update timeout",
                                status = PreparationSettingStatus.FAILED,
                                detail = e.message ?: "System write error."
                            )
                        )
                    }
                }
            } else {
                results.add(
                    GamePreparationSettingResult(
                        key = PreparationSettingKey.SCREEN_TIMEOUT,
                        title = "Screen Timeout",
                        summary = "Not selected",
                        status = PreparationSettingStatus.SKIPPED,
                        detail = "Kept current screen timeout."
                    )
                )
            }

            val recordBrightness = didApplyBrightness || qbHandoff?.brightnessApplied == true
            val recordTimeout = didApplyTimeout
            val recordAutoRotate = qbHandoff?.autoRotateApplied == true
            val recordDnd = didApplyDnd || qbHandoff?.dndApplied == true

            val anyNewBaselineField = recordBrightness || recordTimeout || recordAutoRotate || recordDnd
            if (anyNewBaselineField) {
                val now = System.currentTimeMillis()
                val updatedBaseline = if (existingSavedState == null) {
                    SavedSystemStateEntity(
                        id = "original_state",
                        timestamp = now,
                        originalBrightnessMode = if (recordBrightness) effOrigBrightnessMode else -1,
                        originalBrightnessLevel = if (recordBrightness) effOrigBrightnessLevel else -1,
                        originalScreenTimeoutMs = if (recordTimeout) currentState.screenTimeoutMs else -1,
                        originalAutoRotate = if (recordAutoRotate) effOrigAutoRotate else -1,
                        originalDndFilter = if (recordDnd) effOrigDnd else -1,
                        appliedProfileName = "Game Preparation",
                        lastAppliedTimestamp = now
                    )
                } else {
                    existingSavedState.copy(
                        originalBrightnessMode = if (existingSavedState.originalBrightnessMode != -1) existingSavedState.originalBrightnessMode else if (recordBrightness) effOrigBrightnessMode else -1,
                        originalBrightnessLevel = if (existingSavedState.originalBrightnessLevel != -1) existingSavedState.originalBrightnessLevel else if (recordBrightness) effOrigBrightnessLevel else -1,
                        originalScreenTimeoutMs = if (existingSavedState.originalScreenTimeoutMs != -1) existingSavedState.originalScreenTimeoutMs else if (recordTimeout) currentState.screenTimeoutMs else -1,
                        originalAutoRotate = if (existingSavedState.originalAutoRotate != -1) existingSavedState.originalAutoRotate else if (recordAutoRotate) effOrigAutoRotate else -1,
                        originalDndFilter = if (existingSavedState.originalDndFilter != -1) existingSavedState.originalDndFilter else if (recordDnd) effOrigDnd else -1,
                        appliedProfileName = existingSavedState.appliedProfileName.ifBlank { "Game Preparation" },
                        lastAppliedTimestamp = now
                    )
                }
                dao.saveSystemState(updatedBaseline)
                saveAppliedTargets(
                    context = context,
                    brightnessMode = appliedBrightnessMode,
                    brightnessLevel = appliedBrightnessLevel,
                    timeoutMs = appliedTimeoutMs,
                    autoRotate = appliedAutoRotate,
                    dndFilter = appliedDndFilter
                )
                val currentOwner = SessionLifecycleMarker.getProfileBaselineOwner(context)
                if (currentOwner == BaselineOwner.NONE || currentOwner == BaselineOwner.MANUAL_PROFILE) {
                    SessionLifecycleMarker.recordProfileBaselineOwner(context, BaselineOwner.GAME_PREPARATION)
                }
            }

            CustomPreparationApplyResult(
                results = results,
                hasRestorableBaseline = anyNewBaselineField || existingSavedState != null
            )
        }
    }

    suspend fun restoreOriginalSettings(
        context: Context,
        database: GameBoostDatabase
    ): Boolean = restoreOriginalSettingsDetailed(context, database).let { it.restoredAny || it.clearedBaseline }

    suspend fun restoreOriginalSettingsDetailed(
        context: Context,
        database: GameBoostDatabase
    ): RestoreResult = withContext(Dispatchers.IO) {
        SystemSettingsLock.mutex.withLock {
        // 1. Restore any active Quick Boost overrides first so DeviceControlEngine checks against session targets accurately
        restoreOrderHook?.invoke("quick_boost")
        val qbResult = QuickBoostEngine.restoreIfActiveDetailed(context)

        val dao = database.deviceControlDao()
        val savedState = dao.getSavedSystemState() ?: run {
            restoreOrderHook?.invoke("wifi_lock")
            releaseWifiLock()
            clearAppliedTargets(context)
            SessionLifecycleMarker.clearProfileBaselineOwner(context)
            return@withContext RestoreResult(
                restoredAny = qbResult.restoredAny,
                restoredSettings = qbResult.restoredSettings,
                skippedUserModified = qbResult.skippedUserModified,
                clearedBaseline = qbResult.status != QuickBoostRestoreStatus.NO_ACTIVE_CHANGES && !qbResult.hasRemainingBaseline,
                permissionUnavailable = qbResult.permissionUnavailable,
                failedRetryable = qbResult.failedRetryable
            )
        }
        restoreOrderHook?.invoke("device_control")

        val canWrite = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.System.canWrite(context) else true
        } catch (_: Exception) { false }

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val canDnd = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && notificationManager != null) {
                notificationManager.isNotificationPolicyAccessGranted
            } else true
        } catch (_: Exception) { false }

        val currentState = getCurrentControlState(context)
        val targets = readAppliedTargets(context)

        val restoredSettings = mutableListOf<String>()
        val skippedUserModified = mutableListOf<String>()
        val cr = context.contentResolver

        var writeFailed = false
        var dndFailed = false

        if (canWrite) {
            try {
                // Only restore brightness if user didn't manually change brightness mode or manual brightness level
                val userModifiedMode = targets.brightnessMode != -1 && currentState.brightnessMode != targets.brightnessMode
                val userModifiedLevel = targets.brightnessLevel != -1 && currentState.brightnessLevel != targets.brightnessLevel
                if (savedState.originalBrightnessMode != -1 || savedState.originalBrightnessLevel != -1) {
                    if (userModifiedMode || userModifiedLevel) {
                        skippedUserModified.add("Screen Brightness")
                    } else {
                        var didRestoreBrightness = false
                        if (savedState.originalBrightnessLevel != -1) {
                            if (putSystemInt(cr, Settings.System.SCREEN_BRIGHTNESS, savedState.originalBrightnessLevel)) {
                                didRestoreBrightness = true
                            } else {
                                writeFailed = true
                            }
                        }
                        if (savedState.originalBrightnessMode != -1) {
                            if (putSystemInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, savedState.originalBrightnessMode)) {
                                didRestoreBrightness = true
                            } else {
                                writeFailed = true
                            }
                        }
                        if (didRestoreBrightness) restoredSettings.add("Screen Brightness")
                    }
                }

                if (savedState.originalScreenTimeoutMs != -1) {
                    if (targets.timeoutMs != -1 && currentState.screenTimeoutMs != targets.timeoutMs) {
                        skippedUserModified.add("Screen Timeout")
                    } else {
                        if (putSystemInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, savedState.originalScreenTimeoutMs)) {
                            restoredSettings.add("Screen Timeout")
                        } else {
                            writeFailed = true
                        }
                    }
                }

                if (savedState.originalAutoRotate != -1) {
                    if (targets.autoRotate != -1 && currentState.autoRotate != targets.autoRotate) {
                        skippedUserModified.add("Auto-Rotate")
                    } else {
                        if (putSystemInt(cr, Settings.System.ACCELEROMETER_ROTATION, savedState.originalAutoRotate)) {
                            restoredSettings.add("Auto-Rotate")
                        } else {
                            writeFailed = true
                        }
                    }
                }
            } catch (_: Exception) {
                writeFailed = true
            }
        }

        if (canDnd && notificationManager != null && savedState.originalDndFilter != -1) {
            try {
                if (targets.dndFilter != -1 && currentState.dndFilter != targets.dndFilter) {
                    skippedUserModified.add("Do Not Disturb")
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    notificationManager.setInterruptionFilter(savedState.originalDndFilter)
                    restoredSettings.add("Do Not Disturb")
                }
            } catch (_: Exception) {
                dndFailed = true
            }
        }

        val hadWifiLock = wifiLock?.isHeld == true
        restoreOrderHook?.invoke("wifi_lock")
        releaseWifiLock()
        if (hadWifiLock) {
            restoredSettings.add("Wi-Fi Low-Latency Lock")
        }

        val hasWriteSaved = savedState.originalBrightnessMode != -1 ||
            savedState.originalBrightnessLevel != -1 ||
            savedState.originalScreenTimeoutMs != -1 ||
            savedState.originalAutoRotate != -1
        val hasDndSaved = savedState.originalDndFilter != -1
        val writeHandled = !hasWriteSaved || (canWrite && !writeFailed)
        val dndHandled = !hasDndSaved || (canDnd && !dndFailed)

        val permissionUnavailable = mutableListOf<String>().apply {
            addAll(qbResult.permissionUnavailable)
            if (hasWriteSaved && !canWrite) add("Modify System Settings")
            if (hasDndSaved && !canDnd) add("Do Not Disturb")
        }.distinct()
        val failedRetryable = mutableListOf<String>().apply {
            addAll(qbResult.failedRetryable)
            if (hasWriteSaved && canWrite && writeFailed) add("Modify System Settings")
            if (hasDndSaved && canDnd && dndFailed) add("Do Not Disturb")
        }.distinct()
        val allRestored = (qbResult.restoredSettings + restoredSettings).distinct()
        val allSkipped = (qbResult.skippedUserModified + skippedUserModified).distinct()

        if (writeHandled && dndHandled) {
            dao.clearSavedSystemState()
            clearAppliedTargets(context)
            SessionLifecycleMarker.clearProfileBaselineOwner(context)
            return@withContext RestoreResult(
                restoredAny = allRestored.isNotEmpty(),
                restoredSettings = allRestored,
                skippedUserModified = allSkipped,
                clearedBaseline = !qbResult.hasRemainingBaseline,
                permissionUnavailable = permissionUnavailable,
                failedRetryable = failedRetryable
            )
        } else {
            // Keep only the settings whose permissions were revoked/missing or writes failed so they aren't lost
            val updatedBaseline = savedState.copy(
                originalBrightnessMode = if (writeHandled) -1 else savedState.originalBrightnessMode,
                originalBrightnessLevel = if (writeHandled) -1 else savedState.originalBrightnessLevel,
                originalScreenTimeoutMs = if (writeHandled) -1 else savedState.originalScreenTimeoutMs,
                originalAutoRotate = if (writeHandled) -1 else savedState.originalAutoRotate,
                originalDndFilter = if (dndHandled) -1 else savedState.originalDndFilter
            )
            dao.saveSystemState(updatedBaseline)
            return@withContext RestoreResult(
                restoredAny = allRestored.isNotEmpty(),
                restoredSettings = allRestored,
                skippedUserModified = allSkipped,
                clearedBaseline = false,
                permissionUnavailable = permissionUnavailable,
                failedRetryable = failedRetryable
            )
        }
        }
    }

    private data class AppliedTargets(
        val brightnessMode: Int = -1,
        val brightnessLevel: Int = -1,
        val timeoutMs: Int = -1,
        val autoRotate: Int = -1,
        val dndFilter: Int = -1
    )

    private fun saveAppliedTargets(
        context: Context,
        brightnessMode: Int,
        brightnessLevel: Int,
        timeoutMs: Int,
        autoRotate: Int,
        dndFilter: Int
    ) {
        try {
            context.applicationContext.getSharedPreferences(PREFS_APPLIED_TARGETS, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_APPLIED_BRIGHTNESS_MODE, brightnessMode)
                .putInt(KEY_APPLIED_BRIGHTNESS_LEVEL, brightnessLevel)
                .putInt(KEY_APPLIED_TIMEOUT_MS, timeoutMs)
                .putInt(KEY_APPLIED_AUTO_ROTATE, autoRotate)
                .putInt(KEY_APPLIED_DND_FILTER, dndFilter)
                .apply()
        } catch (_: Exception) {}
    }

    private fun readAppliedTargets(context: Context): AppliedTargets {
        return try {
            val p = context.applicationContext.getSharedPreferences(PREFS_APPLIED_TARGETS, Context.MODE_PRIVATE)
            AppliedTargets(
                brightnessMode = p.getInt(KEY_APPLIED_BRIGHTNESS_MODE, -1),
                brightnessLevel = p.getInt(KEY_APPLIED_BRIGHTNESS_LEVEL, -1),
                timeoutMs = p.getInt(KEY_APPLIED_TIMEOUT_MS, -1),
                autoRotate = p.getInt(KEY_APPLIED_AUTO_ROTATE, -1),
                dndFilter = p.getInt(KEY_APPLIED_DND_FILTER, -1)
            )
        } catch (_: Exception) {
            AppliedTargets()
        }
    }

    private fun clearAppliedTargets(context: Context) {
        try {
            context.applicationContext.getSharedPreferences(PREFS_APPLIED_TARGETS, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
        } catch (_: Exception) {}
    }

    /**
     * Adjusts system brightness from the HUD overlay, sidebar, or Device Control screen while
     * capturing the original brightness mode/level baseline (including Auto-Brightness) and
     * updating [AppliedTargets] under [SystemSettingsLock.mutex].
     */
    suspend fun applyManualBrightnessAdjustment(
        context: Context,
        database: GameBoostDatabase,
        mode: Int,
        level: Int
    ): Boolean = withContext(Dispatchers.IO) {
        SystemSettingsLock.mutex.withLock {
            val canWrite = try {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(context)
            } catch (_: Exception) {
                false
            }
            if (!canWrite) return@withLock false

            val clampedLevel = level.coerceIn(1, 255)
            val safeMode = if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) {
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            } else {
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            }

            val qbHandoff = QuickBoostEngine.consumeOriginalsForProfileHandoff(context)
            val currentState = getCurrentControlState(context)
            val existingTargets = readAppliedTargets(context)
            val dao = database.deviceControlDao()
            val existingSavedState = dao.getSavedSystemState()

            val effectiveOrigMode = when {
                existingSavedState != null && existingSavedState.originalBrightnessMode != -1 ->
                    existingSavedState.originalBrightnessMode
                qbHandoff?.brightnessApplied == true && qbHandoff.origBrightnessMode != -1 ->
                    qbHandoff.origBrightnessMode
                else -> currentState.brightnessMode
            }
            val effectiveOrigLevel = when {
                existingSavedState != null && existingSavedState.originalBrightnessLevel != -1 ->
                    existingSavedState.originalBrightnessLevel
                qbHandoff?.brightnessApplied == true && qbHandoff.origBrightnessLevel != -1 ->
                    qbHandoff.origBrightnessLevel
                else -> currentState.brightnessLevel
            }
            val effectiveOrigAutoRotate = when {
                existingSavedState != null && existingSavedState.originalAutoRotate != -1 ->
                    existingSavedState.originalAutoRotate
                qbHandoff?.autoRotateApplied == true && qbHandoff.origAutoRotate != -1 ->
                    qbHandoff.origAutoRotate
                else -> -1
            }
            val effectiveOrigDnd = when {
                existingSavedState != null && existingSavedState.originalDndFilter != -1 ->
                    existingSavedState.originalDndFilter
                qbHandoff?.dndApplied == true && qbHandoff.origDndFilter != -1 ->
                    qbHandoff.origDndFilter
                else -> -1
            }

            val ok = setBrightness(context, safeMode, clampedLevel)
            if (!ok) return@withLock false

            val resultingState = getCurrentControlState(context)
            val targetBrightnessLevel = if (safeMode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) {
                clampedLevel
            } else {
                resultingState.brightnessLevel
            }

            val now = System.currentTimeMillis()
            val updatedBaseline = if (existingSavedState == null) {
                SavedSystemStateEntity(
                    id = "original_state",
                    timestamp = now,
                    originalBrightnessMode = effectiveOrigMode,
                    originalBrightnessLevel = effectiveOrigLevel,
                    originalScreenTimeoutMs = -1,
                    originalAutoRotate = effectiveOrigAutoRotate,
                    originalDndFilter = effectiveOrigDnd,
                    appliedProfileName = "HUD Brightness",
                    lastAppliedTimestamp = now
                )
            } else {
                existingSavedState.copy(
                    originalBrightnessMode = effectiveOrigMode,
                    originalBrightnessLevel = effectiveOrigLevel,
                    originalAutoRotate = effectiveOrigAutoRotate,
                    originalDndFilter = effectiveOrigDnd,
                    appliedProfileName = existingSavedState.appliedProfileName.ifBlank { "HUD Brightness" },
                    lastAppliedTimestamp = now
                )
            }
            dao.saveSystemState(updatedBaseline)

            saveAppliedTargets(
                context = context,
                brightnessMode = safeMode,
                brightnessLevel = targetBrightnessLevel,
                timeoutMs = existingTargets.timeoutMs,
                autoRotate = if (existingTargets.autoRotate != -1) {
                    existingTargets.autoRotate
                } else if (qbHandoff?.autoRotateApplied == true) {
                    qbHandoff.targetAutoRotate
                } else {
                    -1
                },
                dndFilter = if (existingTargets.dndFilter != -1) {
                    existingTargets.dndFilter
                } else if (qbHandoff?.dndApplied == true) {
                    qbHandoff.targetDndFilter
                } else {
                    -1
                }
            )

            if (SessionLifecycleMarker.getProfileBaselineOwner(context) == BaselineOwner.NONE) {
                SessionLifecycleMarker.recordProfileBaselineOwner(context, BaselineOwner.MANUAL_PROFILE)
            }
            true
        }
    }

    internal fun setBrightness(context: Context, mode: Int, level: Int): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) return false
        return try {
            val cr = context.contentResolver
            val levelOk = if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) {
                putSystemInt(cr, Settings.System.SCREEN_BRIGHTNESS, level.coerceIn(1, 255))
            } else {
                true
            }
            val modeOk = putSystemInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, mode)
            modeOk && levelOk
        } catch (_: Exception) { false }
    }

    suspend fun applyAutoRotateWithBaseline(
        context: Context,
        database: GameBoostDatabase,
        rotate: Int
    ): Boolean = withContext(Dispatchers.IO) {
        SystemSettingsLock.mutex.withLock {
            val canWrite = try {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(context)
            } catch (_: Exception) {
                false
            }
            if (!canWrite) return@withLock false

            val qbHandoff = QuickBoostEngine.consumeOriginalsForProfileHandoff(context)
            val currentState = getCurrentControlState(context)
            val existingTargets = readAppliedTargets(context)
            val dao = database.deviceControlDao()
            val existingSavedState = dao.getSavedSystemState()

            val effectiveOrigAutoRotate = when {
                existingSavedState != null && existingSavedState.originalAutoRotate != -1 ->
                    existingSavedState.originalAutoRotate
                qbHandoff?.autoRotateApplied == true && qbHandoff.origAutoRotate != -1 ->
                    qbHandoff.origAutoRotate
                else -> currentState.autoRotate
            }

            val ok = try {
                putSystemInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, rotate)
            } catch (_: Exception) {
                false
            }
            if (!ok) return@withLock false

            val now = System.currentTimeMillis()
            val updatedBaseline = if (existingSavedState == null) {
                SavedSystemStateEntity(
                    id = "original_state",
                    timestamp = now,
                    originalBrightnessMode = if (qbHandoff?.brightnessApplied == true) qbHandoff.origBrightnessMode else -1,
                    originalBrightnessLevel = if (qbHandoff?.brightnessApplied == true) qbHandoff.origBrightnessLevel else -1,
                    originalScreenTimeoutMs = -1,
                    originalAutoRotate = effectiveOrigAutoRotate,
                    originalDndFilter = if (qbHandoff?.dndApplied == true) qbHandoff.origDndFilter else -1,
                    appliedProfileName = "Command Center",
                    lastAppliedTimestamp = now
                )
            } else {
                existingSavedState.copy(
                    originalAutoRotate = effectiveOrigAutoRotate,
                    appliedProfileName = existingSavedState.appliedProfileName.ifBlank { "Command Center" },
                    lastAppliedTimestamp = now
                )
            }
            dao.saveSystemState(updatedBaseline)

            saveAppliedTargets(
                context = context,
                brightnessMode = existingTargets.brightnessMode,
                brightnessLevel = existingTargets.brightnessLevel,
                timeoutMs = existingTargets.timeoutMs,
                autoRotate = rotate,
                dndFilter = existingTargets.dndFilter
            )

            if (SessionLifecycleMarker.getProfileBaselineOwner(context) == BaselineOwner.NONE) {
                SessionLifecycleMarker.recordProfileBaselineOwner(context, BaselineOwner.GAME_PREPARATION)
            }
            true
        }
    }

    fun setScreenTimeout(context: Context, timeoutMs: Int): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) return false
        return try {
            putSystemInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, timeoutMs)
        } catch (_: Exception) { false }
    }

    fun setAutoRotate(context: Context, rotate: Int): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) return false
        return try {
            putSystemInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, rotate)
        } catch (_: Exception) { false }
    }

    fun setDndFilter(context: Context, filter: Int): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !nm.isNotificationPolicyAccessGranted) return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                nm.setInterruptionFilter(filter)
            }
            true
        } catch (_: Exception) { false }
    }

    fun acquireWifiLock(context: Context): Boolean {
        if (wifiLock?.isHeld == true) return true
        return try {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wifiManager.createWifiLock(mode, "ZeroXBoost_WifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
            wifiLock?.isHeld == true
        } catch (_: Exception) {
            wifiLock = null
            false
        }
    }

    /**
     * Checks whether Android Battery Saver is active or battery level is at/below the configured
     * low-battery threshold so ZeroX can avoid unnecessary Wi-Fi low-latency lock power draw.
     */
    internal fun shouldDeferWifiLockForPower(
        context: Context,
        thresholdPercent: Int = OverlayPreferences.config.value.lowBatteryThresholdPercent
    ): Boolean {
        return try {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm?.isPowerSaveMode == true) return true
            val batteryIntent = context.applicationContext.registerReceiver(
                null,
                android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)
            ) ?: return false
            val level = batteryIntent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
            val scale = batteryIntent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
            if (level < 0 || scale <= 0) return false
            val pct = (level * 100) / scale
            pct <= thresholdPercent.coerceIn(10, 50)
        } catch (_: Exception) {
            false
        }
    }

    fun isWifiLockHeld(): Boolean = try {
        wifiLock?.isHeld == true
    } catch (_: Exception) {
        false
    }

    /**
     * Releases ZeroX's own process-scoped WifiManager.WifiLock if currently held.
     * Never modifies user-configured Android Wi-Fi settings.
     */
    fun releaseWifiLockIfHeld(): Boolean {
        val wasHeld = isWifiLockHeld()
        if (wasHeld) {
            releaseWifiLock()
        }
        return wasHeld
    }

    fun releaseWifiLock() {
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
            wifiLock = null
        } catch (_: Exception) {}
    }
}
