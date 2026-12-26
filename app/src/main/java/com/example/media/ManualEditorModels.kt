package com.example.media

import android.net.Uri
import java.util.Locale

data class TrimCutRange(
    val id: String,
    val startMs: Long,
    val endMs: Long,
) {
    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)
}

data class ManualEditorExportResult(
    val uri: Uri,
    val fileName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val tookSeconds: Long,
    val keptClipCount: Int,
)

/**
 * Pure-Kotlin timeline math for the Manual Video Editor (cut-out unwanted ranges,
 * compute kept continuous segments, and format timestamps).
 */
object ManualEditorMath {
    const val MIN_KEPT_SEGMENT_MS = 250L
    const val MIN_CUT_DURATION_MS = 250L

    fun computeKeptSegments(
        totalDurationMs: Long,
        cutRanges: List<TrimCutRange>,
    ): List<Pair<Long, Long>> {
        val safeTotal = totalDurationMs.coerceAtLeast(0L)
        if (safeTotal <= 0L) return emptyList()
        if (cutRanges.isEmpty()) return listOf(0L to safeTotal)

        val normalizedCuts = cutRanges
            .mapNotNull { range ->
                val s = range.startMs.coerceIn(0L, safeTotal)
                val e = range.endMs.coerceIn(0L, safeTotal)
                if (e - s >= MIN_CUT_DURATION_MS) s to e else null
            }
            .sortedBy { it.first }

        if (normalizedCuts.isEmpty()) return listOf(0L to safeTotal)

        val merged = mutableListOf<Pair<Long, Long>>()
        for (cut in normalizedCuts) {
            val prev = merged.lastOrNull()
            if (prev == null) {
                merged.add(cut)
            } else if (cut.first <= prev.second) {
                merged[merged.lastIndex] = prev.first to maxOf(prev.second, cut.second)
            } else {
                merged.add(cut)
            }
        }

        val kept = mutableListOf<Pair<Long, Long>>()
        var cursor = 0L
        for ((cutStart, cutEnd) in merged) {
            if (cutStart - cursor >= MIN_KEPT_SEGMENT_MS) {
                kept.add(cursor to cutStart)
            }
            cursor = maxOf(cursor, cutEnd)
        }
        if (safeTotal - cursor >= MIN_KEPT_SEGMENT_MS) {
            kept.add(cursor to safeTotal)
        }
        return kept
    }

    fun computeTotalKeptDurationMs(
        totalDurationMs: Long,
        cutRanges: List<TrimCutRange>,
    ): Long = computeKeptSegments(totalDurationMs, cutRanges).sumOf { (s, e) -> (e - s).coerceAtLeast(0L) }

    fun computeTotalCutDurationMs(
        totalDurationMs: Long,
        cutRanges: List<TrimCutRange>,
    ): Long = (totalDurationMs.coerceAtLeast(0L) - computeTotalKeptDurationMs(totalDurationMs, cutRanges)).coerceAtLeast(0L)

    fun formatTimeMs(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }
}
