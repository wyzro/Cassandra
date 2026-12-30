package com.wyzro.cassandra.core.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

sealed interface PublishedState {
    /** Present; size is null when the provider cannot report it. */
    data class Exists(val sizeBytes: Long?) : PublishedState
    data object Missing : PublishedState
    data object Unknown : PublishedState
}

data class PublishedFile(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
)

class StoragePublisher(private val context: Context) {
    private val appContext = context.applicationContext

    fun taskDirectory(taskId: String): File {
        return File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "downloads/$taskId")
            .apply { mkdirs() }
    }

    /**
     * Measured free bytes on the volume downloads are staged on, or
     * null when the platform cannot report it. Callers treat null as
     * unknown and never block on it.
     */
    fun availableBytes(): Long? = runCatching {
        val root = appContext.getExternalFilesDir(null) ?: appContext.filesDir
        val stats = StatFs(root.absolutePath)
        // A volume reporting zero total capacity was not measured at
        // all; that is unknown free space, not a full disk. A real
        // full volume still reports its capacity with zero available.
        if (stats.totalBytes <= 0) null else stats.availableBytes
    }.getOrNull()?.takeIf { it >= 0 }

    /**
     * Whether the destination can be written now: the default
     * download folder needs staging storage, a chosen folder must
     * still exist as a writable directory. Null means the folder
     * could not be probed, which callers treat as unknown rather
     * than unavailable.
     */
    fun destinationWritable(destinationUri: String): Boolean? {
        if (destinationUri.isBlank()) {
            val root = appContext.getExternalFilesDir(null)
                ?: appContext.filesDir
            return root.exists() || root.mkdirs()
        }
        return runCatching {
            val root = DocumentFile.fromTreeUri(
                appContext,
                destinationUri.toUri(),
            ) ?: return@runCatching false
            root.exists() && root.isDirectory && root.canWrite()
        }.getOrNull()
    }

    fun outputTemplate(taskId: String, filenameTemplate: String): String {
        val safeTemplate = filenameTemplate
            .trim()
            .ifBlank { "%(title).180B [%(id)s].%(ext)s" }
            .replace('\\', '/')
            .trimStart('/')
        require(!safeTemplate.contains("../")) { "Filename template cannot leave the download directory." }
        return File(taskDirectory(taskId), safeTemplate).absolutePath
    }

    /**
     * Legacy yt-dlp archive file from before the Room archive became the
     * single owner. Never created here; callers reconcile its entries
     * into Room once and delete it.
     */
    fun legacyArchiveFile(): File =
        File(appContext.noBackupFilesDir, "download-archive.txt")

    /**
     * Publishes every produced file exactly once. A manifest in the task
     * directory records each destination before its copy starts and
     * marks it complete when the copy lands: a retry after a partial
     * failure adopts completed files instead of duplicating them,
     * removes partial copies left by process death mid-copy, and files
     * published by a failed attempt are rolled back (or kept in the
     * manifest when rollback itself fails, so the retry still adopts
     * rather than duplicates).
     */
    suspend fun publish(
        taskId: String,
        outputPaths: List<String>,
        destinationUri: String,
    ): List<PublishedFile> = withContext(Dispatchers.IO) {
        // Copies run in blocking streams; checking the job between
        // chunks lets pause/cancel abort a large publish instead of
        // waiting for the whole file. The manifest rollback removes
        // the partial destination.
        val job = currentCoroutineContext()[Job]
        val checkActive = { job?.ensureActive() ?: Unit }
        val root = taskDirectory(taskId)
        val files = collectPublishFiles(root, outputPaths)
        if (files.isEmpty()) {
            throw IOException("The download finished without producing a file.")
        }
        publishWithManifest(
            root = root,
            files = files,
            publishOne = { file, relativePath, onCreated ->
                if (destinationUri.isBlank()) {
                    publishToDownloads(file, relativePath, onCreated, checkActive)
                } else {
                    publishToTree(file, relativePath, destinationUri.toUri(), onCreated, checkActive)
                }
            },
            deleteOne = { published -> deletePublished(published.uri) },
            existsOne = { published -> !publishedGone(published.uri) },
        )
    }

    private fun deletePublished(uri: Uri): Boolean = runCatching {
        when (uri.scheme) {
            // Document URIs from a chosen folder reject
            // ContentResolver.delete; they delete through
            // DocumentsContract instead.
            "content" -> if (DocumentsContract.isDocumentUri(appContext, uri)) {
                DocumentsContract.deleteDocument(appContext.contentResolver, uri)
            } else {
                appContext.contentResolver.delete(uri, null, null) > 0
            }
            "file" -> uri.path?.let { File(it).delete() } ?: false
            else -> false
        }
    }.getOrDefault(false)

    /**
     * Only a proven absence counts as gone: a revoked permission or a
     * provider that cannot report a size leaves the destination
     * tracked instead of orphaning a file that may still exist.
     */
    private fun publishedGone(uri: Uri): Boolean =
        publishedState(uri) == PublishedState.Missing

    /**
     * Deletes committed published files. A file that is already gone
     * counts as deleted; returns false when any destination still
     * exists after its delete attempt, so the caller can keep the
     * record that tracks it instead of orphaning the file.
     */
    suspend fun deletePublishedFiles(uris: List<Uri>): Boolean =
        withContext(Dispatchers.IO) {
            uris.map { uri -> deletePublished(uri) || publishedGone(uri) }
                .all { it }
        }

    suspend fun deleteTaskFiles(taskId: String) = withContext(Dispatchers.IO) {
        taskDirectory(taskId).deleteRecursively()
    }

    /**
     * State of a published file. Only a proven absence counts as
     * missing: a revoked permission or a provider that cannot report
     * a size must never make an existing file vanish from totals.
     */
    fun publishedState(uri: Uri): PublishedState = try {
        when (uri.scheme) {
            "content" -> {
                val descriptor = appContext.contentResolver
                    .openFileDescriptor(uri, "r")
                if (descriptor == null) {
                    PublishedState.Unknown
                } else {
                    descriptor.use {
                        PublishedState.Exists(
                            it.statSize.takeIf { size -> size >= 0 },
                        )
                    }
                }
            }
            "file" -> {
                val file = uri.path?.let { File(it) }
                when {
                    file == null -> PublishedState.Unknown
                    file.exists() -> PublishedState.Exists(file.length())
                    else -> PublishedState.Missing
                }
            }
            else -> PublishedState.Unknown
        }
    } catch (_: java.io.FileNotFoundException) {
        PublishedState.Missing
    } catch (_: Exception) {
        PublishedState.Unknown
    }

    /**
     * Bytes held by partial files in the task directory. Bounded:
     * at most [MAX_PARTIAL_ENTRIES] entries are summed, and the
     * publish manifest never counts as download data.
     */
    fun partialBytes(taskId: String): Long {
        val root = File(
            appContext.getExternalFilesDir(null) ?: appContext.filesDir,
            "downloads/$taskId",
        )
        if (!root.isDirectory) return 0
        var total = 0L
        var seen = 0
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty() && seen < MAX_PARTIAL_ENTRIES) {
            val file = stack.removeLast()
            val children = file.listFiles() ?: continue
            for (child in children) {
                if (seen >= MAX_PARTIAL_ENTRIES) break
                seen++
                when {
                    child.isDirectory -> stack.add(child)
                    !child.name.startsWith(PUBLISH_MANIFEST_NAME) -> total += child.length()
                }
            }
        }
        return total
    }

    /**
     * Deletes files published for [taskId] whose completion never
     * committed, and drops their manifest rows. Rows whose deletion
     * fails stay in the manifest so a later cancel or remove can retry
     * instead of losing track of the destination.
     */
    suspend fun rollbackPublished(
        taskId: String,
        published: List<PublishedFile>,
    ): Boolean = withContext(Dispatchers.IO) {
        val root = taskDirectory(taskId)
        val manifestFile = File(root, PUBLISH_MANIFEST_NAME)
        val entries = PublishManifest.load(manifestFile)
        val deletedUris = mutableSetOf<String>()
        for (file in published.asReversed()) {
            if (deletePublished(file.uri) || publishedGone(file.uri)) {
                deletedUris += file.uri.toString()
            }
        }
        if (deletedUris.isNotEmpty()) {
            entries.removeAll { it.uri in deletedUris }
            PublishManifest.save(manifestFile, entries)
        }
        deletedUris.size == published.size
    }

    /** Rolls back every destination recorded in the task manifest. */
    suspend fun rollbackManifest(taskId: String): Boolean =
        withContext(Dispatchers.IO) {
            val root = taskDirectory(taskId)
            val manifestFile = File(root, PUBLISH_MANIFEST_NAME)
            val entries = PublishManifest.load(manifestFile)
            if (entries.isEmpty()) return@withContext true
            val remaining = entries.filter { entry ->
                val uri = entry.uri.toUri()
                !deletePublished(uri) && !publishedGone(uri)
            }
            PublishManifest.save(manifestFile, remaining)
            remaining.isEmpty()
        }

    private fun publishToDownloads(
        file: File,
        relativePath: String,
        onCreated: (PublishedFile) -> Unit,
        checkActive: () -> Unit,
    ): PublishedFile {
        val mimeType = mimeType(file)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // Derive the destination from the external files root so it
            // always sits under the FileProvider external-files-path
            // root declared for legacy downloads.
            val externalFiles = ContextCompat
                .getExternalFilesDirs(appContext, null)
                .firstOrNull()
                ?: throw IOException("External storage is unavailable.")
            val destinationRoot = File(
                externalFiles,
                "${Environment.DIRECTORY_DOWNLOADS}/Cassandra",
            )
            val destination = File(destinationRoot, relativePath)
            destination.parentFile?.mkdirs()
            val unique = uniqueFile(destination)
            try {
                onCreated(
                    PublishedFile(
                        uri = FileProvider.getUriForFile(
                            appContext,
                            "${appContext.packageName}.fileprovider",
                            unique,
                        ),
                        name = unique.name,
                        mimeType = mimeType,
                        sizeBytes = file.length(),
                    ),
                )
                file.inputStream().use { input ->
                    unique.outputStream().use { output -> copyChunked(input, output, checkActive) }
                }
                verifySize(file, unique.length())
            } catch (error: Throwable) {
                unique.delete()
                throw error
            }
            return PublishedFile(
                uri = FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.fileprovider",
                    unique,
                ),
                name = unique.name,
                mimeType = mimeType,
                sizeBytes = unique.length(),
            )
        }

        val parentPath = relativePath.substringBeforeLast('/', "")
        val relativeMediaPath = buildString {
            append(Environment.DIRECTORY_DOWNLOADS)
            append("/Cassandra")
            if (parentPath.isNotBlank()) {
                append('/')
                append(parentPath)
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeMediaPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = appContext.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create the destination file.")
        try {
            onCreated(PublishedFile(uri, file.name, mimeType, file.length()))
            resolver.openOutputStream(uri, "w")?.use { output ->
                FileInputStream(file).use { input -> copyChunked(input, output, checkActive) }
            } ?: throw IOException("Could not open the destination file.")
            val publishedSize = resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1
            verifySize(file, publishedSize)
            val completeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, completeValues, null, null)
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            throw error
        }
        return PublishedFile(uri, file.name, mimeType, file.length())
    }

    private fun publishToTree(
        file: File,
        relativePath: String,
        treeUri: Uri,
        onCreated: (PublishedFile) -> Unit,
        checkActive: () -> Unit,
    ): PublishedFile {
        val root = DocumentFile.fromTreeUri(appContext, treeUri)
            ?: throw IOException("The selected destination folder is unavailable.")
        if (!root.canWrite()) {
            throw IOException("Cassandra no longer has permission to write to the selected folder.")
        }
        val parts = relativePath.split('/').filter { it.isNotBlank() }
        var directory = root
        parts.dropLast(1).forEach { part ->
            directory = directory.findFile(part)?.takeIf { it.isDirectory }
                ?: directory.createDirectory(part)
                ?: throw IOException("Could not create folder $part in the destination.")
        }
        val mimeType = mimeType(file)
        val document = createUniqueDocument(directory, file.name, mimeType)
        try {
            onCreated(
                PublishedFile(
                    document.uri,
                    document.name ?: file.name,
                    mimeType,
                    file.length(),
                ),
            )
            appContext.contentResolver.openOutputStream(document.uri, "w")?.use { output ->
                FileInputStream(file).use { input -> copyChunked(input, output, checkActive) }
            } ?: throw IOException("Could not open the destination file.")
            verifySize(file, document.length())
        } catch (error: Throwable) {
            runCatching { document.delete() }
            throw error
        }
        return PublishedFile(document.uri, document.name ?: file.name, mimeType, file.length())
    }

    private fun copyChunked(
        input: InputStream,
        output: OutputStream,
        checkActive: () -> Unit,
    ) {
        val buffer = ByteArray(256 * 1024)
        while (true) {
            checkActive()
            val read = input.read(buffer)
            if (read < 0) break
            if (read > 0) output.write(buffer, 0, read)
        }
        output.flush()
    }

    private fun createUniqueDocument(
        directory: DocumentFile,
        name: String,
        mimeType: String,
    ): DocumentFile {
        if (directory.findFile(name) == null) {
            return directory.createFile(mimeType, name)
                ?: throw IOException("Could not create $name in the destination.")
        }
        val base = name.substringBeforeLast('.', name)
        val extension = name.substringAfterLast('.', "")
        for (index in 1..999) {
            val candidate = if (extension.isBlank()) {
                "$base ($index)"
            } else {
                "$base ($index).$extension"
            }
            if (directory.findFile(candidate) == null) {
                return directory.createFile(mimeType, candidate)
                    ?: throw IOException("Could not create $candidate in the destination.")
            }
        }
        throw IOException("Too many files already exist with the name $name.")
    }

    private fun uniqueFile(file: File): File {
        if (!file.exists()) return file
        val base = file.nameWithoutExtension
        val extension = file.extension
        for (index in 1..999) {
            val candidate = File(
                file.parentFile,
                if (extension.isBlank()) "$base ($index)" else "$base ($index).$extension",
            )
            if (!candidate.exists()) return candidate
        }
        throw IOException("Too many files already exist with the name ${file.name}.")
    }

    private fun verifySize(source: File, publishedSize: Long) {
        if (publishedSize >= 0 && publishedSize != source.length()) {
            throw IOException("Published file size does not match the downloaded file.")
        }
    }

    private fun mimeType(file: File): String {
        val extension = file.extension.lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: when (extension) {
                "mkv" -> "video/x-matroska"
                "opus" -> "audio/opus"
                "srt" -> "application/x-subrip"
                "vtt" -> "text/vtt"
                "ass", "ssa" -> "text/x-ssa"
                "lrc" -> "text/plain"
                else -> "application/octet-stream"
            }
    }
}

internal const val PUBLISH_MANIFEST_NAME = ".cassandra-publish-manifest"

private const val MAX_PARTIAL_ENTRIES = 256

private val partialSuffixes = listOf(".part", ".aria2", ".ytdl", ".temp")

/**
 * Files eligible for publishing. Explicit paths reported by the engine
 * are accepted only when their canonical path stays inside the task
 * root, so a crafted output template cannot pull unrelated app-readable
 * files into the destination.
 */
fun collectPublishFiles(root: File, outputPaths: List<String>): List<File> {
    val canonicalRoot = root.canonicalFile
    val explicit = outputPaths
        .map { File(it).canonicalFile }
        .filter { file ->
            file.isFile && file.length() > 0 &&
                file.path.startsWith(canonicalRoot.path + File.separator)
        }
    val discovered = canonicalRoot.walkTopDown()
        .filter { it.isFile && it.length() > 0 }
        .filterNot { file ->
            file.name.startsWith(PUBLISH_MANIFEST_NAME) ||
                file.name.startsWith(".cassandra-") ||
                partialSuffixes.any { file.name.endsWith(it) }
        }
        .map { it.canonicalFile }
        .toList()
    return (explicit + discovered)
        .distinctBy { it.path }
        .sortedWith(
            compareByDescending<File> { mediaPriorityOf(it) }
                .thenByDescending { it.length() },
        )
}

internal fun mediaPriorityOf(file: File): Int =
    when (file.extension.lowercase()) {
        "mp4", "mkv", "webm", "mov", "m4v" -> 4
        "m4a", "mp3", "opus", "ogg", "flac", "wav" -> 3
        "srt", "vtt", "ass", "ssa", "lrc" -> 2
        "jpg", "jpeg", "png", "webp" -> 1
        else -> 0
    }

/**
 * One manifest row: a destination created for a source file. Rows are
 * written with [complete] false before the copy starts and flipped to
 * true when it lands, so a partial copy left by process death is
 * distinguishable from a finished publish and never adopted as one.
 */
internal data class PublishManifestEntry(
    val relativePath: String,
    val sizeBytes: Long,
    val uri: String,
    val name: String,
    val mimeType: String,
    val complete: Boolean = true,
)

internal object PublishManifest {
    fun load(file: File): MutableList<PublishManifestEntry> {
        if (!file.isFile) return mutableListOf()
        return file.readLines().mapNotNull { line ->
            val parts = line.split('\t')
            // Rows written before the intent flag existed have five
            // fields and always describe a completed publish.
            if (parts.size !in 5..6) return@mapNotNull null
            runCatching {
                PublishManifestEntry(
                    relativePath = decode(parts[0]),
                    sizeBytes = parts[1].toLong(),
                    uri = decode(parts[2]),
                    name = decode(parts[3]),
                    mimeType = decode(parts[4]),
                    complete = parts.getOrNull(5) != "0",
                )
            }.getOrNull()
        }.toMutableList()
    }

    /** Atomic replace via a sibling temp file and rename. */
    fun save(file: File, entries: List<PublishManifestEntry>) {
        if (entries.isEmpty()) {
            file.delete()
            return
        }
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(
            entries.joinToString("\n") { entry ->
                listOf(
                    encode(entry.relativePath),
                    entry.sizeBytes.toString(),
                    encode(entry.uri),
                    encode(entry.name),
                    encode(entry.mimeType),
                    if (entry.complete) "1" else "0",
                ).joinToString("\t")
            } + "\n",
        )
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }

    private fun encode(value: String): String =
        android.util.Base64.encodeToString(
            value.toByteArray(Charsets.UTF_8),
            android.util.Base64.URL_SAFE or
                android.util.Base64.NO_WRAP or
                android.util.Base64.NO_PADDING,
        )

    private fun decode(value: String): String =
        android.util.Base64.decode(value, android.util.Base64.URL_SAFE)
            .toString(Charsets.UTF_8)
}

/**
 * Idempotent publish core, separated from Android storage so partial
 * failure, rollback, and adoption are unit-testable.
 *
 * [publishOne] must invoke its callback with the created destination
 * before copying any bytes into it. The callback records an intent row
 * in the manifest, so if the process dies mid-copy the next attempt
 * finds the partial destination, deletes it, and publishes again
 * instead of leaving an orphan or adopting a truncated file. Only
 * rows marked complete after a successful copy are adopted.
 */
fun publishWithManifest(
    root: File,
    files: List<File>,
    publishOne: (File, String, (PublishedFile) -> Unit) -> PublishedFile,
    deleteOne: (PublishedFile) -> Boolean,
    existsOne: (PublishedFile) -> Boolean,
): List<PublishedFile> {
    val manifestFile = File(root, PUBLISH_MANIFEST_NAME)
    val entries = PublishManifest.load(manifestFile)
    val published = mutableListOf<PublishedFile>()
    val publishedThisAttempt = mutableListOf<Pair<PublishManifestEntry, PublishedFile>>()
    var currentIntent: Pair<PublishManifestEntry, PublishedFile>? = null
    try {
        for (file in files) {
            val relativePath = file.relativeTo(root.canonicalFile).path
            val existing = entries.firstOrNull { it.relativePath == relativePath }
            if (existing != null) {
                val recorded = PublishedFile(
                    uri = existing.uri.toUri(),
                    name = existing.name,
                    mimeType = existing.mimeType,
                    sizeBytes = existing.sizeBytes,
                )
                if (existing.complete &&
                    existing.sizeBytes == file.length() &&
                    existsOne(recorded)
                ) {
                    published += recorded
                    continue
                }
                // An intent row, a size mismatch, or a vanished
                // destination: the recorded file is not a completed
                // publish of this source. Remove it before publishing
                // again so no partial copy is left behind; if it cannot
                // be removed, fail instead of piling up duplicates.
                if (!deleteOne(recorded) && existsOne(recorded)) {
                    throw IOException(
                        "A previous publish attempt left a partial file " +
                            "that could not be removed: ${existing.name}",
                    )
                }
                entries.remove(existing)
                PublishManifest.save(manifestFile, entries)
            }
            val result = publishOne(file, relativePath) { created ->
                val intent = PublishManifestEntry(
                    relativePath = relativePath,
                    sizeBytes = file.length(),
                    uri = created.uri.toString(),
                    name = created.name,
                    mimeType = created.mimeType,
                    complete = false,
                )
                currentIntent = intent to created
                entries.removeAll { it.relativePath == relativePath }
                entries += intent
                PublishManifest.save(manifestFile, entries)
            }
            val entry = PublishManifestEntry(
                relativePath = relativePath,
                sizeBytes = file.length(),
                uri = result.uri.toString(),
                name = result.name,
                mimeType = result.mimeType,
            )
            entries.removeAll { it.relativePath == relativePath }
            entries += entry
            PublishManifest.save(manifestFile, entries)
            currentIntent = null
            published += result
            publishedThisAttempt += entry to result
        }
        return published
    } catch (error: Throwable) {
        // Roll back this attempt's files, including a destination whose
        // copy never finished. Entries whose rollback fails stay in the
        // manifest so a retry adopts completed files and removes
        // partial ones instead of publishing duplicates; adopted
        // earlier files are untouched.
        currentIntent?.let { (entry, created) ->
            if (deleteOne(created) || !existsOne(created)) {
                entries.remove(entry)
            }
        }
        for ((entry, result) in publishedThisAttempt.asReversed()) {
            if (deleteOne(result)) entries.remove(entry)
        }
        runCatching { PublishManifest.save(manifestFile, entries) }
        throw error
    }
}
