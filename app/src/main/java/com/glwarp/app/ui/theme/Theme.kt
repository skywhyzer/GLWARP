package com.glwarp.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.glwarp.app.model.AppThemeMode

@Immutable
data class GlwarpSemanticColors(
    val connected: Color,
    val onConnected: Color,
    val connectedContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val teal: Color,
    val tealContainer: Color,
    val divider: Color
)

private val LightGlwarpColors = GlwarpSemanticColors(
    connected = GlConnectedLight,
    onConnected = GlOnConnectedLight,
    connectedContainer = GlConnectedContainerLight,
    warning = GlWarningLight,
    onWarning = GlOnWarningLight,
    warningContainer = GlWarningContainerLight,
    danger = GlDangerLight,
    dangerContainer = GlDangerContainerLight,
    teal = GlTealLight,
    tealContainer = GlTealContainerLight,
    divider = GlOutlineVariantLight.copy(alpha = 0.55f)
)

private val DarkGlwarpColors = GlwarpSemanticColors(
    connected = GlConnectedDark,
    onConnected = GlOnConnectedDark,
    connectedContainer = GlConnectedContainerDark,
    warning = GlWarningDark,
    onWarning = GlOnWarningDark,
    warningContainer = GlWarningContainerDark,
    danger = GlDangerDark,
    dangerContainer = GlDangerContainerDark,
    teal = GlTealDark,
    tealContainer = GlTealContainerDark,
    divider = GlOutlineVariantDark.copy(alpha = 0.55f)
)

val LocalGlwarpColors = staticCompositionLocalOf { LightGlwarpColors }

object GlwarpTheme {
    val colors: GlwarpSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalGlwarpColors.current
}

private val LightColorScheme = lightColorScheme(
    primary = GlPrimaryLight,
    onPrimary = GlOnPrimaryLight,
    primaryContainer = GlPrimaryContainerLight,
    onPrimaryContainer = GlOnPrimaryContainerLight,
    secondary = GlSecondaryLight,
    onSecondary = GlOnSecondaryLight,
    secondaryContainer = GlSecondaryContainerLight,
    onSecondaryContainer = GlOnSecondaryContainerLight,
    tertiary = GlTertiaryLight,
    onTertiary = GlOnTertiaryLight,
    tertiaryContainer = GlTertiaryContainerLight,
    onTertiaryContainer = GlOnTertiaryContainerLight,
    error = GlErrorLight,
    onError = GlOnErrorLight,
    errorContainer = GlErrorContainerLight,
    onErrorContainer = GlOnErrorContainerLight,
    background = GlBackgroundLight,
    onBackground = GlOnBackgroundLight,
    surface = GlSurfaceLight,
    onSurface = GlOnSurfaceLight,
    surfaceVariant = GlSurfaceVariantLight,
    onSurfaceVariant = GlOnSurfaceVariantLight,
    outline = GlOutlineLight,
    outlineVariant = GlOutlineVariantLight,
    surfaceContainerLowest = GlSurfaceContainerLowestLight,
    surfaceContainerLow = GlSurfaceContainerLowLight,
    surfaceContainer = GlSurfaceContainerLight,
    surfaceContainerHigh = GlSurfaceContainerHighLight,
    surfaceContainerHighest = GlSurfaceContainerHighestLight
)

private val DarkColorScheme = darkColorScheme(
    primary = GlPrimaryDark,
    onPrimary = GlOnPrimaryDark,
    primaryContainer = GlPrimaryContainerDark,
    onPrimaryContainer = GlOnPrimaryContainerDark,
    secondary = GlSecondaryDark,
    onSecondary = GlOnSecondaryDark,
    secondaryContainer = GlSecondaryContainerDark,
    onSecondaryContainer = GlOnSecondaryContainerDark,
    tertiary = GlTertiaryDark,
    onTertiary = GlOnTertiaryDark,
    tertiaryContainer = GlTertiaryContainerDark,
    onTertiaryContainer = GlOnTertiaryContainerDark,
    error = GlErrorDark,
    onError = GlOnErrorDark,
    errorContainer = GlErrorContainerDark,
    onErrorContainer = GlOnErrorContainerDark,
    background = GlBackgroundDark,
    onBackground = GlOnBackgroundDark,
    surface = GlSurfaceDark,
    onSurface = GlOnSurfaceDark,
    surfaceVariant = GlSurfaceVariantDark,
    onSurfaceVariant = GlOnSurfaceVariantDark,
    outline = GlOutlineDark,
    outlineVariant = GlOutlineVariantDark,
    surfaceContainerLowest = GlSurfaceContainerLowestDark,
    surfaceContainerLow = GlSurfaceContainerLowDark,
    surfaceContainer = GlSurfaceContainerDark,
    surfaceContainerHigh = GlSurfaceContainerHighDark,
    surfaceContainerHighest = GlSurfaceContainerHighestDark
)

@Composable
fun GlwarpTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val semanticColors = (if (darkTheme) DarkGlwarpColors else LightGlwarpColors).copy(
        divider = colorScheme.outlineVariant.copy(alpha = 0.55f)
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        LaunchedEffect(darkTheme) {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalGlwarpColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = GlwarpTypography,
            shapes = GlwarpShapes,
            content = content
        )
    }
}
