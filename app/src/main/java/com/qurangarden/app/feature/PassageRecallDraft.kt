package com.qurangarden.app.feature

import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.model.ChildId
import java.time.Instant
import java.util.UUID

enum class PassageRecallStage { REHEARSE, HIDDEN, ASSISTED, AWAITING_PARENT }

/** A new attempt has a new identity. Help can never be erased from an existing attempt. */
data class PassageRecallDraft(
    val eventId: String,
    val childId: String,
    val securityEpoch: Int,
    val target: PassageRecallTarget,
    val stage: PassageRecallStage = PassageRecallStage.REHEARSE,
    val assisted: Boolean = false,
    val succeeded: Boolean? = null,
) {
    init {
        require(UUID.fromString(eventId).toString() == eventId)
        ChildId.parse(childId)
        require(securityEpoch >= 0)
        require(stage != PassageRecallStage.ASSISTED || assisted)
        require(stage != PassageRecallStage.AWAITING_PARENT || succeeded != null)
        require(succeeded != true || !assisted)
    }

    fun hide(): PassageRecallDraft {
        require(stage == PassageRecallStage.REHEARSE)
        return copy(stage = PassageRecallStage.HIDDEN)
    }

    fun revealHelp(): PassageRecallDraft {
        require(stage == PassageRecallStage.HIDDEN)
        return copy(stage = PassageRecallStage.ASSISTED, assisted = true)
    }

    fun assess(success: Boolean): PassageRecallDraft {
        require(stage in setOf(PassageRecallStage.HIDDEN, PassageRecallStage.ASSISTED))
        require(!success || !assisted)
        return copy(stage = PassageRecallStage.AWAITING_PARENT, succeeded = success)
    }

    /** Used again inside the Room transaction, after the asynchronous PIN check. */
    fun canCommit(state: AppState, expectedEventId: String, foreground: Boolean): Boolean =
        foreground && !state.loading && !state.fatalStorageError && state.pinReady &&
            !state.parentOpen && !state.settingsOpen && state.selectedChildId == childId &&
            state.profiles.any { it.id == childId } && state.securityEpoch == securityEpoch &&
            state.gateAction == GateAction.VERIFY_PASSAGE && state.passageRecall == this &&
            eventId == expectedEventId && stage == PassageRecallStage.AWAITING_PARENT && succeeded != null

    fun evidence(parentConfirmed: Boolean, occurredAt: Instant): PassageRecallEvidence {
        require(stage == PassageRecallStage.AWAITING_PARENT && parentConfirmed)
        return PassageRecallEvidence(eventId, ChildId.parse(childId), target,
            hiddenText = !assisted, continuous = succeeded == true, assisted = assisted,
            succeeded = succeeded == true, parentConfirmed = parentConfirmed, occurredAt = occurredAt)
    }
}
