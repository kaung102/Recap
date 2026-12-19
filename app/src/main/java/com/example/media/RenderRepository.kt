package com.example.media

import android.content.Context
import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Primary local on-device rendering coordinator matching the APK pipeline:
 *
 * 1. [CutterWorkRunner] invokes [GlPartRenderer.renderPart] per segment with [RenderSettings],
 *    [BurnIn], [OverlaySpec], and [LookSpec] to produce uniform video-only MP4 parts.
 * 2. [Mp4Tools.concatVideoParts] concatenates all parts into one video stream (**zero re-encoding**).
 * 3. [Mp4Tools.muxFinalMixed] mixes narration (+ optional Sonic tempo/pitch), optional ducked
 *    original audio, and optional looped BGM, encodes AAC (`audio/mp4a-latm`) via MediaCodec, and
 *    muxes it straight with the copied video track into the final MP4.
 */
class RenderRepository(private val context: Context) {

    private val cancelled = AtomicBoolean(false)

    fun cancel() {
        cancelled.set(true)
    }

    suspend fun runOnDeviceRender(
        project: ProjectEntity,
        segments: List<SegmentEntity>,
        settings: RenderSettings,
        outputFile: File,
        onProgress: (RenderProgress) -> Unit,
    ): File = withContext(Dispatchers.Default) {
        cancelled.set(false)

        val timelineBuilder = OnDeviceVideoRenderer(context)
        val initialTimeline = timelineBuilder.buildSyncedTimeline(
            project = project,
            segments = segments,
            syncMode = settings.syncMode,
            voiceSpeed = settings.safeVoiceSpeed,
        )
        if (initialTimeline.isEmpty()) {
            error("No generated voiceover audio files found. Generate Voice Over in Step 4 first.")
        }

        val sourceVideoFile = File(project.videoPath)
        if (!sourceVideoFile.exists()) {
            error("Source video file is missing at ${project.videoPath}")
        }

        val workDir = File(
            outputFile.parentFile ?: context.cacheDir,
            "render_tmp_${System.currentTimeMillis()}",
        ).apply { mkdirs() }
        val partsDir = File(workDir, "parts").apply { mkdirs() }
        val concatVideoFile = File(workDir, "concat_video.mp4")

        try {
            onProgress(RenderProgress(3, "Inspecting video specs & RenderSettings..."))

            // Stage 1: Per-part OpenGL ES / EGL rendering (0-70%)
            val cutter = CutterWorkRunner(context)
            val cutterResult = cutter.runParts(
                sourceFile = sourceVideoFile,
                timeline = initialTimeline,
                settings = settings,
                partsDir = partsDir,
                isCancelled = cancelled,
            ) { completed, total, label ->
                val pct = (5 + ((completed.toFloat() / total.coerceAtLeast(1)) * 65f)).toInt().coerceIn(5, 70)
                onProgress(RenderProgress(pct, label))
            }

            if (cancelled.get()) throw InterruptedException("Render cancelled")

            // Re-align audio timeline to each rendered part's ACTUAL encoded duration
            // so cumulative frame/GOP rounding can never cause A/V drift across long recaps.
            val alignedTimeline = alignTimelineToActualPartDurations(initialTimeline, cutterResult.partResults)

            // Stage 2: Zero-reencode MP4 part concatenation (70-80%)
            onProgress(RenderProgress(72, "Mp4Tools.concatVideoParts (${cutterResult.partFiles.size} parts)..."))
            val concatDurationUs = Mp4Tools.concatVideoParts(
                partFiles = cutterResult.partFiles,
                outputVideoFile = concatVideoFile,
                isCancelled = cancelled,
            ) { idx, total ->
                val pct = (72 + ((idx.toFloat() / total.coerceAtLeast(1)) * 8f)).toInt().coerceIn(72, 80)
                onProgress(RenderProgress(pct, "Concatenating video part $idx/$total (no re-encode)"))
            }

            // Stage 3: Stream-mix narration + optional original audio + BGM -> AAC -> muxFinalMixed (80-100%)
            onProgress(RenderProgress(82, "Mp4Tools.muxFinalMixed (AAC audio/mp4a-latm)..."))
            Mp4Tools.muxFinalMixed(
                concatVideoFile = concatVideoFile,
                videoDurationUs = concatDurationUs,
                sourceVideoFile = sourceVideoFile,
                sourceHasAudio = project.hasAudio,
                timeline = alignedTimeline,
                settings = settings,
                workDir = workDir,
                outputMp4File = outputFile,
                isCancelled = cancelled,
            ) { pct, label ->
                val mapped = (82 + (pct * 0.17f)).toInt().coerceIn(82, 99)
                onProgress(RenderProgress(mapped, label))
            }

            onProgress(RenderProgress(100, "Export complete"))
            outputFile
        } finally {
            workDir.deleteRecursively()
        }
    }

    companion object {
        /**
         * Rebuilds [timelineStartUs]/[timelineEndUs] using the actual encoded durations produced
         * by [GlPartRenderer.renderPart] so narration clips lock onto the exact first frame of
         * their matching video part with zero drift.
         */
        fun alignTimelineToActualPartDurations(
            initialTimeline: List<RenderSegmentTimeline>,
            partResults: List<GlPartResult>,
        ): List<RenderSegmentTimeline> {
            if (initialTimeline.size != partResults.size) return initialTimeline
            var cursorUs = 0L
            return initialTimeline.mapIndexed { idx, slot ->
                val actualPartUs = partResults[idx].durationUs.coerceAtLeast(100_000L)
                val updated = slot.copy(
                    timelineStartUs = cursorUs,
                    timelineEndUs = cursorUs + actualPartUs,
                )
                cursorUs += actualPartUs
                updated
            }
        }
    }
}
