package com.example

import com.example.ui.screens.computeEpisodeRanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeMakerRangeTest {

    @Test
    fun `splits 95 minute video into arbitrary 25 minute episodes`() {
        val ranges = computeEpisodeRanges(durationMs = 95L * 60_000L, chunkMinutes = 25)
        assertEquals(4, ranges.size)
        assertEquals(0L to 25L * 60_000L, ranges[0])
        assertEquals(25L * 60_000L to 50L * 60_000L, ranges[1])
        assertEquals(50L * 60_000L to 75L * 60_000L, ranges[2])
        assertEquals(75L * 60_000L to 95L * 60_000L, ranges[3])
    }

    @Test
    fun `supports single minute and 60 minute splits`() {
        val oneMin = computeEpisodeRanges(durationMs = 3L * 60_000L, chunkMinutes = 1)
        assertEquals(3, oneMin.size)

        val hour = computeEpisodeRanges(durationMs = 130L * 60_000L, chunkMinutes = 60)
        assertEquals(3, hour.size)
        assertEquals(120L * 60_000L to 130L * 60_000L, hour.last())
    }

    @Test
    fun `handles invalid or zero chunk minutes and skips sub-second trailing tail`() {
        assertTrue(computeEpisodeRanges(durationMs = 10L * 60_000L, chunkMinutes = 0).isEmpty())
        assertTrue(computeEpisodeRanges(durationMs = 0L, chunkMinutes = 15).isEmpty())

        val tailSkipped = computeEpisodeRanges(durationMs = 20L * 60_000L + 500L, chunkMinutes = 20)
        assertEquals(1, tailSkipped.size)
        assertEquals(0L to 20L * 60_000L, tailSkipped[0])
    }
}
