package com.wyzro.cassandra.stability

import com.wyzro.cassandra.core.domain.CrashReport
import com.wyzro.cassandra.core.domain.CrashReportLogic
import com.wyzro.cassandra.core.domain.SelfTestLogic
import com.wyzro.cassandra.core.domain.SelfTestRecord
import com.wyzro.cassandra.core.domain.StabilityGateway
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * App-private files for the last crash report and self-test result.
 * Writes replace the previous record atomically and stay bounded by
 * the formatting logic; reads are bounded and re-sanitized on parse.
 */
class StabilityFiles(private val directory: File) : StabilityGateway {
    private val crashFile: File get() = File(directory, CRASH_FILE)
    private val selfTestFile: File get() = File(directory, SELF_TEST_FILE)

    override suspend fun latestCrash(): CrashReport? = withContext(Dispatchers.IO) {
        readBounded(crashFile)?.let { CrashReportLogic.parse(it) }
    }

    override suspend fun latestSelfTest(): SelfTestRecord? = withContext(Dispatchers.IO) {
        readBounded(selfTestFile)?.let { SelfTestLogic.parse(it) }
    }

    override suspend fun clearCrash() {
        withContext(Dispatchers.IO) {
            // Report failure honestly: a delete that did not remove
            // the file must not read as cleared.
            if (crashFile.exists() && !crashFile.delete() &&
                crashFile.exists()
            ) {
                throw java.io.IOException("Crash report could not be cleared.")
            }
        }
    }

    /** Synchronous so a crashing process can finish the write. */
    fun writeCrash(report: CrashReport) {
        writeAtomically(crashFile, CrashReportLogic.format(report))
    }

    fun writeSelfTest(record: SelfTestRecord) {
        writeAtomically(selfTestFile, SelfTestLogic.format(record))
    }

    /** True when a crash report from an earlier process is stored. */
    fun hasCrashReport(): Boolean = crashFile.isFile && crashFile.length() > 0

    private fun readBounded(file: File): String? = runCatching {
        if (!file.isFile) {
            null
        } else {
            file.inputStream().use { input ->
                val bytes = ByteArray(MAX_READ_BYTES)
                var read = 0
                while (read < bytes.size) {
                    val chunk = input.read(bytes, read, bytes.size - read)
                    if (chunk <= 0) break
                    read += chunk
                }
                if (read <= 0) null else String(bytes, 0, read, Charsets.UTF_8)
            }
        }
    }.getOrNull()

    private fun writeAtomically(target: File, text: String) {
        directory.mkdirs()
        val temporary = File(directory, target.name + ".tmp")
        FileOutputStream(temporary).use { output ->
            output.write(text.toByteArray(Charsets.UTF_8))
            output.flush()
            runCatching { output.channel.force(true) }
        }
        if (!temporary.renameTo(target)) {
            // Same-directory rename should not fail; fall back to a
            // direct write so the record is not lost.
            target.writeText(text, Charsets.UTF_8)
            temporary.delete()
        }
    }

    companion object {
        const val CRASH_FILE = "last-crash.txt"
        const val SELF_TEST_FILE = "last-self-test.txt"
        private const val MAX_READ_BYTES = 16_384
    }
}
