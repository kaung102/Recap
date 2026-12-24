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
 * Uses Gemini to analyze subtitles/segments from a finished recap video and assemble an
 * exciting, non-spoiler teaser trailer (~1 to 10 min, default 5 min) ordered with the
 * strongest cliffhanger hook first.
 */
class HookPlannerService {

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
        onStatus: (String) -> Unit = {},
    ): HookPlanResult = planHooks(
        apiKeys = GeminiKeyPool.parseKeys(apiKey),
        cues = cues,
        totalDurationMs = totalDurationMs,
        targetMinutes = targetMinutes,
        hookMode = hookMode,
        onStatus = onStatus,
    )

    suspend fun planHooks(
        apiKeys: List<String>,
        cues: List<SubtitleCue>,
        totalDurationMs: Long,
        targetMinutes: Int,
        hookMode: HookMode = HookMode.TEASER,
        onStatus: (String) -> Unit = {},
    ): HookPlanResult = withContext(Dispatchers.IO) {
        val safeTotalMs = totalDurationMs.coerceAtLeast(15_000L)
        val targetMs = (targetMinutes.coerceIn(1, 10) * 60_000L).coerceAtMost(safeTotalMs)

        // If no SRT/segments or no Gemini key, generate a clean evenly-spaced preview plan
        val candidateKeys = GeminiKeyPool.orderedCandidates(apiKeys)
        if (candidateKeys.isEmpty() || cues.isEmpty()) {
            val reason = when {
                cues.isEmpty() -> "No subtitles provided — created evenly spaced highlight clips."
                else -> "No Gemini API key set — created evenly spaced highlight clips."
            }
            return@withContext HookPlanResult(
                clips = buildFallbackClips(safeTotalMs, targetMs, cues),
                usedFallback = true,
                modelUsed = "Auto Highlight Split",
                summaryNote = reason,
            )
        }

        val prompt = buildHookPrompt(cues, safeTotalMs, targetMinutes, hookMode)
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
                            return@withContext HookPlanResult(
                                clips = parsed,
                                usedFallback = false,
                                modelUsed = modelId,
                                summaryNote = "AI selected ${parsed.size} high-tension hook moments.",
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
        HookPlanResult(
            clips = buildFallbackClips(safeTotalMs, targetMs, cues),
            usedFallback = true,
            modelUsed = "Fallback Highlights",
            summaryNote = "Gemini unavailable (${lastError?.message?.take(60) ?: "network"}) — generated draft clips you can adjust.",
        )
    }

    internal fun buildHookPrompt(
        cues: List<SubtitleCue>,
        totalDurationMs: Long,
        targetMinutes: Int,
        hookMode: HookMode = HookMode.TEASER,
    ): String {
        val totalSec = totalDurationMs / 1000L
        val targetSec = (targetMinutes.coerceIn(1, 10) * 60L).coerceAtMost(totalSec)

        // Downsample cues if a very long recap has > 280 lines so prompt stays fast and cheap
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
