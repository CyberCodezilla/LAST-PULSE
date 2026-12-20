package com.cybercodezilla.lastpulse.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val NavyDeep = Color(0xFF060E18)
val NavyMid = Color(0xFF0B1826)
val NavySurface = Color(0xFF0E1D2F)
val NavyCard = Color(0xFF13263C)
val NavyCardElevated = Color(0xFF19324E)
val IceBlue = Color(0xFF7DD3FC)
val GlacialTeal = Color(0xFF2DD4BF)
val IceFrost = Color(0xFFEBF6FF)
val AmberPending = Color(0xFFFBBF24)
val GreenVerified = Color(0xFF34D399)
val RedAlert = Color(0xFFF87171)
val MutedSlate = Color(0xFF94ADC2)
val HairlineIce = Color(0x2B7DD3FC)

private val WinterColorScheme = darkColorScheme(
    primary = GlacialTeal,
    onPrimary = Color(0xFF041C1A),
    secondary = AmberPending,
    onSecondary = Color(0xFF1F1402),
    tertiary = IceBlue,
    onTertiary = NavyDeep,
    background = NavyDeep,
    onBackground = IceFrost,
    surface = NavySurface,
    onSurface = IceFrost,
    surfaceVariant = NavyCard,
    onSurfaceVariant = Color(0xFFCBD9E6),
    outline = Color(0xFF2D4A66),
    outlineVariant = HairlineIce,
    error = RedAlert,
    onError = Color(0xFF240707)
)

private val HighContrastWinterScheme = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color.Black,
    secondary = Color(0xFFFCD34D),
    onSecondary = Color.Black,
    tertiary = Color(0xFFA5F3FC),
    onTertiary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF09131C),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF132538),
    onSurfaceVariant = Color.White,
    outline = Color(0xFF7DD3FC),
    outlineVariant = Color(0x88FFFFFF),
    error = Color(0xFFFCA5A5),
    onError = Color.Black
)

val LastPulseTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 32.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.6).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 26.sp,
        lineHeight = 31.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 23.sp,
        letterSpacing = (-0.1).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.5.sp,
        lineHeight = 20.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.5.sp,
        lineHeight = 18.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.5.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.5.sp
    )
)

@Composable
fun LastPulseTheme(
    highContrast: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (highContrast) HighContrastWinterScheme else WinterColorScheme,
        typography = LastPulseTypography,
        content = content
    )
}
