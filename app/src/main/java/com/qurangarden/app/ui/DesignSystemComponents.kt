package com.qurangarden.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class GardenCardTone {
    EMERALD,
    GOLD,
    SKY,
    VIOLET,
    ROSE,
    CREAM,
}

/**
 * Full-screen atmospheric backdrop with living sky, glowing sun/moon, drifting clouds,
 * floating fireflies/sparkles, and layered emerald hills at the horizon.
 */
@Composable
fun LivingGardenBackdrop(
    isEvening: Boolean = false,
    reducedMotion: Boolean = false,
    highContrast: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (highContrast) {
        Box(modifier = modifier.fillMaxSize().background(Color.White)) {
            content()
        }
        return
    }

    val transition = rememberInfiniteTransition(label = "gardenSky")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (reducedMotion) 60000 else 14000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skyDrift",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (reducedMotion) 60000 else 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skyPulse",
    )

    val skyBrush = if (isEvening) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF0F2942),
                Color(0xFF154360),
                Color(0xFF115E59),
                Color(0xFFECFDF5),
            ),
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF7DD3FC),
                Color(0xFFBAE6FD),
                Color(0xFFE0F2FE),
                Color(0xFFECFDF5),
            ),
        )
    }

    Box(modifier = modifier.fillMaxSize().background(skyBrush)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clearAndSetSemantics {},
        ) {
            val w = size.width
            val h = size.height

            // Sun or Crescent Moon in top corner
            val celestialCenter = Offset(w * 0.85f, h * 0.08f)
            if (isEvening) {
                drawCircle(
                    color = Color(0x33FDE68A),
                    radius = 58.dp.toPx() * pulse,
                    center = celestialCenter,
                )
                drawCircle(
                    color = Color(0xFFFEF08A),
                    radius = 28.dp.toPx(),
                    center = celestialCenter,
                )
                drawCircle(
                    color = Color(0xFF0F2942),
                    radius = 23.dp.toPx(),
                    center = Offset(celestialCenter.x - 10.dp.toPx(), celestialCenter.y - 6.dp.toPx()),
                )
                // Twinkling stars
                val starCoords = listOf(
                    0.12f to 0.05f,
                    0.28f to 0.09f,
                    0.46f to 0.04f,
                    0.64f to 0.11f,
                    0.19f to 0.15f,
                    0.54f to 0.16f,
                    0.75f to 0.06f,
                )
                starCoords.forEachIndexed { idx, (sx, sy) ->
                    val r = (if (idx % 2 == 0) 3.dp else 2.dp).toPx() * pulse
                    drawCircle(
                        color = Color(0xCCFEF9C3),
                        radius = r,
                        center = Offset(w * sx, h * sy),
                    )
                }
            } else {
                drawCircle(
                    color = Color(0x38FDE047),
                    radius = 74.dp.toPx() * pulse,
                    center = celestialCenter,
                )
                drawCircle(
                    color = Color(0x55FACC15),
                    radius = 50.dp.toPx() * pulse,
                    center = celestialCenter,
                )
                drawCircle(
                    color = Color(0xFFFEF08A),
                    radius = 32.dp.toPx(),
                    center = celestialCenter,
                )
            }

            // Soft drifting clouds
            val cloudOffset = if (reducedMotion) 0f else (drift - 0.5f) * 28.dp.toPx()
            val cloudColor = if (isEvening) Color(0x30E0F2FE) else Color(0xB8FFFFFF)
            drawRoundRect(
                color = cloudColor,
                topLeft = Offset(w * 0.08f + cloudOffset, h * 0.06f),
                size = Size(110.dp.toPx(), 34.dp.toPx()),
                cornerRadius = CornerRadius(20.dp.toPx(), 20.dp.toPx()),
            )
            drawCircle(
                color = cloudColor,
                radius = 22.dp.toPx(),
                center = Offset(w * 0.08f + cloudOffset + 34.dp.toPx(), h * 0.06f + 6.dp.toPx()),
            )
            drawCircle(
                color = cloudColor,
                radius = 26.dp.toPx(),
                center = Offset(w * 0.08f + cloudOffset + 68.dp.toPx(), h * 0.06f + 4.dp.toPx()),
            )

            drawRoundRect(
                color = cloudColor,
                topLeft = Offset(w * 0.48f - cloudOffset, h * 0.11f),
                size = Size(92.dp.toPx(), 28.dp.toPx()),
                cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
            )

            // Distant rolling emerald hills at bottom
            val backHill = Path().apply {
                moveTo(0f, h * 0.86f)
                quadraticTo(w * 0.25f, h * 0.78f, w * 0.55f, h * 0.85f)
                quadraticTo(w * 0.82f, h * 0.91f, w, h * 0.82f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                path = backHill,
                color = if (isEvening) Color(0x33059669) else Color(0x3834D399),
            )

            val frontHill = Path().apply {
                moveTo(0f, h * 0.91f)
                quadraticTo(w * 0.35f, h * 0.84f, w * 0.7f, h * 0.90f)
                quadraticTo(w * 0.9f, h * 0.93f, w, h * 0.88f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                path = frontHill,
                color = if (isEvening) Color(0x4410B981) else Color(0x4D6EE7B7),
            )
        }
        content()
    }
}

/**
 * Decorative emoji/icon badge that is invisible to screen readers & test text matchers
 * so automated tests and TalkBack only read the official localized string resources.
 */
@Composable
fun DecorativeBadge(
    symbol: String,
    backgroundColor: Color = QgPalette.EmeraldMint,
    borderColor: Color = QgPalette.EmeraldBorder,
    size: Dp = 42.dp,
    fontSizeSp: Int = 20,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(backgroundColor)
            .border(2.dp, borderColor, CircleShape)
            .clearAndSetSemantics {},
    ) {
        Text(
            text = symbol,
            fontSize = fontSizeSp.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * SPEC-KIT Section 23.2: GardenCard — tactile 3D-inspired rounded card with soft header tint,
 * bottom accent lip border, and optional decorative icon badge.
 */
@Composable
fun GardenCard(
    modifier: Modifier = Modifier,
    tone: GardenCardTone = GardenCardTone.CREAM,
    iconSymbol: String? = null,
    title: String? = null,
    subtitle: String? = null,
    headerTrailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val highContrast = LocalReadingPreferences.current.highContrast
    val (bgColor, borderColor, badgeBg, titleColor) = when {
        highContrast -> listOf(Color.White, Color.Black, Color(0xFFECECEC), Color.Black)
        tone == GardenCardTone.EMERALD -> listOf(
            Color(0xFFF4FBF7),
            QgPalette.EmeraldBorder,
            QgPalette.EmeraldMint,
            QgPalette.EmeraldDeep,
        )
        tone == GardenCardTone.GOLD -> listOf(
            Color(0xFFFFFDF4),
            QgPalette.GoldBorder,
            QgPalette.GoldSoft,
            QgPalette.GoldDeep,
        )
        tone == GardenCardTone.SKY -> listOf(
            Color(0xFFF5FBFF),
            QgPalette.SkyBorder,
            QgPalette.SkyMid,
            Color(0xFF0C4A6E),
        )
        tone == GardenCardTone.VIOLET -> listOf(
            Color(0xFFFAF8FF),
            QgPalette.VioletBorder,
            QgPalette.VioletSoft,
            Color(0xFF4C1D95),
        )
        tone == GardenCardTone.ROSE -> listOf(
            Color(0xFFFFF8F9),
            QgPalette.RoseBorder,
            QgPalette.RoseSoft,
            Color(0xFF881337),
        )
        else -> listOf(
            Color(0xFFFFFFFF),
            Color(0xFFD1E7DD),
            QgPalette.EmeraldSoft,
            QgPalette.EmeraldDeep,
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (highContrast) 0.dp else 6.dp,
                shape = RoundedCornerShape(28.dp),
                ambientColor = borderColor,
                spotColor = borderColor,
            ),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = bgColor),
        border = BorderStroke(if (highContrast) 2.dp else 2.5.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (title != null || iconSymbol != null || headerTrailing != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (iconSymbol != null) {
                        DecorativeBadge(
                            symbol = iconSymbol,
                            backgroundColor = badgeBg,
                            borderColor = borderColor,
                            size = 44.dp,
                            fontSizeSp = 21,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        if (title != null) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = titleColor,
                            )
                        }
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = QgPalette.SlateMuted,
                            )
                        }
                    }
                    if (headerTrailing != null) {
                        headerTrailing()
                    }
                }
            }
            content()
        }
    }
}

/**
 * SPEC-KIT Section 23.2: ProgressRing — circular animated ring displaying mastery or step completion.
 */
@Composable
fun ProgressRing(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    strokeWidth: Dp = 7.dp,
    centerSymbol: String = "🌟",
    activeColor: Color = QgPalette.EmeraldVibrant,
    trackColor: Color = QgPalette.EmeraldMint,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 500),
        label = "ringProgress",
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clearAndSetSemantics {},
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(activeColor, QgPalette.GoldBright, activeColor),
                ),
                startAngle = -90f,
                sweepAngle = 360f * animatedProgress,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = centerSymbol, fontSize = 16.sp)
            Text(
                text = "${(clamped * 100).toInt()}%",
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                color = QgPalette.EmeraldDeep,
            )
        }
    }
}

/**
 * SPEC-KIT Section 23.2: SurahStation — tactile 3D-inspired station pill with an ornate
 * octagonal Islamic star medallion, Surah title, and ayah count pill.
 */
@Composable
fun SurahStation(
    surahNumber: Int,
    label: String,
    ayahCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isFeatured: Boolean = false,
) {
    val highContrast = LocalReadingPreferences.current.highContrast
    val borderColor = when {
        highContrast -> Color.Black
        isFeatured -> QgPalette.GoldSun
        else -> QgPalette.EmeraldBorder
    }
    val containerColor = when {
        highContrast -> Color.White
        isFeatured -> QgPalette.GoldCream
        else -> Color.White
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (highContrast) 0.dp else 4.dp, RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp),
        color = containerColor,
        border = BorderStroke(if (isFeatured) 2.5.dp else 1.8.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Ornate Islamic Star Medallion (invisible to semantics so button text matches label)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(46.dp)
                    .clearAndSetSemantics {},
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(QgPalette.GoldSoft, Color(0xFFFDE68A)),
                        ),
                        radius = r,
                    )
                    drawCircle(
                        color = QgPalette.GoldPathEdge,
                        radius = r - 2.dp.toPx(),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                    drawCircle(
                        color = QgPalette.EmeraldPrimary,
                        radius = r * 0.72f,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
                Text(
                    text = surahNumber.toString(),
                    fontWeight = FontWeight.Black,
                    fontSize = 14.sp,
                    color = QgPalette.EmeraldDeep,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = QgPalette.EmeraldDeep,
                )
            }

            // Decorative directional arrow pill
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (isFeatured) QgPalette.GoldBright else QgPalette.EmeraldMint)
                    .clearAndSetSemantics {},
            ) {
                Text(
                    text = if (ayahCount <= 10) "🌱" else "📖",
                    fontSize = 16.sp,
                )
            }
        }
    }
}

/**
 * SPEC-KIT Section 23.2: QuranAyahCard — reverent, double-framed illuminated Mushaf showcase card.
 * Never places Quran text under game elements; uses generous line height and clean action pills.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuranAyahCard(
    ayahNumber: Int,
    ayahLineText: String,
    modifier: Modifier = Modifier,
    supportingContent: (@Composable ColumnScope.() -> Unit)? = null,
    actionsContent: @Composable RowScope.() -> Unit,
) {
    val highContrast = LocalReadingPreferences.current.highContrast
    Card(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (highContrast) 0.dp else 8.dp, RoundedCornerShape(30.dp)),
        shape = RoundedCornerShape(30.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (highContrast) Color.White else Color(0xFFFFFEFA),
        ),
        border = BorderStroke(
            width = if (highContrast) 2.5.dp else 3.dp,
            color = if (highContrast) Color.Black else QgPalette.GoldBorder,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
                .border(
                    width = 1.5.dp,
                    color = if (highContrast) Color.Black else QgPalette.EmeraldBorder,
                    shape = RoundedCornerShape(22.dp),
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Top illuminated header bar with decorative medallion
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clearAndSetSemantics {},
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "۞",
                    fontSize = 18.sp,
                    color = QgPalette.GoldSun,
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = QgPalette.EmeraldSoft,
                    border = BorderStroke(1.dp, QgPalette.EmeraldBorder),
                ) {
                    Text(
                        text = "﴿ $ayahNumber ﴾",
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                        fontWeight = FontWeight.Black,
                        fontSize = 14.sp,
                        color = QgPalette.EmeraldDeep,
                    )
                }
                Text(
                    text = "۞",
                    fontSize = 18.sp,
                    color = QgPalette.GoldSun,
                )
            }

            // Main Quranic Verse Text (preserves exact resource string for tests & accessibility)
            Text(
                text = ayahLineText,
                style = LocalQuranTypography.current,
                color = if (highContrast) Color.Black else QgPalette.SlateInk,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp, horizontal = 4.dp),
            )

            if (supportingContent != null) {
                supportingContent()
            }

            // Compact responsive pill action bar
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = actionsContent,
            )
        }
    }
}

/**
 * Interactive Adventure Bridge Progress Track inspired by ghaarsa's Meanings Bridge!
 * Shows stepping stones 1 -> 2 -> 3 -> ... with checkmarks and a glowing active stone.
 */
@Composable
fun AdventureBridgeTrack(
    totalSteps: Int,
    completedSteps: Int,
    activeStepIndex: Int,
    modifier: Modifier = Modifier,
) {
    if (totalSteps <= 0) return
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics {},
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFFF0FDF4),
        border = BorderStroke(1.5.dp, QgPalette.EmeraldBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (idx in 0 until totalSteps) {
                val isDone = idx < completedSteps
                val isCurrent = idx == activeStepIndex && !isDone
                val bgColor = when {
                    isDone -> QgPalette.EmeraldVibrant
                    isCurrent -> QgPalette.GoldBright
                    else -> Color.White
                }
                val borderCol = when {
                    isDone -> QgPalette.EmeraldPrimary
                    isCurrent -> QgPalette.GoldSun
                    else -> Color(0xFFCBD5E1)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (isCurrent) 34.dp else 28.dp)
                        .clip(CircleShape)
                        .background(bgColor)
                        .border(2.dp, borderCol, CircleShape),
                ) {
                    Text(
                        text = if (isDone) "✓" else "${idx + 1}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        color = if (isDone) Color.White else QgPalette.EmeraldDeep,
                    )
                }
                if (idx < totalSteps - 1) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (isDone) QgPalette.EmeraldVibrant else Color(0xFFDCFCE7)),
                    )
                }
            }
        }
    }
}

/**
 * SPEC-KIT Section 23.2: JourneyStepCard — tactile stepping-stone card for Morning & Evening Journeys.
 */
@Composable
fun JourneyStepCard(
    stepIndex: Int,
    isCompleted: Boolean,
    stepIcon: String,
    titleText: String,
    detailText: String? = null,
    modifier: Modifier = Modifier,
    actions: @Composable ColumnScope.() -> Unit,
) {
    val highContrast = LocalReadingPreferences.current.highContrast
    val bgColor = when {
        highContrast -> Color.White
        isCompleted -> Color(0xFFECFDF5)
        else -> Color(0xFFFFFDF5)
    }
    val borderColor = when {
        highContrast -> Color.Black
        isCompleted -> QgPalette.EmeraldVibrant
        else -> QgPalette.GoldBorder
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (highContrast) 0.dp else 3.dp, RoundedCornerShape(22.dp)),
        shape = RoundedCornerShape(22.dp),
        color = bgColor,
        border = BorderStroke(2.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DecorativeBadge(
                    symbol = if (isCompleted) "✓" else stepIcon,
                    backgroundColor = if (isCompleted) QgPalette.EmeraldMint else QgPalette.GoldSoft,
                    borderColor = borderColor,
                    size = 38.dp,
                    fontSizeSp = 18,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = QgPalette.EmeraldDeep,
                    )
                    if (detailText != null) {
                        Text(
                            text = detailText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = QgPalette.SlateMuted,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isCompleted) QgPalette.EmeraldMint else QgPalette.GoldSoft)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .clearAndSetSemantics {},
                ) {
                    Text(
                        text = if (isCompleted) "⭐" else "#${stepIndex + 1}",
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        color = QgPalette.EmeraldDeep,
                    )
                }
            }
            actions()
        }
    }
}

/**
 * SPEC-KIT Section 23.2: RecallReveal — shimmering veil card for hidden recall stages.
 */
@Composable
fun RecallReveal(
    revealed: Boolean,
    hiddenPromptText: String,
    revealedAyahText: String,
    revealButtonLabel: String,
    onReveal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = if (revealed) Color(0xFFECFDF5) else Color(0xFFFFFBEB),
        border = BorderStroke(
            2.5.dp,
            if (revealed) QgPalette.EmeraldVibrant else QgPalette.GoldSun,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DecorativeBadge(
                symbol = if (revealed) "🌟" else "🫣",
                backgroundColor = if (revealed) QgPalette.EmeraldMint else QgPalette.GoldSoft,
                borderColor = if (revealed) QgPalette.EmeraldBorder else QgPalette.GoldBorder,
                size = 54.dp,
                fontSizeSp = 26,
            )
            if (!revealed) {
                Text(
                    text = hiddenPromptText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = QgPalette.GoldDeep,
                )
                Button(
                    onClick = onReveal,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = QgPalette.EmeraldPrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(text = revealButtonLabel, fontWeight = FontWeight.ExtraBold)
                }
            } else {
                Text(
                    text = revealedAyahText,
                    style = LocalQuranTypography.current,
                    textAlign = TextAlign.Center,
                    color = QgPalette.EmeraldDeep,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * SPEC-KIT Section 23.2: VerifiedSourceBadge — clear pill badge for verified source provenance.
 */
@Composable
fun VerifiedSourceBadge(
    label: String,
    modifier: Modifier = Modifier,
    isVerified: Boolean = true,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (isVerified) QgPalette.EmeraldMint else QgPalette.GoldSoft,
        border = BorderStroke(
            1.5.dp,
            if (isVerified) QgPalette.EmeraldBorder else QgPalette.GoldBorder,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (isVerified) "🌿" else "📖",
                fontSize = 14.sp,
                modifier = Modifier.clearAndSetSemantics {},
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (isVerified) QgPalette.EmeraldDeep else QgPalette.GoldDeep,
            )
        }
    }
}

/**
 * SPEC-KIT Section 23.2: RewardCard — celebratory card for badges, milestones, and gifts.
 */
@Composable
fun RewardCard(
    symbol: String,
    title: String,
    subtitle: String? = null,
    isUnlocked: Boolean = true,
    modifier: Modifier = Modifier,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = if (isUnlocked) QgPalette.GoldCream else Color(0xFFF8FAFC),
        border = BorderStroke(
            2.dp,
            if (isUnlocked) QgPalette.GoldBorder else Color(0xFFCBD5E1),
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DecorativeBadge(
                    symbol = symbol,
                    backgroundColor = if (isUnlocked) QgPalette.GoldSoft else Color(0xFFE2E8F0),
                    borderColor = if (isUnlocked) QgPalette.GoldSun else Color(0xFF94A3B8),
                    size = 46.dp,
                    fontSizeSp = 22,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isUnlocked) QgPalette.EmeraldDeep else QgPalette.SlateMuted,
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = QgPalette.SlateMuted,
                        )
                    }
                }
            }
            if (content != null) {
                content()
            }
        }
    }
}

/**
 * SPEC-KIT Section 23.2: ParentMetricCard — clean structured metric card for Parent Dashboard.
 */
@Composable
fun ParentMetricCard(
    iconSymbol: String,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    GardenCard(
        modifier = modifier,
        tone = GardenCardTone.SKY,
        iconSymbol = iconSymbol,
        title = title,
        content = content,
    )
}

/**
 * SPEC-KIT Section 23.2: GentleDialog — child-safe rounded modal dialog.
 */
@Composable
fun GentleDialog(
    title: String,
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    iconSymbol: String = "🌿",
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(32.dp),
        containerColor = QgPalette.CreamSurface,
        icon = {
            DecorativeBadge(
                symbol = iconSymbol,
                backgroundColor = QgPalette.EmeraldMint,
                borderColor = QgPalette.EmeraldBorder,
                size = 52.dp,
                fontSizeSp = 24,
            )
        },
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = QgPalette.EmeraldDeep,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        },
        confirmButton = confirmButton,
        dismissButton = dismissButton,
    )
}

/**
 * Tactile 3D-style pill button for quick child actions.
 */
@Composable
fun TactileActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isPrimary: Boolean = false,
    leadingSymbol: String? = null,
) {
    if (isPrimary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
            shape = RoundedCornerShape(50),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = QgPalette.EmeraldPrimary,
                contentColor = Color.White,
            ),
        ) {
            if (leadingSymbol != null) {
                Text(
                    text = leadingSymbol,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clearAndSetSemantics {},
                )
            }
            Text(text = label, fontWeight = FontWeight.ExtraBold)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.8.dp, QgPalette.EmeraldBorder),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color.White,
                contentColor = QgPalette.EmeraldDeep,
            ),
        ) {
            if (leadingSymbol != null) {
                Text(
                    text = leadingSymbol,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clearAndSetSemantics {},
                )
            }
            Text(text = label, fontWeight = FontWeight.Bold)
        }
    }
}
