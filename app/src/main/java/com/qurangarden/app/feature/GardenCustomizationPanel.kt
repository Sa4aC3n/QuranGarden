package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.core.learning.GardenCustomizationRequest
import com.qurangarden.core.learning.GardenCustomizationView
import com.qurangarden.core.learning.GardenDecoration
import com.qurangarden.core.model.ChildId

/**
 * Shows only the child-scoped earned inventory supplied by the customization projection.
 * The owner validates and persists requests; this panel never grants an item or reports a save.
 */
@Composable
fun GardenCustomizationPanel(
    view: GardenCustomizationView,
    securityEpoch: Int,
    onChoose: (GardenCustomizationRequest) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    avatarRef: String? = null,
    avatarChildId: ChildId? = null,
    showAvatarPreview: Boolean = false,
) {
    val selectedItem = view.selectedItem
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.garden_customization_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.garden_customization_basis))
            if (showAvatarPreview && avatarChildId == view.childId) {
                Text(stringResource(R.string.earned_avatar_preview), style = MaterialTheme.typography.titleMedium)
                EarnedChildAvatar(avatarRef, avatarChildId, view, Modifier.align(Alignment.CenterHorizontally))
            }
            when {
                view.selectionUnavailable -> Text(stringResource(R.string.garden_customization_unavailable))
                selectedItem != null -> Text(
                    stringResource(
                        R.string.garden_customization_selected,
                        stringResource(selectedItem.decoration.customizationLabel()),
                    ),
                )
                else -> Text(stringResource(R.string.garden_customization_no_selection))
            }
            FilterChip(
                selected = selectedItem == null && !view.selectionUnavailable,
                onClick = { onChoose(GardenCustomizationRequest(view.childId, securityEpoch, null)) },
                label = { Text(stringResource(R.string.garden_customization_clear)) },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            )
            if (view.earnedItems.isEmpty()) Text(stringResource(R.string.garden_customization_empty))
            view.earnedItems.forEach { item ->
                FilterChip(
                    selected = selectedItem?.ruleId == item.ruleId,
                    onClick = { onChoose(GardenCustomizationRequest(view.childId, securityEpoch, item.decoration)) },
                    label = { Text(stringResource(item.decoration.customizationLabel())) },
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                )
            }
        }
    }
}

internal fun GardenDecoration.customizationLabel(): Int = when (this) {
    GardenDecoration.SPROUT -> R.string.garden_decoration_sprout
    GardenDecoration.FLOWER -> R.string.garden_decoration_flower
    GardenDecoration.TREE -> R.string.garden_decoration_tree
    GardenDecoration.POND -> R.string.garden_decoration_pond
    GardenDecoration.GATE -> R.string.garden_decoration_gate
}
