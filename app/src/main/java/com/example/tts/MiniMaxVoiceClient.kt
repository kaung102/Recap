package com.example.tts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class MiniMaxModel(val id: String, val label: String) {
    SPEECH_2_8_HD("speech-2.8-hd", "2.8 HD"),
    SPEECH_2_8_TURBO("speech-2.8-turbo", "2.8 Turbo"),
    SPEECH_2_6_HD("speech-2.6-hd", "2.6 HD"),
    SPEECH_02_HD("speech-02-hd", "02 HD");

    companion object {
        fun byId(id: String): MiniMaxModel =
            entries.firstOrNull { it.id == id } ?: SPEECH_2_8_HD
    }
}

class MiniMaxVoiceExpiredException(message: String) : IllegalStateException(message)

class MiniMaxVoiceClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    suspend fun uploadVoiceSample(
        apiKey: String,
        audioFile: File,
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "MiniMax API Key မရှိသေးပါ။ အရင်ထည့်ပေးပါ။" }
        require(audioFile.exists() && audioFile.length() > 1024L) {
            "Reference audio ဖိုင် မရှိပါ (သို့) ပျက်နေပါသည်။"
        }
        require(audioFile.length() <= 20L * 1024L * 1024L) {
            "Audio ဖိုင်က 20 MB ထက် ကြီးနေပါသည်။"
        }

        val mime = when (audioFile.extension.lowercase(Locale.US)) {
            "wav" -> "audio/wav"
            "m4a" -> "audio/mp4"
            else -> "audio/mpeg"
        }
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("purpose", "voice_clone")
            .addFormDataPart(
                "file",
                audioFile.name,
                audioFile.asRequestBody(mime.toMediaType()),
            )
            .build()

        val req = Request.Builder()
            .url("$BASE_URL/v1/files/upload")
            .header("Authorization", "Bearer $cleanKey")
            .post(body)
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val err = parseBaseRespError(raw) ?: "HTTP ${resp.code}: ${raw.take(180)}"
                error("MiniMax upload error: $err")
            }
            parseBaseRespError(raw)?.let { error("MiniMax upload error: $it") }
            val fileId = JSONObject(raw).optJSONObject("file")?.optString("file_id").orEmpty().trim()
            if (fileId.isBlank()) {
                error("MiniMax upload succeeded but file_id was missing.")
            }
            fileId
        }
    }

    suspend fun cloneVoice(
        apiKey: String,
        fileId: String,
        voiceId: String,
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanVoiceId = voiceId.trim()
        require(cleanKey.isNotBlank()) { "MiniMax API Key မရှိသေးပါ။" }
        require(fileId.isNotBlank()) { "Uploaded file_id မရှိပါ။" }
        require(cleanVoiceId.isNotBlank()) { "voice_id မရှိပါ။" }

        val payload = JSONObject().apply {
            put("file_id", fileId.toLongOrNull() ?: fileId)
            put("voice_id", cleanVoiceId)
        }.toString()

        val req = Request.Builder()
            .url("$BASE_URL/v1/voice_clone")
            .header("Authorization", "Bearer $cleanKey")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val err = parseBaseRespError(raw) ?: "HTTP ${resp.code}: ${raw.take(180)}"
                error("MiniMax voice clone error: $err")
            }
            parseBaseRespError(raw)?.let { error("MiniMax voice clone error: $it") }
            cleanVoiceId
        }
    }

    suspend fun synthesizeToWav(
        apiKey: String,
        model: String,
        voiceId: String,
        text: String,
        outputWavFile: File,
        normalizeLoudness: Boolean = true,
        sampleFileForAutoReclone: File? = null,
    ): Long = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanVoiceId = voiceId.trim()
        val cleanText = text.trim()
        require(cleanKey.isNotBlank()) { "MiniMax API Key မရှိသေးပါ။" }
        require(cleanVoiceId.isNotBlank()) { "Cloned voice_id မရှိသေးပါ။ အရင် Clone လုပ်ပေးပါ။" }
        require(cleanText.isNotBlank()) { "Text to synthesize is empty." }

        val mp3Bytes = try {
            requestSpeechMp3Bytes(cleanKey, model, cleanVoiceId, cleanText)
        } catch (expired: MiniMaxVoiceExpiredException) {
            if (sampleFileForAutoReclone != null && sampleFileForAutoReclone.exists()) {
                val newFileId = uploadVoiceSample(cleanKey, sampleFileForAutoReclone)
                cloneVoice(cleanKey, newFileId, cleanVoiceId)
                requestSpeechMp3Bytes(cleanKey, model, cleanVoiceId, cleanText)
            } else {
                throw expired
            }
        }

        if (mp3Bytes.size < 256) {
            error("MiniMax returned empty audio.")
        }

        val parent = outputWavFile.parentFile ?: outputWavFile.absoluteFile.parentFile
        parent?.mkdirs()
        val tempMp3 = File(parent, "${outputWavFile.name}.mm.mp3")
        val tempWav = File(parent, "${outputWavFile.name}.mm.wav.tmp")
        try {
            tempMp3.writeBytes(mp3Bytes)
            EdgeTtsClient.decodeAudioToPcmWav(tempMp3, tempWav)
            if (!tempWav.exists() || tempWav.length() <= 44L) {
                error("Failed to decode MiniMax MP3 audio to PCM WAV.")
            }
            if (normalizeLoudness) {
                AudioLoudnessNormalizer.normalizeWav(tempWav, tempWav)
            }
            if (outputWavFile.exists()) outputWavFile.delete()
            if (!tempWav.renameTo(outputWavFile)) {
                tempWav.copyTo(outputWavFile, overwrite = true)
                tempWav.delete()
            }
        } finally {
            if (tempMp3.exists()) tempMp3.delete()
            if (tempWav.exists()) tempWav.delete()
        }

        VoxCpm2Client.readAudioDurationMs(outputWavFile)
    }

    private fun requestSpeechMp3Bytes(
        apiKey: String,
        model: String,
        voiceId: String,
        text: String,
    ): ByteArray {
        val payload = buildT2aPayload(model = model, voiceId = voiceId, text = text).toString()
        val req = Request.Builder()
            .url("$BASE_URL/v1/t2a_v2")
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val err = parseBaseRespError(raw) ?: "HTTP ${resp.code}: ${raw.take(200)}"
                if (isVoiceExpiredError(resp.code, err)) {
                    throw MiniMaxVoiceExpiredException("MiniMax voice_id သက်တမ်းကုန်နေပါသည် ($err)")
                }
                error("MiniMax speech error: $err")
            }
            val root = JSONObject(raw)
            val baseResp = root.optJSONObject("base_resp")
            val statusCode = baseResp?.optInt("status_code", 0) ?: 0
            if (statusCode != 0) {
                val msg = baseResp?.optString("status_msg").orEmpty().ifBlank { "code $statusCode" }
                if (isVoiceExpiredError(statusCode, msg)) {
                    throw MiniMaxVoiceExpiredException("MiniMax voice_id သက်တမ်းကုန်နေပါသည် ($msg)")
                }
                error("MiniMax speech error ($statusCode): $msg")
            }
            val hexAudio = root.optJSONObject("data")?.optString("audio").orEmpty().trim()
            if (hexAudio.isBlank()) {
                error("MiniMax returned no audio payload.")
            }
            return hexToBytes(hexAudio)
        }
    }

    companion object {
        const val BASE_URL = "https://api.minimax.io"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal fun buildT2aPayload(
            model: String,
            voiceId: String,
            text: String,
        ): JSONObject = JSONObject().apply {
            put("model", model.ifBlank { MiniMaxModel.SPEECH_2_8_HD.id })
            put("text", text)
            put("stream", false)
            put("output_format", "hex")
            put("language_boost", "auto")
            put(
                "voice_setting",
                JSONObject().apply {
                    put("voice_id", voiceId)
                    put("speed", 1.0)
                    put("vol", 1.0)
                    put("pitch", 0)
                },
            )
            put(
                "audio_setting",
                JSONObject().apply {
                    put("sample_rate", 24000)
                    put("bitrate", 128000)
                    put("format", "mp3")
                    put("channel", 1)
                },
            )
        }

        internal fun buildSafeVoiceId(label: String, timestampSec: Long = System.currentTimeMillis() / 1000L): String {
            val cleaned = label.lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .take(18)
                .ifBlank { "recapvoice" }
            val base = if (cleaned.first().isLetter()) cleaned else "v_$cleaned"
            return "${base}_$timestampSec"
        }

        internal fun parseBaseRespError(rawJson: String): String? {
            if (rawJson.isBlank()) return null
            return runCatching {
                val br = JSONObject(rawJson).optJSONObject("base_resp") ?: return@runCatching null
                val code = br.optInt("status_code", 0)
                if (code == 0) return@runCatching null
                val msg = br.optString("status_msg").orEmpty().trim().ifBlank { "error $code" }
                if (code == 1008 || msg.contains("insufficient balance", ignoreCase = true)) {
                    "$msg ($code) — MiniMax အကောင့်ထဲမှာ balance/credit ကုန်နေပါတယ်"
                } else {
                    "$msg ($code)"
                }
            }.getOrNull()
        }

        internal fun isVoiceExpiredError(code: Int, message: String): Boolean {
            val l = message.lowercase(Locale.US)
            return code == 2054 ||
                l.contains("voice_id") && (l.contains("not found") || l.contains("invalid") || l.contains("not exist") || l.contains("expired"))
        }

        internal fun hexToBytes(hex: String): ByteArray {
            val clean = hex.trim()
            if (clean.isEmpty() || clean.length % 2 != 0) return ByteArray(0)
            val out = ByteArray(clean.length / 2)
            var i = 0
            while (i < clean.length) {
                val hi = Character.digit(clean[i], 16)
                val lo = Character.digit(clean[i + 1], 16)
                if (hi < 0 || lo < 0) return ByteArray(0)
                out[i / 2] = ((hi shl 4) + lo).toByte()
                i += 2
            }
            return out
        }
    }
}
