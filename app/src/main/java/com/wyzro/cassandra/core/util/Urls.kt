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
        if (trimmed.startsWith("ytsearch", ignoreCase = true)) return true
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

    fun siteKey(value: String): String = registrableDomain(value)

    fun displayHost(value: String): String = host(value).removePrefix("www.")

    fun decode(value: String): String {
        return runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }.getOrDefault(value)
    }
}
