package com.slowcore.nativo.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Tokens Dark Studio (docs/design.md §6), os mesmos do app antigo (`colors.xml`). */
object StudioColors {
    val Bg = Color(0xFF0E1016)
    val Card = Color(0xFF161A24)
    val Border = Color(0xFF262B3A)
    val Violet = Color(0xFF8B5CF6)
    val VioletLight = Color(0xFFA78BFA)
    val Cyan = Color(0xFF06B6D4)
    /** A família Ambiente, o `indigo-400` do app antigo. */
    val Indigo = Color(0xFF818CF8)
    /** O Personalizado, o `fuchsia-400` do app antigo. */
    val Fuchsia = Color(0xFFE879F9)
    val Text = Color(0xFFF3F4F6)
    val Muted = Color(0xFF9CA3AF)
    val Amber = Color(0xFFF59E0B)
    val Emerald = Color(0xFF10B981)
}

private val StudioScheme = darkColorScheme(
    primary = StudioColors.Violet,
    onPrimary = Color.White,
    primaryContainer = StudioColors.Violet.copy(alpha = 0.22f),
    onPrimaryContainer = StudioColors.VioletLight,
    secondary = StudioColors.Cyan,
    onSecondary = Color.Black,
    tertiary = StudioColors.Emerald,
    background = StudioColors.Bg,
    onBackground = StudioColors.Text,
    surface = StudioColors.Bg,
    onSurface = StudioColors.Text,
    surfaceVariant = StudioColors.Card,
    onSurfaceVariant = StudioColors.Muted,
    surfaceContainer = StudioColors.Card,
    outline = StudioColors.Border,
    outlineVariant = StudioColors.Border,
    error = StudioColors.Amber,
)

/** Cantos: 12dp em chips/botões, 16dp em cartões (docs/design.md §6). */
private val StudioShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
)

@Composable
fun SlowCoreTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = StudioScheme, shapes = StudioShapes, content = content)
}
