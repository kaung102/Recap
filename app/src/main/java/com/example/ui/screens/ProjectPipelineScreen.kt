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
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
    onBack: () -> Unit,
    onOpenTranscription: () -> Unit,
    onOpenTranslation: () -> Unit,
    onOpenVoiceOver: () -> Unit,
    onOpenRender: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val isBurmese = LocalIsBurmese.current
    val isSubtitleMode = project.isSubtitleMode()
    var menuExpanded by remember { mutableStateOf(false) }
    var showInlinePlayer by remember { mutableStateOf(false) }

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

                Spacer(Modifier.height(2.dp))

                // Step 1: Video Import
                PipelineStepCard(
                    stepNumber = 1,
                    title = tr("ဗီဒီယို ထည့်ရန်", "Import Video"),
                    status = StepStatus.valueOf(project.step1Status),
                    subtitle = "${VideoMetadataHelper.formatDuration(project.durationMs)}  ${project.width} × ${project.height}  ${if (project.hasAudio) tr("အသံပါ", "Has audio") else tr("အသံမပါ", "No audio")}",
                    enabled = true,
                    onClick = {},
                    onLockedClick = null,
                    testTag = "step_card_1",
                )

                // Step 2: Transcription
                val step2Status = StepStatus.valueOf(project.step2Status)
                PipelineStepCard(
                    stepNumber = 2,
                    title = tr("စာသားဖော်ရန် (Transcription)", "Transcription"),
                    status = step2Status,
                    subtitle = when {
                        step2Status == StepStatus.IN_PROGRESS && transcriptionStatusText.isNotBlank() -> transcriptionStatusText
                        step2Status == StepStatus.IN_PROGRESS -> tr("အသံထုတ်ယူနေပါသည်...", "Extracting audio...")
                        segmentCount > 0 -> tr("$segmentCount ကြောင်း • AssemblyAI", "$segmentCount lines • AssemblyAI")
                        else -> tr("AssemblyAI ဖြင့် အသံမှ စာသားဖော်မည်", "Transcribe speech with AssemblyAI")
                    },
                    enabled = true,
                    onClick = onOpenTranscription,
                    onLockedClick = null,
                    testTag = "step_card_2",
                )

                // Step 3: Translation
                val step3Status = StepStatus.valueOf(project.step3Status)
                PipelineStepCard(
                    stepNumber = 3,
                    title = tr("ဘာသာပြန်ရန် (Translation)", "Translation"),
                    status = step3Status,
                    subtitle = tr("မြန်မာ • Gemini / Manual", "Burmese • Gemini / Manual"),
                    enabled = step3Status != StepStatus.LOCKED,
                    onClick = onOpenTranslation,
                    onLockedClick = {
                        Toast.makeText(
                            context,
                            trText(isBurmese, "Transcription အရင်ပြီးပါစေ", "Complete Transcription first"),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    testTag = "step_card_3",
                )

                if (!isSubtitleMode) {
                    // Step 4: Voice Over (Dubbing Mode only)
                    val step4Status = StepStatus.valueOf(project.step4Status)
                    val voiceName = VoiceProfile.byId(project.selectedVoiceId).displayName
                    PipelineStepCard(
                        stepNumber = 4,
                        title = tr("အသံသွင်းရန် (Voice Over)", "Voice Over"),
                        status = step4Status,
                        subtitle = "$voiceName (Nara Mini / Edge / Clone)",
                        enabled = step4Status != StepStatus.LOCKED,
                        onClick = onOpenVoiceOver,
                        onLockedClick = {
                            Toast.makeText(
                                context,
                                trText(isBurmese, "Translation အရင်ပြီးပါစေ", "Complete Translation first"),
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                        testTag = "step_card_4",
                    )
                }

                // Step 4 (Subtitle Mode) or Step 5 (Dubbing Mode): Render
                val step5Status = StepStatus.valueOf(project.step5Status)
                PipelineStepCard(
                    stepNumber = if (isSubtitleMode) 4 else 5,
                    title = tr("ဗီဒီယိုထုတ်ရန် (Render)", "Render Video"),
                    status = step5Status,
                    subtitle = if (isSubtitleMode) {
                        tr("စာတန်းထိုး + မူရင်းအသံ ထိန်းသိမ်းမည်", "Burn subtitles + keep original audio")
                    } else {
                        tr("Blur / စာတန်း / AAC အသံ ပေါင်းစပ်ထုတ်မည်", "Blur / subtitles / AAC voice mix")
                    },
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
                    testTag = if (isSubtitleMode) "step_card_4" else "step_card_5",
                )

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
    onClick: () -> Unit,
    onLockedClick: (() -> Unit)?,
    testTag: String,
) {
    val borderColor = when (status) {
        StepStatus.IN_PROGRESS -> EmberRed.copy(alpha = 0.6f)
        StepStatus.COMPLETED -> SubtleBorder
        else -> SubtleBorder
    }

    DarkStudioCard(
        containerColor = if (enabled) CardSurface else CardSurface.copy(alpha = 0.6f),
        borderColor = borderColor,
        onClick = if (enabled) onClick else onLockedClick,
        modifier = Modifier.testTag(testTag),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Leading step icon/circle
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        when (status) {
                            StepStatus.COMPLETED -> EmberRed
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
                        tint = TextPrimary,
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
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled) TextSecondary else TextMuted,
                )
            }

            Spacer(Modifier.width(8.dp))

            when (status) {
                StepStatus.COMPLETED -> SuccessStatusPill(tr("ပြီးဆုံး", "Completed"))
                StepStatus.IN_PROGRESS -> StatusPill(
                    text = tr("လုပ်နေ", "In Progress"),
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
                    text = tr("အမှား", "Error"),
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
