package com.qurangarden.app.feature

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.ChildConfiguration
import com.qurangarden.app.data.ChildRecord
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ChildSettings
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Actual shared form state and packaged canonical bounds, without claiming Compose/device input. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChildProfileDraftTest {
    private val childId = "12345678-abcd-4abc-8def-123456789abc"
    private lateinit var catalog: QuranCatalog

    @Before fun loadCanonicalSource() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
    }

    @Test fun newDraftStartsEmptyWithOptionalPlanOffAndNoPersistedChild() {
        val draft = newDraft()
        assertEquals("", draft.alias)
        assertFalse(draft.validAlias)
        assertEquals(AgeBand.AGES_7_TO_9, draft.age)
        assertEquals(3, draft.quantity)
        assertNull(draft.language)
        assertNull(draft.avatarRef)
        assertFalse(draft.planEnabled)
        assertNull(draft.validatedPlan(catalog))
        assertTrue(draft.validPlan(null))
    }

    @Test fun aliasesRejectEmptyOverlongAndEmbeddedControlValuesButAllowTrimmedAliases() {
        val draft = newDraft()
        for (alias in listOf("", "  ", "\t", "x".repeat(41), "Amal\nNoor", "Amal\u0000")) {
            draft.alias = alias
            assertFalse("Alias must not advance: ${alias.length}", draft.validAlias)
        }
        for (alias in listOf("أمل", "  Noor  ", "x".repeat(40), "  ${"x".repeat(40)}  ")) {
            draft.alias = alias
            assertTrue(draft.validAlias)
        }
    }

    @Test fun sourceUnavailableNeverConvertsAnEnabledPlanIntoAValidOptOut() {
        val draft = newDraft(null)
        draft.alias = "Amal"
        draft.language = AppLanguage.ENGLISH
        draft.avatarRef = "leaf"
        assertTrue(draft.validPlan(null))
        draft.planEnabled = true
        assertNull(draft.validatedPlan(null))
        assertFalse(draft.validPlan(null))
        draft.planEnabled = false
        assertTrue(draft.validPlan(null))
        assertEquals(AppLanguage.ENGLISH, draft.language)
        assertEquals("leaf", draft.avatarRef)
    }

    @Test fun enabledRangeRequiresRealCanonicalEndpointsInTheSameOrderedSurah() {
        val draft = newDraft()
        draft.planEnabled = true
        assertEquals(114, draft.surahNumber)
        assertEquals("6", draft.endText)
        assertTrue(draft.validPlan(catalog))
        for ((start, end) in listOf("0" to "6", "3" to "2", "1" to "7", "" to "6", "x" to "6", "1" to "9999999")) {
            draft.startText = start
            draft.endText = end
            assertNull(draft.validatedPlan(catalog))
            assertFalse(draft.validPlan(catalog))
        }
        draft.startText = "1"
        draft.endText = "6"
        draft.surahNumber = 115
        assertFalse(draft.validPlan(catalog))
        draft.surahNumber = 114
        assertTrue(draft.validPlan(catalog))
    }

    @Test fun malformedWeeklyTargetCannotBeSavedAsAnAccidentalMissingGoal() {
        val draft = newDraft()
        draft.planEnabled = true
        for (target in listOf("0", "71", " ", "x", "99999999999999")) {
            draft.weeklyTargetText = target
            assertFalse(draft.validWeeklyTarget)
            // Bounds remain canonical, but final-save validation must reject this draft.
            assertNotNull(draft.validatedPlan(catalog))
            assertFalse(draft.validPlan(catalog))
        }
        for (target in listOf("1", "70")) {
            draft.weeklyTargetText = target
            assertTrue(draft.validPlan(catalog))
            assertEquals(target.toInt(), draft.validatedPlan(catalog)?.weeklyTargetAyahs)
        }
        draft.weeklyTargetText = ""
        assertTrue(draft.validPlan(catalog))
        assertNull(draft.validatedPlan(catalog)?.weeklyTargetAyahs)
        draft.weeklyTargetText = "x"
        draft.planEnabled = false
        assertTrue(draft.validPlan(null))
    }

    @Test fun reviewOnlyDaysAreValidAndMasksOutsideTheSevenIsoBitsAreRejected() {
        val draft = newDraft()
        draft.planEnabled = true
        draft.memorizationDays = 0
        draft.reviewDays = 65
        assertTrue(draft.validPlan(catalog))
        assertEquals(0, draft.validatedPlan(catalog)?.memorizationDaysMask)
        assertEquals(65, draft.validatedPlan(catalog)?.reviewDaysMask)
        draft.reviewDays = 128
        assertNull(draft.validatedPlan(catalog))
        assertFalse(draft.validPlan(catalog))
        draft.reviewDays = 0
        draft.memorizationDays = -1
        assertFalse(draft.validPlan(catalog))
        draft.memorizationDays = 0
        assertTrue(draft.validPlan(catalog))
    }

    @Test fun unchangedExistingEditorKeepsItsPlanStampAndDoesNotOfferAnUnneededWrite() {
        val configuration = existingConfiguration()
        val draft = editDraft(configuration)
        assertTrue(draft.validAlias)
        assertTrue(draft.validPlan(catalog))
        assertEquals(configuration.plan, draft.validatedPlan(catalog))
        assertEquals(Instant.parse("2030-01-01T00:00:00Z"), draft.validatedPlan(catalog)?.updatedAt)
        assertFalse(draft.changedFrom(configuration, catalog))
        draft.alias = "  ${configuration.child.name}  "
        assertFalse(draft.changedFrom(configuration, catalog))
        draft.quantity = 5
        assertTrue(draft.changedFrom(configuration, catalog))
        draft.quantity = configuration.child.dailyAyahs
        assertFalse(draft.changedFrom(configuration, catalog))
    }

    @Test fun disablingAndReenablingAnExistingPlanRetainsChoicesUntilFinalSave() {
        val configuration = existingConfiguration()
        val draft = editDraft(configuration)
        draft.planEnabled = false
        assertNull(draft.validatedPlan(null))
        assertTrue(draft.validPlan(null))
        assertTrue(draft.changedFrom(configuration, null))
        assertEquals("2", draft.startText)
        assertEquals("5", draft.endText)
        assertEquals("7", draft.weeklyTargetText)
        draft.planEnabled = true
        assertEquals(configuration.plan, draft.validatedPlan(catalog))
        assertFalse(draft.changedFrom(configuration, catalog))
    }

    @Test fun separateDraftsDoNotReuseAliasesPreferencesOrPlanChoices() {
        val first = newDraft()
        first.alias = "First"
        first.language = AppLanguage.ENGLISH
        first.avatarRef = "tree"
        first.quantity = 8
        first.planEnabled = true
        first.startText = "3"
        first.weeklyTargetText = "10"
        val next = newDraft()
        assertEquals("", next.alias)
        assertNull(next.language)
        assertNull(next.avatarRef)
        assertEquals(3, next.quantity)
        assertFalse(next.planEnabled)
        assertEquals("1", next.startText)
        assertEquals("", next.weeklyTargetText)
    }

    private fun newDraft(source: QuranCatalog? = catalog) =
        ChildProfileDraft(childId, "", AgeBand.AGES_7_TO_9, 3, null, null, null, source)

    private fun existingConfiguration(): ChildConfiguration {
        val stamp = Instant.parse("2030-01-01T00:00:00Z")
        return ChildConfiguration(ChildRecord(childId, "Amal", AgeBand.AGES_10_TO_12, 1000, 4),
            ChildSettings(ChildId.parse(childId), AppLanguage.ENGLISH, "flower", stamp),
            MemorizationPlan(ChildId.parse(childId), 114, 2, 5, 21, 65, 7, stamp))
    }

    private fun editDraft(configuration: ChildConfiguration) = ChildProfileDraft(configuration.child.id,
        configuration.child.name, configuration.child.ageBand, configuration.child.dailyAyahs,
        configuration.settings?.uiLanguage, configuration.settings?.avatarRef, configuration.plan, catalog)
}
