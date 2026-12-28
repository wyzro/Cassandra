package com.wyzro.cassandra.core.util

import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ConfigValidationTest {
    @Test
    fun defaultsAreValid() {
        assertNull(AppSettings().configError())
    }

    @Test
    fun outOfRangeSettingsAreRejected() {
        val invalid = listOf(
            AppSettings(maxConcurrentDownloads = 0),
            AppSettings(maxConcurrentDownloads = 6),
            AppSettings(maxAutoRetries = -1),
            AppSettings(maxAutoRetries = 11),
            AppSettings(heavyThresholdMb = 0),
            AppSettings(historyLimit = -1),
            AppSettings(logRetentionDays = 366),
            AppSettings(storageBudgetGb = -1),
            AppSettings(retentionDays = 3_651),
            AppSettings(destinationUri = "file:///sdcard/Download"),
            AppSettings(videoDestinationUri = "content://"),
            AppSettings(searchHistory = List(13) { "query $it" }),
            AppSettings(
                defaultOptions = DownloadOptions(concurrentFragments = 99),
            ),
            AppSettings(
                defaultOptions = DownloadOptions(
                    customArguments = "--exec rm",
                ),
            ),
        )
        invalid.forEach { settings ->
            assertNotNull("Expected rejection: $settings", settings.configError())
            assertThrows(IllegalArgumentException::class.java) {
                guardedSettingsUpdate(AppSettings(), settings)
            }
        }
    }

    @Test
    fun validUpdatePassesThrough() {
        val proposed = AppSettings(
            maxConcurrentDownloads = 5,
            destinationUri =
                "content://com.android.externalstorage.documents/" +
                    "tree/primary%3ADownload",
        )
        assertEquals(proposed, guardedSettingsUpdate(AppSettings(), proposed))
    }

    @Test
    fun storedOutOfRangeValueMayBeCarriedOverUnchanged() {
        val stored = AppSettings(maxConcurrentDownloads = 99, safeMode = false)
        // An unrelated edit is not trapped by the stored value.
        val proposed = stored.copy(safeMode = true)
        assertEquals(proposed, guardedSettingsUpdate(stored, proposed))
        // Fixing the value is allowed.
        val fixed = stored.copy(maxConcurrentDownloads = 3)
        assertEquals(fixed, guardedSettingsUpdate(stored, fixed))
        // Changing it to another invalid value is rejected.
        assertThrows(IllegalArgumentException::class.java) {
            guardedSettingsUpdate(
                stored,
                stored.copy(maxConcurrentDownloads = 98),
            )
        }
    }

    @Test
    fun storedInvalidOptionsMayBeCarriedOverUnchanged() {
        val stored = AppSettings(
            defaultOptions = DownloadOptions(retries = 999),
        )
        val proposed = stored.copy(safeMode = true)
        assertEquals(proposed, guardedSettingsUpdate(stored, proposed))
        assertThrows(IllegalArgumentException::class.java) {
            guardedSettingsUpdate(
                stored,
                stored.copy(
                    defaultOptions = DownloadOptions(retries = 998),
                ),
            )
        }
    }

    @Test
    fun encodedSearchHistoryValidatesDecodedQuery() {
        // Persisted form is SOURCE<TAB>query; the separator and
        // prefix are not query text.
        assertNull(
            AppSettings(
                searchHistory = listOf("YOUTUBE\tlofi beats", "SOUNDCLOUD\tx"),
            ).configError(),
        )
        assertNotNull(
            AppSettings(searchHistory = listOf("lofi beats")).configError(),
        )
        assertNotNull(
            AppSettings(searchHistory = listOf("UNKNOWN\tquery")).configError(),
        )
        assertNotNull(
            AppSettings(
                searchHistory = listOf("YOUTUBE\t" + "x".repeat(201)),
            ).configError(),
        )
        assertNotNull(
            AppSettings(searchHistory = listOf("YOUTUBE\tbad\nquery"))
                .configError(),
        )
    }

    @Test
    fun destinationMustBeTreeUriAndPotAndAutomationValidated() {
        assertNotNull(
            AppSettings(
                destinationUri =
                    "content://com.android.externalstorage.documents/" +
                        "document/primary%3ADownload",
            ).configError(),
        )
        assertNotNull(
            AppSettings(destinationUri = "content://settings/system")
                .configError(),
        )
        assertNotNull(
            AppSettings(potProviderEnabled = true).configError(),
        )
        assertNotNull(
            AppSettings(
                potProviderEnabled = true,
                potProviderBaseUrl = "http://example.com:4416",
            ).configError(),
        )
        assertNull(
            AppSettings(
                potProviderEnabled = true,
                potProviderBaseUrl = "http://127.0.0.1:4416",
            ).configError(),
        )
        assertNotNull(
            AppSettings(
                potProviderBaseUrl = "https://user:pass@example.com",
            ).configError(),
        )
        assertNotNull(
            AppSettings(automationEnabled = true, automationToken = "short")
                .configError(),
        )
        assertNull(
            AppSettings(
                automationEnabled = true,
                automationToken = "x".repeat(43),
            ).configError(),
        )
    }

}
