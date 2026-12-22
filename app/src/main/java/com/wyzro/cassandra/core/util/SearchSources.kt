package com.wyzro.cassandra.core.util

enum class SearchSource(
    val label: String,
    val prefix: String,
) {
    YOUTUBE("YouTube", "ytsearch"),
    SOUNDCLOUD("SoundCloud", "scsearch"),
    BILIBILI("Bilibili", "bilisearch"),
    NICONICO("NicoNico", "nicosearch"),
    ;

    fun query(text: String, limit: Int = 20): String {
        val clean = text.trim()
        return if (limit > 0) "$prefix$limit:$clean" else "$prefix:$clean"
    }

    companion object {
        val prefixes: List<String> = entries.map { it.prefix }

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
