package com.smartgallery.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Pine,
    onPrimary = Color.White,
    primaryContainer = Mist,
    onPrimaryContainer = Ink,
    secondary = Clay,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF3D8CC),
    onSecondaryContainer = Ink,
    tertiary = Gold,
    onTertiary = Ink,
    background = Sand,
    onBackground = Ink,
    surface = Sand,
    onSurface = Ink,
    surfaceVariant = Color(0xFFE8E4DE),
    onSurfaceVariant = Color(0xFF4A555B),
    outline = Color(0xFF7A868C),
    error = ErrorRed,
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = NightPrimary,
    onPrimary = Night,
    primaryContainer = Pine,
    onPrimaryContainer = Color(0xFFF4E4CF),
    secondary = NightSecondary,
    onSecondary = Night,
    secondaryContainer = Color(0xFF2A3B3A),
    onSecondaryContainer = Color(0xFFD7EDE4),
    tertiary = Clay,
    onTertiary = Color.White,
    background = Night,
    onBackground = Color(0xFFE8EEF0),
    surface = NightSurface,
    onSurface = Color(0xFFE8EEF0),
    surfaceVariant = CardDark,
    onSurfaceVariant = Color(0xFFB7C2C7),
    outline = Color(0xFF8A969C),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005)
)

@Composable
fun SmartGalleryTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = SmartGalleryTypography,
        content = content
    )
}
