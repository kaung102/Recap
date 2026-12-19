package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import com.example.data.local.SyncMode
import com.example.ui.theme.DEFAULT_SUBTITLE_FONT_SIZE_PX
import com.example.ui.theme.DEFAULT_SUBTITLE_SHOW_BACKDROP
import com.example.ui.theme.MyanmarSubtitleFont
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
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
)

@OptIn(UnstableApi::class)
class OnDeviceVideoRenderer(private val context: Context) {

    private var activeTransformer: Transformer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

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
                    // speed = originalVideoDuration / targetAudioDuration
                    // > 1.0 speeds up video; < 1.0 slows down video so it matches audio duration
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
    ): File = withContext(Dispatchers.Default) {
        val safeVoiceSpeed = voiceSpeed.coerceIn(0.75f, 1.45f)
        val pitchFactor = semitonesToPitchFactor(voicePitchSemitones)
        val useSonic = abs(safeVoiceSpeed - 1.0f) > 0.01f || abs(voicePitchSemitones) > 0.05f

        val timeline = buildSyncedTimeline(project, segments, syncMode, safeVoiceSpeed)
        if (timeline.isEmpty()) {
            error("No generated voiceover audio files found. Generate Voice Over in Step 4 first.")
        }

        val sourceVideoFile = File(project.videoPath)
        if (!sourceVideoFile.exists()) {
            error("Source video file is missing at ${project.videoPath}")
        }

        val subtitleTypeface = if (burnSubtitles) {
            MyanmarSubtitleFont.byId(subtitleFontId).resolveTypeface(context)
        } else {
            Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        onProgress(RenderProgress(5, "Aligning video clips & Sonic pitch/tempo..."))

        // Build synced video EditedMediaItemSequence and VoiceOver audio EditedMediaItemSequence
        val workDir = File(outputFile.parentFile ?: context.cacheDir, "render_tmp").apply { mkdirs() }
        val videoUri = Uri.fromFile(sourceVideoFile)
        val videoItems = mutableListOf<EditedMediaItem>()
        val voiceItems = mutableListOf<EditedMediaItem>()

        val keepOrigAudio = originalAudioVolume > 0.01f && project.hasAudio

        timeline.forEachIndexed { idx, slot ->
            val vDurUs = ((slot.videoEndMs - slot.videoStartMs) * 1000L).coerceAtLeast(300_000L)
            val aDurUs = (slot.audioDurationMs * 1000L).coerceAtLeast(300_000L)

            val clipMediaItem = MediaItem.Builder()
                .setUri(videoUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(slot.videoStartMs)
                        .setEndPositionMs(slot.videoEndMs)
                        .build()
                )
                .build()

            val audioProcessors = mutableListOf<AudioProcessor>()
            if (keepOrigAudio) {
                val ducking = ChannelMixingAudioProcessor()
                val gain = originalAudioVolume.coerceIn(0f, 1f)
                ducking.putChannelMixingMatrix(
                    ChannelMixingMatrix(2, 2, floatArrayOf(gain, 0f, 0f, gain))
                )
                ducking.putChannelMixingMatrix(
                    ChannelMixingMatrix(1, 2, floatArrayOf(gain, gain))
                )
                audioProcessors.add(ducking)
            }

            val videoEffects = mutableListOf<Effect>()
            if (targetHeight != null && targetHeight > 0) {
                videoEffects.add(Presentation.createForHeight(targetHeight))
            }
            if (burnSubtitles && slot.subtitleText.isNotBlank()) {
                val subBitmap = renderSubtitleBitmap(
                    text = slot.subtitleText,
                    canvasWidth = 1080,
                    typeface = subtitleTypeface,
                    fontSizePx = subtitleFontSizePx,
                    showBackdrop = showSubtitleBackdrop,
                )
                val overlaySettings = androidx.media3.effect.StaticOverlaySettings.Builder()
                    .setBackgroundFrameAnchor(0f, -0.78f)
                    .build()
                val overlay = BitmapOverlay.createStaticBitmapOverlay(
                    subBitmap,
                    overlaySettings,
                )
                videoEffects.add(OverlayEffect(listOf(overlay)))
            }

            val speedProvider = object : SpeedProvider {
                override fun getSpeed(presentationTimeUs: Long): Float = slot.speedFactor
                override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
            }

            val videoEdited = EditedMediaItem.Builder(clipMediaItem)
                .setRemoveAudio(!keepOrigAudio)
                .setEffects(EffectsWrapper.build(audioProcessors, videoEffects))
                .apply {
                    if (kotlin.math.abs(slot.speedFactor - 1.0f) > 0.02f) {
                        setSpeed(speedProvider)
                    }
                }
                .build()
            videoItems.add(videoEdited)

            // Voiceover WAV item with optional loudness leveling + Sonic/SoundTouch tempo & pitch shifting
            val rawVoiceFile = File(slot.segment.voiceAudioPath)
            val voiceFile = if (normalizeVoiceLoudness) {
                val normFile = File(workDir, "norm_$idx.wav")
                val ok = com.example.tts.AudioLoudnessNormalizer.normalizeWav(rawVoiceFile, normFile)
                if (ok && normFile.exists()) normFile else rawVoiceFile
            } else {
                rawVoiceFile
            }
            val voiceProcessors = mutableListOf<AudioProcessor>()
            if (useSonic) {
                val sonic = SonicAudioProcessor().apply {
                    setSpeed(safeVoiceSpeed)
                    setPitch(pitchFactor)
                }
                voiceProcessors.add(sonic)
            }
            voiceItems.add(
                EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(voiceFile)))
                    .apply {
                        if (voiceProcessors.isNotEmpty()) {
                            setEffects(EffectsWrapper.build(voiceProcessors, emptyList()))
                        }
                    }
                    .build()
            )
            val effectiveVideoUs = (vDurUs / slot.speedFactor).toLong()
            val gapMs = ((effectiveVideoUs - aDurUs) / 1000L)
            if (gapMs > 60L) {
                val (clipSampleRate, clipChannels) = com.example.tts.VoxCpm2Client.readWavFormat(voiceFile)
                val silenceFile = File(workDir, "silence_$idx.wav")
                createSilenceWav(gapMs, clipSampleRate, clipChannels, silenceFile)
                voiceItems.add(
                    EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(silenceFile))).build()
                )
            }
        }

        val videoSequence = if (keepOrigAudio) {
            EditedMediaItemSequence.withAudioAndVideoFrom(videoItems)
        } else {
            EditedMediaItemSequence.withVideoFrom(videoItems)
        }
        val voiceSequence = EditedMediaItemSequence.withAudioFrom(voiceItems)
        val composition = Composition.Builder(videoSequence, voiceSequence).build()

        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) outputFile.delete()

        onProgress(RenderProgress(10, "Encoding with MediaCodec hardware pipeline..."))

        try {
            exportWithTransformer(
                composition = composition,
                outputFile = outputFile,
                targetHeight = targetHeight,
                preferHevc = preferHevc,
                onProgress = onProgress,
            )
            outputFile
        } finally {
            workDir.deleteRecursively()
        }
    }

    private suspend fun exportWithTransformer(
        composition: Composition,
        outputFile: File,
        targetHeight: Int?,
        preferHevc: Boolean,
        onProgress: (RenderProgress) -> Unit,
    ) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<Unit> { cont ->
            val progressHolder = ProgressHolder()
            var finished = false
            var poller: Runnable? = null

            val listener = object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finished = true
                    poller?.let { mainHandler.removeCallbacks(it) }
                    activeTransformer = null
                    onProgress(RenderProgress(100, "Export complete"))
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    finished = true
                    poller?.let { mainHandler.removeCallbacks(it) }
                    activeTransformer = null
                    if (cont.isActive) {
                        cont.resumeWithException(exportException)
                    }
                }
            }

            val codecInfo = HardwareCodecHelper.inspectDeviceEncoders()
            val useHevc = preferHevc && codecInfo.hevcEncoderName != null
            val encoderFactory = HardwareCodecHelper.buildEncoderFactory(
                context = context,
                targetHeight = targetHeight,
                preferHevc = useHevc,
            )
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(if (useHevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoderFactory)
                .addListener(listener)
                .build()
            activeTransformer = transformer

            cont.invokeOnCancellation {
                finished = true
                poller?.let { mainHandler.removeCallbacks(it) }
                mainHandler.post {
                    runCatching { transformer.cancel() }
                    activeTransformer = null
                }
            }

            transformer.start(composition, outputFile.absolutePath)

            val runnable = object : Runnable {
                override fun run() {
                    if (finished || !cont.isActive) return
                    val state = transformer.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        val mapped = (10 + (progressHolder.progress * 0.9f)).toInt().coerceIn(10, 99)
                        onProgress(RenderProgress(mapped, "Rendering MP4 locally ($mapped%)"))
                    }
                    mainHandler.postDelayed(this, 350L)
                }
            }
            poller = runnable
            mainHandler.postDelayed(runnable, 350L)
        }
    }

    fun cancelRender() {
        mainHandler.post {
            runCatching { activeTransformer?.cancel() }
            activeTransformer = null
        }
    }

    private fun renderSubtitleBitmap(
        text: String,
        canvasWidth: Int,
        typeface: Typeface,
        fontSizePx: Float,
        showBackdrop: Boolean,
    ): Bitmap {
        val canvasHeight = 360
        val bitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT)

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = fontSizePx.coerceIn(24f, 68f)
            this.typeface = typeface
            val shadowRadius = if (showBackdrop) 4f else 7f
            setShadowLayer(shadowRadius, 0f, 2f, Color.argb(235, 0, 0, 0))
        }

        val maxTextWidth = (canvasWidth * 0.86f).toInt()
        val staticLayout = StaticLayout.Builder
            .obtain(text, 0, text.length, textPaint, maxTextWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(8f, 1.12f)
            .setIncludePad(true)
            .setMaxLines(3)
            .build()

        val textHeight = staticLayout.height.toFloat()
        var maxLineWidth = 0f
        for (i in 0 until staticLayout.lineCount) {
            maxLineWidth = maxOf(maxLineWidth, staticLayout.getLineWidth(i))
        }

        val padX = 32f
        val padY = 20f
        val bottomMargin = 24f
        val boxWidth = (maxLineWidth + padX * 2).coerceAtMost(canvasWidth * 0.92f)
        val boxLeft = (canvasWidth - boxWidth) / 2f
        val boxBottom = canvasHeight - bottomMargin
        val boxTop = (boxBottom - textHeight - padY * 2).coerceAtLeast(8f)

        if (showBackdrop) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(180, 12, 12, 16)
            }
            canvas.drawRoundRect(
                RectF(boxLeft, boxTop, boxLeft + boxWidth, boxBottom),
                20f,
                20f,
                bgPaint
            )
        }

        canvas.save()
        canvas.translate((canvasWidth - maxTextWidth) / 2f, boxTop + padY)
        staticLayout.draw(canvas)
        canvas.restore()

        return bitmap
    }

    private fun createSilenceWav(durationMs: Long, sampleRate: Int, channels: Int, outFile: File) {
        val safeRate = sampleRate.coerceIn(8_000, 96_000)
        val safeChannels = channels.coerceIn(1, 2)
        val bytesPerFrame = safeChannels * 2
        val numFrames = ((safeRate * durationMs) / 1000L).toInt().coerceAtLeast(safeRate / 100)
        val dataBytes = numFrames * bytesPerFrame
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataBytes)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(safeChannels.toShort())
            putInt(safeRate)
            putInt(safeRate * bytesPerFrame)
            putShort(bytesPerFrame.toShort())
            putShort(16)
            put("data".toByteArray())
            putInt(dataBytes)
        }.array()

        FileOutputStream(outFile).use { out ->
            out.write(header)
            val zeros = ByteArray(minOf(dataBytes, 32 * 1024))
            var rem = dataBytes
            while (rem > 0) {
                val writeLen = minOf(rem, zeros.size)
                out.write(zeros, 0, writeLen)
                rem -= writeLen
            }
        }
    }
}

@OptIn(UnstableApi::class)
private object EffectsWrapper {
    fun build(
        audioProcessors: List<AudioProcessor>,
        videoEffects: List<Effect>,
    ): androidx.media3.transformer.Effects {
        return androidx.media3.transformer.Effects(audioProcessors, videoEffects)
    }
}
