package com.example.ui.components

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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.ApiKeySettings
import com.example.tts.GeminiTtsVoice
import com.example.ui.VoiceOverUiState
import com.example.ui.i18n.tr
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun GeminiTtsSection(
    settings: ApiKeySettings,
    uiState: VoiceOverUiState,
    hasSegments: Boolean,
    generatedCount: Int,
    totalCount: Int = 0,
    onSelectVoice: (String) -> Unit,
    onToggleSkipExisting: (Boolean) -> Unit,
    onToggleNormalizeLoudness: (Boolean) -> Unit,
    onTestConnection: () -> Unit,
    onPreviewVoice: () -> Unit,
    onGenerateAll: (forceRegenerate: Boolean) -> Unit,
    onCancelGenerate: () -> Unit,
) {
    val selectedVoice = GeminiTtsVoice.byName(settings.geminiTtsVoiceName)
    val hasKey = settings.hasGeminiKey

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Info Card
        DarkStudioCard(
            containerColor = CardSurfaceElevated,
            borderColor = WarningAmber.copy(alpha = 0.45f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(WarningAmber.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = WarningAmber,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(
                            "Google Gemini TTS · AI အသံများ",
                            "Google Gemini TTS · Studio AI Voices",
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = tr(
                            "Settings ထဲက Gemini API Key နဲ့ မြန်မာဇာတ်ကြောင်းပြော သဘာဝအသံ ၁၀ မျိုး သုံးနိုင်ပါတယ်။",
                            "Uses your Settings Gemini API key · 10 expressive narrator voices (24 kHz PCM).",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
            }
            if (!hasKey) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = tr(
                        "သတိ: Settings မှာ Gemini API Key အရင်ထည့်ပေးပါ။",
                        "Missing API key: please enter your Gemini API Key in Settings first.",
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = WarningAmber,
                )
            }
        }

        // Voices List
        DarkStudioCard {
            Text(
                text = tr(
                    "Gemini အသံ ရွေးချယ်ရန် (၁၀ မျိုး)",
                    "Choose Gemini Narrator Voice (10)",
                ),
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GeminiTtsVoice.ALL_VOICES.forEach { voice ->
                    GeminiVoiceRow(
                        voice = voice,
                        isSelected = selectedVoice.name.equals(voice.name, ignoreCase = true),
                        onSelect = { onSelectVoice(voice.name) },
                    )
                }
            }
        }

        // Options & Test
        DarkStudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = tr("Auto-Level Volume (အသံအတိုးအကျယ်ညှိ)", "Auto-Level Volume"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = tr("စာကြောင်းတိုင်း အသံတန်းတူဖြစ်အောင် ညှိပေးမယ်", "Matches loudness evenly across all lines"),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
                Switch(
                    checked = settings.normalizeVoiceLoudness,
                    onCheckedChange = onToggleNormalizeLoudness,
                    colors = SwitchDefaults.colors(checkedThumbColor = TextPrimary, checkedTrackColor = EmberRed),
                    modifier = Modifier.testTag("gemini_tts_normalize_switch"),
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = tr("ပြီးသားအသံများ ကျော်သွားမယ်", "Skip Already Generated Clips"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = tr("လိုင်းပြတ်ရင် ဆက်လုပ်ဖို့ ပိုမြန်မယ်", "Faster resume if interrupted"),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
                Switch(
                    checked = settings.skipExistingVoiceClips,
                    onCheckedChange = onToggleSkipExisting,
                    colors = SwitchDefaults.colors(checkedThumbColor = TextPrimary, checkedTrackColor = EmberRed),
                    modifier = Modifier.testTag("gemini_tts_skip_existing_switch"),
                )
            }

            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onTestConnection,
                enabled = hasKey && !uiState.isTestingGeminiTts && !uiState.isGenerating,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("gemini_tts_test_button"),
            ) {
                if (uiState.isTestingGeminiTts) {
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
                Text(
                    text = tr("Gemini TTS စမ်းသပ်ရန်", "Test Gemini TTS Connection"),
                    color = TextPrimary,
                )
            }
        }

        // Actions Card
        DarkStudioCard {
            if (uiState.isGenerating) {
                Text(
                    text = uiState.generationProgressText.ifBlank { "Synthesizing with Google Gemini TTS..." },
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
                    text = tr("Gemini TTS ရပ်နားရန်", "Cancel Gemini TTS Synthesis"),
                    onClick = onCancelGenerate,
                    testTag = "gemini_tts_cancel_button",
                )
            } else {
                OutlinedButton(
                    onClick = onPreviewVoice,
                    enabled = hasKey,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("gemini_tts_preview_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = EmberRed,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = tr("${selectedVoice.displayName} အသံ နားထောင်ရန်", "Preview ${selectedVoice.displayName}"),
                        color = TextPrimary,
                    )
                }
                Spacer(Modifier.height(10.dp))
                val hasPartial = totalCount > 0 && generatedCount in 1 until totalCount
                val allDone = totalCount > 0 && generatedCount >= totalCount
                EmberGradientButton(
                    text = when {
                        hasPartial -> tr(
                            "ရောက်တဲ့နေရာမှ ဆက်သွင်းမည် ($generatedCount/$totalCount)",
                            "Resume ($generatedCount/$totalCount) · Gemini",
                        )
                        allDone -> tr(
                            "အစကနေ ပြန်သွင်းမည် (Restart)",
                            "Restart All from Start (Gemini)",
                        )
                        generatedCount > 0 -> tr(
                            "ကျန်အသံများ ဆက်သွင်းရန် (Gemini)",
                            "Generate Missing / Resume (Gemini)",
                        )
                        else -> tr(
                            "အသံအားလုံး သွင်းရန် (Gemini TTS)",
                            "Generate All Voice Overs (Gemini)",
                        )
                    },
                    icon = if (allDone) Icons.Rounded.Refresh else Icons.Rounded.RecordVoiceOver,
                    enabled = hasSegments && hasKey,
                    onClick = { onGenerateAll(allDone) },
                    testTag = "gemini_tts_generate_all_button",
                )
                if (hasPartial || (generatedCount > 0 && !allDone)) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onGenerateAll(true) },
                        enabled = hasSegments && hasKey,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("gemini_tts_force_regen_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = tr("အစကနေ ပြန်သွင်းမည် (Restart)", "Restart All from Start"),
                            color = TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GeminiVoiceRow(
    voice: GeminiTtsVoice,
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
            .testTag("gemini_voice_${voice.name}"),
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
                    text = "${voice.displayName} (${voice.genderLabel})",
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextPrimary,
                )
                Text(
                    text = voice.styleTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )
            }
        }
    }
}
