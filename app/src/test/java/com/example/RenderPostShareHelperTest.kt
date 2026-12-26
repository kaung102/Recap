package com.example

import com.example.data.local.SegmentEntity
import com.example.util.RenderPostShareHelper
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderPostShareHelperTest {

    @Test
    fun buildStorySummary_prefersTranslatedMyanmarLinesAndDeduplicates() {
        val segments = listOf(
            SegmentEntity(projectId = 1L, orderIndex = 1, startMs = 1000L, endMs = 3000L, sourceText = "Second line", translatedText = "သူက အမှန်တရားကို သိသွားခဲ့တယ်။"),
            SegmentEntity(projectId = 1L, orderIndex = 0, startMs = 0L, endMs = 1000L, sourceText = "First line", translatedText = "မင်းသားလေးဟာ ငယ်ငယ်တည်းက ဒုက္ခရောက်ခဲ့တယ်။"),
            SegmentEntity(projectId = 1L, orderIndex = 2, startMs = 3000L, endMs = 5000L, sourceText = "Duplicate", translatedText = "သူက အမှန်တရားကို သိသွားခဲ့တယ်။"),
        )
        val summary = RenderPostShareHelper.buildStorySummary("drama_ep1.mp4", segments)
        assertTrue(summary.startsWith("မင်းသားလေးဟာ"))
        assertTrue(summary.contains("သူက အမှန်တရားကို သိသွားခဲ့တယ်။"))
        assertFalse(summary.contains("First line"))
    }

    @Test
    fun buildStorySummary_fallsBackToSourceTextWhenUntranslated() {
        val summary = RenderPostShareHelper.buildStorySummary(
            projectTitle = "my_movie.mp4",
            translatedLines = listOf("", "  "),
            sourceLines = listOf("A hero rises from nothing."),
        )
        assertTrue(summary.contains("A hero rises from nothing."))
    }

    @Test
    fun buildChatGptThumbnailPrompt_includesTitleSummaryAndAllThreeDeliverables() {
        val prompt = RenderPostShareHelper.buildChatGptThumbnailPrompt(
            projectTitle = "system_god_ep1.mp4",
            storySummary = "သူက System စွမ်းအားရပြီး နတ်ဘုရားဖြစ်လာခဲ့တယ်။",
        )
        assertTrue(prompt.contains("Thumbnail"))
        assertTrue(prompt.contains("ခေါင်းစဉ်"))
        assertTrue(prompt.contains("Description"))
        assertTrue(prompt.contains("system god ep1"))
        assertTrue(prompt.contains("System စွမ်းအား"))
    }

    @Test
    fun buildTitleAndDescription_formatsHashtagsAndCleanTitle() {
        val block = RenderPostShareHelper.buildTitleAndDescription(
            projectTitle = "hidden_boss_01.mp4",
            storySummary = "မင်းသမီးကို လျှော့တွက်မိတဲ့ လူတွေ အံ့သြသွားကြတယ်။",
        )
        assertTrue(block.contains("hidden boss 01"))
        assertTrue(block.contains("မင်းသမီးကို လျှော့တွက်မိတဲ့"))
        assertTrue(block.contains("#MovieRecap"))
    }
}
