package com.wyzro.cassandra.feature.onboarding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.settings.DestinationSettings
import com.wyzro.cassandra.ui.icons.filled.Engineering
import com.wyzro.cassandra.ui.icons.filled.FolderOpen

private const val STEP_DESTINATION = 0
private const val STEP_NOTIFICATIONS = 1
private const val STEP_ENGINE = 2
private const val STEP_COUNT = 3

/**
 * First-run setup: download destination, notifications, and engine
 * preparation. Every step is optional and the whole flow can be
 * skipped; choices are saved as they are made, and finishing or
 * skipping records the onboarding version so it is not shown again.
 */
@Composable
fun OnboardingScreen(
    destination: DestinationSettings,
    engineVersion: String,
    onDestinationChange: (String, String) -> Unit,
    onNotificationsEnabledChange: (Boolean) -> Unit,
    onInitializeEngine: () -> Unit,
    onComplete: () -> Unit,
) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(STEP_DESTINATION) }
    com.wyzro.cassandra.ui.PredictiveBack(enabled = step > STEP_DESTINATION) { step -= 1 }
    var enginePrepareRequested by rememberSaveable { mutableStateOf(false) }
    // "granted", "denied", or "" before the user decides. On Android
    // versions without a notification permission it starts granted.
    var permissionState by rememberSaveable {
        mutableStateOf(
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                "granted"
            } else {
                ""
            },
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionState = if (granted) "granted" else "denied"
        onNotificationsEnabledChange(granted)
    }
    val destinationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            val label = DocumentFile.fromTreeUri(context, uri)?.name
                ?: uri.lastPathSegment
                ?: "Selected folder"
            onDestinationChange(uri.toString(), label)
        }
    }

    Scaffold { padding ->
        com.wyzro.cassandra.ui.AdaptivePage(
            modifier = Modifier.padding(padding),
        ) { layout ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = layout.pagePadding, vertical = 16.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(
                        R.string.onboarding_step,
                        step + 1,
                        STEP_COUNT,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onComplete) {
                    Text(stringResource(R.string.onboarding_skip))
                }
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (step + 1).toFloat() / STEP_COUNT },
                modifier = Modifier.fillMaxWidth(),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (step) {
                    STEP_DESTINATION -> {
                        Icon(
                            Icons.Filled.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            stringResource(R.string.onboarding_destination_title),
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            stringResource(
                                R.string.onboarding_destination_body,
                                destination.destinationLabel,
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        FilledTonalButton(
                            onClick = { destinationLauncher.launch(null) },
                        ) {
                            Text(stringResource(R.string.onboarding_choose_folder))
                        }
                        if (destination.destinationUri.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    onDestinationChange("", "Download/Cassandra")
                                },
                            ) {
                                Text(
                                    stringResource(
                                        R.string.onboarding_use_default_folder,
                                    ),
                                )
                            }
                        }
                    }
                    STEP_NOTIFICATIONS -> {
                        Icon(
                            Icons.Filled.Notifications,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            stringResource(R.string.onboarding_notifications_title),
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            stringResource(R.string.onboarding_notifications_body),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        when (permissionState) {
                            "granted" -> Text(
                                stringResource(
                                    R.string.onboarding_notifications_on,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            "denied" -> Text(
                                stringResource(
                                    R.string.onboarding_notifications_off,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            else -> FilledTonalButton(
                                onClick = {
                                    permissionLauncher.launch(
                                        Manifest.permission.POST_NOTIFICATIONS,
                                    )
                                },
                            ) {
                                Text(
                                    stringResource(
                                        R.string.onboarding_allow_notifications,
                                    ),
                                )
                            }
                        }
                    }
                    else -> {
                        Icon(
                            Icons.Filled.Engineering,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            stringResource(R.string.onboarding_engine_title),
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            stringResource(
                                R.string.onboarding_engine_body,
                                engineVersion.ifBlank {
                                    stringResource(
                                        R.string.onboarding_engine_bundled,
                                    )
                                },
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        FilledTonalButton(
                            onClick = {
                                enginePrepareRequested = true
                                onInitializeEngine()
                            },
                            enabled = !enginePrepareRequested,
                        ) {
                            if (enginePrepareRequested) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                stringResource(
                                    if (enginePrepareRequested) {
                                        R.string.onboarding_engine_preparing
                                    } else {
                                        R.string.home_prepare_engine
                                    },
                                ),
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (step > STEP_DESTINATION) {
                    FilledTonalButton(
                        onClick = { step-- },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.onboarding_back))
                    }
                }
                Button(
                    onClick = {
                        if (step < STEP_ENGINE) step++ else onComplete()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        stringResource(
                            if (step < STEP_ENGINE) {
                                R.string.onboarding_continue
                            } else {
                                R.string.onboarding_finish
                            },
                        ),
                    )
                }
            }
        }
        }
    }
}
