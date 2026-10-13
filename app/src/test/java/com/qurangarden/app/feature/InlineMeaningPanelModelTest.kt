package com.qurangarden.app.feature

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.ChildRecord
import com.qurangarden.app.data.SessionRecord
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.app.quran.meanings.AndroidMeaningProvider
import com.qurangarden.app.quran.meanings.MeaningLanguage
import com.qurangarden.app.quran.meanings.MeaningLoadResult
import com.qurangarden.app.quran.meanings.MeaningUnavailableReason
import com.qurangarden.core.audio.GuidedPlaybackState
import com.qurangarden.core.audio.RepetitionMode
import com.qurangarden.core.audio.RepetitionSettings
import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.learning.QgmmStep
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Real checked original sources; these tests do not claim child-specific religious approval. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InlineMeaningPanelModelTest {
    private val child = ChildRecord("a12b34cd-1234-4567-890a-bcdef0123456", "Amal", AgeBand.AGES_7_TO_9, 12)
    private val scope = InlineMeaningScope(ChildId.parse(child.id), 7, AyahKey(114, 1))
    private lateinit var quran: QuranCatalog
    private lateinit var arabic: MeaningLoadResult.Available
    private lateinit var english: MeaningLoadResult.Available

    @Before fun loadCheckedSources() = runBlocking {
        val assets = ApplicationProvider.getApplicationContext<Context>().assets
        quran = (AndroidQuranProvider(assets).load() as QuranLoadResult.Available).catalog
        val provider = AndroidMeaningProvider(assets)
        arabic = provider.load(quran, MeaningLanguage.AR) as MeaningLoadResult.Available
        english = provider.load(quran, MeaningLanguage.EN) as MeaningLoadResult.Available
    }

    @Test fun bothLanguagesPreserveOriginalCharactersFootnotesAndAttribution() {
        val model = prepare()
        assertEquals(InlineMeaningAvailability.AVAILABLE, model.arabicOriginal.availability)
        assertEquals(InlineMeaningAvailability.AVAILABLE, model.englishTranslation.availability)
        assertSame(arabic.catalog.meaning(scope.ayah), model.arabicOriginal.original)
        assertSame(english.catalog.meaning(scope.ayah), model.englishTranslation.original)
        assertSame(arabic.provenance, model.arabicOriginal.provenance)
        assertSame(english.provenance, model.englishTranslation.provenance)
        assertFalse(checkNotNull(model.arabicOriginal.provenance).childAdaptationReviewed)
        assertFalse(checkNotNull(model.englishTranslation.provenance).childAdaptationReviewed)
    }

    @Test fun unavailableLanguageNeverUsesAnotherLanguageAsItsFallback() {
        val missing = MeaningLoadResult.Unavailable(MeaningUnavailableReason.MISSING_ASSET)
        val noArabic = InlineMeaningPanelModel.prepare(scope, quran, missing, english)
        assertEquals(InlineMeaningAvailability.UNAVAILABLE, noArabic.arabicOriginal.availability)
        assertNull(noArabic.arabicOriginal.original)
        assertNull(noArabic.arabicOriginal.provenance)
        assertEquals(InlineMeaningAvailability.AVAILABLE, noArabic.englishTranslation.availability)
        val noEnglish = InlineMeaningPanelModel.prepare(scope, quran, arabic, missing)
        assertEquals(InlineMeaningAvailability.AVAILABLE, noEnglish.arabicOriginal.availability)
        assertEquals(InlineMeaningAvailability.UNAVAILABLE, noEnglish.englishTranslation.availability)
        assertNull(noEnglish.englishTranslation.original)
    }

    @Test fun crossedLanguageCatalogsCannotMislabelOrDisplayOriginals() {
        val crossed = InlineMeaningPanelModel.prepare(scope, quran, english, arabic)
        assertEquals(InlineMeaningAvailability.UNAVAILABLE, crossed.arabicOriginal.availability)
        assertEquals(InlineMeaningAvailability.UNAVAILABLE, crossed.englishTranslation.availability)
        assertNull(crossed.arabicOriginal.original)
        assertNull(crossed.englishTranslation.original)
    }

    @Test fun changedRightsVersionPublisherSourceOrFalseChildAdaptationClaimFailsClosed() {
        for (changed in listOf(arabic.provenance.copy(rightsUrl = "https://example.invalid/rights"),
            arabic.provenance.copy(publisher = "Unrecognized publisher"),
            arabic.provenance.copy(sourceKey = MeaningLanguage.EN.sourceKey),
            arabic.provenance.copy(sourceUrl = "https://example.invalid/source"),
            arabic.provenance.copy(contentVersion = "unknown"),
            arabic.provenance.copy(editorialEvidenceUrl = "https://example.invalid/review"),
            arabic.provenance.copy(childAdaptationReviewed = true))) {
            val model = InlineMeaningPanelModel.prepare(scope, quran, arabic.copy(provenance = changed), english)
            assertEquals(InlineMeaningAvailability.UNAVAILABLE, model.arabicOriginal.availability)
            assertNull(model.arabicOriginal.original)
            assertNull(model.arabicOriginal.provenance)
            assertEquals(InlineMeaningAvailability.AVAILABLE, model.englishTranslation.availability)
        }
    }

    @Test fun uninitializedCacheRemainsLoadingWithoutFabricatedContentAndNoncanonicalKeysAreRejected() {
        val loading = InlineMeaningPanelModel.prepare(scope, quran, null, null)
        assertEquals(InlineMeaningAvailability.LOADING, loading.arabicOriginal.availability)
        assertEquals(InlineMeaningAvailability.LOADING, loading.englishTranslation.availability)
        assertNull(loading.arabicOriginal.original)
        assertNull(loading.englishTranslation.original)
        assertThrows(IllegalArgumentException::class.java) {
            InlineMeaningPanelModel.prepare(scope.copy(ayah = AyahKey(114, 7)), quran, arabic, english)
        }
    }

    @Test fun scopeCannotBorrowAnotherChildKeyOrEpoch() {
        val model = prepare()
        assertTrue(model.belongsTo(scope))
        assertFalse(model.belongsTo(scope.copy(securityEpoch = 8)))
        assertFalse(model.belongsTo(scope.copy(ayah = AyahKey(114, 2))))
        assertFalse(model.belongsTo(scope.copy(childId = ChildId.parse("b12b34cd-1234-4567-890a-bcdef0123456"))))
        assertFalse(scope.belongsTo(null, 7, scope.ayah))
        assertFalse(scope.belongsTo(child.id, 8, scope.ayah))
        assertFalse(scope.belongsTo(child.id, 7, AyahKey(114, 2)))
    }

    @Test fun allHiddenRecallAndVerificationStagesBlockInlineAnswersWhileSourceStagesAllowThem() {
        for (step in listOf(QgmmStep.RECALL, QgmmStep.CONNECT, QgmmStep.VERIFY, QgmmStep.COMPLETE)) {
            assertFalse(InlineMeaningAccess.canShow(state(step), scope, true))
        }
        for (step in listOf(QgmmStep.WHY, QgmmStep.LISTEN, QgmmStep.SEE, QgmmStep.UNDERSTAND,
            QgmmStep.REPEAT, QgmmStep.PRACTICE)) {
            assertTrue(InlineMeaningAccess.canShow(state(step), scope, true))
        }
        assertFalse(InlineMeaningAccess.canShow(state(QgmmStep.SEE), scope.copy(ayah = AyahKey(114, 2)), true))
    }

    @Test fun backgroundChildSwitchGateSettingsDeletionAndNewEpochRevokeVisibleSources() {
        val state = state()
        assertTrue(InlineMeaningAccess.canShow(state, scope, true))
        assertFalse(InlineMeaningAccess.canShow(state, scope, false))
        val other = child.copy(id = "b12b34cd-1234-4567-890a-bcdef0123456", name = "Noor")
        for (blocked in listOf(state.copy(selectedChildId = other.id, profiles = listOf(child, other)),
            state.copy(securityEpoch = 8), state.copy(parentOpen = true), state.copy(gateAction = GateAction.OPEN_PARENT),
            state.copy(settingsOpen = true), state.copy(profiles = emptyList()), state.copy(catalog = null),
            state.copy(sourceUnavailable = true), state.copy(pinReady = false), state.copy(loading = true),
            state.copy(fatalStorageError = true), state.copy(selectedSurah = 1), state.copy(tab = ChildTab.GARDEN))) {
            assertFalse(InlineMeaningAccess.canShow(blocked, scope, true))
        }
    }

    @Test fun passageAndExerciseActivitiesCannotRevealAnInlineAnswerThroughAStaleVerseCard() {
        val state = state()
        val passage = PassageRecallDraft(UUID.randomUUID().toString(), child.id, 7,
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 114, 1, 2, 2))
        val practice = LearningPracticeRequest(UUID.randomUUID(), scope.childId, 7, scope.ayah,
            child.ageBand, Instant.ofEpochMilli(1_792_000_000_000))
        assertFalse(InlineMeaningAccess.canShow(state.copy(passageRecall = passage), scope, true))
        assertFalse(InlineMeaningAccess.canShow(state.copy(practice = practice), scope, true))
    }

    @Test fun guidedHiddenAudioCompanionAndMeaningModalRevokeUnderlyingVerseCallbacks() {
        val state = state()
        val guided = GuidedAudioPanelModel(GuidedPlaybackState(RepetitionSettings(listOf(scope.ayah),
            mode = RepetitionMode.CONSOLIDATION)), surahAyahCount = 6)
        val companion = CompanionPanelModel(CompanionMode.DAY_COMPANION, listOf(scope.ayah), 0)
        val review = JourneyMeaningsPanelModel(UUID.randomUUID().toString(), child.id, 7, emptyList())
        for (content in listOf(state.content.copy(guidedAudio = guided),
            state.content.copy(companion = companion), state.content.copy(journeyMeanings = review))) {
            assertFalse(InlineMeaningAccess.canShow(state.copy(content = content), scope, true))
        }
        assertFalse(InlineMeaningAccess.canShow(state.copy(sourceMeaningOverlay = scope), scope, true))
    }

    private fun prepare() = InlineMeaningPanelModel.prepare(scope, quran, arabic, english)

    private fun state(step: QgmmStep? = null): AppState {
        val session = step?.let { SessionRecord(child.id, scope.ayah.surah, scope.ayah.ayah, scope.ayah.ayah,
            it.name, recallSuccess = true, linked = true, parentConfirmed = true,
            startedAtMillis = 12, completedAtMillis = if (it == QgmmStep.COMPLETE) 13 else null) }
        return AppState(loading = false, pinReady = true, profiles = listOf(child), selectedChildId = child.id,
            catalog = quran, securityEpoch = 7, tab = ChildTab.LEARN, selectedSurah = scope.ayah.surah,
            session = session, sessionVisible = step != null)
    }
}
