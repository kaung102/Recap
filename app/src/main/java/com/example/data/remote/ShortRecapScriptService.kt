package com.example.data.remote

import com.example.data.local.SegmentEntity
import com.example.data.local.TargetLanguage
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
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ShortRecapBeat(
    val startMs: Long,
    val endMs: Long,
    val sourceText: String,
    val narrationText: String,
)

data class ShortRecapResult(
    val beats: List<ShortRecapBeat>,
    val modelUsed: String,
    val targetMinutes: Int,
)

/**
 * Turns a full-length movie transcript (hundreds/thousands of dialogue lines) into a tight,
 * connected ~10/15/20-minute Burmese (or Thai) Movie Recap script mapped to exact original
 * video timestamps so Step 4 (Voice Over) and Step 5 (Render) run through the exact same
 * studio pipeline ~10x faster.
 */
class ShortRecapScriptService {

    companion object {
        val TARGET_MINUTE_OPTIONS = listOf(10, 15, 20)
        const val DEFAULT_TARGET_MINUTES = 15

        private const val AVG_SEC_PER_BEAT = 9.5f
        private const val MAX_TRANSCRIPT_LINES_IN_PROMPT = 480

        fun targetBeatCount(targetMinutes: Int): Int {
            val safeMins = targetMinutes.coerceIn(5, 30)
            return ((safeMins * 60f) / AVG_SEC_PER_BEAT).toInt().coerceIn(32, 180)
        }

        fun formatTimestamp(ms: Long): String {
            val sec = (ms.coerceAtLeast(0L) / 1000L)
            val h = sec / 3600L
            val m = (sec % 3600L) / 60L
            val s = sec % 60L
            return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            else String.format(Locale.US, "%02d:%02d", m, s)
        }

        /**
         * Downsamples very long transcripts uniformly from 0% to 100% so Gemini always sees the
         * beginning, rising action, climax, and ending while keeping token usage fast and safe.
         */
        fun sampleTranscriptForPrompt(
            sourceSegments: List<SegmentEntity>,
            maxLines: Int = MAX_TRANSCRIPT_LINES_IN_PROMPT,
        ): List<Pair<Int, SegmentEntity>> {
            if (sourceSegments.isEmpty()) return emptyList()
            if (sourceSegments.size <= maxLines) {
                return sourceSegments.mapIndexed { idx, seg -> idx to seg }
            }
            val result = ArrayList<Pair<Int, SegmentEntity>>(maxLines)
            val lastIdx = sourceSegments.lastIndex
            for (i in 0 until maxLines) {
                val origIdx = ((i.toLong() * lastIdx) / (maxLines - 1).coerceAtLeast(1)).toInt()
                    .coerceIn(0, lastIdx)
                if (result.lastOrNull()?.first != origIdx) {
                    result.add(origIdx to sourceSegments[origIdx])
                }
            }
            return result
        }

        fun buildManualShortRecapPrompt(
            movieTitle: String,
            sourceSegments: List<SegmentEntity>,
            targetMinutes: Int,
            targetLanguage: TargetLanguage,
        ): String {
            val beatCount = targetBeatCount(targetMinutes)
            val langLabel = if (targetLanguage == TargetLanguage.THAI) "Thai" else "natural spoken Burmese (Myanmar Unicode)"
            val sampled = sampleTranscriptForPrompt(sourceSegments)
            val transcriptBlock = buildString {
                sampled.forEach { (idx, seg) ->
                    val line = seg.sourceText.replace('\n', ' ').trim().take(120)
                    if (line.isNotBlank()) {
                        appendLine("[$idx|${formatTimestamp(seg.startMs)}] $line")
                    }
                }
            }

            return """
You are a top YouTube Movie Recap scriptwriter.
Turn this full-length movie ("$movieTitle") into a gripping, continuous **$targetMinutes-minute movie recap** in **$langLabel**.

STRICT RULES:
1. Cover the ENTIRE movie chronologically from opening hook -> setup -> major conflicts -> plot twists -> climax -> ending. NEVER stop halfway or skip the ending!
2. Produce approximately **$beatCount narrated scenes (beats)** evenly paced across the full runtime so the voiceover lasts about **$targetMinutes minutes** total (roughly 20–32 spoken words per beat).
3. Write in natural, exciting third-person storytelling style (like a movie recap narrator telling the story smoothly — NOT literal subtitles).
4. Every beat MUST use ONLY $langLabel. NO Chinese/Japanese/Korean characters, NO stage directions, NO markdown commentary.
5. Reference valid line indices from the transcript below:
   - `"s"`: starting line index (integer)
   - `"e"`: ending line index (integer, >= s)
   - `"t"`: recap narration text in $langLabel
6. Return **ONLY** a valid JSON array — no markdown fences, no intro text:
[{"s":0,"e":4,"t":"..."},{"s":8,"e":14,"t":"..."}]

TRANSCRIPT (${sourceSegments.size} total lines, sampled evenly):
$transcriptBlock
            """.trimIndent()
        }

        /**
         * Parses Gemini or manually pasted JSON recap beats and locks every beat to real
         * chronological source timestamps from [sourceSegments].
         */
        fun parseShortRecapJson(
            rawResponse: String,
            sourceSegments: List<SegmentEntity>,
            targetLanguage: TargetLanguage,
        ): List<ShortRecapBeat> {
            if (sourceSegments.isEmpty()) return emptyList()
            val cleaned = rawResponse
                .trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()

            val startArr = cleaned.indexOf('[')
            val endArr = cleaned.lastIndexOf(']')
            if (startArr < 0 || endArr <= startArr) return emptyList()

            val jsonText = cleaned.substring(startArr, endArr + 1)
            val arr = runCatching { JSONArray(jsonText) }.getOrNull() ?: return emptyList()

            val lastIdx = sourceSegments.lastIndex
            val parsed = mutableListOf<ShortRecapBeat>()

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val text = obj.optString("t")
                    .ifBlank { obj.optString("text") }
                    .ifBlank { obj.optString("narration") }
                    .trim()
                if (text.isBlank()) continue
                if (!isCleanRecapNarration(text, targetLanguage)) continue

                val sIdxRaw = obj.optInt("s", obj.optInt("start", -1))
                val eIdxRaw = obj.optInt("e", obj.optInt("end", sIdxRaw))
                if (sIdxRaw < 0) continue

                val sIdx = sIdxRaw.coerceIn(0, lastIdx)
                val eIdx = eIdxRaw.coerceIn(sIdx, minOf(lastIdx, sIdx + 30))

                val startSeg = sourceSegments[sIdx]
                val endSeg = sourceSegments[eIdx]
                val startMs = startSeg.startMs.coerceAtLeast(0L)
                val endMs = maxOf(endSeg.endMs, startMs + 3_000L)
                val srcSnippet = if (sIdx == eIdx) {
                    startSeg.sourceText.take(140)
                } else {
                    "${startSeg.sourceText.take(70)} … ${endSeg.sourceText.take(70)}"
                }

                parsed.add(
                    ShortRecapBeat(
                        startMs = startMs,
                        endMs = endMs,
                        sourceText = srcSnippet,
                        narrationText = text,
                    )
                )
            }

            return parsed
                .sortedBy { it.startMs }
                .distinctBy { "${it.startMs}_${it.narrationText.take(24)}" }
        }

        private fun isCleanRecapNarration(text: String, targetLanguage: TargetLanguage): Boolean {
            if (text.length < 4) return false
            // Reject leftover CJK characters leaking from Chinese movie transcripts
            val hasCjk = text.any { ch ->
                val c = ch.code
                c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF || c in 0x3040..0x30FF || c in 0xAC00..0xD7AF
            }
            if (hasCjk) return false
            return when (targetLanguage) {
                TargetLanguage.MYANMAR -> text.any { it.code in 0x1000..0x109F }
                TargetLanguage.THAI -> text.any { it.code in 0x0E00..0x0E7F }
            }
        }

        fun toSegmentEntities(projectId: Long, beats: List<ShortRecapBeat>): List<SegmentEntity> =
            beats.mapIndexed { idx, beat ->
                SegmentEntity(
                    id = 0L,
                    projectId = projectId,
                    orderIndex = idx,
                    startMs = beat.startMs,
                    endMs = beat.endMs,
                    sourceText = beat.sourceText,
                    translatedText = beat.narrationText,
                    voiceAudioPath = "",
                    voiceDurationMs = 0L,
                    voiceIdUsed = "",
                )
            }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val fallbackModels = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-3-flash-preview",
        "gemini-2.0-flash",
    )

    suspend fun generateShortRecap(
        apiKeys: List<String>,
        preferredModelId: String,
        movieTitle: String,
        sourceSegments: List<SegmentEntity>,
        targetMinutes: Int,
        targetLanguage: TargetLanguage,
        onStatus: (String) -> Unit = {},
    ): ShortRecapResult = withContext(Dispatchers.IO) {
        val cleanKeys = apiKeys.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        require(cleanKeys.isNotEmpty()) { "Gemini API key is missing. Add it in Settings." }
        require(sourceSegments.isNotEmpty()) { "No transcript lines found. Complete Step 2 Transcription first." }

        val models = buildList {
            if (preferredModelId.isNotBlank() && preferredModelId != "auto") add(preferredModelId)
            fallbackModels.forEach { if (it !in this) add(it) }
        }

        val prompt = buildManualShortRecapPrompt(
            movieTitle = movieTitle,
            sourceSegments = sourceSegments,
            targetMinutes = targetMinutes,
            targetLanguage = targetLanguage,
        )

        var lastError: String? = null
        val minAcceptableBeats = (targetBeatCount(targetMinutes) * 0.25f).toInt().coerceAtLeast(10)

        for (model in models) {
            for ((keyIdx, apiKey) in cleanKeys.withIndex()) {
                currentCoroutineContext().ensureActive()
                onStatus("AI က $targetMinutes မိနစ်စာ အနှစ်ချုပ် ရေးနေပါသည် ($model · Key ${keyIdx + 1})...")
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
                val payload = JSONObject().apply {
                    put(
                        "contents",
                        JSONArray().put(
                            JSONObject().put(
                                "parts",
                                JSONArray().put(JSONObject().put("text", prompt))
                            )
                        )
                    )
                    put(
                        "generationConfig",
                        JSONObject().apply {
                            put("temperature", 0.55)
                            put("maxOutputTokens", 8192)
                            put("responseMimeType", "application/json")
                        }
                    )
                }.toString()

                val req = Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                try {
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            lastError = "HTTP ${resp.code} ($model)"
                            if (resp.code == 429 || resp.code in 500..599 || resp.code == 403 || resp.code == 404) {
                                return@use
                            }
                            error("Gemini error: $lastError")
                        }

                        val text = extractTextFromGeminiResponse(body)
                        val beats = parseShortRecapJson(text, sourceSegments, targetLanguage)
                        if (beats.size >= minAcceptableBeats) {
                            return@withContext ShortRecapResult(
                                beats = beats,
                                modelUsed = model,
                                targetMinutes = targetMinutes,
                            )
                        } else {
                            lastError = "AI returned too few valid recap scenes (${beats.size})"
                        }
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    lastError = e.message ?: "Request failed"
                }
            }
        }

        error(lastError ?: "Short Recap script generation failed.")
    }

    private fun extractTextFromGeminiResponse(rawJson: String): String {
        val root = JSONObject(rawJson)
        val candidates = root.optJSONArray("candidates") ?: return ""
        val first = candidates.optJSONObject(0) ?: return ""
        val content = first.optJSONObject("content") ?: return ""
        val parts = content.optJSONArray("parts") ?: return ""
        return buildString {
            for (i in 0 until parts.length()) {
                append(parts.optJSONObject(i)?.optString("text").orEmpty())
            }
        }
    }
}
