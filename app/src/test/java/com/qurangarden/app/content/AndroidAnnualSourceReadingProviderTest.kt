package com.qurangarden.app.content

import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.app.quran.meanings.AndroidMeaningProvider
import com.qurangarden.app.quran.meanings.MeaningCatalog
import com.qurangarden.app.quran.meanings.MeaningLanguage
import com.qurangarden.app.quran.meanings.MeaningLoadResult
import com.qurangarden.app.quran.meanings.MeaningUnavailableReason
import com.qurangarden.core.content.ReviewedContentUse
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidAnnualSourceReadingProviderTest {
    private class Fixture {
        private val assets = RuntimeEnvironment.getApplication().assets
        val quran = runBlocking { (AndroidQuranProvider(assets).load() as QuranLoadResult.Available).catalog }
        private val meanings = AndroidMeaningProvider(assets)
        val arabic = runBlocking { meanings.load(quran, MeaningLanguage.AR) as MeaningLoadResult.Available }
        val english = runBlocking { meanings.load(quran, MeaningLanguage.EN) as MeaningLoadResult.Available }
        fun provider() = AndroidAnnualSourceReadingProvider()
    }

    @Test fun admittedYearPreservesEveryOriginalMeaningAndFootnoteWithoutInventingEditorialReview() = runBlocking {
        val fixture = Fixture()
        val library = (fixture.provider().load(fixture.quran, fixture.arabic, fixture.english) as
            ReviewedContentLoadResult.Available).library
        assertEquals(365, library.cards.size)
        assertEquals(AnnualSourceReadingRegistration.references, library.cards.map { it.ayahReferences.single() })
        assertEquals(365, library.cards.map { it.id }.distinct().size)
        library.cards.forEach { card ->
            val key = card.ayahReferences.single()
            val source = checkNotNull(card.sourceReading)
            assertEquals(fixture.quran.verse(key)!!.arabic, card.originalArabic)
            assertEquals(fixture.arabic.catalog.meaning(key)!!.text, source.arabicMeaning)
            assertEquals(fixture.english.catalog.meaning(key)!!.text, source.englishMeaning)
            assertEquals(fixture.arabic.catalog.meaning(key)!!.footnotes, source.arabicFootnotes)
            assertEquals(fixture.english.catalog.meaning(key)!!.footnotes, source.englishFootnotes)
            assertNull(card.reviewer)
            assertNull(card.englishTranslation)
            assertEquals("", card.childExplanationAr)
            assertEquals("", card.childExplanationEn)
            assertEquals("", card.practicalActionAr)
            assertEquals("", card.practicalActionEn)
            assertEquals(AnnualSourceReadingRegistration.OWNER_APPROVAL_SHA256, source.ownerApprovalSha256)
        }
        // The existing named-review admission remains separate from owner-approved source readings.
        assertNull(ReviewedContentRegistration.current)
    }

    @Test fun everyWholeAgeBandAndLanguageReceives365ReadingsButNoInventedVocabularyOrLessons() = runBlocking {
        val fixture = Fixture()
        val library = (fixture.provider().load(fixture.quran, fixture.arabic, fixture.english) as
            ReviewedContentLoadResult.Available).library
        AgeBand.entries.forEach { band ->
            AppLanguage.entries.forEach { language ->
                assertEquals(365, library.query(ReviewedContentUse.WHY, band, language).size)
                assertEquals(365, library.query(ReviewedContentUse.CLOSING, band, language).size)
                for (use in listOf(ReviewedContentUse.CHILD_MEANING, ReviewedContentUse.VOCABULARY,
                    ReviewedContentUse.LESSON)) assertTrue(library.query(use, band, language).isEmpty())
            }
        }
        val start = LocalDate.of(2026, 10, 14)
        val year = (0L..364L).map { offset ->
            checkNotNull(library.daily(start.plusDays(offset), ReviewedContentUse.WHY,
                AgeBand.AGES_4_TO_6, AppLanguage.ARABIC)).id
        }
        assertEquals(365, year.distinct().size)
        assertEquals(year.first(), library.daily(start.plusDays(365), ReviewedContentUse.WHY,
            AgeBand.AGES_4_TO_6, AppLanguage.ARABIC)?.id)
        assertEquals(year.first(), library.daily(start, ReviewedContentUse.CLOSING,
            AgeBand.AGES_13_AND_UP, AppLanguage.ENGLISH)?.id)
    }

    @Test fun changedCompiledIndexCannotAdmitEvenOneReading() = runBlocking {
        val fixture = Fixture()
        val provider = AndroidAnnualSourceReadingProvider(AnnualSourceReadingRegistration.INDEX_JSON + " ")
        assertEquals(unavailable(), provider.load(fixture.quran, fixture.arabic, fixture.english))
    }

    @Test fun duplicateReorderedOrMissingReferencesCannotPassThePinnedIndex() = runBlocking {
        val fixture = Fixture()
        val references = AnnualSourceReadingRegistration.references
        val invalid = listOf(references.drop(1), references.reversed(),
            references.dropLast(1) + references.first())
        invalid.forEach { changed ->
            assertEquals(unavailable(), AndroidAnnualSourceReadingProvider(references = changed)
                .load(fixture.quran, fixture.arabic, fixture.english))
        }
    }

    @Test fun alteredOriginalMeaningOrFootnoteIsRejectedAgainstPinnedIndex() = runBlocking {
        val fixture = Fixture()
        val target = AnnualSourceReadingRegistration.references.first()
        val arRows = fixture.quran.surahs.flatMap { surah -> fixture.quran.verses(surah.number).map { verse ->
            val record = checkNotNull(fixture.arabic.catalog.meaning(verse.key))
            if (verse.key == target) record.copy(text = record.text + " ") else record
        } }
        val changedArabic = fixture.arabic.copy(catalog = MeaningCatalog(MeaningLanguage.AR, arRows))
        assertEquals(unavailable(), fixture.provider().load(fixture.quran, changedArabic, fixture.english))
        val enRows = fixture.quran.surahs.flatMap { surah -> fixture.quran.verses(surah.number).map { verse ->
            val record = checkNotNull(fixture.english.catalog.meaning(verse.key))
            if (verse.key == target) record.copy(footnotes = (record.footnotes ?: "") + "\n") else record
        } }
        val changedEnglish = fixture.english.copy(catalog = MeaningCatalog(MeaningLanguage.EN, enRows))
        assertEquals(unavailable(), fixture.provider().load(fixture.quran, fixture.arabic, changedEnglish))
    }

    @Test fun missingLanguageOrAlteredSourceMetadataStaysUnavailable() = runBlocking {
        val fixture = Fixture()
        assertEquals(unavailable(), fixture.provider().load(fixture.quran, null, fixture.english))
        assertEquals(unavailable(), fixture.provider().load(fixture.quran, fixture.arabic,
            MeaningLoadResult.Unavailable(MeaningUnavailableReason.MISSING_ASSET)))
        val changed = fixture.arabic.copy(provenance = fixture.arabic.provenance.copy(contentVersion = "9.9.9"))
        assertEquals(unavailable(), fixture.provider().load(fixture.quran, changed, fixture.english))
    }

    private fun unavailable() = ReviewedContentLoadResult.Unavailable(
        ReviewedContentUnavailableReason.INVALID_OR_CHANGED_SOURCE)
}
