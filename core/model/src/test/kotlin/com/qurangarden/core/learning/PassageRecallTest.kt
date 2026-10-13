package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.QuranVerse
import com.qurangarden.core.quran.SurahInfo
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class PassageRecallTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val now = Instant.parse("2026-10-12T09:00:00Z")
    private val target = PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 3, 3)

    @Test fun fourDirectionsHaveDistinctIdentitiesAndPreserveReferenceOrder() {
        val previous = PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT, 1, 2, 3, 3)
        val next = PassageRecallTarget(PassageRecallKind.CURRENT_TO_NEXT, 1, 2, 3, 2)
        val fromStart = PassageRecallTarget(PassageRecallKind.RANGE_START_TO_CURRENT, 1, 1, 3, 3)
        assertNotEquals(previous, next)
        assertNotEquals(target, fromStart)
        assertEquals(listOf(AyahKey(1, 1), AyahKey(1, 2), AyahKey(1, 3)), target.ayahs)
    }

    @Test fun singletonReversedAndMismatchedDirectionalRangesAreRejected() {
        listOf(
            { PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 1, 1) },
            { PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 3, 2, 2) },
            { PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 3, 2) },
            { PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT, 1, 1, 3, 3) },
            { PassageRecallTarget(PassageRecallKind.CURRENT_TO_NEXT, 1, 1, 3, 1) },
            { PassageRecallTarget(PassageRecallKind.RANGE_START_TO_CURRENT, 1, 1, 3, 2) },
            { PassageRecallTarget(PassageRecallKind.CONTINUOUS, 0, 1, 2, 2) },
            { PassageRecallTarget(PassageRecallKind.CONTINUOUS, 115, 1, 2, 2) },
            { PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 0, 2, 2) },
            { PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 2, 3) },
        ).forEach { factory -> assertThrows(IllegalArgumentException::class.java) { factory() } }
    }

    @Test fun untrustedRangesCannotCauseUnboundedAllocationOrOverflow() {
        assertThrows(IllegalArgumentException::class.java) {
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, Int.MAX_VALUE, Int.MAX_VALUE)
        }
        val nearLimit = PassageRecallTarget(PassageRecallKind.CURRENT_TO_NEXT, 1,
            Int.MAX_VALUE - 1, Int.MAX_VALUE, Int.MAX_VALUE - 1)
        assertEquals(2, nearLimit.ayahs.size)
        assertThrows(IllegalArgumentException::class.java) { nearLimit.validateAgainst(catalog()) }
    }

    @Test fun catalogValidationRejectsMissingCanonicalAyahsBeforePractice() {
        val catalog = catalog()
        assertSame(target, target.validateAgainst(catalog))
        assertThrows(IllegalArgumentException::class.java) {
            target.copy(endAyah = 5, anchorAyah = 5).validateAgainst(catalog)
        }
    }

    @Test fun verifiedSuccessRequiresEveryUnassistedHiddenContinuousParentCondition() {
        val verified = evidence()
        assertTrue(verified.verifiedSuccess)
        listOf(verified.copy(hiddenText = false), verified.copy(continuous = false),
            verified.copy(assisted = true), verified.copy(succeeded = false),
            verified.copy(parentConfirmed = false)).forEach { assertFalse(it.verifiedSuccess) }
        assertSame(verified, verified.validateAgainst(catalog()))
    }

    @Test fun eventIdentityIsBoundedAndCannotContainControlCharacters() {
        listOf("", "  ", "x".repeat(129), "event\nnew", "event\u0000", "event\u0085")
            .forEach { invalid -> assertThrows(IllegalArgumentException::class.java) { evidence(invalid) } }
        assertEquals(128, evidence("x".repeat(128)).eventId.length)
    }

    @Test fun eventTimesRemainNonnegativeAndTransportRepresentable() {
        assertEquals(Instant.EPOCH, evidence().copy(occurredAt = Instant.EPOCH).occurredAt)
        assertEquals(Long.MAX_VALUE,
            evidence().copy(occurredAt = Instant.ofEpochMilli(Long.MAX_VALUE)).occurredAt.toEpochMilli())
        assertThrows(IllegalArgumentException::class.java) { evidence().copy(occurredAt = Instant.EPOCH.minusNanos(1)) }
        assertThrows(IllegalArgumentException::class.java) { evidence().copy(occurredAt = Instant.MAX) }
        assertThrows(IllegalArgumentException::class.java) { evidence().copy(occurredAt = now.plusNanos(1)) }
    }

    private fun evidence(eventId: String = "passage-event") = PassageRecallEvidence(eventId,
        child, target, hiddenText = true, continuous = true, assisted = false,
        succeeded = true, parentConfirmed = true, occurredAt = now)

    private fun catalog(): QuranCatalog {
        // Secular test labels only; this fixture is not scripture or an imported content asset.
        val surahs = (1..114).map { SurahInfo(it, "Synthetic station $it", "Synthetic station $it", 4) }
        val verses = surahs.flatMap { surah -> (1..surah.ayahCount).map {
            QuranVerse(AyahKey(surah.number, it), "Synthetic path ${surah.number}/$it")
        } }
        return QuranCatalog(surahs, verses)
    }
}
