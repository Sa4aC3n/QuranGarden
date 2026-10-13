package com.qurangarden.app.feature

import com.qurangarden.core.journey.FamilyChallenge
import com.qurangarden.core.journey.FamilyChallengeFocus
import com.qurangarden.core.journey.FamilyChallengeInvitation
import com.qurangarden.core.journey.FamilyChallengeMembershipStatus
import com.qurangarden.core.journey.FamilyChallengePrivateProgress
import com.qurangarden.core.model.ChildId
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

/** Presentation scope checks. Actual PIN, Room, navigation and restore need integration tests. */
class FamilyChallengePanelModelTest {
    private fun id(n: Int): UUID = UUID.fromString("00000000-0000-4000-8000-${n.toString().padStart(12, '0')}")
    private val child = ChildId(id(3))
    private val now = Instant.parse("2026-10-13T09:00:00Z")
    private val scope = FamilyChallengePanelScope(id(1), child, securityEpoch = 2, familyEpoch = 7)
    private fun challenge() = FamilyChallenge(id(10), id(1), id(2), FamilyChallengeFocus.VERIFIED_RECALL, 7, 3, now)
    private fun invitation() = FamilyChallengeInvitation(id(11), id(10), id(1), child, id(2), "Green Palm", id(12),
        now.plusSeconds(1), "a".repeat(64), now.plusSeconds(3600))
    private fun item(status: FamilyChallengeMembershipStatus = FamilyChallengeMembershipStatus.INVITED,
        progress: List<FamilyChallengePrivateProgress> = emptyList(), cancelled: Boolean = false, canUpdate: Boolean = false) =
        FamilyChallengePanelItem(challenge(), 3, invitation(), status, progress, cancelled, canUpdate)
    private fun progress() = FamilyChallengePrivateProgress(id(1), id(10), id(11), child, "Green Palm", 1, 3, FamilyChallengeMembershipStatus.ACTIVE)

    @Test fun scopeCarriesBothFamilyAndSecurityEpochAndRejectsInvalidValues() {
        assertNotEquals(scope, scope.copy(securityEpoch = 3))
        assertNotEquals(scope, scope.copy(familyEpoch = 8))
        assertNotEquals(scope, scope.copy(childId = ChildId(id(4))))
        assertThrows(IllegalArgumentException::class.java) { scope.copy(securityEpoch = -1) }
        assertThrows(IllegalArgumentException::class.java) { scope.copy(familyEpoch = -1) }
    }

    @Test fun parentPanelRejectsForeignFamilyOwnerOrSelectedChild() {
        assertThrows(IllegalArgumentException::class.java) {
            ParentFamilyChallengePanelState(scope.copy(familyId = id(90)), id(2), listOf(item()), now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ParentFamilyChallengePanelState(scope, id(90), listOf(item()), now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ParentFamilyChallengePanelState(scope.copy(childId = ChildId(id(90))), id(2), listOf(item()), now)
        }
    }

    @Test fun childPanelRejectsForeignFamilyParticipantOrParentManagementFlag() {
        assertThrows(IllegalArgumentException::class.java) {
            ChildFamilyChallengePanelState(scope.copy(familyId = id(90)), listOf(item()), now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ChildFamilyChallengePanelState(scope.copy(childId = ChildId(id(90))), listOf(item()), now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ChildFamilyChallengePanelState(scope, listOf(item(canUpdate = true)), now)
        }
    }

    @Test fun invitedExitedAndCancelledChildrenCannotReceiveOtherParticipantProgress() {
        listOf(FamilyChallengeMembershipStatus.INVITED, FamilyChallengeMembershipStatus.DECLINED,
            FamilyChallengeMembershipStatus.LEFT, FamilyChallengeMembershipStatus.REVOKED,
            FamilyChallengeMembershipStatus.EXPIRED).forEach { status ->
            assertThrows(IllegalArgumentException::class.java) {
                ChildFamilyChallengePanelState(scope, listOf(item(status, listOf(progress()))), now)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ChildFamilyChallengePanelState(scope, listOf(item(FamilyChallengeMembershipStatus.ACTIVE, listOf(progress()), cancelled = true)), now)
        }
        assertEquals(1, ChildFamilyChallengePanelState(scope,
            listOf(item(FamilyChallengeMembershipStatus.ACTIVE, listOf(progress()))), now).items.single().progress.size)
    }

    @Test fun invalidInvitationAndDuplicateParticipantCardsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallengePanelItem(challenge(), 3, invitation().copy(challengeId = id(90)), FamilyChallengeMembershipStatus.INVITED)
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallengePanelItem(challenge(), 3, invitation(), null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ChildFamilyChallengePanelState(scope, listOf(item(), item()), now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            item(FamilyChallengeMembershipStatus.ACTIVE, listOf(progress(), progress()))
        }
        assertThrows(IllegalArgumentException::class.java) {
            item(FamilyChallengeMembershipStatus.ACTIVE, listOf(progress().copy(familyId = id(90))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            item(FamilyChallengeMembershipStatus.ACTIVE, listOf(progress().copy(challengeId = id(90))))
        }
    }

    @Test fun retainedPanelListsCannotBeChangedAfterScopeValidation() {
        val rows = mutableListOf(item())
        val state = ChildFamilyChallengePanelState(scope, rows, now)
        rows.clear()
        assertEquals(1, state.items.size)
        assertThrows(UnsupportedOperationException::class.java) { (state.items as MutableList<*>).clear() }
        val items = mutableListOf(progress())
        val card = item(FamilyChallengeMembershipStatus.ACTIVE, items)
        items.clear()
        assertEquals(1, card.progress.size)
        assertThrows(UnsupportedOperationException::class.java) { (card.progress as MutableList<*>).clear() }
    }

    @Test fun setupDraftCannotIntroduceExtendedDurationOrPressureTarget() {
        assertThrows(IllegalArgumentException::class.java) { FamilyChallengeDraft(FamilyChallengeFocus.VERIFIED_RECALL, 30, 3) }
        assertThrows(IllegalArgumentException::class.java) { FamilyChallengeDraft(FamilyChallengeFocus.VERIFIED_RECALL, 7, 29) }
        assertThrows(IllegalArgumentException::class.java) { FamilyChallengeDraft(FamilyChallengeFocus.VERIFIED_RECALL, 7, 0) }
    }
}
