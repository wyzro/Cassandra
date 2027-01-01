package com.wyzro.cassandra.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
                appearance = AppearanceSettings(
                    dynamicColor = false,
                    seedColorArgb = if (enabled) 0xFF0B57D0 else 0xFF6750A4,
                ),
            ) {
                var page by remember { mutableStateOf("Settings") }
                Text(page)
                androidx.compose.material3.Button(onClick = { page = "Appearance" }) {
                    Text("Open")
                }
            }
        }
        composeRule.onNodeWithText("Open").performClick()
        composeRule.onNodeWithText("Appearance").assertIsDisplayed()
        composeRule.runOnIdle { enabled = true }
        composeRule.onNodeWithText("Appearance").assertIsDisplayed()
        composeRule.runOnIdle { enabled = false }
        composeRule.onNodeWithText("Appearance").assertIsDisplayed()
    }
}
