package com.wyzro.cassandra.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.wyzro.cassandra.core.domain.DownloadProgressState
import com.wyzro.cassandra.core.domain.DownloadProgressTracker
import com.wyzro.cassandra.core.domain.ReleaseAsset
import com.wyzro.cassandra.core.domain.ReleaseCandidate
import com.wyzro.cassandra.core.domain.UpdateLogic
import com.wyzro.cassandra.core.model.AppUpdateChannel
import com.wyzro.cassandra.core.model.UpdateErrorKind
import com.wyzro.cassandra.core.model.UpdateException
import com.wyzro.cassandra.core.model.UpdateInfo
import com.wyzro.cassandra.core.util.BoundedHttp
import com.wyzro.cassandra.core.util.sha256Hex
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * In-app updates from the project's GitHub releases.
 *
 * Downloads are validated before the installer ever sees them: HTTPS and
 * GitHub hosts only, sanitized file name, `.part` staging, SHA-256 against
 * the release `SHA256SUMS.txt` (or the asset digest), and package, version,
 * and signing-certificate checks. Android still asks the user to confirm
 * the install; nothing here installs silently.
 */
object AppUpdater {
    private const val RELEASES_URL =
        "https://api.github.com/repos/wyzro/Cassandra/releases?per_page=20"
    private const val MAX_RELEASE_JSON_BYTES = 2L * 1024 * 1024
    private const val MAX_CHECKSUM_BYTES = 64L * 1024
    private const val MAX_APK_BYTES = 600L * 1024 * 1024
    private const val MAX_REDIRECTS = 5
    private const val DOWNLOAD_DEADLINE_MILLIS = 15L * 60 * 1000
    private const val CHECKSUM_DEADLINE_MILLIS = 2L * 60 * 1000
    private const val STALL_WINDOW_MILLIS = 60L * 1000
    private const val MIN_BYTES_PER_STALL_WINDOW = 16L * 1024

    private val downloading = AtomicBoolean(false)

    val isDownloading: Boolean get() = downloading.get()

    fun checkForUpdate(
        currentVersion: String,
        channel: AppUpdateChannel = AppUpdateChannel.STABLE,
        forceRefresh: Boolean = false,
    ): UpdateInfo? {
        // A manual check always goes to the network: no HTTP cache
        // and a cache-busting query, so a just-published release is
        // never hidden behind a stale cached response.
        val url = if (forceRefresh) {
            "$RELEASES_URL&_=${System.currentTimeMillis()}"
        } else {
            RELEASES_URL
        }
        val connection = openValidated(
            url,
            apiRequest = true,
            noCache = forceRefresh,
        )
        val body = try {
            readLimited(connection, MAX_RELEASE_JSON_BYTES)
        } finally {
            connection.disconnect()
        }
        val releases = runCatching { Json.parseToJsonElement(body).jsonArray }
            .getOrElse {
                throw UpdateException(
                    UpdateErrorKind.NETWORK,
                    "Could not read the latest release.",
                    it,
                )
            }
        val candidates = releases.map { element ->
            val release = element.jsonObject
            ReleaseCandidate(
                tag = release["tag_name"]?.jsonPrimitive?.content.orEmpty(),
                prerelease = release["prerelease"]?.jsonPrimitive
                    ?.content?.toBooleanStrictOrNull() ?: false,
                draft = release["draft"]?.jsonPrimitive
                    ?.content?.toBooleanStrictOrNull() ?: false,
                notes = release["body"]?.jsonPrimitive?.content.orEmpty(),
                publishedAtMillis = parsePublishedAt(
                    release["published_at"]?.jsonPrimitive?.content,
                ),
                assets = release["assets"]?.jsonArray.orEmpty().map { assetElement ->
                    val asset = assetElement.jsonObject
                    ReleaseAsset(
                        name = asset["name"]?.jsonPrimitive?.content.orEmpty(),
                        url = asset["browser_download_url"]?.jsonPrimitive
                            ?.content.orEmpty(),
                        digest = asset["digest"]?.jsonPrimitive?.content,
                    )
                },
            )
        }
        val selected = UpdateLogic.selectRelease(
            candidates,
            channel,
            currentVersion,
        ) ?: return null
        val tag = selected.tag
        val assets = selected.assets
        val apk = UpdateLogic.selectApkAsset(assets, Build.SUPPORTED_ABIS.toList())
            ?: throw UpdateException(
                UpdateErrorKind.NO_ASSET,
                "No APK for this device in the latest release.",
            )
        val apkName = UpdateLogic.sanitizeApkName(apk.name)
            ?: throw UpdateException(UpdateErrorKind.INVALID_ASSET, "Invalid APK name.")
        if (!UpdateLogic.isAllowedAssetUrl(apk.url)) {
            throw UpdateException(UpdateErrorKind.INVALID_ASSET, "Invalid APK download URL.")
        }
        val checksumAsset = UpdateLogic.selectChecksumAsset(assets)
        val checksumUrl = checksumAsset?.url?.takeIf { UpdateLogic.isAllowedAssetUrl(it) }
        val digest = UpdateLogic.parseDigest(apk.digest)
        if (checksumUrl == null && digest == null) {
            throw UpdateException(
                UpdateErrorKind.CHECKSUM,
                "The release has no checksum to verify against.",
            )
        }
        return UpdateInfo(
            version = tag.trim().removePrefix("v").removePrefix("V"),
            notes = UpdateLogic.notesSummary(selected.notes),
            apkUrl = apk.url,
            apkName = apkName,
            checksumUrl = checksumUrl,
            expectedSha256 = digest,
            publishedAtMillis = selected.publishedAtMillis,
            installedPublishedAtMillis = UpdateLogic
                .installedReleasePublishedAt(candidates, currentVersion),
        )
    }

    /** GitHub timestamps are ISO-8601 instants; unknown stays 0. */
    private fun parsePublishedAt(raw: String?): Long =
        raw?.let {
            runCatching { java.time.Instant.parse(it).toEpochMilli() }
                .getOrDefault(0L)
        } ?: 0L

    fun downloadApk(
        context: Context,
        update: UpdateInfo,
        onProgress: (Float) -> Unit,
    ): File = downloadApk(context, update, onProgress, DownloadSession(job = null))

    /**
     * Cancellable [downloadApk]: cancelling the calling coroutine
     * disconnects the active connection, deletes the partial file, and
     * throws [CancellationException] instead of an [UpdateException].
     */
    suspend fun downloadApkCancellable(
        context: Context,
        update: UpdateInfo,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()[Job]
        val session = DownloadSession(job)
        val disconnectOnCancel = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) session.disconnect()
        }
        try {
            downloadApk(context, update, onProgress, session)
        } finally {
            disconnectOnCancel?.dispose()
        }
    }

    private fun downloadApk(
        context: Context,
        update: UpdateInfo,
        onProgress: (Float) -> Unit,
        session: DownloadSession,
    ): File {
        if (!downloading.compareAndSet(false, true)) {
            throw UpdateException(UpdateErrorKind.BUSY, "An update download is already running.")
        }
        try {
            return downloadVerified(context, update, onProgress, session)
        } finally {
            downloading.set(false)
        }
    }

    /**
     * State shared by one download: the connection currently in use, so
     * cancellation can disconnect it from another thread, plus the
     * deadline and stall checks applied while bytes arrive.
     */
    private class DownloadSession(private val job: Job?) {
        private val connection = AtomicReference<HttpURLConnection?>()
        private var tracker: DownloadProgressTracker? = null

        fun start(deadlineMillis: Long) {
            tracker = DownloadProgressTracker(
                startMillis = System.currentTimeMillis(),
                deadlineMillis = deadlineMillis,
                stallWindowMillis = STALL_WINDOW_MILLIS,
                minBytesPerWindow = MIN_BYTES_PER_STALL_WINDOW,
            )
        }

        fun register(active: HttpURLConnection) {
            connection.set(active)
            if (job?.isCancelled == true) active.disconnect()
        }

        fun unregister(active: HttpURLConnection) {
            connection.compareAndSet(active, null)
        }

        fun disconnect() {
            connection.get()?.disconnect()
        }

        val isCancelled: Boolean get() = job?.isCancelled == true

        fun ensureActive() {
            job?.ensureActive()
            checkProgress(tracker?.check(System.currentTimeMillis()))
        }

        fun onBytes(count: Int) {
            job?.ensureActive()
            checkProgress(tracker?.onBytes(count, System.currentTimeMillis()))
        }

        private fun checkProgress(state: DownloadProgressState?) {
            when (state) {
                DownloadProgressState.STALLED -> throw UpdateException(
                    UpdateErrorKind.NETWORK,
                    "Download stalled and was stopped.",
                )
                DownloadProgressState.DEADLINE_EXCEEDED -> throw UpdateException(
                    UpdateErrorKind.NETWORK,
                    "Download took too long and was stopped.",
                )
                else -> Unit
            }
        }
    }

    private fun downloadVerified(
        context: Context,
        update: UpdateInfo,
        onProgress: (Float) -> Unit,
        session: DownloadSession,
    ): File {
        val apkName = UpdateLogic.sanitizeApkName(update.apkName)
            ?: throw UpdateException(UpdateErrorKind.INVALID_ASSET, "Invalid APK name.")
        if (!UpdateLogic.isAllowedAssetUrl(update.apkUrl)) {
            throw UpdateException(UpdateErrorKind.INVALID_ASSET, "Invalid APK download URL.")
        }
        val expectedSha256 = resolveExpectedChecksum(update, apkName, session)

        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(directory, apkName)
        val part = File(directory, "$apkName.part")
        part.delete()
        try {
            session.start(DOWNLOAD_DEADLINE_MILLIS)
            val connection = openValidated(update.apkUrl, session = session)
            try {
                val total = connection.contentLengthLong
                if (total > MAX_APK_BYTES) {
                    throw UpdateException(UpdateErrorKind.INVALID_ASSET, "Update APK is too large.")
                }
                var downloaded = 0L
                connection.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            session.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            session.onBytes(read)
                            downloaded += read
                            if (downloaded > MAX_APK_BYTES) {
                                throw UpdateException(
                                    UpdateErrorKind.INVALID_ASSET,
                                    "Update APK is too large.",
                                )
                            }
                            output.write(buffer, 0, read)
                            if (total > 0) {
                                onProgress((downloaded.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                        output.flush()
                    }
                }
                if (total > 0 && downloaded != total) {
                    throw UpdateException(
                        UpdateErrorKind.NETWORK,
                        "Download ended early ($downloaded of $total bytes).",
                    )
                }
                if (downloaded == 0L) {
                    throw UpdateException(UpdateErrorKind.NETWORK, "Download was empty.")
                }
            } finally {
                connection.disconnect()
                session.unregister(connection)
            }
            session.ensureActive()

            if (!UpdateLogic.verifyChecksum(part, expectedSha256)) {
                throw UpdateException(
                    UpdateErrorKind.CHECKSUM,
                    "Checksum mismatch. The download was discarded.",
                )
            }
            verifyPackage(context, part, update)

            target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            // Record the verified digest next to the APK so the
            // installer path can re-verify the exact file it hands
            // over, even if the staged file changed in between.
            UpdateLogic.checksumSidecar(target).writeText(expectedSha256 + "\n")
            session.ensureActive()
            onProgress(1f)
            return target
        } catch (error: CancellationException) {
            part.delete()
            throw error
        } catch (error: UpdateException) {
            part.delete()
            if (session.isCancelled) throw CancellationException()
            throw error
        } catch (error: IOException) {
            part.delete()
            if (session.isCancelled) throw CancellationException()
            throw UpdateException(UpdateErrorKind.NETWORK, "Download failed: ${error.message}", error)
        }
    }

    private fun resolveExpectedChecksum(
        update: UpdateInfo,
        apkName: String,
        session: DownloadSession,
    ): String {
        var fromFile: String? = null
        update.checksumUrl?.let { url ->
            if (!UpdateLogic.isAllowedAssetUrl(url)) {
                throw UpdateException(UpdateErrorKind.INVALID_ASSET, "Invalid checksum URL.")
            }
            session.start(CHECKSUM_DEADLINE_MILLIS)
            val connection = openValidated(url, session = session)
            val text = try {
                readLimited(connection, MAX_CHECKSUM_BYTES, session)
            } finally {
                connection.disconnect()
                session.unregister(connection)
            }
            fromFile = UpdateLogic.parseSha256Sums(text)[apkName]
                ?: throw UpdateException(
                    UpdateErrorKind.CHECKSUM,
                    "SHA256SUMS.txt has no entry for $apkName.",
                )
        }
        val digest = UpdateLogic.parseDigest(update.expectedSha256)
            ?: update.expectedSha256?.lowercase()?.takeIf { it.length == 64 }
        if (fromFile != null && digest != null && fromFile != digest) {
            throw UpdateException(UpdateErrorKind.CHECKSUM, "Release checksums disagree.")
        }
        return fromFile ?: digest ?: throw UpdateException(
            UpdateErrorKind.CHECKSUM,
            "No checksum available for this update.",
        )
    }

    /** The staged APK must be this app, at the release version, same signer. */
    private fun verifyPackage(context: Context, apk: File, update: UpdateInfo) {
        val archive = verifyInstallable(context, apk)
        val archiveVersion = archive.versionName.orEmpty()
        if (UpdateLogic.compareVersions(archiveVersion, update.version) != 0) {
            throw UpdateException(
                UpdateErrorKind.PACKAGE,
                "Update version $archiveVersion does not match release ${update.version}.",
            )
        }
    }

    /**
     * The APK must be this app, signed with the installed app's key, and
     * carry a strictly higher version code than the installed app, so a
     * stale or downgraded APK is never handed to the installer.
     */
    private fun verifyInstallable(
        context: Context,
        apk: File,
    ): android.content.pm.PackageInfo {
        val packageManager = context.packageManager
        val archive = archivePackageInfo(packageManager, apk)
            ?: throw UpdateException(UpdateErrorKind.PACKAGE, "Downloaded file is not a valid APK.")
        if (archive.packageName != context.packageName) {
            throw UpdateException(
                UpdateErrorKind.PACKAGE,
                "Update package does not match Cassandra.",
            )
        }
        val installed = installedPackageInfo(packageManager, context.packageName)
            ?: throw UpdateException(
                UpdateErrorKind.PACKAGE,
                "Could not read the installed app.",
            )
        if (!UpdateLogic.isVersionCodeUpgrade(
                versionCode(archive),
                versionCode(installed),
            )
        ) {
            throw UpdateException(
                UpdateErrorKind.PACKAGE,
                "Update is not newer than the installed app.",
            )
        }
        val archiveSigners = signerDigests(archive)
        val installedSigners = signerDigests(installed)
        if (archiveSigners.isEmpty() || installedSigners.isEmpty() ||
            archiveSigners.intersect(installedSigners).isEmpty()
        ) {
            throw UpdateException(
                UpdateErrorKind.PACKAGE,
                "Update is signed with a different key than the installed app.",
            )
        }
        return archive
    }

    private fun versionCode(info: android.content.pm.PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    private fun archivePackageInfo(
        packageManager: PackageManager,
        apk: File,
    ): android.content.pm.PackageInfo? {
        val flags = signingFlags()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageArchiveInfo(
                apk.absolutePath,
                PackageManager.PackageInfoFlags.of(flags.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
        }
    }

    private fun installedPackageInfo(
        packageManager: PackageManager,
        packageName: String,
    ): android.content.pm.PackageInfo? {
        val flags = signingFlags()
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(flags.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, flags)
            }
        }.getOrNull()
    }

    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    private fun signerDigests(info: android.content.pm.PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.toList().orEmpty()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.toList().orEmpty()
        }
        return signatures.map { signature ->
            sha256Hex(signature.toByteArray())
        }.toSet()
    }

    /**
     * Opens [url] following redirects manually so every hop stays on HTTPS
     * and an allowed GitHub host, and the final status must be 200.
     */
    private fun openValidated(
        url: String,
        apiRequest: Boolean = false,
        session: DownloadSession? = null,
        noCache: Boolean = false,
    ): HttpURLConnection {
        var current = url
        repeat(MAX_REDIRECTS + 1) { hop ->
            session?.ensureActive()
            val allowed = if (apiRequest && hop == 0) {
                current == RELEASES_URL ||
                    current.startsWith("$RELEASES_URL&_=")
            } else if (hop == 0) {
                UpdateLogic.isAllowedAssetUrl(current)
            } else {
                UpdateLogic.isAllowedRedirectUrl(current)
            }
            if (!allowed) {
                throw UpdateException(UpdateErrorKind.INVALID_ASSET, "Blocked download URL.")
            }
            val connection = try {
                URL(current).openConnection() as HttpURLConnection
            } catch (error: IOException) {
                throw UpdateException(UpdateErrorKind.NETWORK, "Could not connect.", error)
            }
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            session?.register(connection)
            connection.setRequestProperty("User-Agent", "Cassandra")
            if (noCache) {
                connection.useCaches = false
                connection.setRequestProperty("Cache-Control", "no-cache")
                connection.setRequestProperty("Pragma", "no-cache")
            }
            if (apiRequest) {
                connection.setRequestProperty("Accept", "application/vnd.github+json")
            }
            val status = try {
                connection.responseCode
            } catch (error: IOException) {
                connection.disconnect()
                session?.unregister(connection)
                if (session?.isCancelled == true) throw CancellationException()
                throw UpdateException(UpdateErrorKind.NETWORK, "Could not connect.", error)
            }
            when {
                status == HttpURLConnection.HTTP_OK -> return connection
                status in REDIRECT_STATUSES -> {
                    val location = connection.getHeaderField("Location")
                    connection.disconnect()
                    session?.unregister(connection)
                    if (location.isNullOrBlank() || hop == MAX_REDIRECTS) {
                        throw UpdateException(
                            UpdateErrorKind.HTTP,
                            "Download redirect failed (HTTP $status).",
                        )
                    }
                    current = runCatching { URI(current).resolve(location).toString() }
                        .getOrElse {
                            throw UpdateException(
                                UpdateErrorKind.INVALID_ASSET,
                                "Invalid download redirect.",
                            )
                        }
                }
                else -> {
                    connection.disconnect()
                    session?.unregister(connection)
                    throw UpdateException(
                        UpdateErrorKind.HTTP,
                        "Download failed (HTTP $status).",
                    )
                }
            }
        }
        throw UpdateException(UpdateErrorKind.HTTP, "Too many download redirects.")
    }

    private fun readLimited(
        connection: HttpURLConnection,
        maxBytes: Long,
        session: DownloadSession? = null,
    ): String {
        val declared = connection.contentLengthLong
        if (declared > maxBytes) {
            throw UpdateException(UpdateErrorKind.INVALID_ASSET, "Response is too large.")
        }
        val bytes = connection.inputStream.use { input ->
            BoundedHttp.readBounded(
                input,
                maxBytes,
                beforeRead = { session?.ensureActive() },
                onBytes = { read -> session?.onBytes(read) },
            )
        } ?: throw UpdateException(
            UpdateErrorKind.INVALID_ASSET,
            "Response is too large.",
        )
        return bytes.toString(Charsets.UTF_8)
    }

    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            "package:${context.packageName}".toUri(),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun installIntent(context: Context, apk: File): Intent {
        require(apk.isFile) { "Update APK is missing." }
        val sidecarVerdict = UpdateLogic.verifyChecksumSidecar(apk)
        val appLastUpdate = runCatching {
            context.packageManager
                .getPackageInfo(context.packageName, 0)
                .lastUpdateTime
        }.getOrDefault(0L)
        if (sidecarVerdict == false ||
            (sidecarVerdict == null &&
                UpdateLogic.sidecarRequired(apk.lastModified(), appLastUpdate))
        ) {
            throw UpdateException(
                UpdateErrorKind.CHECKSUM,
                "Update checksum mismatch. Download the update again.",
            )
        }
        verifyInstallable(context, apk)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
}
