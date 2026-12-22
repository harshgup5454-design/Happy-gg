package com.example.commandcenter

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.example.data.*
import com.example.service.GamingOverlayService
import com.example.smartgaming.SmartGamingManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Production Command Execution Orchestrator for ZeroX Boost 2.0.
 *
 * Implements the 12-stage execution pipeline:
 * Input -> Language Detection -> Syntax / Intent Parsing -> Structured Command Representation
 * -> Validation -> Device Capability Check -> Permission Check -> Optimization Plan
 * -> User Consent -> Supported Action Execution -> Verification -> Execution Report.
 *
 * Coordinates existing ZeroX subsystems without duplicating logic or forcing unsupported OS actions.
 */
object MasterCommandOrchestrator {

    suspend fun buildExecutionPlan(
        context: Context,
        parsed: ParsedCommandRequest,
        knownGames: List<GameProfile>,
        benchmarkSessions: List<BenchmarkSessionReport> = emptyList(),
        benchmarkLabResults: List<BenchmarkLabRunResult> = emptyList(),
        activity: Activity? = null
    ): CommandExecutionPlan = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext

        // 1. Identify target game cleanly (fuzzy match against library)
        val matchedGame = resolveGameProfile(parsed.targetGameQuery, knownGames)
        val gameInstalled = matchedGame?.let {
            try {
                GameSpaceManager.isPackageInstalled(appContext, it.packageName)
            } catch (_: Exception) {
                it.isInstalled
            }
        } ?: false
        val targetDisplayName = matchedGame?.name
            ?: parsed.targetGameQuery?.takeIf { it.isNotBlank() }
            ?: "General Device Session"

        // 2. Read Device IQ + RAM + CPU/GPU/Display + Battery + Thermal from existing engines
        val stats = DeviceMonitor.getDeviceStatsCached(appContext, maxAgeMs = 2_000L, includeThermalHeadroom = true)
        val thermalSnapshot = ThermalMonitor.getThermalSnapshot(appContext, preFetchedStats = stats)
        val cachedCap = DeviceCapabilityProbe.getCachedProfile() ?: DeviceCapabilityProbe.probe(appContext, force = false)
        val deviceIq = ZeroXDeviceIqEngine.evaluate(
            profile = cachedCap,
            stats = stats,
            thermalSnapshot = thermalSnapshot
        )

        // 3. Apply requested operating mode / guards safely before planning or compute target policy
        val currentSelectedMode = parsed.requestedMode ?: PowerEfficiencyEngine.getSelectedMode(appContext)
        val powerEval = PowerEfficiencyEngine.evaluate(
            context = appContext,
            capabilityProfile = cachedCap,
            stats = stats,
            thermalSnapshot = thermalSnapshot
        )
        val projectedEffectiveMode = if (parsed.requestedMode != null) {
            if (parsed.requestedMode == ZeroXOperatingMode.SMART_ADAPTIVE) {
                powerEval.effectiveMode
            } else {
                parsed.requestedMode
            }
        } else {
            powerEval.effectiveMode
        }

        // 4. Read FPS Intelligence with strict provenance
        val fpsReport = ZeroXFpsIntelligenceEngine.evaluate(
            selectedGameProfile = matchedGame,
            gameTitle = targetDisplayName.takeIf { it != "General Device Session" },
            packageName = matchedGame?.packageName,
            deviceIqReport = deviceIq,
            deviceStats = stats,
            sessions = benchmarkSessions,
            benchmarkLabResults = benchmarkLabResults
        )

        // 5. Network diagnostics (skip blocking ping probe if offline unless a test override is installed)
        val baseNetStats = NetworkMonitor.getNetworkStats(appContext)
        val canProbeNetwork = baseNetStats.isConnected || NetworkMonitor.pingStabilityOverrideForTesting != null
        val netStats = if (parsed.requestedNetworkCheck && !powerEval.deferNetworkProbes && canProbeNetwork) {
            val burst = NetworkMonitor.measurePingStability()
            baseNetStats.copy(
                pingMs = burst.avgPing,
                secondaryPingMs = burst.secondaryPing,
                minPingMs = burst.minPing,
                maxPingMs = burst.maxPing,
                jitterMs = burst.jitter,
                dnsResolutionMs = burst.dnsTimeMs,
                packetLossPercent = burst.packetLossPercent,
                timeoutCount = burst.timeoutCount,
                connectionSuccessRate = burst.successRate,
                stabilityRating = burst.rating
            )
        } else {
            baseNetStats
        }

        // 6. Permission audit (check current status; only flag permissions needed for this plan)
        val permAudit = PermissionManager.auditPermissions(appContext, activity)
        val deviceCaps = DeviceControlEngine.detectCapabilities(appContext)

        val actions = mutableListOf<ProposedCommandAction>()
        val warnings = mutableListOf<String>()
        val unsupportedNotes = parsed.unsupportedReasons.toMutableList()
        val requiredCapabilities = mutableListOf<String>()

        if (matchedGame != null && !gameInstalled) {
            warnings.add("${matchedGame.name} is saved in your Gaming Space profile, though the APK is not currently installed on this device.")
        }
        if (thermalSnapshot.thermalStatusCode >= PowerManagerCompat.MODERATE || thermalSnapshot.batteryTemperatureC >= 39.5f) {
            warnings.add("Elevated thermal load detected (${thermalSnapshot.sourceDescription}). High-load features will stay restrained to avoid compounding heat.")
        }
        if (stats.isPowerSaveMode || powerEval.batteryBackoffActive) {
            warnings.add("Battery Saver or low-battery backoff is active: ZeroX defers network ping probes and Wi-Fi high-performance locks.")
        }

        // Map unsupported operations first so nothing is hidden
        parsed.operations.filter { it.intent == CommandIntentType.UNSUPPORTED_OPERATION }.forEachIndexed { idx, op ->
            val reason = op.unsupportedReason ?: "Unsupported Android operation: '${op.rawStatement}'."
            unsupportedNotes.add(reason)
            actions.add(
                ProposedCommandAction(
                    id = "unsupported_$idx",
                    kind = CommandActionKind.UNSUPPORTED_REQUEST,
                    title = "Unsupported Request Blocked",
                    category = CommandCategory.GAMING_PREPARATION,
                    description = op.rawStatement,
                    recommendationReason = "ZeroX enforces Android sandbox, Play policy, and thermal/battery safety boundaries.",
                    supportLevel = ActionSupportLevel.UNSUPPORTED,
                    willExecuteByDefault = false,
                    unsupportedReason = reason
                )
            )
        }

        // Map requested operations into concrete, honest proposed actions
        val hasMasterBooster = parsed.operations.any { it.intent == CommandIntentType.WORK_WITH_GAME_BOOSTER }
        val hasRestoreIntent = parsed.operations.any { it.intent == CommandIntentType.RESTORE_AND_END_SESSION }
        val hasAnalyzeIntent = parsed.operations.any { it.intent == CommandIntentType.ANALYZE_DEVICE }
        val hasFpsIntent = parsed.operations.any { it.intent == CommandIntentType.INSPECT_FPS_INTELLIGENCE }
        val hasCleanupIntent = parsed.operations.any { it.intent == CommandIntentType.SHOW_CLEANUP_GUIDE }
        val hasReportsIntent = parsed.operations.any { it.intent == CommandIntentType.SHOW_REPORTS }
        val hasSaveConfig = parsed.operations.firstOrNull { it.intent == CommandIntentType.SAVE_CONFIGURATION }
        val hasLoadConfig = parsed.operations.firstOrNull { it.intent == CommandIntentType.LOAD_CONFIGURATION }

        // A. Operating Mode & Power Efficiency Adaptation
        if (parsed.requestedMode != null || hasMasterBooster || parsed.requestedThermalGuard != null ||
            parsed.requestedBatteryGuard != null || parsed.requestedLowEndMode != null ||
            parsed.requestedReduceBackgroundWorkload
        ) {
            actions.add(
                ProposedCommandAction(
                    id = "power_efficiency_mode",
                    kind = CommandActionKind.SET_OPERATING_MODE,
                    title = "Engage ${projectedEffectiveMode.title} Policy",
                    category = CommandCategory.POWER_EFFICIENCY,
                    description = "Configure ZeroX Power & Efficiency Engine (${currentSelectedMode.title} -> effective ${projectedEffectiveMode.title}, poll ${powerEval.recommendedPollingIntervalMs / 1000}s).",
                    recommendationReason = powerEval.rationaleReasons.firstOrNull()
                        ?: "Coordinates ZeroX telemetry cadence, Low-End Mode, and thermal/battery guards.",
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC,
                    targetMode = currentSelectedMode,
                    boolParam = parsed.requestedLowEndMode
                )
            )
        }

        if (parsed.requestedThermalGuard != null || hasMasterBooster ||
            parsed.requestedBatteryGuard != null
        ) {
            val enableThermal = parsed.requestedThermalGuard ?: PowerEfficiencyEngine.isThermalGuardEnabled(appContext)
            val enableBattery = parsed.requestedBatteryGuard ?: PowerEfficiencyEngine.isBatteryGuardEnabled(appContext)
            actions.add(
                ProposedCommandAction(
                    id = "thermal_battery_guards",
                    kind = CommandActionKind.CONFIGURE_POWER_EFFICIENCY,
                    title = "Configure Thermal & Battery Guards",
                    category = CommandCategory.THERMAL_MANAGEMENT,
                    description = "Thermal Guard: ${if (enableThermal) "Enabled" else "Off"} • Battery Guard: ${if (enableBattery) "Enabled" else "Off"} (ZeroX never disables Android thermal throttling).",
                    recommendationReason = "Reduces ZeroX's own polling & animation load when OS thermal status or battery saver triggers.",
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC,
                    boolParam = enableThermal,
                    intParam = if (enableBattery) 1 else 0
                )
            )
        }

        if (hasMasterBooster || hasAnalyzeIntent) {
            requiredCapabilities.add("Device IQ Hardware Probe (${deviceIq.tier.displayName}, ${String.format(Locale.US, "%.1f", deviceIq.ram.totalRamGb)} GB RAM)")
            actions.add(
                ProposedCommandAction(
                    id = "eval_device_iq",
                    kind = CommandActionKind.EVALUATE_DEVICE_IQ,
                    title = "Device IQ & Capability Inspection",
                    category = CommandCategory.DEVICE_INTELLIGENCE,
                    description = "${deviceIq.tier.displayName} • ${deviceIq.gpu.glRenderer ?: "GPU probe pending"} • ${String.format(Locale.US, "%.1f", deviceIq.ram.availableRamGb)}/${String.format(Locale.US, "%.1f", deviceIq.ram.totalRamGb)} GB RAM • ${thermalSnapshot.thermalStatusLabel}",
                    recommendationReason = "Ensures recommendations match real hardware limits rather than generic claims.",
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC
                )
            )
        }

        if (hasMasterBooster || hasFpsIntent) {
            requiredCapabilities.add("Four-Pillar FPS Intelligence (Provenance: ${fpsReport.stabilityPillar.provenance.label})")
            val fpsDesc = buildString {
                append("Measured External FPS: ${fpsReport.measuredPillar.provenance.label}")
                append(" • Stability Risk: ${fpsReport.stabilityPillar.risk.label}")
                val targetFps = fpsReport.supportedLimitsPillar.recommendedTargetFps
                if (targetFps != null) {
                    append(" • Realistic Target: ~$targetFps FPS")
                }
            }
            actions.add(
                ProposedCommandAction(
                    id = "eval_fps_intel",
                    kind = CommandActionKind.EVALUATE_FPS_INTELLIGENCE,
                    title = "Inspect FPS Intelligence ($targetDisplayName)",
                    category = CommandCategory.PERFORMANCE_STABILITY,
                    description = fpsDesc,
                    recommendationReason = "Separates unmeasurable third-party FPS from qualitative stability risk and realistic game/display limits.",
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC,
                    targetGameName = targetDisplayName
                )
            )
        }

        if (parsed.requestedNetworkCheck || (hasMasterBooster && netStats.isConnected)) {
            val netDesc = if (netStats.pingMs > 0) {
                "${netStats.connectionType} • Ping ${netStats.pingMs} ms • Jitter ${netStats.jitterMs} ms (${netStats.stabilityRating})"
            } else {
                "${netStats.connectionType} • Run lightweight gateway TCP stability check"
            }
            actions.add(
                ProposedCommandAction(
                    id = "network_diag",
                    kind = CommandActionKind.RUN_NETWORK_CHECK,
                    title = "Network Latency & Jitter Check",
                    category = CommandCategory.NETWORK_DIAGNOSTICS,
                    description = netDesc,
                    recommendationReason = if (powerEval.deferNetworkProbes) {
                        "Battery/Efficiency mode prefers passive network state over active ping bursts."
                    } else {
                        "Verifies connection stability before launching multiplayer games."
                    },
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC
                )
            )
        }

        // B. Pause Nonessential ZeroX Work
        if (hasMasterBooster || parsed.requestedReduceBackgroundWorkload ||
            projectedEffectiveMode == ZeroXOperatingMode.MAXIMUM_EFFICIENCY ||
            projectedEffectiveMode == ZeroXOperatingMode.MAXIMUM_STABILITY
        ) {
            actions.add(
                ProposedCommandAction(
                    id = "pause_bg_work",
                    kind = CommandActionKind.PAUSE_NONESSENTIAL_ZEROX_WORK,
                    title = "Pause Nonessential ZeroX Background Work",
                    category = CommandCategory.MEMORY_AWARENESS,
                    description = "Suspends idle telemetry polling, clears transient app-icon/diagnostic caches, and preserves SessionRestorationCoordinator recovery.",
                    recommendationReason = "Frees ZeroX's own memory footprint without force-stopping other apps.",
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC,
                    isReversible = true
                )
            )
        }

        // C. Reversible Android Preparation Settings (Permission-gated!)
        val wantsDnd = parsed.requestedDnd ?: (hasMasterBooster && projectedEffectiveMode != ZeroXOperatingMode.MAXIMUM_EFFICIENCY)
        if (wantsDnd) {
            val canDnd = permAudit.hasDndAccess
            val dndSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
            actions.add(
                ProposedCommandAction(
                    id = "prep_dnd",
                    kind = CommandActionKind.APPLY_DND_FILTER,
                    title = "Enable Priority Do Not Disturb",
                    category = CommandCategory.GAMING_PREPARATION,
                    description = "Sets Do Not Disturb to Priority Only during gameplay; saves original filter to Room for automatic restoration.",
                    recommendationReason = "Reduces mid-match notification popups and head-up interruptions.",
                    supportLevel = when {
                        !dndSupported -> ActionSupportLevel.UNSUPPORTED
                        canDnd -> ActionSupportLevel.SUPPORTED_AUTOMATIC
                        else -> ActionSupportLevel.PERMISSION_DEPENDENT
                    },
                    requiredPermission = AppPermissionType.DND_ACCESS,
                    permissionExplanation = "Notification Policy access lets ZeroX switch Do Not Disturb during gameplay and restore your original policy afterward.",
                    isReversible = true,
                    willExecuteByDefault = canDnd,
                    boolParam = parsed.requestedDnd ?: true,
                    unsupportedReason = if (!dndSupported) "DND policy API requires Android 6.0+." else null
                )
            )
        }

        val wantsTimeoutSec = parsed.requestedTimeoutSec ?: if (hasMasterBooster && projectedEffectiveMode != ZeroXOperatingMode.MAXIMUM_EFFICIENCY) 300 else null
        if (wantsTimeoutSec != null) {
            val canWrite = permAudit.hasWriteSettings
            actions.add(
                ProposedCommandAction(
                    id = "prep_timeout",
                    kind = CommandActionKind.APPLY_SCREEN_TIMEOUT,
                    title = "Set Reversible Screen Timeout (${wantsTimeoutSec / 60} min)",
                    category = CommandCategory.DISPLAY_PREPARATION,
                    description = "Extends screen timeout to ${wantsTimeoutSec}s during session while storing your original timeout in Room.",
                    recommendationReason = "Prevents screen dimming while waiting in lobbies or cutscenes.",
                    supportLevel = if (canWrite) ActionSupportLevel.SUPPORTED_AUTOMATIC else ActionSupportLevel.PERMISSION_DEPENDENT,
                    requiredPermission = AppPermissionType.WRITE_SETTINGS,
                    permissionExplanation = "Modify System Settings permission is required to change screen timeout temporarily and restore it afterward.",
                    isReversible = true,
                    willExecuteByDefault = canWrite,
                    intParam = wantsTimeoutSec * 1000
                )
            )
        }

        if (parsed.requestedBrightness != null) {
            val canWrite = permAudit.hasWriteSettings
            actions.add(
                ProposedCommandAction(
                    id = "prep_brightness",
                    kind = CommandActionKind.APPLY_SCREEN_BRIGHTNESS,
                    title = "Set Reversible Screen Brightness (${GamePreparationManager.brightnessToPercent(parsed.requestedBrightness)}%)",
                    category = CommandCategory.DISPLAY_PREPARATION,
                    description = "Sets manual display brightness (${parsed.requestedBrightness}/255) and saves original brightness mode/level.",
                    recommendationReason = "Stabilizes display luminance while preserving restoration on session end.",
                    supportLevel = if (canWrite) ActionSupportLevel.SUPPORTED_AUTOMATIC else ActionSupportLevel.PERMISSION_DEPENDENT,
                    requiredPermission = AppPermissionType.WRITE_SETTINGS,
                    permissionExplanation = "Modify System Settings permission is required to update and restore screen brightness.",
                    isReversible = true,
                    willExecuteByDefault = canWrite,
                    intParam = parsed.requestedBrightness
                )
            )
        }

        val wantsRotateLock = parsed.requestedAutoRotateLock
            ?: if (hasMasterBooster && projectedEffectiveMode == ZeroXOperatingMode.MAXIMUM_STABILITY) true else null
        if (wantsRotateLock != null) {
            val canWrite = permAudit.hasWriteSettings
            actions.add(
                ProposedCommandAction(
                    id = "prep_rotate_lock",
                    kind = CommandActionKind.APPLY_AUTO_ROTATE_LOCK,
                    title = if (wantsRotateLock) "Lock Auto-Rotate" else "Enable Auto-Rotate",
                    category = CommandCategory.DISPLAY_PREPARATION,
                    description = "Applies reversible orientation lock and stores previous ACCELEROMETER_ROTATION in Room.",
                    recommendationReason = "Prevents accidental landscape flip during gyroscope/touch aiming.",
                    supportLevel = if (canWrite) ActionSupportLevel.SUPPORTED_AUTOMATIC else ActionSupportLevel.PERMISSION_DEPENDENT,
                    requiredPermission = AppPermissionType.WRITE_SETTINGS,
                    permissionExplanation = "Modify System Settings permission is required to toggle auto-rotate and restore it when finished.",
                    isReversible = true,
                    willExecuteByDefault = canWrite,
                    boolParam = wantsRotateLock
                )
            )
        }

        // D. Sustained Performance Mode (API 24+ Activity Window Flag)
        if (hasMasterBooster && projectedEffectiveMode == ZeroXOperatingMode.MAXIMUM_STABILITY) {
            val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && deviceCaps.isSustainedPerformanceSupported
            requiredCapabilities.add("Window Sustained Performance Mode: ${if (supported) "Supported" else "Not reported by device HAL"}")
            actions.add(
                ProposedCommandAction(
                    id = "sustained_perf",
                    kind = CommandActionKind.APPLY_SUSTAINED_PERFORMANCE,
                    title = "Sustained Performance Window Hint",
                    category = CommandCategory.PERFORMANCE_STABILITY,
                    description = if (supported) {
                        "Activates Android Window.setSustainedPerformanceMode(true) while ZeroX Activity is active."
                    } else {
                        "Hardware HAL does not advertise PowerManager.isSustainedPerformanceModeSupported."
                    },
                    recommendationReason = "Helps compatible SoCs favor consistent clocks rather than short thermal spikes.",
                    supportLevel = if (supported && activity != null) ActionSupportLevel.SUPPORTED_AUTOMATIC else ActionSupportLevel.UNSUPPORTED,
                    willExecuteByDefault = supported && activity != null,
                    unsupportedReason = if (!supported) "Sustained Performance Mode is not supported by this device's Power HAL." else if (activity == null) "Requires active foreground Activity window." else null
                )
            )
        }

        // E. HUD / No-HUD Preference & Session Start/Restore
        val resolvedNoHud = parsed.requestedNoHudMode ?: if (hasMasterBooster && (deviceIq.ram.isLowRamDevice || powerEval.lowEndPolicyActive)) true else null
        if (resolvedNoHud != null) {
            val needsOverlayPerm = !resolvedNoHud
            val hasOverlayPerm = permAudit.hasOverlayPermission
            actions.add(
                ProposedCommandAction(
                    id = "hud_mode",
                    kind = CommandActionKind.CONFIGURE_HUD_MODE,
                    title = if (resolvedNoHud) "Use Zero-Overhead No-HUD Mode" else "Configure Floating HUD Mode",
                    category = CommandCategory.HUD_MANAGEMENT,
                    description = if (resolvedNoHud) {
                        "Runs session without a floating overlay window to minimize RAM & rendering overhead."
                    } else {
                        "Enables floating gaming sidebar overlay if Display Over Other Apps permission is granted."
                    },
                    recommendationReason = if (resolvedNoHud) {
                        "Ideal on 2–4 GB RAM phones or when avoiding extra overlay windows."
                    } else {
                        "Provides quick sidebar access to telemetry during play."
                    },
                    supportLevel = if (!needsOverlayPerm || hasOverlayPerm) {
                        ActionSupportLevel.SUPPORTED_AUTOMATIC
                    } else {
                        ActionSupportLevel.PERMISSION_DEPENDENT
                    },
                    requiredPermission = if (needsOverlayPerm) AppPermissionType.OVERLAY else null,
                    permissionExplanation = if (needsOverlayPerm) {
                        "Display Over Other Apps permission is needed to draw the floating overlay sidebar above games."
                    } else null,
                    isReversible = true,
                    willExecuteByDefault = !needsOverlayPerm || hasOverlayPerm,
                    boolParam = resolvedNoHud
                )
            )
        }

        if (parsed.operations.any { it.intent == CommandIntentType.START_SESSION }) {
            actions.add(
                ProposedCommandAction(
                    id = "start_session",
                    kind = CommandActionKind.START_SESSION_TRACKING,
                    title = "Start Tracked Gaming Session ($targetDisplayName)",
                    category = CommandCategory.SESSION_MANAGEMENT,
                    description = "Begins session telemetry tracking (using No-HUD mode when overlay permission is absent or disabled).",
                    recommendationReason = "Records thermal, RAM, and battery behavior for post-session comparison.",
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC,
                    isReversible = true,
                    targetGameName = targetDisplayName,
                    targetMode = projectedEffectiveMode
                )
            )
        }

        if (hasRestoreIntent) {
            actions.add(
                ProposedCommandAction(
                    id = "restore_session",
                    kind = CommandActionKind.RESTORE_SESSION_SETTINGS,
                    title = "End Active Session & Restore Settings",
                    category = CommandCategory.SESSION_MANAGEMENT,
                    description = "Routes exclusively through SessionRestorationCoordinator to restore DND, timeout, brightness, auto-rotate, and Wi-Fi locks.",
                    recommendationReason = "Ensures user system settings return safely to their pre-session baseline.",
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC
                )
            )
        }

        // F. Navigation & Configuration intents
        if (hasCleanupIntent) {
            actions.add(
                ProposedCommandAction(
                    id = "cleanup_guide",
                    kind = CommandActionKind.OPEN_PHONE_CLEANUP_GUIDE,
                    title = "Review Clean Up Your Phone Guide",
                    category = CommandCategory.DEVICE_CLEANUP_GUIDANCE,
                    description = "Opens safe manual checklist for Developer Options, Background Sync, Storage, and Notifications.",
                    recommendationReason = "Protected Android settings require informed user review rather than automated edits.",
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC
                )
            )
        }

        if (hasReportsIntent) {
            actions.add(
                ProposedCommandAction(
                    id = "open_reports",
                    kind = CommandActionKind.OPEN_PERFORMANCE_REPORTS,
                    title = "Open Performance Reports & Insights",
                    category = CommandCategory.PERFORMANCE_REPORTS,
                    description = "Displays recorded session history, thermal timelines, and FPS Intelligence records.",
                    recommendationReason = "Lets you compare stability and battery drain across sessions.",
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC
                )
            )
        }

        if (hasSaveConfig != null) {
            actions.add(
                ProposedCommandAction(
                    id = "save_cfg",
                    kind = CommandActionKind.SAVE_GAMING_CONFIG,
                    title = "Save Configuration '${hasSaveConfig.stringArg ?: "Saved Preset"}'",
                    category = CommandCategory.OPTIMIZATION_CONFIGURATIONS,
                    description = "Stores current target game, operating mode, and reversible prep flags locally.",
                    recommendationReason = "Allows quick validation and reuse before future matches.",
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC,
                    stringParam = hasSaveConfig.stringArg ?: targetDisplayName
                )
            )
        }

        if (hasLoadConfig != null) {
            actions.add(
                ProposedCommandAction(
                    id = "load_cfg",
                    kind = CommandActionKind.LOAD_GAMING_CONFIG,
                    title = "Validate & Load Saved Config '${hasLoadConfig.stringArg.orEmpty()}'",
                    category = CommandCategory.OPTIMIZATION_CONFIGURATIONS,
                    description = "Checks saved preset compatibility against current RAM, thermal state, and permissions.",
                    recommendationReason = "Prevents outdated presets from applying unsafe settings on thermally stressed hardware.",
                    supportLevel = ActionSupportLevel.SUPPORTED_AUTOMATIC,
                    stringParam = hasLoadConfig.stringArg
                )
            )
        }

        // G. Manual Recommendations from GameProfile & FPS Intelligence / Cleanup
        if (hasMasterBooster) {
            val gameNotes = matchedGame?.let {
                "Recommended Graphics: ${it.recommendedGraphics} • FPS Cap: ${it.recommendedFpsCap} • Shadows: ${it.shadowSetting} • Anti-Aliasing: ${it.antiAliasing}."
            } ?: fpsReport.supportedLimitsPillar.recommendedTargetSummary
            actions.add(
                ProposedCommandAction(
                    id = "manual_game_settings",
                    kind = CommandActionKind.MANUAL_IN_GAME_RECOMMENDATION,
                    title = "Manual In-Game Settings ($targetDisplayName)",
                    category = CommandCategory.GAMING_PREPARATION,
                    description = gameNotes,
                    recommendationReason = "Android apps cannot alter graphics menus inside third-party games; apply these manually inside $targetDisplayName.",
                    supportLevel = ActionSupportLevel.MANUAL_ONLY,
                    willExecuteByDefault = false,
                    manualGuidance = gameNotes
                )
            )
            if (deviceCaps.oemGamingSpace?.isAvailable == true) {
                actions.add(
                    ProposedCommandAction(
                        id = "manual_oem_space",
                        kind = CommandActionKind.MANUAL_OEM_GAME_SPACE,
                        title = "Optional: Open ${deviceCaps.oemGamingSpace.name}",
                        category = CommandCategory.GAMING_PREPARATION,
                        description = deviceCaps.oemGamingSpace.note,
                        recommendationReason = "Manufacturer game suites offer hardware-vendor features unavailable to third-party apps.",
                        supportLevel = ActionSupportLevel.MANUAL_ONLY,
                        willExecuteByDefault = false,
                        manualGuidance = "Tap Launch OEM Gaming Utility in Device Control if you wish to use ${deviceCaps.oemGamingSpace.name}."
                    )
                )
            }
        }

        val relevantPermissionTypes = actions.mapNotNull { it.requiredPermission }.distinct()
        val requiredPermChecks = relevantPermissionTypes.mapNotNull { permType ->
            val desc = permAudit.items.firstOrNull { it.type == permType } ?: return@mapNotNull null
            val actionWhy = actions.firstOrNull { it.requiredPermission == permType }?.permissionExplanation ?: desc.rationale
            CommandPermissionCheck(
                type = permType,
                title = desc.title,
                isGranted = desc.status != PermissionStatus.NOT_GRANTED,
                isRequiredForPlan = true,
                explanation = actionWhy
            )
        }

        val planState = when {
            actions.isEmpty() || actions.all { it.supportLevel == ActionSupportLevel.UNSUPPORTED } ->
                CommandExecutionState.UNSUPPORTED
            actions.all { it.supportLevel == ActionSupportLevel.PERMISSION_DEPENDENT } ->
                CommandExecutionState.WAITING_FOR_PERMISSION
            else ->
                CommandExecutionState.WAITING_FOR_CONFIRMATION
        }

        CommandExecutionPlan(
            commandId = parsed.commandId,
            parsedRequest = parsed,
            targetGame = matchedGame,
            targetGameDisplayName = targetDisplayName,
            isTargetGameInstalled = gameInstalled,
            deviceIqReport = deviceIq,
            fpsReport = fpsReport,
            thermalSnapshot = thermalSnapshot,
            deviceStats = stats,
            networkStats = netStats,
            powerEfficiency = powerEval,
            selectedMode = currentSelectedMode,
            effectiveMode = projectedEffectiveMode,
            requiredCapabilities = requiredCapabilities.distinct(),
            requiredPermissions = requiredPermChecks,
            proposedActions = actions,
            warnings = warnings.distinct(),
            unsupportedExplanations = unsupportedNotes.distinct(),
            state = planState
        )
    }

    suspend fun executePlan(
        context: Context,
        plan: CommandExecutionPlan,
        database: GameBoostDatabase,
        activity: Activity? = null,
        onSuspendZeroXWorkload: () -> Unit = {},
        onStartTrackedSession: ((String, ProfileType, Boolean) -> Boolean)? = null
    ): CommandExecutionReport {
        val appContext = context.applicationContext
        val prepDndAction = plan.proposedActions.firstOrNull {
            it.kind == CommandActionKind.APPLY_DND_FILTER && it.supportLevel == ActionSupportLevel.SUPPORTED_AUTOMATIC
        }
        val prepTimeoutAction = plan.proposedActions.firstOrNull {
            it.kind == CommandActionKind.APPLY_SCREEN_TIMEOUT && it.supportLevel == ActionSupportLevel.SUPPORTED_AUTOMATIC
        }
        val prepBrightnessAction = plan.proposedActions.firstOrNull {
            it.kind == CommandActionKind.APPLY_SCREEN_BRIGHTNESS && it.supportLevel == ActionSupportLevel.SUPPORTED_AUTOMATIC
        }
        val prepBgAction = plan.proposedActions.firstOrNull {
            it.kind == CommandActionKind.PAUSE_NONESSENTIAL_ZEROX_WORK && it.supportLevel == ActionSupportLevel.SUPPORTED_AUTOMATIC
        }
        val prepRotateAction = plan.proposedActions.firstOrNull {
            it.kind == CommandActionKind.APPLY_AUTO_ROTATE_LOCK && it.supportLevel == ActionSupportLevel.SUPPORTED_AUTOMATIC
        }

        // Keep GamePreparationManager.applyPreparation on the caller context so its
        // Main.immediate callback never deadlocks against a caller using runBlocking on Main.
        // DeviceControlEngine.applyCustomPreparationSettings internally hops to Dispatchers.IO.
        val shouldRunGamePrep = prepDndAction != null || prepTimeoutAction != null || prepBrightnessAction != null || prepBgAction != null
        var gamePrepResult: GamePreparationApplyResult? = null
        if (shouldRunGamePrep) {
            val targetConfig = withContext(Dispatchers.IO) {
                val baseConfig = GamePreparationManager.loadConfig(appContext)
                val plannedTimeoutMs = prepTimeoutAction?.intParam?.let { targetMs ->
                    GamePreparationConfig.ALLOWED_TIMEOUTS_MS.minByOrNull { kotlin.math.abs(it - targetMs) }
                        ?: baseConfig.targetTimeoutMs
                } ?: baseConfig.targetTimeoutMs
                baseConfig.copy(
                    enableDnd = prepDndAction != null && (prepDndAction.boolParam ?: true),
                    dndFilter = if (plan.effectiveMode == ZeroXOperatingMode.MAXIMUM_STABILITY) {
                        NotificationManager.INTERRUPTION_FILTER_ALARMS
                    } else {
                        NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    },
                    adjustBrightness = prepBrightnessAction != null,
                    targetBrightnessLevel = prepBrightnessAction?.intParam ?: baseConfig.targetBrightnessLevel,
                    adjustScreenTimeout = prepTimeoutAction != null,
                    targetTimeoutMs = plannedTimeoutMs,
                    reduceZeroXBackgroundWorkload = prepBgAction != null
                )
            }
            gamePrepResult = GamePreparationManager.applyPreparation(
                context = appContext,
                database = database,
                config = targetConfig,
                onSuspendZeroXWorkload = onSuspendZeroXWorkload
            )
        }

        return withContext(Dispatchers.IO) {
        val updatedActions = mutableListOf<ProposedCommandAction>()
        var recommendedNavRoute: String? = null

        val cr = appContext.contentResolver
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val canWrite = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(appContext)
        val canDnd = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || (nm?.isNotificationPolicyAccessGranted == true)

        var rotateAppliedOk = false
        if (prepRotateAction != null && canWrite) {
            val targetRotate = if (prepRotateAction.boolParam == true) 0 else 1
            rotateAppliedOk = DeviceControlEngine.applyAutoRotateWithBaseline(appContext, database, targetRotate)
        }

        for (action in plan.proposedActions) {
            when (action.supportLevel) {
                ActionSupportLevel.UNSUPPORTED -> {
                    updatedActions.add(
                        action.copy(
                            verificationState = ActionVerificationState.UNSUPPORTED,
                            verificationDetail = action.unsupportedReason ?: "Unsupported on this device/OS."
                        )
                    )
                }
                ActionSupportLevel.MANUAL_ONLY -> {
                    updatedActions.add(
                        action.copy(
                            verificationState = ActionVerificationState.MANUAL_REQUIRED,
                            verificationDetail = action.manualGuidance ?: "Manual user action recommended."
                        )
                    )
                }
                ActionSupportLevel.PERMISSION_DEPENDENT -> {
                    updatedActions.add(
                        action.copy(
                            verificationState = ActionVerificationState.SKIPPED,
                            verificationDetail = action.permissionExplanation ?: "Skipped pending Android permission grant."
                        )
                    )
                }
                ActionSupportLevel.SUPPORTED_AUTOMATIC -> {
                    updatedActions.add(
                        executeAndVerifySupportedAction(
                            appContext = appContext,
                            action = action,
                            plan = plan,
                            database = database,
                            activity = activity,
                            cr = cr,
                            nm = nm,
                            canWrite = canWrite,
                            canDnd = canDnd,
                            gamePrepResult = gamePrepResult,
                            rotateAppliedOk = rotateAppliedOk,
                            onStartTrackedSession = onStartTrackedSession,
                            onRouteSuggested = { route ->
                                if (recommendedNavRoute == null || route != "device_iq") {
                                    recommendedNavRoute = route
                                }
                            }
                        )
                    )
                }
            }
        }

        val verifiedCount = updatedActions.count { it.verificationState == ActionVerificationState.VERIFIED }
        val appliedCount = updatedActions.count {
            it.verificationState == ActionVerificationState.VERIFIED || it.verificationState == ActionVerificationState.PARTIAL
        }
        val skippedCount = updatedActions.count { it.verificationState == ActionVerificationState.SKIPPED }
        val manualCount = updatedActions.count { it.verificationState == ActionVerificationState.MANUAL_REQUIRED }
        val unsupportedCount = updatedActions.count { it.verificationState == ActionVerificationState.UNSUPPORTED }
        val failedCount = updatedActions.count { it.verificationState == ActionVerificationState.FAILED }

        val finalState = when {
            failedCount > 0 && appliedCount == 0 -> CommandExecutionState.FAILED
            appliedCount == 0 && unsupportedCount > 0 && skippedCount == 0 -> CommandExecutionState.UNSUPPORTED
            failedCount > 0 || skippedCount > 0 || unsupportedCount > 0 -> CommandExecutionState.PARTIALLY_COMPLETED
            else -> CommandExecutionState.COMPLETED
        }

        val hasRemainingBaseline = try {
            database.deviceControlDao().getSavedSystemState() != null || QuickBoostEngine.hasActiveChanges(appContext)
        } catch (_: Exception) {
            false
        }
        val restorationStatus = when {
            plan.proposedActions.any { it.kind == CommandActionKind.RESTORE_SESSION_SETTINGS } && !hasRemainingBaseline ->
                "Original system settings baseline verified restored and cleared."
            hasRemainingBaseline ->
                "Reversible settings baseline saved in Room (restore anytime via Restore Session Settings)."
            else ->
                "No temporary system overrides active."
        }

        val verificationSummary = "$verifiedCount verified, $skippedCount skipped (permission), $manualCount manual, $unsupportedCount unsupported, $failedCount failed."
        val summaryText = buildString {
            append("${finalState.label} for ${plan.targetGameDisplayName} (${plan.effectiveMode.title}). ")
            append(verificationSummary)
        }

        val report = CommandExecutionReport(
            commandId = plan.commandId,
            inputLanguage = plan.parsedRequest.language,
            rawInput = plan.parsedRequest.rawInput,
            parsedIntent = plan.parsedRequest.primaryIntent,
            targetGameTitle = plan.targetGameDisplayName,
            targetPackageName = plan.targetGame?.packageName,
            selectedMode = plan.selectedMode,
            effectiveMode = plan.effectiveMode,
            executionState = finalState,
            requiredCapabilities = plan.requiredCapabilities,
            requiredPermissions = plan.requiredPermissions,
            proposedActions = updatedActions,
            appliedCount = appliedCount,
            verifiedCount = verifiedCount,
            skippedCount = skippedCount,
            manualOnlyCount = manualCount,
            unsupportedCount = unsupportedCount,
            failedCount = failedCount,
            verificationSummary = verificationSummary,
            restorationStatus = restorationStatus,
            unsupportedExplanations = plan.unsupportedExplanations,
            warnings = plan.warnings,
            summaryText = summaryText,
            recommendedNavigationTarget = recommendedNavRoute
        )

        CommandCenterHistoryStore.recordReport(appContext, report)
        CommandCenterHistoryStore.recordHistory(
            appContext,
            CommandHistoryEntry(
                commandId = plan.commandId,
                rawCommand = plan.parsedRequest.rawInput,
                language = plan.parsedRequest.language,
                primaryIntent = plan.parsedRequest.primaryIntent,
                targetGameTitle = plan.targetGameDisplayName,
                executionState = finalState,
                timestampMs = report.executedAtMs
            )
        )

        report
        }
    }

    private suspend fun executeAndVerifySupportedAction(
        appContext: Context,
        action: ProposedCommandAction,
        plan: CommandExecutionPlan,
        database: GameBoostDatabase,
        activity: Activity?,
        cr: android.content.ContentResolver,
        nm: NotificationManager?,
        canWrite: Boolean,
        canDnd: Boolean,
        gamePrepResult: GamePreparationApplyResult?,
        rotateAppliedOk: Boolean,
        onStartTrackedSession: ((String, ProfileType, Boolean) -> Boolean)?,
        onRouteSuggested: (String) -> Unit
    ): ProposedCommandAction {
        return when (action.kind) {
            CommandActionKind.SET_OPERATING_MODE -> {
                if (action.boolParam != null) {
                    LowEndModeManager.setPreference(
                        appContext,
                        if (action.boolParam) LowEndModePreference.FORCE_ON else LowEndModePreference.FORCE_OFF,
                        capabilityProfile = plan.deviceIqReport?.capabilityProfile,
                        deviceStats = plan.deviceStats
                    )
                }
                val mode = action.targetMode ?: plan.selectedMode
                val evaluated = PowerEfficiencyEngine.setOperatingMode(
                    context = appContext,
                    mode = mode,
                    capabilityProfile = plan.deviceIqReport?.capabilityProfile,
                    stats = plan.deviceStats,
                    thermalSnapshot = plan.thermalSnapshot
                )
                val verified = PowerEfficiencyEngine.state.value.selectedMode == mode
                action.copy(
                    verificationState = if (verified) ActionVerificationState.VERIFIED else ActionVerificationState.FAILED,
                    verificationDetail = if (verified) {
                        "Verified active mode: ${evaluated.selectedMode.title} (effective ${evaluated.effectiveMode.title}, ${evaluated.recommendedPollingIntervalMs / 1000}s cadence)."
                    } else {
                        "Operating mode state did not update cleanly."
                    }
                )
            }

            CommandActionKind.CONFIGURE_POWER_EFFICIENCY -> {
                val enableThermal = action.boolParam ?: true
                val enableBattery = (action.intParam ?: 1) != 0
                PowerEfficiencyEngine.setThermalGuardEnabled(
                    appContext,
                    enableThermal,
                    capabilityProfile = plan.deviceIqReport?.capabilityProfile,
                    stats = plan.deviceStats,
                    thermalSnapshot = plan.thermalSnapshot
                )
                PowerEfficiencyEngine.setBatteryGuardEnabled(
                    appContext,
                    enableBattery,
                    capabilityProfile = plan.deviceIqReport?.capabilityProfile,
                    stats = plan.deviceStats,
                    thermalSnapshot = plan.thermalSnapshot
                )
                val verified = PowerEfficiencyEngine.isThermalGuardEnabled(appContext) == enableThermal &&
                    PowerEfficiencyEngine.isBatteryGuardEnabled(appContext) == enableBattery
                action.copy(
                    verificationState = if (verified) ActionVerificationState.VERIFIED else ActionVerificationState.FAILED,
                    verificationDetail = if (verified) {
                        "Verified guards persisted (Thermal=${if (enableThermal) "ON" else "OFF"}, Battery=${if (enableBattery) "ON" else "OFF"})."
                    } else {
                        "Failed to verify guard persistence."
                    }
                )
            }

            CommandActionKind.EVALUATE_DEVICE_IQ -> {
                val verified = plan.deviceIqReport != null
                if (verified) {
                    onRouteSuggested("device_iq")
                }
                action.copy(
                    verificationState = if (verified) ActionVerificationState.VERIFIED else ActionVerificationState.FAILED,
                    verificationDetail = if (verified) {
                        "Verified Device IQ snapshot (${plan.deviceIqReport!!.tier.displayName}, score ${plan.deviceIqReport.hardwareIqScore}/100)."
                    } else {
                        "Device IQ evaluation returned null."
                    }
                )
            }

            CommandActionKind.EVALUATE_FPS_INTELLIGENCE -> {
                val verified = plan.fpsReport != null
                action.copy(
                    verificationState = if (verified) ActionVerificationState.VERIFIED else ActionVerificationState.FAILED,
                    verificationDetail = if (verified) {
                        "Verified 4-Pillar FPS report (External=${plan.fpsReport!!.measuredPillar.provenance.label}, Stability=${plan.fpsReport.stabilityPillar.risk.label})."
                    } else {
                        "FPS Intelligence evaluation unavailable."
                    }
                )
            }

            CommandActionKind.RUN_NETWORK_CHECK -> {
                val liveNet = NetworkMonitor.getNetworkStats(appContext)
                if (!liveNet.isConnected && NetworkMonitor.pingStabilityOverrideForTesting == null) {
                    action.copy(
                        verificationState = ActionVerificationState.PARTIAL,
                        verificationDetail = "Device appears offline (${liveNet.connectionType}); connect to Wi-Fi or mobile data to run live ping check."
                    )
                } else {
                    val burst = if (!plan.powerEfficiency.deferNetworkProbes) {
                        NetworkMonitor.measurePingStability()
                    } else null
                    val netLabel = if (liveNet.isConnected) liveNet.connectionType else "Test Network"
                    val detail = if (burst != null) {
                        "Verified live $netLabel: Avg ${burst.avgPing} ms, Jitter ${burst.jitter} ms, Loss ${burst.packetLossPercent}% (${burst.rating})."
                    } else {
                        "Verified connectivity ($netLabel; active ping deferred by Efficiency/Battery policy)."
                    }
                    action.copy(
                        verificationState = ActionVerificationState.VERIFIED,
                        verificationDetail = detail
                    )
                }
            }

            CommandActionKind.PAUSE_NONESSENTIAL_ZEROX_WORK -> {
                val prepOk = gamePrepResult?.results?.firstOrNull {
                    it.key == PreparationSettingKey.BACKGROUND_WORKLOAD
                }?.status == PreparationSettingStatus.APPLIED
                val verified = prepOk && GamePreparationManager.isBackgroundWorkloadSuspended.value
                action.copy(
                    verificationState = if (verified) ActionVerificationState.VERIFIED else ActionVerificationState.FAILED,
                    verificationDetail = if (verified) {
                        "Verified GamePreparationManager.isBackgroundWorkloadSuspended = true and transient UI caches released."
                    } else {
                        "Failed to verify workload suspension flag."
                    }
                )
            }

            CommandActionKind.APPLY_DND_FILTER -> {
                val prepEntry = gamePrepResult?.results?.firstOrNull { it.key == PreparationSettingKey.DO_NOT_DISTURB }
                val actualFilter = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && canDnd && nm != null) {
                        nm.currentInterruptionFilter
                    } else -1
                } catch (_: Exception) {
                    -1
                }
                val verified = prepEntry?.status == PreparationSettingStatus.APPLIED &&
                    actualFilter in listOf(
                        NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                        NotificationManager.INTERRUPTION_FILTER_ALARMS
                    )
                action.copy(
                    verificationState = when {
                        verified -> ActionVerificationState.VERIFIED
                        prepEntry?.status == PreparationSettingStatus.PERMISSION_REQUIRED -> ActionVerificationState.SKIPPED
                        else -> ActionVerificationState.FAILED
                    },
                    verificationDetail = if (verified) {
                        "Verified NotificationManager interruption filter = ${GamePreparationManager.formatDndLabel(actualFilter)}."
                    } else {
                        prepEntry?.detail ?: "Unable to verify DND interruption filter."
                    }
                )
            }

            CommandActionKind.APPLY_SCREEN_TIMEOUT -> {
                val prepEntry = gamePrepResult?.results?.firstOrNull { it.key == PreparationSettingKey.SCREEN_TIMEOUT }
                val actualTimeout = try {
                    Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, -1)
                } catch (_: Exception) {
                    -1
                }
                val expectedTimeout = action.intParam?.let { targetMs ->
                    GamePreparationConfig.ALLOWED_TIMEOUTS_MS.minByOrNull { kotlin.math.abs(it - targetMs) }
                } ?: GamePreparationManager.loadConfig(appContext).targetTimeoutMs
                val verified = prepEntry?.status == PreparationSettingStatus.APPLIED && canWrite && actualTimeout == expectedTimeout
                action.copy(
                    verificationState = if (verified) ActionVerificationState.VERIFIED else ActionVerificationState.FAILED,
                    verificationDetail = if (verified) {
                        "Verified SCREEN_OFF_TIMEOUT = ${GamePreparationManager.formatTimeoutLabel(actualTimeout)}."
                    } else {
                        "Readback mismatch (actual=${actualTimeout}ms, expected=${expectedTimeout}ms)."
                    }
                )
            }

            CommandActionKind.APPLY_SCREEN_BRIGHTNESS -> {
                val prepEntry = gamePrepResult?.results?.firstOrNull { it.key == PreparationSettingKey.SCREEN_BRIGHTNESS }
                val actualLevel = try {
                    Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, -1)
                } catch (_: Exception) {
                    -1
                }
                val expected = action.intParam ?: -1
                val verified = prepEntry?.status == PreparationSettingStatus.APPLIED && canWrite && actualLevel == expected
                action.copy(
                    verificationState = if (verified) ActionVerificationState.VERIFIED else ActionVerificationState.FAILED,
                    verificationDetail = if (verified) {
                        "Verified SCREEN_BRIGHTNESS = $actualLevel/255."
                    } else {
                        "Brightness verification mismatch (actual=$actualLevel, expected=$expected)."
                    }
                )
            }

            CommandActionKind.APPLY_AUTO_ROTATE_LOCK -> {
                val expected = if (action.boolParam == true) 0 else 1
                val actual = try {
                    Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, -1)
                } catch (_: Exception) {
                    -1
                }
                val verified = rotateAppliedOk && canWrite && actual == expected
                action.copy(
                    verificationState = if (verified) ActionVerificationState.VERIFIED else ActionVerificationState.FAILED,
                    verificationDetail = if (verified) {
                        "Verified ACCELEROMETER_ROTATION = $actual."
                    } else {
                        "Auto-rotate readback failed (actual=$actual, expected=$expected)."
                    }
                )
            }

            CommandActionKind.APPLY_SUSTAINED_PERFORMANCE -> {
                val applied = if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                    DeviceControlEngine.applySustainedPerformanceMode(activity, true)
                } else {
                    withContext(Dispatchers.Main.immediate) {
                        DeviceControlEngine.applySustainedPerformanceMode(activity, true)
                    }
                }
                val ok = applied && DeviceControlEngine.isSustainedPerformanceModeActive()
                action.copy(
                    verificationState = if (ok) ActionVerificationState.VERIFIED else ActionVerificationState.FAILED,
                    verificationDetail = if (ok) {
                        "Verified window SustainedPerformanceMode active on Activity."
                    } else {
                        "SustainedPerformanceMode could not be activated."
                    }
                )
            }

            CommandActionKind.CONFIGURE_HUD_MODE -> {
                val noHud = action.boolParam ?: true
                OverlayPreferences.update(appContext) { it.copy(noHudModeEnabled = noHud) }
                val verified = OverlayPreferences.config.value.noHudModeEnabled == noHud
                action.copy(
                    verificationState = if (verified) ActionVerificationState.VERIFIED else ActionVerificationState.FAILED,
                    verificationDetail = if (verified) {
                        "Verified OverlayPreferences.noHudModeEnabled = $noHud."
                    } else {
                        "Failed to update HUD preference."
                    }
                )
            }

            CommandActionKind.START_SESSION_TRACKING -> {
                val profileType = PowerEfficiencyEngine.mapOperatingModeToProfileType(plan.selectedMode, plan.effectiveMode)
                val useNoHud = OverlayPreferences.config.value.noHudModeEnabled || !PermissionManager.isOverlayPermissionGranted(appContext)
                val started = onStartTrackedSession?.invoke(plan.targetGameDisplayName, profileType, useNoHud) ?: false
                action.copy(
                    verificationState = if (started) ActionVerificationState.VERIFIED else ActionVerificationState.PARTIAL,
                    verificationDetail = if (started) {
                        "Verified active gaming session started for ${plan.targetGameDisplayName} (${profileType.displayName})."
                    } else {
                        "Prepared session parameters; launch session from Dashboard if not already bound."
                    }
                )
            }

            CommandActionKind.RESTORE_SESSION_SETTINGS -> {
                val restoreResult = SessionRestorationCoordinator.endSessionStandalone(appContext, database)
                val remainingBaseline = try {
                    database.deviceControlDao().getSavedSystemState() != null || QuickBoostEngine.hasActiveChanges(appContext)
                } catch (_: Exception) {
                    false
                }
                val hasIssues = restoreResult.failedRetryable.isNotEmpty() || restoreResult.permissionUnavailable.isNotEmpty() || remainingBaseline
                action.copy(
                    verificationState = if (!hasIssues) ActionVerificationState.VERIFIED else ActionVerificationState.PARTIAL,
                    verificationDetail = if (!hasIssues) {
                        "Verified baseline cleared and restored (${restoreResult.restoredSettings.joinToString().ifBlank { "no modified settings pending" }})."
                    } else {
                        "Partial restoration (missing perms: ${restoreResult.permissionUnavailable}, retryable: ${restoreResult.failedRetryable})."
                    }
                )
            }

            CommandActionKind.OPEN_PHONE_CLEANUP_GUIDE -> {
                onRouteSuggested("phone_cleanup")
                action.copy(
                    verificationState = ActionVerificationState.VERIFIED,
                    verificationDetail = "Ready to open Clean Up Your Phone screen."
                )
            }

            CommandActionKind.OPEN_PERFORMANCE_REPORTS -> {
                onRouteSuggested("reports")
                action.copy(
                    verificationState = ActionVerificationState.VERIFIED,
                    verificationDetail = "Ready to open Performance Reports & Insights."
                )
            }

            CommandActionKind.SAVE_GAMING_CONFIG -> {
                val cfgName = action.stringParam?.takeIf { it.isNotBlank() } ?: plan.targetGameDisplayName
                val newCfg = SavedGamingConfig(
                    id = "cfg_${System.currentTimeMillis()}",
                    name = cfgName,
                    targetGameTitle = plan.targetGameDisplayName,
                    targetPackageName = plan.targetGame?.packageName,
                    operatingMode = plan.selectedMode,
                    enableThermalGuard = PowerEfficiencyEngine.isThermalGuardEnabled(appContext),
                    enableBatteryGuard = PowerEfficiencyEngine.isBatteryGuardEnabled(appContext),
                    enableDnd = plan.proposedActions.any { it.kind == CommandActionKind.APPLY_DND_FILTER },
                    adjustScreenTimeoutSec = plan.parsedRequest.requestedTimeoutSec,
                    adjustBrightness = plan.parsedRequest.requestedBrightness,
                    lockAutoRotate = plan.parsedRequest.requestedAutoRotateLock,
                    preferNoHudMode = OverlayPreferences.config.value.noHudModeEnabled,
                    reduceBackgroundWorkload = true,
                    createdAtMs = System.currentTimeMillis()
                )
                val savedList = CommandCenterHistoryStore.saveConfig(appContext, newCfg)
                val verified = savedList.any { it.id == newCfg.id }
                action.copy(
                    verificationState = if (verified) ActionVerificationState.VERIFIED else ActionVerificationState.FAILED,
                    verificationDetail = if (verified) {
                        "Verified configuration '$cfgName' persisted locally."
                    } else {
                        "Could not verify configuration save."
                    }
                )
            }

            CommandActionKind.LOAD_GAMING_CONFIG -> {
                val queryName = action.stringParam.orEmpty().trim()
                val allConfigs = CommandCenterHistoryStore.loadSavedConfigs(appContext)
                val match = allConfigs.firstOrNull { it.name.equals(queryName, ignoreCase = true) }
                    ?: allConfigs.firstOrNull {
                        queryName.isNotBlank() && it.name.lowercase(Locale.US).contains(queryName.lowercase(Locale.US))
                    }
                if (match == null) {
                    action.copy(
                        verificationState = ActionVerificationState.FAILED,
                        verificationDetail = "No saved configuration matching '$queryName' found (${allConfigs.size} saved)."
                    )
                } else {
                    val validation = CommandCenterHistoryStore.validateSavedConfig(
                        config = match,
                        capabilityProfile = plan.deviceIqReport?.capabilityProfile,
                        thermalSnapshot = plan.thermalSnapshot,
                        lowEndActive = plan.powerEfficiency.lowEndPolicyActive,
                        canWriteSettings = canWrite,
                        canAccessDnd = canDnd
                    )
                    PowerEfficiencyEngine.setThermalGuardEnabled(
                        appContext,
                        match.enableThermalGuard,
                        capabilityProfile = plan.deviceIqReport?.capabilityProfile,
                        stats = plan.deviceStats,
                        thermalSnapshot = plan.thermalSnapshot
                    )
                    PowerEfficiencyEngine.setBatteryGuardEnabled(
                        appContext,
                        match.enableBatteryGuard,
                        capabilityProfile = plan.deviceIqReport?.capabilityProfile,
                        stats = plan.deviceStats,
                        thermalSnapshot = plan.thermalSnapshot
                    )
                    PowerEfficiencyEngine.setOperatingMode(
                        appContext,
                        validation.adjustedMode,
                        capabilityProfile = plan.deviceIqReport?.capabilityProfile,
                        stats = plan.deviceStats,
                        thermalSnapshot = plan.thermalSnapshot
                    )
                    OverlayPreferences.update(appContext) { it.copy(noHudModeEnabled = match.preferNoHudMode) }
                    val appliedParts = buildList {
                        add("mode=${validation.adjustedMode.title}")
                        add("thermal=${if (match.enableThermalGuard) "ON" else "OFF"}")
                        add("battery=${if (match.enableBatteryGuard) "ON" else "OFF"}")
                        add("hud=${if (match.preferNoHudMode) "No-HUD" else "Overlay"}")
                    }
                    action.copy(
                        verificationState = ActionVerificationState.VERIFIED,
                        verificationDetail = "Loaded '${match.name}' (${appliedParts.joinToString(", ")})${if (validation.warnings.isNotEmpty()) "; ${validation.warnings.first()}" else ""}."
                    )
                }
            }

            else -> action.copy(
                verificationState = ActionVerificationState.SKIPPED,
                verificationDetail = "No execution handler needed."
            )
        }
    }

    fun resolveGameProfile(query: String?, knownGames: List<GameProfile>): GameProfile? {
        if (query.isNullOrBlank()) return null
        val q = query.trim().lowercase(Locale.US)
        return knownGames.firstOrNull { it.name.equals(query, ignoreCase = true) }
            ?: knownGames.firstOrNull { it.name.lowercase(Locale.US).contains(q) }
            ?: knownGames.firstOrNull { q.contains(it.name.substringBefore(" ").lowercase(Locale.US)) }
    }

    private object PowerManagerCompat {
        const val MODERATE = 2
    }
}
