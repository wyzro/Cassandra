package com.wyzro.cassandra.core.util

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object Urls {
    private val urlPattern = Regex(
        """(?i)\b(?:https?://|www\.)[^\s<>"']+""",
    )
    private val trailingPunctuation = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}')

    fun extract(text: String): List<String> {
        return urlPattern.findAll(text)
            .map { match -> normalize(match.value.trimEnd(*trailingPunctuation)) }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
    }

    fun first(text: String): String? = extract(text).firstOrNull()

    fun normalize(value: String): String {
        val trimmed = value.trim()
        return when {
            trimmed.startsWith("www.", ignoreCase = true) -> "https://$trimmed"
            else -> trimmed
        }
    }

    fun isSupportedInput(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isBlank()) return false
        if (SearchSource.isSearchInput(trimmed)) return true
        val uri = runCatching { URI(normalize(trimmed)) }.getOrNull() ?: return false
        return uri.scheme.equals("http", true) || uri.scheme.equals("https", true)
    }

    fun host(value: String): String {
        return runCatching { URI(normalize(value)).host.orEmpty().lowercase() }.getOrDefault("")
    }

    fun registrableDomain(value: String): String {
        val host = host(value).removePrefix("www.")
        if (host.isBlank()) return ""
        val parts = host.split('.').filter { it.isNotBlank() }
        if (parts.size <= 2) return host
        val secondLevelSuffixes = setOf("co", "com", "net", "org", "ac", "gov")
        return if (parts[parts.lastIndex - 1] in secondLevelSuffixes && parts.size >= 3) {
            parts.takeLast(3).joinToString(".")
        } else {
            parts.takeLast(2).joinToString(".")
        }
    }

    /**
     * Canonical site identity for defaults such as cookie profiles.
     * Short and embed hosts belong to the same signed-in site as the
     * main host, so a profile saved for youtube.com also applies to
     * youtu.be links and youtube-nocookie.com embeds. Lookalike hosts
     * that merely contain those names never match.
     */
    fun siteKey(value: String): String {
        val lower = value.trim().lowercase()
        when {
            lower.startsWith("ytsearch") -> return "youtube.com"
            lower.startsWith("scsearch") -> return "soundcloud.com"
            lower.startsWith("bilisearch") -> return "bilibili.com"
            lower.startsWith("nicosearch") -> return "nicovideo.jp"
        }
        val host = host(value).removeSuffix(".")
        return when {
            host == "youtu.be" || host.endsWith(".youtu.be") ||
                host == "youtube.com" || host.endsWith(".youtube.com") ||
                host == "youtube-nocookie.com" ||
                host.endsWith(".youtube-nocookie.com") -> "youtube.com"
            else -> registrableDomain(value)
        }
    }

    fun displayHost(value: String): String = host(value).removePrefix("www.")

    /**
     * Cover art is fetched directly by the app, so only a plain HTTPS
     * address without embedded credentials is accepted. The image type
     * is verified from the downloaded bytes, not the file name.
     */
    fun isValidCoverArtUrl(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.length > 2_048) return false
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() &&
            uri.userInfo == null &&
            (uri.port == -1 || uri.port == 443)
    }

    /**
     * Strict web address for values that reach yt-dlp as a bare argv
     * token (observed sources, imported backups): http/https only, no
     * leading dash, whitespace, control characters, or user-info, so
     * the value can never be parsed back as a yt-dlp option.
     */
    fun isSafeWebUrl(value: String): Boolean {
        if (value.isBlank() || value.length > 4_096) return false
        if (value.startsWith("-")) return false
        if (value.any { it.isWhitespace() || it.isISOControl() }) return false
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        return (uri.scheme.equals("http", ignoreCase = true) ||
            uri.scheme.equals("https", ignoreCase = true)) &&
            !uri.host.isNullOrBlank() &&
            uri.userInfo == null &&
            (uri.port == -1 || uri.port in 1..65_535)
    }

    fun decode(value: String): String {
        return runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }.getOrDefault(value)
    }
}
