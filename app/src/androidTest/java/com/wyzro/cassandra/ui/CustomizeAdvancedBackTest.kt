package com.wyzro.cassandra.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.feature.home.PreviewContent
import com.wyzro.cassandra.feature.options.DownloadFlowPage
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Rule
import org.junit.Test

class CustomizeAdvancedBackTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun advancedBackRestoresCustomizeDraftToggleAndScroll() {
        composeTestRule.setContent {
            CassandraTheme {
                var showAdvanced by rememberSaveable {
                    mutableStateOf(false)
                }
                val stateHolder = rememberSaveableStateHolder()
                if (showAdvanced) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        Column {
                            Text("Advanced options page")
                            Button(onClick = { showAdvanced = false }) {
                                Text("Back to download")
                            }
                        }
                    }
                } else {
                    stateHolder.SaveableStateProvider("customize") {
                        PreviewContent(
                            url = "https://example.com/video",
                            metadata = MediaMetadata(
                                id = "video-1",
                                title = "Original title",
                                uploader = "Creator",
                                webpageUrl = "https://example.com/video",
                            ),
                            initialOptions = DownloadOptions(),
                            defaultOptions = DownloadOptions(),
                            destinationLabels = mapOf(
                                DownloadMode.VIDEO to "Download/Cassandra",
                            ),
                            cookieProfiles = emptyList(),
                            templates = emptyList(),
                            page = DownloadFlowPage.CUSTOMIZE,
                            onPageChange = {},
                            onOpenAdvancedOptions = { showAdvanced = true },
                            onDismiss = {},
                            onMessage = {},
                            onDownload = { _, _, _, _, _, _, _, _ -> },
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("Title")
            .performTextReplacement("Draft title")
        composeTestRule.onNodeWithText("Wi-Fi only")
            .performScrollTo()
            .assertIsOff()
        composeTestRule.onNodeWithText("Wi-Fi only")
            .performClick()
        composeTestRule.onNodeWithText("Wi-Fi only").assertIsOn()
        composeTestRule.onNodeWithText("Open advanced options")
            .performScrollTo()
            .assertExists()
        composeTestRule.onNodeWithText("Open advanced options")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Advanced options page")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Back to download").performClick()

        composeTestRule.onNodeWithText("Customize").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open advanced options")
            .performScrollTo()
            .assertExists()
        composeTestRule.onNodeWithText("Wi-Fi only")
            .performScrollTo()
            .assertIsOn()
        composeTestRule.onNodeWithText("Draft title")
            .performScrollTo()
            .assertExists()
    }
}
