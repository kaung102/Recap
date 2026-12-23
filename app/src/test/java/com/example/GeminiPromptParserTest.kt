package com.example

import com.example.data.local.SegmentEntity
import com.example.data.local.TargetLanguage
import com.example.data.local.TranslationStyle
import com.example.data.remote.GeminiTranslationService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiPromptParserTest {

    private val service = GeminiTranslationService()

    private fun seg(index: Int, startMs: Long, endMs: Long, text: String) = SegmentEntity(
        id = (index + 1).toLong(),
        projectId = 1L,
        orderIndex = index,
        startMs = startMs,
        endMs = endMs,
        sourceText = text,
    )

    @Test
    fun `part 1 retell prompt includes Myanmar script rules duration and 0-based IDs`() {
        val segments = listOf(
            seg(0, 0L, 6600L, "你好少爷"),
            seg(1, 6600L, 7100L, "快走"),
        )
        val prompt = service.buildPartPrompt(
            segments = segments,
            startIndexOffset = 0,
            partNumber = 1,
            totalParts = 2,
            targetLanguage = TargetLanguage.MYANMAR,
            style = TranslationStyle.RETELL,
        )

        assertTrue(prompt.contains("Translation.  Retell"))
        assertTrue(prompt.contains("PART 1 of 2"))
        assertTrue(prompt.contains("IDs 0 to 1, exactly 2 lines"))
        assertTrue(prompt.contains("SCRIPT RULE (HARD rule)"))
        assertTrue(prompt.contains("စီအီးအို"))
        assertTrue(prompt.contains("၀-၉"))
        assertTrue(prompt.contains("3.0 syllables per second"))
        assertTrue(prompt.contains("ID: 0 | Duration: 6.6s | Time: 00:00 | Text: \"你好少爷\""))
        assertTrue(prompt.contains("ID: 1 | Duration: 0.5s | Time: 00:06 | Text: \"快走\""))
        assertTrue(prompt.contains("""{"translations":[{"id":0,"text":"..."},{"id":1,"text":"..."}]}"""))
        assertFalse(prompt.contains("CONTINUE THE STORY"))
    }

    @Test
    fun `part 2 prompt includes continuity notes and previous lines`() {
        val segments = listOf(
            seg(240, 10000L, 12500L, "他跑了"),
        )
        val notes = """{"summary":"မင်းသားလေး ထွက်ပြေးဖို့ ကြိုးစားနေတယ်"}"""
        val previous = listOf(
            Triple(239, "快走", "အမြန်သွားတော့"),
        )
        val prompt = service.buildPartPrompt(
            segments = segments,
            startIndexOffset = 240,
            partNumber = 2,
            totalParts = 2,
            targetLanguage = TargetLanguage.MYANMAR,
            style = TranslationStyle.RETELL,
            previousTranslatedLines = previous,
            storyNotesJson = notes,
        )

        assertTrue(prompt.contains("PART 2 of 2"))
        assertTrue(prompt.contains("CONTINUE THE STORY"))
        assertTrue(prompt.contains("STORY NOTES FROM PREVIOUS PART"))
        assertTrue(prompt.contains(notes))
        assertTrue(prompt.contains("PREVIOUS LINES"))
        assertTrue(prompt.contains("ID: 239"))
        assertTrue(prompt.contains("ID: 240 | Duration: 2.5s"))
    }

    @Test
    fun `parse new retell json with notes and markdown fences`() {
        val raw = """
            ```json
            {
              "notes": {
                "summary": "ဇာတ်လမ်းအစ",
                "characters": [{"name": "သခင်လေး", "role": "အဓိကဇာတ်ကောင်", "speech": "ပုံမှန်"}],
                "glossary": [{"source": "少爷", "burmese": "သခင်လေး"}]
              },
              "translations": [
                {"id": 0, "text": "သခင်လေးက အခန်းထဲကို ဝင်လာပြီး"},
                {"id": 1, "text": "အမြန်ထွက်သွားဖို့ ပြောတယ်"}
              ]
            }
            ```
        """.trimIndent()

        val result = service.parseTranslationResponse(raw, 0, 2)
        assertTrue(result.isZeroBased)
        assertNotNull(result.notesJson)
        assertTrue(result.notesJson!!.contains("ဇာတ်လမ်းအစ"))
        assertEquals(2, result.translations.size)
        assertEquals("သခင်လေးက အခန်းထဲကို ဝင်လာပြီး", result.translations[0])
        assertEquals("အမြန်ထွက်သွားဖို့ ပြောတယ်", result.translations[1])
    }

    @Test
    fun `parse part 2 partial 0-based json preserves high IDs`() {
        val raw = """{"translations":[{"id":240,"text":"သူထွက်ပြေးသွားတယ်"},{"id":241,"text":"အဲဒီနောက်"}]}"""
        val result = service.parseTranslationResponse(raw, 240, 2)
        assertTrue(result.isZeroBased)
        assertEquals("သူထွက်ပြေးသွားတယ်", result.translations[240])
        assertEquals("အဲဒီနောက်", result.translations[241])
    }

    @Test
    fun `parse legacy 1-based items json marks isZeroBased false`() {
        val raw = """{"items":[{"index":1,"translated":"ပထမစာကြောင်း"},{"index":2,"translated":"ဒုတိယစာကြောင်း"}]}"""
        val result = service.parseTranslationResponse(raw, 0, 2)
        assertFalse(result.isZeroBased)
        assertEquals("ပထမစာကြောင်း", result.translations[1])
        assertEquals("ဒုတိယစာကြောင်း", result.translations[2])
    }

    @Test
    fun `retell enforces third-person narration forbids direct dialogue and prefers non-lite flash`() {
        val segments = listOf(seg(0, 0L, 2000L, "跑远点儿!"))
        val prompt = service.buildPartPrompt(
            segments = segments,
            startIndexOffset = 0,
            partNumber = 1,
            totalParts = 1,
            targetLanguage = TargetLanguage.MYANMAR,
            style = TranslationStyle.RETELL,
        )
        assertTrue(prompt.contains("NO DIRECT CHARACTER DIALOGUE"))
        assertTrue(prompt.contains("BAD (direct dialogue - WRONG)"))
        assertTrue(prompt.contains("GOOD (narrator retell - CORRECT)"))
        assertTrue(prompt.contains("အဝေးကိုပြေးကြဖို့ သူက အော်သတိပေးလိုက်တယ်"))
        assertFalse(prompt.contains("as DIRECT speech"))

        val sys = service.buildSystemInstruction(TargetLanguage.MYANMAR, TranslationStyle.RETELL)
        assertTrue(sys.contains("THIRD-PERSON"))
        assertTrue(sys.contains("NEVER translate lines literally"))

        val retellModels = service.resolveCandidateModels("auto", emptyList(), TranslationStyle.RETELL)
        assertTrue(retellModels.indexOf("gemini-2.5-flash") < retellModels.indexOf("gemini-3.5-flash-lite"))

        val translateModels = service.resolveCandidateModels("auto", emptyList(), TranslationStyle.TRANSLATE)
        assertTrue(translateModels.indexOf("gemini-3.5-flash-lite") < translateModels.indexOf("gemini-2.5-flash"))
    }
}
