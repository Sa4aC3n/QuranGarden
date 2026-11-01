package com.qurangarden.app.feature

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qurangarden.app.R
import com.qurangarden.app.ui.DecorativeBadge
import com.qurangarden.app.ui.GardenCard
import com.qurangarden.app.ui.GardenCardTone
import com.qurangarden.app.ui.GentleDialog
import com.qurangarden.app.ui.LocalReadingPreferences
import com.qurangarden.app.ui.ProgressRing
import com.qurangarden.app.ui.QgPalette
import com.qurangarden.app.ui.RewardCard
import com.qurangarden.core.learning.GardenDecoration
import com.qurangarden.core.learning.GardenMapOverview
import com.qurangarden.core.learning.GardenSectionKind
import com.qurangarden.core.learning.GardenStationStatus
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.quran.QuranCatalog

private enum class GardenMapView { SURAHS, JUZ, PAGES }

/** Static cosmetics and raised source-name cards; source text is never painted on the ground. */
@OptIn(ExperimentalLayoutApi::class)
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
    val currentView = if (
        (mapView == GardenMapView.JUZ && overview.juzStations.isEmpty()) ||
        (mapView == GardenMapView.PAGES && overview.pageStations.isEmpty())
    ) {
        GardenMapView.SURAHS
    } else {
        mapView
    }

    val earned = overview.inventory.map { it.decoration }.toSet()
    val selectedEarned = selectedDecoration?.takeIf { it in earned }
    val totalStations = overview.stations.size.coerceAtLeast(1)
    val completedFraction = overview.completedSurahs.toFloat() / totalStations

    GardenCard(
        modifier = modifier,
        tone = GardenCardTone.EMERALD,
        iconSymbol = "🗺️",
        headerTrailing = {
            ProgressRing(
                progress = completedFraction.coerceIn(0.05f, 1f),
                size = 54.dp,
                strokeWidth = 6.dp,
                centerSymbol = "🌿",
            )
        },
    ) {
        Text(
            text = stringResource(R.string.garden_map_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = QgPalette.EmeraldDeep,
            modifier = Modifier.semantics { heading() },
        )

        if (!LocalReadingPreferences.current.focusMode) {
            GardenIllustration(
                decorations = earned,
                selectedDecoration = selectedEarned,
            )
        }

        // Visual stat chips row (decorative icons + full localized strings below)
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatPill(symbol = "🌱", value = "${overview.memorizedAyahs}", tint = QgPalette.EmeraldMint)
            StatPill(symbol = "🌳", value = "${overview.stableAyahs}", tint = QgPalette.GoldSoft)
            StatPill(symbol = "👑", value = "${overview.completedSurahs}", tint = QgPalette.SkyMid)
            StatPill(symbol = "💧", value = "${overview.reviewAyahs}", tint = QgPalette.VioletSoft)
        }

        selectedEarned?.let {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = QgPalette.GoldSoft,
                border = BorderStroke(1.5.dp, QgPalette.GoldBorder),
            ) {
                Text(
                    text = stringResource(R.string.garden_customization_selected, stringResource(it.label())),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    fontWeight = FontWeight.Bold,
                    color = QgPalette.GoldDeep,
                )
            }
        }

        Text(
            text = stringResource(R.string.garden_map_growth, overview.inventory.size),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            color = QgPalette.EmeraldDark,
        )
        Text(
            text = stringResource(
                R.string.garden_map_totals,
                overview.memorizedAyahs,
                overview.stableAyahs,
                overview.completedSurahs,
                overview.reviewAyahs,
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (overview.juzStations.isNotEmpty()) {
            Text(
                text = stringResource(
                    R.string.garden_map_juz_summary,
                    overview.juzStations.count { it.memorizedAyahs == it.ayahCount },
                    overview.juzStations.size,
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = QgPalette.SkyAccent,
            )
        }

        // Hero "Next Station / المحطة الجاية" Capsule Banner (inspired by ghaarsa's garden-continue!)
        overview.nextAyah?.let { next ->
            val sourceName = catalog.surah(next.surah)?.let {
                if (languageTag == "ar") it.nameAr else it.nameEn
            }.orEmpty()

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(8.dp, RoundedCornerShape(26.dp)),
                shape = RoundedCornerShape(26.dp),
                color = QgPalette.EmeraldPrimary,
                border = BorderStroke(3.dp, QgPalette.GoldBorder),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        DecorativeBadge(
                            symbol = "🚀",
                            backgroundColor = Color.White,
                            borderColor = QgPalette.GoldBright,
                            size = 48.dp,
                            fontSizeSp = 22,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.garden_map_next),
                                style = MaterialTheme.typography.titleMedium,
                                color = QgPalette.GoldSoft,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.garden_map_next_reference, sourceName, next.ayah),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Black,
                                color = Color.White,
                            )
                        }
                    }
                    Button(
                        onClick = { onJump(next) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp),
                        enabled = enabled,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = QgPalette.GoldBright,
                            contentColor = QgPalette.EmeraldDeep,
                        ),
                    ) {
                        Text(
                            text = "▶ ",
                            modifier = Modifier.clearAndSetSemantics {},
                            fontWeight = FontWeight.Black,
                        )
                        Text(
                            text = stringResource(R.string.garden_map_go_next),
                            fontWeight = FontWeight.Black,
                            fontSize = 16.sp,
                        )
                    }
                }
            }
        }

        OutlinedButton(
            onClick = { mapOpen = true },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            enabled = enabled,
            shape = RoundedCornerShape(50),
            border = BorderStroke(2.dp, QgPalette.EmeraldPrimary),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color.White,
                contentColor = QgPalette.EmeraldDeep,
            ),
        ) {
            Text(
                text = "🗺️ ",
                modifier = Modifier.clearAndSetSemantics {},
            )
            Text(
                text = stringResource(R.string.garden_map_open),
                fontWeight = FontWeight.ExtraBold,
            )
        }
    }

    if (mapOpen) {
        GentleDialog(
            title = stringResource(R.string.garden_map_dialog_title),
            onDismissRequest = { mapOpen = false },
            iconSymbol = "🗺️",
            confirmButton = {
                TextButton(
                    onClick = { mapOpen = false },
                    modifier = Modifier.heightIn(min = 56.dp),
                ) {
                    Text(stringResource(R.string.garden_map_close), fontWeight = FontWeight.Bold)
                }
            },
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp),
            ) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    item {
                        Text(stringResource(R.string.garden_map_basis))
                        if (overview.juzStations.isNotEmpty() || overview.pageStations.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = currentView == GardenMapView.SURAHS,
                                    onClick = { mapView = GardenMapView.SURAHS },
                                    label = { Text(stringResource(R.string.garden_map_view_surahs)) },
                                    enabled = enabled,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp),
                                )
                                if (overview.juzStations.isNotEmpty()) {
                                    FilterChip(
                                        selected = currentView == GardenMapView.JUZ,
                                        onClick = { mapView = GardenMapView.JUZ },
                                        label = { Text(stringResource(R.string.garden_map_view_juz)) },
                                        enabled = enabled,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp),
                                    )
                                }
                                if (overview.pageStations.isNotEmpty()) {
                                    FilterChip(
                                        selected = currentView == GardenMapView.PAGES,
                                        onClick = { mapView = GardenMapView.PAGES },
                                        label = { Text(stringResource(R.string.garden_map_view_pages)) },
                                        enabled = enabled,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (currentView == GardenMapView.SURAHS) {
                        items(overview.stations, key = { "surah:${it.surah}" }) { station ->
                            val sourceName = checkNotNull(catalog.surah(station.surah)).let {
                                if (languageTag == "ar") it.nameAr else it.nameEn
                            }
                            OutlinedButton(
                                onClick = {
                                    mapOpen = false
                                    onJump(station.nextAyah)
                                },
                                shape = RoundedCornerShape(22.dp),
                                border = BorderStroke(2.dp, QgPalette.GoldBorder),
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 76.dp),
                                enabled = enabled,
                            ) {
                                Column(
                                    Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.garden_map_surah_reference,
                                            station.surah,
                                            sourceName,
                                        ),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = QgPalette.EmeraldDeep,
                                    )
                                    Text(
                                        text = stringResource(station.status.label()),
                                        color = QgPalette.GoldDeep,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.garden_map_station_counts,
                                            station.memorizedAyahs,
                                            station.ayahCount,
                                            station.stableAyahs,
                                            station.reviewAyahs,
                                        ),
                                    )
                                    LinearProgressIndicator(
                                        progress = { station.memorizedAyahs.toFloat() / station.ayahCount },
                                        color = QgPalette.EmeraldVibrant,
                                        trackColor = QgPalette.EmeraldMint,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .clearAndSetSemantics { },
                                    )
                                }
                            }
                        }
                    } else {
                        items(
                            items = if (currentView == GardenMapView.JUZ) overview.juzStations else overview.pageStations,
                            key = { "${it.kind}:${it.index}" },
                        ) { station ->
                            OutlinedButton(
                                onClick = {
                                    mapOpen = false
                                    onJump(station.nextAyah)
                                },
                                shape = RoundedCornerShape(22.dp),
                                border = BorderStroke(2.dp, QgPalette.EmeraldBorder),
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 76.dp),
                                enabled = enabled,
                            ) {
                                Column(
                                    Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (station.kind == GardenSectionKind.JUZ) {
                                                R.string.garden_map_juz_reference
                                            } else {
                                                R.string.garden_map_page_reference
                                            },
                                            station.index,
                                        ),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = QgPalette.EmeraldDeep,
                                    )
                                    Text(
                                        text = stringResource(station.status.label()),
                                        color = QgPalette.GoldDeep,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.garden_map_station_counts,
                                            station.memorizedAyahs,
                                            station.ayahCount,
                                            station.stableAyahs,
                                            station.reviewAyahs,
                                        ),
                                    )
                                    LinearProgressIndicator(
                                        progress = { station.memorizedAyahs.toFloat() / station.ayahCount },
                                        color = QgPalette.EmeraldVibrant,
                                        trackColor = QgPalette.EmeraldMint,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .clearAndSetSemantics { },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatPill(
    symbol: String,
    value: String,
    tint: Color,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(tint)
            .border(1.dp, QgPalette.EmeraldBorder, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text = symbol, fontSize = 15.sp)
        Text(
            text = value,
            fontWeight = FontWeight.Black,
            fontSize = 14.sp,
            color = QgPalette.EmeraldDeep,
        )
    }
}

/** Bag contents are a projection of saved, recognized unlock identities, not display-only awards. */
@Composable
fun GardenCollectionPanel(overview: GardenMapOverview, modifier: Modifier = Modifier) {
    GardenCard(
        modifier = modifier,
        tone = GardenCardTone.GOLD,
        iconSymbol = "🎒",
    ) {
        Text(
            text = stringResource(R.string.garden_collection_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.garden_collection_basis),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (overview.inventory.isEmpty()) {
            Text(
                text = stringResource(R.string.garden_collection_empty),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        overview.inventory.forEach { item ->
            RewardCard(
                symbol = item.decoration.glyph(),
                title = stringResource(item.decoration.label()),
                subtitle = stringResource(R.string.garden_collection_earned, item.verifiedAyahThreshold),
                isUnlocked = true,
            )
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

private fun GardenDecoration.glyph(): String = when (this) {
    GardenDecoration.SPROUT -> "🌱"
    GardenDecoration.FLOWER -> "🌷"
    GardenDecoration.TREE -> "🌳"
    GardenDecoration.POND -> "💧"
    GardenDecoration.GATE -> "⛩️"
}

/**
 * Rich, layered 2D Quran Garden World Illustration with sky gradient, sun, clouds, mountains,
 * rolling emerald meadows, winding golden adventure road, turquoise pond, wooden bridge,
 * multi-crown trees, blooming flowers, and an ornate golden Juz archway gate.
 */
@Composable
private fun GardenIllustration(
    decorations: Set<GardenDecoration>,
    selectedDecoration: GardenDecoration?,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(236.dp)
            .shadow(6.dp, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .border(3.dp, Color.White, RoundedCornerShape(24.dp))
            .clearAndSetSemantics { },
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(236.dp)) {
            val w = size.width
            val h = size.height

            // 1. Sky Gradient
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF7DD3FC),
                        Color(0xFFBAE6FD),
                        Color(0xFFE0F2FE),
                        Color(0xFFD1FAE5),
                    ),
                ),
            )

            // 2. Radiant Golden Sun & Clouds
            val sunCenter = Offset(w * 0.16f, h * 0.20f)
            drawCircle(Color(0x44FDE047), radius = 38.dp.toPx(), center = sunCenter)
            drawCircle(Color(0x77FACC15), radius = 26.dp.toPx(), center = sunCenter)
            drawCircle(Color(0xFFFEF08A), radius = 17.dp.toPx(), center = sunCenter)

            // Fluffy clouds
            drawRoundRect(
                color = Color(0xD9FFFFFF),
                topLeft = Offset(w * 0.34f, h * 0.11f),
                size = Size(72.dp.toPx(), 20.dp.toPx()),
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
            )
            drawCircle(Color(0xD9FFFFFF), radius = 14.dp.toPx(), center = Offset(w * 0.34f + 22.dp.toPx(), h * 0.11f + 3.dp.toPx()))
            drawCircle(Color(0xD9FFFFFF), radius = 16.dp.toPx(), center = Offset(w * 0.34f + 46.dp.toPx(), h * 0.11f + 2.dp.toPx()))

            // 3. Distant Mountains & Layered Rolling Emerald Hills
            val backHills = Path().apply {
                moveTo(0f, h * 0.56f)
                quadraticTo(w * 0.25f, h * 0.38f, w * 0.52f, h * 0.52f)
                quadraticTo(w * 0.78f, h * 0.36f, w, h * 0.49f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(backHills, color = Color(0xFF6EE7B7))

            val midMeadow = Path().apply {
                moveTo(0f, h * 0.64f)
                quadraticTo(w * 0.32f, h * 0.49f, w * 0.65f, h * 0.62f)
                quadraticTo(w * 0.85f, h * 0.54f, w, h * 0.60f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(midMeadow, color = Color(0xFF34D399))

            val frontMeadow = Path().apply {
                moveTo(0f, h * 0.74f)
                quadraticTo(w * 0.45f, h * 0.64f, w, h * 0.72f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(frontMeadow, color = Color(0xFF10B981))

            // 4. Winding Golden Adventure Path (inspired by ghaarsa's golden road!)
            val roadPath = Path().apply {
                moveTo(w * 0.12f, h * 0.96f)
                cubicTo(
                    w * 0.35f, h * 0.82f,
                    w * 0.30f, h * 0.68f,
                    w * 0.56f, h * 0.64f,
                )
                cubicTo(
                    w * 0.78f, h * 0.60f,
                    w * 0.76f, h * 0.48f,
                    w * 0.89f, h * 0.44f,
                )
            }
            drawPath(
                path = roadPath,
                color = Color(0xFFD4AF37),
                style = Stroke(width = 24.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawPath(
                path = roadPath,
                color = Color(0xFFFCD34D),
                style = Stroke(width = 19.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawPath(
                path = roadPath,
                color = Color(0xFFFEF08A),
                style = Stroke(
                    width = 13.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 14f), 0f),
                ),
            )

            // Highlight ring around selected decoration
            val groundY = h * 0.76f
            val highlight = when (selectedDecoration?.takeIf { it in decorations }) {
                GardenDecoration.SPROUT -> Offset(w * 0.18f, groundY - h * 0.06f)
                GardenDecoration.FLOWER -> Offset(w * 0.39f, groundY - h * 0.10f)
                GardenDecoration.TREE -> Offset(w * 0.68f, groundY - h * 0.24f)
                GardenDecoration.POND -> Offset(w * 0.54f, groundY + h * 0.08f)
                GardenDecoration.GATE -> Offset(w * 0.88f, h * 0.36f)
                null -> null
            }
            highlight?.let {
                drawCircle(Color(0x66FEF08A), radius = h * 0.20f, center = it)
                drawCircle(
                    color = Color(0xFFF59E0B),
                    radius = h * 0.20f,
                    center = it,
                    style = Stroke(width = 2.5.dp.toPx()),
                )
            }

            // 5. Sparkling Pond (always softly visible in landscape, vibrant when POND unlocked)
            val pondUnlocked = GardenDecoration.POND in decorations
            val pondTopLeft = Offset(w * 0.42f, groundY + h * 0.01f)
            val pondSize = Size(w * 0.25f, h * 0.15f)
            drawOval(
                brush = Brush.verticalGradient(
                    colors = if (pondUnlocked) {
                        listOf(Color(0xFF67E8F9), Color(0xFF06B6D4), Color(0xFF0E7490))
                    } else {
                        listOf(Color(0x88A5F3FC), Color(0x8822D3EE))
                    },
                ),
                topLeft = pondTopLeft,
                size = pondSize,
            )
            drawOval(
                color = if (pondUnlocked) Color(0xFFFDE68A) else Color(0x886EE7B7),
                topLeft = pondTopLeft,
                size = pondSize,
                style = Stroke(width = 2.5.dp.toPx()),
            )

            // 6. Sprouts (always show 1 base seedling, brighter + twin leaves when SPROUT unlocked)
            val sproutUnlocked = GardenDecoration.SPROUT in decorations
            val sproutX = w * 0.18f
            val sproutBaseY = groundY + h * 0.04f
            drawLine(
                color = Color(0xFF047857),
                start = Offset(sproutX, sproutBaseY),
                end = Offset(sproutX, sproutBaseY - h * 0.16f),
                strokeWidth = 3.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawOval(
                color = if (sproutUnlocked) Color(0xFF10B981) else Color(0xFF6EE7B7),
                topLeft = Offset(sproutX - 16.dp.toPx(), sproutBaseY - h * 0.15f),
                size = Size(16.dp.toPx(), 10.dp.toPx()),
            )
            drawOval(
                color = if (sproutUnlocked) Color(0xFF34D399) else Color(0xFFA7F3D0),
                topLeft = Offset(sproutX, sproutBaseY - h * 0.18f),
                size = Size(16.dp.toPx(), 10.dp.toPx()),
            )

            // 7. Blooming Flowers
            val flowerUnlocked = GardenDecoration.FLOWER in decorations
            val flowerCenters = if (flowerUnlocked) {
                listOf(
                    Triple(Offset(w * 0.36f, groundY - h * 0.12f), Color(0xFFF43F5E), Color(0xFFFEF08A)),
                    Triple(Offset(w * 0.43f, groundY - h * 0.08f), Color(0xFFA855F7), Color(0xFFFEF08A)),
                )
            } else {
                listOf(
                    Triple(Offset(w * 0.38f, groundY - h * 0.09f), Color(0x99F43F5E), Color(0x99FEF08A)),
                )
            }
            flowerCenters.forEach { (center, petalColor, coreColor) ->
                drawLine(
                    color = Color(0xFF047857),
                    start = Offset(center.x, groundY + 4.dp.toPx()),
                    end = center,
                    strokeWidth = 3.dp.toPx(),
                )
                val petalDist = 7.dp.toPx()
                listOf(
                    Offset(-petalDist, 0f),
                    Offset(petalDist, 0f),
                    Offset(0f, -petalDist),
                    Offset(0f, petalDist),
                ).forEach { delta ->
                    drawCircle(petalColor, radius = 6.dp.toPx(), center = center + delta)
                }
                drawCircle(coreColor, radius = 4.5.dp.toPx(), center = center)
            }

            // 8. Multi-Crown Quran Garden Tree (inspired by Oa in ghaarsa!)
            val treeUnlocked = GardenDecoration.TREE in decorations
            val treeX = w * 0.68f
            val treeBaseY = groundY - h * 0.04f
            // Trunk
            drawRoundRect(
                color = Color(0xFF92400E),
                topLeft = Offset(treeX - 6.dp.toPx(), treeBaseY - h * 0.28f),
                size = Size(12.dp.toPx(), h * 0.28f),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
            // Foliage crowns
            val foliageMain = if (treeUnlocked) Color(0xFF059669) else Color(0xAA10B981)
            val foliageLight = if (treeUnlocked) Color(0xFF34D399) else Color(0xAA6EE7B7)
            drawCircle(foliageMain, radius = 24.dp.toPx(), center = Offset(treeX, treeBaseY - h * 0.32f))
            drawCircle(foliageLight, radius = 18.dp.toPx(), center = Offset(treeX - 14.dp.toPx(), treeBaseY - h * 0.27f))
            drawCircle(foliageLight, radius = 18.dp.toPx(), center = Offset(treeX + 14.dp.toPx(), treeBaseY - h * 0.27f))
            drawCircle(Color(0xFFA7F3D0), radius = 13.dp.toPx(), center = Offset(treeX, treeBaseY - h * 0.38f))
            if (treeUnlocked) {
                // Golden fruits/blossoms on tree
                drawCircle(Color(0xFFFBBF24), radius = 3.5.dp.toPx(), center = Offset(treeX - 8.dp.toPx(), treeBaseY - h * 0.33f))
                drawCircle(Color(0xFFFBBF24), radius = 3.5.dp.toPx(), center = Offset(treeX + 9.dp.toPx(), treeBaseY - h * 0.29f))
                drawCircle(Color(0xFFF43F5E), radius = 3.5.dp.toPx(), center = Offset(treeX + 2.dp.toPx(), treeBaseY - h * 0.39f))
            }

            // 9. Ornate Golden Juz Archway Gate (inspired by qp in ghaarsa!)
            val gateUnlocked = GardenDecoration.GATE in decorations
            val gateCenterX = w * 0.88f
            val gateBottomY = h * 0.48f
            val gateW = 46.dp.toPx()
            val gateH = 42.dp.toPx()
            drawRoundRect(
                color = if (gateUnlocked) Color(0xFFF59E0B) else Color(0xBBD97706),
                topLeft = Offset(gateCenterX - gateW / 2f, gateBottomY - gateH),
                size = Size(gateW, gateH),
                cornerRadius = CornerRadius(22.dp.toPx(), 22.dp.toPx()),
            )
            drawRoundRect(
                color = if (gateUnlocked) Color(0xFFFEF3C7) else Color(0xFF065F46),
                topLeft = Offset(gateCenterX - gateW * 0.30f, gateBottomY - gateH * 0.72f),
                size = Size(gateW * 0.60f, gateH * 0.72f),
                cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
            )
            // Hanging lantern in archway
            if (gateUnlocked) {
                drawCircle(
                    color = Color(0xFFFBBF24),
                    radius = 5.dp.toPx(),
                    center = Offset(gateCenterX, gateBottomY - gateH * 0.48f),
                )
            }
        }
    }
}
