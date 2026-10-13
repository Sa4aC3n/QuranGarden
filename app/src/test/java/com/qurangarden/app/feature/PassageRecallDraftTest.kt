package com.qurangarden.app.feature

import com.qurangarden.app.data.ChildRecord
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.model.AgeBand
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

/** The live policy used after PIN verification and again before the transaction commits. */
class PassageRecallDraftTest {
    private val child = ChildRecord("a12b34cd-1234-4567-890a-bcdef0123456", "Amal", AgeBand.AGES_7_TO_9, 12)
    private val token = "b12b34cd-1234-4567-890a-bcdef0123456"
    private val target = PassageRecallTarget(PassageRecallKind.CONTINUOUS, 114, 1, 3, 3)
    private val draft = PassageRecallDraft(token, child.id, 7, target)
    private val now = Instant.parse("2026-10-12T12:00:00Z")

    @Test fun rehearsingCannotBeSubmittedAsRecallOrConvertedToEvidence() {
        rejected { draft.assess(true) }
        rejected { draft.assess(false) }
        rejected { draft.evidence(true, now) }
        assertEquals(PassageRecallStage.REHEARSE, draft.stage)
    }

    @Test fun hiddenSuccessfulAttemptRequiresExplicitParentConfirmation() {
        val awaiting = draft.hide().assess(true)
        rejected { awaiting.evidence(false, now) }
        val evidence = awaiting.evidence(true, now)
        assertTrue(evidence.verifiedSuccess)
        assertTrue(evidence.hiddenText)
        assertTrue(evidence.continuous)
        assertFalse(evidence.assisted)
        assertEquals(target, evidence.target)
        assertEquals(token, evidence.eventId)
        assertEquals(child.id, evidence.childId.toString())
    }

    @Test fun revealingHelpPermanentlyDisqualifiesThisAttemptFromSuccessfulConsolidation() {
        val helped = draft.hide().revealHelp()
        assertEquals(PassageRecallStage.ASSISTED, helped.stage)
        rejected { helped.assess(true) }
        rejected { helped.hide() }
        val evidence = helped.assess(false).evidence(true, now)
        assertFalse(evidence.verifiedSuccess)
        assertTrue(evidence.assisted)
        assertFalse(evidence.hiddenText)
        assertFalse(evidence.succeeded)
    }

    @Test fun failedHiddenRecallRecordsUsefulFailureWithoutConsolidatingOrClaimingAssistance() {
        val evidence = draft.hide().assess(false).evidence(true, now)
        assertTrue(evidence.hiddenText)
        assertFalse(evidence.assisted)
        assertFalse(evidence.succeeded)
        assertFalse(evidence.continuous)
        assertFalse(evidence.verifiedSuccess)
    }

    @Test fun freshChildBoundDraftCanCommitWhileBusyButCannotBorrowAnotherToken() {
        val awaiting = draft.hide().assess(true)
        val state = state(awaiting)
        assertTrue(awaiting.canCommit(state, token, true))
        assertTrue(awaiting.canCommit(state.copy(busy = true), token, true))
        assertFalse(awaiting.canCommit(state, "c12b34cd-1234-4567-890a-bcdef0123456", true))
    }

    @Test fun cancellationNewDraftChildSwitchEpochRevocationBackgroundAndOtherGatesRejectCommit() {
        val awaiting = draft.hide().assess(true)
        val state = state(awaiting)
        val other = ChildRecord("d12b34cd-1234-4567-890a-bcdef0123456", "Noor", AgeBand.AGES_4_TO_6, 12)
        for (blocked in listOf(state.copy(passageRecall = null),
            state.copy(passageRecall = awaiting.copy(eventId = "c12b34cd-1234-4567-890a-bcdef0123456")),
            state.copy(selectedChildId = other.id, profiles = listOf(child, other)),
            state.copy(profiles = emptyList()), state.copy(securityEpoch = 8),
            state.copy(gateAction = null), state.copy(gateAction = GateAction.OPEN_PARENT),
            state.copy(gateAction = GateAction.VERIFY_SESSION), state.copy(parentOpen = true),
            state.copy(settingsOpen = true), state.copy(pinReady = false),
            state.copy(loading = true), state.copy(fatalStorageError = true))) {
            assertFalse(awaiting.canCommit(blocked, token, true))
        }
        assertFalse(awaiting.canCommit(state, token, false))
    }

    @Test fun restartBeginsRehearsalWithANewIdentityAndCannotCarryAnOldConfirmedResult() {
        val helped = draft.hide().revealHelp().assess(false)
        val fresh = PassageRecallDraft("c12b34cd-1234-4567-890a-bcdef0123456", child.id, 7, target)
        assertFalse(helped.canCommit(state(fresh), helped.eventId, true))
        assertFalse(fresh.assisted)
        assertNull(fresh.succeeded)
        assertEquals(PassageRecallStage.REHEARSE, fresh.stage)
    }

    @Test fun invalidDraftIdentityEpochAndImpossibleSuccessWithHelpAreRejected() {
        rejected { draft.copy(eventId = "invalid") }
        rejected { draft.copy(eventId = token.uppercase()) }
        rejected { draft.copy(childId = "invalid") }
        rejected { draft.copy(securityEpoch = -1) }
        rejected { draft.copy(stage = PassageRecallStage.AWAITING_PARENT) }
        rejected { draft.copy(stage = PassageRecallStage.ASSISTED) }
        rejected { draft.copy(assisted = true, succeeded = true) }
    }

    private fun state(draft: PassageRecallDraft) = AppState(loading = false, pinReady = true,
        selectedChildId = child.id, profiles = listOf(child), securityEpoch = 7,
        gateAction = GateAction.VERIFY_PASSAGE, passageRecall = draft)

    private fun rejected(block: () -> Any?) {
        try { block(); fail("Invalid recall transition must fail") }
        catch (_: IllegalArgumentException) { }
    }
}
