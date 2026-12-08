package com.kinorif.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object KinoColors {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF141418)
    val SurfaceElevated = Color(0xFF1E1E24)
    val SurfaceGlass = Color(0xE6141418)
    val Accent = Color(0xFFFF1E4D)
    val AccentSecondary = Color(0xFFFF5C7C)
    val TelegramBlue = Color(0xFF26A5E4)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFF9A9AA6)
    val BorderSubtle = Color(0x1FFFFFFF)
    val Success = Color(0xFF22C55E)
    val AvatarGreen = Color(0xFF16A34A)
}

private val DarkScheme = darkColorScheme(
    primary = KinoColors.Accent,
    secondary = KinoColors.AccentSecondary,
    background = KinoColors.Background,
    surface = KinoColors.Surface,
    surfaceVariant = KinoColors.SurfaceElevated,
    onPrimary = Color.White,
    onBackground = KinoColors.TextPrimary,
    onSurface = KinoColors.TextPrimary,
    onSurfaceVariant = KinoColors.TextSecondary
)

@Composable
fun KinoRifTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        content = content
    )
}
