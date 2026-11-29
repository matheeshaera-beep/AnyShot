package com.example.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.unit.IntOffset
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
import com.example.ui.components.viewfinderBrackets
import com.example.ui.components.zenithBounceClickable
import com.example.ui.theme.DarkroomTheme
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
 * Expressive Icon-Only Floating Screenshot Action HUD.
 * Docks cleanly over the bottom screenshot preview area (or top island) with Zenith spring physics,
 * pure icon actions (Delete, Timer, Share, Edit, Copy, Keep), and swipe-to-dismiss.
 */
class OverlayManager(
    private val context: Context,
    private val userPreferences: UserPreferences,
    private val onActionSelected: (ScreenshotEntity, action: OverlayAction) -> Unit,
    private val onOverlayFullyClosed: () -> Unit = {}
) {
    sealed class OverlayAction {
        object KeepForever : OverlayAction()
        object DeleteNow : OverlayAction()
        data class DeleteAfter(val minutes: Long) : OverlayAction()
        object Share : OverlayAction()
        object Edit : OverlayAction()
        object Copy : OverlayAction()
        object OpenViewer : OverlayAction()
        object Dismiss : OverlayAction()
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
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            format = PixelFormat.TRANSLUCENT
            gravity = (if (isBottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL
            y = if (isBottom) (22f * density).roundToInt() else (44f * density).roundToInt()
        }

        val composeView = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)

            setContent {
                MyApplicationTheme(themeMode = settings.themeMode) {
                    var visible by remember { mutableStateOf(false) }
                    var dismissed by remember { mutableStateOf(false) }

                    LaunchedEffect(Unit) {
                        visible = true
                    }

                    fun closeWithSpring(action: OverlayAction?) {
                        if (dismissed) return
                        dismissed = true
                        if (action != null) {
                            onActionSelected(screenshot, action)
                        }
                        visible = false
                        mainHandler.postDelayed({
                            dismissOverlay(notifyClosed = true)
                        }, 260L)
                    }

                    AnimatedVisibility(
                        visible = visible,
                        enter = slideInVertically(
                            initialOffsetY = { if (isBottom) it else -it },
                            animationSpec = spring(
                                dampingRatio = 0.68f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        ) + scaleIn(
                            initialScale = 0.88f,
                            animationSpec = spring(
                                dampingRatio = 0.72f,
                                stiffness = Spring.StiffnessMedium
                            )
                        ) + fadeIn(tween(180)),
                        exit = slideOutVertically(
                            targetOffsetY = { if (isBottom) it else -it },
                            animationSpec = spring(
                                dampingRatio = 0.85f,
                                stiffness = Spring.StiffnessMedium
                            )
                        ) + scaleOut(targetScale = 0.92f) + fadeOut(tween(180))
                    ) {
                        IconCaptureActionHud(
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
        } catch (e: Exception) {
            e.printStackTrace()
            dismissOverlay(notifyClosed = true)
        }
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
private fun IconCaptureActionHud(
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
    val extended = DarkroomTheme.colors
    val scope = rememberCoroutineScope()

    var showTimerPicker by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }
    val dragOffsetY = remember { Animatable(0f) }

    // Auto-dismiss progress hairline (10s, pauses while user explores timer presets)
    val autoDismissProgress = remember { Animatable(1f) }
    LaunchedEffect(showTimerPicker) {
        if (!showTimerPicker) {
            val remainingMs = (autoDismissProgress.value * 10_000f).toInt().coerceAtLeast(1500)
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
        mutableStateOf(ThumbnailCache.getCached("${screenshot.uriString}|160|220"))
    }
    LaunchedEffect(screenshot.uriString, screenshot.filePath) {
        if (thumbnail == null) {
            thumbnail = ThumbnailCache.loadThumbnail(
                context = context,
                uriString = screenshot.uriString,
                filePath = screenshot.filePath,
                reqWidth = 160,
                reqHeight = 220
            )
        }
    }

    val dragAlpha by animateFloatAsState(
        targetValue = (1f - (kotlin.math.abs(dragOffsetY.value) / 260f)).coerceIn(0.35f, 1f),
        label = "hud_drag_alpha"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
            .graphicsLayer { alpha = dragAlpha }
            .pointerInput(isBottom) {
                detectVerticalDragGestures(
                    onVerticalDrag = { _, dragAmount ->
                        scope.launch {
                            val next = dragOffsetY.value + dragAmount
                            // Allow free swipe toward dismiss edge, soft rubber-band opposite direction
                            val constrained = if (isBottom) {
                                next.coerceIn(-36f, 240f)
                            } else {
                                next.coerceIn(-240f, 36f)
                            }
                            dragOffsetY.snapTo(constrained)
                        }
                    },
                    onDragEnd = {
                        val shouldDismiss = if (isBottom) dragOffsetY.value > 78f else dragOffsetY.value < -78f
                        if (shouldDismiss) {
                            onDismiss()
                        } else {
                            scope.launch {
                                dragOffsetY.animateTo(0f, ZenithSprings.FloatBouncy)
                            }
                        }
                    }
                )
            }
            .viewfinderBrackets(
                color = extended.signalVermilion.copy(alpha = 0.45f),
                bracketLength = 8.dp,
                inset = 6.dp
            ),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, extended.signalVermilion.copy(alpha = 0.55f)),
        shadowElevation = 20.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            // Subtle drag handle + auto-dismiss hairline
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(extended.recessedSurface)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(autoDismissProgress.value)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(extended.signalVermilion)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Live Screenshot Thumbnail Pod (tap to inspect full-screen)
                Box(
                    modifier = Modifier
                        .size(width = 50.dp, height = 64.dp)
                        .zenithBounceClickable(
                            pressedScale = 0.90f,
                            hapticEnabled = hapticsEnabled,
                            onClick = onOpenViewer
                        )
                        .clip(RoundedCornerShape(13.dp))
                        .background(extended.recessedSurface)
                        .border(1.5.dp, extended.signalVermilion.copy(alpha = 0.6f), RoundedCornerShape(13.dp)),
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

                // Pure Icon-Only Action Dock that morphs smoothly into Timed Delete Presets
                AnimatedContent(
                    targetState = showTimerPicker,
                    transitionSpec = {
                        (scaleIn(
                            initialScale = 0.90f,
                            animationSpec = ZenithSprings.FloatBouncy
                        ) + fadeIn(tween(150))) togetherWith
                            (scaleOut(
                                targetScale = 0.92f,
                                animationSpec = ZenithSprings.FloatGentle
                            ) + fadeOut(tween(120)))
                    },
                    label = "hud_action_morph",
                    modifier = Modifier.weight(1f)
                ) { timerOpen ->
                    if (!timerOpen) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 1. Delete Now
                            ZenithIconActionPod(
                                icon = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete Now",
                                containerColor = extended.signalCrimsonBg,
                                iconTint = extended.signalCrimson,
                                borderColor = extended.signalCrimson.copy(alpha = 0.35f),
                                size = 44.dp,
                                iconSize = 20.dp,
                                cornerRadius = 14.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = onDeleteNow
                            )

                            // 2. Delete in Time (morphs into inline timer dock)
                            ZenithIconActionPod(
                                icon = Icons.Rounded.Timer,
                                contentDescription = "Delete in Time",
                                containerColor = extended.signalAmberBg,
                                iconTint = extended.signalAmber,
                                borderColor = extended.signalAmber.copy(alpha = 0.35f),
                                size = 44.dp,
                                iconSize = 20.dp,
                                cornerRadius = 14.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = { showTimerPicker = true }
                            )

                            // 3. Share
                            ZenithIconActionPod(
                                icon = Icons.Rounded.Share,
                                contentDescription = "Share Screenshot",
                                containerColor = extended.signalCyanBg,
                                iconTint = extended.signalCyan,
                                borderColor = extended.signalCyan.copy(alpha = 0.35f),
                                size = 44.dp,
                                iconSize = 19.dp,
                                cornerRadius = 14.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = onShare
                            )

                            // 4. Edit / Markup
                            ZenithIconActionPod(
                                icon = Icons.Rounded.Edit,
                                contentDescription = "Edit Screenshot",
                                containerColor = extended.signalVermilionBg,
                                iconTint = extended.signalVermilion,
                                borderColor = extended.signalVermilion.copy(alpha = 0.35f),
                                size = 44.dp,
                                iconSize = 19.dp,
                                cornerRadius = 14.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = onEdit
                            )

                            // 5. Copy Image to Clipboard (morphs to bouncing checkmark!)
                            ZenithIconActionPod(
                                icon = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = "Copy to Clipboard",
                                containerColor = if (copiedFeedback) extended.signalMint else extended.recessedSurface,
                                iconTint = if (copiedFeedback) Color.White else MaterialTheme.colorScheme.onSurface,
                                borderColor = extended.hairline,
                                size = 44.dp,
                                iconSize = 19.dp,
                                cornerRadius = 14.dp,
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

                            // 6. Keep Forever
                            ZenithIconActionPod(
                                icon = Icons.Rounded.BookmarkAdded,
                                contentDescription = "Keep Forever",
                                containerColor = extended.signalMintBg,
                                iconTint = extended.signalMint,
                                borderColor = extended.signalMint.copy(alpha = 0.35f),
                                size = 44.dp,
                                iconSize = 20.dp,
                                cornerRadius = 14.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = onKeep
                            )
                        }
                    } else {
                        // Inline Morphed Auto-Delete Timer Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ZenithIconActionPod(
                                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                containerColor = extended.recessedSurface,
                                iconTint = MaterialTheme.colorScheme.onSurface,
                                borderColor = extended.hairline,
                                size = 42.dp,
                                iconSize = 18.dp,
                                cornerRadius = 13.dp,
                                hapticEnabled = hapticsEnabled,
                                onClick = { showTimerPicker = false }
                            )

                            val presets = listOf(
                                1L to "1m",
                                5L to "5m",
                                15L to "15m",
                                60L to "1h",
                                1440L to "24h"
                            )
                            presets.forEach { (minutes, label) ->
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 44.dp)
                                        .zenithBounceClickable(
                                            pressedScale = 0.88f,
                                            hapticEnabled = hapticsEnabled,
                                            onClick = { onDeleteAfter(minutes) }
                                        )
                                        .clip(RoundedCornerShape(13.dp)),
                                    shape = RoundedCornerShape(13.dp),
                                    color = extended.signalAmberBg,
                                    border = BorderStroke(1.dp, extended.signalAmber.copy(alpha = 0.4f))
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                                            color = extended.signalAmber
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
