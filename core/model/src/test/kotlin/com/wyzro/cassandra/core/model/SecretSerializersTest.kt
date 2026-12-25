package com.wyzro.cassandra.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretSerializersTest {
    @After
    fun tearDown() {
        SecretProtection.protector = null
    }

    @Test
    fun secretFieldsRoundTripThroughInstalledProtector() {
        SecretProtection.protector = object : SecretProtector {
            override fun protect(field: String, value: String): String =
                SecretProtection.PREFIX + field + ":" + value.reversed()

            override fun reveal(field: String, stored: String): String =
                stored.removePrefix(SecretProtection.PREFIX + field + ":").reversed()
        }
        val options = DownloadOptions(proxy = "proxy-value", poToken = "token-value")
        val encoded = Json.encodeToString(options)
        assertFalse(encoded.contains("proxy-value"))
        assertFalse(encoded.contains("token-value"))
        assertTrue(encoded.contains(SecretProtection.PREFIX))
        assertEquals(options, Json.decodeFromString<DownloadOptions>(encoded))
        assertTrue(options.hasSecrets())
        assertFalse(options.withoutSecrets().hasSecrets())
    }

    @Test
    fun missingProtectorFailsClosedForSecretsButDecodesLegacyPlaintext() {
        SecretProtection.protector = null
        assertThrows(IllegalStateException::class.java) {
            Json.encodeToString(DownloadOptions(proxy = "proxy-value"))
        }
        assertThrows(IllegalStateException::class.java) {
            SecretProtection.reveal("proxy", SecretProtection.PREFIX + "ciphertext")
        }
        assertEquals("legacy", SecretProtection.reveal("proxy", "legacy"))
        assertEquals("", SecretProtection.protect("proxy", ""))
        val encoded = Json.encodeToString(DownloadOptions())
        assertEquals(DownloadOptions(), Json.decodeFromString<DownloadOptions>(encoded))
    }
}
