package com.qurangarden.app.feature

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.qurangarden.app.ui.AdventureBridgeTrack
import com.qurangarden.app.ui.DecorativeBadge
import com.qurangarden.app.ui.GardenCard
import com.qurangarden.app.ui.GardenCardTone
import com.qurangarden.app.ui.LivingGardenBackdrop
import com.qurangarden.app.ui.LocalReadingPreferences
import com.qurangarden.app.ui.ProgressRing
import com.qurangarden.app.ui.QgPalette
import com.qurangarden.app.ui.QuranAyahCard
import com.qurangarden.app.ui.RecallReveal
import com.qurangarden.app.ui.RewardCard
import com.qurangarden.app.ui.SurahStation
import com.qurangarden.app.ui.TactileActionButton
import com.qurangarden.app.ui.VerifiedSourceBadge

import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.qurangarden.app.BuildConfig
import com.qurangarden.app.R
import com.qurangarden.app.ui.LocalQuranTypography
import com.qurangarden.app.quran.AudioAvailability
import com.qurangarden.app.quran.AudioPlaybackError
import com.qurangarden.app.quran.AudioPlaybackPhase
import com.qurangarden.core.learning.QgmmStep
import com.qurangarden.core.learning.ReviewPriority
import com.qurangarden.core.learning.ReviewRecommendation
import com.qurangarden.core.learning.ReviewTiming
import com.qurangarden.core.learning.PassageCareReason
import com.qurangarden.core.learning.PassageCareRecommendation
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.learning.ParentRewardDecisionKind
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.quran.QuranVerse
import com.qurangarden.core.settings.LearningAgePolicy
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Presentation only: source text, authorization, progress and scheduling live behind AppActions. */
@Composable
fun AppScreen(state: AppState, actions: AppActions) {
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val foreground = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    if (state.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator()
                Text(stringResource(R.string.f_loading))
            }
        }
        return
    }
    if (state.fatalStorageError) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            Page {
                item { Panel(R.string.f_storage_title, R.string.f_storage_body) }
                if (BuildConfig.DEBUG) state.storageDiagnostic?.let { diagnostic ->
                    item { Text(stringResource(R.string.f_storage_diagnostic, diagnostic),
                        style = MaterialTheme.typography.bodySmall) }
                }
                item { Action(stringResource(R.string.f_storage_retry), !state.busy && foreground,
                    actions::retryLocalStorage) }
            }
        }
        return
    }
    Scaffold(
        topBar = { Header(state, actions) },
        bottomBar = {
            if (state.child != null && !state.parentOpen && !state.settingsOpen && !state.sessionVisible &&
                state.passageRecall == null && state.practice == null && state.content.companion == null &&
                state.content.guidedAudio == null) {
                NavigationBar(Modifier.heightIn(min = (88 * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp)) {
                    ChildTab.entries.forEach { tab ->
                        NavigationBarItem(selected = state.tab == tab, onClick = { actions.selectTab(tab) },
                            enabled = !state.busy, icon = { Text(stringResource(tab.icon()), fontSize = 24.sp,
                                modifier = Modifier.clearAndSetSemantics { }) },
                            label = { Text(stringResource(tab.title())) }, modifier = Modifier.heightIn(min = 64.dp))
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.notice != null && state.gateAction == null) Notice(state.notice, actions)
            Box(Modifier.weight(1f)) {
                when {
                    !state.pinReady -> when (state.firstRunStep) {
                        FirstRunStep.WELCOME -> FirstRunWelcome(state.busy, actions::advanceFirstRun)
                        FirstRunStep.PARENT_INTRO -> FirstRunParentIntroduction(state.busy,
                            actions::advanceFirstRun, actions::backFirstRun)
                        FirstRunStep.PIN -> Page { item { PinSetup(state, actions) } }
                    }
                    state.settingsOpen -> Box(Modifier.fillMaxSize().padding(20.dp)) {
                        AppSettingsScreen(state.readingPreferences, state.language,
                            actions::updateReadingPreferences, actions::goBack, state.busy,
                            previewAyahText = if (state.session?.step in setOf(QgmmStep.RECALL.name, QgmmStep.CONNECT.name)) null
                                else state.catalog?.verse(AyahKey(1, 1))?.arabic,
                            onParentAccess = actions::openParent)
                    }
                    state.parentOpen -> ParentPage(state, actions)
                    state.profiles.isEmpty() -> Page { item {
                        Panel(R.string.f_profile_title, R.string.f_profile_body)
                        Action(stringResource(R.string.f_unlock), !state.busy, actions::openParent)
                    } }
                    state.passageRecall != null -> PassageRecallScreen(checkNotNull(state.passageRecall),
                        state.catalog, state.busy, actions)
                    state.practice != null -> state.practice.takeIf { it.belongsTo(state, true) }?.let {
                        LearningPracticePanel(it, state, actions)
                    }
                    state.content.guidedAudio != null -> GuidedAudioPanel(checkNotNull(state.content.guidedAudio), actions)
                    state.content.companion != null -> CompanionPage(state, actions)
                    state.session != null && state.sessionVisible -> SessionPage(state, actions)
                    state.child == null -> Page { items(state.profiles, key = { it.id }) { child ->
                        Action(stringResource(R.string.f_open_child, child.name), !state.busy) { actions.selectChild(child.id) }
                    } }
                    else -> when (state.tab) {
                        ChildTab.GARDEN -> GardenPage(state, actions, foreground)
                        ChildTab.LEARN -> LearnPage(state, actions, foreground)
                        ChildTab.REVIEW -> ReviewPage(state, actions)
                        ChildTab.ACHIEVEMENTS -> AchievementsPage(state, actions)
                        ChildTab.BAG -> BagPage(state, actions)
                    }
                }
            }
        }
    }
    if (state.gateAction != null) ParentGate(state, actions)
    state.content.reviewedCard?.takeIf { it.scope.belongsTo(state, foreground) &&
        state.sourceMeaningOverlay == null && state.content.guidedAudio == null && state.content.companion == null &&
        state.content.journeyMeanings == null }?.let { card ->
        ReviewedCardDialog(card, state.busy, actions::closeReviewedContent,
            actions::acknowledgeReviewedCard, actions::selectReviewedCard)
    }
    state.activeChildCreation?.let { request ->
        ChildOnboardingDialog(request, state.busy, state.catalog, actions,
            errorMessage = state.notice?.let { stringResource(it.title()) })
    }
    state.profileEdit?.takeIf { state.parentOpen && it.securityEpoch == state.securityEpoch }?.let { request ->
        if (state.profiles.any { it.id == request.childId }) {
            ChildProfilePlanDialog(request, state.busy, state.catalog, actions)
        }
    }
    state.deleteChildId?.let { id ->
        val name = state.profiles.firstOrNull { it.id == id }?.name.orEmpty()
        AlertDialog(onDismissRequest = actions::cancelDeleteChild,
            title = { Text(stringResource(R.string.f_delete_title, name)) },
            text = { Text(stringResource(R.string.f_delete_body)) },
            confirmButton = { TextButton(onClick = actions::confirmDeleteChild, enabled = !state.busy,
                modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.f_delete_confirm)) } },
            dismissButton = { TextButton(onClick = actions::cancelDeleteChild,
                modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.f_cancel)) } })
    }
}

@Composable
private fun Header(state: AppState, actions: AppActions) {
    Surface(shadowElevation = 2.dp) {
        Column(Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!state.readingPreferences.focusMode) Image(painterResource(R.drawable.ic_garden), null, Modifier.size(40.dp))
                Text(stringResource(R.string.f_app_name), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (state.pinReady) TextButton(onClick = { if (state.parentOpen) actions.lockParent() else actions.openParent() },
                    enabled = !state.busy, modifier = Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(if (state.parentOpen) R.string.f_lock_parent else R.string.f_parent))
                }
            }
            if (BuildConfig.IS_INTERNAL_PREVIEW) {
                Text(stringResource(R.string.f_internal_preview),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            if (!state.pinReady || state.parentOpen || state.settingsOpen || state.child == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(state.language == "ar", { actions.setLanguage("ar") },
                        label = { Text(stringResource(R.string.f_arabic)) }, modifier = Modifier.heightIn(min = 56.dp), enabled = !state.busy)
                    FilterChip(state.language == "en", { actions.setLanguage("en") },
                        label = { Text(stringResource(R.string.f_english)) }, modifier = Modifier.heightIn(min = 56.dp), enabled = !state.busy)
                }
            }
            if (state.pinReady) Row(Modifier.fillMaxWidth()) {
                TextButton(actions::openReadingSettings, enabled = !state.busy && state.gateAction == null &&
                    state.passageRecall == null && state.practice == null &&
                    !(state.sessionVisible && state.session?.step in setOf(QgmmStep.RECALL.name, QgmmStep.CONNECT.name)),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.p_reading_settings))
                }
            }
        }
    }
}

@Composable
private fun Page(content: LazyListScope.() -> Unit) {
    val prefs = LocalReadingPreferences.current
    LivingGardenBackdrop(
        isEvening = false,
        reducedMotion = prefs.reducedMotion,
        highContrast = prefs.highContrast,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineSmall,
    fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })

@Composable
private fun Panel(title: Int, body: Int) {
    GardenCard(tone = GardenCardTone.EMERALD) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Title(stringResource(title))
            Text(stringResource(body), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = QgPalette.EmeraldPrimary,
            contentColor = Color.White,
            disabledContainerColor = Color(0xFFE2E8F0),
            disabledContentColor = Color(0xFF94A3B8),
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp, pressedElevation = 1.dp),
    ) {
        Text(label, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PinInput(value: String, label: Int, enabled: Boolean, change: (String) -> Unit) {
    OutlinedTextField(value, { next -> if (next.length <= 6 && next.all { it in '0'..'9' }) change(next) },
        label = { Text(stringResource(label)) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        enabled = enabled)
}

@Composable
private fun PinSetup(state: AppState, actions: AppActions) {
    var pin by remember(state.securityEpoch) { mutableStateOf("") }
    var confirmation by remember(state.securityEpoch) { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Panel(R.string.f_setup_title, R.string.f_setup_body)
        PinInput(pin, R.string.f_pin, !state.busy) { pin = it }
        PinInput(confirmation, R.string.f_pin_confirm, !state.busy) { confirmation = it }
        Action(stringResource(R.string.f_setup_save), !state.busy && pin.length == 6 && confirmation.length == 6) {
            actions.setupPin(pin, confirmation); pin = ""; confirmation = ""
        }
        OutlinedButton(actions::backFirstRun, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            enabled = !state.busy) { Text(stringResource(R.string.ob_back)) }
    }
}

@Composable
private fun ParentGate(state: AppState, actions: AppActions) {
    var pin by remember(state.gateAction, state.securityEpoch, state.rewardConfirmation?.nonce,
        state.familyChallenges.confirmation?.nonce) { mutableStateOf("") }
    var checked by remember(state.gateAction, state.securityEpoch, state.rewardConfirmation?.nonce,
        state.familyChallenges.confirmation?.nonce) { mutableStateOf(false) }
    val passage = state.gateAction == GateAction.VERIFY_PASSAGE
    val reward = state.rewardConfirmation?.takeIf { it.gateAction == state.gateAction }
    val challenge = state.familyChallenges.confirmation?.takeIf {
        state.gateAction == GateAction.VERIFY_FAMILY_CHALLENGE && it.scope.childId.toString() == state.selectedChildId &&
            it.scope.securityEpoch == state.securityEpoch
    }
    val verify = state.gateAction != GateAction.OPEN_PARENT
    val checkLabel = stringResource(if (challenge != null) R.string.challenge_confirm_checked else if (reward != null) {
        if (reward.kind == ParentRewardDecisionKind.DELIVER) R.string.rewards_delivery_checked
        else R.string.rewards_approval_checked
    } else if (passage) {
        if (state.passageRecall?.succeeded == true) R.string.passage_parent_success else R.string.passage_parent_failure
    } else R.string.f_parent_checked)
    AlertDialog(onDismissRequest = actions::closeGate, title = { Text(stringResource(R.string.f_parent_gate)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (challenge != null) {
                    state.child?.let { Text(stringResource(R.string.challenge_for_child, it.name)) }
                    FamilyChallengeConfirmationDetails(challenge)
                } else Text(stringResource(if (reward != null) {
                    if (reward.kind == ParentRewardDecisionKind.DELIVER) R.string.rewards_delivery_body
                    else R.string.rewards_approval_body
                } else if (passage) R.string.passage_parent_body
                    else if (verify) R.string.f_verify_parent_body else R.string.f_parent_gate_body))
                reward?.let { Text(stringResource(R.string.rewards_option, it.redemption.title, it.redemption.costStars)) }
                if (passage) state.passageRecall?.target?.let { target ->
                    Text(stringResource(R.string.passage_reference, target.surah, target.startAyah, target.endAyah))
                    Text(stringResource(target.kind.titleResource()))
                }
                if (verify) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, { checked = it }, enabled = !state.busy,
                            modifier = Modifier.size(56.dp).semantics { contentDescription = checkLabel })
                        Text(checkLabel, Modifier.weight(1f))
                    }
                }
                PinInput(pin, R.string.f_pin, !state.busy) { pin = it }
                state.notice?.let { Text(stringResource(it.title()), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { actions.confirmPin(pin, checked); pin = "" },
            enabled = !state.busy && pin.length == 6 && (!verify || checked), modifier = Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(if (verify) R.string.f_confirm_parent_check else R.string.f_unlock))
        } },
        dismissButton = { TextButton(onClick = actions::closeGate, modifier = Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.f_cancel))
        } })
}

@Composable
private fun ParentPage(state: AppState, actions: AppActions) = Page {
    item { Panel(R.string.f_parent_title, R.string.f_parent_body) }
    val child = state.child
    state.parentReport?.takeIf { state.parentOpen && it.childId.toString() == state.selectedChildId }?.let { report ->
        item { ParentReportPanel(report, state.catalog) }
    }
    if (child != null) item { SelectedChildPlanSummary(state) }
    if (state.selectedConfiguration != null) item { ParentAudioReaderPanel(state, actions::chooseAudioReader) }
    state.rewards?.takeIf { it.scope.childId.toString() == state.selectedChildId &&
        it.scope.securityEpoch == state.securityEpoch }?.let { rewards ->
        item { ParentRewardsPanel(rewards.copy(busy = state.busy), actions) }
    }
    state.familyChallenges.parent?.takeIf { it.scope.childId.toString() == state.selectedChildId &&
        it.scope.securityEpoch == state.securityEpoch && it.scope == state.familyChallenges.scope }?.let { challenges ->
        item { ParentFamilyChallengePanel(challenges.copyWithBusy(state.busy || state.familyChallenges.busy), actions) }
    }
    val review = state.review.takeIf { state.parentOpen && it.belongsTo(child?.id) }
    if (child != null && review != null) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Title(stringResource(R.string.q_parent_review_title, child.name))
                Text(stringResource(R.string.q_parent_review_basis))
                Text(stringResource(R.string.q_parent_review_limits))
                Text(stringResource(R.string.q_parent_review_order))
                Text(pluralStringResource(R.plurals.q_review_recommended, review.recommendations.size,
                    review.recommendations.size))
                if (review.parentPreview.size < review.recommendations.size) Text(pluralStringResource(R.plurals.q_parent_review_preview,
                    review.recommendations.size, review.parentPreview.size, review.recommendations.size))
            }
        }
        if (review.recommendations.isEmpty()) item { Text(stringResource(R.string.q_review_empty_body)) }
        items(review.parentPreview, key = { "parent-review:${it.progress.ayah.surah}:${it.progress.ayah.ayah}" }) { recommendation ->
            Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.f_ayah_reference, recommendation.progress.ayah.surah, recommendation.progress.ayah.ayah))
                ReviewReasons(recommendation, parentExplanation = true)
            } }
        }
        review.nextScheduledAt?.let { next -> item { Text(stringResource(R.string.f_next_review, date(next))) } }
        if (review.passageCare.isNotEmpty()) item {
            Title(stringResource(R.string.care_parent_title))
            Text(stringResource(R.string.care_basis))
        }
        items(review.passageCare.take(ReviewPanelModel.PARENT_PREVIEW_LIMIT), key = { "parent-passage-care:${it.eventId}" }) { care ->
            PassageCareCard(care)
        }
    }
    items(state.profiles, key = { it.id }) { child ->
        Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Title(child.name); Text(stringResource(child.ageBand.title()))
            OutlinedButton({ actions.requestEditChild(child.id) }, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.cp_edit_profile_plan))
            }
            Action(stringResource(R.string.f_open_child, child.name), !state.busy) { actions.selectChild(child.id); actions.lockParent() }
            Text(stringResource(R.string.f_daily_plan, child.dailyAyahs))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ actions.savePlan(child.id, child.dailyAyahs - 1) }, enabled = !state.busy && child.dailyAyahs > 1,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.f_plan_less)) }
                OutlinedButton({ actions.savePlan(child.id, child.dailyAyahs + 1) }, enabled = !state.busy && child.dailyAyahs < 10,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.f_plan_more)) }
            }
            TextButton({ actions.requestDeleteChild(child.id) }, enabled = !state.busy, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.f_delete_profile), color = MaterialTheme.colorScheme.error)
            }
        } }
    }
    item {
        Panel(R.string.f_profile_title, R.string.ob_add_child_body)
        Action(stringResource(R.string.f_add_child), !state.busy, actions::requestAddChild)
    }
    if (state.child != null) item {
        HabitAnchorsPanel(state.content.habits, state.securityEpoch, actions::openParent,
            actions::saveHabit, actions::setHabitEnabled, actions::deleteHabit,
            actions::setHabitClock, actions::setHabitReminderEnabled)
    }
    item { AudioDownloadsPanel(state.content.downloads, state.securityEpoch, actions) }
    item { SupabaseAuthPanel(state.cloudAuth, state.securityEpoch, actions, actions::openParent) }
    item { FamilyBackupSyncPanel(state.backup, state.securityEpoch, actions) }
}

@Composable
private fun GardenPage(state: AppState, actions: AppActions, foreground: Boolean) {
    val stableCount = state.progress.count { it.status == MemorizationStatus.STABLE || it.status == MemorizationStatus.MASTERED }
    Page {
    item {
        GardenCard(
            tone = GardenCardTone.EMERALD,
            iconSymbol = "🌱",
            headerTrailing = {
                val plan = state.child?.dailyAyahs ?: 1
                val completedToday = state.progress.count { it.status == MemorizationStatus.STABLE }.coerceAtMost(plan)
                ProgressRing(
                    progress = if (plan > 0) completedToday.toFloat() / plan else 0f,
                    size = 52.dp,
                    strokeWidth = 5.dp,
                    centerSymbol = "🌟",
                )
            },
        ) {
            if (!state.readingPreferences.focusMode) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    SelectedChildAvatar(state, Modifier.align(Alignment.Center))
                }
            }
            Title(stringResource(R.string.f_garden_welcome, state.child?.name.orEmpty()))
            Text(stringResource(R.string.f_garden_body))
            Text(pluralStringResource(R.plurals.f_garden_progress, state.progress.size, state.progress.size, stableCount))
            Text(stringResource(R.string.f_daily_plan, state.child?.dailyAyahs ?: 1))
            state.child?.let { child ->
                AgeSessionSuggestionPanel(child.ageBand)
            }
            SelectedChildPlanSummary(state)
            state.session?.let { saved ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = QgPalette.GoldSoft,
                    border = BorderStroke(1.5.dp, QgPalette.GoldBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DecorativeBadge(symbol = "⏳", size = 38.dp, fontSizeSp = 18)
                        Text(
                            text = stringResource(R.string.f_saved_step, stringResource(QgmmStep.valueOf(saved.step).title())),
                            fontWeight = FontWeight.Bold,
                            color = QgPalette.GoldDeep,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Action(stringResource(R.string.f_resume_session), !state.busy, actions::resumeSession)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { actions.selectTab(ChildTab.LEARN) },
                    enabled = !state.busy,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = QgPalette.EmeraldPrimary, contentColor = Color.White),
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) {
                    Text(
                        text = "📖 ",
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                    Text(stringResource(R.string.f_choose_lesson), fontWeight = FontWeight.ExtraBold)
                }
                OutlinedButton(
                    onClick = { actions.selectTab(ChildTab.REVIEW) },
                    enabled = !state.busy,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(2.dp, QgPalette.EmeraldBorder),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = QgPalette.EmeraldDeep),
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) {
                    Text(
                        text = "🔄 ",
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                    Text(stringResource(R.string.f_open_reviews), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    val overview = state.gardenMap?.takeIf { it.childId.toString() == state.selectedChildId }
    if (overview != null && state.catalog != null) item {
        GardenMapPanel(overview, state.catalog, state.displayLanguage, { key ->
            actions.jumpToGardenAyah(overview.childId.toString(), state.securityEpoch, key)
        }, enabled = !state.busy, selectedDecoration = state.gardenCustomization?.selectedItem?.decoration)
    }
    item { CurrentChildGardenMilestones(state, compact = true) }
    state.gardenCustomization?.let { customization -> item {
        GardenCustomizationPanel(customization, state.securityEpoch, actions::chooseGardenCustomization,
            enabled = !state.busy, avatarRef = state.selectedConfiguration?.settings?.avatarRef,
            avatarChildId = state.child?.id?.let(ChildId::parse),
            showAvatarPreview = !state.readingPreferences.focusMode)
    } }
    item {
        JourneysPanel(state.content.journeys, actions::openJourney, actions::runJourneyStep, actions::openCompanion)
    }
    state.content.reviewedLibrary?.takeIf { it.scope.belongsTo(state, foreground) }?.let { library ->
        item { ReviewedLibraryPanel(library, actions::openReviewedContent, enabled = !state.busy) }
    }
    state.familyChallenges.child?.takeIf { it.scope.childId.toString() == state.selectedChildId &&
        it.scope.securityEpoch == state.securityEpoch && it.scope == state.familyChallenges.scope }?.let { challenges ->
        item { ChildFamilyChallengePanel(challenges.copyWithBusy(state.busy || state.familyChallenges.busy), actions) }
    }
    if (state.profiles.size > 1) {
        item { Title(stringResource(R.string.f_choose_garden)) }
        items(state.profiles.filter { it.id != state.selectedChildId }, key = { it.id }) { child ->
            Action(stringResource(R.string.f_open_child, child.name), !state.busy) { actions.selectChild(child.id) }
        }
    }
    item { Panel(R.string.f_family_help_title, R.string.f_family_help_body) }
    }
    state.content.journeyMeanings?.takeIf { it.childId == state.selectedChildId &&
        it.securityEpoch == state.securityEpoch && !state.parentOpen && state.gateAction == null }?.let { review ->
        JourneyMeaningsDialog(review, state.busy, actions)
    }
}

@Composable
private fun JourneyMeaningsDialog(review: JourneyMeaningsPanelModel, busy: Boolean, actions: AppActions) {
    val sourceLinks = rememberSourceLinkOpener(review.id, review.securityEpoch)
    var confirmed by remember(review.id, review.securityEpoch) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = actions::closeJourneyMeanings,
        title = { Text(stringResource(R.string.x_meaning_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.x_journey_meanings_review))
                review.meanings.forEach { meaning ->
                    MeaningsPanel(meaning, actions::reloadMeanings, sourceLinks::open)
                }
                SourceLinkFallback(sourceLinks)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val label = stringResource(R.string.x_journey_meanings_confirmed)
                    Checkbox(confirmed, { confirmed = it }, enabled = !busy,
                        modifier = Modifier.size(56.dp).semantics { contentDescription = label })
                    Text(label, Modifier.weight(1f))
                }
            }
        },
        confirmButton = { TextButton({ actions.confirmJourneyMeanings(review.id) },
            Modifier.heightIn(min = 56.dp), enabled = !busy && confirmed && review.meanings.isNotEmpty() &&
                review.meanings.all { it.availability == MeaningPanelAvailability.AVAILABLE }) {
            Text(stringResource(R.string.x_journey_meanings_finish))
        } },
        dismissButton = { TextButton(actions::closeJourneyMeanings, Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.f_cancel))
        } })
}

@Composable
private fun LearnPage(state: AppState, actions: AppActions, foreground: Boolean) {
    var passagePicker by remember(state.selectedSurah, state.selectedChildId, state.securityEpoch) { mutableStateOf(false) }
    Page {
        val catalog = state.catalog
        if (catalog == null) { item { Panel(R.string.f_source_unavailable_title, R.string.f_source_unavailable_body) }; return@Page }
        state.content.reviewedLibrary?.takeIf { it.scope.belongsTo(state, foreground) }?.let { library ->
            item { ReviewedLibraryPanel(library, actions::openReviewedContent, enabled = !state.busy) }
        }
        val selected = state.selectedSurah?.let(catalog::surah)
        if (selected == null) {
            item { Title(stringResource(R.string.f_learn_title)); Text(stringResource(R.string.f_learn_body)) }
            items(catalog.surahs, key = { it.number }) { surah ->
                val surahTitle = if (state.displayLanguage == "ar") surah.nameAr else surah.nameEn
                SurahStation(
                    surahNumber = surah.number,
                    label = surahTitle,
                    ayahCount = surah.ayahCount,
                    isFeatured = state.selectedSurah == surah.number || surah.number == 1,
                    onClick = { actions.openSurah(surah.number) },
                )
            }
        } else {
            item { Title(if (state.displayLanguage == "ar") selected.nameAr else selected.nameEn)
                Action(stringResource(R.string.f_all_surahs)) { actions.goBack() }
                OutlinedButton({ passagePicker = true }, Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    enabled = !state.busy) { Text(stringResource(R.string.passage_choose)) } }
            items(catalog.verses(selected.number), key = { it.key.ayah }) { verse ->
                VerseCard(verse, state, actions)
                Action(stringResource(R.string.f_learn_ayah, verse.key.ayah), !state.busy) { actions.startSession(verse.key) }
                OutlinedButton({ actions.openGuidedAudio(verse.key) },
                    Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !state.busy) {
                    Text(stringResource(R.string.g_audio_open))
                }
                OutlinedButton({ actions.requestExercise(verse.key) },
                    Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !state.busy) {
                    Text(stringResource(R.string.practice_open))
                }
                OutlinedButton({ state.child?.let { child -> actions.openSourceMeaning(
                    InlineMeaningScope(ChildId.parse(child.id), state.securityEpoch, verse.key)) } },
                    Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !state.busy) {
                    Text(stringResource(R.string.x_read_source_meaning))
                }
            }
        }
    }
    state.sourceMeaningOverlay?.takeIf { it.childId.toString() == state.selectedChildId &&
        it.securityEpoch == state.securityEpoch && state.gateAction == null && !state.parentOpen }?.let { scope ->
        SourceMeaningDialog(scope, state, actions) { actions.closeSourceMeaning(scope) }
    }
    if (passagePicker) state.catalog?.let { catalog -> state.selectedSurah?.let { surah ->
        PassageRangeDialog(surah, catalog, state.busy, { target ->
            passagePicker = false
            actions.startPassage(target)
        }, { passagePicker = false })
    } }
}

@Composable
private fun SourceMeaningDialog(scope: InlineMeaningScope, state: AppState, actions: AppActions, onDismiss: () -> Unit) {
    val key = scope.ayah
    val sourceLinks = rememberSourceLinkOpener(scope, state.displayLanguage)
    val source = state.content.meaning
    val model = if (source.key == key || source.availability != MeaningPanelAvailability.AVAILABLE) source
        else MeaningPanelModel(availability = MeaningPanelAvailability.LOADING, key = key)
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.f_ayah_reference, key.surah, key.ayah)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            MeaningsPanel(model, actions::reloadMeanings) {
                if (actions.isSourceMeaningLinkAllowed(scope, it)) sourceLinks.open(it)
            }
            SourceLinkFallback(sourceLinks)
        } },
        confirmButton = { TextButton(onDismiss, Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.x_close_meaning))
        } })
}

@Composable
private fun CompanionPage(state: AppState, actions: AppActions) {
    val companion = state.content.companion ?: return
    Page { item {
        CompanionPanel(companion, actions::playCompanion, actions::pauseCompanion,
            actions::selectCompanionAyah, actions::setCompanionRepeatCount, actions::closeCompanion,
            actions::startPassiveListening, actions::pausePassiveListening, actions::resumePassiveListening,
            actions::stopPassiveListening)
    } }
}

@Composable
private fun VerseCard(verse: QuranVerse, state: AppState? = null, actions: AppActions? = null) {
    val sourceLinks = rememberSourceLinkOpener(verse.key, state?.selectedChildId, state?.securityEpoch,
        state?.displayLanguage, state?.inlineMeaningPreferences)
    QuranAyahCard(
        ayahNumber = verse.key.ayah,
        ayahLineText = verse.arabic,
        supportingContent = {
            if (state != null && actions != null) state.child?.let { child ->
                val scope = InlineMeaningScope(ChildId.parse(child.id), state.securityEpoch, verse.key)
                InlineMeaningPanel(scope, state.content.inlineMeanings[verse.key], state.inlineMeaningPreferences,
                    InlineMeaningAccess.canShow(state, scope, true), actions::updateInlineMeaningPreferences,
                    actions::retryInlineMeanings, { identity, url ->
                        if (actions.isInlineMeaningSourceAllowed(identity, url)) sourceLinks.open(url)
                    }, busy = state.busy)
                if (InlineMeaningAccess.canShow(state, scope, true)) SourceLinkFallback(sourceLinks)
            }
        },
        actionsContent = {
            Text(
                text = stringResource(R.string.f_ayah_reference, verse.key.surah, verse.key.ayah),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = QgPalette.EmeraldDeep,
            )
        },
    )
}

@Composable
private fun SessionPage(state: AppState, actions: AppActions) {
    val session = state.session ?: return
    if (state.catalog == null) {
        Page { item {
            Panel(R.string.f_source_unavailable_title, R.string.f_source_unavailable_body)
            Action(stringResource(R.string.f_save_exit), !state.busy, actions::goBack)
        } }
        return
    }
    val step = QgmmStep.valueOf(session.step)
    val sourceKey = AyahKey(session.surah, session.rangeStart)
    val sourceLinks = rememberSourceLinkOpener(session.childId, state.securityEpoch, sourceKey, step,
        state.displayLanguage)
    LaunchedEffect(session.childId, sourceKey, step, state.displayLanguage) {
        if (step == QgmmStep.UNDERSTAND) actions.showMeaning(sourceKey)
    }
    val revealed = session.textRevealed
    val adjacent = if (session.rangeStart > 1) state.catalog.verse(AyahKey(session.surah, session.rangeStart - 1))
        else state.catalog.verses(session.surah).firstOrNull { it.key.ayah == session.rangeEnd + 1 }
    val qgmmSteps = QgmmStep.entries
    val currentStepIndex = qgmmSteps.indexOf(step)
    Page {
        item {
            AdventureBridgeTrack(
                totalSteps = qgmmSteps.size,
                completedSteps = if (step == QgmmStep.COMPLETE) qgmmSteps.size else currentStepIndex,
                activeStepIndex = currentStepIndex,
            )
        }
        item {
            GardenCard(tone = GardenCardTone.EMERALD) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DecorativeBadge("📖", QgPalette.EmeraldMint, QgPalette.EmeraldBorder, size = 42.dp, fontSizeSp = 20)
                        Column(Modifier.weight(1f)) {
                            Title(stringResource(step.title()))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = QgPalette.GoldSoft,
                                border = BorderStroke(1.dp, QgPalette.GoldBorder),
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                Text(
                                    stringResource(R.string.f_session_reference, session.surah, session.rangeStart, session.rangeEnd),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = QgPalette.GoldDeep,
                                )
                            }
                        }
                    }
                    Text(stringResource(step.body()), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.f_self_assessment), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (step != QgmmStep.COMPLETE) {
            if (step == QgmmStep.UNDERSTAND) item {
                val meaning = state.content.meaning
                val model = if (meaning.key == sourceKey || meaning.availability != MeaningPanelAvailability.AVAILABLE) meaning
                    else MeaningPanelModel(availability = MeaningPanelAvailability.LOADING, key = sourceKey)
                val scope = InlineMeaningScope(ChildId.parse(session.childId), state.securityEpoch, sourceKey)
                MeaningsPanel(model, actions::reloadMeanings) { url ->
                    if (actions.isInlineMeaningSourceAllowed(scope, url)) sourceLinks.open(url)
                }
                SourceLinkFallback(sourceLinks)
            }
            if (step == QgmmStep.LISTEN || step == QgmmStep.SEE) item {
                AudioControls(state, actions, AyahKey(session.surah, session.rangeStart))
            }
            if (step in setOf(QgmmStep.LISTEN, QgmmStep.SEE, QgmmStep.REPEAT, QgmmStep.PRACTICE)) item {
                Action(stringResource(R.string.g_audio_open), !state.busy) { actions.openGuidedAudio(sourceKey) }
            }
            if (step == QgmmStep.PRACTICE) item {
                Action(stringResource(R.string.practice_open), !state.busy) { actions.requestExercise(sourceKey) }
            }
            val hidden = step == QgmmStep.RECALL || step == QgmmStep.CONNECT
            if (!hidden || revealed) {
                val joining = step == QgmmStep.CONNECT || step == QgmmStep.PRACTICE
                if (joining && adjacent != null) item { Text(stringResource(R.string.f_joining_practice)) }
                if (joining && adjacent != null && adjacent.key.ayah < session.rangeStart) {
                    item { VerseCard(adjacent) }
                }
                items((session.rangeStart..session.rangeEnd).mapNotNull { state.catalog?.verse(AyahKey(session.surah, it)) }, key = { it.key.ayah }) {
                    VerseCard(it, state, actions)
                }
                if (joining && adjacent != null && adjacent.key.ayah > session.rangeEnd) item { VerseCard(adjacent) }
            } else item {
                GardenCard(tone = GardenCardTone.GOLD) {
                    Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        DecorativeBadge("🫣", QgPalette.GoldSoft, QgPalette.GoldBorder, size = 48.dp, fontSizeSp = 24)
                        Title(stringResource(R.string.f_text_hidden_title))
                        Text(stringResource(R.string.f_text_hidden_body), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (hidden) {
                        if (!revealed) Action(stringResource(R.string.f_reveal_help), !state.busy, actions::revealSessionText)
                        Action(stringResource(if (step == QgmmStep.RECALL) R.string.f_recalled_self else R.string.f_connected_self),
                            !state.busy && !revealed) { actions.advanceSession(true) }
                        Action(stringResource(R.string.f_retry_recall), !state.busy) { actions.advanceSession(false) }
                        if (revealed) Text(stringResource(R.string.f_revealed_retry))
                    } else Action(stringResource(if (step == QgmmStep.VERIFY) R.string.f_ask_parent else R.string.f_continue), !state.busy) {
                        actions.advanceSession()
                    }
                    TextButton(actions::goBack, Modifier.heightIn(min = 56.dp), enabled = !state.busy) { Text(stringResource(R.string.f_save_exit)) }
                }
            }
        } else item {
            val next = state.progress.firstOrNull { it.ayah == AyahKey(session.surah, session.rangeStart) }?.nextReviewAt
            GardenCard(tone = GardenCardTone.GOLD) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DecorativeBadge("🏆", QgPalette.GoldSoft, QgPalette.GoldBorder, size = 64.dp, fontSizeSp = 34)
                    Title(stringResource(step.title()))
                    Text(if (next != null) stringResource(R.string.f_review_scheduled, date(next)) else stringResource(R.string.f_saved_progress),
                        textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, color = QgPalette.EmeraldDeep)
                    Spacer(Modifier.height(4.dp))
                    Action(stringResource(R.string.f_finish_session), !state.busy, actions::finishSession)
                }
            }
        }
    }
}

@Composable
private fun ReviewPage(state: AppState, actions: AppActions) {
    val previewCount = state.child?.ageBand?.let { LearningAgePolicy.forAge(it).visibleReviewCount }
        ?: ReviewPanelModel.PARENT_PREVIEW_LIMIT
    var showAll by remember(state.selectedChildId, state.child?.ageBand, state.securityEpoch) {
        mutableStateOf(false)
    }
    Page {
        val review = state.review.takeIf { it.belongsTo(state.selectedChildId) }
        if (review == null) {
            item { Title(stringResource(R.string.f_review_title)); Text(stringResource(R.string.f_loading)) }
            return@Page
        }
        item {
            GardenCard(tone = GardenCardTone.EMERALD) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DecorativeBadge("🌸", QgPalette.EmeraldMint, QgPalette.EmeraldBorder, size = 42.dp, fontSizeSp = 20)
                        Column(Modifier.weight(1f)) {
                            Title(stringResource(R.string.f_review_title))
                            Text(pluralStringResource(R.plurals.q_review_recommended,
                                review.recommendations.size, review.recommendations.size),
                                style = MaterialTheme.typography.bodyMedium,
                                color = QgPalette.EmeraldDeep)
                        }
                    }
                }
            }
        }
        if (review.passageCare.isNotEmpty()) {
            item {
                GardenCard(tone = GardenCardTone.GOLD) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Title(stringResource(R.string.care_title))
                        Text(stringResource(R.string.care_basis), style = MaterialTheme.typography.bodyMedium)
                        Text(pluralStringResource(R.plurals.care_total, review.passageCare.size,
                            review.passageCare.size), fontWeight = FontWeight.Bold, color = QgPalette.GoldDeep)
                    }
                }
            }
            items(if (showAll) review.passageCare else review.passageCare.take(previewCount),
                key = { "passage-care:${it.eventId}" }) { care ->
                PassageCareCard(care) {
                    Action(stringResource(R.string.care_start), !state.busy && state.catalog != null) {
                        actions.startPassageCare(care.childId.toString(), state.securityEpoch, care.eventId)
                    }
                }
            }
        }
        if (review.recommendations.isEmpty()) item { Panel(R.string.q_review_empty_title, R.string.q_review_empty_body) }
        items(if (showAll) review.recommendations else review.recommendations.take(previewCount),
            key = { "${it.progress.ayah.surah}:${it.progress.ayah.ayah}" }) { recommendation ->
            val progress = recommendation.progress
            GardenCard(tone = GardenCardTone.CREAM) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DecorativeBadge("🌿", QgPalette.EmeraldMint, QgPalette.EmeraldBorder, size = 36.dp, fontSizeSp = 18)
                        Text(stringResource(R.string.f_ayah_reference, progress.ayah.surah, progress.ayah.ayah),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    ReviewReasons(recommendation)
                    Text(stringResource(R.string.f_recall_count, progress.successfulRecallCount),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Action(stringResource(R.string.f_start_review), !state.busy && state.catalog != null) { actions.startSession(progress.ayah) }
                }
            }
        }
        review.nextScheduledAt?.let { next ->
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFF1F5F9),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Text(stringResource(R.string.f_next_review, date(next)), Modifier.padding(12.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!showAll && (review.recommendations.size > previewCount || review.passageCare.size > previewCount)) {
            item {
                Text(stringResource(R.string.age_learning_review_preview))
                Action(stringResource(R.string.age_learning_show_all), !state.busy) { showAll = true }
            }
        }
    }
}

@Composable
private fun ReviewReasons(recommendation: ReviewRecommendation, parentExplanation: Boolean = false) {
    Text(stringResource(recommendation.priority.title()), style = MaterialTheme.typography.titleMedium)
    if (parentExplanation) Text(stringResource(recommendation.priority.explanation()))
    Text(when (recommendation.timing) {
        ReviewTiming.OVERDUE -> stringResource(R.string.q_review_earlier_time, date(checkNotNull(recommendation.progress.nextReviewAt)))
        ReviewTiming.DUE_NOW -> stringResource(R.string.q_review_time_now)
        ReviewTiming.FUTURE -> stringResource(R.string.q_review_future_time, date(checkNotNull(recommendation.progress.nextReviewAt)))
        ReviewTiming.UNSCHEDULED -> stringResource(R.string.q_review_no_time)
    })
}

@Composable
private fun PassageCareCard(care: PassageCareRecommendation, action: @Composable (() -> Unit)? = null) {
    GardenCard(tone = GardenCardTone.ROSE, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.care_reference, care.target.surah, care.target.startAyah, care.target.endAyah),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(stringResource(if (care.reason == PassageCareReason.CONTINUOUS_NEEDS_PRACTICE)
                R.string.care_continuous else R.string.care_linking), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.care_observed, date(care.occurredAt)), style = MaterialTheme.typography.bodySmall)
            action?.invoke()
        }
    }
}

private fun ReviewPriority.title(): Int = when (this) {
    ReviewPriority.DUE_EXTRA_CARE -> R.string.q_review_due_extra_care
    ReviewPriority.EXTRA_CARE -> R.string.q_review_extra_care
    ReviewPriority.SCHEDULED_DUE -> R.string.q_review_scheduled_due
}

private fun ReviewPriority.explanation(): Int = when (this) {
    ReviewPriority.DUE_EXTRA_CARE -> R.string.q_parent_due_extra_care
    ReviewPriority.EXTRA_CARE -> R.string.q_parent_extra_care
    ReviewPriority.SCHEDULED_DUE -> R.string.q_parent_scheduled_due
}

@Composable
private fun AchievementsPage(state: AppState, actions: AppActions) = Page {
    item {
        GardenCard(tone = GardenCardTone.GOLD) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DecorativeBadge("🏆", QgPalette.GoldSoft, QgPalette.GoldBorder, size = 46.dp, fontSizeSp = 24)
                    Column(Modifier.weight(1f)) {
                        Title(stringResource(R.string.f_achievements_title))
                        Text(stringResource(R.string.f_achievements_body), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
    item { CurrentChildGardenMilestones(state) }
    val stable = state.progress.count { it.status == MemorizationStatus.STABLE || it.status == MemorizationStatus.MASTERED }
    item {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFFECFDF5),
            border = BorderStroke(1.dp, QgPalette.EmeraldBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(pluralStringResource(R.plurals.f_stable_count, stable, stable), Modifier.padding(14.dp), fontWeight = FontWeight.Bold, color = QgPalette.EmeraldDeep)
        }
    }
    if (state.gardenUnlocks.isEmpty()) item { Text(stringResource(R.string.f_no_achievements)) }
    items(state.gardenUnlocks.distinct()) { rule ->
        val threshold = rule.removePrefix("verified-ayahs-").toIntOrNull()
        if (threshold != null) {
            RewardCard(
                symbol = "🌟",
                title = pluralStringResource(R.plurals.f_earned_milestone, threshold, threshold),
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
    }
    state.rewards?.takeIf { it.scope.childId.toString() == state.selectedChildId &&
        it.scope.securityEpoch == state.securityEpoch }?.let { rewards ->
        item { ChildRewardsPanel(rewards.copy(busy = state.busy), actions) }
    }
}

@Composable
private fun BagPage(state: AppState, actions: AppActions) {
    val sourceLinks = rememberSourceLinkOpener(state.selectedChildId, state.securityEpoch, state.displayLanguage)
    Page {
        state.gardenMap?.takeIf { it.childId.toString() == state.selectedChildId }?.let { overview ->
            item { GardenCollectionPanel(overview) }
        }
        item { CurrentChildGardenMilestones(state) }
        state.gardenCustomization?.let { customization -> item {
            GardenCustomizationPanel(customization, state.securityEpoch, actions::chooseGardenCustomization,
                enabled = !state.busy, avatarRef = state.selectedConfiguration?.settings?.avatarRef,
                avatarChildId = state.child?.id?.let(ChildId::parse),
                showAvatarPreview = !state.readingPreferences.focusMode)
        } }
        state.rewards?.takeIf { it.scope.childId.toString() == state.selectedChildId &&
            it.scope.securityEpoch == state.securityEpoch }?.let { rewards ->
            item { ChildRewardsPanel(rewards.copy(busy = state.busy), actions) }
        }
        item { Panel(R.string.f_bag_title, R.string.f_privacy_body) }
        item { Panel(R.string.f_text_source_title, R.string.f_text_source_body) }
        item { Text(stringResource(R.string.f_tanzil_link)); Text(stringResource(R.string.f_tanzil_license))
            TextButton({ sourceLinks.open("https://tanzil.net") }, Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.f_visit_tanzil))
            } }
        item { Panel(R.string.f_content_scope_title, R.string.f_content_scope_body) }
        item { Panel(R.string.f_audio_source_title, R.string.f_audio_source_body)
            state.audio.reciterName?.let { Text(stringResource(R.string.f_audio_reciter, it)) }
            state.audio.rewaya?.let { Text(it) }
            TextButton({ sourceLinks.open("https://www.mp3quran.net") }, Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.f_visit_audio_source))
            } }
        item { SourceLinkFallback(sourceLinks) }
    }
}

@Composable
private fun AudioControls(state: AppState, actions: AppActions, key: AyahKey) {
    val audio = state.audio
    val phase = if (audio.key == key) audio.phase else AudioPlaybackPhase.STOPPED
    if (audio.availability != AudioAvailability.AVAILABLE) {
        Text(stringResource(if (audio.availability == AudioAvailability.LOADING) R.string.f_audio_preparing else R.string.f_audio_unavailable))
        return
    }
    val active = phase == AudioPlaybackPhase.PLAYING || phase == AudioPlaybackPhase.BUFFERING
    GardenCard(tone = GardenCardTone.SKY) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DecorativeBadge("🎧", QgPalette.SkySoft, QgPalette.SkyBorder, size = 38.dp, fontSizeSp = 18)
                Column(Modifier.weight(1f)) {
                    audio.reciterName?.let { Text(stringResource(R.string.f_audio_reciter, it), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall) }
                    Text(stringResource(R.string.f_audio_network), style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(stringResource(when (phase) {
                AudioPlaybackPhase.BUFFERING -> R.string.f_audio_buffering; AudioPlaybackPhase.PLAYING -> R.string.f_audio_playing
                AudioPlaybackPhase.PAUSED -> R.string.f_audio_paused; AudioPlaybackPhase.ENDED -> R.string.f_audio_ended
                AudioPlaybackPhase.ERROR -> if (audio.error == AudioPlaybackError.NETWORK_REQUIRED) R.string.f_audio_offline else R.string.f_audio_error
                AudioPlaybackPhase.STOPPED -> R.string.f_audio_ready
            }), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = QgPalette.EmeraldDeep)
            Action(stringResource(if (active) R.string.f_audio_pause else R.string.f_audio_play), !state.busy) {
                if (active) actions.pauseAudio() else actions.playAudio(key)
            }
        }
    }
}

@Composable
private fun Notice(notice: UiNotice, actions: AppActions) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(notice.title()), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton(actions::dismissNotice, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.f_dismiss)) }
    }
}

@Composable
private fun date(instant: Instant): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    .withLocale(LocalConfiguration.current.locales[0]).withZone(ZoneId.systemDefault()).format(instant)

private fun ChildTab.title() = when (this) {
    ChildTab.GARDEN -> R.string.f_tab_garden; ChildTab.LEARN -> R.string.f_tab_learn
    ChildTab.REVIEW -> R.string.f_tab_review; ChildTab.ACHIEVEMENTS -> R.string.f_tab_achievements; ChildTab.BAG -> R.string.f_tab_bag
}
private fun ChildTab.icon() = when (this) {
    ChildTab.GARDEN -> R.string.f_icon_garden; ChildTab.LEARN -> R.string.f_icon_learn
    ChildTab.REVIEW -> R.string.f_icon_review; ChildTab.ACHIEVEMENTS -> R.string.f_icon_achievements; ChildTab.BAG -> R.string.f_icon_bag
}
private fun AgeBand.title() = when (this) {
    AgeBand.AGES_4_TO_6 -> R.string.f_age_4_6; AgeBand.AGES_7_TO_9 -> R.string.f_age_7_9
    AgeBand.AGES_10_TO_12 -> R.string.f_age_10_12; AgeBand.AGES_13_AND_UP -> R.string.f_age_13
}
private fun UiNotice.title() = when (this) {
    UiNotice.INVALID_PIN -> R.string.f_notice_invalid_pin; UiNotice.PIN_MISMATCH -> R.string.f_notice_pin_mismatch
    UiNotice.WRONG_PIN -> R.string.f_notice_wrong_pin; UiNotice.PIN_LOCKED -> R.string.f_notice_pin_locked
    UiNotice.INVALID_PROFILE -> R.string.f_notice_invalid_profile; UiNotice.STORAGE_ERROR -> R.string.f_notice_storage_error
    UiNotice.SOURCE_ERROR -> R.string.f_notice_source_error; UiNotice.SAVED -> R.string.f_notice_saved
    UiNotice.COMPLETED -> R.string.f_notice_completed; UiNotice.REVIEW_FAILED -> R.string.f_notice_review_failed
    UiNotice.SESSION_IN_PROGRESS -> R.string.f_notice_session_in_progress
    UiNotice.PARENT_ACCESS_EXPIRED -> R.string.x_parent_access_expired
    UiNotice.PASSAGE_SAVED -> R.string.passage_saved
    UiNotice.PASSAGE_NEEDS_PRACTICE -> R.string.passage_failure_saved
    UiNotice.REWARD_UNAVAILABLE -> R.string.rewards_unavailable
    UiNotice.CUSTOMIZATION_UNAVAILABLE -> R.string.garden_customization_save_unavailable
    UiNotice.CHALLENGE_UNAVAILABLE -> R.string.challenge_unavailable
    UiNotice.CHALLENGE_SHARING_DEFERRED -> R.string.challenge_sharing_deferred
}
private fun QgmmStep.title() = when (this) {
    QgmmStep.WHY -> R.string.f_step_why; QgmmStep.LISTEN -> R.string.f_step_listen; QgmmStep.SEE -> R.string.f_step_see
    QgmmStep.UNDERSTAND -> R.string.f_step_understand; QgmmStep.REPEAT -> R.string.f_step_repeat
    QgmmStep.PRACTICE -> R.string.f_step_practice; QgmmStep.RECALL -> R.string.f_step_recall
    QgmmStep.CONNECT -> R.string.f_step_connect; QgmmStep.VERIFY -> R.string.f_step_verify; QgmmStep.COMPLETE -> R.string.f_step_complete
}
private fun QgmmStep.body() = when (this) {
    QgmmStep.WHY -> R.string.f_why_body; QgmmStep.LISTEN -> R.string.f_listen_body; QgmmStep.SEE -> R.string.f_see_body
    QgmmStep.UNDERSTAND -> R.string.f_understand_body; QgmmStep.REPEAT -> R.string.f_repeat_body
    QgmmStep.PRACTICE -> R.string.f_practice_body; QgmmStep.RECALL -> R.string.f_recall_body
    QgmmStep.CONNECT -> R.string.f_connect_body; QgmmStep.VERIFY -> R.string.f_verify_body; QgmmStep.COMPLETE -> R.string.f_complete_body
}
