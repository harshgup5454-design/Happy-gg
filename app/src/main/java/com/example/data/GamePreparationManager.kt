package com.example.data

import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Per-setting outcome reported after executing ZeroX Game Preparation.
 */
enum class PreparationSettingStatus(val label: String) {
    APPLIED("Applied"),
    PERMISSION_REQUIRED("Permission Required"),
    UNSUPPORTED("Unsupported"),
    FAILED("Failed"),
    SKIPPED("Skipped")
}

/**
 * Supported non-root Android settings managed by ZeroX Game Preparation.
 */
enum class PreparationSettingKey {
    DO_NOT_DISTURB,
    SCREEN_BRIGHTNESS,
    SCREEN_TIMEOUT,
    BACKGROUND_WORKLOAD
}

/**
 * User-configurable options for ZeroX Game Preparation — One-Tap Gaming Setup.
 *
 * Defaults are conservative and safe for battery-constrained devices:
 * - Brightness adjustment is opt-in (false) so current display brightness is preserved unless enabled.
 * - DND uses Priority mode by default to mute non-priority interruptions while respecting alarms.
 * - Screen timeout defaults to 5 minutes (300,000 ms) during gameplay.
 * - ZeroX background workload reduction pauses nonessential in-app polling and clears transient caches.
 */
data class GamePreparationConfig(
    val enableDnd: Boolean = true,
    val dndFilter: Int = NotificationManager.INTERRUPTION_FILTER_PRIORITY,
    val adjustBrightness: Boolean = false,
    val targetBrightnessLevel: Int = 128,
    val adjustScreenTimeout: Boolean = true,
    val targetTimeoutMs: Int = 300_000,
    val reduceZeroXBackgroundWorkload: Boolean = true
) {
    fun normalized(): GamePreparationConfig {
        val safeFilter = when (dndFilter) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> dndFilter
            else -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
        }
        val safeTimeout = if (targetTimeoutMs in ALLOWED_TIMEOUTS_MS) targetTimeoutMs else 300_000
        return copy(
            dndFilter = safeFilter,
            targetBrightnessLevel = targetBrightnessLevel.coerceIn(1, 255),
            targetTimeoutMs = safeTimeout
        )
    }

    companion object {
        val ALLOWED_TIMEOUTS_MS: List<Int> = listOf(
            60_000,     // 1 min
            120_000,    // 2 min
            300_000,    // 5 min
            600_000,    // 10 min
            1_800_000   // 30 min
        )
    }
}

data class GamePreparationSettingResult(
    val key: PreparationSettingKey,
    val title: String,
    val summary: String,
    val status: PreparationSettingStatus,
    val detail: String
)

/**
 * Planned change item displayed inside the pre-apply confirmation dialog.
 */
data class GamePreparationPlannedChange(
    val key: PreparationSettingKey,
    val title: String,
    val targetDescription: String,
    val permissionReady: Boolean,
    val isSupported: Boolean
)

/**
 * Honest one-shot snapshot of legitimate Android memory, battery saver, and permission states.
 * Unavailable values are explicitly marked rather than fabricated.
 */
data class GamePreparationDeviceSnapshot(
    val availableRamGb: Float = -1f,
    val totalRamGb: Float = -1f,
    val memoryUsagePercent: Int = -1,
    val isLowMemory: Boolean = false,
    val isMemoryAvailable: Boolean = false,
    val isPowerSaveMode: Boolean = false,
    val isPowerSaveAvailable: Boolean = false,
    val batteryLevelPercent: Int = -1,
    val isCharging: Boolean = false,
    val canWriteSettings: Boolean = false,
    val canAccessDnd: Boolean = false,
    val isDndSupported: Boolean = true,
    val isWriteSettingsSupported: Boolean = true,
    val currentBrightnessMode: Int = -1,
    val currentBrightnessLevel: Int = -1,
    val currentTimeoutMs: Int = -1,
    val currentDndFilter: Int = NotificationManager.INTERRUPTION_FILTER_UNKNOWN,
    val isDeveloperOptionsSupported: Boolean = false
)

data class GamePreparationApplyResult(
    val results: List<GamePreparationSettingResult> = emptyList(),
    val appliedCount: Int = 0,
    val workloadSuspended: Boolean = false,
    val hasRestorableBaseline: Boolean = false,
    val timestampMs: Long = 0L
)

data class GamePreparationUiState(
    val config: GamePreparationConfig = GamePreparationConfig(),
    val snapshot: GamePreparationDeviceSnapshot = GamePreparationDeviceSnapshot(),
    val isActive: Boolean = false,
    val isBackgroundWorkloadSuspended: Boolean = false,
    val isApplying: Boolean = false,
    val isRestoring: Boolean = false,
    val hasPendingBaseline: Boolean = false,
    val lastApplyResult: GamePreparationApplyResult? = null,
    val lastRestoreResult: RestoreResult? = null,
    val statusMessage: String? = null
)

/**
 * Developer Options manual-review item explaining both potential benefit and real drawbacks.
 */
data class DeveloperOptionGuidanceItem(
    val title: String,
    val whatItDoes: String,
    val possibleDrawback: String
)

/**
 * Lightweight, non-AI, native Android manager for ZeroX Game Preparation — One-Tap Gaming Setup.
 *
 * Restoration ownership contract:
 * - Does NOT maintain a separate system-settings baseline or rival restore path.
 * - Delegates all system-setting baseline capture and writes to [DeviceControlEngine.applyCustomPreparationSettings]
 *   under [SystemSettingsLock.mutex], reusing the single Room `SavedSystemStateEntity`.
 * - All setting restoration executes through [SessionRestorationCoordinator.restoreAllSessionSettings],
 *   which notifies [onSessionRestored] so workload suspension and active flags stay synchronized.
 */
object GamePreparationManager {

    private const val PREFS_NAME = "zerox_game_preparation_prefs"
    private const val KEY_INTRO_COMPLETED = "intro_completed"
    private const val KEY_ENABLE_DND = "enable_dnd"
    private const val KEY_DND_FILTER = "dnd_filter"
    private const val KEY_ADJUST_BRIGHTNESS = "adjust_brightness"
    private const val KEY_BRIGHTNESS_LEVEL = "brightness_level"
    private const val KEY_ADJUST_TIMEOUT = "adjust_timeout"
    private const val KEY_TIMEOUT_MS = "timeout_ms"
    private const val KEY_REDUCE_WORKLOAD = "reduce_workload"
    private const val KEY_PREP_ACTIVE = "prep_active"
    private const val KEY_WORKLOAD_SUSPENDED = "workload_suspended"

    private val _isBackgroundWorkloadSuspended = MutableStateFlow(false)
    val isBackgroundWorkloadSuspended: StateFlow<Boolean> = _isBackgroundWorkloadSuspended.asStateFlow()

    @VisibleForTesting
    internal var allowIntroInRobolectricForTesting: Boolean = false

    val developerOptionsGuidance: List<DeveloperOptionGuidanceItem> = listOf(
        DeveloperOptionGuidanceItem(
            title = "Window & Transition Animation Scale",
            whatItDoes = "Optional manual UI setting (e.g., 0.5x) that shortens Android launcher and dialog transitions.",
            possibleDrawback = "Does not increase in-game 3D frame rate; setting to Off can break or make certain app UI transitions look abrupt."
        ),
        DeveloperOptionGuidanceItem(
            title = "Background Process Limit",
            whatItDoes = "Standard Android developer toggle that restricts cached background processes system-wide.",
            possibleDrawback = "May delay messaging/call notifications, force frequent app reloads, and increase battery drain when switching apps."
        ),
        DeveloperOptionGuidanceItem(
            title = "Disable HW Overlays / Force 4x MSAA",
            whatItDoes = "Debugging switches intended for graphics developers inspecting GPU rendering.",
            possibleDrawback = "Enabling Force 4x MSAA significantly increases GPU load, heat, and battery drain and lowers frame rates on entry-level GPUs. Leave off for normal gaming."
        )
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isIntroCompleted(context: Context): Boolean {
        return try {
            prefs(context).getBoolean(KEY_INTRO_COMPLETED, false)
        } catch (_: Exception) {
            false
        }
    }

    fun shouldShowFirstTimeIntro(context: Context): Boolean = !isIntroCompleted(context)

    fun setIntroCompleted(context: Context, completed: Boolean = true) {
        try {
            prefs(context).edit().putBoolean(KEY_INTRO_COMPLETED, completed).apply()
        } catch (_: Exception) {}
    }

    fun loadConfig(context: Context): GamePreparationConfig {
        return try {
            val p = prefs(context)
            GamePreparationConfig(
                enableDnd = p.getBoolean(KEY_ENABLE_DND, true),
                dndFilter = p.getInt(KEY_DND_FILTER, NotificationManager.INTERRUPTION_FILTER_PRIORITY),
                adjustBrightness = p.getBoolean(KEY_ADJUST_BRIGHTNESS, false),
                targetBrightnessLevel = p.getInt(KEY_BRIGHTNESS_LEVEL, 128),
                adjustScreenTimeout = p.getBoolean(KEY_ADJUST_TIMEOUT, true),
                targetTimeoutMs = p.getInt(KEY_TIMEOUT_MS, 300_000),
                reduceZeroXBackgroundWorkload = p.getBoolean(KEY_REDUCE_WORKLOAD, true)
            ).normalized()
        } catch (_: Exception) {
            GamePreparationConfig()
        }
    }

    fun saveConfig(context: Context, config: GamePreparationConfig): GamePreparationConfig {
        val safe = config.normalized()
        try {
            prefs(context).edit()
                .putBoolean(KEY_ENABLE_DND, safe.enableDnd)
                .putInt(KEY_DND_FILTER, safe.dndFilter)
                .putBoolean(KEY_ADJUST_BRIGHTNESS, safe.adjustBrightness)
                .putInt(KEY_BRIGHTNESS_LEVEL, safe.targetBrightnessLevel)
                .putBoolean(KEY_ADJUST_TIMEOUT, safe.adjustScreenTimeout)
                .putInt(KEY_TIMEOUT_MS, safe.targetTimeoutMs)
                .putBoolean(KEY_REDUCE_WORKLOAD, safe.reduceZeroXBackgroundWorkload)
                .apply()
        } catch (_: Exception) {}
        return safe
    }

    fun isPreparationActive(context: Context): Boolean {
        return try {
            prefs(context).getBoolean(KEY_PREP_ACTIVE, false)
        } catch (_: Exception) {
            false
        }
    }

    fun setPreparationActive(context: Context, active: Boolean) {
        try {
            prefs(context).edit().putBoolean(KEY_PREP_ACTIVE, active).apply()
        } catch (_: Exception) {}
    }

    fun setWorkloadSuspended(context: Context, suspended: Boolean) {
        _isBackgroundWorkloadSuspended.update { suspended }
        try {
            prefs(context).edit().putBoolean(KEY_WORKLOAD_SUSPENDED, suspended).apply()
        } catch (_: Exception) {}
    }

    fun readPersistedWorkloadSuspended(context: Context): Boolean {
        return try {
            val flag = prefs(context).getBoolean(KEY_WORKLOAD_SUSPENDED, false)
            _isBackgroundWorkloadSuspended.update { flag }
            flag
        } catch (_: Exception) {
            _isBackgroundWorkloadSuspended.value
        }
    }

    /**
     * One-shot, lightweight device info read using ordinary Android SDK APIs.
     * No continuous polling or background scans.
     */
    fun captureDeviceSnapshot(context: Context): GamePreparationDeviceSnapshot {
        val appContext = context.applicationContext

        var availGb = -1f
        var totalGb = -1f
        var memUsagePct = -1
        var isLowMem = false
        var memAvailable = false
        try {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val info = ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                if (info.totalMem > 0L) {
                    val gb = 1024f * 1024f * 1024f
                    totalGb = info.totalMem / gb
                    availGb = info.availMem.coerceAtLeast(0L) / gb
                    val used = (totalGb - availGb).coerceAtLeast(0f)
                    memUsagePct = ((used / totalGb) * 100f).toInt().coerceIn(0, 100)
                    isLowMem = info.lowMemory
                    memAvailable = true
                }
            }
        } catch (_: Exception) {}

        var powerSaveMode = false
        var powerSaveAvailable = false
        try {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                powerSaveMode = pm.isPowerSaveMode
                powerSaveAvailable = true
            }
        } catch (_: Exception) {}

        var batteryPct = -1
        var isCharging = false
        try {
            val batteryIntent = appContext.registerReceiver(
                null,
                android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            val level = batteryIntent?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryIntent?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) {
                batteryPct = ((level * 100) / scale).coerceIn(0, 100)
            }
            val status = batteryIntent?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1) ?: -1
            isCharging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
                status == android.os.BatteryManager.BATTERY_STATUS_FULL
        } catch (_: Exception) {}

        val isWriteSettingsSupported = true
        val canWrite = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.System.canWrite(appContext)
            } else true
        } catch (_: Exception) {
            false
        }

        val nm = try {
            appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        } catch (_: Exception) {
            null
        }
        val isDndSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && nm != null
        val canDnd = try {
            if (isDndSupported && nm != null) nm.isNotificationPolicyAccessGranted else false
        } catch (_: Exception) {
            false
        }

        val cr = appContext.contentResolver
        val curBrightnessMode = try {
            Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE)
        } catch (_: Exception) { -1 }
        val curBrightnessLevel = try {
            Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS)
        } catch (_: Exception) { -1 }
        val curTimeoutMs = try {
            Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT)
        } catch (_: Exception) { -1 }
        val curDndFilter = try {
            if (isDndSupported && canDnd && nm != null) {
                nm.currentInterruptionFilter
            } else {
                NotificationManager.INTERRUPTION_FILTER_UNKNOWN
            }
        } catch (_: Exception) {
            NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        }

        val devOptionsSupported = try {
            val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            appContext.packageManager?.resolveActivity(intent, 0) != null
        } catch (_: Exception) {
            false
        }

        return GamePreparationDeviceSnapshot(
            availableRamGb = availGb,
            totalRamGb = totalGb,
            memoryUsagePercent = memUsagePct,
            isLowMemory = isLowMem,
            isMemoryAvailable = memAvailable,
            isPowerSaveMode = powerSaveMode,
            isPowerSaveAvailable = powerSaveAvailable,
            batteryLevelPercent = batteryPct,
            isCharging = isCharging,
            canWriteSettings = canWrite,
            canAccessDnd = canDnd,
            isDndSupported = isDndSupported,
            isWriteSettingsSupported = isWriteSettingsSupported,
            currentBrightnessMode = curBrightnessMode,
            currentBrightnessLevel = curBrightnessLevel,
            currentTimeoutMs = curTimeoutMs,
            currentDndFilter = curDndFilter,
            isDeveloperOptionsSupported = devOptionsSupported
        )
    }

    /**
     * Builds the transparent preview list shown inside the confirmation dialog before applying.
     */
    fun buildPlannedChanges(
        config: GamePreparationConfig,
        snapshot: GamePreparationDeviceSnapshot
    ): List<GamePreparationPlannedChange> {
        val safe = config.normalized()
        val list = mutableListOf<GamePreparationPlannedChange>()
        if (safe.enableDnd) {
            val modeLabel = if (safe.dndFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS) {
                "Alarms Only"
            } else {
                "Priority Only"
            }
            list.add(
                GamePreparationPlannedChange(
                    key = PreparationSettingKey.DO_NOT_DISTURB,
                    title = "Do Not Disturb",
                    targetDescription = "Enable $modeLabel (original DND state will be saved & restored)",
                    permissionReady = snapshot.canAccessDnd,
                    isSupported = snapshot.isDndSupported
                )
            )
        }
        if (safe.adjustBrightness) {
            val pct = brightnessToPercent(safe.targetBrightnessLevel)
            list.add(
                GamePreparationPlannedChange(
                    key = PreparationSettingKey.SCREEN_BRIGHTNESS,
                    title = "Screen Brightness",
                    targetDescription = "Set manual brightness to $pct% (original brightness saved & restored)",
                    permissionReady = snapshot.canWriteSettings,
                    isSupported = snapshot.isWriteSettingsSupported
                )
            )
        }
        if (safe.adjustScreenTimeout) {
            list.add(
                GamePreparationPlannedChange(
                    key = PreparationSettingKey.SCREEN_TIMEOUT,
                    title = "Screen Timeout",
                    targetDescription = "Set screen timeout to ${formatTimeoutLabel(safe.targetTimeoutMs)} (original timeout saved & restored)",
                    permissionReady = snapshot.canWriteSettings,
                    isSupported = snapshot.isWriteSettingsSupported
                )
            )
        }
        if (safe.reduceZeroXBackgroundWorkload) {
            list.add(
                GamePreparationPlannedChange(
                    key = PreparationSettingKey.BACKGROUND_WORKLOAD,
                    title = "ZeroX Background Workload",
                    targetDescription = "Pause nonessential ZeroX polling & clear transient UI caches (does not stop other apps)",
                    permissionReady = true,
                    isSupported = true
                )
            )
        }
        return list
    }

    /**
     * Applies only user-selected, authorized, and supported preparation settings through
     * [DeviceControlEngine.applyCustomPreparationSettings] under [SystemSettingsLock.mutex],
     * preserving single-owner restoration via [SessionRestorationCoordinator].
     */
    suspend fun applyPreparation(
        context: Context,
        database: GameBoostDatabase,
        config: GamePreparationConfig,
        onSuspendZeroXWorkload: () -> Unit = {}
    ): GamePreparationApplyResult {
        val appContext = context.applicationContext
        val safeConfig = saveConfig(appContext, config)

        val systemResults = DeviceControlEngine.applyCustomPreparationSettings(
            context = appContext,
            database = database,
            config = safeConfig
        )

        val allResults = systemResults.results.toMutableList()
        var workloadSuspended = false

        if (safeConfig.reduceZeroXBackgroundWorkload) {
            try {
                withContext(Dispatchers.Main.immediate) {
                    onSuspendZeroXWorkload()
                }
                setWorkloadSuspended(appContext, true)
                workloadSuspended = true
                allResults.add(
                    GamePreparationSettingResult(
                        key = PreparationSettingKey.BACKGROUND_WORKLOAD,
                        title = "ZeroX Background Workload",
                        summary = "Nonessential ZeroX polling paused & UI caches cleared",
                        status = PreparationSettingStatus.APPLIED,
                        detail = "Active session tracking and restoration remain ready. Other apps were not force-stopped."
                    )
                )
            } catch (e: Exception) {
                allResults.add(
                    GamePreparationSettingResult(
                        key = PreparationSettingKey.BACKGROUND_WORKLOAD,
                        title = "ZeroX Background Workload",
                        summary = "Unable to pause ZeroX background tasks",
                        status = PreparationSettingStatus.FAILED,
                        detail = e.message ?: "Unexpected error while suspending ZeroX tasks."
                    )
                )
            }
        } else {
            allResults.add(
                GamePreparationSettingResult(
                    key = PreparationSettingKey.BACKGROUND_WORKLOAD,
                    title = "ZeroX Background Workload",
                    summary = "Not selected",
                    status = PreparationSettingStatus.SKIPPED,
                    detail = "Kept current ZeroX task schedule."
                )
            )
        }

        val appliedCount = allResults.count { it.status == PreparationSettingStatus.APPLIED }
        val active = systemResults.hasRestorableBaseline || workloadSuspended
        setPreparationActive(appContext, active)

        return GamePreparationApplyResult(
            results = allResults,
            appliedCount = appliedCount,
            workloadSuspended = workloadSuspended,
            hasRestorableBaseline = systemResults.hasRestorableBaseline,
            timestampMs = System.currentTimeMillis()
        )
    }

    /**
     * Synchronizes Game Preparation state after [SessionRestorationCoordinator.restoreAllSessionSettings]
     * finishes. Keeps `isPreparationActive` true when a baseline remains un-restored (permission revoked
     * or write failure) so restoration stays retryable.
     */
    fun onSessionRestored(context: Context, result: RestoreResult) {
        val appContext = context.applicationContext
        val hasFailuresOrMissingPerms = result.failedRetryable.isNotEmpty() ||
            result.permissionUnavailable.isNotEmpty()
        if (!hasFailuresOrMissingPerms && (result.clearedBaseline || !isPreparationActive(appContext))) {
            setWorkloadSuspended(appContext, false)
            setPreparationActive(appContext, false)
        } else if (result.clearedBaseline) {
            setWorkloadSuspended(appContext, false)
            setPreparationActive(appContext, false)
        } else if (isWorkloadSuspendedOnly(result)) {
            setWorkloadSuspended(appContext, false)
            setPreparationActive(appContext, false)
        }
    }

    private fun isWorkloadSuspendedOnly(result: RestoreResult): Boolean {
        return result.permissionUnavailable.isEmpty() &&
            result.failedRetryable.isEmpty() &&
            result.restoredSettings.isEmpty() &&
            result.skippedUserModified.isEmpty()
    }

    /**
     * Opens Android Developer Options manually for user review when supported.
     * Never attempts to modify protected Developer Options automatically.
     */
    fun openDeveloperOptions(context: Context): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (context.packageManager?.resolveActivity(intent, 0) != null) {
                context.startActivity(intent)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun openDndAccessSettings(context: Context): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openWriteSettingsScreen(context: Context): Boolean {
        return try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Settings.ACTION_DISPLAY_SETTINGS).apply {
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun brightnessToPercent(level: Int): Int =
        ((level.coerceIn(1, 255) * 100f) / 255f).toInt().coerceIn(1, 100)

    fun formatTimeoutLabel(timeoutMs: Int): String {
        if (timeoutMs <= 0) return "Unavailable"
        val seconds = timeoutMs / 1000
        return when {
            seconds < 60 -> "${seconds}s"
            seconds % 60 == 0 -> "${seconds / 60} min"
            else -> "${seconds / 60}m ${seconds % 60}s"
        }
    }

    fun formatDndLabel(filter: Int): String = when (filter) {
        NotificationManager.INTERRUPTION_FILTER_ALL -> "Off (All Notifications)"
        NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "Priority Only"
        NotificationManager.INTERRUPTION_FILTER_ALARMS -> "Alarms Only"
        NotificationManager.INTERRUPTION_FILTER_NONE -> "Total Silence"
        else -> "Unavailable"
    }

    @VisibleForTesting
    internal fun resetForTesting(context: Context) {
        _isBackgroundWorkloadSuspended.update { false }
        allowIntroInRobolectricForTesting = false
        try {
            prefs(context).edit().clear().commit()
        } catch (_: Exception) {}
    }
}
