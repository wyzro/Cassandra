package com.wyzro.cassandra.feature.cookies

import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.cookies.CookieCapture
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.icons.filled.Cookie
import com.wyzro.cassandra.ui.icons.filled.WarningAmber
internal fun loginWebViewClient(
    onUrlChanged: (String) -> Unit = {},
    onProgressChanged: (Int) -> Unit = {},
    onMessage: (String) -> Unit = {},
): WebViewClient {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        LoginWebViewClientApi26(onUrlChanged, onProgressChanged, onMessage)
    } else {
        LoginWebViewClient(onUrlChanged, onProgressChanged, onMessage)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CookieLoginScreen(
    request: LoginRequest,
    onCancel: () -> Unit,
    onSave: (records: List<CookieRecord>, onComplete: (Boolean) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var currentUrl by rememberSaveable(request.startUrl, request.siteKey) {
        mutableStateOf(request.startUrl)
    }
    var progress by rememberSaveable(request.startUrl, request.siteKey) {
        mutableIntStateOf(0)
    }
    var pageMessage by rememberSaveable(request.startUrl, request.siteKey) {
        mutableStateOf("")
    }
    // Captured cookie records are credentials: memory only.
    var pendingRecords by remember(request) { mutableStateOf<List<CookieRecord>?>(null) }
    var showDiscardConfirm by remember(request) { mutableStateOf(false) }
    var saving by rememberSaveable(request.startUrl, request.siteKey) {
        mutableStateOf(false)
    }

    val webView = remember(request) {
        if (request.captureMode == "snapshot") {
            CookieCapture.clearSiteData(request.siteKey, request.startUrl)
        }
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                settings.safeBrowsingEnabled = true
            }
            settings.loadsImagesAutomatically = true
            settings.mediaPlaybackRequiresUserGesture = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(
                this,
                CookieCapture.needsThirdPartyCookies(request.siteKey, request.startUrl),
            )
            webViewClient = loginWebViewClient(
                onUrlChanged = { currentUrl = it },
                onProgressChanged = { progress = it },
                onMessage = { pageMessage = it },
            )
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progress = newProgress
                }
            }
        }
    }

    LaunchedEffect(webView, request.startUrl) {
        webView.loadUrl(request.startUrl)
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.webChromeClient = null
            webView.webViewClient = loginWebViewClient()
            webView.destroy()
        }
    }

    fun requestExit() {
        when {
            webView.canGoBack() -> webView.goBack()
            currentUrl != request.startUrl -> showDiscardConfirm = true
            else -> onCancel()
        }
    }

    com.wyzro.cassandra.ui.PredictiveBack(enabled = !saving && !showDiscardConfirm) {
        if (pendingRecords != null) {
            pendingRecords = null
        } else {
            requestExit()
        }
    }

    Scaffold(
        topBar = {
            PageTopBar(
                title = stringResource(R.string.cookie_sign_in_title, request.label),
                subtitle = Urls.host(currentUrl).ifBlank { request.siteKey },
                navigationIcon = {
                    IconButton(onClick = { requestExit() }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.ui_cancel_login))
                    }
                },
                actions = {
                    IconButton(onClick = { webView.reload() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.ui_reload))
                    }
                },
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Column {
                    if (pageMessage.isNotBlank()) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                Icons.Filled.WarningAmber,
                                contentDescription = null,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                pageMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Text(
                        stringResource(R.string.cookies_login_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalButton(onClick = {
                                CookieCapture.clearSiteData(
                                    request.siteKey,
                                    request.startUrl,
                                    currentUrl,
                                )
                                webView.clearHistory()
                                webView.loadUrl(request.startUrl)
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.ui_clear_session))
                        }
                        Button(onClick = {
                                CookieManager.getInstance().flush()
                                val records = CookieCapture.capture(
                                    siteKey = request.siteKey,
                                    startUrl = request.startUrl,
                                    currentUrl = currentUrl,
                                )
                                if (records.isEmpty()) {
                                    pageMessage = "No cookies for ${request.siteKey} were " +
                                        "found yet. Finish signing in and try again."
                                } else {
                                    pendingRecords = records
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.Cookie, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.ui_save_session))
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
            Box(modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { webView },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    pendingRecords?.let { records ->
        val domains = records.map { it.domain.removePrefix(".") }.distinct().sorted()
        val earliestExpiry = records
            .map { it.expiresAtSeconds }
            .filter { it > 0 }
            .minOrNull()
            ?.times(1000)
            ?: 0
        AlertDialog(
            onDismissRequest = { if (!saving) pendingRecords = null },
            title = { Text(stringResource(R.string.ui_save_cookie_profile)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        androidx.compose.ui.res.pluralStringResource(
                            R.plurals.cookie_save_summary,
                            records.size,
                            records.size,
                            request.label,
                        ),
                    )
                    Text(
                        stringResource(R.string.cookie_domains, domains.joinToString(", ")),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (earliestExpiry > 0) {
                            stringResource(R.string.cookie_earliest_expiry, Formatting.date(earliestExpiry))
                        } else {
                            stringResource(R.string.cookie_expiry_unknown)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (request.captureMode == "snapshot") {
                        Text(
                            stringResource(R.string.ui_after_saving_cassandra_will_clear_this_login_bro),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !saving,
                    onClick = {
                        saving = true
                        onSave(records) { success ->
                            saving = false
                            if (success) {
                                pendingRecords = null
                                if (request.captureMode == "snapshot") {
                                    // Snapshot mode keeps no session, so
                                    // clear every site's browser data,
                                    // including auth subdomains that
                                    // per-origin clearing cannot reach.
                                    CookieCapture.clearAllWebViewData(context)
                                    webView.clearHistory()
                                }
                            }
                        }
                    },
                ) {
                    Text(if (saving) "Saving..." else "Save profile")
                }
            },
            dismissButton = {
                TextButton(enabled = !saving,
                    onClick = { pendingRecords = null },
                ) {
                    Text(stringResource(R.string.ui_keep_signing_in))
                }
            },
        )
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text(stringResource(R.string.cookie_login_discard_title)) },
            text = { Text(stringResource(R.string.cookie_login_discard_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        onCancel()
                    },
                ) {
                    Text(stringResource(R.string.cookie_login_discard_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text(stringResource(R.string.ui_keep_signing_in))
                }
            },
        )
    }
}
