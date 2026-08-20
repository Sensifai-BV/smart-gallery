package com.smartgallery.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Light Palette
val AccentBlue = Color(0xFF007AFF)
val LightBackground = Color(0xFFFFFFFF)
val LightGroupedBackground = Color(0xFFF2F2F7)
val LightCard = Color(0xFFFFFFFF)
val LightSecondaryGrouped = Color(0xFFE5E5EA)
val LightTertiaryGrouped = Color(0xFFF2F2F7)
val LightLabelPrimary = Color(0xFF000000)
val LightLabelSecondary = Color(0x993C3C43) // 0.6 alpha
val LightLabelTertiary = Color(0x4D3C3C43)  // 0.3 alpha
val LightSeparator = Color(0x1F3C3C43)      // 0.12 alpha
val LightDestructiveRed = Color(0xFFFF3B30)
val LightBarBackground = Color(0xF2FFFFFF)  // ~0.95 alpha translucent

// Dark Palette
val DarkAccentBlue = Color(0xFF0A84FF)
val DarkBackground = Color(0xFF000000)
val DarkGroupedBackground = Color(0xFF000000)
val DarkCard = Color(0xFF1C1C1E)
val DarkSecondaryGrouped = Color(0xFF2C2C2E)
val DarkTertiaryGrouped = Color(0xFF3A3A3C)
val DarkLabelPrimary = Color(0xFFFFFFFF)
val DarkLabelSecondary = Color(0x99EBEBF5) // 0.6 alpha
val DarkLabelTertiary = Color(0x4DEBEBF5)  // 0.3 alpha
val DarkSeparator = Color(0x38545458)      // ~0.22 alpha
val DarkDestructiveRed = Color(0xFFFF453A)
val DarkBarBackground = Color(0xF21C1C1E)  // ~0.95 alpha translucent

// Common overlays
val BadgeScrim = Color(0x99000000)
val DarkChromeOverlay = Color(0x80000000)

@Immutable
data class GalleryColors(
    val background: Color,
    val groupedBackground: Color,
    val surfaceCard: Color,
    val secondaryGrouped: Color,
    val tertiaryGrouped: Color,
    val labelPrimary: Color,
    val labelSecondary: Color,
    val labelTertiary: Color,
    val separator: Color,
    val accent: Color,
    val destructive: Color,
    val barBackground: Color
)

val LocalGalleryColors = staticCompositionLocalOf {
    GalleryColors(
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
}
