package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ApiKeySettings
import com.example.tts.MiniMaxModel
import com.example.ui.VoiceOverUiState
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.io.File

@Composable
fun MiniMaxSection(
    settings: ApiKeySettings,
    uiState: VoiceOverUiState,
    hasSegments: Boolean,
    generatedCount: Int,
    onSaveConfig: (apiKey: String, model: String, voiceId: String) -> Unit,
    onImportSampleUri: (Uri) -> Unit,
    onClearSample: () -> Unit,
    onTogglePlaySample: (String) -> Unit,
    onCloneVoice: () -> Unit,
    onPreviewVoice: () -> Unit,
    onToggleSkipExisting: (Boolean) -> Unit,
    onToggleNormalizeLoudness: (Boolean) -> Unit,
    onGenerateAll: (forceRegenerate: Boolean) -> Unit,
    onCancelGenerate: () -> Unit,
) {
    var apiKey by remember { mutableStateOf(settings.minimaxApiKey) }
    var voiceId by remember { mutableStateOf(settings.minimaxVoiceId) }
    var selectedModel by remember { mutableStateOf(settings.minimaxModel) }
    var showKey by remember { mutableStateOf(false) }

    LaunchedEffect(settings.minimaxVoiceId) {
        if (settings.minimaxVoiceId != voiceId) voiceId = settings.minimaxVoiceId
    }
    LaunchedEffect(settings.minimaxModel) {
        if (settings.minimaxModel != selectedModel) selectedModel = settings.minimaxModel
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportSampleUri(uri)
    }

    val sampleExists = settings.minimaxRefAudioPath.isNotBlank() && File(settings.minimaxRefAudioPath).exists()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // API Key + Model Card
        DarkStudioCard {
            Text(
                text = "MiniMax Voice Clone API",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "အသံတူ clone ပြီး စာကြောင်းများစွာကို အမြန်ထုတ်နိုင်ပါတယ် (api.minimax.io API Key လိုအပ်ပါသည်)။",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("MiniMax API Key", color = TextSecondary) },
                placeholder = { Text("Enter MiniMax Bearer API Key", color = TextMuted) },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showKey) "Hide API key" else "Show API key",
                            tint = TextSecondary,
                        )
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ObsidianBg,
                    unfocusedContainerColor = ObsidianBg,
                    focusedBorderColor = EmberRed,
                    unfocusedBorderColor = SubtleBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("minimax_api_key_input"),
            )

            Spacer(Modifier.height(12.dp))
            Text("Speech Model", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MiniMaxModel.entries.forEach { model ->
                    val active = selectedModel == model.id
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) EmberRed.copy(alpha = 0.2f) else ObsidianBg,
                        border = BorderStroke(1.dp, if (active) EmberRed else SubtleBorder),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                selectedModel = model.id
                                onSaveConfig(apiKey, model.id, voiceId)
                            }
                            .testTag("minimax_model_${model.id}"),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = model.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) EmberRed else TextPrimary,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = voiceId,
                onValueChange = { voiceId = it },
                label = { Text("Active voice_id (Auto-filled after Clone)", color = TextSecondary) },
                placeholder = { Text("e.g. recapvoice_1766100000", color = TextMuted) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ObsidianBg,
                    unfocusedContainerColor = ObsidianBg,
                    focusedBorderColor = EmberRed,
                    unfocusedBorderColor = SubtleBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("minimax_voice_id_input"),
            )

            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { onSaveConfig(apiKey, selectedModel, voiceId) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("minimax_save_config_button"),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = CardSurfaceElevated,
                    contentColor = TextPrimary,
                ),
            ) {
                Text("Save MiniMax Settings")
            }
        }

        // Reference Audio Sample + Clone Card
        DarkStudioCard {
            Text(
                text = "Reference Voice Sample",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "MP3 / M4A / WAV • 10 စက္ကန့်မှ 5 မိနစ် • 20 MB အောက်။ မသုံးဘဲ 7 ရက်ကြာရင် MiniMax ဘက်က voice_id ကို ဖျက်တတ်လို့ sample ဖိုင်ကို စက်ထဲမှာ သိမ်းထားပေးပါတယ်။",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))

            if (sampleExists) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SuccessGreenBg,
                    border = BorderStroke(1.dp, SuccessGreenBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = SuccessGreen)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = settings.minimaxRefAudioName.ifBlank { File(settings.minimaxRefAudioPath).name },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onTogglePlaySample(settings.minimaxRefAudioPath) }) {
                            Icon(
                                imageVector = if (uiState.playingAudioPath == settings.minimaxRefAudioPath) {
                                    Icons.Rounded.Stop
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = "Play reference sample",
                                tint = SuccessGreen,
                            )
                        }
                        IconButton(onClick = onClearSample) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Remove reference sample",
                                tint = TextSecondary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            OutlinedButton(
                onClick = { audioPicker.launch(arrayOf("audio/*")) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("minimax_pick_sample_button"),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = CardSurfaceElevated,
                    contentColor = TextPrimary,
                ),
            ) {
                Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (sampleExists) "Change Voice Sample" else "Pick Audio Sample (10s–5m)")
            }

            Spacer(Modifier.height(10.dp))
            EmberGradientButton(
                text = if (uiState.isCloningMiniMax) "Cloning Voice on MiniMax..." else "Clone Voice on MiniMax",
                icon = Icons.Rounded.RecordVoiceOver,
                enabled = sampleExists && apiKey.isNotBlank() && !uiState.isCloningMiniMax && !uiState.isGenerating,
                onClick = {
                    onSaveConfig(apiKey, selectedModel, voiceId)
                    onCloneVoice()
                },
                testTag = "minimax_clone_button",
            )
            if (uiState.isCloningMiniMax) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(color = EmberRed, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Text("Uploading sample & creating voice_id...", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }

        // Batch Options + Preview + Generate Card
        DarkStudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Skip existing clips", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Resume without regenerating done lines", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                Switch(
                    checked = settings.skipExistingVoiceClips,
                    onCheckedChange = onToggleSkipExisting,
                    colors = SwitchDefaults.colors(checkedThumbColor = TextPrimary, checkedTrackColor = EmberRed),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Normalize loudness (-16 dBFS)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Match volume across all clips", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                Switch(
                    checked = settings.normalizeVoiceLoudness,
                    onCheckedChange = onToggleNormalizeLoudness,
                    colors = SwitchDefaults.colors(checkedThumbColor = TextPrimary, checkedTrackColor = EmberRed),
                )
            }

            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    onSaveConfig(apiKey, selectedModel, voiceId)
                    onPreviewVoice()
                },
                enabled = apiKey.isNotBlank() && voiceId.isNotBlank() && !uiState.isGenerating && !uiState.isCloningMiniMax,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("minimax_preview_button"),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = CardSurfaceElevated,
                    contentColor = TextPrimary,
                ),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Preview Cloned Voice (Burmese)")
            }

            Spacer(Modifier.height(10.dp))
            if (uiState.isGenerating) {
                Text(uiState.generationProgressText, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = {
                        if (uiState.totalSegments > 0) {
                            uiState.currentSegmentIndex.toFloat() / uiState.totalSegments.toFloat()
                        } else 0f
                    },
                    color = EmberRed,
                    trackColor = CardSurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onCancelGenerate,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.6f)),
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, tint = EmberRed)
                    Spacer(Modifier.width(6.dp))
                    Text("Cancel", color = EmberRed)
                }
            } else {
                EmberGradientButton(
                    text = if (generatedCount > 0) {
                        "Generate Missing / Resume (MiniMax)"
                    } else {
                        "Generate All Clips (MiniMax)"
                    },
                    icon = Icons.Rounded.RecordVoiceOver,
                    enabled = hasSegments && apiKey.isNotBlank() && voiceId.isNotBlank() && !uiState.isCloningMiniMax,
                    onClick = {
                        onSaveConfig(apiKey, selectedModel, voiceId)
                        onGenerateAll(false)
                    },
                    testTag = "minimax_generate_missing_button",
                )
                if (generatedCount > 0) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            onSaveConfig(apiKey, selectedModel, voiceId)
                            onGenerateAll(true)
                        },
                        enabled = hasSegments && apiKey.isNotBlank() && voiceId.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("minimax_force_regen_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Force Regenerate All Clips", color = TextSecondary)
                    }
                }
            }
        }
    }
}
