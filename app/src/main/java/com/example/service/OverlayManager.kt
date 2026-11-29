package com.example.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.data.HudPosition
import com.example.data.ScreenshotEntity
import com.example.data.ThumbnailCache
import com.example.data.UserPreferences
import com.example.ui.components.ZenithIconActionPod
import com.example.ui.components.ZenithSprings
import com.example.ui.components.zenithBounceClickable
import com.example.ui.theme.AppTheme
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class OverlayLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val _viewModelStore = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle = lifecycleRegistry
    override val viewModelStore: ViewModelStore = _viewModelStore
    override val savedStateRegistry: SavedStateRegistry = savedStateRegistryController.savedStateRegistry

    fun onCreate() {
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun onStart() = lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    fun onResume() = lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    fun onPause() = lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
    fun onStop() = lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)

    fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        _viewModelStore.clear()
    }
}

/**
 * 120Hz Hardware-Accelerated Native Material 3 Expressive Floating Screenshot HUD.
 * Springs into view immediately on frame 0 via GPU graphicsLayer with pure icon actions.
 */
class OverlayManager(
    private val context: Context,
    private val userPreferences: UserPreferences,
    private val onActionSelected: (ScreenshotEntity, action: OverlayAction) -> Unit,
    private val onOverlayFullyClosed: () -> Unit = {}
) {
    sealed class OverlayAction {
        data object KeepForever : OverlayAction()
        data object DeleteNow : OverlayAction()
        data class DeleteAfter(val minutes: Long) : OverlayAction()
        data object Share : OverlayAction()
        data object Edit : OverlayAction()
        data object Copy : OverlayAction()
        data object OpenViewer : OverlayAction()
        data object Dismiss : OverlayAction()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null

    fun showOverlay(screenshot: ScreenshotEntity) {
        dismissOverlay(notifyClosed = false)

        val settings = userPreferences.settings.value
        val isBottom = settings.hudPosition == HudPosition.BOTTOM_DOCK

        windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        lifecycleOwner = OverlayLifecycleOwner().apply {
            onCreate()
            onStart()
            onResume()
        }

        val density = context.resources.displayMetrics.density
        val maxRefresh = resolveMaxRefreshRate()
        val params = WindowManager.LayoutParams().apply {
            width = WindowManager.LayoutParams.MATCH_PARENT
            height = WindowManager.LayoutParams.WRAP_CONTENT
            type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
            format = PixelFormat.TRANSLUCENT
            gravity = (if (isBottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL
            y = if (isBottom) (22f * density).roundToInt() else (42f * density).roundToInt()
            if (maxRefresh > 60f) {
                preferredRefreshRate = maxRefresh
            }
        }

        val composeView = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)

            setContent {
                MyApplicationTheme(themeMode = settings.themeMode) {
                    val scope = rememberCoroutineScope()
                    val startOffset = if (isBottom) 140f else -140f
                    val enterTranslation = remember { Animatable(startOffset) }
                    val enterScale = remember { Animatable(0.90f) }
                    val enterAlpha = remember { Animatable(0f) }
                    var dismissed by remember { mutableStateOf(false) }

                    // Instant frame-0 GPU spring entrance at native 120Hz
                    LaunchedEffect(Unit) {
                        launch {
                            enterTranslation.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.68f, stiffness = 520f)
                            )
                        }
                        launch {
                            enterScale.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(dampingRatio = 0.70f, stiffness = 540f)
                            )
                        }
                        launch {
                            enterAlpha.animateTo(1f, tween(130))
                        }
                    }

                    fun closeWithSpring(action: OverlayAction?) {
                        if (dismissed) return
                        dismissed = true
                        if (action != null) {
                            onActionSelected(screenshot, action)
                        }
                        scope.launch {
                            launch {
                                enterTranslation.animateTo(
                                    targetValue = if (isBottom) 160f else -160f,
                                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 560f)
                                )
                            }
                            launch { enterScale.animateTo(0.92f, tween(140)) }
                            launch { enterAlpha.animateTo(0f, tween(140)) }
                            delay(150L)
                            dismissOverlay(notifyClosed = true)
                        }
                    }

                    Box(
                        modifier = Modifier.graphicsLayer {
                            translationY = enterTranslation.value
                            scaleX = enterScale.value
                            scaleY = enterScale.value
                            alpha = enterAlpha.value
                        }
                    ) {
                        NativeCaptureActionHud(
                            screenshot = screenshot,
                            isBottom = isBottom,
                            hapticsEnabled = settings.hapticsEnabled,
                            onDeleteNow = { closeWithSpring(OverlayAction.DeleteNow) },
                            onDeleteAfter = { mins -> closeWithSpring(OverlayAction.DeleteAfter(mins)) },
                            onShare = { closeWithSpring(OverlayAction.Share) },
                            onEdit = { closeWithSpring(OverlayAction.Edit) },
                            onCopy = { onActionSelected(screenshot, OverlayAction.Copy) },
                            onKeep = { closeWithSpring(OverlayAction.KeepForever) },
                            onOpenViewer = { closeWithSpring(OverlayAction.OpenViewer) },
                            onDismiss = { closeWithSpring(OverlayAction.Dismiss) }
                        )
                    }
                }
            }
        }

        overlayView = composeView
        try {
            windowManager?.addView(composeView, params)
        } catch (_: Exception) {
            dismissOverlay(notifyClosed = true)
        }
    }

    private fun resolveMaxRefreshRate(): Float {
        return runCatching {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val display = dm.getDisplay(Display.DEFAULT_DISPLAY) ?: return 60f
            display.supportedModes.maxOfOrNull { it.refreshRate } ?: 60f
        }.getOrDefault(60f)
    }

    fun dismissOverlay(notifyClosed: Boolean = false) {
        mainHandler.removeCallbacksAndMessages(null)
        overlayView?.let { view ->
            runCatching { windowManager?.removeView(view) }
            overlayView = null
        }
        lifecycleOwner?.let { owner ->
            owner.onPause()
            owner.onStop()
            owner.onDestroy()
            lifecycleOwner = null
        }
        windowManager = null
        if (notifyClosed) {
            onOverlayFullyClosed()
        }
    }
}

@Composable
private fun NativeCaptureActionHud(
    screenshot: ScreenshotEntity,
    isBottom: Boolean,
    hapticsEnabled: Boolean,
    onDeleteNow: () -> Unit,
    onDeleteAfter: (Long) -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onKeep: () -> Unit,
    onOpenViewer: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val semantic = AppTheme.semantic
    val scope = rememberCoroutineScope()

    var showTimerPicker by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }
    val dragOffsetY = remember { Animatable(0f) }

    // Smooth GPU auto-dismiss bar (9s, pauses while user picks a timer)
    val autoDismissProgress = remember { Animatable(1f) }
    LaunchedEffect(showTimerPicker) {
        if (!showTimerPicker) {
            val remainingMs = (autoDismissProgress.value * 9_000f).toInt().coerceAtLeast(1400)
            autoDismissProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = remainingMs, easing = LinearEasing)
            )
            if (autoDismissProgress.value <= 0.01f) {
                onDismiss()
            }
        }
    }

    var thumbnail by remember(screenshot.uriString) {
        mutableStateOf(
            if (screenshot.uriString.isNotBlank()) ThumbnailCache.getCached("${screenshot.uriString}|160|220") else null
        )
    }
    LaunchedEffect(screenshot.uriString, screenshot.filePath) {
        if (thumbnail == null && (screenshot.uriString.isNotBlank() || screenshot.filePath.isNotBlank())) {
            // Brief retry in case MediaStore just flushed the file
            for (attempt in 0 until 3) {
                val bmp = ThumbnailCache.loadThumbnail(
                    context = context,
                    uriString = screenshot.uriString,
                    filePath = screenshot.filePath,
                    reqWidth = 160,
                    reqHeight = 220
                )
                if (bmp != null) {
                    thumbnail = bmp
                    break
                }
                delay(70L)
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .graphicsLayer {
                translationY = dragOffsetY.value
                alpha = (1f - (abs(dragOffsetY.value) / 250f)).coerceIn(0.35f, 1f)
            }
            .pointerInput(isBottom) {
                detectVerticalDragGestures(
                    onVerticalDrag = { _, dragAmount ->
                        scope.launch {
                            val next = dragOffsetY.value + dragAmount
                            val constrained = if (isBottom) next.coerceIn(-30f, 240f) else next.coerceIn(-240f, 30f)
                            dragOffsetY.snapTo(constrained)
                        }
                    },
                    onDragEnd = {
                        val shouldDismiss = if (isBottom) dragOffsetY.value > 72f else dragOffsetY.value < -72f
                        if (shouldDismiss) {
                            onDismiss()
                        } else {
                            scope.launch { dragOffsetY.animateTo(0f, ZenithSprings.FloatBouncy) }
                        }
                    }
                )
            },
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 16.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            // GPU-scaled drag handle & auto-dismiss progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = autoDismissProgress.value.coerceIn(0f, 1f)
                            }
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Live thumbnail pod
                Box(
                    modifier = Modifier
                        .size(width = 48.dp, height = 62.dp)
                        .zenithBounceClickable(
                            pressedScale = 0.90f,
                            hapticEnabled = hapticsEnabled,
                            onClick = onOpenViewer
                        )
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    thumbnail?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Preview Screenshot",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } ?: Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = "Preview",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Pure icon-only action dock morphing smoothly into timed presets
                AnimatedContent(
                    targetState = showTimerPicker,
                    transitionSpec = {
                        (scaleIn(initialScale = 0.90f, animationSpec = ZenithSprings.FloatBouncy) + fadeIn(tween(130))) togetherWith
                            (scaleOut(targetScale = 0.92f, animationSpec = ZenithSprings.FloatGentle) + fadeOut(tween(110)))
                    },
                    label = "hud_morph",
                    modifier = Modifier.weight(1f)
                ) { timerOpen ->
                    if (!timerOpen) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ZenithIconActionPod(
                                icon = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete Now",
                                containerColor = semantic.crimsonBg,
                                iconTint = semantic.crimson,
                                size = 44.dp,
                                iconSize = 20.dp,
                                cornerRadius = 15.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = onDeleteNow
                            )
                            ZenithIconActionPod(
                                icon = Icons.Rounded.Timer,
                                contentDescription = "Delete in Time",
                                containerColor = semantic.amberBg,
                                iconTint = semantic.amber,
                                size = 44.dp,
                                iconSize = 20.dp,
                                cornerRadius = 15.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = { showTimerPicker = true }
                            )
                            ZenithIconActionPod(
                                icon = Icons.Rounded.Share,
                                contentDescription = "Share",
                                containerColor = semantic.cyanBg,
                                iconTint = semantic.cyan,
                                size = 44.dp,
                                iconSize = 19.dp,
                                cornerRadius = 15.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = onShare
                            )
                            ZenithIconActionPod(
                                icon = Icons.Rounded.Edit,
                                contentDescription = "Edit",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                                size = 44.dp,
                                iconSize = 19.dp,
                                cornerRadius = 15.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = onEdit
                            )
                            ZenithIconActionPod(
                                icon = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = "Copy",
                                containerColor = if (copiedFeedback) semantic.mintBg else MaterialTheme.colorScheme.surfaceVariant,
                                iconTint = if (copiedFeedback) semantic.mint else MaterialTheme.colorScheme.onSurface,
                                size = 44.dp,
                                iconSize = 19.dp,
                                cornerRadius = 15.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = {
                                    onCopy()
                                    copiedFeedback = true
                                    scope.launch {
                                        delay(900L)
                                        copiedFeedback = false
                                    }
                                }
                            )
                            ZenithIconActionPod(
                                icon = Icons.Rounded.BookmarkAdded,
                                contentDescription = "Keep Forever",
                                containerColor = semantic.mintBg,
                                iconTint = semantic.mint,
                                size = 44.dp,
                                iconSize = 20.dp,
                                cornerRadius = 15.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = onKeep
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ZenithIconActionPod(
                                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                iconTint = MaterialTheme.colorScheme.onSurface,
                                size = 42.dp,
                                iconSize = 18.dp,
                                cornerRadius = 14.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = { showTimerPicker = false }
                            )
                            listOf(1L to "1m", 5L to "5m", 15L to "15m", 60L to "1h", 1440L to "24h").forEach { (mins, label) ->
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 44.dp)
                                        .zenithBounceClickable(
                                            pressedScale = 0.88f,
                                            hapticEnabled = hapticsEnabled,
                                            onClick = { onDeleteAfter(mins) }
                                        )
                                        .clip(RoundedCornerShape(14.dp)),
                                    shape = RoundedCornerShape(14.dp),
                                    color = semantic.amberBg
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                                            color = semantic.amber
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
