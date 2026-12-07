package com.speedtracker.presentation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Tokens visuales unificados de VBTLab Studio.
 * Paleta oscura profunda inspirada en laboratorios de rendimiento deportivo y telemetría profesional.
 */
object VBTLabColors {
    val BgCanvas = Color(0xFF090D14)
    val BgCanvasBottom = Color(0xFF0D1420)
    val BgTopBar = Color(0xFF0C121C)
    val BgNavBar = Color(0xFF0B1019)

    val SurfaceCard = Color(0xFF111824)
    val SurfaceElevated = Color(0xFF162030)
    val SurfacePill = Color(0xCC0B111A)

    val BorderSubtle = Color(0xFF1E2B3B)
    val BorderAccent = Color(0x5500FFCC)

    val AccentMint = Color(0xFF00FFCC)
    val AccentCyan = Color(0xFF00E5FF)
    val AccentAmber = Color(0xFFFFB020)
    val AccentGreen = Color(0xFF10B981)
    val AccentRed = Color(0xFFEF4444)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

private val VBTLabDarkColorScheme = darkColorScheme(
    primary = VBTLabColors.AccentMint,
    onPrimary = Color(0xFF041310),
    secondary = VBTLabColors.AccentCyan,
    onSecondary = Color(0xFF041217),
    tertiary = VBTLabColors.AccentAmber,
    background = VBTLabColors.BgCanvas,
    onBackground = VBTLabColors.TextPrimary,
    surface = VBTLabColors.SurfaceCard,
    onSurface = VBTLabColors.TextPrimary,
    surfaceVariant = VBTLabColors.SurfaceElevated,
    onSurfaceVariant = VBTLabColors.TextSecondary,
    outline = VBTLabColors.BorderSubtle,
    error = VBTLabColors.AccentRed
)

@Composable
fun VBTLabTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VBTLabDarkColorScheme,
        content = content
    )
}
