package com.example.tts

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class EdgeTtsVoice(
    val shortName: String,
    val displayName: String,
    val languageLabel: String,
    val genderLabel: String,
) {
    companion object {
        const val DEFAULT_VOICE_ID = "my-MM-NilarNeural"

        val ALL_VOICES = listOf(
            EdgeTtsVoice("my-MM-NilarNeural", "Nilar (နီလာ)", "Burmese (Myanmar)", "Female"),
            EdgeTtsVoice("my-MM-ThihaNeural", "Thiha (သီဟ)", "Burmese (Myanmar)", "Male"),
            EdgeTtsVoice("en-US-AriaNeural", "Aria", "English (US)", "Female"),
            EdgeTtsVoice("en-US-GuyNeural", "Guy", "English (US)", "Male"),
            EdgeTtsVoice("zh-CN-XiaoxiaoNeural", "Xiaoxiao", "Chinese", "Female"),
            EdgeTtsVoice("zh-CN-YunxiNeural", "Yunxi", "Chinese", "Male"),
            EdgeTtsVoice("th-TH-PremwadeeNeural", "Premwadee", "Thai", "Female"),
            EdgeTtsVoice("th-TH-NiwatNeural", "Niwat", "Thai", "Male"),
            EdgeTtsVoice("ko-KR-SunHiNeural", "SunHi", "Korean", "Female"),
            EdgeTtsVoice("ja-JP-NanamiNeural", "Nanami", "Japanese", "Female"),
        )

        fun byId(id: String): EdgeTtsVoice =
            ALL_VOICES.firstOrNull { it.shortName == id } ?: ALL_VOICES.first()
    }
}

data class EdgeTtsRequest(
    val text: String,
    val voiceId: String = EdgeTtsVoice.DEFAULT_VOICE_ID,
    val ratePercent: Int = 0,  // 0% = locked steady 1.0x
    val pitchHz: Int = 0,
    val normalizeLoudness: Boolean = true,
)

class EdgeTtsClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var clockSkewSeconds: Double = 0.0

    @Volatile
    private var preferredProfileIndex: Int = 0

    @Volatile
    var secMsGecV2TokenProvider: ((ticks100ns: Long, trustedClientToken: String) -> String?)? = null

    suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val mp3Bytes = synthesizeMp3Bytes(
                EdgeTtsRequest(
                    text = "မင်္ဂလာပါ",
                    voiceId = EdgeTtsVoice.DEFAULT_VOICE_ID,
                ),
                allowSkewRetry = true,
            )
            if (mp3Bytes.size < 256) {
                error("Connected, but received empty audio from Microsoft Edge TTS.")
            }
            "Connected to Microsoft Edge TTS (Burmese voices ready)"
        }
    }

    suspend fun synthesizeToWav(
        request: EdgeTtsRequest,
        outputWavFile: File,
    ): Long = withContext(Dispatchers.IO) {
        val trimmed = request.text.trim()
        require(trimmed.isNotBlank()) { "Text to synthesize is empty." }

        val mp3Bytes = synthesizeMp3Bytes(request.copy(text = trimmed), allowSkewRetry = true)
        if (mp3Bytes.size < 256) {
            error("Microsoft Edge TTS returned empty audio.")
        }

        val parent = outputWavFile.parentFile ?: outputWavFile.absoluteFile.parentFile
        parent?.mkdirs()
        val tempMp3 = File(parent, "${outputWavFile.name}.edge.mp3")
        val tempWav = File(parent, "${outputWavFile.name}.edge.wav.tmp")
        try {
            tempMp3.writeBytes(mp3Bytes)
            decodeAudioToPcmWav(tempMp3, tempWav)
            if (!tempWav.exists() || tempWav.length() <= 44L) {
                error("Failed to decode Edge TTS MP3 audio to PCM WAV.")
            }
            if (request.normalizeLoudness) {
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

    private suspend fun synthesizeMp3Bytes(
        request: EdgeTtsRequest,
        allowSkewRetry: Boolean,
    ): ByteArray {
        val profiles = HANDSHAKE_PROFILES
        val startIdx = preferredProfileIndex.coerceIn(0, profiles.lastIndex)
        var skewedOnce = false
        var lastError: Throwable? = null
        var sawAuthReject = false

        for (offset in profiles.indices) {
            val idx = (startIdx + offset) % profiles.size
            val profile = profiles[idx]
            var result = runWebSocketOnce(request, profile)
            if (result.isSuccess) {
                preferredProfileIndex = idx
                return result.getOrThrow()
            }

            var err = result.exceptionOrNull()
            if (allowSkewRetry && !skewedOnce && err is ClockSkewException && err.serverDateHeader != null) {
                adjustClockSkew(err.serverDateHeader)
                skewedOnce = true
                result = runWebSocketOnce(request, profile)
                if (result.isSuccess) {
                    preferredProfileIndex = idx
                    return result.getOrThrow()
                }
                err = result.exceptionOrNull()
            }

            lastError = err
            if (err is ClockSkewException || err is EdgeTtsHandshakeRejectedException) {
                sawAuthReject = true
                continue
            }
            // Non-auth network error: retry immediately only via outer caller or propagate
            break
        }

        if (sawAuthReject) {
            throw EdgeTtsHandshakeRejectedException(HTTP_403_EXPLANATION)
        }
        throw lastError ?: IllegalStateException("Microsoft Edge TTS failed.")
    }

    class EdgeTtsHandshakeRejectedException(message: String) : IllegalStateException(message)

    private class ClockSkewException(
        message: String,
        val serverDateHeader: String?,
    ) : IllegalStateException(message)

    private suspend fun runWebSocketOnce(
        request: EdgeTtsRequest,
        profile: EdgeHandshakeProfile,
    ): Result<ByteArray> =
        suspendCancellableCoroutine { cont ->
            val connectionId = UUID.randomUUID().toString().replace("-", "")
            val requestId = UUID.randomUUID().toString().replace("-", "")
            val adjustedUnixSec = (System.currentTimeMillis() / 1000.0) + clockSkewSeconds
            val ticks100ns = computeWindowsTicksRounded300s(adjustedUnixSec)
            val secMsGec = if (profile.isV2) {
                secMsGecV2TokenProvider?.invoke(ticks100ns, TRUSTED_CLIENT_TOKEN)
                    ?: generateSecMsGecFromTicks(ticks100ns)
            } else {
                generateSecMsGecFromTicks(ticks100ns)
            }
            val authParam = if (profile.useApimKeyParam) {
                "Ocp-Apim-Subscription-Key=$TRUSTED_CLIENT_TOKEN"
            } else {
                "TrustedClientToken=$TRUSTED_CLIENT_TOKEN"
            }
            val url = "${profile.wssBaseUrl}?$authParam" +
                "&ConnectionId=$connectionId" +
                "&Sec-MS-GEC=$secMsGec" +
                "&Sec-MS-GEC-Version=${profile.secMsGecVersion}"

            val httpReqBuilder = Request.Builder()
                .url(url)
                .header("Pragma", "no-cache")
                .header("Cache-Control", "no-cache")
                .header("Origin", EDGE_ORIGIN)
                .header("User-Agent", profile.userAgent)
                .header("Accept-Encoding", "gzip, deflate, br")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Cookie", "muid=${generateMuid()};")
            if (profile.isV2) {
                httpReqBuilder
                    .header("Sec-CH-UA", "\"Microsoft Edge\";v=\"${profile.majorVersion}\", \"Chromium\";v=\"${profile.majorVersion}\", \"Not:A-Brand\";v=\"24\"")
                    .header("Sec-CH-UA-Mobile", "?0")
                    .header("Sec-CH-UA-Platform", "\"Windows\"")
            }
            val httpReq = httpReqBuilder.build()

            val audioOut = ByteArrayOutputStream()
            val finished = AtomicBoolean(false)

            val ws = client.newWebSocket(
                httpReq,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        val timestamp = formatEdgeTimestamp()
                        val configMsg = buildSpeechConfigMessage(timestamp)
                        val ssmlMsg = buildSsmlMessage(
                            requestId = requestId,
                            timestamp = timestamp,
                            voiceId = request.voiceId,
                            ratePercent = request.ratePercent,
                            pitchHz = request.pitchHz,
                            text = request.text,
                        )
                        webSocket.send(configMsg)
                        webSocket.send(ssmlMsg)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (text.contains("Path:turn.end")) {
                            if (finished.compareAndSet(false, true)) {
                                webSocket.close(1000, "done")
                                if (cont.isActive) {
                                    cont.resume(Result.success(audioOut.toByteArray()))
                                }
                            }
                        }
                    }

                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        val raw = bytes.toByteArray()
                        val audioChunk = extractBinaryAudioPayload(raw)
                        if (audioChunk.isNotEmpty()) {
                            synchronized(audioOut) {
                                audioOut.write(audioChunk)
                            }
                        }
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, reason)
                        if (finished.compareAndSet(false, true)) {
                            val data = audioOut.toByteArray()
                            if (cont.isActive) {
                                if (data.isNotEmpty()) {
                                    cont.resume(Result.success(data))
                                } else {
                                    cont.resume(Result.failure(IllegalStateException("Edge TTS closed ($code): $reason")))
                                }
                            }
                        }
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        if (finished.compareAndSet(false, true)) {
                            val code = response?.code
                            val dateHeader = response?.header("Date")
                            val ex = when {
                                (code == 403 || code == 401) && !dateHeader.isNullOrBlank() ->
                                    ClockSkewException(HTTP_403_EXPLANATION, dateHeader)
                                code == 403 || code == 401 ->
                                    EdgeTtsHandshakeRejectedException(HTTP_403_EXPLANATION)
                                code != null ->
                                    IllegalStateException("Edge TTS connection failed (HTTP $code): ${t.localizedMessage ?: "forbidden"}")
                                else ->
                                    IllegalStateException("Edge TTS network error: ${t.localizedMessage ?: "connection failed"}")
                            }
                            if (cont.isActive) {
                                cont.resume(Result.failure(ex))
                            }
                        }
                    }
                },
            )

            cont.invokeOnCancellation {
                finished.set(true)
                runCatching { ws.cancel() }
            }
        }

    private fun adjustClockSkew(serverDateHeader: String) {
        val parsedMs = runCatching {
            val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }
            fmt.parse(serverDateHeader)?.time
        }.getOrNull() ?: return
        val localSec = System.currentTimeMillis() / 1000.0
        val serverSec = parsedMs / 1000.0
        clockSkewSeconds = serverSec - localSec
    }

    companion object {
        internal fun decodeAudioToPcmWav(inputAudio: File, outputWav: File) {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(inputAudio.absolutePath)
                var audioTrackIndex = -1
                var inputFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        inputFormat = fmt
                        break
                    }
                }
                if (audioTrackIndex < 0 || inputFormat == null) {
                    error("No audio track found in MP3 response.")
                }
                extractor.selectTrack(audioTrackIndex)
                val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
                var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).takeIf { it > 0 } ?: 24_000
                var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)

                codec = MediaCodec.createDecoderByType(mime).apply {
                    configure(inputFormat, null, null, 0)
                    start()
                }

                var sampleRateFinal = sampleRate
                var channelsFinal = channels
                var totalPcmBytesFinal = 0L
                java.io.BufferedOutputStream(java.io.FileOutputStream(outputWav), 128 * 1024).use { pcmOut ->
                    pcmOut.write(ByteArray(44))

                    val bufferInfo = MediaCodec.BufferInfo()
                    var sawInputEos = false
                    var sawOutputEos = false
                    var totalPcmBytes = 0L
                    var scratch = ByteArray(16 * 1024)

                    while (!sawOutputEos) {
                        if (!sawInputEos) {
                            val inIdx = codec.dequeueInputBuffer(2_000L)
                            if (inIdx >= 0) {
                                val inBuf = codec.getInputBuffer(inIdx)!!
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(
                                        inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    sawInputEos = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }

                        val outIdx = codec.dequeueOutputBuffer(bufferInfo, 2_000L)
                        when {
                            outIdx >= 0 -> {
                                val outBuf = codec.getOutputBuffer(outIdx)
                                val size = bufferInfo.size
                                if (outBuf != null && size > 0) {
                                    outBuf.position(bufferInfo.offset)
                                    outBuf.limit(bufferInfo.offset + size)
                                    if (scratch.size < size) {
                                        scratch = ByteArray(size.coerceAtLeast(scratch.size * 2))
                                    }
                                    outBuf.get(scratch, 0, size)
                                    pcmOut.write(scratch, 0, size)
                                    totalPcmBytes += size
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    sawOutputEos = true
                                }
                            }
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                val outFmt = codec.outputFormat
                                if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).takeIf { it > 0 } ?: sampleRate
                                }
                                if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                                }
                            }
                        }
                    }
                    pcmOut.flush()
                    sampleRateFinal = sampleRate
                    channelsFinal = channels
                    totalPcmBytesFinal = totalPcmBytes
                }

                RandomAccessFile(outputWav, "rw").use { raf ->
                    AudioLoudnessNormalizer.writePcm16WavHeader(
                        raf = raf,
                        sampleRate = sampleRateFinal,
                        channels = channelsFinal,
                        dataBytes = totalPcmBytesFinal.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    )
                }
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
            }
        }

        data class EdgeHandshakeProfile(
            val id: String,
            val wssBaseUrl: String,
            val majorVersion: String,
            val secMsGecVersion: String,
            val isV2: Boolean = false,
            val useApimKeyParam: Boolean = false,
        ) {
            val userAgent: String
                get() = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$majorVersion.0.0.0 Safari/537.36 Edg/$majorVersion.0.0.0"
        }

        const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
        const val CHROMIUM_FULL_VERSION = "143.0.3650.75"
        const val SEC_MS_GEC_VERSION = "1-$CHROMIUM_FULL_VERSION"
        const val WSS_BASE_URL = "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1"
        const val WSS_MS_EDGE_SERVICES_URL = "wss://api.msedgeservices.com/tts/cognitiveservices/websocket/v1"
        const val EDGE_ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold"
        const val EDGE_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0"

        val HANDSHAKE_PROFILES: List<EdgeHandshakeProfile> = listOf(
            EdgeHandshakeProfile(
                id = "bing-v1-143",
                wssBaseUrl = WSS_BASE_URL,
                majorVersion = "143",
                secMsGecVersion = "1-143.0.3650.75",
            ),
            EdgeHandshakeProfile(
                id = "msedge-v1-143",
                wssBaseUrl = WSS_MS_EDGE_SERVICES_URL,
                majorVersion = "143",
                secMsGecVersion = "1-143.0.3650.75",
                useApimKeyParam = true,
            ),
            EdgeHandshakeProfile(
                id = "bing-v2-143",
                wssBaseUrl = WSS_BASE_URL,
                majorVersion = "143",
                secMsGecVersion = "2-143.0.3650.75",
                isV2 = true,
            ),
            EdgeHandshakeProfile(
                id = "msedge-v2-143",
                wssBaseUrl = WSS_MS_EDGE_SERVICES_URL,
                majorVersion = "143",
                secMsGecVersion = "2-143.0.3650.75",
                isV2 = true,
                useApimKeyParam = true,
            ),
            EdgeHandshakeProfile(
                id = "bing-v1-130",
                wssBaseUrl = WSS_BASE_URL,
                majorVersion = "130",
                secMsGecVersion = "1-130.0.2849.68",
            ),
        )

        const val HTTP_403_EXPLANATION =
            "Edge TTS (HTTP 403): Microsoft လုံခြုံရေး (Sec-MS-GEC v1/v2) စနစ်ကို profile အားလုံးဖြင့် စမ်းသပ်ချိတ်ဆက်ပြီးသော်လည်း ပိတ်ထားဆဲဖြစ်ပါသည်။ အသံသွင်းပြီးသား စာကြောင်းများ မပျောက်ဘဲ သိမ်းထားပြီးဖြစ်ပါသည်။ Nara (Offline), Gemini TTS သို့မဟုတ် Phone TTS ကို ပြောင်းသုံးပြီး ဆက်သွင်းနိုင်ပါသည်။"

        private const val WIN_EPOCH_SECONDS = 11644473600L
        private const val TICKS_PER_SECOND = 10_000_000L
        private const val OUTPUT_FORMAT = "audio-24khz-48kbitrate-mono-mp3"

        /**
         * Exact 64-bit integer Windows FILETIME tick calculation rounded down to 5-minute (300s) blocks.
         * Avoids IEEE-754 Double precision loss on 17-digit tick counts.
         */
        fun computeWindowsTicksRounded300s(unixTimeSeconds: Double): Long {
            val winSec = kotlin.math.floor(unixTimeSeconds).toLong() + WIN_EPOCH_SECONDS
            val roundedSec = winSec - Math.floorMod(winSec, 300L)
            return roundedSec * TICKS_PER_SECOND
        }

        /**
         * Computes the Microsoft Edge Read Aloud Sec-MS-GEC token (SHA-256 uppercase hex).
         */
        fun generateSecMsGec(unixTimeSeconds: Double): String {
            return generateSecMsGecFromTicks(computeWindowsTicksRounded300s(unixTimeSeconds))
        }

        fun generateSecMsGecFromTicks(ticks100ns: Long): String {
            val strToHash = "$ticks100ns$TRUSTED_CLIENT_TOKEN"
            val digest = MessageDigest.getInstance("SHA-256").digest(strToHash.toByteArray(Charsets.US_ASCII))
            return digest.joinToString("") { "%02X".format(it) }
        }

        fun generateMuid(): String {
            val bytes = ByteArray(16)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02X".format(it) }
        }

        fun formatEdgeTimestamp(date: Date = Date()): String {
            val fmt = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("UTC")
            return fmt.format(date)
        }

        fun buildSpeechConfigMessage(timestamp: String): String {
            return "X-Timestamp:$timestamp\r\n" +
                "Content-Type:application/json; charset=utf-8\r\n" +
                "Path:speech.config\r\n\r\n" +
                """{"context":{"synthesis":{"audio":{"metadataoptions":{"sentenceBoundaryEnabled":"false","wordBoundaryEnabled":"false"},"outputFormat":"$OUTPUT_FORMAT"}}}}"""
        }

        fun buildSsmlMessage(
            requestId: String,
            timestamp: String,
            voiceId: String,
            ratePercent: Int,
            pitchHz: Int,
            text: String,
        ): String {
            val escapedText = escapeXml(text)
            val safeRate = ratePercent.coerceIn(-50, 100)
            val rateStr = if (safeRate >= 0) "+$safeRate%" else "$safeRate%"
            val safePitch = pitchHz.coerceIn(-30, 30)
            val pitchStr = if (safePitch >= 0) "+${safePitch}Hz" else "${safePitch}Hz"
            val langTag = voiceId.split('-').take(2).takeIf { it.size == 2 }?.joinToString("-") ?: "my-MM"
            val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$langTag'>" +
                "<voice name='$voiceId'>" +
                "<prosody pitch='$pitchStr' rate='$rateStr' volume='+0%'>$escapedText</prosody>" +
                "</voice></speak>"
            return "X-RequestId:$requestId\r\n" +
                "Content-Type:application/ssml+xml\r\n" +
                "X-Timestamp:${timestamp}Z\r\n" +
                "Path:ssml\r\n\r\n$ssml"
        }

        fun escapeXml(text: String): String = text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

        /**
         * Edge TTS binary frames start with a 2-byte big-endian header length,
         * followed by ASCII headers containing "Path:audio", then raw MP3 bytes.
         */
        fun extractBinaryAudioPayload(frame: ByteArray): ByteArray {
            if (frame.size < 2) return ByteArray(0)
            val headerLen = ByteBuffer.wrap(frame, 0, 2).order(ByteOrder.BIG_ENDIAN).short.toInt() and 0xFFFF
            val bodyStart = 2 + headerLen
            if (bodyStart >= frame.size) return ByteArray(0)
            val headerStr = String(frame, 2, headerLen, Charsets.US_ASCII)
            val isAudio = headerStr.lineSequence().any { it.trim() == "Path:audio" }
            if (!isAudio) return ByteArray(0)
            return frame.copyOfRange(bodyStart, frame.size)
        }
    }
}
