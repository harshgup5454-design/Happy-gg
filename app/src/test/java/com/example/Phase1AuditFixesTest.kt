package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.ui.screens.NetworkScreen
import com.example.ui.screens.SmartAimControlCenterSection
import com.example.ui.theme.GameBoostTheme
import com.example.viewmodel.GameBoostViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase1AuditFixesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testDeviceMonitorTelemetryCacheDeduplicatesWithinWindow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        DeviceMonitor.invalidateCache()

        val first = DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 1500L)
        val second = DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 1500L)

        // Within the 1.5s dedup window, the exact cached snapshot reference is reused
        assertSame(first, second)

        DeviceMonitor.invalidateCache()
        val afterInvalidation = DeviceMonitor.getDeviceStatsCached(context, maxAgeMs = 1500L)
        assertNotSame(first, afterInvalidation)
    }

    @Test
    fun testViewModelSyncsStatusesWithoutEagerBitmapLoadingAndReleasesCache() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = GameBoostViewModel(app)

        vm.syncInstalledGameStatuses(app)
        // Must not populate heavy icon bitmap list at startup
        assertTrue(vm.installedApps.value.isEmpty())

        // Release cache safely remains idempotent
        vm.releaseTransientUiCaches()
        assertTrue(vm.installedApps.value.isEmpty())
    }

    @Test
    fun testNetworkScreenShowsNotMeasuredForUploadInsteadOfFakeLinkBandwidth() {
        composeTestRule.setContent {
            GameBoostTheme {
                NetworkScreen(
                    stats = NetworkStats(
                        isConnected = true,
                        connectionType = "Wi-Fi",
                        downloadSpeedMbps = 0f,
                        uploadSpeedMbps = 866f, // even if an old record had link est, UI must never display it as measured upload
                        isDownloadMeasured = false,
                        isUploadMeasured = false,
                        linkDownstreamEstMbps = 866f,
                        linkUpstreamEstMbps = 433f
                    ),
                    isSpeedTesting = false,
                    speedTestProgress = 0f,
                    networkHistory = emptyList(),
                    onTestPing = {},
                    onStartSpeedTest = {},
                    onCancelSpeedTest = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("network_screen_lazy_column")
            .performScrollToNode(hasText("HTTP Upload Probe"))
        composeTestRule.onNodeWithText("HTTP Upload Probe").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not Measured").assertIsDisplayed()
        composeTestRule.onNodeWithText("OS link cap est: ~433 Mbps").assertIsDisplayed()
        composeTestRule.onNodeWithText("Link Upstream Est.").assertDoesNotExist()
        composeTestRule.onNodeWithText("866.0 Mbps").assertDoesNotExist()
    }

    @Test
    fun testSmartAimControlCenterDisplaysHonestPresetAssistantLabels() {
        composeTestRule.setContent {
            GameBoostTheme {
                SmartAimControlCenterSection(
                    controlState = SmartAimControlState(isMasterEnabled = true),
                    gyroState = GyroscopeTelemetry(),
                    deviceSpecs = null,
                    savedProfiles = emptyList(),
                    onMasterSwitchChanged = {},
                    onModeSelected = {},
                    onGameSelected = {},
                    onApplyPreset = { _, _ -> },
                    onCalibrateGyro = {},
                    onSelectProfile = {},
                    onExportProfiles = {},
                    onImportProfiles = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("SENSITIVITY & GYRO PRESET ASSISTANT").assertIsDisplayed()
        composeTestRule.onNodeWithText("Preset Guide Active (Manual in-game setup)").assertIsDisplayed()
        composeTestRule.onNodeWithText("TARGET GAME PRESET REFERENCE").assertIsDisplayed()
        composeTestRule.onNodeWithText("SMART AIM & ROTATION OPTIMIZER").assertDoesNotExist()
        composeTestRule.onNodeWithText("TARGET GAME INTEGRATION").assertDoesNotExist()
    }
}
