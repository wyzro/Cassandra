package com.wyzro.cassandra

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.core.data.cassandraInMemoryDatabase
import com.wyzro.cassandra.core.security.CookieLeaseRegistry
import com.wyzro.cassandra.core.security.CookieLeaseRelease
import com.wyzro.cassandra.core.security.CookieRecord
import com.wyzro.cassandra.core.security.CookieVault
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class CookieLeaseRegistryTest {

    @Test
    fun leasedFileIsNotDeletableUntilLastRelease() {
        val registry = CookieLeaseRegistry()
        registry.acquire("profile-job-v1.txt", "profile")
        registry.acquire("profile-job-v1.txt", "profile")

        assertEquals(
            listOf("other-job-v1.txt"),
            registry.deletable(listOf("profile-job-v1.txt", "other-job-v1.txt")),
        )
        assertEquals(
            CookieLeaseRelease.STILL_LEASED,
            registry.release("profile-job-v1.txt"),
        )
        assertTrue(registry.deletable(listOf("profile-job-v1.txt")).isEmpty())
        assertEquals(
            CookieLeaseRelease.LAST_CURRENT,
            registry.release("profile-job-v1.txt"),
        )
        assertEquals(
            listOf("profile-job-v1.txt"),
            registry.deletable(listOf("profile-job-v1.txt")),
        )
        assertEquals(
            CookieLeaseRelease.UNLEASED,
            registry.release("profile-job-v1.txt"),
        )
    }

    @Test
    fun deletedProfileLeaseIsStaleEvenAfterRecreate() {
        val registry = CookieLeaseRegistry()
        registry.acquire("profile-job-v1.txt", "profile")
        registry.invalidate("profile")

        // The leased file survives the delete; only its release is stale.
        assertTrue(registry.deletable(listOf("profile-job-v1.txt")).isEmpty())
        registry.revive("profile")
        assertEquals(
            CookieLeaseRelease.LAST_STALE,
            registry.release("profile-job-v1.txt"),
        )

        // A lease taken by the recreated profile is current again.
        registry.acquire("profile-job2-v1.txt", "profile")
        assertEquals(
            CookieLeaseRelease.LAST_CURRENT,
            registry.release("profile-job2-v1.txt"),
        )
    }

    @Test
    fun clearInvalidatesLeasedProfilesOutsideSnapshot() {
        val registry = CookieLeaseRegistry()
        registry.acquire("gone-job-v1.txt", "gone")
        registry.acquire("kept-job-v1.txt", "kept")
        registry.invalidateAll(listOf("kept", "unleased"))

        assertEquals(
            CookieLeaseRelease.LAST_STALE,
            registry.release("gone-job-v1.txt"),
        )
        assertEquals(
            CookieLeaseRelease.LAST_STALE,
            registry.release("kept-job-v1.txt"),
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CookieLeaseTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val testKey: SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun record(value: String) = CookieRecord(
        domain = ".example.com",
        name = "SID",
        value = value,
        expiresAtSeconds = 1_900_000_000,
    )

    private suspend fun CookieVault.save(
        existingId: String? = null,
        value: String,
    ) = saveProfile(
        existingId = existingId,
        label = "Example",
        siteKey = "example.com",
        records = listOf(record(value)),
        captureMode = "snapshot",
        isDefaultForSite = false,
    )

    @Test
    fun deleteKeepsLeasedFileUntilRelease() = runBlocking {
        val database = cassandraInMemoryDatabase(context)
        val vault = CookieVault(context, database.cookieProfiles(), json) { testKey }
        val profile = vault.save(value = "secret-value")
        val file = vault.materialize(profile.id, "job-1")

        vault.delete(profile.id)
        assertNull(database.cookieProfiles().getById(profile.id))
        assertTrue(file.exists())

        vault.readBackAndDelete(profile.id, file)
        assertFalse(file.exists())
        assertNull(database.cookieProfiles().getById(profile.id))
        database.close()
    }

    @Test
    fun staleLeaseDoesNotOverwriteRecreatedProfile() = runBlocking {
        val database = cassandraInMemoryDatabase(context)
        val vault = CookieVault(context, database.cookieProfiles(), json) { testKey }
        val profile = vault.save(value = "original-value")
        val file = vault.materialize(profile.id, "job-1")

        vault.delete(profile.id)
        vault.save(existingId = profile.id, value = "recreated-value")
        file.writeText(
            "# Netscape HTTP Cookie File\n" +
                ".example.com\tTRUE\t/\tTRUE\t1900000000\tSID\trotated-value\n",
        )
        vault.readBackAndDelete(profile.id, file)

        assertFalse(file.exists())
        assertTrue(vault.exportText(profile.id).contains("recreated-value"))
        assertFalse(vault.exportText(profile.id).contains("rotated-value"))
        database.close()
    }

    @Test
    fun clearKeepsLeasedFileAndSaveAfterClearSurvives() = runBlocking {
        val database = cassandraInMemoryDatabase(context)
        val vault = CookieVault(context, database.cookieProfiles(), json) { testKey }
        val profile = vault.save(value = "secret-value")
        val file = vault.materialize(profile.id, "job-1")
        val stale = File(file.parentFile, "stale-job-v1.txt")
            .apply { writeText("stale") }

        vault.clearAll()
        assertNull(database.cookieProfiles().getById(profile.id))
        assertTrue(file.exists())
        assertFalse(stale.exists())

        val recreated = vault.save(value = "after-clear-value")
        assertNotNull(database.cookieProfiles().getById(recreated.id))

        vault.readBackAndDelete(profile.id, file)
        assertFalse(file.exists())
        database.close()
    }

    @Test
    fun sweepDeletesOnlyUnleasedFiles() = runBlocking {
        val database = cassandraInMemoryDatabase(context)
        val vault = CookieVault(context, database.cookieProfiles(), json) { testKey }
        val profile = vault.save(value = "secret-value")
        val file = vault.materialize(profile.id, "job-1")
        val stale = File(file.parentFile, "stale-job-v1.txt")
            .apply { writeText("stale") }

        assertEquals(1, vault.sweepStaleMaterializedFiles())
        assertTrue(file.exists())
        assertFalse(stale.exists())

        vault.readBackAndDelete(profile.id, file)
        assertFalse(file.exists())
        database.close()
    }

    @Test
    fun sharedMaterializedFileNeedsEveryRelease() = runBlocking {
        val database = cassandraInMemoryDatabase(context)
        val vault = CookieVault(context, database.cookieProfiles(), json) { testKey }
        val profile = vault.save(value = "secret-value")
        val first = vault.materialize(profile.id, "job-1")
        val second = vault.materialize(profile.id, "job-1")
        assertEquals(first, second)

        vault.readBackAndDelete(profile.id, first)
        assertTrue(second.exists())
        vault.readBackAndDelete(profile.id, second)
        assertFalse(second.exists())
        database.close()
    }
}
