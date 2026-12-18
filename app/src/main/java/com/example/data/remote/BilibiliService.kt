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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class BilibiliPage(
    val cid: Long,
    val pageNumber: Int,
    val title: String,
    val durationSec: Int,
    val selected: Boolean = true,
)

data class BilibiliVideoInfo(
    val bvid: String,
    val title: String,
    val coverUrl: String,
    val durationSec: Int,
    val pages: List<BilibiliPage>,
    val sourceUrl: String,
)

class BilibiliService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val userAgent =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    suspend fun fetchVideoInfo(rawInput: String): BilibiliVideoInfo = withContext(Dispatchers.IO) {
        val url = extractUrl(rawInput)
            ?: error("Please paste a valid Bilibili or b23.tv link.")

        val resolvedUrl = resolveRedirectsIfNeeded(url)
        val bvid = extractBvid(resolvedUrl)
            ?: error("Could not find a Bilibili BV video ID in this link.")

        val apiReq = Request.Builder()
            .url("https://api.bilibili.com/x/web-interface/view?bvid=$bvid")
            .header("User-Agent", userAgent)
            .header("Referer", "https://www.bilibili.com/")
            .get()
            .build()

        client.newCall(apiReq).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                error("Bilibili API returned HTTP ${response.code}")
            }
            val root = JSONObject(raw)
            val code = root.optInt("code", -1)
            if (code != 0) {
                error("Bilibili error ($code): ${root.optString("message", "Unable to fetch video")}")
            }
            val data = root.getJSONObject("data")
            val title = data.optString("title").ifBlank { bvid }
            val cover = data.optString("pic").replace("http://", "https://")
            val totalDuration = data.optInt("duration", 0)
            val pagesArr = data.optJSONArray("pages")

            val pages = buildList {
                if (pagesArr != null && pagesArr.length() > 0) {
                    for (i in 0 until pagesArr.length()) {
                        val p = pagesArr.getJSONObject(i)
                        add(
                            BilibiliPage(
                                cid = p.optLong("cid"),
                                pageNumber = p.optInt("page", i + 1),
                                title = p.optString("part").ifBlank { "Part ${i + 1}" },
                                durationSec = p.optInt("duration", totalDuration),
                            )
                        )
                    }
                } else {
                    add(
                        BilibiliPage(
                            cid = data.optLong("cid"),
                            pageNumber = 1,
                            title = "Part 1",
                            durationSec = totalDuration,
                        )
                    )
                }
            }

            BilibiliVideoInfo(
                bvid = bvid,
                title = title,
                coverUrl = cover,
                durationSec = totalDuration,
                pages = pages,
                sourceUrl = resolvedUrl,
            )
        }
    }

    suspend fun downloadPageToGallery(
        context: Context,
        info: BilibiliVideoInfo,
        page: BilibiliPage,
        qn: Int, // 64 = 720p, 16 = 360p
        onProgress: (Int) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        val playUrlApi =
            "https://api.bilibili.com/x/player/playurl?bvid=${info.bvid}&cid=${page.cid}&qn=$qn&fnval=1&platform=html5&high_quality=1"

        val streamUrl = client.newCall(
            Request.Builder()
                .url(playUrlApi)
                .header("User-Agent", userAgent)
                .header("Referer", "https://www.bilibili.com/video/${info.bvid}")
                .get()
                .build()
        ).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Bilibili stream lookup failed (${resp.code})")
            val root = JSONObject(raw)
            if (root.optInt("code", -1) != 0) {
                error("Stream unavailable: ${root.optString("message", "Unknown error")}")
            }
            val durl = root.getJSONObject("data").optJSONArray("durl")
                ?: error("No downloadable MP4 stream returned by Bilibili.")
            if (durl.length() == 0) error("Empty stream list returned.")
            durl.getJSONObject(0).getString("url")
        }

        val tmpFile = File(context.cacheDir, "bili_${info.bvid}_p${page.pageNumber}.mp4")
        if (tmpFile.exists()) tmpFile.delete()

        try {
            val dlReq = Request.Builder()
                .url(streamUrl)
                .header("User-Agent", userAgent)
                .header("Referer", "https://www.bilibili.com/video/${info.bvid}")
                .get()
                .build()

            client.newCall(dlReq).execute().use { resp ->
                if (!resp.isSuccessful) error("Download failed (HTTP ${resp.code})")
                val body = resp.body ?: error("Empty download response")
                val total = body.contentLength()
                val buf = ByteArray(128 * 1024)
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
            }

            val safeTitle = "${info.title}_P${page.pageNumber}"
                .replace(Regex("[^a-zA-Z0-9_\\-\\u4e00-\\u9fa5]"), "_")
                .take(48)
                .ifBlank { "${info.bvid}_P${page.pageNumber}" }

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "${safeTitle}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/RecapStudio")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val itemUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not save video to Gallery.")

            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(tmpFile).use { input ->
                    input.copyTo(out, bufferSize = 256 * 1024)
                }
            } ?: error("Failed writing to MediaStore.")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(
                    itemUri,
                    ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
                    null,
                    null
                )
            }
            onProgress(100)
            itemUri
        } finally {
            tmpFile.delete()
        }
    }

    private fun extractUrl(text: String): String? {
        val match = Regex("https?://[^\\s\\u3000]+").find(text.trim())
        return match?.value
    }

    private fun resolveRedirectsIfNeeded(url: String): String {
        if (!url.contains("b23.tv", ignoreCase = true)) return url
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .get()
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                resp.request.url.toString()
            }
        }.getOrDefault(url)
    }

    private fun extractBvid(url: String): String? {
        val match = Regex("(BV[0-9A-Za-z]{10})").find(url)
        return match?.groupValues?.getOrNull(1)
    }
}
