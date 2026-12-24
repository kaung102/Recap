package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.ThumbnailGenre
import com.example.data.remote.ThumbnailTextPosition
import com.example.media.ThumbnailPosterStyle
import com.example.media.VideoMetadataHelper
import com.example.ui.ThumbnailMakerUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.ErrorBanner
import com.example.ui.components.GenreSelectionGrid
import com.example.ui.components.ResultPosterCard
import com.example.ui.components.SegmentedToggle
import com.example.ui.components.SuggestedTitlesCard
import com.example.ui.components.TopStudioBar
import com.example.ui.components.VideoAnalysisSummaryCard
import com.example.ui.components.YouTubeMetadataCard
import com.example.ui.components.YouTubePreviewCard
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberDeep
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
fun ThumbnailMakerScreen(
    uiState: ThumbnailMakerUiState,
    onBack: () -> Unit,
    onPickVideo: (Uri) -> Unit,
    onAddImages: (List<Uri>) -> Unit,
    onAddCurrentFrame: () -> Unit,
    onAutoExtract4Frames: () -> Unit = {},
    onSelectCandidateFrame: (Int) -> Unit = {},
    onRemoveRefAt: (Int) -> Unit,
    onSeekVideoFrame: (Long) -> Unit,
    onSelectGenre: (ThumbnailGenre) -> Unit,
    onSelectPosterStyle: (ThumbnailPosterStyle) -> Unit = {},
    onSelectPosition: (ThumbnailTextPosition) -> Unit,
    onSelectTitle: (String) -> Unit,
    onUpdateBottomHook: (String) -> Unit = {},
    onUpdateStorySummary: (String) -> Unit = {},
    onUpdateStatusPanelText: (String) -> Unit = {},
    onUpdateRewardPanelText: (String) -> Unit = {},
    onToggleSystemPanels: (Boolean) -> Unit = {},
    onToggleSystemHudRing: (Boolean) -> Unit = {},
    onUpdateCustomPosterPrompt: (String) -> Unit = {},
    onPickStyleReference: (Uri) -> Unit = {},
    onClearStyleReference: () -> Unit = {},
    onRefreshLivePreview: (
        headline: String,
        bottomHookText: String,
        badgeText: String,
        channelName: String,
        accentColorArgb: Int,
        showScrim: Boolean,
        sizeTier: Int,
        position: ThumbnailTextPosition,
        style: ThumbnailPosterStyle,
    ) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
    onRunVideoWorkflow: () -> Unit = {},
    onGenerateAll: () -> Unit,
    onRegeneratePoster: () -> Unit,
    onUseOriginalFrame: () -> Unit = {},
    onRegenerateMetadata: () -> Unit,
    onBurnBurmeseAndSave: (
        headline: String,
        bottomHookText: String,
        badgeText: String,
        channelName: String,
        accentColorArgb: Int,
        showScrim: Boolean,
        sizeTier: Int,
        position: ThumbnailTextPosition,
        style: ThumbnailPosterStyle,
    ) -> Unit,
    onClearMessages: () -> Unit,
) {
    var headline by remember { mutableStateOf(uiState.selectedTitle) }
    var bottomHookText by remember { mutableStateOf(uiState.bottomHookText) }
    var badgeText by remember { mutableStateOf("Season 1-2") }
    var channelName by remember { mutableStateOf("") }
    var showScrim by remember { mutableStateOf(true) }
    var accentIndex by remember { mutableIntStateOf(0) }
    var sizeTier by remember { mutableIntStateOf(1) }
    var showAdvancedStyle by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.selectedTitle) {
        if (uiState.selectedTitle.isNotBlank() && uiState.selectedTitle != headline) {
            headline = uiState.selectedTitle
        }
    }
    LaunchedEffect(uiState.bottomHookText) {
        if (uiState.bottomHookText.isNotBlank() && uiState.bottomHookText != bottomHookText) {
            bottomHookText = uiState.bottomHookText
        }
    }

    val accentColors = remember {
        listOf(
            EmberRed,
            Color(0xFFFBBF24),
            Color(0xFF22D3EE),
            Color(0xFFF4F4F6),
        )
    }
    val selectedAccent = accentColors[accentIndex]

    // Auto-render live Donghua System / Epic Donghua / Classic preview
    LaunchedEffect(
        uiState.generatedPosterBitmap,
        headline,
        bottomHookText,
        badgeText,
        channelName,
        accentIndex,
        showScrim,
        sizeTier,
        uiState.textPosition,
        uiState.posterStyle,
        uiState.statusPanelText,
        uiState.rewardPanelText,
        uiState.showSystemPanels,
        uiState.showSystemHudRing,
    ) {
        if (uiState.generatedPosterBitmap != null) {
            onRefreshLivePreview(
                headline,
                bottomHookText,
                badgeText,
                channelName,
                selectedAccent.toArgb(),
                showScrim,
                sizeTier,
                uiState.textPosition,
                uiState.posterStyle,
            )
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickVideo(uri)
    }

    val multiImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 4)
    ) { uris ->
        if (uris.isNotEmpty()) onAddImages(uris)
    }

    val styleRefPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickStyleReference(uri)
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = "AI Thumbnail Maker",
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
                // Step 1: Reference Photos & Video Frame Scrubber
                item {
                    DarkStudioCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = EmberRed.copy(alpha = 0.2f),
                                border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.5f)),
                            ) {
                                Text(
                                    text = "အဆင့် (၁)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = EmberRed,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                            Text(
                                text = "ပုံများ (သို့) Video Frame ရွေးပါ",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Video ဖိုင်တိုက်ရိုက်ထည့်ပြီး Frame များကို AI နဲ့ ခွဲခြမ်းကာ 1536×864 Donghua System Thumbnail ဖန်တီးနိုင်သလို ပုံ ၄ ပုံအထိလည်း ထည့်နိုင်ပါတယ်",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    multiImagePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("thumb_pick_images_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = CardSurfaceElevated,
                                    contentColor = TextPrimary,
                                ),
                            ) {
                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Photos")
                            }
                            OutlinedButton(
                                onClick = {
                                    videoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("thumb_pick_video_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = CardSurfaceElevated,
                                    contentColor = TextPrimary,
                                ),
                            ) {
                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Video ထည့်မည်")
                            }
                        }

                        if (uiState.isVideoSource && uiState.sourceDurationMs > 0L) {
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Frame Timestamp", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                                Text(
                                    text = "${VideoMetadataHelper.formatDuration(uiState.currentPositionMs)} / ${VideoMetadataHelper.formatDuration(uiState.sourceDurationMs)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = EmberRed,
                                )
                            }
                            Slider(
                                value = uiState.currentPositionMs.toFloat(),
                                onValueChange = { pos -> onSeekVideoFrame(pos.toLong()) },
                                valueRange = 0f..uiState.sourceDurationMs.toFloat().coerceAtLeast(1000f),
                                colors = SliderDefaults.colors(
                                    thumbColor = EmberRed,
                                    activeTrackColor = EmberRed,
                                    inactiveTrackColor = CardSurfaceElevated,
                                ),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = EmberRed.copy(alpha = 0.16f),
                                    border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.5f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(onClick = onAddCurrentFrame),
                                ) {
                                    Text(
                                        text = "+ ဒီ Frame ထည့်မည်",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextPrimary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = CardSurfaceElevated,
                                    border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(enabled = !uiState.isBusy, onClick = onAutoExtract4Frames)
                                        .testTag("thumb_auto_4_frames_button"),
                                ) {
                                    Text(
                                        text = if (uiState.isBusy) "ထုတ်နေသည်..." else "✨ Auto 4 Frames",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = EmberRed,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }

                        if (uiState.candidateVideoFrames.isNotEmpty()) {
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = "Video မှ ထုတ်ယူထားသော Frame များ (နှိပ်ပြီး အဓိကပုံ ရွေးနိုင်သည်)",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF00E5FF),
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                uiState.candidateVideoFrames.forEachIndexed { idx, bmp ->
                                    val isBest = uiState.bestFrameIndices.contains(idx)
                                    val tsMs = uiState.candidateFrameTimestampsMs.getOrNull(idx) ?: 0L
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 112.dp, height = 64.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .border(
                                                    width = if (isBest) 2.dp else 1.dp,
                                                    color = if (isBest) Color(0xFF00E5FF) else SubtleBorder,
                                                    shape = RoundedCornerShape(10.dp),
                                                )
                                                .clickable { onSelectCandidateFrame(idx) }
                                                .testTag("thumb_candidate_frame_$idx"),
                                        ) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "Video frame ${idx + 1}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                            if (isBest) {
                                                Surface(
                                                    shape = RoundedCornerShape(bottomEnd = 8.dp),
                                                    color = Color(0xFF00B8D4),
                                                    modifier = Modifier.align(Alignment.TopStart),
                                                ) {
                                                    Text(
                                                        text = "BEST",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color.Black,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                                    )
                                                }
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = Color.Black.copy(alpha = 0.72f),
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(3.dp),
                                            ) {
                                                Text(
                                                    text = VideoMetadataHelper.formatDuration(tsMs),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (uiState.referencePhotos.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                uiState.referencePhotos.forEachIndexed { idx, bmp ->
                                    Box(
                                        modifier = Modifier
                                            .size(width = 112.dp, height = 66.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, SubtleBorder, RoundedCornerShape(10.dp)),
                                    ) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Reference photo ${idx + 1}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(4.dp)
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.72f))
                                                .clickable { onRemoveRefAt(idx) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "Remove photo",
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Step 2: Optional Story Summary (keeps AI faithful to actual story) + Genre Grid
                item {
                    DarkStudioCard {
                        Text(
                            text = "ဇာတ်လမ်းအကျဉ်း (မလွဲအောင်ထည့်ရန် - Optional)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = uiState.storySummary,
                            onValueChange = onUpdateStorySummary,
                            placeholder = {
                                Text(
                                    "ဥပမာ - အဓိကဇာတ်ကောင်က လျှပ်စစ်စွမ်းအင်ရှိတဲ့သတ္တဝါတွေနဲ့ တိုက်ခိုက်နေတဲ့အခန်း...",
                                    color = TextMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                            minLines = 2,
                            maxLines = 4,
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
                                .testTag("thumb_story_context_input"),
                        )
                        Spacer(Modifier.height(14.dp))
                        GenreSelectionGrid(
                            selectedGenre = uiState.selectedGenre,
                            onSelectGenre = onSelectGenre,
                        )

                        Spacer(Modifier.height(16.dp))

                        val isWorking = uiState.isAnalyzingVideo || uiState.isGeneratingTitles || uiState.isGeneratingPoster
                        val canRun = (uiState.candidateVideoFrames.isNotEmpty() || uiState.referencePhotos.isNotEmpty() || uiState.sourceBitmap != null) && !isWorking

                        if (uiState.isVideoSource || uiState.candidateVideoFrames.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                Color(0xFF0091EA),
                                                Color(0xFF00B8D4),
                                                Color(0xFFF59E0B),
                                            ),
                                        ),
                                    )
                                    .clickable(enabled = canRun, onClick = onRunVideoWorkflow)
                                    .padding(horizontal = 18.dp, vertical = 18.dp)
                                    .testTag("thumb_run_video_workflow_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    if (uiState.isAnalyzingVideo || uiState.isGeneratingPoster) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.5.dp,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = when {
                                            uiState.isAnalyzingVideo -> "Video Frame များကို AI ခွဲခြမ်းနေပါသည်..."
                                            uiState.isGeneratingPoster -> "1536×864 Donghua System Poster\nဖန်တီးနေပါသည်..."
                                            else -> "Video ခွဲခြမ်းပြီး\nDonghua System Thumbnail ထုတ်မည်"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            Color(0xFFFF4B3E),
                                            Color(0xFFFF7A18),
                                        )
                                    )
                                )
                                .clickable(
                                    enabled = (uiState.referencePhotos.isNotEmpty() || uiState.sourceBitmap != null) && !isWorking,
                                    onClick = onGenerateAll,
                                )
                                .padding(horizontal = 18.dp, vertical = 18.dp)
                                .testTag("thumb_generate_15_titles_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                if (uiState.isGeneratingTitles && !uiState.isAnalyzingVideo) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(22.dp),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = if (uiState.isGeneratingTitles && !uiState.isAnalyzingVideo) {
                                        "ပုံများကို လေ့လာပြီး ခေါင်းစဉ်ထုတ်နေပါသည်..."
                                    } else {
                                        "ပုံများကိုလေ့လာပြီး\nခေါင်းစဉ် ၁၅ ခု ပြန်ထုတ်မည်"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }

                // AI Video Analysis summary card
                uiState.videoAnalysis?.let { analysis ->
                    item {
                        VideoAnalysisSummaryCard(
                            analysis = analysis,
                            timestampsMs = uiState.candidateFrameTimestampsMs,
                        )
                    }
                }

                // 15 AI Suggested Titles picker
                if (uiState.suggestedTitles.isNotEmpty()) {
                    item {
                        SuggestedTitlesCard(
                            titles = uiState.suggestedTitles,
                            selectedTitle = headline,
                            onSelectTitle = {
                                headline = it
                                onSelectTitle(it)
                            },
                        )
                    }
                }

                // Editable Burmese Title + Epic Donghua Style Controls
                item {
                    DarkStudioCard {
                        Text(
                            text = "Poster စတိုင် (Design Style)",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(8.dp))
                        SegmentedToggle(
                            options = listOf("System", "Epic", "Classic"),
                            selectedIndex = when (uiState.posterStyle) {
                                ThumbnailPosterStyle.DONGHUA_SYSTEM -> 0
                                ThumbnailPosterStyle.EPIC_DONGHUA -> 1
                                ThumbnailPosterStyle.CLASSIC -> 2
                            },
                            onSelect = { idx ->
                                onSelectPosterStyle(
                                    when (idx) {
                                        0 -> ThumbnailPosterStyle.DONGHUA_SYSTEM
                                        1 -> ThumbnailPosterStyle.EPIC_DONGHUA
                                        else -> ThumbnailPosterStyle.CLASSIC
                                    },
                                )
                            },
                            testTagPrefix = "thumb_poster_style_toggle",
                        )

                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = headline,
                            onValueChange = {
                                headline = it
                                onSelectTitle(it)
                            },
                            label = {
                                Text(
                                    if (uiState.posterStyle == ThumbnailPosterStyle.DONGHUA_SYSTEM) {
                                        "အဓိက မြန်မာခေါင်းစဉ် (ရွှေဝါ/Cyan)"
                                    } else {
                                        "အဓိက ခေါင်းစဉ် (အဝါ/အဖြူ Brush Stroke)"
                                    },
                                    color = TextSecondary,
                                )
                            },
                            placeholder = { Text("တောင်ကြီးတစ်ခုလုံးကို\nသူပိုင်သွားပြီ!", color = TextMuted) },
                            maxLines = 2,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ObsidianBg,
                                unfocusedContainerColor = ObsidianBg,
                                focusedBorderColor = if (uiState.posterStyle == ThumbnailPosterStyle.DONGHUA_SYSTEM) Color(0xFF00E5FF) else EmberRed,
                                unfocusedBorderColor = SubtleBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("thumb_headline_input"),
                        )

                        if (uiState.posterStyle == ThumbnailPosterStyle.DONGHUA_SYSTEM) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Holographic Status / Rewards Panels", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                                Switch(
                                    checked = uiState.showSystemPanels,
                                    onCheckedChange = onToggleSystemPanels,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = TextPrimary,
                                        checkedTrackColor = Color(0xFF00B8D4),
                                    ),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Blue System Ring HUD Overlay", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                                Switch(
                                    checked = uiState.showSystemHudRing,
                                    onCheckedChange = onToggleSystemHudRing,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = TextPrimary,
                                        checkedTrackColor = Color(0xFF00B8D4),
                                    ),
                                )
                            }
                            if (uiState.showSystemPanels) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = uiState.statusPanelText,
                                    onValueChange = onUpdateStatusPanelText,
                                    label = { Text("ဘယ်ဘက် STATUS Panel (တစ်ကြောင်းတစ်ခု)", color = Color(0xFF00E5FF)) },
                                    placeholder = { Text("Level: Immortal\nPower: Lightning\nMode: System Host", color = TextMuted) },
                                    minLines = 2,
                                    maxLines = 4,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = ObsidianBg,
                                        unfocusedContainerColor = ObsidianBg,
                                        focusedBorderColor = Color(0xFF00E5FF),
                                        unfocusedBorderColor = SubtleBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("thumb_status_panel_input"),
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = uiState.rewardPanelText,
                                    onValueChange = onUpdateRewardPanelText,
                                    label = { Text("ညာဘက် REWARDS Panel (တစ်ကြောင်းတစ်ခု)", color = Color(0xFFFFD53D)) },
                                    placeholder = { Text("+10,000 Qi Points\nDivine Sword\nRank S Reward", color = TextMuted) },
                                    minLines = 2,
                                    maxLines = 4,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = ObsidianBg,
                                        unfocusedContainerColor = ObsidianBg,
                                        focusedBorderColor = Color(0xFFFFD53D),
                                        unfocusedBorderColor = SubtleBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("thumb_reward_panel_input"),
                                )
                            }
                        }

                        if (uiState.posterStyle == ThumbnailPosterStyle.EPIC_DONGHUA || uiState.posterStyle == ThumbnailPosterStyle.DONGHUA_SYSTEM) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = bottomHookText,
                                onValueChange = {
                                    bottomHookText = it
                                    onUpdateBottomHook(it)
                                },
                                label = { Text("အောက်ခြေ Banner စာသား (Hook)", color = TextSecondary) },
                                placeholder = { Text("နှုတ်ဆိုးတွေကို NPC အဖြစ်ခန့်ပြီး\nကမ္ဘာကျော်အပန်းဖြေစခန်း တည်ဆောက်ခဲ့တာ", color = TextMuted) },
                                maxLines = 2,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = ObsidianBg,
                                    unfocusedContainerColor = ObsidianBg,
                                    focusedBorderColor = Color(0xFFFBBF24),
                                    unfocusedBorderColor = SubtleBorder,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("thumb_bottom_hook_input"),
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedTextField(
                                    value = badgeText,
                                    onValueChange = { badgeText = it },
                                    label = { Text("Season / Part", color = TextSecondary) },
                                    placeholder = { Text("Season 1-2", color = TextMuted) },
                                    singleLine = true,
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
                                        .testTag("thumb_season_badge_input"),
                                )
                                OutlinedTextField(
                                    value = channelName,
                                    onValueChange = { channelName = it },
                                    label = { Text("Channel Logo (Optional)", color = TextSecondary) },
                                    placeholder = { Text("e.g. Recap TV", color = TextMuted) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = ObsidianBg,
                                        unfocusedContainerColor = ObsidianBg,
                                        focusedBorderColor = Color(0xFFFBBF24),
                                        unfocusedBorderColor = SubtleBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("thumb_channel_name_input"),
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showAdvancedStyle = !showAdvancedStyle }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Font Size / Scrim ဆက်တင်များ",
                                style = MaterialTheme.typography.labelLarge,
                                color = TextSecondary,
                            )
                            Icon(
                                imageVector = if (showAdvancedStyle) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = TextSecondary,
                            )
                        }

                        if (showAdvancedStyle) {
                            if (uiState.posterStyle == ThumbnailPosterStyle.CLASSIC) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = badgeText,
                                    onValueChange = { badgeText = it },
                                    label = { Text("Optional Badge (e.g. PART 1)", color = TextSecondary) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = ObsidianBg,
                                        unfocusedContainerColor = ObsidianBg,
                                        focusedBorderColor = EmberRed,
                                        unfocusedBorderColor = SubtleBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            SegmentedToggle(
                                options = listOf("Compact", "Bold", "Giant"),
                                selectedIndex = sizeTier,
                                onSelect = { sizeTier = it },
                                testTagPrefix = "thumb_size_toggle",
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Dark Gradient Scrim", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                Switch(
                                    checked = showScrim,
                                    onCheckedChange = { showScrim = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = TextPrimary,
                                        checkedTrackColor = EmberRed,
                                    ),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Badge Accent", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    accentColors.forEachIndexed { idx, color ->
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(color)
                                                .border(
                                                    width = if (idx == accentIndex) 2.5.dp else 1.dp,
                                                    color = if (idx == accentIndex) TextPrimary else SubtleBorder,
                                                    shape = CircleShape,
                                                )
                                                .clickable { accentIndex = idx }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Prompt + Style Reference Image card (keeps all Burmese text & STATUS/REWARDS panels unchanged)
                item {
                    DarkStudioCard {
                        Text(
                            text = "Prompt + Style Reference Image",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Prompt တစ်ခုတည်းထက် Style Reference ပုံပါတွဲသုံးရင် အရောင်၊ အလင်းအမှောင် နဲ့ 3D စတိုင်ကို ပိုထိန်းနိုင်ပါတယ် (စာသားနဲ့ STATUS/REWARDS မပျက်ပါ)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(10.dp))

                        // Dedicated Style Reference Image picker / preview row
                        val styleRef = uiState.styleReferenceBitmap
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (styleRef != null) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 112.dp, height = 64.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(1.5.dp, Color(0xFF00E5FF), RoundedCornerShape(10.dp)),
                                ) {
                                    Image(
                                        bitmap = styleRef.asImageBitmap(),
                                        contentDescription = "Style reference image",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(2.dp)
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.72f))
                                            .clickable(onClick = onClearStyleReference)
                                            .testTag("thumb_clear_style_ref_button"),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove style reference",
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    styleRefPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFF00E5FF).copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("thumb_pick_style_ref_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = null,
                                    tint = Color(0xFF00E5FF),
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (styleRef == null) "Style Reference ပုံရွေးမည်" else "Reference ပုံပြောင်းမည်",
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = uiState.customPosterPrompt,
                            onValueChange = onUpdateCustomPosterPrompt,
                            label = { Text("English Art Prompt", color = TextSecondary) },
                            placeholder = {
                                Text(
                                    "e.g. masked dark fantasy warrior in black ornate armor, glowing blue lightning, giant shadow spider boss behind, UE5 3D Donghua CG",
                                    color = TextMuted,
                                )
                            },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ObsidianBg,
                                unfocusedContainerColor = ObsidianBg,
                                focusedBorderColor = Color(0xFF00E5FF),
                                unfocusedBorderColor = SubtleBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("thumb_custom_prompt_input"),
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onRegeneratePoster,
                                enabled = (uiState.referencePhotos.isNotEmpty() || uiState.sourceBitmap != null || uiState.styleReferenceBitmap != null) && !uiState.isBusy && !uiState.isGeneratingPoster,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFF00E5FF).copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("thumb_apply_custom_prompt_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = Color(0xFF00E5FF),
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (uiState.isGeneratingPoster) {
                                        "ပုံထုတ်နေသည်..."
                                    } else if (uiState.styleReferenceBitmap != null) {
                                        "Prompt + Reference နဲ့ ထုတ်မည်"
                                    } else {
                                        "ဒီ Prompt နဲ့ ပုံပြောင်းမည်"
                                    },
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (uiState.customPosterPrompt.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { onUpdateCustomPosterPrompt("") },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("thumb_clear_custom_prompt_button"),
                                ) {
                                    Text("ရှင်း", color = TextSecondary)
                                }
                            }
                        }
                    }
                }

                // Step 3: Result Poster Card + Position Dropdown + Burn Burmese Button
                item {
                    ResultPosterCard(
                        posterBitmap = uiState.renderedCoverBitmap ?: uiState.generatedPosterBitmap,
                        fallbackBitmap = uiState.sourceBitmap ?: uiState.referencePhotos.lastOrNull(),
                        isGeneratingPoster = uiState.isGeneratingPoster,
                        isBusy = uiState.isBusy,
                        selectedPosition = uiState.textPosition,
                        resolutionLabel = if (uiState.posterStyle == ThumbnailPosterStyle.DONGHUA_SYSTEM) {
                            "1536×864 • Donghua System"
                        } else {
                            "1280×720 • 3D Donghua"
                        },
                        onSelectPosition = onSelectPosition,
                        onRegeneratePoster = onRegeneratePoster,
                        onUseOriginalFrame = onUseOriginalFrame,
                        onBurnAndSave = {
                            onBurnBurmeseAndSave(
                                headline,
                                bottomHookText,
                                badgeText,
                                channelName,
                                selectedAccent.toArgb(),
                                showScrim,
                                sizeTier,
                                uiState.textPosition,
                                uiState.posterStyle,
                            )
                        },
                    )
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

                // YouTube Preview Card matching IMG_20261219_145859_173
                item {
                    YouTubePreviewCard(
                        renderedBitmap = uiState.renderedCoverBitmap,
                        posterBitmap = uiState.generatedPosterBitmap,
                        headline = headline,
                        durationLabel = uiState.durationLabel,
                        textPosition = uiState.textPosition,
                        showScrim = showScrim,
                    )
                }

                // YouTube Ready Title & Description Copy Card matching IMG_20261219_145859_173
                item {
                    YouTubeMetadataCard(
                        youtubeTitle = uiState.youtubeTitle.ifBlank { headline },
                        youtubeDescription = uiState.youtubeDescription,
                        isGenerating = uiState.isGeneratingMetadata,
                        onRegenerate = onRegenerateMetadata,
                    )
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}
