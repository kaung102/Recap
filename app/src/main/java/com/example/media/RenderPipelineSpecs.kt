package com.example.media

import com.example.data.local.SyncMode
import com.example.ui.theme.DEFAULT_SUBTITLE_FONT_SIZE_PX
import com.example.ui.theme.DEFAULT_SUBTITLE_SHOW_BACKDROP
import com.example.ui.theme.MyanmarSubtitleFont
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class AspectRatioPreset(
    val id: String,
    val label: String,
    val ratioW: Int,
    val ratioH: Int,
) {
    ORIGINAL("original", "Original", 0, 0),
    PORTRAIT_9_16("9_16", "9:16", 9, 16),
    LANDSCAPE_16_9("16_9", "16:9", 16, 9),
    SQUARE_1_1("1_1", "1:1", 1, 1);

    companion object {
        fun byId(id: String): AspectRatioPreset =
            entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}

enum class OverlayCorner(val id: String, val label: String) {
    TOP_LEFT("top_left", "Top L"),
    TOP_RIGHT("top_right", "Top R"),
    BOTTOM_LEFT("bottom_left", "Bot L"),
    BOTTOM_RIGHT("bottom_right", "Bot R");

    companion object {
        fun byId(id: String): OverlayCorner =
            entries.firstOrNull { it.id == id } ?: TOP_RIGHT
    }
}

data class BurnIn(
    val enabled: Boolean = true,
    val fontId: String = MyanmarSubtitleFont.NOTO_SANS.id,
    val fontSizePx: Float = DEFAULT_SUBTITLE_FONT_SIZE_PX,
    val showBackdrop: Boolean = DEFAULT_SUBTITLE_SHOW_BACKDROP,
    /** Fraction of output frame height reserved below the bottom edge of the subtitle box. */
    val bottomMarginFraction: Float = 0.06f,
)

data class OverlaySpec(
    val logoPath: String = "",
    val logoScale: Float = 0.16f,
    val logoAlpha: Float = 0.85f,
    val logoCorner: OverlayCorner = OverlayCorner.TOP_RIGHT,
    val watermarkText: String = "",
    val watermarkAlpha: Float = 0.55f,
    val watermarkCorner: OverlayCorner = OverlayCorner.TOP_LEFT,
) {
    val hasLogo: Boolean get() = logoPath.isNotBlank()
    val hasWatermark: Boolean get() = watermarkText.isNotBlank()
}

data class LookSpec(
    val aspectRatio: AspectRatioPreset = AspectRatioPreset.ORIGINAL,
    val zoom: Float = 1.0f,
    val mirrorHorizontal: Boolean = false,
    val backgroundBlur: Float = 0.45f,
) {
    val safeZoom: Float get() = zoom.coerceIn(1.0f, 1.6f)
    val safeBlur: Float get() = backgroundBlur.coerceIn(0f, 1.0f)
}

data class RenderSettings(
    val syncMode: SyncMode = SyncMode.SMART_SPEED,
    val burnIn: BurnIn = BurnIn(),
    val overlay: OverlaySpec = OverlaySpec(),
    val look: LookSpec = LookSpec(),
    val originalAudioVolume: Float = 0f,
    val bgmAudioPath: String = "",
    val bgmVolume: Float = 0.18f,
    val targetHeight: Int? = null,
    val voiceSpeed: Float = 1.0f,
    val voicePitchSemitones: Float = 0f,
    val preferHevc: Boolean = false,
    val normalizeVoiceLoudness: Boolean = true,
    val targetFps: Int = 30,
) {
    val safeVoiceSpeed: Float get() = voiceSpeed.coerceIn(0.75f, 1.45f)
    val safeOriginalAudioVolume: Float get() = originalAudioVolume.coerceIn(0f, 1f)
    val safeBgmVolume: Float get() = bgmVolume.coerceIn(0f, 0.8f)
}

data class OutputDimensions(
    val width: Int,
    val height: Int,
    val bitrate: Int,
)

data class GlViewportScales(
    val fgScaleX: Float,
    val fgScaleY: Float,
    val bgScaleX: Float,
    val bgScaleY: Float,
)

/**
 * Pure-Kotlin geometry and timestamp math shared by [GlPartRenderer], [Mp4Tools], and unit tests.
 */
object RenderPipelineMath {

    fun makeEven(value: Int, minValue: Int = 160): Int {
        val clamped = max(minValue, value)
        return clamped and 1.inv()
    }

    /**
     * Resolves display dimensions taking video rotation metadata into account (90/270 swaps W/H).
     */
    fun applyRotation(rawWidth: Int, rawHeight: Int, rotationDegrees: Int): Pair<Int, Int> {
        val norm = ((rotationDegrees % 360) + 360) % 360
        return if (norm == 90 || norm == 270) {
            rawHeight to rawWidth
        } else {
            rawWidth to rawHeight
        }
    }

    /**
     * Computes even H.264/HEVC-compliant output resolution & target bitrate from source dimensions,
     * [LookSpec.aspectRatio], and optional [targetHeight].
     */
    fun computeOutputDimensions(
        displaySourceWidth: Int,
        displaySourceHeight: Int,
        look: LookSpec,
        targetHeight: Int?,
        preferHevc: Boolean,
    ): OutputDimensions {
        val srcW = if (displaySourceWidth > 0) displaySourceWidth else 1280
        val srcH = if (displaySourceHeight > 0) displaySourceHeight else 720
        val baseShortEdge = when {
            targetHeight != null && targetHeight > 0 -> targetHeight
            else -> min(srcW, srcH).coerceIn(360, 1080)
        }

        val (rawOutW, rawOutH) = when (look.aspectRatio) {
            AspectRatioPreset.ORIGINAL -> {
                if (targetHeight != null && targetHeight > 0) {
                    val scale = targetHeight.toDouble() / srcH.toDouble()
                    (srcW * scale).toInt() to targetHeight
                } else {
                    srcW to srcH
                }
            }
            AspectRatioPreset.PORTRAIT_9_16 -> {
                val h = ((baseShortEdge * 16.0) / 9.0).toInt().coerceIn(640, 1920)
                baseShortEdge to h
            }
            AspectRatioPreset.LANDSCAPE_16_9 -> {
                val h = (targetHeight ?: baseShortEdge).coerceIn(360, 1080)
                val w = ((h * 16.0) / 9.0).toInt()
                w to h
            }
            AspectRatioPreset.SQUARE_1_1 -> {
                val side = (targetHeight ?: baseShortEdge).coerceIn(360, 1080)
                side to side
            }
        }

        // Guard maximum dimensions so older hardware encoders do not reject surfaces
        val maxLongEdge = 1920.0
        val longEdge = max(rawOutW, rawOutH).toDouble()
        val clampScale = if (longEdge > maxLongEdge) maxLongEdge / longEdge else 1.0

        val outW = makeEven((rawOutW * clampScale).toInt(), 240)
        val outH = makeEven((rawOutH * clampScale).toInt(), 240)

        val pixels = outW.toLong() * outH.toLong()
        val bitrate = when {
            pixels >= 1920L * 1000L -> if (preferHevc) 6_000_000 else 8_500_000
            pixels >= 1280L * 700L -> if (preferHevc) 3_500_000 else 5_000_000
            pixels >= 640L * 480L -> if (preferHevc) 2_200_000 else 3_200_000
            else -> if (preferHevc) 1_500_000 else 2_200_000
        }
        return OutputDimensions(outW, outH, bitrate)
    }

    /**
     * Computes foreground (contain + zoom) and background (cover) UV scale multipliers
     * for OpenGL quad rendering inside [GlPartRenderer].
     *
     * Multiplying texture coords around (0.5, 0.5) by these factors handles:
     * - Fit/contain foreground (no stretching when going 16:9 -> 9:16 or 1:1)
     * - Cover background (edge-to-edge blurred canvas behind foreground)
     * - User [zoom] >= 1.0
     */
    fun computeViewportScales(
        sourceWidth: Int,
        sourceHeight: Int,
        outputWidth: Int,
        outputHeight: Int,
        zoom: Float,
    ): GlViewportScales {
        val safeZoom = zoom.coerceIn(1.0f, 1.6f)
        if (sourceWidth <= 0 || sourceHeight <= 0 || outputWidth <= 0 || outputHeight <= 0) {
            return GlViewportScales(1f / safeZoom, 1f / safeZoom, 1f, 1f)
        }
        val srcAspect = sourceWidth.toFloat() / sourceHeight.toFloat()
        val outAspect = outputWidth.toFloat() / outputHeight.toFloat()

        // Foreground fit (contain): leave pillarbox/letterbox if aspects differ
        val (fitX, fitY) = if (outAspect > srcAspect) {
            // Output is wider than source -> letterbox/pillarbox left/right
            (outAspect / srcAspect) to 1f
        } else {
            // Output is taller than source -> letterbox top/bottom
            1f to (srcAspect / outAspect)
        }

        // Background cover: fill output completely (crop excess)
        val (coverX, coverY) = if (outAspect > srcAspect) {
            1f to (srcAspect / outAspect)
        } else {
            (outAspect / srcAspect) to 1f
        }

        return GlViewportScales(
            fgScaleX = fitX / safeZoom,
            fgScaleY = fitY / safeZoom,
            bgScaleX = coverX,
            bgScaleY = coverY,
        )
    }

    /**
     * Returns true when foreground does not completely fill the output frame, so blurred
     * background fill should be rendered underneath.
     */
    fun needsAspectFill(
        sourceWidth: Int,
        sourceHeight: Int,
        outputWidth: Int,
        outputHeight: Int,
        zoom: Float,
    ): Boolean {
        val scales = computeViewportScales(sourceWidth, sourceHeight, outputWidth, outputHeight, zoom)
        return scales.fgScaleX > 1.02f || scales.fgScaleY > 1.02f
    }

    /**
     * Maps a source video sample timestamp into the part-relative output presentation timestamp,
     * applying clip start offset and playback [speedFactor].
     */
    fun computePartTimestampUs(
        sampleTimeUs: Long,
        clipStartUs: Long,
        speedFactor: Float,
    ): Long {
        val safeSpeed = speedFactor.coerceIn(0.25f, 4.0f)
        val relative = (sampleTimeUs - clipStartUs).coerceAtLeast(0L)
        return (relative.toDouble() / safeSpeed.toDouble()).toLong()
    }

    /**
     * Computes subtitle quad vertical bounds in OpenGL NDC [-1, +1] so the bottom edge of the
     * subtitle bitmap sits safely at `-1f + 2f * bottomMarginFraction` (never clipped below -1f).
     */
    fun computeSubtitleNdcRect(
        outputWidth: Int,
        outputHeight: Int,
        bitmapWidth: Int,
        bitmapHeight: Int,
        bottomMarginFraction: Float,
    ): FloatArray {
        val margin = bottomMarginFraction.coerceIn(0.02f, 0.25f)
        val targetWidthFraction = 0.90f
        val drawW = (outputWidth * targetWidthFraction).coerceAtLeast(160f)
        val scale = drawW / bitmapWidth.coerceAtLeast(1).toFloat()
        val drawH = (bitmapHeight * scale).coerceAtMost(outputHeight * 0.42f)
        val finalScale = if (bitmapHeight * scale > drawH) drawH / bitmapHeight.coerceAtLeast(1).toFloat() else scale
        val halfW = ((bitmapWidth * finalScale) / outputWidth.coerceAtLeast(1).toFloat()).coerceIn(0.15f, 0.96f)
        val heightNdc = ((bitmapHeight * finalScale) * 2f / outputHeight.coerceAtLeast(1).toFloat()).coerceIn(0.05f, 0.85f)
        val bottomY = (-1f + 2f * margin).coerceIn(-0.96f, 0.5f)
        val topY = (bottomY + heightNdc).coerceAtMost(0.95f)
        return floatArrayOf(-halfW, bottomY, halfW, topY)
    }

    fun aspectRatioDiffers(srcW: Int, srcH: Int, outW: Int, outH: Int): Boolean {
        if (srcW <= 0 || srcH <= 0 || outW <= 0 || outH <= 0) return false
        val r1 = srcW.toFloat() / srcH.toFloat()
        val r2 = outW.toFloat() / outH.toFloat()
        return abs(r1 - r2) > 0.03f
    }
}
