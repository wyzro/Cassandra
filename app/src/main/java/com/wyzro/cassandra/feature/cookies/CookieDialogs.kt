package com.wyzro.cassandra.feature.cookies

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CookieImportPreview
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.ConfigFieldDefault
import com.wyzro.cassandra.ui.ConfigFieldMeta
import com.wyzro.cassandra.ui.ConfigPopup
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.icons.filled.FileUpload

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SiteListPage(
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

    CookieConfigPage(
        title = stringResource(R.string.cookies_add_account),
        onDismiss = onDismiss,
    ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StockSearchField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = stringResource(R.string.cookies_search_sites),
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
                )
                if (filtered.isEmpty()) {
                    Text(
                        stringResource(R.string.cookies_no_sites, query.trim()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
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
                                // Transparent so rows sit directly on
                                // the dialog surface instead of reading
                                // as a second nested card inside it.
                                colors = ListItemDefaults.colors(
                                    containerColor = Color.Transparent,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) { onSelect(preset) },
                            )
                        }
                    }
                }
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CookieProfileRow(
    profile: CookieProfileUi,
    onTest: () -> Unit,
    onSignInAgain: () -> Unit,
    onDefaultChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    // One elevated card per profile, matching the settings group
    // surface, so identity, meta, default switch, and actions read as
    // a single contained item instead of loose rows.
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        profile.label,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        profile.siteKey,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                buildList {
                    add(
                        profile.status.replace('-', ' ')
                            .replaceFirstChar { it.uppercase() },
                    )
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
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            ListItem(
                headlineContent = {
                    Text(
                        "Default for ${profile.siteKey}",
                    )
                },
                trailingContent = {
                    Switch(
                        checked = profile.isDefaultForSite,
                        onCheckedChange = onDefaultChange,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.toggleable(
                    value = profile.isDefaultForSite,
                    role = Role.Switch,
                    onValueChange = onDefaultChange,
                ),
            )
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
                            leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onSignInAgain()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.ui_export)) },
                            leadingIcon = { Icon(Icons.Filled.FileUpload, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onExport()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.ui_delete)) },
                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LoginSetupPage(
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

    fun resetDraft() {
        label = initialLabel
        url = initialUrl
        captureMode = "snapshot"
        isDefault = true
    }
    CookieConfigPage(
        title = stringResource(R.string.ui_sign_in_to_capture_cookies),
        onDismiss = {
            resetDraft()
            onDismiss()
        },
        actionLabel = stringResource(R.string.ui_open_login),
        actionEnabled = valid,
        dirty = label != initialLabel || url != initialUrl ||
            captureMode != "snapshot" || !isDefault,
        modifiedCount = listOf(
            label != initialLabel,
            url != initialUrl,
            captureMode != "snapshot",
            !isDefault,
        ).count { it },
        validationError = when {
            label.isBlank() -> stringResource(R.string.config_name_required)
            !valid -> stringResource(R.string.config_url_invalid)
            else -> null
        },
        onReset = { resetDraft() },
        onAction = {
            val savedLabel = label.trim()
            val savedMode = captureMode
            val savedDefault = isDefault
            resetDraft()
            onStart(savedLabel, normalizedUrl, siteKey, savedMode, savedDefault)
        },
    ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OptionTextField(
                    label = stringResource(R.string.ui_profile_name),
                    value = label,
                    onValueChange = { label = it },
                    autoCorrectEnabled = true,
                    fieldDefault = ConfigFieldDefault(
                        text = initialLabel.ifBlank {
                            stringResource(R.string.config_value_empty)
                        },
                        modified = label != initialLabel,
                        onReset = { label = initialLabel },
                    ),
                )
                OptionTextField(
                    label = stringResource(R.string.ui_login_url),
                    value = url,
                    onValueChange = { url = it },
                    supportingText = stringResource(R.string.ui_check_the_domain_before_entering_credentials),
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                    isError = url.isNotBlank() && !valid,
                    fieldDefault = ConfigFieldDefault(
                        text = initialUrl.ifBlank {
                            stringResource(R.string.config_value_empty)
                        },
                        modified = url != initialUrl,
                        onReset = { url = initialUrl },
                    ),
                )
                Text(
                    stringResource(R.string.ui_capture_mode),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("snapshot" to "Snapshot", "persistent" to "Persistent")
                        .forEach { option ->
                            FilterChip(
                                border = null,
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    labelColor = MaterialTheme.colorScheme.onSurface,
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                selected = captureMode == option.first,
                                onClick = { captureMode = option.first },
                                label = { Text(option.second) },
                                leadingIcon = if (captureMode == option.first) {
                                    {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                        )
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                }
                Text(
                    stringResource(
                        if (captureMode == "snapshot") {
                            R.string.cookies_snapshot_description
                        } else {
                            R.string.cookies_persistent_description
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ListItem(
                    headlineContent = {
                        Text(
                            stringResource(
                                R.string.cookie_default_for,
                                siteKey.ifBlank {
                                    stringResource(R.string.cookie_this_site)
                                },
                            ),
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = isDefault,
                            onCheckedChange = { isDefault = it },
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.toggleable(
                        value = isDefault,
                        role = Role.Switch,
                        onValueChange = { isDefault = it },
                    ),
                )
            }
    }
}

@Composable
internal fun ImportCookiesPage(
    preview: CookieImportPreview,
    onDismiss: () -> Unit,
    onImport: (label: String, domainFilter: String, isDefault: Boolean) -> Unit,
) {
    var label by rememberSaveable(preview.domains) {
        mutableStateOf(preview.domains.firstOrNull().orEmpty())
    }
    var domainFilter by rememberSaveable(preview.domains) {
        mutableStateOf(
            preview.domains.firstOrNull()?.let { Urls.siteKey("https://$it") }
                .orEmpty(),
        )
    }
    var isDefault by remember { mutableStateOf(true) }

    val initialLabel = preview.domains.firstOrNull().orEmpty()
    val initialDomainFilter = preview.domains.firstOrNull()
        ?.let { Urls.siteKey("https://$it") }.orEmpty()
    val domainValid = domainFilter.isBlank() ||
        domainFilter.trim().matches(
            Regex("[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+"),
        )
    fun resetDraft() {
        label = initialLabel
        domainFilter = initialDomainFilter
        isDefault = true
    }
    CookieConfigPage(
        title = stringResource(R.string.ui_import_cookie_profile),
        onDismiss = {
            resetDraft()
            onDismiss()
        },
        actionLabel = stringResource(R.string.ui_import),
        actionEnabled = label.isNotBlank() && domainValid,
        dirty = label != initialLabel ||
            domainFilter != initialDomainFilter || !isDefault,
        modifiedCount = listOf(
            label != initialLabel,
            domainFilter != initialDomainFilter,
            !isDefault,
        ).count { it },
        validationError = when {
            label.isBlank() -> stringResource(R.string.config_name_required)
            !domainValid -> stringResource(R.string.config_url_invalid)
            else -> null
        },
        onReset = { resetDraft() },
        onAction = {
            val savedLabel = label.trim()
            val savedFilter = domainFilter.trim()
            val savedDefault = isDefault
            resetDraft()
            onImport(savedLabel, savedFilter, savedDefault)
        },
    ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    pluralStringResource(
                        R.plurals.cookies_import_count,
                        preview.records.size,
                        preview.records.size,
                    ),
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
                    autoCorrectEnabled = true,
                    fieldDefault = ConfigFieldDefault(
                        text = initialLabel.ifBlank {
                            stringResource(R.string.config_value_empty)
                        },
                        modified = label != initialLabel,
                        onReset = { label = initialLabel },
                    ),
                )
                OptionTextField(
                    label = stringResource(R.string.ui_only_import_domain),
                    value = domainFilter,
                    onValueChange = { domainFilter = it },
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                    supportingText = stringResource(R.string.ui_leave_blank_to_import_every_domain_in_the_file),
                    isError = !domainValid,
                    fieldDefault = ConfigFieldDefault(
                        text = initialDomainFilter.ifBlank {
                            stringResource(R.string.config_value_empty)
                        },
                        modified = domainFilter != initialDomainFilter,
                        onReset = { domainFilter = initialDomainFilter },
                    ),
                )
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.ui_default_for_site))
                    },
                    trailingContent = {
                        Switch(
                            checked = isDefault,
                            onCheckedChange = { isDefault = it },
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.toggleable(
                        value = isDefault,
                        role = Role.Switch,
                        onValueChange = { isDefault = it },
                    ),
                )
            }
    }
}

@Composable
private fun CookieConfigPage(
    title: String,
    onDismiss: () -> Unit,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
    dirty: Boolean = false,
    modifiedCount: Int = 0,
    validationError: String? = null,
    onReset: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (actionLabel != null && onAction != null) {
        ConfigPopup(
            title = title,
            subtitle = stringResource(R.string.nav_cookies),
            dirty = dirty,
            modifiedCount = modifiedCount,
            validationError = validationError,
            saveEnabled = actionEnabled,
            saveLabel = actionLabel,
            onReset = onReset,
            onCancel = onDismiss,
            onSave = onAction,
            content = content,
        )
        return
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                PageTopBar(
                    title = title,
                    subtitle = stringResource(R.string.nav_cookies),
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.ui_back),
                            )
                        }
                    },
                )
            },
            bottomBar = {
                if (actionLabel != null && onAction != null) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .imePadding()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Button(
                                onClick = onAction,
                                enabled = actionEnabled,
                                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                            ) {
                                Text(actionLabel)
                            }
                        }
                    }
                }
            },
        ) { padding ->
            AdaptivePage(modifier = Modifier.padding(padding)) { layout ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .padding(horizontal = layout.pagePadding, vertical = 8.dp),
                ) {
                    content()
                }
            }
        }
    }
}
