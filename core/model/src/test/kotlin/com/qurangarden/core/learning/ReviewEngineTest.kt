package com.qurangarden.core.learning

import com.qurangarden.core.model.*
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.Assert.*
import org.junit.Test

class ReviewEngineTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val at = Instant.parse("2026-10-07T00:00:00Z")
    private fun fresh(ayah: AyahKey = AyahKey(1, 1)) = AyahProgress(child, ayah, MemorizationStatus.NEW,
        null, null, null, 0, 0, 0.0, null, at)
    private fun evidence(progress: AyahProgress, time: Instant = at, parent: Boolean = true) =
        RecallEvidence("test-${progress.successfulRecallCount}-$time", progress.key, true, true, parent, time)

    @Test fun verifiedDueRecallsUseTheVersionedIntervalsAndMasteryThresholds() {
        var progress = fresh()
        listOf(0L, 1L, 3L, 7L, 14L, 30L).forEachIndexed { index, days ->
            val time = progress.nextReviewAt ?: at
            val result = ReviewEngine.apply(progress, evidence(progress, time))
            assertTrue(result.creditedRecall)
            assertEquals(1, result.reviewAlgorithmVersion)
            assertEquals(index + 1, result.progress.successfulRecallCount)
            assertEquals(time.plus(days, ChronoUnit.DAYS), result.progress.nextReviewAt)
            assertEquals(when { index >= 5 -> MemorizationStatus.MASTERED
                index >= 2 -> MemorizationStatus.STABLE; else -> MemorizationStatus.MEMORIZED }, result.progress.status)
            progress = result.progress
        }
    }

    @Test fun earlyAdditionalSuccessDoesNotFarmCreditOrMoveTheReviewDate() {
        val progress = fresh().copy(status = MemorizationStatus.STABLE, successfulRecallCount = 3,
            nextReviewAt = at.plus(7, ChronoUnit.DAYS))
        val result = ReviewEngine.apply(progress, evidence(progress, at.plusSeconds(1)))
        assertFalse(result.creditedRecall)
        assertEquals(progress, result.progress)
        val dueResult = ReviewEngine.apply(progress, evidence(progress, progress.nextReviewAt!!))
        assertTrue(dueResult.creditedRecall)
    }

    @Test fun aFailedConnectedRecallReturnsToImmediateCareWithoutRemovingSuccessfulHistory() {
        val progress = fresh().copy(status = MemorizationStatus.STABLE, successfulRecallCount = 3,
            nextReviewAt = at.plus(7, ChronoUnit.DAYS))
        val result = ReviewEngine.apply(progress, evidence(progress).copy(connectedRecall = false))
        assertEquals(MemorizationStatus.NEEDS_REVIEW, result.progress.status)
        assertEquals(at, result.progress.nextReviewAt)
        assertEquals(3, result.progress.successfulRecallCount)
        assertEquals(1, result.progress.recentFailureCount)
    }

    @Test fun listeningAndUnconfirmedRecallNeverPromoteToMemorizedOrMastered() {
        val heard = ReviewEngine.listened(fresh(), at)
        assertEquals(MemorizationStatus.LEARNING, heard.status)
        assertEquals(0, heard.successfulRecallCount)
        assertNull(heard.nextReviewAt)
        val unconfirmed = ReviewEngine.apply(heard, evidence(heard, parent = false))
        assertEquals(MemorizationStatus.LEARNING, unconfirmed.progress.status)
        assertEquals(0, unconfirmed.progress.successfulRecallCount)
        assertFalse(unconfirmed.creditedRecall)
    }

    @Test fun mismatchedChildReferencesBlankEventsAndOlderEventsAreRejected() {
        val progress = fresh()
        val other = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
        assertThrows(IllegalArgumentException::class.java) {
            ReviewEngine.apply(progress, evidence(progress).copy(key = ProgressKey(other, progress.ayah)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReviewEngine.apply(progress, evidence(progress).copy(key = ProgressKey(child, AyahKey(1, 2))))
        }
        assertThrows(IllegalArgumentException::class.java) { evidence(progress).copy(eventId = " ") }
        assertThrows(IllegalArgumentException::class.java) { ReviewEngine.apply(progress, evidence(progress, at.minusSeconds(1))) }
    }

    @Test fun gardenCountsDistinctVerifiedAyahsAndRejectsCrossChildOrDuplicateRecords() {
        val stable = fresh().copy(status = MemorizationStatus.STABLE, successfulRecallCount = 3)
        val earned = GardenAchievements.earned(child, listOf(stable))
        assertEquals(listOf(1), earned.map { it.verifiedAyahThreshold })
        // There is no clock/day input or missed-day mutation in derived achievements.
        assertEquals(earned, GardenAchievements.earned(child, listOf(stable)))
        assertTrue(GardenAchievements.earned(child, listOf(fresh().copy(successfulRecallCount = 100))).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { GardenAchievements.earned(child, listOf(stable, stable)) }
        assertThrows(IllegalArgumentException::class.java) {
            GardenAchievements.earned(ChildId.parse("22345678-abcd-4abc-8def-123456789abc"), listOf(stable))
        }
    }
}
