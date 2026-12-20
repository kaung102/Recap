package com.example

import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import com.example.data.local.SyncMode
import com.example.data.local.TranslationStyle
import com.example.media.OnDeviceVideoRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KeepOriginalVideoTimelineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun makeDummyWav(name: String): String {
        val f = tmp.newFile(name)
        f.writeBytes(ByteArray(128))
        return f.absolutePath
    }

    @Test
    fun translateWithKovOn_keepsSilentGapsAt1xAndChunksLongGaps() {
        val renderer = OnDeviceVideoRenderer(RuntimeEnvironment.getApplication())
        val wav1 = makeDummyWav("s1.wav")
        val wav2 = makeDummyWav("s2.wav")

        val project = ProjectEntity(
            id = 1L,
            name = "Test",
            videoPath = "/tmp/test.mp4",
            durationMs = 90_000L, // 90s
            translationStyle = TranslationStyle.TRANSLATE.name,
        )
        val segments = listOf(
            SegmentEntity(id = 1L, projectId = 1L, orderIndex = 0, startMs = 5_000L, endMs = 10_000L, sourceText = "a", translatedText = "က", voiceAudioPath = wav1, voiceDurationMs = 5_000L),
            SegmentEntity(id = 2L, projectId = 1L, orderIndex = 1, startMs = 55_000L, endMs = 60_000L, sourceText = "b", translatedText = "ခ", voiceAudioPath = wav2, voiceDurationMs = 5_000L),
        )

        val timeline = renderer.buildSyncedTimeline(
            project = project,
            segments = segments,
            syncMode = SyncMode.SMART_SPEED,
            voiceSpeed = 1.0f,
            keepOriginalVideo = true,
            pauseBetweenLinesMs = 350L,
        )

        assertTrue(timeline.any { it.isOriginalGap })
        // Leading gap [0..5s], middle gap [10..55s] chunked <= 20s, trailing gap [60..90s] chunked <= 20s
        val gaps = timeline.filter { it.isOriginalGap }
        assertTrue(gaps.all { it.speedFactor == 1.0f })
        assertTrue(gaps.all { (it.videoEndMs - it.videoStartMs) <= 20_000L })
        assertTrue(gaps.all { it.subtitleText.isEmpty() })

        val totalUs = timeline.last().timelineEndUs
        assertEquals(90_000_000L, totalUs)
    }

    @Test
    fun translateWithKovOff_skipsSilentGapsAndAddsNaturalPause() {
        val renderer = OnDeviceVideoRenderer(RuntimeEnvironment.getApplication())
        val wav1 = makeDummyWav("s3.wav")
        val wav2 = makeDummyWav("s4.wav")

        val project = ProjectEntity(
            id = 2L,
            name = "Short",
            videoPath = "/tmp/test.mp4",
            durationMs = 90_000L,
            translationStyle = TranslationStyle.TRANSLATE.name,
        )
        val segments = listOf(
            SegmentEntity(id = 1L, projectId = 2L, orderIndex = 0, startMs = 5_000L, endMs = 10_000L, sourceText = "a", translatedText = "က", voiceAudioPath = wav1, voiceDurationMs = 5_000L),
            SegmentEntity(id = 2L, projectId = 2L, orderIndex = 1, startMs = 55_000L, endMs = 60_000L, sourceText = "b", translatedText = "ခ", voiceAudioPath = wav2, voiceDurationMs = 5_000L),
        )

        val timeline = renderer.buildSyncedTimeline(
            project = project,
            segments = segments,
            syncMode = SyncMode.SMART_SPEED,
            voiceSpeed = 1.0f,
            keepOriginalVideo = false,
            pauseBetweenLinesMs = 350L,
        )

        assertEquals(2, timeline.size)
        assertFalse(timeline.any { it.isOriginalGap })
        // 5000 + 350 pause + 5000 = 10350ms
        assertEquals(10_350_000L, timeline.last().timelineEndUs)
    }

    @Test
    fun retellMode_forcesKovOffEvenWhenRequested() {
        val renderer = OnDeviceVideoRenderer(RuntimeEnvironment.getApplication())
        val wav1 = makeDummyWav("s5.wav")
        val wav2 = makeDummyWav("s6.wav")

        val project = ProjectEntity(
            id = 3L,
            name = "Retell",
            videoPath = "/tmp/test.mp4",
            durationMs = 90_000L,
            translationStyle = TranslationStyle.RETELL.name,
        )
        val segments = listOf(
            SegmentEntity(id = 1L, projectId = 3L, orderIndex = 0, startMs = 5_000L, endMs = 10_000L, sourceText = "a", translatedText = "က", voiceAudioPath = wav1, voiceDurationMs = 4_000L),
            SegmentEntity(id = 2L, projectId = 3L, orderIndex = 1, startMs = 55_000L, endMs = 60_000L, sourceText = "b", translatedText = "ခ", voiceAudioPath = wav2, voiceDurationMs = 4_000L),
        )

        val timeline = renderer.buildSyncedTimeline(
            project = project,
            segments = segments,
            syncMode = SyncMode.SMART_SPEED,
            voiceSpeed = 1.0f,
            keepOriginalVideo = true,
            pauseBetweenLinesMs = 0L,
        )

        assertEquals(2, timeline.size)
        assertFalse(timeline.any { it.isOriginalGap })
        assertEquals(8_000_000L, timeline.last().timelineEndUs)
    }
}
