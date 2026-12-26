package com.example.ui.components

import android.content.Intent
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.ApiKeySettings
import com.example.tts.DeviceTtsVoiceInfo
import com.example.ui.VoiceOverUiState
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun DeviceTtsSection(
    settings: ApiKeySettings,
    uiState: VoiceOverUiState,
    hasSegments: Boolean,
    generatedCount: Int,
    totalCount: Int = 0,
    onRefreshVoices: () -> Unit,
    onSelectVoice: (String) -> Unit,
    onToggleSkipExisting: (Boolean) -> Unit,
    onToggleNormalizeLoudness: (Boolean) -> Unit,
    onPreviewVoice: () -> Unit,
    onGenerateAll: (forceRegenerate: Boolean) -> Unit,
    onCancelGenerate: () -> Unit,
) {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        if (uiState.deviceTtsVoices.isEmpty() && !uiState.isLoadingDeviceVoices) {
            onRefreshVoices()
        }
    }

    val burmeseVoices = uiState.deviceTtsVoices.filter { it.isBurmese }
    val otherVoices = uiState.deviceTtsVoices.filterNot { it.isBurmese }.take(12)
    val selectedVoice = uiState.deviceTtsVoices.firstOrNull { it.name == settings.deviceTtsVoiceName }
        ?: burmeseVoices.firstOrNull()
        ?: uiState.deviceTtsVoices.firstOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Info Card
        DarkStudioCard(
            containerColor = CardSurfaceElevated,
            borderColor = SuccessGreen.copy(alpha = 0.40f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SuccessGreenBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhoneAndroid,
                        contentDescription = null,
                        tint = SuccessGreen,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(
                            "ဖုန်းထဲက အခမဲ့ အသံ (0 MB · မဒေါင်းရ)",
                            "Built-in Phone TTS (Free · 0 MB)",
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = tr(
                            "Google Speech Services / SM Myanmar TTS / Samsung TTS ထဲက ထည့်ပြီးသား မြန်မာအသံတွေကို ဒေါင်းစရာမလိုဘဲ တိုက်ရိုက်သုံးနိုင်ပါတယ်။",
                            "Uses voices already installed on your phone (Google Speech Services, SM Myanmar TTS, Samsung TTS) with zero download.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
            }
        }

        // Discovered Voices Picker
        DarkStudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr("ဖုန်းထဲက အသံများ", "Installed Phone Voices"),
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                IconButton(
                    onClick = onRefreshVoices,
                    enabled = !uiState.isLoadingDeviceVoices,
                    modifier = Modifier.testTag("device_tts_refresh_button"),
                ) {
                    if (uiState.isLoadingDeviceVoices) {
                        CircularProgressIndicator(
                            color = EmberRed,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = tr("အသံစာရင်း ပြန်ရှာ", "Refresh voices"),
                            tint = TextPrimary,
                        )
                    }
                }
            }

            if (burmeseVoices.isEmpty() && !uiState.isLoadingDeviceVoices) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CardSurfaceElevated,
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr(
                                "ဖုန်းထဲမှာ မြန်မာ (my-MM) TTS အသံ မတွေ့သေးပါ။ အောက်ကခလုပ်နှိပ်ပြီး Phone Text-to-Speech Settings ထဲမှာ မြန်မာအသံ ထည့်နိုင်ပါတယ် (ဒါမှမဟုတ် အခမဲ့ Edge TTS tab ကို သုံးနိုင်ပါတယ်)။",
                                "No Burmese (my-MM) voice was found on this phone yet. Open Phone Text-to-Speech Settings below to install one, or use the free Edge TTS tab.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent("com.android.settings.TTS_SETTINGS")
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("open_device_tts_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = null,
                                tint = EmberRed,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = tr("ဖုန်း TTS Settings ဖွင့်ရန်", "Open Phone TTS Settings"),
                                color = TextPrimary,
                            )
                        }
                    }
                }
            }

            if (burmeseVoices.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = tr("မြန်မာအသံများ (${burmeseVoices.size})", "BURMESE VOICES (${burmeseVoices.size})"),
                    style = MaterialTheme.typography.labelSmall,
                    color = SuccessGreen,
                )
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    burmeseVoices.forEach { voice ->
                        DeviceVoiceRow(
                            voice = voice,
                            isSelected = selectedVoice?.name == voice.name,
                            onSelect = { onSelectVoice(voice.name) },
                        )
                    }
                }
            }

            if (otherVoices.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = tr("အခြား ဖုန်းအသံများ (${otherVoices.size})", "OTHER INSTALLED VOICES (${otherVoices.size})"),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    otherVoices.forEach { voice ->
                        DeviceVoiceRow(
                            voice = voice,
                            isSelected = selectedVoice?.name == voice.name,
                            onSelect = { onSelectVoice(voice.name) },
                        )
                    }
                }
            }

            if (burmeseVoices.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent("com.android.settings.TTS_SETTINGS")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("open_device_tts_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr("ဖုန်း TTS Settings ဖွင့်ရန်", "Open Phone TTS Settings"),
                        color = TextSecondary,
                    )
                }
            }
        }

        // Loudness & Resume Card
        DarkStudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = tr("အသံအတိုးအကျယ် အလိုအလျောက်ညှိ", "Auto-Level Volume"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = tr("စာကြောင်းတိုင်း အသံအား တညီတည်းဖြစ်စေသည်", "Matches loudness evenly across all lines"),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
                Switch(
                    checked = settings.normalizeVoiceLoudness,
                    onCheckedChange = onToggleNormalizeLoudness,
                    colors = SwitchDefaults.colors(checkedThumbColor = TextPrimary, checkedTrackColor = EmberRed),
                    modifier = Modifier.testTag("device_tts_normalize_switch"),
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
                        text = tr("ထုတ်ပြီးသား အသံဖိုင်များကို ကျော်သွားရန်", "Skip Already Generated Clips"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = tr("လုပ်ငန်းပြတ်သွားရင် အမြန်ဆက်လုပ်နိုင်သည်", "Faster resume if interrupted"),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
                Switch(
                    checked = settings.skipExistingVoiceClips,
                    onCheckedChange = onToggleSkipExisting,
                    colors = SwitchDefaults.colors(checkedThumbColor = TextPrimary, checkedTrackColor = EmberRed),
                    modifier = Modifier.testTag("device_tts_skip_existing_switch"),
                )
            }
        }

        // Actions Card
        DarkStudioCard {
            if (uiState.isGenerating) {
                Text(
                    text = uiState.generationProgressText.ifBlank {
                        tr("ဖုန်း TTS ဖြင့် အသံထုတ်နေသည်...", "Synthesizing with Phone TTS...")
                    },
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
                    text = tr("အသံထုတ်ခြင်း ရပ်ရန်", "Cancel Phone TTS Synthesis"),
                    onClick = onCancelGenerate,
                    testTag = "device_tts_cancel_button",
                )
            } else {
                OutlinedButton(
                    onClick = onPreviewVoice,
                    enabled = !uiState.isLoadingDeviceVoices,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("device_tts_preview_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = EmberRed,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = tr("အသံနမူနာ စမ်းနားထောင်ရန်", "Preview Selected Phone Voice"),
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
                            "Resume ($generatedCount/$totalCount) · Phone TTS",
                        )
                        allDone -> tr(
                            "အစကနေ ပြန်သွင်းမည် (Restart)",
                            "Restart All from Start (Phone TTS)",
                        )
                        generatedCount > 0 -> tr(
                            "ကျန်အသံများ ဆက်ထုတ်ရန် (အခမဲ့ · 0 MB)",
                            "Generate Missing (Free · 0 MB)",
                        )
                        else -> tr(
                            "အသံအားလုံး ထုတ်ရန် (အခမဲ့ · 0 MB)",
                            "Generate All Voices (Free · 0 MB)",
                        )
                    },
                    icon = if (allDone) Icons.Rounded.Refresh else Icons.Rounded.RecordVoiceOver,
                    enabled = hasSegments,
                    onClick = { onGenerateAll(allDone) },
                    testTag = "device_tts_generate_all_button",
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
                            .testTag("device_tts_force_regen_button"),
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
private fun DeviceVoiceRow(
    voice: DeviceTtsVoiceInfo,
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
            .testTag("device_tts_voice_${voice.name}"),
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
                Spacer(Modifier.height(2.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = voice.languageTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                    if (voice.isBurmese) {
                        StatusPill(
                            text = tr("မြန်မာ", "Burmese"),
                            color = SuccessGreen,
                            backgroundColor = SuccessGreenBg,
                            borderColor = SuccessGreenBorder,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = CardSurfaceElevated,
                    ) {
                        Text(
                            text = if (voice.isOffline) tr("Offline · 0 MB", "Offline · 0 MB") else tr("Online", "Online"),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}
