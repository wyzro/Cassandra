package com.wyzro.cassandra.core.util

import java.net.URLEncoder

enum class SearchSource(
    val label: String,
    val prefix: String,
) {
    YOUTUBE("YouTube", "ytsearch"),
    // yt-dlp has no YouTube Music search prefix; its
    // youtube:music:search_url extractor handles this URL.
    YOUTUBE_MUSIC("YouTube Music", ""),
    SOUNDCLOUD("SoundCloud", "scsearch"),
    BILIBILI("Bilibili", "bilisearch"),
    NICONICO("NicoNico", "nicosearch"),
    ;

    fun query(text: String, limit: Int = 20): String {
        val clean = text.trim()
        if (this == YOUTUBE_MUSIC) {
            return "https://music.youtube.com/search?q=" +
                URLEncoder.encode(clean, "UTF-8")
        }
        return if (limit > 0) "$prefix$limit:$clean" else "$prefix:$clean"
    }

    companion object {
        val prefixes: List<String> = entries.map { it.prefix }.filter { it.isNotBlank() }

        fun isSearchInput(value: String): Boolean {
            val trimmed = value.trim()
            return prefixes.any { prefix ->
                trimmed.startsWith(prefix, ignoreCase = true) &&
                    trimmed.drop(prefix.length).takeWhile { it.isDigit() }
                        .let { digits -> trimmed.drop(prefix.length + digits.length).startsWith(":") }
            }
        }
    }
}
