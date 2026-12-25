package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.BilibiliPage
import com.example.data.remote.DownloadFormatUtils
import com.example.data.remote.DownloadSplitMode
import com.example.data.remote.TelegramAuthPhase
import com.example.data.remote.TelegramAuthUiState
import com.example.data.remote.UniversalVideoDownloader
import com.example.data.remote.VideoPlatform
import com.example.media.VideoMetadataHelper
import com.example.ui.BilibiliUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.DownloadQueueCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.SegmentedToggle
import com.example.ui.components.TelegramAccountCard
import com.example.ui.components.ThumbnailWithDuration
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

@OptIn(ExperimentalMaterial3Api::class)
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
    onSelectSplitMode: (DownloadSplitMode) -> Unit = {},
    onUpdateSplitMinutes: (String) -> Unit = {},
    onUpdateCustomRange: (startText: String, endText: String) -> Unit = { _, _ -> },
    onPauseItem: (String) -> Unit = {},
    onResumeItem: (String) -> Unit = {},
    onCancelItem: (String) -> Unit = {},
    onDismissItem: (String) -> Unit = {},
    serverUrl: String = "",
    serverToken: String = "",
    onSaveAndTestServer: (url: String, token: String) -> Unit = { _, _ -> },
    onClearServer: () -> Unit = {},
    onCheckBuiltInEngine: () -> Unit = {},
    onUpdateBuiltInEngine: () -> Unit = {},
    telegramAuthState: TelegramAuthUiState = TelegramAuthUiState(),
    onTelegramConnectApi: (String, String) -> Unit = { _, _ -> },
    onTelegramSubmitPhone: (String) -> Unit = {},
    onTelegramSubmitCode: (String) -> Unit = {},
    onTelegramSubmitPassword: (String) -> Unit = {},
    onTelegramLogout: () -> Unit = {},
) {
    var urlInput by remember { mutableStateOf(uiState.lastInputUrl) }
    var telegramExpandSignal by remember { mutableStateOf(0) }
    var showAccountSheet by remember { mutableStateOf(false) }

    val detectedPlatform = remember(urlInput) {
        if (urlInput.isBlank()) null else UniversalVideoDownloader.detectPlatform(urlInput)
    }
    val selectedPages = uiState.currentInfo?.pages?.filter { it.selected }.orEmpty()
    val selectedCount = selectedPages.size
    val totalSelectedDurationMs = remember(selectedPages) {
        selectedPages.sumOf { it.durationSec.coerceAtLeast(0).toLong() } * 1000L
    }
    val activeQueue = remember(uiState.downloadQueue) {
        uiState.downloadQueue.filter { it.isActive }
    }
    val finishedQueue = remember(uiState.downloadQueue) {
        uiState.downloadQueue.filterNot { it.isActive }
    }
    val telegramReady = telegramAuthState.phase == TelegramAuthPhase.READY

    LaunchedEffect(Unit) {
        onCheckBuiltInEngine()
    }
    LaunchedEffect(uiState.errorMessage) {
        val err = uiState.errorMessage.orEmpty()
        if (err.contains("Telegram Login", ignoreCase = true) || err.contains("t.me/c/", ignoreCase = true)) {
            telegramExpandSignal += 1
            showAccountSheet = true
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = "Video Downloader",
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = { showAccountSheet = true },
                        modifier = Modifier.testTag("downloader_account_sheet_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ManageAccounts,
                                contentDescription = "Accounts and download engine settings",
                                tint = TextPrimary,
                            )
                            if (telegramReady || serverUrl.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .align(Alignment.TopEnd)
                                        .clip(CircleShape)
                                        .background(SuccessGreen),
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            uiState.currentInfo?.let { info ->
                Surface(
                    color = CardSurface,
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                    ) {
                        HorizontalDivider(color = SubtleBorder)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 620.dp)
                                .align(Alignment.CenterHorizontally)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "$selectedCount of ${info.pages.size} parts selected",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (totalSelectedDurationMs > 0L) {
                                    Text(
                                        text = VideoMetadataHelper.formatDuration(totalSelectedDurationMs),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                    )
                                }
                            }
                            EmberGradientButton(
                                text = "Download",
                                icon = Icons.Rounded.Download,
                                enabled = selectedCount > 0,
                                onClick = onDownloadSelected,
                                testTag = "bili_download_button",
                            )
                        }
                    }
                }
            }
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
                // URL Input & detected platform chip
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "YouTube · TikTok · Telegram · Bilibili · IG · FB · X · Direct MP4",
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
                                placeholder = {
                                    Text("Paste any video link...", color = TextMuted)
                                },
                                singleLine = true,
                                trailingIcon = {
                                    if (urlInput.isNotBlank()) {
                                        IconButton(onClick = { urlInput = "" }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Clear link",
                                                tint = TextMuted,
                                            )
                                        }
                                    }
                                },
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
                                    border = BorderStroke(
                                        1.dp,
                                        Color(detectedPlatform.badgeColorHex).copy(alpha = 0.65f),
                                    ),
                                ) {
                                    Text(
                                        text = detectedPlatform.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextPrimary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                                if (detectedPlatform == VideoPlatform.TELEGRAM) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = if (telegramReady) SuccessGreenBg else CardSurfaceElevated,
                                        border = BorderStroke(
                                            1.dp,
                                            if (telegramReady) SuccessGreenBorder else SubtleBorder,
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 32.dp)
                                            .clip(RoundedCornerShape(50))
                                            .clickable {
                                                telegramExpandSignal += 1
                                                showAccountSheet = true
                                            }
                                            .testTag("telegram_status_pill"),
                                    ) {
                                        Text(
                                            text = if (telegramReady) "Private t.me/c ready" else "Sign in for t.me/c/...",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (telegramReady) SuccessGreen else TextSecondary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        )
                                    }
                                }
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

                // Active Queue: DOWNLOADING
                if (activeQueue.isNotEmpty()) {
                    item {
                        Text(
                            text = "DOWNLOADING (${activeQueue.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = EmberRed,
                        )
                    }
                    itemsIndexed(activeQueue, key = { _, item -> "act_${item.id}" }) { _, item ->
                        DownloadQueueCard(
                            item = item,
                            onPause = { onPauseItem(item.id) },
                            onResume = { onResumeItem(item.id) },
                            onCancel = { onCancelItem(item.id) },
                            onDismiss = { onDismissItem(item.id) },
                        )
                    }
                }

                // Finished / Paused / Cancelled / Failed Queue: FINISHED
                if (finishedQueue.isNotEmpty()) {
                    item {
                        Text(
                            text = "FINISHED (${finishedQueue.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                        )
                    }
                    itemsIndexed(finishedQueue, key = { _, item -> "fin_${item.id}" }) { _, item ->
                        DownloadQueueCard(
                            item = item,
                            onPause = { onPauseItem(item.id) },
                            onResume = { onResumeItem(item.id) },
                            onCancel = { onCancelItem(item.id) },
                            onDismiss = { onDismissItem(item.id) },
                        )
                    }
                }

                // Active Video Info, Parts & Quality/Split Options
                uiState.currentInfo?.let { info ->
                    item {
                        DarkStudioCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ThumbnailWithDuration(
                                    coverUrl = info.coverUrl,
                                    durationSec = info.durationSec,
                                    contentDescription = info.title,
                                    widthDp = 104,
                                    heightDp = 64,
                                )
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
                                        text = "${info.platformLabel} • ${info.pages.size} part(s)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                }
                            }
                        }
                    }

                    item {
                        QualityAndSplitCard(
                            selectedQn = uiState.selectedQn,
                            splitMode = uiState.splitMode,
                            splitMinutesText = uiState.splitMinutesText,
                            customRangeStartText = uiState.customRangeStartText,
                            customRangeEndText = uiState.customRangeEndText,
                            sampleDurationSec = selectedPages.firstOrNull()?.durationSec ?: info.durationSec,
                            onSelectQuality = onSelectQuality,
                            onSelectSplitMode = onSelectSplitMode,
                            onUpdateSplitMinutes = onUpdateSplitMinutes,
                            onUpdateCustomRange = onUpdateCustomRange,
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "PARTS (${info.pages.size})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextSecondary,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
                            coverUrl = info.coverUrl,
                            page = page,
                            totalParts = info.pages.size,
                            onToggle = { onTogglePage(page.cid) },
                        )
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
                                text = "HISTORY",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextSecondary,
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
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ThumbnailWithDuration(
                                    coverUrl = item.coverUrl,
                                    durationSec = item.durationSec,
                                    contentDescription = item.title,
                                    widthDp = 82,
                                    heightDp = 50,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${item.platformLabel} • ${item.pages.size} parts",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                }
                                IconButton(onClick = { onRemoveHistoryItem(item.bvid) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove from history", tint = TextMuted)
                                }
                            }
                        }
                    }
                }

                // Bottom breathing room for pinned bar
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }

    if (showAccountSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAccountSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = ObsidianBg,
            contentColor = TextPrimary,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Accounts & Download Engine",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
                BuiltInYtDlpStatusCard(
                    versionLabel = uiState.builtInEngineStatus,
                    isUpdating = uiState.isUpdatingEngine,
                    updateMessage = uiState.engineUpdateMessage,
                    onUpdate = onUpdateBuiltInEngine,
                )
                TelegramAccountCard(
                    authState = telegramAuthState,
                    autoExpandSignal = telegramExpandSignal,
                    onConnectApi = onTelegramConnectApi,
                    onSubmitPhone = onTelegramSubmitPhone,
                    onSubmitCode = onTelegramSubmitCode,
                    onSubmitPassword = onTelegramSubmitPassword,
                    onLogout = onTelegramLogout,
                )
                SelfHostedServerCard(
                    serverUrl = serverUrl,
                    serverToken = serverToken,
                    isTesting = uiState.serverTesting,
                    testMessage = uiState.serverTestMessage,
                    testSuccess = uiState.serverTestSuccess,
                    onSaveAndTest = onSaveAndTestServer,
                    onClear = onClearServer,
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun QualityAndSplitCard(
    selectedQn: Int,
    splitMode: DownloadSplitMode,
    splitMinutesText: String,
    customRangeStartText: String,
    customRangeEndText: String,
    sampleDurationSec: Int,
    onSelectQuality: (Int) -> Unit,
    onSelectSplitMode: (DownloadSplitMode) -> Unit,
    onUpdateSplitMinutes: (String) -> Unit,
    onUpdateCustomRange: (startText: String, endText: String) -> Unit,
) {
    val splitMin = splitMinutesText.toIntOrNull()?.coerceIn(1, 240) ?: 15
    val previewClips = remember(splitMode, splitMin, customRangeStartText, customRangeEndText, sampleDurationSec) {
        if (sampleDurationSec <= 0) emptyList()
        else DownloadFormatUtils.computeSplitRangesMs(
            durationMs = sampleDurationSec * 1000L,
            mode = splitMode,
            splitMinutes = splitMin,
            customStartSec = DownloadFormatUtils.parseClockSeconds(customRangeStartText),
            customEndSec = DownloadFormatUtils.parseClockSeconds(customRangeEndText),
        )
    }

    DarkStudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Quality",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
            )
            Spacer(Modifier.weight(1f))
            Box(modifier = Modifier.width(200.dp)) {
                SegmentedToggle(
                    options = listOf("HD 720P", "SD 360P"),
                    selectedIndex = if (selectedQn == 64) 0 else 1,
                    onSelect = { idx -> onSelectQuality(if (idx == 0) 64 else 16) },
                    testTagPrefix = "bili_quality_toggle",
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = SubtleBorder)
        Spacer(Modifier.height(12.dp))

        Text(
            text = "Save mode",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
        )
        Spacer(Modifier.height(8.dp))
        SegmentedToggle(
            options = listOf("By episode", "Every N min", "Custom range"),
            selectedIndex = splitMode.ordinal,
            onSelect = { idx -> onSelectSplitMode(DownloadSplitMode.entries[idx]) },
            testTagPrefix = "download_split_mode",
        )

        AnimatedVisibility(visible = splitMode == DownloadSplitMode.EVERY_N_MINUTES) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = splitMinutesText,
                    onValueChange = onUpdateSplitMinutes,
                    label = { Text("Minutes per clip") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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
                        .testTag("download_split_minutes_input"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(5, 10, 15, 30).forEach { preset ->
                        FilterChip(
                            selected = splitMin == preset,
                            onClick = { onUpdateSplitMinutes(preset.toString()) },
                            label = { Text("${preset}m") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmberSoft,
                                selectedLabelColor = EmberRed,
                                containerColor = CardSurfaceElevated,
                                labelColor = TextSecondary,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("split_preset_$preset"),
                        )
                    }
                }
                Text(
                    text = if (previewClips.size > 1) {
                        "Will split into ${previewClips.size} clips (${splitMin}m each)."
                    } else {
                        "Each clip will be cut to $splitMin minute(s) after download."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }

        AnimatedVisibility(visible = splitMode == DownloadSplitMode.CUSTOM_RANGE) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = customRangeStartText,
                        onValueChange = { onUpdateCustomRange(it, customRangeEndText) },
                        label = { Text("Start") },
                        placeholder = { Text("0:00", color = TextMuted) },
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
                            .weight(1f)
                            .testTag("download_range_start_input"),
                    )
                    OutlinedTextField(
                        value = customRangeEndText,
                        onValueChange = { onUpdateCustomRange(customRangeStartText, it) },
                        label = { Text("End") },
                        placeholder = { Text("0:00", color = TextMuted) },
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
                            .weight(1f)
                            .testTag("download_range_end_input"),
                    )
                }
                Text(
                    text = "Use mm:ss or hh:mm:ss. Leave End as 0:00 to keep until the end.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun BilibiliPartCard(
    coverUrl: String,
    page: BilibiliPage,
    totalParts: Int,
    onToggle: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (page.selected) EmberSoft else CardSurface,
        border = BorderStroke(1.dp, if (page.selected) EmberRed else SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .testTag("download_part_card_${page.pageNumber}"),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ThumbnailWithDuration(
                coverUrl = coverUrl,
                durationSec = page.durationSec,
                contentDescription = page.title,
                widthDp = 82,
                heightDp = 50,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "P${page.pageNumber} • ${page.title}",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Part ${page.pageNumber} of $totalParts",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (page.selected) EmberRed else CardSurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                if (page.selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = TextPrimary,
                        modifier = Modifier.size(16.dp),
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
        if (serverUrl != draftUrl && serverUrl.isNotBlank()) draftUrl = serverUrl
    }
    LaunchedEffect(serverToken) {
        if (serverToken != draftToken && serverToken.isNotBlank()) draftToken = serverToken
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
                    text = "Custom Server (Optional)",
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
                OutlinedTextField(
                    value = draftUrl,
                    onValueChange = { draftUrl = it },
                    label = { Text("Server URL") },
                    placeholder = { Text("https://my-dl.onrender.com", color = TextMuted) },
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
