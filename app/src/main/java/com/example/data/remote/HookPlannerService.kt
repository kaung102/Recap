package com.example.data.remote

import com.example.media.SubtitleCue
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
import java.util.concurrent.TimeUnit

enum class HookMode(val id: String) {
    TEASER("teaser"),
    STORY_SHORT("story_short"),
    COLD_OPEN("cold_open"),
    DRAMA_SHORT("drama_short"),
}

data class HookClipPlan(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val label: String,
    val reason: String,
    val enabled: Boolean = true,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

data class HookPlanResult(
    val clips: List<HookClipPlan>,
    val usedFallback: Boolean,
    val modelUsed: String,
    val summaryNote: String,
)

/**
 * Uses Gemini to analyze subtitles/segments from a finished recap video and assemble either:
 * - A cold-open dramatic hook clip (~5–15s) placed before the full video (0:00 → end),
 * - A natural chronological short recap (STORY_SHORT), or
 * - A non-spoiler teaser trailer (TEASER).
 */
class HookPlannerService {

    companion object {
        /**
         * Builds the export clip sequence for Cold-Open Hook mode:
         * 1) The selected dramatic hook clip [hookStartMs..hookEndMs]
         * 2) The full original video starting back at 0:00 [0L..fullDurationMs]
         */
        fun buildColdOpenExportRanges(
            hookStartMs: Long,
            hookEndMs: Long,
            fullDurationMs: Long,
        ): List<Pair<Long, Long>> {
            val safeFull = fullDurationMs.coerceAtLeast(2_000L)
            val safeHookStart = hookStartMs.coerceIn(0L, (safeFull - 1_000L).coerceAtLeast(0L))
            val safeHookEnd = hookEndMs.coerceIn(safeHookStart + 1_000L, safeFull)
            return listOf(safeHookStart to safeHookEnd, 0L to safeFull)
        }

        /**
         * Clamps a single continuous dramatic scene window (no stitching) for vertical 9:16 Short export.
         * Example: starting around 50:00 for 3 continuous minutes.
         */
        fun buildDramaShortRange(
            startMs: Long,
            durationMs: Long,
            totalDurationMs: Long,
        ): Pair<Long, Long> {
            val safeFull = totalDurationMs.coerceAtLeast(5_000L)
            val safeDur = durationMs.coerceIn(15_000L, minOf(safeFull, 10 * 60_000L))
            val maxStart = (safeFull - safeDur).coerceAtLeast(0L)
            val safeStart = startMs.coerceIn(0L, maxStart)
            val safeEnd = (safeStart + safeDur).coerceAtMost(safeFull)
            return safeStart to safeEnd
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val candidateModels = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3-flash-preview",
        "gemini-2.5-flash-lite",
        "gemini-2.5-flash",
    )

    suspend fun planHooks(
        apiKey: String,
        cues: List<SubtitleCue>,
        totalDurationMs: Long,
        targetMinutes: Int,
        hookMode: HookMode = HookMode.TEASER,
        coldOpenHookSeconds: Int = 8,
        onStatus: (String) -> Unit = {},
    ): HookPlanResult = planHooks(
        apiKeys = GeminiKeyPool.parseKeys(apiKey),
        cues = cues,
        totalDurationMs = totalDurationMs,
        targetMinutes = targetMinutes,
        hookMode = hookMode,
        coldOpenHookSeconds = coldOpenHookSeconds,
        onStatus = onStatus,
    )

    suspend fun planHooks(
        apiKeys: List<String>,
        cues: List<SubtitleCue>,
        totalDurationMs: Long,
        targetMinutes: Int,
        hookMode: HookMode = HookMode.TEASER,
        coldOpenHookSeconds: Int = 8,
        onStatus: (String) -> Unit = {},
    ): HookPlanResult = withContext(Dispatchers.IO) {
        val safeTotalMs = totalDurationMs.coerceAtLeast(15_000L)
        val safeHookSec = coldOpenHookSeconds.coerceIn(3, 20)
        val safeHookMs = (safeHookSec * 1000L).coerceAtMost((safeTotalMs / 2L).coerceAtLeast(3_000L))
        val targetMs = (targetMinutes.coerceIn(1, 10) * 60_000L).coerceAtMost(safeTotalMs)

        // If no SRT/segments or no Gemini key, generate a clean fallback plan
        val candidateKeys = GeminiKeyPool.orderedCandidates(apiKeys)
        if (candidateKeys.isEmpty() || cues.isEmpty()) {
            val reason = when {
                cues.isEmpty() && hookMode == HookMode.COLD_OPEN ->
                    "စာတန်းမရှိသေးသောကြောင့် ဗီဒီယိုအလယ်ပိုင်းမှ အဖွင့် Hook ရွေးချယ်စရာ ၃ ခု ဖန်တီးပေးထားပါသည်။"
                hookMode == HookMode.COLD_OPEN ->
                    "Gemini Key မရှိသေးသောကြောင့် အဖွင့် Hook ရွေးချယ်စရာ ၃ ခု ဖန်တီးပေးထားပါသည်။"
                cues.isEmpty() && hookMode == HookMode.DRAMA_SHORT ->
                    "စာတန်းမရှိသေးသောကြောင့် ဒရာမာအခန်း ရွေးချယ်စရာ ၃ ခု ဖန်တီးပေးထားပါသည်။ စမှတ်ကို လက်ဖြင့်လည်း ရွှေ့နိုင်ပါသည်။"
                hookMode == HookMode.DRAMA_SHORT ->
                    "Gemini Key မရှိသေးသောကြောင့် ဒရာမာအခန်း ရွေးချယ်စရာ ၃ ခု ဖန်တီးပေးထားပါသည်။ စမှတ်ကို လက်ဖြင့်လည်း ရွှေ့နိုင်ပါသည်။"
                cues.isEmpty() -> "No subtitles provided — created evenly spaced highlight clips."
                else -> "No Gemini API key set — created evenly spaced highlight clips."
            }
            val fallbackClips = when (hookMode) {
                HookMode.COLD_OPEN -> buildColdOpenFallbackClips(safeTotalMs, safeHookMs, cues)
                HookMode.DRAMA_SHORT -> buildDramaShortFallbackClips(safeTotalMs, targetMs, cues)
                else -> buildFallbackClips(safeTotalMs, targetMs, cues)
            }
            return@withContext HookPlanResult(
                clips = fallbackClips,
                usedFallback = true,
                modelUsed = "Auto Highlight Split",
                summaryNote = reason,
            )
        }

        val prompt = buildHookPrompt(cues, safeTotalMs, targetMinutes, hookMode, safeHookSec)
        var lastError: Throwable? = null
        val mediaType = "application/json; charset=utf-8".toMediaType()

        val bodyJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt)),
                    )
                ),
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.45)
                    put("responseMimeType", "application/json")
                },
            )
        }

        for ((keyIndex, cleanKey) in candidateKeys.withIndex()) {
            var moveToNextKey = false
            val keyBadge = if (candidateKeys.size > 1) " [Key ${keyIndex + 1}/${candidateKeys.size}]" else ""
            for (modelId in candidateModels) {
                currentCoroutineContext().ensureActive()
                onStatus("Analyzing hooks with $modelId$keyBadge...")
                try {
                    val req = Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$cleanKey")
                        .post(bodyJson.toString().toRequestBody(mediaType))
                        .build()

                    client.newCall(req).execute().use { resp ->
                        val raw = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            val apiMsg = runCatching {
                                JSONObject(raw).optJSONObject("error")?.optString("message")
                            }.getOrNull().orEmpty().ifBlank { raw.take(200) }
                            if (GeminiKeyPool.isInvalidKeyError(resp.code, apiMsg)) {
                                GeminiKeyPool.markInvalid(cleanKey)
                                lastError = IllegalStateException("Gemini API key is invalid.")
                                moveToNextKey = true
                                return@use
                            }
                            if (GeminiKeyPool.isQuotaOrRateLimitError(resp.code, apiMsg)) {
                                GeminiKeyPool.markRateLimited(cleanKey, apiMsg)
                                lastError = IllegalStateException("HTTP ${resp.code} ($modelId): $apiMsg")
                                moveToNextKey = true
                                return@use
                            }
                            lastError = IllegalStateException("HTTP ${resp.code} ($modelId): $apiMsg")
                            return@use
                        }

                        val text = extractResponseText(raw)
                        val parsed = parseHookClipsJson(text, safeTotalMs)
                        if (parsed.isNotEmpty()) {
                            GeminiKeyPool.markSuccess(cleanKey)
                            val finalClips = when (hookMode) {
                                HookMode.COLD_OPEN -> normalizeColdOpenClips(parsed, safeTotalMs, safeHookMs)
                                HookMode.DRAMA_SHORT -> normalizeDramaShortClips(parsed, safeTotalMs, targetMs)
                                else -> parsed
                            }
                            val note = when (hookMode) {
                                HookMode.COLD_OPEN ->
                                    "AI ရွေးပေးတဲ့ ဒရာမာအဆန်ဆုံး အဖွင့် Hook ${finalClips.size} ခု — #1 ကို အလိုအလျောက် ရွေးထားပါတယ်"
                                HookMode.DRAMA_SHORT ->
                                    "AI ရွေးပေးတဲ့ ဒရာမာအဖြစ်ဆုံး အခန်းတစ်ခုတည်း ${finalClips.size} ခု (အပိုင်းမဆက် · 9:16 Short)"
                                else ->
                                    "AI selected ${finalClips.size} high-tension hook moments."
                            }
                            return@withContext HookPlanResult(
                                clips = finalClips,
                                usedFallback = false,
                                modelUsed = modelId,
                                summaryNote = note,
                            )
                        }
                        lastError = IllegalStateException("Model $modelId returned empty hook list.")
                    }
                    if (moveToNextKey) break
                } catch (e: Exception) {
                    lastError = e
                }
            }
        }

        // Graceful fallback if all Gemini models fail temporarily
        val fallbackClips = when (hookMode) {
            HookMode.COLD_OPEN -> buildColdOpenFallbackClips(safeTotalMs, safeHookMs, cues)
            HookMode.DRAMA_SHORT -> buildDramaShortFallbackClips(safeTotalMs, targetMs, cues)
            else -> buildFallbackClips(safeTotalMs, targetMs, cues)
        }
        HookPlanResult(
            clips = fallbackClips,
            usedFallback = true,
            modelUsed = "Fallback Highlights",
            summaryNote = when (hookMode) {
                HookMode.COLD_OPEN ->
                    "Gemini ချိတ်မရသဖြင့် (${lastError?.message?.take(60) ?: "network"}) အဖွင့် Hook ရွေးချယ်စရာ ၃ ခု ဖန်တီးပေးထားပါသည်။"
                HookMode.DRAMA_SHORT ->
                    "Gemini ချိတ်မရသဖြင့် (${lastError?.message?.take(60) ?: "network"}) ဒရာမာအခန်း ရွေးချယ်စရာ ၃ ခု ဖန်တီးပေးထားပါသည်။"
                else ->
                    "Gemini unavailable (${lastError?.message?.take(60) ?: "network"}) — generated draft clips you can adjust."
            },
        )
    }

    internal fun buildHookPrompt(
        cues: List<SubtitleCue>,
        totalDurationMs: Long,
        targetMinutes: Int,
        hookMode: HookMode = HookMode.TEASER,
        coldOpenHookSeconds: Int = 8,
    ): String {
        val totalSec = totalDurationMs / 1000L
        val targetSec = (targetMinutes.coerceIn(1, 10) * 60L).coerceAtMost(totalSec)

        // Downsample cues if a very long recap has > 240 lines so prompt stays fast and cheap
        val maxLines = 240
        val sampled = if (cues.size <= maxLines) {
            cues
        } else {
            val step = cues.size.toDouble() / maxLines.toDouble()
            List(maxLines) { i -> cues[(i * step).toInt().coerceIn(0, cues.lastIndex)] }
        }

        val transcriptBlock = sampled.joinToString("\n") { c ->
            val sSec = (c.startUs / 1_000_000L).coerceAtLeast(0L)
            val eSec = (c.endUs / 1_000_000L).coerceAtLeast(sSec + 1L)
            val clean = c.text.replace('\n', ' ').replace('\u001E', ' ').trim().take(120)
            "[${formatMmSs(sSec)}-${formatMmSs(eSec)} | ${sSec}s-${eSec}s] $clean"
        }

        if (hookMode == HookMode.COLD_OPEN) {
            val hookSec = coldOpenHookSeconds.coerceIn(3, 20)
            val minHookSec = (hookSec - 2).coerceAtLeast(3)
            val maxHookSec = (hookSec + 3).coerceAtMost(20)
            val earliestSec = if (totalSec >= 60L) (totalSec * 0.05).toLong().coerceAtLeast(10L) else 0L
            val latestEndSec = if (totalSec >= 60L) (totalSec * 0.90).toLong().coerceAtLeast(earliestSec + hookSec) else totalSec
            return """
You are a viral movie-recap & drama editor selecting a COLD-OPEN HOOK clip.
After this short opening hook plays for a few seconds at the very start of the video, the viewer will jump BACK TO 0:00 and watch the FULL original video normally.

Your job: scan the timestamped transcript below (total video length: ${totalSec}s) and find the MOST DRAMATIC, SHOCKING, HEART-POUNDING, EMOTIONALLY INTENSE scene — for example a slap, screaming confrontation, sudden betrayal, deadly attack, shocking accusation, crying breakdown, or jaw-dropping reveal — that makes viewers immediately freeze and keep watching to find out HOW this happened!

RULES:
1. Return 3 to 4 ranked candidate clips, with index 0 as the ABSOLUTE #1 strongest cold-open hook.
2. Each clip MUST be short and punchy: roughly ${hookSec} seconds long (strictly between ${minHookSec}s and ${maxHookSec}s).
3. AVOID the opening (${0}s–${earliestSec}s) so the hook does not repeat the very start of the video.
4. AVOID the final ending/credits/victory resolution (keep endSec <= ${latestEndSec}s) so you create curiosity instead of spoiling the finale.
5. Start and end cleanly on complete lines/actions (do not cut in the middle of a sentence).
6. Keep startSec and endSec strictly within [${earliestSec}, $latestEndSec].
7. Write `label` and `reason` in short, vivid SPOKEN Burmese (မြန်မာလို).

OUTPUT ONLY VALID JSON matching this exact schema:
{
  "clips": [
    {
      "startSec": 252,
      "endSec": 260,
      "label": "အမေက မင်းသမီးကို ပါးရိုက်လိုက်တဲ့ အခန်း",
      "reason": "စိတ်လှုပ်ရှားမှုအပြင်းထန်ဆုံးဖြစ်ပြီး ဘာလို့ဖြစ်ရတာလဲလို့ သိချင်အောင် ဆွဲဆောင်မယ့် အဖွင့် Hook"
    }
  ]
}

TRANSCRIPT:
$transcriptBlock
            """.trimIndent()
        }

        if (hookMode == HookMode.DRAMA_SHORT) {
            val clipDurSec = targetSec.coerceIn(30L, totalSec.coerceAtLeast(30L))
            val maxStartSec = (totalSec - clipDurSec).coerceAtLeast(0L)
            return """
You are a viral YouTube Shorts / TikTok drama editor.
Your job: find the SINGLE MOST DRAMATIC, EMOTIONAL, SHOCKING, CONTINUOUS scene window in the video below (total length: ${totalSec}s).
IMPORTANT: You are NOT stitching multiple clips together! Each candidate MUST be ONE continuous uninterrupted clip roughly ${clipDurSec} seconds (${targetMinutes} minute(s)) long (for example starting near the middle around a huge climax/fight/slap/betrayal/reveal).

RULES:
1. Return 3 to 4 ranked SINGLE continuous scene candidates, with index 0 as the ABSOLUTE #1 most dramatic uninterrupted stretch.
2. Each candidate MUST have (endSec - startSec) ≈ ${clipDurSec} seconds (strictly continuous, no jumping).
3. Keep startSec in [0, $maxStartSec] and endSec <= $totalSec.
4. Pick scenes with high emotional stakes, heated arguments, slaps, betrayals, shocking reveals, rescues, or intense confrontations that keep viewers glued to a vertical 9:16 Short.
5. Write `label` and `reason` in short, vivid SPOKEN Burmese (မြန်မာလို).

OUTPUT ONLY VALID JSON matching this exact schema:
{
  "clips": [
    {
      "startSec": 3000,
      "endSec": 3180,
      "label": "ဒရာမာအပြင်းထန်ဆုံး အခန်း — စိန်ခေါ်မှုနဲ့ ရှော့ခ်",
      "reason": "အခန်းတစ်ခုတည်းဆက်တိုက် ရင်ခုန်စရာအကောင်းဆုံးဖြစ်ပြီး 9:16 Short အတွက် အလိုက်ဖက်ဆုံး"
    }
  ]
}

TRANSCRIPT:
$transcriptBlock
            """.trimIndent()
        }

        if (hookMode == HookMode.STORY_SHORT) {
            val clipMin = if (targetMinutes <= 1) 6 else 10
            val clipMax = if (targetMinutes <= 1) 14 else 32
            return """
You are a viral YouTube Shorts & TikTok Movie Recap storyteller.
Given the timestamped long recap transcript below (total video length: ${totalSec}s), condense it into a NATURAL, COHESIVE, HIGH-RETENTION ~${targetSec}-second (${targetMinutes}-minute) SHORT RECAP that preserves the REAL story flow from start to finish.

RULES:
1. Pick 5 to 12 essential story beats whose combined duration is close to ${targetSec} seconds (each clip ${clipMin}s to ${clipMax}s long).
2. Always begin with a gripping 3–6 second story hook (start directly on an intriguing event/premise so viewers stay instantly).
3. Follow a NATURAL CHRONOLOGICAL story arc after the hook: Setup → Rising Conflict → Major Turning Point/Twist → Climax/Ending Payoff so the viewer completely understands the story with zero awkward jumps.
4. Prefer complete spoken sentences (start/end cleanly near subtitle boundaries — never chop words mid-sentence).
5. Keep startSec and endSec strictly within [0, $totalSec] and avoid overlapping clips.
6. Write `label` and `reason` in short punchy SPOKEN Burmese (မြန်မာလို).

OUTPUT ONLY VALID JSON matching this exact schema:
{
  "clips": [
    {
      "startSec": 12,
      "endSec": 22,
      "label": "အဖွင့်ဟွတ်ခ် — ဇာတ်လမ်းစတင်ချက်",
      "reason": "လူစိတ်ဝင်စားအောင် စတင်ဆွဲဆောင်မယ့် အခန်း"
    }
  ]
}

TRANSCRIPT:
$transcriptBlock
            """.trimIndent()
        }

        return """
You are a viral YouTube movie recap trailer editor.
Given the timestamped recap transcript below (total video length: ${totalSec}s), select the MOST gripping, mysterious, emotional, action-packed, cliffhanger HOOK moments to build a ~${targetSec}-second (${targetMinutes}-minute) teaser trailer that makes viewers desperate to watch the full recap.

RULES:
1. Pick 6 to 14 distinct highlight clips whose total combined duration is close to ${targetSec} seconds (each clip 12s to 48s long).
2. NEVER spoil the ending! Avoid revealing final victory/death twist.
3. ORDER clips like a thrilling movie trailer: put the STRONGEST shocking hook first, then rising intrigue/danger, ending on a sharp cliffhanger question.
4. Keep startSec and endSec strictly within [0, $totalSec] and avoid overlapping clips.
5. Write `label` and `reason` in short punchy SPOKEN Burmese (မြန်မာလို).

OUTPUT ONLY VALID JSON matching this exact schema:
{
  "clips": [
    {
      "startSec": 120,
      "endSec": 155,
      "label": "အစမှာပဲ ရှော့ခ်ရစရာ အဖြစ်အပျက်",
      "reason": "လူစိတ်ဝင်စားအောင် ဆွဲဆောင်မယ့် အဖွင့်ဟွတ်ခ်"
    }
  ]
}

TRANSCRIPT:
$transcriptBlock
        """.trimIndent()
    }

    internal fun parseHookClipsJson(
        rawText: String,
        totalDurationMs: Long,
    ): List<HookClipPlan> {
        val cleaned = rawText
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val jsonStr = if (cleaned.startsWith("{")) cleaned else {
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start >= 0 && end > start) cleaned.substring(start, end + 1) else return emptyList()
        }
        return runCatching {
            val obj = JSONObject(jsonStr)
            val arr = obj.optJSONArray("clips") ?: return emptyList()
            val out = mutableListOf<HookClipPlan>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val startSec = item.optDouble("startSec", -1.0)
                val endSec = item.optDouble("endSec", -1.0)
                if (startSec < 0 || endSec <= startSec) continue
                val startMs = (startSec * 1000.0).toLong().coerceIn(0L, (totalDurationMs - 2_000L).coerceAtLeast(0L))
                val endMs = (endSec * 1000.0).toLong().coerceIn(startMs + 2_000L, totalDurationMs)
                val label = item.optString("label").ifBlank { "Hook Clip #${i + 1}" }
                val reason = item.optString("reason").ifBlank { "High-tension highlight" }
                out.add(
                    HookClipPlan(
                        id = "hook_${i}_${startMs}",
                        startMs = startMs,
                        endMs = endMs,
                        label = label,
                        reason = reason,
                        enabled = true,
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    internal fun normalizeColdOpenClips(
        clips: List<HookClipPlan>,
        totalDurationMs: Long,
        targetHookMs: Long,
    ): List<HookClipPlan> {
        val maxDurMs = (targetHookMs + 5_000L).coerceAtMost(20_000L)
        return clips.take(4).mapIndexed { idx, clip ->
            val safeStart = clip.startMs.coerceIn(0L, (totalDurationMs - 3_000L).coerceAtLeast(0L))
            val rawEnd = clip.endMs.coerceAtLeast(safeStart + 3_000L)
            val safeEnd = rawEnd.coerceAtMost((safeStart + maxDurMs).coerceAtMost(totalDurationMs))
            clip.copy(
                startMs = safeStart,
                endMs = safeEnd,
                enabled = (idx == 0),
            )
        }
    }

    internal fun buildColdOpenFallbackClips(
        totalDurationMs: Long,
        hookDurationMs: Long,
        cues: List<SubtitleCue>,
    ): List<HookClipPlan> {
        val safeTotal = totalDurationMs.coerceAtLeast(6_000L)
        val safeHookMs = hookDurationMs.coerceIn(3_000L, (safeTotal / 2L).coerceAtLeast(3_000L))
        // Skip opening 5% (0:00) and final 10% ending when video is long enough
        val minStart = if (safeTotal >= 60_000L) (safeTotal * 0.05).toLong() else 0L
        val maxEnd = if (safeTotal >= 60_000L) (safeTotal * 0.90).toLong() else safeTotal
        val maxStart = (maxEnd - safeHookMs).coerceAtLeast(minStart)
        val fractions = listOf(0.26, 0.50, 0.72)
        val titles = listOf(
            "အဖွင့် Hook ရွေးချယ်စရာ #1 (အကြံပြု)",
            "အဖွင့် Hook ရွေးချယ်စရာ #2",
            "အဖွင့် Hook ရွေးချယ်စရာ #3",
        )
        val reasons = listOf(
            "ဇာတ်ရှိန်တက်စပြုတဲ့ အခန်း — Hook ပြီးရင် 0:00 ကနေ ပြန်ဆက်ပြမည်",
            "ဗီဒီယိုအလယ်ပိုင်း ဒရာမာအလှည့်အပြောင်း အခန်း",
            "အဆုံးမရောက်ခင် စိတ်လှုပ်ရှားစရာ အခန်း",
        )
        return fractions.mapIndexed { idx, frac ->
            val rawStart = (safeTotal * frac).toLong()
            val startMs = rawStart.coerceIn(minStart, maxStart)
            val endMs = (startMs + safeHookMs).coerceAtMost(safeTotal)
            val cueHint = cues.firstOrNull { (it.startUs / 1000L) in startMs..endMs }
                ?.text
                ?.replace('\n', ' ')
                ?.replace('\u001E', ' ')
                ?.trim()
                ?.take(48)
                .orEmpty()
            HookClipPlan(
                id = "cold_fb_${idx}_$startMs",
                startMs = startMs,
                endMs = endMs,
                label = if (cueHint.isNotBlank()) cueHint else titles[idx],
                reason = reasons[idx],
                enabled = (idx == 0),
            )
        }
    }

    internal fun normalizeDramaShortClips(
        clips: List<HookClipPlan>,
        totalDurationMs: Long,
        targetDurationMs: Long,
    ): List<HookClipPlan> {
        val safeTotal = totalDurationMs.coerceAtLeast(15_000L)
        return clips.take(4).mapIndexed { idx, clip ->
            val (s, e) = buildDramaShortRange(
                startMs = clip.startMs,
                durationMs = targetDurationMs,
                totalDurationMs = safeTotal,
            )
            clip.copy(
                startMs = s,
                endMs = e,
                enabled = (idx == 0),
            )
        }
    }

    internal fun buildDramaShortFallbackClips(
        totalDurationMs: Long,
        targetDurationMs: Long,
        cues: List<SubtitleCue>,
    ): List<HookClipPlan> {
        val safeTotal = totalDurationMs.coerceAtLeast(15_000L)
        val fractions = listOf(0.50, 0.32, 0.70)
        val titles = listOf(
            "ဒရာမာအခန်း #1 (ဗီဒီယိုအလယ်ပိုင်း · အကြံပြု)",
            "ဒရာမာအခန်း #2 (ရှေ့ပိုင်းအလှည့်အပြောင်း)",
            "ဒရာမာအခန်း #3 (အဆုံးမတိုင်ခင် အရှိန်မြင့်ခန်း)",
        )
        val reasons = listOf(
            "အပိုင်းမဆက်ဘဲ အခန်းတစ်ခုတည်း ဆက်တိုက်ဖြတ်ထုတ်မည့် 9:16 Short",
            "စမှတ်နဲ့ ကြာချိန်ကို Slider နဲ့ လိုသလို ပြင်နိုင်ပါသည်",
            "အပိုင်းမဆက်ဘဲ 9:16 ဒေါင်လိုက် Short ထုတ်ရန် အသင့်ဖြစ်သည်",
        )
        return fractions.mapIndexed { idx, frac ->
            val (s, e) = buildDramaShortRange(
                startMs = (safeTotal * frac).toLong(),
                durationMs = targetDurationMs,
                totalDurationMs = safeTotal,
            )
            val cueHint = cues.firstOrNull { (it.startUs / 1000L) in s..e }
                ?.text
                ?.replace('\n', ' ')
                ?.replace('\u001E', ' ')
                ?.trim()
                ?.take(48)
                .orEmpty()
            HookClipPlan(
                id = "drama_fb_${idx}_$s",
                startMs = s,
                endMs = e,
                label = if (cueHint.isNotBlank()) cueHint else titles[idx],
                reason = reasons[idx],
                enabled = (idx == 0),
            )
        }
    }

    internal fun buildFallbackClips(
        totalDurationMs: Long,
        targetMs: Long,
        cues: List<SubtitleCue>,
    ): List<HookClipPlan> {
        val clipCount = when {
            targetMs <= 90_000L -> 4
            targetMs <= 210_000L -> 6
            targetMs <= 360_000L -> 9
            else -> 12
        }
        val perClipMs = (targetMs / clipCount).coerceIn(10_000L, 45_000L)
        // Spread across 2%..88% (avoiding ending credits / final spoiler)
        val usableEnd = (totalDurationMs * 0.88).toLong().coerceAtLeast(perClipMs + 1_000L)
        val step = if (clipCount > 1) {
            ((usableEnd - perClipMs).coerceAtLeast(0L) / (clipCount - 1)).coerceAtLeast(1_000L)
        } else 0L

        return List(clipCount) { idx ->
            val start = (totalDurationMs * 0.02).toLong() + idx * step
            val clampedStart = start.coerceIn(0L, (totalDurationMs - perClipMs).coerceAtLeast(0L))
            val clampedEnd = (clampedStart + perClipMs).coerceAtMost(totalDurationMs)
            val hint = cues.firstOrNull { (it.startUs / 1000L) in clampedStart..clampedEnd }
                ?.text
                ?.replace('\n', ' ')
                ?.replace('\u001E', ' ')
                ?.trim()
                ?.take(48)
                .orEmpty()
            HookClipPlan(
                id = "fb_${idx}_$clampedStart",
                startMs = clampedStart,
                endMs = clampedEnd,
                label = if (hint.isNotBlank()) hint else "အခန်းကောက်နုတ်ချက် #${idx + 1}",
                reason = if (idx == 0) "အဖွင့်စိတ်ဝင်စားဖွယ်အပိုင်း" else "ဇာတ်ရှိန်မြင့်တက်လာတဲ့အပိုင်း",
                enabled = true,
            )
        }
    }

    private fun extractResponseText(rawJson: String): String {
        val candidates = JSONObject(rawJson).optJSONArray("candidates") ?: return ""
        val parts = candidates.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts") ?: return ""
        return buildString {
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (!p.optBoolean("thought", false)) {
                    append(p.optString("text"))
                }
            }
        }
    }

    private fun formatMmSs(totalSec: Long): String {
        val m = totalSec / 60L
        val s = totalSec % 60L
        return String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }
}
