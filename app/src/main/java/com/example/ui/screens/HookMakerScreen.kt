package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ProjectEntity
import com.example.data.remote.HookClipPlan
import com.example.media.VideoMetadataHelper
import com.example.ui.HookMakerUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.TopStudioBar
import com.example.ui.i18n.tr
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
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
fun HookMakerScreen(
    uiState: HookMakerUiState,
    projects: List<ProjectEntity>,
    onBack: () -> Unit,
    onSelectProject: (ProjectEntity) -> Unit,
    onPickVideo: (Uri) -> Unit,
    onPickSrt: (Uri) -> Unit,
    onSelectTargetMinutes: (Int) -> Unit,
    onSelectColdOpenSeconds: (Int) -> Unit = {},
    onAnalyzeHooks: () -> Unit,
    onToggleClip: (String) -> Unit,
    onMoveClip: (fromIndex: Int, toIndex: Int) -> Unit,
    onToggleEndingCta: (Boolean) -> Unit = {},
    onUpdateEndingCtaText: (String) -> Unit = {},
    onSelectEndingCtaDurationSec: (Int) -> Unit = {},
    onToggleShortsSafeCap: (Boolean) -> Unit = {},
    onSelectHookMode: (com.example.data.remote.HookMode) -> Unit = {},
    onToggleShortsVertical: (Boolean) -> Unit = {},
    onTogglePopCaptions: (Boolean) -> Unit = {},
    onAdjustDramaClip: (startMs: Long, durationMs: Long) -> Unit = { _, _ -> },
    onExportTrailer: () -> Unit,
    onCancelExport: () -> Unit,
    onReset: () -> Unit,
    onClearMessages: () -> Unit,
) {
    val context = LocalContext.current
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            onPickVideo(uri)
        }
    }
    val srtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPickSrt(uri)
    }

    val isColdOpen = uiState.hookMode == com.example.data.remote.HookMode.COLD_OPEN
    val isDramaShort = uiState.hookMode == com.example.data.remote.HookMode.DRAMA_SHORT
    val isSingleSelectMode = isColdOpen || isDramaShort
    val enabledClips = uiState.clips.filter { it.enabled }
    val selectedHookClip = enabledClips.firstOrNull()
    val selectedTotalMs = enabledClips.sumOf { it.durationMs }
    val targetTotalMs = uiState.targetMinutes * 60_000L
    val shortsCapActive = !isSingleSelectMode && uiState.shortsSafeCap && uiState.targetMinutes <= 3
    val effectiveTargetMs = if (shortsCapActive) minOf(targetTotalMs, 175_000L) else targetTotalMs
    val effectiveExportMs = when {
        isColdOpen && selectedHookClip != null -> selectedHookClip.durationMs + uiState.sourceDurationMs
        isDramaShort && selectedHookClip != null -> selectedHookClip.durationMs
        shortsCapActive -> minOf(selectedTotalMs, 175_000L)
        else -> selectedTotalMs
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = tr("Hook Trailer Mode (Teaser)", "Hook Trailer Mode"),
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
                if (uiState.errorMessage != null) {
                    item {
                        ErrorBanner(
                            message = uiState.errorMessage,
                            onDismiss = onClearMessages,
                        )
                    }
                }

                // Intro Banner
                item {
                    DarkStudioCard(
                        containerColor = CardSurfaceElevated,
                        borderColor = WarningAmber.copy(alpha = 0.42f),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(WarningAmber.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MovieFilter,
                                    contentDescription = null,
                                    tint = WarningAmber,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr(
                                        "Recap ထဲက အကောင်းဆုံး Hook အခန်းများ ရွေးထုတ်မယ်",
                                        "Auto-Cut High-Tension Hook Trailer",
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = tr(
                                        "ပြီးသား Recap ဗီဒီယိုထဲက လူစိတ်ဝင်စားဆုံးအပိုင်းတွေကို AI နဲ့ ရွေးပြီး ၅ မိနစ်စာ ကြော်ငြာ (Trailer) ထုတ်ပေးပါတယ်။",
                                        "AI selects thrilling non-spoiler moments and stream-copies them into a teaser MP4.",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                }

                // Source Selection Card
                item {
                    DarkStudioCard {
                        Text(
                            text = tr("၁။ ဗီဒီယို ရွေးချယ်ရန်", "1. Choose Source Video"),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(10.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { videoPicker.launch(arrayOf("video/*")) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("hook_pick_video_button"),
                            ) {
                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = EmberRed, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("MP4 ရွေးရန်", "Pick MP4"), color = TextPrimary)
                            }
                            OutlinedButton(
                                onClick = { srtPicker.launch(arrayOf("*/*")) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("hook_pick_srt_button"),
                            ) {
                                Icon(Icons.Rounded.Subtitles, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("SRT ထည့် (Optional)", "Add SRT"), color = TextPrimary)
                            }
                        }

                        if (projects.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = tr("သို့မဟုတ် လက်ရှိ Project ထဲမှ ရွေးပါ:", "Or pick an existing project:"),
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
                                projects.take(8).forEach { proj ->
                                    val selected = uiState.sourceProjectId == proj.id
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) EmberSoft else CardSurface,
                                        border = BorderStroke(1.dp, if (selected) EmberRed else SubtleBorder),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onSelectProject(proj) }
                                            .testTag("hook_project_${proj.id}"),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = proj.name.take(24),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (selected) TextPrimary else TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (uiState.sourceTitle.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CardSurface,
                                border = BorderStroke(1.dp, SuccessGreenBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = uiState.sourceTitle,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = tr(
                                            "ကြာချိန်: ${VideoMetadataHelper.formatDuration(uiState.sourceDurationMs)} · စာတန်း: ${uiState.subtitleCueCount} ကြောင်း",
                                            "Duration: ${VideoMetadataHelper.formatDuration(uiState.sourceDurationMs)} · ${uiState.subtitleCueCount} subtitle cues",
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SuccessGreen,
                                    )
                                }
                            }
                        }
                    }
                }

                // Target Duration, Style Mode & Analyze Button
                item {
                    DarkStudioCard {
                        Text(
                            text = tr("၂။ အတိုပြုလုပ်မည့် ပုံစံ & အချိန်", "2. Short Recap Mode & Duration"),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(10.dp))

                        // Mode selector: Cold-Open Hook, Drama Highlight Short (9:16), Story Short, Teaser Trailer
                        val coldOpenActive = uiState.hookMode == com.example.data.remote.HookMode.COLD_OPEN
                        val dramaShortActive = uiState.hookMode == com.example.data.remote.HookMode.DRAMA_SHORT
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (coldOpenActive) EmberRed else CardSurface,
                            border = BorderStroke(1.dp, if (coldOpenActive) EmberRed else SubtleBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectHookMode(com.example.data.remote.HookMode.COLD_OPEN) }
                                .testTag("hook_mode_${com.example.data.remote.HookMode.COLD_OPEN.id}"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = if (coldOpenActive) Color.White else EmberRed,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = tr("အဖွင့် Hook + ဗီဒီယိုအပြည့် (Cold-Open)", "Cold-Open Hook + Full Video"),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (coldOpenActive) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (coldOpenActive) TextPrimary else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (dramaShortActive) EmberRed else CardSurface,
                            border = BorderStroke(1.dp, if (dramaShortActive) EmberRed else WarningAmber.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectHookMode(com.example.data.remote.HookMode.DRAMA_SHORT) }
                                .testTag("hook_mode_${com.example.data.remote.HookMode.DRAMA_SHORT.id}"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MovieFilter,
                                    contentDescription = null,
                                    tint = if (dramaShortActive) Color.White else WarningAmber,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = tr("ဒရာမာအဖြစ်ဆုံး အခန်းဖြတ် (9:16 Short)", "Best Drama Scene Cut (9:16 Short)"),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (dramaShortActive) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (dramaShortActive) TextPrimary else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                com.example.data.remote.HookMode.STORY_SHORT to tr("ဇာတ်လမ်းမပျက် အတို", "Story Short"),
                                com.example.data.remote.HookMode.TEASER to tr("Teaser / Cliffhanger", "Teaser Trailer"),
                            ).forEach { (mode, label) ->
                                val active = uiState.hookMode == mode
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (active) EmberRed else CardSurface,
                                    border = BorderStroke(1.dp, if (active) EmberRed else SubtleBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onSelectHookMode(mode) }
                                        .testTag("hook_mode_${mode.id}"),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            color = if (active) TextPrimary else TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = when (uiState.hookMode) {
                                com.example.data.remote.HookMode.COLD_OPEN -> tr(
                                    "ဗီဒီယိုထဲက ဒရာမာအဆန်ဆုံး၊ ရင်ခုန်စရာအကောင်းဆုံး အခန်းလေးတစ်ခုကို ရွေးပြီး အစဆုံးမှာ စက္ကန့်အနည်းငယ် ပြပါမယ် — Hook ပြီးရင် ဗီဒီယိုအစ (0:00) ကနေ ပုံမှန်အတိုင်း ပြန်ဆက်ပြပါမယ်။",
                                    "Picks the single most dramatic moment and plays it first for a few seconds, then jumps back to 0:00 and plays the full video normally.",
                                )
                                com.example.data.remote.HookMode.DRAMA_SHORT -> tr(
                                    "အပိုင်းတွေ မဆက်ဘဲ ဗီဒီယိုထဲက ဒရာမာအဖြစ်ဆုံး အခန်းတစ်ခုတည်းကိုသာ ဆက်တိုက်ဖြတ်ပြီး (ဥပမာ 50:00 နားက 3 မိနစ်စာ) 9:16 ဒေါင်လိုက် Short ထုတ်ပေးပါမယ်။",
                                    "Cuts ONE continuous dramatic scene (no stitching — e.g. 3 minutes from minute 50) directly as a vertical 9:16 Short.",
                                )
                                com.example.data.remote.HookMode.STORY_SHORT -> tr(
                                    "Recap အရှည်ထဲက အဖွင့်ဟွတ်ခ် + အဓိကဇာတ်လမ်းအဆင့်ဆင့် + အဆုံးသတ်ကို သဘာဝကျကျ မပျက်ဘဲ ဆွဲဆောင်မှုရှိတဲ့ အတိုပြန်စီပေးပါမယ်။",
                                    "Condenses your long recap into a natural, chronological mini-story (Hook → Setup → Twist → Ending).",
                                )
                                com.example.data.remote.HookMode.TEASER -> tr(
                                    "Spoiler မပါဘဲ လူစိတ်ဝင်စားဆုံး အခန်းများကို ကြော်ငြာ (Trailer) ပုံစံ ရွေးထုတ်ပေးပါမယ်။",
                                    "Selects gripping non-spoiler moments ordered like a cliffhanger trailer.",
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(10.dp))
                        if (isColdOpen) {
                            Text(
                                text = tr("အဖွင့် Hook ပြသချိန်", "Opening Hook Duration"),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                                modifier = Modifier.padding(bottom = 6.dp),
                            )
                            val hookSecondsOptions = listOf(5, 8, 10, 15)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                hookSecondsOptions.forEach { sec ->
                                    val active = uiState.coldOpenHookSeconds == sec
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (active) EmberRed else CardSurface,
                                        border = BorderStroke(1.dp, if (active) EmberRed else SubtleBorder),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { onSelectColdOpenSeconds(sec) }
                                            .testTag("hook_cold_open_sec_$sec"),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = tr("$sec စက္ကန့်", "${sec}s"),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                color = if (active) TextPrimary else TextSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            val durations = listOf(1, 2, 3, 5, 7, 10)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                durations.forEach { mins ->
                                    val active = uiState.targetMinutes == mins
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (active) EmberRed else CardSurface,
                                        border = BorderStroke(1.dp, if (active) EmberRed else SubtleBorder),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { onSelectTargetMinutes(mins) }
                                            .testTag("hook_duration_$mins"),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = tr("$mins မိနစ်", "$mins min"),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                color = if (active) TextPrimary else TextSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                            if (uiState.targetMinutes <= 3) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = tr("YouTube Shorts Safe (≤ 2:55)", "YouTube Shorts Safe (≤ 2:55)"),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextPrimary,
                                        )
                                        Text(
                                            text = tr(
                                                "3:00 မကျော်အောင် အလိုအလျောက် ကန့်သတ်ပေးမည်",
                                                "Caps output at 2:55 so it always qualifies as a Short",
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Switch(
                                        checked = uiState.shortsSafeCap,
                                        onCheckedChange = onToggleShortsSafeCap,
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = SuccessGreen,
                                        ),
                                        modifier = Modifier.testTag("hook_shorts_cap_switch"),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        // Viral Shorts Format & Bold Pop Captions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("9:16 Vertical Shorts ပုံစံ", "9:16 Vertical Shorts Format"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = tr(
                                        "YouTube Shorts / TikTok အတွက် 720×1280 ဒေါင်လိုက်ထုတ်မည်",
                                        "Exports 720×1280 vertical Short (no faces cropped)",
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = uiState.shortsVertical916,
                                onCheckedChange = onToggleShortsVertical,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = EmberRed,
                                ),
                                modifier = Modifier.testTag("hook_vertical_916_switch"),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("Bold Pop စာတန်း (Shorts Style)", "Bold Pop Captions (Shorts Style)"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = tr(
                                        "SRT / Project စာတန်းကို အဖြူရောင် Outline အကြီးဖြင့် အောက်မှာ ပြမည်",
                                        "Punchy white outlined pop-in captions synced to each clip",
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (uiState.subtitleCueCount > 0) TextSecondary else WarningAmber,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = uiState.burnPopCaptions,
                                enabled = uiState.subtitleCueCount > 0,
                                onCheckedChange = onTogglePopCaptions,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = EmberRed,
                                ),
                                modifier = Modifier.testTag("hook_pop_captions_switch"),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        if (uiState.isAnalyzing) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(color = EmberRed, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text(
                                    text = uiState.statusText.ifBlank { tr("AI နဲ့ Hook အခန်းများ ရှာနေသည်...", "Analyzing hooks with AI...") },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                )
                            }
                        } else {
                            EmberGradientButton(
                                text = when {
                                    isDramaShort -> tr("AI နဲ့ ဒရာမာအဖြစ်ဆုံး အခန်းရှာမည် (9:16)", "Find Best Drama Scene (9:16)")
                                    isColdOpen -> tr("AI နဲ့ ဒရာမာအဆန်ဆုံး Hook ရှာမည်", "Find Best Dramatic Hook")
                                    else -> tr("AI နဲ့ Hook အခန်းများ ရွေးမည်", "Analyze & Pick Hook Clips")
                                },
                                icon = Icons.Rounded.AutoAwesome,
                                enabled = uiState.sourceUri != null && !uiState.isExporting,
                                onClick = onAnalyzeHooks,
                                testTag = "hook_analyze_button",
                            )
                        }
                        if (uiState.planNote.isNotBlank() && !uiState.isAnalyzing) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = uiState.planNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.usedFallbackPlan) WarningAmber else SuccessGreen,
                            )
                        }
                    }
                }

                // Hook Clips List Header
                if (uiState.clips.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = when {
                                    isColdOpen -> tr("၃။ အဖွင့် Hook အခန်း ရွေးချယ်ရန် (၁ ခု)", "3. Pick 1 Opening Hook Clip")
                                    isDramaShort -> tr("၃။ ဒရာမာအခန်း တစ်ခုတည်း ရွေးရန် (9:16 Short)", "3. Pick 1 Drama Scene (9:16 Short)")
                                    else -> tr("၃။ ရွေးချယ်ထားသော အခန်းများ (${enabledClips.size})", "3. Selected Hook Clips (${enabledClips.size})")
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = EmberSoft,
                            ) {
                                Text(
                                    text = when {
                                        isColdOpen && selectedHookClip != null ->
                                            "${selectedHookClip.durationMs / 1000L}s + ${VideoMetadataHelper.formatDuration(uiState.sourceDurationMs)}"
                                        isDramaShort && selectedHookClip != null ->
                                            "${VideoMetadataHelper.formatDuration(selectedHookClip.durationMs)} · 9:16"
                                        else ->
                                            "${VideoMetadataHelper.formatDuration(effectiveExportMs)} / ${VideoMetadataHelper.formatDuration(effectiveTargetMs)}"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmberRed,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        if (isColdOpen && selectedHookClip != null) {
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = CardSurface,
                                border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = tr("ထွက်ရှိမည့် အစီအစဉ် (Playback Order)", "Output Playback Order"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                    )
                                    Text(
                                        text = "① Hook (${VideoMetadataHelper.formatDuration(selectedHookClip.startMs)} → ${VideoMetadataHelper.formatDuration(selectedHookClip.endMs)}, ${selectedHookClip.durationMs / 1000L}s)  ➜  ② " +
                                            tr("ဗီဒီယိုအပြည့် (0:00 → ${VideoMetadataHelper.formatDuration(uiState.sourceDurationMs)})", "Full Video (0:00 → ${VideoMetadataHelper.formatDuration(uiState.sourceDurationMs)})"),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary,
                                    )
                                }
                            }
                        }
                        if (isDramaShort && selectedHookClip != null && uiState.sourceDurationMs > 15_000L) {
                            Spacer(Modifier.height(8.dp))
                            val clipDurMs = selectedHookClip.durationMs.coerceIn(15_000L, minOf(uiState.sourceDurationMs, 10 * 60_000L))
                            val maxStartMs = (uiState.sourceDurationMs - clipDurMs).coerceAtLeast(1_000L)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = CardSurface,
                                border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = tr("ဖြတ်မည့်အပိုင်း (အပိုင်းမဆက် · 9:16)", "Single Continuous Cut (9:16)"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = WarningAmber,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "${VideoMetadataHelper.formatDuration(selectedHookClip.startMs)} → ${VideoMetadataHelper.formatDuration(selectedHookClip.endMs)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Slider(
                                        value = selectedHookClip.startMs.toFloat().coerceIn(0f, maxStartMs.toFloat()),
                                        onValueChange = { newStart ->
                                            onAdjustDramaClip(newStart.toLong(), clipDurMs)
                                        },
                                        valueRange = 0f..maxStartMs.toFloat(),
                                        colors = SliderDefaults.colors(
                                            thumbColor = EmberRed,
                                            activeTrackColor = EmberRed,
                                            inactiveTrackColor = CardSurfaceElevated,
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("hook_drama_start_slider"),
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        listOf(
                                            "-1m" to -60_000L,
                                            "-10s" to -10_000L,
                                            "+10s" to 10_000L,
                                            "+1m" to 60_000L,
                                        ).forEach { (label, deltaMs) ->
                                            OutlinedButton(
                                                onClick = {
                                                    onAdjustDramaClip(selectedHookClip.startMs + deltaMs, clipDurMs)
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, SubtleBorder),
                                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("hook_drama_nudge_${label.replace('-', 'm').replace('+', 'p')}"),
                                            ) {
                                                Text(label, style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    itemsIndexed(uiState.clips, key = { _, c -> c.id }) { idx, clip ->
                        HookClipCard(
                            index = idx,
                            totalCount = uiState.clips.size,
                            clip = clip,
                            singleSelectMode = isSingleSelectMode,
                            onToggle = { onToggleClip(clip.id) },
                            onMoveUp = { onMoveClip(idx, idx - 1) },
                            onMoveDown = { onMoveClip(idx, idx + 1) },
                        )
                    }

                    // Ending Call-to-Action Card (auto-burned onto final seconds of Teaser / Story Short / Drama Short)
                    if (!isColdOpen) item {
                        DarkStudioCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr("အဆုံးစာတန်း ထည့်မည် (Ending CTA)", "Ending Call-to-Action Text"),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                    )
                                    Text(
                                        text = tr(
                                            "Hook အဆုံး ${uiState.endingCtaDurationSec} စက္ကန့်မှာ Full Recap သွားကြည့်ရန် စာတန်းထိုးပေးမည်",
                                            "Shows a banner in the last ${uiState.endingCtaDurationSec}s directing viewers to your Full Recap",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Switch(
                                    checked = uiState.endingCtaEnabled,
                                    onCheckedChange = onToggleEndingCta,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = EmberRed,
                                    ),
                                    modifier = Modifier.testTag("hook_ending_cta_switch"),
                                )
                            }

                            AnimatedVisibility(visible = uiState.endingCtaEnabled) {
                                Column(
                                    modifier = Modifier.padding(top = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedTextField(
                                        value = uiState.endingCtaText,
                                        onValueChange = onUpdateEndingCtaText,
                                        label = { Text(tr("အဆုံးမှာ ပြမည့်စာသား", "Ending banner text")) },
                                        singleLine = false,
                                        maxLines = 2,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = EmberRed,
                                            unfocusedBorderColor = SubtleBorder,
                                            focusedTextColor = TextPrimary,
                                            unfocusedTextColor = TextPrimary,
                                            cursorColor = EmberRed,
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("hook_ending_cta_input"),
                                    )

                                    // One-tap Burmese CTA presets
                                    val presets = listOf(
                                        tr("Channel ပေါ်နှိပ်", "Tap Channel") to "အပြည့်အစုံ ကြည့်ရန် Channel ပေါ်နှိပ်ပါ",
                                        tr("Related Video", "Related Video") to "အပြည့်အစုံ ကြည့်ရန် အောက်က Related Video ကိုနှိပ်ပါ",
                                        tr("Full Recap", "Full Recap") to "ဇာတ်လမ်းအပြည့်အစုံကို Channel ထဲမှာ တင်ထားပါတယ်",
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        presets.forEachIndexed { idx, (label, value) ->
                                            val active = uiState.endingCtaText.trim() == value
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (active) EmberSoft else CardSurface,
                                                border = BorderStroke(1.dp, if (active) EmberRed else SubtleBorder),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { onUpdateEndingCtaText(value) }
                                                    .testTag("hook_cta_preset_$idx"),
                                            ) {
                                                Box(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = label,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = if (active) EmberRed else TextSecondary,
                                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = tr("ပြသချိန်:", "Duration:"),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TextSecondary,
                                        )
                                        listOf(2, 3, 4, 5).forEach { sec ->
                                            val active = uiState.endingCtaDurationSec == sec
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (active) EmberRed else CardSurface,
                                                border = BorderStroke(1.dp, if (active) EmberRed else SubtleBorder),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { onSelectEndingCtaDurationSec(sec) }
                                                    .testTag("hook_cta_duration_$sec"),
                                            ) {
                                                Box(
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = "${sec}s",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                        color = if (active) TextPrimary else TextSecondary,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Live cinematic preview matching exported gradient banner
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        Color(0xF0201016),
                                                        Color(0xF2100E14),
                                                        Color(0xF01C1012),
                                                    )
                                                )
                                            )
                                            .border(
                                                width = 1.5.dp,
                                                brush = Brush.horizontalGradient(
                                                    listOf(EmberRed, WarningAmber, EmberRed)
                                                ),
                                                shape = RoundedCornerShape(16.dp),
                                            )
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = Color(0xD7DC352F),
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.PlayArrow,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(14.dp),
                                                    )
                                                    Text(
                                                        text = "FULL RECAP",
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        letterSpacing = 0.8.sp,
                                                        color = WarningAmber,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = uiState.endingCtaText.ifBlank {
                                                    tr("အပြည့်အစုံ ကြည့်ရန် Channel ပေါ်နှိပ်ပါ", "Tap channel to watch Full Recap")
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Export Action Card
                    item {
                        DarkStudioCard {
                            if (uiState.isExporting) {
                                Text(
                                    text = uiState.statusText.ifBlank { tr("Hook Trailer ထုတ်လုပ်နေသည်...", "Building Hook Trailer...") },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                )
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
                                        .testTag("hook_cancel_export_button"),
                                ) {
                                    Text(tr("ရပ်နားရန်", "Cancel Export"), color = TextPrimary)
                                }
                            } else {
                                if (shortsCapActive && selectedTotalMs > 175_000L) {
                                    Text(
                                        text = tr(
                                            "Shorts Safe ဖွင့်ထားသဖြင့် 2:55 အထိ အလိုအလျောက် ချုံ့ထုတ်ပေးမည်",
                                            "Shorts Safe is ON — output will be trimmed cleanly to 2:55",
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = WarningAmber,
                                        modifier = Modifier.padding(bottom = 8.dp),
                                    )
                                }
                                EmberGradientButton(
                                    text = when {
                                        isDramaShort -> tr(
                                            "ဒရာမာ 9:16 Short ထုတ်မည် (${VideoMetadataHelper.formatDuration(effectiveExportMs)})",
                                            "Export 9:16 Drama Short (${VideoMetadataHelper.formatDuration(effectiveExportMs)})",
                                        )
                                        isColdOpen -> tr(
                                            "အဖွင့် Hook + ဗီဒီယိုအပြည့် ထုတ်မည် (${VideoMetadataHelper.formatDuration(effectiveExportMs)})",
                                            "Export Hook + Full Video (${VideoMetadataHelper.formatDuration(effectiveExportMs)})",
                                        )
                                        else -> tr(
                                            "Hook Trailer MP4 ထုတ်မည် (${VideoMetadataHelper.formatDuration(effectiveExportMs)})",
                                            "Export Hook Trailer MP4 (${VideoMetadataHelper.formatDuration(effectiveExportMs)})",
                                        )
                                    },
                                    icon = Icons.Rounded.MovieFilter,
                                    enabled = enabledClips.isNotEmpty(),
                                    onClick = onExportTrailer,
                                    testTag = "hook_export_button",
                                )
                            }
                        }
                    }
                }

                // Completed Trailer Card
                if (uiState.outputResult != null) {
                    val result = uiState.outputResult
                    item {
                        DarkStudioCard(
                            containerColor = SuccessGreenBg,
                            borderColor = SuccessGreenBorder,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(28.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = when {
                                            isDramaShort -> tr("ဒရာမာအခန်း 9:16 Short အဆင်သင့်ဖြစ်ပါပြီ!", "9:16 Drama Short Saved!")
                                            isColdOpen -> tr("Cold-Open Hook + ဗီဒီယိုအပြည့် အဆင်သင့်ဖြစ်ပါပြီ!", "Cold-Open Hook Video Saved!")
                                            else -> tr("Hook Trailer အဆင်သင့်ဖြစ်ပါပြီ!", "Hook Trailer Saved!")
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                    )
                                    Text(
                                        text = "Movies/RecapStudio/${result.fileName} · ${VideoMetadataHelper.formatDuration(result.totalDurationMs)} (${result.clipCount} clips)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SuccessGreen,
                                    )
                                }
                            }
                            if (!isColdOpen) {
                                Spacer(Modifier.height(8.dp))
                                val isShortsReady = result.totalDurationMs <= 180_000L
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isShortsReady) SuccessGreen.copy(alpha = 0.16f) else WarningAmber.copy(alpha = 0.16f),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isShortsReady) SuccessGreenBorder else WarningAmber.copy(alpha = 0.5f),
                                    ),
                                ) {
                                    Text(
                                        text = if (isShortsReady) {
                                            tr("YouTube Shorts Ready ✓ (3:00 အောက်)", "YouTube Shorts Ready ✓ (≤ 3:00)")
                                        } else {
                                            tr("Long Video (> 3:00) — Short တင်လိုလျှင် Shorts Safe ဖွင့်ထုတ်ပါ", "Long Video (> 3:00) — Enable Shorts Safe for Shorts")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isShortsReady) SuccessGreen else WarningAmber,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            val baseRecapTitle = uiState.sourceTitle.substringBeforeLast('.').ifBlank { "Full Recap" }
                            val pinnedCommentText = tr(
                                "ဇာတ်လမ်းအပြည့်အစုံ ($baseRecapTitle) ကို Channel ထဲမှာ ဝင်ကြည့်လို့ရပါတယ် 🎬🔥",
                                "Watch the full recap ($baseRecapTitle) on our channel 🎬🔥",
                            )
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("Pinned Comment", pinnedCommentText))
                                    Toast.makeText(
                                        context,
                                        "Pinned Comment ကူးယူပြီးပါပြီ",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("hook_copy_pinned_comment_button"),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Pinned Comment ကူးယူရန်", "Copy Pinned Comment"), color = TextPrimary)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                EmberGradientButton(
                                    text = tr("ဖွင့်ကြည့်မည်", "Play Trailer"),
                                    icon = Icons.Rounded.PlayArrow,
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(result.uri, "video/mp4")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        runCatching { context.startActivity(intent) }
                                    },
                                    modifier = Modifier.weight(1f),
                                    testTag = "hook_play_output_button",
                                )
                                OutlinedButton(
                                    onClick = onReset,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("hook_reset_button"),
                                ) {
                                    Text(tr("အသစ်လုပ်မည်", "New"), color = TextPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HookClipCard(
    index: Int,
    totalCount: Int,
    clip: HookClipPlan,
    singleSelectMode: Boolean = false,
    onToggle: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (clip.enabled) CardSurface else CardSurface.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, if (clip.enabled) EmberRed.copy(alpha = 0.55f) else SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(if (singleSelectMode) Modifier.clickable(onClick = onToggle) else Modifier),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (singleSelectMode) {
                RadioButton(
                    selected = clip.enabled,
                    onClick = onToggle,
                    colors = RadioButtonDefaults.colors(selectedColor = EmberRed, unselectedColor = TextMuted),
                    modifier = Modifier.testTag("hook_clip_toggle_$index"),
                )
            } else {
                Checkbox(
                    checked = clip.enabled,
                    onCheckedChange = { onToggle() },
                    colors = CheckboxDefaults.colors(checkedColor = EmberRed, uncheckedColor = TextMuted),
                    modifier = Modifier.testTag("hook_clip_toggle_$index"),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "#${index + 1} · ${VideoMetadataHelper.formatDuration(clip.startMs)} – ${VideoMetadataHelper.formatDuration(clip.endMs)} (${clip.durationMs / 1000L}s)",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (clip.enabled) EmberRed else TextMuted,
                        fontWeight = FontWeight.Bold,
                    )
                    if (singleSelectMode && index == 0) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = EmberSoft,
                        ) {
                            Text(
                                text = tr("အကြံပြု", "Best"),
                                style = MaterialTheme.typography.labelSmall,
                                color = EmberRed,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    text = clip.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (clip.reason.isNotBlank()) {
                    Text(
                        text = clip.reason,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!singleSelectMode) {
                Column {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = index > 0,
                        modifier = Modifier.testTag("hook_clip_up_$index"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "Move clip up",
                            tint = if (index > 0) TextPrimary else TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = index < totalCount - 1,
                        modifier = Modifier.testTag("hook_clip_down_$index"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowDownward,
                            contentDescription = "Move clip down",
                            tint = if (index < totalCount - 1) TextPrimary else TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
