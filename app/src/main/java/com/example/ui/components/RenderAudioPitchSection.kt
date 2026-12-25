package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.VIDEO_CODEC_H264
import com.example.data.local.VIDEO_CODEC_HEVC
import com.example.media.HardwareCodecInfo
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private data class VoicePitchPreset(
    val id: String,
    val label: String,
    val speed: Float,
    val pitchSemitones: Float,
)

private val VOICE_PITCH_PRESETS = listOf(
    VoicePitchPreset("normal", "Normal", 1.0f, 0f),
    VoicePitchPreset("deep", "Deep -2st", 1.0f, -2f),
    VoicePitchPreset("bright", "Bright +2st", 1.0f, 2f),
    VoicePitchPreset("fast", "Fast 1.15x", 1.15f, 0f),
)

@Composable
fun RenderAudioPitchSection(
    voiceSpeed: Float,
    pitchSemitones: Float,
    videoCodec: String,
    codecInfo: HardwareCodecInfo,
    onUpdateAudioCodec: (speed: Float, pitchSemitones: Float, codec: String) -> Unit,
) {
    val pitchLabel = when {
        abs(pitchSemitones) < 0.1f -> "0 st (Normal)"
        pitchSemitones > 0f -> "+${pitchSemitones.roundToInt()} st"
        else -> "${pitchSemitones.roundToInt()} st"
    }

    DarkStudioCard {
        Text(
            text = "Narration Tempo & Pitch (Audio Processing)",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Time-stretch narration & shift pitch via Media3 Sonic (16 KB-safe) before AAC mix-mux.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )
        Spacer(Modifier.height(10.dp))

        // Quick preset chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            VOICE_PITCH_PRESETS.forEach { preset ->
                val isSelected = abs(voiceSpeed - preset.speed) < 0.02f &&
                    abs(pitchSemitones - preset.pitchSemitones) < 0.2f
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) EmberSoft else ObsidianBg,
                    border = BorderStroke(1.dp, if (isSelected) EmberRed else SubtleBorder),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            onUpdateAudioCodec(preset.speed, preset.pitchSemitones, videoCodec)
                        }
                        .testTag("pitch_preset_${preset.id}"),
                ) {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) TextPrimary else TextSecondary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Narration Tempo (Speed)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(
                text = String.format(Locale.US, "%.2fx", voiceSpeed),
                style = MaterialTheme.typography.labelMedium,
                color = EmberRed,
            )
        }
        Slider(
            value = voiceSpeed,
            onValueChange = { onUpdateAudioCodec(it, pitchSemitones, videoCodec) },
            valueRange = 0.75f..1.45f,
            colors = SliderDefaults.colors(
                thumbColor = EmberRed,
                activeTrackColor = EmberRed,
                inactiveTrackColor = CardSurfaceElevated,
            ),
            modifier = Modifier.testTag("render_voice_speed_slider"),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Voice Pitch Shift", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(
                text = pitchLabel,
                style = MaterialTheme.typography.labelMedium,
                color = EmberRed,
            )
        }
        Slider(
            value = pitchSemitones,
            onValueChange = { v ->
                val snapped = v.roundToInt().toFloat()
                onUpdateAudioCodec(voiceSpeed, snapped, videoCodec)
            },
            valueRange = -5f..5f,
            steps = 9,
            colors = SliderDefaults.colors(
                thumbColor = EmberRed,
                activeTrackColor = EmberRed,
                inactiveTrackColor = CardSurfaceElevated,
            ),
            modifier = Modifier.testTag("render_voice_pitch_slider"),
        )

        Spacer(Modifier.height(10.dp))
        Text(
            text = "MediaCodec Hardware Encoder",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = codecInfo.encoderLabelFor(videoCodec == VIDEO_CODEC_HEVC),
            style = MaterialTheme.typography.labelSmall,
            color = SuccessGreen,
        )
        Spacer(Modifier.height(8.dp))
        SegmentedToggle(
            options = listOf("H.264 (AVC)", "HEVC (H.265)"),
            selectedIndex = if (videoCodec == VIDEO_CODEC_HEVC && codecInfo.hevcEncoderName != null) 1 else 0,
            onSelect = { idx ->
                val chosen = if (idx == 1 && codecInfo.hevcEncoderName != null) {
                    VIDEO_CODEC_HEVC
                } else {
                    VIDEO_CODEC_H264
                }
                onUpdateAudioCodec(voiceSpeed, pitchSemitones, chosen)
            },
            testTagPrefix = "render_codec_toggle",
        )
        if (codecInfo.hevcEncoderName == null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "HEVC encoder not available on this device; using H.264 hardware/software fallback.",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
            )
        }
    }
}
