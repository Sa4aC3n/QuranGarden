package com.qurangarden.app.feature

import com.qurangarden.app.data.ChildRecord
import com.qurangarden.core.learning.EarnedStarGrant
import com.qurangarden.core.learning.ParentRewardDecisionKind
import com.qurangarden.core.learning.ParentRewardDefinition
import com.qurangarden.core.learning.ParentRewardKind
import com.qurangarden.core.learning.ParentRewardWallet
import com.qurangarden.core.learning.ParentRewards
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class RewardConfirmationRequestTest {
    private val child = ChildRecord("a12b34cd-1234-4567-890a-bcdef0123456", "Amal", AgeBand.AGES_7_TO_9, 12)
    private val scope = RewardsScope(ChildId.parse(child.id), 7)
    private val at = Instant.ofEpochMilli(1_792_000_000_000)
    private val reward = ParentRewardDefinition(UUID.randomUUID(), scope.childId, ParentRewardKind.FAMILY_TIME,
        "Read together", 1, true, at)
    private val grant = EarnedStarGrant(scope.childId, "actual-recall", AyahKey(114, 1), 1, at)
    private val pending = ParentRewards.request(ParentRewardWallet(scope.childId, listOf(grant)), reward,
        UUID.randomUUID(), at.plusSeconds(1))

    @Test fun approvalNeedsItsExactImmutableRequestAndFreshNonce() {
        val request = approval()
        val state = state(pending, request)
        assertTrue(request.canCommit(state, true, 100))
        assertFalse(request.canCommit(state.copy(rewardConfirmation = request.copy(nonce = UUID.randomUUID())), true, 100))
        assertFalse(request.canCommit(state.copy(rewardConfirmation = request.copy(decisionId = UUID.randomUUID())), true, 100))
        assertFalse(request.canCommit(state.copy(rewardConfirmation = null), true, 100))
        val changed = request.redemption.copy(title = "Changed title")
        val different = ParentRewardWallet(scope.childId, listOf(grant), listOf(changed))
        assertFalse(request.canCommit(state(different, request), true, 100))
    }

    @Test fun authorizationExpiresOnMonotonicBoundaryAndCannotSurviveBackgroundOrChildSwitch() {
        val request = approval()
        val state = state(pending, request)
        assertTrue(request.canCommit(state, true, 999))
        assertFalse(request.canCommit(state, true, 1000))
        assertFalse(request.canCommit(state, true, -1))
        assertFalse(request.canCommit(state, false, 100))
        val other = child.copy(id = "b12b34cd-1234-4567-890a-bcdef0123456")
        for (revoked in listOf(state.copy(parentOpen = false), state.copy(securityEpoch = 8),
            state.copy(selectedChildId = other.id, profiles = listOf(child, other)), state.copy(profiles = emptyList()),
            state.copy(gateAction = null), state.copy(gateAction = GateAction.OPEN_PARENT),
            state.copy(gateAction = GateAction.VERIFY_REWARD_DELIVERY), state.copy(settingsOpen = true),
            state.copy(deleteChildId = child.id), state.copy(pinReady = false), state.copy(loading = true),
            state.copy(fatalStorageError = true), state.copy(rewards = null))) {
            assertFalse(request.canCommit(revoked, true, 100))
        }
    }

    @Test fun approvalCannotRecordDeliveryAndEachDeliveryNeedsTheSeparateApprovedStage() {
        val approve = approval()
        val unapprovedDelivery = approve.copy(kind = ParentRewardDecisionKind.DELIVER)
        assertFalse(unapprovedDelivery.canCommit(state(pending, unapprovedDelivery), true, 100))
        val approved = ParentRewards.approve(pending, approve.redemption.id, UUID.randomUUID(), at.plusSeconds(2))
        assertFalse(approve.canCommit(state(approved, approve), true, 100))
        val delivery = approve.copy(nonce = UUID.randomUUID(), decisionId = UUID.randomUUID(),
            kind = ParentRewardDecisionKind.DELIVER)
        assertTrue(delivery.canCommit(state(approved, delivery), true, 100))
        val delivered = ParentRewards.deliver(approved, delivery.redemption.id, UUID.randomUUID(), at.plusSeconds(3))
        assertFalse(delivery.canCommit(state(delivered, delivery), true, 100))
    }

    @Test fun cancellationAndConflictingSpendsRevokeAPreviouslyOpenedApproval() {
        val request = approval()
        val cancelled = ParentRewards.cancel(pending, request.redemption.id, UUID.randomUUID(), at.plusSeconds(2))
        assertFalse(request.canCommit(state(cancelled, request), true, 100))
        val overlap = request.redemption.copy(id = UUID.randomUUID())
        val conflict = ParentRewardWallet(scope.childId, listOf(grant), listOf(request.redemption, overlap))
        assertFalse(request.canCommit(state(conflict, request), true, 100))
    }

    @Test fun childPanelCanRequestButCannotUseAnyParentMutationOrConfirmation() {
        val childState = state(pending, null).copy(parentOpen = false, gateAction = null, tab = ChildTab.ACHIEVEMENTS)
        assertTrue(ParentRewardAccess.canRequest(childState, scope, true))
        assertFalse(ParentRewardAccess.canManage(childState, scope, true))
        val parent = childState.copy(parentOpen = true)
        assertTrue(ParentRewardAccess.canManage(parent, scope, true))
        assertFalse(ParentRewardAccess.canRequest(parent, scope, true))
        for (blocked in listOf(childState.copy(securityEpoch = 8), childState.copy(tab = ChildTab.LEARN),
            childState.copy(settingsOpen = true), childState.copy(gateAction = GateAction.OPEN_PARENT),
            childState.copy(profiles = emptyList()), childState.copy(sessionVisible = true))) {
            assertFalse(ParentRewardAccess.canRequest(blocked, scope, true))
        }
        assertFalse(ParentRewardAccess.canRequest(childState, scope, false))
        assertFalse(ParentRewardAccess.canManage(parent, scope.copy(securityEpoch = 8), true))
    }

    @Test fun confirmationDoesNotNeedAnUnexpiredBusyButtonAndStillRejectsAnInvalidDecisionKind() {
        val request = approval()
        assertTrue(request.canCommit(state(pending, request).copy(busy = true), true, 100))
        assertThrows(IllegalArgumentException::class.java) { request.copy(kind = ParentRewardDecisionKind.CANCEL) }
        assertThrows(IllegalArgumentException::class.java) { request.copy(expiresAtElapsedMillis = 0) }
    }

    private fun approval() = RewardConfirmationRequest(scope, UUID.randomUUID(), UUID.randomUUID(),
        pending.redemptions.single(), ParentRewardDecisionKind.APPROVE, 1000)

    private fun state(wallet: ParentRewardWallet, request: RewardConfirmationRequest?) = AppState(
        loading = false, pinReady = true, profiles = listOf(child), selectedChildId = child.id, securityEpoch = 7,
        parentOpen = true, gateAction = request?.gateAction, rewardConfirmation = request,
        rewards = ParentRewardsPanelState(scope, wallet, listOf(reward)))
}
