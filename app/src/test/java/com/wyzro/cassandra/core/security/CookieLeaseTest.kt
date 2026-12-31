package com.wyzro.cassandra.core.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.core.data.cassandraInMemoryDatabase
import com.wyzro.cassandra.core.model.CookieRecord
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
@Config(sdk = [34])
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
    fun deleteKeepsLeasedFileUntilRelease() = runTest {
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
    fun oversizedReadBackKeepsStoredCookiesAndDeletesFile() = runTest {
        val database = cassandraInMemoryDatabase(context)
        val vault = CookieVault(context, database.cookieProfiles(), json) { testKey }
        val profile = vault.save(value = "stored-value")
        val file = vault.materialize(profile.id, "job-1")
        // A valid rotated cookie followed by padding past the cap:
        // the read must stop at the cap, keep the stored payload,
        // and still delete the plaintext file.
        file.writeText(
            "# Netscape HTTP Cookie File\n" +
                ".example.com\tTRUE\t/\tTRUE\t1900000000\tSID\trotated-value\n" +
                "x".repeat(NetscapeCookies.MAX_TEXT_CHARS),
        )

        vault.readBackAndDelete(profile.id, file)

        assertFalse(file.exists())
        assertTrue(vault.exportText(profile.id).contains("stored-value"))
        assertFalse(vault.exportText(profile.id).contains("rotated-value"))
        database.close()
    }

    @Test
    fun staleLeaseDoesNotOverwriteRecreatedProfile() = runTest {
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
    fun clearKeepsLeasedFileAndSaveAfterClearSurvives() = runTest {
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
    fun sweepDeletesOnlyUnleasedFiles() = runTest {
        val database = cassandraInMemoryDatabase(context)
        val vault = CookieVault(context, database.cookieProfiles(), json) { testKey }
        val profile = vault.save(value = "secret-value")
        val file = vault.materialize(profile.id, "job-1")
        val stale = File(file.parentFile, "stale-job-v1.txt")
            .apply {
                writeText("stale")
                // Left behind by a previous process, before this
                // vault instance started.
                setLastModified(System.currentTimeMillis() - 120_000)
            }

        assertEquals(1, vault.sweepStaleMaterializedFiles())
        assertTrue(file.exists())
        assertFalse(stale.exists())

        // An explicit clear removes fresh unleased leftovers too,
        // but never a file leased to a running job.
        val fresh = File(file.parentFile, "fresh-job-v1.txt")
            .apply { writeText("fresh") }
        assertTrue(vault.clearUnleasedMaterializedFiles() >= 1)
        assertTrue(file.exists())
        assertFalse(fresh.exists())

        vault.readBackAndDelete(profile.id, file)
        assertFalse(file.exists())
        database.close()
    }

    @Test
    fun sharedMaterializedFileNeedsEveryRelease() = runTest {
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

    private fun vault(
        database: com.wyzro.cassandra.core.data.CassandraDatabase,
    ) = CookieVault(context, database.cookieProfiles(), json) { testKey }

    @Test
    fun cookieVaultEncryptsResolvesAndReadsBackByVersion() = runTest {
        val database = cassandraInMemoryDatabase(context)
        val vault = vault(database)
        val record = CookieRecord(
            domain = ".youtube.com",
            name = "SID",
            value = "secret-value",
            expiresAtSeconds = 1_900_000_000,
        )
        val first = vault.saveProfile(
            existingId = null,
            label = "YouTube",
            siteKey = "youtube.com",
            records = listOf(record),
            captureMode = "snapshot",
            isDefaultForSite = true,
        )
        val stored = database.cookieProfiles().getById(first.id)!!
        assertFalse(stored.encryptedPayloadBase64.contains("secret-value"))
        assertEquals(first.id, vault.resolveProfileId(null, "https://www.youtube.com/watch?v=x"))
        assertEquals(first.id, vault.resolveProfileId(null, "https://youtu.be/cmGMlzXlbUQ"))
        assertEquals(first.id, vault.resolveProfileId(null, "https://music.youtube.com/watch?v=x"))
        assertEquals(
            first.id,
            vault.resolveProfileId(null, "https://www.youtube-nocookie.com/embed/x"),
        )
        assertNull(
            vault.resolveProfileId(null, "https://youtu.be.example.test/x"),
        )
        assertEquals(first.id, vault.resolveProfileId(first.id, "https://example.com/"))
        assertNull(vault.resolveProfileId("missing", "https://www.youtube.com/"))
        assertNull(vault.resolveProfileId(null, "https://example.com/"))

        // Materialized file carries the payload version and the cookie.
        val file = vault.materialize(first.id, "job-1")
        assertTrue(file.name.endsWith("-v1.txt"))
        assertTrue(file.readText().contains("secret-value"))

        // A newer save wins over a stale read-back; the file is removed.
        vault.saveProfile(
            existingId = first.id,
            label = "YouTube",
            siteKey = "youtube.com",
            records = listOf(record.copy(value = "rotated-value")),
            captureMode = "snapshot",
            isDefaultForSite = true,
        )
        file.writeText(
            "# Netscape HTTP Cookie File\n" +
                ".youtube.com\tTRUE\t/\tTRUE\t1900000000\tSID\tstale-value\n",
        )
        vault.readBackAndDelete(first.id, file)
        assertFalse(file.exists())
        assertTrue(vault.exportText(first.id).contains("rotated-value"))

        // Read-back at the current version adopts rotated cookies.
        val current = vault.materialize(first.id, "job-2")
        current.writeText(
            "# Netscape HTTP Cookie File\n" +
                ".youtube.com\tTRUE\t/\tTRUE\t1900000000\tSID\tfresh-value\n",
        )
        vault.readBackAndDelete(first.id, current)
        assertFalse(current.exists())
        assertTrue(vault.exportText(first.id).contains("fresh-value"))

        // A second default replaces the first for the same site.
        val second = vault.saveProfile(
            existingId = null,
            label = "YouTube 2",
            siteKey = "youtube.com",
            records = listOf(record),
            captureMode = "persistent",
            isDefaultForSite = true,
        )
        assertEquals(second.id, vault.resolveProfileId(null, "https://youtube.com/"))
        assertFalse(database.cookieProfiles().getById(first.id)!!.isDefaultForSite)

        // Delete removes the profile; a materialized file still in use
        // stays until its job releases it.
        val orphan = vault.materialize(second.id, "job-3")
        vault.delete(second.id)
        assertNull(database.cookieProfiles().getById(second.id))
        assertTrue(orphan.exists())
        vault.readBackAndDelete(second.id, orphan)
        assertFalse(orphan.exists())
        database.close()
    }

    @Test
    fun legacyAliasDefaultResolvesAndReadBackKeepsStatus() = runTest {
        val database = cassandraInMemoryDatabase(context)
        val vault = vault(database)
        val profile = vault.saveProfile(
            existingId = null,
            label = "YouTube",
            siteKey = "youtu.be",
            records = listOf(
                CookieRecord(
                    domain = ".youtube.com",
                    name = "SID",
                    value = "secret-value",
                    expiresAtSeconds = 1_900_000_000,
                ),
            ),
            captureMode = "snapshot",
            isDefaultForSite = true,
        )
        // Saved through the alias, stored canonically.
        assertEquals(
            "youtube.com",
            database.cookieProfiles().getById(profile.id)!!.siteKey,
        )
        assertEquals(
            profile.id,
            vault.resolveProfileId(null, "https://youtu.be/cmGMlzXlbUQ"),
        )
        // A profile row written before canonicalization still resolves.
        val legacy = database.cookieProfiles().getById(profile.id)!!
            .copy(id = "legacy-profile", siteKey = "youtu.be")
        database.cookieProfiles().insert(legacy)
        database.cookieProfiles().setDefaultFlag(profile.id, false, 1)
        assertEquals(
            "legacy-profile",
            vault.resolveProfileId(null, "https://www.youtube.com/watch?v=x"),
        )
        // Read-back must not resurrect a needs-login status to valid.
        vault.markStatus(profile.id, "needs-login")
        val file = vault.materialize(profile.id, "job-status")
        vault.readBackAndDelete(profile.id, file)
        assertEquals(
            "needs-login",
            database.cookieProfiles().getById(profile.id)!!.status,
        )
        database.close()
    }

    @Test
    fun legacyAliasDefaultsResolveAndClearForEverySite() = runTest {
        val database = cassandraInMemoryDatabase(context)
        val vault = vault(database)
        val dao = database.cookieProfiles()
        val aliases = listOf(
            "fb.watch" to "facebook.com",
            "twitter.com" to "x.com",
            "b23.tv" to "bilibili.com",
            "nico.ms" to "nicovideo.jp",
            "redd.it" to "reddit.com",
            "dai.ly" to "dailymotion.com",
            "pin.it" to "pinterest.com",
            "threads.net" to "threads.com",
        )
        for ((alias, canonical) in aliases) {
            val records = listOf(
                CookieRecord(
                    domain = ".$canonical",
                    name = "SID",
                    value = "secret-value",
                    expiresAtSeconds = 1_900_000_000,
                ),
            )
            // Saved through the alias, stored under the canonical key.
            val profile = vault.saveProfile(
                existingId = null,
                label = canonical,
                siteKey = alias,
                records = records,
                captureMode = "snapshot",
                isDefaultForSite = true,
            )
            assertEquals(canonical, dao.getById(profile.id)!!.siteKey)
            assertEquals(
                profile.id,
                vault.resolveProfileId(null, "https://$alias/item"),
            )
            assertEquals(
                profile.id,
                vault.resolveProfileId(null, "https://www.$canonical/item"),
            )

            // A default row stored under the alias key before
            // canonicalization still resolves for both names.
            val legacy = dao.getById(profile.id)!!
                .copy(id = "legacy-$alias", siteKey = alias)
            dao.insert(legacy)
            dao.setDefaultFlag(profile.id, false, 1)
            assertEquals(
                legacy.id,
                vault.resolveProfileId(null, "https://www.$canonical/item"),
            )
            assertEquals(
                legacy.id,
                vault.resolveProfileId(null, "https://$alias/item"),
            )

            // Setting the canonical default clears the alias default.
            vault.setDefault(profile.id, true)
            assertFalse(dao.getById(legacy.id)!!.isDefaultForSite)
            assertEquals(
                profile.id,
                vault.resolveProfileId(null, "https://$alias/item"),
            )

            // Saving a new canonical default clears it too, even when
            // the alias row was made default again meanwhile.
            dao.insert(legacy.copy(isDefaultForSite = true))
            val replacement = vault.saveProfile(
                existingId = null,
                label = "$canonical replacement",
                siteKey = canonical,
                records = records,
                captureMode = "snapshot",
                isDefaultForSite = true,
            )
            assertFalse(dao.getById(legacy.id)!!.isDefaultForSite)
            assertFalse(dao.getById(profile.id)!!.isDefaultForSite)
            assertEquals(
                replacement.id,
                vault.resolveProfileId(null, "https://$alias/item"),
            )
        }
        // Threads never resolves through an Instagram default.
        assertNull(
            vault.resolveProfileId(null, "https://www.instagram.com/reel/abc"),
        )
        database.close()
    }

    @Test
    fun cookieVaultTamperedPayloadFailsClosed() = runTest {
        val database = cassandraInMemoryDatabase(context)
        val vault = vault(database)
        val profile = vault.saveProfile(
            existingId = null,
            label = "Example",
            siteKey = "example.com",
            records = listOf(CookieRecord(domain = "example.com", name = "a", value = "b")),
            captureMode = "snapshot",
            isDefaultForSite = false,
        )
        val entity = database.cookieProfiles().getById(profile.id)!!
        database.cookieProfiles().saveAsDefault(
            entity.copy(encryptedPayloadBase64 = entity.encryptedPayloadBase64.dropLast(4) + "AAAA"),
        )
        try {
            vault.exportText(profile.id)
            fail("tampered payload must not decrypt")
        } catch (expected: Exception) {
            // AES-GCM authentication failure surfaces instead of plaintext.
        }
        database.close()
    }
}
