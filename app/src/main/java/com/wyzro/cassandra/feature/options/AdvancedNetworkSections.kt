package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.ui.FeatureDocsSummary
import com.wyzro.cassandra.ui.FeatureInfo
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.icons.filled.Visibility
import com.wyzro.cassandra.ui.icons.filled.VisibilityOff

@Composable
internal fun AdvancedNetworkSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    group: Int = -1,
) {
    AdvancedGroup(
        title = stringResource(R.string.ui_network_and_downloader),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        if (group < 0 || group == 0) {
            SwitchOption(
                title = stringResource(R.string.ui_use_aria2c),
                subtitle = stringResource(R.string.ui_faster_for_some_http_downloads_with_native_fallb),
                checked = options.useAria2c,
                onCheckedChange = { onOptionsChange(options.copy(useAria2c = it)) },
            )
            FeatureDocsSummary(
                FeatureInfo(
                    title = stringResource(R.string.info_aria2c_title),
                    body = stringResource(R.string.info_aria2c_body),
                    docsUrl = "https://github.com/aria2/aria2",
                ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField(
                    label = stringResource(R.string.ui_aria2c_connections),
                    value = options.aria2cConnections,
                    onValueChange = { onOptionsChange(options.copy(aria2cConnections = it)) },
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    label = stringResource(R.string.ui_concurrent_fragments),
                    value = options.concurrentFragments,
                    onValueChange = { onOptionsChange(options.copy(concurrentFragments = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OptionTextField(
                    label = stringResource(R.string.ui_rate_limit),
                    value = options.rateLimit,
                    onValueChange = { onOptionsChange(options.copy(rateLimit = it)) },
                    placeholder = "5M",
                    modifier = Modifier.weight(1f),
                )
                OptionTextField(
                    label = stringResource(R.string.ui_throttled_rate),
                    value = options.throttledRate,
                    onValueChange = { onOptionsChange(options.copy(throttledRate = it)) },
                    placeholder = "100K",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (group < 0 || group == 1) {
            OptionTextField(
                label = stringResource(R.string.ui_proxy),
                value = options.proxy,
                onValueChange = { onOptionsChange(options.copy(proxy = it)) },
                keyboardType = KeyboardType.Uri,
                placeholder = "socks5://host:1080",
                supportingText = stringResource(R.string.ui_proxy_credentials_are_redacted_from_logs),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SwitchOption(
                    title = stringResource(R.string.ui_force_ipv4),
                    checked = options.forceIpv4,
                    onCheckedChange = {
                        onOptionsChange(options.copy(forceIpv4 = it, forceIpv6 = if (it) false else options.forceIpv6))
                    },
                )
                SwitchOption(
                    title = stringResource(R.string.ui_force_ipv6),
                    checked = options.forceIpv6,
                    onCheckedChange = {
                        onOptionsChange(options.copy(forceIpv6 = it, forceIpv4 = if (it) false else options.forceIpv4))
                    },
                )
            }
        }
        if (group < 0 || group == 2) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField(
                    label = stringResource(R.string.ui_socket_timeout),
                    value = options.socketTimeoutSeconds,
                    onValueChange = { onOptionsChange(options.copy(socketTimeoutSeconds = it)) },
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    label = stringResource(R.string.ui_retries),
                    value = options.retries,
                    onValueChange = { onOptionsChange(options.copy(retries = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField(
                    label = stringResource(R.string.ui_fragment_retries),
                    value = options.fragmentRetries,
                    onValueChange = { onOptionsChange(options.copy(fragmentRetries = it)) },
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    label = stringResource(R.string.ui_sleep_requests),
                    value = options.sleepRequestsSeconds,
                    onValueChange = { onOptionsChange(options.copy(sleepRequestsSeconds = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField(
                    label = stringResource(R.string.ui_sleep_interval),
                    value = options.sleepIntervalSeconds,
                    onValueChange = { onOptionsChange(options.copy(sleepIntervalSeconds = it)) },
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    label = stringResource(R.string.ui_max_sleep),
                    value = options.maxSleepIntervalSeconds,
                    onValueChange = { onOptionsChange(options.copy(maxSleepIntervalSeconds = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField(
                    label = stringResource(R.string.adv_extractor_retries),
                    value = options.extractorRetries,
                    onValueChange = { onOptionsChange(options.copy(extractorRetries = it)) },
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    label = stringResource(R.string.adv_file_access_retries),
                    value = options.fileAccessRetries,
                    onValueChange = { onOptionsChange(options.copy(fileAccessRetries = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OptionTextField(
                    label = stringResource(R.string.adv_retry_sleep),
                    value = options.retrySleep,
                    onValueChange = { onOptionsChange(options.copy(retrySleep = it)) },
                    placeholder = "fragment:exp=1:20",
                    modifier = Modifier.weight(1f),
                )
                OptionTextField(
                    label = stringResource(R.string.adv_http_chunk_size),
                    value = options.httpChunkSize,
                    onValueChange = { onOptionsChange(options.copy(httpChunkSize = it)) },
                    placeholder = "10M",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (group < 0 || group == 3) {
            OptionTextField(
                label = stringResource(R.string.adv_source_address),
                value = options.sourceAddress,
                onValueChange = { onOptionsChange(options.copy(sourceAddress = it)) },
                keyboardType = KeyboardType.Uri,
                placeholder = "192.168.1.2",
            )
            SwitchOption(
                title = stringResource(R.string.adv_abort_unavailable_fragments),
                checked = options.abortOnUnavailableFragments,
                onCheckedChange = { onOptionsChange(options.copy(abortOnUnavailableFragments = it)) },
            )
            SwitchOption(
                title = stringResource(R.string.adv_no_check_certificates),
                checked = options.noCheckCertificates,
                onCheckedChange = { onOptionsChange(options.copy(noCheckCertificates = it)) },
            )
        }
    }
}

@Composable
internal fun AdvancedExtractorSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    group: Int = -1,
) {
    AdvancedGroup(
        title = stringResource(R.string.ui_extractor_and_request),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        if (group < 0 || group == 0) {
            OptionTextField(
                label = stringResource(R.string.ui_match_filters),
                value = options.matchFilters,
                onValueChange = { onOptionsChange(options.copy(matchFilters = it)) },
                placeholder = "duration > 60 & !is_live",
            )
            OptionTextField(
                label = stringResource(R.string.ui_break_match_filters),
                value = options.breakMatchFilters,
                onValueChange = { onOptionsChange(options.copy(breakMatchFilters = it)) },
            )
            val extractorArgumentsError =
                Arguments.validateExtractorArguments(options.extractorArguments)
            OptionTextField(
                label = stringResource(R.string.ui_extractor_arguments),
                value = options.extractorArguments,
                onValueChange = { onOptionsChange(options.copy(extractorArguments = it)) },
                placeholder = "youtube:player_client=default",
                supportingText = extractorArgumentsError.orEmpty(),
                singleLine = false,
                isError = extractorArgumentsError != null,
            )
        }
        if (group < 0 || group == 1) {
            // Masked by default like other credentials, with a show toggle.
            var poTokenVisible by remember { mutableStateOf(false) }
            val poTokenError = Arguments.validatePoToken(options.poToken)
            OptionTextField(
                label = stringResource(R.string.ui_po_token),
                value = options.poToken,
                onValueChange = { onOptionsChange(options.copy(poToken = it)) },
                placeholder = "mweb.gvs+TOKEN",
                supportingText = poTokenError ?: stringResource(
                    R.string.ui_stored_with_this_task_tokens_are_short_lived_and,
                ),
                isError = poTokenError != null,
                singleLine = false,
                keyboardType = KeyboardType.Password,
                visualTransformation = if (poTokenVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { poTokenVisible = !poTokenVisible }) {
                        Icon(
                            if (poTokenVisible) {
                                Icons.Filled.VisibilityOff
                            } else {
                                Icons.Filled.Visibility
                            },
                            contentDescription = stringResource(
                                if (poTokenVisible) {
                                    R.string.ui_hide_po_token
                                } else {
                                    R.string.ui_show_po_token
                                },
                            ),
                        )
                    }
                },
            )
            val jsRuntimeError = Arguments.validateJsRuntime(options.jsRuntime)
            OptionTextField(
                label = stringResource(R.string.ui_javascript_runtime),
                value = options.jsRuntime,
                onValueChange = { onOptionsChange(options.copy(jsRuntime = it)) },
                supportingText = jsRuntimeError
                    ?: stringResource(R.string.ui_quickjs_is_bundled_other_runtimes_require_a_comp),
                isError = jsRuntimeError != null,
            )
            OptionTextField(
                label = stringResource(R.string.ui_tls_impersonation_target),
                value = options.impersonate,
                onValueChange = { onOptionsChange(options.copy(impersonate = it)) },
                placeholder = "chrome",
                supportingText = stringResource(R.string.ui_requires_an_engine_build_with_curl_cffi_support),
            )
        }
        if (group < 0 || group == 2) {
            OptionTextField(
                label = stringResource(R.string.ui_user_agent),
                value = options.userAgent,
                onValueChange = { onOptionsChange(options.copy(userAgent = it)) },
                singleLine = false,
            )
            OptionTextField(
                label = stringResource(R.string.ui_referer),
                value = options.referer,
                onValueChange = { onOptionsChange(options.copy(referer = it)) },
                keyboardType = KeyboardType.Uri,
            )
            OptionTextField(
                label = stringResource(R.string.ui_http_headers),
                value = options.httpHeaders,
                onValueChange = { onOptionsChange(options.copy(httpHeaders = it)) },
                placeholder = "Accept-Language: en-US",
                supportingText = stringResource(R.string.ui_one_header_per_line),
                singleLine = false,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OptionTextField(
                    label = stringResource(R.string.ui_geo_bypass_country),
                    value = options.geoBypassCountry,
                    onValueChange = { onOptionsChange(options.copy(geoBypassCountry = it.uppercase().take(2))) },
                    placeholder = "ID",
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    label = stringResource(R.string.ui_age_limit),
                    value = options.ageLimit,
                    onValueChange = { onOptionsChange(options.copy(ageLimit = it)) },
                    modifier = Modifier.weight(1f),
                )
            }
            SwitchOption(
                title = stringResource(R.string.ui_live_from_start),
                checked = options.liveFromStart,
                onCheckedChange = { onOptionsChange(options.copy(liveFromStart = it)) },
            )
            NumberField(
                label = stringResource(R.string.ui_wait_for_video_seconds),
                value = options.waitForVideoSeconds,
                onValueChange = { onOptionsChange(options.copy(waitForVideoSeconds = it)) },
            )
        }
    }
}

@Composable
internal fun AdvancedCustomSection(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    visible: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    group: Int = -1,
) {
    AdvancedGroup(
        title = stringResource(R.string.ui_custom_arguments),
        visible = visible,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        if (group < 0 || group == 0) {
            val customArgumentsError =
                Arguments.validateCustomArgumentText(options.customArguments)
            OptionTextField(
                label = stringResource(R.string.ui_additional_yt_dlp_arguments),
                value = options.customArguments,
                onValueChange = { onOptionsChange(options.copy(customArguments = it)) },
                placeholder = "--no-mtime --write-comments",
                supportingText = customArgumentsError
                    ?: stringResource(R.string.ui_dangerous_execution_and_filesystem_options_are_b),
                singleLine = false,
                isError = customArgumentsError != null,
            )
            run {
                val customCommandError = Arguments.validateCustomArgumentText(
                    options.customCommand,
                    allowUrlPlaceholder = true,
                )
                OptionTextField(
                    label = stringResource(R.string.ui_custom_command_arguments),
                    value = options.customCommand,
                    onValueChange = { onOptionsChange(options.copy(customCommand = it)) },
                    placeholder = "-f bv*+ba/b {url}",
                    supportingText = customCommandError
                        ?: stringResource(R.string.ui_cassandra_appends_the_url_when_url_is_omitted),
                    singleLine = false,
                    isError = customCommandError != null,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
