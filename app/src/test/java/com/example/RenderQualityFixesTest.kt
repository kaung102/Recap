package com.example

import com.example.media.BlurBoxSpec
import com.example.media.Mp4Tools
import com.example.media.SubtitleChunker
import com.example.ui.i18n.trText
import com.example.ui.screens.computeEpisodeRanges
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
        val busyErr = MyanmarErrorFormatter.toBurmese("Gemini HTTP 503 (gemini-flash-latest): This model is currently experiencing high demand.")
        assertTrue(busyErr.contains("503") && busyErr.any { it in '\u1000'..'\u109F' })

        val authErr = MyanmarErrorFormatter.toBurmese("HTTP 401 Unauthorized")
        assertTrue(authErr.contains("API Key") && authErr.any { it in '\u1000'..'\u109F' })

        val rateErr = MyanmarErrorFormatter.toBurmese("Rate limit exceeded (429)")
        assertTrue(rateErr.contains("429") && rateErr.any { it in '\u1000'..'\u109F' })

        val timeoutErr = MyanmarErrorFormatter.toBurmese("SocketTimeoutException: timeout")
        assertTrue(timeoutErr.contains("အချိန်ကျော်"))

        val offlineErr = MyanmarErrorFormatter.toBurmese("Unable to resolve host generativelanguage.googleapis.com")
        assertTrue(offlineErr.contains("အင်တာနက်လိုင်း"))

        val alreadyBurmese = "မူရင်း ဗီဒီယိုဖိုင်ကို မတွေ့တော့ပါ။"
        assertEquals(alreadyBurmese, MyanmarErrorFormatter.toBurmese(alreadyBurmese))
    }

    @Test
    fun appLanguageAndErrorFormatter_respectEnglishAndBurmeseModes() {
        val raw = "HTTP 401 Unauthorized"
        assertEquals(raw, MyanmarErrorFormatter.toBurmese(raw, isBurmese = false))
        assertTrue(MyanmarErrorFormatter.toBurmese(raw, isBurmese = true).any { it in '\u1000'..'\u109F' })

        assertEquals("က", trText(true, "က", "A"))
        assertEquals("A", trText(false, "က", "A"))
    }

    @Test
    fun computeEpisodeRanges_matchesReferenceThreePartsForLongVideo() {
        // 3h58m55s = 14,335 seconds
        val totalMs = ((3L * 3600L) + (58L * 60L) + 55L) * 1000L
        val ranges = computeEpisodeRanges(totalMs, chunkMinutes = 100)
        assertEquals(3, ranges.size)
        assertEquals(0L, ranges[0].first)
        assertEquals(6_000_000L, ranges[0].second)
        assertEquals(6_000_000L, ranges[1].first)
        assertEquals(12_000_000L, ranges[1].second)
        assertEquals(12_000_000L, ranges[2].first)
        assertEquals(totalMs, ranges[2].second)
    }

    @Test
    fun subtitleChunker_defaultMaxGraphemes_splitsTypicalBurmeseSentence() {
        val sample = "သူက အသက်ကိုကြည့်ပြီး မောင်းထုတ်လိုက်တယ်"
        val chunks = SubtitleChunker.splitIntoShortChunks(sample)
        assertTrue("Expected default short chunks to split typical line into >=2 pieces, got: $chunks", chunks.size >= 2)
        assertEquals(
            sample.replace(Regex("\\s+"), ""),
            chunks.joinToString("").replace(Regex("\\s+"), ""),
        )
    }

    @Test
    fun dualSubtitleHelper_blocksChineseSourceAndUsesEnglishOverride() {
        val chinese = "我的人！"
        val burmese = "ငါ့လူတွေပဲ။"
        assertEquals(
            false,
            com.example.media.DualSubtitleHelper.isLikelyEnglish(chinese),
        )
        assertEquals(
            true,
            com.example.media.DualSubtitleHelper.isLikelyEnglish("My people!"),
        )
        // Without English override, raw Chinese must NOT appear under English toggle
        assertEquals(
            burmese,
            com.example.media.DualSubtitleHelper.format(chinese, burmese, englishAboveBurmese = true),
        )
        // With translated English override, English appears above Burmese
        assertEquals(
            "My people!${com.example.media.DualSubtitleHelper.SEP}$burmese",
            com.example.media.DualSubtitleHelper.format(
                sourceText = chinese,
                translatedText = burmese,
                englishAboveBurmese = true,
                englishOverride = "My people!",
            ),
        )
    }

    @Test
    fun subtitleChunker_splitEnglishToMatchCount_splitsLongParagraphCleanly() {
        val longEnglish = "I'd be dead. It's a long-range magic, at least level 60. I can't tank this damage"
        val parts = SubtitleChunker.splitEnglishToMatchCount(longEnglish, 3)
        assertEquals(3, parts.size)
        assertEquals(
            longEnglish.replace(Regex("\\s+"), " ").trim(),
            parts.joinToString(" ").replace(Regex("\\s+"), " ").trim(),
        )
        assertTrue("Each part should be shorter than the full paragraph", parts.all { it.length < longEnglish.length })
    }

    @Test
    fun subtitleChunker_keepsBurmeseNumberWithUnit() {
        val sentence = "ပင့်ကူဘုရင်ကြီးကို သတ်နိုင်လို့ အတွေ့အကြုံ ၃ သိန်းနဲ့ ဂုဏ်သတင်း ၅၀၀၀ ရလိုက်ပါတယ်"
        val chunks = SubtitleChunker.splitIntoShortChunks(sentence, maxGraphemes = 16)
        assertTrue("Chunks must keep '၃ သိန်း' intact, got: $chunks", chunks.any { it.contains("၃ သိန်း") })
    }
}
