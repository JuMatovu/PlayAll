package com.example.ui.theme

import android.app.Activity
import android.graphics.Bitmap
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat

@Immutable
data class PlayAllTokens(
    val themeMode: PlayAllThemeMode,
    val isDark: Boolean,
    val canvas: Color,
    val cardSurface: Color,
    val elevatedSurface: Color,
    val glassHighlightBorder: Color,
    val playAccent: Color,
    val onPlayAccent: Color,
    val selectionAccent: Color,
    val onSelectionAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val liveBadge: Color,
    val onLiveBadge: Color,
    val logoBackplate: Color,
    val scrim: Color,
    val useGlassEffect: Boolean
)

val LocalPlayAllTokens = staticCompositionLocalOf {
    PlayAllTokens(
        themeMode = PlayAllThemeMode.ELECTRIC_NIGHT,
        isDark = true,
        canvas = NightCanvas,
        cardSurface = NightSurface,
        elevatedSurface = NightSurfaceElevated,
        glassHighlightBorder = NightBorder,
        playAccent = PlayAllLime,
        onPlayAccent = PlayAllOnLime,
        selectionAccent = PlayAllBlue,
        onSelectionAccent = PlayAllOnBlue,
        textPrimary = NightTextPrimary,
        textSecondary = NightTextSecondary,
        liveBadge = PlayAllLiveRed,
        onLiveBadge = PlayAllOnLiveRed,
        logoBackplate = Color(0xFFF1F5FB),
        scrim = Color(0xCC040914),
        useGlassEffect = false
    )
}

val PlayAllShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun PlayAllTheme(
    themeMode: PlayAllThemeMode = PlayAllThemeMode.ELECTRIC_NIGHT,
    albumGlowPalette: AlbumGlowPalette? = null,
    reducedTransparency: Boolean = false,
    content: @Composable () -> Unit
) {
    val tokens = when (themeMode) {
        PlayAllThemeMode.ELECTRIC_NIGHT -> PlayAllTokens(
            themeMode = themeMode,
            isDark = true,
            canvas = NightCanvas,
            cardSurface = NightSurface,
            elevatedSurface = NightSurfaceElevated,
            glassHighlightBorder = NightBorder,
            playAccent = PlayAllLime,
            onPlayAccent = PlayAllOnLime,
            selectionAccent = PlayAllBlue,
            onSelectionAccent = PlayAllOnBlue,
            textPrimary = NightTextPrimary,
            textSecondary = NightTextSecondary,
            liveBadge = PlayAllLiveRed,
            onLiveBadge = PlayAllOnLiveRed,
            logoBackplate = Color(0xFFF2F6FC),
            scrim = Color(0xD9050B18),
            useGlassEffect = false
        )

        PlayAllThemeMode.LIQUID_GLASS -> {
            val useGlass = !reducedTransparency
            PlayAllTokens(
                themeMode = themeMode,
                isDark = true,
                canvas = GlassCanvas,
                cardSurface = if (useGlass) GlassPanel else GlassPanelOpaqueFallback,
                elevatedSurface = if (useGlass) GlassPanelElevated else NightSurfaceElevated,
                glassHighlightBorder = GlassHighlightBorder,
                playAccent = PlayAllLime,
                onPlayAccent = PlayAllOnLime,
                selectionAccent = PlayAllBlue,
                onSelectionAccent = PlayAllOnBlue,
                textPrimary = GlassTextPrimary,
                textSecondary = GlassTextSecondary,
                liveBadge = PlayAllLiveRed,
                onLiveBadge = PlayAllOnLiveRed,
                logoBackplate = Color(0xFFF3F7FD),
                scrim = Color(0xCC071022),
                useGlassEffect = useGlass
            )
        }

        PlayAllThemeMode.OLED_BLACK -> PlayAllTokens(
            themeMode = themeMode,
            isDark = true,
            canvas = OledCanvas,
            cardSurface = OledSurface,
            elevatedSurface = OledSurfaceElevated,
            glassHighlightBorder = OledBorder,
            playAccent = PlayAllLime,
            onPlayAccent = PlayAllOnLime,
            selectionAccent = PlayAllBlue,
            onSelectionAccent = PlayAllOnBlue,
            textPrimary = OledTextPrimary,
            textSecondary = OledTextSecondary,
            liveBadge = PlayAllLiveRed,
            onLiveBadge = PlayAllOnLiveRed,
            logoBackplate = Color(0xFFEDF2FA),
            scrim = Color(0xE6000000),
            useGlassEffect = false
        )

        PlayAllThemeMode.DAYLIGHT -> PlayAllTokens(
            themeMode = themeMode,
            isDark = false,
            canvas = DaylightCanvas,
            cardSurface = DaylightSurface,
            elevatedSurface = DaylightSurfaceElevated,
            glassHighlightBorder = DaylightBorder,
            playAccent = PlayAllLime,
            onPlayAccent = PlayAllOnLime,
            selectionAccent = DaylightBlueDark,
            onSelectionAccent = PlayAllOnBlue,
            textPrimary = DaylightTextPrimary,
            textSecondary = DaylightTextSecondary,
            liveBadge = PlayAllLiveRed,
            onLiveBadge = PlayAllOnLiveRed,
            logoBackplate = Color(0xFFEAF0FA),
            scrim = Color(0xB30D1930),
            useGlassEffect = false
        )

        PlayAllThemeMode.ALBUM_GLOW -> {
            val glow = albumGlowPalette
            if (glow == null) {
                PlayAllTokens(
                    themeMode = themeMode,
                    isDark = true,
                    canvas = NightCanvas,
                    cardSurface = NightSurface,
                    elevatedSurface = NightSurfaceElevated,
                    glassHighlightBorder = NightBorder,
                    playAccent = PlayAllLime,
                    onPlayAccent = PlayAllOnLime,
                    selectionAccent = PlayAllBlue,
                    onSelectionAccent = PlayAllOnBlue,
                    textPrimary = NightTextPrimary,
                    textSecondary = NightTextSecondary,
                    liveBadge = PlayAllLiveRed,
                    onLiveBadge = PlayAllOnLiveRed,
                    logoBackplate = Color(0xFFF2F6FC),
                    scrim = Color(0xD9050B18),
                    useGlassEffect = false
                )
            } else {
                PlayAllTokens(
                    themeMode = themeMode,
                    isDark = true,
                    canvas = glow.canvas,
                    cardSurface = glow.surface,
                    elevatedSurface = glow.elevated,
                    glassHighlightBorder = glow.glowTint.copy(alpha = 0.45f),
                    playAccent = PlayAllLime,
                    onPlayAccent = PlayAllOnLime,
                    selectionAccent = PlayAllBlue,
                    onSelectionAccent = PlayAllOnBlue,
                    textPrimary = NightTextPrimary,
                    textSecondary = Color(0xFFD0DCF0),
                    liveBadge = PlayAllLiveRed,
                    onLiveBadge = PlayAllOnLiveRed,
                    logoBackplate = Color(0xFFF2F6FC),
                    scrim = glow.canvas.copy(alpha = 0.88f),
                    useGlassEffect = false
                )
            }
        }
    }

    val colorScheme: ColorScheme = if (tokens.isDark) {
        darkColorScheme(
            primary = tokens.selectionAccent,
            onPrimary = tokens.onSelectionAccent,
            primaryContainer = tokens.selectionAccent.copy(alpha = 0.22f),
            onPrimaryContainer = tokens.textPrimary,
            secondary = tokens.playAccent,
            onSecondary = tokens.onPlayAccent,
            secondaryContainer = tokens.playAccent.copy(alpha = 0.2f),
            onSecondaryContainer = tokens.textPrimary,
            background = tokens.canvas,
            onBackground = tokens.textPrimary,
            surface = tokens.cardSurface,
            onSurface = tokens.textPrimary,
            surfaceVariant = tokens.elevatedSurface,
            onSurfaceVariant = tokens.textSecondary,
            outline = tokens.glassHighlightBorder,
            error = tokens.liveBadge,
            onError = tokens.onLiveBadge
        )
    } else {
        lightColorScheme(
            primary = tokens.selectionAccent,
            onPrimary = tokens.onSelectionAccent,
            primaryContainer = DaylightSurfaceHigh,
            onPrimaryContainer = DaylightTextPrimary,
            secondary = tokens.playAccent,
            onSecondary = tokens.onPlayAccent,
            secondaryContainer = tokens.playAccent.copy(alpha = 0.35f),
            onSecondaryContainer = DaylightTextPrimary,
            background = tokens.canvas,
            onBackground = tokens.textPrimary,
            surface = tokens.cardSurface,
            onSurface = tokens.textPrimary,
            surfaceVariant = tokens.elevatedSurface,
            onSurfaceVariant = tokens.textSecondary,
            outline = tokens.glassHighlightBorder,
            error = tokens.liveBadge,
            onError = tokens.onLiveBadge
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !tokens.isDark
                    isAppearanceLightNavigationBars = !tokens.isDark
                }
            }
        }
    }

    CompositionLocalProvider(LocalPlayAllTokens provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PlayAllTypography,
            shapes = PlayAllShapes,
            content = content
        )
    }
}

/**
 * Fast, dependency-free muted color extractor for Album Glow theme.
 * Samples an artwork bitmap down to 16x16 and computes a dark, high-contrast studio palette.
 */
fun extractAlbumGlowColors(bitmap: Bitmap): AlbumGlowPalette {
    val scaled = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var count = 0L
    var bestSat = -1f
    var accentPixel = 0xFF1D4E89.toInt()
    val hsl = FloatArray(3)
    for (y in 0 until scaled.height) {
        for (x in 0 until scaled.width) {
            val pixel = scaled.getPixel(x, y)
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            rSum += r
            gSum += g
            bSum += b
            count++
            ColorUtils.RGBToHSL(r, g, b, hsl)
            if (hsl[1] > bestSat && hsl[2] in 0.22f..0.78f) {
                bestSat = hsl[1]
                accentPixel = pixel
            }
        }
    }
    if (scaled !== bitmap) scaled.recycle()
    val avgR = (rSum / maxOf(1L, count)).toInt()
    val avgG = (gSum / maxOf(1L, count)).toInt()
    val avgB = (bSum / maxOf(1L, count)).toInt()
    val avgHsl = FloatArray(3)
    ColorUtils.RGBToHSL(avgR, avgG, avgB, avgHsl)

    val canvasHsl = floatArrayOf(avgHsl[0], (avgHsl[1] * 0.55f).coerceIn(0.15f, 0.50f), 0.08f)
    val surfaceHsl = floatArrayOf(avgHsl[0], (avgHsl[1] * 0.50f).coerceIn(0.15f, 0.48f), 0.14f)
    val elevatedHsl = floatArrayOf(avgHsl[0], (avgHsl[1] * 0.48f).coerceIn(0.15f, 0.48f), 0.21f)

    return AlbumGlowPalette(
        canvas = Color(ColorUtils.HSLToColor(canvasHsl)),
        surface = Color(ColorUtils.HSLToColor(surfaceHsl)),
        elevated = Color(ColorUtils.HSLToColor(elevatedHsl)),
        glowTint = Color(accentPixel)
    )
}
