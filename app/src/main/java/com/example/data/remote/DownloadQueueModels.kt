package com.example.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

enum class DownloadSplitMode(val label: String, val hint: String) {
    BY_EPISODE("By episode", "One file per selected part"),
    EVERY_N_MINUTES("Every N minutes", "Split downloaded video into equal minute clips"),
    CUSTOM_RANGE("Custom range", "Trim and save only Start – End"),
}

enum class DownloadQueueStatus {
    STARTING,
    DOWNLOADING,
    SPLITTING,
    PAUSED,
    COMPLETED,
    CANCELLED,
    FAILED,
}

data class DownloadTelemetry(
    val percent: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val statusText: String = "",
)

data class DownloadQueueItem(
    val id: String,
    val info: BilibiliVideoInfo,
    val page: BilibiliPage,
    val qn: Int,
    val splitMode: DownloadSplitMode = DownloadSplitMode.BY_EPISODE,
    val splitMinutes: Int = 15,
    val customStartSec: Int = 0,
    val customEndSec: Int = 0,
    val status: DownloadQueueStatus = DownloadQueueStatus.STARTING,
    val progressPct: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val statusText: String = "Starting...",
    val partialFilePath: String? = null,
    val savedCount: Int = 0,
    val errorMessage: String? = null,
    val canResume: Boolean = false,
) {
    val isActive: Boolean
        get() = status == DownloadQueueStatus.STARTING ||
            status == DownloadQueueStatus.DOWNLOADING ||
            status == DownloadQueueStatus.SPLITTING
}

object DownloadFormatUtils {
    fun formatMb(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return when {
            mb >= 100.0 -> "${mb.toLong()} MB"
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", (bytes / 1024.0).coerceAtLeast(1.0))
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return ""
        val mbPerSec = bytesPerSec / (1024.0 * 1024.0)
        return if (mbPerSec >= 1.0) {
            String.format(Locale.US, "%.1f MB/s", mbPerSec)
        } else {
            String.format(Locale.US, "%.0f KB/s", (bytesPerSec / 1024.0).coerceAtLeast(1.0))
        }
    }

    fun formatEta(etaSeconds: Long): String {
        if (etaSeconds <= 0L) return ""
        val h = etaSeconds / 3600L
        val m = (etaSeconds % 3600L) / 60L
        val s = etaSeconds % 60L
        return when {
            h > 0L -> "${h}h ${m}m left"
            m > 0L -> "${m}m left"
            else -> "${s}s left"
        }
    }

    fun parseClockSeconds(raw: String): Int {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return 0
        val parts = cleaned.split(':').map { it.trim().toIntOrNull() }
        if (parts.any { it == null || it < 0 }) return 0
        return when (parts.size) {
            1 -> parts[0]!!
            2 -> parts[0]!! * 60 + parts[1]!!
            3 -> parts[0]!! * 3600 + parts[1]!! * 60 + parts[2]!!
            else -> 0
        }.coerceAtLeast(0)
    }

    fun parseContentRangeTotal(contentRange: String?): Long {
        if (contentRange.isNullOrBlank()) return -1L
        val totalPart = contentRange.substringAfter('/', "").trim()
        if (totalPart == "*" || totalPart.isEmpty()) return -1L
        return totalPart.toLongOrNull()?.takeIf { it > 0L } ?: -1L
    }

    fun computeSplitRangesMs(
        durationMs: Long,
        mode: DownloadSplitMode,
        splitMinutes: Int,
        customStartSec: Int,
        customEndSec: Int,
    ): List<Pair<Long, Long>> {
        if (durationMs <= 1000L) return emptyList()
        return when (mode) {
            DownloadSplitMode.BY_EPISODE -> emptyList()
            DownloadSplitMode.EVERY_N_MINUTES -> {
                val chunkMs = splitMinutes.coerceIn(1, 240) * 60_000L
                val out = mutableListOf<Pair<Long, Long>>()
                var start = 0L
                while (start < durationMs) {
                    val end = (start + chunkMs).coerceAtMost(durationMs)
                    if (end - start >= 1000L) out.add(start to end)
                    start = end
                }
                if (out.size <= 1) emptyList() else out
            }
            DownloadSplitMode.CUSTOM_RANGE -> {
                val startMs = (customStartSec.coerceAtLeast(0) * 1000L).coerceAtMost(durationMs - 1000L)
                val endMs = if (customEndSec > 0) {
                    (customEndSec * 1000L).coerceIn(startMs + 1000L, durationMs)
                } else {
                    durationMs
                }
                if (startMs == 0L && endMs >= durationMs - 500L) emptyList()
                else listOf(startMs to endMs)
            }
        }
    }
}

/**
 * Shared resumable HTTP downloader with `Range: bytes=<offset>-` support,
 * live MB progress, throughput (B/s), and ETA reporting.
 *
 * On [CancellationException] (Pause or Cancel), leaves [partialFile] untouched so
 * callers can either resume from the exact byte offset or explicitly delete it.
 */
suspend fun downloadWithResumeToFile(
    client: OkHttpClient,
    candidateUrls: List<String>,
    partialFile: File,
    headers: Map<String, String>,
    onTelemetry: (DownloadTelemetry) -> Unit,
): Long {
    var lastError = ""
    var completed = false
    var finalTotalBytes = 0L

    for (streamUrl in candidateUrls) {
        currentCoroutineContext().ensureActive()
        try {
            val existingOffset = if (partialFile.exists()) partialFile.length().coerceAtLeast(0L) else 0L
            val reqBuilder = Request.Builder()
                .url(streamUrl)
                .get()
            headers.forEach { (k, v) ->
                if (v.isNotBlank()) reqBuilder.header(k, v)
            }
            if (existingOffset > 0L) {
                reqBuilder.header("Range", "bytes=$existingOffset-")
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 416 && existingOffset > 1024L) {
                    finalTotalBytes = existingOffset
                    completed = true
                    onTelemetry(
                        DownloadTelemetry(
                            percent = 99,
                            downloadedBytes = existingOffset,
                            totalBytes = existingOffset,
                        ),
                    )
                    return@use
                }
                if (!resp.isSuccessful) {
                    lastError = "HTTP ${resp.code}"
                    return@use
                }
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (contentType.contains("text/html")) {
                    lastError = "Server returned web page instead of video file"
                    return@use
                }
                val body = resp.body ?: run {
                    lastError = "Empty download response"
                    return@use
                }

                val isResumed = resp.code == 206 && existingOffset > 0L
                val startOffset = if (isResumed) existingOffset else 0L
                val contentLen = body.contentLength()
                val rangeTotal = DownloadFormatUtils.parseContentRangeTotal(resp.header("Content-Range"))
                val total = when {
                    rangeTotal > 0L -> rangeTotal
                    contentLen > 0L -> startOffset + contentLen
                    else -> -1L
                }
                if (total > 0L) finalTotalBytes = total

                val buf = ByteArray(256 * 1024)
                var copied = startOffset
                var windowBytes = 0L
                var windowStartMs = System.currentTimeMillis()
                var lastEmitMs = 0L
                var lastSpeed = 0L

                onTelemetry(
                    DownloadTelemetry(
                        percent = if (total > 0L) ((copied * 99L) / total).toInt().coerceIn(0, 99) else 0,
                        downloadedBytes = copied,
                        totalBytes = total.coerceAtLeast(0L),
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                    ),
                )

                body.byteStream().use { input ->
                    FileOutputStream(partialFile, isResumed).use { out ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            copied += read
                            windowBytes += read

                            val now = System.currentTimeMillis()
                            val dtMs = now - windowStartMs
                            if (dtMs >= 450L) {
                                lastSpeed = (windowBytes * 1000L) / dtMs
                                windowBytes = 0L
                                windowStartMs = now
                            }
                            if (now - lastEmitMs >= 300L) {
                                lastEmitMs = now
                                val pct = if (total > 0L) ((copied * 99L) / total).toInt().coerceIn(0, 99) else 0
                                val eta = if (total > copied && lastSpeed > 0L) {
                                    (total - copied) / lastSpeed
                                } else -1L
                                onTelemetry(
                                    DownloadTelemetry(
                                        percent = pct,
                                        downloadedBytes = copied,
                                        totalBytes = total.coerceAtLeast(0L),
                                        speedBytesPerSec = lastSpeed,
                                        etaSeconds = eta,
                                    ),
                                )
                            }
                        }
                        out.flush()
                    }
                }
                if (partialFile.exists() && partialFile.length() > 1024L) {
                    finalTotalBytes = partialFile.length()
                    completed = true
                }
            }
            if (completed) break
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            lastError = e.localizedMessage ?: "Download error"
        }
    }

    if (!completed) {
        error("Download failed (${lastError.ifBlank { "no stream available" }}).")
    }
    return finalTotalBytes
}
