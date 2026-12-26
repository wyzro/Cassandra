package com.wyzro.cassandra.core.data

import com.wyzro.cassandra.core.util.sha256Hex
import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Provenance export for one finished download. Field names and order
 * are the `cassandra-provenance/1` format; [sha256] is null when the
 * output could not be read, so an unknown checksum is never reported
 * as the hash of empty content.
 */
@Serializable
internal data class ProvenanceExport(
    val schema: String = "cassandra-provenance/1",
    val title: String,
    val sourceUrl: String,
    val extractor: String,
    val mediaId: String,
    val uploader: String,
    val durationSeconds: Long,
    val thumbnailUrl: String,
    val mode: String,
    val preset: String,
    val captions: Boolean,
    val outputName: String,
    val outputMimeType: String,
    val outputSizeBytes: Long,
    val sha256: String?,
    val completedAtMillis: Long,
)

private val provenanceJson = Json {
    prettyPrint = true
    explicitNulls = true
    encodeDefaults = true
}

internal fun encodeProvenanceExport(export: ProvenanceExport): String =
    provenanceJson.encodeToString(export)

/**
 * SHA-256 of the stream [openStream] returns, or null when there is no
 * stream or reading it fails.
 */
internal fun provenanceChecksum(openStream: () -> InputStream?): String? =
    runCatching {
        openStream()?.use { stream -> sha256Hex(stream) }
    }.getOrNull()
