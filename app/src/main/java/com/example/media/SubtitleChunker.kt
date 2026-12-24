package com.example.media

import java.text.BreakIterator
import java.util.Locale

data class TimedSubtitleChunk(
    val text: String,
    val startUs: Long,
    val endUs: Long,
)

/**
 * Splits Burmese (and mixed) narration text into grapheme-safe short subtitle chunks
 * with zero character loss and proportional timing across a clip's spoken duration.
 */
object SubtitleChunker {

    const val DEFAULT_SHORT_CHUNK_MAX_GRAPHEMES = 12

    private val MYANMAR_COMBINING_RANGES = listOf(
        0x102B..0x103E,
        0x1056..0x1059,
        0x105E..0x1060,
        0x1062..0x1064,
        0x1067..0x106D,
        0x1071..0x1074,
        0x1082..0x108D,
        0x108F..0x108F,
        0x109A..0x109D,
        0xAA7B..0xAA7D,
    )

    private val BREAK_PUNCTUATION = setOf('၊', '။', ',', '.', '!', '?', ';', ':', '…')

    private val MYANMAR_PHRASE_ENDINGS = listOf(
        "ပြီးတော့", "ဒါပေမယ့်", "ဒါပေမဲ့", "ပြီး", "တော့", "လို့", "မို့",
        "တယ်", "မယ်", "ပြီ", "ပါ", "နဲ့", "မှာ", "ကို", "က", "တဲ့", "ပဲ", "ဘဲ",
    )

    private val NUMBER_UNIT_PREFIXES = listOf(
        "သိန်း", "ထောင်", "သန်း", "ရာ", "ဆယ်", "ကုဋေ", "ကျော်", "အထိ",
        "ခု", "ယောက်", "ကောင်", "လုံး", "ကြိမ်", "မိနစ်", "စက္ကန့်", "နာရီ", "ရက်", "နှစ်", "မီတာ", "ရာခိုင်နှုန်း",
    )

    private fun isDigitGrapheme(g: String): Boolean {
        val ch = g.lastOrNull() ?: return false
        return ch in '0'..'9' || ch in '\u1040'..'\u1049'
    }

    private fun isNumberUnitBoundary(graphemes: List<String>, breakIdx: Int): Boolean {
        if (breakIdx <= 0 || breakIdx >= graphemes.size) return false
        var left = breakIdx - 1
        while (left >= 0 && graphemes[left].isBlank()) left--
        if (left < 0 || !isDigitGrapheme(graphemes[left])) return false
        var right = breakIdx
        while (right < graphemes.size && graphemes[right].isBlank()) right++
        if (right >= graphemes.size) return false
        val tail = graphemes.subList(right, (right + 6).coerceAtMost(graphemes.size)).joinToString("")
        return NUMBER_UNIT_PREFIXES.any { tail.startsWith(it) }
    }

    /**
     * Splits a top English subtitle line into [targetCount] crisp, readable phrases
     * so a multi-sentence English line never towers over a short Burmese chunk.
     */
    fun splitEnglishToMatchCount(englishText: String, targetCount: Int): List<String> {
        val clean = englishText.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        if (targetCount <= 1) return listOf(clean)

        val words = clean.split(' ').filter { it.isNotBlank() }
        if (words.size <= 3) return List(targetCount) { clean }

        // If word count >= targetCount, split evenly preferring sentence/comma boundaries.
        val groups = targetCount.coerceAtMost(words.size)
        val result = ArrayList<String>(groups)
        var start = 0
        for (i in 0 until groups) {
            val remainingGroups = groups - i
            if (remainingGroups == 1) {
                result.add(words.subList(start, words.size).joinToString(" "))
                break
            }
            val remainingWords = words.size - start
            val ideal = (remainingWords.toFloat() / remainingGroups.toFloat()).toInt().coerceAtLeast(1)
            val maxEnd = (words.size - (remainingGroups - 1)).coerceAtLeast(start + 1)
            val targetEnd = (start + ideal).coerceIn(start + 1, maxEnd)
            val searchStart = (targetEnd - 2).coerceAtLeast(start + 1)
            val searchEnd = (targetEnd + 2).coerceAtMost(maxEnd)
            var chosen = targetEnd
            for (cand in searchEnd downTo searchStart) {
                val lastChar = words[cand - 1].lastOrNull() ?: continue
                if (lastChar == '.' || lastChar == '!' || lastChar == '?' || lastChar == ',' || lastChar == ';') {
                    chosen = cand
                    break
                }
            }
            result.add(words.subList(start, chosen).joinToString(" "))
            start = chosen
        }
        return if (result.size == targetCount) {
            result
        } else {
            // Pad by repeating last segment only when English has fewer words than Burmese chunks
            List(targetCount) { idx -> result[idx.coerceAtMost(result.lastIndex)] }
        }
    }

    fun buildTimedChunks(
        text: String,
        totalDurationUs: Long,
        shortChunks: Boolean,
        maxGraphemes: Int = DEFAULT_SHORT_CHUNK_MAX_GRAPHEMES,
    ): List<TimedSubtitleChunk> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        val safeTotalUs = totalDurationUs.coerceAtLeast(100_000L)

        if (!shortChunks) {
            return listOf(TimedSubtitleChunk(text = clean, startUs = 0L, endUs = safeTotalUs))
        }

        val pieces = splitIntoShortChunks(clean, maxGraphemes)
        if (pieces.isEmpty()) return emptyList()
        if (pieces.size == 1) {
            return listOf(TimedSubtitleChunk(text = pieces[0], startUs = 0L, endUs = safeTotalUs))
        }

        val weights = pieces.map { piece ->
            val gCount = splitGraphemes(piece).size.coerceAtLeast(1).toDouble()
            val pauseBonus = if (piece.any { it == '၊' || it == '။' || it == '.' || it == ',' || it == '?' || it == '!' }) {
                1.5
            } else {
                0.0
            }
            gCount + pauseBonus
        }
        val totalWeight = weights.sum().coerceAtLeast(1.0)

        val result = ArrayList<TimedSubtitleChunk>(pieces.size)
        var cursorUs = 0L
        for (i in pieces.indices) {
            val endUs = if (i == pieces.lastIndex) {
                safeTotalUs
            } else {
                val share = ((weights[i] / totalWeight) * safeTotalUs).toLong().coerceAtLeast(80_000L)
                val maxAllowed = safeTotalUs - ((pieces.lastIndex - i) * 60_000L)
                (cursorUs + share).coerceIn(cursorUs + 60_000L, maxOf(cursorUs + 60_000L, maxAllowed))
            }
            result.add(
                TimedSubtitleChunk(
                    text = pieces[i],
                    startUs = cursorUs,
                    endUs = endUs,
                )
            )
            cursorUs = endUs
        }
        return result
    }

    /**
     * Splits [text] into readable short chunks without ever dropping text or slicing
     * inside a Myanmar combining cluster. Concatenating the returned chunks (ignoring
     * whitespace differences) preserves 100% of the original text.
     */
    fun splitIntoShortChunks(
        text: String,
        maxGraphemes: Int = DEFAULT_SHORT_CHUNK_MAX_GRAPHEMES,
    ): List<String> {
        val normalized = text.replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty()) return emptyList()

        val safeMax = maxGraphemes.coerceIn(8, 48)
        val graphemes = splitGraphemes(normalized)
        if (graphemes.size <= safeMax) return listOf(normalized)

        val chunks = mutableListOf<String>()
        var start = 0
        while (start < graphemes.size) {
            val remaining = graphemes.size - start
            if (remaining <= safeMax) {
                val tail = graphemes.subList(start, graphemes.size).joinToString("").trim()
                if (tail.isNotEmpty()) chunks.add(tail)
                break
            }

            val hardEnd = start + safeMax
            val minBreak = start + (safeMax / 2).coerceAtLeast(4)
            val breakIdx = findBestBreakIndex(graphemes, start, minBreak, hardEnd)
            val piece = graphemes.subList(start, breakIdx).joinToString("").trim()
            if (piece.isNotEmpty()) {
                chunks.add(piece)
            }
            start = breakIdx
            while (start < graphemes.size && graphemes[start].isBlank()) {
                start++
            }
        }

        // Merge tiny orphan trailing chunk into the previous one only if it still stays single-line concise
        if (chunks.size >= 2) {
            val lastG = splitGraphemes(chunks.last()).size
            val prevG = splitGraphemes(chunks[chunks.size - 2]).size
            if (lastG <= 4 && prevG + lastG + 1 <= safeMax + 2) {
                val merged = "${chunks[chunks.size - 2]} ${chunks.last()}".replace(Regex("\\s+"), " ").trim()
                chunks[chunks.size - 2] = merged
                chunks.removeAt(chunks.lastIndex)
            }
        }

        return chunks
    }

    private fun findBestBreakIndex(
        graphemes: List<String>,
        start: Int,
        minBreak: Int,
        hardEnd: Int,
    ): Int {
        // 1. Prefer punctuation break in the upper half (searching right-to-left for fullest chunk)
        for (i in hardEnd downTo minBreak) {
            val prevChar = graphemes[i - 1].lastOrNull() ?: continue
            if (prevChar in BREAK_PUNCTUATION) return i
        }
        // 2. Prefer whitespace break in the upper half (never separating a number from its Burmese unit)
        for (i in hardEnd downTo minBreak) {
            if (isNumberUnitBoundary(graphemes, i)) continue
            if (graphemes[i - 1].isBlank() || (i < graphemes.size && graphemes[i].isBlank())) {
                return i
            }
        }
        // 3. Look slightly ahead (up to +4 graphemes) for a nearby space or punctuation
        val lookAheadLimit = (hardEnd + 4).coerceAtMost(graphemes.size)
        for (i in hardEnd + 1..lookAheadLimit) {
            val prevChar = graphemes[i - 1].lastOrNull()
            if (prevChar != null && prevChar in BREAK_PUNCTUATION) return i
            if (isNumberUnitBoundary(graphemes, i)) continue
            if (i < graphemes.size && graphemes[i].isBlank()) return i
        }
        // 4. Prefer breaking right after a natural Myanmar phrase ending particle
        val windowStr = graphemes.subList(start, hardEnd).joinToString("")
        var bestPhraseIdx = -1
        for (particle in MYANMAR_PHRASE_ENDINGS) {
            val pos = windowStr.lastIndexOf(particle)
            if (pos >= 0) {
                val endCharOffset = pos + particle.length
                val gEnd = countGraphemesUpToCharOffset(graphemes, start, endCharOffset)
                if (gEnd in minBreak..hardEnd && gEnd > bestPhraseIdx) {
                    bestPhraseIdx = gEnd
                }
            }
        }
        if (bestPhraseIdx in minBreak..hardEnd) return bestPhraseIdx
        // 5. Safe grapheme boundary fallback
        return hardEnd
    }

    private fun countGraphemesUpToCharOffset(
        graphemes: List<String>,
        startIdx: Int,
        targetCharOffset: Int,
    ): Int {
        var chars = 0
        var idx = startIdx
        while (idx < graphemes.size && chars < targetCharOffset) {
            chars += graphemes[idx].length
            idx++
        }
        return idx
    }

    /**
     * Splits text into grapheme clusters keeping Myanmar virama stacks (U+1039 + C)
     * and combining vowel/tone marks attached to their base consonant.
     */
    fun splitGraphemes(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val raw = mutableListOf<String>()
        val it = BreakIterator.getCharacterInstance(Locale.US)
        it.setText(text)
        var s = it.first()
        var e = it.next()
        while (e != BreakIterator.DONE) {
            raw.add(text.substring(s, e))
            s = e
            e = it.next()
        }
        // Extra safety pass for JVM implementations that split Myanmar combining marks or virama stacks
        val merged = mutableListOf<String>()
        var i = 0
        while (i < raw.size) {
            val cur = raw[i]
            val firstCp = cur.codePointAt(0)
            if (merged.isNotEmpty() && isMyanmarCombining(firstCp)) {
                merged[merged.lastIndex] = merged.last() + cur
                i++
                continue
            }
            if (merged.isNotEmpty() && merged.last().endsWith('\u1039')) {
                merged[merged.lastIndex] = merged.last() + cur
                i++
                continue
            }
            merged.add(cur)
            i++
        }
        return merged
    }

    private fun isMyanmarCombining(codePoint: Int): Boolean {
        return MYANMAR_COMBINING_RANGES.any { codePoint in it }
    }
}
