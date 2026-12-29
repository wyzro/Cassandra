package com.wyzro.cassandra.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.UpdateSeverity
import com.wyzro.cassandra.core.model.UpdateErrorKind
import com.wyzro.cassandra.feature.settings.AppUpdateState
import com.wyzro.cassandra.feature.settings.UpdateBannerState
import com.wyzro.cassandra.ui.icons.filled.SystemUpdate
import java.io.File

/**
 * Compact Home prompt for an available app update. Stock tonal card,
 * never modal: downloads stay usable, "Later" snoozes the prompt,
 * and the download itself is the shared About flow, so progress and
 * install state stay in one place.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UpdateBanner(
    banner: UpdateBannerState,
    appUpdate: AppUpdateState,
    onLater: () -> Unit,
    onDownload: (
        canInstall: () -> Boolean,
        onInstallReady: (File) -> Unit,
        onInstallPermissionNeeded: () -> Unit,
    ) -> Unit,
    onInstallFailed: () -> Unit,
    canInstallPackages: () -> Boolean,
    openPackageInstaller: (String) -> Boolean,
    openInstallPermissionSettings: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val veryOld = banner.severity == UpdateSeverity.VERY_OLD
    val container = if (veryOld) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val onContainer = if (veryOld) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    // Install permission can change while the user is in system
    // settings; re-read it whenever Home resumes.
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val canInstallNow = remember(resumeTick) { canInstallPackages() }
    val downloading = appUpdate.phase == "downloading"
    val downloaded = appUpdate.downloadedApkPath.isNotBlank()
    val failed = appUpdate.phase == "error" &&
        appUpdate.info?.version == banner.version

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = container,
            contentColor = onContainer,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Filled.SystemUpdate,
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
                            if (veryOld) {
                                R.string.update_banner_old_title
                            } else {
                                R.string.update_banner_title
                            },
                        ),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(
                            if (veryOld) {
                                R.string.update_banner_old_body
                            } else {
                                R.string.update_banner_body
                            },
                            banner.version,
                            banner.currentVersion,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (downloading) {
                Spacer(Modifier.height(12.dp))
                if (appUpdate.progress >= 0f) {
                    LinearProgressIndicator(
                        progress = { appUpdate.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(
                            R.string.update_banner_downloading,
                            (appUpdate.progress * 100).toInt(),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                } else {
                    Text(
                        stringResource(R.string.update_downloading),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onLater,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = onContainer,
                        ),
                    ) {
                        Text(stringResource(R.string.update_banner_later))
                    }
                }
            } else {
                if (failed) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(
                            when (appUpdate.errorKind) {
                                UpdateErrorKind.HTTP.name ->
                                    R.string.update_error_http
                                UpdateErrorKind.INVALID_ASSET.name ->
                                    R.string.update_error_invalid
                                UpdateErrorKind.NO_ASSET.name ->
                                    R.string.update_error_no_asset
                                UpdateErrorKind.CHECKSUM.name ->
                                    R.string.update_error_checksum
                                UpdateErrorKind.PACKAGE.name ->
                                    R.string.update_error_package
                                UpdateErrorKind.BUSY.name ->
                                    R.string.update_error_busy
                                else -> R.string.update_error_network
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement =
                        Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(
                        onClick = onLater,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = onContainer,
                        ),
                    ) {
                        Text(stringResource(R.string.update_banner_later))
                    }
                    if (!canInstallNow) {
                        FilledTonalButton(
                            onClick = { openInstallPermissionSettings() },
                        ) {
                            Text(stringResource(R.string.update_allow_install))
                        }
                    }
                    Button(
                        onClick = {
                            onDownload(
                                canInstallPackages,
                                { apk ->
                                    if (!canInstallPackages()) {
                                        openInstallPermissionSettings()
                                    } else if (
                                        !openPackageInstaller(apk.absolutePath)
                                    ) {
                                        onInstallFailed()
                                    }
                                },
                                { openInstallPermissionSettings() },
                            )
                        },
                        enabled = !appUpdate.busy,
                    ) {
                        Text(
                            stringResource(
                                when {
                                    downloaded -> R.string.update_install
                                    failed -> R.string.update_retry
                                    else -> R.string.update_banner_action
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}
