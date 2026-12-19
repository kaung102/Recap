package com.example.tts

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Normalizes 16-bit PCM WAV voiceover clips to a uniform perceived loudness
 * so sequential lines from neural TTS / voice cloning do not jump loud/quiet.
 *
 * Uses RMS loudness targeting (-16 dBFS) with soft-knee limiting (-1 dBFS)
 * and short 10 ms edge fades to avoid clicks at segment joins.
 */
object AudioLoudnessNormalizer {

    const val TARGET_RMS_DBFS = -16.0
    const val MAX_PEAK_LINEAR = 0.891f // ~ -1.0 dBFS
    const val MAX_GAIN_LINEAR = 8.0f   // +18 dB safety cap so near-silent clips aren't blown up with noise
    const val MIN_RMS_FLOOR = 0.004f   // Below ~ -48 dBFS treated as silence (skip gain boost)
    const val FADE_MS = 10

    data class WavHeaderInfo(
        val audioFormat: Int,
        val channels: Int,
        val sampleRate: Int,
        val bitsPerSample: Int,
        val dataOffset: Long,
        val dataSize: Int,
    )

    /**
     * Normalizes [inputWav] in-place (if [outputWav] == [inputWav]) or writes normalized audio
     * to [outputWav]. Returns true if PCM normalization succeeded, false if format was unsupported.
     */
    fun normalizeWav(
        inputWav: File,
        outputWav: File = inputWav,
        targetRmsDbfs: Double = TARGET_RMS_DBFS,
    ): Boolean {
        if (!inputWav.exists() || inputWav.length() < 44L) return false
        return runCatching {
            val bytes = inputWav.readBytes()
            val header = parsePcm16Header(bytes) ?: return@runCatching false
            if (header.audioFormat != 1 || header.bitsPerSample != 16 || header.channels !in 1..2) {
                return@runCatching false
            }

            val startByte = header.dataOffset.toInt()
            val availableBytes = min(header.dataSize, bytes.size - startByte)
            val sampleCount = availableBytes / 2
            if (sampleCount <= 0) return@runCatching false

            val samples = FloatArray(sampleCount)
            val buf = ByteBuffer.wrap(bytes, startByte, sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
            var sumSq = 0.0
            var activeCount = 0
            val activeGate = 0.006f // Ignore pure silence frames when measuring speaking loudness
            for (i in 0 until sampleCount) {
                val s = buf.short.toFloat() / 32768f
                samples[i] = s
                if (abs(s) >= activeGate) {
                    sumSq += (s * s).toDouble()
                    activeCount++
                }
            }

            val measuredCount = if (activeCount >= header.sampleRate / 20) activeCount else sampleCount
            val rms = if (measuredCount > 0) sqrt(sumSq / measuredCount).toFloat() else 0f
            val targetRms = 10.0.pow(targetRmsDbfs / 20.0).toFloat()
            val gain = if (rms >= MIN_RMS_FLOOR) {
                (targetRms / rms).coerceIn(0.25f, MAX_GAIN_LINEAR)
            } else {
                1.0f
            }

            val fadeFrames = ((header.sampleRate * FADE_MS) / 1000).coerceAtLeast(1)
            val totalFrames = sampleCount / header.channels
            val outSamples = ByteArray(sampleCount * 2)
            val outBuf = ByteBuffer.wrap(outSamples).order(ByteOrder.LITTLE_ENDIAN)

            for (i in 0 until sampleCount) {
                val frameIdx = i / header.channels
                val fadeEnv = when {
                    totalFrames <= fadeFrames * 2 -> 1.0f
                    frameIdx < fadeFrames -> frameIdx.toFloat() / fadeFrames.toFloat()
                    frameIdx >= totalFrames - fadeFrames ->
                        (totalFrames - 1 - frameIdx).toFloat().coerceAtLeast(0f) / fadeFrames.toFloat()
                    else -> 1.0f
                }

                val scaled = samples[i] * gain * fadeEnv
                val limited = softLimit(scaled, MAX_PEAK_LINEAR)
                val pcm16 = (limited * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                outBuf.putShort(pcm16)
            }

            val headerBytes = bytes.copyOfRange(0, startByte)
            // Keep RIFF/data size consistent if file had trailing metadata bytes
            if (headerBytes.size >= 44 && startByte == 44) {
                ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putInt(4, 36 + outSamples.size)
                    putInt(40, outSamples.size)
                }
            }

            val tmpFile = File(outputWav.parentFile ?: outputWav.absoluteFile.parentFile, "${outputWav.name}.norm.tmp")
            tmpFile.parentFile?.mkdirs()
            tmpFile.outputStream().use { fos ->
                fos.write(headerBytes)
                fos.write(outSamples)
            }
            if (outputWav.exists() && outputWav.absolutePath != tmpFile.absolutePath) {
                outputWav.delete()
            }
            if (!tmpFile.renameTo(outputWav)) {
                tmpFile.copyTo(outputWav, overwrite = true)
                tmpFile.delete()
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Measures active RMS loudness in dBFS (for diagnostics and unit testing).
     */
    fun measureRmsDbfs(wavFile: File): Double {
        if (!wavFile.exists() || wavFile.length() < 44L) return -96.0
        val bytes = wavFile.readBytes()
        val header = parsePcm16Header(bytes) ?: return -96.0
        val startByte = header.dataOffset.toInt()
        val sampleCount = min(header.dataSize, bytes.size - startByte) / 2
        if (sampleCount <= 0) return -96.0

        val buf = ByteBuffer.wrap(bytes, startByte, sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        var sumSq = 0.0
        for (i in 0 until sampleCount) {
            val s = buf.short.toDouble() / 32768.0
            sumSq += s * s
        }
        val rms = sqrt(sumSq / sampleCount)
        return if (rms <= 1e-6) -96.0 else 20.0 * kotlin.math.log10(rms)
    }

    internal fun softLimit(sample: Float, ceiling: Float): Float {
        val threshold = ceiling * 0.78f
        val mag = abs(sample)
        if (mag <= threshold) return sample
        val sign = if (sample >= 0f) 1f else -1f
        val excess = (mag - threshold) / (ceiling - threshold).coerceAtLeast(0.01f)
        val compressed = threshold + (ceiling - threshold) * tanh(excess.toDouble()).toFloat()
        return sign * compressed.coerceAtMost(ceiling)
    }

    private fun parsePcm16Header(bytes: ByteArray): WavHeaderInfo? {
        if (bytes.size < 44) return null
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val wave = String(bytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") return null

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var audioFormat = 0
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1L
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4).coerceAtLeast(0)
            val payloadStart = offset + 8
            if (chunkId == "fmt " && payloadStart + 16 <= bytes.size) {
                audioFormat = buf.getShort(payloadStart).toInt() and 0xFFFF
                channels = buf.getShort(payloadStart + 2).toInt() and 0xFFFF
                sampleRate = buf.getInt(payloadStart + 4)
                bitsPerSample = buf.getShort(payloadStart + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOffset = payloadStart.toLong()
                dataSize = if (chunkSize > 0) chunkSize else (bytes.size - payloadStart)
                break
            }
            val paddedSize = chunkSize + (chunkSize and 1)
            if (paddedSize <= 0 && chunkId != "data") break
            offset = payloadStart + paddedSize
        }

        if (dataOffset < 0L || sampleRate <= 0 || channels <= 0) return null
        return WavHeaderInfo(
            audioFormat = audioFormat,
            channels = channels,
            sampleRate = sampleRate,
            bitsPerSample = bitsPerSample,
            dataOffset = dataOffset,
            dataSize = dataSize,
        )
    }

    /**
     * Fast helper to rewrite a WAV file header's sample rate/channels sizes without scanning samples.
     */
    fun writePcm16WavHeader(raf: RandomAccessFile, sampleRate: Int, channels: Int, dataBytes: Int) {
        val byteRate = sampleRate * channels * 2
        val blockAlign = channels * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort())
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(16.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }
        raf.seek(0L)
        raf.write(header.array())
    }
}
