package com.example.media

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.tts.AudioLoudnessNormalizer
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Low-level MP4 concatenation & audio mix-mux utilities matching the on-device pipeline:
 *
 * 1. [concatVideoParts] copies compressed video samples from every part MP4 sequentially into a
 *    single video-only MP4 with monotonically advancing PTS (**zero video re-encoding**).
 * 2. [muxFinalMixed] mixes narration WAV clips (+ optional Sonic tempo/pitch processing),
 *    optional ducked original video audio, and optional looped background music, encodes ONLY the
 *    audio track to AAC (`audio/mp4a-latm`) via [MediaCodec], and interleaves it straight with the
 *    copied compressed video track into the final MP4 via [MediaExtractor]/[MediaMuxer].
 */
object Mp4Tools {

    const val MIX_SAMPLE_RATE = 44_100
    const val MIX_CHANNELS = 2
    const val AAC_BITRATE = 128_000
    const val AAC_MIME = MediaFormat.MIMETYPE_AUDIO_AAC // "audio/mp4a-latm"
    private const val CODEC_TIMEOUT_US = 10_000L
    private const val COPY_BUFFER_BYTES = 2 * 1024 * 1024
    private const val MIX_CHUNK_FRAMES = 4096

    data class WavPcmData(
        val samples: ShortArray,
        val sampleRate: Int,
        val channels: Int,
    ) {
        val frameCount: Int get() = if (channels > 0) samples.size / channels else 0
    }

    data class ConcatVideoResult(
        val totalDurationUs: Long,
        val partStartTimesUs: List<Long>,
        val partEndTimesUs: List<Long>,
    )

    /**
     * Concatenates pre-rendered compatible video-only MP4 part files into [outputVideoFile]
     * without re-encoding any video frames. Returns exact total duration and per-part PTS ranges
     * in microseconds so audio mixing locks onto the exact video timestamps with zero drift.
     */
    fun concatVideoParts(
        partFiles: List<File>,
        outputVideoFile: File,
        isCancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (index: Int, total: Int) -> Unit = { _, _ -> },
    ): ConcatVideoResult {
        require(partFiles.isNotEmpty()) { "No rendered video parts to concatenate." }
        outputVideoFile.parentFile?.mkdirs()
        if (outputVideoFile.exists()) outputVideoFile.delete()

        val muxer = MediaMuxer(outputVideoFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerTrack = -1
        var muxerStarted = false
        val buffer = ByteBuffer.allocateDirect(COPY_BUFFER_BYTES)
        val bufferInfo = MediaCodec.BufferInfo()
        var timelineOffsetUs = 0L
        var defaultFrameDurUs = 33_333L
        val partStartTimesUs = ArrayList<Long>(partFiles.size)
        val partEndTimesUs = ArrayList<Long>(partFiles.size)

        try {
            partFiles.forEachIndexed { partIdx, partFile ->
                if (isCancelled.get()) throw InterruptedException("Render cancelled")
                val partStartUs = timelineOffsetUs
                if (!partFile.exists() || partFile.length() == 0L) {
                    partStartTimesUs.add(partStartUs)
                    partEndTimesUs.add(partStartUs)
                    return@forEachIndexed
                }

                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(partFile.absolutePath)
                    val videoTrack = findTrackByPrefix(extractor, "video/")
                    if (videoTrack < 0) {
                        partStartTimesUs.add(partStartUs)
                        partEndTimesUs.add(partStartUs)
                        return@forEachIndexed
                    }
                    val format = extractor.getTrackFormat(videoTrack)
                    if (!muxerStarted) {
                        val fps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(30)
                        } else {
                            30
                        }.coerceIn(15, 60)
                        defaultFrameDurUs = 1_000_000L / fps
                        muxerTrack = muxer.addTrack(format)
                        muxer.start()
                        muxerStarted = true
                    }

                    extractor.selectTrack(videoTrack)
                    var partFirstPtsUs = -1L
                    var lastWrittenPtsUs = timelineOffsetUs - defaultFrameDurUs
                    var prevSamplePtsUs = -1L
                    var observedFrameDurUs = defaultFrameDurUs

                    while (true) {
                        if (isCancelled.get()) throw InterruptedException("Render cancelled")
                        buffer.clear()
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) break

                        val sampleTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                        if (partFirstPtsUs < 0L) partFirstPtsUs = sampleTimeUs
                        if (prevSamplePtsUs >= 0L && sampleTimeUs > prevSamplePtsUs) {
                            val delta = sampleTimeUs - prevSamplePtsUs
                            if (delta in 10_000L..67_000L) observedFrameDurUs = delta
                        }
                        prevSamplePtsUs = sampleTimeUs

                        val mappedPtsUs = timelineOffsetUs + (sampleTimeUs - partFirstPtsUs).coerceAtLeast(0L)
                        val monotonicPtsUs = if (mappedPtsUs <= lastWrittenPtsUs) {
                            lastWrittenPtsUs + observedFrameDurUs
                        } else {
                            mappedPtsUs
                        }
                        lastWrittenPtsUs = monotonicPtsUs

                        val flags = convertExtractorFlagsToCodecFlags(extractor.sampleFlags)
                        bufferInfo.set(0, size, monotonicPtsUs, flags)
                        buffer.position(0)
                        buffer.limit(size)
                        muxer.writeSampleData(muxerTrack, buffer, bufferInfo)
                        extractor.advance()
                    }

                    if (lastWrittenPtsUs >= timelineOffsetUs) {
                        timelineOffsetUs = lastWrittenPtsUs + observedFrameDurUs
                    }
                    partStartTimesUs.add(partStartUs)
                    partEndTimesUs.add(timelineOffsetUs)
                    onProgress(partIdx + 1, partFiles.size)
                } finally {
                    runCatching { extractor.release() }
                }
            }

            check(muxerStarted && timelineOffsetUs > 0L) {
                "Concatenation produced no video samples."
            }
            return ConcatVideoResult(
                totalDurationUs = timelineOffsetUs,
                partStartTimesUs = partStartTimesUs,
                partEndTimesUs = partEndTimesUs,
            )
        } finally {
            runCatching {
                if (muxerStarted) muxer.stop()
                muxer.release()
            }
        }
    }

    /**
     * Mixes narration WAV clips (+ optional Sonic tempo/pitch shift), optional original source
     * audio, and optional looped BGM music, encodes the mixed audio to AAC (`audio/mp4a-latm`)
     * via [MediaCodec], and interleaves it straight with the copied compressed video track from
     * [concatVideoFile] into [outputMp4File] (**zero video re-encoding**).
     */
    fun muxFinalMixed(
        concatVideoFile: File,
        videoDurationUs: Long,
        sourceVideoFile: File,
        sourceHasAudio: Boolean,
        timeline: List<RenderSegmentTimeline>,
        settings: RenderSettings,
        workDir: File,
        outputMp4File: File,
        isCancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (percent0To100: Int, label: String) -> Unit = { _, _ -> },
    ) {
        workDir.mkdirs()
        outputMp4File.parentFile?.mkdirs()
        if (outputMp4File.exists()) outputMp4File.delete()

        val tempAacM4a = File(workDir, "mixed_audio.m4a")
        val tempOrigPcm = File(workDir, "orig_audio.pcm")
        val tempBgmPcm = File(workDir, "bgm_audio.pcm")

        try {
            onProgress(10, "Preparing narration & mixing tracks...")

            // Optional: decode BGM track once to raw 44.1kHz stereo PCM temp file (streams low-RAM)
            val bgmFile = settings.bgmAudioPath.takeIf { it.isNotBlank() }?.let { File(it) }
                ?.takeIf { it.exists() && settings.safeBgmVolume > 0.01f }
            val hasBgmPcm = if (bgmFile != null) {
                onProgress(18, "Decoding background music track...")
                decodeMediaAudioToRawPcm(bgmFile, tempBgmPcm, MIX_SAMPLE_RATE, MIX_CHANNELS, maxDurationMs = 10 * 60 * 1000L, isCancelled = isCancelled)
            } else {
                false
            }

            // Optional: decode original video audio to raw PCM for slot-aligned ducking & KOV silent gaps
            val keepOrig = (settings.safeOriginalAudioVolume > 0.01f || settings.keepOriginalVideo) &&
                sourceHasAudio && sourceVideoFile.exists()
            val hasOrigPcm = if (keepOrig) {
                onProgress(28, "Decoding original video audio for ducking...")
                val maxSrcEndMs = (timeline.maxOfOrNull { it.videoEndMs } ?: 0L) + 2_000L
                decodeMediaAudioToRawPcm(sourceVideoFile, tempOrigPcm, MIX_SAMPLE_RATE, MIX_CHANNELS, maxDurationMs = maxSrcEndMs, isCancelled = isCancelled)
            } else {
                false
            }

            val totalAudioDurationUs = maxOf(
                videoDurationUs,
                timeline.maxOfOrNull { it.timelineEndUs } ?: 0L,
            ).coerceAtLeast(500_000L)

            onProgress(40, "Mixing narration & encoding AAC (audio/mp4a-latm)...")
            encodeMixedPcmToAacM4a(
                timeline = timeline,
                totalDurationUs = totalAudioDurationUs,
                settings = settings,
                origPcmFile = if (hasOrigPcm) tempOrigPcm else null,
                bgmPcmFile = if (hasBgmPcm) tempBgmPcm else null,
                workDir = workDir,
                outputM4a = tempAacM4a,
                isCancelled = isCancelled,
                onProgress = { pct ->
                    onProgress(40 + (pct * 0.45f).toInt(), "Encoding AAC audio mix ($pct%)...")
                },
            )

            onProgress(88, "Muxing video copy + AAC audio into final MP4...")
            interleaveVideoAndAac(
                videoFile = concatVideoFile,
                aacM4aFile = tempAacM4a,
                outputMp4File = outputMp4File,
                isCancelled = isCancelled,
            )
            onProgress(100, "Final MP4 mux complete")
        } finally {
            tempAacM4a.delete()
            tempOrigPcm.delete()
            tempBgmPcm.delete()
        }
    }

    /**
     * Streams mixed 16-bit stereo 44.1kHz PCM chunks directly into a [MediaCodec] AAC encoder and
     * writes an audio-only M4A container. Keeps peak memory under a few megabytes even for long recaps.
     */
    private fun encodeMixedPcmToAacM4a(
        timeline: List<RenderSegmentTimeline>,
        totalDurationUs: Long,
        settings: RenderSettings,
        origPcmFile: File?,
        bgmPcmFile: File?,
        workDir: File,
        outputM4a: File,
        isCancelled: AtomicBoolean,
        onProgress: (Int) -> Unit,
    ) {
        if (outputM4a.exists()) outputM4a.delete()

        val format = MediaFormat.createAudioFormat(AAC_MIME, MIX_SAMPLE_RATE, MIX_CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, AAC_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }
        val encoder = MediaCodec.createEncoderByType(AAC_MIME)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val muxer = MediaMuxer(outputM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerTrack = -1
        var muxerStarted = false
        val encInfo = MediaCodec.BufferInfo()

        val totalFrames = ((totalDurationUs.toDouble() / 1_000_000.0) * MIX_SAMPLE_RATE).toLong().coerceAtLeast(1024L)
        val voiceSpeed = settings.safeVoiceSpeed
        val pitchFactor = OnDeviceVideoRenderer.semitonesToPitchFactor(settings.voicePitchSemitones)
        val useSonic = abs(voiceSpeed - 1.0f) > 0.01f || abs(settings.voicePitchSemitones) > 0.05f

        val bgmRaf = bgmPcmFile?.takeIf { it.exists() && it.length() >= 4L }?.let { RandomAccessFile(it, "r") }
        val bgmTotalFrames = (bgmRaf?.length() ?: 0L) / (MIX_CHANNELS * 2)
        val origRaf = origPcmFile?.takeIf { it.exists() && it.length() >= 4L }?.let { RandomAccessFile(it, "r") }
        val origTotalFrames = (origRaf?.length() ?: 0L) / (MIX_CHANNELS * 2)
        val bgmGain = settings.safeBgmVolume
        val origGain = settings.safeOriginalAudioVolume

        // Track slot pointer & lazily load/process only the active narration clip
        var slotIdx = 0
        var activeClipSlotIdx = -1
        var activeClipStereoPcm: ShortArray? = null
        var activeClipStartFrame = 0L

        val chunkFloats = FloatArray(MIX_CHUNK_FRAMES * MIX_CHANNELS)
        val bgmBytes = ByteArray(MIX_CHUNK_FRAMES * MIX_CHANNELS * 2)
        val origCacheWindowFrames = 16_384
        var origCacheStartFrame = -1L
        var origCacheFrameCount = 0
        var origCacheSamples = ShortArray(0)
        val origReadBytes = ByteArray(origCacheWindowFrames * MIX_CHANNELS * 2)
        val pcmChunkBytes = ByteArray(MIX_CHUNK_FRAMES * MIX_CHANNELS * 2)
        val pcmOutBb = ByteBuffer.wrap(pcmChunkBytes).order(ByteOrder.LITTLE_ENDIAN)

        var frameCursor = 0L
        var lastReportedPct = -1

        try {
            val drainEncoder = { eos: Boolean ->
                var done = false
                var idle = 0
                while (!done) {
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, if (eos) CODEC_TIMEOUT_US else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!eos) done = true
                            else if (++idle > 200) done = true
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerTrack = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            idle = 0
                            val buf = encoder.getOutputBuffer(outIdx)
                            if (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                                encInfo.size = 0
                            }
                            if (encInfo.size > 0 && muxerStarted && buf != null) {
                                buf.position(encInfo.offset)
                                buf.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxerTrack, buf, encInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                done = true
                            }
                        }
                        else -> done = true
                    }
                }
            }

            while (frameCursor < totalFrames) {
                if (isCancelled.get()) throw InterruptedException("Render cancelled")

                val framesThisChunk = min(MIX_CHUNK_FRAMES.toLong(), totalFrames - frameCursor).toInt()
                val sampleCount = framesThisChunk * MIX_CHANNELS
                chunkFloats.fill(0f, 0, sampleCount)

                // 1. Mix narration + optional ducked original audio aligned to timeline slots
                for (f in 0 until framesThisChunk) {
                    val globalFrame = frameCursor + f
                    val globalUs = (globalFrame * 1_000_000L) / MIX_SAMPLE_RATE

                    while (slotIdx < timeline.size && globalUs >= timeline[slotIdx].timelineEndUs) {
                        slotIdx++
                    }
                    if (slotIdx < timeline.size) {
                        val slot = timeline[slotIdx]
                        if (globalUs >= slot.timelineStartUs && globalUs < slot.timelineEndUs) {
                            // Lazily decode/normalize/Sonic-process the narration clip for spoken slots only
                            if (activeClipSlotIdx != slotIdx) {
                                activeClipSlotIdx = slotIdx
                                activeClipStartFrame = (slot.timelineStartUs * MIX_SAMPLE_RATE) / 1_000_000L
                                activeClipStereoPcm = if (slot.isOriginalGap || slot.segment.voiceAudioPath.isBlank()) {
                                    null
                                } else {
                                    loadNarrationClipAsStereoMixRate(
                                        slot = slot,
                                        normalizeLoudness = settings.normalizeVoiceLoudness,
                                        useSonic = useSonic,
                                        voiceSpeed = voiceSpeed,
                                        pitchFactor = pitchFactor,
                                        trimSilence = true,
                                        workDir = workDir,
                                    )
                                }
                            }
                            val clipPcm = activeClipStereoPcm
                            if (clipPcm != null) {
                                val clipFrame = (globalFrame - activeClipStartFrame).toInt()
                                val srcPos = clipFrame * MIX_CHANNELS
                                if (clipFrame >= 0 && srcPos + 1 < clipPcm.size) {
                                    chunkFloats[f * 2] += clipPcm[srcPos].toFloat() / 32768f
                                    chunkFloats[f * 2 + 1] += clipPcm[srcPos + 1].toFloat() / 32768f
                                }
                            }

                            // Optional original video audio (buffered window reads, zero per-sample syscalls)
                            if (origRaf != null && origTotalFrames > 0L) {
                                val slotOffsetUs = globalUs - slot.timelineStartUs
                                val srcUs = (slot.videoStartMs * 1000L) + (slotOffsetUs * slot.speedFactor).toLong()
                                val srcFrame = (srcUs * MIX_SAMPLE_RATE) / 1_000_000L
                                if (srcFrame in 0L until origTotalFrames) {
                                    if (srcFrame < origCacheStartFrame || srcFrame >= origCacheStartFrame + origCacheFrameCount) {
                                        val loadStart = srcFrame.coerceIn(0L, origTotalFrames - 1L)
                                        val framesToRead = min(origCacheWindowFrames.toLong(), origTotalFrames - loadStart).toInt()
                                        val bytesToRead = framesToRead * MIX_CHANNELS * 2
                                        origRaf.seek(loadStart * MIX_CHANNELS * 2L)
                                        val got = origRaf.read(origReadBytes, 0, bytesToRead)
                                        if (got >= 4) {
                                            val gotFrames = got / (MIX_CHANNELS * 2)
                                            if (origCacheSamples.size < gotFrames * 2) {
                                                origCacheSamples = ShortArray(gotFrames * 2)
                                            }
                                            val bb = ByteBuffer.wrap(origReadBytes, 0, gotFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
                                            for (k in 0 until gotFrames * 2) {
                                                origCacheSamples[k] = bb.short
                                            }
                                            origCacheStartFrame = loadStart
                                            origCacheFrameCount = gotFrames
                                        } else {
                                            origCacheStartFrame = -1L
                                            origCacheFrameCount = 0
                                        }
                                    }
                                    val cacheIdx = (srcFrame - origCacheStartFrame).toInt()
                                    if (cacheIdx in 0 until origCacheFrameCount) {
                                        // Full natural volume during Keep Original Video silent gaps; ducked gain during narration
                                        val effectiveOrigGain = if (slot.isOriginalGap) 1.0f else origGain
                                        if (effectiveOrigGain > 0.001f) {
                                            chunkFloats[f * 2] += (origCacheSamples[cacheIdx * 2].toFloat() / 32768f) * effectiveOrigGain
                                            chunkFloats[f * 2 + 1] += (origCacheSamples[cacheIdx * 2 + 1].toFloat() / 32768f) * effectiveOrigGain
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Mix optional looped BGM track
                if (bgmRaf != null && bgmTotalFrames > 0L) {
                    var filled = 0
                    while (filled < framesThisChunk) {
                        val bgmPos = (frameCursor + filled) % bgmTotalFrames
                        val avail = min((framesThisChunk - filled).toLong(), bgmTotalFrames - bgmPos).toInt()
                        val bytesToRead = avail * MIX_CHANNELS * 2
                        bgmRaf.seek(bgmPos * MIX_CHANNELS * 2)
                        val got = bgmRaf.read(bgmBytes, 0, bytesToRead)
                        if (got < 4) break
                        val gotFrames = got / (MIX_CHANNELS * 2)
                        val bb = ByteBuffer.wrap(bgmBytes, 0, gotFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
                        for (k in 0 until gotFrames) {
                            val idxOut = (filled + k) * 2
                            chunkFloats[idxOut] += (bb.short.toFloat() / 32768f) * bgmGain
                            chunkFloats[idxOut + 1] += (bb.short.toFloat() / 32768f) * bgmGain
                        }
                        filled += gotFrames
                    }
                }

                // 3. Soft-limit combined mix & convert to 16-bit LE PCM
                pcmOutBb.clear()
                for (i in 0 until sampleCount) {
                    val limited = AudioLoudnessNormalizer.softLimit(chunkFloats[i], AudioLoudnessNormalizer.MAX_PEAK_LINEAR)
                    val s = (limited * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                    pcmOutBb.putShort(s)
                }

                // 4. Feed chunk to MediaCodec AAC encoder (always 4-byte stereo frame-aligned)
                val chunkBytesLen = sampleCount * 2
                var byteOffset = 0
                while (byteOffset < chunkBytesLen) {
                    val inIdx = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx) ?: continue
                        inBuf.clear()
                        val rawLen = min(inBuf.remaining(), chunkBytesLen - byteOffset)
                        val writeLen = rawLen and 3.inv()
                        if (writeLen <= 0) break
                        inBuf.put(pcmChunkBytes, byteOffset, writeLen)
                        val ptsUs = ((frameCursor + (byteOffset / 4)) * 1_000_000L) / MIX_SAMPLE_RATE
                        encoder.queueInputBuffer(inIdx, 0, writeLen, ptsUs, 0)
                        byteOffset += writeLen
                    }
                    drainEncoder(false)
                }

                frameCursor += framesThisChunk
                val pct = ((frameCursor * 100L) / totalFrames).toInt().coerceIn(0, 99)
                if (pct >= lastReportedPct + 5) {
                    lastReportedPct = pct
                    onProgress(pct)
                }
            }

            // Signal EOS to AAC encoder
            while (true) {
                val inIdx = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                if (inIdx >= 0) {
                    encoder.queueInputBuffer(
                        inIdx,
                        0,
                        0,
                        (totalFrames * 1_000_000L) / MIX_SAMPLE_RATE,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                    )
                    break
                }
                drainEncoder(false)
            }
            drainEncoder(true)
            check(muxerStarted && outputM4a.exists() && outputM4a.length() > 0L) {
                "AAC encoder produced empty audio stream."
            }
        } finally {
            runCatching { bgmRaf?.close() }
            runCatching { origRaf?.close() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching {
                if (muxerStarted) muxer.stop()
                muxer.release()
            }
        }
    }

    /**
     * Copies compressed video packets from [videoFile] and compressed AAC packets from [aacM4aFile]
     * straight into [outputMp4File] without re-encoding either stream, interleaved by PTS.
     */
    private fun interleaveVideoAndAac(
        videoFile: File,
        aacM4aFile: File,
        outputMp4File: File,
        isCancelled: AtomicBoolean,
    ) {
        val vExtractor = MediaExtractor()
        val aExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            vExtractor.setDataSource(videoFile.absolutePath)
            val vTrackIn = findTrackByPrefix(vExtractor, "video/")
            require(vTrackIn >= 0) { "Concatenated video file has no video track." }
            vExtractor.selectTrack(vTrackIn)

            aExtractor.setDataSource(aacM4aFile.absolutePath)
            val aTrackIn = findTrackByPrefix(aExtractor, "audio/")
            require(aTrackIn >= 0) { "Encoded AAC file has no audio track." }
            aExtractor.selectTrack(aTrackIn)

            muxer = MediaMuxer(outputMp4File.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val vTrackOut = muxer.addTrack(vExtractor.getTrackFormat(vTrackIn))
            val aTrackOut = muxer.addTrack(aExtractor.getTrackFormat(aTrackIn))
            muxer.start()
            muxerStarted = true

            val vBuf = ByteBuffer.allocateDirect(COPY_BUFFER_BYTES)
            val aBuf = ByteBuffer.allocateDirect(256 * 1024)
            val info = MediaCodec.BufferInfo()

            var vSize = vExtractor.readSampleData(vBuf, 0)
            var vTime = if (vSize >= 0) vExtractor.sampleTime.coerceAtLeast(0L) else Long.MAX_VALUE
            var vFlags = if (vSize >= 0) convertExtractorFlagsToCodecFlags(vExtractor.sampleFlags) else 0

            var aSize = aExtractor.readSampleData(aBuf, 0)
            var aTime = if (aSize >= 0) aExtractor.sampleTime.coerceAtLeast(0L) else Long.MAX_VALUE
            var aFlags = if (aSize >= 0) convertExtractorFlagsToCodecFlags(aExtractor.sampleFlags) else 0

            while (vSize >= 0 || aSize >= 0) {
                if (isCancelled.get()) throw InterruptedException("Render cancelled")

                if (vSize >= 0 && vTime <= aTime) {
                    info.set(0, vSize, vTime, vFlags)
                    vBuf.position(0)
                    vBuf.limit(vSize)
                    muxer.writeSampleData(vTrackOut, vBuf, info)
                    vExtractor.advance()
                    vBuf.clear()
                    vSize = vExtractor.readSampleData(vBuf, 0)
                    vTime = if (vSize >= 0) vExtractor.sampleTime.coerceAtLeast(0L) else Long.MAX_VALUE
                    vFlags = if (vSize >= 0) convertExtractorFlagsToCodecFlags(vExtractor.sampleFlags) else 0
                } else if (aSize >= 0) {
                    info.set(0, aSize, aTime, aFlags)
                    aBuf.position(0)
                    aBuf.limit(aSize)
                    muxer.writeSampleData(aTrackOut, aBuf, info)
                    aExtractor.advance()
                    aBuf.clear()
                    aSize = aExtractor.readSampleData(aBuf, 0)
                    aTime = if (aSize >= 0) aExtractor.sampleTime.coerceAtLeast(0L) else Long.MAX_VALUE
                    aFlags = if (aSize >= 0) convertExtractorFlagsToCodecFlags(aExtractor.sampleFlags) else 0
                }
            }
        } finally {
            runCatching { vExtractor.release() }
            runCatching { aExtractor.release() }
            runCatching {
                if (muxerStarted) muxer?.stop()
                muxer?.release()
            }
        }
    }

    private fun loadNarrationClipAsStereoMixRate(
        slot: RenderSegmentTimeline,
        normalizeLoudness: Boolean,
        useSonic: Boolean,
        voiceSpeed: Float,
        pitchFactor: Float,
        trimSilence: Boolean,
        workDir: File,
    ): ShortArray? {
        val rawFile = File(slot.segment.voiceAudioPath)
        if (!rawFile.exists()) return null
        val sourceFile = if (normalizeLoudness) {
            val normFile = File(workDir, "norm_${slot.segment.id}.wav")
            val ok = AudioLoudnessNormalizer.normalizeWav(rawFile, normFile)
            if (ok && normFile.exists()) normFile else rawFile
        } else {
            rawFile
        }
        val wav = readWavPcm16(sourceFile) ?: return null
        val trimmed = if (trimSilence) {
            trimEdgeSilence(wav.samples, wav.sampleRate, wav.channels)
        } else {
            wav.samples
        }
        val baseWav = WavPcmData(trimmed, wav.sampleRate, wav.channels)
        val processed = if (useSonic) {
            applySonicTempoAndPitch(baseWav, voiceSpeed, pitchFactor)
        } else {
            baseWav
        }
        return resampleToStereo(
            samples = processed.samples,
            srcRate = processed.sampleRate,
            srcChannels = processed.channels,
            dstRate = MIX_SAMPLE_RATE,
        )
    }

    /**
     * Safely trims long dead silence at the very beginning and end of a TTS clip while
     * keeping gentle lead-in and tail cushions so Burmese consonants are never clipped.
     */
    fun trimEdgeSilence(
        samples: ShortArray,
        sampleRate: Int,
        channels: Int,
        keepLeadMs: Int = 35,
        keepTailMs: Int = 55,
        threshold: Int = 260,
    ): ShortArray {
        if (samples.isEmpty() || sampleRate <= 0 || channels <= 0) return samples
        val totalFrames = samples.size / channels
        if (totalFrames <= sampleRate / 5) return samples

        var firstActive = -1
        for (f in 0 until totalFrames) {
            var loud = false
            for (c in 0 until channels) {
                if (abs(samples[f * channels + c].toInt()) >= threshold) {
                    loud = true
                    break
                }
            }
            if (loud) {
                firstActive = f
                break
            }
        }
        if (firstActive < 0) return samples

        var lastActive = firstActive
        for (f in totalFrames - 1 downTo firstActive) {
            var loud = false
            for (c in 0 until channels) {
                if (abs(samples[f * channels + c].toInt()) >= threshold) {
                    loud = true
                    break
                }
            }
            if (loud) {
                lastActive = f
                break
            }
        }

        val leadFrames = ((sampleRate.toLong() * keepLeadMs) / 1000L).toInt()
        val tailFrames = ((sampleRate.toLong() * keepTailMs) / 1000L).toInt()
        val startFrame = (firstActive - leadFrames).coerceAtLeast(0)
        val endFrame = (lastActive + tailFrames + 1).coerceAtMost(totalFrames)
        if (endFrame - startFrame >= totalFrames - (sampleRate / 25)) return samples
        return samples.copyOfRange(startFrame * channels, endFrame * channels)
    }

    /**
     * Measures the real active speech duration of a TTS WAV file after trimming leading/trailing
     * dead silence so video slots and short-chunk subtitles lock tightly to the spoken voice.
     */
    fun measureTrimmedWavDurationMs(
        wavFile: File,
        trimSilence: Boolean = true,
    ): Long? {
        if (!wavFile.exists() || wavFile.length() <= 44L || wavFile.length() > 16L * 1024L * 1024L) {
            return null
        }
        val wav = readWavPcm16(wavFile) ?: return null
        if (wav.sampleRate <= 0 || wav.channels <= 0 || wav.samples.isEmpty()) return null
        val effective = if (trimSilence) {
            trimEdgeSilence(wav.samples, wav.sampleRate, wav.channels)
        } else {
            wav.samples
        }
        val frames = effective.size / wav.channels
        return ((frames * 1000L) / wav.sampleRate.toLong()).coerceAtLeast(150L)
    }

    @OptIn(UnstableApi::class)
    private fun applySonicTempoAndPitch(
        wav: WavPcmData,
        speed: Float,
        pitchFactor: Float,
    ): WavPcmData {
        return runCatching {
            val sonic = SonicAudioProcessor()
            val fmt = AudioProcessor.AudioFormat(
                wav.sampleRate,
                wav.channels,
                androidx.media3.common.C.ENCODING_PCM_16BIT,
            )
            sonic.setSpeed(speed.coerceIn(0.75f, 1.45f))
            sonic.setPitch(pitchFactor.coerceIn(0.6f, 1.6f))
            sonic.configure(fmt)
            sonic.flush()

            val inBytes = ByteBuffer.allocateDirect(wav.samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            inBytes.asShortBuffer().put(wav.samples)
            inBytes.limit(wav.samples.size * 2)
            inBytes.position(0)

            val outChunks = mutableListOf<ShortArray>()
            var totalOut = 0

            sonic.queueInput(inBytes)
            fun drain() {
                val outBuf = sonic.output
                if (outBuf.hasRemaining()) {
                    outBuf.order(ByteOrder.LITTLE_ENDIAN)
                    val count = outBuf.remaining() / 2
                    if (count > 0) {
                        val arr = ShortArray(count)
                        outBuf.asShortBuffer().get(arr)
                        outBuf.position(outBuf.position() + count * 2)
                        outChunks.add(arr)
                        totalOut += count
                    }
                }
            }
            drain()
            sonic.queueEndOfStream()
            var guard = 0
            while (!sonic.isEnded && guard++ < 100) {
                drain()
            }
            drain()
            sonic.reset()

            if (totalOut == 0) return@runCatching wav
            val merged = ShortArray(totalOut)
            var pos = 0
            for (c in outChunks) {
                System.arraycopy(c, 0, merged, pos, c.size)
                pos += c.size
            }
            WavPcmData(merged, wav.sampleRate, wav.channels)
        }.getOrDefault(wav)
    }

    /**
     * Decodes any Android-supported audio container (MP3, AAC, M4A, MP4 video audio track, etc.)
     * into a raw 16-bit little-endian stereo PCM file at [targetRate] Hz.
     */
    private fun decodeMediaAudioToRawPcm(
        inputFile: File,
        outPcmFile: File,
        targetRate: Int,
        targetChannels: Int,
        maxDurationMs: Long,
        isCancelled: AtomicBoolean,
    ): Boolean {
        if (!inputFile.exists()) return false
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        return runCatching {
            extractor.setDataSource(inputFile.absolutePath)
            val audioTrack = findTrackByPrefix(extractor, "audio/")
            if (audioTrack < 0) return@runCatching false
            val fmt = extractor.getTrackFormat(audioTrack)
            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.isBlank()) return@runCatching false

            extractor.selectTrack(audioTrack)
            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(fmt, null, null, 0)
                start()
            }

            var srcRate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else targetRate
            var srcChannels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
            val info = MediaCodec.BufferInfo()
            val maxPtsUs = maxDurationMs * 1000L
            var inputDone = false
            var outputDone = false
            var wroteAny = false

            outPcmFile.parentFile?.mkdirs()
            outPcmFile.outputStream().buffered().use { out ->
                val writeBb = ByteBuffer.allocate(32 * 1024).order(ByteOrder.LITTLE_ENDIAN)
                while (!outputDone) {
                    if (isCancelled.get()) throw InterruptedException("Render cancelled")

                    if (!inputDone) {
                        val inIdx = decoder!!.dequeueInputBuffer(CODEC_TIMEOUT_US)
                        if (inIdx >= 0) {
                            val inBuf = decoder!!.getInputBuffer(inIdx)
                            val size = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                            val pts = extractor.sampleTime
                            if (size < 0 || (maxPtsUs > 0L && pts > maxPtsUs)) {
                                decoder!!.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder!!.queueInputBuffer(inIdx, 0, size, pts, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = decoder!!.dequeueOutputBuffer(info, CODEC_TIMEOUT_US)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = decoder!!.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                srcRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = decoder!!.getOutputBuffer(outIdx)
                            if (info.size > 0 && outBuf != null) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                outBuf.order(ByteOrder.LITTLE_ENDIAN)
                                val sampleCount = info.size / 2
                                val shortArr = ShortArray(sampleCount)
                                for (i in 0 until sampleCount) shortArr[i] = outBuf.short
                                val stereo = resampleToStereo(shortArr, srcRate, srcChannels, targetRate)
                                if (stereo.isNotEmpty()) {
                                    var pos = 0
                                    while (pos < stereo.size) {
                                        writeBb.clear()
                                        val take = min(writeBb.remaining() / 2, stereo.size - pos)
                                        for (i in 0 until take) writeBb.putShort(stereo[pos + i])
                                        out.write(writeBb.array(), 0, take * 2)
                                        pos += take
                                    }
                                    wroteAny = true
                                }
                            }
                            decoder!!.releaseOutputBuffer(outIdx, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }
            wroteAny
        }.getOrDefault(false).also {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Parses a standard 16-bit PCM WAV file into [WavPcmData].
     */
    fun readWavPcm16(wavFile: File): WavPcmData? {
        if (!wavFile.exists() || wavFile.length() < 44L) return null
        return runCatching {
            val bytes = wavFile.readBytes()
            if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE"
            ) {
                return@runCatching null
            }
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            var offset = 12
            var channels = 1
            var sampleRate = 24_000
            var bits = 16
            var audioFormat = 1
            var dataOffset = -1
            var dataSize = 0
            while (offset + 8 <= bytes.size) {
                val id = String(bytes, offset, 4, Charsets.US_ASCII)
                val size = buf.getInt(offset + 4).coerceAtLeast(0)
                val start = offset + 8
                if (id == "fmt " && start + 16 <= bytes.size) {
                    audioFormat = buf.getShort(start).toInt() and 0xFFFF
                    channels = buf.getShort(start + 2).toInt() and 0xFFFF
                    sampleRate = buf.getInt(start + 4)
                    bits = buf.getShort(start + 14).toInt() and 0xFFFF
                } else if (id == "data") {
                    dataOffset = start
                    dataSize = if (size > 0) min(size, bytes.size - start) else (bytes.size - start)
                    break
                }
                val padded = size + (size and 1)
                if (padded <= 0 && id != "data") break
                offset = start + padded
            }
            if (audioFormat != 1 || bits != 16 || dataOffset < 0 || dataSize < 2 || channels !in 1..2) {
                return@runCatching null
            }
            val sampleCount = dataSize / 2
            val out = ShortArray(sampleCount)
            buf.position(dataOffset)
            for (i in 0 until sampleCount) {
                out[i] = buf.short
            }
            WavPcmData(out, sampleRate.coerceIn(8_000, 96_000), channels)
        }.getOrNull()
    }

    /**
     * Linearly resamples mono/stereo 16-bit PCM to stereo 16-bit PCM at [dstRate] Hz.
     * Pure Kotlin so it is directly unit-testable on JVM.
     */
    fun resampleToStereo(
        samples: ShortArray,
        srcRate: Int,
        srcChannels: Int,
        dstRate: Int,
    ): ShortArray {
        if (samples.isEmpty() || srcRate <= 0 || srcChannels <= 0 || dstRate <= 0) return ShortArray(0)
        val srcFrames = samples.size / srcChannels
        if (srcFrames <= 0) return ShortArray(0)

        if (srcRate == dstRate && srcChannels == 2) return samples
        if (srcRate == dstRate && srcChannels == 1) {
            val out = ShortArray(srcFrames * 2)
            for (i in 0 until srcFrames) {
                val s = samples[i]
                out[i * 2] = s
                out[i * 2 + 1] = s
            }
            return out
        }

        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val dstFrames = ((srcFrames.toDouble() * dstRate.toDouble()) / srcRate.toDouble()).roundToInt().coerceAtLeast(1)
        val out = ShortArray(dstFrames * 2)
        for (i in 0 until dstFrames) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, srcFrames - 1)
            val idx1 = min(idx0 + 1, srcFrames - 1)
            val frac = (srcPos - idx0).toFloat()

            val l0 = samples[idx0 * srcChannels].toFloat()
            val l1 = samples[idx1 * srcChannels].toFloat()
            val r0 = if (srcChannels >= 2) samples[idx0 * srcChannels + 1].toFloat() else l0
            val r1 = if (srcChannels >= 2) samples[idx1 * srcChannels + 1].toFloat() else l1

            out[i * 2] = (l0 + (l1 - l0) * frac).toInt().coerceIn(-32768, 32767).toShort()
            out[i * 2 + 1] = (r0 + (r1 - r0) * frac).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun findTrackByPrefix(extractor: MediaExtractor, prefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(prefix)) return i
        }
        return -1
    }

    private fun convertExtractorFlagsToCodecFlags(sampleFlags: Int): Int {
        var flags = 0
        if (sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        return flags
    }
}
