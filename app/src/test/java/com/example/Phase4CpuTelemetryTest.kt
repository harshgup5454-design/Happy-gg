package com.example

import android.app.Application
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.ui.screens.DashboardCpuHardwareTelemetryCard
import com.example.ui.screens.DashboardScreen
import com.example.ui.theme.GameBoostTheme
import com.example.viewmodel.GameBoostViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4CpuTelemetryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        CpuTelemetryEngine.resetForTesting()
    }

    @After
    fun tearDown() {
        CpuTelemetryEngine.resetForTesting()
    }

    private fun createSysfsTree(): File = tempFolder.newFolder("sys_cpu")

    private fun writeFile(dir: File, relativePath: String, content: String): File {
        val target = File(dir, relativePath)
        target.parentFile?.mkdirs()
        target.writeText(content)
        return target
    }

    @Test
    fun `capability discovery runs once per session and caches denied paths without retries`() {
        val sysRoot = createSysfsTree()
        writeFile(sysRoot, "online", "0-7\n")
        writeFile(sysRoot, "cpufreq/policy0/affected_cpus", "0 1 2 3\n")
        val deniedCurFile = writeFile(sysRoot, "cpufreq/policy0/scaling_cur_freq", "1804800\n")
        writeFile(sysRoot, "cpufreq/policy0/cpuinfo_max_freq", "2000000\n")

        val accessCounts = mutableMapOf<String, Int>()
        CpuTelemetryEngine.configureForTesting(
            CpuTelemetryEnvironment(
                cpuSysfsRoot = sysRoot,
                procStatFile = File(tempFolder.root, "missing_stat"),
                sdkIntProvider = { 34 },
                logicalCoreCountProvider = { 8 },
                filePermissionChecker = { file ->
                    accessCounts[file.absolutePath] = (accessCounts[file.absolutePath] ?: 0) + 1
                    file.absolutePath != deniedCurFile.absolutePath
                }
            )
        )

        val stats = DeviceStats(cpuModel = "Snapdragon Test", cpuCores = 8)
        val snap1 = CpuTelemetryEngine.collectSnapshot(app, stats)
        val snap2 = CpuTelemetryEngine.collectSnapshot(app, stats)
        val snap3 = CpuTelemetryEngine.collectSnapshot(app, stats)

        assertEquals(1, snap1.capabilityState?.discoveryCount)
        assertEquals(1, snap3.capabilityState?.discoveryCount)
        assertEquals(CpuAccessStatus.PARTIAL, snap1.capabilityState?.frequencyAccessStatus)
        assertEquals(MeasurementKind.UNAVAILABLE, snap1.frequencySection.measurementKind)
        assertNull(snap1.frequencySection.clusters.first().currentFreqMhz)
        assertEquals(2000, snap1.frequencySection.clusters.first().cpuinfoMaxFreqMhz)
        // scaling_cur_freq was denied during discovery and NEVER re-checked on snap2 or snap3
        assertEquals(1, accessCounts[deniedCurFile.absolutePath])
        assertNull(snap2.frequencySection.clusters.first().currentFreqMhz)
        assertNull(snap3.frequencySection.clusters.first().currentFreqMhz)
    }

    @Test
    fun `cluster policy frequency parsing and kHz to MHz conversion work accurately`() {
        val sysRoot = createSysfsTree()
        writeFile(sysRoot, "online", "0-7\n")
        writeFile(sysRoot, "cpufreq/policy0/affected_cpus", "0-3\n")
        writeFile(sysRoot, "cpufreq/policy0/scaling_cur_freq", "1804800\n")
        writeFile(sysRoot, "cpufreq/policy0/scaling_max_freq", "2016000\n")
        writeFile(sysRoot, "cpufreq/policy0/cpuinfo_max_freq", "2016000\n")

        writeFile(sysRoot, "cpufreq/policy4/affected_cpus", "4 5 6 7\n")
        writeFile(sysRoot, "cpufreq/policy4/scaling_cur_freq", "2496000\n")
        writeFile(sysRoot, "cpufreq/policy4/scaling_max_freq", "2841600\n")

        CpuTelemetryEngine.configureForTesting(
            CpuTelemetryEnvironment(
                cpuSysfsRoot = sysRoot,
                procStatFile = File(tempFolder.root, "missing_stat"),
                sdkIntProvider = { 34 },
                logicalCoreCountProvider = { 8 }
            )
        )

        val snap = CpuTelemetryEngine.collectSnapshot(app, DeviceStats(cpuCores = 8))

        assertEquals(CpuFreqDiscoveryMode.POLICY_CLUSTERS, snap.capabilityState?.discoveryMode)
        assertEquals(MeasurementKind.MEASURED, snap.frequencySection.measurementKind)
        assertEquals(2, snap.frequencySection.clusters.size)
        assertEquals(1804, snap.frequencySection.clusters[0].currentFreqMhz)
        assertEquals(2016, snap.frequencySection.clusters[0].scalingMaxFreqMhz)
        assertEquals(2496, snap.frequencySection.clusters[1].currentFreqMhz)
        assertEquals(2841, snap.frequencySection.clusters[1].scalingMaxFreqMhz)
        assertEquals(8, snap.onlineCoreCount)
        assertNull(CpuTelemetryEngine.parseKhzToMhz("-500"))
        assertNull(CpuTelemetryEngine.parseKhzToMhz("not_a_number"))
    }

    @Test
    fun `legacy per-core cpufreq fallback works when policy directories are absent`() {
        val sysRoot = createSysfsTree()
        writeFile(sysRoot, "online", "0-1\n")
        writeFile(sysRoot, "cpu0/cpufreq/scaling_cur_freq", "1400000\n")
        writeFile(sysRoot, "cpu0/cpufreq/cpuinfo_max_freq", "1800000\n")
        writeFile(sysRoot, "cpu1/cpufreq/scaling_cur_freq", "1500000\n")
        writeFile(sysRoot, "cpu1/cpufreq/cpuinfo_max_freq", "1800000\n")

        CpuTelemetryEngine.configureForTesting(
            CpuTelemetryEnvironment(
                cpuSysfsRoot = sysRoot,
                procStatFile = File(tempFolder.root, "missing_stat"),
                sdkIntProvider = { 29 },
                logicalCoreCountProvider = { 2 }
            )
        )

        val snap = CpuTelemetryEngine.collectSnapshot(app, DeviceStats(cpuCores = 2))
        assertEquals(CpuFreqDiscoveryMode.LEGACY_PER_CORE, snap.capabilityState?.discoveryMode)
        assertEquals(2, snap.frequencySection.clusters.size)
        assertEquals(1400, snap.frequencySection.clusters[0].currentFreqMhz)
        assertEquals(1500, snap.frequencySection.clusters[1].currentFreqMhz)
    }

    @Test
    fun `hotplugged offline cluster and missing files are handled gracefully without fabricating zero MHz`() {
        val sysRoot = createSysfsTree()
        writeFile(sysRoot, "online", "0-3\n") // cores 4-7 offline!
        writeFile(sysRoot, "cpufreq/policy0/affected_cpus", "0-3\n")
        writeFile(sysRoot, "cpufreq/policy0/scaling_cur_freq", "1612800\n")
        writeFile(sysRoot, "cpufreq/policy0/cpuinfo_max_freq", "2000000\n")

        writeFile(sysRoot, "cpufreq/policy4/affected_cpus", "4-7\n")
        writeFile(sysRoot, "cpufreq/policy4/cpuinfo_max_freq", "2800000\n")
        // policy4 scaling_cur_freq missing (ENOENT due to hotplug)

        CpuTelemetryEngine.configureForTesting(
            CpuTelemetryEnvironment(
                cpuSysfsRoot = sysRoot,
                procStatFile = File(tempFolder.root, "missing_stat"),
                sdkIntProvider = { 34 },
                logicalCoreCountProvider = { 8 }
            )
        )

        val snap = CpuTelemetryEngine.collectSnapshot(app, DeviceStats(cpuCores = 8))
        val cluster0 = snap.frequencySection.clusters[0]
        val cluster4 = snap.frequencySection.clusters[1]

        assertEquals(4, snap.onlineCoreCount)
        assertTrue(cluster0.isOnline)
        assertEquals(1612, cluster0.currentFreqMhz)

        assertFalse(cluster4.isOnline)
        assertEquals(0, cluster4.onlineCoreCount)
        assertNull(cluster4.currentFreqMhz)
        assertEquals(MeasurementKind.UNAVAILABLE, cluster4.measurementKind)
        assertTrue(cluster4.statusNote.contains("offline", ignoreCase = true))
    }

    @Test
    fun `missing cpufreq directory leaves frequency unavailable with zero fabrication`() {
        val missingRoot = File(tempFolder.root, "does_not_exist")
        CpuTelemetryEngine.configureForTesting(
            CpuTelemetryEnvironment(
                cpuSysfsRoot = missingRoot,
                procStatFile = File(tempFolder.root, "missing_stat"),
                sdkIntProvider = { 33 },
                logicalCoreCountProvider = { 8 }
            )
        )

        val snap = CpuTelemetryEngine.collectSnapshot(app, DeviceStats(cpuCores = 8))
        assertEquals(MeasurementKind.UNAVAILABLE, snap.frequencySection.measurementKind)
        assertTrue(snap.frequencySection.clusters.isEmpty())
        assertNotNull(snap.frequencySection.restrictionReason)
    }

    @Test
    fun `Android 8 plus isolates proc stat while Android 7 computes real delta when readable`() {
        val procStat = File(tempFolder.root, "proc_stat").apply {
            writeText(
                """
                cpu  1000 0 500 8500 0 0 0 0
                cpu0 500 0 250 4250 0 0 0 0
                cpu1 500 0 250 4250 0 0 0 0
                """.trimIndent()
            )
        }

        // Android 12 (API 31): SELinux isolates /proc/stat and ADPF CpuHeadroom requires Android 16+
        CpuTelemetryEngine.configureForTesting(
            CpuTelemetryEnvironment(
                cpuSysfsRoot = File(tempFolder.root, "missing_sysfs"),
                procStatFile = procStat,
                sdkIntProvider = { 31 }
            )
        )
        val api31Snap = CpuTelemetryEngine.collectSnapshot(app, DeviceStats(cpuCores = 2))
        assertEquals(MeasurementKind.UNAVAILABLE, api31Snap.utilizationSection.measurementKind)
        assertNull(api31Snap.utilizationSection.systemUsagePercent)
        assertTrue(api31Snap.utilizationSection.perCoreUsagePercent.isEmpty())
        assertTrue(api31Snap.utilizationSection.restrictionReason?.contains("Android 8+") == true)
        assertEquals(MeasurementKind.UNAVAILABLE, api31Snap.headroomSection.measurementKind)
        assertFalse(api31Snap.headroomSection.isApiSupported)
        assertTrue(api31Snap.headroomSection.unavailableReason?.contains("Android 16+") == true)

        // Android 7.0 (API 24): /proc/stat accessible -> first sample calibrates, second computes exact %
        CpuTelemetryEngine.configureForTesting(
            CpuTelemetryEnvironment(
                cpuSysfsRoot = File(tempFolder.root, "missing_sysfs"),
                procStatFile = procStat,
                sdkIntProvider = { 24 }
            )
        )
        val firstApi24 = CpuTelemetryEngine.collectSnapshot(app, DeviceStats(cpuCores = 2))
        assertEquals(MeasurementKind.UNAVAILABLE, firstApi24.utilizationSection.measurementKind)
        assertNull(firstApi24.utilizationSection.systemUsagePercent)

        // Advance total +1000 jiffies: busy +400, idle +600 => 40% system, cpu0 50%, cpu1 30%
        procStat.writeText(
            """
            cpu  1300 0 600 9100 0 0 0 0
            cpu0 700 0 300 4500 0 0 0 0
            cpu1 600 0 300 4600 0 0 0 0
            """.trimIndent()
        )
        val secondApi24 = CpuTelemetryEngine.collectSnapshot(app, DeviceStats(cpuCores = 2))
        assertEquals(MeasurementKind.MEASURED, secondApi24.utilizationSection.measurementKind)
        assertEquals(40, secondApi24.utilizationSection.systemUsagePercent)
        assertEquals(listOf(50, 30), secondApi24.utilizationSection.perCoreUsagePercent)
    }

    @Test
    fun `Android 16 CPU headroom respects API availability NaN fallback and minInterval rate limit`() {
        var elapsedMs = 10_000L
        var providerCalls = 0
        var nextProbe = CpuHeadroomProbeResult(headroomPercent = 64.0f, minIntervalMillis = 3000L)

        CpuTelemetryEngine.configureForTesting(
            CpuTelemetryEnvironment(
                cpuSysfsRoot = File(tempFolder.root, "missing_sysfs"),
                procStatFile = File(tempFolder.root, "missing_stat"),
                sdkIntProvider = { 36 },
                elapsedRealtimeMsProvider = { elapsedMs },
                cpuHeadroomProvider = {
                    providerCalls++
                    nextProbe
                }
            )
        )

        val snap1 = CpuTelemetryEngine.collectSnapshot(app, DeviceStats(cpuCores = 8))
        assertEquals(MeasurementKind.ESTIMATED, snap1.headroomSection.measurementKind)
        assertTrue(snap1.headroomSection.isApiSupported)
        assertEquals(64.0f, snap1.headroomSection.headroomPercent ?: -1f, 0.01f)
        assertEquals(1, providerCalls) // probed once at discovery

        // 1s later (< 3000ms minInterval) -> reuses cached headroom without querying SystemHealthManager again
        elapsedMs += 1000L
        val snap2 = CpuTelemetryEngine.collectSnapshot(app, DeviceStats(cpuCores = 8))
        assertEquals(1, providerCalls)
        assertEquals(64.0f, snap2.headroomSection.headroomPercent ?: -1f, 0.01f)

        // 4s later (> 3000ms minInterval) and HAL returns unsupported/NaN -> UNAVAILABLE, never fabricated
        elapsedMs += 4000L
        nextProbe = CpuHeadroomProbeResult(
            headroomPercent = null,
            minIntervalMillis = 3000L,
            statusNote = "Device HAL returned NaN"
        )
        val snap3 = CpuTelemetryEngine.collectSnapshot(app, DeviceStats(cpuCores = 8))
        assertEquals(2, providerCalls)
        assertEquals(MeasurementKind.UNAVAILABLE, snap3.headroomSection.measurementKind)
        assertNull(snap3.headroomSection.headroomPercent)
        assertFalse(snap3.headroomSection.isApiSupported)
        assertTrue(snap3.headroomSection.unavailableReason?.contains("NaN") == true)
    }

    @Test
    fun `thermal section reuses DeviceStats without duplicate polling and preserves DeviceHealthReport weights`() = runBlocking {
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        Shadows.shadowOf(pm).setCurrentThermalStatus(PowerManager.THERMAL_STATUS_MODERATE)

        val batteryIntent = android.content.Intent(android.content.Intent.ACTION_BATTERY_CHANGED).apply {
            putExtra(BatteryManager.EXTRA_LEVEL, 76)
            putExtra(BatteryManager.EXTRA_SCALE, 100)
            putExtra(BatteryManager.EXTRA_TEMPERATURE, 392)
        }
        app.sendStickyBroadcast(batteryIntent)

        // Verify direct DeviceStats passthrough with unavailable headroom (-1f)
        val statsWithThermal = DeviceStats(
            powerManagerThermalStatusCode = PowerManager.THERMAL_STATUS_SEVERE,
            powerManagerThermalStatus = "Severe (OS reports thermal throttling active)",
            isThermalStatusSupported = true,
            thermalHeadroom = 0.22f,
            isThermalHeadroomSupported = true,
            batteryTemperatureC = 41.5f
        )
        val snap = CpuTelemetryEngine.collectSnapshot(app, statsWithThermal)
        assertEquals(MeasurementKind.MEASURED, snap.thermalSection.measurementKind)
        assertEquals(PowerManager.THERMAL_STATUS_SEVERE, snap.thermalSection.statusCode)
        assertEquals(0.22f, snap.thermalSection.thermalHeadroom, 0.001f)
        assertEquals(41.5f, snap.thermalSection.batteryTempC, 0.01f)

        val unavailableStats = DeviceStats(
            isThermalStatusSupported = false,
            powerManagerThermalStatusCode = -1,
            powerManagerThermalStatus = "Unavailable",
            isThermalHeadroomSupported = false,
            thermalHeadroom = -1f,
            batteryTemperatureC = 0f
        )
        val unavailableSnap = CpuTelemetryEngine.collectSnapshot(app, unavailableStats)
        assertEquals(MeasurementKind.UNAVAILABLE, unavailableSnap.thermalSection.measurementKind)

        // Verify ViewModel exposes cpuTelemetry on refreshStats without breaking DeviceHealthReport weights
        val viewModel = GameBoostViewModel(app)
        viewModel.refreshStats(app)
        delay(350)

        val report = viewModel.deviceHealthReport.value
        assertNotNull(report)
        assertEquals(100, report!!.factors.sumOf { it.maxPoints })
        assertEquals(listOf(30, 25, 20, 15, 10), report.factors.map { it.maxPoints })

        val vmCpu = viewModel.cpuTelemetry.value
        assertNotNull(vmCpu.capabilityState)
        assertEquals(viewModel.deviceStats.value.powerManagerThermalStatusCode, vmCpu.thermalSection.statusCode)
    }

    @Test
    fun `dashboard renders compact CPU & Thermal card with separated sections and honest unavailable labels`() {
        val sampleTelemetry = CpuTelemetrySnapshot(
            socModel = "Qualcomm SM8550",
            logicalCoreCount = 8,
            onlineCoreCount = 8,
            frequencySection = CpuFrequencySection(
                clusters = listOf(
                    CpuClusterTelemetry(
                        id = "policy0",
                        label = "Cluster 0 (Cores 0–3)",
                        affectedCpus = listOf(0, 1, 2, 3),
                        onlineCoreCount = 4,
                        isOnline = true,
                        currentFreqMhz = 1804,
                        scalingMaxFreqMhz = 2016,
                        cpuinfoMaxFreqMhz = 2016,
                        measurementKind = MeasurementKind.MEASURED,
                        statusNote = "1804 / 2016 MHz"
                    )
                ),
                measurementKind = MeasurementKind.MEASURED,
                onlineCoreCount = 8,
                totalLogicalCores = 8,
                summary = "1/1 clusters active · Peak 1804 MHz · 8/8 cores online"
            ),
            headroomSection = CpuHeadroomSection(
                headroomPercent = null,
                isApiSupported = false,
                measurementKind = MeasurementKind.UNAVAILABLE,
                summary = "Unavailable on Android 14",
                unavailableReason = "Requires Android 16+ ADPF (SystemHealthManager.getCpuHeadroom)"
            ),
            utilizationSection = CpuUtilizationSection(
                systemUsagePercent = null,
                perCoreUsagePercent = emptyList(),
                measurementKind = MeasurementKind.UNAVAILABLE,
                summary = "OS-isolated on Android 8+",
                restrictionReason = "Isolated by Android 8+ SELinux policy (per-core & cross-app /proc/stat blocked)"
            ),
            thermalSection = ThermalHardwareSection(
                statusCode = PowerManager.THERMAL_STATUS_NONE,
                statusLabel = "Normal (No throttling reported by OS)",
                isThermalStatusSupported = true,
                thermalHeadroom = 0.85f,
                isThermalHeadroomSupported = true,
                batteryTempC = 34.2f,
                measurementKind = MeasurementKind.MEASURED,
                summary = "Normal · 85% headroom · 34.2°C battery"
            )
        )

        composeTestRule.setContent {
            GameBoostTheme {
                DashboardScreen(
                    stats = DeviceStats(
                        deviceModel = "ZeroX Phone",
                        cpuModel = "Qualcomm SM8550",
                        displayRefreshRate = 120f,
                        batteryTemperatureC = 34.2f,
                        isThermalStatusSupported = true,
                        powerManagerThermalStatus = "Normal (No throttling reported by OS)"
                    ),
                    networkStats = NetworkStats(),
                    bottleneckAnalysis = null,
                    cpuTelemetry = sampleTelemetry,
                    onRunScanClick = {},
                    onOpenChecklistClick = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_cpu_hardware_card"))
        composeTestRule.onNodeWithTag("dashboard_cpu_hardware_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cpu_section_frequency").assertIsDisplayed()
        composeTestRule.onNodeWithText("1804 / 2016 MHz").assertIsDisplayed()

        // Scroll slightly further so bottom sub-panels of the card enter the default test viewport
        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_telemetry_advisor_card"))

        composeTestRule.onNodeWithTag("cpu_section_headroom").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cpu_section_utilization").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cpu_section_thermal").assertIsDisplayed()

        composeTestRule.onNodeWithText("Requires Android 16+ ADPF (SystemHealthManager.getCpuHeadroom)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Isolated by Android 8+ SELinux policy (per-core & cross-app /proc/stat blocked)").assertIsDisplayed()
    }
}
