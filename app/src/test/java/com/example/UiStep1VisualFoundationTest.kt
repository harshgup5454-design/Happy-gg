package com.example

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.ui.components.GameBoostErrorBanner
import com.example.ui.components.GameBoostLoadingSkeleton
import com.example.ui.components.isReducedMotionOrBatterySaverActive
import com.example.ui.screens.AddGameDialog
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.GamingSpaceScreen
import com.example.ui.screens.ToolsHubScreen
import com.example.ui.theme.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UiStep1VisualFoundationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun resetSystemMotionFlags() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f)
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        Shadows.shadowOf(pm).setIsPowerSaveMode(false)
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = fg.luminance().toDouble() + 0.05
        val l2 = bg.luminance().toDouble() + 0.05
        return max(l1, l2) / min(l1, l2)
    }

    @Test
    fun testThemeFoundationTokensAndContrast() {
        assertEquals(Color(0xFF050508), DarkBackground)
        assertEquals(Color(0xFF0E0F14), DarkSurface)
        assertEquals(Color(0xFF161821), DarkSurfaceElevated)
        assertEquals(Color(0xFFE11D48), ZeroXAccent)
        assertEquals(Color(0xFFF43F5E), ZeroXAccentBright)

        assertTrue(contrastRatio(TextPrimary, DarkBackground) >= 12.0)
        assertTrue(contrastRatio(TextSecondary, DarkSurface) >= 6.5)
        assertTrue(contrastRatio(Color.White, ZeroXAccent) >= 4.5)
    }

    @Test
    fun testHomeScreenHierarchySummaryRowAndInstalledGamesSeeAll() {
        var gamingSpaceClicks = 0
        var toolsScanClicks = 0
        var launchedGameName: String? = null

        val games = listOf(
            GameProfile(
                id = "g1",
                name = "Arena Tactical",
                packageName = "com.example.arena",
                performanceMode = PerformanceMode.BALANCED,
                fpsLock = 60,
                isInLibrary = true,
                isInstalled = true,
                isFavorite = true
            )
        )

        composeTestRule.setContent {
            GameBoostTheme {
                DashboardScreen(
                    stats = DeviceStats(deviceModel = "ZeroPhone", displayRefreshRate = 120f, batteryTemperatureC = 34.0f),
                    networkStats = NetworkStats(pingMs = 28, jitterMs = 3, connectionType = "Wi-Fi", isConnected = true),
                    bottleneckAnalysis = null,
                    installedGames = games,
                    protectionStatus = GamingProtectionStatus(overallSeverity = ProtectionSeverity.SAFE),
                    onLaunchGame = { launchedGameName = it.name },
                    onRunScanClick = { toolsScanClicks++ },
                    onOpenChecklistClick = {},
                    onNavigateToGamingSpace = { gamingSpaceClicks++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_brand_logo").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_summary_library").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_summary_tools").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_protection_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_start_gaming_button"))
        composeTestRule.onNodeWithTag("dashboard_start_gaming_button").assertIsDisplayed()

        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_game_card_g1"))
        composeTestRule.onNodeWithTag("dashboard_game_card_g1").performClick()
        assertEquals("Arena Tactical", launchedGameName)

        composeTestRule.onNodeWithTag("dashboard_see_all_games_button").performClick()
        assertEquals(1, gamingSpaceClicks)

        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_summary_tools"))
        composeTestRule.onNodeWithTag("dashboard_summary_tools").performClick()
        assertEquals(1, toolsScanClicks)
    }

    @Test
    fun testHomeEmptyGamesStateHasRecoveryAction() {
        var browseClicks = 0
        composeTestRule.setContent {
            GameBoostTheme {
                DashboardScreen(
                    stats = DeviceStats(deviceModel = "ZeroPhone", displayRefreshRate = 60f),
                    networkStats = NetworkStats(),
                    bottleneckAnalysis = null,
                    installedGames = emptyList(),
                    onRunScanClick = {},
                    onOpenChecklistClick = {},
                    onNavigateToGamingSpace = { browseClicks++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_games_empty_state"))
        composeTestRule.onNodeWithTag("dashboard_games_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithText("Add Games").performClick()
        assertEquals(1, browseClicks)
    }

    @Test
    fun testToolsScreenCleanGridRendersAndNavigatesAllSixModules() {
        val clicks = mutableListOf<String>()
        composeTestRule.setContent {
            GameBoostTheme {
                ToolsHubScreen(
                    onNavigateToScan = { clicks.add("scan") },
                    onNavigateToNetwork = { clicks.add("network") },
                    onNavigateToAim = { clicks.add("aim") },
                    onNavigateToLab = { clicks.add("lab") },
                    onNavigateToDeviceControl = { clicks.add("device") },
                    onNavigateToSmartGaming = { clicks.add("smart") },
                    onNavigateToPremium = { clicks.add("pro") }
                )
            }
        }
        composeTestRule.waitForIdle()

        listOf(
            "tool_card_scan" to "scan",
            "tool_card_network" to "network",
            "tool_card_aim" to "aim",
            "tool_card_lab" to "lab",
            "tool_card_autopilot" to "smart",
            "tool_card_device_control" to "device",
            "tool_card_premium" to "pro"
        ).forEach { (tag, key) ->
            composeTestRule.onNodeWithTag("tools_hub_lazy_column")
                .performScrollToNode(hasTestTag(tag))
            composeTestRule.onNodeWithTag(tag).performClick()
            assertTrue(clicks.contains(key))
        }
    }

    @Test
    fun testLoadingEmptyAndErrorRecoveryStates() {
        var retried = false
        var dismissed = false
        composeTestRule.setContent {
            GameBoostTheme {
                GameBoostLoadingSkeleton(itemCount = 2, statusLabel = "Scanning installed apps...")
                GameBoostErrorBanner(
                    title = "Launch Unavailable",
                    message = "Game not installed.",
                    actionLabel = "Retry",
                    onActionClick = { retried = true },
                    secondaryActionLabel = "Dismiss",
                    onSecondaryActionClick = { dismissed = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Scanning installed apps...").assertIsDisplayed()
        composeTestRule.onNodeWithText("Retry").performClick()
        composeTestRule.onNodeWithText("Dismiss").performClick()
        assertTrue(retried)
        assertTrue(dismissed)
    }

    @Test
    fun testAddGameDialogEmptyStateOffersManualPackageRecovery() {
        composeTestRule.setContent {
            GameBoostTheme {
                AddGameDialog(
                    installedApps = emptyList(),
                    isLoading = false,
                    onDismiss = {},
                    onSelectApp = {},
                    onManualAdd = { _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Use Manual Package").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Add to Vault").assertIsDisplayed()
    }

    @Test
    fun testReducedMotionAndPowerSaverDetection() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertFalse(isReducedMotionOrBatterySaverActive(context))

        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertTrue(isReducedMotionOrBatterySaverActive(context))

        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        Shadows.shadowOf(pm).setIsPowerSaveMode(true)
        assertTrue(isReducedMotionOrBatterySaverActive(context))
    }

    @Test
    fun testLargeTextReadabilityOnCompactPhoneViewport() {
        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 780.dp))
            ) {
                DeviceConfigurationOverride(
                    DeviceConfigurationOverride.FontScale(1.3f)
                ) {
                    GameBoostTheme {
                        DashboardScreen(
                            stats = DeviceStats(deviceModel = "Compact Phone", displayRefreshRate = 90f),
                            networkStats = NetworkStats(pingMs = 30, jitterMs = 2, isConnected = true),
                            bottleneckAnalysis = null,
                            onRunScanClick = {},
                            onOpenChecklistClick = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("ZeroX BOOST").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("dashboard_start_gaming_button"))
        composeTestRule.onNodeWithTag("dashboard_start_gaming_button").assertIsDisplayed()
    }
}
