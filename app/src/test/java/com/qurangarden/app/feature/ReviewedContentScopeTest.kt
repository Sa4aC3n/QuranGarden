package com.qurangarden.app.feature

import com.qurangarden.app.data.ChildRecord
import com.qurangarden.app.data.SessionRecord
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.ChildId
import org.junit.Assert.*
import org.junit.Test

class ReviewedContentScopeTest {
    private val child = ChildRecord("a12b34cd-1234-4567-890a-bcdef0123456", "Fixture", AgeBand.AGES_7_TO_9, 1)
    private val scope = ReviewedContentScope(ChildId.parse(child.id), 7, child.ageBand, AppLanguage.ARABIC)
    private fun state() = AppState(loading = false, pinReady = true, language = "ar", securityEpoch = 7,
        profiles = listOf(child), selectedChildId = child.id)

    @Test fun currentOwnedAgeAndLanguageAreRequiredForEligibleContent() {
        assertTrue(scope.belongsTo(state(), true))
        assertFalse(scope.belongsTo(state().copy(selectedChildId = null), true))
        assertFalse(scope.belongsTo(state().copy(profiles = listOf(child.copy(ageBand = AgeBand.AGES_13_AND_UP))), true))
        assertFalse(scope.belongsTo(state().copy(language = "en"), true))
        assertFalse(scope.belongsTo(state().copy(securityEpoch = 8), true))
    }

    @Test fun backgroundParentGateAndSettingsRevokeCardDisplayAndAcknowledgement() {
        assertFalse(scope.belongsTo(state(), false))
        assertFalse(scope.belongsTo(state().copy(parentOpen = true), true))
        assertFalse(scope.belongsTo(state().copy(gateAction = GateAction.OPEN_PARENT), true))
        assertFalse(scope.belongsTo(state().copy(settingsOpen = true), true))
        assertFalse(scope.belongsTo(state().copy(fatalStorageError = true), true))
    }

    @Test fun hiddenRecallOrVerificationCannotExposeReviewedCardAnswers() {
        for (step in listOf("RECALL", "CONNECT", "VERIFY")) {
            val session = SessionRecord(child.id, 1, 1, 1, step, startedAtMillis = 1)
            assertFalse(scope.belongsTo(state().copy(session = session, sessionVisible = true), true))
        }
        val listen = SessionRecord(child.id, 1, 1, 1, "LISTEN", startedAtMillis = 1)
        assertTrue(scope.belongsTo(state().copy(session = listen, sessionVisible = true), true))
    }
}
