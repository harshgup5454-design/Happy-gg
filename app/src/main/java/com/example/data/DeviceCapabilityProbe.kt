package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.opengl.EGL14
import android.opengl.GLES20
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.view.Display
import android.view.WindowManager
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class CapabilityTier(val displayName: String) {
    LOW_END("Low-End"),
    BALANCED("Balanced"),
    HIGH_PERFORMANCE("High Performance"),
    UNKNOWN("Unknown")
}

enum class GpuFamily(val displayName: String) {
    ADRENO("Qualcomm Adreno"),
    MALI("ARM Mali"),
    IMMORTALIS("ARM Immortalis"),
    XCLIPSE("Samsung Xclipse"),
    POWERVR("Imagination PowerVR"),
    APPLE("Apple GPU"),
    EMULATOR_OR_SOFTWARE("Software / Virtual GPU"),
    UNKNOWN("Unknown GPU")
}

enum class GpuPerformanceTier(val displayName: String) {
    FLAGSHIP("Flagship"),
    HIGH_END("High-End"),
    MID_RANGE("Mid-Range"),
    ENTRY("Entry-Level"),
    UNKNOWN("Unverified")
}

data class VulkanProbeResult(
    val isSupported: Boolean,
    val hardwareLevel: Int?,
    val hardwareLevelLabel: String,
    val hardwareVersionCode: Int?,
    val versionFormatted: String?,
    val statusLabel: String
)

data class RamCapability(
    val totalRamGb: Float,
    val availableRamGb: Float,
    val isLowMemory: Boolean,
    val isLowRamDevice: Boolean,
    val memoryClassMb: Int,
    val largeMemoryClassMb: Int,
    val summary: String
)

data class CpuCapability(
    val socModel: String,
    val socManufacturer: String,
    val supportedAbis: List<String>,
    val availableProcessors: Int,
    val cpuFrequencyInfoAvailable: Boolean,
    val summary: String,
    val cpuHardware: String = Build.HARDWARE.orEmpty(),
    val cpuBoard: String = Build.BOARD.orEmpty(),
    val clustersSummary: List<String> = emptyList(),
    val peakReadableMaxMhz: Int? = null,
    val adpfHeadroomSupported: Boolean = false,
    val adpfHeadroomPercent: Float? = null,
    val frequencyAccessStatus: CpuAccessStatus = CpuAccessStatus.NOT_PRESENT
)

data class GpuCapability(
    val glRenderer: String?,
    val glVendor: String?,
    val glVersion: String?,
    val vulkanHardwareLevel: String,
    val isProbeSuccess: Boolean,
    val probeError: String?,
    val summary: String,
    val gpuFamily: GpuFamily = GpuFamily.UNKNOWN,
    val gpuTier: GpuPerformanceTier = GpuPerformanceTier.UNKNOWN,
    val isVulkanSupported: Boolean = false,
    val vulkanLevelInt: Int? = null,
    val vulkanVersionText: String? = null
)

data class DisplayCapability(
    val currentRefreshRateHz: Float,
    val supportedRefreshRates: List<Float>,
    val resolutionPx: String,
    val summary: String,
    val maxRefreshRateHz: Float = currentRefreshRateHz,
    val hdrSupported: Boolean = false,
    val hdrTypes: List<String> = emptyList(),
    val wideColorGamut: Boolean = false
)

data class ThermalCapability(
    val currentThermalStatus: Int,
    val currentThermalStatusLabel: String,
    val isThermalHeadroomSupported: Boolean,
    val thermalHeadroom: Float,
    val thermalThresholds: List<Float>,
    val supportState: String,
    val summary: String
)

data class OemGamingFeature(
    val name: String,
    val packageName: String,
    val activityName: String?,
    val isAvailable: Boolean
)

data class DeviceCapabilityProfile(
    val buildFingerprint: String,
    val tier: CapabilityTier,
    val confidenceScore: Int,
    val classificationEvidence: List<String>,
    val ram: RamCapability,
    val cpu: CpuCapability,
    val gpu: GpuCapability,
    val display: DisplayCapability,
    val thermal: ThermalCapability,
    val oemGamingApps: List<OemGamingFeature>,
    val probedAtMs: Long
)

object DeviceCapabilityProbe {

    private const val TAG = "DeviceCapabilityProbe"
    internal const val PREFS_NAME = "zerox_device_capability_prefs"
    internal const val KEY_PROFILE_JSON = "cached_capability_profile_json"
    internal const val KEY_BUILD_FINGERPRINT = "cached_build_fingerprint"
    internal const val KEY_CACHE_VERSION = "cached_profile_schema_version"
    internal const val CACHE_SCHEMA_VERSION = 2

    private val isProbingAtomic = AtomicBoolean(false)

    @Volatile
    private var cachedProfile: DeviceCapabilityProfile? = null

    @VisibleForTesting
    @Volatile
    internal var eglProbeProviderForTesting: (() -> GpuCapability)? = null

    @VisibleForTesting
    @Volatile
    internal var thermalHeadroomProviderForTesting: ((PowerManager) -> Float)? = null

    @VisibleForTesting
    @Volatile
    internal var vulkanProbeProviderForTesting: ((Context) -> VulkanProbeResult)? = null

    @VisibleForTesting
    @Volatile
    internal var buildFingerprintProviderForTesting: (() -> String)? = null

    @VisibleForTesting
    @Volatile
    internal var eglProbeInvocationCountForTesting: Int = 0

    @VisibleForTesting
    internal fun resetCacheForTesting(context: Context? = null, clearPrefs: Boolean = true) {
        cachedProfile = null
        isProbingAtomic.set(false)
        eglProbeInvocationCountForTesting = 0
        if (clearPrefs && context != null) {
            try {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .commit()
            } catch (_: Exception) {}
        }
    }

    @VisibleForTesting
    internal fun resetAllTestOverrides(context: Context? = null) {
        eglProbeProviderForTesting = null
        thermalHeadroomProviderForTesting = null
        vulkanProbeProviderForTesting = null
        buildFingerprintProviderForTesting = null
        resetCacheForTesting(context, clearPrefs = true)
    }

    fun getCachedProfile(): DeviceCapabilityProfile? = cachedProfile

    private fun currentFingerprint(): String = buildFingerprintProviderForTesting?.invoke() ?: Build.FINGERPRINT

    suspend fun probe(context: Context, force: Boolean = false): DeviceCapabilityProfile = withContext(Dispatchers.IO) {
        val currentFingerprint = currentFingerprint()
        val hasTestOverrides = eglProbeProviderForTesting != null ||
            vulkanProbeProviderForTesting != null ||
            thermalHeadroomProviderForTesting != null

        if (!force) {
            val memCached = cachedProfile
            if (memCached != null && memCached.buildFingerprint == currentFingerprint && !hasTestOverrides) {
                return@withContext memCached
            }
            if (memCached != null && memCached.buildFingerprint == currentFingerprint && hasTestOverrides) {
                return@withContext memCached
            }

            if (!hasTestOverrides) {
                loadFromPrefs(context.applicationContext, currentFingerprint)?.let { diskCached ->
                    cachedProfile = diskCached
                    return@withContext diskCached
                }
            }
        }

        if (!isProbingAtomic.compareAndSet(false, true)) {
            val existing = cachedProfile
            if (existing != null && existing.buildFingerprint == currentFingerprint) {
                return@withContext existing
            }
            return@withContext buildFallbackProfile(context, currentFingerprint)
        }

        try {
            val ram = probeRam(context)
            val cpu = probeCpu(context)
            val vulkan = probeVulkan(context)
            val gpu = probeGpu(vulkan)
            val display = probeDisplay(context)
            val thermal = probeThermal(context)
            val oem = probeOemGamingApps(context)

            val (tier, confidence, evidence) = classifyDevice(ram, cpu, gpu, display, thermal)

            val profile = DeviceCapabilityProfile(
                buildFingerprint = currentFingerprint,
                tier = tier,
                confidenceScore = confidence,
                classificationEvidence = evidence,
                ram = ram,
                cpu = cpu,
                gpu = gpu,
                display = display,
                thermal = thermal,
                oemGamingApps = oem,
                probedAtMs = System.currentTimeMillis()
            )

            cachedProfile = profile
            if (!hasTestOverrides) {
                saveToPrefs(context.applicationContext, profile)
            }
            profile
        } catch (e: Exception) {
            Log.e(TAG, "Error probing device capabilities: ${e.message}", e)
            cachedProfile ?: buildFallbackProfile(context, currentFingerprint)
        } finally {
            isProbingAtomic.set(false)
        }
    }

    private fun probeRam(context: Context): RamCapability {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        var totalMemGb = 0f
        var availMemGb = 0f
        var isLowMem = false
        var isLowRam = false
        var memClass = 256
        var largeMemClass = 512

        if (am != null) {
            try {
                am.getMemoryInfo(memInfo)
                totalMemGb = memInfo.totalMem / (1024f * 1024f * 1024f)
                availMemGb = memInfo.availMem / (1024f * 1024f * 1024f)
                isLowMem = memInfo.lowMemory
                isLowRam = am.isLowRamDevice
                memClass = am.memoryClass
                largeMemClass = am.largeMemoryClass
            } catch (_: Exception) {}
        }

        val summary = String.format(
            Locale.US,
            "%.1f GB Total (%.1f GB Avail) • Low-RAM: %s • Class: %dMB",
            totalMemGb,
            availMemGb,
            if (isLowRam) "Yes" else "No",
            memClass
        )

        return RamCapability(
            totalRamGb = totalMemGb,
            availableRamGb = availMemGb,
            isLowMemory = isLowMem,
            isLowRamDevice = isLowRam,
            memoryClassMb = memClass,
            largeMemoryClassMb = largeMemClass,
            summary = summary
        )
    }

    private fun probeCpu(context: Context): CpuCapability {
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeIf { !it.isNullOrBlank() && !it.equals("unknown", ignoreCase = true) }
                ?: Build.HARDWARE.takeIf { !it.isNullOrBlank() } ?: "Unknown SoC"
        } else {
            Build.HARDWARE.takeIf { !it.isNullOrBlank() && !it.equals("unknown", ignoreCase = true) }
                ?: "Unknown SoC (API < 31)"
        }

        val socManufacturer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER.takeIf { !it.isNullOrBlank() && !it.equals("unknown", ignoreCase = true) }
                ?: Build.MANUFACTURER
        } else {
            Build.MANUFACTURER
        }

        val abis = Build.SUPPORTED_ABIS?.toList() ?: emptyList()

        // Reuse CpuTelemetryEngine one-time session capability discovery without duplicating sysfs scans
        val cpuCaps = try {
            CpuTelemetryEngine.getOrProbeCapabilities(context.applicationContext)
        } catch (_: Throwable) {
            null
        }

        val processors = cpuCaps?.totalLogicalCores ?: Runtime.getRuntime().availableProcessors()
        val freqAccess = cpuCaps?.frequencyAccessStatus ?: CpuAccessStatus.NOT_PRESENT
        val freqInfoAvailable = cpuCaps != null && cpuCaps.clusters.any { cluster ->
            cluster.hasScalingCurFreq || cluster.hasScalingMaxFreq || cluster.cachedCpuInfoMaxMhz != null
        }

        val clustersSummary = cpuCaps?.clusters?.map { cluster ->
            val maxStr = cluster.cachedCpuInfoMaxMhz?.let { "Max $it MHz" }
                ?: if (cluster.hasScalingCurFreq || cluster.hasScalingMaxFreq) "Freq readable" else "Blocked"
            "${cluster.label}: $maxStr"
        } ?: emptyList()

        val peakMaxMhz = cpuCaps?.clusters?.mapNotNull { it.cachedCpuInfoMaxMhz }?.maxOrNull()

        val summary = String.format(
            Locale.US,
            "%s %s • Cores: %d • ABIs: %s",
            socManufacturer,
            socModel,
            processors,
            abis.firstOrNull() ?: "unknown"
        )

        return CpuCapability(
            socModel = socModel,
            socManufacturer = socManufacturer,
            supportedAbis = abis,
            availableProcessors = processors,
            cpuFrequencyInfoAvailable = freqInfoAvailable,
            summary = summary,
            cpuHardware = Build.HARDWARE.orEmpty(),
            cpuBoard = Build.BOARD.orEmpty(),
            clustersSummary = clustersSummary,
            peakReadableMaxMhz = peakMaxMhz,
            adpfHeadroomSupported = cpuCaps?.adpfHeadroomApiSupported == true,
            adpfHeadroomPercent = null,
            frequencyAccessStatus = freqAccess
        )
    }

    internal fun probeVulkan(context: Context): VulkanProbeResult {
        vulkanProbeProviderForTesting?.let { override ->
            return override(context)
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return VulkanProbeResult(
                isSupported = false,
                hardwareLevel = null,
                hardwareLevelLabel = "Unsupported (Android < 7.0)",
                hardwareVersionCode = null,
                versionFormatted = null,
                statusLabel = "Unavailable (Requires Android 7.0+ / API 24+)"
            )
        }

        return try {
            val pm = context.packageManager
            val hasLevelFeature = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
            val hasLevel1 = hasLevelFeature && pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL, 1)
            val hasLevel0 = hasLevelFeature && (hasLevel1 || pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL, 0))
            val levelInt = when {
                hasLevel1 -> 1
                hasLevel0 -> 0
                hasLevelFeature -> 0
                else -> null
            }

            var versionCode: Int? = null
            var detectedLevelFromInfo: Int? = levelInt
            try {
                val features = pm.systemAvailableFeatures
                if (features != null) {
                    for (feature in features) {
                        val name = feature?.name ?: continue
                        if (name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION && feature.version > 0) {
                            versionCode = feature.version
                        } else if (name == PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL && detectedLevelFromInfo == null) {
                            detectedLevelFromInfo = feature.version
                        }
                    }
                }
            } catch (_: Exception) {}

            val isSupported = hasLevelFeature || versionCode != null
            val formattedVersion = versionCode?.let { formatVulkanVersionCode(it) }
            val levelLabel = when (detectedLevelFromInfo) {
                1 -> "Level 1 (Full Hardware)"
                0 -> "Level 0 (Baseline Hardware)"
                else -> if (isSupported) "Supported" else "Not Supported"
            }
            val statusLabel = when {
                !isSupported -> "Not Supported by Hardware"
                formattedVersion != null && detectedLevelFromInfo != null -> "$formattedVersion (Level $detectedLevelFromInfo)"
                formattedVersion != null -> formattedVersion
                detectedLevelFromInfo != null -> "Vulkan Supported (Level $detectedLevelFromInfo)"
                else -> "Vulkan Supported"
            }

            VulkanProbeResult(
                isSupported = isSupported,
                hardwareLevel = detectedLevelFromInfo,
                hardwareLevelLabel = levelLabel,
                hardwareVersionCode = versionCode,
                versionFormatted = formattedVersion,
                statusLabel = statusLabel
            )
        } catch (e: Exception) {
            VulkanProbeResult(
                isSupported = false,
                hardwareLevel = null,
                hardwareLevelLabel = "Not Measurable",
                hardwareVersionCode = null,
                versionFormatted = null,
                statusLabel = "Not Measurable (${e.message ?: "PackageManager error"})"
            )
        }
    }

    internal fun formatVulkanVersionCode(versionCode: Int): String {
        val major = (versionCode ushr 22) and 0x3FF
        val minor = (versionCode ushr 12) and 0x3FF
        val patch = versionCode and 0xFFF
        return if (major == 0) {
            "Vulkan (code $versionCode)"
        } else if (patch > 0) {
            "Vulkan $major.$minor.$patch"
        } else {
            "Vulkan $major.$minor"
        }
    }

    private suspend fun probeGpu(vulkan: VulkanProbeResult): GpuCapability = withContext(Dispatchers.IO) {
        val override = eglProbeProviderForTesting
        if (override != null) {
            val raw = override()
            val (family, tier) = classifyGpu(raw.glRenderer, raw.glVendor)
            val resolvedVulkanLabel = raw.vulkanHardwareLevel.takeIf { it.isNotBlank() && it != "Detected via GLES Context" }
                ?: vulkan.statusLabel
            val resolvedVulkanSupported = raw.isVulkanSupported ||
                resolvedVulkanLabel.startsWith("Vulkan", ignoreCase = true) ||
                vulkan.isSupported
            return@withContext raw.copy(
                gpuFamily = if (raw.gpuFamily != GpuFamily.UNKNOWN) raw.gpuFamily else family,
                gpuTier = if (raw.gpuTier != GpuPerformanceTier.UNKNOWN) raw.gpuTier else tier,
                vulkanHardwareLevel = resolvedVulkanLabel,
                isVulkanSupported = resolvedVulkanSupported,
                vulkanLevelInt = raw.vulkanLevelInt ?: vulkan.hardwareLevel,
                vulkanVersionText = raw.vulkanVersionText ?: vulkan.versionFormatted
            )
        }

        val result = withTimeoutOrNull(2500L) {
            try {
                eglProbeInvocationCountForTesting++
                executeEglProbe(vulkan)
            } catch (e: Throwable) {
                GpuCapability(
                    glRenderer = null,
                    glVendor = null,
                    glVersion = null,
                    vulkanHardwareLevel = vulkan.statusLabel,
                    isProbeSuccess = false,
                    probeError = e.message ?: "EGL probe exception",
                    summary = "GPU Probe Failed: ${e.message}",
                    gpuFamily = GpuFamily.UNKNOWN,
                    gpuTier = GpuPerformanceTier.UNKNOWN,
                    isVulkanSupported = vulkan.isSupported,
                    vulkanLevelInt = vulkan.hardwareLevel,
                    vulkanVersionText = vulkan.versionFormatted
                )
            }
        } ?: GpuCapability(
            glRenderer = null,
            glVendor = null,
            glVersion = null,
            vulkanHardwareLevel = vulkan.statusLabel,
            isProbeSuccess = false,
            probeError = "EGL probe timed out after 2500ms",
            summary = "GPU Probe Timed Out",
            gpuFamily = GpuFamily.UNKNOWN,
            gpuTier = GpuPerformanceTier.UNKNOWN,
            isVulkanSupported = vulkan.isSupported,
            vulkanLevelInt = vulkan.hardwareLevel,
            vulkanVersionText = vulkan.versionFormatted
        )

        return@withContext result
    }

    private fun executeEglProbe(vulkan: VulkanProbeResult): GpuCapability {
        var renderer: String?
        var vendor: String?
        var version: String?

        var eglDisplay = EGL14.EGL_NO_DISPLAY
        var eglContext = EGL14.EGL_NO_CONTEXT
        var eglSurface = EGL14.EGL_NO_SURFACE

        try {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
                return errorGpu("eglGetDisplay failed", vulkan)
            }

            val versionMajor = IntArray(1)
            val versionMinor = IntArray(1)
            if (!EGL14.eglInitialize(eglDisplay, versionMajor, 0, versionMinor, 0)) {
                return errorGpu("eglInitialize failed", vulkan)
            }

            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
                return errorGpu("eglChooseConfig failed", vulkan)
            }

            val surfaceAttribs = intArrayOf(
                EGL14.EGL_WIDTH, 1,
                EGL14.EGL_HEIGHT, 1,
                EGL14.EGL_NONE
            )
            eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, configs[0], surfaceAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) {
                return errorGpu("eglCreatePbufferSurface failed", vulkan)
            }

            val contextAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE
            )
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) {
                return errorGpu("eglCreateContext failed", vulkan)
            }

            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                return errorGpu("eglMakeCurrent failed", vulkan)
            }

            renderer = GLES20.glGetString(GLES20.GL_RENDERER)
            vendor = GLES20.glGetString(GLES20.GL_VENDOR)
            version = GLES20.glGetString(GLES20.GL_VERSION)

            val (family, tier) = classifyGpu(renderer, vendor)
            val summary = if (!renderer.isNullOrBlank()) {
                "$renderer (${vendor ?: "Unknown Vendor"})"
            } else {
                "OpenGL ES 2.0 Renderer Available"
            }

            return GpuCapability(
                glRenderer = renderer,
                glVendor = vendor,
                glVersion = version,
                vulkanHardwareLevel = vulkan.statusLabel,
                isProbeSuccess = true,
                probeError = null,
                summary = summary,
                gpuFamily = family,
                gpuTier = tier,
                isVulkanSupported = vulkan.isSupported,
                vulkanLevelInt = vulkan.hardwareLevel,
                vulkanVersionText = vulkan.versionFormatted
            )
        } catch (e: Throwable) {
            return GpuCapability(
                glRenderer = null,
                glVendor = null,
                glVersion = null,
                vulkanHardwareLevel = vulkan.statusLabel,
                isProbeSuccess = false,
                probeError = e.message,
                summary = "GPU Probe Error: ${e.message}",
                gpuFamily = GpuFamily.UNKNOWN,
                gpuTier = GpuPerformanceTier.UNKNOWN,
                isVulkanSupported = vulkan.isSupported,
                vulkanLevelInt = vulkan.hardwareLevel,
                vulkanVersionText = vulkan.versionFormatted
            )
        } finally {
            try {
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) {
                        EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    }
                    if (eglContext != EGL14.EGL_NO_CONTEXT) {
                        EGL14.eglDestroyContext(eglDisplay, eglContext)
                    }
                    EGL14.eglTerminate(eglDisplay)
                }
            } catch (_: Throwable) {}
        }
    }

    private fun errorGpu(msg: String, vulkan: VulkanProbeResult): GpuCapability {
        return GpuCapability(
            glRenderer = null,
            glVendor = null,
            glVersion = null,
            vulkanHardwareLevel = vulkan.statusLabel,
            isProbeSuccess = false,
            probeError = msg,
            summary = "GPU Probe Failed: $msg",
            gpuFamily = GpuFamily.UNKNOWN,
            gpuTier = GpuPerformanceTier.UNKNOWN,
            isVulkanSupported = vulkan.isSupported,
            vulkanLevelInt = vulkan.hardwareLevel,
            vulkanVersionText = vulkan.versionFormatted
        )
    }

    /**
     * Recognizes GPU families and realistic performance tiers from GL_RENDERER / GL_VENDOR strings.
     * Unrecognized or virtualized renderers stay UNKNOWN and are never promoted by RAM/core counts.
     */
    internal fun classifyGpu(glRenderer: String?, glVendor: String?): Pair<GpuFamily, GpuPerformanceTier> {
        val r = glRenderer?.trim().orEmpty()
        val v = glVendor?.trim().orEmpty()
        if (r.isEmpty() && v.isEmpty()) return GpuFamily.UNKNOWN to GpuPerformanceTier.UNKNOWN

        val lower = "$r $v".lowercase(Locale.US)

        if (lower.contains("swiftshader") ||
            lower.contains("goldfish") ||
            lower.contains("ranchu") ||
            lower.contains("emulator") ||
            lower.contains("virgl") ||
            lower.contains("llvmpipe") ||
            lower.contains("android emulator")
        ) {
            return GpuFamily.EMULATOR_OR_SOFTWARE to GpuPerformanceTier.UNKNOWN
        }

        if (lower.contains("adreno")) {
            val modelMatch = Regex("""adreno\s*(?:\(tm\))?\s*(\d{3})""").find(lower)
            val modelNum = modelMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            val tier = when {
                modelNum == null -> GpuPerformanceTier.UNKNOWN
                modelNum >= 800 -> GpuPerformanceTier.FLAGSHIP
                modelNum >= 740 -> GpuPerformanceTier.FLAGSHIP // 740, 750, 760
                modelNum >= 730 -> GpuPerformanceTier.HIGH_END // 730, 732, 735
                modelNum >= 710 -> GpuPerformanceTier.MID_RANGE // 710, 720, 725
                modelNum >= 650 -> GpuPerformanceTier.HIGH_END // 650, 660
                modelNum in 615..649 -> GpuPerformanceTier.MID_RANGE // 616..642L
                modelNum in 612..614 -> GpuPerformanceTier.MID_RANGE
                modelNum <= 611 -> GpuPerformanceTier.ENTRY // 610, 5xx, 4xx, 3xx
                else -> GpuPerformanceTier.UNKNOWN
            }
            return GpuFamily.ADRENO to tier
        }

        if (lower.contains("immortalis")) {
            return GpuFamily.IMMORTALIS to GpuPerformanceTier.FLAGSHIP
        }

        if (lower.contains("xclipse")) {
            val num = Regex("""xclipse\s*(\d{3})""").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val tier = when {
                num == null -> GpuPerformanceTier.MID_RANGE
                num >= 940 -> GpuPerformanceTier.FLAGSHIP
                num >= 920 -> GpuPerformanceTier.HIGH_END
                else -> GpuPerformanceTier.MID_RANGE
            }
            return GpuFamily.XCLIPSE to tier
        }

        if (lower.contains("mali")) {
            val gSeries = Regex("""mali-g(\d+)""").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val tSeries = lower.contains("mali-t") || lower.contains("mali-4")
            val tier = when {
                tSeries -> GpuPerformanceTier.ENTRY
                gSeries == null -> GpuPerformanceTier.UNKNOWN
                gSeries >= 900 || gSeries in 715..799 -> GpuPerformanceTier.FLAGSHIP // G715, G720, G925
                gSeries in 710..714 -> GpuPerformanceTier.HIGH_END
                gSeries in 615..699 -> GpuPerformanceTier.MID_RANGE // G615, G610
                gSeries in 77..99 -> GpuPerformanceTier.HIGH_END // G77, G78
                gSeries in 68..76 -> GpuPerformanceTier.MID_RANGE // G68, G71, G72, G76
                gSeries == 510 || gSeries == 310 -> GpuPerformanceTier.MID_RANGE
                gSeries in 31..58 -> {
                    if (gSeries == 57 && (lower.contains("mc4") || lower.contains("mc3"))) GpuPerformanceTier.MID_RANGE
                    else GpuPerformanceTier.ENTRY // G31, G52, G57-MC1/2
                }
                else -> GpuPerformanceTier.UNKNOWN
            }
            return GpuFamily.MALI to tier
        }

        if (lower.contains("powervr") || lower.contains("imagination")) {
            val tier = when {
                lower.contains("bxs") || lower.contains("bgm") || lower.contains("dxt") -> GpuPerformanceTier.MID_RANGE
                else -> GpuPerformanceTier.ENTRY
            }
            return GpuFamily.POWERVR to tier
        }

        if (lower.contains("apple")) {
            return GpuFamily.APPLE to GpuPerformanceTier.FLAGSHIP
        }

        return GpuFamily.UNKNOWN to GpuPerformanceTier.UNKNOWN
    }

    private fun probeDisplay(context: Context): DisplayCapability {
        var currentHz = 60f
        val supportedRates = mutableSetOf(60f)
        var resString = "Unknown"
        var hdrSupported = false
        val hdrTypesList = mutableListOf<String>()
        var wideColorGamut = false

        try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            val display: Display? = dm?.getDisplay(Display.DEFAULT_DISPLAY)
                ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try { context.display } catch (_: Exception) { null }
                } else {
                    @Suppress("DEPRECATION")
                    wm?.defaultDisplay
                }

            if (display != null) {
                currentHz = display.mode?.refreshRate ?: display.refreshRate
                supportedRates.add(currentHz)
                display.supportedModes?.forEach { mode ->
                    supportedRates.add(mode.refreshRate)
                }
                val mode = display.mode
                if (mode != null && mode.physicalWidth > 0 && mode.physicalHeight > 0) {
                    resString = "${mode.physicalWidth} x ${mode.physicalHeight} px"
                } else {
                    val metrics = android.util.DisplayMetrics()
                    @Suppress("DEPRECATION")
                    display.getRealMetrics(metrics)
                    resString = "${metrics.widthPixels} x ${metrics.heightPixels} px"
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    val hdrCaps = display.hdrCapabilities
                    val types = hdrCaps?.supportedHdrTypes
                    if (types != null && types.isNotEmpty()) {
                        hdrSupported = true
                        for (type in types) {
                            hdrTypesList.add(
                                when (type) {
                                    Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                                    Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
                                    Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                                    Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
                                    else -> "HDR ($type)"
                                }
                            )
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    wideColorGamut = display.isWideColorGamut
                }
            }
        } catch (_: Exception) {}

        val sortedRates = supportedRates.distinct().sorted()
        val maxHz = sortedRates.maxOrNull() ?: currentHz
        val summary = String.format(
            Locale.US,
            "Current: %.0f Hz • Max: %.0f Hz • Supported: %s • %s",
            currentHz,
            maxHz,
            sortedRates.joinToString("/") { "${it.toInt()}Hz" },
            resString
        )

        return DisplayCapability(
            currentRefreshRateHz = currentHz,
            supportedRefreshRates = sortedRates,
            resolutionPx = resString,
            summary = summary,
            maxRefreshRateHz = maxHz,
            hdrSupported = hdrSupported,
            hdrTypes = hdrTypesList.distinct(),
            wideColorGamut = wideColorGamut
        )
    }

    private fun probeThermal(context: Context): ThermalCapability {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        var thermalStatus = 0
        var statusLabel = "Normal"
        var headroom = -1f
        var isHeadroomSupported = false
        val thresholds = mutableListOf<Float>()
        var supportState = "UNKNOWN"

        if (pm != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    thermalStatus = pm.currentThermalStatus
                    statusLabel = when (thermalStatus) {
                        PowerManager.THERMAL_STATUS_NONE -> "None (Normal)"
                        PowerManager.THERMAL_STATUS_LIGHT -> "Light"
                        PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
                        PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
                        PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
                        PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
                        PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
                        else -> "Status $thermalStatus"
                    }
                    supportState = "SUPPORTED_READABLE"
                } else {
                    thermalStatus = -1
                    statusLabel = "Unavailable (API < 29)"
                    supportState = "UNSUPPORTED_BY_SDK"
                }

                val overrideHeadroom = thermalHeadroomProviderForTesting
                if (overrideHeadroom != null) {
                    headroom = overrideHeadroom(pm)
                    isHeadroomSupported = !headroom.isNaN() && headroom.isFinite() && headroom >= 0f
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        val hr = pm.getThermalHeadroom(30)
                        if (!hr.isNaN() && hr.isFinite() && hr >= 0f) {
                            headroom = hr
                            isHeadroomSupported = true
                        }
                    } catch (_: UnsupportedOperationException) {
                        supportState = "UNSUPPORTED_HAL"
                    } catch (_: SecurityException) {
                        supportState = "ACCESS_DENIED"
                    } catch (_: Exception) {}
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    try {
                        pm.thermalHeadroomThresholds?.values?.forEach { v ->
                            if (v != null && !v.isNaN() && v.isFinite() && v >= 0f) {
                                thresholds.add(v)
                            }
                        }
                    } catch (_: Throwable) {}
                }
            } catch (e: Exception) {
                supportState = "UNKNOWN_ERROR: ${e.message}"
            }
        }

        val summary = if (isHeadroomSupported) {
            String.format(Locale.US, "Status: %s • Headroom: %.2f", statusLabel, headroom)
        } else {
            "Status: $statusLabel • Headroom API Unavail"
        }

        return ThermalCapability(
            currentThermalStatus = thermalStatus,
            currentThermalStatusLabel = statusLabel,
            isThermalHeadroomSupported = isHeadroomSupported,
            thermalHeadroom = headroom,
            thermalThresholds = thresholds.sorted(),
            supportState = supportState,
            summary = summary
        )
    }

    private fun probeOemGamingApps(context: Context): List<OemGamingFeature> {
        val knownOems = listOf(
            OemGamingFeature("Xiaomi Game Turbo", "com.miui.gamebooster", null, false),
            OemGamingFeature("Xiaomi Game Center", "com.xiaomi.gamecenter", null, false),
            OemGamingFeature("Samsung Game Launcher", "com.samsung.android.game.gametools", null, false),
            OemGamingFeature("OPPO/Realme Game Space", "com.coloros.gamespace", null, false),
            OemGamingFeature("Vivo Game Cube", "com.vivo.gamecube", null, false),
            OemGamingFeature("ASUS Armoury Crate", "com.asus.armourycreate", null, false),
            OemGamingFeature("Motorola Gametime", "com.motorola.gametime", null, false),
            OemGamingFeature("RedMagic Gaming Tools", "cn.nubia.gamespace", null, false)
        )

        val pm = context.packageManager
        val discovered = mutableListOf<OemGamingFeature>()

        for (oem in knownOems) {
            try {
                val intent = pm.getLaunchIntentForPackage(oem.packageName)
                discovered.add(oem.copy(isAvailable = intent != null))
            } catch (_: Exception) {
                discovered.add(oem)
            }
        }

        return discovered
    }

    /**
     * Hardware-anchored deterministic classifier.
     * Prevents false promotion to HIGH_PERFORMANCE solely from high RAM, CPU core count, or display Hz
     * when GPU capability is entry-level or unverified.
     */
    internal fun classifyDevice(
        ram: RamCapability,
        cpu: CpuCapability,
        gpu: GpuCapability,
        display: DisplayCapability,
        thermal: ThermalCapability
    ): Triple<CapabilityTier, Int, List<String>> {
        val eval = ZeroXDeviceIqEngine.classifyHardwareProfile(
            ram = ram,
            cpu = cpu,
            gpu = gpu,
            display = display,
            thermal = thermal
        )
        return Triple(eval.tier, eval.confidencePercent.coerceIn(10, 99), eval.reasons)
    }

    private fun buildFallbackProfile(context: Context, fingerprint: String): DeviceCapabilityProfile {
        val ram = probeRam(context)
        val cpu = probeCpu(context)
        val vulkan = probeVulkan(context)
        val display = probeDisplay(context)
        val thermal = probeThermal(context)
        val gpu = GpuCapability(
            glRenderer = null,
            glVendor = null,
            glVersion = null,
            vulkanHardwareLevel = vulkan.statusLabel,
            isProbeSuccess = false,
            probeError = "Fallback profile",
            summary = "GPU Not Probed",
            gpuFamily = GpuFamily.UNKNOWN,
            gpuTier = GpuPerformanceTier.UNKNOWN,
            isVulkanSupported = vulkan.isSupported,
            vulkanLevelInt = vulkan.hardwareLevel,
            vulkanVersionText = vulkan.versionFormatted
        )
        val oem = probeOemGamingApps(context)

        return DeviceCapabilityProfile(
            buildFingerprint = fingerprint,
            tier = CapabilityTier.UNKNOWN,
            confidenceScore = 30,
            classificationEvidence = listOf("Fallback profile generated due to concurrent probe or exception; hardware tier unverified."),
            ram = ram,
            cpu = cpu,
            gpu = gpu,
            display = display,
            thermal = thermal,
            oemGamingApps = oem,
            probedAtMs = System.currentTimeMillis()
        )
    }

    internal fun loadFromPrefs(appContext: Context, expectedFingerprint: String): DeviceCapabilityProfile? {
        return try {
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedVersion = prefs.getInt(KEY_CACHE_VERSION, -1)
            val savedFingerprint = prefs.getString(KEY_BUILD_FINGERPRINT, null)
            val rawJson = prefs.getString(KEY_PROFILE_JSON, null)

            if (savedVersion != CACHE_SCHEMA_VERSION || savedFingerprint != expectedFingerprint || rawJson.isNullOrBlank()) {
                return null
            }

            val parsed = profileFromJson(rawJson)
            if (parsed == null || parsed.buildFingerprint != expectedFingerprint) {
                prefs.edit().remove(KEY_PROFILE_JSON).remove(KEY_BUILD_FINGERPRINT).remove(KEY_CACHE_VERSION).apply()
                null
            } else {
                parsed
            }
        } catch (_: Exception) {
            try {
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .remove(KEY_PROFILE_JSON)
                    .remove(KEY_BUILD_FINGERPRINT)
                    .remove(KEY_CACHE_VERSION)
                    .apply()
            } catch (_: Exception) {}
            null
        }
    }

    private fun saveToPrefs(appContext: Context, profile: DeviceCapabilityProfile) {
        try {
            val json = profileToJson(profile)
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_CACHE_VERSION, CACHE_SCHEMA_VERSION)
                .putString(KEY_BUILD_FINGERPRINT, profile.buildFingerprint)
                .putString(KEY_PROFILE_JSON, json)
                .apply()
        } catch (_: Exception) {}
    }

    internal fun profileToJson(profile: DeviceCapabilityProfile): String {
        val root = JSONObject().apply {
            put("buildFingerprint", profile.buildFingerprint)
            put("tier", profile.tier.name)
            put("confidenceScore", profile.confidenceScore)
            put("probedAtMs", profile.probedAtMs)
            put("classificationEvidence", JSONArray(profile.classificationEvidence))

            put("ram", JSONObject().apply {
                put("totalRamGb", profile.ram.totalRamGb.toDouble())
                put("availableRamGb", profile.ram.availableRamGb.toDouble())
                put("isLowMemory", profile.ram.isLowMemory)
                put("isLowRamDevice", profile.ram.isLowRamDevice)
                put("memoryClassMb", profile.ram.memoryClassMb)
                put("largeMemoryClassMb", profile.ram.largeMemoryClassMb)
                put("summary", profile.ram.summary)
            })

            put("cpu", JSONObject().apply {
                put("socModel", profile.cpu.socModel)
                put("socManufacturer", profile.cpu.socManufacturer)
                put("supportedAbis", JSONArray(profile.cpu.supportedAbis))
                put("availableProcessors", profile.cpu.availableProcessors)
                put("cpuFrequencyInfoAvailable", profile.cpu.cpuFrequencyInfoAvailable)
                put("summary", profile.cpu.summary)
                put("cpuHardware", profile.cpu.cpuHardware)
                put("cpuBoard", profile.cpu.cpuBoard)
                put("clustersSummary", JSONArray(profile.cpu.clustersSummary))
                if (profile.cpu.peakReadableMaxMhz != null) put("peakReadableMaxMhz", profile.cpu.peakReadableMaxMhz)
                put("adpfHeadroomSupported", profile.cpu.adpfHeadroomSupported)
                profile.cpu.adpfHeadroomPercent?.let { put("adpfHeadroomPercent", it.toDouble()) }
                put("frequencyAccessStatus", profile.cpu.frequencyAccessStatus.name)
            })

            put("gpu", JSONObject().apply {
                put("glRenderer", profile.gpu.glRenderer ?: JSONObject.NULL)
                put("glVendor", profile.gpu.glVendor ?: JSONObject.NULL)
                put("glVersion", profile.gpu.glVersion ?: JSONObject.NULL)
                put("vulkanHardwareLevel", profile.gpu.vulkanHardwareLevel)
                put("isProbeSuccess", profile.gpu.isProbeSuccess)
                put("probeError", profile.gpu.probeError ?: JSONObject.NULL)
                put("summary", profile.gpu.summary)
                put("gpuFamily", profile.gpu.gpuFamily.name)
                put("gpuTier", profile.gpu.gpuTier.name)
                put("isVulkanSupported", profile.gpu.isVulkanSupported)
                profile.gpu.vulkanLevelInt?.let { put("vulkanLevelInt", it) }
                put("vulkanVersionText", profile.gpu.vulkanVersionText ?: JSONObject.NULL)
            })

            put("display", JSONObject().apply {
                put("currentRefreshRateHz", profile.display.currentRefreshRateHz.toDouble())
                put("maxRefreshRateHz", profile.display.maxRefreshRateHz.toDouble())
                put("supportedRefreshRates", JSONArray(profile.display.supportedRefreshRates.map { it.toDouble() }))
                put("resolutionPx", profile.display.resolutionPx)
                put("summary", profile.display.summary)
                put("hdrSupported", profile.display.hdrSupported)
                put("hdrTypes", JSONArray(profile.display.hdrTypes))
                put("wideColorGamut", profile.display.wideColorGamut)
            })

            put("thermal", JSONObject().apply {
                put("currentThermalStatus", profile.thermal.currentThermalStatus)
                put("currentThermalStatusLabel", profile.thermal.currentThermalStatusLabel)
                put("isThermalHeadroomSupported", profile.thermal.isThermalHeadroomSupported)
                put("thermalHeadroom", profile.thermal.thermalHeadroom.toDouble())
                put("thermalThresholds", JSONArray(profile.thermal.thermalThresholds.map { it.toDouble() }))
                put("supportState", profile.thermal.supportState)
                put("summary", profile.thermal.summary)
            })

            put("oemGamingApps", JSONArray().apply {
                profile.oemGamingApps.forEach { oem ->
                    put(JSONObject().apply {
                        put("name", oem.name)
                        put("packageName", oem.packageName)
                        put("activityName", oem.activityName ?: JSONObject.NULL)
                        put("isAvailable", oem.isAvailable)
                    })
                }
            })
        }
        return root.toString()
    }

    internal fun profileFromJson(raw: String): DeviceCapabilityProfile? {
        return try {
            val root = JSONObject(raw)
            val buildFingerprint = root.getString("buildFingerprint")
            val tier = CapabilityTier.valueOf(root.getString("tier"))
            val confidenceScore = root.getInt("confidenceScore")
            val probedAtMs = root.getLong("probedAtMs")

            val evidenceArr = root.getJSONArray("classificationEvidence")
            val evidence = List(evidenceArr.length()) { idx -> evidenceArr.getString(idx) }

            val ramObj = root.getJSONObject("ram")
            val ram = RamCapability(
                totalRamGb = ramObj.getDouble("totalRamGb").toFloat(),
                availableRamGb = ramObj.getDouble("availableRamGb").toFloat(),
                isLowMemory = ramObj.getBoolean("isLowMemory"),
                isLowRamDevice = ramObj.getBoolean("isLowRamDevice"),
                memoryClassMb = ramObj.getInt("memoryClassMb"),
                largeMemoryClassMb = ramObj.getInt("largeMemoryClassMb"),
                summary = ramObj.getString("summary")
            )

            val cpuObj = root.getJSONObject("cpu")
            val abisArr = cpuObj.getJSONArray("supportedAbis")
            val clustersArr = cpuObj.optJSONArray("clustersSummary")
            val freqStatusStr = cpuObj.optString("frequencyAccessStatus", CpuAccessStatus.NOT_PRESENT.name)
            val cpu = CpuCapability(
                socModel = cpuObj.getString("socModel"),
                socManufacturer = cpuObj.getString("socManufacturer"),
                supportedAbis = List(abisArr.length()) { abisArr.getString(it) },
                availableProcessors = cpuObj.getInt("availableProcessors"),
                cpuFrequencyInfoAvailable = cpuObj.getBoolean("cpuFrequencyInfoAvailable"),
                summary = cpuObj.getString("summary"),
                cpuHardware = cpuObj.optString("cpuHardware", ""),
                cpuBoard = cpuObj.optString("cpuBoard", ""),
                clustersSummary = if (clustersArr != null) List(clustersArr.length()) { clustersArr.getString(it) } else emptyList(),
                peakReadableMaxMhz = if (cpuObj.has("peakReadableMaxMhz") && !cpuObj.isNull("peakReadableMaxMhz")) cpuObj.getInt("peakReadableMaxMhz") else null,
                adpfHeadroomSupported = cpuObj.optBoolean("adpfHeadroomSupported", false),
                adpfHeadroomPercent = if (cpuObj.has("adpfHeadroomPercent") && !cpuObj.isNull("adpfHeadroomPercent")) cpuObj.getDouble("adpfHeadroomPercent").toFloat() else null,
                frequencyAccessStatus = try { CpuAccessStatus.valueOf(freqStatusStr) } catch (_: Exception) { CpuAccessStatus.NOT_PRESENT }
            )

            val gpuObj = root.getJSONObject("gpu")
            val gpu = GpuCapability(
                glRenderer = gpuObj.optNullableString("glRenderer"),
                glVendor = gpuObj.optNullableString("glVendor"),
                glVersion = gpuObj.optNullableString("glVersion"),
                vulkanHardwareLevel = gpuObj.getString("vulkanHardwareLevel"),
                isProbeSuccess = gpuObj.getBoolean("isProbeSuccess"),
                probeError = gpuObj.optNullableString("probeError"),
                summary = gpuObj.getString("summary"),
                gpuFamily = try { GpuFamily.valueOf(gpuObj.optString("gpuFamily", GpuFamily.UNKNOWN.name)) } catch (_: Exception) { GpuFamily.UNKNOWN },
                gpuTier = try { GpuPerformanceTier.valueOf(gpuObj.optString("gpuTier", GpuPerformanceTier.UNKNOWN.name)) } catch (_: Exception) { GpuPerformanceTier.UNKNOWN },
                isVulkanSupported = gpuObj.optBoolean("isVulkanSupported", false),
                vulkanLevelInt = if (gpuObj.has("vulkanLevelInt") && !gpuObj.isNull("vulkanLevelInt")) gpuObj.getInt("vulkanLevelInt") else null,
                vulkanVersionText = gpuObj.optNullableString("vulkanVersionText")
            )

            val displayObj = root.getJSONObject("display")
            val ratesArr = displayObj.getJSONArray("supportedRefreshRates")
            val hdrArr = displayObj.optJSONArray("hdrTypes")
            val currentHz = displayObj.getDouble("currentRefreshRateHz").toFloat()
            val display = DisplayCapability(
                currentRefreshRateHz = currentHz,
                supportedRefreshRates = List(ratesArr.length()) { ratesArr.getDouble(it).toFloat() },
                resolutionPx = displayObj.getString("resolutionPx"),
                summary = displayObj.getString("summary"),
                maxRefreshRateHz = displayObj.optDouble("maxRefreshRateHz", currentHz.toDouble()).toFloat(),
                hdrSupported = displayObj.optBoolean("hdrSupported", false),
                hdrTypes = if (hdrArr != null) List(hdrArr.length()) { hdrArr.getString(it) } else emptyList(),
                wideColorGamut = displayObj.optBoolean("wideColorGamut", false)
            )

            val thermalObj = root.getJSONObject("thermal")
            val threshArr = thermalObj.getJSONArray("thermalThresholds")
            val thermal = ThermalCapability(
                currentThermalStatus = thermalObj.getInt("currentThermalStatus"),
                currentThermalStatusLabel = thermalObj.getString("currentThermalStatusLabel"),
                isThermalHeadroomSupported = thermalObj.getBoolean("isThermalHeadroomSupported"),
                thermalHeadroom = thermalObj.getDouble("thermalHeadroom").toFloat(),
                thermalThresholds = List(threshArr.length()) { threshArr.getDouble(it).toFloat() },
                supportState = thermalObj.getString("supportState"),
                summary = thermalObj.getString("summary")
            )

            val oemArr = root.getJSONArray("oemGamingApps")
            val oem = List(oemArr.length()) { idx ->
                val obj = oemArr.getJSONObject(idx)
                OemGamingFeature(
                    name = obj.getString("name"),
                    packageName = obj.getString("packageName"),
                    activityName = obj.optNullableString("activityName"),
                    isAvailable = obj.getBoolean("isAvailable")
                )
            }

            DeviceCapabilityProfile(
                buildFingerprint = buildFingerprint,
                tier = tier,
                confidenceScore = confidenceScore,
                classificationEvidence = evidence,
                ram = ram,
                cpu = cpu,
                gpu = gpu,
                display = display,
                thermal = thermal,
                oemGamingApps = oem,
                probedAtMs = probedAtMs
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "")
        return value.takeIf { it.isNotEmpty() }
    }
}

object OemGamingLauncher {

    const val XIAOMI_GAME_TURBO_PACKAGE = "com.miui.gamebooster"
    const val XIAOMI_GAME_CENTER_PACKAGE = "com.xiaomi.gamecenter"
    const val SAMSUNG_GAME_TOOLS_PACKAGE = "com.samsung.android.game.gametools"
    const val OPPO_GAME_SPACE_PACKAGE = "com.coloros.gamespace"
    const val VIVO_GAME_CUBE_PACKAGE = "com.vivo.gamecube"
    const val ASUS_ARMOURY_PACKAGE = "com.asus.armourycreate"
    const val MOTOROLA_GAMETIME_PACKAGE = "com.motorola.gametime"
    const val REDMAGIC_GAME_SPACE_PACKAGE = "cn.nubia.gamespace"

    fun getLaunchIntentForOemTool(context: Context, oem: OemGamingFeature): Intent? {
        val pm = context.packageManager
        return try {
            val intent = pm.getLaunchIntentForPackage(oem.packageName)
            intent?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        } catch (_: Throwable) {
            null
        }
    }

    fun launchOemTool(context: Context, oem: OemGamingFeature): Boolean {
        val intent = getLaunchIntentForOemTool(context, oem) ?: return false
        return try {
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun getGuidanceForOem(oem: OemGamingFeature): String {
        return when (oem.packageName) {
            XIAOMI_GAME_TURBO_PACKAGE ->
                "Xiaomi Game Turbo can also be accessed from Security App > Game Turbo or Settings > Special Features > Game Turbo."
            SAMSUNG_GAME_TOOLS_PACKAGE ->
                "Samsung Game Booster / Gaming Hub can be launched from the app drawer or within Samsung Game Launcher."
            OPPO_GAME_SPACE_PACKAGE ->
                "OPPO/Realme Game Space is accessible from the app drawer or Settings > Game Space."
            VIVO_GAME_CUBE_PACKAGE ->
                "Vivo Ultra Game Mode / Game Cube is found in Settings > Ultra Game Mode."
            else ->
                "Access ${oem.name} through your pre-installed manufacturer system tools or Settings."
        }
    }
}
