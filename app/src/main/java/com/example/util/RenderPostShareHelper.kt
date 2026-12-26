package com.example.util

import com.example.data.local.SegmentEntity

/**
 * Builds copy-ready story summaries, YouTube title/description blocks, and
 * ChatGPT thumbnail/title prompts directly from the rendered project's real
 * title and narration segments.
 */
object RenderPostShareHelper {

    fun buildStorySummary(
        projectTitle: String,
        segments: List<SegmentEntity>,
        maxChars: Int = 900,
    ): String = buildStorySummary(
        projectTitle = projectTitle,
        translatedLines = segments.sortedBy { it.orderIndex }.map { it.translatedText },
        sourceLines = segments.sortedBy { it.orderIndex }.map { it.sourceText },
        maxChars = maxChars,
    )

    fun buildStorySummary(
        projectTitle: String,
        translatedLines: List<String>,
        sourceLines: List<String> = emptyList(),
        maxChars: Int = 900,
    ): String {
        val safeLimit = maxChars.coerceAtLeast(120)
        val cleanTranslated = normalizeLines(translatedLines)
        val chosen = if (cleanTranslated.isNotEmpty()) cleanTranslated else normalizeLines(sourceLines)

        if (chosen.isEmpty()) {
            val safeTitle = cleanTitle(projectTitle)
            return if (safeTitle.isNotBlank()) {
                "ဇာတ်လမ်းခေါင်းစဉ်: $safeTitle"
            } else {
                "ဤဗီဒီယို၏ အဓိက ဇာတ်လမ်းအကျဉ်းချုပ်ကို ပြန်ပြောပြထားသော Movie Recap ဗီဒီယိုဖြစ်ပါသည်။"
            }
        }

        // Sample evenly across the whole story when long so the summary covers beginning, conflict, and climax
        val selected = if (chosen.size <= 12) {
            chosen
        } else {
            val targetCount = 12
            (0 until targetCount).map { idx ->
                val srcIdx = ((idx.toFloat() / (targetCount - 1)) * chosen.lastIndex).toInt()
                    .coerceIn(0, chosen.lastIndex)
                chosen[srcIdx]
            }.distinct()
        }

        val sb = StringBuilder()
        for (line in selected) {
            val addition = if (sb.isEmpty()) line else " $line"
            if (sb.length + addition.length > safeLimit) {
                if (sb.isEmpty()) {
                    sb.append(line.take(safeLimit - 1).trimEnd()).append("…")
                } else {
                    sb.append("…")
                }
                break
            }
            sb.append(addition)
        }
        return sb.toString().trim()
    }

    fun buildTitleAndDescription(
        projectTitle: String,
        storySummary: String,
    ): String {
        val safeTitle = cleanTitle(projectTitle).ifBlank { "ဇာတ်လမ်းကောင်း အပြည့်အစုံ" }
        val cleanSummary = storySummary.trim()
        val body = if (cleanSummary.isNotBlank()) {
            cleanSummary
        } else {
            "စိတ်ဝင်စားစရာ အကောင်းဆုံး အခန်းများကို အကျဉ်းချုပ် တင်ဆက်ပေးထားပါသည်။"
        }
        return buildString {
            appendLine("$safeTitle | ဇာတ်လမ်းပြန်ပြောပြခြင်း (Movie Recap)")
            appendLine()
            appendLine("ဇာတ်လမ်းအကျဉ်း:")
            appendLine(body)
            appendLine()
            appendLine("ဗီဒီယိုကို ကြိုက်နှစ်သက်ပါက Like, Share နဲ့ Subscribe လုပ်ပေးသွားကြပါဦးနော်။")
            appendLine()
            append("#MovieRecap #MyanmarRecap #ဇာတ်လမ်းပြန်ပြောပြခြင်း #ဇာတ်လမ်းအကျဉ်း")
        }.trim()
    }

    fun buildChatGptThumbnailPrompt(
        projectTitle: String,
        storySummary: String,
    ): String {
        val safeTitle = cleanTitle(projectTitle).ifBlank { "Movie Recap Video" }
        val safeSummary = storySummary.trim().ifBlank { "Dramatic movie recap story." }
        return buildString {
            appendLine("အောက်ပါ ဇာတ်လမ်းအကြောင်းအရာကို အခြေခံပြီး YouTube Movie Recap အတွက် အရမ်းဆွဲဆောင်မှုရှိတဲ့ အချက် ၃ ချက် ရေးပေးပါ:")
            appendLine()
            appendLine("1) Thumbnail ပုံလုပ်ရန် AI Image Prompt (16:9, cinematic, dramatic facial expression, high contrast, YouTube CTR မြင့်စေမယ့် ပုံစံ) + ပုံပေါ်မှာ တင်သင့်တဲ့ မြန်မာစာတန်းတို ၃ မျိုး (စာလုံး ၃-၅ လုံး)")
            appendLine("2) ကြည့်ချင်စိတ်ဆွဲဆောင်မယ့် မြန်မာ YouTube ခေါင်းစဉ် ၅ ခု")
            appendLine("3) YouTube Description အပြည့်အစုံ (ဇာတ်လမ်းအကျဉ်း + CTA + Hashtags)")
            appendLine()
            appendLine("ဇာတ်လမ်းနာမည်: $safeTitle")
            appendLine("ဇာတ်လမ်းအကျဉ်း:")
            append(safeSummary)
        }.trim()
    }

    private fun normalizeLines(lines: List<String>): List<String> {
        val seen = HashSet<String>()
        val result = ArrayList<String>(lines.size)
        for (raw in lines) {
            val clean = raw
                .replace(Regex("\\s+"), " ")
                .trim()
            if (clean.isEmpty()) continue
            val key = clean.lowercase()
            if (seen.add(key)) {
                result.add(clean)
            }
        }
        return result
    }

    private fun cleanTitle(raw: String): String {
        return raw
            .substringBeforeLast('.')
            .replace(Regex("[_]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
