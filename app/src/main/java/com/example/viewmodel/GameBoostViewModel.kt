package com.example.viewmodel

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.commandcenter.*
import com.example.data.*
import com.example.service.GamingOverlayService
import com.example.smartgaming.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

data class DiagnosticItem(
    val title: String,
    val description: String,
    val status: DiagnosticStatus
)

enum class DiagnosticStatus {
    GOOD, WARNING, CRITICAL
}

sealed class SessionLaunchPrompt {
    data class MissingOverlayPermission(
        val gameProfile: GameProfile?,
        val gameTitle: String,
        val profileType: ProfileType
    ) : SessionLaunchPrompt()

    data class GameNotInstalled(
        val gameTitle: String,
        val packageName: String,
        val profileType: ProfileType
    ) : SessionLaunchPrompt()

    data class OverlayStartFailed(
        val message: String
    ) : SessionLaunchPrompt()
}

data class PendingRecoveryState(
    val hasUnfinishedBaseline: Boolean = false,
    val appliedProfileName: String = "",
    val isRestoring: Boolean = false,
    val retryHint: String? = null
)

class GameBoostViewModel(application: Application) : AndroidViewModel(application) {

    private val aimRepository = AimIntelligenceRepository(application)

    private val _deviceStats = MutableStateFlow(DeviceStats())
    val deviceStats: StateFlow<DeviceStats> = _deviceStats.asStateFlow()

    private val _networkStats = MutableStateFlow(NetworkStats())
    val networkStats: StateFlow<NetworkStats> = _networkStats.asStateFlow()

    private val gameSpaceRepository = GameSpaceRepository(application)

    val gameProfiles: StateFlow<List<GameProfile>> = gameSpaceRepository.profilesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GameProfilesRepository.getDefaultProfiles())

    private val _installedApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppItem>> = _installedApps.asStateFlow()

    private val _isLoadingApps = MutableStateFlow(false)
    val isLoadingApps: StateFlow<Boolean> = _isLoadingApps.asStateFlow()

    private val _activeMonitoredGame = MutableStateFlow<GameProfile?>(null)
    val activeMonitoredGame: StateFlow<GameProfile?> = _activeMonitoredGame.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _diagnosticResults = MutableStateFlow<List<DiagnosticItem>>(emptyList())
    val diagnosticResults: StateFlow<List<DiagnosticItem>> = _diagnosticResults.asStateFlow()

    private val _bottleneckAnalysis = MutableStateFlow<BottleneckAnalysis?>(null)
    val bottleneckAnalysis: StateFlow<BottleneckAnalysis?> = _bottleneckAnalysis.asStateFlow()

    private val _preGameChecklist = MutableStateFlow(GamingPerformanceAssistant.getPreGameChecklist())
    val preGameChecklist: StateFlow<List<PreGameChecklistItem>> = _preGameChecklist.asStateFlow()

    // Benchmark Session State
    private val _isBenchmarking = MutableStateFlow(false)
    val isBenchmarking: StateFlow<Boolean> = _isBenchmarking.asStateFlow()

    private val _benchmarkSeconds = MutableStateFlow(0)
    val benchmarkSeconds: StateFlow<Int> = _benchmarkSeconds.asStateFlow()

    val benchmarkSessions: StateFlow<List<BenchmarkSessionReport>> = gameSpaceRepository.sessionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Benchmark Lab State
    val benchmarkLabResults: StateFlow<List<BenchmarkLabRunResult>> = gameSpaceRepository.benchmarkLabResultsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isLabRunning = MutableStateFlow(false)
    val isLabRunning: StateFlow<Boolean> = _isLabRunning.asStateFlow()

    private val _labProgress = MutableStateFlow(0f)
    val labProgress: StateFlow<Float> = _labProgress.asStateFlow()

    private val _activeLabWorkload = MutableStateFlow("")
    val activeLabWorkload: StateFlow<String> = _activeLabWorkload.asStateFlow()

    private val _labTelemetryTemp = MutableStateFlow(0f)
    val labTelemetryTemp: StateFlow<Float> = _labTelemetryTemp.asStateFlow()

    private val _labTelemetryThermal = MutableStateFlow("Normal")
    val labTelemetryThermal: StateFlow<String> = _labTelemetryThermal.asStateFlow()

    private var labJob: Job? = null

    // Advanced Device Diagnostics Lab State
    private val _storageData = MutableStateFlow<StorageDiagnosticData?>(null)
    val storageData: StateFlow<StorageDiagnosticData?> = _storageData.asStateFlow()

    private val _isStorageAnalyzing = MutableStateFlow(false)
    val isStorageAnalyzing: StateFlow<Boolean> = _isStorageAnalyzing.asStateFlow()

    private val _storageAnalysisError = MutableStateFlow<String?>(null)
    val storageAnalysisError: StateFlow<String?> = _storageAnalysisError.asStateFlow()

    private val _displayData = MutableStateFlow<DisplayDiagnosticData?>(null)
    val displayData: StateFlow<DisplayDiagnosticData?> = _displayData.asStateFlow()

    private val _batteryData = MutableStateFlow<BatteryDiagnosticData?>(null)
    val batteryData: StateFlow<BatteryDiagnosticData?> = _batteryData.asStateFlow()

    private val _systemData = MutableStateFlow<SystemCompatibilityData?>(null)
    val systemData: StateFlow<SystemCompatibilityData?> = _systemData.asStateFlow()

    private val _diagnosticReport = MutableStateFlow<DeviceDiagnosticReport?>(null)
    val diagnosticReport: StateFlow<DeviceDiagnosticReport?> = _diagnosticReport.asStateFlow()

    private val _edgeResponseState = MutableStateFlow(EdgeResponseState())
    val edgeResponseState: StateFlow<EdgeResponseState> = _edgeResponseState.asStateFlow()

    private val _lastSwipeResult = MutableStateFlow<SwipeMetricResult?>(null)
    val lastSwipeResult: StateFlow<SwipeMetricResult?> = _lastSwipeResult.asStateFlow()

    // Rule-Based Performance Advisor State
    private val _dismissedRuleIds = MutableStateFlow<Set<String>>(emptySet())
    val dismissedRuleIds: StateFlow<Set<String>> = _dismissedRuleIds.asStateFlow()

    val advisorHistory: StateFlow<List<AdvisorRecommendation>> = gameSpaceRepository.advisorRecommendationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _activeRecommendations = MutableStateFlow<List<AdvisorRecommendation>>(emptyList())
    val activeRecommendations: StateFlow<List<AdvisorRecommendation>> = _activeRecommendations.asStateFlow()

    private val _protectionStatus = MutableStateFlow(GamingProtectionStatus())
    val protectionStatus: StateFlow<GamingProtectionStatus> = _protectionStatus.asStateFlow()

    private val _deviceHealthReport = MutableStateFlow<DeviceHealthReport?>(null)
    val deviceHealthReport: StateFlow<DeviceHealthReport?> = _deviceHealthReport.asStateFlow()

    private val _cpuTelemetry = MutableStateFlow(CpuTelemetryEngine.initialSnapshot())
    val cpuTelemetry: StateFlow<CpuTelemetrySnapshot> = _cpuTelemetry.asStateFlow()

    val overlayConfig: StateFlow<OverlayConfig> = OverlayPreferences.config

    private val overlayLifecycleListener = object : GamingOverlayService.Companion.SessionLifecycleListener {
        override fun onOverlayHideHudRequested() {
            pauseBenchmarkPolling()
        }

        override fun onOverlayEndSessionRequested() {
            endSession(getApplication<Application>().applicationContext)
        }
    }

    init {
        OverlayPreferences.load(application)
        viewModelScope.launch {
            gameSpaceRepository.initializeDefaultsIfNeeded()
            gameSpaceRepository.deduplicateAdvisorRecommendations()
            val persistedDismissed = gameSpaceRepository.getAllAdvisorRecommendations()
                .filter { it.isDismissed }
                .map { it.ruleId }
                .toSet()
            if (persistedDismissed.isNotEmpty()) {
                _dismissedRuleIds.update { it + persistedDismissed }
            }
        }
        GamingOverlayService.registerSessionLifecycleListener(overlayLifecycleListener)
    }

    // Aim & Control Intelligence State (Room Persistent)
    val savedProfiles: StateFlow<List<SensitivityProfile>> = aimRepository.savedProfilesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val calibrationHistory: StateFlow<List<RotationCalibrationAttempt>> = aimRepository.calibrationHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trainingHistory: StateFlow<List<AimTrainingSessionStats>> = aimRepository.trainingHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun saveSensitivityProfile(profile: SensitivityProfile) {
        viewModelScope.launch {
            aimRepository.saveProfile(profile)
        }
    }

    fun deleteSensitivityProfile(id: String) {
        viewModelScope.launch {
            aimRepository.deleteProfile(id)
        }
    }

    fun duplicateSensitivityProfile(profile: SensitivityProfile) {
        viewModelScope.launch {
            aimRepository.duplicateProfile(profile)
        }
    }

    fun saveCalibrationAttempt(attempt: RotationCalibrationAttempt) {
        viewModelScope.launch {
            aimRepository.saveCalibrationAttempt(attempt)
        }
    }

    fun saveTrainingSession(stats: AimTrainingSessionStats) {
        viewModelScope.launch {
            aimRepository.saveTrainingSession(stats)
        }
    }

    private var benchmarkJob: Job? = null
    private val isEndingBenchmarkSession = AtomicBoolean(false)
    private val _isBenchmarkPollingPaused = MutableStateFlow(false)
    val isBenchmarkPollingPaused: StateFlow<Boolean> = _isBenchmarkPollingPaused.asStateFlow()
    private val _isRestoringSession = MutableStateFlow(false)
    val isRestoringSession: StateFlow<Boolean> = _isRestoringSession.asStateFlow()
    private val currentSnapshots = BoundedSessionSnapshotBuffer()

    @VisibleForTesting
    internal fun isBenchmarkJobActiveForTesting(): Boolean = benchmarkJob?.isActive == true

    @VisibleForTesting
    internal fun snapshotCountForTesting(): Int = currentSnapshots.size()
    private var activeSessionLabel = ""
    private var activeGameTitle = ""
    private var activePackageName = ""
    private var activeGraphicsSettings = ""
    private var activeAutopilotMode = "Manual"
    private var activeSessionStartTimeMs = 0L
    private var activeSessionStartElapsedMs = 0L
    private var activeFpsSource = ""
    private var activeObservedAvgFps: Float? = null
    private var activeObservedMinFps: Float? = null
    private var activeTestNotes = ""
    private var startBatteryLevel = 100
    private var startThermalStatus = "Normal"

    private var refreshStatsJob: Job? = null
    private var refreshDeviceControlJob: Job? = null
    @Volatile
    private var lastSyncedAdvisorSignature: String = ""
    @Volatile
    private var lastRefreshStatsElapsedMs: Long = 0L
    @Volatile
    private var lastControlRefreshElapsedMs: Long = 0L

    val lowEndModeState: StateFlow<LowEndModeState> = LowEndModeManager.state
    val selfBenchmarkReport: StateFlow<SelfOverheadBenchmarkReport?> = ZeroXSelfBenchmarkEngine.lastReport

    fun setLowEndModePreference(context: Context, preference: LowEndModePreference) {
        val state = LowEndModeManager.setPreference(
            context = context.applicationContext,
            preference = preference,
            capabilityProfile = _deviceCapabilityProfile.value,
            deviceStats = _deviceStats.value
        )
        SmartAimOptimizerEngine.reconcileSensorRegistration()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                ThermalMonitor.getThermalSnapshot(context.applicationContext, preFetchedStats = _deviceStats.value).let { snap ->
                    AdaptivePolicyEngine.evaluate(
                        capabilityProfile = _deviceCapabilityProfile.value,
                        thermalSnapshot = snap,
                        isLowMemory = _deviceStats.value.isLowMemory,
                        availableRamGb = _deviceStats.value.availableMemoryGb.toDouble(),
                        lowEndModeActive = state.isActive
                    )
                    PowerEfficiencyEngine.evaluate(
                        context = context.applicationContext,
                        capabilityProfile = _deviceCapabilityProfile.value,
                        stats = _deviceStats.value,
                        thermalSnapshot = snap
                    )
                }
            } catch (_: Exception) {}
        }
        commandCenterController.refreshPowerEfficiency(
            context = context.applicationContext,
            knownGames = gameProfiles.value,
            capabilityProfile = _deviceCapabilityProfile.value,
            stats = _deviceStats.value
        )
    }

    fun runSelfOverheadBenchmark(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                ZeroXSelfBenchmarkEngine.runSelfBenchmark(
                    context = context.applicationContext,
                    deviceStatsOverride = _deviceStats.value.takeIf { it.totalMemoryGb > 0f }
                )
            } catch (_: Exception) {}
        }
    }

    fun refreshStats(context: Context) {
        if (refreshStatsJob?.isActive == true) {
            ZeroXWorkloadCounters.refreshStatsCoalescedSkips.incrementAndGet()
            return
        }
        refreshStatsJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                refreshStatsInternal(context)
                lastRefreshStatsElapsedMs = SystemClock.elapsedRealtime()
            } catch (_: Exception) {}
        }
    }

    fun refreshStatsIfStale(context: Context, minIntervalMs: Long = 4_000L) {
        val now = SystemClock.elapsedRealtime()
        if (refreshStatsJob?.isActive == true ||
            (lastRefreshStatsElapsedMs > 0L && (now - lastRefreshStatsElapsedMs) < minIntervalMs)
        ) {
            ZeroXWorkloadCounters.refreshStatsCoalescedSkips.incrementAndGet()
            return
        }
        refreshStats(context)
    }

    private suspend fun refreshStatsInternal(context: Context): DeviceStats = withContext(Dispatchers.IO) {
        ZeroXWorkloadCounters.refreshStatsExecutions.incrementAndGet()
        val (stats, netStats) = coroutineScope {
            val statsDeferred = async { DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 1_500L) }
            val netDeferred = async { NetworkMonitor.getNetworkStats(context) }
            statsDeferred.await() to netDeferred.await()
        }
        _deviceStats.update { stats }
        LowEndModeManager.refresh(
            context = context,
            capabilityProfile = _deviceCapabilityProfile.value,
            deviceStats = stats
        )

        val protection = GamingProtectionEngine.evaluate(
            stats = stats,
            sessionSeconds = _benchmarkSeconds.value,
            longSessionThresholdMinutes = overlayConfig.value.longSessionReminderMinutes
        )
        _protectionStatus.update { protection }
        SmartGamingManager.updateSessionTelemetry(
            stats = stats,
            sessionSeconds = _benchmarkSeconds.value,
            longSessionReminderMinutes = overlayConfig.value.longSessionReminderMinutes,
            precomputedProtection = protection
        )

        val mergedNet = run {
            val current = _networkStats.value
            netStats.copy(
                pingMs = current.pingMs,
                secondaryPingMs = current.secondaryPingMs,
                minPingMs = current.minPingMs,
                maxPingMs = current.maxPingMs,
                jitterMs = current.jitterMs,
                dnsResolutionMs = current.dnsResolutionMs,
                packetLossPercent = current.packetLossPercent,
                timeoutCount = current.timeoutCount,
                connectionSuccessRate = current.connectionSuccessRate,
                stabilityRating = if (netStats.isConnected && current.pingMs > 0) current.stabilityRating else netStats.stabilityRating,
                downloadSpeedMbps = current.downloadSpeedMbps,
                uploadSpeedMbps = current.uploadSpeedMbps,
                isDownloadMeasured = current.isDownloadMeasured,
                isUploadMeasured = current.isUploadMeasured,
                linkDownstreamEstMbps = netStats.linkDownstreamEstMbps ?: current.linkDownstreamEstMbps,
                linkUpstreamEstMbps = netStats.linkUpstreamEstMbps ?: current.linkUpstreamEstMbps,
                throughputNote = current.throughputNote
            )
        }
        _networkStats.update { mergedNet }

        val bottleneck = GamingPerformanceAssistant.analyzeBottlenecks(stats, mergedNet)
        _bottleneckAnalysis.update { bottleneck }
        SmartGamingManager.updateNetworkTelemetry(mergedNet)
        SmartGamingManager.refreshUsageAccessStatus(context)

        val (healthReport, cpuSnapshot) = coroutineScope {
            val healthDeferred = async {
                ZeroXSmartIntelligenceEngine.collectAndEvaluate(
                    context = context,
                    existingNetworkStats = mergedNet,
                    sessionSeconds = _benchmarkSeconds.value,
                    longSessionThresholdMinutes = overlayConfig.value.longSessionReminderMinutes,
                    statsOverride = stats,
                    precomputedProtection = protection,
                    reuseExistingNetworkStats = true
                )
            }
            val cpuDeferred = async {
                CpuTelemetryEngine.collectSnapshot(
                    context = context,
                    deviceStats = stats
                )
            }
            healthDeferred.await() to cpuDeferred.await()
        }
        _deviceHealthReport.update { healthReport }
        _cpuTelemetry.update { cpuSnapshot }

        // Routine refresh reads fast display/battery/compatibility telemetry without recursive storage scans.
        refreshDiagnosticsInternal(context, stats, includeStorageScan = false)
        evaluateAdvisorRules(precomputedAllRules = healthReport.evaluatedAdvisorRules)
        stats
    }

    fun evaluateAdvisorRules(precomputedAllRules: List<AdvisorRecommendation>? = null) {
        val dismissed = _dismissedRuleIds.value
        val recs = if (precomputedAllRules != null) {
            if (dismissed.isEmpty()) precomputedAllRules else precomputedAllRules.filter { !dismissed.contains(it.ruleId) }
        } else {
            PerformanceAdvisorEngine.evaluateAllRules(
                stats = _deviceStats.value,
                netStats = _networkStats.value,
                fpsAvailable = false,
                dismissedRuleIds = dismissed
            )
        }
        _activeRecommendations.update { recs }

        if (recs.isNotEmpty()) {
            val signature = recs.joinToString("|") { "${it.ruleId}:${it.severity.name}:${it.measuredFact}" }
            if (signature != lastSyncedAdvisorSignature) {
                lastSyncedAdvisorSignature = signature
                viewModelScope.launch(Dispatchers.IO) {
                    gameSpaceRepository.syncActiveAdvisorRecommendations(recs)
                }
            }
        }
    }

    fun dismissAdvisorRecommendation(ruleId: String) {
        _dismissedRuleIds.update { it + ruleId }
        _activeRecommendations.update { list -> list.filter { it.ruleId != ruleId } }
        viewModelScope.launch {
            gameSpaceRepository.dismissAdvisorRecommendationByRuleId(ruleId)
        }
    }

    fun resetDismissedAdvisorRules() {
        _dismissedRuleIds.update { emptySet() }
        lastSyncedAdvisorSignature = ""
        viewModelScope.launch(Dispatchers.IO) {
            gameSpaceRepository.resetDismissedAdvisorRecommendations()
            evaluateAdvisorRules()
        }
    }

    fun refreshDiagnostics(context: Context, includeStorageScan: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                refreshDiagnosticsInternal(context, _deviceStats.value, includeStorageScan = includeStorageScan)
            } catch (_: Exception) {}
        }
    }

    fun refreshStorageAnalysis(context: Context) {
        if (_isStorageAnalyzing.value) return
        _isStorageAnalyzing.update { true }
        _storageAnalysisError.update { null }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val storage = DeviceDiagnosticsEngine.analyzeStorage(context)
                _storageData.update { storage }
                refreshDiagnosticsInternal(context, _deviceStats.value, includeStorageScan = false)
            } catch (e: Exception) {
                _storageAnalysisError.update { e.message ?: "Unable to scan app storage." }
            } finally {
                _isStorageAnalyzing.update { false }
            }
        }
    }

    private fun refreshDiagnosticsInternal(
        context: Context,
        currentStats: DeviceStats,
        includeStorageScan: Boolean = false
    ) {
        val storage = if (includeStorageScan) {
            val scanned = DeviceDiagnosticsEngine.analyzeStorage(context)
            _storageData.update { scanned }
            scanned
        } else {
            _storageData.value
        }
        val display = DeviceDiagnosticsEngine.analyzeDisplay(context)
        val battery = DeviceDiagnosticsEngine.analyzeBattery(context)
        val system = DeviceDiagnosticsEngine.analyzeSystemCompatibility(context)
        val report = DeviceDiagnosticsEngine.generateDiagnosticReport(
            context = context,
            storage = storage,
            display = display,
            battery = battery,
            system = system,
            deviceStats = currentStats
        )
        _displayData.update { display }
        _batteryData.update { battery }
        _systemData.update { system }
        _diagnosticReport.update { report }
    }

    fun recordSwipeMetric(metric: SwipeMetricResult) {
        _lastSwipeResult.update { metric }
    }

    fun recordEdgeHit(edge: String) {
        _edgeResponseState.update { current ->
            when (edge.lowercase()) {
                "left" -> current.copy(leftEdgeHit = true)
                "right" -> current.copy(rightEdgeHit = true)
                "top" -> current.copy(topEdgeHit = true)
                "bottom" -> current.copy(bottomEdgeHit = true)
                else -> current
            }
        }
    }

    fun resetEdgeTests() {
        _edgeResponseState.update { EdgeResponseState() }
        _lastSwipeResult.update { null }
    }

    fun clearAppCache(context: Context): Long {
        val freed = DeviceDiagnosticsEngine.clearAppCache(context)
        refreshStorageAnalysis(context)
        return freed
    }

    fun runDiagnosticScan(context: Context) {
        viewModelScope.launch {
            _isScanning.update { true }
            _diagnosticResults.update { emptyList() }
            try {
                val (stats, burstResult) = coroutineScope {
                    val statsDeferred = async(Dispatchers.IO) {
                        try {
                            refreshStatsInternal(context)
                        } catch (_: Exception) {
                            DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 1_500L)
                        }
                    }
                    val burstDeferred = async(Dispatchers.IO) {
                        NetworkMonitor.measurePingStability()
                    }
                    statsDeferred.await() to burstDeferred.await()
                }

                _networkStats.update {
                    it.copy(
                        pingMs = burstResult.avgPing,
                        secondaryPingMs = burstResult.secondaryPing,
                        minPingMs = burstResult.minPing,
                        maxPingMs = burstResult.maxPing,
                        jitterMs = burstResult.jitter,
                        dnsResolutionMs = burstResult.dnsTimeMs,
                        packetLossPercent = burstResult.packetLossPercent,
                        timeoutCount = burstResult.timeoutCount,
                        connectionSuccessRate = burstResult.successRate,
                        stabilityRating = burstResult.rating
                    )
                }

                val netStats = _networkStats.value

                val results = mutableListOf<DiagnosticItem>()

                // Real PowerManager Thermal Check
                if (stats.isThermalStatusSupported && stats.powerManagerThermalStatusCode >= 2) {
                    results.add(
                        DiagnosticItem(
                            "Thermal Throttling Active (PowerManager)",
                            "OS reports: ${stats.powerManagerThermalStatus}. Kernel DVFS may lower CPU/GPU clock speeds to manage device thermals.",
                            DiagnosticStatus.CRITICAL
                        )
                    )
                } else if (stats.isThermalStatusSupported && stats.powerManagerThermalStatusCode == 1) {
                    results.add(
                        DiagnosticItem(
                            "Light Thermal Impact (PowerManager)",
                            "OS reports light thermal load. Monitor device heat if playing extended sessions.",
                            DiagnosticStatus.WARNING
                        )
                    )
                } else {
                    results.add(
                        DiagnosticItem(
                            "Thermal Status: ${stats.powerManagerThermalStatus}",
                            "No thermal throttling signaled by Android PowerManager.",
                            DiagnosticStatus.GOOD
                        )
                    )
                }

                // Battery Temperature (Clearly separate from SoC)
                val tempDisplay = if (stats.batteryTemperatureC > 0f) "${stats.batteryTemperatureC}°C" else "N/A"
                val tempDesc = if (stats.batteryTemperatureC > 0f) {
                    "Battery sensor reading (${if (stats.isCharging) "Charging" else "On Battery"}). Note: Battery temperature is distinct from CPU/GPU silicon junction temperatures."
                } else {
                    "Battery temperature sensor unavailable on this hardware."
                }
                results.add(
                    DiagnosticItem(
                        "Battery Temperature: $tempDisplay",
                        tempDesc,
                        if (stats.batteryTemperatureC >= 41.0f) DiagnosticStatus.WARNING else DiagnosticStatus.GOOD
                    )
                )

                // RAM pressure check
                if (stats.memoryUsagePercent > 88 || stats.isLowMemory) {
                    results.add(
                        DiagnosticItem(
                            "High RAM Pressure",
                            "RAM usage is at ${stats.memoryUsagePercent}% (${stats.availableMemoryGb} GB free). Android LMK may trigger stutter during texture streaming if memory exhausts.",
                            DiagnosticStatus.WARNING
                        )
                    )
                } else {
                    results.add(
                        DiagnosticItem(
                            "Available RAM Headroom",
                            "${stats.availableMemoryGb} GB free out of ${stats.totalMemoryGb} GB. Memory headroom is sufficient for gaming assets.",
                            DiagnosticStatus.GOOD
                        )
                    )
                }

                // Storage check
                if (stats.storageUsagePercent > 92) {
                    results.add(
                        DiagnosticItem(
                            "Low Storage Scratch Space",
                            "Storage is ${stats.storageUsagePercent}% full (${stats.availableStorageGb} GB free). Keep at least 3–5 GB for dynamic asset caches.",
                            DiagnosticStatus.WARNING
                        )
                    )
                } else {
                    results.add(
                        DiagnosticItem(
                            "Storage Cache Headroom",
                            "${stats.availableStorageGb} GB free internal storage.",
                            DiagnosticStatus.GOOD
                        )
                    )
                }

                // TCP Latency & Jitter Check
                if (burstResult.avgPing < 0) {
                    results.add(
                        DiagnosticItem(
                            "TCP Latency Test Failed",
                            "TCP connection to 8.8.8.8 timed out or device is offline.",
                            DiagnosticStatus.CRITICAL
                        )
                    )
                } else if (burstResult.jitter > 25 || burstResult.avgPing > 95) {
                    results.add(
                        DiagnosticItem(
                            "Variable TCP Latency (Jitter: ${burstResult.jitter}ms)",
                            "Avg TCP latency: ${burstResult.avgPing}ms. Packet jitter causes multiplayer rubberbanding and desync (does not affect local GPU frame rendering).",
                            DiagnosticStatus.WARNING
                        )
                    )
                } else {
                    results.add(
                        DiagnosticItem(
                            "TCP Latency: ${burstResult.avgPing}ms (Jitter: ${burstResult.jitter}ms)",
                            "Gateway connection stability rated: ${burstResult.rating}.",
                            DiagnosticStatus.GOOD
                        )
                    )
                }

                // Display refresh rate note
                results.add(
                    DiagnosticItem(
                        "Display Refresh Rate: ${stats.displayRefreshRate.toInt()} Hz",
                        "Screen panel refresh rate. Note: Display refresh rate is distinct from actual in-game rendering FPS.",
                        DiagnosticStatus.GOOD
                    )
                )

                _diagnosticResults.update { results }
                _bottleneckAnalysis.update { GamingPerformanceAssistant.analyzeBottlenecks(stats, netStats) }
            } finally {
                _isScanning.update { false }
            }
        }
    }

    private val _isSpeedTesting = MutableStateFlow(false)
    val isSpeedTesting: StateFlow<Boolean> = _isSpeedTesting.asStateFlow()

    private val _speedTestProgress = MutableStateFlow(0f)
    val speedTestProgress: StateFlow<Float> = _speedTestProgress.asStateFlow()

    val networkHistory: StateFlow<List<NetworkHistoryRecord>> = gameSpaceRepository.networkHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NetworkMonitor.getHistory())

    private var speedTestJob: Job? = null

    fun testNetworkPing() {
        viewModelScope.launch {
            val burst = NetworkMonitor.measureAdvancedDiagnostics()
            _networkStats.update {
                it.copy(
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
            }
            SmartGamingManager.updateNetworkTelemetry(_networkStats.value)
            gameSpaceRepository.saveNetworkRecord(
                NetworkHistoryRecord(
                    id = "net_${System.currentTimeMillis()}",
                    timestamp = System.currentTimeMillis(),
                    connectionType = _networkStats.value.connectionType,
                    avgPingMs = burst.avgPing,
                    jitterMs = burst.jitter,
                    packetLossPercent = burst.packetLossPercent,
                    downloadMbps = _networkStats.value.downloadSpeedMbps,
                    uploadMbps = _networkStats.value.uploadSpeedMbps,
                    rating = burst.rating
                )
            )
        }
    }

    fun startSpeedTest(context: Context? = getApplication()) {
        if (_isSpeedTesting.value) return
        speedTestJob?.cancel()
        _isSpeedTesting.update { true }
        _speedTestProgress.update { 0f }

        speedTestJob = viewModelScope.launch {
            val result = NetworkMonitor.runSpeedTest(
                context = context,
                onProgress = { prog -> _speedTestProgress.update { prog } },
                isActive = { _isSpeedTesting.value }
            )
            _isSpeedTesting.update { false }
            if (!result.isCancelled) {
                _networkStats.update {
                    it.copy(
                        downloadSpeedMbps = result.downloadMbps,
                        uploadSpeedMbps = result.uploadMbps,
                        isDownloadMeasured = result.isDownloadMeasured,
                        isUploadMeasured = result.isUploadMeasured,
                        linkDownstreamEstMbps = result.linkDownstreamEstMbps ?: it.linkDownstreamEstMbps,
                        linkUpstreamEstMbps = result.linkUpstreamEstMbps ?: it.linkUpstreamEstMbps,
                        throughputNote = result.note
                    )
                }
            }
        }
    }

    fun cancelSpeedTest() {
        _isSpeedTesting.update { false }
        speedTestJob?.cancel()
        speedTestJob = null
    }

    fun clearNetworkHistory() {
        viewModelScope.launch {
            gameSpaceRepository.clearNetworkHistory()
        }
    }

    fun toggleChecklistItem(id: String) {
        _preGameChecklist.update { list ->
            list.map { if (it.id == id) it.copy(isCompleted = !it.isCompleted) else it }
        }
    }

    fun updateGameProfile(profileId: String, mode: PerformanceMode, fps: Int) {
        viewModelScope.launch {
            val current = gameProfiles.value.find { it.id == profileId }
            if (current != null) {
                val changed = current.performanceMode != mode || current.fpsLock != fps
                val updated = if (changed) {
                    current.copy(
                        performanceMode = mode,
                        fpsLock = fps,
                        previousMode = current.performanceMode,
                        previousFpsLock = current.fpsLock
                    )
                } else {
                    current
                }
                gameSpaceRepository.saveProfile(updated)
            }
        }
    }

    fun updateFullGameProfile(updated: GameProfile) {
        viewModelScope.launch {
            val existing = gameProfiles.value.find { it.id == updated.id }
            val withHistory = if (existing != null && (existing.performanceMode != updated.performanceMode || existing.fpsLock != updated.fpsLock)) {
                updated.copy(
                    previousMode = existing.performanceMode,
                    previousFpsLock = existing.fpsLock
                )
            } else {
                updated
            }
            gameSpaceRepository.saveProfile(withHistory)
        }
    }

    fun restorePreviousGameProfile(profileId: String) {
        viewModelScope.launch {
            val current = gameProfiles.value.find { it.id == profileId } ?: return@launch
            val prevMode = current.previousMode ?: return@launch
            val restored = current.copy(
                performanceMode = prevMode,
                fpsLock = current.previousFpsLock,
                previousMode = current.performanceMode,
                previousFpsLock = current.fpsLock
            )
            gameSpaceRepository.saveProfile(restored)
        }
    }

    fun deleteGameProfilePermanently(profileId: String) {
        viewModelScope.launch {
            gameSpaceRepository.deleteProfile(profileId)
        }
    }

    fun syncInstalledGameStatuses(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val changedProfiles = mutableListOf<GameProfile>()
                for (profile in gameProfiles.value) {
                    val isInst = GameSpaceManager.isPackageInstalled(context, profile.packageName)
                    if (profile.isInstalled != isInst) {
                        changedProfiles.add(profile.copy(isInstalled = isInst))
                    }
                }
                if (changedProfiles.isNotEmpty()) {
                    gameSpaceRepository.saveProfilesBatch(changedProfiles)
                }
            } catch (_: Exception) {}
        }
    }

    @VisibleForTesting
    internal var transientCacheReleaseCount: Int = 0
        private set

    fun releaseTransientUiCaches(includeDiagnosticCaches: Boolean = false) {
        transientCacheReleaseCount += 1
        GameSpaceManager.clearIconCache()
        if (_installedApps.value.isNotEmpty()) {
            _installedApps.update { emptyList() }
        }
        if (includeDiagnosticCaches) {
            _storageData.update { null }
            _storageAnalysisError.update { null }
            _displayData.update { null }
            _batteryData.update { null }
            _systemData.update { null }
            _diagnosticReport.update { null }
            if (_diagnosticResults.value.isNotEmpty()) {
                _diagnosticResults.update { emptyList() }
            }
        }
    }

    fun loadInstalledApps(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            _isLoadingApps.update { true }
            try {
                val apps = GameSpaceManager.getInstalledLaunchableApps(context)
                _installedApps.update { apps }

                // Sync installed status with profiles
                for (profile in gameProfiles.value) {
                    val isInst = GameSpaceManager.isPackageInstalled(context, profile.packageName)
                    if (profile.isInstalled != isInst) {
                        gameSpaceRepository.saveProfile(profile.copy(isInstalled = isInst))
                    }
                }
            } catch (_: Exception) {
            } finally {
                _isLoadingApps.update { false }
            }
        }
    }

    fun addGameToVault(context: Context, appName: String, packageName: String) {
        viewModelScope.launch {
            val trimmedPkg = packageName.trim()
            val trimmedName = appName.trim().ifBlank { trimmedPkg.substringAfterLast('.') }
            if (trimmedPkg.isBlank()) return@launch
            val existing = gameProfiles.value.find { it.packageName == trimmedPkg }
            if (existing != null) {
                val updated = existing.copy(isInLibrary = true, name = trimmedName)
                gameSpaceRepository.saveProfile(updated)
            } else {
                val newProfile = GameProfile(
                    id = "game_${System.currentTimeMillis()}",
                    name = trimmedName,
                    packageName = trimmedPkg,
                    performanceMode = PerformanceMode.BALANCED,
                    fpsLock = 60,
                    isInstalled = GameSpaceManager.isPackageInstalled(context, trimmedPkg),
                    isInLibrary = true,
                    customNotes = "Added to Gaming Space library.",
                    recommendedGraphics = "Smooth / Medium",
                    recommendedFpsCap = "30–60 FPS",
                    shadowSetting = "Disabled",
                    antiAliasing = "Disabled",
                    thermalAdvice = "Monitor device heat during extended sessions.",
                    batteryAdvice = "Keep screen brightness moderate for prolonged sessions.",
                    networkAdvice = "Use stable 5GHz Wi-Fi or strong cellular connection.",
                    deviceLimitations = "Device performance is bounded by thermal headroom and available RAM."
                )
                gameSpaceRepository.saveProfile(newProfile)
            }
        }
    }

    fun removeGameFromVault(profileId: String) {
        viewModelScope.launch {
            val current = gameProfiles.value.find { it.id == profileId }
            if (current != null) {
                val updated = current.copy(isInLibrary = false)
                gameSpaceRepository.saveProfile(updated)
            }
        }
    }

    fun toggleGameFavorite(profileId: String) {
        viewModelScope.launch {
            val current = gameProfiles.value.find { it.id == profileId }
            if (current != null) {
                val updated = current.copy(isFavorite = !current.isFavorite)
                gameSpaceRepository.saveProfile(updated)
            }
        }
    }

    private val _sessionLaunchPrompt = MutableStateFlow<SessionLaunchPrompt?>(null)
    val sessionLaunchPrompt: StateFlow<SessionLaunchPrompt?> = _sessionLaunchPrompt.asStateFlow()

    fun dismissSessionLaunchPrompt() {
        _sessionLaunchPrompt.update { null }
    }

    private val _isNoHudSessionActive = MutableStateFlow(false)
    val isNoHudSessionActive: StateFlow<Boolean> = _isNoHudSessionActive.asStateFlow()

    private val _pendingRecoveryState = MutableStateFlow(PendingRecoveryState())
    val pendingRecoveryState: StateFlow<PendingRecoveryState> = _pendingRecoveryState.asStateFlow()

    private val isRecoveringPendingBaseline = AtomicBoolean(false)

    private val _gamePreparationState = MutableStateFlow(
        GamePreparationUiState(config = GamePreparationManager.loadConfig(application))
    )
    val gamePreparationState: StateFlow<GamePreparationUiState> = _gamePreparationState.asStateFlow()

    private fun hasLiveInProcessSession(): Boolean =
        _isBenchmarking.value ||
            _isNoHudSessionActive.value ||
            SmartGamingManager.autopilotState.value.isSessionActive ||
            GamingOverlayService.isServiceRunning.value ||
            (_gamePreparationState.value.isActive &&
                !SessionLifecycleMarker.isProfileBaselineFromPreviousProcess(getApplication()))

    /**
     * Checks Room [SavedSystemStateEntity] and active Quick Boost overrides on startup / ON_RESUME.
     *
     * Rules:
     * - Active in-process sessions (HUD/benchmark, No-HUD, standalone Autopilot, or running overlay)
     *   are NEVER flagged as abandoned.
     * - Intentional manual profile changes ([BaselineOwner.MANUAL_PROFILE]) and standalone
     *   Quick Boost changes applied in the current process instance do NOT trigger false recovery warnings.
     * - Genuine abandoned gaming sessions (e.g., after process death/recreation where in-memory
     *   state reset while Room persists, or after an interrupted/failed restore retry) DO show the
     *   explicit recovery banner. Never auto-restores silently.
     */
    fun checkPendingRecoveryOnResume(context: Context) {
        val appContext = context.applicationContext
        if (_isRestoringSession.value || isRecoveringPendingBaseline.get()) {
            return
        }
        if (hasLiveInProcessSession()) {
            if (_pendingRecoveryState.value.hasUnfinishedBaseline) {
                _pendingRecoveryState.update { PendingRecoveryState() }
            }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (_isRestoringSession.value || isRecoveringPendingBaseline.get()) {
                return@launch
            }
            if (hasLiveInProcessSession()) {
                _pendingRecoveryState.update { PendingRecoveryState() }
                return@launch
            }
            val saved = try {
                deviceControlDao.getSavedSystemState()
            } catch (_: Exception) {
                null
            }
            val owner = SessionLifecycleMarker.getProfileBaselineOwner(appContext)
            val hasAbandonedProfileBaseline = saved != null && owner != BaselineOwner.MANUAL_PROFILE
            val hasQb = QuickBoostEngine.hasActiveChanges(appContext)
            val hasAbandonedQuickBoost = hasQb && SessionLifecycleMarker.isQuickBoostFromPreviousProcess(appContext)

            if (hasAbandonedProfileBaseline || hasAbandonedQuickBoost) {
                _pendingRecoveryState.update { current ->
                    current.copy(
                        hasUnfinishedBaseline = true,
                        appliedProfileName = if (hasAbandonedProfileBaseline) {
                            saved?.appliedProfileName?.takeIf { it.isNotBlank() } ?: "Previous Session"
                        } else {
                            "Quick Boost"
                        },
                        isRestoring = false
                    )
                }
            } else {
                _pendingRecoveryState.update { PendingRecoveryState() }
            }
        }
    }

    /**
     * Explicit user-triggered restoration from the cold-start recovery banner.
     * Routes exclusively through [SessionRestorationCoordinator], preserves user-modified settings,
     * is idempotent across repeated/concurrent requests, and retains the banner + saved baseline
     * for retry if required permissions are revoked or a system write fails.
     */
    fun restorePendingRecovery(context: Context) {
        val appContext = context.applicationContext
        if (!isRecoveringPendingBaseline.compareAndSet(false, true)) return
        _pendingRecoveryState.update { it.copy(isRestoring = true, retryHint = null) }
        _isRestoringSession.update { true }
        viewModelScope.launch {
            try {
                val restoreResult = SessionRestorationCoordinator.endSessionStandalone(appContext, database)
                val remaining = withContext(Dispatchers.IO) {
                    try {
                        deviceControlDao.getSavedSystemState()
                    } catch (_: Exception) {
                        null
                    }
                }
                val hasQb = withContext(Dispatchers.IO) {
                    QuickBoostEngine.hasActiveChanges(appContext)
                }
                val owner = SessionLifecycleMarker.getProfileBaselineOwner(appContext)
                val hasUnresolvedProfile = remaining != null && owner != BaselineOwner.MANUAL_PROFILE
                val hasUnresolvedQb = hasQb && (
                    SessionLifecycleMarker.isQuickBoostFromPreviousProcess(appContext) ||
                        restoreResult.failedRetryable.isNotEmpty() ||
                        restoreResult.permissionUnavailable.isNotEmpty()
                    )
                refreshDeviceControlData(appContext)
                syncGamePreparationStateFromDisk(appContext)
                if (!hasUnresolvedProfile && !hasUnresolvedQb) {
                    _isNoHudSessionActive.update { false }
                    _activeMonitoredGame.update { null }
                    _pendingRecoveryState.update { PendingRecoveryState() }
                } else {
                    val hint = when {
                        restoreResult.permissionUnavailable.isNotEmpty() && restoreResult.failedRetryable.isNotEmpty() ->
                            "Permissions missing (${restoreResult.permissionUnavailable.joinToString(", ")}) and write declined (${restoreResult.failedRetryable.joinToString(", ")}). Tap Restore to retry."
                        restoreResult.permissionUnavailable.isNotEmpty() ->
                            "Missing permission for ${restoreResult.permissionUnavailable.joinToString(", ")}. Grant access and tap Restore again."
                        restoreResult.failedRetryable.isNotEmpty() ->
                            "System declined restoring ${restoreResult.failedRetryable.joinToString(", ")}. Baseline kept — tap Restore to retry."
                        else ->
                            "Some permissions are missing or a write was declined. Grant access and tap Restore again."
                    }
                    _pendingRecoveryState.update { current ->
                        current.copy(
                            hasUnfinishedBaseline = true,
                            appliedProfileName = remaining?.appliedProfileName?.takeIf { it.isNotBlank() } ?: current.appliedProfileName,
                            isRestoring = false,
                            retryHint = hint
                        )
                    }
                }
            } finally {
                _isRestoringSession.update { false }
                isRecoveringPendingBaseline.set(false)
            }
        }
    }

    /**
     * Optional No-HUD gaming launch mode (Gate 0 Stage 7):
     * - Does NOT require overlay permission or start [GamingOverlayService].
     * - Does NOT start [benchmarkJob] or continuous [DeviceMonitor] polling.
     * - Does NOT enable or trigger automatic DNS/TCP network probes.
     * - Applies only explicitly authorized, reversible profile settings.
     * - Releases transient UI caches BEFORE launching the game.
     *
     * Note on Android lifecycle: No-HUD minimizes ZeroX Boost's active background work,
     * though Android OS controls process retention and memory reclamation.
     */
    fun startGamingSessionNoHud(
        context: Context,
        selectedProfile: GameProfile?,
        selectedGameTitle: String,
        profileType: ProfileType,
        allowWithoutGameLaunch: Boolean = false
    ): Boolean {
        val appContext = context.applicationContext
        val targetTitle = selectedProfile?.name
            ?: selectedGameTitle.ifBlank { "Global Gaming Mode" }
        val targetPackage = selectedProfile?.packageName.orEmpty()

        if (targetPackage.isNotBlank() && !allowWithoutGameLaunch) {
            val isInstalled = GameSpaceManager.isPackageInstalled(context, targetPackage) &&
                context.packageManager.getLaunchIntentForPackage(targetPackage) != null
            if (!isInstalled) {
                _sessionLaunchPrompt.update {
                    SessionLaunchPrompt.GameNotInstalled(
                        gameTitle = targetTitle,
                        packageName = targetPackage,
                        profileType = profileType
                    )
                }
                return false
            }
        }

        _sessionLaunchPrompt.update { null }
        SmartGamingManager.setTargetGame(targetTitle, targetPackage)
        SmartGamingManager.setTargetProfile(profileType)
        _activeMonitoredGame.update { selectedProfile }
        _isNoHudSessionActive.update { true }

        // Ensure no overlay service, overlay polling, benchmark loop, or ViewModel telemetry flag remains active
        benchmarkJob?.cancel()
        benchmarkJob = null
        _isBenchmarking.update { false }
        _isBenchmarkPollingPaused.update { false }
        GamingOverlayService.setViewModelTelemetryActive(false)
        if (GamingOverlayService.isServiceRunning.value) {
            GamingOverlayService.stopOverlay(appContext)
        }

        // Apply only explicitly authorized reversible gaming settings (no continuous monitoring)
        viewModelScope.launch {
            SmartGamingManager.startSmartGamingSession(
                context = appContext,
                profileType = profileType,
                database = database,
                wasAutoDetected = false,
                isNoHudMode = true,
                onPermissionRequired = {}
            )
            refreshDeviceControlData(appContext)
        }

        // Release transient UI caches BEFORE launching the game
        releaseTransientUiCaches()

        if (targetPackage.isNotBlank() && !allowWithoutGameLaunch) {
            val launched = GameSpaceManager.launchGame(context, targetPackage)
            if (launched && selectedProfile != null) {
                viewModelScope.launch {
                    gameSpaceRepository.saveProfile(
                        selectedProfile.copy(lastPlayedTimestamp = System.currentTimeMillis())
                    )
                }
            }
        }
        return true
    }

    /**
     * Unified Dashboard / Gaming Session launcher:
     * 1. Validates selected game (if a specific package is chosen).
     * 2. Audits required Display Over Other Apps permission.
     * 3. Prompts clearly if permission is missing (with option to proceed without overlay).
     * 4. Starts tracked gaming session & SmartGamingManager session.
     * 5. Applies selected GAMEBOOST profile via authorized DeviceControlEngine APIs.
     * 6. Starts GamingOverlayService safely with duplicate protection & theme/opacity preserved.
     * 7. Launches selected game if installed and not already in foreground.
     */
    fun startGamingSessionWithOverlay(
        context: Context,
        selectedProfile: GameProfile?,
        selectedGameTitle: String,
        profileType: ProfileType,
        allowWithoutOverlay: Boolean = false,
        allowWithoutGameLaunch: Boolean = false
    ): Boolean {
        if (overlayConfig.value.noHudModeEnabled) {
            return startGamingSessionNoHud(
                context = context,
                selectedProfile = selectedProfile,
                selectedGameTitle = selectedGameTitle,
                profileType = profileType,
                allowWithoutGameLaunch = allowWithoutGameLaunch
            )
        }
        val targetTitle = selectedProfile?.name
            ?: selectedGameTitle.ifBlank { "Global Gaming Mode" }
        val targetPackage = selectedProfile?.packageName.orEmpty()

        // 1. Validate selected game if user picked a concrete package
        if (targetPackage.isNotBlank() && !allowWithoutGameLaunch) {
            val isInstalled = GameSpaceManager.isPackageInstalled(context, targetPackage) &&
                context.packageManager.getLaunchIntentForPackage(targetPackage) != null
            if (!isInstalled) {
                _sessionLaunchPrompt.update {
                    SessionLaunchPrompt.GameNotInstalled(
                        gameTitle = targetTitle,
                        packageName = targetPackage,
                        profileType = profileType
                    )
                }
                return false
            }
        }

        // 2 & 3. Check required Display Over Other Apps permission
        val hasOverlayPerm = PermissionManager.isOverlayPermissionGranted(context)
        if (!hasOverlayPerm && !allowWithoutOverlay) {
            _sessionLaunchPrompt.update {
                SessionLaunchPrompt.MissingOverlayPermission(
                    gameProfile = selectedProfile,
                    gameTitle = targetTitle,
                    profileType = profileType
                )
            }
            return false
        }

        _sessionLaunchPrompt.update { null }

        // 4. Sync target game/profile and start tracked session
        SmartGamingManager.setTargetGame(targetTitle, targetPackage)
        SmartGamingManager.setTargetProfile(profileType)
        _activeMonitoredGame.update { selectedProfile }

        startBenchmarkSession(
            context = context,
            label = "$targetTitle Session",
            gameTitle = targetTitle,
            packageName = targetPackage,
            graphicsSettings = selectedProfile?.recommendedGraphics ?: profileType.displayName,
            autopilotMode = profileType.displayName,
            fpsSource = "None (FPS Unavailable)",
            testNotes = "Gaming session launched via Command Center (${profileType.displayName})."
        )

        // 5. Apply GAMEBOOST profile via authorized APIs
        viewModelScope.launch {
            SmartGamingManager.startSmartGamingSession(
                context = context,
                profileType = profileType,
                database = database,
                wasAutoDetected = false,
                onPermissionRequired = {}
            )
            refreshDeviceControlData(context)
        }

        // 6 & 7. Start GamingOverlayService safely (if overlay permitted)
        if (hasOverlayPerm) {
            val overlayResult = GamingOverlayService.startOverlay(context, autoStartedBySession = true)
            if (!overlayResult.started) {
                _sessionLaunchPrompt.update {
                    SessionLaunchPrompt.OverlayStartFailed(overlayResult.reason)
                }
            }
        }

        // 8. Launch selected game directly via standard Android launch intent
        if (targetPackage.isNotBlank() && !allowWithoutGameLaunch) {
            val launched = GameSpaceManager.launchGame(context, targetPackage)
            if (launched) {
                releaseTransientUiCaches()
                if (selectedProfile != null) {
                    viewModelScope.launch {
                        gameSpaceRepository.saveProfile(
                            selectedProfile.copy(lastPlayedTimestamp = System.currentTimeMillis())
                        )
                    }
                }
            }
        }

        return true
    }

    fun launchGame(context: Context, profile: GameProfile, autoTrackSession: Boolean): Boolean {
        val isNoHud = overlayConfig.value.noHudModeEnabled
        if (isNoHud || autoTrackSession) {
            releaseTransientUiCaches()
        }
        val success = GameSpaceManager.launchGame(context, profile.packageName)
        if (success) {
            // Sync target game across Autopilot and Smart Aim Optimizer
            SmartGamingManager.setTargetGame(profile.name, profile.packageName)
            SmartAimOptimizerEngine.setSelectedGame(profile.name)

            val mappedProfileType = DeviceControlEngine.mapGamePerformanceModeToProfile(profile.performanceMode)
            SmartGamingManager.setTargetProfile(mappedProfileType)

            if (isNoHud) {
                _isNoHudSessionActive.update { true }
            }

            viewModelScope.launch {
                if (smartAimControlState.value.isMasterEnabled) {
                    val profilesSnapshot = savedProfiles.value.ifEmpty {
                        try { aimRepository.savedProfilesFlow.first() } catch (_: Exception) { emptyList() }
                    }
                    val matchingAimProfile = profilesSnapshot.firstOrNull {
                        it.gameName.equals(profile.name, ignoreCase = true)
                    }
                    if (matchingAimProfile != null) {
                        SmartAimOptimizerEngine.setActiveProfile(matchingAimProfile)
                    }
                }

                val updated = profile.copy(lastPlayedTimestamp = System.currentTimeMillis())
                gameSpaceRepository.saveProfile(updated)

                if (SmartGamingManager.autopilotState.value.isAutopilotEnabled || autoTrackSession) {
                    SmartGamingManager.startSmartGamingSession(
                        context = context,
                        profileType = mappedProfileType,
                        database = database,
                        isNoHudMode = isNoHud
                    ) {}
                    refreshDeviceControlData(context)
                }
            }
            if (autoTrackSession && !isNoHud) {
                if (PermissionManager.isOverlayPermissionGranted(context)) {
                    GamingOverlayService.startOverlay(context, autoStartedBySession = true)
                }
                if (!_isBenchmarking.value) {
                    _activeMonitoredGame.update { profile }
                    startBenchmarkSession(
                        context = context,
                        label = "${profile.name} Session",
                        gameTitle = profile.name,
                        packageName = profile.packageName,
                        graphicsSettings = profile.recommendedGraphics,
                        autopilotMode = if (SmartGamingManager.autopilotState.value.isAutopilotEnabled) mappedProfileType.displayName else "Manual",
                        fpsSource = "None (FPS Unavailable)",
                        testNotes = "Launched directly from Gaming Space. Mode: ${profile.performanceMode.displayName}"
                    )
                }
            }
        }
        return success
    }

    // Benchmark Session Recorder
    fun startBenchmarkSession(
        context: Context,
        label: String,
        gameTitle: String,
        packageName: String = "",
        graphicsSettings: String = "Not Specified",
        autopilotMode: String = if (SmartGamingManager.autopilotState.value.isSessionActive) SmartGamingManager.autopilotState.value.activeProfile.displayName else "Manual",
        fpsSource: String = "None (FPS Unavailable)",
        observedAvgFps: Float? = null,
        observedMinFps: Float? = null,
        testNotes: String = ""
    ) {
        if (_isBenchmarking.value) return
        activeSessionLabel = label.ifBlank { "Gaming Session Benchmark" }
        activeGameTitle = gameTitle.ifBlank { "Mobile Game" }
        activePackageName = packageName
        activeGraphicsSettings = graphicsSettings.ifBlank { "Not Specified" }
        activeAutopilotMode = autopilotMode
        activeSessionStartTimeMs = System.currentTimeMillis()
        activeSessionStartElapsedMs = SystemClock.elapsedRealtime()
        activeFpsSource = normalizeExternalFpsSource(fpsSource)
        activeObservedAvgFps = observedAvgFps
        activeObservedMinFps = observedMinFps
        activeTestNotes = testNotes

        currentSnapshots.clear()
        val fallbackStats = _deviceStats.value
        startBatteryLevel = fallbackStats.batteryLevelPercent
        startThermalStatus = fallbackStats.powerManagerThermalStatus
        _benchmarkSeconds.update { 0 }
        _isBenchmarkPollingPaused.update { false }
        _isBenchmarking.update { true }
        GamingOverlayService.setViewModelTelemetryActive(true)

        benchmarkJob = viewModelScope.launch {
            val initialStats = withContext(Dispatchers.IO) {
                DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 5_000L, includeThermalHeadroom = false)
            }
            startBatteryLevel = initialStats.batteryLevelPercent
            startThermalStatus = initialStats.powerManagerThermalStatus
            val initialNet = _networkStats.value
            currentSnapshots.add(
                TelemetrySnapshot(
                    elapsedSeconds = 0,
                    batteryTempC = initialStats.batteryTemperatureC,
                    thermalStatus = initialStats.powerManagerThermalStatus,
                    availRamGb = initialStats.availableMemoryGb,
                    pingMs = initialNet.pingMs,
                    jitterMs = initialNet.jitterMs,
                    refreshRateHz = initialStats.displayRefreshRate
                )
            )
            while (_isBenchmarking.value) {
                val autopilotSnapshot = SmartGamingManager.autopilotState.value
                val cadenceMs = resolveBenchmarkCadenceMs(
                    profileIntervalMs = autopilotSnapshot.monitoringIntervalMs,
                    isLowBatteryBackoff = autopilotSnapshot.isLowBatteryBackoffActive
                )
                delay(cadenceMs)
                val stats = withContext(Dispatchers.IO) {
                    DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 5_000L, includeThermalHeadroom = false)
                }
                val net = _networkStats.value
                val elapsed = ((SystemClock.elapsedRealtime() - activeSessionStartElapsedMs) / 1000L).toInt().coerceAtLeast(_benchmarkSeconds.value + 1)
                _benchmarkSeconds.update { elapsed }

                val protection = GamingProtectionEngine.evaluate(
                    stats = stats,
                    sessionSeconds = elapsed,
                    longSessionThresholdMinutes = overlayConfig.value.longSessionReminderMinutes
                )
                _protectionStatus.update { protection }
                SmartGamingManager.updateSessionTelemetry(
                    stats = stats,
                    sessionSeconds = elapsed,
                    longSessionReminderMinutes = overlayConfig.value.longSessionReminderMinutes,
                    precomputedProtection = protection
                )

                currentSnapshots.add(
                    TelemetrySnapshot(
                        elapsedSeconds = elapsed,
                        batteryTempC = stats.batteryTemperatureC,
                        thermalStatus = stats.powerManagerThermalStatus,
                        availRamGb = stats.availableMemoryGb,
                        pingMs = net.pingMs,
                        jitterMs = net.jitterMs,
                        refreshRateHz = stats.displayRefreshRate
                    )
                )
            }
        }
    }

    /**
     * Pauses background benchmark telemetry polling while keeping accumulated session snapshots,
     * active session state, Quick Boost overrides, and DeviceControlEngine settings intact.
     */
    fun pauseBenchmarkPolling() {
        if (!_isBenchmarking.value) return
        benchmarkJob?.cancel()
        benchmarkJob = null
        _isBenchmarkPollingPaused.update { true }
        GamingOverlayService.setViewModelTelemetryActive(false)
    }

    /**
     * Resumes periodic benchmark telemetry polling for an active session whose HUD was previously hidden.
     */
    fun resumeBenchmarkPolling(context: Context) {
        if (!_isBenchmarking.value || benchmarkJob?.isActive == true) return
        _isBenchmarkPollingPaused.update { false }
        GamingOverlayService.setViewModelTelemetryActive(true)
        benchmarkJob = viewModelScope.launch {
            while (_isBenchmarking.value) {
                val autopilotSnapshot = SmartGamingManager.autopilotState.value
                val cadenceMs = resolveBenchmarkCadenceMs(
                    profileIntervalMs = autopilotSnapshot.monitoringIntervalMs,
                    isLowBatteryBackoff = autopilotSnapshot.isLowBatteryBackoffActive
                )
                delay(cadenceMs)
                val stats = withContext(Dispatchers.IO) {
                    DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 5_000L, includeThermalHeadroom = false)
                }
                val net = _networkStats.value
                val elapsed = ((SystemClock.elapsedRealtime() - activeSessionStartElapsedMs) / 1000L).toInt()
                    .coerceAtLeast(_benchmarkSeconds.value + 1)
                _benchmarkSeconds.update { elapsed }
                val protection = GamingProtectionEngine.evaluate(
                    stats = stats,
                    sessionSeconds = elapsed,
                    longSessionThresholdMinutes = overlayConfig.value.longSessionReminderMinutes
                )
                _protectionStatus.update { protection }
                SmartGamingManager.updateSessionTelemetry(
                    stats = stats,
                    sessionSeconds = elapsed,
                    longSessionReminderMinutes = overlayConfig.value.longSessionReminderMinutes,
                    precomputedProtection = protection
                )
                currentSnapshots.add(
                    TelemetrySnapshot(
                        elapsedSeconds = elapsed,
                        batteryTempC = stats.batteryTemperatureC,
                        thermalStatus = stats.powerManagerThermalStatus,
                        availRamGb = stats.availableMemoryGb,
                        pingMs = net.pingMs,
                        jitterMs = net.jitterMs,
                        refreshRateHz = stats.displayRefreshRate
                    )
                )
            }
        }
    }

    internal fun resolveBenchmarkCadenceMs(
        profileIntervalMs: Long,
        isLowBatteryBackoff: Boolean
    ): Long {
        val base = profileIntervalMs.coerceIn(15_000L, 60_000L)
        return if (isLowBatteryBackoff) maxOf(base, 60_000L).coerceAtMost(90_000L) else base
    }

    /**
     * Hide HUD: stops the overlay service and pauses benchmark polling without clearing
     * accumulated session data or restoring active gaming / Quick Boost settings.
     */
    fun hideHud(context: Context) {
        pauseBenchmarkPolling()
        GamingOverlayService.stopOverlay(context.applicationContext)
    }

    /**
     * End Session: stops overlay & benchmark polling, saves the final report if a benchmark session
     * is active, and restores Quick Boost + DeviceControlEngine settings through the single owner
     * ([SessionRestorationCoordinator]). Safe to call repeatedly.
     */
    fun endSession(
        context: Context,
        finalObservedAvgFps: Float? = null,
        finalObservedMinFps: Float? = null
    ) {
        if (_isBenchmarking.value) {
            stopBenchmarkSession(context, finalObservedAvgFps, finalObservedMinFps)
            return
        }
        if (!isEndingBenchmarkSession.compareAndSet(false, true)) return
        _isRestoringSession.update { true }
        GamingOverlayService.setViewModelTelemetryActive(false)
        GamingOverlayService.stopOverlay(context.applicationContext)
        viewModelScope.launch {
            try {
                if (SmartGamingManager.autopilotState.value.isSessionActive) {
                    SmartGamingManager.stopSmartGamingSession(context.applicationContext, database)
                } else {
                    SessionRestorationCoordinator.restoreAllSessionSettings(context.applicationContext, database)
                }
                refreshDeviceControlData(context.applicationContext)
                syncGamePreparationStateFromDisk(context.applicationContext)
                _activeMonitoredGame.update { null }
                _isNoHudSessionActive.update { false }
            } finally {
                _isRestoringSession.update { false }
                isEndingBenchmarkSession.set(false)
            }
            checkPendingRecoveryOnResume(context.applicationContext)
        }
    }

    fun stopBenchmarkSession(
        context: Context,
        finalObservedAvgFps: Float? = null,
        finalObservedMinFps: Float? = null
    ) {
        if (!_isBenchmarking.value) return
        if (!isEndingBenchmarkSession.compareAndSet(false, true)) return
        _isBenchmarking.update { false }
        _isBenchmarkPollingPaused.update { false }
        _isRestoringSession.update { true }
        GamingOverlayService.setViewModelTelemetryActive(false)
        benchmarkJob?.cancel()
        benchmarkJob = null
        GamingOverlayService.stopAutoStartedOverlay(context)

        val endTime = System.currentTimeMillis()
        val endNet = _networkStats.value
        val actualElapsedSeconds = when {
            activeSessionStartElapsedMs > 0L ->
                ((SystemClock.elapsedRealtime() - activeSessionStartElapsedMs) / 1000L).toInt()
                    .coerceAtLeast(_benchmarkSeconds.value)
                    .coerceAtLeast(1)
            activeSessionStartTimeMs > 0L ->
                ((endTime - activeSessionStartTimeMs) / 1000L).toInt()
                    .coerceAtLeast(_benchmarkSeconds.value)
                    .coerceAtLeast(1)
            else -> _benchmarkSeconds.value.coerceAtLeast(1)
        }
        _benchmarkSeconds.update { actualElapsedSeconds }

        val capturedLabel = activeSessionLabel
        val capturedTitle = activeGameTitle
        val capturedPackage = activePackageName
        val capturedGraphics = activeGraphicsSettings
        val capturedStartMs = if (activeSessionStartTimeMs > 0L) activeSessionStartTimeMs else endTime
        val capturedAutopilotMode = activeAutopilotMode
        val capturedStartBattery = startBatteryLevel
        val capturedStartThermal = startThermalStatus
        val capturedFpsSource = normalizeExternalFpsSource(activeFpsSource)
        val capturedNotes = activeTestNotes
        val rawObservedAvgFps = finalObservedAvgFps ?: activeObservedAvgFps
        val rawObservedMinFps = finalObservedMinFps ?: activeObservedMinFps
        val validatedUserReportedFps = rawObservedAvgFps?.let { avg ->
            (ManualFpsValidator.validateNumber(avg) as? ManualFpsValidationResult.Valid)?.fps
        }
        val validatedObservedMinFps = rawObservedMinFps?.let { min ->
            (ManualFpsValidator.validateNumber(min) as? ManualFpsValidationResult.Valid)?.fps
        }

        viewModelScope.launch {
            try {
            val endStats = withContext(Dispatchers.IO) {
                DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 5_000L, includeThermalHeadroom = false)
            }
            if (currentSnapshots.isEmpty() || (currentSnapshots.lastElapsedSeconds() ?: -1) < actualElapsedSeconds) {
                currentSnapshots.add(
                    TelemetrySnapshot(
                        elapsedSeconds = actualElapsedSeconds,
                        batteryTempC = endStats.batteryTemperatureC,
                        thermalStatus = endStats.powerManagerThermalStatus,
                        availRamGb = endStats.availableMemoryGb,
                        pingMs = endNet.pingMs,
                        jitterMs = endNet.jitterMs,
                        refreshRateHz = endStats.displayRefreshRate
                    )
                )
            }

            val snapshots = currentSnapshots.exportDownsampled()
            val startTemp = currentSnapshots.startTempC
            val peakTemp = currentSnapshots.peakTempC
            val avgRam = currentSnapshots.avgRamGb()
            val minRam = currentSnapshots.minRamGb ?: avgRam
            val avgPing = currentSnapshots.avgPingMs()
            val avgJitter = currentSnapshots.avgJitterMs()
            val peakStatus = currentSnapshots.peakThermalStatus ?: endStats.powerManagerThermalStatus
            val throttling = peakStatus.contains("Severe") || peakStatus.contains("Critical") || peakStatus.contains("Moderate")

            val finalNotes = buildString {
                if (capturedNotes.isNotBlank()) {
                    append(capturedNotes.trim())
                }
                if (validatedObservedMinFps != null) {
                    if (isNotEmpty()) append(" ")
                    append("User-observed 1% low/min FPS: ${ManualFpsValidator.formatFps(validatedObservedMinFps)} FPS (manual overlay note).")
                }
            }

            val peakTempText = if (peakTemp > 0f) "${peakTemp}°C" else "N/A"
            val conclusion = if (throttling) {
                "PowerManager signaled thermal throttling during this session ($peakStatus). Peak battery temp reached $peakTempText. If frame rate drops were observed, reducing GPU graphic settings and testing off-charger may help."
            } else {
                "Telemetry remained within normal operational ranges throughout. Peak battery temp was $peakTempText ($peakStatus) with ${String.format(java.util.Locale.US, "%.1f", minRam)} GB min free RAM."
            }

            val report = BenchmarkSessionReport(
                id = "session_${endTime}",
                sessionLabel = capturedLabel,
                gameTitle = capturedTitle,
                packageName = capturedPackage,
                graphicsSettings = capturedGraphics,
                startTimeMs = capturedStartMs,
                endTimeMs = endTime,
                autopilotMode = capturedAutopilotMode,
                durationSeconds = actualElapsedSeconds,
                startTempC = startTemp,
                peakTempC = peakTemp,
                startBatteryLevel = capturedStartBattery,
                endBatteryLevel = endStats.batteryLevelPercent,
                startThermalStatus = capturedStartThermal,
                peakThermalStatus = peakStatus,
                avgAvailRamGb = String.format(java.util.Locale.US, "%.1f", avgRam).toFloat(),
                minAvailRamGb = String.format(java.util.Locale.US, "%.1f", minRam).toFloat(),
                avgPingMs = avgPing,
                avgJitterMs = avgJitter,
                displayRefreshRateHz = endStats.displayRefreshRate,
                fpsMeasurementSource = capturedFpsSource,
                measuredAvgFps = null, // External game FPS is never auto-measured or populated from manual input
                measuredMinFps = null,
                measuredFrameTimeMs = null,
                userReportedFps = validatedUserReportedFps,
                throttlingObserved = throttling,
                testNotes = finalNotes,
                conclusion = conclusion,
                snapshots = snapshots
            )

            gameSpaceRepository.saveSessionReport(report)
            if (SmartGamingManager.autopilotState.value.isSessionActive) {
                SmartGamingManager.stopSmartGamingSession(context.applicationContext, database)
            } else {
                SessionRestorationCoordinator.restoreAllSessionSettings(context.applicationContext, database)
            }
            refreshDeviceControlData(context.applicationContext)
            syncGamePreparationStateFromDisk(context.applicationContext)
            SmartAimOptimizerEngine.recordSessionFeedback(
                game = capturedTitle,
                mode = smartAimControlState.value.activeMode,
                ratingNote = "Duration ${actualElapsedSeconds}s, Peak temp $peakTempText."
            )
            // Clear remaining session state only after restoration has been handled
            _activeMonitoredGame.update { null }
            _isNoHudSessionActive.update { false }
            currentSnapshots.clear()
            activeSessionStartTimeMs = 0L
            activeSessionStartElapsedMs = 0L
            } finally {
                _isRestoringSession.update { false }
                isEndingBenchmarkSession.set(false)
            }
        }
    }

    fun updateSessionUserReportedFps(
        sessionId: String,
        userReportedFps: Float?,
        onResult: ((Boolean) -> Unit)? = null
    ) {
        if (sessionId.isBlank()) {
            onResult?.invoke(false)
            return
        }
        if (userReportedFps != null &&
            ManualFpsValidator.validateNumber(userReportedFps) !is ManualFpsValidationResult.Valid
        ) {
            onResult?.invoke(false)
            return
        }
        viewModelScope.launch {
            val saved = gameSpaceRepository.updateSessionUserReportedFps(sessionId, userReportedFps)
            onResult?.invoke(saved)
        }
    }

    fun runBenchmarkLabWorkload(context: Context, workloadType: WorkloadType) {
        if (_isLabRunning.value) return
        _isLabRunning.update { true }
        _labProgress.update { 0f }
        _activeLabWorkload.update { workloadType.displayName }

        val initialStats = DeviceMonitor.getDeviceStats(context)
        _labTelemetryTemp.update { initialStats.batteryTemperatureC }
        _labTelemetryThermal.update { initialStats.powerManagerThermalStatus }

        labJob = viewModelScope.launch {
            val result = when (workloadType) {
                WorkloadType.CPU_MATH -> BenchmarkLabEngine.runCpuBenchmark(
                    context = context,
                    onProgress = { prog -> _labProgress.update { prog } },
                    onTelemetryUpdate = { temp, status ->
                        _labTelemetryTemp.update { temp }
                        _labTelemetryThermal.update { status }
                    }
                )
                WorkloadType.MEMORY_BANDWIDTH -> BenchmarkLabEngine.runMemoryBenchmark(
                    context = context,
                    onProgress = { prog -> _labProgress.update { prog } },
                    onTelemetryUpdate = { temp, status ->
                        _labTelemetryTemp.update { temp }
                        _labTelemetryThermal.update { status }
                    }
                )
                WorkloadType.GRAPHICS_CANVAS -> BenchmarkLabEngine.runGraphicsCanvasBenchmark(
                    context = context,
                    onProgress = { prog -> _labProgress.update { prog } },
                    onTelemetryUpdate = { temp, status ->
                        _labTelemetryTemp.update { temp }
                        _labTelemetryThermal.update { status }
                    }
                )
            }

            gameSpaceRepository.saveBenchmarkLabResult(result)
            _isLabRunning.update { false }
        }
    }

    fun cancelBenchmarkLab() {
        labJob?.cancel()
        labJob = null
        _isLabRunning.update { false }
    }

    fun clearBenchmarkLabHistory() {
        viewModelScope.launch {
            gameSpaceRepository.clearBenchmarkLabResults()
        }
    }

    // ==========================================
    // ADVANCED DEVICE CONTROL ENGINE STATE
    // ==========================================
    private val database = GameBoostDatabase.getDatabase(application)
    private val deviceControlDao = database.deviceControlDao()

    private val _deviceCapabilities = MutableStateFlow(DeviceCapabilities())
    val deviceCapabilities: StateFlow<DeviceCapabilities> = _deviceCapabilities.asStateFlow()

    private val _deviceCapabilityProfile = MutableStateFlow<DeviceCapabilityProfile?>(null)
    val deviceCapabilityProfile: StateFlow<DeviceCapabilityProfile?> = _deviceCapabilityProfile.asStateFlow()

    private val _deviceIqReport = MutableStateFlow<DeviceIqReport?>(null)
    val deviceIqReport: StateFlow<DeviceIqReport?> = _deviceIqReport.asStateFlow()

    private val _isDeviceIqRefreshing = MutableStateFlow(false)
    val isDeviceIqRefreshing: StateFlow<Boolean> = _isDeviceIqRefreshing.asStateFlow()

    private val _currentControlState = MutableStateFlow(SystemControlState())
    val currentControlState: StateFlow<SystemControlState> = _currentControlState.asStateFlow()

    val savedSystemState: StateFlow<SavedSystemStateEntity?> = deviceControlDao.getSavedSystemStateFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _profileApplyMessage = MutableStateFlow<String?>(null)
    val profileApplyMessage: StateFlow<String?> = _profileApplyMessage.asStateFlow()

    fun probeDeviceCapabilities(context: Context, force: Boolean = false) {
        if (hasLiveInProcessSession()) return
        viewModelScope.launch(Dispatchers.IO) {
            val profile = DeviceCapabilityProbe.probe(context, force)
            _deviceCapabilityProfile.update { profile }
            val evaluated = ZeroXDeviceIqEngine.evaluate(
                profile = profile,
                stats = _deviceStats.value,
                cpuSnapshot = _cpuTelemetry.value
            )
            _deviceIqReport.update { evaluated }
        }
    }

    fun ensureDeviceIqLoaded(context: Context) {
        if (_deviceIqReport.value == null && !_isDeviceIqRefreshing.value) {
            refreshDeviceIq(context, forceHardwareRefresh = false)
        }
    }

    private fun normalizeExternalFpsSource(rawSource: String): String {
        val trimmed = rawSource.trim()
        if (trimmed.isEmpty()) return "None (FPS Unavailable)"
        return if (trimmed.contains("powermanager", ignoreCase = true)) {
            "None (FPS Unavailable)"
        } else {
            trimmed
        }
    }

    fun refreshDeviceIq(context: Context, forceHardwareRefresh: Boolean = false) {
        if (hasLiveInProcessSession() && _deviceIqReport.value != null && !forceHardwareRefresh) return
        viewModelScope.launch(Dispatchers.IO) {
            _isDeviceIqRefreshing.update { true }
            try {
                val report = ZeroXDeviceIqEngine.collectAndEvaluate(
                    context = context,
                    forceHardwareRefresh = forceHardwareRefresh
                )
                _deviceCapabilityProfile.update { report.capabilityProfile }
                _deviceIqReport.update { report }
            } finally {
                _isDeviceIqRefreshing.update { false }
            }
        }
    }

    fun refreshDeviceControlData(context: Context, force: Boolean = true) {
        val now = SystemClock.elapsedRealtime()
        if (!force && (refreshDeviceControlJob?.isActive == true ||
                (lastControlRefreshElapsedMs > 0L && (now - lastControlRefreshElapsedMs) < 3_000L))
        ) {
            return
        }
        if (force && refreshDeviceControlJob?.isActive == true) {
            return
        }
        refreshDeviceControlJob = viewModelScope.launch(Dispatchers.IO) {
            val caps = DeviceControlEngine.detectCapabilities(context)
            val state = DeviceControlEngine.getCurrentControlState(context)
            _deviceCapabilities.update { caps }
            _currentControlState.update { state }
            val existingProfile = _deviceCapabilityProfile.value
            val profile = existingProfile ?: DeviceCapabilityProbe.probe(context, false).also { probed ->
                _deviceCapabilityProfile.update { probed }
            }
            LowEndModeManager.refresh(
                context = context,
                capabilityProfile = profile,
                deviceStats = _deviceStats.value
            )
            if (_deviceIqReport.value == null) {
                val evaluated = ZeroXDeviceIqEngine.evaluate(
                    profile = profile,
                    stats = _deviceStats.value,
                    cpuSnapshot = _cpuTelemetry.value
                )
                _deviceIqReport.update { evaluated }
            }
            lastControlRefreshElapsedMs = SystemClock.elapsedRealtime()
        }
    }

    fun applyOptimizationProfile(
        context: Context,
        profileType: ProfileType,
        onPermissionRequired: (String) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val success = DeviceControlEngine.applyProfile(
                context = context,
                profileType = profileType,
                database = database,
                onPermissionRequired = onPermissionRequired
            )
            if (!hasLiveInProcessSession()) {
                SessionLifecycleMarker.recordProfileBaselineOwner(context, BaselineOwner.MANUAL_PROFILE)
                _pendingRecoveryState.update { PendingRecoveryState() }
            }
            refreshDeviceControlData(context)
            if (success) {
                _profileApplyMessage.update { "Applied ${profileType.displayName}." }
            } else {
                _profileApplyMessage.update { "Profile partially applied. Grant the requested permissions for full changes." }
            }
        }
    }

    fun restoreOriginalSystemSettings(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = SessionRestorationCoordinator.restoreAllSessionSettings(context, database)
            val success = result.restoredAny || result.clearedBaseline
            refreshDeviceControlData(context)
            syncGamePreparationStateFromDisk(context.applicationContext)
            if (success) {
                _profileApplyMessage.update { "Restored original system settings." }
            } else {
                _profileApplyMessage.update { "No saved original settings found to restore." }
            }
        }
    }

    fun updateBrightness(context: Context, mode: Int, level: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            DeviceControlEngine.applyManualBrightnessAdjustment(context, database, mode, level)
            refreshDeviceControlData(context)
        }
    }

    fun updateScreenTimeout(context: Context, timeoutMs: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            DeviceControlEngine.setScreenTimeout(context, timeoutMs)
            refreshDeviceControlData(context)
        }
    }

    fun updateAutoRotate(context: Context, rotate: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            DeviceControlEngine.setAutoRotate(context, rotate)
            refreshDeviceControlData(context)
        }
    }

    fun updateDndFilter(context: Context, filter: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            DeviceControlEngine.setDndFilter(context, filter)
            refreshDeviceControlData(context)
        }
    }

    fun launchOemGamingSpace(context: Context): Boolean {
        val caps = _deviceCapabilities.value
        val info = caps.oemGamingSpace ?: return false
        return DeviceControlEngine.launchOemGamingSpace(context, info)
    }

    fun clearProfileApplyMessage() {
        _profileApplyMessage.update { null }
    }

    // ==========================================
    // SMART AIM & ROTATION OPTIMIZER STATE
    // ==========================================
    val smartAimControlState: StateFlow<SmartAimControlState> = SmartAimOptimizerEngine.controlState
    val gyroscopeState: StateFlow<GyroscopeTelemetry> = SmartAimOptimizerEngine.gyroscopeState

    private val _aimDeviceSpecs = MutableStateFlow<AimDeviceSpecs?>(null)
    val aimDeviceSpecs: StateFlow<AimDeviceSpecs?> = _aimDeviceSpecs.asStateFlow()

    fun initSmartAimEngine(context: Context) {
        try {
            SmartAimOptimizerEngine.initSensors(context)
            _aimDeviceSpecs.value = SmartAimOptimizerEngine.detectAimDeviceSpecs(context)
        } catch (_: Exception) {}
    }

    fun stopSmartAimSensors() {
        try {
            SmartAimOptimizerEngine.stopSensors()
        } catch (_: Exception) {}
    }

    fun setSmartAimMasterEnabled(enabled: Boolean) {
        SmartAimOptimizerEngine.setMasterEnabled(enabled)
    }

    fun setSmartAimMode(mode: AimOptimizationMode) {
        SmartAimOptimizerEngine.setOptimizationMode(mode)
    }

    fun setSmartAimGame(game: String) {
        SmartAimOptimizerEngine.setSelectedGame(game)
    }

    fun applyAimPreset(game: String, mode: AimOptimizationMode, dpiTier: Int = 400) {
        val preset = SmartAimOptimizerEngine.generatePresetProfile(game, mode, dpiTier)
        SmartAimOptimizerEngine.setActiveProfile(preset)
        viewModelScope.launch {
            aimRepository.saveProfile(preset)
        }
    }

    fun startGyroCalibration() {
        SmartAimOptimizerEngine.startGyroCalibration()
    }

    fun clearAimNotification() {
        SmartAimOptimizerEngine.clearNotification()
    }

    fun selectSensitivityProfile(profile: SensitivityProfile) {
        SmartAimOptimizerEngine.setActiveProfile(profile)
    }

    fun exportSensitivityProfilesJson(): String {
        return SmartAimOptimizerEngine.exportProfilesJson(savedProfiles.value)
    }

    fun importSensitivityProfilesJson(raw: String): Int {
        val parsed = SmartAimOptimizerEngine.importProfilesJson(raw)
        if (parsed.isEmpty()) return 0
        viewModelScope.launch {
            parsed.forEach { aimRepository.saveProfile(it) }
        }
        SmartAimOptimizerEngine.setActiveProfile(parsed.first())
        return parsed.size
    }

    // ==========================================
    // GAMING AUTOPILOT ENGINE INTEGRATION
    // ==========================================
    val autopilotState: StateFlow<AutopilotState> = SmartGamingManager.autopilotState
    val backgroundApps: StateFlow<List<BackgroundAppItem>> = SmartGamingManager.backgroundApps

    fun setAutopilotMasterEnabled(enabled: Boolean) {
        SmartGamingManager.setAutopilotMasterEnabled(enabled)
    }

    private var autopilotProfileSwitchJob: Job? = null

    fun setAutopilotProfile(profile: ProfileType) {
        SmartGamingManager.setTargetProfile(profile)
        autopilotProfileSwitchJob?.cancel()
        if (SmartGamingManager.autopilotState.value.isSessionActive ||
            GamingOverlayService.isServiceRunning.value
        ) {
            val ctx = getApplication<Application>()
            autopilotProfileSwitchJob = viewModelScope.launch {
                SmartGamingManager.switchActiveProfile(ctx, profile, database)
                refreshDeviceControlData(ctx)
            }
        }
        val targetPkg = SmartGamingManager.autopilotState.value.targetGamePackage
        if (targetPkg.isNotBlank()) {
            val matchingGame = gameProfiles.value.firstOrNull { it.packageName == targetPkg }
            if (matchingGame != null && DeviceControlEngine.mapGamePerformanceModeToProfile(matchingGame.performanceMode) != profile) {
                val mappedPerfMode = DeviceControlEngine.mapProfileToGamePerformanceMode(profile)
                viewModelScope.launch {
                    gameSpaceRepository.saveProfile(
                        matchingGame.copy(
                            performanceMode = mappedPerfMode,
                            previousMode = matchingGame.performanceMode,
                            previousFpsLock = matchingGame.fpsLock
                        )
                    )
                }
            }
        }
    }

    fun selectAutopilotGame(profile: GameProfile) {
        SmartGamingManager.setTargetGame(profile.name, profile.packageName)
        SmartGamingManager.setTargetProfile(
            DeviceControlEngine.mapGamePerformanceModeToProfile(profile.performanceMode)
        )
    }

    fun setAutopilotGame(title: String, packageName: String) {
        SmartGamingManager.setTargetGame(title, packageName)
        val matchingGame = gameProfiles.value.firstOrNull { it.packageName == packageName }
        if (matchingGame != null) {
            SmartGamingManager.setTargetProfile(
                DeviceControlEngine.mapGamePerformanceModeToProfile(matchingGame.performanceMode)
            )
        }
    }

    fun startAutopilotSession(context: Context, profile: ProfileType, onPermissionRequired: (String) -> Unit = {}) {
        viewModelScope.launch {
            SmartGamingManager.startSmartGamingSession(context, profile, database, wasAutoDetected = false, onPermissionRequired = onPermissionRequired)
            refreshDeviceControlData(context)
            if (PermissionManager.isOverlayPermissionGranted(context)) {
                GamingOverlayService.startOverlay(context, autoStartedBySession = true)
            }
        }
    }

    fun stopAutopilotSession(context: Context) {
        GamingOverlayService.stopAutoStartedOverlay(context)
        viewModelScope.launch {
            SmartGamingManager.stopSmartGamingSession(context, database)
            refreshDeviceControlData(context)
            syncGamePreparationStateFromDisk(context.applicationContext)
        }
    }

    suspend fun evaluateForegroundGameDetection(context: Context) {
        SmartGamingManager.evaluateForegroundDetection(
            context = context,
            knownProfiles = gameProfiles.value,
            database = database,
            selfPackage = context.packageName
        )
        refreshDeviceControlData(context)
    }

    fun refreshUsageAccessStatus(context: Context) {
        SmartGamingManager.refreshUsageAccessStatus(context)
    }

    fun refreshBackgroundApps(context: Context) {
        SmartGamingManager.refreshBackgroundProcesses(context)
    }

    fun openAppDetailsSettings(context: Context, packageName: String) {
        SmartGamingManager.openAppDetailsSettings(context, packageName)
    }

    fun updateOverlayConfig(context: Context, transform: (OverlayConfig) -> OverlayConfig) {
        OverlayPreferences.update(context, transform)
    }

    // =========================================================================
    // ZeroX Game Preparation — One-Tap Gaming Setup (Native Android, No AI)
    // =========================================================================

    fun refreshGamePreparationSnapshot(context: Context) {
        val appContext = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            val config = GamePreparationManager.loadConfig(appContext)
            val snapshot = GamePreparationManager.captureDeviceSnapshot(appContext)
            val savedBaseline = try {
                deviceControlDao.getSavedSystemState() != null
            } catch (_: Exception) {
                false
            }
            val qbActive = QuickBoostEngine.hasActiveChanges(appContext)
            val workloadSuspended = GamePreparationManager.readPersistedWorkloadSuspended(appContext)
            val persistedActive = GamePreparationManager.isPreparationActive(appContext)
            val hasBaseline = savedBaseline || qbActive
            _gamePreparationState.update { current ->
                current.copy(
                    config = config,
                    snapshot = snapshot,
                    hasPendingBaseline = hasBaseline,
                    isBackgroundWorkloadSuspended = workloadSuspended,
                    isActive = if (!hasBaseline && !workloadSuspended) false else (current.isActive || persistedActive)
                )
            }
        }
    }

    private suspend fun syncGamePreparationStateFromDisk(appContext: Context) {
        val workloadSuspended = withContext(Dispatchers.IO) {
            GamePreparationManager.readPersistedWorkloadSuspended(appContext)
        }
        val persistedActive = withContext(Dispatchers.IO) {
            GamePreparationManager.isPreparationActive(appContext)
        }
        val hasBaseline = withContext(Dispatchers.IO) {
            (try { deviceControlDao.getSavedSystemState() != null } catch (_: Exception) { false }) ||
                QuickBoostEngine.hasActiveChanges(appContext)
        }
        _gamePreparationState.update { current ->
            current.copy(
                isActive = persistedActive || workloadSuspended || hasBaseline,
                isBackgroundWorkloadSuspended = workloadSuspended,
                hasPendingBaseline = hasBaseline
            )
        }
    }

    fun updateGamePreparationConfig(context: Context, transform: (GamePreparationConfig) -> GamePreparationConfig) {
        val appContext = context.applicationContext
        val updated = GamePreparationManager.saveConfig(appContext, transform(_gamePreparationState.value.config))
        _gamePreparationState.update { it.copy(config = updated) }
    }

    fun applyGamePreparation(context: Context) {
        val appContext = context.applicationContext
        if (_gamePreparationState.value.isApplying || _gamePreparationState.value.isRestoring) return
        val configToApply = _gamePreparationState.value.config
        _gamePreparationState.update {
            it.copy(isApplying = true, lastRestoreResult = null, statusMessage = null)
        }
        viewModelScope.launch {
            try {
                val applyResult = GamePreparationManager.applyPreparation(
                    context = appContext,
                    database = database,
                    config = configToApply,
                    onSuspendZeroXWorkload = {
                        // Pause nonessential ZeroX polling & drop transient UI caches
                        // without terminating active session tracking or restoration.
                        pauseBenchmarkPolling()
                        stopSmartAimSensors()
                        releaseTransientUiCaches()
                    }
                )
                val refreshedSnapshot = withContext(Dispatchers.IO) {
                    GamePreparationManager.captureDeviceSnapshot(appContext)
                }
                val message = when {
                    applyResult.appliedCount > 0 ->
                        "${applyResult.appliedCount} setting${if (applyResult.appliedCount == 1) "" else "s"} applied. Ready to launch your game."
                    applyResult.results.any { it.status == PreparationSettingStatus.PERMISSION_REQUIRED } ->
                        "No settings were modified yet. Grant requested Android permissions to apply them."
                    else ->
                        "No changes were applied."
                }
                _gamePreparationState.update {
                    it.copy(
                        snapshot = refreshedSnapshot,
                        isApplying = false,
                        isActive = applyResult.hasRestorableBaseline || applyResult.workloadSuspended,
                        isBackgroundWorkloadSuspended = applyResult.workloadSuspended,
                        hasPendingBaseline = applyResult.hasRestorableBaseline,
                        lastApplyResult = applyResult,
                        statusMessage = message
                    )
                }
                refreshDeviceControlData(appContext)
            } catch (e: Exception) {
                _gamePreparationState.update {
                    it.copy(
                        isApplying = false,
                        statusMessage = "Preparation failed: ${e.message ?: "Unexpected error"}"
                    )
                }
            }
        }
    }

    /**
     * Restores all reversible Game Preparation / Quick Boost / Session settings strictly through
     * the single restoration owner ([SessionRestorationCoordinator.restoreAllSessionSettings]).
     * Never reports success when permissions are missing or system writes fail; leaves state retryable.
     */
    fun restoreGamePreparation(context: Context) {
        val appContext = context.applicationContext
        if (_gamePreparationState.value.isRestoring) return
        val wasWorkloadSuspended = _gamePreparationState.value.isBackgroundWorkloadSuspended ||
            GamePreparationManager.readPersistedWorkloadSuspended(appContext)
        _gamePreparationState.update { it.copy(isRestoring = true, statusMessage = null) }
        _isRestoringSession.update { true }
        viewModelScope.launch {
            try {
                val restoreResult = SessionRestorationCoordinator.restoreAllSessionSettings(appContext, database)
                val hasRemainingIssues = restoreResult.failedRetryable.isNotEmpty() ||
                    restoreResult.permissionUnavailable.isNotEmpty()
                val stillHasBaseline = withContext(Dispatchers.IO) {
                    (try { deviceControlDao.getSavedSystemState() != null } catch (_: Exception) { false }) ||
                        QuickBoostEngine.hasActiveChanges(appContext)
                }
                if (!hasRemainingIssues && !stillHasBaseline) {
                    GamePreparationManager.setWorkloadSuspended(appContext, false)
                    GamePreparationManager.setPreparationActive(appContext, false)
                    // Resume benchmark polling only if an in-progress benchmark session is still active
                    if (_isBenchmarking.value && _isBenchmarkPollingPaused.value) {
                        resumeBenchmarkPolling(appContext)
                    }
                }
                val refreshedSnapshot = withContext(Dispatchers.IO) {
                    GamePreparationManager.captureDeviceSnapshot(appContext)
                }
                val message = when {
                    restoreResult.permissionUnavailable.isNotEmpty() ->
                        "Permission required to restore: ${restoreResult.permissionUnavailable.joinToString(", ")}. Grant access and tap Retry."
                    restoreResult.failedRetryable.isNotEmpty() ->
                        "Restoration failed for: ${restoreResult.failedRetryable.joinToString(", ")}. Tap Retry to try again."
                    restoreResult.restoredSettings.isNotEmpty() && restoreResult.skippedUserModified.isNotEmpty() ->
                        "Restored: ${restoreResult.restoredSettings.joinToString(", ")}. Kept your manual changes: ${restoreResult.skippedUserModified.joinToString(", ")}."
                    restoreResult.restoredSettings.isNotEmpty() ->
                        "Restored: ${restoreResult.restoredSettings.joinToString(", ")}."
                    restoreResult.skippedUserModified.isNotEmpty() ->
                        "Kept your manual changes: ${restoreResult.skippedUserModified.joinToString(", ")}."
                    wasWorkloadSuspended ->
                        "ZeroX background task schedule resumed."
                    else ->
                        "No saved settings required restoration."
                }
                _gamePreparationState.update {
                    it.copy(
                        snapshot = refreshedSnapshot,
                        isRestoring = false,
                        isActive = hasRemainingIssues || stillHasBaseline,
                        isBackgroundWorkloadSuspended = GamePreparationManager.isBackgroundWorkloadSuspended.value,
                        hasPendingBaseline = stillHasBaseline,
                        lastRestoreResult = restoreResult,
                        statusMessage = message
                    )
                }
                refreshDeviceControlData(appContext)
            } finally {
                _isRestoringSession.update { false }
            }
            checkPendingRecoveryOnResume(appContext)
        }
    }

    // =========================================================================
    // ZeroX Boost 2.0 — Master Command Center & Power Efficiency Engine
    // =========================================================================
    private val commandCenterController: CommandCenterController by lazy {
        CommandCenterController(viewModelScope, database)
    }

    val commandCenterState: StateFlow<CommandCenterUiState> by lazy {
        commandCenterController.uiState
    }

    fun ensureCommandCenterLoaded(context: Context) {
        commandCenterController.ensureInitialized(
            context = context.applicationContext,
            knownGames = gameProfiles.value,
            capabilityProfile = _deviceCapabilityProfile.value,
            stats = _deviceStats.value.takeIf { it.totalMemoryGb > 0f }
        )
    }

    fun refreshPowerEfficiencySnapshot(context: Context) {
        commandCenterController.refreshPowerEfficiency(
            context = context.applicationContext,
            knownGames = gameProfiles.value,
            capabilityProfile = _deviceCapabilityProfile.value,
            stats = _deviceStats.value.takeIf { it.totalMemoryGb > 0f }
        )
    }

    fun updateCommandCenterInput(context: Context, rawInput: String) {
        commandCenterController.updateInput(
            context = context.applicationContext,
            rawInput = rawInput,
            knownGames = gameProfiles.value
        )
    }

    fun selectCommandCenterMode(context: Context, mode: ZeroXOperatingMode) {
        commandCenterController.selectOperatingMode(
            context = context.applicationContext,
            mode = mode,
            knownGames = gameProfiles.value,
            capabilityProfile = _deviceCapabilityProfile.value,
            stats = _deviceStats.value.takeIf { it.totalMemoryGb > 0f }
        )
    }

    fun setCommandCenterThermalGuard(context: Context, enabled: Boolean) {
        commandCenterController.setThermalGuard(
            context = context.applicationContext,
            enabled = enabled,
            capabilityProfile = _deviceCapabilityProfile.value,
            stats = _deviceStats.value.takeIf { it.totalMemoryGb > 0f }
        )
    }

    fun setCommandCenterBatteryGuard(context: Context, enabled: Boolean) {
        commandCenterController.setBatteryGuard(
            context = context.applicationContext,
            enabled = enabled,
            capabilityProfile = _deviceCapabilityProfile.value,
            stats = _deviceStats.value.takeIf { it.totalMemoryGb > 0f }
        )
    }

    fun analyzeCommandCenterInput(
        context: Context,
        inputOverride: String? = null,
        activity: Activity? = null
    ) {
        commandCenterController.analyzeCommand(
            context = context.applicationContext,
            rawOverride = inputOverride,
            knownGames = gameProfiles.value,
            benchmarkSessions = benchmarkSessions.value,
            benchmarkLabResults = benchmarkLabResults.value,
            activity = activity
        )
    }

    fun executeActiveCommandCenterPlan(
        context: Context,
        activity: Activity? = null
    ) {
        val appContext = context.applicationContext
        commandCenterController.confirmAndExecutePlan(
            context = appContext,
            activity = activity,
            onSuspendZeroXWorkload = {
                pauseBenchmarkPolling()
                stopSmartAimSensors()
                releaseTransientUiCaches()
            },
            onStartTrackedSession = { gameTitle, profileType, preferNoHud ->
                val matched = MasterCommandOrchestrator.resolveGameProfile(gameTitle, gameProfiles.value)
                if (preferNoHud || overlayConfig.value.noHudModeEnabled) {
                    startGamingSessionNoHud(
                        context = appContext,
                        selectedProfile = matched,
                        selectedGameTitle = gameTitle,
                        profileType = profileType,
                        allowWithoutGameLaunch = true
                    )
                } else {
                    startGamingSessionWithOverlay(
                        context = appContext,
                        selectedProfile = matched,
                        selectedGameTitle = gameTitle,
                        profileType = profileType,
                        allowWithoutOverlay = !PermissionManager.isOverlayPermissionGranted(appContext),
                        allowWithoutGameLaunch = true
                    )
                }
            },
            onAfterExecution = {
                refreshDeviceControlData(appContext, force = true)
                syncGamePreparationStateFromDisk(appContext)
                checkPendingRecoveryOnResume(appContext)
            }
        )
    }

    fun cancelCommandCenterExecution(context: Context) {
        commandCenterController.cancelActivePlanOrExecution(context.applicationContext)
    }

    fun restoreFromCommandCenter(context: Context) {
        val appContext = context.applicationContext
        commandCenterController.restoreSessionSettings(
            context = appContext,
            onAfterRestore = {
                refreshDeviceControlData(appContext, force = true)
                syncGamePreparationStateFromDisk(appContext)
                checkPendingRecoveryOnResume(appContext)
            }
        )
    }

    fun saveCommandCenterConfig(context: Context, customName: String? = null) {
        commandCenterController.saveCurrentPlanAsConfig(context.applicationContext, customName)
    }

    fun loadSavedCommandCenterConfig(
        context: Context,
        config: SavedGamingConfig,
        activity: Activity? = null
    ) {
        commandCenterController.loadAndPlanSavedConfig(
            context = context.applicationContext,
            config = config,
            knownGames = gameProfiles.value,
            benchmarkSessions = benchmarkSessions.value,
            benchmarkLabResults = benchmarkLabResults.value,
            activity = activity
        )
    }

    fun deleteSavedCommandCenterConfig(context: Context, configId: String) {
        commandCenterController.deleteSavedConfig(context.applicationContext, configId)
    }

    fun clearCommandCenterHistory(context: Context) {
        commandCenterController.clearHistory(context.applicationContext)
    }

    fun clearCommandCenterBanner() {
        commandCenterController.clearStatusBanner()
    }

    fun setCommandCenterVoiceFeedback(context: Context, enabled: Boolean) {
        commandCenterController.setVoiceFeedbackEnabled(context.applicationContext, enabled)
    }

    override fun onCleared() {
        super.onCleared()
        commandCenterController.cancelActiveJobs()
        com.example.commandcenter.CommandVoiceAnnouncer.shutdown()
        benchmarkJob?.cancel()
        benchmarkJob = null
        speedTestJob?.cancel()
        speedTestJob = null
        labJob?.cancel()
        labJob = null
        refreshStatsJob?.cancel()
        refreshStatsJob = null
        refreshDeviceControlJob?.cancel()
        refreshDeviceControlJob = null
        GamingOverlayService.unregisterSessionLifecycleListener(overlayLifecycleListener)
        GamingOverlayService.setViewModelTelemetryActive(false)
        stopSmartAimSensors()
        releaseTransientUiCaches(includeDiagnosticCaches = true)
    }
}

