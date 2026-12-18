package com.example.tts

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean

class VoiceSampleRecorder {

    companion object {
        const val SAMPLE_RATE_HZ = 16000
        const val MAX_RECORD_SECONDS = 15
    }

    private val isRecordingFlag = AtomicBoolean(false)

    @SuppressLint("MissingPermission")
    suspend fun recordWav(
        outputFile: File,
        maxSeconds: Int = MAX_RECORD_SECONDS,
        onElapsedSeconds: (Int) -> Unit = {},
    ): Long = withContext(Dispatchers.IO) {
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE_HZ, channelConfig, encoding)
            .coerceAtLeast(4096)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE_HZ,
            channelConfig,
            encoding,
            minBuf * 2,
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            error("Microphone could not be initialized.")
        }

        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) outputFile.delete()

        isRecordingFlag.set(true)
        var totalPcmBytes = 0L
        val startMs = System.currentTimeMillis()
        var lastReportedSec = -1
        val buffer = ByteArray(minBuf)

        try {
            FileOutputStream(outputFile).use { fos ->
                // Placeholder 44-byte WAV header
                fos.write(ByteArray(44))
                recorder.startRecording()

                while (isRecordingFlag.get()) {
                    val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).toInt()
                    if (elapsedSec != lastReportedSec) {
                        lastReportedSec = elapsedSec
                        onElapsedSeconds(elapsedSec)
                    }
                    if (elapsedSec >= maxSeconds) break

                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        fos.write(buffer, 0, read)
                        totalPcmBytes += read
                    } else if (read < 0) {
                        break
                    }
                }
            }
        } finally {
            isRecordingFlag.set(false)
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }

        if (totalPcmBytes <= 0L) {
            outputFile.delete()
            error("No audio was captured from microphone.")
        }

        writeWavHeader(outputFile, totalPcmBytes, SAMPLE_RATE_HZ, 1, 16)
        (totalPcmBytes * 1000L) / (SAMPLE_RATE_HZ * 2L)
    }

    fun stop() {
        isRecordingFlag.set(false)
    }

    private fun writeWavHeader(
        file: File,
        totalAudioLen: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
    ) {
        val totalDataLen = totalAudioLen + 36L
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val header = ByteArray(44)

        header[0] = 'R'.code.toByte()
        header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte()
        header[3] = 'F'.code.toByte()
        writeIntLE(header, 4, totalDataLen.toInt())
        header[8] = 'W'.code.toByte()
        header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte()
        header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte()
        header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte()
        header[15] = ' '.code.toByte()
        writeIntLE(header, 16, 16)
        writeShortLE(header, 20, 1) // PCM
        writeShortLE(header, 22, channels.toShort())
        writeIntLE(header, 24, sampleRate)
        writeIntLE(header, 28, byteRate)
        writeShortLE(header, 32, blockAlign.toShort())
        writeShortLE(header, 34, bitsPerSample.toShort())
        header[36] = 'd'.code.toByte()
        header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte()
        header[39] = 'a'.code.toByte()
        writeIntLE(header, 40, totalAudioLen.toInt())

        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header)
        }
    }

    private fun writeIntLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value shr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun writeShortLE(buf: ByteArray, offset: Int, value: Short) {
        val v = value.toInt()
        buf[offset] = (v and 0xFF).toByte()
        buf[offset + 1] = ((v shr 8) and 0xFF).toByte()
    }
}
