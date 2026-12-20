package com.example

import com.example.data.local.SegmentEntity
import com.example.data.local.TargetLanguage
import com.example.data.local.TranslationStyle
import com.example.data.remote.GeminiTranslationService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationLongVideoAndManualTest {

    private fun makeSegments(count: Int, durationMs: Long): List<SegmentEntity> {
        val step = (durationMs / count.coerceAtLeast(1)).coerceAtLeast(1000L)
        return (0 until count).map { idx ->
            SegmentEntity(
                id = idx.toLong() + 1L,
                projectId = 1L,
                orderIndex = idx,
                startMs = idx * step,
                endMs = (idx + 1) * step,
                sourceText = "第${idx}句测试台词",
            )
        }
    }

    @Test
    fun recommendedManualPartCount_followsDurationRules() {
        assertEquals(1, GeminiTranslationService.recommendedManualPartCount(25 * 60_000L, 400))
        assertEquals(1, GeminiTranslationService.recommendedManualPartCount(45 * 60_000L, 600))
        assertEquals(2, GeminiTranslationService.recommendedManualPartCount(62 * 60_000L, 900))
        assertEquals(3, GeminiTranslationService.recommendedManualPartCount(120 * 60_000L, 1670))
        assertEquals(3, GeminiTranslationService.recommendedManualPartCount(180 * 60_000L, 2400))
    }

    @Test
    fun splitIntoManualParts_splits1670SegmentsInto3ContiguousParts() {
        val segments = makeSegments(1670, 120 * 60_000L)
        val parts = GeminiTranslationService.splitIntoManualParts(segments, 120 * 60_000L)

        assertEquals(3, parts.size)
        assertEquals(0, parts[0].startOffset)
        assertEquals(557, parts[0].segments.size)
        assertEquals(557, parts[1].startOffset)
        assertEquals(557, parts[1].segments.size)
        assertEquals(1114, parts[2].startOffset)
        assertEquals(556, parts[2].segments.size)
        assertEquals(1669, parts[2].endOffsetInclusive)
    }

    @Test
    fun isValidTargetTranslation_catchesMissingChineseAndEnglish() {
        assertTrue(
            GeminiTranslationService.isValidTargetTranslation(
                "ဒီနေရာကို ဘယ်လိုရှာတွေ့ခဲ့တာလဲ။",
                "你怎么找到这儿的？",
                TargetLanguage.MYANMAR,
            )
        )
        // Missing
        assertFalse(
            GeminiTranslationService.isValidTargetTranslation("", "hello", TargetLanguage.MYANMAR)
        )
        // Leftover Chinese
        assertFalse(
            GeminiTranslationService.isValidTargetTranslation("ဒီမှာ 你好 ပါ။", "你好", TargetLanguage.MYANMAR)
        )
        // Untranslated English sentence
        assertFalse(
            GeminiTranslationService.isValidTargetTranslation(
                "This is an untranslated English sentence ပါ",
                "This is an English sentence",
                TargetLanguage.MYANMAR,
            )
        )
    }

    @Test
    fun buildFixWrongLinesPrompt_includesOnlyBadIds() {
        val service = GeminiTranslationService()
        val segments = listOf(
            SegmentEntity(id = 1L, projectId = 1L, orderIndex = 0, startMs = 0L, endMs = 2000L, sourceText = "第一句", translatedText = "ပထမစာကြောင်း။"),
            SegmentEntity(id = 2L, projectId = 1L, orderIndex = 1, startMs = 2000L, endMs = 4000L, sourceText = "第二句", translatedText = "第二句"),
            SegmentEntity(id = 3L, projectId = 1L, orderIndex = 2, startMs = 4000L, endMs = 6000L, sourceText = "第三句", translatedText = ""),
        )
        val badIds = GeminiTranslationService.findProblemSegmentIndices(segments, 0, TargetLanguage.MYANMAR)
        assertEquals(listOf(1, 2), badIds)

        val prompt = service.buildFixWrongLinesPrompt(segments, badIds, TargetLanguage.MYANMAR, TranslationStyle.TRANSLATE)
        assertTrue(prompt.contains("ID: 1"))
        assertTrue(prompt.contains("ID: 2"))
        assertFalse(prompt.contains("ID: 0"))
    }

    @Test
    fun filterManualTranslationsForPart_ignoresOutsidePartMistypedId() {
        // Simulates Image 3: Part 3 (741..1110, 370 lines) where LLM mistyped id 1107 as 107
        val raw = linkedMapOf<Int, String>()
        for (id in 741..1110) {
            if (id == 1107) {
                raw[107] = "အခန်းပိုင်ရှင်ဖြစ်လို့ ဆုပေးမယ်"
            } else {
                raw[id] = "စာကြောင်း $id"
            }
        }
        val filtered = GeminiTranslationService.filterManualTranslationsForPart(
            rawTranslations = raw,
            isZeroBased = true,
            partStartOffset = 741,
            partSize = 370,
        )
        assertEquals(369, filtered.acceptedInPart.size)
        assertEquals(1, filtered.ignoredOutsidePartCount)
        assertFalse(filtered.acceptedInPart.containsKey(107))
        assertFalse(filtered.acceptedInPart.containsKey(1107))
        assertTrue(filtered.acceptedInPart.containsKey(1106))
        assertTrue(filtered.acceptedInPart.containsKey(1108))
    }

    @Test
    fun autoTranslationBatchSizes_stayFastAndResponsive() {
        assertEquals(240, GeminiTranslationService.DEFAULT_RETELL_PART_SIZE)
        assertEquals(240, GeminiTranslationService.DEFAULT_TRANSLATE_PART_SIZE)
        assertEquals(120, GeminiTranslationService.SUB_BATCH_FALLBACK_SIZE)
    }

    @Test
    fun findContiguousMissingBatches_skipsCleanLinesAndGroupsContiguousRuns() {
        val segs = (0 until 10).map { idx ->
            val translated = if (idx in listOf(0, 1, 2, 5)) "မြန်မာစာကြောင်း $idx" else ""
            SegmentEntity(
                id = (idx + 1).toLong(),
                projectId = 1L,
                orderIndex = idx,
                startMs = idx * 1000L,
                endMs = (idx + 1) * 1000L,
                sourceText = "第${idx}句",
                translatedText = translated,
            )
        }
        val batches = GeminiTranslationService.findContiguousMissingBatches(
            segments = segs,
            targetLanguage = TargetLanguage.MYANMAR,
            maxBatchSize = 3,
        )
        assertEquals(listOf(listOf(3, 4), listOf(6, 7, 8), listOf(9)), batches)
    }
}
