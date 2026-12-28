package com.wyzro.cassandra.feature.options

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.res.stringResource
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.ui.ConfigFieldDefault
import com.wyzro.cassandra.ui.LocalConfigFieldDefaults

/** Common fields that are not part of the advanced registry. */
private fun commonConfigFields(): List<AdvancedField> = listOf(
    AdvancedField(
        labelRes = R.string.download_mode,
        flag = "mode",
        category = AdvancedCategory.FORMAT,
        value = { it.mode },
        copyFrom = { source, target -> target.copy(mode = source.mode) },
    ),
    AdvancedField(
        labelRes = R.string.quality,
        flag = "quality",
        category = AdvancedCategory.FORMAT,
        value = { it.preset },
        copyFrom = { source, target -> target.copy(preset = source.preset) },
    ),
    AdvancedField(
        labelRes = R.string.audio_format,
        flag = "audio format",
        category = AdvancedCategory.FORMAT,
        value = { it.audioFormat },
        copyFrom = { source, target ->
            target.copy(audioFormat = source.audioFormat)
        },
    ),
    AdvancedField(
        labelRes = R.string.audio_quality,
        flag = "audio quality",
        category = AdvancedCategory.FORMAT,
        value = { it.audioQuality },
        copyFrom = { source, target ->
            target.copy(audioQuality = source.audioQuality)
        },
    ),
    AdvancedField(
        labelRes = R.string.container_label,
        flag = "--merge-output-format",
        category = AdvancedCategory.FORMAT,
        value = { it.mergeOutputFormat },
        copyFrom = { source, target ->
            target.copy(mergeOutputFormat = source.mergeOutputFormat)
        },
    ),
    AdvancedField(
        labelRes = R.string.cookie_profile,
        flag = "cookie profile",
        category = AdvancedCategory.EXTRACTOR,
        secret = true,
        value = { it.cookieProfileId },
        copyFrom = { source, target ->
            target.copy(cookieProfileId = source.cookieProfileId)
        },
    ),
    AdvancedField(
        labelRes = R.string.exact_format_optional,
        flag = "--format",
        category = AdvancedCategory.FORMAT,
        value = { it.formatSelector },
        copyFrom = { source, target ->
            target.copy(formatSelector = source.formatSelector)
        },
    ),
    AdvancedField(
        labelRes = R.string.music_title,
        flag = "title",
        category = AdvancedCategory.METADATA,
        value = { it.metadataTitle },
        copyFrom = { source, target ->
            target.copy(metadataTitle = source.metadataTitle)
        },
    ),
    AdvancedField(
        labelRes = R.string.ui_creator,
        flag = "artist",
        category = AdvancedCategory.METADATA,
        value = { it.metadataArtist },
        copyFrom = { source, target ->
            target.copy(metadataArtist = source.metadataArtist)
        },
    ),
    AdvancedField(
        labelRes = R.string.filename_label,
        flag = "--output",
        category = AdvancedCategory.FILE,
        value = { it.filenameTemplate },
        copyFrom = { source, target ->
            target.copy(filenameTemplate = source.filenameTemplate)
        },
    ),
)

internal val commonFields: List<AdvancedField>
    get() = commonConfigFields()

internal val allConfigFields: List<AdvancedField>
    get() = (advancedFields + commonConfigFields())
        .distinctBy { it.labelRes to it.flag }

internal fun configFieldsFor(category: AdvancedCategory): List<AdvancedField> =
    advancedFields.filter { it.category == category }

internal fun modifiedFieldCount(
    fields: List<AdvancedField>,
    defaults: DownloadOptions,
    current: DownloadOptions,
): Int = fields.count { it.value(current) != it.value(defaults) }

/**
 * Validates the full options being saved, not only the visible
 * group, so a save cannot fail in the repository after the UI
 * already reported success. An error already present unchanged in
 * [baseline] is carried over, matching the settings guard: editing
 * one group never traps the user on a stored value from another.
 */
internal fun validateFullOptions(
    current: DownloadOptions,
    baseline: DownloadOptions,
): String? {
    val error = Arguments.validateFormOptions(current) ?: return null
    return if (error == Arguments.validateFormOptions(baseline)) {
        null
    } else {
        error
    }
}

/** Validates only [fields] from [current], isolated from other groups. */
internal fun validateConfigFields(
    fields: List<AdvancedField>,
    current: DownloadOptions,
): String? = Arguments.validateFormOptions(
    resetFields(fields, current, DownloadOptions()),
)

internal fun resetFields(
    fields: List<AdvancedField>,
    defaults: DownloadOptions,
    current: DownloadOptions,
): DownloadOptions = fields.fold(current) { options, field ->
    field.copyFrom(defaults, options)
}

@Composable
internal fun formatConfigDefault(
    field: AdvancedField,
    defaults: DownloadOptions,
): String {
    val value = field.value(defaults)
    val base = when {
        field.secret && value != null && value.toString().isNotBlank() ->
            stringResource(R.string.config_value_hidden)
        value == null || value.toString().isBlank() ->
            stringResource(R.string.config_value_empty)
        value is Boolean -> stringResource(
            if (value) R.string.config_value_on else R.string.config_value_off,
        )
        value is Enum<*> -> value.name.lowercase()
            .replace('_', ' ')
            .replaceFirstChar { it.uppercase() }
        // Long free-text defaults are truncated for display; the
        // full value stays in the field itself.
        else -> value.toString().let { text ->
            if (text.length > 64) text.take(63) + "…" else text
        }
    }
    return buildString {
        append(base)
        if (field.unitRes != null) {
            append(' ')
            append(stringResource(field.unitRes))
        }
        if (field.rangeText != null) {
            append(" · ")
            append(stringResource(R.string.config_range, field.rangeText))
        }
        if (field.zeroRes != null) {
            append(" · ")
            append(stringResource(field.zeroRes))
        }
    }
}

/**
 * Provides per-field default metadata to every form control inside
 * [content]. Defaults are the inherited values for this form: stock
 * values in Settings defaults, Settings defaults in Customize, and
 * the starting options in template and observed-source editors.
 */
@Composable
internal fun DownloadOptionsDefaultScope(
    defaults: DownloadOptions,
    current: DownloadOptions,
    onCurrentChange: (DownloadOptions) -> Unit,
    content: @Composable () -> Unit,
) {
    val metadata = LinkedHashMap<String, ConfigFieldDefault>()
    allConfigFields.forEach { field ->
        val label = stringResource(field.labelRes)
        if (label !in metadata) {
            metadata[label] = ConfigFieldDefault(
                text = formatConfigDefault(field, defaults),
                modified = field.value(current) != field.value(defaults),
                onReset = {
                    onCurrentChange(field.copyFrom(defaults, current))
                },
            )
        }
    }
    CompositionLocalProvider(LocalConfigFieldDefaults provides metadata) {
        content()
    }
}
