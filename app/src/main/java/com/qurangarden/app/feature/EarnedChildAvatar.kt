package com.qurangarden.app.feature

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qurangarden.app.R
import com.qurangarden.core.learning.GardenCustomizationView
import com.qurangarden.core.learning.GardenDecoration
import com.qurangarden.core.model.ChildId

/** The same child-private earned choice decorates the garden and this static local avatar. */
@Composable
internal fun EarnedChildAvatar(
    avatarRef: String?,
    activeChildId: ChildId?,
    customization: GardenCustomizationView?,
    modifier: Modifier = Modifier,
) {
    val avatar = LocalChildAvatar.entries.firstOrNull { it.ref == avatarRef } ?: LocalChildAvatar.SEEDLING
    val accessory = EarnedAvatarAccessory.resolve(activeChildId, customization)
    val avatarDescription = stringResource(avatar.title)
    val description = if (accessory == null) avatarDescription else stringResource(
        R.string.earned_avatar_description, avatarDescription, stringResource(accessory.customizationLabel()),
    )
    val frame = if (accessory == null) Modifier else Modifier.border(
        width = 2.dp, color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(24.dp),
    )
    Box(
        modifier.clearAndSetSemantics { contentDescription = description }
            .then(frame).defaultMinSize(minWidth = 112.dp, minHeight = 112.dp).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Separate rows preserve natural glyph scaling without overlapping the base avatar.
        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(avatar.glyph, fontSize = 56.sp)
            if (accessory != null) Text(accessory.avatarBadgeGlyph(), fontSize = 28.sp)
        }
    }
}

private fun GardenDecoration.avatarBadgeGlyph(): String = when (this) {
    GardenDecoration.SPROUT -> "🌱"
    GardenDecoration.FLOWER -> "🌷"
    GardenDecoration.TREE -> "🌳"
    GardenDecoration.POND -> "💧"
    GardenDecoration.GATE -> "🚪"
}
