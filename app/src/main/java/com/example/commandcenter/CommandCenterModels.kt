package com.example.commandcenter

import com.example.data.*
import java.util.UUID

enum class CommandInputLanguage(val label: String) {
    JAVA_SYNTAX("Java Syntax"),
    PYTHON_SYNTAX("Python Syntax"),
    ENGLISH_NATURAL("Normal English"),
    UNKNOWN("Unrecognized")
}

enum class ZeroXOperatingMode(
    val title: String,
    val shortCode: String,
    val purpose: String,
    val summaryBullets: List<String>
) {
    MAXIMUM_EFFICIENCY(
        title = "Maximum Efficiency",
        shortCode = "EFFICIENCY",
        purpose = "Minimize ZeroX Boost resource overhead, pause nonessential work, and favor lightweight polling while preserving core safety & session restoration.",
        summaryBullets = listOf(
            "Extends active telemetry polling floor to 30s+ and suspends nonessential probes",
            "Reduces ZeroX animations & skips heavy backdrop bitmaps",
            "Throttles Smart Aim gyro rate and defers Wi-Fi high-performance lock unless needed",
            "Never claims to force CPU/GPU frequencies or bypass OS battery saver"
        )
    ),
    BALANCED_PERFORMANCE(
        title = "Balanced Performance",
        shortCode = "BALANCED",
        purpose = "Balance responsive game preparation, diagnostics, and telemetry overhead while suspending idle background scans.",
        summaryBullets = listOf(
            "Adapts polling cadence cleanly (10s–20s based on tier & thermals)",
            "Reuses cached Device IQ & thermal snapshots to avoid duplicate polling",
            "Suspends nonessential monitoring when collapsed or backgrounded"
        )
    ),
    MAXIMUM_STABILITY(
        title = "Maximum Stability",
        shortCode = "STABILITY",
        purpose = "Prioritize stable, uninterrupted gaming sessions using thermal-aware workload throttling, supported sustained performance APIs, and reversible preparation.",
        summaryBullets = listOf(
            "Prioritizes thermal-aware workload management (>= 20s poll cadence & animation restraint)",
            "Applies reversible DND, screen timeout, and orientation lock when authorized",
            "Engages API 24+ window Sustained Performance mode where hardware supports it",
            "Never forces clocks, overclocks, or bypasses Android thermal protection"
        )
    ),
    SMART_ADAPTIVE(
        title = "Smart Adaptive",
        shortCode = "ADAPTIVE",
        purpose = "Default intelligent policy that adapts automatically to Device IQ tier, RAM pressure, battery saver state, and OS thermal stress with anti-thrash hysteresis.",
        summaryBullets = listOf(
            "Selects lightweight path automatically on 2–4 GB RAM or memory-pressured phones",
            "Backs off background probes on Battery Saver or rising OS thermal levels",
            "Avoids rapid policy switching via hysteresis across minor fluctuations"
        )
    )
}

enum class CommandExecutionState(val label: String) {
    READY("Ready"),
    ANALYZING("Analyzing"),
    WAITING_FOR_PERMISSION("Waiting for Permission"),
    WAITING_FOR_CONFIRMATION("Waiting for Confirmation"),
    EXECUTING("Executing"),
    COMPLETED("Completed"),
    PARTIALLY_COMPLETED("Partially Completed"),
    UNSUPPORTED("Unsupported"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

enum class CommandCategory(val title: String) {
    DEVICE_INTELLIGENCE("Device Intelligence"),
    GAMING_PREPARATION("Gaming Preparation"),
    PERFORMANCE_STABILITY("Performance Stability"),
    THERMAL_MANAGEMENT("Thermal Management"),
    BATTERY_OPTIMIZATION("Battery-Aware Optimization"),
    MEMORY_AWARENESS("Memory Awareness"),
    NETWORK_DIAGNOSTICS("Network Diagnostics"),
    DISPLAY_PREPARATION("Display Preparation"),
    HUD_MANAGEMENT("HUD Management"),
    SESSION_MANAGEMENT("Gaming Session Management"),
    DEVICE_CLEANUP_GUIDANCE("Device Cleanup Guidance"),
    OPTIMIZATION_CONFIGURATIONS("Optimization Configurations"),
    PERFORMANCE_REPORTS("Performance Reports"),
    POWER_EFFICIENCY("Power & Efficiency Management")
}

enum class CommandIntentType(val label: String, val defaultCategory: CommandCategory) {
    WORK_WITH_GAME_BOOSTER("Master Game Booster Orchestration", CommandCategory.GAMING_PREPARATION),
    SET_OPERATING_MODE("Set ZeroX Operating Mode", CommandCategory.POWER_EFFICIENCY),
    ENABLE_THERMAL_GUARD("Configure Thermal-Aware Guard", CommandCategory.THERMAL_MANAGEMENT),
    ENABLE_BATTERY_GUARD("Configure Battery-Aware Backoff", CommandCategory.BATTERY_OPTIMIZATION),
    SET_LOW_END_MODE("Configure Low-End Memory Policy", CommandCategory.MEMORY_AWARENESS),
    ANALYZE_DEVICE("Analyze Device IQ & Capabilities", CommandCategory.DEVICE_INTELLIGENCE),
    INSPECT_FPS_INTELLIGENCE("Inspect FPS Intelligence & Provenance", CommandCategory.PERFORMANCE_STABILITY),
    RUN_NETWORK_DIAGNOSTICS("Run Network Diagnostics", CommandCategory.NETWORK_DIAGNOSTICS),
    PREPARE_PHONE_FOR_GAME("Prepare System Settings", CommandCategory.GAMING_PREPARATION),
    CONFIGURE_DISPLAY("Configure Display / DND Settings", CommandCategory.DISPLAY_PREPARATION),
    CONFIGURE_HUD("Configure Overlay / No-HUD Mode", CommandCategory.HUD_MANAGEMENT),
    START_SESSION("Start Tracked Gaming Session", CommandCategory.SESSION_MANAGEMENT),
    RESTORE_AND_END_SESSION("End Session & Restore Settings", CommandCategory.SESSION_MANAGEMENT),
    SHOW_CLEANUP_GUIDE("Open Clean Up Your Phone Guide", CommandCategory.DEVICE_CLEANUP_GUIDANCE),
    SHOW_REPORTS("Inspect Performance Reports", CommandCategory.PERFORMANCE_REPORTS),
    APPLY_POWER_EFFICIENCY("Reduce Nonessential Background Workload", CommandCategory.POWER_EFFICIENCY),
    SAVE_CONFIGURATION("Save Gaming Configuration", CommandCategory.OPTIMIZATION_CONFIGURATIONS),
    LOAD_CONFIGURATION("Validate & Load Saved Configuration", CommandCategory.OPTIMIZATION_CONFIGURATIONS),
    EXECUTE_PLAN("Execute Prepared Plan", CommandCategory.GAMING_PREPARATION),
    UNSUPPORTED_OPERATION("Unsupported / Restricted Request", CommandCategory.GAMING_PREPARATION)
}

enum class ActionSupportLevel(val badgeLabel: String) {
    SUPPORTED_AUTOMATIC("Supported"),
    PERMISSION_DEPENDENT("Permission Needed"),
    MANUAL_ONLY("Manual Only"),
    UNSUPPORTED("Unsupported")
}

enum class ActionVerificationState(val label: String) {
    NOT_RUN("Pending"),
    VERIFIED("Verified"),
    PARTIAL("Partially Verified"),
    SKIPPED("Skipped"),
    MANUAL_REQUIRED("Manual Step"),
    UNSUPPORTED("Unsupported"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

enum class CommandActionKind {
    SET_OPERATING_MODE,
    CONFIGURE_POWER_EFFICIENCY,
    EVALUATE_DEVICE_IQ,
    EVALUATE_FPS_INTELLIGENCE,
    RUN_NETWORK_CHECK,
    PAUSE_NONESSENTIAL_ZEROX_WORK,
    APPLY_DND_FILTER,
    APPLY_SCREEN_TIMEOUT,
    APPLY_SCREEN_BRIGHTNESS,
    APPLY_AUTO_ROTATE_LOCK,
    APPLY_SUSTAINED_PERFORMANCE,
    CONFIGURE_WIFI_LOW_LATENCY_LOCK,
    CONFIGURE_HUD_MODE,
    START_SESSION_TRACKING,
    RESTORE_SESSION_SETTINGS,
    OPEN_PHONE_CLEANUP_GUIDE,
    OPEN_PERFORMANCE_REPORTS,
    SAVE_GAMING_CONFIG,
    LOAD_GAMING_CONFIG,
    MANUAL_IN_GAME_RECOMMENDATION,
    MANUAL_DEVELOPER_OPTIONS_REVIEW,
    MANUAL_OEM_GAME_SPACE,
    UNSUPPORTED_REQUEST
}

data class StructuredCommandOperation(
    val intent: CommandIntentType,
    val category: CommandCategory = intent.defaultCategory,
    val rawStatement: String,
    val targetGameQuery: String? = null,
    val operatingMode: ZeroXOperatingMode? = null,
    val boolArg: Boolean? = null,
    val intArg: Int? = null,
    val stringArg: String? = null,
    val unsupportedReason: String? = null,
    val confidence: Float = 1.0f
)

data class ParsedCommandRequest(
    val commandId: String = UUID.randomUUID().toString().take(12),
    val rawInput: String,
    val language: CommandInputLanguage,
    val operations: List<StructuredCommandOperation>,
    val primaryIntent: CommandIntentType,
    val targetGameQuery: String? = null,
    val requestedMode: ZeroXOperatingMode? = null,
    val requestedThermalGuard: Boolean? = null,
    val requestedBatteryGuard: Boolean? = null,
    val requestedLowEndMode: Boolean? = null,
    val requestedNoHudMode: Boolean? = null,
    val requestedDnd: Boolean? = null,
    val requestedBrightness: Int? = null,
    val requestedTimeoutSec: Int? = null,
    val requestedAutoRotateLock: Boolean? = null,
    val requestedNetworkCheck: Boolean = false,
    val requestedReduceBackgroundWorkload: Boolean = false,
    val shouldExecuteImmediately: Boolean = false,
    val syntaxErrors: List<String> = emptyList(),
    val ambiguities: List<String> = emptyList(),
    val clarificationOptions: List<String> = emptyList(),
    val unsupportedReasons: List<String> = emptyList(),
    val timestampMs: Long = System.currentTimeMillis()
) {
    val hasSyntaxErrors: Boolean get() = syntaxErrors.isNotEmpty()
    val isAmbiguous: Boolean get() = ambiguities.isNotEmpty()
    val hasExecutableOperations: Boolean
        get() = operations.any { it.intent != CommandIntentType.UNSUPPORTED_OPERATION }
}

data class CommandPermissionCheck(
    val type: AppPermissionType,
    val title: String,
    val isGranted: Boolean,
    val isRequiredForPlan: Boolean,
    val explanation: String
)

data class ProposedCommandAction(
    val id: String,
    val kind: CommandActionKind,
    val title: String,
    val category: CommandCategory,
    val description: String,
    val recommendationReason: String,
    val supportLevel: ActionSupportLevel,
    val requiredPermission: AppPermissionType? = null,
    val permissionExplanation: String? = null,
    val isReversible: Boolean = false,
    val willExecuteByDefault: Boolean = true,
    val manualGuidance: String? = null,
    val unsupportedReason: String? = null,
    val targetGameName: String? = null,
    val targetMode: ZeroXOperatingMode? = null,
    val intParam: Int? = null,
    val boolParam: Boolean? = null,
    val stringParam: String? = null,
    val verificationState: ActionVerificationState = ActionVerificationState.NOT_RUN,
    val verificationDetail: String = ""
)

data class PowerEfficiencyEvaluation(
    val selectedMode: ZeroXOperatingMode,
    val effectiveMode: ZeroXOperatingMode,
    val recommendedPollingIntervalMs: Long,
    val suppressAnimations: Boolean,
    val suppressHeavyGraphics: Boolean,
    val suspendNonEssentialMonitoring: Boolean,
    val deferNetworkProbes: Boolean,
    val deferWifiLock: Boolean,
    val sensorSamplingPeriodUs: Int,
    val lowEndPolicyActive: Boolean,
    val thermalRiskLevel: ProtectionSeverity,
    val batteryBackoffActive: Boolean,
    val isAppBackgrounded: Boolean,
    val activePolicies: List<String>,
    val rationaleReasons: List<String>,
    val policySwitchCount: Int,
    val thermalGuardEnabled: Boolean = true,
    val batteryGuardEnabled: Boolean = true
)

data class CommandExecutionPlan(
    val commandId: String,
    val parsedRequest: ParsedCommandRequest,
    val targetGame: GameProfile? = null,
    val targetGameDisplayName: String = "General Device Session",
    val isTargetGameInstalled: Boolean = false,
    val deviceIqReport: DeviceIqReport? = null,
    val fpsReport: FpsIntelligenceReport? = null,
    val thermalSnapshot: ThermalSnapshot? = null,
    val deviceStats: DeviceStats? = null,
    val networkStats: NetworkStats? = null,
    val powerEfficiency: PowerEfficiencyEvaluation,
    val selectedMode: ZeroXOperatingMode,
    val effectiveMode: ZeroXOperatingMode,
    val requiredCapabilities: List<String>,
    val requiredPermissions: List<CommandPermissionCheck>,
    val proposedActions: List<ProposedCommandAction>,
    val warnings: List<String> = emptyList(),
    val unsupportedExplanations: List<String> = emptyList(),
    val state: CommandExecutionState = CommandExecutionState.READY,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    val automaticReadyCount: Int
        get() = proposedActions.count {
            it.supportLevel == ActionSupportLevel.SUPPORTED_AUTOMATIC && it.willExecuteByDefault
        }
    val permissionBlockedCount: Int
        get() = proposedActions.count { it.supportLevel == ActionSupportLevel.PERMISSION_DEPENDENT }
    val manualOnlyCount: Int
        get() = proposedActions.count { it.supportLevel == ActionSupportLevel.MANUAL_ONLY }
    val unsupportedCount: Int
        get() = proposedActions.count { it.supportLevel == ActionSupportLevel.UNSUPPORTED }
}

data class CommandExecutionReport(
    val commandId: String,
    val inputLanguage: CommandInputLanguage,
    val rawInput: String,
    val parsedIntent: CommandIntentType,
    val targetGameTitle: String,
    val targetPackageName: String? = null,
    val selectedMode: ZeroXOperatingMode,
    val effectiveMode: ZeroXOperatingMode,
    val executionState: CommandExecutionState,
    val requiredCapabilities: List<String>,
    val requiredPermissions: List<CommandPermissionCheck>,
    val proposedActions: List<ProposedCommandAction>,
    val appliedCount: Int,
    val verifiedCount: Int,
    val skippedCount: Int,
    val manualOnlyCount: Int,
    val unsupportedCount: Int,
    val failedCount: Int,
    val verificationSummary: String,
    val restorationStatus: String,
    val unsupportedExplanations: List<String>,
    val warnings: List<String>,
    val summaryText: String,
    val recommendedNavigationTarget: String? = null,
    val executedAtMs: Long = System.currentTimeMillis()
)

data class CommandHistoryEntry(
    val commandId: String,
    val rawCommand: String,
    val language: CommandInputLanguage,
    val primaryIntent: CommandIntentType,
    val targetGameTitle: String?,
    val executionState: CommandExecutionState,
    val timestampMs: Long
)

data class SavedGamingConfig(
    val id: String,
    val name: String,
    val targetGameTitle: String,
    val targetPackageName: String?,
    val operatingMode: ZeroXOperatingMode,
    val enableThermalGuard: Boolean,
    val enableBatteryGuard: Boolean,
    val enableDnd: Boolean,
    val adjustScreenTimeoutSec: Int?,
    val adjustBrightness: Int?,
    val lockAutoRotate: Boolean?,
    val preferNoHudMode: Boolean,
    val reduceBackgroundWorkload: Boolean,
    val createdAtMs: Long
) {
    fun toCanonicalCommand(): String = buildString {
        if (targetGameTitle.isNotBlank() && targetGameTitle != "General Device Session") {
            append("zerox.work_with_game_booster(\"")
            append(targetGameTitle)
            append("\")\n")
        }
        append("zerox.set_mode(\"")
        append(operatingMode.name)
        append("\")\n")
        if (enableThermalGuard) append("zerox.enable_thermal_guard(True)\n")
        if (enableBatteryGuard) append("zerox.enable_battery_guard(True)\n")
        if (enableDnd) append("zerox.set_dnd(True)\n")
        if (adjustScreenTimeoutSec != null) append("zerox.set_screen_timeout($adjustScreenTimeoutSec)\n")
        if (adjustBrightness != null) append("zerox.set_brightness($adjustBrightness)\n")
        if (lockAutoRotate != null) append("zerox.set_auto_rotate_lock(${if (lockAutoRotate) "True" else "False"})\n")
        if (preferNoHudMode) append("zerox.set_no_hud_mode(True)\n")
        append("zerox.execute()")
    }
}

data class CommandSuggestion(
    val label: String,
    val commandText: String,
    val language: CommandInputLanguage,
    val description: String
)

data class CommandCenterUiState(
    val rawInput: String = "",
    val detectedLanguage: CommandInputLanguage = CommandInputLanguage.ENGLISH_NATURAL,
    val executionState: CommandExecutionState = CommandExecutionState.READY,
    val powerEfficiency: PowerEfficiencyEvaluation? = null,
    val parsedRequest: ParsedCommandRequest? = null,
    val activePlan: CommandExecutionPlan? = null,
    val lastReport: CommandExecutionReport? = null,
    val history: List<CommandHistoryEntry> = emptyList(),
    val recentReports: List<CommandExecutionReport> = emptyList(),
    val savedConfigs: List<SavedGamingConfig> = emptyList(),
    val suggestions: List<CommandSuggestion> = emptyList(),
    val statusBanner: String? = null,
    val runningPhaseText: String? = null,
    val voiceFeedbackEnabled: Boolean = true,
    val isBusy: Boolean = false
)
