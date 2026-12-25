package com.example.data.remote

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.UUID

/**
 * Fully on-device yt-dlp + ffmpeg engine powered by youtubedl-android.
 * Runs directly on the user's phone — no external server, VPS, or Termux setup required.
 */
object EmbeddedYtDlpEngine {

    private val initMutex = Mutex()

    @Volatile
    private var ytDlpInitialized = false

    @Volatile
    private var ffmpegInitialized = false

    @Volatile
    private var activeProcessId: String? = null

    suspend fun ensureInitialized(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (ytDlpInitialized) return@withContext true
        initMutex.withLock {
            if (ytDlpInitialized) return@withLock true
            val appCtx = context.applicationContext
            val ok = runCatching {
                YoutubeDL.getInstance().init(appCtx)
                true
            }.getOrDefault(false)
            ytDlpInitialized = ok
            if (ok && !ffmpegInitialized) {
                ffmpegInitialized = runCatching {
                    FFmpeg.getInstance().init(appCtx)
                    true
                }.getOrDefault(false)
            }
            ok
        }
    }

    suspend fun getVersionLabel(context: Context): String? = withContext(Dispatchers.IO) {
        if (!ensureInitialized(context)) return@withContext null
        runCatching {
            val ver = YoutubeDL.getInstance().version(context.applicationContext)
            val ff = if (ffmpegInitialized) " • ffmpeg" else ""
            if (ver.isNullOrBlank()) "Ready$ff" else "yt-dlp $ver$ff"
        }.getOrNull()
    }

    suspend fun updateBinary(context: Context): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (!ensureInitialized(context)) {
                error("Built-in yt-dlp engine failed to initialize on this device.")
            }
            val status = YoutubeDL.getInstance().updateYoutubeDL(
                context.applicationContext,
                YoutubeDL.UpdateChannel.STABLE,
            )
            val ver = runCatching { YoutubeDL.getInstance().version(context.applicationContext) }.getOrNull().orEmpty()
            val verSuffix = if (ver.isNotBlank()) " ($ver)" else ""
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> "yt-dlp updated$verSuffix"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Already up to date$verSuffix"
                else -> "Update checked$verSuffix"
            }
        }
    }

    suspend fun fetchVideoInfo(
        context: Context,
        url: String,
        platform: VideoPlatform,
    ): BilibiliVideoInfo = withContext(Dispatchers.IO) {
        if (!ensureInitialized(context)) {
            error("Built-in yt-dlp engine could not initialize.")
        }
        val req = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--socket-timeout", "25")
            addOption("--extractor-retries", "3")
            if (url.contains("bilibili.tv", ignoreCase = true)) {
                addOption("--referer", "https://www.bilibili.tv/")
            }
        }
        val info = YoutubeDL.getInstance().getInfo(req)
        val rawId = info.id?.takeIf { it.isNotBlank() } ?: url.hashCode().toUInt().toString()
        val safeId = rawId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32)
        val title = info.title?.trim()?.takeIf { it.isNotBlank() } ?: "${platform.label}_$safeId"
        val duration = info.duration.coerceAtLeast(0)
        val cover = info.thumbnail.orEmpty()

        BilibiliVideoInfo(
            bvid = "ytdlp_$safeId",
            title = title,
            coverUrl = cover,
            durationSec = duration,
            pages = listOf(
                BilibiliPage(
                    cid = rawId.hashCode().toLong(),
                    pageNumber = 1,
                    title = if (ffmpegInitialized) "Full Video (HD Merge Ready)" else "Full Video (MP4)",
                    durationSec = duration,
                    selected = true,
                    directUrl = "ytdlp://$url",
                )
            ),
            sourceUrl = url,
            platformLabel = "${platform.label} • Built-in",
        )
    }

    suspend fun downloadToGallery(
        context: Context,
        sourceUrl: String,
        displayTitle: String,
        qn: Int, // 64 = HD 720p, 16 = SD 360p
        onProgress: (Int) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        if (!ensureInitialized(context)) {
            error("Built-in yt-dlp engine could not initialize.")
        }
        val processId = "dl_${UUID.randomUUID()}"
        activeProcessId = processId
        val tmpDir = File(context.cacheDir, "ytdlp_${System.currentTimeMillis()}").apply { mkdirs() }

        fun buildRequest(formatSpec: String?, mergeMp4: Boolean): YoutubeDLRequest =
            YoutubeDLRequest(sourceUrl).apply {
                addOption("--no-mtime")
                addOption("--no-warnings")
                addOption("--no-playlist")
                addOption("--socket-timeout", "30")
                addOption("--retries", "3")
                addOption("--extractor-retries", "3")
                if (sourceUrl.contains("bilibili.tv", ignoreCase = true)) {
                    addOption("--referer", "https://www.bilibili.tv/")
                }
                if (!formatSpec.isNullOrBlank()) {
                    addOption("-f", formatSpec)
                }
                if (mergeMp4 && ffmpegInitialized) {
                    addOption("--merge-output-format", "mp4")
                }
                addOption("-o", "${tmpDir.absolutePath}/video.%(ext)s")
            }

        try {
            val primaryFormat = if (qn == 64) {
                if (ffmpegInitialized) {
                    "bestvideo[height<=720][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=720]+bestaudio/best[height<=720][ext=mp4]/best[height<=720]/bv*+ba/bestvideo+bestaudio/best/worst"
                } else {
                    "best[height<=720][ext=mp4]/best[height<=720]/best[ext=mp4]/best/worst"
                }
            } else {
                if (ffmpegInitialized) {
                    "bestvideo[height<=480][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=480]+bestaudio/best[height<=480][ext=mp4]/best[height<=480]/best[height<=360]/bv*+ba/bestvideo+bestaudio/best/worst"
                } else {
                    "best[height<=480][ext=mp4]/best[height<=360]/worst[ext=mp4]/best/worst"
                }
            }

            val attempts: List<Pair<String?, Boolean>> = listOf(
                primaryFormat to ffmpegInitialized,
                (if (ffmpegInitialized) "bv*+ba/bestvideo+bestaudio/b/best" else "b/best/worst") to false,
                null to false,
            )

            var lastFormatError: Throwable? = null
            var succeeded = false
            for ((idx, attempt) in attempts.withIndex()) {
                val (fmt, mergeMp4) = attempt
                try {
                    if (idx > 0) {
                        tmpDir.listFiles()?.forEach { it.delete() }
                    }
                    YoutubeDL.getInstance().execute(buildRequest(fmt, mergeMp4), processId) { progress, _, _ ->
                        if (progress >= 0f) {
                            onProgress(progress.toInt().coerceIn(0, 99))
                        }
                    }
                    succeeded = true
                    break
                } catch (e: Exception) {
                    val msg = e.message.orEmpty()
                    val isFormatMissing = msg.contains("Requested format is not available", ignoreCase = true) ||
                        msg.contains("format not available", ignoreCase = true) ||
                        msg.contains("No video formats found", ignoreCase = true)
                    if (isFormatMissing && idx < attempts.lastIndex) {
                        lastFormatError = e
                        continue
                    }
                    throw e
                }
            }
            if (!succeeded) {
                throw (lastFormatError ?: IllegalStateException("No downloadable video format found."))
            }

            currentCoroutineContext().ensureActive()

            val downloadedFile = tmpDir.listFiles()
                ?.filter { it.isFile && it.length() > 1024L && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?.maxByOrNull { it.length() }
                ?: error("Download completed without producing a video file.")

            val ext = downloadedFile.extension.lowercase().ifBlank { "mp4" }
            val mime = when (ext) {
                "webm" -> "video/webm"
                "mkv" -> "video/x-matroska"
                "mov" -> "video/quicktime"
                else -> "video/mp4"
            }

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "${displayTitle}_${System.currentTimeMillis()}.$ext")
                put(MediaStore.Video.Media.MIME_TYPE, mime)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/RecapStudio")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val itemUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not save video to Gallery.")

            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    FileInputStream(downloadedFile).use { input ->
                        input.copyTo(out, bufferSize = 512 * 1024)
                    }
                } ?: error("Failed writing to MediaStore.")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    resolver.update(
                        itemUri,
                        ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
                        null,
                        null,
                    )
                }
                onProgress(100)
                itemUri
            } catch (e: Exception) {
                resolver.delete(itemUri, null, null)
                throw e
            }
        } finally {
            if (activeProcessId == processId) activeProcessId = null
            tmpDir.deleteRecursively()
        }
    }

    fun cancelActiveDownload() {
        val id = activeProcessId ?: return
        runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
    }
}
