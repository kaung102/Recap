package com.example.media

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

object AudioExtractor {

    private const val TARGET_SAMPLE_RATE = 16_000
    private const val TARGET_CHANNELS = 1

    /**
     * Decodes the audio track from [videoFile] using MediaExtractor + MediaCodec and writes a clean
     * 16 kHz Mono 16-bit PCM WAV file (`extracted_audio.wav`).
     *
     * Using 16 kHz Mono WAV avoids MP4 v2 (`mp42`) muxer container issues that cause cloud
     * transcription transcoders (such as AssemblyAI) to reject certain Android-muxed `.m4a` files,
     * while keeping upload size compact (~1.9 MB/min).
     */
    suspend fun extractAudio(
        videoFile: File,
        outputDir: File,
        onProgress: (Int) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        outputDir.mkdirs()
        val wavOut = File(outputDir, "extracted_audio.wav")
        if (wavOut.exists()) wavOut.delete()
        // Remove any stale m4a from earlier runs
        File(outputDir, "extracted_audio.m4a").takeIf { it.exists() }?.delete()

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(videoFile.absolutePath)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                error("This video does not contain an audio track to transcribe.")
            }

            extractor.selectTrack(audioTrackIndex)
            extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val durationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                audioFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }

            decodeAudioToMono16kWav(extractor, audioFormat, wavOut, durationUs, onProgress)
            if (!wavOut.exists() || wavOut.length() <= 44L) {
                error("Extracted audio track is empty. Please check if the video has audible sound.")
            }
            wavOut
        } finally {
            runCatching { extractor.release() }
        }
    }

    private suspend fun decodeAudioToMono16kWav(
        extractor: MediaExtractor,
        format: MediaFormat,
        outFile: File,
        durationUs: Long,
        onProgress: (Int) -> Unit,
    ) {
        val mime = format.getString(MediaFormat.KEY_MIME) ?: error("Unknown audio MIME type.")
        val codec = MediaCodec.createDecoderByType(mime)

        var srcSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
        } else 44100
        var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        } else 1
        var isFloatPcm = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
            format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT

        var totalPcmBytesWritten = 0L

        try {
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var lastPct = -1

            // Streaming linear resampler state
            var srcPos = 0.0
            var lastMonoSample = 0f
            var hasLastMonoSample = false
            var outByteScratch = ByteArray(8192)

            BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { wavOut ->
                // Placeholder 44-byte RIFF/WAVE header (patched after decoding completes)
                wavOut.write(ByteArray(44))

                while (!outputDone) {
                    currentCoroutineContext().ensureActive()

                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inputBuf = codec.getInputBuffer(inIdx)
                            if (inputBuf != null) {
                                inputBuf.clear()
                                val sampleSize = extractor.readSampleData(inputBuf, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(
                                        inIdx,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    inputDone = true
                                } else {
                                    val pts = extractor.sampleTime.coerceAtLeast(0L)
                                    val flags = extractor.sampleFlags
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, pts, flags)
                                    extractor.advance()
                                    if (durationUs > 0L) {
                                        val pct = ((pts * 100L) / durationUs).toInt().coerceIn(0, 99)
                                        if (pct != lastPct) {
                                            lastPct = pct
                                            onProgress(pct)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val newFmt = codec.outputFormat
                            if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                srcSampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                            }
                            if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                srcChannels = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            }
                            isFloatPcm = newFmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                newFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0 &&
                                (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)

                                val mono = extractMonoFloats(
                                    buf = outBuf,
                                    byteCount = bufferInfo.size,
                                    channels = srcChannels,
                                    isFloatPcm = isFloatPcm,
                                )

                                if (mono.isNotEmpty()) {
                                    val step = srcSampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
                                    val maxOutSamples = ((mono.size + 2) / step).toInt() + 4
                                    if (outByteScratch.size < maxOutSamples * 2) {
                                        outByteScratch = ByteArray(maxOutSamples * 2)
                                    }

                                    var outWritePos = 0
                                    val limit = (mono.size - 1).toDouble()
                                    while (srcPos < limit) {
                                        val interpolated = if (srcPos < 0.0) {
                                            if (hasLastMonoSample) {
                                                val frac = (srcPos + 1.0).toFloat()
                                                lastMonoSample + frac * (mono[0] - lastMonoSample)
                                            } else {
                                                mono[0]
                                            }
                                        } else {
                                            val idx = srcPos.toInt()
                                            val frac = (srcPos - idx).toFloat()
                                            val s0 = mono[idx]
                                            val s1 = if (idx + 1 < mono.size) mono[idx + 1] else s0
                                            s0 + frac * (s1 - s0)
                                        }

                                        val sample16 = interpolated.roundToInt().coerceIn(-32768, 32767)
                                        outByteScratch[outWritePos++] = (sample16 and 0xFF).toByte()
                                        outByteScratch[outWritePos++] = ((sample16 ushr 8) and 0xFF).toByte()
                                        srcPos += step
                                    }

                                    srcPos -= mono.size.toDouble()
                                    lastMonoSample = mono[mono.size - 1]
                                    hasLastMonoSample = true

                                    if (outWritePos > 0) {
                                        wavOut.write(outByteScratch, 0, outWritePos)
                                        totalPcmBytesWritten += outWritePos
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }

                // Emit final sample if pending on EOS
                if (hasLastMonoSample && srcPos <= 0.0) {
                    val sample16 = lastMonoSample.roundToInt().coerceIn(-32768, 32767)
                    wavOut.write(sample16 and 0xFF)
                    wavOut.write((sample16 ushr 8) and 0xFF)
                    totalPcmBytesWritten += 2L
                }
                wavOut.flush()
            }

            patchWavHeader(outFile, totalPcmBytesWritten, TARGET_SAMPLE_RATE, TARGET_CHANNELS)
            onProgress(100)
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }

    private fun extractMonoFloats(
        buf: ByteBuffer,
        byteCount: Int,
        channels: Int,
        isFloatPcm: Boolean,
    ): FloatArray {
        val slice = buf.slice().order(ByteOrder.LITTLE_ENDIAN)
        return if (isFloatPcm) {
            val totalSamples = byteCount / 4
            val frameCount = totalSamples / channels
            if (frameCount <= 0) return FloatArray(0)
            val mono = FloatArray(frameCount)
            for (f in 0 until frameCount) {
                var sum = 0f
                for (c in 0 until channels) {
                    sum += slice.float * 32767f
                }
                mono[f] = sum / channels.toFloat()
            }
            mono
        } else {
            val totalShorts = byteCount / 2
            val frameCount = totalShorts / channels
            if (frameCount <= 0) return FloatArray(0)
            val mono = FloatArray(frameCount)
            for (f in 0 until frameCount) {
                var sum = 0f
                for (c in 0 until channels) {
                    sum += slice.short.toFloat()
                }
                mono[f] = sum / channels.toFloat()
            }
            mono
        }
    }

    private fun patchWavHeader(
        wavFile: File,
        dataBytes: Long,
        sampleRate: Int,
        channels: Int,
    ) {
        val clampedDataSize = dataBytes.coerceAtMost(Int.MAX_VALUE.toLong() - 36L).toInt()
        val byteRate = sampleRate * channels * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + clampedDataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * 2).toShort())
            putShort(16) // Bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(clampedDataSize)
        }.array()

        RandomAccessFile(wavFile, "rw").use { raf ->
            raf.seek(0L)
            raf.write(header)
        }
    }
}
