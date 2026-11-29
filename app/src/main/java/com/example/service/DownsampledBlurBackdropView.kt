package com.example.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.example.data.HudPosition
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Ultra-low-GPU-load frosted glass backdrop view.
 *
 * Instead of running a full-resolution RenderEffect blur pass across the entire overlay
 * bounds (e.g. 1080x240 px @ 180px radius), this view physically lays out its internal
 * image layer at 1/4 linear scale (1/16th total pixels), applies RenderEffect.createBlurEffect()
 * with a proportionally scaled 1/4th kernel radius into a cached hardware layer
 * (LAYER_TYPE_HARDWARE), and lets the GPU bilinear sampler upscale it 4x for free.
 */
class DownsampledBlurBackdropView(
    context: Context,
    private val density: Float,
    private val targetBlurDp: Float = 64f
) : FrameLayout(context) {

    companion object {
        const val DOWNSAMPLE_FACTOR = 4
        private const val MIN_DOWNSAMPLED_PX = 24
        private const val MAX_CROP_EDGE_PX = 96

        /**
         * Crops the region of the captured screenshot that sits behind the floating bar
         * and downsamples it to a tiny bitmap (<= 96px longest edge) on a background thread.
         * On API < 31 (pre-RenderEffect), also applies a fast 2-pass separable box blur.
         */
        fun buildDownsampledCrop(
            source: Bitmap,
            hudPosition: HudPosition
        ): Bitmap? {
            val srcW = source.width
            val srcH = source.height
            if (srcW < 8 || srcH < 8) return null

            val cropLeft: Int
            val cropTop: Int
            val cropW: Int
            val cropH: Int

            when (hudPosition) {
                HudPosition.BOTTOM_DOCK -> {
                    cropLeft = (srcW * 0.04f).roundToInt().coerceIn(0, srcW - 1)
                    cropW = (srcW * 0.92f).roundToInt().coerceIn(1, srcW - cropLeft)
                    cropH = (srcH * 0.18f).roundToInt().coerceIn(1, srcH)
                    cropTop = (srcH - cropH).coerceAtLeast(0)
                }
                HudPosition.TOP_ISLAND -> {
                    cropLeft = (srcW * 0.04f).roundToInt().coerceIn(0, srcW - 1)
                    cropW = (srcW * 0.92f).roundToInt().coerceIn(1, srcW - cropLeft)
                    cropTop = 0
                    cropH = (srcH * 0.18f).roundToInt().coerceIn(1, srcH)
                }
                HudPosition.RIGHT_VERTICAL -> {
                    cropW = (srcW * 0.22f).roundToInt().coerceIn(1, srcW)
                    cropLeft = (srcW - cropW).coerceAtLeast(0)
                    cropTop = (srcH * 0.26f).roundToInt().coerceIn(0, srcH - 1)
                    cropH = (srcH * 0.58f).roundToInt().coerceIn(1, srcH - cropTop)
                }
            }

            val cropped = runCatching {
                Bitmap.createBitmap(source, cropLeft, cropTop, cropW, cropH)
            }.getOrNull() ?: return null

            val longest = max(cropW, cropH).coerceAtLeast(1)
            val scale = min(1f, MAX_CROP_EDGE_PX.toFloat() / longest.toFloat())
            val targetW = (cropW * scale).roundToInt().coerceAtLeast(16)
            val targetH = (cropH * scale).roundToInt().coerceAtLeast(16)

            val downsampled = if (targetW != cropW || targetH != cropH) {
                val scaled = Bitmap.createScaledBitmap(cropped, targetW, targetH, true)
                if (scaled !== cropped) cropped.recycle()
                scaled
            } else {
                cropped
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                return downsampled
            }

            // Pre-Android 12 fallback: fast 2-pass separable box blur on tiny <=96px bitmap (<0.4ms)
            return fastBoxBlurSoftware(downsampled, radius = 5)
        }

        private fun fastBoxBlurSoftware(input: Bitmap, radius: Int): Bitmap {
            val w = input.width
            val h = input.height
            val argb = if (input.config == Bitmap.Config.ARGB_8888 && input.isMutable) {
                input
            } else {
                val copy = input.copy(Bitmap.Config.ARGB_8888, true)
                input.recycle()
                copy
            }
            val pixels = IntArray(w * h)
            val temp = IntArray(w * h)
            argb.getPixels(pixels, 0, w, 0, 0, w, h)

            repeat(2) {
                // Horizontal pass
                for (y in 0 until h) {
                    val rowOffset = y * w
                    for (x in 0 until w) {
                        var rSum = 0
                        var gSum = 0
                        var bSum = 0
                        var count = 0
                        val xStart = max(0, x - radius)
                        val xEnd = min(w - 1, x + radius)
                        for (ix in xStart..xEnd) {
                            val c = pixels[rowOffset + ix]
                            rSum += (c shr 16) and 0xFF
                            gSum += (c shr 8) and 0xFF
                            bSum += c and 0xFF
                            count++
                        }
                        temp[rowOffset + x] = (0xFF shl 24) or
                            ((rSum / count) shl 16) or
                            ((gSum / count) shl 8) or
                            (bSum / count)
                    }
                }
                // Vertical pass
                for (x in 0 until w) {
                    for (y in 0 until h) {
                        var rSum = 0
                        var gSum = 0
                        var bSum = 0
                        var count = 0
                        val yStart = max(0, y - radius)
                        val yEnd = min(h - 1, y + radius)
                        for (iy in yStart..yEnd) {
                            val c = temp[iy * w + x]
                            rSum += (c shr 16) and 0xFF
                            gSum += (c shr 8) and 0xFF
                            bSum += c and 0xFF
                            count++
                        }
                        pixels[y * w + x] = (0xFF shl 24) or
                            ((rSum / count) shl 16) or
                            ((gSum / count) shl 8) or
                            (bSum / count)
                    }
                }
            }
            argb.setPixels(pixels, 0, w, 0, 0, w, h)
            return argb
        }
    }

    private val scaledLayer = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        pivotX = 0f
        pivotY = 0f
    }

    private var lastTargetW = 0
    private var lastTargetH = 0
    private var ownedBitmap: Bitmap? = null

    init {
        visibility = View.GONE
        alpha = 0f
        clipChildren = true
        addView(scaledLayer, LayoutParams(MIN_DOWNSAMPLED_PX, MIN_DOWNSAMPLED_PX))
        applyDownsampledRenderEffect()
    }

    private fun applyDownsampledRenderEffect() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // 1/4th kernel radius on the 1/4th-resolution layer matches full targetBlurDp when upscaled 4x
            val dsBlurPx = ((targetBlurDp * density) / DOWNSAMPLE_FACTOR).coerceIn(8f, 48f)
            scaledLayer.setRenderEffect(
                RenderEffect.createBlurEffect(dsBlurPx, dsBlurPx, Shader.TileMode.CLAMP)
            )
            // Cache the small downsampled blurred RenderNode in a single tiny GPU texture
            scaledLayer.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        }
    }

    /**
     * Syncs the backdrop container to match the overlay content dimensions while keeping
     * the blurred child view physically sized at 1/4 width x 1/4 height (1/16th pixels).
     */
    fun updateTargetSize(targetWidthPx: Int, targetHeightPx: Int) {
        if (targetWidthPx <= 0 || targetHeightPx <= 0) return
        if (targetWidthPx == lastTargetW && targetHeightPx == lastTargetH) return
        lastTargetW = targetWidthPx
        lastTargetH = targetHeightPx

        val hostLp = layoutParams
        if (hostLp != null && (hostLp.width != targetWidthPx || hostLp.height != targetHeightPx)) {
            hostLp.width = targetWidthPx
            hostLp.height = targetHeightPx
            layoutParams = hostLp
        }

        val dsW = (targetWidthPx / DOWNSAMPLE_FACTOR).coerceAtLeast(MIN_DOWNSAMPLED_PX)
        val dsH = (targetHeightPx / DOWNSAMPLE_FACTOR).coerceAtLeast(MIN_DOWNSAMPLED_PX)

        val childLp = scaledLayer.layoutParams
        if (childLp.width != dsW || childLp.height != dsH) {
            childLp.width = dsW
            childLp.height = dsH
            scaledLayer.layoutParams = childLp
        }

        scaledLayer.pivotX = 0f
        scaledLayer.pivotY = 0f
        scaledLayer.scaleX = targetWidthPx.toFloat() / dsW.toFloat()
        scaledLayer.scaleY = targetHeightPx.toFloat() / dsH.toFloat()
    }

    fun setDownsampledBitmap(bitmap: Bitmap) {
        val previous = ownedBitmap
        ownedBitmap = bitmap
        scaledLayer.setImageBitmap(bitmap)
        if (previous != null && previous !== bitmap && !previous.isRecycled) {
            previous.recycle()
        }
        if (visibility != View.VISIBLE) {
            visibility = View.VISIBLE
            alpha = 0f
            animate()
                .alpha(1f)
                .setDuration(110L)
                .start()
        }
    }

    fun release() {
        animate().cancel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            scaledLayer.setRenderEffect(null)
        }
        scaledLayer.setLayerType(View.LAYER_TYPE_NONE, null)
        scaledLayer.setImageDrawable(null)
        ownedBitmap?.let { bmp ->
            if (!bmp.isRecycled) bmp.recycle()
        }
        ownedBitmap = null
    }
}
