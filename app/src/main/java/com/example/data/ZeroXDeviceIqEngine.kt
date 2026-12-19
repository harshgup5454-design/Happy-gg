package com.example.data

import android.content.Context
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

enum class CapabilityAvailability(val label: String) {
    AVAILABLE("Available"),
    LIMITED("Limited"),
    UNSUPPORTED("Unsupported"),
    PERMISSION_REQUIRED("Permission Required"),
    NOT_MEASURABLE("Not Measurable"),
    UNKNOWN("Unknown")
}

data class RamIntelligence(
    val totalRamGb: Float,
    val availableRamGb: Float,
    val memoryUsagePercent: Int,
    val memoryClassMb: Int,
    val largeMemoryClassMb: Int,
    val isLowMemory: Boolean,
    val isLowRamDevice: Boolean,
    val pressureClassification: String,
    val backgroundWorkloadAdvice: String,
    val honestNote: String,
    val availability: CapabilityAvailability
)

data class CpuSocIntelligence(
    val socManufacturer: String,
    val socModel: String,
    val cpuHardware: String,
    val cpuBoard: String,
    val supportedAbis: List<String>,
    val is64Bit: Boolean,
    val logicalCores: Int,
    val onlineCores: Int,
    val clustersSummary: List<String>,
    val cpuFrequencyInfoAvailable: Boolean,
    val frequencyAccessStatus: CpuAccessStatus,
    val peakReadableMaxMhz: Int?,
    val adpfHeadroomSupported: Boolean,
    val adpfHeadroomPercent: Float?,
    val perCoreUtilizationNote: String,
    val honestNote: String,
    val availability: CapabilityAvailability
)

data class GpuIntelligence(
    val glRenderer: String?,
    val glVendor: String?,
    val glVersion: String?,
    val gpuFamily: GpuFamily,
    val gpuTier: GpuPerformanceTier,
    val isProbeSuccess: Boolean,
    val probeError: String?,
    val honestNote: String,
    val availability: CapabilityAvailability
)

data class VulkanIntelligence(
    val isSupported: Boolean,
    val hardwareLevel: Int?,
    val hardwareLevelLabel: String,
    val versionFormatted: String?,
    val hardwareVersionCode: Int?,
    val statusLabel: String,
    val honestNote: String,
    val availability: CapabilityAvailability
)

data class DisplayIntelligence(
    val currentRefreshRateHz: Float,
    val maxRefreshRateHz: Float,
    val supportedRefreshRates: List<Float>,
    val resolutionPx: String,
    val densityDpi: Int?,
    val densityCategory: String?,
    val hdrSupported: Boolean,
    val hdrTypes: List<String>,
    val wideColorGamut: Boolean,
    val honestNote: String,
    val availability: CapabilityAvailability
)

data class StorageIntelligence(
    val totalStorageGb: Float,
    val availableStorageGb: Float,
    val usedStorageGb: Float,
    val usagePercent: Int,
    val headroomCategory: String,
    val lowStorageRisk: Boolean,
    val appFootprintFormatted: String?,
    val honestNote: String,
    val availability: CapabilityAvailability
)

data class ThermalIntelligence(
    val thermalStatusCode: Int,
    val thermalStatusLabel: String,
    val isEventDrivenSupported: Boolean,
    val thermalHeadroom: Float,
    val isThermalHeadroomSupported: Boolean,
    val thermalThresholds: List<Float>,
    val batteryTempC: Float,
    val batteryTrend: BatteryTemperatureTrend,
    val isBatteryTempFallback: Boolean,
    val supportState: String,
    val honestNote: String,
    val availability: CapabilityAvailability
)

data class PlatformOemIntelligence(
    val manufacturer: String,
    val brand: String,
    val deviceModel: String,
    val androidVersion: String,
    val sdkInt: Int,
    val securityPatch: String,
    val isPowerSaveMode: Boolean,
    val detectedOemApps: List<OemGamingFeature>,
    val availableOemCount: Int,
    val honestNote: String,
    val availability: CapabilityAvailability
)

data class RuntimeConditionSummary(
    val conditionNotes: List<String>,
    val penaltyPoints: Int,
    val isBatterySaverOn: Boolean,
    val isThermallyThrottling: Boolean,
    val isThermalElevated: Boolean,
    val isLowMemoryNow: Boolean,
    val isLowStorageNow: Boolean
)

data class DeviceIqRecommendation(
    val id: String,
    val title: String,
    val detail: String,
    val domain: String,
    val priority: String
)

data class HardwareClassificationResult(
    val tier: CapabilityTier,
    val hardwareIqScore: Int,
    val confidencePercent: Int,
    val reasons: List<String>,
    val gpuVerified: Boolean
)

data class DeviceIqReport(
    val deviceModel: String,
    val buildFingerprint: String,
    val evaluatedAtMs: Long,
    val tier: CapabilityTier,
    val hardwareIqScore: Int,
    val runtimeReadinessScore: Int,
    val confidencePercent: Int,
    val classificationReasons: List<String>,
    val strengths: List<String>,
    val bottlenecks: List<String>,
    val unavailableSignals: List<String>,
    val runtimeConditionSummary: RuntimeConditionSummary,
    val ram: RamIntelligence,
    val cpu: CpuSocIntelligence,
    val gpu: GpuIntelligence,
    val vulkan: VulkanIntelligence,
    val display: DisplayIntelligence,
    val storage: StorageIntelligence,
    val thermal: ThermalIntelligence,
    val platformOem: PlatformOemIntelligence,
    val recommendations: List<DeviceIqRecommendation>,
    val capabilityProfile: DeviceCapabilityProfile
)

/**
 * Pure, deterministic, zero-fabrication hardware intelligence engine for ZeroX Boost 2.0.
 *
 * Separates permanent hardware tier classification from temporary runtime modifiers
 * (thermal throttling, low free RAM, Battery Saver, low free storage) and exposes
 * explicit [CapabilityAvailability] states for all 8 hardware domains.
 */
object ZeroXDeviceIqEngine {

    suspend fun collectAndEvaluate(
        context: Context,
        forceHardwareRefresh: Boolean = false,
        statsOverride: DeviceStats? = null,
        cpuSnapshotOverride: CpuTelemetrySnapshot? = null
    ): DeviceIqReport = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val profile = DeviceCapabilityProbe.probe(appContext, force = forceHardwareRefresh)
        val stats = statsOverride ?: DeviceMonitor.getDeviceStatsCached(
            context = appContext,
            maxAgeMs = 2000L,
            includeThermalHeadroom = true
        )
        val cpuSnapshot = cpuSnapshotOverride ?: CpuTelemetryEngine.collectSnapshot(appContext, stats)
        val thermalSnapshot = ThermalMonitor.getThermalSnapshot(appContext)
        val displayDiag = try {
            DeviceDiagnosticsEngine.analyzeDisplay(appContext)
        } catch (_: Exception) {
            null
        }
        val securityPatch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Build.VERSION.SECURITY_PATCH.orEmpty().ifBlank { "Unavailable" }
        } else {
            "N/A (API < 23)"
        }

        evaluate(
            profile = profile,
            stats = stats,
            cpuSnapshot = cpuSnapshot,
            thermalSnapshot = thermalSnapshot,
            displayDiag = displayDiag,
            storageDiag = null,
            isBatterySaverOn = stats.isPowerSaveMode,
            securityPatch = securityPatch,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            model = Build.MODEL.orEmpty()
        )
    }

    /**
     * Hardware-anchored deterministic classifier shared between [DeviceCapabilityProbe]
     * and [ZeroXDeviceIqEngine].
     *
     * Rules:
     * - RAM, CPU core count, or high refresh rate NEVER promote an Entry or Unknown GPU to HIGH_PERFORMANCE.
     * - Unverified / virtualized / failed GPU probes remain capped below HIGH_PERFORMANCE (typically UNKNOWN or BALANCED/LOW_END).
     * - Low-RAM devices (`isLowRamDevice` or `totalRamGb <= 3.5f`) cannot reach HIGH_PERFORMANCE.
     */
    internal fun classifyHardwareProfile(
        ram: RamCapability,
        cpu: CpuCapability,
        gpu: GpuCapability,
        display: DisplayCapability,
        thermal: ThermalCapability
    ): HardwareClassificationResult {
        val reasons = mutableListOf<String>()
        var signalsMeasured = 0
        val totalSignalWeight = 6

        // 1. RAM hardware baseline (0..20)
        val ramPoints = when {
            ram.totalRamGb <= 0f -> 0
            ram.isLowRamDevice || ram.totalRamGb < 3.0f -> 6
            ram.totalRamGb < 4.5f -> 10
            ram.totalRamGb < 6.0f -> 13
            ram.totalRamGb < 8.0f -> 16
            else -> 20
        }
        if (ram.totalRamGb > 0f) {
            signalsMeasured++
            reasons.add(
                String.format(
                    Locale.US,
                    "RAM: %.1f GB total (%s)",
                    ram.totalRamGb,
                    if (ram.isLowRamDevice) "Android Go / Low-RAM" else "Standard memory class ${ram.memoryClassMb}MB"
                )
            )
        } else {
            reasons.add("RAM: Total capacity unreadable from ActivityManager")
        }

        // 2. GPU family & verified tier (0..35)
        val gpuVerified = gpu.isProbeSuccess && gpu.gpuTier != GpuPerformanceTier.UNKNOWN
        val gpuPoints = when (gpu.gpuTier) {
            GpuPerformanceTier.FLAGSHIP -> 35
            GpuPerformanceTier.HIGH_END -> 29
            GpuPerformanceTier.MID_RANGE -> 20
            GpuPerformanceTier.ENTRY -> 9
            GpuPerformanceTier.UNKNOWN -> if (gpu.isProbeSuccess) 11 else 0
        }
        if (gpu.isProbeSuccess) {
            signalsMeasured++
            val rendererName = gpu.glRenderer?.takeIf { it.isNotBlank() } ?: "Unspecified GLES Renderer"
            reasons.add("GPU: $rendererName (${gpu.gpuFamily.displayName}, ${gpu.gpuTier.displayName})")
        } else {
            reasons.add("GPU: GLES hardware probe incomplete (${gpu.probeError ?: "offscreen context unavailable"})")
        }

        // 3. CPU & SoC architecture (0..20)
        val is64Bit = cpu.supportedAbis.any { it.contains("64") }
        val baseCpuPoints = when {
            cpu.availableProcessors >= 8 && is64Bit -> 14
            cpu.availableProcessors >= 6 && is64Bit -> 11
            cpu.availableProcessors >= 4 -> 7
            else -> 4
        }
        val clockBonus = when {
            (cpu.peakReadableMaxMhz ?: 0) >= 2850 -> 6
            (cpu.peakReadableMaxMhz ?: 0) >= 2300 -> 4
            (cpu.peakReadableMaxMhz ?: 0) >= 1800 -> 2
            else -> if (cpu.cpuFrequencyInfoAvailable) 2 else 1
        }
        val cpuPoints = (baseCpuPoints + clockBonus).coerceAtMost(20)
        if (cpu.availableProcessors > 0) {
            signalsMeasured++
            val clockText = cpu.peakReadableMaxMhz?.let { " · peak readable ${it} MHz" }
                ?: if (cpu.cpuFrequencyInfoAvailable) " · cpufreq readable" else " · cpufreq blocked/unexposed"
            reasons.add("CPU/SoC: ${cpu.socManufacturer} ${cpu.socModel} (${cpu.availableProcessors} cores, ${if (is64Bit) "64-bit" else "32-bit"}$clockText)")
        }

        // 4. Vulkan capability (0..10)
        val vulkanPoints = when {
            gpu.vulkanLevelInt != null && gpu.vulkanLevelInt >= 1 -> 10
            gpu.isVulkanSupported -> 7
            else -> 1
        }
        if (gpu.isVulkanSupported) {
            signalsMeasured++
            reasons.add("Vulkan: ${gpu.vulkanHardwareLevel}")
        } else {
            reasons.add("Vulkan: ${gpu.vulkanHardwareLevel}")
        }

        // 5. Display refresh capability (0..8)
        val peakHz = maxOf(display.currentRefreshRateHz, display.maxRefreshRateHz)
        val displayPoints = when {
            peakHz >= 120f -> 8
            peakHz >= 90f -> 6
            else -> 4
        }
        if (display.resolutionPx != "Unknown") {
            signalsMeasured++
        }
        reasons.add(String.format(Locale.US, "Display: Max %.0f Hz · %s (Panel Hz does not equal game FPS)", peakHz, display.resolutionPx))

        // 6. Thermal API capability (0..7) — hardware capability only, not transient heat
        val thermalPoints = when {
            thermal.isThermalHeadroomSupported -> 7
            thermal.currentThermalStatus >= 0 -> 5
            else -> 3
        }
        if (thermal.currentThermalStatus >= 0 || thermal.isThermalHeadroomSupported) {
            signalsMeasured++
        }

        val hardwareScore = (ramPoints + gpuPoints + cpuPoints + vulkanPoints + displayPoints + thermalPoints).coerceIn(10, 100)

        // Hard fallacy guards against promoting weak/unverified GPUs or low-RAM hardware
        val highEndEligible = gpuVerified &&
            (gpu.gpuTier == GpuPerformanceTier.FLAGSHIP || gpu.gpuTier == GpuPerformanceTier.HIGH_END) &&
            ram.totalRamGb >= 5.5f &&
            !ram.isLowRamDevice &&
            is64Bit &&
            hardwareScore >= 74

        val tier = when {
            !gpu.isProbeSuccess && ram.totalRamGb <= 0f -> CapabilityTier.UNKNOWN
            !gpuVerified && ram.totalRamGb <= 0f -> CapabilityTier.UNKNOWN
            !gpuVerified && gpu.gpuFamily == GpuFamily.UNKNOWN && !gpu.isProbeSuccess -> CapabilityTier.UNKNOWN
            highEndEligible -> CapabilityTier.HIGH_PERFORMANCE
            ram.isLowRamDevice || (ram.totalRamGb in 0.1f..3.6f) || gpu.gpuTier == GpuPerformanceTier.ENTRY -> {
                if (gpu.gpuTier == GpuPerformanceTier.ENTRY && ram.totalRamGb >= 5.5f && !ram.isLowRamDevice) {
                    reasons.add("Guard applied: High RAM/cores cannot offset Entry-tier GPU rendering limits (capped at Balanced).")
                    CapabilityTier.BALANCED
                } else {
                    CapabilityTier.LOW_END
                }
            }
            !gpuVerified && ram.totalRamGb >= 6.0f -> {
                reasons.add("Guard applied: GPU hardware tier is unverified (${gpu.glRenderer ?: "unknown"}), so tier is capped at Balanced.")
                CapabilityTier.BALANCED
            }
            !gpuVerified -> CapabilityTier.UNKNOWN
            hardwareScore >= 46 -> CapabilityTier.BALANCED
            else -> CapabilityTier.LOW_END
        }

        val baseConfidence = ((signalsMeasured.toFloat() / totalSignalWeight.toFloat()) * 68f).roundToInt() +
            (if (gpuVerified) 20 else 4) +
            (if (cpu.cpuFrequencyInfoAvailable) 8 else 0) +
            (if (thermal.isThermalHeadroomSupported) 3 else 0)

        val confidencePercent = baseConfidence.coerceIn(22, 99)

        return HardwareClassificationResult(
            tier = tier,
            hardwareIqScore = hardwareScore,
            confidencePercent = confidencePercent,
            reasons = reasons,
            gpuVerified = gpuVerified
        )
    }

    fun evaluate(
        profile: DeviceCapabilityProfile,
        stats: DeviceStats,
        cpuSnapshot: CpuTelemetrySnapshot? = null,
        thermalSnapshot: ThermalSnapshot? = null,
        displayDiag: DisplayDiagnosticData? = null,
        storageDiag: StorageDiagnosticData? = null,
        isBatterySaverOn: Boolean = stats.isPowerSaveMode,
        securityPatch: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Build.VERSION.SECURITY_PATCH.orEmpty() else "N/A",
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty(),
        model: String = Build.MODEL.orEmpty()
    ): DeviceIqReport {
        val classification = classifyHardwareProfile(
            ram = profile.ram,
            cpu = profile.cpu,
            gpu = profile.gpu,
            display = profile.display,
            thermal = profile.thermal
        )

        val ramIntel = buildRamIntelligence(profile.ram, stats)
        val cpuIntel = buildCpuSocIntelligence(profile.cpu, cpuSnapshot, stats)
        val gpuIntel = buildGpuIntelligence(profile.gpu)
        val vulkanIntel = buildVulkanIntelligence(profile.gpu)
        val displayIntel = buildDisplayIntelligence(profile.display, displayDiag)
        val storageIntel = buildStorageIntelligence(stats, storageDiag)
        val thermalIntel = buildThermalIntelligence(profile.thermal, stats, thermalSnapshot)
        val platformIntel = buildPlatformOemIntelligence(
            stats = stats,
            oemApps = profile.oemGamingApps,
            isBatterySaverOn = isBatterySaverOn,
            securityPatch = securityPatch,
            manufacturer = manufacturer,
            brand = brand,
            model = model
        )

        val runtimeSummary = computeRuntimeConditions(
            ramIntel = ramIntel,
            storageIntel = storageIntel,
            thermalIntel = thermalIntel,
            isBatterySaverOn = isBatterySaverOn
        )
        val runtimeReadinessScore = (classification.hardwareIqScore - runtimeSummary.penaltyPoints).coerceIn(5, 100)

        val strengths = buildList {
            if (gpuIntel.gpuTier == GpuPerformanceTier.FLAGSHIP || gpuIntel.gpuTier == GpuPerformanceTier.HIGH_END) {
                add("${gpuIntel.gpuTier.displayName} GPU (${gpuIntel.glRenderer ?: gpuIntel.gpuFamily.displayName}) handles demanding 3D shaders and high resolutions.")
            }
            if (ramIntel.totalRamGb >= 8f && !ramIntel.isLowRamDevice) {
                add("${String.format(Locale.US, "%.1f", ramIntel.totalRamGb)} GB physical RAM provides ample room for active games and background OS services.")
            }
            if (cpuIntel.is64Bit && cpuIntel.logicalCores >= 8) {
                val maxText = cpuIntel.peakReadableMaxMhz?.let { " up to $it MHz" } ?: ""
                add("64-bit ${cpuIntel.logicalCores}-core CPU architecture$maxText supports modern 64-bit game engines.")
            }
            if (vulkanIntel.isSupported && (vulkanIntel.hardwareLevel ?: 0) >= 1) {
                add("Full Vulkan Hardware Level 1 support (${vulkanIntel.versionFormatted ?: "supported"}) for lower-overhead modern renderers.")
            } else if (vulkanIntel.isSupported) {
                add("Vulkan graphics API supported (${vulkanIntel.statusLabel}).")
            }
            if (displayIntel.maxRefreshRateHz >= 90f) {
                add("${displayIntel.maxRefreshRateHz.toInt()} Hz display capability can present high-refresh frames when a game engine sustains high FPS.")
            }
            if (storageIntel.availableStorageGb >= 15f) {
                add("Healthy internal storage headroom (${String.format(Locale.US, "%.1f", storageIntel.availableStorageGb)} GB free).")
            }
            if (thermalIntel.thermalStatusCode == PowerManager.THERMAL_STATUS_NONE) {
                add("Thermal state is currently Normal with no OS-reported throttling.")
            }
        }

        val bottlenecks = buildList {
            if (ramIntel.isLowRamDevice || (ramIntel.totalRamGb in 0.1f..3.6f)) {
                add("Limited physical RAM (${String.format(Locale.US, "%.1f", ramIntel.totalRamGb)} GB): OS aggressively trims background processes and HUD services under memory pressure.")
            }
            if (ramIntel.isLowMemory || ramIntel.memoryUsagePercent >= 85) {
                add("High current memory pressure (${String.format(Locale.US, "%.1f", ramIntel.availableRamGb)} GB currently free / ${ramIntel.memoryUsagePercent}% used).")
            }
            if (gpuIntel.gpuTier == GpuPerformanceTier.ENTRY) {
                add("Entry-tier GPU (${gpuIntel.glRenderer ?: gpuIntel.gpuFamily.displayName}) limits complex shaders, shadows, and high render resolution regardless of RAM size.")
            } else if (!gpuIntel.isProbeSuccess || gpuIntel.gpuTier == GpuPerformanceTier.UNKNOWN) {
                add("GPU tier could not be definitively verified (${gpuIntel.glRenderer ?: gpuIntel.probeError ?: "unknown renderer"}); graphics ceiling remains conservative.")
            }
            if (!cpuIntel.is64Bit) {
                add("32-bit ABI environment limits modern 64-bit native game builds.")
            }
            if (!vulkanIntel.isSupported) {
                add("Vulkan API is not supported on this hardware/SDK; games run on OpenGL ES only.")
            }
            if (storageIntel.lowStorageRisk) {
                add("Low available storage (${String.format(Locale.US, "%.1f", storageIntel.availableStorageGb)} GB free, ${storageIntel.usagePercent}% full) increases asset streaming and patch stutter risk.")
            }
            if (thermalIntel.thermalStatusCode >= PowerManager.THERMAL_STATUS_MODERATE) {
                add("Active OS thermal pressure (${thermalIntel.thermalStatusLabel}) may reduce CPU/GPU boost clocks.")
            }
            if (isBatterySaverOn) {
                add("Android Battery Saver is active, throttling background scheduling and reducing sustained peak performance.")
            }
        }

        val unavailableSignals = buildList {
            if (!cpuIntel.cpuFrequencyInfoAvailable) {
                add("Live CPU cluster frequencies (${cpuIntel.frequencyAccessStatus.label}): kernel/SELinux restricts cpufreq sysfs reads on this build.")
            }
            add("Per-app & system CPU utilization: isolated by Android 8+ SELinux (/proc/stat blocked without root).")
            if (!cpuIntel.adpfHeadroomSupported) {
                add("ADPF CPU Headroom: requires Android 16 (API 36) SystemHealthManager HAL support.")
            }
            if (!gpuIntel.isProbeSuccess) {
                add("OpenGL ES Renderer string: ${gpuIntel.probeError ?: "offscreen EGL probe unavailable"}.")
            }
            if (!thermalIntel.isEventDrivenSupported) {
                add("OS Thermal Status events: requires Android 10 (API 29+); falling back to battery sensor cues.")
            } else if (!thermalIntel.isThermalHeadroomSupported) {
                add("Predictive Thermal Headroom forecast: unavailable on this Android HAL / SDK.")
            }
            if (thermalIntel.batteryTempC <= 0f) {
                add("Battery thermistor temperature unavailable in current environment.")
            }
        }

        val recommendations = buildRecommendations(
            tier = classification.tier,
            ram = ramIntel,
            cpu = cpuIntel,
            gpu = gpuIntel,
            vulkan = vulkanIntel,
            display = displayIntel,
            storage = storageIntel,
            thermal = thermalIntel,
            platformOem = platformIntel
        )

        val resolvedModel = buildString {
            val cleanMfg = manufacturer.trim().replaceFirstChar { it.uppercase() }
            val cleanModel = model.trim()
            if (cleanMfg.isNotBlank() && !cleanModel.startsWith(cleanMfg, ignoreCase = true)) {
                append(cleanMfg).append(" ")
            }
            append(cleanModel.ifBlank { stats.deviceModel })
        }.trim()

        return DeviceIqReport(
            deviceModel = resolvedModel,
            buildFingerprint = profile.buildFingerprint,
            evaluatedAtMs = System.currentTimeMillis(),
            tier = classification.tier,
            hardwareIqScore = classification.hardwareIqScore,
            runtimeReadinessScore = runtimeReadinessScore,
            confidencePercent = classification.confidencePercent,
            classificationReasons = classification.reasons,
            strengths = strengths,
            bottlenecks = bottlenecks,
            unavailableSignals = unavailableSignals,
            runtimeConditionSummary = runtimeSummary,
            ram = ramIntel,
            cpu = cpuIntel,
            gpu = gpuIntel,
            vulkan = vulkanIntel,
            display = displayIntel,
            storage = storageIntel,
            thermal = thermalIntel,
            platformOem = platformIntel,
            recommendations = recommendations,
            capabilityProfile = profile
        )
    }

    private fun buildRamIntelligence(ram: RamCapability, stats: DeviceStats): RamIntelligence {
        val total = if (ram.totalRamGb > 0f) ram.totalRamGb else stats.totalMemoryGb
        val avail = if (ram.availableRamGb > 0f) ram.availableRamGb else stats.availableMemoryGb
        val usagePct = if (total > 0f) {
            (((total - avail) / total) * 100f).roundToInt().coerceIn(0, 100)
        } else {
            stats.memoryUsagePercent
        }
        val isLowMemNow = ram.isLowMemory || stats.isLowMemory || (total > 0f && avail < 0.9f)
        val pressure = when {
            total <= 0f -> "Unknown"
            isLowMemNow || usagePct >= 88 -> "High Pressure"
            usagePct >= 72 || avail < 1.8f -> "Moderate Pressure"
            else -> "Healthy Headroom"
        }
        val workloadAdvice = when {
            ram.isLowRamDevice || total in 0.1f..3.6f ->
                "Low-RAM profile: close heavy background apps before launching 3D games and use minimal HUD polling or No-HUD mode."
            avail < 1.8f ->
                "Moderate/high active usage: avoid keeping browsers or video streams open while gaming."
            else ->
                "Sufficient headroom for foreground gaming plus lightweight telemetry overlay."
        }
        val availability = if (total <= 0f) CapabilityAvailability.NOT_MEASURABLE else CapabilityAvailability.AVAILABLE
        return RamIntelligence(
            totalRamGb = total,
            availableRamGb = avail,
            memoryUsagePercent = usagePct,
            memoryClassMb = ram.memoryClassMb,
            largeMemoryClassMb = ram.largeMemoryClassMb,
            isLowMemory = isLowMemNow,
            isLowRamDevice = ram.isLowRamDevice,
            pressureClassification = pressure,
            backgroundWorkloadAdvice = workloadAdvice,
            honestNote = "RAM capacity prevents background app kills and stutters during asset swaps, but total/free RAM does not raise GPU shader speed or FPS ceiling.",
            availability = availability
        )
    }

    private fun buildCpuSocIntelligence(
        cpu: CpuCapability,
        snapshot: CpuTelemetrySnapshot?,
        stats: DeviceStats
    ): CpuSocIntelligence {
        val is64Bit = cpu.supportedAbis.any { it.contains("64") }
        val freqAvail = cpu.cpuFrequencyInfoAvailable ||
            (snapshot?.frequencySection?.measurementKind == MeasurementKind.MEASURED)
        val liveClusterNotes = snapshot?.frequencySection?.clusters?.map { "${it.label}: ${it.statusNote}" }
            ?.takeIf { it.isNotEmpty() }
            ?: cpu.clustersSummary

        val adpfSupported = snapshot?.headroomSection?.isApiSupported ?: cpu.adpfHeadroomSupported
        val adpfPercent = snapshot?.headroomSection?.headroomPercent ?: cpu.adpfHeadroomPercent
        val freqStatus = snapshot?.capabilityState?.frequencyAccessStatus ?: cpu.frequencyAccessStatus

        val availability = when {
            freqAvail && adpfSupported -> CapabilityAvailability.AVAILABLE
            freqAvail || cpu.availableProcessors > 0 -> CapabilityAvailability.LIMITED
            else -> CapabilityAvailability.NOT_MEASURABLE
        }

        val honestNote = buildString {
            append("Android 8+ SELinux blocks cross-app & per-core /proc/stat CPU load without root. ")
            if (freqAvail) {
                append("Cluster topology and readable cpufreq nodes are reported directly from sysfs.")
            } else {
                append("cpufreq clock files are restricted (${freqStatus.label}), so ZeroX Boost does not guess MHz.")
            }
        }

        return CpuSocIntelligence(
            socManufacturer = cpu.socManufacturer,
            socModel = cpu.socModel,
            cpuHardware = cpu.cpuHardware.ifBlank { stats.cpuModel },
            cpuBoard = cpu.cpuBoard.ifBlank { stats.cpuBoard },
            supportedAbis = cpu.supportedAbis,
            is64Bit = is64Bit,
            logicalCores = cpu.availableProcessors,
            onlineCores = snapshot?.onlineCoreCount?.takeIf { it > 0 } ?: cpu.availableProcessors,
            clustersSummary = liveClusterNotes,
            cpuFrequencyInfoAvailable = freqAvail,
            frequencyAccessStatus = freqStatus,
            peakReadableMaxMhz = cpu.peakReadableMaxMhz,
            adpfHeadroomSupported = adpfSupported,
            adpfHeadroomPercent = adpfPercent,
            perCoreUtilizationNote = snapshot?.utilizationSection?.restrictionReason
                ?: "Per-core /proc/stat utilization is isolated on Android 8+ without root.",
            honestNote = honestNote,
            availability = availability
        )
    }

    private fun buildGpuIntelligence(gpu: GpuCapability): GpuIntelligence {
        val availability = when {
            !gpu.isProbeSuccess -> CapabilityAvailability.NOT_MEASURABLE
            gpu.gpuTier == GpuPerformanceTier.UNKNOWN -> CapabilityAvailability.LIMITED
            else -> CapabilityAvailability.AVAILABLE
        }
        val honestNote = when {
            !gpu.isProbeSuccess -> "Offscreen EGL query failed (${gpu.probeError ?: "unknown error"}). OpenGL ES version and GPU model could not be verified."
            gpu.gpuFamily == GpuFamily.EMULATOR_OR_SOFTWARE -> "Software or virtualized GPU detected; real mobile SoC gaming performance does not apply."
            gpu.gpuTier == GpuPerformanceTier.UNKNOWN -> "OpenGL ES context succeeded, but renderer tier (${gpu.glRenderer ?: "unknown"}) is unmapped and kept conservative."
            else -> "Measured via offscreen EGL14/GLES20 context. Live GPU clock frequency and % utilization require vendor kernel privileges and are not readable by standard apps."
        }
        return GpuIntelligence(
            glRenderer = gpu.glRenderer,
            glVendor = gpu.glVendor,
            glVersion = gpu.glVersion,
            gpuFamily = gpu.gpuFamily,
            gpuTier = gpu.gpuTier,
            isProbeSuccess = gpu.isProbeSuccess,
            probeError = gpu.probeError,
            honestNote = honestNote,
            availability = availability
        )
    }

    private fun buildVulkanIntelligence(gpu: GpuCapability): VulkanIntelligence {
        val levelLabel = when (gpu.vulkanLevelInt) {
            1 -> "Level 1 (Full Hardware)"
            0 -> "Level 0 (Baseline Hardware)"
            else -> if (gpu.isVulkanSupported) "Supported" else "Not Supported"
        }
        val availability = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.N && !gpu.isVulkanSupported -> CapabilityAvailability.UNSUPPORTED
            gpu.isVulkanSupported -> CapabilityAvailability.AVAILABLE
            gpu.vulkanHardwareLevel.contains("Not Measurable", ignoreCase = true) -> CapabilityAvailability.NOT_MEASURABLE
            else -> CapabilityAvailability.UNSUPPORTED
        }
        val honestNote = if (gpu.isVulkanSupported) {
            "Verified via Android PackageManager system Vulkan hardware features (not inferred from OpenGL ES)."
        } else {
            "PackageManager reports no hardware Vulkan feature on this device/SDK; games use OpenGL ES."
        }
        return VulkanIntelligence(
            isSupported = gpu.isVulkanSupported,
            hardwareLevel = gpu.vulkanLevelInt,
            hardwareLevelLabel = levelLabel,
            versionFormatted = gpu.vulkanVersionText,
            hardwareVersionCode = null,
            statusLabel = gpu.vulkanHardwareLevel,
            honestNote = honestNote,
            availability = availability
        )
    }

    private fun buildDisplayIntelligence(
        display: DisplayCapability,
        diag: DisplayDiagnosticData?
    ): DisplayIntelligence {
        val availability = if (display.resolutionPx != "Unknown" && display.currentRefreshRateHz > 0f) {
            CapabilityAvailability.AVAILABLE
        } else {
            CapabilityAvailability.LIMITED
        }
        return DisplayIntelligence(
            currentRefreshRateHz = display.currentRefreshRateHz,
            maxRefreshRateHz = maxOf(display.currentRefreshRateHz, display.maxRefreshRateHz),
            supportedRefreshRates = display.supportedRefreshRates,
            resolutionPx = diag?.resolutionPx ?: display.resolutionPx,
            densityDpi = diag?.densityDpi,
            densityCategory = diag?.densityCategory,
            hdrSupported = display.hdrSupported || (diag?.isHdrSupported == true),
            hdrTypes = display.hdrTypes.ifEmpty {
                diag?.hdrTypes?.takeIf { display.hdrSupported }?.split(",")?.map { it.trim() }.orEmpty()
            },
            wideColorGamut = display.wideColorGamut || (diag?.isWideColorGamut == true),
            honestNote = "Display refresh rate (Hz) is only the screen's scan ceiling. A 120 Hz panel cannot make a game render above the GPU/game's FPS limit.",
            availability = availability
        )
    }

    private fun buildStorageIntelligence(
        stats: DeviceStats,
        storageDiag: StorageDiagnosticData?
    ): StorageIntelligence {
        val total = storageDiag?.totalInternalGb ?: stats.totalStorageGb
        val avail = storageDiag?.availableInternalGb ?: stats.availableStorageGb
        val used = storageDiag?.usedInternalGb ?: (total - avail).coerceAtLeast(0f)
        val pct = storageDiag?.usagePercent ?: stats.storageUsagePercent

        val lowRisk = (total > 0f && (pct >= 88 || avail < 4.0f))
        val headroom = when {
            total <= 0f -> "Unknown"
            pct >= 92 || avail < 2.5f -> "Critical Low Space"
            lowRisk -> "Tight Headroom"
            pct >= 75 -> "Moderate Space"
            else -> "Healthy Space"
        }
        val availability = if (total > 0f) CapabilityAvailability.AVAILABLE else CapabilityAvailability.NOT_MEASURABLE
        return StorageIntelligence(
            totalStorageGb = total,
            availableStorageGb = avail,
            usedStorageGb = used,
            usagePercent = pct,
            headroomCategory = headroom,
            lowStorageRisk = lowRisk,
            appFootprintFormatted = storageDiag?.totalAppFootprintFormatted,
            honestNote = "Measured on Android /data partition via StatFs. Standard Android apps cannot measure raw UFS/eMMC read/write bandwidth without dedicated local I/O benchmarks.",
            availability = availability
        )
    }

    private fun buildThermalIntelligence(
        thermalCap: ThermalCapability,
        stats: DeviceStats,
        snapshot: ThermalSnapshot?
    ): ThermalIntelligence {
        val statusCode = snapshot?.thermalStatusCode ?: thermalCap.currentThermalStatus
        val statusLabel = snapshot?.thermalStatusLabel?.takeIf { it.isNotBlank() }
            ?: thermalCap.currentThermalStatusLabel
        val eventDriven = snapshot?.isEventDrivenSupported ?: (statusCode >= 0)
        val headroom = snapshot?.thermalHeadroom ?: thermalCap.thermalHeadroom
        val headroomSupported = snapshot?.isThermalHeadroomSupported ?: thermalCap.isThermalHeadroomSupported
        val batteryTemp = snapshot?.batteryTemperatureC ?: stats.batteryTemperatureC
        val batteryTrend = snapshot?.batteryTrend ?: BatteryTemperatureTrend.UNKNOWN
        val isFallback = snapshot?.isBatteryTempFallback ?: (!eventDriven && !headroomSupported)

        val availability = when {
            eventDriven && headroomSupported -> CapabilityAvailability.AVAILABLE
            eventDriven || batteryTemp > 0f -> CapabilityAvailability.LIMITED
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> CapabilityAvailability.UNSUPPORTED
            else -> CapabilityAvailability.NOT_MEASURABLE
        }

        val honestNote = when {
            eventDriven && headroomSupported ->
                "PowerManager thermal status + predictive thermal headroom are readable. Battery sensor (${String.format(Locale.US, "%.1f", batteryTemp)}°C) is not direct SoC silicon temperature."
            eventDriven ->
                "Event-driven OS thermal status is active; predictive thermal headroom API is unavailable on this HAL. Battery thermistor temperature reflects chassis/battery heat, not CPU/GPU junction temp."
            batteryTemp > 0f ->
                "Android 10+ PowerManager thermal status is unavailable; battery thermistor (${String.format(Locale.US, "%.1f", batteryTemp)}°C) provides chassis thermal trend only."
            else ->
                "OS thermal status and battery temperature sensors are unavailable on this device/runtime."
        }

        return ThermalIntelligence(
            thermalStatusCode = statusCode,
            thermalStatusLabel = statusLabel,
            isEventDrivenSupported = eventDriven,
            thermalHeadroom = headroom,
            isThermalHeadroomSupported = headroomSupported,
            thermalThresholds = snapshot?.thermalThresholds ?: thermalCap.thermalThresholds,
            batteryTempC = batteryTemp,
            batteryTrend = batteryTrend,
            isBatteryTempFallback = isFallback,
            supportState = thermalCap.supportState,
            honestNote = honestNote,
            availability = availability
        )
    }

    private fun buildPlatformOemIntelligence(
        stats: DeviceStats,
        oemApps: List<OemGamingFeature>,
        isBatterySaverOn: Boolean,
        securityPatch: String,
        manufacturer: String,
        brand: String,
        model: String
    ): PlatformOemIntelligence {
        val availableOems = oemApps.filter { it.isAvailable }
        val cleanMfg = manufacturer.ifBlank { Build.MANUFACTURER.orEmpty() }
        val cleanBrand = brand.ifBlank { Build.BRAND.orEmpty() }
        val cleanModel = model.ifBlank { stats.deviceModel }

        val oemNote = if (availableOems.isNotEmpty()) {
            "Detected manufacturer gaming hub(s): ${availableOems.joinToString { it.name }}. OEM hubs hold privileged system controls that third-party apps cannot alter."
        } else {
            "No visible OEM gaming hub package detected via manifest <queries>. Standard Android APIs are active without root or QUERY_ALL_PACKAGES."
        }

        return PlatformOemIntelligence(
            manufacturer = cleanMfg.ifBlank { "Unknown" },
            brand = cleanBrand.ifBlank { cleanMfg.ifBlank { "Unknown" } },
            deviceModel = cleanModel,
            androidVersion = stats.androidVersion.ifBlank { Build.VERSION.RELEASE.orEmpty() },
            sdkInt = stats.sdkInt,
            securityPatch = securityPatch.ifBlank { "Unavailable" },
            isPowerSaveMode = isBatterySaverOn,
            detectedOemApps = oemApps,
            availableOemCount = availableOems.size,
            honestNote = oemNote,
            availability = CapabilityAvailability.AVAILABLE
        )
    }

    private fun computeRuntimeConditions(
        ramIntel: RamIntelligence,
        storageIntel: StorageIntelligence,
        thermalIntel: ThermalIntelligence,
        isBatterySaverOn: Boolean
    ): RuntimeConditionSummary {
        val notes = mutableListOf<String>()
        var penalty = 0

        val isThrottling = thermalIntel.thermalStatusCode >= PowerManager.THERMAL_STATUS_SEVERE
        val isElevated = thermalIntel.thermalStatusCode in PowerManager.THERMAL_STATUS_LIGHT..PowerManager.THERMAL_STATUS_MODERATE ||
            thermalIntel.batteryTempC >= 40.0f

        if (isThrottling) {
            penalty += 22
            notes.add("Runtime thermal throttling active (${thermalIntel.thermalStatusLabel}) — temporarily lowers sustained FPS readiness.")
        } else if (isElevated) {
            penalty += 10
            notes.add("Runtime thermal warmth (${thermalIntel.thermalStatusLabel}) — monitor heat on long sessions.")
        }

        if (isBatterySaverOn) {
            penalty += 14
            notes.add("Battery Saver is currently ON — Android limits CPU scheduling & frame pacing.")
        }

        if (ramIntel.isLowMemory || ramIntel.memoryUsagePercent >= 88) {
            penalty += 12
            notes.add("Runtime memory pressure is high (${String.format(Locale.US, "%.1f", ramIntel.availableRamGb)} GB currently free).")
        }

        if (storageIntel.lowStorageRisk) {
            penalty += 8
            notes.add("Low free storage (${String.format(Locale.US, "%.1f", storageIntel.availableStorageGb)} GB available).")
        }

        if (notes.isEmpty()) {
            notes.add("Runtime conditions look clean: normal thermals, Battery Saver off, and healthy memory headroom.")
        }

        return RuntimeConditionSummary(
            conditionNotes = notes,
            penaltyPoints = penalty,
            isBatterySaverOn = isBatterySaverOn,
            isThermallyThrottling = isThrottling,
            isThermalElevated = isElevated,
            isLowMemoryNow = ramIntel.isLowMemory,
            isLowStorageNow = storageIntel.lowStorageRisk
        )
    }

    private fun buildRecommendations(
        tier: CapabilityTier,
        ram: RamIntelligence,
        cpu: CpuSocIntelligence,
        gpu: GpuIntelligence,
        vulkan: VulkanIntelligence,
        display: DisplayIntelligence,
        storage: StorageIntelligence,
        thermal: ThermalIntelligence,
        platformOem: PlatformOemIntelligence
    ): List<DeviceIqRecommendation> {
        val recs = mutableListOf<DeviceIqRecommendation>()

        if (thermal.thermalStatusCode >= PowerManager.THERMAL_STATUS_MODERATE || thermal.batteryTempC >= 40f) {
            recs.add(
                DeviceIqRecommendation(
                    id = "rec_thermal_cool",
                    title = "Reduce Thermal Load Before Ranked Play",
                    detail = "Pause fast charging while gaming, remove thick cases, and lower in-game shadow/post-processing quality so boost clocks remain steady.",
                    domain = "Thermal",
                    priority = "High"
                )
            )
        }
        if (platformOem.isPowerSaveMode) {
            recs.add(
                DeviceIqRecommendation(
                    id = "rec_battery_saver",
                    title = "Disable Android Battery Saver While Gaming",
                    detail = "Battery Saver throttles CPU boost and background scheduling. Turn it off in Android Quick Settings for smoother frame pacing.",
                    domain = "Platform",
                    priority = "High"
                )
            )
        }
        if (ram.isLowRamDevice || ram.isLowMemory || ram.totalRamGb in 0.1f..4.2f) {
            recs.add(
                DeviceIqRecommendation(
                    id = "rec_low_ram",
                    title = "Minimize Background Memory & Use No-HUD Mode",
                    detail = "With ${String.format(Locale.US, "%.1f", ram.totalRamGb)} GB total RAM (${String.format(Locale.US, "%.1f", ram.availableRamGb)} GB free), close media apps before launching games and enable No-HUD mode for minimal overlay overhead.",
                    domain = "RAM",
                    priority = "High"
                )
            )
        }
        if (storage.lowStorageRisk) {
            recs.add(
                DeviceIqRecommendation(
                    id = "rec_storage_space",
                    title = "Free Up Internal Storage Space",
                    detail = "Only ${String.format(Locale.US, "%.1f", storage.availableStorageGb)} GB free (${storage.usagePercent}% used). Keep at least 5–10 GB clear via Android Settings > Storage to avoid shader cache and texture streaming stutters.",
                    domain = "Storage",
                    priority = "Medium"
                )
            )
        }
        if (gpu.gpuTier == GpuPerformanceTier.ENTRY || tier == CapabilityTier.LOW_END) {
            recs.add(
                DeviceIqRecommendation(
                    id = "rec_gpu_preset",
                    title = "Target Smoothness Over Ultra Graphics",
                    detail = "Hardware favors Smooth/Low graphics preset and stable 30–60 FPS pacing instead of Ultra textures or 4x MSAA.",
                    domain = "GPU",
                    priority = "Medium"
                )
            )
        }
        if (display.maxRefreshRateHz >= 90f && display.currentRefreshRateHz < display.maxRefreshRateHz && thermal.thermalStatusCode <= PowerManager.THERMAL_STATUS_LIGHT) {
            recs.add(
                DeviceIqRecommendation(
                    id = "rec_refresh_rate",
                    title = "High-Refresh Panel Available (${display.maxRefreshRateHz.toInt()} Hz)",
                    detail = "Panel supports up to ${display.maxRefreshRateHz.toInt()} Hz (currently ${display.currentRefreshRateHz.toInt()} Hz). Enable high refresh rate in Android Display settings only for games whose GPU ceiling supports >60 FPS.",
                    domain = "Display",
                    priority = "Info"
                )
            )
        }
        if (vulkan.isSupported) {
            recs.add(
                DeviceIqRecommendation(
                    id = "rec_vulkan_api",
                    title = "Vulkan Supported (${vulkan.hardwareLevelLabel})",
                    detail = "When a game offers a Vulkan vs OpenGL ES toggle, test Vulkan first—hardware supports ${vulkan.versionFormatted ?: "Vulkan"}, which can reduce CPU draw-call overhead.",
                    domain = "Vulkan",
                    priority = "Info"
                )
            )
        }
        if (platformOem.availableOemCount > 0) {
            val hubNames = platformOem.detectedOemApps.filter { it.isAvailable }.joinToString { it.name }
            recs.add(
                DeviceIqRecommendation(
                    id = "rec_oem_hub",
                    title = "Pair With Installed OEM Gaming Hub",
                    detail = "Detected $hubNames. Use your manufacturer hub alongside ZeroX Boost for firmware-level touch sampling or performance mode toggles.",
                    domain = "OEM",
                    priority = "Info"
                )
            )
        }
        if (recs.isEmpty()) {
            recs.add(
                DeviceIqRecommendation(
                    id = "rec_healthy_baseline",
                    title = "Hardware Ready for Balanced/High-Frame Sessions",
                    detail = "${cpu.socModel} and ${gpu.glRenderer ?: "GPU"} are operating within normal thermals with healthy RAM headroom.",
                    domain = "Overview",
                    priority = "Info"
                )
            )
        }
        return recs
    }
}
