package com.qurangarden.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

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

@Composable
fun QuranGardenTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = GardenColors, typography = Typography(), content = content)
}
