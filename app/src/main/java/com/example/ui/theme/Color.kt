package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Core Brand Accents (strictly aligned with PlayAll design brief)
val PlayAllLime = Color(0xFFBDFF5F)
val PlayAllOnLime = Color(0xFF071105)
val PlayAllBlue = Color(0xFF0067FF)
val PlayAllOnBlue = Color(0xFFFFFFFF)
val PlayAllLiveRed = Color(0xFFFF3B5C)
val PlayAllOnLiveRed = Color(0xFFFFFFFF)
val PlayAllWarningAmber = Color(0xFFFFB74D)

// Electric Night (Default)
val NightCanvas = Color(0xFF060E1F)
val NightSurface = Color(0xFF0D1930)
val NightSurfaceElevated = Color(0xFF152645)
val NightSurfaceHigh = Color(0xFF1E345C)
val NightBorder = Color(0xFF28426E)
val NightTextPrimary = Color(0xFFF3F7FF)
val NightTextSecondary = Color(0xFFA7B8D9)

// Liquid Glass
val GlassCanvas = Color(0xFF091326)
val GlassPanel = Color(0xB8182B4D)
val GlassPanelElevated = Color(0xCC213966)
val GlassPanelOpaqueFallback = Color(0xFF162746)
val GlassHighlightBorder = Color(0x4DFFFFFF)
val GlassTextPrimary = Color(0xFFF7FAFF)
val GlassTextSecondary = Color(0xFFC2D2EE)

// OLED Black
val OledCanvas = Color(0xFF000000)
val OledSurface = Color(0xFF0B0C0F)
val OledSurfaceElevated = Color(0xFF15171C)
val OledBorder = Color(0xFF23262E)
val OledTextPrimary = Color(0xFFFAFAFC)
val OledTextSecondary = Color(0xFFA0A7B8)

// Daylight
val DaylightCanvas = Color(0xFFF3F6FB)
val DaylightSurface = Color(0xFFFFFFFF)
val DaylightSurfaceElevated = Color(0xFFE7EEF9)
val DaylightSurfaceHigh = Color(0xFFD7E4F6)
val DaylightBorder = Color(0xFFC8D7ED)
val DaylightTextPrimary = Color(0xFF0C1524)
val DaylightTextSecondary = Color(0xFF475A77)
val DaylightBlueDark = Color(0xFF0055D4)

enum class PlayAllThemeMode(val label: String, val description: String) {
    ELECTRIC_NIGHT("Electric Night", "Deep navy canvas, blue selection, lime playback"),
    LIQUID_GLASS("Liquid Glass", "Translucent frosted panels with subtle highlights"),
    OLED_BLACK("OLED Black", "Pure black canvas with crisp hairline separators"),
    DAYLIGHT("Daylight", "Cool white surface, dark ink, blue & lime accents"),
    ALBUM_GLOW("Album Glow", "Muted palette sampled from active album artwork")
}

enum class NowPlayingLayout(val label: String) {
    VINYL("Vinyl"),
    IMMERSIVE("Immersive"),
    LYRICS("Lyrics")
}

data class AlbumGlowPalette(
    val canvas: Color,
    val surface: Color,
    val elevated: Color,
    val glowTint: Color
)
