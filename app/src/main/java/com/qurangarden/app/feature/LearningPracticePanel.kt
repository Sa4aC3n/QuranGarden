package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.app.quran.AudioAvailability
import com.qurangarden.core.learning.LearningExerciseKind
import com.qurangarden.core.learning.LearningExercisePreparation
import com.qurangarden.core.learning.LearningExercises
import com.qurangarden.core.settings.LearningAgePolicy

@Composable
fun LearningPracticePanel(request: LearningPracticeRequest, state: AppState, actions: AppActions) {
    val catalog = state.catalog ?: return
    val target = request.target
    val requestId = request.requestId.toString()
    var expandedChoices by remember(request.requestId, request.securityEpoch, request.ageBand) {
        mutableStateOf(!LearningAgePolicy.forAge(request.ageBand).useSimpleChoices)
    }
    if (target != null) {
        Column(Modifier.fillMaxSize()) {
            if (request.saved) Text(stringResource(R.string.practice_saved),
                modifier = Modifier.fillMaxWidth().padding(16.dp))
            LearningExercisesScreen(target, catalog, request.ageBand, state.busy,
                canPlayAudio = state.audio.availability == AudioAvailability.AVAILABLE,
                onPlay = { actions.playExerciseAudio(requestId, it) },
                onClose = { actions.cancelExercise(requestId) }, onResult = actions::recordExerciseResult)
        }
    } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.practice_choose), style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.exercise_practice_only))
        Text(stringResource(R.string.exercise_ayah_reference, request.ayah.surah, request.ayah.ayah))
        Text(stringResource(if (LearningAgePolicy.forAge(request.ageBand).useSimpleChoices)
            R.string.age_learning_simple_instruction else R.string.age_learning_independent_instruction))
        LearningAgePolicy.practiceChoices(request.ageBand, expandedChoices).forEach { kind ->
            val available = remember(request, kind, catalog) { runCatching {
                val chosen = request.choose(kind, catalog)
                LearningExercises.prepare(checkNotNull(chosen.target), catalog, request.ageBand) is LearningExercisePreparation.Ready
            }.getOrDefault(false) }
            OutlinedButton({ actions.chooseExercise(requestId, kind) },
                Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = available && !state.busy) {
                Text(stringResource(kind.practiceTitle()))
            }
            if (!available) Text(stringResource(R.string.practice_unavailable),
                style = MaterialTheme.typography.bodySmall)
        }
        if (!expandedChoices) OutlinedButton({ expandedChoices = true },
            Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !state.busy) {
            Text(stringResource(R.string.age_learning_show_practice))
        }
        OutlinedButton({ actions.cancelExercise(requestId) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.exercise_close))
        }
    }
}

private fun LearningExerciseKind.practiceTitle(): Int = when (this) {
    LearningExerciseKind.PROGRESSIVE_HIDE -> R.string.exercise_title_hide
    LearningExerciseKind.COMPLETE_AYAH -> R.string.exercise_title_complete
    LearningExerciseKind.NEXT_AYAH -> R.string.exercise_title_next
    LearningExerciseKind.ARRANGE_AYAHS -> R.string.exercise_title_order
    LearningExerciseKind.AUDIO_MATCH -> R.string.exercise_title_audio
}
