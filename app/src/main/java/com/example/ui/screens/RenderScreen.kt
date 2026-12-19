package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.compose.animation.AnimatedVisibility
import com.example.data.local.ApiKeySettings
import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import com.example.data.local.SyncMode
import com.example.media.HardwareCodecHelper
import com.example.media.VideoMetadataHelper
import com.example.ui.RenderUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.MyanmarSubtitleStyleSection
import com.example.ui.components.RenderAudioPitchSection
import com.example.ui.components.RenderLookOverlaySection
import com.example.ui.components.SegmentedToggle
import com.example.ui.components.SuccessStatusPill
import com.example.ui.components.ThumbnailExtractorSection
import com.example.ui.components.TopStudioBar
import com.example.ui.theme.SAMPLE_MYANMAR_SUBTITLE
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.io.File
import java.util.Locale

@Composable
fun RenderScreen(
    project: ProjectEntity,
    segments: List<SegmentEntity>,
    settings: ApiKeySettings,
    uiState: RenderUiState,
    onBack: () -> Unit,
    onUpdateSettings: (SyncMode, Boolean, Float) -> Unit,
    onUpdateSubtitleStyle: (String, Float, Boolean) -> Unit,
    onUpdateAudioCodec: (Float, Float, String) -> Unit,
    onUpdateLook: (String, Float, Boolean, Float) -> Unit,
    onPickLogoUri: (Uri) -> Unit,
    onClearLogo: () -> Unit,
    onUpdateLogoStyle: (Float, Float, String) -> Unit,
    onUpdateWatermark: (String, Float, String) -> Unit,
    onPickBgmUri: (Uri) -> Unit,
    onClearBgm: () -> Unit,
    onUpdateBgmVolume: (Float) -> Unit,
    onExtractFrames: () -> Unit,
    onExtractCustomFrame: (Long) -> Unit,
    onSelectFrame: (Long) -> Unit,
    onApplyThumbnail: (Long, Boolean) -> Unit,
    onStartRender: (Int?) -> Unit,
    onCancelRender: () -> Unit,
    onSaveToGallery: () -> Unit,
    onClearMessages: () -> Unit,
) {
    val context = LocalContext.current
    val syncMode = SyncMode.valueOf(project.syncMode)
    val codecInfo = remember { HardwareCodecHelper.inspectDeviceEncoders() }
    var resolutionChoice by remember { mutableStateOf(0) } // 0=Original, 1=720p, 2=1080p
    val targetHeight = when (resolutionChoice) {
        1 -> 720
        2 -> 1080
        else -> null
    }

    val readyVoiceClips = segments.filter {
        it.voiceAudioPath.isNotBlank() && File(it.voiceAudioPath).exists()
    }
    val rawVoiceMs = readyVoiceClips.sumOf { it.voiceDurationMs }
    val totalVoiceMs = (rawVoiceMs.toFloat() / settings.renderVoiceSpeed.coerceIn(0.75f, 1.45f)).toLong()
    val audioFormatLabel = "44.1 kHz AAC"
    val previewSubtitleText = remember(segments) {
        segments.firstOrNull { it.translatedText.isNotBlank() }?.translatedText
            ?: segments.firstOrNull { it.sourceText.isNotBlank() }?.sourceText
            ?: SAMPLE_MYANMAR_SUBTITLE
    }
    val exportedFile = project.exportedVideoPath.takeIf { it.isNotBlank() }?.let { File(it) }
    val hasExportedVideo = exportedFile != null && exportedFile.exists()

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = "Step 5 · Render",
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
                // On-Device Banner
                item {
                    DarkStudioCard(
                        containerColor = CardSurfaceElevated,
                        borderColor = EmberRed.copy(alpha = 0.35f),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhoneAndroid,
                                contentDescription = null,
                                tint = EmberRed,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "On-Device Render (runOnDeviceRender)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = "GlPartRenderer (EGL) • Mp4Tools concat & AAC mix-mux • ${codecInfo.summaryLabel}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SuccessGreen,
                                )
                            }
                        }
                    }
                }

                // Audio-Synced Video Adjustment Mode
                item {
                    DarkStudioCard {
                        Text(
                            text = "Audio-Video Sync Mode",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = syncMode.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        SegmentedToggle(
                            options = listOf("Smart Speed Sync", "Trim / Hold"),
                            selectedIndex = if (syncMode == SyncMode.SMART_SPEED) 0 else 1,
                            onSelect = { idx ->
                                val next = if (idx == 0) SyncMode.SMART_SPEED else SyncMode.TRIM_OR_HOLD
                                onUpdateSettings(next, project.burnSubtitles, project.originalAudioVolume)
                            },
                            testTagPrefix = "sync_mode_toggle",
                        )
                    }
                }

                // Subtitle Burn-in & Original Audio Mixing
                item {
                    DarkStudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Burn-in Subtitles",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = "Overlay translated Myanmar/Thai captions onto video",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                            Switch(
                                checked = project.burnSubtitles,
                                onCheckedChange = { checked ->
                                    onUpdateSettings(syncMode, checked, project.originalAudioVolume)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = TextPrimary,
                                    checkedTrackColor = EmberRed,
                                    uncheckedThumbColor = TextSecondary,
                                    uncheckedTrackColor = CardSurfaceElevated,
                                ),
                                modifier = Modifier.testTag("burn_subtitles_switch"),
                            )
                        }

                        AnimatedVisibility(visible = project.burnSubtitles) {
                            Column {
                                Spacer(Modifier.height(14.dp))
                                MyanmarSubtitleStyleSection(
                                    selectedFontId = settings.subtitleFontId,
                                    fontSizePx = settings.subtitleFontSizePx,
                                    showBackdrop = settings.subtitleShowBackdrop,
                                    previewText = previewSubtitleText,
                                    onSelectFont = { fontId ->
                                        onUpdateSubtitleStyle(
                                            fontId,
                                            settings.subtitleFontSizePx,
                                            settings.subtitleShowBackdrop,
                                        )
                                    },
                                    onFontSizeChange = { sizePx ->
                                        onUpdateSubtitleStyle(
                                            settings.subtitleFontId,
                                            sizePx,
                                            settings.subtitleShowBackdrop,
                                        )
                                    },
                                    onBackdropChange = { backdrop ->
                                        onUpdateSubtitleStyle(
                                            settings.subtitleFontId,
                                            settings.subtitleFontSizePx,
                                            backdrop,
                                        )
                                    },
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Original Video Audio Level",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Text(
                                text = "${(project.originalAudioVolume * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmberRed,
                            )
                        }
                        Slider(
                            value = project.originalAudioVolume,
                            onValueChange = { vol ->
                                onUpdateSettings(syncMode, project.burnSubtitles, vol)
                            },
                            valueRange = 0f..0.4f,
                            colors = SliderDefaults.colors(
                                thumbColor = EmberRed,
                                activeTrackColor = EmberRed,
                                inactiveTrackColor = CardSurfaceElevated,
                            ),
                            modifier = Modifier.testTag("original_audio_slider"),
                        )

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Output Resolution",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(8.dp))
                        SegmentedToggle(
                            options = listOf("Original", "720p HD", "1080p"),
                            selectedIndex = resolutionChoice,
                            onSelect = { resolutionChoice = it },
                            testTagPrefix = "render_resolution_toggle",
                        )
                    }
                }

                // LookSpec, OverlaySpec (Logo & Watermark) & Optional BGM Mixing
                item {
                    RenderLookOverlaySection(
                        settings = settings,
                        onUpdateLook = onUpdateLook,
                        onPickLogoUri = onPickLogoUri,
                        onClearLogo = onClearLogo,
                        onUpdateLogoStyle = onUpdateLogoStyle,
                        onUpdateWatermark = onUpdateWatermark,
                        onPickBgmUri = onPickBgmUri,
                        onClearBgm = onClearBgm,
                        onUpdateBgmVolume = onUpdateBgmVolume,
                    )
                }

                // Voice Speed & Pitch (Narration Audio Processing) + MediaCodec Encoder Selection
                item {
                    RenderAudioPitchSection(
                        voiceSpeed = settings.renderVoiceSpeed,
                        pitchSemitones = settings.renderVoicePitchSemitones,
                        videoCodec = settings.renderVideoCodec,
                        codecInfo = codecInfo,
                        onUpdateAudioCodec = onUpdateAudioCodec,
                    )
                }

                // Video Frame Extraction (Thumbnail Picker)
                item {
                    ThumbnailExtractorSection(
                        durationMs = project.durationMs,
                        frames = uiState.extractedFrames,
                        selectedTimestampMs = uiState.selectedFrameTimestampMs,
                        isExtracting = uiState.isExtractingFrames,
                        onExtractFrames = onExtractFrames,
                        onExtractCustomFrame = onExtractCustomFrame,
                        onSelectFrame = onSelectFrame,
                        onApplyThumbnail = onApplyThumbnail,
                    )
                }

                // Timeline Summary & Render CTA
                item {
                    DarkStudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text("Synced Clips", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Text(
                                    "${readyVoiceClips.size} / ${segments.size}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                            }
                            Column {
                                Text("Recap Duration", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Text(
                                    VideoMetadataHelper.formatDuration(totalVoiceMs),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                            }
                            Column {
                                Text("Audio Format", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Text(
                                    audioFormatLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = SuccessGreen,
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        if (uiState.isRendering) {
                            Text(
                                text = uiState.progress.stageLabel.ifBlank { "Rendering..." },
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { uiState.progress.percentage / 100f },
                                color = EmberRed,
                                trackColor = CardSurfaceElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                            )
                            Spacer(Modifier.height(12.dp))
                            EmberGradientButton(
                                text = "Cancel Render (${uiState.progress.percentage}%)",
                                onClick = onCancelRender,
                                testTag = "cancel_render_button",
                            )
                        } else {
                            EmberGradientButton(
                                text = if (hasExportedVideo) "Re-render MP4 on Device" else "Render & Export MP4",
                                icon = Icons.Rounded.Movie,
                                enabled = readyVoiceClips.isNotEmpty(),
                                onClick = { onStartRender(targetHeight) },
                                testTag = "start_render_button",
                            )
                        }
                    }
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
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen)
                                Spacer(Modifier.width(8.dp))
                                Text(info, style = MaterialTheme.typography.bodyMedium, color = SuccessGreen)
                            }
                        }
                    }
                }

                if (hasExportedVideo && exportedFile != null) {
                    item {
                        DarkStudioCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Final Rendered Recap",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                SuccessStatusPill(
                                    VideoMetadataHelper.formatFileSize(exportedFile.length())
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            InlineExoPreviewPlayer(
                                videoFile = exportedFile,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = EmberSoft,
                                    border = BorderStroke(1.dp, EmberRed),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable(onClick = onSaveToGallery)
                                        .testTag("save_to_gallery_button"),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SaveAlt,
                                            contentDescription = null,
                                            tint = EmberRed,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "Save Gallery",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = TextPrimary,
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = CardSurfaceElevated,
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            val uri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                exportedFile,
                                            )
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "video/mp4"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "Share Movie Recap"))
                                        }
                                        .testTag("share_rendered_video_button"),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Share,
                                            contentDescription = null,
                                            tint = TextPrimary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "Share MP4",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = TextPrimary,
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
}
