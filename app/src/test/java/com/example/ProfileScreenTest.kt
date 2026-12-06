package com.example

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.DeviceStats
import com.example.data.ProfileType
import com.example.ui.screens.OnboardingPreferences
import com.example.ui.screens.PlayerProfileInfo
import com.example.ui.screens.ProfilePreferences
import com.example.ui.screens.ProfileScreen
import com.example.ui.theme.GameBoostTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProfileScreenTest {

    private val onboardingSetupRule = object : ExternalResource() {
        override fun before() {
            val ctx = ApplicationProvider.getApplicationContext<Context>()
            OnboardingPreferences.setCompleted(ctx, true)
            ProfilePreferences.save(
                ctx,
                PlayerProfileInfo(
                    username = "ZeroX Player",
                    handle = "#ZX01",
                    tagline = "Tactical mobile gaming profile"
                )
            )
        }
    }

    private val composeActivityRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val ruleChain: RuleChain = RuleChain
        .outerRule(onboardingSetupRule)
        .around(composeActivityRule)

    @After
    fun tearDown() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        OnboardingPreferences.setCompleted(ctx, false)
    }

    @Test
    fun `navigates from Settings to ProfileScreen displays cover banner and returns`() {
        composeActivityRule.waitForIdle()

        composeActivityRule.onNodeWithTag("nav_tab_settings").performClick()
        composeActivityRule.waitForIdle()

        composeActivityRule.onNodeWithTag("settings_profile_button")
            .assertIsDisplayed()
            .performClick()
        composeActivityRule.waitForIdle()

        composeActivityRule.onNodeWithTag("profile_cover_card").assertIsDisplayed()
        composeActivityRule.onNodeWithTag("profile_cover_banner_image").assertIsDisplayed()
        composeActivityRule.onNodeWithTag("profile_avatar").assertIsDisplayed()
        composeActivityRule.onNodeWithTag("profile_username").assertIsDisplayed()
        composeActivityRule.onNodeWithTag("profile_details_below_banner").assertIsDisplayed()

        composeActivityRule.onNodeWithTag("profile_back_button").performClick()
        composeActivityRule.waitForIdle()
        composeActivityRule.onNodeWithTag("settings_lazy_column").assertIsDisplayed()
    }

    @Test
    fun `editing player profile updates username and persists locally`() {
        composeActivityRule.waitForIdle()

        composeActivityRule.onNodeWithTag("nav_tab_settings").performClick()
        composeActivityRule.waitForIdle()
        composeActivityRule.onNodeWithTag("settings_profile_button").performClick()
        composeActivityRule.waitForIdle()

        composeActivityRule.onNodeWithTag("profile_edit_button").performClick()
        composeActivityRule.waitForIdle()

        composeActivityRule.onNodeWithTag("profile_edit_username_input").performTextReplacement("ShadowAce")
        composeActivityRule.onNodeWithTag("profile_edit_handle_input").performTextReplacement("ACE99")
        composeActivityRule.onNodeWithTag("profile_edit_save_button").performClick()
        composeActivityRule.waitForIdle()

        composeActivityRule.onNodeWithText("ShadowAce").assertIsDisplayed()
        composeActivityRule.onNodeWithText("#ACE99").assertIsDisplayed()

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val saved = ProfilePreferences.load(ctx)
        assertEquals("ShadowAce", saved.username)
        assertEquals("#ACE99", saved.handle)
    }
}
