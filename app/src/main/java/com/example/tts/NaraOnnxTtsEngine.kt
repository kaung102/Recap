package com.example.tts

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.nio.ShortBuffer
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Local CPU Kokoro-based TTS engine powered by ONNX Runtime (Nara Mini v1, 24 kHz Mono).
 *
 * Uses the authentic Nara Mini v1 pipeline matching `YeeNyunn/nara-mini-v1/synthesize.py`:
 * 1. Burmese/Arabic number verbalization + common name map + Burmese G2P (`NaraBurmeseG2p`)
 * 2. Character-by-character lookup against `voice.json["vocab"]` (178 phoneme symbols)
 * 3. Length-bucketed style selection against `voice.json["centers"]` and `voice.json["styles"]`
 * 4. `encoder.onnx` (`tokens: int64[1, L+2]`, `style: float32[1, 256]`) -> `durations`, `prosody`, `text`
 * 5. Frame expansion along axis 2 -> `decoder.onnx` (`prosody`, `text`, `style`) -> 24 kHz Mono WAV
 */
class NaraOnnxTtsEngine(private val downloader: NaraModelDownloader) {

    companion object {
        const val SAMPLE_RATE_HZ = 24_000
        private const val CHANNELS = 1
        private const val BITS_PER_SAMPLE = 16
        private const val MAX_CHUNK_CHARS = 180
        private const val MAX_PHONEME_TOKENS = 508
        private const val MAX_TOTAL_FRAMES = 20_000
        private const val INTER_CHUNK_SILENCE_SAMPLES = 4_800 // 200ms at 24 kHz
    }

    private val g2p = NaraBurmeseG2p { assetPath -> downloader.openAsset(assetPath) }

    private data class VoiceMetadata(
        val vocab: Map<Char, Long>,
        val styles: List<FloatArray>,
        val centers: List<Float>,
    )

    private data class LoadedVoiceSession(
        val voiceId: String,
        val env: OrtEnvironment,
        val encoder: OrtSession,
        val decoder: OrtSession,
        val metadata: VoiceMetadata,
    ) : AutoCloseable {
        override fun close() {
            runCatching { encoder.close() }
            runCatching { decoder.close() }
        }
    }

    private data class EncoderFeature(
        val name: String,
        val dim: Int,
        val channelFirstData: FloatArray, // [dim, tLen]
    )

    private var cachedSession: LoadedVoiceSession? = null

    @Synchronized
    private fun getOrLoadSession(voiceId: String): LoadedVoiceSession {
        cachedSession?.let {
            if (it.voiceId == voiceId) return it
            it.close()
            cachedSession = null
        }

        val dir = downloader.voiceDir(voiceId)
        val voiceJsonFile = File(dir, "voice.json")
        val encoderFile = File(dir, "encoder.onnx")
        val decoderFile = File(dir, "decoder.onnx")
        if (!voiceJsonFile.exists() || !encoderFile.exists() || !decoderFile.exists()) {
            error("Voice pack '$voiceId' is not downloaded yet. Tap Download ONNX Pack first.")
        }

        val metadata = parseVoiceMetadata(voiceJsonFile.readText(Charsets.UTF_8))
        val env = OrtEnvironment.getEnvironment()
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        val (encoder, decoder) = OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(threads)
            opts.setInterOpNumThreads(1)
            opts.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            opts.setMemoryPatternOptimization(true)
            opts.setCPUArenaAllocator(true)
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            val enc = env.createSession(encoderFile.absolutePath, opts)
            val dec = env.createSession(decoderFile.absolutePath, opts)
            enc to dec
        }

        return LoadedVoiceSession(voiceId, env, encoder, decoder, metadata).also {
            cachedSession = it
        }
    }

    @Synchronized
    fun release() {
        cachedSession?.close()
        cachedSession = null
    }

    /**
     * Synthesizes arbitrary-length Myanmar/English text into a 24 kHz Mono WAV file on local CPU.
     * Long text is split on Burmese sentence/clause boundaries and stitched with natural pauses.
     */
    suspend fun synthesizeToWav(
        text: String,
        voiceId: String,
        speed: Float,
        outputWavFile: File,
        onChunkProgress: (chunkIndex: Int, totalChunks: Int) -> Unit = { _, _ -> },
    ): Long = withContext(Dispatchers.Default) {
        val clean = text.trim()
        if (clean.isEmpty()) error("Cannot synthesize empty text.")

        val session = getOrLoadSession(voiceId)
        val chunks = g2p.splitSpeech(clean, MAX_CHUNK_CHARS)
        val allSamples = mutableListOf<FloatArray>()

        chunks.forEachIndexed { idx, chunk ->
            currentCoroutineContext().ensureActive()
            onChunkProgress(idx + 1, chunks.size)
            val pcm = synthesizeChunk(session, chunk, speed.coerceIn(0.6f, 1.6f))
            if (pcm.isNotEmpty()) {
                allSamples.add(pcm)
                if (idx < chunks.lastIndex) {
                    allSamples.add(FloatArray(INTER_CHUNK_SILENCE_SAMPLES))
                }
            }
        }

        val finalSamples = if (allSamples.isEmpty()) {
            // Segment contained only punctuation/unpronounceable symbols; avoid aborting a whole batch
            FloatArray(SAMPLE_RATE_HZ / 3)
        } else {
            val total = allSamples.sumOf { it.size }
            FloatArray(total).also { merged ->
                var offset = 0
                for (arr in allSamples) {
                    arr.copyInto(merged, offset)
                    offset += arr.size
                }
            }
        }

        normalizePeak(finalSamples)
        outputWavFile.parentFile?.mkdirs()
        write24kMonoWav(finalSamples, outputWavFile)

        ((finalSamples.size.toLong() * 1000L) / SAMPLE_RATE_HZ).coerceAtLeast(200L)
    }

    private fun synthesizeChunk(
        session: LoadedVoiceSession,
        chunkText: String,
        speed: Float,
    ): FloatArray {
        val phonemeStr = g2p.textToPhonemes(chunkText)
        if (phonemeStr.isBlank()) return FloatArray(0)

        val rawTokenIds = ArrayList<Long>(phonemeStr.length)
        for (ch in phonemeStr) {
            val id = session.metadata.vocab[ch]
            if (id != null) rawTokenIds.add(id)
        }
        if (rawTokenIds.isEmpty()) return FloatArray(0)

        // Respect Kokoro 512 context window (2 padding tokens + max 508 phoneme tokens)
        val tokenSlices = if (rawTokenIds.size <= MAX_PHONEME_TOKENS) {
            listOf(rawTokenIds)
        } else {
            rawTokenIds.chunked(MAX_PHONEME_TOKENS)
        }

        val sliceOutputs = ArrayList<FloatArray>(tokenSlices.size)
        for (slice in tokenSlices) {
            val pcm = runEncoderDecoder(session, slice, speed)
            if (pcm.isNotEmpty()) {
                sliceOutputs.add(pcm)
            }
        }
        if (sliceOutputs.isEmpty()) return FloatArray(0)
        if (sliceOutputs.size == 1) return sliceOutputs[0]

        val total = sliceOutputs.sumOf { it.size }
        return FloatArray(total).also { out ->
            var off = 0
            for (s in sliceOutputs) {
                s.copyInto(out, off)
                off += s.size
            }
        }
    }

    private fun runEncoderDecoder(
        session: LoadedVoiceSession,
        coreTokens: List<Long>,
        speed: Float,
    ): FloatArray {
        // Match `synthesize.py`: style index uses len(tokens) BEFORE wrapping with leading/trailing 0
        val styleVector = pickStyleVector(session.metadata, coreTokens.size)
        val paddedTokens = LongArray(coreTokens.size + 2)
        for (i in coreTokens.indices) {
            paddedTokens[i + 1] = coreTokens[i]
        }
        val tLen = paddedTokens.size

        val encInputs = mutableMapOf<String, OnnxTensor>()
        var encoderHasSpeedInput = false

        try {
            for ((name, nodeInfo) in session.encoder.inputInfo) {
                val ti = nodeInfo.info as? TensorInfo
                val shape = ti?.shape ?: longArrayOf()
                val jType = ti?.type ?: OnnxJavaType.FLOAT

                when {
                    name.equals("tokens", ignoreCase = true) ||
                        name.contains("token", ignoreCase = true) ||
                        name.contains("input_ids", ignoreCase = true) -> {
                        val resolvedShape = if (shape.size == 1) longArrayOf(tLen.toLong()) else longArrayOf(1L, tLen.toLong())
                        encInputs[name] = createIntTypedTensor(session.env, paddedTokens, resolvedShape, jType)
                    }

                    name.contains("speed", ignoreCase = true) -> {
                        encoderHasSpeedInput = true
                        val resolvedShape = if (shape.isEmpty()) longArrayOf() else longArrayOf(1L)
                        encInputs[name] = createFloatTypedTensor(session.env, floatArrayOf(speed), resolvedShape, jType)
                    }

                    name.contains("style", ignoreCase = true) ||
                        name.contains("ref", ignoreCase = true) ||
                        name.equals("s", ignoreCase = true) ||
                        jType == OnnxJavaType.FLOAT ||
                        jType == OnnxJavaType.FLOAT16 ||
                        jType == OnnxJavaType.DOUBLE -> {
                        val targetDim = shape.lastOrNull()?.toInt()?.takeIf { it > 0 } ?: styleVector.size
                        val vec = fitVector(styleVector, targetDim)
                        val resolvedShape = if (shape.size == 1) longArrayOf(targetDim.toLong()) else longArrayOf(1L, targetDim.toLong())
                        encInputs[name] = createFloatTypedTensor(session.env, vec, resolvedShape, jType)
                    }

                    else -> {
                        val resolvedShape = if (shape.size == 1) longArrayOf(tLen.toLong()) else longArrayOf(1L, tLen.toLong())
                        encInputs[name] = createIntTypedTensor(session.env, paddedTokens, resolvedShape, jType)
                    }
                }
            }

            var durationsRaw: FloatArray? = null
            val encoderFeatures = mutableListOf<EncoderFeature>()

            val requestedOutputs = session.encoder.outputNames.toSet()
            session.encoder.run(encInputs, requestedOutputs).use { encResult ->
                for ((outName, onnxValue) in encResult) {
                    val tensor = onnxValue as? OnnxTensor ?: continue
                    val shape = tensor.info.shape
                    val arr = readTensorAsFloatArray(tensor)

                    val isDuration = outName.equals("durations", ignoreCase = true) ||
                        outName.contains("dur", ignoreCase = true) ||
                        shape.size <= 1 ||
                        (shape.size == 2 && (shape[0] == 1L && shape[1] == tLen.toLong() || shape[0] == tLen.toLong() && shape[1] == 1L)) ||
                        (arr.size == tLen && shape.none { it >= 64L })

                    if (isDuration && durationsRaw == null) {
                        durationsRaw = arr
                    } else if (shape.size == 3) {
                        val d1 = shape[1].toInt()
                        val d2 = shape[2].toInt()
                        val isTimeFirst = (d1 == tLen && d2 != tLen) || (d2 >= 128 && d1 < 128)
                        if (isTimeFirst) {
                            encoderFeatures.add(
                                EncoderFeature(
                                    name = outName,
                                    dim = d2,
                                    channelFirstData = transposeTimeToChannelFirst(arr, tLen = d1, dim = d2),
                                )
                            )
                        } else {
                            encoderFeatures.add(
                                EncoderFeature(
                                    name = outName,
                                    dim = d1,
                                    channelFirstData = arr,
                                )
                            )
                        }
                    }
                }
            }

            if (encoderFeatures.isEmpty()) {
                return FloatArray(0)
            }

            val durations = durationsRaw ?: return FloatArray(0)
            val effectiveSpeed = if (encoderHasSpeedInput) 1.0f else speed
            val rawCounts = IntArray(tLen) { i ->
                val rawD = durations.getOrElse(i) { 1f }
                val safeD = if (rawD.isFinite() && rawD > 0f) rawD else 1f
                if (abs(effectiveSpeed - 1.0f) < 0.01f) {
                    safeD.roundToInt().coerceAtLeast(1)
                } else {
                    (safeD / effectiveSpeed).roundToInt().coerceIn(1, 100)
                }
            }
            var totalFrames = rawCounts.sum().coerceAtLeast(1)
            val frameCounts = if (totalFrames > MAX_TOTAL_FRAMES) {
                val scale = MAX_TOTAL_FRAMES.toFloat() / totalFrames.toFloat()
                IntArray(tLen) { i -> (rawCounts[i] * scale).roundToInt().coerceAtLeast(1) }.also {
                    totalFrames = it.sum().coerceAtLeast(1)
                }
            } else {
                rawCounts
            }

            val decInputs = mutableMapOf<String, OnnxTensor>()
            val usedFeatures = mutableSetOf<Int>()

            try {
                for ((inName, nodeInfo) in session.decoder.inputInfo) {
                    val ti = nodeInfo.info as? TensorInfo
                    val shape = ti?.shape ?: longArrayOf()
                    val jType = ti?.type ?: OnnxJavaType.FLOAT

                    when {
                        inName.equals("style", ignoreCase = true) ||
                            inName.contains("style", ignoreCase = true) ||
                            inName.contains("ref", ignoreCase = true) ||
                            inName.equals("s", ignoreCase = true) -> {
                            val targetDim = shape.lastOrNull()?.toInt()?.takeIf { it > 0 } ?: styleVector.size
                            val vec = fitVector(styleVector, targetDim)
                            val resolvedShape = if (shape.size == 1) longArrayOf(targetDim.toLong()) else longArrayOf(1L, targetDim.toLong())
                            decInputs[inName] = createFloatTypedTensor(session.env, vec, resolvedShape, jType)
                        }

                        inName.contains("speed", ignoreCase = true) -> {
                            val resolvedShape = if (shape.isEmpty()) longArrayOf() else longArrayOf(1L)
                            decInputs[inName] = createFloatTypedTensor(session.env, floatArrayOf(speed), resolvedShape, jType)
                        }

                        else -> {
                            val featIdx = pickBestFeatureIndex(inName, shape, encoderFeatures, usedFeatures)
                            usedFeatures.add(featIdx)
                            val feat = encoderFeatures[featIdx]
                            val expanded = expandAlongFrames(
                                src = feat.channelFirstData,
                                dim = feat.dim,
                                tLen = tLen,
                                frameCounts = frameCounts,
                                totalFrames = totalFrames,
                            )
                            val resolvedShape = longArrayOf(1L, feat.dim.toLong(), totalFrames.toLong())
                            decInputs[inName] = createFloatTypedTensor(session.env, expanded, resolvedShape, jType)
                        }
                    }
                }

                session.decoder.run(decInputs).use { decResult ->
                    val outTensor = decResult.firstOrNull()?.value as? OnnxTensor ?: return FloatArray(0)
                    val audio = readTensorAsFloatArray(outTensor)
                    if (audio.size < 2400 || audio.any { !it.isFinite() }) {
                        // Sanitize rare NaN/Inf samples instead of crashing
                        if (audio.size < 1200) return FloatArray(0)
                        for (i in audio.indices) {
                            if (!audio[i].isFinite()) audio[i] = 0f
                        }
                    }
                    return audio
                }
            } finally {
                decInputs.values.distinct().forEach { runCatching { it.close() } }
            }
        } finally {
            encInputs.values.distinct().forEach { runCatching { it.close() } }
        }
    }

    private fun pickBestFeatureIndex(
        inputName: String,
        inputShape: LongArray,
        features: List<EncoderFeature>,
        used: Set<Int>,
    ): Int {
        // Exact match first ("prosody" -> "prosody", "text" -> "text")
        features.forEachIndexed { idx, feat ->
            if (feat.name.equals(inputName, ignoreCase = true)) return idx
        }
        val wantProsody = inputName.contains("prosody", ignoreCase = true) || inputName.startsWith("d", ignoreCase = true)
        val wantText = inputName.contains("text", ignoreCase = true) || inputName.startsWith("t", ignoreCase = true)
        features.forEachIndexed { idx, feat ->
            val n = feat.name.lowercase()
            if (wantProsody && (n.contains("prosody") || n.startsWith("d"))) return idx
            if (wantText && (n.contains("text") || n.startsWith("t"))) return idx
        }
        val targetDims = inputShape.filter { it > 1L }.map { it.toInt() }
        if (targetDims.isNotEmpty()) {
            features.forEachIndexed { idx, feat ->
                if (feat.dim in targetDims) return idx
            }
        }
        return features.indices.firstOrNull { it !in used } ?: 0
    }

    private fun readTensorAsFloatArray(tensor: OnnxTensor): FloatArray {
        return when (tensor.info.type) {
            OnnxJavaType.FLOAT -> {
                val fb: FloatBuffer? = tensor.floatBuffer
                if (fb != null) FloatArray(fb.remaining()).also { fb.get(it) }
                else flattenAnyToFloatArray(tensor.value)
            }
            OnnxJavaType.INT64 -> {
                val lb: LongBuffer? = tensor.longBuffer
                if (lb != null) FloatArray(lb.remaining()) { lb.get().toFloat() }
                else flattenAnyToFloatArray(tensor.value)
            }
            OnnxJavaType.INT32 -> {
                val ib: IntBuffer? = tensor.intBuffer
                if (ib != null) FloatArray(ib.remaining()) { ib.get().toFloat() }
                else flattenAnyToFloatArray(tensor.value)
            }
            OnnxJavaType.FLOAT16 -> {
                val sb: ShortBuffer? = tensor.shortBuffer
                if (sb != null) FloatArray(sb.remaining()) { float16ToFloat32(sb.get()) }
                else flattenAnyToFloatArray(tensor.value)
            }
            OnnxJavaType.DOUBLE -> {
                val db = tensor.doubleBuffer
                if (db != null) FloatArray(db.remaining()) { db.get().toFloat() }
                else flattenAnyToFloatArray(tensor.value)
            }
            else -> flattenAnyToFloatArray(tensor.value)
        }
    }

    private fun flattenAnyToFloatArray(value: Any?): FloatArray {
        if (value == null) return FloatArray(0)
        val out = ArrayList<Float>()
        fun walk(v: Any?) {
            when (v) {
                null -> Unit
                is FloatArray -> v.forEach { out.add(it) }
                is LongArray -> v.forEach { out.add(it.toFloat()) }
                is IntArray -> v.forEach { out.add(it.toFloat()) }
                is ShortArray -> v.forEach { out.add(it.toFloat()) }
                is DoubleArray -> v.forEach { out.add(it.toFloat()) }
                is Array<*> -> v.forEach { walk(it) }
                is Number -> out.add(v.toFloat())
            }
        }
        walk(value)
        return out.toFloatArray()
    }

    private fun createFloatTypedTensor(
        env: OrtEnvironment,
        values: FloatArray,
        shape: LongArray,
        type: OnnxJavaType,
    ): OnnxTensor = when (type) {
        OnnxJavaType.FLOAT16 -> {
            val shorts = ShortArray(values.size) { float32ToFloat16(values[it]) }
            OnnxTensor.createTensor(env, ShortBuffer.wrap(shorts), shape, OnnxJavaType.FLOAT16)
        }
        OnnxJavaType.DOUBLE -> {
            val doubles = DoubleArray(values.size) { values[it].toDouble() }
            OnnxTensor.createTensor(env, java.nio.DoubleBuffer.wrap(doubles), shape)
        }
        else -> OnnxTensor.createTensor(env, FloatBuffer.wrap(values), shape)
    }

    private fun createIntTypedTensor(
        env: OrtEnvironment,
        values: LongArray,
        shape: LongArray,
        type: OnnxJavaType,
    ): OnnxTensor = when (type) {
        OnnxJavaType.INT32 -> {
            val ints = IntArray(values.size) { values[it].toInt() }
            OnnxTensor.createTensor(env, IntBuffer.wrap(ints), shape)
        }
        else -> OnnxTensor.createTensor(env, LongBuffer.wrap(values), shape)
    }

    private fun fitVector(src: FloatArray, targetDim: Int): FloatArray {
        if (src.size == targetDim) return src
        val out = FloatArray(targetDim)
        src.copyInto(out, 0, 0, minOf(src.size, targetDim))
        return out
    }

    private fun expandAlongFrames(
        src: FloatArray,
        dim: Int,
        tLen: Int,
        frameCounts: IntArray,
        totalFrames: Int,
    ): FloatArray {
        val out = FloatArray(dim * totalFrames)
        val srcSize = src.size
        for (c in 0 until dim) {
            val srcRowOffset = c * tLen
            var outIdx = c * totalFrames
            for (t in 0 until tLen) {
                val srcIdx = srcRowOffset + t
                val valAtT = if (srcIdx < srcSize) src[srcIdx] else 0f
                val repeat = frameCounts[t]
                for (r in 0 until repeat) {
                    out[outIdx++] = valAtT
                }
            }
        }
        return out
    }

    private fun transposeTimeToChannelFirst(src: FloatArray, tLen: Int, dim: Int): FloatArray {
        val out = FloatArray(dim * tLen)
        val srcSize = src.size
        for (t in 0 until tLen) {
            val tBase = t * dim
            for (c in 0 until dim) {
                val srcIdx = tBase + c
                out[c * tLen + t] = if (srcIdx < srcSize) src[srcIdx] else 0f
            }
        }
        return out
    }

    private fun float16ToFloat32(bits: Short): Float {
        val h = bits.toInt() and 0xFFFF
        val sign = (h and 0x8000) shl 16
        val exp = (h ushr 10) and 0x1F
        val mant = h and 0x03FF
        val intBits = when (exp) {
            0 -> {
                if (mant == 0) sign
                else {
                    var m = mant
                    var e = -1
                    while ((m and 0x0400) == 0) {
                        m = m shl 1
                        e--
                    }
                    m = m and 0x03FF
                    sign or ((127 - 15 + 1 + e) shl 23) or (m shl 13)
                }
            }
            31 -> sign or 0x7F800000 or (mant shl 13)
            else -> sign or ((exp + (127 - 15)) shl 23) or (mant shl 13)
        }
        return java.lang.Float.intBitsToFloat(intBits)
    }

    private fun float32ToFloat16(value: Float): Short {
        val bits = java.lang.Float.floatToIntBits(value)
        val sign = (bits ushr 16) and 0x8000
        var valBits = (bits and 0x7FFFFFFF) + 0x1000
        if (valBits >= 0x47800000) {
            return if ((bits and 0x7FFFFFFF) >= 0x47800000) {
                if (valBits < 0x7F800000) (sign or 0x7C00).toShort()
                else (sign or 0x7C00 or ((bits and 0x007FFFFF) ushr 13)).toShort()
            } else {
                (sign or 0x7BFF).toShort()
            }
        }
        if (valBits >= 0x38800000) {
            return (sign or ((valBits - 0x38000000) ushr 13)).toShort()
        }
        if (valBits < 0x33000000) return sign.toShort()
        valBits = (bits and 0x7FFFFFFF) ushr 23
        return (sign or (((bits and 0x7FFFFF) or 0x800000) + (0x800000 ushr (valBits - 102)) ushr (126 - valBits))).toShort()
    }

    private fun parseVoiceMetadata(rawJson: String): VoiceMetadata {
        val json = JSONObject(rawJson)

        val vocab = HashMap<Char, Long>()
        val vocabNode = json.optJSONObject("vocab") ?: json.optJSONObject("symbol_to_id")
        if (vocabNode != null) {
            val keys = vocabNode.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k.length == 1) {
                    vocab[k[0]] = vocabNode.optLong(k, 0L)
                }
            }
        } else {
            val symArr = json.optJSONArray("symbols")
            if (symArr != null) {
                for (i in 0 until symArr.length()) {
                    val s = symArr.optString(i)
                    if (s.length == 1) vocab[s[0]] = i.toLong()
                }
            }
        }

        val styles = mutableListOf<FloatArray>()
        val styleNode = json.opt("styles") ?: json.opt("style") ?: json.opt("style_vectors")
        extractStyleVectors(styleNode, styles)
        if (styles.isEmpty()) styles.add(FloatArray(256))

        // Nara Mini v1 `voice.json` uses `"centers"` (not `"length_bins"`)
        val centers = mutableListOf<Float>()
        val binsNode = json.optJSONArray("centers")
            ?: json.optJSONArray("length_bin")
            ?: json.optJSONArray("length_bins")
            ?: json.optJSONArray("bin_centers")
            ?: json.optJSONArray("bins")
        if (binsNode != null) {
            for (i in 0 until binsNode.length()) {
                centers.add(binsNode.optDouble(i, 0.0).toFloat())
            }
        }

        return VoiceMetadata(vocab, styles, centers)
    }

    private fun extractStyleVectors(node: Any?, out: MutableList<FloatArray>) {
        if (node !is JSONArray || node.length() == 0) return
        val first = node.opt(0)
        if (first is Number) {
            out.add(FloatArray(node.length()) { j -> node.optDouble(j, 0.0).toFloat() })
        } else if (first is JSONArray) {
            val second = first.opt(0)
            if (second is Number) {
                for (i in 0 until node.length()) {
                    val vecArr = node.optJSONArray(i) ?: continue
                    out.add(FloatArray(vecArr.length()) { j -> vecArr.optDouble(j, 0.0).toFloat() })
                }
            } else {
                for (i in 0 until node.length()) {
                    val flat = mutableListOf<Float>()
                    flattenJsonNumbers(node.opt(i), flat)
                    if (flat.isNotEmpty()) out.add(flat.toFloatArray())
                }
            }
        }
    }

    private fun flattenJsonNumbers(node: Any?, out: MutableList<Float>) {
        when (node) {
            is Number -> out.add(node.toFloat())
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    flattenJsonNumbers(node.opt(i), out)
                }
            }
        }
    }

    private fun pickStyleVector(metadata: VoiceMetadata, tokenLength: Int): FloatArray {
        if (metadata.styles.size == 1 || metadata.centers.isEmpty()) {
            return metadata.styles.first()
        }
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        val count = minOf(metadata.styles.size, metadata.centers.size)
        for (i in 0 until count) {
            val dist = abs(metadata.centers[i] - tokenLength.toFloat())
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
            }
        }
        return metadata.styles[bestIdx]
    }

    private fun normalizePeak(samples: FloatArray) {
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        if (peak > 0.96f) {
            val gain = 0.95f / peak
            for (i in samples.indices) {
                samples[i] *= gain
            }
        }
    }

    private fun write24kMonoWav(samples: FloatArray, outFile: File) {
        val dataBytes = samples.size * 2
        val byteRate = SAMPLE_RATE_HZ * CHANNELS * (BITS_PER_SAMPLE / 8)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataBytes)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(CHANNELS.toShort())
            putInt(SAMPLE_RATE_HZ)
            putInt(byteRate)
            putShort((CHANNELS * 2).toShort())
            putShort(BITS_PER_SAMPLE.toShort())
            put("data".toByteArray())
            putInt(dataBytes)
        }.array()

        val pcmBytes = ByteArray(dataBytes)
        var pos = 0
        for (i in samples.indices) {
            val s = samples[i]
            val clamped = when {
                s > 1f -> 1f
                s < -1f -> -1f
                else -> s
            }
            val sample16 = (clamped * 32767f).toInt()
            pcmBytes[pos++] = (sample16 and 0xFF).toByte()
            pcmBytes[pos++] = ((sample16 ushr 8) and 0xFF).toByte()
        }

        FileOutputStream(outFile).use { out ->
            out.write(header)
            out.write(pcmBytes)
            out.flush()
        }
    }
}
