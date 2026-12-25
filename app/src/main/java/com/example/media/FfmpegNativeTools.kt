package com.example.media

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFmpegSession
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Native C FFmpeg stream-copy helper (16KB-page-size-compatible FFmpegKit) for
 * high-throughput (~80–150 MB/s) Episode Maker splitting and Combine Clips concatenation.
 *
 * Uses Android SAF/MediaStore file descriptors directly via FFmpeg's `saf:` protocol so large
 * videos are copied in pure native C without re-encoding and without duplicate cache copies.
 */
object FfmpegNativeTools {

    private const val TAG = "FfmpegNativeTools"
    private const val PROGRESS_EMIT_INTERVAL_MS = 120L

    /** Builds zero-re-encode FFmpeg arguments for splitting a single segment via `-c copy`. */
    internal fun buildSplitArgs(
        inputParam: String,
        outputParam: String,
        startMs: Long,
        endMs: Long,
    ): Array<String> {
        val args = mutableListOf(
            "-hide_banner",
            "-nostdin",
            "-loglevel", "error",
            "-threads", "0",
            "-y",
            "-fflags", "+genpts+fastseek",
            "-analyzeduration", "100000",
            "-probesize", "100000",
        )
        if (startMs > 0L) {
            args.add("-ss")
            args.add(formatSeconds(startMs))
        }
        args.add("-i")
        args.add(inputParam)
        val durationMs = (endMs - startMs).coerceAtLeast(100L)
        args.add("-t")
        args.add(formatSeconds(durationMs))
        args.addAll(
            listOf(
                "-map", "0:v?",
                "-map", "0:a?",
                "-c", "copy",
                "-avoid_negative_ts", "make_zero",
                "-f", "mp4",
                outputParam,
            )
        )
        return args.toTypedArray()
    }

    /** Builds zero-re-encode FFmpeg concat demuxer arguments using the `saf:` protocol whitelist. */
    internal fun buildCombineArgs(
        concatListPath: String,
        outputParam: String,
    ): Array<String> = arrayOf(
        "-hide_banner",
        "-nostdin",
        "-loglevel", "error",
        "-threads", "0",
        "-y",
        "-fflags", "+genpts",
        "-analyzeduration", "100000",
        "-probesize", "100000",
        "-f", "concat",
        "-safe", "0",
        "-protocol_whitelist", "file,saf,pipe,crypto,data",
        "-i", concatListPath,
        "-map", "0:v?",
        "-map", "0:a?",
        "-c", "copy",
        "-f", "mp4",
        outputParam,
    )

    internal fun buildConcatManifest(entries: List<String>): String =
        entries.joinToString("\n") { entry ->
            val escaped = entry.replace("'", "'\\''")
            "file '$escaped'"
        }

    internal fun formatSeconds(ms: Long): String =
        String.format(Locale.US, "%.3f", ms.coerceAtLeast(0L) / 1000.0)

    /**
     * Splits a single range `[startMs, endMs]` from [sourceUri] directly into [outputUri]
     * using native C FFmpeg `-c copy`.
     *
     * Returns bytes written (`> 0`) on success, or `-1L` if FFmpeg is unavailable or fails
     * (caller should delete the pending URI and fall back cleanly to MediaExtractor/MediaMuxer).
     */
    /**
     * Resolves the fastest FFmpeg-readable input parameter:
     * 1) Direct filesystem path for `file://` URIs.
     * 2) Direct readable `MediaStore.Video.Media.DATA` path (avoids slow SAF JNI pipe callbacks).
     * 3) `FFmpegKitConfig.getSafParameterForRead` fallback for scoped-storage-only URIs.
     */
    internal fun resolveInputParam(context: Context, uri: Uri): String? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val path = uri.path
            if (!path.isNullOrBlank()) {
                val f = File(path)
                if (f.exists() && f.canRead()) return path
            }
        }
        if (uri.scheme.equals("content", ignoreCase = true)) {
            val directPath = runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.Video.Media.DATA),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
            }.getOrNull()
            if (!directPath.isNullOrBlank()) {
                val f = File(directPath)
                if (f.exists() && f.canRead()) return directPath
            }
        }
        return runCatching { FFmpegKitConfig.getSafParameterForRead(context, uri) }.getOrNull()
    }

    suspend fun splitSegmentToUri(
        context: Context,
        sourceUri: Uri,
        outputUri: Uri,
        startMs: Long,
        endMs: Long,
        onProgress: (fraction: Float, writtenBytes: Long) -> Unit,
    ): Long {
        val partDurationMs = (endMs - startMs).coerceAtLeast(1L)
        return try {
            val inParam = resolveInputParam(context, sourceUri)
            val outParam = FFmpegKitConfig.getSafParameter(context, outputUri, "rw")
            if (inParam.isNullOrBlank() || outParam.isNullOrBlank()) {
                return -1L
            }
            val args = buildSplitArgs(inParam, outParam, startMs, endMs)
            val result = executeWithStats(
                args = args,
                totalDurationMs = partDurationMs,
                onProgress = onProgress,
            )
            if (result.success) {
                val reported = result.bytesWritten.takeIf { it > 0L }
                    ?: queryUriSizeBytes(context, outputUri)
                if (reported > 1024L) reported else -1L
            } else {
                Log.w(TAG, "FFmpeg split failed (rc=${result.returnCode}): ${result.errorLog}")
                -1L
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "FFmpeg split unavailable, falling back: ${t.message}")
            -1L
        }
    }

    /**
     * Concatenates multiple compatible [clips] directly into [outputUri] using native C FFmpeg
     * concat demuxer with `-c copy` (no re-encoding, no `+faststart` double-rewrite pass).
     *
     * Returns bytes written (`> 0`) on success, or `-1L` if FFmpeg cannot concat these URIs/codecs
     * (caller should fall back to MediaExtractor/MediaMuxer or Media3 Transformer).
     */
    suspend fun combineToUri(
        context: Context,
        clips: List<VideoProbeResult>,
        outputUri: Uri,
        totalDurationMs: Long,
        onProgress: (fraction: Float, writtenBytes: Long) -> Unit,
    ): Long {
        val listFile = File(context.cacheDir, "ff_concat_${System.currentTimeMillis()}.txt")
        return try {
            val entries = ArrayList<String>(clips.size)
            for (clip in clips) {
                val param = resolveInputParam(context, clip.uri)
                if (param.isNullOrBlank()) return -1L
                entries.add(param)
            }
            listFile.writeText(buildConcatManifest(entries))
            val outParam = FFmpegKitConfig.getSafParameter(context, outputUri, "rw")
            if (outParam.isNullOrBlank()) return -1L

            val args = buildCombineArgs(listFile.absolutePath, outParam)
            val result = executeWithStats(
                args = args,
                totalDurationMs = totalDurationMs.coerceAtLeast(1L),
                onProgress = onProgress,
            )
            if (result.success) {
                val reported = result.bytesWritten.takeIf { it > 0L }
                    ?: queryUriSizeBytes(context, outputUri)
                if (reported > 1024L) reported else -1L
            } else {
                Log.w(TAG, "FFmpeg combine failed (rc=${result.returnCode}): ${result.errorLog}")
                -1L
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "FFmpeg combine unavailable, falling back: ${t.message}")
            -1L
        } finally {
            runCatching { listFile.delete() }
        }
    }

    /** Builds fast native C FFmpeg arguments for extracting compact speech-ready audio. */
    internal fun buildExtractAudioArgs(
        inputPath: String,
        outputPath: String,
        useAacM4a: Boolean,
    ): Array<String> = if (useAacM4a) {
        arrayOf(
            "-hide_banner",
            "-nostdin",
            "-loglevel", "error",
            "-threads", "0",
            "-y",
            "-i", inputPath,
            "-vn", "-sn", "-dn",
            "-ac", "1",
            "-ar", "16000",
            "-c:a", "aac",
            "-b:a", "48k",
            "-movflags", "+faststart",
            "-f", "mp4",
            outputPath,
        )
    } else {
        arrayOf(
            "-hide_banner",
            "-nostdin",
            "-loglevel", "error",
            "-threads", "0",
            "-y",
            "-i", inputPath,
            "-vn", "-sn", "-dn",
            "-ac", "1",
            "-ar", "16000",
            "-c:a", "pcm_s16le",
            "-f", "wav",
            outputPath,
        )
    }

    /**
     * Extracts speech-optimized 16 kHz mono audio using native C FFmpeg (`-vn -ac 1 -ar 16000`).
     * Prefers compact 48 kbps AAC `.m4a` (5x smaller upload than WAV for 90m+ videos), and
     * automatically falls back to `pcm_s16le` `.wav` if AAC fails.
     * Supports instant cancellation via coroutine cancellation -> `FFmpegKit.cancel(sessionId)`.
     */
    suspend fun extractAudioForTranscription(
        videoFile: File,
        outputDir: File,
        durationMs: Long,
        onProgress: (Int) -> Unit,
    ): File? {
        outputDir.mkdirs()
        val m4aOut = File(outputDir, "extracted_audio.m4a")
        val wavOut = File(outputDir, "extracted_audio.wav")
        val safeDurMs = durationMs.coerceAtLeast(1_000L)

        // 1) Try ultra-compact AAC M4A (fast native C encode + tiny upload)
        if (m4aOut.exists()) m4aOut.delete()
        val aacResult = runCatching {
            executeWithStats(
                args = buildExtractAudioArgs(videoFile.absolutePath, m4aOut.absolutePath, useAacM4a = true),
                totalDurationMs = safeDurMs,
                onProgress = { frac, _ -> onProgress((frac * 100f).toInt().coerceIn(0, 99)) },
            )
        }.getOrElse { t ->
            if (t is CancellationException) {
                m4aOut.delete()
                throw t
            }
            Log.w(TAG, "FFmpeg AAC audio extract failed: ${t.message}")
            ExecResult(false, -1, 0L, t.message.orEmpty())
        }
        if (aacResult.success && m4aOut.exists() && m4aOut.length() > 1024L) {
            if (wavOut.exists()) wavOut.delete()
            onProgress(100)
            return m4aOut
        }
        m4aOut.delete()

        // 2) Fallback: native C PCM 16kHz Mono WAV (universally supported by all FFmpegKit builds)
        if (wavOut.exists()) wavOut.delete()
        val wavResult = runCatching {
            executeWithStats(
                args = buildExtractAudioArgs(videoFile.absolutePath, wavOut.absolutePath, useAacM4a = false),
                totalDurationMs = safeDurMs,
                onProgress = { frac, _ -> onProgress((frac * 100f).toInt().coerceIn(0, 99)) },
            )
        }.getOrElse { t ->
            if (t is CancellationException) {
                wavOut.delete()
                throw t
            }
            Log.w(TAG, "FFmpeg WAV audio extract failed: ${t.message}")
            ExecResult(false, -1, 0L, t.message.orEmpty())
        }
        if (wavResult.success && wavOut.exists() && wavOut.length() > 44L) {
            onProgress(100)
            return wavOut
        }
        wavOut.delete()
        return null
    }

    private data class ExecResult(
        val success: Boolean,
        val returnCode: Int,
        val bytesWritten: Long,
        val errorLog: String,
    )

    private suspend fun executeWithStats(
        args: Array<String>,
        totalDurationMs: Long,
        onProgress: (fraction: Float, writtenBytes: Long) -> Unit,
    ): ExecResult = suspendCancellableCoroutine { cont ->
        var lastEmitMs = 0L
        var maxBytesSeen = 0L
        val errBuf = StringBuilder()
        var sessionRef: FFmpegSession? = null

        cont.invokeOnCancellation {
            val id = sessionRef?.sessionId
            if (id != null) {
                runCatching { FFmpegKit.cancel(id) }
            } else {
                runCatching { FFmpegKit.cancel() }
            }
        }

        val session = FFmpegKit.executeWithArgumentsAsync(
            args,
            { completedSession ->
                val rc = completedSession.returnCode
                val ok = ReturnCode.isSuccess(rc)
                if (ok) {
                    onProgress(1f, maxBytesSeen)
                }
                if (cont.isActive) {
                    cont.resume(
                        ExecResult(
                            success = ok,
                            returnCode = rc?.value ?: -1,
                            bytesWritten = maxBytesSeen,
                            errorLog = errBuf.toString().trim(),
                        )
                    )
                }
            },
            { log ->
                val msg = log?.message ?: return@executeWithArgumentsAsync
                if (errBuf.length < 600) {
                    errBuf.append(msg)
                }
            },
            { stats ->
                if (stats == null) return@executeWithArgumentsAsync
                val sz = stats.size
                if (sz > maxBytesSeen) maxBytesSeen = sz
                val now = System.currentTimeMillis()
                if (now - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS) {
                    lastEmitMs = now
                    val timeMs = stats.time.coerceAtLeast(0.0)
                    val frac = (timeMs / totalDurationMs.toDouble()).toFloat().coerceIn(0f, 0.99f)
                    onProgress(frac, maxBytesSeen)
                }
            },
        )
        sessionRef = session
    }

    private fun queryUriSizeBytes(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
            afd.length.takeIf { it > 0L } ?: 0L
        } ?: 0L
    }.getOrDefault(0L)
}
