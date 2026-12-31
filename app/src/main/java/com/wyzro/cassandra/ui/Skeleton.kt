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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/**
 * Placeholder that breathes instead of sitting frozen: a slow alpha
 * pulse between tonal steps. Reduced motion keeps it static, and it
 * is never the only feedback; loading states pair it with real
 * stage text.
 *
 * The skeletons below mirror the real layouts one to one: same
 * sizes, spacing, and shapes as the preview and the search result
 * rows they stand in for, flat on the background with no card or
 * container of their own, so content does not jump when it
 * arrives. Text-line blocks scale with the font scale exactly
 * like the text they replace.
 */
@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false,
    pulseAlpha: Float? = null,
    shape: Shape = MaterialTheme.shapes.medium,
    color: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    val alpha = pulseAlpha ?: if (reduceMotion) 0.72f else 0.85f
    Box(
        modifier = modifier
            .clearAndSetSemantics { }
            .alpha(alpha)
            .clip(shape)
            .background(color),
    )
}

@Composable
private fun skeletonPulse(reduceMotion: Boolean): Float {
    if (reduceMotion) return 0.72f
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
    return value
}

/** Height of one text line at [lineHeightSp], following font scale. */
@Composable
private fun textLineHeight(lineHeightSp: Int) =
    (lineHeightSp * LocalDensity.current.fontScale).dp

/**
 * One text line: the box keeps the real line height so layout does
 * not jump, while the visible bar is glyph height, centered.
 */
@Composable
private fun SkeletonTextLine(
    widthFraction: Float,
    lineHeightSp: Int,
    barHeightSp: Int,
    reduceMotion: Boolean,
    pulse: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth(widthFraction)
            .height(textLineHeight(lineHeightSp)),
        contentAlignment = Alignment.CenterStart,
    ) {
        SkeletonBlock(
            Modifier
                .fillMaxWidth()
                .height(textLineHeight(barHeightSp)),
            reduceMotion,
            pulse,
            shape = MaterialTheme.shapes.small,
        )
    }
}

/**
 * Search result rows: the same padding, thumbnail size, and
 * headline/supporting line heights as the real result ListItem,
 * flat on the background.
 */
@Composable
fun SearchResultsSkeleton(
    modifier: Modifier = Modifier,
    rows: Int = 4,
    showThumbnails: Boolean = true,
    reduceMotion: Boolean = false,
) {
    val pulse = skeletonPulse(reduceMotion)
    Column(modifier = modifier.fillMaxWidth()) {
        repeat(rows) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showThumbnails) {
                    SkeletonBlock(
                        Modifier.size(width = 96.dp, height = 56.dp),
                        reduceMotion,
                        pulse,
                    )
                    Spacer(Modifier.width(16.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    // Headline is titleSmall over at most two lines,
                    // supporting text is one bodyMedium line.
                    SkeletonTextLine(0.88f, 20, 12, reduceMotion, pulse)
                    SkeletonTextLine(0.62f, 20, 12, reduceMotion, pulse)
                    SkeletonTextLine(0.48f, 20, 12, reduceMotion, pulse)
                }
            }
        }
    }
}

/**
 * Media preview: thumbnail, title, creator line, mode segments,
 * quality row, customize row, and download button at the exact
 * geometry of the real preview sheet. With [controlsOnly] the
 * header part is skipped for surfaces that already show the real
 * thumbnail and title.
 */
@Composable
fun PreviewSkeleton(
    modifier: Modifier = Modifier,
    controlsOnly: Boolean = false,
    reduceMotion: Boolean = false,
) {
    val pulse = skeletonPulse(reduceMotion)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!controlsOnly) {
            // Preview header: titleLarge label and 48dp close button.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SkeletonTextLine(0.42f, 28, 16, reduceMotion, pulse)
                }
                SkeletonBlock(
                    Modifier.size(48.dp),
                    reduceMotion,
                    pulse,
                    shape = RoundedCornerShape(percent = 50),
                )
            }
            SkeletonBlock(
                Modifier
                    .fillMaxWidth()
                    .height(196.dp),
                reduceMotion,
                pulse,
                shape = MaterialTheme.shapes.large,
            )
            Column {
                // Title is titleLarge, creator line is bodyMedium.
                SkeletonTextLine(0.92f, 28, 16, reduceMotion, pulse)
                SkeletonTextLine(0.64f, 28, 16, reduceMotion, pulse)
                Spacer(Modifier.height(4.dp))
                SkeletonTextLine(0.45f, 20, 12, reduceMotion, pulse)
            }
        }
        ModeSegmentsSkeleton(reduceMotion, pulse)
        PreviewRowSkeleton(
            verticalPadding = 12,
            trailingButton = true,
            reduceMotion = reduceMotion,
            pulse = pulse,
        )
        PreviewRowSkeleton(
            verticalPadding = 14,
            trailingButton = false,
            reduceMotion = reduceMotion,
            pulse = pulse,
        )
        // Real preview adds an 8dp spacer above the pinned button.
        Spacer(Modifier.height(8.dp))
        DownloadButtonSkeleton(reduceMotion, pulse)
    }
}

/** Three flat tonal segments, selected first, like the real control. */
@Composable
private fun ModeSegmentsSkeleton(reduceMotion: Boolean, pulse: Float) {
    Row(modifier = Modifier.fillMaxWidth()) {
        repeat(3) { index ->
            val shape = when (index) {
                0 -> RoundedCornerShape(
                    topStartPercent = 50,
                    bottomStartPercent = 50,
                    topEndPercent = 0,
                    bottomEndPercent = 0,
                )
                2 -> RoundedCornerShape(
                    topStartPercent = 0,
                    bottomStartPercent = 0,
                    topEndPercent = 50,
                    bottomEndPercent = 50,
                )
                else -> RoundedCornerShape(0.dp)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(shape)
                    .background(
                        if (index == 0) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                SkeletonTextLine(0.5f, 20, 12, reduceMotion, pulse)
            }
        }
    }
}

/**
 * Quality and customize rows, flat on the background: 24dp
 * leading icon, titleMedium title over bodyMedium detail, and the
 * tonal Change button on the quality row, at the real rows'
 * padding and geometry.
 */
@Composable
private fun PreviewRowSkeleton(
    verticalPadding: Int,
    trailingButton: Boolean,
    reduceMotion: Boolean,
    pulse: Float,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = verticalPadding.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkeletonBlock(
            Modifier.size(24.dp),
            reduceMotion,
            pulse,
            shape = MaterialTheme.shapes.small,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            SkeletonTextLine(0.55f, 24, 14, reduceMotion, pulse)
            SkeletonTextLine(0.4f, 20, 12, reduceMotion, pulse)
        }
        if (trailingButton) {
            Spacer(Modifier.width(12.dp))
            SkeletonBlock(
                Modifier.size(width = 84.dp, height = 40.dp),
                reduceMotion,
                pulse,
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.secondaryContainer,
            )
        }
    }
}

/** Full-width 56dp download button. */
@Composable
private fun DownloadButtonSkeleton(reduceMotion: Boolean, pulse: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
            ),
        contentAlignment = Alignment.Center,
    ) {
        SkeletonBlock(
            Modifier
                .width(120.dp)
                .height(textLineHeight(14)),
            reduceMotion,
            pulse,
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.5f),
        )
    }
}
