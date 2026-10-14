package com.qurangarden.core.content

import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.VerificationStatus
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class SourceReadingLibraryTest {
    // Secular fixture strings only; these are not religious text or app assets.
    private fun evidence() = SourceReadingEvidence(
        arabicMeaning = "  ORIGINAL AR FIXTURE\n",
        englishMeaning = "  ORIGINAL EN FIXTURE\n",
        arabicFootnotes = null,
        englishFootnotes = "",
        arabicSourceName = "Original AR fixture publisher",
        englishSourceName = "Original EN fixture publisher",
        arabicSourceVersion = "fixture-ar-1",
        englishSourceVersion = "fixture-en-2",
        arabicSourceUrl = "https://example.invalid/ar",
        englishSourceUrl = "https://example.invalid/en",
        ownerApprovalSha256 = "a".repeat(64),
    )

    private fun sourceReading(index: Int = 1): DailyPurposeCard {
        val key = when {
            index <= 7 -> AyahKey(1, index)
            index <= 293 -> AyahKey(2, index - 7)
            else -> AyahKey(3, index - 293)
        }
        return DailyPurposeCard(
            id = "source-fixture-%03d".format(index), type = PurposeCardType.QURAN,
            originalArabic = "SECULAR SOURCE FIXTURE $index", englishTranslation = null,
            sourceName = "Fixture source", sourceReference = "${key.surah}:${key.ayah}",
            sourceUrl = "https://example.invalid/source", childExplanationAr = "", childExplanationEn = "",
            ageBandMin = 4, ageBandMax = 99, practicalActionAr = "", practicalActionEn = "",
            verificationStatus = VerificationStatus.VERIFIED,
            rights = ContentDistributionRights(VerificationStatus.VERIFIED, "fixture/rights.txt", "b".repeat(64),
                setOf("app_distribution")),
            contentVersion = "source-fixture-v1", uses = setOf(ReviewedContentUse.WHY, ReviewedContentUse.CLOSING),
            ayahReferences = listOf(key), sourceReading = evidence(),
        )
    }

    @Test fun sourceEvidencePreservesExactTextAndNullEmptyFootnotes() {
        val card = sourceReading()
        assertEquals("  ORIGINAL AR FIXTURE\n", card.explanation(AppLanguage.ARABIC))
        assertEquals("  ORIGINAL EN FIXTURE\n", card.explanation(AppLanguage.ENGLISH))
        assertNull(card.sourceReading!!.footnotes(AppLanguage.ARABIC))
        assertEquals("", card.sourceReading!!.footnotes(AppLanguage.ENGLISH))
        assertEquals("", card.practicalAction(AppLanguage.ARABIC))
        assertEquals("", card.practicalAction(AppLanguage.ENGLISH))
        assertNull(card.reviewer)
    }

    @Test fun sourceReadingsHaveAvailabilityForAllBandsWithoutChildAdaptationClaims() {
        val card = sourceReading()
        val library = ReviewedContentLibrary(card.contentVersion, listOf(card))
        AgeBand.entries.forEach { age ->
            AppLanguage.entries.forEach { language ->
                assertEquals(listOf(card), library.query(ReviewedContentUse.WHY, age, language))
                assertEquals(listOf(card), library.query(ReviewedContentUse.CLOSING, age, language))
                assertTrue(library.query(ReviewedContentUse.CHILD_MEANING, age, language).isEmpty())
                assertTrue(library.query(ReviewedContentUse.VOCABULARY, age, language).isEmpty())
                assertTrue(library.query(ReviewedContentUse.LESSON, age, language).isEmpty())
            }
        }
        assertTrue(card.childExplanationAr.isEmpty() && card.childExplanationEn.isEmpty())
    }

    @Test fun sourceReadingCannotBeMadeAChildAdaptationOrGivenInventedHumanReview() {
        val card = sourceReading()
        assertThrows(IllegalArgumentException::class.java) { card.copy(childExplanationAr = "Added fixture explanation") }
        assertThrows(IllegalArgumentException::class.java) { card.copy(childExplanationEn = "Added fixture explanation") }
        assertThrows(IllegalArgumentException::class.java) { card.copy(practicalActionAr = "Added fixture action") }
        assertThrows(IllegalArgumentException::class.java) { card.copy(practicalActionEn = "Added fixture action") }
        assertThrows(IllegalArgumentException::class.java) { card.copy(englishTranslation = "Added fixture translation") }
        assertThrows(IllegalArgumentException::class.java) {
            card.copy(reviewer = HumanContentReview("Fixture human", Instant.EPOCH, "fixture/review.json",
                "c".repeat(64), "d".repeat(64)))
        }
    }

    @Test fun sourceReadingRequiresExactAdmissionShapeAndDistributionRights() {
        val card = sourceReading()
        assertThrows(IllegalArgumentException::class.java) { card.copy(type = PurposeCardType.REFLECTION) }
        assertThrows(IllegalArgumentException::class.java) { card.copy(verificationStatus = VerificationStatus.DRAFT) }
        assertThrows(IllegalArgumentException::class.java) { card.copy(ayahReferences = emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { card.copy(ayahReferences = listOf(AyahKey(1, 1), AyahKey(1, 2))) }
        assertThrows(IllegalArgumentException::class.java) { card.copy(ageBandMin = 7) }
        assertThrows(IllegalArgumentException::class.java) { card.copy(ageBandMax = 12) }
        assertThrows(IllegalArgumentException::class.java) { card.copy(uses = setOf(ReviewedContentUse.WHY)) }
        assertThrows(IllegalArgumentException::class.java) { card.copy(uses = card.uses + ReviewedContentUse.LESSON) }
        assertThrows(IllegalArgumentException::class.java) { card.copy(rights = null) }
        assertThrows(IllegalArgumentException::class.java) {
            card.copy(rights = card.rights!!.copy(allowedUses = setOf("reference_only")))
        }
    }

    @Test fun removingSourceEvidenceDoesNotBypassExistingNamedReviewRequirement() {
        assertThrows(IllegalArgumentException::class.java) { sourceReading().copy(sourceReading = null) }
    }

    @Test fun sourceEvidenceRejectsUnboundedOrUnattributablePayloads() {
        val source = evidence()
        assertThrows(IllegalArgumentException::class.java) { source.copy(arabicMeaning = " ") }
        assertThrows(IllegalArgumentException::class.java) { source.copy(englishMeaning = "x".repeat(4097)) }
        assertThrows(IllegalArgumentException::class.java) { source.copy(arabicFootnotes = "x".repeat(16385)) }
        assertThrows(IllegalArgumentException::class.java) { source.copy(englishFootnotes = "x".repeat(16385)) }
        assertThrows(IllegalArgumentException::class.java) { source.copy(arabicSourceName = "") }
        assertThrows(IllegalArgumentException::class.java) { source.copy(englishSourceVersion = "") }
        assertThrows(IllegalArgumentException::class.java) { source.copy(ownerApprovalSha256 = "not-a-digest") }
        listOf("http://example.invalid/source", "https://fixture:fixture@example.invalid/source", "https://example.invalid/#fixture")
            .forEach { url ->
                assertThrows(IllegalArgumentException::class.java) { source.copy(arabicSourceUrl = url) }
                assertThrows(IllegalArgumentException::class.java) { source.copy(englishSourceUrl = url) }
            }
        assertEquals("x".repeat(16384), source.copy(arabicFootnotes = "x".repeat(16384)).arabicFootnotes)
    }

    @Test fun annualSourceRotationIsStableAcrossLanguageBandOrderingAndYearBoundary() {
        val cards = (1..365).map(::sourceReading)
        val library = ReviewedContentLibrary("source-fixture-v1", cards)
        val reversed = ReviewedContentLibrary("source-fixture-v1", cards.reversed())
        val start = LocalDate.of(2027, 12, 31)
        val selected = (0L..364L).map { offset ->
            val date = start.plusDays(offset)
            val expected = library.daily(date, ReviewedContentUse.WHY, AgeBand.AGES_4_TO_6, AppLanguage.ARABIC)!!
            assertEquals(expected, reversed.daily(date, ReviewedContentUse.WHY, AgeBand.AGES_13_AND_UP, AppLanguage.ENGLISH))
            assertEquals(expected, library.daily(date, ReviewedContentUse.CLOSING, AgeBand.AGES_7_TO_9, AppLanguage.ENGLISH))
            expected.id
        }
        assertEquals(365, selected.distinct().size)
        assertEquals(selected.first(), library.daily(start.plusDays(365), ReviewedContentUse.WHY,
            AgeBand.AGES_10_TO_12, AppLanguage.ARABIC)!!.id)
        AgeBand.entries.forEach { age -> AppLanguage.entries.forEach { language ->
            assertEquals(365, library.query(ReviewedContentUse.WHY, age, language).size)
        } }
    }

    @Test fun annualAvailabilityDoesNotClaim365HumanReviewedChildAdaptations() {
        val library = ReviewedContentLibrary("source-fixture-v1", (1..365).map(::sourceReading))
        assertEquals(365, library.sourceReadingCardCount)
        assertEquals(365, library.verifiedWhyCardCount)
        assertTrue(library.meets365CardTarget)
        assertEquals(0, library.humanReviewedWhyCardCount)
        assertFalse(library.meets365HumanReviewedCardTarget)
    }
}
