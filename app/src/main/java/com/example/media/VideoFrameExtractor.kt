package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class ExtractedVideoFrame(
    val timestampMs: Long,
    val bitmap: Bitmap,
)

object VideoFrameExtractor {

    fun computeSampleTimestamps(durationMs: Long, frameCount: Int = 6): List<Long> {
        val safeCount = frameCount.coerceAtLeast(1)
        if (durationMs <= 1000L) return listOf(0L)
        if (safeCount == 1) return listOf(durationMs / 2L)
        val start = (durationMs * 0.06).toLong()
        val end = (durationMs * 0.92).toLong().coerceAtLeast(start + 1L)
        val step = (end - start) / (safeCount - 1)
        return (0 until safeCount).map { idx ->
            (start + step * idx).coerceIn(0L, (durationMs - 100L).coerceAtLeast(0L))
        }
    }

    suspend fun extractFrames(
        videoFile: File,
        durationMsHint: Long,
        frameCount: Int = 6,
        maxWidthPx: Int = 640,
    ): List<ExtractedVideoFrame> = withContext(Dispatchers.IO) {
        if (!videoFile.exists()) return@withContext emptyList()
        val retriever = MediaMetadataRetriever()
        val results = mutableListOf<ExtractedVideoFrame>()
        try {
            retriever.setDataSource(videoFile.absolutePath)
            val realDuration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: durationMsHint
            val timestamps = computeSampleTimestamps(realDuration.coerceAtLeast(durationMsHint), frameCount)
            for (ms in timestamps) {
                val frame = retriever.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                if (frame != null) {
                    val scaled = scaleDownKeepingAspect(frame, maxWidthPx)
                    if (scaled !== frame) frame.recycle()
                    results.add(ExtractedVideoFrame(timestampMs = ms, bitmap = scaled))
                }
            }
        } finally {
            runCatching { retriever.release() }
        }
        results
    }

    suspend fun extractFrameAt(
        videoFile: File,
        timestampMs: Long,
        maxWidthPx: Int = 1280,
    ): ExtractedVideoFrame? = withContext(Dispatchers.IO) {
        if (!videoFile.exists()) return@withContext null
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(videoFile.absolutePath)
            val safeMs = timestampMs.coerceAtLeast(0L)
            val raw = retriever.getFrameAtTime(safeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(safeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withContext null
            val scaled = scaleDownKeepingAspect(raw, maxWidthPx)
            if (scaled !== raw) raw.recycle()
            ExtractedVideoFrame(timestampMs = safeMs, bitmap = scaled)
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun saveBitmapAsJpeg(bitmap: Bitmap, outFile: File, quality: Int = 92): File =
        withContext(Dispatchers.IO) {
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(70, 98), out)
                out.flush()
            }
            outFile
        }

    suspend fun saveThumbnailToGallery(
        context: Context,
        imageFile: File,
        displayTitle: String,
    ): Uri = withContext(Dispatchers.IO) {
        val safeName = displayTitle
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "recap_thumb" }
        val fileName = "${safeName}_thumb_${System.currentTimeMillis()}.jpg"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/RecapStudio")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val itemUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create MediaStore entry for thumbnail.")

        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(imageFile).use { input ->
                    input.copyTo(out)
                }
            } ?: error("Failed to open gallery output stream.")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(
                    itemUri,
                    ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                    null,
                    null,
                )
            }
            itemUri
        } catch (e: Exception) {
            resolver.delete(itemUri, null, null)
            throw e
        }
    }

    private fun scaleDownKeepingAspect(source: Bitmap, maxWidthPx: Int): Bitmap {
        if (source.width <= maxWidthPx || maxWidthPx <= 0) return source
        val ratio = maxWidthPx.toFloat() / source.width.toFloat()
        val targetH = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, maxWidthPx, targetH, true)
    }
}
