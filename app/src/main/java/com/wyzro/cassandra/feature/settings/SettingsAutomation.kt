package com.wyzro.cassandra.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.automation.AutomationAuth
import com.wyzro.cassandra.core.settings.GeneralSettings
import com.wyzro.cassandra.ui.FeatureInfoRow
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingActions
import com.wyzro.cassandra.ui.SettingDivider
import com.wyzro.cassandra.ui.SettingNote
import com.wyzro.cassandra.ui.SettingSwitch
import com.wyzro.cassandra.ui.icons.filled.Bolt

/**
 * Automation intents: off by default, token shown only here so the user
 * can copy it into their automation app. Regenerating replaces the
 * token immediately; the old one stops working.
 */
@Composable
internal fun SettingsAutomationSection(
    general: GeneralSettings,
    actions: SettingsActions,
) {
    val clipboard = LocalClipboardManager.current
    val copiedMessage = stringResource(R.string.automation_copied)
    SectionTitle(stringResource(R.string.automation_title))
    FeatureInfoRow(
        title = stringResource(R.string.info_automation_title),
        body = stringResource(R.string.info_automation_body),
    )
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingSwitch(
            icon = Icons.Filled.Bolt,
            title = stringResource(R.string.automation_title),
            subtitle = stringResource(R.string.automation_subtitle),
            checked = general.automationEnabled,
            onCheckedChange = { enabled ->
                actions.updateSettings { current ->
                    current.copy(
                        automationEnabled = enabled,
                        automationToken = if (enabled &&
                            current.automationToken.isBlank()
                        ) {
                            AutomationAuth.generateToken()
                        } else {
                            current.automationToken
                        },
                    )
                }
            },
        )
        if (general.automationToken.isNotBlank()) {
            SettingDivider()
            Column(
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
            ) {
                // The token block sits under the row's text column.
                Column(modifier = Modifier.padding(start = 40.dp)) {
                    Text(
                        stringResource(R.string.automation_token),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SelectionContainer {
                        Text(
                            general.automationToken,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                SettingActions {
                    action { modifier ->
                        FilledTonalButton(
                            onClick = {
                                clipboard.setText(
                                    AnnotatedString(general.automationToken),
                                )
                                actions.showMessage(copiedMessage)
                            },
                            modifier = modifier,
                        ) {
                            Text(stringResource(R.string.automation_copy))
                        }
                    }
                    action { modifier ->
                        FilledTonalButton(
                            onClick = {
                                actions.updateSettings { current ->
                                    current.copy(
                                        automationToken =
                                            AutomationAuth.generateToken(),
                                    )
                                }
                            },
                            modifier = modifier,
                        ) {
                            Text(stringResource(R.string.automation_regenerate))
                        }
                    }
                }
                SettingNote(stringResource(R.string.automation_help))
            }
        }
    }
}
