package io.github.parsainnerd.musicplayer.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val Dark = darkColorScheme(
    primary = Color(0xFF8C9EFF),
    onPrimary = Color(0xFF0A1240),
    background = Color.Black,
    onBackground = Color(0xFFF4F4F5),
    surface = Color(0xFF17181A),
    onSurface = Color(0xFFF4F4F5),
    onSurfaceVariant = Color(0xFF9B9CA1),
    surfaceVariant = Color(0xFF3A3B3F),
    surfaceContainer = Color(0xFF242528),
    surfaceContainerHigh = Color(0xFF242528),
    outlineVariant = Color(0xFF303135),
)

private val Light = lightColorScheme(
    primary = Color(0xFF3149D6),
    onPrimary = Color.White,
    background = Color(0xFFF2F2F5),
    onBackground = Color(0xFF111114),
    surface = Color.White,
    onSurface = Color(0xFF111114),
    onSurfaceVariant = Color(0xFF65666C),
    surfaceVariant = Color(0xFFE3E3E8),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    outlineVariant = Color(0xFFE6E6EA),
)

/** The theme the app shows, which the setting can make differ from the phone's. */
val LocalDarkTheme = staticCompositionLocalOf { false }

@Composable
fun MusicTheme(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDarkTheme provides dark) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
    }
}
