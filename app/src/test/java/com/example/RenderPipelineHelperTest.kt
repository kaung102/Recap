package com.example

import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import com.example.data.local.SyncMode
import com.example.media.HardwareCodecInfo
import com.example.media.OnDeviceVideoRenderer
import com.example.media.VideoFrameExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RenderPipelineHelperTest {

    @Test
    fun `semitonesToPitchFactor computes accurate musical ratios`() {
        assertEquals(1.0f, OnDeviceVideoRenderer.semitonesToPitchFactor(0f), 0.001f)
        assertEquals(0.8909f, OnDeviceVideoRenderer.semitonesToPitchFactor(-2f), 0.002f)
        assertEquals(1.1225f, OnDeviceVideoRenderer.semitonesToPitchFactor(2f), 0.002f)
        // Clamped within -5..+5 semitones
        assertEquals(
            OnDeviceVideoRenderer.semitonesToPitchFactor(5f),
            OnDeviceVideoRenderer.semitonesToPitchFactor(12f),
            0.001f,
        )
    }

    @Test
    fun `computeSampleTimestamps returns evenly spaced valid frames`() {
        val ts = VideoFrameExtractor.computeSampleTimestamps(durationMs = 60_000L, frameCount = 6)
        assertEquals(6, ts.size)
        assertTrue(ts.first() in 1_000L..5_000L)
        assertTrue(ts.last() in 50_000L..59_900L)
        for (i in 1 until ts.size) {
            assertTrue(ts[i] > ts[i - 1])
        }

        val shortTs = VideoFrameExtractor.computeSampleTimestamps(durationMs = 500L, frameCount = 6)
        assertEquals(listOf(0L), shortTs)
    }

    @Test
    fun `buildSyncedTimeline scales audio duration by voiceSpeed`() {
        val context = RuntimeEnvironment.getApplication()
        val tempWav = File.createTempFile("test_voice_", ".wav", context.cacheDir).apply {
            writeBytes(ByteArray(128))
            deleteOnExit()
        }
        val project = ProjectEntity(
            id = 1L,
            name = "Test",
            videoPath = tempWav.absolutePath,
            durationMs = 10_000L,
        )
        val segments = listOf(
            SegmentEntity(
                id = 1L,
                projectId = 1L,
                orderIndex = 0,
                startMs = 0L,
                endMs = 4_000L,
                sourceText = "test",
                translatedText = "စမ်းသပ်ချက်",
                voiceAudioPath = tempWav.absolutePath,
                voiceDurationMs = 4_000L,
            )
        )
        val renderer = OnDeviceVideoRenderer(context)
        val normal = renderer.buildSyncedTimeline(project, segments, SyncMode.SMART_SPEED, voiceSpeed = 1.0f)
        val fast = renderer.buildSyncedTimeline(project, segments, SyncMode.SMART_SPEED, voiceSpeed = 1.25f)

        assertEquals(4_000L, normal.first().audioDurationMs)
        assertEquals(3_200L, fast.first().audioDurationMs)
        assertTrue(fast.first().speedFactor > normal.first().speedFactor)
    }

    @Test
    fun `hardware codec summary label formats detected encoders`() {
        val info = HardwareCodecInfo(
            h264EncoderName = "c2.qti.avc.encoder",
            hevcEncoderName = "c2.qti.hevc.encoder",
            aacEncoderName = "c2.android.aac.encoder",
            h264IsHardware = true,
            hevcIsHardware = true,
        )
        assertEquals("HW H.264 • HW HEVC • AAC", info.summaryLabel)
        assertTrue(info.encoderLabelFor(preferHevc = true).contains("Hardware HEVC"))
        assertTrue(info.encoderLabelFor(preferHevc = false).contains("Hardware H.264"))
    }
}
