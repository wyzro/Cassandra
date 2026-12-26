package com.wyzro.cassandra.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.contextual

/**
 * Protects individual sensitive option values before they are persisted.
 * The application supplies its platform-backed implementation through
 * [secretProtectionModule]; this module only knows the stored form, never
 * the key material.
 */
interface SecretProtector {
    fun protect(field: String, value: String): String
    fun reveal(field: String, stored: String): String
}

object SecretProtection {
    const val PREFIX = "cassandra-secret:v1:"

    fun protect(protector: SecretProtector?, field: String, value: String): String {
        if (value.isEmpty()) return ""
        val active = protector
            ?: throw IllegalStateException("Secret protection is not installed.")
        return active.protect(field, value)
    }

    fun reveal(protector: SecretProtector?, field: String, stored: String): String {
        if (stored.isEmpty()) return ""
        if (protector == null) {
            // Legacy plaintext decodes as-is and is re-encrypted on the
            // next write; a protected value without its protector must
            // never silently pass through as if it were plaintext.
            if (stored.startsWith(PREFIX)) {
                throw IllegalStateException("Secret protection is not installed.")
            }
            return stored
        }
        return protector.reveal(field, stored)
    }

    val secretOptionFields: Set<String> = setOf(
        "sponsorBlockApi",
        "proxy",
        "customArguments",
        "customCommand",
        "extractorArguments",
        "poToken",
        "referer",
        "httpHeaders",
        "sourceAddress",
        "automationToken",
    )

    fun isProtected(value: String): Boolean = value.startsWith(PREFIX)

    fun hasPlaintext(value: String): Boolean =
        value.isNotEmpty() && !isProtected(value)

    fun jsonHasPlaintextSecrets(encoded: String): Boolean {
        val element = runCatching { Json.parseToJsonElement(encoded) }
            .getOrNull() ?: return false
        return elementHasPlaintextSecrets(element)
    }

    private fun elementHasPlaintextSecrets(element: JsonElement): Boolean =
        when (element) {
            is JsonObject -> element.entries.any { (key, value) ->
                val primitive = value as? JsonPrimitive
                (key in secretOptionFields && primitive?.isString == true &&
                    hasPlaintext(primitive.content)) ||
                    elementHasPlaintextSecrets(value)
            }
            is JsonArray -> element.any { elementHasPlaintextSecrets(it) }
            else -> false
        }
}

/**
 * Carries the installed [SecretProtector] through a serializers module so
 * the secret field serializers can reach it without process-wide state.
 * The context itself is never serialized; it is only looked up.
 */
class SecretProtectionContext(val protector: SecretProtector)

private class SecretProtectionContextSerializer(
    val protector: SecretProtector,
) : KSerializer<SecretProtectionContext> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(
        "com.wyzro.cassandra.SecretProtectionContext",
        PrimitiveKind.STRING,
    )

    override fun serialize(encoder: Encoder, value: SecretProtectionContext) {
        throw IllegalStateException("Secret protection context is not serializable.")
    }

    override fun deserialize(decoder: Decoder): SecretProtectionContext {
        throw IllegalStateException("Secret protection context is not serializable.")
    }
}

/**
 * Registers [protector] for the secret field serializers. Every format
 * instance that reads or writes secret-bearing models needs this module;
 * without it, secret fields fail closed on write and on reading protected
 * values, while legacy plaintext still decodes.
 */
fun secretProtectionModule(protector: SecretProtector): SerializersModule =
    SerializersModule {
        contextual(SecretProtectionContext::class) {
            SecretProtectionContextSerializer(protector)
        }
    }

private fun Encoder.installedProtector(): SecretProtector? =
    (serializersModule.getContextual(SecretProtectionContext::class)
        as? SecretProtectionContextSerializer)?.protector

private fun Decoder.installedProtector(): SecretProtector? =
    (serializersModule.getContextual(SecretProtectionContext::class)
        as? SecretProtectionContextSerializer)?.protector

class SecretStringSerializer(
    private val field: String,
) : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.wyzro.cassandra.SecretString.$field", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: String) {
        encoder.encodeString(SecretProtection.protect(encoder.installedProtector(), field, value))
    }

    override fun deserialize(decoder: Decoder): String {
        return SecretProtection.reveal(decoder.installedProtector(), field, decoder.decodeString())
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
