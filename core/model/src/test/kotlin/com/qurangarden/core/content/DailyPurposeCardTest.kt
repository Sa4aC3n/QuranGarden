package com.qurangarden.core.content

import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.VerificationStatus
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DailyPurposeCardTest {
    // All text and reviewer declarations are secular fixtures, never app assets.
    private fun fixture(id: String = "fixture-1") = DailyPurposeCard(
        id = id, type = PurposeCardType.REFLECTION, originalArabic = "SECULAR TEST ONLY",
        englishTranslation = null, sourceName = "Secular fixture source", sourceReference = "fixture:test-only",
        sourceUrl = null, childExplanationAr = "SEcular AR fixture", childExplanationEn = "Secular EN fixture",
        ageBandMin = 4, ageBandMax = 99, practicalActionAr = "Fixture action AR", practicalActionEn = "Fixture action EN",
        contentVersion = "fixture-v1",
    )

    private fun reviewed(id: String = "fixture-1") = fixture(id).copy(
        verificationStatus = VerificationStatus.VERIFIED,
        reviewer = HumanContentReview("Secular fixture reviewer", Instant.parse("2026-10-12T00:00:00Z"),
            "fixture/review.json", "0".repeat(64), "1".repeat(64)),
        rights = ContentDistributionRights(VerificationStatus.VERIFIED, "fixture/rights.txt", "2".repeat(64),
            setOf("app_distribution")),
    )

    @Test fun productionQueryExcludesAllUnreviewedStatuses() {
        val cards = VerificationStatus.entries.filter { it != VerificationStatus.VERIFIED }
            .map { fixture("fixture-${it.name}").copy(verificationStatus = it) } + reviewed()
        val query = ReviewedContentLibrary("fixture-v1", cards)
            .query(ReviewedContentUse.WHY, AgeBand.AGES_4_TO_6, AppLanguage.ENGLISH)
        assertEquals(listOf("fixture-1"), query.map { it.id })
    }

    @Test fun verifiedRequiresRightsAndPayloadBoundHumanReview() {
        assertThrows(IllegalArgumentException::class.java) { fixture().copy(verificationStatus = VerificationStatus.VERIFIED) }
        assertThrows(IllegalArgumentException::class.java) { reviewed().copy(rights = null) }
        assertThrows(IllegalArgumentException::class.java) {
            reviewed().copy(rights = reviewed().rights!!.copy(allowedUses = setOf("reference_only")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            reviewed().copy(reviewer = reviewed().reviewer!!.copy(name = "pending"))
        }
    }

    @Test fun incompleteAgeBandAndUnavailableUseDoNotShowCard() {
        val library = ReviewedContentLibrary("fixture-v1", listOf(reviewed().copy(ageBandMin = 5, ageBandMax = 9)))
        assertTrue(library.query(ReviewedContentUse.WHY, AgeBand.AGES_4_TO_6, AppLanguage.ARABIC).isEmpty())
        assertEquals(1, library.query(ReviewedContentUse.WHY, AgeBand.AGES_7_TO_9, AppLanguage.ARABIC).size)
        assertNull(library.daily(LocalDate.of(2026, 10, 12), ReviewedContentUse.CLOSING,
            AgeBand.AGES_7_TO_9, AppLanguage.ENGLISH))
    }

    @Test fun hadithAndQuranHaveMandatorySourceSpecificMetadata() {
        assertThrows(IllegalArgumentException::class.java) { reviewed().copy(type = PurposeCardType.HADITH) }
        assertThrows(IllegalArgumentException::class.java) { reviewed().copy(type = PurposeCardType.QURAN) }
        assertThrows(IllegalArgumentException::class.java) {
            reviewed().copy(uses = setOf(ReviewedContentUse.CHILD_MEANING))
        }
        assertEquals(1, reviewed().copy(type = PurposeCardType.QURAN, ayahReferences = listOf(AyahKey(1, 1))).ayahReferences.size)
    }

    @Test fun targetSupports365UniqueRecordsAndStableRotation() {
        val cards = (1..365).map { reviewed("fixture-%03d".format(it)) }
        val library = ReviewedContentLibrary("fixture-v1", cards)
        assertTrue(library.meets365CardTarget)
        val date = LocalDate.of(2026, 1, 1)
        val selected = (0L..364L).map { library.daily(date.plusDays(it), ReviewedContentUse.WHY,
            AgeBand.AGES_4_TO_6, AppLanguage.ENGLISH)!!.id }
        assertEquals(365, selected.distinct().size)
        assertEquals(library.daily(date, ReviewedContentUse.WHY, AgeBand.AGES_4_TO_6, AppLanguage.ENGLISH),
            ReviewedContentLibrary("fixture-v1", cards.reversed()).daily(date, ReviewedContentUse.WHY,
                AgeBand.AGES_4_TO_6, AppLanguage.ENGLISH))
    }

    @Test fun emptyLibraryRemainsExplicitlyUnavailable() {
        val library = ReviewedContentLibrary("fixture-v1", emptyList())
        assertFalse(library.meets365CardTarget)
        assertNull(library.daily(LocalDate.of(2026, 1, 1), ReviewedContentUse.WHY, AgeBand.AGES_13_AND_UP, AppLanguage.ARABIC))
    }

    @Test fun reviewedLessonsAreIndependentOfWhyRotationAndDoNotFillItsTarget() {
        val lesson = reviewed().copy(uses = setOf(ReviewedContentUse.LESSON))
        val library = ReviewedContentLibrary("fixture-v1", listOf(lesson))
        assertEquals(listOf(lesson), library.query(ReviewedContentUse.LESSON, AgeBand.AGES_7_TO_9, AppLanguage.ENGLISH))
        assertNull(library.daily(LocalDate.of(2026, 10, 13), ReviewedContentUse.WHY,
            AgeBand.AGES_7_TO_9, AppLanguage.ENGLISH))
        assertEquals(0, library.verifiedWhyCardCount)
    }

    @Test fun duplicateIdsInvalidPathsAndMixedVersionsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { ReviewedContentLibrary("fixture-v1", listOf(reviewed(), reviewed())) }
        assertThrows(IllegalArgumentException::class.java) { ReviewedContentLibrary("different", listOf(reviewed())) }
        assertThrows(IllegalArgumentException::class.java) {
            reviewed().copy(reviewer = reviewed().reviewer!!.copy(documentPath = "../outside.json"))
        }
    }

    @Test fun sourceCredentialsAndUnknownReviewersAreRejected() {
        listOf("http://example.invalid/source", "https://fixture:fixture@example.invalid/source", "https://example.invalid/#fixture")
            .forEach { url -> assertThrows(IllegalArgumentException::class.java) { reviewed().copy(sourceUrl = url) } }
        assertThrows(IllegalArgumentException::class.java) {
            reviewed().copy(reviewer = reviewed().reviewer!!.copy(name = "not supplied"))
        }
    }
}
