package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.QuranVerse
import com.qurangarden.core.quran.SurahInfo
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class GardenMilestoneEventsTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val other = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
    private val at = Instant.parse("2026-01-01T12:00:00Z")
    private var identity = 0
    private val catalog = syntheticCatalog()

    @Test fun surahBadgeNeedsEveryCanonicalAyahAndNeverInfersAJuz() {
        val partial = listOf(grant(1), grant(3))
        assertTrue(project(partial).events.isEmpty())
        val complete = project(partial + grant(2))
        assertEquals(listOf(1), complete.events.filter { it.kind == GardenMilestoneEventKind.SURAH_COMPLETED }
            .map { it.instance })
        assertTrue(complete.events.none { it.kind == GardenMilestoneEventKind.JUZ_COMPLETED })
    }

    @Test fun juzBadgeUsesTheExactValidatedPublisherBoundary() {
        val sourceCatalog = syntheticCatalog(700)
        val source = GardenSourceSections.fromPublisherMetadata(navigationMetadata().toByteArray(), sourceCatalog)
        val nineteen = (1..19).map { grant(it) }
        assertTrue(GardenMilestoneEvents.project(wallet(nineteen), sourceCatalog, source).events
            .none { it.kind == GardenMilestoneEventKind.JUZ_COMPLETED })
        val completed = GardenMilestoneEvents.project(wallet(nineteen + grant(20)), sourceCatalog, source)
        assertEquals(listOf(1), completed.events.filter { it.kind == GardenMilestoneEventKind.JUZ_COMPLETED }.map { it.instance })
        assertTrue(completed.events.none { it.kind == GardenMilestoneEventKind.SURAH_COMPLETED })
        assertThrows(IllegalArgumentException::class.java) {
            GardenMilestoneEvents.project(wallet(nineteen), catalog, source)
        }
    }

    @Test fun initialLearningAndAlternateOfflineEventsCannotFarmReviewMilestones() {
        val alternatives = (1..20).map { grant(1, ordinal = 2, day = it.toLong()) }
        assertTrue(project(alternatives).events.none { it.kind == GardenMilestoneEventKind.REVIEW_MILESTONE ||
            it.kind == GardenMilestoneEventKind.CONSISTENCY_MILESTONE })
        val actualSlots = (2..6).map { grant(1, ordinal = it) }
        assertEquals(listOf(5), project(actualSlots + alternatives).events
            .filter { it.kind == GardenMilestoneEventKind.REVIEW_MILESTONE }.map { it.instance })
        val initialLearningOnly = (1..3).map { grant(it) }
        assertTrue(project(initialLearningOnly).events.none { it.kind == GardenMilestoneEventKind.REVIEW_MILESTONE })
    }

    @Test fun nonconsecutiveActivityRequiresDifferentDatesAndDifferentCreditSlots() {
        val sameDay = listOf(grant(1), grant(2), grant(3))
        assertTrue(project(sameDay).events.none { it.kind == GardenMilestoneEventKind.CONSISTENCY_MILESTONE })
        val spaced = listOf(grant(1), grant(2, day = 9), grant(3, day = 90))
        assertEquals(listOf(3), project(spaced).events.filter {
            it.kind == GardenMilestoneEventKind.CONSISTENCY_MILESTONE }.map { it.instance })
        // No current-date input, consecutive-day requirement, expiration or reset exists.
        assertEquals(project(spaced).events, project(spaced.reversed()).events)
    }

    @Test fun activityMatchingReassignsAnEarlierSlotAndDoesNotLoseABadgeDuringUnion() {
        val aFirst = grant(1)
        val bFirst = grant(2)
        val aLater = grant(1, day = 1)
        val cLater = grant(3, day = 2)
        val prior = listOf(aFirst, aLater, bFirst, cLater)
        val expected = project(prior).events
        assertTrue(expected.any { it.kind == GardenMilestoneEventKind.CONSISTENCY_MILESTONE && it.instance == 3 })
        val olderAlternative = grant(3, day = -1)
        val merged = project(prior + olderAlternative).events
        assertTrue(merged.map { it.key }.containsAll(expected.map { it.key }))
        assertEquals(merged, project((prior + olderAlternative).reversed()).events)
    }

    @Test fun spendingARewardDoesNotConsumeOrReissueTheMilestoneEvidence() {
        val earned = listOf(grant(1), grant(2), grant(3))
        val before = wallet(earned)
        val option = ParentRewardDefinition(UUID.randomUUID(), child, ParentRewardKind.FAMILY_TIME,
            "Synthetic family option", 1, true, at)
        val spent = ParentRewards.request(before, option, UUID.randomUUID(), at.plusSeconds(1))
        assertEquals(GardenMilestoneEvents.project(before, catalog).events,
            GardenMilestoneEvents.project(spent, catalog).events)
        assertEquals(before.totalEarnedStars, spent.totalEarnedStars)
        assertEquals(before.totalEarnedStars - 1, spent.availableStars)
    }

    @Test fun ownershipAndUnsupportedSourceReferencesFailClosed() {
        assertThrows(IllegalArgumentException::class.java) {
            ParentRewardWallet(other, listOf(grant(1)))
        }
        assertThrows(IllegalArgumentException::class.java) { project(listOf(grant(4))) }
        assertThrows(IllegalArgumentException::class.java) {
            project(listOf(grant(1).copy(reviewAlgorithmVersion = 999)))
        }
        assertTrue(GardenMilestoneEvents.project(ParentRewardWallet(other), catalog).events.isEmpty())
    }

    @Test fun collectionIsBoundedImmutableAndHasStableChildScopedIdentities() {
        val collection = project((1..114).flatMap { surah -> (1..3).map { grant(it, surah) } })
        assertEquals(114, collection.events.count { it.kind == GardenMilestoneEventKind.SURAH_COMPLETED })
        assertTrue(collection.events.size <= GardenMilestoneEvents.MAX_EVENTS)
        assertEquals(collection.events.size, collection.events.map { it.key }.distinct().size)
        assertTrue(collection.events.all { it.childId == child && it.key.startsWith("$child:") })
        assertThrows(UnsupportedOperationException::class.java) {
            (collection.events as MutableList<*>).clear()
        }
        assertTrue(project(emptyList()).events.isEmpty())
    }

    private fun project(grants: List<EarnedStarGrant>) = GardenMilestoneEvents.project(wallet(grants), catalog)
    private fun wallet(grants: List<EarnedStarGrant>) = ParentRewardWallet(child, grants)
    private fun grant(ayah: Int, surah: Int = 1, ordinal: Int = 1, day: Long = 0) = EarnedStarGrant(
        child, "synthetic-garden-event-${identity++}", AyahKey(surah, ayah), ReviewEngine.ALGORITHM_VERSION,
        at.plus(day, ChronoUnit.DAYS), ordinal)

    private fun syntheticCatalog(firstSurahCount: Int = 3): QuranCatalog {
        val surahs = (1..114).map { SurahInfo(it, "Synthetic station $it", "Synthetic station $it",
            if (it == 1) firstSurahCount else 3) }
        return QuranCatalog(surahs, surahs.flatMap { surah -> (1..surah.ayahCount).map {
            QuranVerse(AyahKey(surah.number, it), "Synthetic path ${surah.number}/$it")
        } })
    }

    private fun navigationMetadata(): String = buildString {
        append("<quran><juzs>")
        for (index in 1..30) append("<juz index=\"$index\" sura=\"1\" aya=\"${1 + (index - 1) * 20}\"/>")
        append("</juzs><pages>")
        for (index in 1..604) append("<page index=\"$index\" sura=\"1\" aya=\"$index\"/>")
        append("</pages></quran>")
    }
}
