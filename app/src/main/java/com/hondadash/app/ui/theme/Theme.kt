package com.hondadash.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 深色沿用 iOS HondaDash 的深海军蓝 + 浅蓝强调色；浅色对应柔和浅蓝白。
private val Light = lightColorScheme(
    primary = Color(0xFF3866F2),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FF),
    onPrimaryContainer = Color(0xFF162A66),
    background = Color(0xFFE8F0FF),
    onBackground = Color(0xFF141C33),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141C33),
    surfaceVariant = Color(0xFFF1F5FF),
    onSurfaceVariant = Color(0xFF57668A),
    outline = Color(0xFFB8C6E2),
    outlineVariant = Color(0xFFD6E0F5),
    secondary = Color(0xFF294294),
    onSecondary = Color.White,
    tertiary = Color(0xFF2652E0),
    onTertiary = Color.White,
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9EBFFF),
    onPrimary = Color(0xFF0D1738),
    primaryContainer = Color(0xFF263C72),
    onPrimaryContainer = Color(0xFFD4E3FF),
    background = Color(0xFF0E1320),
    onBackground = Color(0xFFFAFCFF),
    surface = Color(0xFF252A34),
    onSurface = Color(0xFFF7FAFF),
    surfaceVariant = Color(0xFF1E2431),
    onSurfaceVariant = Color(0xFFBCC4D4),
    outline = Color(0xFF3A4359),
    outlineVariant = Color(0xFF2A3245),
    secondary = Color(0xFF739EFF),
    onSecondary = Color(0xFF0D1738),
    tertiary = Color(0xFFD4E3FF),
    onTertiary = Color(0xFF0D1738),
)

@Composable
fun HondaDashTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = Typography,
        content = content,
    )
}
