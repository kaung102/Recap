package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.ui.theme.MyanmarSubtitleFont
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class CutterRunResult(
    val partFiles: List<File>,
    val partResults: List<GlPartResult>,
    val outputDims: OutputDimensions,
    val totalVideoDurationUs: Long,
)

/**
 * Executes per-part video rendering by invoking [GlPartRenderer.renderPart] for each synced
 * timeline slot using shared [RenderSettings], [BurnIn], [OverlaySpec], and [LookSpec].
 */
class CutterWorkRunner(private val context: Context) {

    fun runParts(
        sourceFile: File,
        timeline: List<RenderSegmentTimeline>,
        settings: RenderSettings,
        partsDir: File,
        isCancelled: AtomicBoolean,
        isPaused: AtomicBoolean = AtomicBoolean(false),
        onPartProgress: (completedParts: Int, totalParts: Int, stageLabel: String) -> Unit,
    ): CutterRunResult {
        partsDir.mkdirs()

        val sourceSpecs = GlPartRenderer.inspectSourceVideo(sourceFile)
        val outputDims = RenderPipelineMath.computeOutputDimensions(
            displaySourceWidth = sourceSpecs.displayWidth,
            displaySourceHeight = sourceSpecs.displayHeight,
            look = settings.look,
            targetHeight = settings.targetHeight,
            preferHevc = settings.preferHevc,
        )

        val subtitleTypeface = MyanmarSubtitleFont.byId(settings.burnIn.fontId).resolveTypeface(context)
        val cachedLogoBitmap = if (settings.overlay.hasLegacyLogo) {
            decodeSafeLogoBitmap(settings.overlay.logoPath)
        } else {
            null
        }
        val wmText = settings.overlay.effectiveWatermarkText
        val cachedWatermarkBitmap = if (settings.overlay.hasWatermark && wmText.isNotBlank()) {
            GlPartRenderer.renderWatermarkBitmap(
                text = wmText,
                alpha = settings.overlay.effectiveWatermarkAlpha,
                sizeScale = settings.overlay.watermark.textSizeScale,
            )
        } else {
            null
        }

        val preparedPhotos = settings.overlay.effectivePhotoOverlays.mapNotNull { item ->
            val bmp = decodeSafeLogoBitmap(item.path) ?: return@mapNotNull null
            PreparedPhotoOverlay(item, bmp)
        }
        val preparedTexts = settings.overlay.textOverlays.mapNotNull { item ->
            if (item.text.isBlank()) return@mapNotNull null
            val bmp = GlPartRenderer.renderTextOverlayBitmap(
                text = item.text,
                colorArgb = item.colorArgb,
                showBackdrop = item.showBackdrop,
                backdropOpacity = item.backdropOpacity,
            )
            PreparedTextOverlay(item, bmp)
        }

        val partRenderer = GlPartRenderer(context)
        val results = mutableListOf<GlPartResult>()
        val partFiles = mutableListOf<File>()
        var totalDurationUs = 0L

        try {
            timeline.forEachIndexed { idx, slot ->
                if (isCancelled.get()) throw InterruptedException("Render cancelled")
                while (isPaused.get() && !isCancelled.get()) {
                    Thread.sleep(150L)
                }
                if (isCancelled.get()) throw InterruptedException("Render cancelled")

                val partNum = idx + 1
                onPartProgress(
                    idx,
                    timeline.size,
                    "Part $partNum of ${timeline.size}",
                )
                val partFile = File(partsDir, String.format("part_%04d.mp4", idx))
                val res = partRenderer.renderPart(
                    partIndex = idx,
                    sourceFile = sourceFile,
                    sourceSpecs = sourceSpecs,
                    outputDims = outputDims,
                    videoStartMs = slot.videoStartMs,
                    videoEndMs = slot.videoEndMs,
                    speedFactor = slot.speedFactor,
                    subtitleText = slot.subtitleText,
                    settings = settings,
                    burnIn = settings.burnIn,
                    overlay = settings.overlay,
                    look = settings.look,
                    outputPartFile = partFile,
                    partGlobalStartSec = totalDurationUs / 1_000_000f,
                    targetDurationMs = if (!slot.isOriginalGap && slot.segment.voiceAudioPath.isNotBlank()) {
                        slot.audioDurationMs
                    } else {
                        0L
                    },
                    spokenDurationMs = if (!slot.isOriginalGap && slot.segment.voiceAudioPath.isNotBlank()) {
                        slot.spokenDurationMs
                    } else {
                        0L
                    },
                    cachedLogoBitmap = cachedLogoBitmap,
                    cachedWatermarkBitmap = cachedWatermarkBitmap,
                    preparedPhotos = preparedPhotos,
                    preparedTexts = preparedTexts,
                    subtitleTypeface = subtitleTypeface,
                    isCancelled = isCancelled,
                    isPaused = isPaused,
                )
                results.add(res)
                partFiles.add(res.outputFile)
                totalDurationUs += res.durationUs
            }

            onPartProgress(
                timeline.size,
                timeline.size,
                "All ${timeline.size} parts rendered",
            )
            return CutterRunResult(
                partFiles = partFiles,
                partResults = results,
                outputDims = outputDims,
                totalVideoDurationUs = totalDurationUs,
            )
        } finally {
            cachedLogoBitmap?.recycle()
            cachedWatermarkBitmap?.recycle()
            preparedPhotos.forEach { it.bitmap.recycle() }
            preparedTexts.forEach { it.bitmap.recycle() }
        }
    }

    private fun decodeSafeLogoBitmap(path: String): Bitmap? {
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
}
