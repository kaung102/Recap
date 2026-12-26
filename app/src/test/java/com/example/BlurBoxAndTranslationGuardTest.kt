package com.example

import com.example.data.local.SegmentEntity
import com.example.data.local.TargetLanguage
import com.example.data.remote.GeminiTranslationService
import com.example.media.BlurBoxSpec
import com.example.media.OverlaySpec
import com.example.media.RenderStudioConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BlurBoxAndTranslationGuardTest {

    @Test
    fun snapEdgesSnapsFlushToAllFourFrameBounds() {
        val topLeftSnapped = BlurBoxSpec.snapEdges(0.01f, 0.012f, 0.40f, 0.20f)
        assertEquals(0f, topLeftSnapped[0], 0.0001f)
        assertEquals(0f, topLeftSnapped[1], 0.0001f)

        val bottomRightSnapped = BlurBoxSpec.snapEdges(0.60f, 0.80f, 0.39f, 0.19f)
        assertEquals(1f, bottomRightSnapped[0] + bottomRightSnapped[2], 0.0001f)
        assertEquals(1f, bottomRightSnapped[1] + bottomRightSnapped[3], 0.0001f)

        // Clamps overshoot cleanly within [0, 1]
        val clamped = BlurBoxSpec.snapEdges(-0.2f, 0.95f, 1.3f, 0.25f)
        assertEquals(0f, clamped[0], 0.0001f)
        assertEquals(1f, clamped[2], 0.0001f)
        assertTrue(clamped[1] + clamped[3] <= 1.0001f)
    }

    @Test
    fun renderStudioConfigSupportsUpToThreeBlurBoxesAddUpdateDeleteAndJsonRoundTrip() {
        var config = RenderStudioConfig(
            blurBox = BlurBoxSpec(enabled = true, left = 0f, top = 0.86f, width = 1f, height = 0.14f, blurStrength = 28)
        )
        assertTrue(config.canAddBlurBox)
        assertEquals(1, config.allBlurBoxes.size)

        config = config.addBlurBox()
        assertEquals(2, config.allBlurBoxes.size)
        assertTrue(config.canAddBlurBox)

        config = config.addBlurBox()
        assertEquals(3, config.allBlurBoxes.size)
        assertFalse(config.canAddBlurBox)

        // Adding beyond max 3 is a no-op
        config = config.addBlurBox()
        assertEquals(3, config.allBlurBoxes.size)

        // Update 2nd box by id
        val secondId = config.allBlurBoxes[1].id
        config = config.updateBlurBoxById(secondId) { it.copy(blurStrength = 35, top = 0f, height = 0.12f) }
        assertEquals(35, config.allBlurBoxes[1].safeBlur)

        // JSON round-trip preserves all 3 boxes and ids
        val restored = RenderStudioConfig.fromJson(config.toJson())
        assertEquals(3, restored.allBlurBoxes.size)
        assertEquals(35, restored.allBlurBoxes[1].safeBlur)
        assertEquals(0f, restored.allBlurBoxes[1].safeTop, 0.0001f)
        assertEquals(0.86f, restored.allBlurBoxes[0].safeTop, 0.0001f)

        // Delete primary box promotes extra box cleanly
        val afterDeletePrimary = restored.removeBlurBoxById(restored.blurBox.id)
        assertEquals(2, afterDeletePrimary.allBlurBoxes.size)
        assertEquals(secondId, afterDeletePrimary.blurBox.id)

        // Delete remaining boxes until 1 left, deleting last disables it
        val onlyOne = afterDeletePrimary.removeBlurBoxById(afterDeletePrimary.extraBlurBoxes.first().id)
        assertEquals(1, onlyOne.allBlurBoxes.size)
        val disabled = onlyOne.removeBlurBoxById(onlyOne.blurBox.id)
        assertEquals(1, disabled.allBlurBoxes.size)
        assertFalse(disabled.blurBox.enabled)
    }

    @Test
    fun legacySingleBlurBoxJsonStillLoadsCleanly() {
        val legacyJson = """{"blurBox":{"enabled":true,"left":0.1,"top":0.7,"width":0.8,"height":0.2,"blurStrength":18}}"""
        val cfg = RenderStudioConfig.fromJson(legacyJson)
        assertTrue(cfg.blurBox.enabled)
        assertEquals(BlurBoxSpec.DEFAULT_ID, cfg.blurBox.id)
        assertEquals(1, cfg.allBlurBoxes.size)
        assertEquals(18, cfg.blurBox.safeBlur)
    }

    @Test
    fun overlaySpecActiveBlurBoxesFiltersDisabledAndZeroBlurAndCapsAtThree() {
        val overlay = OverlaySpec(
            blurBox = BlurBoxSpec(id = "b1", enabled = true, blurStrength = 20),
            extraBlurBoxes = listOf(
                BlurBoxSpec(id = "b2", enabled = false, blurStrength = 25),
                BlurBoxSpec(id = "b3", enabled = true, blurStrength = 0),
                BlurBoxSpec(id = "b4", enabled = true, blurStrength = 30),
            ),
        )
        assertEquals(1, overlay.activeBlurBoxes.size)
        assertEquals("b1", overlay.activeBlurBoxes.first().id)
    }

    @Test
    fun translationGuardRejectsChineseLeftoversAndFlagsMissingBatches() {
        assertTrue(GeminiTranslationService.containsCjkCharacters("万界交易会现在开始"))
        assertTrue(GeminiTranslationService.containsCjkCharacters("သူက 你好 လို့ ပြောလိုက်တယ်"))
        assertFalse(GeminiTranslationService.containsCjkCharacters("ကမ္ဘာပေါင်းစုံ ကုန်သွယ်ရေးပွဲတော်ကြီး စတင်လိုက်ပြီ။"))

        // Pure Chinese or mixed Burmese+Chinese must be rejected for Myanmar target
        assertFalse(
            GeminiTranslationService.isValidTargetTranslation(
                translatedRaw = "万界交易会现在开始!",
                sourceRaw = "万界交易会现在开始!",
                targetLanguage = TargetLanguage.MYANMAR,
            )
        )
        assertFalse(
            GeminiTranslationService.isValidTargetTranslation(
                translatedRaw = "သူက 交易 လုပ်နေတယ်",
                sourceRaw = "He is trading",
                targetLanguage = TargetLanguage.MYANMAR,
            )
        )
        assertTrue(
            GeminiTranslationService.isValidTargetTranslation(
                translatedRaw = "သူက ကုန်သွယ်မှု လုပ်နေတယ်",
                sourceRaw = "He is trading",
                targetLanguage = TargetLanguage.MYANMAR,
            )
        )

        val segs = listOf(
            SegmentEntity(projectId = 1, orderIndex = 0, startMs = 0, endMs = 1000, sourceText = "Hello", translatedText = "မင်္ဂလာပါ"),
            SegmentEntity(projectId = 1, orderIndex = 1, startMs = 1000, endMs = 2000, sourceText = "Start", translatedText = "万界交易会"),
            SegmentEntity(projectId = 1, orderIndex = 2, startMs = 2000, endMs = 3000, sourceText = "Bye", translatedText = "နှုတ်ဆက်ပါတယ်"),
            SegmentEntity(projectId = 1, orderIndex = 3, startMs = 3000, endMs = 4000, sourceText = "Wait", translatedText = ""),
        )
        val batches = GeminiTranslationService.findContiguousMissingBatches(segs, TargetLanguage.MYANMAR)
        assertEquals(listOf(listOf(1), listOf(3)), batches)
    }
}
