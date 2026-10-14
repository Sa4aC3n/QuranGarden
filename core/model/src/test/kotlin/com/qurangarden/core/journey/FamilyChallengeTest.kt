package com.qurangarden.core.journey

import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.learning.EarnedStarGrant
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ProgressKey
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class FamilyChallengeTest {
    private val family = id(1)
    private val parent = FamilyChallengeActor.Parent(family, id(2))
    private val child = ChildId(id(3))
    private val other = ChildId(id(4))
    private val actor = FamilyChallengeActor.Child(family, child)
    private val at = Instant.parse("2026-10-13T09:00:00Z")
    private fun id(n: Int): UUID = UUID.fromString("00000000-0000-4000-8000-${n.toString().padStart(12, '0')}")
    private fun challenge(focus: FamilyChallengeFocus = FamilyChallengeFocus.VERIFIED_RECALL) =
        FamilyChallenge(id(10), family, parent.parentId, focus, 7, 3, at)
    private fun invite(alias: String = "Green Palm", invitee: ChildId = child, n: Int = 11) =
        FamilyChallengeInvitation(id(n), id(10), family, invitee, parent.parentId, alias, id(n + 100),
            at.plusSeconds(1), n.toString(16).padStart(64, '0'), at.plusSeconds(3600))
    private fun created(focus: FamilyChallengeFocus = FamilyChallengeFocus.VERIFIED_RECALL) =
        FamilyChallenges.create(FamilyChallengeLedger(family), parent, challenge(focus))
    private fun invited(focus: FamilyChallengeFocus = FamilyChallengeFocus.VERIFIED_RECALL) =
        FamilyChallenges.invite(created(focus), parent, invite(), setOf(child, other), setOf("Aisha", "Omar"))
    private fun accepted(focus: FamilyChallengeFocus = FamilyChallengeFocus.VERIFIED_RECALL) =
        FamilyChallenges.accept(invited(focus), actor, id(11), invite().code, at.plusSeconds(2), 3)
    private fun recall(event: String = "real-recall", owner: ChildId = child, time: Instant = at.plusSeconds(3)) =
        RecallEvidence(event, ProgressKey(owner, AyahKey(1, 1)), true, true, true, time)
    private fun passage(event: String = "real-passage", owner: ChildId = child) = PassageRecallEvidence(
        event, owner, PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 3, 3),
        hiddenText = true, continuous = true, assisted = false, succeeded = true, parentConfirmed = true,
        occurredAt = at.plusSeconds(3))
    /** Synthetic durable credit fixtures; actual application grants come only from ReviewEngine. */
    private fun storedEvidence(recalls: List<RecallEvidence> = emptyList(),
        passages: List<PassageRecallEvidence> = emptyList()) = FamilyChallengeEvidenceStore(recalls, passages,
        recalls.mapIndexed { ordinal, recall -> EarnedStarGrant(recall.key.childId, recall.eventId,
            recall.key.ayah, 1, recall.occurredAt, ordinal + 1) })
    private fun contributed() = FamilyChallenges.submitRecall(accepted(), actor, id(11), recall(), at.plusSeconds(4))

    @Test fun onlyOwnerInSameFamilyCanCreateUpdateInviteRevokeOrCancel() {
        val foreignParent = parent.copy(parentId = id(90))
        val foreignFamily = parent.copy(familyId = id(91))
        listOf(foreignParent, foreignFamily).forEach { outsider ->
            assertThrows(IllegalArgumentException::class.java) {
                FamilyChallenges.create(FamilyChallengeLedger(family), outsider, challenge())
            }
            assertThrows(IllegalArgumentException::class.java) {
                FamilyChallenges.updateGoal(created(), outsider, FamilyChallengeGoalUpdate(id(50), id(10), outsider.parentId, 2, at.plusSeconds(1)))
            }
            assertThrows(IllegalArgumentException::class.java) {
                FamilyChallenges.invite(created(), outsider, invite(), setOf(child), emptySet())
            }
            assertThrows(IllegalArgumentException::class.java) {
                FamilyChallenges.revoke(invited(), outsider, FamilyChallengeExit(id(50), id(11), child,
                    FamilyChallengeExitKind.REVOKED, at.plusSeconds(2), outsider.parentId))
            }
            assertThrows(IllegalArgumentException::class.java) {
                FamilyChallenges.cancel(created(), outsider, FamilyChallengeCancellation(id(50), id(10), outsider.parentId, at.plusSeconds(2)))
            }
        }
    }

    @Test fun invitationRequiresExistingLocalChildFreshConsentAndMatchingOwner() {
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.invite(created(), parent, invite(), setOf(other), emptySet())
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.invite(created(), parent, invite().copy(parentId = id(92)), setOf(child), emptySet())
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.invite(created(), parent, invite().copy(familyId = id(92)), setOf(child), emptySet())
        }
        assertThrows(IllegalArgumentException::class.java) {
            invite().copy(consentAt = at.plusSeconds(3600))
        }
    }

    @Test fun aliasesRejectRealNameWordsContactDetailsControlsAndBlankText() {
        listOf("Aisha", "Omar Palm", "aisha@example.com", "+20101234567", "Palm 23", "http://garden", " ", "Palm\nLeaf", "Palm\u200bLeaf")
            .forEach { value -> assertThrows(IllegalArgumentException::class.java) {
                FamilyChallenges.validateAlias(value, setOf("Aisha", "Omar"))
            } }
        FamilyChallenges.validateAlias("Green Palm", setOf("Aisha", "Omar"))
        FamilyChallenges.validateAlias("النخلة الخضراء", setOf("عمر", "عائشة"))
    }

    @Test fun aliasesAreUniqueIgnoringCaseWhitespaceAndDiacritics() {
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.invite(invited(), parent, invite("GREEN  PALM", other, 12), setOf(child, other), emptySet())
        }
        val accented = FamilyChallenges.invite(created(), parent, invite("Gréen Palm"), setOf(child), emptySet())
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.invite(accented, parent, invite("Green Palm", other, 12), setOf(other), emptySet())
        }
    }

    @Test fun durationTargetsInvitationSizeAndTimesAreBounded() {
        listOf(1, 6, 8, 15, 365).forEach { days ->
            assertThrows(IllegalArgumentException::class.java) { challenge().copy(durationDays = days) }
        }
        listOf(0, -1, 29, Int.MAX_VALUE).forEach { target ->
            assertThrows(IllegalArgumentException::class.java) { challenge().copy(targetCount = target) }
        }
        assertEquals(at.plus(14, ChronoUnit.DAYS), challenge().copy(durationDays = 14).endsAt)
        assertThrows(IllegalArgumentException::class.java) { invite().copy(code = "short") }
        assertThrows(IllegalArgumentException::class.java) { invite().copy(expiresAt = at.plus(2, ChronoUnit.DAYS)) }
        assertThrows(IllegalArgumentException::class.java) { challenge().copy(createdAt = Instant.EPOCH.minusMillis(1)) }
        assertThrows(IllegalArgumentException::class.java) { challenge().copy(createdAt = at.plusNanos(1)) }
    }

    @Test fun generatedCodesAreOpaqueFullLengthAndDifferent() {
        val first = FamilyChallenges.newInvitationCode()
        val second = FamilyChallenges.newInvitationCode()
        assertTrue(first.matches(Regex("[0-9a-f]{64}")))
        assertTrue(second.matches(Regex("[0-9a-f]{64}")))
        assertNotEquals(first, second)
    }

    @Test fun onlyTheBoundChildCanAcceptWithCorrectLocalCodeBeforeExpiry() {
        listOf(actor.copy(childId = other), actor.copy(familyId = id(91))).forEach { outsider ->
            assertThrows(IllegalArgumentException::class.java) {
                FamilyChallenges.accept(invited(), outsider, id(11), invite().code, at.plusSeconds(2), 3)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.accept(invited(), actor, id(11), "f".repeat(64), at.plusSeconds(2), 3)
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.accept(invited(), actor, id(11), invite().code, at.plusSeconds(3600), 3)
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.accept(invited(), actor, id(11), invite().code, at, 3)
        }
    }

    @Test fun declinedInvitationCannotBeReacceptedOrReinvited() {
        val declined = FamilyChallenges.leave(invited(), actor, FamilyChallengeExit(id(50), id(11), child,
            FamilyChallengeExitKind.DECLINED, at.plusSeconds(2)))
        assertEquals(FamilyChallengeMembershipStatus.DECLINED, declined.membership(id(11), at.plusSeconds(3)))
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.accept(declined, actor, id(11), invite().code, at.plusSeconds(3), 3)
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.invite(declined, parent, invite("Blue Palm", child, 12), setOf(child), emptySet())
        }
    }

    @Test fun leftParticipantCannotActForAnotherChildOrResumeViaReplay() {
        val exited = FamilyChallenges.leave(accepted(), actor, FamilyChallengeExit(id(50), id(11), child,
            FamilyChallengeExitKind.LEFT, at.plusSeconds(3)))
        val replay = FamilyChallenges.accept(exited, actor, id(11), invite().code, at.plusSeconds(2), 3)
        assertEquals(FamilyChallengeMembershipStatus.LEFT, replay.membership(id(11), at.plusSeconds(4)))
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.submitRecall(replay, actor, id(11), recall(), at.plusSeconds(4))
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.leave(accepted(), actor.copy(childId = other), FamilyChallengeExit(id(51), id(11), other,
                FamilyChallengeExitKind.LEFT, at.plusSeconds(3)))
        }
    }

    @Test fun revokeDominatesStaleAcceptanceInEitherMergeOrder() {
        val staleAccepted = accepted()
        val revoked = FamilyChallenges.revoke(invited(), parent, FamilyChallengeExit(id(50), id(11), child,
            FamilyChallengeExitKind.REVOKED, at.plusSeconds(3), parent.parentId))
        val first = FamilyChallenges.merge(staleAccepted, revoked)
        val second = FamilyChallenges.merge(revoked, staleAccepted)
        assertEquals(FamilyChallengeMembershipStatus.REVOKED, first.membership(id(11), at.plusSeconds(4)))
        assertEquals(first.exits, second.exits)
        assertEquals(first.acceptances, second.acceptances)
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.privateProgress(first, actor, id(10), at.plusSeconds(4), storedEvidence())
        }
    }

    @Test fun cancellationIsMonotonicAndBlocksNewInvitesContributionsAndChildAudience() {
        val cancelled = FamilyChallenges.cancel(accepted(), parent, FamilyChallengeCancellation(id(50), id(10), parent.parentId, at.plusSeconds(3)))
        val merged = FamilyChallenges.merge(cancelled, accepted())
        assertTrue(merged.cancelled(id(10)))
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.submitRecall(merged, actor, id(11), recall(), at.plusSeconds(4))
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.privateProgress(merged, actor, id(10), at.plusSeconds(4), storedEvidence())
        }
    }

    @Test fun verifiedRecallIsDerivedFromActualStoredEvidenceAndDeduplicatedOnRetry() {
        val once = contributed()
        assertEquals(1, once.contributions.size)
        assertSame(once, FamilyChallenges.submitRecall(once, actor, id(11), recall(), at.plusSeconds(10)))
        val board = FamilyChallenges.privateProgress(once, actor, id(10), at.plusSeconds(5), storedEvidence(listOf(recall())))
        assertEquals(1, board.single().completed)
        assertEquals("Green Palm", board.single().alias)
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.privateProgress(once, actor, id(10), at.plusSeconds(5), storedEvidence())
        }
    }

    @Test fun revealedDisconnectedAndUnconfirmedRecallCannotContribute() {
        listOf(recall().copy(recalledWithoutText = false), recall().copy(connectedRecall = false), recall().copy(parentConfirmed = false))
            .forEach { invalid -> assertThrows(IllegalArgumentException::class.java) {
                FamilyChallenges.submitRecall(accepted(), actor, id(11), invalid, at.plusSeconds(4))
            } }
    }

    @Test fun foreignChildEvidenceAndChangedImmutableIdentityAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.submitRecall(accepted(), actor, id(11), recall(owner = other), at.plusSeconds(4))
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.submitRecall(contributed(), actor, id(11), recall(time = at.plusSeconds(4)), at.plusSeconds(5))
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.submitPassage(contributed(), actor, id(11), passage(event = recall().eventId), at.plusSeconds(4))
        }
    }

    @Test fun passageFocusRequiresTrueVerifiedPassageRatherThanPerAyahBoolean() {
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.submitRecall(accepted(FamilyChallengeFocus.CONNECTED_PASSAGE), actor, id(11), recall(), at.plusSeconds(4))
        }
        val once = FamilyChallenges.submitPassage(accepted(FamilyChallengeFocus.CONNECTED_PASSAGE), actor, id(11), passage(), at.plusSeconds(4))
        assertEquals(1, FamilyChallenges.privateProgress(once, parent, id(10), at.plusSeconds(5),
            storedEvidence(passages = listOf(passage()))).single().completed)
    }

    @Test fun failedAssistedRevealedInterruptedAndUnconfirmedPassageCannotContribute() {
        listOf(passage().copy(hiddenText = false), passage().copy(continuous = false), passage().copy(assisted = true),
            passage().copy(succeeded = false), passage().copy(parentConfirmed = false)).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                FamilyChallenges.submitPassage(accepted(), actor, id(11), invalid, at.plusSeconds(4))
            }
        }
    }

    @Test fun evidenceBeforeAcceptanceAfterDeadlineOrFromUnacceptedInviteCannotContribute() {
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.submitRecall(accepted(), actor, id(11), recall(time = at.plusSeconds(1)), at.plusSeconds(4))
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.submitRecall(accepted(), actor, id(11), recall(), challenge().endsAt)
        }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.submitRecall(invited(), actor, id(11), recall(), at.plusSeconds(4))
        }
    }

    @Test fun goalCanBeUpdatedBeforeAcceptanceButCannotPressureAcceptedParticipants() {
        val update = FamilyChallengeGoalUpdate(id(50), id(10), parent.parentId, 2, at.plusMillis(1500))
        val revised = FamilyChallenges.updateGoal(invited(), parent, update)
        assertEquals(2, revised.target(id(10)))
        val joined = FamilyChallenges.accept(revised, actor, id(11), invite().code, at.plusSeconds(2), 2)
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.updateGoal(joined, parent, update.copy(id = id(51), occurredAt = at.plusSeconds(3)))
        }
        // A concurrent offline edit after acceptance is retained but cannot change the agreed goal.
        val offlineUpdate = FamilyChallenges.updateGoal(invited(), parent, update.copy(occurredAt = at.plusSeconds(3)))
        val merged = FamilyChallenges.merge(accepted(), offlineUpdate)
        assertEquals(3, merged.target(id(10)))
    }

    @Test fun privateProgressCannotBeReadByAnOutsiderAnInvitedChildOrAnotherFamily() {
        val ledger = contributed()
        listOf<FamilyChallengeActor>(actor.copy(childId = other), actor.copy(familyId = id(99)), parent.copy(parentId = id(99)))
            .forEach { outsider -> assertThrows(IllegalArgumentException::class.java) {
                FamilyChallenges.privateProgress(ledger, outsider, id(10), at.plusSeconds(5), storedEvidence(listOf(recall())))
            } }
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.privateProgress(invited(), actor, id(10), at.plusSeconds(2), storedEvidence())
        }
    }

    @Test fun privateProgressIsAliasAlphabeticRatherThanCompetitiveScoreOrderAndCappedAtTarget() {
        var ledger = FamilyChallenges.invite(invited(), parent, invite("Amber Tree", other, 12), setOf(child, other), emptySet())
        ledger = FamilyChallenges.accept(ledger, actor, id(11), invite().code, at.plusSeconds(2), 3)
        ledger = FamilyChallenges.accept(ledger, actor.copy(childId = other), id(12), invite("Amber Tree", other, 12).code, at.plusSeconds(2), 3)
        val evidence = (1..5).map { recall("event-$it", time = at.plusSeconds(2L + it)) }
        evidence.forEach { ledger = FamilyChallenges.submitRecall(ledger, actor, id(11), it, it.occurredAt.plusSeconds(1)) }
        val board = FamilyChallenges.privateProgress(ledger, parent, id(10), at.plusSeconds(9), storedEvidence(evidence))
        assertEquals(listOf("Amber Tree", "Green Palm"), board.map { it.alias })
        assertEquals(listOf(0, 3), board.map { it.completed })
    }

    @Test fun mergingOfflineSubmissionWithEarlierRevocationPreservesTerminalStateWithoutResurrection() {
        val offline = contributed()
        val revoked = FamilyChallenges.revoke(accepted(), parent, FamilyChallengeExit(id(50), id(11), child,
            FamilyChallengeExitKind.REVOKED, at.plusSeconds(3), parent.parentId))
        val merged = FamilyChallenges.merge(offline, revoked).validateAgainst(storedEvidence(listOf(recall())))
        assertEquals(1, merged.contributions.size)
        assertEquals(FamilyChallengeMembershipStatus.REVOKED, merged.membership(id(11), at.plusSeconds(5)))
        assertTrue(FamilyChallenges.privateProgress(merged, parent, id(10), at.plusSeconds(5), storedEvidence(listOf(recall()))).isEmpty())
    }

    @Test fun mergingCancelledOfflineContributionDoesNotCountEvidenceSubmittedAfterCancellation() {
        val cancelled = FamilyChallenges.cancel(accepted(), parent, FamilyChallengeCancellation(id(50), id(10), parent.parentId, at.plusSeconds(3)))
        val merged = FamilyChallenges.merge(contributed(), cancelled)
        val board = FamilyChallenges.privateProgress(merged, parent, id(10), at.plusSeconds(5), storedEvidence(listOf(recall())))
        assertEquals(0, board.single().completed)
    }

    @Test fun mergeIsReplaySafeCommutativeAndRejectsChangedImmutablePayloads() {
        val left = contributed()
        val right = FamilyChallenges.submitRecall(accepted(), actor, id(11), recall("another"), at.plusSeconds(4))
        val merged = FamilyChallenges.merge(left, right)
        assertEquals(2, merged.contributions.size)
        assertEquals(merged.contributions, FamilyChallenges.merge(right, left).contributions)
        assertEquals(merged.contributions, FamilyChallenges.merge(merged, merged).contributions)
        val changed = FamilyChallengeLedger(family, challenges = listOf(challenge().copy(targetCount = 2)))
        assertThrows(IllegalArgumentException::class.java) { FamilyChallenges.merge(left, changed) }
        assertThrows(IllegalArgumentException::class.java) { FamilyChallenges.merge(left, FamilyChallengeLedger(id(99))) }
    }

    @Test fun theSameVerifiedEventSubmittedOfflineAtDifferentTimesStillCountsOnce() {
        val earlier = contributed()
        val later = FamilyChallenges.submitRecall(accepted(), actor, id(11), recall(), at.plusSeconds(6))
        val first = FamilyChallenges.merge(earlier, later)
        val second = FamilyChallenges.merge(later, earlier)
        assertEquals(1, first.contributions.size)
        assertEquals(at.plusSeconds(4), first.contributions.single().submittedAt)
        assertEquals(first.contributions, second.contributions)
        assertEquals(1, FamilyChallenges.privateProgress(first, parent, id(10), at.plusSeconds(7),
            storedEvidence(listOf(recall()))).single().completed)
    }

    @Test fun concurrentLocalAcceptancesChooseTheEarliestStartWithoutUndoingExit() {
        val earlier = accepted()
        val later = FamilyChallenges.accept(invited(), actor, id(11), invite().code, at.plusSeconds(4), 3)
        val first = FamilyChallenges.merge(earlier, later)
        val second = FamilyChallenges.merge(later, earlier)
        assertEquals(1, first.acceptances.size)
        assertEquals(at.plusSeconds(2), first.acceptances.single().acceptedAt)
        assertEquals(first.acceptances, second.acceptances)
        val revoked = FamilyChallenges.revoke(later, parent, FamilyChallengeExit(id(50), id(11), child,
            FamilyChallengeExitKind.REVOKED, at.plusSeconds(5), parent.parentId))
        assertEquals(FamilyChallengeMembershipStatus.REVOKED,
            FamilyChallenges.merge(first, revoked).membership(id(11), at.plusSeconds(6)))
    }

    @Test fun unseenPriorGoalIncreaseNeverRaisesTheGoalAnOfflineChildActuallyAccepted() {
        val increased = FamilyChallenges.updateGoal(invited(), parent,
            FamilyChallengeGoalUpdate(id(50), id(10), parent.parentId, 5, at.plusMillis(1500)))
        val staleAcceptance = accepted() // This device displayed and accepted target 3.
        val merged = FamilyChallenges.merge(increased, staleAcceptance)
        assertEquals(3, merged.target(id(10)))
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.accept(increased, actor, id(11), invite().code, at.plusSeconds(2), 3)
        }
        val earlierHighAcceptance = FamilyChallenges.accept(increased, actor, id(11), invite().code, at.plusMillis(1700), 5)
        val first = FamilyChallenges.merge(earlierHighAcceptance, staleAcceptance)
        val second = FamilyChallenges.merge(staleAcceptance, earlierHighAcceptance)
        assertEquals(at.plusMillis(1700), first.acceptances.single().acceptedAt)
        assertEquals(3, first.acceptances.single().acceptedTargetCount)
        assertEquals(3, first.target(id(10)))
        assertEquals(first.acceptances, second.acceptances)
    }

    @Test fun futureAcceptanceAndSubmissionAreNotVisibleBeforeTheirActualTime() {
        val joined = accepted()
        assertEquals(FamilyChallengeMembershipStatus.INVITED, joined.membership(id(11), at.plusSeconds(1)))
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.privateProgress(joined, actor, id(10), at.plusSeconds(1), storedEvidence())
        }
        val withContribution = contributed()
        val store = storedEvidence(listOf(recall()))
        assertEquals(0, FamilyChallenges.privateProgress(withContribution, actor, id(10), at.plusSeconds(3), store).single().completed)
        assertEquals(1, FamilyChallenges.privateProgress(withContribution, actor, id(10), at.plusSeconds(4), store).single().completed)
    }

    @Test fun storesRejectAmbiguousEvidenceIdentityAndPayloadSubstitution() {
        assertThrows(IllegalArgumentException::class.java) { storedEvidence(listOf(recall(), recall())) }
        assertThrows(IllegalArgumentException::class.java) {
            storedEvidence(listOf(recall()), listOf(passage(event = recall().eventId)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            contributed().validateAgainst(storedEvidence(listOf(recall(owner = other))))
        }
    }

    @Test fun retainedLedgerCannotBeMutatedToBypassValidatedPermissionReferences() {
        val source = mutableListOf(challenge())
        val ledger = FamilyChallengeLedger(family, challenges = source)
        source.clear()
        assertEquals(1, ledger.challenges.size)
        assertThrows(UnsupportedOperationException::class.java) { (ledger.challenges as MutableList<*>).clear() }
    }
}
