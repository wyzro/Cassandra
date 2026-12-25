package com.wyzro.cassandra.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Protects individual sensitive option values before they are persisted.
 * The application installs its platform-backed implementation at startup;
 * this module only knows the stored form, never the key material.
 */
interface SecretProtector {
    fun protect(field: String, value: String): String
    fun reveal(field: String, stored: String): String
}

object SecretProtection {
    const val PREFIX = "cassandra-secret:v1:"

    @Volatile
    var protector: SecretProtector? = null

    fun protect(field: String, value: String): String {
        if (value.isEmpty()) return ""
        val active = protector
            ?: throw IllegalStateException("Secret protection is not installed.")
        return active.protect(field, value)
    }

    fun reveal(field: String, stored: String): String {
        if (stored.isEmpty()) return ""
        val active = protector
        if (active == null) {
            // Legacy plaintext decodes as-is and is re-encrypted on the
            // next write; a protected value without its protector must
            // never silently pass through as if it were plaintext.
            if (stored.startsWith(PREFIX)) {
                throw IllegalStateException("Secret protection is not installed.")
            }
            return stored
        }
        return active.reveal(field, stored)
    }
}

class SecretStringSerializer(
    private val field: String,
) : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.wyzro.cassandra.SecretString.$field", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: String) {
        encoder.encodeString(SecretProtection.protect(field, value))
    }

    override fun deserialize(decoder: Decoder): String {
        return SecretProtection.reveal(field, decoder.decodeString())
    }
}

object SponsorBlockApiSecretSerializer : KSerializer<String> by SecretStringSerializer("sponsorBlockApi")
object ProxySecretSerializer : KSerializer<String> by SecretStringSerializer("proxy")
object CustomArgumentsSecretSerializer : KSerializer<String> by SecretStringSerializer("customArguments")
object CustomCommandSecretSerializer : KSerializer<String> by SecretStringSerializer("customCommand")
object ExtractorArgumentsSecretSerializer : KSerializer<String> by SecretStringSerializer("extractorArguments")
object PoTokenSecretSerializer : KSerializer<String> by SecretStringSerializer("poToken")
object RefererSecretSerializer : KSerializer<String> by SecretStringSerializer("referer")
object HttpHeadersSecretSerializer : KSerializer<String> by SecretStringSerializer("httpHeaders")
object SourceAddressSecretSerializer : KSerializer<String> by SecretStringSerializer("sourceAddress")
object AutomationTokenSecretSerializer : KSerializer<String> by SecretStringSerializer("automationToken")

fun DownloadOptions.withoutSecrets(): DownloadOptions = copy(
    sponsorBlockApi = "",
    proxy = "",
    customArguments = "",
    customCommand = "",
    extractorArguments = "",
    poToken = "",
    referer = "",
    httpHeaders = "",
    sourceAddress = "",
)

fun DownloadOptions.hasSecrets(): Boolean = listOf(
    sponsorBlockApi,
    proxy,
    customArguments,
    customCommand,
    extractorArguments,
    poToken,
    referer,
    httpHeaders,
    sourceAddress,
).any { it.isNotEmpty() }
