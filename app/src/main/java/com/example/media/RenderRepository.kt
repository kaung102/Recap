package com.example.media

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.ui.theme.MyanmarSubtitleFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
        apiKeys: List<String> = emptyList(),
        onProgress: (RenderProgress) -> Unit,
    ): File = withContext(Dispatchers.Default) {
        cancelled.set(false)
        paused.set(false)
        val startMs = System.currentTimeMillis()

        val timelineBuilder = OnDeviceVideoRenderer(context)
        val initialSegments = if (!settings.isSubtitleMode) {
            val wavSemaphore = Semaphore(6)
            coroutineScope {
                segments.map { seg ->
                    async(Dispatchers.IO) {
                        wavSemaphore.withPermit {
                            if (cancelled.get()) throw InterruptedException("Render ကို ရပ်တန့်လိုက်ပါပြီ")
                            while (paused.get() && !cancelled.get()) Thread.sleep(150L)
                            if (seg.voiceAudioPath.isNotBlank()) {
                                val wavFile = File(seg.voiceAudioPath)
                                val trimmedMs = Mp4Tools.measureTrimmedWavDurationMs(wavFile, trimSilence = true)
                                if (trimmedMs != null && trimmedMs > 0L) {
                                    seg.copy(voiceDurationMs = trimmedMs)
                                } else {
                                    seg
                                }
                            } else {
                                seg
                            }
                        }
                    }
                }.awaitAll()
            }
        } else {
            segments
        }

        val englishOverrides = if (settings.burnIn.englishAboveBurmese) {
            val needsAny = initialSegments.any { DualSubtitleHelper.needsEnglishTranslation(it.sourceText) }
            if (needsAny) {
                onProgress(RenderProgress(1, "အင်္ဂလိပ်စာတန်း ဘာသာပြန်နေပါသည်...", RenderStage.AUDIO, 0))
            }
            EnglishSubtitleCache.ensureEnglishSubtitles(
                context = context,
                projectId = project.id,
                segments = initialSegments,
                apiKeys = apiKeys,
                onProgress = { done, total ->
                    if (!cancelled.get()) {
                        onProgress(
                            RenderProgress(
                                percentage = 1,
                                stageLabel = "အင်္ဂလိပ်စာတန်း ဘာသာပြန်နေပါသည် ($done / $total)...",
                                stage = RenderStage.AUDIO,
                                currentPart = done,
                                totalParts = total,
                            )
                        )
                    }
                },
            )
        } else {
            emptyMap()
        }

        val initialTimeline = if (settings.isSubtitleMode) {
            timelineBuilder.buildSubtitleTimeline(
                project = project,
                segments = initialSegments,
                englishAboveBurmese = settings.burnIn.englishAboveBurmese,
                englishOverrides = englishOverrides,
            )
        } else {
            timelineBuilder.buildSyncedTimeline(
                project = project,
                segments = initialSegments,
                syncMode = settings.syncMode,
                voiceSpeed = settings.safeVoiceSpeed,
                keepOriginalVideo = settings.keepOriginalVideo,
                pauseBetweenLinesMs = settings.safePauseBetweenLinesMs,
                englishAboveBurmese = settings.burnIn.englishAboveBurmese,
                englishOverrides = englishOverrides,
            )
        }
        if (initialTimeline.isEmpty()) {
            error(
                if (settings.isSubtitleMode) {
                    "စာသားဖော်ထားတာ မရှိသေးပါ။ Step 2 Transcription ကို အရင်ပြီးအောင် လုပ်ပေးပါ။"
                } else {
                    "အသံဖိုင်များ မရှိသေးပါ။ Step 4 Voice Over ကို အရင်ထုတ်ပေးပါ။"
                }
            )
        }

        val sourceVideoFile = File(project.videoPath)
        if (!sourceVideoFile.exists()) {
            error("မူရင်း ဗီဒီယိုဖိုင်ကို မတွေ့တော့ပါ။ (${project.videoPath})")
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
            emit(0, if (settings.isSubtitleMode) "စာတန်းများ ပြင်ဆင်နေပါသည်..." else "အသံဖိုင်များ ပြင်ဆင်နေပါသည်...", RenderStage.AUDIO, 0)

            // Quick audio pre-check pass (shown cleanly in AUDIO step)
            initialTimeline.forEachIndexed { idx, _ ->
                if (cancelled.get()) throw InterruptedException("Render ကို ရပ်တန့်လိုက်ပါပြီ")
                while (paused.get() && !cancelled.get()) Thread.sleep(150L)
                if (idx % 20 == 0 || idx == totalParts - 1) {
                    val audioPct = ((idx + 1).toFloat() / totalParts.coerceAtLeast(1) * 5f).toInt().coerceIn(0, 5)
                    emit(audioPct, if (settings.isSubtitleMode) "စာတန်းများ ပြင်ဆင်နေပါသည်..." else "အသံဖိုင်များ ပြင်ဆင်နေပါသည်...", RenderStage.AUDIO, idx + 1)
                }
            }

            // Stage 1 + 2 (FAST PATH): Single-session GL pipeline writes concat_video.mp4 directly
            // reusing one encoder/decoder/EGL/GL scene/muxer. Falls back cleanly to per-part mode if needed.
            val singleSessionResult = try {
                val sourceSpecs = GlPartRenderer.inspectSourceVideo(sourceVideoFile)
                val outputDims = RenderPipelineMath.computeOutputDimensions(
                    displaySourceWidth = sourceSpecs.displayWidth,
                    displaySourceHeight = sourceSpecs.displayHeight,
                    look = settings.look,
                    targetHeight = settings.targetHeight,
                    preferHevc = settings.preferHevc,
                )
                val subtitleTypeface = MyanmarSubtitleFont.byId(settings.burnIn.fontId).resolveTypeface(context)
                val cachedLogoBitmap = if (settings.overlay.hasLegacyLogo) {
                    decodeSafeOverlayBitmap(settings.overlay.logoPath)
                } else null
                val wmText = settings.overlay.effectiveWatermarkText
                val cachedWatermarkBitmap = if (settings.overlay.hasWatermark && wmText.isNotBlank()) {
                    GlPartRenderer.renderWatermarkBitmap(
                        text = wmText,
                        alpha = settings.overlay.effectiveWatermarkAlpha,
                        sizeScale = settings.overlay.watermark.textSizeScale,
                    )
                } else null
                val preparedPhotos = settings.overlay.effectivePhotoOverlays.mapNotNull { item ->
                    val bmp = decodeSafeOverlayBitmap(item.path) ?: return@mapNotNull null
                    PreparedPhotoOverlay(item, bmp)
                }
                val preparedTexts = settings.overlay.textOverlays.mapNotNull { item ->
                    if (item.text.isBlank()) return@mapNotNull null
                    PreparedTextOverlay(
                        item,
                        GlPartRenderer.renderTextOverlayBitmap(
                            text = item.text,
                            colorArgb = item.colorArgb,
                            showBackdrop = item.showBackdrop,
                            backdropOpacity = item.backdropOpacity,
                        ),
                    )
                }
                try {
                    GlPartRenderer(context).renderAllPartsSingleSession(
                        sourceFile = sourceVideoFile,
                        sourceSpecs = sourceSpecs,
                        outputDims = outputDims,
                        timeline = initialTimeline,
                        settings = settings,
                        outputVideoFile = concatVideoFile,
                        cachedLogoBitmap = cachedLogoBitmap,
                        cachedWatermarkBitmap = cachedWatermarkBitmap,
                        preparedPhotos = preparedPhotos,
                        preparedTexts = preparedTexts,
                        subtitleTypeface = subtitleTypeface,
                        isCancelled = cancelled,
                        isPaused = paused,
                    ) { completed, total ->
                        val pct = (5 + ((completed.toFloat() / total.coerceAtLeast(1)) * 78f)).toInt().coerceIn(5, 83)
                        emit(pct, "အမြန်ထုတ်နေပါသည် ($completed / $total)", RenderStage.VIDEO, completed)
                    }
                } finally {
                    cachedLogoBitmap?.recycle()
                    cachedWatermarkBitmap?.recycle()
                    preparedPhotos.forEach { it.bitmap.recycle() }
                    preparedTexts.forEach { it.bitmap.recycle() }
                }
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("RenderRepository", "Single-session fast render fell back to per-part mode: ${e.message}", e)
                null
            }

            if (cancelled.get()) throw InterruptedException("Render ကို ရပ်တန့်လိုက်ပါပြီ")

            val (alignedTimeline, videoDurationUs) = if (singleSessionResult != null) {
                val aligned = alignTimelineToActualPartRanges(
                    initialTimeline = initialTimeline,
                    partStartTimesUs = singleSessionResult.partStartTimesUs,
                    partEndTimesUs = singleSessionResult.partEndTimesUs,
                )
                aligned to singleSessionResult.totalDurationUs
            } else {
                // Safe fallback: per-part OpenGL ES / EGL rendering (5% - 75%) + concat (75% - 84%)
                val cutter = CutterWorkRunner(context)
                val cutterResult = cutter.runParts(
                    sourceFile = sourceVideoFile,
                    timeline = initialTimeline,
                    settings = settings,
                    partsDir = partsDir,
                    isCancelled = cancelled,
                    isPaused = paused,
                ) { completed, total, _ ->
                    val pct = (5 + ((completed.toFloat() / total.coerceAtLeast(1)) * 70f)).toInt().coerceIn(5, 75)
                    emit(pct, "အပိုင်း $completed / $total ထုတ်နေပါသည်", RenderStage.VIDEO, completed)
                }

                if (cancelled.get()) throw InterruptedException("Render ကို ရပ်တန့်လိုက်ပါပြီ")

                emit(76, "ဗီဒီယိုအပိုင်းများ ပေါင်းနေပါသည်...", RenderStage.SAVE, totalParts)
                val concatResult = Mp4Tools.concatVideoParts(
                    partFiles = cutterResult.partFiles,
                    outputVideoFile = concatVideoFile,
                    isCancelled = cancelled,
                ) { idx, total ->
                    val pct = (76 + ((idx.toFloat() / total.coerceAtLeast(1)) * 8f)).toInt().coerceIn(76, 84)
                    emit(pct, "အပိုင်း $idx / $total ပေါင်းနေပါသည်...", RenderStage.SAVE, totalParts)
                }

                val aligned = alignTimelineToActualPartRanges(
                    initialTimeline = initialTimeline,
                    partStartTimesUs = concatResult.partStartTimesUs,
                    partEndTimesUs = concatResult.partEndTimesUs,
                )
                aligned to concatResult.totalDurationUs
            }

            // Stage 3: Stream-mix narration + optional original audio + BGM -> AAC -> muxFinalMixed (84% - 99%)
            emit(85, "AAC အသံ ပေါင်းစပ်နေပါသည်...", RenderStage.SAVE, totalParts)
            Mp4Tools.muxFinalMixed(
                concatVideoFile = concatVideoFile,
                videoDurationUs = videoDurationUs,
                sourceVideoFile = sourceVideoFile,
                sourceHasAudio = project.hasAudio,
                timeline = alignedTimeline,
                settings = settings,
                workDir = workDir,
                outputMp4File = outputFile,
                isCancelled = cancelled,
            ) { pct, _ ->
                val mapped = (85 + (pct * 0.14f)).toInt().coerceIn(85, 99)
                emit(mapped, "အသံပေါင်းစပ်နေပါသည် ($pct%)...", RenderStage.SAVE, totalParts)
            }

            // Optional: Auto-save SRT to Downloads/RecapStudio (always on in Subtitle Mode)
            if (settings.burnIn.autoSaveSrt || settings.isSubtitleMode) {
                runCatching {
                    saveSrtToDownloads(
                        context,
                        project.name,
                        buildSrtContent(alignedTimeline, shortChunks = settings.burnIn.shortChunks),
                    )
                }
            }

            emit(100, "ဗီဒီယို ထုတ်လုပ်ပြီးပါပြီ", RenderStage.SAVE, totalParts)
            outputFile
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun decodeSafeOverlayBitmap(path: String): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > 512 || bounds.outHeight / sampleSize > 512) {
                sampleSize *= 2
            }
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            )
        }.getOrNull()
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

        fun buildSrtContent(
            timeline: List<RenderSegmentTimeline>,
            shortChunks: Boolean = false,
        ): String = buildString {
            var cueIndex = 1
            timeline.forEach { slot ->
                val text = slot.subtitleText.trim()
                if (text.isBlank()) return@forEach
                val slotDurUs = (slot.timelineEndUs - slot.timelineStartUs).coerceAtLeast(100_000L)
                val spokenUs = if (!slot.isOriginalGap && slot.spokenDurationMs > 0L) {
                    (slot.spokenDurationMs * 1000L).coerceIn(100_000L, slotDurUs)
                } else {
                    slotDurUs
                }
                val (topLine, bottomLine) = DualSubtitleHelper.split(text)
                val chunks = SubtitleChunker.buildTimedChunks(
                    text = bottomLine.ifBlank { text },
                    totalDurationUs = spokenUs,
                    shortChunks = shortChunks,
                )
                chunks.forEach { c ->
                    appendLine(cueIndex++)
                    append(formatSrtTime((slot.timelineStartUs + c.startUs) / 1000L))
                    append(" --> ")
                    appendLine(formatSrtTime((slot.timelineStartUs + c.endUs) / 1000L))
                    if (topLine != null) appendLine(topLine)
                    appendLine(c.text)
                    appendLine()
                }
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
