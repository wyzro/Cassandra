package com.wyzro.cassandra.core.update

import com.wyzro.cassandra.core.domain.ReleaseAsset
import com.wyzro.cassandra.core.domain.UpdateLogic
import com.wyzro.cassandra.core.util.sha256Hex
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    private fun asset(name: String) = ReleaseAsset(
        name = name,
        url = "https://github.com/wyzro/Cassandra/releases/download/v9.9.9/$name",
    )

    @Test
    fun versionCompareHandlesTagsAndPreReleases() {
        assertTrue(UpdateLogic.isNewer("v1.1.0", "1.0.0"))
        assertTrue(UpdateLogic.isNewer("1.0.1", "v1.0.0"))
        assertTrue(UpdateLogic.isNewer("v1.10.0", "1.9.9"))
        assertTrue(UpdateLogic.isNewer("v2.0", "1.99.99"))
        assertFalse(UpdateLogic.isNewer("v1.0.0", "1.0.0"))
        assertFalse(UpdateLogic.isNewer("v0.9.0", "1.0.0"))
        assertFalse(UpdateLogic.isNewer("v1.1.0-beta.1", "1.1.0"))
        assertTrue(UpdateLogic.isNewer("v1.1.0", "1.1.0-beta.1"))
        assertTrue(UpdateLogic.isNewer("v1.1.0-beta.2", "1.1.0-beta.1"))
        assertTrue(UpdateLogic.isNewer("v1.1.0-beta.10", "1.1.0-beta.2"))
        assertFalse(UpdateLogic.isNewer("not-a-version", "1.0.0"))
        assertFalse(UpdateLogic.isNewer("", "1.0.0"))
        assertEquals(0, UpdateLogic.compareVersions("v1.0.0", "1.0.0+build.5"))
    }

    @Test
    fun abiSelectionPrefersSupportedOrderAndNeverFallsBackToWrongAbi() {
        val assets = listOf(
            asset("app-x86_64-release.apk"),
            asset("app-arm64-v8a-release.apk"),
            asset("app-armeabi-v7a-release.apk"),
            asset("SHA256SUMS.txt"),
        )
        assertEquals(
            "app-arm64-v8a-release.apk",
            UpdateLogic.selectApkAsset(assets, listOf("arm64-v8a", "armeabi-v7a"))?.name,
        )
        assertEquals(
            "app-armeabi-v7a-release.apk",
            UpdateLogic.selectApkAsset(assets, listOf("armeabi-v7a"))?.name,
        )
        // x86 must not match the x86_64 asset.
        assertNull(UpdateLogic.selectApkAsset(assets, listOf("x86")))
        assertEquals(
            "app-x86_64-release.apk",
            UpdateLogic.selectApkAsset(assets, listOf("x86_64"))?.name,
        )
        // Debug APKs are never update candidates.
        assertNull(
            UpdateLogic.selectApkAsset(
                listOf(asset("app-arm64-v8a-debug.apk")),
                listOf("arm64-v8a"),
            ),
        )
        // Universal is the only cross-ABI fallback.
        assertEquals(
            "app-universal-release.apk",
            UpdateLogic.selectApkAsset(
                assets + asset("app-universal-release.apk"),
                listOf("riscv64"),
            )?.name,
        )
    }

    @Test
    fun apkNameSanitizationRejectsTraversalAndSeparators() {
        assertEquals(
            "app-arm64-v8a-release.apk",
            UpdateLogic.sanitizeApkName("app-arm64-v8a-release.apk"),
        )
        assertNull(UpdateLogic.sanitizeApkName("../evil.apk"))
        assertNull(UpdateLogic.sanitizeApkName("a/b.apk"))
        assertNull(UpdateLogic.sanitizeApkName("a\\b.apk"))
        assertNull(UpdateLogic.sanitizeApkName("..apk"))
        assertNull(UpdateLogic.sanitizeApkName("evil.apk.part"))
        assertNull(UpdateLogic.sanitizeApkName("evil name.apk"))
        assertNull(UpdateLogic.sanitizeApkName(""))
        assertNull(UpdateLogic.sanitizeApkName(".hidden.apk"))
    }

    @Test
    fun assetUrlValidationRequiresHttpsGitHubReleasePath() {
        assertTrue(
            UpdateLogic.isAllowedAssetUrl(
                "https://github.com/wyzro/Cassandra/releases/download/v1.1.0/app.apk",
            ),
        )
        assertFalse(
            UpdateLogic.isAllowedAssetUrl(
                "http://github.com/wyzro/Cassandra/releases/download/v1.1.0/app.apk",
            ),
        )
        assertFalse(
            UpdateLogic.isAllowedAssetUrl(
                "https://evil.example/wyzro/Cassandra/releases/download/v1.1.0/app.apk",
            ),
        )
        assertFalse(
            UpdateLogic.isAllowedAssetUrl(
                "https://github.com/other/Cassandra/releases/download/v1.1.0/app.apk",
            ),
        )
        assertFalse(UpdateLogic.isAllowedAssetUrl("https://github.com/wyzro/Cassandra"))
        assertFalse(
            UpdateLogic.isAllowedAssetUrl(
                "https://user@github.com/wyzro/Cassandra/releases/download/v1/app.apk",
            ),
        )
        assertFalse(
            UpdateLogic.isAllowedAssetUrl(
                "https://github.com:8443/wyzro/Cassandra/releases/download/v1/app.apk",
            ),
        )
        assertFalse(UpdateLogic.isAllowedAssetUrl("not a url"))
        // Redirect targets: GitHub download hosts over HTTPS only.
        assertTrue(
            UpdateLogic.isAllowedRedirectUrl(
                "https://release-assets.githubusercontent.com/github-production-release-asset/x",
            ),
        )
        assertTrue(UpdateLogic.isAllowedRedirectUrl("https://objects.githubusercontent.com/x"))
        assertFalse(UpdateLogic.isAllowedRedirectUrl("https://evil.example/x"))
        assertFalse(UpdateLogic.isAllowedRedirectUrl("http://objects.githubusercontent.com/x"))
    }

    @Test
    fun checksumParsingAndVerification() {
        val payload = "cassandra-update".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(payload)
            .joinToString("") { "%02x".format(it) }
        val sums = """
            $hash  app-arm64-v8a-release.apk
            ${"0".repeat(64)} *app-x86_64-release.apk
            not-a-hash  broken.apk
            ${"a".repeat(64)}  nested/dir/app-armeabi-v7a-release.apk

            garbage line
        """.trimIndent()
        val parsed = UpdateLogic.parseSha256Sums(sums)
        assertEquals(hash, parsed["app-arm64-v8a-release.apk"])
        assertEquals("0".repeat(64), parsed["app-x86_64-release.apk"])
        assertEquals("a".repeat(64), parsed["app-armeabi-v7a-release.apk"])
        assertNull(parsed["broken.apk"])

        val file = File.createTempFile("cassandra-update", ".apk")
        try {
            file.writeBytes(payload)
            assertEquals(hash, sha256Hex(file))
            assertTrue(UpdateLogic.verifyChecksum(file, hash.uppercase()))
            assertFalse(UpdateLogic.verifyChecksum(file, "0".repeat(64)))
            assertFalse(UpdateLogic.verifyChecksum(file, "xyz"))
            file.writeBytes("tampered".toByteArray())
            assertFalse(UpdateLogic.verifyChecksum(file, hash))
        } finally {
            file.delete()
        }
        assertEquals(hash, UpdateLogic.parseDigest("sha256:$hash"))
        assertNull(UpdateLogic.parseDigest("sha256:short"))
        assertNull(UpdateLogic.parseDigest(null))
    }

    @Test
    fun notesSummaryStripsMarkdownAndTruncates() {
        val summary = UpdateLogic.notesSummary(
            "## Cassandra 1.1.0\n\n- **Faster** downloads\n- See [notes](https://example.com)\n",
        )
        assertEquals("Cassandra 1.1.0\n- Faster downloads\n- See notes", summary)
        val long = UpdateLogic.notesSummary("x".repeat(900))
        assertTrue(long.length <= 601)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun checksumSidecarReverifiesStagedApk() {
        val directory = java.nio.file.Files.createTempDirectory("cassandra-sidecar")
            .toFile()
        try {
            val apk = File(directory, "app-arm64-v8a-release.apk")
            apk.writeBytes("verified-apk".toByteArray())
            // No sidecar: an APK staged by an older version.
            assertNull(UpdateLogic.verifyChecksumSidecar(apk))

            UpdateLogic.checksumSidecar(apk)
                .writeText(sha256Hex(apk) + "\n")
            assertEquals(true, UpdateLogic.verifyChecksumSidecar(apk))

            // A file replaced after the verified download is rejected.
            apk.writeBytes("tampered-apk".toByteArray())
            assertEquals(false, UpdateLogic.verifyChecksumSidecar(apk))

            // A malformed sidecar never passes.
            UpdateLogic.checksumSidecar(apk).writeText("not-a-hash\n")
            assertEquals(false, UpdateLogic.verifyChecksumSidecar(apk))
            assertNull(UpdateLogic.parseChecksumSidecar("xyz"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun preUpdateSnapshotWritesPrunesAndRoundTrips() {
        val directory = java.nio.file.Files.createTempDirectory("cassandra-snapshot")
            .toFile()
        try {
            var last: File? = null
            repeat(5) { index ->
                last = PreUpdateSnapshots.write(
                    directory,
                    PreUpdateSnapshot(
                        capturedAtMillis = 1_000L + index,
                        fromVersion = "1.4.4",
                        toVersion = "1.5.0",
                        apkName = "app-arm64-v8a-release.apk",
                        apkSha256 = "a".repeat(64),
                        settingsBackupJson = """{"schemaVersion":1}""",
                        database = DatabaseMetadataSnapshot(
                            databaseName = "cassandra.db",
                            schemaVersion = 5,
                            fileBytes = 4096,
                            walBytes = 0,
                            lastModifiedMillis = 999,
                        ),
                    ),
                )
            }
            val remaining = directory.listFiles()
                ?.filter { it.name.endsWith(".json") }
                .orEmpty()
            assertEquals(PreUpdateSnapshots.MAX_SNAPSHOTS, remaining.size)
            assertTrue(directory.listFiles()?.none { it.name.endsWith(".part") } == true)

            val restored = PreUpdateSnapshots.read(last!!)
            assertEquals("1.4.4", restored?.fromVersion)
            assertEquals("1.5.0", restored?.toVersion)
            assertEquals(5, restored?.database?.schemaVersion)
            assertEquals("""{"schemaVersion":1}""", restored?.settingsBackupJson)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun sqliteUserVersionReadsHeaderOnly() {
        val header = ByteArray(100)
        "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
            .copyInto(header)
        header[63] = 5
        assertEquals(5, PreUpdateSnapshots.sqliteUserVersion(header))
        assertNull(PreUpdateSnapshots.sqliteUserVersion(ByteArray(100)))
        assertNull(PreUpdateSnapshots.sqliteUserVersion(ByteArray(10)))
        assertNull(
            PreUpdateSnapshots.databaseMetadata(File("/nonexistent/cassandra.db")),
        )
    }

    @Test
    fun sidecarRequiredOnlyForNewlyStagedApk() {
        assertTrue(UpdateLogic.sidecarRequired(2_000, 1_000))
        assertFalse(UpdateLogic.sidecarRequired(500, 1_000))
        assertFalse(UpdateLogic.sidecarRequired(2_000, 0))
    }
}
