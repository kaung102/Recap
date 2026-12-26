package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.ApiKeySettings
import com.example.tts.EdgeTtsVoice
import com.example.ui.VoiceOverUiState
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.SubtleBorder
import com.example.ui.i18n.tr
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun EdgeTtsSection(
    settings: ApiKeySettings,
    uiState: VoiceOverUiState,
    hasSegments: Boolean,
    generatedCount: Int,
    totalCount: Int = 0,
    onSaveConfig: (voiceId: String, pitchHz: Int) -> Unit,
    onToggleSkipExisting: (Boolean) -> Unit,
    onToggleNormalizeLoudness: (Boolean) -> Unit,
    onTestConnection: () -> Unit,
    onPreviewVoice: () -> Unit,
    onGenerateAll: (forceRegenerate: Boolean) -> Unit,
    onCancelGenerate: () -> Unit,
) {
    var showMoreLanguages by remember { mutableStateOf(false) }
    var pitchHz by remember(settings.edgePitchHz) { mutableIntStateOf(settings.edgePitchHz) }

    val burmeseVoices = remember { EdgeTtsVoice.ALL_VOICES.filter { it.shortName.startsWith("my-MM") } }
    val otherVoices = remember { EdgeTtsVoice.ALL_VOICES.filterNot { it.shortName.startsWith("my-MM") } }
    val selectedVoice = EdgeTtsVoice.byId(settings.edgeVoiceId)

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Info Card
        DarkStudioCard(
            containerColor = CardSurfaceElevated,
            borderColor = EmberRed.copy(alpha = 0.35f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(EmberSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = EmberRed,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Microsoft Edge TTS • Fast Neural",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = "3x parallel • Burmese Nilar & Thiha • Auto-leveled volume",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
            }
        }

        // Burmese Voices Picker
        DarkStudioCard {
            Text(
                text = "Burmese Neural Voices (မြန်မာအသံ)",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                burmeseVoices.forEach { voice ->
                    EdgeVoiceRow(
                        voice = voice,
                        isSelected = settings.edgeVoiceId == voice.shortName,
                        onSelect = { onSaveConfig(voice.shortName, pitchHz) },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showMoreLanguages = !showMoreLanguages }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 4.dp)
                    .testTag("edge_more_languages_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (selectedVoice.shortName.startsWith("my-MM")) {
                        "More Languages (${otherVoices.size})"
                    } else {
                        "More Languages • Selected: ${selectedVoice.displayName}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                Icon(
                    imageVector = if (showMoreLanguages) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Toggle extra languages",
                    tint = TextSecondary,
                )
            }

            AnimatedVisibility(visible = showMoreLanguages) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    otherVoices.forEach { voice ->
                        EdgeVoiceRow(
                            voice = voice,
                            isSelected = settings.edgeVoiceId == voice.shortName,
                            onSelect = { onSaveConfig(voice.shortName, pitchHz) },
                        )
                    }
                }
            }
        }

        // Steady Speed, Pitch & Loudness Card
        DarkStudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Generation Speed",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Text(
                    text = "1.00x (Locked)",
                    style = MaterialTheme.typography.labelMedium,
                    color = SuccessGreen,
                )
            }
            Text(
                text = "Adjust final speed after generation in Settings or Step 5 Render.",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
            )

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Voice Pitch", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (pitchHz >= 0) "+${pitchHz}Hz" else "${pitchHz}Hz",
                        style = MaterialTheme.typography.labelMedium,
                        color = EmberRed,
                    )
                    TextButton(
                        onClick = {
                            pitchHz = 0
                            onSaveConfig(settings.edgeVoiceId, 0)
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("edge_pitch_reset_button"),
                    ) {
                        Text("Reset", color = TextSecondary)
                    }
                }
            }
            Slider(
                value = pitchHz.toFloat(),
                onValueChange = { pitchHz = it.toInt() },
                onValueChangeFinished = { onSaveConfig(settings.edgeVoiceId, pitchHz) },
                valueRange = -15f..15f,
                colors = SliderDefaults.colors(
                    thumbColor = EmberRed,
                    activeTrackColor = EmberRed,
                    inactiveTrackColor = CardSurfaceElevated,
                ),
                modifier = Modifier.testTag("edge_pitch_slider"),
            )

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("Auto-Level Volume (အသံအတိုးအကျယ်ညှိ)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Matches loudness evenly across all lines", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
                Switch(
                    checked = settings.normalizeVoiceLoudness,
                    onCheckedChange = onToggleNormalizeLoudness,
                    colors = SwitchDefaults.colors(checkedThumbColor = TextPrimary, checkedTrackColor = EmberRed),
                    modifier = Modifier.testTag("edge_normalize_switch"),
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("Skip Already Generated Clips", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Faster resume if interrupted", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
                Switch(
                    checked = settings.skipExistingVoiceClips,
                    onCheckedChange = onToggleSkipExisting,
                    colors = SwitchDefaults.colors(checkedThumbColor = TextPrimary, checkedTrackColor = EmberRed),
                    modifier = Modifier.testTag("edge_skip_existing_switch"),
                )
            }

            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onTestConnection,
                enabled = !uiState.isTestingEdgeTts && !uiState.isGenerating,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("edge_test_connection_button"),
            ) {
                if (uiState.isTestingEdgeTts) {
                    CircularProgressIndicator(
                        color = EmberRed,
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text("Test Edge TTS Connection", color = TextPrimary)
            }
        }

        // Actions Card
        DarkStudioCard {
            if (uiState.isGenerating) {
                Text(
                    text = uiState.generationProgressText.ifBlank { "Synthesizing with Microsoft Edge TTS..." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                )
                Spacer(Modifier.height(8.dp))
                val frac = if (uiState.totalSegments > 0) {
                    uiState.currentSegmentIndex.toFloat() / uiState.totalSegments.toFloat()
                } else 0f
                LinearProgressIndicator(
                    progress = { frac },
                    color = EmberRed,
                    trackColor = CardSurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
                Spacer(Modifier.height(12.dp))
                EmberGradientButton(
                    text = "Cancel Edge TTS Synthesis",
                    onClick = onCancelGenerate,
                    testTag = "edge_cancel_button",
                )
            } else {
                OutlinedButton(
                    onClick = onPreviewVoice,
                    enabled = true,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("edge_preview_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = EmberRed,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Preview ${selectedVoice.displayName}", color = TextPrimary)
                }
                Spacer(Modifier.height(10.dp))
                val hasPartial = totalCount > 0 && generatedCount in 1 until totalCount
                val allDone = totalCount > 0 && generatedCount >= totalCount
                EmberGradientButton(
                    text = when {
                        hasPartial -> tr(
                            "ရောက်တဲ့နေရာမှ ဆက်သွင်းမည် ($generatedCount/$totalCount)",
                            "Resume ($generatedCount/$totalCount) · Edge TTS",
                        )
                        allDone -> tr(
                            "အစကနေ ပြန်သွင်းမည် (Restart)",
                            "Restart All from Start (Edge TTS)",
                        )
                        generatedCount > 0 -> tr(
                            "ကျန်အသံများ ဆက်သွင်းရန် (Edge TTS)",
                            "Generate Missing / Resume (Edge TTS)",
                        )
                        else -> tr(
                            "အသံအားလုံး သွင်းရန် (Edge TTS)",
                            "Generate All Voice Overs (Edge TTS)",
                        )
                    },
                    icon = if (allDone) Icons.Rounded.Refresh else Icons.Rounded.RecordVoiceOver,
                    enabled = hasSegments,
                    onClick = { onGenerateAll(allDone) },
                    testTag = "edge_generate_all_button",
                )
                if (hasPartial || (generatedCount > 0 && !allDone)) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onGenerateAll(true) },
                        enabled = hasSegments,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("edge_force_regen_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(tr("အစကနေ ပြန်သွင်းမည် (Restart)", "Restart All from Start"), color = TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun EdgeVoiceRow(
    voice: EdgeTtsVoice,
    isSelected: Boolean,
    onSelect: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) EmberSoft else CardSurface,
        border = BorderStroke(1.2.dp, if (isSelected) EmberRed else SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onSelect)
            .testTag("edge_voice_${voice.shortName}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) EmberRed else CardSurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected voice",
                        tint = TextPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = voice.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextPrimary,
                )
                Text(
                    text = "${voice.languageLabel} • ${voice.genderLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )
            }
        }
    }
}
