package com.qurangarden.core.downloads

import com.qurangarden.core.learning.GardenSourceSections
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.QuranVerse
import com.qurangarden.core.quran.SurahInfo
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class AudioPackPlanningTest {
    private val catalog = syntheticCatalog()
    private val estimates = (1..114).associateWith { 1_000L }

    @Test fun juzUsesPublisherBoundariesAndRequestsWholeChaptersOnly() {
        val plans = AudioPackPlanning.availablePacks(catalog, sections(catalog), estimates)
        val juzs = plans.filter { it.kind == AudioPackKind.JUZ }
        assertEquals((1..30).toList(), juzs.map { it.juz })
        assertEquals(listOf(1), juzs.first().surahs)
        assertEquals(listOf(1), juzs[1].surahs)
        assertTrue(juzs.first().includesAyahsOutsideJuz)
        assertTrue(juzs.last().includesAyahsOutsideJuz)
        assertEquals((1..114).toList(), plans.last().surahs)
        assertEquals(114_000L, plans.last().estimateBytes)
    }

    @Test fun absentNavigationDoesNotGuessJuzAndMissingAudioDisablesAffectedPacks() {
        val withoutNavigation = AudioPackPlanning.availablePacks(catalog, null, estimates)
        assertEquals(listOf(AudioPackKind.FULL_RECITER), withoutNavigation.map { it.kind })
        val unavailableFirstChapter = AudioPackPlanning.availablePacks(catalog, sections(catalog), estimates - 1)
        assertTrue(unavailableFirstChapter.isEmpty())
        val missingLast = AudioPackPlanning.availablePacks(catalog, sections(catalog), estimates - 114)
        assertEquals(29, missingLast.size)
        assertTrue(missingLast.all { it.kind == AudioPackKind.JUZ })
    }

    @Test fun navigationBoundToAnotherCatalogCannotAuthorizePackSelection() {
        assertThrows(IllegalArgumentException::class.java) {
            AudioPackPlanning.availablePacks(syntheticCatalog(701), sections(catalog), estimates)
        }
    }

    @Test fun spaceBudgetCountsPausedQueueAndPartialBytesWithoutChargingCompletedChapterTwice() {
        val paused = recording(1).copy(status = AudioDownloadStatus.PAUSED, downloadedBytes = 40, totalBytes = 100)
        val complete = recording(2).copy(status = AudioDownloadStatus.COMPLETE,
            downloadedBytes = 100, totalBytes = 100, sha256 = "c".repeat(64), verifiedFileModifiedMillis = 10)
        val required = AudioPackPlanning.requiredFreeBytes(listOf(paused, complete), mapOf(1 to 1_000L, 2 to 1_000L, 3 to 200L))
        assertEquals(260 + AudioDownloadRules.STORAGE_MARGIN_BYTES, required)
        assertEquals(0L, AudioPackPlanning.requiredFreeBytes(listOf(complete), mapOf(2 to 1_000L)))
    }

    @Test fun overflowAndInvalidEstimatesFailBeforeAnyApproval() {
        assertThrows(ArithmeticException::class.java) {
            AudioPackPlanning.requiredFreeBytes(emptyList(), mapOf(1 to Long.MAX_VALUE, 2 to 1L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AudioPackPlanning.requiredFreeBytes(emptyList(), mapOf(1 to 0L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AudioPackPlanning.availablePacks(catalog, null, mapOf(115 to 1L))
        }
    }

    @Test fun completedOtherReaderCannotReplaceNewSourceStorageApproval() {
        val otherComplete = recording(1).copy(status = AudioDownloadStatus.COMPLETE,
            downloadedBytes = 100, totalBytes = 100, sha256 = "c".repeat(64), verifiedFileModifiedMillis = 10)
        assertEquals(500 + AudioDownloadRules.STORAGE_MARGIN_BYTES,
            AudioPackPlanning.requiredFreeBytes(listOf(otherComplete), mapOf(1 to 500L), "d".repeat(64)))
    }

    @Test fun eachReadersUnfinishedPhysicalReservationCountsEvenForSameChapter() {
        val first = recording(1).copy(status = AudioDownloadStatus.PAUSED,
            downloadedBytes = 40, totalBytes = 100)
        val second = recording(1).copy(sourceIdentity = "d".repeat(64), reciterId = 54, readId = 54,
            status = AudioDownloadStatus.FAILED, downloadedBytes = 10, totalBytes = 200)
        assertEquals(350 + AudioDownloadRules.STORAGE_MARGIN_BYTES,
            AudioPackPlanning.requiredFreeBytes(listOf(first, second), mapOf(1 to 900L, 2 to 100L), second.sourceIdentity))
    }

    @Test fun completedRequestedSourceDoesNotRemoveOtherReadersReservation() {
        val complete = recording(1).copy(status = AudioDownloadStatus.COMPLETE,
            downloadedBytes = 100, totalBytes = 100, sha256 = "c".repeat(64), verifiedFileModifiedMillis = 10)
        val other = recording(1).copy(sourceIdentity = "d".repeat(64), reciterId = 54, readId = 54,
            downloadedBytes = 20, totalBytes = 120)
        assertEquals(100 + AudioDownloadRules.STORAGE_MARGIN_BYTES,
            AudioPackPlanning.requiredFreeBytes(listOf(complete, other), mapOf(1 to 900L), complete.sourceIdentity))
    }

    @Test fun legacyCallCannotGuessSourceWhenQueueContainsMultipleReaders() {
        val first = recording(1)
        val second = recording(1).copy(sourceIdentity = "d".repeat(64), reciterId = 54, readId = 54)
        assertThrows(IllegalArgumentException::class.java) {
            AudioPackPlanning.requiredFreeBytes(listOf(first, second), mapOf(1 to 100L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AudioPackPlanning.requiredFreeBytes(listOf(first, recording(1)), mapOf(1 to 100L), first.sourceIdentity)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AudioPackPlanning.requiredFreeBytes(emptyList(), mapOf(1 to 100L), "invalid-identity")
        }
    }

    private fun recording(surah: Int) = AudioDownloadRecord(UUID.randomUUID().toString(), surah,
        "a".repeat(64), 123, 123, "b".repeat(64),
        "https://cdn.mp3quran.net/synthetic/${surah.toString().padStart(3, '0')}.mp3", 1_000, 1_000)

    private fun syntheticCatalog(firstChapterCount: Int = 700): QuranCatalog {
        val chapters = (1..114).map { SurahInfo(it, "Synthetic chapter $it", "Synthetic chapter $it",
            if (it == 1) firstChapterCount else 1) }
        return QuranCatalog(chapters, chapters.flatMap { surah -> (1..surah.ayahCount).map { ayah ->
            QuranVerse(AyahKey(surah.number, ayah), "Synthetic nonreligious reference ${surah.number}/$ayah")
        } })
    }

    private fun sections(catalog: QuranCatalog) = GardenSourceSections.fromPublisherMetadata(buildString {
        append("<quran><juzs>")
        for (index in 1..30) append("<juz index=\"$index\" sura=\"1\" aya=\"${1 + (index - 1) * 20}\"/>")
        append("</juzs><pages>")
        for (index in 1..604) append("<page index=\"$index\" sura=\"1\" aya=\"$index\"/>")
        append("</pages></quran>")
    }.toByteArray(), catalog)
}
