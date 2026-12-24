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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
    serverUrl: String = "",
    serverToken: String = "",
    onSaveAndTestServer: (url: String, token: String) -> Unit = { _, _ -> },
    onClearServer: () -> Unit = {},
    onCheckBuiltInEngine: () -> Unit = {},
    onUpdateBuiltInEngine: () -> Unit = {},
) {
    var urlInput by remember { mutableStateOf(uiState.lastInputUrl) }
    val detectedPlatform = remember(urlInput) {
        if (urlInput.isBlank()) null else UniversalVideoDownloader.detectPlatform(urlInput)
    }
    val selectedCount = uiState.currentInfo?.pages?.count { it.selected } ?: 0
    LaunchedEffect(Unit) {
        onCheckBuiltInEngine()
    }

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
                            text = "YouTube · TikTok · Telegram · Bilibili · Instagram · Facebook · X · Direct MP4",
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
                                placeholder = { Text("Paste YouTube / TikTok / Telegram / Bilibili / FB / IG / MP4 link", color = TextMuted) },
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = CardSurfaceElevated,
                                    border = BorderStroke(1.dp, Color(detectedPlatform.badgeColorHex).copy(alpha = 0.65f)),
                                ) {
                                    Text(
                                        text = "Detected: ${detectedPlatform.label}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextPrimary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                                if (detectedPlatform == VideoPlatform.TELEGRAM) {
                                    Text(
                                        text = "Public post links only (t.me/channel/123)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                // Built-in on-device yt-dlp engine (no server needed!)
                item {
                    BuiltInYtDlpStatusCard(
                        versionLabel = uiState.builtInEngineStatus,
                        isUpdating = uiState.isUpdatingEngine,
                        updateMessage = uiState.engineUpdateMessage,
                        onUpdate = onUpdateBuiltInEngine,
                    )
                }

                // Optional advanced custom server override (collapsed by default)
                item {
                    SelfHostedServerCard(
                        serverUrl = serverUrl,
                        serverToken = serverToken,
                        isTesting = uiState.serverTesting,
                        testMessage = uiState.serverTestMessage,
                        testSuccess = uiState.serverTestSuccess,
                        onSaveAndTest = onSaveAndTestServer,
                        onClear = onClearServer,
                    )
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

@Composable
private fun BuiltInYtDlpStatusCard(
    versionLabel: String?,
    isUpdating: Boolean,
    updateMessage: String?,
    onUpdate: () -> Unit,
) {
    DarkStudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SuccessGreenBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Built-in yt-dlp ready",
                    tint = SuccessGreen,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Built-in yt-dlp (Server မလိုပါ)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = versionLabel ?: "Ready inside your phone • No setup",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onUpdate,
                enabled = !isUpdating,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SuccessGreenBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = SuccessGreen),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("ytdlp_update_button"),
            ) {
                if (isUpdating) {
                    CircularProgressIndicator(
                        color = SuccessGreen,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Update yt-dlp",
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(if (isUpdating) "..." else "Update")
            }
        }
        if (!updateMessage.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = updateMessage,
                style = MaterialTheme.typography.bodySmall,
                color = SuccessGreen,
            )
        }
    }
}

@Composable
private fun SelfHostedServerCard(
    serverUrl: String,
    serverToken: String,
    isTesting: Boolean,
    testMessage: String?,
    testSuccess: Boolean?,
    onSaveAndTest: (url: String, token: String) -> Unit,
    onClear: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var draftUrl by remember { mutableStateOf(serverUrl) }
    var draftToken by remember { mutableStateOf(serverToken) }

    LaunchedEffect(serverUrl) {
        if (serverUrl != draftUrl && serverUrl.isNotBlank()) {
            draftUrl = serverUrl
        }
    }
    LaunchedEffect(serverToken) {
        if (serverToken != draftToken && serverToken.isNotBlank()) {
            draftToken = serverToken
        }
    }

    val isConfigured = serverUrl.isNotBlank()

    DarkStudioCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = !expanded }
                .testTag("downloader_server_header"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isConfigured) SuccessGreenBg else EmberSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Dns,
                    contentDescription = "Self-hosted server",
                    tint = if (isConfigured) SuccessGreen else EmberRed,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Advanced: Custom Server (Optional)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isConfigured) serverUrl else "Not needed — built-in yt-dlp works directly",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = if (isConfigured) SuccessGreenBg else CardSurfaceElevated,
                border = BorderStroke(1.dp, if (isConfigured) SuccessGreenBorder else SubtleBorder),
            ) {
                Text(
                    text = if (isConfigured) "Server ON" else "Optional",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isConfigured) SuccessGreen else TextSecondary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse server settings" else "Expand server settings",
                tint = TextSecondary,
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Render.com / Docker VPS / Termux (/server) URL ထည့်ပါ။ ထည့်ထားရင် link အားလုံးကို ကိုယ်ပိုင် Server နဲ့ အရင်ဒေါင်းပေးပါမယ်။",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                OutlinedTextField(
                    value = draftUrl,
                    onValueChange = { draftUrl = it },
                    label = { Text("Server URL") },
                    placeholder = { Text("https://my-dl.onrender.com or http://127.0.0.1:8080", color = TextMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = CardSurfaceElevated,
                        unfocusedContainerColor = CardSurfaceElevated,
                        focusedBorderColor = EmberRed,
                        unfocusedBorderColor = SubtleBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("downloader_server_url_input"),
                )
                OutlinedTextField(
                    value = draftToken,
                    onValueChange = { draftToken = it },
                    label = { Text("API Token (Optional)") },
                    placeholder = { Text("Optional API_TOKEN", color = TextMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = CardSurfaceElevated,
                        unfocusedContainerColor = CardSurfaceElevated,
                        focusedBorderColor = EmberRed,
                        unfocusedBorderColor = SubtleBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("downloader_server_token_input"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onSaveAndTest(draftUrl, draftToken) },
                        enabled = !isTesting && draftUrl.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, EmberRed),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("downloader_server_test_button"),
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(
                                color = EmberRed,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (isTesting) "Testing..." else "Save & Test")
                    }
                    if (isConfigured || draftUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                draftUrl = ""
                                draftToken = ""
                                onClear()
                            },
                            enabled = !isTesting,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("downloader_server_clear_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Clear server settings",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Clear")
                        }
                    }
                }
                if (!testMessage.isNullOrBlank()) {
                    val color = when (testSuccess) {
                        true -> SuccessGreen
                        false -> EmberRed
                        null -> TextSecondary
                    }
                    Text(
                        text = testMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = color,
                    )
                }
            }
        }
    }
}
