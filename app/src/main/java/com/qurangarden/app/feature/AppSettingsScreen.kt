package com.qurangarden.app.feature

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.qurangarden.app.BuildConfig
import com.qurangarden.app.R
import com.qurangarden.app.ui.DecorativeBadge
import com.qurangarden.app.ui.GardenCard
import com.qurangarden.app.ui.GardenCardTone
import com.qurangarden.app.ui.GentleDialog
import com.qurangarden.app.ui.LocalReadingPreferences
import com.qurangarden.app.ui.QgPalette
import com.qurangarden.app.ui.TactileActionButton
import com.qurangarden.core.settings.ReadingPreferences

private enum class SettingsPanel { HOME, READING, ABOUT, HELP, PRIVACY }

private val PLAY_STORE_PACKAGE_ID: String
    get() = BuildConfig.APPLICATION_ID.removeSuffix(".debug")

private val PLAY_STORE_WEB_URL: String
    get() = "https://play.google.com/store/apps/details?id=$PLAY_STORE_PACKAGE_ID"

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
    val context = LocalContext.current
    var panel by remember(language) { mutableStateOf(SettingsPanel.HOME) }
    var showAboutDialog by remember(language) { mutableStateOf(false) }
    var showTermsDialog by remember(language) { mutableStateOf(false) }
    var showPrivacyDialog by remember(language) { mutableStateOf(false) }
    var actionFeedbackRes by remember(language) { mutableStateOf<Int?>(null) }

    val returnToSettings = { panel = SettingsPanel.HOME }
    BackHandler(enabled = panel != SettingsPanel.HOME, onBack = returnToSettings)

    val shareMessage = stringResource(R.string.settings_share_text, PLAY_STORE_WEB_URL)
    val shareChooserTitle = stringResource(R.string.settings_share_chooser_title)

    when (panel) {
        SettingsPanel.HOME -> {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        InformationHeading(stringResource(R.string.app_settings_title))
                        Text(
                            text = stringResource(R.string.app_settings_description),
                            style = MaterialTheme.typography.bodyMedium,
                            color = QgPalette.SlateMuted,
                        )
                    }
                }
                item {
                    SettingsChoice(
                        titleResource = R.string.app_settings_reading,
                        descriptionResource = R.string.app_settings_reading_description,
                        iconSymbol = "📖",
                        enabled = !busy,
                    ) {
                        panel = SettingsPanel.READING
                    }
                }
                item {
                    SettingsChoice(
                        titleResource = R.string.app_settings_parent,
                        descriptionResource = R.string.app_settings_parent_description,
                        iconSymbol = "🔐",
                        enabled = !busy,
                        onClick = onParentAccess,
                    )
                }
                item {
                    SettingsChoice(
                        titleResource = R.string.app_settings_help,
                        descriptionResource = R.string.app_settings_help_description,
                        iconSymbol = "💡",
                        enabled = !busy,
                    ) {
                        panel = SettingsPanel.HELP
                    }
                }

                // 2 side-by-side compact cards: About App (pop-up) & Update App (Google Play)
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsMiniCard(
                            iconSymbol = "🌿",
                            title = stringResource(R.string.app_settings_about),
                            subtitle = stringResource(R.string.settings_about_card_subtitle),
                            tone = GardenCardTone.EMERALD,
                            enabled = !busy,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = {
                                actionFeedbackRes = null
                                showAboutDialog = true
                            },
                        )
                        SettingsMiniCard(
                            iconSymbol = "🔄",
                            title = stringResource(R.string.settings_update_card_title),
                            subtitle = stringResource(R.string.settings_update_card_desc),
                            tone = GardenCardTone.SKY,
                            enabled = !busy,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = {
                                actionFeedbackRes = if (openGooglePlayListing(context)) null
                                else R.string.settings_store_unavailable
                            },
                        )
                    }
                }

                // Outer container card with 2 small cards inside: Share App & Rate App
                item {
                    GardenCard(
                        tone = GardenCardTone.GOLD,
                        iconSymbol = "✨",
                        title = stringResource(R.string.settings_engagement_title),
                        subtitle = stringResource(R.string.settings_engagement_subtitle),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SettingsMiniCard(
                                iconSymbol = "📤",
                                title = stringResource(R.string.settings_share_title),
                                subtitle = stringResource(R.string.settings_share_desc),
                                tone = GardenCardTone.CREAM,
                                enabled = !busy,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                onClick = {
                                    actionFeedbackRes = if (shareApplication(context, shareMessage, shareChooserTitle)) null
                                    else R.string.settings_share_unavailable
                                },
                            )
                            SettingsMiniCard(
                                iconSymbol = "⭐",
                                title = stringResource(R.string.settings_rate_title),
                                subtitle = stringResource(R.string.settings_rate_desc),
                                tone = GardenCardTone.ROSE,
                                enabled = !busy,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                onClick = {
                                    actionFeedbackRes = if (openGooglePlayListing(context)) null
                                    else R.string.settings_store_unavailable
                                },
                            )
                        }
                    }
                }

                actionFeedbackRes?.let { feedback ->
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = QgPalette.RoseSoft,
                            border = BorderStroke(1.dp, QgPalette.RoseBorder),
                        ) {
                            Text(
                                text = stringResource(feedback),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFF881337),
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                }

                // Bottom legal pages: 1- Terms of Use, 2- Privacy Policy (each opens a pop-up dialog)
                item {
                    GardenCard(
                        tone = GardenCardTone.VIOLET,
                        iconSymbol = "⚖️",
                        title = stringResource(R.string.settings_legal_section_title),
                    ) {
                        LegalPageRow(
                            iconSymbol = "📜",
                            title = stringResource(R.string.settings_terms_title),
                            subtitle = stringResource(R.string.settings_terms_desc),
                            enabled = !busy,
                            onClick = { showTermsDialog = true },
                        )
                        LegalPageRow(
                            iconSymbol = "🛡️",
                            title = stringResource(R.string.settings_privacy_popup_title),
                            subtitle = stringResource(R.string.settings_privacy_popup_desc),
                            enabled = !busy,
                            onClick = { showPrivacyDialog = true },
                        )
                    }
                }

                item { SettingsBackButton(onBack) }
            }

            if (showAboutDialog) {
                AboutAppDialog(
                    onDismiss = { showAboutDialog = false },
                    onOpenMoreDetails = {
                        showAboutDialog = false
                        panel = SettingsPanel.ABOUT
                    },
                )
            }

            if (showTermsDialog) {
                ScrollablePolicyDialog(
                    title = stringResource(R.string.settings_terms_dialog_title),
                    iconSymbol = "📜",
                    contentText = stringResource(R.string.settings_terms_content),
                    onDismiss = { showTermsDialog = false },
                )
            }

            if (showPrivacyDialog) {
                ScrollablePolicyDialog(
                    title = stringResource(R.string.settings_privacy_dialog_title),
                    iconSymbol = "🛡️",
                    contentText = stringResource(R.string.settings_privacy_content),
                    onDismiss = { showPrivacyDialog = false },
                    secondaryActionLabel = stringResource(R.string.settings_privacy_more_details),
                    onSecondaryAction = {
                        showPrivacyDialog = false
                        panel = SettingsPanel.PRIVACY
                    },
                )
            }
        }
        SettingsPanel.READING -> ReadingSettingsScreen(preferences, language, onUpdate, returnToSettings,
            busy, previewAyahText)
        SettingsPanel.ABOUT -> AppInfoPanel(onBack = returnToSettings)
        SettingsPanel.HELP -> HelpPanel(onBack = returnToSettings, onParentAccess = onParentAccess, busy = busy)
        SettingsPanel.PRIVACY -> PrivacyCenterPanel(onBack = returnToSettings,
            onParentAccess = onParentAccess, busy = busy)
    }
}

private fun openGooglePlayListing(context: Context): Boolean {
    val marketUri = "market://details?id=$PLAY_STORE_PACKAGE_ID".toUri()
    val playStoreIntent = Intent(Intent.ACTION_VIEW, marketUri).apply {
        setPackage("com.android.vending")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(playStoreIntent) }.isSuccess) return true

    val genericMarketIntent = Intent(Intent.ACTION_VIEW, marketUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(genericMarketIntent) }.isSuccess) return true

    val webIntent = Intent(Intent.ACTION_VIEW, PLAY_STORE_WEB_URL.toUri()).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching { context.startActivity(webIntent) }.isSuccess
}

private fun shareApplication(context: Context, shareText: String, chooserTitle: String): Boolean {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, shareText)
    }
    val chooserIntent = Intent.createChooser(sendIntent, chooserTitle).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching { context.startActivity(chooserIntent) }.isSuccess
}

@Composable
private fun AboutAppDialog(
    onDismiss: () -> Unit,
    onOpenMoreDetails: () -> Unit,
) {
    val highContrast = LocalReadingPreferences.current.highContrast
    GentleDialog(
        title = stringResource(R.string.settings_about_dialog_title),
        iconSymbol = "🌿",
        onDismissRequest = onDismiss,
        confirmButton = {
            TactileActionButton(
                label = stringResource(R.string.settings_dialog_close),
                isPrimary = true,
                onClick = onDismiss,
            )
        },
        dismissButton = {
            TextButton(onClick = onOpenMoreDetails) {
                Text(
                    text = stringResource(R.string.settings_about_more_details),
                    fontWeight = FontWeight.Bold,
                    color = QgPalette.EmeraldPrimary,
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_info_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (highContrast) Color.Black else QgPalette.EmeraldDeep,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.app_info_version, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (highContrast) Color.Black else QgPalette.EmeraldPrimary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(
                        R.string.app_info_publisher,
                        stringResource(R.string.app_info_publisher_name),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (highContrast) Color.Black else QgPalette.SlateMuted,
                    textAlign = TextAlign.Center,
                )
            }

            Text(
                text = stringResource(R.string.settings_about_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = if (highContrast) Color.Black else QgPalette.SlateInk,
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = if (highContrast) Color.White else QgPalette.EmeraldSoft,
                border = BorderStroke(
                    width = 1.5.dp,
                    color = if (highContrast) Color.Black else QgPalette.EmeraldBorder,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_about_features_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (highContrast) Color.Black else QgPalette.EmeraldDeep,
                    )
                    Text(
                        text = stringResource(R.string.settings_about_features_text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (highContrast) Color.Black else QgPalette.SlateInk,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScrollablePolicyDialog(
    title: String,
    iconSymbol: String,
    contentText: String,
    onDismiss: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val highContrast = LocalReadingPreferences.current.highContrast
    GentleDialog(
        title = title,
        iconSymbol = iconSymbol,
        onDismissRequest = onDismiss,
        confirmButton = {
            TactileActionButton(
                label = stringResource(R.string.settings_dialog_close),
                isPrimary = true,
                onClick = onDismiss,
            )
        },
        dismissButton = if (secondaryActionLabel != null && onSecondaryAction != null) {
            {
                TextButton(onClick = onSecondaryAction) {
                    Text(
                        text = secondaryActionLabel,
                        fontWeight = FontWeight.Bold,
                        color = QgPalette.EmeraldPrimary,
                    )
                }
            }
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = contentText,
                style = MaterialTheme.typography.bodyMedium,
                color = if (highContrast) Color.Black else QgPalette.SlateInk,
            )
        }
    }
}

@Composable
private fun SettingsMiniCard(
    iconSymbol: String,
    title: String,
    subtitle: String,
    tone: GardenCardTone,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val highContrast = LocalReadingPreferences.current.highContrast
    val (bgColor, borderColor, badgeBg, titleColor) = when {
        highContrast -> listOf(Color.White, Color.Black, Color(0xFFECECEC), Color.Black)
        tone == GardenCardTone.EMERALD -> listOf(
            Color(0xFFF4FBF7),
            QgPalette.EmeraldBorder,
            QgPalette.EmeraldMint,
            QgPalette.EmeraldDeep,
        )
        tone == GardenCardTone.SKY -> listOf(
            Color(0xFFF5FBFF),
            QgPalette.SkyBorder,
            QgPalette.SkyMid,
            Color(0xFF0C4A6E),
        )
        tone == GardenCardTone.GOLD -> listOf(
            Color(0xFFFFFDF4),
            QgPalette.GoldBorder,
            QgPalette.GoldSoft,
            QgPalette.GoldDeep,
        )
        tone == GardenCardTone.ROSE -> listOf(
            Color(0xFFFFF8F9),
            QgPalette.RoseBorder,
            QgPalette.RoseSoft,
            Color(0xFF881337),
        )
        tone == GardenCardTone.VIOLET -> listOf(
            Color(0xFFFAF8FF),
            QgPalette.VioletBorder,
            QgPalette.VioletSoft,
            Color(0xFF4C1D95),
        )
        else -> listOf(
            Color.White,
            QgPalette.EmeraldBorder,
            QgPalette.EmeraldSoft,
            QgPalette.EmeraldDeep,
        )
    }

    val cardShape = RoundedCornerShape(22.dp)
    Surface(
        modifier = modifier
            .shadow(if (highContrast) 0.dp else 4.dp, cardShape, ambientColor = borderColor, spotColor = borderColor)
            .clip(cardShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = cardShape,
        color = bgColor,
        border = BorderStroke(if (highContrast) 2.dp else 2.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 126.dp)
                .padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            DecorativeBadge(
                symbol = iconSymbol,
                backgroundColor = badgeBg,
                borderColor = borderColor,
                size = 44.dp,
                fontSizeSp = 20,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = titleColor,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (highContrast) Color.Black else QgPalette.SlateMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LegalPageRow(
    iconSymbol: String,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val highContrast = LocalReadingPreferences.current.highContrast
    val rowShape = RoundedCornerShape(18.dp)
    val borderColor = if (highContrast) Color.Black else QgPalette.VioletBorder
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = rowShape,
        color = Color.White,
        border = BorderStroke(1.5.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DecorativeBadge(
                symbol = iconSymbol,
                backgroundColor = if (highContrast) Color(0xFFECECEC) else QgPalette.VioletSoft,
                borderColor = borderColor,
                size = 40.dp,
                fontSizeSp = 18,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (highContrast) Color.Black else Color(0xFF4C1D95),
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (highContrast) Color.Black else QgPalette.SlateMuted,
                )
            }
        }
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
private fun SettingsChoice(
    titleResource: Int,
    descriptionResource: Int,
    iconSymbol: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val highContrast = LocalReadingPreferences.current.highContrast
    val shape = RoundedCornerShape(22.dp)
    val borderColor = if (highContrast) Color.Black else QgPalette.EmeraldBorder
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(if (highContrast) 0.dp else 3.dp, shape, ambientColor = borderColor, spotColor = borderColor)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = shape,
        color = if (highContrast) Color.White else QgPalette.CardWhite,
        border = BorderStroke(if (highContrast) 2.dp else 1.8.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 74.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DecorativeBadge(
                symbol = iconSymbol,
                backgroundColor = if (highContrast) Color(0xFFECECEC) else QgPalette.EmeraldSoft,
                borderColor = borderColor,
                size = 44.dp,
                fontSizeSp = 20,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(titleResource),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (highContrast) Color.Black else QgPalette.EmeraldDeep,
                )
                Text(
                    text = stringResource(descriptionResource),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (highContrast) Color.Black else QgPalette.SlateMuted,
                )
            }
        }
    }
}

@Composable
private fun InformationHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.ExtraBold,
        color = QgPalette.EmeraldDeep,
        modifier = Modifier.semantics { heading() },
    )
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
    Button(
        onClick = onBack,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = QgPalette.EmeraldPrimary,
            contentColor = Color.White,
        ),
    ) {
        Text(stringResource(R.string.app_settings_back), fontWeight = FontWeight.ExtraBold)
    }
}
