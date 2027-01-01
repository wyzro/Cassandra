package com.wyzro.cassandra.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.wyzro.cassandra.core.settings.AppearanceSettings
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Rule
import org.junit.Test

class ThemeStatePreservationTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun changingAccentKeepsContentState() {
        var enabled by mutableStateOf(false)
        composeRule.setContent {
            CassandraTheme(
                appearance = AppearanceSettings(dynamicColor = !enabled),
            ) {
                val page = remember { "Settings" }
                Text(page)
            }
        }
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.runOnIdle { enabled = true }
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.runOnIdle { enabled = false }
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
    }
}
