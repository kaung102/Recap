package com.example

import com.example.media.SubtitleOverlayHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SubtitleOverlayHelperTest {

    @Test
    fun scaleFactorFitsAllCommonResolutionsWithoutClipping() {
        // 360p landscape (640x360) -> scaled down so 1080px canvas fits within 640px
        val s360 = SubtitleOverlayHelper.computeScaleFactor(640)
        assertTrue("360p rendered width should be <= 640px", 1080 * s360 <= 640f)
        assertEquals(0.533f, s360, 0.01f)

        // 720p landscape (1280x720)
        val s720 = SubtitleOverlayHelper.computeScaleFactor(1280)
        assertTrue("720p rendered width should be <= 1280px", 1080 * s720 <= 1280f)
        assertEquals(1.067f, s720, 0.01f)

        // 1080p landscape (1920x1080) -> clamped at 1.25f max
        val s1080 = SubtitleOverlayHelper.computeScaleFactor(1920)
        assertEquals(1.25f, s1080, 0.001f)

        // Portrait 9:16 (720x1280)
        val sPortrait = SubtitleOverlayHelper.computeScaleFactor(720)
        assertTrue("Portrait rendered width should be <= 720px", 1080 * sPortrait <= 720f)
    }

    @Test
    fun effectiveOutputWidthRespectsTargetHeight() {
        assertEquals(1280, SubtitleOverlayHelper.computeEffectiveOutputWidth(1920, 1080, 720))
        assertEquals(640, SubtitleOverlayHelper.computeEffectiveOutputWidth(640, 360, null))
        assertEquals(1080, SubtitleOverlayHelper.computeEffectiveOutputWidth(0, 0, 720))
    }

    @Test
    fun overlayUsesBottomCenterAnchorAboveBottomEdge() {
        val settings = SubtitleOverlayHelper.buildOverlaySettings(1280)
        assertEquals(0f, settings.overlayFrameAnchor.first, 0.001f)
        assertEquals(-1.0f, settings.overlayFrameAnchor.second, 0.001f)
        assertEquals(0f, settings.backgroundFrameAnchor.first, 0.001f)
        assertEquals(-0.88f, settings.backgroundFrameAnchor.second, 0.001f)
        assertTrue(settings.scale.first > 0.3f && settings.scale.first <= 1.25f)
        assertEquals(settings.scale.first, settings.scale.second, 0.001f)
    }
}
