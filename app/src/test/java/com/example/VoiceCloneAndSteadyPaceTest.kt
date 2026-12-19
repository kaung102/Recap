package com.example

import com.example.tts.SavedVoiceClone
import com.example.tts.VoxCpm2Client
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
class VoiceCloneAndSteadyPaceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun savedVoiceCloneRoundTripAndClamping() {
        val original = listOf(
            SavedVoiceClone(
                id = "abc123",
                name = "Burmese Male Narrator",
                audioPath = "/data/user/0/app/files/voice_clones/clone_abc123.wav",
                audioDisplayName = "narrator.wav",
                controlInstruction = "Calm deep male narrator",
                promptText = "မင်္ဂလာပါ",
                usePromptText = true,
                denoise = true,
                cfgValue = 2.4f,
                createdAt = 123456789L,
            ),
            SavedVoiceClone(
                id = "def456",
                name = "Style Only",
                audioPath = "",
                audioDisplayName = "",
                controlInstruction = "Warm female voice",
                cfgValue = 9.0f,
                createdAt = 987654321L,
            ),
        )

        val encoded = SavedVoiceClone.encodeList(original)
        val decoded = SavedVoiceClone.decodeList(encoded)

        assertEquals(2, decoded.size)
        assertEquals("abc123", decoded[0].id)
        assertEquals("Burmese Male Narrator", decoded[0].name)
        assertEquals("narrator.wav", decoded[0].audioDisplayName)
        assertTrue(decoded[0].usePromptText)
        assertEquals(2.4f, decoded[0].cfgValue, 0.001f)
        // Out-of-range CFG clamped cleanly
        assertEquals(3.0f, decoded[1].cfgValue, 0.001f)
    }

    @Test
    fun savedVoiceCloneHandlesEmptyAndCorruptJson() {
        assertTrue(SavedVoiceClone.decodeList("").isEmpty())
        assertTrue(SavedVoiceClone.decodeList("[]").isEmpty())
        assertTrue(SavedVoiceClone.decodeList("not-json").isEmpty())
    }

    @Test
    fun steadyPaceControlInstructionRules() {
        val defaultCue = VoxCpm2Client.buildEffectiveControlInstruction("", steadyPaceLock = true)
        assertTrue(defaultCue.isNotBlank())
        assertTrue(defaultCue.contains("steady", ignoreCase = true))

        val appended = VoxCpm2Client.buildEffectiveControlInstruction("Warm narrator", steadyPaceLock = true)
        assertTrue(appended.startsWith("Warm narrator,"))
        assertTrue(appended.contains("steady", ignoreCase = true))

        val alreadySteady = VoxCpm2Client.buildEffectiveControlInstruction("Calm voice, steady pace", steadyPaceLock = true)
        assertEquals("Calm voice, steady pace", alreadySteady)

        val unlocked = VoxCpm2Client.buildEffectiveControlInstruction("Warm narrator", steadyPaceLock = false)
        assertEquals("Warm narrator", unlocked)
    }

    @Test
    fun steadyPaceNormalizesErraticPunctuation() {
        val raw = "သူက...  ပြောလိုက်တယ်… ပြီးတော့။။  ဘာဖြစ်လဲ!?!"
        val locked = VoxCpm2Client.normalizeTextForSteadyPace(raw, steadyPaceLock = true)
        assertFalse(locked.contains("..."))
        assertFalse(locked.contains("…"))
        assertFalse(locked.contains("။။"))
        assertFalse(locked.contains("!?"))

        val unlocked = VoxCpm2Client.normalizeTextForSteadyPace(raw, steadyPaceLock = false)
        assertTrue(unlocked.contains("..."))
    }

    @Test
    fun readWavFormatDetects24kMonoAnd48kStereo() {
        val wav24 = tempFolder.newFile("clip_24k.wav")
        writeMockWavHeader(wav24, sampleRate = 24_000, channels = 1)
        assertEquals(24_000 to 1, VoxCpm2Client.readWavFormat(wav24))

        val wav48 = tempFolder.newFile("clip_48k.wav")
        writeMockWavHeader(wav48, sampleRate = 48_000, channels = 2)
        assertEquals(48_000 to 2, VoxCpm2Client.readWavFormat(wav48))

        val missing = File(tempFolder.root, "missing.wav")
        assertEquals(24_000 to 1, VoxCpm2Client.readWavFormat(missing))
    }

    private fun writeMockWavHeader(file: File, sampleRate: Int, channels: Int) {
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + 100)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort()) // PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(100)
        }
        RandomAccessFile(file, "rw").use { raf ->
            raf.write(header.array())
            raf.write(ByteArray(100))
        }
    }
}
