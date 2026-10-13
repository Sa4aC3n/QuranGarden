package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.QuranVerse
import com.qurangarden.core.quran.SurahInfo
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class GardenMapTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val other = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
    private val now = Instant.parse("2026-10-12T10:00:00Z")
    private val catalog = syntheticCatalog()

    @Test fun allCanonicalSurahsHaveStationsBeforeAnyProgressExists() {
        val map = map()
        assertEquals((1..114).toList(), map.stations.map { it.surah })
        assertTrue(map.stations.all { it.status == GardenStationStatus.FUTURE })
        assertEquals(AyahKey(1, 1), map.nextAyah)
        assertEquals(0, map.growthStage)
        assertTrue(map.inventory.isEmpty())
    }

    @Test fun progressCountsDoNotManufactureUnearnedInventory() {
        val map = map(listOf(progress(1), progress(2), progress(3)))
        assertEquals(3, map.memorizedAyahs)
        assertEquals(3, map.stableAyahs)
        assertEquals(1, map.completedSurahs)
        assertEquals(GardenStationStatus.COMPLETE, map.stations.first().status)
        assertTrue(map.inventory.isEmpty())
        assertEquals(0, map.growthStage)
    }

    @Test fun inventoryProjectsDurableRecognizedUnlocksAndDeduplicatesTheirIdentity() {
        val map = map(rules = listOf("verified-ayahs-3", "verified-ayahs-1", "verified-ayahs-3", "unrecognized-99"))
        assertEquals(listOf(GardenDecoration.SPROUT, GardenDecoration.FLOWER), map.inventory.map { it.decoration })
        assertEquals(2, map.growthStage)
        assertEquals(listOf(1, 3), map.inventory.map { it.verifiedAyahThreshold })
    }

    @Test fun earnedDecorationsSurviveDifficultReviewAndNoLaterPractice() {
        val needsCare = progress(1).copy(status = MemorizationStatus.NEEDS_REVIEW, recentFailureCount = 1)
        val rules = listOf("verified-ayahs-1", "verified-ayahs-25")
        assertEquals(map(listOf(needsCare), rules).inventory, map(rules = rules).inventory)
        assertEquals(5, map(listOf(needsCare), rules).growthStage)
    }

    @Test fun nextStationUsesAnExplicitCanonicalChildPlanBeforeFallbackReview() {
        val due = progress(1).copy(nextReviewAt = now.minusSeconds(1))
        assertEquals(AyahKey(2, 2), map(listOf(due), planned = AyahKey(2, 2)).nextAyah)
        assertEquals(AyahKey(1, 1), map(listOf(due)).nextAyah)
        assertEquals(AyahKey(1, 2), map(listOf(progress(1))).nextAyah)
    }

    @Test fun reviewStationRetainsCompletedMemorizationCountsWithoutRemovingGrowth() {
        val learned = listOf(progress(1), progress(2), progress(3))
        val due = learned.map { if (it.ayah.ayah == 2) it.copy(nextReviewAt = now) else it }
        val station = map(due).stations.first()
        assertEquals(GardenStationStatus.REVIEW, station.status)
        assertEquals(3, station.memorizedAyahs)
        assertEquals(3, station.stableAyahs)
        assertEquals(1, station.reviewAyahs)
        assertEquals(AyahKey(1, 2), station.nextAyah)
        assertEquals(1, map(due).completedSurahs)
    }

    @Test fun unverifiedAndLearningCountsCannotDisplayMemorizedOrStableAyahs() {
        val unverified = progress(1).copy(firstLearnedAt = null, lastRecallAt = null)
        val learning = progress(2).copy(status = MemorizationStatus.LEARNING)
        val map = map(listOf(unverified, learning))
        assertEquals(0, map.memorizedAyahs)
        assertEquals(0, map.stableAyahs)
        assertEquals(2, map.stations.first().practicedAyahs)
        assertEquals(GardenStationStatus.GROWING, map.stations.first().status)
    }

    @Test fun duplicateCrossChildAndUnavailableReferencesFailClosed() {
        assertThrows(IllegalArgumentException::class.java) { map(listOf(progress(1), progress(1))) }
        assertThrows(IllegalArgumentException::class.java) { map(listOf(progress(1).copy(childId = other))) }
        assertThrows(IllegalArgumentException::class.java) { map(listOf(progress(4))) }
        assertThrows(IllegalArgumentException::class.java) { map(planned = AyahKey(1, 4)) }
        assertThrows(IllegalArgumentException::class.java) {
            GardenMap.overview(child, emptyList(), emptyList(), catalog, Instant.EPOCH.minusMillis(1))
        }
    }

    @Test fun stationOrderAndTotalsDoNotDependOnDatabaseRowOrder() {
        val input = listOf(progress(1), progress(2).copy(ayah = AyahKey(2, 2)))
        assertEquals(map(input), map(input.reversed()))
        assertEquals(2, map(input).memorizedAyahs)
    }

    @Test fun publisherJuzAndPageStartsAreCompleteCanonicalAndImmutable() {
        val catalog = navigationCatalog()
        val sections = GardenSourceSections.fromPublisherMetadata(navigationMetadata().toByteArray(), catalog)
        assertEquals(30, sections.juzStarts.size)
        assertEquals(604, sections.pageStarts.size)
        assertEquals(AyahKey(1, 1), sections.juzStarts.first().ayah)
        assertEquals(AyahKey(1, 604), sections.pageStarts.last().ayah)
        assertThrows(UnsupportedOperationException::class.java) {
            (sections.pageStarts as MutableList<*>).clear()
        }
        assertThrows(IllegalArgumentException::class.java) { sections.validateAgainst(navigationCatalog(701)) }
    }

    @Test fun sourceBackedSectionRangesPartitionTheCatalogWithoutInventedBoundaries() {
        val catalog = navigationCatalog()
        val sections = GardenSourceSections.fromPublisherMetadata(navigationMetadata().toByteArray(), catalog)
        val map = GardenMap.overview(child, listOf(progress(1)), emptyList(), catalog, now, sections = sections)
        assertEquals(catalog.verseCount, map.juzStations.sumOf { it.ayahCount })
        assertEquals(catalog.verseCount, map.pageStations.sumOf { it.ayahCount })
        assertEquals(20, map.juzStations.first().ayahCount)
        assertEquals(1, map.juzStations.first().memorizedAyahs)
        assertEquals(1, map.pageStations.first().ayahCount)
        assertEquals(GardenStationStatus.COMPLETE, map.pageStations.first().status)
        assertEquals(GardenStationStatus.FUTURE, map.pageStations[1].status)
        assertTrue(map.inventory.isEmpty())
    }

    @Test fun navigationRejectsMissingDuplicateOutOfOrderAndUnavailableSourceRecords() {
        val source = navigationMetadata()
        val invalid = listOf(
            source.replace("<page index=\"604\" sura=\"1\" aya=\"604\"/>", ""),
            source.replace("<juz index=\"30\"", "<juz index=\"29\""),
            source.replace("<page index=\"2\" sura=\"1\" aya=\"2\"/>", "<page index=\"2\" sura=\"1\" aya=\"1\"/>"),
            source.replace("<juz index=\"2\" sura=\"1\" aya=\"21\"/>", "<juz index=\"2\" sura=\"1\" aya=\"701\"/>"),
            source.replace("</quran>", "<pages/></quran>"),
        )
        invalid.forEach { assertThrows(IllegalArgumentException::class.java) {
            GardenSourceSections.fromPublisherMetadata(it.toByteArray(), navigationCatalog())
        } }
    }

    @Test fun navigationRejectsExternalDeclarationsMalformedUtf8AndOversizedTransport() {
        assertThrows(IllegalArgumentException::class.java) {
            GardenSourceSections.fromPublisherMetadata(("<!DOCTYPE quran [<!ENTITY x SYSTEM \"file:///must-not-be-read\">]>" +
                navigationMetadata()).toByteArray(), navigationCatalog())
        }
        assertThrows(IllegalArgumentException::class.java) {
            GardenSourceSections.fromPublisherMetadata(byteArrayOf(0xc3.toByte(), 0x28), navigationCatalog())
        }
        assertThrows(IllegalArgumentException::class.java) {
            GardenSourceSections.fromPublisherMetadata(ByteArray(1_048_577), navigationCatalog())
        }
    }

    private fun map(progress: List<AyahProgress> = emptyList(), rules: List<String> = emptyList(),
        planned: AyahKey? = null) = GardenMap.overview(child, progress, rules, catalog, now, planned)
    private fun progress(ayah: Int) = AyahProgress(child, AyahKey(1, ayah), MemorizationStatus.STABLE,
        now.minusSeconds(100), now.minusSeconds(10), now.minusSeconds(10), 3, 0, 0.0,
        now.plusSeconds(1_000), now.minusSeconds(10))
    private fun syntheticCatalog(): QuranCatalog {
        val surahs = (1..114).map { SurahInfo(it, "Synthetic station $it", "Synthetic station $it", 3) }
        return QuranCatalog(surahs, surahs.flatMap { surah -> (1..3).map {
            QuranVerse(AyahKey(surah.number, it), "Synthetic path ${surah.number}/$it")
        } })
    }

    private fun navigationCatalog(firstSurahCount: Int = 700): QuranCatalog {
        val surahs = (1..114).map { SurahInfo(it, "Synthetic station $it", "Synthetic station $it",
            if (it == 1) firstSurahCount else 1) }
        return QuranCatalog(surahs, surahs.flatMap { surah -> (1..surah.ayahCount).map {
            QuranVerse(AyahKey(surah.number, it), "Synthetic path ${surah.number}/$it")
        } })
    }

    private fun navigationMetadata(): String = buildString {
        // Pure secular reference fixture; counts exercise the source transport format only.
        append("<quran><juzs>")
        for (index in 1..30) append("<juz index=\"$index\" sura=\"1\" aya=\"${1 + (index - 1) * 20}\"/>")
        append("</juzs><pages>")
        for (index in 1..604) append("<page index=\"$index\" sura=\"1\" aya=\"$index\"/>")
        append("</pages></quran>")
    }
}
