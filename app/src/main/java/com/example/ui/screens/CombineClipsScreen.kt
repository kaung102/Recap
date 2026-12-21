package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.VideoMetadataHelper
import com.example.ui.CombineClipsUiState
import com.example.ui.components.ActiveMediaProgressCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.FullWidthDarkActionButton
import com.example.ui.components.LiquidWaveProgressCard
import com.example.ui.components.NumberedStepIndicatorRow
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
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun CombineClipsScreen(
    uiState: CombineClipsUiState,
    onBack: () -> Unit,
    onRefreshStorage: () -> Unit,
    onAddClips: (List<Uri>) -> Unit,
    onUpdateOutputName: (String) -> Unit,
    onMoveClip: (fromIdx: Int, toIdx: Int) -> Unit,
    onRemoveClip: (Int) -> Unit,
    onCombineAndSave: () -> Unit,
    onCancelCombine: () -> Unit,
    onCombineMore: () -> Unit,
    onClearMessages: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { onRefreshStorage() }

    val multiVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        if (uris.isNotEmpty()) onAddClips(uris)
    }

    val totalDurationMs = uiState.clips.sumOf { it.durationMs.coerceAtLeast(0L) }
    val totalSizeBytes = uiState.clips.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }
    val doneResult = uiState.result

    fun playVideoUri(uri: Uri) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/mp4")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        }
    }

    fun shareVideoUri(uri: Uri) {
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "video/mp4"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share video"))
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            if (doneResult == null) {
                TopStudioBar(
                    title = tr("ဗီဒီယိုဆက်ရန်", "Combine Clips"),
                    onBack = {
                        if (uiState.isCombining) onCancelCombine()
                        onBack()
                    },
                    actions = {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = CardSurfaceElevated,
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.padding(end = 6.dp),
                        ) {
                            Text(
                                text = "${uiState.clips.size} / 30",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        if (!uiState.isCombining && uiState.clips.isNotEmpty() && uiState.clips.size < 30) {
                            Surface(
                                shape = CircleShape,
                                color = EmberRed,
                                onClick = {
                                    multiVideoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .size(48.dp)
                                    .testTag("combine_top_add_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = tr("ဗီဒီယို ထပ်ထည့်ရန်", "Add videos"),
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            when {
                doneResult != null -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianBg)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FullWidthDarkActionButton(
                            text = tr("+ ထပ်ဆက်မည်", "+ Combine more"),
                            onClick = onCombineMore,
                            modifier = Modifier.weight(1f),
                            testTag = "combine_more_button",
                        )
                        FullWidthDarkActionButton(
                            text = tr("ပင်မ", "Home"),
                            onClick = onBack,
                            modifier = Modifier.weight(1f),
                            testTag = "combine_home_button",
                        )
                    }
                }
                uiState.isCombining -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianBg)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = tr("ဗီဒီယို ဆက်နေချိန် အက်ပ်ကို ဖွင့်ထားပေးပါ", "Keep the app open while combining"),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(10.dp))
                        FullWidthDarkActionButton(
                            text = tr("ပယ်ဖျက်မည်", "Cancel"),
                            showStopIcon = true,
                            onClick = onCancelCombine,
                            testTag = "combine_cancel_button",
                        )
                    }
                }
                uiState.clips.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianBg)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        EmberGradientButton(
                            text = tr("+ Gallery မှ ရွေးမည်", "+ Pick from Gallery"),
                            icon = null,
                            enabled = !uiState.isReadingClips,
                            onClick = {
                                multiVideoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            testTag = "combine_pick_videos_button",
                        )
                    }
                }
                else -> {
                    Surface(
                        color = CardSurface,
                        border = BorderStroke(1.dp, SubtleBorder),
                        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                SummaryMetricColumn(
                                    value = VideoMetadataHelper.formatDuration(totalDurationMs),
                                    label = tr("စုစုပေါင်းအချိန်", "Length"),
                                )
                                SummaryMetricColumn(
                                    value = VideoMetadataHelper.formatFileSize(totalSizeBytes),
                                    label = tr("ဖိုင်ဆိုက်", "Size"),
                                )
                                SummaryMetricColumn(
                                    value = VideoMetadataHelper.formatFileSize(uiState.availableStorageBytes),
                                    label = tr("လွတ်နေသေး", "Free"),
                                    valueColor = SuccessGreen,
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = tr("ဗီဒီယို အမည် (မထည့်လည်းရသည်)", "Video name (optional)"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                )
                                OutlinedTextField(
                                    value = uiState.outputName,
                                    onValueChange = onUpdateOutputName,
                                    placeholder = { Text("Recap_01", color = TextMuted) },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Edit, contentDescription = null, tint = Color(0xFFFF7A3D), modifier = Modifier.size(18.dp))
                                    },
                                    suffix = { Text(".mp4", color = TextSecondary, style = MaterialTheme.typography.labelMedium) },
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
                                        .testTag("combine_output_name_input"),
                                )
                            }
                            EmberGradientButton(
                                text = if (uiState.isReadingClips) {
                                    tr("ဗီဒီယိုများ ဖတ်နေသည်...", "Reading videos...")
                                } else {
                                    tr("ကလစ် ${uiState.clips.size} ခု ဆက်မည်", "Combine ${uiState.clips.size} clips")
                                },
                                enabled = uiState.clips.size >= 2 && !uiState.isReadingClips,
                                onClick = onCombineAndSave,
                                testTag = "combine_export_button",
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
            when {
                // ── State 4: Saved to Gallery Done Screen ──
                doneResult != null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 560.dp)
                            .padding(horizontal = 20.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(116.dp)
                                .clip(CircleShape)
                                .background(EmberRed.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(CircleShape)
                                    .background(Brush.verticalGradient(listOf(Color(0xFFFF6D38), EmberDeep))),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(48.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(22.dp))
                        Text(
                            text = tr("Gallery တွင် သိမ်းပြီးပါပြီ", "Saved to Gallery"),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0xFF2B2118),
                            border = BorderStroke(1.dp, Color(0xFF785124)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.Timer, contentDescription = null, tint = Color(0xFFFFB74D), modifier = Modifier.size(16.dp))
                                Text(
                                    text = tr("${doneResult.tookSeconds} စက္ကန့်အတွင်း ပြီးစီး", "Done in ${doneResult.tookSeconds} s"),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color(0xFFFFCC80),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        Spacer(Modifier.height(22.dp))
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = CardSurface,
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 72.dp, height = 46.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(CardSurfaceElevated),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (doneResult.thumbnail != null) {
                                        Image(
                                            bitmap = doneResult.thumbnail.asImageBitmap(),
                                            contentDescription = doneResult.fileName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Movie, contentDescription = null, tint = EmberRed)
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = doneResult.fileName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "Movies/RecapStudio",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            StatTileCard(
                                value = "${doneResult.clipCount}",
                                label = tr("ကလစ်", "Clips"),
                                modifier = Modifier.weight(1f),
                            )
                            StatTileCard(
                                value = VideoMetadataHelper.formatDuration(doneResult.totalDurationMs),
                                label = tr("ကြာချိန်", "Length"),
                                modifier = Modifier.weight(1f),
                            )
                            StatTileCard(
                                value = VideoMetadataHelper.formatFileSize(doneResult.sizeBytes),
                                label = tr("ဖိုင်ဆိုက်", "Size"),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            EmberGradientButton(
                                text = tr("ဖွင့်ကြည့်", "Play"),
                                icon = Icons.Rounded.PlayArrow,
                                onClick = { playVideoUri(doneResult.uri) },
                                modifier = Modifier.weight(1f),
                                testTag = "combine_play_result_button",
                            )
                            FullWidthDarkActionButton(
                                text = tr("မျှဝေ", "Share"),
                                onClick = { shareVideoUri(doneResult.uri) },
                                modifier = Modifier.weight(1f),
                                testTag = "combine_share_result_button",
                            )
                        }
                    }
                }

                // ── State 3: Live Combining Wave Progress ──
                uiState.isCombining -> {
                    val prog = uiState.transferProgress
                    val activeThumb = uiState.clips.getOrNull((prog.activeIndex - 1).coerceIn(0, (uiState.clips.size - 1).coerceAtLeast(0)))?.previewThumbnail
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 560.dp)
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        StatusDotHeader(tr("ဗီဒီယို ဆက်နေသည်", "Combining"))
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
                            thumbnail = activeThumb?.asImageBitmap(),
                            title = tr(
                                "ကလစ် ${prog.activeIndex} / ${prog.totalItems}",
                                prog.activeLabel.ifBlank { "Clip ${prog.activeIndex} of ${prog.totalItems}" },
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

                // ── State 1: Empty Landing Hero ──
                uiState.clips.isEmpty() -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        item {
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(150.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 112.dp, height = 82.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(Brush.linearGradient(listOf(Color(0xFFDD4B39), Color(0xFFFF6E40)))),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(width = 112.dp, height = 82.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(Brush.linearGradient(listOf(Color(0xFFF57C00), Color(0xFFFFB74D)))),
                                    )
                                }
                            }
                        }
                        item {
                            Text(
                                text = tr("ဗီဒီယိုများကို တစ်ခုတည်း ဆက်ပါ", "Join videos into one"),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = TextPrimary,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = tr("အရည်အသွေးတူ • ပြန်မဖော်ဘဲ အမြန်ဆက်", "Same quality · no re-render"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CombineStepChip("1", tr("ဗီဒီယို ရွေး", "Pick videos"), Modifier.weight(1f))
                                CombineStepChip("2", tr("အစီအစဉ်စီ", "Set order"), Modifier.weight(1f))
                                CombineStepChip("3", tr("သိမ်းမည်", "Save"), Modifier.weight(1f))
                            }
                        }
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CombineFeatureTile(Icons.Rounded.Bolt, tr("အရမ်းမြန်", "Fast"), tr("ပြန်မဖော်ပါ", "No re-render"), Modifier.weight(1f))
                                    CombineFeatureTile(Icons.Rounded.VideoLibrary, tr("ကလစ် ၃၀", "30 clips"), tr("၁၀ နာရီအထိ", "Up to 10 hours"), Modifier.weight(1f))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CombineFeatureTile(Icons.Rounded.Crop, tr("အရွယ်အစားတူ", "Same size"), tr("ဥပမာ 9:16 တူ", "e.g. all 9:16"), Modifier.weight(1f))
                                    CombineFeatureTile(Icons.Rounded.Folder, tr("Gallery သို့", "To Gallery"), "Movies/RecapStudio", Modifier.weight(1f))
                                }
                            }
                        }
                        if (uiState.isReadingClips) {
                            item {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CircularProgressIndicator(color = EmberRed, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                    Text(tr("ဗီဒီယိုများ ဖတ်နေသည်...", "Reading videos..."), color = TextSecondary)
                                }
                            }
                        }
                        uiState.errorMessage?.let { err ->
                            item { ErrorBanner(message = err, onDismiss = onClearMessages) }
                        }
                    }
                }

                // ── State 2: Ordered Clip Queue ──
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 620.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (uiState.isReadingClips) {
                            item {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(bottom = 4.dp),
                                ) {
                                    CircularProgressIndicator(color = EmberRed, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = tr("ဗီဒီယို အချက်အလက် ဖတ်နေသည်...", "Reading videos..."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                }
                            }
                        }
                        itemsIndexed(uiState.clips, key = { idx, item -> "${item.uri}_$idx" }) { idx, clip ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = CardSurface,
                                border = BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextSecondary,
                                        modifier = Modifier.width(20.dp),
                                        textAlign = TextAlign.Center,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(width = 62.dp, height = 40.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(CardSurfaceElevated),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (clip.previewThumbnail != null) {
                                            Image(
                                                bitmap = clip.previewThumbnail.asImageBitmap(),
                                                contentDescription = clip.displayName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Icon(Icons.Rounded.Movie, contentDescription = null, tint = EmberRed, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${clip.displayName}.${clip.extension.lowercase()}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${VideoMetadataHelper.formatDuration(clip.durationMs)} • ${VideoMetadataHelper.formatFileSize(clip.fileSizeBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                        )
                                    }
                                    IconButton(
                                        onClick = { if (idx > 0) onMoveClip(idx, idx - 1) },
                                        enabled = idx > 0,
                                    ) {
                                        Icon(
                                            Icons.Rounded.ArrowUpward,
                                            contentDescription = tr("အပေါ်ရွှေ့", "Move up"),
                                            tint = if (idx > 0) TextPrimary else TextMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = { if (idx < uiState.clips.lastIndex) onMoveClip(idx, idx + 1) },
                                        enabled = idx < uiState.clips.lastIndex,
                                    ) {
                                        Icon(
                                            Icons.Rounded.ArrowDownward,
                                            contentDescription = tr("အောက်ရွှေ့", "Move down"),
                                            tint = if (idx < uiState.clips.lastIndex) TextPrimary else TextMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(onClick = { onRemoveClip(idx) }) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = tr("ဖယ်ရှား", "Remove"),
                                            tint = TextMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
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
private fun SummaryMetricColumn(
    value: String,
    label: String,
    valueColor: Color = TextPrimary,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = valueColor,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
        )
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
        shape = RoundedCornerShape(14.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, SubtleBorder),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(EmberRed),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = num, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CombineFeatureTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, SubtleBorder),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(EmberRed.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = Color(0xFFFF7A3D), modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
