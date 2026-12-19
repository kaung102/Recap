package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.media.VideoMetadataHelper
import com.example.ui.EpisodeMakerUiState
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

internal fun computeEpisodeRanges(durationMs: Long, chunkMinutes: Int): List<Pair<Long, Long>> {
    if (durationMs <= 0L || chunkMinutes <= 0) return emptyList()
    val stepMs = chunkMinutes * 60_000L
    val list = mutableListOf<Pair<Long, Long>>()
    var cursor = 0L
    while (cursor < durationMs) {
        val end = minOf(cursor + stepMs, durationMs)
        if (end - cursor >= 1000L) {
            list.add(cursor to end)
        }
        cursor = end
    }
    return list
}

@Composable
fun EpisodeMakerScreen(
    uiState: EpisodeMakerUiState,
    onBack: () -> Unit,
    onPickVideo: (android.net.Uri) -> Unit,
    onCutEpisodes: (List<Pair<Long, Long>>) -> Unit,
    onClearMessages: () -> Unit,
) {
    var chunkMinutes by remember { mutableIntStateOf(10) }
    var minutesInput by remember { mutableStateOf("10") }
    val quickPresets = remember { listOf(5, 10, 15, 20, 30, 45, 60) }

    fun setMinutes(value: Int) {
        val clamped = value.coerceIn(1, 720)
        chunkMinutes = clamped
        minutesInput = clamped.toString()
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickVideo(uri)
    }

    val probe = uiState.probeResult
    val maxSliderMinutes = remember(probe?.durationMs) {
        val durMin = ((probe?.durationMs ?: 0L) / 60_000L).toInt()
        durMin.coerceIn(15, 240)
    }
    val plannedRanges = remember(probe?.durationMs, chunkMinutes) {
        computeEpisodeRanges(probe?.durationMs ?: 0L, chunkMinutes)
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = "Episode Maker",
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
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Hero visual matching 0:46
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MiniCardArt(Color(0xFF1E3A5F))
                            Box(
                                modifier = Modifier
                                    .size(width = 94.dp, height = 128.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Brush.verticalGradient(listOf(EmberRed, Color(0xFF7F1D1D)))),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = TextPrimary,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                            MiniCardArt(Color(0xFF14532D))
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(
                            text = "One video.\nMany episodes.",
                            style = MaterialTheme.typography.headlineLarge,
                            color = TextPrimary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Pick a finished video and cut it into parts in seconds",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(18.dp))
                        EmberGradientButton(
                            text = if (probe == null) "Choose from Gallery" else "Change Video",
                            icon = Icons.Rounded.VideoLibrary,
                            onClick = {
                                videoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            testTag = "episode_pick_video_button",
                        )
                    }
                }

                // 3 Feature Chips matching 0:46
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        EpisodeFeatureBadge(
                            icon = Icons.Rounded.HighQuality,
                            title = "Same quality",
                            subtitle = "No re-encode",
                            modifier = Modifier.weight(1f),
                        )
                        EpisodeFeatureBadge(
                            icon = Icons.Rounded.Bolt,
                            title = "Very fast",
                            subtitle = "Hours in seconds",
                            modifier = Modifier.weight(1f),
                        )
                        EpisodeFeatureBadge(
                            icon = Icons.Rounded.Folder,
                            title = "To Gallery",
                            subtitle = "Each part saved",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (probe != null) {
                    item {
                        DarkStudioCard {
                            Text(
                                text = probe.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Text(
                                text = "${VideoMetadataHelper.formatDuration(probe.durationMs)} • ${probe.width}×${probe.height} • ${VideoMetadataHelper.formatFileSize(probe.fileSizeBytes)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Split Episode Length",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = "Every $chunkMinutes min • ${plannedRanges.size} eps",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = EmberRed,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Spacer(Modifier.height(10.dp))

                            // Quick presets: 5m .. 60m
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                quickPresets.forEach { presetMin ->
                                    val selected = chunkMinutes == presetMin
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) EmberRed.copy(alpha = 0.22f) else ObsidianBg,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) EmberRed else SubtleBorder,
                                        ),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { setMinutes(presetMin) }
                                            .testTag("episode_preset_${presetMin}m"),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "${presetMin}m",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) EmberRed else TextPrimary,
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(12.dp))

                            // Custom minutes input + - / + stepper
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = CardSurfaceElevated,
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { setMinutes(chunkMinutes - 1) }
                                        .testTag("episode_minutes_minus"),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Remove,
                                            contentDescription = "Decrease episode minutes",
                                            tint = TextPrimary,
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = minutesInput,
                                    onValueChange = { raw ->
                                        val digits = raw.filter { it.isDigit() }.take(3)
                                        minutesInput = digits
                                        val parsed = digits.toIntOrNull()
                                        if (parsed != null && parsed >= 1) {
                                            chunkMinutes = parsed.coerceAtMost(720)
                                        }
                                    },
                                    label = { Text("ကြိုက်တဲ့ မိနစ် (Minutes)", color = TextSecondary) },
                                    placeholder = { Text("e.g. 25", color = TextMuted) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    suffix = { Text("min", color = TextSecondary) },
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
                                        .weight(1f)
                                        .testTag("episode_custom_minutes_input"),
                                )

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = CardSurfaceElevated,
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { setMinutes(chunkMinutes + 1) }
                                        .testTag("episode_minutes_plus"),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = "Increase episode minutes",
                                            tint = TextPrimary,
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(6.dp))
                            Slider(
                                value = chunkMinutes.coerceIn(1, maxSliderMinutes).toFloat(),
                                onValueChange = { setMinutes(it.toInt().coerceAtLeast(1)) },
                                valueRange = 1f..maxSliderMinutes.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = EmberRed,
                                    activeTrackColor = EmberRed,
                                    inactiveTrackColor = CardSurfaceElevated,
                                ),
                                modifier = Modifier.testTag("episode_minutes_slider"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("1m", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Text("${maxSliderMinutes}m", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            }
                            Spacer(Modifier.height(14.dp))
                            if (uiState.isSplitting) {
                                Text(
                                    text = "Cutting episode ${uiState.currentPart} of ${uiState.totalParts}...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                )
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = {
                                        if (uiState.totalParts > 0) {
                                            uiState.currentPart.toFloat() / uiState.totalParts.toFloat()
                                        } else 0f
                                    },
                                    color = EmberRed,
                                    trackColor = CardSurfaceElevated,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                )
                            } else {
                                EmberGradientButton(
                                    text = "Cut ${plannedRanges.size} Episodes & Save to Gallery",
                                    icon = Icons.Rounded.ContentCut,
                                    enabled = plannedRanges.isNotEmpty(),
                                    onClick = { onCutEpisodes(plannedRanges) },
                                    testTag = "cut_episodes_button",
                                )
                            }
                        }
                    }

                    itemsIndexed(plannedRanges) { idx, (startMs, endMs) ->
                        DarkStudioCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Episode ${idx + 1}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = "${VideoMetadataHelper.formatDuration(startMs)} – ${VideoMetadataHelper.formatDuration(endMs)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmberRed,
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
private fun MiniCardArt(color: Color) {
    Box(
        modifier = Modifier
            .size(width = 68.dp, height = 100.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(color),
    )
}

@Composable
private fun EpisodeFeatureBadge(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, SubtleBorder),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}
