package com.wyzro.cassandra
import androidx.compose.ui.res.stringResource

import com.wyzro.cassandra.R

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.util.SharedLinkIntake
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.ui.theme.CassandraTheme
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

class QuickDownloadActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    private var sharedText by mutableStateOf("")
    private var smsIntake by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        sharedText = extractSharedText(intent)
        smsIntake = SharedLinkIntake.isSmsScheme(intent?.data?.scheme)
        setContent {
            val viewModel: CassandraViewModel = viewModel()
            val settings by viewModel.settings.collectAsState()
            CassandraTheme(settings = settings) {
                QuickDownloadSheet(
                    viewModel = viewModel,
                    sharedText = sharedText,
                    smsIntake = smsIntake,
                    onDismiss = ::finish,
                    onOpenApp = {
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                                putExtra(EXTRA_SHARED_TEXT, sharedText)
                            },
                        )
                        finish()
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedText = extractSharedText(intent)
        smsIntake = SharedLinkIntake.isSmsScheme(intent.data?.scheme)
    }

    private fun extractSharedText(intent: Intent?): String {
        if (intent == null) return ""
        val sms = SharedLinkIntake.isSmsScheme(intent.data?.scheme)
        val texts = listOf(
            intent.getStringExtra("sms_body"),
            intent.getStringExtra("body"),
            intent.data?.getQueryParameter("body"),
            intent.data?.getQueryParameter("sms_body"),
            intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString(),
            intent.getStringExtra(Intent.EXTRA_TEXT),
            intent.getStringExtra(Intent.EXTRA_SUBJECT),
            if (sms) null else intent.dataString,
        )
        return if (sms) {
            SharedLinkIntake.extractUrls(texts).joinToString("\n")
        } else {
            texts.firstOrNull { !it.isNullOrBlank() }.orEmpty().trim()
        }
    }

    companion object {
        const val EXTRA_SHARED_TEXT = "shared_text"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickDownloadSheet(
    viewModel: CassandraViewModel,
    sharedText: String,
    smsIntake: Boolean = false,
    onDismiss: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val settings by viewModel.settings.collectAsState()
    val cookieProfiles by viewModel.cookieProfiles.collectAsState()
    val templates by viewModel.templates.collectAsState()
    var options by remember { mutableStateOf(DownloadOptions()) }
    var loaded by remember { mutableStateOf(false) }
    var askBeforeDownload by remember { mutableStateOf(true) }
    var autoDownloadSharedLinks by remember { mutableStateOf(true) }
    var submitting by remember { mutableStateOf(false) }
    var autoSubmitted by remember(sharedText) { mutableStateOf(false) }

    val urls = remember(sharedText) {
        Urls.extract(sharedText).ifEmpty {
            val trimmed = sharedText.trim()
            if (trimmed.isBlank()) {
                emptyList()
            } else if (trimmed.startsWith("ytsearch", ignoreCase = true)) {
                listOf(trimmed)
            } else {
                listOf("ytsearch5:$trimmed")
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    fun requestNotificationPermissionIfNeeded() {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun submit() {
        if (submitting || urls.isEmpty()) return
        submitting = true
        requestNotificationPermissionIfNeeded()
        scope.launch {
            val application = context.applicationContext as CassandraApplication
            val settings = application.container.settingsStore.current()
            val specs = urls.map { url ->
                DownloadSpec(
                    url = url,
                    title = Urls.displayHost(url).ifBlank { sharedText.take(120) },
                    options = options,
                    destinationUri = settings.destinationFor(options.mode),
                    incognito = settings.incognito,
                )
            }
            application.container.downloadManager.enqueueNow(specs)
            application.container.downloadManager.startService()
            viewModel.rememberLastChoices(options)
            if (options.preset != QualityPreset.CUSTOM_FORMAT) {
                viewModel.updateSettings {
                    it.copy(quickDownloadPreset = options.preset.name)
                }
            }
            Toast.makeText(
                context,
                if (specs.size == 1) {
                    resources.getString(R.string.home_queued)
                } else {
                    resources.getString(R.string.home_queued_count, specs.size)
                },
                Toast.LENGTH_SHORT,
            ).show()
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        val application = context.applicationContext as CassandraApplication
        val settings = application.container.settingsStore.current()
        val preset = runCatching {
            QualityPreset.valueOf(settings.quickDownloadPreset)
        }.getOrDefault(QualityPreset.BEST)
        options = settings.defaultOptions.copy(preset = preset, formatSelector = "")
        askBeforeDownload = settings.askBeforeQuickDownload
        autoDownloadSharedLinks = settings.autoDownloadSharedLinks
        loaded = true
    }

    LaunchedEffect(loaded, askBeforeDownload, autoDownloadSharedLinks, smsIntake, urls) {
        if (!loaded || autoSubmitted) return@LaunchedEffect
        if (smsIntake && urls.isEmpty()) {
            autoSubmitted = true
            Toast.makeText(
                context,
                resources.getString(R.string.home_no_link_shared),
                Toast.LENGTH_SHORT,
            ).show()
            onDismiss()
        } else if (urls.isNotEmpty() &&
            (!askBeforeDownload || (smsIntake && autoDownloadSharedLinks))
        ) {
            autoSubmitted = true
            submit()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
            Column(modifier = Modifier.heightIn(max = 900.dp)) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.download_action),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (urls.size > 1) {
                            Text(
                                stringResource(R.string.bulk_links_detected, urls.size),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.ui_close))
                    }
                }

                Text(
                    text = sharedText.ifBlank {
                        stringResource(R.string.home_no_link_shared)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                if (!loaded) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                } else {
                    DownloadOptionsEditor(
                        options = options,
                        onOptionsChange = { options = it },
                        cookieProfiles = cookieProfiles,
                        templates = templates,
                        summaryFirst = true,
                        reduceMotion = settings.reduceMotion,
                        onApplyTemplate = { template ->
                            options = options.copy(customArguments = template.arguments)
                        },
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = onOpenApp) {
                    Icon(Icons.Filled.OpenInNew, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ui_review_in_app))
                }
                Button(
                    onClick = ::submit,
                    enabled = loaded && urls.isNotEmpty() && !submitting,
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) {
                    if (submitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(Icons.Filled.Download, contentDescription = null)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (urls.size > 1) {
                            stringResource(R.string.home_download_all, urls.size)
                        } else {
                            stringResource(R.string.download_action)
                        },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            }
    }
}
