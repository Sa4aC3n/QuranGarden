package com.qurangarden.app.feature

import com.qurangarden.core.learning.GardenCustomizationView
import com.qurangarden.core.learning.GardenDecoration
import com.qurangarden.core.model.ChildId

/** Displays an existing earned choice only; presentation cannot create an unlock or save a choice. */
internal object EarnedAvatarAccessory {
    fun resolve(activeChildId: ChildId?, customization: GardenCustomizationView?): GardenDecoration? {
        if (activeChildId == null || customization == null || customization.childId != activeChildId ||
            customization.selectionUnavailable) return null
        val selected = customization.selectedItem ?: return null
        return selected.takeIf { it in customization.earnedItems }?.decoration
    }
}
