package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.ui.theme.MyanmarSubtitleFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class SubtitleCue(
    val startUs: Long,
    val endUs: Long,
    val text: String,
)

@OptIn(UnstableApi::class)
object FastVideoTools {

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Episode Maker: Splits [sourceUri] into [rangesMs] episodes using MediaExtractor + MediaMuxer
     * (same quality, no re-encoding, fast) and saves each episode into Movies/RecapStudio.
     */
    suspend fun splitVideoIntoEpisodes(
        context: Context,
        sourceUri: Uri,
        baseTitle: String,
        rangesMs: List<Pair<Long, Long>>,
        onProgress: (episodeIndex: Int, totalEpisodes: Int) -> Unit,
    ): List<Uri> = withContext(Dispatchers.IO) {
        val savedUris = mutableListOf<Uri>()
        val safeTitle = baseTitle.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "Episode" }
        val tmpDir = File(context.cacheDir, "ep_maker_${System.currentTimeMillis()}").apply { mkdirs() }

        try {
            rangesMs.forEachIndexed { idx, (startMs, endMs) ->
                currentCoroutineContext().ensureActive()
                onProgress(idx + 1, rangesMs.size)
                val partFile = File(tmpDir, "${safeTitle}_Ep${idx + 1}.mp4")
                remuxSegment(context, sourceUri, startMs * 1000L, endMs * 1000L, partFile)
                val galleryUri = VideoMetadataHelper.saveVideoToGallery(
                    context = context,
                    videoFile = partFile,
                    displayTitle = "${safeTitle}_Ep${idx + 1}",
                )
                savedUris.add(galleryUri)
                partFile.delete()
            }
            savedUris
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    private suspend fun remuxSegment(
        context: Context,
        sourceUri: Uri,
        startUs: Long,
        endUs: Long,
        outFile: File,
    ) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false

        try {
            extractor.setDataSource(context, sourceUri, null)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackMap = mutableMapOf<Int, Int>()
            var maxBufSize = 512 * 1024
            var hasVideo = false

            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    if (mime.startsWith("video/")) hasVideo = true
                    if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufSize = maxOf(maxBufSize, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                    val muxTrack = muxer.addTrack(fmt)
                    trackMap[i] = muxTrack
                    extractor.selectTrack(i)
                }
            }

            if (trackMap.isEmpty()) error("No valid audio/video tracks found in file.")
            if (hasVideo) {
                val retriever = MediaMetadataRetriever()
                runCatching {
                    retriever.setDataSource(context, sourceUri)
                    val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
                    if (rot != null) muxer.setOrientationHint(rot)
                }.also { runCatching { retriever.release() } }
            }

            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            muxer.start()
            started = true

            val buffer = ByteBuffer.allocate(maxBufSize)
            val info = MediaCodec.BufferInfo()
            val minPtsPerTrack = mutableMapOf<Int, Long>()

            while (true) {
                currentCoroutineContext().ensureActive()
                val trackIndex = extractor.sampleTrackIndex
                if (trackIndex < 0) break

                val pts = extractor.sampleTime
                if (pts > endUs) break

                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break

                val outTrack = trackMap[trackIndex]
                if (outTrack != null && pts >= startUs - 500_000L) {
                    val basePts = minPtsPerTrack.getOrPut(trackIndex) { pts }
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = (pts - basePts).coerceAtLeast(0L)
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(outTrack, buffer, info)
                }
                extractor.advance()
            }
        } finally {
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Combine Clips: Joins multiple ordered video URIs into a single MP4 using Media3 Transformer
     * and saves to Movies/RecapStudio.
     */
    suspend fun combineVideos(
        context: Context,
        clipUris: List<Uri>,
        outputTitle: String,
        onProgress: (Int) -> Unit,
    ): Uri {
        if (clipUris.size < 2) error("Select at least 2 videos to combine.")
        val items = clipUris.map { uri ->
            EditedMediaItem.Builder(MediaItem.fromUri(uri)).build()
        }
        val sequence = EditedMediaItemSequence.withAudioAndVideoFrom(items)
        val composition = Composition.Builder(sequence).build()

        val tmpOut = File(context.cacheDir, "combined_${System.currentTimeMillis()}.mp4")
        try {
            runTransformerExport(context, composition, tmpOut, onProgress)
            return VideoMetadataHelper.saveVideoToGallery(context, tmpOut, outputTitle)
        } finally {
            tmpOut.delete()
        }
    }

    private const val SUBTITLE_CANVAS_WIDTH = SubtitleOverlayHelper.CANVAS_WIDTH
    private const val SUBTITLE_CANVAS_HEIGHT = SubtitleOverlayHelper.CANVAS_HEIGHT

    /**
     * Subtitle Mode: Burns SRT cues onto any video locally on device using Media3 OverlayEffect
     * with a fixed-size, time-aware BitmapOverlay so OpenGL textures never mismatch dimensions.
     */
    suspend fun burnSubtitlesToVideo(
        context: Context,
        videoUri: Uri,
        cues: List<SubtitleCue>,
        fontSizeSp: Float,
        showBackdrop: Boolean,
        outputTitle: String,
        subtitleFontId: String = MyanmarSubtitleFont.NOTO_SANS.id,
        onProgress: (Int) -> Unit,
    ): Uri {
        if (cues.isEmpty()) error("No subtitle cues to burn.")

        val (hasAudio, outputWidth) = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, videoUri)
                val metaAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                val audioPresent = metaAudio == "yes" || metaAudio == "true"
                val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val displayW = if (rot == 90 || rot == 270) rawH else rawW
                audioPresent to displayW
            } catch (_: Exception) {
                true to SUBTITLE_CANVAS_WIDTH
            } finally {
                runCatching { retriever.release() }
            }
        }

        val subtitleTypeface = MyanmarSubtitleFont.byId(subtitleFontId).resolveTypeface(context)
        val sortedCues = cues.sortedBy { it.startUs }
        val overlaySettings = SubtitleOverlayHelper.buildOverlaySettings(
            outputVideoWidth = outputWidth,
            canvasWidth = SUBTITLE_CANVAS_WIDTH,
        )

        val emptyBitmap = Bitmap.createBitmap(
            SUBTITLE_CANVAS_WIDTH,
            SUBTITLE_CANVAS_HEIGHT,
            Bitmap.Config.ARGB_8888,
        )
        val dynamicOverlay = object : BitmapOverlay() {
            private var lastCueIdx = -2
            private var cachedBitmap: Bitmap = emptyBitmap

            override fun getBitmap(presentationTimeUs: Long): Bitmap {
                val idx = sortedCues.indexOfFirst { presentationTimeUs in it.startUs..it.endUs }
                if (idx != lastCueIdx) {
                    lastCueIdx = idx
                    cachedBitmap = if (idx >= 0) {
                        drawSubtitleBitmap(sortedCues[idx].text, subtitleTypeface, fontSizeSp, showBackdrop)
                    } else {
                        emptyBitmap
                    }
                }
                return cachedBitmap
            }

            override fun getOverlaySettings(presentationTimeUs: Long) = overlaySettings
        }

        val edited = EditedMediaItem.Builder(MediaItem.fromUri(videoUri))
            .setRemoveAudio(!hasAudio)
            .setEffects(Effects(emptyList(), listOf(OverlayEffect(listOf(dynamicOverlay)))))
            .build()
        val sequence = if (hasAudio) {
            EditedMediaItemSequence.withAudioAndVideoFrom(listOf(edited))
        } else {
            EditedMediaItemSequence.withVideoFrom(listOf(edited))
        }
        val composition = Composition.Builder(sequence).build()

        val exportDir = File(context.filesDir, "subtitled_exports").apply { mkdirs() }
        val tmpOut = File(exportDir, "subbed_${System.currentTimeMillis()}.mp4")
        try {
            runTransformerExport(context, composition, tmpOut, onProgress)
            if (!tmpOut.exists() || tmpOut.length() == 0L) {
                error("Rendered MP4 file was empty.")
            }
            return VideoMetadataHelper.saveVideoToGallery(context, tmpOut, outputTitle)
        } finally {
            tmpOut.delete()
        }
    }

    fun parseSrt(srtText: String): List<SubtitleCue> {
        val blocks = srtText.replace("\r\n", "\n").trim().split(Regex("\n\\s*\n"))
        val cues = mutableListOf<SubtitleCue>()
        val timeRegex = Regex("(\\d{2}:\\d{2}:\\d{2}[,\\.]\\d{3})\\s*-->\\s*(\\d{2}:\\d{2}:\\d{2}[,\\.]\\d{3})")

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.size < 2) continue
            val timeLineIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeLineIdx < 0) continue
            val match = timeRegex.find(lines[timeLineIdx]) ?: continue
            val startUs = parseSrtTimeToUs(match.groupValues[1])
            val endUs = parseSrtTimeToUs(match.groupValues[2])
            val text = lines.drop(timeLineIdx + 1).joinToString("\n").trim()
            if (text.isNotBlank() && endUs > startUs) {
                cues.add(SubtitleCue(startUs, endUs, text))
            }
        }
        return cues
    }

    private fun parseSrtTimeToUs(ts: String): Long {
        val norm = ts.replace(',', '.')
        val parts = norm.split(':', '.')
        if (parts.size != 4) return 0L
        val h = parts[0].toLongOrNull() ?: 0L
        val m = parts[1].toLongOrNull() ?: 0L
        val s = parts[2].toLongOrNull() ?: 0L
        val ms = parts[3].toLongOrNull() ?: 0L
        return ((h * 3600L + m * 60L + s) * 1000L + ms) * 1000L
    }

    suspend fun saveThumbnailBitmapToGallery(
        context: Context,
        bitmap: Bitmap,
        title: String,
    ): Uri = withContext(Dispatchers.IO) {
        val safeName = title.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "cover" }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "${safeName}_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/RecapStudio")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create MediaStore image entry.")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            } ?: error("Failed writing thumbnail image.")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                    null,
                    null
                )
            }
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private suspend fun runTransformerExport(
        context: Context,
        composition: Composition,
        outputFile: File,
        onProgress: (Int) -> Unit,
    ) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<Unit> { cont ->
            val progressHolder = ProgressHolder()
            var finished = false
            var poller: Runnable? = null

            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finished = true
                    poller?.let { mainHandler.removeCallbacks(it) }
                    onProgress(100)
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    finished = true
                    poller?.let { mainHandler.removeCallbacks(it) }
                    if (cont.isActive) cont.resumeWithException(exportException)
                }
            }

            val transformer = Transformer.Builder(context).addListener(listener).build()
            cont.invokeOnCancellation {
                finished = true
                poller?.let { mainHandler.removeCallbacks(it) }
                mainHandler.post { runCatching { transformer.cancel() } }
            }

            transformer.start(composition, outputFile.absolutePath)

            val runnable = object : Runnable {
                override fun run() {
                    if (finished || !cont.isActive) return
                    val state = transformer.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(progressHolder.progress.coerceIn(0, 99))
                    }
                    mainHandler.postDelayed(this, 300L)
                }
            }
            poller = runnable
            mainHandler.postDelayed(runnable, 300L)
        }
    }

    private fun drawSubtitleBitmap(
        text: String,
        typeface: Typeface,
        fontSizePx: Float,
        showBackdrop: Boolean,
    ): Bitmap {
        val canvasWidth = SUBTITLE_CANVAS_WIDTH
        val canvasHeight = SUBTITLE_CANVAS_HEIGHT
        val bitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT)

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = fontSizePx.coerceIn(24f, 68f)
            this.typeface = typeface
            val shadowRadius = if (showBackdrop) 4f else 7f
            setShadowLayer(shadowRadius, 0f, 2f, Color.argb(235, 0, 0, 0))
        }

        val maxTextWidth = (canvasWidth * 0.88f).toInt()
        val staticLayout = StaticLayout.Builder
            .obtain(text, 0, text.length, textPaint, maxTextWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(10f, 1.18f)
            .setIncludePad(true)
            .setMaxLines(3)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()

        val textHeight = staticLayout.height.toFloat()
        var maxLineWidth = 0f
        for (i in 0 until staticLayout.lineCount) {
            maxLineWidth = maxOf(maxLineWidth, staticLayout.getLineWidth(i))
        }

        val padX = 32f
        val padY = 20f
        val bottomMargin = 16f
        val boxWidth = (maxLineWidth + padX * 2).coerceAtMost(canvasWidth * 0.94f)
        val boxLeft = (canvasWidth - boxWidth) / 2f
        val boxBottom = canvasHeight - bottomMargin
        val boxTop = (boxBottom - textHeight - padY * 2).coerceAtLeast(8f)

        if (showBackdrop) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(190, 12, 12, 16)
            }
            canvas.drawRoundRect(
                RectF(boxLeft, boxTop, boxLeft + boxWidth, boxBottom),
                20f,
                20f,
                bgPaint
            )
        }

        canvas.save()
        canvas.translate((canvasWidth - maxTextWidth) / 2f, boxTop + padY)
        staticLayout.draw(canvas)
        canvas.restore()

        return bitmap
    }
}
