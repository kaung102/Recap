package com.example.data.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class ThumbnailGenre(
    val id: String,
    val emoji: String,
    val label: String,
    val promptStyle: String,
) {
    ACTION_SYSTEM(
        "action_system",
        "⚔️",
        "Action / System",
        "epic action fantasy game-system aesthetic, glowing holographic status aura, dramatic energy slashes, lightning sparks",
    ),
    REVENGE(
        "revenge",
        "🔥",
        "လက်စားချေ / Revenge",
        "dark dramatic revenge aesthetic, fiery crimson embers, intense heroic gaze, explosive orange-black contrast",
    ),
    MURIM(
        "murim",
        "🐉",
        "သိုင်းလောက / Murim",
        "3D Chinese Donghua Xianxia Murim cultivation movie poster, ancient glowing pagoda and flying swords, swirling golden qi dragon energy, dramatic dark storm clouds and ethereal moonlight",
    ),
    ROMANCE(
        "romance",
        "💖",
        "အချစ် / Romance",
        "dreamy cinematic anime/donghua romance lighting, warm rose-gold bokeh, drifting cherry blossoms, emotional close-up",
    ),
    COMEDY(
        "comedy",
        "😂",
        "ဟာသတိုင် (Anime)",
        "vibrant energetic anime comedy poster, expressive dynamic poses, punchy warm colors, playful burst lighting",
    ),
    MYSTERY(
        "mystery",
        "🕵️",
        "သည်းထိတ်ရင်ဖို / Mystery",
        "moody suspense thriller poster, misty neon shadows, cold teal and warm amber rim light, mysterious atmosphere",
    );

    companion object {
        fun byId(id: String): ThumbnailGenre = entries.firstOrNull { it.id == id } ?: MURIM
    }
}

enum class ThumbnailTextPosition(
    val id: String,
    val label: String,
) {
    BOTTOM_CENTER("bottom_center", "အောက်ခြေ (Bottom Center)"),
    TOP_LEFT("top_left", "ဘယ်ဘက်အပေါ် (Top Left)"),
    TOP_RIGHT("top_right", "ညာဘက်အပေါ် (Top Right)"),
    CENTER("center", "အလယ် (Center)"),
    BOTTOM_LEFT("bottom_left", "အောက်ဘယ် (Bottom Left)");

    companion object {
        fun byId(id: String): ThumbnailTextPosition = entries.firstOrNull { it.id == id } ?: BOTTOM_CENTER
    }
}

data class YouTubeMetadataResult(
    val title: String,
    val description: String,
)

internal data class DiscoveredGeminiModels(
    val textModels: List<String>,
    val imageModels: List<String>,
    val fetchedAtMs: Long,
)

class GeminiThumbnailService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val modelCache = ConcurrentHashMap<String, DiscoveredGeminiModels>()

    private val fallbackTextModels = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3-flash-preview",
        "gemini-3.8-flash",
        "gemini-4-hydrogen",
        "gemini-2.5-flash",
    )

    private val fallbackImageModels = listOf(
        "gemini-nano-banana-3",
        "gemini-3.1-flash-image",
        "gemini-3.1-flash-lite-image",
        "gemini-3-pro-image",
        "gemini-2.5-flash-image",
    )

    private fun discoverModels(apiKey: String): DiscoveredGeminiModels {
        val now = System.currentTimeMillis()
        val cacheKey = apiKey.takeLast(12)
        val cached = modelCache[cacheKey]
        if (cached != null && now - cached.fetchedAtMs < 15 * 60_000L) {
            return cached
        }

        val fetched = runCatching {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models?key=$apiKey")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val raw = resp.body?.string().orEmpty()
                parseDiscoveredModels(raw)
            }
        }.getOrNull()

        val textList = buildList {
            fetched?.textModels?.forEach { if (!contains(it)) add(it) }
            fallbackTextModels.forEach { if (!contains(it)) add(it) }
        }
        val imageList = buildList {
            fetched?.imageModels?.forEach { if (!contains(it)) add(it) }
            fallbackImageModels.forEach { if (!contains(it)) add(it) }
        }

        return DiscoveredGeminiModels(
            textModels = textList,
            imageModels = imageList,
            fetchedAtMs = now,
        ).also { modelCache[cacheKey] = it }
    }

    suspend fun generate15Titles(
        apiKey: String,
        referenceBitmaps: List<Bitmap>,
        genre: ThumbnailGenre,
    ): List<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "GEMINI_API_KEY မရှိသေးပါ။ Settings မှာ အရင်ထည့်ပေးပါ။" }
        require(referenceBitmaps.isNotEmpty()) { "ပုံ (သို့) Video Frame အနည်းဆုံး ၁ ပုံ ရွေးပေးပါ။" }

        val parts = JSONArray().apply {
            referenceBitmaps.take(4).forEach { bmp ->
                put(bitmapToInlinePart(bmp, maxDim = 768, quality = 80))
            }
            put(
                JSONObject().put(
                    "text",
                    """
                    You are a viral Burmese YouTube Movie Recap / Donghua thumbnail copywriter.
                    Analyze the attached frames carefully (characters, weapons, aura, monsters, setting, conflict, emotion).
                    Ignore any watermarks, logos, or existing subtitles in the frames.
                    Genre: ${genre.label} (${genre.promptStyle}).

                    Generate EXACTLY 15 catchy, high-CTR Burmese thumbnail titles (ခေါင်းစဉ် ၁၅ ခု).
                    Rules:
                    - Write in natural, exciting spoken Burmese (မြန်မာစကားပြော/ရုပ်ရှင်အကျဉ်းပုံစံ).
                    - Short and punchy for thumbnails (about 6–14 Burmese words each).
                    - Return ONLY a JSON object in this exact shape (no markdown fences):
                    {"titles": ["...", "...", ...]}
                    """.trimIndent(),
                )
            )
        }

        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.9)
                    put("responseMimeType", "application/json")
                },
            )
        }.toString()

        val models = discoverModels(cleanKey).textModels
        var lastError: Throwable? = null
        for (model in models.take(6)) {
            try {
                val raw = postGenerateContent(cleanKey, model, body)
                val text = extractFirstText(raw)
                val parsed = parseTitlesResponse(text)
                if (parsed.isNotEmpty()) return@withContext parsed.take(15)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("ခေါင်းစဉ် ၁၅ ခု ထုတ်လုပ်မရပါ။")
    }

    /**
     * Generates a brand-new, story-matched 16:9 3D Donghua Poster image using Gemini native
     * image generation. First extracts a clean visual story brief from the video frames
     * (explicitly discarding subtitles, timestamps, and watermarks), then paints a completely
     * original poster matching the story.
     */
    suspend fun generate3dDonghuaPoster(
        apiKey: String,
        referenceBitmaps: List<Bitmap>,
        genre: ThumbnailGenre,
        selectedTitle: String,
    ): Bitmap = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "GEMINI_API_KEY မရှိသေးပါ။ Settings မှာ အရင်ထည့်ပေးပါ။" }
        require(referenceBitmaps.isNotEmpty()) { "ပုံ (သို့) Video Frame အနည်းဆုံး ၁ ပုံ ရွေးပေးပါ။" }

        val discovered = discoverModels(cleanKey)
        val storySceneBrief = runCatching {
            buildStoryScenePrompt(cleanKey, discovered.textModels, referenceBitmaps, genre, selectedTitle)
        }.getOrDefault("")

        val effectivePrompt = buildPosterGenerationPrompt(genre, selectedTitle, storySceneBrief)

        val parts = JSONArray().apply {
            referenceBitmaps.take(3).forEach { bmp ->
                put(bitmapToInlinePart(bmp, maxDim = 768, quality = 80))
            }
            put(JSONObject().put("text", effectivePrompt))
        }

        val bodyWithAspect = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put(
                "generationConfig",
                JSONObject().apply {
                    put("responseModalities", JSONArray().put("IMAGE").put("TEXT"))
                    put("imageConfig", JSONObject().put("aspectRatio", "16:9"))
                },
            )
        }.toString()

        val bodySimple = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put(
                "generationConfig",
                JSONObject().apply {
                    put("responseModalities", JSONArray().put("IMAGE").put("TEXT"))
                },
            )
        }.toString()

        var lastError: Throwable? = null
        for (model in discovered.imageModels.take(6)) {
            try {
                val raw = try {
                    postGenerateContent(cleanKey, model, bodyWithAspect)
                } catch (e: Exception) {
                    val msg = e.message.orEmpty()
                    if (msg.contains("imageConfig", ignoreCase = true) || msg.contains("aspectRatio", ignoreCase = true) || msg.contains("HTTP 400")) {
                        postGenerateContent(cleanKey, model, bodySimple)
                    } else {
                        throw e
                    }
                }
                val bmp = extractFirstImageBitmap(raw)
                if (bmp != null) return@withContext bmp
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException(
            lastError?.localizedMessage?.take(260)
                ?: "AI Image Generation model မရရှိနိုင်သေးပါ။ Gemini API Key မှာ Image Generation access စစ်ဆေးပေးပါ။",
        )
    }

    private fun buildStoryScenePrompt(
        apiKey: String,
        textModels: List<String>,
        referenceBitmaps: List<Bitmap>,
        genre: ThumbnailGenre,
        selectedTitle: String,
    ): String {
        val parts = JSONArray().apply {
            referenceBitmaps.take(4).forEach { bmp ->
                put(bitmapToInlinePart(bmp, maxDim = 640, quality = 75))
            }
            put(
                JSONObject().put(
                    "text",
                    """
                    Analyze these video frames and describe ONE epic, dramatic movie-poster scene in English that captures the STORY and main characters (NOT copying any frame layout).
                    Ignore all subtitles, Chinese/Burmese text, UI icons, and watermarks completely.
                    Genre: ${genre.label}. Title mood: "$selectedTitle".
                    Describe in 2-3 vivid sentences:
                    - Main protagonist(s) appearance, clothing, weapon/power, dynamic pose, facial emotion
                    - Supporting hero/heroine or villain/monster silhouette in the background
                    - Epic environment, dramatic lighting, glowing energy/effects, color palette
                    Return ONLY the English scene description, no preamble.
                    """.trimIndent(),
                )
            )
        }
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put("generationConfig", JSONObject().put("temperature", 0.7))
        }.toString()

        for (model in textModels.take(3)) {
            val res = runCatching {
                extractFirstText(postGenerateContent(apiKey, model, body))
            }.getOrNull().orEmpty()
            if (res.length >= 25) return res.take(700)
        }
        return ""
    }

    suspend fun generateYoutubeMetadata(
        apiKey: String,
        referenceBitmaps: List<Bitmap>,
        genre: ThumbnailGenre,
        selectedTitle: String,
    ): YouTubeMetadataResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "GEMINI_API_KEY မရှိသေးပါ။ Settings မှာ အရင်ထည့်ပေးပါ။" }

        val parts = JSONArray().apply {
            referenceBitmaps.take(2).forEach { bmp ->
                put(bitmapToInlinePart(bmp, maxDim = 512, quality = 75))
            }
            put(
                JSONObject().put(
                    "text",
                    """
                    Write a ready-to-upload Burmese YouTube video Title and SEO Description with hashtags for a ${genre.label} movie/donghua recap video.
                    Chosen hook/title: "$selectedTitle"

                    Return ONLY a JSON object (no markdown fences):
                    {
                      "title": "catchy Burmese YouTube video title (under 95 chars)",
                      "description": "engaging 3-5 line Burmese summary, call-to-action to Like/Subscribe/Comment, followed by 5-8 relevant hashtags"
                    }
                    """.trimIndent(),
                )
            )
        }

        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.75)
                    put("responseMimeType", "application/json")
                },
            )
        }.toString()

        val models = discoverModels(cleanKey).textModels
        var lastError: Throwable? = null
        for (model in models.take(6)) {
            try {
                val raw = postGenerateContent(cleanKey, model, body)
                val text = extractFirstText(raw)
                val parsed = parseMetadataResponse(text, fallbackTitle = selectedTitle)
                if (parsed.title.isNotBlank()) return@withContext parsed
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("YouTube Title & Description ထုတ်လုပ်မရပါ။")
    }

    private fun postGenerateContent(apiKey: String, model: String, jsonBody: String): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val req = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching {
                    JSONObject(raw).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty()
                error("Gemini ($model HTTP ${resp.code}): ${msg.ifBlank { raw.take(200) }}")
            }
            return raw
        }
    }

    private fun bitmapToInlinePart(source: Bitmap, maxDim: Int, quality: Int): JSONObject {
        val scale = minOf(
            1f,
            maxDim.toFloat() / maxOf(source.width, source.height).coerceAtLeast(1).toFloat(),
        )
        val w = (source.width * scale).toInt().coerceAtLeast(1)
        val h = (source.height * scale).toInt().coerceAtLeast(1)
        val scaled = if (scale < 0.99f) Bitmap.createScaledBitmap(source, w, h, true) else source
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(50, 95), baos)
        if (scaled !== source) scaled.recycle()
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        return JSONObject().put(
            "inlineData",
            JSONObject()
                .put("mimeType", "image/jpeg")
                .put("data", b64),
        )
    }

    companion object {
        fun buildPosterGenerationPrompt(
            genre: ThumbnailGenre,
            selectedTitle: String,
            storySceneBrief: String,
        ): String = buildString {
            appendLine("Generate a BRAND-NEW, ORIGINAL 16:9 widescreen cinematic YouTube movie poster illustration inspired by the characters and story in the attached reference frames.")
            appendLine("DO NOT copy, paste, or lightly edit a raw video screenshot! Re-imagine and re-compose a completely fresh, dramatic key-art poster matching the story.")
            appendLine("Art style: ${genre.promptStyle}.")
            if (storySceneBrief.isNotBlank()) {
                appendLine("Story scene to paint: $storySceneBrief")
            }
            if (selectedTitle.isNotBlank()) {
                appendLine("Theme / emotion inspired by title: \"$selectedTitle\".")
            }
            appendLine("Strict composition & visual rules:")
            appendLine("- Place the main protagonist prominently on the RIGHT-CENTER side, glowing with intense warm golden/amber energy aura against an ornate grand palace, pagoda, or epic realm backdrop.")
            appendLine("- Place a dramatic rival, villain, mystical spirit, or monster silhouette softly in the UPPER-LEFT background surrounded by cool blue/purple lightning mist for strong warm-vs-cool contrast.")
            appendLine("- Keep the MIDDLE-LEFT area slightly darker and uncluttered so a bold two-line title fits cleanly without covering the hero's face, and keep the bottom strip dark and atmospheric for a horizontal banner.")
            appendLine("- Ultra-detailed 3D Donghua key-art rendering, intense rim lighting, drifting embers, crisp depth of field.")
            appendLine("- Keep character faces, hair, and outfits consistent with the story references.")
            appendLine("- ABSOLUTELY NO text, NO Chinese characters, NO Burmese text, NO subtitles, NO channel logos, NO watermarks, NO timestamps anywhere in the generated artwork.")
        }.trim()

        internal fun parseDiscoveredModels(rawJson: String): DiscoveredGeminiModels {
            val arr = JSONObject(rawJson).optJSONArray("models") ?: JSONArray()
            val textCandidates = mutableListOf<String>()
            val imageCandidates = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").removePrefix("models/").trim()
                if (!name.contains("gemini", ignoreCase = true)) continue
                val methods = obj.optJSONArray("supportedGenerationMethods")
                val supportsGenerate = (0 until (methods?.length() ?: 0)).any {
                    methods?.optString(it) == "generateContent"
                }
                if (!supportsGenerate) continue
                val lower = name.lowercase()
                if (lower.contains("embedding") || lower.contains("tts") || lower.contains("audio") || lower.contains("live")) {
                    continue
                }
                if (lower.contains("image") || lower.contains("nano-banana")) {
                    imageCandidates.add(name)
                } else {
                    textCandidates.add(name)
                }
            }
            val textSorted = textCandidates.sortedByDescending { modelPriorityScore(it, isImage = false) }
            val imageSorted = imageCandidates.sortedByDescending { modelPriorityScore(it, isImage = true) }
            return DiscoveredGeminiModels(
                textModels = textSorted,
                imageModels = imageSorted,
                fetchedAtMs = System.currentTimeMillis(),
            )
        }

        private fun modelPriorityScore(name: String, isImage: Boolean): Int {
            val l = name.lowercase()
            return if (isImage) {
                when {
                    l.contains("nano-banana-3") -> 100
                    l.contains("3.1-flash-image") -> 95
                    l.contains("3-pro-image") -> 90
                    l.contains("3.1-flash-lite-image") -> 85
                    l.contains("3") && l.contains("image") -> 80
                    l.contains("2.5-flash-image") -> 60
                    else -> 40
                }
            } else {
                when {
                    l.contains("3.5-flash-lite") -> 100
                    l.contains("3.8-flash") -> 98
                    l.contains("3-flash") -> 95
                    l.contains("4-hydrogen") -> 92
                    l.contains("3") && l.contains("flash") -> 90
                    l.contains("2.5-flash") && !l.contains("lite") -> 70
                    l.contains("2.5-pro") -> 65
                    l.contains("2.5-flash-lite") -> 20
                    else -> 40
                }
            }
        }

        fun extractFirstText(rawJson: String): String {
            val root = JSONObject(rawJson)
            val candidates = root.optJSONArray("candidates") ?: return ""
            val parts = candidates.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return ""
            return buildString {
                for (i in 0 until parts.length()) {
                    val t = parts.optJSONObject(i)?.optString("text").orEmpty()
                    if (t.isNotBlank()) append(t)
                }
            }.trim()
        }

        fun extractFirstImageBitmap(rawJson: String): Bitmap? {
            val root = JSONObject(rawJson)
            val candidates = root.optJSONArray("candidates") ?: return null
            val parts = candidates.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return null
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                val inlineData = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                val data = inlineData.optString("data").trim()
                if (data.isBlank()) continue
                val bytes = Base64.decode(data, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) return bmp
            }
            return null
        }

        fun parseTitlesResponse(rawText: String): List<String> {
            val cleaned = stripMarkdownFences(rawText)
            runCatching {
                val obj = JSONObject(cleaned)
                val arr = obj.optJSONArray("titles") ?: JSONArray()
                val out = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val t = arr.optString(i).trim()
                    if (t.isNotBlank()) out.add(t)
                }
                if (out.isNotEmpty()) return out
            }
            runCatching {
                val arr = JSONArray(cleaned)
                val out = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val t = arr.optString(i).trim()
                    if (t.isNotBlank()) out.add(t)
                }
                if (out.isNotEmpty()) return out
            }
            return cleaned.lineSequence()
                .map { it.replace(Regex("^\\s*(?:\\d+[.)]|[-*•])\\s*"), "").trim().trim('"') }
                .filter { it.length >= 4 }
                .take(15)
                .toList()
        }

        fun parseMetadataResponse(rawText: String, fallbackTitle: String): YouTubeMetadataResult {
            val cleaned = stripMarkdownFences(rawText)
            runCatching {
                val obj = JSONObject(cleaned)
                val title = obj.optString("title").trim().ifBlank { fallbackTitle }
                val desc = obj.optString("description").trim()
                return YouTubeMetadataResult(title = title, description = desc)
            }
            return YouTubeMetadataResult(
                title = fallbackTitle.trim(),
                description = cleaned.take(1200),
            )
        }

        private fun stripMarkdownFences(raw: String): String {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("```")) return trimmed
            return trimmed
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        }
    }
}
