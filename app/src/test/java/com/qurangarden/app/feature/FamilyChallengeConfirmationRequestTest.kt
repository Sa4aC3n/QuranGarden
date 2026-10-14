package com.qurangarden.app.feature

import com.qurangarden.app.data.ChildRecord
import com.qurangarden.core.journey.FamilyChallenge
import com.qurangarden.core.journey.FamilyChallengeFocus
import com.qurangarden.core.journey.FamilyChallengeInvitation
import com.qurangarden.core.journey.FamilyChallengeMembershipStatus
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.ChildId
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class FamilyChallengeConfirmationRequestTest {
    private fun id(n: Int) = UUID.fromString("00000000-0000-4000-8000-${n.toString().padStart(12, '0')}")
    private val child = ChildRecord(id(2).toString(), "Amal", AgeBand.AGES_7_TO_9, 0)
    private val scope = FamilyChallengePanelScope(id(1), ChildId(id(2)), 7, 11)
    private val at = Instant.parse("2026-10-13T12:00:00Z")
    private val challenge = FamilyChallenge(id(3), scope.familyId, scope.familyId, FamilyChallengeFocus.VERIFIED_RECALL, 7, 3, at)
    private val invitation = FamilyChallengeInvitation(id(4), challenge.id, scope.familyId, scope.childId,
        scope.familyId, "Green Palm", id(5), at.plusSeconds(1), "a".repeat(64), at.plusSeconds(3600))
    private fun item(status: FamilyChallengeMembershipStatus = FamilyChallengeMembershipStatus.INVITED,
        target: Int = 3, invite: FamilyChallengeInvitation? = null, update: Boolean = true) =
        FamilyChallengePanelItem(challenge, target, invite, if (invite == null) null else status, canUpdateGoal = update)
    private fun request(command: FamilyChallengeParentCommand = FamilyChallengeParentCommand.Invite(challenge, 3, "Green Palm")) =
        FamilyChallengeConfirmationRequest(scope, id(6), id(7), id(8), command, 1000)
    private fun state(request: FamilyChallengeConfirmationRequest, items: List<FamilyChallengePanelItem> = listOf(item())) =
        AppState(loading = false, pinReady = true, profiles = listOf(child), selectedChildId = child.id,
            securityEpoch = scope.securityEpoch, parentOpen = true, gateAction = GateAction.VERIFY_FAMILY_CHALLENGE,
            familyChallenges = FamilyChallengeFeatureState(scope,
                parent = ParentFamilyChallengePanelState(scope, scope.familyId, items, at.plusSeconds(10)), confirmation = request))

    @Test fun exactFreshParentConsentCannotBeReusedForAnotherAliasActionOrNonce() {
        val request = request()
        val state = state(request)
        assertTrue(request.canCommit(state, true, true, 100, at.plusSeconds(10)))
        for (changed in listOf(request.copy(nonce = id(20)), request.copy(mutationId = id(21)), request.copy(consentId = id(22)),
            request.copy(command = FamilyChallengeParentCommand.Invite(challenge, 3, "Blue Sky")),
            request.copy(command = FamilyChallengeParentCommand.Cancel(challenge)))) {
            assertFalse(request.canCommit(state.copy(familyChallenges = state.familyChallenges.copy(confirmation = changed)),
                true, true, 100, at.plusSeconds(10)))
        }
    }

    @Test fun foregroundSelectedChildBothEpochsFreshGateAndDeadlineAreRequired() {
        val request = request()
        val state = state(request)
        assertFalse(request.canCommit(state, false, true, 100, at.plusSeconds(10)))
        assertFalse(request.canCommit(state, true, false, 100, at.plusSeconds(10)))
        assertFalse(request.canCommit(state, true, true, 1000, at.plusSeconds(10)))
        assertFalse(request.canCommit(state, true, true, -1, at.plusSeconds(10)))
        val other = child.copy(id = id(30).toString())
        for (blocked in listOf(state.copy(securityEpoch = 8), state.copy(parentOpen = false),
            state.copy(gateAction = GateAction.OPEN_PARENT), state.copy(gateAction = null), state.copy(settingsOpen = true),
            state.copy(profiles = emptyList()), state.copy(loading = true), state.copy(fatalStorageError = true),
            state.copy(selectedChildId = other.id, profiles = listOf(child, other)),
            state.copy(familyChallenges = state.familyChallenges.copy(scope = scope.copy(familyEpoch = 12))),
            state.copy(familyChallenges = state.familyChallenges.copy(scope = scope.copy(familyId = id(31)))))) {
            assertFalse(request.canCommit(blocked, true, true, 100, at.plusSeconds(10)))
        }
    }

    @Test fun changedGoalParticipationAndChallengeWindowRevokeAnOpenedConsent() {
        val invite = request()
        assertFalse(invite.canCommit(state(invite, listOf(item(target = 4))), true, true, 100, at.plusSeconds(10)))
        assertFalse(invite.canCommit(state(invite, listOf(item(invite = invitation))), true, true, 100, at.plusSeconds(10)))
        assertFalse(invite.canCommit(state(invite), true, true, 100, challenge.endsAt))
        val update = request(FamilyChallengeParentCommand.UpdateGoal(challenge, 3, 5))
        assertFalse(update.canCommit(state(update, listOf(item(update = false))), true, true, 100, at.plusSeconds(10)))
    }

    @Test fun parentCanWithdrawAliasConsentAfterTheChallengeEnds() {
        val revoke = request(FamilyChallengeParentCommand.Revoke(challenge, invitation))
        val state = state(revoke, listOf(item(FamilyChallengeMembershipStatus.ACTIVE, invite = invitation)))
        assertTrue(revoke.canCommit(state, true, true, 100, challenge.endsAt.plusSeconds(1)))
        val ended = state(revoke, listOf(item(FamilyChallengeMembershipStatus.REVOKED, invite = invitation)))
        assertFalse(revoke.canCommit(ended, true, true, 100, challenge.endsAt.plusSeconds(1)))
    }

    @Test fun childMayChooseParticipationButNeverApproveOrManageOtherParticipants() {
        val request = request()
        val childPanel = ChildFamilyChallengePanelState(scope, listOf(item(invite = invitation, update = false)), at.plusSeconds(10))
        val state = state(request).copy(parentOpen = false, gateAction = null,
            familyChallenges = FamilyChallengeFeatureState(scope, child = childPanel))
        assertTrue(FamilyChallengeAccess.canParticipate(state, scope, true))
        assertFalse(FamilyChallengeAccess.canManage(state, scope, true, true))
        assertFalse(request.canCommit(state, true, true, 100, at.plusSeconds(10)))
        assertFalse(FamilyChallengeAccess.canParticipate(state, scope.copy(childId = ChildId(id(30))), true))
        assertFalse(FamilyChallengeAccess.canParticipate(state.copy(sessionVisible = true), scope, true))
        assertFalse(FamilyChallengeAccess.canParticipate(state.copy(settingsOpen = true), scope, true))
    }
}
