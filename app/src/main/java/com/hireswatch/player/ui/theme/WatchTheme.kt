package com.hireswatch.player.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme

object WatchPalette {
    // True Pitch-Black OLED (#000000) for Samsung AMOLED bezels & battery efficiency
    val Background = Color(0xFF000000)
    val GlassSurface = Color(0x18FFFFFF)
    val GlassSurfaceElevated = Color(0x26FFFFFF)
    val GlassBorderTop = Color(0x4DFFFFFF)
    val GlassBorderBottom = Color(0x12FFFFFF)
    val Cyan = Color(0xFF22D3EE)
    val CyanGlow = Color(0x3322D3EE)
    val CyanDim = Color(0xFF0891B2)
    val Amber = Color(0xFFF59E0B)
    val AmberGlow = Color(0x33F59E0B)
    val Green = Color(0xFF22C55E)
    val Red = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFA1A1AA)
    val Spotify = Color(0xFF1DB954)
    val YouTube = Color(0xFFFF0033)
    val SoundCloud = Color(0xFFFF5500)
}

private val WatchColors = Colors(
    primary = WatchPalette.Cyan,
    primaryVariant = WatchPalette.CyanDim,
    secondary = WatchPalette.Amber,
    secondaryVariant = WatchPalette.Amber,
    background = WatchPalette.Background,
    surface = Color(0xFF0A0A0D),
    error = WatchPalette.Red,
    onPrimary = Color.Black,
    onSecondary = Color.Black,
    onBackground = WatchPalette.TextPrimary,
    onSurface = WatchPalette.TextPrimary,
    onSurfaceVariant = WatchPalette.TextSecondary,
    onError = Color.Black
)

@Composable
fun HiResWatchTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colors = WatchColors,
        content = content
    )
}
