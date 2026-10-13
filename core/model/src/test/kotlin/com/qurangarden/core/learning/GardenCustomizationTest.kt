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

class GardenCustomizationTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val other = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
    private val now = Instant.parse("2026-10-13T12:00:00Z")
    private val catalog = syntheticCatalog()
    private val sprout = GardenInventoryItem("verified-ayahs-1", GardenDecoration.SPROUT, 1)
    private val gate = GardenInventoryItem("verified-ayahs-25", GardenDecoration.GATE, 25)

    @Test fun defaultHasNoSelectionEvenWhenTheChildHasEarnedDecorations() {
        val view = GardenCustomization.resolve(GardenCustomizationSelection(child), map(listOf(sprout.ruleId)))
        assertNull(view.selectedItem)
        assertFalse(view.selectionUnavailable)
        assertEquals(listOf(sprout), view.earnedItems)
    }

    @Test fun earnedSelectionUsesItsSourceRuleAndCanBeExplicitlyCleared() {
        val source = map(listOf(sprout.ruleId, gate.ruleId))
        val selected = GardenCustomization.choose(GardenCustomizationSelection(child), GardenDecoration.GATE, source)
        assertEquals(child, selected.childId)
        assertEquals(gate.ruleId, selected.selectedRuleId)
        assertEquals(gate, GardenCustomization.resolve(selected, source).selectedItem)
        assertNull(GardenCustomization.choose(selected, null, source).selectedRuleId)
        assertEquals(listOf(sprout, gate), source.inventory)
    }

    @Test fun highDisplayCountsAndGrowthNeverPermitAnUnearnedSelection() {
        val source = map().copy(memorizedAyahs = 6_236, stableAyahs = 6_236,
            completedSurahs = 114, growthStage = 5)
        assertThrows(IllegalArgumentException::class.java) {
            GardenCustomization.choose(GardenCustomizationSelection(child), GardenDecoration.GATE, source)
        }
        val view = GardenCustomization.resolve(GardenCustomizationSelection(child, gate.ruleId), source)
        assertNull(view.selectedItem)
        assertTrue(view.selectionUnavailable)
        assertTrue(view.earnedItems.isEmpty())
    }

    @Test fun missingOrUnknownSavedChoiceFallsBackToNoSelectionWithoutChangingTheSavedIdentity() {
        for (rule in listOf(gate.ruleId, "future-earned-cosmetic")) {
            val selection = GardenCustomizationSelection(child, rule)
            val view = GardenCustomization.resolve(selection, map(listOf(sprout.ruleId)))
            assertNull(view.selectedItem)
            assertTrue(view.selectionUnavailable)
            assertEquals(rule, selection.selectedRuleId)
            assertEquals(listOf(sprout), view.earnedItems)
        }
    }

    @Test fun aPreferenceCannotBorrowAnotherChildsEarnedInventory() {
        val borrowed = map(listOf(sprout.ruleId)).copy(childId = other)
        assertThrows(IllegalArgumentException::class.java) {
            GardenCustomization.resolve(GardenCustomizationSelection(child, sprout.ruleId), borrowed)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GardenCustomization.choose(GardenCustomizationSelection(child), null, borrowed)
        }
    }

    @Test fun duplicateAndForgedInventoryIdentitiesOrThresholdsFailClosed() {
        val inventories = listOf(listOf(sprout, sprout), listOf(sprout, gate.copy(decoration = GardenDecoration.SPROUT)),
            listOf(sprout.copy(ruleId = "invented-rule")), listOf(gate.copy(verifiedAyahThreshold = 1)),
            listOf(sprout.copy(decoration = GardenDecoration.GATE)))
        for (inventory in inventories) assertThrows(IllegalArgumentException::class.java) {
            GardenCustomization.resolve(GardenCustomizationSelection(child), map().copy(inventory = inventory))
        }
    }

    @Test fun resolvedInventoryIsOrderedAndDetachedFromTheMutableSourceList() {
        val mutable = mutableListOf(gate, sprout)
        val view = GardenCustomization.resolve(GardenCustomizationSelection(child), map().copy(inventory = mutable))
        mutable.clear()
        assertEquals(listOf(sprout, gate), view.earnedItems)
        assertThrows(UnsupportedOperationException::class.java) {
            (view.earnedItems as MutableList<GardenInventoryItem>).clear()
        }
    }

    @Test fun historicallyEarnedDecorationRemainsSelectableDuringDifficultOrAbsentReview() {
        val failed = AyahProgress(child, AyahKey(1, 1), MemorizationStatus.NEEDS_REVIEW,
            now.minusSeconds(100), now.minusSeconds(10), now.minusSeconds(10), 1, 4, 0.8,
            now.minusSeconds(1), now.minusSeconds(10))
        val selection = GardenCustomizationSelection(child, gate.ruleId)
        assertEquals(gate, GardenCustomization.resolve(selection, map(listOf(gate.ruleId), listOf(failed))).selectedItem)
        assertEquals(gate, GardenCustomization.resolve(selection, map(listOf(gate.ruleId))).selectedItem)
    }

    @Test fun staleChildEpochBackgroundAndRemovedInventoryRevokeTheCallback() {
        val request = GardenCustomizationRequest(child, 7, GardenDecoration.SPROUT)
        val source = map(listOf(sprout.ruleId))
        assertTrue(request.canApply(child, 7, source, true))
        assertFalse(request.canApply(other, 7, source, true))
        assertFalse(request.canApply(null, 7, source, true))
        assertFalse(request.canApply(child, 8, source, true))
        assertFalse(request.canApply(child, 7, source, false))
        assertFalse(request.canApply(child, 7, source.copy(childId = other), true))
        assertFalse(request.canApply(child, 7, null, true))
        assertFalse(request.canApply(child, 7, map(), true))
        assertThrows(IllegalArgumentException::class.java) { request.selectionFor(child, 8, source, true) }
        assertEquals(GardenCustomizationSelection(child, sprout.ruleId), request.selectionFor(child, 7, source, true))
    }

    @Test fun clearingAlsoRequiresTheLiveChildAndEpochButDoesNotRequireAnEarnedItem() {
        val request = GardenCustomizationRequest(child, 7, null)
        assertTrue(request.canApply(child, 7, map(), true))
        assertEquals(GardenCustomizationSelection(child), request.selectionFor(child, 7, map(), true))
        assertFalse(request.canApply(other, 7, map(), true))
        assertFalse(request.canApply(child, 7, map().copy(inventory = listOf(sprout, sprout)), true))
    }

    @Test fun invalidStoredIdentifiersAndEpochsAreRejectedBeforePresentation() {
        for (rule in listOf("", " verified-ayahs-1", "UPPERCASE", "a".repeat(129), "rule/secret")) {
            assertThrows(IllegalArgumentException::class.java) { GardenCustomizationSelection(child, rule) }
        }
        assertThrows(IllegalArgumentException::class.java) { GardenCustomizationRequest(child, -1, null) }
    }

    private fun map(rules: List<String> = emptyList(), progress: List<AyahProgress> = emptyList()) =
        GardenMap.overview(child, progress, rules, catalog, now)

    private fun syntheticCatalog(): QuranCatalog {
        val surahs = (1..114).map { SurahInfo(it, "Synthetic station $it", "Synthetic station $it", 3) }
        return QuranCatalog(surahs, surahs.flatMap { surah -> (1..3).map {
            QuranVerse(AyahKey(surah.number, it), "Synthetic station ${surah.number}/$it")
        } })
    }
}
