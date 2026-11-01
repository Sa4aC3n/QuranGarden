package com.qurangarden.app.feature

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qurangarden.app.R
import com.qurangarden.app.ui.AdventureBridgeTrack
import com.qurangarden.app.ui.DecorativeBadge
import com.qurangarden.app.ui.GardenCard
import com.qurangarden.app.ui.GardenCardTone
import com.qurangarden.app.ui.JourneyStepCard
import com.qurangarden.app.ui.LocalQuranTypography
import com.qurangarden.app.ui.ProgressRing
import com.qurangarden.app.ui.QgPalette
import com.qurangarden.app.ui.VerifiedSourceBadge
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.downloads.AudioDownloadError
import com.qurangarden.core.downloads.AudioDownloadStatus
import com.qurangarden.core.downloads.AudioPackPlan
import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.journey.HabitAnchorType
import com.qurangarden.core.journey.JourneyItemStatus
import com.qurangarden.core.journey.JourneyStepKind
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.journey.JourneyUnavailableReason
import com.qurangarden.core.model.AyahKey
import com.qurangarden.app.quran.PassiveListeningState
import com.qurangarden.core.reminders.HabitReminderSchedule
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Source records are supplied verbatim by the provider; this screen never creates religious copy. */
enum class MeaningPanelAvailability { LOADING, AVAILABLE, UNAVAILABLE }
data class MeaningPanelModel(
    val availability: MeaningPanelAvailability = MeaningPanelAvailability.LOADING,
    val key: AyahKey? = null,
    val text: String? = null,
    val footnotes: String? = null,
    val language: String = "ar",
    val title: String? = null,
    val publisher: String? = null,
    val version: String? = null,
    val sourceUrl: String? = null,
    val rightsUrl: String? = null,
    val busy: Boolean = false,
)

data class JourneyChoicePanelModel(val type: JourneyType, val date: LocalDate,
    val completedCount: Int, val totalCount: Int, val complete: Boolean)
data class JourneyStepPanelModel(val index: Int, val kind: JourneyStepKind,
    val status: JourneyItemStatus, val targets: List<AyahKey>,
    val unavailableReason: JourneyUnavailableReason? = null, val canOpen: Boolean = false,
    val sourceReading: Boolean = false)
data class JourneyPanelModel(val type: JourneyType, val date: LocalDate,
    val reviewOnly: Boolean, val complete: Boolean, val steps: List<JourneyStepPanelModel>)
data class JourneysPanelModel(val choices: List<JourneyChoicePanelModel> = emptyList(),
    val selected: JourneyPanelModel? = null, val busy: Boolean = false,
    val companionAvailable: Boolean = false)

data class HabitAnchorPanelModel(val id: String, val type: HabitAnchorType,
    val journeyType: JourneyType, val labelAr: String, val labelEn: String, val enabled: Boolean,
    val clockTime: String? = null, val reminderEnabled: Boolean = false, val notificationsAllowed: Boolean = false)
data class HabitAnchorsPanelModel(val anchors: List<HabitAnchorPanelModel> = emptyList(),
    val parentAuthorized: Boolean = false, val busy: Boolean = false, val language: String = "ar",
    val reminderNotice: HabitReminderNotice? = null, val permissionPending: Boolean = false)

data class CompanionPanelModel(val mode: CompanionMode, val targets: List<AyahKey>,
    val selectedIndex: Int, val sourceText: String? = null, val canPlay: Boolean = false,
    val playing: Boolean = false, val buffering: Boolean = false, val repeatCount: Int = 1,
    val busy: Boolean = false, val audioError: Boolean = false,
    val childId: String? = null, val securityEpoch: Int = 0,
    val passiveListening: PassiveListeningState? = null)

data class AudioSurahPanelModel(val number: Int, val name: String, val estimateBytes: Long)
data class AudioDownloadItemPanelModel(val id: String, val surah: Int, val surahName: String,
    val status: AudioDownloadStatus, val downloadedBytes: Long, val totalBytes: Long?,
    val wifiOnly: Boolean, val error: AudioDownloadError? = null,
    val reader: AudioReader? = null, val reciterName: String? = null, val estimateBytes: Long? = null)
data class AudioDownloadsPanelModel(val choices: List<AudioSurahPanelModel> = emptyList(),
    val downloads: List<AudioDownloadItemPanelModel> = emptyList(), val reciterName: String? = null,
    val sourceAvailable: Boolean = false, val parentAuthorized: Boolean = false, val busy: Boolean = false,
    val packs: List<AudioPackPlan> = emptyList(), val requestError: AudioDownloadError? = null,
    val reader: AudioReader = AudioReader.DEFAULT, val consentScope: AudioDownloadConsentScope? = null)
interface AudioDownloadPanelActions {
    fun requestParentAccess()
    fun requestDownload(surah: Int, wifiOnly: Boolean)
    fun requestDownloadPack(surahs: Set<Int>, wifiOnly: Boolean)
    fun requestScopedDownload(scope: AudioDownloadConsentScope, surah: Int, wifiOnly: Boolean) =
        requestDownload(surah, wifiOnly)
    fun requestScopedDownloadPack(scope: AudioDownloadConsentScope, surahs: Set<Int>, wifiOnly: Boolean) =
        requestDownloadPack(surahs, wifiOnly)
    fun pauseDownload(id: String)
    fun resumeDownload(id: String)
    fun retryDownload(id: String)
    fun deleteDownload(id: String)
    fun setWifiOnly(id: String, wifiOnly: Boolean)
}

enum class SyncPanelStatus { OFF, SETUP_REQUIRED, READY, SYNCING, ERROR, CONFLICT }
enum class BackupPanelError { INVALID_PASSPHRASE, INVALID_FILE, WRONG_FAMILY, COLLISION,
    NETWORK, AUTHORIZATION, STORAGE, SERVER, CONFLICT }
data class BackupPreviewPanelModel(val id: String, val familyId: String, val createdAt: Instant,
    val childCount: Int, val progressCount: Int, val sessionCount: Int, val foreignFamily: Boolean,
    val adoptsOriginalFamily: Boolean = false)
data class BackupSyncPanelModel(val parentAuthorized: Boolean = false, val busy: Boolean = false,
    val syncStatus: SyncPanelStatus = SyncPanelStatus.OFF, val endpoint: String? = null,
    val lastSyncedAt: Instant? = null, val preview: BackupPreviewPanelModel? = null,
    val error: BackupPanelError? = null, val accountEmail: String? = null,
    val configurationReady: Boolean = false)
interface BackupSyncPanelActions {
    fun requestParentAccess()
    /** Takes ownership of the array; clear it after the asynchronous operation finishes. */
    fun exportEncryptedBackup(passphrase: CharArray)
    /** Takes ownership until the document picker/decryption finishes, or is cancelled. */
    fun selectEncryptedBackup(passphrase: CharArray)
    fun confirmRestore(previewId: String, approvedForeignImport: Boolean)
    fun cancelRestore()
    /** Token ownership transfers to the parent-gated controller. Consent must be stored before network use. */
    fun configureCloud(endpoint: String, bearerToken: CharArray, consent: Boolean)
    /** Manual sync only; passphrase ownership transfers to the controller and must be cleared after use. */
    fun syncNow(passphrase: CharArray)
    fun disconnectCloud()
}

enum class SupabaseAuthPanelStatus {
    UNCONFIGURED, SIGNED_OUT, SIGNING_IN, SIGNED_IN, EMAIL_CONFIRMATION_REQUIRED, ERROR
}
enum class SupabaseAuthPanelError {
    INVALID_EMAIL, INVALID_PASSWORD, INVALID_CREDENTIALS, EMAIL_NOT_CONFIRMED,
    RATE_LIMITED, NETWORK, SERVER, FAMILY_MISMATCH, CONFIGURATION, AUTHORIZATION
}
data class SupabaseAuthPanelModel(
    val status: SupabaseAuthPanelStatus = SupabaseAuthPanelStatus.UNCONFIGURED,
    val configurationReady: Boolean = false,
    val accountEmail: String? = null,
    val parentAuthorized: Boolean = false,
    val busy: Boolean = false,
    val error: SupabaseAuthPanelError? = null,
    val localSettingsPresent: Boolean = false,
)
interface SupabaseAuthPanelActions {
    /** Password ownership transfers to the controller and must be cleared after use. */
    fun signUp(email: String, password: CharArray, consent: Boolean)
    fun signIn(email: String, password: CharArray, consent: Boolean)
    fun signOut()
    /** Removes this device's cloud credentials only, including a damaged local record. */
    fun clearLocalCloudSettings()
    /** Deletes the signed-in parent's cloud account after typed confirmation and renewed authorization. */
    fun deleteParentAccount(confirmationEmail: String)
}

/** An account is optional and belongs to a parent. No child identity is used to create it. */
@Composable
fun SupabaseAuthPanel(model: SupabaseAuthPanelModel, securityEpoch: Int,
    actions: SupabaseAuthPanelActions, onRequestParent: () -> Unit) {
    var signingIn by remember(securityEpoch) { mutableStateOf(false) }
    var signingUp by remember(securityEpoch) { mutableStateOf(false) }
    var signingOut by remember(securityEpoch) { mutableStateOf(false) }
    var clearingLocalSettings by remember(securityEpoch) { mutableStateOf(false) }
    var deletingAccount by remember(securityEpoch, model.accountEmail) { mutableStateOf(false) }
    ExtendedCard {
        ExtendedTitle(stringResource(R.string.x_auth_title))
        Text(stringResource(R.string.x_auth_body))
        if (!model.parentAuthorized) ExtendedAction(stringResource(R.string.x_manage_with_parent), !model.busy, onRequestParent)
        else if (!model.configurationReady) Text(stringResource(R.string.x_auth_unconfigured))
        else {
            model.error?.let { Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error) }
            if (model.status == SupabaseAuthPanelStatus.EMAIL_CONFIRMATION_REQUIRED) Text(stringResource(R.string.x_auth_confirm_email))
            if (model.status == SupabaseAuthPanelStatus.SIGNING_IN) {
                CircularProgressIndicator()
                Text(stringResource(R.string.x_auth_connecting))
            }
            if (model.status == SupabaseAuthPanelStatus.SIGNED_IN && model.accountEmail != null) {
                Text(stringResource(R.string.x_auth_signed_in, model.accountEmail))
                ExtendedAction(stringResource(R.string.x_auth_sign_out), !model.busy) { signingOut = true }
                TextButton({ deletingAccount = true }, Modifier.heightIn(min = 56.dp), enabled = !model.busy) {
                    Text(stringResource(R.string.x_auth_delete_account), color = MaterialTheme.colorScheme.error)
                }
            } else {
                Text(stringResource(R.string.x_auth_signed_out))
                Text(stringResource(R.string.x_auth_convert_guest_body))
                ExtendedAction(stringResource(R.string.x_auth_sign_in), !model.busy) { signingIn = true }
                ExtendedAction(stringResource(R.string.x_auth_convert_guest), !model.busy) { signingUp = true }
            }
        }
        if (model.parentAuthorized && model.localSettingsPresent && model.accountEmail == null) {
            Text(stringResource(R.string.x_auth_local_settings_unavailable))
            ExtendedAction(stringResource(R.string.x_auth_clear_local_settings), !model.busy) {
                clearingLocalSettings = true
            }
        }
    }
    if ((signingIn || signingUp) && model.parentAuthorized && model.configurationReady) {
        val creating = signingUp
        var email by remember(creating, securityEpoch) { mutableStateOf("") }
        var password by remember(creating, securityEpoch) { mutableStateOf("") }
        var confirmation by remember(creating, securityEpoch) { mutableStateOf("") }
        var consent by remember(creating, securityEpoch) { mutableStateOf(false) }
        var keepLocalFamily by remember(creating, securityEpoch) { mutableStateOf(false) }
        fun clearAndClose() {
            email = ""; password = ""; confirmation = ""; consent = false; keepLocalFamily = false
            signingIn = false; signingUp = false
        }
        AlertDialog(onDismissRequest = { clearAndClose() },
            title = { Text(stringResource(if (creating) R.string.x_auth_convert_guest else R.string.x_auth_sign_in)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.x_auth_parent_email_body))
                    OutlinedTextField(email, { if (it.length <= 254) email = it },
                        label = { Text(stringResource(R.string.x_auth_email)) }, modifier = Modifier.fillMaxWidth(),
                        singleLine = true, enabled = !model.busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                    SecretField(password, { if (it.length <= 1024) password = it }, R.string.x_auth_password, !model.busy)
                    if (creating) {
                        Text(stringResource(R.string.x_auth_password_create_body))
                        SecretField(confirmation, { if (it.length <= 1024) confirmation = it }, R.string.x_auth_password_confirm, !model.busy)
                    }
                    Text(stringResource(R.string.x_auth_consent_body))
                    LabelledCheckbox(consent, { consent = it }, stringResource(R.string.x_auth_consent), !model.busy)
                    Text(stringResource(R.string.x_auth_convert_guest_body))
                    LabelledCheckbox(keepLocalFamily, { keepLocalFamily = it },
                        stringResource(R.string.x_auth_convert_guest_consent), !model.busy)
                }
            },
            confirmButton = {
                TextButton({
                    val address = email.trim()
                    val credential = password.toCharArray()
                    clearAndClose()
                    if (creating) actions.signUp(address, credential, true) else actions.signIn(address, credential, true)
                }, Modifier.heightIn(min = 56.dp), enabled = !model.busy && email.isNotBlank() && consent && keepLocalFamily &&
                    (if (creating) password.length >= 12 && password == confirmation else password.isNotEmpty())) {
                    Text(stringResource(if (creating) R.string.x_auth_sign_up else R.string.x_auth_sign_in))
                }
            },
            dismissButton = { TextButton({ clearAndClose() }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.f_cancel)) } })
    }
    if (signingOut && model.parentAuthorized) AlertDialog(onDismissRequest = { signingOut = false },
        title = { Text(stringResource(R.string.x_auth_sign_out)) },
        text = { Text(stringResource(R.string.x_auth_sign_out_body)) },
        confirmButton = { TextButton({ actions.signOut(); signingOut = false }, Modifier.heightIn(min = 56.dp), enabled = !model.busy) {
            Text(stringResource(R.string.x_auth_sign_out))
        } }, dismissButton = { TextButton({ signingOut = false }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.f_cancel)) } })
    if (clearingLocalSettings && model.parentAuthorized && model.localSettingsPresent && model.accountEmail == null) {
        AlertDialog(onDismissRequest = { clearingLocalSettings = false },
            title = { Text(stringResource(R.string.x_auth_clear_local_settings)) },
            text = { Text(stringResource(R.string.x_auth_clear_local_settings_body)) },
            confirmButton = { TextButton({
                clearingLocalSettings = false
                actions.clearLocalCloudSettings()
            }, Modifier.heightIn(min = 56.dp), enabled = !model.busy) {
                Text(stringResource(R.string.x_auth_clear_local_settings))
            } },
            dismissButton = { TextButton({ clearingLocalSettings = false }, Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.f_cancel))
            } })
    }
    model.accountEmail?.takeIf { deletingAccount && model.parentAuthorized &&
        model.status == SupabaseAuthPanelStatus.SIGNED_IN }?.let { accountEmail ->
        var confirmationEmail by remember(securityEpoch, accountEmail) { mutableStateOf("") }
        var deletionConfirmed by remember(securityEpoch, accountEmail) { mutableStateOf(false) }
        fun clearAndClose() {
            confirmationEmail = ""
            deletionConfirmed = false
            deletingAccount = false
        }
        AlertDialog(onDismissRequest = { clearAndClose() },
            title = { Text(stringResource(R.string.x_auth_delete_account)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.x_auth_delete_account_body))
                    Text(stringResource(R.string.x_auth_delete_account_email_body, accountEmail))
                    OutlinedTextField(confirmationEmail, { if (it.length <= 254) confirmationEmail = it },
                        label = { Text(stringResource(R.string.x_auth_email)) }, modifier = Modifier.fillMaxWidth(),
                        singleLine = true, enabled = !model.busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                    LabelledCheckbox(deletionConfirmed, { deletionConfirmed = it },
                        stringResource(R.string.x_auth_delete_account_confirm), !model.busy)
                }
            },
            confirmButton = {
                TextButton({
                    val confirmedEmail = confirmationEmail.trim()
                    clearAndClose()
                    actions.deleteParentAccount(confirmedEmail)
                }, Modifier.heightIn(min = 56.dp), enabled = !model.busy && deletionConfirmed &&
                    confirmationEmail.trim().equals(accountEmail.trim(), ignoreCase = true),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.x_auth_delete_account_submit))
                }
            },
            dismissButton = { TextButton({ clearAndClose() }, Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.f_cancel))
            } })
    }
}

/** These panels have no root scroll container: put them in a LazyColumn item or a scrollable page. */
@Composable
fun MeaningsPanel(model: MeaningPanelModel, onReload: () -> Unit, onOpenSource: (String) -> Unit) {
    GardenCard(
        tone = GardenCardTone.SKY,
        iconSymbol = "🌉",
    ) {
        ExtendedTitle(stringResource(R.string.x_meaning_title))
        Text(
            text = stringResource(R.string.x_meaning_guidance),
            style = MaterialTheme.typography.bodyMedium,
            color = QgPalette.SlateMuted,
        )
        when (model.availability) {
            MeaningPanelAvailability.LOADING -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(color = QgPalette.SkyAccent)
                    Text(stringResource(R.string.x_meaning_loading), fontWeight = FontWeight.Bold)
                }
            }
            MeaningPanelAvailability.UNAVAILABLE -> {
                Text(stringResource(R.string.x_meaning_unavailable))
                ExtendedAction(stringResource(R.string.x_meaning_retry), !model.busy, onReload)
            }
            MeaningPanelAvailability.AVAILABLE -> {
                model.key?.let {
                    VerifiedSourceBadge(
                        label = stringResource(R.string.f_ayah_reference, it.surah, it.ayah),
                        isVerified = true,
                    )
                }
                model.text?.let {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color.White,
                        border = BorderStroke(2.dp, QgPalette.SkyBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(modifier = Modifier.padding(16.dp)) {
                            SourceExplanationText(it, model.language)
                        }
                    }
                }
                model.footnotes?.takeIf { it.isNotEmpty() }?.let {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = QgPalette.GoldCream,
                        border = BorderStroke(1.5.dp, QgPalette.GoldBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.x_meaning_footnotes),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = QgPalette.GoldDeep,
                            )
                            SourceExplanationText(it, model.language)
                        }
                    }
                }
                model.title?.let {
                    Text(
                        text = stringResource(R.string.x_meaning_source, it),
                        fontWeight = FontWeight.Bold,
                        color = QgPalette.EmeraldDeep,
                    )
                }
                model.publisher?.let { Text(stringResource(R.string.x_meaning_publisher, it)) }
                model.version?.let { Text(stringResource(R.string.x_meaning_version, it)) }
                model.sourceUrl?.let { url ->
                    ExtendedAction(stringResource(R.string.x_source_open), !model.busy) {
                        runCatching { onOpenSource(url) }
                    }
                }
                model.rightsUrl?.let { url ->
                    TextButton(
                        onClick = { runCatching { onOpenSource(url) } },
                        modifier = Modifier.heightIn(min = 56.dp),
                        enabled = !model.busy,
                    ) {
                        Text(stringResource(R.string.x_source_rights), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceExplanationText(text: String, language: String) {
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyLarge.copy(
            textDirection = if (language == "ar") TextDirection.Rtl else TextDirection.Ltr,
        ),
        textAlign = if (language == "ar") TextAlign.Right else TextAlign.Left,
    )
}

@Composable
fun JourneysPanel(
    model: JourneysPanelModel,
    onOpenJourney: (JourneyType) -> Unit,
    onRunStep: (JourneyType, Int) -> Unit,
    onOpenCompanion: (CompanionMode) -> Unit,
) {
    GardenCard(
        tone = GardenCardTone.GOLD,
        iconSymbol = "🧭",
    ) {
        ExtendedTitle(stringResource(R.string.x_journeys_title))
        Text(
            text = stringResource(R.string.x_journeys_body),
            style = MaterialTheme.typography.bodyMedium,
            color = QgPalette.SlateMuted,
        )
        model.choices.forEach { choice ->
            val isMorning = choice.type == JourneyType.MORNING
            val isSelected = model.selected?.type == choice.type
            val fraction = if (choice.totalCount > 0) {
                choice.completedCount.toFloat() / choice.totalCount
            } else {
                0f
            }
            OutlinedButton(
                onClick = { onOpenJourney(choice.type) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 84.dp),
                enabled = !model.busy,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(
                    width = if (isSelected) 3.dp else 2.dp,
                    color = if (isMorning) QgPalette.GoldSun else QgPalette.SkyAccent,
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (isMorning) QgPalette.GoldCream else QgPalette.SkySoft,
                    contentColor = QgPalette.EmeraldDeep,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DecorativeBadge(
                        symbol = if (isMorning) "☀️" else "🌙",
                        backgroundColor = if (isMorning) QgPalette.GoldSoft else QgPalette.SkyMid,
                        borderColor = if (isMorning) QgPalette.GoldSun else QgPalette.SkyAccent,
                        size = 48.dp,
                        fontSizeSp = 24,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(choice.type.title()),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = QgPalette.EmeraldDeep,
                        )
                        Text(
                            text = localDate(choice.date),
                            style = MaterialTheme.typography.bodySmall,
                            color = QgPalette.SlateMuted,
                        )
                        Text(
                            text = stringResource(
                                R.string.x_journey_progress,
                                choice.completedCount,
                                choice.totalCount,
                            ),
                            fontWeight = FontWeight.Bold,
                            color = QgPalette.GoldDeep,
                        )
                        if (choice.complete) {
                            Text(
                                text = stringResource(R.string.x_journey_complete),
                                fontWeight = FontWeight.ExtraBold,
                                color = QgPalette.EmeraldPrimary,
                            )
                        }
                    }
                    ProgressRing(
                        progress = fraction,
                        size = 52.dp,
                        strokeWidth = 5.dp,
                        centerSymbol = if (choice.complete) "🏆" else "⭐",
                    )
                }
            }
        }
        if (model.choices.isEmpty()) {
            Text(stringResource(R.string.x_journey_preparing))
        }
        model.selected?.let { selected ->
            HorizontalDivider(color = QgPalette.GoldBorder)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DecorativeBadge(
                    symbol = if (selected.type == JourneyType.MORNING) "☀️" else "🌙",
                    backgroundColor = QgPalette.GoldSoft,
                    borderColor = QgPalette.GoldSun,
                    size = 40.dp,
                    fontSizeSp = 20,
                )
                Column {
                    ExtendedTitle(stringResource(selected.type.title()))
                    Text(localDate(selected.date), color = QgPalette.SlateMuted)
                }
            }
            if (selected.reviewOnly) {
                Text(
                    text = stringResource(R.string.x_journey_review_care),
                    fontWeight = FontWeight.Bold,
                    color = QgPalette.EmeraldDark,
                )
            }

            // Visual Stepping-Stone Adventure Bridge Track!
            val completedSteps = selected.steps.count { it.status == JourneyItemStatus.COMPLETED }
            val activeStepIdx = selected.steps.indexOfFirst { it.status == JourneyItemStatus.PENDING }
                .let { if (it < 0) selected.steps.size else it }
            AdventureBridgeTrack(
                totalSteps = selected.steps.size,
                completedSteps = completedSteps,
                activeStepIndex = activeStepIdx,
            )

            selected.steps.forEach { step ->
                JourneyStepCard(
                    stepIndex = step.index,
                    isCompleted = step.status == JourneyItemStatus.COMPLETED,
                    stepIcon = step.kind.iconSymbol(),
                    titleText = stringResource(
                        R.string.x_journey_step,
                        step.index + 1,
                        stringResource(step.kind.title(step.sourceReading)),
                    ),
                ) {
                    step.targets.forEach {
                        Text(
                            text = stringResource(R.string.f_ayah_reference, it.surah, it.ayah),
                            fontWeight = FontWeight.Bold,
                            color = QgPalette.SkyAccent,
                        )
                    }
                    when (step.status) {
                        JourneyItemStatus.COMPLETED -> {
                            Text(
                                text = stringResource(R.string.x_journey_step_saved),
                                fontWeight = FontWeight.ExtraBold,
                                color = QgPalette.EmeraldPrimary,
                            )
                        }
                        JourneyItemStatus.UNAVAILABLE -> {
                            Text(
                                text = stringResource(
                                    if (step.unavailableReason == JourneyUnavailableReason.NO_TARGETS) {
                                        R.string.x_journey_no_targets
                                    } else {
                                        R.string.x_journey_source_missing
                                    },
                                ),
                                color = QgPalette.SlateMuted,
                            )
                        }
                        JourneyItemStatus.PENDING -> {
                            if (step.canOpen) {
                                ExtendedAction(
                                    label = stringResource(R.string.x_journey_open_step),
                                    enabled = !model.busy,
                                ) {
                                    onRunStep(selected.type, step.index)
                                }
                            } else {
                                Text(
                                    text = stringResource(R.string.x_journey_step_wait),
                                    color = QgPalette.SlateMuted,
                                )
                            }
                        }
                    }
                }
            }
            if (selected.complete) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = QgPalette.EmeraldMint,
                    border = BorderStroke(2.dp, QgPalette.EmeraldPrimary),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DecorativeBadge(symbol = "🏆", size = 40.dp, fontSizeSp = 20)
                        Text(
                            text = stringResource(R.string.x_journey_complete),
                            fontWeight = FontWeight.Black,
                            color = QgPalette.EmeraldDeep,
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = QgPalette.GoldBorder)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DecorativeBadge(
                symbol = "🎧",
                backgroundColor = QgPalette.VioletSoft,
                borderColor = QgPalette.VioletBorder,
                size = 38.dp,
                fontSizeSp = 18,
            )
            Text(
                text = stringResource(R.string.x_companion_body),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
        if (model.companionAvailable) {
            ExtendedAction(stringResource(R.string.x_companion_day), !model.busy) {
                onOpenCompanion(CompanionMode.DAY_COMPANION)
            }
            ExtendedAction(stringResource(R.string.x_companion_bedtime), !model.busy) {
                onOpenCompanion(CompanionMode.BEDTIME)
            }
        } else {
            Text(stringResource(R.string.x_companion_no_targets), color = QgPalette.SlateMuted)
        }
    }
}

@Composable
fun HabitAnchorsPanel(model: HabitAnchorsPanelModel, securityEpoch: Int,
    onRequestParent: () -> Unit, onSaveAnchor: (HabitAnchorType, JourneyType, String, String, String) -> Unit,
    onSetEnabled: (String, Boolean) -> Unit, onDeleteAnchor: (String) -> Unit,
    onSetClock: (String, String) -> Unit, onSetReminderEnabled: (String, Boolean) -> Unit) {
    var editing by remember(securityEpoch) { mutableStateOf(false) }
    var editingClockId by remember(securityEpoch) { mutableStateOf<String?>(null) }
    ExtendedCard {
        ExtendedTitle(stringResource(R.string.x_habits_title))
        Text(stringResource(R.string.x_habits_body))
        Text(stringResource(R.string.habit_reminder_device_only))
        model.reminderNotice?.let { Text(stringResource(it.habitMessage())) }
        if (model.anchors.isEmpty()) Text(stringResource(R.string.x_habits_empty))
        model.anchors.forEach { anchor ->
            val label = if (anchor.type == HabitAnchorType.CUSTOM) {
                if (model.language == "ar") anchor.labelAr else anchor.labelEn
            } else stringResource(anchor.type.title())
            Text(stringResource(R.string.x_habit_summary, label, stringResource(anchor.journeyType.title())),
                style = MaterialTheme.typography.titleMedium)
            Text(stringResource(if (anchor.enabled) R.string.x_habit_enabled else R.string.x_habit_disabled))
            anchor.clockTime?.let { Text(stringResource(R.string.habit_clock_summary, it)) }
            if (model.parentAuthorized) {
                ExtendedAction(stringResource(if (anchor.enabled) R.string.x_habit_pause else R.string.x_habit_enable), !model.busy) {
                    onSetEnabled(anchor.id, !anchor.enabled)
                }
                TextButton({ onDeleteAnchor(anchor.id) }, Modifier.heightIn(min = 56.dp), enabled = !model.busy) {
                    Text(stringResource(R.string.x_habit_delete))
                }
                TextButton({ editingClockId = anchor.id }, Modifier.heightIn(min = 56.dp),
                    enabled = !model.busy && !model.permissionPending) {
                    Text(stringResource(R.string.habit_clock_change))
                }
                Text(stringResource(if (anchor.reminderEnabled) R.string.habit_reminder_active else R.string.habit_reminder_inactive))
                if (anchor.reminderEnabled && !anchor.notificationsAllowed) {
                    Text(stringResource(R.string.habit_reminder_permission_needed))
                    ExtendedAction(stringResource(R.string.habit_reminder_allow),
                        !model.busy && !model.permissionPending && anchor.enabled && anchor.clockTime != null) {
                        onSetReminderEnabled(anchor.id, true)
                    }
                }
                ExtendedAction(stringResource(if (anchor.reminderEnabled) R.string.habit_reminder_disable else R.string.habit_reminder_enable),
                    !model.busy && !model.permissionPending &&
                        (anchor.reminderEnabled || (anchor.enabled && anchor.clockTime != null))) {
                    onSetReminderEnabled(anchor.id, !anchor.reminderEnabled)
                }
            }
        }
        if (model.parentAuthorized) ExtendedAction(stringResource(R.string.x_habit_add), !model.busy) { editing = true }
        else ExtendedAction(stringResource(R.string.x_manage_with_parent), !model.busy, onRequestParent)
    }
    if (editing && model.parentAuthorized) {
        var type by remember(securityEpoch) { mutableStateOf(HabitAnchorType.AFTER_BREAKFAST) }
        var journey by remember(securityEpoch) { mutableStateOf(JourneyType.MORNING) }
        var customAr by remember(securityEpoch) { mutableStateOf("") }
        var customEn by remember(securityEpoch) { mutableStateOf("") }
        var clockText by remember(securityEpoch) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text(stringResource(R.string.x_habit_add)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HabitAnchorType.entries.forEach { option ->
                        FilterChip(type == option, { type = option }, label = { Text(stringResource(option.title())) },
                            enabled = !model.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp))
                    }
                    if (type == HabitAnchorType.CUSTOM) {
                        OutlinedTextField(customAr, { if (it.length <= 80) customAr = it },
                            label = { Text(stringResource(R.string.x_habit_custom_ar)) }, modifier = Modifier.fillMaxWidth(), enabled = !model.busy)
                        OutlinedTextField(customEn, { if (it.length <= 80) customEn = it },
                            label = { Text(stringResource(R.string.x_habit_custom_en)) }, modifier = Modifier.fillMaxWidth(), enabled = !model.busy)
                    }
                    JourneyType.entries.forEach { option ->
                        FilterChip(journey == option, { journey = option }, label = { Text(stringResource(option.title())) },
                            enabled = !model.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp))
                    }
                    HabitClockField(clockText, { clockText = it }, !model.busy)
                }
            },
            confirmButton = {
                TextButton({ onSaveAnchor(type, journey, customAr, customEn, clockText); editing = false },
                    enabled = !model.busy && isValidHabitClock(clockText) &&
                        (type != HabitAnchorType.CUSTOM || (customAr.isNotBlank() && customEn.isNotBlank())),
                    modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.x_save)) }
            },
            dismissButton = { TextButton({ editing = false }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.f_cancel)) } })
    }
    editingClockId?.let { id ->
        val anchor = model.anchors.firstOrNull { it.id == id }
        if (model.parentAuthorized && anchor != null) {
            var clockText by remember(securityEpoch, id) { mutableStateOf(anchor.clockTime.orEmpty()) }
            AlertDialog(onDismissRequest = { editingClockId = null },
                title = { Text(stringResource(R.string.habit_clock_change)) },
                text = { HabitClockField(clockText, { clockText = it }, !model.busy) },
                confirmButton = {
                    TextButton({ onSetClock(id, clockText); editingClockId = null },
                        enabled = !model.busy && !model.permissionPending && isValidHabitClock(clockText),
                        modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.x_save)) }
                },
                dismissButton = { TextButton({ editingClockId = null }, Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.f_cancel))
                } })
        }
    }
}

private fun isValidHabitClock(value: String) = runCatching { HabitReminderSchedule.parseOptionalClock(value) }.isSuccess

@Composable
private fun HabitClockField(value: String, onChange: (String) -> Unit, enabled: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value, { input ->
            if (input.length <= 5 && input.all { it.isDigit() || it == ':' }) onChange(input)
        }, label = { Text(stringResource(R.string.habit_clock_time)) },
            placeholder = { Text("HH:mm") },
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
            isError = !isValidHabitClock(value), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))
        Text(stringResource(if (isValidHabitClock(value)) R.string.habit_clock_optional else R.string.habit_clock_invalid))
    }
}

private fun HabitReminderNotice.habitMessage() = when (this) {
    HabitReminderNotice.ENABLED -> R.string.habit_reminder_enabled
    HabitReminderNotice.DISABLED -> R.string.habit_reminder_disabled
    HabitReminderNotice.PERMISSION_REQUIRED -> R.string.habit_reminder_permission_needed
    HabitReminderNotice.SYSTEM_SETTINGS_REQUIRED -> R.string.habit_reminder_system_settings
    HabitReminderNotice.CLOCK_REQUIRED -> R.string.habit_reminder_clock_needed
    HabitReminderNotice.INVALID_CLOCK -> R.string.habit_clock_invalid
    HabitReminderNotice.AUTHORIZATION_REQUIRED -> R.string.habit_reminder_parent_needed
    HabitReminderNotice.UNAVAILABLE -> R.string.habit_reminder_unavailable
}

@Composable
fun CompanionPanel(model: CompanionPanelModel, onPlay: () -> Unit, onPause: () -> Unit,
    onSelectAyah: (Int) -> Unit, onSetRepeatCount: (Int) -> Unit, onClose: () -> Unit,
    onStartPassive: (String, Int, Int) -> Unit = { _, _, _ -> },
    onPausePassive: (String, Int) -> Unit = { _, _ -> },
    onResumePassive: (String, Int) -> Unit = { _, _ -> },
    onStopPassive: (String, Int) -> Unit = { _, _ -> }) {
    ExtendedCard {
        ExtendedTitle(stringResource(if (model.mode == CompanionMode.BEDTIME) R.string.x_companion_bedtime else R.string.x_companion_day))
        Text(stringResource(R.string.x_companion_body))
        model.targets.getOrNull(model.selectedIndex)?.let { Text(stringResource(R.string.f_ayah_reference, it.surah, it.ayah)) }
        // Scripture remains verbatim and RTL even when the surrounding interface is English.
        if (model.mode != CompanionMode.BEDTIME) model.sourceText?.let {
            Text(it, style = LocalQuranTypography.current,
                textAlign = TextAlign.Right, modifier = Modifier.fillMaxWidth())
        }
        Text(stringResource(R.string.x_companion_repeats, model.repeatCount))
        ExtendedAction(stringResource(R.string.x_repeat_less), !model.busy && model.repeatCount > 1) {
            onSetRepeatCount(model.repeatCount - 1)
        }
        ExtendedAction(stringResource(R.string.x_repeat_more), !model.busy && model.repeatCount < 10) {
            onSetRepeatCount(model.repeatCount + 1)
        }
        if (model.buffering) Text(stringResource(R.string.f_audio_buffering))
        if (model.audioError) Text(stringResource(R.string.f_audio_error), color = MaterialTheme.colorScheme.error)
        if (model.canPlay) ExtendedAction(stringResource(if (model.playing || model.buffering) R.string.x_companion_pause else R.string.x_companion_play), !model.busy) {
            if (model.playing || model.buffering) onPause() else onPlay()
        } else Text(stringResource(R.string.f_audio_unavailable))
        ExtendedAction(stringResource(R.string.x_companion_previous), !model.busy && model.selectedIndex > 0) {
            onSelectAyah(model.selectedIndex - 1)
        }
        ExtendedAction(stringResource(R.string.x_companion_next), !model.busy && model.selectedIndex < model.targets.lastIndex) {
            onSelectAyah(model.selectedIndex + 1)
        }
        PassiveListeningPanel(model, onStartPassive, onPausePassive, onResumePassive, onStopPassive)
        ExtendedAction(stringResource(R.string.x_companion_close), !model.busy, onClose)
    }
}

@Composable
fun AudioDownloadsPanel(model: AudioDownloadsPanelModel, securityEpoch: Int, actions: AudioDownloadPanelActions) {
    var choosing by remember(securityEpoch, model.reader, model.consentScope) { mutableStateOf(false) }
    var pending by remember(securityEpoch, model.reader, model.consentScope) { mutableStateOf<AudioSurahPanelModel?>(null) }
    var pendingPolicyId by remember(securityEpoch, model.reader, model.consentScope) { mutableStateOf<String?>(null) }
    var deleting by remember(securityEpoch, model.reader, model.consentScope) { mutableStateOf<AudioDownloadItemPanelModel?>(null) }
    val availableChoices = model.choices.filter { choice -> model.downloads.none { it.surah == choice.number && it.reader == model.reader } }
    ExtendedCard {
        ExtendedTitle(stringResource(R.string.x_downloads_title))
        Text(stringResource(R.string.x_downloads_body))
        model.reciterName?.let { Text(stringResource(R.string.f_audio_reciter, it)) }
        if (!model.sourceAvailable) Text(stringResource(R.string.x_download_source_missing))
        model.requestError?.let { Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error) }
        if (model.downloads.isEmpty()) Text(stringResource(R.string.x_download_empty))
        model.downloads.forEach { item ->
            HorizontalDivider()
            Text(item.surahName, style = MaterialTheme.typography.titleMedium)
            item.reciterName?.let { Text(stringResource(R.string.f_audio_reciter, it)) }
            Text(stringResource(item.status.title()))
            if (item.totalBytes != null && item.totalBytes > 0) {
                Text(stringResource(R.string.x_download_bytes, fileSize(item.downloadedBytes), fileSize(item.totalBytes)))
                LinearProgressIndicator(progress = { (item.downloadedBytes.toFloat() / item.totalBytes).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth())
            } else if (item.downloadedBytes > 0) Text(stringResource(R.string.x_download_bytes_unknown, fileSize(item.downloadedBytes)))
            item.error?.let { Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error) }
            Text(stringResource(if (item.wifiOnly) R.string.x_download_wifi else R.string.x_download_mobile))
            if (model.parentAuthorized) {
                when (item.status) {
                    AudioDownloadStatus.QUEUED, AudioDownloadStatus.DOWNLOADING ->
                        ExtendedAction(stringResource(R.string.x_download_pause), !model.busy) { actions.pauseDownload(item.id) }
                    AudioDownloadStatus.PAUSED -> ExtendedAction(stringResource(R.string.x_download_resume), !model.busy) { actions.resumeDownload(item.id) }
                    AudioDownloadStatus.FAILED -> ExtendedAction(stringResource(R.string.x_download_retry), !model.busy) { actions.retryDownload(item.id) }
                    AudioDownloadStatus.COMPLETE, AudioDownloadStatus.VERIFYING, AudioDownloadStatus.DELETING -> Unit
                }
                if (item.status != AudioDownloadStatus.COMPLETE && item.status != AudioDownloadStatus.DELETING) {
                    ExtendedAction(stringResource(if (item.wifiOnly) R.string.x_download_allow_mobile else R.string.x_download_use_wifi), !model.busy) {
                        if (item.wifiOnly) {
                            pendingPolicyId = item.id
                            pending = AudioSurahPanelModel(item.surah, item.surahName,
                                item.estimateBytes ?: model.choices.firstOrNull { it.number == item.surah }?.estimateBytes ?: 0L)
                        }
                        else actions.setWifiOnly(item.id, true)
                    }
                }
                if (item.status != AudioDownloadStatus.DELETING) TextButton({ deleting = item },
                    Modifier.heightIn(min = 56.dp), enabled = !model.busy) { Text(stringResource(R.string.x_download_delete)) }
            }
        }
        if (model.parentAuthorized) {
            if (model.sourceAvailable && availableChoices.isNotEmpty()) ExtendedAction(stringResource(R.string.x_download_choose), !model.busy) { choosing = true }
        } else ExtendedAction(stringResource(R.string.x_manage_with_parent), !model.busy, actions::requestParentAccess)
        AudioPackPicker(model, securityEpoch, actions)
    }
    if (choosing && model.parentAuthorized) AlertDialog(onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.x_download_choose)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(availableChoices, key = { it.number }) { choice ->
                    OutlinedButton({ pendingPolicyId = null; pending = choice; choosing = false }, Modifier.fillMaxWidth().heightIn(min = 64.dp), enabled = !model.busy) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(choice.name)
                            Text(stringResource(R.string.x_download_estimate, fileSize(choice.estimateBytes)))
                        }
                    }
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton({ choosing = false }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.f_cancel)) } })
    pending?.takeIf { model.parentAuthorized }?.let { choice ->
        var wifiOnly by remember(choice.number, securityEpoch, model.reader, model.consentScope) { mutableStateOf(true) }
        var consent by remember(choice.number, securityEpoch, model.reader, model.consentScope) { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { pending = null; pendingPolicyId = null }, title = { Text(stringResource(
            if (pendingPolicyId == null) R.string.x_download_confirm_title else R.string.x_download_network_title, choice.name)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val sourceName = pendingPolicyId?.let { id -> model.downloads.firstOrNull { it.id == id }?.reciterName }
                        ?: model.reciterName
                    sourceName?.let { Text(stringResource(R.string.f_audio_reciter, it)) }
                    Text(stringResource(R.string.x_download_confirm_body))
                    Text(stringResource(R.string.x_download_estimate, fileSize(choice.estimateBytes)))
                    LabelledCheckbox(wifiOnly, { wifiOnly = it }, stringResource(R.string.x_download_wifi_only), !model.busy)
                    if (!wifiOnly) Text(stringResource(R.string.x_download_mobile_warning))
                    LabelledCheckbox(consent, { consent = it }, stringResource(R.string.x_download_consent), !model.busy)
                }
            }, confirmButton = {
                TextButton({
                    val policyId = pendingPolicyId
                    if (policyId == null) {
                        val consentScope = model.consentScope
                        if (consentScope != null) actions.requestScopedDownload(consentScope, choice.number, wifiOnly)
                        else actions.requestDownload(choice.number, wifiOnly)
                    } else actions.setWifiOnly(policyId, wifiOnly)
                    pending = null
                    pendingPolicyId = null
                }, enabled = !model.busy && consent, modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(
                    if (pendingPolicyId == null) R.string.x_download_approve else R.string.x_download_network_approve)) }
            }, dismissButton = { TextButton({ pending = null; pendingPolicyId = null }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.f_cancel)) } })
    }
    deleting?.takeIf { model.parentAuthorized }?.let { item ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.x_download_delete_title, item.surahName)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item.reciterName?.let { Text(stringResource(R.string.f_audio_reciter, it)) }
                Text(stringResource(R.string.x_download_delete_body))
            } },
            confirmButton = { TextButton({ actions.deleteDownload(item.id); deleting = null }, Modifier.heightIn(min = 56.dp), enabled = !model.busy) {
                Text(stringResource(R.string.x_download_delete))
            } }, dismissButton = { TextButton({ deleting = null }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.f_cancel)) } })
    }
}

private enum class BackupSecretPurpose { EXPORT, IMPORT, SYNC }

@Composable
fun FamilyBackupSyncPanel(model: BackupSyncPanelModel, securityEpoch: Int, actions: BackupSyncPanelActions) {
    var secretPurpose by remember(securityEpoch, model.accountEmail) { mutableStateOf<BackupSecretPurpose?>(null) }
    ExtendedCard {
        ExtendedTitle(stringResource(R.string.x_backup_title))
        Text(stringResource(R.string.x_backup_body))
        if (!model.parentAuthorized) ExtendedAction(stringResource(R.string.x_manage_with_parent), !model.busy, actions::requestParentAccess)
        else {
            model.error?.let { Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error) }
            ExtendedAction(stringResource(R.string.x_backup_export), !model.busy) { secretPurpose = BackupSecretPurpose.EXPORT }
            ExtendedAction(stringResource(R.string.x_backup_import), !model.busy) { secretPurpose = BackupSecretPurpose.IMPORT }
            HorizontalDivider()
            ExtendedTitle(stringResource(R.string.x_sync_title))
            Text(stringResource(R.string.x_sync_body))
            Text(stringResource(model.syncStatus.title()))
            model.accountEmail?.let { Text(stringResource(R.string.x_auth_signed_in, it)) }
            model.lastSyncedAt?.let { Text(stringResource(R.string.x_sync_last, dateTime(it))) }
            if (!model.configurationReady) {
                Text(stringResource(R.string.x_auth_unconfigured))
            } else if (model.accountEmail == null) {
                Text(stringResource(R.string.x_sync_account_required))
            } else {
                if (model.lastSyncedAt == null) Text(stringResource(R.string.x_sync_first_use_body))
                ExtendedAction(stringResource(R.string.x_sync_now), !model.busy && model.syncStatus != SyncPanelStatus.SYNCING) {
                    secretPurpose = BackupSecretPurpose.SYNC
                }
            }
        }
    }
    secretPurpose?.takeIf { model.parentAuthorized }?.let { purpose ->
        var passphrase by remember(purpose, securityEpoch) { mutableStateOf("") }
        var confirmation by remember(purpose, securityEpoch) { mutableStateOf("") }
        var familyConfirmed by remember(purpose, securityEpoch, model.accountEmail) { mutableStateOf(false) }
        fun clearAndClose() { passphrase = ""; confirmation = ""; familyConfirmed = false; secretPurpose = null }
        AlertDialog(onDismissRequest = { clearAndClose() }, title = { Text(stringResource(purpose.title())) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(if (purpose == BackupSecretPurpose.EXPORT) R.string.x_passphrase_create_body else R.string.x_passphrase_unlock_body))
                    if (purpose == BackupSecretPurpose.SYNC) {
                        model.accountEmail?.let { Text(stringResource(R.string.x_auth_signed_in, it)) }
                        Text(stringResource(R.string.x_sync_confirm_family_body))
                        LabelledCheckbox(familyConfirmed, { familyConfirmed = it },
                            stringResource(R.string.x_sync_confirm_family_consent), !model.busy)
                    }
                    SecretField(passphrase, { passphrase = it }, R.string.x_passphrase, !model.busy)
                    if (purpose == BackupSecretPurpose.EXPORT) SecretField(confirmation, { confirmation = it }, R.string.x_passphrase_confirm, !model.busy)
                }
            }, confirmButton = {
                TextButton({
                    val secret = passphrase.toCharArray()
                    clearAndClose()
                    when (purpose) {
                        BackupSecretPurpose.EXPORT -> actions.exportEncryptedBackup(secret)
                        BackupSecretPurpose.IMPORT -> actions.selectEncryptedBackup(secret)
                        BackupSecretPurpose.SYNC -> actions.syncNow(secret)
                    }
                }, enabled = !model.busy && passphrase.length >= 12 && (purpose != BackupSecretPurpose.EXPORT || passphrase == confirmation) &&
                    (purpose != BackupSecretPurpose.SYNC || familyConfirmed),
                    modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(purpose.action())) }
            }, dismissButton = { TextButton({ clearAndClose() }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.f_cancel)) } })
    }
    model.preview?.takeIf { model.parentAuthorized }?.let { preview ->
        var confirmed by remember(preview.id, securityEpoch) { mutableStateOf(false) }
        AlertDialog(onDismissRequest = actions::cancelRestore, title = { Text(stringResource(R.string.x_restore_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.x_restore_created, dateTime(preview.createdAt)))
                    Text(stringResource(R.string.x_restore_counts, preview.childCount, preview.progressCount, preview.sessionCount))
                    Text(stringResource(R.string.x_restore_family, preview.familyId))
                    Text(stringResource(when {
                        preview.adoptsOriginalFamily -> R.string.x_restore_join_family_body
                        preview.foreignFamily -> R.string.x_restore_foreign_body
                        else -> R.string.x_restore_body
                    }))
                    LabelledCheckbox(confirmed, { confirmed = it }, stringResource(
                        when {
                            preview.adoptsOriginalFamily -> R.string.x_restore_join_family_consent
                            preview.foreignFamily -> R.string.x_restore_foreign_consent
                            else -> R.string.x_restore_consent
                        }), !model.busy)
                }
            }, confirmButton = {
                TextButton({ actions.confirmRestore(preview.id, preview.foreignFamily) },
                    Modifier.heightIn(min = 56.dp), enabled = !model.busy && confirmed) { Text(stringResource(R.string.x_restore_confirm)) }
            }, dismissButton = { TextButton(actions::cancelRestore, Modifier.heightIn(min = 56.dp), enabled = !model.busy) {
                Text(stringResource(R.string.f_cancel))
            } })
    }
}

@Composable
private fun ExtendedCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun ExtendedTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        modifier = Modifier.semantics { heading() })
}

@Composable
private fun ExtendedAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) {
        Text(label, textAlign = TextAlign.Center)
    }
}

@Composable
private fun LabelledCheckbox(checked: Boolean, onChange: (Boolean) -> Unit, label: String, enabled: Boolean) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(
        value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        // The row owns the label, checked state and single action; the drawn box is decorative.
        Checkbox(checked, onCheckedChange = null, modifier = Modifier.size(56.dp).clearAndSetSemantics { },
            enabled = enabled)
        Text(label, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SecretField(value: String, onChange: (String) -> Unit, label: Int, enabled: Boolean) {
    OutlinedTextField(value, onChange, label = { Text(stringResource(label)) }, modifier = Modifier.fillMaxWidth(),
        singleLine = true, enabled = enabled, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
}

@Composable
private fun fileSize(bytes: Long): String = Formatter.formatFileSize(LocalContext.current, bytes)
@Composable
private fun localDate(date: LocalDate): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    .withLocale(LocalConfiguration.current.locales[0]).format(date)
@Composable
private fun dateTime(instant: Instant): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    .withLocale(LocalConfiguration.current.locales[0]).withZone(ZoneId.systemDefault()).format(instant)

private fun JourneyStepKind.iconSymbol() = when (this) {
    JourneyStepKind.WHY_CARD -> "💡"
    JourneyStepKind.OLD_REVIEW -> "🔄"
    JourneyStepKind.LISTEN -> "🎧"
    JourneyStepKind.NEW_MEMORIZATION -> "🌱"
    JourneyStepKind.REVIEW_CARE -> "🌿"
    JourneyStepKind.REPEAT -> "🔁"
    JourneyStepKind.RECALL -> "🎯"
    JourneyStepKind.LINK -> "🔗"
    JourneyStepKind.VERIFY -> "✅"
    JourneyStepKind.CELEBRATE -> "🎉"
    JourneyStepKind.SMART_REVIEW -> "🧠"
    JourneyStepKind.MEANING -> "📖"
    JourneyStepKind.CONNECTED_RECITATION -> "🌟"
    JourneyStepKind.CLOSING_CARD -> "🌙"
}

private fun JourneyType.title() = when (this) {
    JourneyType.MORNING -> R.string.x_journey_morning
    JourneyType.EVENING -> R.string.x_journey_evening
}
private fun JourneyStepKind.title(sourceReading: Boolean = false) = when (this) {
    JourneyStepKind.WHY_CARD -> if (sourceReading) R.string.annual_source_use_daily else R.string.x_step_why
    JourneyStepKind.OLD_REVIEW -> R.string.x_step_old_review
    JourneyStepKind.LISTEN -> R.string.x_step_listen
    JourneyStepKind.NEW_MEMORIZATION -> R.string.x_step_new
    JourneyStepKind.REVIEW_CARE -> R.string.x_step_review_care
    JourneyStepKind.REPEAT -> R.string.x_step_repeat
    JourneyStepKind.RECALL -> R.string.x_step_recall
    JourneyStepKind.LINK -> R.string.x_step_link
    JourneyStepKind.VERIFY -> R.string.x_step_verify
    JourneyStepKind.CELEBRATE -> R.string.x_step_celebrate
    JourneyStepKind.SMART_REVIEW -> R.string.x_step_smart_review
    JourneyStepKind.MEANING -> R.string.x_step_meaning
    JourneyStepKind.CONNECTED_RECITATION -> R.string.x_step_connected
    JourneyStepKind.CLOSING_CARD -> if (sourceReading) R.string.annual_source_use_closing else R.string.x_step_closing
}
private fun HabitAnchorType.title() = when (this) {
    HabitAnchorType.AFTER_FAJR -> R.string.x_anchor_fajr
    HabitAnchorType.AFTER_BREAKFAST -> R.string.x_anchor_breakfast
    HabitAnchorType.AFTER_SCHOOL -> R.string.x_anchor_school
    HabitAnchorType.AFTER_MAGHRIB -> R.string.x_anchor_maghrib
    HabitAnchorType.AFTER_BRUSHING_TEETH -> R.string.x_anchor_teeth
    HabitAnchorType.CUSTOM -> R.string.x_anchor_custom
}
private fun AudioDownloadStatus.title() = when (this) {
    AudioDownloadStatus.QUEUED -> R.string.x_download_queued
    AudioDownloadStatus.DOWNLOADING -> R.string.x_download_active
    AudioDownloadStatus.VERIFYING -> R.string.x_download_verifying
    AudioDownloadStatus.PAUSED -> R.string.x_download_paused
    AudioDownloadStatus.COMPLETE -> R.string.x_download_complete
    AudioDownloadStatus.FAILED -> R.string.x_download_failed
    AudioDownloadStatus.DELETING -> R.string.x_download_deleting
}
private fun AudioDownloadError.message() = when (this) {
    AudioDownloadError.SOURCE_UNAVAILABLE, AudioDownloadError.SOURCE_CHANGED -> R.string.x_download_source_missing
    AudioDownloadError.NETWORK_UNAVAILABLE -> R.string.x_download_network_error
    AudioDownloadError.INSUFFICIENT_STORAGE -> R.string.x_download_storage_error
    AudioDownloadError.APPROVAL_REQUIRED -> R.string.x_download_approval_error
    AudioDownloadError.CHECKSUM_MISMATCH, AudioDownloadError.INVALID_AUDIO, AudioDownloadError.METADATA_CORRUPT -> R.string.x_download_integrity_error
    AudioDownloadError.HTTP_ERROR, AudioDownloadError.INVALID_HEADERS, AudioDownloadError.INVALID_RANGE, AudioDownloadError.IO_ERROR -> R.string.x_download_io_error
}
private fun SyncPanelStatus.title() = when (this) {
    SyncPanelStatus.OFF -> R.string.x_sync_off
    SyncPanelStatus.SETUP_REQUIRED -> R.string.x_sync_setup_required
    SyncPanelStatus.READY -> R.string.x_sync_ready
    SyncPanelStatus.SYNCING -> R.string.x_sync_active
    SyncPanelStatus.ERROR -> R.string.x_sync_error
    SyncPanelStatus.CONFLICT -> R.string.x_sync_conflict
}
private fun BackupPanelError.message() = when (this) {
    BackupPanelError.INVALID_PASSPHRASE -> R.string.x_backup_passphrase_error
    BackupPanelError.INVALID_FILE -> R.string.x_backup_invalid_error
    BackupPanelError.WRONG_FAMILY -> R.string.x_sync_account_family_error
    BackupPanelError.COLLISION -> R.string.x_backup_collision_error
    BackupPanelError.NETWORK -> R.string.x_download_network_error
    BackupPanelError.AUTHORIZATION -> R.string.x_backup_auth_error
    BackupPanelError.STORAGE -> R.string.x_backup_storage_error
    BackupPanelError.SERVER -> R.string.x_backup_server_error
    BackupPanelError.CONFLICT -> R.string.x_sync_conflict
}
private fun BackupSecretPurpose.title() = when (this) {
    BackupSecretPurpose.EXPORT -> R.string.x_backup_export
    BackupSecretPurpose.IMPORT -> R.string.x_backup_import
    BackupSecretPurpose.SYNC -> R.string.x_sync_now
}
private fun BackupSecretPurpose.action() = when (this) {
    BackupSecretPurpose.EXPORT -> R.string.x_backup_choose_export
    BackupSecretPurpose.IMPORT -> R.string.x_backup_choose_import
    BackupSecretPurpose.SYNC -> R.string.x_sync_now
}
private fun SupabaseAuthPanelError.message() = when (this) {
    SupabaseAuthPanelError.INVALID_EMAIL -> R.string.x_auth_email_error
    SupabaseAuthPanelError.INVALID_PASSWORD -> R.string.x_auth_password_error
    SupabaseAuthPanelError.INVALID_CREDENTIALS -> R.string.x_auth_credentials_error
    SupabaseAuthPanelError.EMAIL_NOT_CONFIRMED -> R.string.x_auth_confirm_email
    SupabaseAuthPanelError.RATE_LIMITED -> R.string.x_auth_rate_error
    SupabaseAuthPanelError.NETWORK -> R.string.x_download_network_error
    SupabaseAuthPanelError.SERVER -> R.string.x_auth_server_error
    SupabaseAuthPanelError.FAMILY_MISMATCH -> R.string.x_auth_family_error
    SupabaseAuthPanelError.CONFIGURATION -> R.string.x_auth_unconfigured
    SupabaseAuthPanelError.AUTHORIZATION -> R.string.x_backup_auth_error
}
