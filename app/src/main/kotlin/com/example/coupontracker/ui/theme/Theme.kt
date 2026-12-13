package com.example.coupontracker.ui.theme

import android.app.Activity
import android.os.Build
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.example.coupontracker.util.ThemeMode

private val BrandDarkColors = BrandColors.Dark.toMaterialColors(dark = true)
private val BrandLightColors = BrandColors.Light.toMaterialColors(dark = false)

private fun BrandColors.Palette.toMaterialColors(dark: Boolean): ColorScheme {
    val opposite = if (dark) BrandColors.Light else BrandColors.Dark
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = Accent,
        onPrimary = OnAccent,
        primaryContainer = AccentContainer,
        onPrimaryContainer = OnSurface,
        inversePrimary = opposite.Accent,
        secondary = AccentVariant,
        onSecondary = OnAccent,
        secondaryContainer = SurfaceVariant,
        onSecondaryContainer = OnSurface,
        tertiary = OnSurfaceVariant,
        onTertiary = OnAccent,
        tertiaryContainer = SurfaceElevated,
        onTertiaryContainer = OnSurface,
        background = Background,
        onBackground = OnBackground,
        surface = Surface,
        onSurface = OnSurface,
        surfaceVariant = SurfaceVariant,
        onSurfaceVariant = OnSurfaceVariant,
        surfaceTint = AccentVariant,
        inverseSurface = opposite.Surface,
        inverseOnSurface = opposite.OnSurface,
        error = Error,
        onError = OnError,
        errorContainer = ErrorContainer,
        onErrorContainer = OnErrorContainer,
        outline = Stroke,
        outlineVariant = Divider,
        scrim = Color.Black,
        surfaceBright = if (dark) Highlight else Surface,
        surfaceDim = if (dark) Background else Highlight,
        surfaceContainerLowest = if (dark) Background else Surface,
        surfaceContainerLow = if (dark) Surface else Background,
        surfaceContainer = if (dark) SurfaceElevated else Background,
        surfaceContainerHigh = SurfaceVariant,
        surfaceContainerHighest = Highlight,
    )
}

@Composable
fun CouponTrackerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val useDarkTheme = when (themeMode) {
        ThemeMode.LIGHT  -> false
        ThemeMode.DARK   -> true
        ThemeMode.SYSTEM -> darkTheme
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (useDarkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        useDarkTheme -> BrandDarkColors
        else         -> BrandLightColors
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view)
                .isAppearanceLightStatusBars = !useDarkTheme
        }
    }

    val palette = if (useDarkTheme) BrandColors.Dark else BrandColors.Light
    CompositionLocalProvider(LocalBrandPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = Shapes,
            content = content,
        )
    }
}
