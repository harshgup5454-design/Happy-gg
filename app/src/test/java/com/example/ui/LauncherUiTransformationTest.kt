package com.example.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.BenchmarkSessionReport
import com.example.data.GameProfile
import com.example.data.PerformanceMode
import com.example.ui.components.LauncherGameFilter
import com.example.ui.components.ZeroXFeaturedGameHero
import com.example.ui.components.ZeroXLauncherLibrarySection
import com.example.ui.components.filterLauncherGames
import com.example.ui.components.formatLastPlayedLabel
import com.example.ui.components.selectFeaturedGame
import com.example.ui.screens.GameDetailScreen
import com.example.ui.theme.GameBoostTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LauncherUiTransformationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun formatLastPlayedLabelNeverFabricatesWhenUnplayed() {
        assertNull(formatLastPlayedLabel(0L, nowMs = 1_000_000L))
        assertNull(formatLastPlayedLabel(-500L, nowMs = 1_000_000L))
        assertEquals("Just now", formatLastPlayedLabel(1_000_000L - 30_000L, nowMs = 1_000_000L))
        assertEquals("15m ago", formatLastPlayedLabel(1_000_000L - 15 * 60_000L, nowMs = 1_000_000L))
        assertEquals("3h ago", formatLastPlayedLabel(20_000_000L - 3 * 3_600_000L, nowMs = 20_000_000L))
    }

    @Test
    fun selectFeaturedGamePrioritizesRecentThenInstalledFavorite() {
        assertNull(selectFeaturedGame(emptyList()))

        val unplayedInstalled = GameProfile(id = "1", name = "Alpha", packageName = "a", isInstalled = true, isFavorite = false)
        val unplayedFav = GameProfile(id = "2", name = "Bravo", packageName = "b", isInstalled = true, isFavorite = true)
        assertEquals("2", selectFeaturedGame(listOf(unplayedInstalled, unplayedFav))?.id)

        val recent = unplayedInstalled.copy(lastPlayedTimestamp = 5_000_000L)
        assertEquals("1", selectFeaturedGame(listOf(recent, unplayedFav))?.id)
    }

    @Test
    fun filterLauncherGamesRespectsFlagsSearchAndHonestRecency() {
        val g1 = GameProfile(id = "1", name = "Free Fire MAX", packageName = "com.dts.freefiremax", isInstalled = true, isFavorite = true, lastPlayedTimestamp = 100L)
        val g2 = GameProfile(id = "2", name = "Call of Duty", packageName = "com.activision.cod", isInstalled = false, isFavorite = false, lastPlayedTimestamp = 0L)
        val g3 = GameProfile(id = "3", name = "BGMI", packageName = "com.pubg.imobile", isInstalled = true, isFavorite = false, lastPlayedTimestamp = 500L)
        val all = listOf(g1, g2, g3)

        assertEquals(listOf("1", "3"), filterLauncherGames(all, LauncherGameFilter.INSTALLED, "").map { it.id })
        assertEquals(listOf("1"), filterLauncherGames(all, LauncherGameFilter.FAVORITES, "").map { it.id })
        assertEquals(listOf("3", "1"), filterLauncherGames(all, LauncherGameFilter.RECENT, "").map { it.id })
        assertEquals(listOf("2"), filterLauncherGames(all, LauncherGameFilter.ALL, "activision").map { it.id })
    }

    @Test
    fun featuredGameHeroHandlesLongNameLargeFontAnd48dpTargets() {
        var launched = 0
        var favorited = 0
        var details = 0
        val longTitleGame = GameProfile(
            id = "long_1",
            name = "Super Ultra Championship Tactical Arena Mobile Edition Reloaded",
            packageName = "com.example.superultra",
            isInstalled = true,
            isFavorite = false
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.4f)) {
                GameBoostTheme {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.width(320.dp)) {
                            ZeroXFeaturedGameHero(
                                featuredGame = longTitleGame,
                                context = app,
                                isSessionActive = false,
                                formattedSessionTime = "00:00",
                                noHudModeEnabled = true,
                                onLaunchFeatured = { launched++ },
                                onToggleFavorite = { favorited++ },
                                onOpenDetails = { details++ },
                                onAddGamesClick = {},
                                onQuickBoostClick = {}
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("dashboard_featured_launch_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.onNodeWithTag("dashboard_featured_favorite_button")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.onNodeWithTag("dashboard_featured_details_button")
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertEquals(1, launched)
        assertEquals(1, favorited)
        assertEquals(1, details)
    }

    @Test
    fun launcherLibrarySearchAndRecentEmptyStateWorkHonestly() {
        var detailOpenedId: String? = null
        val games = listOf(
            GameProfile(id = "g1", name = "Arena Tactical", packageName = "com.example.arena", isInLibrary = true, isInstalled = true, isFavorite = false, lastPlayedTimestamp = 0L),
            GameProfile(id = "g2", name = "Drift Legends", packageName = "com.example.drift", isInLibrary = true, isInstalled = true, isFavorite = true, lastPlayedTimestamp = 0L)
        )

        composeTestRule.setContent {
            GameBoostTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    ZeroXLauncherLibrarySection(
                        installedGames = games,
                        context = app,
                        onLaunchGame = {},
                        onOpenGameDetails = { detailOpenedId = it.id },
                        onToggleFavorite = {},
                        onNavigateToGamingSpace = {}
                    )
                }
            }
        }

        // Recent tab shows honest empty state when no real lastPlayedTimestamp exists
        composeTestRule.onNodeWithTag("launcher_filter_recent").performClick()
        composeTestRule.onNodeWithTag("launcher_filter_empty_state").assertIsDisplayed()

        // Switch back to All and open detail button
        composeTestRule.onNodeWithTag("launcher_filter_all").performClick()
        composeTestRule.onNodeWithTag("dashboard_game_detail_g1").performClick()
        assertEquals("g1", detailOpenedId)

        // Inline search filters games
        composeTestRule.onNodeWithTag("launcher_search_toggle").performClick()
        composeTestRule.onNodeWithTag("launcher_search_input").performTextInput("Drift")
        composeTestRule.onNodeWithTag("dashboard_game_card_g2").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w720dp-h800dp")
    fun gameDetailScreenRendersPortraitWideAndHonestSessions() {
        var selectedMode: PerformanceMode? = null
        var hudClicks = 0
        val game = GameProfile(
            id = "g1",
            name = "Arena Tactical",
            packageName = "com.example.arena",
            performanceMode = PerformanceMode.BALANCED,
            isInstalled = true,
            isFavorite = true
        )
        val realSession = BenchmarkSessionReport(
            id = "s1",
            sessionLabel = "Ranked",
            gameTitle = "Arena Tactical",
            packageName = "com.example.arena",
            durationSeconds = 615,
            startTempC = 33.0f,
            peakTempC = 38.5f,
            avgAvailRamGb = 2.4f,
            minAvailRamGb = 2.0f,
            avgPingMs = 34,
            avgJitterMs = 4,
            displayRefreshRateHz = 60.0f,
            conclusion = "Thermal headroom remained stable during ranked session."
        )

        composeTestRule.setContent {
            GameBoostTheme {
                Box(modifier = Modifier.width(720.dp)) {
                    GameDetailScreen(
                        game = game,
                        recordedSessions = listOf(realSession),
                        noHudModeEnabled = false,
                        isHudRunning = true,
                        onLaunchGame = {},
                        onToggleFavorite = {},
                        onSelectPerformanceMode = { _, mode -> selectedMode = mode },
                        onOpenHudSettings = { hudClicks++ },
                        onRemoveFromLibrary = {},
                        onBackClick = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("game_detail_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("game_detail_launch_button").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("game_detail_hud_settings_button").performClick()
        assertEquals(1, hudClicks)

        composeTestRule.onNodeWithTag("game_detail_profile_thermal_protection")
            .performScrollTo()
            .performClick()
        assertEquals(PerformanceMode.THERMAL_PROTECTION, selectedMode)
        composeTestRule.onNodeWithText("38.5°C").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("10m 15s").onFirst().assertIsDisplayed()
    }

    @Test
    fun gameDetailScreenHandlesMissingGameGracefully() {
        composeTestRule.setContent {
            GameBoostTheme {
                GameDetailScreen(
                    game = null,
                    recordedSessions = emptyList(),
                    noHudModeEnabled = false,
                    isHudRunning = false,
                    onLaunchGame = {},
                    onToggleFavorite = {},
                    onSelectPerformanceMode = { _, _ -> },
                    onOpenHudSettings = {},
                    onRemoveFromLibrary = {},
                    onBackClick = {}
                )
            }
        }
        composeTestRule.onNodeWithTag("game_detail_not_found").assertIsDisplayed()
    }
}
