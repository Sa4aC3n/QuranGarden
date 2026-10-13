package com.qurangarden.core.journey

import com.qurangarden.core.learning.PassageCareReason
import com.qurangarden.core.learning.PassageCareRecommendation
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.QuranVerse
import com.qurangarden.core.quran.SurahInfo
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class JourneyPassageCareGeneratorTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val now = Instant.parse("2026-10-13T09:00:00Z")
    private val zone = ZoneId.of("Africa/Cairo")
    private val catalog = QuranCatalog((1..114).map { SurahInfo(it, "Synthetic $it", "Synthetic $it", 40) },
        (1..114).flatMap { surah -> (1..40).map { QuranVerse(AyahKey(surah, it), "Synthetic $surah/$it") } })
    private val target = PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 2, 3, 3)

    @Test fun oldestConnectedCarePrecedesHealthyReviewAndNewLearningWithoutChangingTheirEvidence() {
        val progress = listOf(progress(1), progress(2))
        val care = care(target)
        val plan = generate(listOf(care), quantity = 5, progress = progress)
        val item = plan.items[1]
        assertEquals(JourneyStepKind.CONNECTED_RECITATION, item.kind)
        assertEquals(listOf(target), item.passageRecallTargets)
        assertEquals(target.ayahs, item.targetAyahs)
        assertEquals(item, plan.currentItem)
        assertEquals(listOf(AyahKey(2, 1), AyahKey(2, 2)), plan.items[2].targetAyahs)
        assertEquals(listOf(AyahKey(1, 20), AyahKey(1, 21), AyahKey(1, 22)),
            plan.items.single { it.kind == JourneyStepKind.NEW_MEMORIZATION }.targetAyahs)
        assertEquals(1, progress.first().successfulRecallCount)
        assertEquals(now.minusSeconds(1), progress.first().nextReviewAt)
        assertTrue(item.evidenceEventIds.isEmpty())
        assertEquals(2, plan.generationAlgorithmVersion)
        assertEquals(1, plan.reviewAlgorithmVersion)
    }

    @Test fun everyLinkDirectionRetainsItsExactTargetRatherThanACollectionOfAyahBooleans() {
        listOf(PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT, 1, 2, 3, 3),
            PassageRecallTarget(PassageRecallKind.CURRENT_TO_NEXT, 1, 2, 3, 2),
            PassageRecallTarget(PassageRecallKind.RANGE_START_TO_CURRENT, 1, 1, 3, 3)).forEach { direction ->
            val item = generate(listOf(care(direction))).currentItem!!
            assertEquals(JourneyStepKind.LINK, item.kind)
            assertEquals(listOf(direction), item.passageRecallTargets)
            assertEquals(direction.ayahs, item.targetAyahs)
        }
    }

    @Test fun wholeLongPassageConsumesTheSuggestedQuantityWithoutFragmentationOrFalseNewLearning() {
        val whole = target.copy(startAyah = 1, endAyah = 30, anchorAyah = 30)
        listOf(JourneyType.MORNING, JourneyType.EVENING).forEach { type ->
            val plan = generate(listOf(care(whole)), quantity = 1, type = type, progress = listOf(progress(1)))
            assertTrue(plan.reviewOnly)
            assertEquals(whole.ayahs, plan.currentItem!!.targetAyahs)
            assertEquals(listOf(whole), plan.currentItem!!.passageRecallTargets)
            assertEquals(1, plan.items.count { it.targetAyahs.isNotEmpty() })
            assertTrue(plan.items.none { it.kind == JourneyStepKind.NEW_MEMORIZATION })
            assertTrue(plan.items.filter { it.kind in setOf(JourneyStepKind.OLD_REVIEW, JourneyStepKind.SMART_REVIEW,
                JourneyStepKind.REVIEW_CARE) }.all { it.status == JourneyItemStatus.UNAVAILABLE })
        }
    }

    @Test fun careBacklogContributesToTheThresholdAndSuppressesNewLearningOnlyWhenExceeded() {
        val cares = listOf(care(target), care(target.copy(surah = 3), "second"))
        val reviews = (1..9).map { progress(it) }
        assertTrue(generate(cares, quantity = 5, progress = reviews).reviewOnly)
        assertTrue(generate(cares, quantity = 5, progress = reviews).items.none { it.kind == JourneyStepKind.NEW_MEMORIZATION })
        val atThreshold = generate(cares, quantity = 5, progress = reviews.take(8))
        assertFalse(atThreshold.reviewOnly)
        assertEquals(3, atThreshold.items.single { it.kind == JourneyStepKind.NEW_MEMORIZATION }.targetAyahs.size)
    }

    @Test fun careOrderingIsDeterministicAndOlderObservationComesFirstAcrossDatabaseOrder() {
        val early = care(target.copy(surah = 4), "older").copy(occurredAt = now.minusSeconds(30))
        val tiedA = care(target.copy(surah = 2), "a")
        val tiedB = care(target, "b")
        val list = listOf(tiedA, early, tiedB)
        assertEquals(generate(list), generate(list.reversed()))
        assertEquals(listOf(early.target), generate(list).currentItem!!.passageRecallTargets)
        assertEquals(listOf(tiedB.target), generate(listOf(tiedA, tiedB)).currentItem!!.passageRecallTargets)
        assertEquals(generate(list), generate(list + early))
    }

    @Test fun eveningCareRunsBeforeTodaysRecallAndNeverIntroducesNewLearning() {
        val plan = generate(listOf(care(target)), quantity = 3, type = JourneyType.EVENING,
            progress = listOf(progress(1).copy(firstLearnedAt = now)))
        assertEquals(JourneyStepKind.CONNECTED_RECITATION, plan.items.first().kind)
        assertEquals(JourneyStepKind.RECALL, plan.items[1].kind)
        assertEquals(listOf(AyahKey(2, 1)), plan.items[1].targetAyahs)
        assertTrue(plan.items.none { it.kind == JourneyStepKind.NEW_MEMORIZATION })
    }

    @Test fun unsupportedOwnerTimeCanonicalBoundaryAndConflictingEventIdentityFailClosed() {
        val observed = care(target)
        listOf(observed.copy(childId = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")),
            observed.copy(occurredAt = now.plusMillis(1)),
            observed.copy(occurredAt = Instant.EPOCH.minusMillis(1)),
            observed.copy(target = target.copy(endAyah = 41, anchorAyah = 41)),
            observed.copy(reason = PassageCareReason.LINKING_NEEDS_PRACTICE),
            observed.copy(eventId = "\n")).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { generate(listOf(invalid)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            generate(listOf(observed, observed.copy(target = target.copy(surah = 2))))
        }
        assertThrows(IllegalStateException::class.java) {
            JourneyGenerator.generate(key(), now, zone, emptyList(), emptyList(), 1, passageCare = listOf(observed))
        }
    }

    @Test fun emptyCareKeepsTheExistingRhythmAndGenerationOneMetadataCannotBeRetroactivelyChanged() {
        val plan = generate(emptyList(), quantity = 2)
        assertEquals(9, plan.items.size)
        assertTrue(plan.items.all { it.passageRecallTargets.isEmpty() })
        assertEquals(listOf(AyahKey(1, 20), AyahKey(1, 21)),
            plan.items.single { it.kind == JourneyStepKind.NEW_MEMORIZATION }.targetAyahs)
        val old = plan.copy(generationAlgorithmVersion = 1)
        assertEquals(plan.items, old.items)
        assertThrows(IllegalArgumentException::class.java) {
            generate(listOf(care(target))).copy(generationAlgorithmVersion = 1)
        }
    }

    @Test fun explicitRequirementsRejectWrongKindsIrrelevantRangesAndDuplicateTargets() {
        assertThrows(IllegalArgumentException::class.java) {
            JourneyItem(0, JourneyStepKind.LISTEN, target.ayahs, passageRecallTargets = listOf(target))
        }
        assertThrows(IllegalArgumentException::class.java) {
            JourneyItem(0, JourneyStepKind.LINK, target.ayahs, passageRecallTargets = listOf(target))
        }
        assertThrows(IllegalArgumentException::class.java) {
            JourneyItem(0, JourneyStepKind.CONNECTED_RECITATION, listOf(AyahKey(1, 2)), passageRecallTargets = listOf(target))
        }
        assertThrows(IllegalArgumentException::class.java) {
            JourneyItem(0, JourneyStepKind.CONNECTED_RECITATION, target.ayahs, passageRecallTargets = listOf(target, target))
        }
    }

    private fun key(type: JourneyType = JourneyType.MORNING) = JourneyKey(child, now.atZone(zone).toLocalDate(), type)
    private fun care(target: PassageRecallTarget, eventId: String = "observed-failure") =
        PassageCareRecommendation(child, target, if (target.kind == PassageRecallKind.CONTINUOUS)
            PassageCareReason.CONTINUOUS_NEEDS_PRACTICE else PassageCareReason.LINKING_NEEDS_PRACTICE,
            eventId, now.minusSeconds(10))
    private fun generate(cares: List<PassageCareRecommendation>, quantity: Int = 1,
        type: JourneyType = JourneyType.MORNING, progress: List<AyahProgress> = emptyList()) =
        JourneyGenerator.generate(key(type), now, zone, progress, (20..29).map { AyahKey(1, it) }, quantity,
            passageCare = cares, catalog = catalog)
    private fun progress(ayah: Int) = AyahProgress(child, AyahKey(2, ayah), MemorizationStatus.MEMORIZED,
        now.minusSeconds(86400), now.minusSeconds(60), now.minusSeconds(60), 1, 0, 0.0,
        now.minusSeconds(1), now.minusSeconds(60))
}
