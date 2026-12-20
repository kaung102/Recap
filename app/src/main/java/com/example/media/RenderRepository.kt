package com.example.media

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class RenderRepository(private val context: Context) {

    private val cancelled = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)

    fun cancel() {
        cancelled.set(true)
        paused.set(false)
    }

    fun setPaused(pause: Boolean) {
        paused.set(pause)
    }

    fun isPaused(): Boolean = paused.get()

    suspend fun runOnDeviceRender(
        project: ProjectEntity,
        segments: List<SegmentEntity>,
        settings: RenderSettings,
        outputFile: File,
        onProgress: (RenderProgress) -> Unit,
    ): File = withContext(Dispatchers.Default) {
        cancelled.set(false)
        paused.set(false)
        val startMs = System.currentTimeMillis()

        val timelineBuilder = OnDeviceVideoRenderer(context)
        val initialTimeline = if (settings.isSubtitleMode) {
            timelineBuilder.buildSubtitleTimeline(project = project, segments = segments)
        } else {
            timelineBuilder.buildSyncedTimeline(
                project = project,
                segments = segments,
                syncMode = settings.syncMode,
                voiceSpeed = settings.safeVoiceSpeed,
                keepOriginalVideo = settings.keepOriginalVideo,
                pauseBetweenLinesMs = settings.safePauseBetweenLinesMs,
            )
        }
        if (initialTimeline.isEmpty()) {
            error(
                if (settings.isSubtitleMode) {
                    "No transcript segments found. Complete Transcription in Step 2 first."
                } else {
                    "No generated voiceover audio files found. Generate Voice Over in Step 4 first."
                }
            )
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
        val totalParts = initialTimeline.size

        fun emit(pct: Int, label: String, stage: RenderStage, partIdx: Int) {
            val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(0L)
            val etaSec = if (pct in 2..99 && elapsedSec >= 2L) {
                ((elapsedSec * (100 - pct)) / pct.toLong()).coerceAtLeast(1L)
            } else {
                null
            }
            onProgress(
                RenderProgress(
                    percentage = pct.coerceIn(0, 100),
                    stageLabel = label,
                    stage = stage,
                    currentPart = partIdx.coerceIn(0, totalParts),
                    totalParts = totalParts,
                    elapsedSec = elapsedSec,
                    etaSec = etaSec,
                    isPaused = paused.get(),
                )
            )
        }

        try {
            emit(0, if (settings.isSubtitleMode) "Preparing subtitles..." else "Preparing voice...", RenderStage.AUDIO, 0)

            // Quick audio pre-check pass (shown cleanly in AUDIO step)
            initialTimeline.forEachIndexed { idx, _ ->
                if (cancelled.get()) throw InterruptedException("Render cancelled")
                while (paused.get() && !cancelled.get()) Thread.sleep(150L)
                if (idx % 20 == 0 || idx == totalParts - 1) {
                    val audioPct = ((idx + 1).toFloat() / totalParts.coerceAtLeast(1) * 5f).toInt().coerceIn(0, 5)
                    emit(audioPct, if (settings.isSubtitleMode) "Preparing subtitles..." else "Preparing voice...", RenderStage.AUDIO, idx + 1)
                }
            }

            // Stage 1: Per-part OpenGL ES / EGL rendering (5% - 75%)
            val cutter = CutterWorkRunner(context)
            val cutterResult = cutter.runParts(
                sourceFile = sourceVideoFile,
                timeline = initialTimeline,
                settings = settings,
                partsDir = partsDir,
                isCancelled = cancelled,
                isPaused = paused,
            ) { completed, total, label ->
                val pct = (5 + ((completed.toFloat() / total.coerceAtLeast(1)) * 70f)).toInt().coerceIn(5, 75)
                emit(pct, label, RenderStage.VIDEO, completed)
            }

            if (cancelled.get()) throw InterruptedException("Render cancelled")

            // Stage 2: Zero-reencode MP4 part concatenation (75% - 84%)
            emit(76, "Joining video parts...", RenderStage.SAVE, totalParts)
            val concatResult = Mp4Tools.concatVideoParts(
                partFiles = cutterResult.partFiles,
                outputVideoFile = concatVideoFile,
                isCancelled = cancelled,
            ) { idx, total ->
                val pct = (76 + ((idx.toFloat() / total.coerceAtLeast(1)) * 8f)).toInt().coerceIn(76, 84)
                emit(pct, "Joining part $idx of $total...", RenderStage.SAVE, totalParts)
            }

            // Lock audio & subtitle timeline to the exact microsecond PTS written into concat_video.mp4
            val alignedTimeline = alignTimelineToActualPartRanges(
                initialTimeline = initialTimeline,
                partStartTimesUs = concatResult.partStartTimesUs,
                partEndTimesUs = concatResult.partEndTimesUs,
            )

            // Stage 3: Stream-mix narration + optional original audio + BGM -> AAC -> muxFinalMixed (84% - 99%)
            emit(85, "Mixing AAC audio...", RenderStage.SAVE, totalParts)
            Mp4Tools.muxFinalMixed(
                concatVideoFile = concatVideoFile,
                videoDurationUs = concatResult.totalDurationUs,
                sourceVideoFile = sourceVideoFile,
                sourceHasAudio = project.hasAudio,
                timeline = alignedTimeline,
                settings = settings,
                workDir = workDir,
                outputMp4File = outputFile,
                isCancelled = cancelled,
            ) { pct, label ->
                val mapped = (85 + (pct * 0.14f)).toInt().coerceIn(85, 99)
                emit(mapped, label, RenderStage.SAVE, totalParts)
            }

            // Optional: Auto-save SRT to Downloads/RecapStudio (always on in Subtitle Mode)
            if (settings.burnIn.autoSaveSrt || settings.isSubtitleMode) {
                runCatching {
                    saveSrtToDownloads(context, project.name, buildSrtContent(alignedTimeline))
                }
            }

            emit(100, "Export complete", RenderStage.SAVE, totalParts)
            outputFile
        } finally {
            workDir.deleteRecursively()
        }
    }

    companion object {
        fun alignTimelineToActualPartRanges(
            initialTimeline: List<RenderSegmentTimeline>,
            partStartTimesUs: List<Long>,
            partEndTimesUs: List<Long>,
        ): List<RenderSegmentTimeline> {
            if (initialTimeline.size != partStartTimesUs.size || initialTimeline.size != partEndTimesUs.size) {
                return initialTimeline
            }
            return initialTimeline.mapIndexed { idx, slot ->
                val startUs = partStartTimesUs[idx].coerceAtLeast(0L)
                val endUs = partEndTimesUs[idx].coerceAtLeast(startUs)
                slot.copy(
                    timelineStartUs = startUs,
                    timelineEndUs = endUs,
                )
            }
        }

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

        fun buildSrtContent(timeline: List<RenderSegmentTimeline>): String = buildString {
            timeline.forEachIndexed { idx, slot ->
                val text = slot.subtitleText.trim()
                if (text.isBlank()) return@forEachIndexed
                appendLine(idx + 1)
                append(formatSrtTime(slot.timelineStartUs / 1000L))
                append(" --> ")
                appendLine(formatSrtTime(slot.timelineEndUs / 1000L))
                appendLine(text)
                appendLine()
            }
        }

        private fun formatSrtTime(ms: Long): String {
            val safe = ms.coerceAtLeast(0L)
            val h = safe / 3_600_000L
            val m = (safe % 3_600_000L) / 60_000L
            val s = (safe % 60_000L) / 1000L
            val mill = safe % 1000L
            return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, mill)
        }

        private fun saveSrtToDownloads(context: Context, projectName: String, srtContent: String) {
            val cleanName = projectName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(36).ifBlank { "recap" }
            val fileName = "${cleanName}_${System.currentTimeMillis()}.srt"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/x-subrip")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/RecapStudio")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(srtContent.toByteArray(Charsets.UTF_8))
                }
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "RecapStudio",
                ).apply { mkdirs() }
                File(dir, fileName).writeText(srtContent, Charsets.UTF_8)
            }
        }
    }
}
