package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Card
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.model.ChildId

/** Names/editions are copied from complete, validated original publisher manifests. */
data class AudioReaderChoice(val reader: AudioReader, val name: String, val rewaya: String) {
    init { require(name.isNotBlank() && rewaya.isNotBlank()) }
}

data class ParentAudioReaderRequest(val childId: ChildId, val securityEpoch: Int, val reader: AudioReader)

object ParentAudioReaderAccess {
    fun maySelect(state: AppState, request: ParentAudioReaderRequest, foreground: Boolean,
        availableReaders: Set<AudioReader>): Boolean = foreground && !state.loading && !state.fatalStorageError &&
        state.pinReady && state.parentOpen && state.gateAction == null && !state.settingsOpen &&
        state.profileEdit == null && state.profileCreate == null && state.deleteChildId == null &&
        state.selectedChildId == request.childId.toString() && state.child?.id == request.childId.toString() &&
        state.selectedConfiguration?.child?.id == request.childId.toString() &&
        state.securityEpoch == request.securityEpoch && request.reader in availableReaders
}

@Composable
fun ParentAudioReaderPanel(state: AppState, onSelect: (ParentAudioReaderRequest) -> Unit) {
    val child = state.child ?: return
    val configuration = state.selectedConfiguration ?: return
    if (!state.parentOpen) return
    val selected = configuration.audioReaderSelection?.reader ?: AudioReader.DEFAULT
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.reader_parent_title, child.name))
            Text(stringResource(R.string.reader_parent_body))
            if (state.content.audioReaders.isEmpty()) Text(stringResource(R.string.reader_unavailable))
            state.content.audioReaders.forEach { choice ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(
                    selected = selected == choice.reader, enabled = !state.busy, role = Role.RadioButton,
                    onClick = { onSelect(ParentAudioReaderRequest(ChildId.parse(child.id), state.securityEpoch, choice.reader)) },
                ), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected == choice.reader, onClick = null, enabled = !state.busy)
                    Column {
                        Text(choice.name)
                        Text(choice.rewaya)
                    }
                }
            }
        }
    }
}
