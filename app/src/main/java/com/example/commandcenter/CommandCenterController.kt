package com.example.commandcenter

import android.app.Activity
import android.content.Context
import com.example.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates the UI state, background jobs, Power & Efficiency Engine, Three-Language Parser,
 * Master Command Orchestrator, and local history/configuration storage for the Command Center.
 */
class CommandCenterController(
    private val scope: CoroutineScope,
    private val database: GameBoostDatabase
) {
    private val _uiState = MutableStateFlow(CommandCenterUiState())
    val uiState: StateFlow<CommandCenterUiState> = _uiState.asStateFlow()

    private val isInitialized = AtomicBoolean(false)
    private var activeJob: Job? = null

    fun ensureInitialized(
        context: Context,
        knownGames: List<GameProfile> = emptyList(),
        capabilityProfile: DeviceCapabilityProfile? = null,
        stats: DeviceStats? = null
    ) {
        val appContext = context.applicationContext
        if (!isInitialized.compareAndSet(false, true)) {
            refreshPowerEfficiency(appContext, knownGames, capabilityProfile, stats)
            return
        }
        scope.launch(Dispatchers.IO) {
            val history = CommandCenterHistoryStore.loadHistory(appContext)
            val savedConfigs = CommandCenterHistoryStore.loadSavedConfigs(appContext)
            val recentReports = CommandCenterHistoryStore.loadRecentReports(appContext)
            val powerEval = PowerEfficiencyEngine.evaluate(
                context = appContext,
                capabilityProfile = capabilityProfile,
                stats = stats
            )
            val suggestions = CommandCenterHistoryStore.buildSuggestions(
                query = _uiState.value.rawInput,
                history = history,
                knownGames = knownGames,
                thermalSeverity = powerEval.thermalRiskLevel,
                lowEndActive = powerEval.lowEndPolicyActive
            )
            val voiceEnabled = CommandVoiceAnnouncer.isEnabled(appContext)
            _uiState.update { current ->
                current.copy(
                    powerEfficiency = powerEval,
                    history = history,
                    savedConfigs = savedConfigs,
                    recentReports = recentReports,
                    suggestions = suggestions,
                    voiceFeedbackEnabled = voiceEnabled
                )
            }
        }
    }

    fun refreshPowerEfficiency(
        context: Context,
        knownGames: List<GameProfile> = emptyList(),
        capabilityProfile: DeviceCapabilityProfile? = null,
        stats: DeviceStats? = null,
        thermalSnapshot: ThermalSnapshot? = null
    ) {
        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            val eval = PowerEfficiencyEngine.evaluate(
                context = appContext,
                capabilityProfile = capabilityProfile,
                stats = stats,
                thermalSnapshot = thermalSnapshot
            )
            val historySnapshot = _uiState.value.history.ifEmpty {
                CommandCenterHistoryStore.loadHistory(appContext)
            }
            val suggestions = CommandCenterHistoryStore.buildSuggestions(
                query = _uiState.value.rawInput,
                history = historySnapshot,
                knownGames = knownGames,
                thermalSeverity = eval.thermalRiskLevel,
                lowEndActive = eval.lowEndPolicyActive
            )
            _uiState.update { current ->
                current.copy(
                    powerEfficiency = eval,
                    suggestions = suggestions
                )
            }
        }
    }

    fun updateInput(
        context: Context,
        rawInput: String,
        knownGames: List<GameProfile> = emptyList()
    ) {
        val detected = if (rawInput.isBlank()) {
            CommandInputLanguage.ENGLISH_NATURAL
        } else {
            ThreeLanguageCommandParser.detectLanguage(rawInput)
        }
        val currentState = _uiState.value
        val eval = currentState.powerEfficiency
        val suggestions = CommandCenterHistoryStore.buildSuggestions(
            query = rawInput,
            history = currentState.history,
            knownGames = knownGames,
            thermalSeverity = eval?.thermalRiskLevel ?: ProtectionSeverity.SAFE,
            lowEndActive = eval?.lowEndPolicyActive ?: false
        )
        _uiState.update { current ->
            current.copy(
                rawInput = rawInput,
                detectedLanguage = detected,
                suggestions = suggestions,
                statusBanner = if (current.executionState == CommandExecutionState.FAILED) null else current.statusBanner
            )
        }
    }

    fun selectOperatingMode(
        context: Context,
        mode: ZeroXOperatingMode,
        knownGames: List<GameProfile> = emptyList(),
        capabilityProfile: DeviceCapabilityProfile? = null,
        stats: DeviceStats? = null
    ) {
        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            val eval = PowerEfficiencyEngine.setOperatingMode(
                context = appContext,
                mode = mode,
                capabilityProfile = capabilityProfile,
                stats = stats
            )
            val suggestions = CommandCenterHistoryStore.buildSuggestions(
                query = _uiState.value.rawInput,
                history = _uiState.value.history,
                knownGames = knownGames,
                thermalSeverity = eval.thermalRiskLevel,
                lowEndActive = eval.lowEndPolicyActive
            )
            _uiState.update { current ->
                current.copy(
                    powerEfficiency = eval,
                    suggestions = suggestions,
                    statusBanner = "Mode set to ${mode.title} (effective: ${eval.effectiveMode.title}, poll ${eval.recommendedPollingIntervalMs / 1000}s)."
                )
            }
        }
    }

    fun setThermalGuard(
        context: Context,
        enabled: Boolean,
        capabilityProfile: DeviceCapabilityProfile? = null,
        stats: DeviceStats? = null
    ) {
        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            val eval = PowerEfficiencyEngine.setThermalGuardEnabled(
                context = appContext,
                enabled = enabled,
                capabilityProfile = capabilityProfile,
                stats = stats
            )
            _uiState.update { current ->
                current.copy(
                    powerEfficiency = eval,
                    statusBanner = "Thermal-Aware Guard ${if (enabled) "enabled" else "disabled"}."
                )
            }
        }
    }

    fun setBatteryGuard(
        context: Context,
        enabled: Boolean,
        capabilityProfile: DeviceCapabilityProfile? = null,
        stats: DeviceStats? = null
    ) {
        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            val eval = PowerEfficiencyEngine.setBatteryGuardEnabled(
                context = appContext,
                enabled = enabled,
                capabilityProfile = capabilityProfile,
                stats = stats
            )
            _uiState.update { current ->
                current.copy(
                    powerEfficiency = eval,
                    statusBanner = "Battery-Aware Backoff Guard ${if (enabled) "enabled" else "disabled"}."
                )
            }
        }
    }

    fun analyzeCommand(
        context: Context,
        rawOverride: String? = null,
        knownGames: List<GameProfile>,
        benchmarkSessions: List<BenchmarkSessionReport> = emptyList(),
        benchmarkLabResults: List<BenchmarkLabRunResult> = emptyList(),
        activity: Activity? = null,
        validationNote: String? = null
    ) {
        val appContext = context.applicationContext
        val input = (rawOverride ?: _uiState.value.rawInput).trim()
        if (input.isEmpty()) {
            _uiState.update {
                it.copy(
                    executionState = CommandExecutionState.FAILED,
                    statusBanner = "Enter a Java, Python, or English command first."
                )
            }
            return
        }

        val startedAtMs = android.os.SystemClock.elapsedRealtime()
        activeJob?.cancel()
        CommandVoiceAnnouncer.announceRunning(appContext)
        _uiState.update {
            it.copy(
                rawInput = input,
                detectedLanguage = ThreeLanguageCommandParser.detectLanguage(input),
                executionState = CommandExecutionState.ANALYZING,
                activePlan = null,
                statusBanner = "Running the command…",
                runningPhaseText = "Parsing command & verifying safety rules…",
                isBusy = true
            )
        }

        activeJob = scope.launch {
            try {
                val parsed = withContext(Dispatchers.Default) {
                    ThreeLanguageCommandParser.parse(input, knownGames)
                }

                if (parsed.hasSyntaxErrors) {
                    withContext(Dispatchers.IO) {
                        CommandCenterHistoryStore.recordHistory(
                            appContext,
                            CommandHistoryEntry(
                                commandId = parsed.commandId,
                                rawCommand = parsed.rawInput,
                                language = parsed.language,
                                primaryIntent = parsed.primaryIntent,
                                targetGameTitle = parsed.targetGameQuery,
                                executionState = CommandExecutionState.FAILED,
                                timestampMs = parsed.timestampMs
                            )
                        )
                    }
                    val updatedHistory = withContext(Dispatchers.IO) {
                        CommandCenterHistoryStore.loadHistory(appContext)
                    }
                    _uiState.update {
                        it.copy(
                            detectedLanguage = parsed.language,
                            parsedRequest = parsed,
                            activePlan = null,
                            executionState = CommandExecutionState.FAILED,
                            history = updatedHistory,
                            statusBanner = parsed.syntaxErrors.firstOrNull(),
                            runningPhaseText = null,
                            isBusy = false
                        )
                    }
                    CommandVoiceAnnouncer.announceCompleted(appContext, CommandExecutionState.FAILED)
                    return@launch
                }

                if (parsed.isAmbiguous) {
                    _uiState.update {
                        it.copy(
                            detectedLanguage = parsed.language,
                            parsedRequest = parsed,
                            activePlan = null,
                            executionState = CommandExecutionState.READY,
                            statusBanner = parsed.ambiguities.firstOrNull(),
                            runningPhaseText = null,
                            isBusy = false
                        )
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(
                        runningPhaseText = "Running the command… checking Device IQ & permissions…"
                    )
                }
                // Always build an inspected preview plan requiring explicit user confirmation before executing system changes
                val rawPlan = MasterCommandOrchestrator.buildExecutionPlan(
                    context = appContext,
                    parsed = parsed,
                    knownGames = knownGames,
                    benchmarkSessions = benchmarkSessions,
                    benchmarkLabResults = benchmarkLabResults,
                    activity = activity
                )
                val plan = if (!validationNote.isNullOrBlank()) {
                    rawPlan.copy(warnings = (rawPlan.warnings + validationNote).distinct())
                } else {
                    rawPlan
                }
                val elapsedMs = (android.os.SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(1L)
                val baseBanner = when (plan.state) {
                    CommandExecutionState.UNSUPPORTED ->
                        plan.unsupportedExplanations.firstOrNull() ?: "Requested operation is not supported by Android."
                    CommandExecutionState.WAITING_FOR_PERMISSION ->
                        "Required Android permission is not granted yet (${elapsedMs} ms). Review permission rationale below."
                    else ->
                        "Plan ready for ${plan.targetGameDisplayName} (${elapsedMs} ms): ${plan.automaticReadyCount} automatic, ${plan.permissionBlockedCount} permission-needed, ${plan.manualOnlyCount} manual."
                }
                val previewBanner = if (!validationNote.isNullOrBlank()) {
                    "$validationNote $baseBanner"
                } else {
                    baseBanner
                }
                _uiState.update {
                    it.copy(
                        detectedLanguage = parsed.language,
                        parsedRequest = parsed,
                        activePlan = plan,
                        powerEfficiency = plan.powerEfficiency,
                        executionState = plan.state,
                        statusBanner = previewBanner,
                        runningPhaseText = null,
                        isBusy = false
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        executionState = CommandExecutionState.CANCELLED,
                        statusBanner = "Command analysis cancelled.",
                        runningPhaseText = null,
                        isBusy = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        executionState = CommandExecutionState.FAILED,
                        statusBanner = "Command analysis failed: ${e.message ?: "Unexpected error"}",
                        runningPhaseText = null,
                        isBusy = false
                    )
                }
                CommandVoiceAnnouncer.announceCompleted(appContext, CommandExecutionState.FAILED)
            }
        }
    }

    fun confirmAndExecutePlan(
        context: Context,
        activity: Activity? = null,
        onSuspendZeroXWorkload: () -> Unit = {},
        onStartTrackedSession: ((String, ProfileType, Boolean) -> Boolean)? = null,
        onAfterExecution: (suspend (CommandExecutionReport) -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        val plan = _uiState.value.activePlan ?: return
        if (_uiState.value.isBusy) return

        val startedAtMs = android.os.SystemClock.elapsedRealtime()
        activeJob?.cancel()
        CommandVoiceAnnouncer.announceRunning(appContext)
        _uiState.update {
            it.copy(
                executionState = CommandExecutionState.EXECUTING,
                statusBanner = "Running the command…",
                runningPhaseText = "Applying authorized actions & verifying system state…",
                isBusy = true
            )
        }

        activeJob = scope.launch {
            try {
                val report = MasterCommandOrchestrator.executePlan(
                    context = appContext,
                    plan = plan,
                    database = database,
                    activity = activity,
                    onSuspendZeroXWorkload = onSuspendZeroXWorkload,
                    onStartTrackedSession = onStartTrackedSession
                )
                val latestHistory = withContext(Dispatchers.IO) { CommandCenterHistoryStore.loadHistory(appContext) }
                val latestConfigs = withContext(Dispatchers.IO) { CommandCenterHistoryStore.loadSavedConfigs(appContext) }
                val latestReports = withContext(Dispatchers.IO) { CommandCenterHistoryStore.loadRecentReports(appContext) }
                val latestPower = withContext(Dispatchers.IO) { PowerEfficiencyEngine.evaluate(appContext) }

                onAfterExecution?.invoke(report)

                val elapsedMs = (android.os.SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(1L)
                _uiState.update {
                    it.copy(
                        activePlan = null,
                        lastReport = report,
                        powerEfficiency = latestPower,
                        executionState = report.executionState,
                        history = latestHistory,
                        savedConfigs = latestConfigs,
                        recentReports = latestReports,
                        statusBanner = "${report.summaryText} (${elapsedMs} ms)",
                        runningPhaseText = null,
                        isBusy = false
                    )
                }
                CommandVoiceAnnouncer.announceCompleted(appContext, report.executionState)
            } catch (_: CancellationException) {
                withContext(Dispatchers.IO) {
                    CommandCenterHistoryStore.recordHistory(
                        appContext,
                        CommandHistoryEntry(
                            commandId = plan.commandId,
                            rawCommand = plan.parsedRequest.rawInput,
                            language = plan.parsedRequest.language,
                            primaryIntent = plan.parsedRequest.primaryIntent,
                            targetGameTitle = plan.targetGameDisplayName,
                            executionState = CommandExecutionState.CANCELLED,
                            timestampMs = System.currentTimeMillis()
                        )
                    )
                }
                val latestHistory = withContext(Dispatchers.IO) { CommandCenterHistoryStore.loadHistory(appContext) }
                _uiState.update {
                    it.copy(
                        activePlan = null,
                        executionState = CommandExecutionState.CANCELLED,
                        history = latestHistory,
                        statusBanner = "Execution cancelled safely.",
                        runningPhaseText = null,
                        isBusy = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        executionState = CommandExecutionState.FAILED,
                        statusBanner = "Execution failed: ${e.message ?: "Unexpected error"}",
                        runningPhaseText = null,
                        isBusy = false
                    )
                }
                CommandVoiceAnnouncer.announceCompleted(appContext, CommandExecutionState.FAILED)
            }
        }
    }

    fun cancelActivePlanOrExecution(context: Context) {
        val appContext = context.applicationContext
        val currentPlan = _uiState.value.activePlan
        activeJob?.cancel()
        activeJob = null

        _uiState.update {
            it.copy(
                activePlan = null,
                executionState = CommandExecutionState.CANCELLED,
                statusBanner = if (currentPlan != null) {
                    "Plan cancelled before making changes."
                } else {
                    "Cancelled."
                },
                runningPhaseText = null,
                isBusy = false
            )
        }

        if (currentPlan != null) {
            scope.launch(Dispatchers.IO) {
                CommandCenterHistoryStore.recordHistory(
                    appContext,
                    CommandHistoryEntry(
                        commandId = currentPlan.commandId,
                        rawCommand = currentPlan.parsedRequest.rawInput,
                        language = currentPlan.parsedRequest.language,
                        primaryIntent = currentPlan.parsedRequest.primaryIntent,
                        targetGameTitle = currentPlan.targetGameDisplayName,
                        executionState = CommandExecutionState.CANCELLED,
                        timestampMs = System.currentTimeMillis()
                    )
                )
                val updatedHistory = CommandCenterHistoryStore.loadHistory(appContext)
                _uiState.update {
                    it.copy(history = updatedHistory)
                }
            }
        }
    }

    fun restoreSessionSettings(
        context: Context,
        onAfterRestore: suspend () -> Unit = {}
    ) {
        val appContext = context.applicationContext
        if (_uiState.value.isBusy) return
        CommandVoiceAnnouncer.announceRunning(appContext)
        _uiState.update {
            it.copy(
                isBusy = true,
                statusBanner = "Running the command…",
                runningPhaseText = "Restoring original system settings…"
            )
        }

        activeJob = scope.launch {
            try {
                val result = SessionRestorationCoordinator.endSessionStandalone(appContext, database)
                onAfterRestore()
                val msg = when {
                    result.permissionUnavailable.isNotEmpty() ->
                        "Partial restore: grant ${result.permissionUnavailable.joinToString()} and retry."
                    result.failedRetryable.isNotEmpty() ->
                        "Restore retry needed for: ${result.failedRetryable.joinToString()}."
                    result.restoredSettings.isNotEmpty() ->
                        "Verified restored: ${result.restoredSettings.joinToString(", ")}."
                    else ->
                        "No pending baseline settings required restoration."
                }
                val eval = withContext(Dispatchers.IO) { PowerEfficiencyEngine.evaluate(appContext) }
                _uiState.update {
                    it.copy(
                        powerEfficiency = eval,
                        statusBanner = msg,
                        runningPhaseText = null,
                        isBusy = false
                    )
                }
                CommandVoiceAnnouncer.announceCompleted(
                    appContext,
                    if (result.failedRetryable.isNotEmpty() || result.permissionUnavailable.isNotEmpty()) {
                        CommandExecutionState.PARTIALLY_COMPLETED
                    } else {
                        CommandExecutionState.COMPLETED
                    }
                )
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        statusBanner = "Restore error: ${e.message ?: "Unexpected failure"}",
                        runningPhaseText = null,
                        isBusy = false
                    )
                }
                CommandVoiceAnnouncer.announceCompleted(appContext, CommandExecutionState.FAILED)
            }
        }
    }

    fun saveCurrentPlanAsConfig(context: Context, customName: String? = null) {
        val appContext = context.applicationContext
        val plan = _uiState.value.activePlan
        val report = _uiState.value.lastReport
        val powerEval = _uiState.value.powerEfficiency

        val gameTitle = plan?.targetGameDisplayName
            ?: report?.targetGameTitle
            ?: "General Device Session"
        val packageName = plan?.targetGame?.packageName ?: report?.targetPackageName
        val mode = plan?.selectedMode ?: report?.selectedMode ?: powerEval?.selectedMode ?: ZeroXOperatingMode.SMART_ADAPTIVE
        val parsed = plan?.parsedRequest ?: _uiState.value.parsedRequest

        val configName = customName?.trim()?.takeIf { it.isNotBlank() }
            ?: if (gameTitle != "General Device Session") "$gameTitle (${mode.shortCode})" else "ZeroX ${mode.title}"

        val newCfg = SavedGamingConfig(
            id = "cfg_${System.currentTimeMillis()}",
            name = configName,
            targetGameTitle = gameTitle,
            targetPackageName = packageName,
            operatingMode = mode,
            enableThermalGuard = PowerEfficiencyEngine.isThermalGuardEnabled(appContext),
            enableBatteryGuard = PowerEfficiencyEngine.isBatteryGuardEnabled(appContext),
            enableDnd = parsed?.requestedDnd ?: true,
            adjustScreenTimeoutSec = parsed?.requestedTimeoutSec ?: 300,
            adjustBrightness = parsed?.requestedBrightness,
            lockAutoRotate = parsed?.requestedAutoRotateLock,
            preferNoHudMode = parsed?.requestedNoHudMode ?: (powerEval?.lowEndPolicyActive == true),
            reduceBackgroundWorkload = true,
            createdAtMs = System.currentTimeMillis()
        )

        scope.launch(Dispatchers.IO) {
            val updated = CommandCenterHistoryStore.saveConfig(appContext, newCfg)
            _uiState.update {
                it.copy(
                    savedConfigs = updated,
                    statusBanner = "Saved configuration '$configName'."
                )
            }
        }
    }

    fun loadAndPlanSavedConfig(
        context: Context,
        config: SavedGamingConfig,
        knownGames: List<GameProfile>,
        benchmarkSessions: List<BenchmarkSessionReport> = emptyList(),
        benchmarkLabResults: List<BenchmarkLabRunResult> = emptyList(),
        activity: Activity? = null
    ) {
        val appContext = context.applicationContext
        scope.launch {
            val validation = withContext(Dispatchers.IO) {
                val stats = DeviceMonitor.getDeviceStatsCached(appContext, maxAgeMs = 2_000L)
                val thermal = ThermalMonitor.getThermalSnapshot(appContext, preFetchedStats = stats)
                val cap = DeviceCapabilityProbe.getCachedProfile() ?: DeviceCapabilityProbe.probe(appContext, false)
                val eval = PowerEfficiencyEngine.evaluate(appContext, cap, stats, thermal)
                val canWrite = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M ||
                    android.provider.Settings.System.canWrite(appContext)
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                val canDnd = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M ||
                    (nm?.isNotificationPolicyAccessGranted == true)
                CommandCenterHistoryStore.validateSavedConfig(
                    config = config,
                    capabilityProfile = cap,
                    thermalSnapshot = thermal,
                    lowEndActive = eval.lowEndPolicyActive,
                    canWriteSettings = canWrite,
                    canAccessDnd = canDnd
                )
            }
            val validatedConfig = config.copy(operatingMode = validation.adjustedMode)
            val canonicalCommand = validatedConfig.toCanonicalCommand()
            analyzeCommand(
                context = appContext,
                rawOverride = canonicalCommand,
                knownGames = knownGames,
                benchmarkSessions = benchmarkSessions,
                benchmarkLabResults = benchmarkLabResults,
                activity = activity,
                validationNote = validation.warnings.joinToString(" ").takeIf { it.isNotBlank() }
            )
        }
    }

    fun deleteSavedConfig(context: Context, configId: String) {
        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            val updated = CommandCenterHistoryStore.deleteSavedConfig(appContext, configId)
            _uiState.update {
                it.copy(
                    savedConfigs = updated,
                    statusBanner = "Deleted saved configuration."
                )
            }
        }
    }

    fun clearHistory(context: Context) {
        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            CommandCenterHistoryStore.clearHistory(appContext)
            _uiState.update {
                it.copy(
                    history = emptyList(),
                    statusBanner = "Command history cleared."
                )
            }
        }
    }

    fun setVoiceFeedbackEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        CommandVoiceAnnouncer.setEnabled(appContext, enabled)
        _uiState.update {
            it.copy(
                voiceFeedbackEnabled = enabled,
                statusBanner = if (enabled) "Voice command feedback turned on." else "Voice command feedback muted."
            )
        }
        if (enabled) {
            CommandVoiceAnnouncer.speak(appContext, "Voice feedback enabled", flushQueue = true)
        }
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun cancelActiveJobs() {
        activeJob?.cancel()
        activeJob = null
        _uiState.update { it.copy(runningPhaseText = null, isBusy = false) }
    }
}
