package com.wyzro.cassandra.feature.cookies

import android.os.Build
import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.RequiresApi
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.CookieManagerCompat
import androidx.webkit.WebViewFeature
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.data.CookieProfileEntity
import com.wyzro.cassandra.core.security.CookieImportPreview
import com.wyzro.cassandra.core.security.CookieRecord
import com.wyzro.cassandra.core.security.NetscapeCookies
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.CassandraViewModel
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.StatusChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

private data class LoginPreset(
    val label: String,
    val startUrl: String,
    val siteKey: String,
    val iconRes: Int = 0,
    val brandColor: Long = 0,
)

private data class LoginRequest(
    val existingId: String?,
    val label: String,
    val startUrl: String,
    val siteKey: String,
    val captureMode: String,
    val isDefaultForSite: Boolean,
)

private val LoginRequestSaver =
    androidx.compose.runtime.saveable.Saver<LoginRequest?, List<String>>(
        save = { request ->
            if (request == null) {
                emptyList()
            } else {
                listOf(
                    request.existingId.orEmpty(),
                    request.label,
                    request.startUrl,
                    request.siteKey,
                    request.captureMode,
                    request.isDefaultForSite.toString(),
                )
            }
        },
        restore = { saved ->
            if (saved.size < 6) {
                null
            } else {
                LoginRequest(
                    existingId = saved[0].ifBlank { null },
                    label = saved[1],
                    startUrl = saved[2],
                    siteKey = saved[3],
                    captureMode = saved[4],
                    isDefaultForSite = saved[5].toBoolean(),
                )
            }
        },
    )

private open class LoginWebViewClient(
    private val onUrlChanged: (String) -> Unit,
    protected val onProgressChanged: (Int) -> Unit,
    protected val onMessage: (String) -> Unit,
) : WebViewClient() {
    override fun shouldOverrideUrlLoading(
        view: WebView?,
        webRequest: WebResourceRequest?,
    ): Boolean {
        val url = webRequest?.url?.toString().orEmpty()
        return if (
            url.startsWith("https://", ignoreCase = true) ||
            url.startsWith("http://", ignoreCase = true)
        ) {
            false
        } else {
            onMessage("Cassandra blocked an external app link during login.")
            true
        }
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        if (!url.isNullOrBlank()) onUrlChanged(url)
        onMessage("")
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        if (!url.isNullOrBlank()) onUrlChanged(url)
        onProgressChanged(100)
        CookieManager.getInstance().flush()
    }

    override fun onReceivedSslError(
        view: WebView?,
        handler: SslErrorHandler?,
        error: SslError?,
    ) {
        handler?.cancel()
        onMessage(
            "The login page certificate could not be verified. " +
                "Cassandra stopped loading it.",
        )
    }
}

@RequiresApi(Build.VERSION_CODES.O)
private class LoginWebViewClientApi26(
    onUrlChanged: (String) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onMessage: (String) -> Unit,
) : LoginWebViewClient(onUrlChanged, onProgressChanged, onMessage) {
    override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?,
    ): Boolean {
        onMessage("The login browser stopped. Reload the page and try again.")
        onProgressChanged(0)
        return true
    }
}

private fun loginWebViewClient(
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

private val loginPresets = listOf(
    LoginPreset("YouTube", "https://www.youtube.com/", "youtube.com", R.drawable.ic_brand_youtube, 0xFFFF0000),
    LoginPreset("Instagram", "https://www.instagram.com/accounts/login/", "instagram.com", R.drawable.ic_brand_instagram, 0xFFE1306C),
    LoginPreset("X", "https://x.com/i/flow/login", "x.com", R.drawable.ic_brand_x, 0),
    LoginPreset("TikTok", "https://www.tiktok.com/login", "tiktok.com", R.drawable.ic_brand_tiktok, 0),
    LoginPreset("Facebook", "https://www.facebook.com/login", "facebook.com", R.drawable.ic_brand_facebook, 0xFF0866FF),
    LoginPreset("Reddit", "https://www.reddit.com/login", "reddit.com", R.drawable.ic_brand_reddit, 0xFFFF4500),
    LoginPreset("Twitch", "https://www.twitch.tv/login", "twitch.tv", R.drawable.ic_brand_twitch, 0xFF9146FF),
    LoginPreset("Vimeo", "https://vimeo.com/log_in", "vimeo.com", R.drawable.ic_brand_vimeo, 0xFF1AB7EA),
)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CookieProfilesScreen(
    viewModel: CassandraViewModel,
    onBack: () -> Unit,
    showBack: Boolean = true,
    onOpenHome: () -> Unit,
) {
    val profiles by viewModel.cookieProfiles.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var loginSetupLabel by rememberSaveable { mutableStateOf<String?>(null) }
    val loginSetup = loginPresets.firstOrNull { it.label == loginSetupLabel }
    var existingLoginSetupId by rememberSaveable { mutableStateOf<String?>(null) }
    val existingLoginSetup = profiles.firstOrNull { it.id == existingLoginSetupId }
    var activeLogin by rememberSaveable(stateSaver = LoginRequestSaver) {
        mutableStateOf<LoginRequest?>(null)
    }
    // Cookie text is a credential: it stays in memory only, never in
    // saved instance state.
    var importText by remember { mutableStateOf("") }
    var importPreview by remember { mutableStateOf<CookieImportPreview?>(null) }
    var pendingExportDialogId by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingExport = profiles.firstOrNull { it.id == pendingExportDialogId }
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingDelete = profiles.firstOrNull { it.id == pendingDeleteId }
    var showClearAll by rememberSaveable { mutableStateOf(false) }
    var showSiteList by rememberSaveable { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        .orEmpty()
                }
                runCatching { NetscapeCookies.preview(text) }
                    .onSuccess { preview ->
                        importText = text
                        importPreview = preview
                    }
                    .onFailure { error ->
                        viewModel.showMessage(
                            error.message ?: "Could not read that cookie file.",
                        )
                    }
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val profileId = pendingExportId
        pendingExportId = null
        if (uri != null && profileId != null) {
            scope.launch {
                runCatching {
                    val text = viewModel.exportCookies(profileId)
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "w")
                            ?.bufferedWriter()
                            ?.use { it.write(text) }
                            ?: error("Could not open the export file.")
                    }
                }.onSuccess {
                    viewModel.showMessage(resources.getString(R.string.ui_cookie_profile_exported_keep_the_file_private))
                }.onFailure { error ->
                    viewModel.showMessage(error.message ?: "Cookie export failed.")
                }
            }
        }
    }

    activeLogin?.let { request ->
        CookieLoginScreen(
            request = request,
            onCancel = { activeLogin = null },
            onSave = { records, onComplete ->
                viewModel.saveCookieProfile(
                    existingId = request.existingId,
                    label = request.label,
                    siteKey = request.siteKey,
                    records = records,
                    captureMode = request.captureMode,
                    isDefaultForSite = request.isDefaultForSite,
                    onComplete = { success ->
                        onComplete(success)
                        if (success) activeLogin = null
                    },
                )
            },
        )
        return
    }

    Scaffold(
        topBar = {
            PageTopBar(
                title = stringResource(R.string.nav_cookies),
                navigationIcon = {
                    if (showBack) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.ui_back),
                            )
                        }
                    }
                },
                actions = {
                    if (profiles.isNotEmpty()) {
                        var menuExpanded by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    contentDescription = stringResource(
                                        R.string.cookies_more_actions,
                                    ),
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(stringResource(R.string.ui_clear_login_browser_data))
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        clearWebViewData(context)
                                        viewModel.showMessage(
                                            resources.getString(
                                                R.string.ui_login_browser_data_cleared,
                                            ),
                                        )
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(stringResource(R.string.ui_delete_all_cookie_profiles))
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        showClearAll = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        AdaptivePage(modifier = Modifier.padding(padding)) { layout ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = layout.pagePadding,
                vertical = if (layout.isLandscape && layout.isCompact) 12.dp else 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Button(
                    onClick = { showSiteList = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.cookies_add_account))
                }
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = {
                        importLauncher.launch(
                            arrayOf("text/plain", "text/*", "application/octet-stream"),
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ui_import_cookies_txt))
                }
            }

            item {
SectionTitle(title = stringResource(R.string.cookies_saved_profiles))
            }

            if (profiles.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Filled.Cookie,
                        title = stringResource(R.string.cookies_empty_title),
                        message = stringResource(R.string.cookies_empty_body),
                    )
                }
            } else {
                items(profiles, key = { it.id }) { profile ->
                    CookieProfileCard(
                        profile = profile,
                        onTest = {
                            viewModel.testCookieProfile(profile.id)
                            onOpenHome()
                        },
                        onSignInAgain = { existingLoginSetupId = profile.id },
                        onDefaultChange = { isDefault ->
                            viewModel.setDefaultCookieProfile(profile.id, isDefault)
                        },
                        onExport = { pendingExportDialogId = profile.id },
                        onDelete = { pendingDeleteId = profile.id },
                    )
                }
            }

        }
        }
    }

    if (showSiteList) {
        SiteListDialog(
            onDismiss = { showSiteList = false },
            onSelect = { preset ->
                showSiteList = false
                loginSetupLabel = preset.label
            },
        )
    }

    loginSetup?.let { preset ->
        LoginSetupDialog(
            initialLabel = preset.label,
            initialUrl = preset.startUrl,
            initialSiteKey = preset.siteKey,
            onDismiss = { loginSetupLabel = null },
            onStart = { label, url, siteKey, captureMode, isDefault ->
                loginSetupLabel = null
                activeLogin = LoginRequest(
                    existingId = null,
                    label = label,
                    startUrl = url,
                    siteKey = siteKey,
                    captureMode = captureMode,
                    isDefaultForSite = isDefault,
                )
            },
        )
    }

    existingLoginSetup?.let { profile ->
        LoginSetupDialog(
            initialLabel = profile.label,
            initialUrl = "https://${profile.siteKey}",
            initialSiteKey = profile.siteKey,
            onDismiss = { existingLoginSetupId = null },
            onStart = { label, url, siteKey, captureMode, isDefault ->
                existingLoginSetupId = null
                activeLogin = LoginRequest(
                    existingId = profile.id,
                    label = label,
                    startUrl = url,
                    siteKey = siteKey,
                    captureMode = captureMode,
                    isDefaultForSite = isDefault,
                )
            },
        )
    }

    importPreview?.let { preview ->
        ImportCookiesDialog(
            preview = preview,
            onDismiss = {
                importPreview = null
                importText = ""
            },
            onImport = { label, domainFilter, isDefault ->
                viewModel.importCookies(
                    label = label,
                    text = importText,
                    domainFilter = domainFilter,
                    isDefaultForSite = isDefault,
                )
                importPreview = null
                importText = ""
            },
        )
    }

    pendingExport?.let { profile ->
        AlertDialog(
            onDismissRequest = { pendingExportDialogId = null },
            icon = { Icon(Icons.Filled.WarningAmber, contentDescription = null) },
            title = { Text(stringResource(R.string.ui_export_session_cookies)) },
            text = {
                Text(
                    "Anyone with the exported file may be able to use this signed-in " +
                        "session. Store it like a password and delete it when finished.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingExportId = profile.id
                        pendingExportDialogId = null
                        exportLauncher.launch(
                            "cassandra-${profile.siteKey}-cookies.txt",
                        )
                    },
                ) {
                    Text(stringResource(R.string.ui_export))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingExportDialogId = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingDelete?.let { profile ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text(stringResource(R.string.audit_delete_profile, profile.label)) },
            text = {
                Text(stringResource(R.string.audit_delete_profile_text, profile.siteKey))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteCookieProfile(profile.id)
                        pendingDeleteId = null
                    },
                ) {
                    Text(stringResource(R.string.ui_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showClearAll) {
        AlertDialog(
            onDismissRequest = { showClearAll = false },
            title = { Text(stringResource(R.string.ui_delete_all_cookie_profiles_2)) },
            text = {
                Text(stringResource(R.string.ui_every_saved_session_will_be_removed_this_cannot))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearCookieProfiles()
                        showClearAll = false
                    },
                ) {
                    Text(stringResource(R.string.ui_delete_all))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAll = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SiteListDialog(
    onDismiss: () -> Unit,
    onSelect: (LoginPreset) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val otherLabel = stringResource(R.string.cookies_other_site)
    val presets = remember(otherLabel) {
        loginPresets + LoginPreset(otherLabel, "https://", "")
    }
    val normalizedQuery = query.trim().lowercase()
    val filtered = if (normalizedQuery.isBlank()) {
        presets
    } else {
        presets.filter { preset ->
            preset.label.lowercase().contains(normalizedQuery) ||
                preset.siteKey.contains(normalizedQuery)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cookies_add_account)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.cookies_search_sites)) },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (query.isNotBlank()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(
                                        R.string.cookies_search_clear,
                                    ),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                )
                if (filtered.isEmpty()) {
                    Text(
                        stringResource(R.string.cookies_no_sites, query.trim()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                        items(filtered, key = { it.label }) { preset ->
                            ListItem(
                                headlineContent = { Text(preset.label) },
                                supportingContent = if (preset.siteKey.isBlank()) {
                                    null
                                } else {
                                    { Text(preset.siteKey) }
                                },
                                leadingContent = {
                                    if (preset.iconRes != 0) {
                                        Icon(
                                            painter = painterResource(preset.iconRes),
                                            contentDescription = null,
                                            tint = if (preset.brandColor != 0L) {
                                                androidx.compose.ui.graphics.Color(
                                                    preset.brandColor,
                                                )
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            modifier = Modifier.size(24.dp),
                                        )
                                    } else {
                                        Icon(
                                            Icons.Filled.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(preset) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CookieProfileCard(
    profile: CookieProfileEntity,
    onTest: () -> Unit,
    onSignInAgain: () -> Unit,
    onDefaultChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        profile.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        profile.siteKey,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusChip(
                    text = profile.status
                        .replace('-', ' ')
                        .replaceFirstChar { it.uppercase() },
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                buildList {
                    add("${profile.cookieCount} cookies")
                    add(profile.captureMode.replaceFirstChar { it.uppercase() })
                    if (profile.earliestExpiryMillis > 0) {
                        add("earliest expiry ${Formatting.date(profile.earliestExpiryMillis)}")
                    } else {
                        add("expiry unknown")
                    }
                    if (profile.lastValidatedAtMillis > 0) {
                        add("updated ${Formatting.date(profile.lastValidatedAtMillis)}")
                    }
                }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Default for ${profile.siteKey}",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                Switch(
                    checked = profile.isDefaultForSite,
                    onCheckedChange = onDefaultChange,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onTest,
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ui_test))
                }
                Spacer(Modifier.weight(1f))
                var menuExpanded by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.ui_profile_actions))
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.ui_sign_in_again)) },
                            onClick = { menuExpanded = false; onSignInAgain() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.ui_export)) },
                            onClick = { menuExpanded = false; onExport() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.ui_delete)) },
                            onClick = { menuExpanded = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoginSetupDialog(
    initialLabel: String,
    initialUrl: String,
    initialSiteKey: String,
    onDismiss: () -> Unit,
    onStart: (
        label: String,
        url: String,
        siteKey: String,
        captureMode: String,
        isDefault: Boolean,
    ) -> Unit,
) {
    var label by rememberSaveable(initialLabel, initialUrl) {
        mutableStateOf(initialLabel)
    }
    var url by rememberSaveable(initialLabel, initialUrl) { mutableStateOf(initialUrl) }
    var captureMode by rememberSaveable(initialLabel, initialUrl) {
        mutableStateOf("snapshot")
    }
    var isDefault by rememberSaveable(initialLabel, initialUrl) { mutableStateOf(true) }
    val normalizedUrl = Urls.normalize(url.trim())
    val siteKey = initialSiteKey.ifBlank { Urls.siteKey(normalizedUrl) }
    val valid = label.isNotBlank() &&
        normalizedUrl.startsWith("https://", ignoreCase = true) &&
        siteKey.isNotBlank() &&
        Urls.host(normalizedUrl).isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_sign_in_to_capture_cookies)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OptionTextField(
                    label = stringResource(R.string.ui_profile_name),
                    value = label,
                    onValueChange = { label = it },
                )
                OptionTextField(
                    label = stringResource(R.string.ui_login_url),
                    value = url,
                    onValueChange = { url = it },
                    supportingText = stringResource(R.string.ui_check_the_domain_before_entering_credentials),
                )
                Text(
                    stringResource(R.string.ui_capture_mode),
                    style = MaterialTheme.typography.titleSmall,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf("snapshot" to "Snapshot", "persistent" to "Persistent")
                        .forEachIndexed { index, option ->
                            SegmentedButton(
                                selected = captureMode == option.first,
                                onClick = { captureMode = option.first },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = 2,
                                ),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    activeBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                                    inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    inactiveBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                                ),
                                label = { Text(option.second) },
                            )
                        }
                }
                Text(
                    if (captureMode == "snapshot") {
                        "Recommended. Cassandra clears the login browser before and after " +
                            "saving. This reduces cookie rotation, especially on YouTube."
                    } else {
                        "Keeps the login browser session for easier refresh. A live session " +
                            "and exported cookies can invalidate each other."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Default for ${siteKey.ifBlank { "this site" }}",
                        )
                    }
                    Switch(checked = isDefault, onCheckedChange = { isDefault = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onStart(label.trim(), normalizedUrl, siteKey, captureMode, isDefault)
                },
            ) {
                Text(stringResource(R.string.ui_open_login))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun ImportCookiesDialog(
    preview: CookieImportPreview,
    onDismiss: () -> Unit,
    onImport: (label: String, domainFilter: String, isDefault: Boolean) -> Unit,
) {
    var label by rememberSaveable(preview.domains) {
        mutableStateOf(preview.domains.firstOrNull().orEmpty())
    }
    var domainFilter by rememberSaveable(preview.domains) {
        mutableStateOf(
            preview.domains.firstOrNull()?.let { Urls.registrableDomain("https://$it") }
                .orEmpty(),
        )
    }
    var isDefault by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_import_cookie_profile)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.cookies_import_count, preview.records.size),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Domains: ${preview.domains.joinToString(", ")}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (preview.earliestExpiryMillis > 0) {
                    Text(
                        "Earliest expiry: ${Formatting.date(preview.earliestExpiryMillis)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OptionTextField(
                    label = stringResource(R.string.ui_profile_name),
                    value = label,
                    onValueChange = { label = it },
                )
                OptionTextField(
                    label = stringResource(R.string.ui_only_import_domain),
                    value = domainFilter,
                    onValueChange = { domainFilter = it },
                    supportingText = stringResource(R.string.ui_leave_blank_to_import_every_domain_in_the_file),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.ui_default_for_site))
                    }
                    Switch(checked = isDefault, onCheckedChange = { isDefault = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = label.isNotBlank(),
                onClick = { onImport(label.trim(), domainFilter.trim(), isDefault) },
            ) {
                Text(stringResource(R.string.ui_import))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CookieLoginScreen(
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
    var saving by rememberSaveable(request.startUrl, request.siteKey) {
        mutableStateOf(false)
    }

    val webView = remember(request) {
        if (request.captureMode == "snapshot") {
            clearWebViewData(context)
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
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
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

    Scaffold(
        topBar = {
            PageTopBar(
                title = "Sign in: ${request.label}",
                subtitle = Urls.host(currentUrl).ifBlank { request.siteKey },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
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
            Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        ) {
                Column(modifier = Modifier.padding(16.dp)) {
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
                        FilledTonalButton(
                            onClick = {
                                clearWebViewData(context)
                                webView.clearHistory()
                                webView.loadUrl(request.startUrl)
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.ui_clear_session))
                        }
                        Button(
                            onClick = {
                                CookieManager.getInstance().flush()
                                val records = captureCookies(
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
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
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
                    Text(stringResource(R.string.audit_cookies_encrypted, records.size, request.label))
                    Text(
                        stringResource(R.string.audit_domains, domains.joinToString(", ")),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (earliestExpiry > 0) {
                            stringResource(R.string.audit_earliest_expiry, Formatting.date(earliestExpiry))
                        } else {
                            stringResource(R.string.audit_expiry_unknown)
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
                TextButton(
                    enabled = !saving,
                    onClick = {
                        saving = true
                        onSave(records) { success ->
                            saving = false
                            if (success) {
                                pendingRecords = null
                                if (request.captureMode == "snapshot") {
                                    clearWebViewData(context)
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
                TextButton(
                    enabled = !saving,
                    onClick = { pendingRecords = null },
                ) {
                    Text(stringResource(R.string.ui_keep_signing_in))
                }
            },
        )
    }
}

private fun captureCookies(
    siteKey: String,
    startUrl: String,
    currentUrl: String,
): List<CookieRecord> {
    val cookieManager = CookieManager.getInstance()
    cookieManager.flush()
    val urls = listOf(
        currentUrl,
        startUrl,
        "https://$siteKey",
        "https://www.$siteKey",
    ).filter { it.startsWith("https://", ignoreCase = true) }.distinct()
    val records = mutableListOf<CookieRecord>()

    if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
        urls.forEach { url ->
            runCatching { CookieManagerCompat.getCookieInfo(cookieManager, url) }
                .getOrDefault(emptyList())
                .forEach { setCookie ->
                    parseSetCookie(setCookie, url)?.let(records::add)
                }
        }
    }

    if (records.isEmpty()) {
        urls.forEach { url ->
            val host = Urls.host(url)
            cookieManager.getCookie(url)
                ?.split(';')
                ?.map { it.trim() }
                ?.filter { it.contains('=') }
                ?.forEach { pair ->
                    val name = pair.substringBefore('=').trim()
                    val value = pair.substringAfter('=', "")
                    if (name.isNotBlank() && host.isNotBlank()) {
                        records += CookieRecord(
                            domain = host,
                            includeSubdomains = false,
                            path = "/",
                            secure = true,
                            expiresAtSeconds = 0,
                            name = name,
                            value = value,
                            httpOnly = false,
                        )
                    }
                }
        }
    }

    return records
        .filter { record ->
            val domain = record.domain.removePrefix(".").lowercase()
            Urls.registrableDomain("https://$domain") == siteKey ||
                domain == siteKey ||
                domain.endsWith(".$siteKey")
        }
        .distinctBy { listOf(it.domain.lowercase(), it.path, it.name) }
        .sortedWith(compareBy<CookieRecord> { it.domain }.thenBy { it.name })
}

private fun parseSetCookie(setCookie: String, requestUrl: String): CookieRecord? {
    val parts = setCookie.split(';').map { it.trim() }.filter { it.isNotBlank() }
    val first = parts.firstOrNull() ?: return null
    val name = first.substringBefore('=', "").trim()
    if (name.isBlank() || !first.contains('=')) return null
    val value = first.substringAfter('=', "")
    val attributes = parts.drop(1).associate { part ->
        val key = part.substringBefore('=', part).trim().lowercase()
        val attributeValue = if (part.contains('=')) {
            part.substringAfter('=', "").trim()
        } else {
            ""
        }
        key to attributeValue
    }
    val requestHost = Urls.host(requestUrl)
    val domainAttribute = attributes["domain"]?.trim()?.lowercase().orEmpty()
    val domain = domainAttribute.ifBlank { requestHost }
    if (domain.isBlank()) return null
    val maxAge = attributes["max-age"]?.toLongOrNull()
    val expires = when {
        maxAge != null && maxAge > 0 -> System.currentTimeMillis() / 1000 + maxAge
        maxAge != null && maxAge <= 0 -> 1
        else -> parseCookieExpiry(attributes["expires"].orEmpty())
    }
    return CookieRecord(
        domain = domain,
        includeSubdomains = domain.startsWith(".") || domainAttribute.isNotBlank(),
        path = attributes["path"]?.ifBlank { "/" } ?: "/",
        secure = attributes.containsKey("secure") ||
            requestUrl.startsWith("https://", ignoreCase = true),
        expiresAtSeconds = expires,
        name = name,
        value = value,
        httpOnly = attributes.containsKey("httponly"),
    )
}

private fun parseCookieExpiry(value: String): Long {
    if (value.isBlank()) return 0
    val patterns = listOf(
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEE, dd-MMM-yyyy HH:mm:ss zzz",
        "EEE, dd MMM yyyy HH:mm:ss 'GMT'",
        "EEE, dd-MMM-yyyy HH:mm:ss 'GMT'",
    )
    patterns.forEach { pattern ->
        runCatching {
            val parser = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("GMT")
            }
            return parser.parse(value)?.time?.div(1000) ?: 0
        }
    }
    return 0
}

private fun clearWebViewData(context: android.content.Context) {
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
    WebStorage.getInstance().deleteAllData()
    runCatching {
        WebView(context).apply {
            clearCache(true)
            clearHistory()
            clearFormData()
            destroy()
        }
    }
}
