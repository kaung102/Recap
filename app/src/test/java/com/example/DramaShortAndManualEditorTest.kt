package com.example

import com.example.data.remote.HookClipPlan
import com.example.data.remote.HookPlannerService
import com.example.media.ManualEditorMath
import com.example.media.TrimCutRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DramaShortAndManualEditorTest {

    @Test
    fun buildDramaShortRange_picksContinuousWindowAtRequestedStart() {
        val total = 90 * 60_000L // 90 min
        val start = 50 * 60_000L // 50 min
        val dur = 3 * 60_000L    // 3 min
        val (s, e) = HookPlannerService.buildDramaShortRange(start, dur, total)
        assertEquals(start, s)
        assertEquals(start + dur, e)
    }

    @Test
    fun buildDramaShortRange_clampsNearEndOfVideo() {
        val total = 10 * 60_000L
        val (s, e) = HookPlannerService.buildDramaShortRange(
            startMs = 9 * 60_000L,
            durationMs = 3 * 60_000L,
            totalDurationMs = total,
        )
        assertEquals(7 * 60_000L, s)
        assertEquals(total, e)
    }

    @Test
    fun normalizeDramaShortClips_enforcesSingleSelectionAndTargetDuration() {
        val planner = HookPlannerService()
        val raw = listOf(
            HookClipPlan("a", 120_000L, 140_000L, "Scene A", "Peak 1", enabled = true),
            HookClipPlan("b", 300_000L, 320_000L, "Scene B", "Peak 2", enabled = true),
            HookClipPlan("c", 600_000L, 620_000L, "Scene C", "Peak 3", enabled = false),
        )
        val normalized = planner.normalizeDramaShortClips(
            clips = raw,
            totalDurationMs = 20 * 60_000L,
            targetDurationMs = 180_000L,
        )
        assertEquals(3, normalized.size)
        assertTrue(normalized[0].enabled)
        assertFalse(normalized[1].enabled)
        assertFalse(normalized[2].enabled)
        assertEquals(180_000L, normalized[0].durationMs)
        assertEquals(120_000L, normalized[0].startMs)
    }

    @Test
    fun buildDramaShortFallbackClips_centersPrimaryClipAtHalfway() {
        val planner = HookPlannerService()
        val total = 60 * 60_000L
        val clips = planner.buildDramaShortFallbackClips(
            totalDurationMs = total,
            targetDurationMs = 3 * 60_000L,
            cues = emptyList(),
        )
        assertEquals(3, clips.size)
        assertTrue(clips[0].enabled)
        assertFalse(clips[1].enabled)
        assertEquals(30 * 60_000L, clips[0].startMs)
        assertEquals(33 * 60_000L, clips[0].endMs)
    }

    @Test
    fun computeKeptSegments_emptyCutsReturnsFullVideo() {
        val kept = ManualEditorMath.computeKeptSegments(60_000L, emptyList())
        assertEquals(listOf(0L to 60_000L), kept)
    }

    @Test
    fun computeKeptSegments_middleCutSplitsCleanly() {
        val kept = ManualEditorMath.computeKeptSegments(
            totalDurationMs = 60_000L,
            cutRanges = listOf(TrimCutRange("c1", 20_000L, 35_000L)),
        )
        assertEquals(listOf(0L to 20_000L, 35_000L to 60_000L), kept)
        assertEquals(45_000L, ManualEditorMath.computeTotalKeptDurationMs(60_000L, listOf(TrimCutRange("c1", 20_000L, 35_000L))))
        assertEquals(15_000L, ManualEditorMath.computeTotalCutDurationMs(60_000L, listOf(TrimCutRange("c1", 20_000L, 35_000L))))
    }

    @Test
    fun computeKeptSegments_mergesOverlappingAndAdjacentCuts() {
        val cuts = listOf(
            TrimCutRange("c1", 10_000L, 25_000L),
            TrimCutRange("c2", 20_000L, 30_000L),
            TrimCutRange("c3", 30_000L, 40_000L),
        )
        val kept = ManualEditorMath.computeKeptSegments(60_000L, cuts)
        assertEquals(listOf(0L to 10_000L, 40_000L to 60_000L), kept)
    }

    @Test
    fun computeKeptSegments_fullCutReturnsEmptyAndDropsTinySlivers() {
        assertTrue(
            ManualEditorMath.computeKeptSegments(
                totalDurationMs = 10_000L,
                cutRanges = listOf(TrimCutRange("all", 0L, 10_000L)),
            ).isEmpty()
        )
        val kept = ManualEditorMath.computeKeptSegments(
            totalDurationMs = 10_000L,
            cutRanges = listOf(TrimCutRange("almost_start", 100L, 5_000L)),
        )
        assertEquals(listOf(5_000L to 10_000L), kept)
    }

    @Test
    fun formatTimeMs_formatsMinutesAndHours() {
        assertEquals("00:00", ManualEditorMath.formatTimeMs(0L))
        assertEquals("03:05", ManualEditorMath.formatTimeMs(185_000L))
        assertEquals("1:02:03", ManualEditorMath.formatTimeMs(3_723_000L))
    }
}
