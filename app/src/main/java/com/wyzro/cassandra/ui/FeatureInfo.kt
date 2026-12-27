package com.wyzro.cassandra.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R

/**
 * Short in-app explanation for a feature that is not self-evident.
 * The row stays quiet in the list; the explanation and the optional
 * official documentation link open in a stock dialog.
 */
@Composable
fun FeatureInfoRow(
    title: String,
    body: String,
    docsUrl: String? = null,
) {
    var showInfo by rememberSaveable(title) { mutableStateOf(false) }
    val context = LocalContext.current
    ListItem(
        headlineContent = {
            Text(title, style = MaterialTheme.typography.bodyLarge)
        },
        supportingContent = {
            Text(
                stringResource(R.string.info_learn_more),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        leadingContent = {
            Box(
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = MaterialTheme.colorScheme.onSurface,
            supportingColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        modifier = Modifier.clickable { showInfo = true },
    )
    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                if (docsUrl != null) {
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(docsUrl)),
                                )
                            }
                            showInfo = false
                        },
                    ) {
                        Text(stringResource(R.string.info_open_docs))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showInfo = false }) {
                    Text(stringResource(R.string.info_close))
                }
            },
        )
    }
}
