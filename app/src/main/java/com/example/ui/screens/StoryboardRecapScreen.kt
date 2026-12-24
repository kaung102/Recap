package com.example.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.StoryboardArtStyle
import com.example.media.StoryboardAspect
import com.example.media.VideoMetadataHelper
import com.example.ui.StoryboardRecapUiState
import com.example.ui.StoryboardSlideUi
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.TopStudioBar
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberDeep
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.ErrorCrimsonBg
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.io.File

@Composable
fun StoryboardRecapScreen(
    uiState: StoryboardRecapUiState,
    onBack: () -> Unit,
    onSelectProject: (Long) -> Unit,
    onSelectAspect: (StoryboardAspect) -> Unit,
    onSelectArtStyle: (StoryboardArtStyle) -> Unit,
    onSelectSlideCount: (Int) -> Unit,
    onToggleBurnSubtitles: (Boolean) -> Unit,
    onToggleKenBurns: (Boolean) -> Unit,
    onPickStyleReference: (Uri) -> Unit,
    onClearStyleReference: () -> Unit,
    onPickBgm: (Uri) -> Unit,
    onClearBgm: () -> Unit,
    onChangeBgmVolume: (Float) -> Unit,
    onAddUserImages: (List<Uri>) -> Unit,
    onReplaceSlideImage: (String, Uri) -> Unit,
    onUpdateSlidePrompt: (String, String) -> Unit,
    onMoveSlide: (String, Int) -> Unit,
    onRemoveSlide: (String) -> Unit,
    onClearSlides: () -> Unit,
    onGenerateAiSlides: () -> Unit,
    onCancelGeneration: () -> Unit,
    onRegenerateSlide: (String) -> Unit,
    onExportVideo: () -> Unit,
    onCancelExport: () -> Unit,
    onClearMessages: () -> Unit,
) {
    val context = LocalContext.current
    var pendingReplaceSlideId by remember { mutableStateOf<String?>(null) }

    val multiImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { uris ->
        if (uris.isNotEmpty()) onAddUserImages(uris)
    }

    val singleReplacePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val id = pendingReplaceSlideId
        pendingReplaceSlideId = null
        if (uri != null && id != null) onReplaceSlideImage(id, uri)
    }

    val styleRefPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickStyleReference(uri)
    }

    val bgmPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) onPickBgm(uri)
    }

    val readySlideCount = uiState.slides.count { it.imagePath.isNotBlank() && File(it.imagePath).exists() }
    val estimatedDurationMs = if (uiState.narrationDurationMs > 0L) {
        uiState.narrationDurationMs
    } else {
        readySlideCount * 5_000L
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = tr("Storyboard Recap (Original)", "Storyboard Recap Studio"),
                onBack = onBack,
            )
        },
        bottomBar = {
            Surface(
                color = CardSurfaceElevated,
                border = BorderStroke(1.dp, SubtleBorder),
                shadowElevation = 10.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (uiState.isExporting) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = uiState.exportLabel.ifBlank { tr("ဗီဒီယိုထုတ်နေသည်...", "Rendering video...") },
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${uiState.exportPercent}%",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = EmberRed,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (uiState.exportPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = EmberRed,
                            trackColor = SubtleBorder,
                        )
                        OutlinedButton(
                            onClick = onCancelExport,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("storyboard_cancel_export_button"),
                            border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, tint = ErrorCrimson)
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Export ရပ်နားရန်", "Cancel Export"), color = ErrorCrimson)
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$readySlideCount slides • ${VideoMetadataHelper.formatDuration(estimatedDurationMs)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = if (uiState.voicedSegmentCount > 0) {
                                        tr(
                                            "${uiState.voicedSegmentCount} ကြောင်း အသံသွင်းချိတ်ဆက်ပြီး",
                                            "Synced to ${uiState.voicedSegmentCount} voiced lines",
                                        )
                                    } else {
                                        tr("ပုံသီးသန့် (5s/slide)", "Silent slideshow (5s/slide)")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Button(
                                onClick = onExportVideo,
                                enabled = readySlideCount > 0 && !uiState.isGeneratingAll,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EmberRed,
                                    contentColor = TextPrimary,
                                    disabledContainerColor = SubtleBorder,
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("storyboard_export_button"),
                            ) {
                                Icon(Icons.Rounded.VideoFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Export MP4", "Export MP4"), fontWeight = FontWeight.Bold)
                            }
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Copyright-safe workflow badge
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SuccessGreen.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = SuccessGreen,
                                modifier = Modifier.size(22.dp),
                            )
                            Text(
                                text = tr(
                                    "မူရင်းဇာတ်ကား video frame မသုံးဘဲ ကိုယ်ပိုင်/licensed ပုံများ (သို့) Original AI ပုံရိပ်များဖြင့် မြန်မာအသံသွင်း recap ဗီဒီယို ဖန်တီးပေးပါတယ်။",
                                    "Creates recaps using only your own/licensed artwork or fresh original AI illustrations synced to your Burmese voiceover.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                            )
                        }
                    }
                }

                // Feedback banners
                item {
                    AnimatedVisibility(visible = uiState.errorMessage != null || uiState.infoMessage != null) {
                        val isError = uiState.errorMessage != null
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isError) ErrorCrimsonBg else EmberSoft,
                            border = BorderStroke(1.dp, if (isError) ErrorCrimson.copy(alpha = 0.5f) else EmberRed.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = uiState.errorMessage ?: uiState.infoMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isError) ErrorCrimson else TextPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = onClearMessages) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = TextSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                // Export Done Card
                uiState.exportedGalleryUri?.let { galleryUri ->
                    item {
                        DarkStudioCard(
                            containerColor = SuccessGreen.copy(alpha = 0.12f),
                            borderColor = SuccessGreen.copy(alpha = 0.55f),
                            modifier = Modifier.testTag("storyboard_export_done_card"),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(26.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr("Movies/RecapStudio ထဲ သိမ်းပြီးပါပြီ!", "Saved to Movies/RecapStudio!"),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                    )
                                    Text(
                                        text = "${VideoMetadataHelper.formatDuration(uiState.exportedDurationMs)} • ${VideoMetadataHelper.formatFileSize(uiState.exportedSizeBytes)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(galleryUri, "video/mp4")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        runCatching { context.startActivity(intent) }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen, contentColor = Color.Black),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("storyboard_play_exported_button"),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(tr("ဖွင့်ကြည့်ရန်", "Watch"), fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "video/mp4"
                                            putExtra(Intent.EXTRA_STREAM, galleryUri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(shareIntent, "Share Storyboard Recap"))
                                        }
                                    },
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("storyboard_share_exported_button"),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(tr("မျှဝေရန်", "Share"), color = TextPrimary)
                                }
                            }
                        }
                    }
                }

                // 1. Source Narration Project Picker
                item {
                    DarkStudioCard {
                        Text(
                            text = tr("၁။ အသံသွင်း Project ရွေးရန်", "1. Narration Source Project"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(6.dp))
                        if (uiState.projects.isEmpty()) {
                            Text(
                                text = tr(
                                    "Project မရှိသေးပါ။ ကိုယ်ပိုင်ပုံများထည့်ပြီး silent slideshow ထုတ်နိုင်သလို Create Dubbing မှာ အသံသွင်းထားပြီးမှလည်း ချိတ်ဆက်နိုင်ပါတယ်။",
                                    "No projects yet. You can add your own images for a slideshow, or create a dubbing project first.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                uiState.projects.forEach { proj ->
                                    val selected = proj.id == uiState.selectedProject?.id
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) EmberRed else CardSurfaceElevated,
                                        border = BorderStroke(1.dp, if (selected) EmberRed else SubtleBorder),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clickable { onSelectProject(proj.id) }
                                            .testTag("storyboard_project_${proj.id}"),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.Center,
                                        ) {
                                            Text(
                                                text = proj.name,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 180.dp),
                                            )
                                            Text(
                                                text = VideoMetadataHelper.formatDuration(proj.durationMs),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (selected) TextPrimary.copy(alpha = 0.85f) else TextMuted,
                                            )
                                        }
                                    }
                                }
                            }
                            if (uiState.selectedProject != null) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = if (uiState.voicedSegmentCount > 0) {
                                        tr(
                                            "✓ အသံသွင်းပြီး ${uiState.voicedSegmentCount} ကြောင်း (${VideoMetadataHelper.formatDuration(uiState.narrationDurationMs)}) ချိတ်ဆက်ထားပါသည်",
                                            "✓ ${uiState.voicedSegmentCount} voiced lines (${VideoMetadataHelper.formatDuration(uiState.narrationDurationMs)}) ready",
                                        )
                                    } else {
                                        tr(
                                            "စာသား ${uiState.segments.size} ကြောင်း ရှိသော်လည်း Voice Over မထုတ်ရသေးပါ (5s/slide silent export ရပါမည်)",
                                            "${uiState.segments.size} text lines found — generate Voice Over in Pipeline to sync audio.",
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (uiState.voicedSegmentCount > 0) SuccessGreen else TextSecondary,
                                )
                            }
                        }
                    }
                }

                // 2. Format, Art Style, Reference & Motion Controls
                item {
                    DarkStudioCard {
                        Text(
                            text = tr("၂။ ပုံ Style & Video ဆက်တင်", "2. Visual Style & Format"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(10.dp))

                        // Aspect Ratio
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StoryboardAspect.entries.forEach { aspect ->
                                val selected = uiState.aspect == aspect
                                SelectableChip(
                                    label = aspect.label,
                                    selected = selected,
                                    onClick = { onSelectAspect(aspect) },
                                    modifier = Modifier.weight(1f),
                                    testTag = "storyboard_aspect_${aspect.id}",
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = tr("AI Art Style", "AI Art Style"),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StoryboardArtStyle.entries.forEach { style ->
                                SelectableChip(
                                    label = style.label,
                                    selected = uiState.artStyle == style,
                                    onClick = { onSelectArtStyle(style) },
                                    testTag = "storyboard_style_${style.id}",
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = tr("AI Slide အရေအတွက်", "AI Slide Count"),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(4, 6, 8, 12).forEach { cnt ->
                                SelectableChip(
                                    label = "$cnt",
                                    selected = uiState.targetSlideCount == cnt,
                                    onClick = { onSelectSlideCount(cnt) },
                                    modifier = Modifier.weight(1f),
                                    testTag = "storyboard_count_$cnt",
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        // Style Reference Image row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (uiState.styleReferenceBitmap != null) {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                ) {
                                    Image(
                                        bitmap = uiState.styleReferenceBitmap.asImageBitmap(),
                                        contentDescription = "Style reference",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    styleRefPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                border = BorderStroke(1.dp, SubtleBorder),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("storyboard_style_ref_button"),
                            ) {
                                Icon(Icons.Rounded.Image, contentDescription = null, tint = EmberRed, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (uiState.styleReferenceBitmap == null) {
                                        tr("Style Reference ပုံရွေးမည် (Optional)", "Add Style Reference (Optional)")
                                    } else {
                                        tr("Reference ပုံပြောင်းမည်", "Change Style Reference")
                                    },
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (uiState.styleReferenceBitmap != null) {
                                IconButton(
                                    onClick = onClearStyleReference,
                                    modifier = Modifier.testTag("storyboard_clear_style_ref"),
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove style reference", tint = TextSecondary)
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        // Subtitles & Ken Burns toggles
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(tr("မြန်မာစာတန်းထိုး ထည့်မည်", "Burn Burmese Subtitles"), color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = uiState.burnSubtitles,
                                onCheckedChange = onToggleBurnSubtitles,
                                colors = SwitchDefaults.colors(checkedTrackColor = EmberRed),
                                modifier = Modifier.testTag("storyboard_burn_subs_switch"),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(tr("Smooth Pan & Zoom (Ken Burns)", "Smooth Pan & Zoom (Ken Burns)"), color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = uiState.kenBurnsMotion,
                                onCheckedChange = onToggleKenBurns,
                                colors = SwitchDefaults.colors(checkedTrackColor = EmberRed),
                                modifier = Modifier.testTag("storyboard_ken_burns_switch"),
                            )
                        }

                        Spacer(Modifier.height(6.dp))
                        // Optional BGM row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { bgmPicker.launch("audio/*") },
                                border = BorderStroke(1.dp, SubtleBorder),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("storyboard_pick_bgm_button"),
                            ) {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = EmberRed, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = uiState.bgmDisplayName.ifBlank { tr("နောက်ခံတေးဂီတ (BGM) ထည့်ရန်", "Add Background Music (BGM)") },
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (uiState.bgmAudioPath.isNotBlank()) {
                                IconButton(onClick = onClearBgm) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove BGM", tint = TextSecondary)
                                }
                            }
                        }
                        if (uiState.bgmAudioPath.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(tr("BGM အသံ", "BGM Vol"), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                Slider(
                                    value = uiState.bgmVolume,
                                    onValueChange = onChangeBgmVolume,
                                    valueRange = 0f..0.6f,
                                    colors = SliderDefaults.colors(thumbColor = EmberRed, activeTrackColor = EmberRed),
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                )
                                Text("${(uiState.bgmVolume * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                            }
                        }
                    }
                }

                // 3. Create / Import Slides Actions
                item {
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
                            enabled = !uiState.isGeneratingAll && !uiState.isExporting,
                            border = BorderStroke(1.dp, SubtleBorder),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .testTag("storyboard_pick_images_button"),
                        ) {
                            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = tr("ကိုယ်ပိုင်ပုံများ ရွေးမည်", "Pick My Images"),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (uiState.isGeneratingAll) {
                            OutlinedButton(
                                onClick = onCancelGeneration,
                                border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.6f)),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp)
                                    .testTag("storyboard_cancel_gen_button"),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = ErrorCrimson, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("ရပ်နားရန်", "Cancel AI"), color = ErrorCrimson)
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Brush.horizontalGradient(listOf(EmberRed, EmberDeep)))
                                    .clickable(enabled = !uiState.isExporting) { onGenerateAiSlides() }
                                    .testTag("storyboard_generate_ai_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp)) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = tr("AI Slide ထုတ်မည်", "AI Auto-Slides"),
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                // Live AI generation progress
                if (uiState.isGeneratingAll) {
                    item {
                        DarkStudioCard(borderColor = EmberRed.copy(alpha = 0.5f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = uiState.generationLabel.ifBlank { tr("AI ပုံများ ဖန်တီးနေသည်...", "Generating illustrations...") },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = "${uiState.generationPercent}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmberRed,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { (uiState.generationPercent / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = EmberRed,
                                trackColor = SubtleBorder,
                            )
                        }
                    }
                }

                // Slide Deck Header
                if (uiState.slides.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr("Slides (${uiState.slides.size})", "Slides (${uiState.slides.size})"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Transparent,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clickable(enabled = !uiState.isGeneratingAll && !uiState.isExporting) { onClearSlides() },
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                                    Text(tr("အားလုံးဖျက်", "Clear All"), color = ErrorCrimson, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                } else if (!uiState.isGeneratingAll) {
                    item {
                        DarkStudioCard(containerColor = CardSurface.copy(alpha = 0.7f)) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(38.dp),
                                )
                                Text(
                                    text = tr("Slide ပုံ မရှိသေးပါ", "No storyboard slides yet"),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = tr(
                                        "“ကိုယ်ပိုင်ပုံများ ရွေးမည်” ဖြင့် licensed/original ပုံများ ထည့်ပါ (သို့) “AI Slide ထုတ်မည်” ကိုနှိပ်ပါ။",
                                        "Add your own artwork with Pick My Images, or tap AI Auto-Slides to generate original scenes from your narration.",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                }

                // Slide items
                itemsIndexed(uiState.slides, key = { _, slide -> slide.id }) { idx, slide ->
                    StoryboardSlideCard(
                        index = idx,
                        total = uiState.slides.size,
                        slide = slide,
                        aspect = uiState.aspect,
                        onReplaceImage = {
                            pendingReplaceSlideId = slide.id
                            singleReplacePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onRegenerateAi = { onRegenerateSlide(slide.id) },
                        onUpdatePrompt = { newText -> onUpdateSlidePrompt(slide.id, newText) },
                        onMoveUp = { onMoveSlide(slide.id, -1) },
                        onMoveDown = { onMoveSlide(slide.id, 1) },
                        onRemove = { onRemoveSlide(slide.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) EmberRed else CardSurfaceElevated,
        border = BorderStroke(1.dp, if (selected) EmberRed else SubtleBorder),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StoryboardSlideCard(
    index: Int,
    total: Int,
    slide: StoryboardSlideUi,
    aspect: StoryboardAspect,
    onReplaceImage: () -> Unit,
    onRegenerateAi: () -> Unit,
    onUpdatePrompt: (String) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val thumbBitmap = remember(slide.imagePath) {
        if (slide.imagePath.isNotBlank() && File(slide.imagePath).exists()) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeFile(slide.imagePath, opts)
            }.getOrNull()
        } else null
    }
    val previewAspect = if (aspect == StoryboardAspect.LANDSCAPE_16_9) 16f / 9f else 9f / 12f

    DarkStudioCard(
        modifier = Modifier.testTag("storyboard_slide_card_$index"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(8.dp), color = EmberSoft) {
                    Text(
                        text = "#${index + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = EmberRed,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Text(
                    text = "${VideoMetadataHelper.formatDuration(slide.startMs)} – ${VideoMetadataHelper.formatDuration(slide.endMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                )
            }
            if (slide.engineLabel.isNotBlank()) {
                Text(
                    text = slide.engineLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(previewAspect)
                .clip(RoundedCornerShape(12.dp))
                .background(CardSurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbBitmap != null) {
                Image(
                    bitmap = thumbBitmap.asImageBitmap(),
                    contentDescription = "Slide ${index + 1}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (!slide.isGenerating) {
                Icon(Icons.Rounded.Image, contentDescription = null, tint = TextMuted, modifier = Modifier.size(34.dp))
            }
            if (slide.isGenerating) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = EmberRed, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                }
            }
        }

        if (slide.captionBurmese.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = slide.captionBurmese,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = slide.prompt,
            onValueChange = onUpdatePrompt,
            label = { Text(tr("Scene Prompt (AI ပုံပြန်ထုတ်ရန်)", "Scene Prompt (for AI Regen)")) },
            singleLine = false,
            maxLines = 3,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = EmberRed,
                unfocusedBorderColor = SubtleBorder,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedLabelColor = EmberRed,
                unfocusedLabelColor = TextMuted,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("storyboard_slide_prompt_$index"),
        )

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = onReplaceImage,
                    border = BorderStroke(1.dp, SubtleBorder),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr("ပုံလဲ", "Swap"), color = TextPrimary, style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onRegenerateAi,
                    enabled = !slide.isGenerating,
                    border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = EmberRed, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr("AI ထုတ်", "Regen"), color = EmberRed, style = MaterialTheme.typography.labelMedium)
                }
            }

            Row {
                IconButton(onClick = onMoveUp, enabled = index > 0) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", tint = if (index > 0) TextPrimary else TextMuted, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onMoveDown, enabled = index < total - 1) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", tint = if (index < total - 1) TextPrimary else TextMuted, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove slide", tint = ErrorCrimson, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
