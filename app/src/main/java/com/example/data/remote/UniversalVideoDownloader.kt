package com.example.data.remote

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class VideoPlatform(val label: String, val badgeColorHex: Long) {
    BILIBILI("Bilibili", 0xFFFB7299),
    YOUTUBE("YouTube", 0xFFFF0033),
    TIKTOK("TikTok", 0xFF25F4EE),
    TELEGRAM("Telegram", 0xFF26A5E4),
    INSTAGRAM("Instagram", 0xFFE1306C),
    FACEBOOK("Facebook", 0xFF1877F2),
    X_TWITTER("X / Twitter", 0xFF9CA3AF),
    DOUYIN("Douyin", 0xFFFE2C55),
    DIRECT_MP4("Direct Video", 0xFF22C55E),
    UNIVERSAL("Web Video", 0xFFEF4444),
}

/**
 * Unified video downloader supporting Bilibili (multi-page), YouTube, TikTok, Telegram (public posts),
 * Instagram, Facebook, X/Twitter, Douyin, Vimeo, Reddit, and direct `.mp4` / media URLs.
 *
 * Uses real extraction endpoints only:
 * - Bilibili: [BilibiliService] (full multi-page + buvid guest cookies + CDN fallbacks)
 * - Telegram: Public post embed page (`?embed=1&mode=tme`) + `/s/` fallback + yt-dlp/Cobalt fallback
 * - TikTok: TikWM public JSON API (`hdplay` / `play` no-watermark MP4) with Cobalt fallback
 * - YouTube: Piped progressive MP4 API + Invidious API + Cobalt multi-instance fallback
 * - Instagram / Facebook / X / Douyin / others: Cobalt multi-instance API
 * - Direct video URLs: streaming HTTP download straight to `Movies/RecapStudio`
 */
class UniversalVideoDownloader(
    private val bilibiliService: BilibiliService = BilibiliService(),
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val userAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val cobaltInstances = listOf(
        "https://api.cobalt.tools/",
        "https://cobalt-backend.canine.tools/",
        "https://cobalt-api.kwiatekmiki.com/",
    )

    private val pipedInstances = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee",
        "https://pipedapi.r4fo.com",
    )

    private val invidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://iv.datura.network",
    )

    suspend fun testCustomServer(
        rawServerUrl: String,
        token: String = "",
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(rawServerUrl)
                ?: error("Server URL ထည့်ပေးပါ (ဥပမာ https://my-dl.onrender.com သို့ http://127.0.0.1:8080)")
            val req = Request.Builder()
                .url("$base/health")
                .header("User-Agent", userAgent)
                .apply {
                    val t = token.trim()
                    if (t.isNotBlank()) header("X-API-Key", t)
                }
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Server HTTP ${resp.code}")
                val json = JSONObject(resp.body?.string().orEmpty())
                if (!json.optBoolean("ok", false)) error("Unexpected health response from server.")
                val ver = json.optString("ytdlp_version").ifBlank { "unknown" }
                val ff = if (json.optBoolean("ffmpeg", false)) "ffmpeg OK" else "no ffmpeg"
                val auth = if (json.optBoolean("auth_required", false)) " • token on" else ""
                "Connected (yt-dlp $ver • $ff$auth)"
            }
        }
    }

    suspend fun fetchVideoInfo(
        rawInput: String,
        customServerUrl: String = "",
        customServerToken: String = "",
        context: Context? = null,
    ): BilibiliVideoInfo = withContext(Dispatchers.IO) {
        val url = extractUrl(rawInput)
            ?: error("Please paste a valid video link (YouTube / TikTok / Telegram / Bilibili / FB / IG / MP4).")

        // 1) Optional override: user's custom self-hosted yt-dlp server if configured
        val normalizedBase = normalizeServerUrl(customServerUrl)
        if (normalizedBase != null) {
            val customInfo = runCatching {
                fetchFromCustomServer(normalizedBase, customServerToken.trim(), url)
            }.getOrNull()
            if (customInfo != null) return@withContext customInfo
        }

        val platform = detectPlatform(url)
        if (platform == VideoPlatform.DIRECT_MP4) {
            val fileName = guessTitleFromUrl(url)
            return@withContext BilibiliVideoInfo(
                bvid = "direct_${url.hashCode().toUInt()}",
                title = fileName,
                coverUrl = "",
                durationSec = 0,
                pages = listOf(
                    BilibiliPage(
                        cid = 1L,
                        pageNumber = 1,
                        title = "Full Video (Direct MP4)",
                        durationSec = 0,
                        selected = true,
                        directUrl = url,
                    )
                ),
                sourceUrl = url,
                platformLabel = VideoPlatform.DIRECT_MP4.label,
            )
        }

        // 2) Bilibili native multi-page API first (supports multi-part episode selection)
        if (platform == VideoPlatform.BILIBILI) {
            val biliInfo = runCatching {
                bilibiliService.fetchVideoInfo(rawInput).copy(
                    platformLabel = VideoPlatform.BILIBILI.label,
                )
            }.getOrNull()
            if (biliInfo != null) return@withContext biliInfo
        }

        // 2b) Telegram: private t.me/c/... via signed-in TDLib; public posts via fast embed scraper (with TDLib fallback for >20MB videos)
        var telegramEmbedHint: String? = null
        var fetchTargetUrl = url
        if (platform == VideoPlatform.TELEGRAM) {
            val parsedTg = parseTelegramLink(url)
            if (parsedTg is TelegramLinkInfo.PrivateOrUnsupported) {
                if (TelegramTdLibClient.extractPrivateChannelAndPost(url) != null) {
                    if (TelegramTdLibClient.isReady()) {
                        return@withContext TelegramTdLibClient.fetchPostInfo(url)
                    } else {
                        error("Private Telegram channel/group link (t.me/c/...) ဒေါင်းရန် အောက်က 'Telegram Login (Private Links)' card တွင် သင့် Telegram အကောင့်ကို ချိတ်ဆက်ပေးပါ။")
                    }
                }
                error(parsedTg.reason)
            }
            val publicTg = parsedTg as TelegramLinkInfo.PublicPost
            fetchTargetUrl = publicTg.canonicalUrl
            val tgResult = runCatching { fetchTelegramInfo(publicTg) }
            val tgInfo = tgResult.getOrNull()?.first
            if (tgInfo != null) return@withContext tgInfo
            telegramEmbedHint = tgResult.getOrNull()?.second

            // Public video >20MB or web-embed restricted: use signed-in TDLib directly if available!
            if (TelegramTdLibClient.isReady()) {
                val tdInfo = runCatching { TelegramTdLibClient.fetchPostInfo(fetchTargetUrl) }.getOrNull()
                if (tdInfo != null) return@withContext tdInfo
            }
        }

        // 3) Default engine: Built-in on-device yt-dlp + ffmpeg (ZERO server setup required!)
        if (context != null) {
            val embeddedInfo = runCatching {
                EmbeddedYtDlpEngine.fetchVideoInfo(context, fetchTargetUrl, platform)
            }.getOrNull()
            if (embeddedInfo != null) return@withContext embeddedInfo
        }

        // 4) Fallback: public web extractors (TikWM / Piped / Invidious / Cobalt)
        when (platform) {
            VideoPlatform.TIKTOK -> fetchTikTokInfo(url)
            VideoPlatform.YOUTUBE -> fetchYouTubeInfo(url)
            VideoPlatform.TELEGRAM -> {
                val fallback = runCatching { fetchGenericCobaltInfo(fetchTargetUrl, VideoPlatform.TELEGRAM) }.getOrNull()
                fallback ?: error(
                    telegramEmbedHint
                        ?: "Telegram link ထဲမှ ဗီဒီယိုကို ရယူ၍မရပါ။ Public post ဖြစ်ကြောင်း၊ protected/restricted မဟုတ်ကြောင်း စစ်ဆေးပါ သို့မဟုတ် ဖိုင်အရွယ်အစားကြီးလွန်းပါက Telegram app မှ တိုက်ရိုက်သိမ်းပေးပါ။"
                )
            }
            else -> fetchGenericCobaltInfo(url, platform)
        }
    }

    private fun fetchFromCustomServer(
        baseUrl: String,
        token: String,
        targetUrl: String,
    ): BilibiliVideoInfo {
        val body = JSONObject().put("url", targetUrl).toString()
            .toRequestBody("application/json".toMediaType())
        val req = Request.Builder()
            .url("$baseUrl/info")
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .apply { if (token.isNotBlank()) header("X-API-Key", token) }
            .post(body)
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                val errBody = resp.body?.string().orEmpty()
                val detail = runCatching { JSONObject(errBody).optString("detail") }.getOrNull().orEmpty()
                error("Server HTTP ${resp.code}: ${detail.ifBlank { errBody.take(120) }}")
            }
            val obj = JSONObject(resp.body?.string().orEmpty())
            val id = obj.optString("id").ifBlank { targetUrl.hashCode().toUInt().toString() }
            val title = obj.optString("title").ifBlank { guessTitleFromUrl(targetUrl) }
            val cover = obj.optString("coverUrl")
            val duration = obj.optInt("durationSec", 0)
            val label = obj.optString("platformLabel").ifBlank { "Web Video" }
            val arr = obj.optJSONArray("pages") ?: JSONArray()
            val pages = buildList {
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    val pUrl = p.optString("sourceUrl").ifBlank { targetUrl }
                    val enc = URLEncoder.encode(pUrl, "UTF-8")
                    add(
                        BilibiliPage(
                            cid = p.optLong("cid", (i + 1).toLong()),
                            pageNumber = p.optInt("pageNumber", i + 1),
                            title = p.optString("title").ifBlank { "Part ${i + 1}" },
                            durationSec = p.optInt("durationSec", duration),
                            selected = true,
                            directUrl = "$baseUrl/download?url=$enc&quality=720",
                            fallbackDirectUrl = "$baseUrl/download?url=$enc&quality=360",
                        )
                    )
                }
            }.ifEmpty {
                val enc = URLEncoder.encode(targetUrl, "UTF-8")
                listOf(
                    BilibiliPage(
                        cid = 1L,
                        pageNumber = 1,
                        title = "Full Video",
                        durationSec = duration,
                        selected = true,
                        directUrl = "$baseUrl/download?url=$enc&quality=720",
                        fallbackDirectUrl = "$baseUrl/download?url=$enc&quality=360",
                    )
                )
            }
            return BilibiliVideoInfo(
                bvid = "srv_$id",
                title = title,
                coverUrl = cover,
                durationSec = duration,
                pages = pages,
                sourceUrl = targetUrl,
                platformLabel = "$label • My Server",
            )
        }
    }

    /**
     * Queue-aware downloader with real HTTP `Range` Pause/Resume, live MB/speed/ETA telemetry,
     * and optional post-download splitting (`Every N minutes` or `Custom range`).
     *
     * Returns the number of saved MP4 files in `Movies/RecapStudio`.
     */
    suspend fun downloadQueueItemWithSplit(
        context: Context,
        item: DownloadQueueItem,
        partialFile: File,
        customServerToken: String = "",
        onTelemetry: (DownloadTelemetry) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        val info = item.info
        val page = item.page
        val qn = item.qn
        val safeTitle = "${info.title}_P${page.pageNumber}"
            .replace(Regex("[^a-zA-Z0-9_\\-\\u1000-\\u109F\\u4e00-\\u9fa5]"), "_")
            .trim('_')
            .take(44)
            .ifBlank { "${info.platformLabel}_${System.currentTimeMillis() % 10000}" }

        // Authenticated TDLib or built-in yt-dlp engines save straight to MediaStore first
        if (info.bvid.startsWith("tdlib_") || page.directUrl?.startsWith("tdlib://") == true) {
            val tdUri = page.directUrl ?: error("Missing Telegram file reference.")
            val savedUri = TelegramTdLibClient.downloadToGallery(
                context = context,
                tdlibUri = tdUri,
                displayTitle = safeTitle,
            ) { pct -> onTelemetry(DownloadTelemetry(percent = pct)) }
            return@withContext maybeSplitSavedUri(context, savedUri, safeTitle, item, onTelemetry)
        }

        val isEmbeddedYtDlp = info.bvid.startsWith("ytdlp_") || page.directUrl?.startsWith("ytdlp://") == true
        if (isEmbeddedYtDlp) {
            val targetUrl = page.directUrl?.removePrefix("ytdlp://")?.takeIf { it.startsWith("http") } ?: info.sourceUrl
            val savedUri = EmbeddedYtDlpEngine.downloadToGallery(
                context = context,
                sourceUrl = targetUrl,
                displayTitle = safeTitle,
                qn = qn,
            ) { pct -> onTelemetry(DownloadTelemetry(percent = pct)) }
            return@withContext maybeSplitSavedUri(context, savedUri, safeTitle, item, onTelemetry)
        }

        // Resumable HTTP stream download (Bilibili native, Telegram embed, TikTok, YouTube, Custom Server, Direct MP4)
        val isFromCustomServer = info.bvid.startsWith("srv_") || info.platformLabel.contains("My Server")
        if (!isFromCustomServer && (info.platformLabel == VideoPlatform.BILIBILI.label || info.bvid.startsWith("BV"))) {
            bilibiliService.downloadPageToLocalFile(context, info, page, qn, partialFile, onTelemetry)
        } else {
            val candidates = linkedSetOf<String>()
            if (qn == 16 && !page.fallbackDirectUrl.isNullOrBlank()) candidates.add(page.fallbackDirectUrl)
            if (!page.directUrl.isNullOrBlank()) candidates.add(page.directUrl)
            if (!page.fallbackDirectUrl.isNullOrBlank()) candidates.add(page.fallbackDirectUrl)

            val platform = detectPlatform(info.sourceUrl)
            if (candidates.isEmpty()) {
                val qualityStr = if (qn == 64) "720" else "360"
                resolveCobaltStreamUrl(info.sourceUrl, qualityStr)?.let { candidates.add(it) }
                if (platform == VideoPlatform.YOUTUBE) {
                    extractYouTubeVideoId(info.sourceUrl)?.let { ytId ->
                        fetchYouTubeStreamsFromPipedOrInvidious(ytId, preferHd = qn == 64)?.let { res ->
                            res.first?.let { candidates.add(it) }
                            res.second?.let { candidates.add(it) }
                        }
                    }
                }
            }
            if (candidates.isEmpty()) {
                error("No downloadable video stream found for this ${info.platformLabel} link.")
            }
            val referer = when (platform) {
                VideoPlatform.TIKTOK -> "https://www.tiktok.com/"
                VideoPlatform.YOUTUBE -> "https://www.youtube.com/"
                VideoPlatform.TELEGRAM -> "https://t.me/"
                VideoPlatform.INSTAGRAM -> "https://www.instagram.com/"
                VideoPlatform.FACEBOOK -> "https://www.facebook.com/"
                else -> info.sourceUrl
            }
            val headers = buildMap {
                put("User-Agent", userAgent)
                put("Referer", referer)
                put("Accept", "*/*")
                if (isFromCustomServer && customServerToken.isNotBlank()) put("X-API-Key", customServerToken.trim())
            }
            try {
                downloadWithResumeToFile(client, candidates.toList(), partialFile, headers, onTelemetry)
            } catch (firstErr: Exception) {
                if (platform != VideoPlatform.TELEGRAM) throw firstErr
                val parsedTg = parseTelegramLink(info.sourceUrl) as? TelegramLinkInfo.PublicPost ?: throw firstErr
                val freshInfo = runCatching { fetchTelegramInfo(parsedTg).first }.getOrNull() ?: throw firstErr
                val freshUrl = freshInfo.pages.firstOrNull { it.pageNumber == page.pageNumber }?.directUrl
                    ?: freshInfo.pages.firstOrNull()?.directUrl
                    ?: throw firstErr
                partialFile.delete()
                downloadWithResumeToFile(client, listOf(freshUrl), partialFile, headers, onTelemetry)
            }
        }

        // Download finished -> either split/trim into Movies/RecapStudio OR save whole file
        val durationMs = (page.durationSec.takeIf { it > 0 } ?: info.durationSec).coerceAtLeast(0) * 1000L
        val probedDurationMs = if (durationMs > 0L) durationMs else runCatching {
            com.example.media.VideoMetadataHelper.probeVideo(context, Uri.fromFile(partialFile)).durationMs
        }.getOrDefault(0L)
        val ranges = DownloadFormatUtils.computeSplitRangesMs(
            durationMs = probedDurationMs,
            mode = item.splitMode,
            splitMinutes = item.splitMinutes,
            customStartSec = item.customStartSec,
            customEndSec = item.customEndSec,
        )

        return@withContext try {
            if (ranges.isNotEmpty()) {
                onTelemetry(
                    DownloadTelemetry(
                        percent = 99,
                        downloadedBytes = partialFile.length(),
                        totalBytes = partialFile.length(),
                        statusText = "Splitting into ${ranges.size} clip(s)...",
                    ),
                )
                val out = com.example.media.FastVideoTools.splitVideoIntoEpisodes(
                    context = context,
                    sourceUri = Uri.fromFile(partialFile),
                    baseTitle = safeTitle,
                    sourceSizeBytes = partialFile.length(),
                    rangesMs = ranges,
                ) { prog ->
                    onTelemetry(
                        DownloadTelemetry(
                            percent = prog.percent.coerceIn(0, 99),
                            downloadedBytes = prog.writtenBytes,
                            totalBytes = prog.totalBytes,
                            speedBytesPerSec = prog.speedBytesPerSec,
                            etaSeconds = prog.etaSec,
                            statusText = prog.activeLabel.ifBlank { "Splitting..." },
                        ),
                    )
                }
                out.size.coerceAtLeast(1)
            } else {
                saveLocalFileToGallery(context, partialFile, safeTitle)
                1
            }
        } finally {
            partialFile.delete()
        }
    }

    private suspend fun maybeSplitSavedUri(
        context: Context,
        savedUri: Uri,
        safeTitle: String,
        item: DownloadQueueItem,
        onTelemetry: (DownloadTelemetry) -> Unit,
    ): Int {
        if (item.splitMode == DownloadSplitMode.BY_EPISODE) return 1
        val probe = runCatching { com.example.media.VideoMetadataHelper.probeVideo(context, savedUri) }.getOrNull()
            ?: return 1
        val ranges = DownloadFormatUtils.computeSplitRangesMs(
            durationMs = probe.durationMs,
            mode = item.splitMode,
            splitMinutes = item.splitMinutes,
            customStartSec = item.customStartSec,
            customEndSec = item.customEndSec,
        )
        if (ranges.isEmpty()) return 1
        onTelemetry(DownloadTelemetry(percent = 99, statusText = "Splitting into ${ranges.size} clip(s)..."))
        val out = com.example.media.FastVideoTools.splitVideoIntoEpisodes(
            context = context,
            sourceUri = savedUri,
            baseTitle = safeTitle,
            sourceSizeBytes = probe.fileSizeBytes,
            rangesMs = ranges,
        ) { prog ->
            onTelemetry(
                DownloadTelemetry(
                    percent = prog.percent.coerceIn(0, 99),
                    downloadedBytes = prog.writtenBytes,
                    totalBytes = prog.totalBytes,
                    speedBytesPerSec = prog.speedBytesPerSec,
                    etaSeconds = prog.etaSec,
                    statusText = prog.activeLabel.ifBlank { "Splitting..." },
                ),
            )
        }
        return out.size.coerceAtLeast(1)
    }

    private fun saveLocalFileToGallery(context: Context, file: File, displayTitle: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${displayTitle}_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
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
                FileInputStream(file).use { input ->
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
            return itemUri
        } catch (e: Exception) {
            resolver.delete(itemUri, null, null)
            throw e
        }
    }

    suspend fun downloadPageToGallery(
        context: Context,
        info: BilibiliVideoInfo,
        page: BilibiliPage,
        qn: Int, // 64 = HD 720p, 16 = SD 360p
        customServerToken: String = "",
        onProgress: (Int) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        val safeTitleForFile = "${info.title}_P${page.pageNumber}"
            .replace(Regex("[^a-zA-Z0-9_\\-\\u1000-\\u109F\\u4e00-\\u9fa5]"), "_")
            .trim('_')
            .take(48)
            .ifBlank { "${info.platformLabel}_${System.currentTimeMillis() % 10000}" }

        // Route authenticated TDLib Telegram downloads directly to TelegramTdLibClient
        if (info.bvid.startsWith("tdlib_") || page.directUrl?.startsWith("tdlib://") == true) {
            val tdUri = page.directUrl ?: error("Missing Telegram file reference.")
            return@withContext TelegramTdLibClient.downloadToGallery(
                context = context,
                tdlibUri = tdUri,
                displayTitle = safeTitleForFile,
                onProgress = onProgress,
            )
        }

        // Route built-in on-device yt-dlp items directly to EmbeddedYtDlpEngine
        val isEmbeddedYtDlp = info.bvid.startsWith("ytdlp_") || page.directUrl?.startsWith("ytdlp://") == true
        if (isEmbeddedYtDlp) {
            val targetUrl = page.directUrl?.removePrefix("ytdlp://")?.takeIf { it.startsWith("http") } ?: info.sourceUrl
            return@withContext EmbeddedYtDlpEngine.downloadToGallery(
                context = context,
                sourceUrl = targetUrl,
                displayTitle = safeTitleForFile,
                qn = qn,
                onProgress = onProgress,
            )
        }

        val isFromCustomServer = info.bvid.startsWith("srv_") || info.platformLabel.contains("My Server")
        if (!isFromCustomServer && (info.platformLabel == VideoPlatform.BILIBILI.label || info.bvid.startsWith("BV"))) {
            return@withContext bilibiliService.downloadPageToGallery(context, info, page, qn, onProgress)
        }

        // Resolve fresh stream URL(s)
        val candidates = linkedSetOf<String>()
        if (qn == 16 && !page.fallbackDirectUrl.isNullOrBlank()) {
            candidates.add(page.fallbackDirectUrl)
        }
        if (!page.directUrl.isNullOrBlank()) {
            candidates.add(page.directUrl)
        }
        if (!page.fallbackDirectUrl.isNullOrBlank()) {
            candidates.add(page.fallbackDirectUrl)
        }

        // If no direct URL saved (e.g., generic Cobalt entry) or we want fresh signed URL on download
        val platform = detectPlatform(info.sourceUrl)
        if (candidates.isEmpty()) {
            val qualityStr = if (qn == 64) "720" else "360"
            resolveCobaltStreamUrl(info.sourceUrl, qualityStr)?.let { candidates.add(it) }
            if (platform == VideoPlatform.YOUTUBE) {
                extractYouTubeVideoId(info.sourceUrl)?.let { ytId ->
                    fetchYouTubeStreamsFromPipedOrInvidious(ytId, preferHd = qn == 64)?.let { res ->
                        res.first?.let { candidates.add(it) }
                        res.second?.let { candidates.add(it) }
                    }
                }
            }
        }

        if (candidates.isEmpty()) {
            error("No downloadable video stream found for this ${info.platformLabel} link.")
        }

        val safeTitle = "${info.title}_P${page.pageNumber}"
            .replace(Regex("[^a-zA-Z0-9_\\-\\u1000-\\u109F\\u4e00-\\u9fa5]"), "_")
            .trim('_')
            .take(48)
            .ifBlank { "${info.platformLabel}_${System.currentTimeMillis() % 10000}" }

        val referer = when (platform) {
            VideoPlatform.TIKTOK -> "https://www.tiktok.com/"
            VideoPlatform.YOUTUBE -> "https://www.youtube.com/"
            VideoPlatform.TELEGRAM -> "https://t.me/"
            VideoPlatform.INSTAGRAM -> "https://www.instagram.com/"
            VideoPlatform.FACEBOOK -> "https://www.facebook.com/"
            else -> info.sourceUrl
        }
        val apiKeyHeader = if (isFromCustomServer) customServerToken.trim() else ""

        try {
            downloadDirectUrlToGallery(
                context = context,
                candidateUrls = candidates.toList(),
                displayTitle = safeTitle,
                referer = referer,
                apiKeyHeader = apiKeyHeader,
                onProgress = onProgress,
            )
        } catch (firstErr: Exception) {
            // Telegram signed CDN URLs expire quickly; re-scrape fresh URL once on failure.
            if (platform != VideoPlatform.TELEGRAM) throw firstErr
            val parsedTg = parseTelegramLink(info.sourceUrl) as? TelegramLinkInfo.PublicPost ?: throw firstErr
            val freshInfo = runCatching { fetchTelegramInfo(parsedTg).first }.getOrNull() ?: throw firstErr
            val freshPage = freshInfo.pages.firstOrNull { it.pageNumber == page.pageNumber }
                ?: freshInfo.pages.firstOrNull()
                ?: throw firstErr
            val freshUrl = freshPage.directUrl?.takeIf { it.isNotBlank() } ?: throw firstErr
            downloadDirectUrlToGallery(
                context = context,
                candidateUrls = listOf(freshUrl),
                displayTitle = safeTitle,
                referer = referer,
                apiKeyHeader = apiKeyHeader,
                onProgress = onProgress,
            )
        }
    }

    private fun fetchTelegramInfo(post: TelegramLinkInfo.PublicPost): Pair<BilibiliVideoInfo?, String?> {
        var lastHint: String? = null

        val embedHtml = fetchHtml(post.embedUrl, referer = "https://t.me/")
        if (embedHtml != null) {
            val parsedEmbed = parseTelegramEmbedHtml(embedHtml, post.channel, post.postId, post.canonicalUrl)
            if (parsedEmbed.info != null) {
                return parsedEmbed.info to null
            }
            if (!parsedEmbed.errorHint.isNullOrBlank()) {
                lastHint = parsedEmbed.errorHint
            }
        }

        // Secondary fallback: public channel web preview page sliced to the exact data-post block
        val previewHtml = fetchHtml(post.previewPageUrl, referer = "https://t.me/")
        if (previewHtml != null) {
            val sliced = sliceTelegramPostBlock(previewHtml, post.channel, post.postId)
            if (sliced != null) {
                val parsedSlice = parseTelegramEmbedHtml(sliced, post.channel, post.postId, post.canonicalUrl)
                if (parsedSlice.info != null) {
                    return parsedSlice.info to null
                }
                if (lastHint.isNullOrBlank() && !parsedSlice.errorHint.isNullOrBlank()) {
                    lastHint = parsedSlice.errorHint
                }
            }
        }

        return null to lastHint
    }

    private fun fetchHtml(url: String, referer: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Referer", referer)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun fetchTikTokInfo(url: String): BilibiliVideoInfo {
        // Primary: TikWM public no-watermark API
        val encoded = URLEncoder.encode(url, "UTF-8")
        val tikWmErr = runCatching {
            val req = Request.Builder()
                .url("https://www.tikwm.com/api/?url=$encoded&hd=1")
                .header("User-Agent", userAgent)
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("TikWM HTTP ${resp.code}")
                val json = JSONObject(resp.body?.string().orEmpty())
                if (json.optInt("code", -1) != 0) {
                    error(json.optString("msg", "TikTok video unavailable"))
                }
                val data = json.getJSONObject("data")
                val id = data.optString("id").ifBlank { url.hashCode().toUInt().toString() }
                val title = data.optString("title").trim().ifBlank { "TikTok_$id" }.take(80)
                val duration = data.optInt("duration", 0)
                val cover = data.optString("cover").replace("http://", "https://")
                val hdUrl = data.optString("hdplay").takeIf { it.startsWith("http") }
                val sdUrl = data.optString("play").takeIf { it.startsWith("http") }
                val primary = hdUrl ?: sdUrl ?: error("No MP4 stream returned by TikTok API.")
                return BilibiliVideoInfo(
                    bvid = "tt_$id",
                    title = title,
                    coverUrl = cover,
                    durationSec = duration,
                    pages = listOf(
                        BilibiliPage(
                            cid = id.toLongOrNull() ?: 1L,
                            pageNumber = 1,
                            title = if (hdUrl != null) "No-Watermark HD MP4" else "No-Watermark MP4",
                            durationSec = duration,
                            selected = true,
                            directUrl = primary,
                            fallbackDirectUrl = sdUrl,
                        )
                    ),
                    sourceUrl = url,
                    platformLabel = VideoPlatform.TIKTOK.label,
                )
            }
        }.exceptionOrNull()

        // Fallback: Cobalt API
        val cobaltUrl = resolveCobaltStreamUrl(url, "720")
        if (!cobaltUrl.isNullOrBlank()) {
            return BilibiliVideoInfo(
                bvid = "tt_${url.hashCode().toUInt()}",
                title = guessTitleFromUrl(url).ifBlank { "TikTok Video" },
                coverUrl = "",
                durationSec = 0,
                pages = listOf(
                    BilibiliPage(
                        cid = 1L,
                        pageNumber = 1,
                        title = "TikTok MP4 (No Watermark)",
                        durationSec = 0,
                        selected = true,
                        directUrl = cobaltUrl,
                    )
                ),
                sourceUrl = url,
                platformLabel = VideoPlatform.TIKTOK.label,
            )
        }

        error("TikTok download failed: ${tikWmErr?.localizedMessage ?: "Service temporarily unavailable."}")
    }

    private fun fetchYouTubeInfo(url: String): BilibiliVideoInfo {
        val videoId = extractYouTubeVideoId(url)
            ?: return fetchGenericCobaltInfo(url, VideoPlatform.YOUTUBE)

        var title = "YouTube_$videoId"
        var durationSec = 0
        var coverUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        var hdStream: String? = null
        var sdStream: String? = null

        // Try Piped API instances for metadata + progressive MP4 streams
        for (base in pipedInstances) {
            val ok = runCatching {
                val req = Request.Builder()
                    .url("$base/streams/$videoId")
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    obj.optString("title").takeIf { it.isNotBlank() }?.let { title = it }
                    durationSec = obj.optInt("duration", 0)
                    obj.optString("thumbnailUrl").takeIf { it.startsWith("http") }?.let { coverUrl = it }

                    val streams = obj.optJSONArray("videoStreams") ?: JSONArray()
                    val progressive = mutableListOf<Pair<Int, String>>()
                    for (i in 0 until streams.length()) {
                        val s = streams.optJSONObject(i) ?: continue
                        if (s.optBoolean("videoOnly", true)) continue
                        val sUrl = s.optString("url")
                        val mime = s.optString("mimeType")
                        if (!sUrl.startsWith("http") || (!mime.contains("mp4") && !s.optString("format").equals("MPEG_4", true))) {
                            continue
                        }
                        val h = s.optInt("height", 0).takeIf { it > 0 }
                            ?: Regex("(\\d{3,4})p").find(s.optString("quality"))?.groupValues?.getOrNull(1)?.toIntOrNull()
                            ?: 0
                        progressive.add(h to sUrl)
                    }
                    if (progressive.isNotEmpty()) {
                        val sorted = progressive.sortedByDescending { it.first }
                        hdStream = sorted.firstOrNull { it.first in 480..1080 }?.second ?: sorted.first().second
                        sdStream = sorted.firstOrNull { it.first in 240..480 }?.second ?: sorted.last().second
                        true
                    } else false
                }
            }.getOrDefault(false)
            if (ok) break
        }

        // Fallback: Invidious progressive MP4 formatStreams
        if (hdStream == null) {
            for (base in invidiousInstances) {
                val ok = runCatching {
                    val req = Request.Builder()
                        .url("$base/api/v1/videos/$videoId")
                        .header("User-Agent", userAgent)
                        .header("Accept", "application/json")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use false
                        val obj = JSONObject(resp.body?.string().orEmpty())
                        obj.optString("title").takeIf { it.isNotBlank() }?.let { title = it }
                        durationSec = obj.optInt("lengthSeconds", durationSec)
                        val fmts = obj.optJSONArray("formatStreams") ?: JSONArray()
                        val progressive = mutableListOf<Pair<Int, String>>()
                        for (i in 0 until fmts.length()) {
                            val f = fmts.optJSONObject(i) ?: continue
                            val type = f.optString("type")
                            val fUrl = f.optString("url")
                            if (fUrl.startsWith("http") && type.contains("video/mp4", true)) {
                                val h = Regex("(\\d{3,4})p").find(f.optString("qualityLabel"))?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 360
                                progressive.add(h to fUrl)
                            }
                        }
                        if (progressive.isNotEmpty()) {
                            val sorted = progressive.sortedByDescending { it.first }
                            hdStream = sorted.first().second
                            sdStream = sorted.last().second
                            true
                        } else false
                    }
                }.getOrDefault(false)
                if (ok) break
            }
        }

        // Fallback: Cobalt API
        if (hdStream == null) {
            hdStream = resolveCobaltStreamUrl(url, "720")
            if (sdStream == null && hdStream != null) {
                sdStream = resolveCobaltStreamUrl(url, "360") ?: hdStream
            }
        }

        if (hdStream == null) {
            error("YouTube stream unavailable right now (region/VPN or rate limit). Please try again or switch VPN.")
        }

        return BilibiliVideoInfo(
            bvid = "yt_$videoId",
            title = title,
            coverUrl = coverUrl,
            durationSec = durationSec,
            pages = listOf(
                BilibiliPage(
                    cid = videoId.hashCode().toLong(),
                    pageNumber = 1,
                    title = "YouTube MP4 Video",
                    durationSec = durationSec,
                    selected = true,
                    directUrl = hdStream,
                    fallbackDirectUrl = sdStream,
                )
            ),
            sourceUrl = url,
            platformLabel = VideoPlatform.YOUTUBE.label,
        )
    }

    private fun fetchYouTubeStreamsFromPipedOrInvidious(videoId: String, preferHd: Boolean): Pair<String?, String?>? {
        for (base in pipedInstances) {
            val res = runCatching {
                val req = Request.Builder()
                    .url("$base/streams/$videoId")
                    .header("User-Agent", userAgent)
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val streams = JSONObject(resp.body?.string().orEmpty()).optJSONArray("videoStreams") ?: return@use null
                    val list = mutableListOf<Pair<Int, String>>()
                    for (i in 0 until streams.length()) {
                        val s = streams.optJSONObject(i) ?: continue
                        if (s.optBoolean("videoOnly", true)) continue
                        val sUrl = s.optString("url")
                        if (!sUrl.startsWith("http")) continue
                        val h = s.optInt("height", 360)
                        list.add(h to sUrl)
                    }
                    if (list.isEmpty()) null else {
                        val sorted = list.sortedByDescending { it.first }
                        if (preferHd) sorted.first().second to sorted.last().second
                        else sorted.last().second to sorted.first().second
                    }
                }
            }.getOrNull()
            if (res != null) return res
        }
        return null
    }

    private fun fetchGenericCobaltInfo(url: String, platform: VideoPlatform): BilibiliVideoInfo {
        val hdStream = resolveCobaltStreamUrl(url, "720")
            ?: error("Could not extract downloadable video from this ${platform.label} link. Try checking VPN or using a direct MP4 link.")
        val guessed = guessTitleFromUrl(url).ifBlank { "${platform.label} Video" }
        return BilibiliVideoInfo(
            bvid = "${platform.name.lowercase()}_${url.hashCode().toUInt()}",
            title = guessed,
            coverUrl = "",
            durationSec = 0,
            pages = listOf(
                BilibiliPage(
                    cid = 1L,
                    pageNumber = 1,
                    title = "${platform.label} MP4",
                    durationSec = 0,
                    selected = true,
                    directUrl = hdStream,
                )
            ),
            sourceUrl = url,
            platformLabel = platform.label,
        )
    }

    private fun resolveCobaltStreamUrl(targetUrl: String, videoQuality: String): String? {
        val payload = JSONObject().apply {
            put("url", targetUrl)
            put("videoQuality", videoQuality)
            put("downloadMode", "auto")
            put("youtubeVideoCodec", "h264")
        }.toString()
        val mediaType = "application/json".toMediaType()

        for (endpoint in cobaltInstances) {
            val found = runCatching {
                val req = Request.Builder()
                    .url(endpoint)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", userAgent)
                    .post(payload.toRequestBody(mediaType))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val status = obj.optString("status")
                    if (status == "redirect" || status == "tunnel") {
                        obj.optString("url").takeIf { it.startsWith("http") }
                    } else if (status == "picker") {
                        val picker = obj.optJSONArray("picker")
                        if (picker != null && picker.length() > 0) {
                            picker.optJSONObject(0)?.optString("url")?.takeIf { it.startsWith("http") }
                        } else null
                    } else {
                        null
                    }
                }
            }.getOrNull()
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    private suspend fun downloadDirectUrlToGallery(
        context: Context,
        candidateUrls: List<String>,
        displayTitle: String,
        referer: String,
        apiKeyHeader: String = "",
        onProgress: (Int) -> Unit,
    ): Uri {
        val tmpFile = File(context.cacheDir, "uni_dl_${System.currentTimeMillis()}.mp4")
        if (tmpFile.exists()) tmpFile.delete()

        try {
            var downloaded = false
            var lastError = ""
            for (streamUrl in candidateUrls) {
                currentCoroutineContext().ensureActive()
                try {
                    val req = Request.Builder()
                        .url(streamUrl)
                        .header("User-Agent", userAgent)
                        .header("Referer", referer)
                        .header("Accept", "*/*")
                        .apply { if (apiKeyHeader.isNotBlank()) header("X-API-Key", apiKeyHeader) }
                        .get()
                        .build()

                    client.newCall(req).execute().use { resp ->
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
                        val total = body.contentLength()
                        val buf = ByteArray(256 * 1024)
                        var copied = 0L
                        var lastPct = -1

                        body.byteStream().use { input ->
                            FileOutputStream(tmpFile).use { out ->
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val read = input.read(buf)
                                    if (read <= 0) break
                                    out.write(buf, 0, read)
                                    copied += read
                                    if (total > 0L) {
                                        val pct = ((copied * 100L) / total).toInt().coerceIn(0, 99)
                                        if (pct != lastPct) {
                                            lastPct = pct
                                            onProgress(pct)
                                        }
                                    }
                                }
                                out.flush()
                            }
                        }
                        if (tmpFile.exists() && tmpFile.length() > 1024L) {
                            downloaded = true
                        }
                    }
                    if (downloaded) break
                } catch (e: Exception) {
                    lastError = e.localizedMessage ?: "Download error"
                }
            }

            if (!downloaded) {
                error("Download failed (${lastError.ifBlank { "no stream available" }}).")
            }

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "${displayTitle}_${System.currentTimeMillis()}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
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
                    FileInputStream(tmpFile).use { input ->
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
                return itemUri
            } catch (e: Exception) {
                resolver.delete(itemUri, null, null)
                throw e
            }
        } finally {
            tmpFile.delete()
        }
    }

    companion object {
        fun normalizeServerUrl(raw: String): String? {
            val cleaned = raw.trim().trimEnd('/')
            if (cleaned.isBlank()) return null
            return if (cleaned.startsWith("http://", ignoreCase = true) ||
                cleaned.startsWith("https://", ignoreCase = true)
            ) {
                cleaned
            } else {
                "https://$cleaned"
            }
        }

        fun detectPlatform(rawInput: String): VideoPlatform {
            val lower = rawInput.trim().lowercase()
            return when {
                lower.contains("bilibili.com") ||
                    lower.contains("b23.tv") ||
                    lower.contains("bili2233.cn") ||
                    Regex("bv[0-9a-z]{10}", RegexOption.IGNORE_CASE).containsMatchIn(rawInput) -> VideoPlatform.BILIBILI
                lower.contains("youtube.com") || lower.contains("youtu.be") -> VideoPlatform.YOUTUBE
                lower.contains("tiktok.com") -> VideoPlatform.TIKTOK
                lower.contains("douyin.com") -> VideoPlatform.DOUYIN
                Regex("(?:^|[\\s(])(?:https?://)?(?:www\\.)?(?:t\\.me|telegram\\.me|telegram\\.dog)/", RegexOption.IGNORE_CASE)
                    .containsMatchIn(rawInput) -> VideoPlatform.TELEGRAM
                lower.contains("instagram.com") -> VideoPlatform.INSTAGRAM
                lower.contains("facebook.com") || lower.contains("fb.watch") -> VideoPlatform.FACEBOOK
                lower.contains("twitter.com") || lower.contains("x.com") -> VideoPlatform.X_TWITTER
                Regex("\\.(mp4|m4v|webm|mov)(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(lower) -> VideoPlatform.DIRECT_MP4
                else -> VideoPlatform.UNIVERSAL
            }
        }

        fun extractUrl(text: String): String? {
            val trimmed = text.trim()
            val fullMatch = Regex("https?://[^\\s\\u3000]+").find(trimmed)
            val candidate = if (fullMatch != null) {
                fullMatch.value
            } else {
                val bareTg = Regex(
                    "(?:^|[\\s(])((?:www\\.)?(?:t\\.me|telegram\\.me|telegram\\.dog)/[^\\s\\u3000]+)",
                    RegexOption.IGNORE_CASE,
                ).find(trimmed)?.groupValues?.getOrNull(1) ?: return null
                "https://$bareTg"
            }
            return candidate.trimEnd(']', ')', '}', ',', '.', ';', '!', '?', '。', '，', '；', '။', '၊', '"', '\'')
        }

        sealed class TelegramLinkInfo {
            data class PublicPost(
                val channel: String,
                val postId: String,
                val canonicalUrl: String,
                val embedUrl: String,
                val previewPageUrl: String,
                val singleOnly: Boolean,
            ) : TelegramLinkInfo()

            data class PrivateOrUnsupported(val reason: String) : TelegramLinkInfo()
        }

        data class TelegramEmbedParseResult(
            val info: BilibiliVideoInfo?,
            val errorHint: String? = null,
        )

        fun parseTelegramLink(rawUrl: String): TelegramLinkInfo {
            val normalized = extractUrl(rawUrl) ?: return TelegramLinkInfo.PrivateOrUnsupported(
                "Telegram link ပုံစံ မမှန်ပါ။ (ဥပမာ https://t.me/channelname/123)"
            )
            val afterScheme = normalized.substringAfter("://", "")
            val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
                .lowercase().removePrefix("www.")
            if (authority != "t.me" && authority != "telegram.me" && authority != "telegram.dog") {
                return TelegramLinkInfo.PrivateOrUnsupported(
                    "Telegram link ပုံစံ မမှန်ပါ။ (ဥပမာ https://t.me/channelname/123)"
                )
            }
            val rest = afterScheme.substringAfter('/', "").substringBefore('#')
            val pathPart = rest.substringBefore('?')
            val queryPart = rest.substringAfter('?', "")
            val segments = pathPart.split('/').filter { it.isNotBlank() }

            if (segments.isEmpty()) {
                return TelegramLinkInfo.PrivateOrUnsupported(
                    "ဗီဒီယိုပါတဲ့ Telegram post link အပြည့်အစုံ ထည့်ပေးပါ (ဥပမာ https://t.me/channelname/123)။"
                )
            }

            val first = segments[0]
            val firstLower = first.lowercase()
            if (firstLower == "c") {
                return TelegramLinkInfo.PrivateOrUnsupported(
                    "Private Telegram channel/group link (t.me/c/...) ကို login မပါဘဲ ဒေါင်းလို့မရပါ။ Public channel post link (https://t.me/channelname/123) ကို သုံးပေးပါ။"
                )
            }
            if (first.startsWith("+") || firstLower == "joinchat") {
                return TelegramLinkInfo.PrivateOrUnsupported(
                    "Telegram invite link (t.me/+... / joinchat) သည် private ဖြစ်သဖြင့် ဒေါင်းလို့မရပါ။ Public post link ကို သုံးပေးပါ။"
                )
            }

            val channel: String
            val postId: String
            if (firstLower == "s" && segments.size >= 3) {
                channel = segments[1]
                postId = segments[2]
            } else if (segments.size >= 2) {
                channel = segments[0]
                postId = segments[1]
            } else {
                return TelegramLinkInfo.PrivateOrUnsupported(
                    "ဗီဒီယိုပါတဲ့ Telegram post link အပြည့်အစုံ ထည့်ပေးပါ (ဥပမာ https://t.me/$first/123)။"
                )
            }

            if (!Regex("^[A-Za-z0-9_]{3,64}$").matches(channel) || !Regex("^\\d+$").matches(postId)) {
                return TelegramLinkInfo.PrivateOrUnsupported(
                    "Public Telegram video post link ဖြစ်ရန် လိုအပ်ပါသည် (ဥပမာ https://t.me/channelname/123)။"
                )
            }

            val singleOnly = queryPart.split('&').any { it == "single" || it.startsWith("single=") }
            val canonical = if (singleOnly) {
                "https://t.me/$channel/$postId?single"
            } else {
                "https://t.me/$channel/$postId"
            }
            val embed = buildString {
                append("https://t.me/").append(channel).append('/').append(postId).append("?embed=1&mode=tme")
                if (singleOnly) append("&single=1")
            }
            return TelegramLinkInfo.PublicPost(
                channel = channel,
                postId = postId,
                canonicalUrl = canonical,
                embedUrl = embed,
                previewPageUrl = "https://t.me/s/$channel/$postId",
                singleOnly = singleOnly,
            )
        }

        internal fun sliceTelegramPostBlock(html: String, channel: String, postId: String): String? {
            val targetRegex = Regex(
                """data-post\s*=\s*["']${Regex.escape("$channel/$postId")}["']""",
                RegexOption.IGNORE_CASE,
            )
            val match = targetRegex.find(html) ?: return null
            val start = match.range.first
            val nextPost = Regex("""data-post\s*=\s*["'][^"']+["']""", RegexOption.IGNORE_CASE)
                .find(html, match.range.last + 1)
            val end = nextPost?.range?.first ?: html.length
            return html.substring(start, end)
        }

        internal fun parseTelegramEmbedHtml(
            html: String,
            channel: String,
            postId: String,
            canonicalUrl: String,
        ): TelegramEmbedParseResult {
            val videoUrls = linkedSetOf<String>()
            val videoTagRegex = Regex("""<video\b[^>]*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val srcAttrRegex = Regex("""\b(?:data-)?src\s*=\s*["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
            val sourceTagRegex = Regex("""<source\b[^>]*\bsrc\s*=\s*["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)

            for (m in videoTagRegex.findAll(html)) {
                val src = srcAttrRegex.find(m.value)?.groupValues?.getOrNull(1)
                if (!src.isNullOrBlank()) {
                    videoUrls.add(decodeHtmlEntities(src))
                }
            }
            if (videoUrls.isEmpty()) {
                for (m in sourceTagRegex.findAll(html)) {
                    val src = m.groupValues.getOrNull(1)
                    if (!src.isNullOrBlank()) {
                        videoUrls.add(decodeHtmlEntities(src))
                    }
                }
            }

            if (videoUrls.isEmpty()) {
                val lower = html.lowercase()
                val hint = when {
                    lower.contains("media is too big") || lower.contains("too big") ->
                        "ဒီ Telegram ဗီဒီယိုက 20MB ထက်ကြီးလို့ Telegram web မှ တိုက်ရိုက်မပေးပါ။ အပေါ်က 'Sign in (t.me/c & >20MB)' ကိုနှိပ်ပြီး Telegram အကောင့်ချိတ်ရင် ဒီ app ထဲမှာပဲ တိုက်ရိုက်ဒေါင်းလို့ရပါတယ် (သို့) Telegram app မှ သိမ်းပြီး Import လုပ်ပေးပါ။"
                    lower.contains("not found") || lower.contains("doesn't exist") || lower.contains("post not found") ->
                        "ဒီ Telegram post ကို မတွေ့ပါ (သို့) ဖျက်ထား/private ဖြစ်နေနိုင်ပါသည်။"
                    lower.contains("saving content") || lower.contains("protected") || lower.contains("not supported") ->
                        "ဒီ Telegram post ကို content protection သို့မဟုတ် web playback ကန့်သတ်ထားသဖြင့် ဒေါင်းလို့မရပါ။"
                    lower.contains("tgme_widget_message_video_player") || lower.contains("tgme_widget_message_video") ->
                        "Telegram web embed မှ ဒီဗီဒီယို၏ stream URL ကို မပေးပါ (ဖိုင်ကြီးလွန်းခြင်း/restricted ဖြစ်နိုင်သည်)။"
                    else -> null
                }
                return TelegramEmbedParseResult(info = null, errorHint = hint)
            }

            val durations = Regex(
                """<time\b[^>]*class\s*=\s*["'][^"']*message_video_duration[^"']*["'][^>]*>\s*([^<]+?)\s*</time>""",
                RegexOption.IGNORE_CASE,
            ).findAll(html).map { parseDurationSeconds(it.groupValues[1]) }.toList()

            val thumb = Regex(
                """tgme_widget_message_video_thumb[^>]*style\s*=\s*["'][^"']*background-image\s*:\s*url\(\s*['"]?(https?://[^'")\s]+)""",
                RegexOption.IGNORE_CASE,
            ).find(html)?.groupValues?.getOrNull(1)
                ?: extractMetaContent(html, "og:image")
                ?: ""

            val authorName = Regex(
                """tgme_widget_message_author_name[^>]*>.*?<span[^>]*>(.*?)</span>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            ).find(html)?.groupValues?.getOrNull(1)
                ?.let { stripHtmlToText(it) }
                ?.takeIf { it.isNotBlank() }
                ?: extractMetaContent(html, "og:title")?.takeIf { it.isNotBlank() }
                ?: channel

            val postText = Regex(
                """<div\b[^>]*class\s*=\s*["'][^"']*tgme_widget_message_text[^"']*["'][^>]*>(.*?)</div>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            ).find(html)?.groupValues?.getOrNull(1)
                ?.let { stripHtmlToText(it) }
                ?.takeIf { it.isNotBlank() }
                ?: extractMetaContent(html, "og:description")?.takeIf { it.isNotBlank() }
                ?: ""

            val cleanTitle = if (postText.isNotBlank()) {
                val firstLine = postText.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
                "$authorName - ${firstLine.take(60)}".trim(' ', '-')
            } else {
                "$authorName #$postId"
            }.take(96)

            val urlList = videoUrls.toList()
            val pages = urlList.mapIndexed { idx, streamUrl ->
                val partDuration = durations.getOrNull(idx) ?: 0
                BilibiliPage(
                    cid = "${channel}_${postId}_$idx".hashCode().toLong(),
                    pageNumber = idx + 1,
                    title = if (urlList.size > 1) "Telegram Video ${idx + 1}" else "Telegram MP4 Video",
                    durationSec = partDuration,
                    selected = true,
                    directUrl = streamUrl,
                )
            }

            return TelegramEmbedParseResult(
                info = BilibiliVideoInfo(
                    bvid = "tg_${channel}_$postId",
                    title = cleanTitle.ifBlank { "Telegram_$postId" },
                    coverUrl = decodeHtmlEntities(thumb),
                    durationSec = durations.firstOrNull() ?: 0,
                    pages = pages,
                    sourceUrl = canonicalUrl,
                    platformLabel = VideoPlatform.TELEGRAM.label,
                ),
            )
        }

        private fun extractMetaContent(html: String, propertyName: String): String? {
            val escaped = Regex.escape(propertyName)
            val pattern1 = Regex(
                """<meta\b[^>]*property\s*=\s*["']$escaped["'][^>]*content\s*=\s*["']([^"']*)["']""",
                RegexOption.IGNORE_CASE,
            )
            val pattern2 = Regex(
                """<meta\b[^>]*content\s*=\s*["']([^"']*)["'][^>]*property\s*=\s*["']$escaped["']""",
                RegexOption.IGNORE_CASE,
            )
            val raw = pattern1.find(html)?.groupValues?.getOrNull(1)
                ?: pattern2.find(html)?.groupValues?.getOrNull(1)
                ?: return null
            return decodeHtmlEntities(raw).trim().takeIf { it.isNotBlank() }
        }

        private fun stripHtmlToText(raw: String): String {
            return decodeHtmlEntities(
                raw.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
                    .replace(Regex("""<[^>]+>"""), "")
            ).replace(Regex("""[ \t]+"""), " ").trim()
        }

        private fun decodeHtmlEntities(input: String): String {
            if (!input.contains('&')) return input
            var out = input
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&#039;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ")
            out = Regex("""&#x([0-9a-fA-F]+);""").replace(out) { m ->
                m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
            }
            out = Regex("""&#(\d+);""").replace(out) { m ->
                m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
            }
            return out
        }

        internal fun parseDurationSeconds(text: String): Int {
            val parts = text.trim().split(':').mapNotNull { it.toIntOrNull() }
            return when (parts.size) {
                2 -> parts[0] * 60 + parts[1]
                3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                else -> 0
            }.coerceAtLeast(0)
        }

        fun extractYouTubeVideoId(url: String): String? {
            val patterns = listOf(
                Regex("""(?:youtu\.be/|youtube\.com/(?:shorts/|embed/|live/))([A-Za-z0-9_-]{11})"""),
                Regex("""[?&]v=([A-Za-z0-9_-]{11})"""),
            )
            for (p in patterns) {
                val id = p.find(url)?.groupValues?.getOrNull(1)
                if (!id.isNullOrBlank()) return id
            }
            return null
        }

        internal fun guessTitleFromUrl(url: String): String {
            val cleaned = url.substringBefore('?').substringBefore('#').trimEnd('/')
            val last = cleaned.substringAfterLast('/')
                .removeSuffix(".mp4")
                .removeSuffix(".m4v")
                .removeSuffix(".webm")
                .removeSuffix(".mov")
            return last.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").trim('_').take(48)
                .ifBlank { "Web_Video" }
        }
    }
}
