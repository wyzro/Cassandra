package com.wyzro.cassandra.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DeviceState
import com.wyzro.cassandra.core.model.DownloadGuard
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.PreflightRejection
import com.wyzro.cassandra.core.model.QueueBlockReason
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary

/** Localized label for every task status; the only status-to-text map. */
@Composable
fun downloadStatusLabel(status: TaskStatus): String = stringResource(
    when (status) {
        TaskStatus.DRAFT -> R.string.downloads_status_draft
        TaskStatus.READY -> R.string.downloads_status_ready
        TaskStatus.QUEUED -> R.string.downloads_status_queued
        TaskStatus.RUNNING -> R.string.downloads_status_running
        TaskStatus.PROBING -> R.string.downloads_status_probing
        TaskStatus.SCHEDULED -> R.string.downloads_status_scheduled
        TaskStatus.PAUSED -> R.string.downloads_status_paused
        TaskStatus.INTERRUPTED -> R.string.downloads_status_interrupted
        TaskStatus.CANCELING -> R.string.downloads_status_canceling
        TaskStatus.COMPLETED -> R.string.downloads_status_completed
        TaskStatus.FAILED -> R.string.downloads_status_failed
        TaskStatus.CANCELED -> R.string.downloads_status_canceled
    },
)

/** Display name for an extractor id, e.g. youtube becomes YouTube. */
fun extractorDisplayName(extractor: String): String =
    when (extractor.trim().lowercase()) {
        "youtube" -> "YouTube"
        "soundcloud" -> "SoundCloud"
        "bilibili" -> "Bilibili"
        "niconico" -> "NicoNico"
        "instagram" -> "Instagram"
        "tiktok" -> "TikTok"
        "twitter", "x" -> "X"
        "facebook" -> "Facebook"
        "twitch" -> "Twitch"
        "vimeo" -> "Vimeo"
        "reddit" -> "Reddit"
        else -> extractor.trim().replaceFirstChar { it.uppercase() }
    }

/** Localized label for every download phase. */
fun downloadPhaseLabelRes(phase: DownloadPhase): Int =
    when (phase) {
        DownloadPhase.QUEUED -> R.string.downloads_status_queued
        DownloadPhase.PROBING -> R.string.downloads_status_probing
        DownloadPhase.DOWNLOADING -> R.string.downloads_status_running
        DownloadPhase.DOWNLOADING_VIDEO -> R.string.phase_downloading_video
        DownloadPhase.DOWNLOADING_AUDIO -> R.string.phase_downloading_audio
        DownloadPhase.DOWNLOADING_FRAGMENTS -> R.string.phase_downloading_fragments
        DownloadPhase.POST_PROCESSING -> R.string.phase_post_processing
        DownloadPhase.MERGING -> R.string.phase_merging
        DownloadPhase.EXTRACTING_AUDIO -> R.string.phase_extracting_audio
        DownloadPhase.EMBEDDING -> R.string.phase_embedding
        DownloadPhase.PUBLISHING -> R.string.phase_publishing
        DownloadPhase.COMPLETED -> R.string.downloads_status_completed
        DownloadPhase.FAILED -> R.string.downloads_status_failed
    }

@Composable
fun downloadPhaseLabel(phase: DownloadPhase): String =
    stringResource(downloadPhaseLabelRes(phase))

@Composable
fun queueBlockReasonLabel(reason: QueueBlockReason): String = stringResource(
    when (reason) {
        QueueBlockReason.NO_NETWORK -> R.string.queue_blocked_no_network
        QueueBlockReason.WAITING_FOR_WIFI -> R.string.queue_blocked_wifi
        QueueBlockReason.METERED_NETWORK -> R.string.queue_blocked_metered
        QueueBlockReason.WAITING_FOR_CHARGING -> R.string.queue_blocked_charging
        QueueBlockReason.LOW_BATTERY -> R.string.queue_blocked_low_battery
        QueueBlockReason.THERMAL -> R.string.queue_blocked_thermal
        QueueBlockReason.INSUFFICIENT_STORAGE -> R.string.queue_blocked_storage
        QueueBlockReason.DESTINATION_UNAVAILABLE ->
            R.string.queue_blocked_destination
        QueueBlockReason.SCHEDULED -> R.string.downloads_status_scheduled
    },
)

/** Localized message for a preflight refusal at enqueue. */
fun preflightMessageRes(reason: PreflightRejection): Int = when (reason) {
    PreflightRejection.INVALID_URL -> R.string.msg_preflight_invalid_url
    PreflightRejection.DESTINATION_UNAVAILABLE ->
        R.string.msg_preflight_destination
    PreflightRejection.INSUFFICIENT_STORAGE -> R.string.msg_preflight_storage
}

/**
 * Live network/charging snapshot for explaining blocked queue items.
 * Battery and thermal values carry only the precision
 * [queueBlockReason] reads (see [normalizedForBlockReason]), so a
 * charge level drifting above the low-battery threshold does not
 * republish the snapshot.
 */
data class QueueEnvironment(
    val hasInternet: Boolean,
    val wifiAvailable: Boolean,
    val metered: Boolean,
    val charging: Boolean,
    val batteryPercent: Int? = null,
    val thermalStatus: Int = 0,
    val availableBytes: Long? = null,
)

private fun Context.queueEnvironment(): QueueEnvironment {
    val connectivity = getSystemService(ConnectivityManager::class.java)
    val capabilities = connectivity?.activeNetwork?.let {
        connectivity.getNetworkCapabilities(it)
    }
    val battery = getSystemService(BatteryManager::class.java)
    val sticky = runCatching {
        registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()
    val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching {
            getSystemService(PowerManager::class.java)?.currentThermalStatus
        }.getOrNull() ?: 0
    } else {
        0
    }
    val availableBytes = runCatching {
        val root = getExternalFilesDir(null) ?: filesDir
        val stats = StatFs(root.absolutePath)
        // Zero total capacity means the volume was not measured;
        // unknown free space never explains a blocked queue item.
        if (stats.totalBytes <= 0) null else stats.availableBytes
    }.getOrNull()?.takeIf { it >= 0 }
    return QueueEnvironment(
        hasInternet = capabilities?.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_INTERNET,
        ) == true,
        wifiAvailable = capabilities?.hasTransport(
            NetworkCapabilities.TRANSPORT_WIFI,
        ) == true,
        metered = capabilities?.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
        ) != true,
        charging = battery?.isCharging == true,
        batteryPercent = if (level >= 0 && scale > 0) {
            (level * 100 / scale).coerceIn(0, 100)
        } else {
            null
        },
        thermalStatus = thermal,
        availableBytes = availableBytes,
    ).normalizedForBlockReason()
}

/**
 * The same snapshot with battery and thermal values reduced to the
 * thresholds [queueBlockReason] compares against: the exact charge
 * level on either side of the low-battery threshold and the exact
 * thermal status below severe never change a block reason, so each
 * side collapses to one value. Every other field is kept exact,
 * including free space, whose threshold depends on each task's
 * remaining estimate.
 */
fun QueueEnvironment.normalizedForBlockReason(): QueueEnvironment = copy(
    batteryPercent = batteryPercent?.let { percent ->
        if (percent <= DownloadGuard.LOW_BATTERY_PERCENT) {
            DownloadGuard.LOW_BATTERY_PERCENT
        } else {
            DownloadGuard.LOW_BATTERY_PERCENT + 1
        }
    },
    thermalStatus = if (
        thermalStatus >= DownloadGuard.THERMAL_DEFER_STATUS
    ) {
        DownloadGuard.THERMAL_DEFER_STATUS
    } else {
        0
    },
)

/**
 * Observes connectivity and charging while composed, so a blocked queue
 * item explains itself and the reason clears as soon as the constraint
 * is satisfied.
 */
@Composable
fun rememberQueueEnvironment(): QueueEnvironment {
    val context = LocalContext.current
    var environment by remember(context) {
        mutableStateOf(context.queueEnvironment())
    }
    DisposableEffect(context) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                environment = context.queueEnvironment()
            }

            override fun onLost(network: Network) {
                environment = context.queueEnvironment()
            }

            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities,
            ) {
                environment = context.queueEnvironment()
            }
        }
        runCatching { connectivity?.registerDefaultNetworkCallback(callback) }
        val chargingReceiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                environment = context.queueEnvironment()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(
                    chargingReceiver,
                    filter,
                    Context.RECEIVER_NOT_EXPORTED,
                )
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(chargingReceiver, filter)
            }
        }
        onDispose {
            runCatching { connectivity?.unregisterNetworkCallback(callback) }
            runCatching { context.unregisterReceiver(chargingReceiver) }
        }
    }
    return environment
}

/** Why a queued/scheduled task is waiting, or null when it can run. */
fun queueBlockReason(
    task: TaskSummary,
    meteredAllowed: Boolean,
    environment: QueueEnvironment,
    nowMillis: Long = System.currentTimeMillis(),
): QueueBlockReason? = when {
    task.status == TaskStatus.SCHEDULED &&
        task.scheduledAtMillis > nowMillis -> QueueBlockReason.SCHEDULED
    task.status != TaskStatus.QUEUED -> null
    !environment.hasInternet -> QueueBlockReason.NO_NETWORK
    task.wifiOnly && !environment.wifiAvailable -> QueueBlockReason.WAITING_FOR_WIFI
    !meteredAllowed && environment.metered -> QueueBlockReason.METERED_NETWORK
    task.chargingOnly && !environment.charging -> QueueBlockReason.WAITING_FOR_CHARGING
    !DownloadGuard.hasStorageReserve(
        environment.availableBytes,
        task.estimatedBytes,
        maxOf(task.downloadedBytes, task.partialBytes),
    ) -> QueueBlockReason.INSUFFICIENT_STORAGE
    else -> DownloadGuard.deviceBlock(
        DeviceState(
            batteryPercent = environment.batteryPercent,
            charging = environment.charging,
            thermalStatus = environment.thermalStatus,
        ),
    )
}
