package com.wyzro.cassandra.core.update

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Database facts captured before an app update; never database rows. */
@Serializable
data class DatabaseMetadataSnapshot(
    val databaseName: String,
    val schemaVersion: Int?,
    val fileBytes: Long,
    val walBytes: Long,
    val lastModifiedMillis: Long,
)

/**
 * Snapshot taken after an update APK is verified and before the
 * installer is offered it: the redacted settings backup (the same
 * secret-free export the user can save manually), database metadata,
 * and the versions involved. Stored in app-private storage so a bad
 * update or migration can be diagnosed and settings restored; it
 * contains no cookie profiles, credentials, or task data.
 */
@Serializable
data class PreUpdateSnapshot(
    val capturedAtMillis: Long,
    val fromVersion: String,
    val toVersion: String,
    val apkName: String,
    val apkSha256: String?,
    val settingsBackupJson: String,
    val database: DatabaseMetadataSnapshot?,
)

object PreUpdateSnapshots {
    const val MAX_SNAPSHOTS = 3
    const val MAX_BACKUP_CHARS = 4 * 1024 * 1024
    private const val SNAPSHOT_PREFIX = "pre-update-"
    private const val SNAPSHOT_SUFFIX = ".json"
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Writes [snapshot] atomically into [directory] and prunes older
     * snapshots to the newest [MAX_SNAPSHOTS]. Returns the file.
     */
    fun write(directory: File, snapshot: PreUpdateSnapshot): File {
        require(snapshot.settingsBackupJson.length <= MAX_BACKUP_CHARS) {
            "Settings backup is too large to snapshot."
        }
        directory.mkdirs()
        val target = File(
            directory,
            SNAPSHOT_PREFIX + snapshot.capturedAtMillis + SNAPSHOT_SUFFIX,
        )
        val part = File(directory, target.name + ".part")
        part.writeText(json.encodeToString(snapshot))
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        prune(directory)
        return target
    }

    fun read(file: File): PreUpdateSnapshot? = runCatching {
        json.decodeFromString<PreUpdateSnapshot>(file.readText())
    }.getOrNull()

    private fun prune(directory: File) {
        val snapshots = directory.listFiles()
            ?.filter {
                it.isFile && it.name.startsWith(SNAPSHOT_PREFIX) &&
                    it.name.endsWith(SNAPSHOT_SUFFIX)
            }
            ?.sortedByDescending { it.name }
            .orEmpty()
        snapshots.drop(MAX_SNAPSHOTS).forEach { it.delete() }
    }

    /**
     * SQLite schema version (`user_version`) from a database file
     * header, read directly so capturing metadata never opens (and
     * therefore migrates) the database. Null for a missing or
     * non-SQLite header.
     */
    fun sqliteUserVersion(header: ByteArray): Int? {
        if (header.size < 100) return null
        val magic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        if (!header.copyOfRange(0, magic.size).contentEquals(magic)) return null
        var version = 0
        for (index in 60 until 64) {
            version = version shl 8 or (header[index].toInt() and 0xff)
        }
        return version
    }

    /** Metadata for the database at [databaseFile], or null if absent. */
    fun databaseMetadata(databaseFile: File): DatabaseMetadataSnapshot? {
        if (!databaseFile.isFile) return null
        val header = ByteArray(100)
        var read = 0
        runCatching {
            databaseFile.inputStream().use { input ->
                while (read < header.size) {
                    val count = input.read(header, read, header.size - read)
                    if (count < 0) break
                    read += count
                }
            }
        }
        val walFile = File(databaseFile.path + "-wal")
        return DatabaseMetadataSnapshot(
            databaseName = databaseFile.name,
            schemaVersion = if (read >= header.size) {
                sqliteUserVersion(header)
            } else {
                null
            },
            fileBytes = databaseFile.length(),
            walBytes = if (walFile.isFile) walFile.length() else 0,
            lastModifiedMillis = databaseFile.lastModified(),
        )
    }
}
