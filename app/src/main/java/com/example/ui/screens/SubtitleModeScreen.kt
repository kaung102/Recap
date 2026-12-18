package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ProjectEntity
import com.example.media.VideoMetadataHelper
import com.example.ui.SubtitleModeUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.SegmentedToggle
import com.example.ui.components.TopStudioBar
import com.example.ui.theme.CardSurface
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

@Composable
fun SubtitleModeScreen(
    uiState: SubtitleModeUiState,
    projects: List<ProjectEntity>,
    segmentCounts: Map<Long, Int>,
    onBack: () -> Unit,
    onPickVideo: (Uri) -> Unit,
    onPickSrtFile: (Uri) -> Unit,
    onImportFromProject: (ProjectEntity) -> Unit,
    onBurnSubtitles: (fontSizePx: Float, showBackdrop: Boolean) -> Unit,
    onClearMessages: () -> Unit,
) {
    var fontSizeTier by remember { mutableIntStateOf(1) } // 0=Small, 1=Medium, 2=Large
    var showBackdrop by remember { mutableStateOf(true) }
    var showProjectPicker by remember { mutableStateOf(false) }

    val fontSizePx = when (fontSizeTier) {
        0 -> 36f
        1 -> 46f
        else -> 58f
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickVideo(uri)
    }

    val srtPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onPickSrtFile(uri)
    }

    val projectsWithSegments = remember(projects, segmentCounts) {
        projects.filter { (segmentCounts[it.id] ?: 0) > 0 }
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = "Subtitle Mode",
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
                // Header card
                item {
                    DarkStudioCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ClosedCaption,
                                contentDescription = null,
                                tint = EmberRed,
                                modifier = Modifier.size(30.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Burn Subtitles On-Device",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = "Select any video + .srt file or translated project, customize style, and export locally via Media3.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                }

                // Step 1: Pick Video
                item {
                    DarkStudioCard {
                        Text(
                            text = "1. Target Video",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(6.dp))
                        val probe = uiState.videoProbe
                        if (probe != null) {
                            Text(
                                text = probe.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary,
                            )
                            Text(
                                text = "${VideoMetadataHelper.formatDuration(probe.durationMs)} • ${probe.width}×${probe.height}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        EmberGradientButton(
                            text = if (probe == null) "Pick Video from Gallery" else "Change Video",
                            icon = Icons.Rounded.VideoLibrary,
                            enabled = !uiState.isBurning,
                            onClick = {
                                videoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            testTag = "sub_mode_pick_video_button",
                        )
                    }
                }

                // Step 2: Pick SRT or Project Captions
                item {
                    DarkStudioCard {
                        Text(
                            text = "2. Subtitle Source (.srt or Project)",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (uiState.cues.isEmpty()) {
                                "No subtitles loaded yet"
                            } else {
                                "${uiState.cues.size} cues loaded (${uiState.subtitleSourceLabel})"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (uiState.cues.isEmpty()) TextSecondary else SuccessGreen,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    srtPicker.launch(arrayOf("application/x-subrip", "text/plain", "*/*"))
                                },
                                enabled = !uiState.isBurning,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("sub_mode_pick_srt_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = CardSurfaceElevated,
                                    contentColor = TextPrimary,
                                ),
                            ) {
                                Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pick .SRT")
                            }
                            OutlinedButton(
                                onClick = { showProjectPicker = true },
                                enabled = !uiState.isBurning && projectsWithSegments.isNotEmpty(),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("sub_mode_pick_project_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = CardSurfaceElevated,
                                    contentColor = TextPrimary,
                                ),
                            ) {
                                Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("From Project")
                            }
                        }
                    }
                }

                // Preview first cues if loaded
                if (uiState.cues.isNotEmpty()) {
                    item {
                        DarkStudioCard {
                            Text(
                                text = "Preview Captions (${uiState.cues.size} total)",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(8.dp))
                            uiState.cues.take(4).forEach { cue ->
                                Text(
                                    text = "${VideoMetadataHelper.formatSegmentTime(cue.startUs / 1000L)} – ${VideoMetadataHelper.formatSegmentTime(cue.endUs / 1000L)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmberRed,
                                )
                                Text(
                                    text = cue.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                }

                // Step 3: Styling & Render
                item {
                    DarkStudioCard {
                        Text(
                            text = "3. Caption Style & Export",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Subtitle Size",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(6.dp))
                        SegmentedToggle(
                            options = listOf("Small", "Medium", "Large"),
                            selectedIndex = fontSizeTier,
                            onSelect = { fontSizeTier = it },
                            testTagPrefix = "sub_mode_size_toggle",
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Dark Backdrop Box",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                            )
                            Switch(
                                checked = showBackdrop,
                                onCheckedChange = { showBackdrop = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = TextPrimary,
                                    checkedTrackColor = EmberRed,
                                    uncheckedThumbColor = TextMuted,
                                    uncheckedTrackColor = CardSurfaceElevated,
                                ),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        if (uiState.isBurning) {
                            Text(
                                text = "Burning subtitles on device (${uiState.progress}%)...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { uiState.progress / 100f },
                                color = EmberRed,
                                trackColor = CardSurfaceElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                            )
                        } else {
                            EmberGradientButton(
                                text = "Burn Subtitles & Save MP4",
                                icon = Icons.Rounded.ClosedCaption,
                                enabled = uiState.videoProbe != null && uiState.cues.isNotEmpty(),
                                onClick = { onBurnSubtitles(fontSizePx, showBackdrop) },
                                testTag = "sub_mode_export_button",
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
            }
        }
    }

    if (showProjectPicker) {
        AlertDialog(
            onDismissRequest = { showProjectPicker = false },
            containerColor = CardSurfaceElevated,
            title = { Text("Import Captions from Project", color = TextPrimary) },
            text = {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(projectsWithSegments, key = { _, p -> p.id }) { _, proj ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onImportFromProject(proj)
                                    showProjectPicker = false
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = CardSurface,
                            border = BorderStroke(1.dp, SubtleBorder),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = proj.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${segmentCounts[proj.id] ?: 0} segments",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProjectPicker = false }) {
                    Text("Close", color = EmberRed)
                }
            },
        )
    }
}
