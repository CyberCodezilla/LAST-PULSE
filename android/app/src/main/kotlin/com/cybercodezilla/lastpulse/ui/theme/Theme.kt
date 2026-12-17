package com.cybercodezilla.lastpulse.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val NavyDeep = Color(0xFF08121E)
val NavySurface = Color(0xFF102033)
val NavyCard = Color(0xFF172D45)
val IceBlue = Color(0xFF7DD3FC)
val IceFrost = Color(0xFFE0F2FE)
val AmberPending = Color(0xFFF59E0B)
val GreenVerified = Color(0xFF22C55E)
val RedAlert = Color(0xFFEF4444)
val MutedSlate = Color(0xFF94A3B8)

private val WinterColorScheme = darkColorScheme(
    primary = IceBlue,
    onPrimary = NavyDeep,
    secondary = AmberPending,
    onSecondary = NavyDeep,
    background = NavyDeep,
    onBackground = IceFrost,
    surface = NavySurface,
    onSurface = IceFrost,
    surfaceVariant = NavyCard,
    onSurfaceVariant = Color(0xFFCBD5E1),
    error = RedAlert,
    onError = Color.White
)

private val HighContrastWinterScheme = darkColorScheme(
    primary = Color(0xFFA5F3FC),
    onPrimary = Color.Black,
    secondary = Color(0xFFFBBF24),
    onSecondary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF0B141E),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF142436),
    onSurfaceVariant = Color.White,
    error = Color(0xFFF87171),
    onError = Color.Black
)

@Composable
fun LastPulseTheme(
    highContrast: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (highContrast) HighContrastWinterScheme else WinterColorScheme,
        content = content
    )
}
