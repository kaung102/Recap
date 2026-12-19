package com.example.media

import android.content.Context
import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import com.example.data.local.SyncMode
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
    ): List<RenderSegmentTimeline> {
        val safeVoiceSpeed = voiceSpeed.coerceIn(0.75f, 1.45f)
        val validSegments = segments.filter {
            it.voiceAudioPath.isNotBlank() && File(it.voiceAudioPath).exists() && it.voiceDurationMs > 0L
        }
        if (validSegments.isEmpty()) return emptyList()

        val result = mutableListOf<RenderSegmentTimeline>()
        var cursorUs = 0L

        for (seg in validSegments) {
            val origStart = seg.startMs.coerceIn(0L, project.durationMs.coerceAtLeast(seg.endMs))
            val origEnd = seg.endMs.coerceAtLeast(origStart + 500L)
            val origDurMs = (origEnd - origStart).coerceAtLeast(500L)
            val audioDurMs = (seg.voiceDurationMs.toFloat() / safeVoiceSpeed).toLong().coerceAtLeast(300L)

            val (clipStart, clipEnd, speed) = when (syncMode) {
                SyncMode.SMART_SPEED -> {
                    val rawSpeed = origDurMs.toFloat() / audioDurMs.toFloat()
                    val clamped = rawSpeed.coerceIn(0.45f, 2.2f)
                    Triple(origStart, origEnd, clamped)
                }
                SyncMode.TRIM_OR_HOLD -> {
                    val endClamped = if (origDurMs > audioDurMs) {
                        origStart + audioDurMs
                    } else {
                        origEnd
                    }
                    Triple(origStart, endClamped, 1.0f)
                }
            }

            val effectiveVideoUs = (((clipEnd - clipStart) * 1000L) / speed).toLong().coerceAtLeast(300_000L)
            val audioUs = audioDurMs * 1000L
            val segmentSlotUs = maxOf(effectiveVideoUs, audioUs)

            val subText = seg.translatedText.ifBlank { seg.sourceText }.trim()
            result.add(
                RenderSegmentTimeline(
                    segment = seg,
                    videoStartMs = clipStart,
                    videoEndMs = clipEnd,
                    audioDurationMs = audioDurMs,
                    speedFactor = speed,
                    subtitleText = subText,
                    timelineStartUs = cursorUs,
                    timelineEndUs = cursorUs + segmentSlotUs,
                )
            )
            cursorUs += segmentSlotUs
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
        return renderWithSettings(project, segments, settings, outputFile, onProgress)
    }

    suspend fun renderWithSettings(
        project: ProjectEntity,
        segments: List<SegmentEntity>,
        settings: RenderSettings,
        outputFile: File,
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
