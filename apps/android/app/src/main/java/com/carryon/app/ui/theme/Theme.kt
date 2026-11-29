/*
 * Theme.kt — "The Relay Studio" design system for Carry-On on Android.
 *
 * Matches the macOS Relay Studio token-for-token:
 *  - ONE locked accent: International Relay Vermilion (#FF4F17 light / #FF6433 dark).
 *  - ONE warm neutral ladder: Alabaster surround (#F5F3EE) & elevated white sheets
 *    in Light; Deep Charcoal surround (#0B0B0C) & raised graphite sheets in Dark.
 *  - Semantic status only: Active Writer Emerald, Read-Only Lock Amber, Error Crimson.
 *  - Archival warm white paper artboard (#FFFDF9) with #E6E2D8 dot grid.
 *  - ONE shape scale: CircleShape pills, 24.dp hero/artboard, 14.dp inset cards, 10.dp inputs.
 *
 * Dynamic color (Material You) is OFF by default so both platforms feel like one
 * unified product and CI screenshots stay deterministic.
 */
package com.carryon.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

val LightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFFFF4F17),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE6DC),
    onPrimaryContainer = Color(0xFF4A1200),
    secondary = Color(0xFF6B6862),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE4E0D7),
    onSecondaryContainer = Color(0xFF141413),
    tertiary = Color(0xFF4A4843),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFECE9E2),
    onTertiaryContainer = Color(0xFF141413),
    error = Color(0xFFFF3B30),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE5E3),
    onErrorContainer = Color(0xFF6E0E08),
    background = Color(0xFFF5F3EE),
    onBackground = Color(0xFF141413),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141413),
    surfaceVariant = Color(0xFFECE9E2),
    onSurfaceVariant = Color(0xFF6B6862),
    surfaceTint = Color(0xFFFF4F17),
    inverseSurface = Color(0xFF141413),
    inverseOnSurface = Color(0xFFF5F3EE),
    inversePrimary = Color(0xFFFF6433),
    outline = Color(0x29141413),
    outlineVariant = Color(0x14141413),
    scrim = Color(0x66000000),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE4E0D7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFECE9E2),
    surfaceContainer = Color(0xFFE4E0D7),
    surfaceContainerHigh = Color(0xFFDDD8CE),
    surfaceContainerHighest = Color(0xFFD5CFC4),
)

val DarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFFF6433),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF4D1A08),
    onPrimaryContainer = Color(0xFFFFD6C7),
    secondary = Color(0xFF9A968E),
    onSecondary = Color(0xFF0B0B0C),
    secondaryContainer = Color(0xFF2C2C30),
    onSecondaryContainer = Color(0xFFF6F5F1),
    tertiary = Color(0xFFC7C3BA),
    onTertiary = Color(0xFF171719),
    tertiaryContainer = Color(0xFF222225),
    onTertiaryContainer = Color(0xFFF6F5F1),
    error = Color(0xFFFF453A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF471512),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0B0B0C),
    onBackground = Color(0xFFF6F5F1),
    surface = Color(0xFF171719),
    onSurface = Color(0xFFF6F5F1),
    surfaceVariant = Color(0xFF222225),
    onSurfaceVariant = Color(0xFF9A968E),
    surfaceTint = Color(0xFFFF6433),
    inverseSurface = Color(0xFFF6F5F1),
    inverseOnSurface = Color(0xFF141413),
    inversePrimary = Color(0xFFFF4F17),
    outline = Color(0x2EFFFFFF),
    outlineVariant = Color(0x1CFFFFFF),
    scrim = Color(0x88000000),
    surfaceBright = Color(0xFF2C2C30),
    surfaceDim = Color(0xFF0B0B0C),
    surfaceContainerLowest = Color(0xFF171719),
    surfaceContainerLow = Color(0xFF222225),
    surfaceContainer = Color(0xFF2C2C30),
    surfaceContainerHigh = Color(0xFF35353A),
    surfaceContainerHighest = Color(0xFF3E3E44),
)

/** Semantic status colors (M3 has no success/warning roles). */
@Immutable
data class StatusColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
)

private val LightStatus = StatusColors(
    success = Color(0xFF28CD41),
    onSuccess = Color(0xFFFFFFFF),
    successContainer = Color(0x1F28CD41),
    onSuccessContainer = Color(0xFF147A24),
    warning = Color(0xFFFF9500),
    onWarning = Color(0xFFFFFFFF),
    warningContainer = Color(0x24FF9500),
    onWarningContainer = Color(0xFF9E5B00),
)

private val DarkStatus = StatusColors(
    success = Color(0xFF30D158),
    onSuccess = Color(0xFF052E10),
    successContainer = Color(0x2930D158),
    onSuccessContainer = Color(0xFF5BE27B),
    warning = Color(0xFFFF9F0A),
    onWarning = Color(0xFF382000),
    warningContainer = Color(0x2EFF9F0A),
    onWarningContainer = Color(0xFFFFB340),
)

/**
 * Extended Relay Studio tokens for tactile Cupertino surfaces, archival paper
 * artboards, translucent docks, and semantic accents.
 */
@Immutable
data class RelayColors(
    val isDark: Boolean,
    val accent: Color,
    val surround: Color,
    val elevatedSheet: Color,
    val secondarySurface: Color,
    val tintedPill: Color,
    val frostedDock: Color,
    val frostedTabBar: Color,
    val hairline: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val paperBackground: Color,
    val paperDotGrid: Color,
    val emerald: Color,
    val amber: Color,
    val crimson: Color,
)

private val LightRelayColors = RelayColors(
    isDark = false,
    accent = Color(0xFFFF4F17),
    surround = Color(0xFFF5F3EE),
    elevatedSheet = Color(0xFFFFFFFF),
    secondarySurface = Color(0xFFECE9E2),
    tintedPill = Color(0xFFE4E0D7),
    frostedDock = Color(0xF5FFFFFF),
    frostedTabBar = Color(0xF2F5F3EE),
    hairline = Color(0x14141413),
    inkPrimary = Color(0xFF141413),
    inkSecondary = Color(0xFF6B6862),
    paperBackground = Color(0xFFFFFDF9),
    paperDotGrid = Color(0xFFE6E2D8),
    emerald = Color(0xFF28CD41),
    amber = Color(0xFFFF9500),
    crimson = Color(0xFFFF3B30),
)

private val DarkRelayColors = RelayColors(
    isDark = true,
    accent = Color(0xFFFF6433),
    surround = Color(0xFF0B0B0C),
    elevatedSheet = Color(0xFF171719),
    secondarySurface = Color(0xFF222225),
    tintedPill = Color(0xFF2C2C30),
    frostedDock = Color(0xF0171719),
    frostedTabBar = Color(0xF00B0B0C),
    hairline = Color(0x1CFFFFFF),
    inkPrimary = Color(0xFFF6F5F1),
    inkSecondary = Color(0xFF9A968E),
    paperBackground = Color(0xFFFFFDF9),
    paperDotGrid = Color(0xFFE6E2D8),
    emerald = Color(0xFF30D158),
    amber = Color(0xFFFF9F0A),
    crimson = Color(0xFFFF453A),
)

val LocalStatusColors = staticCompositionLocalOf { LightStatus }
val LocalRelayColors = staticCompositionLocalOf { LightRelayColors }

/**
 * ONE locked shape scale across Carry-On:
 *  - small (10.dp): compact badges & inputs
 *  - medium (14.dp): grouped inset cards & rows
 *  - large (24.dp): artboards & hero cards
 *  - actions & pills: CircleShape
 */
val CarryOnShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun CarryOnTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Material You is opt-in: brand colors by default (stable screenshots).
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkScheme
        else -> LightScheme
    }
    CompositionLocalProvider(
        LocalStatusColors provides if (darkTheme) DarkStatus else LightStatus,
        LocalRelayColors provides if (darkTheme) DarkRelayColors else LightRelayColors,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CarryOnTypography,
            shapes = CarryOnShapes,
            content = content,
        )
    }
}
