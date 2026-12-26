package com.wyzro.cassandra.core.util

import java.io.InputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** Distinct import failures so the UI can say what actually happened. */
enum class LinkImportError {
    EMPTY_FILE,
    TOO_LARGE,
    INVALID_ENCODING,
    NO_LINKS,
    UNREADABLE,
}

data class LinkImportResult(
    val links: List<String>,
    /** Every link-shaped candidate found, before dedupe and caps. */
    val candidateCount: Int,
    val duplicateCount: Int,
    /** Candidates dropped as malformed or over the length cap. */
    val rejectedCount: Int,
    /** Candidates dropped because they embed credentials. */
    val credentialCount: Int,
    /** True when a cap stopped more links from being collected. */
    val truncated: Boolean,
) {
    /** Host counts for the preview, most frequent first. Hosts only:
     * full links may carry private paths and query strings. */
    val hostCounts: List<Pair<String, Int>>
        get() = links
            .map { Urls.displayHost(it) }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }
                .thenBy { it.key })
            .map { it.key to it.value }
}

sealed interface LinkImportOutcome {
    data class Success(val result: LinkImportResult) : LinkImportOutcome
    data class Failure(val error: LinkImportError) : LinkImportOutcome
}

/**
 * Pure parser for imported link files (`.txt`, one or many links per
 * line, optionally inside Markdown or prose).
 *
 * Hardening: the caller caps bytes while streaming (see
 * [readCapped]), decoding is strict with UTF-8/UTF-16 BOM support,
 * candidate and accepted counts are capped, links embedding
 * credentials are rejected, and duplicates are counted, not kept.
 */
object LinkImportParser {
    const val MAX_BYTES = 2 * 1024 * 1024
    const val MAX_LINKS = 1_000
    const val MAX_CANDIDATES = 10_000
    const val MAX_LINK_LENGTH = 2_048

    private val candidatePattern = Regex(
        """(?i)\b(?:https?://|www\.)[^\s<>"'`]+""",
    )

    /**
     * Reads at most [maxBytes] from [stream], aborting as soon as the
     * cap is exceeded instead of loading the whole file first.
     * Returns null when the stream is larger than the cap.
     */
    fun readCapped(stream: InputStream, maxBytes: Int = MAX_BYTES): ByteArray? {
        val buffer = ByteArray(32 * 1024)
        var result = ByteArray(0)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) return result
            if (result.size + read > maxBytes) return null
            result += buffer.copyOf(read)
        }
    }

    fun parse(bytes: ByteArray): LinkImportOutcome {
        if (bytes.isEmpty()) return LinkImportOutcome.Failure(LinkImportError.EMPTY_FILE)
        if (bytes.size > MAX_BYTES) {
            return LinkImportOutcome.Failure(LinkImportError.TOO_LARGE)
        }
        val text = decode(bytes)
            ?: return LinkImportOutcome.Failure(LinkImportError.INVALID_ENCODING)
        return parseText(text)
    }

    fun parseText(text: String): LinkImportOutcome {
        if (text.isBlank()) return LinkImportOutcome.Failure(LinkImportError.EMPTY_FILE)
        val links = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        var candidates = 0
        var duplicates = 0
        var rejected = 0
        var credentials = 0
        var truncated = false
        for (match in candidatePattern.findAll(text)) {
            if (candidates >= MAX_CANDIDATES) {
                truncated = true
                break
            }
            candidates++
            val candidate = trimCandidate(match.value)
            when (val checked = checkCandidate(candidate)) {
                is Checked.Rejected -> rejected++
                is Checked.Credential -> credentials++
                is Checked.Accepted -> {
                    if (!seen.add(checked.dedupeKey)) {
                        duplicates++
                    } else if (links.size >= MAX_LINKS) {
                        truncated = true
                    } else {
                        links += checked.link
                    }
                }
            }
        }
        if (links.isEmpty()) {
            return LinkImportOutcome.Failure(LinkImportError.NO_LINKS)
        }
        return LinkImportOutcome.Success(
            LinkImportResult(
                links = links,
                candidateCount = candidates,
                duplicateCount = duplicates,
                rejectedCount = rejected,
                credentialCount = credentials,
                truncated = truncated,
            ),
        )
    }

    private sealed interface Checked {
        data class Accepted(val link: String, val dedupeKey: String) : Checked
        data object Rejected : Checked
        data object Credential : Checked
    }

    private fun checkCandidate(candidate: String): Checked {
        if (candidate.length > MAX_LINK_LENGTH) return Checked.Rejected
        val normalized = Urls.normalize(candidate)
        val uri = runCatching { URI(normalized) }.getOrNull()
            ?: return Checked.Rejected
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return Checked.Rejected
        if (uri.userInfo != null) return Checked.Credential
        val host = uri.host?.lowercase()?.trimEnd('.')
        if (host.isNullOrBlank()) return Checked.Rejected
        // Rebuild with a canonical scheme/host for dedupe while keeping
        // the raw path, query, and fragment untouched.
        val netloc = buildString {
            if (host.contains(':')) append('[').append(host).append(']')
            else append(host)
            if (uri.port != -1) append(':').append(uri.port)
        }
        val link = buildString {
            append(scheme).append("://").append(netloc)
            append(uri.rawPath.orEmpty())
            uri.rawQuery?.let { append('?').append(it) }
            uri.rawFragment?.let { append('#').append(it) }
        }
        return Checked.Accepted(link = link, dedupeKey = link)
    }

    /**
     * Trims prose and Markdown wrapping: trailing sentence punctuation
     * and closing brackets that have no matching opener inside the
     * candidate (for example `[title](https://example.com/a)`), while
     * keeping balanced brackets that belong to the link itself.
     */
    internal fun trimCandidate(raw: String): String {
        var value = raw.trim()
        while (value.isNotEmpty()) {
            val last = value.last()
            value = when {
                last in ".,;:!?>" -> value.dropLast(1)
                last == '*' || last == '~' -> value.dropLast(1)
                last == ')' && value.count { it == ')' } > value.count { it == '(' } ->
                    value.dropLast(1)
                last == ']' && value.count { it == ']' } > value.count { it == '[' } ->
                    value.dropLast(1)
                last == '}' && value.count { it == '}' } > value.count { it == '{' } ->
                    value.dropLast(1)
                else -> return value
            }
        }
        return value
    }

    private fun decode(bytes: ByteArray): String? {
        val (charset, offset) = when {
            bytes.startsWith(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())) ->
                StandardCharsets.UTF_8 to 3
            bytes.startsWith(byteArrayOf(0xFF.toByte(), 0xFE.toByte())) ->
                StandardCharsets.UTF_16LE to 2
            bytes.startsWith(byteArrayOf(0xFE.toByte(), 0xFF.toByte())) ->
                StandardCharsets.UTF_16BE to 2
            else -> sniffUtf16(bytes) to 0
        }
        return try {
            charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset))
                .toString()
                .trimStart('\uFEFF')
        } catch (error: CharacterCodingException) {
            null
        }
    }

    /** UTF-16 without a BOM, detected by NUL-byte distribution. */
    private fun sniffUtf16(bytes: ByteArray): java.nio.charset.Charset {
        val sample = minOf(bytes.size, 4_096)
        if (sample < 4) return StandardCharsets.UTF_8
        var evenNuls = 0
        var oddNuls = 0
        for (index in 0 until sample) {
            if (bytes[index] == 0.toByte()) {
                if (index % 2 == 0) evenNuls++ else oddNuls++
            }
        }
        val pairs = sample / 2
        fun sparse(nuls: Int) = nuls == 0 || nuls * 50 < pairs
        return when {
            oddNuls > pairs / 4 && sparse(evenNuls) ->
                StandardCharsets.UTF_16LE
            evenNuls > pairs / 4 && sparse(oddNuls) ->
                StandardCharsets.UTF_16BE
            else -> StandardCharsets.UTF_8
        }
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
}
