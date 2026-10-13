package com.qurangarden.app.feature

import com.qurangarden.core.learning.ParentRewardDecisionKind
import com.qurangarden.core.learning.ParentRewardRedemption
import com.qurangarden.core.learning.ParentRewardRedemptionStatus
import java.util.UUID

/** A fresh PIN request describes one immutable request and expires on the monotonic clock. */
data class RewardConfirmationRequest(
    val scope: RewardsScope,
    val nonce: UUID,
    val decisionId: UUID,
    val redemption: ParentRewardRedemption,
    val kind: ParentRewardDecisionKind,
    val expiresAtElapsedMillis: Long,
) {
    init {
        require(redemption.childId == scope.childId)
        require(kind == ParentRewardDecisionKind.APPROVE || kind == ParentRewardDecisionKind.DELIVER)
        require(expiresAtElapsedMillis > 0)
    }
    val gateAction get() = if (kind == ParentRewardDecisionKind.APPROVE)
        GateAction.VERIFY_REWARD_APPROVAL else GateAction.VERIFY_REWARD_DELIVERY

    fun canCommit(state: AppState, foreground: Boolean, elapsedMillis: Long): Boolean {
        if (!foreground || elapsedMillis < 0 || elapsedMillis >= expiresAtElapsedMillis ||
            state.loading || state.fatalStorageError || !state.pinReady || !state.parentOpen ||
            state.selectedChildId != scope.childId.toString() || state.securityEpoch != scope.securityEpoch ||
            state.child == null || state.gateAction != gateAction || state.rewardConfirmation != this ||
            state.settingsOpen || state.profileEdit != null || state.profileCreate != null ||
            state.deleteChildId != null || state.passageRecall != null || state.practice != null ||
            state.sourceMeaningOverlay != null || state.content.reviewedCard != null) return false
        val panel = state.rewards?.takeIf { it.scope == scope } ?: return false
        if (panel.wallet.redemptions.none { it == redemption }) return false
        val status = panel.wallet.status(redemption.id)
        return status == if (kind == ParentRewardDecisionKind.APPROVE)
            ParentRewardRedemptionStatus.PENDING_PARENT else ParentRewardRedemptionStatus.APPROVED
    }
}

/** Used before starting a mutation and again by the repository's transaction guard. */
object ParentRewardAccess {
    fun canManage(state: AppState, scope: RewardsScope, foreground: Boolean): Boolean =
        common(state, scope, foreground) && state.parentOpen && state.gateAction == null &&
            state.profileEdit == null && state.profileCreate == null && state.deleteChildId == null

    fun canRequest(state: AppState, scope: RewardsScope, foreground: Boolean): Boolean =
        common(state, scope, foreground) && !state.parentOpen && state.gateAction == null &&
            !state.sessionVisible && state.passageRecall == null && state.practice == null &&
            state.content.companion == null && state.content.guidedAudio == null &&
            state.content.journeyMeanings == null && state.sourceMeaningOverlay == null &&
            state.content.reviewedCard == null &&
            state.tab in setOf(ChildTab.ACHIEVEMENTS, ChildTab.BAG)

    private fun common(state: AppState, scope: RewardsScope, foreground: Boolean): Boolean =
        foreground && !state.loading && !state.fatalStorageError && state.pinReady &&
            state.selectedChildId == scope.childId.toString() && state.securityEpoch == scope.securityEpoch &&
            state.child != null && !state.settingsOpen && state.rewards?.scope == scope
}
