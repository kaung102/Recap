package com.example

import com.example.media.BlurBoxSpec
import com.example.media.Mp4Tools
import com.example.media.SubtitleChunker
import com.example.util.MyanmarErrorFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderQualityFixesTest {

    @Test
    fun subtitleChunker_shortChunks_preservesAllMyanmarTextWithoutLoss() {
        val sentence =
            "ချန်ဖုန်းက သူ့ဘေးကလူကို အန္တရာယ်ကင်းအောင် ဝေးဝေးကို ပြေးခိုင်းလိုက်ပြီး၊ နောက်ဆုံးမှာ သူတစ်ယောက်တည်းပဲ ရန်သူတွေကို ရင်ဆိုင်ဖို့ ဆုံးဖြတ်လိုက်တယ်။"

        val chunks = SubtitleChunker.splitIntoShortChunks(sentence, maxGraphemes = 22)
        assertTrue("Expected multiple short chunks for long sentence", chunks.size >= 2)

        val expectedCompact = sentence.replace(Regex("\\s+"), "")
        val actualCompact = chunks.joinToString("").replace(Regex("\\s+"), "")
        assertEquals("Joining short chunks must preserve 100% of original text", expectedCompact, actualCompact)

        // Ensure no chunk starts with a detached Myanmar combining mark or virama
        val combiningRange = 0x102B..0x103E
        for (chunk in chunks) {
            val firstCp = chunk.codePointAt(0)
            assertTrue("Chunk must not start with detached combining mark: $chunk", firstCp !in combiningRange)
        }
    }

    @Test
    fun subtitleChunker_buildTimedChunks_wholeLineReturnsSingleUntruncatedChunk() {
        val sentence =
            "ဒါက စာကြောင်းအရှည်ကြီး ဖြစ်ပေမယ့် Whole line mode မှာ စာလုံးတစ်လုံးမှ မပျောက်ဘဲ အပြည့်အစုံ ပေါ်ရပါမယ်။"
        val totalUs = 4_500_000L

        val timed = SubtitleChunker.buildTimedChunks(sentence, totalUs, shortChunks = false)
        assertEquals(1, timed.size)
        assertEquals(sentence, timed[0].text)
        assertEquals(0L, timed[0].startUs)
        assertEquals(totalUs, timed[0].endUs)
    }

    @Test
    fun subtitleChunker_buildTimedChunks_shortChunksAreContiguousAndCoverFullDuration() {
        val sentence =
            "ပထမပိုင်းမှာ ဇာတ်လမ်းက အေးအေးဆေးဆေး စတင်ခဲ့ပေမယ့် နောက်ပိုင်းမှာတော့ အရမ်းစိတ်လှုပ်ရှားစရာ ကောင်းလာပါတယ်။"
        val totalUs = 5_000_000L

        val timed = SubtitleChunker.buildTimedChunks(sentence, totalUs, shortChunks = true, maxGraphemes = 20)
        assertTrue(timed.size >= 2)
        assertEquals(0L, timed.first().startUs)
        assertEquals(totalUs, timed.last().endUs)
        for (i in 0 until timed.lastIndex) {
            assertTrue("Each chunk must have positive duration", timed[i].endUs > timed[i].startUs)
            assertEquals("Chunks must be contiguous with no gaps", timed[i].endUs, timed[i + 1].startUs)
        }
    }

    @Test
    fun trimEdgeSilence_removesLongDeadSilenceWhileKeepingCushion() {
        val sampleRate = 10_000
        val channels = 1
        val leadSilence = 3_000 // 300ms
        val activeTone = 2_000 // 200ms
        val tailSilence = 4_000 // 400ms
        val samples = ShortArray(leadSilence + activeTone + tailSilence)
        for (i in leadSilence until leadSilence + activeTone) {
            samples[i] = if (i % 2 == 0) 4000 else -4000
        }

        val trimmed = Mp4Tools.trimEdgeSilence(
            samples = samples,
            sampleRate = sampleRate,
            channels = channels,
            keepLeadMs = 35,
            keepTailMs = 55,
            threshold = 260,
        )

        val expectedLen = 350 + activeTone + 550
        assertEquals(expectedLen, trimmed.size)
        // Verify active audio peak is still intact
        assertTrue(trimmed.any { it == 4000.toShort() })
    }

    @Test
    fun blurBoxSpec_normalizedShaderStrength_hasStrongPerceptualFloor() {
        assertEquals(0f, BlurBoxSpec(enabled = true, blurStrength = 0).normalizedShaderStrength, 0.001f)
        val low = BlurBoxSpec(enabled = true, blurStrength = 3).normalizedShaderStrength
        assertTrue("Even slider value 3 should produce strong blur >= 0.50f, got $low", low >= 0.50f)
        assertEquals(1.0f, BlurBoxSpec(enabled = true, blurStrength = 40).normalizedShaderStrength, 0.001f)
        assertEquals(24, BlurBoxSpec().blurStrength)
    }

    @Test
    fun myanmarErrorFormatter_translatesKnownErrorsAndPreservesBurmese() {
        val balanceErr = MyanmarErrorFormatter.toBurmese("MiniMax voice clone error: insufficient balance (1008)")
        assertTrue(balanceErr.contains("1008") && balanceErr.any { it in '\u1000'..'\u109F' })

        val authErr = MyanmarErrorFormatter.toBurmese("HTTP 401 Unauthorized")
        assertTrue(authErr.contains("API Key") && authErr.any { it in '\u1000'..'\u109F' })

        val rateErr = MyanmarErrorFormatter.toBurmese("Rate limit exceeded (429)")
        assertTrue(rateErr.contains("429") && rateErr.any { it in '\u1000'..'\u109F' })

        val timeoutErr = MyanmarErrorFormatter.toBurmese("SocketTimeoutException: timeout")
        assertTrue(timeoutErr.contains("အချိန်ကျော်"))

        val offlineErr = MyanmarErrorFormatter.toBurmese("Unable to resolve host api.minimax.io")
        assertTrue(offlineErr.contains("အင်တာနက်လိုင်း"))

        val alreadyBurmese = "မူရင်း ဗီဒီယိုဖိုင်ကို မတွေ့တော့ပါ။"
        assertEquals(alreadyBurmese, MyanmarErrorFormatter.toBurmese(alreadyBurmese))
    }
}
