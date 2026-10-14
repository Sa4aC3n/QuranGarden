package com.qurangarden.app.feature

import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.model.ChildId

/** One parent's explicit source choice; a later child/reader/source grant cannot reuse it. */
data class AudioDownloadConsentScope(val childId: ChildId, val securityEpoch: Int,
    val reader: AudioReader, val sourceIdentity: String) {
    init { require(securityEpoch >= 0 && sourceIdentity.matches(Regex("[0-9a-f]{64}"))) }

    fun mayCommit(state: AppState, foreground: Boolean, activeSourceIdentity: String?): Boolean =
        foreground && !state.loading && !state.fatalStorageError && state.pinReady && state.parentOpen &&
        state.gateAction == null && !state.settingsOpen && state.profileCreate == null && state.profileEdit == null &&
        state.deleteChildId == null && state.child?.id == childId.toString() &&
        state.selectedConfiguration?.child?.id == childId.toString() && state.securityEpoch == securityEpoch &&
        (state.selectedConfiguration?.audioReaderSelection?.reader ?: AudioReader.DEFAULT) == reader &&
        activeSourceIdentity == sourceIdentity
}
