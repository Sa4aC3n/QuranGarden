package com.qurangarden.app.feature

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.qurangarden.app.R
import com.qurangarden.core.journey.FamilyChallenge
import com.qurangarden.core.journey.FamilyChallengeFocus

/** Only a scoped fresh parent gate renders private consent and exact immutable action details. */
@Composable
fun FamilyChallengeConfirmationDetails(request: FamilyChallengeConfirmationRequest) {
    when (val command = request.command) {
        is FamilyChallengeParentCommand.Create -> {
            Text(stringResource(R.string.challenge_confirm_create))
            Text(stringResource(command.draft.focus.confirmationFocus()))
            Text(stringResource(R.string.challenge_duration, command.draft.durationDays))
            Text(stringResource(R.string.challenge_goal, command.draft.targetCount))
        }
        is FamilyChallengeParentCommand.Invite -> {
            Text(stringResource(R.string.challenge_confirm_invite))
            ChallengeConfirmationSummary(command.challenge, command.displayedTarget)
            Text(stringResource(R.string.challenge_alias_value, command.alias))
        }
        is FamilyChallengeParentCommand.UpdateGoal -> {
            Text(stringResource(R.string.challenge_confirm_goal))
            ChallengeConfirmationSummary(command.challenge, command.displayedTarget)
            Text(stringResource(R.string.challenge_goal_new, command.target))
        }
        is FamilyChallengeParentCommand.Revoke -> {
            Text(stringResource(R.string.challenge_confirm_revoke))
            Text(stringResource(R.string.challenge_alias_value, command.invitation.alias))
        }
        is FamilyChallengeParentCommand.Cancel -> {
            Text(stringResource(R.string.challenge_confirm_cancel))
            Text(stringResource(command.challenge.focus.confirmationFocus()))
            Text(stringResource(R.string.challenge_duration, command.challenge.durationDays))
        }
    }
}

@Composable private fun ChallengeConfirmationSummary(challenge: FamilyChallenge, target: Int) {
    Text(stringResource(challenge.focus.confirmationFocus()))
    Text(stringResource(R.string.challenge_duration, challenge.durationDays))
    Text(stringResource(R.string.challenge_goal, target))
}

private fun FamilyChallengeFocus.confirmationFocus() = when (this) {
    FamilyChallengeFocus.VERIFIED_RECALL -> R.string.challenge_verified_recall
    FamilyChallengeFocus.CONNECTED_PASSAGE -> R.string.challenge_connected_passage
}
