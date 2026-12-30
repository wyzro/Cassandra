package com.wyzro.cassandra.ui

import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import org.junit.Assert.assertEquals
import org.junit.Test

class FieldsKeyboardOptionsTest {
    @Test
    fun technicalFieldDefaultsToNextWithoutAutocorrect() {
        val options = optionKeyboardOptions(
            keyboardType = KeyboardType.Text,
            singleLine = true,
        )
        assertEquals(ImeAction.Next, options.imeAction)
        assertEquals(false, options.autoCorrectEnabled)
        assertEquals(KeyboardCapitalization.None, options.capitalization)
    }

    @Test
    fun multilineFieldKeepsDefaultImeAction() {
        val options = optionKeyboardOptions(
            keyboardType = KeyboardType.Text,
            singleLine = false,
        )
        assertEquals(ImeAction.Default, options.imeAction)
    }

    @Test
    fun explicitDoneWinsOverSingleLineDefault() {
        val options = optionKeyboardOptions(
            keyboardType = KeyboardType.Uri,
            singleLine = true,
            imeAction = ImeAction.Done,
        )
        assertEquals(ImeAction.Done, options.imeAction)
    }

    @Test
    fun proseOptInEnablesAutocorrectAndCapitalization() {
        val options = optionKeyboardOptions(
            keyboardType = KeyboardType.Text,
            singleLine = true,
            autoCorrectEnabled = true,
        )
        assertEquals(true, options.autoCorrectEnabled)
        assertEquals(KeyboardCapitalization.Sentences, options.capitalization)
    }

    @Test
    fun sensitiveKeyboardsNeverAutocorrect() {
        listOf(
            KeyboardType.Uri,
            KeyboardType.Password,
            KeyboardType.Number,
            KeyboardType.Decimal,
            KeyboardType.Email,
        ).forEach { keyboardType ->
            val options = optionKeyboardOptions(
                keyboardType = keyboardType,
                singleLine = true,
                autoCorrectEnabled = true,
            )
            assertEquals(keyboardType, options.keyboardType)
            assertEquals(false, options.autoCorrectEnabled)
            assertEquals(KeyboardCapitalization.None, options.capitalization)
        }
    }
}
