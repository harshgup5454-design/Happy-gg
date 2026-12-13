package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.util.Log
import android.view.WindowManager
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGL10
import android.opengl.EGL14
import android.opengl.GLES20
import javax.microedition.khronos.opengles.GL10

enum class CapabilityTier(val displayName: String) {
    LOW_END("Low-End"),
    BALANCED("Balanced"),
    HIGH_PERFORMANCE("High Performance"),
    UNKNOWN("Unknown")
}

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
    val summary: String
)

data class GpuCapability(
    val glRenderer: String?,
    val glVendor: String?,
    val glVersion: String?,
    val vulkanHardwareLevel: String,
    val isProbeSuccess: Boolean,
    val probeError: String?,
    val summary: String
)

data class DisplayCapability(
    val currentRefreshRateHz: Float,
    val supportedRefreshRates: List<Float>,
    val resolutionPx: String,
    val summary: String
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
    private const val PREFS_NAME = "zerox_device_capability_prefs"
    private const val KEY_PROFILE_JSON = "cached_capability_profile_json"
    private const val KEY_BUILD_FINGERPRINT = "cached_build_fingerprint"

    private val isProbingAtomic = AtomicBoolean(false)

    @Volatile
    private var cachedProfile: DeviceCapabilityProfile? = null

    @VisibleForTesting
    @Volatile
    internal var eglProbeProviderForTesting: (() -> GpuCapability)? = null

    @VisibleForTesting
    @Volatile
    internal var thermalHeadroomProviderForTesting: ((PowerManager) -> Float)? = null

    fun getCachedProfile(): DeviceCapabilityProfile? {
        return cachedProfile
    }

    suspend fun probe(context: Context, force: Boolean = false): DeviceCapabilityProfile = withContext(Dispatchers.IO) {
        val currentFingerprint = Build.FINGERPRINT
        if (!force && cachedProfile != null && cachedProfile?.buildFingerprint == currentFingerprint) {
            return@withContext cachedProfile!!
        }

        if (!isProbingAtomic.compareAndSet(false, true)) {
            // Already probing concurrently; wait briefly or return cached/fallback
            val existing = cachedProfile
            if (existing != null) return@withContext existing
            // Fallback lightweight profile if concurrent race
            return@withContext buildFallbackProfile(context, currentFingerprint)
        }

        try {
            val ram = probeRam(context)
            val cpu = probeCpu(context)
            val gpu = probeGpu()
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
                isLowRam = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) am.isLowRamDevice else false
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
            Build.SOC_MODEL.takeIf { !it.isNullOrBlank() } ?: "Unknown SoC"
        } else {
            "Unknown SoC (API < 31)"
        }

        val socManufacturer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER.takeIf { !it.isNullOrBlank() } ?: Build.MANUFACTURER
        } else {
            Build.MANUFACTURER
        }

        val abis = Build.SUPPORTED_ABIS?.toList() ?: emptyList()
        val processors = Runtime.getRuntime().availableProcessors()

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
            cpuFrequencyInfoAvailable = false, // Unrestricted /proc/cpuinfo inspection avoided
            summary = summary
        )
    }

    private suspend fun probeGpu(): GpuCapability = withContext(Dispatchers.IO) {
        val override = eglProbeProviderForTesting
        if (override != null) {
            return@withContext override()
        }

        // Run on background thread with timeout
        val result = withTimeoutOrNull(2500L) {
            try {
                executeEglProbe()
            } catch (e: Throwable) {
                GpuCapability(
                    glRenderer = null,
                    glVendor = null,
                    glVersion = null,
                    vulkanHardwareLevel = "Not Tested",
                    isProbeSuccess = false,
                    probeError = e.message ?: "EGL probe exception",
                    summary = "GPU Probe Failed: ${e.message}"
                )
            }
        } ?: GpuCapability(
            glRenderer = null,
            glVendor = null,
            glVersion = null,
            vulkanHardwareLevel = "Timeout",
            isProbeSuccess = false,
            probeError = "EGL probe timed out after 2500ms",
            summary = "GPU Probe Timed Out"
        )

        return@withContext result
    }

    private fun executeEglProbe(): GpuCapability {
        var renderer: String? = null
        var vendor: String? = null
        var version: String? = null

        var eglDisplay = EGL14.EGL_NO_DISPLAY
        var eglContext = EGL14.EGL_NO_CONTEXT
        var eglSurface = EGL14.EGL_NO_SURFACE

        try {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
                return errorGpu("eglGetDisplay failed")
            }

            val versionMajor = IntArray(1)
            val versionMinor = IntArray(1)
            if (!EGL14.eglInitialize(eglDisplay, versionMajor, 0, versionMinor, 0)) {
                return errorGpu("eglInitialize failed")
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
                return errorGpu("eglChooseConfig failed")
            }

            val surfaceAttribs = intArrayOf(
                EGL14.EGL_WIDTH, 1,
                EGL14.EGL_HEIGHT, 1,
                EGL14.EGL_NONE
            )
            eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, configs[0], surfaceAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) {
                return errorGpu("eglCreatePbufferSurface failed")
            }

            val contextAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE
            )
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) {
                return errorGpu("eglCreateContext failed")
            }

            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                return errorGpu("eglMakeCurrent failed")
            }

            renderer = GLES20.glGetString(GLES20.GL_RENDERER)
            vendor = GLES20.glGetString(GLES20.GL_VENDOR)
            version = GLES20.glGetString(GLES20.GL_VERSION)

            val summary = if (!renderer.isNullOrBlank()) {
                "$renderer (${vendor ?: "Unknown Vendor"})"
            } else {
                "OpenGL ES 2.0 Renderer Available"
            }

            return GpuCapability(
                glRenderer = renderer,
                glVendor = vendor,
                glVersion = version,
                vulkanHardwareLevel = "Detected via GLES Context",
                isProbeSuccess = true,
                probeError = null,
                summary = summary
            )
        } catch (e: Throwable) {
            return GpuCapability(
                glRenderer = null,
                glVendor = null,
                glVersion = null,
                vulkanHardwareLevel = "Unknown",
                isProbeSuccess = false,
                probeError = e.message,
                summary = "GPU Probe Error: ${e.message}"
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

    private fun errorGpu(msg: String): GpuCapability {
        return GpuCapability(
            glRenderer = null,
            glVendor = null,
            glVersion = null,
            vulkanHardwareLevel = "Not Available",
            isProbeSuccess = false,
            probeError = msg,
            summary = "GPU Probe Failed: $msg"
        )
    }

    private fun probeDisplay(context: Context): DisplayCapability {
        var currentHz = 60f
        val supportedRates = mutableSetOf(60f)
        var resString = "Unknown"

        try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display
            } else {
                @Suppress("DEPRECATION")
                wm?.defaultDisplay
            }

            if (display != null) {
                currentHz = display.refreshRate
                supportedRates.add(currentHz)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    display.supportedModes?.forEach { mode ->
                        supportedRates.add(mode.refreshRate)
                    }
                }
                val metrics = android.util.DisplayMetrics()
                @Suppress("DEPRECATION")
                display.getRealMetrics(metrics)
                resString = "${metrics.widthPixels} x ${metrics.heightPixels} px"
            }
        } catch (_: Exception) {}

        val sortedRates = supportedRates.sorted()
        val summary = String.format(
            Locale.US,
            "Current: %.0f Hz • Supported: %s • %s",
            currentHz,
            sortedRates.joinToString("/") { "${it.toInt()}Hz" },
            resString
        )

        return DisplayCapability(
            currentRefreshRateHz = currentHz,
            supportedRefreshRates = sortedRates,
            resolutionPx = resString,
            summary = summary
        )
    }

    private fun probeThermal(context: Context): ThermalCapability {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        var thermalStatus = 0
        var statusLabel = "Normal"
        var headroom = -1f
        var isHeadroomSupported = false
        val thresholds = emptyList<Float>()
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
                    supportState = "UNSUPPORTED_BY_SDK"
                }

                val overrideHeadroom = thermalHeadroomProviderForTesting
                if (overrideHeadroom != null) {
                    headroom = overrideHeadroom(pm)
                    isHeadroomSupported = !headroom.isNaN() && headroom >= 0f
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
            thermalThresholds = thresholds,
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
                val available = intent != null
                discovered.add(oem.copy(isAvailable = available))
            } catch (_: Exception) {
                discovered.add(oem)
            }
        }

        return discovered
    }

    private fun classifyDevice(
        ram: RamCapability,
        cpu: CpuCapability,
        gpu: GpuCapability,
        display: DisplayCapability,
        thermal: ThermalCapability
    ): Triple<CapabilityTier, Int, List<String>> {
        val evidence = mutableListOf<String>()
        var score = 50

        evidence.add(String.format(Locale.US, "Total RAM: %.1f GB (Low-RAM flag: %b)", ram.totalRamGb, ram.isLowRamDevice))
        evidence.add(String.format(Locale.US, "CPU Cores: %d, SoC: %s", cpu.availableProcessors, cpu.socModel))
        evidence.add(String.format(Locale.US, "GPU Renderer: %s", gpu.glRenderer ?: "Unknown"))
        evidence.add(String.format(Locale.US, "Display Refresh: %.0f Hz", display.currentRefreshRateHz))

        if (ram.isLowRamDevice || ram.totalRamGb <= 3.5f) {
            score -= 30
            evidence.add("Low RAM constraint detected (<= 3.5 GB or lowRamDevice flag)")
        } else if (ram.totalRamGb >= 8.0f) {
            score += 25
            evidence.add("High RAM capacity detected (>= 8.0 GB)")
        }

        if (cpu.availableProcessors <= 4) {
            score -= 15
            evidence.add("Limited CPU core count (<= 4 cores)")
        } else if (cpu.availableProcessors >= 8) {
            score += 20
            evidence.add("High CPU core count (>= 8 cores)")
        }

        if (display.currentRefreshRateHz >= 90f) {
            score += 15
            evidence.add("High refresh rate panel detected (>= 90 Hz)")
        }

        if (gpu.isProbeSuccess && !gpu.glRenderer.isNullOrBlank()) {
            val lower = gpu.glRenderer.lowercase(Locale.US)
            if (lower.contains("adreno (tm) 7") || lower.contains("mali-g7") || lower.contains("mali-g8") || lower.contains("apple")) {
                score += 25
                evidence.add("High-tier GPU architecture detected")
            } else if (lower.contains("adreno (tm) 5") || lower.contains("mali-g5") || lower.contains("powervr")) {
                score -= 10
                evidence.add("Mid/Entry-tier GPU architecture detected")
            }
        }

        val tier = when {
            score >= 75 -> CapabilityTier.HIGH_PERFORMANCE
            score <= 38 -> CapabilityTier.LOW_END
            else -> CapabilityTier.BALANCED
        }

        return Triple(tier, score.coerceIn(10, 99), evidence)
    }

    private fun buildFallbackProfile(context: Context, fingerprint: String): DeviceCapabilityProfile {
        val ram = probeRam(context)
        val cpu = probeCpu(context)
        val display = probeDisplay(context)
        val thermal = probeThermal(context)
        val gpu = GpuCapability(null, null, null, "Unknown", false, "Fallback profile", "GPU Not Probed")
        val oem = probeOemGamingApps(context)

        return DeviceCapabilityProfile(
            buildFingerprint = fingerprint,
            tier = CapabilityTier.BALANCED,
            confidenceScore = 40,
            classificationEvidence = listOf("Fallback profile generated due to concurrent probe or exception."),
            ram = ram,
            cpu = cpu,
            gpu = gpu,
            display = display,
            thermal = thermal,
            oemGamingApps = oem,
            probedAtMs = System.currentTimeMillis()
        )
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
