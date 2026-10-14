package com.qurangarden.app.feature

import com.qurangarden.app.data.StoredFamilyChallengeState
import com.qurangarden.core.journey.*
import com.qurangarden.core.model.ChildId
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class FamilyChallengeProjectionTest {
    private fun id(n: Int) = UUID.fromString("00000000-0000-4000-8000-${n.toString().padStart(12, '0')}")
    private val at = Instant.parse("2026-10-13T12:00:00Z")
    private val family = id(1)
    private val child = ChildId(id(2))
    private val other = ChildId(id(3))
    private val scope = FamilyChallengePanelScope(family, child, 7, 11)
    private val challenge = FamilyChallenge(id(4), family, family, FamilyChallengeFocus.VERIFIED_RECALL, 7, 3, at)
    private val own = FamilyChallengeInvitation(id(5), challenge.id, family, child, family, "Green Palm", id(6),
        at.plusSeconds(1), "a".repeat(64), at.plusSeconds(3600))
    private val second = FamilyChallengeInvitation(id(7), challenge.id, family, other, family, "Blue Sky", id(8),
        at.plusSeconds(1), "b".repeat(64), at.plusSeconds(3600))
    private fun ledger(accepted: Boolean = true): FamilyChallengeLedger = FamilyChallengeLedger(family,
        challenges = listOf(challenge), invitations = listOf(own, second), acceptances = if (accepted) listOf(
            FamilyChallengeAcceptance(own.id, child, at.plusSeconds(2), 3),
            FamilyChallengeAcceptance(second.id, other, at.plusSeconds(2), 3)) else emptyList())
    private fun project(ledger: FamilyChallengeLedger = ledger(), names: Set<String> = setOf("Amal", "Noor")) =
        FamilyChallengeProjection.prepare(StoredFamilyChallengeState(ledger, FamilyChallengeEvidenceStore()), scope,
            at.plusSeconds(10), false, names)

    @Test fun invitedAndExitedChildNeverReceiveOtherAliasesOrPrivateBoard() {
        val invited = project(ledger(false)).child!!.items.single()
        assertEquals(child, invited.invitation!!.childId)
        assertTrue(invited.progress.isEmpty())
        val exit = FamilyChallengeExit(id(9), own.id, child, FamilyChallengeExitKind.LEFT, at.plusSeconds(3))
        val exited = FamilyChallenges.leave(ledger(), FamilyChallengeActor.Child(family, child), exit)
        val panel = project(exited).child!!.items.single()
        assertEquals(FamilyChallengeMembershipStatus.LEFT, panel.membership)
        assertTrue(panel.progress.isEmpty())
    }

    @Test fun activeParticipantGetsOnlyPrivateAliasesAndCancelledBoardIsRemoved() {
        val panel = project().child!!.items.single()
        assertEquals(setOf("Green Palm", "Blue Sky"), panel.progress.map { it.alias }.toSet())
        assertTrue(panel.progress.all { it.completed == 0 })
        val cancelled = FamilyChallenges.cancel(ledger(), FamilyChallengeActor.Parent(family, family),
            FamilyChallengeCancellation(id(10), challenge.id, family, at.plusSeconds(4)))
        assertTrue(project(cancelled).child!!.items.single().progress.isEmpty())
    }

    @Test fun renamedRealNameCollisionHoldsDisplayButKeepsDeclineAndLeaveAvailable() {
        val renamed = project(names = setOf("Green Palm", "Noor"))
        val item = renamed.child!!.items.single()
        assertTrue(item.aliasNeedsParentReview)
        assertTrue(item.privateProgressUnavailable)
        assertTrue(item.progress.isEmpty())
        assertEquals(FamilyChallengeMembershipStatus.ACTIVE, item.membership)
        assertEquals(own.id, item.invitation!!.id)
        val declined = project(ledger(false), setOf("Green Palm", "Noor")).child!!.items.single()
        assertEquals(FamilyChallengeMembershipStatus.INVITED, declined.membership)
        assertTrue(declined.aliasNeedsParentReview)
        val leave = FamilyChallengeExit(id(11), own.id, child, FamilyChallengeExitKind.LEFT, at.plusSeconds(5))
        val exited = FamilyChallenges.leave(ledger(), FamilyChallengeActor.Child(family, child), leave)
        assertEquals(FamilyChallengeMembershipStatus.LEFT, project(exited, setOf("Green Palm")).child!!.items.single().membership)
    }

    @Test fun foreignFamilyAndUninvitedChildCannotBorrowPrivateBoard() {
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallengeProjection.prepare(StoredFamilyChallengeState(ledger(), FamilyChallengeEvidenceStore()),
                scope.copy(familyId = id(99)), at.plusSeconds(10), false, emptySet())
        }
        val uninvited = FamilyChallengeProjection.prepare(StoredFamilyChallengeState(ledger(), FamilyChallengeEvidenceStore()),
            scope.copy(childId = ChildId(id(98))), at.plusSeconds(10), false, emptySet())
        assertTrue(uninvited.child!!.items.isEmpty())
        assertNull(uninvited.parent)
    }
}
