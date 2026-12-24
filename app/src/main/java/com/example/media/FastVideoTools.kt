package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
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
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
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
    val engineLabel: String = if (usedStreamCopy) "FFmpeg Native C" else "Media3 Re-encode",
)

@OptIn(UnstableApi::class)
object FastVideoTools {

    private val mainHandler = Handler(Looper.getMainLooper())
    private const val STREAM_COPY_BUFFER_BYTES = 4 * 1024 * 1024 // 4 MB direct buffer for high throughput
    private const val PROGRESS_CHECK_MASK = 255 // Check wall clock every 256 samples
    private const val CANCEL_CHECK_MASK = 511 // Check coroutine cancellation every 512 samples
    private const val MAX_KEEP_OPEN_CLIPS = 16

    private fun createPendingVideoEntry(
        context: Context,
        displayTitle: String,
    ): Uri {
        val safeName = displayTitle
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .trim('_')
            .take(48)
            .ifBlank { "recap" }
        val fileName = "${safeName}_${System.currentTimeMillis()}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/RecapStudio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        return context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create MediaStore entry for exported video.")
    }

    private fun finalizePendingVideoEntry(context: Context, uri: Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val updateValues = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            context.contentResolver.update(uri, updateValues, null, null)
        }
    }

    private fun deletePendingVideoEntryQuietly(context: Context, uri: Uri?) {
        if (uri != null) {
            runCatching { context.contentResolver.delete(uri, null, null) }
        }
    }

    private fun openExtractorWithFd(
        context: Context,
        uri: Uri,
    ): Pair<MediaExtractor, ParcelFileDescriptor?> {
        val extractor = MediaExtractor()
        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        if (pfd != null) {
            val ok = runCatching { extractor.setDataSource(pfd.fileDescriptor) }.isSuccess
            if (ok) return extractor to pfd
            runCatching { pfd.close() }
        }
        extractor.setDataSource(context, uri, null)
        return extractor to null
    }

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
     * stream-copying directly into MediaStore on API 26+ (no re-encoding and no duplicate 1.6GB copy),
     * reporting live MB/speed/ETA telemetry.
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

        var retriever: MediaMetadataRetriever? = null
        var thumbPfd: ParcelFileDescriptor? = null
        var canReadThumbs: Boolean? = null
        var sourceRotation: Int? = null
        fun ensureRetriever(): Boolean {
            canReadThumbs?.let { return it }
            val r = MediaMetadataRetriever()
            val pfd = runCatching { context.contentResolver.openFileDescriptor(sourceUri, "r") }.getOrNull()
            val ok = runCatching {
                if (pfd != null) {
                    r.setDataSource(pfd.fileDescriptor)
                } else {
                    r.setDataSource(context, sourceUri)
                }
            }.isSuccess
            if (ok) {
                retriever = r
                thumbPfd = pfd
                sourceRotation = runCatching {
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
                }.getOrNull()
            } else {
                runCatching { r.release() }
                runCatching { pfd?.close() }
            }
            canReadThumbs = ok
            return ok
        }

        try {
            rangesMs.forEachIndexed { idx, (startMs, endMs) ->
                currentCoroutineContext().ensureActive()
                val partDurationMs = (endMs - startMs).coerceAtLeast(1L)
                val partEstimatedBytes = ((partDurationMs.toDouble() / totalDurationMs.toDouble()) * estimatedTotalBytes).toLong()
                    .coerceAtLeast(1L)
                val partLabel = "${VideoMetadataHelper.formatDuration(startMs)} – ${VideoMetadataHelper.formatDuration(endMs)}"
                val partTitle = "${safeTitle}_Part${idx + 1}"

                val emitCutProgress: (Float, Long) -> Unit = { partFrac, writtenInPart ->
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

                var galleryUri: Uri? = null
                var partBytesWritten = 0L
                var wroteDirectly = false

                // Primary engine: Native C FFmpeg stream-copy straight to MediaStore (zero re-encode, zero extra copy)
                val ffPendingUri = runCatching { createPendingVideoEntry(context, partTitle) }.getOrNull()
                if (ffPendingUri != null) {
                    try {
                        val ffBytes = FfmpegNativeTools.splitSegmentToUri(
                            context = context,
                            sourceUri = sourceUri,
                            outputUri = ffPendingUri,
                            startMs = startMs,
                            endMs = endMs,
                            onProgress = emitCutProgress,
                        )
                        if (ffBytes > 1024L) {
                            finalizePendingVideoEntry(context, ffPendingUri)
                            galleryUri = ffPendingUri
                            partBytesWritten = ffBytes
                            wroteDirectly = true
                        } else {
                            deletePendingVideoEntryQuietly(context, ffPendingUri)
                        }
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        deletePendingVideoEntryQuietly(context, ffPendingUri)
                        throw ce
                    } catch (_: Throwable) {
                        deletePendingVideoEntryQuietly(context, ffPendingUri)
                    }
                }

                // Fallback #1 (API 26+): Optimized direct-fd MediaExtractor + MediaMuxer stream-copy
                if (!wroteDirectly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ensureRetriever()
                    val pendingUri = runCatching { createPendingVideoEntry(context, partTitle) }.getOrNull()
                    if (pendingUri != null) {
                        val outPfd = runCatching {
                            context.contentResolver.openFileDescriptor(pendingUri, "rw")
                        }.getOrNull()
                        if (outPfd != null) {
                            try {
                                outPfd.use { pfd ->
                                    partBytesWritten = remuxSegment(
                                        context = context,
                                        sourceUri = sourceUri,
                                        startUs = startMs * 1000L,
                                        endUs = endMs * 1000L,
                                        rotationHint = sourceRotation,
                                        outFile = null,
                                        outFd = pfd.fileDescriptor,
                                        onPartProgress = emitCutProgress,
                                    )
                                }
                                finalizePendingVideoEntry(context, pendingUri)
                                galleryUri = pendingUri
                                wroteDirectly = true
                            } catch (ce: kotlinx.coroutines.CancellationException) {
                                deletePendingVideoEntryQuietly(context, pendingUri)
                                throw ce
                            } catch (_: Exception) {
                                deletePendingVideoEntryQuietly(context, pendingUri)
                            }
                        } else {
                            deletePendingVideoEntryQuietly(context, pendingUri)
                        }
                    }
                }

                val finalUri: Uri
                val finalSize: Long
                if (wroteDirectly && galleryUri != null) {
                    finalUri = galleryUri
                    finalSize = partBytesWritten
                } else {
                    val partFile = File(tmpDir, "$partTitle.mp4")
                    partBytesWritten = remuxSegment(
                        context = context,
                        sourceUri = sourceUri,
                        startUs = startMs * 1000L,
                        endUs = endMs * 1000L,
                        rotationHint = sourceRotation,
                        outFile = partFile,
                        outFd = null,
                        onPartProgress = emitCutProgress,
                    )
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
                    finalUri = VideoMetadataHelper.saveVideoToGallery(
                        context = context,
                        videoFile = partFile,
                        displayTitle = partTitle,
                    )
                    finalSize = partFile.length().coerceAtLeast(partBytesWritten)
                    partFile.delete()
                }

                savedItems.add(
                    EpisodeOutputItem(
                        partNumber = idx + 1,
                        title = "Part ${idx + 1}",
                        uri = finalUri,
                        startMs = startMs,
                        endMs = endMs,
                        sizeBytes = finalSize,
                        thumbnail = null,
                    )
                )
                completedBytesBeforePart += partEstimatedBytes
            }
            // Grab thumbnails only after all parts finish writing so flash I/O stays 100% dedicated to copying
            val finalItems = if (savedItems.size <= 16 && ensureRetriever()) {
                val r = retriever
                savedItems.map { item ->
                    val partDur = (item.endMs - item.startMs).coerceAtLeast(1L)
                    val thumb = runCatching {
                        val sampleUs = (item.startMs + minOf(3000L, partDur / 3L)) * 1000L
                        r?.getFrameAtTime(sampleUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }.getOrNull()
                    item.copy(thumbnail = thumb)
                }
            } else savedItems
            val finalElapsed = (System.currentTimeMillis() - startWallMs).coerceAtLeast(1L)
            val totalWrittenActual = finalItems.sumOf { it.sizeBytes }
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
            finalItems
        } finally {
            runCatching { retriever?.release() }
            runCatching { thumbPfd?.close() }
            tmpDir.deleteRecursively()
        }
    }

    private suspend fun remuxSegment(
        context: Context,
        sourceUri: Uri,
        startUs: Long,
        endUs: Long,
        rotationHint: Int?,
        outFile: File?,
        outFd: java.io.FileDescriptor?,
        onPartProgress: (fraction: Float, writtenBytes: Long) -> Unit,
    ): Long {
        val (extractor, inputPfd) = openExtractorWithFd(context, sourceUri)
        var muxer: MediaMuxer? = null
        var started = false
        var bytesWritten = 0L
        val segDurationUs = (endUs - startUs).coerceAtLeast(1L)
        val minStartUs = startUs - 500_000L
        var lastEmitMs = 0L

        try {
            muxer = if (outFd != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                MediaMuxer(outFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            } else {
                MediaMuxer(requireNotNull(outFile).absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            }

            val trackCount = extractor.trackCount
            val trackMap = IntArray(trackCount) { -1 }
            var selectedTrackCount = 0
            var maxBufSize = STREAM_COPY_BUFFER_BYTES
            var hasVideo = false

            for (i in 0 until trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    if (mime.startsWith("video/")) hasVideo = true
                    if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufSize = maxOf(maxBufSize, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                    trackMap[i] = muxer.addTrack(fmt)
                    extractor.selectTrack(i)
                    selectedTrackCount++
                }
            }

            if (selectedTrackCount == 0) error("No valid audio/video tracks found in file.")
            if (hasVideo && rotationHint != null && rotationHint != 0) {
                muxer.setOrientationHint(rotationHint)
            }

            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            muxer.start()
            started = true

            val buffer = ByteBuffer.allocateDirect(maxBufSize)
            val info = MediaCodec.BufferInfo()
            val minPtsPerTrack = LongArray(trackCount)
            val hasMinPts = BooleanArray(trackCount)
            var sampleCount = 0
            val ctx = currentCoroutineContext()

            while (true) {
                if ((sampleCount and CANCEL_CHECK_MASK) == 0) {
                    ctx.ensureActive()
                }
                val trackIndex = extractor.sampleTrackIndex
                if (trackIndex < 0) break

                val pts = extractor.sampleTime
                if (pts > endUs) break

                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break

                val outTrack = if (trackIndex < trackCount) trackMap[trackIndex] else -1
                if (outTrack >= 0 && pts >= minStartUs) {
                    if (!hasMinPts[trackIndex]) {
                        hasMinPts[trackIndex] = true
                        minPtsPerTrack[trackIndex] = pts
                    }
                    val relPts = pts - minPtsPerTrack[trackIndex]
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = if (relPts >= 0L) relPts else 0L
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(outTrack, buffer, info)
                    bytesWritten += size

                    if ((sampleCount and PROGRESS_CHECK_MASK) == 0) {
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 120L) {
                            lastEmitMs = now
                            val frac = ((pts - startUs).toFloat() / segDurationUs.toFloat()).coerceIn(0f, 1f)
                            onPartProgress(frac, bytesWritten)
                        }
                    }
                }
                sampleCount++
                extractor.advance()
            }
            onPartProgress(1f, bytesWritten)
            return bytesWritten
        } finally {
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            runCatching { inputPfd?.close() }
        }
    }

    /**
     * Combine Clips: Fast lossless stream-copy concatenation via MediaExtractor + MediaMuxer
     * directly into MediaStore on API 26+ (zero re-encoding and zero duplicate copy when clips
     * share compatible codecs/dimensions/audio format).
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

        var directPendingUri: Uri? = null
        var directBytesWritten = 0L
        var usedStreamCopy = false
        var engineLabel = "Media3 Re-encode"
        val tmpOut = File(context.cacheDir, "combined_${System.currentTimeMillis()}.mp4")

        try {
            val streamCopyCompatible = areClipsStreamCopyCompatible(context, clips)

            // Primary engine: Native C FFmpeg concat demuxer straight to MediaStore (zero re-encode, zero extra copy)
            if (streamCopyCompatible) {
                val ffPendingUri = runCatching { createPendingVideoEntry(context, cleanTitle) }.getOrNull()
                if (ffPendingUri != null) {
                    try {
                        val ffBytes = FfmpegNativeTools.combineToUri(
                            context = context,
                            clips = clips,
                            outputUri = ffPendingUri,
                            totalDurationMs = totalDurationMs,
                        ) { overallFrac, writtenBytes ->
                            val elapsedMs = (System.currentTimeMillis() - startWallMs).coerceAtLeast(1L)
                            val clampedBytes = writtenBytes.coerceAtMost(estimatedTotalBytes)
                            val speed = ((clampedBytes.toDouble() / elapsedMs.toDouble()) * 1000.0).toLong()
                            val remainingBytes = (estimatedTotalBytes - clampedBytes).coerceAtLeast(0L)
                            val etaSec = if (speed > 0L) (remainingBytes / speed).coerceAtLeast(0L) else -1L
                            val activeIdx = (overallFrac * clips.size).toInt().coerceIn(0, clips.lastIndex)
                            onProgress(
                                MediaTransferProgress(
                                    percent = (overallFrac * 100f).toInt().coerceIn(0, 99),
                                    writtenBytes = clampedBytes,
                                    totalBytes = estimatedTotalBytes,
                                    speedBytesPerSec = speed,
                                    elapsedMs = elapsedMs,
                                    etaSec = etaSec,
                                    activeIndex = activeIdx + 1,
                                    totalItems = clips.size,
                                    activeLabel = "Clip ${activeIdx + 1} of ${clips.size} • FFmpeg C",
                                    activeSubLabel = clips[activeIdx].displayName,
                                    itemProgressFraction = overallFrac.coerceIn(0f, 1f),
                                    phase = "combine",
                                )
                            )
                        }
                        if (ffBytes > 1024L) {
                            finalizePendingVideoEntry(context, ffPendingUri)
                            directPendingUri = ffPendingUri
                            directBytesWritten = ffBytes
                            usedStreamCopy = true
                            engineLabel = "FFmpeg Native C"
                        } else {
                            deletePendingVideoEntryQuietly(context, ffPendingUri)
                        }
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        deletePendingVideoEntryQuietly(context, ffPendingUri)
                        throw ce
                    } catch (_: Throwable) {
                        deletePendingVideoEntryQuietly(context, ffPendingUri)
                    }
                }
            }

            // Fallback #1 (API 26+): Optimized direct-fd MediaExtractor + MediaMuxer stream-copy
            if (!usedStreamCopy && streamCopyCompatible && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val pendingUri = runCatching { createPendingVideoEntry(context, cleanTitle) }.getOrNull()
                if (pendingUri != null) {
                    val outPfd = runCatching {
                        context.contentResolver.openFileDescriptor(pendingUri, "rw")
                    }.getOrNull()
                    if (outPfd != null) {
                        try {
                            val bytes = outPfd.use { pfd ->
                                combineViaStreamCopy(
                                    context = context,
                                    clips = clips,
                                    outFile = null,
                                    outFd = pfd.fileDescriptor,
                                    totalDurationMs = totalDurationMs,
                                    estimatedTotalBytes = estimatedTotalBytes,
                                    startWallMs = startWallMs,
                                    onProgress = onProgress,
                                )
                            }
                            if (bytes > 1024L) {
                                finalizePendingVideoEntry(context, pendingUri)
                                directPendingUri = pendingUri
                                directBytesWritten = bytes
                                usedStreamCopy = true
                                engineLabel = "Stream Copy"
                            } else {
                                deletePendingVideoEntryQuietly(context, pendingUri)
                            }
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            deletePendingVideoEntryQuietly(context, pendingUri)
                            throw ce
                        } catch (_: Exception) {
                            deletePendingVideoEntryQuietly(context, pendingUri)
                        }
                    } else {
                        deletePendingVideoEntryQuietly(context, pendingUri)
                    }
                }
            }

            val savedUri: Uri
            val finalSize: Long

            if (usedStreamCopy && directPendingUri != null) {
                savedUri = directPendingUri
                finalSize = directBytesWritten
            } else {
                // Pre-O fallback or direct-fd unavailable: try stream-copy to cache file first (only if compatible)
                val streamBytes = if (streamCopyCompatible) try {
                    combineViaStreamCopy(
                        context = context,
                        clips = clips,
                        outFile = tmpOut,
                        outFd = null,
                        totalDurationMs = totalDurationMs,
                        estimatedTotalBytes = estimatedTotalBytes,
                        startWallMs = startWallMs,
                        onProgress = onProgress,
                    )
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    -1L
                } else -1L

                if (streamBytes > 1024L && tmpOut.exists() && tmpOut.length() > 1024L) {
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

                finalSize = tmpOut.length().coerceAtLeast(0L)
                savedUri = VideoMetadataHelper.saveVideoToGallery(context, tmpOut, cleanTitle)
            }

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
                engineLabel = engineLabel,
            )
        } finally {
            tmpOut.delete()
        }
    }

    /**
     * Quick header-only check verifying all clips share compatible video/audio codecs, dimensions,
     * sample rate, and channel count before running zero-re-encode FFmpeg/MediaMuxer concatenation.
     */
    private suspend fun areClipsStreamCopyCompatible(
        context: Context,
        clips: List<VideoProbeResult>,
    ): Boolean {
        var refVideoFmt: MediaFormat? = null
        var refAudioFmt: MediaFormat? = null
        for (i in clips.indices) {
            currentCoroutineContext().ensureActive()
            val (ex, pfd) = try {
                openExtractorWithFd(context, clips[i].uri)
            } catch (_: Exception) {
                return false
            }
            try {
                var vFmt: MediaFormat? = null
                var aFmt: MediaFormat? = null
                for (t in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(t)
                    val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/") && vFmt == null) vFmt = f
                    else if (mime.startsWith("audio/") && aFmt == null) aFmt = f
                }
                if (vFmt == null) return false
                if (i == 0) {
                    refVideoFmt = vFmt
                    refAudioFmt = aFmt
                } else {
                    if (!areFormatsStreamCopyCompatible(refVideoFmt!!, vFmt)) return false
                    if ((refAudioFmt == null) != (aFmt == null)) return false
                    if (refAudioFmt != null && aFmt != null && !areFormatsStreamCopyCompatible(refAudioFmt, aFmt)) {
                        return false
                    }
                }
            } finally {
                runCatching { ex.release() }
                runCatching { pfd?.close() }
            }
        }
        return refVideoFmt != null
    }

    /**
     * Concatenates compatible MP4 clips directly by copying encoded samples with monotonic per-track PTS offsets.
     * Returns total bytes written (> 0) on success, or `-1L` cleanly if any clip has an incompatible format.
     */
    private suspend fun combineViaStreamCopy(
        context: Context,
        clips: List<VideoProbeResult>,
        outFile: File?,
        outFd: java.io.FileDescriptor?,
        totalDurationMs: Long,
        estimatedTotalBytes: Long,
        startWallMs: Long,
        onProgress: (MediaTransferProgress) -> Unit,
    ): Long {
        val keepHandlesOpen = clips.size <= MAX_KEEP_OPEN_CLIPS
        val openExtractors = ArrayList<MediaExtractor?>(clips.size)
        val openPfds = ArrayList<ParcelFileDescriptor?>(clips.size)
        val videoTracks = IntArray(clips.size) { -1 }
        val audioTracks = IntArray(clips.size) { -1 }

        var muxer: MediaMuxer? = null
        var started = false

        try {
            // Step 1: Verify track compatibility across all clips (opening each clip only once when <= 16 clips)
            var refVideoFmt: MediaFormat? = null
            var refAudioFmt: MediaFormat? = null
            var maxBufSize = STREAM_COPY_BUFFER_BYTES
            var rotation = 0

            for (i in clips.indices) {
                currentCoroutineContext().ensureActive()
                val (ex, pfd) = openExtractorWithFd(context, clips[i].uri)
                var kept = false
                try {
                    var vFmt: MediaFormat? = null
                    var aFmt: MediaFormat? = null
                    var vIdx = -1
                    var aIdx = -1
                    for (t in 0 until ex.trackCount) {
                        val f = ex.getTrackFormat(t)
                        val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("video/") && vFmt == null) {
                            vFmt = f
                            vIdx = t
                        } else if (mime.startsWith("audio/") && aFmt == null) {
                            aFmt = f
                            aIdx = t
                        }
                        if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            maxBufSize = maxOf(maxBufSize, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                        }
                    }
                    if (vFmt == null) return -1L
                    if (i == 0) {
                        refVideoFmt = vFmt
                        refAudioFmt = aFmt
                        val retriever = MediaMetadataRetriever()
                        runCatching {
                            if (pfd != null) {
                                retriever.setDataSource(pfd.fileDescriptor)
                            } else {
                                retriever.setDataSource(context, clips[i].uri)
                            }
                            rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                        }.also { runCatching { retriever.release() } }
                    } else {
                        if (!areFormatsStreamCopyCompatible(refVideoFmt!!, vFmt)) return -1L
                        if ((refAudioFmt == null) != (aFmt == null)) return -1L
                        if (refAudioFmt != null && aFmt != null && !areFormatsStreamCopyCompatible(refAudioFmt, aFmt)) {
                            return -1L
                        }
                    }
                    videoTracks[i] = vIdx
                    audioTracks[i] = aIdx
                    if (keepHandlesOpen) {
                        openExtractors.add(ex)
                        openPfds.add(pfd)
                        kept = true
                    }
                } finally {
                    if (!kept) {
                        runCatching { ex.release() }
                        runCatching { pfd?.close() }
                    }
                }
            }

            if (refVideoFmt == null) return -1L

            // Step 2: Stream-copy all clips sequentially with monotonic PTS offsets
            muxer = if (outFd != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                MediaMuxer(outFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            } else {
                MediaMuxer(requireNotNull(outFile).absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            }

            val outVideoTrack = muxer.addTrack(refVideoFmt)
            val outAudioTrack = refAudioFmt?.let { muxer.addTrack(it) } ?: -1
            if (rotation != 0) muxer.setOrientationHint(rotation)
            muxer.start()
            started = true

            val buffer = ByteBuffer.allocateDirect(maxBufSize)
            val info = MediaCodec.BufferInfo()
            var videoOffsetUs = 0L
            var audioOffsetUs = 0L
            var totalBytesWritten = 0L
            var completedDurationMs = 0L
            var lastEmitMs = 0L
            val ctx = currentCoroutineContext()

            for (clipIdx in clips.indices) {
                ctx.ensureActive()
                val clip = clips[clipIdx]
                val reused = keepHandlesOpen && clipIdx < openExtractors.size && openExtractors[clipIdx] != null
                val ex: MediaExtractor
                val pfd: ParcelFileDescriptor?
                if (reused) {
                    ex = openExtractors[clipIdx]!!
                    pfd = openPfds[clipIdx]
                } else {
                    val opened = openExtractorWithFd(context, clip.uri)
                    ex = opened.first
                    pfd = opened.second
                }

                var clipMaxVideoPts = 0L
                var clipMaxAudioPts = 0L
                var clipMinVideoPts = -1L
                var clipMinAudioPts = -1L
                val clipDurUs = (clip.durationMs * 1000L).coerceAtLeast(1L)
                var sampleCount = 0

                try {
                    var inVideoTrack = videoTracks[clipIdx]
                    var inAudioTrack = audioTracks[clipIdx]
                    if (inVideoTrack < 0 || !reused) {
                        inVideoTrack = -1
                        inAudioTrack = -1
                        for (t in 0 until ex.trackCount) {
                            val mime = ex.getTrackFormat(t).getString(MediaFormat.KEY_MIME).orEmpty()
                            if (mime.startsWith("video/") && inVideoTrack < 0) inVideoTrack = t
                            else if (mime.startsWith("audio/") && inAudioTrack < 0 && outAudioTrack >= 0) inAudioTrack = t
                        }
                    }
                    if (inVideoTrack < 0) return -1L
                    ex.selectTrack(inVideoTrack)
                    if (inAudioTrack >= 0 && outAudioTrack >= 0) ex.selectTrack(inAudioTrack)

                    while (true) {
                        if ((sampleCount and CANCEL_CHECK_MASK) == 0) {
                            ctx.ensureActive()
                        }
                        val trackIdx = ex.sampleTrackIndex
                        if (trackIdx < 0) break

                        buffer.clear()
                        val size = ex.readSampleData(buffer, 0)
                        if (size < 0) break

                        val rawPts = ex.sampleTime
                        val safePts = if (rawPts >= 0L) rawPts else 0L
                        val isVideo = trackIdx == inVideoTrack
                        val outTrack = if (isVideo) outVideoTrack else outAudioTrack
                        if (outTrack >= 0) {
                            val relPts = if (isVideo) {
                                if (clipMinVideoPts < 0L) clipMinVideoPts = safePts
                                val r = (safePts - clipMinVideoPts).coerceAtLeast(0L)
                                if (r > clipMaxVideoPts) clipMaxVideoPts = r
                                r
                            } else {
                                if (clipMinAudioPts < 0L) clipMinAudioPts = safePts
                                val r = (safePts - clipMinAudioPts).coerceAtLeast(0L)
                                if (r > clipMaxAudioPts) clipMaxAudioPts = r
                                r
                            }
                            info.offset = 0
                            info.size = size
                            info.presentationTimeUs = (if (isVideo) videoOffsetUs else audioOffsetUs) + relPts
                            info.flags = ex.sampleFlags
                            muxer.writeSampleData(outTrack, buffer, info)
                            totalBytesWritten += size

                            if ((sampleCount and PROGRESS_CHECK_MASK) == 0) {
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= 120L) {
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
                        }
                        sampleCount++
                        ex.advance()
                    }
                } finally {
                    runCatching { ex.release() }
                    runCatching { pfd?.close() }
                    if (reused) {
                        openExtractors[clipIdx] = null
                        openPfds[clipIdx] = null
                    }
                }

                // Advance both tracks together by the max duration of this clip to prevent drift
                val advanceUs = maxOf(clipMaxVideoPts + 33_333L, clipMaxAudioPts + 23_220L, clipDurUs)
                videoOffsetUs += advanceUs
                audioOffsetUs += advanceUs
                completedDurationMs += clip.durationMs.coerceAtLeast(0L)
            }
            return totalBytesWritten
        } finally {
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            for (ex in openExtractors) {
                if (ex != null) runCatching { ex.release() }
            }
            for (pfd in openPfds) {
                if (pfd != null) runCatching { pfd.close() }
            }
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

    const val DEFAULT_HOOK_CTA_TEXT = "အပြည့်အစုံ ကြည့်ရန် Channel ပေါ်နှိပ်ပါ"
    const val SHORTS_SAFE_MAX_DURATION_MS = 175_000L // 2:55 — safely under YouTube Shorts 3:00 hard limit

    private fun drawHookCtaBitmap(
        text: String,
        typeface: Typeface,
        canvasWidth: Int,
        canvasHeight: Int,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT)

        val safeText = text.trim().ifBlank { DEFAULT_HOOK_CTA_TEXT }
        val fontPx = (canvasHeight * 0.088f).coerceIn(22f, 38f)
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = fontPx
            this.typeface = typeface
            isFakeBoldText = true
            setShadowLayer(4f, 0f, 2f, Color.argb(230, 0, 0, 0))
        }

        val maxTextWidth = (canvasWidth * 0.72f).toInt().coerceAtLeast(160)
        val staticLayout = StaticLayout.Builder
            .obtain(safeText, 0, safeText.length, textPaint, maxTextWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(4f, 1.12f)
            .setIncludePad(true)
            .setMaxLines(2)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()

        var maxLineWidth = 0f
        for (i in 0 until staticLayout.lineCount) {
            maxLineWidth = maxOf(maxLineWidth, staticLayout.getLineWidth(i))
        }

        val padX = (canvasWidth * 0.036f).coerceIn(24f, 44f)
        val padY = (canvasHeight * 0.042f).coerceIn(12f, 20f)
        val badgeGap = (canvasHeight * 0.024f).coerceIn(8f, 14f)
        val badgeHeight = (canvasHeight * 0.074f).coerceIn(24f, 34f)

        val cardW = (maxLineWidth + padX * 2f).coerceAtMost(canvasWidth * 0.86f)
        val cardH = (staticLayout.height + padY * 2f + badgeHeight + badgeGap).coerceAtMost(canvasHeight * 0.44f)
        val cardLeft = (canvasWidth - cardW) / 2f
        val cardTop = canvasHeight - cardH - (canvasHeight * 0.05f)
        val cardRect = RectF(cardLeft, cardTop, cardLeft + cardW, cardTop + cardH)
        val radius = (cardH * 0.22f).coerceIn(14f, 26f)

        // Subtle outer glow shadow halo
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 0, 0, 0)
            setShadowLayer(16f, 0f, 5f, Color.argb(175, 239, 68, 68))
        }
        canvas.drawRoundRect(cardRect, radius, radius, glowPaint)

        // Deep obsidian-ember semi-translucent gradient fill
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cardLeft,
                cardTop,
                cardLeft + cardW,
                cardTop + cardH,
                intArrayOf(
                    Color.argb(228, 32, 16, 22),
                    Color.argb(232, 14, 12, 18),
                    Color.argb(228, 28, 16, 18),
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(cardRect, radius, radius, bgPaint)

        // Crisp slim ember-gold gradient border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.0f
            shader = LinearGradient(
                cardLeft,
                cardTop,
                cardLeft + cardW,
                cardTop + cardH,
                intArrayOf(
                    Color.argb(240, 255, 102, 71),
                    Color.argb(240, 255, 209, 102),
                    Color.argb(240, 239, 68, 68),
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(cardRect, radius, radius, borderPaint)

        // Compact pill badge: [play triangle] FULL RECAP
        val badgeText = "FULL RECAP"
        val badgeTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(255, 255, 218, 107)
            textSize = (badgeHeight * 0.50f).coerceIn(13f, 20f)
            this.typeface = typeface
            isFakeBoldText = true
            letterSpacing = 0.08f
        }
        val badgeTextW = badgeTextPaint.measureText(badgeText)
        val triSize = badgeTextPaint.textSize * 0.78f
        val iconGap = 9f
        val pillPadH = 16f
        val pillW = pillPadH * 2f + triSize + iconGap + badgeTextW
        val pillLeft = (canvasWidth - pillW) / 2f
        val pillTop = cardTop + padY
        val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + badgeHeight)
        val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(225, 220, 53, 47)
        }
        canvas.drawRoundRect(pillRect, badgeHeight / 2f, badgeHeight / 2f, pillBg)

        val triLeft = pillLeft + pillPadH
        val triCenterY = pillTop + badgeHeight / 2f
        val triPath = Path().apply {
            moveTo(triLeft, triCenterY - triSize * 0.52f)
            lineTo(triLeft + triSize * 0.92f, triCenterY)
            lineTo(triLeft, triCenterY + triSize * 0.52f)
            close()
        }
        val triPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawPath(triPath, triPaint)

        val fm = badgeTextPaint.fontMetrics
        val badgeBaseline = triCenterY - (fm.ascent + fm.descent) / 2f
        canvas.drawText(badgeText, triLeft + triSize + iconGap, badgeBaseline, badgeTextPaint)

        // Main Burmese CTA copy
        canvas.save()
        canvas.translate((canvasWidth - maxTextWidth) / 2f, pillTop + badgeHeight + badgeGap)
        staticLayout.draw(canvas)
        canvas.restore()

        return bitmap
    }

    /**
     * Hook Trailer Mode: cuts each `(startMs, endMs)` clip from [sourceUri] into a temporary
     * MP4 using fast stream-copy `remuxSegment`, then concatenates them straight into
     * `Movies/RecapStudio` via [combineVideos] (or burns an animated ending CTA card
     * over the final [endingCtaDurationSec] seconds in a single Media3 pass).
     * When [shortsSafeCap] is true, the combined trailer is guaranteed <= 2:55 so YouTube
     * always classifies it as a Short and enables Related Video linking.
     */
    suspend fun buildHookTrailer(
        context: Context,
        sourceUri: Uri,
        outputTitle: String,
        rangesMs: List<Pair<Long, Long>>,
        endingCtaText: String = "",
        endingCtaDurationSec: Int = 3,
        shortsSafeCap: Boolean = false,
        shortsVertical916: Boolean = false,
        popCaptionsCues: List<SubtitleCue> = emptyList(),
        onProgress: (MediaTransferProgress) -> Unit,
    ): CombineOutputResult = withContext(Dispatchers.IO) {
        if (rangesMs.isEmpty()) error("Select at least 1 hook clip.")
        val clampedRanges = if (shortsSafeCap) {
            var remaining = SHORTS_SAFE_MAX_DURATION_MS
            buildList {
                for ((s, e) in rangesMs) {
                    if (remaining <= 1_000L) break
                    val safeS = s.coerceAtLeast(0L)
                    val safeE = e.coerceAtLeast(safeS + 1_000L)
                    val dur = (safeE - safeS).coerceAtMost(remaining)
                    add(safeS to (safeS + dur))
                    remaining -= dur
                }
            }.ifEmpty { rangesMs }
        } else {
            rangesMs
        }
        val tmpDir = File(context.cacheDir, "hook_trailer_${System.currentTimeMillis()}").apply { mkdirs() }
        val cutClips = mutableListOf<VideoProbeResult>()
        val cutSourceRanges = mutableListOf<Pair<Long, Long>>()
        val startWallMs = System.currentTimeMillis()
        val hasEndingCta = endingCtaText.isNotBlank() && endingCtaDurationSec > 0
        val hasPopCaptions = popCaptionsCues.isNotEmpty()
        val needsMedia3Pass = hasEndingCta || shortsVertical916 || hasPopCaptions
        val cutShare = if (needsMedia3Pass) 55f else 65f
        try {
            clampedRanges.forEachIndexed { idx, (startMs, endMs) ->
                currentCoroutineContext().ensureActive()
                val safeStart = startMs.coerceAtLeast(0L)
                val safeEnd = endMs.coerceAtLeast(safeStart + 1000L)
                val partFile = File(tmpDir, "hook_${idx.toString().padStart(2, '0')}.mp4")
                val bytes = remuxSegment(
                    context = context,
                    sourceUri = sourceUri,
                    startUs = safeStart * 1000L,
                    endUs = safeEnd * 1000L,
                    rotationHint = null,
                    outFile = partFile,
                    outFd = null,
                    onPartProgress = { partFrac, _ ->
                        val overallPct = (((idx + partFrac) / clampedRanges.size.toFloat()) * cutShare).toInt().coerceIn(0, cutShare.toInt())
                        onProgress(
                            MediaTransferProgress(
                                percent = overallPct,
                                elapsedMs = System.currentTimeMillis() - startWallMs,
                                activeIndex = idx + 1,
                                totalItems = clampedRanges.size,
                                activeLabel = "Cutting clip ${idx + 1}/${clampedRanges.size}",
                                itemProgressFraction = partFrac,
                                phase = "cut",
                            )
                        )
                    },
                )
                if (bytes > 512L && partFile.exists() && partFile.length() > 512L) {
                    val retriever = MediaMetadataRetriever()
                    var actualDurMs = (safeEnd - safeStart).coerceAtLeast(1000L)
                    var clipHasAudio = true
                    try {
                        retriever.setDataSource(partFile.absolutePath)
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { d ->
                            if (d > 200L) actualDurMs = d
                        }
                        val metaAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                        clipHasAudio = metaAudio == "yes" || metaAudio == "true"
                    } catch (_: Exception) {
                    } finally {
                        runCatching { retriever.release() }
                    }
                    cutClips.add(
                        VideoProbeResult(
                            uri = Uri.fromFile(partFile),
                            displayName = partFile.name,
                            extension = "mp4",
                            durationMs = actualDurMs,
                            width = 0,
                            height = 0,
                            fileSizeBytes = partFile.length(),
                            hasAudio = clipHasAudio,
                            previewThumbnail = null,
                        )
                    )
                    cutSourceRanges.add(safeStart to safeEnd)
                }
            }
            if (cutClips.isEmpty()) {
                error("Could not extract any hook clips from the selected video.")
            }

            val cleanTitle = outputTitle
                .replace(Regex("[^a-zA-Z0-9_\\-\\u1000-\\u109F ]"), "_")
                .trim()
                .ifBlank { "Hook_Trailer_${System.currentTimeMillis() % 10000}" }
            val totalCutMs = cutClips.sumOf { it.durationMs.coerceAtLeast(0L) }
            data class CappedClip(
                val clip: VideoProbeResult,
                val sourceStartMs: Long,
                val sourceEndMs: Long,
                val priorMs: Long,
                val effectiveDurMs: Long,
                val trimEndMs: Long?,
            )
            val cappedClips: List<CappedClip> = buildList {
                var runningMs = 0L
                for (i in cutClips.indices) {
                    val clip = cutClips[i]
                    val (srcS, srcE) = cutSourceRanges.getOrElse(i) { 0L to clip.durationMs }
                    val clipDur = clip.durationMs.coerceAtLeast(0L)
                    if (shortsSafeCap && runningMs >= SHORTS_SAFE_MAX_DURATION_MS) break
                    if (shortsSafeCap && runningMs + clipDur > SHORTS_SAFE_MAX_DURATION_MS) {
                        val trimMs = (SHORTS_SAFE_MAX_DURATION_MS - runningMs).coerceAtLeast(1_000L)
                        add(CappedClip(clip = clip, sourceStartMs = srcS, sourceEndMs = srcE, priorMs = runningMs, effectiveDurMs = trimMs, trimEndMs = trimMs))
                        runningMs += trimMs
                        break
                    }
                    add(CappedClip(clip = clip, sourceStartMs = srcS, sourceEndMs = srcE, priorMs = runningMs, effectiveDurMs = clipDur, trimEndMs = null))
                    runningMs += clipDur
                }
            }.ifEmpty {
                val first = cutClips.first()
                val (srcS, srcE) = cutSourceRanges.firstOrNull() ?: (0L to first.durationMs)
                listOf(CappedClip(first, srcS, srcE, 0L, first.durationMs.coerceAtLeast(1_000L), if (shortsSafeCap) SHORTS_SAFE_MAX_DURATION_MS else null))
            }
            val effectiveTotalMs = cappedClips.sumOf { it.effectiveDurMs }
            val needsShortsTrimPass = shortsSafeCap && (cappedClips.size < cutClips.size || cappedClips.any { it.trimEndMs != null })

            // Optional Ending CTA Banner / 9:16 Shorts Framing / Bold Pop Captions in a single Media3 pass
            if (hasEndingCta || needsShortsTrimPass || shortsVertical916 || hasPopCaptions) {
                val anyAudio = cappedClips.any { it.clip.hasAudio }
                val hookTypeface = MyanmarSubtitleFont.NOTO_SANS.resolveTypeface(context)
                val emptyBitmap = Bitmap.createBitmap(SUBTITLE_CANVAS_WIDTH, SUBTITLE_CANVAS_HEIGHT, Bitmap.Config.ARGB_8888)
                val emptyPopBitmap = Bitmap.createBitmap(1080, 260, Bitmap.Config.ARGB_8888)
                val captionBitmapsToRecycle = mutableListOf<Bitmap>()
                val ctaBitmap: Bitmap?
                val ctaBaseScale: Float
                val blankOverlaySettings: StaticOverlaySettings?
                val ctaStartGlobalMs: Long

                val outputWidth = if (shortsVertical916) {
                    720
                } else {
                    val firstClipPath = cappedClips.first().clip.uri.path
                    if (firstClipPath != null) {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(firstClipPath)
                            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                            if (rot == 90 || rot == 270) rawH else rawW
                        } catch (_: Exception) {
                            SUBTITLE_CANVAS_WIDTH
                        } finally {
                            runCatching { retriever.release() }
                        }
                    } else SUBTITLE_CANVAS_WIDTH
                }

                if (hasEndingCta) {
                    val ctaMsClamped = (endingCtaDurationSec.coerceIn(2, 6) * 1000L).coerceAtMost(effectiveTotalMs)
                    ctaStartGlobalMs = (effectiveTotalMs - ctaMsClamped).coerceAtLeast(0L)
                    ctaBitmap = drawHookCtaBitmap(
                        text = endingCtaText,
                        typeface = hookTypeface,
                        canvasWidth = SUBTITLE_CANVAS_WIDTH,
                        canvasHeight = SUBTITLE_CANVAS_HEIGHT,
                    )
                    ctaBaseScale = (SubtitleOverlayHelper.computeScaleFactor(
                        outputVideoWidth = outputWidth,
                        canvasWidth = SUBTITLE_CANVAS_WIDTH,
                    ) * 0.88f).coerceIn(0.32f, 1.05f)
                    blankOverlaySettings = StaticOverlaySettings.Builder()
                        .setOverlayFrameAnchor(0f, -1.0f)
                        .setBackgroundFrameAnchor(0f, -0.94f)
                        .setScale(ctaBaseScale, ctaBaseScale)
                        .setAlphaScale(0f)
                        .build()
                } else {
                    ctaBitmap = null
                    ctaBaseScale = 1f
                    blankOverlaySettings = StaticOverlaySettings.Builder()
                        .setOverlayFrameAnchor(0f, -1.0f)
                        .setBackgroundFrameAnchor(0f, -0.94f)
                        .setAlphaScale(0f)
                        .build()
                    ctaStartGlobalMs = Long.MAX_VALUE
                }

                val presentationEffect: Presentation? = if (shortsVertical916) {
                    Presentation.createForWidthAndHeight(720, 1280, Presentation.LAYOUT_SCALE_TO_FIT)
                } else {
                    null
                }
                val popScale = ((outputWidth * 0.90f) / 1080f).coerceIn(0.35f, 1.15f)
                val popYAnchor = if (shortsVertical916) -0.46f else -0.78f
                val blankPopSettings = StaticOverlaySettings.Builder()
                    .setOverlayFrameAnchor(0f, 0f)
                    .setBackgroundFrameAnchor(0f, popYAnchor)
                    .setScale(popScale, popScale)
                    .setAlphaScale(0f)
                    .build()

                val editedItems = cappedClips.map { entry ->
                    val clipEndMs = entry.priorMs + entry.effectiveDurMs
                    val mediaItem = if (entry.trimEndMs != null) {
                        MediaItem.Builder()
                            .setUri(entry.clip.uri)
                            .setClippingConfiguration(
                                MediaItem.ClippingConfiguration.Builder()
                                    .setEndPositionMs(entry.trimEndMs)
                                    .build()
                            )
                            .build()
                    } else {
                        MediaItem.fromUri(entry.clip.uri)
                    }
                    val builder = EditedMediaItem.Builder(mediaItem)
                        .setRemoveAudio(!entry.clip.hasAudio)

                    val videoEffects = mutableListOf<androidx.media3.common.Effect>()
                    if (presentationEffect != null) videoEffects.add(presentationEffect)

                    val overlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
                    if (hasPopCaptions) {
                        val localCues = HookShortsCaptionHelper.buildLocalPopCaptionsForClip(
                            allCues = popCaptionsCues,
                            clipSourceStartMs = entry.sourceStartMs,
                            clipSourceEndMs = entry.sourceEndMs,
                            clipMaxDurationMs = entry.effectiveDurMs,
                        )
                        if (localCues.isNotEmpty()) {
                            val bmpCache = HashMap<Int, Bitmap>()
                            val popOverlay = object : BitmapOverlay() {
                                private fun findIndex(ptsUs: Long): Int {
                                    for (i in localCues.indices) {
                                        val c = localCues[i]
                                        if (ptsUs in c.startUs..c.endUs) return i
                                    }
                                    return -1
                                }

                                override fun getBitmap(presentationTimeUs: Long): Bitmap {
                                    val idx = findIndex(presentationTimeUs)
                                    if (idx < 0) return emptyPopBitmap
                                    return bmpCache.getOrPut(idx) {
                                        HookShortsCaptionHelper.drawPopCaptionBitmap(
                                            text = localCues[idx].text,
                                            typeface = hookTypeface,
                                            canvasWidth = 1080,
                                            canvasHeight = 260,
                                            isVertical916 = shortsVertical916,
                                        ).also { captionBitmapsToRecycle.add(it) }
                                    }
                                }

                                override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings {
                                    val idx = findIndex(presentationTimeUs)
                                    if (idx < 0) return blankPopSettings
                                    val cue = localCues[idx]
                                    val elapsed = (presentationTimeUs - cue.startUs).coerceAtLeast(0L)
                                    val popFrac = (elapsed.toFloat() / 90_000f).coerceIn(0f, 1f)
                                    val s = popScale * (0.86f + 0.14f * popFrac)
                                    return StaticOverlaySettings.Builder()
                                        .setOverlayFrameAnchor(0f, 0f)
                                        .setBackgroundFrameAnchor(0f, popYAnchor)
                                        .setScale(s, s)
                                        .setAlphaScale(popFrac.coerceAtLeast(0.45f))
                                        .build()
                                }
                            }
                            overlays.add(popOverlay)
                        }
                    }

                    if (ctaBitmap != null && blankOverlaySettings != null && clipEndMs > ctaStartGlobalMs) {
                        val itemPriorMs = entry.priorMs
                        val localStartUs = (ctaStartGlobalMs - itemPriorMs).coerceAtLeast(0L) * 1000L
                        val itemOverlay = object : BitmapOverlay() {
                            override fun getBitmap(presentationTimeUs: Long): Bitmap =
                                if (presentationTimeUs >= localStartUs) ctaBitmap else emptyBitmap

                            override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings {
                                if (presentationTimeUs < localStartUs) return blankOverlaySettings
                                // Global elapsed time prevents the fade-in from restarting across clip boundaries.
                                val globalElapsedUs = ((itemPriorMs * 1000L) + presentationTimeUs - (ctaStartGlobalMs * 1000L)).coerceAtLeast(0L)
                                val fadeFrac = (globalElapsedUs.toFloat() / 450_000f).coerceIn(0f, 1f)
                                val eased = 1f - (1f - fadeFrac) * (1f - fadeFrac)
                                // Anchor bottom-center so the compact banner sits safely below faces/eyes.
                                val yAnchor = -1.04f + 0.14f * eased
                                val s = ctaBaseScale * (0.94f + 0.06f * eased)
                                return StaticOverlaySettings.Builder()
                                    .setOverlayFrameAnchor(0f, -1.0f)
                                    .setBackgroundFrameAnchor(0f, yAnchor)
                                    .setScale(s, s)
                                    .setAlphaScale(eased)
                                    .build()
                            }
                        }
                        overlays.add(itemOverlay)
                    } else if (overlays.isEmpty() && blankOverlaySettings != null) {
                        val blankOverlay = object : BitmapOverlay() {
                            override fun getBitmap(presentationTimeUs: Long): Bitmap = emptyBitmap
                            override fun getOverlaySettings(presentationTimeUs: Long) = blankOverlaySettings
                        }
                        overlays.add(blankOverlay)
                    }

                    if (overlays.isNotEmpty()) {
                        videoEffects.add(OverlayEffect(overlays))
                    }
                    if (videoEffects.isNotEmpty()) {
                        builder.setEffects(Effects(emptyList(), videoEffects))
                    }
                    builder.build()
                }

                val sequence = if (anyAudio) {
                    EditedMediaItemSequence.withAudioAndVideoFrom(editedItems)
                } else {
                    EditedMediaItemSequence.withVideoFrom(editedItems)
                }
                val composition = Composition.Builder(sequence).build()
                val outFile = File(tmpDir, "hook_cta_final.mp4")
                try {
                    runTransformerExport(context, composition, outFile) { pct ->
                        val scaledPct = cutShare.toInt() + ((pct / 100f) * (99f - cutShare)).toInt().coerceIn(0, (99f - cutShare).toInt())
                        onProgress(
                            MediaTransferProgress(
                                percent = scaledPct,
                                elapsedMs = System.currentTimeMillis() - startWallMs,
                                activeIndex = cappedClips.size,
                                totalItems = cappedClips.size,
                                activeLabel = when {
                                    shortsVertical916 && hasPopCaptions -> "Rendering 9:16 Short + Captions ($pct%)"
                                    shortsVertical916 -> "Rendering 9:16 Short ($pct%)"
                                    hasPopCaptions -> "Adding Shorts pop captions ($pct%)"
                                    hasEndingCta -> "Adding ending text ($pct%)"
                                    else -> "Trimming Shorts Safe ($pct%)"
                                },
                                itemProgressFraction = (pct / 100f).coerceIn(0f, 1f),
                                phase = "combine",
                            )
                        )
                    }
                } finally {
                    captionBitmapsToRecycle.forEach { if (!it.isRecycled) it.recycle() }
                    captionBitmapsToRecycle.clear()
                    emptyPopBitmap.recycle()
                    emptyBitmap.recycle()
                    ctaBitmap?.recycle()
                }
                if (!outFile.exists() || outFile.length() == 0L) {
                    error("Failed rendering Hook Trailer.")
                }
                val savedUri = VideoMetadataHelper.saveVideoToGallery(context, outFile, cleanTitle)
                val fileName = if (cleanTitle.endsWith(".mp4", ignoreCase = true)) cleanTitle else "$cleanTitle.mp4"
                return@withContext CombineOutputResult(
                    uri = savedUri,
                    fileName = fileName,
                    clipCount = cappedClips.size,
                    totalDurationMs = effectiveTotalMs,
                    sizeBytes = outFile.length(),
                    tookSeconds = ((System.currentTimeMillis() - startWallMs) / 1000L).coerceAtLeast(1L),
                    thumbnail = null,
                    usedStreamCopy = false,
                )
            }

            if (cutClips.size == 1) {
                val singleFile = File(cutClips.first().uri.path ?: error("Invalid clip path"))
                val savedUri = VideoMetadataHelper.saveVideoToGallery(context, singleFile, cleanTitle)
                val fileName = if (cleanTitle.endsWith(".mp4", ignoreCase = true)) cleanTitle else "$cleanTitle.mp4"
                return@withContext CombineOutputResult(
                    uri = savedUri,
                    fileName = fileName,
                    clipCount = 1,
                    totalDurationMs = totalCutMs,
                    sizeBytes = singleFile.length(),
                    tookSeconds = ((System.currentTimeMillis() - startWallMs) / 1000L).coerceAtLeast(1L),
                    thumbnail = null,
                    usedStreamCopy = true,
                )
            }
            val result = combineVideos(
                context = context,
                clips = cutClips,
                outputTitle = outputTitle,
                onProgress = { p ->
                    val scaledPct = 65 + ((p.percent / 100f) * 35f).toInt().coerceIn(0, 35)
                    onProgress(p.copy(percent = scaledPct))
                },
            )
            result
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
