package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ParentRewardsTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val other = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
    private val at = Instant.parse("2026-10-13T10:00:00Z")
    private fun id(n: Int) = UUID.fromString("00000000-0000-4000-8000-${n.toString().padStart(12, '0')}")
    private fun fresh() = AyahProgress(child, AyahKey(1, 1), MemorizationStatus.NEW,
        null, null, null, 0, 0, 0.0, null, at)
    private fun credited(event: String = "recall-1", progress: AyahProgress = fresh(), time: Instant = at): ReviewResult =
        ReviewEngine.apply(progress, RecallEvidence(event, progress.key, true, true, true, time))
    private fun reward(cost: Int = 1) = ParentRewardDefinition(id(1), child, ParentRewardKind.FAMILY_TIME,
        "Read together", cost, true, at)
    private fun earned(count: Int = 1): ParentRewardWallet {
        var wallet = ParentRewardWallet(child)
        repeat(count) { index ->
            val progress = fresh().copy(ayah = AyahKey(1, index + 1))
            wallet = ParentRewards.credit(wallet, credited("recall-$index", progress))
        }
        return wallet
    }
    private fun requested() = ParentRewards.request(earned(), reward(), id(2), at)

    @Test fun onlyActualCreditedRecallGrantsAStarAndExactReplayDoesNotDuplicate() {
        val result = credited()
        val once = ParentRewards.credit(ParentRewardWallet(child), result)
        assertEquals(1, once.totalEarnedStars)
        assertEquals(1, once.availableStars)
        assertSame(once, ParentRewards.credit(once, result))
        assertEquals("${child.value}:credited-recall:recall-1", once.grants.single().key)
    }

    @Test fun earlySuccessfulReviewFailureAndUnconfirmedRecallCannotFarmStars() {
        val progress = credited().progress.copy(nextReviewAt = at.plus(1, ChronoUnit.DAYS))
        val early = credited("early", progress, at.plusSeconds(1))
        val evidence = RecallEvidence("practice", progress.key, true, true, true, at.plusSeconds(1))
        val failure = ReviewEngine.apply(progress, evidence.copy(connectedRecall = false))
        val unconfirmed = ReviewEngine.apply(progress, evidence.copy(parentConfirmed = false))
        val empty = ParentRewardWallet(child)
        listOf(early, failure, unconfirmed).forEach {
            assertFalse(it.creditedRecall)
            assertNull(ParentRewards.grantFor(it))
            assertSame(empty, ParentRewards.credit(empty, it))
        }
    }

    @Test fun listeningAndLegacyProgressDoNotCreateAnyLedgerGrant() {
        val listened = ReviewEngine.listened(fresh(), at)
        assertEquals(0, listened.successfulRecallCount)
        val legacy = listened.copy(successfulRecallCount = 500, status = MemorizationStatus.MASTERED)
        assertNull(ParentRewards.grantFor(ReviewResult("import", legacy, creditedRecall = false)))
        assertEquals(0, ParentRewardWallet(child).availableStars)
    }

    @Test fun changedPayloadForTheSameImmutableGrantIsRejected() {
        val result = credited()
        val wallet = ParentRewards.credit(ParentRewardWallet(child), result)
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewards.credit(wallet, result.copy(progress = result.progress.copy(ayah = AyahKey(1, 2))))
        }
    }

    @Test fun childOwnershipIsValidatedForCreditsDefinitionsWalletAndMerge() {
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.credit(ParentRewardWallet(other), credited()) }
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.request(earned(), reward().copy(childId = other), id(2), at) }
        assertThrows(IllegalArgumentException::class.java) { ParentRewardWallet(other, earned().grants) }
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.merge(earned(), ParentRewardWallet(other)) }
    }

    @Test fun requestReservesExactEarnedGrantsWithoutRemovingThem() {
        val wallet = ParentRewards.request(earned(3), reward(2), id(2), at)
        assertEquals(3, wallet.totalEarnedStars)
        assertEquals(1, wallet.availableStars)
        assertEquals(2, wallet.redemptions.single().grantKeys.size)
        assertEquals(ParentRewardRedemptionStatus.PENDING_PARENT, wallet.status(id(2)))
        assertEquals(0, wallet.decisions.size)
    }

    @Test fun exactRequestRetryIsHarmlessAndChangedTitleOrTimeIsRejected() {
        val wallet = requested()
        assertSame(wallet, ParentRewards.request(wallet, reward(), id(2), at))
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.request(wallet, reward().copy(title = "Different"), id(2), at) }
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.request(wallet, reward(), id(2), at.plusSeconds(1)) }
    }

    @Test fun spentReservedInactiveAndFutureGrantsCannotBackAnotherRequest() {
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.request(requested(), reward(), id(3), at) }
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.request(earned(), reward(2), id(3), at) }
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.request(earned(), reward().copy(active = false), id(3), at) }
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.request(earned(), reward(), id(3), at.minusSeconds(1)) }
        val futureGrant = earned().grants.single().copy(occurredAt = at.plusSeconds(1))
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewards.request(ParentRewardWallet(child, listOf(futureGrant)), reward(), id(3), at)
        }
    }

    @Test fun replayOfASavedRequestSurvivesLaterDefinitionArchiving() {
        val wallet = requested()
        val archived = reward().copy(active = false, updatedAt = at.plusSeconds(5))
        assertSame(wallet, ParentRewards.request(wallet, archived, id(2), at))
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewards.request(earned(), archived, id(3), at.plusSeconds(6))
        }
    }

    @Test fun approvalDoesNotReportPhysicalDeliveryAndBothOperationsAreIdempotent() {
        val approved = ParentRewards.approve(requested(), id(2), id(3), at.plusSeconds(1))
        assertEquals(ParentRewardRedemptionStatus.APPROVED, approved.status(id(2)))
        assertEquals(0, approved.availableStars)
        assertSame(approved, ParentRewards.approve(approved, id(2), id(3), at.plusSeconds(1)))
        val delivered = ParentRewards.deliver(approved, id(2), id(4), at.plusSeconds(2))
        assertEquals(ParentRewardRedemptionStatus.DELIVERED, delivered.status(id(2)))
        assertEquals(id(3), delivered.decisions.last().approvalId)
        assertSame(delivered, ParentRewards.deliver(delivered, id(2), id(4), at.plusSeconds(2)))
    }

    @Test fun deliveryBeforeApprovalAndDecisionIdentitySubstitutionFailClosed() {
        val wallet = requested()
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.deliver(wallet, id(2), id(3), at) }
        val approved = ParentRewards.approve(wallet, id(2), id(3), at.plusSeconds(1))
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.cancel(approved, id(2), id(3), at.plusSeconds(1)) }
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.deliver(approved, id(2), id(4), at) }
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.approve(wallet, id(2), id(2), at) }
    }

    @Test fun cancellationReleasesAReservationWithoutLosingEarnedStars() {
        val cancelled = ParentRewards.cancel(requested(), id(2), id(3), at.plusSeconds(1))
        assertEquals(ParentRewardRedemptionStatus.CANCELLED, cancelled.status(id(2)))
        assertEquals(1, cancelled.totalEarnedStars)
        assertEquals(1, cancelled.availableStars)
        assertSame(cancelled, ParentRewards.cancel(cancelled, id(2), id(3), at.plusSeconds(1)))
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.approve(cancelled, id(2), id(4), at.plusSeconds(2)) }
    }

    @Test fun explicitDeliveryCannotBeReversedIntoSpendableStars() {
        val delivered = ParentRewards.deliver(ParentRewards.approve(requested(), id(2), id(3), at), id(2), id(4), at)
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.cancel(delivered, id(2), id(5), at) }
        assertEquals(0, delivered.availableStars)
    }

    @Test fun disjointOfflineGrantsMergeOnceAndCommutativelyWithoutInventingRedemptions() {
        val a = ParentRewards.credit(ParentRewardWallet(child), credited("a"))
        val b = ParentRewards.credit(ParentRewardWallet(child), credited("b", fresh().copy(ayah = AyahKey(1, 2))))
        val ab = ParentRewards.merge(a, b)
        val ba = ParentRewards.merge(b, a)
        assertEquals(ab.grants, ba.grants)
        assertEquals(2, ab.availableStars)
        assertTrue(ab.redemptions.isEmpty())
        assertTrue(ab.decisions.isEmpty())
        assertEquals(ab.grants, ParentRewards.merge(ab, ab).grants)
    }

    @Test fun concurrentOfflineUseOfTheSameGrantIsHeldForParentReview() {
        val base = earned()
        val a = ParentRewards.request(base, reward(), id(2), at)
        val b = ParentRewards.request(base, reward(), id(3), at)
        val merged = ParentRewards.merge(a, b)
        assertEquals(1, merged.totalEarnedStars)
        assertEquals(0, merged.availableStars)
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, merged.status(id(2)))
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, merged.status(id(3)))
        assertTrue(merged.decisions.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.approve(merged, id(2), id(4), at) }
        val resolved = ParentRewards.cancel(merged, id(3), id(4), at.plusSeconds(1))
        assertEquals(ParentRewardRedemptionStatus.PENDING_PARENT, resolved.status(id(2)))
        assertEquals(ParentRewardRedemptionStatus.CANCELLED, resolved.status(id(3)))
        assertEquals(0, resolved.availableStars)
    }

    @Test fun mergingOfflineApprovalsDoesNotDeliverAndDeliveryConflictsStayHeld() {
        val base = earned()
        val a = ParentRewards.approve(ParentRewards.request(base, reward(), id(2), at), id(2), id(4), at)
        val b = ParentRewards.approve(ParentRewards.request(base, reward(), id(3), at), id(3), id(5), at)
        val merged = ParentRewards.merge(a, b)
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, merged.status(id(2)))
        assertEquals(0, merged.decisions.count { it.kind == ParentRewardDecisionKind.DELIVER })
        val deliveredA = ParentRewards.deliver(a, id(2), id(6), at)
        val conflict = ParentRewards.merge(deliveredA, b)
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, conflict.status(id(2)))
        assertEquals(0, conflict.availableStars)
    }

    @Test fun concurrentCancellationAndDeliveryRequiresParentReviewAndDoesNotReleaseStars() {
        val approved = ParentRewards.approve(requested(), id(2), id(3), at)
        val cancelled = ParentRewards.cancel(approved, id(2), id(4), at.plusSeconds(1))
        val delivered = ParentRewards.deliver(approved, id(2), id(5), at.plusSeconds(1))
        val merged = ParentRewards.merge(cancelled, delivered)
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, merged.status(id(2)))
        assertEquals(0, merged.availableStars)
    }

    @Test fun changedImmutableRequestOrDecisionPayloadIsNotResolvedByClockOrMergeOrder() {
        val base = requested()
        val changed = ParentRewardWallet(child, base.grants, listOf(base.redemptions.single().copy(title = "Different")))
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.merge(base, changed) }
        val a = ParentRewards.approve(base, id(2), id(3), at)
        val b = ParentRewards.approve(base, id(2), id(3), at.plusSeconds(1))
        assertThrows(IllegalArgumentException::class.java) { ParentRewards.merge(a, b) }
    }

    @Test fun unknownGrantMissingApprovalAndForeignDecisionsAreRejected() {
        val base = requested()
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewardWallet(child, emptyList(), base.redemptions)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewardWallet(child, base.grants, base.redemptions,
                listOf(ParentRewardDecision(id(3), child, id(2), ParentRewardDecisionKind.DELIVER, at, id(4))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewardWallet(child, base.grants, base.redemptions,
                listOf(ParentRewardDecision(id(3), other, id(2), ParentRewardDecisionKind.APPROVE, at)))
        }
    }

    @Test fun titleCostEventAndDuplicateLedgerBoundsRejectUnsafePayloads() {
        listOf("", " ", " leading", "trailing ", "x".repeat(81), "two\nlines").forEach { title ->
            assertThrows(IllegalArgumentException::class.java) { ParentRewardDraft(ParentRewardKind.CUSTOM, title, 1) }
        }
        listOf(0, -1, ParentRewards.MAX_REWARD_COST + 1).forEach { cost ->
            assertThrows(IllegalArgumentException::class.java) { ParentRewardDraft(ParentRewardKind.GIFT, "Gift", cost) }
        }
        val grant = earned().grants.single()
        assertThrows(IllegalArgumentException::class.java) { grant.copy(recallEventId = "x".repeat(129)) }
        assertThrows(IllegalArgumentException::class.java) { ParentRewardWallet(child, listOf(grant, grant)) }
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewardWallet(child, List(ParentRewards.MAX_LEDGER_RECORDS + 1) { grant })
        }
    }

    @Test fun allRewardKindsKeepTheSameLedgerRulesAndNeverMutateLearningProgress() {
        val result = credited()
        val before = result.progress
        ParentRewardKind.entries.forEach { kind ->
            val ledger = ParentRewards.credit(ParentRewardWallet(child), result)
            val requested = ParentRewards.request(ledger, reward().copy(kind = kind), id(2), at)
            assertEquals(kind, requested.redemptions.single().kind)
            assertEquals(before, result.progress)
        }
    }

    @Test fun callerOwnedMutableListsAndGrantSetsCannotChangeAnExistingWallet() {
        val base = requested()
        val mutableGrants = base.grants.toMutableList()
        val mutableKeys = base.redemptions.single().grantKeys.toMutableSet()
        val mutableRequests = mutableListOf(base.redemptions.single().copy(grantKeys = mutableKeys))
        val mutableDecisions = mutableListOf<ParentRewardDecision>()
        val wallet = ParentRewardWallet(child, mutableGrants, mutableRequests, mutableDecisions)
        mutableGrants.clear()
        mutableKeys.clear()
        mutableRequests.clear()
        mutableDecisions.add(ParentRewardDecision(id(3), child, id(2), ParentRewardDecisionKind.CANCEL, at))
        assertEquals(1, wallet.totalEarnedStars)
        assertEquals(0, wallet.availableStars)
        assertEquals(ParentRewardRedemptionStatus.PENDING_PARENT, wallet.status(id(2)))
        assertEquals(1, wallet.redemptions.single().grantKeys.size)
    }

    @Test fun independentOfflineCreditEventsForTheSameAyahAndOrdinalEarnOneStar() {
        val a = ParentRewards.credit(ParentRewardWallet(child), credited("offline-a"))
        val b = ParentRewards.credit(ParentRewardWallet(child), credited("offline-b", time = at.plusSeconds(1)))
        val ab = ParentRewards.merge(a, b)
        val ba = ParentRewards.merge(b, a)
        assertEquals(2, ab.grants.size)
        assertEquals(1, ab.totalEarnedStars)
        assertEquals(1, ab.availableStars)
        assertEquals(ab.availableGrants(), ba.availableGrants())
        assertEquals("offline-a", ab.availableGrants().single().recallEventId)
        assertEquals(1, ab.grants.first().creditedRecallCount)
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewards.request(ab, reward(2), id(2), at.plusSeconds(2))
        }
    }

    @Test fun sequentialActualCreditUsesActualOrdinalRatherThanInferringSlotsFromHistory() {
        val first = credited("first")
        val second = credited("second", first.progress, at.plusSeconds(1))
        assertTrue(second.creditedRecall)
        val wallet = ParentRewards.credit(ParentRewards.credit(ParentRewardWallet(child), first), second)
        assertEquals(listOf(1, 2), wallet.grants.map { it.creditedRecallCount })
        assertEquals(2, wallet.totalEarnedStars)
        val legacy = ParentRewardWallet(child)
        val result = ReviewResult("import", second.progress.copy(successfulRecallCount = 20), creditedRecall = false)
        assertSame(legacy, ParentRewards.credit(legacy, result))
    }

    @Test fun aliasEventsFromOneCreditSlotCannotBackTwoStarsInOnePortableRequest() {
        val a = ParentRewards.credit(ParentRewardWallet(child), credited("alias-a"))
        val b = ParentRewards.credit(ParentRewardWallet(child), credited("alias-b"))
        val merged = ParentRewards.merge(a, b)
        val forged = ParentRewardRedemption(id(2), child, id(1), ParentRewardKind.FAMILY_TIME,
            "Read together", 2, merged.grants.map { it.key }.toSet(), at)
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewardWallet(child, merged.grants, listOf(forged))
        }
    }

    @Test fun offlineRequestsThatUseDifferentAliasesOfOneOrdinalConflictUntilParentCancelsOne() {
        val a = ParentRewards.credit(ParentRewardWallet(child), credited("alias-a"))
        val b = ParentRewards.credit(ParentRewardWallet(child), credited("alias-b", time = at.plusSeconds(1)))
        val requestA = ParentRewards.request(a, reward(), id(2), at.plusSeconds(2))
        val requestB = ParentRewards.request(b, reward(), id(3), at.plusSeconds(2))
        assertNotEquals(requestA.redemptions.single().grantKeys, requestB.redemptions.single().grantKeys)
        val merged = ParentRewards.merge(requestA, requestB)
        assertEquals(1, merged.totalEarnedStars)
        assertEquals(0, merged.availableStars)
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, merged.status(id(2)))
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, merged.status(id(3)))
        val resolved = ParentRewards.cancel(merged, id(2), id(4), at.plusSeconds(3))
        assertEquals(ParentRewardRedemptionStatus.CANCELLED, resolved.status(id(2)))
        assertEquals(ParentRewardRedemptionStatus.PENDING_PARENT, resolved.status(id(3)))
        assertEquals(0, resolved.availableStars)
        val allCancelled = ParentRewards.cancel(resolved, id(3), id(5), at.plusSeconds(4))
        assertEquals(1, allCancelled.availableStars)
    }

    @Test fun existingNoncanonicalAliasReservationLocksTheCanonicalGrantAfterMerge() {
        val earlier = ParentRewards.credit(ParentRewardWallet(child), credited("earlier"))
        val later = ParentRewards.credit(ParentRewardWallet(child), credited("later", time = at.plusSeconds(1)))
        val requestedLater = ParentRewards.request(later, reward(), id(2), at.plusSeconds(2))
        val merged = ParentRewards.merge(earlier, requestedLater)
        assertEquals(1, merged.totalEarnedStars)
        assertEquals(0, merged.availableStars)
        assertEquals(ParentRewardRedemptionStatus.PENDING_PARENT, merged.status(id(2)))
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewards.request(merged, reward(), id(3), at.plusSeconds(3))
        }
    }

    @Test fun sameImmutableEventCannotChangeItsCreditOrdinal() {
        val result = credited("stable-event")
        val wallet = ParentRewards.credit(ParentRewardWallet(child), result)
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewards.credit(wallet, result.copy(progress = result.progress.copy(successfulRecallCount = 2)))
        }
        assertThrows(IllegalArgumentException::class.java) { wallet.grants.single().copy(creditedRecallCount = 0) }
        assertThrows(IllegalArgumentException::class.java) { wallet.grants.single().copy(creditedRecallCount = -1) }
    }

    @Test fun sourceCreditFactoryNormalizesClockNanosButImportedRecordsRejectLossyPrecision() {
        val rawTime = at.plusNanos(123_456)
        val grant = checkNotNull(ParentRewards.grantFor(credited("raw-source", time = rawTime)))
        assertEquals(at, grant.occurredAt)
        assertThrows(IllegalArgumentException::class.java) { grant.copy(occurredAt = rawTime) }
        assertThrows(IllegalArgumentException::class.java) { reward().copy(updatedAt = rawTime) }
        assertThrows(IllegalArgumentException::class.java) { requested().redemptions.single().copy(requestedAt = rawTime) }
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewardDecision(id(3), child, id(2), ParentRewardDecisionKind.APPROVE, rawTime)
        }
    }

    @Test fun publishedWalletCollectionsRejectMutationsAfterValidation() {
        val wallet = ParentRewards.approve(requested(), id(2), id(3), at)
        assertThrows(UnsupportedOperationException::class.java) {
            (wallet.grants as MutableList<EarnedStarGrant>).clear()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (wallet.redemptions as MutableList<ParentRewardRedemption>).clear()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (wallet.decisions as MutableList<ParentRewardDecision>).clear()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (wallet.redemptions.single().grantKeys as MutableSet<String>).clear()
        }
        assertEquals(1, wallet.totalEarnedStars)
        assertEquals(0, wallet.availableStars)
        assertEquals(ParentRewardRedemptionStatus.APPROVED, wallet.status(id(2)))
    }

    @Test fun mutableSourcePayloadCannotAlterPublishedGrantReservationsOrCachedStatus() {
        val base = requested()
        val sourceGrants = base.grants.toMutableList()
        val sourceRequests = base.redemptions.toMutableList()
        val sourceKeys = sourceRequests.single().grantKeys.toMutableSet()
        sourceRequests[0] = sourceRequests[0].copy(grantKeys = sourceKeys)
        val wallet = ParentRewardWallet(child, sourceGrants, sourceRequests)
        sourceKeys.clear()
        sourceKeys.add("${child.value}:credited-recall:injected")
        sourceRequests[0] = sourceRequests[0].copy(id = id(8))
        sourceGrants[0] = sourceGrants[0].copy(creditedRecallCount = 2)
        assertEquals(1, wallet.totalEarnedStars)
        assertEquals(0, wallet.availableStars)
        assertEquals(1, wallet.redemptions.single().grantKeys.size)
        assertEquals(1, wallet.grants.single().creditedRecallCount)
        assertEquals(ParentRewardRedemptionStatus.PENDING_PARENT, wallet.status(id(2)))
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewards.request(wallet, reward(), id(9), at)
        }
    }
}
