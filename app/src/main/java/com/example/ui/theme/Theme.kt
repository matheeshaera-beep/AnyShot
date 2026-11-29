package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.data.AppThemeMode

@Immutable
data class DarkroomExtendedColors(
    val isDark: Boolean,
    val recessedSurface: Color,
    val elevatedSurface: Color,
    val gridDot: Color,
    val hairline: Color,
    val signalMint: Color,
    val signalMintBg: Color,
    val signalAmber: Color,
    val signalAmberBg: Color,
    val signalCrimson: Color,
    val signalCrimsonBg: Color,
    val signalCyan: Color,
    val signalCyanBg: Color,
    val signalVermilion: Color,
    val signalVermilionBg: Color
)

private val DarkExtended = DarkroomExtendedColors(
    isDark = true,
    recessedSurface = ObsidianRecessed,
    elevatedSurface = ObsidianElevated,
    gridDot = ObsidianGridDot,
    hairline = ObsidianHairline,
    signalMint = PhosphorMint,
    signalMintBg = PhosphorMintBg,
    signalAmber = AmberVolt,
    signalAmberBg = AmberVoltBg,
    signalCrimson = CrimsonAlert,
    signalCrimsonBg = CrimsonAlertBg,
    signalCyan = CyanTelemetry,
    signalCyanBg = CyanTelemetryBg,
    signalVermilion = ShutterVermilion,
    signalVermilionBg = ShutterVermilionDeep
)

private val LightExtended = DarkroomExtendedColors(
    isDark = false,
    recessedSurface = ArchivalRecessed,
    elevatedSurface = ArchivalElevated,
    gridDot = ArchivalGridDot,
    hairline = ArchivalHairline,
    signalMint = LightMint,
    signalMintBg = LightMintBg,
    signalAmber = LightAmber,
    signalAmberBg = LightAmberBg,
    signalCrimson = LightCrimson,
    signalCrimsonBg = LightCrimsonBg,
    signalCyan = LightCyan,
    signalCyanBg = LightCyanBg,
    signalVermilion = LightVermilion,
    signalVermilionBg = LightVermilionBg
)

val LocalDarkroomColors = staticCompositionLocalOf { DarkExtended }

private val DarkroomColorScheme = darkColorScheme(
    primary = ShutterVermilion,
    onPrimary = Color.White,
    primaryContainer = ShutterVermilionDeep,
    onPrimaryContainer = ShutterVermilionBright,
    secondary = PhosphorMint,
    onSecondary = ObsidianVoid,
    secondaryContainer = PhosphorMintBg,
    onSecondaryContainer = PhosphorMint,
    tertiary = AmberVolt,
    onTertiary = ObsidianVoid,
    tertiaryContainer = AmberVoltBg,
    onTertiaryContainer = AmberVolt,
    background = ObsidianVoid,
    onBackground = ChalkWhite,
    surface = ObsidianChassis,
    onSurface = ChalkWhite,
    surfaceVariant = ObsidianRecessed,
    onSurfaceVariant = SteelMuted,
    outline = SlateSubtle,
    outlineVariant = ObsidianHairline,
    error = CrimsonAlert,
    onError = Color.White,
    errorContainer = CrimsonAlertBg,
    onErrorContainer = CrimsonAlert
)

private val DaylightColorScheme = lightColorScheme(
    primary = LightVermilion,
    onPrimary = Color.White,
    primaryContainer = LightVermilionBg,
    onPrimaryContainer = LightVermilion,
    secondary = LightMint,
    onSecondary = Color.White,
    secondaryContainer = LightMintBg,
    onSecondaryContainer = LightMint,
    tertiary = LightAmber,
    onTertiary = Color.White,
    tertiaryContainer = LightAmberBg,
    onTertiaryContainer = LightAmber,
    background = ArchivalPaper,
    onBackground = CarbonInk,
    surface = ArchivalCard,
    onSurface = CarbonInk,
    surfaceVariant = ArchivalRecessed,
    onSurfaceVariant = GraphiteMuted,
    outline = AshSubtle,
    outlineVariant = ArchivalHairline,
    error = LightCrimson,
    onError = Color.White,
    errorContainer = LightCrimsonBg,
    onErrorContainer = LightCrimson
)

@Composable
fun MyApplicationTheme(
    themeMode: AppThemeMode = AppThemeMode.DARKROOM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.DARKROOM -> true
        AppThemeMode.DAYLIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }

    val colorScheme = if (useDark) DarkroomColorScheme else DaylightColorScheme
    val extended = if (useDark) DarkExtended else LightExtended

    CompositionLocalProvider(LocalDarkroomColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}

object DarkroomTheme {
    val colors: DarkroomExtendedColors
        @Composable get() = LocalDarkroomColors.current
}
