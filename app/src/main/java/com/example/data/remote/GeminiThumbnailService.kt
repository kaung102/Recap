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
        "3D Chinese Donghua Xianxia Murim cultivation poster, ancient sword/pagoda energy, swirling golden qi dragon mist, dramatic dark storm clouds and ethereal glowing moonlight",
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

class GeminiThumbnailService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val textModels = listOf(
        "gemini-2.5-flash",
        "gemini-2.0-flash",
        "gemini-2.5-flash-lite",
    )

    private val imageModels = listOf(
        "gemini-2.5-flash-image",
        "gemini-2.5-flash-image-preview",
        "gemini-2.0-flash-exp-image-generation",
    )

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
                    Analyze the attached images carefully (characters, weapons, aura, monsters, setting, emotion).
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

        var lastError: Throwable? = null
        for (model in textModels) {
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

    suspend fun generate3dDonghuaPoster(
        apiKey: String,
        referenceBitmaps: List<Bitmap>,
        genre: ThumbnailGenre,
        selectedTitle: String,
    ): Bitmap = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "GEMINI_API_KEY မရှိသေးပါ။ Settings မှာ အရင်ထည့်ပေးပါ။" }
        require(referenceBitmaps.isNotEmpty()) { "ပုံ (သို့) Video Frame အနည်းဆုံး ၁ ပုံ ရွေးပေးပါ။" }

        val parts = JSONArray().apply {
            referenceBitmaps.take(4).forEach { bmp ->
                put(bitmapToInlinePart(bmp, maxDim = 896, quality = 82))
            }
            put(
                JSONObject().put(
                    "text",
                    """
                    Create a stunning 16:9 widescreen YouTube thumbnail composite poster combining the key characters, creatures, and dramatic elements from these reference images.
                    Visual style: ${genre.promptStyle}.
                    Theme / mood inspired by: "$selectedTitle".
                    Strict rules:
                    - Ultra-detailed cinematic 3D Donghua poster quality, dramatic rim lighting, deep contrast, vibrant glowing energy effects.
                    - Balanced composition with clear negative space for Burmese title overlay.
                    - NO text, NO letters, NO logos, NO watermarks, NO timestamps anywhere in the image.
                    """.trimIndent(),
                )
            )
        }

        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put(
                "generationConfig",
                JSONObject().apply {
                    put("responseModalities", JSONArray().put("IMAGE").put("TEXT"))
                },
            )
        }.toString()

        var lastError: Throwable? = null
        for (model in imageModels) {
            try {
                val raw = postGenerateContent(cleanKey, model, body)
                val bmp = extractFirstImageBitmap(raw)
                if (bmp != null) return@withContext bmp
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException(
            lastError?.localizedMessage?.take(220)
                ?: "AI Poster ဖန်တီးမရပါ။ မူရင်းပုံပေါ်မှာပဲ မြန်မာစာ တိုက်ရိုက်ရိုက်ထည့်ပြီး သိမ်းနိုင်ပါတယ်။",
        )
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

        var lastError: Throwable? = null
        for (model in textModels) {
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
