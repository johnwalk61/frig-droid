package com.walkerware.frigdroid.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8EC5FF),
    onPrimary = Color(0xFF0B2239),
    secondary = Color(0xFFFFC93C),
    background = Color(0xFF0F141A),
    surface = Color(0xFF171F28),
    surfaceVariant = Color(0xFF232E3A),
    onBackground = Color(0xFFE6EDF3),
    onSurface = Color(0xFFE6EDF3),
    onSurfaceVariant = Color(0xFFA9BAC9),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF2F6FBE),
    onPrimary = Color.White,
    secondary = Color(0xFFB07E00),
    background = Color(0xFFF4F7FA),
    surface = Color.White,
    surfaceVariant = Color(0xFFE3EAF1),
    onBackground = Color(0xFF16232F),
    onSurface = Color(0xFF16232F),
    onSurfaceVariant = Color(0xFF53687A),
)

@Composable
fun FrigDroidTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(colorScheme = scheme, content = content)
}
