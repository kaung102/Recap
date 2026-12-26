package com.example.media

import com.example.data.local.SyncMode
import com.example.ui.theme.DEFAULT_SUBTITLE_FONT_SIZE_PX
import com.example.ui.theme.DEFAULT_SUBTITLE_SHOW_BACKDROP
import com.example.ui.theme.MyanmarSubtitleFont
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class RenderStage(val label: String) {
    AUDIO("Preparing voice..."),
    VIDEO("Rendering video..."),
    SAVE("Saving MP4..."),
}

enum class AspectRatioPreset(
    val id: String,
    val label: String,
    val ratioW: Int,
    val ratioH: Int,
) {
    LANDSCAPE_16_9("16_9", "16:9", 16, 9),
    PORTRAIT_9_16("9_16", "9:16", 9, 16),
    SQUARE_1_1("1_1", "1:1", 1, 1),
    ORIGINAL("original", "Original", 0, 0),
    PORTRAIT_3_4("3_4", "3:4", 3, 4),
    LANDSCAPE_4_3("4_3", "4:3", 4, 3),
    PORTRAIT_4_5("4_5", "4:5", 4, 5);

    val floatRatio: Float?
        get() = if (ratioW > 0 && ratioH > 0) ratioW.toFloat() / ratioH.toFloat() else null

    companion object {
        fun byId(id: String): AspectRatioPreset =
            entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}

enum class FrameFillMode(val id: String, val label: String) {
    BLUR("blur", "Blur"),
    BLACK("black", "Black"),
    CROP("crop", "Crop");

    companion object {
        fun byId(id: String): FrameFillMode =
            entries.firstOrNull { it.id == id } ?: BLUR
    }
}

enum class MirrorMode(val id: String, val label: String) {
    OFF("off", "Off"),
    FULL("full", "Full"),
    RANDOM("random", "Random");

    companion object {
        fun byId(id: String): MirrorMode =
            entries.firstOrNull { it.id == id } ?: OFF
    }
}

enum class LookFilterPreset(
    val id: String,
    val label: String,
    val saturation: Float,
    val contrast: Float,
    val brightness: Float,
    val tintR: Float,
    val tintG: Float,
    val tintB: Float,
) {
    NONE("none", "None", 1.0f, 1.0f, 0.0f, 1.0f, 1.0f, 1.0f),
    WARM("warm", "Warm", 1.12f, 1.04f, 0.02f, 1.08f, 1.01f, 0.90f),
    COOL("cool", "Cool", 1.05f, 1.04f, 0.0f, 0.91f, 0.99f, 1.12f),
    VIVID("vivid", "Vivid", 1.38f, 1.12f, 0.01f, 1.02f, 1.02f, 1.02f),
    FILM("film", "Film", 0.86f, 1.08f, 0.01f, 1.05f, 1.02f, 0.94f),
    SOFT("soft", "Soft", 0.90f, 0.93f, 0.04f, 1.02f, 1.00f, 1.00f),
    MOODY("moody", "Moody", 0.78f, 1.18f, -0.04f, 0.94f, 0.97f, 1.04f),
    BW("bw", "B&W", 0.0f, 1.16f, 0.0f, 1.0f, 1.0f, 1.0f),
    RICH_COLOR("rich", "Rich Color", 1.28f, 1.15f, -0.01f, 1.06f, 1.00f, 0.96f),
    MOONSHINE("moonshine", "Moonshine", 0.72f, 1.10f, 0.02f, 0.88f, 0.96f, 1.14f),
    CLEAR("clear", "Clear", 1.10f, 1.10f, 0.03f, 1.0f, 1.02f, 1.03f);

    companion object {
        fun byId(id: String): LookFilterPreset =
            entries.firstOrNull { it.id == id } ?: NONE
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

data class PhotoOverlayItem(
    val id: String,
    val path: String,
    val name: String = "",
    val centerX: Float = 0.22f,
    val centerY: Float = 0.22f,
    val sizeFraction: Float = 0.22f,
    val opacity: Float = 1.0f,
    /** True ONLY for images added via Watermarks -> Logo Watermark; false for static Overlay images. */
    val isWatermarkLogo: Boolean = false,
)

data class TextOverlayItem(
    val id: String,
    val text: String,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.16f,
    val sizeFraction: Float = 0.07f,
    val opacity: Float = 1.0f,
    val colorArgb: Long = 0xFFFFFFFFL,
    val showBackdrop: Boolean = false,
    val backdropOpacity: Float = 0.78f,
)

data class BlurBoxSpec(
    val id: String = DEFAULT_ID,
    val enabled: Boolean = false,
    val left: Float = 0.08f,
    val top: Float = 0.76f,
    val width: Float = 0.84f,
    val height: Float = 0.14f,
    val blurStrength: Int = 24,
) {
    val safeWidth: Float get() = width.coerceIn(0.08f, 1.0f)
    val safeHeight: Float get() = height.coerceIn(0.05f, 1.0f)
    val safeLeft: Float get() = left.coerceIn(0f, (1.0f - safeWidth).coerceAtLeast(0f))
    val safeTop: Float get() = top.coerceIn(0f, (1.0f - safeHeight).coerceAtLeast(0f))
    val safeBlur: Int get() = blurStrength.coerceIn(0, 40)
    /** Perceptual curve so even low slider values (e.g. 3..10) visibly frost & obscure subtitles. */
    val normalizedShaderStrength: Float
        get() = if (safeBlur <= 0) 0f else (0.38f + 0.62f * kotlin.math.sqrt(safeBlur / 40f)).coerceIn(0.38f, 1.0f)

    companion object {
        const val DEFAULT_ID = "blur_1"
        const val MAX_BLUR_BOXES = 3
        const val MAX_EXTRA_BLUR_BOXES = 2
        const val EDGE_SNAP_THRESHOLD = 0.018f

        fun snapEdges(left: Float, top: Float, width: Float, height: Float): FloatArray {
            val w = width.coerceIn(0.08f, 1.0f)
            val h = height.coerceIn(0.05f, 1.0f)
            var l = left.coerceIn(0f, (1f - w).coerceAtLeast(0f))
            var t = top.coerceIn(0f, (1f - h).coerceAtLeast(0f))
            var outW = w
            var outH = h
            if (l <= EDGE_SNAP_THRESHOLD) l = 0f
            if (t <= EDGE_SNAP_THRESHOLD) t = 0f
            if (1f - (l + outW) <= EDGE_SNAP_THRESHOLD) outW = (1f - l).coerceAtLeast(0.08f)
            if (1f - (t + outH) <= EDGE_SNAP_THRESHOLD) outH = (1f - t).coerceAtLeast(0.05f)
            if (l + outW >= 1f - 0.001f) l = (1f - outW).coerceAtLeast(0f)
            if (t + outH >= 1f - 0.001f) t = (1f - outH).coerceAtLeast(0f)
            return floatArrayOf(l, t, outW, outH)
        }
    }
}

data class WatermarkSpec(
    val textEnabled: Boolean = false,
    val text: String = "",
    val textOpacity: Float = 0.55f,
    val speed: Float = 0.30f,
    val textSizeScale: Float = 1.0f,
    val logoEnabled: Boolean = false,
    val logoMoving: Boolean = true,
    val logoOpacity: Float = 0.85f,
    val logoSpeed: Float = 0.30f,
    val logoSizeScale: Float = 1.0f,
)

data class BurnIn(
    val enabled: Boolean = true,
    val fontId: String = MyanmarSubtitleFont.NOTO_SANS.id,
    val fontSizePx: Float = DEFAULT_SUBTITLE_FONT_SIZE_PX,
    val showBackdrop: Boolean = DEFAULT_SUBTITLE_SHOW_BACKDROP,
    /** Fraction of output frame height reserved below the bottom edge of the subtitle box. */
    val bottomMarginFraction: Float = 0.06f,
    val colorArgb: Long = 0xFFFFFFFFL,
    val shortChunks: Boolean = true,
    val autoSaveSrt: Boolean = false,
    val englishAboveBurmese: Boolean = false,
    /** Normalized subtitle center X (0..1). Used when [centerY] >= 0f. */
    val centerX: Float = 0.5f,
    /** Normalized subtitle center Y (0..1). Negative uses legacy [bottomMarginFraction]. */
    val centerY: Float = -1f,
)

object DualSubtitleHelper {
    const val SEP = "\u001E"

    fun isLikelyEnglish(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        var hasLatin = false
        for (ch in clean) {
            val code = ch.code
            if ((ch in 'A'..'Z') || (ch in 'a'..'z')) {
                hasLatin = true
                continue
            }
            val isNonLatinScript =
                code in 0x1000..0x109F || // Myanmar
                    code in 0xAA60..0xAA7F || // Myanmar Extended-A
                    code in 0xA9E0..0xA9FF || // Myanmar Extended-B
                    code in 0x3400..0x4DBF || // CJK Extension A
                    code in 0x4E00..0x9FFF || // CJK Unified Ideographs
                    code in 0x3040..0x30FF || // Hiragana & Katakana
                    code in 0xAC00..0xD7AF || // Hangul
                    code in 0x0E00..0x0E7F || // Thai
                    code in 0x0400..0x04FF || // Cyrillic
                    code in 0x0600..0x06FF    // Arabic
            if (isNonLatinScript) return false
        }
        return hasLatin
    }

    fun needsEnglishTranslation(text: String): Boolean {
        val clean = text.trim()
        return clean.isNotEmpty() && !isLikelyEnglish(clean)
    }

    fun format(
        sourceText: String,
        translatedText: String,
        englishAboveBurmese: Boolean,
        englishOverride: String = "",
    ): String {
        val burmese = translatedText.ifBlank { sourceText }.trim()
        if (!englishAboveBurmese) return burmese
        val candidate = englishOverride.trim().ifBlank { sourceText.trim() }
        // Never show non-English source text (e.g. Chinese) above Burmese under the English toggle.
        if (
            candidate.isBlank() ||
            !isLikelyEnglish(candidate) ||
            candidate.equals(burmese, ignoreCase = true) ||
            translatedText.isBlank()
        ) {
            return burmese
        }
        return "$candidate$SEP$burmese"
    }

    fun split(text: String): Pair<String?, String> {
        val idx = text.indexOf(SEP)
        if (idx < 0) return null to text.trim()
        val top = text.substring(0, idx).trim().takeIf { it.isNotBlank() }
        val bottom = text.substring(idx + SEP.length).trim()
        return top to bottom
    }

    fun toSrtText(text: String): String {
        val (top, bottom) = split(text)
        return if (top != null && bottom.isNotBlank()) "$top\n$bottom" else bottom.ifBlank { text.trim() }
    }
}

data class OverlaySpec(
    val logoPath: String = "",
    val logoScale: Float = 0.16f,
    val logoAlpha: Float = 0.85f,
    val logoCorner: OverlayCorner = OverlayCorner.TOP_RIGHT,
    val watermarkText: String = "",
    val watermarkAlpha: Float = 0.55f,
    val watermarkCorner: OverlayCorner = OverlayCorner.TOP_LEFT,
    val photoOverlays: List<PhotoOverlayItem> = emptyList(),
    val textOverlays: List<TextOverlayItem> = emptyList(),
    val blurBox: BlurBoxSpec = BlurBoxSpec(),
    val extraBlurBoxes: List<BlurBoxSpec> = emptyList(),
    val watermark: WatermarkSpec = WatermarkSpec(),
    val lockOverlays: Boolean = false,
) {
    val activeBlurBoxes: List<BlurBoxSpec>
        get() = (listOf(blurBox) + extraBlurBoxes.take(BlurBoxSpec.MAX_EXTRA_BLUR_BOXES))
            .filter { it.enabled && it.safeBlur > 0 }
            .take(BlurBoxSpec.MAX_BLUR_BOXES)
    val hasLegacyLogo: Boolean get() = watermark.logoEnabled && logoPath.isNotBlank()
    val effectivePhotoOverlays: List<PhotoOverlayItem>
        get() = photoOverlays.filter { !it.isWatermarkLogo || watermark.logoEnabled }
    val hasLogo: Boolean get() = watermark.logoEnabled && (logoPath.isNotBlank() || photoOverlays.any { it.isWatermarkLogo })
    val hasWatermark: Boolean get() = (watermark.textEnabled && watermark.text.isNotBlank()) || watermarkText.isNotBlank()
    val effectiveWatermarkText: String
        get() = if (watermark.textEnabled && watermark.text.isNotBlank()) watermark.text else watermarkText
    val effectiveWatermarkAlpha: Float
        get() = if (watermark.textEnabled && watermark.text.isNotBlank()) watermark.textOpacity else watermarkAlpha
}

data class LookSpec(
    val aspectRatio: AspectRatioPreset = AspectRatioPreset.ORIGINAL,
    val videoSize: Float = 1.0f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val zoom: Float = 1.0f,
    val fillMode: FrameFillMode = FrameFillMode.BLUR,
    val backgroundBlur: Float = 0.45f,
    val mirrorMode: MirrorMode = MirrorMode.OFF,
    val mirrorHorizontal: Boolean = false,
    val motionEffect: Boolean = false,
    val grain: Int = 0,
    val hueDegrees: Float = 0f,
    val filterPreset: LookFilterPreset = LookFilterPreset.NONE,
) {
    val safeVideoSize: Float get() = videoSize.coerceIn(0.5f, 1.5f)
    val safePanX: Float get() = panX.coerceIn(-100f, 100f)
    val safePanY: Float get() = panY.coerceIn(-100f, 100f)
    val safeZoom: Float get() = zoom.coerceIn(1.0f, 2.0f)
    val safeBlur: Float get() = backgroundBlur.coerceIn(0f, 1.0f)
    val safeGrain: Int get() = grain.coerceIn(0, 100)
    val safeHue: Float get() = hueDegrees.coerceIn(-180f, 180f)
    val effectiveMirrorMode: MirrorMode
        get() = if (mirrorMode != MirrorMode.OFF) mirrorMode else if (mirrorHorizontal) MirrorMode.FULL else MirrorMode.OFF

    fun isFlippedForPart(partIndex: Int): Boolean = when (effectiveMirrorMode) {
        MirrorMode.OFF -> false
        MirrorMode.FULL -> true
        MirrorMode.RANDOM -> (partIndex % 2) == 1
    }
}

data class RenderStudioConfig(
    val aspectRatioId: String = AspectRatioPreset.LANDSCAPE_16_9.id,
    val videoSize: Float = 1.0f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val zoom: Float = 1.0f,
    val fillModeId: String = FrameFillMode.BLUR.id,
    val backgroundBlur: Float = 0.45f,
    val mirrorModeId: String = MirrorMode.OFF.id,
    val motionEffect: Boolean = false,
    val grain: Int = 0,
    val hueDegrees: Float = 0f,
    val filterPresetId: String = LookFilterPreset.NONE.id,
    val photoOverlays: List<PhotoOverlayItem> = emptyList(),
    val textOverlays: List<TextOverlayItem> = emptyList(),
    val blurBox: BlurBoxSpec = BlurBoxSpec(),
    val extraBlurBoxes: List<BlurBoxSpec> = emptyList(),
    val watermark: WatermarkSpec = WatermarkSpec(),
    val lockOverlays: Boolean = false,
    val subtitleShortChunks: Boolean = true,
    val autoSaveSrt: Boolean = false,
    val englishAboveBurmese: Boolean = false,
    val subtitleColorArgb: Long = 0xFFFFFFFFL,
    val subtitleCenterX: Float = 0.5f,
    val subtitleCenterY: Float = 0.88f,
) {
    val allBlurBoxes: List<BlurBoxSpec>
        get() = (listOf(blurBox) + extraBlurBoxes.take(BlurBoxSpec.MAX_EXTRA_BLUR_BOXES))
            .take(BlurBoxSpec.MAX_BLUR_BOXES)

    val activeBlurBoxes: List<BlurBoxSpec>
        get() = allBlurBoxes.filter { it.enabled && it.safeBlur > 0 }

    val canAddBlurBox: Boolean
        get() = extraBlurBoxes.size < BlurBoxSpec.MAX_EXTRA_BLUR_BOXES

    fun addBlurBox(): RenderStudioConfig {
        if (!canAddBlurBox) return this
        val nextIndex = extraBlurBoxes.size + 2
        val newBox = when (extraBlurBoxes.size) {
            0 -> BlurBoxSpec(
                id = "blur_${System.currentTimeMillis()}_$nextIndex",
                enabled = true,
                left = 0.0f,
                top = 0.0f,
                width = 1.0f,
                height = 0.14f,
                blurStrength = 24,
            )
            else -> BlurBoxSpec(
                id = "blur_${System.currentTimeMillis()}_$nextIndex",
                enabled = true,
                left = 0.65f,
                top = 0.02f,
                width = 0.35f,
                height = 0.12f,
                blurStrength = 24,
            )
        }
        return copy(extraBlurBoxes = extraBlurBoxes + newBox)
    }

    fun updateBlurBoxById(id: String, transform: (BlurBoxSpec) -> BlurBoxSpec): RenderStudioConfig {
        if (blurBox.id == id) return copy(blurBox = transform(blurBox))
        return copy(
            extraBlurBoxes = extraBlurBoxes.map { if (it.id == id) transform(it) else it }
        )
    }

    fun removeBlurBoxById(id: String): RenderStudioConfig {
        if (blurBox.id == id) {
            return if (extraBlurBoxes.isNotEmpty()) {
                copy(
                    blurBox = extraBlurBoxes.first(),
                    extraBlurBoxes = extraBlurBoxes.drop(1),
                )
            } else {
                copy(blurBox = blurBox.copy(enabled = false))
            }
        }
        return copy(extraBlurBoxes = extraBlurBoxes.filterNot { it.id == id })
    }

    val visiblePhotoOverlays: List<PhotoOverlayItem>
        get() = photoOverlays.filter { !it.isWatermarkLogo || watermark.logoEnabled }
    val watermarkLogos: List<PhotoOverlayItem>
        get() = photoOverlays.filter { it.isWatermarkLogo }

    fun toJson(): String {
        val obj = JSONObject().apply {
            put("aspectRatioId", aspectRatioId)
            put("videoSize", videoSize.toDouble())
            put("panX", panX.toDouble())
            put("panY", panY.toDouble())
            put("zoom", zoom.toDouble())
            put("fillModeId", fillModeId)
            put("backgroundBlur", backgroundBlur.toDouble())
            put("mirrorModeId", mirrorModeId)
            put("motionEffect", motionEffect)
            put("grain", grain)
            put("hueDegrees", hueDegrees.toDouble())
            put("filterPresetId", filterPresetId)
            put("lockOverlays", lockOverlays)
            put("subtitleShortChunks", subtitleShortChunks)
            put("autoSaveSrt", autoSaveSrt)
            put("englishAboveBurmese", englishAboveBurmese)
            put("subtitleColorArgb", subtitleColorArgb)
            put("subtitleCenterX", subtitleCenterX.toDouble())
            put("subtitleCenterY", subtitleCenterY.toDouble())

            put("blurBox", JSONObject().apply {
                put("id", blurBox.id)
                put("enabled", blurBox.enabled)
                put("left", blurBox.left.toDouble())
                put("top", blurBox.top.toDouble())
                put("width", blurBox.width.toDouble())
                put("height", blurBox.height.toDouble())
                put("blurStrength", blurBox.blurStrength)
            })
            put("extraBlurBoxes", JSONArray().apply {
                extraBlurBoxes.take(BlurBoxSpec.MAX_EXTRA_BLUR_BOXES).forEach { b ->
                    put(JSONObject().apply {
                        put("id", b.id)
                        put("enabled", b.enabled)
                        put("left", b.left.toDouble())
                        put("top", b.top.toDouble())
                        put("width", b.width.toDouble())
                        put("height", b.height.toDouble())
                        put("blurStrength", b.blurStrength)
                    })
                }
            })

            put("watermark", JSONObject().apply {
                put("textEnabled", watermark.textEnabled)
                put("text", watermark.text)
                put("textOpacity", watermark.textOpacity.toDouble())
                put("speed", watermark.speed.toDouble())
                put("textSizeScale", watermark.textSizeScale.toDouble())
                put("logoEnabled", watermark.logoEnabled)
                put("logoMoving", watermark.logoMoving)
                put("logoOpacity", watermark.logoOpacity.toDouble())
                put("logoSpeed", watermark.logoSpeed.toDouble())
                put("logoSizeScale", watermark.logoSizeScale.toDouble())
            })

            put("photoOverlays", JSONArray().apply {
                photoOverlays.forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id)
                        put("path", p.path)
                        put("name", p.name)
                        put("centerX", p.centerX.toDouble())
                        put("centerY", p.centerY.toDouble())
                        put("sizeFraction", p.sizeFraction.toDouble())
                        put("opacity", p.opacity.toDouble())
                        put("isWatermarkLogo", p.isWatermarkLogo)
                    })
                }
            })

            put("textOverlays", JSONArray().apply {
                textOverlays.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("text", t.text)
                        put("centerX", t.centerX.toDouble())
                        put("centerY", t.centerY.toDouble())
                        put("sizeFraction", t.sizeFraction.toDouble())
                        put("opacity", t.opacity.toDouble())
                        put("colorArgb", t.colorArgb)
                        put("showBackdrop", t.showBackdrop)
                        put("backdropOpacity", t.backdropOpacity.toDouble())
                    })
                }
            })
        }
        return obj.toString()
    }

    companion object {
        fun fromJson(json: String?): RenderStudioConfig {
            if (json.isNullOrBlank()) return RenderStudioConfig()
            return runCatching {
                val obj = JSONObject(json)
                val bbObj = obj.optJSONObject("blurBox")
                val blurBox = if (bbObj != null) {
                    BlurBoxSpec(
                        id = bbObj.optString("id", BlurBoxSpec.DEFAULT_ID).ifBlank { BlurBoxSpec.DEFAULT_ID },
                        enabled = bbObj.optBoolean("enabled", false),
                        left = bbObj.optDouble("left", 0.08).toFloat(),
                        top = bbObj.optDouble("top", 0.76).toFloat(),
                        width = bbObj.optDouble("width", 0.84).toFloat(),
                        height = bbObj.optDouble("height", 0.14).toFloat(),
                        blurStrength = bbObj.optInt("blurStrength", 24),
                    )
                } else BlurBoxSpec()

                val extraBlurBoxes = buildList {
                    val arr = obj.optJSONArray("extraBlurBoxes")
                    if (arr != null) {
                        for (i in 0 until minOf(arr.length(), BlurBoxSpec.MAX_EXTRA_BLUR_BOXES)) {
                            val b = arr.optJSONObject(i) ?: continue
                            add(
                                BlurBoxSpec(
                                    id = b.optString("id", "blur_extra_${i + 2}").ifBlank { "blur_extra_${i + 2}" },
                                    enabled = b.optBoolean("enabled", true),
                                    left = b.optDouble("left", 0.0).toFloat(),
                                    top = b.optDouble("top", 0.0).toFloat(),
                                    width = b.optDouble("width", 1.0).toFloat(),
                                    height = b.optDouble("height", 0.14).toFloat(),
                                    blurStrength = b.optInt("blurStrength", 24),
                                )
                            )
                        }
                    }
                }

                val wmObj = obj.optJSONObject("watermark")
                val watermark = if (wmObj != null) {
                    WatermarkSpec(
                        textEnabled = wmObj.optBoolean("textEnabled", false),
                        text = wmObj.optString("text", ""),
                        textOpacity = wmObj.optDouble("textOpacity", 0.55).toFloat(),
                        speed = wmObj.optDouble("speed", 0.30).toFloat(),
                        textSizeScale = wmObj.optDouble("textSizeScale", 1.0).toFloat(),
                        logoEnabled = wmObj.optBoolean("logoEnabled", false),
                        logoMoving = wmObj.optBoolean("logoMoving", true),
                        logoOpacity = wmObj.optDouble("logoOpacity", 0.85).toFloat(),
                        logoSpeed = wmObj.optDouble("logoSpeed", 0.30).toFloat(),
                        logoSizeScale = wmObj.optDouble("logoSizeScale", 1.0).toFloat(),
                    )
                } else WatermarkSpec()

                val photos = buildList {
                    val arr = obj.optJSONArray("photoOverlays")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val p = arr.optJSONObject(i) ?: continue
                            add(
                                PhotoOverlayItem(
                                    id = p.optString("id", "photo_$i"),
                                    path = p.optString("path", ""),
                                    name = p.optString("name", ""),
                                    centerX = p.optDouble("centerX", 0.22).toFloat(),
                                    centerY = p.optDouble("centerY", 0.22).toFloat(),
                                    sizeFraction = p.optDouble("sizeFraction", 0.22).toFloat(),
                                    opacity = p.optDouble("opacity", 1.0).toFloat(),
                                    isWatermarkLogo = p.optBoolean("isWatermarkLogo", false),
                                )
                            )
                        }
                    }
                }

                val texts = buildList {
                    val arr = obj.optJSONArray("textOverlays")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val t = arr.optJSONObject(i) ?: continue
                            add(
                                TextOverlayItem(
                                    id = t.optString("id", "text_$i"),
                                    text = t.optString("text", ""),
                                    centerX = t.optDouble("centerX", 0.5).toFloat(),
                                    centerY = t.optDouble("centerY", 0.16).toFloat(),
                                    sizeFraction = t.optDouble("sizeFraction", 0.07).toFloat(),
                                    opacity = t.optDouble("opacity", 1.0).toFloat(),
                                    colorArgb = t.optLong("colorArgb", 0xFFFFFFFFL),
                                    showBackdrop = t.optBoolean("showBackdrop", false),
                                    backdropOpacity = t.optDouble("backdropOpacity", 0.78).toFloat().coerceIn(0.15f, 1.0f),
                                )
                            )
                        }
                    }
                }

                RenderStudioConfig(
                    aspectRatioId = obj.optString("aspectRatioId", AspectRatioPreset.LANDSCAPE_16_9.id),
                    videoSize = obj.optDouble("videoSize", 1.0).toFloat(),
                    panX = obj.optDouble("panX", 0.0).toFloat(),
                    panY = obj.optDouble("panY", 0.0).toFloat(),
                    zoom = obj.optDouble("zoom", 1.0).toFloat(),
                    fillModeId = obj.optString("fillModeId", FrameFillMode.BLUR.id),
                    backgroundBlur = obj.optDouble("backgroundBlur", 0.45).toFloat(),
                    mirrorModeId = obj.optString("mirrorModeId", MirrorMode.OFF.id),
                    motionEffect = obj.optBoolean("motionEffect", false),
                    grain = obj.optInt("grain", 0),
                    hueDegrees = obj.optDouble("hueDegrees", 0.0).toFloat(),
                    filterPresetId = obj.optString("filterPresetId", LookFilterPreset.NONE.id),
                    photoOverlays = photos,
                    textOverlays = texts,
                    blurBox = blurBox,
                    extraBlurBoxes = extraBlurBoxes,
                    watermark = watermark,
                    lockOverlays = obj.optBoolean("lockOverlays", false),
                    subtitleShortChunks = obj.optBoolean("subtitleShortChunks", true),
                    autoSaveSrt = obj.optBoolean("autoSaveSrt", false),
                    englishAboveBurmese = obj.optBoolean("englishAboveBurmese", false),
                    subtitleColorArgb = obj.optLong("subtitleColorArgb", 0xFFFFFFFFL),
                    subtitleCenterX = obj.optDouble("subtitleCenterX", 0.5).toFloat().coerceIn(0.08f, 0.92f),
                    subtitleCenterY = obj.optDouble("subtitleCenterY", 0.88).toFloat().coerceIn(0.06f, 0.94f),
                )
            }.getOrDefault(RenderStudioConfig())
        }
    }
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
    val isSubtitleMode: Boolean = false,
    val keepOriginalVideo: Boolean = false,
    val pauseBetweenLinesMs: Long = 0L,
) {
    val safeVoiceSpeed: Float get() = voiceSpeed.coerceIn(0.75f, 1.45f)
    val safeOriginalAudioVolume: Float get() = originalAudioVolume.coerceIn(0f, 1f)
    val safeBgmVolume: Float get() = bgmVolume.coerceIn(0f, 0.8f)
    val safePauseBetweenLinesMs: Long get() = pauseBetweenLinesMs.coerceIn(0L, 1_500L)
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

    fun applyRotation(rawWidth: Int, rawHeight: Int, rotationDegrees: Int): Pair<Int, Int> {
        val norm = ((rotationDegrees % 360) + 360) % 360
        return if (norm == 90 || norm == 270) {
            rawHeight to rawWidth
        } else {
            rawWidth to rawHeight
        }
    }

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
            AspectRatioPreset.PORTRAIT_3_4 -> {
                val h = ((baseShortEdge * 4.0) / 3.0).toInt().coerceIn(480, 1440)
                baseShortEdge to h
            }
            AspectRatioPreset.LANDSCAPE_4_3 -> {
                val h = (targetHeight ?: baseShortEdge).coerceIn(360, 1080)
                val w = ((h * 4.0) / 3.0).toInt()
                w to h
            }
            AspectRatioPreset.PORTRAIT_4_5 -> {
                val h = ((baseShortEdge * 5.0) / 4.0).toInt().coerceIn(450, 1350)
                baseShortEdge to h
            }
        }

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

    fun computeViewportScales(
        sourceWidth: Int,
        sourceHeight: Int,
        outputWidth: Int,
        outputHeight: Int,
        zoom: Float,
        videoSize: Float = 1.0f,
        fillMode: FrameFillMode = FrameFillMode.BLUR,
    ): GlViewportScales {
        val safeZoom = zoom.coerceIn(1.0f, 2.0f)
        val safeSize = videoSize.coerceIn(0.5f, 1.5f)
        val combined = safeZoom * safeSize
        if (sourceWidth <= 0 || sourceHeight <= 0 || outputWidth <= 0 || outputHeight <= 0) {
            return GlViewportScales(1f / combined, 1f / combined, 1f, 1f)
        }
        val srcAspect = sourceWidth.toFloat() / sourceHeight.toFloat()
        val outAspect = outputWidth.toFloat() / outputHeight.toFloat()

        // Background cover: fill output completely (crop excess)
        val (coverX, coverY) = if (outAspect > srcAspect) {
            1f to (srcAspect / outAspect)
        } else {
            (outAspect / srcAspect) to 1f
        }

        // Foreground fit (contain) unless fillMode == CROP
        val (baseX, baseY) = if (fillMode == FrameFillMode.CROP) {
            coverX to coverY
        } else if (outAspect > srcAspect) {
            (outAspect / srcAspect) to 1f
        } else {
            1f to (srcAspect / outAspect)
        }

        return GlViewportScales(
            fgScaleX = baseX / combined,
            fgScaleY = baseY / combined,
            bgScaleX = coverX,
            bgScaleY = coverY,
        )
    }

    fun needsAspectFill(
        sourceWidth: Int,
        sourceHeight: Int,
        outputWidth: Int,
        outputHeight: Int,
        zoom: Float,
        videoSize: Float = 1.0f,
        fillMode: FrameFillMode = FrameFillMode.BLUR,
    ): Boolean {
        if (fillMode != FrameFillMode.BLUR) return false
        val scales = computeViewportScales(sourceWidth, sourceHeight, outputWidth, outputHeight, zoom, videoSize, fillMode)
        return scales.fgScaleX > 1.02f || scales.fgScaleY > 1.02f
    }

    fun computePartTimestampUs(
        sampleTimeUs: Long,
        clipStartUs: Long,
        speedFactor: Float,
    ): Long {
        val safeSpeed = speedFactor.coerceIn(0.25f, 4.0f)
        val relative = (sampleTimeUs - clipStartUs).coerceAtLeast(0L)
        return (relative.toDouble() / safeSpeed.toDouble()).toLong()
    }

    fun computeSubtitleNdcRect(
        outputWidth: Int,
        outputHeight: Int,
        bitmapWidth: Int,
        bitmapHeight: Int,
        bottomMarginFraction: Float,
        centerX: Float = 0.5f,
        centerY: Float = -1f,
    ): FloatArray {
        val targetWidthFraction = 0.90f
        val drawW = (outputWidth * targetWidthFraction).coerceAtLeast(160f)
        val scale = drawW / bitmapWidth.coerceAtLeast(1).toFloat()
        val drawH = (bitmapHeight * scale).coerceAtMost(outputHeight * 0.42f)
        val finalScale = if (bitmapHeight * scale > drawH) drawH / bitmapHeight.coerceAtLeast(1).toFloat() else scale
        val halfW = ((bitmapWidth * finalScale) / outputWidth.coerceAtLeast(1).toFloat()).coerceIn(0.15f, 0.96f)
        val heightNdc = ((bitmapHeight * finalScale) * 2f / outputHeight.coerceAtLeast(1).toFloat()).coerceIn(0.05f, 0.85f)
        val halfH = heightNdc / 2f

        if (centerY >= 0f) {
            val ndcX = (centerX.coerceIn(0f, 1f) * 2f) - 1f
            val ndcY = 1f - (centerY.coerceIn(0f, 1f) * 2f)
            val clampedCx = if (halfW >= 0.98f) 0f else ndcX.coerceIn(-0.98f + halfW, 0.98f - halfW)
            val clampedCy = if (halfH >= 0.98f) 0f else ndcY.coerceIn(-0.98f + halfH, 0.98f - halfH)
            return floatArrayOf(clampedCx - halfW, clampedCy - halfH, clampedCx + halfW, clampedCy + halfH)
        }

        val margin = bottomMarginFraction.coerceIn(0.02f, 0.25f)
        val bottomY = (-1f + 2f * margin).coerceIn(-0.96f, 0.5f)
        val topY = (bottomY + heightNdc).coerceAtMost(0.95f)
        return floatArrayOf(-halfW, bottomY, halfW, topY)
    }

    /**
     * Smoothly bounces a floating watermark inside normalized frame coordinates [0.12..0.88].
     */
    fun computeMovingWatermarkCenter(timeSec: Float, speed: Float): Pair<Float, Float> {
        val s = speed.coerceIn(0.05f, 1.0f)
        val tx = abs(((timeSec * s * 0.22f) % 2f) - 1f)
        val ty = abs(((timeSec * s * 0.14f + 0.35f) % 2f) - 1f)
        return (0.14f + tx * 0.72f) to (0.12f + ty * 0.70f)
    }

    fun estimateOutputSizeMbRange(durationMs: Long, outputDims: OutputDimensions): Pair<Int, Int> {
        val sec = (durationMs / 1000.0).coerceAtLeast(10.0)
        val videoBytes = (outputDims.bitrate.toDouble() / 8.0) * sec
        val audioBytes = (128_000.0 / 8.0) * sec
        val midMb = ((videoBytes + audioBytes) / (1024.0 * 1024.0)).toInt().coerceAtLeast(5)
        val low = (midMb * 0.75).toInt().coerceAtLeast(2)
        val high = (midMb * 1.35).toInt().coerceAtLeast(low + 5)
        return low to high
    }

    fun formatEstimatedSizeLabel(durationMs: Long, outputDims: OutputDimensions): String {
        val (low, high) = estimateOutputSizeMbRange(durationMs, outputDims)
        return if (high >= 1000) {
            String.format(java.util.Locale.US, "~%.1f–%.1f GB", low / 1024f, high / 1024f)
        } else {
            "~$low–$high MB"
        }
    }

    fun aspectRatioDiffers(srcW: Int, srcH: Int, outW: Int, outH: Int): Boolean {
        if (srcW <= 0 || srcH <= 0 || outW <= 0 || outH <= 0) return false
        val r1 = srcW.toFloat() / srcH.toFloat()
        val r2 = outW.toFloat() / outH.toFloat()
        return abs(r1 - r2) > 0.03f
    }
}
