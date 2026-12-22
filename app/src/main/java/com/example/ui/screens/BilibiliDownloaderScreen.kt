package com.example.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.BilibiliPage
import com.example.data.remote.BilibiliVideoInfo
import com.example.data.remote.UniversalVideoDownloader
import com.example.data.remote.VideoPlatform
import com.example.media.VideoMetadataHelper
import com.example.ui.BilibiliUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.SegmentedToggle
import com.example.ui.components.TopStudioBar
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberDeep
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
fun BilibiliDownloaderScreen(
    uiState: BilibiliUiState,
    onBack: () -> Unit,
    onFetchLink: (String) -> Unit,
    onTogglePage: (Long) -> Unit,
    onSelectAllPages: (Boolean) -> Unit,
    onSelectQuality: (Int) -> Unit,
    onDownloadSelected: () -> Unit,
    onClearHistory: () -> Unit,
    onRemoveHistoryItem: (String) -> Unit,
    onClearMessages: () -> Unit,
) {
    var urlInput by remember { mutableStateOf(uiState.lastInputUrl) }
    val detectedPlatform = remember(urlInput) {
        if (urlInput.isBlank()) null else UniversalVideoDownloader.detectPlatform(urlInput)
    }
    val selectedCount = uiState.currentInfo?.pages?.count { it.selected } ?: 0

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = "Video Downloader (All Links)",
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
                // Supported platforms row + detected platform pill
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "YouTube · TikTok · Bilibili · Instagram · Facebook · X · Direct MP4",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = urlInput,
                                onValueChange = { urlInput = it },
                                placeholder = { Text("Paste YouTube / TikTok / Bilibili / FB / IG / MP4 link", color = TextMuted) },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = CardSurface,
                                    unfocusedContainerColor = CardSurface,
                                    focusedBorderColor = EmberRed,
                                    unfocusedBorderColor = SubtleBorder,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("bilibili_url_input"),
                            )
                            Box(
                                modifier = Modifier
                                    .height(54.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Brush.horizontalGradient(listOf(EmberRed, EmberDeep)))
                                    .clickable(enabled = !uiState.isFetching && urlInput.isNotBlank()) {
                                        onFetchLink(urlInput)
                                    }
                                    .padding(horizontal = 18.dp)
                                    .testTag("bilibili_fetch_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (uiState.isFetching) {
                                    CircularProgressIndicator(
                                        color = TextPrimary,
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Text(
                                        text = "Fetch",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary,
                                    )
                                }
                            }
                        }
                        if (detectedPlatform != null) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = CardSurfaceElevated,
                                border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.5f)),
                            ) {
                                Text(
                                    text = "Detected: ${detectedPlatform.label}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }

                // History section
                if (uiState.history.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "History",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            TextButton(onClick = onClearHistory) {
                                Text("Clear all", color = TextSecondary)
                            }
                        }
                    }
                    itemsIndexed(uiState.history, key = { _, item -> item.bvid }) { _, item ->
                        DarkStudioCard(
                            onClick = {
                                urlInput = item.sourceUrl
                                onFetchLink(item.sourceUrl)
                            },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(EmberSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = EmberRed)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${item.platformLabel} • ${VideoMetadataHelper.formatDuration(item.durationSec * 1000L)} • ${item.pages.size} parts",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                    )
                                }
                                IconButton(onClick = { onRemoveHistoryItem(item.bvid) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = TextMuted)
                                }
                            }
                        }
                    }
                }

                // Active Video Info & Parts
                uiState.currentInfo?.let { info ->
                    item {
                        DarkStudioCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(EmberRed),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = TextPrimary,
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = info.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "${info.platformLabel} • ${VideoMetadataHelper.formatDuration(info.durationSec * 1000L)} • ${info.pages.size} part(s)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                    )
                                }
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
                                text = "Parts",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { onSelectAllPages(true) }) {
                                    Text("All", color = EmberRed)
                                }
                                TextButton(onClick = { onSelectAllPages(false) }) {
                                    Text("None", color = TextSecondary)
                                }
                            }
                        }
                    }

                    itemsIndexed(info.pages, key = { _, p -> p.cid }) { _, page ->
                        BilibiliPartCard(
                            page = page,
                            onToggle = { onTogglePage(page.cid) },
                        )
                    }

                    item {
                        DarkStudioCard {
                            Text(
                                text = "Quality",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(10.dp))
                            SegmentedToggle(
                                options = listOf("HD 720P", "SD 360P"),
                                selectedIndex = if (uiState.selectedQn == 64) 0 else 1,
                                onSelect = { idx -> onSelectQuality(if (idx == 0) 64 else 16) },
                                testTagPrefix = "bili_quality_toggle",
                            )
                            Spacer(Modifier.height(14.dp))
                            if (uiState.isDownloading) {
                                Text(
                                    text = uiState.downloadStatusText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                )
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { uiState.downloadProgress / 100f },
                                    color = EmberRed,
                                    trackColor = CardSurfaceElevated,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                )
                            } else {
                                EmberGradientButton(
                                    text = "Download ($selectedCount of ${info.pages.size} parts)",
                                    icon = Icons.Rounded.Download,
                                    enabled = selectedCount > 0,
                                    onClick = onDownloadSelected,
                                    testTag = "bili_download_button",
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
private fun BilibiliPartCard(
    page: BilibiliPage,
    onToggle: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (page.selected) EmberSoft else CardSurface,
        border = BorderStroke(1.dp, if (page.selected) EmberRed else SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "P${page.pageNumber} • ${page.title}",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Part ${page.pageNumber} • ${VideoMetadataHelper.formatDuration(page.durationSec * 1000L)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
            }
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (page.selected) EmberRed else CardSurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                if (page.selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = TextPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}
