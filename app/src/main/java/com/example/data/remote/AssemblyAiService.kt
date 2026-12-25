package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.TimeUnit

data class TranscribedSegment(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

class AssemblyAiService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    suspend fun verifyApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val clean = apiKey.trim()
        if (clean.isBlank()) return@withContext Result.failure(IllegalArgumentException("API key is empty."))

        runCatching {
            val request = Request.Builder()
                .url("https://api.assemblyai.com/v2/transcript?limit=1")
                .header("Authorization", clean)
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                when (response.code) {
                    in 200..299 -> "AssemblyAI key verified"
                    401 -> error("Invalid AssemblyAI API key (401 Unauthorized).")
                    else -> error("AssemblyAI returned HTTP ${response.code}")
                }
            }
        }
    }

    suspend fun uploadAudio(
        apiKey: String,
        audioFile: File,
        isCancelled: java.util.concurrent.atomic.AtomicBoolean = java.util.concurrent.atomic.AtomicBoolean(false),
        onActiveCall: (okhttp3.Call?) -> Unit = {},
        onProgress: (Int) -> Unit = {},
    ): String = withContext(Dispatchers.IO) {
        val totalBytes = audioFile.length().coerceAtLeast(1L)
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = totalBytes

            override fun writeTo(sink: BufferedSink) {
                val buf = ByteArray(256 * 1024)
                var uploaded = 0L
                var lastPct = -1
                FileInputStream(audioFile).use { input ->
                    while (true) {
                        if (isCancelled.get()) {
                            throw kotlinx.coroutines.CancellationException("Upload cancelled.")
                        }
                        val read = input.read(buf)
                        if (read <= 0) break
                        sink.write(buf, 0, read)
                        uploaded += read
                        val pct = ((uploaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
            }
        }

        val request = Request.Builder()
            .url("https://api.assemblyai.com/v2/upload")
            .header("Authorization", apiKey.trim())
            .post(body)
            .build()

        val call = client.newCall(request)
        onActiveCall(call)
        try {
            call.execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errMsg = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                    error("အသံဖိုင် Upload မအောင်မြင်ပါ (${response.code}): ${errMsg.orEmpty().ifBlank { raw }}")
                }
                JSONObject(raw).getString("upload_url")
            }
        } finally {
            onActiveCall(null)
        }
    }

    suspend fun transcribeAudio(
        apiKey: String,
        uploadUrl: String,
        sourceLanguage: String,
        betterMode: Boolean,
        isCancelled: java.util.concurrent.atomic.AtomicBoolean = java.util.concurrent.atomic.AtomicBoolean(false),
        onActiveCall: (okhttp3.Call?) -> Unit = {},
        onStatusUpdate: (String) -> Unit,
    ): List<TranscribedSegment> = withContext(Dispatchers.IO) {
        val candidateModels: List<List<String>?> = if (betterMode) {
            listOf(
                listOf("universal-3-5-pro", "universal-2"),
                listOf("universal-2"),
                null,
            )
        } else {
            listOf(
                listOf("universal-2"),
                listOf("universal-3-5-pro", "universal-2"),
                null,
            )
        }

        var createdTranscriptId: String? = null
        var lastError: String? = null
        var forceAutoDetect = false
        for (models in candidateModels) {
            if (isCancelled.get()) throw kotlinx.coroutines.CancellationException("Transcription cancelled.")
            currentCoroutineContext().ensureActive()
            val payload = JSONObject().apply {
                put("audio_url", uploadUrl)
                put("punctuate", true)
                put("format_text", true)
                if (models != null) {
                    put("speech_models", JSONArray(models))
                }
                if (forceAutoDetect || sourceLanguage == "auto" || sourceLanguage.isBlank()) {
                    put("language_detection", true)
                } else {
                    put("language_code", sourceLanguage)
                }
            }

            val createRequest = Request.Builder()
                .url("https://api.assemblyai.com/v2/transcript")
                .header("Authorization", apiKey.trim())
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val createCall = client.newCall(createRequest)
            onActiveCall(createCall)
            try {
                createCall.execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        createdTranscriptId = JSONObject(raw).getString("id")
                    } else {
                        val errMsg = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                        val cleanErr = errMsg.orEmpty().ifBlank { raw }
                        lastError = "စာသားဖော်ခြင်း စတင်မရပါ (${response.code}): $cleanErr"
                        val isUnsupportedLang = response.code == 400 &&
                            (cleanErr.contains("language", ignoreCase = true) && !forceAutoDetect)
                        val isModelIssue = response.code == 400 && cleanErr.contains("model", ignoreCase = true)
                        if (isUnsupportedLang) {
                            forceAutoDetect = true
                        } else if (!isModelIssue) {
                            error(lastError!!)
                        }
                    }
                }
            } finally {
                onActiveCall(null)
            }
            if (createdTranscriptId != null) break
        }
        val transcriptId = createdTranscriptId ?: error(lastError ?: "Transcription start failed.")

        // Adaptive fast polling until completed
        var completedJson: JSONObject? = null
        var pollCount = 0
        while (true) {
            if (isCancelled.get()) throw kotlinx.coroutines.CancellationException("Transcription cancelled.")
            currentCoroutineContext().ensureActive()
            val pollReq = Request.Builder()
                .url("https://api.assemblyai.com/v2/transcript/$transcriptId")
                .header("Authorization", apiKey.trim())
                .get()
                .build()

            val pollCall = client.newCall(pollReq)
            onActiveCall(pollCall)
            val json = try {
                pollCall.execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        error("Polling transcript failed (${response.code}): $raw")
                    }
                    JSONObject(raw)
                }
            } finally {
                onActiveCall(null)
            }

            when (val status = json.optString("status")) {
                "completed" -> {
                    completedJson = json
                    break
                }
                "error" -> {
                    error("AssemblyAI transcription error: ${json.optString("error", "Unknown error")}")
                }
                else -> {
                    pollCount++
                    onStatusUpdate("AssemblyAI status: $status")
                    val waitMs = when {
                        pollCount <= 5 -> 1_000L
                        pollCount <= 15 -> 1_500L
                        else -> 2_200L
                    }
                    delay(waitMs)
                }
            }
        }

        if (isCancelled.get()) throw kotlinx.coroutines.CancellationException("Transcription cancelled.")
        onStatusUpdate("Fetching timestamped sentences...")
        val sentences = fetchSentences(apiKey.trim(), transcriptId, onActiveCall)
        if (sentences.isNotEmpty()) {
            return@withContext mergeShortSegments(sentences)
        }

        // Fallback: build segments from words array in completed transcript response
        val words = completedJson?.optJSONArray("words")
        if (words != null && words.length() > 0) {
            return@withContext buildSegmentsFromWords(words)
        }

        val fallbackText = completedJson?.optString("text").orEmpty().trim()
        val audioDurationSec = completedJson?.optDouble("audio_duration", 10.0) ?: 10.0
        if (fallbackText.isNotBlank()) {
            listOf(
                TranscribedSegment(
                    startMs = 0L,
                    endMs = (audioDurationSec * 1000.0).toLong().coerceAtLeast(2000L),
                    text = fallbackText,
                )
            )
        } else {
            emptyList()
        }
    }

    private fun fetchSentences(
        apiKey: String,
        transcriptId: String,
        onActiveCall: (okhttp3.Call?) -> Unit = {},
    ): List<TranscribedSegment> {
        val req = Request.Builder()
            .url("https://api.assemblyai.com/v2/transcript/$transcriptId/sentences")
            .header("Authorization", apiKey)
            .get()
            .build()

        val call = client.newCall(req)
        onActiveCall(call)
        return try {
            runCatching {
                call.execute().use { response ->
                    if (!response.isSuccessful) return emptyList()
                    val raw = response.body?.string().orEmpty()
                    val arr = JSONObject(raw).optJSONArray("sentences") ?: return emptyList()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            val text = obj.optString("text").trim()
                            val start = obj.optLong("start", 0L)
                            val end = obj.optLong("end", start + 1500L)
                            if (text.isNotBlank()) {
                                add(TranscribedSegment(startMs = start, endMs = end.coerceAtLeast(start + 500L), text = text))
                            }
                        }
                    }
                }
            }.getOrDefault(emptyList())
        } finally {
            onActiveCall(null)
        }
    }

    private fun buildSegmentsFromWords(words: JSONArray): List<TranscribedSegment> {
        val result = mutableListOf<TranscribedSegment>()
        val buf = StringBuilder()
        var segStart = 0L
        var segEnd = 0L

        for (i in 0 until words.length()) {
            val w = words.getJSONObject(i)
            val wordText = w.optString("text").trim()
            val start = w.optLong("start", 0L)
            val end = w.optLong("end", start + 300L)
            if (wordText.isBlank()) continue

            if (buf.isEmpty()) {
                segStart = start
            } else if (!wordText.matches(Regex("^[\\p{Punct}]+$"))) {
                // Add space between Latin words; keep CJK compact
                val lastChar = buf.last()
                val firstChar = wordText.first()
                if (lastChar.code < 0x2E80 && firstChar.code < 0x2E80) {
                    buf.append(' ')
                }
            }
            buf.append(wordText)
            segEnd = end

            val endsSentence = wordText.endsWith("。") || wordText.endsWith(".") ||
                wordText.endsWith("!") || wordText.endsWith("?") ||
                wordText.endsWith("！") || wordText.endsWith("？")
            val tooLong = (segEnd - segStart) >= 8500L || buf.length >= 65

            if (endsSentence || tooLong) {
                result.add(TranscribedSegment(segStart, segEnd.coerceAtLeast(segStart + 500L), buf.toString().trim()))
                buf.clear()
            }
        }
        if (buf.isNotEmpty()) {
            result.add(TranscribedSegment(segStart, segEnd.coerceAtLeast(segStart + 500L), buf.toString().trim()))
        }
        return mergeShortSegments(result)
    }

    /**
     * Merges ultra-short utterances (< 1.2s and < 12 chars) into natural recap cue blocks.
     */
    private fun mergeShortSegments(raw: List<TranscribedSegment>): List<TranscribedSegment> {
        if (raw.size <= 1) return raw
        val merged = mutableListOf<TranscribedSegment>()
        var current = raw.first()

        for (i in 1 until raw.size) {
            val next = raw[i]
            val gap = next.startMs - current.endMs
            val currentDuration = current.endMs - current.startMs
            val shouldMerge = gap in 0..700L && currentDuration < 1800L && current.text.length < 18 &&
                (next.endMs - current.startMs) <= 9500L

            current = if (shouldMerge) {
                TranscribedSegment(
                    startMs = current.startMs,
                    endMs = next.endMs,
                    text = "${current.text} ${next.text}".trim()
                )
            } else {
                merged.add(current)
                next
            }
        }
        merged.add(current)
        return merged
    }
}
