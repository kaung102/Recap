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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import com.example.media.VideoMetadataHelper
import com.example.ui.TranscriptionStage
import com.example.ui.TranscriptionUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.ShimmerSkeletonCard
import com.example.ui.components.SuccessStatusPill
import com.example.ui.components.TopStudioBar
import com.example.ui.i18n.LocalIsBurmese
import com.example.ui.i18n.tr
import com.example.ui.i18n.trText
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberDeep
import com.example.ui.theme.EmberRed
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private data class SourceLanguageOption(val code: String, val myLabel: String, val enLabel: String)

private val SOURCE_LANGUAGE_OPTIONS = listOf(
    SourceLanguageOption("auto", "အလိုအလျောက်", "Auto Detect"),
    SourceLanguageOption("zh", "တရုတ်", "Chinese"),
    SourceLanguageOption("en", "အင်္ဂလိပ်", "English"),
    SourceLanguageOption("hi", "အိန္ဒိယ/ဟိန္ဒီ", "Hindi"),
    SourceLanguageOption("ur", "ကုလား/အူရဒူ", "Urdu"),
    SourceLanguageOption("bn", "ဘင်္ဂါလီ", "Bengali"),
    SourceLanguageOption("ta", "တမီလ်", "Tamil"),
    SourceLanguageOption("te", "တေလူဂူ", "Telugu"),
    SourceLanguageOption("pa", "ပန်ချာပီ", "Punjabi"),
    SourceLanguageOption("ja", "ဂျပန်", "Japanese"),
    SourceLanguageOption("ko", "ကိုရီးယား", "Korean"),
    SourceLanguageOption("th", "ထိုင်း", "Thai"),
)

@Composable
fun TranscriptionScreen(
    project: ProjectEntity,
    segments: List<SegmentEntity>,
    uiState: TranscriptionUiState,
    hasAssemblyAiKey: Boolean,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectSourceLanguage: (String) -> Unit,
    onStartTranscription: () -> Unit,
    onCancelTranscription: () -> Unit,
    onEditSegmentText: (SegmentEntity, String) -> Unit,
    onClearError: () -> Unit = {},
) {
    val isBurmese = LocalIsBurmese.current
    var editingSegment by remember { mutableStateOf<SegmentEntity?>(null) }
    var editedText by remember { mutableStateOf("") }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = tr("စာသားဖော်ရန် (Step 2)", "Transcription (Step 2)"),
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("transcription_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = tr("ဆက်တင်များ", "Settings"),
                            tint = TextPrimary,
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
                // 4 sub-step pills: Extract | Plan | Transcribe | Merge
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TranscriptionStage.entries.forEach { stage ->
                            val isActive = uiState.isRunning && uiState.activeStage == stage
                            val isDone = segments.isNotEmpty() && !uiState.isRunning
                            Surface(
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                color = when {
                                    isActive -> EmberRed
                                    isDone -> CardSurfaceElevated
                                    else -> CardSurface
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (isActive) EmberRed else SubtleBorder
                                ),
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stage.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isActive) TextPrimary else TextSecondary,
                                    )
                                }
                            }
                        }
                    }
                }

                // Status & Action Card
                item {
                    DarkStudioCard {
                        if (uiState.isRunning) {
                            val mins = uiState.elapsedSeconds / 60
                            val secs = uiState.elapsedSeconds % 60
                            Text(
                                text = uiState.statusMessage.ifBlank { tr("အသံမှ စာသားဖော်နေပါသည်...", "Transcribing audio...") },
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = String.format(tr("ကြာချိန် %d:%02d", "Elapsed %d:%02d"), mins, secs),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(14.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Brush.horizontalGradient(listOf(EmberRed, EmberDeep)))
                                    .clickable(onClick = onCancelTranscription)
                                    .testTag("cancel_transcription_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = tr("ရပ်တန့်မည်", "Cancel"),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                )
                            }
                        } else {
                            Text(
                                text = tr(
                                    "မူရင်း ဗီဒီယို ဘာသာစကား ရွေးချယ်ရန် (AssemblyAI)",
                                    "SOURCE VIDEO LANGUAGE (ASSEMBLYAI)",
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(10.dp))
                            SOURCE_LANGUAGE_OPTIONS.chunked(3).forEachIndexed { rowIdx, rowItems ->
                                if (rowIdx > 0) Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    rowItems.forEach { opt ->
                                        LangChip(
                                            label = trText(isBurmese, opt.myLabel, opt.enLabel),
                                            selected = project.sourceLanguage == opt.code,
                                            onClick = { onSelectSourceLanguage(opt.code) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(3 - rowItems.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                            Spacer(Modifier.height(16.dp))

                            if (!hasAssemblyAiKey) {
                                Text(
                                    text = tr(
                                        "Step 2 စာသားဖော်ရန် ASSEMBLYAI_API_KEY ထည့်ရန် လိုအပ်ပါသည်။",
                                        "Add your ASSEMBLYAI_API_KEY in Settings to transcribe.",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                                Spacer(Modifier.height(10.dp))
                                EmberGradientButton(
                                    text = tr("Settings မှာ AssemblyAI Key ထည့်ရန်", "Add AssemblyAI Key in Settings"),
                                    icon = Icons.Rounded.Settings,
                                    onClick = onOpenSettings,
                                    testTag = "open_settings_from_transcription",
                                )
                            } else {
                                EmberGradientButton(
                                    text = if (segments.isEmpty()) {
                                        tr("စာသားဖော်ခြင်း စတင်မည်", "Start Transcription")
                                    } else {
                                        tr("အသံမှ ပြန်လည်စာသားဖော်မည်", "Re-run Transcription")
                                    },
                                    icon = Icons.Rounded.GraphicEq,
                                    onClick = onStartTranscription,
                                    testTag = "start_transcription_button",
                                )
                            }
                        }
                    }
                }

                uiState.errorMessage?.let { err ->
                    item {
                        ErrorBanner(message = err, onDismiss = onClearError)
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = tr("ဖော်ထားသော စာကြောင်းများ", "Transcript Lines"),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        if (segments.isNotEmpty()) {
                            SuccessStatusPill(tr("${segments.size} ကြောင်း", "${segments.size} lines"))
                        }
                    }
                }

                if (uiState.isRunning && segments.isEmpty()) {
                    items(4) {
                        ShimmerSkeletonCard()
                    }
                } else if (segments.isNotEmpty()) {
                    itemsIndexed(segments, key = { _, seg -> seg.id }) { idx, seg ->
                        DarkStudioCard(
                            modifier = Modifier.testTag("transcript_segment_${idx}"),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "#${idx + 1}  ${VideoMetadataHelper.formatSegmentTime(seg.startMs)} → ${VideoMetadataHelper.formatSegmentTime(seg.endMs)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmberRed,
                                )
                                IconButton(
                                    onClick = {
                                        editingSegment = seg
                                        editedText = seg.sourceText
                                    },
                                    modifier = Modifier.testTag("edit_source_seg_$idx"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Edit transcript segment",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Text(
                                text = seg.sourceText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary,
                            )
                        }
                    }
                } else {
                    item {
                        DarkStudioCard {
                            Text(
                                text = tr(
                                    "စာသားမရှိသေးပါ။ \"စာသားဖော်ခြင်း စတင်မည်\" ကို နှိပ်ပြီး AssemblyAI ဖြင့် အသံမှ စာသားဖော်ပါ။",
                                    "No transcript yet. Tap \"Start Transcription\" to transcribe speech with AssemblyAI.",
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextMuted,
                            )
                        }
                    }
                }
            }
        }
    }

    editingSegment?.let { seg ->
        AlertDialog(
            onDismissRequest = { editingSegment = null },
            containerColor = CardSurfaceElevated,
            title = { Text(tr("မူရင်းစာကြောင်း ပြင်ဆင်ရန်", "Edit Transcript Line"), color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    minLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmberRed,
                        unfocusedBorderColor = SubtleBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onEditSegmentText(seg, editedText.trim())
                        editingSegment = null
                    }
                ) {
                    Text(tr("သိမ်းမည်", "Save"), color = EmberRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingSegment = null }) {
                    Text(tr("မလုပ်တော့ပါ", "Cancel"), color = TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun LangChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) EmberRed else CardSurfaceElevated,
        border = BorderStroke(1.dp, if (selected) EmberRed else SubtleBorder),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                color = if (selected) TextPrimary else TextSecondary,
            )
        }
    }
}
