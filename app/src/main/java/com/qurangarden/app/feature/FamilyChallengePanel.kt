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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.core.journey.FamilyChallenge
import com.qurangarden.core.journey.FamilyChallengeFocus
import com.qurangarden.core.journey.FamilyChallengeInvitation
import com.qurangarden.core.journey.FamilyChallengeMembershipStatus
import com.qurangarden.core.journey.FamilyChallengePrivateProgress
import com.qurangarden.core.journey.FamilyChallenges
import com.qurangarden.core.model.ChildId
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Collections
import java.util.UUID

/** Repositories recheck every value, including the family epoch, after fresh parent authorization. */
data class FamilyChallengePanelScope(
    val familyId: UUID, val childId: ChildId, val securityEpoch: Int, val familyEpoch: Long,
) { init { require(securityEpoch >= 0 && familyEpoch >= 0) } }

data class FamilyChallengeDraft(val focus: FamilyChallengeFocus, val durationDays: Int, val targetCount: Int) {
    init { require(durationDays == 7 || durationDays == 14); require(targetCount in 1..FamilyChallenges.MAX_TARGET) }
}

/** Only the selected child's invitation appears here. Display fields contain aliases, never names. */
class FamilyChallengePanelItem(
    val challenge: FamilyChallenge,
    val targetCount: Int,
    val invitation: FamilyChallengeInvitation? = null,
    val membership: FamilyChallengeMembershipStatus? = null,
    progress: List<FamilyChallengePrivateProgress> = emptyList(),
    val cancelled: Boolean = false,
    val canUpdateGoal: Boolean = false,
    val privateProgressUnavailable: Boolean = false,
    val aliasNeedsParentReview: Boolean = false,
) {
    val progress: List<FamilyChallengePrivateProgress> = Collections.unmodifiableList(progress.toList())
    init {
        require(targetCount in 1..FamilyChallenges.MAX_TARGET)
        require((invitation == null) == (membership == null))
        invitation?.let { require(it.challengeId == challenge.id && it.familyId == challenge.familyId) }
        require(this.progress.all { it.familyId == challenge.familyId && it.challengeId == challenge.id &&
            it.target == targetCount && it.membership == FamilyChallengeMembershipStatus.ACTIVE })
        require(this.progress.distinctBy { it.childId }.size == this.progress.size &&
            this.progress.distinctBy { it.invitationId }.size == this.progress.size)
    }
}

class ParentFamilyChallengePanelState(
    val scope: FamilyChallengePanelScope,
    val ownerParentId: UUID,
    items: List<FamilyChallengePanelItem>,
    val now: Instant,
    val busy: Boolean = false,
    val sharingDeferred: Boolean = false,
) {
    val items: List<FamilyChallengePanelItem> = Collections.unmodifiableList(items.toList())
    init {
        require(this.items.distinctBy { it.challenge.id }.size == this.items.size)
        require(this.items.all { item -> item.challenge.familyId == scope.familyId &&
            item.challenge.ownerParentId == ownerParentId &&
            (item.invitation == null || item.invitation.childId == scope.childId) })
    }
    fun copyWithBusy(busy: Boolean) = ParentFamilyChallengePanelState(scope, ownerParentId, items, now, busy, sharingDeferred)
}

class ChildFamilyChallengePanelState(
    val scope: FamilyChallengePanelScope,
    items: List<FamilyChallengePanelItem>,
    val now: Instant,
    val busy: Boolean = false,
    val hiddenUnsafeInvitations: Int = 0,
    val sharingDeferred: Boolean = false,
) {
    val items: List<FamilyChallengePanelItem> = Collections.unmodifiableList(items.toList())
    init {
        require(hiddenUnsafeInvitations >= 0)
        require(this.items.distinctBy { it.challenge.id }.size == this.items.size)
        require(this.items.all { item -> item.challenge.familyId == scope.familyId &&
            item.invitation?.childId == scope.childId && !item.canUpdateGoal &&
            (item.progress.isEmpty() || item.membership == FamilyChallengeMembershipStatus.ACTIVE && !item.cancelled) })
    }
    fun copyWithBusy(busy: Boolean) = ChildFamilyChallengePanelState(scope, items, now, busy, hiddenUnsafeInvitations, sharingDeferred)
}

interface FamilyChallengePanelActions {
    /** Each parent request must obtain a fresh PIN grant; this panel cannot assert permission. */
    fun requestCreateFamilyChallenge(scope: FamilyChallengePanelScope, draft: FamilyChallengeDraft)
    fun requestFamilyChallengeInviteConsent(scope: FamilyChallengePanelScope, challengeId: UUID, proposedAlias: String)
    fun requestFamilyChallengeGoalUpdate(scope: FamilyChallengePanelScope, challengeId: UUID, targetCount: Int)
    fun requestFamilyChallengeRevoke(scope: FamilyChallengePanelScope, invitationId: UUID)
    fun requestFamilyChallengeCancel(scope: FamilyChallengePanelScope, challengeId: UUID)
    fun acceptFamilyChallenge(scope: FamilyChallengePanelScope, invitationId: UUID, localOpaqueCode: String, displayedTargetCount: Int)
    fun declineFamilyChallenge(scope: FamilyChallengePanelScope, invitationId: UUID)
    fun leaveFamilyChallenge(scope: FamilyChallengePanelScope, invitationId: UUID)
    /** Repository selects actual stored evidence belonging to scope.childId; no score is passed. */
    fun submitStoredFamilyChallengeEvidence(scope: FamilyChallengePanelScope, invitationId: UUID)
}

@Composable
fun ParentFamilyChallengePanel(state: ParentFamilyChallengePanelState, actions: FamilyChallengePanelActions) {
    var focus by remember(state.scope) { mutableStateOf(FamilyChallengeFocus.VERIFIED_RECALL) }
    var duration by remember(state.scope) { mutableStateOf(7) }
    var target by remember(state.scope) { mutableStateOf("3") }
    var alias by remember(state.scope) { mutableStateOf("") }
    var shown by remember(state.scope) { mutableStateOf(10) }
    val count = target.toIntOrNull()
    val draft = runCatching { FamilyChallengeDraft(focus, duration, count ?: 0) }.getOrNull()
    val proposedAlias = alias.trim()
    val validAlias = runCatching { FamilyChallenges.validateAlias(proposedAlias) }.isSuccess
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ChallengeHeading(R.string.challenge_parent_title)
            Text(stringResource(R.string.challenge_local_audience))
            Text(stringResource(R.string.challenge_parent_consent))
            Text(stringResource(R.string.challenge_optional))
            if (state.sharingDeferred) Text(stringResource(R.string.challenge_sharing_deferred))
            FamilyChallengeFocus.entries.forEach { option ->
                FilterChip(focus == option, { focus = option }, enabled = !state.busy,
                    label = { Text(stringResource(option.challengeTitle())) })
            }
            listOf(7, 14).forEach { days ->
                FilterChip(duration == days, { duration = days }, enabled = !state.busy,
                    label = { Text(stringResource(R.string.challenge_duration, days)) })
            }
            OutlinedTextField(target, { value ->
                if (value.length <= 2 && value.all { it.digitToIntOrNull() != null }) {
                    target = value.map { it.digitToInt().digitToChar() }.joinToString("")
                }
            }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy, singleLine = true,
                label = { Text(stringResource(R.string.challenge_target_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = { Text(stringResource(R.string.challenge_target_bounds, FamilyChallenges.MAX_TARGET)) })
            ChallengeButton(R.string.challenge_create_pin, !state.busy && draft != null) {
                draft?.let { actions.requestCreateFamilyChallenge(state.scope, it) }
            }
            OutlinedTextField(alias, { value ->
                if (value.length <= 24 && value.none(Char::isISOControl)) alias = value
            }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy, singleLine = true,
                label = { Text(stringResource(R.string.challenge_alias_label)) },
                supportingText = { Text(stringResource(R.string.challenge_no_personal_details)) })
            if (state.items.isEmpty()) Text(stringResource(R.string.challenge_none_parent))
            state.items.take(shown).forEach { item ->
                ChallengeDetails(item)
                val open = !item.cancelled && state.now < item.challenge.endsAt
                if (item.invitation == null && open) {
                    ChallengeButton(R.string.challenge_invite_selected_pin, !state.busy && validAlias) {
                        actions.requestFamilyChallengeInviteConsent(state.scope, item.challenge.id, proposedAlias)
                    }
                }
                item.invitation?.let { invite ->
                    Text(stringResource(R.string.challenge_alias_value, invite.alias))
                    if (item.aliasNeedsParentReview) Text(stringResource(R.string.challenge_alias_review))
                    Text(stringResource(requireNotNull(item.membership).challengeTitle()))
                    if (item.membership == FamilyChallengeMembershipStatus.INVITED || item.membership == FamilyChallengeMembershipStatus.ACTIVE) {
                        ChallengeButton(R.string.challenge_revoke_pin, !state.busy) {
                            actions.requestFamilyChallengeRevoke(state.scope, invite.id)
                        }
                    }
                }
                if (item.canUpdateGoal && open) ChallengeButton(R.string.challenge_update_goal_pin, !state.busy && count != null && count in 1..FamilyChallenges.MAX_TARGET) {
                    count?.let { actions.requestFamilyChallengeGoalUpdate(state.scope, item.challenge.id, it) }
                }
                ChallengeProgress(item)
                if (open) ChallengeButton(R.string.challenge_cancel_pin, !state.busy) {
                    actions.requestFamilyChallengeCancel(state.scope, item.challenge.id)
                }
            }
            if (state.items.size > shown) ChallengeButton(R.string.challenge_more, !state.busy) { shown += 10 }
        }
    }
}

/** Only active participants receive other aliases. Exited or invited children see their own card. */
@Composable
fun ChildFamilyChallengePanel(state: ChildFamilyChallengePanelState, actions: FamilyChallengePanelActions) {
    var shown by remember(state.scope) { mutableStateOf(10) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ChallengeHeading(R.string.challenge_child_title)
            Text(stringResource(R.string.challenge_child_audience))
            Text(stringResource(R.string.challenge_optional))
            if (state.sharingDeferred) Text(stringResource(R.string.challenge_sharing_deferred))
            if (state.hiddenUnsafeInvitations > 0) Text(stringResource(R.string.challenge_alias_hidden))
            if (state.items.isEmpty()) Text(stringResource(R.string.challenge_none_child))
            state.items.take(shown).forEach { item ->
                val invite = requireNotNull(item.invitation)
                ChallengeDetails(item)
                if (item.aliasNeedsParentReview) Text(stringResource(R.string.challenge_alias_hidden))
                else Text(stringResource(R.string.challenge_alias_value, invite.alias))
                Text(stringResource(requireNotNull(item.membership).challengeTitle()))
                val open = !item.cancelled && state.now < item.challenge.endsAt
                if (open && item.membership == FamilyChallengeMembershipStatus.INVITED && state.now < invite.expiresAt) {
                    ChallengeButton(R.string.challenge_accept, !state.busy && !item.aliasNeedsParentReview) {
                        actions.acceptFamilyChallenge(state.scope, invite.id, invite.code, item.targetCount)
                    }
                }
                if (item.membership == FamilyChallengeMembershipStatus.INVITED || item.membership == FamilyChallengeMembershipStatus.EXPIRED)
                    ChallengeButton(R.string.challenge_decline, !state.busy) { actions.declineFamilyChallenge(state.scope, invite.id) }
                if (item.membership == FamilyChallengeMembershipStatus.ACTIVE) {
                    if (!item.cancelled) ChallengeProgress(item)
                    if (open && !item.aliasNeedsParentReview) ChallengeButton(R.string.challenge_submit_stored, !state.busy) {
                        actions.submitStoredFamilyChallengeEvidence(state.scope, invite.id)
                    }
                    ChallengeButton(R.string.challenge_leave, !state.busy) { actions.leaveFamilyChallenge(state.scope, invite.id) }
                }
            }
            if (state.items.size > shown) ChallengeButton(R.string.challenge_more, !state.busy) { shown += 10 }
        }
    }
}

@Composable private fun ChallengeDetails(item: FamilyChallengePanelItem) {
    val locale = LocalConfiguration.current.locales[0]
    val end = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        .format(item.challenge.endsAt.atZone(ZoneId.systemDefault()))
    Text(stringResource(item.challenge.focus.challengeTitle()), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.challenge_goal, item.targetCount))
    Text(stringResource(R.string.challenge_ends, end))
    if (item.cancelled) Text(stringResource(R.string.challenge_cancelled))
}

@Composable private fun ChallengeProgress(item: FamilyChallengePanelItem) {
    if (item.privateProgressUnavailable) Text(stringResource(R.string.challenge_alias_board_held))
    if (item.progress.isNotEmpty()) {
        ChallengeHeading(R.string.challenge_private_progress)
        Text(stringResource(R.string.challenge_no_ranking))
        item.progress.forEach { progress ->
            Text(stringResource(R.string.challenge_progress_value, progress.alias, progress.completed, progress.target))
        }
    }
}

@Composable private fun ChallengeHeading(resource: Int) = Text(stringResource(resource),
    style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })

@Composable private fun ChallengeButton(resource: Int, enabled: Boolean, action: () -> Unit) {
    OutlinedButton(action, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(resource))
    }
}

private fun FamilyChallengeFocus.challengeTitle(): Int = when (this) {
    FamilyChallengeFocus.VERIFIED_RECALL -> R.string.challenge_verified_recall
    FamilyChallengeFocus.CONNECTED_PASSAGE -> R.string.challenge_connected_passage
}

private fun FamilyChallengeMembershipStatus.challengeTitle(): Int = when (this) {
    FamilyChallengeMembershipStatus.INVITED -> R.string.challenge_status_invited
    FamilyChallengeMembershipStatus.ACTIVE -> R.string.challenge_status_active
    FamilyChallengeMembershipStatus.DECLINED -> R.string.challenge_status_declined
    FamilyChallengeMembershipStatus.LEFT -> R.string.challenge_status_left
    FamilyChallengeMembershipStatus.REVOKED -> R.string.challenge_status_revoked
    FamilyChallengeMembershipStatus.EXPIRED -> R.string.challenge_status_expired
}
