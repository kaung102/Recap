package com.example.data.remote

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class StoryVerdict(val labelMm: String, val labelEn: String) {
    MUST_RECAP("ကြည့်ချင်မယ် (လုပ်သင့်)", "Strong Recap Pick"),
    MAYBE("အသင့်အတင့်", "Moderate Appeal"),
    SKIP("မကြည့်ချင်လောက် (ရှောင်သင့်)", "Low Appeal — Skip"),
}

data class StoryEvaluationResult(
    val url: String,
    val title: String,
    val platform: String,
    val durationSec: Int,
    val score: Int,
    val verdict: StoryVerdict,
    val summaryMm: String,
    val hookPotentialMm: String,
    val detectedGenres: List<String>,
    val targetAudienceMm: String,
    val whyWatch: List<String>,
    val whySkip: List<String>,
    val recapAngleMm: String,
    val suggestedTitlesMm: List<String>,
)

data class StoryRecommendation(
    val title: String,
    val burmeseTitle: String,
    val genre: String,
    val formatType: String,
    val interestScore: Int,
    val synopsisMm: String,
    val whyPopularMm: String,
    val searchQuery: String,
    val youtubeSearchUrl: String,
    val bilibiliSearchUrl: String,
)

data class StoryGenrePreset(
    val id: String,
    val labelMm: String,
    val labelEn: String,
    val queryHint: String,
)

object StoryPickerPresets {
    val genres: List<StoryGenrePreset> = listOf(
        StoryGenrePreset("system", "စနစ် (System)", "System", "Chinese donghua / drama with overpowered System awakening, level up, rewards"),
        StoryGenrePreset("gods", "နတ်ဘုရား / ကျင့်စဉ်", "Gods / Cultivation", "Cultivation, immortal god realm, martial arts god descending, xianxia donghua"),
        StoryGenrePreset("revenge", "လက်စားချေ", "Revenge", "Revenge drama, betrayed protagonist comes back stronger, satisfying payback"),
        StoryGenrePreset("regression", "ပြန်မွေးဖွား", "Regression / Rebirth", "Reborn 10 years earlier, time regression, knows the future, second chance"),
        StoryGenrePreset("apocalypse", "ကမ္ဘာပျက်", "Apocalypse / Survival", "Zombie apocalypse, shelter building, ice age survival, hoarding supplies"),
        StoryGenrePreset("scifi", "သိပ္ပံ (Sci-Fi)", "Sci-Fi / Mecha", "Future tech, AI rebellion, space survival, mecha war movie/donghua"),
        StoryGenrePreset("romance", "အချစ်", "Romance", "CEO secret identity romance, contract marriage, emotional C-drama"),
        StoryGenrePreset("horror", "သရဲ / ထိတ်လန့်", "Horror / Mystery", "Supernatural thriller, haunted rules game, eerie mystery recap"),
    )

    fun buildYoutubeSearchUrl(query: String): String {
        val enc = URLEncoder.encode(query.trim(), "UTF-8")
        return "https://www.youtube.com/results?search_query=$enc"
    }

    fun buildBilibiliSearchUrl(query: String): String {
        val enc = URLEncoder.encode(query.trim(), "UTF-8")
        return "https://www.bilibili.tv/en/search-result?q=$enc"
    }
}

class StoryPickerService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val candidateModels = listOf(
        "gemini-2.5-flash",
        "gemini-3-flash-preview",
        "gemini-3.5-flash-lite",
        "gemini-2.5-flash-lite",
    )

    companion object {
        private val SHARE_TITLE_BRACKET_REGEX = Regex("""^\s*[\[\【]([^\]\】]{4,300})[\]\】]""")
        private val TRAILING_PLATFORM_SUFFIX_REGEX = Regex("""\s*[-–—|]\s*(?:bilibili|哔哩哔哩|b站|youtube|tiktok|douyin)\s*$""", RegexOption.IGNORE_CASE)

        /**
         * Extracts a clean http/https (or bare t.me) URL and an optional share-sheet title
         * from pasted text such as "[Everyone survives ...-bilibili] https://b23.tv/Dp9mxJb".
         */
        internal fun parseShareInput(rawInput: String): Pair<String?, String> {
            val trimmed = rawInput.trim()
            val url = UniversalVideoDownloader.extractUrl(trimmed)
            val bracketTitle = SHARE_TITLE_BRACKET_REGEX.find(trimmed)
                ?.groupValues?.getOrNull(1)
                ?.let { TRAILING_PLATFORM_SUFFIX_REGEX.replace(it, "").trim() }
                .orEmpty()
            val fallbackTitle = if (bracketTitle.isNotBlank()) {
                bracketTitle
            } else if (url != null) {
                trimmed.replace(url, "")
                    .trim(' ', '\n', '\r', '-', '|', '[', ']', '【', '】')
                    .let { TRAILING_PLATFORM_SUFFIX_REGEX.replace(it, "").trim() }
                    .takeIf { it.length >= 6 && !it.startsWith("http", ignoreCase = true) }
                    .orEmpty()
            } else {
                ""
            }
            return url to fallbackTitle
        }
    }

    /**
     * Evaluates any video URL or pasted share text (e.g. Bilibili "[Title-bilibili] https://b23.tv/...")
     * for Burmese YouTube/TikTok recap appeal (0–100 score, verdict, strengths/risks, hook potential, and titles).
     */
    suspend fun evaluateLink(
        context: Context,
        apiKeys: List<String>,
        rawUrl: String,
    ): Result<StoryEvaluationResult> = withContext(Dispatchers.IO) {
        runCatching {
            val (extractedUrl, shareTitleHint) = parseShareInput(rawUrl)
            val cleanUrl = extractedUrl ?: error(
                "ကျေးဇူးပြု၍ http:// သို့မဟုတ် https:// ပါသော Link (သို့) Share စာသား ထည့်ပါ။"
            )
            val orderedKeys = GeminiKeyPool.orderedCandidates(apiKeys)
            require(orderedKeys.isNotEmpty()) {
                "Settings ထဲမှာ GEMINI_API_KEY အရင်ထည့်ပေးပါ။"
            }

            // Best-effort metadata fetch via built-in yt-dlp, then light HTML meta fallback.
            val platform = UniversalVideoDownloader.detectPlatform(cleanUrl)
            val ytDlpInfo = runCatching {
                EmbeddedYtDlpEngine.fetchVideoInfo(context, cleanUrl, platform)
            }.getOrNull()

            var title = ytDlpInfo?.title.orEmpty()
            var durationSec = ytDlpInfo?.durationSec ?: 0
            var description = ""
            if (title.isBlank()) {
                val (htmlTitle, htmlDesc) = fetchHtmlMeta(cleanUrl)
                title = htmlTitle
                description = htmlDesc
            }
            if (title.isBlank() && shareTitleHint.isNotBlank()) {
                title = shareTitleHint
            }
            if (description.isBlank() && shareTitleHint.isNotBlank() && shareTitleHint != title) {
                description = shareTitleHint
            }
            if (title.isBlank()) {
                title = cleanUrl.substringAfter("://").substringBefore("?").take(120)
            }

            val prompt = buildString {
                appendLine("You are an experienced Burmese YouTube & TikTok Movie/Donghua Recap Producer.")
                appendLine("Evaluate whether viewers will genuinely WANT TO WATCH a Burmese recap of this video or skip it.")
                appendLine()
                appendLine("VIDEO METADATA:")
                appendLine("- URL: $cleanUrl")
                appendLine("- Platform: ${platform.label}")
                appendLine("- Title: $title")
                if (durationSec > 0) appendLine("- Duration: ${durationSec / 60}m ${durationSec % 60}s")
                if (description.isNotBlank()) appendLine("- Description: ${description.take(700)}")
                appendLine()
                appendLine("Return ONLY valid JSON (no markdown fences) matching this exact schema:")
                appendLine(
                    """
                    {
                      "score": 82,
                      "verdict": "MUST_RECAP",
                      "summaryMm": "ဇာတ်လမ်းအကျဉ်းနှင့် စိတ်ဝင်စားစရာအချက် (Burmese, 1-2 sentences)",
                      "hookPotentialMm": "ပထမ ၅ စက္ကန့်အတွင်း ပရိသတ်ကို ဆွဲဆောင်နိုင်မည့်အချက် (Burmese)",
                      "detectedGenres": ["System", "Cultivation"],
                      "targetAudienceMm": "ဘယ်လိုပရိသတ်တွေ ကြည့်မလဲ (Burmese)",
                      "whyWatch": ["အချက် ၁ (Burmese)", "အချက် ၂", "အချက် ၃"],
                      "whySkip": ["အားနည်းချက် သို့မဟုတ် သတိထားစရာ ၁ (Burmese)", "အချက် ၂"],
                      "recapAngleMm": "ဘယ်ရှုထောင့်ကနေ ပြန်ပြောရင် View ပိုတက်မလဲ (Burmese)",
                      "suggestedTitlesMm": ["ခေါင်းစဉ် ၁", "ခေါင်းစဉ် ၂", "ခေါင်းစဉ် ၃"]
                    }
                    """.trimIndent()
                )
                appendLine("verdict MUST be one of: MUST_RECAP (score >= 72), MAYBE (48..71), SKIP (< 48).")
            }

            val rawJson = callGeminiWithFailover(orderedKeys, prompt)
            val obj = JSONObject(extractJsonObject(rawJson))
            val score = obj.optInt("score", 50).coerceIn(0, 100)
            val verdict = when (obj.optString("verdict").uppercase()) {
                "MUST_RECAP" -> StoryVerdict.MUST_RECAP
                "SKIP" -> StoryVerdict.SKIP
                else -> when {
                    score >= 72 -> StoryVerdict.MUST_RECAP
                    score >= 48 -> StoryVerdict.MAYBE
                    else -> StoryVerdict.SKIP
                }
            }
            StoryEvaluationResult(
                url = cleanUrl,
                title = title,
                platform = platform.label,
                durationSec = durationSec,
                score = score,
                verdict = verdict,
                summaryMm = obj.optString("summaryMm").ifBlank { obj.optString("summary") },
                hookPotentialMm = obj.optString("hookPotentialMm"),
                detectedGenres = jsonStringList(obj.optJSONArray("detectedGenres")),
                targetAudienceMm = obj.optString("targetAudienceMm"),
                whyWatch = jsonStringList(obj.optJSONArray("whyWatch")),
                whySkip = jsonStringList(obj.optJSONArray("whySkip")),
                recapAngleMm = obj.optString("recapAngleMm"),
                suggestedTitlesMm = jsonStringList(obj.optJSONArray("suggestedTitlesMm")),
            )
        }
    }

    /**
     * Finds high-performing real donghua, drama, anime, or movie ideas matching any requested
     * genre or Burmese/English keyword (e.g. "System", "နတ်ဘုရား", "Revenge").
     */
    suspend fun findStoriesByGenre(
        apiKeys: List<String>,
        genreLabel: String,
        genreHint: String,
        customQuery: String = "",
    ): Result<List<StoryRecommendation>> = withContext(Dispatchers.IO) {
        runCatching {
            val orderedKeys = GeminiKeyPool.orderedCandidates(apiKeys)
            require(orderedKeys.isNotEmpty()) {
                "Settings ထဲမှာ GEMINI_API_KEY အရင်ထည့်ပေးပါ။"
            }

            val queryTopic = customQuery.trim().ifBlank { genreLabel }
            val prompt = buildString {
                appendLine("You are a Burmese YouTube Movie/Donghua Recap trend researcher.")
                appendLine("Recommend 8 REAL, well-known, engaging movies, C-dramas, anime, or 3D donghua that fit this genre/request:")
                appendLine("- Requested genre/topic: $queryTopic")
                if (genreHint.isNotBlank()) appendLine("- Style details: $genreHint")
                appendLine("Focus on titles that are genuinely exciting to recap in Burmese and perform strongly on YouTube/TikTok.")
                appendLine("Do NOT invent fake titles.")
                appendLine()
                appendLine("Return ONLY valid JSON (no markdown fences) matching:")
                appendLine(
                    """
                    {
                      "stories": [
                        {
                          "title": "Exact English or original title",
                          "burmeseTitle": "မြန်မာလို ဆွဲဆောင်မှုရှိသော နာမည်",
                          "genre": "System / Cultivation",
                          "formatType": "3D Donghua",
                          "interestScore": 90,
                          "synopsisMm": "ဇာတ်လမ်းအကျဉ်း (Burmese, 1-2 sentences)",
                          "whyPopularMm": "ဘာကြောင့် ပရိသတ် ကြိုက်မလဲ (Burmese)",
                          "searchQuery": "clean YouTube/Bilibili search query for finding full episodes or recap clip"
                        }
                      ]
                    }
                    """.trimIndent()
                )
            }

            val rawJson = callGeminiWithFailover(orderedKeys, prompt)
            val root = JSONObject(extractJsonObject(rawJson))
            val arr = root.optJSONArray("stories") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    if (title.isBlank()) continue
                    val sq = o.optString("searchQuery").trim().ifBlank { "$title donghua full" }
                    add(
                        StoryRecommendation(
                            title = title,
                            burmeseTitle = o.optString("burmeseTitle").trim().ifBlank { title },
                            genre = o.optString("genre").trim().ifBlank { queryTopic },
                            formatType = o.optString("formatType").trim().ifBlank { "Series" },
                            interestScore = o.optInt("interestScore", 75).coerceIn(1, 100),
                            synopsisMm = o.optString("synopsisMm").trim(),
                            whyPopularMm = o.optString("whyPopularMm").trim(),
                            searchQuery = sq,
                            youtubeSearchUrl = StoryPickerPresets.buildYoutubeSearchUrl(sq),
                            bilibiliSearchUrl = StoryPickerPresets.buildBilibiliSearchUrl(sq),
                        )
                    )
                }
            }.ifEmpty { error("ရှာဖွေမှု ရလဒ် မရရှိပါ။ နောက်တစ်ကြိမ် ထပ်စမ်းကြည့်ပါ။") }
        }
    }

    private fun fetchHtmlMeta(url: String): Pair<String, String> = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use "" to ""
            val html = resp.body?.string().orEmpty().take(120_000)
            val ogTitle = Regex(
                """<meta[^>]*property=["']og:title["'][^>]*content=["']([^"']+)["']""",
                RegexOption.IGNORE_CASE
            ).find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val htmlTitle = Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val ogDesc = Regex(
                """<meta[^>]*property=["']og:description["'][^>]*content=["']([^"']+)["']""",
                RegexOption.IGNORE_CASE
            ).find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            decodeHtmlEntities(ogTitle.ifBlank { htmlTitle }) to decodeHtmlEntities(ogDesc)
        }
    }.getOrDefault("" to "")

    private fun decodeHtmlEntities(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun callGeminiWithFailover(keys: List<String>, prompt: String): String {
        var lastErr: Throwable? = null
        for (key in keys) {
            for (modelId in candidateModels) {
                try {
                    val body = JSONObject().apply {
                        put(
                            "contents",
                            JSONArray().put(
                                JSONObject().apply {
                                    put("role", "user")
                                    put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                                }
                            )
                        )
                        put(
                            "generationConfig",
                            JSONObject().apply {
                                put("responseMimeType", "application/json")
                                put("temperature", 0.45)
                            }
                        )
                    }
                    val req = Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$key")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val raw = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            val errMsg = runCatching {
                                JSONObject(raw).optJSONObject("error")?.optString("message")
                            }.getOrNull().orEmpty().ifBlank { raw }
                            error("Gemini HTTP ${resp.code} ($modelId): $errMsg")
                        }
                        val root = JSONObject(raw)
                        val text = root.optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                            ?.optJSONObject(0)
                            ?.optString("text")
                            .orEmpty()
                        if (text.isNotBlank()) {
                            GeminiKeyPool.markSuccess(key)
                            return text
                        }
                        error("Empty response from $modelId")
                    }
                } catch (e: Exception) {
                    lastErr = e
                    val msg = e.message.orEmpty()
                    GeminiKeyPool.recordError(key, msg)
                    if (GeminiKeyPool.shouldFailoverToNextKey(msg)) {
                        break // move immediately to next key
                    }
                }
            }
        }
        throw (lastErr ?: IllegalStateException("Gemini request failed across configured keys."))
    }

    private fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotBlank()) add(s)
            }
        }
    }
}
