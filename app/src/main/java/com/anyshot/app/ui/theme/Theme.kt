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
    primary = Color(0xFFA8C7FA),
    onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF1A3A6E),
    onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFF6DD5B0),
    onSecondary = Color(0xFF003828),
    secondaryContainer = Color(0xFF104232),
    onSecondaryContainer = Color(0xFFA6F2D1),
    tertiary = Color(0xFFFFCA6A),
    onTertiary = Color(0xFF422C00),
    tertiaryContainer = Color(0xFF533906),
    onTertiaryContainer = Color(0xFFFFE2AD),
    background = Color(0xFF0D0F14),
    onBackground = Color(0xFFF0F2F8),
    surface = Color(0xFF11141B),
    onSurface = Color(0xFFF0F2F8),
    surfaceVariant = Color(0xFF212632),
    onSurfaceVariant = Color(0xFFA2ABBD),
    surfaceContainerLowest = Color(0xFF090B0F),
    surfaceContainerLow = Color(0xFF151922),
    surfaceContainer = Color(0xFF1B202B),
    surfaceContainerHigh = Color(0xFF242A37),
    surfaceContainerHighest = Color(0xFF2E3545),
    outline = Color(0xFF7B8498),
    outlineVariant = Color(0xFF2E3545),
    error = DarkCrimson,
    onError = Color(0xFF690005),
    errorContainer = DarkCrimsonBg,
    onErrorContainer = Color(0xFFFFDAD6)
)

private val FallbackLightScheme = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD8E6FF),
    onPrimaryContainer = Color(0xFF001B47),
    secondary = Color(0xFF0F8B5F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC8F3DE),
    onSecondaryContainer = Color(0xFF002114),
    tertiary = Color(0xFFB46900),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE5B8),
    onTertiaryContainer = Color(0xFF331B00),
    background = Color(0xFFF6F7FC),
    onBackground = Color(0xFF141821),
    surface = Color(0xFFF6F7FC),
    onSurface = Color(0xFF141821),
    surfaceVariant = Color(0xFFE5E9F3),
    onSurfaceVariant = Color(0xFF525B6E),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEEF1F9),
    surfaceContainerHigh = Color(0xFFE4E9F4),
    surfaceContainerHighest = Color(0xFFD9E0EF),
    outline = Color(0xFF737C8F),
    outlineVariant = Color(0xFFD2D8E6),
    error = LightCrimson,
    onError = Color(0xFFFFFFFF),
    errorContainer = LightCrimsonBg,
    onErrorContainer = Color(0xFF410002)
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
        val base = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            useDark -> FallbackDarkScheme
            else -> FallbackLightScheme
        }
        if (useDark) {
            // Deepen canvas and elevate container steps so every card, chip, and widget pops clearly in dark mode
            base.copy(
                background = androidx.compose.ui.graphics.lerp(base.background, Color(0xFF07080B), 0.55f),
                surface = androidx.compose.ui.graphics.lerp(base.surface, Color(0xFF0B0D12), 0.45f),
                surfaceContainerLowest = androidx.compose.ui.graphics.lerp(base.surfaceContainerLowest, Color(0xFF050608), 0.50f),
                surfaceContainerLow = androidx.compose.ui.graphics.lerp(base.surfaceContainer, Color.White, 0.04f),
                surfaceContainer = androidx.compose.ui.graphics.lerp(base.surfaceContainerHigh, Color.White, 0.05f),
                surfaceContainerHigh = androidx.compose.ui.graphics.lerp(base.surfaceContainerHighest, Color.White, 0.06f),
                surfaceContainerHighest = androidx.compose.ui.graphics.lerp(base.surfaceContainerHighest, Color.White, 0.12f),
                outlineVariant = androidx.compose.ui.graphics.lerp(base.outlineVariant, Color.White, 0.14f),
                onSurfaceVariant = androidx.compose.ui.graphics.lerp(base.onSurfaceVariant, Color.White, 0.14f)
            )
        } else {
            // Give light mode a subtle Material You tonal canvas so crisp elevated cards & widgets stand out unmistakably
            base.copy(
                background = androidx.compose.ui.graphics.lerp(base.surfaceContainer, base.background, 0.35f),
                surface = androidx.compose.ui.graphics.lerp(base.surfaceContainer, base.surface, 0.35f),
                surfaceContainerLowest = Color.White,
                surfaceContainerLow = Color.White,
                surfaceContainer = androidx.compose.ui.graphics.lerp(base.surfaceContainer, base.primary, 0.03f),
                surfaceContainerHigh = androidx.compose.ui.graphics.lerp(base.surfaceContainerHigh, base.primary, 0.05f),
                surfaceContainerHighest = androidx.compose.ui.graphics.lerp(base.surfaceContainerHighest, base.primary, 0.07f),
                outlineVariant = androidx.compose.ui.graphics.lerp(base.outlineVariant, Color.Black, 0.10f),
                onSurfaceVariant = androidx.compose.ui.graphics.lerp(base.onSurfaceVariant, Color.Black, 0.12f)
            )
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
