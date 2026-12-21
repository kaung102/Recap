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

data class EpisodeOutputItem(
    val partNumber: Int,
    val title: String,
    val uri: Uri,
    val startMs: Long,
    val endMs: Long,
    val sizeBytes: Long,
    val thumbnail: Bitmap?,
)

data class MediaTransferProgress(
    val percent: Int = 0,
    val writtenBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val elapsedMs: Long = 0L,
    val etaSec: Long = -1L,
    val activeIndex: Int = 0, // 1-based
    val totalItems: Int = 1,
    val activeLabel: String = "",
    val activeSubLabel: String = "",
    val itemProgressFraction: Float = 0f,
    val phase: String = "cut", // "cut" | "save" | "combine"
)

data class CombineOutputResult(
    val uri: Uri,
    val fileName: String,
    val clipCount: Int,
    val totalDurationMs: Long,
    val sizeBytes: Long,
    val tookSeconds: Long,
    val thumbnail: Bitmap?,
    val usedStreamCopy: Boolean,
)

@OptIn(UnstableApi::class)
object FastVideoTools {

    private val mainHandler = Handler(Looper.getMainLooper())
    private const val STREAM_COPY_BUFFER_BYTES = 1024 * 1024 // 1 MB buffer for high throughput

    /** Returns free bytes available on the app/device storage partition. */
    fun getAvailableStorageBytes(context: Context): Long = runCatching {
        val stat = android.os.StatFs(Environment.getDataDirectory().path)
        stat.availableBlocksLong * stat.blockSizeLong
    }.getOrDefault(0L)

    /**
     * Checks whether two MediaFormat objects are compatible for lossless stream-copy concatenation.
     */
    fun areFormatsStreamCopyCompatible(a: MediaFormat, b: MediaFormat): Boolean {
        val mimeA = a.getString(MediaFormat.KEY_MIME).orEmpty()
        val mimeB = b.getString(MediaFormat.KEY_MIME).orEmpty()
        if (mimeA != mimeB || mimeA.isEmpty()) return false
        return if (mimeA.startsWith("video/")) {
            val wA = if (a.containsKey(MediaFormat.KEY_WIDTH)) a.getInteger(MediaFormat.KEY_WIDTH) else -1
            val wB = if (b.containsKey(MediaFormat.KEY_WIDTH)) b.getInteger(MediaFormat.KEY_WIDTH) else -1
            val hA = if (a.containsKey(MediaFormat.KEY_HEIGHT)) a.getInteger(MediaFormat.KEY_HEIGHT) else -1
            val hB = if (b.containsKey(MediaFormat.KEY_HEIGHT)) b.getInteger(MediaFormat.KEY_HEIGHT) else -1
            wA == wB && hA == hB
        } else if (mimeA.startsWith("audio/")) {
            val srA = if (a.containsKey(MediaFormat.KEY_SAMPLE_RATE)) a.getInteger(MediaFormat.KEY_SAMPLE_RATE) else -1
            val srB = if (b.containsKey(MediaFormat.KEY_SAMPLE_RATE)) b.getInteger(MediaFormat.KEY_SAMPLE_RATE) else -1
            val chA = if (a.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) a.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else -1
            val chB = if (b.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) b.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else -1
            srA == srB && chA == chB
        } else {
            false
        }
    }

    /**
     * Episode Maker: Splits [sourceUri] into [rangesMs] episodes using fast MediaExtractor + MediaMuxer
     * stream-copying (no re-encoding, ~70–150 MB/s), reporting live MB/speed/ETA telemetry,
     * and saving each episode into Movies/RecapStudio.
     */
    suspend fun splitVideoIntoEpisodes(
        context: Context,
        sourceUri: Uri,
        baseTitle: String,
        sourceSizeBytes: Long,
        rangesMs: List<Pair<Long, Long>>,
        onProgress: (MediaTransferProgress) -> Unit,
    ): List<EpisodeOutputItem> = withContext(Dispatchers.IO) {
        val savedItems = mutableListOf<EpisodeOutputItem>()
        val safeTitle = baseTitle
            .replace(Regex("[^a-zA-Z0-9_\\-\\u1000-\\u109F]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "Episode" }
        val tmpDir = File(context.cacheDir, "ep_maker_${System.currentTimeMillis()}").apply { mkdirs() }
        val totalDurationMs = rangesMs.sumOf { (s, e) -> (e - s).coerceAtLeast(1L) }.coerceAtLeast(1L)
        val estimatedTotalBytes = sourceSizeBytes.coerceAtLeast(1024L * 1024L)
        val startWallMs = System.currentTimeMillis()
        var completedBytesBeforePart = 0L
        val retriever = MediaMetadataRetriever()
        val canReadThumbs = runCatching { retriever.setDataSource(context, sourceUri) }.isSuccess

        try {
            rangesMs.forEachIndexed { idx, (startMs, endMs) ->
                currentCoroutineContext().ensureActive()
                val partDurationMs = (endMs - startMs).coerceAtLeast(1L)
                val partEstimatedBytes = ((partDurationMs.toDouble() / totalDurationMs.toDouble()) * estimatedTotalBytes).toLong()
                    .coerceAtLeast(1L)
                val partLabel = "${VideoMetadataHelper.formatDuration(startMs)} – ${VideoMetadataHelper.formatDuration(endMs)}"
                val partTitle = "${safeTitle}_Part${idx + 1}"
                val partFile = File(tmpDir, "$partTitle.mp4")

                val partBytesWritten = remuxSegment(
                    context = context,
                    sourceUri = sourceUri,
                    startUs = startMs * 1000L,
                    endUs = endMs * 1000L,
                    outFile = partFile,
                ) { partFrac, writtenInPart ->
                    val elapsedMs = (System.currentTimeMillis() - startWallMs).coerceAtLeast(1L)
                    val totalWritten = (completedBytesBeforePart + writtenInPart).coerceAtMost(estimatedTotalBytes)
                    val speed = ((totalWritten.toDouble() / elapsedMs.toDouble()) * 1000.0).toLong()
                    val overallFrac = ((completedBytesBeforePart + (partFrac * partEstimatedBytes).toLong()).toFloat() /
                        estimatedTotalBytes.toFloat()).coerceIn(0f, 0.99f)
                    val remainingBytes = (estimatedTotalBytes - totalWritten).coerceAtLeast(0L)
                    val etaSec = if (speed > 0L) (remainingBytes / speed).coerceAtLeast(0L) else -1L
                    onProgress(
                        MediaTransferProgress(
                            percent = (overallFrac * 100f).toInt().coerceIn(0, 99),
                            writtenBytes = totalWritten,
                            totalBytes = estimatedTotalBytes,
                            speedBytesPerSec = speed,
                            elapsedMs = elapsedMs,
                            etaSec = etaSec,
                            activeIndex = idx + 1,
                            totalItems = rangesMs.size,
                            activeLabel = "Part ${idx + 1} of ${rangesMs.size}",
                            activeSubLabel = partLabel,
                            itemProgressFraction = partFrac.coerceIn(0f, 1f),
                            phase = "cut",
                        )
                    )
                }

                val elapsedSave = (System.currentTimeMillis() - startWallMs).coerceAtLeast(1L)
                onProgress(
                    MediaTransferProgress(
                        percent = (((completedBytesBeforePart + partEstimatedBytes).toFloat() / estimatedTotalBytes.toFloat()) * 100f)
                            .toInt().coerceIn(0, 99),
                        writtenBytes = (completedBytesBeforePart + partBytesWritten).coerceAtMost(estimatedTotalBytes),
                        totalBytes = estimatedTotalBytes,
                        speedBytesPerSec = ((completedBytesBeforePart + partBytesWritten).toDouble() / elapsedSave * 1000.0).toLong(),
                        elapsedMs = elapsedSave,
                        etaSec = if (idx == rangesMs.lastIndex) 0L else -1L,
                        activeIndex = idx + 1,
                        totalItems = rangesMs.size,
                        activeLabel = "Part ${idx + 1} of ${rangesMs.size}",
                        activeSubLabel = partLabel,
                        itemProgressFraction = 1f,
                        phase = "save",
                    )
                )

                val galleryUri = VideoMetadataHelper.saveVideoToGallery(
                    context = context,
                    videoFile = partFile,
                    displayTitle = partTitle,
                )
                val finalSize = partFile.length().coerceAtLeast(partBytesWritten)
                val thumb = if (canReadThumbs) {
                    runCatching {
                        val sampleUs = (startMs + minOf(3000L, partDurationMs / 3L)) * 1000L
                        retriever.getFrameAtTime(sampleUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }.getOrNull()
                } else null

                savedItems.add(
                    EpisodeOutputItem(
                        partNumber = idx + 1,
                        title = "Part ${idx + 1}",
                        uri = galleryUri,
                        startMs = startMs,
                        endMs = endMs,
                        sizeBytes = finalSize,
                        thumbnail = thumb,
                    )
                )
                completedBytesBeforePart += partEstimatedBytes
                partFile.delete()
            }
            val finalElapsed = (System.currentTimeMillis() - startWallMs).coerceAtLeast(1L)
            val totalWrittenActual = savedItems.sumOf { it.sizeBytes }
            onProgress(
                MediaTransferProgress(
                    percent = 100,
                    writtenBytes = totalWrittenActual,
                    totalBytes = totalWrittenActual.coerceAtLeast(1L),
                    speedBytesPerSec = ((totalWrittenActual.toDouble() / finalElapsed) * 1000.0).toLong(),
                    elapsedMs = finalElapsed,
                    etaSec = 0L,
                    activeIndex = rangesMs.size,
                    totalItems = rangesMs.size,
                    activeLabel = "Part ${rangesMs.size} of ${rangesMs.size}",
                    activeSubLabel = "",
                    itemProgressFraction = 1f,
                    phase = "save",
                )
            )
            savedItems
        } finally {
            runCatching { retriever.release() }
            tmpDir.deleteRecursively()
        }
    }

    private suspend fun remuxSegment(
        context: Context,
        sourceUri: Uri,
        startUs: Long,
        endUs: Long,
        outFile: File,
        onPartProgress: (fraction: Float, writtenBytes: Long) -> Unit,
    ): Long {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        var bytesWritten = 0L
        val segDurationUs = (endUs - startUs).coerceAtLeast(1L)
        var lastEmitMs = 0L

        try {
            extractor.setDataSource(context, sourceUri, null)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackMap = mutableMapOf<Int, Int>()
            var maxBufSize = STREAM_COPY_BUFFER_BYTES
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
                    bytesWritten += size

                    val now = System.currentTimeMillis()
                    if (now - lastEmitMs >= 100L) {
                        lastEmitMs = now
                        val frac = ((pts - startUs).toFloat() / segDurationUs.toFloat()).coerceIn(0f, 1f)
                        onPartProgress(frac, bytesWritten)
                    }
                }
                extractor.advance()
            }
            onPartProgress(1f, bytesWritten)
            return bytesWritten
        } finally {
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Combine Clips: Fast lossless stream-copy concatenation via MediaExtractor + MediaMuxer
     * (zero re-encoding, ~70–150 MB/s when clips share compatible codecs/dimensions/audio format).
     * Automatically falls back to Media3 Transformer if clips have mismatched formats.
     */
    suspend fun combineVideos(
        context: Context,
        clips: List<VideoProbeResult>,
        outputTitle: String,
        onProgress: (MediaTransferProgress) -> Unit,
    ): CombineOutputResult = withContext(Dispatchers.IO) {
        if (clips.size < 2) error("Select at least 2 videos to combine.")
        val cleanTitle = outputTitle
            .replace(Regex("[^a-zA-Z0-9_\\-\\u1000-\\u109F ]"), "_")
            .trim()
            .ifBlank { "Combined_${System.currentTimeMillis() % 10000}" }
        val totalDurationMs = clips.sumOf { it.durationMs.coerceAtLeast(0L) }
        val estimatedTotalBytes = clips.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }.coerceAtLeast(1024L * 1024L)
        val startWallMs = System.currentTimeMillis()

        val tmpOut = File(context.cacheDir, "combined_${System.currentTimeMillis()}.mp4")
        var usedStreamCopy = false
        try {
            val canStreamCopy = try {
                combineViaStreamCopy(
                    context = context,
                    clips = clips,
                    outFile = tmpOut,
                    totalDurationMs = totalDurationMs,
                    estimatedTotalBytes = estimatedTotalBytes,
                    startWallMs = startWallMs,
                    onProgress = onProgress,
                )
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Exception) {
                false
            }

            if (canStreamCopy && tmpOut.exists() && tmpOut.length() > 1024L) {
                usedStreamCopy = true
            } else {
                // Fallback: clips have mismatched codecs/resolutions/audio parameters -> re-encode with Transformer
                if (tmpOut.exists()) tmpOut.delete()
                val items = clips.map { clip ->
                    EditedMediaItem.Builder(MediaItem.fromUri(clip.uri)).build()
                }
                val sequence = EditedMediaItemSequence.withAudioAndVideoFrom(items)
                val composition = Composition.Builder(sequence).build()
                runTransformerExport(context, composition, tmpOut) { pct ->
                    val elapsedMs = (System.currentTimeMillis() - startWallMs).coerceAtLeast(1L)
                    val estWritten = (estimatedTotalBytes * (pct / 100.0)).toLong()
                    val speed = ((estWritten.toDouble() / elapsedMs) * 1000.0).toLong()
                    val etaSec = if (pct > 2 && speed > 0L) {
                        ((estimatedTotalBytes - estWritten).coerceAtLeast(0L) / speed)
                    } else -1L
                    onProgress(
                        MediaTransferProgress(
                            percent = pct.coerceIn(0, 99),
                            writtenBytes = estWritten,
                            totalBytes = estimatedTotalBytes,
                            speedBytesPerSec = speed,
                            elapsedMs = elapsedMs,
                            etaSec = etaSec,
                            activeIndex = ((pct / 100f) * clips.size).toInt().coerceIn(0, clips.lastIndex) + 1,
                            totalItems = clips.size,
                            activeLabel = "Clip ${((pct / 100f) * clips.size).toInt().coerceIn(0, clips.lastIndex) + 1} of ${clips.size}",
                            activeSubLabel = clips.first().displayName,
                            itemProgressFraction = (pct / 100f).coerceIn(0f, 1f),
                            phase = "combine",
                        )
                    )
                }
            }

            val finalSize = tmpOut.length().coerceAtLeast(0L)
            val savedUri = VideoMetadataHelper.saveVideoToGallery(context, tmpOut, cleanTitle)
            val tookSeconds = ((System.currentTimeMillis() - startWallMs) / 1000L).coerceAtLeast(1L)
            val fileName = if (cleanTitle.endsWith(".mp4", ignoreCase = true)) cleanTitle else "$cleanTitle.mp4"

            onProgress(
                MediaTransferProgress(
                    percent = 100,
                    writtenBytes = finalSize,
                    totalBytes = finalSize.coerceAtLeast(1L),
                    speedBytesPerSec = ((finalSize.toDouble() / (tookSeconds * 1000.0)) * 1000.0).toLong(),
                    elapsedMs = System.currentTimeMillis() - startWallMs,
                    etaSec = 0L,
                    activeIndex = clips.size,
                    totalItems = clips.size,
                    activeLabel = "Clip ${clips.size} of ${clips.size}",
                    activeSubLabel = fileName,
                    itemProgressFraction = 1f,
                    phase = "combine",
                )
            )

            CombineOutputResult(
                uri = savedUri,
                fileName = fileName,
                clipCount = clips.size,
                totalDurationMs = totalDurationMs,
                sizeBytes = finalSize,
                tookSeconds = tookSeconds,
                thumbnail = clips.firstOrNull()?.previewThumbnail,
                usedStreamCopy = usedStreamCopy,
            )
        } finally {
            tmpOut.delete()
        }
    }

    /**
     * Concatenates compatible MP4 clips directly by copying encoded samples with monotonic per-track PTS offsets.
     * Returns `false` cleanly (before corrupting anything) if any clip has an incompatible format.
     */
    private suspend fun combineViaStreamCopy(
        context: Context,
        clips: List<VideoProbeResult>,
        outFile: File,
        totalDurationMs: Long,
        estimatedTotalBytes: Long,
        startWallMs: Long,
        onProgress: (MediaTransferProgress) -> Unit,
    ): Boolean {
        // Step 1: Verify track compatibility across all clips before writing
        var refVideoFmt: MediaFormat? = null
        var refAudioFmt: MediaFormat? = null
        var maxBufSize = STREAM_COPY_BUFFER_BYTES
        var rotation = 0

        for (i in clips.indices) {
            currentCoroutineContext().ensureActive()
            val ex = MediaExtractor()
            try {
                ex.setDataSource(context, clips[i].uri, null)
                var vFmt: MediaFormat? = null
                var aFmt: MediaFormat? = null
                for (t in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(t)
                    val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/") && vFmt == null) vFmt = f
                    else if (mime.startsWith("audio/") && aFmt == null) aFmt = f
                    if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufSize = maxOf(maxBufSize, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
                if (vFmt == null) return false
                if (i == 0) {
                    refVideoFmt = vFmt
                    refAudioFmt = aFmt
                    val retriever = MediaMetadataRetriever()
                    runCatching {
                        retriever.setDataSource(context, clips[i].uri)
                        rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    }.also { runCatching { retriever.release() } }
                } else {
                    if (!areFormatsStreamCopyCompatible(refVideoFmt!!, vFmt)) return false
                    if ((refAudioFmt == null) != (aFmt == null)) return false
                    if (refAudioFmt != null && aFmt != null && !areFormatsStreamCopyCompatible(refAudioFmt, aFmt)) {
                        return false
                    }
                }
            } finally {
                runCatching { ex.release() }
            }
        }

        if (refVideoFmt == null) return false

        // Step 2: Stream-copy all clips sequentially with monotonic PTS offsets
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            val outVideoTrack = muxer.addTrack(refVideoFmt)
            val outAudioTrack = refAudioFmt?.let { muxer.addTrack(it) } ?: -1
            if (rotation != 0) muxer.setOrientationHint(rotation)
            muxer.start()
            started = true

            val buffer = ByteBuffer.allocate(maxBufSize)
            val info = MediaCodec.BufferInfo()
            var videoOffsetUs = 0L
            var audioOffsetUs = 0L
            var totalBytesWritten = 0L
            var completedDurationMs = 0L
            var lastEmitMs = 0L

            clips.forEachIndexed { clipIdx, clip ->
                currentCoroutineContext().ensureActive()
                val ex = MediaExtractor()
                var clipMaxVideoPts = 0L
                var clipMaxAudioPts = 0L
                var clipMinVideoPts = -1L
                var clipMinAudioPts = -1L
                val clipDurUs = (clip.durationMs * 1000L).coerceAtLeast(1L)

                try {
                    ex.setDataSource(context, clip.uri, null)
                    var inVideoTrack = -1
                    var inAudioTrack = -1
                    for (t in 0 until ex.trackCount) {
                        val mime = ex.getTrackFormat(t).getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("video/") && inVideoTrack < 0) inVideoTrack = t
                        else if (mime.startsWith("audio/") && inAudioTrack < 0 && outAudioTrack >= 0) inAudioTrack = t
                    }
                    if (inVideoTrack < 0) return false
                    ex.selectTrack(inVideoTrack)
                    if (inAudioTrack >= 0) ex.selectTrack(inAudioTrack)

                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val trackIdx = ex.sampleTrackIndex
                        if (trackIdx < 0) break
                        val size = ex.readSampleData(buffer, 0)
                        if (size < 0) break
                        val rawPts = ex.sampleTime.coerceAtLeast(0L)
                        val isVideo = trackIdx == inVideoTrack
                        val outTrack = if (isVideo) outVideoTrack else outAudioTrack
                        if (outTrack >= 0) {
                            val relPts = if (isVideo) {
                                if (clipMinVideoPts < 0L) clipMinVideoPts = rawPts
                                val r = (rawPts - clipMinVideoPts).coerceAtLeast(0L)
                                if (r > clipMaxVideoPts) clipMaxVideoPts = r
                                r
                            } else {
                                if (clipMinAudioPts < 0L) clipMinAudioPts = rawPts
                                val r = (rawPts - clipMinAudioPts).coerceAtLeast(0L)
                                if (r > clipMaxAudioPts) clipMaxAudioPts = r
                                r
                            }
                            info.offset = 0
                            info.size = size
                            info.presentationTimeUs = (if (isVideo) videoOffsetUs else audioOffsetUs) + relPts
                            info.flags = ex.sampleFlags
                            muxer.writeSampleData(outTrack, buffer, info)
                            totalBytesWritten += size

                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 100L) {
                                lastEmitMs = now
                                val elapsedMs = (now - startWallMs).coerceAtLeast(1L)
                                val clipFrac = (relPts.toFloat() / clipDurUs.toFloat()).coerceIn(0f, 1f)
                                val overallFrac = if (totalDurationMs > 0L) {
                                    ((completedDurationMs + (clipFrac * clip.durationMs)) / totalDurationMs.toFloat()).coerceIn(0f, 0.99f)
                                } else {
                                    (totalBytesWritten.toFloat() / estimatedTotalBytes.toFloat()).coerceIn(0f, 0.99f)
                                }
                                val speed = ((totalBytesWritten.toDouble() / elapsedMs) * 1000.0).toLong()
                                val remainingBytes = (estimatedTotalBytes - totalBytesWritten).coerceAtLeast(0L)
                                val etaSec = if (speed > 0L) (remainingBytes / speed).coerceAtLeast(0L) else -1L
                                onProgress(
                                    MediaTransferProgress(
                                        percent = (overallFrac * 100f).toInt().coerceIn(0, 99),
                                        writtenBytes = totalBytesWritten,
                                        totalBytes = estimatedTotalBytes,
                                        speedBytesPerSec = speed,
                                        elapsedMs = elapsedMs,
                                        etaSec = etaSec,
                                        activeIndex = clipIdx + 1,
                                        totalItems = clips.size,
                                        activeLabel = "Clip ${clipIdx + 1} of ${clips.size}",
                                        activeSubLabel = clip.displayName,
                                        itemProgressFraction = clipFrac,
                                        phase = "combine",
                                    )
                                )
                            }
                        }
                        ex.advance()
                    }
                } finally {
                    runCatching { ex.release() }
                }

                // Advance both tracks together by the max duration of this clip to prevent drift
                val advanceUs = maxOf(clipMaxVideoPts + 33_333L, clipMaxAudioPts + 23_220L, clipDurUs)
                videoOffsetUs += advanceUs
                audioOffsetUs += advanceUs
                completedDurationMs += clip.durationMs.coerceAtLeast(0L)
            }
            return true
        } finally {
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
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
