package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Surface
import com.example.data.local.SegmentEntity
import com.example.ui.theme.MyanmarSubtitleFont
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

enum class StoryboardAspect(
    val id: String,
    val label: String,
    val width: Int,
    val height: Int,
    val apiRatio: String,
) {
    LANDSCAPE_16_9("16_9", "16:9 YouTube", 1280, 720, "16:9"),
    PORTRAIT_9_16("9_16", "9:16 Shorts", 720, 1280, "9:16");
}

enum class StoryboardArtStyle(
    val id: String,
    val label: String,
    val promptSuffix: String,
) {
    DONGHUA_3D(
        "donghua_3d",
        "3D Donghua",
        "Unreal Engine 5 3D Chinese Donghua fantasy illustration, dramatic cinematic rim lighting, crisp stylized textures, rich depth of field, movie still quality",
    ),
    ANIME_COMIC(
        "anime_comic",
        "Anime Art",
        "high-budget theatrical anime keyframe illustration, vibrant expressive cel shading, dynamic camera angle, crisp ink lineart, dramatic atmospheric lighting",
    ),
    DARK_FANTASY(
        "dark_fantasy",
        "Dark Fantasy",
        "epic dark fantasy digital concept painting, moody obsidian shadows with ember orange and cyan magic highlights, ultra detailed painterly brushstrokes",
    ),
    WATERCOLOR(
        "watercolor",
        "Cinematic Ink",
        "atmospheric eastern ink and watercolor storybook illustration, luminous misty light rays, poetic cinematic framing, soft textured paper depth",
    );
}

data class StoryboardSlideSpec(
    val id: String,
    val imagePath: String,
    val prompt: String,
    val captionBurmese: String,
    val startMs: Long,
    val endMs: Long,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(1_000L)
}

data class StoryboardRenderRequest(
    val slides: List<StoryboardSlideSpec>,
    val voicedSegments: List<SegmentEntity>,
    val aspect: StoryboardAspect,
    val burnSubtitles: Boolean = true,
    val kenBurnsMotion: Boolean = true,
    val voiceSpeed: Float = 1.0f,
    val normalizeVoiceLoudness: Boolean = true,
    val bgmAudioPath: String = "",
    val bgmVolume: Float = 0.16f,
    val pauseBetweenLinesMs: Long = 120L,
    val outputTitle: String = "Storyboard_Recap",
)

data class StoryboardSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * Pure on-device illustrated slideshow MP4 renderer for original/licensed visual recaps.
 * Renders smooth Ken Burns motion, soft blurred fill backdrop, crossfades, and crisp
 * Burmese subtitles onto a MediaCodec H.264 input Surface, then muxes the project's
 * narration audio (+ optional BGM) via [Mp4Tools.muxFinalMixed].
 */
object StoryboardRecapRenderer {

    private const val FPS = 24
    private const val CROSSFADE_MS = 450L
    private const val CODEC_TIMEOUT_US = 10_000L

    /**
     * Builds a sequential narration timeline from valid voiced segments so slide timestamps
     * and subtitle cues stay tightly locked to actual spoken Burmese audio.
     */
    fun buildNarrationTimeline(
        segments: List<SegmentEntity>,
        voiceSpeed: Float,
        pauseBetweenLinesMs: Long,
    ): Pair<List<RenderSegmentTimeline>, Long> {
        val safeSpeed = voiceSpeed.coerceIn(0.75f, 1.45f)
        val safePause = pauseBetweenLinesMs.coerceIn(0L, 1_500L)
        val valid = segments
            .filter {
                it.voiceAudioPath.isNotBlank() && File(it.voiceAudioPath).exists() && it.voiceDurationMs > 0L
            }
            .sortedBy { it.orderIndex }
        if (valid.isEmpty()) return emptyList<RenderSegmentTimeline>() to 0L

        val out = ArrayList<RenderSegmentTimeline>(valid.size)
        var cursorUs = 0L
        valid.forEachIndexed { idx, seg ->
            val spokenMs = (seg.voiceDurationMs.toFloat() / safeSpeed).toLong().coerceAtLeast(350L)
            val pauseMs = if (idx < valid.lastIndex) safePause else 0L
            val slotMs = spokenMs + pauseMs
            val slotUs = slotMs * 1_000L
            val displayText = seg.translatedText.trim().ifBlank { seg.sourceText.trim() }
            out.add(
                RenderSegmentTimeline(
                    segment = seg,
                    videoStartMs = cursorUs / 1_000L,
                    videoEndMs = (cursorUs + slotUs) / 1_000L,
                    audioDurationMs = slotMs,
                    speedFactor = 1.0f,
                    subtitleText = displayText,
                    timelineStartUs = cursorUs,
                    timelineEndUs = cursorUs + slotUs,
                    isOriginalGap = false,
                    spokenDurationMs = spokenMs,
                )
            )
            cursorUs += slotUs
        }
        return out to (cursorUs / 1_000L)
    }

    /**
     * Expands each narration segment into short, punchy single-line Burmese subtitle cues
     * matched to the segment's spoken window.
     */
    fun buildSubtitleCues(timeline: List<RenderSegmentTimeline>): List<StoryboardSubtitleCue> {
        val cues = mutableListOf<StoryboardSubtitleCue>()
        for (slot in timeline) {
            val raw = slot.subtitleText.trim()
            if (raw.isEmpty()) continue
            val startMs = slot.timelineStartUs / 1_000L
            val spokenEndMs = (startMs + slot.spokenDurationMs.coerceAtLeast(400L))
                .coerceAtMost(slot.timelineEndUs / 1_000L)
            val chunks = SubtitleChunker.splitIntoShortChunks(raw).ifEmpty { listOf(raw) }
            val totalWeight = chunks.sumOf { it.length.coerceAtLeast(1) }.toFloat()
            var cur = startMs
            chunks.forEachIndexed { i, chunk ->
                val frac = chunk.length.coerceAtLeast(1) / totalWeight
                val next = if (i == chunks.lastIndex) {
                    spokenEndMs
                } else {
                    (cur + ((spokenEndMs - startMs) * frac).toLong()).coerceAtLeast(cur + 250L)
                }
                cues.add(StoryboardSubtitleCue(startMs = cur, endMs = max(cur + 200L, next), text = chunk))
                cur = next
            }
        }
        return cues
    }

    /**
     * Maps `N` slides evenly across [totalDurationMs] (preserving any existing captions/prompts).
     */
    fun redistributeSlidesAcrossDuration(
        slides: List<StoryboardSlideSpec>,
        totalDurationMs: Long,
    ): List<StoryboardSlideSpec> {
        if (slides.isEmpty()) return emptyList()
        val safeTotal = totalDurationMs.coerceAtLeast(slides.size * 2_000L)
        val perSlide = safeTotal / slides.size
        return slides.mapIndexed { idx, slide ->
            val start = idx * perSlide
            val end = if (idx == slides.lastIndex) safeTotal else (idx + 1) * perSlide
            slide.copy(startMs = start, endMs = end)
        }
    }

    fun renderToFile(
        context: Context,
        request: StoryboardRenderRequest,
        workDir: File,
        outputMp4File: File,
        isCancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (percent: Int, label: String) -> Unit = { _, _ -> },
    ) {
        require(request.slides.isNotEmpty()) { "Storyboard slide အနည်းဆုံး ၁ ပုံ ထည့်ပေးပါ။" }
        workDir.mkdirs()
        outputMp4File.parentFile?.mkdirs()
        if (outputMp4File.exists()) outputMp4File.delete()

        val (timeline, audioTotalMs) = buildNarrationTimeline(
            segments = request.voicedSegments,
            voiceSpeed = request.voiceSpeed,
            pauseBetweenLinesMs = request.pauseBetweenLinesMs,
        )
        val rawSlideTotalMs = request.slides.maxOfOrNull { it.endMs } ?: 0L
        val totalDurationMs = when {
            audioTotalMs > 0L -> audioTotalMs
            rawSlideTotalMs > 0L -> rawSlideTotalMs
            else -> request.slides.size * 5_000L
        }.coerceAtLeast(2_000L)

        val orderedSlides = redistributeSlidesAcrossDuration(request.slides, totalDurationMs)
        val cues = if (request.burnSubtitles) {
            if (timeline.isNotEmpty()) {
                buildSubtitleCues(timeline)
            } else {
                orderedSlides.mapNotNull { s ->
                    s.captionBurmese.trim().takeIf { it.isNotEmpty() }?.let {
                        StoryboardSubtitleCue(s.startMs, s.endMs, it)
                    }
                }
            }
        } else {
            emptyList()
        }

        val width = request.aspect.width
        val height = request.aspect.height
        val tempVideoOnly = File(workDir, "storyboard_video_only.mp4")
        if (tempVideoOnly.exists()) tempVideoOnly.delete()

        onProgress(4, "Preparing illustrated slides...")
        val typeface = MyanmarSubtitleFont.NOTO_SANS.resolveTypeface(context)
        val prepared = encodeSlidesVideo(
            slides = orderedSlides,
            cues = cues,
            totalDurationMs = totalDurationMs,
            width = width,
            height = height,
            kenBurnsMotion = request.kenBurnsMotion,
            typeface = typeface,
            outputVideoOnlyFile = tempVideoOnly,
            isCancelled = isCancelled,
            onVideoProgress = { frac ->
                val pct = (5 + (frac * 65f)).toInt().coerceIn(5, 70)
                onProgress(pct, "Rendering storyboard frames (${(frac * 100).toInt()}%)...")
            },
        )

        if (isCancelled.get()) throw InterruptedException("Render cancelled")

        if (timeline.isNotEmpty()) {
            onProgress(72, "Mixing Burmese narration & BGM...")
            val renderSettings = RenderSettings(
                originalAudioVolume = 0f,
                bgmAudioPath = request.bgmAudioPath,
                bgmVolume = request.bgmVolume,
                voiceSpeed = request.voiceSpeed,
                normalizeVoiceLoudness = request.normalizeVoiceLoudness,
                keepOriginalVideo = false,
                pauseBetweenLinesMs = request.pauseBetweenLinesMs,
            )
            Mp4Tools.muxFinalMixed(
                concatVideoFile = tempVideoOnly,
                videoDurationUs = prepared,
                sourceVideoFile = tempVideoOnly,
                sourceHasAudio = false,
                timeline = timeline,
                settings = renderSettings,
                workDir = workDir,
                outputMp4File = outputMp4File,
                isCancelled = isCancelled,
                onProgress = { pct, lbl ->
                    onProgress(72 + (pct * 0.26f).toInt().coerceIn(0, 26), lbl)
                },
            )
            runCatching { tempVideoOnly.delete() }
        } else {
            tempVideoOnly.copyTo(outputMp4File, overwrite = true)
            runCatching { tempVideoOnly.delete() }
        }

        onProgress(100, "Storyboard Recap exported!")
    }

    private data class CachedSlideBitmaps(
        val foreground: Bitmap,
        val backdrop: Bitmap,
    ) {
        fun recycle() {
            if (!foreground.isRecycled) foreground.recycle()
            if (!backdrop.isRecycled) backdrop.recycle()
        }
    }

    private fun encodeSlidesVideo(
        slides: List<StoryboardSlideSpec>,
        cues: List<StoryboardSubtitleCue>,
        totalDurationMs: Long,
        width: Int,
        height: Int,
        kenBurnsMotion: Boolean,
        typeface: Typeface,
        outputVideoOnlyFile: File,
        isCancelled: AtomicBoolean,
        onVideoProgress: (Float) -> Unit,
    ): Long {
        val bitrate = if (width >= 1080 || height >= 1080) 4_200_000 else 3_200_000
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var inputSurface: Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        val bufferInfo = MediaCodec.BufferInfo()
        val slideCache = HashMap<Int, CachedSlideBitmaps>(3)

        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val matrix = Matrix()
        val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                height * 0.52f,
                0f,
                height.toFloat(),
                intArrayOf(Color.TRANSPARENT, Color.argb(120, 4, 6, 12), Color.argb(215, 4, 6, 12)),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = if (width > height) 34f else 36f
            this.typeface = typeface
            setShadowLayer(6f, 0f, 2f, Color.argb(230, 0, 0, 0))
        }
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 10, 12, 18)
        }
        val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            color = Color.argb(90, 255, 255, 255)
        }
        val pillRect = RectF()

        fun drainEncoder(endOfStream: Boolean) {
            if (endOfStream) encoder.signalEndOfInputStream()
            while (true) {
                val outIndex = encoder.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) break
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        check(!muxerStarted) { "Encoder format changed twice." }
                        trackIndex = muxer!!.addTrack(encoder.outputFormat)
                        muxer!!.start()
                        muxerStarted = true
                    }
                    outIndex >= 0 -> {
                        val encoded = encoder.getOutputBuffer(outIndex)
                        if (encoded != null && bufferInfo.size > 0 &&
                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                            muxerStarted
                        ) {
                            encoded.position(bufferInfo.offset)
                            encoded.limit(bufferInfo.offset + bufferInfo.size)
                            muxer!!.writeSampleData(trackIndex, encoded, bufferInfo)
                        }
                        encoder.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }
        }

        fun getSlideBitmaps(index: Int): CachedSlideBitmaps {
            slideCache[index]?.let { return it }
            val loaded = loadSlideBitmaps(slides[index].imagePath, width, height)
            slideCache[index] = loaded
            return loaded
        }

        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()
            muxer = MediaMuxer(outputVideoOnlyFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val totalFrames = ((totalDurationMs * FPS) / 1_000L).toInt().coerceAtLeast(FPS)
            val frameDurUs = 1_000_000L / FPS
            var activeIdx = 0
            var cueIdx = 0

            for (frame in 0 until totalFrames) {
                if (isCancelled.get()) throw InterruptedException("Render cancelled")
                val timeMs = (frame * 1_000L) / FPS

                while (activeIdx < slides.lastIndex && timeMs >= slides[activeIdx].endMs) {
                    activeIdx++
                }
                while (cueIdx < cues.lastIndex && timeMs >= cues[cueIdx].endMs) {
                    cueIdx++
                }
                // Evict stale bitmaps far from active index to keep RAM tiny on long videos
                val keysToDrop = slideCache.keys.filter { it < activeIdx - 1 || it > activeIdx + 1 }
                keysToDrop.forEach { k -> slideCache.remove(k)?.recycle() }

                val currentSlide = slides[activeIdx]
                val slideProg = ((timeMs - currentSlide.startMs).toFloat() /
                    currentSlide.durationMs.toFloat()).coerceIn(0f, 1f)

                val currBmps = getSlideBitmaps(activeIdx)
                val canvas = lockCanvasSafely(inputSurface)
                try {
                    drawSlideFrame(
                        canvas = canvas,
                        bitmaps = currBmps,
                        slideIndex = activeIdx,
                        progress = slideProg,
                        alpha = 255,
                        kenBurnsMotion = kenBurnsMotion,
                        width = width,
                        height = height,
                        imagePaint = imagePaint,
                        matrix = matrix,
                    )

                    // Smooth crossfade into the next slide during the last 450ms
                    val remainingMs = currentSlide.endMs - timeMs
                    if (activeIdx < slides.lastIndex && remainingMs in 0..CROSSFADE_MS) {
                        val fadeAlpha = (((CROSSFADE_MS - remainingMs).toFloat() / CROSSFADE_MS.toFloat()) * 255f)
                            .toInt()
                            .coerceIn(0, 255)
                        val nextBmps = getSlideBitmaps(activeIdx + 1)
                        drawSlideFrame(
                            canvas = canvas,
                            bitmaps = nextBmps,
                            slideIndex = activeIdx + 1,
                            progress = 0f,
                            alpha = fadeAlpha,
                            kenBurnsMotion = kenBurnsMotion,
                            width = width,
                            height = height,
                            imagePaint = imagePaint,
                            matrix = matrix,
                        )
                    }

                    // Bottom gradient scrim for legible Burmese captions
                    canvas.drawRect(0f, height * 0.52f, width.toFloat(), height.toFloat(), vignettePaint)

                    // Burn crisp Burmese subtitle cue synced to narration
                    val activeCue = cues.getOrNull(cueIdx)
                    if (activeCue != null && timeMs in activeCue.startMs..activeCue.endMs) {
                        drawSubtitlePill(
                            canvas = canvas,
                            text = activeCue.text,
                            width = width,
                            height = height,
                            textPaint = subtitlePaint,
                            pillPaint = pillPaint,
                            borderPaint = pillBorderPaint,
                            pillRect = pillRect,
                        )
                    }
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainEncoder(endOfStream = false)
                if (frame % FPS == 0 || frame == totalFrames - 1) {
                    onVideoProgress((frame + 1).toFloat() / totalFrames.toFloat())
                }
            }

            drainEncoder(endOfStream = true)
            return totalFrames * frameDurUs
        } finally {
            slideCache.values.forEach { it.recycle() }
            slideCache.clear()
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { inputSurface?.release() }
            runCatching {
                if (muxerStarted) muxer?.stop()
                muxer?.release()
            }
        }
    }

    private fun lockCanvasSafely(surface: Surface): Canvas {
        return runCatching { surface.lockHardwareCanvas() }.getOrElse {
            surface.lockCanvas(null)
        }
    }

    private fun drawSlideFrame(
        canvas: Canvas,
        bitmaps: CachedSlideBitmaps,
        slideIndex: Int,
        progress: Float,
        alpha: Int,
        kenBurnsMotion: Boolean,
        width: Int,
        height: Int,
        imagePaint: Paint,
        matrix: Matrix,
    ) {
        imagePaint.alpha = alpha
        if (alpha >= 255) {
            canvas.drawColor(Color.rgb(10, 12, 18))
        }
        // Soft blurred backdrop guarantees zero black bars for any image orientation
        canvas.drawBitmap(bitmaps.backdrop, 0f, 0f, imagePaint)

        val fg = bitmaps.foreground
        val baseScale = max(
            width.toFloat() / fg.width.toFloat(),
            height.toFloat() / fg.height.toFloat(),
        )
        val eased = progress * progress * (3f - 2f * progress)
        val zoom = if (!kenBurnsMotion) {
            1.0f
        } else {
            when (slideIndex % 4) {
                0 -> 1.00f + 0.085f * eased // slow push-in
                1 -> 1.085f - 0.075f * eased // slow pull-out
                2 -> 1.06f + 0.03f * eased // subtle push + drift right
                else -> 1.07f - 0.02f * eased // subtle drift left
            }
        }
        val scale = baseScale * zoom
        val drawW = fg.width * scale
        val drawH = fg.height * scale
        val maxPanX = ((drawW - width) * 0.42f).coerceAtLeast(0f)
        val panX = if (!kenBurnsMotion) {
            0f
        } else {
            when (slideIndex % 4) {
                2 -> -maxPanX + 2f * maxPanX * eased
                3 -> maxPanX - 2f * maxPanX * eased
                else -> 0f
            }
        }
        val tx = (width - drawW) / 2f + panX
        val ty = (height - drawH) / 2f

        matrix.reset()
        matrix.postScale(scale, scale)
        matrix.postTranslate(tx, ty)
        canvas.drawBitmap(fg, matrix, imagePaint)
    }

    private fun drawSubtitlePill(
        canvas: Canvas,
        text: String,
        width: Int,
        height: Int,
        textPaint: TextPaint,
        pillPaint: Paint,
        borderPaint: Paint,
        pillRect: RectF,
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val maxTextW = (width * 0.86f).toInt().coerceAtLeast(240)
        val layout = StaticLayout.Builder
            .obtain(clean, 0, clean.length, textPaint, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(5f, 1.12f)
            .setIncludePad(true)
            .setMaxLines(2)
            .build()

        var maxLineW = 0f
        for (i in 0 until layout.lineCount) {
            maxLineW = max(maxLineW, layout.getLineWidth(i))
        }
        val padX = 28f
        val padY = 14f
        val bottomMargin = if (width > height) height * 0.065f else height * 0.095f
        val boxW = min(width * 0.92f, maxLineW + padX * 2f)
        val boxH = layout.height + padY * 2f
        val left = (width - boxW) / 2f
        val bottom = height - bottomMargin
        val top = bottom - boxH
        pillRect.set(left, top, left + boxW, bottom)
        canvas.drawRoundRect(pillRect, 20f, 20f, pillPaint)
        canvas.drawRoundRect(pillRect, 20f, 20f, borderPaint)

        canvas.save()
        canvas.translate((width - maxTextW) / 2f, top + padY)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun loadSlideBitmaps(path: String, outW: Int, outH: Int): CachedSlideBitmaps {
        val decoded = decodeSampledBitmap(path, maxDim = max(outW, outH) + 256)
            ?: createFallbackGradientBitmap(outW, outH)

        // Pre-build a soft blurred backdrop once per slide
        val smallW = (outW / 12).coerceAtLeast(24)
        val smallH = (outH / 12).coerceAtLeast(24)
        val tiny = Bitmap.createScaledBitmap(decoded, smallW, smallH, true)
        val backdrop = Bitmap.createScaledBitmap(tiny, outW, outH, true)
        if (tiny !== decoded && tiny !== backdrop) tiny.recycle()

        val dimCanvas = Canvas(backdrop)
        dimCanvas.drawColor(Color.argb(128, 10, 12, 18))

        return CachedSlideBitmaps(foreground = decoded, backdrop = backdrop)
    }

    private fun decodeSampledBitmap(path: String, maxDim: Int): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            val longest = max(bounds.outWidth, bounds.outHeight)
            while (longest / sample > maxDim * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, opts)
        }.getOrNull()
    }

    private fun createFallbackGradientBitmap(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(Color.rgb(22, 26, 40), Color.rgb(44, 24, 30), Color.rgb(16, 18, 28)),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        return bmp
    }
}
