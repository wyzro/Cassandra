package com.wyzro.cassandra.feature.options

import com.wyzro.cassandra.core.model.DownloadOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigDefaultsTest {
    @Test
    fun resetsOnlySelectedFieldsToInheritedDefaults() {
        val defaults = DownloadOptions(socketTimeoutSeconds = 45, retries = 3)
        val current = DownloadOptions(
            socketTimeoutSeconds = 90,
            retries = 8,
            concurrentFragments = 2,
        )
        val network = configFieldsFor(AdvancedCategory.NETWORK)

        assertEquals(3, modifiedFieldCount(network, defaults, current))

        val reset = resetFields(network, defaults, current)
        assertEquals(45, reset.socketTimeoutSeconds)
        assertEquals(3, reset.retries)
        assertEquals(4, reset.concurrentFragments)
        assertEquals(0, modifiedFieldCount(network, defaults, reset))
    }

    @Test
    fun secretFieldsAreMarkedForHiddenDefaultDisplay() {
        val secretFields = advancedFields.filter { it.secret }

        val options = DownloadOptions(
            sponsorBlockApi = "secret",
            proxy = "secret",
            poToken = "secret",
            httpHeaders = "secret",
        )
        assertTrue(secretFields.isNotEmpty())
        assertTrue(secretFields.all { it.summary(options) == "••••" })
    }

    @Test
    fun refererUserAgentSourceAndMatchFiltersAreSecret() {
        val options = DownloadOptions(
            referer = "https://example.com/secret",
            userAgent = "custom-agent",
            sourceAddress = "192.0.2.1",
            matchFilters = "title~secret",
        )
        val secretLabels = advancedFields.filter { it.secret }
            .map { it.flag }
        assertTrue("--referer" in secretLabels)
        assertTrue("--user-agent" in secretLabels)
        assertTrue("--source-address" in secretLabels)
        assertTrue("--match-filters" in secretLabels)
        assertTrue(
            advancedFields.filter { it.secret }
                .all { it.summary(options) == "••••" },
        )
    }

    @Test
    fun configGroupsPartitionEveryAdvancedFieldExactlyOnce() {
        for (category in AdvancedCategory.entries) {
            val grouped = advancedConfigGroups(category)
                .flatMap { advancedGroupFields(category, it) }
            assertEquals(
                configFieldsFor(category).toSet(),
                grouped.toSet(),
            )
            assertEquals(grouped.size, grouped.toSet().size)
        }
    }

    @Test
    fun fullValidationCarriesBaselineErrorOnly() {
        val baseline = DownloadOptions(retries = 999)
        // Unrelated edit: stored error carried over.
        assertEquals(
            null,
            validateFullOptions(
                baseline.copy(socketTimeoutSeconds = 45),
                baseline,
            ),
        )
        // New invalid value in another group is caught even though
        // the visible group is fine.
        assertTrue(
            validateFullOptions(
                DownloadOptions(concurrentFragments = 99),
                DownloadOptions(),
            ) != null,
        )
    }

}
