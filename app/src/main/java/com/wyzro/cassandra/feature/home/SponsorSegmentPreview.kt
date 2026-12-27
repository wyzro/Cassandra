package com.wyzro.cassandra.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.SponsorSegment
import com.wyzro.cassandra.ui.SectionTitle
import java.util.Locale

/**
 * SponsorBlock segments on a stock seekbar: the slider shows where a
 * segment sits in the video, chips jump to a segment, and the list
 * below gives every segment's times.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SponsorSegmentPreview(
    segments: List<SponsorSegment>,
    durationSeconds: Long,
    modifier: Modifier = Modifier,
) {
    if (segments.isEmpty()) return
    val duration = maxOf(
        durationSeconds.toFloat(),
        segments.maxOf { it.endSeconds }.toFloat(),
        1f,
    )
    var position by remember(segments) { mutableFloatStateOf(0f) }
    var selected by remember(segments) { mutableStateOf<SponsorSegment?>(null) }
    Column(modifier = modifier.fillMaxWidth()) {
        SectionTitle(stringResource(R.string.edit_segments_title))
        Slider(
            value = position.coerceIn(0f, duration),
            onValueChange = {
                position = it
                selected = segments.firstOrNull { segment ->
                    it >= segment.startSeconds && it <= segment.endSeconds
                }
            },
            valueRange = 0f..duration,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "${formatSegmentTime(position.toDouble())} / " +
                formatSegmentTime(duration.toDouble()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            segments.forEach { segment ->
                FilterChip(
                    border = null,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                    selected = selected == segment,
                    onClick = {
                        selected = segment
                        position = segment.startSeconds.toFloat()
                    },
                    label = {
                        Text(
                            stringResource(
                                R.string.edit_segment_range,
                                segmentCategoryLabel(segment.category),
                                formatSegmentTime(segment.startSeconds),
                                formatSegmentTime(segment.endSeconds),
                            ),
                        )
                    },
                    leadingIcon = if (selected == segment) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
        }
        segments.forEach { segment ->
            ListItem(
                headlineContent = { Text(segmentCategoryLabel(segment.category)) },
                supportingContent = {
                    Text(
                        "${formatSegmentTime(segment.startSeconds)} - " +
                            formatSegmentTime(segment.endSeconds),
                    )
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }
    }
}

internal fun segmentCategoryLabel(category: String): String =
    category.replace('_', ' ').replaceFirstChar { it.uppercase() }

internal fun formatSegmentTime(totalSeconds: Double): String {
    val seconds = totalSeconds.toLong().coerceAtLeast(0)
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val rest = seconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, rest)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, rest)
    }
}
