package com.anyshot.app.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anyshot.app.R
import com.anyshot.app.data.HudBackdropStyle
import android.net.Uri
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import java.io.File
import com.anyshot.app.ui.components.LiquidGlass.liquidGlassChrome
import com.anyshot.app.ui.components.LiquidGlass.liquidGlassSurface
import com.anyshot.app.ui.theme.JetBrainsMonoFamily
import com.anyshot.app.ui.theme.LocalIsDarkTheme
import com.anyshot.app.ui.theme.LocalLiquidGlassEnabled
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * 4-tab primary navigation for AnyShot: Vault, Search, Rules, Settings.
 */
enum class AppTab(
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int?,
    val testTag: String
) {
    VAULT(R.string.nav_vault, R.drawable.ic_ui_vault, "nav_tab_vault"),
    SEARCH(R.string.nav_search, null, "nav_tab_search"),
    RULES(R.string.nav_rules, R.drawable.ic_ui_rules, "nav_tab_rules"),
    SETTINGS(R.string.nav_settings, null, "nav_tab_settings")
}

private val SectionCardShape = RoundedCornerShape(24.dp)

@Composable
private fun AppTabIcon(
    tab: AppTab,
    contentDescription: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    when {
        tab.iconRes != null -> Icon(
            painter = painterResource(tab.iconRes),
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier
        )
        tab == AppTab.SEARCH -> Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier
        )
        else -> Icon(
            imageVector = Icons.Rounded.Settings,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier
        )
    }
}

/**
 * Zenith-style Floating Pill Navigation Bar with Apple iOS 26 Liquid Glass refraction,
 * touch-reactive optical specular glide, luminous active glass pill, and calm low-overshoot springs.
 */
@Composable
fun FloatingNavDock(
    selectedTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = MaterialTheme.colorScheme.background
    val scrimBrush = remember(bgColor) {
        Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.35f to bgColor.copy(alpha = 0.72f),
            0.78f to bgColor.copy(alpha = 0.94f),
            1.0f to bgColor
        )
    }

    val glassOn = LocalLiquidGlassEnabled.current
    val darkOn = LocalIsDarkTheme.current
    val activeGlassRim = remember(darkOn) {
        if (darkOn) {
            Brush.linearGradient(
                0.0f to Color(0x90FFFFFF),
                0.5f to Color(0x1EFFFFFF),
                1.0f to Color(0x50A8C7FA)
            )
        } else {
            Brush.linearGradient(
                0.0f to Color(0xF5FFFFFF),
                0.5f to Color(0x40FFFFFF),
                1.0f to Color(0x6690B8F8)
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(if (glassOn) Modifier else Modifier.background(scrimBrush))
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = if (glassOn) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
            tonalElevation = if (glassOn) 0.dp else 6.dp,
            shadowElevation = if (glassOn) 0.dp else 6.dp,
            border = if (glassOn) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = if (glassOn) {
                Modifier.liquidGlassChrome(
                    style = HudBackdropStyle.LIQUID_GLASS,
                    blurStrength = 0.85f,
                    shape = CircleShape,
                    cornerRadius = 32.dp,
                    darkTheme = darkOn,
                    solidColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    solidBorder = MaterialTheme.colorScheme.outlineVariant,
                    accentTintColor = MaterialTheme.colorScheme.primaryContainer,
                    enableTouchSpecular = true
                )
            } else {
                Modifier
            }
        ) {
            Row(
                modifier = Modifier.padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppTab.entries.forEach { tab ->
                    val selected = tab == selectedTab
                    val label = stringResource(tab.labelRes)
                    val targetPillBg = when {
                        !selected -> Color.Transparent
                        glassOn && darkOn -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                        glassOn && !darkOn -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.86f)
                        else -> MaterialTheme.colorScheme.primaryContainer
                    }
                    val pillBgState = animateColorAsState(
                        targetValue = targetPillBg,
                        animationSpec = ZenithSprings.ExpressiveColor,
                        label = "dock_bg"
                    )
                    val iconScaleState = animateFloatAsState(
                        targetValue = if (selected) 1.04f else 0.96f,
                        animationSpec = ZenithSprings.ExpressiveFastSpatial,
                        label = "dock_icon_scale"
                    )
                    val contentColor = when {
                        selected -> MaterialTheme.colorScheme.onPrimaryContainer
                        glassOn && !darkOn -> Color(0xFF141821)
                        glassOn && darkOn -> Color.White.copy(alpha = 0.92f)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Row(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(CircleShape)
                            .drawBehind { drawRect(pillBgState.value) }
                            .then(
                                if (selected && glassOn) Modifier.border(0.9.dp, activeGlassRim, CircleShape)
                                else Modifier
                            )
                            .testTag(tab.testTag)
                            .zenithBounceClickable(
                                pressedScale = 0.94f,
                                onClick = { onSelectTab(tab) }
                            )
                            .padding(horizontal = if (selected) 16.dp else 13.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        AppTabIcon(
                            tab = tab,
                            contentDescription = label,
                            tint = contentColor,
                            modifier = Modifier
                                .size(21.dp)
                                .graphicsLayer {
                                    val s = iconScaleState.value
                                    scaleX = s
                                    scaleY = s
                                }
                        )
                        AnimatedVisibility(
                            visible = selected,
                            enter = fadeIn() + expandHorizontally(
                                animationSpec = spring(dampingRatio = 0.82f, stiffness = 480f)
                            ),
                            exit = fadeOut() + shrinkHorizontally(
                                animationSpec = spring(dampingRatio = 0.88f, stiffness = 520f)
                            )
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 7.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdaptiveNavRail(
    selectedTab: AppTab,
    onSelectTab: (AppTab) -> Unit
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        AppTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            val label = stringResource(tab.labelRes)
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                icon = {
                    AppTabIcon(
                        tab = tab,
                        contentDescription = label,
                        tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                },
                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                modifier = Modifier.testTag(tab.testTag)
            )
        }
    }
}

@Composable
fun NativeSectionLabel(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 8.dp, bottom = 8.dp, top = 4.dp)
    )
}

@Composable
fun NativeSectionCard(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val glassOn = LocalLiquidGlassEnabled.current
    val darkOn = LocalIsDarkTheme.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassSurface(
                enabled = glassOn,
                shape = SectionCardShape,
                darkTheme = darkOn,
                fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
                fallbackBorder = Color.Transparent
            )
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun StatusPill(
    label: String,
    color: Color,
    bgColor: Color,
    modifier: Modifier = Modifier,
    mono: Boolean = false
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (LocalLiquidGlassEnabled.current) Color.Transparent else bgColor)
            .glassFinish(24.dp, bgColor)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = if (mono) JetBrainsMonoFamily else MaterialTheme.typography.labelSmall.fontFamily,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = if (mono) "tnum" else null
            ),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ScreenshotThumbnail(
    uriString: String,
    filePath: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    reqWidth: Int = 280,
    reqHeight: Int = 360,
    fileSizeBytes: Long = 0L
) {
    val context = LocalContext.current
    val modelData = remember(uriString, filePath) {
        when {
            uriString.isNotBlank() -> runCatching { Uri.parse(uriString) }.getOrNull()
            filePath.isNotBlank() -> File(filePath)
            else -> null
        }
    }
    val imageRequest = remember(modelData, reqWidth, reqHeight, fileSizeBytes) {
        ImageRequest.Builder(context)
            .data(modelData)
            .size(reqWidth, reqHeight)
            .allowRgb565(true)
            .diskCachePolicy(CachePolicy.DISABLED)
            .memoryCacheKey("${modelData}_${fileSizeBytes}_${reqWidth}x$reqHeight")
            .crossfade(160)
            .build()
    }

    val boxModifier = if (cornerRadius > 0.dp) {
        val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    } else {
        modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)
    }

    Box(
        modifier = boxModifier,
        contentAlignment = Alignment.Center
    ) {
        if (modelData != null) {
            AsyncImage(
                model = imageRequest,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_hud_image),
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

fun formatCountdown(targetTimeMillis: Long, nowMillis: Long): String {
    val remainingMs = targetTimeMillis - nowMillis
    if (remainingMs <= 0L) return "Expired"
    val remainingSec = (remainingMs + 999L) / 1000L
    val hours = remainingSec / 3600L
    val mins = (remainingSec % 3600L) / 60L
    val secs = remainingSec % 60L
    return when {
        hours >= 24L -> "${hours / 24L}d ${hours % 24L}h"
        hours > 0L -> "${hours}h ${mins}m"
        mins > 0L -> String.format(Locale.US, "%dm %02ds", mins, secs)
        else -> "${secs}s"
    }
}

private val timestampFormatter = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("MMM d · h:mm a", Locale.getDefault())
}

fun formatTimestamp(epochMillis: Long): String {
    return timestampFormatter.get()?.format(Date(epochMillis)).orEmpty()
}

fun formatTimerPresetLabel(minutes: Long): String = when (minutes) {
    0L -> "Ask"
    1L -> "1m"
    5L -> "5m"
    15L -> "15m"
    60L -> "1h"
    1440L -> "24h"
    else -> "${minutes}m"
}
