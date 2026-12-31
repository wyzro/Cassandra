package com.wyzro.cassandra.core.security

import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.toSummary
import com.wyzro.cassandra.core.domain.BackupObservedSource
import com.wyzro.cassandra.core.domain.BackupTemplate
import com.wyzro.cassandra.core.domain.CassandraBackup
import com.wyzro.cassandra.core.domain.containsSecrets
import com.wyzro.cassandra.core.domain.redactedForExport
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.hasSecrets
import com.wyzro.cassandra.core.model.scrubbedForIncognito
import com.wyzro.cassandra.core.model.withoutSecrets
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.fakes.testJson
import com.wyzro.cassandra.fakes.testSecretVault
import com.wyzro.cassandra.feature.cookies.CookieCapture
import com.wyzro.cassandra.notification.NotificationHelper
import java.io.File
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PrivacyTest {
    private val secretVault = testSecretVault()
    private val json = testJson(secretVault)

    private val secretOptions = DownloadOptions(
        sponsorBlockApi = "https://sponsor.example.test/api?key=sponsor-secret",
        proxy = "socks5://proxy-user:proxy-pass@proxy.example.test:1080",
        customArguments = "--add-header 'Authorization: Bearer custom-secret'",
        customCommand = "-f best --password command-secret {url}",
        extractorArguments = "youtube:visitor_data=visitor-secret",
        poToken = "po-token-secret-value",
        referer = "https://referer.example.test/watch?token=referer-secret",
        httpHeaders = "Authorization: Bearer header-secret",
        sourceAddress = "192.0.2.44",
    )

    private val secretValues = listOf(
        "sponsor-secret",
        "proxy-pass",
        "custom-secret",
        "command-secret",
        "visitor-secret",
        "po-token-secret-value",
        "referer-secret",
        "header-secret",
        "192.0.2.44",
    )

    @Test
    fun secretOptionsEncryptAtRestAndDecryptInMemory() {
        val encoded = json.encodeToString(secretOptions)
        secretValues.forEach { secret ->
            assertFalse("plaintext leaked for $secret", encoded.contains(secret))
        }
        assertTrue(encoded.contains(SecretVault.PREFIX))
        assertEquals(secretOptions, json.decodeFromString<DownloadOptions>(encoded))

        val spec = DownloadSpec(
            url = "https://example.test/watch?v=1",
            title = "Title",
            options = secretOptions,
        )
        val encodedSpec = json.encodeToString(spec)
        secretValues.forEach { assertFalse(encodedSpec.contains(it)) }
        assertEquals(spec, json.decodeFromString<DownloadSpec>(encodedSpec))

        val settings = AppSettings(defaultOptions = secretOptions)
        val encodedSettings = json.encodeToString(settings)
        secretValues.forEach { assertFalse(encodedSettings.contains(it)) }
        assertEquals(settings, json.decodeFromString<AppSettings>(encodedSettings))
    }

    @Test
    fun legacyPlaintextOptionsDecodeAndMigrateOnReencode() {
        val legacy = """
            {
              "proxy": "socks5://proxy-user:proxy-pass@proxy.example.test:1080",
              "poToken": "po-token-secret-value",
              "httpHeaders": "Authorization: Bearer header-secret",
              "customArguments": "--no-mtime"
            }
        """.trimIndent()
        assertTrue(SecretVault.jsonHasPlaintextSecrets(legacy))
        val decoded = json.decodeFromString<DownloadOptions>(legacy)
        assertEquals("po-token-secret-value", decoded.poToken)
        assertTrue(decoded.proxy.contains("proxy-pass"))

        val migrated = json.encodeToString(decoded)
        assertFalse(SecretVault.jsonHasPlaintextSecrets(migrated))
        secretValues.forEach { assertFalse(migrated.contains(it)) }
        assertEquals(decoded, json.decodeFromString<DownloadOptions>(migrated))
    }

    @Test
    fun blankSecretsStayBlankAndDoNotTouchCipher() {
        val encoded = json.encodeToString(DownloadOptions())
        assertFalse(encoded.contains(SecretVault.PREFIX))
        assertEquals(DownloadOptions(), json.decodeFromString<DownloadOptions>(encoded))
        assertEquals("", secretVault.protect("proxy", ""))
        assertEquals("", secretVault.reveal("proxy", ""))
        assertEquals("plain", secretVault.reveal("proxy", "plain"))
    }

    @Test
    fun tamperedOrSwappedSecretsFailWithoutLeaking() {
        val protected = secretVault.protect("proxy", "proxy-pass-value")
        assertFalse(protected.contains("proxy-pass-value"))
        assertEquals("proxy-pass-value", secretVault.reveal("proxy", protected))

        try {
            secretVault.reveal("poToken", protected)
            fail("field-swapped secret must not decrypt")
        } catch (error: IllegalStateException) {
            assertFalse(error.message.orEmpty().contains("proxy-pass-value"))
        }

        val tampered = protected.dropLast(4) + "AAAA"
        try {
            secretVault.reveal("proxy", tampered)
            fail("tampered secret must not decrypt")
        } catch (error: IllegalStateException) {
            assertFalse(error.message.orEmpty().contains("proxy-pass-value"))
        }
    }

    @Test
    fun templateArgumentsEncryptAndReveal() {
        val arguments = "--add-header 'Authorization: Bearer custom-secret'"
        val protected = secretVault.protect(SecretVault.TEMPLATE_ARGUMENTS_FIELD, arguments)
        assertFalse(protected.contains("custom-secret"))
        assertTrue(SecretVault.hasPlaintext(arguments))
        assertFalse(SecretVault.hasPlaintext(protected))
        assertEquals(
            arguments,
            secretVault.reveal(SecretVault.TEMPLATE_ARGUMENTS_FIELD, protected),
        )
    }

    @Test
    fun backupExportRedactsSecretsAndImportDetectionSeesLegacySecrets() {
        val backup = CassandraBackup(
            exportedAtMillis = 1,
            settings = AppSettings(defaultOptions = secretOptions),
            templates = listOf(
                BackupTemplate(
                    name = "Template",
                    arguments = "--password command-secret",
                    optionsJson = json.encodeToString(secretOptions),
                ),
            ),
            observedSources = listOf(
                BackupObservedSource(
                    label = "Source",
                    url = "https://example.test/channel",
                    optionsJson = json.encodeToString(secretOptions),
                ),
            ),
        )
        assertTrue(backup.containsSecrets(json))

        val exported = json.encodeToString(backup.redactedForExport(json))
        secretValues.forEach { assertFalse(exported.contains(it)) }
        assertFalse(exported.contains("command-secret"))
        assertFalse(exported.contains(SecretVault.PREFIX))

        val decoded = json.decodeFromString<CassandraBackup>(exported)
        assertFalse(decoded.settings.defaultOptions.hasSecrets())
        assertEquals("", decoded.templates.single().arguments)
        val templateOptions = json.decodeFromString<DownloadOptions>(
            decoded.templates.single().optionsJson,
        )
        assertFalse(templateOptions.hasSecrets())
        assertFalse(decoded.containsSecrets(json))

        assertEquals(secretOptions.withoutSecrets(), secretOptions.withoutSecrets())
        assertFalse(secretOptions.withoutSecrets().hasSecrets())
        assertTrue(secretOptions.hasSecrets())
    }

    @Test
    fun incognitoSpecScrubKeepsUrlOnlyUntilTerminal() {
        val spec = DownloadSpec(
            url = "https://example.test/watch?v=secret-id",
            title = "Secret title",
            thumbnailUrl = "https://example.test/thumb.jpg",
            extractor = "example",
            mediaId = "secret-id",
            uploader = "Secret uploader",
            playlistId = "playlist-id",
            playlistTitle = "Secret playlist",
            playlistIndex = 3,
            options = secretOptions,
            incognito = true,
        )
        val active = spec.scrubbedForIncognito()
        assertEquals(spec.url, active.url)
        assertEquals("", active.title)
        assertEquals("", active.thumbnailUrl)
        assertEquals("", active.extractor)
        assertEquals("", active.mediaId)
        assertEquals("", active.uploader)
        assertEquals("", active.playlistId)
        assertEquals("", active.playlistTitle)
        assertEquals(0, active.playlistIndex)
        assertEquals(secretOptions, active.options)

        val terminal = spec.scrubbedForIncognito(terminal = true)
        assertEquals("", terminal.url)
        assertEquals("", terminal.title)

        val normal = spec.copy(incognito = false)
        assertEquals(normal, normal.scrubbedForIncognito(terminal = true))
    }

    @Test
    fun incognitoNotificationsAreGeneric() {
        fun task(incognito: Boolean) = DownloadTaskEntity(
            id = "task",
            url = "https://example.test/watch?v=secret-id",
            title = "Secret title",
            specJson = "{}",
            specHash = "hash",
            status = "FAILED",
            phase = "FAILED",
            outputName = "Secret title.mp4",
            errorMessage = "Extractor failed for Secret title",
            incognito = incognito,
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
        assertEquals("Media could not be saved", NotificationHelper.failureText(task(true)))
        assertEquals("Media saved", NotificationHelper.completedText(task(true)))
        assertEquals(
            "Extractor failed for Secret title",
            NotificationHelper.failureText(task(false)),
        )
        assertEquals("Secret title", NotificationHelper.completedText(task(false)))

        val active = NotificationHelper.contentFor(
            listOf(task(true).copy(status = "RUNNING").toSummary()),
        )
        assertEquals("Downloading media", active.title)
        assertFalse(active.text.contains("Secret"))
    }

    @Test
    fun redactionCoversSecretBearingArguments() {
        val lines = listOf(
            "--proxy socks5://proxy-user:proxy-pass@proxy.example.test:1080",
            "--add-header Authorization:Bearer-header-secret",
            "--extractor-args youtube:po_token=po-token-secret-value",
            "--password command-secret --username account-name",
            "--referer https://referer.example.test/watch?token=referer-secret",
            "X-Api-Key: api-key-secret",
            "visitor_data=visitor-secret",
            "https://example.test/watch?access_token=access-secret&v=1",
        )
        val redacted = Redaction.redactLines(lines)
        listOf(
            "proxy-pass",
            "header-secret",
            "po-token-secret-value",
            "command-secret",
            "account-name",
            "referer-secret",
            "api-key-secret",
            "visitor-secret",
            "access-secret",
        ).forEach { secret ->
            assertFalse("redaction leaked $secret in: $redacted", redacted.contains(secret))
        }
    }

    @Test
    fun secretMarkerPreCheckDecodesEscapedKeys() {
        assertTrue(hasPlaintextSecretMarkers("{\"proxy\":\"x\"}"))
        assertTrue(hasPlaintextSecretMarkers("{\"pr\\u006fxy\":\"x\"}"))
        assertTrue(hasPlaintextSecretMarkers("{\"po\\u0054oken\":\"x\"}"))
        assertFalse(hasPlaintextSecretMarkers("{\"title\":\"x\"}"))
        assertFalse(hasPlaintextSecretMarkers("{}"))
    }

    @Test
    fun migrationQueryMarkersMatchSecretOptionFields() {
        val roots = listOf(
            File("../core/data/src/main/java/com/wyzro/cassandra/core/data/Database.kt"),
            File("core/data/src/main/java/com/wyzro/cassandra/core/data/Database.kt"),
        )
        val source = roots.firstOrNull { it.isFile }?.readText()
            ?: error("Database source not found from ${File(".").absolutePath}")
        val markers = Regex("""LIKE '%\\?"([A-Za-z]+)\\?"%'""")
            .findAll(source)
            .map { it.groupValues[1] }
            .toSet()
        assertEquals(SecretVault.secretOptionFields, markers)
    }

    @Test
    fun cookieLoginThirdPartyAndPerSiteClearingPolicy() {
        assertTrue(CookieCapture.needsThirdPartyCookies("youtube.com", "https://youtube.com/"))
        assertTrue(CookieCapture.needsThirdPartyCookies("", "https://www.instagram.com/"))
        assertTrue(CookieCapture.needsThirdPartyCookies("fb.watch", "https://fb.watch/abc"))
        assertTrue(CookieCapture.needsThirdPartyCookies("twitter.com", "https://twitter.com/login"))
        assertFalse(CookieCapture.needsThirdPartyCookies("example.com", "https://example.com/login"))
        assertFalse(CookieCapture.needsThirdPartyCookies("vimeo.com", "https://vimeo.com/login"))

        assertEquals(
            listOf("https://example.com", "https://www.example.com", "https://login.example.com"),
            CookieCapture.siteOrigins(
                "example.com",
                "https://login.example.com/auth",
                "https://other.test/auth",
                "https://www.example.com/",
            ),
        )
        // Alias and canonical origins belong to one login site, and
        // unrelated sites stay out of capture and clearing.
        assertEquals(
            listOf(
                "https://facebook.com",
                "https://www.facebook.com",
                "https://fb.watch",
                "https://www.fb.watch",
                "https://m.facebook.com",
            ),
            CookieCapture.siteOrigins(
                "fb.watch",
                "https://m.facebook.com/login",
                "https://other.test/auth",
            ),
        )
        assertEquals(
            listOf(
                "https://threads.com",
                "https://www.threads.com",
                "https://threads.net",
                "https://www.threads.net",
            ),
            CookieCapture.siteOrigins(
                "threads.net",
                "https://www.instagram.com/accounts/login/",
            ),
        )
        val headers = CookieCapture.expiredCookieHeaders("SID=abc; HSID=def", "example.com")
        assertEquals(6, headers.size)
        assertTrue(headers.all { it.contains("Expires=Thu, 01 Jan 1970") })
        assertTrue(headers.any { it.startsWith("SID=;") && it.contains("Domain=.example.com") })
        assertTrue(CookieCapture.expiredCookieHeaders(null, "example.com").isEmpty())
    }

    @Test
    fun fileProviderExposesOnlySharedSubdirectories() {
        val paths = listOf(
            File("src/main/res/xml/file_paths.xml"),
            File("app/src/main/res/xml/file_paths.xml"),
        ).first { it.isFile }.readText()
        assertFalse(paths.contains("path=\".\""))
        assertFalse(paths.contains("<files-path"))
        assertTrue(paths.contains("<cache-path name=\"updates\" path=\"updates/\""))
        assertTrue(
            paths.contains(
                "<external-files-path name=\"legacy_downloads\" path=\"Download/Cassandra/\"",
            ),
        )
    }
}
