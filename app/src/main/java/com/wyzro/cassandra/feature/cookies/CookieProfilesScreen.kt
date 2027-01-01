package com.wyzro.cassandra.feature.cookies

import android.content.res.Resources
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CookieImportPreview
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.util.DocumentTooLargeException
import com.wyzro.cassandra.core.util.runCatchingCancellable
import com.wyzro.cassandra.feature.CookiesRoute
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.FeatureDocsSummary
import com.wyzro.cassandra.ui.FeatureInfo
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.icons.filled.CleaningServices
import com.wyzro.cassandra.ui.icons.filled.Cookie
import com.wyzro.cassandra.ui.icons.filled.DeleteSweep
import com.wyzro.cassandra.ui.icons.filled.FileUpload
import com.wyzro.cassandra.ui.icons.filled.WarningAmber
import kotlinx.coroutines.launch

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

internal class LoginWebViewClient(
    private val onUrlChanged: (String) -> Unit,
    private val onProgressChanged: (Int) -> Unit,
    private val onMessage: (String) -> Unit,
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

    override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?,
    ): Boolean {
        onMessage("The login browser stopped. Reload the page and try again.")
        onProgressChanged(0)
        return true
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

internal val loginPresets = listOf(
    LoginPreset("YouTube", "https://www.youtube.com/", "youtube.com", R.drawable.ic_brand_youtube, 0xFFFF0000),
    LoginPreset(
        "Instagram",
        "https://www.instagram.com/accounts/login/",
        "instagram.com",
        R.drawable.ic_brand_instagram,
        0xFFE1306C,
    ),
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
    val clearWebViewData: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CookieProfilesScreen(
    viewModel: CookiesRoute,
    onBack: () -> Unit,
    showBack: Boolean = true,
    onOpenHome: () -> Unit,
) {
    val profiles by viewModel.cookieProfiles.collectAsStateWithLifecycle()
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
            clearWebViewData = viewModel::clearWebViewData,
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
                runCatchingCancellable {
                    val text = viewModel.readTextDocument(uri.toString())
                    text to viewModel.previewCookieImport(text)
                }.onSuccess { (text, preview) ->
                    importText = text
                    importPreview = preview
                }.onFailure { error ->
                    viewModel.showMessage(
                        resources.getString(
                            when (error) {
                                is DocumentTooLargeException ->
                                    R.string.ui_cookie_file_is_too_large
                                is IllegalArgumentException ->
                                    R.string.ui_no_valid_cookies_were_found
                                else -> R.string.ui_could_not_read_that_cookie_file
                            },
                        ),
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
                    check(viewModel.exportCookiesTo(uri.toString(), profileId)) {
                        "Could not open the export file."
                    }
                }.onSuccess {
                    viewModel.showMessage(
                        resources.getString(
                            R.string.ui_cookie_profile_exported_keep_the_file_private,
                        ),
                    )
                }.onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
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
                resources = resources,
                onShowClearAll = { showClearAll = true },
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
                onShowSiteList = { showSiteList = true },
                onSignInAgain = { existingLoginSetupId = it },
                onExport = { pendingExportDialogId = it },
                onDelete = { pendingDeleteId = it },
                importLauncher = importLauncher,
                actions = actions,
                onOpenHome = onOpenHome,
            )
        }
        }
    }

    CookieDialogsHost(
        loginSetup = loginSetup,
        existingLoginSetup = existingLoginSetup,
        pendingExport = pendingExport,
        pendingDelete = pendingDelete,
        state = CookieDialogState(
            onLoginSetupLabelChange = { loginSetupLabel = it },
            onExistingLoginSetupIdChange = { existingLoginSetupId = it },
            onActiveLoginChange = { activeLogin = it },
            importText = importText,
            onImportTextChange = { importText = it },
            importPreview = importPreview,
            onImportPreviewChange = { importPreview = it },
            onPendingExportDialogIdChange = { pendingExportDialogId = it },
            onPendingExportIdChange = { pendingExportId = it },
            onPendingDeleteIdChange = { pendingDeleteId = it },
            showClearAll = showClearAll,
            onShowClearAllChange = { showClearAll = it },
            showSiteList = showSiteList,
            onShowSiteListChange = { showSiteList = it },
        ),
        exportLauncher = exportLauncher,
        actions = actions,
    )
}

@Composable
internal fun CookieProfilesTopBar(
    profiles: List<CookieProfileUi>,
    resources: Resources,
    onShowClearAll: () -> Unit,
    onBack: () -> Unit,
    showBack: Boolean,
    actions: CookieActions,
) {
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
                            leadingIcon = { Icon(Icons.Filled.CleaningServices, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                actions.clearWebViewData()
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
                            leadingIcon = { Icon(Icons.Filled.DeleteSweep, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onShowClearAll()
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
    onShowSiteList: () -> Unit,
    onSignInAgain: (String) -> Unit,
    onExport: (String) -> Unit,
    onDelete: (String) -> Unit,
    importLauncher: ManagedActivityResultLauncher<Array<String>, Uri?>,
    actions: CookieActions,
    onOpenHome: () -> Unit,
) {
    item {
        FeatureDocsSummary(
            FeatureInfo(
                title = stringResource(R.string.info_cookies_title),
                body = stringResource(R.string.info_cookies_body),
            ),
        )
    }
    if (profiles.isEmpty()) {
        item {
            EmptyState(
                modifier = Modifier.fillParentMaxHeight(0.72f),
                icon = Icons.Filled.Cookie,
                title = stringResource(R.string.cookies_empty_title),
                message = stringResource(R.string.cookies_empty_body),
                primaryActionLabel = stringResource(R.string.cookies_add_account),
                onPrimaryAction = onShowSiteList,
                secondaryActionLabel = stringResource(R.string.ui_import_cookies_txt),
                onSecondaryAction = {
                    importLauncher.launch(
                        arrayOf("text/plain", "text/*", "application/octet-stream"),
                    )
                },
            )
        }
        return
    }

    item {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = onShowSiteList,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.cookies_add_account))
            }
            FilledTonalButton(
                onClick = {
                    importLauncher.launch(
                        arrayOf("text/plain", "text/*", "application/octet-stream"),
                    )
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Icon(
                    Icons.Filled.FileUpload,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_import_cookies_txt))
            }
        }
    }

    item {
        SectionTitle(title = stringResource(R.string.cookies_saved_profiles))
    }

    items(profiles, key = { it.id }) { profile ->
            CookieProfileRow(
                profile = profile,
                onTest = {
                    actions.testCookieProfile(profile.id)
                    onOpenHome()
                },
                onSignInAgain = { onSignInAgain(profile.id) },
                onDefaultChange = { isDefault ->
                    actions.setDefaultCookieProfile(profile.id, isDefault)
                },
                onExport = { onExport(profile.id) },
                onDelete = { onDelete(profile.id) },
            )
    }
}

internal class CookieDialogState(
    val onLoginSetupLabelChange: (String?) -> Unit,
    val onExistingLoginSetupIdChange: (String?) -> Unit,
    val onActiveLoginChange: (LoginRequest?) -> Unit,
    val importText: String,
    val onImportTextChange: (String) -> Unit,
    val importPreview: CookieImportPreview?,
    val onImportPreviewChange: (CookieImportPreview?) -> Unit,
    val onPendingExportDialogIdChange: (String?) -> Unit,
    val onPendingExportIdChange: (String?) -> Unit,
    val onPendingDeleteIdChange: (String?) -> Unit,
    val showClearAll: Boolean,
    val onShowClearAllChange: (Boolean) -> Unit,
    val showSiteList: Boolean,
    val onShowSiteListChange: (Boolean) -> Unit,
)

@Composable
internal fun CookieDialogsHost(
    loginSetup: LoginPreset?,
    existingLoginSetup: CookieProfileUi?,
    pendingExport: CookieProfileUi?,
    pendingDelete: CookieProfileUi?,
    state: CookieDialogState,
    exportLauncher: ManagedActivityResultLauncher<String, Uri?>,
    actions: CookieActions,
) {
    val importText = state.importText
    val importPreview = state.importPreview
    val showClearAll = state.showClearAll
    val showSiteList = state.showSiteList
    if (showSiteList) {
        SiteListPage(
            onDismiss = { state.onShowSiteListChange(false) },
            onSelect = { preset ->
                state.onShowSiteListChange(false)
                state.onLoginSetupLabelChange(preset.label)
            },
        )
    }

    loginSetup?.let { preset ->
        LoginSetupPage(
            initialLabel = preset.label,
            initialUrl = preset.startUrl,
            initialSiteKey = preset.siteKey,
            onDismiss = { state.onLoginSetupLabelChange(null) },
            onStart = { label, url, siteKey, captureMode, isDefault ->
                state.onLoginSetupLabelChange(null)
                state.onActiveLoginChange(
                    LoginRequest(
                        existingId = null,
                        label = label,
                        startUrl = url,
                        siteKey = siteKey,
                        captureMode = captureMode,
                        isDefaultForSite = isDefault,
                    ),
                )
            },
        )
    }

    existingLoginSetup?.let { profile ->
        LoginSetupPage(
            initialLabel = profile.label,
            initialUrl = "https://${profile.siteKey}",
            initialSiteKey = profile.siteKey,
            onDismiss = { state.onExistingLoginSetupIdChange(null) },
            onStart = { label, url, siteKey, captureMode, isDefault ->
                state.onExistingLoginSetupIdChange(null)
                state.onActiveLoginChange(
                    LoginRequest(
                        existingId = profile.id,
                        label = label,
                        startUrl = url,
                        siteKey = siteKey,
                        captureMode = captureMode,
                        isDefaultForSite = isDefault,
                    ),
                )
            },
        )
    }

    importPreview?.let { preview ->
        ImportCookiesPage(
            preview = preview,
            onDismiss = {
                state.onImportPreviewChange(null)
                state.onImportTextChange("")
            },
            onImport = { label, domainFilter, isDefault ->
                actions.importCookies(
                    label,
                    importText,
                    domainFilter,
                    isDefault,
                )
                state.onImportPreviewChange(null)
                state.onImportTextChange("")
            },
        )
    }

    pendingExport?.let { profile ->
        AlertDialog(
            onDismissRequest = { state.onPendingExportDialogIdChange(null) },
            icon = { Icon(Icons.Filled.WarningAmber, contentDescription = null) },
            title = { Text(stringResource(R.string.ui_export_session_cookies)) },
            text = {
                Text(
                    "Anyone with the exported file may be able to use this signed-in " +
                        "session. Store it like a password and delete it when finished.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                        state.onPendingExportIdChange(profile.id)
                        state.onPendingExportDialogIdChange(null)
                        exportLauncher.launch(
                            "cassandra-${profile.siteKey}-cookies.txt",
                        )
                    },
                ) {
                    Text(stringResource(R.string.ui_export))
                }
            },
            dismissButton = {
                TextButton(onClick = { state.onPendingExportDialogIdChange(null) }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingDelete?.let { profile ->
        AlertDialog(
            onDismissRequest = { state.onPendingDeleteIdChange(null) },
            title = { Text(stringResource(R.string.confirm_delete_profile, profile.label)) },
            text = {
                Text(stringResource(R.string.confirm_delete_profile_text, profile.siteKey))
            },
            confirmButton = {
                TextButton(onClick = {
                        actions.deleteCookieProfile(profile.id)
                        state.onPendingDeleteIdChange(null)
                    },
                ) {
                    Text(stringResource(R.string.ui_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { state.onPendingDeleteIdChange(null) }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showClearAll) {
        AlertDialog(
            onDismissRequest = { state.onShowClearAllChange(false) },
            title = { Text(stringResource(R.string.ui_delete_all_cookie_profiles_2)) },
            text = {
                Text(stringResource(R.string.ui_every_saved_session_will_be_removed_this_cannot))
            },
            confirmButton = {
                TextButton(onClick = {
                        actions.clearCookieProfiles()
                        actions.clearWebViewData()
                        state.onShowClearAllChange(false)
                    },
                ) {
                    Text(stringResource(R.string.ui_delete_all))
                }
            },
            dismissButton = {
                TextButton(onClick = { state.onShowClearAllChange(false) }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
