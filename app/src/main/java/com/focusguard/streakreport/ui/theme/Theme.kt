package com.focusguard.streakreport.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

val SrBg = Color(0xFF0B0D10)
val SrCard = Color(0xFF14171B)
val SrTile = Color(0xFF1B1F25)
val SrLine = Color(0xFF242A32)
val SrText = Color(0xFFF1F5F9)
val SrMute = Color(0xFF8D9AAE)
val SrGreen = Color(0xFF10B981)
val SrRed = Color(0xFFF87171)
val SrAmber = Color(0xFFFBBF24)

private val DarkColors = darkColorScheme(
    primary = SrGreen,
    onPrimary = Color(0xFF04251A),
    background = SrBg,
    onBackground = SrText,
    surface = SrCard,
    onSurface = SrText,
    surfaceVariant = SrTile,
    onSurfaceVariant = SrMute,
    outline = SrLine,
    error = SrRed
)

@Composable
fun StreakReportTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors) {
        CompositionLocalProvider(LocalContentColor provides SrText) {
            content()
        }
    }
}
