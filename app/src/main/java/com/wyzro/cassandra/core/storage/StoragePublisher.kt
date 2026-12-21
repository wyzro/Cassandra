package com.wyzro.cassandra.core.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException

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

    fun outputTemplate(taskId: String, filenameTemplate: String): String {
        val safeTemplate = filenameTemplate
            .trim()
            .ifBlank { "%(title).180B [%(id)s].%(ext)s" }
            .replace('\\', '/')
            .trimStart('/')
        require(!safeTemplate.contains("../")) { "Filename template cannot leave the download directory." }
        return File(taskDirectory(taskId), safeTemplate).absolutePath
    }

    fun archiveFile(): File {
        return File(appContext.noBackupFilesDir, "download-archive.txt").apply {
            parentFile?.mkdirs()
            if (!exists()) createNewFile()
        }
    }

    suspend fun publish(
        taskId: String,
        outputPaths: List<String>,
        destinationUri: String,
    ): List<PublishedFile> = withContext(Dispatchers.IO) {
        val root = taskDirectory(taskId)
        val files = collectFiles(root, outputPaths)
        if (files.isEmpty()) {
            throw IOException("The download finished without producing a file.")
        }
        files.map { file ->
            val relativePath = file.relativeTo(root).path
            if (destinationUri.isBlank()) {
                publishToDownloads(file, relativePath)
            } else {
                publishToTree(file, relativePath, Uri.parse(destinationUri))
            }
        }
    }

    suspend fun deleteTaskFiles(taskId: String) = withContext(Dispatchers.IO) {
        taskDirectory(taskId).deleteRecursively()
    }

    fun availableBytes(): Long {
        val directory = appContext.getExternalFilesDir(null) ?: appContext.filesDir
        return directory.usableSpace
    }

    private fun collectFiles(root: File, outputPaths: List<String>): List<File> {
        val explicit = outputPaths
            .map { File(it) }
            .filter { it.exists() && it.isFile && it.length() > 0 }
        val discovered = root.walkTopDown()
            .filter { it.isFile && it.length() > 0 }
            .filterNot { file ->
                file.name.endsWith(".part") ||
                    file.name.endsWith(".aria2") ||
                    file.name.endsWith(".ytdl") ||
                    file.name.endsWith(".temp")
            }
            .toList()
        return (explicit + discovered)
            .distinctBy { it.absolutePath }
            .sortedWith(
                compareByDescending<File> { mediaPriority(it) }
                    .thenByDescending { it.length() },
            )
    }

    private fun mediaPriority(file: File): Int {
        return when (file.extension.lowercase()) {
            "mp4", "mkv", "webm", "mov", "m4v" -> 4
            "m4a", "mp3", "opus", "ogg", "flac", "wav" -> 3
            "srt", "vtt", "ass", "ssa" -> 2
            "jpg", "jpeg", "png", "webp" -> 1
            else -> 0
        }
    }

    private fun publishToDownloads(file: File, relativePath: String): PublishedFile {
        val mimeType = mimeType(file)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val destinationRoot = File(
                appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                "Cassandra",
            )
            val destination = File(destinationRoot, relativePath)
            destination.parentFile?.mkdirs()
            val unique = uniqueFile(destination)
            file.inputStream().use { input ->
                unique.outputStream().use { output -> input.copyTo(output) }
            }
            verifySize(file, unique.length())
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
            resolver.openOutputStream(uri, "w")?.use { output ->
                FileInputStream(file).use { input -> input.copyTo(output) }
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

    private fun publishToTree(file: File, relativePath: String, treeUri: Uri): PublishedFile {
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
        appContext.contentResolver.openOutputStream(document.uri, "w")?.use { output ->
            FileInputStream(file).use { input -> input.copyTo(output) }
        } ?: throw IOException("Could not open the destination file.")
        verifySize(file, document.length())
        return PublishedFile(document.uri, document.name ?: file.name, mimeType, file.length())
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
                else -> "application/octet-stream"
            }
    }
}
