package com.example

import com.example.data.remote.DownloadFormatUtils
import com.example.data.remote.DownloadSplitMode
import com.example.data.remote.GeminiThumbnailService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadQueueAndThumbnailFixTest {

    @Test
    fun formatMb_handlesZeroKbMbAndLargeMb() {
        assertEquals("0 MB", DownloadFormatUtils.formatMb(0L))
        assertEquals("512 KB", DownloadFormatUtils.formatMb(512L * 1024L))
        assertEquals("2.5 MB", DownloadFormatUtils.formatMb((2.5 * 1024 * 1024).toLong()))
        assertEquals("142 MB", DownloadFormatUtils.formatMb(142L * 1024L * 1024L))
    }

    @Test
    fun formatSpeed_and_formatEta_produceReadableLabels() {
        assertEquals("", DownloadFormatUtils.formatSpeed(0L))
        assertEquals("450 KB/s", DownloadFormatUtils.formatSpeed(450L * 1024L))
        assertEquals("3.2 MB/s", DownloadFormatUtils.formatSpeed((3.2 * 1024 * 1024).toLong()))

        assertEquals("", DownloadFormatUtils.formatEta(0L))
        assertEquals("42s left", DownloadFormatUtils.formatEta(42L))
        assertEquals("3m left", DownloadFormatUtils.formatEta(185L))
        assertEquals("1h 12m left", DownloadFormatUtils.formatEta(4320L))
    }

    @Test
    fun parseClockSeconds_supportsSecMmSsAndHhMmSs() {
        assertEquals(0, DownloadFormatUtils.parseClockSeconds(""))
        assertEquals(0, DownloadFormatUtils.parseClockSeconds("bad"))
        assertEquals(45, DownloadFormatUtils.parseClockSeconds("45"))
        assertEquals(135, DownloadFormatUtils.parseClockSeconds("2:15"))
        assertEquals(3723, DownloadFormatUtils.parseClockSeconds("1:02:03"))
    }

    @Test
    fun parseContentRangeTotal_extractsValidTotals() {
        assertEquals(123456L, DownloadFormatUtils.parseContentRangeTotal("bytes 100-999/123456"))
        assertEquals(-1L, DownloadFormatUtils.parseContentRangeTotal("bytes 0-100/*"))
        assertEquals(-1L, DownloadFormatUtils.parseContentRangeTotal(null))
    }

    @Test
    fun computeSplitRangesMs_handlesAllModes() {
        val thirtyMin = 30L * 60_000L

        assertTrue(
            DownloadFormatUtils.computeSplitRangesMs(
                durationMs = thirtyMin,
                mode = DownloadSplitMode.BY_EPISODE,
                splitMinutes = 10,
                customStartSec = 0,
                customEndSec = 0,
            ).isEmpty(),
        )

        val chunks = DownloadFormatUtils.computeSplitRangesMs(
            durationMs = thirtyMin,
            mode = DownloadSplitMode.EVERY_N_MINUTES,
            splitMinutes = 10,
            customStartSec = 0,
            customEndSec = 0,
        )
        assertEquals(3, chunks.size)
        assertEquals(0L to 600_000L, chunks[0])
        assertEquals(600_000L to 1_200_000L, chunks[1])
        assertEquals(1_200_000L to 1_800_000L, chunks[2])

        val trimmed = DownloadFormatUtils.computeSplitRangesMs(
            durationMs = thirtyMin,
            mode = DownloadSplitMode.CUSTOM_RANGE,
            splitMinutes = 10,
            customStartSec = 60,
            customEndSec = 300,
        )
        assertEquals(listOf(60_000L to 300_000L), trimmed)

        val fullRange = DownloadFormatUtils.computeSplitRangesMs(
            durationMs = thirtyMin,
            mode = DownloadSplitMode.CUSTOM_RANGE,
            splitMinutes = 10,
            customStartSec = 0,
            customEndSec = 0,
        )
        assertTrue(fullRange.isEmpty())
    }

    @Test
    fun stripNegativeDirectivesForFlux_removesNegativeLinesAndCapsLength() {
        val service = GeminiThumbnailService()
        val raw = """
            STRICT VISUAL STYLE CONTROL – AZM RECAP
            IMPORTANT: DO NOT COPY THE VISUAL STYLE OF A REALISTIC VIDEO GAME POSTER.
            NO TEXT, NO WATERMARK, NO LOGOS
            Vibrant 3D Chinese donghua fantasy cultivator casting blue lightning surrounded by glowing wolves, dramatic cinematic rim lighting.
        """.trimIndent()
        val cleaned = service.stripNegativeDirectivesForFlux(raw)
        assertFalse(cleaned.contains("DO NOT", ignoreCase = true))
        assertFalse(cleaned.contains("NO TEXT", ignoreCase = true))
        assertTrue(cleaned.contains("donghua", ignoreCase = true))
        assertTrue(cleaned.length <= 480)
    }
}
