package com.example

import com.example.data.local.SegmentEntity
import com.example.data.local.TargetLanguage
import com.example.data.local.TranslationStyle
import com.example.data.remote.GeminiKeyPool
import com.example.data.remote.GeminiTranslationService
import com.example.data.remote.StoryPickerPresets
import com.example.data.remote.StoryPickerService
import com.example.media.BlurBoxSpec
import com.example.media.FfmpegNativeTools
import com.example.media.RenderPipelineMath
import com.example.media.RenderStudioConfig
import com.example.service.RecapBackgroundService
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
        assertTrue(retellPrompt.contains("THIRD-PERSON YouTube Movie Recap NARRATOR"))
        assertTrue(retellPrompt.contains("EXPLAIN THE WHY"))
        assertTrue(retellPrompt.contains("NO DIRECT CHARACTER DIALOGUE (STRICT RULE)"))
        assertTrue(retellPrompt.contains("glossary <= 60 entries"))
        assertFalse(retellPrompt.contains("Put only important, dramatic or funny sentences in as DIRECT speech"))

        val retellSys = service.buildSystemInstruction(TargetLanguage.MYANMAR, TranslationStyle.RETELL)
        assertTrue(retellSys.contains("THIRD-PERSON"))
        assertTrue(retellSys.contains("NEVER output direct character dialogue"))
        assertFalse(retellSys.contains("use short direct speech only"))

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

    @Test
    fun ffmpegExtractAudioArgsUseFastCompactFlags() {
        val m4aArgs = FfmpegNativeTools.buildExtractAudioArgs("/tmp/in.mp4", "/tmp/out.m4a", useAacM4a = true).toList()
        val m4aInputIdx = m4aArgs.indexOf("-i")
        assertTrue(m4aInputIdx >= 0)
        assertTrue("Output flag -vn must follow -i", m4aArgs.indexOf("-vn") > m4aInputIdx)
        assertTrue("Output flag -sn must follow -i", m4aArgs.indexOf("-sn") > m4aInputIdx)
        assertTrue("Output flag -dn must follow -i", m4aArgs.indexOf("-dn") > m4aInputIdx)
        assertTrue(m4aArgs.contains("-threads") && m4aArgs[m4aArgs.indexOf("-threads") + 1] == "0")
        assertEquals("1", m4aArgs[m4aArgs.indexOf("-ac") + 1])
        assertEquals("16000", m4aArgs[m4aArgs.indexOf("-ar") + 1])
        assertEquals("aac", m4aArgs[m4aArgs.indexOf("-c:a") + 1])
        assertEquals("mp4", m4aArgs[m4aArgs.indexOf("-f") + 1])

        val wavArgs = FfmpegNativeTools.buildExtractAudioArgs("/tmp/in.mp4", "/tmp/out.wav", useAacM4a = false).toList()
        val wavInputIdx = wavArgs.indexOf("-i")
        assertTrue(wavInputIdx >= 0)
        assertTrue("Output flag -vn must follow -i", wavArgs.indexOf("-vn") > wavInputIdx)
        assertEquals("1", wavArgs[wavArgs.indexOf("-ac") + 1])
        assertEquals("16000", wavArgs[wavArgs.indexOf("-ar") + 1])
        assertEquals("pcm_s16le", wavArgs[wavArgs.indexOf("-c:a") + 1])
        assertEquals("wav", wavArgs[wavArgs.indexOf("-f") + 1])
    }

    @Test
    fun textOverlayBackdropPersistsInConfigJson() {
        val item = com.example.media.TextOverlayItem(
            id = "txt_1",
            text = "အလင်း ကာမြေ",
            colorArgb = 0xFFFF2D2DL,
            opacity = 0.9f,
            showBackdrop = true,
            backdropOpacity = 0.85f,
        )
        val cfg = RenderStudioConfig(textOverlays = listOf(item))
        val restored = RenderStudioConfig.fromJson(cfg.toJson())
        assertEquals(1, restored.textOverlays.size)
        val r = restored.textOverlays.first()
        assertEquals(0xFFFF2D2DL, r.colorArgb)
        assertTrue(r.showBackdrop)
        assertEquals(0.85f, r.backdropOpacity, 0.001f)
    }

    @Test
    fun storyPickerExtractsUrlAndTitleFromBilibiliShareText() {
        val share = "[Everyone survives in wooden cabins, winter is coming, he upgrades his shelter step by step through planting, trading, and alliances, the rating system begins, and he must survive the extreme cold and beast tides.-bilibili] https://b23.tv/Dp9mxJb"
        val (url, title) = StoryPickerService.parseShareInput(share)
        assertEquals("https://b23.tv/Dp9mxJb", url)
        assertTrue(title.startsWith("Everyone survives in wooden cabins"))
        assertFalse(title.endsWith("-bilibili"))

        val (plainUrl, plainTitle) = StoryPickerService.parseShareInput("https://b23.tv/Dp9mxJb")
        assertEquals("https://b23.tv/Dp9mxJb", plainUrl)
        assertEquals("", plainTitle)
    }

    @Test
    fun backgroundServiceUsesDownloadingVideoTitle() {
        assertEquals("Downloading Video", RecapBackgroundService.resolveNotificationTitle("video_dl_test_123"))
        assertEquals(42, RecapBackgroundService.extractPercent("My Video • 42% • 1.2 MB/s"))
    }
}
