package com.qurangarden.app.feature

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
import androidx.compose.ui.platform.LocalUriHandler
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
import com.qurangarden.app.R
import com.qurangarden.app.data.ChildRecord
import com.qurangarden.app.ui.LocalQuranTypography
import com.qurangarden.app.quran.AudioAvailability
import com.qurangarden.app.quran.AudioPlaybackError
import com.qurangarden.app.quran.AudioPlaybackPhase
import com.qurangarden.core.learning.QgmmStep
import com.qurangarden.core.learning.ReviewPriority
import com.qurangarden.core.learning.ReviewRecommendation
import com.qurangarden.core.learning.ReviewTiming
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.quran.QuranVerse
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Presentation only: source text, authorization, progress and scheduling live behind AppActions. */
@Composable
fun AppScreen(state: AppState, actions: AppActions) {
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
            Page { item { Panel(R.string.f_storage_title, R.string.f_storage_body) } }
        }
        return
    }
    Scaffold(
        topBar = { Header(state, actions) },
        bottomBar = {
            if (state.child != null && !state.parentOpen && !state.settingsOpen && !state.sessionVisible &&
                state.content.companion == null && state.content.guidedAudio == null) {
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
                    !state.pinReady -> Page { item { PinSetup(state, actions) } }
                    state.settingsOpen -> Box(Modifier.fillMaxSize().padding(20.dp)) {
                        ReadingSettingsScreen(state.readingPreferences, state.language,
                            actions::updateReadingPreferences, actions::goBack, state.busy,
                            previewAyahText = if (state.session?.step in setOf(QgmmStep.RECALL.name, QgmmStep.CONNECT.name)) null
                                else state.catalog?.verse(AyahKey(1, 1))?.arabic)
                    }
                    state.parentOpen -> ParentPage(state, actions)
                    state.profiles.isEmpty() -> Page { item {
                        Panel(R.string.f_profile_title, R.string.f_profile_body)
                        Action(stringResource(R.string.f_unlock), !state.busy, actions::openParent)
                    } }
                    state.content.guidedAudio != null -> GuidedAudioPanel(checkNotNull(state.content.guidedAudio), actions)
                    state.content.companion != null -> CompanionPage(state, actions)
                    state.session != null && state.sessionVisible -> SessionPage(state, actions)
                    state.child == null -> Page { items(state.profiles, key = { it.id }) { child ->
                        Action(stringResource(R.string.f_open_child, child.name), !state.busy) { actions.selectChild(child.id) }
                    } }
                    else -> when (state.tab) {
                        ChildTab.GARDEN -> GardenPage(state, actions)
                        ChildTab.LEARN -> LearnPage(state, actions)
                        ChildTab.REVIEW -> ReviewPage(state, actions)
                        ChildTab.ACHIEVEMENTS -> AchievementsPage(state)
                        ChildTab.BAG -> BagPage(state)
                    }
                }
            }
        }
    }
    if (state.gateAction != null) ParentGate(state, actions)
    state.profileEdit?.takeIf { state.parentOpen && it.securityEpoch == state.securityEpoch }?.let { request ->
        state.profiles.firstOrNull { it.id == request.childId }?.let { child ->
            EditChildProfileDialog(child, request, state.busy, actions)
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(state.language == "ar", { actions.setLanguage("ar") },
                    label = { Text(stringResource(R.string.f_arabic)) }, modifier = Modifier.heightIn(min = 56.dp), enabled = !state.busy)
                FilterChip(state.language == "en", { actions.setLanguage("en") },
                    label = { Text(stringResource(R.string.f_english)) }, modifier = Modifier.heightIn(min = 56.dp), enabled = !state.busy)
            }
            Row(Modifier.fillMaxWidth()) {
                TextButton(actions::openReadingSettings, enabled = !state.busy && state.gateAction == null &&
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
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 680.dp).fillMaxWidth(), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineSmall,
    fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })

@Composable
private fun Panel(title: Int, body: Int) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Title(stringResource(title)); Text(stringResource(body), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) { Text(label, textAlign = TextAlign.Center) }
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
    }
}

@Composable
private fun ChildForm(busy: Boolean, actions: AppActions) {
    var alias by remember { mutableStateOf("") }
    var age by remember { mutableStateOf(AgeBand.AGES_7_TO_9) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title(stringResource(R.string.f_profile_title))
        Text(stringResource(R.string.f_profile_body))
        OutlinedTextField(alias, { if (it.length <= 40) alias = it }, label = { Text(stringResource(R.string.f_alias)) },
            singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !busy)
        Text(stringResource(R.string.f_age), style = MaterialTheme.typography.titleMedium)
        AgeBand.entries.forEach { band ->
            FilterChip(age == band, { age = band }, label = { Text(stringResource(band.title())) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy)
        }
        Action(stringResource(R.string.f_add_child), !busy && alias.isNotBlank() && !alias.trim().any(Char::isISOControl)) {
            actions.addChild(alias.trim(), age); alias = ""
        }
    }
}

@Composable
private fun ParentGate(state: AppState, actions: AppActions) {
    var pin by remember(state.gateAction, state.securityEpoch) { mutableStateOf("") }
    var checked by remember(state.gateAction, state.securityEpoch) { mutableStateOf(false) }
    val verify = state.gateAction == GateAction.VERIFY_SESSION
    val checkLabel = stringResource(R.string.f_parent_checked)
    AlertDialog(onDismissRequest = actions::closeGate, title = { Text(stringResource(R.string.f_parent_gate)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (verify) R.string.f_verify_parent_body else R.string.f_parent_gate_body))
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
    }
    items(state.profiles, key = { it.id }) { child ->
        Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Title(child.name); Text(stringResource(child.ageBand.title()))
            OutlinedButton({ actions.requestEditChild(child.id) }, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.p_edit_profile))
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
    item { ChildForm(state.busy, actions) }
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
private fun EditChildProfileDialog(child: ChildRecord, request: ChildProfileEditRequest,
    busy: Boolean, actions: AppActions) {
    var alias by remember(request.requestId) { mutableStateOf(child.name) }
    var age by remember(request.requestId) { mutableStateOf(child.ageBand) }
    val validAlias = alias.trim().isNotEmpty() && alias.trim().length <= 40 && !alias.trim().any(Char::isISOControl)
    val changed = alias.trim() != child.name || age != child.ageBand
    AlertDialog(onDismissRequest = { actions.cancelEditChild(request.requestId) },
        title = { Text(stringResource(R.string.p_edit_profile_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.p_edit_profile_body))
                OutlinedTextField(alias, { if (it.length <= 40) alias = it },
                    label = { Text(stringResource(R.string.f_alias)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !busy,
                    isError = !validAlias,
                    supportingText = { Text(stringResource(R.string.p_alias_guidance)) })
                Text(stringResource(R.string.f_age), style = MaterialTheme.typography.titleMedium)
                AgeBand.entries.forEach { band ->
                    FilterChip(age == band, { age = band }, label = { Text(stringResource(band.title())) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { actions.saveChildProfile(child.id, alias, age, request.securityEpoch, request.requestId) },
                enabled = !busy && validAlias && changed, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.p_save_profile))
            }
        },
        dismissButton = {
            TextButton(onClick = { actions.cancelEditChild(request.requestId) }, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.f_cancel))
            }
        })
}

@Composable
private fun GardenPage(state: AppState, actions: AppActions) {
    Page {
    item {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (!state.readingPreferences.focusMode) Image(painterResource(R.drawable.ic_garden), null,
                    Modifier.size(88.dp).align(Alignment.CenterHorizontally))
                Title(stringResource(R.string.f_garden_welcome, state.child?.name.orEmpty()))
                Text(stringResource(R.string.f_garden_body))
                Text(pluralStringResource(R.plurals.f_garden_progress, state.progress.size, state.progress.size,
                    state.progress.count { it.status == MemorizationStatus.STABLE || it.status == MemorizationStatus.MASTERED }))
                Text(stringResource(R.string.f_daily_plan, state.child?.dailyAyahs ?: 1))
                state.session?.let { saved ->
                    Text(stringResource(R.string.f_saved_step, stringResource(QgmmStep.valueOf(saved.step).title())))
                    Action(stringResource(R.string.f_resume_session), !state.busy, actions::resumeSession)
                }
                Action(stringResource(R.string.f_choose_lesson), !state.busy) { actions.selectTab(ChildTab.LEARN) }
                Action(stringResource(R.string.f_open_reviews), !state.busy) { actions.selectTab(ChildTab.REVIEW) }
            }
        }
    }
    item {
        JourneysPanel(state.content.journeys, actions::openJourney, actions::runJourneyStep, actions::openCompanion)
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
    val uriHandler = LocalUriHandler.current
    var confirmed by remember(review.id, review.securityEpoch) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = actions::closeJourneyMeanings,
        title = { Text(stringResource(R.string.x_meaning_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.x_journey_meanings_review))
                review.meanings.forEach { meaning ->
                    MeaningsPanel(meaning, actions::reloadMeanings) { uriHandler.openUri(it) }
                }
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
private fun LearnPage(state: AppState, actions: AppActions) {
    var meaningKey by remember(state.selectedSurah, state.selectedChildId, state.language) { mutableStateOf<AyahKey?>(null) }
    Page {
        val catalog = state.catalog
        if (catalog == null) { item { Panel(R.string.f_source_unavailable_title, R.string.f_source_unavailable_body) }; return@Page }
        val selected = state.selectedSurah?.let(catalog::surah)
        if (selected == null) {
            item { Title(stringResource(R.string.f_learn_title)); Text(stringResource(R.string.f_learn_body)) }
            items(catalog.surahs, key = { it.number }) { surah ->
                OutlinedButton({ actions.openSurah(surah.number) }, enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(if (state.language == "ar") surah.nameAr else surah.nameEn, style = MaterialTheme.typography.titleMedium)
                        Text(pluralStringResource(R.plurals.f_surah_count, surah.ayahCount, surah.number, surah.ayahCount))
                    }
                }
            }
        } else {
            item { Title(if (state.language == "ar") selected.nameAr else selected.nameEn)
                Action(stringResource(R.string.f_all_surahs)) { actions.goBack() } }
            items(catalog.verses(selected.number), key = { it.key.ayah }) { verse ->
                VerseCard(verse)
                Action(stringResource(R.string.f_learn_ayah, verse.key.ayah), !state.busy) { actions.startSession(verse.key) }
                OutlinedButton({ actions.openGuidedAudio(verse.key) },
                    Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !state.busy) {
                    Text(stringResource(R.string.g_audio_open))
                }
                OutlinedButton({ actions.showMeaning(verse.key); meaningKey = verse.key },
                    Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !state.busy) {
                    Text(stringResource(R.string.x_read_source_meaning))
                }
            }
        }
    }
    meaningKey?.let { key -> SourceMeaningDialog(key, state, actions) { meaningKey = null } }
}

@Composable
private fun SourceMeaningDialog(key: AyahKey, state: AppState, actions: AppActions, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val source = state.content.meaning
    val model = if (source.key == key || source.availability != MeaningPanelAvailability.AVAILABLE) source
        else MeaningPanelModel(availability = MeaningPanelAvailability.LOADING, key = key)
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.f_ayah_reference, key.surah, key.ayah)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            MeaningsPanel(model, actions::reloadMeanings) { uriHandler.openUri(it) }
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
            actions::selectCompanionAyah, actions::setCompanionRepeatCount, actions::closeCompanion)
    } }
}

@Composable
private fun VerseCard(verse: QuranVerse) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.f_ayah_reference, verse.key.surah, verse.key.ayah), style = MaterialTheme.typography.labelLarge)
            Text(verse.arabic, style = LocalQuranTypography.current,
                textAlign = TextAlign.Right, modifier = Modifier.fillMaxWidth())
        }
    }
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
    val uriHandler = LocalUriHandler.current
    LaunchedEffect(session.childId, sourceKey, step, state.language) {
        if (step == QgmmStep.UNDERSTAND) actions.showMeaning(sourceKey)
    }
    val revealed = session.textRevealed
    val adjacent = if (session.rangeStart > 1) state.catalog.verse(AyahKey(session.surah, session.rangeStart - 1))
        else state.catalog.verses(session.surah).firstOrNull { it.key.ayah == session.rangeEnd + 1 }
    Page {
        item {
            Title(stringResource(step.title()))
            Text(stringResource(R.string.f_session_reference, session.surah, session.rangeStart, session.rangeEnd))
            Text(stringResource(step.body()))
            Text(stringResource(R.string.f_self_assessment), style = MaterialTheme.typography.bodySmall)
        }
        if (step != QgmmStep.COMPLETE) {
            if (step == QgmmStep.UNDERSTAND) item {
                val meaning = state.content.meaning
                val model = if (meaning.key == sourceKey || meaning.availability != MeaningPanelAvailability.AVAILABLE) meaning
                    else MeaningPanelModel(availability = MeaningPanelAvailability.LOADING, key = sourceKey)
                MeaningsPanel(model, actions::reloadMeanings) { uriHandler.openUri(it) }
            }
            if (step == QgmmStep.LISTEN || step == QgmmStep.SEE) item {
                AudioControls(state, actions, AyahKey(session.surah, session.rangeStart))
            }
            if (step in setOf(QgmmStep.LISTEN, QgmmStep.SEE, QgmmStep.REPEAT, QgmmStep.PRACTICE)) item {
                Action(stringResource(R.string.g_audio_open), !state.busy) { actions.openGuidedAudio(sourceKey) }
            }
            val hidden = step == QgmmStep.RECALL || step == QgmmStep.CONNECT
            if (!hidden || revealed) {
                val joining = step == QgmmStep.CONNECT || step == QgmmStep.PRACTICE
                if (joining && adjacent != null) item { Text(stringResource(R.string.f_joining_practice)) }
                if (joining && adjacent != null && adjacent.key.ayah < session.rangeStart) {
                    item { VerseCard(adjacent) }
                }
                items((session.rangeStart..session.rangeEnd).mapNotNull { state.catalog?.verse(AyahKey(session.surah, it)) }, key = { it.key.ayah }) {
                    VerseCard(it)
                }
                if (joining && adjacent != null && adjacent.key.ayah > session.rangeEnd) item { VerseCard(adjacent) }
            } else item { Panel(R.string.f_text_hidden_title, R.string.f_text_hidden_body) }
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
            Text(if (next != null) stringResource(R.string.f_review_scheduled, date(next)) else stringResource(R.string.f_saved_progress))
            Action(stringResource(R.string.f_finish_session), !state.busy, actions::finishSession)
        }
    }
}

@Composable
private fun ReviewPage(state: AppState, actions: AppActions) = Page {
    val review = state.review.takeIf { it.belongsTo(state.selectedChildId) }
    if (review == null) {
        item { Title(stringResource(R.string.f_review_title)); Text(stringResource(R.string.f_loading)) }
        return@Page
    }
    item { Title(stringResource(R.string.f_review_title)); Text(pluralStringResource(R.plurals.q_review_recommended,
        review.recommendations.size, review.recommendations.size)) }
    if (review.recommendations.isEmpty()) item { Panel(R.string.q_review_empty_title, R.string.q_review_empty_body) }
    items(review.recommendations, key = { "${it.progress.ayah.surah}:${it.progress.ayah.ayah}" }) { recommendation ->
        val progress = recommendation.progress
        Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.f_ayah_reference, progress.ayah.surah, progress.ayah.ayah))
            ReviewReasons(recommendation)
            Text(stringResource(R.string.f_recall_count, progress.successfulRecallCount))
            Action(stringResource(R.string.f_start_review), !state.busy && state.catalog != null) { actions.startSession(progress.ayah) }
        } }
    }
    review.nextScheduledAt?.let { next ->
        item { Text(stringResource(R.string.f_next_review, date(next))) }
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
private fun AchievementsPage(state: AppState) = Page {
    item { Panel(R.string.f_achievements_title, R.string.f_achievements_body) }
    val stable = state.progress.count { it.status == MemorizationStatus.STABLE || it.status == MemorizationStatus.MASTERED }
    item { Text(pluralStringResource(R.plurals.f_stable_count, stable, stable)) }
    if (state.gardenUnlocks.isEmpty()) item { Text(stringResource(R.string.f_no_achievements)) }
    items(state.gardenUnlocks.distinct()) { rule ->
        val threshold = rule.removePrefix("verified-ayahs-").toIntOrNull()
        if (threshold != null) Text(pluralStringResource(R.plurals.f_earned_milestone, threshold, threshold), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun BagPage(state: AppState) {
    val uriHandler = LocalUriHandler.current
    Page {
        item { Panel(R.string.f_bag_title, R.string.f_privacy_body) }
        item { Panel(R.string.f_text_source_title, R.string.f_text_source_body) }
        item { Text(stringResource(R.string.f_tanzil_link)); Text(stringResource(R.string.f_tanzil_license))
            TextButton({ uriHandler.openUri("https://tanzil.net") }, Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.f_visit_tanzil))
            } }
        item { Panel(R.string.f_content_scope_title, R.string.f_content_scope_body) }
        item { Panel(R.string.f_audio_source_title, R.string.f_audio_source_body)
            state.audio.reciterName?.let { Text(stringResource(R.string.f_audio_reciter, it)) }
            state.audio.rewaya?.let { Text(it) }
            TextButton({ uriHandler.openUri("https://www.mp3quran.net") }, Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.f_visit_audio_source))
            } }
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        audio.reciterName?.let { Text(stringResource(R.string.f_audio_reciter, it)) }
        Text(stringResource(R.string.f_audio_network))
        Text(stringResource(when (phase) {
            AudioPlaybackPhase.BUFFERING -> R.string.f_audio_buffering; AudioPlaybackPhase.PLAYING -> R.string.f_audio_playing
            AudioPlaybackPhase.PAUSED -> R.string.f_audio_paused; AudioPlaybackPhase.ENDED -> R.string.f_audio_ended
            AudioPlaybackPhase.ERROR -> if (audio.error == AudioPlaybackError.NETWORK_REQUIRED) R.string.f_audio_offline else R.string.f_audio_error
            AudioPlaybackPhase.STOPPED -> R.string.f_audio_ready
        }))
        Action(stringResource(if (active) R.string.f_audio_pause else R.string.f_audio_play), !state.busy) {
            if (active) actions.pauseAudio() else actions.playAudio(key)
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
