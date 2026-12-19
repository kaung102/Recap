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
}
