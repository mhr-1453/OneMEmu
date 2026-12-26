package com.onememu.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.onememu.app.data.AppTheme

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

private val OneMEmuSwitchColors = darkColorScheme(
    primary = Color(0xFFE60012),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF7A0010),
    onPrimaryContainer = Color(0xFFFFD9DE),
    secondary = Color(0xFF00A8E8),
    onSecondary = Color(0xFF00131C),
    secondaryContainer = Color(0xFF073B52),
    onSecondaryContainer = Color(0xFFC8F1FF),
    background = Color(0xFF2B2B2B),
    onBackground = Color(0xFFF4F7FB),
    surface = Color(0xFF2B2B2B),
    onSurface = Color(0xFFF4F7FB),
    surfaceVariant = Color(0xFF3A3A3A),
    onSurfaceVariant = Color(0xFFB5B5B5),
    outlineVariant = Color(0xFF3A4350)
)

@Composable
fun OneMEmuTheme(
    theme: AppTheme = AppTheme.ONEMEMU,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (theme == AppTheme.SWITCH) OneMEmuSwitchColors else OneMEmuColors,
        content = content
    )
}
