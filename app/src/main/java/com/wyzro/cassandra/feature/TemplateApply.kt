package com.wyzro.cassandra.feature

import com.wyzro.cassandra.core.data.CommandTemplateEntity
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.security.decryptedArguments
import kotlinx.serialization.json.Json

/**
 * The single template-apply rule used by Home, Settings, and Quick
 * Download: a template with stored options replaces the current options
 * wholesale, then its custom arguments are applied on top. A template
 * without stored options only replaces the custom arguments. Corrupt
 * stored options fall back to the current options instead of failing.
 */
fun DownloadOptions.applyTemplate(
    template: CommandTemplateEntity,
    json: Json = Json { ignoreUnknownKeys = true },
): DownloadOptions {
    val templateOptions = template.optionsJson
        .takeIf { it.isNotBlank() }
        ?.let {
            runCatching { json.decodeFromString<DownloadOptions>(it) }.getOrNull()
        }
    return (templateOptions ?: this).copy(
        customArguments = template.decryptedArguments(),
    )
}
