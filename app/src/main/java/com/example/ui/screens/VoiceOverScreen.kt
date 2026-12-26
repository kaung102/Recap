package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.net.Uri
import com.example.data.local.ApiKeySettings
import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import com.example.data.local.TranslationStyle
import com.example.data.local.VOICE_ENGINE_EDGE
import com.example.data.local.VOICE_ENGINE_GEMINI
import com.example.data.local.VOICE_ENGINE_NARA
import com.example.data.local.VOICE_ENGINE_SYSTEM
import com.example.data.local.VOICE_ENGINE_VOXCPM2
import com.example.media.VideoMetadataHelper
import com.example.tts.SavedVoiceClone
import com.example.tts.VoiceProfile
import com.example.ui.VoiceOverUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.DeviceTtsSection
import com.example.ui.components.EdgeTtsSection
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.GeminiTtsSection
import com.example.ui.components.StatusPill
import com.example.ui.components.SuccessStatusPill
import com.example.ui.components.TopStudioBar
import com.example.ui.components.VoiceTimingSettingsCard
import com.example.ui.components.VoxCpm2Section
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.io.File
import java.util.Locale

@Composable
fun VoiceOverScreen(
    project: ProjectEntity,
    segments: List<SegmentEntity>,
    settings: ApiKeySettings,
    uiState: VoiceOverUiState,
    onBack: () -> Unit,
    onChangeVoiceEngine: (String) -> Unit,
    onSelectVoice: (String) -> Unit,
    onDownloadVoice: (VoiceProfile) -> Unit,
    onCancelDownloadVoice: () -> Unit = {},
    onDeleteVoice: (String) -> Unit = {},
    onPreviewVoice: (String) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onImportSampleUri: (Uri) -> Unit,
    onStartRecordSample: () -> Unit,
    onStopRecordSample: () -> Unit,
    onClearSample: () -> Unit,
    onSaveVoxCpmConfig: (String, String, String, String, Boolean, Boolean, Float) -> Unit,
    onTestVoxCpm: () -> Unit,
    onPreviewVoxCpm: () -> Unit,
    onToggleSteadyPace: (Boolean) -> Unit,
    onSelectVoxCpmConcurrency: (Int) -> Unit,
    onToggleSkipExisting: (Boolean) -> Unit,
    onToggleNormalizeLoudness: (Boolean) -> Unit,
    onRenderSpeedChange: (Float) -> Unit = {},
    onRenderPitchChange: (Float) -> Unit = {},
    onTogglePauseBetweenLines: (Boolean) -> Unit = {},
    onToggleKeepOriginalVideo: (Boolean) -> Unit = {},
    onSaveEdgeConfig: (String, Int) -> Unit,
    onTestEdgeTts: () -> Unit,
    onPreviewEdgeTts: () -> Unit,
    onSelectGeminiVoice: (String) -> Unit = {},
    onTestGeminiTts: () -> Unit = {},
    onPreviewGeminiTts: () -> Unit = {},
    onRefreshDeviceVoices: () -> Unit = {},
    onSelectDeviceVoice: (String) -> Unit = {},
    onPreviewDeviceVoice: () -> Unit = {},
    onSaveVoiceClone: (String) -> Unit,
    onApplySavedClone: (SavedVoiceClone) -> Unit,
    onDeleteSavedClone: (SavedVoiceClone) -> Unit,
    onGenerateAll: (forceRegenerate: Boolean) -> Unit,
    onCancelGenerate: () -> Unit,
    onTogglePlaySegment: (String) -> Unit,
    onClearMessages: () -> Unit,
) {
    val selectedVoiceInstalled = uiState.installedVoiceIds.contains(project.selectedVoiceId)
    val generatedCount = segments.count { it.voiceAudioPath.isNotBlank() && File(it.voiceAudioPath).exists() }
    val isVoxCpm2 = settings.isVoxCpm2Selected
    val isEdgeTts = settings.isEdgeTtsSelected
    val isGeminiTts = settings.isGeminiTtsSelected
    val isSystemTts = settings.isSystemTtsSelected

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = tr("အဆင့် ၄ · အသံသွင်း", "Step 4 · Voice Over"),
                onBack = onBack,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 620.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Voice Engine Toggle (Nara Mini v1 Local | VoxCPM2 Voice Clone)
                item {
                    DarkStudioCard {
                        Text(
                            text = tr("အသံအင်ဂျင် ရွေးရန်", "Select Voice Engine"),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = tr(
                                "စက်ထဲက Nara Mini (Kokoro ONNX)၊ အခမဲ့ Phone TTS (0 MB)၊ Edge TTS၊ Google Gemini TTS သို့မဟုတ် VoxCPM2 ကို ရွေးပါ။",
                                "Choose Nara Mini (ONNX), free Phone TTS (0 MB), Edge TTS, Google Gemini TTS, or VoxCPM2.",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        val engineOptions = listOf(
                            VOICE_ENGINE_NARA to "Nara Mini",
                            VOICE_ENGINE_SYSTEM to tr("Phone TTS", "Phone TTS"),
                            VOICE_ENGINE_EDGE to "Edge TTS",
                            VOICE_ENGINE_GEMINI to "Gemini TTS",
                            VOICE_ENGINE_VOXCPM2 to "VoxCPM2",
                        )
                        val activeEngine = when {
                            isSystemTts -> VOICE_ENGINE_SYSTEM
                            isEdgeTts -> VOICE_ENGINE_EDGE
                            isGeminiTts -> VOICE_ENGINE_GEMINI
                            isVoxCpm2 -> VOICE_ENGINE_VOXCPM2
                            else -> VOICE_ENGINE_NARA
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            engineOptions.forEachIndexed { idx, (engineKey, label) ->
                                val active = activeEngine == engineKey
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (active) EmberRed else ObsidianBg,
                                    border = BorderStroke(1.dp, if (active) EmberRed else SubtleBorder),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onChangeVoiceEngine(engineKey) }
                                        .testTag("voice_engine_toggle_$idx"),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            color = if (active) TextPrimary else TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (isSystemTts) {
                    item {
                        DeviceTtsSection(
                            settings = settings,
                            uiState = uiState,
                            hasSegments = segments.isNotEmpty(),
                            generatedCount = generatedCount,
                            onRefreshVoices = onRefreshDeviceVoices,
                            onSelectVoice = onSelectDeviceVoice,
                            onToggleSkipExisting = onToggleSkipExisting,
                            onToggleNormalizeLoudness = onToggleNormalizeLoudness,
                            onPreviewVoice = onPreviewDeviceVoice,
                            onGenerateAll = onGenerateAll,
                            onCancelGenerate = onCancelGenerate,
                        )
                    }
                } else if (isEdgeTts) {
                    item {
                        EdgeTtsSection(
                            settings = settings,
                            uiState = uiState,
                            hasSegments = segments.isNotEmpty(),
                            generatedCount = generatedCount,
                            onSaveConfig = onSaveEdgeConfig,
                            onToggleSkipExisting = onToggleSkipExisting,
                            onToggleNormalizeLoudness = onToggleNormalizeLoudness,
                            onTestConnection = onTestEdgeTts,
                            onPreviewVoice = onPreviewEdgeTts,
                            onGenerateAll = onGenerateAll,
                            onCancelGenerate = onCancelGenerate,
                        )
                    }
                } else if (isGeminiTts) {
                    item {
                        GeminiTtsSection(
                            settings = settings,
                            uiState = uiState,
                            hasSegments = segments.isNotEmpty(),
                            generatedCount = generatedCount,
                            onSelectVoice = onSelectGeminiVoice,
                            onToggleSkipExisting = onToggleSkipExisting,
                            onToggleNormalizeLoudness = onToggleNormalizeLoudness,
                            onTestConnection = onTestGeminiTts,
                            onPreviewVoice = onPreviewGeminiTts,
                            onGenerateAll = onGenerateAll,
                            onCancelGenerate = onCancelGenerate,
                        )
                    }
                } else if (isVoxCpm2) {
                    item {
                        VoxCpm2Section(
                            settings = settings,
                            uiState = uiState,
                            hasSegments = segments.isNotEmpty(),
                            generatedCount = generatedCount,
                            onImportSampleUri = onImportSampleUri,
                            onStartRecordSample = onStartRecordSample,
                            onStopRecordSample = onStopRecordSample,
                            onClearSample = onClearSample,
                            onTogglePlaySample = onTogglePlaySegment,
                            onSaveConfig = onSaveVoxCpmConfig,
                            onTestConnection = onTestVoxCpm,
                            onPreviewVoxCpm = onPreviewVoxCpm,
                            onGenerateAll = onGenerateAll,
                            onCancelGenerate = onCancelGenerate,
                            onToggleSteadyPace = onToggleSteadyPace,
                            onSelectConcurrency = onSelectVoxCpmConcurrency,
                            onToggleSkipExisting = onToggleSkipExisting,
                            onToggleNormalizeLoudness = onToggleNormalizeLoudness,
                            onSaveVoiceClone = onSaveVoiceClone,
                            onApplySavedClone = onApplySavedClone,
                            onDeleteSavedClone = onDeleteSavedClone,
                        )
                    }
                } else {
                // Nara Mini v1 Model Card
                item {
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
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = EmberRed,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Nara Mini v1 • Kokoro ONNX (by hexgrad)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = "ONNX Runtime • Local CPU • 24 kHz Mono • Long-text chunking",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                }

                // 4 Voice Profiles: Shoon, Thazin, Ko Banyar, Htet Myat
                item {
                    Text(
                        text = tr("အသံပရိုဖိုင် ရွေးရန်", "SELECT VOICE PROFILE"),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                    )
                }

                itemsIndexed(VoiceProfile.ALL_VOICES, key = { _, v -> v.id }) { _, voice ->
                    val isSelected = project.selectedVoiceId == voice.id
                    val isInstalled = uiState.installedVoiceIds.contains(voice.id)
                    val diskBytes = uiState.voiceSizes[voice.id] ?: 0L
                    val activeDownload = uiState.downloadProgress?.takeIf { it.voiceId == voice.id }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) EmberSoft else CardSurface,
                        border = BorderStroke(
                            1.5.dp,
                            if (isSelected) EmberRed else SubtleBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectVoice(voice.id) }
                            .testTag("voice_card_${voice.id}"),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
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
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "${voice.displayName} — ${voice.id}",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextPrimary,
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = CardSurfaceElevated,
                                        ) {
                                            Text(
                                                text = voice.genderLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = voice.description,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                    )
                                }

                                if (isInstalled) {
                                    val isThisSynthesizing = uiState.isSynthesizingPreview && uiState.previewingVoiceId == voice.id
                                    val isThisPlaying = !isThisSynthesizing &&
                                        uiState.previewingVoiceId == voice.id &&
                                        uiState.playingAudioPath?.endsWith("preview_${voice.id}.wav") == true
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = if (isThisPlaying) EmberRed else CardSurfaceElevated,
                                            border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.65f)),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .clip(RoundedCornerShape(50))
                                                .clickable(enabled = !uiState.isSynthesizingPreview) {
                                                    onPreviewVoice(voice.id)
                                                }
                                                .testTag("preview_voice_${voice.id}"),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                if (isThisSynthesizing) {
                                                    CircularProgressIndicator(
                                                        color = EmberRed,
                                                        strokeWidth = 2.dp,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = if (isThisPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                                        contentDescription = "Preview ${voice.displayName}",
                                                        tint = if (isThisPlaying) TextPrimary else EmberRed,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                                Text(
                                                    text = when {
                                                        isThisSynthesizing -> tr("ထုတ်နေ...", "...")
                                                        isThisPlaying -> tr("ရပ်", "Stop")
                                                        else -> tr("နားထောင်", "Sample")
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (isThisPlaying) TextPrimary else EmberRed,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onDeleteVoice(voice.id) },
                                            modifier = Modifier.testTag("delete_voice_${voice.id}"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "Delete ${voice.displayName}",
                                                tint = TextMuted,
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            if (activeDownload != null) {
                                val pct = (activeDownload.overallFraction * 100).toInt().coerceIn(0, 100)
                                val doneMb = activeDownload.overallDownloadedBytes / (1024f * 1024f)
                                val totalMb = activeDownload.overallTotalBytes.coerceAtLeast(1L) / (1024f * 1024f)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = String.format(
                                                Locale.US,
                                                tr("%.1f / %.0f MB • %d%% ဒေါင်းနေသည်", "%.1f / %.0f MB • %d%% downloading"),
                                                doneMb,
                                                totalMb,
                                                pct,
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = EmberRed,
                                        )
                                        Text(
                                            text = "${activeDownload.currentFile} (${activeDownload.fileIndex}/${activeDownload.totalFiles})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextMuted,
                                        )
                                    }
                                    IconButton(
                                        onClick = onCancelDownloadVoice,
                                        modifier = Modifier.testTag("cancel_download_voice_${voice.id}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = tr("ဒေါင်းလုဒ် ရပ်ရန်", "Cancel download"),
                                            tint = TextSecondary,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { activeDownload.overallFraction },
                                    color = EmberRed,
                                    trackColor = CardSurfaceElevated,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                )
                            } else if (isInstalled) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    SuccessStatusPill(tr("ONNX အသင့်ဖြစ်", "ONNX Ready"))
                                    Text(
                                        text = "${VideoMetadataHelper.formatFileSize(diskBytes)} • ${tr("စက်ထဲတွင်သုံး", "On-device")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                    )
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = CardSurfaceElevated,
                                        border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.5f)),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(enabled = uiState.downloadProgress == null) {
                                                onDownloadVoice(voice)
                                            }
                                            .testTag("download_voice_${voice.id}"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = null,
                                                tint = EmberRed,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            val estMb = (voice.expectedSizeBytes / (1024L * 1024L)).toInt()
                                            Text(
                                                text = tr(
                                                    "ဒေါင်းရန် (~${estMb} MB)",
                                                    "Download (~${estMb} MB)",
                                                ),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = TextPrimary,
                                            )
                                        }
                                    }
                                    Text(
                                        text = tr("အင်တာနက်မလို · 181 MB", "Offline · ~181 MB"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                    )
                                }
                            }
                        }
                    }
                }

                // Steady 1.0x Generation & Synthesis Card
                item {
                    DarkStudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr("အသံထုတ်နှုန်း", "Generation Speed"),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Text(
                                text = tr("1.00x (ပုံသေ)", "1.00x (Fixed)"),
                                style = MaterialTheme.typography.labelMedium,
                                color = SuccessGreen,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = tr(
                                "စာကြောင်းအားလုံးကို 1.0x ပုံမှန်နှုန်းဖြင့် ထုတ်ပေးပါမည်။ နောက်ဆုံး အသံအမြန်နှုန်း (${String.format(Locale.US, "%.2fx", settings.renderVoiceSpeed)}) ကို အောက်တွင် သို့မဟုတ် အဆင့် ၅ Render တွင် ပြောင်းနိုင်ပါသည်။",
                                "All clips are synthesized at natural 1.0x pace. Adjust final playback speed (${String.format(Locale.US, "%.2fx", settings.renderVoiceSpeed)}) below or in Step 5 Render.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                        Spacer(Modifier.height(12.dp))

                        if (uiState.isGenerating) {
                            Text(
                                text = uiState.generationProgressText,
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
                                text = tr("အသံထုတ်ခြင်း ရပ်ရန်", "Stop Generating"),
                                onClick = onCancelGenerate,
                                testTag = "cancel_voice_gen_button",
                            )
                        } else {
                            EmberGradientButton(
                                text = if (generatedCount > 0) {
                                    tr("အသံများ အားလုံး ပြန်ထုတ်ရန် (24 kHz)", "Regenerate All Voices (24 kHz)")
                                } else {
                                    tr("အသံများ အားလုံး ထုတ်ရန် (စက်ထဲတွင်)", "Generate All Voices (On-device)")
                                },
                                icon = Icons.Rounded.RecordVoiceOver,
                                enabled = selectedVoiceInstalled && segments.isNotEmpty(),
                                onClick = { onGenerateAll(false) },
                                testTag = "generate_voiceover_button",
                            )
                            if (!selectedVoiceInstalled) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = tr(
                                        "အသံထုတ်ရန် အထက်က ရွေးထားသော ONNX အသံဖိုင်ကို အရင် ဒေါင်းလုဒ်ဆွဲပါ။",
                                        "Download the selected ONNX voice pack above before generating.",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                }
                }

                // Voice Speed, Pitch, Pause between lines & Keep original video (locked off for Retell)
                item {
                    VoiceTimingSettingsCard(
                        speed = settings.renderVoiceSpeed,
                        pitchSemitones = settings.renderVoicePitchSemitones,
                        pauseBetweenLines = settings.pauseBetweenLines,
                        keepOriginalVideo = settings.keepOriginalVideo,
                        isRetellMode = project.translationStyle == TranslationStyle.RETELL.name,
                        onSpeedChange = onRenderSpeedChange,
                        onPitchChange = onRenderPitchChange,
                        onTogglePauseBetweenLines = onTogglePauseBetweenLines,
                        onToggleKeepOriginalVideo = onToggleKeepOriginalVideo,
                    )
                }

                uiState.errorMessage?.let { err ->
                    item { ErrorBanner(message = err, onDismiss = onClearMessages) }
                }

                uiState.infoMessage?.let { info ->
                    item {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onClearMessages),
                            shape = RoundedCornerShape(14.dp),
                            color = SuccessGreenBg,
                            border = BorderStroke(1.dp, SuccessGreenBorder),
                        ) {
                            Text(
                                text = info,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SuccessGreen,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tr("ထွက်ရှိထားသော အသံဖိုင်များ", "Generated Voice Clips"),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Text(
                            text = tr("$generatedCount / ${segments.size} အသင့်ဖြစ်", "$generatedCount / ${segments.size} ready"),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                    }
                }

                itemsIndexed(segments, key = { _, seg -> seg.id }) { idx, seg ->
                    val hasAudio = seg.voiceAudioPath.isNotBlank() && File(seg.voiceAudioPath).exists()
                    val isPlaying = uiState.playingAudioPath == seg.voiceAudioPath
                    val videoSlotMs = (seg.endMs - seg.startMs).coerceAtLeast(500L)
                    val ratio = if (seg.voiceDurationMs > 0L) {
                        (videoSlotMs.toFloat() / seg.voiceDurationMs.toFloat()).coerceIn(0.45f, 2.2f)
                    } else 1.0f

                    DarkStudioCard(
                        modifier = Modifier.testTag("voice_segment_$idx"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "#${idx + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = EmberRed,
                                    )
                                    if (hasAudio) {
                                        StatusPill(
                                            text = String.format(
                                                Locale.US,
                                                tr("%.1fs • ဗီဒီယို %.2fx", "%.1fs • Video %.2fx"),
                                                seg.voiceDurationMs / 1000f,
                                                ratio
                                            ),
                                            color = SuccessGreen,
                                            backgroundColor = SuccessGreenBg,
                                            borderColor = SuccessGreenBorder,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = seg.translatedText.ifBlank { seg.sourceText },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                )
                            }
                            if (hasAudio) {
                                IconButton(
                                    onClick = { onTogglePlaySegment(seg.voiceAudioPath) },
                                    modifier = Modifier.testTag("play_voice_seg_$idx"),
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlaying) "Stop clip" else "Play clip",
                                        tint = EmberRed,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
