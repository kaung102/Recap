package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ProjectEntity
import com.example.data.local.ProjectMode
import com.example.data.local.SegmentEntity
import com.example.media.OnDeviceVideoRenderer
import com.example.media.RenderRepository
import com.example.media.RenderSegmentTimeline
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RenderTimelineAlignmentTest {

    @Test
    fun `alignTimelineToActualPartRanges matches exact muxed timestamps with zero drift over 200 parts`() {
        val initial = ArrayList<RenderSegmentTimeline>(200)
        val starts = ArrayList<Long>(200)
        val ends = ArrayList<Long>(200)

        var estCursorUs = 0L
        var actualCursorUs = 0L
        for (i in 0 until 200) {
            val estDurUs = 8_000_000L
            // Simulate realistic per-part MP4 encoder/concat drift (~45ms longer per part)
            val actualDurUs = estDurUs + (if (i % 3 == 0) 62_000L else 38_000L)
            val seg = SegmentEntity(
                id = (i + 1).toLong(),
                projectId = 1L,
                orderIndex = i,
                startMs = i * 8_000L,
                endMs = (i + 1) * 8_000L,
                sourceText = "line $i",
                translatedText = "စာကြောင်း $i",
            )
            initial.add(
                RenderSegmentTimeline(
                    segment = seg,
                    videoStartMs = seg.startMs,
                    videoEndMs = seg.endMs,
                    audioDurationMs = 8_000L,
                    speedFactor = 1.0f,
                    subtitleText = seg.translatedText,
                    timelineStartUs = estCursorUs,
                    timelineEndUs = estCursorUs + estDurUs,
                )
            )
            starts.add(actualCursorUs)
            ends.add(actualCursorUs + actualDurUs)
            estCursorUs += estDurUs
            actualCursorUs += actualDurUs
        }

        val aligned = RenderRepository.alignTimelineToActualPartRanges(initial, starts, ends)
        assertEquals(200, aligned.size)
        for (i in 0 until 200) {
            assertEquals("Start mismatch at part $i", starts[i], aligned[i].timelineStartUs)
            assertEquals("End mismatch at part $i", ends[i], aligned[i].timelineEndUs)
        }
    }

    @Test
    fun `new dubbing project defaults originalAudioVolume to off`() {
        val project = ProjectEntity(
            name = "Dubbing Test",
            videoPath = "/tmp/video.mp4",
            projectMode = ProjectMode.DUBBING.name,
        )
        assertEquals(0.0f, project.originalAudioVolume, 0.0001f)
    }

    @Test
    fun `buildSubtitleTimeline defaults to 60s chunks to reduce codec restarts`() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val renderer = OnDeviceVideoRenderer(ctx)
        val project = ProjectEntity(
            id = 5L,
            name = "SubChunkTest",
            videoPath = "/tmp/long.mp4",
            durationMs = 130_000L,
            projectMode = ProjectMode.SUBTITLE.name,
        )
        val timeline = renderer.buildSubtitleTimeline(project, emptyList())
        assertEquals(3, timeline.size)
        assertEquals(60_000L, timeline[0].videoEndMs)
        assertEquals(120_000L, timeline[1].videoEndMs)
        assertEquals(130_000L, timeline[2].videoEndMs)
    }
}
