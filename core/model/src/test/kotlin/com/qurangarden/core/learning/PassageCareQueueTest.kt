package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.QuranVerse
import com.qurangarden.core.quran.SurahInfo
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class PassageCareQueueTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val other = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
    private val now = Instant.parse("2026-10-12T10:00:00Z")
    private val target = PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 2, 3, 3)
    private val catalog = syntheticCatalog()

    @Test fun parentObservedFailuresAndAssistanceRemainPracticeNeeds() {
        val failure = event("failed", succeeded = false)
        assertEquals(PassageCareReason.CONTINUOUS_NEEDS_PRACTICE, queue(listOf(failure)).single().reason)
        listOf(event("assisted").copy(assisted = true), event("revealed").copy(hiddenText = false),
            event("interrupted").copy(continuous = false)).forEach { assertEquals(1, queue(listOf(it)).size) }
    }

    @Test fun successfulExactRetryClearsFailureWithoutReplayingProgress() {
        val failed = event("failed", succeeded = false)
        val success = event("success").copy(occurredAt = now.minusSeconds(5))
        assertEquals(emptyList<PassageCareRecommendation>(), queue(listOf(failed, success)))
        assertFalse(failed.succeeded)
        assertEquals(now.minusSeconds(10), failed.occurredAt)
    }

    @Test fun failureAfterSuccessRestoresPracticePriorityForItsExactTarget() {
        val success = event("success")
        val failure = event("failure", succeeded = false).copy(occurredAt = now.minusSeconds(5))
        assertEquals("failure", queue(listOf(failure, success)).single().eventId)
    }

    @Test fun laterLargerContinuousProofClearsAnEarlierContainedFailure() {
        val failure = event("failure", succeeded = false)
        val covering = event("covering").copy(target = target.copy(startAyah = 1, endAyah = 5, anchorAyah = 5),
            occurredAt = now.minusSeconds(5))
        assertTrue(queue(listOf(failure, covering)).isEmpty())
        assertEquals(1, queue(listOf(failure, covering.copy(occurredAt = failure.occurredAt))).size)
        assertEquals(1, queue(listOf(failure, covering.copy(occurredAt = failure.occurredAt.minusSeconds(1)))).size)
    }

    @Test fun partialAndDifferentSurahSuccessCannotClearContinuousCare() {
        val failure = event("failure", succeeded = false)
        val tooSmall = event("small").copy(target = target.copy(startAyah = 3, endAyah = 4, anchorAyah = 4),
            occurredAt = now.minusSeconds(5))
        assertEquals(1, queue(listOf(failure, tooSmall)).size)
        assertEquals(1, queue(listOf(failure, tooSmall.copy(target = target.copy(surah = 2)))).size)
    }

    @Test fun continuousSuccessNeverClearsDifferentLinkingDirections() {
        val previous = PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT, 1, 2, 3, 3)
        val next = PassageRecallTarget(PassageRecallKind.CURRENT_TO_NEXT, 1, 2, 3, 2)
        val range = PassageRecallTarget(PassageRecallKind.RANGE_START_TO_CURRENT, 1, 1, 3, 3)
        val failures = listOf(previous, next, range).mapIndexed { i, linking ->
            event("failure-$i", succeeded = false).copy(target = linking)
        }
        val continuous = event("continuous").copy(target = target.copy(startAyah = 1, endAyah = 5, anchorAyah = 5),
            occurredAt = now.minusSeconds(5))
        val care = queue(failures + continuous)
        assertEquals(3, care.size)
        assertTrue(care.all { it.reason == PassageCareReason.LINKING_NEEDS_PRACTICE })
        assertEquals(2, queue(failures + continuous.copy(target = previous)).size)
    }

    @Test fun unconfirmedAndFutureAttemptsCannotChangeTheObservedQueue() {
        val failure = event("failure", succeeded = false)
        val unconfirmed = event("unconfirmed").copy(parentConfirmed = false, occurredAt = now)
        val future = event("future").copy(occurredAt = now.plusMillis(1))
        assertEquals(listOf("failure"), queue(listOf(failure, unconfirmed, future)).map { it.eventId })
        assertTrue(queue(listOf(unconfirmed, future)).isEmpty())
        assertTrue(queue(listOf(failure, event("at-boundary").copy(occurredAt = now))).isEmpty())
    }

    @Test fun queueOrderAndSameTimestampSelectionDoNotDependOnDatabaseOrder() {
        val old = event("old", succeeded = false).copy(target = target.copy(surah = 2), occurredAt = now.minusSeconds(20))
        val fail = event("z", succeeded = false)
        val success = event("a")
        assertEquals(listOf("old", "z"), queue(listOf(old, fail, success)).map { it.eventId })
        assertEquals(queue(listOf(old, fail, success)), queue(listOf(success, fail, old)))
        assertEquals(listOf("old", "z"), queue(listOf(old, fail)).map { it.eventId })
    }

    @Test fun duplicateExactReplayIsHarmlessButConflictingEventsAndOwnersFailClosed() {
        val failure = event("failure", succeeded = false)
        assertEquals(1, queue(listOf(failure, failure)).size)
        assertThrows(IllegalArgumentException::class.java) { queue(listOf(failure, failure.copy(assisted = true))) }
        assertThrows(IllegalArgumentException::class.java) { queue(listOf(failure.copy(childId = other))) }
        assertThrows(IllegalArgumentException::class.java) {
            PassageCareQueue.recommendations(child, emptyList(), catalog, Instant.EPOCH.minusMillis(1))
        }
    }

    @Test fun sourceBoundsAreValidatedBeforeAnyPracticeRecommendation() {
        assertThrows(IllegalArgumentException::class.java) {
            queue(listOf(event("out-of-source").copy(target = target.copy(endAyah = 11, anchorAyah = 11))))
        }
    }

    @Test fun coveringIndexRequiresBothSourceEndpointsRatherThanMereOverlap() {
        fun range(id: String, start: Int, end: Int, success: Boolean, secondsAgo: Long) =
            event(id, success).copy(target = target.copy(startAyah = start, endAyah = end, anchorAyah = end),
                occurredAt = now.minusSeconds(secondsAgo))
        val failures = listOf(range("a", 2, 3, false, 10), range("b", 5, 6, false, 10),
            range("c", 8, 10, false, 10), range("d", 1, 9, false, 10), range("e", 1, 10, false, 10))
        val proofs = listOf(range("left", 1, 6, true, 5), range("right", 7, 10, true, 7),
            range("middle", 2, 9, true, 8))
        assertEquals(listOf("d", "e"), queue(failures + proofs).map { it.eventId })
        assertEquals(queue(failures + proofs), queue((failures + proofs).reversed()))
    }

    private fun queue(events: List<PassageRecallEvidence>) = PassageCareQueue.recommendations(child, events, catalog, now)
    private fun event(id: String, succeeded: Boolean = true) = PassageRecallEvidence(id, child, target,
        hiddenText = true, continuous = true, assisted = false, succeeded = succeeded, parentConfirmed = true,
        occurredAt = now.minusSeconds(10))
    private fun syntheticCatalog(): QuranCatalog {
        val surahs = (1..114).map { SurahInfo(it, "Synthetic station $it", "Synthetic station $it", 10) }
        return QuranCatalog(surahs, surahs.flatMap { surah -> (1..10).map {
            QuranVerse(AyahKey(surah.number, it), "Synthetic path ${surah.number}/$it")
        } })
    }
}
