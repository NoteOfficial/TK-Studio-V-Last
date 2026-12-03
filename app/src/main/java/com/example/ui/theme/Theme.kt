package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

@Immutable
data class StudioMotionConfig(
    val reduceMotion: Boolean = false,
    val lowPerformanceMode: Boolean = false,
    val animSpeedMultiplier: Float = 1.0f,
    val glowIntensity: Float = 1.0f,
    val glassOpacity: Float = 0.88f,
    val compactMode: Boolean = false,
    val textScale: Float = 1.0f,
    val highContrastBorders: Boolean = false
) {
    val standardDurationMs: Int
        get() {
            val base = if (reduceMotion) 0 else if (lowPerformanceMode) 120 else 220
            return (base / animSpeedMultiplier.coerceIn(0.5f, 1.5f)).toInt()
        }
    val pulseEnabled: Boolean get() = !reduceMotion && !lowPerformanceMode
    val blurEnabled: Boolean get() = !lowPerformanceMode
}

val LocalStudioPalette = staticCompositionLocalOf {
    studioPaletteFor(StudioThemeId.CYBER_BLUE, isDark = false)
}

val LocalStudioMotion = staticCompositionLocalOf {
    StudioMotionConfig()
}

object StudioTheme {
    val palette: StudioPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalStudioPalette.current

    val motion: StudioMotionConfig
        @Composable
        @ReadOnlyComposable
        get() = LocalStudioMotion.current
}

private val StudioShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun TKStudioTheme(
    themeId: StudioThemeId = StudioThemeId.CYBER_BLUE,
    brightnessMode: ThemeBrightnessMode = ThemeBrightnessMode.LIGHT,
    motionConfig: StudioMotionConfig = StudioMotionConfig(),
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (brightnessMode) {
        ThemeBrightnessMode.DARK -> true
        ThemeBrightnessMode.LIGHT -> false
        ThemeBrightnessMode.SYSTEM -> systemDark
    }

    val effectivePalette = remember(themeId, useDark, motionConfig.highContrastBorders) {
        val target = studioPaletteFor(themeId, useDark)
        if (motionConfig.highContrastBorders) {
            target.copy(border = target.primary.copy(alpha = if (useDark) 0.72f else 0.65f))
        } else {
            target
        }
    }

    val m3Scheme = remember(effectivePalette, useDark) {
        if (useDark) {
            darkColorScheme(
                primary = effectivePalette.primary,
                onPrimary = Color.White,
                secondary = effectivePalette.cyan,
                onSecondary = Color(0xFF061018),
                tertiary = effectivePalette.violet,
                background = effectivePalette.background,
                onBackground = effectivePalette.text,
                surface = effectivePalette.card,
                onSurface = effectivePalette.text,
                surfaceVariant = effectivePalette.raised,
                onSurfaceVariant = effectivePalette.textSecondary,
                outline = effectivePalette.border,
                error = effectivePalette.error,
                onError = Color.White
            )
        } else {
            lightColorScheme(
                primary = effectivePalette.primary,
                onPrimary = Color.White,
                secondary = effectivePalette.cyan,
                onSecondary = Color.White,
                tertiary = effectivePalette.violet,
                background = effectivePalette.background,
                onBackground = effectivePalette.text,
                surface = effectivePalette.card,
                onSurface = effectivePalette.text,
                surfaceVariant = effectivePalette.elevated,
                onSurfaceVariant = effectivePalette.textSecondary,
                outline = effectivePalette.border,
                error = effectivePalette.error,
                onError = Color.White
            )
        }
    }

    val currentDensity = LocalDensity.current
    val scaledDensity = remember(currentDensity.density, currentDensity.fontScale, motionConfig.textScale) {
        Density(
            density = currentDensity.density,
            fontScale = (currentDensity.fontScale * motionConfig.textScale).coerceIn(0.8f, 1.8f)
        )
    }

    CompositionLocalProvider(
        LocalStudioPalette provides effectivePalette,
        LocalStudioMotion provides motionConfig,
        LocalDensity provides scaledDensity
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = StudioTypography,
            shapes = StudioShapes,
            content = content
        )
    }
}
