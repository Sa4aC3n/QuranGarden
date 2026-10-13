package com.qurangarden.app.feature

import com.qurangarden.app.data.StoredFamilyChallengeState
import com.qurangarden.core.journey.FamilyChallengeActor
import com.qurangarden.core.journey.FamilyChallengeMembershipStatus
import com.qurangarden.core.journey.FamilyChallenges
import java.time.Instant

/** Full durable ledgers remain in the controller/repository, never in child-facing app state. */
data class FamilyChallengeFeatureState(
    val scope: FamilyChallengePanelScope? = null,
    val parent: ParentFamilyChallengePanelState? = null,
    val child: ChildFamilyChallengePanelState? = null,
    val confirmation: FamilyChallengeConfirmationRequest? = null,
    val busy: Boolean = false,
)

object FamilyChallengeProjection {
    fun prepare(stored: StoredFamilyChallengeState, scope: FamilyChallengePanelScope, now: Instant,
        parentAuthorized: Boolean, realChildNames: Set<String>): FamilyChallengeFeatureState {
        val ledger = stored.ledger
        require(ledger.familyId == scope.familyId)
        val items = ledger.challenges.filter { it.ownerParentId == scope.familyId }
            .sortedWith(compareByDescending<com.qurangarden.core.journey.FamilyChallenge> { it.createdAt }.thenBy { it.id.toString() })
            .mapNotNull { challenge ->
                val invite = ledger.invitations.singleOrNull { it.challengeId == challenge.id && it.childId == scope.childId }
                if (!parentAuthorized && invite == null) return@mapNotNull null
                val ownAliasSafe = invite == null || runCatching { FamilyChallenges.validateAlias(invite.alias, realChildNames) }.isSuccess
                // A later profile rename/restore can make a previously approved alias reveal a
                // real name. Hold its display/board while retaining decline/leave controls.
                val aliasesSafe = ledger.invitations.filter { it.challengeId == challenge.id }.all {
                    runCatching { FamilyChallenges.validateAlias(it.alias, realChildNames) }.isSuccess
                }
                val status = invite?.let { ledger.membership(it.id, now) }
                val cancelled = ledger.cancelled(challenge.id)
                val canSeeBoard = parentAuthorized || status == FamilyChallengeMembershipStatus.ACTIVE && !cancelled
                val board = if (!aliasesSafe || !canSeeBoard) emptyList() else FamilyChallenges.privateLeaderboard(ledger,
                    if (parentAuthorized) FamilyChallengeActor.Parent(scope.familyId, scope.familyId)
                    else FamilyChallengeActor.Child(scope.familyId, scope.childId), challenge.id, now, stored.evidence)
                FamilyChallengePanelItem(challenge, ledger.target(challenge.id), invite, status, board, cancelled,
                    canUpdateGoal = parentAuthorized && ledger.acceptances.none { ledger.invitation(it.invitationId).challengeId == challenge.id },
                    privateProgressUnavailable = canSeeBoard && !aliasesSafe, aliasNeedsParentReview = !ownAliasSafe)
            }
        return if (parentAuthorized) FamilyChallengeFeatureState(scope,
            parent = ParentFamilyChallengePanelState(scope, scope.familyId, items, now, sharingDeferred = stored.sharingDeferred))
        else FamilyChallengeFeatureState(scope, child = ChildFamilyChallengePanelState(scope, items, now,
            hiddenUnsafeInvitations = ledger.invitations.count { it.childId == scope.childId &&
                runCatching { FamilyChallenges.validateAlias(it.alias, realChildNames) }.isFailure },
            sharingDeferred = stored.sharingDeferred))
    }
}
