package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.BlurBoxSpec
import com.example.media.ManualEditorMath
import com.example.media.RenderStudioConfig
import com.example.ui.ManualEditorUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.RenderPreviewPlayer
import com.example.ui.components.RenderStudioTab
import com.example.ui.components.RenderToolPanelContent
import com.example.ui.components.WatermarksBottomSheet
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.DEFAULT_SUBTITLE_FONT_SIZE_PX
import com.example.ui.theme.DEFAULT_SUBTITLE_SHOW_BACKDROP
import com.example.ui.theme.EmberDeep
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import kotlin.math.roundToInt

@Composable
fun ManualEditorScreen(
    uiState: ManualEditorUiState,
    onBack: () -> Unit,
    onPickVideo: (Uri) -> Unit,
    onUpdateStudioConfig: (RenderStudioConfig) -> Unit,
    onAddOverlayPhotoUri: (Uri, Boolean) -> Unit,
    onPickBgmUri: (Uri) -> Unit,
    onClearBgm: () -> Unit,
    onUpdateBgmVolume: (Float) -> Unit,
    onUpdateOriginalAudioVolume: (Float) -> Unit,
    onSelectTargetHeight: (Int) -> Unit,
    onMarkCutStart: (Long) -> Unit,
    onCancelPendingCut: () -> Unit,
    onMarkCutEndAndAdd: (Long) -> Unit,
    onQuickCutRange: (Long, Long) -> Unit,
    onRemoveCutRange: (String) -> Unit,
    onUndoLastCut: () -> Unit,
    onClearAllCuts: () -> Unit,
    onExportVideo: () -> Unit,
    onCancelExport: () -> Unit,
    onEditAgain: () -> Unit,
    onResetNewVideo: () -> Unit,
    onClearMessages: () -> Unit,
) {
    val context = LocalContext.current

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) onPickVideo(uri)
    }

    var activeTab by remember { mutableStateOf(RenderStudioTab.RATIO) }
    var selectedPhotoId by remember { mutableStateOf<String?>(null) }
    var selectedTextId by remember { mutableStateOf<String?>(null) }
    var selectedBlurBoxId by remember { mutableStateOf<String?>(uiState.studioConfig.blurBox.id) }
    var isPreviewExpanded by remember { mutableStateOf(false) }
    var showWatermarksSheet by remember { mutableStateOf(false) }
    var trimCursorMs by remember(uiState.sourceVideoPath) { mutableLongStateOf(0L) }

    val studioConfig = uiState.studioConfig
    val keptSegments = uiState.keptSegments

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("manual_editor_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = tr("နောက်သို့", "Back"),
                        tint = TextPrimary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("ကိုယ်တိုင်တည်းဖြတ်မည်", "Manual Video Editor"),
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = tr(
                            "Render features အပြည့် + မလိုတဲ့အပိုင်း ဖြတ် + MP4 ထုတ်",
                            "Full Render tools + cut unwanted parts + export MP4",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (uiState.hasVideo && !uiState.isExporting) {
                    IconButton(
                        onClick = {
                            videoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        modifier = Modifier.testTag("manual_editor_change_video_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = tr("ဗီဒီယို ပြောင်းရွေးရန်", "Change video"),
                            tint = EmberRed,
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
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.errorMessage != null) {
                    item {
                        ErrorBanner(
                            message = uiState.errorMessage,
                            onDismiss = onClearMessages,
                        )
                    }
                }

                if (uiState.infoMessage != null && !uiState.isExporting) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SuccessGreenBg,
                            border = BorderStroke(1.dp, SuccessGreenBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
                                Text(
                                    text = uiState.infoMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SuccessGreen,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = onClearMessages,
                                    modifier = Modifier.testTag("manual_editor_dismiss_info"),
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = tr("ပိတ်ရန်", "Dismiss"), tint = SuccessGreen, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                // Loading Source
                if (uiState.isLoadingSource) {
                    item {
                        DarkStudioCard {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(vertical = 12.dp),
                            ) {
                                CircularProgressIndicator(color = EmberRed, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                                Text(
                                    text = tr("ဗီဒီယို ဖတ်နေပါသည်...", "Loading video..."),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TextPrimary,
                                )
                            }
                        }
                    }
                }

                // Empty State — Pick a video using zero-permission Photo Picker
                if (!uiState.hasVideo && !uiState.isLoadingSource) {
                    item {
                        DarkStudioCard(
                            containerColor = CardSurfaceElevated,
                            borderColor = EmberRed.copy(alpha = 0.35f),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(Brush.linearGradient(listOf(EmberRed, EmberDeep))),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MovieCreation,
                                        contentDescription = null,
                                        tint = TextPrimary,
                                        modifier = Modifier.size(32.dp),
                                    )
                                }
                                Text(
                                    text = tr("ဗီဒီယို တစ်ခု ရွေးချယ်ပါ", "Select a Video to Edit"),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = tr(
                                        "အချိုးပြောင်း · Blur Box ၃ ခု · စာ/ပုံ Overlay · Mirror · Look filter · တေးဂီတ BGM · မလိုတဲ့အပိုင်းဖြတ် ပြီး MP4 တန်းထုတ်နိုင်ပါသည်။",
                                        "Apply Ratio, up to 3 Blur Boxes, Text/Photo Overlays, Mirror, Filters, Music, cut out unwanted parts, and export MP4.",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(4.dp))
                                EmberGradientButton(
                                    text = tr("Gallery မှ ဗီဒီယို ရွေးရန်", "Pick Video from Gallery"),
                                    icon = Icons.Rounded.VideoLibrary,
                                    onClick = {
                                        videoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    testTag = "manual_editor_pick_video_button",
                                )
                            }
                        }
                    }
                }

                // Loaded Editor Workspace
                if (uiState.hasVideo) {
                    // Export Done Card
                    if (uiState.exportResult != null) {
                        val res = uiState.exportResult
                        item {
                            DarkStudioCard(
                                containerColor = SuccessGreenBg,
                                borderColor = SuccessGreenBorder,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = SuccessGreen,
                                        modifier = Modifier.size(28.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = tr("MP4 ထုတ်ပြီးပါပြီ!", "Edited MP4 Saved!"),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimary,
                                        )
                                        val sizeMb = String.format(java.util.Locale.US, "%.1f MB", res.sizeBytes / (1024f * 1024f))
                                        Text(
                                            text = "Movies/RecapStudio/${res.fileName} · ${ManualEditorMath.formatTimeMs(res.durationMs)} · $sizeMb · ${res.tookSeconds}s",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SuccessGreen,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(res.uri, "video/mp4")
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(intent)
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SuccessGreenBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("manual_editor_play_output"),
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(tr("ကြည့်ရန်", "Play"), color = TextPrimary)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "video/mp4"
                                                    putExtra(Intent.EXTRA_STREAM, res.uri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(intent, "Share MP4"))
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SubtleBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("manual_editor_share_output"),
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(tr("မျှဝေရန်", "Share"), color = TextPrimary)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = onEditAgain,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SubtleBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("manual_editor_edit_again"),
                                    ) {
                                        Icon(Icons.Rounded.Edit, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(tr("ပြန်ပြင်မည်", "Edit Again"), color = TextPrimary)
                                    }
                                    OutlinedButton(
                                        onClick = onResetNewVideo,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SubtleBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("manual_editor_new_video"),
                                    ) {
                                        Text(tr("ဗီဒီယိုအသစ်", "New Video"), color = TextPrimary)
                                    }
                                }
                            }
                        }
                    }

                    // Live Interactive Preview (full drag/resize for Photo, Text, and up to 3 Blur Boxes)
                    item {
                        RenderPreviewPlayer(
                            videoPath = uiState.sourceVideoPath,
                            thumbnailPath = uiState.sourceThumbnailPath,
                            sourceWidth = uiState.sourceWidth,
                            sourceHeight = uiState.sourceHeight,
                            durationMs = uiState.sourceDurationMs,
                            config = studioConfig,
                            burnSubtitles = false,
                            subtitleFontSizePx = DEFAULT_SUBTITLE_FONT_SIZE_PX,
                            subtitleShowBackdrop = DEFAULT_SUBTITLE_SHOW_BACKDROP,
                            previewSubtitleText = "",
                            selectedPhotoId = selectedPhotoId,
                            selectedTextId = selectedTextId,
                            onSelectPhoto = { id ->
                                selectedPhotoId = id
                                if (id != null) {
                                    selectedTextId = null
                                    selectedBlurBoxId = null
                                }
                            },
                            onSelectText = { id ->
                                selectedTextId = id
                                if (id != null) {
                                    selectedPhotoId = null
                                    selectedBlurBoxId = null
                                }
                            },
                            onMovePhoto = { id, cx, cy ->
                                onUpdateStudioConfig(
                                    studioConfig.copy(
                                        photoOverlays = studioConfig.photoOverlays.map {
                                            if (it.id == id) it.copy(centerX = cx, centerY = cy) else it
                                        }
                                    )
                                )
                            },
                            onMoveText = { id, cx, cy ->
                                onUpdateStudioConfig(
                                    studioConfig.copy(
                                        textOverlays = studioConfig.textOverlays.map {
                                            if (it.id == id) it.copy(centerX = cx, centerY = cy) else it
                                        }
                                    )
                                )
                            },
                            onUpdateBlurBox = { left, top, w, h ->
                                val snapped = BlurBoxSpec.snapEdges(left, top, w, h)
                                onUpdateStudioConfig(
                                    studioConfig.copy(
                                        blurBox = studioConfig.blurBox.copy(
                                            left = snapped[0],
                                            top = snapped[1],
                                            width = snapped[2],
                                            height = snapped[3],
                                        )
                                    )
                                )
                            },
                            selectedBlurBoxId = selectedBlurBoxId,
                            onSelectBlurBox = { id ->
                                selectedBlurBoxId = id
                                if (id != null) {
                                    selectedPhotoId = null
                                    selectedTextId = null
                                }
                            },
                            onUpdateBlurBoxById = { id, left, top, w, h ->
                                val snapped = BlurBoxSpec.snapEdges(left, top, w, h)
                                onUpdateStudioConfig(
                                    studioConfig.updateBlurBoxById(id) { box ->
                                        box.copy(
                                            left = snapped[0],
                                            top = snapped[1],
                                            width = snapped[2],
                                            height = snapped[3],
                                        )
                                    }
                                )
                            },
                            isExpanded = isPreviewExpanded,
                            onToggleExpand = { isPreviewExpanded = !isPreviewExpanded },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    // Trim / Cut Unwanted Sections Card
                    item {
                        DarkStudioCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = EmberRed, modifier = Modifier.size(20.dp))
                                    Text(
                                        text = tr("မလိုတဲ့အပိုင်း ဖြတ်ရန်", "Cut Unwanted Parts"),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = SuccessGreenBg,
                                    border = BorderStroke(1.dp, SuccessGreenBorder),
                                ) {
                                    Text(
                                        text = tr(
                                            "ကျန်: ${ManualEditorMath.formatTimeMs(uiState.keptDurationMs)} (${keptSegments.size} ပိုင်း)",
                                            "Keep: ${ManualEditorMath.formatTimeMs(uiState.keptDurationMs)} (${keptSegments.size})",
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SuccessGreen,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            // Visual timeline bar (Green = Kept, Red = Cut, Amber = Pending Start / Cursor)
                            val totalMs = uiState.sourceDurationMs.coerceAtLeast(1L)
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CardSurfaceElevated),
                            ) {
                                val w = size.width
                                val h = size.height
                                keptSegments.forEach { (s, e) ->
                                    val x1 = (s.toFloat() / totalMs) * w
                                    val x2 = (e.toFloat() / totalMs) * w
                                    drawRect(
                                        color = SuccessGreen.copy(alpha = 0.72f),
                                        topLeft = Offset(x1, 0f),
                                        size = Size((x2 - x1).coerceAtLeast(2f), h),
                                    )
                                }
                                uiState.cutRanges.forEach { cut ->
                                    val x1 = (cut.startMs.toFloat() / totalMs) * w
                                    val x2 = (cut.endMs.toFloat() / totalMs) * w
                                    drawRect(
                                        color = ErrorCrimson.copy(alpha = 0.85f),
                                        topLeft = Offset(x1, 0f),
                                        size = Size((x2 - x1).coerceAtLeast(2f), h),
                                    )
                                }
                                uiState.pendingCutStartMs?.let { p ->
                                    val px = (p.toFloat() / totalMs) * w
                                    val cx = (trimCursorMs.toFloat() / totalMs) * w
                                    val startX = minOf(px, cx)
                                    val endX = maxOf(px, cx)
                                    drawRect(
                                        color = WarningAmber.copy(alpha = 0.55f),
                                        topLeft = Offset(startX, 0f),
                                        size = Size((endX - startX).coerceAtLeast(3f), h),
                                    )
                                }
                                val cursorX = (trimCursorMs.toFloat() / totalMs) * w
                                drawLine(
                                    color = Color.White,
                                    start = Offset(cursorX, 0f),
                                    end = Offset(cursorX, h),
                                    strokeWidth = 4f,
                                )
                            }

                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = tr(
                                        "လက်ရှိ: ${ManualEditorMath.formatTimeMs(trimCursorMs)}",
                                        "Cursor: ${ManualEditorMath.formatTimeMs(trimCursorMs)}",
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = tr(
                                        "စုစုပေါင်း: ${ManualEditorMath.formatTimeMs(uiState.sourceDurationMs)}",
                                        "Total: ${ManualEditorMath.formatTimeMs(uiState.sourceDurationMs)}",
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                )
                            }

                            Slider(
                                value = trimCursorMs.toFloat(),
                                onValueChange = { trimCursorMs = it.toLong().coerceIn(0L, uiState.sourceDurationMs) },
                                valueRange = 0f..uiState.sourceDurationMs.coerceAtLeast(1L).toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = EmberRed,
                                    activeTrackColor = EmberRed,
                                    inactiveTrackColor = SubtleBorder,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("manual_editor_trim_slider"),
                            )

                            // Mark Start / Cut End buttons
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (uiState.pendingCutStartMs == null) {
                                    OutlinedButton(
                                        onClick = { onMarkCutStart(trimCursorMs) },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.7f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("manual_editor_mark_start"),
                                    ) {
                                        Text(
                                            tr("ဖြတ်စမှတ် (${ManualEditorMath.formatTimeMs(trimCursorMs)})", "Mark Start"),
                                            color = WarningAmber,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val start = trimCursorMs
                                            val end = (trimCursorMs + 10_000L).coerceAtMost(uiState.sourceDurationMs)
                                            onQuickCutRange(start, end)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SubtleBorder),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("manual_editor_quick_cut_10s"),
                                    ) {
                                        Text("-10s", color = TextPrimary)
                                    }
                                } else {
                                    val pStart = uiState.pendingCutStartMs
                                    EmberGradientButton(
                                        text = tr(
                                            "ဖြတ်မည် (${ManualEditorMath.formatTimeMs(minOf(pStart, trimCursorMs))} → ${ManualEditorMath.formatTimeMs(maxOf(pStart, trimCursorMs))})",
                                            "Cut Out Range",
                                        ),
                                        icon = Icons.Rounded.ContentCut,
                                        onClick = { onMarkCutEndAndAdd(trimCursorMs) },
                                        modifier = Modifier.weight(1f),
                                        testTag = "manual_editor_mark_end_cut",
                                    )
                                    OutlinedButton(
                                        onClick = onCancelPendingCut,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SubtleBorder),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("manual_editor_cancel_mark"),
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = tr("ပယ်ဖျက်", "Cancel"), tint = TextSecondary)
                                    }
                                }
                            }

                            // Cut list with undo & individual remove/restore
                            if (uiState.cutRanges.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = tr(
                                            "ဖြတ်ထုတ်ထားသော အပိုင်း (${uiState.cutRanges.size})",
                                            "Removed Sections (${uiState.cutRanges.size})",
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ErrorCrimson,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        IconButton(
                                            onClick = onUndoLastCut,
                                            modifier = Modifier.testTag("manual_editor_undo_cut"),
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = tr("နောက်ပြန်ဆုတ်", "Undo"), tint = TextPrimary)
                                        }
                                        IconButton(
                                            onClick = onClearAllCuts,
                                            modifier = Modifier.testTag("manual_editor_clear_cuts"),
                                        ) {
                                            Icon(Icons.Rounded.Delete, contentDescription = tr("အားလုံးပြန်ထား", "Restore all"), tint = TextSecondary)
                                        }
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    uiState.cutRanges.sortedBy { it.startMs }.forEach { cut ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = CardSurface,
                                            border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.4f)),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "${ManualEditorMath.formatTimeMs(cut.startMs)} → ${ManualEditorMath.formatTimeMs(cut.endMs)}",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = TextPrimary,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Text(
                                                    text = "-${ManualEditorMath.formatTimeMs(cut.durationMs)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = ErrorCrimson,
                                                )
                                                IconButton(
                                                    onClick = { onRemoveCutRange(cut.id) },
                                                    modifier = Modifier.testTag("manual_editor_restore_${cut.id}"),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = tr("ပြန်ထည့်ရန်", "Restore segment"),
                                                        tint = TextSecondary,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Render Studio Tool Tabs Strip (ALL tools: Ratio, Size, Move, Zoom, Fill, Mirror, Look, Overlay, Music, Extras/Blur Boxes/Watermarks)
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RenderStudioTab.entries.forEach { tab ->
                                val selected = activeTab == tab
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) EmberSoft else CardSurface,
                                    border = BorderStroke(1.dp, if (selected) EmberRed else SubtleBorder),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { activeTab = tab }
                                        .testTag("manual_editor_tab_${tab.name.lowercase()}"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = null,
                                            tint = if (selected) EmberRed else TextSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = tr(tab.label, tab.enLabel),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (selected) TextPrimary else TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Active Render Studio Tool Panel
                    item {
                        RenderToolPanelContent(
                            activeTab = activeTab,
                            config = studioConfig,
                            thumbnailPath = uiState.sourceThumbnailPath,
                            burnSubtitles = false,
                            subtitleFontSizePx = DEFAULT_SUBTITLE_FONT_SIZE_PX,
                            subtitleShowBackdrop = DEFAULT_SUBTITLE_SHOW_BACKDROP,
                            bgmPath = uiState.bgmAudioPath,
                            bgmName = uiState.bgmName,
                            bgmVolume = uiState.bgmVolume,
                            selectedPhotoId = selectedPhotoId,
                            selectedTextId = selectedTextId,
                            onUpdateConfig = onUpdateStudioConfig,
                            onToggleBurnSubtitles = {},
                            onUpdateSubtitleFontSize = {},
                            onToggleSubtitleBackdrop = {},
                            onPickOverlayPhoto = { uri -> onAddOverlayPhotoUri(uri, false) },
                            onSelectPhoto = { selectedPhotoId = it },
                            onSelectText = { selectedTextId = it },
                            onPickBgm = onPickBgmUri,
                            onClearBgm = onClearBgm,
                            onUpdateBgmVolume = onUpdateBgmVolume,
                            onOpenWatermarksSheet = { showWatermarksSheet = true },
                            selectedBlurBoxId = selectedBlurBoxId,
                            onSelectBlurBox = { selectedBlurBoxId = it },
                        )
                    }

                    // Audio, Quality & Export Card
                    item {
                        DarkStudioCard {
                            if (uiState.sourceHasAudio) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = EmberRed, modifier = Modifier.size(18.dp))
                                        Text(
                                            text = tr("မူရင်းအသံ အတိုးအကျယ်", "Original Audio"),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = TextPrimary,
                                        )
                                    }
                                    Text(
                                        text = "${(uiState.originalAudioVolume * 100).roundToInt()}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = EmberRed,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Slider(
                                    value = uiState.originalAudioVolume,
                                    onValueChange = onUpdateOriginalAudioVolume,
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = EmberRed,
                                        activeTrackColor = EmberRed,
                                        inactiveTrackColor = SubtleBorder,
                                    ),
                                    modifier = Modifier.testTag("manual_editor_orig_audio_slider"),
                                )
                                Spacer(Modifier.height(6.dp))
                            }

                            Text(
                                text = tr("အရည်အသွေး (Quality)", "Export Quality"),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(480 to "480p Fast", 720 to "720p HD", 1080 to "1080p Full").forEach { (h, label) ->
                                    val selected = uiState.targetHeight == h
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) EmberSoft else CardSurface,
                                        border = BorderStroke(1.dp, if (selected) EmberRed else SubtleBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onSelectTargetHeight(h) }
                                            .testTag("manual_editor_quality_$h"),
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                color = if (selected) TextPrimary else TextSecondary,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            if (uiState.isExporting) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = uiState.exportStatus.ifBlank { tr("MP4 ထုတ်နေပါသည်...", "Exporting MP4...") },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "${uiState.exportPercent}%",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = EmberRed,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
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
                                        .testTag("manual_editor_cancel_export"),
                                ) {
                                    Text(tr("ရပ်နားရန်", "Cancel Export"), color = TextPrimary)
                                }
                            } else {
                                EmberGradientButton(
                                    text = tr(
                                        "MP4 ထုတ်မည် (${ManualEditorMath.formatTimeMs(uiState.keptDurationMs)})",
                                        "Export MP4 (${ManualEditorMath.formatTimeMs(uiState.keptDurationMs)})",
                                    ),
                                    icon = Icons.Rounded.MovieCreation,
                                    enabled = keptSegments.isNotEmpty(),
                                    onClick = onExportVideo,
                                    testTag = "manual_editor_export_button",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showWatermarksSheet) {
        WatermarksBottomSheet(
            config = studioConfig,
            onUpdateConfig = onUpdateStudioConfig,
            onAddOverlayPhotoUri = { uri -> onAddOverlayPhotoUri(uri, false) },
            onReplaceLogoUri = { uri -> onAddOverlayPhotoUri(uri, true) },
            onDismiss = { showWatermarksSheet = false },
        )
    }
}
