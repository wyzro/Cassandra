package com.wyzro.cassandra.core.util

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

internal fun sha256Hex(value: String): String =
    sha256Hex(value.toByteArray(Charsets.UTF_8))

internal fun sha256Hex(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read <= 0) break
        digest.update(buffer, 0, read)
    }
    return digest.digest().toHex()
}

internal fun sha256Hex(file: File): String =
    file.inputStream().use { sha256Hex(it) }

private fun ByteArray.toHex(): String =
    joinToString("") { "%02x".format(it) }
