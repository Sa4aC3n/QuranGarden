package com.qurangarden.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qurangarden.core.settings.ReadingPreferences

/**
 * Luminous Quran Garden Palette — vibrant child-first design tokens inspired by
 * modern interactive learning worlds while maintaining reverent framing for Quranic text.
 */
object QgPalette {
    val EmeraldPrimary = Color(0xFF059669)
    val EmeraldVibrant = Color(0xFF10B981)
    val EmeraldDeep = Color(0xFF064E3B)
    val EmeraldDark = Color(0xFF065F46)
    val EmeraldMint = Color(0xFFD1FAE5)
    val EmeraldSoft = Color(0xFFECFDF5)
    val EmeraldBorder = Color(0xFF6EE7B7)

    val GoldSun = Color(0xFFF59E0B)
    val GoldBright = Color(0xFFFBBF24)
    val GoldBorder = Color(0xFFFCD34D)
    val GoldSoft = Color(0xFFFEF3C7)
    val GoldCream = Color(0xFFFFFBEB)
    val GoldDeep = Color(0xFF92400E)
    val GoldPathEdge = Color(0xFFD4AF37)

    val SkyTop = Color(0xFF7DD3FC)
    val SkyMid = Color(0xFFE0F2FE)
    val SkyBottom = Color(0xFFF0FDF4)
    val SkyAccent = Color(0xFF0284C7)
    val SkySoft = Color(0xFFF0F9FF)
    val SkyBorder = Color(0xFFBAE6FD)

    val NightSkyTop = Color(0xFF0F172A)
    val NightSkyMid = Color(0xFF1E3A5F)
    val NightSkyBottom = Color(0xFF134E4A)

    val WaterTurquoise = Color(0xFF06B6D4)
    val WaterDeep = Color(0xFF0E7490)
    val WaterFoam = Color(0xFFCFFAFE)

    val VioletMagic = Color(0xFF7C3AED)
    val VioletSoft = Color(0xFFF5F3FF)
    val VioletBorder = Color(0xFFDDD6FE)

    val RoseBlossom = Color(0xFFF43F5E)
    val RoseSoft = Color(0xFFFFF1F2)
    val RoseBorder = Color(0xFFFECDD3)

    val WoodWarm = Color(0xFFB45309)
    val WoodLight = Color(0xFFFDE68A)
    val CardWhite = Color(0xFFFFFFFF)
    val CreamSurface = Color(0xFFFFFDF7)
    val SlateInk = Color(0xFF0F172A)
    val SlateMuted = Color(0xFF475569)
}

private val GardenColors = lightColorScheme(
    primary = QgPalette.EmeraldPrimary,
    onPrimary = Color.White,
    primaryContainer = QgPalette.EmeraldMint,
    onPrimaryContainer = QgPalette.EmeraldDeep,
    secondary = QgPalette.GoldDeep,
    onSecondary = Color.White,
    secondaryContainer = QgPalette.GoldSoft,
    onSecondaryContainer = QgPalette.GoldDeep,
    tertiary = QgPalette.SkyAccent,
    onTertiary = Color.White,
    tertiaryContainer = QgPalette.SkyMid,
    onTertiaryContainer = Color(0xFF075985),
    background = QgPalette.CreamSurface,
    onBackground = QgPalette.EmeraldDeep,
    surface = QgPalette.CardWhite,
    onSurface = QgPalette.SlateInk,
    surfaceVariant = QgPalette.EmeraldSoft,
    onSurfaceVariant = QgPalette.EmeraldDark,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = QgPalette.CreamSurface,
    surfaceContainer = QgPalette.EmeraldSoft,
    surfaceContainerHigh = QgPalette.GoldCream,
    surfaceContainerHighest = QgPalette.EmeraldMint,
    outline = QgPalette.EmeraldBorder,
    outlineVariant = Color(0xFFCBD5E1),
)

/** Dark text, strong outlines and clear controls; state remains labelled in words. */
private val HighContrastGardenColors = lightColorScheme(
    primary = Color(0xFF084D2B),
    onPrimary = Color.White,
    primaryContainer = Color.White,
    onPrimaryContainer = Color.Black,
    secondary = Color.Black,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFECECEC),
    onSecondaryContainer = Color.Black,
    tertiary = Color.Black,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFECECEC),
    onTertiaryContainer = Color.Black,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color.White,
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFECECEC),
    onSurfaceVariant = Color.Black,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF5F5F5),
    surfaceContainerHighest = Color(0xFFECECEC),
    outline = Color.Black,
    outlineVariant = Color(0xFF565656),
    inverseSurface = Color.Black,
    inverseOnSurface = Color.White,
    inversePrimary = Color(0xFF99E4B7),
    error = Color(0xFFB00020),
    onError = Color.White,
    errorContainer = Color.White,
    onErrorContainer = Color(0xFFB00020),
)

private val GardenShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

private val GardenTypography = Typography(
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Black,
        fontSize = 30.sp,
        lineHeight = 38.sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 19.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 23.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
)

val LocalReadingPreferences = staticCompositionLocalOf { ReadingPreferences() }

/** System Arabic fallback is deliberate until a Quran font with verified licensing is supplied. */
fun quranTextStyle(preferences: ReadingPreferences): TextStyle = TextStyle(
    fontFamily = FontFamily.Serif,
    fontWeight = FontWeight.Bold,
    fontSize = preferences.quranFontSizeSp.sp,
    lineHeight = (preferences.quranFontSizeSp * 1.85f).sp,
    textDirection = TextDirection.Rtl,
)

val LocalQuranTypography = staticCompositionLocalOf { quranTextStyle(ReadingPreferences()) }

@Composable
fun QuranGardenTheme(
    readingPreferences: ReadingPreferences = ReadingPreferences(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalReadingPreferences provides readingPreferences,
        LocalQuranTypography provides quranTextStyle(readingPreferences),
    ) {
        MaterialTheme(
            colorScheme = if (readingPreferences.highContrast) HighContrastGardenColors else GardenColors,
            shapes = GardenShapes,
            typography = GardenTypography,
            content = content,
        )
    }
}
