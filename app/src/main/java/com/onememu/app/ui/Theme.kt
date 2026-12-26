package com.onememu.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val OneMEmuColors = darkColorScheme(
    primary = Color(0xFFBFF736),
    onPrimary = Color(0xFF090820),
    primaryContainer = Color(0xFF33420F),
    onPrimaryContainer = Color(0xFFEDFFB8),
    secondary = Color(0xFFD7FF70),
    secondaryContainer = Color(0xFF26310F),
    background = Color(0xFF090820),
    onBackground = Color(0xFFF2F4FA),
    surface = Color(0xFF121429),
    onSurface = Color(0xFFF2F4FA),
    surfaceVariant = Color(0xFF1C2138),
    onSurfaceVariant = Color(0xFFC2C9D8),
    outlineVariant = Color(0xFF3A4552)
)

@Composable
fun OneMEmuTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = OneMEmuColors, content = content)
}
