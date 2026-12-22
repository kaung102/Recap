package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ProjectEntity
import com.example.data.remote.HookClipPlan
import com.example.media.VideoMetadataHelper
import com.example.ui.HookMakerUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.TopStudioBar
import com.example.ui.i18n.tr
import com.example.ui.theme.WarningAmber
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

@Composable
fun HookMakerScreen(
    uiState: HookMakerUiState,
    projects: List<ProjectEntity>,
    onBack: () -> Unit,
    onSelectProject: (ProjectEntity) -> Unit,
    onPickVideo: (Uri) -> Unit,
    onPickSrt: (Uri) -> Unit,
    onSelectTargetMinutes: (Int) -> Unit,
    onAnalyzeHooks: () -> Unit,
    onToggleClip: (String) -> Unit,
    onMoveClip: (fromIndex: Int, toIndex: Int) -> Unit,
    onExportTrailer: () -> Unit,
    onCancelExport: () -> Unit,
    onReset: () -> Unit,
    onClearMessages: () -> Unit,
) {
    val context = LocalContext.current
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            onPickVideo(uri)
        }
    }
    val srtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPickSrt(uri)
    }

    val enabledClips = uiState.clips.filter { it.enabled }
    val selectedTotalMs = enabledClips.sumOf { it.durationMs }
    val targetTotalMs = uiState.targetMinutes * 60_000L

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = tr("Hook Trailer Mode (Teaser)", "Hook Trailer Mode"),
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
                if (uiState.errorMessage != null) {
                    item {
                        ErrorBanner(
                            message = uiState.errorMessage,
                            onDismiss = onClearMessages,
                        )
                    }
                }

                // Intro Banner
                item {
                    DarkStudioCard(
                        containerColor = CardSurfaceElevated,
                        borderColor = WarningAmber.copy(alpha = 0.42f),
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
                                    imageVector = Icons.Rounded.MovieFilter,
                                    contentDescription = null,
                                    tint = WarningAmber,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr(
                                        "Recap ထဲက အကောင်းဆုံး Hook အခန်းများ ရွေးထုတ်မယ်",
                                        "Auto-Cut High-Tension Hook Trailer",
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = tr(
                                        "ပြီးသား Recap ဗီဒီယိုထဲက လူစိတ်ဝင်စားဆုံးအပိုင်းတွေကို AI နဲ့ ရွေးပြီး ၅ မိနစ်စာ ကြော်ငြာ (Trailer) ထုတ်ပေးပါတယ်။",
                                        "AI selects thrilling non-spoiler moments and stream-copies them into a teaser MP4.",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                }

                // Source Selection Card
                item {
                    DarkStudioCard {
                        Text(
                            text = tr("၁။ ဗီဒီယို ရွေးချယ်ရန်", "1. Choose Source Video"),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(10.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { videoPicker.launch(arrayOf("video/*")) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("hook_pick_video_button"),
                            ) {
                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = EmberRed, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("MP4 ရွေးရန်", "Pick MP4"), color = TextPrimary)
                            }
                            OutlinedButton(
                                onClick = { srtPicker.launch(arrayOf("*/*")) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("hook_pick_srt_button"),
                            ) {
                                Icon(Icons.Rounded.Subtitles, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("SRT ထည့် (Optional)", "Add SRT"), color = TextPrimary)
                            }
                        }

                        if (projects.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = tr("သို့မဟုတ် လက်ရှိ Project ထဲမှ ရွေးပါ:", "Or pick an existing project:"),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                projects.take(8).forEach { proj ->
                                    val selected = uiState.sourceProjectId == proj.id
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) EmberSoft else CardSurface,
                                        border = BorderStroke(1.dp, if (selected) EmberRed else SubtleBorder),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onSelectProject(proj) }
                                            .testTag("hook_project_${proj.id}"),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = proj.name.take(24),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (selected) TextPrimary else TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (uiState.sourceTitle.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CardSurface,
                                border = BorderStroke(1.dp, SuccessGreenBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = uiState.sourceTitle,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = tr(
                                            "ကြာချိန်: ${VideoMetadataHelper.formatDuration(uiState.sourceDurationMs)} · စာတန်း: ${uiState.subtitleCueCount} ကြောင်း",
                                            "Duration: ${VideoMetadataHelper.formatDuration(uiState.sourceDurationMs)} · ${uiState.subtitleCueCount} subtitle cues",
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SuccessGreen,
                                    )
                                }
                            }
                        }
                    }
                }

                // Target Duration & Analyze Button
                item {
                    DarkStudioCard {
                        Text(
                            text = tr("၂။ Trailer အချိန်အတိုင်းအတာ", "2. Target Hook Duration"),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(10.dp))
                        val durations = listOf(1, 3, 5, 7, 10)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            durations.forEach { mins ->
                                val active = uiState.targetMinutes == mins
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (active) EmberRed else CardSurface,
                                    border = BorderStroke(1.dp, if (active) EmberRed else SubtleBorder),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onSelectTargetMinutes(mins) }
                                        .testTag("hook_duration_$mins"),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = tr("$mins မိနစ်", "$mins min"),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            color = if (active) TextPrimary else TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        if (uiState.isAnalyzing) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(color = EmberRed, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text(
                                    text = uiState.statusText.ifBlank { tr("AI နဲ့ Hook အခန်းများ ရှာနေသည်...", "Analyzing hooks with AI...") },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                )
                            }
                        } else {
                            EmberGradientButton(
                                text = tr("AI နဲ့ Hook အခန်းများ ရွေးမည်", "Analyze & Pick Hook Clips"),
                                icon = Icons.Rounded.AutoAwesome,
                                enabled = uiState.sourceUri != null && !uiState.isExporting,
                                onClick = onAnalyzeHooks,
                                testTag = "hook_analyze_button",
                            )
                        }
                        if (uiState.planNote.isNotBlank() && !uiState.isAnalyzing) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = uiState.planNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.usedFallbackPlan) WarningAmber else SuccessGreen,
                            )
                        }
                    }
                }

                // Hook Clips List Header
                if (uiState.clips.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr("၃။ ရွေးချယ်ထားသော အခန်းများ (${enabledClips.size})", "3. Selected Hook Clips (${enabledClips.size})"),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = EmberSoft,
                            ) {
                                Text(
                                    text = "${VideoMetadataHelper.formatDuration(selectedTotalMs)} / ${VideoMetadataHelper.formatDuration(targetTotalMs)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmberRed,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    itemsIndexed(uiState.clips, key = { _, c -> c.id }) { idx, clip ->
                        HookClipCard(
                            index = idx,
                            totalCount = uiState.clips.size,
                            clip = clip,
                            onToggle = { onToggleClip(clip.id) },
                            onMoveUp = { onMoveClip(idx, idx - 1) },
                            onMoveDown = { onMoveClip(idx, idx + 1) },
                        )
                    }

                    // Export Action Card
                    item {
                        DarkStudioCard {
                            if (uiState.isExporting) {
                                Text(
                                    text = uiState.statusText.ifBlank { tr("Hook Trailer ထုတ်လုပ်နေသည်...", "Building Hook Trailer...") },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                )
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { (uiState.exportPercent / 100f).coerceIn(0f, 1f) },
                                    color = EmberRed,
                                    trackColor = CardSurfaceElevated,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                )
                                Spacer(Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = onCancelExport,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("hook_cancel_export_button"),
                                ) {
                                    Text(tr("ရပ်နားရန်", "Cancel Export"), color = TextPrimary)
                                }
                            } else {
                                EmberGradientButton(
                                    text = tr(
                                        "Hook Trailer MP4 ထုတ်မည် (${VideoMetadataHelper.formatDuration(selectedTotalMs)})",
                                        "Export Hook Trailer MP4 (${VideoMetadataHelper.formatDuration(selectedTotalMs)})",
                                    ),
                                    icon = Icons.Rounded.MovieFilter,
                                    enabled = enabledClips.isNotEmpty(),
                                    onClick = onExportTrailer,
                                    testTag = "hook_export_button",
                                )
                            }
                        }
                    }
                }

                // Completed Trailer Card
                if (uiState.outputResult != null) {
                    val result = uiState.outputResult
                    item {
                        DarkStudioCard(
                            containerColor = SuccessGreenBg,
                            borderColor = SuccessGreenBorder,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(28.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr("Hook Trailer အဆင်သင့်ဖြစ်ပါပြီ!", "Hook Trailer Saved!"),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                    )
                                    Text(
                                        text = "Movies/RecapStudio/${result.fileName} · ${VideoMetadataHelper.formatDuration(result.totalDurationMs)} (${result.clipCount} clips)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SuccessGreen,
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                EmberGradientButton(
                                    text = tr("ဖွင့်ကြည့်မည်", "Play Trailer"),
                                    icon = Icons.Rounded.PlayArrow,
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(result.uri, "video/mp4")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        runCatching { context.startActivity(intent) }
                                    },
                                    modifier = Modifier.weight(1f),
                                    testTag = "hook_play_output_button",
                                )
                                OutlinedButton(
                                    onClick = onReset,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("hook_reset_button"),
                                ) {
                                    Text(tr("အသစ်လုပ်မည်", "New"), color = TextPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HookClipCard(
    index: Int,
    totalCount: Int,
    clip: HookClipPlan,
    onToggle: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (clip.enabled) CardSurface else CardSurface.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, if (clip.enabled) EmberRed.copy(alpha = 0.4f) else SubtleBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = clip.enabled,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(checkedColor = EmberRed, uncheckedColor = TextMuted),
                modifier = Modifier.testTag("hook_clip_toggle_$index"),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "#${index + 1} · ${VideoMetadataHelper.formatDuration(clip.startMs)} – ${VideoMetadataHelper.formatDuration(clip.endMs)} (${clip.durationMs / 1000L}s)",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (clip.enabled) EmberRed else TextMuted,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = clip.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (clip.reason.isNotBlank()) {
                    Text(
                        text = clip.reason,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column {
                IconButton(
                    onClick = onMoveUp,
                    enabled = index > 0,
                    modifier = Modifier.testTag("hook_clip_up_$index"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = "Move clip up",
                        tint = if (index > 0) TextPrimary else TextMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = index < totalCount - 1,
                    modifier = Modifier.testTag("hook_clip_down_$index"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "Move clip down",
                        tint = if (index < totalCount - 1) TextPrimary else TextMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
