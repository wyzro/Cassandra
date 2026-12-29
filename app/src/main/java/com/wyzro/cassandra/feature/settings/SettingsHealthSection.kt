package com.wyzro.cassandra.feature.settings

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.ui.BackgroundActivity
import com.wyzro.cassandra.ui.SettingNote
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingSwitch
import com.wyzro.cassandra.ui.icons.filled.BatteryChargingFull
import com.wyzro.cassandra.ui.icons.filled.Bolt
import com.wyzro.cassandra.ui.icons.filled.Checklist
import com.wyzro.cassandra.ui.icons.filled.CleaningServices
import com.wyzro.cassandra.ui.icons.filled.Cookie
import com.wyzro.cassandra.ui.icons.filled.Engineering
import com.wyzro.cassandra.ui.icons.filled.FileUpload
import com.wyzro.cassandra.ui.icons.filled.FolderOpen
import com.wyzro.cassandra.ui.icons.filled.Movie
import com.wyzro.cassandra.ui.icons.filled.Storage
import com.wyzro.cassandra.ui.icons.filled.WarningAmber
import com.wyzro.cassandra.ui.icons.filled.Wifi

/**
 * Health check, repair, verification, and diagnostics in Advanced.
 * Rows that need attention open the place where the problem is fixed.
 */
@Composable
internal fun SettingsHealthSection(
    state: HealthState,
    safeMode: Boolean,
    destinationUri: String,
    destinationLabel: String,
    cookieProfiles: List<CookieProfileUi>,
    appVersion: String,
    diagnosticsLauncher: ManagedActivityResultLauncher<String, Uri?>,
    actions: SettingsActions,
    onOpenCategory: (SettingsCategory) -> Unit,
    onOpenCookieProfiles: () -> Unit,
) {
    val context = LocalContext.current
    var showRepairConfirm by rememberSaveable { mutableStateOf(false) }

    fun snapshot(): HealthPlatformSnapshot =
        healthPlatformSnapshot(context, destinationUri, destinationLabel)

    fun cookies(): HealthCookieSummary =
        HealthCookieSummary.from(cookieProfiles, System.currentTimeMillis())

    Column(modifier = Modifier.fillMaxWidth()) {
        SettingSwitch(
            icon = Icons.Filled.Checklist,
            title = stringResource(R.string.settings_safe_mode),
            subtitle = stringResource(R.string.settings_safe_mode_sub),
            checked = safeMode,
            onCheckedChange = { enabled ->
                actions.updateSettings { it.copy(safeMode = enabled) }
            },
        )
        SettingRow(
            icon = Icons.Filled.Checklist,
            title = stringResource(R.string.health_check),
            subtitle = if (state.checkedAtMillis > 0) {
                stringResource(
                    R.string.health_checked_at,
                    Formatting.dateTime(state.checkedAtMillis),
                )
            } else {
                stringResource(R.string.health_check_sub)
            },
            enabled = !state.busy,
            trailing = {
                if (state.checking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
            },
            onClick = { actions.runHealthCheck(snapshot(), cookies()) },
        )
        state.results.forEach { result ->
            HealthResultRow(
                result = result,
                onFix = {
                    when (result.id) {
                        HealthCheckId.ENGINE ->
                            if (result.status == HealthStatus.ERROR) {
                                showRepairConfirm = true
                            } else {
                                actions.initializeEngine()
                            }
                        HealthCheckId.FFMPEG,
                        HealthCheckId.ARIA2C,
                        HealthCheckId.QUEUE,
                        HealthCheckId.CRASH,
                        HealthCheckId.SELF_TEST,
                        -> showRepairConfirm = true
                        HealthCheckId.STORAGE -> onOpenCategory(SettingsCategory.STORAGE)
                        HealthCheckId.NETWORK -> onOpenCategory(SettingsCategory.DOWNLOADS)
                        HealthCheckId.COOKIES -> onOpenCookieProfiles()
                        HealthCheckId.BATTERY -> BackgroundActivity.request(context)
                    }
                },
            )
        }
        // A stored crash or self-test result is shown even before the
        // first manual health check of this launch.
        if (state.results.isEmpty()) {
            state.crashReport?.let { crash ->
                HealthResultRow(
                    result = SettingsHealthLogic.crashResult(crash),
                    onFix = { showRepairConfirm = true },
                )
            }
            state.selfTest?.let { selfTest ->
                HealthResultRow(
                    result = SettingsHealthLogic.selfTestResult(
                        selfTest,
                        System.currentTimeMillis(),
                    ),
                    onFix = { showRepairConfirm = true },
                )
            }
        }
        SettingRow(
            icon = Icons.Filled.CleaningServices,
            title = stringResource(R.string.health_repair),
            subtitle = stringResource(R.string.health_repair_sub),
            enabled = !state.busy,
            trailing = {
                if (state.repairing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
            },
            onClick = { showRepairConfirm = true },
        )
        if (state.repairReport.isNotBlank()) {
            SettingNote(state.repairReport)
        }
        SettingRow(
            icon = Icons.Filled.Storage,
            title = stringResource(R.string.health_verify),
            subtitle = state.verification?.let { summary ->
                pluralStringResource(
                    R.plurals.health_verify_result,
                    summary.checkedCompleted,
                    summary.checkedCompleted,
                    summary.missing,
                    summary.corruptSuspect,
                )
            } ?: stringResource(R.string.health_verify_sub),
            enabled = !state.busy,
            trailing = {
                if (state.verifying) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
            },
            onClick = actions.verifyDownloads,
        )
        SettingRow(
            icon = Icons.Filled.FileUpload,
            title = stringResource(R.string.health_diagnostics),
            subtitle = stringResource(R.string.health_diagnostics_sub),
            onClick = {
                val request = HealthDiagnosticsRequest(
                    appVersion = appVersion,
                    androidRelease = Build.VERSION.RELEASE.orEmpty(),
                    androidSdk = Build.VERSION.SDK_INT,
                    abis = Build.SUPPORTED_ABIS.toList(),
                    platform = snapshot(),
                    cookies = cookies(),
                )
                actions.prepareDiagnosticsExport(request) {
                    diagnosticsLauncher.launch("cassandra-diagnostics.json")
                }
            },
        )
    }

    if (showRepairConfirm) {
        AlertDialog(
            onDismissRequest = { showRepairConfirm = false },
            title = { Text(stringResource(R.string.health_repair_confirm_title)) },
            text = { Text(stringResource(R.string.health_repair_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRepairConfirm = false
                        actions.repairApp()
                    },
                ) {
                    Text(stringResource(R.string.health_repair))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRepairConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun HealthResultRow(result: HealthCheckResult, onFix: () -> Unit) {
    val needsFix = result.status == HealthStatus.WARNING ||
        result.status == HealthStatus.ERROR
    SettingRow(
        icon = healthIcon(result.id),
        title = stringResource(
            when (result.id) {
                HealthCheckId.ENGINE -> R.string.health_engine
                HealthCheckId.FFMPEG -> R.string.health_ffmpeg
                HealthCheckId.ARIA2C -> R.string.health_aria2c
                HealthCheckId.STORAGE -> R.string.health_storage
                HealthCheckId.NETWORK -> R.string.health_network
                HealthCheckId.COOKIES -> R.string.health_cookies
                HealthCheckId.BATTERY -> R.string.health_battery
                HealthCheckId.QUEUE -> R.string.health_queue
                HealthCheckId.CRASH -> R.string.health_crash
                HealthCheckId.SELF_TEST -> R.string.health_self_test
            },
        ),
        subtitle = healthSubtitle(result),
        value = stringResource(
            when (result.status) {
                HealthStatus.OK -> R.string.health_status_ok
                HealthStatus.WARNING -> R.string.health_status_check
                HealthStatus.ERROR -> R.string.health_status_problem
                HealthStatus.UNKNOWN -> R.string.health_status_unknown
            },
        ),
        onClick = if (needsFix) onFix else null,
    )
}

@Composable
private fun healthSubtitle(result: HealthCheckResult): String = when (result.id) {
    HealthCheckId.ENGINE -> result.detail.ifBlank {
        stringResource(R.string.engine_version_pending)
    }
    HealthCheckId.FFMPEG -> stringResource(
        when (result.status) {
            HealthStatus.OK -> R.string.health_tool_available
            HealthStatus.UNKNOWN -> R.string.health_tool_unknown
            else -> R.string.health_ffmpeg_missing
        },
    )
    HealthCheckId.ARIA2C -> stringResource(
        when (result.status) {
            HealthStatus.OK -> R.string.health_tool_available
            HealthStatus.UNKNOWN -> R.string.health_tool_unknown
            else -> R.string.health_aria2c_missing
        },
    )
    HealthCheckId.STORAGE -> when (result.status) {
        HealthStatus.OK -> result.detail
        HealthStatus.UNKNOWN -> stringResource(R.string.health_storage_unknown)
        else -> stringResource(R.string.health_storage_not_writable, result.detail)
    }
    HealthCheckId.NETWORK -> stringResource(
        when {
            result.status == HealthStatus.OK -> R.string.health_network_ok
            result.detail == "metered" -> R.string.health_network_metered
            else -> R.string.health_network_offline
        },
    )
    HealthCheckId.COOKIES -> if (result.secondaryCount > 0) {
        pluralStringResource(
            R.plurals.health_cookies_attention,
            result.secondaryCount,
            result.count,
            result.secondaryCount,
        )
    } else {
        pluralStringResource(
            R.plurals.health_cookies_saved,
            result.count.coerceAtLeast(0),
            result.count.coerceAtLeast(0),
        )
    }
    HealthCheckId.BATTERY -> stringResource(
        if (result.status == HealthStatus.OK) {
            R.string.background_allowed
        } else {
            R.string.health_battery_restricted
        },
    )
    HealthCheckId.QUEUE -> if (result.count > 0) {
        pluralStringResource(
            R.plurals.health_queue_stuck,
            result.count,
            result.count,
        )
    } else {
        pluralStringResource(
            R.plurals.health_queue_ok,
            result.secondaryCount.coerceAtLeast(0),
            result.secondaryCount.coerceAtLeast(0),
        )
    }
    HealthCheckId.CRASH -> if (result.status == HealthStatus.OK) {
        stringResource(R.string.health_crash_none)
    } else {
        stringResource(
            R.string.health_crash_found,
            Formatting.dateTime(result.atMillis),
            result.detail,
        )
    }
    HealthCheckId.SELF_TEST -> when {
        result.status == HealthStatus.UNKNOWN ->
            stringResource(R.string.health_self_test_pending)
        result.detail == "stale" -> stringResource(
            R.string.health_self_test_stale,
            Formatting.dateTime(result.atMillis),
        )
        result.status == HealthStatus.OK -> stringResource(
            R.string.health_self_test_passed,
            Formatting.dateTime(result.atMillis),
        )
        else -> {
            val problems = result.detail.split(", ").map { code ->
                stringResource(
                    when (code) {
                        "engine" -> R.string.health_engine
                        "ffmpeg" -> R.string.health_ffmpeg
                        "aria2c" -> R.string.health_aria2c
                        "database" -> R.string.health_database
                        "storage" -> R.string.health_storage
                        "queue" -> R.string.health_queue
                        "crash" -> R.string.health_crash
                        else -> R.string.health_self_test
                    },
                )
            }
            stringResource(
                R.string.health_self_test_problem,
                Formatting.dateTime(result.atMillis),
                problems.joinToString(", "),
            )
        }
    }
}

private fun healthIcon(id: HealthCheckId): ImageVector = when (id) {
    HealthCheckId.ENGINE -> Icons.Filled.Engineering
    HealthCheckId.FFMPEG -> Icons.Filled.Movie
    HealthCheckId.ARIA2C -> Icons.Filled.Bolt
    HealthCheckId.STORAGE -> Icons.Filled.FolderOpen
    HealthCheckId.NETWORK -> Icons.Filled.Wifi
    HealthCheckId.COOKIES -> Icons.Filled.Cookie
    HealthCheckId.BATTERY -> Icons.Filled.BatteryChargingFull
    HealthCheckId.QUEUE -> Icons.Filled.Checklist
    HealthCheckId.CRASH -> Icons.Filled.WarningAmber
    HealthCheckId.SELF_TEST -> Icons.Filled.Checklist
}

/** Read network, battery, and destination state from Android. */
internal fun healthPlatformSnapshot(
    context: Context,
    destinationUri: String,
    destinationLabel: String,
): HealthPlatformSnapshot {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = connectivity?.activeNetwork?.let { network ->
        connectivity.getNetworkCapabilities(network)
    }
    val storageWritable = if (destinationUri.isBlank()) {
        // The default Download/Cassandra folder is published through
        // MediaStore, which needs mounted shared storage.
        Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED
    } else {
        runCatching {
            DocumentFile.fromTreeUri(context, destinationUri.toUri())?.canWrite()
        }.getOrNull()
    }
    return HealthPlatformSnapshot(
        storageWritable = storageWritable,
        destinationLabel = destinationLabel,
        networkAvailable = capabilities?.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_INTERNET,
        ) == true,
        meteredNetwork = capabilities != null &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true,
        batteryRestricted = !BackgroundActivity.isAllowed(context),
    )
}
