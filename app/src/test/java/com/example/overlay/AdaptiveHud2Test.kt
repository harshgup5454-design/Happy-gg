package com.example.overlay

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.example.data.OverlayConfig
import com.example.data.OverlayPreferences
import com.example.service.GamingOverlayService
import com.example.service.HudPollingMode
import com.example.ui.components.CompactHudPill
import com.example.ui.components.GamingSidebarContent
import com.example.ui.theme.GameBoostTheme
import com.example.ui.theme.ZeroXAccentBright
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdaptiveHud2Test {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        GamingOverlayService.testWindowManagerOverride = null
    }

    @Test
    fun resolvePollingModeMatchesVisibilityLifecycleAndScreenState() {
        // Collapsed -> SUSPENDED regardless of compact flag
        assertEquals(
            HudPollingMode.SUSPENDED,
            GamingOverlayService.resolvePollingMode(
                isSidebarOpen = false,
                isCompactMode = false,
                isLifecycleResumed = true,
                isScreenInteractive = true
            )
        )
        // Lifecycle paused -> SUSPENDED
        assertEquals(
            HudPollingMode.SUSPENDED,
            GamingOverlayService.resolvePollingMode(
                isSidebarOpen = true,
                isCompactMode = false,
                isLifecycleResumed = false,
                isScreenInteractive = true
            )
        )
        // Screen off -> SUSPENDED
        assertEquals(
            HudPollingMode.SUSPENDED,
            GamingOverlayService.resolvePollingMode(
                isSidebarOpen = true,
                isCompactMode = false,
                isLifecycleResumed = true,
                isScreenInteractive = false
            )
        )
        // Expanded compact pill -> COMPACT_PILL
        assertEquals(
            HudPollingMode.COMPACT_PILL,
            GamingOverlayService.resolvePollingMode(
                isSidebarOpen = true,
                isCompactMode = true,
                isLifecycleResumed = true,
                isScreenInteractive = true
            )
        )
        // Expanded full sidebar -> FULL_SIDEBAR
        assertEquals(
            HudPollingMode.FULL_SIDEBAR,
            GamingOverlayService.resolvePollingMode(
                isSidebarOpen = true,
                isCompactMode = false,
                isLifecycleResumed = true,
                isScreenInteractive = true
            )
        )
    }

    @Test
    fun automaticNetworkProbesStayDisabledByDefaultAndStopWhenScreenIsOff() {
        // Default config keeps livePingAlertsEnabled = false
        assertFalse(OverlayConfig().livePingAlertsEnabled)

        assertFalse(
            GamingOverlayService.shouldRunAutoPingProbe(
                alertsEnabled = false,
                isSidebarOpen = true,
                lastRefreshElapsedMs = 0L,
                nowElapsedMs = 100_000L,
                isScreenInteractive = true
            )
        )
        // Even when opted in, screen-off blocks probes
        assertFalse(
            GamingOverlayService.shouldRunAutoPingProbe(
                alertsEnabled = true,
                isSidebarOpen = true,
                lastRefreshElapsedMs = 0L,
                nowElapsedMs = 100_000L,
                isScreenInteractive = false
            )
        )
        // Opted in + expanded + screen on -> obeys 60s minimum interval
        assertTrue(
            GamingOverlayService.shouldRunAutoPingProbe(
                alertsEnabled = true,
                isSidebarOpen = true,
                lastRefreshElapsedMs = 10_000L,
                nowElapsedMs = 70_000L,
                isScreenInteractive = true
            )
        )
        assertFalse(
            GamingOverlayService.shouldRunAutoPingProbe(
                alertsEnabled = true,
                isSidebarOpen = true,
                lastRefreshElapsedMs = 10_000L,
                nowElapsedMs = 45_000L,
                isScreenInteractive = true
            )
        )
    }

    @Test
    fun overlayServiceAdaptsPollingToExpandCompactScreenOffAndDestroy() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        OverlayPreferences.update(app) { it.copy(defaultCompactMode = false, livePingAlertsEnabled = false) }
        ShadowSettings.setCanDrawOverlays(true)
        GamingOverlayService.testWindowManagerOverride = noOpWindowManager()

        val controller = Robolectric.buildService(GamingOverlayService::class.java).create()
        val service = controller.get()

        try {
            assertEquals(HudPollingMode.SUSPENDED, service.currentPollingModeForTesting())
            assertFalse(service.isTelemetryPollingActiveForTesting())
            assertFalse(service.isSessionTimerTickActiveForTesting())

            // Expand -> FULL_SIDEBAR
            service.expandSidebarForTesting()
            assertEquals(HudPollingMode.FULL_SIDEBAR, service.currentPollingModeForTesting())
            assertTrue(service.isTelemetryPollingActiveForTesting())
            assertTrue(service.isSessionTimerTickActiveForTesting())

            // Switch to compact pill -> COMPACT_PILL
            service.setCompactModeForTesting(true)
            assertEquals(HudPollingMode.COMPACT_PILL, service.currentPollingModeForTesting())
            assertTrue(service.isTelemetryPollingActiveForTesting())

            // Screen turns off -> immediately suspends polling & timer
            service.onScreenInteractiveChangedForTesting(false)
            assertEquals(HudPollingMode.SUSPENDED, service.currentPollingModeForTesting())
            assertFalse(service.isTelemetryPollingActiveForTesting())
            assertFalse(service.isSessionTimerTickActiveForTesting())

            // Screen turns back on -> resumes cleanly
            service.onScreenInteractiveChangedForTesting(true)
            assertEquals(HudPollingMode.COMPACT_PILL, service.currentPollingModeForTesting())
            assertTrue(service.isTelemetryPollingActiveForTesting())
            assertTrue(service.isSessionTimerTickActiveForTesting())

            // Collapse -> SUSPENDED
            service.collapseSidebarForTesting()
            assertEquals(HudPollingMode.SUSPENDED, service.currentPollingModeForTesting())
            assertFalse(service.isTelemetryPollingActiveForTesting())
            assertFalse(service.isSessionTimerTickActiveForTesting())
        } finally {
            controller.destroy()
        }

        assertNull("Overlay root view must be detached on destroy", service.attachedRootForTesting())
        assertFalse(GamingOverlayService.isServiceRunning.value)
    }

    @Test
    fun brightnessControlIsHiddenWhenWriteSettingsPermissionIsMissing() {
        var adjustedLevel: Int? = null

        composeRule.setContent {
            GameBoostTheme {
                GamingSidebarContent(
                    isOpen = true,
                    onClose = {},
                    onOpen = {},
                    memoryUsage = 54,
                    availMemory = 1.9f,
                    batteryTemp = 35.4f,
                    batteryLevel = 84,
                    thermalStatus = "Normal",
                    pingMs = 28,
                    connectionType = "Wi-Fi",
                    sessionSeconds = 125L,
                    canWriteBrightnessOverride = false,
                    brightnessLevelOverride = 140,
                    onAdjustBrightness = { adjustedLevel = it },
                    onStopService = {}
                )
            }
        }

        composeRule.onNodeWithTag("overlay_brightness_control").assertDoesNotExist()
        assertNull("Opening HUD must never silently modify brightness", adjustedLevel)
    }

    @Test
    fun brightnessControlIsShownOnlyWhenPermittedAndRespondsToExplicitAdjustment() {
        val reportedLevels = mutableListOf<Int>()

        composeRule.setContent {
            GameBoostTheme {
                GamingSidebarContent(
                    isOpen = true,
                    onClose = {},
                    onOpen = {},
                    memoryUsage = 54,
                    availMemory = 1.9f,
                    batteryTemp = 35.4f,
                    batteryLevel = 84,
                    thermalStatus = "Normal",
                    pingMs = 28,
                    connectionType = "Wi-Fi",
                    sessionSeconds = 125L,
                    canWriteBrightnessOverride = true,
                    brightnessLevelOverride = 128,
                    onAdjustBrightness = { reportedLevels.add(it) },
                    onStopService = {}
                )
            }
        }

        // Expanding HUD must NOT write brightness automatically
        assertTrue("Initial HUD expand must not write brightness", reportedLevels.isEmpty())

        composeRule.onNodeWithTag("overlay_sidebar_lazy_column")
            .performScrollToNode(hasTestTag("overlay_brightness_control"))
        composeRule.onNodeWithTag("overlay_brightness_control").assertIsDisplayed()

        composeRule.onNodeWithTag("overlay_brightness_slider")
            .performSemanticsAction(SemanticsActions.SetProgress) { action ->
                action(200f)
            }

        assertTrue("Explicit user adjustment should trigger callback", reportedLevels.isNotEmpty())
        assertEquals(200, reportedLevels.last())
    }

    @Test
    fun expandedSidebarDisplaysRequiredTelemetryAndHideHudAction() {
        composeRule.setContent {
            GameBoostTheme {
                GamingSidebarContent(
                    isOpen = true,
                    onClose = {},
                    onOpen = {},
                    memoryUsage = 62,
                    availMemory = 1.6f,
                    batteryTemp = 36.8f,
                    batteryLevel = 78,
                    thermalStatus = "Normal",
                    pingMs = 31,
                    isNetworkConnected = true,
                    connectionType = "Wi-Fi",
                    sessionSeconds = 125L,
                    canWriteBrightnessOverride = false,
                    onStopService = {}
                )
            }
        }

        // Timer
        composeRule.onNodeWithText("02:05").assertIsDisplayed()
        // Battery % and temperature
        composeRule.onNodeWithText("78%").assertIsDisplayed()
        composeRule.onNodeWithText("36.8°C", substring = true).assertIsDisplayed()
        // Network connection status & measured latency
        composeRule.onNodeWithText("Wi-Fi").assertIsDisplayed()
        composeRule.onAllNodesWithText("31ms").onFirst().assertIsDisplayed()
        // Clear Hide HUD action
        composeRule.onNodeWithTag("overlay_sidebar_lazy_column")
            .performScrollToNode(hasTestTag("overlay_stop_service_button"))
        composeRule.onNodeWithTag("overlay_stop_service_button").assertIsDisplayed()
    }

    @Test
    fun compactHudPillDisplaysBatteryPercentTempLatencyAndTimer() {
        composeRule.setContent {
            GameBoostTheme {
                CompactHudPill(
                    formattedTime = "04:10",
                    batteryTemp = 37.2f,
                    thermalStatus = "Normal",
                    pingMs = 24,
                    batteryLevel = 81,
                    accentColor = ZeroXAccentBright,
                    onExpand = {},
                    onClose = {}
                )
            }
        }

        composeRule.onNodeWithText("04:10").assertIsDisplayed()
        composeRule.onNodeWithText("81% • 37.2°C").assertIsDisplayed()
        composeRule.onNodeWithText("24ms").assertIsDisplayed()
    }

    private fun noOpWindowManager(): WindowManager {
        return Proxy.newProxyInstance(
            WindowManager::class.java.classLoader,
            arrayOf(WindowManager::class.java)
        ) { _, method, args ->
            when (method.name) {
                "addView" -> {
                    val view = args?.getOrNull(0) as? View
                    val params = args?.getOrNull(1) as? ViewGroup.LayoutParams
                    if (view != null && params != null) {
                        view.layoutParams = params
                    }
                    null
                }
                "updateViewLayout" -> {
                    val view = args?.getOrNull(0) as? View
                    val params = args?.getOrNull(1) as? ViewGroup.LayoutParams
                    if (view != null && params != null) {
                        view.layoutParams = params
                    }
                    null
                }
                "removeView", "removeViewImmediate" -> null
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Float::class.javaPrimitiveType -> 0f
                    Double::class.javaPrimitiveType -> 0.0
                    else -> null
                }
            }
        } as WindowManager
    }
}
