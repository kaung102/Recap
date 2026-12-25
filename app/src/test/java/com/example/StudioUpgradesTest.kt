package com.example

import com.example.data.local.SegmentEntity
import com.example.data.local.TargetLanguage
import com.example.data.local.TranslationStyle
import com.example.data.remote.GeminiKeyPool
import com.example.data.remote.GeminiTranslationService
import com.example.data.remote.StoryPickerPresets
import com.example.media.BlurBoxSpec
import com.example.media.RenderPipelineMath
import com.example.media.RenderStudioConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StudioUpgradesTest {

    @Test
    fun blurBoxReachesExactBottomAndRightEdges() {
        val box = BlurBoxSpec(enabled = true, left = 0.92f, top = 0.95f, width = 0.08f, height = 0.05f)
        assertEquals(1.0f, box.safeLeft + box.safeWidth, 0.0001f)
        assertEquals(1.0f, box.safeTop + box.safeHeight, 0.0001f)

        val oversized = BlurBoxSpec(enabled = true, left = 0.99f, top = 0.99f, width = 0.30f, height = 0.20f)
        assertEquals(1.0f, oversized.safeLeft + oversized.safeWidth, 0.0001f)
        assertEquals(1.0f, oversized.safeTop + oversized.safeHeight, 0.0001f)
    }

    @Test
    fun subtitleNdcRectSupportsFreePositioningAndClamping() {
        val topRect = RenderPipelineMath.computeSubtitleNdcRect(
            outputWidth = 1280,
            outputHeight = 720,
            bitmapWidth = 600,
            bitmapHeight = 80,
            bottomMarginFraction = 0.06f,
            centerX = 0.5f,
            centerY = 0.15f,
        )
        val bottomRect = RenderPipelineMath.computeSubtitleNdcRect(
            outputWidth = 1280,
            outputHeight = 720,
            bitmapWidth = 600,
            bitmapHeight = 80,
            bottomMarginFraction = 0.06f,
            centerX = 0.5f,
            centerY = 0.85f,
        )
        val topCenterY = (topRect[1] + topRect[3]) / 2f
        val bottomCenterY = (bottomRect[1] + bottomRect[3]) / 2f
        assertTrue("Top subtitle should sit above bottom subtitle in NDC", topCenterY > bottomCenterY)
        assertTrue("Top edge stays inside frame", topRect[3] <= 0.981f)
        assertTrue("Bottom edge stays inside frame", bottomRect[1] >= -0.981f)

        val cfg = RenderStudioConfig(subtitleCenterX = 0.25f, subtitleCenterY = 0.30f)
        val restored = RenderStudioConfig.fromJson(cfg.toJson())
        assertEquals(0.25f, restored.subtitleCenterX, 0.001f)
        assertEquals(0.30f, restored.subtitleCenterY, 0.001f)
    }

    @Test
    fun geminiKeyPoolSupportsUpTo100Keys() {
        assertEquals(100, GeminiKeyPool.MAX_KEYS)
        val raw = (1..120).joinToString("\n") { "AIzaSyTestKeyNumber${it.toString().padStart(6, '0')}" }
        val parsed = GeminiKeyPool.parseKeys(raw)
        assertEquals(100, parsed.size)
        assertEquals("AIzaSyTestKeyNumber000001", parsed.first())
        assertEquals("AIzaSyTestKeyNumber000100", parsed.last())
    }

    @Test
    fun autoModeUsesUpdatedRetellAndTranslatePrompts() {
        val service = GeminiTranslationService()
        val segs = listOf(
            SegmentEntity(projectId = 1L, orderIndex = 0, startMs = 0L, endMs = 2000L, sourceText = "快跑啊"),
            SegmentEntity(projectId = 1L, orderIndex = 1, startMs = 2000L, endMs = 4500L, sourceText = "别回头"),
        )

        val retellPrompt = service.buildPartPrompt(
            segments = segs,
            startIndexOffset = 0,
            partNumber = 1,
            totalParts = 2,
            targetLanguage = TargetLanguage.MYANMAR,
            style = TranslationStyle.RETELL,
            includeNotesSchema = true,
        )
        assertTrue(retellPrompt.contains("telling it to a close friend"))
        assertTrue(retellPrompt.contains("EXPLAIN THE WHY"))
        assertTrue(retellPrompt.contains("DIRECT speech, short, without a speech tag"))
        assertTrue(retellPrompt.contains("glossary <= 60 entries"))
        assertFalse(retellPrompt.contains("NO DIRECT CHARACTER DIALOGUE (STRICT)"))

        val retellSys = service.buildSystemInstruction(TargetLanguage.MYANMAR, TranslationStyle.RETELL)
        assertTrue(retellSys.contains("close friend"))
        assertFalse(retellSys.contains("NEVER translate lines literally as direct character dialogue"))

        val translatePrompt = service.buildPartPrompt(
            segments = segs,
            startIndexOffset = 0,
            partNumber = 1,
            totalParts = 1,
            targetLanguage = TargetLanguage.MYANMAR,
            style = TranslationStyle.TRANSLATE,
            includeNotesSchema = false,
        )
        assertTrue(translatePrompt.contains("professional dubbing translator for movie-recap narration"))
        assertTrue(translatePrompt.contains("TTS-FRIENDLY OUTPUT"))
        assertTrue(translatePrompt.contains("NEVER end any line with '၊'"))

        val translateSys = service.buildSystemInstruction(TargetLanguage.MYANMAR, TranslationStyle.TRANSLATE)
        assertTrue(translateSys.contains("TTS-friendly"))
    }

    @Test
    fun storyPickerBuildsValidEncodedSearchUrls() {
        val yt = StoryPickerPresets.buildYoutubeSearchUrl("system donghua 2025")
        val bili = StoryPickerPresets.buildBilibiliSearchUrl("နတ်ဘုရား ကား")
        assertTrue(yt.startsWith("https://www.youtube.com/results?search_query="))
        assertTrue(yt.contains("system+donghua+2025"))
        assertTrue(bili.startsWith("https://www.bilibili.tv/en/search-result?q="))
    }
}
