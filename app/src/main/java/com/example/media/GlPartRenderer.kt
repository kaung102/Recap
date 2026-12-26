package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Surface
import com.example.ui.theme.MyanmarSubtitleFont
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class GlPartResult(
    val outputFile: File,
    val width: Int,
    val height: Int,
    val durationUs: Long,
    val frameCount: Int,
)

data class SingleSessionRenderResult(
    val outputFile: File,
    val width: Int,
    val height: Int,
    val totalDurationUs: Long,
    val partStartTimesUs: List<Long>,
    val partEndTimesUs: List<Long>,
    val totalFrameCount: Int,
)

data class SourceVideoSpecs(
    val displayWidth: Int,
    val displayHeight: Int,
    val rotationDegrees: Int,
    val frameRate: Int,
    val mimeType: String,
    val videoTrackIndex: Int,
    val mediaFormat: MediaFormat,
)

data class PreparedPhotoOverlay(
    val item: PhotoOverlayItem,
    val bitmap: Bitmap,
)

data class PreparedTextOverlay(
    val item: TextOverlayItem,
    val bitmap: Bitmap,
)

/**
 * App-owned on-device OpenGL ES 2.0 / EGL14 video part renderer.
 *
 * Applies per-part transformations & effects straight in GL shaders:
 * - Aspect ratio framing (7 presets) + Fill Mode (`Blur` / `Black` / `Crop`)
 * - Video Size, Pan Move (X/Y), Zoom, Mirror (`Off` / `Full` / `Random`), subtle Motion Effect
 * - Film Grain noise, YIQ Hue rotation, 11 Look Filter color presets
 * - Masked frosted Blur Box over original subtitles/watermarks
 * - Multi-layer draggable Photo & Text overlays, bouncing Text Watermark, and Burmese subtitle burn-in
 */
class GlPartRenderer(private val context: Context) {

    companion object {
        private const val TIMEOUT_US = 500L
        private const val MAX_IDLE_POLLS = 800
        private const val MAX_PART_DRAIN_POLLS = 180
        private const val SEQUENTIAL_SKIP_WINDOW_US = 12_000_000L
        const val DEFAULT_IFRAME_INTERVAL_SEC = 2

        /**
         * Creates the device's explicit hardware encoder (falling back to default mime lookup)
         * and configures realtime priority + high operating rate so SoC encoders run at max
         * offline speed instead of throttling to 30fps wallclock. Falls back cleanly if a vendor
         * codec rejects the optional tuning keys.
         */
        internal fun createAndConfigureFastEncoder(
            outMime: String,
            codecInfo: HardwareCodecInfo,
            useHevc: Boolean,
            width: Int,
            height: Int,
            bitrate: Int,
            targetFps: Int,
        ): MediaCodec {
            val preferredName = if (useHevc) codecInfo.hevcEncoderName else codecInfo.h264EncoderName
            val isPreferredHw = if (useHevc) codecInfo.hevcIsHardware else codecInfo.h264IsHardware
            val encoder = if (preferredName != null && isPreferredHw) {
                runCatching { MediaCodec.createByCodecName(preferredName) }
                    .getOrElse { MediaCodec.createEncoderByType(outMime) }
            } else {
                MediaCodec.createEncoderByType(outMime)
            }

            fun buildFormat(withTurboTuning: Boolean): MediaFormat =
                MediaFormat.createVideoFormat(outMime, width, height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, DEFAULT_IFRAME_INTERVAL_SEC)
                    if (withTurboTuning) {
                        setInteger(MediaFormat.KEY_PRIORITY, 0)
                        setInteger(MediaFormat.KEY_OPERATING_RATE, maxOf(targetFps * 4, 120))
                    }
                }

            try {
                encoder.configure(buildFormat(withTurboTuning = true), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            } catch (_: Exception) {
                runCatching { encoder.reset() }
                encoder.configure(buildFormat(withTurboTuning = false), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            return encoder
        }

        /**
         * Configures the hardware video decoder with realtime priority and high operating rate
         * so offline rendering decodes as fast as the SoC allows rather than pacing at 30fps.
         * Falls back safely if a device decoder rejects the optional tuning keys.
         */
        internal fun createAndConfigureFastDecoder(
            sourceSpecs: SourceVideoSpecs,
            outputSurface: Surface,
        ): MediaCodec {
            val decoder = MediaCodec.createDecoderByType(sourceSpecs.mimeType)
            val baseFormat = sourceSpecs.mediaFormat
            val tunedApplied = try {
                baseFormat.setInteger(MediaFormat.KEY_PRIORITY, 0)
                baseFormat.setInteger(MediaFormat.KEY_OPERATING_RATE, 120)
                decoder.configure(baseFormat, outputSurface, null, 0)
                true
            } catch (_: Exception) {
                false
            }
            if (!tunedApplied) {
                runCatching { decoder.reset() }
                runCatching {
                    // Strip tuning keys before retrying safe default configuration
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        baseFormat.removeKey(MediaFormat.KEY_OPERATING_RATE)
                        baseFormat.removeKey(MediaFormat.KEY_PRIORITY)
                    }
                }
                decoder.configure(baseFormat, outputSurface, null, 0)
            }
            decoder.start()
            return decoder
        }

        fun inspectSourceVideo(sourceFile: File): SourceVideoSpecs {
            val retriever = MediaMetadataRetriever()
            var rotation = 0
            var rawW = 0
            var rawH = 0
            try {
                retriever.setDataSource(sourceFile.absolutePath)
                rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
                rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
            } finally {
                runCatching { retriever.release() }
            }

            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(sourceFile.absolutePath)
                var videoTrack = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/")) {
                        videoTrack = i
                        format = fmt
                        break
                    }
                }
                require(videoTrack >= 0 && format != null) {
                    "Source file contains no video track: ${sourceFile.name}"
                }
                if (rawW <= 0) rawW = format.getIntOrDefault(MediaFormat.KEY_WIDTH, 1280)
                if (rawH <= 0) rawH = format.getIntOrDefault(MediaFormat.KEY_HEIGHT, 720)
                if (rotation == 0 && format.containsKey(MediaFormat.KEY_ROTATION)) {
                    rotation = format.getInteger(MediaFormat.KEY_ROTATION)
                }
                val fps = format.getIntOrDefault(MediaFormat.KEY_FRAME_RATE, 30).coerceIn(15, 60)
                val (dispW, dispH) = RenderPipelineMath.applyRotation(rawW, rawH, rotation)
                return SourceVideoSpecs(
                    displayWidth = dispW,
                    displayHeight = dispH,
                    rotationDegrees = rotation,
                    frameRate = fps,
                    mimeType = format.getString(MediaFormat.KEY_MIME).orEmpty(),
                    videoTrackIndex = videoTrack,
                    mediaFormat = format,
                )
            } finally {
                runCatching { extractor.release() }
            }
        }

        private fun MediaFormat.getIntOrDefault(key: String, defaultValue: Int): Int {
            return if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(defaultValue) else defaultValue
        }

        /**
         * Returns (motionScale, panOffsetX, panOffsetY) for subtle breathing zoom/pan motion.
         * Strictly returns (1.0f, 0.0f, 0.0f) when [enabled] is false.
         */
        internal fun computeMotionEffect(enabled: Boolean, globalTimeSec: Float): Triple<Float, Float, Float> {
            if (!enabled) return Triple(1.0f, 0.0f, 0.0f)
            val motionScale = 1.0f + 0.075f * (0.5f + 0.5f * sin(globalTimeSec * 0.9f).toFloat())
            val maxPan = ((motionScale - 1.0f) / motionScale) * 0.40f
            val panX = sin(globalTimeSec * 0.55f).toFloat() * maxPan
            val panY = kotlin.math.cos(globalTimeSec * 0.42f).toFloat() * maxPan * 0.65f
            return Triple(motionScale, panX, panY)
        }

        fun renderSubtitleBitmap(
            text: String,
            typeface: Typeface,
            burnIn: BurnIn,
            canvasWidth: Int = SubtitleOverlayHelper.CANVAS_WIDTH,
            canvasHeight: Int = SubtitleOverlayHelper.CANVAS_HEIGHT,
        ): Bitmap {
            val bitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.TRANSPARENT)

            val subColor = burnIn.colorArgb.toInt()
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = subColor
                textSize = burnIn.fontSizePx.coerceIn(22f, 72f)
                this.typeface = typeface
                val shadowRadius = if (burnIn.showBackdrop) 4f else 7f
                setShadowLayer(shadowRadius, 0f, 2f, Color.argb(235, 0, 0, 0))
            }

            val maxTextWidth = (canvasWidth * if (burnIn.shortChunks) 0.94f else 0.90f).toInt()
            val (topEnglishLine, rawBottomBurmese) = DualSubtitleHelper.split(text)
            val cleanText = rawBottomBurmese.ifBlank { text.trim() }
            val baseSize = burnIn.fontSizePx.coerceIn(24f, 72f)
            // Short chunks auto-fit gently to 1 crisp punchy line (no orphan 2-line wrap, zero truncation).
            // Whole line auto-scales so every word fits comfortably.
            var effectiveSize = if (!burnIn.shortChunks) {
                when {
                    cleanText.length > 160 -> (baseSize * 0.72f).coerceAtLeast(24f)
                    cleanText.length > 110 -> (baseSize * 0.82f).coerceAtLeast(26f)
                    cleanText.length > 75 -> (baseSize * 0.90f).coerceAtLeast(28f)
                    else -> baseSize
                }
            } else {
                baseSize
            }
            textPaint.textSize = effectiveSize

            var staticLayout = StaticLayout.Builder
                .obtain(cleanText, 0, cleanText.length, textPaint, maxTextWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(6f, 1.12f)
                .setIncludePad(true)
                .setMaxLines(if (burnIn.shortChunks) 10 else 6)
                .build()

            if (burnIn.shortChunks && staticLayout.lineCount > 1) {
                var candidate = effectiveSize - 3f
                while (candidate >= 24f && staticLayout.lineCount > 1) {
                    textPaint.textSize = candidate
                    staticLayout = StaticLayout.Builder
                        .obtain(cleanText, 0, cleanText.length, textPaint, maxTextWidth)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setLineSpacing(6f, 1.12f)
                        .setIncludePad(true)
                        .setMaxLines(10)
                        .build()
                    effectiveSize = candidate
                    candidate -= 3f
                }
            }

            // Optional English/source line above Burmese
            var topPaint: TextPaint? = null
            var topLayout: StaticLayout? = null
            var topEffectiveSize = 0f
            val topGap = if (topEnglishLine != null) 6f else 0f
            if (topEnglishLine != null) {
                topEffectiveSize = (baseSize * 0.68f).coerceIn(18f, 44f)
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(248, 236, 186) // crisp soft-gold/white contrast above Burmese
                    textSize = topEffectiveSize
                    this.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    val shadowRadius = if (burnIn.showBackdrop) 3f else 6f
                    setShadowLayer(shadowRadius, 0f, 2f, Color.argb(235, 0, 0, 0))
                }
                var tl = StaticLayout.Builder
                    .obtain(topEnglishLine, 0, topEnglishLine.length, tp, maxTextWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(3f, 1.08f)
                    .setIncludePad(false)
                    .setMaxLines(2)
                    .build()
                if (tl.lineCount > 2) {
                    tp.textSize = (topEffectiveSize * 0.80f).coerceAtLeast(16f)
                    topEffectiveSize = tp.textSize
                    tl = StaticLayout.Builder
                        .obtain(topEnglishLine, 0, topEnglishLine.length, tp, maxTextWidth)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setLineSpacing(3f, 1.08f)
                        .setIncludePad(false)
                        .setMaxLines(2)
                        .build()
                }
                topPaint = tp
                topLayout = tl
            }

            val topHeight = topLayout?.height?.toFloat() ?: 0f
            val bottomHeight = staticLayout.height.toFloat()
            val totalTextHeight = topHeight + topGap + bottomHeight
            var maxLineWidth = 0f
            for (i in 0 until staticLayout.lineCount) {
                maxLineWidth = maxOf(maxLineWidth, staticLayout.getLineWidth(i))
            }
            if (topLayout != null) {
                for (i in 0 until topLayout.lineCount) {
                    maxLineWidth = maxOf(maxLineWidth, topLayout.getLineWidth(i))
                }
            }

            val padX = if (burnIn.showBackdrop) 26f else 18f
            val padY = if (burnIn.showBackdrop) 14f else 10f
            val bottomPadding = 10f
            val boxWidth = (maxLineWidth + padX * 2).coerceAtMost(canvasWidth * 0.96f)
            val boxLeft = (canvasWidth - boxWidth) / 2f
            val boxBottom = canvasHeight - bottomPadding
            val boxTop = (boxBottom - totalTextHeight - padY * 2).coerceAtLeast(8f)

            if (burnIn.showBackdrop) {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(155, 10, 10, 14)
                }
                canvas.drawRoundRect(
                    RectF(boxLeft, boxTop, boxLeft + boxWidth, boxBottom),
                    18f,
                    18f,
                    bgPaint,
                )
            }

            canvas.save()
            canvas.translate((canvasWidth - maxTextWidth) / 2f, boxTop + padY)

            if (topLayout != null && topPaint != null && topEnglishLine != null) {
                if (!burnIn.showBackdrop) {
                    val topStrokePaint = TextPaint(topPaint).apply {
                        style = Paint.Style.STROKE
                        strokeJoin = Paint.Join.ROUND
                        strokeMiter = 4f
                        strokeWidth = (topEffectiveSize * 0.14f).coerceIn(3f, 6f)
                        color = Color.argb(235, 0, 0, 0)
                        clearShadowLayer()
                    }
                    val topStrokeLayout = StaticLayout.Builder
                        .obtain(topEnglishLine, 0, topEnglishLine.length, topStrokePaint, maxTextWidth)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setLineSpacing(3f, 1.08f)
                        .setIncludePad(false)
                        .setMaxLines(2)
                        .build()
                    topStrokeLayout.draw(canvas)
                }
                topLayout.draw(canvas)
                canvas.translate(0f, topHeight + topGap)
            }

            if (!burnIn.showBackdrop) {
                // Crisp dark outline behind text over blurred video (clean reference-video style)
                val strokePaint = TextPaint(textPaint).apply {
                    style = Paint.Style.STROKE
                    strokeJoin = Paint.Join.ROUND
                    strokeMiter = 4f
                    strokeWidth = (effectiveSize * 0.14f).coerceIn(4f, 8f)
                    color = Color.argb(235, 0, 0, 0)
                    clearShadowLayer()
                }
                val strokeLayout = StaticLayout.Builder
                    .obtain(cleanText, 0, cleanText.length, strokePaint, maxTextWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(6f, 1.12f)
                    .setIncludePad(true)
                    .setMaxLines(if (burnIn.shortChunks) 10 else 6)
                    .build()
                strokeLayout.draw(canvas)
            }
            staticLayout.draw(canvas)
            canvas.restore()

            return bitmap
        }

        fun renderTextOverlayBitmap(
            text: String,
            colorArgb: Long,
            sizeScale: Float = 1.0f,
            showBackdrop: Boolean = false,
            backdropOpacity: Float = 0.78f,
        ): Bitmap {
            val clean = text.trim().ifEmpty { " " }
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colorArgb.toInt()
                textSize = (46f * sizeScale.coerceIn(0.5f, 2.0f)).coerceIn(22f, 96f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                if (!showBackdrop) {
                    setShadowLayer(5f, 0f, 2f, Color.argb(210, 0, 0, 0))
                }
            }
            val padX = if (showBackdrop) 30 else 24
            val padY = if (showBackdrop) 18 else 14
            val w = (paint.measureText(clean) + padX * 2).toInt().coerceIn(80, 960)
            val fm = paint.fontMetrics
            val h = ((fm.descent - fm.ascent) + padY * 2).toInt().coerceIn(48, 220)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.TRANSPARENT)
            if (showBackdrop) {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb((backdropOpacity.coerceIn(0.15f, 1f) * 255f).toInt(), 0, 0, 0)
                    style = Paint.Style.FILL
                }
                val radius = (h * 0.24f).coerceIn(10f, 28f)
                canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), radius, radius, bgPaint)
            }
            canvas.drawText(clean, padX.toFloat(), padY - fm.ascent, paint)
            return bitmap
        }

        fun renderWatermarkBitmap(text: String, alpha: Float, sizeScale: Float = 1.0f): Bitmap {
            val clean = text.trim()
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((alpha.coerceIn(0.15f, 1f) * 255).toInt(), 255, 255, 255)
                textSize = (40f * sizeScale.coerceIn(0.5f, 1.8f)).coerceIn(20f, 84f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setShadowLayer(4f, 0f, 2f, Color.argb((alpha.coerceIn(0.15f, 1f) * 200).toInt(), 0, 0, 0))
            }
            val padX = 22
            val padY = 14
            val w = (paint.measureText(clean) + padX * 2).toInt().coerceIn(80, 760)
            val fm = paint.fontMetrics
            val h = ((fm.descent - fm.ascent) + padY * 2).toInt().coerceIn(48, 180)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.TRANSPARENT)
            canvas.drawText(clean, padX.toFloat(), padY - fm.ascent, paint)
            return bitmap
        }
    }

    fun renderPart(
        partIndex: Int = 0,
        sourceFile: File,
        sourceSpecs: SourceVideoSpecs,
        outputDims: OutputDimensions,
        videoStartMs: Long,
        videoEndMs: Long,
        speedFactor: Float,
        subtitleText: String,
        settings: RenderSettings,
        burnIn: BurnIn,
        overlay: OverlaySpec,
        look: LookSpec,
        outputPartFile: File,
        partGlobalStartSec: Float = 0f,
        targetDurationMs: Long = 0L,
        spokenDurationMs: Long = 0L,
        cachedLogoBitmap: Bitmap? = null,
        cachedWatermarkBitmap: Bitmap? = null,
        preparedPhotos: List<PreparedPhotoOverlay> = emptyList(),
        preparedTexts: List<PreparedTextOverlay> = emptyList(),
        subtitleTypeface: Typeface = MyanmarSubtitleFont.byId(burnIn.fontId).resolveTypeface(context),
        isCancelled: AtomicBoolean = AtomicBoolean(false),
        isPaused: AtomicBoolean = AtomicBoolean(false),
    ): GlPartResult {
        outputPartFile.parentFile?.mkdirs()
        if (outputPartFile.exists()) outputPartFile.delete()

        val clipStartUs = (videoStartMs * 1000L).coerceAtLeast(0L)
        val clipEndUs = (videoEndMs * 1000L).coerceAtLeast(clipStartUs + 300_000L)
        val targetFps = settings.targetFps.coerceIn(24, 60)

        val codecInfo = HardwareCodecHelper.inspectDeviceEncoders()
        val useHevc = settings.preferHevc && codecInfo.hevcEncoderName != null
        val outMime = if (useHevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC

        val encoder = createAndConfigureFastEncoder(
            outMime = outMime,
            codecInfo = codecInfo,
            useHevc = useHevc,
            width = outputDims.width,
            height = outputDims.height,
            bitrate = outputDims.bitrate,
            targetFps = targetFps,
        )
        var eglSurface: EglCodecSurface? = null
        var textureSurface: GlOutputTextureSurface? = null
        var glScene: GlPartScene? = null
        var decoder: MediaCodec? = null
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var subtitleBitmap: Bitmap? = null
        val subtitleChunkBitmaps = mutableListOf<Triple<Bitmap, Long, Long>>()

        var muxerTrack = -1
        var muxerStarted = false
        var frameCount = 0
        var firstPtsUs = -1L
        var lastPtsUs = -1L
        var lastStMatrix: FloatArray? = null
        val expectedVideoUs = (((clipEndUs - clipStartUs).toDouble()) / speedFactor.coerceIn(0.35f, 3.0f).toDouble()).toLong().coerceAtLeast(300_000L)
        val targetDurationUs = maxOf(expectedVideoUs, targetDurationMs * 1000L)

        try {
            val inputSurface = encoder.createInputSurface()
            encoder.start()

            eglSurface = EglCodecSurface(inputSurface)
            eglSurface.makeCurrent()

            glScene = GlPartScene()
            glScene.init()

            val oesTexId = glScene.createOesTexture()
            textureSurface = GlOutputTextureSurface(oesTexId)

            if (burnIn.enabled && subtitleText.isNotBlank()) {
                val subtitleSpanUs = if (spokenDurationMs > 0L) {
                    (spokenDurationMs * 1000L).coerceIn(150_000L, targetDurationUs)
                } else {
                    targetDurationUs
                }
                val (topLine, bottomLine) = DualSubtitleHelper.split(subtitleText)
                val timedChunks = SubtitleChunker.buildTimedChunks(
                    text = bottomLine.ifBlank { subtitleText },
                    totalDurationUs = subtitleSpanUs,
                    shortChunks = burnIn.shortChunks,
                )
                val englishChunks = if (topLine != null && burnIn.shortChunks) {
                    SubtitleChunker.splitEnglishToMatchCount(topLine, timedChunks.size)
                } else {
                    emptyList()
                }
                timedChunks.forEachIndexed { chunkIdx, chunk ->
                    val pairedTop = when {
                        topLine == null -> null
                        burnIn.shortChunks && englishChunks.isNotEmpty() -> englishChunks[chunkIdx.coerceAtMost(englishChunks.lastIndex)]
                        else -> topLine
                    }
                    val chunkText = if (!pairedTop.isNullOrBlank()) "$pairedTop${DualSubtitleHelper.SEP}${chunk.text}" else chunk.text
                    val bmp = renderSubtitleBitmap(
                        text = chunkText,
                        typeface = subtitleTypeface,
                        burnIn = burnIn,
                    )
                    subtitleChunkBitmaps.add(Triple(bmp, chunk.startUs, chunk.endUs))
                }
                subtitleBitmap = subtitleChunkBitmaps.firstOrNull()?.first
            }
            glScene.uploadOverlays(
                subtitleChunks = subtitleChunkBitmaps,
                logoBitmap = if (overlay.hasLegacyLogo) cachedLogoBitmap else null,
                watermarkBitmap = if (overlay.hasWatermark) cachedWatermarkBitmap else null,
                photoOverlays = preparedPhotos,
                textOverlays = preparedTexts,
            )

            extractor = MediaExtractor().apply {
                setDataSource(sourceFile.absolutePath)
                selectTrack(sourceSpecs.videoTrackIndex)
                seekTo(clipStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            decoder = MediaCodec.createDecoderByType(sourceSpecs.mimeType).apply {
                configure(sourceSpecs.mediaFormat, textureSurface.surface, null, 0)
                start()
            }

            muxer = MediaMuxer(outputPartFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            val scales = RenderPipelineMath.computeViewportScales(
                sourceWidth = sourceSpecs.displayWidth,
                sourceHeight = sourceSpecs.displayHeight,
                outputWidth = outputDims.width,
                outputHeight = outputDims.height,
                zoom = look.safeZoom,
                videoSize = look.safeVideoSize,
                fillMode = look.fillMode,
            )
            val drawBlurredBg = RenderPipelineMath.needsAspectFill(
                sourceWidth = sourceSpecs.displayWidth,
                sourceHeight = sourceSpecs.displayHeight,
                outputWidth = outputDims.width,
                outputHeight = outputDims.height,
                zoom = look.safeZoom,
                videoSize = look.safeVideoSize,
                fillMode = look.fillMode,
            )
            val flipPart = look.isFlippedForPart(partIndex)

            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var idlePolls = 0

            val drainEncoder = { endOfStream: Boolean ->
                if (endOfStream) encoder.signalEndOfInputStream()
                var done = false
                while (!done) {
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, if (endOfStream) TIMEOUT_US else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) done = true
                            else if (++idlePolls > MAX_IDLE_POLLS) done = true
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerTrack = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            idlePolls = 0
                            val encodedBuf = encoder.getOutputBuffer(outIdx)
                            if (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                                encInfo.size = 0
                            }
                            if (encInfo.size > 0 && muxerStarted && encodedBuf != null) {
                                encodedBuf.position(encInfo.offset)
                                encodedBuf.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxerTrack, encodedBuf, encInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                encoderDone = true
                                done = true
                            }
                        }
                        else -> done = true
                    }
                }
            }

            while (!encoderDone) {
                if (isCancelled.get()) throw InterruptedException("Render cancelled")
                while (isPaused.get() && !isCancelled.get()) {
                    Thread.sleep(150L)
                }
                if (isCancelled.get()) throw InterruptedException("Render cancelled")

                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        val sampleTimeUs = extractor.sampleTime
                        if (sampleSize < 0 || sampleTimeUs > clipEndUs) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTimeUs, 0)
                            extractor.advance()
                        }
                    }
                }

                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                        outIdx >= 0 -> {
                            val isEos = decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            val inRange = decInfo.size > 0 && decInfo.presentationTimeUs >= clipStartUs
                            decoder.releaseOutputBuffer(outIdx, inRange)

                            if (inRange) {
                                if (textureSurface.awaitNewImage(timeoutMs = 2_000L)) {
                                    val stMatrix = textureSurface.getTransformMatrix()
                                    val rawPtsUs = RenderPipelineMath.computePartTimestampUs(
                                        sampleTimeUs = decInfo.presentationTimeUs,
                                        clipStartUs = clipStartUs,
                                        speedFactor = speedFactor,
                                    )
                                    val monotonicPtsUs = if (rawPtsUs <= lastPtsUs) {
                                        lastPtsUs + (1_000_000L / targetFps)
                                    } else {
                                        rawPtsUs
                                    }
                                    if (firstPtsUs < 0L) firstPtsUs = monotonicPtsUs
                                    lastPtsUs = monotonicPtsUs
                                    lastStMatrix = stMatrix.copyOf()

                                    val localTimeSec = monotonicPtsUs / 1_000_000f
                                    val globalTimeSec = partGlobalStartSec + localTimeSec
                                    val (motionScale, mPanX, mPanY) = computeMotionEffect(look.motionEffect, globalTimeSec)
                                    val animatedScales = GlViewportScales(
                                        fgScaleX = scales.fgScaleX / motionScale,
                                        fgScaleY = scales.fgScaleY / motionScale,
                                        bgScaleX = scales.bgScaleX,
                                        bgScaleY = scales.bgScaleY,
                                    )

                                    glScene.drawFrame(
                                        stMatrix = stMatrix,
                                        outputWidth = outputDims.width,
                                        outputHeight = outputDims.height,
                                        scales = animatedScales,
                                        panOffsetX = -(look.safePanX / 100f) * 0.45f + mPanX,
                                        panOffsetY = (look.safePanY / 100f) * 0.45f + mPanY,
                                        drawBlurredBackground = drawBlurredBg,
                                        blurStrength = look.safeBlur,
                                        mirrorHorizontal = flipPart,
                                        look = look,
                                        burnIn = burnIn,
                                        overlay = overlay,
                                        localTimeUs = monotonicPtsUs,
                                        globalTimeSec = globalTimeSec,
                                        logoDims = cachedLogoBitmap?.takeIf { overlay.hasLegacyLogo }?.let { it.width to it.height },
                                        watermarkDims = cachedWatermarkBitmap?.takeIf { overlay.hasWatermark }?.let { it.width to it.height },
                                    )
                                    eglSurface.setPresentationTime(monotonicPtsUs * 1000L)
                                    eglSurface.swapBuffers()
                                    frameCount++
                                }
                            }

                            if (isEos) {
                                // Hold the final decoded frame so narration audio is NEVER cut off early
                                val holdMatrix = lastStMatrix
                                val frameStepUs = (1_000_000L / targetFps).coerceAtLeast(16_667L)
                                if (targetDurationMs > 0L && holdMatrix != null && frameCount > 0 && lastPtsUs >= 0L) {
                                    var holdPtsUs = lastPtsUs + frameStepUs
                                    var heldCount = 0
                                    val maxHoldFrames = ((targetDurationUs - lastPtsUs) / frameStepUs).toInt().coerceIn(0, targetFps * 25)
                                    while (holdPtsUs <= targetDurationUs && heldCount < maxHoldFrames && !isCancelled.get()) {
                                        val globalTimeSec = partGlobalStartSec + (holdPtsUs / 1_000_000f)
                                        val (motionScale, mPanX, mPanY) = computeMotionEffect(look.motionEffect, globalTimeSec)
                                        val animatedScales = GlViewportScales(
                                            fgScaleX = scales.fgScaleX / motionScale,
                                            fgScaleY = scales.fgScaleY / motionScale,
                                            bgScaleX = scales.bgScaleX,
                                            bgScaleY = scales.bgScaleY,
                                        )
                                        glScene.drawFrame(
                                            stMatrix = holdMatrix,
                                            outputWidth = outputDims.width,
                                            outputHeight = outputDims.height,
                                            scales = animatedScales,
                                            panOffsetX = -(look.safePanX / 100f) * 0.45f + mPanX,
                                            panOffsetY = (look.safePanY / 100f) * 0.45f + mPanY,
                                            drawBlurredBackground = drawBlurredBg,
                                            blurStrength = look.safeBlur,
                                            mirrorHorizontal = flipPart,
                                            look = look,
                                            burnIn = burnIn,
                                            overlay = overlay,
                                            localTimeUs = holdPtsUs,
                                            globalTimeSec = globalTimeSec,
                                            logoDims = cachedLogoBitmap?.takeIf { overlay.hasLegacyLogo }?.let { it.width to it.height },
                                            watermarkDims = cachedWatermarkBitmap?.takeIf { overlay.hasWatermark }?.let { it.width to it.height },
                                        )
                                        eglSurface.setPresentationTime(holdPtsUs * 1000L)
                                        eglSurface.swapBuffers()
                                        lastPtsUs = holdPtsUs
                                        holdPtsUs += frameStepUs
                                        frameCount++
                                        heldCount++
                                        if (heldCount % 4 == 0) drainEncoder(false)
                                    }
                                }
                                decoderDone = true
                                drainEncoder(true)
                            }
                        }
                    }
                }

                if (!encoderDone) {
                    drainEncoder(false)
                    if (decoderDone && idlePolls > MAX_IDLE_POLLS) {
                        encoderDone = true
                    }
                }
            }

            if (!muxerStarted || frameCount == 0) {
                error("GlPartRenderer produced 0 frames for clip ${videoStartMs}ms-${videoEndMs}ms")
            }

            val spanUs = if (firstPtsUs >= 0L && lastPtsUs >= firstPtsUs) {
                lastPtsUs - firstPtsUs
            } else {
                lastPtsUs.coerceAtLeast(0L)
            }
            val finalDurationUs = (spanUs + (1_000_000L / targetFps)).coerceAtLeast(100_000L)
            return GlPartResult(
                outputFile = outputPartFile,
                width = outputDims.width,
                height = outputDims.height,
                durationUs = finalDurationUs,
                frameCount = frameCount,
            )
        } finally {
            subtitleChunkBitmaps.forEach { it.first.recycle() }
            subtitleBitmap = null
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor?.release() }
            runCatching { textureSurface?.release() }
            runCatching { glScene?.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { eglSurface?.release() }
            runCatching {
                if (muxerStarted) muxer?.stop()
                muxer?.release()
            }
        }
    }

    /**
     * Fast single-session hardware GL pipeline: reuses ONE MediaCodec encoder, ONE EGL14
     * context, ONE GlPartScene (shaders + logo/watermark/photo/text textures uploaded once),
     * ONE MediaExtractor + decoder (with smart sequential decode / flush-on-jump), and ONE
     * MediaMuxer writing directly to [outputVideoFile]. Eliminates N× codec/shader teardowns
     * and the entire temp-part MP4 concatenation pass.
     */
    fun renderAllPartsSingleSession(
        sourceFile: File,
        sourceSpecs: SourceVideoSpecs,
        outputDims: OutputDimensions,
        timeline: List<RenderSegmentTimeline>,
        settings: RenderSettings,
        outputVideoFile: File,
        cachedLogoBitmap: Bitmap? = null,
        cachedWatermarkBitmap: Bitmap? = null,
        preparedPhotos: List<PreparedPhotoOverlay> = emptyList(),
        preparedTexts: List<PreparedTextOverlay> = emptyList(),
        subtitleTypeface: Typeface = MyanmarSubtitleFont.byId(settings.burnIn.fontId).resolveTypeface(context),
        isCancelled: AtomicBoolean = AtomicBoolean(false),
        isPaused: AtomicBoolean = AtomicBoolean(false),
        onPartProgress: (completedParts: Int, totalParts: Int) -> Unit = { _, _ -> },
    ): SingleSessionRenderResult {
        require(timeline.isNotEmpty()) { "Timeline is empty" }
        outputVideoFile.parentFile?.mkdirs()
        if (outputVideoFile.exists()) outputVideoFile.delete()

        val burnIn = settings.burnIn
        val overlay = settings.overlay
        val look = settings.look
        val targetFps = settings.targetFps.coerceIn(24, 60)
        val frameStepUs = (1_000_000L / targetFps).coerceAtLeast(16_667L)

        val codecInfo = HardwareCodecHelper.inspectDeviceEncoders()
        val useHevc = settings.preferHevc && codecInfo.hevcEncoderName != null
        val outMime = if (useHevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC

        val scales = RenderPipelineMath.computeViewportScales(
            sourceWidth = sourceSpecs.displayWidth,
            sourceHeight = sourceSpecs.displayHeight,
            outputWidth = outputDims.width,
            outputHeight = outputDims.height,
            zoom = look.safeZoom,
            videoSize = look.safeVideoSize,
            fillMode = look.fillMode,
        )
        val drawBlurredBg = RenderPipelineMath.needsAspectFill(
            sourceWidth = sourceSpecs.displayWidth,
            sourceHeight = sourceSpecs.displayHeight,
            outputWidth = outputDims.width,
            outputHeight = outputDims.height,
            zoom = look.safeZoom,
            videoSize = look.safeVideoSize,
            fillMode = look.fillMode,
        )
        val logoDims = cachedLogoBitmap?.takeIf { overlay.hasLegacyLogo }?.let { it.width to it.height }
        val watermarkDims = cachedWatermarkBitmap?.takeIf { overlay.hasWatermark }?.let { it.width to it.height }

        val encoder = createAndConfigureFastEncoder(
            outMime = outMime,
            codecInfo = codecInfo,
            useHevc = useHevc,
            width = outputDims.width,
            height = outputDims.height,
            bitrate = outputDims.bitrate,
            targetFps = targetFps,
        )
        var eglSurface: EglCodecSurface? = null
        var textureSurface: GlOutputTextureSurface? = null
        var glScene: GlPartScene? = null
        var decoder: MediaCodec? = null
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null

        var muxerTrack = -1
        var muxerStarted = false
        var encoderDone = false
        var idlePolls = 0
        var totalFrameCount = 0
        var lastOutputPtsUs = -1L
        var globalPtsCursorUs = 0L
        var lastDecodedSourceUs = -1L
        var extractorAtEof = false
        var lastStMatrix: FloatArray? = null
        val lastStMatrixBuf = FloatArray(16)

        val partStartsUs = ArrayList<Long>(timeline.size)
        val partEndsUs = ArrayList<Long>(timeline.size)
        val decInfo = MediaCodec.BufferInfo()
        val encInfo = MediaCodec.BufferInfo()

        val drainEncoder = { endOfStream: Boolean ->
            if (endOfStream) encoder.signalEndOfInputStream()
            var done = false
            while (!done) {
                val outIdx = encoder.dequeueOutputBuffer(encInfo, if (endOfStream) TIMEOUT_US else 0L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) done = true
                        else if (++idlePolls > MAX_IDLE_POLLS) done = true
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            muxerTrack = muxer!!.addTrack(encoder.outputFormat)
                            muxer!!.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        idlePolls = 0
                        val encodedBuf = encoder.getOutputBuffer(outIdx)
                        if (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            encInfo.size = 0
                        }
                        if (encInfo.size > 0 && muxerStarted && encodedBuf != null) {
                            encodedBuf.position(encInfo.offset)
                            encodedBuf.limit(encInfo.offset + encInfo.size)
                            muxer!!.writeSampleData(muxerTrack, encodedBuf, encInfo)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            encoderDone = true
                            done = true
                        }
                    }
                    else -> done = true
                }
            }
        }

        try {
            val inputSurface = encoder.createInputSurface()
            encoder.start()

            eglSurface = EglCodecSurface(inputSurface)
            eglSurface.makeCurrent()

            glScene = GlPartScene()
            glScene.init()

            val oesTexId = glScene.createOesTexture()
            textureSurface = GlOutputTextureSurface(oesTexId)

            // Upload shared static overlays ONCE for the entire video
            glScene.uploadOverlays(
                subtitleChunks = emptyList(),
                logoBitmap = if (overlay.hasLegacyLogo) cachedLogoBitmap else null,
                watermarkBitmap = if (overlay.hasWatermark) cachedWatermarkBitmap else null,
                photoOverlays = preparedPhotos,
                textOverlays = preparedTexts,
            )

            extractor = MediaExtractor().apply {
                setDataSource(sourceFile.absolutePath)
                selectTrack(sourceSpecs.videoTrackIndex)
            }
            decoder = createAndConfigureFastDecoder(sourceSpecs, textureSurface.surface)
            muxer = MediaMuxer(outputVideoFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val totalParts = timeline.size
            for (partIndex in timeline.indices) {
                if (isCancelled.get()) throw InterruptedException("Render cancelled")
                while (isPaused.get() && !isCancelled.get()) Thread.sleep(150L)
                if (isCancelled.get()) throw InterruptedException("Render cancelled")

                onPartProgress(partIndex, totalParts)

                val slot = timeline[partIndex]
                val clipStartUs = (slot.videoStartMs * 1000L).coerceAtLeast(0L)
                val clipEndUs = (slot.videoEndMs * 1000L).coerceAtLeast(clipStartUs + 300_000L)
                val speedFactor = slot.speedFactor.coerceIn(0.35f, 3.0f)
                val targetDurationMs = if (!slot.isOriginalGap && slot.segment.voiceAudioPath.isNotBlank()) {
                    slot.audioDurationMs
                } else {
                    0L
                }
                val spokenDurationMs = if (!slot.isOriginalGap && slot.segment.voiceAudioPath.isNotBlank()) {
                    slot.spokenDurationMs
                } else {
                    0L
                }
                val expectedVideoUs = (((clipEndUs - clipStartUs).toDouble()) / speedFactor.toDouble())
                    .toLong().coerceAtLeast(300_000L)
                val targetDurationUs = maxOf(expectedVideoUs, targetDurationMs * 1000L)
                val partGlobalStartSec = globalPtsCursorUs / 1_000_000f
                val flipPart = look.isFlippedForPart(partIndex)

                // Swap only this part's subtitle textures, then recycle CPU bitmaps immediately
                val chunkBitmaps = mutableListOf<Triple<Bitmap, Long, Long>>()
                try {
                    if (burnIn.enabled && slot.subtitleText.isNotBlank()) {
                        val subtitleSpanUs = if (spokenDurationMs > 0L) {
                            (spokenDurationMs * 1000L).coerceIn(150_000L, targetDurationUs)
                        } else {
                            targetDurationUs
                        }
                        val (topLine, bottomLine) = DualSubtitleHelper.split(slot.subtitleText)
                        val timedChunks = SubtitleChunker.buildTimedChunks(
                            text = bottomLine.ifBlank { slot.subtitleText },
                            totalDurationUs = subtitleSpanUs,
                            shortChunks = burnIn.shortChunks,
                        )
                        val englishChunks = if (topLine != null && burnIn.shortChunks) {
                            SubtitleChunker.splitEnglishToMatchCount(topLine, timedChunks.size)
                        } else {
                            emptyList()
                        }
                        timedChunks.forEachIndexed { chunkIdx, chunk ->
                            val pairedTop = when {
                                topLine == null -> null
                                burnIn.shortChunks && englishChunks.isNotEmpty() -> englishChunks[chunkIdx.coerceAtMost(englishChunks.lastIndex)]
                                else -> topLine
                            }
                            val chunkText = if (!pairedTop.isNullOrBlank()) "$pairedTop${DualSubtitleHelper.SEP}${chunk.text}" else chunk.text
                            val bmp = renderSubtitleBitmap(
                                text = chunkText,
                                typeface = subtitleTypeface,
                                burnIn = burnIn,
                            )
                            chunkBitmaps.add(Triple(bmp, chunk.startUs, chunk.endUs))
                        }
                    }
                    glScene.replaceSubtitleChunks(chunkBitmaps)
                } finally {
                    chunkBitmaps.forEach { it.first.recycle() }
                }

                // Smart seek: keep decoding forward sequentially when next clip is close ahead!
                val canContinueSequentially = partIndex > 0 &&
                    !extractorAtEof &&
                    lastDecodedSourceUs >= 0L &&
                    clipStartUs >= lastDecodedSourceUs &&
                    (clipStartUs - lastDecodedSourceUs) <= SEQUENTIAL_SKIP_WINDOW_US

                if (!canContinueSequentially) {
                    extractor.seekTo(clipStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    if (partIndex > 0) {
                        decoder.flush()
                    }
                    extractorAtEof = false
                }

                var partInputStopped = false
                var partFirstSrcPtsUs = -1L
                var partFirstPtsUs = -1L
                var partLastPtsUs = -1L
                var partFrameCount = 0
                var partDrainIdlePolls = 0
                var partLoopIter = 0
                val minFrameStepUs = (frameStepUs * 0.80f).toLong()

                while (!isCancelled.get()) {
                    partLoopIter++
                    while (isPaused.get() && !isCancelled.get()) Thread.sleep(150L)
                    if (isCancelled.get()) throw InterruptedException("Render cancelled")

                    if (!partInputStopped) {
                        var burst = 0
                        while (burst < 4 && !partInputStopped) {
                            val sampleTimeUs = extractor.sampleTime
                            if (sampleTimeUs < 0L) {
                                extractorAtEof = true
                                partInputStopped = true
                                break
                            } else if (sampleTimeUs > clipEndUs) {
                                partInputStopped = true
                                break
                            }
                            val inIdx = decoder.dequeueInputBuffer(if (burst == 0) TIMEOUT_US else 0L)
                            if (inIdx < 0) break
                            val inBuf = decoder.getInputBuffer(inIdx)
                            val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                            if (sampleSize < 0) {
                                extractorAtEof = true
                                partInputStopped = true
                                break
                            }
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTimeUs, 0)
                            extractor.advance()
                            burst++
                        }
                    }

                    val outIdx = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                    var finishedPart = false
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (partInputStopped && ++partDrainIdlePolls >= MAX_PART_DRAIN_POLLS) {
                                finishedPart = true
                            }
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                        outIdx >= 0 -> {
                            partDrainIdlePolls = 0
                            val ptsSrcUs = decInfo.presentationTimeUs
                            if (decInfo.size > 0) {
                                lastDecodedSourceUs = ptsSrcUs
                            }
                            val pastEnd = ptsSrcUs > clipEndUs && decInfo.size > 0
                            val inRange = decInfo.size > 0 && ptsSrcUs in clipStartUs..clipEndUs
                            var shouldRenderFrame = false
                            var candidatePtsUs = 0L
                            if (inRange) {
                                if (partFirstSrcPtsUs < 0L) {
                                    partFirstSrcPtsUs = ptsSrcUs
                                    shouldRenderFrame = true
                                } else {
                                    val localRaw = ((ptsSrcUs - partFirstSrcPtsUs).coerceAtLeast(0L).toDouble() /
                                        speedFactor.toDouble()).toLong()
                                    candidatePtsUs = globalPtsCursorUs + localRaw
                                    shouldRenderFrame = (candidatePtsUs - lastOutputPtsUs) >= minFrameStepUs
                                }
                            }
                            decoder.releaseOutputBuffer(outIdx, shouldRenderFrame)

                            if (shouldRenderFrame && textureSurface.awaitNewImage(timeoutMs = 2_000L)) {
                                val stMatrix = textureSurface.getTransformMatrix()
                                // Anchor each part's frame 0 directly to globalPtsCursorUs so there is
                                // zero micro-gap between video, narration voice, and subtitle chunks.
                                val monotonicPtsUs = if (partFrameCount == 0 && lastOutputPtsUs < 0L) {
                                    0L
                                } else if (partFrameCount == 0) {
                                    globalPtsCursorUs
                                } else if (candidatePtsUs <= lastOutputPtsUs) {
                                    lastOutputPtsUs + frameStepUs
                                } else {
                                    candidatePtsUs
                                }
                                if (partFirstPtsUs < 0L) partFirstPtsUs = monotonicPtsUs
                                partLastPtsUs = monotonicPtsUs
                                lastOutputPtsUs = monotonicPtsUs
                                System.arraycopy(stMatrix, 0, lastStMatrixBuf, 0, minOf(stMatrix.size, 16))
                                lastStMatrix = lastStMatrixBuf

                                val localTimeUs = (monotonicPtsUs - partFirstPtsUs).coerceAtLeast(0L)
                                val globalTimeSec = monotonicPtsUs / 1_000_000f
                                val (motionScale, mPanX, mPanY) = computeMotionEffect(look.motionEffect, globalTimeSec)
                                val animatedScales = GlViewportScales(
                                    fgScaleX = scales.fgScaleX / motionScale,
                                    fgScaleY = scales.fgScaleY / motionScale,
                                    bgScaleX = scales.bgScaleX,
                                    bgScaleY = scales.bgScaleY,
                                )
                                glScene.drawFrame(
                                    stMatrix = stMatrix,
                                    outputWidth = outputDims.width,
                                    outputHeight = outputDims.height,
                                    scales = animatedScales,
                                    panOffsetX = -(look.safePanX / 100f) * 0.45f + mPanX,
                                    panOffsetY = (look.safePanY / 100f) * 0.45f + mPanY,
                                    drawBlurredBackground = drawBlurredBg,
                                    blurStrength = look.safeBlur,
                                    mirrorHorizontal = flipPart,
                                    look = look,
                                    burnIn = burnIn,
                                    overlay = overlay,
                                    localTimeUs = localTimeUs,
                                    globalTimeSec = globalTimeSec,
                                    logoDims = logoDims,
                                    watermarkDims = watermarkDims,
                                )
                                eglSurface.setPresentationTime(monotonicPtsUs * 1000L)
                                eglSurface.swapBuffers()
                                partFrameCount++
                                totalFrameCount++
                                if ((partFrameCount and 1) == 0) drainEncoder(false)
                            }

                            if (pastEnd || (extractorAtEof && partInputStopped && partFrameCount > 0)) {
                                finishedPart = true
                            }
                        }
                    }

                    if ((partLoopIter and 3) == 0 || finishedPart) {
                        drainEncoder(false)
                    }
                    if (finishedPart) break
                }

                if (partFrameCount == 0) {
                    val holdMatrix = lastStMatrix
                        ?: error("Single-session renderer produced 0 frames for clip ${slot.videoStartMs}ms-${slot.videoEndMs}ms")
                    val ptsUs = if (lastOutputPtsUs < 0L) 0L else globalPtsCursorUs
                    partFirstPtsUs = ptsUs
                    partLastPtsUs = ptsUs
                    lastOutputPtsUs = ptsUs
                    glScene.drawFrame(
                        stMatrix = holdMatrix,
                        outputWidth = outputDims.width,
                        outputHeight = outputDims.height,
                        scales = scales,
                        panOffsetX = -(look.safePanX / 100f) * 0.45f,
                        panOffsetY = (look.safePanY / 100f) * 0.45f,
                        drawBlurredBackground = drawBlurredBg,
                        blurStrength = look.safeBlur,
                        mirrorHorizontal = flipPart,
                        look = look,
                        burnIn = burnIn,
                        overlay = overlay,
                        localTimeUs = 0L,
                        globalTimeSec = ptsUs / 1_000_000f,
                        logoDims = logoDims,
                        watermarkDims = watermarkDims,
                    )
                    eglSurface.setPresentationTime(ptsUs * 1000L)
                    eglSurface.swapBuffers()
                    partFrameCount++
                    totalFrameCount++
                    drainEncoder(false)
                }

                // Hold the final decoded frame when narration audio extends past the video clip
                val holdMatrix = lastStMatrix
                if (targetDurationMs > 0L && holdMatrix != null && partLastPtsUs >= 0L) {
                    val desiredPartEndPtsUs = partFirstPtsUs + targetDurationUs
                    var holdPtsUs = partLastPtsUs + frameStepUs
                    var heldCount = 0
                    val maxHoldFrames = ((desiredPartEndPtsUs - partLastPtsUs) / frameStepUs)
                        .toInt().coerceIn(0, targetFps * 25)
                    while (holdPtsUs <= desiredPartEndPtsUs && heldCount < maxHoldFrames && !isCancelled.get()) {
                        val globalTimeSec = holdPtsUs / 1_000_000f
                        val (motionScale, mPanX, mPanY) = computeMotionEffect(look.motionEffect, globalTimeSec)
                        val animatedScales = GlViewportScales(
                            fgScaleX = scales.fgScaleX / motionScale,
                            fgScaleY = scales.fgScaleY / motionScale,
                            bgScaleX = scales.bgScaleX,
                            bgScaleY = scales.bgScaleY,
                        )
                        glScene.drawFrame(
                            stMatrix = holdMatrix,
                            outputWidth = outputDims.width,
                            outputHeight = outputDims.height,
                            scales = animatedScales,
                            panOffsetX = -(look.safePanX / 100f) * 0.45f + mPanX,
                            panOffsetY = (look.safePanY / 100f) * 0.45f + mPanY,
                            drawBlurredBackground = drawBlurredBg,
                            blurStrength = look.safeBlur,
                            mirrorHorizontal = flipPart,
                            look = look,
                            burnIn = burnIn,
                            overlay = overlay,
                            localTimeUs = (holdPtsUs - globalPtsCursorUs).coerceAtLeast(0L),
                            globalTimeSec = partGlobalStartSec + ((holdPtsUs - globalPtsCursorUs) / 1_000_000f),
                            logoDims = logoDims,
                            watermarkDims = watermarkDims,
                        )
                        eglSurface.setPresentationTime(holdPtsUs * 1000L)
                        eglSurface.swapBuffers()
                        partLastPtsUs = holdPtsUs
                        lastOutputPtsUs = holdPtsUs
                        holdPtsUs += frameStepUs
                        partFrameCount++
                        totalFrameCount++
                        heldCount++
                        if (heldCount % 4 == 0) drainEncoder(false)
                    }
                }

                partStartsUs.add(partFirstPtsUs.coerceAtLeast(0L))
                val partEndExclusiveUs = (partLastPtsUs + frameStepUs).coerceAtLeast(partFirstPtsUs + frameStepUs)
                partEndsUs.add(partEndExclusiveUs)
                globalPtsCursorUs = partEndExclusiveUs
            }

            onPartProgress(totalParts, totalParts)
            drainEncoder(true)

            if (!muxerStarted || totalFrameCount == 0) {
                error("Single-session renderer produced 0 frames")
            }

            return SingleSessionRenderResult(
                outputFile = outputVideoFile,
                width = outputDims.width,
                height = outputDims.height,
                totalDurationUs = globalPtsCursorUs.coerceAtLeast(100_000L),
                partStartTimesUs = partStartsUs,
                partEndTimesUs = partEndsUs,
                totalFrameCount = totalFrameCount,
            )
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor?.release() }
            runCatching { textureSurface?.release() }
            runCatching { glScene?.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { eglSurface?.release() }
            runCatching {
                if (muxerStarted) muxer?.stop()
                muxer?.release()
            }
        }
    }
}

private class EglCodecSurface(private val surface: Surface) {
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    init {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        require(eglDisplay !== EGL14.EGL_NO_DISPLAY) { "Unable to get EGL14 display" }
        val version = IntArray(2)
        require(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            "Unable to initialize EGL14"
        }

        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        require(EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, configs.size, numConfigs, 0)) {
            "Unable to find RGB8888+recordable EGL config"
        }

        val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        check(eglContext !== EGL14.EGL_NO_CONTEXT) { "Failed to create EGL context" }

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], surface, surfaceAttribs, 0)
        check(eglSurface !== EGL14.EGL_NO_SURFACE) { "Failed to create EGL window surface" }
    }

    fun makeCurrent() {
        check(EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            "eglMakeCurrent failed"
        }
    }

    fun setPresentationTime(nsecs: Long) {
        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, nsecs)
    }

    fun swapBuffers(): Boolean = EGL14.eglSwapBuffers(eglDisplay, eglSurface)

    fun release() {
        if (eglDisplay !== EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglReleaseThread()
            EGL14.eglTerminate(eglDisplay)
        }
        surface.release()
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglContext = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
    }
}

private class GlOutputTextureSurface(textureId: Int) : SurfaceTexture.OnFrameAvailableListener {
    private val frameSync = Object()
    private var frameAvailable = false
    private val handlerThread = HandlerThread("GlPartSurfaceThread").apply { start() }
    private val handler = Handler(handlerThread.looper)
    val surfaceTexture = SurfaceTexture(textureId)
    val surface = Surface(surfaceTexture)
    private val stMatrix = FloatArray(16)

    init {
        surfaceTexture.setOnFrameAvailableListener(this, handler)
    }

    override fun onFrameAvailable(st: SurfaceTexture?) {
        synchronized(frameSync) {
            frameAvailable = true
            frameSync.notifyAll()
        }
    }

    fun awaitNewImage(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(frameSync) {
            while (!frameAvailable) {
                val waitMs = deadline - System.currentTimeMillis()
                if (waitMs <= 0L) return false
                frameSync.wait(waitMs)
            }
            frameAvailable = false
        }
        surfaceTexture.updateTexImage()
        return true
    }

    fun getTransformMatrix(): FloatArray {
        Matrix.setIdentityM(stMatrix, 0)
        surfaceTexture.getTransformMatrix(stMatrix)
        return stMatrix
    }

    fun release() {
        runCatching { surface.release() }
        runCatching { surfaceTexture.release() }
        runCatching { handlerThread.quitSafely() }
    }
}

private data class UploadedOverlay(
    val texId: Int,
    val centerX: Float,
    val centerY: Float,
    val sizeFraction: Float,
    val opacity: Float,
    val bitmapW: Int,
    val bitmapH: Int,
    val isWatermarkLogo: Boolean = false,
)

private data class UploadedSubtitleChunk(
    val texId: Int,
    val width: Int,
    val height: Int,
    val startUs: Long,
    val endUs: Long,
)

private class GlPartScene {
    private var videoProgram = 0
    private var blurProgram = 0
    private var overlayProgram = 0
    private var oesTextureId = 0
    private var blurFboA = 0
    private var blurFboB = 0
    private var blurTexA = 0
    private var blurTexB = 0
    private var blurFboW = 0
    private var blurFboH = 0
    private val uploadedSubtitleChunks = mutableListOf<UploadedSubtitleChunk>()
    private var logoTexId = 0
    private var watermarkTexId = 0
    private val uploadedPhotos = mutableListOf<UploadedOverlay>()
    private val uploadedTexts = mutableListOf<UploadedOverlay>()

    private var vPosLoc = 0
    private var vTexLoc = 0
    private var vStMatrixLoc = 0
    private var vScaleLoc = 0
    private var vPanLoc = 0
    private var vMirrorLoc = 0
    private var vBlurLoc = 0
    private var vDimLoc = 0
    private var vClipBoundsLoc = 0
    private var vGrainLoc = 0
    private var vTimeLoc = 0
    private var vHueSinLoc = 0
    private var vHueCosLoc = 0
    private var vSatLoc = 0
    private var vContrastLoc = 0
    private var vBrightLoc = 0
    private var vTintLoc = 0
    private var vBlurBoxEnabledLoc = 0
    private var vBlurBoxRectLoc = 0
    private var vBlurBox1EnabledLoc = 0
    private var vBlurBox1RectLoc = 0
    private var vBlurBox2EnabledLoc = 0
    private var vBlurBox2RectLoc = 0
    private var vBlurBoxStrengthLoc = 0
    private var vOutputAspectLoc = 0
    private var vUseBlurTexLoc = 0
    private var vBlurTexSamplerLoc = 0
    private var vBgUseBlurTexLoc = 0

    private var bPosLoc = 0
    private var bTexLoc = 0
    private var bStepLoc = 0

    private var oPosLoc = 0
    private var oTexLoc = 0
    private var oAlphaLoc = 0

    private val quadVertices: FloatBuffer = floatBufferOf(
        -1f, -1f,
        1f, -1f,
        -1f, 1f,
        1f, 1f,
    )
    private val videoTexCoords: FloatBuffer = floatBufferOf(
        0f, 0f,
        1f, 0f,
        0f, 1f,
        1f, 1f,
    )
    private val overlayTexCoords: FloatBuffer = floatBufferOf(
        0f, 1f,
        1f, 1f,
        0f, 0f,
        1f, 0f,
    )

    private val overlayVertexData = FloatArray(8)
    private val overlayVertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    fun init() {
        videoProgram = createProgram(VERTEX_SHADER, VIDEO_FRAGMENT_SHADER)
        vPosLoc = GLES20.glGetAttribLocation(videoProgram, "aPosition")
        vTexLoc = GLES20.glGetAttribLocation(videoProgram, "aTexCoord")
        vStMatrixLoc = GLES20.glGetUniformLocation(videoProgram, "uSTMatrix")
        vScaleLoc = GLES20.glGetUniformLocation(videoProgram, "uScale")
        vPanLoc = GLES20.glGetUniformLocation(videoProgram, "uPan")
        vMirrorLoc = GLES20.glGetUniformLocation(videoProgram, "uMirror")
        vBlurLoc = GLES20.glGetUniformLocation(videoProgram, "uBlurStrength")
        vDimLoc = GLES20.glGetUniformLocation(videoProgram, "uDim")
        vClipBoundsLoc = GLES20.glGetUniformLocation(videoProgram, "uClipBounds")
        vGrainLoc = GLES20.glGetUniformLocation(videoProgram, "uGrain")
        vTimeLoc = GLES20.glGetUniformLocation(videoProgram, "uTime")
        vHueSinLoc = GLES20.glGetUniformLocation(videoProgram, "uHueSin")
        vHueCosLoc = GLES20.glGetUniformLocation(videoProgram, "uHueCos")
        vSatLoc = GLES20.glGetUniformLocation(videoProgram, "uSaturation")
        vContrastLoc = GLES20.glGetUniformLocation(videoProgram, "uContrast")
        vBrightLoc = GLES20.glGetUniformLocation(videoProgram, "uBrightness")
        vTintLoc = GLES20.glGetUniformLocation(videoProgram, "uTint")
        vBlurBoxEnabledLoc = GLES20.glGetUniformLocation(videoProgram, "uBlurBoxEnabled")
        vBlurBoxRectLoc = GLES20.glGetUniformLocation(videoProgram, "uBlurBoxRect")
        vBlurBox1EnabledLoc = GLES20.glGetUniformLocation(videoProgram, "uBlurBox1Enabled")
        vBlurBox1RectLoc = GLES20.glGetUniformLocation(videoProgram, "uBlurBox1Rect")
        vBlurBox2EnabledLoc = GLES20.glGetUniformLocation(videoProgram, "uBlurBox2Enabled")
        vBlurBox2RectLoc = GLES20.glGetUniformLocation(videoProgram, "uBlurBox2Rect")
        vBlurBoxStrengthLoc = GLES20.glGetUniformLocation(videoProgram, "uBlurBoxStrength")
        vOutputAspectLoc = GLES20.glGetUniformLocation(videoProgram, "uOutputAspect")
        vUseBlurTexLoc = GLES20.glGetUniformLocation(videoProgram, "uUseBlurTex")
        vBlurTexSamplerLoc = GLES20.glGetUniformLocation(videoProgram, "uBlurTex")
        vBgUseBlurTexLoc = GLES20.glGetUniformLocation(videoProgram, "uBgUseBlurTex")

        blurProgram = createProgram(VERTEX_SHADER, GAUSSIAN_BLUR_FRAGMENT_SHADER)
        bPosLoc = GLES20.glGetAttribLocation(blurProgram, "aPosition")
        bTexLoc = GLES20.glGetAttribLocation(blurProgram, "aTexCoord")
        bStepLoc = GLES20.glGetUniformLocation(blurProgram, "uTexelStep")

        overlayProgram = createProgram(OVERLAY_VERTEX_SHADER, OVERLAY_FRAGMENT_SHADER)
        oPosLoc = GLES20.glGetAttribLocation(overlayProgram, "aPosition")
        oTexLoc = GLES20.glGetAttribLocation(overlayProgram, "aTexCoord")
        oAlphaLoc = GLES20.glGetUniformLocation(overlayProgram, "uAlpha")
    }

    private fun ensureBlurFbos(outputWidth: Int, outputHeight: Int) {
        val targetW = (outputWidth / 12).coerceIn(56, 128)
        val targetH = (outputHeight / 12).coerceIn(56, 128)
        if (blurFboA != 0 && blurFboB != 0 && blurFboW == targetW && blurFboH == targetH) return
        deleteBlurFbos()
        val a = createFboAndTexture(targetW, targetH)
        val b = createFboAndTexture(targetW, targetH)
        blurFboA = a.first
        blurTexA = a.second
        blurFboB = b.first
        blurTexB = b.second
        blurFboW = targetW
        blurFboH = targetH
    }

    private fun createFboAndTexture(width: Int, height: Int): Pair<Int, Int> {
        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val fboIds = IntArray(1)
        GLES20.glGenFramebuffers(1, fboIds, 0)
        val fboId = fboIds[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D, texId, 0,
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return fboId to texId
    }

    private fun deleteBlurFbos() {
        val fbos = buildList {
            if (blurFboA != 0) add(blurFboA)
            if (blurFboB != 0) add(blurFboB)
        }.toIntArray()
        if (fbos.isNotEmpty()) GLES20.glDeleteFramebuffers(fbos.size, fbos, 0)
        val texs = buildList {
            if (blurTexA != 0) add(blurTexA)
            if (blurTexB != 0) add(blurTexB)
        }.toIntArray()
        if (texs.isNotEmpty()) GLES20.glDeleteTextures(texs.size, texs, 0)
        blurFboA = 0; blurFboB = 0; blurTexA = 0; blurTexB = 0; blurFboW = 0; blurFboH = 0
    }

    private fun runGaussianPasses(iterations: Int, spread: Float) {
        GLES20.glUseProgram(blurProgram)
        quadVertices.position(0)
        GLES20.glEnableVertexAttribArray(bPosLoc)
        GLES20.glVertexAttribPointer(bPosLoc, 2, GLES20.GL_FLOAT, false, 0, quadVertices)
        videoTexCoords.position(0)
        GLES20.glEnableVertexAttribArray(bTexLoc)
        GLES20.glVertexAttribPointer(bTexLoc, 2, GLES20.GL_FLOAT, false, 0, videoTexCoords)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

        val stepX = spread / blurFboW.coerceAtLeast(1).toFloat()
        val stepY = spread / blurFboH.coerceAtLeast(1).toFloat()
        for (i in 0 until iterations) {
            // Horizontal pass: A -> B
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blurFboB)
            GLES20.glViewport(0, 0, blurFboW, blurFboH)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurTexA)
            GLES20.glUniform2f(bStepLoc, stepX, 0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            // Vertical pass: B -> A
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blurFboA)
            GLES20.glViewport(0, 0, blurFboW, blurFboH)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurTexB)
            GLES20.glUniform2f(bStepLoc, 0f, stepY)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    fun createOesTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        oesTextureId = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return oesTextureId
    }

    fun uploadOverlays(
        subtitleChunks: List<Triple<Bitmap, Long, Long>>,
        logoBitmap: Bitmap?,
        watermarkBitmap: Bitmap?,
        photoOverlays: List<PreparedPhotoOverlay>,
        textOverlays: List<PreparedTextOverlay>,
    ) {
        subtitleChunks.forEach { (bmp, startUs, endUs) ->
            uploadedSubtitleChunks.add(
                UploadedSubtitleChunk(
                    texId = uploadBitmapTexture(bmp),
                    width = bmp.width,
                    height = bmp.height,
                    startUs = startUs,
                    endUs = endUs,
                )
            )
        }
        if (logoBitmap != null) logoTexId = uploadBitmapTexture(logoBitmap)
        if (watermarkBitmap != null) watermarkTexId = uploadBitmapTexture(watermarkBitmap)
        photoOverlays.forEach { p ->
            uploadedPhotos.add(
                UploadedOverlay(
                    texId = uploadBitmapTexture(p.bitmap),
                    centerX = p.item.centerX,
                    centerY = p.item.centerY,
                    sizeFraction = p.item.sizeFraction,
                    opacity = p.item.opacity,
                    bitmapW = p.bitmap.width,
                    bitmapH = p.bitmap.height,
                    isWatermarkLogo = p.item.isWatermarkLogo,
                )
            )
        }
        textOverlays.forEach { t ->
            uploadedTexts.add(
                UploadedOverlay(
                    texId = uploadBitmapTexture(t.bitmap),
                    centerX = t.item.centerX,
                    centerY = t.item.centerY,
                    sizeFraction = t.item.sizeFraction,
                    opacity = t.item.opacity,
                    bitmapW = t.bitmap.width,
                    bitmapH = t.bitmap.height,
                )
            )
        }
    }

    fun replaceSubtitleChunks(subtitleChunks: List<Triple<Bitmap, Long, Long>>) {
        if (uploadedSubtitleChunks.isNotEmpty()) {
            val oldIds = uploadedSubtitleChunks.mapNotNull { it.texId.takeIf { id -> id != 0 } }.toIntArray()
            if (oldIds.isNotEmpty()) GLES20.glDeleteTextures(oldIds.size, oldIds, 0)
            uploadedSubtitleChunks.clear()
        }
        subtitleChunks.forEach { (bmp, startUs, endUs) ->
            uploadedSubtitleChunks.add(
                UploadedSubtitleChunk(
                    texId = uploadBitmapTexture(bmp),
                    width = bmp.width,
                    height = bmp.height,
                    startUs = startUs,
                    endUs = endUs,
                )
            )
        }
    }

    private fun uploadBitmapTexture(bitmap: Bitmap): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return texId
    }

    fun drawFrame(
        stMatrix: FloatArray,
        outputWidth: Int,
        outputHeight: Int,
        scales: GlViewportScales,
        panOffsetX: Float,
        panOffsetY: Float,
        drawBlurredBackground: Boolean,
        blurStrength: Float,
        mirrorHorizontal: Boolean,
        look: LookSpec,
        burnIn: BurnIn,
        overlay: OverlaySpec,
        localTimeUs: Long,
        globalTimeSec: Float,
        logoDims: Pair<Int, Int>?,
        watermarkDims: Pair<Int, Int>?,
    ) {
        GLES20.glViewport(0, 0, outputWidth, outputHeight)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glDisable(GLES20.GL_BLEND)

        val filter = look.filterPreset
        val hueRad = look.safeHue * (PI.toFloat() / 180f)
        val activeBoxes = overlay.activeBlurBoxes
        val bbEnabled = activeBoxes.isNotEmpty()
        val bbStrength = activeBoxes.maxOfOrNull { it.normalizedShaderStrength } ?: 0f
        fun boxToGlRect(box: BlurBoxSpec): FloatArray {
            val l = box.safeLeft
            val b = (1f - (box.safeTop + box.safeHeight)).coerceIn(0f, 1f)
            val r = (box.safeLeft + box.safeWidth).coerceIn(0f, 1f)
            val t = (1f - box.safeTop).coerceIn(0f, 1f)
            return floatArrayOf(l, b, r, t)
        }
        val box0 = activeBoxes.getOrNull(0)
        val box1 = activeBoxes.getOrNull(1)
        val box2 = activeBoxes.getOrNull(2)
        val rect0 = box0?.let(::boxToGlRect) ?: floatArrayOf(0f, 0f, 0f, 0f)
        val rect1 = box1?.let(::boxToGlRect) ?: floatArrayOf(0f, 0f, 0f, 0f)
        val rect2 = box2?.let(::boxToGlRect) ?: floatArrayOf(0f, 0f, 0f, 0f)
        val outputAspect = (outputWidth.toFloat() / outputHeight.coerceAtLeast(1)).coerceIn(0.4f, 2.5f)
        val needBgFbo = drawBlurredBackground && blurStrength > 0.02f

        if (bbEnabled || needBgFbo) {
            ensureBlurFbos(outputWidth, outputHeight)
        }

        fun bindCommonVideoAttribs() {
            GLES20.glUseProgram(videoProgram)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
            GLES20.glUniformMatrix4fv(vStMatrixLoc, 1, false, stMatrix, 0)
            GLES20.glUniform1f(vMirrorLoc, if (mirrorHorizontal) 1f else 0f)
            GLES20.glUniform1f(vOutputAspectLoc, outputAspect)
            GLES20.glUniform1i(vBlurTexSamplerLoc, 1)

            quadVertices.position(0)
            GLES20.glEnableVertexAttribArray(vPosLoc)
            GLES20.glVertexAttribPointer(vPosLoc, 2, GLES20.GL_FLOAT, false, 0, quadVertices)

            videoTexCoords.position(0)
            GLES20.glEnableVertexAttribArray(vTexLoc)
            GLES20.glVertexAttribPointer(vTexLoc, 2, GLES20.GL_FLOAT, false, 0, videoTexCoords)
        }

        fun setNeutralColorForDownsample() {
            GLES20.glUniform1f(vGrainLoc, 0f)
            GLES20.glUniform1f(vTimeLoc, globalTimeSec)
            GLES20.glUniform1f(vHueSinLoc, 0f)
            GLES20.glUniform1f(vHueCosLoc, 1f)
            GLES20.glUniform1f(vSatLoc, 1f)
            GLES20.glUniform1f(vContrastLoc, 1f)
            GLES20.glUniform1f(vBrightLoc, 0f)
            GLES20.glUniform3f(vTintLoc, 1f, 1f, 1f)
            GLES20.glUniform1f(vBlurLoc, 0f)
            GLES20.glUniform1f(vDimLoc, 1f)
            GLES20.glUniform1f(vBlurBoxEnabledLoc, 0f)
            GLES20.glUniform1f(vBlurBox1EnabledLoc, 0f)
            GLES20.glUniform1f(vBlurBox2EnabledLoc, 0f)
            GLES20.glUniform1f(vUseBlurTexLoc, 0f)
            GLES20.glUniform1f(vBgUseBlurTexLoc, 0f)
        }

        fun setLookColorUniforms() {
            GLES20.glUniform1f(vGrainLoc, look.safeGrain / 100f)
            GLES20.glUniform1f(vTimeLoc, globalTimeSec)
            GLES20.glUniform1f(vHueSinLoc, sin(hueRad))
            GLES20.glUniform1f(vHueCosLoc, cos(hueRad))
            GLES20.glUniform1f(vSatLoc, filter.saturation)
            GLES20.glUniform1f(vContrastLoc, filter.contrast)
            GLES20.glUniform1f(vBrightLoc, filter.brightness)
            GLES20.glUniform3f(vTintLoc, filter.tintR, filter.tintG, filter.tintB)
            GLES20.glUniform4f(vBlurBoxRectLoc, rect0[0], rect0[1], rect0[2], rect0[3])
            GLES20.glUniform4f(vBlurBox1RectLoc, rect1[0], rect1[1], rect1[2], rect1[3])
            GLES20.glUniform4f(vBlurBox2RectLoc, rect2[0], rect2[1], rect2[2], rect2[3])
            GLES20.glUniform1f(vBlurBoxStrengthLoc, bbStrength)
        }

        // Pass 1: Silky multi-pass Gaussian blurred cover background (FillMode == BLUR)
        if (drawBlurredBackground) {
            if (needBgFbo && blurFboA != 0) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blurFboA)
                GLES20.glViewport(0, 0, blurFboW, blurFboH)
                bindCommonVideoAttribs()
                setNeutralColorForDownsample()
                GLES20.glUniform2f(vScaleLoc, scales.bgScaleX, scales.bgScaleY)
                GLES20.glUniform2f(vPanLoc, 0f, 0f)
                GLES20.glUniform1f(vClipBoundsLoc, 0f)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                val bgSpread = 1.25f + blurStrength.coerceIn(0f, 1f) * 1.45f
                runGaussianPasses(1, bgSpread)

                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                GLES20.glViewport(0, 0, outputWidth, outputHeight)
                bindCommonVideoAttribs()
                setLookColorUniforms()
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurTexA)
                GLES20.glUniform2f(vScaleLoc, scales.bgScaleX, scales.bgScaleY)
                GLES20.glUniform2f(vPanLoc, 0f, 0f)
                GLES20.glUniform1f(vBlurLoc, 0f)
                GLES20.glUniform1f(vDimLoc, 0.65f)
                GLES20.glUniform1f(vClipBoundsLoc, 0f)
                GLES20.glUniform1f(vBlurBoxEnabledLoc, 0f)
                GLES20.glUniform1f(vBlurBox1EnabledLoc, 0f)
                GLES20.glUniform1f(vBlurBox2EnabledLoc, 0f)
                GLES20.glUniform1f(vUseBlurTexLoc, 0f)
                GLES20.glUniform1f(vBgUseBlurTexLoc, 1f)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            } else {
                bindCommonVideoAttribs()
                setLookColorUniforms()
                GLES20.glUniform2f(vScaleLoc, scales.bgScaleX, scales.bgScaleY)
                GLES20.glUniform2f(vPanLoc, 0f, 0f)
                GLES20.glUniform1f(vBlurLoc, blurStrength.coerceIn(0f, 1f))
                GLES20.glUniform1f(vDimLoc, 0.35f)
                GLES20.glUniform1f(vClipBoundsLoc, 0f)
                GLES20.glUniform1f(vBlurBoxEnabledLoc, 0f)
                GLES20.glUniform1f(vBlurBox1EnabledLoc, 0f)
                GLES20.glUniform1f(vBlurBox2EnabledLoc, 0f)
                GLES20.glUniform1f(vUseBlurTexLoc, 0f)
                GLES20.glUniform1f(vBgUseBlurTexLoc, 0f)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            }
        }

        // Pre-pass for Blur Box: downsample foreground frame & apply fast single-pass separable Gaussian blur
        if (bbEnabled && blurFboA != 0) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, blurFboA)
            GLES20.glViewport(0, 0, blurFboW, blurFboH)
            bindCommonVideoAttribs()
            setNeutralColorForDownsample()
            GLES20.glUniform2f(vScaleLoc, scales.fgScaleX, scales.fgScaleY)
            GLES20.glUniform2f(vPanLoc, panOffsetX, panOffsetY)
            GLES20.glUniform1f(vClipBoundsLoc, 0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            val boxSpread = 1.35f + bbStrength * 1.45f
            runGaussianPasses(1, boxSpread)
        }

        // Pass 2: Foreground frame (contain/crop + size + zoom + pan + mirror + look + feathered frosted blur box)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, outputWidth, outputHeight)
        bindCommonVideoAttribs()
        setLookColorUniforms()
        if (bbEnabled && blurTexA != 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurTexA)
        }
        GLES20.glUniform2f(vScaleLoc, scales.fgScaleX, scales.fgScaleY)
        GLES20.glUniform2f(vPanLoc, panOffsetX, panOffsetY)
        GLES20.glUniform1f(vBlurLoc, 0f)
        GLES20.glUniform1f(vDimLoc, 1.0f)
        GLES20.glUniform1f(vClipBoundsLoc, if (drawBlurredBackground || look.safeVideoSize < 0.99f) 1f else 0f)
        GLES20.glUniform1f(vBlurBoxEnabledLoc, if (box0 != null) 1f else 0f)
        GLES20.glUniform1f(vBlurBox1EnabledLoc, if (box1 != null) 1f else 0f)
        GLES20.glUniform1f(vBlurBox2EnabledLoc, if (box2 != null) 1f else 0f)
        GLES20.glUniform1f(vUseBlurTexLoc, if (bbEnabled && blurTexA != 0) 1f else 0f)
        GLES20.glUniform1f(vBgUseBlurTexLoc, 0f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

        // Pass 3: 2D RGBA Overlays (photo layers, legacy logo, text layers, bouncing watermark, subtitles)
        val hasAnyOverlay = logoTexId != 0 || watermarkTexId != 0 || uploadedSubtitleChunks.isNotEmpty() ||
            uploadedPhotos.isNotEmpty() || uploadedTexts.isNotEmpty()
        if (hasAnyOverlay) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glUseProgram(overlayProgram)

            overlayTexCoords.position(0)
            GLES20.glEnableVertexAttribArray(oTexLoc)
            GLES20.glVertexAttribPointer(oTexLoc, 2, GLES20.GL_FLOAT, false, 0, overlayTexCoords)

            // Multi-photo / logo overlays:
            // Static Overlay images stay fixed at their placed position/size/opacity.
            // ONLY Logo Watermark items drift & use Logo Watermark opacity/speed/size.
            val wmLogoMoving = overlay.watermark.logoMoving
            val wmLogoOpacity = overlay.watermark.logoOpacity.coerceIn(0.15f, 1.0f)
            val wmLogoSpeed = overlay.watermark.logoSpeed.coerceIn(0.05f, 1.0f)
            val wmLogoSizeScale = overlay.watermark.logoSizeScale.coerceIn(0.4f, 2.0f)
            uploadedPhotos.forEachIndexed { idx, p ->
                val isLogoWm = p.isWatermarkLogo
                val (cx, cy) = if (isLogoWm && wmLogoMoving) {
                    RenderPipelineMath.computeMovingWatermarkCenter(
                        timeSec = globalTimeSec + 1.7f + idx * 0.9f,
                        speed = wmLogoSpeed,
                    )
                } else {
                    p.centerX to p.centerY
                }
                val sizeFrac = if (isLogoWm) {
                    (p.sizeFraction * wmLogoSizeScale).coerceIn(0.06f, 0.70f)
                } else {
                    p.sizeFraction.coerceIn(0.06f, 0.85f)
                }
                val alpha = if (isLogoWm) {
                    (p.opacity * wmLogoOpacity).coerceIn(0.0f, 1.0f)
                } else {
                    p.opacity.coerceIn(0.0f, 1.0f)
                }
                val rect = computeCenteredRect(
                    outputWidth = outputWidth,
                    outputHeight = outputHeight,
                    bitmapW = p.bitmapW,
                    bitmapH = p.bitmapH,
                    centerX = cx,
                    centerY = cy,
                    widthFraction = sizeFrac,
                )
                drawOverlayQuad(p.texId, rect, alpha)
            }

            // Legacy single logo fallback
            if (uploadedPhotos.isEmpty() && logoTexId != 0 && logoDims != null) {
                val rect = if (wmLogoMoving) {
                    val (cx, cy) = RenderPipelineMath.computeMovingWatermarkCenter(
                        timeSec = globalTimeSec + 1.7f,
                        speed = wmLogoSpeed,
                    )
                    computeCenteredRect(
                        outputWidth = outputWidth,
                        outputHeight = outputHeight,
                        bitmapW = logoDims.first,
                        bitmapH = logoDims.second,
                        centerX = cx,
                        centerY = cy,
                        widthFraction = (overlay.logoScale * wmLogoSizeScale).coerceIn(0.06f, 0.55f),
                    )
                } else {
                    computeCornerRect(
                        outputWidth, outputHeight, logoDims.first, logoDims.second,
                        (overlay.logoScale * wmLogoSizeScale).coerceIn(0.06f, 0.55f), overlay.logoCorner,
                    )
                }
                drawOverlayQuad(logoTexId, rect, (overlay.logoAlpha * wmLogoOpacity).coerceIn(0.15f, 1f))
            }

            // Multi-text overlays
            uploadedTexts.forEach { t ->
                val widthFrac = (t.sizeFraction * (t.bitmapW.toFloat() / t.bitmapH.coerceAtLeast(1))).coerceIn(0.04f, 0.90f)
                val rect = computeCenteredRect(
                    outputWidth = outputWidth,
                    outputHeight = outputHeight,
                    bitmapW = t.bitmapW,
                    bitmapH = t.bitmapH,
                    centerX = t.centerX,
                    centerY = t.centerY,
                    widthFraction = widthFrac,
                )
                drawOverlayQuad(t.texId, rect, t.opacity.coerceIn(0f, 1f))
            }

            // Moving floating watermark text
            if (watermarkTexId != 0 && watermarkDims != null) {
                val (cx, cy) = RenderPipelineMath.computeMovingWatermarkCenter(
                    timeSec = globalTimeSec,
                    speed = overlay.watermark.speed,
                )
                val wFrac = (watermarkDims.first.toFloat() / outputWidth.coerceAtLeast(1) * 0.85f)
                    .coerceIn(0.12f, 0.48f)
                val rect = computeCenteredRect(
                    outputWidth, outputHeight, watermarkDims.first, watermarkDims.second, cx, cy, wFrac,
                )
                drawOverlayQuad(watermarkTexId, rect, 1.0f)
            }

            // Burned-in Burmese subtitle (timed short chunks or whole line; clears cleanly once speech ends)
            val activeSubChunk = uploadedSubtitleChunks.firstOrNull { localTimeUs >= it.startUs && localTimeUs < it.endUs }
            if (activeSubChunk != null && activeSubChunk.texId != 0) {
                val rect = RenderPipelineMath.computeSubtitleNdcRect(
                    outputWidth = outputWidth,
                    outputHeight = outputHeight,
                    bitmapWidth = activeSubChunk.width,
                    bitmapHeight = activeSubChunk.height,
                    bottomMarginFraction = burnIn.bottomMarginFraction,
                    centerX = burnIn.centerX,
                    centerY = burnIn.centerY,
                )
                drawOverlayQuad(activeSubChunk.texId, rect, 1.0f)
            }

            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    private fun computeCenteredRect(
        outputWidth: Int,
        outputHeight: Int,
        bitmapW: Int,
        bitmapH: Int,
        centerX: Float,
        centerY: Float,
        widthFraction: Float,
    ): FloatArray {
        val drawW = outputWidth * widthFraction
        val scale = drawW / bitmapW.coerceAtLeast(1).toFloat()
        val drawH = bitmapH * scale
        val halfW = (drawW / outputWidth.coerceAtLeast(1).toFloat()).coerceIn(0.04f, 0.95f)
        val halfH = (drawH / outputHeight.coerceAtLeast(1).toFloat()).coerceIn(0.03f, 0.85f)
        val ndcX = (centerX.coerceIn(0f, 1f) * 2f) - 1f
        val ndcY = 1f - (centerY.coerceIn(0f, 1f) * 2f)
        return floatArrayOf(ndcX - halfW, ndcY - halfH, ndcX + halfW, ndcY + halfH)
    }

    private fun computeCornerRect(
        outputWidth: Int,
        outputHeight: Int,
        bitmapW: Int,
        bitmapH: Int,
        targetWidthFraction: Float,
        corner: OverlayCorner,
    ): FloatArray {
        val marginNdcX = 0.06f
        val marginNdcY = 0.08f
        val drawW = outputWidth * targetWidthFraction
        val scale = drawW / bitmapW.coerceAtLeast(1).toFloat()
        val drawH = bitmapH * scale
        val widthNdc = (drawW * 2f / outputWidth.coerceAtLeast(1).toFloat()).coerceIn(0.08f, 0.9f)
        val heightNdc = (drawH * 2f / outputHeight.coerceAtLeast(1).toFloat()).coerceIn(0.04f, 0.6f)

        val (left, right) = when (corner) {
            OverlayCorner.TOP_LEFT, OverlayCorner.BOTTOM_LEFT ->
                (-1f + marginNdcX) to (-1f + marginNdcX + widthNdc)
            OverlayCorner.TOP_RIGHT, OverlayCorner.BOTTOM_RIGHT ->
                (1f - marginNdcX - widthNdc) to (1f - marginNdcX)
        }
        val (bottom, top) = when (corner) {
            OverlayCorner.TOP_LEFT, OverlayCorner.TOP_RIGHT ->
                (1f - marginNdcY - heightNdc) to (1f - marginNdcY)
            OverlayCorner.BOTTOM_LEFT, OverlayCorner.BOTTOM_RIGHT ->
                (-1f + 0.14f) to (-1f + 0.14f + heightNdc)
        }
        return floatArrayOf(left, bottom, right, top)
    }

    private fun drawOverlayQuad(textureId: Int, rect: FloatArray, alpha: Float) {
        val l = rect[0]
        val b = rect[1]
        val r = rect[2]
        val t = rect[3]
        overlayVertexData[0] = l; overlayVertexData[1] = b
        overlayVertexData[2] = r; overlayVertexData[3] = b
        overlayVertexData[4] = l; overlayVertexData[5] = t
        overlayVertexData[6] = r; overlayVertexData[7] = t
        overlayVertexBuffer.position(0)
        overlayVertexBuffer.put(overlayVertexData)
        overlayVertexBuffer.position(0)

        GLES20.glEnableVertexAttribArray(oPosLoc)
        GLES20.glVertexAttribPointer(oPosLoc, 2, GLES20.GL_FLOAT, false, 0, overlayVertexBuffer)
        GLES20.glUniform1f(oAlphaLoc, alpha)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    fun release() {
        val ids = buildList {
            if (oesTextureId != 0) add(oesTextureId)
            uploadedSubtitleChunks.forEach { if (it.texId != 0) add(it.texId) }
            if (logoTexId != 0) add(logoTexId)
            if (watermarkTexId != 0) add(watermarkTexId)
            uploadedPhotos.forEach { if (it.texId != 0) add(it.texId) }
            uploadedTexts.forEach { if (it.texId != 0) add(it.texId) }
        }.toIntArray()
        if (ids.isNotEmpty()) GLES20.glDeleteTextures(ids.size, ids, 0)
        deleteBlurFbos()
        if (videoProgram != 0) GLES20.glDeleteProgram(videoProgram)
        if (blurProgram != 0) GLES20.glDeleteProgram(blurProgram)
        if (overlayProgram != 0) GLES20.glDeleteProgram(overlayProgram)
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
        check(linkStatus[0] == GLES20.GL_TRUE) {
            val info = GLES20.glGetProgramInfoLog(prog)
            GLES20.glDeleteProgram(prog)
            "Could not link GL program: $info"
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) {
            val info = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            "Could not compile GL shader: $info"
        }
        return shader
    }

    private fun floatBufferOf(vararg values: Float): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(values)
                position(0)
            }

    private val VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec4 aTexCoord;
        varying vec2 vTexCoord;
        void main() {
            gl_Position = aPosition;
            vTexCoord = aTexCoord.xy;
        }
    """.trimIndent()

    private val VIDEO_FRAGMENT_SHADER = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTexCoord;
        uniform samplerExternalOES sTexture;
        uniform sampler2D uBlurTex;
        uniform mat4 uSTMatrix;
        uniform vec2 uScale;
        uniform vec2 uPan;
        uniform float uMirror;
        uniform float uBlurStrength;
        uniform float uDim;
        uniform float uClipBounds;
        uniform float uGrain;
        uniform float uTime;
        uniform float uHueSin;
        uniform float uHueCos;
        uniform float uSaturation;
        uniform float uContrast;
        uniform float uBrightness;
        uniform vec3 uTint;
        uniform float uBlurBoxEnabled;
        uniform vec4 uBlurBoxRect;
        uniform float uBlurBox1Enabled;
        uniform vec4 uBlurBox1Rect;
        uniform float uBlurBox2Enabled;
        uniform vec4 uBlurBox2Rect;
        uniform float uBlurBoxStrength;
        uniform float uOutputAspect;
        uniform float uUseBlurTex;
        uniform float uBgUseBlurTex;

        vec4 sampleTransformed(vec2 uv) {
            vec2 muv = uv;
            if (uMirror > 0.5) {
                muv.x = 1.0 - muv.x;
            }
            vec2 mapped = (uSTMatrix * vec4(muv, 0.0, 1.0)).xy;
            return texture2D(sTexture, mapped);
        }

        vec3 applyColorLook(vec3 rgb) {
            // YIQ hue rotation (preserves brightness)
            vec3 yiq = vec3(
                dot(rgb, vec3(0.299, 0.587, 0.114)),
                dot(rgb, vec3(0.596, -0.274, -0.322)),
                dot(rgb, vec3(0.211, -0.523, 0.312))
            );
            float i2 = yiq.y * uHueCos - yiq.z * uHueSin;
            float q2 = yiq.y * uHueSin + yiq.z * uHueCos;
            vec3 c = vec3(
                yiq.x + 0.956 * i2 + 0.621 * q2,
                yiq.x - 0.272 * i2 - 0.647 * q2,
                yiq.x - 1.106 * i2 + 1.703 * q2
            );
            float luma = dot(c, vec3(0.299, 0.587, 0.114));
            c = mix(vec3(luma), c, uSaturation);
            c = (c - 0.5) * uContrast + 0.5 + uBrightness;
            c *= uTint;
            return clamp(c, 0.0, 1.0);
        }

        float rand(vec2 co) {
            return fract(sin(dot(co, vec2(12.9898, 78.233))) * 43758.5453);
        }

        vec4 blurredSample(vec2 uv, float radius) {
            vec4 sum = sampleTransformed(uv) * 0.20;
            sum += sampleTransformed(clamp(uv + vec2(radius, 0.0), 0.0, 1.0)) * 0.12;
            sum += sampleTransformed(clamp(uv - vec2(radius, 0.0), 0.0, 1.0)) * 0.12;
            sum += sampleTransformed(clamp(uv + vec2(0.0, radius), 0.0, 1.0)) * 0.12;
            sum += sampleTransformed(clamp(uv - vec2(0.0, radius), 0.0, 1.0)) * 0.12;
            sum += sampleTransformed(clamp(uv + vec2(radius, radius), 0.0, 1.0)) * 0.08;
            sum += sampleTransformed(clamp(uv + vec2(-radius, radius), 0.0, 1.0)) * 0.08;
            sum += sampleTransformed(clamp(uv + vec2(radius, -radius), 0.0, 1.0)) * 0.08;
            sum += sampleTransformed(clamp(uv + vec2(-radius, -radius), 0.0, 1.0)) * 0.08;
            return sum;
        }

        vec3 applyFrostedVeil(vec3 rgb) {
            float luma = dot(rgb, vec3(0.299, 0.587, 0.114));
            return mix(rgb, vec3(luma), 0.10) * 0.94;
        }

        float blurBoxMask(vec4 rect, float enabled) {
            if (enabled <= 0.5) return 0.0;
            if (vTexCoord.x < rect.x || vTexCoord.x > rect.z || vTexCoord.y < rect.y || vTexCoord.y > rect.w) return 0.0;
            vec2 boxSize = max(rect.zw - rect.xy, vec2(0.001));
            vec2 feather = min(boxSize * 0.14, vec2(0.010 / max(uOutputAspect, 0.5), 0.012));
            float mLeft = rect.x <= 0.006 ? 1.0 : smoothstep(rect.x, rect.x + feather.x, vTexCoord.x);
            float mRight = rect.z >= 0.994 ? 1.0 : (1.0 - smoothstep(rect.z - feather.x, rect.z, vTexCoord.x));
            float mBottom = rect.y <= 0.006 ? 1.0 : smoothstep(rect.y, rect.y + feather.y, vTexCoord.y);
            float mTop = rect.w >= 0.994 ? 1.0 : (1.0 - smoothstep(rect.w - feather.y, rect.w, vTexCoord.y));
            return clamp(mLeft * mRight * mBottom * mTop, 0.0, 1.0);
        }

        void main() {
            if (uBgUseBlurTex > 0.5) {
                vec3 bgCol = texture2D(uBlurTex, vTexCoord).rgb;
                gl_FragColor = vec4(applyColorLook(bgCol) * uDim, 1.0);
                return;
            }
            vec2 centered = (vTexCoord - vec2(0.5)) * uScale + vec2(0.5) + uPan;
            if (uClipBounds > 0.5) {
                if (centered.x < 0.0 || centered.x > 1.0 || centered.y < 0.0 || centered.y > 1.0) {
                    discard;
                }
            }
            vec2 clamped = clamp(centered, 0.0, 1.0);
            vec4 color;
            if (uBlurStrength > 0.01) {
                color = blurredSample(clamped, uBlurStrength * 0.032);
            } else {
                color = sampleTransformed(clamped);
                if (uUseBlurTex > 0.5) {
                    float boxMask = 0.0;
                    if (uBlurBoxEnabled > 0.5) boxMask = blurBoxMask(uBlurBoxRect, 1.0);
                    if (uBlurBox1Enabled > 0.5) boxMask = max(boxMask, blurBoxMask(uBlurBox1Rect, 1.0));
                    if (uBlurBox2Enabled > 0.5) boxMask = max(boxMask, blurBoxMask(uBlurBox2Rect, 1.0));
                    if (boxMask > 0.001) {
                        vec3 frosted = applyFrostedVeil(texture2D(uBlurTex, vTexCoord).rgb);
                        color = vec4(mix(color.rgb, frosted, boxMask), 1.0);
                    }
                }
            }
            vec3 graded = applyColorLook(color.rgb) * uDim;
            if (uGrain > 0.01 && uBlurStrength <= 0.01) {
                float n = (rand(vTexCoord + fract(uTime * 1.37)) - 0.5) * uGrain * 0.22;
                graded = clamp(graded + n, 0.0, 1.0);
            }
            gl_FragColor = vec4(graded, 1.0);
        }
    """.trimIndent()

    private val GAUSSIAN_BLUR_FRAGMENT_SHADER = """
        precision mediump float;
        varying vec2 vTexCoord;
        uniform sampler2D sTexture;
        uniform vec2 uTexelStep;
        void main() {
            vec4 sum = texture2D(sTexture, vTexCoord) * 0.227027;
            sum += texture2D(sTexture, clamp(vTexCoord + uTexelStep * 1.384615, 0.0, 1.0)) * 0.316216;
            sum += texture2D(sTexture, clamp(vTexCoord - uTexelStep * 1.384615, 0.0, 1.0)) * 0.316216;
            sum += texture2D(sTexture, clamp(vTexCoord + uTexelStep * 3.230769, 0.0, 1.0)) * 0.070270;
            sum += texture2D(sTexture, clamp(vTexCoord - uTexelStep * 3.230769, 0.0, 1.0)) * 0.070270;
            gl_FragColor = sum;
        }
    """.trimIndent()

    private val OVERLAY_VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;
        varying vec2 vTexCoord;
        void main() {
            gl_Position = aPosition;
            vTexCoord = aTexCoord;
        }
    """.trimIndent()

    private val OVERLAY_FRAGMENT_SHADER = """
        precision mediump float;
        varying vec2 vTexCoord;
        uniform sampler2D sTexture;
        uniform float uAlpha;
        void main() {
            vec4 c = texture2D(sTexture, vTexCoord);
            gl_FragColor = vec4(c.rgb, c.a * uAlpha);
        }
    """.trimIndent()
}
