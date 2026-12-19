package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ProjectEntity
import com.example.data.local.ProjectMode
import com.example.data.local.SegmentEntity
import com.example.media.OnDeviceVideoRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SubtitleModePipelineTest {

    @Test
    fun `projectMode distinguishes subtitle mode from dubbing mode`() {
        val dubbing = ProjectEntity(name = "D", videoPath = "/tmp/d.mp4")
        val subtitle = ProjectEntity(
            name = "S",
            videoPath = "/tmp/s.mp4",
            projectMode = ProjectMode.SUBTITLE.name,
        )
        assertFalse(dubbing.isSubtitleMode())
        assertTrue(subtitle.isSubtitleMode())
    }

    @Test
    fun `buildSubtitleTimeline covers full video at 1x speed including gaps`() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val renderer = OnDeviceVideoRenderer(ctx)
        val project = ProjectEntity(
            id = 1L,
            name = "SubTest",
            videoPath = "/tmp/sub.mp4",
            durationMs = 15_000L,
            projectMode = ProjectMode.SUBTITLE.name,
        )
        val segments = listOf(
            SegmentEntity(
                id = 1L,
                projectId = 1L,
                orderIndex = 0,
                startMs = 2_000L,
                endMs = 5_000L,
                sourceText = "Hello",
                translatedText = "မင်္ဂလာပါ",
            ),
            SegmentEntity(
                id = 2L,
                projectId = 1L,
                orderIndex = 1,
                startMs = 9_000L,
                endMs = 12_000L,
                sourceText = "Let's go",
                translatedText = "သွားကြစို့",
            ),
        )

        val timeline = renderer.buildSubtitleTimeline(project, segments)
        assertEquals(5, timeline.size)
        // Gap 0..2000 -> no subtitle
        assertEquals(0L, timeline[0].videoStartMs)
        assertEquals(2_000L, timeline[0].videoEndMs)
        assertEquals("", timeline[0].subtitleText)
        assertEquals(1.0f, timeline[0].speedFactor, 0.001f)
        // Cue 1: 2000..5000 -> မင်္ဂလာပါ
        assertEquals("မင်္ဂလာပါ", timeline[1].subtitleText)
        // Gap 5000..9000 -> no subtitle
        assertEquals("", timeline[2].subtitleText)
        // Cue 2: 9000..12000 -> သွားကြစို့
        assertEquals("သွားကြစို့", timeline[3].subtitleText)
        // Tail gap 12000..15000 -> no subtitle
        assertEquals(12_000L, timeline[4].videoStartMs)
        assertEquals(15_000L, timeline[4].videoEndMs)
        assertEquals("", timeline[4].subtitleText)
        // Total duration matches full video (15s = 15_000_000us)
        assertEquals(15_000_000L, timeline.last().timelineEndUs)
    }

    @Test
    fun `buildSubtitleTimeline splits long segments into smooth progress chunks`() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val renderer = OnDeviceVideoRenderer(ctx)
        val project = ProjectEntity(
            id = 2L,
            name = "LongSub",
            videoPath = "/tmp/long.mp4",
            durationMs = 50_000L,
            projectMode = ProjectMode.SUBTITLE.name,
        )
        val segments = listOf(
            SegmentEntity(
                id = 1L,
                projectId = 2L,
                orderIndex = 0,
                startMs = 0L,
                endMs = 50_000L,
                sourceText = "Long",
                translatedText = "စာကြောင်းရှည်",
            )
        )
        val timeline = renderer.buildSubtitleTimeline(project, segments, maxChunkMs = 20_000L)
        assertEquals(3, timeline.size)
        assertEquals(20_000L, timeline[0].videoEndMs)
        assertEquals(40_000L, timeline[1].videoEndMs)
        assertEquals(50_000L, timeline[2].videoEndMs)
        assertTrue(timeline.all { it.subtitleText == "စာကြောင်းရှည်" })
    }
}
