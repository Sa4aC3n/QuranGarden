package com.qurangarden.core.learning

import com.qurangarden.core.model.ChildId
import java.util.Collections

/** A child-private cosmetic preference. A rule identity is retained rather than an enum ordinal. */
data class GardenCustomizationSelection(
    val childId: ChildId,
    val selectedRuleId: String? = null,
) {
    init {
        require(selectedRuleId == null || selectedRuleId.matches(Regex("[a-z][a-z0-9-]{0,127}"))) {
            "A decoration preference must use a bounded source rule identity."
        }
    }
}

/** Missing source inventory never supplies a replacement award or an automatic selection. */
class GardenCustomizationView internal constructor(
    val childId: ChildId,
    earnedItems: List<GardenInventoryItem>,
    val selectedItem: GardenInventoryItem?,
    val selectionUnavailable: Boolean,
) {
    val earnedItems: List<GardenInventoryItem> = Collections.unmodifiableList(ArrayList(earnedItems))
}

/**
 * Resolves preferences against the current child's actual saved-unlock projection. Counts and
 * garden growth stages are deliberately ignored. Historical earned items remain selectable even
 * when their owner's current review state needs care. This policy neither awards nor removes items.
 */
object GardenCustomization {
    private val recognizedItems = listOf(
        GardenInventoryItem("verified-ayahs-1", GardenDecoration.SPROUT, 1),
        GardenInventoryItem("verified-ayahs-3", GardenDecoration.FLOWER, 3),
        GardenInventoryItem("verified-ayahs-5", GardenDecoration.TREE, 5),
        GardenInventoryItem("verified-ayahs-10", GardenDecoration.POND, 10),
        GardenInventoryItem("verified-ayahs-25", GardenDecoration.GATE, 25),
    ).associateBy { it.ruleId }

    fun resolve(selection: GardenCustomizationSelection, overview: GardenMapOverview): GardenCustomizationView {
        val inventory = inventoryFor(selection.childId, overview)
        val selected = inventory.firstOrNull { it.ruleId == selection.selectedRuleId }
        return GardenCustomizationView(selection.childId, inventory, selected,
            selection.selectedRuleId != null && selected == null)
    }

    fun choose(
        selection: GardenCustomizationSelection,
        decoration: GardenDecoration?,
        overview: GardenMapOverview,
    ): GardenCustomizationSelection {
        val inventory = inventoryFor(selection.childId, overview)
        val rule = if (decoration == null) null else requireNotNull(
            inventory.singleOrNull { it.decoration == decoration },
        ) { "The selected decoration is not in this child's earned inventory." }.ruleId
        return selection.copy(selectedRuleId = rule)
    }

    internal fun inventoryFor(childId: ChildId, overview: GardenMapOverview): List<GardenInventoryItem> {
        require(overview.childId == childId) { "Garden inventory belongs to another child." }
        require(overview.inventory.map { it.ruleId }.distinct().size == overview.inventory.size) {
            "Garden inventory rule identities must be unique."
        }
        require(overview.inventory.map { it.decoration }.distinct().size == overview.inventory.size) {
            "Garden inventory decoration identities must be unique."
        }
        require(overview.inventory.all { recognizedItems[it.ruleId] == it }) {
            "Garden inventory must contain recognized source rules and their original thresholds."
        }
        return overview.inventory.sortedBy { it.verifiedAyahThreshold }
    }
}

/**
 * A transient callback is bound to the child and security epoch shown when it was produced.
 * The persistence owner must supply a fresh, trusted inventory projection and repeat this guard
 * inside its transaction. Selecting or clearing a cosmetic does not grant memorization credit.
 */
data class GardenCustomizationRequest(
    val childId: ChildId,
    val securityEpoch: Int,
    val decoration: GardenDecoration?,
) {
    init {
        require(securityEpoch >= 0) { "A decoration request must have a valid security epoch." }
    }

    fun canApply(
        activeChildId: ChildId?,
        currentSecurityEpoch: Int,
        currentOverview: GardenMapOverview?,
        foreground: Boolean,
    ): Boolean {
        if (!foreground || activeChildId != childId || currentSecurityEpoch != securityEpoch ||
            currentOverview == null || currentOverview.childId != childId) return false
        return runCatching {
            GardenCustomization.choose(GardenCustomizationSelection(childId), decoration, currentOverview)
        }.isSuccess
    }

    fun selectionFor(
        activeChildId: ChildId?,
        currentSecurityEpoch: Int,
        currentOverview: GardenMapOverview?,
        foreground: Boolean,
    ): GardenCustomizationSelection {
        require(canApply(activeChildId, currentSecurityEpoch, currentOverview, foreground)) {
            "The decoration request is stale, belongs to another child or no longer has earned inventory."
        }
        return GardenCustomization.choose(GardenCustomizationSelection(childId), decoration,
            requireNotNull(currentOverview))
    }
}
