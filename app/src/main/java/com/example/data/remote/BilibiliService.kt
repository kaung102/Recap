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
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class BilibiliPage(
    val cid: Long,
    val pageNumber: Int,
    val title: String,
    val durationSec: Int,
    val selected: Boolean = true,
    val directUrl: String? = null,
    val fallbackDirectUrl: String? = null,
)

data class BilibiliVideoInfo(
    val bvid: String,
    val title: String,
    val coverUrl: String,
    val durationSec: Int,
    val pages: List<BilibiliPage>,
    val sourceUrl: String,
    val platformLabel: String = "Bilibili",
)

class BilibiliService {

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    private val cookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val host = url.host
            val existing = cookieStore.getOrPut(host) { mutableListOf() }
            synchronized(existing) {
                cookies.forEach { incoming ->
                    existing.removeAll { it.name == incoming.name }
                    existing.add(incoming)
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val out = mutableListOf<Cookie>()
            cookieStore.forEach { (host, list) ->
                if (url.host == host || url.host.endsWith(".$host") || host.endsWith("bilibili.com")) {
                    synchronized(list) { out.addAll(list) }
                }
            }
            return out
        }
    }

    private val client = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val desktopUserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    @Volatile
    private var cachedBuvid3: String = ""

    @Volatile
    private var cachedBuvid4: String = ""

    private fun buildCookieHeader(): String {
        val parts = mutableListOf<String>()
        if (cachedBuvid3.isNotBlank()) parts.add("buvid3=$cachedBuvid3")
        if (cachedBuvid4.isNotBlank()) parts.add("buvid4=$cachedBuvid4")
        return parts.joinToString("; ")
    }

    private fun Request.Builder.withBilibiliHeaders(referer: String = "https://www.bilibili.com/"): Request.Builder {
        header("User-Agent", desktopUserAgent)
        header("Referer", referer)
        header("Origin", "https://www.bilibili.com")
        header("Accept", "application/json, text/plain, */*")
        header("Accept-Language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")
        val cookie = buildCookieHeader()
        if (cookie.isNotBlank()) {
            header("Cookie", cookie)
        }
        return this
    }

    private fun ensureGuestCookies(forceRefresh: Boolean = false) {
        if (!forceRefresh && cachedBuvid3.isNotBlank()) return
        runCatching {
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/frontend/finger/spi")
                .header("User-Agent", desktopUserAgent)
                .header("Referer", "https://www.bilibili.com/")
                .header("Accept", "application/json, text/plain, */*")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val data = JSONObject(body).optJSONObject("data")
                    val b3 = data?.optString("b_3").orEmpty()
                    val b4 = data?.optString("b_4").orEmpty()
                    if (b3.isNotBlank()) cachedBuvid3 = b3
                    if (b4.isNotBlank()) cachedBuvid4 = b4
                }
            }
        }
    }

    suspend fun fetchVideoInfo(rawInput: String): BilibiliVideoInfo = withContext(Dispatchers.IO) {
        val url = extractUrl(rawInput)
            ?: error("Please paste a valid Bilibili or b23.tv link.")

        ensureGuestCookies(forceRefresh = false)

        val resolvedUrl = resolveRedirectsIfNeeded(url)
        val bvid = extractBvid(resolvedUrl) ?: extractBvid(rawInput)
            ?: error("Could not find a Bilibili BV video ID in this link.")

        // Primary: official /x/web-interface/view with buvid3/buvid4 guest cookies + 1 retry on 412
        var lastCode = 0
        for (attempt in 0..1) {
            if (attempt == 1) ensureGuestCookies(forceRefresh = true)
            val apiReq = Request.Builder()
                .url("https://api.bilibili.com/x/web-interface/view?bvid=$bvid")
                .withBilibiliHeaders("https://www.bilibili.com/video/$bvid/")
                .get()
                .build()

            val info = client.newCall(apiReq).execute().use { response ->
                lastCode = response.code
                val raw = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    parseViewResponse(raw, bvid, resolvedUrl)
                } else {
                    null
                }
            }
            if (info != null) return@withContext info
            if (lastCode != 412 && lastCode != 403 && lastCode != 429) break
        }

        // Fallback: /x/player/pagelist (lighter endpoint, rarely blocked by 412) + HTML title scrape
        val fallbackInfo = fetchViaPagelistFallback(bvid, resolvedUrl)
        if (fallbackInfo != null) return@withContext fallbackInfo

        error("Bilibili API returned HTTP $lastCode. Try pasting the full BV link or disabling VPN.")
    }

    private fun parseViewResponse(
        raw: String,
        bvid: String,
        resolvedUrl: String,
    ): BilibiliVideoInfo {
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

        return BilibiliVideoInfo(
            bvid = bvid,
            title = title,
            coverUrl = cover,
            durationSec = totalDuration,
            pages = pages,
            sourceUrl = resolvedUrl,
        )
    }

    private fun fetchViaPagelistFallback(bvid: String, resolvedUrl: String): BilibiliVideoInfo? {
        val pageReq = Request.Builder()
            .url("https://api.bilibili.com/x/player/pagelist?bvid=$bvid&jsonp=jsonp")
            .withBilibiliHeaders("https://www.bilibili.com/video/$bvid/")
            .get()
            .build()

        val pages = runCatching {
            client.newCall(pageReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                if (root.optInt("code", -1) != 0) return@use emptyList()
                val arr = root.optJSONArray("data") ?: return@use emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val p = arr.getJSONObject(i)
                        add(
                            BilibiliPage(
                                cid = p.optLong("cid"),
                                pageNumber = p.optInt("page", i + 1),
                                title = p.optString("part").ifBlank { "Part ${i + 1}" },
                                durationSec = p.optInt("duration", 0),
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())

        if (pages.isEmpty()) return null

        val scrapedTitle = runCatching {
            val htmlReq = Request.Builder()
                .url("https://www.bilibili.com/video/$bvid/")
                .withBilibiliHeaders("https://www.bilibili.com/")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .get()
                .build()
            client.newCall(htmlReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use bvid
                val html = resp.body?.string().orEmpty()
                val titleMatch = Regex("<meta[^>]+property=\"og:title\"[^>]+content=\"([^\"]+)\"").find(html)
                    ?: Regex("<title[^>]*>([^<]+)</title>").find(html)
                titleMatch?.groupValues?.getOrNull(1)
                    ?.replace("_哔哩哔哩_bilibili", "")
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: bvid
            }
        }.getOrDefault(bvid)

        return BilibiliVideoInfo(
            bvid = bvid,
            title = scrapedTitle,
            coverUrl = "",
            durationSec = pages.sumOf { it.durationSec },
            pages = pages,
            sourceUrl = resolvedUrl,
        )
    }

    suspend fun downloadPageToGallery(
        context: Context,
        info: BilibiliVideoInfo,
        page: BilibiliPage,
        qn: Int, // 64 = 720p, 16 = 360p
        onProgress: (Int) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        ensureGuestCookies(forceRefresh = false)
        val candidateUrls = resolveStreamCandidates(info.bvid, page.cid, qn)
        if (candidateUrls.isEmpty()) {
            error("No downloadable MP4 stream returned by Bilibili.")
        }

        val tmpFile = File(context.cacheDir, "bili_${info.bvid}_p${page.pageNumber}.mp4")
        if (tmpFile.exists()) tmpFile.delete()

        try {
            var downloaded = false
            var lastHttpCode = 0
            var lastError: String? = null

            for (streamUrl in candidateUrls) {
                currentCoroutineContext().ensureActive()
                try {
                    val dlReq = Request.Builder()
                        .url(streamUrl)
                        .header("User-Agent", desktopUserAgent)
                        .header("Referer", "https://www.bilibili.com/video/${info.bvid}/")
                        .header("Origin", "https://www.bilibili.com")
                        .header("Accept", "*/*")
                        .get()
                        .build()

                    client.newCall(dlReq).execute().use { resp ->
                        lastHttpCode = resp.code
                        if (!resp.isSuccessful) {
                            lastError = "HTTP ${resp.code}"
                            return@use
                        }
                        val body = resp.body ?: run {
                            lastError = "Empty download response"
                            return@use
                        }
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
                        if (tmpFile.exists() && tmpFile.length() > 1024L) {
                            downloaded = true
                        }
                    }
                    if (downloaded) break
                } catch (e: Exception) {
                    lastError = e.localizedMessage
                }
            }

            if (!downloaded) {
                error("Download failed (${lastError ?: "HTTP $lastHttpCode"}).")
            }

            val safeTitle = "${info.title}_P${page.pageNumber}"
                .replace(Regex("[^a-zA-Z0-9_\\-\\u4e00-\\u9fa5]"), "_")
                .trim('_')
                .take(48)
                .ifBlank { "${info.bvid}_P${page.pageNumber}" }

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "${safeTitle}_${System.currentTimeMillis()}.mp4")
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
            } catch (e: Exception) {
                resolver.delete(itemUri, null, null)
                throw e
            }
        } finally {
            tmpFile.delete()
        }
    }

    private fun resolveStreamCandidates(bvid: String, cid: Long, requestedQn: Int): List<String> {
        val urls = linkedSetOf<String>()
        val queries = listOf(
            "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=$requestedQn&fnval=1&platform=html5&high_quality=1",
            "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=$requestedQn&fnval=1&fourk=1",
            "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=32&fnval=1&platform=html5&high_quality=1",
            "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=16&fnval=1&platform=html5",
        )

        for (api in queries) {
            runCatching {
                client.newCall(
                    Request.Builder()
                        .url(api)
                        .withBilibiliHeaders("https://www.bilibili.com/video/$bvid/")
                        .get()
                        .build()
                ).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val root = JSONObject(resp.body?.string().orEmpty())
                    if (root.optInt("code", -1) != 0) return@use
                    val durl: JSONArray = root.optJSONObject("data")?.optJSONArray("durl") ?: return@use
                    if (durl.length() == 0) return@use
                    val first = durl.getJSONObject(0)
                    first.optString("url").takeIf { it.isNotBlank() }?.let { urls.add(it) }
                    val backups = first.optJSONArray("backup_url")
                    if (backups != null) {
                        for (i in 0 until backups.length()) {
                            backups.optString(i).takeIf { it.isNotBlank() }?.let { urls.add(it) }
                        }
                    }
                }
            }
            if (urls.isNotEmpty()) break
        }
        return urls.toList()
    }

    private fun extractUrl(text: String): String? {
        val match = Regex("https?://[^\\s\\u3000]+").find(text.trim()) ?: return null
        return match.value.trimEnd(']', ')', '}', ',', '.', ';', '!', '?', '。', '，', '；', '"', '\'')
    }

    private fun resolveRedirectsIfNeeded(url: String): String {
        if (!url.contains("b23.tv", ignoreCase = true) && !url.contains("bili2233.cn", ignoreCase = true)) {
            return url
        }
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", desktopUserAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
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
