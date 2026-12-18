package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.VideoMetadataHelper
import com.example.ui.CombineClipsUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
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
fun CombineClipsScreen(
    uiState: CombineClipsUiState,
    onBack: () -> Unit,
    onAddClips: (List<android.net.Uri>) -> Unit,
    onMoveClip: (fromIdx: Int, toIdx: Int) -> Unit,
    onRemoveClip: (Int) -> Unit,
    onCombineAndSave: () -> Unit,
    onClearMessages: () -> Unit,
) {
    val multiVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        if (uris.isNotEmpty()) onAddClips(uris)
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = "Combine Clips",
                onBack = onBack,
                actions = {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = CardSurfaceElevated,
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Text(
                            text = "${uiState.clips.size} / 30",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                },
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
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(width = 76.dp, height = 56.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(EmberRed),
                            )
                            Box(
                                modifier = Modifier
                                    .size(width = 76.dp, height = 56.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFFF59E0B)),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "Join videos into one",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Same quality • Ordered merge • Saved to Gallery",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CombineStepChip("1", "Pick videos", Modifier.weight(1f))
                        CombineStepChip("2", "Set order", Modifier.weight(1f))
                        CombineStepChip("3", "Save", Modifier.weight(1f))
                    }
                }

                item {
                    EmberGradientButton(
                        text = "+ Pick from Gallery",
                        icon = Icons.Rounded.Add,
                        enabled = !uiState.isCombining && uiState.clips.size < 30,
                        onClick = {
                            multiVideoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        testTag = "combine_pick_videos_button",
                    )
                }

                itemsIndexed(uiState.clips, key = { idx, item -> "${item.uri}_$idx" }) { idx, clip ->
                    DarkStudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.titleMedium,
                                color = EmberRed,
                                modifier = Modifier.width(24.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = clip.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${VideoMetadataHelper.formatDuration(clip.durationMs)} • ${clip.width}×${clip.height}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                            IconButton(
                                onClick = { if (idx > 0) onMoveClip(idx, idx - 1) },
                                enabled = idx > 0 && !uiState.isCombining,
                            ) {
                                Icon(
                                    Icons.Rounded.ArrowUpward,
                                    contentDescription = "Move up",
                                    tint = if (idx > 0) TextPrimary else TextMuted,
                                )
                            }
                            IconButton(
                                onClick = { if (idx < uiState.clips.lastIndex) onMoveClip(idx, idx + 1) },
                                enabled = idx < uiState.clips.lastIndex && !uiState.isCombining,
                            ) {
                                Icon(
                                    Icons.Rounded.ArrowDownward,
                                    contentDescription = "Move down",
                                    tint = if (idx < uiState.clips.lastIndex) TextPrimary else TextMuted,
                                )
                            }
                            IconButton(
                                onClick = { onRemoveClip(idx) },
                                enabled = !uiState.isCombining,
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = TextMuted)
                            }
                        }
                    }
                }

                if (uiState.clips.size >= 2) {
                    item {
                        DarkStudioCard {
                            if (uiState.isCombining) {
                                Text(
                                    text = "Combining ${uiState.clips.size} clips (${uiState.progress}%)...",
                                    style = MaterialTheme.typography.titleMedium,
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
                                    text = "Combine ${uiState.clips.size} Clips & Save",
                                    icon = Icons.Rounded.Movie,
                                    onClick = onCombineAndSave,
                                    testTag = "combine_export_button",
                                )
                            }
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
}

@Composable
private fun CombineStepChip(
    num: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, SubtleBorder),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = num, style = MaterialTheme.typography.labelMedium, color = EmberRed)
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )
        }
    }
}
