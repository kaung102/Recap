package com.example.tts

import android.util.Base64
import com.example.data.remote.GeminiKeyPool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class GeminiTtsVoice(
    val name: String,
    val displayName: String,
    val genderLabel: String,
    val styleTag: String,
) {
    companion object {
        const val DEFAULT_VOICE_NAME = "Kore"

        val ALL_VOICES = listOf(
            GeminiTtsVoice("Kore", "Kore", "Female", "Firm · Clear Narrator"),
            GeminiTtsVoice("Aoede", "Aoede", "Female", "Warm · Breezy Storyteller"),
            GeminiTtsVoice("Leda", "Leda", "Female", "Youthful · Expressive"),
            GeminiTtsVoice("Zephyr", "Zephyr", "Female", "Bright · Crisp"),
            GeminiTtsVoice("Sulafat", "Sulafat", "Female", "Smooth · Deep Warmth"),
            GeminiTtsVoice("Puck", "Puck", "Male", "Upbeat · Energetic"),
            GeminiTtsVoice("Charon", "Charon", "Male", "Calm · Informative"),
            GeminiTtsVoice("Fenrir", "Fenrir", "Male", "Dramatic · Bold"),
            GeminiTtsVoice("Orus", "Orus", "Male", "Firm · Steady Recap"),
            GeminiTtsVoice("Enceladus", "Enceladus", "Male", "Soft · Breathy"),
        )

        fun byName(name: String): GeminiTtsVoice =
            ALL_VOICES.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: ALL_VOICES.first()
    }
}

data class GeminiTtsRequest(
    val apiKey: String,
    val text: String,
    val voiceName: String = GeminiTtsVoice.DEFAULT_VOICE_NAME,
    val stylePrompt: String = DEFAULT_STYLE_PROMPT,
    val normalizeLoudness: Boolean = true,
    val apiKeys: List<String> = emptyList(),
) {
    val resolvedKeys: List<String>
        get() = GeminiKeyPool.parseKeys(
            buildString {
                apiKeys.forEach { appendLine(it) }
                if (apiKey.isNotBlank()) appendLine(apiKey)
            }
        )

    companion object {
        const val DEFAULT_STYLE_PROMPT =
            "Read aloud naturally at a steady pace like a warm, engaging Burmese movie recap narrator:"
    }
}

/**
 * Real Google Gemini TTS client using the official `generateContent` audio modality
 * (`gemini-2.5-flash-preview-tts`, with automatic fallback to `gemini-2.5-pro-preview-tts`).
 *
 * Returns base64 16-bit signed linear PCM mono audio (typically 24 kHz), wraps it in a valid
 * 44-byte RIFF/WAVE header, and optionally runs [AudioLoudnessNormalizer.normalizeWav].
 */
class GeminiTtsClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val candidateModels = listOf(
        "gemini-2.5-flash-preview-tts",
        "gemini-2.5-pro-preview-tts",
    )

    suspend fun testConnection(apiKey: String, voiceName: String): Result<String> =
        testConnection(GeminiKeyPool.parseKeys(apiKey), voiceName)

    suspend fun testConnection(apiKeys: List<String>, voiceName: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val keys = GeminiKeyPool.orderedCandidates(apiKeys)
                if (keys.isEmpty()) {
                    error("Settings မှာ Gemini API Key အရင်ထည့်ပေးပါ။")
                }
                val voice = GeminiTtsVoice.byName(voiceName)
                val (pcm, sampleRate) = synthesizePcmBytes(
                    GeminiTtsRequest(
                        apiKey = keys.first(),
                        apiKeys = keys,
                        text = "မင်္ဂလာပါ",
                        voiceName = voice.name,
                        stylePrompt = "Say briefly in a clear natural Burmese voice:",
                    )
                )
                if (pcm.size < 256) {
                    error("Connected, but Gemini TTS returned empty audio.")
                }
                "Gemini TTS connected (${voice.name} · ${sampleRate / 1000} kHz PCM · ${keys.size} key(s))."
            }
        }

    suspend fun synthesizeToWav(
        request: GeminiTtsRequest,
        outputWavFile: File,
    ): Long = withContext(Dispatchers.IO) {
        val cleanText = request.text.trim()
        require(cleanText.isNotBlank()) { "Text to synthesize is empty." }
        require(request.resolvedKeys.isNotEmpty()) { "Settings မှာ Gemini API Key အရင်ထည့်ပေးပါ။" }

        val (pcmBytes, sampleRate) = synthesizePcmBytes(request)
        if (pcmBytes.size < 256) {
            error("Gemini TTS returned empty audio.")
        }

        val parent = outputWavFile.parentFile ?: outputWavFile.absoluteFile.parentFile
        parent?.mkdirs()
        val tempWav = File(parent, "${outputWavFile.name}.gem.wav")
        if (tempWav.exists()) tempWav.delete()

        writePcm16MonoWav(tempWav, pcmBytes, sampleRate)

        if (request.normalizeLoudness) {
            val normalizedOk = runCatching {
                AudioLoudnessNormalizer.normalizeWav(tempWav, outputWavFile)
                outputWavFile.exists() && outputWavFile.length() > 128L
            }.getOrDefault(false)
            if (!normalizedOk) {
                tempWav.copyTo(outputWavFile, overwrite = true)
            }
            tempWav.delete()
        } else {
            if (!tempWav.renameTo(outputWavFile)) {
                tempWav.copyTo(outputWavFile, overwrite = true)
                tempWav.delete()
            }
        }

        VoxCpm2Client.readAudioDurationMs(outputWavFile)
    }

    private fun synthesizePcmBytes(request: GeminiTtsRequest): Pair<ByteArray, Int> {
        val candidateKeys = GeminiKeyPool.orderedCandidates(request.resolvedKeys)
        val promptText = buildString {
            val style = request.stylePrompt.trim()
            if (style.isNotBlank()) {
                append(style)
                append(' ')
            }
            append(request.text.trim())
        }

        val bodyJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", promptText)),
                    )
                ),
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("responseModalities", JSONArray().put("AUDIO"))
                    put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", request.voiceName),
                            ),
                        ),
                    )
                },
            )
        }

        val mediaType = "application/json; charset=utf-8".toMediaType()
        var lastError: Throwable? = null

        for ((keyIndex, cleanKey) in candidateKeys.withIndex()) {
            var moveToNextKey = false
            for (modelId in candidateModels) {
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$cleanKey"
                val httpReq = Request.Builder()
                    .url(url)
                    .post(bodyJson.toString().toRequestBody(mediaType))
                    .build()

                try {
                    client.newCall(httpReq).execute().use { response ->
                        val raw = response.body?.string().orEmpty()
                        if (!response.isSuccessful) {
                            val apiMsg = runCatching {
                                JSONObject(raw).optJSONObject("error")?.optString("message")
                            }.getOrNull().orEmpty().ifBlank { raw.take(240) }
                            val err = IllegalStateException("Gemini TTS HTTP ${response.code} ($modelId): $apiMsg")
                            lastError = err
                            if (GeminiKeyPool.isInvalidKeyError(response.code, apiMsg)) {
                                GeminiKeyPool.markInvalid(cleanKey)
                                if (keyIndex < candidateKeys.lastIndex) {
                                    moveToNextKey = true
                                    return@use
                                }
                                throw err
                            }
                            if (GeminiKeyPool.isQuotaOrRateLimitError(response.code, apiMsg)) {
                                GeminiKeyPool.markRateLimited(cleanKey, apiMsg)
                                if (keyIndex < candidateKeys.lastIndex) {
                                    moveToNextKey = true
                                    return@use
                                }
                            }
                            return@use
                        }

                        val json = JSONObject(raw)
                        val candidates = json.optJSONArray("candidates") ?: JSONArray()
                        val firstParts = candidates.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts") ?: JSONArray()
                        var inlineData: JSONObject? = null
                        for (i in 0 until firstParts.length()) {
                            val p = firstParts.optJSONObject(i) ?: continue
                            val dataObj = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data")
                            if (dataObj != null && dataObj.optString("data").isNotBlank()) {
                                inlineData = dataObj
                                break
                            }
                        }
                        if (inlineData == null) {
                            lastError = IllegalStateException("Gemini TTS ($modelId) returned no audio data.")
                            return@use
                        }

                        val mimeType = inlineData.optString("mimeType")
                            .ifBlank { inlineData.optString("mime_type") }
                        val b64 = inlineData.optString("data")
                        val pcmBytes = Base64.decode(b64, Base64.DEFAULT)
                        val sampleRate = parseSampleRateHz(mimeType)
                        GeminiKeyPool.markSuccess(cleanKey)
                        return pcmBytes to sampleRate
                    }
                    if (moveToNextKey) break
                } catch (e: Exception) {
                    lastError = e
                    val msg = e.message.orEmpty()
                    if (GeminiKeyPool.shouldFailoverToNextKey(msg)) {
                        GeminiKeyPool.recordError(cleanKey, msg)
                        if (keyIndex < candidateKeys.lastIndex) {
                            break
                        }
                        throw e
                    }
                }
            }
        }

        throw lastError ?: IllegalStateException("Gemini TTS request failed across available keys/models.")
    }

    companion object {
        fun parseSampleRateHz(mimeType: String): Int {
            val match = Regex("""rate=(\d+)""", RegexOption.IGNORE_CASE).find(mimeType)
            val parsed = match?.groupValues?.getOrNull(1)?.toIntOrNull()
            return if (parsed != null && parsed in 8000..48000) parsed else 24000
        }

        fun buildWavHeader(pcmLength: Int, sampleRate: Int = 24000, channels: Int = 1, bitsPerSample: Int = 16): ByteArray {
            val byteRate = sampleRate * channels * (bitsPerSample / 8)
            val blockAlign = channels * (bitsPerSample / 8)
            val chunkSize = 36 + pcmLength
            val header = ByteArray(44)
            // RIFF
            header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte()
            header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
            writeIntLe(header, 4, chunkSize)
            // WAVE
            header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte()
            header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
            // fmt
            header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte()
            header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
            writeIntLe(header, 16, 16) // PCM subchunk size
            writeShortLe(header, 20, 1) // AudioFormat = PCM (1)
            writeShortLe(header, 22, channels.toShort())
            writeIntLe(header, 24, sampleRate)
            writeIntLe(header, 28, byteRate)
            writeShortLe(header, 32, blockAlign.toShort())
            writeShortLe(header, 34, bitsPerSample.toShort())
            // data
            header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte()
            header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
            writeIntLe(header, 40, pcmLength)
            return header
        }

        private fun writeIntLe(buf: ByteArray, offset: Int, value: Int) {
            buf[offset] = (value and 0xFF).toByte()
            buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
            buf[offset + 2] = ((value shr 16) and 0xFF).toByte()
            buf[offset + 3] = ((value shr 24) and 0xFF).toByte()
        }

        private fun writeShortLe(buf: ByteArray, offset: Int, value: Short) {
            buf[offset] = (value.toInt() and 0xFF).toByte()
            buf[offset + 1] = ((value.toInt() shr 8) and 0xFF).toByte()
        }

        fun writePcm16MonoWav(file: File, pcmBytes: ByteArray, sampleRate: Int = 24000) {
            val header = buildWavHeader(pcmBytes.size, sampleRate = sampleRate, channels = 1, bitsPerSample = 16)
            FileOutputStream(file).use { out ->
                out.write(header)
                out.write(pcmBytes)
                out.flush()
            }
        }
    }
}
