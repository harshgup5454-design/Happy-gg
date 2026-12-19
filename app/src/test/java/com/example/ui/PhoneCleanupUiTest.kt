package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.example.ui.screens.PhoneCleanupScreen
import com.example.ui.theme.GameBoostTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhoneCleanupUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun phoneCleanupScreen_rendersChecklistItemsCategoriesAndExpandsDetails() {
        var backClicked = 0

        composeTestRule.setContent {
            GameBoostTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    PhoneCleanupScreen(
                        onBackClick = { backClicked++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("phone_cleanup_lazy_column").assertIsDisplayed()
        composeTestRule.onNodeWithText("Clean Up Your Phone").assertIsDisplayed()
        composeTestRule.onNodeWithText("How Android Manages Memory").assertIsDisplayed()

        // Verify key checklist items are present
        composeTestRule.onNodeWithTag("phone_cleanup_lazy_column")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("cleanup_item_dev_dont_keep_activities"))
        composeTestRule.onNodeWithTag("cleanup_item_dev_dont_keep_activities").assertIsDisplayed()

        // Toggle expand item details (must have 48.dp touch target)
        composeTestRule.onNodeWithTag("cleanup_toggle_dev_dont_keep_activities")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("cleanup_toggle_dev_dont_keep_activities").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("WHY IT MATTERS").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("RECOMMENDED ACTION").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("POSSIBLE DISADVANTAGES").performScrollTo().assertIsDisplayed()

        // Back button test
        composeTestRule.onNodeWithTag("phone_cleanup_back_button").performClick()
        assertEquals(1, backClicked)
    }
}
