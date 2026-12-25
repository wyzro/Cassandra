package com.wyzro.cassandra.core.engine

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

/**
 * Replaces a finished download with its post-processed copy, which is
 * already beside the original, without truncating the original. A
 * rename is tried first; when the filesystem refuses it, the original
 * is moved aside and deleted only after the replacement is in place
 * and verified, so any failure can put the original back. Returns
 * false instead of throwing, leaving the original in place.
 */
internal object AtomicFileReplace {

    fun replace(replacement: File, original: File): Boolean = replace(
        replacement,
        original,
        rename = { from, to -> from.renameTo(to) },
        copy = ::copyFile,
    )

    internal fun replace(
        replacement: File,
        original: File,
        rename: (File, File) -> Boolean,
        copy: (File, File) -> Unit,
    ): Boolean {
        if (!replacement.isFile) return false
        if (original.exists() && !original.isFile) return false
        val directory = original.absoluteFile.parentFile ?: return false
        if (isSameFile(replacement, original)) return true
        val expectedLength = replacement.length()

        if (renameSafely(rename, replacement, original) &&
            isVerified(original, expectedLength)
        ) {
            return true
        }
        if (!replacement.isFile) return false

        if (!original.exists()) {
            val placed = copyViaTemp(
                replacement, original, directory, expectedLength, rename, copy,
            )
            if (!placed) {
                if (original.exists() && !isVerified(original, expectedLength)) {
                    original.delete()
                }
                return false
            }
            replacement.delete()
            return true
        }

        val backup = File(directory, ".cassandra-backup-${UUID.randomUUID()}")
        if (!renameSafely(rename, original, backup)) {
            if (!original.exists()) {
                restoreBackup(backup, original, directory, rename, copy)
            }
            return false
        }

        val placed = try {
            (renameSafely(rename, replacement, original) &&
                isVerified(original, expectedLength)) ||
                (replacement.isFile && copyViaTemp(
                    replacement, original, directory, expectedLength, rename, copy,
                ))
        } catch (error: Exception) {
            false
        }
        if (placed) {
            replacement.delete()
            backup.delete()
            return true
        }

        // Anything at the original path now is a partial replacement;
        // the untouched original is in the backup.
        if (original.exists()) original.delete()
        restoreBackup(backup, original, directory, rename, copy)
        return false
    }

    /**
     * Copies [source] to a temporary sibling, verifies its length, and
     * renames it onto [destination]. When even that rename is refused
     * and the destination is absent, the verified copy is copied
     * directly and verified again; a partial result is removed.
     */
    private fun copyViaTemp(
        source: File,
        destination: File,
        directory: File,
        expectedLength: Long,
        rename: (File, File) -> Boolean,
        copy: (File, File) -> Unit,
    ): Boolean {
        val temp = File(directory, ".cassandra-replace-${UUID.randomUUID()}")
        var directCopyStarted = false
        return try {
            copy(source, temp)
            if (!isVerified(temp, expectedLength)) {
                temp.delete()
                return false
            }
            if (renameSafely(rename, temp, destination) &&
                isVerified(destination, expectedLength)
            ) {
                return true
            }
            if (destination.exists() || !temp.isFile) {
                temp.delete()
                return false
            }
            directCopyStarted = true
            copy(temp, destination)
            val verified = isVerified(destination, expectedLength)
            if (!verified) destination.delete()
            temp.delete()
            verified
        } catch (error: Exception) {
            temp.delete()
            if (directCopyStarted) destination.delete()
            false
        }
    }

    /**
     * Puts the backup back at the original path. The backup is deleted
     * only once the restored file is verified; if restoring fails, it
     * stays beside the original so the data is not lost.
     */
    private fun restoreBackup(
        backup: File,
        original: File,
        directory: File,
        rename: (File, File) -> Boolean,
        copy: (File, File) -> Unit,
    ): Boolean {
        if (!backup.isFile) return false
        val expectedLength = backup.length()
        if (original.exists()) original.delete()
        if (renameSafely(rename, backup, original) &&
            isVerified(original, expectedLength)
        ) {
            return true
        }
        if (!backup.isFile) return false
        if (original.exists()) original.delete()
        if (!copyViaTemp(backup, original, directory, expectedLength, rename, copy)) {
            return false
        }
        backup.delete()
        return true
    }

    private fun copyFile(source: File, destination: File) {
        FileInputStream(source).use { input ->
            FileOutputStream(destination).use { output ->
                input.copyTo(output)
                output.flush()
                output.fd.sync()
            }
        }
    }

    private fun renameSafely(
        rename: (File, File) -> Boolean,
        from: File,
        to: File,
    ): Boolean = try {
        rename(from, to)
    } catch (error: Exception) {
        false
    }

    private fun isVerified(file: File, expectedLength: Long): Boolean =
        file.isFile && file.length() == expectedLength

    private fun isSameFile(first: File, second: File): Boolean = try {
        first.canonicalFile == second.canonicalFile
    } catch (error: Exception) {
        false
    }
}
