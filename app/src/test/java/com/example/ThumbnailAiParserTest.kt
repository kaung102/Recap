package com.example

import com.example.data.remote.GeminiThumbnailService
import com.example.data.remote.ThumbnailGenre
import com.example.data.remote.ThumbnailTextPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThumbnailAiParserTest {

    @Test
    fun `parseTitlesResponse parses JSON object titles array cleanly`() {
        val raw = """
            ```json
            {"titles": ["အင်အားကြီးဂိုဏ်းကြီးတွေကို တုန်လှုပ်စေမယ့် စွမ်းအား", "နဂါးဘုရင် ပြန်လည်နိုးထလာပြီ"]}
            ```
        """.trimIndent()
        val parsed = GeminiThumbnailService.parseTitlesResponse(raw)
        assertEquals(2, parsed.size)
        assertTrue(parsed[0].contains("ဂိုဏ်းကြီး"))
    }

    @Test
    fun `parseTitlesResponse falls back to numbered plain lines`() {
        val raw = """
            1. ခေါင်းစဉ် တစ်ခု
            2. နောက်ထပ် ခေါင်းစဉ် တစ်ခု
            3. တတိယ ခေါင်းစဉ်
        """.trimIndent()
        val parsed = GeminiThumbnailService.parseTitlesResponse(raw)
        assertEquals(3, parsed.size)
        assertEquals("ခေါင်းစဉ် တစ်ခု", parsed[0])
    }

    @Test
    fun `parseMetadataResponse extracts title and description`() {
        val raw = """
            {"title": "မြန်မာ ဇာတ်လမ်းအကျဉ်း", "description": "ကြည့်ရှုအားပေးပါ\n#Donghua #Recap"}
        """.trimIndent()
        val result = GeminiThumbnailService.parseMetadataResponse(raw, fallbackTitle = "Fallback")
        assertEquals("မြန်မာ ဇာတ်လမ်းအကျဉ်း", result.title)
        assertTrue(result.description.contains("#Donghua"))
    }

    @Test
    fun `ThumbnailGenre and ThumbnailTextPosition include all screenshot options`() {
        assertEquals(6, ThumbnailGenre.entries.size)
        assertEquals(ThumbnailGenre.MURIM, ThumbnailGenre.byId("murim"))
        assertEquals(5, ThumbnailTextPosition.entries.size)
        assertEquals(ThumbnailTextPosition.BOTTOM_CENTER, ThumbnailTextPosition.byId("bottom_center"))
    }

    @Test
    fun `parseDiscoveredModels prioritizes 2026 text and image models over deprecated 2_5 lite`() {
        val raw = """
            {
              "models": [
                {"name": "models/gemini-2.5-flash-lite", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.5-flash-lite", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.8-flash", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-2.5-flash-image", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3-pro-image", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-3.1-flash-image", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-nano-banana-3", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-embedding-001", "supportedGenerationMethods": ["embedContent"]},
                {"name": "models/gemini-2.5-flash-preview-tts", "supportedGenerationMethods": ["generateContent"]}
              ]
            }
        """.trimIndent()

        val discovered = GeminiThumbnailService.parseDiscoveredModels(raw)

        assertEquals("gemini-3.5-flash-lite", discovered.textModels.first())
        assertTrue(discovered.textModels.indexOf("gemini-3.5-flash-lite") < discovered.textModels.indexOf("gemini-2.5-flash-lite"))
        assertTrue(discovered.textModels.none { it.contains("tts") || it.contains("embedding") })

        assertEquals(
            listOf(
                "gemini-nano-banana-3",
                "gemini-3.1-flash-image",
                "gemini-3-pro-image",
                "gemini-2.5-flash-image",
            ),
            discovered.imageModels,
        )
    }

    @Test
    fun `buildPosterGenerationPrompt enforces fresh story-matched artwork without text or watermarks`() {
        val prompt = GeminiThumbnailService.buildPosterGenerationPrompt(
            genre = ThumbnailGenre.MURIM,
            selectedTitle = "နဂါးဘုရင် ပြန်လည်နိုးထလာပြီ",
            storySceneBrief = "A lone cultivator standing before a glowing ancient pagoda surrounded by golden qi dragons.",
        )

        assertTrue(prompt.contains("DO NOT copy", ignoreCase = true))
        assertTrue(prompt.contains("glowing ancient pagoda"))
        assertTrue(prompt.contains("RIGHT-CENTER", ignoreCase = true))
        assertTrue(prompt.contains("UPPER-LEFT", ignoreCase = true))
        assertTrue(prompt.contains("NO text", ignoreCase = true))
        assertTrue(prompt.contains("NO watermarks", ignoreCase = true))
        assertTrue(prompt.contains("NO subtitles", ignoreCase = true))
        assertTrue(prompt.contains("16:9"))
    }

    @Test
    fun `ThumbnailPosterRenderer splits explicit newline and highlights Latin hook keywords`() {
        val explicit = com.example.media.ThumbnailPosterRenderer.splitIntoHeadlineLines(
            "တောင်ကြီးတစ်ခုလုံးကို\nသူပိုင်သွားပြီ!"
        )
        assertEquals(listOf("တောင်ကြီးတစ်ခုလုံးကို", "သူပိုင်သွားပြီ!"), explicit)

        val autoSplit = com.example.media.ThumbnailPosterRenderer.splitIntoHeadlineLines(
            "နှုတ်ဆိုးတွေကို NPC အဖြစ်ခန့်ပြီး ကမ္ဘာကျော်စခန်း တည်ဆောက်ခဲ့တာ"
        )
        assertEquals(2, autoSplit.size)

        val line = "နှုတ်ဆိုးတွေကို NPC အဖြစ်ခန့်ပြီး S+ 100%"
        val ranges = com.example.media.ThumbnailPosterRenderer.findYellowHighlightRanges(line)
        val tokens = ranges.map { line.substring(it) }
        assertTrue(tokens.contains("NPC"))
        assertTrue(tokens.contains("100%"))
    }

    @Test
    fun `buildFluxPosterPrompt and buildPollinationsImageUrl produce valid 1280x720 no-logo URL`() {
        val fluxPrompt = GeminiThumbnailService.buildFluxPosterPrompt(
            genre = ThumbnailGenre.MURIM,
            storySceneBrief = "Young cultivator meditating with golden qi dragon aura in front of an ancient floating palace.",
        )
        assertTrue(fluxPrompt.length <= 640)
        assertTrue(fluxPrompt.contains("golden qi dragon"))
        assertTrue(fluxPrompt.contains("no text", ignoreCase = true))
        assertTrue(fluxPrompt.contains("right-center", ignoreCase = true))

        val url = GeminiThumbnailService.buildPollinationsImageUrl(
            prompt = fluxPrompt,
            seed = 12345,
            model = "flux",
        )
        assertTrue(url.startsWith("https://image.pollinations.ai/prompt/"))
        assertTrue(url.contains("width=1280&height=720"))
        assertTrue(url.contains("nologo=true"))
        assertTrue(url.contains("seed=12345"))
        assertTrue(url.contains("model=flux"))
        assertTrue(!url.substringAfter("/prompt/").substringBefore("?").contains("+"))
    }
}

