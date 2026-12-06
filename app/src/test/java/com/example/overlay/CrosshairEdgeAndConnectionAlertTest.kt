package com.example.overlay

import android.app.Application
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.ConnectionAlertEngine
import com.example.data.ConnectionStabilityLevel
import com.example.data.DeviceStats
import com.example.data.NetworkStats
import com.example.data.OverlayPreferences
import com.example.service.GamingOverlayService
import com.example.ui.components.GamingSidebarContainer
import com.example.ui.components.GamingSidebarContent
import com.example.ui.theme.GameBoostTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrosshairEdgeAndConnectionAlertTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        OverlayPreferences.resetForTesting(app)
        ShadowSettings.setCanDrawOverlays(false)
        GamingOverlayService.stopOverlay(app)
    }

    @After
    fun tearDown() {
        OverlayPreferences.resetForTesting(app)
        ShadowSettings.setCanDrawOverlays(false)
        GamingOverlayService.stopOverlay(app)
    }

    @Test
    fun `ConnectionAlertEngine classifies offline optimal elevated ping jitter and packet loss spikes accurately`() {
        val offline = ConnectionAlertEngine.evaluate(
            isConnected = false,
            connectionType = "Offline",
            wifiBandLabel = null,
            pingMs = -1,
            jitterMs = 0
        )
        assertEquals(ConnectionStabilityLevel.OFFLINE, offline.level)
        assertTrue(offline.isAlertActive)
        assertEquals("Connection offline", offline.alertHeadline)

        val optimal = ConnectionAlertEngine.evaluate(
            isConnected = true,
            connectionType = "Wi-Fi",
            wifiBandLabel = "5 GHz",
            pingMs = 24,
            jitterMs = 4
        )
        assertEquals(ConnectionStabilityLevel.OPTIMAL, optimal.level)
        assertFalse(optimal.isAlertActive)
        assertEquals("Wi-Fi • 5 GHz", optimal.transportLabel)

        val elevated = ConnectionAlertEngine.evaluate(
            isConnected = true,
            connectionType = "Mobile Data / Cellular",
            wifiBandLabel = null,
            pingMs = 95,
            jitterMs = 10
        )
        assertEquals(ConnectionStabilityLevel.ELEVATED, elevated.level)
        assertTrue(elevated.isAlertActive)
        assertEquals("Mobile", elevated.transportLabel)

        val pingSpike = ConnectionAlertEngine.evaluate(
            isConnected = true,
            connectionType = "Wi-Fi",
            wifiBandLabel = "2.4 GHz",
            pingMs = 165,
            jitterMs = 12
        )
        assertEquals(ConnectionStabilityLevel.SPIKE, pingSpike.level)
        assertTrue(pingSpike.isAlertActive)
        assertTrue(pingSpike.alertHeadline.contains("165ms"))
        assertTrue(pingSpike.advice?.contains("5 GHz") == true)

        val jitterSpike = ConnectionAlertEngine.evaluate(
            isConnected = true,
            connectionType = "Wi-Fi",
            wifiBandLabel = null,
            pingMs = 42,
            jitterMs = 36
        )
        assertEquals(ConnectionStabilityLevel.SPIKE, jitterSpike.level)
        assertTrue(jitterSpike.alertHeadline.contains("Jitter spike"))

        val packetLoss = ConnectionAlertEngine.evaluate(
            isConnected = true,
            connectionType = "Wi-Fi",
            wifiBandLabel = "2.4 GHz",
            pingMs = 38,
            jitterMs = 5,
            packetLossPercent = 40
        )
        assertEquals(ConnectionStabilityLevel.SPIKE, packetLoss.level)
        assertTrue(packetLoss.alertHeadline.contains("Packet loss (40%)"))
    }

    @Test
    fun `portrait sidebar displays ConnectionAlertPill spike warning toggles alerts and refreshes ping`() {
        var refreshCount = 0

        composeRule.setContent {
            GameBoostTheme {
                GamingSidebarContent(
                    isOpen = true,
                    onOpen = {},
                    onClose = {},
                    memoryUsage = 50,
                    availMemory = 4.0f,
                    batteryTemp = 34.5f,
                    batteryLevel = 88,
                    thermalStatus = "Normal",
                    pingMs = 165,
                    jitterMs = 18,
                    isNetworkConnected = true,
                    connectionType = "Wi-Fi",
                    wifiBandLabel = "5 GHz",
                    packetLossPercent = 0,
                    onRefreshPing = { refreshCount++ },
                    isSystemOverlay = false
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("overlay_sidebar_lazy_column")
            .performScrollToNode(hasTestTag("overlay_connection_alert_pill"))
        composeRule.onNodeWithTag("overlay_connection_alert_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Wi-Fi • 5 GHz").assertIsDisplayed()
        composeRule.onNodeWithTag("overlay_connection_alert_message", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()

        // Tapping the pill refreshes latency measurement
        composeRule.onNodeWithTag("overlay_connection_alert_pill").performClick()
        assertEquals(1, refreshCount)

        // Toggling live ping alerts persists in OverlayPreferences (default OFF: on-demand only)
        assertFalse(OverlayPreferences.config.value.livePingAlertsEnabled)
        composeRule.onNodeWithTag("overlay_ping_alert_toggle").performClick()
        composeRule.waitForIdle()
        assertTrue(OverlayPreferences.config.value.livePingAlertsEnabled)
        composeRule.onNodeWithTag("overlay_ping_alert_toggle").performClick()
        composeRule.waitForIdle()
        assertFalse(OverlayPreferences.config.value.livePingAlertsEnabled)

        // Enforce 60-second minimum interval for opt-in auto probes and pause while minimized
        assertEquals(60_000L, GamingOverlayService.AUTO_PING_MIN_INTERVAL_MS)
        assertFalse(GamingOverlayService.shouldRunAutoPingProbe(alertsEnabled = false, isSidebarOpen = true, lastRefreshElapsedMs = 0L, nowElapsedMs = 120_000L))
        assertFalse(GamingOverlayService.shouldRunAutoPingProbe(alertsEnabled = true, isSidebarOpen = false, lastRefreshElapsedMs = 0L, nowElapsedMs = 120_000L))
        assertTrue(GamingOverlayService.shouldRunAutoPingProbe(alertsEnabled = true, isSidebarOpen = true, lastRefreshElapsedMs = 0L, nowElapsedMs = 10_000L))
        assertFalse(GamingOverlayService.shouldRunAutoPingProbe(alertsEnabled = true, isSidebarOpen = true, lastRefreshElapsedMs = 10_000L, nowElapsedMs = 69_999L))
        assertTrue(GamingOverlayService.shouldRunAutoPingProbe(alertsEnabled = true, isSidebarOpen = true, lastRefreshElapsedMs = 10_000L, nowElapsedMs = 70_000L))

        // Switching to Compact HUD Pill also highlights connection alert
        composeRule.onNodeWithTag("overlay_sidebar_lazy_column")
            .performScrollToNode(hasTestTag("overlay_compact_button"))
        composeRule.onNodeWithTag("overlay_compact_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("overlay_compact_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("compact_pill_connection_alert", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `portrait sidebar Crosshair and Edge panel updates OverlayPreferences and renders in-app preview`() {
        composeRule.setContent {
            var isOpen by remember { mutableStateOf(true) }
            val cfg by OverlayPreferences.config.collectAsState()
            GameBoostTheme {
                GamingSidebarContainer(
                    isOpen = isOpen,
                    onOpen = { isOpen = true },
                    onClose = { isOpen = false },
                    deviceStats = DeviceStats(
                        memoryUsagePercent = 45,
                        availableMemoryGb = 4.2f,
                        batteryTemperatureC = 33.8f,
                        batteryLevelPercent = 90
                    ),
                    networkStats = NetworkStats(
                        isConnected = true,
                        connectionType = "Wi-Fi",
                        wifiBandLabel = "5 GHz",
                        pingMs = 24,
                        jitterMs = 3
                    ),
                    overlayConfig = cfg,
                    onUpdateOverlayConfig = { transform -> OverlayPreferences.update(app, transform) }
                ) {
                    Box(modifier = Modifier.fillMaxSize())
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inapp_crosshair_preview").assertDoesNotExist()

        composeRule.onNodeWithTag("overlay_sidebar_lazy_column")
            .performScrollToNode(hasTestTag("overlay_crosshair_button"))
        composeRule.onNodeWithTag("overlay_crosshair_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("overlay_crosshair_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("crosshair_overlay_permission_note")
            .performScrollTo()
            .assertIsDisplayed()

        // Enable Crosshair, pick Dot style & Cyan color
        composeRule.onNodeWithTag("crosshair_enable_switch")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("crosshair_style_Dot")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("crosshair_color_Cyan")
            .performScrollTo()
            .performClick()

        // Enable Edge-Touch Blocker & switch width to 22dp
        composeRule.onNodeWithTag("edge_guard_enable_switch")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("edge_guard_width_22")
            .performScrollTo()
            .performClick()

        composeRule.waitForIdle()

        val saved = OverlayPreferences.config.value
        assertTrue(saved.crosshairEnabled)
        assertEquals("Dot", saved.crosshairStyle)
        assertEquals("Cyan", saved.crosshairColor)
        assertTrue(saved.edgeTouchGuardEnabled)
        assertEquals(22, saved.edgeTouchGuardWidthDp)

        // When overlay service is not running, in-app preview canvas renders
        composeRule.onNodeWithTag("inapp_crosshair_preview").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    fun `landscape dual wings display ConnectionAlertPill on left and Crosshair and Edge controls on right`() {
        composeRule.setContent {
            var isOpen by remember { mutableStateOf(true) }
            GameBoostTheme {
                GamingSidebarContent(
                    isOpen = isOpen,
                    onOpen = { isOpen = true },
                    onClose = { isOpen = false },
                    memoryUsage = 55,
                    availMemory = 3.5f,
                    batteryTemp = 35.0f,
                    batteryLevel = 82,
                    thermalStatus = "Normal",
                    pingMs = 155,
                    jitterMs = 20,
                    isNetworkConnected = true,
                    connectionType = "Wi-Fi",
                    wifiBandLabel = "5 GHz",
                    isSystemOverlay = false
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("overlay_left_wing").assertIsDisplayed()
        composeRule.onNodeWithTag("overlay_connection_alert_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("overlay_connection_alert_message", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag("overlay_right_wing").assertIsDisplayed()
        composeRule.onNodeWithTag("overlay_crosshair_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("overlay_crosshair_panel").assertIsDisplayed()

        composeRule.onNodeWithTag("crosshair_style_Circle").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("Circle", OverlayPreferences.config.value.crosshairStyle)
    }

    @Test
    fun `GamingOverlayService attaches touch-passthrough crosshair and edge guard windows and cleans up on toggle off or destroy`() {
        ShadowSettings.setCanDrawOverlays(true)
        OverlayPreferences.update(app) {
            it.copy(
                crosshairEnabled = true,
                crosshairStyle = "Cross",
                crosshairColor = "Crimson",
                edgeTouchGuardEnabled = true,
                edgeTouchGuardWidthDp = 16
            )
        }

        val controller = Robolectric.buildService(GamingOverlayService::class.java)
        val service = controller.create().get()

        assertTrue(GamingOverlayService.isServiceRunning.value)
        assertTrue(service.hasCrosshairWindowForTesting())
        assertTrue(service.hasEdgeGuardWindowsForTesting())

        val lp = service.crosshairLayoutParamsForTesting()
        assertNotNull(lp)
        assertTrue((lp!!.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0)
        assertTrue((lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)

        // Disabling both removes assist windows while keeping sidebar service running
        OverlayPreferences.update(app) {
            it.copy(crosshairEnabled = false, edgeTouchGuardEnabled = false)
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertFalse(service.hasCrosshairWindowForTesting())
        assertFalse(service.hasEdgeGuardWindowsForTesting())
        assertTrue(GamingOverlayService.isServiceRunning.value)

        // Re-enable and verify destroy cleans everything up
        OverlayPreferences.update(app) {
            it.copy(crosshairEnabled = true, edgeTouchGuardEnabled = true)
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue(service.hasCrosshairWindowForTesting())
        assertTrue(service.hasEdgeGuardWindowsForTesting())

        controller.destroy()
        assertFalse(service.hasCrosshairWindowForTesting())
        assertFalse(service.hasEdgeGuardWindowsForTesting())
        assertFalse(GamingOverlayService.isServiceRunning.value)
    }
}
