package com.wyzro.cassandra.feature

import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.TemplateUi

/**
 * The single template-apply rule used by Home, Settings, and Quick
 * Download: a template with stored options replaces the current options
 * wholesale, then its custom arguments are applied on top. A template
 * without stored options only replaces the custom arguments. Corrupt
 * stored options are already dropped by the repository mapping and fall
 * back to the current options instead of failing.
 */
fun DownloadOptions.applyTemplate(template: TemplateUi): DownloadOptions {
    return (template.options ?: this).copy(
        customArguments = template.arguments,
    )
}
