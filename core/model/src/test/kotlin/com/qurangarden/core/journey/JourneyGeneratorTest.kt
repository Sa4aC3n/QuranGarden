package com.qurangarden.core.journey

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.learning.ReviewQueue
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class JourneyGeneratorTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val now = Instant.parse("2026-10-07T09:00:00Z")
    private val zone = ZoneId.of("Africa/Cairo")
    private fun key(type: JourneyType = JourneyType.MORNING) =
        JourneyKey(child, now.atZone(zone).toLocalDate(), type)

    @Test fun morningHasTheRequiredRhythmWithoutInventingTheWhyCard() {
        val plan = JourneyGenerator.generate(key(), now, zone, emptyList(), listOf(AyahKey(1, 1)), 1)
        assertEquals(listOf(JourneyStepKind.WHY_CARD, JourneyStepKind.OLD_REVIEW,
            JourneyStepKind.LISTEN, JourneyStepKind.NEW_MEMORIZATION, JourneyStepKind.REPEAT,
            JourneyStepKind.RECALL, JourneyStepKind.LINK, JourneyStepKind.VERIFY,
            JourneyStepKind.CELEBRATE), plan.items.map { it.kind })
        assertEquals(JourneyItemStatus.UNAVAILABLE, plan.items.first().status)
        assertEquals(JourneyUnavailableReason.SOURCE_UNAVAILABLE, plan.items.first().unavailableReason)
        assertNull(plan.items.first().contentId)
        assertEquals(JourneyStepKind.LISTEN, plan.currentItem?.kind)
        assertFalse(plan.reviewOnly)
    }

    @Test fun eveningStartsWithRecallAndNeverAddsHeavyNewLearningOrCelebration() {
        val learned = progress(1).copy(firstLearnedAt = now.minusSeconds(60),
            lastRecallAt = now.minusSeconds(10), successfulRecallCount = 1)
        val plan = JourneyGenerator.generate(key(JourneyType.EVENING), now, zone,
            listOf(learned), listOf(AyahKey(1, 2)), 2)
        assertEquals(listOf(JourneyStepKind.RECALL, JourneyStepKind.SMART_REVIEW,
            JourneyStepKind.VERIFY, JourneyStepKind.MEANING, JourneyStepKind.CONNECTED_RECITATION,
            JourneyStepKind.CLOSING_CARD), plan.items.map { it.kind })
        assertEquals(listOf(AyahKey(2, 1)), plan.items.first().targetAyahs)
        assertTrue(plan.items.none { it.kind == JourneyStepKind.NEW_MEMORIZATION || it.kind == JourneyStepKind.CELEBRATE })
        assertEquals(JourneyUnavailableReason.SOURCE_UNAVAILABLE,
            plan.items.single { it.kind == JourneyStepKind.MEANING }.unavailableReason)
    }

    @Test fun backlogExceedingThresholdReplacesNewMemorizationWithReviewCare() {
        val due = (1..11).map { progress(it) }
        val plan = JourneyGenerator.generate(key(), now, zone, due, listOf(AyahKey(2, 12)), 3)
        assertTrue(plan.reviewOnly)
        assertTrue(plan.items.none { it.kind == JourneyStepKind.NEW_MEMORIZATION })
        assertEquals(listOf(AyahKey(2, 1), AyahKey(2, 2), AyahKey(2, 3)),
            plan.items.single { it.kind == JourneyStepKind.REVIEW_CARE }.targetAyahs)
        val atThreshold = JourneyGenerator.generate(key(), now, zone, due.take(10),
            listOf(AyahKey(2, 12)), 3)
        assertFalse(atThreshold.reviewOnly)
        assertTrue(atThreshold.items.any { it.kind == JourneyStepKind.NEW_MEMORIZATION })
    }

    @Test fun absentNewPassageUsesCareInsteadOfAnEmptyMemorizationPromise() {
        val plan = JourneyGenerator.generate(key(), now, zone, listOf(progress(1)), emptyList(), 1)
        assertEquals(listOf(AyahKey(2, 1)), plan.items.single { it.kind == JourneyStepKind.REVIEW_CARE }.targetAyahs)
        assertTrue(plan.items.none { it.kind == JourneyStepKind.NEW_MEMORIZATION })
    }

    @Test fun reviewPriorityAndTieBreaksAreDeterministicAcrossDatabaseOrdering() {
        val weak = progress(4).copy(status = MemorizationStatus.NEEDS_REVIEW,
            recentFailureCount = 2, nextReviewAt = now.minusSeconds(60))
        val failed = progress(3).copy(recentFailureCount = 1, nextReviewAt = now.plusSeconds(60))
        val stableA = progress(1).copy(status = MemorizationStatus.STABLE)
        val stableB = progress(2).copy(status = MemorizationStatus.STABLE)
        val future = progress(5).copy(nextReviewAt = now.plusSeconds(86400))
        val input = listOf(future, stableB, failed, weak, stableA)
        val expected = listOf(weak, failed, stableA, stableB)
        assertEquals(expected, JourneyGenerator.reviewQueue(input, now))
        assertEquals(expected, JourneyGenerator.reviewQueue(input.reversed(), now))
    }

    @Test fun sharedCareQueueDrivesJourneyTargetsAndBacklogWithoutRewritingSchedules() {
        val due = (1..9).map { progress(it) }
        val futureCare = progress(10).copy(status = MemorizationStatus.NEEDS_REVIEW,
            nextReviewAt = now.plusSeconds(86400))
        val unscheduledCare = progress(11).copy(recentFailureCount = 1, nextReviewAt = null)
        val input = (due + futureCare + unscheduledCare).reversed()
        val expectedTargets = listOf(unscheduledCare.ayah, futureCare.ayah, due.first().ayah)
        val morning = JourneyGenerator.generate(key(), now, zone, input, listOf(AyahKey(2, 12)), 3)
        val evening = JourneyGenerator.generate(key(JourneyType.EVENING), now, zone, input, emptyList(), 3)

        assertEquals(ReviewQueue.recommendations(input, now).map { it.progress },
            JourneyGenerator.reviewQueue(input, now))
        assertTrue(morning.reviewOnly)
        assertEquals(expectedTargets, morning.items.single { it.kind == JourneyStepKind.OLD_REVIEW }.targetAyahs)
        assertEquals(expectedTargets, morning.items.single { it.kind == JourneyStepKind.REVIEW_CARE }.targetAyahs)
        assertEquals(expectedTargets, evening.items.single { it.kind == JourneyStepKind.SMART_REVIEW }.targetAyahs)
        val atThreshold = JourneyGenerator.generate(key(), now, zone, due + futureCare,
            listOf(AyahKey(2, 12)), 3)
        assertFalse(atThreshold.reviewOnly)
        assertEquals(listOf(AyahKey(2, 12)), atThreshold.items.single { it.kind == JourneyStepKind.NEW_MEMORIZATION }.targetAyahs)
        assertEquals(now.plusSeconds(86400), futureCare.nextReviewAt)
        assertNull(unscheduledCare.nextReviewAt)
        assertEquals(JourneyGenerator.ALGORITHM_VERSION, morning.generationAlgorithmVersion)
        assertEquals(1, morning.reviewAlgorithmVersion)
    }

    @Test fun alreadyLearnedAndFailedAyahsAreNotTreatedAsFreshNewMemorization() {
        val learned = progress(1)
        val failed = progress(2).copy(successfulRecallCount = 0, status = MemorizationStatus.NEEDS_REVIEW)
        val plan = JourneyGenerator.generate(key(), now, zone, listOf(learned, failed),
            listOf(learned.ayah, failed.ayah, AyahKey(2, 3)), 3)
        assertEquals(listOf(AyahKey(2, 3)), plan.items.single { it.kind == JourneyStepKind.NEW_MEMORIZATION }.targetAyahs)
    }

    @Test fun sourcedCardsAndMeaningsNeedExplicitAvailabilityForTheWholePassage() {
        val learned = progress(1).copy(firstLearnedAt = now, lastRecallAt = now)
        val content = JourneyContentAvailability("why-source-record-1", "closing-source-record-2", setOf(learned.ayah))
        val morning = JourneyGenerator.generate(key(), now, zone, listOf(learned), emptyList(), 1, content)
        assertEquals(JourneyItemStatus.PENDING, morning.items.first().status)
        assertEquals("why-source-record-1", morning.items.first().contentId)
        val evening = JourneyGenerator.generate(key(JourneyType.EVENING), now, zone, listOf(learned),
            emptyList(), 1, content)
        assertEquals(JourneyItemStatus.PENDING, evening.items.single { it.kind == JourneyStepKind.MEANING }.status)
        assertEquals("closing-source-record-2", evening.items.last().contentId)
    }

    @Test fun localDateUsesTheChosenZoneAndRejectsUtcDayAssumptions() {
        val nearMidnight = Instant.parse("2026-10-07T22:30:00Z")
        val localKey = JourneyKey(child, LocalDate.of(2026, 10, 8), JourneyType.MORNING)
        val plan = JourneyGenerator.generate(localKey, nearMidnight, zone, emptyList(), emptyList(), 1)
        assertEquals("Africa/Cairo", plan.zoneId)
        assertEquals(LocalDate.of(2026, 10, 8), plan.key.localDate)
        assertThrows(IllegalArgumentException::class.java) {
            JourneyGenerator.generate(localKey.copy(localDate = LocalDate.of(2026, 10, 7)),
                nearMidnight, zone, emptyList(), emptyList(), 1)
        }
    }

    @Test fun crossChildDuplicateSnapshotsAndInvalidQuantitiesFailBeforeGeneration() {
        val other = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
        assertThrows(IllegalArgumentException::class.java) {
            JourneyGenerator.generate(key(), now, zone, listOf(progress(1).copy(childId = other)), emptyList(), 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            JourneyGenerator.generate(key(), now, zone, listOf(progress(1), progress(1)), emptyList(), 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            JourneyGenerator.generate(key(), now, zone, emptyList(), listOf(AyahKey(1, 1), AyahKey(1, 1)), 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            JourneyGenerator.generate(key(), now, zone, emptyList(), emptyList(), 0)
        }
    }

    @Test fun companionRepeatsPersistedPositionWithoutPassiveMasteryOrAutoplay() {
        val session = CompanionSession(child, CompanionMode.BEDTIME, listOf(AyahKey(1, 1), AyahKey(1, 2)), 2)
        var cursor = CompanionState(session)
        assertTrue(session.audioFirst)
        assertTrue(session.lowStimulation)
        assertFalse(session.grantsMastery)
        assertFalse(session.showCelebration)
        assertFalse(cursor.autoPlayOnRestore)
        assertEquals(AyahKey(1, 1), cursor.currentAyah)
        cursor = checkNotNull(cursor.next())
        assertEquals(1, cursor.currentRepeatIndex)
        cursor = checkNotNull(cursor.next())
        assertEquals(AyahKey(1, 2), cursor.currentAyah)
        assertEquals(0, cursor.currentRepeatIndex)
        cursor = checkNotNull(cursor.next())
        assertNull(cursor.next())
        assertThrows(IllegalArgumentException::class.java) { CompanionState(session, currentAyahIndex = 2) }
    }

    private fun progress(ayah: Int) = AyahProgress(child, AyahKey(2, ayah), MemorizationStatus.MEMORIZED,
        now.minusSeconds(86400), now.minusSeconds(60), now.minusSeconds(60),
        1, 0, 0.0, now.minusSeconds(1), now.minusSeconds(60))
}
