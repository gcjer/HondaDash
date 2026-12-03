package com.hondadash.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFFC00000),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE8E8),
    onPrimaryContainer = Color(0xFF5A1010),
    background = Color(0xFFF2F2F7),
    surface = Color.White,
    surfaceVariant = Color(0xFFF0F3F8),
    onSurface = Color(0xFF111828),
    onSurfaceVariant = Color(0xFF5A6273),
    outlineVariant = Color(0xFFE3E5ED),
    secondary = Color(0xFF3E4A5C),
    onSecondary = Color.White,
    tertiary = Color(0xFF2E7D6E),
    onTertiary = Color.White,
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFF8A80),
    onPrimary = Color(0xFF3A0A0A),
    primaryContainer = Color(0xFF4A1414),
    onPrimaryContainer = Color(0xFFFFD9D6),
    background = Color(0xFF101218),
    surface = Color(0xFF1B1E27),
    surfaceVariant = Color(0xFF262B36),
    onSurface = Color(0xFFF1F3FA),
    onSurfaceVariant = Color(0xFFBAC2D4),
    outlineVariant = Color(0xFF303745),
    secondary = Color(0xFFB8C4D8),
    onSecondary = Color(0xFF18202B),
    tertiary = Color(0xFF7BD8C2),
    onTertiary = Color(0xFF00201A),
)

@Composable
fun HondaDashTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = Typography,
        content = content,
    )
}
