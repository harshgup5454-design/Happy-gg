package com.example

import android.app.Application
import android.content.Context
import android.content.pm.FeatureInfo
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ZeroXDeviceIqEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DeviceCapabilityProbe.resetAllTestOverrides(app)
        CpuTelemetryEngine.resetForTesting()
        ThermalMonitor.resetForTesting()
        DeviceMonitor.resetThermalHeadroomForTesting()
    }

    @After
    fun tearDown() {
        DeviceCapabilityProbe.resetAllTestOverrides(app)
        CpuTelemetryEngine.resetForTesting()
        ThermalMonitor.resetForTesting()
        DeviceMonitor.resetThermalHeadroomForTesting()
    }

    private fun buildProfile(
        ramGb: Float,
        availRamGb: Float = ramGb * 0.5f,
        isLowRamDevice: Boolean = false,
        isLowMem: Boolean = false,
        cores: Int = 8,
        abis: List<String> = listOf("arm64-v8a", "armeabi-v7a"),
        glRenderer: String?,
        glVendor: String?,
        isGpuProbeSuccess: Boolean = true,
        isVulkanSupported: Boolean = false,
        vulkanLevelInt: Int? = null,
        vulkanVersionText: String? = null,
        maxHz: Float = 60f,
        thermalStatus: Int = PowerManager.THERMAL_STATUS_NONE,
        thermalHeadroom: Float = -1f,
        headroomSupported: Boolean = false,
        freqAvail: Boolean = false,
        peakMhz: Int? = null,
        adpfSupported: Boolean = false
    ): DeviceCapabilityProfile {
        val (gpuFamily, gpuTier) = DeviceCapabilityProbe.classifyGpu(glRenderer, glVendor)
        val vulkanStatus = when {
            isVulkanSupported && vulkanVersionText != null && vulkanLevelInt != null -> "$vulkanVersionText (Level $vulkanLevelInt)"
            isVulkanSupported -> "Vulkan Supported"
            else -> "Not Supported by Hardware"
        }
        val ram = RamCapability(ramGb, availRamGb, isLowMem, isLowRamDevice, 256, 512, "RAM")
        val cpu = CpuCapability(
            socModel = "Test SoC",
            socManufacturer = "TestSilicon",
            supportedAbis = abis,
            availableProcessors = cores,
            cpuFrequencyInfoAvailable = freqAvail,
            summary = "CPU",
            peakReadableMaxMhz = peakMhz,
            adpfHeadroomSupported = adpfSupported
        )
        val gpu = GpuCapability(
            glRenderer = glRenderer,
            glVendor = glVendor,
            glVersion = if (isGpuProbeSuccess) "OpenGL ES 3.2" else null,
            vulkanHardwareLevel = vulkanStatus,
            isProbeSuccess = isGpuProbeSuccess,
            probeError = if (isGpuProbeSuccess) null else "EGL failed",
            summary = glRenderer ?: "Unknown",
            gpuFamily = gpuFamily,
            gpuTier = gpuTier,
            isVulkanSupported = isVulkanSupported,
            vulkanLevelInt = vulkanLevelInt,
            vulkanVersionText = vulkanVersionText
        )
        val display = DisplayCapability(60f, listOf(60f, maxHz).distinct().sorted(), "1080 x 2400 px", "Display", maxRefreshRateHz = maxHz)
        val thermal = ThermalCapability(thermalStatus, ThermalMonitor.formatStatusLabel(thermalStatus), headroomSupported, thermalHeadroom, emptyList(), "SUPPORTED", "Thermal")
        val (tier, conf, evidence) = DeviceCapabilityProbe.classifyDevice(ram, cpu, gpu, display, thermal)
        return DeviceCapabilityProfile(
            buildFingerprint = "test/fingerprint/1",
            tier = tier,
            confidenceScore = conf,
            classificationEvidence = evidence,
            ram = ram,
            cpu = cpu,
            gpu = gpu,
            display = display,
            thermal = thermal,
            oemGamingApps = emptyList(),
            probedAtMs = 1000L
        )
    }

    @Test
    fun `low end device profile classifies accurately with low ram guidance`() {
        val profile = buildProfile(
            ramGb = 2.5f,
            availRamGb = 0.7f,
            isLowRamDevice = true,
            isLowMem = true,
            cores = 4,
            abis = listOf("armeabi-v7a"),
            glRenderer = "Mali-G52",
            glVendor = "ARM",
            isVulkanSupported = false,
            maxHz = 60f
        )
        val stats = DeviceStats(
            totalMemoryGb = 2.5f,
            availableMemoryGb = 0.7f,
            isLowMemory = true,
            totalStorageGb = 32f,
            availableStorageGb = 2.1f,
            storageUsagePercent = 93,
            powerManagerThermalStatusCode = PowerManager.THERMAL_STATUS_NONE
        )

        val report = ZeroXDeviceIqEngine.evaluate(profile, stats)

        assertEquals(CapabilityTier.LOW_END, report.tier)
        assertEquals(CapabilityAvailability.UNSUPPORTED, report.vulkan.availability)
        assertTrue(report.ram.isLowRamDevice)
        assertTrue(report.storage.lowStorageRisk)
        assertTrue(report.bottlenecks.any { it.contains("Limited physical RAM", ignoreCase = true) })
        assertTrue(report.recommendations.any { it.id == "rec_low_ram" })
    }

    @Test
    fun `mid range device with battery saver and thermal warmth separates runtime score from hardware tier`() {
        val profile = buildProfile(
            ramGb = 6.0f,
            availRamGb = 3.2f,
            cores = 8,
            glRenderer = "Adreno (TM) 710",
            glVendor = "Qualcomm",
            isVulkanSupported = true,
            vulkanLevelInt = 1,
            vulkanVersionText = "Vulkan 1.1",
            maxHz = 120f,
            thermalStatus = PowerManager.THERMAL_STATUS_MODERATE
        )
        val stats = DeviceStats(
            totalMemoryGb = 6.0f,
            availableMemoryGb = 3.2f,
            isPowerSaveMode = true,
            totalStorageGb = 128f,
            availableStorageGb = 54f,
            storageUsagePercent = 58,
            powerManagerThermalStatusCode = PowerManager.THERMAL_STATUS_MODERATE,
            batteryTemperatureC = 41.0f
        )
        val thermalSnapshot = ThermalSnapshot(
            thermalStatusCode = PowerManager.THERMAL_STATUS_MODERATE,
            thermalStatusLabel = "Moderate",
            isEventDrivenSupported = true,
            thermalHeadroom = -1f,
            isThermalHeadroomSupported = false,
            thermalThresholds = emptyList(),
            batteryTemperatureC = 41.0f,
            isBatteryTempFallback = false,
            batteryTrend = BatteryTemperatureTrend.RISING,
            sourceDescription = "PowerManager"
        )

        val report = ZeroXDeviceIqEngine.evaluate(
            profile = profile,
            stats = stats,
            thermalSnapshot = thermalSnapshot,
            isBatterySaverOn = true
        )

        assertEquals(CapabilityTier.BALANCED, report.tier)
        assertTrue(report.runtimeConditionSummary.isBatterySaverOn)
        assertTrue(report.runtimeConditionSummary.isThermalElevated)
        assertTrue(report.runtimeConditionSummary.penaltyPoints >= 20)
        assertTrue(report.runtimeReadinessScore < report.hardwareIqScore)
        assertTrue(report.recommendations.any { it.id == "rec_battery_saver" })
    }

    @Test
    fun `high end flagship device classifies high performance with all domains coherent`() {
        val profile = buildProfile(
            ramGb = 12.0f,
            availRamGb = 7.4f,
            cores = 8,
            glRenderer = "Adreno (TM) 750",
            glVendor = "Qualcomm",
            isVulkanSupported = true,
            vulkanLevelInt = 1,
            vulkanVersionText = "Vulkan 1.3",
            maxHz = 144f,
            thermalStatus = PowerManager.THERMAL_STATUS_NONE,
            thermalHeadroom = 0.85f,
            headroomSupported = true,
            freqAvail = true,
            peakMhz = 3300,
            adpfSupported = true
        )
        val stats = DeviceStats(
            totalMemoryGb = 12.0f,
            availableMemoryGb = 7.4f,
            totalStorageGb = 256f,
            availableStorageGb = 140f,
            storageUsagePercent = 45,
            powerManagerThermalStatusCode = PowerManager.THERMAL_STATUS_NONE,
            isThermalStatusSupported = true,
            thermalHeadroom = 0.85f,
            isThermalHeadroomSupported = true,
            batteryTemperatureC = 32.5f
        )

        val report = ZeroXDeviceIqEngine.evaluate(profile, stats)

        assertEquals(CapabilityTier.HIGH_PERFORMANCE, report.tier)
        assertTrue(report.hardwareIqScore >= 80)
        assertEquals(report.hardwareIqScore, report.runtimeReadinessScore)
        assertEquals(CapabilityAvailability.AVAILABLE, report.gpu.availability)
        assertEquals(CapabilityAvailability.AVAILABLE, report.vulkan.availability)
        assertTrue(report.strengths.any { it.contains("Adreno", ignoreCase = true) })
    }

    @Test
    fun `ram core count and 120hz alone never promote entry or unknown gpu to high performance`() {
        val entryGpuHighRam = buildProfile(
            ramGb = 8.0f,
            cores = 8,
            glRenderer = "Adreno (TM) 610",
            glVendor = "Qualcomm",
            isVulkanSupported = true,
            vulkanLevelInt = 0,
            maxHz = 120f
        )
        assertNotEquals(CapabilityTier.HIGH_PERFORMANCE, entryGpuHighRam.tier)

        val unknownGpuHighRam = buildProfile(
            ramGb = 12.0f,
            cores = 8,
            glRenderer = "SwiftShader Emulator GPU",
            glVendor = "Google",
            isGpuProbeSuccess = true,
            isVulkanSupported = false,
            maxHz = 120f
        )
        assertNotEquals(CapabilityTier.HIGH_PERFORMANCE, unknownGpuHighRam.tier)

        val failedGpuHighRam = buildProfile(
            ramGb = 16.0f,
            cores = 8,
            glRenderer = null,
            glVendor = null,
            isGpuProbeSuccess = false,
            isVulkanSupported = false,
            maxHz = 144f
        )
        assertNotEquals(CapabilityTier.HIGH_PERFORMANCE, failedGpuHighRam.tier)
    }

    @Test
    fun `vulkan probe reads package manager features honestly instead of hardcoding gles string`() {
        val pm = app.packageManager
        val shadowPm = shadowOf(pm)

        // Initially absent -> Unsupported
        val unsupported = DeviceCapabilityProbe.probeVulkan(app)
        assertFalse(unsupported.isSupported)
        assertFalse(unsupported.statusLabel.contains("GLES", ignoreCase = true))

        // Declare Vulkan hardware level feature in Robolectric PackageManager
        shadowPm.setSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL, true)

        val supported = DeviceCapabilityProbe.probeVulkan(app)
        assertTrue(supported.isSupported)
        assertFalse(supported.statusLabel.contains("GLES", ignoreCase = true))
        assertEquals("Vulkan 1.3", DeviceCapabilityProbe.formatVulkanVersionCode((1 shl 22) or (3 shl 12)))
        assertEquals("Vulkan 1.1.128", DeviceCapabilityProbe.formatVulkanVersionCode((1 shl 22) or (1 shl 12) or 128))

        // Verify Vulkan 1.3 Level 1 flows cleanly into ZeroXDeviceIqEngine report
        DeviceCapabilityProbe.vulkanProbeProviderForTesting = {
            VulkanProbeResult(
                isSupported = true,
                hardwareLevel = 1,
                hardwareLevelLabel = "Level 1 (Full Hardware)",
                hardwareVersionCode = (1 shl 22) or (3 shl 12),
                versionFormatted = "Vulkan 1.3",
                statusLabel = "Vulkan 1.3 (Level 1)"
            )
        }
        DeviceCapabilityProbe.eglProbeProviderForTesting = {
            GpuCapability("Adreno (TM) 740", "Qualcomm", "OpenGL ES 3.2", "Detected via GLES Context", true, null, "Adreno 740")
        }
        val probedProfile = runBlocking { DeviceCapabilityProbe.probe(app, force = true) }
        assertEquals("Vulkan 1.3 (Level 1)", probedProfile.gpu.vulkanHardwareLevel)
        assertTrue(probedProfile.gpu.isVulkanSupported)
        assertEquals(1, probedProfile.gpu.vulkanLevelInt)
    }

    @Test
    fun `cpu frequency availability reflects actual CpuTelemetryEngine sysfs discovery`() = runBlocking {
        // 1. Readable sysfs policy cluster
        val cpuRoot = tempFolder.newFolder("cpu_readable")
        val policy0 = File(cpuRoot, "cpufreq/policy0").apply { mkdirs() }
        File(policy0, "scaling_cur_freq").writeText("1800000\n")
        File(policy0, "scaling_max_freq").writeText("2400000\n")
        File(policy0, "cpuinfo_max_freq").writeText("2800000\n")
        File(policy0, "affected_cpus").writeText("0-3\n")

        CpuTelemetryEngine.configureForTesting(
            CpuTelemetryEnvironment(
                cpuSysfsRoot = cpuRoot,
                procStatFile = File(tempFolder.root, "missing_proc_stat")
            )
        )
        DeviceCapabilityProbe.eglProbeProviderForTesting = {
            GpuCapability("Adreno (TM) 730", "Qualcomm", "OpenGL ES 3.2", "Vulkan 1.1", true, null, "Adreno 730")
        }

        val profileReadable = DeviceCapabilityProbe.probe(app, force = true)
        assertTrue(profileReadable.cpu.cpuFrequencyInfoAvailable)
        assertEquals(2800, profileReadable.cpu.peakReadableMaxMhz)
        assertTrue(profileReadable.cpu.clustersSummary.isNotEmpty())

        // 2. Restricted / empty sysfs
        val emptyCpuRoot = tempFolder.newFolder("cpu_empty")
        CpuTelemetryEngine.configureForTesting(
            CpuTelemetryEnvironment(
                cpuSysfsRoot = emptyCpuRoot,
                procStatFile = File(tempFolder.root, "missing_proc_stat2")
            )
        )
        val profileUnavail = DeviceCapabilityProbe.probe(app, force = true)
        assertFalse(profileUnavail.cpu.cpuFrequencyInfoAvailable)
    }

    @Test
    fun `disk capability cache restores across memory clear and invalidates on build fingerprint change`() = runBlocking {
        DeviceCapabilityProbe.resetAllTestOverrides(app)
        var fp = "zerox/test/build_v1"
        DeviceCapabilityProbe.buildFingerprintProviderForTesting = { fp }

        val first = DeviceCapabilityProbe.probe(app, force = true)
        assertEquals("zerox/test/build_v1", first.buildFingerprint)

        // Clear in-memory cache ONLY; disk SharedPreferences should satisfy non-forced probe
        DeviceCapabilityProbe.resetCacheForTesting(app, clearPrefs = false)
        val loadedFromDisk = DeviceCapabilityProbe.loadFromPrefs(app, "zerox/test/build_v1")
        assertNotNull(loadedFromDisk)
        assertEquals(first.probedAtMs, loadedFromDisk!!.probedAtMs)

        // Change fingerprint -> disk cache misses cleanly
        fp = "zerox/test/build_v2_ota"
        assertNull(DeviceCapabilityProbe.loadFromPrefs(app, fp))

        // Corrupt JSON -> recovers cleanly without crashing
        app.getSharedPreferences(DeviceCapabilityProbe.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(DeviceCapabilityProbe.KEY_CACHE_VERSION, DeviceCapabilityProbe.CACHE_SCHEMA_VERSION)
            .putString(DeviceCapabilityProbe.KEY_BUILD_FINGERPRINT, fp)
            .putString(DeviceCapabilityProbe.KEY_PROFILE_JSON, "{corrupted_json")
            .commit()
        assertNull(DeviceCapabilityProbe.loadFromPrefs(app, fp))
    }

    @Test
    fun `thermal hal exception and NaN never crash or fabricate values`() = runBlocking {
        ThermalMonitor.simulateHalFailureForTesting = true
        DeviceCapabilityProbe.thermalHeadroomProviderForTesting = { Float.NaN }
        DeviceCapabilityProbe.eglProbeProviderForTesting = {
            GpuCapability("Mali-G78", "ARM", "OpenGL ES 3.2", "Vulkan 1.1", true, null, "Mali-G78")
        }

        val report = ZeroXDeviceIqEngine.collectAndEvaluate(app, forceHardwareRefresh = true)
        assertFalse(report.thermal.isThermalHeadroomSupported)
        assertTrue(report.thermal.thermalHeadroom < 0f)
        assertTrue(report.unavailableSignals.isNotEmpty())
    }
}
