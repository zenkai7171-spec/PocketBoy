package com.mgba.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDeep = Color(0xFF0B0D14)
val SurfaceCard = Color(0xFF151926)
val SurfaceElevated = Color(0xFF1D2233)
val AccentViolet = Color(0xFF8B7CFA)
val AccentCyan = Color(0xFF38BDF8)
val AccentEmerald = Color(0xFF34D399)
val AccentAmber = Color(0xFFFBBF24)
val AccentRose = Color(0xFFFB7185)
val TextPrimary = Color(0xFFF1F5F9)
val TextMuted = Color(0xFF94A3B8)
val OutlineSubtle = Color(0xFF283047)

private val MgbaColorScheme = darkColorScheme(
    primary = AccentViolet,
    onPrimary = Color(0xFF0D0B1E),
    primaryContainer = Color(0xFF2B2552),
    onPrimaryContainer = Color(0xFFE7E2FF),
    secondary = AccentCyan,
    onSecondary = Color(0xFF041C2A),
    secondaryContainer = Color(0xFF123045),
    onSecondaryContainer = Color(0xFFD0F0FF),
    tertiary = AccentEmerald,
    background = BgDeep,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextMuted,
    outline = OutlineSubtle,
    error = AccentRose,
)

@Composable
fun MgbaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MgbaColorScheme,
        content = content,
    )
}
