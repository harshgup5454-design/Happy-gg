package com.example

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.LowEndModeManager
import com.example.ui.components.setThermalOrLowMemoryMotionSuppression
import com.example.ui.screens.SPLASH_VIDEO_MAX_DURATION_MS
import com.example.ui.screens.SplashTransitionOverlay
import com.example.ui.screens.computeFitCenterTextureScale
import com.example.ui.theme.GameBoostTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class SplashStartupAnimationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    @After
    fun resetAccessibilityAndPowerFlags() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        setThermalOrLowMemoryMotionSuppression(false)
        LowEndModeManager.resetForTesting(context)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f)
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        Shadows.shadowOf(pm).setIsPowerSaveMode(false)
    }

    @Test
    fun rawStartupIntroVideoResourceExistsAndIsReadable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val afd = context.resources.openRawResourceFd(R.raw.zerox_startup_intro)
        assertTrue(afd != null)
        afd.use { descriptor ->
            assertTrue("Expected non-empty bundled intro video", descriptor.length > 0L)
        }
    }

    @Test
    fun fitCenterScalePreservesVideoAspectRatioAcrossViewports() {
        // Portrait 1080x2400 with 1440x2560 (9:16) video -> fills width, uniform aspect ratio
        val (sxPortrait, syPortrait) = computeFitCenterTextureScale(1080, 2400, 1440, 2560)
        assertEquals(1.0f, sxPortrait, 0.001f)
        assertEquals(0.8f, syPortrait, 0.001f)
        assertEquals(1440f / 2560f, (1080f * sxPortrait) / (2400f * syPortrait), 0.001f)

        // Landscape tablet 2560x1600 with 1440x2560 (9:16) video -> fits height, no stretching
        val (sxLand, syLand) = computeFitCenterTextureScale(2560, 1600, 1440, 2560)
        assertEquals(1.0f, syLand, 0.001f)
        assertEquals(900f / 2560f, sxLand, 0.001f)
        assertEquals(1440f / 2560f, (2560f * sxLand) / (1600f * syLand), 0.001f)

        // Invalid/zero bounds safely return identity
        assertEquals(1f to 1f, computeFitCenterTextureScale(0, 1920, 1440, 2560))
    }

    @Test
    fun splashShowsOnlyFullScreenVideoWithoutControlsOrTextAndSupportsTapToSkip() {
        var dismissed = false
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            GameBoostTheme {
                SplashTransitionOverlay(
                    visible = true,
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeTestRule.mainClock.advanceTimeBy(300L)

        composeTestRule.onNodeWithTag("splash_screen_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("splash_video_surface").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("ZeroX Boost startup animation").assertIsDisplayed()

        // No player controls, titles, or text overlays
        composeTestRule.onNodeWithText("ZeroX BOOST", substring = true, ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Play", substring = true, ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Skip", substring = true, ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Loading", substring = true, ignoreCase = true).assertDoesNotExist()

        assertFalse(dismissed)
        composeTestRule.onNodeWithTag("splash_screen_overlay").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun splashAllowsFullIntroPlaybackWithinSafeMaxDurationAndDismissesPromptly() {
        assertEquals(7000L, SPLASH_VIDEO_MAX_DURATION_MS)
        var dismissed = false
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            GameBoostTheme {
                SplashTransitionOverlay(
                    visible = true,
                    onDismiss = { dismissed = true }
                )
            }
        }

        // Must NOT prematurely cut off at the old 2-second ceiling
        composeTestRule.mainClock.advanceTimeBy(2000L)
        assertFalse(dismissed)

        composeTestRule.mainClock.advanceTimeBy(4500L)
        assertFalse(dismissed)

        composeTestRule.mainClock.advanceTimeBy(600L)
        assertTrue(dismissed)
    }

    @Test
    fun splashSkipsVideoPromptlyWhenReducedMotionOrPowerSaverEnabled() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        var dismissed = false
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            GameBoostTheme {
                SplashTransitionOverlay(
                    visible = true,
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeTestRule.mainClock.advanceTimeBy(50L)
        assertTrue(dismissed)
        composeTestRule.onNodeWithTag("splash_video_surface").assertDoesNotExist()
    }
}
