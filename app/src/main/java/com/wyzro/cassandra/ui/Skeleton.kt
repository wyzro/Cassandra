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
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/**
 * Placeholder that breathes instead of sitting frozen: a slow alpha
 * pulse between tonal steps. Reduced motion keeps it static, and it
 * is never the only feedback; loading states pair it with a stock
 * progress indicator and real stage text.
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
fun SkeletonList(modifier: Modifier = Modifier, rows: Int = 4, reduceMotion: Boolean = false) {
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
