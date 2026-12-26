package com.wyzro.cassandra.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity

@Composable
fun MediaThumbnail(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Image, contentDescription = contentDescription)
        if (url.isNotBlank()) {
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
            val request = remember(context, displayUrl, targetWidth, targetHeight) {
                ImageRequest.Builder(context)
                    .data(displayUrl)
                    .size(targetWidth, targetHeight)
                    .scale(Scale.FILL)
                    .precision(Precision.INEXACT)
                    .memoryCacheKey("$displayUrl@${targetWidth}x$targetHeight")
                    .diskCacheKey(displayUrl)
                    .allowRgb565(true)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
