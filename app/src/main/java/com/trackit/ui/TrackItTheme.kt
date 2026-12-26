package com.trackit.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF3DDC84),
    secondary = Color(0xFFB388FF),
    background = Color(0xFF0B0B0F),
    surface = Color(0xFF14141A),
    surfaceVariant = Color(0xFF1E1E27),
    onBackground = Color.White,
    onSurface = Color.White,
    onSurfaceVariant = Color(0xFFB8B8C4)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF00897B),
    secondary = Color(0xFF5C6BC0),
    background = Color(0xFFF7F7FA),
    surface = Color.White,
    surfaceVariant = Color(0xFFEDEDF2),
    onBackground = Color(0xFF111114),
    onSurface = Color(0xFF111114),
    onSurfaceVariant = Color(0xFF5C5C66)
)

@Composable
fun TrackItTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
