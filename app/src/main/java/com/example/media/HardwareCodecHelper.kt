package com.example.media

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.VideoEncoderSettings

data class HardwareCodecInfo(
    val h264EncoderName: String?,
    val hevcEncoderName: String?,
    val aacEncoderName: String?,
    val h264IsHardware: Boolean,
    val hevcIsHardware: Boolean,
) {
    val summaryLabel: String
        get() = buildString {
            if (h264EncoderName != null) {
                append(if (h264IsHardware) "HW H.264" else "SW H.264")
            }
            if (hevcEncoderName != null) {
                if (isNotEmpty()) append(" • ")
                append(if (hevcIsHardware) "HW HEVC" else "SW HEVC")
            }
            if (aacEncoderName != null) {
                if (isNotEmpty()) append(" • ")
                append("AAC")
            }
            if (isEmpty()) append("MediaCodec Fallback")
        }

    fun encoderLabelFor(preferHevc: Boolean): String = if (preferHevc && hevcEncoderName != null) {
        "${if (hevcIsHardware) "Hardware" else "Software"} HEVC ($hevcEncoderName)"
    } else if (h264EncoderName != null) {
        "${if (h264IsHardware) "Hardware" else "Software"} H.264 ($h264EncoderName)"
    } else {
        "System MediaCodec default"
    }
}

object HardwareCodecHelper {

    fun inspectDeviceEncoders(): HardwareCodecInfo {
        var h264Name: String? = null
        var h264Hw = false
        var hevcName: String? = null
        var hevcHw = false
        var aacName: String? = null

        val list = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos }.getOrNull()
            ?: return HardwareCodecInfo(null, null, null, false, false)

        for (info in list) {
            if (!info.isEncoder) continue
            val isHw = isHardwareAccelerated(info)
            val types = info.supportedTypes

            if (types.any { it.equals(MimeTypes.VIDEO_H264, ignoreCase = true) }) {
                if (h264Name == null || (isHw && !h264Hw)) {
                    h264Name = info.name
                    h264Hw = isHw
                }
            }
            if (types.any { it.equals(MimeTypes.VIDEO_H265, ignoreCase = true) }) {
                if (hevcName == null || (isHw && !hevcHw)) {
                    hevcName = info.name
                    hevcHw = isHw
                }
            }
            if (types.any { it.equals(MimeTypes.AUDIO_AAC, ignoreCase = true) } && aacName == null) {
                aacName = info.name
            }
        }

        return HardwareCodecInfo(
            h264EncoderName = h264Name,
            hevcEncoderName = hevcName,
            aacEncoderName = aacName,
            h264IsHardware = h264Hw,
            hevcIsHardware = hevcHw,
        )
    }

    private fun isHardwareAccelerated(info: MediaCodecInfo): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            info.isHardwareAccelerated && !info.isSoftwareOnly
        } else {
            val lower = info.name.lowercase()
            !lower.startsWith("omx.google.") && !lower.startsWith("c2.android.") && !lower.contains("sw")
        }
    }

    @OptIn(UnstableApi::class)
    fun buildEncoderFactory(
        context: Context,
        targetHeight: Int?,
        preferHevc: Boolean,
    ): DefaultEncoderFactory {
        val targetBitrate = when {
            targetHeight != null && targetHeight >= 1080 -> if (preferHevc) 6_000_000 else 8_500_000
            targetHeight != null && targetHeight >= 720 -> if (preferHevc) 3_500_000 else 5_000_000
            else -> if (preferHevc) 4_000_000 else 6_000_000
        }
        val videoSettings = VideoEncoderSettings.Builder()
            .setBitrate(targetBitrate)
            .build()

        return DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(videoSettings)
            .setEnableFallback(true)
            .build()
    }
}
