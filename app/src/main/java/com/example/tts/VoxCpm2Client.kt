package com.example.tts

import android.media.MediaMetadataRetriever
import com.example.data.local.DEFAULT_VOXCPM2_SERVER_URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class VoxCpm2BusyException(
    message: String,
    val retryAfterMs: Long = 10_000L,
) : IllegalStateException(message)

class VoxCpm2RefMissingException(
    message: String,
) : IllegalStateException(message)

data class VoxCpm2Request(
    val serverUrl: String = DEFAULT_VOXCPM2_SERVER_URL,
    val hfToken: String = "",
    val text: String,
    val controlInstruction: String = "",
    val uploadedRefPath: String? = null,
    val usePromptText: Boolean = false,
    val promptText: String = "",
    val cfgValue: Float = 2.0f,
    val doNormalize: Boolean = false,
    val denoise: Boolean = true,
    val steadyPaceLock: Boolean = true,
    val normalizeLoudness: Boolean = true,
)

class VoxCpm2Client {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(240, TimeUnit.SECONDS)
        .build()

    suspend fun testConnection(
        rawServerUrl: String,
        hfToken: String = "",
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = normalizeBaseUrl(rawServerUrl)
            val req = Request.Builder()
                .url("$baseUrl/gradio_api/info")
                .applyAuth(hfToken)
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("Server returned HTTP ${resp.code}. Check URL or Hugging Face token.")
                }
                val json = JSONObject(body)
                val endpoints = json.optJSONObject("named_endpoints")
                if (endpoints != null && endpoints.has("/generate")) {
                    "Connected to VoxCPM2 Space (/generate ready)"
                } else {
                    "Connected to server (custom Gradio API)"
                }
            }
        }
    }

    suspend fun uploadReferenceAudio(
        rawServerUrl: String,
        hfToken: String = "",
        audioFile: File,
    ): String = withContext(Dispatchers.IO) {
        require(audioFile.exists() && audioFile.length() > 0L) {
            "Reference audio sample file is missing or empty."
        }
        val baseUrl = normalizeBaseUrl(rawServerUrl)
        val mime = guessAudioMime(audioFile.name)
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "files",
                audioFile.name,
                audioFile.asRequestBody(mime.toMediaTypeOrNull()),
            )
            .build()

        val req = Request.Builder()
            .url("$baseUrl/gradio_api/upload")
            .applyAuth(hfToken)
            .post(multipart)
            .build()

        var lastError: Throwable? = null
        for (attempt in 1..3) {
            currentCoroutineContext().ensureActive()
            try {
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throwExceptionForServerError("Voice sample upload failed (HTTP ${resp.code})", raw, resp.code)
                    }
                    val arr = JSONArray(raw)
                    val remotePath = arr.optString(0).trim()
                    if (remotePath.isBlank()) {
                        error("VoxCPM2 upload returned an empty file path.")
                    }
                    return@withContext remotePath
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (busy: VoxCpm2BusyException) {
                lastError = busy
                if (attempt >= 3) throw busy
                delay(busy.retryAfterMs.coerceIn(3_000L, 20_000L))
            } catch (io: IOException) {
                lastError = io
                if (attempt >= 3) throw io
                delay(2_000L * attempt)
            }
        }
        throw lastError ?: IllegalStateException("Voice sample upload failed.")
    }

    suspend fun synthesizeWithRetry(
        request: VoxCpm2Request,
        outputWavFile: File,
        maxAttempts: Int = 8,
        onRetry: (suspend (attempt: Int, maxAttempts: Int, waitSec: Int, reason: String) -> Unit)? = null,
    ): Long {
        val safeMax = maxAttempts.coerceAtLeast(1)
        var lastError: Throwable? = null
        for (attempt in 1..safeMax) {
            currentCoroutineContext().ensureActive()
            try {
                return synthesizeToWav(request, outputWavFile)
            } catch (ce: CancellationException) {
                throw ce
            } catch (refMissing: VoxCpm2RefMissingException) {
                // Caller handles re-uploading the reference sample immediately.
                throw refMissing
            } catch (busy: VoxCpm2BusyException) {
                lastError = busy
                if (attempt >= safeMax) throw busy
                val backoffMs = computeRetryDelayMs(attempt, busy.retryAfterMs)
                onRetry?.invoke(attempt, safeMax, ((backoffMs + 999L) / 1000L).toInt(), busy.message.orEmpty())
                delay(backoffMs)
            } catch (io: IOException) {
                lastError = io
                if (attempt >= safeMax) throw io
                val backoffMs = computeRetryDelayMs(attempt, 3_500L)
                onRetry?.invoke(attempt, safeMax, ((backoffMs + 999L) / 1000L).toInt(), io.localizedMessage ?: "Network timeout")
                delay(backoffMs)
            } catch (e: IllegalStateException) {
                lastError = e
                val msg = e.message.orEmpty()
                if (!isRetryableErrorMessage(msg) || attempt >= safeMax) throw e
                val backoffMs = computeRetryDelayMs(attempt, extractRetryAfterMs(msg) ?: 8_000L)
                onRetry?.invoke(attempt, safeMax, ((backoffMs + 999L) / 1000L).toInt(), msg)
                delay(backoffMs)
            }
        }
        throw lastError ?: IllegalStateException("VoxCPM2 generation failed after $safeMax attempts.")
    }

    suspend fun synthesizeToWav(
        request: VoxCpm2Request,
        outputWavFile: File,
    ): Long = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val baseUrl = normalizeBaseUrl(request.serverUrl)
        val trimmedText = request.text.trim()
        require(trimmedText.isNotBlank()) { "Text to synthesize is empty." }

        val eventId = submitGenerateJob(baseUrl, request)
        currentCoroutineContext().ensureActive()

        val audioUrl = awaitAudioUrlFromSse(baseUrl, request.hfToken, eventId)
        currentCoroutineContext().ensureActive()

        val tempFile = File(outputWavFile.parentFile ?: outputWavFile.absoluteFile.parentFile, "${outputWavFile.name}.tmp")
        try {
            downloadAudioFile(audioUrl, baseUrl, request.hfToken, tempFile)
            if (!tempFile.exists() || tempFile.length() < 100L) {
                error("VoxCPM2 returned an empty audio file.")
            }
            if (outputWavFile.exists()) outputWavFile.delete()
            if (!tempFile.renameTo(outputWavFile)) {
                tempFile.copyTo(outputWavFile, overwrite = true)
                tempFile.delete()
            }
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }

        if (request.normalizeLoudness) {
            AudioLoudnessNormalizer.normalizeWav(outputWavFile, outputWavFile)
        }

        readAudioDurationMs(outputWavFile)
    }

    private fun submitGenerateJob(baseUrl: String, request: VoxCpm2Request): String {
        val v2Payload = buildGeneratePayloadV2(request)
        val v2Req = Request.Builder()
            .url("$baseUrl/gradio_api/call/v2/generate")
            .applyAuth(request.hfToken)
            .post(v2Payload.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(v2Req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.isSuccessful) {
                val id = JSONObject(body).optString("event_id").trim()
                if (id.isNotBlank()) return id
                error("VoxCPM2 API did not return an event_id.")
            }
            if (resp.code != 404 && resp.code != 405) {
                throwExceptionForServerError("VoxCPM2 generate failed (HTTP ${resp.code})", body, resp.code)
            }
        }

        // Fallback to Gradio positional v1 API for older/custom Space deployments
        val v1Payload = buildGeneratePayloadV1(request)
        val v1Req = Request.Builder()
            .url("$baseUrl/gradio_api/call/generate")
            .applyAuth(request.hfToken)
            .post(v1Payload.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(v1Req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throwExceptionForServerError("VoxCPM2 generate failed (HTTP ${resp.code})", body, resp.code)
            }
            val id = JSONObject(body).optString("event_id").trim()
            if (id.isBlank()) error("VoxCPM2 API did not return an event_id.")
            return id
        }
    }

    private suspend fun awaitAudioUrlFromSse(
        baseUrl: String,
        hfToken: String,
        eventId: String,
    ): String {
        val req = Request.Builder()
            .url("$baseUrl/gradio_api/call/generate/$eventId")
            .header("Accept", "text/event-stream")
            .applyAuth(hfToken)
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                val errBody = resp.body?.string().orEmpty()
                throwExceptionForServerError("VoxCPM2 stream failed (HTTP ${resp.code})", errBody, resp.code)
            }
            val stream = resp.body?.byteStream() ?: error("Empty SSE stream from VoxCPM2 server.")
            val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
            val collected = StringBuilder()
            var lastEvent = ""
            while (true) {
                currentCoroutineContext().ensureActive()
                val line = reader.readLine() ?: break
                collected.append(line).append('\n')
                if (line.startsWith("event:")) {
                    lastEvent = line.removePrefix("event:").trim()
                } else if (line.startsWith("data:") && (lastEvent == "complete" || lastEvent == "error")) {
                    break
                }
            }
            return parseSseAudioUrl(collected.toString(), baseUrl)
        }
    }

    private fun downloadAudioFile(
        audioUrl: String,
        baseUrl: String,
        hfToken: String,
        targetFile: File,
    ) {
        val baseHost = baseUrl.toHttpUrlOrNull()?.host
        val audioHost = audioUrl.toHttpUrlOrNull()?.host
        val reqBuilder = Request.Builder().url(audioUrl).get()
        if (hfToken.isNotBlank() && !baseHost.isNullOrBlank() && baseHost == audioHost) {
            reqBuilder.header("Authorization", "Bearer ${hfToken.trim()}")
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("Could not download generated audio (HTTP ${resp.code}).")
            }
            val bodyStream = resp.body?.byteStream() ?: error("Generated audio stream is empty.")
            targetFile.parentFile?.mkdirs()
            FileOutputStream(targetFile).use { out ->
                bodyStream.copyTo(out)
            }
        }
    }

    private fun Request.Builder.applyAuth(hfToken: String): Request.Builder {
        val clean = hfToken.trim()
        if (clean.isNotBlank()) {
            header("Authorization", "Bearer $clean")
        }
        return this
    }

    private fun throwExceptionForServerError(prefix: String, body: String, httpCode: Int): Nothing {
        val (cleanDetail, durationMs) = parseGradioError(body)
        val combined = if (cleanDetail.isNotBlank()) cleanDetail else body.trim().take(280)
        when {
            isQuotaErrorMessage(combined) ->
                error("$prefix: Hugging Face ZeroGPU quota reached. Add your HF token or switch to your own VoxCPM2 server URL.")
            isRefFileMissingMessage(combined) ->
                throw VoxCpm2RefMissingException("Uploaded voice sample expired on server. Re-uploading...")
            httpCode == 429 || httpCode == 502 || httpCode == 503 || httpCode == 504 || isRetryableErrorMessage(combined) -> {
                val waitMs = durationMs ?: if (httpCode == 429) 12_000L else 8_000L
                val human = if (cleanDetail.isNotBlank()) cleanDetail else "Server is busy (HTTP $httpCode). Waiting in queue..."
                throw VoxCpm2BusyException(human, retryAfterMs = waitMs)
            }
            combined.isNotBlank() -> error("$prefix: $combined")
            else -> error(prefix)
        }
    }

    private fun computeRetryDelayMs(attempt: Int, hintedMs: Long): Long {
        val base = hintedMs.coerceIn(3_000L, 25_000L)
        val scale = when {
            attempt <= 1 -> 1.0
            attempt == 2 -> 1.25
            attempt == 3 -> 1.5
            else -> 1.8
        }
        val jitter = Random.nextLong(500L, 2_200L)
        return ((base * scale).toLong() + jitter).coerceIn(3_000L, 35_000L)
    }

    private fun guessAudioMime(fileName: String): String {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".wav") -> "audio/wav"
            lower.endsWith(".mp3") -> "audio/mpeg"
            lower.endsWith(".m4a") || lower.endsWith(".mp4") -> "audio/mp4"
            lower.endsWith(".ogg") || lower.endsWith(".opus") -> "audio/ogg"
            lower.endsWith(".flac") -> "audio/flac"
            else -> "application/octet-stream"
        }
    }

    companion object {
        private const val STEADY_PACE_CUE = "steady, even speaking pace, consistent normal speed, no rushing or dragging"

        fun normalizeBaseUrl(rawUrl: String): String {
            var clean = rawUrl.trim().trimEnd('/')
            if (clean.isBlank()) return DEFAULT_VOXCPM2_SERVER_URL
            if (!clean.startsWith("http://", ignoreCase = true) &&
                !clean.startsWith("https://", ignoreCase = true)
            ) {
                clean = "https://$clean"
            }
            val hfSpaceMatch = Regex(
                """^https?://(?:www\.)?huggingface\.co/spaces/([^/?#]+)/([^/?#]+).*$""",
                RegexOption.IGNORE_CASE,
            ).matchEntire(clean)
            if (hfSpaceMatch != null) {
                val owner = hfSpaceMatch.groupValues[1].lowercase().replace('_', '-').replace('.', '-')
                val space = hfSpaceMatch.groupValues[2].lowercase().replace('_', '-').replace('.', '-')
                return "https://$owner-$space.hf.space"
            }
            return clean
        }

        fun isPublicHfSpaceUrl(rawUrl: String): Boolean {
            val normalized = normalizeBaseUrl(rawUrl).lowercase()
            return normalized.contains("openbmb-voxcpm-demo.hf.space") || normalized.endsWith(".hf.space") || normalized.contains(".hf.space/")
        }

        fun parseGradioError(raw: String): Pair<String, Long?> {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return "" to null
            if (trimmed.startsWith("{")) {
                runCatching {
                    val obj = JSONObject(trimmed)
                    val msg = obj.optString("error")
                        .ifBlank { obj.optString("detail") }
                        .ifBlank { obj.optString("message") }
                        .trim()
                    val durationSec = if (obj.has("duration") && !obj.isNull("duration")) {
                        obj.optDouble("duration", Double.NaN).takeIf { !it.isNaN() && it > 0.0 }
                    } else {
                        null
                    }
                    val durationMs = durationSec?.let { (it * 1000.0).toLong().coerceIn(3_000L, 30_000L) }
                    if (msg.isNotBlank()) return msg to durationMs
                }
            }
            // Strip wrapping quotes if SSE sent a JSON string literal like "..."
            val unquoted = if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
                runCatching { JSONArray("[$trimmed]").optString(0) }.getOrDefault(trimmed.trim('"'))
            } else {
                trimmed
            }
            return unquoted.take(280) to extractRetryAfterMs(unquoted)
        }

        fun isQuotaErrorMessage(msg: String): Boolean {
            val lower = msg.lowercase()
            return lower.contains("exceeded your zerogpu quota") ||
                lower.contains("zerogpu quota") ||
                lower.contains("gpu quota") ||
                (lower.contains("quota") && !lower.contains("busy") && !lower.contains("queue"))
        }

        fun isRetryableErrorMessage(msg: String): Boolean {
            val lower = msg.lowercase()
            return lower.contains("backend is busy") ||
                lower.contains("server is busy") ||
                lower.contains("wait for your turn") ||
                lower.contains("in the queue") ||
                lower.contains("queue is full") ||
                lower.contains("queue full") ||
                lower.contains("try again") ||
                lower.contains("overloaded") ||
                lower.contains("temporarily unavailable") ||
                lower.contains("too many requests") ||
                lower.contains("rate limit") ||
                lower.contains("worker busy") ||
                lower.contains("no gpu available") ||
                lower.contains("capacity")
        }

        fun isRefFileMissingMessage(msg: String): Boolean {
            val lower = msg.lowercase()
            return (lower.contains("no such file") || lower.contains("file not found") || lower.contains("invalid path")) &&
                (lower.contains("gradio") || lower.contains("tmp") || lower.contains("reference") || lower.contains("audio"))
        }

        private fun extractRetryAfterMs(msg: String): Long? {
            val match = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:s|sec|second|seconds)\\b", RegexOption.IGNORE_CASE).find(msg)
            val sec = match?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: return null
            return (sec * 1000.0).toLong().coerceIn(3_000L, 30_000L)
        }

        fun buildEffectiveControlInstruction(rawControl: String, steadyPaceLock: Boolean): String {
            val clean = rawControl.trim()
            if (!steadyPaceLock) return clean
            if (clean.isBlank()) return STEADY_PACE_CUE
            val lower = clean.lowercase()
            return if (lower.contains("steady") || lower.contains("even pace") || lower.contains("consistent speed")) {
                clean
            } else {
                "$clean, $STEADY_PACE_CUE"
            }
        }

        fun normalizeTextForSteadyPace(rawText: String, steadyPaceLock: Boolean): String {
            var clean = rawText.trim().replace(Regex("\\s+"), " ")
            if (steadyPaceLock) {
                clean = clean
                    .replace(Regex("[.]{3,}"), " ")
                    .replace("…", " ")
                    .replace(Regex("[။]{2,}"), "။")
                    .replace(Regex("[၊]{2,}"), "၊")
                    .replace(Regex("[!?]{2,}"), "")
                    .trim()
            }
            return clean
        }

        fun buildGeneratePayloadV2(request: VoxCpm2Request): String {
            val usePrompt = request.usePromptText && !request.uploadedRefPath.isNullOrBlank() && request.promptText.isNotBlank()
            val refObj = request.uploadedRefPath?.takeIf { it.isNotBlank() }?.let { remotePath ->
                JSONObject().apply {
                    put("path", remotePath)
                    put("meta", JSONObject().put("_type", "gradio.FileData"))
                }
            }
            val effectiveText = normalizeTextForSteadyPace(request.text, request.steadyPaceLock)
            val effectiveControl = buildEffectiveControlInstruction(request.controlInstruction, request.steadyPaceLock)
            return JSONObject().apply {
                put("text_input", effectiveText)
                put("control_instruction", effectiveControl)
                put("reference_wav_path_input", refObj ?: JSONObject.NULL)
                put("use_prompt_text", usePrompt)
                put("prompt_text_input", if (usePrompt) request.promptText.trim() else "")
                put("cfg_value_input", request.cfgValue.coerceIn(1.0f, 3.0f).toDouble())
                put("do_normalize", request.doNormalize)
                put("denoise", request.denoise && !request.uploadedRefPath.isNullOrBlank())
            }.toString()
        }

        fun buildGeneratePayloadV1(request: VoxCpm2Request): String {
            val usePrompt = request.usePromptText && !request.uploadedRefPath.isNullOrBlank() && request.promptText.isNotBlank()
            val refObj = request.uploadedRefPath?.takeIf { it.isNotBlank() }?.let { remotePath ->
                JSONObject().apply {
                    put("path", remotePath)
                    put("meta", JSONObject().put("_type", "gradio.FileData"))
                }
            }
            val effectiveText = normalizeTextForSteadyPace(request.text, request.steadyPaceLock)
            val effectiveControl = buildEffectiveControlInstruction(request.controlInstruction, request.steadyPaceLock)
            val dataArr = JSONArray().apply {
                put(effectiveText)
                put(effectiveControl)
                put(refObj ?: JSONObject.NULL)
                put(usePrompt)
                put(if (usePrompt) request.promptText.trim() else "")
                put(request.cfgValue.coerceIn(1.0f, 3.0f).toDouble())
                put(request.doNormalize)
                put(request.denoise && !request.uploadedRefPath.isNullOrBlank())
            }
            return JSONObject().put("data", dataArr).toString()
        }

        fun parseSseAudioUrl(sseBody: String, rawBaseUrl: String): String {
            val baseUrl = normalizeBaseUrl(rawBaseUrl)
            var currentEvent = ""
            var errorData = ""
            var completeData = ""

            for (rawLine in sseBody.lineSequence()) {
                val line = rawLine.trim()
                when {
                    line.startsWith("event:") -> {
                        currentEvent = line.removePrefix("event:").trim()
                    }
                    line.startsWith("data:") -> {
                        val payload = line.removePrefix("data:").trim()
                        if (currentEvent == "error") {
                            errorData = payload
                        } else if (currentEvent == "complete") {
                            completeData = payload
                        }
                    }
                }
            }

            if (errorData.isNotBlank()) {
                val (cleanError, durationMs) = parseGradioError(errorData)
                val msgToCheck = cleanError.ifBlank { errorData }
                when {
                    isQuotaErrorMessage(msgToCheck) ->
                        error("Hugging Face ZeroGPU quota exceeded. Add your HF Token or set your own VoxCPM2 Space URL.")
                    isRefFileMissingMessage(msgToCheck) ->
                        throw VoxCpm2RefMissingException("Uploaded voice sample expired on server. Re-uploading...")
                    isRetryableErrorMessage(msgToCheck) ->
                        throw VoxCpm2BusyException(
                            msgToCheck.ifBlank { "The backend is busy. Please wait for your turn in the queue and try again." },
                            retryAfterMs = durationMs ?: 10_000L,
                        )
                    else ->
                        error("VoxCPM2 generation error: ${msgToCheck.take(280)}")
                }
            }

            if (completeData.isBlank()) {
                error("VoxCPM2 stream ended without returning audio output.")
            }

            val arr = JSONArray(completeData)
            if (arr.length() == 0) error("VoxCPM2 returned an empty result array.")
            val first = arr.opt(0)
            return when (first) {
                is JSONObject -> {
                    val directUrl = first.optString("url").trim()
                    val path = first.optString("path").trim()
                    when {
                        directUrl.startsWith("http://", ignoreCase = true) ||
                            directUrl.startsWith("https://", ignoreCase = true) -> directUrl
                        directUrl.startsWith("/") -> "$baseUrl$directUrl"
                        path.isNotBlank() -> "$baseUrl/gradio_api/file=$path"
                        else -> error("VoxCPM2 response did not include an audio URL or path.")
                    }
                }
                is String -> {
                    when {
                        first.startsWith("http://", ignoreCase = true) ||
                            first.startsWith("https://", ignoreCase = true) -> first
                        first.startsWith("/") -> "$baseUrl$first"
                        first.isNotBlank() -> "$baseUrl/gradio_api/file=$first"
                        else -> error("VoxCPM2 response string was empty.")
                    }
                }
                else -> error("Unexpected VoxCPM2 audio payload format.")
            }
        }

        fun readAudioDurationMs(audioFile: File): Long {
            if (!audioFile.exists() || audioFile.length() == 0L) return 0L
            runCatching {
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(audioFile.absolutePath)
                    val ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    if (ms != null && ms > 0L) return ms
                } finally {
                    mmr.release()
                }
            }
            // Fallback: parse PCM WAV header (sampleRate @ byte 24, byteRate @ byte 28, data chunk size)
            return runCatching {
                RandomAccessFile(audioFile, "r").use { raf ->
                    if (raf.length() < 44L) return@use 0L
                    raf.seek(28L)
                    val byteRate = Integer.reverseBytes(raf.readInt()).toLong()
                    if (byteRate <= 0L) return@use 0L
                    val dataBytes = (raf.length() - 44L).coerceAtLeast(0L)
                    (dataBytes * 1000L) / byteRate
                }
            }.getOrDefault(0L)
        }

        fun readWavFormat(audioFile: File): Pair<Int, Int> {
            if (!audioFile.exists() || audioFile.length() < 44L) return 24_000 to 1
            return runCatching {
                RandomAccessFile(audioFile, "r").use { raf ->
                    raf.seek(22L)
                    val channels = java.lang.Short.reverseBytes(raf.readShort()).toInt().coerceIn(1, 2)
                    val sampleRate = Integer.reverseBytes(raf.readInt()).takeIf { it in 8_000..96_000 } ?: 24_000
                    sampleRate to channels
                }
            }.getOrDefault(24_000 to 1)
        }
    }
}
