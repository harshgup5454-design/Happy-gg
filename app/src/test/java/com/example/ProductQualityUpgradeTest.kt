package com.example

import android.app.Application
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.BenchmarkLabEngine
import com.example.data.DeviceStats
import com.example.data.GameBoostDatabase
import com.example.data.GameSpaceManager
import com.example.data.NetworkMonitor
import com.example.data.NetworkStats
import com.example.data.ProfileType
import com.example.smartgaming.AutopilotState
import com.example.smartgaming.SmartGamingManager
import com.example.ui.components.ZeroXHomeHeroSection
import com.example.ui.components.ZeroXMyGamesSection
import com.example.ui.components.ZeroXTelemetryAndModeRow
import com.example.ui.theme.GameBoostTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProductQualityUpgradeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        GameSpaceManager.clearIconCache()
        SmartGamingManager.resetInMemoryStateForProcessDeathTest()
        SmartGamingManager.elapsedRealtimeProvider = { android.os.SystemClock.elapsedRealtime() }
    }

    @After
    fun tearDown() {
        GameSpaceManager.clearIconCache()
        SmartGamingManager.resetInMemoryStateForProcessDeathTest()
        SmartGamingManager.elapsedRealtimeProvider = { android.os.SystemClock.elapsedRealtime() }
    }

    @Test
    fun gameSpaceManagerCachesIconsAndClearsOnTransientTrim() {
        assertNull(GameSpaceManager.getAppIcon(app, ""))
        assertNull(GameSpaceManager.getAppIcon(app, "com.nonexistent.zerox.fake.pkg"))
        assertEquals(0, GameSpaceManager.cachedIconCount())

        Shadows.shadowOf(app.packageManager).setApplicationIcon(
            app.packageName,
            ColorDrawable(Color.RED)
        )

        val first = GameSpaceManager.getAppIcon(app, app.packageName)
        assertNotNull(first)
        assertEquals(1, GameSpaceManager.cachedIconCount())

        val second = GameSpaceManager.getAppIcon(app, app.packageName)
        assertSame("Expected cached ImageBitmap instance on repeat lookup", first, second)

        GameSpaceManager.clearIconCache()
        assertEquals(0, GameSpaceManager.cachedIconCount())
    }

    @Test
    fun smartGamingManagerDefaultIntervalMatchesBalancedProfile() {
        val defaultState = AutopilotState()
        assertEquals(
            SmartGamingManager.getIntervalForProfile(ProfileType.BALANCED),
            defaultState.monitoringIntervalMs
        )
        assertEquals(30_000L, defaultState.monitoringIntervalMs)
    }

    @Test
    fun smartGamingManagerSessionDurationUsesMonotonicClock() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, GameBoostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            withTimeout(10_000L) {
                var fakeElapsedMs = 100_000L
                SmartGamingManager.elapsedRealtimeProvider = { fakeElapsedMs }

                SmartGamingManager.startSmartGamingSession(
                    context = app,
                    profileType = ProfileType.BALANCED,
                    database = db,
                    wasAutoDetected = false,
                    isNoHudMode = true,
                    onPermissionRequired = {}
                )
                assertTrue(SmartGamingManager.autopilotState.value.isSessionActive)
                assertEquals(100_000L, SmartGamingManager.autopilotState.value.sessionStartElapsedMs)

                // Advance monotonic clock by 45 seconds
                fakeElapsedMs = 145_000L
                SmartGamingManager.stopSmartGamingSession(app, db)

                val afterStop = SmartGamingManager.autopilotState.value
                assertFalse(afterStop.isSessionActive)
                assertEquals(45, afterStop.sessionDurationSeconds)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun benchmarkLabNeverFabricatesFpsOrProducesInfinity() {
        assertEquals(0.0, BenchmarkLabEngine.computeEffectiveCanvasFps(0L, 0L), 0.0001)
        assertEquals(0.0, BenchmarkLabEngine.computeEffectiveCanvasFps(5L, 0L), 0.0001)
        assertEquals(100.0, BenchmarkLabEngine.computeEffectiveCanvasFps(10L, 100_000_000L), 0.01)

        val zeroOps = BenchmarkLabEngine.computeOpsPerSec(0L, 0L)
        assertEquals(0.0, zeroOps, 0.0001)

        val fastAbortOps = BenchmarkLabEngine.computeOpsPerSec(25_000L, 0L)
        assertTrue("Expected finite ops/sec when elapsedMs == 0", fastAbortOps.isFinite())
        assertTrue(fastAbortOps > 0.0)
    }

    @Test
    fun networkMonitorSpeedTestReturnsCancelledImmediatelyWhenInactive() = runBlocking {
        withTimeout(10_000L) {
            val result = NetworkMonitor.runSpeedTest(
                context = app,
                onProgress = {},
                isActive = { false }
            )
            assertTrue(result.isCancelled)
            assertEquals(0f, result.downloadMbps, 0.0001f)
            assertEquals(0f, result.uploadMbps, 0.0001f)
        }
    }

    @Test
    fun telemetryRowDisplaysHonestUnavailableStatesAnd48dpPingTarget() {
        var pingClicks = 0
        composeTestRule.setContent {
            GameBoostTheme {
                ZeroXTelemetryAndModeRow(
                    stats = DeviceStats(batteryLevelPercent = 78, batteryTemperatureC = 0f),
                    networkStats = NetworkStats(isConnected = true, pingMs = -1),
                    activeProfile = ProfileType.BALANCED,
                    onNetworkClick = { pingClicks++ },
                    onGamingModeClick = {}
                )
            }
        }
        composeTestRule.onNodeWithText("78%").assertIsDisplayed()
        composeTestRule.onNodeWithText("N/A").assertIsDisplayed()
        composeTestRule.onNodeWithText("Test").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Battery temperature unavailable").assertExists()
        composeTestRule.onNodeWithTag("dashboard_telemetry_ping_action")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, pingClicks)
    }

    @Test
    fun myGamesSeeAllMeets48dpTouchTargetOnNarrowScreen() {
        composeTestRule.setContent {
            GameBoostTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    ZeroXMyGamesSection(
                        installedGames = emptyList(),
                        context = app,
                        onLaunchGame = {},
                        onNavigateToGamingSpace = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("dashboard_see_all_games_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("dashboard_games_empty_state").assertIsDisplayed()
    }

    @Test
    fun heroBannerRemainsReadableAtLargeFontScale() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.5f)) {
                GameBoostTheme {
                    Box(modifier = Modifier.width(320.dp)) {
                        ZeroXHomeHeroSection(
                            isSessionActive = false,
                            isQuickBoostActive = false,
                            formattedSessionTime = "00:00",
                            onQuickBoostClick = {}
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithTag("dashboard_hero_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_hero_quick_boost_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }
}
