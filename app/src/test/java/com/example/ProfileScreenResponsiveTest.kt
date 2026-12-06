package com.example

import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.example.data.DeviceStats
import com.example.data.ProfileType
import com.example.ui.screens.ProfileScreen
import com.example.ui.theme.GameBoostTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProfileScreenResponsiveTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `profile banner and details render cleanly on compact phone viewport`() {
        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 780.dp))
            ) {
                GameBoostTheme {
                    ProfileScreen(
                        deviceStats = DeviceStats(deviceModel = "Compact Phone", displayRefreshRate = 120f),
                        activeProfile = ProfileType.SMOOTHNESS_FOCUS,
                        savedGamesCount = 4,
                        recordedSessionsCount = 9,
                        isPremium = true
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("profile_cover_banner_image").assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_avatar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_username").assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_details_below_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Compact Phone").assertIsDisplayed()
    }

    @Test
    fun `profile banner and details render cleanly on wide tablet viewport`() {
        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(720.dp, 900.dp))
            ) {
                GameBoostTheme {
                    ProfileScreen(
                        deviceStats = DeviceStats(deviceModel = "Tablet Pro", displayRefreshRate = 144f),
                        activeProfile = ProfileType.BALANCED,
                        savedGamesCount = 6,
                        recordedSessionsCount = 12,
                        isPremium = false
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("profile_cover_banner_image").assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_avatar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_username").assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_details_below_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Tablet Pro").assertIsDisplayed()
    }
}
