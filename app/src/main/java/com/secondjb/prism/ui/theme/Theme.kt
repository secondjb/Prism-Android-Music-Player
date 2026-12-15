package com.secondjb.prism.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

val LocalPrismPalette = staticCompositionLocalOf<PrismAlbumPalette?> { null }

private val DefaultDarkColorScheme = darkColorScheme(
    primary = PrismPrimaryDark,
    onPrimary = PrismOnPrimaryDark,
    primaryContainer = PrismPrimaryContainerDark,
    onPrimaryContainer = PrismOnPrimaryContainerDark,
    secondary = PrismSecondaryDark,
    onSecondary = PrismOnSecondaryDark,
    secondaryContainer = PrismSecondaryContainerDark,
    tertiary = PrismTertiaryDark,
    background = PrismBackgroundDark,
    surface = PrismSurfaceDark,
    surfaceVariant = PrismSurfaceVariantDark,
    onBackground = PrismOnSurfaceDark,
    onSurface = PrismOnSurfaceDark,
    onSurfaceVariant = PrismOnSurfaceVariantDark,
    error = PrismPrimaryDark,
    onError = PrismOnPrimaryDark,
    errorContainer = PrismPrimaryContainerDark,
    onErrorContainer = PrismOnPrimaryContainerDark
)

private val DefaultLightColorScheme = lightColorScheme(
    primary = PrismPrimaryLight,
    onPrimary = PrismOnPrimaryLight,
    primaryContainer = PrismPrimaryContainerLight,
    onPrimaryContainer = PrismOnPrimaryContainerLight,
    secondary = PrismSecondaryLight,
    onSecondary = PrismOnSecondaryLight,
    secondaryContainer = PrismSecondaryContainerLight,
    tertiary = PrismTertiaryLight,
    background = PrismBackgroundLight,
    surface = PrismSurfaceLight,
    surfaceVariant = PrismSurfaceVariantLight,
    onBackground = PrismOnSurfaceLight,
    onSurface = PrismOnSurfaceLight,
    onSurfaceVariant = PrismOnSurfaceVariantLight,
    error = PrismPrimaryLight,
    onError = PrismOnPrimaryLight,
    errorContainer = PrismPrimaryContainerLight,
    onErrorContainer = PrismOnPrimaryContainerLight
)

/**
 * Core dynamic theme provider for Prism Android.
 * Dynamically extracts colors from the active track's album art using AndroidX Palette
 * and pipes them into the Material 3 ColorScheme with smooth animations.
 */
@Composable
fun PrismTheme(
    artworkData: Any? = null,
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val albumPalette = rememberAlbumPalette(artworkData = artworkData)

    val targetColorScheme: ColorScheme = when {
        albumPalette != null -> {
            buildDynamicColorScheme(albumPalette, isDark = darkTheme)
        }
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val base = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            base.copy(
                error = base.primary,
                onError = base.onPrimary,
                errorContainer = base.primaryContainer,
                onErrorContainer = base.onPrimaryContainer
            )
        }
        darkTheme -> DefaultDarkColorScheme
        else -> DefaultLightColorScheme
    }

    // Smoothly animate only the dynamic accent tokens when album art changes
    val animatedColorScheme = animateDynamicAccentColorScheme(target = targetColorScheme)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                window.statusBarColor = Color.Transparent.toArgb()
                window.navigationBarColor = Color.Transparent.toArgb()
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
                WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalPrismPalette provides albumPalette
    ) {
        MaterialTheme(
            colorScheme = animatedColorScheme,
            shapes = PrismShapes,
            typography = Typography,
            content = content
        )
    }
}

/**
 * Animates only the dynamic accent tokens modified by [buildDynamicColorScheme],
 * avoiding 10 unnecessary surface/error animations per track transition.
 */
@Composable
private fun animateDynamicAccentColorScheme(target: ColorScheme): ColorScheme {
    val animSpec = remember { tween<Color>(350) }
    val primary by animateColorAsState(target.primary, animSpec, label = "primary")
    val onPrimary by animateColorAsState(target.onPrimary, animSpec, label = "onPrimary")
    val primaryContainer by animateColorAsState(target.primaryContainer, animSpec, label = "primaryContainer")
    val onPrimaryContainer by animateColorAsState(target.onPrimaryContainer, animSpec, label = "onPrimaryContainer")
    val secondary by animateColorAsState(target.secondary, animSpec, label = "secondary")
    val onSecondary by animateColorAsState(target.onSecondary, animSpec, label = "onSecondary")
    val secondaryContainer by animateColorAsState(target.secondaryContainer, animSpec, label = "secondaryContainer")
    val onSecondaryContainer by animateColorAsState(target.onSecondaryContainer, animSpec, label = "onSecondaryContainer")
    val tertiary by animateColorAsState(target.tertiary, animSpec, label = "tertiary")
    val onTertiary by animateColorAsState(target.onTertiary, animSpec, label = "onTertiary")

    return target.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        error = primary,
        onError = onPrimary,
        errorContainer = primaryContainer,
        onErrorContainer = onPrimaryContainer
    )
}

/**
 * Reusable dynamic theme provider wrapper that can wrap any screen or component subtree.
 */
@Composable
fun PrismDynamicThemeProvider(
    artworkData: Any? = null,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    PrismTheme(
        artworkData = artworkData,
        darkTheme = darkTheme,
        dynamicColor = true,
        content = content
    )
}
