package com.mgba.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

val AccentViolet = Color(0xFF8B7CFA)
val AccentCyan = Color(0xFF38BDF8)
val AccentEmerald = Color(0xFF34D399)
val AccentAmber = Color(0xFFFBBF24)
val AccentRose = Color(0xFFFB7185)

private val MgbaDarkColorScheme = darkColorScheme(
    primary = AccentViolet,
    onPrimary = Color(0xFF0D0B1E),
    primaryContainer = Color(0xFF2B2552),
    onPrimaryContainer = Color(0xFFE7E2FF),
    secondary = AccentCyan,
    onSecondary = Color(0xFF041C2A),
    secondaryContainer = Color(0xFF123045),
    onSecondaryContainer = Color(0xFFD0F0FF),
    tertiary = AccentEmerald,
    background = Color(0xFF0B0D14),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF151926),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1D2233),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF283047),
    error = AccentRose,
)

private val MgbaLightColorScheme = lightColorScheme(
    primary = Color(0xFF6353D6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE7E2FF),
    onPrimaryContainer = Color(0xFF1D1357),
    secondary = Color(0xFF0284C7),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD8F1FF),
    onSecondaryContainer = Color(0xFF083344),
    tertiary = Color(0xFF059669),
    background = Color(0xFFF4F5FA),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE9ECF5),
    onSurfaceVariant = Color(0xFF5B647A),
    outline = Color(0xFFD3D8E6),
    error = Color(0xFFE11D48),
)

val BgDeep: Color
    @Composable
    @ReadOnlyComposable
    get() = MaterialTheme.colorScheme.background

val SurfaceCard: Color
    @Composable
    @ReadOnlyComposable
    get() = MaterialTheme.colorScheme.surface

val SurfaceElevated: Color
    @Composable
    @ReadOnlyComposable
    get() = MaterialTheme.colorScheme.surfaceVariant

val TextPrimary: Color
    @Composable
    @ReadOnlyComposable
    get() = MaterialTheme.colorScheme.onSurface

val TextMuted: Color
    @Composable
    @ReadOnlyComposable
    get() = MaterialTheme.colorScheme.onSurfaceVariant

val OutlineSubtle: Color
    @Composable
    @ReadOnlyComposable
    get() = MaterialTheme.colorScheme.outline

@Composable
fun MgbaTheme(
    themeMode: String = "SYSTEM",
    content: @Composable () -> Unit,
) {
    val useDark = when (themeMode.uppercase()) {
        "LIGHT" -> false
        "DARK" -> true
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (useDark) MgbaDarkColorScheme else MgbaLightColorScheme,
        content = content,
    )
}
