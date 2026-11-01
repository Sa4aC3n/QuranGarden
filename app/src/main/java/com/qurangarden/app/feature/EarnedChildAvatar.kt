package com.qurangarden.app.feature

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qurangarden.app.R
import com.qurangarden.app.ui.QgPalette
import com.qurangarden.core.learning.GardenCustomizationView
import com.qurangarden.core.learning.GardenDecoration
import com.qurangarden.core.model.ChildId

/** The same child-private earned choice decorates the garden and this rich hero avatar medallion. */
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
    val description = if (accessory == null) {
        avatarDescription
    } else {
        stringResource(
            R.string.earned_avatar_description,
            avatarDescription,
            stringResource(accessory.customizationLabel()),
        )
    }

    Box(
        modifier = modifier
            .clearAndSetSemantics { contentDescription = description }
            .defaultMinSize(minWidth = 128.dp, minHeight = 128.dp)
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Luminous Hero Pedestal & Aura Ring
        Box(
            modifier = Modifier
                .size(116.dp)
                .shadow(10.dp, RoundedCornerShape(32.dp))
                .clip(RoundedCornerShape(32.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFE0F2FE),
                            Color(0xFFD1FAE5),
                            Color(0xFFFEF3C7),
                        ),
                    ),
                )
                .border(
                    width = 3.dp,
                    brush = Brush.linearGradient(
                        colors = if (accessory != null) {
                            listOf(QgPalette.GoldSun, QgPalette.EmeraldVibrant, QgPalette.GoldBright)
                        } else {
                            listOf(QgPalette.EmeraldBorder, QgPalette.GoldBorder)
                        },
                    ),
                    shape = RoundedCornerShape(32.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // Soft inner sun halo
                drawCircle(
                    color = Color(0x55FFFBEB),
                    radius = w * 0.36f,
                    center = Offset(w * 0.5f, h * 0.44f),
                )
                drawCircle(
                    color = Color(0x6634D399),
                    radius = w * 0.39f,
                    center = Offset(w * 0.5f, h * 0.44f),
                    style = Stroke(width = 2.dp.toPx()),
                )
                // Meadow ground arc at bottom of pedestal
                drawCircle(
                    color = Color(0x5510B981),
                    radius = w * 0.55f,
                    center = Offset(w * 0.5f, h * 1.12f),
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(text = avatar.glyph, fontSize = 52.sp)
            }
        }

        // Crown / Star Halo at top-right corner
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = (-2).dp, y = (-2).dp)
                .size(34.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(QgPalette.GoldBright)
                .border(2.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "👑", fontSize = 16.sp)
        }

        // Equipped Garden Companion / Accessory Badge at bottom-start
        if (accessory != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(40.dp)
                    .shadow(6.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(2.5.dp, QgPalette.EmeraldPrimary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = accessory.avatarBadgeGlyph(), fontSize = 22.sp)
            }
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
