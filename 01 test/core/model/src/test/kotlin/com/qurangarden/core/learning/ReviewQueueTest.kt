package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import java.time.Instant
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class ReviewQueueTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val now = Instant.parse("2026-10-10T09:00:00Z")

    @Test fun overdueWeakMaterialPrecedesOlderHealthyDueMaterial() {
        val healthy = progress(1).copy(nextReviewAt = now.minusSeconds(86400))
        val weak = progress(2).copy(status = MemorizationStatus.NEEDS_REVIEW,
            nextReviewAt = now.minusNanos(1))

        assertOrder(weak, healthy)
        val recommendation = ReviewQueue.recommendations(listOf(weak), now).single()
        assertEquals(ReviewPriority.DUE_EXTRA_CARE, recommendation.priority)
        assertEquals(ReviewTiming.OVERDUE, recommendation.timing)
    }

    @Test fun recentAttemptCarePrecedesHealthyDueMaterialDespiteItsFutureDate() {
        val due = progress(1)
        val futureCare = progress(2).copy(recentFailureCount = 1, nextReviewAt = now.plusSeconds(86400))

        assertOrder(futureCare, due)
        val recommendation = ReviewQueue.recommendations(listOf(futureCare), now).single()
        assertEquals(ReviewPriority.EXTRA_CARE, recommendation.priority)
        assertEquals(ReviewTiming.FUTURE, recommendation.timing)
    }

    @Test fun dueTimeEqualityIsEligibleWithoutBeingCalledOverdue() {
        val healthy = progress(1).copy(nextReviewAt = now)
        val needingCare = progress(2).copy(status = MemorizationStatus.NEEDS_REVIEW, nextReviewAt = now)
        val recommendations = ReviewQueue.recommendations(listOf(healthy, needingCare), now)

        assertEquals(listOf(needingCare, healthy), recommendations.map { it.progress })
        assertTrue(recommendations.all { it.timing == ReviewTiming.DUE_NOW })
        assertEquals(ReviewPriority.DUE_EXTRA_CARE, recommendations[0].priority)
        assertEquals(ReviewPriority.SCHEDULED_DUE, recommendations[1].priority)
    }

    @Test fun healthyReviewOneNanosecondInTheFutureIsNotDue() {
        val future = progress(1).copy(nextReviewAt = now.plusNanos(1))
        assertTrue(ReviewQueue.recommendations(listOf(future), now).isEmpty())
    }

    @Test fun needsReviewWithAFutureScheduleStillReceivesExtraCare() {
        val future = progress(1).copy(status = MemorizationStatus.NEEDS_REVIEW,
            nextReviewAt = now.plusNanos(1))
        val recommendation = ReviewQueue.recommendations(listOf(future), now).single()

        assertEquals(future, recommendation.progress)
        assertEquals(ReviewPriority.EXTRA_CARE, recommendation.priority)
        assertEquals(ReviewTiming.FUTURE, recommendation.timing)
    }

    @Test fun missingSchedulesAreHonestForBothNeedsReviewAndRecentAttemptCare() {
        val needsReview = progress(1).copy(status = MemorizationStatus.NEEDS_REVIEW, nextReviewAt = null)
        val recentAttempt = progress(2).copy(recentFailureCount = 1, nextReviewAt = null)
        val recommendations = ReviewQueue.recommendations(listOf(needsReview, recentAttempt), now)

        assertEquals(setOf(needsReview, recentAttempt), recommendations.map { it.progress }.toSet())
        assertTrue(recommendations.all { it.priority == ReviewPriority.EXTRA_CARE })
        assertTrue(recommendations.all { it.timing == ReviewTiming.UNSCHEDULED })
    }

    @Test fun difficultyRaisesDueCarePriorityButDoesNotMakeFutureMaterialEligible() {
        val futureDifficult = progress(1).copy(difficultyScore = 10.0, nextReviewAt = now.plusSeconds(1))
        val dueDifficult = progress(2).copy(difficultyScore = 0.5)
        val healthyDue = progress(3)
        val recommendations = ReviewQueue.recommendations(listOf(healthyDue, futureDifficult, dueDifficult), now)

        assertEquals(listOf(dueDifficult, healthyDue), recommendations.map { it.progress })
        assertEquals(ReviewPriority.DUE_EXTRA_CARE, recommendations.first().priority)
    }

    @Test fun untouchedOrHealthyUnscheduledMaterialHasNoImmediateRecommendation() {
        val fresh = progress(1).copy(status = MemorizationStatus.NEW, firstLearnedAt = null,
            lastRecallAt = null, lastReviewedAt = null, successfulRecallCount = 0, nextReviewAt = null)
        val learning = fresh.copy(ayah = AyahKey(2, 2), status = MemorizationStatus.LEARNING)
        val healthy = progress(3).copy(nextReviewAt = null)

        assertTrue(ReviewQueue.recommendations(listOf(fresh, learning, healthy), now).isEmpty())
    }

    @Test fun scheduleDateWinsBeforeFailureCountWithinTheSamePriority() {
        val earlier = progress(1).copy(recentFailureCount = 1, nextReviewAt = now.minusSeconds(60))
        val later = progress(2).copy(recentFailureCount = 10, nextReviewAt = now.minusSeconds(1))
        assertOrder(earlier, later)
    }

    @Test fun unscheduledCareUsesUpdatedTimeForTheExistingDateTieBreak() {
        val unscheduledEarlier = progress(1).copy(status = MemorizationStatus.NEEDS_REVIEW,
            nextReviewAt = null, updatedAt = now.minusSeconds(60))
        val scheduledLater = progress(2).copy(status = MemorizationStatus.NEEDS_REVIEW,
            nextReviewAt = now.plusSeconds(1))
        assertOrder(unscheduledEarlier, scheduledLater)
    }

    @Test fun moreRecentFailuresWinTheSamePriorityAndDateTie() {
        val fewer = progress(1).copy(recentFailureCount = 1, difficultyScore = 10.0)
        val more = progress(2).copy(recentFailureCount = 2)
        assertOrder(more, fewer)
    }

    @Test fun higherDifficultyWinsAfterPriorityDateAndFailureTies() {
        val easier = progress(1).copy(recentFailureCount = 1, difficultyScore = 1.0)
        val harder = progress(2).copy(recentFailureCount = 1, difficultyScore = Double.MAX_VALUE)
        assertOrder(harder, easier)
    }

    @Test fun lowerSuccessfulRecallCountWinsAfterCareAndDifficultyTies() {
        val moreStable = progress(1).copy(successfulRecallCount = 6)
        val lessStable = progress(2).copy(successfulRecallCount = 1)
        assertOrder(lessStable, moreStable)
    }

    @Test fun canonicalSurahOrderBreaksOtherwiseIdenticalTies() {
        val laterSurah = progress(1).copy(ayah = AyahKey(3, 1))
        val earlierSurah = progress(2).copy(ayah = AyahKey(2, 2))
        assertOrder(earlierSurah, laterSurah)
    }

    @Test fun canonicalAyahOrderBreaksFinalTies() {
        assertOrder(progress(1), progress(2), progress(3))
    }

    @Test fun oneQueueRetainsAllPriorityGroupsAndFullTieOrderAcrossShuffles() {
        val dueCareEarlier = progress(6).copy(recentFailureCount = 1, nextReviewAt = now.minusSeconds(60))
        val dueCareMoreFailures = progress(5).copy(recentFailureCount = 2)
        val dueCareHigherDifficulty = progress(4).copy(recentFailureCount = 1, difficultyScore = 1.0)
        val dueCareOther = progress(3).copy(recentFailureCount = 1)
        val extraCare = progress(2).copy(recentFailureCount = 1, nextReviewAt = null)
        val scheduledDue = progress(1)
        assertOrder(dueCareEarlier, dueCareMoreFailures, dueCareHigherDifficulty, dueCareOther,
            extraCare, scheduledDue)
    }

    @Test fun mixedOwnersAreRejectedEvenWhenTheOtherChildIsNotDue() {
        val other = progress(2).copy(childId = ChildId.parse("22345678-abcd-4abc-8def-123456789abc"),
            nextReviewAt = now.plusSeconds(86400))
        assertThrows(IllegalArgumentException::class.java) {
            ReviewQueue.recommendations(listOf(progress(1), other), now)
        }
    }

    @Test fun identicalDuplicateProgressIsRejectedEvenWhenNotEligible() {
        val future = progress(1).copy(nextReviewAt = now.plusSeconds(86400))
        assertThrows(IllegalArgumentException::class.java) {
            ReviewQueue.recommendations(listOf(future, future), now)
        }
    }

    @Test fun conflictingPayloadsForOneChildAyahAreRejected() {
        val due = progress(1)
        val different = due.copy(status = MemorizationStatus.NEEDS_REVIEW, recentFailureCount = 2)
        assertThrows(IllegalArgumentException::class.java) {
            ReviewQueue.recommendations(listOf(due, different), now)
        }
    }

    @Test fun emptyProgressProducesARealEmptyQueue() {
        assertTrue(ReviewQueue.recommendations(emptyList(), now).isEmpty())
    }

    @Test fun recommendationsDoNotMutateInputSchedulesEvidenceCountsOrOrder() {
        val due = progress(1)
        val futureCare = progress(2).copy(recentFailureCount = 2, nextReviewAt = now.plusSeconds(86400))
        val input = mutableListOf(due, futureCare)
        val before = input.map { it.copy() }
        val recommendations = ReviewQueue.recommendations(input, now)

        assertEquals(before, input)
        assertEquals(listOf(futureCare, due), recommendations.map { it.progress })
        assertSame(futureCare, recommendations.first().progress)
        assertSame(due, recommendations.last().progress)
        assertEquals(now.plusSeconds(86400), futureCare.nextReviewAt)
        assertEquals(2, futureCare.recentFailureCount)
        assertEquals(1, futureCare.successfulRecallCount)
    }

    private fun assertOrder(vararg expected: AyahProgress) {
        val expectedOrder = expected.toList()
        val variations = listOf(expectedOrder, expectedOrder.reversed()) +
            (0..4).map { expectedOrder.shuffled(Random(it)) }
        variations.forEach { input ->
            assertEquals(expectedOrder, ReviewQueue.recommendations(input, now).map { it.progress })
        }
    }

    private fun progress(ayah: Int) = AyahProgress(child, AyahKey(2, ayah), MemorizationStatus.MEMORIZED,
        now.minusSeconds(86400), now.minusSeconds(60), now.minusSeconds(60),
        1, 0, 0.0, now.minusSeconds(1), now.minusSeconds(60))
}
