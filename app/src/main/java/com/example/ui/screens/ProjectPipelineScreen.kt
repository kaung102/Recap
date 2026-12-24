package com.example.ui.screens

import android.net.Uri
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.data.local.ProjectEntity
import com.example.data.local.StepStatus
import com.example.media.VideoMetadataHelper
import com.example.tts.VoiceProfile
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.StatusPill
import com.example.ui.components.SuccessStatusPill
import com.example.ui.components.TopStudioBar
import com.example.ui.components.VideoThumbnailCard
import com.example.ui.i18n.LocalIsBurmese
import com.example.ui.i18n.tr
import com.example.ui.i18n.trText
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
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
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberBg
import java.io.File

@Composable
fun ProjectPipelineScreen(
    project: ProjectEntity,
    segmentCount: Int,
    transcriptionStatusText: String = "",
    transcriptionError: String? = null,
    isTranscribing: Boolean = false,
    translationStatusText: String = "",
    translationError: String? = null,
    isTranslating: Boolean = false,
    voiceOverStatusText: String = "",
    voiceOverProgressFraction: Float = 0f,
    voiceOverError: String? = null,
    isGeneratingVoice: Boolean = false,
    renderPercent: Int = 0,
    renderStatusText: String = "",
    renderError: String? = null,
    isRendering: Boolean = false,
    onBack: () -> Unit,
    onOpenTranscription: () -> Unit,
    onOpenTranslation: () -> Unit,
    onOpenVoiceOver: () -> Unit,
    onOpenRender: () -> Unit,
    onCancelTranscription: () -> Unit = {},
    onCancelTranslation: () -> Unit = {},
    onCancelVoiceOver: () -> Unit = {},
    onCancelRender: () -> Unit = {},
    onOpenStoryboard: (() -> Unit)? = null,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val isBurmese = LocalIsBurmese.current
    val isSubtitleMode = project.isSubtitleMode()
    var menuExpanded by remember { mutableStateOf(false) }
    var showInlinePlayer by remember { mutableStateOf(false) }

    val step1Status = StepStatus.valueOf(project.step1Status)
    val step2Status = if (isTranscribing) StepStatus.IN_PROGRESS else if (transcriptionError != null) StepStatus.ERROR else StepStatus.valueOf(project.step2Status)
    val step3Status = if (isTranslating) StepStatus.IN_PROGRESS else if (translationError != null) StepStatus.ERROR else StepStatus.valueOf(project.step3Status)
    val step4Status = if (isGeneratingVoice) StepStatus.IN_PROGRESS else if (voiceOverError != null) StepStatus.ERROR else StepStatus.valueOf(project.step4Status)
    val step5Status = if (isRendering) StepStatus.IN_PROGRESS else if (renderError != null) StepStatus.ERROR else StepStatus.valueOf(project.step5Status)

    val allStatuses = if (isSubtitleMode) {
        listOf(step1Status, step2Status, step3Status, step5Status)
    } else {
        listOf(step1Status, step2Status, step3Status, step4Status, step5Status)
    }
    val completedCount = allStatuses.count { it == StepStatus.COMPLETED }
    val activeError = transcriptionError ?: translationError ?: voiceOverError ?: renderError
    val activeProgressFraction = when {
        isRendering -> (renderPercent / 100f).coerceIn(0f, 1f)
        isGeneratingVoice -> voiceOverProgressFraction.coerceIn(0f, 1f)
        else -> null
    }
    val overallFraction = (completedCount.toFloat() + (if (isTranscribing || isTranslating || isGeneratingVoice || isRendering) (activeProgressFraction ?: 0.35f) else 0f)) / allStatuses.size.toFloat()

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = project.name,
                onBack = onBack,
                actions = {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.testTag("pipeline_menu_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Project menu",
                                tint = TextPrimary,
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = CardSurfaceElevated,
                        ) {
                            DropdownMenuItem(
                                text = { Text(tr("API Keys နှင့် ဆက်တင်များ", "API Keys & Settings"), color = TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Settings, contentDescription = null, tint = EmberRed)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onOpenSettings()
                                },
                            )
                        }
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (showInlinePlayer && File(project.videoPath).exists()) {
                    InlineExoPreviewPlayer(
                        videoFile = File(project.videoPath),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                } else {
                    VideoThumbnailCard(
                        thumbnailPath = project.thumbnailPath,
                        durationLabel = VideoMetadataHelper.formatDuration(project.durationMs),
                        onPlayClick = { showInlinePlayer = true },
                        modifier = Modifier.testTag("pipeline_video_preview"),
                    )
                }

                // Real-time 5-Step Progress Dashboard Summary Card
                DarkStudioCard(
                    containerColor = CardSurfaceElevated,
                    borderColor = when {
                        activeError != null -> ErrorCrimson.copy(alpha = 0.6f)
                        isTranscribing || isTranslating || isGeneratingVoice || isRendering -> EmberRed.copy(alpha = 0.6f)
                        completedCount == allStatuses.size -> SuccessGreen.copy(alpha = 0.5f)
                        else -> SubtleBorder
                    },
                    modifier = Modifier.testTag("pipeline_progress_dashboard"),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tr("လုပ်ငန်းစဉ် တိုးတက်မှု (${completedCount}/${allStatuses.size})", "Pipeline Progress (${completedCount}/${allStatuses.size})"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                        )
                        Text(
                            text = "${(overallFraction * 100).toInt().coerceIn(0, 100)}%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (completedCount == allStatuses.size) SuccessGreen else EmberRed,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // Visual connected step dots across all steps
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val labels = if (isSubtitleMode) {
                            listOf("Import", "Transcribe", "Translate", "Render")
                        } else {
                            listOf("Import", "Transcribe", "Translate", "Voice", "Render")
                        }
                        allStatuses.forEachIndexed { idx, st ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when (st) {
                                                StepStatus.COMPLETED -> SuccessGreen
                                                StepStatus.IN_PROGRESS -> EmberRed
                                                StepStatus.ERROR -> ErrorCrimson
                                                StepStatus.READY -> CardSurface
                                                StepStatus.LOCKED -> CardSurface.copy(alpha = 0.5f)
                                            }
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    when (st) {
                                        StepStatus.COMPLETED -> Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                                        StepStatus.ERROR -> Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                                        else -> Text(
                                            text = "${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (st == StepStatus.IN_PROGRESS) Color.White else TextMuted,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = labels[idx],
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (st) {
                                        StepStatus.COMPLETED -> SuccessGreen
                                        StepStatus.IN_PROGRESS -> EmberRed
                                        StepStatus.ERROR -> ErrorCrimson
                                        else -> TextMuted
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { overallFraction.coerceIn(0f, 1f) },
                        color = if (completedCount == allStatuses.size) SuccessGreen else EmberRed,
                        trackColor = ObsidianBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                    if (activeError != null) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ErrorCrimsonBg,
                            border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = ErrorCrimson, modifier = Modifier.size(16.dp))
                                Text(
                                    text = activeError,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ErrorCrimson,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                // Step 1: Video Import
                PipelineStepCard(
                    stepNumber = 1,
                    title = tr("ဗီဒီယို ထည့်ရန်", "Import Video"),
                    status = step1Status,
                    subtitle = "${VideoMetadataHelper.formatDuration(project.durationMs)}  ${project.width} × ${project.height}  ${if (project.hasAudio) tr("အသံပါ", "Has audio") else tr("အသံမပါ", "No audio")}",
                    enabled = true,
                    onClick = {},
                    onLockedClick = null,
                    testTag = "step_card_1",
                )

                // Step 2: Transcription
                PipelineStepCard(
                    stepNumber = 2,
                    title = tr("စာသားဖော်ရန် (Transcription)", "Transcription"),
                    status = step2Status,
                    subtitle = when {
                        transcriptionError != null -> transcriptionError
                        step2Status == StepStatus.IN_PROGRESS && transcriptionStatusText.isNotBlank() -> transcriptionStatusText
                        step2Status == StepStatus.IN_PROGRESS -> tr("အသံထုတ်ယူနေပါသည်...", "Extracting audio...")
                        segmentCount > 0 -> tr("$segmentCount ကြောင်း • AssemblyAI", "$segmentCount lines • AssemblyAI")
                        else -> tr("AssemblyAI ဖြင့် အသံမှ စာသားဖော်မည်", "Transcribe speech with AssemblyAI")
                    },
                    enabled = true,
                    onClick = onOpenTranscription,
                    onLockedClick = null,
                    onCancel = if (isTranscribing) onCancelTranscription else null,
                    testTag = "step_card_2",
                )

                // Step 3: Translation
                PipelineStepCard(
                    stepNumber = 3,
                    title = tr("ဘာသာပြန်ရန် (Translation)", "Translation"),
                    status = step3Status,
                    subtitle = when {
                        translationError != null -> translationError
                        isTranslating && translationStatusText.isNotBlank() -> translationStatusText
                        isTranslating -> tr("ဘာသာပြန်နေပါသည်...", "Translating...")
                        else -> tr("မြန်မာ • Gemini / Manual", "Burmese • Gemini / Manual")
                    },
                    enabled = step3Status != StepStatus.LOCKED,
                    onClick = onOpenTranslation,
                    onLockedClick = {
                        Toast.makeText(
                            context,
                            trText(isBurmese, "Transcription အရင်ပြီးပါစေ", "Complete Transcription first"),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    onCancel = if (isTranslating) onCancelTranslation else null,
                    testTag = "step_card_3",
                )

                if (!isSubtitleMode) {
                    // Step 4: Voice Over (Dubbing Mode only)
                    val voiceName = VoiceProfile.byId(project.selectedVoiceId).displayName
                    PipelineStepCard(
                        stepNumber = 4,
                        title = tr("အသံသွင်းရန် (Voice Over)", "Voice Over"),
                        status = step4Status,
                        subtitle = when {
                            voiceOverError != null -> voiceOverError
                            isGeneratingVoice && voiceOverStatusText.isNotBlank() -> voiceOverStatusText
                            isGeneratingVoice -> tr("အသံသွင်းနေပါသည်...", "Generating voice...")
                            else -> "$voiceName (Kokoro / Edge / Clone)"
                        },
                        progressFraction = if (isGeneratingVoice && voiceOverProgressFraction > 0f) voiceOverProgressFraction else null,
                        enabled = step4Status != StepStatus.LOCKED,
                        onClick = onOpenVoiceOver,
                        onLockedClick = {
                            Toast.makeText(
                                context,
                                trText(isBurmese, "Translation အရင်ပြီးပါစေ", "Complete Translation first"),
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                        onCancel = if (isGeneratingVoice) onCancelVoiceOver else null,
                        testTag = "step_card_4",
                    )
                }

                // Step 4 (Subtitle Mode) or Step 5 (Dubbing Mode): Render
                PipelineStepCard(
                    stepNumber = if (isSubtitleMode) 4 else 5,
                    title = tr("ဗီဒီယိုထုတ်ရန် (Render)", "Render Video"),
                    status = step5Status,
                    subtitle = when {
                        renderError != null -> renderError
                        isRendering && renderStatusText.isNotBlank() -> "$renderStatusText ($renderPercent%)"
                        isRendering -> tr("ဗီဒီယို ထုတ်နေပါသည် ($renderPercent%)", "Rendering ($renderPercent%)")
                        isSubtitleMode -> tr("စာတန်းထိုး + မူရင်းအသံ ထိန်းသိမ်းမည်", "Burn subtitles + keep original audio")
                        else -> tr("Blur / စာတန်း / AAC အသံ ပေါင်းစပ်ထုတ်မည်", "Blur / subtitles / AAC voice mix")
                    },
                    progressFraction = if (isRendering) (renderPercent / 100f).coerceIn(0f, 1f) else null,
                    enabled = step5Status != StepStatus.LOCKED,
                    onClick = onOpenRender,
                    onLockedClick = {
                        val msg = when {
                            step2Status != StepStatus.COMPLETED -> trText(isBurmese, "Transcription အရင်ပြီးပါစေ", "Complete Transcription first")
                            step3Status != StepStatus.COMPLETED -> trText(isBurmese, "Translation အရင်ပြီးပါစေ", "Complete Translation first")
                            else -> trText(isBurmese, "Voice Over အရင်ပြီးပါစေ", "Complete Voice Over first")
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    },
                    onCancel = if (isRendering) onCancelRender else null,
                    testTag = if (isSubtitleMode) "step_card_4" else "step_card_5",
                )

                if (onOpenStoryboard != null && segmentCount > 0 && !isSubtitleMode) {
                    DarkStudioCard(
                        containerColor = SuccessGreen.copy(alpha = 0.10f),
                        borderColor = SuccessGreen.copy(alpha = 0.42f),
                        onClick = onOpenStoryboard,
                        modifier = Modifier.testTag("pipeline_storyboard_button"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(SuccessGreen.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VerifiedUser,
                                    contentDescription = null,
                                    tint = SuccessGreen,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("Storyboard Recap (Original Visuals)", "Storyboard Recap (Original Visuals)"),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = tr(
                                        "ဒီ project ရဲ့ မြန်မာအသံသွင်းကို ကိုယ်ပိုင်/AI ပုံရိပ်တွေနဲ့ မူပိုင်ခွင့်ကင်း MP4 ပြန်ထုတ်မည်",
                                        "Re-export this narration with original/licensed or AI illustrations",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun PipelineStepCard(
    stepNumber: Int,
    title: String,
    status: StepStatus,
    subtitle: String,
    enabled: Boolean,
    progressFraction: Float? = null,
    onClick: () -> Unit,
    onLockedClick: (() -> Unit)?,
    onCancel: (() -> Unit)? = null,
    testTag: String,
) {
    val borderColor = when (status) {
        StepStatus.IN_PROGRESS -> EmberRed.copy(alpha = 0.65f)
        StepStatus.ERROR -> ErrorCrimson.copy(alpha = 0.65f)
        StepStatus.COMPLETED -> SuccessGreen.copy(alpha = 0.35f)
        else -> SubtleBorder
    }

    DarkStudioCard(
        containerColor = if (enabled) CardSurface else CardSurface.copy(alpha = 0.6f),
        borderColor = borderColor,
        onClick = if (enabled) onClick else onLockedClick,
        modifier = Modifier.testTag(testTag),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            when (status) {
                                StepStatus.COMPLETED -> SuccessGreen
                                StepStatus.IN_PROGRESS -> EmberRed
                                StepStatus.READY -> CardSurfaceElevated
                                StepStatus.ERROR -> ErrorCrimsonBg
                                StepStatus.LOCKED -> CardSurfaceElevated
                            }
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    when (status) {
                        StepStatus.COMPLETED -> Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Completed",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                        StepStatus.ERROR -> Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = "Error",
                            tint = ErrorCrimson,
                            modifier = Modifier.size(20.dp),
                        )
                        StepStatus.LOCKED -> Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Locked",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                        else -> Text(
                            text = stepNumber.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (status == StepStatus.IN_PROGRESS) TextPrimary else TextSecondary,
                        )
                    }
                }

                Spacer(Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (enabled) TextPrimary else TextMuted,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            status == StepStatus.ERROR -> ErrorCrimson
                            enabled -> TextSecondary
                            else -> TextMuted
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.width(8.dp))

                when (status) {
                    StepStatus.COMPLETED -> SuccessStatusPill(tr("ပြီးဆုံး", "Completed"))
                    StepStatus.IN_PROGRESS -> StatusPill(
                        text = tr("လုပ်နေ", "Running"),
                        color = EmberRed,
                        backgroundColor = EmberSoft,
                    )
                    StepStatus.READY -> Surface(
                        shape = RoundedCornerShape(50),
                        color = CardSurfaceElevated,
                        border = BorderStroke(1.dp, SubtleBorder),
                    ) {
                        Text(
                            text = tr("ဖွင့်ရန်", "Open"),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    StepStatus.ERROR -> StatusPill(
                        text = tr("ပြန်စမ်းရန်", "Retry"),
                        color = ErrorCrimson,
                        backgroundColor = ErrorCrimsonBg,
                    )
                    StepStatus.LOCKED -> Surface(
                        shape = RoundedCornerShape(50),
                        color = CardSurfaceElevated,
                    ) {
                        Text(
                            text = tr("ပိတ်ထား", "Locked"),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            if (progressFraction != null) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progressFraction.coerceIn(0f, 1f) },
                    color = EmberRed,
                    trackColor = ObsidianBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
            }

            if (onCancel != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("${testTag}_cancel_button"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, tint = ErrorCrimson, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("ရပ်နားရန်", "Cancel"), color = ErrorCrimson)
                }
            }
        }
    }
}

@Composable
fun InlineExoPreviewPlayer(
    videoFile: File,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val player = remember(videoFile.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(videoFile)))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
        },
        modifier = modifier.background(Color.Black),
    )
}
