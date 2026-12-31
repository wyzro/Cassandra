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
        val host = host(value).removePrefix("www.").removeSuffix(".")
        if (host.isBlank()) return ""
        val parts = host.split('.').filter { it.isNotBlank() }
        if (parts.size <= 2) return parts.joinToString(".")
        val secondLevelSuffixes = setOf("co", "com", "net", "org", "ac", "gov")
        return if (parts[parts.lastIndex - 1] in secondLevelSuffixes && parts.size >= 3) {
            parts.takeLast(3).joinToString(".")
        } else {
            parts.takeLast(2).joinToString(".")
        }
    }

    /**
     * Hosts that are another name for a site rather than a site of
     * their own: short links, former names, and embed hosts belong to
     * the same signed-in site as the main host. Keys and values are
     * registrable domains, so subdomains of either side share the
     * identity while lookalike hosts that merely contain those names
     * never match. Threads and Instagram stay separate sites.
     */
    private val siteAliases = linkedMapOf(
        "youtu.be" to "youtube.com",
        "youtube-nocookie.com" to "youtube.com",
        "fb.watch" to "facebook.com",
        "twitter.com" to "x.com",
        "b23.tv" to "bilibili.com",
        "nico.ms" to "nicovideo.jp",
        "redd.it" to "reddit.com",
        "dai.ly" to "dailymotion.com",
        "pin.it" to "pinterest.com",
        "threads.net" to "threads.com",
    )

    /**
     * Canonical site identity for defaults such as cookie profiles.
     * A profile saved for the main host also applies to its alias
     * hosts, and a profile saved through an alias is stored under
     * the main host.
     */
    fun siteKey(value: String): String {
        val lower = value.trim().lowercase()
        when {
            lower.startsWith("ytsearch") -> return "youtube.com"
            lower.startsWith("scsearch") -> return "soundcloud.com"
            lower.startsWith("bilisearch") -> return "bilibili.com"
            lower.startsWith("nicosearch") -> return "nicovideo.jp"
        }
        val domain = registrableDomain(value)
        return siteAliases[domain] ?: domain
    }

    /**
     * Alias site keys a profile may still be stored under from before
     * canonicalization, for the site [siteKey] belongs to. Empty for
     * a site without aliases.
     */
    fun legacySiteKeys(siteKey: String): List<String> {
        val canonical = siteKey(hostInput(siteKey))
        if (canonical.isBlank()) return emptyList()
        return siteAliases.filterValues { it == canonical }.keys.toList()
    }

    /**
     * Whether two hosts, domains, or addresses belong to the same
     * canonical site. Bare domains may carry a leading dot, as cookie
     * domains do. Blank or unparseable values never match.
     */
    fun sameSite(first: String, second: String): Boolean {
        val firstKey = siteKey(hostInput(first))
        return firstKey.isNotBlank() && firstKey == siteKey(hostInput(second))
    }

    private fun hostInput(value: String): String {
        val trimmed = value.trim().removePrefix(".")
        return if (trimmed.contains("://")) trimmed else "https://$trimmed"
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
