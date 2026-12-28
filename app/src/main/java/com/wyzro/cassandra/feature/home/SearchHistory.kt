package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.core.model.LoadCaps
import com.wyzro.cassandra.core.util.SearchSource

data class SearchHistoryEntry(
    val source: SearchSource,
    val query: String,
)

/** Persisted as `SOURCE<TAB>query` lines in general settings. */
object SearchHistory {
    const val MAX_ENTRIES = LoadCaps.MAX_SEARCH_HISTORY_ENTRIES

    fun decode(values: List<String>): List<SearchHistoryEntry> = values.mapNotNull { value ->
        val sourceName = value.substringBefore('\t', "")
        val query = LoadCaps.cappedSearchQuery(value.substringAfter('\t', ""))
        val source = SearchSource.entries.firstOrNull { it.name == sourceName }
        if (source == null || query.isBlank()) null else SearchHistoryEntry(source, query)
    }.distinctBy { it.source to it.query.lowercase() }.take(MAX_ENTRIES)

    fun encode(entries: List<SearchHistoryEntry>): List<String> =
        entries.take(MAX_ENTRIES).map { "${it.source.name}\t${it.query.trim()}" }

    fun add(
        values: List<String>,
        source: SearchSource,
        query: String,
    ): List<String> {
        val clean = LoadCaps.cappedSearchQuery(query)
        if (clean.isBlank()) return encode(decode(values))
        val next = listOf(SearchHistoryEntry(source, clean)) +
            decode(values).filterNot {
                it.source == source && it.query.equals(clean, ignoreCase = true)
            }
        return encode(next)
    }

    fun remove(values: List<String>, entry: SearchHistoryEntry): List<String> =
        encode(
            decode(values).filterNot {
                it.source == entry.source && it.query.equals(entry.query, ignoreCase = true)
            },
        )
}
