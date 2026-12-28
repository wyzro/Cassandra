package com.wyzro.cassandra.feature

import com.wyzro.cassandra.feature.options.AdvancedCategory
import com.wyzro.cassandra.feature.settings.SettingsCategory
import com.wyzro.cassandra.feature.settings.SettingsFeaturePage
import com.wyzro.cassandra.feature.settings.settingsSearchEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationTest {
    @Test
    fun advancedFeaturePagesHaveSearchDeepLinks() {
        val linkedPages = settingsSearchEntries
            .filter { it.category == SettingsCategory.ADVANCED }
            .mapNotNull { it.featurePage }
            .toSet()

        assertEquals(SettingsFeaturePage.entries.toSet(), linkedPages)
    }

    @Test
    fun expertOptionGroupsAreDistinctSubmenus() {
        assertEquals(
            AdvancedCategory.entries.size,
            AdvancedCategory.entries.map { it.labelRes }.distinct().size,
        )
        assertTrue(AdvancedCategory.NETWORK in AdvancedCategory.entries)
        assertTrue(AdvancedCategory.SPONSORBLOCK in AdvancedCategory.entries)
        assertTrue(AdvancedCategory.METADATA in AdvancedCategory.entries)
    }
}
