package com.tessytv.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Gradiente verde di TessyTV Android (lo stesso del logo). */
val TessyGreenGradient = Brush.linearGradient(
    listOf(Color(0xFFB9F6CA), Color(0xFF3DDC84), Color(0xFF059669))
)

val LiquidBgDark = Color(0xFF080D0B)
val LiquidBgDeep = Color(0xFF0E1F18)
val LiquidCardFill = Color(0xCC1A2B23)
val LiquidDockFill = Color(0xE614241D)
val LiquidBorder = Color(0x3DFFFFFF)
val AccentCyan = Color(0xFF3DDC84)
val AccentIce = Color(0xFF86EFAC)
val AccentBlue = Color(0xFF059669)
val TextSecondary = Color(0xFF9CB3A8)

private val TessyDarkColors = darkColorScheme(
    primary = AccentCyan,
    secondary = AccentBlue,
    background = LiquidBgDark,
    surface = LiquidCardFill,
    onPrimary = Color(0xFF04130B),
    onBackground = Color.White,
    onSurface = Color.White
)

@Composable
fun TessyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TessyDarkColors,
        content = content
    )
}
