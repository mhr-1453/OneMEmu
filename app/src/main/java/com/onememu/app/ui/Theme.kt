package com.onememu.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val OneMEmuColors = darkColorScheme(
    primary = Color(0xFF8B78FF),
    onPrimary = Color.White,
    secondary = Color(0xFF35B5AC),
    background = Color(0xFF0B0E14),
    surface = Color(0xFF141922),
    surfaceVariant = Color(0xFF1E2530),
    onSurfaceVariant = Color(0xFFB8C0CF)
)

@Composable
fun OneMEmuTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = OneMEmuColors, content = content)
}
