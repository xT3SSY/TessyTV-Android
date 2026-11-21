package com.tessytv.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val LiquidBgDark = Color(0xFF090B10)
val LiquidBgDeep = Color(0xFF101624)
val LiquidCardFill = Color(0xCC1B2233)
val LiquidDockFill = Color(0xE6161C2A)
val LiquidBorder = Color(0x3DFFFFFF)
val AccentCyan = Color(0xFF38BDF8)
val AccentIce = Color(0xFF7DD3FC)
val AccentBlue = Color(0xFF2563EB)
val TextSecondary = Color(0xFF94A3B8)

private val TessyDarkColors = darkColorScheme(
    primary = AccentCyan,
    secondary = AccentBlue,
    background = LiquidBgDark,
    surface = LiquidCardFill,
    onPrimary = Color(0xFF06101C),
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
