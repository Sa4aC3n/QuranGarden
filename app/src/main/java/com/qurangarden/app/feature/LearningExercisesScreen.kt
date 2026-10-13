package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.app.ui.LocalQuranTypography
import com.qurangarden.core.learning.LearningExerciseAction
import com.qurangarden.core.learning.LearningExerciseKind
import com.qurangarden.core.learning.LearningExercisePreparation
import com.qurangarden.core.learning.LearningExerciseResult
import com.qurangarden.core.learning.LearningExerciseSession
import com.qurangarden.core.learning.LearningExerciseStatus
import com.qurangarden.core.learning.LearningExerciseTarget
import com.qurangarden.core.learning.LearningExerciseUnavailableReason
import com.qurangarden.core.learning.LearningExercises
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant

/**
 * Practice only. The owner must discard this target on child changes/background/restore and guard
 * result persistence by its child/session identity. Audio callbacks request the actual audio engine;
 * tapping Play is never represented as completed listening, memorization or recitation evidence.
 */
@Composable
fun LearningExercisesScreen(
    target: LearningExerciseTarget,
    catalog: QuranCatalog,
    ageBand: AgeBand,
    busy: Boolean = false,
    canPlayAudio: Boolean = true,
    onPlay: (AyahKey) -> Unit,
    onClose: () -> Unit,
    onResult: (LearningExerciseResult) -> Unit,
) {
    val preparation = remember(target, catalog, ageBand) { LearningExercises.prepare(target, catalog, ageBand) }
    var session by remember(preparation) {
        mutableStateOf((preparation as? LearningExercisePreparation.Ready)?.session)
    }
    val resultCallback by rememberUpdatedState(onResult)
    val result = session?.result
    LaunchedEffect(target.exerciseId, result) { result?.let(resultCallback) }

    fun dispatch(action: LearningExerciseAction) {
        if (!busy) session = session?.dispatch(target.childId, target.exerciseId, action)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(target.kind.exerciseTitle()), style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.exercise_practice_only))

        if (preparation is LearningExercisePreparation.Unavailable) {
            Text(stringResource(preparation.reason.exerciseReason()))
        } else session?.let { current ->
            val challenge = current.challenge
            val active = current.status == LearningExerciseStatus.ACTIVE && !busy
            Text(stringResource(R.string.exercise_ayah_reference, target.ayah.surah, target.ayah.ayah))
            if (current.assisted) Text(stringResource(R.string.exercise_assistance_used))

            if (current.status == LearningExerciseStatus.COMPLETE) {
                Text(stringResource(R.string.exercise_finished), style = MaterialTheme.typography.titleLarge)
                current.result?.let { completed ->
                    Text(stringResource(R.string.exercise_score, completed.correctItems, completed.totalItems))
                    if (completed.selfReported) Text(stringResource(R.string.exercise_self_reported))
                    Text(stringResource(R.string.exercise_completion_hint))
                }
            } else when (target.kind) {
                LearningExerciseKind.PROGRESSIVE_HIDE -> {
                    Text(stringResource(R.string.exercise_hide_instruction))
                    MaskedExerciseText(current)
                    ExerciseButton(stringResource(R.string.exercise_hide_more), active &&
                        current.hiddenWordCount < challenge.words.size) {
                        dispatch(LearningExerciseAction.HideMoreWords)
                    }
                    Text(stringResource(R.string.exercise_hidden_count, current.hiddenWordCount, challenge.words.size))
                    if (current.hiddenWordCount == challenge.words.size && !current.helpVisible) {
                        ExerciseButton(stringResource(R.string.exercise_self_success), active) {
                            dispatch(LearningExerciseAction.SelfAssess(true, exerciseTime()))
                        }
                        ExerciseButton(stringResource(R.string.exercise_self_try_again), active) {
                            dispatch(LearningExerciseAction.SelfAssess(false, exerciseTime()))
                        }
                    }
                }
                LearningExerciseKind.COMPLETE_AYAH -> {
                    Text(stringResource(R.string.exercise_complete_instruction))
                    MaskedExerciseText(current)
                    ExerciseChoices(current, active) { dispatch(LearningExerciseAction.SelectChoice(it)) }
                    ExerciseButton(stringResource(R.string.exercise_check), active && current.selectedChoiceId != null) {
                        dispatch(LearningExerciseAction.Submit(exerciseTime()))
                    }
                }
                LearningExerciseKind.NEXT_AYAH -> {
                    Text(stringResource(R.string.exercise_next_instruction))
                    ExerciseQuranText(challenge.originalText)
                    ExerciseChoices(current, active) { dispatch(LearningExerciseAction.SelectChoice(it)) }
                    ExerciseButton(stringResource(R.string.exercise_check), active && current.selectedChoiceId != null) {
                        dispatch(LearningExerciseAction.Submit(exerciseTime()))
                    }
                    if (current.helpVisible) challenge.answerText?.let { ExerciseQuranText(it) }
                }
                LearningExerciseKind.ARRANGE_AYAHS -> {
                    Text(stringResource(R.string.exercise_order_instruction))
                    current.ordering.forEachIndexed { index, key ->
                        Text(stringResource(R.string.exercise_order_position, index + 1))
                        challenge.choices.firstOrNull { it.sourceAyah == key }?.let { ExerciseQuranText(it.text) }
                    }
                    challenge.choices.filter { it.sourceAyah !in current.ordering }.forEach { choice ->
                        OutlinedButton({ dispatch(LearningExerciseAction.AppendAyah(choice.sourceAyah)) },
                            Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = active) {
                            Text(choice.text, style = LocalQuranTypography.current, textAlign = TextAlign.Right)
                        }
                    }
                    ExerciseButton(stringResource(R.string.exercise_undo), active && current.ordering.isNotEmpty()) {
                        dispatch(LearningExerciseAction.UndoLastAyah)
                    }
                    ExerciseButton(stringResource(R.string.exercise_check), active &&
                        current.ordering.size == challenge.correctOrder.size) {
                        dispatch(LearningExerciseAction.Submit(exerciseTime()))
                    }
                    if (current.helpVisible) {
                        Text(stringResource(R.string.exercise_order_help))
                        challenge.correctOrder.forEach { key -> catalog.verse(key)?.let { ExerciseQuranText(it.arabic) } }
                    }
                }
                LearningExerciseKind.AUDIO_MATCH -> {
                    Text(stringResource(R.string.exercise_audio_instruction))
                    ExerciseButton(stringResource(R.string.exercise_play), active && canPlayAudio) {
                        challenge.audioAyah?.let { key ->
                            dispatch(LearningExerciseAction.RequestAudio)
                            onPlay(key)
                        }
                    }
                    if (!canPlayAudio) Text(stringResource(R.string.exercise_audio_unavailable))
                    ExerciseChoices(current, active && current.audioRequested) {
                        dispatch(LearningExerciseAction.SelectChoice(it))
                    }
                    ExerciseButton(stringResource(R.string.exercise_check), active &&
                        current.audioRequested && current.selectedChoiceId != null) {
                        dispatch(LearningExerciseAction.Submit(exerciseTime()))
                    }
                    if (current.helpVisible) challenge.answerText?.let { ExerciseQuranText(it) }
                }
            }

            if (active) {
                ExerciseButton(stringResource(if (current.helpVisible) R.string.exercise_hide_help else R.string.exercise_show_help), true) {
                    dispatch(if (current.helpVisible) LearningExerciseAction.HideHelp else LearningExerciseAction.ShowHelp)
                }
            }
        }

        // Closing revokes the owner's transaction guard even while result persistence is busy.
        ExerciseButton(stringResource(R.string.exercise_close), true) {
            dispatch(LearningExerciseAction.Cancel)
            onClose()
        }
    }
}

@Composable
private fun MaskedExerciseText(session: LearningExerciseSession) {
    val challenge = session.challenge
    val hidden = session.hiddenWordIndices
    val maskColor = MaterialTheme.colorScheme.secondaryContainer
    val hiddenLabel = stringResource(R.string.exercise_hidden_word)
    val original = challenge.originalText
    val masked = buildAnnotatedString {
        append(original)
        challenge.words.filter { it.index in hidden }.forEach {
            addStyle(SpanStyle(color = Color.Transparent, background = maskColor), it.start, it.endExclusive)
        }
    }
    val accessible = buildString {
        var cursor = 0
        challenge.words.forEach { word ->
            append(original.substring(cursor, word.start))
            append(if (word.index in hidden) hiddenLabel else word.text)
            cursor = word.endExclusive
        }
        append(original.substring(cursor))
    }
    Card(Modifier.fillMaxWidth()) {
        Text(masked, style = LocalQuranTypography.current, textAlign = TextAlign.Right,
            modifier = Modifier.fillMaxWidth().padding(16.dp).clearAndSetSemantics { contentDescription = accessible })
    }
}

@Composable
private fun ExerciseChoices(session: LearningExerciseSession, enabled: Boolean, onSelect: (String) -> Unit) {
    session.challenge.choices.forEach { choice ->
        val selected = choice.id == session.selectedChoiceId
        if (selected) {
            Button({ onSelect(choice.id) }, Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { this.selected = true }, enabled = enabled) {
                Text(choice.text, style = LocalQuranTypography.current, textAlign = TextAlign.Right)
            }
        } else {
            OutlinedButton({ onSelect(choice.id) }, Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { this.selected = false }, enabled = enabled) {
                Text(choice.text, style = LocalQuranTypography.current, textAlign = TextAlign.Right)
            }
        }
    }
}

@Composable
private fun ExerciseQuranText(original: String) {
    Text(original, style = LocalQuranTypography.current, textAlign = TextAlign.Right, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun ExerciseButton(label: String, enabled: Boolean, action: () -> Unit) {
    OutlinedButton(action, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) { Text(label) }
}

private fun LearningExerciseKind.exerciseTitle(): Int = when (this) {
    LearningExerciseKind.PROGRESSIVE_HIDE -> R.string.exercise_title_hide
    LearningExerciseKind.COMPLETE_AYAH -> R.string.exercise_title_complete
    LearningExerciseKind.NEXT_AYAH -> R.string.exercise_title_next
    LearningExerciseKind.ARRANGE_AYAHS -> R.string.exercise_title_order
    LearningExerciseKind.AUDIO_MATCH -> R.string.exercise_title_audio
}

private fun LearningExerciseUnavailableReason.exerciseReason(): Int = when (this) {
    LearningExerciseUnavailableReason.MISSING_CANONICAL_AYAH -> R.string.exercise_missing_source
    LearningExerciseUnavailableReason.NO_NEXT_AYAH -> R.string.exercise_no_next
    LearningExerciseUnavailableReason.NO_WORDS -> R.string.exercise_no_words
    LearningExerciseUnavailableReason.INSUFFICIENT_DISTINCT_CHOICES -> R.string.exercise_no_choices
    LearningExerciseUnavailableReason.ORDERING_RANGE_TOO_LARGE -> R.string.exercise_range_too_large
    LearningExerciseUnavailableReason.AMBIGUOUS_ORDERING_TEXT -> R.string.exercise_order_ambiguous
}

private fun exerciseTime(): Instant = Instant.ofEpochMilli(System.currentTimeMillis())
