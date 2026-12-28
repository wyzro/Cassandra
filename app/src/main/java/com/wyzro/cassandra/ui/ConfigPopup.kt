package com.wyzro.cassandra.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R

/** Default state shown under one config field. */
data class ConfigFieldDefault(
    val text: String,
    val modified: Boolean,
    val onReset: (() -> Unit)? = null,
)

/**
 * Field defaults for the form currently being edited, keyed by the
 * localized field label. Form components read this so every field can
 * show its default, modified state, and per-field reset without each
 * call site repeating the same wiring.
 */
val LocalConfigFieldDefaults =
    compositionLocalOf<Map<String, ConfigFieldDefault>> { emptyMap() }

/** True while content is inside [ConfigPopup]. */
val LocalInConfigPopup = compositionLocalOf { false }

@Composable
fun ConfigFieldMeta(
    label: String,
    explicit: ConfigFieldDefault? = null,
    modifier: Modifier = Modifier,
) {
    val meta = explicit ?: LocalConfigFieldDefaults.current[label] ?: return
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = buildString {
                append(stringResource(R.string.config_default_value, meta.text))
                if (meta.modified) {
                    append(" · ")
                    append(stringResource(R.string.config_modified))
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (meta.modified) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.weight(1f),
        )
        if (meta.modified && meta.onReset != null) {
            TextButton(onClick = meta.onReset) {
                Text(stringResource(R.string.config_reset_field))
            }
        }
    }
}

/**
 * Controlled popup for one config form. Navigation and menus stay on
 * standalone pages; only editing happens here. The caller owns a
 * draft and applies it on Save, so Cancel never leaks partial edits.
 * Long forms get a full-height sheet with its own scroll area, a
 * pinned action row, keyboard insets, and a discard guard.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ConfigPopup(
    title: String,
    subtitle: String = "",
    dirty: Boolean,
    modifiedCount: Int = 0,
    validationError: String? = null,
    saveEnabled: Boolean = validationError == null,
    saveLabel: String = stringResource(R.string.ui_save),
    resetLabel: String = stringResource(R.string.config_reset_group),
    onReset: (() -> Unit)? = null,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    content: @Composable () -> Unit,
) {
    var confirmDiscard by remember { mutableStateOf(false) }
    fun requestCancel() {
        if (dirty) confirmDiscard = true else onCancel()
    }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            if (target == SheetValue.Hidden && dirty) {
                confirmDiscard = true
                false
            } else {
                true
            }
        },
    )
    ModalBottomSheet(
        onDismissRequest = { requestCancel() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        CompositionLocalProvider(LocalInConfigPopup provides true) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxWidth()
                        .fillMaxHeight(0.94f)
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp),
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (subtitle.isNotBlank() || modifiedCount > 0) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = buildString {
                                if (subtitle.isNotBlank()) append(subtitle)
                                if (modifiedCount > 0) {
                                    if (isNotEmpty()) append(" · ")
                                    append(
                                        stringResource(
                                            R.string.config_modified_count,
                                            modifiedCount,
                                        ),
                                    )
                                }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        content()
                        Spacer(Modifier.height(8.dp))
                    }
                    if (validationError != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            validationError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(
                                8.dp,
                                Alignment.End,
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (onReset != null) {
                                FilledTonalButton(onClick = onReset) {
                                    Text(resetLabel)
                                }
                            }
                            TextButton(onClick = { requestCancel() }) {
                                Text(stringResource(R.string.cancel))
                            }
                            Button(
                                onClick = onSave,
                                enabled = saveEnabled,
                            ) {
                                Text(saveLabel)
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.config_discard_title)) },
            text = { Text(stringResource(R.string.config_discard_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        onCancel()
                    },
                ) {
                    Text(stringResource(R.string.config_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) {
                    Text(stringResource(R.string.config_keep_editing))
                }
            },
        )
    }
}
