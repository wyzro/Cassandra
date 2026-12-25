package com.wyzro.cassandra.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.IconButton
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ElevatedFilterChip
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.res.stringResource
import com.wyzro.cassandra.R
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.wyzro.cassandra.ui.theme.CassandraSpacing
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

enum class WindowLayout {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

data class AdaptiveLayout(
    val width: Dp,
    val height: Dp,
    val window: WindowLayout,
    val pagePadding: Dp,
    val contentMaxWidth: Dp,
    val isLandscape: Boolean,
) {
    val isCompact: Boolean get() = window == WindowLayout.COMPACT
    val isExpanded: Boolean get() = window == WindowLayout.EXPANDED
}

@Composable
fun AdaptivePage(
    modifier: Modifier = Modifier,
    content: @Composable (AdaptiveLayout) -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val layout = when {
            maxWidth < 600.dp -> AdaptiveLayout(
                width = maxWidth,
                height = maxHeight,
                window = WindowLayout.COMPACT,
                pagePadding = if (maxWidth < 360.dp) 16.dp else 20.dp,
                contentMaxWidth = 680.dp,
                isLandscape = maxWidth > maxHeight,
            )
            maxWidth < 840.dp -> AdaptiveLayout(
                width = maxWidth,
                height = maxHeight,
                window = WindowLayout.MEDIUM,
                pagePadding = 24.dp,
                contentMaxWidth = 640.dp,
                isLandscape = maxWidth > maxHeight,
            )
            else -> AdaptiveLayout(
                width = maxWidth,
                height = maxHeight,
                window = WindowLayout.EXPANDED,
                pagePadding = 32.dp,
                contentMaxWidth = 720.dp,
                isLandscape = maxWidth > maxHeight,
            )
        }
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = layout.contentMaxWidth)
                    .fillMaxWidth(),
            ) {
                content(layout)
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageTopBar(
    title: String,
    subtitle: String = "",
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    large: Boolean = false,
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    if (large) {
        LargeTopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = navigationIcon,
            actions = actions,
            scrollBehavior = scrollBehavior,
        )
        return
    }
    TopAppBar(
        title = {
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        navigationIcon = navigationIcon,
        actions = actions,
    )
}

/**
 * Standalone icon button for top-bar and secondary actions: no idle
 * container, 48dp touch target, ripple only while pressed.
 */
@Composable
fun AccentIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier,
        content = content,
    )
}

/**
 * Plain leading list icon with no container. The fixed 40dp column keeps
 * row text on one alignment grid; accent stays reserved for selected
 * states and primary actions, so list icons stay quiet.
 */
@Composable
fun AccentLeadingIcon(icon: ImageVector, toneSeed: String = "") {
    Box(
        modifier = Modifier.size(40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null)
    }
}


@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
) {
    Column(modifier = modifier.padding(top = CassandraSpacing.sectionTop, bottom = CassandraSpacing.sectionBottom)) {
        Text(
            text = title,
style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SettingsGroup(content: @Composable () -> Unit) {
    // Tonal group: one stock elevated card in the low container tier
    // holds the rows, which stay transparent so the group reads as a
    // single surface against the page background.
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        ) {
            content()
        }
    }
}

@Composable
fun FloatingActionSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // Flat action row on the background; emphasis comes from the actions.
    Box(modifier = modifier) {
        content()
    }
}

@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    value: String = "",
    onClick: (() -> Unit)? = null,
) {
    Column {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (subtitle.isBlank()) null else ({ Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }),
        leadingContent = { AccentLeadingIcon(icon, toneSeed = title) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value.isNotBlank()) {
                    Text(
                        value,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onClick != null) {
                    if (value.isNotBlank()) Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForwardIos,
                        contentDescription = null,
                    )
                }
            }
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
        ),
        modifier = if (onClick != null) {
            Modifier.clickable(role = Role.Button, onClick = onClick)
        } else {
            Modifier
        },
    )
    }
}

@Composable
fun SettingSwitch(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Column {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (subtitle.isBlank()) null else ({ Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }),
        leadingContent = { AccentLeadingIcon(icon, toneSeed = title) },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
        ),
        modifier = Modifier.clickable(role = Role.Switch, enabled = enabled) {
            onCheckedChange(!checked)
        },
    )
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 340.dp),
        )
        if (primaryActionLabel != null && onPrimaryAction != null) {
            Spacer(Modifier.height(24.dp))
            Button(onClick = onPrimaryAction) {
                Text(primaryActionLabel, maxLines = 1)
            }
        }
        if (secondaryActionLabel != null && onSecondaryAction != null) {
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(
                onClick = onSecondaryAction,
                ) {
                Text(secondaryActionLabel, maxLines = 1)
            }
        }
    }
}

@Composable
fun MediaThumbnail(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Image, contentDescription = contentDescription)
        if (url.isNotBlank()) {
            val context = LocalContext.current
            val density = LocalDensity.current
            val targetWidth = thumbnailBucket(
                with(density) {
                    if (maxWidth.value.isFinite()) maxWidth.roundToPx() else 640
                },
            )
            val targetHeight = thumbnailBucket(
                with(density) {
                    if (maxHeight.value.isFinite()) maxHeight.roundToPx() else 360
                },
            ).coerceAtMost(720)
            val displayUrl = thumbnailUrlForWidth(url, targetWidth)
            val request = remember(context, displayUrl, targetWidth, targetHeight) {
                ImageRequest.Builder(context)
                    .data(displayUrl)
                    .size(targetWidth, targetHeight)
                    .scale(Scale.FILL)
                    .precision(Precision.INEXACT)
                    .memoryCacheKey("$displayUrl@${targetWidth}x$targetHeight")
                    .diskCacheKey(displayUrl)
                    .allowRgb565(true)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
fun StatusChip(text: String, modifier: Modifier = Modifier) {
    ElevatedFilterChip(
        selected = true,
        onClick = {},
        label = { Text(text, maxLines = 1) },
        modifier = modifier,
    )
}

/**
 * Stock Material 3 search field, used only for actual search inputs:
 * the unified search-or-URL entry and in-page search fields. Form and
 * option entry uses [OptionTextField]. All shape, color, elevation, and
 * typography come from Material defaults and the theme color scheme.
 *
 * These are in-page fields: the content below the field is the search
 * surface, so there is no separate expanded suggestion panel. The
 * input field therefore runs in the expanded state directly. Wrapping
 * it in the collapsed state-based SearchBar without an expanded
 * counterpart makes a tap expand into nothing and the keyboard never
 * appears; pairing it with an empty expanded docked bar covers the
 * page with a blank panel instead.
 *
 * [autoFocus] requests focus and shows the keyboard after
 * [autoFocusDelayMillis], so a page transition can finish first.
 * [onExpand] instead reports the tap on a read-only field (the Home
 * entry point) through focus, so the caller can open its own search
 * interface without an overlay intercepting touches.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onSearch: (String) -> Unit = {},
    autoFocus: Boolean = false,
    autoFocusDelayMillis: Long = 0,
    onExpand: (() -> Unit)? = null,
) {
    val textFieldState = rememberTextFieldState(value)
    val searchBarState = rememberSearchBarState(
        initialValue = SearchBarValue.Expanded,
    )
    val focusRequester = remember { FocusRequester() }
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnExpand by rememberUpdatedState(onExpand)
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(value) {
        if (textFieldState.text.toString() != value) {
            textFieldState.edit { replace(0, length, value) }
        }
    }
    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }.collect { text ->
            if (text != currentValue) currentOnValueChange(text)
        }
    }
    LaunchedEffect(autoFocus, autoFocusDelayMillis) {
        if (autoFocus) {
            if (autoFocusDelayMillis > 0) delay(autoFocusDelayMillis)
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    // The expanded input field is transparent on its own because the
    // expanded surface normally paints the container behind it. In-page
    // fields paint that container with the search bar's own default
    // shape and container color, so the field keeps its stock pill
    // affordance without a separate expanded panel.
    Surface(
        modifier = modifier,
        shape = SearchBarDefaults.inputFieldShape,
        color = SearchBarDefaults.colors().containerColor,
    ) {
        SearchBarDefaults.InputField(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { focusState ->
                    if (focusState.isFocused) currentOnExpand?.invoke()
                },
            textFieldState = textFieldState,
            searchBarState = searchBarState,
            onSearch = onSearch,
            enabled = enabled,
            readOnly = readOnly,
            placeholder = if (placeholder.isBlank()) {
                null
            } else {
                { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            },
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            keyboardOptions = keyboardOptions,
            lineLimits = if (singleLine) {
                TextFieldLineLimits.SingleLine
            } else {
                TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 5)
            },
        )
    }
}

@Composable
fun OptionTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    supportingText: String = "",
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    placeholder: String = "",
    isError: Boolean = false,
    focusRequester: FocusRequester? = null,
) {
    // Form entry uses the stock outlined text field: label inside the
    // field, default shape, height, colors, and state layers. SearchBar
    // is reserved for actual search inputs.
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = if (focusRequester != null) {
            modifier.focusRequester(focusRequester)
        } else {
            modifier
        },
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        placeholder = if (placeholder.isBlank()) {
            null
        } else {
            { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        supportingText = if (supportingText.isBlank()) {
            null
        } else {
            { Text(supportingText) }
        },
        trailingIcon = if (singleLine && value.isNotEmpty()) {
            {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.bulk_clear_selection),
                    )
                }
            }
        } else {
            null
        },
        isError = isError,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        maxLines = if (singleLine) 1 else 5,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = if (singleLine) ImeAction.Next else ImeAction.Default,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> DropdownField(
    label: String,
    value: T,
    options: List<T>,
    optionLabel: (T) -> String,
    onValueChange: (T) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    supportingText: String? = null,
    optionSupporting: ((T) -> String?)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    // Stock exposed dropdown menu: read-only outlined field with the
    // label inside, anchored menu with check state for the selection.
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = optionLabel(value),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingText = supportingText?.let { text -> { Text(text) } },
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(optionLabel(option))
                            optionSupporting?.invoke(option)?.let { supporting ->
                                Text(
                                    supporting,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    leadingIcon = {
                        Box(
                            modifier = Modifier.size(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (option == value) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                )
                            }
                        }
                    },
                    onClick = {
                        onValueChange(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
fun SkeletonBlock(modifier: Modifier = Modifier, reduceMotion: Boolean = false) {
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

@Composable
fun SkeletonList(rows: Int = 4, modifier: Modifier = Modifier, reduceMotion: Boolean = false) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        repeat(rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBlock(Modifier.size(width = 92.dp, height = 56.dp), reduceMotion)
                Spacer(Modifier.width(14.dp))
                Column(
                    modifier = Modifier.weight(1f).height(56.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    SkeletonBlock(Modifier.fillMaxWidth(0.85f).height(16.dp), reduceMotion)
                    SkeletonBlock(Modifier.fillMaxWidth(0.5f).height(13.dp), reduceMotion)
                }
            }
        }
    }
}

