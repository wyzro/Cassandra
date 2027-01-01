package com.wyzro.cassandra

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.activeAdvancedDefaultCount
import com.wyzro.cassandra.core.settings.ONBOARDING_CURRENT_VERSION
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.feature.QuickRoute
import com.wyzro.cassandra.feature.SettingsRoute
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.home.destinationLabels
import com.wyzro.cassandra.feature.options.CustomizePage
import com.wyzro.cassandra.feature.options.CustomizeRow
import com.wyzro.cassandra.feature.options.DownloadFlowPage
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.feature.options.FormatPickerPage
import com.wyzro.cassandra.feature.options.FormatSummaryRow
import com.wyzro.cassandra.feature.options.ModeSegmentedControl
import com.wyzro.cassandra.feature.settings.SettingsScreen
import com.wyzro.cassandra.ui.icons.filled.Download
import com.wyzro.cassandra.ui.icons.filled.OpenInNew
import com.wyzro.cassandra.ui.rememberNotificationPermissionRequester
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
        // Restore the shared text after process death: the sheet state
        // is keyed by it, and the auto-submit guard keyed the same way
        // prevents a second submission for an already queued share.
        sharedText = if (savedInstanceState == null) {
            extractSharedText(intent)
        } else {
            val restored = savedInstanceState.getString(STATE_SHARED_TEXT).orEmpty()
            // A different text in the intent means a new share arrived
            // while the process was dead; the same text is the
            // original share being redelivered with the saved state.
            val incoming = extractSharedText(intent)
            if (incoming.isNotBlank() && incoming != restored) incoming else restored
        }
        setContent {
            val viewModel: CassandraViewModel = viewModel(
                factory = CassandraViewModel.factory(
                    (applicationContext as CassandraApplication).container.viewModelDependencies,
                ),
            )
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
            val loadedSettings =
                (settingsState as? SettingsState.Loaded)?.settings
            val onboardingComplete = loadedSettings != null &&
                loadedSettings.onboardingVersion >= ONBOARDING_CURRENT_VERSION
            // Before first-run setup is done, hand the shared link to
            // the main app, which shows onboarding first and processes
            // the link afterwards.
            LaunchedEffect(loadedSettings) {
                if (loadedSettings != null && !onboardingComplete) {
                    startActivity(
                        Intent(this@QuickDownloadActivity, MainActivity::class.java)
                            .apply {
                                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                                putExtra(EXTRA_SHARED_TEXT, sharedText)
                            },
                    )
                    finish()
                }
            }
            CassandraTheme(appearance = settings.appearance) {
                if (onboardingComplete) {
                QuickDownloadSheet(
                    viewModel = viewModel,
                    settingsRoute = viewModel,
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
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedText = extractSharedText(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Oversized shares stay out of the saved-state bundle, which
        // shares a ~1 MB binder limit; the intent still carries the
        // text for the restore comparison above.
        if (sharedText.length <= MAX_SAVED_SHARED_TEXT) {
            outState.putString(STATE_SHARED_TEXT, sharedText)
        }
    }

    private fun extractSharedText(intent: Intent?): String {
        if (intent == null) return ""
        val text = sharedTextFrom(
            processText = intent.getCharSequenceExtra(
                Intent.EXTRA_PROCESS_TEXT,
            )?.toString(),
            text = intent.getStringExtra(Intent.EXTRA_TEXT),
            subject = intent.getStringExtra(Intent.EXTRA_SUBJECT),
            data = intent.dataString,
        )
        // Consume the extras so recreation cannot replay the share.
        intent.removeExtra(Intent.EXTRA_PROCESS_TEXT)
        intent.removeExtra(Intent.EXTRA_TEXT)
        intent.removeExtra(Intent.EXTRA_SUBJECT)
        intent.data = null
        return text
    }

    companion object {
        const val EXTRA_SHARED_TEXT = "shared_text"
        private const val STATE_SHARED_TEXT = "quick_shared_text"
        private const val MAX_SAVED_SHARED_TEXT = 100_000
    }
}

/** First non-blank shared value, in process-text, text, subject, data order. */
internal fun sharedTextFrom(
    processText: String?,
    text: String?,
    subject: String?,
    data: String?,
): String = listOf(processText, text, subject, data)
    .firstOrNull { !it.isNullOrBlank() }
    .orEmpty()
    .trim()

/** Links in the shared text, or a search for the text itself. */
internal fun quickDownloadUrls(sharedText: String): List<String> =
    Urls.extract(sharedText).ifEmpty {
        val trimmed = sharedText.trim()
        when {
            trimmed.isBlank() -> emptyList()
            trimmed.startsWith("ytsearch", ignoreCase = true) ->
                listOf(trimmed)
            else -> listOf("ytsearch5:$trimmed")
        }
    }

/** Saved quick-download preset applied over the default options. */
internal fun quickDownloadOptions(
    defaultOptions: DownloadOptions,
    presetName: String,
): DownloadOptions {
    val preset = runCatching { QualityPreset.valueOf(presetName) }
        .getOrDefault(QualityPreset.BEST)
    return defaultOptions.copy(preset = preset, formatSelector = "")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickDownloadSheet(
    viewModel: QuickRoute,
    settingsRoute: SettingsRoute,
    sharedText: String,
    onDismiss: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val cookieProfiles by viewModel.cookieProfiles.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    var options by rememberSaveable(stateSaver = DownloadOptionsSaver) {
        mutableStateOf(DownloadOptions())
    }
    var loaded by rememberSaveable { mutableStateOf(false) }
    var askBeforeDownload by rememberSaveable { mutableStateOf(true) }
    // Not saveable: process death mid-submit must restore an enabled
    // sheet the user can retry from, not a permanent spinner. The
    // auto-submit guard below stays saveable so an already queued
    // share is not queued twice automatically.
    var submitting by remember { mutableStateOf(false) }
    var autoSubmitted by rememberSaveable(sharedText) { mutableStateOf(false) }
    var pageName by rememberSaveable(sharedText) {
        mutableStateOf(DownloadFlowPage.PREVIEW.name)
    }
    val page = DownloadFlowPage.entries.firstOrNull { it.name == pageName }
        ?: DownloadFlowPage.PREVIEW
    var destinationUri by rememberSaveable(sharedText) { mutableStateOf("") }
    var destinationLabel by rememberSaveable(sharedText) { mutableStateOf("") }
    var showAdvancedOptions by rememberSaveable(sharedText) {
        mutableStateOf(false)
    }
    val submitKey = remember(sharedText) { sharedText.hashCode().toString() }

    val urls = remember(sharedText) { quickDownloadUrls(sharedText) }

    val requestNotificationPermission = rememberNotificationPermissionRequester()

    fun submit() {
        if (submitting || urls.isEmpty()) return
        Arguments.validateFormOptions(options)?.let { error ->
            Toast.makeText(context, error, Toast.LENGTH_LONG).show()
            return
        }
        if (!viewModel.quickSubmitGate.tryBegin(submitKey)) return
        submitting = true
        requestNotificationPermission()
        scope.launch {
            try {
                val event = viewModel.enqueueUrlsNow(
                    rawInput = sharedText,
                    urls = urls,
                    options = options,
                    scheduledAtMillis = 0,
                    rememberChoices = true,
                    notify = false,
                    titleFallback = { sharedText.take(120) },
                    rememberQuickPreset = true,
                    destinationUriOverride = destinationUri,
                )
                val count = event?.count ?: urls.size
                Toast.makeText(
                    context,
                    when (count) {
                        0 -> resources.getString(
                            R.string.msg_nothing_added_to_queue,
                        )
                        1 -> resources.getString(R.string.home_queued)
                        else -> resources.getString(
                            R.string.home_queued_count,
                            count,
                        )
                    },
                    Toast.LENGTH_SHORT,
                ).show()
                if (count == 0) {
                    // Nothing queued: stay open so the options can be
                    // adjusted and submitted again.
                    viewModel.quickSubmitGate.finish(submitKey)
                    submitting = false
                } else {
                    onDismiss()
                }
            } catch (error: IllegalArgumentException) {
                viewModel.quickSubmitGate.finish(submitKey)
                submitting = false
                Toast.makeText(
                    context,
                    error.message ?: resources.getString(R.string.msg_options_not_supported),
                    Toast.LENGTH_LONG,
                ).show()
            } catch (error: kotlinx.coroutines.CancellationException) {
                viewModel.quickSubmitGate.finish(submitKey)
                submitting = false
                throw error
            } catch (_: Exception) {
                viewModel.quickSubmitGate.finish(submitKey)
                submitting = false
                Toast.makeText(
                    context,
                    resources.getString(R.string.msg_could_not_queue),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        if (loaded) return@LaunchedEffect
        val current = viewModel.currentSettings()
        options = quickDownloadOptions(
            current.defaultOptions,
            current.quickDownloadPreset,
        )
        askBeforeDownload = current.askBeforeQuickDownload
        loaded = true
    }

    LaunchedEffect(loaded, askBeforeDownload, urls) {
        if (loaded && !askBeforeDownload && urls.isNotEmpty() && !autoSubmitted) {
            autoSubmitted = true
            submit()
        }
    }

    val quickDownloadButton: @Composable () -> Unit = {
        Button(
            onClick = ::submit,
            enabled = loaded && urls.isNotEmpty() && !submitting,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            Icon(Icons.Filled.Download, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.download_action))
        }
    }

    if (loaded && showAdvancedOptions) {
        // Same composition as the download flow: Back returns to the
        // exact Customize state, with no activity hop in between.
        SettingsScreen(
            viewModel = settingsRoute,
            onBack = { showAdvancedOptions = false },
            onOpenCookieProfiles = {},
            openAdvancedOptions = true,
        )
        return
    }
    if (loaded && page == DownloadFlowPage.FORMAT) {
        FormatPickerPage(
            metadata = null,
            options = options,
            onOptionsChange = { options = it },
            defaultOptions = settings.defaultOptions,
            onBack = { pageName = DownloadFlowPage.PREVIEW.name },
            onClose = onDismiss,
            downloadButton = quickDownloadButton,
        )
        return
    }
    if (loaded && page == DownloadFlowPage.CUSTOMIZE) {
        CustomizePage(
            metadata = null,
            options = options,
            defaultOptions = settings.defaultOptions,
            onOptionsChange = { options = it },
            cookieProfiles = cookieProfiles,
            templates = templates,
            folderLabel = destinationLabel.ifBlank {
                destinationLabels(settings)[options.mode].orEmpty()
            },
            onFolderPicked = { uri, label ->
                destinationUri = uri
                destinationLabel = label
            },
            onApplyTemplate = { template ->
                val candidate = options.applyTemplate(template)
                val error = Arguments.validateFormOptions(candidate)
                if (error != null) {
                    Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                } else {
                    options = candidate
                }
            },
            whenContent = null,
            onBack = { pageName = DownloadFlowPage.PREVIEW.name },
            onClose = onDismiss,
            onOpenFormat = { pageName = DownloadFlowPage.FORMAT.name },
            onOpenAdvancedOptions = { showAdvancedOptions = true },
            stateKey = sharedText,
            downloadButton = quickDownloadButton,
        )
        return
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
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
                                pluralStringResource(R.plurals.bulk_links_detected, urls.size, urls.size),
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
                    ModeSegmentedControl(
                        options = options,
                        onOptionsChange = { options = it },
                    )
                    FormatSummaryRow(
                        metadata = null,
                        options = options,
                        onOptionsChange = { options = it },
                        onChange = {
                            pageName = DownloadFlowPage.FORMAT.name
                        },
                    )
                    CustomizeRow(
                        defaultsActiveCount =
                            settings.defaultOptions
                                .activeAdvancedDefaultCount(),
                        onClick = {
                            pageName = DownloadFlowPage.CUSTOMIZE.name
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
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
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
