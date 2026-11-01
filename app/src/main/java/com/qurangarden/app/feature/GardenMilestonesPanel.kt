package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.app.ui.GardenCard
import com.qurangarden.app.ui.GardenCardTone
import com.qurangarden.app.ui.GentleDialog
import com.qurangarden.app.ui.RewardCard
import com.qurangarden.core.learning.GardenMilestoneCollection
import com.qurangarden.core.learning.GardenMilestoneEvent
import com.qurangarden.core.learning.GardenMilestoneEventKind
import com.qurangarden.core.quran.QuranCatalog

/** A scope change removes any open collection along with the old child's panel. */
@Composable
internal fun CurrentChildGardenMilestones(state: AppState, compact: Boolean = false) {
    if (state.loading || state.fatalStorageError || state.parentOpen || state.gateAction != null) return
    val catalog = state.catalog ?: return
    val rewards = state.rewards?.takeIf {
        it.scope.childId.toString() == state.selectedChildId &&
            it.scope.securityEpoch == state.securityEpoch
    } ?: return
    val collection = rewards.milestones?.takeIf { it.childId == rewards.scope.childId } ?: return
    GardenMilestonesPanel(collection, catalog, state.displayLanguage, compact)
}

@Composable
private fun GardenMilestonesPanel(
    collection: GardenMilestoneCollection,
    catalog: QuranCatalog,
    language: String,
    compact: Boolean,
) {
    var open by remember(collection.childId) { mutableStateOf(false) }
    val visible = if (compact) 3 else 6
    GardenCard(
        tone = GardenCardTone.GOLD,
        iconSymbol = "🏆",
    ) {
        Text(
            text = stringResource(R.string.garden_milestones_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.garden_milestones_basis),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (collection.events.isEmpty()) {
            Text(
                text = stringResource(R.string.garden_milestones_empty),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        collection.events.take(visible).forEach { MilestoneRow(it, catalog, language) }
        if (collection.events.size > visible) {
            OutlinedButton(
                onClick = { open = true },
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
            ) {
                Text(
                    text = stringResource(R.string.garden_milestones_show_all, collection.events.size),
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
    if (open) {
        GentleDialog(
            title = stringResource(R.string.garden_milestones_title),
            onDismissRequest = { open = false },
            iconSymbol = "🏆",
            confirmButton = {
                TextButton(
                    onClick = { open = false },
                    modifier = Modifier.heightIn(min = 56.dp),
                ) {
                    Text(stringResource(R.string.garden_milestones_close), fontWeight = FontWeight.Bold)
                }
            },
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp),
            ) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(collection.events, key = { it.key }) {
                        MilestoneRow(it, catalog, language)
                    }
                }
            }
        }
    }
}

@Composable
private fun MilestoneRow(
    event: GardenMilestoneEvent,
    catalog: QuranCatalog,
    language: String,
) {
    val (symbol, title) = when (event.kind) {
        GardenMilestoneEventKind.SURAH_COMPLETED -> {
            val source = checkNotNull(catalog.surah(event.instance))
            "🌟" to stringResource(
                R.string.garden_milestone_surah,
                if (language == "ar") source.nameAr else source.nameEn,
            )
        }
        GardenMilestoneEventKind.JUZ_COMPLETED ->
            "👑" to stringResource(R.string.garden_milestone_juz, event.instance)
        GardenMilestoneEventKind.REVIEW_MILESTONE ->
            "💎" to pluralStringResource(
                R.plurals.garden_milestone_review,
                event.instance,
                event.instance,
            )
        GardenMilestoneEventKind.CONSISTENCY_MILESTONE ->
            "🔥" to pluralStringResource(
                R.plurals.garden_milestone_activity,
                event.instance,
                event.instance,
            )
    }
    val body = when (event.kind) {
        GardenMilestoneEventKind.SURAH_COMPLETED -> R.string.garden_milestone_surah_body
        GardenMilestoneEventKind.JUZ_COMPLETED -> R.string.garden_milestone_juz_body
        GardenMilestoneEventKind.REVIEW_MILESTONE -> R.string.garden_milestone_review_body
        GardenMilestoneEventKind.CONSISTENCY_MILESTONE -> R.string.garden_milestone_activity_body
    }
    RewardCard(
        symbol = symbol,
        title = title,
        subtitle = stringResource(body),
        isUnlocked = true,
    )
}
