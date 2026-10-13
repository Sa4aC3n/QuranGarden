package com.qurangarden.core.learning

import com.qurangarden.core.model.*
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ParentLearningReportTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val now = Instant.parse("2026-10-12T21:10:00Z")
    private val zone = ZoneId.of("Africa/Cairo")
    private fun progress(ayah: Int = 1) = AyahProgress(child, AyahKey(1, ayah),
        MemorizationStatus.MEMORIZED, now, now, now, 1, 0, 0.0, now, now)
    private fun attempt(id: String = "ayah", time: Instant = now) = RecallEvidence(id,
        ProgressKey(child, AyahKey(1, 1)), true, true, true, time)
    private fun passage(id: String = "passage", time: Instant = now) = PassageRecallEvidence(id,
        child, PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 2, 2),
        true, true, false, true, true, time)
    private fun report(progress: List<AyahProgress> = emptyList(),
        attempts: List<RecallEvidence> = emptyList(), passages: List<PassageRecallEvidence> = emptyList()) =
        ParentLearningReports.build(child, progress, attempts, passages, now, zone)

    @Test fun cairoMidnightUsesLocalDatesAndProducesFourteenDaysIncludingZeroDays() {
        val r = report(listOf(progress()), listOf(attempt()))
        assertEquals("2026-10-13", r.days.last().date.toString())
        assertEquals(14, r.days.size)
        assertEquals(1, r.days.last().firstLearnedAyahs)
        assertEquals(1, r.days.last().verifiedAyahAttempts)
        assertTrue(r.days.dropLast(1).all { it.ayahAttempts == 0 })
    }

    @Test fun retriesCountOnceAndPassagesNeverMultiplyIndividualAyahLearning() {
        val r = report(listOf(progress()), listOf(attempt(), attempt()), listOf(passage(), passage()))
        assertEquals(1, r.learnedAyahs)
        assertEquals(1, r.days.last().ayahAttempts)
        assertEquals(1, r.days.last().passageAttempts)
        assertEquals(1, r.days.last().verifiedPassageAttempts)
        assertEquals(2, r.recentHistory.size)
    }

    @Test fun futureEvidenceAndLearningAreExcludedAndOldHistoryDoesNotEnterDailyWindow() {
        val old = now.minusSeconds(20 * 86400)
        val r = report(listOf(progress().copy(firstLearnedAt = now.plusMillis(1))),
            listOf(attempt("future", now.plusMillis(1)), attempt("old", old)),
            listOf(passage("future-passage", now.plusMillis(1))))
        assertEquals(0, r.learnedAyahs)
        assertEquals(0, r.days.sumOf { it.ayahAttempts + it.passageAttempts })
        assertEquals(listOf("old"), r.recentHistory.map { it.eventId })
    }

    @Test fun assistedFailedAndUnconfirmedEvidenceIsHistoryRatherThanVerifiedSuccess() {
        val r = report(attempts = listOf(attempt().copy(parentConfirmed = false)),
            passages = listOf(passage().copy(assisted = true)))
        assertEquals(0, r.days.last().verifiedAyahAttempts)
        assertEquals(0, r.days.last().verifiedPassageAttempts)
        assertTrue(r.recentHistory.none { it.verified })
        assertEquals(listOf(AyahKey(1, 1), AyahKey(1, 2)), r.difficultAyahs.map { it.ayah })
    }

    @Test fun laterSuccessfulPassageClearsPassageCareButPreservesAyahCare() {
        val p = progress().copy(status = MemorizationStatus.NEEDS_REVIEW, recentFailureCount = 2)
        val r = report(listOf(p), passages = listOf(passage("failed", now.minusMillis(1)).copy(succeeded = false),
            passage("success")))
        assertEquals(1, r.difficultAyahs.size)
        assertEquals(2, r.difficultAyahs.single().recentAyahFailures)
        assertFalse(r.difficultAyahs.single().latestPassageNeedsPractice)
        assertEquals(1, r.dueReviewAyahs)
    }

    @Test fun parentUnconfirmedFailureCannotAssignPassageCare() {
        assertTrue(report(passages = listOf(passage().copy(parentConfirmed = false, succeeded = false)))
            .difficultAyahs.isEmpty())
    }

    @Test fun crossChildAndConflictingIdentitiesFailClosed() {
        val other = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
        reject { report(listOf(progress().copy(childId = other))) }
        reject { report(attempts = listOf(attempt().copy(key = ProgressKey(other, AyahKey(1, 1))))) }
        reject { report(passages = listOf(passage().copy(childId = other))) }
        reject { report(attempts = listOf(attempt(), attempt().copy(parentConfirmed = false))) }
        reject { report(attempts = listOf(attempt("same")), passages = listOf(passage("same"))) }
    }

    @Test fun stableCountRequiresStoredProgressAndHistoryIsBoundedDeterministically() {
        val events = (0..24).map { attempt("event-$it", now.minusMillis(it.toLong())) }
        val r = report(listOf(progress().copy(status = MemorizationStatus.STABLE, successfulRecallCount = 3)),
            events.reversed())
        assertEquals(1, r.stableAyahs)
        assertEquals(20, r.recentHistory.size)
        assertEquals("event-0", r.recentHistory.first().eventId)
        assertEquals("event-19", r.recentHistory.last().eventId)
        assertEquals(r, report(listOf(progress().copy(status = MemorizationStatus.STABLE, successfulRecallCount = 3)), events))
    }

    private fun reject(block: () -> Unit) {
        try { block(); fail("Expected invalid report input to be rejected") } catch (_: IllegalArgumentException) { }
    }
}
