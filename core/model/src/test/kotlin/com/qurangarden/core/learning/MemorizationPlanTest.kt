package com.qurangarden.core.learning

import com.qurangarden.core.journey.JourneyGenerator
import com.qurangarden.core.journey.JourneyKey
import com.qurangarden.core.journey.JourneyStepKind
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.model.*
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.TanzilQuranParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class MemorizationPlanTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val otherChild = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
    private val now = Instant.parse("2026-10-11T09:00:00Z")
    private val sunday = LocalDate.of(2026, 10, 11)
    private val catalog = syntheticCatalog()
    private val plan = MemorizationPlan(child, 1, 2, 9, 127, 127, 3, now)

    @Test fun invalidStructuralRangesMasksTargetsVersionsAndTimesAreRejected() {
        listOf<() -> MemorizationPlan>(
            { plan.copy(surah = 0) }, { plan.copy(surah = 115) },
            { plan.copy(startAyah = 0) }, { plan.copy(endAyah = 1) },
            { plan.copy(memorizationDaysMask = -1) }, { plan.copy(memorizationDaysMask = 128) },
            { plan.copy(reviewDaysMask = -1) }, { plan.copy(reviewDaysMask = 128) },
            { plan.copy(weeklyTargetAyahs = 0) }, { plan.copy(weeklyTargetAyahs = 71) },
            { plan.copy(planAlgorithmVersion = 0) }, { plan.copy(planAlgorithmVersion = 2) },
            { plan.copy(updatedAt = Instant.EPOCH.minusNanos(1)) },
        ).forEach { create -> assertThrows(IllegalArgumentException::class.java) { create() } }
        assertEquals(70, plan.copy(weeklyTargetAyahs = 70).weeklyTargetAyahs)
        assertNull(plan.copy(weeklyTargetAyahs = null).weeklyTargetAyahs)
    }

    @Test fun canonicalBoundsComeFromTheCatalogBeforeAnyUntrustedRangeIsConsidered() {
        assertSame(plan, plan.validateCanonicalAyahs(catalog))
        listOf(plan.copy(endAyah = 11), plan.copy(endAyah = Int.MAX_VALUE),
            plan.copy(surah = 2)).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                invalid.proposedNewAyahs(catalog, emptyList(), sunday, 2)
            }
        }
    }

    @Test fun isoMasksGiveMondayBitZeroAndSundayBitSix() {
        val monday = LocalDate.of(2026, 10, 5)
        (0..6).forEach { bit ->
            val oneDay = plan.copy(memorizationDaysMask = 1 shl bit, reviewDaysMask = 1 shl (6 - bit))
            (0..6).forEach { offset ->
                assertEquals(bit == offset, oneDay.isMemorizationDay(monday.plusDays(offset.toLong())))
                assertEquals(6 - bit == offset, oneDay.isReviewDay(monday.plusDays(offset.toLong())))
            }
        }
    }

    @Test fun zeroMemorizationDaysKeepTheRoutineReviewOnlyWithoutHidingDueCare() {
        val reviewOnlyPlan = plan.copy(memorizationDaysMask = 0, reviewDaysMask = 0)
        val due = progress(2).copy(status = MemorizationStatus.NEEDS_REVIEW,
            recentFailureCount = 1, nextReviewAt = now)
        val proposed = reviewOnlyPlan.proposedNewAyahs(catalog, listOf(due), sunday, 3)
        val journey = JourneyGenerator.generate(JourneyKey(child, sunday, JourneyType.MORNING),
            now, ZoneId.of("UTC"), listOf(due), proposed, 3)
        assertTrue(proposed.isEmpty())
        assertEquals(listOf(due.ayah), journey.items.single { it.kind == JourneyStepKind.OLD_REVIEW }.targetAyahs)
        assertEquals(listOf(due.ayah), journey.items.single { it.kind == JourneyStepKind.REVIEW_CARE }.targetAyahs)
        assertEquals(JourneyGenerator.ALGORITHM_VERSION, journey.generationAlgorithmVersion)
        assertEquals(now, due.nextReviewAt)
    }

    @Test fun aReviewDayDoesNotAddNewMaterialAndAnOverlappingDayCanDoBoth() {
        val onlyMonday = plan.copy(memorizationDaysMask = 1, reviewDaysMask = 64)
        assertTrue(onlyMonday.isReviewDay(sunday))
        assertTrue(onlyMonday.proposedNewAyahs(catalog, emptyList(), sunday, 2).isEmpty())
        val both = onlyMonday.copy(memorizationDaysMask = 65)
        assertEquals(listOf(AyahKey(1, 2), AyahKey(1, 3)),
            both.proposedNewAyahs(catalog, emptyList(), sunday, 2))
    }

    @Test fun unverifiedNewAndListeningOnlyLearningRowsRemainEligibleInSourceOrder() {
        val rows = listOf(progress(4).copy(status = MemorizationStatus.LEARNING), progress(2))
        val expected = listOf(AyahKey(1, 2), AyahKey(1, 3), AyahKey(1, 4))
        assertEquals(expected, plan.proposedNewAyahs(catalog, rows, sunday, 3))
        assertEquals(expected, plan.proposedNewAyahs(catalog, rows.reversed(), sunday, 3))
        assertEquals(rows, listOf(progress(4).copy(status = MemorizationStatus.LEARNING), progress(2)))
    }

    @Test fun verifiedAndCareRowsAreSkippedWithoutLeavingThePlannedRange() {
        val verified = progress(2).copy(status = MemorizationStatus.MEMORIZED, successfulRecallCount = 1)
        val care = progress(3).copy(status = MemorizationStatus.NEEDS_REVIEW, recentFailureCount = 1)
        val outside = progress(10)
        assertEquals((4..9).map { AyahKey(1, it) },
            plan.proposedNewAyahs(catalog, listOf(outside, care, verified), sunday, 10))
    }

    @Test fun rangeExhaustionOffersNoInventedNextSurahOrNewAward() {
        val rows = (2..9).map { progress(it).copy(status = MemorizationStatus.MEMORIZED, successfulRecallCount = 1) }
        assertTrue(plan.proposedNewAyahs(catalog, rows, sunday, 10).isEmpty())
        assertEquals(AyahKey(1, 9), plan.copy(startAyah = 9).proposedNewAyahs(catalog,
            emptyList(), sunday, 10).single())
    }

    @Test fun wrongOwnerAndDuplicateRowsFailEvenOnAnUnscheduledDay() {
        val unscheduled = plan.copy(memorizationDaysMask = 0)
        assertThrows(IllegalArgumentException::class.java) {
            unscheduled.proposedNewAyahs(catalog, listOf(progress(2).copy(childId = otherChild)), sunday, 2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            unscheduled.proposedNewAyahs(catalog, listOf(progress(10), progress(10)), sunday, 2)
        }
    }

    @Test fun invalidDailyQuantityFailsRatherThanBeingSilentlyClamped() {
        listOf(0, 11, Int.MAX_VALUE).forEach { quantity ->
            assertThrows(IllegalArgumentException::class.java) {
                plan.copy(memorizationDaysMask = 0).proposedNewAyahs(catalog, emptyList(), sunday, quantity)
            }
        }
    }

    @Test fun proposedTargetsCannotBeModifiedByTheCaller() {
        val targets = plan.proposedNewAyahs(catalog, emptyList(), sunday, 2)
        assertThrows(UnsupportedOperationException::class.java) { (targets as MutableList<AyahKey>).clear() }
    }

    @Test fun weeklyCountIncludesTheMondayBoundaryAndExcludesPreviousWeekAndFutureLearning() {
        val monday = Instant.parse("2026-10-05T00:00:00Z")
        val rows = listOf(learned(1, monday.minusNanos(1)), learned(2, monday), learned(3, now),
            learned(4, now.plusNanos(1)), learned(5, Instant.parse("2026-10-12T00:00:00Z")))
        val result = plan.weeklyProgress(rows, now, ZoneId.of("UTC"))
        assertEquals(LocalDate.of(2026, 10, 5), result.weekStart)
        assertEquals(LocalDate.of(2026, 10, 12), result.weekEndExclusive)
        assertEquals(2, result.verifiedAyahCount)
        assertEquals(1, result.remainingAyahs)
        assertFalse(result.targetReached)
    }

    @Test fun weekRollsAtLocalMidnightAndUsesTheSuppliedZone() {
        val at = Instant.parse("2026-10-11T23:30:00Z")
        val beforeLocalMonday = Instant.parse("2026-10-11T20:59:59Z")
        val localMonday = Instant.parse("2026-10-11T21:00:00Z")
        val rows = listOf(learned(1, beforeLocalMonday), learned(2, localMonday))
        val cairo = plan.weeklyProgress(rows, at, ZoneId.of("Africa/Cairo"))
        assertEquals(LocalDate.of(2026, 10, 12), cairo.weekStart)
        assertEquals(1, cairo.verifiedAyahCount)
        val utc = plan.weeklyProgress(rows, at, ZoneId.of("UTC"))
        assertEquals(LocalDate.of(2026, 10, 5), utc.weekStart)
        assertEquals(2, utc.verifiedAyahCount)
        assertTrue(plan.copy(memorizationDaysMask = 1).isMemorizationDay(at.atZone(ZoneId.of("Africa/Cairo")).toLocalDate()))
        assertFalse(plan.copy(memorizationDaysMask = 1).isMemorizationDay(at.atZone(ZoneId.of("UTC")).toLocalDate()))
    }

    @Test fun repeatedClockHourAtDaylightSavingDoesNotDuplicateAyahs() {
        val at = Instant.parse("2026-11-01T07:30:00Z")
        val rows = listOf(learned(1, Instant.parse("2026-11-01T05:30:00Z")),
            learned(2, Instant.parse("2026-11-01T06:30:00Z")))
        val result = plan.weeklyProgress(rows, at, ZoneId.of("America/New_York"))
        assertEquals(LocalDate.of(2026, 10, 26), result.weekStart)
        assertEquals(LocalDate.of(2026, 11, 2), result.weekEndExclusive)
        assertEquals(2, result.verifiedAyahCount)
    }

    @Test fun yearBoundaryDoesNotSplitTheCurrentMondayBasedWeek() {
        val at = Instant.parse("2027-01-01T12:00:00Z")
        val result = plan.weeklyProgress(listOf(learned(1, Instant.parse("2026-12-28T00:00:00Z"))), at, ZoneId.of("UTC"))
        assertEquals(LocalDate.of(2026, 12, 28), result.weekStart)
        assertEquals(LocalDate.of(2027, 1, 4), result.weekEndExclusive)
        assertEquals(1, result.verifiedAyahCount)
    }

    @Test fun firstCreditedLearningCountsOnceDespiteListeningRepeatAndEarlyRecall() {
        val at = Instant.parse("2026-10-08T09:00:00Z")
        val initial = progress(1).copy(updatedAt = at.minusSeconds(10))
        val listened = ReviewEngine.listened(initial, at.minusSeconds(5))
        assertEquals(0, plan.weeklyProgress(listOf(listened), now, ZoneId.of("UTC")).verifiedAyahCount)
        val first = ReviewEngine.apply(listened, RecallEvidence("first", initial.key, true, true, true, at))
        val repeat = ReviewEngine.apply(first.progress, RecallEvidence("repeat", initial.key, true, true, true, at.plusSeconds(1)))
        val early = ReviewEngine.apply(repeat.progress, RecallEvidence("early", initial.key, true, true, true, at.plusSeconds(2)))
        assertTrue(first.creditedRecall)
        assertTrue(repeat.creditedRecall)
        assertFalse(early.creditedRecall)
        assertEquals(2, early.progress.successfulRecallCount)
        assertEquals(at, early.progress.firstLearnedAt)
        assertEquals(1, plan.weeklyProgress(listOf(early.progress), now, ZoneId.of("UTC")).verifiedAyahCount)
        assertEquals(early.progress, repeat.progress)
    }

    @Test fun changingRangeOrCareStatusDoesNotEraseFirstVerifiedLearning() {
        val rows = listOf(learned(1, now.minusSeconds(60)).copy(status = MemorizationStatus.NEEDS_REVIEW,
            recentFailureCount = 1), learned(10, now.minusSeconds(60)))
        assertEquals(2, plan.weeklyProgress(rows, now, ZoneId.of("UTC")).verifiedAyahCount)
        assertEquals(2, plan.copy(startAyah = 5, endAyah = 6).weeklyProgress(rows, now, ZoneId.of("UTC")).verifiedAyahCount)
    }

    @Test fun missingFirstLearningOrMissingCreditCannotCreateWeeklyProgress() {
        val rows = listOf(progress(1).copy(firstLearnedAt = now),
            progress(2).copy(successfulRecallCount = 1), progress(3).copy(status = MemorizationStatus.LEARNING))
        assertEquals(0, plan.weeklyProgress(rows, now, ZoneId.of("UTC")).verifiedAyahCount)
    }

    @Test fun weeklySummaryRejectsWrongOwnersAndDuplicateSnapshotsBeforeCounting() {
        assertThrows(IllegalArgumentException::class.java) {
            plan.weeklyProgress(listOf(learned(1, now).copy(childId = otherChild)), now, ZoneId.of("UTC"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            plan.weeklyProgress(listOf(learned(1, now), learned(1, now)), now, ZoneId.of("UTC"))
        }
    }

    @Test fun optionalGoalCanBeExceededWithoutClampingFactsOrGrantingRewards() {
        val rows = (1..5).map { learned(it, now.minusSeconds(60)) }
        val before = rows.toList()
        val reached = plan.weeklyProgress(rows, now, ZoneId.of("UTC"))
        assertEquals(5, reached.verifiedAyahCount)
        assertEquals(0, reached.remainingAyahs)
        assertTrue(reached.targetReached)
        val noGoal = plan.copy(weeklyTargetAyahs = null).weeklyProgress(rows, now, ZoneId.of("UTC"))
        assertEquals(5, noGoal.verifiedAyahCount)
        assertNull(noGoal.remainingAyahs)
        assertFalse(noGoal.targetReached)
        assertEquals(before, rows)
    }

    private fun progress(ayah: Int) = AyahProgress(child, AyahKey(1, ayah), MemorizationStatus.NEW,
        null, null, null, 0, 0, 0.0, null, now.minusSeconds(86400))

    private fun learned(ayah: Int, at: Instant) = progress(ayah).copy(status = MemorizationStatus.MEMORIZED,
        firstLearnedAt = at, lastRecallAt = at, successfulRecallCount = 1, updatedAt = at)

    private fun syntheticCatalog(): QuranCatalog {
        // Synthetic secular fixture; these labels and artificial counts are never production Quran.
        val text = buildString {
            for (surah in 1..114) for (ayah in 1..(if (surah == 1) 10 else 1)) {
                append("$surah|$ayah|Synthetic river station $surah/$ayah\n")
            }
        }
        val metadata = buildString {
            append("<quran><suras>")
            var offset = 0
            for (surah in 1..114) {
                val count = if (surah == 1) 10 else 1
                append("<sura index=\"$surah\" ayas=\"$count\" start=\"$offset\" name=\"Test $surah\" tname=\"Secular $surah\"/>")
                offset += count
            }
            append("</suras></quran>")
        }
        return TanzilQuranParser.parse(text.toByteArray(Charsets.UTF_8), metadata.toByteArray(Charsets.UTF_8))
    }
}
