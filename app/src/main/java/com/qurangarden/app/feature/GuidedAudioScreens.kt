package com.qurangarden.app.feature

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.app.ui.LocalQuranTypography
import com.qurangarden.core.audio.GuidedPlaybackPhase
import com.qurangarden.core.audio.GuidedPlaybackState
import com.qurangarden.core.audio.RepetitionMode
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.settings.LearningAgePolicy

data class GuidedAudioPanelModel(
    val playback: GuidedPlaybackState,
    val surahAyahCount: Int,
    val sourceText: String? = null,
    val canPlay: Boolean = false,
    val reciterName: String? = null,
    val buffering: Boolean = false,
    val downloaded: Boolean = false,
    val audioError: Boolean = false,
    val ageBand: AgeBand? = null,
    val childId: String? = null,
    val securityEpoch: Int = 0,
)

/** Inputs configure finite playback; none of these controls save learning events. */
@Composable
fun GuidedAudioPanel(model: GuidedAudioPanelModel, actions: ContentFeatureActions) {
    val playback = model.playback
    val settings = playback.settings
    var startText by remember(settings) { mutableStateOf(settings.targets.first().ayah.toString()) }
    var endText by remember(settings) { mutableStateOf(settings.targets.last().ayah.toString()) }
    var repeatsText by remember(settings) { mutableStateOf(settings.repeatCount.toString()) }
    var pauseText by remember(settings) { mutableStateOf((settings.pauseMillis / 1_000).toString()) }
    var mode by remember(settings) { mutableStateOf(settings.mode) }
    var rate by remember(settings) { mutableStateOf(settings.playbackRate) }
    var hideText by remember(settings) { mutableStateOf(settings.mode == RepetitionMode.CONSOLIDATION) }
    var expandedSettings by remember(model.childId, model.securityEpoch, model.ageBand) {
        mutableStateOf(LearningAgePolicy.initiallyExpandPlaybackSettings(model.ageBand))
    }
    val start = startText.toIntOrNull()
    val end = endText.toIntOrNull()
    val repeats = repeatsText.toIntOrNull()
    val pause = pauseText.toLongOrNull()
    val valid = start != null && end != null && start in 1..model.surahAyahCount &&
        end in start..model.surahAyahCount && repeats != null && repeats in 1..10 &&
        pause != null && pause in 0..15 && (mode != RepetitionMode.SINGLE_AYAH || start == end)
    val active = playback.phase in setOf(GuidedPlaybackPhase.PLAYING, GuidedPlaybackPhase.INTERVAL,
        GuidedPlaybackPhase.WAITING_FOR_CHILD)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.g_audio_title), style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.g_audio_no_credit))
        model.reciterName?.let { Text(stringResource(R.string.f_audio_reciter, it)) }
        Text(stringResource(R.string.f_ayah_reference, playback.currentAyah.surah, playback.currentAyah.ayah))
        Text(stringResource(R.string.g_audio_round, playback.repetitionIndex + 1, settings.repeatCount))
        key(model.childId, model.securityEpoch) {
            Text(stringResource(when (playback.phase) {
                GuidedPlaybackPhase.STOPPED -> R.string.g_audio_ready
                GuidedPlaybackPhase.PLAYING -> if (model.buffering) R.string.f_audio_buffering else R.string.f_audio_playing
                GuidedPlaybackPhase.INTERVAL -> R.string.g_audio_interval
                GuidedPlaybackPhase.WAITING_FOR_CHILD -> R.string.g_audio_child_prompt
                GuidedPlaybackPhase.PAUSED -> R.string.g_audio_paused
                GuidedPlaybackPhase.COMPLETE -> R.string.g_audio_complete
                GuidedPlaybackPhase.ERROR -> R.string.f_audio_error
            }), modifier = Modifier.semantics {
                // Do not speak over every ayah, interval or buffering transition.
                if (playback.phase in setOf(GuidedPlaybackPhase.WAITING_FOR_CHILD,
                        GuidedPlaybackPhase.PAUSED, GuidedPlaybackPhase.COMPLETE, GuidedPlaybackPhase.ERROR)) {
                    liveRegion = LiveRegionMode.Polite
                }
            })
        }
        if (!hideText) model.sourceText?.let { original ->
            Text(original, style = LocalQuranTypography.current,
                textAlign = TextAlign.Right, modifier = Modifier.fillMaxWidth())
        }
        TextButton({ hideText = !hideText }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(if (hideText) R.string.g_audio_show_text else R.string.g_audio_hide_text))
        }
        if (playback.phase == GuidedPlaybackPhase.WAITING_FOR_CHILD) {
            AudioAction(stringResource(R.string.g_audio_child_continue), true, actions::continueGuidedChild)
            AudioAction(stringResource(R.string.g_audio_child_replay), model.canPlay, actions::replayGuidedChild)
        }
        if (model.canPlay) {
            AudioAction(stringResource(if (active) R.string.g_audio_pause else R.string.g_audio_play), true) {
                if (active) actions.pauseGuidedAudio() else actions.playGuidedAudio()
            }
        } else Text(stringResource(R.string.f_audio_unavailable))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ actions.selectGuidedAyah(playback.ayahIndex - 1) },
                Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = playback.ayahIndex > 0) {
                Text(stringResource(R.string.x_companion_previous))
            }
            OutlinedButton({ actions.selectGuidedAyah(playback.ayahIndex + 1) },
                Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = playback.ayahIndex < settings.targets.lastIndex) {
                Text(stringResource(R.string.x_companion_next))
            }
        }
        if (model.downloaded) Text(stringResource(R.string.g_audio_downloaded))
        Text(stringResource(R.string.g_audio_offline_hint))
        HorizontalDivider()
        Text(stringResource(R.string.g_audio_settings), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() })
        if (!expandedSettings) {
            Text(stringResource(R.string.age_learning_playback_simple))
            AudioAction(stringResource(R.string.age_learning_show_audio_settings), true) { expandedSettings = true }
        }
        if (expandedSettings) {
        Text(stringResource(R.string.g_audio_settings_hint))
        RepetitionMode.entries.forEach { choice ->
            FilterChip(mode == choice, {
                mode = choice
                if (choice == RepetitionMode.SINGLE_AYAH) endText = startText
            }, label = { Text(stringResource(choice.titleResource())) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp))
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AudioNumberField(startText, { startText = it; if (mode == RepetitionMode.SINGLE_AYAH) endText = it },
                R.string.g_audio_start, Modifier.fillMaxWidth())
            AudioNumberField(endText, { endText = it }, R.string.g_audio_end, Modifier.fillMaxWidth(),
                enabled = mode != RepetitionMode.SINGLE_AYAH)
        }
        AudioNumberField(repeatsText, { repeatsText = it }, R.string.g_audio_repeats, Modifier.fillMaxWidth())
        AudioNumberField(pauseText, { pauseText = it }, R.string.g_audio_pause_seconds, Modifier.fillMaxWidth())
        Text(stringResource(R.string.g_audio_speed))
        listOf(0.75f, 1f).forEach { choice ->
            FilterChip(rate == choice, { rate = choice },
                label = { Text(stringResource(R.string.g_audio_speed_percent, (choice * 100).toInt())) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp))
        }
        AudioAction(stringResource(R.string.g_audio_apply), valid) {
            if (valid) actions.configureGuidedAudio(checkNotNull(start), checkNotNull(end), mode,
                checkNotNull(repeats), checkNotNull(pause) * 1_000, rate)
        }
        }
        AudioAction(stringResource(R.string.g_audio_close), true, actions::closeGuidedAudio)
    }
}

@Composable
private fun AudioNumberField(value: String, change: (String) -> Unit, labelResource: Int,
    modifier: Modifier, enabled: Boolean = true) {
    OutlinedTextField(value, { if (it.length <= 3 && it.all(Char::isDigit)) change(it) },
        modifier = modifier, label = { Text(stringResource(labelResource)) }, enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
}

@Composable
private fun AudioAction(label: String, enabled: Boolean, action: () -> Unit) {
    OutlinedButton(action, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) { Text(label) }
}

private fun RepetitionMode.titleResource(): Int = when (this) {
    RepetitionMode.SINGLE_AYAH -> R.string.g_audio_single
    RepetitionMode.RANGE -> R.string.g_audio_range
    RepetitionMode.CONTINUOUS -> R.string.g_audio_continuous
    RepetitionMode.VERSE_BY_VERSE -> R.string.g_audio_verse
    RepetitionMode.TEACHER -> R.string.g_audio_teacher
    RepetitionMode.IMMERSION -> R.string.g_audio_immersion
    RepetitionMode.CONSOLIDATION -> R.string.g_audio_connected
}
