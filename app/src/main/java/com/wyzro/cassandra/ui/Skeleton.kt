package com.wyzro.cassandra.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Placeholder that breathes instead of sitting frozen: a slow alpha
 * pulse between tonal steps. Reduced motion keeps it static, and it
 * is never the only feedback; [LoadingState] pairs it with a stock
 * progress indicator and stage text.
 */
@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false,
    pulseAlpha: Float? = null,
) {
    val alpha = pulseAlpha ?: if (reduceMotion) 0.72f else 0.85f
    Box(
        modifier = modifier
            .clearAndSetSemantics { }
            .alpha(alpha)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

@Composable
fun SkeletonList(rows: Int = 4, modifier: Modifier = Modifier, reduceMotion: Boolean = false) {
    val pulse = if (reduceMotion) {
        0.72f
    } else {
        val transition = rememberInfiniteTransition(label = "skeleton")
        val value by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "skeletonAlpha",
        )
        value
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBlock(Modifier.size(width = 96.dp, height = 56.dp), reduceMotion, pulse)
                Spacer(Modifier.width(14.dp))
                Column(
                    modifier = Modifier.weight(1f).height(56.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    SkeletonBlock(Modifier.fillMaxWidth(0.85f).height(16.dp), reduceMotion, pulse)
                    SkeletonBlock(Modifier.fillMaxWidth(0.5f).height(13.dp), reduceMotion, pulse)
                }
            }
        }
    }
}

/**
 * One loading language for the whole app: stock indeterminate
 * progress, a stage title, an honest detail line, and only then
 * skeleton rows that mirror the coming layout.
 */
@Composable
fun LoadingState(
    title: String,
    detail: String = "",
    rows: Int = 2,
    reduceMotion: Boolean = false,
    cancelLabel: String? = null,
    onCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (cancelLabel != null && onCancel != null) {
                TextButton(onClick = onCancel) {
                    Text(cancelLabel, maxLines = 1)
                }
            }
        }
        if (detail.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (rows == 0) {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (rows > 0) {
            Spacer(Modifier.height(16.dp))
            SkeletonList(rows = rows, reduceMotion = reduceMotion)
        }
    }
}
