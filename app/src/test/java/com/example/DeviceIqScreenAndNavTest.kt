package com.example

import android.app.Application
import android.os.PowerManager
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DeviceControlScreen
import com.example.ui.screens.DeviceIqScreen
import com.example.ui.screens.ToolsHubScreen
import com.example.ui.theme.GameBoostTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceIqScreenAndNavTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleReport(): DeviceIqReport {
        val ram = RamCapability(8.0f, 4.4f, false, false, 256, 512, "8.0 GB Total")
        val cpu = CpuCapability(
            socModel = "Snapdragon 8 Gen 2",
            socManufacturer = "Qualcomm",
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            availableProcessors = 8,
            cpuFrequencyInfoAvailable = true,
            summary = "8 Cores",
            clustersSummary = listOf("Cluster 0: Max 2020 MHz", "Cluster 7: Max 3200 MHz"),
            peakReadableMaxMhz = 3200,
            adpfHeadroomSupported = false
        )
        val gpu = GpuCapability(
            glRenderer = "Adreno (TM) 740",
            glVendor = "Qualcomm",
            glVersion = "OpenGL ES 3.2",
            vulkanHardwareLevel = "Vulkan 1.3 (Level 1)",
            isProbeSuccess = true,
            probeError = null,
            summary = "Adreno 740",
            gpuFamily = GpuFamily.ADRENO,
            gpuTier = GpuPerformanceTier.FLAGSHIP,
            isVulkanSupported = true,
            vulkanLevelInt = 1,
            vulkanVersionText = "Vulkan 1.3"
        )
        val display = DisplayCapability(120f, listOf(60f, 90f, 120f), "1080 x 2400 px", "120 Hz", maxRefreshRateHz = 120f)
        val thermal = ThermalCapability(0, "None (Normal)", true, 0.88f, emptyList(), "SUPPORTED_READABLE", "Normal")
        val profile = DeviceCapabilityProfile(
            buildFingerprint = "sample/fp",
            tier = CapabilityTier.HIGH_PERFORMANCE,
            confidenceScore = 92,
            classificationEvidence = listOf("GPU Adreno 740", "RAM 8.0 GB"),
            ram = ram,
            cpu = cpu,
            gpu = gpu,
            display = display,
            thermal = thermal,
            oemGamingApps = listOf(OemGamingFeature("Samsung Game Launcher", "com.samsung.android.game.gametools", null, true)),
            probedAtMs = 1L
        )
        val stats = DeviceStats(
            totalMemoryGb = 8.0f,
            availableMemoryGb = 4.4f,
            totalStorageGb = 128f,
            availableStorageGb = 64f,
            storageUsagePercent = 50,
            powerManagerThermalStatusCode = PowerManager.THERMAL_STATUS_NONE,
            isThermalStatusSupported = true,
            thermalHeadroom = 0.88f,
            isThermalHeadroomSupported = true,
            batteryTemperatureC = 33.2f
        )
        return ZeroXDeviceIqEngine.evaluate(
            profile = profile,
            stats = stats,
            manufacturer = "Samsung",
            brand = "Galaxy",
            model = "S23"
        )
    }

    @Test
    fun `device iq screen renders overview strengths all 8 domains and triggers refresh and back`() {
        var refreshCalled = false
        var backCalled = false
        val report = sampleReport()

        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(412.dp, 880.dp))
            ) {
                GameBoostTheme {
                    DeviceIqScreen(
                        report = report,
                        isRefreshing = false,
                        onRefresh = { refreshCalled = true },
                        onBackClick = { backCalled = true }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("device_iq_overview_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("device_iq_tier_badge").assertIsDisplayed()

        val listNode = composeTestRule.onNodeWithTag("device_iq_lazy_column")
        val scrollTags = listOf(
            "device_iq_runtime_card",
            "device_iq_strengths_card",
            "device_iq_bottlenecks_card",
            "device_iq_card_ram",
            "device_iq_card_cpu",
            "device_iq_card_gpu",
            "device_iq_card_vulkan",
            "device_iq_card_display",
            "device_iq_card_storage",
            "device_iq_card_thermal",
            "device_iq_card_platform",
            "device_iq_unavailable_card",
            "device_iq_recommendations_card"
        )
        for (tag in scrollTags) {
            listNode.performScrollToNode(hasTestTag(tag))
            composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
        }

        listNode.performScrollToNode(hasTestTag("device_iq_refresh_button"))
        composeTestRule.onNodeWithTag("device_iq_refresh_button").performClick()
        composeTestRule.onNodeWithTag("device_iq_back_button").performClick()
        assertTrue(refreshCalled)
        assertTrue(backCalled)
    }

    @Test
    fun `device iq screen adapts to wide tablet viewport without clipping`() {
        val report = sampleReport()
        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(800.dp, 1000.dp))
            ) {
                GameBoostTheme {
                    DeviceIqScreen(
                        report = report,
                        onRefresh = {},
                        onBackClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("device_iq_overview_card").assertIsDisplayed()
        val listNode = composeTestRule.onNodeWithTag("device_iq_lazy_column")
        listNode.performScrollToNode(hasTestTag("device_iq_card_ram"))
        composeTestRule.onNodeWithTag("device_iq_card_ram").assertIsDisplayed()
        composeTestRule.onNodeWithTag("device_iq_card_cpu").assertIsDisplayed()
    }

    @Test
    fun `tools hub launcher card triggers device iq navigation`() {
        var toolsNavTriggered = false
        composeTestRule.setContent {
            GameBoostTheme {
                ToolsHubScreen(
                    onNavigateToScan = {},
                    onNavigateToNetwork = {},
                    onNavigateToAim = {},
                    onNavigateToLab = {},
                    onNavigateToDeviceControl = {},
                    onNavigateToDeviceIq = { toolsNavTriggered = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tool_card_device_iq").performClick()
        assertTrue(toolsNavTriggered)
    }

    @Test
    fun `device control capability card triggers device iq navigation`() {
        var deviceControlNavTriggered = false
        composeTestRule.setContent {
            GameBoostTheme {
                DeviceControlScreen(
                    capabilities = DeviceCapabilities(),
                    capabilityProfile = sampleReport().capabilityProfile,
                    controlState = SystemControlState(),
                    savedSystemState = null,
                    profileApplyMessage = null,
                    onRefreshCapabilities = {},
                    onProbeCapabilities = {},
                    onApplyProfile = { _, _, _ -> },
                    onRestoreOriginals = {},
                    onUpdateBrightness = { _, _, _ -> },
                    onUpdateTimeout = { _, _ -> },
                    onUpdateAutoRotate = { _, _ -> },
                    onUpdateDndFilter = { _, _ -> },
                    onLaunchOemGamingSpace = { false },
                    onClearMessage = {},
                    onBackClick = {},
                    onNavigateToDeviceIq = { deviceControlNavTriggered = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("device_control_lazy_column")
            .performScrollToNode(hasTestTag("device_control_open_device_iq_button"))
        composeTestRule.onNodeWithTag("device_control_open_device_iq_button")
            .performScrollTo()
            .performClick()
        assertTrue(deviceControlNavTriggered)
    }

    @Test
    fun `dashboard overflow menu and telemetry card trigger device iq navigation`() {
        var dashboardNavCount = 0
        composeTestRule.setContent {
            GameBoostTheme {
                DashboardScreen(
                    stats = DeviceStats(),
                    networkStats = NetworkStats(),
                    bottleneckAnalysis = null,
                    onRunScanClick = {},
                    onOpenChecklistClick = {},
                    onNavigateToDeviceIq = { dashboardNavCount++ }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_menu_button").performClick()
        composeTestRule.onNodeWithTag("dashboard_menu_item_device_iq").performClick()
        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_open_device_iq_button"))
        composeTestRule.onNodeWithTag("dashboard_open_device_iq_button")
            .performScrollTo()
            .performClick()
        assertTrue(dashboardNavCount == 2)
    }
}
