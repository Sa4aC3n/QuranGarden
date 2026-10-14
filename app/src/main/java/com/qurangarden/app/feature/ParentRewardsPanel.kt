package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.core.learning.ParentRewardDecisionKind
import com.qurangarden.core.learning.ParentRewardDefinition
import com.qurangarden.core.learning.ParentRewardDraft
import com.qurangarden.core.learning.ParentRewardKind
import com.qurangarden.core.learning.ParentRewardRedemptionStatus
import com.qurangarden.core.learning.ParentRewards
import com.qurangarden.core.learning.ParentRewardWallet
import com.qurangarden.core.learning.GardenMilestoneCollection
import com.qurangarden.core.model.ChildId
import java.util.UUID

data class RewardsScope(val childId: ChildId, val securityEpoch: Int) {
    init { require(securityEpoch >= 0) }
}

data class ParentRewardsPanelState(
    val scope: RewardsScope,
    val wallet: ParentRewardWallet,
    val definitions: List<ParentRewardDefinition>,
    val busy: Boolean = false,
    val milestones: GardenMilestoneCollection? = null,
) {
    init {
        require(wallet.childId == scope.childId && definitions.all { it.childId == scope.childId })
        require(milestones == null || milestones.childId == scope.childId)
        require(definitions.distinctBy { it.id }.size == definitions.size)
    }
}

interface ParentRewardsPanelActions {
    fun saveParentReward(scope: RewardsScope, draft: ParentRewardDraft)
    fun archiveParentReward(scope: RewardsScope, rewardId: UUID)
    fun requestReward(scope: RewardsScope, rewardId: UUID)
    /** Opens a fresh parent confirmation; it does not assert that authorization succeeded. */
    fun requestParentRewardConfirmation(scope: RewardsScope, redemptionId: UUID)
    fun cancelReward(scope: RewardsScope, redemptionId: UUID)
    /** Opens a fresh parent confirmation of actual delivery, independent of approval and sync. */
    fun requestParentRewardDelivery(scope: RewardsScope, redemptionId: UUID)
}

/** Render only for the selected child inside an active parent grant; actions recheck the scope at commit. */
@Composable
fun ParentRewardsPanel(state: ParentRewardsPanelState, actions: ParentRewardsPanelActions) {
    var title by remember(state.scope) { mutableStateOf("") }
    var cost by remember(state.scope) { mutableStateOf("1") }
    var kind by remember(state.scope) { mutableStateOf(ParentRewardKind.FAMILY_TIME) }
    var optionLimit by remember(state.scope) { mutableStateOf(20) }
    val stars = cost.toIntOrNull()
    val draft = runCatching { ParentRewardDraft(kind, title.trim(), stars ?: 0) }.getOrNull()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.rewards_parent_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
            RewardBalance(state)
            Text(stringResource(R.string.rewards_basis))
            Text(stringResource(R.string.rewards_optional), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.rewards_add), modifier = Modifier.semantics { heading() })
            ParentRewardKind.entries.forEach { option ->
                FilterChip(kind == option, { kind = option }, enabled = !state.busy,
                    label = { Text(stringResource(option.rewardTitle())) })
            }
            OutlinedTextField(title, { value ->
                if (value.length <= 80 && value.none(Char::isISOControl)) title = value
            }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy,
                label = { Text(stringResource(R.string.rewards_title_label)) }, singleLine = true,
                supportingText = { Text(stringResource(R.string.rewards_no_personal_details)) })
            OutlinedTextField(cost, { value ->
                if (value.length <= 5 && value.all { it.digitToIntOrNull() != null }) {
                    cost = value.map { it.digitToInt().digitToChar() }.joinToString("")
                }
            }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy,
                label = { Text(stringResource(R.string.rewards_cost_label)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = { Text(stringResource(R.string.rewards_cost_bounds, ParentRewards.MAX_REWARD_COST)) })
            RewardButton(R.string.rewards_save, !state.busy && draft != null) {
                draft?.let { actions.saveParentReward(state.scope, it) }
            }
            val active = state.definitions.filter { it.active }
            if (active.isEmpty()) Text(stringResource(R.string.rewards_none))
            active.take(optionLimit).forEach { reward ->
                Text(stringResource(R.string.rewards_option, reward.title, reward.costStars))
                RewardButton(R.string.rewards_archive, !state.busy) {
                    actions.archiveParentReward(state.scope, reward.id)
                }
            }
            if (active.size > optionLimit) RewardButton(R.string.rewards_show_more, !state.busy) { optionLimit += 20 }
            Text(stringResource(R.string.rewards_requests), modifier = Modifier.semantics { heading() })
            RewardRequests(state, actions, parent = true)
        }
    }
}

/** The child can request an optional reward; only a freshly authorized parent can approve or report delivery. */
@Composable
fun ChildRewardsPanel(state: ParentRewardsPanelState, actions: ParentRewardsPanelActions) {
    var optionLimit by remember(state.scope) { mutableStateOf(20) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.rewards_child_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
            RewardBalance(state)
            Text(stringResource(R.string.rewards_child_basis))
            val options = state.definitions.filter { it.active }
            if (options.isEmpty()) Text(stringResource(R.string.rewards_child_none))
            options.take(optionLimit).forEach { reward ->
                Text(stringResource(R.string.rewards_option, reward.title, reward.costStars))
                val awaiting = state.wallet.redemptions.any { it.rewardId == reward.id && state.wallet.status(it.id) in setOf(
                    ParentRewardRedemptionStatus.PENDING_PARENT, ParentRewardRedemptionStatus.APPROVED,
                    ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW) }
                RewardButton(R.string.rewards_request, !state.busy && !awaiting && state.wallet.availableStars >= reward.costStars) {
                    actions.requestReward(state.scope, reward.id)
                }
            }
            if (options.size > optionLimit) RewardButton(R.string.rewards_show_more, !state.busy) { optionLimit += 20 }
            RewardRequests(state, actions, parent = false)
        }
    }
}

@Composable
private fun RewardBalance(state: ParentRewardsPanelState) {
    Text(stringResource(R.string.rewards_balance, state.wallet.availableStars, state.wallet.totalEarnedStars))
}

@Composable
private fun RewardRequests(state: ParentRewardsPanelState, actions: ParentRewardsPanelActions, parent: Boolean) {
    var requestLimit by remember(state.scope, parent) { mutableStateOf(20) }
    val requests = state.wallet.redemptions.sortedWith(compareByDescending<com.qurangarden.core.learning.ParentRewardRedemption> {
        it.requestedAt
    }.thenBy { it.id.toString() })
    if (requests.isEmpty()) Text(stringResource(R.string.rewards_no_requests))
    requests.take(requestLimit).forEach { request ->
        val status = state.wallet.status(request.id)
        Text(stringResource(R.string.rewards_option, request.title, request.costStars))
        Text(stringResource(status.rewardTitle()))
        if (parent) {
            if (status == ParentRewardRedemptionStatus.PENDING_PARENT) {
                RewardButton(R.string.rewards_confirm_pin, !state.busy) {
                    actions.requestParentRewardConfirmation(state.scope, request.id)
                }
            }
            if (status == ParentRewardRedemptionStatus.APPROVED) {
                RewardButton(R.string.rewards_delivery_pin, !state.busy) {
                    actions.requestParentRewardDelivery(state.scope, request.id)
                }
            }
            val hasDelivery = state.wallet.decisions.any { it.redemptionId == request.id &&
                it.kind == ParentRewardDecisionKind.DELIVER }
            if (status != ParentRewardRedemptionStatus.CANCELLED && status != ParentRewardRedemptionStatus.DELIVERED && !hasDelivery) {
                RewardButton(R.string.rewards_cancel, !state.busy) { actions.cancelReward(state.scope, request.id) }
            }
        }
        if (status == ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW) {
            Text(stringResource(if (parent) R.string.rewards_conflict_parent else R.string.rewards_conflict_child),
                style = MaterialTheme.typography.bodySmall)
            if (parent && state.wallet.decisions.any { it.redemptionId == request.id &&
                    it.kind == ParentRewardDecisionKind.DELIVER }) {
                Text(stringResource(R.string.rewards_physical_conflict), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (requests.size > requestLimit) RewardButton(R.string.rewards_show_more, !state.busy) { requestLimit += 20 }
}

@Composable
private fun RewardButton(title: Int, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) {
        Text(stringResource(title))
    }
}

private fun ParentRewardKind.rewardTitle(): Int = when (this) {
    ParentRewardKind.GIFT -> R.string.rewards_kind_gift
    ParentRewardKind.FAMILY_TIME -> R.string.rewards_kind_family_time
    ParentRewardKind.CUSTOM -> R.string.rewards_kind_custom
}

private fun ParentRewardRedemptionStatus.rewardTitle(): Int = when (this) {
    ParentRewardRedemptionStatus.PENDING_PARENT -> R.string.rewards_pending
    ParentRewardRedemptionStatus.APPROVED -> R.string.rewards_approved
    ParentRewardRedemptionStatus.DELIVERED -> R.string.rewards_delivered
    ParentRewardRedemptionStatus.CANCELLED -> R.string.rewards_cancelled
    ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW -> R.string.rewards_needs_review
}
