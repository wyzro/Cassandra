package com.wyzro.cassandra.feature.changelog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R

/**
 * What's New for the installed version: a stock Material dialog with
 * a few highlights. Confirming closes it for good; closing it with
 * back or the scrim leaves the quiet Home notice instead.
 */
@Composable
fun WhatsNewDialog(
    versionName: String,
    onGotIt: () -> Unit,
    onDismiss: () -> Unit,
    onViewFullChangelog: () -> Unit,
) {
    val entry = Changelog.entryFor(versionName)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Filled.Star,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(stringResource(R.string.whats_new_title, versionName))
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val highlights = entry?.highlights ?: listOf(
                    R.string.changelog_generic_1,
                    R.string.changelog_generic_2,
                )
                highlights.forEach { highlight ->
                    HighlightRow(stringResource(highlight))
                }
            }
        },
        confirmButton = {
            Button(onClick = onGotIt) {
                Text(stringResource(R.string.whats_new_got_it))
            }
        },
        dismissButton = {
            TextButton(onClick = onViewFullChangelog) {
                Text(stringResource(R.string.whats_new_full_changelog))
            }
        },
    )
}

/** Recent releases, reopened any time from About. */
@Composable
fun ChangelogDialog(
    currentVersionName: String,
    onDismiss: () -> Unit,
    onViewFullChangelog: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Filled.Star,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(stringResource(R.string.whats_new_about_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Changelog.entries
                    .filter { entry ->
                        compareVersions(
                            entry.versionName,
                            currentVersionName,
                        ) <= 0
                    }
                    .forEach { entry ->
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(
                                R.string.whats_new_version,
                                entry.versionName,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        entry.highlights.forEach { highlight ->
                            HighlightRow(stringResource(highlight))
                        }
                    }
                }
                if (Changelog.entryFor(currentVersionName) == null) {
                    Text(
                        stringResource(R.string.changelog_generic_1),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.whats_new_got_it))
            }
        },
        dismissButton = {
            TextButton(onClick = onViewFullChangelog) {
                Text(stringResource(R.string.whats_new_full_changelog))
            }
        },
    )
}

@Composable
private fun HighlightRow(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Filled.Star,
            contentDescription = null,
            modifier = Modifier.size(16.dp).padding(top = 3.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Quiet Home notice left behind when the What's New popup was
 * closed without confirming. Tonal card, never modal, and it never
 * stacks under the update banner.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WhatsNewNotice(
    versionName: String,
    onView: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp).padding(top = 2.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                ) {
                    Text(
                        stringResource(
                            R.string.whats_new_notice_title,
                            versionName,
                        ),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.whats_new_notice_body),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement =
                    Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.dismiss))
                }
                Button(onClick = onView) {
                    Text(stringResource(R.string.whats_new_view))
                }
            }
        }
    }
}

private fun compareVersions(left: String, right: String): Int {
    val leftParts = left.substringBefore("-").split(".")
        .map { it.toIntOrNull() ?: 0 }
    val rightParts = right.substringBefore("-").split(".")
        .map { it.toIntOrNull() ?: 0 }
    for (index in 0 until maxOf(leftParts.size, rightParts.size)) {
        val diff = leftParts.getOrElse(index) { 0 } -
            rightParts.getOrElse(index) { 0 }
        if (diff != 0) return diff
    }
    return 0
}
