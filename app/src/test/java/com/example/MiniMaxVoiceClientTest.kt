package com.example

import com.example.tts.MiniMaxModel
import com.example.tts.MiniMaxVoiceClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MiniMaxVoiceClientTest {

    @Test
    fun hexToBytes_decodesValidAndRejectsInvalid() {
        assertArrayEquals(
            byteArrayOf(0x49, 0x44, 0x33, 0x04),
            MiniMaxVoiceClient.hexToBytes("49443304"),
        )
        assertArrayEquals(
            byteArrayOf(0xFF.toByte(), 0x00, 0xAB.toByte()),
            MiniMaxVoiceClient.hexToBytes("  ff00ab  "),
        )
        assertEquals(0, MiniMaxVoiceClient.hexToBytes("").size)
        assertEquals(0, MiniMaxVoiceClient.hexToBytes("abc").size)
        assertEquals(0, MiniMaxVoiceClient.hexToBytes("zzzz").size)
    }

    @Test
    fun parseBaseRespError_handlesSuccessAndFailure() {
        assertNull(MiniMaxVoiceClient.parseBaseRespError("""{"base_resp":{"status_code":0,"status_msg":"success"}}"""))
        assertNull(MiniMaxVoiceClient.parseBaseRespError(""))
        assertEquals(
            "invalid api key (1004)",
            MiniMaxVoiceClient.parseBaseRespError("""{"base_resp":{"status_code":1004,"status_msg":"invalid api key"}}"""),
        )
        val balanceErr = MiniMaxVoiceClient.parseBaseRespError(
            """{"base_resp":{"status_code":1008,"status_msg":"insufficient balance"}}""",
        )
        assertTrue(balanceErr != null && balanceErr.contains("insufficient balance (1008)"))
        assertTrue(balanceErr != null && balanceErr.contains("balance/credit"))
    }

    @Test
    fun buildSafeVoiceId_startsWithLetterAndIncludesTimestamp() {
        val id1 = MiniMaxVoiceClient.buildSafeVoiceId("My Hero Voice.mp3", 1766100000L)
        assertEquals("my_hero_voice_mp3_1766100000", id1)

        val id2 = MiniMaxVoiceClient.buildSafeVoiceId("12345 !!!", 1766100001L)
        assertTrue(id2.startsWith("v_12345_1766100001"))

        val id3 = MiniMaxVoiceClient.buildSafeVoiceId("မြန်မာအသံ", 1766100002L)
        assertEquals("recapvoice_1766100002", id3)
    }

    @Test
    fun isVoiceExpiredError_detectsCodeAndText() {
        assertTrue(MiniMaxVoiceClient.isVoiceExpiredError(2054, "voice_id error"))
        assertTrue(MiniMaxVoiceClient.isVoiceExpiredError(400, "voice_id not found"))
        assertTrue(MiniMaxVoiceClient.isVoiceExpiredError(1002, "invalid voice_id"))
        assertFalse(MiniMaxVoiceClient.isVoiceExpiredError(1004, "invalid api key"))
    }

    @Test
    fun buildT2aPayload_setsExpectedFields() {
        val payload = MiniMaxVoiceClient.buildT2aPayload(
            model = MiniMaxModel.SPEECH_2_8_HD.id,
            voiceId = "recapvoice_1766100000",
            text = "မင်္ဂလာပါ",
        )
        assertEquals("speech-2.8-hd", payload.getString("model"))
        assertEquals("မင်္ဂလာပါ", payload.getString("text"))
        assertFalse(payload.getBoolean("stream"))
        assertEquals("hex", payload.getString("output_format"))
        assertEquals("auto", payload.getString("language_boost"))

        val voiceSetting = payload.getJSONObject("voice_setting")
        assertEquals("recapvoice_1766100000", voiceSetting.getString("voice_id"))
        assertEquals(1.0, voiceSetting.getDouble("speed"), 0.0001)

        val audioSetting = payload.getJSONObject("audio_setting")
        assertEquals(24000, audioSetting.getInt("sample_rate"))
        assertEquals("mp3", audioSetting.getString("format"))
        assertEquals(1, audioSetting.getInt("channel"))
    }
}
