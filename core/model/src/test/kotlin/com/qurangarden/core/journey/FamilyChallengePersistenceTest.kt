package com.qurangarden.core.journey

import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.learning.EarnedStarGrant
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ProgressKey
import java.nio.ByteBuffer
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class FamilyChallengePersistenceTest {
    private fun id(n: Int) = UUID.fromString("00000000-0000-4000-8000-${n.toString().padStart(12, '0')}")
    private val family = id(1)
    private val parent = FamilyChallengeActor.Parent(family, family)
    private val child = ChildId(id(3))
    private val sibling = ChildId(id(4))
    private val at = Instant.parse("2026-10-13T09:00:00Z")
    private fun actor(owner: ChildId) = FamilyChallengeActor.Child(family, owner)
    private fun evidence(owner: ChildId, key: String) = RecallEvidence(key, ProgressKey(owner, AyahKey(1, 1)),
        true, true, true, at.plusSeconds(3))
    private fun populated(): FamilyChallengeLedger {
        var ledger = FamilyChallenges.create(FamilyChallengeLedger(family), parent,
            FamilyChallenge(id(10), family, family, FamilyChallengeFocus.VERIFIED_RECALL, 7, 3, at))
        listOf(child to "Green Palm", sibling to "Blue River").forEachIndexed { index, (owner, alias) ->
            val invite = FamilyChallengeInvitation(id(11 + index), id(10), family, owner, family, alias,
                id(21 + index), at.plusSeconds(1), (index + 1).toString().repeat(64), at.plusSeconds(3600))
            ledger = FamilyChallenges.invite(ledger, parent, invite, setOf(child, sibling), emptySet())
            ledger = FamilyChallenges.accept(ledger, actor(owner), invite.id, invite.code, at.plusSeconds(2), 3)
            ledger = FamilyChallenges.submitRecall(ledger, actor(owner), invite.id,
                evidence(owner, "event-${owner.value}"), at.plusSeconds(4))
        }
        return ledger
    }
    private fun storedEvidence(recalls: List<RecallEvidence> = emptyList()) = FamilyChallengeEvidenceStore(recalls,
        creditedRecalls = recalls.mapIndexed { ordinal, recall -> EarnedStarGrant(recall.key.childId,
            recall.eventId, recall.key.ayah, 1, recall.occurredAt, ordinal + 1) })
    private fun store() = storedEvidence(listOf(evidence(child, "event-${child.value}"),
        evidence(sibling, "event-${sibling.value}")))

    @Test fun inertCodecPreservesCompleteFamilyMembershipConsentAndActualEvidenceReferences() {
        val ledger = populated().validateAgainst(store())
        val bytes = FamilyChallengeCodec.encode(ledger)
        val restored = FamilyChallengeCodec.decode(bytes).validateAgainst(store())
        assertEquals(ledger, restored); assertEquals(ledger.hashCode(), restored.hashCode())
        assertArrayEquals(bytes, FamilyChallengeCodec.encode(restored))
        assertEquals(2, restored.contributions.size)
        assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("real child name"))
    }

    @Test fun emptyAndTerminalLedgersRoundTripWithoutRemovingCancellationOrExit() {
        assertEquals(FamilyChallengeLedger(family), FamilyChallengeCodec.decode(FamilyChallengeCodec.encode(FamilyChallengeLedger(family))))
        var ledger = FamilyChallenges.leave(populated(), actor(child), FamilyChallengeExit(id(40), id(11), child,
            FamilyChallengeExitKind.LEFT, at.plusSeconds(5)))
        ledger = FamilyChallenges.cancel(ledger, parent, FamilyChallengeCancellation(id(41), id(10), family, at.plusSeconds(6)))
        val restored = FamilyChallengeCodec.decode(FamilyChallengeCodec.encode(ledger))
        assertEquals(ledger, restored)
        assertTrue(restored.cancelled(id(10)))
        assertEquals(FamilyChallengeMembershipStatus.LEFT, restored.membership(id(11), at.plusSeconds(7)))
    }

    @Test fun truncatedUnsupportedOversizedAndTrailingDataFailBeforeAStateCanBeImported() {
        val bytes = FamilyChallengeCodec.encode(populated())
        listOf(byteArrayOf(), bytes.copyOf(7), bytes.copyOf(bytes.size - 1), bytes + byteArrayOf(0),
            bytes.copyOf().also { ByteBuffer.wrap(it).putInt(4, 2) },
            bytes.copyOf().also { ByteBuffer.wrap(it).putInt(0, 0) }, ByteArray(FamilyChallengeCodec.MAX_BYTES + 1))
            .forEach { invalid -> assertThrows(Exception::class.java) { FamilyChallengeCodec.decode(invalid) } }
    }

    @Test fun MaliciousCountsAndUnknownFocusAreRejectedBeforeLargeAllocations() {
        val bytes = FamilyChallengeCodec.encode(populated())
        listOf(Int.MAX_VALUE, -1, FamilyChallenges.MAX_RECORDS + 1).forEach { count ->
            assertThrows(IllegalArgumentException::class.java) {
                FamilyChallengeCodec.decode(bytes.copyOf().also { ByteBuffer.wrap(it).putInt(24, count) })
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallengeCodec.decode(bytes.copyOf().also { ByteBuffer.wrap(it).putInt(60, 99) })
        }
    }

    @Test fun deletingOneChildPurgesTheirAliasAndPrivateRowsWhileRetainingSiblingChallengeProgress() {
        val deleted = FamilyChallenges.forgetChildren(populated(), setOf(child))
        assertEquals(setOf(child), deleted.deletedChildren)
        assertEquals(listOf(sibling), deleted.invitations.map { it.childId })
        assertEquals(listOf(sibling), deleted.acceptances.map { it.childId })
        assertEquals(listOf(sibling), deleted.contributions.map { it.childId })
        assertEquals(1, deleted.challenges.size)
        assertFalse(FamilyChallengeCodec.encode(deleted).toString(Charsets.ISO_8859_1).contains("Green Palm"))
        assertEquals(1, FamilyChallenges.privateLeaderboard(deleted, actor(sibling), id(10), at.plusSeconds(7), store()).single().completed)
    }

    @Test fun deletedUuidTombstonesDominateStaleAliasMembershipAndEvidenceInBothMergeOrders() {
        val stale = populated()
        val deleted = FamilyChallenges.forgetChildren(stale, setOf(child))
        val forward = FamilyChallenges.merge(deleted, stale)
        val reverse = FamilyChallenges.merge(stale, deleted)
        assertEquals(forward, reverse)
        assertEquals(deleted.deletedChildren, forward.deletedChildren)
        assertTrue(forward.invitations.none { it.childId == child })
        assertTrue(forward.contributions.none { it.childId == child })
        assertEquals(1, forward.invitations.size)
        assertEquals(forward, FamilyChallenges.merge(forward, forward))
        assertEquals(forward, FamilyChallengeCodec.decode(FamilyChallengeCodec.encode(forward)))
    }

    @Test fun staleErasedPrivatePayloadDoesNotBlockSiblingReconciliationOrResurrectItsAlias() {
        val stale = populated()
        val changedErasedAlias = stale.changed(invitations = stale.invitations.map {
            if (it.childId == child) it.copy(alias = "Different Palm") else it
        })
        val result = FamilyChallenges.merge(FamilyChallenges.forgetChildren(stale, setOf(child)), changedErasedAlias)
        assertEquals(listOf("Blue River"), result.invitations.map { it.alias })
    }

    @Test fun deletedChildCannotBeReinvitedWithANewInvitationOrConsentIdentity() {
        val ledger = FamilyChallenges.forgetChildren(populated(), setOf(child))
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.invite(ledger, parent, FamilyChallengeInvitation(id(70), id(10), family, child, family,
                "New Palm", id(71), at.plusSeconds(10), "c".repeat(64), at.plusSeconds(3600)), setOf(child, sibling), emptySet())
        }
    }

    @Test fun terminalDeletedParticipantCannotReadOthersPrivateLeaderboard() {
        val ledger = FamilyChallenges.forgetChildren(populated(), setOf(child))
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.privateLeaderboard(ledger, actor(child), id(10), at.plusSeconds(10), store())
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.privateLeaderboard(populated(), parent.copy(familyId = id(90)), id(10), at.plusSeconds(10), store())
        }
    }

    @Test fun privateBoardOrdersOnlyActualCappedVerifiedProgressAndEqualResultsRemainTied() {
        val ledger = FamilyChallenges.submitRecall(populated(), actor(child), id(11), evidence(child, "second-event"), at.plusSeconds(4))
        val evidence = storedEvidence(listOf(evidence(child, "event-${child.value}"),
            evidence(sibling, "event-${sibling.value}"), evidence(child, "second-event")))
        val ordered = FamilyChallenges.privateLeaderboard(ledger, actor(sibling), id(10), at.plusSeconds(10), evidence)
        assertEquals(listOf(2, 1), ordered.map { it.completed })
        assertEquals(listOf("Green Palm", "Blue River"), ordered.map { it.alias })
        val tied = FamilyChallenges.privateLeaderboard(populated(), parent, id(10), at.plusSeconds(10), store())
        assertEquals(listOf(1, 1), tied.map { it.completed })
        assertEquals(listOf("Blue River", "Green Palm"), tied.map { it.alias })
    }

    @Test fun restoredContributionsCannotAcquireScoresWithoutTheirOwnedStoredEvidence() {
        val restored = FamilyChallengeCodec.decode(FamilyChallengeCodec.encode(populated()))
        assertThrows(IllegalArgumentException::class.java) { restored.validateAgainst(storedEvidence()) }
        val replaced = evidence(child, "event-${child.value}").copy(parentConfirmed = false)
        assertThrows(IllegalArgumentException::class.java) {
            restored.validateAgainst(storedEvidence(listOf(replaced, evidence(sibling, "event-${sibling.value}"))))
        }
    }

    @Test fun deletionSetIsImmutableAndCannotCoexistWithThatChildsPrivateRows() {
        val input = mutableSetOf(child)
        val ledger = FamilyChallengeLedger(family, deletedChildren = input)
        input.clear(); assertEquals(setOf(child), ledger.deletedChildren)
        assertThrows(UnsupportedOperationException::class.java) { (ledger.deletedChildren as MutableSet<*>).clear() }
        assertThrows(IllegalArgumentException::class.java) { populated().changed(deletedChildren = setOf(child)) }
    }

    @Test fun reservedCapacityKeepsWithdrawCancellationAndChildDeletionAvailableAtTheAcceptedLimit() {
        val seed = populated()
        val extras = (0 until 49_994).map { n -> FamilyChallenge(id(1000 + n), family, family,
            FamilyChallengeFocus.VERIFIED_RECALL, 7, 3, at) }
        val full = FamilyChallengeLedger(family, seed.challenges + extras, seed.invitations,
            seed.acceptances, seed.exits, seed.cancellations, seed.contributions, seed.goalUpdates)
        val base = full.challenges.size + full.invitations.size + full.acceptances.size + full.contributions.size
        assertEquals(FamilyChallenges.MAX_RECORDS, base + full.requiredTerminalSlots())
        FamilyChallengeCodec.encode(full)
        assertThrows(FamilyChallengeCapacityException::class.java) {
            FamilyChallenges.submitRecall(full, actor(child), id(11), evidence(child, "extra-credit"), at.plusSeconds(4))
        }
        val left = FamilyChallenges.leave(full, actor(child), FamilyChallengeExit(id(80), id(11), child,
            FamilyChallengeExitKind.LEFT, at.plusSeconds(5)))
        val cancelled = FamilyChallenges.cancel(left, parent,
            FamilyChallengeCancellation(id(81), id(10), family, at.plusSeconds(6)))
        val deleted = FamilyChallenges.forgetChildren(cancelled, setOf(child))
        assertEquals(setOf(child), deleted.deletedChildren)
        assertTrue(deleted.cancelled(id(10)))
        assertEquals(deleted, FamilyChallengeCodec.decode(FamilyChallengeCodec.encode(deleted)))
    }
}
