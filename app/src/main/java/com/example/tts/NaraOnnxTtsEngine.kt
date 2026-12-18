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
 * Supports:
 * - Long text chunking at Burmese/English sentence & clause boundaries
 * - Burmese & Arabic numeral normalization
 * - Schema-aware `encoder.onnx` & `decoder.onnx` execution across INT64/INT32/FLOAT/FLOAT16 tensors
 * - Duration-to-frame expansion + 24 kHz Mono 16-bit PCM WAV output
 */
class NaraOnnxTtsEngine(private val downloader: NaraModelDownloader) {

    companion object {
        const val SAMPLE_RATE_HZ = 24_000
        private const val CHANNELS = 1
        private const val BITS_PER_SAMPLE = 16
        private const val MAX_CHUNK_CHARS = 140
        private const val INTER_CHUNK_SILENCE_SAMPLES = 2400 // 100ms at 24 kHz
    }

    private data class VoiceMetadata(
        val symbolToId: Map<String, Long>,
        val maxSymbolLen: Int,
        val styles: List<FloatArray>,
        val lengthBins: List<Float>,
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

        val metadata = parseVoiceMetadata(voiceJsonFile.readText())
        val env = OrtEnvironment.getEnvironment()
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val encoder = env.createSession(encoderFile.absolutePath, opts)
        val decoder = env.createSession(decoderFile.absolutePath, opts)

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
     * Long text is split into safe chunks and seamlessly stitched with natural pauses.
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
        val normalized = normalizeNumbers(clean)
        val chunks = splitIntoChunks(normalized, MAX_CHUNK_CHARS)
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

        val totalSamples = allSamples.sumOf { it.size }
        if (totalSamples == 0) {
            error("Model produced empty audio for text chunk.")
        }

        val merged = FloatArray(totalSamples)
        var offset = 0
        for (arr in allSamples) {
            arr.copyInto(merged, offset)
            offset += arr.size
        }

        normalizePeak(merged)
        outputWavFile.parentFile?.mkdirs()
        write24kMonoWav(merged, outputWavFile)

        ((totalSamples.toLong() * 1000L) / SAMPLE_RATE_HZ).coerceAtLeast(200L)
    }

    private fun synthesizeChunk(
        session: LoadedVoiceSession,
        chunkText: String,
        speed: Float,
    ): FloatArray {
        val tokens = tokenizeText(chunkText, session.metadata)
        if (tokens.size <= 2) return FloatArray(0)

        val styleVector = pickStyleVector(session.metadata, tokens.size)
        val tLen = tokens.size

        val encInputs = mutableMapOf<String, OnnxTensor>()
        var encoderHasSpeedInput = false
        val encInputInfo = session.encoder.inputInfo

        try {
            for ((name, nodeInfo) in encInputInfo) {
                val ti = nodeInfo.info as? TensorInfo
                val shape = ti?.shape ?: longArrayOf()
                val jType = ti?.type ?: OnnxJavaType.FLOAT

                when {
                    name.contains("speed", ignoreCase = true) ||
                        ((jType == OnnxJavaType.FLOAT || jType == OnnxJavaType.FLOAT16 || jType == OnnxJavaType.DOUBLE) &&
                            (shape.isEmpty() || shape.contentEquals(longArrayOf(1L)))) -> {
                        encoderHasSpeedInput = true
                        val resolvedShape = if (shape.isEmpty()) longArrayOf() else longArrayOf(1L)
                        encInputs[name] = createFloatTypedTensor(
                            env = session.env,
                            values = floatArrayOf(speed),
                            shape = resolvedShape,
                            type = jType,
                        )
                    }

                    name.contains("style", ignoreCase = true) ||
                        name.contains("ref", ignoreCase = true) ||
                        name.equals("s", ignoreCase = true) ||
                        jType == OnnxJavaType.FLOAT ||
                        jType == OnnxJavaType.FLOAT16 ||
                        jType == OnnxJavaType.DOUBLE -> {
                        val targetDim = shape.lastOrNull()?.toInt()?.takeIf { it > 0 } ?: styleVector.size
                        val vec = fitVector(styleVector, targetDim)
                        val resolvedShape = when (shape.size) {
                            1 -> longArrayOf(targetDim.toLong())
                            else -> longArrayOf(1L, targetDim.toLong())
                        }
                        encInputs[name] = createFloatTypedTensor(
                            env = session.env,
                            values = vec,
                            shape = resolvedShape,
                            type = jType,
                        )
                    }

                    name.contains("len", ignoreCase = true) ||
                        shape.isEmpty() ||
                        shape.contentEquals(longArrayOf(1L)) -> {
                        val resolvedShape = if (shape.isEmpty()) longArrayOf() else longArrayOf(1L)
                        encInputs[name] = createIntTypedTensor(
                            env = session.env,
                            values = longArrayOf(tLen.toLong()),
                            shape = resolvedShape,
                            type = jType,
                        )
                    }

                    name.contains("mask", ignoreCase = true) -> {
                        val ones = LongArray(tLen) { 1L }
                        val resolvedShape = if (shape.size == 1) longArrayOf(tLen.toLong()) else longArrayOf(1L, tLen.toLong())
                        encInputs[name] = createIntTypedTensor(
                            env = session.env,
                            values = ones,
                            shape = resolvedShape,
                            type = jType,
                        )
                    }

                    else -> {
                        val resolvedShape = if (shape.size == 1) longArrayOf(tLen.toLong()) else longArrayOf(1L, tLen.toLong())
                        encInputs[name] = createIntTypedTensor(
                            env = session.env,
                            values = tokens,
                            shape = resolvedShape,
                            type = jType,
                        )
                    }
                }
            }

            var durationsRaw: FloatArray? = null
            val encoderFeatures = mutableListOf<EncoderFeature>()

            session.encoder.run(encInputs).use { encResult ->
                for ((outName, onnxValue) in encResult) {
                    val tensor = onnxValue as? OnnxTensor ?: continue
                    val shape = tensor.info.shape
                    val arr = readTensorAsFloatArray(tensor)

                    val isDuration = outName.contains("dur", ignoreCase = true) ||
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
                    } else if (shape.size == 2 && arr.size >= tLen) {
                        val d0 = shape[0].toInt()
                        val d1 = shape[1].toInt()
                        val dim = if (d0 == tLen) d1 else d0
                        val data = if (d0 == tLen && d1 > 1) transposeTimeToChannelFirst(arr, tLen = d0, dim = d1) else arr
                        encoderFeatures.add(EncoderFeature(name = outName, dim = dim, channelFirstData = data))
                    }
                }
            }

            if (encoderFeatures.isEmpty()) {
                error("Encoder did not produce feature tensors for decoder.")
            }

            val durations = durationsRaw ?: FloatArray(tLen) { 2f }
            val effectiveSpeed = if (encoderHasSpeedInput) 1.0f else speed
            val frameCounts = IntArray(tLen) { i ->
                val d = durations.getOrElse(i) { 1f } / effectiveSpeed
                d.roundToInt().coerceIn(1, 80)
            }
            val totalFrames = frameCounts.sum().coerceAtLeast(1)

            // Match decoder inputs using decoder.inputInfo
            val decInputs = mutableMapOf<String, OnnxTensor>()
            val usedFeatures = mutableSetOf<Int>()

            try {
                for ((inName, nodeInfo) in session.decoder.inputInfo) {
                    val ti = nodeInfo.info as? TensorInfo
                    val shape = ti?.shape ?: longArrayOf()
                    val jType = ti?.type ?: OnnxJavaType.FLOAT

                    when {
                        inName.contains("speed", ignoreCase = true) ||
                            shape.isEmpty() ||
                            shape.contentEquals(longArrayOf(1L)) -> {
                            val resolvedShape = if (shape.isEmpty()) longArrayOf() else longArrayOf(1L)
                            decInputs[inName] = createFloatTypedTensor(
                                env = session.env,
                                values = floatArrayOf(speed),
                                shape = resolvedShape,
                                type = jType,
                            )
                        }

                        inName.contains("style", ignoreCase = true) ||
                            inName.contains("ref", ignoreCase = true) ||
                            inName.equals("s", ignoreCase = true) ||
                            (shape.size == 2 && shape[1] > 0L && shape[1] != tLen.toLong()) ||
                            (shape.size == 1 && shape[0] > 0L && shape[0] != tLen.toLong()) -> {
                            val targetDim = shape.lastOrNull()?.toInt()?.takeIf { it > 0 } ?: styleVector.size
                            val vec = fitVector(styleVector, targetDim)
                            val resolvedShape = if (shape.size == 1) longArrayOf(targetDim.toLong()) else longArrayOf(1L, targetDim.toLong())
                            decInputs[inName] = createFloatTypedTensor(
                                env = session.env,
                                values = vec,
                                shape = resolvedShape,
                                type = jType,
                            )
                        }

                        inName.contains("dur", ignoreCase = true) -> {
                            val resolvedShape = if (shape.size == 1) longArrayOf(tLen.toLong()) else longArrayOf(1L, tLen.toLong())
                            if (jType == OnnxJavaType.INT64 || jType == OnnxJavaType.INT32) {
                                decInputs[inName] = createIntTypedTensor(
                                    env = session.env,
                                    values = LongArray(tLen) { frameCounts[it].toLong() },
                                    shape = resolvedShape,
                                    type = jType,
                                )
                            } else {
                                decInputs[inName] = createFloatTypedTensor(
                                    env = session.env,
                                    values = FloatArray(tLen) { frameCounts[it].toFloat() },
                                    shape = resolvedShape,
                                    type = jType,
                                )
                            }
                        }

                        else -> {
                            val featIdx = pickBestFeatureIndex(inName, shape, encoderFeatures, usedFeatures)
                            usedFeatures.add(featIdx)
                            val feat = encoderFeatures[featIdx]

                            val expandedChannelFirst = expandAlongFrames(
                                src = feat.channelFirstData,
                                dim = feat.dim,
                                tLen = tLen,
                                frameCounts = frameCounts,
                                totalFrames = totalFrames,
                            )

                            if (shape.size == 2) {
                                val resolvedShape = longArrayOf(1L, totalFrames.toLong())
                                decInputs[inName] = createFloatTypedTensor(
                                    env = session.env,
                                    values = expandedChannelFirst.copyOfRange(0, totalFrames.coerceAtMost(expandedChannelFirst.size)),
                                    shape = resolvedShape,
                                    type = jType,
                                )
                            } else {
                                val expectsTimeFirst = shape.size == 3 && shape[2] == feat.dim.toLong() && shape[1] != feat.dim.toLong()
                                val payload = if (expectsTimeFirst) {
                                    transposeChannelToTimeFirst(expandedChannelFirst, dim = feat.dim, frames = totalFrames)
                                } else {
                                    expandedChannelFirst
                                }
                                val resolvedShape = if (expectsTimeFirst) {
                                    longArrayOf(1L, totalFrames.toLong(), feat.dim.toLong())
                                } else {
                                    longArrayOf(1L, feat.dim.toLong(), totalFrames.toLong())
                                }
                                decInputs[inName] = createFloatTypedTensor(
                                    env = session.env,
                                    values = payload,
                                    shape = resolvedShape,
                                    type = jType,
                                )
                            }
                        }
                    }
                }

                session.decoder.run(decInputs).use { decResult ->
                    var bestAudio: FloatArray? = null
                    for ((outName, onnxValue) in decResult) {
                        val tensor = onnxValue as? OnnxTensor ?: continue
                        val arr = readTensorAsFloatArray(tensor)
                        if (outName.contains("audio", ignoreCase = true) ||
                            outName.contains("wav", ignoreCase = true) ||
                            outName.contains("pcm", ignoreCase = true)
                        ) {
                            return arr
                        }
                        if (bestAudio == null || arr.size > bestAudio.size) {
                            bestAudio = arr
                        }
                    }
                    return bestAudio ?: error("Decoder produced no output audio tensor.")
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
        // 1. Name match (prosody / d_en / d vs text / t_en / asr)
        val wantProsody = inputName.contains("prosody", ignoreCase = true) ||
            inputName.startsWith("d", ignoreCase = true)
        val wantText = inputName.contains("text", ignoreCase = true) ||
            inputName.contains("asr", ignoreCase = true) ||
            inputName.startsWith("t", ignoreCase = true)

        features.forEachIndexed { idx, feat ->
            val nameLower = feat.name.lowercase()
            if (wantProsody && (nameLower.contains("prosody") || nameLower.startsWith("d"))) return idx
            if (wantText && (nameLower.contains("text") || nameLower.contains("asr") || nameLower.startsWith("t"))) return idx
        }

        // 2. Shape channel-dim match
        val targetDims = inputShape.filter { it > 1L }.map { it.toInt() }
        if (targetDims.isNotEmpty()) {
            features.forEachIndexed { idx, feat ->
                if (feat.dim in targetDims) return idx
            }
        }

        // 3. First unused feature
        val unused = features.indices.firstOrNull { it !in used }
        return unused ?: 0
    }

    private fun readTensorAsFloatArray(tensor: OnnxTensor): FloatArray {
        return when (tensor.info.type) {
            OnnxJavaType.FLOAT -> {
                val fb: FloatBuffer? = tensor.floatBuffer
                if (fb != null) {
                    FloatArray(fb.remaining()).also { fb.get(it) }
                } else {
                    flattenAnyToFloatArray(tensor.value)
                }
            }
            OnnxJavaType.INT64 -> {
                val lb: LongBuffer? = tensor.longBuffer
                if (lb != null) {
                    FloatArray(lb.remaining()) { lb.get().toFloat() }
                } else {
                    flattenAnyToFloatArray(tensor.value)
                }
            }
            OnnxJavaType.INT32 -> {
                val ib: IntBuffer? = tensor.intBuffer
                if (ib != null) {
                    FloatArray(ib.remaining()) { ib.get().toFloat() }
                } else {
                    flattenAnyToFloatArray(tensor.value)
                }
            }
            OnnxJavaType.FLOAT16 -> {
                val sb: ShortBuffer? = tensor.shortBuffer
                if (sb != null) {
                    FloatArray(sb.remaining()) { float16ToFloat32(sb.get()) }
                } else {
                    flattenAnyToFloatArray(tensor.value)
                }
            }
            OnnxJavaType.DOUBLE -> {
                val db = tensor.doubleBuffer
                if (db != null) {
                    FloatArray(db.remaining()) { db.get().toFloat() }
                } else {
                    flattenAnyToFloatArray(tensor.value)
                }
            }
            OnnxJavaType.INT16 -> {
                val sb: ShortBuffer? = tensor.shortBuffer
                if (sb != null) {
                    FloatArray(sb.remaining()) { sb.get().toFloat() }
                } else {
                    flattenAnyToFloatArray(tensor.value)
                }
            }
            OnnxJavaType.INT8, OnnxJavaType.UINT8 -> {
                val bb = tensor.byteBuffer
                if (bb != null) {
                    val isUnsigned = tensor.info.type == OnnxJavaType.UINT8
                    FloatArray(bb.remaining()) {
                        val b = bb.get()
                        if (isUnsigned) (b.toInt() and 0xFF).toFloat() else b.toFloat()
                    }
                } else {
                    flattenAnyToFloatArray(tensor.value)
                }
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
                is ByteArray -> v.forEach { out.add(it.toFloat()) }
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
    ): OnnxTensor {
        return when (type) {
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
    }

    private fun createIntTypedTensor(
        env: OrtEnvironment,
        values: LongArray,
        shape: LongArray,
        type: OnnxJavaType,
    ): OnnxTensor {
        return when (type) {
            OnnxJavaType.INT32 -> {
                val ints = IntArray(values.size) { values[it].toInt() }
                OnnxTensor.createTensor(env, IntBuffer.wrap(ints), shape)
            }
            else -> OnnxTensor.createTensor(env, LongBuffer.wrap(values), shape)
        }
    }

    private fun fitVector(src: FloatArray, targetDim: Int): FloatArray {
        if (src.size == targetDim) return src
        val out = FloatArray(targetDim)
        val count = minOf(src.size, targetDim)
        src.copyInto(out, 0, 0, count)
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
        for (c in 0 until dim) {
            val srcRowOffset = c * tLen
            var outIdx = c * totalFrames
            for (t in 0 until tLen) {
                val valAtT = src.getOrElse(srcRowOffset + t) { 0f }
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
        for (t in 0 until tLen) {
            for (c in 0 until dim) {
                out[c * tLen + t] = src.getOrElse(t * dim + c) { 0f }
            }
        }
        return out
    }

    private fun transposeChannelToTimeFirst(src: FloatArray, dim: Int, frames: Int): FloatArray {
        val out = FloatArray(frames * dim)
        for (c in 0 until dim) {
            for (f in 0 until frames) {
                out[f * dim + c] = src.getOrElse(c * frames + f) { 0f }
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

        val symbolMap = mutableMapOf<String, Long>()
        val symNode = json.opt("symbols") ?: json.opt("vocab") ?: json.opt("tokens") ?: json.opt("symbol_to_id")
        when (symNode) {
            is JSONArray -> {
                for (i in 0 until symNode.length()) {
                    symbolMap[symNode.getString(i)] = i.toLong()
                }
            }
            is JSONObject -> {
                val keys = symNode.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    symbolMap[k] = symNode.optLong(k, 0L)
                }
            }
        }

        val styles = mutableListOf<FloatArray>()
        val styleNode = json.opt("style") ?: json.opt("styles") ?: json.opt("style_vectors")
        extractStyleVectors(styleNode, styles)
        if (styles.isEmpty()) {
            styles.add(FloatArray(256))
        }

        val lengthBins = mutableListOf<Float>()
        val binsNode = json.optJSONArray("length_bin")
            ?: json.optJSONArray("length_bins")
            ?: json.optJSONArray("bin_centers")
            ?: json.optJSONArray("bins")
        if (binsNode != null) {
            for (i in 0 until binsNode.length()) {
                lengthBins.add(binsNode.optDouble(i, 0.0).toFloat())
            }
        }

        val maxLen = symbolMap.keys.maxOfOrNull { it.length }?.coerceIn(1, 6) ?: 1
        return VoiceMetadata(symbolMap, maxLen, styles, lengthBins)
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
                // Handle 3D nested style tensors like [N, 1, 256]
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
        if (metadata.styles.size == 1 || metadata.lengthBins.isEmpty()) {
            return metadata.styles.first()
        }
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        val count = minOf(metadata.styles.size, metadata.lengthBins.size)
        for (i in 0 until count) {
            val dist = abs(metadata.lengthBins[i] - tokenLength.toFloat())
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
            }
        }
        return metadata.styles[bestIdx]
    }

    private fun tokenizeText(text: String, metadata: VoiceMetadata): LongArray {
        val symbolToId = metadata.symbolToId
        val ids = mutableListOf<Long>()
        val padId = symbolToId["<pad>"] ?: symbolToId["_"] ?: 0L
        val spaceId = symbolToId[" "] ?: padId

        ids.add(padId)
        var i = 0
        while (i < text.length) {
            var matchedId: Long? = null
            var matchedLen = 1
            val maxTry = minOf(metadata.maxSymbolLen, text.length - i)
            for (len in maxTry downTo 1) {
                val sub = text.substring(i, i + len)
                val exact = symbolToId[sub] ?: symbolToId[sub.lowercase()]
                if (exact != null) {
                    matchedId = exact
                    matchedLen = len
                    break
                }
            }
            if (matchedId != null) {
                ids.add(matchedId)
            } else if (text[i].isWhitespace()) {
                ids.add(spaceId)
            }
            i += matchedLen
        }
        ids.add(padId)
        return ids.toLongArray()
    }

    fun splitIntoChunks(text: String, maxChars: Int = MAX_CHUNK_CHARS): List<String> {
        val sentences = text.split(Regex("(?<=[။.!?\\n])\\s*"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        for (sentence in sentences) {
            if (sentence.length > maxChars) {
                if (current.isNotEmpty()) {
                    chunks.add(current.toString().trim())
                    current.clear()
                }
                val clauses = sentence.split(Regex("(?<=[၊,;:])\\s*|(?<=\\s)"))
                val sub = StringBuilder()
                for (part in clauses) {
                    if (sub.length + part.length + 1 > maxChars && sub.isNotEmpty()) {
                        chunks.add(sub.toString().trim())
                        sub.clear()
                    }
                    if (part.length > maxChars) {
                        part.chunked(maxChars).forEach { chunks.add(it) }
                    } else {
                        if (sub.isNotEmpty()) sub.append(' ')
                        sub.append(part)
                    }
                }
                if (sub.isNotEmpty()) chunks.add(sub.toString().trim())
            } else {
                if (current.length + sentence.length + 1 > maxChars && current.isNotEmpty()) {
                    chunks.add(current.toString().trim())
                    current.clear()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(sentence)
            }
        }
        if (current.isNotEmpty()) {
            chunks.add(current.toString().trim())
        }
        return chunks
    }

    private fun normalizeNumbers(input: String): String {
        val burmeseToAscii = mapOf(
            '၀' to '0', '၁' to '1', '၂' to '2', '၃' to '3', '၄' to '4',
            '၅' to '5', '၆' to '6', '၇' to '7', '၈' to '8', '၉' to '9'
        )
        val asciiNormalized = buildString {
            for (c in input) {
                append(burmeseToAscii[c] ?: c)
            }
        }
        return Regex("\\d+").replace(asciiNormalized) { match ->
            val num = match.value.toLongOrNull() ?: return@replace match.value
            numberToBurmeseWords(num)
        }
    }

    private fun numberToBurmeseWords(n: Long): String {
        if (n == 0L) return "သုည"
        if (n > 99_999_999L) return n.toString()
        val digits = arrayOf("", "တစ်", "နှစ်", "သုံး", "လေး", "ငါး", "ခြောက်", "ခုနစ်", "ရှစ်", "ကိုး")
        val sb = StringBuilder()
        var rem = n

        val units = listOf(100_000L to "သိန်း", 10_000L to "သောင်း", 1_000L to "ထောင်", 100L to "ရာ", 10L to "ဆယ်")
        for ((unitVal, unitName) in units) {
            if (rem >= unitVal) {
                val q = (rem / unitVal).toInt().coerceIn(1, 9)
                sb.append(digits[q]).append(unitName)
                rem %= unitVal
            }
        }
        if (rem in 1..9) {
            sb.append(digits[rem.toInt()])
        }
        return sb.toString()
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
            putShort(1) // PCM
            putShort(CHANNELS.toShort())
            putInt(SAMPLE_RATE_HZ)
            putInt(byteRate)
            putShort((CHANNELS * 2).toShort())
            putShort(BITS_PER_SAMPLE.toShort())
            put("data".toByteArray())
            putInt(dataBytes)
        }.array()

        val pcmBuffer = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in samples) {
            val clamped = sample.coerceIn(-1f, 1f)
            pcmBuffer.putShort((clamped * 32767f).toInt().toShort())
        }

        FileOutputStream(outFile).use { out ->
            out.write(header)
            out.write(pcmBuffer.array())
            out.flush()
        }
    }
}
