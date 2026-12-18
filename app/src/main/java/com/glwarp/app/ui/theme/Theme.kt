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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.glwarp.app.model.AppThemeMode

private val LightColorScheme = lightColorScheme(
    primary = WarpOrangeLight,
    onPrimary = WarpOnOrangeLight,
    primaryContainer = WarpOrangeContainerLight,
    onPrimaryContainer = WarpOnOrangeContainerLight,
    secondary = WarpSecondaryLight,
    onSecondary = WarpOnSecondaryLight,
    secondaryContainer = WarpSecondaryContainerLight,
    onSecondaryContainer = WarpOnSecondaryContainerLight,
    tertiary = WarpTertiaryLight,
    onTertiary = WarpOnTertiaryLight,
    tertiaryContainer = WarpTertiaryContainerLight,
    onTertiaryContainer = WarpOnTertiaryContainerLight,
    error = WarpErrorLight,
    onError = WarpOnErrorLight,
    errorContainer = WarpErrorContainerLight,
    onErrorContainer = WarpOnErrorContainerLight,
    background = WarpBackgroundLight,
    onBackground = WarpOnBackgroundLight,
    surface = WarpSurfaceLight,
    onSurface = WarpOnSurfaceLight,
    surfaceVariant = WarpSurfaceVariantLight,
    onSurfaceVariant = WarpOnSurfaceVariantLight,
    outline = WarpOutlineLight,
    outlineVariant = WarpOutlineVariantLight,
    surfaceContainerLowest = WarpSurfaceContainerLowestLight,
    surfaceContainerLow = WarpSurfaceContainerLowLight,
    surfaceContainer = WarpSurfaceContainerLight,
    surfaceContainerHigh = WarpSurfaceContainerHighLight,
    surfaceContainerHighest = WarpSurfaceContainerHighestLight
)

private val DarkColorScheme = darkColorScheme(
    primary = WarpOrangeDark,
    onPrimary = WarpOnOrangeDark,
    primaryContainer = WarpOrangeContainerDark,
    onPrimaryContainer = WarpOnOrangeContainerDark,
    secondary = WarpSecondaryDark,
    onSecondary = WarpOnSecondaryDark,
    secondaryContainer = WarpSecondaryContainerDark,
    onSecondaryContainer = WarpOnSecondaryContainerDark,
    tertiary = WarpTertiaryDark,
    onTertiary = WarpOnTertiaryDark,
    tertiaryContainer = WarpTertiaryContainerDark,
    onTertiaryContainer = WarpOnTertiaryContainerDark,
    error = WarpErrorDark,
    onError = WarpOnErrorDark,
    errorContainer = WarpErrorContainerDark,
    onErrorContainer = WarpOnErrorContainerDark,
    background = WarpBackgroundDark,
    onBackground = WarpOnBackgroundDark,
    surface = WarpSurfaceDark,
    onSurface = WarpOnSurfaceDark,
    surfaceVariant = WarpSurfaceVariantDark,
    onSurfaceVariant = WarpOnSurfaceVariantDark,
    outline = WarpOutlineDark,
    outlineVariant = WarpOutlineVariantDark,
    surfaceContainerLowest = WarpSurfaceContainerLowestDark,
    surfaceContainerLow = WarpSurfaceContainerLowDark,
    surfaceContainer = WarpSurfaceContainerDark,
    surfaceContainerHigh = WarpSurfaceContainerHighDark,
    surfaceContainerHighest = WarpSurfaceContainerHighestDark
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

    MaterialTheme(
        colorScheme = colorScheme,
        typography = GlwarpTypography,
        shapes = GlwarpShapes,
        content = content
    )
}
