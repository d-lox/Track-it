package com.trackit.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

@Composable
fun TrackItTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    val colors = if (darkTheme) {
        darkColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF3DDC84),
            secondary = androidx.compose.ui.graphics.Color(0xFFB388FF),
            background = androidx.compose.ui.graphics.Color(0xFF0B0B0F),
            surface = androidx.compose.ui.graphics.Color(0xFF14141A),
            onBackground = androidx.compose.ui.graphics.Color.White,
            onSurface = androidx.compose.ui.graphics.Color.White
        )
    } else {
        lightColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF00897B),
            secondary = androidx.compose.ui.graphics.Color(0xFF5C6BC0),
            background = androidx.compose.ui.graphics.Color.White,
            surface = androidx.compose.ui.graphics.Color(0xFFF5F5F5),
            onBackground = androidx.compose.ui.graphics.Color.Black,
            onSurface = androidx.compose.ui.graphics.Color.Black
        )
    }
    MaterialTheme(colorScheme = colors) {
        content()
    }
}
