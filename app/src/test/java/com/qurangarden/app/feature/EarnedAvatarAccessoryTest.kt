package com.qurangarden.app.feature

import com.qurangarden.core.learning.GardenCustomization
import com.qurangarden.core.learning.GardenCustomizationSelection
import com.qurangarden.core.learning.GardenDecoration
import com.qurangarden.core.learning.GardenInventoryItem
import com.qurangarden.core.learning.GardenMapOverview
import com.qurangarden.core.model.ChildId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EarnedAvatarAccessoryTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val other = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")

    @Test fun earnedChoiceIsVisibleOnlyForItsLiveOwner() {
        val selection = GardenCustomizationSelection(child, "verified-ayahs-1")
        val view = GardenCustomization.resolve(selection, overview(listOf("verified-ayahs-1")))
        assertEquals(GardenDecoration.SPROUT, EarnedAvatarAccessory.resolve(child, view))
        assertNull(EarnedAvatarAccessory.resolve(other, view))
        assertNull(EarnedAvatarAccessory.resolve(null, view))
    }

    @Test fun unearnedRestoredChoiceCannotBecomeAnAvatarBadgeFromHighDisplayCounts() {
        val source = overview(listOf("verified-ayahs-1")).copy(
            memorizedAyahs = 6_236, stableAyahs = 6_236, completedSurahs = 114, growthStage = 5,
        )
        val view = GardenCustomization.resolve(GardenCustomizationSelection(child, "verified-ayahs-25"), source)
        assertNull(EarnedAvatarAccessory.resolve(child, view))
    }

    @Test fun lostOrUnknownInventoryRevokesAnExistingPresentationWithoutChangingItsSavedChoice() {
        for (rule in listOf("verified-ayahs-1", "future-earned-cosmetic")) {
            val selection = GardenCustomizationSelection(child, rule)
            val view = GardenCustomization.resolve(selection, overview())
            assertNull(EarnedAvatarAccessory.resolve(child, view))
            assertEquals(rule, selection.selectedRuleId)
        }
    }

    @Test fun explicitClearAndMissingProjectionDoNotAutomaticallyChooseAnotherEarnedItem() {
        val view = GardenCustomization.resolve(GardenCustomizationSelection(child), overview(listOf("verified-ayahs-1")))
        assertNull(EarnedAvatarAccessory.resolve(child, view))
        assertNull(EarnedAvatarAccessory.resolve(child, null))
    }

    private fun overview(rules: List<String> = emptyList()): GardenMapOverview =
        GardenMapOverview(childId = child, stations = emptyList(),
            inventory = if ("verified-ayahs-1" in rules)
                listOf(GardenInventoryItem("verified-ayahs-1", GardenDecoration.SPROUT, 1)) else emptyList(),
            memorizedAyahs = 0, stableAyahs = 0, reviewAyahs = 0, completedSurahs = 0,
            nextAyah = null, growthStage = 0)
}
