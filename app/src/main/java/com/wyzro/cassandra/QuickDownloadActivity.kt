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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.ui.theme.CassandraTheme
import kotlinx.coroutines.launch

class QuickDownloadActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    private var sharedText by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        sharedText = extractSharedText(intent)
        setContent {
            val viewModel: CassandraViewModel = viewModel()
            val settings by viewModel.settings.collectAsState()
            CassandraTheme(settings = settings) {
                QuickDownloadSheet(
                    viewModel = viewModel,
                    sharedText = sharedText,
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
    }

    private fun extractSharedText(intent: Intent?): String {
        if (intent == null) return ""
        return listOf(
            intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString(),
            intent.getStringExtra(Intent.EXTRA_TEXT),
            intent.getStringExtra(Intent.EXTRA_SUBJECT),
            intent.dataString,
        ).firstOrNull { !it.isNullOrBlank() }.orEmpty().trim()
    }

    companion object {
        const val EXTRA_SHARED_TEXT = "shared_text"
    }
}

@Composable
private fun QuickDownloadSheet(
    viewModel: CassandraViewModel,
    sharedText: String,
    onDismiss: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cookieProfiles by viewModel.cookieProfiles.collectAsState()
    val templates by viewModel.templates.collectAsState()
    var options by remember { mutableStateOf(DownloadOptions()) }
    var loaded by remember { mutableStateOf(false) }
    var askBeforeDownload by remember { mutableStateOf(true) }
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
                    destinationUri = settings.destinationUri,
                    incognito = settings.incognito,
                )
            }
            application.container.downloadManager.enqueueNow(specs)
            application.container.downloadManager.startService()
            Toast.makeText(
                context,
                if (specs.size == 1) {
                    "Added to queue"
                } else {
                    "Added ${specs.size} items to queue"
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
        loaded = true
    }

    LaunchedEffect(loaded, askBeforeDownload, urls) {
        if (loaded && !askBeforeDownload && urls.isNotEmpty() && !autoSubmitted) {
            autoSubmitted = true
            submit()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .heightIn(max = 760.dp)
                .navigationBarsPadding()
                .imePadding()
                .clickable(enabled = false) { },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier
                            .width(44.dp)
                            .height(5.dp),
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    ) { }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = null,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.download_action),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            if (urls.size == 1) {
                                "Choose format, then add it to the queue."
                            } else {
                                "${urls.size} links will be added to the queue."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.ui_close))
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            Icons.Filled.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = sharedText.ifBlank { "No link was shared." },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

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
                        onApplyTemplate = { template ->
                            options = options.copy(customArguments = template.arguments)
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onOpenApp,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.OpenInNew, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.ui_review_in_app))
                    }
                    Button(
                        onClick = ::submit,
                        enabled = loaded && urls.isNotEmpty() && !submitting,
                        modifier = Modifier.weight(1f),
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
                        Text(stringResource(R.string.download_action))
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
