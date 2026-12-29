package com.wyzro.cassandra.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.wyzro.cassandra.R

/** Short explanation attached to the control or page it describes. */
data class FeatureInfo(
    val title: String,
    val body: String,
    val docsUrl: String? = null,
)

/** Small inline info action for a simple feature row. */
@Composable
fun FeatureInfoButton(info: FeatureInfo) {
    var showInfo by rememberSaveable(info.title) { mutableStateOf(false) }
    IconButton(onClick = { showInfo = true }) {
        Icon(
            Icons.Filled.Info,
            contentDescription = stringResource(R.string.info_about, info.title),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (showInfo) {
        FeatureInfoDialog(info = info, onDismiss = { showInfo = false })
    }
}

/**
 * Documentation summary shown at the top of a dedicated configuration
 * page, directly above the controls it explains.
 */
@Composable
fun FeatureDocsSummary(info: FeatureInfo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(
        modifier = modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            info.body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (info.docsUrl != null) {
            TextButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, info.docsUrl.toUri()),
                        )
                    }
                },
            ) {
                Text(stringResource(R.string.info_open_docs))
            }
        }
    }
}

@Composable
private fun FeatureInfoDialog(info: FeatureInfo, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(info.title) },
        text = { Text(info.body) },
        confirmButton = {
            if (info.docsUrl != null) {
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, info.docsUrl.toUri()),
                            )
                        }
                        onDismiss()
                    },
                ) {
                    Text(stringResource(R.string.info_open_docs))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.info_close))
            }
        },
    )
}
