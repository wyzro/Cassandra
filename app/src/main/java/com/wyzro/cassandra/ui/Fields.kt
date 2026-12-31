package com.wyzro.cassandra.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import kotlinx.coroutines.delay

/**
 * Stock Material 3 search field, used only for actual search inputs:
 * the unified search-or-URL entry and in-page search fields. Form and
 * option entry uses [OptionTextField]. All shape, color, elevation, and
 * typography come from Material defaults and the theme color scheme.
 *
 * These are in-page fields: the content below the field is the search
 * surface, so there is no separate expanded suggestion panel. The
 * input field therefore runs in the expanded state directly. Wrapping
 * it in the collapsed state-based SearchBar without an expanded
 * counterpart makes a tap expand into nothing and the keyboard never
 * appears; pairing it with an empty expanded docked bar covers the
 * page with a blank panel instead.
 *
 * [autoFocus] requests focus and shows the keyboard after
 * [autoFocusDelayMillis], so a page transition can finish first.
 * [onExpand] instead reports the tap on a read-only field (the Home
 * entry point) through focus, so the caller can open its own search
 * interface without an overlay intercepting touches.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onSearch: (String) -> Unit = {},
    autoFocus: Boolean = false,
    autoFocusDelayMillis: Long = 0,
    onExpand: (() -> Unit)? = null,
) {
    val textFieldState = rememberTextFieldState(value)
    val searchBarState = rememberSearchBarState(
        initialValue = SearchBarValue.Expanded,
    )
    val focusRequester = remember { FocusRequester() }
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnExpand by rememberUpdatedState(onExpand)
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(value) {
        if (textFieldState.text.toString() != value) {
            textFieldState.edit { replace(0, length, value) }
        }
    }
    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }.collect { text ->
            if (text != currentValue) currentOnValueChange(text)
        }
    }
    LaunchedEffect(autoFocus, autoFocusDelayMillis) {
        if (autoFocus) {
            if (autoFocusDelayMillis > 0) delay(autoFocusDelayMillis)
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    // The expanded input field is transparent on its own because the
    // expanded surface normally paints the container behind it. In-page
    // fields paint that container with the search bar's own default
    // shape and container color, so the field keeps its stock pill
    // affordance without a separate expanded panel.
    Surface(
        modifier = modifier,
        shape = SearchBarDefaults.inputFieldShape,
        color = SearchBarDefaults.colors().containerColor,
    ) {
        SearchBarDefaults.InputField(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { focusState ->
                    if (focusState.isFocused) currentOnExpand?.invoke()
                },
            textFieldState = textFieldState,
            searchBarState = searchBarState,
            onSearch = onSearch,
            enabled = enabled,
            readOnly = readOnly,
            placeholder = if (placeholder.isBlank()) {
                null
            } else {
                { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            },
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            keyboardOptions = keyboardOptions,
            lineLimits = if (singleLine) {
                TextFieldLineLimits.SingleLine
            } else {
                TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 5)
            },
        )
    }
}

@Composable
private fun flatTextFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    errorIndicatorColor = MaterialTheme.colorScheme.error,
)

/**
 * Form field for option values. Most values are exact technical text
 * (URLs, templates, filters, arguments), so autocorrect and automatic
 * capitalization stay off unless a caller opts in for prose such as a
 * name or title. Single-line fields advance with Next by default;
 * the last field of a bounded form passes [ImeAction.Done] instead.
 */
@Composable
fun OptionTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String = "",
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction? = null,
    autoCorrectEnabled: Boolean = false,
    placeholder: String = "",
    isError: Boolean = false,
    focusRequester: FocusRequester? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
    fieldDefault: ConfigFieldDefault? = null,
) {
    // The label sits above the field so long localized labels wrap in
    // full instead of truncating inside the filled field. Tapping the
    // label focuses the field, like a built-in floating label.
    val ownFocusRequester = remember { FocusRequester() }
    val effectiveFocusRequester = focusRequester ?: ownFocusRequester
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (label.isNotBlank()) {
            // The field itself carries the label for screen
            // readers; clearing the visible label's semantics
            // avoids a duplicate stop while keeping tap-to-focus.
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.heightIn(min = 40.dp)
                    .clearAndSetSemantics {}
                    .clickable { effectiveFocusRequester.requestFocus() },
                color = if (isError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth()
                .semantics { contentDescription = label }
                .focusRequester(effectiveFocusRequester),
            placeholder = if (placeholder.isBlank()) {
                null
            } else {
                { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            },
            supportingText = if (supportingText.isBlank()) {
                null
            } else {
                { Text(supportingText) }
            },
            trailingIcon = trailingIcon ?: if (singleLine && value.isNotEmpty()) {
                {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.bulk_clear_selection),
                        )
                    }
                }
            } else {
                null
            },
            isError = isError,
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 2,
            maxLines = if (singleLine) 1 else 5,
            keyboardOptions = optionKeyboardOptions(
                keyboardType = keyboardType,
                singleLine = singleLine,
                imeAction = imeAction,
                autoCorrectEnabled = autoCorrectEnabled,
            ),
            visualTransformation = visualTransformation,
            shape = MaterialTheme.shapes.small,
            colors = flatTextFieldColors(),
        )
        ConfigFieldMeta(label = label, explicit = fieldDefault)
    }
}

/**
 * Keyboard behavior for [OptionTextField]. Autocorrect only applies
 * to prose text fields that opt in; URL, password, and numeric
 * keyboards never autocorrect or capitalize, even if asked, so a
 * typed address, token, or number reaches the engine unchanged.
 */
internal fun optionKeyboardOptions(
    keyboardType: KeyboardType,
    singleLine: Boolean,
    imeAction: ImeAction? = null,
    autoCorrectEnabled: Boolean = false,
): KeyboardOptions {
    val prose = autoCorrectEnabled &&
        (keyboardType == KeyboardType.Text || keyboardType == KeyboardType.Ascii)
    return KeyboardOptions(
        capitalization = if (prose) {
            KeyboardCapitalization.Sentences
        } else {
            KeyboardCapitalization.None
        },
        autoCorrectEnabled = prose,
        keyboardType = keyboardType,
        imeAction = imeAction
            ?: if (singleLine) ImeAction.Next else ImeAction.Default,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> DropdownField(
    label: String,
    value: T,
    options: List<T>,
    optionLabel: (T) -> String,
    onValueChange: (T) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    optionSupporting: ((T) -> String?)? = null,
    info: FeatureInfo? = null,
    fieldDefault: ConfigFieldDefault? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    // Stock exposed dropdown menu: read-only filled tonal field with
    // the label above it, anchored menu with check state for the selection.
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (label.isNotBlank()) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.heightIn(min = 40.dp)
                    .clearAndSetSemantics {}
                    .clickable { expanded = true },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it },
                modifier = Modifier.weight(1f),
            ) {
                TextField(
                    value = optionLabel(value),
                    onValueChange = {},
                    readOnly = true,
                    singleLine = false,
                    maxLines = 2,
                    supportingText = supportingText?.let { text -> { Text(text) } },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                    },
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .semantics { contentDescription = label }
                        .fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    colors = flatTextFieldColors(),
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                ) {
                    options.forEach { option ->
                        DropdownMenuItem(
                            // The check icon is visual only; expose the
                            // current value to screen readers too.
                            modifier = Modifier.semantics {
                                this.selected = option == value
                            },
                            text = {
                                Column {
                                    Text(optionLabel(option))
                                    optionSupporting?.invoke(option)?.let { supporting ->
                                        Text(
                                            supporting,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier.size(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (option == value) {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                        )
                                    }
                                }
                            },
                            onClick = {
                                onValueChange(option)
                                expanded = false
                            },
                        )
                    }
                }
            }
            if (info != null) FeatureInfoButton(info)
        }
        ConfigFieldMeta(label = label, explicit = fieldDefault)
    }
}
