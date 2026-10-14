package com.qurangarden.app.feature

import com.qurangarden.core.journey.FamilyChallenge
import com.qurangarden.core.journey.FamilyChallengeInvitation
import com.qurangarden.core.journey.FamilyChallengeMembershipStatus
import com.qurangarden.core.journey.FamilyChallenges
import java.time.Instant
import java.util.UUID

/** The PIN approves precisely the immutable setup, alias consent or management action shown. */
sealed interface FamilyChallengeParentCommand {
    data class Create(val draft: FamilyChallengeDraft) : FamilyChallengeParentCommand
    data class Invite(val challenge: FamilyChallenge, val displayedTarget: Int, val alias: String) : FamilyChallengeParentCommand {
        init { require(displayedTarget in 1..FamilyChallenges.MAX_TARGET); FamilyChallenges.validateAlias(alias) }
    }
    data class UpdateGoal(val challenge: FamilyChallenge, val displayedTarget: Int, val target: Int) : FamilyChallengeParentCommand {
        init { require(displayedTarget in 1..FamilyChallenges.MAX_TARGET && target in 1..FamilyChallenges.MAX_TARGET) }
    }
    data class Revoke(val challenge: FamilyChallenge, val invitation: FamilyChallengeInvitation) : FamilyChallengeParentCommand {
        init { require(invitation.challengeId == challenge.id && invitation.familyId == challenge.familyId) }
    }
    data class Cancel(val challenge: FamilyChallenge) : FamilyChallengeParentCommand

    fun matches(panel: ParentFamilyChallengePanelState, now: Instant): Boolean {
        if (this is Create) return true
        val expected = when (this) {
            is Invite -> challenge; is UpdateGoal -> challenge; is Revoke -> challenge; is Cancel -> challenge
            is Create -> return true
        }
        val item = panel.items.singleOrNull { it.challenge == expected } ?: return false
        if (this is Revoke) return item.invitation == invitation && item.membership in setOf(
            FamilyChallengeMembershipStatus.INVITED, FamilyChallengeMembershipStatus.ACTIVE)
        if (item.cancelled || now >= item.challenge.endsAt || now < item.challenge.createdAt) return false
        return when (this) {
            is Invite -> item.invitation == null && item.targetCount == displayedTarget
            is UpdateGoal -> item.canUpdateGoal && item.targetCount == displayedTarget
            is Revoke -> item.invitation == invitation && item.membership in setOf(
                FamilyChallengeMembershipStatus.INVITED, FamilyChallengeMembershipStatus.ACTIVE)
            is Cancel -> true
            is Create -> true
        }
    }
}

data class FamilyChallengeConfirmationRequest(
    val scope: FamilyChallengePanelScope,
    val nonce: UUID,
    val mutationId: UUID,
    val consentId: UUID,
    val command: FamilyChallengeParentCommand,
    val expiresAtElapsedMillis: Long,
) {
    init {
        require(expiresAtElapsedMillis > 0)
        val family = when (command) {
            is FamilyChallengeParentCommand.Create -> scope.familyId
            is FamilyChallengeParentCommand.Invite -> command.challenge.familyId
            is FamilyChallengeParentCommand.UpdateGoal -> command.challenge.familyId
            is FamilyChallengeParentCommand.Revoke -> command.challenge.familyId
            is FamilyChallengeParentCommand.Cancel -> command.challenge.familyId
        }
        require(family == scope.familyId)
        if (command is FamilyChallengeParentCommand.Revoke) require(command.invitation.childId == scope.childId)
    }

    fun canCommit(state: AppState, foreground: Boolean, parentAuthorized: Boolean,
        elapsedMillis: Long, now: Instant): Boolean {
        if (elapsedMillis < 0 || elapsedMillis >= expiresAtElapsedMillis ||
            !FamilyChallengeAccess.common(state, scope, foreground) || !parentAuthorized || !state.parentOpen ||
            state.gateAction != GateAction.VERIFY_FAMILY_CHALLENGE ||
            state.familyChallenges.confirmation != this || state.profileEdit != null || state.profileCreate != null ||
            state.deleteChildId != null || state.practice != null || state.passageRecall != null) return false
        return state.familyChallenges.parent?.takeIf { it.scope == scope }?.let { command.matches(it, now) } == true
    }
}

/** Role and family IDs are scoped references; only the live owner can supply an authorization grant. */
object FamilyChallengeAccess {
    internal fun common(state: AppState, scope: FamilyChallengePanelScope, foreground: Boolean): Boolean =
        foreground && !state.loading && !state.fatalStorageError && state.pinReady && !state.settingsOpen &&
            state.content.reviewedCard == null &&
            state.child?.id == scope.childId.toString() && state.selectedChildId == scope.childId.toString() &&
            state.securityEpoch == scope.securityEpoch && state.familyChallenges.scope == scope

    fun canManage(state: AppState, scope: FamilyChallengePanelScope, foreground: Boolean,
        parentAuthorized: Boolean): Boolean = common(state, scope, foreground) && parentAuthorized &&
        state.parentOpen && state.gateAction == null && state.profileCreate == null && state.profileEdit == null &&
        state.deleteChildId == null && state.familyChallenges.parent?.scope == scope

    fun canParticipate(state: AppState, scope: FamilyChallengePanelScope, foreground: Boolean): Boolean =
        common(state, scope, foreground) && !state.parentOpen && state.gateAction == null && !state.sessionVisible &&
            state.practice == null && state.passageRecall == null && state.sourceMeaningOverlay == null &&
            state.content.companion == null && state.content.guidedAudio == null && state.content.journeyMeanings == null &&
            state.tab in setOf(ChildTab.GARDEN, ChildTab.ACHIEVEMENTS, ChildTab.BAG) &&
            state.familyChallenges.child?.scope == scope
}
