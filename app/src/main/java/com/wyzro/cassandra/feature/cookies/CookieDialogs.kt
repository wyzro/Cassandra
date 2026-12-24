package com.wyzro.cassandra.feature.cookies

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.security.CookieImportPreview
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.StatusChip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SiteListDialog(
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
internal fun CookieProfileCard(
    profile: CookieProfileUi,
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
internal fun LoginSetupDialog(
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
internal fun ImportCookiesDialog(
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
