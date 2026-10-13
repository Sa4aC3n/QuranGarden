package com.qurangarden.app.feature

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qurangarden.app.R
import com.qurangarden.app.ui.LocalReadingPreferences
import com.qurangarden.core.learning.GardenDecoration
import com.qurangarden.core.learning.GardenMapOverview
import com.qurangarden.core.learning.GardenSectionKind
import com.qurangarden.core.learning.GardenStationStatus
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.quran.QuranCatalog

private enum class GardenMapView { SURAHS, JUZ, PAGES }

/** Static cosmetics and raised source-name cards; source text is never painted on the ground. */
@Composable
fun GardenMapPanel(
    overview: GardenMapOverview,
    catalog: QuranCatalog,
    languageTag: String,
    onJump: (AyahKey) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selectedDecoration: GardenDecoration? = null,
) {
    var mapOpen by remember(overview.childId) { mutableStateOf(false) }
    var mapView by remember(overview.childId) { mutableStateOf(GardenMapView.SURAHS) }
    val currentView = if ((mapView == GardenMapView.JUZ && overview.juzStations.isEmpty()) ||
        (mapView == GardenMapView.PAGES && overview.pageStations.isEmpty())) GardenMapView.SURAHS else mapView
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.garden_map_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
            val earned = overview.inventory.map { it.decoration }.toSet()
            val selectedEarned = selectedDecoration?.takeIf { it in earned }
            if (!LocalReadingPreferences.current.focusMode) GardenIllustration(earned, selectedEarned)
            selectedEarned?.let { Text(stringResource(R.string.garden_customization_selected, stringResource(it.label()))) }
            Text(stringResource(R.string.garden_map_growth, overview.inventory.size))
            Text(stringResource(R.string.garden_map_totals, overview.memorizedAyahs, overview.stableAyahs,
                overview.completedSurahs, overview.reviewAyahs))
            if (overview.juzStations.isNotEmpty()) Text(stringResource(R.string.garden_map_juz_summary,
                overview.juzStations.count { it.memorizedAyahs == it.ayahCount }, overview.juzStations.size))
            overview.nextAyah?.let { next ->
                Text(stringResource(R.string.garden_map_next), style = MaterialTheme.typography.titleMedium)
                val sourceName = catalog.surah(next.surah)?.let { if (languageTag == "ar") it.nameAr else it.nameEn }.orEmpty()
                Text(stringResource(R.string.garden_map_next_reference, sourceName, next.ayah))
                Button({ onJump(next) }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) {
                    Text(stringResource(R.string.garden_map_go_next))
                }
            }
            OutlinedButton({ mapOpen = true }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) {
                Text(stringResource(R.string.garden_map_open))
            }
        }
    }
    if (mapOpen) AlertDialog(onDismissRequest = { mapOpen = false },
        title = { Text(stringResource(R.string.garden_map_dialog_title)) },
        text = {
            Box(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                    item {
                        Text(stringResource(R.string.garden_map_basis))
                        if (overview.juzStations.isNotEmpty() || overview.pageStations.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(currentView == GardenMapView.SURAHS, { mapView = GardenMapView.SURAHS },
                                    label = { Text(stringResource(R.string.garden_map_view_surahs)) }, enabled = enabled,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp))
                                if (overview.juzStations.isNotEmpty()) FilterChip(currentView == GardenMapView.JUZ, { mapView = GardenMapView.JUZ },
                                    label = { Text(stringResource(R.string.garden_map_view_juz)) }, enabled = enabled,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp))
                                if (overview.pageStations.isNotEmpty()) FilterChip(currentView == GardenMapView.PAGES, { mapView = GardenMapView.PAGES },
                                    label = { Text(stringResource(R.string.garden_map_view_pages)) }, enabled = enabled,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp))
                            }
                        }
                    }
                    if (currentView == GardenMapView.SURAHS) items(overview.stations, key = { "surah:${it.surah}" }) { station ->
                        val sourceName = checkNotNull(catalog.surah(station.surah)).let {
                            if (languageTag == "ar") it.nameAr else it.nameEn
                        }
                        OutlinedButton({ mapOpen = false; onJump(station.nextAyah) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp), enabled = enabled) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.garden_map_surah_reference, station.surah, sourceName),
                                    style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(station.status.label()))
                                Text(stringResource(R.string.garden_map_station_counts, station.memorizedAyahs,
                                    station.ayahCount, station.stableAyahs, station.reviewAyahs))
                                LinearProgressIndicator(progress = { station.memorizedAyahs.toFloat() / station.ayahCount },
                                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics { })
                            }
                        }
                    } else items(if (currentView == GardenMapView.JUZ) overview.juzStations else overview.pageStations,
                        key = { "${it.kind}:${it.index}" }) { station ->
                        OutlinedButton({ mapOpen = false; onJump(station.nextAyah) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp), enabled = enabled) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(if (station.kind == GardenSectionKind.JUZ) R.string.garden_map_juz_reference
                                    else R.string.garden_map_page_reference, station.index), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(station.status.label()))
                                Text(stringResource(R.string.garden_map_station_counts, station.memorizedAyahs,
                                    station.ayahCount, station.stableAyahs, station.reviewAyahs))
                                LinearProgressIndicator(progress = { station.memorizedAyahs.toFloat() / station.ayahCount },
                                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics { })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ mapOpen = false }, Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.garden_map_close))
        } })
}

/** Bag contents are a projection of saved, recognized unlock identities, not display-only awards. */
@Composable
fun GardenCollectionPanel(overview: GardenMapOverview, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.garden_collection_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.garden_collection_basis))
            if (overview.inventory.isEmpty()) Text(stringResource(R.string.garden_collection_empty))
            overview.inventory.forEach { item ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(item.decoration.label()), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.garden_collection_earned, item.verifiedAyahThreshold))
                    }
                }
            }
        }
    }
}

private fun GardenStationStatus.label(): Int = when (this) {
    GardenStationStatus.FUTURE -> R.string.garden_station_future
    GardenStationStatus.GROWING -> R.string.garden_station_growing
    GardenStationStatus.REVIEW -> R.string.garden_station_review
    GardenStationStatus.COMPLETE -> R.string.garden_station_complete
}

private fun GardenDecoration.label(): Int = when (this) {
    GardenDecoration.SPROUT -> R.string.garden_decoration_sprout
    GardenDecoration.FLOWER -> R.string.garden_decoration_flower
    GardenDecoration.TREE -> R.string.garden_decoration_tree
    GardenDecoration.POND -> R.string.garden_decoration_pond
    GardenDecoration.GATE -> R.string.garden_decoration_gate
}

@Composable
private fun GardenIllustration(decorations: Set<GardenDecoration>, selectedDecoration: GardenDecoration?) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val surface = MaterialTheme.colorScheme.surface
    val water = MaterialTheme.colorScheme.secondaryContainer
    // There is no animation, autoplay or celebratory sound. Focus mode omits this decorative
    // illustration; adjacent text communicates the same state to TalkBack and high-contrast users.
    Canvas(Modifier.fillMaxWidth().height(152.dp).clearAndSetSemantics { }) {
        val groundY = size.height * 0.8f
        val stroke = 3.dp.toPx()
        drawLine(secondary, Offset(size.width * 0.06f, groundY), Offset(size.width * 0.94f, groundY), stroke)
        val highlight = when (selectedDecoration?.takeIf { it in decorations }) {
            GardenDecoration.SPROUT -> Offset(size.width * 0.19f, groundY - size.height * 0.16f)
            GardenDecoration.FLOWER -> Offset(size.width * 0.43f, groundY - size.height * 0.26f)
            GardenDecoration.TREE -> Offset(size.width * 0.7f, groundY - size.height * 0.34f)
            GardenDecoration.POND -> Offset(size.width * 0.59f, groundY + size.height * 0.10f)
            GardenDecoration.GATE -> Offset(size.width * 0.915f, groundY - size.height * 0.15f)
            null -> null
        }
        highlight?.let { drawCircle(primary.copy(alpha = 0.15f), size.height * 0.26f, it) }
        if (GardenDecoration.SPROUT in decorations) {
            val x = size.width * 0.19f
            drawLine(primary, Offset(x, groundY), Offset(x, groundY - size.height * 0.27f), stroke)
            drawOval(primary, Offset(x - size.width * 0.08f, groundY - size.height * 0.24f),
                Size(size.width * 0.08f, size.height * 0.09f))
            drawOval(primary, Offset(x, groundY - size.height * 0.3f), Size(size.width * 0.08f, size.height * 0.09f))
        }
        if (GardenDecoration.FLOWER in decorations) {
            val center = Offset(size.width * 0.43f, groundY - size.height * 0.35f)
            drawLine(primary, Offset(center.x, groundY), center, stroke)
            listOf(Offset(-10.dp.toPx(), 0f), Offset(10.dp.toPx(), 0f),
                Offset(0f, -10.dp.toPx()), Offset(0f, 10.dp.toPx())).forEach {
                drawCircle(secondary, 9.dp.toPx(), center + it)
            }
            drawCircle(surface, 6.dp.toPx(), center)
        }
        if (GardenDecoration.TREE in decorations) {
            val x = size.width * 0.7f
            drawLine(secondary, Offset(x, groundY), Offset(x, groundY - size.height * 0.47f), stroke * 2)
            drawCircle(primary, size.height * 0.17f, Offset(x, groundY - size.height * 0.49f))
            drawCircle(primary, size.height * 0.13f, Offset(x - size.width * 0.07f, groundY - size.height * 0.38f))
            drawCircle(primary, size.height * 0.13f, Offset(x + size.width * 0.07f, groundY - size.height * 0.38f))
        }
        if (GardenDecoration.POND in decorations) {
            val origin = Offset(size.width * 0.47f, groundY + size.height * 0.05f)
            val pondSize = Size(size.width * 0.24f, size.height * 0.1f)
            drawOval(water, origin, pondSize)
            drawOval(secondary, origin, pondSize, style = Stroke(stroke))
        }
        if (GardenDecoration.GATE in decorations) {
            val left = size.width * 0.88f
            val right = size.width * 0.95f
            val top = groundY - size.height * 0.3f
            drawLine(secondary, Offset(left, groundY), Offset(left, top), stroke)
            drawLine(secondary, Offset(right, groundY), Offset(right, top), stroke)
            drawLine(secondary, Offset(left, top), Offset(right, top), stroke)
            drawLine(secondary, Offset(left, groundY - size.height * 0.14f),
                Offset(right, groundY - size.height * 0.14f), stroke)
        }
    }
}
