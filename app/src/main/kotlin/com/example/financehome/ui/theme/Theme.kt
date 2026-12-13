/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     The "style wrapper" that puts Color.kt (colors) and Type.kt (fonts/text sizes) together into
 *     one Material 3 theme called [FinanceHomeTheme].
 * (b) How it connects to the rest of the app:
 *     - MainActivity.kt wraps AppNavigation inside FinanceHomeTheme { ... }. Because of that, any
 *       screen or button anywhere in the app can read MaterialTheme.colorScheme.primary or
 *       MaterialTheme.typography.bodyLarge and automatically match the app's Light or Dark mode.
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: you can change "dynamicColor: Boolean = false" to "true" if you want
 *       Android 12+ phones to tint the app using the user's wallpaper colors instead of FinanceHome's
 *       teal palette, or tweak which Color.kt values map to LightColorScheme / DarkColorScheme.
 *     - Leave alone: the function name [FinanceHomeTheme] and its parameter names.
 */
package com.example.financehome.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext

// Maps our dark-mode color constants from Color.kt into Material 3's standard color slots.
private val DarkColorScheme = darkColorScheme(
    primary = md_theme_dark_primary,
    onPrimary = md_theme_dark_onPrimary,
    primaryContainer = md_theme_dark_primaryContainer,
    onPrimaryContainer = md_theme_dark_onPrimaryContainer,
    secondary = md_theme_dark_secondary,
    onSecondary = md_theme_dark_onSecondary,
    secondaryContainer = md_theme_dark_secondaryContainer,
    onSecondaryContainer = md_theme_dark_onSecondaryContainer,
    tertiary = md_theme_dark_tertiary,
    onTertiary = md_theme_dark_onTertiary,
    tertiaryContainer = md_theme_dark_tertiaryContainer,
    onTertiaryContainer = md_theme_dark_onTertiaryContainer,
    error = md_theme_dark_error,
    onError = md_theme_dark_onError,
    errorContainer = md_theme_dark_errorContainer,
    onErrorContainer = md_theme_dark_onErrorContainer,
    background = md_theme_dark_background,
    onBackground = md_theme_dark_onBackground,
    surface = md_theme_dark_surface,
    onSurface = md_theme_dark_onSurface,
    surfaceVariant = md_theme_dark_surfaceVariant,
    onSurfaceVariant = md_theme_dark_onSurfaceVariant,
    outline = md_theme_dark_outline,
    outlineVariant = md_theme_dark_outlineVariant,
    inverseSurface = md_theme_dark_inverseSurface,
    inverseOnSurface = md_theme_dark_inverseOnSurface,
    inversePrimary = md_theme_dark_inversePrimary
)

// Maps our light-mode color constants from Color.kt into Material 3's standard color slots.
private val LightColorScheme = lightColorScheme(
    primary = md_theme_light_primary,
    onPrimary = md_theme_light_onPrimary,
    primaryContainer = md_theme_light_primaryContainer,
    onPrimaryContainer = md_theme_light_onPrimaryContainer,
    secondary = md_theme_light_secondary,
    onSecondary = md_theme_light_onSecondary,
    secondaryContainer = md_theme_light_secondaryContainer,
    onSecondaryContainer = md_theme_light_onSecondaryContainer,
    tertiary = md_theme_light_tertiary,
    onTertiary = md_theme_light_onTertiary,
    tertiaryContainer = md_theme_light_tertiaryContainer,
    onTertiaryContainer = md_theme_light_onTertiaryContainer,
    error = md_theme_light_error,
    onError = md_theme_light_onError,
    errorContainer = md_theme_light_errorContainer,
    onErrorContainer = md_theme_light_onErrorContainer,
    background = md_theme_light_background,
    onBackground = md_theme_light_onBackground,
    surface = md_theme_light_surface,
    onSurface = md_theme_light_onSurface,
    surfaceVariant = md_theme_light_surfaceVariant,
    onSurfaceVariant = md_theme_light_onSurfaceVariant,
    outline = md_theme_light_outline,
    outlineVariant = md_theme_light_outlineVariant,
    inverseSurface = md_theme_light_inverseSurface,
    inverseOnSurface = md_theme_light_inverseOnSurface,
    inversePrimary = md_theme_light_inversePrimary
)

/**
 * Wraps any Jetpack Compose UI tree so it inherits FinanceHome's shared colors and typography.
 *
 * @param darkTheme Whether to use dark colors; defaults to matching the phone's system setting.
 * @param dynamicColor Whether to pull colors from the user's wallpaper on Android 12+ (disabled
 *                     by default so the brand teal palette stays consistent).
 * @param content The screens/components drawn inside this theme wrapper.
 */
@Composable
fun FinanceHomeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    // Choose dynamic wallpaper colors (Android 12+), DarkColorScheme, or LightColorScheme.
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val semanticColors = if (darkTheme) DarkFinanceSemanticColors else LightFinanceSemanticColors

    // CompositionLocalProvider + MaterialTheme shares semantic finance colors, colorScheme, and Typography.
    CompositionLocalProvider(LocalFinanceSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}

/**
 * Convenience accessor for FinanceHome's Light/Dark-aware semantic colors (income, expense, warning).
 * Use `MaterialTheme.financeColors.income` in composables instead of hardcoded light-only constants.
 */
val MaterialTheme.financeColors: FinanceSemanticColors
    @Composable
    @ReadOnlyComposable
    get() = LocalFinanceSemanticColors.current
