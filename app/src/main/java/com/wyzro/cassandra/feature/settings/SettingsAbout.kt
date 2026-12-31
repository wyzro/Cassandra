package com.wyzro.cassandra.feature.settings

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.AppUpdateChannel
import com.wyzro.cassandra.core.model.UpdateErrorKind
import com.wyzro.cassandra.core.model.UpdateInfo
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingActions
import com.wyzro.cassandra.ui.SettingDivider
import com.wyzro.cassandra.ui.SettingDropdown
import com.wyzro.cassandra.ui.SettingNote
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.icons.filled.Description
import com.wyzro.cassandra.ui.icons.filled.Engineering
import com.wyzro.cassandra.ui.icons.filled.Schedule
import com.wyzro.cassandra.ui.icons.filled.SystemUpdate
import java.io.File

@Composable
private fun updateErrorMessage(kind: String?): String = stringResource(
    when (kind) {
        UpdateErrorKind.HTTP.name -> R.string.update_error_http
        UpdateErrorKind.INVALID_ASSET.name -> R.string.update_error_invalid
        UpdateErrorKind.NO_ASSET.name -> R.string.update_error_no_asset
        UpdateErrorKind.CHECKSUM.name -> R.string.update_error_checksum
        UpdateErrorKind.PACKAGE.name -> R.string.update_error_package
        UpdateErrorKind.BUSY.name -> R.string.update_error_busy
        else -> R.string.update_error_network
    },
)

/**
 * Stateless About section: app identity and engine facts, and the
 * self-update controls. Update state and orchestration live in the
 * ViewModel; this only renders state and forwards intents.
 */
@Composable
internal fun AboutSection(
    engineVersion: String,
    appUpdateChannel: AppUpdateChannel,
    appVersion: String,
    appUpdate: AppUpdateState,
    resumeTick: Int,
    onShowLicense: () -> Unit,
    onShowNotices: () -> Unit,
    onShowWhatsNew: () -> Unit = {},
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (
        canInstall: () -> Boolean,
        onInstallReady: (File) -> Unit,
        onInstallPermissionNeeded: () -> Unit,
    ) -> Unit,
    onInstallFailed: () -> Unit,
    onAppUpdateChannelChange: (AppUpdateChannel) -> Unit = {},
    canInstallPackages: () -> Boolean = { false },
    openPackageInstaller: (String) -> Boolean = { false },
    openInstallPermissionSettings: () -> Boolean = { false },
) {
    val context = LocalContext.current
    val canInstallNow = remember(resumeTick) { canInstallPackages() }
    val updateInfo = appUpdate.info
    val updatePhase = appUpdate.phase
    val updateBusy = appUpdate.busy
    val updateProgress = appUpdate.progress
    val updateErrorKind = appUpdate.errorKind
    val downloadedApkPath = appUpdate.downloadedApkPath
    fun openUrl(url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
    fun launchInstaller(apk: File) {
        if (!openPackageInstaller(apk.absolutePath)) onInstallFailed()
    }
    fun checkForUpdate() = onCheckUpdate()
    fun downloadUpdate(info: UpdateInfo) {
        onDownloadUpdate(
            canInstallPackages,
            { apk ->
                if (canInstallPackages()) {
                    launchInstaller(apk)
                } else {
                    openInstallPermissionSettings()
                }
            },
            { openInstallPermissionSettings() },
        )
    }

Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(MaterialTheme.shapes.large)
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .scale(1.45f),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.about_tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.about_version) + " " + appVersion,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    SectionTitle(stringResource(R.string.settings_section_app_info))
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingRow(
            icon = Icons.Filled.Person,
            title = stringResource(R.string.about_creator),
            subtitle = stringResource(R.string.about_creator_value),
            value = stringResource(R.string.about_github),
            onClick = { openUrl("https://github.com/wyzro") },
        )
        SettingRow(
            icon = Icons.Filled.Info,
            title = stringResource(R.string.about_license),
            subtitle = stringResource(R.string.about_license_value),
            onClick = onShowLicense,
        )
        SettingRow(
            icon = Icons.Filled.Description,
            title = stringResource(R.string.about_terms),
            subtitle = stringResource(R.string.about_terms_sub),
            onClick = {
                openUrl("https://github.com/wyzro/Cassandra/blob/main/TERMS.md")
            },
        )
        SettingRow(
            icon = Icons.Filled.Engineering,
            title = stringResource(R.string.about_engine),
            subtitle = engineVersion.ifBlank {
                stringResource(R.string.about_engine_unknown)
            },
        )
        SettingRow(
            icon = Icons.Filled.Settings,
            title = stringResource(R.string.ui_third_party_notices),
            onClick = onShowNotices,
        )
        SettingRow(
            icon = Icons.Filled.Star,
            title = stringResource(R.string.whats_new_about_title),
            subtitle = stringResource(R.string.whats_new_about_sub),
            value = appVersion,
            onClick = onShowWhatsNew,
        )
    }

    SectionTitle(stringResource(R.string.settings_section_updates))
    Column(modifier = Modifier.fillMaxWidth()) {
        val stableLabel = stringResource(R.string.app_update_stable)
        val betaLabel = stringResource(R.string.app_update_beta)
        SettingDropdown(
            icon = Icons.Filled.Schedule,
            title = stringResource(R.string.app_update_channel),
            subtitle = stringResource(R.string.app_update_channel_sub),
            value = appUpdateChannel,
            options = AppUpdateChannel.entries,
            optionLabel = { channel ->
                when (channel) {
                    AppUpdateChannel.STABLE -> stableLabel
                    AppUpdateChannel.BETA -> betaLabel
                }
            },
            onValueChange = onAppUpdateChannelChange,
        )
        SettingRow(
            icon = Icons.Filled.SystemUpdate,
            title = stringResource(R.string.update_check),
            subtitle = when (updatePhase) {
                "checking" -> stringResource(R.string.update_checking)
                "latest" -> stringResource(R.string.update_latest)
                "downloading" -> stringResource(R.string.update_downloading)
                else -> stringResource(R.string.about_version) + " " + appVersion
            },
            onClick = if (updateBusy) null else ({ checkForUpdate() }),
            // An action, not a destination: no navigation chevron.
        )
        if (updatePhase == "checking") {
            // A plain bar: the default indicator adds a track gap and a stop dot.
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                gapSize = 0.dp,
            )
        }
        if (updatePhase == "error" && updateInfo == null) {
            SettingNote(updateErrorMessage(updateErrorKind), color = MaterialTheme.colorScheme.error)
            SettingActions {
                Action { modifier ->
                    FilledTonalButton(
                        onClick = { checkForUpdate() },
                        modifier = modifier,
                    ) {
                        Text(stringResource(R.string.update_retry))
                    }
                }
            }
        }
        updateInfo?.let { info ->
            SettingDivider()
            Column(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            ) {
                Text(
                    stringResource(R.string.update_available, info.version),
                    style = MaterialTheme.typography.titleSmall,
                )
                if (info.notes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        info.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (updatePhase == "downloading" && updateProgress >= 0f) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { updateProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${(updateProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (updatePhase == "error") {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        updateErrorMessage(updateErrorKind),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            SettingActions {
                if (!canInstallNow) {
                    Action { modifier ->
                        FilledTonalButton(
                            onClick = { openInstallPermissionSettings() },
                            modifier = modifier,
                        ) {
                            Text(stringResource(R.string.update_allow_install))
                        }
                    }
                }
                Action { modifier ->
                    Button(
                        onClick = { downloadUpdate(info) },
                        enabled = !updateBusy,
                        modifier = modifier,
                    ) {
                        Text(
                            stringResource(
                                when {
                                    downloadedApkPath.isNotBlank() ->
                                        R.string.update_install
                                    updatePhase == "error" -> R.string.update_retry
                                    else -> R.string.update_download_install
                                },
                            ),
                        )
                    }
                }
            }
            SettingNote(stringResource(R.string.update_install_note))
        }
    }
    }
}
