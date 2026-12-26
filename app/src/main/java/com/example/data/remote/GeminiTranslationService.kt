package com.example.data.remote

import com.example.data.local.SegmentEntity
import com.example.data.local.TargetLanguage
import com.example.data.local.TranslationStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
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

data class GeminiModelOption(
    val id: String,
    val displayName: String,
    val subtitle: String = "",
    val provider: String = "Gemini",
    val tierLabel: String = "Free",
)

data class TranslationBatchResult(
    val translations: Map<Int, String>,
    val notesJson: String? = null,
    val isZeroBased: Boolean = true,
)

data class ManualTranslationPart(
    val partNumber: Int,
    val startOffset: Int,
    val segments: List<SegmentEntity>,
) {
    val endOffsetInclusive: Int get() = if (segments.isEmpty()) startOffset else startOffset + segments.lastIndex
}

data class ManualJsonPartFilter(
    val acceptedInPart: Map<Int, String>,
    val ignoredOutsidePartCount: Int,
)

class GeminiTranslationService {

    companion object {
        const val DEFAULT_RETELL_PART_SIZE = 240
        const val DEFAULT_TRANSLATE_PART_SIZE = 240
        const val SUB_BATCH_FALLBACK_SIZE = 120
        const val AUTO_RETELL_BATCH_SIZE = 80
        const val AUTO_TRANSLATE_BATCH_SIZE = 100
        const val AUTO_SUB_BATCH_FALLBACK_SIZE = 40
        const val PREVIOUS_LINES_CONTEXT_COUNT = 5

        fun partSizeFor(style: TranslationStyle): Int = when (style) {
            TranslationStyle.RETELL -> DEFAULT_RETELL_PART_SIZE
            TranslationStyle.TRANSLATE -> DEFAULT_TRANSLATE_PART_SIZE
        }

        fun autoBatchSizeFor(style: TranslationStyle): Int = when (style) {
            TranslationStyle.RETELL -> AUTO_RETELL_BATCH_SIZE
            TranslationStyle.TRANSLATE -> AUTO_TRANSLATE_BATCH_SIZE
        }

        /**
         * Restricts manual JSON imports strictly to the active part's ID range so mistyped IDs
         * (e.g. LLM writing 107 instead of 1107 in Part 3) never silently overwrite another part.
         */
        fun filterManualTranslationsForPart(
            rawTranslations: Map<Int, String>,
            isZeroBased: Boolean,
            partStartOffset: Int,
            partSize: Int,
        ): ManualJsonPartFilter {
            val partEndExclusive = partStartOffset + partSize.coerceAtLeast(0)
            val accepted = linkedMapOf<Int, String>()
            var ignoredOutside = 0
            rawTranslations.forEach { (rawId, text) ->
                val cleanText = text.trim()
                if (cleanText.isBlank()) return@forEach
                val normalizedId = if (isZeroBased) rawId else (rawId - 1)
                if (normalizedId in partStartOffset until partEndExclusive) {
                    accepted[normalizedId] = cleanText
                } else {
                    ignoredOutside++
                }
            }
            return ManualJsonPartFilter(
                acceptedInPart = accepted,
                ignoredOutsidePartCount = ignoredOutside,
            )
        }

        /**
         * Splits missing/invalid segment indices into strictly contiguous batches of at most
         * [maxBatchSize], so Auto Translation resumes from the exact line where it stopped
         * (even mid-part after an app kill or offline drop) without re-translating clean lines.
         */
        fun findContiguousMissingBatches(
            segments: List<SegmentEntity>,
            targetLanguage: TargetLanguage,
            maxBatchSize: Int = DEFAULT_RETELL_PART_SIZE,
        ): List<List<Int>> {
            val badIds = findProblemSegmentIndices(segments, 0, targetLanguage)
            if (badIds.isEmpty()) return emptyList()
            val limit = maxBatchSize.coerceAtLeast(1)
            val batches = mutableListOf<List<Int>>()
            var current = mutableListOf<Int>()
            for (id in badIds) {
                val breaksRun = current.isNotEmpty() && id != current.last() + 1
                val hitsLimit = current.size >= limit
                if (breaksRun || hitsLimit) {
                    batches.add(current)
                    current = mutableListOf()
                }
                current.add(id)
            }
            if (current.isNotEmpty()) batches.add(current)
            return batches
        }

        /**
         * Splits manual translation by video length:
         * - Short (<= 45m): 1 part
         * - Medium (46m - 90m, e.g. 1h 2m): 2 parts
         * - Long (> 90m, e.g. 2h - 3h+): 3 parts
         */
        fun recommendedManualPartCount(durationMs: Long, segmentCount: Int): Int {
            if (segmentCount <= 0) return 1
            val minutes = durationMs / 60_000L
            return when {
                minutes <= 45L -> 1
                minutes <= 90L -> 2
                else -> 3
            }.coerceAtMost(segmentCount)
        }

        fun splitIntoManualParts(
            segments: List<SegmentEntity>,
            durationMs: Long,
        ): List<ManualTranslationPart> {
            if (segments.isEmpty()) return emptyList()
            val inferredDurationMs = if (durationMs > 0L) durationMs else (segments.lastOrNull()?.endMs ?: 0L)
            val partCount = recommendedManualPartCount(inferredDurationMs, segments.size)
            val baseSize = segments.size / partCount
            val remainder = segments.size % partCount
            val result = mutableListOf<ManualTranslationPart>()
            var offset = 0
            for (i in 0 until partCount) {
                val size = baseSize + if (i < remainder) 1 else 0
                result.add(
                    ManualTranslationPart(
                        partNumber = i + 1,
                        startOffset = offset,
                        segments = segments.subList(offset, offset + size),
                    )
                )
                offset += size
            }
            return result
        }

        /**
         * Detects missing, leftover Chinese, or untranslated English lines for the chosen target language.
         * Returns 0-based global segment indices that need re-translation.
         */
        fun findProblemSegmentIndices(
            segments: List<SegmentEntity>,
            startOffset: Int,
            targetLanguage: TargetLanguage,
        ): List<Int> {
            val bad = mutableListOf<Int>()
            segments.forEachIndexed { localIdx, seg ->
                if (!isValidTargetTranslation(seg.translatedText, seg.sourceText, targetLanguage)) {
                    bad.add(startOffset + localIdx)
                }
            }
            return bad
        }

        fun containsCjkCharacters(text: String): Boolean =
            text.any { it in '\u4E00'..'\u9FFF' || it in '\u3400'..'\u4DBF' || it in '\uF900'..'\uFAFF' }

        fun isValidTargetTranslation(
            translatedRaw: String,
            sourceRaw: String,
            targetLanguage: TargetLanguage,
        ): Boolean {
            val t = translatedRaw.trim()
            if (t.isBlank()) return false

            if (containsCjkCharacters(t)) return false

            val sourceHasLetters = sourceRaw.any { it.isLetter() }
            if (!sourceHasLetters) return true

            return when (targetLanguage) {
                TargetLanguage.MYANMAR -> {
                    val myCount = t.count { it in '\u1000'..'\u109F' || it in '\uAA60'..'\uAA7F' }
                    val latinCount = t.count { it in 'a'..'z' || it in 'A'..'Z' }
                    val latinWords = Regex("[A-Za-z]{2,}").findAll(t).count()
                    if (myCount == 0) return false
                    if (latinWords >= 3 && latinCount > myCount) return false
                    true
                }
                TargetLanguage.THAI -> {
                    val thCount = t.count { it in '\u0E00'..'\u0E7F' }
                    val latinCount = t.count { it in 'a'..'z' || it in 'A'..'Z' }
                    val latinWords = Regex("[A-Za-z]{2,}").findAll(t).count()
                    if (thCount == 0) return false
                    if (latinWords >= 3 && latinCount > thCount) return false
                    true
                }
            }
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(75, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    val defaultModels: List<GeminiModelOption> = listOf(
        GeminiModelOption(
            id = "auto",
            displayName = "Auto (အကောင်းဆုံး model ကို အလိုလို ရွေးမယ်)",
            subtitle = "Automatically chooses best available Gemini model with failover",
        ),
        GeminiModelOption(id = "gemini-3.5-flash-lite", displayName = "gemini-3.5-flash-lite"),
        GeminiModelOption(id = "gemini-3-flash-preview", displayName = "gemini-3-flash-preview"),
        GeminiModelOption(id = "gemini-2.5-flash", displayName = "gemini-2.5-flash"),
        GeminiModelOption(id = "gemini-2.5-flash-lite", displayName = "gemini-2.5-flash-lite"),
        GeminiModelOption(id = "gemini-2.5-pro", displayName = "gemini-2.5-pro", tierLabel = "Pro"),
    )

    fun isRetiredModelId(modelId: String): Boolean {
        val lower = modelId.lowercase()
        return lower.contains("gemini-2.0") ||
            lower.contains("gemini-1.5") ||
            lower.contains("gemini-1.0")
    }

    suspend fun verifyAndFetchModels(apiKey: String): Result<List<GeminiModelOption>> =
        verifyAndFetchModels(GeminiKeyPool.parseKeys(apiKey))

    suspend fun verifyAndFetchModels(apiKeys: List<String>): Result<List<GeminiModelOption>> =
        withContext(Dispatchers.IO) {
            val orderedKeys = GeminiKeyPool.orderedCandidates(apiKeys)
            if (orderedKeys.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Gemini API key is empty."))
            }

            var lastError: Throwable? = null
            for (clean in orderedKeys) {
                val attempt = runCatching {
                    val request = Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models?key=$clean")
                        .get()
                        .build()

                client.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val msg = runCatching {
                            JSONObject(raw).optJSONObject("error")?.optString("message")
                        }.getOrNull()
                        error("Gemini API error (${response.code}): ${msg.orEmpty().ifBlank { raw }}")
                    }

                    val json = JSONObject(raw)
                    val arr = json.optJSONArray("models") ?: JSONArray()
                    val fetched = mutableListOf<GeminiModelOption>()
                    fetched.add(defaultModels.first())

                    val seen = mutableSetOf("auto")
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val name = obj.optString("name").removePrefix("models/")
                        val methods = obj.optJSONArray("supportedGenerationMethods")
                        val supportsGenerate = (0 until (methods?.length() ?: 0)).any {
                            methods?.optString(it) == "generateContent"
                        }
                        if (supportsGenerate && name.contains("gemini", ignoreCase = true) &&
                            !isRetiredModelId(name) &&
                            !name.contains("embedding", ignoreCase = true) &&
                            !name.contains("tts", ignoreCase = true) &&
                            !name.contains("image", ignoreCase = true) &&
                            seen.add(name)
                        ) {
                            val tier = if (name.contains("pro", ignoreCase = true)) "Pro" else "Free"
                            fetched.add(
                                GeminiModelOption(
                                    id = name,
                                    displayName = name,
                                    tierLabel = tier,
                                )
                            )
                        }
                    }
                    GeminiKeyPool.markSuccess(clean)
                    if (fetched.size <= 1) defaultModels else fetched
                }
                }
                if (attempt.isSuccess) return@withContext attempt
                val err = attempt.exceptionOrNull()
                lastError = err
                if (err != null) {
                    val msg = err.message.orEmpty()
                    GeminiKeyPool.recordError(clean, msg)
                    if (!GeminiKeyPool.shouldFailoverToNextKey(msg)) {
                        break
                    }
                }
            }
            Result.failure(lastError ?: IllegalStateException("Gemini API key verification failed."))
        }

    fun buildPartPrompt(
        segments: List<SegmentEntity>,
        startIndexOffset: Int,
        partNumber: Int,
        totalParts: Int,
        targetLanguage: TargetLanguage,
        style: TranslationStyle,
        previousTranslatedLines: List<Triple<Int, String, String>> = emptyList(),
        storyNotesJson: String? = null,
        includeNotesSchema: Boolean = false,
    ): String {
        val count = segments.size
        val firstId = startIndexOffset
        val lastId = startIndexOffset + count - 1
        val isRetell = style == TranslationStyle.RETELL
        val isMyanmar = targetLanguage == TargetLanguage.MYANMAR

        return buildString {
            appendLine(if (isRetell) "Translation.  Retell" else "Translation.  Subtitle")
            if (totalParts > 1) {
                appendLine(
                    "This is PART $partNumber of $totalParts of a longer story. " +
                        "You translate ONLY the lines listed under LINES " +
                        "(IDs $firstId to $lastId, exactly $count lines). " +
                        "Output EXACTLY those IDs, nothing else."
                )
            } else {
                appendLine(
                    "You translate ALL lines listed under LINES " +
                        "(IDs $firstId to $lastId, exactly $count lines). " +
                        "Output EXACTLY those IDs, nothing else."
                )
            }
            appendLine()

            if (isRetell) {
                if (isMyanmar) {
                    appendLine(
                        "You have watched this whole drama. Now you are a THIRD-PERSON YouTube Movie Recap NARRATOR " +
                            "telling the story to a close friend, SCENE BY SCENE from the beginning, in everyday SPOKEN Burmese. " +
                            "CRITICAL: You are NOT translating line by line as character dialogue! " +
                            "Rewrite EVERY line—including attacks, screams, commands, questions, and exclamations—into THIRD-PERSON narrator voice. " +
                            "You already know the whole story, so you can explain WHY people do things."
                    )
                } else {
                    appendLine(
                        "You have watched this whole drama. Now you are a THIRD-PERSON YouTube Movie Recap NARRATOR " +
                            "retelling the story to a close friend, SCENE BY SCENE from the beginning, in natural SPOKEN Thai. " +
                            "CRITICAL: Do NOT translate character lines directly as spoken dialogue. " +
                            "Convert EVERY command, question, exclamation, and 1st/2nd-person line into third-person narration."
                    )
                }
            } else {
                if (isMyanmar) {
                    appendLine(
                        "You are a professional dubbing translator for movie-recap narration. " +
                            "Translate each line faithfully and naturally into everyday SPOKEN Burmese that is smooth and TTS-ready. " +
                            "Keep meanings accurate and speakable within each line's Duration."
                    )
                } else {
                    appendLine(
                        "You are translating movie/drama subtitles faithfully and naturally into spoken ${targetLanguage.displayName}. " +
                            "Keep meanings accurate, natural, and speakable within each line's Duration."
                    )
                }
            }
            appendLine()

            // SCRIPT RULE
            if (isMyanmar) {
                appendLine("SCRIPT RULE (HARD rule)")
                appendLine("- Myanmar script ONLY. If even ONE letter is not Myanmar script,")
                appendLine("  the line is REJECTED. No English, Korean, Chinese (Han), Thai or")
                appendLine("  Devanagari characters, no letters from any other script, no romanization.")
                appendLine("- Names, places and foreign words are written in Burmese script, spelled the same way in all lines.")
                appendLine("- English words, brands and acronyms (CEO, DNA, VIP, ...) are written in Burmese")
                appendLine("  script BY SOUND, letter by letter — CEO -> စီအီးအို, DNA -> ဒီအန်အေ.")
                appendLine("  Brands too: iPhone -> အိုင်ဖုန်း, Google -> ဂူဂဲလ်, YouTube -> ယူကျူ့ပ်.")
                appendLine("  NEVER keep Latin letters, not even for a famous name.")
                appendLine("- Numbers, years, money and units: Write numbers with Burmese digits ၀-၉ or in Burmese words — never ASCII 0-9.")
            } else {
                appendLine("SCRIPT RULE (HARD rule)")
                appendLine("- Thai script ONLY. No English, Korean, Chinese (Han), Burmese or Devanagari characters, no romanization.")
                appendLine("- Names, places and foreign words are written in Thai script, spelled the same way in all lines.")
                appendLine("- English words, brands and acronyms (CEO, DNA, VIP, ...) are written in Thai script BY SOUND. NEVER keep Latin letters.")
                appendLine("- Numbers, years, money and units: Write numbers naturally in Thai words or Thai numerals — never leave stray ASCII words.")
            }
            appendLine()

            if (isRetell) {
                // BEFORE RETELLING
                appendLine("BEFORE RETELLING, do this analysis silently:")
                appendLine("1. Read ALL lines first to last.")
                appendLine("2. Split the story into scenes.")
                appendLine("3. For each scene work out: who is there, how they are related, what each one wants, and WHY they act the way they do (the motive, the background, what happened before). Use ONLY what the subtitles and story show.")
                appendLine("4. The subtitles come from speech recognition: words are split by spaces, some are cut or misheard. Fix obvious mistakes using the story.")
                appendLine("Do NOT output the analysis. Output only the JSON.")
                appendLine()

                // HOW TO RETELL
                appendLine("HOW TO RETELL")
                if (isMyanmar) {
                    appendLine("1. You are ONE THIRD-PERSON narrator telling the story to a friend. ALWAYS use third person (names, သူ, သူမ, ကောင်မလေး, ကောင်လေး, သူတို့, ရန်သူ). Character thoughts, attacks, screams, questions, and commands MUST all become third-person narration.")
                    appendLine("2. Everyday spoken Burmese (တယ်၊ ပါတယ်၊ ပေါ့၊ လေ). NEVER book style (သည်၊ ၏၊ ၍). It must sound natural when read aloud.")
                    appendLine("3. EXPLAIN THE WHY: when a character does or says something, tell the reason in your own words (the fear, the plan, the history between them). At the start of a new scene, set up the situation in a few words (who, where, what is going on). Only use facts the story shows. NEVER invent background, relationships, or events the subtitles do not support.")
                    appendLine("4. NO DIRECT CHARACTER DIALOGUE (STRICT RULE): NEVER output raw 1st/2nd-person character speech (ငါ၊ မင်း၊ နင်၊ ညီမလေး၊ ခင်ဗျား၊ ရှင်), raw screams (အား၊ အာ), or direct commands/questions as if a character is talking directly. Do NOT repeat '…လို့ ပြောတယ်' mechanically either—narrate what happened directly using natural verbs (ထုတ်သုံးလိုက်တယ်၊ အော်ဟစ်လိုက်တယ်၊ လှောင်ပြောင်လိုက်တယ်၊ သတိပေးလိုက်တယ်၊ မေးလိုက်တယ်၊ အံ့ဩသွားတယ်).")
                    appendLine("   RETELL EXAMPLES (follow this style for EVERY line):")
                    appendLine("   - Source: \"火拳!\" -> BAD: \"မီးလက်သီး။\" | GOOD: \"သူက မီးလက်သီးကို ထုတ်သုံးလိုက်တယ်\"")
                    appendLine("   - Source: \"啊!\" -> BAD: \"အား။\" | GOOD: \"ရန်သူက နာကျင်ပြီး အော်ဟစ်လိုက်တယ်\"")
                    appendLine("   - Source: \"学妹，你被光速踢过吗?\" -> BAD: \"ညီမလေး အလင်းအလျင်နဲ့ အကန်ခံဖူးလား။\" | GOOD: \"သူက ကောင်မလေးကို အလင်းအလျင်နဲ့ ကန်ခံရဖူးလားဆိုပြီး လှောင်ပြောင်လိုက်တယ်\"")
                    appendLine("   - Source: \"这就是闪闪果实。\" -> BAD: \"ဒါက အလင်းသီး စွမ်းအားပဲ။\" | GOOD: \"ဒါက တကယ်ကို ကြောက်စရာကောင်းတဲ့ အလင်းသီးရဲ့ စွမ်းအားဖြစ်နေတယ်\"")
                    appendLine("5. NO SPOILERS: you may use your knowledge of later events only to explain reasons. Do NOT tell later events early.")
                    appendLine("6. FLOW: lines are played one after another as one continuous voice. When a sentence or explanation continues into the next ID, end the line with a connecting ending (…ပြီး, …တော့, …လို့, …ပေမယ့်, …ရင်) and let the next line continue it. Do not start every line like a brand new sentence.")
                    appendLine("7. ORDER: story order stays exactly as in the input. Meaning must not jump ahead or fall behind. Content may only flow into the NEXT ID.")
                    appendLine("8. KEEP THE FACTS: roles exactly as in the source (少爷 = young master / သခင်လေး). Do not guess gender or invent relationships. Keep the tense: finished stays past, future stays future.")
                    appendLine("9. LENGTH: each ID has a Duration. Its Burmese must be speakable in that time, about 3.0 syllables per second. Put extra explanation in longer Duration slots. Duration 0.5s or less: only 1-2 short syllables; let the neighbouring ID carry the rest.")
                } else {
                    appendLine("1. You are ONE third-person narrator telling the story to a friend. ALWAYS use third person. Every command, reaction, question, and inner thought becomes third-person narration.")
                    appendLine("2. Everyday spoken Thai narrator tone. Avoid stiff written/formal style. It must sound natural when read aloud.")
                    appendLine("3. EXPLAIN THE WHY using only facts shown in the story. Never invent background, relationships, or events.")
                    appendLine("4. NO DIRECT CHARACTER DIALOGUE (STRICT): NEVER output raw first-person/second-person character dialogue, commands, or exclamations. Always narrate what the character did, warned, realized, asked, or felt — avoid repeating 'he said / she said' mechanically.")
                    appendLine("5. RETELL EXAMPLE:")
                    appendLine("   - Source: \"跑远点儿!\"")
                    appendLine("     BAD (direct dialogue - WRONG): \"วิ่งหนีไปให้ไกลๆ\"")
                    appendLine("     GOOD (narrator retell - CORRECT): \"เขาตะโกนเตือนให้ทุกคนรีบหนีไปให้ไกล\"")
                    appendLine("6. NO SPOILERS: do NOT tell later events early.")
                    appendLine("7. FLOW: lines play sequentially as one continuous voice. Connect smoothly into the next ID when a sentence continues.")
                    appendLine("8. ORDER: keep story order exact. Content may only flow into the NEXT ID.")
                    appendLine("9. KEEP THE FACTS: keep character roles, gender, and tense faithful to the source.")
                    appendLine("10. LENGTH: each ID has a Duration. Fit speech naturally to that duration (roughly 3 syllables per second). Duration 0.5s or less: keep very short (1-2 syllables).")
                }
                appendLine()
            } else {
                appendLine("HOW TO TRANSLATE (TTS-FRIENDLY DUBBING RULES)")
                if (isMyanmar) {
                    appendLine("1. Translate faithfully into natural, everyday spoken Burmese (တယ်၊ ပါတယ်၊ ပေါ့၊ လေ၊ နော်၊ ကွာ၊ ဟ). NEVER book style (သည်၊ ၏၊ ၍). Vary natural endings — do not repeat the same ending on every line.")
                    appendLine("2. TTS-FRIENDLY OUTPUT: write out numbers using Burmese digits ၀-၉ or Burmese words. NEVER include symbols like % + & @ # ~ / - or brackets, quotation marks, emoji, '...' or '—'. Write spoken Burmese equivalents (e.g., ရာခိုင်နှုန်း instead of %).")
                    appendLine("3. NEVER end any line with '၊'. Only put '။' when a complete sentence genuinely ends in that ID.")
                } else {
                    appendLine("1. Translate faithfully into natural, everyday spoken Thai suitable for subtitles and voiceover.")
                }
                appendLine("4. Fix obvious speech-recognition typos/cuts using the surrounding story context.")
                appendLine("5. Keep exact character roles, names, relationships, and tense faithful to the source.")
                appendLine("6. LENGTH: fit each ID's Duration (~3.0 syllables per second). Duration 0.5s or less: only 1-2 short syllables.")
                appendLine("7. Keep story order exact; do not merge two IDs into one or skip any ID.")
                appendLine()
            }

            // PUNCTUATION
            appendLine("PUNCTUATION (important for the voice)")
            appendLine("- Each line is read aloud by a text-to-speech voice as a separate clip.")
            if (isMyanmar) {
                appendLine("- If a sentence CONTINUES into the next ID, end the line with NO punctuation at all (no ၊ and no ။). Just stop after the connecting ending.")
                appendLine("- Use '။' ONLY when the sentence really ends in this ID.")
                appendLine("- ONE sentence per ID at most: never put '။' in the middle of a line.")
                appendLine("- Use '၊' very rarely and NEVER at the end of a line. Write each line as one smooth breath. Never put '၊' after a short phrase (1-4 words).")
            } else {
                appendLine("- Keep each line as one smooth breath without unnecessary punctuation.")
                appendLine("- Avoid cramming multiple separate sentences into one ID.")
            }
            appendLine()

            // Continuation block for Part 2..Y
            if (partNumber > 1) {
                appendLine("CONTINUE THE STORY")
                appendLine(
                    "This is NOT the beginning — it is PART $partNumber of $totalParts. " +
                        "Continue seamlessly from the previous part using the exact same narrator tone, character names, roles, and ${if (isMyanmar) "Burmese" else "Thai"} spellings."
                )
                if (!storyNotesJson.isNullOrBlank()) {
                    appendLine()
                    appendLine("STORY NOTES FROM PREVIOUS PART (keep names/roles/glossary consistent, and update with any new characters/terms):")
                    appendLine(storyNotesJson.trim())
                }
                if (previousTranslatedLines.isNotEmpty()) {
                    appendLine()
                    appendLine("PREVIOUS LINES (read-only context — DO NOT include these IDs in your output):")
                    previousTranslatedLines.takeLast(PREVIOUS_LINES_CONTEXT_COUNT).forEach { (prevId, prevSrc, prevTrans) ->
                        appendLine("ID: $prevId | Source: \"${escapeLineText(prevSrc)}\" | Translated: \"${escapeLineText(prevTrans)}\"")
                    }
                }
                appendLine()
            }

            // STRICT RULES
            appendLine("STRICT RULES")
            appendLine("- EXACTLY one output item per input ID. Same IDs, same order, same count.")
            appendLine("- Do NOT put two IDs' content into one line. Do NOT skip any ID.")
            appendLine("- Do NOT leave any line empty. Do NOT repeat the same words in two lines.")
            appendLine("- Each ID contains only the part of the story that belongs to its own time slot.")
            appendLine("- No notes, no markdown, no code fences.")
            appendLine()

            // SELF-CHECK
            appendLine("SELF-CHECK BEFORE YOU ANSWER (silently)")
            appendLine("1. The number of items equals $count (N = $count). First ID = $firstId, last ID = $lastId. No ID missing or repeated; no ID outside the range.")
            appendLine("2. The first ID and the last ID match the input. No ID missing, none repeated.")
            if (isMyanmar) {
                appendLine("3. No English / Korean / Chinese / Thai characters anywhere in any text, and no ASCII digits 0-9 (use ၀-၉ or Burmese words).")
                appendLine("4. No book style (သည်၊ ၏၊ ၍), no '။' in the middle of a line, and never end a line with '၊'.")
                if (isRetell) {
                    appendLine("5. RETELL VOICE CHECK (STRICT): NO line is direct character dialogue, raw scream (အား), or 1st/2nd-person speech (ငါ/မင်း/နင်/ညီမလေး/ခင်ဗျား)! EVERY single line must be third-person YouTube recap narration that explains WHY characters act and avoids repeating '…လို့ ပြောတယ်'.")
                } else {
                    appendLine("5. TRANSLATE TTS CHECK: No symbols (% + & @ # ~ / -), no brackets/quotes/emoji/'...'/'—', smooth everyday spoken Burmese.")
                }
            } else {
                appendLine("3. No English / Korean / Chinese / Burmese characters anywhere in any text.")
                if (isRetell) {
                    appendLine("4. RETELL VOICE CHECK: NO line is direct character dialogue! Every line must be third-person narrator Thai.")
                }
            }
            appendLine("${if (isRetell || isMyanmar) "6" else "5"}. Output is strictly valid JSON matching the schema below.")
            appendLine()

            // OUTPUT SCHEMA
            appendLine("OUTPUT (valid JSON only, no markdown fences, no commentary):")
            if (includeNotesSchema) {
                val langKey = if (isMyanmar) "burmese" else "thai"
                appendLine("Notes rules: summary <= 200 words, glossary <= 60 entries, do NOT use double quotes inside notes strings.")
                appendLine(
                    """{"notes":{"summary":"...","characters":[{"name":"...","role":"...","speech":"..."}],"glossary":[{"source":"...","$langKey":"..."}]},"translations":[{"id":$firstId,"text":"..."}]}"""
                )
            } else {
                val secondId = firstId + 1
                if (count >= 2) {
                    appendLine("""{"translations":[{"id":$firstId,"text":"..."},{"id":$secondId,"text":"..."}]}""")
                } else {
                    appendLine("""{"translations":[{"id":$firstId,"text":"..."}]}""")
                }
            }
            appendLine()

            // LINES
            appendLine("LINES:")
            segments.forEachIndexed { localIdx, seg ->
                val id = startIndexOffset + localIdx
                val durationSec = ((seg.endMs - seg.startMs).coerceAtLeast(100L)) / 1000.0
                val formattedDuration = String.format(Locale.US, "%.1fs", durationSec)
                val totalSec = seg.startMs.coerceAtLeast(0L) / 1000L
                val formattedTime = String.format(Locale.US, "%02d:%02d", totalSec / 60L, totalSec % 60L)
                appendLine("ID: $id | Duration: $formattedDuration | Time: $formattedTime | Text: \"${escapeLineText(seg.sourceText)}\"")
            }
        }
    }

    fun buildFixWrongLinesPrompt(
        allSegments: List<SegmentEntity>,
        problemIds: List<Int>,
        targetLanguage: TargetLanguage,
        style: TranslationStyle,
    ): String {
        val validIds = problemIds.filter { it in allSegments.indices }.distinct().sorted()
        if (validIds.isEmpty()) return ""
        val langName = if (targetLanguage == TargetLanguage.MYANMAR) "Myanmar (Burmese Unicode)" else "Thai"
        val styleLabel = if (style == TranslationStyle.RETELL) {
            "third-person YouTube movie recap narrator Retell style (NEVER direct character dialogue, commands, or 1st/2nd-person speech)"
        } else {
            "faithful subtitle Translate"
        }
        return buildString {
            appendLine("FIX WRONG OR MISSING TRANSLATION LINES")
            appendLine("Translate ONLY the listed IDs into pure, natural $langName using $styleLabel style.")
            appendLine("STRICT RULES:")
            appendLine("- Every single line MUST be written in $langName script.")
            appendLine("- Do NOT leave any Chinese characters or untranslated English sentences.")
            appendLine("- Output ONLY valid JSON: {\"translations\":[{\"id\":0,\"text\":\"...\"}]}")
            appendLine()
            appendLine("LINES TO FIX (${validIds.size} lines):")
            for (id in validIds) {
                val seg = allSegments[id]
                val durSec = (seg.endMs - seg.startMs).coerceAtLeast(0L) / 1000.0
                val fmtDur = String.format(Locale.US, "%.1fs", durSec)
                appendLine("ID: $id | Duration: $fmtDur | Text: \"${escapeLineText(seg.sourceText)}\"")
            }
        }
    }

    fun buildManualPrompt(
        segments: List<SegmentEntity>,
        targetLanguage: TargetLanguage,
        style: TranslationStyle,
        partIndex: Int = 0,
        partSize: Int = partSizeFor(style),
        previousTranslatedLines: List<Triple<Int, String, String>> = emptyList(),
        storyNotesJson: String? = null,
    ): String {
        if (segments.isEmpty()) return ""
        val parts = segments.chunked(partSize.coerceAtLeast(1))
        val safeIdx = partIndex.coerceIn(0, parts.lastIndex)
        val offset = safeIdx * partSize.coerceAtLeast(1)
        return buildPartPrompt(
            segments = parts[safeIdx],
            startIndexOffset = offset,
            partNumber = safeIdx + 1,
            totalParts = parts.size,
            targetLanguage = targetLanguage,
            style = style,
            previousTranslatedLines = previousTranslatedLines,
            storyNotesJson = storyNotesJson,
            includeNotesSchema = parts.size > 1,
        )
    }

    suspend fun translateBatch(
        apiKey: String,
        segments: List<SegmentEntity>,
        startIndexOffset: Int,
        targetLanguage: TargetLanguage,
        style: TranslationStyle,
        selectedModelId: String,
        availableModels: List<GeminiModelOption>,
        partNumber: Int = 1,
        totalParts: Int = 1,
        previousTranslatedLines: List<Triple<Int, String, String>> = emptyList(),
        storyNotesJson: String? = null,
        onStatus: (String) -> Unit = {},
    ): TranslationBatchResult = translateBatch(
        apiKeys = GeminiKeyPool.parseKeys(apiKey),
        segments = segments,
        startIndexOffset = startIndexOffset,
        targetLanguage = targetLanguage,
        style = style,
        selectedModelId = selectedModelId,
        availableModels = availableModels,
        partNumber = partNumber,
        totalParts = totalParts,
        previousTranslatedLines = previousTranslatedLines,
        storyNotesJson = storyNotesJson,
        onStatus = onStatus,
    )

    suspend fun translateBatch(
        apiKeys: List<String>,
        segments: List<SegmentEntity>,
        startIndexOffset: Int,
        targetLanguage: TargetLanguage,
        style: TranslationStyle,
        selectedModelId: String,
        availableModels: List<GeminiModelOption>,
        partNumber: Int = 1,
        totalParts: Int = 1,
        previousTranslatedLines: List<Triple<Int, String, String>> = emptyList(),
        storyNotesJson: String? = null,
        onStatus: (String) -> Unit = {},
    ): TranslationBatchResult = withContext(Dispatchers.IO) {
        val candidateKeys = GeminiKeyPool.orderedCandidates(apiKeys)
        if (candidateKeys.isEmpty()) error("Please enter your GEMINI_API_KEY in Settings first.")

        val candidateModels = resolveCandidateModels(selectedModelId, availableModels, style)
        val systemInstruction = buildSystemInstruction(targetLanguage, style)
        val promptText = buildPartPrompt(
            segments = segments,
            startIndexOffset = startIndexOffset,
            partNumber = partNumber,
            totalParts = totalParts,
            targetLanguage = targetLanguage,
            style = style,
            previousTranslatedLines = previousTranslatedLines,
            storyNotesJson = storyNotesJson,
            includeNotesSchema = false,
        )
        val temperature = if (style == TranslationStyle.RETELL) 0.55 else 0.3

        var lastError: Throwable? = null
        val overloadedModels = mutableListOf<String>()
        val unavailableModels = mutableSetOf<String>()

        // Outer loop rotates across all configured Gemini API keys (up to 100).
        // Whenever a key hits daily quota / rate limit (429) or invalid (401), fail over immediately!
        for ((keyIndex, cleanKey) in candidateKeys.withIndex()) {
            val keyBadge = if (candidateKeys.size > 1) " [Key ${keyIndex + 1}/${candidateKeys.size}]" else ""
            var keyExhaustedOrInvalid = false

            for (modelId in candidateModels) {
                if (modelId in unavailableModels) continue
                currentCoroutineContext().ensureActive()
                try {
                    onStatus("$modelId$keyBadge")
                    val rawResponse = callGenerateContent(
                        apiKey = cleanKey,
                        modelId = modelId,
                        prompt = promptText,
                        temperature = temperature,
                        systemInstruction = systemInstruction,
                    )
                    val parsed = parseTranslationResponse(rawResponse, startIndexOffset, segments.size)
                    if (parsed.translations.isNotEmpty()) {
                        GeminiKeyPool.markSuccess(cleanKey)
                        return@withContext parsed
                    }
                    lastError = IllegalStateException("Model $modelId returned empty translations.")
                } catch (e: Exception) {
                    lastError = e
                    val msg = e.message.orEmpty()
                    val isInvalidKey = GeminiKeyPool.isInvalidKeyError(
                        Regex("""HTTP\s+(\d{3})""").find(msg)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0,
                        msg,
                    )
                    val isQuota = GeminiKeyPool.isQuotaOrRateLimitError(
                        Regex("""HTTP\s+(\d{3})""").find(msg)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0,
                        msg,
                    )
                    if (isInvalidKey) {
                        GeminiKeyPool.markInvalid(cleanKey)
                        if (keyIndex < candidateKeys.lastIndex) {
                            onStatus("Key ${keyIndex + 1} invalid — switching to Key ${keyIndex + 2}...")
                            keyExhaustedOrInvalid = true
                            break
                        }
                        throw e
                    }
                    if (isQuota) {
                        GeminiKeyPool.markRateLimited(cleanKey, msg)
                        if (keyIndex < candidateKeys.lastIndex) {
                            onStatus("Key ${keyIndex + 1} limit hit — switching to Key ${keyIndex + 2}...")
                            keyExhaustedOrInvalid = true
                            break
                        }
                    }
                    val isTimeout = e is java.net.SocketTimeoutException ||
                        msg.contains("timeout", ignoreCase = true)
                    if (isTimeout && segments.size > AUTO_SUB_BATCH_FALLBACK_SIZE) {
                        onStatus("Timeout (75s), retrying ${AUTO_SUB_BATCH_FALLBACK_SIZE}-line chunks...")
                        throw e
                    }
                    val isNotFoundOrRetired = msg.contains("HTTP 404") ||
                        msg.contains("no longer available", ignoreCase = true) ||
                        msg.contains("is not found", ignoreCase = true)
                    val isOverloaded = msg.contains("HTTP 503") ||
                        msg.contains("HTTP 429") ||
                        msg.contains("HTTP 500") ||
                        msg.contains("HTTP 504") ||
                        msg.contains("high demand", ignoreCase = true) ||
                        msg.contains("overloaded", ignoreCase = true)
                    if (isNotFoundOrRetired) {
                        unavailableModels.add(modelId)
                        onStatus("$modelId unavailable (404), skipping...")
                    } else if (isOverloaded) {
                        if (!overloadedModels.contains(modelId)) overloadedModels.add(modelId)
                        onStatus("$modelId busy$keyBadge, switching...")
                    } else {
                        onStatus("$modelId failed$keyBadge, trying next...")
                    }
                }
            }
            if (keyExhaustedOrInvalid) continue
            // If we tried all models on this key without quota/invalid, don't stall endlessly on 100 keys for pure network down
            val lastMsg = lastError?.message.orEmpty()
            if (lastMsg.contains("Unable to resolve host", ignoreCase = true) ||
                lastMsg.contains("Failed to connect", ignoreCase = true)
            ) {
                break
            }
        }

        // Pass 2: if models were temporarily overloaded (503/429), wait 4s and retry with top healthy key
        val retryKey = GeminiKeyPool.orderedCandidates(apiKeys).firstOrNull()
        val retryPool = (if (style == TranslationStyle.RETELL) {
            listOf(
                "gemini-2.5-flash",
                "gemini-3-flash-preview",
                "gemini-3.5-flash-lite",
                "gemini-2.5-flash-lite",
            )
        } else {
            listOf(
                "gemini-3.5-flash-lite",
                "gemini-2.5-flash-lite",
                "gemini-3-flash-preview",
            )
        }).filter { (it in overloadedModels || it in candidateModels) && it !in unavailableModels }
            .ifEmpty { overloadedModels.filter { it !in unavailableModels } }
            .distinct()
            .take(3)

        if (retryKey != null && overloadedModels.isNotEmpty() && retryPool.isNotEmpty()) {
            onStatus("All models busy — retrying in 4s...")
            delay(4_000L)
            for (modelId in retryPool) {
                currentCoroutineContext().ensureActive()
                try {
                    onStatus("$modelId (retry)")
                    val rawResponse = callGenerateContent(
                        apiKey = retryKey,
                        modelId = modelId,
                        prompt = promptText,
                        temperature = temperature,
                        systemInstruction = systemInstruction,
                    )
                    val parsed = parseTranslationResponse(rawResponse, startIndexOffset, segments.size)
                    if (parsed.translations.isNotEmpty()) {
                        GeminiKeyPool.markSuccess(retryKey)
                        return@withContext parsed
                    }
                } catch (e: Exception) {
                    lastError = e
                    GeminiKeyPool.recordError(retryKey, e.message.orEmpty())
                }
            }
        }

        throw lastError ?: IllegalStateException("Translation failed across available Gemini keys/models.")
    }

    internal fun buildSystemInstruction(
        targetLanguage: TargetLanguage,
        style: TranslationStyle,
    ): String {
        val isMyanmar = targetLanguage == TargetLanguage.MYANMAR
        val langName = if (isMyanmar) "spoken Burmese (Myanmar Unicode script ONLY)" else "spoken Thai (Thai script ONLY)"
        return if (style == TranslationStyle.RETELL) {
            if (isMyanmar) {
                "You are a THIRD-PERSON YouTube Movie Recap narrator retelling a drama scene by scene to a close friend in $langName. " +
                    "EVERY single output line MUST be rewritten in third-person narrator voice (names, သူ, သူမ, သူတို့). " +
                    "NEVER output direct character dialogue, raw screams (အား), commands, questions, or 1st/2nd-person character speech (ငါ/မင်း/နင်/ညီမလေး/ခင်ဗျား). " +
                    "Explain WHY characters act, keep everyday spoken Burmese (never book style သည်/၏/၍), " +
                    "use Myanmar script and Burmese digits ၀-၉ ONLY, and avoid habitual '…လို့ ပြောတယ်'. " +
                    "Output strictly valid JSON matching the requested schema."
            } else {
                "You are a third-person YouTube Movie Recap NARRATOR telling a drama story to a friend in $langName. " +
                    "Every single output line MUST be rewritten in THIRD-PERSON narrator voice (using names, เขา, เธอ, พวกเขา). " +
                    "NEVER translate lines literally as direct character dialogue, commands, exclamations, or 1st/2nd-person speech. " +
                    "Output strictly valid JSON matching the requested schema."
            }
        } else {
            if (isMyanmar) {
                "You are a professional dubbing translator for movie-recap narration producing natural TTS-friendly $langName " +
                    "that fits each line's Duration. Use Myanmar script and Burmese digits ၀-၉ ONLY, no symbols/brackets/quotes/emoji, " +
                    "never end lines with ၊. Output strictly valid JSON matching the requested schema."
            } else {
                "You are a faithful movie subtitle translator producing natural $langName that fits each line's Duration. " +
                    "Output strictly valid JSON matching the requested schema."
            }
        }
    }

    /**
     * Translates subtitle source lines (e.g., Chinese/Japanese/Korean/Thai) into concise,
     * natural English lines for the top bilingual subtitle row ("English above Burmese").
     */
    suspend fun translateLinesToEnglish(
        apiKeys: List<String>,
        lines: List<Pair<Int, String>>,
        selectedModelId: String = "auto",
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        val cleanedLines = lines.filter { it.second.isNotBlank() }
        if (cleanedLines.isEmpty()) return@withContext Result.success(emptyMap())
        val orderedKeys = GeminiKeyPool.orderedCandidates(apiKeys)
        if (orderedKeys.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Gemini API key is missing."))
        }

        val inputArray = JSONArray().apply {
            cleanedLines.forEach { (id, text) ->
                put(JSONObject().apply {
                    put("id", id)
                    put("text", text.trim())
                })
            }
        }
        val prompt = buildString {
            appendLine("Translate each movie/drama subtitle line below into concise, natural English.")
            appendLine("Rules:")
            appendLine("- Preserve every item's exact integer id.")
            appendLine("- Keep each English line short and natural for on-screen subtitles.")
            appendLine("- Never include Chinese, Japanese, Korean, Thai, or Burmese characters in \"en\".")
            appendLine("- Return ONLY a JSON array: [{\"id\": 0, \"en\": \"...\"}, ...]")
            appendLine()
            appendLine(inputArray.toString())
        }
        val sysInstruction =
            "You are a professional subtitle translator. Output strictly valid JSON array matching [{\"id\": int, \"en\": string}]."

        val candidateModels = resolveCandidateModels(
            selectedModelId = selectedModelId,
            availableModels = emptyList(),
            style = TranslationStyle.TRANSLATE,
        )

        var lastError: Throwable? = null
        for (key in orderedKeys) {
            for (modelId in candidateModels.take(3)) {
                currentCoroutineContext().ensureActive()
                try {
                    val raw = callGenerateContent(
                        apiKey = key,
                        modelId = modelId,
                        prompt = prompt,
                        temperature = 0.2,
                        systemInstruction = sysInstruction,
                    )
                    val parsed = parseEnglishLinesResponse(raw)
                    if (parsed.isNotEmpty()) {
                        GeminiKeyPool.markSuccess(key)
                        return@withContext Result.success(parsed)
                    }
                    lastError = IllegalStateException("Empty English translation JSON from $modelId")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    lastError = e
                    val msg = e.message.orEmpty()
                    GeminiKeyPool.recordError(key, msg)
                    if (GeminiKeyPool.shouldFailoverToNextKey(msg)) {
                        break // move immediately to next key
                    }
                }
            }
        }
        Result.failure(lastError ?: IllegalStateException("English subtitle translation failed."))
    }

    private fun parseEnglishLinesResponse(rawInput: String): Map<Int, String> {
        val payload = extractJsonPayload(rawInput)
        val out = linkedMapOf<Int, String>()
        runCatching {
            when {
                payload.startsWith("[") -> {
                    val arr = JSONArray(payload)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optInt("id", Int.MIN_VALUE)
                        val en = obj.optString("en", "").ifBlank { obj.optString("text", "") }.trim()
                        if (id != Int.MIN_VALUE && en.isNotBlank()) out[id] = en
                    }
                }
                payload.startsWith("{") -> {
                    val root = JSONObject(payload)
                    val arr = root.optJSONArray("items")
                        ?: root.optJSONArray("translations")
                        ?: root.optJSONArray("lines")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val id = obj.optInt("id", Int.MIN_VALUE)
                            val en = obj.optString("en", "").ifBlank { obj.optString("text", "") }.trim()
                            if (id != Int.MIN_VALUE && en.isNotBlank()) out[id] = en
                        }
                    } else {
                        val keys = root.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val id = k.toIntOrNull() ?: continue
                            val en = root.optString(k, "").trim()
                            if (en.isNotBlank()) out[id] = en
                        }
                    }
                }
            }
        }
        return out
    }

    internal fun resolveCandidateModels(
        selectedModelId: String,
        availableModels: List<GeminiModelOption>,
        style: TranslationStyle = TranslationStyle.TRANSLATE,
    ): List<String> {
        val availableIds = availableModels
            .map { it.id }
            .filter { it != "auto" && !isRetiredModelId(it) }
        // Retell requires rewriting character dialogue into 3rd-person recap narration;
        // stronger Flash models follow the narrator persona much better than flash-lite.
        val preferredOrder = if (style == TranslationStyle.RETELL) {
            listOf(
                "gemini-2.5-flash",
                "gemini-3-flash-preview",
                "gemini-3.8-flash",
                "gemini-3.5-flash-lite",
                "gemini-2.5-flash-lite",
                "gemini-flash-lite-latest",
            )
        } else {
            listOf(
                "gemini-3.5-flash-lite",
                "gemini-3-flash-preview",
                "gemini-3.8-flash",
                "gemini-2.5-flash-lite",
                "gemini-2.5-flash",
                "gemini-flash-lite-latest",
            )
        }
        val ordered = mutableListOf<String>()
        if (selectedModelId != "auto" && selectedModelId.isNotBlank() && !isRetiredModelId(selectedModelId)) {
            ordered.add(selectedModelId)
        }
        for (pref in preferredOrder) {
            if (!ordered.contains(pref)) ordered.add(pref)
        }
        for (id in availableIds) {
            if (!ordered.contains(id) && !id.contains("pro")) ordered.add(id)
        }
        return ordered.take(6)
    }

    private fun callGenerateContent(
        apiKey: String,
        modelId: String,
        prompt: String,
        temperature: Double = 0.35,
        systemInstruction: String = "",
        allowDisableThinking: Boolean = modelId.startsWith("gemini-2.5-flash"),
    ): String {
        val bodyJson = JSONObject().apply {
            if (systemInstruction.isNotBlank()) {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                )
            }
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
                    put("temperature", temperature)
                    // Disable slow thinking tokens on Gemini 2.5 Flash/Lite so batches finish rapidly
                    if (allowDisableThinking) {
                        put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                    }
                }
            )
        }

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$apiKey")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                if (allowDisableThinking && response.code == 400 &&
                    (raw.contains("thinking", ignoreCase = true))
                ) {
                    return callGenerateContent(
                        apiKey = apiKey,
                        modelId = modelId,
                        prompt = prompt,
                        temperature = temperature,
                        systemInstruction = systemInstruction,
                        allowDisableThinking = false,
                    )
                }
                val errMsg = runCatching {
                    JSONObject(raw).optJSONObject("error")?.optString("message")
                }.getOrNull()
                error("Gemini HTTP ${response.code} ($modelId): ${errMsg.orEmpty().ifBlank { raw }}")
            }
            val root = JSONObject(raw)
            val candidates = root.optJSONArray("candidates") ?: error("No candidates returned by $modelId")
            if (candidates.length() == 0) error("Empty candidates from $modelId")
            val parts = candidates.getJSONObject(0)
                .optJSONObject("content")
                ?.optJSONArray("parts")
                ?: error("Missing content parts from $modelId")
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                sb.append(parts.getJSONObject(i).optString("text"))
            }
            return sb.toString()
        }
    }

    fun parseTranslationResponse(
        rawInput: String,
        expectedStartIndex: Int = 0,
        expectedCount: Int = Int.MAX_VALUE,
    ): TranslationBatchResult {
        val cleaned = extractJsonPayload(rawInput)
        val result = mutableMapOf<Int, String>()
        var notesJson: String? = null
        var sawIdField = false
        var sawLegacyIndexField = false

        if (cleaned.startsWith("{")) {
            val obj = JSONObject(cleaned)
            val notesObj = obj.optJSONObject("notes")
            if (notesObj != null && notesObj.length() > 0) {
                notesJson = notesObj.toString()
            } else {
                val notesStr = obj.optString("notes").trim()
                if (notesStr.isNotBlank() && notesStr != "null") {
                    notesJson = notesStr
                }
            }

            val items = obj.optJSONArray("translations")
                ?: obj.optJSONArray("items")
                ?: obj.optJSONArray("segments")
            if (items != null) {
                val (hasId, hasLegacyIdx) = parseJsonArray(items, result, expectedStartIndex, expectedCount)
                sawIdField = hasId
                sawLegacyIndexField = hasLegacyIdx
                val zeroBased = when {
                    sawIdField -> true
                    result.containsKey(0) -> true
                    sawLegacyIndexField && !result.containsKey(0) -> false
                    else -> obj.has("translations")
                }
                return TranslationBatchResult(result, notesJson, zeroBased)
            }

            // Handle {"0": "...", "1": "..."} or {"1": "...", "2": "..."} map format
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val idx = k.toIntOrNull()
                val value = obj.optString(k).trim()
                if (idx != null && value.isNotBlank()) {
                    result[idx] = value
                }
            }
            val zeroBased = result.containsKey(0) || (result.keys.any { it >= expectedStartIndex && expectedStartIndex > 0 })
            return TranslationBatchResult(result, notesJson, zeroBased)
        }

        if (cleaned.startsWith("[")) {
            val arr = JSONArray(cleaned)
            val (hasId, hasLegacyIdx) = parseJsonArray(arr, result, expectedStartIndex, expectedCount)
            val zeroBased = when {
                sawIdField || hasId -> true
                result.containsKey(0) -> true
                hasLegacyIdx -> false
                else -> true
            }
            return TranslationBatchResult(result, null, zeroBased)
        }

        return TranslationBatchResult(result, notesJson, true)
    }

    fun parseTranslatedJson(
        rawInput: String,
        expectedStartIndex: Int = 0,
        expectedCount: Int = Int.MAX_VALUE,
    ): Map<Int, String> = parseTranslationResponse(rawInput, expectedStartIndex, expectedCount).translations

    private fun extractJsonPayload(rawInput: String): String {
        var cleaned = rawInput.trim()
        if (cleaned.startsWith("```")) {
            val firstNewline = cleaned.indexOf('\n')
            cleaned = if (firstNewline != -1) {
                cleaned.substring(firstNewline + 1)
            } else {
                cleaned.removePrefix("```json").removePrefix("```JSON").removePrefix("```")
            }
            val closingFence = cleaned.lastIndexOf("```")
            if (closingFence != -1) {
                cleaned = cleaned.substring(0, closingFence)
            }
            cleaned = cleaned.trim()
        }
        if (cleaned.startsWith("{") || cleaned.startsWith("[")) {
            return cleaned
        }
        val firstBrace = cleaned.indexOf('{')
        val lastBrace = cleaned.lastIndexOf('}')
        if (firstBrace != -1 && lastBrace > firstBrace) {
            return cleaned.substring(firstBrace, lastBrace + 1).trim()
        }
        val firstBracket = cleaned.indexOf('[')
        val lastBracket = cleaned.lastIndexOf(']')
        if (firstBracket != -1 && lastBracket > firstBracket) {
            return cleaned.substring(firstBracket, lastBracket + 1).trim()
        }
        return cleaned
    }

    private fun parseJsonArray(
        arr: JSONArray,
        out: MutableMap<Int, String>,
        expectedStartIndex: Int,
        expectedCount: Int = Int.MAX_VALUE,
    ): Pair<Boolean, Boolean> {
        var sawIdField = false
        var sawLegacyIndexField = false
        for (i in 0 until arr.length()) {
            val elem = arr.opt(i)
            when (elem) {
                is JSONObject -> {
                    val idx = when {
                        elem.has("id") -> {
                            sawIdField = true
                            elem.optInt("id", expectedStartIndex + i)
                        }
                        elem.has("index") -> {
                            sawLegacyIndexField = true
                            elem.optInt("index", expectedStartIndex + i + 1)
                        }
                        else -> expectedStartIndex + i
                    }
                    val text = elem.optString("text")
                        .ifBlank { elem.optString("translated") }
                        .ifBlank { elem.optString("translation") }
                        .trim()
                    if (text.isNotBlank()) {
                        out[idx] = text
                    }
                }
                is String -> {
                    if (i < expectedCount && elem.isNotBlank()) {
                        out[expectedStartIndex + i] = elem.trim()
                    }
                }
            }
        }
        return Pair(sawIdField, sawLegacyIndexField)
    }

    private fun escapeLineText(raw: String): String = raw
        .replace("\r", " ")
        .replace("\n", " ")
        .replace("\"", "'")
        .replace(Regex("\\s+"), " ")
        .trim()
}
