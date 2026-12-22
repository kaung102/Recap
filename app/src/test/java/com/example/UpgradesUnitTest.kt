package com.example

import com.example.data.remote.GeminiKeyPool
import com.example.data.remote.GeminiKeyStatus
import com.example.data.remote.UniversalVideoDownloader
import com.example.data.remote.VideoPlatform
import com.example.media.FfmpegNativeTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UpgradesUnitTest {

    @Before
    fun setUp() {
        GeminiKeyPool.resetAllStatuses()
    }

    @Test
    fun parseKeys_dedupesAndCapsAt20() {
        val raw = (1..25).joinToString("\n") { "AIzaSyTestKeyValue_${it.toString().padStart(2, '0')}" } +
            "\nAIzaSyTestKeyValue_01,AIzaSyTestKeyValue_02"
        val parsed = GeminiKeyPool.parseKeys(raw)
        assertEquals(20, parsed.size)
        assertEquals("AIzaSyTestKeyValue_01", parsed.first())
        assertEquals("AIzaSyTestKeyValue_20", parsed.last())
    }

    @Test
    fun orderedCandidates_skipsRateLimitedAndInvalidKeys() {
        val k1 = "AIzaSyKeyOne_123456"
        val k2 = "AIzaSyKeyTwo_123456"
        val k3 = "AIzaSyKeyThree_1234"
        val now = 1_000_000L

        GeminiKeyPool.markInvalid(k1, nowMs = now)
        GeminiKeyPool.markRateLimited(k2, errorMessage = "Quota exceeded per day", nowMs = now)

        val ordered = GeminiKeyPool.orderedCandidates(listOf(k1, k2, k3), nowMs = now + 5_000L)
        assertEquals(k3, ordered.first())
        assertEquals(k2, ordered.last())
        assertFalse(ordered.contains(k1))
        assertEquals(GeminiKeyStatus.INVALID, GeminiKeyPool.statusFor(k1, nowMs = now + 5_000L))
        assertEquals(GeminiKeyStatus.RATE_LIMITED, GeminiKeyPool.statusFor(k2, nowMs = now + 5_000L))
    }

    @Test
    fun errorClassification_matchesQuotaAndInvalidErrors() {
        assertTrue(GeminiKeyPool.isQuotaOrRateLimitError(429, "Too Many Requests"))
        assertTrue(GeminiKeyPool.isQuotaOrRateLimitError(0, "RESOURCE_EXHAUSTED: quota limit exceeded"))
        assertTrue(GeminiKeyPool.isInvalidKeyError(401, "Unauthorized"))
        assertTrue(GeminiKeyPool.isInvalidKeyError(400, "API_KEY_INVALID"))
        assertFalse(GeminiKeyPool.shouldFailoverToNextKey("HTTP 503: high demand"))
    }

    @Test
    fun universalDownloader_detectsPlatformsAndYouTubeId() {
        assertEquals(VideoPlatform.BILIBILI, UniversalVideoDownloader.detectPlatform("https://www.bilibili.com/video/BV1xx411c7mD/"))
        assertEquals(VideoPlatform.BILIBILI, UniversalVideoDownloader.detectPlatform("https://b23.tv/abc123"))
        assertEquals(VideoPlatform.YOUTUBE, UniversalVideoDownloader.detectPlatform("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(VideoPlatform.YOUTUBE, UniversalVideoDownloader.detectPlatform("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals(VideoPlatform.TIKTOK, UniversalVideoDownloader.detectPlatform("https://vm.tiktok.com/ZM123456/"))
        assertEquals(VideoPlatform.INSTAGRAM, UniversalVideoDownloader.detectPlatform("https://www.instagram.com/reel/abc123/"))
        assertEquals(VideoPlatform.FACEBOOK, UniversalVideoDownloader.detectPlatform("https://fb.watch/xyz/"))
        assertEquals(VideoPlatform.X_TWITTER, UniversalVideoDownloader.detectPlatform("https://x.com/user/status/123"))
        assertEquals(VideoPlatform.DIRECT_MP4, UniversalVideoDownloader.detectPlatform("https://cdn.example.com/movie.mp4?token=1"))

        assertEquals("dQw4w9WgXcQ", UniversalVideoDownloader.extractYouTubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=12s"))
        assertEquals("dQw4w9WgXcQ", UniversalVideoDownloader.extractYouTubeVideoId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", UniversalVideoDownloader.extractYouTubeVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
    }

    @Test
    fun ffmpegArgs_useFastProbeAndZeroReencodeFlags() {
        val splitArgs = FfmpegNativeTools.buildSplitArgs("/sdcard/in.mp4", "saf:123", 10_000L, 60_000L).toList()
        assertTrue(splitArgs.contains("-nostdin"))
        assertTrue(splitArgs.contains("-threads"))
        assertTrue(splitArgs.contains("-probesize"))
        assertTrue(splitArgs.contains("copy"))
        assertFalse(splitArgs.contains("+faststart"))

        val combineArgs = FfmpegNativeTools.buildCombineArgs("/tmp/list.txt", "saf:456").toList()
        assertTrue(combineArgs.contains("-nostdin"))
        assertTrue(combineArgs.contains("-threads"))
        assertTrue(combineArgs.contains("-probesize"))
        assertTrue(combineArgs.contains("copy"))
        assertFalse(combineArgs.contains("+faststart"))
    }

    @Test
    fun normalizeServerUrl_handlesSchemesAndSlashes() {
        assertEquals(null, UniversalVideoDownloader.normalizeServerUrl(""))
        assertEquals(null, UniversalVideoDownloader.normalizeServerUrl("   "))
        assertEquals("https://my-dl.onrender.com", UniversalVideoDownloader.normalizeServerUrl("my-dl.onrender.com/"))
        assertEquals("https://my-dl.onrender.com", UniversalVideoDownloader.normalizeServerUrl("  https://my-dl.onrender.com///  "))
        assertEquals("http://127.0.0.1:8080", UniversalVideoDownloader.normalizeServerUrl("http://127.0.0.1:8080/"))
    }
}
