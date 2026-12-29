package com.wyzro.cassandra.core.domain

import com.wyzro.cassandra.core.model.AppUpdateChannel
import com.wyzro.cassandra.core.util.sha256Hex
import java.io.File
import java.net.URI
import java.security.MessageDigest

data class ReleaseCandidate(
    val tag: String,
    val prerelease: Boolean,
    val draft: Boolean,
    val notes: String,
    val assets: List<ReleaseAsset>,
    /** When the release was published; 0 when unknown. */
    val publishedAtMillis: Long = 0,
)

/** How far behind the installed version is, for update prompts. */
enum class UpdateSeverity {
    NORMAL,
    VERY_OLD,
}

data class ReleaseAsset(
    val name: String,
    val url: String,
    val digest: String? = null,
)

/** Pure update rules: version ordering, asset choice, and download validation. */
object UpdateLogic {
    private const val RELEASE_PATH_PREFIX = "/wyzro/Cassandra/releases/download/"
    private val redirectHosts = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )
    private val apkNamePattern = Regex("""[A-Za-z0-9][A-Za-z0-9._-]*\.apk""")
    private val sha256Pattern = Regex("""[0-9a-fA-F]{64}""")

    /**
     * Picks the newest release for the channel: stable takes only full
     * releases, beta also takes pre-releases (a newer stable still
     * wins). Drafts and versions not newer than [currentVersion] are
     * never picked.
     */
    fun selectRelease(
        candidates: List<ReleaseCandidate>,
        channel: AppUpdateChannel,
        currentVersion: String,
    ): ReleaseCandidate? {
        return candidates
            .filter { candidate ->
                !candidate.draft &&
                    (channel == AppUpdateChannel.BETA || !candidate.prerelease) &&
                    isNewer(candidate.tag, currentVersion)
            }
            .maxWithOrNull { first, second ->
                val byVersion = compareVersions(first.tag, second.tag) ?: 0
                if (byVersion != 0) {
                    byVersion
                } else {
                    // Same version twice: the full release wins.
                    second.prerelease.compareTo(first.prerelease)
                }
            }
    }

    /** An update APK must carry a strictly higher version code than installed. */
    fun isVersionCodeUpgrade(archiveVersionCode: Long, installedVersionCode: Long): Boolean =
        archiveVersionCode > installedVersionCode

    fun isNewer(latest: String, current: String): Boolean {
        val comparison = compareVersions(latest, current) ?: return false
        return comparison > 0
    }

    /** Automatic update checks run at most this often. */
    const val CHECK_INTERVAL_MILLIS = 24L * 60 * 60 * 1000

    /** After a failed automatic check, wait this long before retrying. */
    const val CHECK_RETRY_MILLIS = 60L * 60 * 1000

    /** Dismissing a normal update prompt snoozes that version this long. */
    const val SNOOZE_MILLIS = 7L * 24 * 60 * 60 * 1000

    /** An installed release older than this counts as very old. */
    const val VERY_OLD_AGE_MILLIS = 90L * 24 * 60 * 60 * 1000

    /** Minor versions behind (same major) that count as very old. */
    const val VERY_OLD_MINOR_DISTANCE = 3

    /**
     * Whether an automatic check is due. A last-check time in the
     * future (clock moved backwards) also counts as due, so a wrong
     * clock cannot suppress checks indefinitely.
     */
    fun isCheckDue(lastCheckMillis: Long, nowMillis: Long): Boolean =
        lastCheckMillis <= 0 ||
            nowMillis < lastCheckMillis ||
            nowMillis - lastCheckMillis >= CHECK_INTERVAL_MILLIS

    /** Whether [version] is still inside its dismissal snooze. */
    fun isSnoozed(
        snoozedVersion: String,
        snoozedUntilMillis: Long,
        version: String,
        nowMillis: Long,
    ): Boolean =
        snoozedVersion.isNotBlank() &&
            compareVersions(snoozedVersion, version) == 0 &&
            nowMillis < snoozedUntilMillis

    /**
     * Very old means at least [VERY_OLD_MINOR_DISTANCE] minor
     * versions behind within the same major version, or an installed
     * release published more than [VERY_OLD_AGE_MILLIS] ago. A major
     * version step alone is not very old: 1.9 to 2.0 can be a single
     * release, so it needs the age evidence like any other update.
     * The age rule only applies when the installed release date is
     * known ([installedPublishedAtMillis] > 0). Anything not newer
     * than the installed version is [UpdateSeverity.NORMAL] and
     * never prompted.
     */
    fun severity(
        currentVersion: String,
        latestVersion: String,
        installedPublishedAtMillis: Long,
        nowMillis: Long,
    ): UpdateSeverity {
        if (!isNewer(latestVersion, currentVersion)) {
            return UpdateSeverity.NORMAL
        }
        val current = parseVersion(currentVersion) ?: return UpdateSeverity.NORMAL
        val latest = parseVersion(latestVersion) ?: return UpdateSeverity.NORMAL
        val sameMajor = current.core.getOrElse(0) { 0 } ==
            latest.core.getOrElse(0) { 0 }
        val minorDistance = latest.core.getOrElse(1) { 0 } -
            current.core.getOrElse(1) { 0 }
        if (sameMajor && minorDistance >= VERY_OLD_MINOR_DISTANCE) {
            return UpdateSeverity.VERY_OLD
        }
        if (installedPublishedAtMillis > 0 &&
            nowMillis - installedPublishedAtMillis > VERY_OLD_AGE_MILLIS
        ) {
            return UpdateSeverity.VERY_OLD
        }
        return UpdateSeverity.NORMAL
    }

    /**
     * When the installed version was published, from the release list;
     * 0 when it is not listed (for example a local build, or a release
     * older than the fetched page).
     */
    fun installedReleasePublishedAt(
        candidates: List<ReleaseCandidate>,
        currentVersion: String,
    ): Long = candidates
        .filter { candidate ->
            !candidate.draft &&
                candidate.publishedAtMillis > 0 &&
                compareVersions(candidate.tag, currentVersion) == 0
        }
        .maxOfOrNull { it.publishedAtMillis } ?: 0

    /** Semantic-version ordering; null when either core version is malformed. */
    fun compareVersions(first: String, second: String): Int? {
        val a = parseVersion(first) ?: return null
        val b = parseVersion(second) ?: return null
        for (index in 0 until maxOf(a.core.size, b.core.size)) {
            val left = a.core.getOrElse(index) { 0 }
            val right = b.core.getOrElse(index) { 0 }
            if (left != right) return left.compareTo(right)
        }
        if (a.preRelease.isEmpty() && b.preRelease.isEmpty()) return 0
        if (a.preRelease.isEmpty()) return 1
        if (b.preRelease.isEmpty()) return -1
        for (index in 0 until maxOf(a.preRelease.size, b.preRelease.size)) {
            val left = a.preRelease.getOrNull(index) ?: return -1
            val right = b.preRelease.getOrNull(index) ?: return 1
            val leftNumber = left.toLongOrNull()
            val rightNumber = right.toLongOrNull()
            val comparison = when {
                leftNumber != null && rightNumber != null ->
                    leftNumber.compareTo(rightNumber)
                leftNumber != null -> -1
                rightNumber != null -> 1
                else -> left.compareTo(right)
            }
            if (comparison != 0) return comparison
        }
        return 0
    }

    private data class ParsedVersion(val core: List<Int>, val preRelease: List<String>)

    private fun parseVersion(raw: String): ParsedVersion? {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore("+")
        if (cleaned.isBlank()) return null
        val coreText = cleaned.substringBefore("-")
        val core = coreText.split(".").map { part ->
            if (part.isEmpty() || !part.all(Char::isDigit)) return null
            part.toIntOrNull() ?: return null
        }
        val preRelease = cleaned.substringAfter("-", "")
            .split(".")
            .filter { it.isNotEmpty() }
        return ParsedVersion(core, preRelease)
    }

    /**
     * Picks the release APK for the first supported ABI that has one.
     * Never falls back to another ABI; a universal APK is the only fallback.
     */
    fun selectApkAsset(assets: List<ReleaseAsset>, supportedAbis: List<String>): ReleaseAsset? {
        val candidates = assets.filter { asset ->
            sanitizeApkName(asset.name) != null && !hasToken(asset.name, "debug")
        }
        for (abi in supportedAbis) {
            candidates.firstOrNull { hasToken(it.name, abi) }?.let { return it }
        }
        return candidates.firstOrNull { hasToken(it.name, "universal") }
    }

    fun selectChecksumAsset(assets: List<ReleaseAsset>): ReleaseAsset? =
        assets.firstOrNull { it.name.equals("SHA256SUMS.txt", ignoreCase = true) }

    /** Token match so "x86" never matches an "x86_64" asset name. */
    private fun hasToken(name: String, token: String): Boolean {
        if (token.isBlank()) return false
        val lowerName = name.lowercase()
        val lowerToken = token.lowercase()
        var index = lowerName.indexOf(lowerToken)
        while (index >= 0) {
            val beforeOk = index == 0 || lowerName[index - 1] in "-_."
            val end = index + lowerToken.length
            val afterOk = end == lowerName.length || lowerName[end] in "-."
            if (beforeOk && afterOk) return true
            index = lowerName.indexOf(lowerToken, index + 1)
        }
        return false
    }

    /** Basename-only APK names; rejects traversal, separators, and odd characters. */
    fun sanitizeApkName(name: String): String? {
        val trimmed = name.trim()
        if (trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains("..")) {
            return null
        }
        return trimmed.takeIf { apkNamePattern.matches(it) }
    }

    /** Release asset URLs must start at this repository over HTTPS. */
    fun isAllowedAssetUrl(url: String): Boolean {
        val uri = parseHttpsUri(url) ?: return false
        return uri.host.equals("github.com", ignoreCase = true) &&
            uri.path.startsWith(RELEASE_PATH_PREFIX) &&
            uri.path.length > RELEASE_PATH_PREFIX.length
    }

    /** GitHub serves release downloads from these hosts after redirecting. */
    fun isAllowedRedirectUrl(url: String): Boolean {
        val uri = parseHttpsUri(url) ?: return false
        return uri.host.lowercase() in redirectHosts
    }

    private fun parseHttpsUri(url: String): URI? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.host.isNullOrBlank() || uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        return uri
    }

    /** Parses `sha256sum` output into lowercase hash by file basename. */
    fun parseSha256Sums(text: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        text.lineSequence().forEach { line ->
            val parts = line.trim().split(Regex("""\s+"""), limit = 2)
            if (parts.size != 2) return@forEach
            val hash = parts[0].lowercase()
            if (!sha256Pattern.matches(hash)) return@forEach
            val name = parts[1].trim().removePrefix("*")
                .substringAfterLast('/')
                .substringAfterLast('\\')
            if (name.isNotBlank()) result[name] = hash
        }
        return result
    }

    /** GitHub asset digests look like `sha256:<hex>`. */
    fun parseDigest(digest: String?): String? {
        val hex = digest?.trim()?.substringAfter("sha256:", "")?.lowercase().orEmpty()
        return hex.takeIf { sha256Pattern.matches(it) }
    }

    /** Sidecar written next to a verified APK with its SHA-256. */
    fun checksumSidecar(apk: File): File = File(apk.parentFile, apk.name + ".sha256")

    /** A sidecar holds exactly one SHA-256 hex digest. */
    fun parseChecksumSidecar(text: String): String? =
        text.trim().lowercase().takeIf { sha256Pattern.matches(it) }

    /**
     * Whether a missing sidecar must reject [apk]. A staged APK is
     * re-verified against its checksum sidecar before the installer
     * sees it, so a file replaced after the verified download is
     * rejected. An APK staged
     * after this app version was installed was staged by a build
     * that writes sidecars, so a missing one means the staged file
     * was replaced or the write failed. An older staged APK predates
     * sidecars and keeps the package/version/signer checks only.
     */
    fun sidecarRequired(apkModifiedMillis: Long, appLastUpdateMillis: Long): Boolean =
        appLastUpdateMillis > 0 && apkModifiedMillis > appLastUpdateMillis

    fun verifyChecksumSidecar(apk: File): Boolean? {
        val sidecar = checksumSidecar(apk)
        if (!sidecar.isFile) return null
        val expected = runCatching { parseChecksumSidecar(sidecar.readText()) }
            .getOrNull() ?: return false
        return verifyChecksum(apk, expected)
    }

    fun verifyChecksum(file: File, expectedSha256: String): Boolean {
        val expected = expectedSha256.trim().lowercase()
        if (!sha256Pattern.matches(expected) || !file.isFile) return false
        return MessageDigest.isEqual(
            sha256Hex(file).toByteArray(Charsets.US_ASCII),
            expected.toByteArray(Charsets.US_ASCII),
        )
    }

    /** Short plain-text release notes for the About screen. */
    fun notesSummary(notes: String, maxChars: Int = 600): String {
        val cleaned = notes.lineSequence()
            .map { line ->
                line.trim()
                    .trimStart('#').trim()
                    .replace(Regex("""!\[([^\]]*)]\([^)]*\)"""), "$1")
                    .replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "$1")
                    .replace("**", "")
                    .replace("`", "")
            }
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .trim()
        if (cleaned.length <= maxChars) return cleaned
        return cleaned.take(maxChars).trimEnd() + "…"
    }
}

enum class DownloadProgressState {
    OK,
    STALLED,
    DEADLINE_EXCEEDED,
}

/**
 * Bounds a download by an overall deadline and a minimum throughput: at
 * least [minBytesPerWindow] must arrive in every [stallWindowMillis]
 * window, so a connection trickling a few bytes at a time still ends.
 * Times are supplied by the caller to keep the rules testable.
 */
class DownloadProgressTracker(
    private val startMillis: Long,
    private val deadlineMillis: Long,
    private val stallWindowMillis: Long,
    private val minBytesPerWindow: Long,
) {
    private var windowStartMillis = startMillis
    private var windowBytes = 0L

    fun onBytes(count: Int, nowMillis: Long): DownloadProgressState {
        windowBytes += count
        return check(nowMillis)
    }

    fun check(nowMillis: Long): DownloadProgressState {
        if (nowMillis - startMillis > deadlineMillis) {
            return DownloadProgressState.DEADLINE_EXCEEDED
        }
        if (nowMillis - windowStartMillis >= stallWindowMillis) {
            if (windowBytes < minBytesPerWindow) {
                return DownloadProgressState.STALLED
            }
            windowStartMillis = nowMillis
            windowBytes = 0
        }
        return DownloadProgressState.OK
    }
}
