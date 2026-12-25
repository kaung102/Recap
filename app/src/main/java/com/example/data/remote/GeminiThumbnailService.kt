package com.example.data.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.media.ThumbnailPosterRenderer
import com.example.media.ThumbnailPosterStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.random.Random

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
        "vivid high-detail 3D Chinese Donghua / Wuxia martial arts movie poster matching the exact setting, costumes, lighting, and characters shown in the story references",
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

data class PosterGenerationResult(
    val bitmap: Bitmap,
    val engineLabel: String,
    val usedFreeFallback: Boolean,
)

data class VideoThumbnailAnalysis(
    val bestFrameIndices: List<Int>,
    val protagonistAppearance: String,
    val storySummary: String,
    val excitingScenes: List<String>,
    val leftStatusPanel: List<String>,
    val rightRewardPanel: List<String>,
    val headline: String,
    val bottomHook: String,
    val titles: List<String>,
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
        storyContext: String = "",
    ): List<String> = withContext(Dispatchers.IO) {
        val candidateKeys = GeminiKeyPool.orderedCandidates(GeminiKeyPool.parseKeys(apiKey))
        require(candidateKeys.isNotEmpty()) { "GEMINI_API_KEY မရှိသေးပါ။ Settings မှာ အရင်ထည့်ပေးပါ။" }
        require(referenceBitmaps.isNotEmpty()) { "ပုံ (သို့) Video Frame အနည်းဆုံး ၁ ပုံ ရွေးပေးပါ။" }
        val cleanStory = storyContext.trim().take(1200)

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
                    ${if (cleanStory.isNotBlank()) "ACTUAL STORY SUMMARY (STRICTLY stay faithful to this — do NOT contradict it):\n$cleanStory\n" else ""}
                    Ignore any watermarks, logos, or existing subtitles in the frames.
                    Genre: ${genre.label} (${genre.promptStyle}).

                    Generate EXACTLY 15 catchy, high-CTR Burmese thumbnail titles (ခေါင်းစဉ် ၁၅ ခု) that ACCURATELY match this exact story.
                    Rules:
                    - Write in natural, exciting spoken Burmese (မြန်မာစကားပြော/ရုပ်ရှင်အကျဉ်းပုံစံ).
                    - NEVER invent events, dragons, powers, or characters that are not in the frames or story summary.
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
        for (cleanKey in candidateKeys) {
            val models = discoverModels(cleanKey).textModels
            for (model in models.take(6)) {
                try {
                    val raw = postGenerateContent(cleanKey, model, body)
                    val text = extractFirstText(raw)
                    val parsed = parseTitlesResponse(text)
                    if (parsed.isNotEmpty()) {
                        GeminiKeyPool.markSuccess(cleanKey)
                        return@withContext parsed.take(15)
                    }
                } catch (e: Exception) {
                    lastError = e
                    val msg = e.message.orEmpty()
                    if (GeminiKeyPool.shouldFailoverToNextKey(msg)) {
                        GeminiKeyPool.recordError(cleanKey, msg)
                        break
                    }
                }
            }
        }
        throw lastError ?: IllegalStateException("ခေါင်းစဉ် ၁၅ ခု ထုတ်လုပ်မရပါ။")
    }

    /**
     * Step 1 & Step 3 Video Analysis Workflow:
     * Inspects sampled frames extracted from the uploaded video (indexed 0..N-1),
     * identifies the main protagonist's face/hairstyle/outfit, picks the best reference frame(s),
     * extracts exciting scenes, system status & reward details, and generates accurate Burmese
     * Unicode headline + 15 title suggestions grounded in the actual video.
     */
    suspend fun analyzeVideoForDonghuaThumbnail(
        apiKey: String,
        candidateFrames: List<Bitmap>,
        genre: ThumbnailGenre,
        storyContext: String = "",
    ): VideoThumbnailAnalysis = withContext(Dispatchers.IO) {
        val candidateKeys = GeminiKeyPool.orderedCandidates(GeminiKeyPool.parseKeys(apiKey))
        require(candidateKeys.isNotEmpty()) { "GEMINI_API_KEY မရှိသေးပါ။ Settings မှာ အရင်ထည့်ပေးပါ။" }
        require(candidateFrames.isNotEmpty()) { "Video ဖိုင်ထဲမှ Frame များ မရှိသေးပါ။" }

        val framesToAnalyze = candidateFrames.take(8)
        val cleanStory = storyContext.trim().take(1200)

        val parts = JSONArray().apply {
            framesToAnalyze.forEachIndexed { idx, bmp ->
                put(JSONObject().put("text", "Frame $idx:"))
                put(bitmapToInlinePart(bmp, maxDim = 512, quality = 74))
            }
            put(
                JSONObject().put(
                    "text",
                    """
                    You are a professional AI video analyzer and Chinese Donghua YouTube thumbnail designer.
                    Inspect the ${framesToAnalyze.size} video frames labeled Frame 0 through Frame ${framesToAnalyze.lastIndex}.
                    Ignore any subtitles, channel logos, timestamps, or watermarks inside the frames.
                    ${if (cleanStory.isNotBlank()) "USER STORY HINT (stay consistent with this):\n$cleanStory\n" else ""}
                    Genre: ${genre.label}.

                    STEP 1 — VIDEO ANALYSIS:
                    - Identify the main protagonist (face, hairstyle, clothing colors, cultivation/action appearance).
                    - Select the BEST 1 to 3 frame indices (0..${framesToAnalyze.lastIndex}) that clearly show the protagonist or the most visually attractive, exciting moment (rank the single best hero-reference frame FIRST).
                    - Find the most exciting scenes, powerful moments, special abilities, system upgrades, rewards, missions, and major plot events actually shown in these frames.

                    STEP 2 — SYSTEM PANEL DATA (keep concise, accurate to the story — DO NOT fabricate random unrelated events):
                    - leftStatusPanel: 3 short items for the Character Status holographic panel (e.g., "Role: ...", "Level/Power: ...", "Skill: ..."). Short enough to fit cleanly on a thumbnail panel (under 24 chars each).
                    - rightRewardPanel: 3 short items for the System Rewards holographic panel (e.g., "Reward: ...", "Upgrade: ...", "Quest: ..."). Short enough to fit cleanly (under 24 chars each).

                    STEP 3 — BURMESE UNICODE HEADLINE:
                    - Write an exciting, natural Burmese Unicode headline based on the ACTUAL video events.
                    - Zero spelling errors, zero meaningless Burmese words.
                    - Provide bottomHook (1 short punchy Burmese line) and 15 varied catchy Burmese thumbnail titles (6–14 Burmese words each).

                    Return ONLY valid JSON (no markdown fences):
                    {
                      "bestFrameIndices": [0, 2],
                      "protagonistAppearance": "concise English description of face, hair, clothing colors, weapon/aura",
                      "storySummary": "2-3 clear sentences in Burmese or English summarizing what actually happens in the video",
                      "excitingScenes": ["short scene 1", "short scene 2", "short scene 3"],
                      "leftStatusPanel": ["...", "...", "..."],
                      "rightRewardPanel": ["...", "...", "..."],
                      "headline": "punchy Burmese Unicode headline",
                      "bottomHook": "short Burmese Unicode hook line",
                      "titles": ["...", "...", "..."]
                    }
                    """.trimIndent(),
                ),
            )
        }

        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.55)
                    put("responseMimeType", "application/json")
                },
            )
        }.toString()

        var lastError: Throwable? = null
        for (cleanKey in candidateKeys) {
            val models = discoverModels(cleanKey).textModels
            for (model in models.take(6)) {
                try {
                    val raw = postGenerateContent(cleanKey, model, body)
                    val text = extractFirstText(raw)
                    val parsed = parseVideoAnalysisResponse(text, frameCount = framesToAnalyze.size)
                    if (parsed.headline.isNotBlank() || parsed.titles.isNotEmpty()) {
                        GeminiKeyPool.markSuccess(cleanKey)
                        return@withContext parsed
                    }
                } catch (e: Exception) {
                    lastError = e
                    val msg = e.message.orEmpty()
                    if (GeminiKeyPool.shouldFailoverToNextKey(msg)) {
                        GeminiKeyPool.recordError(cleanKey, msg)
                        break
                    }
                }
            }
        }
        throw lastError ?: IllegalStateException("Video ကို ခွဲခြမ်းစိတ်ဖြာမရပါ။")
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
        storyContext: String = "",
        posterStyle: ThumbnailPosterStyle = ThumbnailPosterStyle.EPIC_DONGHUA,
        protagonistDescription: String = "",
    ): Bitmap = generate3dDonghuaPosterResult(
        apiKey = apiKey,
        referenceBitmaps = referenceBitmaps,
        genre = genre,
        selectedTitle = selectedTitle,
        storyContext = storyContext,
        posterStyle = posterStyle,
        protagonistDescription = protagonistDescription,
    ).bitmap

    suspend fun generate3dDonghuaPosterResult(
        apiKey: String,
        referenceBitmaps: List<Bitmap>,
        genre: ThumbnailGenre,
        selectedTitle: String,
        storyContext: String = "",
        posterStyle: ThumbnailPosterStyle = ThumbnailPosterStyle.EPIC_DONGHUA,
        protagonistDescription: String = "",
        customPrompt: String = "",
        hasStyleReference: Boolean = false,
    ): PosterGenerationResult = withContext(Dispatchers.IO) {
        val candidateKeys = GeminiKeyPool.orderedCandidates(GeminiKeyPool.parseKeys(apiKey))
        require(candidateKeys.isNotEmpty()) { "GEMINI_API_KEY မရှိသေးပါ။ Settings မှာ အရင်ထည့်ပေးပါ။" }
        require(referenceBitmaps.isNotEmpty()) { "ပုံ (သို့) Video Frame အနည်းဆုံး ၁ ပုံ ရွေးပေးပါ။" }

        val firstKey = candidateKeys.first()
        val discovered = discoverModels(firstKey)
        val trimmedCustom = customPrompt.trim()
        val storySceneBrief = if (trimmedCustom.isNotBlank()) {
            ""
        } else {
            runCatching {
                buildStoryScenePrompt(firstKey, discovered.textModels, referenceBitmaps, genre, selectedTitle, storyContext)
            }.getOrDefault("")
        }

        val isSystemStyle = posterStyle == ThumbnailPosterStyle.DONGHUA_SYSTEM
        val styleRefClause = if (hasStyleReference) {
            "CRITICAL STYLE MATCHING: Image #1 is the user's STYLE REFERENCE IMAGE. Strictly replicate its exact rendering medium, color grading, lighting contrast, palette, line/3D shading style, atmosphere, and cinematic poster composition energy. Any remaining image(s) are ONLY for character identity/outfit/story elements — DO NOT inherit flat screenshot lighting or style from remaining images."
        } else {
            ""
        }
        val effectivePrompt = when {
            trimmedCustom.isNotBlank() -> buildString {
                if (styleRefClause.isNotBlank()) appendLine(styleRefClause)
                appendLine("USER ART DIRECTION:")
                appendLine(trimmedCustom)
                append("Render as an ultra-sharp 16:9 widescreen cinematic poster. STRICTLY follow the user's art direction and Image #1's visual style. ABSOLUTELY NO text, NO letters, NO numbers, NO subtitles, NO channel logos, NO watermarks, NO UI boxes.")
            }.trim()
            isSystemStyle -> buildString {
                if (styleRefClause.isNotBlank()) appendLine(styleRefClause)
                append(
                    buildDonghuaSystemPosterPrompt(
                        selectedTitle = selectedTitle,
                        storySceneBrief = storySceneBrief,
                        storyContext = storyContext,
                        protagonistDescription = protagonistDescription,
                    )
                )
            }.trim()
            else -> buildString {
                if (styleRefClause.isNotBlank()) appendLine(styleRefClause)
                append(buildPosterGenerationPrompt(genre, selectedTitle, storySceneBrief, storyContext))
            }.trim()
        }

        val parts = JSONArray().apply {
            if (hasStyleReference && referenceBitmaps.isNotEmpty()) {
                put(JSONObject().put("text", "Image #1 — STYLE REFERENCE IMAGE (match this exact art style, color palette, lighting, and rendering quality):"))
                put(bitmapToInlinePart(referenceBitmaps.first(), maxDim = 896, quality = 85))
                val storyRefs = referenceBitmaps.drop(1).take(2)
                if (storyRefs.isNotEmpty()) {
                    put(JSONObject().put("text", "Story/Character reference frame(s) — keep character identity/outfit/elements only:"))
                    storyRefs.forEach { bmp ->
                        put(bitmapToInlinePart(bmp, maxDim = 640, quality = 78))
                    }
                }
            } else {
                referenceBitmaps.take(3).forEach { bmp ->
                    put(bitmapToInlinePart(bmp, maxDim = 768, quality = 80))
                }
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

        var lastGeminiError: Throwable? = null
        for (cleanKey in candidateKeys) {
            val keyModels = if (cleanKey == firstKey) discovered.imageModels else discoverModels(cleanKey).imageModels
            for (model in keyModels.take(6)) {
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
                    if (bmp != null) {
                        GeminiKeyPool.markSuccess(cleanKey)
                        return@withContext PosterGenerationResult(
                            bitmap = bmp,
                            engineLabel = model,
                            usedFreeFallback = false,
                        )
                    }
                } catch (e: Exception) {
                    lastGeminiError = e
                    val msg = e.message.orEmpty()
                    if (GeminiKeyPool.shouldFailoverToNextKey(msg)) {
                        GeminiKeyPool.recordError(cleanKey, msg)
                        break
                    }
                }
            }
        }

        // Gemini free-tier keys return HTTP 429 (limit: 0) for image models.
        // Distill the Style Reference Image + user's full prompt into a concise positive-only Flux prompt
        // so Pollinations Flux never chokes on negative rules ("DO NOT COPY...") or drops key details after char 640!
        val distilledCustomPrompt = if (trimmedCustom.isNotBlank() || hasStyleReference) {
            runCatching {
                buildFluxPromptWithStyleVision(
                    apiKey = firstKey,
                    textModels = discovered.textModels,
                    referenceBitmaps = referenceBitmaps,
                    hasStyleReference = hasStyleReference,
                    userCustomPrompt = trimmedCustom,
                    selectedTitle = selectedTitle,
                )
            }.getOrNull()?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        val fluxPrompt = when {
            !distilledCustomPrompt.isNullOrBlank() ->
                "$distilledCustomPrompt, 16:9 widescreen cinematic poster, ultra sharp focus, clean art without text or logos".take(640)
            trimmedCustom.isNotBlank() ->
                "${stripNegativeDirectivesForFlux(trimmedCustom)}, ultra detailed 16:9 widescreen cinematic poster, dramatic lighting, crisp sharp focus".take(640)
            isSystemStyle ->
                buildDonghuaSystemFluxPrompt(storySceneBrief, protagonistDescription)
            else ->
                buildFluxPosterPrompt(genre, storySceneBrief)
        }
        val targetW = if (isSystemStyle) ThumbnailPosterRenderer.SYSTEM_OUT_W else 1280
        val targetH = if (isSystemStyle) ThumbnailPosterRenderer.SYSTEM_OUT_H else 720
        val fallbackBmp = runCatching {
            fetchPollinationsPoster(fluxPrompt, width = targetW, height = targetH)
        }.getOrElse { fluxErr ->
            val geminiMsg = lastGeminiError?.localizedMessage?.take(160)
            val isQuota = geminiMsg?.contains("429") == true || geminiMsg?.contains("quota", ignoreCase = true) == true
            throw IllegalStateException(
                if (isQuota) {
                    "Gemini Image Quota ပြည့်နေပြီး (429) Free Flux AI ချိတ်ဆက်မှုပါ မအောင်မြင်ပါ (${fluxErr.localizedMessage?.take(120)})။ VPN / Internet စစ်ပြီး Retry ပြန်နှိပ်ပေးပါ။"
                } else {
                    "AI Poster ဖန်တီးမရပါ: ${geminiMsg ?: fluxErr.localizedMessage?.take(140)}"
                },
            )
        }

        return@withContext PosterGenerationResult(
            bitmap = fallbackBmp,
            engineLabel = "Free Flux AI (Pollinations)",
            usedFreeFallback = true,
        )
    }

    private fun fetchPollinationsPoster(
        prompt: String,
        width: Int = 1280,
        height: Int = 720,
    ): Bitmap {
        val seed = Random.nextInt(1, 999_999)
        val candidates = listOf(
            buildPollinationsImageUrl(prompt, seed = seed, model = "flux", width = width, height = height),
            buildPollinationsImageUrl(prompt, seed = seed + 1, model = null, width = width, height = height),
            buildPollinationsImageUrl(prompt, seed = seed + 2, model = "turbo", width = width, height = height),
        )
        var lastError: Throwable? = null
        for (url in candidates) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Android) RecapStudio/1.0")
                    .header("Accept", "image/jpeg,image/png,image/*;q=0.9")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("Pollinations HTTP ${resp.code}")
                    }
                    val bytes = resp.body?.bytes() ?: error("Empty image response")
                    if (bytes.size < 2048) error("Invalid image payload (${bytes.size} bytes)")
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: error("Could not decode generated poster image")
                    return stripPollinationsWatermark(bmp, targetWidth = width, targetHeight = height)
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Free Flux image generator unavailable")
    }

    /**
     * Pollinations' free tier appends a small `pollinations.ai` stamp inside the bottom ~5% strip
     * even when `nologo=true`. Crop off the bottom 6.5% and center-crop back to 16:9 so zero
     * third-party branding ever appears on the user's YouTube thumbnail.
     */
    private fun stripPollinationsWatermark(
        source: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
    ): Bitmap {
        val srcW = source.width
        val srcH = source.height
        if (srcW < 64 || srcH < 64) return source
        val safeH = (srcH * 0.935f).toInt().coerceAtLeast(32)
        val targetAspect = targetWidth.toFloat() / targetHeight.coerceAtLeast(1).toFloat()
        val cropW = (safeH * targetAspect).toInt().coerceIn(32, srcW)
        val cropX = ((srcW - cropW) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(source, cropX, 0, cropW, safeH)
        if (cropped !== source) source.recycle()
        val scaled = Bitmap.createScaledBitmap(cropped, targetWidth, targetHeight, true)
        if (scaled !== cropped) cropped.recycle()
        return scaled
    }

    private fun buildStoryScenePrompt(
        apiKey: String,
        textModels: List<String>,
        referenceBitmaps: List<Bitmap>,
        genre: ThumbnailGenre,
        selectedTitle: String,
        storyContext: String = "",
    ): String {
        val cleanStory = storyContext.trim().take(1200)
        val parts = JSONArray().apply {
            referenceBitmaps.take(4).forEach { bmp ->
                put(bitmapToInlinePart(bmp, maxDim = 640, quality = 75))
            }
            put(
                JSONObject().put(
                    "text",
                    """
                    Carefully inspect these actual video frames and describe ONE dramatic 16:9 movie-poster scene in English that is 100% FAITHFUL to THIS exact story.
                    ${if (cleanStory.isNotBlank()) "ACTUAL STORY SUMMARY (must match this closely):\n$cleanStory\n" else ""}
                    Ignore all subtitles, Chinese/Burmese text, UI icons, and watermarks completely.
                    Genre hint: ${genre.label}. Title: "$selectedTitle".
                    STRICT FIDELITY RULES:
                    - Describe ONLY the real main character(s), actual hair/face/clothing/colors, actual weapon or power, actual creature/enemy (if visible), and actual setting/time-of-day/weather shown in the reference frames or story summary.
                    - DO NOT invent dragons, floating celestial palaces, cherry blossoms, magic circles, or unrelated characters unless they ACTUALLY appear in the frames or story summary!
                    - Match the story's real mood and lighting (day/night/modern/ancient/dark/bright).
                    Describe in 2-3 clear vivid English sentences. Return ONLY the English scene description, no preamble.
                    """.trimIndent(),
                )
            )
        }
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put("generationConfig", JSONObject().put("temperature", 0.35))
        }.toString()

        for (model in textModels.take(3)) {
            val res = runCatching {
                extractFirstText(postGenerateContent(apiKey, model, body))
            }.getOrNull().orEmpty()
            if (res.length >= 25) return res.take(700)
        }
        return ""
    }

    private fun buildFluxPromptWithStyleVision(
        apiKey: String,
        textModels: List<String>,
        referenceBitmaps: List<Bitmap>,
        hasStyleReference: Boolean,
        userCustomPrompt: String,
        selectedTitle: String,
    ): String {
        val parts = JSONArray().apply {
            if (hasStyleReference && referenceBitmaps.isNotEmpty()) {
                put(JSONObject().put("text", "STYLE REFERENCE IMAGE (describe its exact art medium, color palette, lighting, composition layout, energy effects, and character grouping style):"))
                put(bitmapToInlinePart(referenceBitmaps.first(), maxDim = 640, quality = 78))
                val storyRefs = referenceBitmaps.drop(1).take(2)
                if (storyRefs.isNotEmpty()) {
                    put(JSONObject().put("text", "STORY/CHARACTER REFERENCE FRAME(S):"))
                    storyRefs.forEach { put(bitmapToInlinePart(it, maxDim = 512, quality = 74)) }
                }
            } else {
                referenceBitmaps.take(3).forEach { put(bitmapToInlinePart(it, maxDim = 512, quality = 74)) }
            }
            put(
                JSONObject().put(
                    "text",
                    """
                    You are an expert prompt engineer for a text-to-image model (Flux).
                    Flux DOES NOT understand negative instructions like "do not", "never", "avoid", or section headers like "STRICT VISUAL STYLE CONTROL".
                    Convert the attached reference image(s) and the user's instructions into ONE dense, concrete, POSITIVE-ONLY English image prompt (max 420 characters).
                    ${if (userCustomPrompt.isNotBlank()) "USER INSTRUCTIONS:\n$userCustomPrompt\n" else ""}
                    Title context: "$selectedTitle".
                    RULES:
                    - Describe ONLY what MUST be visible: exact rendering style from Image #1 (e.g., epic 3D Chinese donghua fantasy poster / glowing icy-blue magic / multi-character ensemble / dramatic rim light / wolves / dynamic forward pose).
                    - Include the protagonist's hair/face/clothing from the story frame(s) if provided.
                    - Omit all negative words ("do not", "don't", "no", "avoid", "never", "without", "IMPORTANT:"), headers, and meta-commentary.
                    - Output ONLY the single English prompt paragraph.
                    """.trimIndent(),
                ),
            )
        }
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put("generationConfig", JSONObject().put("temperature", 0.35))
        }.toString()

        for (model in textModels.take(3)) {
            val res = runCatching {
                extractFirstText(postGenerateContent(apiKey, model, body))
            }.getOrNull().orEmpty().trim()
            if (res.length >= 25) {
                return res.replace(Regex("\\s+"), " ").take(480)
            }
        }
        return ""
    }

    internal fun stripNegativeDirectivesForFlux(raw: String): String {
        val lines = raw.lines()
            .map { it.trim() }
            .filter { line ->
                if (line.isBlank()) return@filter false
                val lower = line.lowercase()
                !lower.startsWith("important:") &&
                    !lower.startsWith("strict visual style control") &&
                    !lower.startsWith("do not ") &&
                    !lower.startsWith("don't ") &&
                    !lower.startsWith("never ") &&
                    !lower.startsWith("avoid ") &&
                    !lower.startsWith("no text") &&
                    !lower.startsWith("no watermark") &&
                    !lower.startsWith("no logo") &&
                    !lower.contains("do not copy")
            }
        val cleaned = lines.joinToString(", ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { raw.replace(Regex("\\s+"), " ").trim() }
        return if (cleaned.length > 480) cleaned.take(480).trimEnd() else cleaned
    }

    suspend fun generateYoutubeMetadata(
        apiKey: String,
        referenceBitmaps: List<Bitmap>,
        genre: ThumbnailGenre,
        selectedTitle: String,
        storyContext: String = "",
    ): YouTubeMetadataResult = withContext(Dispatchers.IO) {
        val candidateKeys = GeminiKeyPool.orderedCandidates(GeminiKeyPool.parseKeys(apiKey))
        require(candidateKeys.isNotEmpty()) { "GEMINI_API_KEY မရှိသေးပါ။ Settings မှာ အရင်ထည့်ပေးပါ။" }
        val cleanStory = storyContext.trim().take(1200)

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
                    ${if (cleanStory.isNotBlank()) "ACTUAL STORY SUMMARY (stay strictly faithful):\n$cleanStory\n" else ""}

                    Return ONLY a JSON object (no markdown fences):
                    {
                      "title": "catchy Burmese YouTube video title (under 95 chars)",
                      "description": "engaging 3-5 line Burmese summary accurately matching this story, call-to-action to Like/Subscribe/Comment, followed by 5-8 relevant hashtags"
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
        for (cleanKey in candidateKeys) {
            val models = discoverModels(cleanKey).textModels
            for (model in models.take(6)) {
                try {
                    val raw = postGenerateContent(cleanKey, model, body)
                    val text = extractFirstText(raw)
                    val parsed = parseMetadataResponse(text, fallbackTitle = selectedTitle)
                    if (parsed.title.isNotBlank()) {
                        GeminiKeyPool.markSuccess(cleanKey)
                        return@withContext parsed
                    }
                } catch (e: Exception) {
                    lastError = e
                    val msg = e.message.orEmpty()
                    if (GeminiKeyPool.shouldFailoverToNextKey(msg)) {
                        GeminiKeyPool.recordError(cleanKey, msg)
                        break
                    }
                }
            }
        }
        throw lastError ?: IllegalStateException("YouTube Title & Description ထုတ်လုပ်မရပါ။")
    }

    /**
     * Converts chronological Burmese/English story excerpts into cohesive, text-free English
     * illustration prompts (one per slide) keeping protagonist traits consistent across slides.
     */
    suspend fun buildStoryboardScenePrompts(
        apiKey: String,
        sceneExcerpts: List<String>,
        styleLabel: String,
    ): List<String> = withContext(Dispatchers.IO) {
        if (sceneExcerpts.isEmpty()) return@withContext emptyList()
        val candidateKeys = GeminiKeyPool.orderedCandidates(GeminiKeyPool.parseKeys(apiKey))
        if (candidateKeys.isEmpty()) {
            return@withContext sceneExcerpts.mapIndexed { idx, txt ->
                "Cinematic scene ${idx + 1}, $styleLabel, dramatic fantasy lighting, depicting: ${txt.take(120)}"
            }
        }

        val numbered = sceneExcerpts.mapIndexed { idx, s ->
            "Scene ${idx + 1}: ${s.trim().take(280)}"
        }.joinToString("\n")
        val prompt = """
            You are an art director planning ORIGINAL, copyright-free illustrated storyboard panels for a Burmese story recap video.
            Art Style: $styleLabel.
            Read these ${sceneExcerpts.size} chronological story excerpts (may be Burmese or English):
            $numbered

            Write EXACTLY ${sceneExcerpts.size} concise, vivid English visual scene descriptions (18-32 words each) — one for each scene in order.
            Rules:
            - Describe concrete visual action, camera angle, setting, lighting, mood, and emotion.
            - Keep the protagonist's hair/outfit style visually consistent across ALL scenes (pick an original, distinctive fantasy look — DO NOT name copyrighted franchises, studios, or characters).
            - ZERO text, ZERO subtitles, ZERO UI boxes, ZERO logos, ZERO watermarks.
            - Return ONLY valid JSON: {"prompts": ["...", "..."]}
        """.trimIndent()

        val body = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.7)
                    put("responseMimeType", "application/json")
                }
            )
        }.toString()

        for (cleanKey in candidateKeys) {
            val models = discoverModels(cleanKey).textModels
            for (model in models.take(5)) {
                try {
                    val raw = postGenerateContent(cleanKey, model, body)
                    val text = extractFirstText(raw)
                    val arr = runCatching {
                        JSONObject(text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
                            .optJSONArray("prompts")
                    }.getOrNull()
                    if (arr != null && arr.length() > 0) {
                        GeminiKeyPool.markSuccess(cleanKey)
                        val list = (0 until arr.length()).mapNotNull { i ->
                            arr.optString(i).trim().takeIf { it.isNotEmpty() }
                        }
                        if (list.isNotEmpty()) {
                            return@withContext sceneExcerpts.indices.map { idx ->
                                list.getOrElse(idx) { list.last() }
                            }
                        }
                    }
                } catch (e: Exception) {
                    val msg = e.message.orEmpty()
                    if (GeminiKeyPool.shouldFailoverToNextKey(msg)) {
                        GeminiKeyPool.recordError(cleanKey, msg)
                        break
                    }
                }
            }
        }
        return@withContext sceneExcerpts.mapIndexed { idx, txt ->
            "Dramatic fantasy scene ${idx + 1}, $styleLabel, expressive lighting, original character illustration, inspired by: ${txt.take(120)}"
        }
    }

    /**
     * Generates a single original, text-free illustration for a storyboard slide.
     * Uses Gemini image models when available (with optional style reference image) and
     * automatically falls back to watermark-cropped Pollinations Flux when quota is exhausted.
     */
    suspend fun generateStoryboardIllustration(
        apiKey: String,
        scenePrompt: String,
        styleSuffix: String,
        width: Int,
        height: Int,
        apiAspectRatio: String,
        styleReferenceBitmap: Bitmap? = null,
    ): PosterGenerationResult = withContext(Dispatchers.IO) {
        val cleanPrompt = scenePrompt.trim().ifBlank { "epic fantasy hero looking over misty mountains at sunset" }
        val fullPrompt = buildString {
            if (styleReferenceBitmap != null) {
                appendLine("Match the visual rendering style, lighting mood, color palette, and character art fidelity of the attached STYLE REFERENCE IMAGE.")
            }
            appendLine("Create a completely ORIGINAL illustration:")
            appendLine(cleanPrompt)
            appendLine("Style: $styleSuffix.")
            append("Framing: $apiAspectRatio composition with clear subject focus and open lower third for subtitles. ABSOLUTELY NO text, NO letters, NO numbers, NO subtitles, NO speech bubbles, NO watermarks, NO logos.")
        }.trim()

        val candidateKeys = GeminiKeyPool.orderedCandidates(GeminiKeyPool.parseKeys(apiKey))
        var lastError: Throwable? = null

        if (candidateKeys.isNotEmpty()) {
            val parts = JSONArray().apply {
                if (styleReferenceBitmap != null) {
                    put(bitmapToInlinePart(styleReferenceBitmap, maxDim = 768, quality = 80))
                }
                put(JSONObject().put("text", fullPrompt))
            }
            val bodyWithAspect = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("responseModalities", JSONArray().put("IMAGE").put("TEXT"))
                        put("imageConfig", JSONObject().put("aspectRatio", apiAspectRatio))
                    }
                )
            }.toString()
            val bodySimple = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("responseModalities", JSONArray().put("IMAGE").put("TEXT"))
                    }
                )
            }.toString()

            for (cleanKey in candidateKeys) {
                val models = discoverModels(cleanKey).imageModels
                for (model in models.take(5)) {
                    try {
                        val raw = try {
                            postGenerateContent(cleanKey, model, bodyWithAspect)
                        } catch (e: Exception) {
                            val msg = e.message.orEmpty()
                            if (msg.contains("imageConfig", true) || msg.contains("aspectRatio", true) || msg.contains("HTTP 400")) {
                                postGenerateContent(cleanKey, model, bodySimple)
                            } else throw e
                        }
                        val bmp = extractFirstImageBitmap(raw)
                        if (bmp != null) {
                            GeminiKeyPool.markSuccess(cleanKey)
                            val scaled = if (bmp.width != width || bmp.height != height) {
                                Bitmap.createScaledBitmap(bmp, width, height, true).also {
                                    if (it !== bmp) bmp.recycle()
                                }
                            } else bmp
                            return@withContext PosterGenerationResult(
                                bitmap = scaled,
                                engineLabel = model,
                                usedFreeFallback = false,
                            )
                        }
                    } catch (e: Exception) {
                        lastError = e
                        val msg = e.message.orEmpty()
                        if (GeminiKeyPool.shouldFailoverToNextKey(msg)) {
                            GeminiKeyPool.recordError(cleanKey, msg)
                            break
                        }
                    }
                }
            }
        }

        val fluxPrompt = "$cleanPrompt, $styleSuffix, crisp sharp focus, no text, no subtitles, no logo, no watermark".take(640)
        val fallbackBmp = runCatching {
            fetchPollinationsPoster(fluxPrompt, width = width, height = height)
        }.getOrElse { fluxErr ->
            throw IllegalStateException(
                "Storyboard ပုံထုတ်မရပါ: ${lastError?.localizedMessage?.take(120) ?: fluxErr.localizedMessage?.take(120)}"
            )
        }
        return@withContext PosterGenerationResult(
            bitmap = fallbackBmp,
            engineLabel = "Free Flux AI",
            usedFreeFallback = true,
        )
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
            storyContext: String = "",
        ): String = buildString {
            appendLine("Generate a BRAND-NEW, ORIGINAL 16:9 widescreen cinematic YouTube movie poster illustration that is 100% FAITHFUL to the characters, outfits, setting, and story in the attached reference frames.")
            appendLine("DO NOT copy, paste, or lightly edit a raw video screenshot — re-compose a crisp, high-impact key-art poster showing the REAL story scene.")
            appendLine("Art style: ${genre.promptStyle}.")
            if (storyContext.isNotBlank()) {
                appendLine("Actual story summary (STRICTLY match): ${storyContext.trim().take(800)}")
            }
            if (storySceneBrief.isNotBlank()) {
                appendLine("Verified story scene to paint: $storySceneBrief")
            }
            if (selectedTitle.isNotBlank()) {
                appendLine("Theme / emotion inspired by title: \"$selectedTitle\".")
            }
            appendLine("Strict story-fidelity & composition rules:")
            appendLine("- ONLY depict characters, costumes, hairstyles, weapons, creatures, environment, lighting, and time-of-day that ACTUALLY belong to this story / appear in the reference frames.")
            appendLine("- NEVER invent random dragons, floating celestial palaces, cherry blossoms, golden magic circles, or unrelated characters unless they are explicitly in the reference frames or story summary!")
            appendLine("- Match the authentic mood and palette of the source story (crisp, vivid, cinematic contrast — clear subject separation).")
            appendLine("- Place the main protagonist(s) prominently so their face/action is unmistakable, leaving clean breathing room across the upper-middle or bottom edge for Burmese headline text.")
            appendLine("- Keep character faces, hair, age, gender, and outfits strictly consistent with the attached reference frames.")
            appendLine("- Ultra-detailed sharp cinematic key-art rendering, clean rim lighting, high clarity.")
            appendLine("- ABSOLUTELY NO text, NO Chinese characters, NO Burmese text, NO subtitles, NO channel logos, NO watermarks, NO timestamps anywhere in the generated artwork.")
        }.trim()

        fun buildDonghuaSystemPosterPrompt(
            selectedTitle: String,
            storySceneBrief: String,
            storyContext: String = "",
            protagonistDescription: String = "",
        ): String = buildString {
            appendLine("Create a premium 16:9 widescreen (1536x864) Chinese Donghua cultivation-system YouTube thumbnail illustration inspired strictly by the attached video reference frames.")
            appendLine("DO NOT copy, paste, or directly reuse a raw video frame — paint an ultra-detailed, cinematic 3D Donghua key-art poster preserving the main protagonist's actual appearance from the video.")
            if (protagonistDescription.isNotBlank()) {
                appendLine("Main protagonist appearance from video (MUST preserve face, hair, identity): ${protagonistDescription.trim().take(400)}")
            }
            if (storyContext.isNotBlank()) {
                appendLine("Actual video story context: ${storyContext.trim().take(600)}")
            }
            if (storySceneBrief.isNotBlank()) {
                appendLine("Reference scene mood and elements: $storySceneBrief")
            }
            if (selectedTitle.isNotBlank()) {
                appendLine("Dramatic theme inspired by title: \"$selectedTitle\".")
            }
            appendLine("Composition & visual direction:")
            appendLine("- Main protagonist in the center, large, sharp, and highly detailed, preserving their face and hairstyle from the reference video frames.")
            appendLine("- Dynamic hand-reaching-toward-camera pose full of energy and charisma.")
            appendLine("- Black, silver, and gold ancient cultivation outfit accents blending naturally with the protagonist's real outfit from the video.")
            appendLine("- Epic fantasy cultivation background with glowing floating palaces, mystical mountain peaks, and dramatic energy wisps matching the story tone.")
            appendLine("- Glowing electric-blue circular holographic system interface ring behind the protagonist.")
            appendLine("- Subtle secondary characters positioned slightly blurred on the far left and right edges, leaving clean breathing space on the left and right sides for crisp status/reward overlay panels and clean space across the bottom for a bold Burmese headline.")
            appendLine("- Intense blue and golden cinematic rim lighting, ultra-sharp 3D Chinese Donghua illustration.")
            appendLine("- ABSOLUTELY NO text, NO letters, NO numbers, NO Chinese characters, NO Burmese text, NO UI words inside boxes, NO subtitles, NO watermarks, NO unrelated logos anywhere in the artwork.")
        }.trim()

        internal fun buildDonghuaSystemFluxPrompt(
            storySceneBrief: String,
            protagonistDescription: String = "",
        ): String {
            val hero = protagonistDescription.replace(Regex("\\s+"), " ").trim().take(240)
            val scene = storySceneBrief.replace(Regex("\\s+"), " ").trim().take(260)
            return buildString {
                append("Unreal Engine 5 3D Chinese Donghua cinematic movie poster, ")
                if (hero.isNotBlank()) append("$hero, ")
                if (scene.isNotBlank()) append("$scene, ")
                append("high contrast dramatic action lighting, electric cyan lightning and golden rim glow, ")
                append("sharp realistic 3D CG rendering, dark moody fantasy atmosphere, intense hero gaze, ")
                append("clean lower edge for headline banner, masterpiece 8k, no flat 2d anime, no blank expression, no text, no watermark, no logo, no letters")
            }.take(640)
        }

        internal fun buildFluxPosterPrompt(
            genre: ThumbnailGenre,
            storySceneBrief: String,
        ): String {
            val scene = storySceneBrief
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(400)
                .ifBlank { "dramatic cinematic movie poster of the main character in action matching the story mood and setting" }
            return "$scene, ${genre.promptStyle}, faithful to scene details, crisp high-contrast cinematic key art, clear focal hero, clean space for title banner, ultra sharp masterpiece, no invented fantasy dragons or palaces, no text, no watermark, no logo, no subtitles".take(640)
        }

        internal fun buildPollinationsImageUrl(
            prompt: String,
            seed: Int,
            model: String? = "flux",
            width: Int = 1280,
            height: Int = 720,
        ): String {
            val encoded = URLEncoder.encode(prompt.trim().take(640), "UTF-8").replace("+", "%20")
            val modelParam = if (!model.isNullOrBlank()) "&model=${URLEncoder.encode(model, "UTF-8")}" else ""
            return "https://image.pollinations.ai/prompt/$encoded?width=$width&height=$height&nologo=true&seed=$seed$modelParam"
        }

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

        fun parseVideoAnalysisResponse(
            rawText: String,
            frameCount: Int,
        ): VideoThumbnailAnalysis {
            val cleaned = stripMarkdownFences(rawText)
            val safeMax = (frameCount - 1).coerceAtLeast(0)
            return runCatching {
                val obj = JSONObject(cleaned)
                val idxArr = obj.optJSONArray("bestFrameIndices") ?: JSONArray()
                val indices = buildList {
                    for (i in 0 until idxArr.length()) {
                        val v = idxArr.optInt(i, -1)
                        if (v in 0..safeMax && !contains(v)) add(v)
                    }
                    if (isEmpty() && frameCount > 0) add(0)
                }.take(4)

                fun readStringList(key: String, limit: Int): List<String> {
                    val arr = obj.optJSONArray(key) ?: return emptyList()
                    return buildList {
                        for (i in 0 until arr.length()) {
                            val s = arr.optString(i).trim()
                            if (s.isNotBlank()) add(s)
                            if (size >= limit) break
                        }
                    }
                }

                val parsedTitles = readStringList("titles", 15)
                val headline = obj.optString("headline").trim()
                    .ifBlank { parsedTitles.firstOrNull().orEmpty() }
                val bottomHook = obj.optString("bottomHook").trim()
                    .ifBlank { parsedTitles.getOrNull(1).orEmpty() }
                val finalTitles = buildList {
                    if (headline.isNotBlank()) add(headline)
                    parsedTitles.forEach { if (!contains(it)) add(it) }
                }.take(15)

                VideoThumbnailAnalysis(
                    bestFrameIndices = indices,
                    protagonistAppearance = obj.optString("protagonistAppearance").trim(),
                    storySummary = obj.optString("storySummary").trim(),
                    excitingScenes = readStringList("excitingScenes", 5),
                    leftStatusPanel = readStringList("leftStatusPanel", 4),
                    rightRewardPanel = readStringList("rightRewardPanel", 4),
                    headline = headline,
                    bottomHook = bottomHook,
                    titles = finalTitles,
                )
            }.getOrElse {
                val fallbackTitles = parseTitlesResponse(cleaned)
                VideoThumbnailAnalysis(
                    bestFrameIndices = if (frameCount > 0) listOf(0) else emptyList(),
                    protagonistAppearance = "",
                    storySummary = "",
                    excitingScenes = emptyList(),
                    leftStatusPanel = emptyList(),
                    rightRewardPanel = emptyList(),
                    headline = fallbackTitles.firstOrNull().orEmpty(),
                    bottomHook = fallbackTitles.getOrNull(1).orEmpty(),
                    titles = fallbackTitles,
                )
            }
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
