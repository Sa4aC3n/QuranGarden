package com.qurangarden.app.feature

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qurangarden.app.BuildConfig
import com.qurangarden.app.R
import com.qurangarden.core.settings.ReadingPreferences

private enum class SettingsPanel { HOME, READING, ABOUT, HELP, PRIVACY }

/** Local information and display settings. Protected actions remain with the parent gate. */
@Composable
fun AppSettingsScreen(
    preferences: ReadingPreferences,
    language: String,
    onUpdate: (ReadingPreferences) -> Unit,
    onBack: () -> Unit,
    busy: Boolean = false,
    previewAyahText: String? = null,
    onParentAccess: () -> Unit,
) {
    var panel by remember(language) { mutableStateOf(SettingsPanel.HOME) }
    val returnToSettings = { panel = SettingsPanel.HOME }
    BackHandler(enabled = panel != SettingsPanel.HOME, onBack = returnToSettings)

    when (panel) {
        SettingsPanel.HOME -> LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { InformationHeading(stringResource(R.string.app_settings_title)) }
            item { Text(stringResource(R.string.app_settings_description)) }
            item {
                SettingsChoice(R.string.app_settings_reading, R.string.app_settings_reading_description, !busy) {
                    panel = SettingsPanel.READING
                }
            }
            item {
                SettingsChoice(R.string.app_settings_parent, R.string.app_settings_parent_description, !busy,
                    onParentAccess)
            }
            item {
                SettingsChoice(R.string.app_settings_about, R.string.app_settings_about_description, !busy) {
                    panel = SettingsPanel.ABOUT
                }
            }
            item {
                SettingsChoice(R.string.app_settings_help, R.string.app_settings_help_description, !busy) {
                    panel = SettingsPanel.HELP
                }
            }
            item {
                SettingsChoice(R.string.app_settings_privacy, R.string.app_settings_privacy_description, !busy) {
                    panel = SettingsPanel.PRIVACY
                }
            }
            item { SettingsBackButton(onBack) }
        }
        SettingsPanel.READING -> ReadingSettingsScreen(preferences, language, onUpdate, returnToSettings,
            busy, previewAyahText)
        SettingsPanel.ABOUT -> AppInfoPanel(onBack = returnToSettings)
        SettingsPanel.HELP -> HelpPanel(onBack = returnToSettings, onParentAccess = onParentAccess, busy = busy)
        SettingsPanel.PRIVACY -> PrivacyCenterPanel(onBack = returnToSettings,
            onParentAccess = onParentAccess, busy = busy)
    }
}

@Composable
fun AppInfoPanel(onBack: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val supportEmail = stringResource(R.string.app_info_support_email)
    var supportUnavailable by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { InformationHeading(stringResource(R.string.app_settings_about)) }
        item { Text(stringResource(R.string.app_info_name)) }
        item { Text(stringResource(R.string.app_info_version, BuildConfig.VERSION_NAME)) }
        item { Text(stringResource(R.string.app_info_publisher, stringResource(R.string.app_info_publisher_name))) }
        item { InformationCard(R.string.app_info_learning_title, R.string.app_info_learning_description) }
        item { InformationCard(R.string.app_info_sources_title, R.string.app_info_sources_description) }
        item {
            if (BuildConfig.IS_INTERNAL_PREVIEW) {
                InformationCard(R.string.app_info_preview_title, R.string.app_info_preview_description)
            }
        }
        item {
            Text(stringResource(R.string.app_info_support_description))
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { supportUnavailable = runCatching { uriHandler.openUri("mailto:$supportEmail") }.isFailure },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.app_info_contact_support, supportEmail)) }
            if (supportUnavailable) {
                Text(stringResource(R.string.app_info_no_email_app))
                SelectionContainer { Text(supportEmail) }
            }
        }
        item { SettingsBackButton(onBack) }
    }
}

/** Instructions describe the actual actions; practice never implies automatic mastery. */
@Composable
fun HelpPanel(onBack: () -> Unit, onParentAccess: () -> Unit, busy: Boolean = false) {
    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { InformationHeading(stringResource(R.string.app_settings_help)) }
        item { InformationCard(R.string.app_help_start_title, R.string.app_help_start_description) }
        item { InformationCard(R.string.app_help_practice_title, R.string.app_help_practice_description) }
        item { InformationCard(R.string.app_help_recall_title, R.string.app_help_recall_description) }
        item { InformationCard(R.string.app_help_audio_title, R.string.app_help_audio_description) }
        item { InformationCard(R.string.app_help_meanings_title, R.string.app_help_meanings_description) }
        item { InformationCard(R.string.app_help_parent_title, R.string.app_help_parent_description) }
        item { InformationCard(R.string.app_help_backup_title, R.string.app_help_backup_description) }
        item { InformationCard(R.string.app_help_accessibility_title, R.string.app_help_accessibility_description) }
        item { ParentControlsButton(onParentAccess, busy) }
        item { SettingsBackButton(onBack) }
    }
}

/** In-app data-flow information, not a claim that a final public policy has been published. */
@Composable
fun PrivacyCenterPanel(onBack: () -> Unit, onParentAccess: () -> Unit, busy: Boolean = false) {
    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { InformationHeading(stringResource(R.string.app_settings_privacy)) }
        item { InformationCard(R.string.app_privacy_local_title, R.string.app_privacy_local_description) }
        item { InformationCard(R.string.app_privacy_security_title, R.string.app_privacy_security_description) }
        item { InformationCard(R.string.app_privacy_cloud_title, R.string.app_privacy_cloud_description) }
        item { InformationCard(R.string.app_privacy_audio_title, R.string.app_privacy_audio_description) }
        item { InformationCard(R.string.app_privacy_listening_title, R.string.app_privacy_listening_description) }
        item { InformationCard(R.string.app_privacy_challenges_title, R.string.app_privacy_challenges_description) }
        item { InformationCard(R.string.app_privacy_reminders_title, R.string.app_privacy_reminders_description) }
        item { InformationCard(R.string.app_privacy_permissions_title, R.string.app_privacy_permissions_description) }
        item { InformationCard(R.string.app_privacy_child_delete_title, R.string.app_privacy_child_delete_description) }
        item { InformationCard(R.string.app_privacy_account_delete_title, R.string.app_privacy_account_delete_description) }
        item { InformationCard(R.string.app_privacy_backups_title, R.string.app_privacy_backups_description) }
        item { InformationCard(R.string.app_privacy_policy_title, R.string.app_privacy_policy_description) }
        item { PublicInformationLink(R.string.app_privacy_open_policy, R.string.app_privacy_policy_url, !busy) }
        item { PublicInformationLink(R.string.app_privacy_open_deletion, R.string.app_privacy_deletion_url, !busy) }
        item { ParentControlsButton(onParentAccess, busy) }
        item { SettingsBackButton(onBack) }
    }
}

/** Opens fixed public information only after a tap; no family data enters the URL. */
@Composable
private fun PublicInformationLink(labelResource: Int, urlResource: Int, enabled: Boolean) {
    val uriHandler = LocalUriHandler.current
    val url = stringResource(urlResource)
    var unavailable by remember(url) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { unavailable = runCatching { uriHandler.openUri(url) }.isFailure },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            enabled = enabled,
        ) { Text(stringResource(labelResource)) }
        if (unavailable) Text(stringResource(R.string.app_privacy_no_browser))
        SelectionContainer { Text(url, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun SettingsChoice(titleResource: Int, descriptionResource: Int, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth().heightIn(min = 72.dp), enabled = enabled) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(titleResource), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(descriptionResource), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun InformationHeading(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.semantics { heading() })
}

@Composable
private fun InformationCard(titleResource: Int, descriptionResource: Int) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(titleResource), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(descriptionResource), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ParentControlsButton(onParentAccess: () -> Unit, busy: Boolean) {
    OutlinedButton(onParentAccess, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy) {
        Text(stringResource(R.string.app_settings_parent_open))
    }
}

@Composable
private fun SettingsBackButton(onBack: () -> Unit) {
    Button(onBack, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(stringResource(R.string.app_settings_back))
    }
}
