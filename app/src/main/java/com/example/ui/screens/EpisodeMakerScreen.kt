package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.EpisodeOutputItem
import com.example.media.VideoMetadataHelper
import com.example.ui.EpisodeMakerUiState
import com.example.ui.components.ActiveMediaProgressCard
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.FullWidthDarkActionButton
import com.example.ui.components.LiquidWaveProgressCard
import com.example.ui.components.NumberedStepIndicatorRow
import com.example.ui.components.PhasePillsRow
import com.example.ui.components.StatTileCard
import com.example.ui.components.StatusDotHeader
import com.example.ui.components.TopStudioBar
import com.example.ui.components.formatElapsedClock
import com.example.ui.components.formatEtaLabel
import com.example.ui.components.formatSpeedMbPerSec
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberDeep
import com.example.ui.theme.EmberRed
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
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
    onPickVideo: (Uri) -> Unit,
    onCutEpisodes: (title: String, ranges: List<Pair<Long, Long>>) -> Unit,
    onCancelSplit: () -> Unit,
    onEditAgain: () -> Unit,
    onCutAnother: () -> Unit,
    onClearMessages: () -> Unit,
) {
    val context = LocalContext.current
    var titleInput by remember { mutableStateOf("") }
    var minutesInput by remember { mutableStateOf("5") }
    var previewScrub by remember { mutableFloatStateOf(0f) }

    val probe = uiState.probeResult
    LaunchedEffect(probe?.uri) {
        if (probe != null) {
            titleInput = probe.displayName
            previewScrub = 0f
        }
    }

    val chunkMinutes = minutesInput.toIntOrNull()?.coerceIn(1, 720) ?: 0
    val plannedRanges = remember(probe?.durationMs, chunkMinutes) {
        computeEpisodeRanges(probe?.durationMs ?: 0L, chunkMinutes)
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickVideo(uri)
    }

    fun playVideoUri(uri: Uri) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/mp4")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        }
    }

    val isDoneState = !uiState.isSplitting && uiState.results.isNotEmpty()

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = tr("အပိုင်းခွဲ စတူဒီယို", "Episode Maker"),
                onBack = {
                    if (uiState.isSplitting) onCancelSplit()
                    onBack()
                },
            )
        },
        bottomBar = {
            when {
                uiState.isSplitting -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianBg)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = tr("အပိုင်းဖြတ်နေချိန် အက်ပ်ကို ဖွင့်ထားပေးပါ", "Keep the app open while cutting"),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(10.dp))
                        FullWidthDarkActionButton(
                            text = tr("ပယ်ဖျက်မည်", "Cancel"),
                            showStopIcon = true,
                            onClick = onCancelSplit,
                            testTag = "episode_cancel_button",
                        )
                    }
                }
                isDoneState -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianBg)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        EmberGradientButton(
                            text = tr("Gallery တွင် ဖွင့်ကြည့်ရန်", "Open in Gallery"),
                            onClick = { uiState.results.firstOrNull()?.uri?.let { playVideoUri(it) } },
                            testTag = "episode_open_gallery_button",
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FullWidthDarkActionButton(
                                text = tr("နောက်တစ်ခု ဖြတ်မည်", "Cut another"),
                                onClick = onCutAnother,
                                modifier = Modifier.weight(1f),
                                testTag = "episode_cut_another_button",
                            )
                            FullWidthDarkActionButton(
                                text = tr("ပြန်ပြင်မည်", "Edit again"),
                                onClick = onEditAgain,
                                modifier = Modifier.weight(1f),
                                testTag = "episode_edit_again_button",
                            )
                        }
                    }
                }
                probe != null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianBg)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        EmberGradientButton(
                            text = tr("ဖြတ်တောက်မည် (Cutter)", "Cutter"),
                            icon = Icons.Rounded.ContentCut,
                            enabled = plannedRanges.isNotEmpty() && !uiState.isOpeningVideo,
                            onClick = { onCutEpisodes(titleInput.trim(), plannedRanges) },
                            testTag = "cut_episodes_button",
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = tr("အရည်အသွေးမကျဘဲ အမြန်ဖြတ်ပေးပါသည်", "Splits without re-encoding."),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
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
            when {
                // ── State 3: Live Cutting Wave Progress ──
                uiState.isSplitting -> {
                    val prog = uiState.transferProgress
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 560.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        StatusDotHeader(tr("ဖြတ်တောက်နေသည်", "Cutting"))
                        PhasePillsRow(
                            firstLabel = tr("ဖြတ်", "Cut"),
                            secondLabel = tr("သိမ်း", "Save"),
                            firstActive = prog.phase != "save",
                        )
                        Spacer(Modifier.height(4.dp))
                        LiquidWaveProgressCard(
                            progressPercent = prog.percent,
                            etaText = formatEtaLabel(prog.etaSec),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            StatTileCard(
                                value = formatElapsedClock(prog.elapsedMs),
                                label = tr("ကြာချိန်", "Elapsed"),
                                modifier = Modifier.weight(1f),
                            )
                            StatTileCard(
                                value = VideoMetadataHelper.formatFileSize(prog.writtenBytes),
                                label = tr(
                                    "စုစုပေါင်း ${VideoMetadataHelper.formatFileSize(prog.totalBytes)}",
                                    "of ${VideoMetadataHelper.formatFileSize(prog.totalBytes)}",
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            StatTileCard(
                                value = formatSpeedMbPerSec(prog.speedBytesPerSec),
                                label = tr("အမြန်နှုန်း", "Speed"),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        ActiveMediaProgressCard(
                            thumbnail = probe?.previewThumbnail?.asImageBitmap(),
                            title = tr(
                                "အပိုင်း ${prog.activeIndex} / ${prog.totalItems}",
                                prog.activeLabel.ifBlank { "Part ${prog.activeIndex} of ${prog.totalItems}" },
                            ),
                            subtitle = prog.activeSubLabel,
                            itemProgressFraction = prog.itemProgressFraction,
                        )
                        NumberedStepIndicatorRow(
                            totalCount = prog.totalItems,
                            activeIndexZeroBased = (prog.activeIndex - 1).coerceAtLeast(0),
                        )
                    }
                }

                // ── State 4: Done / Episodes Ready ──
                isDoneState -> {
                    val totalMs = uiState.results.sumOf { (it.endMs - it.startMs).coerceAtLeast(0L) }
                    val totalSize = uiState.results.sumOf { it.sizeBytes }
                    val firstEp = uiState.results.first()
                    val restEps = uiState.results.drop(1)

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(EmberRed.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(Brush.linearGradient(listOf(EmberRed, EmberDeep))),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = TextPrimary,
                                            modifier = Modifier.size(26.dp),
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = tr(
                                            "အပိုင်း ${uiState.results.size} ပိုင်း အသင့်ဖြစ်ပါပြီ",
                                            "${uiState.results.size} episodes ready",
                                        ),
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                    )
                                    Text(
                                        text = tr("Gallery (Movies/RecapStudio) ထဲ သိမ်းပြီးပါပြီ", "Saved to your Gallery"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                    )
                                }
                            }
                        }

                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                StatTileCard(
                                    value = VideoMetadataHelper.formatDuration(totalMs),
                                    label = tr("စုစုပေါင်း", "Total"),
                                    modifier = Modifier.weight(1f),
                                )
                                StatTileCard(
                                    value = VideoMetadataHelper.formatFileSize(totalSize),
                                    label = tr("ဖိုင်ဆိုက်", "Size"),
                                    modifier = Modifier.weight(1f),
                                )
                                StatTileCard(
                                    value = tr("${uiState.tookSeconds} စက္ကန့်", "${uiState.tookSeconds} s"),
                                    label = tr("ကြာချိန်", "Took"),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        item {
                            EpisodeResultHeroCard(
                                item = firstEp,
                                onPlay = { playVideoUri(firstEp.uri) },
                            )
                        }

                        if (restEps.isNotEmpty()) {
                            restEps.chunked(2).forEach { pair ->
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        pair.forEach { ep ->
                                            EpisodeResultSmallCard(
                                                item = ep,
                                                onPlay = { playVideoUri(ep.uri) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }

                // ── State 2: Setup & Split Form ──
                probe != null -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = CardSurface,
                                border = BorderStroke(1.dp, SubtleBorder),
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(176.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color.Black),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (probe.previewThumbnail != null) {
                                            Image(
                                                bitmap = probe.previewThumbnail.asImageBitmap(),
                                                contentDescription = probe.displayName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Icon(Icons.Rounded.Movie, contentDescription = null, tint = TextMuted, modifier = Modifier.size(40.dp))
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = VideoMetadataHelper.formatDuration((previewScrub * probe.durationMs).toLong()),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                        )
                                        Slider(
                                            value = previewScrub,
                                            onValueChange = { previewScrub = it },
                                            colors = SliderDefaults.colors(
                                                thumbColor = EmberRed,
                                                activeTrackColor = EmberRed,
                                                inactiveTrackColor = CardSurfaceElevated,
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(horizontal = 8.dp),
                                        )
                                        Text(
                                            text = VideoMetadataHelper.formatDuration(probe.durationMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        TextButton(
                                            onClick = {
                                                videoPicker.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                                )
                                            },
                                            modifier = Modifier.testTag("episode_change_video_button"),
                                        ) {
                                            Text(
                                                text = tr("ဗီဒီယို ပြောင်းရန်", "Change video"),
                                                color = Color(0xFFFF7A3D),
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            DarkStudioCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = tr("အပိုင်းခွဲရန် (SPLIT)", "SPLIT"),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary,
                                        letterSpacing = 1.sp,
                                    )
                                    if (plannedRanges.isNotEmpty()) {
                                        Text(
                                            text = tr("အပိုင်း ${plannedRanges.size} ပိုင်း ထွက်မည်", "${plannedRanges.size} parts"),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color(0xFFFF7A3D),
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                OutlinedTextField(
                                    value = titleInput,
                                    onValueChange = { titleInput = it },
                                    label = { Text(tr("အမည် (Title)", "Title"), color = TextSecondary) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = ObsidianBg,
                                        unfocusedContainerColor = ObsidianBg,
                                        focusedBorderColor = EmberRed,
                                        unfocusedBorderColor = SubtleBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("episode_title_input"),
                                )
                                Spacer(Modifier.height(12.dp))
                                OutlinedTextField(
                                    value = minutesInput,
                                    onValueChange = { raw ->
                                        minutesInput = raw.filter { it.isDigit() }.take(3)
                                    },
                                    label = { Text(tr("တစ်ပိုင်းလျှင် မိနစ် (Minutes)", "Minutes"), color = TextSecondary) },
                                    placeholder = { Text("100", color = TextMuted) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = ObsidianBg,
                                        unfocusedContainerColor = ObsidianBg,
                                        focusedBorderColor = EmberRed,
                                        unfocusedBorderColor = SubtleBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("episode_custom_minutes_input"),
                                )
                            }
                        }

                        uiState.errorMessage?.let { err ->
                            item { ErrorBanner(message = err, onDismiss = onClearMessages) }
                        }
                    }
                }

                // ── State 1: Landing Hero Screen ──
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        item {
                            Spacer(Modifier.height(12.dp))
                            // 3 Fanned Gradient Episode Cards matching reference video
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(210.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .offset(x = (-82).dp, y = 10.dp)
                                        .rotate(-12f)
                                        .size(width = 104.dp, height = 152.dp)
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(
                                            Brush.verticalGradient(listOf(Color(0xFF4F7DF3), Color(0xFF1E3A8A)))
                                        ),
                                )
                                Box(
                                    modifier = Modifier
                                        .offset(x = 82.dp, y = 10.dp)
                                        .rotate(12f)
                                        .size(width = 104.dp, height = 152.dp)
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(
                                            Brush.verticalGradient(listOf(Color(0xFF66B87A), Color(0xFF1E4D2B)))
                                        ),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(width = 148.dp, height = 204.dp)
                                        .clip(RoundedCornerShape(26.dp))
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color(0xFFF6C28B), Color(0xFFD9643A), Color(0xFF3E2723))
                                            )
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.22f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                val headline = buildAnnotatedString {
                                    append(tr("ဗီဒီယိုတစ်ခု။\n", "One video.\n"))
                                    withStyle(SpanStyle(color = Color(0xFFFF6D38))) {
                                        append(tr("အပိုင်းများစွာ။", "Many episodes."))
                                    }
                                }
                                Text(
                                    text = headline,
                                    style = MaterialTheme.typography.headlineLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = TextPrimary,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 40.sp,
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = tr(
                                        "ဗီဒီယိုရှည်ကို စက္ကန့်ပိုင်းအတွင်း အပိုင်းလိုက် ဖြတ်တောက်ပါ",
                                        "Pick a finished video and cut it into parts in seconds",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }

                        item {
                            EmberGradientButton(
                                text = tr("Gallery မှ ရွေးမည်", "Choose from Gallery"),
                                icon = Icons.Rounded.VideoLibrary,
                                enabled = !uiState.isOpeningVideo,
                                onClick = {
                                    videoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                testTag = "episode_pick_video_button",
                            )
                        }

                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                EpisodeFeatureBadge(
                                    icon = Icons.Rounded.HighQuality,
                                    title = tr("အရည်အသွေးတူ", "Same quality"),
                                    subtitle = tr("ပြန်မဖော်ဘဲဖြတ်", "No re-encode"),
                                    modifier = Modifier.weight(1f),
                                )
                                EpisodeFeatureBadge(
                                    icon = Icons.Rounded.Bolt,
                                    title = tr("အရမ်းမြန်", "Very fast"),
                                    subtitle = tr("စက္ကန့်ပိုင်းအတွင်း", "Hours in seconds"),
                                    modifier = Modifier.weight(1f),
                                )
                                EpisodeFeatureBadge(
                                    icon = Icons.Rounded.Folder,
                                    title = tr("Gallery သိမ်း", "To Gallery"),
                                    subtitle = tr("အပိုင်းလိုက်သိမ်း", "Each part saved"),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        if (uiState.isOpeningVideo) {
                            item {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(
                                        color = EmberRed,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = tr("ဗီဒီယို ဖွင့်နေသည်...", "Opening video..."),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary,
                                    )
                                }
                            }
                        }

                        uiState.errorMessage?.let { err ->
                            item { ErrorBanner(message = err, onDismiss = onClearMessages) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeResultHeroCard(
    item: EpisodeOutputItem,
    onPlay: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(178.dp)
            .clip(shape)
            .background(CardSurface)
            .clickable(onClick = onPlay),
    ) {
        if (item.thumbnail != null) {
            Image(
                bitmap = item.thumbnail.asImageBitmap(),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.78f))
                    )
                ),
        )
        Surface(
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.65f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp),
        ) {
            Text(
                text = VideoMetadataHelper.formatDuration(item.endMs - item.startMs),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            )
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = String.format(java.util.Locale.US, "EPISODE %02d", item.partNumber),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFFF8A4C),
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = tr("အပိုင်း ${item.partNumber}", item.title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = "${VideoMetadataHelper.formatDuration(item.startMs)} – ${VideoMetadataHelper.formatDuration(item.endMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.8f),
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(EmberRed),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }
    }
}

@Composable
private fun EpisodeResultSmallCard(
    item: EpisodeOutputItem,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .height(106.dp)
            .clip(shape)
            .background(CardSurface)
            .clickable(onClick = onPlay),
    ) {
        if (item.thumbnail != null) {
            Image(
                bitmap = item.thumbnail.asImageBitmap(),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.1f), Color.Black.copy(alpha = 0.78f))
                    )
                ),
        )
        Surface(
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.65f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
        ) {
            Text(
                text = VideoMetadataHelper.formatDuration(item.endMs - item.startMs),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp),
        ) {
            Text(
                text = String.format(java.util.Locale.US, "EPISODE %02d", item.partNumber),
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFFF8A4C),
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = tr("အပိုင်း ${item.partNumber}", item.title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
