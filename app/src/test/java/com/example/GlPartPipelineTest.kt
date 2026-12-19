package com.example

import com.example.data.local.SegmentEntity
import com.example.media.AspectRatioPreset
import com.example.media.GlPartResult
import com.example.media.LookSpec
import com.example.media.Mp4Tools
import com.example.media.RenderPipelineMath
import com.example.media.RenderRepository
import com.example.media.RenderSegmentTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class GlPartPipelineTest {

    @Test
    fun applyRotationSwapsWidthAndHeightForPortraitMetadata() {
        assertEquals(1280 to 720, RenderPipelineMath.applyRotation(1280, 720, 0))
        assertEquals(720 to 1280, RenderPipelineMath.applyRotation(1280, 720, 90))
        assertEquals(1280 to 720, RenderPipelineMath.applyRotation(1280, 720, 180))
        assertEquals(720 to 1280, RenderPipelineMath.applyRotation(1280, 720, 270))
    }

    @Test
    fun outputDimensionsAreAlwaysEvenForAvcAndHevcEncoders() {
        val cases = listOf(
            Triple(640, 360, AspectRatioPreset.ORIGINAL),
            Triple(1281, 721, AspectRatioPreset.ORIGINAL),
            Triple(1920, 1080, AspectRatioPreset.PORTRAIT_9_16),
            Triple(720, 1280, AspectRatioPreset.LANDSCAPE_16_9),
            Triple(1080, 1920, AspectRatioPreset.SQUARE_1_1),
        )
        for ((w, h, ratio) in cases) {
            val out = RenderPipelineMath.computeOutputDimensions(
                displaySourceWidth = w,
                displaySourceHeight = h,
                look = LookSpec(aspectRatio = ratio),
                targetHeight = null,
                preferHevc = false,
            )
            assertEquals("Width must be even for $ratio", 0, out.width % 2)
            assertEquals("Height must be even for $ratio", 0, out.height % 2)
            assertTrue(out.bitrate >= 1_500_000)
        }
    }

    @Test
    fun viewportScalesTriggerBlurredBackgroundFillWhenConverting16x9To9x16() {
        val scales = RenderPipelineMath.computeViewportScales(
            sourceWidth = 1920,
            sourceHeight = 1080,
            outputWidth = 720,
            outputHeight = 1280,
            zoom = 1.0f,
        )
        assertTrue(scales.fgScaleY > 2.0f)
        assertTrue(
            RenderPipelineMath.needsAspectFill(1920, 1080, 720, 1280, zoom = 1.0f)
        )
        assertFalse(
            RenderPipelineMath.needsAspectFill(1280, 720, 1280, 720, zoom = 1.0f)
        )
    }

    @Test
    fun zoomReducesForegroundScaleToCropIn() {
        val base = RenderPipelineMath.computeViewportScales(1280, 720, 1280, 720, zoom = 1.0f)
        val zoomed = RenderPipelineMath.computeViewportScales(1280, 720, 1280, 720, zoom = 1.5f)
        assertTrue(zoomed.fgScaleX < base.fgScaleX)
        assertTrue(zoomed.fgScaleY < base.fgScaleY)
        assertEquals(1.0f, zoomed.bgScaleX, 0.001f)
    }

    @Test
    fun subtitleNdcRectNeverClipsBelowBottomAcrossResolutions() {
        val resolutions = listOf(
            640 to 360,
            854 to 480,
            1280 to 720,
            1920 to 1080,
            720 to 1280,
            1080 to 1920,
        )
        for ((w, h) in resolutions) {
            val rect = RenderPipelineMath.computeSubtitleNdcRect(
                outputWidth = w,
                outputHeight = h,
                bitmapWidth = 1080,
                bitmapHeight = 420,
                bottomMarginFraction = 0.06f,
            )
            val left = rect[0]
            val bottom = rect[1]
            val right = rect[2]
            val top = rect[3]
            assertTrue("Subtitle left edge must stay inside frame for ${w}x$h", left >= -0.98f)
            assertTrue("Subtitle right edge must stay inside frame for ${w}x$h", right <= 0.98f)
            assertTrue("Subtitle bottom edge must sit safely above -1.0 for ${w}x$h (got $bottom)", bottom >= -0.90f)
            assertTrue("Subtitle top edge must stay inside frame for ${w}x$h", top <= 0.96f)
            assertTrue("Subtitle rect must have positive height", top > bottom)
        }
    }

    @Test
    fun partTimestampScalesRelativeToClipStartAndSpeed() {
        assertEquals(0L, RenderPipelineMath.computePartTimestampUs(5_000_000L, 5_000_000L, 1.0f))
        assertEquals(1_000_000L, RenderPipelineMath.computePartTimestampUs(7_000_000L, 5_000_000L, 2.0f))
        assertEquals(4_000_000L, RenderPipelineMath.computePartTimestampUs(7_000_000L, 5_000_000L, 0.5f))
    }

    @Test
    fun alignTimelineToActualPartDurationsEliminatesCumulativeDrift() {
        val seg = SegmentEntity(id = 1, projectId = 1, orderIndex = 0, startMs = 0, endMs = 2000, sourceText = "a")
        val initial = listOf(
            RenderSegmentTimeline(seg, 0, 2000, 2000, 1f, "line1", 0L, 2_000_000L),
            RenderSegmentTimeline(seg.copy(id = 2), 2000, 5000, 3000, 1f, "line2", 2_000_000L, 5_000_000L),
            RenderSegmentTimeline(seg.copy(id = 3), 5000, 7000, 2000, 1f, "line3", 5_000_000L, 7_000_000L),
        )
        val actual = listOf(
            GlPartResult(File("p1.mp4"), 720, 1280, 2_180_000L, 65),
            GlPartResult(File("p2.mp4"), 720, 1280, 3_240_000L, 97),
            GlPartResult(File("p3.mp4"), 720, 1280, 1_910_000L, 57),
        )
        val aligned = RenderRepository.alignTimelineToActualPartDurations(initial, actual)
        assertEquals(0L, aligned[0].timelineStartUs)
        assertEquals(2_180_000L, aligned[0].timelineEndUs)
        assertEquals(2_180_000L, aligned[1].timelineStartUs)
        assertEquals(5_420_000L, aligned[1].timelineEndUs)
        assertEquals(5_420_000L, aligned[2].timelineStartUs)
        assertEquals(7_330_000L, aligned[2].timelineEndUs)
    }

    @Test
    fun resampleToStereoAndReadWavPcm16PreserveDuration() {
        val sampleRate = 24_000
        val frames = sampleRate // 1 second mono
        val mono = ShortArray(frames) { i -> ((i % 200) * 100 - 10_000).toShort() }
        val stereo44 = Mp4Tools.resampleToStereo(mono, sampleRate, 1, Mp4Tools.MIX_SAMPLE_RATE)
        val outFrames = stereo44.size / 2
        assertTrue("Expected ~44100 stereo frames, got $outFrames", abs(outFrames - 44_100) <= 5)

        val tmp = File.createTempFile("wav_test_", ".wav")
        try {
            val dataBytes = mono.size * 2
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray())
                putInt(36 + dataBytes)
                put("WAVE".toByteArray())
                put("fmt ".toByteArray())
                putInt(16)
                putShort(1)
                putShort(1)
                putInt(sampleRate)
                putInt(sampleRate * 2)
                putShort(2)
                putShort(16)
                put("data".toByteArray())
                putInt(dataBytes)
            }.array()
            tmp.outputStream().use { out ->
                out.write(header)
                val bb = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
                mono.forEach { bb.putShort(it) }
                out.write(bb.array())
            }
            val parsed = Mp4Tools.readWavPcm16(tmp)!!
            assertEquals(sampleRate, parsed.sampleRate)
            assertEquals(1, parsed.channels)
            assertEquals(frames, parsed.frameCount)
        } finally {
            tmp.delete()
        }
    }
}
