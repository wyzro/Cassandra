package com.wyzro.cassandra.feature.options

import androidx.compose.runtime.saveable.Saver
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.security.withoutSecrets
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val saverJson = Json { ignoreUnknownKeys = true }

/**
 * Saveable state for download options being edited. Secret option values
 * are stripped before the options enter saved instance state, which the
 * system may persist; they must be re-entered after process death, like
 * restored backups.
 */
val DownloadOptionsSaver: Saver<DownloadOptions, String> = Saver(
    save = { options -> saverJson.encodeToString(options.withoutSecrets()) },
    restore = { encoded ->
        runCatching { saverJson.decodeFromString<DownloadOptions>(encoded) }
            .getOrDefault(DownloadOptions())
    },
)
