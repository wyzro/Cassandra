package com.wyzro.cassandra.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.wyzro.cassandra.core.data.CommandTemplateEntity
import com.wyzro.cassandra.core.model.DownloadOptions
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
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.io.encoding.Base64

interface SecretCipher {
    fun encrypt(field: String, plaintext: ByteArray): ByteArray
    fun decrypt(field: String, payload: ByteArray): ByteArray
}

class AesGcmSecretCipher(
    private val keyProvider: () -> SecretKey,
) : SecretCipher {
    override fun encrypt(field: String, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        cipher.updateAAD(aad(field))
        return cipher.iv + cipher.doFinal(plaintext)
    }

    override fun decrypt(field: String, payload: ByteArray): ByteArray {
        require(payload.size > IV_BYTES) { "Stored secret is incomplete." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            keyProvider(),
            GCMParameterSpec(128, payload.copyOfRange(0, IV_BYTES)),
        )
        cipher.updateAAD(aad(field))
        return cipher.doFinal(payload.copyOfRange(IV_BYTES, payload.size))
    }

    private fun aad(field: String): ByteArray = "cassandra-secret-v1:$field".toByteArray(Charsets.UTF_8)

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
    }
}

internal fun keystoreSecretKey(alias: String): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
        alias,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setRandomizedEncryptionRequired(true)
        .build()
    generator.init(spec)
    return generator.generateKey()
}

private const val ANDROID_KEYSTORE = "AndroidKeyStore"

/**
 * Encrypts individual sensitive option values before they reach Room,
 * DataStore, templates, or observed sources. Values stay plaintext only in
 * memory; persisted forms carry [PREFIX] plus AES-GCM ciphertext whose key
 * never leaves the Android Keystore. Legacy plaintext values decode as-is so
 * existing data keeps working, and the next write re-encrypts them.
 */
object SecretVault {
    const val PREFIX = "cassandra-secret:v1:"
    const val TEMPLATE_ARGUMENTS_FIELD = "templateArguments"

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
    )

    @Volatile
    var cipher: SecretCipher = keystoreCipher()

    fun keystoreCipher(): SecretCipher = AesGcmSecretCipher {
        keystoreSecretKey("cassandra_secret_vault_v1")
    }

    fun protect(field: String, value: String): String {
        if (value.isEmpty()) return ""
        val payload = cipher.encrypt(field, value.toByteArray(Charsets.UTF_8))
        return PREFIX + Base64.encode(payload)
    }

    fun reveal(field: String, stored: String): String {
        if (!isProtected(stored)) return stored
        return try {
            val payload = Base64.decode(stored.removePrefix(PREFIX))
            cipher.decrypt(field, payload).toString(Charsets.UTF_8)
        } catch (error: Exception) {
            throw IllegalStateException("A stored secret could not be decrypted.", error)
        }
    }

    fun isProtected(value: String): Boolean = value.startsWith(PREFIX)

    fun hasPlaintext(value: String): Boolean = value.isNotEmpty() && !isProtected(value)

    fun jsonHasPlaintextSecrets(encoded: String): Boolean {
        val element = runCatching { Json.parseToJsonElement(encoded) }.getOrNull() ?: return false
        return elementHasPlaintextSecrets(element)
    }

    private fun elementHasPlaintextSecrets(element: JsonElement): Boolean = when (element) {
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

class SecretStringSerializer(
    private val field: String,
) : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.wyzro.cassandra.SecretString.$field", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: String) {
        encoder.encodeString(SecretVault.protect(field, value))
    }

    override fun deserialize(decoder: Decoder): String {
        return SecretVault.reveal(field, decoder.decodeString())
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

fun CommandTemplateEntity.decryptedArguments(): String {
    return runCatching {
        SecretVault.reveal(SecretVault.TEMPLATE_ARGUMENTS_FIELD, arguments)
    }.getOrDefault("")
}
