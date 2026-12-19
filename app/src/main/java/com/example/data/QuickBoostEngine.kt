package com.example.data

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class QuickBoostOutcome(val badgeLabel: String) {
    READY("Ready"),
    APPLIED("Applied"),
    SKIPPED("Skipped"),
    UNAVAILABLE("Unavailable"),
    FAILED("Failed"),
    RESTORED("Restored")
}

enum class QuickBoostRestoreStatus {
    NO_ACTIVE_CHANGES,
    RESTORED,
    ALREADY_RESTORED_OR_USER_MODIFIED,
    PERMISSION_UNAVAILABLE,
    FAILED_RETRYABLE
}

data class QuickBoostRestoreResult(
    val status: QuickBoostRestoreStatus,
    val restoredSettings: List<String> = emptyList(),
    val skippedUserModified: List<String> = emptyList(),
    val permissionUnavailable: List<String> = emptyList(),
    val failedRetryable: List<String> = emptyList(),
    val hasRemainingBaseline: Boolean = false
) {
    val restoredAny: Boolean get() = restoredSettings.isNotEmpty()
    val allHandled: Boolean get() = !hasRemainingBaseline && failedRetryable.isEmpty() && permissionUnavailable.isEmpty()
}

enum class QuickBoostAdvisoryCategory(val label: String) {
    THERMAL("Thermal"),
    BATTERY("Battery"),
    DISPLAY("Screen"),
    CONNECTIVITY("Network"),
    PREPARATION("Session Prep")
}

data class QuickBoostAdvisory(
    val id: String,
    val category: QuickBoostAdvisoryCategory,
    val title: String,
    val detail: String,
    val severity: ProtectionSeverity
)

data class QuickBoostActionItem(
    val id: String,
    val title: String,
    val outcome: QuickBoostOutcome,
    val detail: String,
    val isSupported: Boolean,
    val isRecommendedByAnalysis: Boolean = false
)

data class QuickBoostThermalSnapshot(
    val batteryLevelPercent: Int = 100,
    val isCharging: Boolean = false,
    val batteryTempC: Float = 0f,
    val hasBatteryTemp: Boolean = false,
    val thermalStatus: String = "Normal",
    val statusSummary: String = ""
)

data class QuickBoostConditionAnalysis(
    val healthReport: DeviceHealthReport,
    val advisories: List<QuickBoostAdvisory>,
    val recommendedActionIds: Set<String>,
    val dndAlreadyActive: Boolean,
    val brightnessAlreadyOptimal: Boolean,
    val autoRotateAlreadyLocked: Boolean,
    val noUsefulActionReason: String?
)

data class QuickBoostUiState(
    val canAccessDnd: Boolean = false,
    val canWriteSettings: Boolean = false,
    val isBrightnessReduced: Boolean = false,
    val isDndApplied: Boolean = false,
    val isAutoRotateLocked: Boolean = false,
    val hasActiveReversibleChanges: Boolean = false,
    val hasAnySupportedAction: Boolean = false,
    val hasExecutedOnce: Boolean = false,
    val thermalSnapshot: QuickBoostThermalSnapshot = QuickBoostThermalSnapshot(),
    val actionResults: List<QuickBoostActionItem> = emptyList(),
    val summaryMessage: String = "",
    // Quick Boost 2.0 Intelligence fields
    val healthScore: Int = 100,
    val healthTier: DeviceConditionTier = DeviceConditionTier.OPTIMAL,
    val healthSummary: String = "",
    val drainSummary: String = "",
    val memorySummary: String = "",
    val advisories: List<QuickBoostAdvisory> = emptyList(),
    val permissionFailures: List<String> = emptyList(),
    val recommendedActionIds: Set<String> = emptySet(),
    val noUsefulActionReason: String? = null
)

/**
 * Quick Boost 2.0 Engine:
 * Coordinates condition-aware analysis via ZeroXSmartIntelligenceEngine and applies only
 * supported, reversible Android settings (Priority Do Not Disturb, 35% Manual Brightness,
 * and Auto-Rotate Lock), while sharing baseline handoff/restoration with DeviceControlEngine.
 *
 * Strictly never kills essential/background processes, never bypasses Android thermal
 * protection, and never fabricates FPS or benchmark claims.
 */
object QuickBoostEngine {

    private const val PREFS_NAME = "quick_boost_prefs"
    private const val KEY_BRIGHTNESS_APPLIED = "qb_brightness_applied"
    private const val KEY_ORIG_BRIGHTNESS_MODE = "qb_orig_brightness_mode"
    private const val KEY_ORIG_BRIGHTNESS_LEVEL = "qb_orig_brightness_level"
    private const val KEY_TARGET_BRIGHTNESS_LEVEL = "qb_target_brightness_level"

    private const val KEY_DND_APPLIED = "qb_dnd_applied"
    private const val KEY_ORIG_DND_FILTER = "qb_orig_dnd_filter"
    private const val KEY_TARGET_DND_FILTER = "qb_target_dnd_filter"

    private const val KEY_AUTO_ROTATE_APPLIED = "qb_auto_rotate_applied"
    private const val KEY_ORIG_AUTO_ROTATE = "qb_orig_auto_rotate"
    private const val KEY_TARGET_AUTO_ROTATE = "qb_target_auto_rotate"

    const val TARGET_BRIGHTNESS_LEVEL = 90 // ~35% of 255
    const val TARGET_BRIGHTNESS_PERCENT = 35
    private const val BATTERY_TEMP_WARNING_THRESHOLD_C = 39.5f
    private const val BATTERY_TEMP_HIGH_THRESHOLD_C = 42.0f

    private val _state = MutableStateFlow(QuickBoostUiState())
    val state: StateFlow<QuickBoostUiState> = _state.asStateFlow()

    @VisibleForTesting
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    @VisibleForTesting
    internal var writeDndOverride: ((Context, Int) -> Boolean)? = null

    @VisibleForTesting
    internal var writeBrightnessOverride: ((Context, Int, Int) -> Boolean)? = null

    @VisibleForTesting
    internal var writeAutoRotateOverride: ((Context, Int) -> Boolean)? = null

    // Monotonic counter guarded by SystemSettingsLock.engineLock to ensure stale snapshots
    // cannot overwrite newer Quick Boost state publications.
    private var stateGeneration: Long = 0L

    @VisibleForTesting
    internal fun currentStateGenerationForTesting(): Long =
        SystemSettingsLock.withEngineLock { stateGeneration }

    @VisibleForTesting
    internal fun publishStateIfCurrentLocked(
        updated: QuickBoostUiState,
        expectedGeneration: Long
    ): QuickBoostUiState {
        if (expectedGeneration != stateGeneration) {
            return _state.value
        }
        stateGeneration += 1L
        _state.update { updated }
        return updated
    }

    internal data class QuickBoostHandoffOriginals(
        val brightnessApplied: Boolean,
        val origBrightnessMode: Int,
        val origBrightnessLevel: Int,
        val dndApplied: Boolean,
        val origDndFilter: Int,
        val autoRotateApplied: Boolean = false,
        val origAutoRotate: Int = -1,
        val targetDndFilter: Int = -1,
        val targetAutoRotate: Int = -1
    )

    fun hasActiveChanges(context: Context): Boolean = SystemSettingsLock.withEngineLock {
        val prefs = prefs(context)
        prefs.getBoolean(KEY_BRIGHTNESS_APPLIED, false) ||
            prefs.getBoolean(KEY_DND_APPLIED, false) ||
            prefs.getBoolean(KEY_AUTO_ROTATE_APPLIED, false)
    }

    /**
     * Transfers Quick Boost's saved pre-modification baseline to DeviceControlEngine when an
     * optimization profile or Autopilot session starts while Quick Boost changes are active,
     * preventing baseline corruption where Quick Boost's dimmed/muted/locked state becomes "original".
     *
     * Lock order: called under [SystemSettingsLock.mutex] from [DeviceControlEngine]; acquires
     * [SystemSettingsLock.engineLock] without suspending.
     */
    internal fun consumeOriginalsForProfileHandoff(context: Context): QuickBoostHandoffOriginals? =
        SystemSettingsLock.withEngineLock {
            val prefs = prefs(context)
            val brightnessApplied = prefs.getBoolean(KEY_BRIGHTNESS_APPLIED, false)
            val dndApplied = prefs.getBoolean(KEY_DND_APPLIED, false)
            val autoRotateApplied = prefs.getBoolean(KEY_AUTO_ROTATE_APPLIED, false)
            if (!brightnessApplied && !dndApplied && !autoRotateApplied) return null

            val handoff = QuickBoostHandoffOriginals(
                brightnessApplied = brightnessApplied,
                origBrightnessMode = if (brightnessApplied) prefs.getInt(KEY_ORIG_BRIGHTNESS_MODE, -1) else -1,
                origBrightnessLevel = if (brightnessApplied) prefs.getInt(KEY_ORIG_BRIGHTNESS_LEVEL, -1) else -1,
                dndApplied = dndApplied,
                origDndFilter = if (dndApplied) prefs.getInt(KEY_ORIG_DND_FILTER, -1) else -1,
                autoRotateApplied = autoRotateApplied,
                origAutoRotate = if (autoRotateApplied) prefs.getInt(KEY_ORIG_AUTO_ROTATE, -1) else -1,
                targetDndFilter = if (dndApplied) prefs.getInt(KEY_TARGET_DND_FILTER, NotificationManager.INTERRUPTION_FILTER_PRIORITY) else -1,
                targetAutoRotate = if (autoRotateApplied) prefs.getInt(KEY_TARGET_AUTO_ROTATE, 0) else -1
            )

            prefs.edit()
                .putBoolean(KEY_BRIGHTNESS_APPLIED, false)
                .remove(KEY_ORIG_BRIGHTNESS_MODE)
                .remove(KEY_ORIG_BRIGHTNESS_LEVEL)
                .remove(KEY_TARGET_BRIGHTNESS_LEVEL)
                .putBoolean(KEY_DND_APPLIED, false)
                .remove(KEY_ORIG_DND_FILTER)
                .remove(KEY_TARGET_DND_FILTER)
                .putBoolean(KEY_AUTO_ROTATE_APPLIED, false)
                .remove(KEY_ORIG_AUTO_ROTATE)
                .remove(KEY_TARGET_AUTO_ROTATE)
                .commit()

            SessionLifecycleMarker.clearQuickBoostMarker(context)
            refreshState(context)
            handoff
        }

    fun evaluateThermalSnapshot(
        batteryTempC: Float,
        batteryLevelPercent: Int,
        isCharging: Boolean,
        thermalStatus: String
    ): QuickBoostThermalSnapshot {
        val hasTemp = batteryTempC > 0f
        val normalizedThermal = thermalStatus.ifBlank { "Unavailable" }
        val osThrottling = normalizedThermal.contains("Severe", ignoreCase = true) ||
            normalizedThermal.contains("Critical", ignoreCase = true) ||
            normalizedThermal.contains("Emergency", ignoreCase = true)

        val summary = when {
            hasTemp && batteryTempC >= BATTERY_TEMP_HIGH_THRESHOLD_C ->
                "High battery temp (${batteryTempC}°C); exceeds ${BATTERY_TEMP_HIGH_THRESHOLD_C}°C threshold"
            osThrottling ->
                "OS thermal status: ${normalizedThermal.take(28)}"
            hasTemp && batteryTempC >= BATTERY_TEMP_WARNING_THRESHOLD_C ->
                "Warm battery (${batteryTempC}°C); below ${BATTERY_TEMP_HIGH_THRESHOLD_C}°C threshold"
            hasTemp ->
                "Battery ${batteryLevelPercent}% • ${batteryTempC}°C"
            else ->
                "Battery ${batteryLevelPercent}% • Temp unavailable"
        }

        return QuickBoostThermalSnapshot(
            batteryLevelPercent = batteryLevelPercent.coerceIn(0, 100),
            isCharging = isCharging,
            batteryTempC = if (hasTemp) batteryTempC else 0f,
            hasBatteryTemp = hasTemp,
            thermalStatus = normalizedThermal,
            statusSummary = summary
        )
    }

    /**
     * Analyzes current device health, permissions, and current Android settings BEFORE applying
     * any changes so Quick Boost 2.0 avoids redundant writes and surfaces intelligent advisories.
     */
    fun analyzeConditions(
        context: Context,
        statsOverride: DeviceStats? = null,
        netStatsOverride: NetworkStats? = null
    ): QuickBoostConditionAnalysis {
        val baseStats = statsOverride ?: DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 1500L)
        val netStats = netStatsOverride ?: NetworkMonitor.getNetworkStats(context)

        ZeroXSmartIntelligenceEngine.recordBatterySample(context, baseStats)
        val samples = ZeroXSmartIntelligenceEngine.getRecordedBatterySamples(context)
        val report = ZeroXSmartIntelligenceEngine.evaluateCondition(
            stats = baseStats,
            netStats = netStats,
            batterySamples = samples
        )

        val canDnd = hasDndAccess(context)
        val canWrite = hasWriteSettingsAccess(context)

        val currentFilter = readCurrentDndFilter(context)
        val dndAlreadyActive = currentFilter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            currentFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN

        val (brightnessMode, brightnessLevel) = readCurrentBrightness(context)
        val brightnessAlreadyOptimal = brightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL &&
            brightnessLevel <= TARGET_BRIGHTNESS_LEVEL

        val autoRotateAlreadyLocked = readCurrentAutoRotate(context) == 0

        val recommended = mutableSetOf<String>()
        if (canDnd && !dndAlreadyActive) {
            recommended.add("dnd")
        }
        if (canWrite && !brightnessAlreadyOptimal &&
            (baseStats.batteryTemperatureC >= 38.0f ||
                baseStats.isPowerSaveMode ||
                baseStats.batteryLevelPercent <= 40 ||
                brightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC ||
                brightnessLevel > 140 ||
                report.thermalAssessment.severity >= ProtectionSeverity.ADVISORY)
        ) {
            recommended.add("brightness")
        }
        if (canWrite && !autoRotateAlreadyLocked) {
            recommended.add("auto_rotate")
        }

        val advisories = buildQuickBoostAdvisories(
            stats = baseStats,
            netStats = netStats,
            report = report,
            brightnessMode = brightnessMode,
            brightnessLevel = brightnessLevel
        )

        val noUsefulActionReason = when {
            !canDnd && !canWrite ->
                "No supported Quick Boost actions are authorized. Grant Do Not Disturb or Modify system settings access in Android Settings."
            recommended.isEmpty() && (!canDnd || dndAlreadyActive) && (!canWrite || (brightnessAlreadyOptimal && autoRotateAlreadyLocked)) ->
                "No useful optimization change needed — authorized settings are already in their target gaming state."
            else -> null
        }

        return QuickBoostConditionAnalysis(
            healthReport = report,
            advisories = advisories,
            recommendedActionIds = recommended,
            dndAlreadyActive = dndAlreadyActive,
            brightnessAlreadyOptimal = brightnessAlreadyOptimal,
            autoRotateAlreadyLocked = autoRotateAlreadyLocked,
            noUsefulActionReason = noUsefulActionReason
        )
    }

    private data class QuickBoostRawSettings(
        val dndFilter: Int,
        val brightnessMode: Int,
        val brightnessLevel: Int,
        val autoRotate: Int
    )

    private fun analyzeConditionsWithRawSettings(
        context: Context,
        baseStats: DeviceStats,
        netStats: NetworkStats
    ): Pair<QuickBoostConditionAnalysis, QuickBoostRawSettings> {
        ZeroXSmartIntelligenceEngine.recordBatterySample(context, baseStats)
        val samples = ZeroXSmartIntelligenceEngine.getRecordedBatterySamples(context)
        val report = ZeroXSmartIntelligenceEngine.evaluateCondition(
            stats = baseStats,
            netStats = netStats,
            batterySamples = samples
        )

        val canDnd = hasDndAccess(context)
        val canWrite = hasWriteSettingsAccess(context)

        val currentFilter = readCurrentDndFilter(context)
        val dndAlreadyActive = currentFilter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            currentFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN

        val (brightnessMode, brightnessLevel) = readCurrentBrightness(context)
        val brightnessAlreadyOptimal = brightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL &&
            brightnessLevel <= TARGET_BRIGHTNESS_LEVEL

        val autoRotate = readCurrentAutoRotate(context)
        val autoRotateAlreadyLocked = autoRotate == 0

        val recommended = mutableSetOf<String>()
        if (canDnd && !dndAlreadyActive) {
            recommended.add("dnd")
        }
        if (canWrite && !brightnessAlreadyOptimal &&
            (baseStats.batteryTemperatureC >= 38.0f ||
                baseStats.isPowerSaveMode ||
                baseStats.batteryLevelPercent <= 40 ||
                brightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC ||
                brightnessLevel > 140 ||
                report.thermalAssessment.severity >= ProtectionSeverity.ADVISORY)
        ) {
            recommended.add("brightness")
        }
        if (canWrite && !autoRotateAlreadyLocked) {
            recommended.add("auto_rotate")
        }

        val advisories = buildQuickBoostAdvisories(
            stats = baseStats,
            netStats = netStats,
            report = report,
            brightnessMode = brightnessMode,
            brightnessLevel = brightnessLevel
        )

        val noUsefulActionReason = when {
            !canDnd && !canWrite ->
                "No supported Quick Boost actions are authorized. Grant Do Not Disturb or Modify system settings access in Android Settings."
            recommended.isEmpty() && (!canDnd || dndAlreadyActive) && (!canWrite || (brightnessAlreadyOptimal && autoRotateAlreadyLocked)) ->
                "No useful optimization change needed — authorized settings are already in their target gaming state."
            else -> null
        }

        val analysis = QuickBoostConditionAnalysis(
            healthReport = report,
            advisories = advisories,
            recommendedActionIds = recommended,
            dndAlreadyActive = dndAlreadyActive,
            brightnessAlreadyOptimal = brightnessAlreadyOptimal,
            autoRotateAlreadyLocked = autoRotateAlreadyLocked,
            noUsefulActionReason = noUsefulActionReason
        )
        return analysis to QuickBoostRawSettings(
            dndFilter = currentFilter,
            brightnessMode = brightnessMode,
            brightnessLevel = brightnessLevel,
            autoRotate = autoRotate
        )
    }

    suspend fun refreshStateFromSystemAsync(context: Context): QuickBoostUiState =
        withContext(ioDispatcher) {
            SystemSettingsLock.mutex.withLock {
                refreshStateFromSystem(context)
            }
        }

    fun refreshStateFromSystem(context: Context): QuickBoostUiState {
        val stats = DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 1500L)
        val net = NetworkMonitor.getNetworkStats(context)
        return refreshState(
            context = context,
            batteryTempC = stats.batteryTemperatureC,
            batteryLevelPercent = stats.batteryLevelPercent,
            isCharging = stats.isCharging,
            thermalStatus = stats.powerManagerThermalStatus,
            statsOverride = stats,
            netStatsOverride = net
        )
    }

    suspend fun refreshStateAsync(
        context: Context,
        batteryTempC: Float = _state.value.thermalSnapshot.batteryTempC,
        batteryLevelPercent: Int = _state.value.thermalSnapshot.batteryLevelPercent,
        isCharging: Boolean = _state.value.thermalSnapshot.isCharging,
        thermalStatus: String = _state.value.thermalSnapshot.thermalStatus,
        memoryUsagePercent: Int? = null,
        availableMemoryGb: Float? = null,
        displayRefreshRate: Float? = null,
        pingMs: Int? = null,
        jitterMs: Int? = null,
        packetLossPercent: Int? = null,
        isNetworkConnected: Boolean? = null,
        connectionType: String? = null,
        wifiBandLabel: String? = null,
        statsOverride: DeviceStats? = null,
        netStatsOverride: NetworkStats? = null
    ): QuickBoostUiState = withContext(ioDispatcher) {
        SystemSettingsLock.mutex.withLock {
            refreshState(
                context = context,
                batteryTempC = batteryTempC,
                batteryLevelPercent = batteryLevelPercent,
                isCharging = isCharging,
                thermalStatus = thermalStatus,
                memoryUsagePercent = memoryUsagePercent,
                availableMemoryGb = availableMemoryGb,
                displayRefreshRate = displayRefreshRate,
                pingMs = pingMs,
                jitterMs = jitterMs,
                packetLossPercent = packetLossPercent,
                isNetworkConnected = isNetworkConnected,
                connectionType = connectionType,
                wifiBandLabel = wifiBandLabel,
                statsOverride = statsOverride,
                netStatsOverride = netStatsOverride
            )
        }
    }

    fun refreshState(
        context: Context,
        batteryTempC: Float = _state.value.thermalSnapshot.batteryTempC,
        batteryLevelPercent: Int = _state.value.thermalSnapshot.batteryLevelPercent,
        isCharging: Boolean = _state.value.thermalSnapshot.isCharging,
        thermalStatus: String = _state.value.thermalSnapshot.thermalStatus,
        memoryUsagePercent: Int? = null,
        availableMemoryGb: Float? = null,
        displayRefreshRate: Float? = null,
        pingMs: Int? = null,
        jitterMs: Int? = null,
        packetLossPercent: Int? = null,
        isNetworkConnected: Boolean? = null,
        connectionType: String? = null,
        wifiBandLabel: String? = null,
        statsOverride: DeviceStats? = null,
        netStatsOverride: NetworkStats? = null
    ): QuickBoostUiState = SystemSettingsLock.withEngineLock {
        val expectedGeneration = stateGeneration
        val canDnd = hasDndAccess(context)
        val canWrite = hasWriteSettingsAccess(context)
        val prefs = prefs(context)
        val brightnessApplied = prefs.getBoolean(KEY_BRIGHTNESS_APPLIED, false)
        val dndApplied = prefs.getBoolean(KEY_DND_APPLIED, false)
        val autoRotateApplied = prefs.getBoolean(KEY_AUTO_ROTATE_APPLIED, false)
        val hasActive = brightnessApplied || dndApplied || autoRotateApplied
        val hasSupported = canDnd || canWrite

        val resolvedStats = statsOverride ?: buildEffectiveDeviceStats(
            context = context,
            batteryTempC = batteryTempC,
            batteryLevelPercent = batteryLevelPercent,
            isCharging = isCharging,
            thermalStatus = thermalStatus,
            memoryUsagePercent = memoryUsagePercent,
            availableMemoryGb = availableMemoryGb,
            displayRefreshRate = displayRefreshRate
        )
        val resolvedNet = netStatsOverride ?: buildEffectiveNetworkStats(
            context = context,
            isConnected = isNetworkConnected,
            connectionType = connectionType,
            wifiBandLabel = wifiBandLabel,
            pingMs = pingMs,
            jitterMs = jitterMs,
            packetLossPercent = packetLossPercent
        )

        val analysis = analyzeConditions(context, resolvedStats, resolvedNet)
        val snapshot = evaluateThermalSnapshot(
            batteryTempC = resolvedStats.batteryTemperatureC,
            batteryLevelPercent = resolvedStats.batteryLevelPercent,
            isCharging = resolvedStats.isCharging,
            thermalStatus = resolvedStats.powerManagerThermalStatus
        )

        val permFailures = buildPermissionFailuresList(canDnd, canWrite)

        val actions = listOf(
            QuickBoostActionItem(
                id = "dnd",
                title = "Do Not Disturb",
                outcome = when {
                    !canDnd -> QuickBoostOutcome.UNAVAILABLE
                    dndApplied -> QuickBoostOutcome.APPLIED
                    analysis.dndAlreadyActive -> QuickBoostOutcome.SKIPPED
                    else -> QuickBoostOutcome.READY
                },
                detail = when {
                    !canDnd -> "Requires Do Not Disturb access in System Settings."
                    dndApplied -> "Priority mode active. Tap Restore or exit session to revert."
                    analysis.dndAlreadyActive -> "Already enabled — will be skipped."
                    else -> "Mute non-priority popups during gameplay (reversible)."
                },
                isSupported = canDnd,
                isRecommendedByAnalysis = analysis.recommendedActionIds.contains("dnd")
            ),
            QuickBoostActionItem(
                id = "brightness",
                title = "Reduce Brightness",
                outcome = when {
                    !canWrite -> QuickBoostOutcome.UNAVAILABLE
                    brightnessApplied -> QuickBoostOutcome.APPLIED
                    analysis.brightnessAlreadyOptimal -> QuickBoostOutcome.SKIPPED
                    else -> QuickBoostOutcome.READY
                },
                detail = when {
                    !canWrite -> "Requires Modify system settings access."
                    brightnessApplied -> "Lowered to $TARGET_BRIGHTNESS_PERCENT% Manual. Tap Restore or exit session to revert."
                    analysis.brightnessAlreadyOptimal -> "Already at $TARGET_BRIGHTNESS_PERCENT% or lower — no change needed."
                    else -> "Dim screen to $TARGET_BRIGHTNESS_PERCENT% to limit display heat (reversible)."
                },
                isSupported = canWrite,
                isRecommendedByAnalysis = analysis.recommendedActionIds.contains("brightness")
            ),
            QuickBoostActionItem(
                id = "auto_rotate",
                title = "Lock Screen Rotation",
                outcome = when {
                    !canWrite -> QuickBoostOutcome.UNAVAILABLE
                    autoRotateApplied -> QuickBoostOutcome.APPLIED
                    analysis.autoRotateAlreadyLocked -> QuickBoostOutcome.SKIPPED
                    else -> QuickBoostOutcome.READY
                },
                detail = when {
                    !canWrite -> "Requires Modify system settings access."
                    autoRotateApplied -> "Auto-rotate locked. Tap Restore or exit session to revert."
                    analysis.autoRotateAlreadyLocked -> "Auto-rotate is already locked — no change needed."
                    else -> "Lock orientation during gameplay (reversible)."
                },
                isSupported = canWrite,
                isRecommendedByAnalysis = analysis.recommendedActionIds.contains("auto_rotate")
            )
        )

        val summary = when {
            !hasSupported ->
                "No supported Quick Boost actions are available on this device without system access."
            hasActive ->
                "Reversible Quick Boost changes are active."
            analysis.noUsefulActionReason != null ->
                analysis.noUsefulActionReason
            else ->
                "Device analyzed (${analysis.healthReport.score}/100). Select reversible controls below."
        }

        val updated = QuickBoostUiState(
            canAccessDnd = canDnd,
            canWriteSettings = canWrite,
            isBrightnessReduced = brightnessApplied,
            isDndApplied = dndApplied,
            isAutoRotateLocked = autoRotateApplied,
            hasActiveReversibleChanges = hasActive,
            hasAnySupportedAction = hasSupported,
            hasExecutedOnce = _state.value.hasExecutedOnce && hasActive,
            thermalSnapshot = snapshot,
            actionResults = actions,
            summaryMessage = summary,
            healthScore = analysis.healthReport.score,
            healthTier = analysis.healthReport.conditionTier,
            healthSummary = analysis.healthReport.summaryHeadline,
            drainSummary = analysis.healthReport.batteryDrain.summaryText,
            memorySummary = if (resolvedStats.totalMemoryGb > 0f) {
                "${resolvedStats.availableMemoryGb} GB avail / ${resolvedStats.totalMemoryGb} GB"
            } else "RAM telemetry N/A",
            advisories = analysis.advisories,
            permissionFailures = permFailures,
            recommendedActionIds = analysis.recommendedActionIds,
            noUsefulActionReason = analysis.noUsefulActionReason
        )
        publishStateIfCurrentLocked(updated, expectedGeneration)
    }

    suspend fun applyQuickBoostAsync(
        context: Context,
        enableDnd: Boolean,
        reduceBrightness: Boolean,
        lockAutoRotate: Boolean = false,
        batteryTempC: Float = _state.value.thermalSnapshot.batteryTempC,
        batteryLevelPercent: Int = _state.value.thermalSnapshot.batteryLevelPercent,
        isCharging: Boolean = _state.value.thermalSnapshot.isCharging,
        thermalStatus: String = _state.value.thermalSnapshot.thermalStatus,
        memoryUsagePercent: Int? = null,
        availableMemoryGb: Float? = null,
        displayRefreshRate: Float? = null,
        pingMs: Int? = null,
        jitterMs: Int? = null,
        packetLossPercent: Int? = null,
        isNetworkConnected: Boolean? = null,
        connectionType: String? = null,
        wifiBandLabel: String? = null,
        statsOverride: DeviceStats? = null,
        netStatsOverride: NetworkStats? = null
    ): QuickBoostUiState = withContext(ioDispatcher) {
        SystemSettingsLock.mutex.withLock {
            applyQuickBoost(
                context = context,
                enableDnd = enableDnd,
                reduceBrightness = reduceBrightness,
                lockAutoRotate = lockAutoRotate,
                batteryTempC = batteryTempC,
                batteryLevelPercent = batteryLevelPercent,
                isCharging = isCharging,
                thermalStatus = thermalStatus,
                memoryUsagePercent = memoryUsagePercent,
                availableMemoryGb = availableMemoryGb,
                displayRefreshRate = displayRefreshRate,
                pingMs = pingMs,
                jitterMs = jitterMs,
                packetLossPercent = packetLossPercent,
                isNetworkConnected = isNetworkConnected,
                connectionType = connectionType,
                wifiBandLabel = wifiBandLabel,
                statsOverride = statsOverride,
                netStatsOverride = netStatsOverride
            )
        }
    }

    fun applyQuickBoost(
        context: Context,
        enableDnd: Boolean,
        reduceBrightness: Boolean,
        lockAutoRotate: Boolean = false,
        batteryTempC: Float = _state.value.thermalSnapshot.batteryTempC,
        batteryLevelPercent: Int = _state.value.thermalSnapshot.batteryLevelPercent,
        isCharging: Boolean = _state.value.thermalSnapshot.isCharging,
        thermalStatus: String = _state.value.thermalSnapshot.thermalStatus,
        memoryUsagePercent: Int? = null,
        availableMemoryGb: Float? = null,
        displayRefreshRate: Float? = null,
        pingMs: Int? = null,
        jitterMs: Int? = null,
        packetLossPercent: Int? = null,
        isNetworkConnected: Boolean? = null,
        connectionType: String? = null,
        wifiBandLabel: String? = null,
        statsOverride: DeviceStats? = null,
        netStatsOverride: NetworkStats? = null
    ): QuickBoostUiState = SystemSettingsLock.withEngineLock {
        val expectedGeneration = stateGeneration
        val canDnd = hasDndAccess(context)
        val canWrite = hasWriteSettingsAccess(context)
        val prefs = prefs(context)

        val resolvedStats = statsOverride ?: buildEffectiveDeviceStats(
            context = context,
            batteryTempC = batteryTempC,
            batteryLevelPercent = batteryLevelPercent,
            isCharging = isCharging,
            thermalStatus = thermalStatus,
            memoryUsagePercent = memoryUsagePercent,
            availableMemoryGb = availableMemoryGb,
            displayRefreshRate = displayRefreshRate
        )
        val resolvedNet = netStatsOverride ?: buildEffectiveNetworkStats(
            context = context,
            isConnected = isNetworkConnected,
            connectionType = connectionType,
            wifiBandLabel = wifiBandLabel,
            pingMs = pingMs,
            jitterMs = jitterMs,
            packetLossPercent = packetLossPercent
        )
        val (analysis, rawSettings) = analyzeConditionsWithRawSettings(context, resolvedStats, resolvedNet)
        val snapshot = evaluateThermalSnapshot(
            batteryTempC = resolvedStats.batteryTemperatureC,
            batteryLevelPercent = resolvedStats.batteryLevelPercent,
            isCharging = resolvedStats.isCharging,
            thermalStatus = resolvedStats.powerManagerThermalStatus
        )
        val permFailures = buildPermissionFailuresList(canDnd, canWrite).toMutableList()

        if (!canDnd && !canWrite) {
            val unavailableActions = listOf(
                QuickBoostActionItem(
                    id = "dnd",
                    title = "Do Not Disturb",
                    outcome = QuickBoostOutcome.UNAVAILABLE,
                    detail = "Requires Do Not Disturb access in System Settings.",
                    isSupported = false
                ),
                QuickBoostActionItem(
                    id = "brightness",
                    title = "Reduce Brightness",
                    outcome = QuickBoostOutcome.UNAVAILABLE,
                    detail = "Requires Modify system settings access.",
                    isSupported = false
                ),
                QuickBoostActionItem(
                    id = "auto_rotate",
                    title = "Lock Screen Rotation",
                    outcome = QuickBoostOutcome.UNAVAILABLE,
                    detail = "Requires Modify system settings access.",
                    isSupported = false
                )
            )
            val reason = "No supported Quick Boost actions are authorized (missing Do Not Disturb and Modify system settings access)."
            val updated = QuickBoostUiState(
                canAccessDnd = false,
                canWriteSettings = false,
                isBrightnessReduced = false,
                isDndApplied = false,
                isAutoRotateLocked = false,
                hasActiveReversibleChanges = false,
                hasAnySupportedAction = false,
                hasExecutedOnce = true,
                thermalSnapshot = snapshot,
                actionResults = unavailableActions,
                summaryMessage = "No supported Quick Boost actions are available. No changes were applied.",
                healthScore = analysis.healthReport.score,
                healthTier = analysis.healthReport.conditionTier,
                healthSummary = analysis.healthReport.summaryHeadline,
                drainSummary = analysis.healthReport.batteryDrain.summaryText,
                memorySummary = if (resolvedStats.totalMemoryGb > 0f) {
                    "${resolvedStats.availableMemoryGb} GB avail / ${resolvedStats.totalMemoryGb} GB"
                } else "RAM telemetry N/A",
                advisories = analysis.advisories,
                permissionFailures = permFailures,
                recommendedActionIds = emptySet(),
                noUsefulActionReason = reason
            )
            return publishStateIfCurrentLocked(updated, expectedGeneration)
        }

        val results = mutableListOf<QuickBoostActionItem>()
        val editor = prefs.edit()

        // 1. Do Not Disturb
        var dndNowApplied = prefs.getBoolean(KEY_DND_APPLIED, false)
        val dndResult = when {
            !canDnd -> QuickBoostActionItem(
                id = "dnd",
                title = "Do Not Disturb",
                outcome = QuickBoostOutcome.UNAVAILABLE,
                detail = "Do Not Disturb access not granted. Enable in Settings > Apps > Special app access > Do Not Disturb access.",
                isSupported = false
            )
            !enableDnd -> QuickBoostActionItem(
                id = "dnd",
                title = "Do Not Disturb",
                outcome = QuickBoostOutcome.SKIPPED,
                detail = if (dndNowApplied) "Kept active (unselected for new change)." else "Skipped (toggled off).",
                isSupported = true
            )
            dndNowApplied -> QuickBoostActionItem(
                id = "dnd",
                title = "Do Not Disturb",
                outcome = QuickBoostOutcome.APPLIED,
                detail = "Priority Do Not Disturb is already active (reversible).",
                isSupported = true
            )
            else -> {
                val currentFilter = rawSettings.dndFilter
                if (currentFilter != NotificationManager.INTERRUPTION_FILTER_ALL &&
                    currentFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
                ) {
                    QuickBoostActionItem(
                        id = "dnd",
                        title = "Do Not Disturb",
                        outcome = QuickBoostOutcome.SKIPPED,
                        detail = "Skipped — Do Not Disturb is already enabled on this device.",
                        isSupported = true
                    )
                } else {
                    val targetFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    val ok = DeviceControlEngine.setDndFilter(context, targetFilter)
                    if (ok) {
                        editor.putBoolean(KEY_DND_APPLIED, true)
                        editor.putInt(KEY_ORIG_DND_FILTER, currentFilter)
                        editor.putInt(KEY_TARGET_DND_FILTER, targetFilter)
                        dndNowApplied = true
                        QuickBoostActionItem(
                            id = "dnd",
                            title = "Do Not Disturb",
                            outcome = QuickBoostOutcome.APPLIED,
                            detail = "Enabled Priority Do Not Disturb (reversible).",
                            isSupported = true
                        )
                    } else {
                        permFailures.add("Android denied changing Do Not Disturb policy.")
                        QuickBoostActionItem(
                            id = "dnd",
                            title = "Do Not Disturb",
                            outcome = QuickBoostOutcome.FAILED,
                            detail = "Failed — Android did not permit changing Do Not Disturb.",
                            isSupported = true
                        )
                    }
                }
            }
        }
        results.add(dndResult)

        // 2. Reduce Brightness
        var brightnessNowApplied = prefs.getBoolean(KEY_BRIGHTNESS_APPLIED, false)
        val brightnessResult = when {
            !canWrite -> QuickBoostActionItem(
                id = "brightness",
                title = "Reduce Brightness",
                outcome = QuickBoostOutcome.UNAVAILABLE,
                detail = "Modify system settings not granted. Enable in Settings > Apps > Special app access > Modify system settings.",
                isSupported = false
            )
            !reduceBrightness -> QuickBoostActionItem(
                id = "brightness",
                title = "Reduce Brightness",
                outcome = QuickBoostOutcome.SKIPPED,
                detail = if (brightnessNowApplied) "Kept reduced (unselected for new change)." else "Skipped (toggled off).",
                isSupported = true
            )
            brightnessNowApplied -> QuickBoostActionItem(
                id = "brightness",
                title = "Reduce Brightness",
                outcome = QuickBoostOutcome.APPLIED,
                detail = "Brightness is already reduced to $TARGET_BRIGHTNESS_PERCENT% (reversible).",
                isSupported = true
            )
            else -> {
                val origMode = rawSettings.brightnessMode
                val origLevel = rawSettings.brightnessLevel
                if (origMode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL &&
                    origLevel <= TARGET_BRIGHTNESS_LEVEL
                ) {
                    val pct = ((origLevel * 100) / 255).coerceIn(1, 100)
                    QuickBoostActionItem(
                        id = "brightness",
                        title = "Reduce Brightness",
                        outcome = QuickBoostOutcome.SKIPPED,
                        detail = "Skipped — brightness is already $pct% or lower.",
                        isSupported = true
                    )
                } else {
                    val ok = DeviceControlEngine.setBrightness(
                        context = context,
                        mode = Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                        level = TARGET_BRIGHTNESS_LEVEL
                    )
                    if (ok) {
                        editor.putBoolean(KEY_BRIGHTNESS_APPLIED, true)
                        editor.putInt(KEY_ORIG_BRIGHTNESS_MODE, origMode)
                        editor.putInt(KEY_ORIG_BRIGHTNESS_LEVEL, origLevel)
                        editor.putInt(KEY_TARGET_BRIGHTNESS_LEVEL, TARGET_BRIGHTNESS_LEVEL)
                        brightnessNowApplied = true
                        val prevLabel = if (origMode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) {
                            "Auto"
                        } else {
                            "${((origLevel * 100) / 255).coerceIn(1, 100)}%"
                        }
                        QuickBoostActionItem(
                            id = "brightness",
                            title = "Reduce Brightness",
                            outcome = QuickBoostOutcome.APPLIED,
                            detail = "Lowered from $prevLabel to $TARGET_BRIGHTNESS_PERCENT% Manual (reversible).",
                            isSupported = true
                        )
                    } else {
                        permFailures.add("System declined modifying screen brightness.")
                        QuickBoostActionItem(
                            id = "brightness",
                            title = "Reduce Brightness",
                            outcome = QuickBoostOutcome.FAILED,
                            detail = "Failed — system declined brightness change.",
                            isSupported = true
                        )
                    }
                }
            }
        }
        results.add(brightnessResult)

        // 3. Lock Screen Rotation
        var autoRotateNowLocked = prefs.getBoolean(KEY_AUTO_ROTATE_APPLIED, false)
        val autoRotateResult = when {
            !canWrite -> QuickBoostActionItem(
                id = "auto_rotate",
                title = "Lock Screen Rotation",
                outcome = QuickBoostOutcome.UNAVAILABLE,
                detail = "Modify system settings not granted. Enable in Settings > Apps > Special app access > Modify system settings.",
                isSupported = false
            )
            !lockAutoRotate -> QuickBoostActionItem(
                id = "auto_rotate",
                title = "Lock Screen Rotation",
                outcome = QuickBoostOutcome.SKIPPED,
                detail = if (autoRotateNowLocked) "Kept locked (unselected for new change)." else "Skipped (toggled off).",
                isSupported = true
            )
            autoRotateNowLocked -> QuickBoostActionItem(
                id = "auto_rotate",
                title = "Lock Screen Rotation",
                outcome = QuickBoostOutcome.APPLIED,
                detail = "Screen rotation is already locked by Quick Boost (reversible).",
                isSupported = true
            )
            else -> {
                val origRotate = rawSettings.autoRotate
                if (origRotate == 0) {
                    QuickBoostActionItem(
                        id = "auto_rotate",
                        title = "Lock Screen Rotation",
                        outcome = QuickBoostOutcome.SKIPPED,
                        detail = "Skipped — screen rotation is already locked.",
                        isSupported = true
                    )
                } else {
                    val ok = DeviceControlEngine.setAutoRotate(context, 0)
                    if (ok) {
                        editor.putBoolean(KEY_AUTO_ROTATE_APPLIED, true)
                        editor.putInt(KEY_ORIG_AUTO_ROTATE, origRotate)
                        editor.putInt(KEY_TARGET_AUTO_ROTATE, 0)
                        autoRotateNowLocked = true
                        QuickBoostActionItem(
                            id = "auto_rotate",
                            title = "Lock Screen Rotation",
                            outcome = QuickBoostOutcome.APPLIED,
                            detail = "Locked screen auto-rotation (reversible).",
                            isSupported = true
                        )
                    } else {
                        permFailures.add("System declined locking screen rotation.")
                        QuickBoostActionItem(
                            id = "auto_rotate",
                            title = "Lock Screen Rotation",
                            outcome = QuickBoostOutcome.FAILED,
                            detail = "Failed — system declined auto-rotate lock.",
                            isSupported = true
                        )
                    }
                }
            }
        }
        results.add(autoRotateResult)

        editor.apply()

        if (brightnessNowApplied || dndNowApplied || autoRotateNowLocked) {
            SessionLifecycleMarker.recordQuickBoostAppliedInCurrentProcess(context)
        }

        val appliedCount = results.count { it.outcome == QuickBoostOutcome.APPLIED }
        val skippedCount = results.count { it.outcome == QuickBoostOutcome.SKIPPED }
        val unavailableCount = results.count { it.outcome == QuickBoostOutcome.UNAVAILABLE }
        val failedCount = results.count { it.outcome == QuickBoostOutcome.FAILED }

        val noUsefulReason = if (appliedCount == 0) {
            val reasons = results
                .filter { it.outcome != QuickBoostOutcome.APPLIED }
                .joinToString("; ") { "${it.title}: ${it.detail}" }
            "No useful action available to apply right now ($reasons)"
        } else null

        val summary = if (appliedCount == 0) {
            buildString {
                append("No changes applied")
                if (failedCount > 0) append(" ($failedCount failed)")
                if (skippedCount > 0) append(" ($skippedCount skipped)")
                if (unavailableCount > 0) append(" ($unavailableCount unavailable)")
                append(" — see action details below.")
            }
        } else {
            buildString {
                append("$appliedCount applied")
                if (skippedCount > 0) append(", $skippedCount skipped")
                if (failedCount > 0) append(", $failedCount failed")
                if (unavailableCount > 0) append(", $unavailableCount unavailable")
                append(".")
            }
        }

        val updated = QuickBoostUiState(
            canAccessDnd = canDnd,
            canWriteSettings = canWrite,
            isBrightnessReduced = brightnessNowApplied,
            isDndApplied = dndNowApplied,
            isAutoRotateLocked = autoRotateNowLocked,
            hasActiveReversibleChanges = brightnessNowApplied || dndNowApplied || autoRotateNowLocked,
            hasAnySupportedAction = true,
            hasExecutedOnce = true,
            thermalSnapshot = snapshot,
            actionResults = results,
            summaryMessage = summary,
            healthScore = analysis.healthReport.score,
            healthTier = analysis.healthReport.conditionTier,
            healthSummary = analysis.healthReport.summaryHeadline,
            drainSummary = analysis.healthReport.batteryDrain.summaryText,
            memorySummary = if (resolvedStats.totalMemoryGb > 0f) {
                "${resolvedStats.availableMemoryGb} GB avail / ${resolvedStats.totalMemoryGb} GB"
            } else "RAM telemetry N/A",
            advisories = analysis.advisories,
            permissionFailures = permFailures.distinct(),
            recommendedActionIds = analysis.recommendedActionIds,
            noUsefulActionReason = noUsefulReason
        )
        publishStateIfCurrentLocked(updated, expectedGeneration)
    }

    /**
     * Coroutine wrapper for [restoreIfActive], serialized under [SystemSettingsLock.mutex]
     * on [ioDispatcher].
     */
    suspend fun restoreIfActiveAsync(context: Context): Boolean =
        withContext(ioDispatcher) {
            SystemSettingsLock.mutex.withLock {
                restoreIfActive(context)
            }
        }

    /**
     * Coroutine wrapper for [restoreIfActiveDetailed], serialized under [SystemSettingsLock.mutex]
     * on [ioDispatcher].
     */
    suspend fun restoreIfActiveDetailedAsync(context: Context): QuickBoostRestoreResult =
        withContext(ioDispatcher) {
            SystemSettingsLock.mutex.withLock {
                restoreIfActiveDetailed(context)
            }
        }

    /**
     * Restores any reversible settings applied by Quick Boost back to their prior values.
     * Returns `true` ONLY when at least one setting was actually restored back to its baseline.
     * Returns `false` when nothing was active, permissions were revoked, writes failed, or all
     * settings were already restored / manually modified by the user.
     */
    fun restoreIfActive(context: Context): Boolean = restoreIfActiveDetailed(context).restoredAny

    /**
     * Restores any reversible settings applied by Quick Boost and returns a structured
     * [QuickBoostRestoreResult] distinguishing restored, already-restored/user-modified,
     * permission-unavailable, and retryable write failures.
     */
    fun restoreIfActiveDetailed(context: Context): QuickBoostRestoreResult =
        SystemSettingsLock.withEngineLock {
            val prefs = prefs(context)
            val activeIds = buildSet {
                if (prefs.getBoolean(KEY_DND_APPLIED, false)) add("dnd")
                if (prefs.getBoolean(KEY_BRIGHTNESS_APPLIED, false)) add("brightness")
                if (prefs.getBoolean(KEY_AUTO_ROTATE_APPLIED, false)) add("auto_rotate")
            }
            if (activeIds.isEmpty()) {
                return@withEngineLock QuickBoostRestoreResult(
                    status = QuickBoostRestoreStatus.NO_ACTIVE_CHANGES
                )
            }

            val uiState = restoreQuickBoost(context)
            val relevant = uiState.actionResults.filter { it.id in activeIds }
            val restored = relevant.filter { it.outcome == QuickBoostOutcome.RESTORED }.map { it.title }
            val skipped = relevant.filter { it.outcome == QuickBoostOutcome.SKIPPED }.map { it.title }
            val unavailable = relevant.filter { it.outcome == QuickBoostOutcome.UNAVAILABLE }.map { it.title }
            val failed = relevant.filter { it.outcome == QuickBoostOutcome.FAILED }.map { it.title }

            val status = when {
                failed.isNotEmpty() -> QuickBoostRestoreStatus.FAILED_RETRYABLE
                unavailable.isNotEmpty() -> QuickBoostRestoreStatus.PERMISSION_UNAVAILABLE
                restored.isNotEmpty() -> QuickBoostRestoreStatus.RESTORED
                else -> QuickBoostRestoreStatus.ALREADY_RESTORED_OR_USER_MODIFIED
            }

            QuickBoostRestoreResult(
                status = status,
                restoredSettings = restored,
                skippedUserModified = skipped,
                permissionUnavailable = unavailable,
                failedRetryable = failed,
                hasRemainingBaseline = uiState.hasActiveReversibleChanges
            )
        }

    suspend fun restoreQuickBoostAsync(
        context: Context,
        batteryTempC: Float = _state.value.thermalSnapshot.batteryTempC,
        batteryLevelPercent: Int = _state.value.thermalSnapshot.batteryLevelPercent,
        isCharging: Boolean = _state.value.thermalSnapshot.isCharging,
        thermalStatus: String = _state.value.thermalSnapshot.thermalStatus,
        memoryUsagePercent: Int? = null,
        availableMemoryGb: Float? = null,
        displayRefreshRate: Float? = null,
        pingMs: Int? = null,
        jitterMs: Int? = null,
        packetLossPercent: Int? = null,
        isNetworkConnected: Boolean? = null,
        connectionType: String? = null,
        wifiBandLabel: String? = null,
        statsOverride: DeviceStats? = null,
        netStatsOverride: NetworkStats? = null
    ): QuickBoostUiState = withContext(ioDispatcher) {
        SystemSettingsLock.mutex.withLock {
            restoreQuickBoost(
                context = context,
                batteryTempC = batteryTempC,
                batteryLevelPercent = batteryLevelPercent,
                isCharging = isCharging,
                thermalStatus = thermalStatus,
                memoryUsagePercent = memoryUsagePercent,
                availableMemoryGb = availableMemoryGb,
                displayRefreshRate = displayRefreshRate,
                pingMs = pingMs,
                jitterMs = jitterMs,
                packetLossPercent = packetLossPercent,
                isNetworkConnected = isNetworkConnected,
                connectionType = connectionType,
                wifiBandLabel = wifiBandLabel,
                statsOverride = statsOverride,
                netStatsOverride = netStatsOverride
            )
        }
    }

    fun restoreQuickBoost(
        context: Context,
        batteryTempC: Float = _state.value.thermalSnapshot.batteryTempC,
        batteryLevelPercent: Int = _state.value.thermalSnapshot.batteryLevelPercent,
        isCharging: Boolean = _state.value.thermalSnapshot.isCharging,
        thermalStatus: String = _state.value.thermalSnapshot.thermalStatus,
        memoryUsagePercent: Int? = null,
        availableMemoryGb: Float? = null,
        displayRefreshRate: Float? = null,
        pingMs: Int? = null,
        jitterMs: Int? = null,
        packetLossPercent: Int? = null,
        isNetworkConnected: Boolean? = null,
        connectionType: String? = null,
        wifiBandLabel: String? = null,
        statsOverride: DeviceStats? = null,
        netStatsOverride: NetworkStats? = null
    ): QuickBoostUiState = SystemSettingsLock.withEngineLock {
        val expectedGeneration = stateGeneration
        val prefs = prefs(context)
        val canDnd = hasDndAccess(context)
        val canWrite = hasWriteSettingsAccess(context)

        val resolvedStats = statsOverride ?: buildEffectiveDeviceStats(
            context = context,
            batteryTempC = batteryTempC,
            batteryLevelPercent = batteryLevelPercent,
            isCharging = isCharging,
            thermalStatus = thermalStatus,
            memoryUsagePercent = memoryUsagePercent,
            availableMemoryGb = availableMemoryGb,
            displayRefreshRate = displayRefreshRate
        )
        val resolvedNet = netStatsOverride ?: buildEffectiveNetworkStats(
            context = context,
            isConnected = isNetworkConnected,
            connectionType = connectionType,
            wifiBandLabel = wifiBandLabel,
            pingMs = pingMs,
            jitterMs = jitterMs,
            packetLossPercent = packetLossPercent
        )
        val snapshot = evaluateThermalSnapshot(
            batteryTempC = resolvedStats.batteryTemperatureC,
            batteryLevelPercent = resolvedStats.batteryLevelPercent,
            isCharging = resolvedStats.isCharging,
            thermalStatus = resolvedStats.powerManagerThermalStatus
        )

        val wasBrightnessApplied = prefs.getBoolean(KEY_BRIGHTNESS_APPLIED, false)
        val wasDndApplied = prefs.getBoolean(KEY_DND_APPLIED, false)
        val wasAutoRotateApplied = prefs.getBoolean(KEY_AUTO_ROTATE_APPLIED, false)
        val results = mutableListOf<QuickBoostActionItem>()
        val editor = prefs.edit()
        val permFailures = buildPermissionFailuresList(canDnd, canWrite).toMutableList()

        // 1. Restore DND
        var dndStillActive = wasDndApplied
        if (wasDndApplied) {
            if (!canDnd) {
                permFailures.add("Cannot restore Do Not Disturb — access was revoked.")
                results.add(
                    QuickBoostActionItem(
                        id = "dnd",
                        title = "Do Not Disturb",
                        outcome = QuickBoostOutcome.UNAVAILABLE,
                        detail = "Cannot restore — Do Not Disturb access was revoked.",
                        isSupported = false
                    )
                )
            } else {
                val origFilter = prefs.getInt(KEY_ORIG_DND_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL)
                val targetFilter = prefs.getInt(KEY_TARGET_DND_FILTER, NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                val currentFilter = readCurrentDndFilter(context)

                if (currentFilter == targetFilter) {
                    val dndRestored = writeDndOverride?.invoke(context, origFilter)
                        ?: DeviceControlEngine.setDndFilter(context, origFilter)
                    if (dndRestored) {
                        results.add(
                            QuickBoostActionItem(
                                id = "dnd",
                                title = "Do Not Disturb",
                                outcome = QuickBoostOutcome.RESTORED,
                                detail = "Restored previous Do Not Disturb state.",
                                isSupported = true
                            )
                        )
                        editor.putBoolean(KEY_DND_APPLIED, false)
                        editor.remove(KEY_ORIG_DND_FILTER)
                        editor.remove(KEY_TARGET_DND_FILTER)
                        dndStillActive = false
                    } else {
                        permFailures.add("Android did not permit restoring Do Not Disturb.")
                        results.add(
                            QuickBoostActionItem(
                                id = "dnd",
                                title = "Do Not Disturb",
                                outcome = QuickBoostOutcome.FAILED,
                                detail = "Failed — Android did not permit restoring Do Not Disturb.",
                                isSupported = true
                            )
                        )
                        // Retain DND baseline so user can retry restoration
                    }
                } else {
                    results.add(
                        QuickBoostActionItem(
                            id = "dnd",
                            title = "Do Not Disturb",
                            outcome = QuickBoostOutcome.SKIPPED,
                            detail = "Preserved your manual Do Not Disturb change.",
                            isSupported = true
                        )
                    )
                    editor.putBoolean(KEY_DND_APPLIED, false)
                    editor.remove(KEY_ORIG_DND_FILTER)
                    editor.remove(KEY_TARGET_DND_FILTER)
                    dndStillActive = false
                }
            }
        } else {
            results.add(
                QuickBoostActionItem(
                    id = "dnd",
                    title = "Do Not Disturb",
                    outcome = if (canDnd) QuickBoostOutcome.READY else QuickBoostOutcome.UNAVAILABLE,
                    detail = if (canDnd) "No Quick Boost change to restore." else "Access not enabled in System Settings.",
                    isSupported = canDnd
                )
            )
        }

        // 2. Restore Brightness
        var brightnessStillActive = wasBrightnessApplied
        if (wasBrightnessApplied) {
            if (!canWrite) {
                permFailures.add("Cannot restore Screen Brightness — Modify system settings was revoked.")
                results.add(
                    QuickBoostActionItem(
                        id = "brightness",
                        title = "Reduce Brightness",
                        outcome = QuickBoostOutcome.UNAVAILABLE,
                        detail = "Cannot restore — Modify system settings access was revoked.",
                        isSupported = false
                    )
                )
            } else {
                val origMode = prefs.getInt(KEY_ORIG_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
                val origLevel = prefs.getInt(KEY_ORIG_BRIGHTNESS_LEVEL, -1)
                val targetLevel = prefs.getInt(KEY_TARGET_BRIGHTNESS_LEVEL, TARGET_BRIGHTNESS_LEVEL)
                val cr = context.contentResolver
                val (currentMode, currentLevel) = readCurrentBrightness(context)

                if (currentMode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL && currentLevel == targetLevel) {
                    val restoredOk = writeBrightnessOverride?.invoke(context, origMode, origLevel) ?: try {
                        val modeOk = Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, origMode)
                        val levelOk = if (origLevel in 1..255) {
                            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, origLevel)
                        } else {
                            true
                        }
                        modeOk && levelOk
                    } catch (_: Exception) {
                        false
                    }
                    if (restoredOk) {
                        results.add(
                            QuickBoostActionItem(
                                id = "brightness",
                                title = "Reduce Brightness",
                                outcome = QuickBoostOutcome.RESTORED,
                                detail = "Restored previous screen brightness.",
                                isSupported = true
                            )
                        )
                        editor.putBoolean(KEY_BRIGHTNESS_APPLIED, false)
                        editor.remove(KEY_ORIG_BRIGHTNESS_MODE)
                        editor.remove(KEY_ORIG_BRIGHTNESS_LEVEL)
                        editor.remove(KEY_TARGET_BRIGHTNESS_LEVEL)
                        brightnessStillActive = false
                    } else {
                        permFailures.add("System declined restoring screen brightness.")
                        results.add(
                            QuickBoostActionItem(
                                id = "brightness",
                                title = "Reduce Brightness",
                                outcome = QuickBoostOutcome.FAILED,
                                detail = "Failed — system declined restoring previous screen brightness.",
                                isSupported = true
                            )
                        )
                        // Retain brightness baseline so user can retry restoration
                    }
                } else {
                    results.add(
                        QuickBoostActionItem(
                            id = "brightness",
                            title = "Reduce Brightness",
                            outcome = QuickBoostOutcome.SKIPPED,
                            detail = "Preserved your manual brightness adjustment.",
                            isSupported = true
                        )
                    )
                    editor.putBoolean(KEY_BRIGHTNESS_APPLIED, false)
                    editor.remove(KEY_ORIG_BRIGHTNESS_MODE)
                    editor.remove(KEY_ORIG_BRIGHTNESS_LEVEL)
                    editor.remove(KEY_TARGET_BRIGHTNESS_LEVEL)
                    brightnessStillActive = false
                }
            }
        } else {
            results.add(
                QuickBoostActionItem(
                    id = "brightness",
                    title = "Reduce Brightness",
                    outcome = if (canWrite) QuickBoostOutcome.READY else QuickBoostOutcome.UNAVAILABLE,
                    detail = if (canWrite) "No Quick Boost change to restore." else "Access not enabled in System Settings.",
                    isSupported = canWrite
                )
            )
        }

        // 3. Restore Auto-Rotate
        var autoRotateStillLocked = wasAutoRotateApplied
        if (wasAutoRotateApplied) {
            if (!canWrite) {
                permFailures.add("Cannot restore Auto-Rotate — Modify system settings was revoked.")
                results.add(
                    QuickBoostActionItem(
                        id = "auto_rotate",
                        title = "Lock Screen Rotation",
                        outcome = QuickBoostOutcome.UNAVAILABLE,
                        detail = "Cannot restore — Modify system settings access was revoked.",
                        isSupported = false
                    )
                )
            } else {
                val origRotate = prefs.getInt(KEY_ORIG_AUTO_ROTATE, 1)
                val targetRotate = prefs.getInt(KEY_TARGET_AUTO_ROTATE, 0)
                val currentRotate = readCurrentAutoRotate(context)

                if (currentRotate == targetRotate) {
                    val restoredOk = writeAutoRotateOverride?.invoke(context, origRotate)
                        ?: DeviceControlEngine.setAutoRotate(context, origRotate)
                    if (restoredOk) {
                        results.add(
                            QuickBoostActionItem(
                                id = "auto_rotate",
                                title = "Lock Screen Rotation",
                                outcome = QuickBoostOutcome.RESTORED,
                                detail = "Restored previous screen rotation setting.",
                                isSupported = true
                            )
                        )
                        editor.putBoolean(KEY_AUTO_ROTATE_APPLIED, false)
                        editor.remove(KEY_ORIG_AUTO_ROTATE)
                        editor.remove(KEY_TARGET_AUTO_ROTATE)
                        autoRotateStillLocked = false
                    } else {
                        permFailures.add("System declined restoring screen rotation.")
                        results.add(
                            QuickBoostActionItem(
                                id = "auto_rotate",
                                title = "Lock Screen Rotation",
                                outcome = QuickBoostOutcome.FAILED,
                                detail = "Failed — system declined restoring previous screen rotation.",
                                isSupported = true
                            )
                        )
                        // Retain auto-rotate baseline so user can retry restoration
                    }
                } else {
                    results.add(
                        QuickBoostActionItem(
                            id = "auto_rotate",
                            title = "Lock Screen Rotation",
                            outcome = QuickBoostOutcome.SKIPPED,
                            detail = "Preserved your manual screen rotation change.",
                            isSupported = true
                        )
                    )
                    editor.putBoolean(KEY_AUTO_ROTATE_APPLIED, false)
                    editor.remove(KEY_ORIG_AUTO_ROTATE)
                    editor.remove(KEY_TARGET_AUTO_ROTATE)
                    autoRotateStillLocked = false
                }
            }
        } else {
            results.add(
                QuickBoostActionItem(
                    id = "auto_rotate",
                    title = "Lock Screen Rotation",
                    outcome = if (canWrite) QuickBoostOutcome.READY else QuickBoostOutcome.UNAVAILABLE,
                    detail = if (canWrite) "No Quick Boost change to restore." else "Access not enabled in System Settings.",
                    isSupported = canWrite
                )
            )
        }

        editor.apply()
        val anyStillActive = brightnessStillActive || dndStillActive || autoRotateStillLocked
        if (!anyStillActive) {
            SessionLifecycleMarker.clearQuickBoostMarker(context)
        }

        val analysis = analyzeConditions(context, resolvedStats, resolvedNet)
        val restoredCount = results.count { it.outcome == QuickBoostOutcome.RESTORED }
        val failedCount = results.count { it.outcome == QuickBoostOutcome.FAILED }
        val unavailableActiveCount = (if (wasDndApplied && !canDnd) 1 else 0) +
            (if (wasBrightnessApplied && !canWrite) 1 else 0) +
            (if (wasAutoRotateApplied && !canWrite) 1 else 0)
        val summary = when {
            restoredCount > 0 && (failedCount > 0 || unavailableActiveCount > 0) ->
                "Restored $restoredCount setting${if (restoredCount == 1) "" else "s"}; ${failedCount + unavailableActiveCount} retained for retry."
            restoredCount > 0 ->
                "Restored $restoredCount previous setting${if (restoredCount == 1) "" else "s"}."
            failedCount > 0 ->
                "Could not restore $failedCount setting${if (failedCount == 1) "" else "s"} — baseline retained for retry."
            unavailableActiveCount > 0 ->
                "Permissions missing for $unavailableActiveCount setting${if (unavailableActiveCount == 1) "" else "s"} — baseline retained."
            else ->
                "No settings needed restoration."
        }

        val updated = QuickBoostUiState(
            canAccessDnd = canDnd,
            canWriteSettings = canWrite,
            isBrightnessReduced = brightnessStillActive,
            isDndApplied = dndStillActive,
            isAutoRotateLocked = autoRotateStillLocked,
            hasActiveReversibleChanges = brightnessStillActive || dndStillActive || autoRotateStillLocked,
            hasAnySupportedAction = canDnd || canWrite,
            hasExecutedOnce = true,
            thermalSnapshot = snapshot,
            actionResults = results,
            summaryMessage = summary,
            healthScore = analysis.healthReport.score,
            healthTier = analysis.healthReport.conditionTier,
            healthSummary = analysis.healthReport.summaryHeadline,
            drainSummary = analysis.healthReport.batteryDrain.summaryText,
            memorySummary = if (resolvedStats.totalMemoryGb > 0f) {
                "${resolvedStats.availableMemoryGb} GB avail / ${resolvedStats.totalMemoryGb} GB"
            } else "RAM telemetry N/A",
            advisories = analysis.advisories,
            permissionFailures = permFailures.distinct(),
            recommendedActionIds = analysis.recommendedActionIds,
            noUsefulActionReason = analysis.noUsefulActionReason
        )
        publishStateIfCurrentLocked(updated, expectedGeneration)
    }

    fun resetForTesting(context: Context) {
        SystemSettingsLock.withEngineLock {
            writeDndOverride = null
            writeBrightnessOverride = null
            writeAutoRotateOverride = null
            prefs(context).edit().clear().commit()
            SessionLifecycleMarker.clearQuickBoostMarker(context)
            stateGeneration += 1L
            _state.update { QuickBoostUiState() }
        }
    }

    private fun buildQuickBoostAdvisories(
        stats: DeviceStats,
        netStats: NetworkStats,
        report: DeviceHealthReport,
        brightnessMode: Int,
        brightnessLevel: Int
    ): List<QuickBoostAdvisory> {
        val list = mutableListOf<QuickBoostAdvisory>()

        // 1. Thermal warning (never bypasses Android thermal protection)
        if (report.thermalAssessment.severity >= ProtectionSeverity.WARNING) {
            val tempLabel = if (stats.batteryTemperatureC > 0f) "${stats.batteryTemperatureC}°C" else "OS Load"
            list.add(
                QuickBoostAdvisory(
                    id = "qb_thermal_warn",
                    category = QuickBoostAdvisoryCategory.THERMAL,
                    title = "Thermal Headroom Reduced ($tempLabel)",
                    detail = "Android thermal protection remains active and is never disabled. Lower in-game shaders, remove thick cases, or cool down between matches.",
                    severity = report.thermalAssessment.severity
                )
            )
        } else if (stats.isCharging && stats.batteryTemperatureC >= 37.5f) {
            list.add(
                QuickBoostAdvisory(
                    id = "qb_charging_heat",
                    category = QuickBoostAdvisoryCategory.THERMAL,
                    title = "Charging Heat (${stats.batteryTemperatureC}°C)",
                    detail = "Playing while charging adds circuit heat. Unplug during matches if battery charge is sufficient.",
                    severity = ProtectionSeverity.WARNING
                )
            )
        }

        // 2. Battery-related limitations
        if (!stats.isCharging && stats.batteryLevelPercent in 0..25) {
            list.add(
                QuickBoostAdvisory(
                    id = "qb_low_battery",
                    category = QuickBoostAdvisoryCategory.BATTERY,
                    title = "Low Battery (${stats.batteryLevelPercent}%)",
                    detail = "Low charge can trigger OEM power throttling. Dim brightness or plug in after cooling.",
                    severity = if (stats.batteryLevelPercent <= 15) ProtectionSeverity.CRITICAL else ProtectionSeverity.WARNING
                )
            )
        } else if (stats.isPowerSaveMode) {
            list.add(
                QuickBoostAdvisory(
                    id = "qb_power_saver",
                    category = QuickBoostAdvisoryCategory.BATTERY,
                    title = "System Battery Saver Active",
                    detail = "Android Battery Saver caps background work and display rate; disable in System Settings only if charge is healthy.",
                    severity = ProtectionSeverity.ADVISORY
                )
            )
        }

        // 3. Unnecessary screen settings
        if (stats.displayRefreshRate >= 90f && (stats.batteryTemperatureC >= 38.5f || stats.batteryLevelPercent <= 30)) {
            list.add(
                QuickBoostAdvisory(
                    id = "qb_high_refresh",
                    category = QuickBoostAdvisoryCategory.DISPLAY,
                    title = "High Refresh Panel (${stats.displayRefreshRate.toInt()}Hz)",
                    detail = "Switching to 60Hz in Android Display Settings lowers display power & chassis heat if the game is capped at 60 FPS.",
                    severity = ProtectionSeverity.ADVISORY
                )
            )
        } else if (brightnessMode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL && brightnessLevel > 190) {
            list.add(
                QuickBoostAdvisory(
                    id = "qb_high_brightness",
                    category = QuickBoostAdvisoryCategory.DISPLAY,
                    title = "High Manual Brightness (${(brightnessLevel * 100) / 255}%)",
                    detail = "Lowering brightness to $TARGET_BRIGHTNESS_PERCENT% helps curb display power draw and panel warmth.",
                    severity = ProtectionSeverity.ADVISORY
                )
            )
        }

        // 4. Supported connectivity guidance
        if (!netStats.isConnected) {
            list.add(
                QuickBoostAdvisory(
                    id = "qb_offline",
                    category = QuickBoostAdvisoryCategory.CONNECTIVITY,
                    title = "Device Offline",
                    detail = "No active internet connection detected for online multiplayer.",
                    severity = ProtectionSeverity.WARNING
                )
            )
        } else if (netStats.wifiBandLabel == "2.4 GHz" || netStats.jitterMs > 25 || netStats.packetLossPercent > 0) {
            list.add(
                QuickBoostAdvisory(
                    id = "qb_net_jitter",
                    category = QuickBoostAdvisoryCategory.CONNECTIVITY,
                    title = "Network Stability Notice",
                    detail = "Use 5 GHz Wi-Fi closer to your router and pause other downloads to stabilize gateway latency (not game-server ping).",
                    severity = ProtectionSeverity.ADVISORY
                )
            )
        }

        // 5. Gaming-session preparation (never kills essential or background processes)
        if (report.memoryAssessment.pressureLevel >= DeviceConditionTier.CAUTION) {
            list.add(
                QuickBoostAdvisory(
                    id = "qb_ram_prep",
                    category = QuickBoostAdvisoryCategory.PREPARATION,
                    title = "Constrained RAM (${stats.availableMemoryGb} GB Avail)",
                    detail = "Close unused heavy apps manually before launching; ZeroX Boost never kills essential or background processes.",
                    severity = ProtectionSeverity.WARNING
                )
            )
        } else if (report.storageAssessment.pressureLevel >= DeviceConditionTier.CAUTION) {
            list.add(
                QuickBoostAdvisory(
                    id = "qb_storage_prep",
                    category = QuickBoostAdvisoryCategory.PREPARATION,
                    title = "Low Free Storage (${stats.availableStorageGb} GB)",
                    detail = "Free up space in System Settings > Storage for smooth shader caching.",
                    severity = ProtectionSeverity.ADVISORY
                )
            )
        }

        return list
    }

    private fun buildEffectiveDeviceStats(
        context: Context,
        batteryTempC: Float,
        batteryLevelPercent: Int,
        isCharging: Boolean,
        thermalStatus: String,
        memoryUsagePercent: Int? = null,
        availableMemoryGb: Float? = null,
        displayRefreshRate: Float? = null
    ): DeviceStats {
        val sys = DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 1500L)
        return sys.copy(
            batteryTemperatureC = if (batteryTempC > 0f) batteryTempC else 0f,
            batteryLevelPercent = batteryLevelPercent.coerceIn(0, 100),
            isCharging = isCharging,
            powerManagerThermalStatus = thermalStatus.ifBlank { sys.powerManagerThermalStatus },
            memoryUsagePercent = memoryUsagePercent ?: sys.memoryUsagePercent,
            availableMemoryGb = availableMemoryGb ?: sys.availableMemoryGb,
            displayRefreshRate = displayRefreshRate ?: sys.displayRefreshRate
        )
    }

    private fun buildEffectiveNetworkStats(
        context: Context,
        isConnected: Boolean? = null,
        connectionType: String? = null,
        wifiBandLabel: String? = null,
        pingMs: Int? = null,
        jitterMs: Int? = null,
        packetLossPercent: Int? = null
    ): NetworkStats {
        val sys = NetworkMonitor.getNetworkStats(context)
        return sys.copy(
            isConnected = isConnected ?: sys.isConnected,
            connectionType = connectionType ?: sys.connectionType,
            wifiBandLabel = wifiBandLabel ?: sys.wifiBandLabel,
            pingMs = pingMs ?: sys.pingMs,
            jitterMs = jitterMs ?: sys.jitterMs,
            packetLossPercent = packetLossPercent ?: sys.packetLossPercent
        )
    }

    private fun buildPermissionFailuresList(canDnd: Boolean, canWrite: Boolean): List<String> {
        val list = mutableListOf<String>()
        if (!canDnd) {
            list.add("Missing Do Not Disturb access (Settings > Apps > Special app access > Do Not Disturb access).")
        }
        if (!canWrite) {
            list.add("Missing Modify system settings access (Settings > Apps > Special app access > Modify system settings).")
        }
        return list
    }

    private fun readCurrentDndFilter(context: Context): Int {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && nm != null) {
                nm.currentInterruptionFilter
            } else {
                NotificationManager.INTERRUPTION_FILTER_ALL
            }
        } catch (_: Exception) {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
    }

    private fun readCurrentBrightness(context: Context): Pair<Int, Int> {
        val cr = context.contentResolver
        val mode = try {
            Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE)
        } catch (_: Exception) {
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        }
        val level = try {
            Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS)
        } catch (_: Exception) {
            128
        }
        return mode to level
    }

    private fun readCurrentAutoRotate(context: Context): Int {
        return try {
            Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION)
        } catch (_: Exception) {
            1
        }
    }

    private fun hasDndAccess(context: Context): Boolean = try {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && nm != null) {
            nm.isNotificationPolicyAccessGranted
        } else {
            true
        }
    } catch (_: Exception) {
        false
    }

    private fun hasWriteSettingsAccess(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.System.canWrite(context)
        } else {
            true
        }
    } catch (_: Exception) {
        false
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
