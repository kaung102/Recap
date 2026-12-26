package com.example

import com.example.data.local.ProjectEntity
import com.example.data.local.ProjectMode
import com.example.data.local.SegmentEntity
import com.example.data.local.TargetLanguage
import com.example.data.remote.ShortRecapScriptService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ShortRecapScriptServiceTest {

    private fun makeSourceSegments(count: Int): List<SegmentEntity> =
        (0 until count).map { idx ->
            SegmentEntity(
                id = idx + 1L,
                projectId = 1L,
                orderIndex = idx,
                startMs = idx * 4_000L,
                endMs = idx * 4_000L + 3_500L,
                sourceText = "Dialogue line $idx",
            )
        }

    @Test
    fun targetBeatCount_scalesWithTargetMinutes() {
        val c10 = ShortRecapScriptService.targetBeatCount(10)
        val c15 = ShortRecapScriptService.targetBeatCount(15)
        val c20 = ShortRecapScriptService.targetBeatCount(20)
        assertTrue(c10 < c15 && c15 < c20)
        assertTrue(c15 in 80..110)
    }

    @Test
    fun sampleTranscriptForPrompt_coversOpeningThroughEndingEvenly() {
        val source = makeSourceSegments(2000)
        val sampled = ShortRecapScriptService.sampleTranscriptForPrompt(source, maxLines = 100)
        assertEquals(0, sampled.first().first)
        assertEquals(1999, sampled.last().first)
        assertTrue(sampled.size <= 100)
        assertTrue(sampled.zipWithNext().all { (a, b) -> a.first < b.first })
    }

    @Test
    fun parseShortRecapJson_filtersCjkAndLocksChronologicalTimestamps() {
        val source = makeSourceSegments(100)
        val raw = """
            ```json
            [
              {"s": 20, "e": 24, "t": "မင်းသားက အိမ်ပြန်ရောက်လာပြီး အမှန်တရားကို သိသွားပါတယ်။"},
              {"s": 5, "e": 8, "t": "ဇာတ်လမ်းအစမှာ မိုးသည်းထန်စွာ ရွာနေခဲ့ပါတယ်။"},
              {"s": 10, "e": 12, "t": "中文 leaked line 不行"},
              {"s": 90, "e": 99, "t": "နောက်ဆုံးမှာတော့ ရန်သူကို အနိုင်ယူပြီး အဆုံးသတ်သွားပါတယ်။"}
            ]
            ```
        """.trimIndent()
        val beats = ShortRecapScriptService.parseShortRecapJson(raw, source, TargetLanguage.MYANMAR)
        assertEquals(3, beats.size)
        // Sorted chronologically: line 5 before line 20 before line 90
        assertEquals(20_000L, beats[0].startMs)
        assertEquals(80_000L, beats[1].startMs)
        assertEquals(360_000L, beats[2].startMs)
        assertTrue(beats.all { it.narrationText.none { ch -> ch.code in 0x4E00..0x9FFF } })
    }

    @Test
    fun projectEntity_isShortRecapModeFlagMatches() {
        val full = ProjectEntity(name = "Full", videoPath = "/tmp/a.mp4", projectMode = ProjectMode.DUBBING.name)
        val short = ProjectEntity(name = "Short", videoPath = "/tmp/b.mp4", projectMode = ProjectMode.SHORT_RECAP.name)
        assertFalse(full.isShortRecapMode())
        assertTrue(short.isShortRecapMode())
        assertFalse(short.isSubtitleMode())
    }
}
