package com.vectora.ai.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = VectoraTealDark,
    onPrimary = Color.White,
    primaryContainer = VectoraTealLight,
    onPrimaryContainer = Color(0xFF042F2E),
    secondary = Color(0xFF4A635F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCE8E2),
    onSecondaryContainer = Color(0xFF05201C),
    tertiary = VectoraAmber,
    tertiaryContainer = VectoraAmberContainer,
    onTertiaryContainer = Color(0xFF451A03),
    background = Color(0xFFF6FAF9),
    onBackground = VectoraSlate900,
    surface = Color(0xFFF6FAF9),
    onSurface = VectoraSlate900,
    surfaceVariant = Color(0xFFE3ECEA),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFEDF4F2),
    surfaceContainerHigh = Color(0xFFE7F0EE),
    surfaceContainerHighest = Color(0xFFE1EBE9),
    outline = Color(0xFF94A3B8),
    outlineVariant = VectoraSlate200,
    error = VectoraRose,
    errorContainer = VectoraRoseContainer,
    onErrorContainer = Color(0xFF881337)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/** Light only for now: several screens still use fixed slate text colours. */
@Composable
fun VectoraAITheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColorScheme,
        typography = Typography,
        shapes = AppShapes,
        content = content
    )
}
