package com.example

import com.example.tts.AudioLoudnessNormalizer
import com.example.tts.EdgeTtsClient
import com.example.tts.EdgeTtsVoice
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
class AudioLoudnessAndEdgeTtsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun loudnessNormalizerMatchesQuietAndLoudClips() {
        val quietWav = tempFolder.newFile("quiet.wav")
        val loudWav = tempFolder.newFile("loud.wav")
        writeSineWav(quietWav, amplitude = 0.08f, durationMs = 500)
        writeSineWav(loudWav, amplitude = 0.85f, durationMs = 500)

        val beforeDiff = abs(
            AudioLoudnessNormalizer.measureRmsDbfs(loudWav) -
                AudioLoudnessNormalizer.measureRmsDbfs(quietWav)
        )
        assertTrue("Expected >15 dB difference before normalization, got $beforeDiff", beforeDiff > 15.0)

        assertTrue(AudioLoudnessNormalizer.normalizeWav(quietWav, quietWav))
        assertTrue(AudioLoudnessNormalizer.normalizeWav(loudWav, loudWav))

        val afterQuiet = AudioLoudnessNormalizer.measureRmsDbfs(quietWav)
        val afterLoud = AudioLoudnessNormalizer.measureRmsDbfs(loudWav)
        assertTrue("Expected quiet clip near -16 dBFS, got $afterQuiet", abs(afterQuiet - (-16.0)) < 2.0)
        assertTrue("Expected loud clip near -16 dBFS, got $afterLoud", abs(afterLoud - (-16.0)) < 2.0)
        assertTrue("Expected uniform loudness after leveling, diff=${abs(afterLoud - afterQuiet)}", abs(afterLoud - afterQuiet) < 1.2)
    }

    @Test
    fun loudnessNormalizerDoesNotAmplifyPureSilence() {
        val silentWav = tempFolder.newFile("silent.wav")
        writeSineWav(silentWav, amplitude = 0.0f, durationMs = 300)
        assertTrue(AudioLoudnessNormalizer.normalizeWav(silentWav, silentWav))
        assertTrue(AudioLoudnessNormalizer.measureRmsDbfs(silentWav) < -80.0)
    }

    @Test
    fun edgeTtsSecMsGecIs64HexAndStablePer5MinWindow() {
        val t1 = 1_766_100_005.0
        val t2 = 1_766_100_250.0 // Same 5-min window (Wait: verify modulo aligned)
        val alignedStart = t1 - (t1 % 300.0)
        val tokA = EdgeTtsClient.generateSecMsGec(alignedStart + 10.0)
        val tokB = EdgeTtsClient.generateSecMsGec(alignedStart + 200.0)
        assertEquals(64, tokA.length)
        assertTrue(tokA.all { it in '0'..'9' || it in 'A'..'F' })
        assertEquals(tokA, tokB)
        assertTrue(t2 > t1)
    }

    @Test
    fun edgeTtsSsmlEscapesXmlAndDefaultsToSteadyRate() {
        val msg = EdgeTtsClient.buildSsmlMessage(
            requestId = "req123",
            timestamp = "Fri Dec 18 2026 12:00:00 GMT+0000 (Coordinated Universal Time)",
            voiceId = EdgeTtsVoice.DEFAULT_VOICE_ID,
            ratePercent = 0,
            pitchHz = 2,
            text = "A & B < C \"ok\"",
        )
        assertTrue(msg.contains("Path:ssml"))
        assertTrue(msg.contains("voice name='my-MM-NilarNeural'"))
        assertTrue(msg.contains("rate='+0%'"))
        assertTrue(msg.contains("pitch='+2Hz'"))
        assertTrue(msg.contains("A &amp; B &lt; C &quot;ok&quot;"))
    }

    @Test
    fun edgeTtsExtractsBinaryAudioPayloadOnly() {
        val header = "X-RequestId:abc\r\nPath:audio\r\n".toByteArray(Charsets.US_ASCII)
        val payload = byteArrayOf(0xFF.toByte(), 0xF3.toByte(), 0x44, 0x11, 0x22)
        val frame = ByteBuffer.allocate(2 + header.size + payload.size)
            .order(ByteOrder.BIG_ENDIAN)
            .putShort(header.size.toShort())
            .put(header)
            .put(payload)
            .array()

        assertArrayEquals(payload, EdgeTtsClient.extractBinaryAudioPayload(frame))

        val metaHeader = "Path:audio.metadata\r\n".toByteArray(Charsets.US_ASCII)
        val metaFrame = ByteBuffer.allocate(2 + metaHeader.size + 4)
            .order(ByteOrder.BIG_ENDIAN)
            .putShort(metaHeader.size.toShort())
            .put(metaHeader)
            .put(byteArrayOf(1, 2, 3, 4))
            .array()
        assertEquals(0, EdgeTtsClient.extractBinaryAudioPayload(metaFrame).size)

        val otherHeader = "Path:turn.start\r\n".toByteArray(Charsets.US_ASCII)
        val otherFrame = ByteBuffer.allocate(2 + otherHeader.size + 4)
            .order(ByteOrder.BIG_ENDIAN)
            .putShort(otherHeader.size.toShort())
            .put(otherHeader)
            .put(byteArrayOf(1, 2, 3, 4))
            .array()
        assertEquals(0, EdgeTtsClient.extractBinaryAudioPayload(otherFrame).size)
    }

    @Test
    fun edgeTtsVoiceCatalogStartsWithBurmeseVoices() {
        val firstTwo = EdgeTtsVoice.ALL_VOICES.take(2).map { it.shortName }
        assertEquals(listOf("my-MM-NilarNeural", "my-MM-ThihaNeural"), firstTwo)
    }

    private fun writeSineWav(file: File, amplitude: Float, durationMs: Int, sampleRate: Int = 24_000) {
        val numSamples = (sampleRate * durationMs) / 1000
        val dataBytes = numSamples * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort())
            putShort(1.toShort())
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2.toShort())
            putShort(16.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
            for (i in 0 until numSamples) {
                val sample = (sin(2.0 * PI * 440.0 * i / sampleRate) * amplitude * 32767.0)
                    .toInt()
                    .coerceIn(-32768, 32767)
                    .toShort()
                putShort(sample)
            }
        }
        file.writeBytes(buf.array())
    }
}
