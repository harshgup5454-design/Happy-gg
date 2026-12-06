package com.example.data

import android.content.Context
import android.os.Build
import android.os.CpuHeadroomParams
import android.os.SystemClock
import android.os.health.SystemHealthManager
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStreamReader
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

enum class CpuAccessStatus(val label: String) {
    AVAILABLE("Available"),
    PARTIAL("Partial"),
    PERMISSION_DENIED("Restricted (EACCES)"),
    NOT_PRESENT("Not exposed"),
    OS_RESTRICTED("Restricted by Android OS")
}

enum class CpuFreqDiscoveryMode {
    POLICY_CLUSTERS,
    LEGACY_PER_CORE,
    NONE
}

data class CpuClusterDescriptor(
    val id: String,
    val label: String,
    val clusterDir: File,
    val affectedCpus: List<Int>,
    val cachedCpuInfoMaxMhz: Int? = null,
    val hasScalingCurFreq: Boolean = false,
    val hasScalingMaxFreq: Boolean = false,
    val curFreqDenied: Boolean = false
)

data class CpuCapabilityState(
    val sdkInt: Int,
    val cpuModel: String,
    val cpuBoard: String,
    val supportedAbis: String,
    val totalLogicalCores: Int,
    val discoveryMode: CpuFreqDiscoveryMode,
    val clusters: List<CpuClusterDescriptor>,
    val frequencyAccessStatus: CpuAccessStatus,
    val onlineFileReadable: Boolean,
    val procStatAllowed: Boolean,
    val procStatAccessStatus: CpuAccessStatus,
    val adpfHeadroomApiSupported: Boolean,
    val adpfMinIntervalMs: Long,
    val probedAtElapsedMs: Long,
    val discoveryCount: Int
)

data class CpuClusterTelemetry(
    val id: String,
    val label: String,
    val affectedCpus: List<Int>,
    val onlineCoreCount: Int,
    val isOnline: Boolean,
    val currentFreqMhz: Int?,
    val scalingMaxFreqMhz: Int?,
    val cpuinfoMaxFreqMhz: Int?,
    val measurementKind: MeasurementKind,
    val statusNote: String
)

data class CpuFrequencySection(
    val clusters: List<CpuClusterTelemetry> = emptyList(),
    val measurementKind: MeasurementKind = MeasurementKind.UNAVAILABLE,
    val onlineCoreCount: Int = 0,
    val totalLogicalCores: Int = Runtime.getRuntime().availableProcessors(),
    val summary: String = "Awaiting CPU frequency scan",
    val restrictionReason: String? = null
)

data class CpuHeadroomSection(
    val headroomPercent: Float? = null,
    val isApiSupported: Boolean = false,
    val measurementKind: MeasurementKind = MeasurementKind.UNAVAILABLE,
    val summary: String = "Unavailable",
    val unavailableReason: String? = "Requires Android 16+ ADPF (SystemHealthManager)"
)

data class CpuUtilizationSection(
    val systemUsagePercent: Int? = null,
    val perCoreUsagePercent: List<Int> = emptyList(),
    val measurementKind: MeasurementKind = MeasurementKind.UNAVAILABLE,
    val summary: String = "OS-isolated on Android 8+",
    val restrictionReason: String? = "Isolated by Android 8+ SELinux policy (cross-app & per-core /proc/stat blocked)"
)

data class ThermalHardwareSection(
    val statusCode: Int = -1,
    val statusLabel: String = "Unavailable",
    val isThermalStatusSupported: Boolean = false,
    val thermalHeadroom: Float = -1f,
    val isThermalHeadroomSupported: Boolean = false,
    val batteryTempC: Float = 0f,
    val measurementKind: MeasurementKind = MeasurementKind.UNAVAILABLE,
    val summary: String = "Thermal telemetry unavailable"
)

data class CpuTelemetrySnapshot(
    val socModel: String = Build.HARDWARE.ifEmpty { "Unknown SoC" },
    val cpuBoard: String = Build.BOARD.ifEmpty { "Unknown Board" },
    val supportedAbis: String = Build.SUPPORTED_ABIS.joinToString(", "),
    val logicalCoreCount: Int = Runtime.getRuntime().availableProcessors(),
    val onlineCoreCount: Int = 0,
    val frequencySection: CpuFrequencySection = CpuFrequencySection(),
    val headroomSection: CpuHeadroomSection = CpuHeadroomSection(),
    val utilizationSection: CpuUtilizationSection = CpuUtilizationSection(),
    val thermalSection: ThermalHardwareSection = ThermalHardwareSection(),
    val capabilityState: CpuCapabilityState? = null,
    val evaluatedAtMs: Long = 0L
)

data class CpuHeadroomProbeResult(
    val headroomPercent: Float?,
    val minIntervalMillis: Long = 2000L,
    val statusNote: String? = null
)

data class CpuTelemetryEnvironment(
    val cpuSysfsRoot: File = File("/sys/devices/system/cpu"),
    val procStatFile: File = File("/proc/stat"),
    val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
    val elapsedRealtimeMsProvider: () -> Long = { SystemClock.elapsedRealtime() },
    val logicalCoreCountProvider: () -> Int = { Runtime.getRuntime().availableProcessors() },
    val cpuHeadroomProvider: ((Context) -> CpuHeadroomProbeResult)? = null,
    val filePermissionChecker: ((File) -> Boolean)? = null
)

/**
 * Lightweight, best-effort CPU & Thermal hardware telemetry engine.
 *
 * Design guarantees:
 * - One-time session capability discovery (never spams denied sysfs/procfs paths).
 * - Zero shell commands, zero subprocesses, zero root/Shizuku/ADB requirements.
 * - Zero duplicate thermal polling: reuses PowerManager readings from [DeviceStats].
 * - Strictly separates CPU frequency, CPU headroom, CPU utilization, and thermal status.
 * - Never fabricates CPU utilization, MHz, or headroom values.
 */
object CpuTelemetryEngine {

    private sealed class SysfsReadResult {
        data class Value(val text: String) : SysfsReadResult()
        data object Missing : SysfsReadResult()
        data object PermissionDenied : SysfsReadResult()
        data object ReadError : SysfsReadResult()
    }

    private data class ProcCpuCounters(
        val totalJiffies: Long,
        val idleJiffies: Long
    )

    private val lock = Any()

    @Volatile
    private var environment = CpuTelemetryEnvironment()

    @Volatile
    private var cachedCapabilityState: CpuCapabilityState? = null

    @Volatile
    private var deniedPaths: MutableSet<String> = mutableSetOf()

    @Volatile
    private var lastHeadroomProbeElapsedMs: Long = -1L

    @Volatile
    private var lastHeadroomResult: CpuHeadroomProbeResult? = null

    @Volatile
    private var prevSystemCounters: ProcCpuCounters? = null

    @Volatile
    private var prevPerCoreCounters: Map<Int, ProcCpuCounters> = emptyMap()

    @VisibleForTesting
    internal fun configureForTesting(env: CpuTelemetryEnvironment) {
        synchronized(lock) {
            environment = env
            cachedCapabilityState = null
            deniedPaths.clear()
            lastHeadroomProbeElapsedMs = -1L
            lastHeadroomResult = null
            prevSystemCounters = null
            prevPerCoreCounters = emptyMap()
        }
    }

    @VisibleForTesting
    internal fun resetForTesting() {
        configureForTesting(CpuTelemetryEnvironment())
    }

    fun initialSnapshot(deviceStats: DeviceStats = DeviceStats()): CpuTelemetrySnapshot {
        return CpuTelemetrySnapshot(
            socModel = deviceStats.cpuModel.ifBlank { Build.HARDWARE.ifEmpty { "Unknown SoC" } },
            cpuBoard = deviceStats.cpuBoard.ifBlank { Build.BOARD.ifEmpty { "Unknown Board" } },
            supportedAbis = deviceStats.supportedAbis.ifBlank { Build.SUPPORTED_ABIS.joinToString(", ") },
            logicalCoreCount = deviceStats.cpuCores,
            thermalSection = buildThermalSection(deviceStats)
        )
    }

    /**
     * Runs one-time CPU capability discovery for the current app session.
     * Subsequent calls return the cached [CpuCapabilityState] without rescanning sysfs.
     */
    fun getOrProbeCapabilities(
        context: Context? = null,
        deviceStats: DeviceStats = DeviceStats()
    ): CpuCapabilityState {
        cachedCapabilityState?.let { return it }
        synchronized(lock) {
            cachedCapabilityState?.let { return it }
            val probed = probeCapabilitiesInternal(context, deviceStats)
            cachedCapabilityState = probed
            return probed
        }
    }

    /**
     * Collects a lifecycle/visibility-gated CPU telemetry snapshot using cached capabilities
     * and the already-polled [deviceStats] thermal readings (no duplicate PowerManager polling).
     */
    fun collectSnapshot(
        context: Context,
        deviceStats: DeviceStats
    ): CpuTelemetrySnapshot {
        val env = environment
        val caps = getOrProbeCapabilities(context, deviceStats)
        val nowElapsedMs = env.elapsedRealtimeMsProvider()

        val onlineCpus = readOnlineCpuSet(env, caps)
        val onlineCount = onlineCpus?.size ?: caps.totalLogicalCores

        val frequencySection = readFrequencySection(env, caps, onlineCpus, onlineCount)
        val headroomSection = collectCpuHeadroomSection(context, env, caps, nowElapsedMs)
        val utilizationSection = collectUtilizationSection(env, caps)
        val thermalSection = buildThermalSection(deviceStats)

        return CpuTelemetrySnapshot(
            socModel = caps.cpuModel,
            cpuBoard = caps.cpuBoard,
            supportedAbis = caps.supportedAbis,
            logicalCoreCount = caps.totalLogicalCores,
            onlineCoreCount = onlineCount,
            frequencySection = frequencySection,
            headroomSection = headroomSection,
            utilizationSection = utilizationSection,
            thermalSection = thermalSection,
            capabilityState = caps,
            evaluatedAtMs = System.currentTimeMillis()
        )
    }

    private fun probeCapabilitiesInternal(
        context: Context?,
        deviceStats: DeviceStats
    ): CpuCapabilityState {
        val env = environment
        val sdkInt = env.sdkIntProvider()
        val nowMs = env.elapsedRealtimeMsProvider()
        val prevCount = cachedCapabilityState?.discoveryCount ?: 0
        val totalLogicalCores = max(1, deviceStats.cpuCores.takeIf { it > 0 } ?: env.logicalCoreCountProvider())

        // 1. Online file check
        val onlineFile = File(env.cpuSysfsRoot, "online")
        val onlineFileReadable = when (readFirstLine(onlineFile, env)) {
            is SysfsReadResult.Value -> true
            else -> false
        }

        // 2. Discover cpufreq topology: prefer cpufreq/policy*, fallback to cpu*/cpufreq
        val cpufreqPolicyRoot = File(env.cpuSysfsRoot, "cpufreq")
        val policyDirs = listPolicyDirectories(cpufreqPolicyRoot)

        var discoveryMode = CpuFreqDiscoveryMode.NONE
        val discoveredClusters = mutableListOf<CpuClusterDescriptor>()
        var anyDenied = false

        if (policyDirs.isNotEmpty()) {
            discoveryMode = CpuFreqDiscoveryMode.POLICY_CLUSTERS
            policyDirs.forEach { policyDir ->
                val curFile = File(policyDir, "scaling_cur_freq")
                val scalingMaxFile = File(policyDir, "scaling_max_freq")
                val cpuInfoMaxFile = File(policyDir, "cpuinfo_max_freq")
                val affectedFile = File(policyDir, "affected_cpus")
                val relatedFile = File(policyDir, "related_cpus")

                val curProbe = readFirstLine(curFile, env)
                val maxProbe = readFirstLine(scalingMaxFile, env)
                val infoMaxProbe = readFirstLine(cpuInfoMaxFile, env)
                val affectedProbe = readFirstLine(affectedFile, env)
                val relatedProbe = if (affectedProbe !is SysfsReadResult.Value) {
                    readFirstLine(relatedFile, env)
                } else {
                    SysfsReadResult.Missing
                }

                if (curProbe is SysfsReadResult.PermissionDenied) {
                    deniedPaths.add(curFile.absolutePath)
                    anyDenied = true
                }
                if (maxProbe is SysfsReadResult.PermissionDenied) {
                    deniedPaths.add(scalingMaxFile.absolutePath)
                    anyDenied = true
                }
                if (infoMaxProbe is SysfsReadResult.PermissionDenied) {
                    deniedPaths.add(cpuInfoMaxFile.absolutePath)
                    anyDenied = true
                }

                val affectedCpus = when {
                    affectedProbe is SysfsReadResult.Value -> parseCpuIndexList(affectedProbe.text)
                    relatedProbe is SysfsReadResult.Value -> parseCpuIndexList(relatedProbe.text)
                    else -> emptyList()
                }
                val cachedInfoMaxMhz = (infoMaxProbe as? SysfsReadResult.Value)?.text?.let(::parseKhzToMhz)

                val policyIndex = policyDir.name.removePrefix("policy").toIntOrNull()
                val coreSpanLabel = formatCpuSpan(affectedCpus)
                val label = when {
                    coreSpanLabel.isNotEmpty() -> "Cluster ${policyIndex ?: policyDir.name} ($coreSpanLabel)"
                    policyIndex != null -> "Policy $policyIndex"
                    else -> policyDir.name
                }

                discoveredClusters.add(
                    CpuClusterDescriptor(
                        id = policyDir.name,
                        label = label,
                        clusterDir = policyDir,
                        affectedCpus = affectedCpus,
                        cachedCpuInfoMaxMhz = cachedInfoMaxMhz,
                        hasScalingCurFreq = curProbe is SysfsReadResult.Value,
                        hasScalingMaxFreq = maxProbe is SysfsReadResult.Value,
                        curFreqDenied = curProbe is SysfsReadResult.PermissionDenied
                    )
                )
            }
        } else {
            // Fallback to legacy per-core cpu*/cpufreq directories
            val cpuDirs = listLegacyCpuDirs(env.cpuSysfsRoot)
            if (cpuDirs.isNotEmpty()) {
                discoveryMode = CpuFreqDiscoveryMode.LEGACY_PER_CORE
                cpuDirs.forEach { (coreIdx, cpufreqDir) ->
                    val curFile = File(cpufreqDir, "scaling_cur_freq")
                    val scalingMaxFile = File(cpufreqDir, "scaling_max_freq")
                    val cpuInfoMaxFile = File(cpufreqDir, "cpuinfo_max_freq")

                    val curProbe = readFirstLine(curFile, env)
                    val maxProbe = readFirstLine(scalingMaxFile, env)
                    val infoMaxProbe = readFirstLine(cpuInfoMaxFile, env)

                    if (curProbe is SysfsReadResult.PermissionDenied) {
                        deniedPaths.add(curFile.absolutePath)
                        anyDenied = true
                    }
                    if (maxProbe is SysfsReadResult.PermissionDenied) {
                        deniedPaths.add(scalingMaxFile.absolutePath)
                        anyDenied = true
                    }

                    val cachedInfoMaxMhz = (infoMaxProbe as? SysfsReadResult.Value)?.text?.let(::parseKhzToMhz)
                    discoveredClusters.add(
                        CpuClusterDescriptor(
                            id = "cpu$coreIdx",
                            label = "Core $coreIdx",
                            clusterDir = cpufreqDir,
                            affectedCpus = listOf(coreIdx),
                            cachedCpuInfoMaxMhz = cachedInfoMaxMhz,
                            hasScalingCurFreq = curProbe is SysfsReadResult.Value,
                            hasScalingMaxFreq = maxProbe is SysfsReadResult.Value,
                            curFreqDenied = curProbe is SysfsReadResult.PermissionDenied
                        )
                    )
                }
            }
        }

        val freqStatus = when {
            discoveredClusters.any { it.hasScalingCurFreq } && !anyDenied -> CpuAccessStatus.AVAILABLE
            discoveredClusters.any { it.hasScalingCurFreq || it.hasScalingMaxFreq || it.cachedCpuInfoMaxMhz != null } ->
                if (anyDenied) CpuAccessStatus.PARTIAL else CpuAccessStatus.AVAILABLE
            anyDenied -> CpuAccessStatus.PERMISSION_DENIED
            else -> CpuAccessStatus.NOT_PRESENT
        }

        // 3. Probe /proc/stat eligibility (restricted by SELinux on Android 8+ / API 26+)
        val (procStatAllowed, procStatStatus) = if (sdkInt >= Build.VERSION_CODES.O) {
            false to CpuAccessStatus.OS_RESTRICTED
        } else {
            when (readFirstLine(env.procStatFile, env)) {
                is SysfsReadResult.Value -> true to CpuAccessStatus.AVAILABLE
                is SysfsReadResult.PermissionDenied -> {
                    deniedPaths.add(env.procStatFile.absolutePath)
                    false to CpuAccessStatus.PERMISSION_DENIED
                }
                is SysfsReadResult.Missing -> false to CpuAccessStatus.NOT_PRESENT
                is SysfsReadResult.ReadError -> false to CpuAccessStatus.PERMISSION_DENIED
            }
        }

        // 4. Probe Android 16+ SystemHealthManager.getCpuHeadroom support once
        var adpfSupported = false
        var adpfMinIntervalMs = 2000L
        if (sdkInt >= 36) {
            val probe = probeAdpfCpuHeadroomOnce(context, env)
            if (probe != null) {
                adpfMinIntervalMs = max(1000L, probe.minIntervalMillis)
                adpfSupported = probe.headroomPercent != null
                lastHeadroomResult = probe
                lastHeadroomProbeElapsedMs = nowMs
            }
        }

        return CpuCapabilityState(
            sdkInt = sdkInt,
            cpuModel = deviceStats.cpuModel.ifBlank { Build.HARDWARE.ifEmpty { "Unknown SoC" } },
            cpuBoard = deviceStats.cpuBoard.ifBlank { Build.BOARD.ifEmpty { "Unknown Board" } },
            supportedAbis = deviceStats.supportedAbis.ifBlank { Build.SUPPORTED_ABIS.joinToString(", ") },
            totalLogicalCores = totalLogicalCores,
            discoveryMode = discoveryMode,
            clusters = discoveredClusters,
            frequencyAccessStatus = freqStatus,
            onlineFileReadable = onlineFileReadable,
            procStatAllowed = procStatAllowed,
            procStatAccessStatus = procStatStatus,
            adpfHeadroomApiSupported = adpfSupported,
            adpfMinIntervalMs = adpfMinIntervalMs,
            probedAtElapsedMs = nowMs,
            discoveryCount = prevCount + 1
        )
    }

    private fun readOnlineCpuSet(env: CpuTelemetryEnvironment, caps: CpuCapabilityState): Set<Int>? {
        if (!caps.onlineFileReadable) return null
        val onlineFile = File(env.cpuSysfsRoot, "online")
        val res = readFirstLine(onlineFile, env) as? SysfsReadResult.Value ?: return null
        val parsed = parseCpuIndexList(res.text).toSet()
        return parsed.ifEmpty { null }
    }

    private fun readFrequencySection(
        env: CpuTelemetryEnvironment,
        caps: CpuCapabilityState,
        onlineCpus: Set<Int>?,
        onlineCount: Int
    ): CpuFrequencySection {
        if (caps.clusters.isEmpty()) {
            val reason = when (caps.frequencyAccessStatus) {
                CpuAccessStatus.PERMISSION_DENIED -> "Blocked by OS/OEM SELinux policy on cpufreq sysfs nodes"
                else -> "No readable cpufreq sysfs nodes exposed on this hardware"
            }
            return CpuFrequencySection(
                clusters = emptyList(),
                measurementKind = MeasurementKind.UNAVAILABLE,
                onlineCoreCount = onlineCount,
                totalLogicalCores = caps.totalLogicalCores,
                summary = reason,
                restrictionReason = reason
            )
        }

        val clusterReadouts = caps.clusters.map { desc ->
            val affectedOnlineCount = if (onlineCpus != null && desc.affectedCpus.isNotEmpty()) {
                desc.affectedCpus.count { it in onlineCpus }
            } else {
                max(1, desc.affectedCpus.size)
            }
            val clusterOnline = affectedOnlineCount > 0

            val curMhz: Int? = if (!clusterOnline || desc.curFreqDenied) {
                null
            } else {
                val curFile = File(desc.clusterDir, "scaling_cur_freq")
                when (val curRes = readFirstLine(curFile, env)) {
                    is SysfsReadResult.Value -> parseKhzToMhz(curRes.text)
                    is SysfsReadResult.PermissionDenied -> {
                        deniedPaths.add(curFile.absolutePath)
                        null
                    }
                    is SysfsReadResult.Missing, is SysfsReadResult.ReadError -> null
                }
            }

            val scalingMaxMhz: Int? = if (!desc.hasScalingMaxFreq) {
                null
            } else {
                val maxFile = File(desc.clusterDir, "scaling_max_freq")
                when (val maxRes = readFirstLine(maxFile, env)) {
                    is SysfsReadResult.Value -> parseKhzToMhz(maxRes.text)
                    is SysfsReadResult.PermissionDenied -> {
                        deniedPaths.add(maxFile.absolutePath)
                        null
                    }
                    else -> null
                }
            }

            val infoMaxMhz = desc.cachedCpuInfoMaxMhz
            val effectiveMax = scalingMaxMhz ?: infoMaxMhz

            val (kind, note) = when {
                curMhz != null -> {
                    val maxSuffix = effectiveMax?.let { " / $it MHz" } ?: " MHz"
                    MeasurementKind.MEASURED to "$curMhz$maxSuffix"
                }
                !clusterOnline -> {
                    MeasurementKind.UNAVAILABLE to "Core offline (hotplugged)"
                }
                desc.curFreqDenied -> {
                    val maxNote = effectiveMax?.let { " (Max ${it} MHz)" } ?: ""
                    MeasurementKind.UNAVAILABLE to "Live clock blocked by SELinux$maxNote"
                }
                else -> {
                    val maxNote = effectiveMax?.let { "Max ${it} MHz · current clock unavailable" }
                        ?: "Clock node unavailable (ENOENT)"
                    MeasurementKind.UNAVAILABLE to maxNote
                }
            }

            CpuClusterTelemetry(
                id = desc.id,
                label = desc.label,
                affectedCpus = desc.affectedCpus,
                onlineCoreCount = affectedOnlineCount,
                isOnline = clusterOnline,
                currentFreqMhz = curMhz,
                scalingMaxFreqMhz = scalingMaxMhz,
                cpuinfoMaxFreqMhz = infoMaxMhz,
                measurementKind = kind,
                statusNote = note
            )
        }

        val liveClusters = clusterReadouts.filter { it.currentFreqMhz != null }
        val peakMhz = liveClusters.mapNotNull { it.currentFreqMhz }.maxOrNull()
        val anyDenied = caps.frequencyAccessStatus == CpuAccessStatus.PERMISSION_DENIED ||
            caps.frequencyAccessStatus == CpuAccessStatus.PARTIAL ||
            caps.clusters.any { it.curFreqDenied }

        val overallKind = if (liveClusters.isNotEmpty()) MeasurementKind.MEASURED else MeasurementKind.UNAVAILABLE
        val summary = when {
            liveClusters.isNotEmpty() ->
                "${liveClusters.size}/${clusterReadouts.size} clusters active · Peak $peakMhz MHz · $onlineCount/${caps.totalLogicalCores} cores online"
            anyDenied ->
                "Clock sysfs blocked by OS/OEM SELinux policy"
            else ->
                "No live CPU clock frequency available"
        }
        val restriction = if (liveClusters.isEmpty()) {
            if (anyDenied) "Blocked by OS/OEM SELinux permissions" else "All discovered clock nodes offline or missing"
        } else null

        return CpuFrequencySection(
            clusters = clusterReadouts,
            measurementKind = overallKind,
            onlineCoreCount = onlineCount,
            totalLogicalCores = caps.totalLogicalCores,
            summary = summary,
            restrictionReason = restriction
        )
    }

    private fun collectCpuHeadroomSection(
        context: Context,
        env: CpuTelemetryEnvironment,
        caps: CpuCapabilityState,
        nowElapsedMs: Long
    ): CpuHeadroomSection {
        if (caps.sdkInt < 36) {
            return CpuHeadroomSection(
                headroomPercent = null,
                isApiSupported = false,
                measurementKind = MeasurementKind.UNAVAILABLE,
                summary = "Unavailable on Android ${Build.VERSION.RELEASE}",
                unavailableReason = "Requires Android 16+ ADPF (SystemHealthManager.getCpuHeadroom, current API ${caps.sdkInt})"
            )
        }

        // Respect SystemHealthManager rate limiting (do not hammer on rapid refreshes)
        val cached = lastHeadroomResult
        val withinMinInterval = lastHeadroomProbeElapsedMs >= 0L &&
            (nowElapsedMs - lastHeadroomProbeElapsedMs) in 0 until caps.adpfMinIntervalMs
        val probe = if (withinMinInterval && cached != null) {
            cached
        } else {
            val fresh = probeAdpfCpuHeadroomOnce(context, env)
            if (fresh != null) {
                lastHeadroomResult = fresh
                lastHeadroomProbeElapsedMs = nowElapsedMs
            }
            fresh
        }

        val value = probe?.headroomPercent
        return if (value != null && value.isFinite() && value in 0f..100f) {
            val rounded = String.format(Locale.US, "%.0f", value)
            CpuHeadroomSection(
                headroomPercent = value,
                isApiSupported = true,
                measurementKind = MeasurementKind.ESTIMATED,
                summary = "$rounded% CPU headroom (ADPF estimate)",
                unavailableReason = null
            )
        } else {
            CpuHeadroomSection(
                headroomPercent = null,
                isApiSupported = false,
                measurementKind = MeasurementKind.UNAVAILABLE,
                summary = "Unavailable on this device",
                unavailableReason = probe?.statusNote
                    ?: "SystemHealthManager.getCpuHeadroom() returned unsupported or NaN on this HAL"
            )
        }
    }

    private fun probeAdpfCpuHeadroomOnce(
        context: Context?,
        env: CpuTelemetryEnvironment
    ): CpuHeadroomProbeResult? {
        env.cpuHeadroomProvider?.let { provider ->
            if (context == null) return null
            return try {
                provider(context)
            } catch (_: SecurityException) {
                CpuHeadroomProbeResult(null, statusNote = "ADPF headroom denied by OS security policy")
            } catch (_: Throwable) {
                CpuHeadroomProbeResult(null, statusNote = "ADPF headroom unavailable on this HAL")
            }
        }
        if (context == null || Build.VERSION.SDK_INT < 36 || env.sdkIntProvider() < 36) return null
        return probeSystemHealthManagerApi36(context)
    }

    @RequiresApi(36)
    private fun probeSystemHealthManagerApi36(context: Context): CpuHeadroomProbeResult {
        return try {
            val shm = context.getSystemService(Context.SYSTEM_HEALTH_SERVICE) as? SystemHealthManager
                ?: return CpuHeadroomProbeResult(null, statusNote = "SystemHealthManager service unavailable")
            val minInterval = try {
                max(1000L, shm.cpuHeadroomMinIntervalMillis)
            } catch (_: Throwable) {
                2000L
            }
            val params = CpuHeadroomParams.Builder()
                .setCalculationType(CpuHeadroomParams.CPU_HEADROOM_CALCULATION_TYPE_AVERAGE)
                .build()
            val raw = shm.getCpuHeadroom(params)
            if (raw.isNaN() || !raw.isFinite() || raw < 0f) {
                CpuHeadroomProbeResult(
                    headroomPercent = null,
                    minIntervalMillis = minInterval,
                    statusNote = "Device HAL returned NaN (ADPF CPU headroom not supported or initializing)"
                )
            } else {
                CpuHeadroomProbeResult(
                    headroomPercent = raw.coerceIn(0f, 100f),
                    minIntervalMillis = minInterval
                )
            }
        } catch (_: SecurityException) {
            CpuHeadroomProbeResult(null, statusNote = "ADPF headroom blocked by OS security policy")
        } catch (_: UnsupportedOperationException) {
            CpuHeadroomProbeResult(null, statusNote = "ADPF CPU headroom unsupported on this device")
        } catch (_: IllegalArgumentException) {
            CpuHeadroomProbeResult(null, statusNote = "ADPF CPU headroom parameters unsupported by HAL")
        } catch (_: Throwable) {
            CpuHeadroomProbeResult(null, statusNote = "ADPF CPU headroom unavailable on this Android build")
        }
    }

    private fun collectUtilizationSection(
        env: CpuTelemetryEnvironment,
        caps: CpuCapabilityState
    ): CpuUtilizationSection {
        if (caps.sdkInt >= Build.VERSION_CODES.O || !caps.procStatAllowed) {
            val reason = when {
                caps.sdkInt >= Build.VERSION_CODES.O ->
                    "Isolated by Android 8+ SELinux policy (per-core & cross-app /proc/stat blocked)"
                caps.procStatAccessStatus == CpuAccessStatus.PERMISSION_DENIED ->
                    "Blocked by kernel/SELinux permissions on /proc/stat"
                else ->
                    "/proc/stat unavailable on this system"
            }
            return CpuUtilizationSection(
                systemUsagePercent = null,
                perCoreUsagePercent = emptyList(),
                measurementKind = MeasurementKind.UNAVAILABLE,
                summary = "OS-isolated on Android 8+",
                restrictionReason = reason
            )
        }

        // Legacy Android 7.x (API 24-25) only if initial session probe verified /proc/stat access
        val lines = readProcStatLines(env.procStatFile, env)
        if (lines.isEmpty()) {
            return CpuUtilizationSection(
                systemUsagePercent = null,
                perCoreUsagePercent = emptyList(),
                measurementKind = MeasurementKind.UNAVAILABLE,
                summary = "Unavailable (/proc/stat unreadable)",
                restrictionReason = "Unable to read /proc/stat on this kernel"
            )
        }

        val currentTotal = parseProcStatLine(lines.firstOrNull { it.startsWith("cpu ") })
        val currentPerCore = mutableMapOf<Int, ProcCpuCounters>()
        lines.forEach { line ->
            if (line.startsWith("cpu") && !line.startsWith("cpu ")) {
                val spaceIdx = line.indexOf(' ')
                if (spaceIdx > 3) {
                    val coreIdx = line.substring(3, spaceIdx).toIntOrNull()
                    val parsed = parseProcStatLine(line)
                    if (coreIdx != null && parsed != null) {
                        currentPerCore[coreIdx] = parsed
                    }
                }
            }
        }

        val previousTotal = prevSystemCounters
        val previousCores = prevPerCoreCounters
        prevSystemCounters = currentTotal
        prevPerCoreCounters = currentPerCore

        if (previousTotal == null || currentTotal == null) {
            return CpuUtilizationSection(
                systemUsagePercent = null,
                perCoreUsagePercent = emptyList(),
                measurementKind = MeasurementKind.UNAVAILABLE,
                summary = "Baseline sample captured (awaiting next tick)",
                restrictionReason = "First /proc/stat sample recorded; waiting for delta measurement"
            )
        }

        val sysPercent = computeUsagePercent(previousTotal, currentTotal)
            ?: return CpuUtilizationSection(
                systemUsagePercent = null,
                perCoreUsagePercent = emptyList(),
                measurementKind = MeasurementKind.UNAVAILABLE,
                summary = "Insufficient tick delta",
                restrictionReason = "CPU tick counter delta was zero"
            )

        val perCorePercentages = currentPerCore.keys.sorted().mapNotNull { idx ->
            val prev = previousCores[idx]
            val curr = currentPerCore[idx]
            if (prev != null && curr != null) computeUsagePercent(prev, curr) else null
        }

        return CpuUtilizationSection(
            systemUsagePercent = sysPercent,
            perCoreUsagePercent = perCorePercentages,
            measurementKind = MeasurementKind.MEASURED,
            summary = if (perCorePercentages.isNotEmpty()) {
                "$sysPercent% total across ${perCorePercentages.size} cores (/proc/stat)"
            } else {
                "$sysPercent% total (/proc/stat)"
            },
            restrictionReason = null
        )
    }

    private fun buildThermalSection(stats: DeviceStats): ThermalHardwareSection {
        val statusLabel = stats.powerManagerThermalStatus
        val hasStatus = stats.isThermalStatusSupported
        val hasHeadroom = stats.isThermalHeadroomSupported && stats.thermalHeadroom >= 0f
        val hasBattery = stats.batteryTemperatureC > 0f

        val kind = when {
            hasStatus || hasHeadroom || hasBattery -> MeasurementKind.MEASURED
            else -> MeasurementKind.UNAVAILABLE
        }

        val summaryParts = buildList {
            if (hasStatus) add(statusLabel.substringBefore(" ("))
            if (hasHeadroom) add("${(stats.thermalHeadroom * 100f).roundToInt()}% headroom")
            if (hasBattery) add("${String.format(Locale.US, "%.1f", stats.batteryTemperatureC)}°C battery")
        }

        return ThermalHardwareSection(
            statusCode = stats.powerManagerThermalStatusCode,
            statusLabel = statusLabel,
            isThermalStatusSupported = hasStatus,
            thermalHeadroom = stats.thermalHeadroom,
            isThermalHeadroomSupported = hasHeadroom,
            batteryTempC = stats.batteryTemperatureC,
            measurementKind = kind,
            summary = if (summaryParts.isNotEmpty()) {
                summaryParts.joinToString(" · ")
            } else {
                "OS thermal status & battery temperature unavailable"
            }
        )
    }

    internal fun parseKhzToMhz(raw: String): Int? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val khz = trimmed.toLongOrNull() ?: return null
        if (khz <= 0L) return null
        return (khz / 1000L).toInt().takeIf { it > 0 }
    }

    internal fun parseCpuIndexList(raw: String): List<Int> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val result = linkedSetOf<Int>()
        val tokens = trimmed.split(',', ' ', '\t')
        for (token in tokens) {
            val part = token.trim()
            if (part.isEmpty()) continue
            val dash = part.indexOf('-')
            if (dash > 0) {
                val start = part.substring(0, dash).toIntOrNull()
                val end = part.substring(dash + 1).toIntOrNull()
                if (start != null && end != null && start >= 0 && end >= start && (end - start) <= 128) {
                    for (i in start..end) result.add(i)
                }
            } else {
                part.toIntOrNull()?.takeIf { it >= 0 }?.let { result.add(it) }
            }
        }
        return result.toList().sorted()
    }

    private fun formatCpuSpan(cpus: List<Int>): String {
        if (cpus.isEmpty()) return ""
        if (cpus.size == 1) return "Core ${cpus.first()}"
        val isContiguous = cpus.last() - cpus.first() == cpus.size - 1
        return if (isContiguous) {
            "Cores ${cpus.first()}–${cpus.last()}"
        } else {
            "Cores ${cpus.joinToString(",")}"
        }
    }

    private fun listPolicyDirectories(cpufreqRoot: File): List<File> {
        val children = try {
            if (!cpufreqRoot.exists() || !cpufreqRoot.isDirectory) emptyArray()
            else cpufreqRoot.listFiles() ?: emptyArray()
        } catch (_: SecurityException) {
            emptyArray()
        }
        return children
            .filter { it.isDirectory && it.name.startsWith("policy") }
            .sortedBy { it.name.removePrefix("policy").toIntOrNull() ?: Int.MAX_VALUE }
    }

    private fun listLegacyCpuDirs(cpuRoot: File): List<Pair<Int, File>> {
        val children = try {
            if (!cpuRoot.exists() || !cpuRoot.isDirectory) emptyArray()
            else cpuRoot.listFiles() ?: emptyArray()
        } catch (_: SecurityException) {
            emptyArray()
        }
        return children.mapNotNull { dir ->
            if (!dir.isDirectory || !dir.name.startsWith("cpu")) return@mapNotNull null
            val idx = dir.name.removePrefix("cpu").toIntOrNull() ?: return@mapNotNull null
            val freqDir = File(dir, "cpufreq")
            if (freqDir.exists() && freqDir.isDirectory) idx to freqDir else null
        }.sortedBy { it.first }
    }

    private fun readFirstLine(file: File, env: CpuTelemetryEnvironment): SysfsReadResult {
        if (file.absolutePath in deniedPaths) {
            return SysfsReadResult.PermissionDenied
        }
        env.filePermissionChecker?.let { checker ->
            if (!checker(file)) {
                return SysfsReadResult.PermissionDenied
            }
        }
        if (!file.exists()) {
            return SysfsReadResult.Missing
        }
        return try {
            BufferedReader(InputStreamReader(FileInputStream(file)), 128).use { reader ->
                val line = reader.readLine()?.trim()
                if (line.isNullOrEmpty()) SysfsReadResult.Missing else SysfsReadResult.Value(line)
            }
        } catch (_: SecurityException) {
            SysfsReadResult.PermissionDenied
        } catch (fnf: FileNotFoundException) {
            val msg = fnf.message.orEmpty()
            if (msg.contains("Permission denied", ignoreCase = true) || msg.contains("EACCES", ignoreCase = true)) {
                SysfsReadResult.PermissionDenied
            } else {
                SysfsReadResult.Missing
            }
        } catch (io: IOException) {
            val msg = io.message.orEmpty()
            if (msg.contains("Permission denied", ignoreCase = true) || msg.contains("EACCES", ignoreCase = true)) {
                SysfsReadResult.PermissionDenied
            } else {
                SysfsReadResult.ReadError
            }
        }
    }

    private fun readProcStatLines(file: File, env: CpuTelemetryEnvironment): List<String> {
        if (file.absolutePath in deniedPaths) return emptyList()
        env.filePermissionChecker?.let { checker ->
            if (!checker(file)) return emptyList()
        }
        if (!file.exists()) return emptyList()
        return try {
            BufferedReader(InputStreamReader(FileInputStream(file)), 1024).use { reader ->
                val out = mutableListOf<String>()
                var line = reader.readLine()
                while (line != null) {
                    if (line.startsWith("cpu")) {
                        out.add(line)
                    } else if (out.isNotEmpty()) {
                        break
                    }
                    line = reader.readLine()
                }
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseProcStatLine(line: String?): ProcCpuCounters? {
        if (line.isNullOrBlank()) return null
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size < 5) return null
        var total = 0L
        for (i in 1 until parts.size) {
            total += parts[i].toLongOrNull() ?: 0L
        }
        val idle = parts.getOrNull(4)?.toLongOrNull() ?: 0L
        val iowait = parts.getOrNull(5)?.toLongOrNull() ?: 0L
        if (total <= 0L) return null
        return ProcCpuCounters(totalJiffies = total, idleJiffies = idle + iowait)
    }

    private fun computeUsagePercent(prev: ProcCpuCounters, curr: ProcCpuCounters): Int? {
        val totalDelta = curr.totalJiffies - prev.totalJiffies
        val idleDelta = curr.idleJiffies - prev.idleJiffies
        if (totalDelta <= 0L || idleDelta < 0L) return null
        val busy = (totalDelta - idleDelta).coerceAtLeast(0L)
        return ((busy.toFloat() / totalDelta.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
    }
}
