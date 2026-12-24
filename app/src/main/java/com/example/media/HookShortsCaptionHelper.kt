package com.example.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.max

data class HookLocalCaptionCue(
    val startUs: Long,
    val endUs: Long,
    val text: String,
)

/**
 * Helper for engaging Shorts-style Hook Mode captions:
 * - Maps original full-recap subtitle cues onto each extracted hook clip's local [0..clipDurUs] clock.
 * - Splits cues into punchy pop-in phrases (1–2 words for Latin/English or short rhythmic Burmese phrases).
 * - Renders bold white text with a thick black outline (zero box clutter) inspired by viral Movie Recap Shorts.
 */
object HookShortsCaptionHelper {

    fun buildLocalPopCaptionsForClip(
        allCues: List<SubtitleCue>,
        clipSourceStartMs: Long,
        clipSourceEndMs: Long,
        clipMaxDurationMs: Long = clipSourceEndMs - clipSourceStartMs,
    ): List<HookLocalCaptionCue> {
        if (allCues.isEmpty() || clipSourceEndMs <= clipSourceStartMs) return emptyList()
        val srcStartUs = clipSourceStartMs * 1_000L
        val srcEndUs = clipSourceEndMs * 1_000L
        val maxLocalUs = clipMaxDurationMs.coerceAtLeast(100L) * 1_000L

        val localOut = mutableListOf<HookLocalCaptionCue>()
        for (cue in allCues) {
            if (cue.endUs <= srcStartUs || cue.startUs >= srcEndUs) continue
            val clippedStartUs = max(cue.startUs, srcStartUs) - srcStartUs
            val clippedEndUs = minOf(cue.endUs, srcEndUs, srcStartUs + maxLocalUs) - srcStartUs
            if (clippedEndUs <= clippedStartUs + 80_000L) continue

            val clean = cue.text.replace('\n', ' ').replace('\u001E', ' ').trim()
            if (clean.isEmpty()) continue
            val phrases = splitToPopPhrases(clean)
            if (phrases.isEmpty()) continue

            val totalWeight = phrases.sumOf { it.length.coerceAtLeast(1) }.toFloat()
            var cursorUs = clippedStartUs
            phrases.forEachIndexed { idx, phrase ->
                val frac = phrase.length.coerceAtLeast(1) / totalWeight
                val nextUs = if (idx == phrases.lastIndex) {
                    clippedEndUs
                } else {
                    (cursorUs + ((clippedEndUs - clippedStartUs) * frac).toLong())
                        .coerceAtLeast(cursorUs + 160_000L)
                        .coerceAtMost(clippedEndUs)
                }
                if (nextUs > cursorUs) {
                    localOut.add(HookLocalCaptionCue(cursorUs, nextUs, phrase))
                }
                cursorUs = nextUs
            }
        }
        return localOut
    }

    /**
     * Splits English/Latin lines into crisp 1–2 word punchy pop captions, and Burmese lines
     * into short rhythmic single-line chunks using [SubtitleChunker].
     */
    internal fun splitToPopPhrases(text: String): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        val hasMyanmar = clean.any { it in '\u1000'..'\u109F' }
        if (hasMyanmar) {
            return SubtitleChunker.splitIntoShortChunks(clean)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .ifEmpty { listOf(clean) }
        }
        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size <= 2) return listOf(words.joinToString(" ").uppercase())
        return words.chunked(2).map { it.joinToString(" ").uppercase() }
    }

    fun drawPopCaptionBitmap(
        text: String,
        typeface: Typeface,
        canvasWidth: Int = 1080,
        canvasHeight: Int = 260,
        isVertical916: Boolean = true,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT)

        val clean = text.trim()
        if (clean.isEmpty()) return bmp

        val hasMyanmar = clean.any { it in '\u1000'..'\u109F' }
        val baseSize = when {
            hasMyanmar && isVertical916 -> 56f
            hasMyanmar -> 46f
            isVertical916 -> 78f
            else -> 64f
        }
        val maxTextW = (canvasWidth * 0.90f).toInt()
        val effectiveTypeface = if (hasMyanmar) typeface else Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

        var textSize = baseSize
        val strokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeWidth = if (hasMyanmar) 11f else 15f
            this.textSize = textSize
            this.typeface = effectiveTypeface
        }
        var layout = StaticLayout.Builder
            .obtain(clean, 0, clean.length, strokePaint, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(4f, 1.08f)
            .setIncludePad(true)
            .setMaxLines(2)
            .build()

        // Auto-fit slightly if a Burmese phrase exceeds 2 lines
        while (layout.lineCount > 1 && textSize > 34f && !clean.contains(' ') && hasMyanmar) {
            textSize -= 4f
            strokePaint.textSize = textSize
            layout = StaticLayout.Builder
                .obtain(clean, 0, clean.length, strokePaint, maxTextW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(4f, 1.08f)
                .setIncludePad(true)
                .setMaxLines(2)
                .build()
        }

        val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            this.textSize = textSize
            this.typeface = effectiveTypeface
            setShadowLayer(12f, 0f, 5f, Color.argb(230, 0, 0, 0))
        }
        val fillLayout = StaticLayout.Builder
            .obtain(clean, 0, clean.length, fillPaint, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(4f, 1.08f)
            .setIncludePad(true)
            .setMaxLines(2)
            .build()

        val x = (canvasWidth - maxTextW) / 2f
        val y = ((canvasHeight - layout.height) / 2f).coerceAtLeast(8f)

        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        fillLayout.draw(canvas)
        canvas.restore()
        return bmp
    }
}
