package com.smartgallery.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = AccentBlue,
    onPrimary = Color.White,
    primaryContainer = LightSecondaryGrouped,
    onPrimaryContainer = LightLabelPrimary,
    secondary = LightLabelSecondary,
    onSecondary = Color.White,
    secondaryContainer = LightTertiaryGrouped,
    onSecondaryContainer = LightLabelPrimary,
    tertiary = AccentBlue,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightLabelPrimary,
    surface = LightCard,
    onSurface = LightLabelPrimary,
    surfaceVariant = LightSecondaryGrouped,
    onSurfaceVariant = LightLabelSecondary,
    outline = LightSeparator,
    outlineVariant = LightSeparator,
    error = LightDestructiveRed,
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = DarkAccentBlue,
    onPrimary = Color.White,
    primaryContainer = DarkSecondaryGrouped,
    onPrimaryContainer = DarkLabelPrimary,
    secondary = DarkLabelSecondary,
    onSecondary = Color.White,
    secondaryContainer = DarkTertiaryGrouped,
    onSecondaryContainer = DarkLabelPrimary,
    tertiary = DarkAccentBlue,
    onTertiary = Color.White,
    background = DarkBackground,
    onBackground = DarkLabelPrimary,
    surface = DarkCard,
    onSurface = DarkLabelPrimary,
    surfaceVariant = DarkSecondaryGrouped,
    onSurfaceVariant = DarkLabelSecondary,
    outline = DarkSeparator,
    outlineVariant = DarkSeparator,
    error = DarkDestructiveRed,
    onError = Color.White
)

private val LightColorTokens = GalleryColors(
    background = LightBackground,
    groupedBackground = LightGroupedBackground,
    surfaceCard = LightCard,
    secondaryGrouped = LightSecondaryGrouped,
    tertiaryGrouped = LightTertiaryGrouped,
    labelPrimary = LightLabelPrimary,
    labelSecondary = LightLabelSecondary,
    labelTertiary = LightLabelTertiary,
    separator = LightSeparator,
    accent = AccentBlue,
    destructive = LightDestructiveRed,
    barBackground = LightBarBackground
)

private val DarkColorTokens = GalleryColors(
    background = DarkBackground,
    groupedBackground = DarkGroupedBackground,
    surfaceCard = DarkCard,
    secondaryGrouped = DarkSecondaryGrouped,
    tertiaryGrouped = DarkTertiaryGrouped,
    labelPrimary = DarkLabelPrimary,
    labelSecondary = DarkLabelSecondary,
    labelTertiary = DarkLabelTertiary,
    separator = DarkSeparator,
    accent = DarkAccentBlue,
    destructive = DarkDestructiveRed,
    barBackground = DarkBarBackground
)

@Composable
fun SmartGalleryTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val galleryColors = if (darkTheme) DarkColorTokens else LightColorTokens

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val insetsController = WindowCompat.getInsetsController(window, view)
                insetsController.isAppearanceLightStatusBars = !darkTheme
                insetsController.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalGalleryColors provides galleryColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SmartGalleryTypography,
            content = content
        )
    }
}
