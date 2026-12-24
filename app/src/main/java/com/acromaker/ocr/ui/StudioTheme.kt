package com.acromaker.ocr.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object StudioColors {
    val BgRoot = Color(0xFF141518)         // Deep Acrobat charcoal canvas surround
    val BgChrome = Color(0xFF1E2025)       // Top bar / bottom toolbar
    val BgPanel = Color(0xFF252830)        // Bottom sheets / cards
    val BgElevated = Color(0xFF2E323C)     // Chips / buttons / inputs
    val Border = Color(0xFF3A3F4B)
    val AcrobatRed = Color(0xFFE0242C)
    val AcrobatRedDark = Color(0xFFB51A22)
    val PageMakerCyan = Color(0xFF00C2E0)  // Selection boxes & alignment snap guides
    val PageMakerMagenta = Color(0xFFFF3D81)// Margin & column guides
    val GoldAccent = Color(0xFFF5B041)     // Font auto-detect confidence / lock badge
    val SuccessGreen = Color(0xFF2ECC71)
    val TextPrimary = Color(0xFFF3F5F8)
    val TextSecondary = Color(0xFFA0A8B8)
    val TextMuted = Color(0xFF6E7687)
}

private val AcroColorScheme = darkColorScheme(
    primary = StudioColors.AcrobatRed,
    onPrimary = Color.White,
    secondary = StudioColors.PageMakerCyan,
    onSecondary = Color(0xFF001F24),
    tertiary = StudioColors.PageMakerMagenta,
    background = StudioColors.BgRoot,
    onBackground = StudioColors.TextPrimary,
    surface = StudioColors.BgChrome,
    onSurface = StudioColors.TextPrimary,
    surfaceVariant = StudioColors.BgPanel,
    onSurfaceVariant = StudioColors.TextSecondary,
    outline = StudioColors.Border
)

@Composable
fun AcroMakerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AcroColorScheme,
        content = content
    )
}
