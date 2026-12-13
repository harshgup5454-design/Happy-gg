package com.example.smartgaming

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.example.data.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Potentially resource-intensive background app information.
 */
data class BackgroundAppItem(
    val packageName: String,
    val appName: String,
    val importanceCategory: String,
    val advice: String
)

/**
 * Transparent summary of automatic power-saving workload reductions when Android Battery Saver
 * is enabled or battery level is at or below the configured low-battery threshold.
 * Note: Battery percentage alone does not determine game FPS; these changes only reduce ZeroX's
 * own background telemetry, network probes, and optional Wi-Fi low-latency lock overhead.
 */
data class LowBatteryBackoffStatus(
    val isActive: Boolean = false,
    val reasons: List<String> = emptyList(),
    val activeOptimizations: List<String> = emptyList()
)

/**
 * Live Autopilot State
 */
data class AutopilotState(
    val isAutopilotEnabled: Boolean = false,
    val activeProfile: ProfileType = ProfileType.BALANCED,
    val targetGameTitle: String = "Free Fire MAX",
    val targetGamePackage: String = "com.dts.freefiremax",
    val isSessionActive: Boolean = false,
    val wasAutoDetected: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val detectionStatus: String = "Manual launch mode",
    val sessionStartTimeMs: Long = 0L,
    val sessionStartElapsedMs: Long = 0L,
    val sessionDurationSeconds: Int = 0,
    val monitoringIntervalMs: Long = 30_000L,
    val appliedSettings: List<String> = emptyList(),
    val skippedSettings: List<String> = emptyList(),
    val restoredDetails: List<String> = emptyList(),
    val missingPermissions: List<String> = emptyList(),
    val thermalStatus: String = "Normal",
    val isThermalThrottlingRisk: Boolean = false,
    val ramAvailableGb: Float = 0f,
    val batteryLevel: Int = 100,
    val isLowBatteryBackoffActive: Boolean = false,
    val lowBatteryBackoffReasons: List<String> = emptyList(),
    val activeLowBatteryOptimizations: List<String> = emptyList(),
    val networkLatencyMs: Int = -1,
    val networkJitterMs: Int = 0,
    val networkType: String = "Unknown",
    val protectionStatus: GamingProtectionStatus = GamingProtectionStatus(),
    val lastSessionSummary: String = "Idle. Turn on Autopilot to apply display and Do Not Disturb settings when launching games."
)

object SmartGamingManager {

    @androidx.annotation.VisibleForTesting
    internal var elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() }

    private val _autopilotState = MutableStateFlow(AutopilotState())
    val autopilotState: StateFlow<AutopilotState> = _autopilotState.asStateFlow()

    private val _backgroundApps = MutableStateFlow<List<BackgroundAppItem>>(emptyList())
    val backgroundApps: StateFlow<List<BackgroundAppItem>> = _backgroundApps.asStateFlow()

    fun getIntervalForProfile(profile: ProfileType): Long = when (profile) {
        ProfileType.SMOOTHNESS_FOCUS -> 20_000L
        ProfileType.BALANCED -> 30_000L
        ProfileType.BATTERY_FRIENDLY -> 45_000L
    }

    /**
     * Evaluates whether ZeroX should reduce its own nonessential background workload based on
     * Android Battery Saver or the configured low-battery threshold. Essential session tracking
     * and restoration via SessionRestorationCoordinator are always preserved.
     */
    fun evaluateLowBatteryBackoff(
        batteryLevelPercent: Int,
        isPowerSaveMode: Boolean,
        thresholdPercent: Int = OverlayPreferences.config.value.lowBatteryThresholdPercent
    ): LowBatteryBackoffStatus {
        val clampedThreshold = thresholdPercent.coerceIn(10, 50)
        val reasons = mutableListOf<String>()
        if (isPowerSaveMode) {
            reasons.add("Android Battery Saver is enabled")
        }
        if (batteryLevelPercent in 0..clampedThreshold) {
            reasons.add("Battery at $batteryLevelPercent% (≤ $clampedThreshold% threshold)")
        }
        if (reasons.isEmpty()) {
            return LowBatteryBackoffStatus(isActive = false)
        }
        return LowBatteryBackoffStatus(
            isActive = true,
            reasons = reasons,
            activeOptimizations = listOf(
                "Automatic network ping probes suspended",
                "Nonessential HUD & benchmark telemetry intervals lengthened",
                "ZeroX Wi-Fi low-latency lock deferred (system Wi-Fi settings unchanged)",
                "Session tracking & baseline restoration remain active"
            )
        )
    }

    fun setAutopilotMasterEnabled(enabled: Boolean) {
        _autopilotState.update { it.copy(isAutopilotEnabled = enabled) }
    }

    fun setTargetProfile(profile: ProfileType) {
        _autopilotState.update {
            it.copy(
                activeProfile = profile,
                monitoringIntervalMs = getIntervalForProfile(profile)
            )
        }
    }

    fun setTargetGame(title: String, packageName: String) {
        _autopilotState.update {
            it.copy(targetGameTitle = title, targetGamePackage = packageName)
        }
    }

    fun updateNetworkTelemetry(netStats: NetworkStats) {
        _autopilotState.update { current ->
            current.copy(
                networkLatencyMs = netStats.pingMs,
                networkJitterMs = netStats.jitterMs,
                networkType = if (netStats.isConnected) netStats.connectionType else "Offline"
            )
        }
    }

    fun refreshUsageAccessStatus(context: Context): Boolean {
        _autopilotState.update { current ->
            current.copy(
                usageAccessGranted = false,
                detectionStatus = "Manual ZeroX Boost session launch only (no cross-app usage tracking)"
            )
        }
        return false
    }

    fun updateSessionTelemetry(
        stats: DeviceStats,
        sessionSeconds: Int = _autopilotState.value.sessionDurationSeconds,
        longSessionReminderMinutes: Int = 45,
        precomputedProtection: GamingProtectionStatus? = null
    ) {
        val protection = precomputedProtection ?: GamingProtectionEngine.evaluate(
            stats = stats,
            sessionSeconds = sessionSeconds,
            longSessionThresholdMinutes = longSessionReminderMinutes
        )
        val backoff = evaluateLowBatteryBackoff(
            batteryLevelPercent = stats.batteryLevelPercent,
            isPowerSaveMode = stats.isPowerSaveMode
        )
        _autopilotState.update { current ->
            current.copy(
                sessionDurationSeconds = sessionSeconds,
                thermalStatus = stats.powerManagerThermalStatus,
                isThermalThrottlingRisk = protection.isThermalThrottling || protection.overallSeverity == ProtectionSeverity.CRITICAL,
                ramAvailableGb = stats.availableMemoryGb,
                batteryLevel = stats.batteryLevelPercent,
                isLowBatteryBackoffActive = backoff.isActive,
                lowBatteryBackoffReasons = backoff.reasons,
                activeLowBatteryOptimizations = backoff.activeOptimizations,
                protectionStatus = protection
            )
        }
    }

    private fun buildProfileTelemetryBreakdown(
        profileDef: OptimizationProfile,
        applyResult: ProfileApplyResult,
        intervalMs: Long,
        isNoHudMode: Boolean = false
    ): Triple<List<String>, List<String>, List<String>> {
        val applied = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val missingPerms = mutableListOf<String>()

        val missingWrite = applyResult.missingPermissions.contains("android.permission.WRITE_SETTINGS")
        if (missingWrite) {
            missingPerms.add("Modify System Settings (for brightness, screen timeout & rotation)")
            skipped.add("Display brightness, screen timeout & auto-rotate skipped (permission missing)")
        } else {
            if (profileDef.targetBrightnessMode == DeviceControlEngine.BRIGHTNESS_KEEP_CURRENT) {
                skipped.add("Display brightness kept at current setting (80% lock is opt-in)")
            } else if (applyResult.brightnessApplied) {
                applied.add(
                    if (profileDef.targetBrightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) {
                        "Display brightness set to Automatic"
                    } else {
                        "Display brightness locked at ${(profileDef.targetBrightnessLevel * 100) / 255}% Manual"
                    }
                )
            } else {
                skipped.add("Display brightness skipped (system write declined)")
            }
            if (applyResult.timeoutApplied) {
                applied.add("Screen timeout set to ${profileDef.targetTimeoutMs / 60000} min")
            } else {
                skipped.add("Screen timeout skipped (system write declined)")
            }
            if (applyResult.autoRotateApplied) {
                applied.add(if (profileDef.targetAutoRotate == 0) "Auto-rotate locked" else "Auto-rotate enabled")
            } else {
                skipped.add("Auto-rotate skipped (system write declined)")
            }
        }

        val missingDnd = applyResult.missingPermissions.contains("android.permission.ACCESS_NOTIFICATION_POLICY")
        if (missingDnd) {
            missingPerms.add("Do Not Disturb Access (to mute mid-game call rings)")
            skipped.add("Do Not Disturb filter skipped (Notification Policy access missing)")
        } else if (applyResult.dndApplied) {
            applied.add("Do Not Disturb policy applied")
        } else {
            skipped.add("Do Not Disturb policy failed to apply")
        }

        if (profileDef.enableWifiLock) {
            when {
                applyResult.wifiLockDeferredForBattery -> {
                    skipped.add("Wi-Fi low-latency lock paused (low battery; system Wi-Fi settings unchanged)")
                }
                applyResult.wifiLockHeld -> {
                    applied.add("Wi-Fi Low-Latency lock acquired")
                }
                else -> {
                    skipped.add("Wi-Fi Low-Latency lock unavailable (not held by system)")
                }
            }
        } else {
            applied.add("Standard Wi-Fi power profile maintained")
        }

        if (isNoHudMode) {
            skipped.add("No-HUD Mode: floating sidebar and background polling off")
        } else {
            applied.add("Thermal & battery telemetry monitoring (${intervalMs / 1000}s cadence)")
        }
        skipped.add("In-game graphics, sensitivity & FPS caps: Read-only (OS sandbox)")
        return Triple(applied, skipped, missingPerms)
    }

    suspend fun switchActiveProfile(
        context: Context,
        profileType: ProfileType,
        database: GameBoostDatabase,
        onPermissionRequired: (String) -> Unit = {}
    ): ProfileApplyResult {
        val profileDef = DeviceControlEngine.getProfileDefinition(profileType)
        val applyResult = DeviceControlEngine.applyProfileDetailed(
            context = context,
            profileType = profileType,
            database = database,
            onPermissionRequired = onPermissionRequired
        )
        val intervalMs = getIntervalForProfile(profileType)
        val (applied, skipped, missingPerms) = buildProfileTelemetryBreakdown(profileDef, applyResult, intervalMs)

        _autopilotState.update { current ->
            val modePrefix = if (current.isSessionActive) {
                if (current.wasAutoDetected) "Active (Auto-Detected)" else "Active (Manual)"
            } else {
                "Overlay Applied"
            }
            val issueNote = when {
                missingPerms.isNotEmpty() -> " Missing permissions for some system settings."
                applyResult.failedOperations.isNotEmpty() -> " Partial apply (${applyResult.failedOperations.joinToString(", ")} failed)."
                else -> ""
            }
            current.copy(
                activeProfile = profileType,
                monitoringIntervalMs = intervalMs,
                appliedSettings = applied,
                skippedSettings = skipped,
                missingPermissions = missingPerms,
                lastSessionSummary = "$modePrefix: ${profileType.autopilotTitle} loaded for ${current.targetGameTitle}.$issueNote"
            )
        }
        return applyResult
    }

    suspend fun startSmartGamingSession(
        context: Context,
        profileType: ProfileType,
        database: GameBoostDatabase,
        wasAutoDetected: Boolean = false,
        isNoHudMode: Boolean = false,
        applySmoothnessBrightness: Boolean = OverlayPreferences.config.value.smoothnessBrightnessOptIn,
        onPermissionRequired: (String) -> Unit
    ): Boolean {
        if (_autopilotState.value.isSessionActive) return true

        val profileDef = DeviceControlEngine.getProfileDefinition(profileType, applySmoothnessBrightness)
        val applyResult = DeviceControlEngine.applyProfileDetailed(
            context = context,
            profileType = profileType,
            database = database,
            applySmoothnessBrightness = applySmoothnessBrightness,
            onPermissionRequired = onPermissionRequired
        )
        val owner = when {
            isNoHudMode -> BaselineOwner.NO_HUD_SESSION
            wasAutoDetected || _autopilotState.value.isAutopilotEnabled -> BaselineOwner.AUTOPILOT_SESSION
            else -> BaselineOwner.GAMING_SESSION
        }
        SessionLifecycleMarker.recordProfileBaselineOwner(context, owner)
        val stats = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 5_000L)
        }
        val protection = GamingProtectionEngine.evaluate(stats, 0)
        val intervalMs = getIntervalForProfile(profileType)
        val (applied, skipped, missingPerms) = buildProfileTelemetryBreakdown(
            profileDef = profileDef,
            applyResult = applyResult,
            intervalMs = intervalMs,
            isNoHudMode = isNoHudMode
        )

        val issueNote = when {
            missingPerms.isNotEmpty() -> " Partial permissions — review Permission Center."
            applyResult.failedOperations.isNotEmpty() -> " Some system writes declined (${applyResult.failedOperations.joinToString(", ")})."
            else -> ""
        }

        _autopilotState.update { current ->
            current.copy(
                isSessionActive = true,
                wasAutoDetected = wasAutoDetected,
                usageAccessGranted = false,
                activeProfile = profileType,
                monitoringIntervalMs = intervalMs,
                sessionStartTimeMs = System.currentTimeMillis(),
                sessionStartElapsedMs = elapsedRealtimeProvider(),
                sessionDurationSeconds = 0,
                appliedSettings = applied,
                skippedSettings = skipped,
                restoredDetails = emptyList(),
                missingPermissions = missingPerms,
                thermalStatus = stats.powerManagerThermalStatus,
                isThermalThrottlingRisk = protection.isThermalThrottling || protection.overallSeverity == ProtectionSeverity.CRITICAL,
                ramAvailableGb = stats.availableMemoryGb,
                batteryLevel = stats.batteryLevelPercent,
                protectionStatus = protection,
                lastSessionSummary = "Active (${if (wasAutoDetected) "Auto-Detected" else "Manual"}): ${profileType.autopilotTitle} loaded for ${current.targetGameTitle}.$issueNote"
            )
        }
        return applyResult.allAuthorizedApplied
    }

    suspend fun stopSmartGamingSession(
        context: Context,
        database: GameBoostDatabase
    ): RestoreResult {
        val currentBeforeRestore = _autopilotState.value
        if (!currentBeforeRestore.isSessionActive) {
            return RestoreResult(restoredAny = false)
        }
        com.example.service.GamingOverlayService.setVerifiedForegroundPackage(null)
        com.example.service.GamingOverlayService.stopAutoStartedOverlay(context)
        com.example.data.OverlayPreferences.update(context) {
            it.copy(edgeTouchGuardEnabled = false, edgeTouchGuardManualConfirmed = false)
        }
        val restoreResult = SessionRestorationCoordinator.restoreAllSessionSettings(context, database)
        val startElapsedMs = currentBeforeRestore.sessionStartElapsedMs
        val startMs = currentBeforeRestore.sessionStartTimeMs
        val duration = when {
            startElapsedMs > 0L -> ((elapsedRealtimeProvider() - startElapsedMs) / 1000L).toInt().coerceAtLeast(0)
            startMs > 0L -> ((System.currentTimeMillis() - startMs) / 1000L).toInt().coerceAtLeast(0)
            else -> 0
        }

        val summary = buildString {
            append("Session ended (${duration}s). ")
            when {
                restoreResult.restoredSettings.isNotEmpty() && restoreResult.skippedUserModified.isNotEmpty() -> {
                    append("Restored: ${restoreResult.restoredSettings.joinToString(", ")}. Preserved manual changes: ${restoreResult.skippedUserModified.joinToString(", ")}.")
                }
                restoreResult.restoredSettings.isNotEmpty() -> {
                    append("Restored: ${restoreResult.restoredSettings.joinToString(", ")}.")
                }
                restoreResult.skippedUserModified.isNotEmpty() -> {
                    append("Preserved manual user changes (${restoreResult.skippedUserModified.joinToString(", ")}).")
                }
                !restoreResult.clearedBaseline -> {
                    append("Saved baseline retained (system permissions revoked before restore).")
                }
                else -> {
                    append("No system settings required restoration.")
                }
            }
        }

        _autopilotState.update { current ->
            if (!current.isSessionActive) return@update current
            current.copy(
                isSessionActive = false,
                wasAutoDetected = false,
                sessionDurationSeconds = duration,
                appliedSettings = emptyList(),
                skippedSettings = emptyList(),
                restoredDetails = restoreResult.restoredSettings,
                lastSessionSummary = summary
            )
        }
        return restoreResult
    }

    /**
     * Clears ONLY in-memory session state without restoring system settings or clearing Room,
     * for deterministically simulating genuine OS process death in unit tests.
     */
    @androidx.annotation.VisibleForTesting
    internal fun resetInMemoryStateForProcessDeathTest() {
        _autopilotState.update { current ->
            current.copy(
                isSessionActive = false,
                wasAutoDetected = false,
                sessionStartTimeMs = 0L,
                sessionDurationSeconds = 0,
                appliedSettings = emptyList(),
                skippedSettings = emptyList()
            )
        }
    }

    /**
     * Cross-app UsageStatsManager polling has been removed for privacy minimization;
     * refreshes honest manual session status without reading other apps' usage history.
     */
    suspend fun evaluateForegroundDetection(
        context: Context,
        knownProfiles: List<GameProfile>,
        database: GameBoostDatabase,
        selfPackage: String = context.packageName
    ) {
        refreshUsageAccessStatus(context)
    }

    /**
     * Deterministic package transition handler (also directly testable in unit/Robolectric tests).
     */
    suspend fun evaluateForegroundPackage(
        context: Context,
        foregroundPackage: String?,
        knownProfiles: List<GameProfile>,
        database: GameBoostDatabase,
        selfPackage: String = context.packageName
    ) {
        if (foregroundPackage.isNullOrBlank() || foregroundPackage == selfPackage) return

        val matchedGame = knownProfiles.firstOrNull {
            it.packageName == foregroundPackage && (it.isInLibrary || it.isInstalled)
        }

        val current = _autopilotState.value
        if (matchedGame != null) {
            val savedProfileType = DeviceControlEngine.mapGamePerformanceModeToProfile(matchedGame.performanceMode)
            setTargetGame(matchedGame.name, matchedGame.packageName)
            setTargetProfile(savedProfileType)
            if (!current.isSessionActive) {
                startSmartGamingSession(
                    context = context,
                    profileType = savedProfileType,
                    database = database,
                    wasAutoDetected = true,
                    onPermissionRequired = {}
                )
            }
        } else if (
            current.isSessionActive &&
            current.wasAutoDetected &&
            current.targetGamePackage.isNotBlank() &&
            foregroundPackage != current.targetGamePackage
        ) {
            stopSmartGamingSession(context, database)
        }
    }

    /**
     * Populates privacy-preserving system shortcuts for managing background battery restrictions
     * without scanning runningAppProcesses or probing unrelated third-party apps.
     */
    fun refreshBackgroundProcesses(context: Context) {
        _backgroundApps.value = listOf(
            BackgroundAppItem(
                packageName = SYSTEM_BATTERY_OPTIMIZATION_SETTINGS,
                appName = "Android Battery Optimization Settings",
                importanceCategory = "System Control",
                advice = "Open Android battery optimization settings to manage background restrictions per app."
            ),
            BackgroundAppItem(
                packageName = SYSTEM_MANAGE_APPS_SETTINGS,
                appName = "Installed Apps & Background Activity",
                importanceCategory = "System Control",
                advice = "Review installed apps in Android Settings and set heavy apps to 'Restricted' before gaming."
            )
        )
    }

    private const val SYSTEM_BATTERY_OPTIMIZATION_SETTINGS = "system:battery_optimization"
    private const val SYSTEM_MANAGE_APPS_SETTINGS = "system:manage_apps"

    /**
     * Opens official Android App Details or System Battery/Apps Settings where the user can
     * manage background activity or force stop apps manually.
     */
    fun openAppDetailsSettings(context: Context, packageName: String): Boolean {
        return try {
            val intent = when (packageName) {
                SYSTEM_BATTERY_OPTIMIZATION_SETTINGS -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    } else {
                        Intent(Settings.ACTION_APPLICATION_SETTINGS)
                    }
                }
                SYSTEM_MANAGE_APPS_SETTINGS -> Intent(Settings.ACTION_APPLICATION_SETTINGS)
                else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                }
            }.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
