package com.example

import com.example.data.local.DEFAULT_VOXCPM2_SERVER_URL
import com.example.tts.VoxCpm2Client
import com.example.tts.VoxCpm2Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoxCpm2ClientTest {

    @Test
    fun `normalizeBaseUrl handles blank trailing slashes missing scheme and HF space web URLs`() {
        assertEquals(DEFAULT_VOXCPM2_SERVER_URL, VoxCpm2Client.normalizeBaseUrl(""))
        assertEquals("https://my-space.hf.space", VoxCpm2Client.normalizeBaseUrl("https://my-space.hf.space///"))
        assertEquals("https://my-space.hf.space", VoxCpm2Client.normalizeBaseUrl("my-space.hf.space/"))
        assertEquals(
            "https://mrbran-azm-voxcpm2-server.hf.space",
            VoxCpm2Client.normalizeBaseUrl("https://huggingface.co/spaces/Mrbran/Azm-voxcpm2-server"),
        )
        assertEquals(
            "https://mrbran-azm-voxcpm2-server.hf.space",
            VoxCpm2Client.normalizeBaseUrl("https://huggingface.co/spaces/Mrbran/Azm-voxcpm2-server/tree/main"),
        )
    }

    @Test
    fun `buildGeneratePayloadV2 matches live OpenBMB VoxCPM2 schema`() {
        val req = VoxCpm2Request(
            text = "မင်္ဂလာပါ",
            controlInstruction = "warm male narrator",
            uploadedRefPath = "/tmp/gradio/abc/ref.wav",
            usePromptText = true,
            promptText = "နမူနာအသံ",
            cfgValue = 2.4f,
            doNormalize = false,
            denoise = true,
            steadyPaceLock = false,
        )
        val json = JSONObject(VoxCpm2Client.buildGeneratePayloadV2(req))
        assertEquals("မင်္ဂလာပါ", json.getString("text_input"))
        assertEquals("warm male narrator", json.getString("control_instruction"))
        assertEquals("/tmp/gradio/abc/ref.wav", json.getJSONObject("reference_wav_path_input").getString("path"))
        assertEquals("gradio.FileData", json.getJSONObject("reference_wav_path_input").getJSONObject("meta").getString("_type"))
        assertTrue(json.getBoolean("use_prompt_text"))
        assertEquals("နမူနာအသံ", json.getString("prompt_text_input"))
        assertEquals(2.4, json.getDouble("cfg_value_input"), 0.05)
        assertTrue(json.getBoolean("denoise"))

        val lockedJson = JSONObject(VoxCpm2Client.buildGeneratePayloadV2(req.copy(steadyPaceLock = true)))
        assertTrue(lockedJson.getString("control_instruction").startsWith("warm male narrator,"))
        assertTrue(lockedJson.getString("control_instruction").contains("steady", ignoreCase = true))
    }

    @Test
    fun `buildGeneratePayloadV2 disables denoise and prompt text without reference file`() {
        val req = VoxCpm2Request(
            text = "စမ်းသပ်ချက်",
            uploadedRefPath = null,
            usePromptText = true,
            promptText = "ignored",
            denoise = true,
        )
        val json = JSONObject(VoxCpm2Client.buildGeneratePayloadV2(req))
        assertTrue(json.isNull("reference_wav_path_input"))
        assertFalse(json.getBoolean("use_prompt_text"))
        assertEquals("", json.getString("prompt_text_input"))
        assertFalse(json.getBoolean("denoise"))
    }

    @Test
    fun `buildGeneratePayloadV1 creates 8 positional items`() {
        val req = VoxCpm2Request(text = "Hello", cfgValue = 2.0f)
        val data = JSONObject(VoxCpm2Client.buildGeneratePayloadV1(req)).getJSONArray("data")
        assertEquals(8, data.length())
        assertEquals("Hello", data.getString(0))
        assertTrue(data.isNull(2))
    }

    @Test
    fun `parseSseAudioUrl extracts direct url and path fallback`() {
        val sseDirect = """
            event: heartbeat
            data: null

            event: complete
            data: [{"url":"https://openbmb-voxcpm-demo.hf.space/gradio_api/file=/tmp/out.wav","path":"/tmp/out.wav"}]
        """.trimIndent()
        assertEquals(
            "https://openbmb-voxcpm-demo.hf.space/gradio_api/file=/tmp/out.wav",
            VoxCpm2Client.parseSseAudioUrl(sseDirect, DEFAULT_VOXCPM2_SERVER_URL),
        )

        val ssePathOnly = """
            event: complete
            data: [{"path":"/tmp/generated.wav"}]
        """.trimIndent()
        assertEquals(
            "https://openbmb-voxcpm-demo.hf.space/gradio_api/file=/tmp/generated.wav",
            VoxCpm2Client.parseSseAudioUrl(ssePathOnly, "https://openbmb-voxcpm-demo.hf.space/"),
        )
    }

    @Test(expected = IllegalStateException::class)
    fun `parseSseAudioUrl throws readable error on ZeroGPU quota error`() {
        val sseError = """
            event: error
            data: "You have exceeded your ZeroGPU quota"
        """.trimIndent()
        VoxCpm2Client.parseSseAudioUrl(sseError, DEFAULT_VOXCPM2_SERVER_URL)
    }

    @Test
    fun `parseSseAudioUrl raises VoxCpm2BusyException with parsed message and duration`() {
        val sseBusy = """
            event: error
            data: {"error": "The backend is busy. Please wait for your turn in the queue and try again.", "duration": 10, "visible": true, "title": "Error"}
        """.trimIndent()
        try {
            VoxCpm2Client.parseSseAudioUrl(sseBusy, DEFAULT_VOXCPM2_SERVER_URL)
            throw AssertionError("Expected VoxCpm2BusyException")
        } catch (e: com.example.tts.VoxCpm2BusyException) {
            assertEquals("The backend is busy. Please wait for your turn in the queue and try again.", e.message)
            assertEquals(10_000L, e.retryAfterMs)
        }
    }

    @Test
    fun `isPublicHfSpaceUrl distinguishes HF spaces from self-hosted servers`() {
        assertTrue(VoxCpm2Client.isPublicHfSpaceUrl("https://openbmb-voxcpm-demo.hf.space"))
        assertTrue(VoxCpm2Client.isPublicHfSpaceUrl("https://my-clone.hf.space/"))
        assertFalse(VoxCpm2Client.isPublicHfSpaceUrl("https://voxcpm.myserver.com"))
        assertFalse(VoxCpm2Client.isPublicHfSpaceUrl("http://192.168.1.5:7860"))
    }
}
