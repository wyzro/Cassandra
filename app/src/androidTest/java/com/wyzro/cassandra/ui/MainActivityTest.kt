package com.wyzro.cassandra.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.wyzro.cassandra.MainActivity
import org.junit.Rule
import org.junit.Test

class MainActivityTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    /**
     * A fresh install shows onboarding before Home. Skip it when it is
     * present; on later runs in the same install Home shows directly.
     */
    private fun skipOnboardingIfShown() {
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Skip")
                .fetchSemanticsNodes().isNotEmpty() ||
                composeTestRule.onAllNodesWithText("Search or paste URL")
                    .fetchSemanticsNodes().isNotEmpty()
        }
        val skip = composeTestRule.onAllNodesWithText("Skip")
        if (skip.fetchSemanticsNodes().isNotEmpty()) {
            skip[0].performClick()
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule.onAllNodesWithText("Search or paste URL")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun homeIsDisplayed() {
        skipOnboardingIfShown()
        composeTestRule.onNodeWithText("Search or paste URL").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Settings").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Downloads").assertIsDisplayed()
    }

    @Test
    fun tappingHomeInputFocusesSearchFieldAndShowsKeyboard() {
        skipOnboardingIfShown()
        composeTestRule.onNodeWithText("Search or paste URL").performClick()
        // The search interface slides up and its field must take focus
        // with the keyboard shown; a collapsed-only SearchBar expands
        // into nothing and fails both assertions.
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule
                .onAllNodes(hasSetTextAction().and(isFocused()))
                .fetchSemanticsNodes().isNotEmpty()
        }
        val field = composeTestRule.onNode(hasSetTextAction().and(isFocused()))
        field.assertIsFocused()
        composeTestRule.assertImeVisible()
        field.performTextInput("lofi beats")
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasSetTextAction().and(isFocused()))
            .assertTextContains("lofi beats")
    }
}
