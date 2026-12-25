package com.example

import com.example.tts.EdgeTtsClient
import com.example.tts.NaraBurmeseG2p
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BurmeseG2pTest {

    private fun createG2p(): NaraBurmeseG2p {
        val assetRoot = File("src/main/assets")
        return NaraBurmeseG2p { relPath ->
            File(assetRoot, relPath).inputStream()
        }
    }

    @Test
    fun bossAndPreDotLoanwordsAreNeverSkipped() {
        val g2p = createG2p()

        val words = listOf(
            "ဘော့စ်",
            "ပို့စ်",
            "ဆော့ဖ်",
            "ဝက်ဘ်",
            "မေးလ်",
            "ဝဲလ်",
            "ဖေ့စ်",
            "ကေ့စ်",
            "ဟော့တ်",
            "ရှော့ပ်",
            "တော့ပ်",
            "ပေါ့ပ်",
            "လော့ခ်",
            "ဘလော့ခ်",
            "မာ့ခ်",
            "ကာ့ဒ်",
            "ပါ့တ်",
            "ဖာ့စ်",
        )

        for (w in words) {
            val phon = g2p.textToPhonemes(w)
            assertTrue("Expected non-empty phonemes for '$w', got '$phon'", phon.isNotBlank())
        }

        // Verify ဘော့စ် itself produces the exact creaky bɔ↓ syllable
        assertEquals("bɔ↓", g2p.textToPhonemes("ဘော့စ်"))
        // Verify ပို့စ် from lexicon_exceptions.tsv is no longer dropped (oʊ -> O)
        assertEquals("pO↓", g2p.textToPhonemes("ပို့စ်"))
        // Verify ဘော့စ် in a phrase keeps every syllable
        assertEquals("bɔ↓ ka↓", g2p.textToPhonemes("ဘော့စ်က"))
    }

    @Test
    fun doubleCodaAndAffricateLoanwordsSkipSilentTrailingCoda() {
        val g2p = createG2p()

        val expected = mapOf(
            "ဆိုက်ဒ်" to "sʰIʔ",
            "နိုက်စ်" to "nIʔ",
            "လိုက်ဖ်" to "lIʔ",
            "လင့်ခ်" to "liɴ↓",
            "အက်စ်" to "ʔɛʔ",
            "အက်ပ်" to "ʔɛʔ",
            "ဂိမ်းစ်" to "ɡAɴ↗",
            "ပေ့ချ်" to "pe↓",
            "မတ်ချ်" to "maʔ",
            "ဝေါ့ချ်" to "wɔ↓",
            "ကက်ရှ်" to "kɛʔ",
        )

        for ((word, phonExpected) in expected) {
            val actual = g2p.textToPhonemes(word)
            assertEquals("Unexpected phonemes for '$word'", phonExpected, actual)
        }

        // Phrase with silent coda must not insert an extra "cha" syllable
        val msg = g2p.textToPhonemes("မက်ဆေ့ချ်")
        assertFalse("မက်ဆေ့ချ် must not emit extra ʧʰ syllable: $msg", msg.contains("ʧʰ"))
        assertTrue(msg.isNotBlank())
    }

    @Test
    fun unicodeConfusionsAndNativeBurmeseWorkAccurately() {
        val g2p = createG2p()

        // ဥ -> ဉ / ဦ common typing confusions
        assertTrue(g2p.textToPhonemes("ဥာဏ်").isNotBlank())
        assertTrue(g2p.textToPhonemes("ဦး").isNotBlank())
        assertEquals(g2p.textToPhonemes("ဝိညာဉ်"), g2p.textToPhonemes("ဝိညာဥ်"))
        // ေ before medial ြ
        assertEquals(g2p.textToPhonemes("ပြော"), g2p.textToPhonemes("ပေြာ"))
        // Native closed rhyme ာ + ဇ် (previously dropped!)
        val year = g2p.textToPhonemes("သက္ကရာဇ်")
        assertEquals(3, year.split(' ').size)
        // Native words unchanged
        assertEquals("jWʔ", g2p.textToPhonemes("ရောက်"))
        assertEquals("kwɛʔ", g2p.textToPhonemes("ကွက်"))
        assertEquals("ʧə nɔ→", g2p.textToPhonemes("ကျွန်တော်"))
        assertTrue(g2p.textToPhonemes("ကောင်းတယ်").isNotBlank())
        assertTrue(g2p.textToPhonemes("စောင့်နေတယ်").isNotBlank())
        assertTrue(g2p.textToPhonemes("တက္ကသိုလ်").isNotBlank())
        assertTrue(g2p.textToPhonemes("ကုမ္ပဏီ").isNotBlank())
    }

    @Test
    fun splitSpeechNeverBreaksInsideMyanmarSyllableMarks() {
        val g2p = createG2p()
        val longText = "ဘော့စ်ကကောင်းကောင်းပြောနေတယ်".repeat(12)
        val chunks = g2p.splitSpeech(longText, limit = 60)
        assertTrue(chunks.size > 1)
        for (chunk in chunks) {
            val first = chunk.first()
            assertFalse(
                "Chunk must not start with a combining mark '$first' in '$chunk'",
                first in '\u102B'..'\u103E',
            )
        }
    }

    @Test
    fun edgeTtsSsmlUsesVoiceLocale() {
        val ssml = EdgeTtsClient.buildSsmlMessage(
            requestId = "req1",
            timestamp = "ts",
            voiceId = "my-MM-NilarNeural",
            ratePercent = 0,
            pitchHz = 0,
            text = "ဘော့စ်",
        )
        assertTrue(ssml.contains("xml:lang='my-MM'"))
    }
}
