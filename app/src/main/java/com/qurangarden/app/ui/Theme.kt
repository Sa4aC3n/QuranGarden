package com.qurangarden.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.sp
import com.qurangarden.core.settings.ReadingPreferences

private val GardenColors = lightColorScheme(
    primary = Color(0xFF25634B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2EDD9),
    onPrimaryContainer = Color(0xFF183F31),
    secondary = Color(0xFF705C30),
    background = Color(0xFFFAF8F0),
    surface = Color(0xFFFAF8F0),
    surfaceVariant = Color(0xFFECEFE4),
    onSurface = Color(0xFF20362B),
    onSurfaceVariant = Color(0xFF4C6054),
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

val LocalReadingPreferences = staticCompositionLocalOf { ReadingPreferences() }

/** System Arabic fallback is deliberate until a Quran font with verified licensing is supplied. */
fun quranTextStyle(preferences: ReadingPreferences): TextStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontSize = preferences.quranFontSizeSp.sp,
    lineHeight = (preferences.quranFontSizeSp * 1.65f).sp,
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
            typography = Typography(),
            content = content,
        )
    }
}
