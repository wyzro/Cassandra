package com.wyzro.cassandra.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.wyzro.cassandra.ui.PreviewSkeleton
import com.wyzro.cassandra.ui.SearchResultsSkeleton

/** Which real layout the loading skeleton mirrors. */
internal enum class ProbeSkeleton {
    NONE,
    PREVIEW,
    PREVIEW_CONTROLS,
    SEARCH_RESULTS,
}

/**
 * Loading state for a running probe: one flat line naming the real
 * stage the engine has reached, replaced in place as the stage
 * changes, above a skeleton of the layout that is coming. No card,
 * no stacked history, no engine or function names. Screen readers
 * get the same single stage as a polite live region.
 */
@Composable
internal fun ProbeLoadingState(
    fallbackStage: String,
    activity: List<ProbeActivity> = emptyList(),
    skeleton: ProbeSkeleton = ProbeSkeleton.NONE,
    showThumbnails: Boolean = true,
    reduceMotion: Boolean = false,
) {
    val latest = activity.lastOrNull()
    val targetStage = latest?.let { probeActivityText(it) }
        ?.takeIf { it.isNotBlank() }
        ?: fallbackStage
    // Process lines arrive in bursts; each stage stays readable
    // for a beat instead of flashing past or spamming TalkBack.
    var stageText by remember { mutableStateOf(targetStage) }
    LaunchedEffect(targetStage) {
        if (stageText != targetStage) {
            kotlinx.coroutines.delay(600)
            stageText = targetStage
        }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!reduceMotion) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(18.dp)
                        .clearAndSetSemantics { },
                    strokeWidth = 2.dp,
                )
            } else {
                Spacer(Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            AnimatedContent(
                targetState = stageText,
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(tween(durationMillis = 0)) togetherWith
                            fadeOut(tween(durationMillis = 0))
                    } else {
                        (
                            fadeIn(tween(durationMillis = 220)) +
                                slideInVertically(
                                    tween(durationMillis = 220),
                                ) { it / 2 }
                            ) togetherWith (
                            fadeOut(tween(durationMillis = 160)) +
                                slideOutVertically(
                                    tween(durationMillis = 160),
                                ) { -it / 2 }
                            )
                    }
                },
                label = "probeStage",
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = stageText
                    },
            ) { text ->
                Text(
                    text,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when (skeleton) {
            ProbeSkeleton.NONE -> Unit
            ProbeSkeleton.PREVIEW -> {
                Spacer(Modifier.height(16.dp))
                PreviewSkeleton(reduceMotion = reduceMotion)
            }
            ProbeSkeleton.PREVIEW_CONTROLS -> {
                Spacer(Modifier.height(16.dp))
                PreviewSkeleton(
                    controlsOnly = true,
                    reduceMotion = reduceMotion,
                )
            }
            ProbeSkeleton.SEARCH_RESULTS -> {
                Spacer(Modifier.height(12.dp))
                SearchResultsSkeleton(
                    rows = 4,
                    showThumbnails = showThumbnails,
                    reduceMotion = reduceMotion,
                )
            }
        }
    }
}

/**
 * One short technical phrase per real stage, built only from
 * validated tokens. Cookie values and engine versions never
 * reach the line.
 */
@Composable
internal fun probeActivityText(activity: ProbeActivity): String =
    when (activity.kind) {
        ProbeActivityKind.ENGINE -> ""
        ProbeActivityKind.RESOLVING ->
            if (activity.primary.isBlank()) {
                stringResource(R.string.probe_stage_resolving_link)
            } else {
                stringResource(
                    R.string.probe_stage_resolving_host,
                    activity.primary,
                )
            }
        ProbeActivityKind.EXTRACTOR ->
            if (activity.primary.isBlank()) {
                stringResource(R.string.probe_stage_resolving_link)
            } else {
                stringResource(
                    R.string.probe_stage_extractor,
                    activity.primary,
                )
            }
        ProbeActivityKind.WEBPAGE ->
            if (activity.primary.isBlank()) {
                stringResource(R.string.probe_stage_details)
            } else {
                stringResource(
                    R.string.probe_stage_webpage,
                    activity.primary,
                )
            }
        ProbeActivityKind.METADATA ->
            if (activity.primary.isBlank()) {
                stringResource(R.string.probe_stage_details)
            } else {
                stringResource(
                    R.string.probe_stage_metadata,
                    activity.primary,
                )
            }
        ProbeActivityKind.PLAYER ->
            stringResource(R.string.probe_stage_player)
        ProbeActivityKind.THUMBNAIL ->
            stringResource(R.string.probe_stage_thumbnail)
        ProbeActivityKind.FORMATS ->
            if (activity.primary.isBlank()) {
                stringResource(R.string.probe_stage_formats)
            } else {
                stringResource(
                    R.string.probe_stage_formats_count,
                    activity.primary,
                )
            }
        ProbeActivityKind.SUBTITLES ->
            if (activity.primary.isBlank()) {
                stringResource(R.string.probe_stage_subtitles)
            } else {
                stringResource(
                    R.string.probe_stage_subtitles_lang,
                    activity.primary,
                )
            }
        ProbeActivityKind.CHAPTERS ->
            stringResource(R.string.probe_stage_chapters)
        ProbeActivityKind.PLAYLIST -> when {
            activity.primary.isNotBlank() &&
                activity.secondary.isNotBlank() ->
                stringResource(
                    R.string.probe_stage_playlist_item,
                    activity.primary,
                    activity.secondary,
                )
            activity.secondary.isNotBlank() ->
                stringResource(
                    R.string.probe_stage_playlist_entries,
                    activity.secondary,
                )
            else -> stringResource(R.string.probe_stage_playlist)
        }
        ProbeActivityKind.SEARCH -> {
            val source = searchSourceLabel(activity.primary)
            if (source.isBlank()) {
                stringResource(R.string.search_searching)
            } else {
                stringResource(R.string.probe_stage_search, source)
            }
        }
        ProbeActivityKind.CHALLENGE ->
            stringResource(R.string.probe_stage_challenge)
        ProbeActivityKind.CHALLENGE_RESOLVED ->
            stringResource(R.string.probe_stage_challenge_resolved)
        ProbeActivityKind.CAPTCHA ->
            stringResource(R.string.probe_stage_captcha)
        ProbeActivityKind.CAPTCHA_RESOLVED ->
            stringResource(R.string.probe_stage_captcha_resolved)
        ProbeActivityKind.COOKIE_PROFILE ->
            if (activity.primary.isBlank()) {
                stringResource(R.string.probe_stage_cookie)
            } else {
                stringResource(
                    R.string.probe_stage_cookie_profile,
                    activity.primary,
                )
            }
        ProbeActivityKind.COOKIE_NONE ->
            stringResource(R.string.probe_stage_cookie_none)
        ProbeActivityKind.COOKIE_VALID ->
            stringResource(R.string.probe_stage_cookie_valid)
        ProbeActivityKind.COOKIE_REJECTED ->
            stringResource(R.string.probe_stage_cookie_rejected)
        ProbeActivityKind.PO_TOKEN ->
            stringResource(R.string.probe_stage_po_token)
        ProbeActivityKind.RATE_LIMIT ->
            stringResource(R.string.probe_stage_rate_limit)
        ProbeActivityKind.LOGIN_GATE ->
            stringResource(R.string.probe_stage_login_gate)
        ProbeActivityKind.AGE_GATE ->
            stringResource(R.string.probe_stage_age_gate)
        ProbeActivityKind.RETRY ->
            if (activity.primary.isNotBlank() &&
                activity.secondary.isNotBlank()
            ) {
                stringResource(
                    R.string.probe_stage_retry_count,
                    activity.primary,
                    activity.secondary,
                )
            } else {
                stringResource(R.string.probe_stage_retry)
            }
    }

/** Display name for a search source or extractor token. */
private fun searchSourceLabel(token: String): String =
    when (token.trim().lowercase()) {
        "youtube" -> "YouTube"
        "soundcloud" -> "SoundCloud"
        "bilibili" -> "Bilibili"
        "niconico", "nicovideo" -> "NicoNico"
        // Known source labels set by the controller; any other
        // extractor token is a function name and never displayed.
        "youtube music" -> "YouTube Music"
        else -> ""
    }
