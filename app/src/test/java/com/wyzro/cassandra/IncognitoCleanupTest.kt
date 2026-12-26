package com.wyzro.cassandra

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.CommandTemplateEntity
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.ObservedSourceEntity
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.security.AesGcmSecretCipher
import com.wyzro.cassandra.core.security.PrivacyMigration
import com.wyzro.cassandra.core.model.SecretProtection
import com.wyzro.cassandra.core.model.SecretProtector
import com.wyzro.cassandra.core.security.SecretVault
import com.wyzro.cassandra.core.data.decryptedArguments
import com.wyzro.cassandra.core.settings.SettingsStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IncognitoCleanupTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private lateinit var database: CassandraDatabase

    private lateinit var secretVault: SecretVault
    private var previousProtector: SecretProtector? = null

    @Before
    fun setUp() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        secretVault = SecretVault(AesGcmSecretCipher { key })
        previousProtector = SecretProtection.protector
        SecretProtection.protector = secretVault
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CassandraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
        SecretProtection.protector = previousProtector
    }

    private fun task(
        id: String,
        status: String,
        incognito: Boolean = true,
        specJson: String = "{}",
        title: String = "Secret title",
        url: String = "https://example.test/watch?v=secret-id",
    ) = DownloadTaskEntity(
        id = id,
        parentId = "playlist-id",
        url = url,
        title = title,
        thumbnailUrl = "https://example.test/thumb.jpg",
        extractor = "example",
        mediaId = "secret-id",
        specJson = specJson,
        specHash = id,
        status = status,
        phase = "QUEUED",
        outputName = "Secret title.mp4",
        incognito = incognito,
        createdAtMillis = 1,
        updatedAtMillis = 1,
    )

    @Test
    fun clearFinishedIncognitoRemovesOnlyTerminalIncognitoTasks() = runBlocking {
        val resumable = listOf(
            "QUEUED",
            "RUNNING",
            "PROBING",
            "PAUSED",
            "SCHEDULED",
            "CANCELING",
            "INTERRUPTED",
        )
        val terminal = listOf("COMPLETED", "CANCELED", "FAILED")
        resumable.forEach { status ->
            database.downloadTasks().insert(task("incognito-$status", status))
        }
        terminal.forEach { status ->
            database.downloadTasks().insert(task("incognito-$status", status))
            database.taskLogs().insert(
                TaskLogEntity(
                    taskId = "incognito-$status",
                    level = "info",
                    message = "legacy log",
                    createdAtMillis = 1,
                ),
            )
        }
        database.taskLogs().insert(
            TaskLogEntity(
                taskId = "incognito-PAUSED",
                level = "info",
                message = "kept log",
                createdAtMillis = 1,
            ),
        )
        database.downloadTasks().insert(
            task("normal-completed", "COMPLETED", incognito = false),
        )

        database.downloadTasks().clearFinishedIncognito()

        val remaining = database.downloadTasks().getAll().map { it.id }.toSet()
        resumable.forEach { status ->
            assertTrue("$status must survive cleanup", "incognito-$status" in remaining)
        }
        terminal.forEach { status ->
            assertFalse("$status must be removed", "incognito-$status" in remaining)
            assertTrue(
                database.taskLogs().getForTask("incognito-$status").isEmpty(),
            )
        }
        assertTrue("normal-completed" in remaining)
        assertEquals(1, database.taskLogs().getForTask("incognito-PAUSED").size)
    }

    @Test
    fun privacyMigrationEncryptsLegacySecretsAndScrubsIncognitoRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val legacySpec = """
            {
              "url": "https://example.test/watch?v=secret-id",
              "title": "Secret title",
              "thumbnailUrl": "https://example.test/thumb.jpg",
              "extractor": "example",
              "mediaId": "secret-id",
              "uploader": "Secret uploader",
              "playlistId": "playlist-id",
              "playlistTitle": "Secret playlist",
              "options": {
                "proxy": "socks5://proxy-user:proxy-pass@proxy.example.test:1080",
                "poToken": "po-token-secret-value"
              },
              "incognito": true
            }
        """.trimIndent()
        database.downloadTasks().insert(
            task("paused-incognito", "PAUSED", specJson = legacySpec),
        )
        database.downloadTasks().insert(
            task("failed-incognito", "FAILED", specJson = legacySpec),
        )
        database.commandTemplates().insert(
            CommandTemplateEntity(
                id = "template",
                name = "Template",
                arguments = "--password command-secret",
                optionsJson = """{"httpHeaders":"Authorization: Bearer header-secret"}""",
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )
        database.observedSources().insert(
            ObservedSourceEntity(
                id = "source",
                label = "Source",
                url = "https://example.test/channel",
                optionsJson = """{"customArguments":"--password observed-secret"}""",
                createdAtMillis = 1,
                updatedAtMillis = 1,
            ),
        )

        PrivacyMigration(database, SettingsStore(context, json), json, secretVault).run()

        val paused = database.downloadTasks().getById("paused-incognito")!!
        assertEquals("https://example.test/watch?v=secret-id", paused.url)
        assertEquals("", paused.title)
        assertEquals("", paused.thumbnailUrl)
        assertEquals("", paused.extractor)
        assertEquals("", paused.mediaId)
        assertEquals(null, paused.parentId)
        assertFalse(paused.specJson.contains("proxy-pass"))
        assertFalse(paused.specJson.contains("po-token-secret-value"))
        assertFalse(paused.specJson.contains("Secret title"))
        val pausedSpec = json.decodeFromString<DownloadSpec>(paused.specJson)
        assertEquals(paused.url, pausedSpec.url)
        assertEquals("", pausedSpec.title)
        assertTrue(pausedSpec.options.proxy.contains("proxy-pass"))
        assertEquals("po-token-secret-value", pausedSpec.options.poToken)

        val failed = database.downloadTasks().getById("failed-incognito")!!
        assertEquals("", failed.url)
        assertEquals("", failed.title)
        assertEquals("", failed.outputName)
        assertEquals("", json.decodeFromString<DownloadSpec>(failed.specJson).url)

        val template = database.commandTemplates().getById("template")!!
        assertFalse(template.arguments.contains("command-secret"))
        assertEquals("--password command-secret", template.decryptedArguments(secretVault))
        assertFalse(template.optionsJson.contains("header-secret"))
        assertEquals(
            "Authorization: Bearer header-secret",
            json.decodeFromString<DownloadOptions>(template.optionsJson).httpHeaders,
        )

        val source = database.observedSources().getById("source")!!
        assertFalse(source.optionsJson.contains("observed-secret"))
        assertEquals(
            "--password observed-secret",
            json.decodeFromString<DownloadOptions>(source.optionsJson).customArguments,
        )

        // A second pass is a no-op for already migrated rows.
        PrivacyMigration(database, SettingsStore(context, json), json, secretVault).run()
        assertEquals(
            paused.specJson,
            database.downloadTasks().getById("paused-incognito")!!.specJson,
        )
        assertEquals(
            template.arguments,
            database.commandTemplates().getById("template")!!.arguments,
        )
    }

    @Test
    fun encodedSpecNeverContainsSecretPlaintext() {
        val spec = DownloadSpec(
            url = "https://example.test/watch?v=1",
            options = DownloadOptions(proxy = "socks5://u:proxy-pass@host:1080"),
            incognito = true,
        )
        val encoded = json.encodeToString(spec)
        assertFalse(encoded.contains("proxy-pass"))
        assertEquals(spec, json.decodeFromString<DownloadSpec>(encoded))
    }

}
