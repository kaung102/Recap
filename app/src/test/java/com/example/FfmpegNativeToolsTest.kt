package com.example

import com.example.media.FfmpegNativeTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegNativeToolsTest {

    @Test
    fun buildSplitArgs_part1OmitsSeekAndUsesStreamCopy() {
        val args = FfmpegNativeTools.buildSplitArgs(
            inputParam = "saf:1",
            outputParam = "saf:2",
            startMs = 0L,
            endMs = 45_000L,
        )
        assertFalse(args.contains("-ss"))
        assertTrue(args.contains("-c"))
        assertTrue(args.contains("copy"))
        assertTrue(args.contains("-f"))
        assertTrue(args.contains("mp4"))
        assertEquals("45.000", args[args.indexOf("-t") + 1])
        assertEquals("saf:1", args[args.indexOf("-i") + 1])
        assertEquals("saf:2", args.last())
    }

    @Test
    fun buildSplitArgs_laterPartSeeksBeforeInput() {
        val args = FfmpegNativeTools.buildSplitArgs(
            inputParam = "saf:3",
            outputParam = "saf:4",
            startMs = 60_500L,
            endMs = 120_000L,
        )
        val ssIdx = args.indexOf("-ss")
        val inputIdx = args.indexOf("-i")
        assertTrue(ssIdx >= 0 && ssIdx < inputIdx)
        assertEquals("60.500", args[ssIdx + 1])
        assertEquals("59.500", args[args.indexOf("-t") + 1])
    }

    @Test
    fun buildCombineArgs_usesConcatDemuxerWithSafWhitelistAndNoFaststartRewrite() {
        val args = FfmpegNativeTools.buildCombineArgs(
            concatListPath = "/cache/list.txt",
            outputParam = "saf:9",
        )
        assertEquals("concat", args[args.indexOf("-f") + 1])
        assertEquals("file,saf,pipe,crypto,data", args[args.indexOf("-protocol_whitelist") + 1])
        assertEquals("copy", args[args.indexOf("-c") + 1])
        assertFalse(args.contains("+faststart"))
        assertEquals("saf:9", args.last())
    }

    @Test
    fun buildConcatManifest_escapesSingleQuotes() {
        val manifest = FfmpegNativeTools.buildConcatManifest(listOf("saf:1", "a'b.mp4"))
        assertEquals("file 'saf:1'\nfile 'a'\\''b.mp4'", manifest)
    }
}
