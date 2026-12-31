package com.luma.vpn.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.luma.vpn.data.ThemeMode

data class LumaPalette(
    val background: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val primary: Color,
    val onPrimary: Color,
    val secondary: Color,
    val accentSoft: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val outline: Color,
    val success: Color,
    val danger: Color,
    val gradientStart: Color,
    val gradientEnd: Color,
    val isDark: Boolean,
    val isCute: Boolean,
)

private val WhitePalette = LumaPalette(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF6F8FC),
    surfaceAlt = Color(0xFFEEF2F9),
    primary = Color(0xFF3568F0),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF6B7A94),
    accentSoft = Color(0xFFE6EEFF),
    textPrimary = Color(0xFF121722),
    textSecondary = Color(0xFF6B7A94),
    outline = Color(0xFFDCE3EF),
    success = Color(0xFF1FA97A),
    danger = Color(0xFFD94848),
    gradientStart = Color(0xFF3568F0),
    gradientEnd = Color(0xFF5B8CFF),
    isDark = false,
    isCute = false,
)

private val BlackPalette = LumaPalette(
    background = Color(0xFF08090B),
    surface = Color(0xFF14161B),
    surfaceAlt = Color(0xFF1D2129),
    primary = Color(0xFF8DB2FF),
    onPrimary = Color(0xFF081226),
    secondary = Color(0xFF98A4B8),
    accentSoft = Color(0xFF1F2A44),
    textPrimary = Color(0xFFF2F4F8),
    textSecondary = Color(0xFF98A4B8),
    outline = Color(0xFF2A2F3A),
    success = Color(0xFF4FD1A1),
    danger = Color(0xFFFF7B7B),
    gradientStart = Color(0xFF8DB2FF),
    gradientEnd = Color(0xFF5B7DE0),
    isDark = true,
    isCute = false,
)

private val CutePalette = LumaPalette(
    background = Color(0xFFFFF4F8),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFFFE7F0),
    primary = Color(0xFFFF6FA5),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFFB18AFF),
    accentSoft = Color(0xFFFFE1EC),
    textPrimary = Color(0xFF4B2B3B),
    textSecondary = Color(0xFF9B7B8C),
    outline = Color(0xFFFFCCE0),
    success = Color(0xFF35B99A),
    danger = Color(0xFFE2557E),
    gradientStart = Color(0xFFFF86B4),
    gradientEnd = Color(0xFFB38BFF),
    isDark = false,
    isCute = true,
)

val LocalLumaPalette = staticCompositionLocalOf { WhitePalette }

object LumaTheme {
    val colors: LumaPalette
        @Composable
        get() = LocalLumaPalette.current
}

fun paletteFor(mode: ThemeMode): LumaPalette = when (mode) {
    ThemeMode.WHITE -> WhitePalette
    ThemeMode.BLACK -> BlackPalette
    ThemeMode.CUTE -> CutePalette
}

fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.WHITE -> "Белая"
    ThemeMode.BLACK -> "Чёрная"
    ThemeMode.CUTE -> "Милая"
}

@Composable
fun LumaTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val palette = paletteFor(mode)
    val colorScheme = if (palette.isDark) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            secondary = palette.secondary,
            onSecondary = Color(0xFF10131A),
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceAlt,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.outline,
            error = palette.danger,
            onError = Color.White,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.textPrimary,
            secondaryContainer = palette.accentSoft,
            onSecondaryContainer = palette.textPrimary,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.surfaceAlt,
            surfaceContainerHighest = palette.surfaceAlt,
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            secondary = palette.secondary,
            onSecondary = Color.White,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceAlt,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.outline,
            error = palette.danger,
            onError = Color.White,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.textPrimary,
            secondaryContainer = palette.accentSoft,
            onSecondaryContainer = palette.textPrimary,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.surfaceAlt,
            surfaceContainerHighest = palette.surfaceAlt,
        )
    }

    val typography = Typography(
        displayLarge = TextStyle(fontFamily = FontFamily.SansSerif),
        headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold),
        titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 22.sp),
        titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
        bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 15.sp),
        bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp),
        labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
        labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp),
        labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp),
    )

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(10.dp),
        small = RoundedCornerShape(14.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(34.dp),
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            try {
                val window = (view.context as Activity).window
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !palette.isDark
                controller.isAppearanceLightNavigationBars = !palette.isDark
            } catch (_: Exception) {
                // Preview / non-activity context.
            }
        }
    }

    CompositionLocalProvider(LocalLumaPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = shapes,
            content = content,
        )
    }
}
