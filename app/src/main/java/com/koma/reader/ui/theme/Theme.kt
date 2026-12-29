package com.koma.reader.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Exact Koma color palette tokens
val AppBackground = Color(0xFF14151E)
val BottomNavBar = Color(0xFF1C1D28)
val ActiveTabPill = Color(0xFF353252)
val AccentLavender = Color(0xFFC4B5FD)
val CoverCardBg = Color(0xFF222433)
val ReaderCanvas = Color(0xFF000000)

val TextPrimary = Color(0xFFF3F4F6)
val TextSecondary = Color(0xFF9CA3AF)
val TextMuted = Color(0xFF6B7280)
val DividerSubtle = Color(0xFF2A2C3D)

private val KomaDarkColorScheme = darkColorScheme(
    primary = AccentLavender,
    onPrimary = AppBackground,
    primaryContainer = ActiveTabPill,
    onPrimaryContainer = AccentLavender,
    secondary = AccentLavender,
    onSecondary = AppBackground,
    secondaryContainer = ActiveTabPill,
    onSecondaryContainer = AccentLavender,
    background = AppBackground,
    onBackground = TextPrimary,
    surface = AppBackground,
    onSurface = TextPrimary,
    surfaceVariant = CoverCardBg,
    onSurfaceVariant = TextSecondary,
    outline = DividerSubtle
)

@Composable
fun KomaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KomaDarkColorScheme,
        content = content
    )
}
