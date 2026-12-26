package com.onememu.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val OneMEmuColors = darkColorScheme(
    primary = Color(0xFF9F8CFF),
    onPrimary = Color(0xFF11131A),
    primaryContainer = Color(0xFF302A55),
    onPrimaryContainer = Color(0xFFE6E0FF),
    secondary = Color(0xFF55D6C2),
    secondaryContainer = Color(0xFF123D3A),
    background = Color(0xFF090B12),
    onBackground = Color(0xFFF2F4FA),
    surface = Color(0xFF111722),
    onSurface = Color(0xFFF2F4FA),
    surfaceVariant = Color(0xFF1A2332),
    onSurfaceVariant = Color(0xFFB8C3D6),
    outlineVariant = Color(0xFF334155)
)

@Composable
fun OneMEmuTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = OneMEmuColors, content = content)
}
