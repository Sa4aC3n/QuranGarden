package com.qurangarden.app.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.core.learning.GardenMilestoneCollection
import com.qurangarden.core.learning.GardenMilestoneEvent
import com.qurangarden.core.learning.GardenMilestoneEventKind
import com.qurangarden.core.quran.QuranCatalog

/** A scope change removes any open collection along with the old child's panel. */
@Composable
internal fun CurrentChildGardenMilestones(state: AppState, compact: Boolean = false) {
    if (state.loading || state.fatalStorageError || state.parentOpen || state.gateAction != null) return
    val catalog = state.catalog ?: return
    val rewards = state.rewards?.takeIf { it.scope.childId.toString() == state.selectedChildId &&
        it.scope.securityEpoch == state.securityEpoch } ?: return
    val collection = rewards.milestones?.takeIf { it.childId == rewards.scope.childId } ?: return
    GardenMilestonesPanel(collection, catalog, state.displayLanguage, compact)
}

@Composable
private fun GardenMilestonesPanel(collection: GardenMilestoneCollection, catalog: QuranCatalog,
    language: String, compact: Boolean) {
    var open by remember(collection.childId) { mutableStateOf(false) }
    val visible = if (compact) 3 else 6
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.garden_milestones_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.garden_milestones_basis))
            if (collection.events.isEmpty()) Text(stringResource(R.string.garden_milestones_empty))
            collection.events.take(visible).forEach { MilestoneRow(it, catalog, language) }
            if (collection.events.size > visible) OutlinedButton({ open = true },
                Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.garden_milestones_show_all, collection.events.size))
            }
        }
    }
    if (open) AlertDialog(onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.garden_milestones_title)) },
        text = {
            Box(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(collection.events, key = { it.key }) { MilestoneRow(it, catalog, language) }
                }
            }
        },
        confirmButton = { TextButton({ open = false }, Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.garden_milestones_close))
        } })
}

@Composable
private fun MilestoneRow(event: GardenMilestoneEvent, catalog: QuranCatalog, language: String) {
    val title = when (event.kind) {
        GardenMilestoneEventKind.SURAH_COMPLETED -> {
            val source = checkNotNull(catalog.surah(event.instance))
            stringResource(R.string.garden_milestone_surah, if (language == "ar") source.nameAr else source.nameEn)
        }
        GardenMilestoneEventKind.JUZ_COMPLETED -> stringResource(R.string.garden_milestone_juz, event.instance)
        GardenMilestoneEventKind.REVIEW_MILESTONE -> pluralStringResource(R.plurals.garden_milestone_review,
            event.instance, event.instance)
        GardenMilestoneEventKind.CONSISTENCY_MILESTONE -> pluralStringResource(R.plurals.garden_milestone_activity,
            event.instance, event.instance)
    }
    val body = when (event.kind) {
        GardenMilestoneEventKind.SURAH_COMPLETED -> R.string.garden_milestone_surah_body
        GardenMilestoneEventKind.JUZ_COMPLETED -> R.string.garden_milestone_juz_body
        GardenMilestoneEventKind.REVIEW_MILESTONE -> R.string.garden_milestone_review_body
        GardenMilestoneEventKind.CONSISTENCY_MILESTONE -> R.string.garden_milestone_activity_body
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium)
    }
}
