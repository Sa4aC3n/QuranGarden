package com.qurangarden.app.feature

import com.qurangarden.core.audio.PassiveListeningEligibility
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.model.ChildId

/** Real app screen/owner scope, shared by request creation and every later UI control. */
object PassiveListeningAccess {
    fun eligibility(state: AppState, foreground: Boolean, companionVisible: Boolean,
        guidedActive: Boolean): PassiveListeningEligibility = PassiveListeningEligibility(
        state.child?.let { ChildId.parse(it.id) }, foreground,
        learningActive = state.sessionVisible || state.passageRecall != null || state.practice != null ||
            guidedActive || !companionVisible || state.settingsOpen || state.sourceMeaningOverlay != null ||
            state.content.journeyMeanings != null || state.content.reviewedCard != null,
        parentOpen = state.parentOpen, gateOpen = state.gateAction != null,
        childExists = state.child != null && !state.loading && !state.fatalStorageError && !state.sourceUnavailable,
        securityEpoch = state.securityEpoch,
        reader = state.selectedConfiguration?.audioReaderSelection?.reader ?: AudioReader.DEFAULT)

    fun mayUseControls(state: AppState, foreground: Boolean, companionChildId: String?,
        companionVisible: Boolean, guidedActive: Boolean, requestedChildId: String, requestedEpoch: Int): Boolean {
        val scope = eligibility(state, foreground, companionVisible, guidedActive)
        return scope.foreground && scope.childExists && !scope.learningActive && !scope.parentOpen && !scope.gateOpen &&
            scope.selectedChildId?.toString() == requestedChildId && companionChildId == requestedChildId &&
            state.securityEpoch == requestedEpoch
    }
}
