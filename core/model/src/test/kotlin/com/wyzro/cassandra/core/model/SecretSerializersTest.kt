package com.wyzro.cassandra.core.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretSerializersTest {
    @Test
    fun secretFieldsRoundTripThroughInstalledProtector() {
        val protector = object : SecretProtector {
            override fun protect(field: String, value: String): String =
                SecretProtection.PREFIX + field + ":" + value.reversed()

            override fun reveal(field: String, stored: String): String =
                stored.removePrefix(SecretProtection.PREFIX + field + ":").reversed()
        }
        val json = Json { serializersModule = secretProtectionModule(protector) }
        val options = DownloadOptions(proxy = "proxy-value", poToken = "token-value")
        val encoded = json.encodeToString(options)
        assertFalse(encoded.contains("proxy-value"))
        assertFalse(encoded.contains("token-value"))
        assertTrue(encoded.contains(SecretProtection.PREFIX))
        assertEquals(options, json.decodeFromString<DownloadOptions>(encoded))
        assertTrue(options.hasSecrets())
        assertFalse(options.withoutSecrets().hasSecrets())
    }

    @Test
    fun missingProtectorFailsClosedForSecretsButDecodesLegacyPlaintext() {
        assertThrows(IllegalStateException::class.java) {
            Json.encodeToString(DownloadOptions(proxy = "proxy-value"))
        }
        assertThrows(IllegalStateException::class.java) {
            Json.decodeFromString<DownloadOptions>(
                """{"proxy":"${SecretProtection.PREFIX}ciphertext"}""",
            )
        }
        assertEquals("legacy", SecretProtection.reveal(null, "proxy", "legacy"))
        assertEquals("", SecretProtection.protect(null, "proxy", ""))
        val encoded = Json.encodeToString(DownloadOptions())
        assertEquals(DownloadOptions(), Json.decodeFromString<DownloadOptions>(encoded))
    }
}
