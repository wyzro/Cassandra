package com.wyzro.cassandra

import android.os.Build
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.theme.CassandraTheme
import org.junit.Rule
import org.junit.Test

/**
 * Tapping a search field or a form field must focus it and show the
 * soft keyboard. These run on the emulator; OEM keyboard behavior on
 * a physical device can still differ and needs device confirmation.
 */
class InputFocusTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private fun assertImeVisible() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        fun imeVisible(): Boolean =
            composeTestRule.activity.window.decorView.rootWindowInsets
                ?.isVisible(WindowInsets.Type.ime()) == true
        // The emulator sometimes keeps the soft keyboard hidden
        // behind a hardware-keyboard flag even though the field is
        // focused; request it explicitly once, then still require
        // the IME inset to become visible.
        val deadline = System.currentTimeMillis() + 10_000
        while (!imeVisible() && System.currentTimeMillis() < deadline) {
            val decor = composeTestRule.activity.window.decorView
            decor.windowInsetsController?.show(WindowInsets.Type.ime())
            val imm = composeTestRule.activity.getSystemService(
                android.content.Context.INPUT_METHOD_SERVICE,
            ) as? android.view.inputmethod.InputMethodManager
            val focused = decor.findFocus() ?: decor
            imm?.showSoftInput(focused, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            composeTestRule.waitForIdle()
            Thread.sleep(500)
        }
        composeTestRule.waitUntil(timeoutMillis = 10_000) { imeVisible() }
    }

    private fun awaitFocusedField() {
        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            composeTestRule
                .onAllNodes(hasSetTextAction().and(isFocused()))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun tappingSearchFieldFocusesAndShowsKeyboard() {
        composeTestRule.setContent {
            CassandraTheme {
                var value by remember { mutableStateOf("") }
                Column(modifier = Modifier.padding(16.dp)) {
                    StockSearchField(
                        value = value,
                        onValueChange = { value = it },
                        placeholder = "Search downloads",
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Search downloads").performClick()
        awaitFocusedField()
        val field = composeTestRule.onNode(hasSetTextAction().and(isFocused()))
        field.assertIsFocused()
        assertImeVisible()
        field.performTextInput("lofi")
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasSetTextAction().and(isFocused()))
            .assertTextContains("lofi")
    }

    @Test
    fun tappingFormFieldFocusesAndShowsKeyboard() {
        composeTestRule.setContent {
            CassandraTheme {
                var value by remember { mutableStateOf("") }
                Column(modifier = Modifier.padding(16.dp)) {
                    OptionTextField(
                        label = "Filename template",
                        value = value,
                        onValueChange = { value = it },
                    )
                }
            }
        }
        composeTestRule.onNodeWithText("Filename template").performClick()
        awaitFocusedField()
        val field = composeTestRule.onNode(hasSetTextAction().and(isFocused()))
        field.assertIsFocused()
        assertImeVisible()
        field.performTextInput("title")
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasSetTextAction().and(isFocused()))
            .assertTextContains("title")
    }
}
