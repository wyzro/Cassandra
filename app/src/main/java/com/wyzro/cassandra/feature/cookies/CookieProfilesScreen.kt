package com.wyzro.cassandra.feature.cookies

import androidx.compose.runtime.MutableState

import androidx.compose.foundation.lazy.LazyListScope

import androidx.activity.compose.ManagedActivityResultLauncher

import android.net.Uri

import android.content.res.Resources

import android.content.Context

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
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.security.CookieCapture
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

internal data class LoginPreset(
    val label: String,
    val startUrl: String,
    val siteKey: String,
    val iconRes: Int = 0,
    val brandColor: Long = 0,
)

internal data class LoginRequest(
    val existingId: String?,
    val label: String,
    val startUrl: String,
    val siteKey: String,
    val captureMode: String,
    val isDefaultForSite: Boolean,
)

internal val LoginRequestSaver =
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

internal open class LoginWebViewClient(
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
internal class LoginWebViewClientApi26(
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


internal val loginPresets = listOf(
    LoginPreset("YouTube", "https://www.youtube.com/", "youtube.com", R.drawable.ic_brand_youtube, 0xFFFF0000),
    LoginPreset("Instagram", "https://www.instagram.com/accounts/login/", "instagram.com", R.drawable.ic_brand_instagram, 0xFFE1306C),
    LoginPreset("X", "https://x.com/i/flow/login", "x.com", R.drawable.ic_brand_x, 0),
    LoginPreset("TikTok", "https://www.tiktok.com/login", "tiktok.com", R.drawable.ic_brand_tiktok, 0),
    LoginPreset("Facebook", "https://www.facebook.com/login", "facebook.com", R.drawable.ic_brand_facebook, 0xFF0866FF),
    LoginPreset("Reddit", "https://www.reddit.com/login", "reddit.com", R.drawable.ic_brand_reddit, 0xFFFF4500),
    LoginPreset("Twitch", "https://www.twitch.tv/login", "twitch.tv", R.drawable.ic_brand_twitch, 0xFF9146FF),
    LoginPreset("Vimeo", "https://vimeo.com/log_in", "vimeo.com", R.drawable.ic_brand_vimeo, 0xFF1AB7EA),
)
internal class CookieActions(
    val showMessage: (String) -> Unit,
    val testCookieProfile: (String) -> Unit,
    val setDefaultCookieProfile: (String, Boolean) -> Unit,
    val importCookies: (String, String, String, Boolean) -> Unit,
    val deleteCookieProfile: (String) -> Unit,
    val clearCookieProfiles: () -> Unit,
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
    val actions = remember(viewModel) {
        CookieActions(
            showMessage = viewModel::showMessage,
            testCookieProfile = viewModel::testCookieProfile,
            setDefaultCookieProfile = viewModel::setDefaultCookieProfile,
            importCookies = viewModel::importCookies,
            deleteCookieProfile = viewModel::deleteCookieProfile,
            clearCookieProfiles = viewModel::clearCookieProfiles,
        )
    }
    val loginSetupLabelState = rememberSaveable { mutableStateOf<String?>(null) }
    var loginSetupLabel by loginSetupLabelState
    val loginSetup = loginPresets.firstOrNull { it.label == loginSetupLabel }
    val existingLoginSetupIdState = rememberSaveable { mutableStateOf<String?>(null) }
    var existingLoginSetupId by existingLoginSetupIdState
    val existingLoginSetup = profiles.firstOrNull { it.id == existingLoginSetupId }
    val activeLoginState = rememberSaveable(stateSaver = LoginRequestSaver) {
        mutableStateOf<LoginRequest?>(null)
    }
    var activeLogin by activeLoginState
    // Cookie text is a credential: it stays in memory only, never in
    // saved instance state.
    val importTextState = remember { mutableStateOf("") }
    var importText by importTextState
    val importPreviewState = remember { mutableStateOf<CookieImportPreview?>(null) }
    var importPreview by importPreviewState
    val pendingExportDialogIdState = rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportDialogId by pendingExportDialogIdState
    val pendingExport = profiles.firstOrNull { it.id == pendingExportDialogId }
    val pendingExportIdState = rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportId by pendingExportIdState
    val pendingDeleteIdState = rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteId by pendingDeleteIdState
    val pendingDelete = profiles.firstOrNull { it.id == pendingDeleteId }
    val showClearAllState = rememberSaveable { mutableStateOf(false) }
    var showClearAll by showClearAllState
    val showSiteListState = rememberSaveable { mutableStateOf(false) }
    var showSiteList by showSiteListState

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
            CookieProfilesTopBar(
                profiles = profiles,
                context = context,
                resources = resources,
                showClearAllState = showClearAllState,
                onBack = onBack,
                showBack = showBack,
                actions = actions,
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
            cookieProfilesSection(
                profiles = profiles,
                showSiteListState = showSiteListState,
                existingLoginSetupIdState = existingLoginSetupIdState,
                pendingExportDialogIdState = pendingExportDialogIdState,
                pendingDeleteIdState = pendingDeleteIdState,
                importLauncher = importLauncher,
                actions = actions,
                onOpenHome = onOpenHome,
            )

        }
        }
    }

    CookieDialogsHost(
        loginSetup = loginSetup,
        loginSetupLabelState = loginSetupLabelState,
        existingLoginSetup = existingLoginSetup,
        existingLoginSetupIdState = existingLoginSetupIdState,
        activeLoginState = activeLoginState,
        importTextState = importTextState,
        importPreviewState = importPreviewState,
        pendingExport = pendingExport,
        pendingExportDialogIdState = pendingExportDialogIdState,
        pendingExportIdState = pendingExportIdState,
        pendingDelete = pendingDelete,
        pendingDeleteIdState = pendingDeleteIdState,
        showClearAllState = showClearAllState,
        showSiteListState = showSiteListState,
        exportLauncher = exportLauncher,
        actions = actions,
    )
}

@Composable
internal fun CookieProfilesTopBar(
    profiles: List<CookieProfileUi>,
    context: Context,
    resources: Resources,
    showClearAllState: MutableState<Boolean>,
    onBack: () -> Unit,
    showBack: Boolean,
    actions: CookieActions,
) {
    var showClearAll by showClearAllState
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
                                CookieCapture.clearAllWebViewData(context)
                                actions.showMessage(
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
}

internal fun LazyListScope.cookieProfilesSection(
    profiles: List<CookieProfileUi>,
    showSiteListState: MutableState<Boolean>,
    existingLoginSetupIdState: MutableState<String?>,
    pendingExportDialogIdState: MutableState<String?>,
    pendingDeleteIdState: MutableState<String?>,
    importLauncher: ManagedActivityResultLauncher<Array<String>, Uri?>,
    actions: CookieActions,
    onOpenHome: () -> Unit,
) {
    var showSiteList by showSiteListState
    var existingLoginSetupId by existingLoginSetupIdState
    var pendingExportDialogId by pendingExportDialogIdState
    var pendingDeleteId by pendingDeleteIdState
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
                    actions.testCookieProfile(profile.id)
                    onOpenHome()
                },
                onSignInAgain = { existingLoginSetupId = profile.id },
                onDefaultChange = { isDefault ->
                    actions.setDefaultCookieProfile(profile.id, isDefault)
                },
                onExport = { pendingExportDialogId = profile.id },
                onDelete = { pendingDeleteId = profile.id },
            )
        }
    }
}

@Composable
internal fun CookieDialogsHost(
    loginSetup: LoginPreset?,
    loginSetupLabelState: MutableState<String?>,
    existingLoginSetup: CookieProfileUi?,
    existingLoginSetupIdState: MutableState<String?>,
    activeLoginState: MutableState<LoginRequest?>,
    importTextState: MutableState<String>,
    importPreviewState: MutableState<CookieImportPreview?>,
    pendingExport: CookieProfileUi?,
    pendingExportDialogIdState: MutableState<String?>,
    pendingExportIdState: MutableState<String?>,
    pendingDelete: CookieProfileUi?,
    pendingDeleteIdState: MutableState<String?>,
    showClearAllState: MutableState<Boolean>,
    showSiteListState: MutableState<Boolean>,
    exportLauncher: ManagedActivityResultLauncher<String, Uri?>,
    actions: CookieActions,
) {
    var loginSetupLabel by loginSetupLabelState
    var existingLoginSetupId by existingLoginSetupIdState
    var activeLogin by activeLoginState
    var importText by importTextState
    var importPreview by importPreviewState
    var pendingExportDialogId by pendingExportDialogIdState
    var pendingExportId by pendingExportIdState
    var pendingDeleteId by pendingDeleteIdState
    var showClearAll by showClearAllState
    var showSiteList by showSiteListState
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
                actions.importCookies(
                    label,
                    importText,
                    domainFilter,
                    isDefault,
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
            title = { Text(stringResource(R.string.confirm_delete_profile, profile.label)) },
            text = {
                Text(stringResource(R.string.confirm_delete_profile_text, profile.siteKey))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        actions.deleteCookieProfile(profile.id)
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
                        actions.clearCookieProfiles()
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
