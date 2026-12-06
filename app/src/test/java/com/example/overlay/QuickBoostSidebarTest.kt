package com.example.overlay

import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Process
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.GameProfile
import com.example.data.PerformanceMode
import com.example.data.ProfileType
import com.example.data.QuickBoostEngine
import com.example.data.QuickBoostOutcome
import com.example.service.GamingOverlayService
import com.example.ui.components.GamingSidebarContent
import com.example.ui.theme.GameBoostTheme
import com.example.viewmodel.GameBoostViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QuickBoostSidebarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        QuickBoostEngine.ioDispatcher = Dispatchers.Main.immediate
        QuickBoostEngine.resetForTesting(app)
        setWriteSettingsAccess(false)
        setDndAccess(false)
    }

    @After
    fun tearDown() {
        QuickBoostEngine.resetForTesting(app)
        QuickBoostEngine.ioDispatcher = Dispatchers.IO
        setWriteSettingsAccess(false)
        setDndAccess(false)
        ShadowSettings.setCanDrawOverlays(false)
        GamingOverlayService.stopOverlay(app)
    }

    private fun setWriteSettingsAccess(granted: Boolean) {
        val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (granted) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_IGNORED
        shadowOf(appOps).setMode(
            AppOpsManager.OPSTR_WRITE_SETTINGS,
            Process.myUid(),
            app.packageName,
            mode
        )
        if (granted) {
            shadowOf(app).grantPermissions(android.Manifest.permission.WRITE_SETTINGS)
        }
    }

    private fun setDndAccess(granted: Boolean) {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(nm).setNotificationPolicyAccessGranted(granted)
    }

    @Test
    fun `portrait sidebar shows Quick Boost button and honest unavailable state when no permissions are granted`() {
        composeRule.setContent {
            var isOpen by remember { mutableStateOf(true) }
            GameBoostTheme {
                GamingSidebarContent(
                    isOpen = isOpen,
                    onOpen = { isOpen = true },
                    onClose = { isOpen = false },
                    memoryUsage = 52,
                    availMemory = 3.4f,
                    batteryTemp = 0f,
                    batteryLevel = 84,
                    thermalStatus = "Normal",
                    pingMs = 24,
                    isSystemOverlay = false
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("overlay_sidebar_lazy_column")
            .performScrollToNode(hasTestTag("overlay_quick_boost_button"))
        composeRule.onNodeWithTag("overlay_quick_boost_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("overlay_quick_boost_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_boost_dnd_unavailable").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_boost_brightness_unavailable").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_boost_unavailable_notice").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_boost_apply_button").assertDoesNotExist()
        composeRule.onNodeWithText("Temp N/A").assertIsDisplayed()

        val result = QuickBoostEngine.applyQuickBoost(app, enableDnd = true, reduceBrightness = true)
        assertFalse(result.hasActiveReversibleChanges)
        assertFalse(result.hasAnySupportedAction)
    }

    @Test
    fun `Quick Boost lowers brightness reversibly and Restore reverts original mode and level`() {
        setWriteSettingsAccess(true)
        setDndAccess(false)

        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 210)

        composeRule.setContent {
            var isOpen by remember { mutableStateOf(true) }
            GameBoostTheme {
                GamingSidebarContent(
                    isOpen = isOpen,
                    onOpen = { isOpen = true },
                    onClose = { isOpen = false },
                    memoryUsage = 48,
                    availMemory = 3.8f,
                    batteryTemp = 36.2f,
                    batteryLevel = 76,
                    thermalStatus = "Normal",
                    pingMs = 22,
                    isSystemOverlay = false
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("overlay_sidebar_lazy_column")
            .performScrollToNode(hasTestTag("overlay_quick_boost_button"))
        composeRule.onNodeWithTag("overlay_quick_boost_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("overlay_quick_boost_panel").assertIsDisplayed()
        composeRule.onNodeWithText("36.2°C").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_boost_brightness_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_boost_dnd_unavailable").assertIsDisplayed()

        composeRule.onNodeWithTag("quick_boost_apply_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE))
        assertEquals(QuickBoostEngine.TARGET_BRIGHTNESS_LEVEL, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertTrue(QuickBoostEngine.state.value.isBrightnessReduced)
        assertTrue(QuickBoostEngine.state.value.hasActiveReversibleChanges)

        composeRule.onNodeWithTag("quick_boost_restore_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE))
        assertEquals(210, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertFalse(QuickBoostEngine.state.value.hasActiveReversibleChanges)
    }

    @Test
    fun `Quick Boost enables Do Not Disturb cleanly restores prior filter and skips when already active`() {
        setDndAccess(true)
        setWriteSettingsAccess(false)

        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)

        val appliedState = QuickBoostEngine.applyQuickBoost(
            context = app,
            enableDnd = true,
            reduceBrightness = true,
            batteryTempC = 35.5f,
            batteryLevelPercent = 90,
            isCharging = false,
            thermalStatus = "Normal"
        )
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
        assertEquals(QuickBoostOutcome.APPLIED, appliedState.actionResults.first { it.id == "dnd" }.outcome)
        assertEquals(QuickBoostOutcome.UNAVAILABLE, appliedState.actionResults.first { it.id == "brightness" }.outcome)
        assertTrue(appliedState.hasActiveReversibleChanges)

        val restoredState = QuickBoostEngine.restoreQuickBoost(app)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
        assertEquals(QuickBoostOutcome.RESTORED, restoredState.actionResults.first { it.id == "dnd" }.outcome)
        assertFalse(restoredState.hasActiveReversibleChanges)

        // When user already has Alarms-only DND active, Quick Boost skips modifying it
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        val skippedState = QuickBoostEngine.applyQuickBoost(app, enableDnd = true, reduceBrightness = false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALARMS, nm.currentInterruptionFilter)
        assertEquals(QuickBoostOutcome.SKIPPED, skippedState.actionResults.first { it.id == "dnd" }.outcome)
        assertFalse(skippedState.hasActiveReversibleChanges)
    }

    @Test
    fun `Quick Boost skips already dim screen and preserves manual mid-session brightness changes on Restore`() {
        setWriteSettingsAccess(true)
        val cr = app.contentResolver

        // Case 1: Screen is already dimmer than target (60 <= 90)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 60)
        val skipLow = QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)
        assertEquals(QuickBoostOutcome.SKIPPED, skipLow.actionResults.first { it.id == "brightness" }.outcome)
        assertEquals(60, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertFalse(skipLow.hasActiveReversibleChanges)

        // Case 2: User lowers from 220 to 90 via Quick Boost, then manually raises to 175 -> Restore preserves 175
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 220)
        val applied = QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)
        assertEquals(QuickBoostOutcome.APPLIED, applied.actionResults.first { it.id == "brightness" }.outcome)
        assertEquals(QuickBoostEngine.TARGET_BRIGHTNESS_LEVEL, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))

        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 175)
        val restored = QuickBoostEngine.restoreQuickBoost(app)
        assertEquals(175, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(QuickBoostOutcome.SKIPPED, restored.actionResults.first { it.id == "brightness" }.outcome)
        assertFalse(restored.hasActiveReversibleChanges)
    }

    @Test
    fun `stopping gaming session or destroying overlay automatically restores Quick Boost brightness`() {
        setWriteSettingsAccess(true)
        ShadowSettings.setCanDrawOverlays(true)
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 195)

        val testPkg = "com.example.quickboostgame"
        val component = ComponentName(testPkg, "$testPkg.GameActivity")
        shadowOf(app.packageManager).apply {
            addActivityIfNotPresent(component)
            addIntentFilterForActivity(
                component,
                IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
            )
        }

        val viewModel = GameBoostViewModel(app)
        val started = viewModel.startGamingSessionWithOverlay(
            context = app,
            selectedProfile = GameProfile(
                id = "qb_game",
                name = "Test Shooter",
                packageName = testPkg,
                isInstalled = true,
                performanceMode = PerformanceMode.BALANCED
            ),
            selectedGameTitle = "Test Shooter",
            profileType = ProfileType.BALANCED
        )
        assertTrue(started)
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            shadowOf(app.mainLooper).idle()
            com.example.smartgaming.SmartGamingManager.autopilotState.value.isSessionActive
        }

        QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)
        assertEquals(QuickBoostEngine.TARGET_BRIGHTNESS_LEVEL, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))

        viewModel.stopBenchmarkSession(app)
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            shadowOf(app.mainLooper).idle()
            !viewModel.isRestoringSession.value && !QuickBoostEngine.hasActiveChanges(app)
        }
        assertEquals(195, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertFalse(QuickBoostEngine.hasActiveChanges(app))

        // Gate 0 Stage 6: Hiding HUD / overlay service destroy must preserve active Quick Boost settings;
        // explicit End Session restores them through SessionRestorationCoordinator.
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 185)
        val controller = Robolectric.buildService(GamingOverlayService::class.java).create()
        QuickBoostEngine.applyQuickBoost(app, enableDnd = false, reduceBrightness = true)
        assertEquals(QuickBoostEngine.TARGET_BRIGHTNESS_LEVEL, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        controller.destroy()
        assertEquals(QuickBoostEngine.TARGET_BRIGHTNESS_LEVEL, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertTrue(QuickBoostEngine.hasActiveChanges(app))

        kotlinx.coroutines.runBlocking {
            com.example.data.SessionRestorationCoordinator.endSessionStandalone(app)
        }
        assertEquals(185, Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS))
        assertFalse(QuickBoostEngine.hasActiveChanges(app))
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    fun `landscape right wing opens Quick Boost panel and does not claim overheating at normal temp`() {
        setWriteSettingsAccess(true)

        composeRule.setContent {
            var isOpen by remember { mutableStateOf(true) }
            GameBoostTheme {
                GamingSidebarContent(
                    isOpen = isOpen,
                    onOpen = { isOpen = true },
                    onClose = { isOpen = false },
                    memoryUsage = 50,
                    availMemory = 4.0f,
                    batteryTemp = 36.8f,
                    batteryLevel = 78,
                    thermalStatus = "Normal",
                    pingMs = 20,
                    isSystemOverlay = false
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("overlay_quick_boost_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("overlay_quick_boost_panel").assertIsDisplayed()
        composeRule.onNodeWithText("Battery 78% • 36.8°C").assertIsDisplayed()
        val snapshot = QuickBoostEngine.state.value.thermalSnapshot
        assertFalse(snapshot.statusSummary.contains("overheat", ignoreCase = true))
        assertFalse(snapshot.statusSummary.contains("high battery", ignoreCase = true))
    }
}
