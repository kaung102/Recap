package com.example.media

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.StaticOverlaySettings

/**
 * Shared Media3 subtitle overlay layout math so subtitles always sit cleanly inside
 * the bottom of any video resolution/aspect ratio (360p, 480p, 720p, 1080p, portrait, landscape).
 *
 * Media3 NDC coordinate system:
 *   x = -1 (left), 0 (center), +1 (right)
 *   y = -1 (bottom), 0 (center), +1 (top)
 *
 * Pinning overlayFrameAnchor(0f, -1f) puts the BOTTOM-CENTER of the subtitle bitmap
 * right at backgroundFrameAnchor(0f, -0.88f), keeping the entire Burmese text block
 * safely above the bottom edge regardless of line count or canvas height.
 */
object SubtitleOverlayHelper {
    const val CANVAS_WIDTH = 1080
    const val CANVAS_HEIGHT = 420
    const val OVERLAY_ANCHOR_Y = -1.0f
    const val BACKGROUND_ANCHOR_Y = -0.88f
    const val TARGET_WIDTH_FRACTION = 0.90f

    fun computeScaleFactor(outputVideoWidth: Int, canvasWidth: Int = CANVAS_WIDTH): Float {
        if (outputVideoWidth <= 0 || canvasWidth <= 0) return 1.0f
        return ((outputVideoWidth * TARGET_WIDTH_FRACTION) / canvasWidth.toFloat())
            .coerceIn(0.35f, 1.25f)
    }

    fun computeEffectiveOutputWidth(
        sourceWidth: Int,
        sourceHeight: Int,
        targetHeight: Int?,
    ): Int {
        if (sourceWidth <= 0 || sourceHeight <= 0) return CANVAS_WIDTH
        if (targetHeight == null || targetHeight <= 0) return sourceWidth
        return ((sourceWidth.toLong() * targetHeight.toLong()) / sourceHeight.toLong())
            .toInt()
            .coerceAtLeast(160)
    }

    @OptIn(UnstableApi::class)
    fun buildOverlaySettings(
        outputVideoWidth: Int,
        canvasWidth: Int = CANVAS_WIDTH,
    ): StaticOverlaySettings {
        val scale = computeScaleFactor(outputVideoWidth, canvasWidth)
        return StaticOverlaySettings.Builder()
            .setOverlayFrameAnchor(0f, OVERLAY_ANCHOR_Y)
            .setBackgroundFrameAnchor(0f, BACKGROUND_ANCHOR_Y)
            .setScale(scale, scale)
            .build()
    }
}
