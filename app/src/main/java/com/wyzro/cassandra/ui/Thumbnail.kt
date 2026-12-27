package com.wyzro.cassandra.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import com.wyzro.cassandra.ui.icons.filled.Image
import java.io.File

@Composable
fun MediaThumbnail(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    localPath: String = "",
) {
    BoxWithConstraints(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Image, contentDescription = null)
        // Remote social thumbnail addresses are signed and expire.
        // When the remote image is missing or fails to load, fall
        // back to the frame captured from the finished file.
        var remoteFailed by remember(url, localPath) { mutableStateOf(false) }
        val localFile = remember(localPath) {
            localPath.takeIf { it.isNotBlank() }
                ?.let { File(it) }
                ?.takeIf { it.isFile }
        }
        val reduceMotion = LocalReduceMotion.current
        val useLocal = localFile != null && (url.isBlank() || remoteFailed)
        if (url.isNotBlank() || useLocal) {
            val context = LocalContext.current
            val density = LocalDensity.current
            val targetWidth = thumbnailBucket(
                with(density) {
                    if (maxWidth.value.isFinite()) maxWidth.roundToPx() else 640
                },
            )
            val targetHeight = thumbnailBucket(
                with(density) {
                    if (maxHeight.value.isFinite()) maxHeight.roundToPx() else 360
                },
            ).coerceAtMost(720)
            val displayUrl = thumbnailUrlForWidth(url, targetWidth)
            val request = remember(
                context,
                displayUrl,
                localFile,
                useLocal,
                reduceMotion,
                targetWidth,
                targetHeight,
            ) {
                ImageRequest.Builder(context)
                    .data(if (useLocal) localFile else displayUrl)
                    .size(targetWidth, targetHeight)
                    .scale(Scale.FILL)
                    .precision(Precision.INEXACT)
                    .memoryCacheKey(
                        if (useLocal) {
                            "local:${localFile?.absolutePath}@${targetWidth}x$targetHeight"
                        } else {
                            "$displayUrl@${targetWidth}x$targetHeight"
                        },
                    )
                    .diskCacheKey(
                        if (useLocal) {
                            "local:${localFile?.absolutePath}"
                        } else {
                            displayUrl
                        },
                    )
                    .allowRgb565(true)
                    .crossfade(if (reduceMotion) 0 else 200)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                onError = { if (!useLocal) remoteFailed = true },
            )
        }
    }
}
