package com.combs.layercut.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Palette for the editor: near-black canvas, soft grey panels, one cyan accent. */
object Palette {
    val Canvas = Color(0xFF000000)
    val Panel = Color(0xFF121214)
    val PanelRaised = Color(0xFF1E1E22)
    val Lane = Color(0xFF17171A)
    val LaneActive = Color(0xFF212126)
    val Accent = Color(0xFF2EE6D6)
    val OnAccent = Color(0xFF00201D)
    val TextPrimary = Color(0xFFF2F2F4)
    val TextSecondary = Color(0xFF9A9AA3)
    val Divider = Color(0xFF2A2A2F)
    val Danger = Color(0xFFFF6B6B)
}

private val LayerCutColors = darkColorScheme(
    primary = Palette.Accent,
    onPrimary = Palette.OnAccent,
    primaryContainer = Palette.PanelRaised,
    onPrimaryContainer = Palette.TextPrimary,
    secondary = Palette.Accent,
    onSecondary = Palette.OnAccent,
    secondaryContainer = Color(0xFF123A38),
    onSecondaryContainer = Palette.TextPrimary,
    tertiary = Color.White,
    background = Palette.Canvas,
    onBackground = Palette.TextPrimary,
    surface = Palette.Panel,
    onSurface = Palette.TextPrimary,
    surfaceVariant = Palette.PanelRaised,
    onSurfaceVariant = Palette.TextSecondary,
    surfaceContainer = Palette.PanelRaised,
    surfaceContainerHigh = Palette.PanelRaised,
    surfaceContainerHighest = Color(0xFF2A2A30),
    outline = Palette.Divider,
    outlineVariant = Palette.Divider,
    error = Palette.Danger,
)

private val LayerCutShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** The app theme. It is always dark, like most video editors, because it keeps the picture the brightest thing on screen. */
@Composable
fun LayerCutTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LayerCutColors, shapes = LayerCutShapes, content = content)
}
