package com.wyzro.cassandra.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.wyzro.cassandra.MainActivity
import java.io.File
import java.io.FileOutputStream
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/**
 * Captures the running app for the README showcase. Opt-in only:
 * pass `-Pandroid.testInstrumentationRunnerArguments.showcase=true`.
 */
class ShowcaseCaptureTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun captureShowcaseScreens() {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("showcase") == "true")

        skipOnboardingIfShown()
        capture("home")

        composeTestRule.onNodeWithText("Search or paste URL").performClick()
        composeTestRule.waitForIdle()
        capture("search")
        pressBack()

        composeTestRule.onNodeWithContentDescription("History").performClick()
        composeTestRule.waitForIdle()
        capture("downloads")
        composeTestRule.onNodeWithText("History").performClick()
        composeTestRule.waitForIdle()
        capture("history")
        pressBack()

        composeTestRule.onNodeWithContentDescription("Settings").performClick()
        composeTestRule.waitForIdle()
        capture("settings")
        composeTestRule.onNodeWithText("About").performClick()
        composeTestRule.waitForIdle()
        capture("about")
    }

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

    private fun pressBack() {
        composeTestRule.activity.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
    }

    private fun capture(name: String) {
        composeTestRule.waitForIdle()
        val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        val directory = composeTestRule.activity.getExternalFilesDir("showcase")
        val file = File(directory, "$name.png")
        FileOutputStream(file).use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
    }
}
