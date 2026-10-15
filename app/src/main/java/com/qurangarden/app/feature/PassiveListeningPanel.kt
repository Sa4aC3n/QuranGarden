package com.qurangarden.app.feature

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.app.quran.PassiveListeningPhase
import kotlinx.coroutines.delay

/** Explicit optional audio, with no celebration, score or saved background preference. */
@Composable
fun PassiveListeningPanel(model: CompanionPanelModel,
    onStart: (String, Int, Int) -> Unit,
    onPause: (String, Int) -> Unit,
    onResume: (String, Int) -> Unit,
    onStop: (String, Int) -> Unit) {
    val childId = model.childId ?: return
    val listening = model.passiveListening?.takeIf {
        it.childId?.toString() == childId && it.mode == model.mode
    }
    val phase = listening?.phase ?: PassiveListeningPhase.STOPPED
    val active = phase in setOf(PassiveListeningPhase.PREPARING, PassiveListeningPhase.PLAYING, PassiveListeningPhase.PAUSED)
    var timerMinutes by remember(childId, model.securityEpoch, model.mode) { mutableIntStateOf(15) }
    var now by remember(childId, model.securityEpoch, listening?.expiresAtElapsedMillis) {
        mutableLongStateOf(SystemClock.elapsedRealtime())
    }
    LaunchedEffect(childId, model.securityEpoch, listening?.expiresAtElapsedMillis, active) {
        while (active) { now = SystemClock.elapsedRealtime(); delay(1_000) }
    }
    Text(stringResource(R.string.passive_listening_hint))
    if (!active) {
        Text(stringResource(R.string.passive_listening_timer, timerMinutes))
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 15, 30, 60).forEach { minutes ->
                FilterChip(selected = timerMinutes == minutes, enabled = !model.busy,
                    onClick = { timerMinutes = minutes },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    label = { Text(pluralStringResource(R.plurals.passive_listening_timer_choice, minutes, minutes)) })
            }
        }
        Button(onClick = { onStart(childId, model.securityEpoch, timerMinutes) },
            enabled = model.canPlay && !model.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.passive_listening_opt_in))
        }
    } else {
        if (phase == PassiveListeningPhase.PREPARING) Text(stringResource(R.string.f_audio_buffering))
        listening?.expiresAtElapsedMillis?.let { deadline ->
            val seconds = ((deadline - now).coerceAtLeast(0) + 999) / 1_000
            Text(stringResource(R.string.passive_listening_remaining, seconds / 60, seconds % 60))
        }
        if (phase == PassiveListeningPhase.PLAYING || phase == PassiveListeningPhase.PAUSED) {
            Button(onClick = {
                if (phase == PassiveListeningPhase.PLAYING) onPause(childId, model.securityEpoch)
                else onResume(childId, model.securityEpoch)
            }, enabled = !model.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(if (phase == PassiveListeningPhase.PLAYING)
                    R.string.x_companion_pause else R.string.x_companion_play))
            }
        }
        Button(onClick = { onStop(childId, model.securityEpoch) }, enabled = !model.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.passive_listening_stop)) }
    }
    // A new child/authorization receives a new semantics node. Do not announce the
    // one-second countdown: only the final or error state needs a polite announcement.
    key(childId, model.securityEpoch) {
        if (phase == PassiveListeningPhase.TIMER_FINISHED) Text(stringResource(R.string.passive_listening_finished),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (phase == PassiveListeningPhase.ERROR) Text(stringResource(R.string.passive_listening_error),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error)
    }
}
