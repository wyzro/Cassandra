package com.wyzro.cassandra.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.feature.ProbeActivity
import com.wyzro.cassandra.feature.ProbeActivityKind
import com.wyzro.cassandra.ui.SkeletonList

/**
 * Loading state for a running probe: title, one honest detail line,
 * and a live ticker of the real stages the engine has reached.
 * Screen readers get a polite summary that only changes when the
 * stage kind changes; the ticker lines themselves are decorative
 * and never announced one by one.
 */
@Composable
internal fun ProbeLoadingState(
    title: String,
    detail: String = "",
    activity: List<ProbeActivity> = emptyList(),
    rows: Int = 0,
    reduceMotion: Boolean = false,
    cancelLabel: String? = null,
    onCancel: (() -> Unit)? = null,
    maxActivityLines: Int = ProbeActivityLog.MAX_LINES,
) {
    val visibleActivity = activity.takeLast(maxActivityLines.coerceAtLeast(1))
    // Elapsed time is the one stage that always moves, even while
    // the engine library has not streamed a new process line yet.
    // It stays out of the TalkBack summary so it cannot spam.
    var elapsedSeconds by remember(title) { mutableStateOf(0L) }
    LaunchedEffect(title) {
        val startedAt = System.currentTimeMillis()
        while (true) {
            elapsedSeconds =
                (System.currentTimeMillis() - startedAt) / 1_000
            kotlinx.coroutines.delay(1_000)
        }
    }
    val latest = visibleActivity.lastOrNull()
    val latestText = latest?.let { probeActivityText(it) }.orEmpty()
    var announcedStage by remember(title) { mutableStateOf("") }
    LaunchedEffect(latest?.kind) {
        if (latestText.isNotBlank()) announcedStage = latestText
    }
    val summary = if (announcedStage.isBlank()) {
        title
    } else {
        "$title. $announcedStage"
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = summary
                    },
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val detailWithElapsed = listOf(
                    detail,
                    probeElapsedLabel(elapsedSeconds),
                ).filter { it.isNotBlank() }.joinToString(" · ")
                if (detailWithElapsed.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        detailWithElapsed,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (cancelLabel != null && onCancel != null) {
                TextButton(onClick = onCancel) {
                    Text(cancelLabel)
                }
            }
        }
        if (visibleActivity.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            ProbeActivityTicker(visibleActivity, reduceMotion)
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

/**
 * Latest stages, one line each, newest at the bottom with a stock
 * progress spinner; finished stages settle to a check and fade back.
 * Reduced motion removes the entrance animation and the spinner.
 */
@Composable
internal fun ProbeActivityTicker(
    activity: List<ProbeActivity>,
    reduceMotion: Boolean = false,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { },
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier
                .then(
                    if (reduceMotion) {
                        Modifier
                    } else {
                        Modifier.animateContentSize(
                            animationSpec = tween(durationMillis = 220),
                        )
                    },
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            activity.forEachIndexed { index, line ->
                val isLatest = index == activity.lastIndex
                val age = activity.lastIndex - index
                val lineAlpha = when (age) {
                    0 -> 1f
                    1 -> 0.78f
                    2 -> 0.62f
                    else -> 0.48f
                }
                AnimatedVisibility(
                    visible = true,
                    enter = if (reduceMotion) {
                        fadeIn(animationSpec = tween(durationMillis = 0))
                    } else {
                        fadeIn(animationSpec = tween(durationMillis = 220)) +
                            slideInVertically(
                                animationSpec = tween(durationMillis = 220),
                                initialOffsetY = { it / 2 },
                            )
                    },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier.size(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                isLatest && !reduceMotion ->
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                    )
                                isLatest -> Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(
                                            MaterialTheme.colorScheme.primary,
                                            CircleShape,
                                        ),
                                )
                                else -> Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .alpha(lineAlpha),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            probeActivityText(line),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (isLatest) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Normal
                            },
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = lineAlpha),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun probeActivityText(activity: ProbeActivity): String {
    val primary = activity.primary
    val secondary = activity.secondary
    return when (activity.kind) {
        ProbeActivityKind.ENGINE -> listOf(
            if (primary.isBlank()) "yt-dlp" else "yt-dlp $primary",
            secondary,
        ).filter { it.isNotBlank() }.joinToString(" · ")
        ProbeActivityKind.RESOLVING -> when {
            primary.isNotBlank() && secondary.isNotBlank() ->
                stringResource(R.string.probe_stage_extractor_host, primary, secondary)
            secondary.isNotBlank() ->
                stringResource(R.string.probe_stage_resolving, secondary)
            primary.isNotBlank() ->
                stringResource(R.string.probe_stage_extractor, primary)
            else -> stringResource(R.string.probe_stage_resolving_link)
        }
        ProbeActivityKind.EXTRACTOR ->
            if (primary.isBlank()) {
                stringResource(R.string.probe_stage_resolving_link)
            } else {
                stringResource(R.string.probe_stage_extractor, primary)
            }
        ProbeActivityKind.WEBPAGE -> withExtractor(
            primary,
            stringResource(R.string.probe_stage_webpage),
        )
        ProbeActivityKind.METADATA -> withExtractor(
            primary,
            stringResource(R.string.probe_stage_metadata),
        )
        ProbeActivityKind.PLAYER -> withExtractor(
            primary,
            stringResource(R.string.probe_stage_player),
        )
        ProbeActivityKind.FORMATS -> {
            val count = primary.toIntOrNull()
            if (count == null) {
                stringResource(R.string.probe_stage_formats)
            } else {
                pluralStringResource(R.plurals.probe_stage_formats_count, count, count)
            }
        }
        ProbeActivityKind.SUBTITLES -> if (primary.isBlank()) {
            stringResource(R.string.probe_stage_subtitles)
        } else {
            stringResource(R.string.probe_stage_subtitles_language, primary)
        }
        ProbeActivityKind.CHAPTERS ->
            stringResource(R.string.probe_stage_chapters)
        ProbeActivityKind.THUMBNAIL ->
            stringResource(R.string.probe_stage_thumbnail)
        ProbeActivityKind.PLAYLIST -> when {
            primary.isNotBlank() && secondary.isNotBlank() ->
                stringResource(R.string.probe_stage_playlist_item, primary, secondary)
            secondary.toIntOrNull() != null -> pluralStringResource(
                R.plurals.probe_stage_playlist_count,
                secondary.toInt(),
                secondary.toInt(),
            )
            else -> stringResource(R.string.probe_stage_playlist)
        }
        ProbeActivityKind.SEARCH -> when {
            primary.isNotBlank() && secondary.isNotBlank() ->
                stringResource(R.string.probe_stage_search_query, primary, secondary)
            primary.isNotBlank() ->
                stringResource(R.string.probe_stage_search, primary)
            else -> stringResource(R.string.search_searching)
        }
        ProbeActivityKind.CHALLENGE -> if (primary.isBlank()) {
            stringResource(R.string.probe_stage_challenge)
        } else {
            stringResource(R.string.probe_stage_challenge_runtime, primary)
        }
        ProbeActivityKind.COOKIE_PROFILE -> when {
            primary.isNotBlank() && secondary.isNotBlank() ->
                stringResource(R.string.probe_stage_cookie_profile_site, primary, secondary)
            primary.isNotBlank() ->
                stringResource(R.string.probe_stage_cookie_profile, primary)
            secondary.isNotBlank() ->
                stringResource(R.string.probe_stage_cookie_site, secondary)
            else -> stringResource(R.string.probe_stage_cookie_applied)
        }
        ProbeActivityKind.RETRY -> when {
            primary.isNotBlank() && secondary.isNotBlank() ->
                stringResource(R.string.probe_stage_retry_attempt, primary, secondary)
            primary.isNotBlank() ->
                stringResource(R.string.probe_stage_retry_count, primary)
            else -> stringResource(R.string.probe_stage_retry)
        }
    }
}

private fun withExtractor(extractor: String, stage: String): String =
    if (extractor.isBlank()) stage else "$extractor · $stage"

/** Blank for the first moments, then seconds, then minutes. */
internal fun probeElapsedLabel(elapsedSeconds: Long): String = when {
    elapsedSeconds < 2 -> ""
    elapsedSeconds < 60 -> "${elapsedSeconds}s"
    else -> "${elapsedSeconds / 60}:${(elapsedSeconds % 60)
        .toString().padStart(2, '0')}"
}
