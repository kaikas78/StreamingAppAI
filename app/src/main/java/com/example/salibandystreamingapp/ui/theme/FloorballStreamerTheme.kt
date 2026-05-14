package com.example.salibandystreamingapp.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFE53935),
    secondary = Color(0xFFFF7043),
    tertiary = Color(0xFFFF9800)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFFE53935),
    secondary = Color(0xFFFF7043),
    tertiary = Color(0xFFFF9800)
)

@Composable
fun FloorballStreamerTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
