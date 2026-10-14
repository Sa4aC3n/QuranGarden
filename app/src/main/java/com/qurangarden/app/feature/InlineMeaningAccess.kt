package com.qurangarden.app.feature

import com.qurangarden.core.learning.QgmmStep

/** Shared by rendering and scoped toggle/retry callbacks; hidden recall cannot reveal an answer. */
object InlineMeaningAccess {
    /** Every outgoing source callback rechecks the live stage and its original checked scope. */
    fun canOpenSource(state: AppState, scope: InlineMeaningScope, url: String, foreground: Boolean): Boolean {
        if (!canShow(state, scope, foreground)) return false
        val panel = state.content.inlineMeanings[scope.ayah]?.takeIf { it.belongsTo(scope) } ?: return false
        return listOfNotNull(panel.arabicOriginal.provenance, panel.englishTranslation.provenance)
            .any { url == it.sourceUrl || url == it.rightsUrl }
    }

    fun canShow(state: AppState, scope: InlineMeaningScope, foreground: Boolean): Boolean {
        if (!foreground || state.loading || state.fatalStorageError || state.sourceUnavailable || !state.pinReady ||
            state.parentOpen || state.gateAction != null || state.settingsOpen ||
            state.passageRecall != null || state.practice != null ||
            state.content.guidedAudio != null || state.content.companion != null ||
            state.content.journeyMeanings != null ||
            state.content.reviewedCard != null ||
            state.sourceMeaningOverlay != null ||
            state.selectedChildId != scope.childId.toString() || state.securityEpoch != scope.securityEpoch ||
            state.child == null ||
            state.catalog?.verse(scope.ayah) == null) return false
        if (!state.sessionVisible) return state.tab == ChildTab.LEARN && state.selectedSurah == scope.ayah.surah
        val session = state.session ?: return false
        return session.childId == scope.childId.toString() && session.surah == scope.ayah.surah &&
            session.rangeStart == scope.ayah.ayah && session.rangeEnd == scope.ayah.ayah &&
            session.step in setOf(QgmmStep.WHY.name, QgmmStep.LISTEN.name, QgmmStep.SEE.name,
                QgmmStep.UNDERSTAND.name, QgmmStep.REPEAT.name, QgmmStep.PRACTICE.name)
    }
}
