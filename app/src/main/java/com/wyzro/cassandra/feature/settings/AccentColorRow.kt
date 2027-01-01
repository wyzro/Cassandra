package com.wyzro.cassandra.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.theme.contrastingOnColor
import com.wyzro.cassandra.ui.theme.formatHexColor
import com.wyzro.cassandra.ui.theme.isHexColorDraftInvalid
import com.wyzro.cassandra.ui.theme.parseHexColor

private val AccentSwatches = listOf(
    0xFF6750A4, 0xFF0B57D0, 0xFF006A63, 0xFF4A6B00,
    0xFF9C4368, 0xFFB3261E, 0xFF8A5A00, 0xFF37474F,
)

/** Custom accent color: swatches plus a hex field, flat and simple. */
@Composable
internal fun AccentColorRow(
    argb: Long,
    onSelect: (Long) -> Unit,
) {
    val label = stringResource(R.string.appearance_custom_color)
    var hexText by remember { mutableStateOf(formatHexColor(argb)) }
    // Sync the draft only when the color changes from outside this row
    // (a swatch or preset). A valid draft the user just typed already
    // parses to argb, so typing is never reformatted mid-edit.
    var knownArgb by remember { mutableStateOf(argb) }
    // Values typed here reach argb asynchronously; remember them so
    // a late emission never overwrites a newer draft.
    val selfEmitted = remember { mutableSetOf<Long>() }
    if (argb != knownArgb) {
        knownArgb = argb
        if (argb !in selfEmitted && parseHexColor(hexText) != argb) {
            hexText = formatHexColor(argb)
        }
    }
    val hexInvalid = isHexColorDraftInvalid(hexText)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(R.string.appearance_custom_color_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(AccentSwatches) { swatch ->
                val selected = swatch == argb
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .selectable(selected = selected, role = Role.RadioButton) {
                            selfEmitted.clear()
                            onSelect(swatch)
                        }
                        .semantics {
                            contentDescription = "$label ${formatHexColor(swatch)}"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(Color(swatch))
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = MaterialTheme.shapes.small,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = contrastingOnColor(Color(swatch)),
                            )
                        }
                    }
                }
            }
        }
        OptionTextField(
            label = stringResource(R.string.appearance_hex_hint),
            value = hexText,
            onValueChange = { value ->
                hexText = value
                parseHexColor(value)?.let {
                    selfEmitted += it
                    onSelect(it)
                }
            },
            placeholder = stringResource(R.string.appearance_hex_hint),
            isError = hexInvalid,
            supportingText = if (hexInvalid) {
                stringResource(R.string.appearance_hex_invalid)
            } else {
                ""
            },
        )
    }
}
