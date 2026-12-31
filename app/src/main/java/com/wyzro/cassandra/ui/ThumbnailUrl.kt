package com.wyzro.cassandra.ui

internal fun thumbnailUrlForWidth(url: String, targetWidthPx: Int): String {
    val youtube = Regex(
        """^(https?://i\.ytimg\.com/(?:vi|vi_webp)/[^/]+/)(?:maxresdefault|sddefault|hqdefault|mqdefault|default)(\.(?:jpg|webp))(\?.*)?$""",
        RegexOption.IGNORE_CASE,
    ).matchEntire(url) ?: return url
    val original = url.substringAfterLast('/').substringBefore('.').lowercase()
    val variant = when {
        targetWidthPx <= 320 -> "mqdefault"
        targetWidthPx <= 640 -> "hqdefault"
        original == "maxresdefault" || original == "sddefault" -> "sddefault"
        else -> "hqdefault"
    }
    return youtube.groupValues[1] + variant + youtube.groupValues[2] +
        youtube.groupValues[3]
}

internal fun thumbnailBucket(targetPx: Int): Int = when {
    targetPx <= 320 -> 320
    targetPx <= 640 -> 640
    targetPx <= 960 -> 960
    else -> 960
}

internal enum class ThumbnailSource { LOCAL, REMOTE, NONE }

/**
 * A captured local frame wins over the remote address: remote social
 * thumbnail addresses are signed and expire, and the local frame needs
 * no network. A failed source falls through to the other one, so a
 * deleted local file still shows the remote image and an expired
 * remote address still shows the local frame.
 */
internal fun thumbnailSource(
    url: String,
    localPath: String,
    localFailed: Boolean,
    remoteFailed: Boolean,
): ThumbnailSource = when {
    localPath.isNotBlank() && !localFailed -> ThumbnailSource.LOCAL
    url.isNotBlank() && !remoteFailed -> ThumbnailSource.REMOTE
    else -> ThumbnailSource.NONE
}
