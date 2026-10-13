package com.qurangarden.app.feature

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.app.ui.LocalQuranTypography
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.quran.QuranCatalog

/** Hidden recall removes the Quran text from composition, including accessibility semantics. */
@Composable
fun PassageRecallScreen(draft: PassageRecallDraft, catalog: QuranCatalog?, busy: Boolean, actions: AppActions) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Text(stringResource(R.string.passage_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(draft.target.kind.titleResource()), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.passage_reference, draft.target.surah, draft.target.startAyah, draft.target.endAyah))
            Text(stringResource(R.string.passage_human_assessment))
        }
        if (draft.stage in setOf(PassageRecallStage.REHEARSE, PassageRecallStage.ASSISTED) && catalog != null) {
            item { Text(stringResource(if (draft.assisted) R.string.passage_help_used else R.string.passage_rehearse)) }
            items(draft.target.ayahs, key = { it.ayah }) { key ->
                catalog.verse(key)?.let { verse ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(stringResource(R.string.f_ayah_reference, key.surah, key.ayah))
                            Text(verse.arabic, style = LocalQuranTypography.current,
                                textAlign = TextAlign.Right, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        } else item {
            Card(Modifier.fillMaxWidth()) { Text(stringResource(R.string.passage_hidden), Modifier.padding(20.dp)) }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (draft.stage) {
                    PassageRecallStage.REHEARSE -> Button({ actions.hidePassageText(draft.eventId) },
                        Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy && catalog != null) {
                        Text(stringResource(R.string.passage_hide_start))
                    }
                    PassageRecallStage.HIDDEN -> {
                        Button({ actions.assessPassage(draft.eventId, true) },
                            Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy) {
                            Text(stringResource(R.string.passage_success))
                        }
                        OutlinedButton({ actions.revealPassageHelp(draft.eventId) },
                            Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy) {
                            Text(stringResource(R.string.passage_reveal_help))
                        }
                    }
                    PassageRecallStage.ASSISTED -> Unit
                    PassageRecallStage.AWAITING_PARENT -> Text(stringResource(R.string.passage_waiting_parent))
                }
                if (draft.stage in setOf(PassageRecallStage.HIDDEN, PassageRecallStage.ASSISTED)) {
                    OutlinedButton({ actions.assessPassage(draft.eventId, false) },
                        Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy) {
                        Text(stringResource(R.string.passage_needs_practice))
                    }
                    TextButton({ actions.restartPassage(draft.eventId) },
                        Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy) {
                        Text(stringResource(R.string.passage_restart))
                    }
                }
                TextButton({ actions.cancelPassage(draft.eventId) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.f_cancel))
                }
            }
        }
    }
}

@Composable
fun PassageRangeDialog(surah: Int, catalog: QuranCatalog, busy: Boolean,
    onStart: (PassageRecallTarget) -> Unit, onDismiss: () -> Unit) {
    var kind by remember(surah) { mutableStateOf(PassageRecallKind.CONTINUOUS) }
    var start by remember(surah) { mutableStateOf("1") }
    var end by remember(surah) { mutableStateOf("2") }
    var anchor by remember(surah) { mutableStateOf("2") }
    val target = remember(surah, catalog, kind, start, end, anchor) {
        passagePickerTarget(kind, surah, start, end, anchor, catalog)
    }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.passage_choose)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.passage_choose_body))
                PassageRecallKind.entries.forEach { option ->
                    val label = stringResource(option.titleResource())
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(kind == option, { kind = option }, enabled = !busy,
                            modifier = Modifier.size(56.dp).semantics { contentDescription = label })
                        Text(label, Modifier.weight(1f))
                    }
                }
                if (kind == PassageRecallKind.CONTINUOUS || kind == PassageRecallKind.RANGE_START_TO_CURRENT) {
                    PassageNumberInput(start, R.string.passage_start_ayah, !busy) { start = it }
                }
                if (kind == PassageRecallKind.CONTINUOUS) {
                    PassageNumberInput(end, R.string.passage_end_ayah, !busy) { end = it }
                } else PassageNumberInput(anchor, R.string.passage_current_ayah, !busy) { anchor = it }
                if (target != null) Text(stringResource(R.string.passage_reference,
                    target.surah, target.startAyah, target.endAyah))
                else Text(stringResource(R.string.passage_invalid_range), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton({ target?.let(onStart) }, Modifier.heightIn(min = 56.dp),
            enabled = !busy && target != null) { Text(stringResource(R.string.passage_prepare)) } },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.f_cancel)) } })
}

@Composable
private fun PassageNumberInput(value: String, label: Int, enabled: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 3 && it.all { char -> char in '0'..'9' }) onChange(it) },
        Modifier.fillMaxWidth(), label = { Text(stringResource(label)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = enabled)
}

/** Range selection uses canonical bounds; invalid adjacent directions are unavailable. */
internal fun passagePickerTarget(kind: PassageRecallKind, surah: Int, start: String, end: String,
    anchor: String, catalog: QuranCatalog): PassageRecallTarget? = try {
    val focus = anchor.toIntOrNull()
    val target = when (kind) {
        PassageRecallKind.CONTINUOUS -> PassageRecallTarget(kind, surah,
            start.toInt(), end.toInt(), end.toInt())
        PassageRecallKind.PREVIOUS_TO_CURRENT -> PassageRecallTarget(kind, surah,
            requireNotNull(focus) - 1, focus, focus)
        PassageRecallKind.CURRENT_TO_NEXT -> PassageRecallTarget(kind, surah,
            requireNotNull(focus), focus + 1, focus)
        PassageRecallKind.RANGE_START_TO_CURRENT -> PassageRecallTarget(kind, surah,
            start.toInt(), requireNotNull(focus), focus)
    }
    target.validateAgainst(catalog)
} catch (_: IllegalArgumentException) { null }

internal fun PassageRecallKind.titleResource(): Int = when (this) {
    PassageRecallKind.CONTINUOUS -> R.string.passage_continuous
    PassageRecallKind.PREVIOUS_TO_CURRENT -> R.string.passage_previous_current
    PassageRecallKind.CURRENT_TO_NEXT -> R.string.passage_current_next
    PassageRecallKind.RANGE_START_TO_CURRENT -> R.string.passage_start_current
}
