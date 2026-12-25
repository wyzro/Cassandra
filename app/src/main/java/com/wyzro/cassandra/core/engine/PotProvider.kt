package com.wyzro.cassandra.core.engine

import android.content.Context
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Urls
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.UUID

/**
 * External PO token provider support.
 *
 * When the user enables it and configures a provider server address,
 * Cassandra installs its bundled yt-dlp provider plugin into private
 * storage and passes it to yt-dlp for YouTube downloads only. The
 * plugin asks the configured server for tokens; nothing is sent
 * anywhere while the feature is off, and every failure falls back to
 * downloading without a provider token.
 */
data class PotProviderInjection(
    val pluginDir: File,
    val baseUrl: String,
) {
    // The provider address is user configuration; keep it out of logs.
    override fun toString(): String = "PotProviderInjection(pluginDir=$pluginDir)"
}

/**
 * Provider address validation, mirrored by the bundled plugin so a
 * hand-edited command line cannot widen what the settings UI allows.
 * Plain HTTP is accepted only for loopback servers; anything else must
 * be HTTPS. Credentials, query strings, and fragments are rejected, as
 * are metadata and link-local addresses.
 */
object PotProviderUrl {
    fun normalize(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_LENGTH) return null
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
        // Commas, semicolons, and equals signs would break
        // extractor-argument parsing.
        if (trimmed.any { it == ',' || it == ';' || it == '=' || it == '\\' }) {
            return null
        }
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.userInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
            return null
        }
        val rawHost = uri.host ?: return null
        val host = rawHost.removeSurrounding("[", "]").lowercase().trimEnd('.')
        if (host.isEmpty()) return null
        if (uri.port != -1 && uri.port !in 1..65535) return null
        if (host.startsWith("0x")) return null
        val ipv4 = parseIpv4(host)
        if (host.all { it.isDigit() || it == '.' } && ipv4 == null) return null
        if (isBlockedAddress(host, ipv4)) return null
        if (scheme == "http" && !isLoopback(host, ipv4)) return null
        val path = (uri.rawPath ?: "").trimEnd('/')
        if (path.contains("//")) return null
        val netloc = buildString {
            if (host.contains(':')) append('[').append(host).append(']') else append(host)
            if (uri.port != -1) append(':').append(uri.port)
        }
        return "$scheme://$netloc$path"
    }

    fun isValid(value: String): Boolean = normalize(value) != null

    private fun parseIpv4(host: String): List<Int>? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = parts.map { part ->
            if (part.isEmpty() || !part.all(Char::isDigit)) return null
            if (part.length > 1 && part.startsWith('0')) return null
            part.toIntOrNull()?.takeIf { it in 0..255 } ?: return null
        }
        return octets
    }

    private fun isLoopback(host: String, ipv4: List<Int>?): Boolean =
        host == "localhost" || host.endsWith(".localhost") ||
            host == "::1" || ipv4?.firstOrNull() == 127

    private fun isBlockedAddress(host: String, ipv4: List<Int>?): Boolean {
        if (host in METADATA_HOSTS) return true
        if (host == "::" || host == "fd00:ec2::254") return true
        if (ipv4 != null) {
            // 0.0.0.0/8 ("this network") and 169.254.0.0/16 link-local,
            // which includes the cloud metadata address.
            if (ipv4[0] == 0) return true
            if (ipv4[0] == 169 && ipv4[1] == 254) return true
        }
        // fe80::/10 link-local.
        val firstHextet = host.substringBefore(':').toIntOrNull(16)
        if (host.contains(':') && firstHextet != null &&
            firstHextet in 0xFE80..0xFEBF
        ) {
            return true
        }
        return false
    }

    private const val MAX_LENGTH = 2_048
    private val METADATA_HOSTS = setOf(
        "metadata.google.internal",
        "metadata.google",
        "metadata",
    )
}

/**
 * Decides, at execution time from the current settings snapshot,
 * whether the provider plugin is injected for one download or probe.
 * The decision is never stored in the download specification, so
 * queued tasks follow the setting as it stands when they run.
 */
object PotProviderPolicy {
    const val MIN_ENGINE_VERSION = "2025.05.22"

    fun resolveBaseUrl(
        settings: AppSettings,
        url: String,
        extractor: String,
        options: DownloadOptions,
        incognito: Boolean,
        engineVersion: String,
    ): String? {
        if (!settings.potProviderEnabled || incognito) return null
        if (!isYouTube(url, extractor)) return null
        if (!engineVersionAtLeast(engineVersion, MIN_ENGINE_VERSION)) return null
        // A manual token, extractor-level PO configuration, or a proxy
        // already decides how tokens are obtained; do not layer the
        // provider on top. The plugin also never forwards proxy
        // settings, so provider requests would bypass the proxy.
        if (options.poToken.isNotBlank()) return null
        if (options.proxy.isNotBlank()) return null
        val freeText = listOf(
            options.extractorArguments,
            options.customArguments,
            options.customCommand,
        )
        if (freeText.any { Arguments.extractorTextSetsPoToken(it) }) return null
        if (freeText.any { PROVIDER_EXTRACTOR_ARG.containsMatchIn(it) }) return null
        if (freeText.any { PROXY_ARGUMENT.containsMatchIn(it) }) return null
        return PotProviderUrl.normalize(settings.potProviderBaseUrl)
    }

    fun isYouTube(url: String, extractor: String): Boolean {
        if (extractor.lowercase().startsWith("youtube")) return true
        if (url.startsWith("ytsearch", ignoreCase = true)) return true
        val host = Urls.host(url)
        return host == "youtu.be" || host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtube-nocookie.com" ||
            host.endsWith(".youtube-nocookie.com")
    }

    fun engineVersionAtLeast(version: String, minimum: String): Boolean {
        fun parts(value: String): List<Int>? {
            val numbers = value.trim().removePrefix("v")
                .split('.')
                .map { part -> part.takeWhile(Char::isDigit).toIntOrNull() }
            return if (numbers.size >= 3 && numbers.take(3).all { it != null }) {
                numbers.take(3).filterNotNull()
            } else {
                null
            }
        }
        val actual = parts(version) ?: return false
        val required = parts(minimum) ?: return false
        for (index in 0 until 3) {
            if (actual[index] != required[index]) {
                return actual[index] > required[index]
            }
        }
        return true
    }

    private val PROVIDER_EXTRACTOR_ARG = Regex("(?i)youtubepot-[a-z0-9_-]+\\s*:")
    private val PROXY_ARGUMENT = Regex("(?i)(^|\\s)--proxy(=|\\s)")
}

/**
 * Extracts the bundled provider plugin into a content-hash directory
 * under no-backup private storage. The asset bytes are verified
 * against a pinned SHA-256 before anything is written, and the
 * directory appears atomically via rename, so a concurrent download
 * never sees a half-written plugin.
 *
 * Layout passed to `--plugin-dirs` (yt-dlp scans the immediate
 * children of that directory for plugin packages):
 * `<container>/cassandra-pot/yt_dlp_plugins/extractor/getpot_cassandra_http.py`
 */
object PotPluginInstaller {
    const val ASSET_PATH = "pot/getpot_cassandra_http.py"
    const val EXPECTED_SHA256 =
        "9a64dd2423bb2a581cb3ba81807edf945ad3b006a9b16dc0649efdf76cbd2b63"

    private val lock = Any()

    fun install(context: Context): File {
        val containerName = "pot-plugins-" + EXPECTED_SHA256.take(16)
        val parent = context.noBackupFilesDir
        val container = File(parent, containerName)
        val pluginFile = pluginFileIn(container)
        synchronized(lock) {
            if (pluginFile.isFile && sha256(pluginFile.readBytes()) == EXPECTED_SHA256) {
                return container
            }
            val bytes = context.assets.open(ASSET_PATH).use { it.readBytes() }
            check(sha256(bytes) == EXPECTED_SHA256) {
                "Bundled PO token provider plugin failed verification."
            }
            val staging = File(parent, ".$containerName.tmp-${UUID.randomUUID()}")
            try {
                val stagedFile = pluginFileIn(staging)
                check(stagedFile.parentFile?.mkdirs() == true ||
                    stagedFile.parentFile?.isDirectory == true
                ) { "Could not create the PO token provider plugin directory." }
                stagedFile.writeBytes(bytes)
                if (container.exists()) container.deleteRecursively()
                check(staging.renameTo(container)) {
                    "Could not install the PO token provider plugin."
                }
            } finally {
                if (staging.exists()) staging.deleteRecursively()
            }
            return container
        }
    }

    private fun pluginFileIn(container: File): File = File(
        container,
        "cassandra-pot/yt_dlp_plugins/extractor/getpot_cassandra_http.py",
    )

    internal fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}

enum class PotPingResult {
    OK,
    INVALID_URL,
    UNREACHABLE,
    BAD_RESPONSE,
}

/**
 * `GET {base_url}/ping` health check for the settings screen. Only
 * the outcome is reported; the address and response body never reach
 * logs or messages.
 */
object PotProviderPing {
    fun ping(baseUrl: String): PotPingResult {
        val normalized = PotProviderUrl.normalize(baseUrl)
            ?: return PotPingResult.INVALID_URL
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL("$normalized/ping").openConnection()
                as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_000
                readTimeout = 5_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return PotPingResult.BAD_RESPONSE
            }
            val body = connection.inputStream.use { stream ->
                val buffer = ByteArray(MAX_BODY_BYTES + 1)
                var total = 0
                while (total < buffer.size) {
                    val read = stream.read(buffer, total, buffer.size - total)
                    if (read < 0) break
                    total += read
                }
                if (total > MAX_BODY_BYTES) return PotPingResult.BAD_RESPONSE
                String(buffer, 0, total, Charsets.UTF_8)
            }
            if (STATUS_OK.containsMatchIn(body)) {
                PotPingResult.OK
            } else {
                PotPingResult.BAD_RESPONSE
            }
        } catch (error: Exception) {
            PotPingResult.UNREACHABLE
        } finally {
            connection?.disconnect()
        }
    }

    private const val MAX_BODY_BYTES = 16 * 1024
    private val STATUS_OK = Regex("\"status\"\\s*:\\s*\"ok\"")
}

/** Resolves the injection for one execution, failing soft to none. */
fun resolvePotProviderInjection(
    context: Context,
    settings: AppSettings,
    url: String,
    extractor: String,
    options: DownloadOptions,
    incognito: Boolean,
    engineVersion: String,
): PotProviderInjection? {
    val baseUrl = PotProviderPolicy.resolveBaseUrl(
        settings = settings,
        url = url,
        extractor = extractor,
        options = options,
        incognito = incognito,
        engineVersion = engineVersion,
    ) ?: return null
    val pluginDir = runCatching { PotPluginInstaller.install(context) }
        .getOrNull() ?: return null
    return PotProviderInjection(pluginDir = pluginDir, baseUrl = baseUrl)
}
