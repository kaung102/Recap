package com.example

import com.example.media.AspectRatioPreset
import com.example.media.BlurBoxSpec
import com.example.media.FrameFillMode
import com.example.media.LookFilterPreset
import com.example.media.MirrorMode
import com.example.media.OverlaySpec
import com.example.media.PhotoOverlayItem
import com.example.media.RenderPipelineMath
import com.example.media.RenderStudioConfig
import com.example.media.TextOverlayItem
import com.example.media.WatermarkSpec
import com.example.service.RecapBackgroundService
import com.example.service.TaskNotificationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackgroundNotificationAndStudioTest {

    @Test
    fun singleTaskGetsSingleForegroundNotification() {
        val reg = TaskNotificationRegistry(baseId = 5001)
        val (id1, isFg1) = reg.registerOrGet("render_1")
        assertEquals(5001, id1)
        assertTrue(isFg1)
        assertEquals(1, reg.activeCount())
    }

    @Test
    fun twoTasksGetTwoDistinctNotificationsWithoutCollapsing() {
        val reg = TaskNotificationRegistry(baseId = 5001)
        val (id1, isFg1) = reg.registerOrGet("render_1")
        val (id2, isFg2) = reg.registerOrGet("voice_2")
        assertTrue(isFg1)
        assertFalse(isFg2)
        assertNotEquals(id1, id2)
        assertEquals(2, reg.activeCount())

        // Re-updating task 2 preserves its ID
        val (id2Again, isFg2Again) = reg.registerOrGet("voice_2")
        assertEquals(id2, id2Again)
        assertFalse(isFg2Again)
    }

    @Test
    fun removingForegroundTaskTransfersOwnershipToRemainingTask() {
        val reg = TaskNotificationRegistry(baseId = 5001)
        val (id1, _) = reg.registerOrGet("render_1")
        val (id2, _) = reg.registerOrGet("voice_2")

        val removed = reg.remove("render_1")
        assertEquals(id1, removed.removedId)
        assertEquals("voice_2", removed.newForegroundKey)
        assertEquals(id2, removed.newForegroundId)
        assertFalse(removed.isEmpty)
        assertEquals(1, reg.activeCount())

        val lastRemoved = reg.remove("voice_2")
        assertEquals(id2, lastRemoved.removedId)
        assertNull(lastRemoved.newForegroundKey)
        assertTrue(lastRemoved.isEmpty)
        assertEquals(0, reg.activeCount())
    }

    @Test
    fun notificationPercentParserAndTitlesWork() {
        assertEquals(42, RecapBackgroundService.extractPercent("Video A • 42% (Part 10 of 24)"))
        assertEquals(0, RecapBackgroundService.extractPercent("Starting 0%"))
        assertEquals(100, RecapBackgroundService.extractPercent("Done 100%"))
        assertNull(RecapBackgroundService.extractPercent("Preparing voice..."))
        assertEquals("Rendering MP4", RecapBackgroundService.resolveNotificationTitle("render_9"))
        assertEquals("Generating Voice Over", RecapBackgroundService.resolveNotificationTitle("voice_3"))
    }

    @Test
    fun renderStudioConfigRoundTripsAllFieldsThroughJson() {
        val original = RenderStudioConfig(
            aspectRatioId = AspectRatioPreset.PORTRAIT_9_16.id,
            videoSize = 1.15f,
            panX = -25f,
            panY = 40f,
            zoom = 1.35f,
            fillModeId = FrameFillMode.BLACK.id,
            backgroundBlur = 0.72f,
            mirrorModeId = MirrorMode.RANDOM.id,
            motionEffect = true,
            grain = 45,
            hueDegrees = -60f,
            filterPresetId = LookFilterPreset.MOONSHINE.id,
            photoOverlays = listOf(PhotoOverlayItem("p1", "/tmp/logo.png", "logo.png", 0.2f, 0.3f, 0.25f, 0.8f)),
            textOverlays = listOf(TextOverlayItem("t1", "မြန်မာစာတန်း", 0.5f, 0.15f, 0.09f, 0.9f, 0xFFFFD54FL)),
            blurBox = BlurBoxSpec(enabled = true, left = 0.1f, top = 0.75f, width = 0.8f, height = 0.15f, blurStrength = 22),
            watermark = WatermarkSpec(
                textEnabled = true,
                text = "azm",
                textOpacity = 0.55f,
                speed = 0.2f,
                textSizeScale = 1.1f,
                logoEnabled = true,
                logoMoving = false,
                logoOpacity = 0.65f,
                logoSpeed = 0.72f,
                logoSizeScale = 1.4f,
            ),
            lockOverlays = true,
            subtitleShortChunks = false,
            autoSaveSrt = true,
            subtitleColorArgb = 0xFF4FC3F7L,
        )
        val decoded = RenderStudioConfig.fromJson(original.toJson())
        assertEquals(original.aspectRatioId, decoded.aspectRatioId)
        assertEquals(original.videoSize, decoded.videoSize, 0.001f)
        assertEquals(original.panX, decoded.panX, 0.001f)
        assertEquals(original.panY, decoded.panY, 0.001f)
        assertEquals(original.zoom, decoded.zoom, 0.001f)
        assertEquals(original.fillModeId, decoded.fillModeId)
        assertEquals(original.mirrorModeId, decoded.mirrorModeId)
        assertEquals(original.motionEffect, decoded.motionEffect)
        assertEquals(original.grain, decoded.grain)
        assertEquals(original.hueDegrees, decoded.hueDegrees, 0.001f)
        assertEquals(original.filterPresetId, decoded.filterPresetId)
        assertEquals(1, decoded.photoOverlays.size)
        assertEquals("logo.png", decoded.photoOverlays[0].name)
        assertEquals(1, decoded.textOverlays.size)
        assertEquals("မြန်မာစာတန်း", decoded.textOverlays[0].text)
        assertTrue(decoded.blurBox.enabled)
        assertEquals(22, decoded.blurBox.blurStrength)
        assertTrue(decoded.watermark.textEnabled)
        assertEquals("azm", decoded.watermark.text)
        assertFalse(decoded.watermark.logoMoving)
        assertEquals(0.65f, decoded.watermark.logoOpacity, 0.001f)
        assertEquals(0.72f, decoded.watermark.logoSpeed, 0.001f)
        assertEquals(1.4f, decoded.watermark.logoSizeScale, 0.001f)
        assertTrue(decoded.lockOverlays)
        assertFalse(decoded.subtitleShortChunks)
        assertTrue(decoded.autoSaveSrt)
        assertEquals(0xFF4FC3F7L, decoded.subtitleColorArgb)
    }

    @Test
    fun movingWatermarkStaysInsideVisibleFrameBounds() {
        for (t in 0..100) {
            val (x, y) = RenderPipelineMath.computeMovingWatermarkCenter(t * 0.7f, speed = 0.4f)
            assertTrue("x out of bounds: $x", x in 0.1f..0.9f)
            assertTrue("y out of bounds: $y", y in 0.1f..0.9f)
        }
    }

    @Test
    fun logoOverlaysRespectLogoEnabledToggle() {
        val photos = listOf(
            PhotoOverlayItem("p1", "/tmp/logo1.png", "logo1.png", 0.25f, 0.24f, 0.28f, 1.0f),
            PhotoOverlayItem("p2", "/tmp/logo2.png", "logo2.png", 0.50f, 0.50f, 0.28f, 1.0f),
        )

        val disabledSpec = OverlaySpec(
            logoPath = "/tmp/legacy_logo.png",
            photoOverlays = photos,
            watermark = WatermarkSpec(logoEnabled = false),
        )
        assertFalse(disabledSpec.hasLogo)
        assertFalse(disabledSpec.hasLegacyLogo)
        assertTrue(disabledSpec.effectivePhotoOverlays.isEmpty())

        val enabledSpec = disabledSpec.copy(watermark = WatermarkSpec(logoEnabled = true))
        assertTrue(enabledSpec.hasLogo)
        assertTrue(enabledSpec.hasLegacyLogo)
        assertEquals(2, enabledSpec.effectivePhotoOverlays.size)

        val disabledConfig = RenderStudioConfig(
            photoOverlays = photos,
            watermark = WatermarkSpec(logoEnabled = false),
        )
        assertTrue(disabledConfig.visiblePhotoOverlays.isEmpty())

        val enabledConfig = disabledConfig.copy(watermark = WatermarkSpec(logoEnabled = true))
        assertEquals(2, enabledConfig.visiblePhotoOverlays.size)
    }
}
