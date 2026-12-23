package com.example.media

import android.content.Context
import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import com.example.data.local.SyncMode
import com.example.data.local.TranslationStyle
import com.example.ui.theme.DEFAULT_SUBTITLE_FONT_SIZE_PX
import com.example.ui.theme.DEFAULT_SUBTITLE_SHOW_BACKDROP
import com.example.ui.theme.MyanmarSubtitleFont
import java.io.File
import kotlin.math.pow

data class RenderSegmentTimeline(
    val segment: SegmentEntity,
    val videoStartMs: Long,
    val videoEndMs: Long,
    val audioDurationMs: Long,
    val speedFactor: Float,
    val subtitleText: String,
    val timelineStartUs: Long,
    val timelineEndUs: Long,
    val isOriginalGap: Boolean = false,
    val spokenDurationMs: Long = audioDurationMs,
)

data class RenderProgress(
    val percentage: Int,
    val stageLabel: String,
    val stage: RenderStage = RenderStage.AUDIO,
    val currentPart: Int = 0,
    val totalParts: Int = 0,
    val elapsedSec: Long = 0L,
    val etaSec: Long? = null,
    val isPaused: Boolean = false,
)

/**
 * Compatibility entry point delegating local rendering to [RenderRepository.runOnDeviceRender].
 */
class OnDeviceVideoRenderer(private val context: Context) {

    private var activeRepository: RenderRepository? = null

    companion object {
        fun semitonesToPitchFactor(semitones: Float): Float {
            val clamped = semitones.coerceIn(-5f, 5f)
            return 2.0.pow(clamped / 12.0).toFloat().coerceIn(0.6f, 1.6f)
        }
    }

    fun buildSyncedTimeline(
        project: ProjectEntity,
        segments: List<SegmentEntity>,
        syncMode: SyncMode,
        voiceSpeed: Float = 1.0f,
        keepOriginalVideo: Boolean = false,
        pauseBetweenLinesMs: Long = 0L,
        englishAboveBurmese: Boolean = false,
        englishOverrides: Map<Long, String> = emptyMap(),
    ): List<RenderSegmentTimeline> {
        val safeVoiceSpeed = voiceSpeed.coerceIn(0.75f, 1.45f)
        val safePauseMs = pauseBetweenLinesMs.coerceIn(0L, 1_500L)
        // Retell is continuous narrator recap style; Keep Original Video is strictly disabled in Retell mode.
        val effectiveKov = keepOriginalVideo && project.translationStyle != TranslationStyle.RETELL.name
        val validSegments = segments
            .filter {
                it.voiceAudioPath.isNotBlank() && File(it.voiceAudioPath).exists() && it.voiceDurationMs > 0L
            }
            .sortedBy { it.startMs }
        if (validSegments.isEmpty()) return emptyList()

        val totalProjectMs = maxOf(project.durationMs, validSegments.maxOf { it.endMs })
        val result = mutableListOf<RenderSegmentTimeline>()
        var cursorUs = 0L
        var cursorOrigMs = 0L
        val maxGapChunkMs = 20_000L

        fun appendOriginalGapChunks(gapStartMs: Long, gapEndMs: Long, templateSeg: SegmentEntity) {
            var pos = gapStartMs
            while (pos < gapEndMs) {
                val next = minOf(gapEndMs, pos + maxGapChunkMs)
                val durMs = (next - pos).coerceAtLeast(100L)
                val durUs = durMs * 1000L
                result.add(
                    RenderSegmentTimeline(
                        segment = templateSeg.copy(voiceAudioPath = ""),
                        videoStartMs = pos,
                        videoEndMs = next,
                        audioDurationMs = durMs,
                        speedFactor = 1.0f,
                        subtitleText = "",
                        timelineStartUs = cursorUs,
                        timelineEndUs = cursorUs + durUs,
                        isOriginalGap = true,
                        spokenDurationMs = 0L,
                    )
                )
                cursorUs += durUs
                pos = next
            }
        }

        for (index in validSegments.indices) {
            val seg = validSegments[index]
            val nextSeg = validSegments.getOrNull(index + 1)

            val rawStart = seg.startMs.coerceIn(0L, totalProjectMs.coerceAtLeast(seg.endMs))
            val origStart = if (effectiveKov) maxOf(cursorOrigMs, rawStart) else rawStart
            val origEnd = seg.endMs.coerceAtLeast(origStart + 500L).coerceAtMost(totalProjectMs.coerceAtLeast(origStart + 500L))
            val origDurMs = (origEnd - origStart).coerceAtLeast(500L)

            if (effectiveKov && origStart - cursorOrigMs >= 250L) {
                appendOriginalGapChunks(cursorOrigMs, origStart, seg)
            }

            val spokenAudioDurMs = (seg.voiceDurationMs.toFloat() / safeVoiceSpeed).toLong().coerceAtLeast(300L)
            val gapAfterToNextMs = if (nextSeg != null) (nextSeg.startMs - origEnd).coerceAtLeast(0L) else Long.MAX_VALUE
            val addNaturalPause = safePauseMs > 0L && nextSeg != null && (!effectiveKov || gapAfterToNextMs < 250L)
            val pauseMsThisSlot = if (addNaturalPause) safePauseMs else 0L
            val targetAudioDurMs = spokenAudioDurMs + pauseMsThisSlot

            val (clipStart, clipEnd, speed) = when (syncMode) {
                SyncMode.SMART_SPEED -> {
                    val rawSpeed = origDurMs.toFloat() / targetAudioDurMs.toFloat()
                    if (!effectiveKov) {
                        val clamped = rawSpeed.coerceIn(0.45f, 2.5f)
                        val maxSpanMs = (targetAudioDurMs * clamped).toLong().coerceAtLeast(300L)
                        val fittedEnd = minOf(origEnd, origStart + maxSpanMs)
                        Triple(origStart, fittedEnd, clamped)
                    } else {
                        val clamped = rawSpeed.coerceIn(0.45f, 2.2f)
                        Triple(origStart, origEnd, clamped)
                    }
                }
                SyncMode.TRIM_OR_HOLD -> {
                    val desiredEnd = origStart + targetAudioDurMs
                    val endClamped = if (origDurMs > targetAudioDurMs) {
                        desiredEnd
                    } else if (pauseMsThisSlot > 0L && desiredEnd <= totalProjectMs && (!effectiveKov || desiredEnd <= (nextSeg?.startMs ?: totalProjectMs))) {
                        desiredEnd
                    } else {
                        origEnd
                    }
                    Triple(origStart, endClamped, 1.0f)
                }
            }

            val effectiveVideoUs = (((clipEnd - clipStart) * 1000L) / speed).toLong().coerceAtLeast(300_000L)
            val audioUs = targetAudioDurMs * 1000L
            val segmentSlotUs = maxOf(effectiveVideoUs, audioUs)

            val subText = DualSubtitleHelper.format(
                sourceText = seg.sourceText,
                translatedText = seg.translatedText,
                englishAboveBurmese = englishAboveBurmese,
                englishOverride = englishOverrides[seg.id].orEmpty(),
            )
            result.add(
                RenderSegmentTimeline(
                    segment = seg,
                    videoStartMs = clipStart,
                    videoEndMs = clipEnd,
                    audioDurationMs = targetAudioDurMs,
                    speedFactor = speed,
                    subtitleText = subText,
                    timelineStartUs = cursorUs,
                    timelineEndUs = cursorUs + segmentSlotUs,
                    isOriginalGap = false,
                    spokenDurationMs = spokenAudioDurMs,
                )
            )
            cursorUs += segmentSlotUs
            if (effectiveKov) {
                cursorOrigMs = maxOf(cursorOrigMs, clipEnd)
            }
        }

        if (effectiveKov && totalProjectMs - cursorOrigMs >= 250L) {
            appendOriginalGapChunks(cursorOrigMs, totalProjectMs, validSegments.last())
        }
        return result
    }

    /**
     * Builds a continuous 1.0x timeline covering the entire video (including silent gaps)
     * for Subtitle Mode — no voiceover audio is required, and subtitles appear at their
     * exact original timestamps.
     */
    fun buildSubtitleTimeline(
        project: ProjectEntity,
        segments: List<SegmentEntity>,
        maxChunkMs: Long = 60_000L,
        englishAboveBurmese: Boolean = false,
        englishOverrides: Map<Long, String> = emptyMap(),
    ): List<RenderSegmentTimeline> {
        val sorted = segments
            .filter { it.endMs > it.startMs }
            .sortedBy { it.startMs }
        val totalMs = maxOf(project.durationMs, sorted.lastOrNull()?.endMs ?: 0L)
        if (totalMs <= 0L) return emptyList()

        val result = mutableListOf<RenderSegmentTimeline>()
        var cursorMs = 0L
        var cursorUs = 0L

        fun appendChunks(startMs: Long, endMs: Long, templateSeg: SegmentEntity, subtitleText: String) {
            var pos = startMs
            while (pos < endMs) {
                val next = minOf(endMs, pos + maxChunkMs)
                val durMs = (next - pos).coerceAtLeast(100L)
                val durUs = durMs * 1000L
                result.add(
                    RenderSegmentTimeline(
                        segment = templateSeg,
                        videoStartMs = pos,
                        videoEndMs = next,
                        audioDurationMs = durMs,
                        speedFactor = 1.0f,
                        subtitleText = subtitleText,
                        timelineStartUs = cursorUs,
                        timelineEndUs = cursorUs + durUs,
                    )
                )
                cursorUs += durUs
                pos = next
            }
        }

        val fallbackSeg = sorted.firstOrNull() ?: SegmentEntity(
            projectId = project.id,
            orderIndex = 0,
            startMs = 0L,
            endMs = totalMs,
            sourceText = "",
        )

        for (seg in sorted) {
            val s = seg.startMs.coerceIn(cursorMs, totalMs)
            val e = seg.endMs.coerceIn(s, totalMs)
            if (e - s < 150L) continue
            if (s - cursorMs >= 200L) {
                appendChunks(cursorMs, s, fallbackSeg.copy(voiceAudioPath = ""), "")
            }
            val subText = DualSubtitleHelper.format(
                sourceText = seg.sourceText,
                translatedText = seg.translatedText,
                englishAboveBurmese = englishAboveBurmese,
                englishOverride = englishOverrides[seg.id].orEmpty(),
            )
            appendChunks(s, e, seg.copy(voiceAudioPath = ""), subText)
            cursorMs = e
        }

        if (totalMs - cursorMs >= 200L) {
            appendChunks(cursorMs, totalMs, fallbackSeg.copy(voiceAudioPath = ""), "")
        }

        return result
    }

    suspend fun renderRecapVideo(
        project: ProjectEntity,
        segments: List<SegmentEntity>,
        syncMode: SyncMode,
        burnSubtitles: Boolean,
        subtitleFontId: String = MyanmarSubtitleFont.NOTO_SANS.id,
        subtitleFontSizePx: Float = DEFAULT_SUBTITLE_FONT_SIZE_PX,
        showSubtitleBackdrop: Boolean = DEFAULT_SUBTITLE_SHOW_BACKDROP,
        originalAudioVolume: Float,
        targetHeight: Int?,
        voiceSpeed: Float = 1.0f,
        voicePitchSemitones: Float = 0f,
        preferHevc: Boolean = false,
        normalizeVoiceLoudness: Boolean = true,
        outputFile: File,
        onProgress: (RenderProgress) -> Unit,
    ): File {
        val settings = RenderSettings(
            syncMode = syncMode,
            burnIn = BurnIn(
                enabled = burnSubtitles,
                fontId = subtitleFontId,
                fontSizePx = subtitleFontSizePx,
                showBackdrop = showSubtitleBackdrop,
            ),
            originalAudioVolume = originalAudioVolume,
            targetHeight = targetHeight,
            voiceSpeed = voiceSpeed,
            voicePitchSemitones = voicePitchSemitones,
            preferHevc = preferHevc,
            normalizeVoiceLoudness = normalizeVoiceLoudness,
        )
        return renderWithSettings(project, segments, settings, outputFile, onProgress = onProgress)
    }

    suspend fun renderWithSettings(
        project: ProjectEntity,
        segments: List<SegmentEntity>,
        settings: RenderSettings,
        outputFile: File,
        apiKeys: List<String> = emptyList(),
        onProgress: (RenderProgress) -> Unit,
    ): File {
        val repo = RenderRepository(context)
        activeRepository = repo
        return try {
            repo.runOnDeviceRender(
                project = project,
                segments = segments,
                settings = settings,
                outputFile = outputFile,
                apiKeys = apiKeys,
                onProgress = onProgress,
            )
        } finally {
            if (activeRepository === repo) activeRepository = null
        }
    }

    fun setPaused(paused: Boolean) {
        activeRepository?.setPaused(paused)
    }

    fun isPaused(): Boolean = activeRepository?.isPaused() == true

    fun cancelRender() {
        activeRepository?.cancel()
    }
}
