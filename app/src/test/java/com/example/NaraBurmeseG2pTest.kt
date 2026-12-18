package com.example

import com.example.tts.NaraBurmeseG2p
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NaraBurmeseG2pTest {

    private fun createG2p(): NaraBurmeseG2p {
        return NaraBurmeseG2p { path ->
            val f = File("src/main/assets/$path")
            require(f.exists()) { "Missing asset: ${f.absolutePath}" }
            f.inputStream()
        }
    }

    @Test
    fun matchesReferencePhonemesForScreenshotSentences() {
        val g2p = createG2p()

        assertEquals(
            "we↗ we↗ ko→ , pje↗ ʧa↓ zaɴ↗ !",
            g2p.textToPhonemes("ဝေးဝေးကို ပြေးကြစမ်း!")
        )
        assertEquals(
            "ha→ . di→ kWɴ→ twe→ ɡa↓ , ko→ pɔ→ ʰma→ , ʰljaʔ siʔ daʔ twe→ nɛ↓ pa→ la↗ .",
            g2p.textToPhonemes("ဟာ... ဒီကောင်တွေက ကိုယ်ပေါ်မှာ လျှပ်စစ်ဓာတ်တွေနဲ့ပါလား။")
        )
        assertEquals(
            "di→ lWʔ dWɴ→ , ɲaɴ→ kWɴ↗ ne→ da→ la↗ ?",
            g2p.textToPhonemes("ဒီလောက်တောင် ဉာဏ်ကောင်းနေတာလား?")
        )
        assertEquals(
            "miɴ↗ to↓ ɡo→ , bɛ→ lo→ su↓ ja↓ mə lɛ↗ lo↓ , siɴ↗ za↗ ne→ da→ , ʔa↓ kʰu↓ tɔ↓ , ŋa↓ ʔa↓ dwɛʔ , ʔa↓ lOʔ ʃOʔ θɛʔ ða→ θwa↗ ta→ bɔ↓ .",
            g2p.textToPhonemes("မင်းတို့ကို ဘယ်လိုစုရမလဲလို့ စဉ်းစားနေတာ၊ အခုတော့ ငါ့အတွက် အလုပ်ရှုပ်သက်သာသွားတာပေါ့။")
        )
        assertEquals(
            "tʰAɴ↗ ʧʰOʔ mə kʰaɴ→ ja↓ ða↓ jwe↓ tɔ↓ , ba→ ʰma↓ ma↓ pʰjiʔ bu↗ , ʧIʔ θə lo→ θa→ , ʧʰa↓ piʔ lIʔ .",
            g2p.textToPhonemes("ထိန်းချုပ်မခံရသရွေ့တော့ ဘာမှမဖြစ်ဘူး၊ ကြိုက်သလိုသာ ချပစ်လိုက်။")
        )
        assertEquals(
            "miɴ→ ɡə la→ pa→ . ʧə nɔ→ to↓ , jOʔ ʃiɴ→ zaʔ laɴ↗ ʔa↓ ʧiɴ↗ ko→ , sa↓ tiɴ→ ʧi↓ ʃu↓ ʧa↓ ba→ so↓ .",
            g2p.textToPhonemes("မင်္ဂလာပါ။ ကျွန်တော်တို့ ရုပ်ရှင်ဇာတ်လမ်းအကျဉ်းကို စတင်ကြည့်ရှုကြပါစို့။")
        )
    }

    @Test
    fun verbalizesBurmeseAndArabicNumbers() {
        val g2p = createG2p()
        val ph = g2p.textToPhonemes("၂၀၂၅ ခုနှစ် 500 ကျပ်")
        assertTrue("Expected non-empty phonemes, got: $ph", ph.isNotBlank())
        assertTrue("Expected no raw digits in phonemes, got: $ph", ph.none { it.isDigit() })
    }
}
