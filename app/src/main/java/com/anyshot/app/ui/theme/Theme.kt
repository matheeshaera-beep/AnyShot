package com.anyshot.app.ui.theme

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.anyshot.app.data.AppThemeMode

@Immutable
data class SemanticColors(
    val isDark: Boolean,
    val containerLow: Color,
    val border: Color,
    val mint: Color,
    val mintBg: Color,
    val amber: Color,
    val amberBg: Color,
    val crimson: Color,
    val crimsonBg: Color,
    val cyan: Color,
    val cyanBg: Color,
    val violet: Color,
    val violetBg: Color
)

private val DarkSemantic = SemanticColors(
    isDark = true,
    containerLow = NativeDarkContainer,
    border = NativeDarkBorder,
    mint = DarkMint,
    mintBg = DarkMintBg,
    amber = DarkAmber,
    amberBg = DarkAmberBg,
    crimson = DarkCrimson,
    crimsonBg = DarkCrimsonBg,
    cyan = DarkCyan,
    cyanBg = DarkCyanBg,
    violet = DarkViolet,
    violetBg = DarkVioletBg
)

private val LightSemantic = SemanticColors(
    isDark = false,
    containerLow = NativeLightContainer,
    border = NativeLightBorder,
    mint = LightMint,
    mintBg = LightMintBg,
    amber = LightAmber,
    amberBg = LightAmberBg,
    crimson = LightCrimson,
    crimsonBg = LightCrimsonBg,
    cyan = LightCyan,
    cyanBg = LightCyanBg,
    violet = LightViolet,
    violetBg = LightVioletBg
)

val LocalSemanticColors = staticCompositionLocalOf { DarkSemantic }

private val FallbackDarkScheme = darkColorScheme(
    primary = NativeDarkPrimary,
    onPrimary = NativeDarkOnPrimary,
    primaryContainer = NativeDarkPrimaryContainer,
    onPrimaryContainer = NativeDarkOnPrimaryContainer,
    secondary = DarkMint,
    onSecondary = NativeDarkBg,
    secondaryContainer = DarkMintBg,
    onSecondaryContainer = DarkMint,
    tertiary = DarkAmber,
    onTertiary = NativeDarkBg,
    tertiaryContainer = DarkAmberBg,
    onTertiaryContainer = DarkAmber,
    background = NativeDarkBg,
    onBackground = NativeDarkOnSurface,
    surface = NativeDarkSurface,
    onSurface = NativeDarkOnSurface,
    surfaceVariant = NativeDarkContainer,
    onSurfaceVariant = NativeDarkOnSurfaceVariant,
    outline = NativeDarkOnSurfaceVariant,
    outlineVariant = NativeDarkBorder,
    error = DarkCrimson,
    onError = Color.White,
    errorContainer = DarkCrimsonBg,
    onErrorContainer = DarkCrimson
)

private val FallbackLightScheme = lightColorScheme(
    primary = NativeLightPrimary,
    onPrimary = NativeLightOnPrimary,
    primaryContainer = NativeLightPrimaryContainer,
    onPrimaryContainer = NativeLightOnPrimaryContainer,
    secondary = LightMint,
    onSecondary = Color.White,
    secondaryContainer = LightMintBg,
    onSecondaryContainer = LightMint,
    tertiary = LightAmber,
    onTertiary = Color.White,
    tertiaryContainer = LightAmberBg,
    onTertiaryContainer = LightAmber,
    background = NativeLightBg,
    onBackground = NativeLightOnSurface,
    surface = NativeLightSurface,
    onSurface = NativeLightOnSurface,
    surfaceVariant = NativeLightContainer,
    onSurfaceVariant = NativeLightOnSurfaceVariant,
    outline = NativeLightOnSurfaceVariant,
    outlineVariant = NativeLightBorder,
    error = LightCrimson,
    onError = Color.White,
    errorContainer = LightCrimsonBg,
    onErrorContainer = LightCrimson
)

@Composable
fun AnyShotTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }

    val colorScheme = remember(useDark, context) {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            useDark -> FallbackDarkScheme
            else -> FallbackLightScheme
        }
    }

    val semantic = if (useDark) DarkSemantic else LightSemantic

    CompositionLocalProvider(LocalSemanticColors provides semantic) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}

object AppTheme {
    val semantic: SemanticColors
        @Composable get() = LocalSemanticColors.current
}
