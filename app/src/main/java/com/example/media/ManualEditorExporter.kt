package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.data.local.SegmentEntity
import com.example.data.local.SyncMode
import com.example.ui.theme.DEFAULT_SUBTITLE_FONT_SIZE_PX
import com.example.ui.theme.DEFAULT_SUBTITLE_SHOW_BACKDROP
import com.example.ui.theme.MyanmarSubtitleFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Exports a user-edited video from the Manual Video Editor with all Render Studio effects
 * (ratio, size, move, zoom, fill, mirror, look, text/photo overlays, up to 3 blur boxes,
 * watermarks, optional BGM, original audio volume) and cut-out unwanted segments applied.
 * Uses the fast single-session GL pipeline with a safe per-part fallback, then saves the
 * finished MP4 directly into Movies/RecapStudio via MediaStore.
 */
object ManualEditorExporter {

    private const val TAG = "ManualEditorExporter"

    suspend fun exportEditedVideo(
        context: Context,
        sourceVideoFile: File,
        sourceHasAudio: Boolean,
        outputTitle: String,
        keptSegments: List<Pair<Long, Long>>,
        studioConfig: RenderStudioConfig,
        originalAudioVolume: Float,
        bgmAudioPath: String,
        bgmVolume: Float,
        targetHeight: Int,
        isCancelled: AtomicBoolean,
        onProgress: (percent: Int, label: String) -> Unit,
    ): ManualEditorExportResult = withContext(Dispatchers.Default) {
        require(sourceVideoFile.exists() && sourceVideoFile.length() > 0L) {
            "Source video file is missing."
        }
        require(keptSegments.isNotEmpty()) {
            "No video segments left to export after cuts."
        }

        val startedMs = System.currentTimeMillis()
        val workDir = File(context.cacheDir, "manual_edit_export_${startedMs}").apply { mkdirs() }
        val concatVideoFile = File(workDir, "edited_video_only.mp4")
        val finalMp4File = File(workDir, "edited_final.mp4")

        val safeOrigVol = originalAudioVolume.coerceIn(0f, 1f)
        val safeBgmVol = bgmVolume.coerceIn(0f, 0.8f)

        val settings = RenderSettings(
            syncMode = SyncMode.TRIM_OR_HOLD,
            burnIn = BurnIn(
                enabled = false,
                fontId = MyanmarSubtitleFont.NOTO_SANS.id,
                fontSizePx = DEFAULT_SUBTITLE_FONT_SIZE_PX,
                showBackdrop = DEFAULT_SUBTITLE_SHOW_BACKDROP,
            ),
            overlay = OverlaySpec(
                logoPath = studioConfig.watermarkLogos.firstOrNull()?.path.orEmpty(),
                logoScale = (0.16f * studioConfig.watermark.logoSizeScale).coerceIn(0.05f, 0.45f),
                logoAlpha = studioConfig.watermark.logoOpacity.coerceIn(0.15f, 1.0f),
                watermarkText = studioConfig.watermark.text,
                watermarkAlpha = studioConfig.watermark.textOpacity.coerceIn(0.15f, 1.0f),
                photoOverlays = studioConfig.photoOverlays,
                textOverlays = studioConfig.textOverlays,
                blurBox = studioConfig.blurBox,
                extraBlurBoxes = studioConfig.extraBlurBoxes,
                watermark = studioConfig.watermark,
                lockOverlays = studioConfig.lockOverlays,
            ),
            look = LookSpec(
                aspectRatio = AspectRatioPreset.byId(studioConfig.aspectRatioId),
                videoSize = studioConfig.videoSize,
                panX = studioConfig.panX,
                panY = studioConfig.panY,
                zoom = studioConfig.zoom,
                fillMode = FrameFillMode.byId(studioConfig.fillModeId),
                backgroundBlur = studioConfig.backgroundBlur,
                mirrorMode = MirrorMode.byId(studioConfig.mirrorModeId),
                motionEffect = studioConfig.motionEffect,
                grain = studioConfig.grain,
                hueDegrees = studioConfig.hueDegrees,
                filterPreset = LookFilterPreset.byId(studioConfig.filterPresetId),
            ),
            originalAudioVolume = safeOrigVol,
            bgmAudioPath = bgmAudioPath,
            bgmVolume = safeBgmVol,
            targetHeight = targetHeight.coerceIn(360, 1080),
            voiceSpeed = 1.0f,
            voicePitchSemitones = 0f,
            preferHevc = false,
            normalizeVoiceLoudness = false,
            targetFps = if (targetHeight <= 720) 24 else 30,
            isSubtitleMode = false,
            keepOriginalVideo = false,
            pauseBetweenLinesMs = 0L,
        )

        var timelineCursorUs = 0L
        val initialTimeline = keptSegments.mapIndexed { idx, (startMs, endMs) ->
            val durMs = (endMs - startMs).coerceAtLeast(ManualEditorMath.MIN_KEPT_SEGMENT_MS)
            val startUs = timelineCursorUs
            val endUs = startUs + durMs * 1000L
            timelineCursorUs = endUs
            RenderSegmentTimeline(
                segment = SegmentEntity(
                    id = idx + 1L,
                    projectId = 0L,
                    orderIndex = idx,
                    startMs = startMs,
                    endMs = endMs,
                    sourceText = "",
                    translatedText = "",
                    voiceAudioPath = "",
                    voiceDurationMs = 0L,
                ),
                videoStartMs = startMs,
                videoEndMs = endMs,
                audioDurationMs = durMs,
                speedFactor = 1.0f,
                subtitleText = "",
                timelineStartUs = startUs,
                timelineEndUs = endUs,
                isOriginalGap = false,
                spokenDurationMs = 0L,
            )
        }

        val sourceSpecs = GlPartRenderer.inspectSourceVideo(sourceVideoFile)
        val outputDims = RenderPipelineMath.computeOutputDimensions(
            displaySourceWidth = sourceSpecs.displayWidth,
            displaySourceHeight = sourceSpecs.displayHeight,
            look = settings.look,
            targetHeight = settings.targetHeight,
            preferHevc = settings.preferHevc,
        )
        val subtitleTypeface = MyanmarSubtitleFont.NOTO_SANS.resolveTypeface(context)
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
            onProgress(4, "ဗီဒီယို ပြင်ဆင်နေသည်...")
            val renderer = GlPartRenderer(context)

            val singleSessionResult = try {
                renderer.renderAllPartsSingleSession(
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
                    isCancelled = isCancelled,
                ) { completed, total ->
                    val pct = (6 + ((completed.toFloat() / total.coerceAtLeast(1)) * 72f)).toInt().coerceIn(6, 78)
                    onProgress(pct, "အမြန်ထုတ်နေပါသည် ($completed / $total)")
                }
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Single-session export fell back to per-part GL: ${e.message}", e)
                null
            }

            if (isCancelled.get()) throw InterruptedException("Export ကို ရပ်တန့်လိုက်ပါပြီ")

            val (alignedTimeline, videoDurationUs) = if (singleSessionResult != null) {
                val aligned = RenderRepository.alignTimelineToActualPartRanges(
                    initialTimeline = initialTimeline,
                    partStartTimesUs = singleSessionResult.partStartTimesUs,
                    partEndTimesUs = singleSessionResult.partEndTimesUs,
                )
                aligned to singleSessionResult.totalDurationUs
            } else {
                val partsDir = File(workDir, "parts").apply { mkdirs() }
                val partFiles = ArrayList<File>(initialTimeline.size)
                var globalSec = 0f
                initialTimeline.forEachIndexed { idx, slot ->
                    if (isCancelled.get()) throw InterruptedException("Export ကို ရပ်တန့်လိုက်ပါပြီ")
                    val partFile = File(partsDir, "part_%03d.mp4".format(idx))
                    val partPct = (6 + ((idx.toFloat() / initialTimeline.size.coerceAtLeast(1)) * 64f)).toInt().coerceIn(6, 70)
                    onProgress(partPct, "အပိုင်း ${idx + 1}/${initialTimeline.size} ထုတ်နေပါသည်...")
                    renderer.renderPart(
                        partIndex = idx,
                        sourceFile = sourceVideoFile,
                        sourceSpecs = sourceSpecs,
                        outputDims = outputDims,
                        videoStartMs = slot.videoStartMs,
                        videoEndMs = slot.videoEndMs,
                        speedFactor = 1.0f,
                        subtitleText = "",
                        settings = settings,
                        burnIn = settings.burnIn,
                        overlay = settings.overlay,
                        look = settings.look,
                        outputPartFile = partFile,
                        partGlobalStartSec = globalSec,
                        cachedLogoBitmap = cachedLogoBitmap,
                        cachedWatermarkBitmap = cachedWatermarkBitmap,
                        preparedPhotos = preparedPhotos,
                        preparedTexts = preparedTexts,
                        subtitleTypeface = subtitleTypeface,
                        isCancelled = isCancelled,
                    )
                    globalSec += ((slot.videoEndMs - slot.videoStartMs).coerceAtLeast(0L) / 1000f)
                    partFiles.add(partFile)
                }
                onProgress(74, "အပိုင်းများ ပေါင်းနေပါသည်...")
                val concatRes = Mp4Tools.concatVideoParts(
                    partFiles = partFiles,
                    outputVideoFile = concatVideoFile,
                    isCancelled = isCancelled,
                ) { i, total ->
                    val pct = (74 + ((i.toFloat() / total.coerceAtLeast(1)) * 6f)).toInt().coerceIn(74, 80)
                    onProgress(pct, "အပိုင်းများ ပေါင်းနေပါသည် ($i / $total)")
                }
                val aligned = RenderRepository.alignTimelineToActualPartRanges(
                    initialTimeline = initialTimeline,
                    partStartTimesUs = concatRes.partStartTimesUs,
                    partEndTimesUs = concatRes.partEndTimesUs,
                )
                aligned to concatRes.totalDurationUs
            }

            if (isCancelled.get()) throw InterruptedException("Export ကို ရပ်တန့်လိုက်ပါပြီ")

            val hasAudioToMix = (safeOrigVol > 0.01f && sourceHasAudio) ||
                (bgmAudioPath.isNotBlank() && File(bgmAudioPath).exists() && safeBgmVol > 0.01f)

            val readyMp4File = if (hasAudioToMix) {
                onProgress(82, "အသံနှင့် တေးဂီတ ပေါင်းနေပါသည်...")
                Mp4Tools.muxFinalMixed(
                    concatVideoFile = concatVideoFile,
                    videoDurationUs = videoDurationUs,
                    sourceVideoFile = sourceVideoFile,
                    sourceHasAudio = sourceHasAudio,
                    timeline = alignedTimeline,
                    settings = settings,
                    workDir = File(workDir, "mux"),
                    outputMp4File = finalMp4File,
                    isCancelled = isCancelled,
                ) { pct, _ ->
                    val mapped = (82 + (pct * 0.13f)).toInt().coerceIn(82, 95)
                    onProgress(mapped, "အသံနှင့် တေးဂီတ ပေါင်းနေပါသည်...")
                }
                finalMp4File
            } else {
                concatVideoFile
            }

            check(readyMp4File.exists() && readyMp4File.length() > 0L) {
                "Export failed: output MP4 is empty."
            }

            if (isCancelled.get()) throw InterruptedException("Export ကို ရပ်တန့်လိုက်ပါပြီ")

            onProgress(97, "Movies/RecapStudio ထဲ သိမ်းနေပါသည်...")
            val safeBase = outputTitle.replace(Regex("[^a-zA-Z0-9._-]"), "_").trim('_').take(32).ifBlank { "edited" }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "${safeBase}_Edit_${stamp}.mp4"
            val savedUri = saveMp4ToMovies(context, readyMp4File, fileName)

            val tookSec = ((System.currentTimeMillis() - startedMs) / 1000L).coerceAtLeast(1L)
            onProgress(100, "ပြီးပါပြီ!")

            ManualEditorExportResult(
                uri = savedUri,
                fileName = fileName,
                durationMs = (videoDurationUs / 1000L).coerceAtLeast(0L),
                sizeBytes = readyMp4File.length(),
                tookSeconds = tookSec,
                keptClipCount = keptSegments.size,
            )
        } finally {
            cachedLogoBitmap?.recycle()
            cachedWatermarkBitmap?.recycle()
            preparedPhotos.forEach { it.bitmap.recycle() }
            preparedTexts.forEach { it.bitmap.recycle() }
            runCatching { workDir.deleteRecursively() }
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

    private fun saveMp4ToMovies(context: Context, mp4File: File, fileName: String): Uri {
        val resolver = context.contentResolver
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/RecapStudio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore video entry.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(mp4File).use { input -> input.copyTo(out) }
                } ?: error("Could not open MediaStore output stream.")
                val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                uri
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "RecapStudio",
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            mp4File.copyTo(dest, overwrite = true)
            Uri.fromFile(dest)
        }
    }
}
