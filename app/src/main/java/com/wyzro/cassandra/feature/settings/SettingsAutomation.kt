package com.wyzro.cassandra.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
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
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingSwitch
import com.wyzro.cassandra.ui.SettingsGroup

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
    SettingsGroup {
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
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.automation_token),
                    style = MaterialTheme.typography.titleSmall,
                )
                SelectionContainer {
                    Text(
                        general.automationToken,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            clipboard.setText(
                                AnnotatedString(general.automationToken),
                            )
                            actions.showMessage(copiedMessage)
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.automation_copy))
                    }
                    FilledTonalButton(
                        onClick = {
                            actions.updateSettings { current ->
                                current.copy(
                                    automationToken =
                                        AutomationAuth.generateToken(),
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.automation_regenerate))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.automation_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
