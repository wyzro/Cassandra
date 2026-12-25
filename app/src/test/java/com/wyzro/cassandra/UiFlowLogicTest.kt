package com.wyzro.cassandra

import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.domain.CassandraBackup
import com.wyzro.cassandra.core.domain.redactedForExport
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.feature.downloads.DownloadSort
import com.wyzro.cassandra.feature.downloads.DownloadStatusFilter
import com.wyzro.cassandra.feature.downloads.DownloadTypeFilter
import com.wyzro.cassandra.feature.downloads.DownloadsFilter
import com.wyzro.cassandra.feature.downloads.DownloadsFilterState
import com.wyzro.cassandra.feature.home.SearchHistory
import com.wyzro.cassandra.ui.BackgroundActivity
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiFlowLogicTest {
    private fun task(
        id: String,
        title: String,
        status: TaskStatus,
        extractor: String,
        mime: String,
        size: Long,
        updated: Long,
    ) = TaskSummary(
        id = id,
        url = "https://example.com/$id",
        title = title,
        extractor = extractor,
        status = status,
        phase = DownloadPhase.COMPLETED,
        outputName = "$title.${mime.substringAfter('/')}",
        outputMimeType = mime,
        outputSizeBytes = size,
        createdAtMillis = updated - 1_000,
        updatedAtMillis = updated,
    )

    @Test
    fun downloadsFilterCombinesStatusTypeSourceQueryAndSort() {
        val tasks = listOf(
            task("a", "Summer Music", TaskStatus.COMPLETED, "youtube", "audio/mpeg", 9, 300),
            task("b", "Summer Video", TaskStatus.COMPLETED, "youtube", "video/mp4", 20, 400),
            task("c", "Summer Live", TaskStatus.RUNNING, "soundcloud", "audio/mpeg", 30, 500),
            task("d", "Winter Music", TaskStatus.COMPLETED, "youtube", "audio/mpeg", 40, 200),
        )
        val result = DownloadsFilter.apply(
            tasks,
            query = "summer",
            filter = DownloadsFilterState(
                status = DownloadStatusFilter.COMPLETED,
                type = DownloadTypeFilter.AUDIO,
                source = "youtube",
                sort = DownloadSort.SIZE,
            ),
        )
        assertEquals(listOf("a"), result.map { it.id })
        assertEquals(listOf("soundcloud", "youtube"), DownloadsFilter.sources(tasks))
    }

    @Test
    fun downloadsSortsByNameAndOldest() {
        val tasks = listOf(
            task("b", "Beta", TaskStatus.COMPLETED, "youtube", "audio/mpeg", 1, 200),
            task("a", "Alpha", TaskStatus.COMPLETED, "youtube", "audio/mpeg", 1, 300),
        )
        assertEquals(
            listOf("a", "b"),
            DownloadsFilter.apply(
                tasks,
                "",
                DownloadsFilterState(sort = DownloadSort.NAME),
            ).map { it.id },
        )
        assertEquals(
            listOf("b", "a"),
            DownloadsFilter.apply(
                tasks,
                "",
                DownloadsFilterState(sort = DownloadSort.OLDEST),
            ).map { it.id },
        )
    }

    @Test
    fun searchHistoryDedupesCapsAndRemoves() {
        var values = emptyList<String>()
        repeat(15) { index ->
            values = SearchHistory.add(values, SearchSource.YOUTUBE, "query $index")
        }
        values = SearchHistory.add(values, SearchSource.YOUTUBE, "Query 14")
        val decoded = SearchHistory.decode(values)
        assertEquals(SearchHistory.MAX_ENTRIES, decoded.size)
        assertEquals("Query 14", decoded.first().query)
        assertEquals(1, decoded.count { it.query.equals("query 14", true) })
        val removed = SearchHistory.remove(values, decoded.first())
        assertTrue(SearchHistory.decode(removed).none {
            it.query.equals("query 14", true)
        })
    }

    @Test
    fun searchHistorySurvivesSettingsRoundTripAndOldJson() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val settings = AppSettings(
            searchHistory = listOf("YOUTUBE\tsummer music"),
        )
        val encoded = json.encodeToString(AppSettings.serializer(), settings)
        val decoded = json.decodeFromString(AppSettings.serializer(), encoded)
        assertEquals(settings.searchHistory, decoded.searchHistory)
        val old = json.decodeFromString(
            AppSettings.serializer(),
            """{"lastSearchSource":"SOUNDCLOUD"}""",
        )
        assertEquals("SOUNDCLOUD", old.lastSearchSource)
        assertTrue(old.searchHistory.isEmpty())
    }

    @Test
    fun backupExportExcludesSearchHistoryAndOldBackupsDecode() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val backup = CassandraBackup(
            exportedAtMillis = 1,
            settings = AppSettings(
                searchHistory = listOf("YOUTUBE\tprivate query"),
            ),
        )
        val exported = json.encodeToString(
            CassandraBackup.serializer(),
            backup.redactedForExport(json),
        )
        assertFalse(exported.contains("private query"))
        assertTrue(
            json.decodeFromString(CassandraBackup.serializer(), exported)
                .settings.searchHistory.isEmpty(),
        )
        val withHistory = json.decodeFromString(
            CassandraBackup.serializer(),
            """{"exportedAtMillis":1,"settings":{"searchHistory":["YOUTUBE\told query"]}}""",
        )
        assertEquals(1, withHistory.settings.searchHistory.size)
        val withoutHistory = json.decodeFromString(
            CassandraBackup.serializer(),
            """{"exportedAtMillis":1,"settings":{}}""",
        )
        assertTrue(withoutHistory.settings.searchHistory.isEmpty())
    }

    @Test
    fun backgroundPromptOnlyWhenRestrictedAndNotDismissed() {
        assertTrue(BackgroundActivity.shouldPrompt(false, false))
        assertFalse(BackgroundActivity.shouldPrompt(true, false))
        assertFalse(BackgroundActivity.shouldPrompt(false, true))
        assertFalse(BackgroundActivity.shouldPrompt(true, true))
    }
}
