package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.ApiKeySettings
import com.example.data.local.DEFAULT_VOXCPM2_SERVER_URL
import com.example.tts.SavedVoiceClone
import com.example.ui.VoiceOverUiState
import com.example.ui.i18n.tr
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
import java.io.File
import java.util.Locale

@Composable
fun VoxCpm2Section(
    settings: ApiKeySettings,
    uiState: VoiceOverUiState,
    hasSegments: Boolean,
    generatedCount: Int,
    totalCount: Int = 0,
    onImportSampleUri: (Uri) -> Unit,
    onStartRecordSample: () -> Unit,
    onStopRecordSample: () -> Unit,
    onClearSample: () -> Unit,
    onTogglePlaySample: (String) -> Unit,
    onSaveConfig: (
        serverUrl: String,
        hfToken: String,
        controlInstruction: String,
        promptText: String,
        usePromptText: Boolean,
        denoise: Boolean,
        cfgValue: Float,
    ) -> Unit,
    onTestConnection: () -> Unit,
    onPreviewVoxCpm: () -> Unit,
    onGenerateAll: (forceRegenerate: Boolean) -> Unit,
    onCancelGenerate: () -> Unit,
    onToggleSteadyPace: (Boolean) -> Unit,
    onSelectConcurrency: (Int) -> Unit,
    onToggleSkipExisting: (Boolean) -> Unit,
    onToggleNormalizeLoudness: (Boolean) -> Unit,
    onSaveVoiceClone: (String) -> Unit,
    onApplySavedClone: (SavedVoiceClone) -> Unit,
    onDeleteSavedClone: (SavedVoiceClone) -> Unit,
) {
    val context = LocalContext.current
    var showServerSettings by remember { mutableStateOf(false) }
    var showSaveCloneDialog by remember { mutableStateOf(false) }
    var saveCloneNameInput by remember { mutableStateOf("") }
    var micPermissionError by remember { mutableStateOf<String?>(null) }

    var serverUrl by remember { mutableStateOf(settings.voxCpmServerUrl) }
    var hfToken by remember { mutableStateOf(settings.hfToken) }
    var controlInstruction by remember { mutableStateOf(settings.voxCpmControlInstruction) }
    var promptText by remember { mutableStateOf(settings.voxCpmPromptText) }
    var usePromptText by remember { mutableStateOf(settings.voxCpmUsePromptText) }
    var denoise by remember { mutableStateOf(settings.voxCpmDenoise) }
    var cfgValue by remember { mutableFloatStateOf(settings.voxCpmCfgValue) }

    LaunchedEffect(
        settings.voxCpmServerUrl,
        settings.hfToken,
        settings.voxCpmControlInstruction,
        settings.voxCpmPromptText,
        settings.voxCpmUsePromptText,
        settings.voxCpmDenoise,
        settings.voxCpmCfgValue,
    ) {
        serverUrl = settings.voxCpmServerUrl
        hfToken = settings.hfToken
        controlInstruction = settings.voxCpmControlInstruction
        promptText = settings.voxCpmPromptText
        usePromptText = settings.voxCpmUsePromptText
        denoise = settings.voxCpmDenoise
        cfgValue = settings.voxCpmCfgValue
    }

    fun persistNow(
        nextServerUrl: String = serverUrl,
        nextHfToken: String = hfToken,
        nextControl: String = controlInstruction,
        nextPrompt: String = promptText,
        nextUsePrompt: Boolean = usePromptText,
        nextDenoise: Boolean = denoise,
        nextCfg: Float = cfgValue,
    ) {
        onSaveConfig(nextServerUrl, nextHfToken, nextControl, nextPrompt, nextUsePrompt, nextDenoise, nextCfg)
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportSampleUri(uri)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micPermissionError = null
            onStartRecordSample()
        } else {
            micPermissionError = "Microphone permission is required to record a voice sample."
        }
    }

    val refFile = settings.voxCpmRefAudioPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
    val hasRefOrStyle = refFile != null || controlInstruction.isNotBlank()
    val isPlayingRef = refFile != null && uiState.playingAudioPath == refFile.absolutePath

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = ObsidianBg,
        unfocusedContainerColor = ObsidianBg,
        focusedBorderColor = EmberRed,
        unfocusedBorderColor = SubtleBorder,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
    )

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // VoxCPM2 Info Card
        DarkStudioCard(
            containerColor = CardSurfaceElevated,
            borderColor = EmberRed.copy(alpha = 0.35f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(EmberSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = EmberRed,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "OpenBMB VoxCPM2 • Voice Clone",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = "48 kHz Studio • Burmese / 30 Languages • Zero-shot clone",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
            }
        }

        // Reference Voice Sample Card
        DarkStudioCard {
            Text(
                text = "Voice Sample (ကိုယ်ပိုင်အသံ Sample)",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Upload or record a clear 3–15s audio clip of the voice you want to clone.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))

            if (refFile != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SuccessGreenBg,
                    border = BorderStroke(1.dp, SuccessGreenBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AudioFile,
                            contentDescription = null,
                            tint = SuccessGreen,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = settings.voxCpmRefAudioName.ifBlank { refFile.name },
                            style = MaterialTheme.typography.bodyMedium,
                            color = SuccessGreen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { onTogglePlaySample(refFile.absolutePath) },
                            modifier = Modifier.testTag("voxcpm_play_ref_button"),
                        ) {
                            Icon(
                                imageVector = if (isPlayingRef) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlayingRef) "Stop sample" else "Play sample",
                                tint = SuccessGreen,
                            )
                        }
                        IconButton(
                            onClick = onClearSample,
                            modifier = Modifier.testTag("voxcpm_clear_ref_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Remove sample",
                                tint = TextSecondary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                    enabled = !uiState.isRecordingSample && !uiState.isGenerating,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("voxcpm_pick_sample_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = null,
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Pick Audio", color = TextPrimary)
                }

                OutlinedButton(
                    onClick = {
                        if (uiState.isRecordingSample) {
                            onStopRecordSample()
                        } else {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                micPermissionError = null
                                onStartRecordSample()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    enabled = !uiState.isGenerating,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (uiState.isRecordingSample) EmberRed else SubtleBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("voxcpm_record_sample_button"),
                ) {
                    Icon(
                        imageVector = if (uiState.isRecordingSample) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = if (uiState.isRecordingSample) EmberRed else TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (uiState.isRecordingSample) "Stop (${uiState.recordingSeconds}s)" else "Record",
                        color = if (uiState.isRecordingSample) EmberRed else TextPrimary,
                    )
                }
            }

            micPermissionError?.let { msg ->
                Spacer(Modifier.height(8.dp))
                Text(text = msg, style = MaterialTheme.typography.bodySmall, color = EmberRed)
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Denoise reference sample", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Reduces background noise before cloning", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
                Switch(
                    checked = denoise,
                    onCheckedChange = {
                        denoise = it
                        persistNow(nextDenoise = it)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextPrimary,
                        checkedTrackColor = EmberRed,
                    ),
                    modifier = Modifier.testTag("voxcpm_denoise_switch"),
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ultimate Cloning (transcript)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Optional text spoken inside your sample clip", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
                Switch(
                    checked = usePromptText,
                    onCheckedChange = {
                        usePromptText = it
                        persistNow(nextUsePrompt = it)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextPrimary,
                        checkedTrackColor = EmberRed,
                    ),
                    modifier = Modifier.testTag("voxcpm_ultimate_clone_switch"),
                )
            }

            AnimatedVisibility(visible = usePromptText) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = promptText,
                        onValueChange = {
                            promptText = it
                            persistNow(nextPrompt = it)
                        },
                        label = { Text("Sample transcript (optional)", color = TextSecondary) },
                        placeholder = { Text("Exact words spoken in the voice sample", color = TextMuted) },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        colors = textFieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voxcpm_prompt_text_input"),
                    )
                }
            }
        }

        // Style & CFG Card
        DarkStudioCard {
            Text(
                text = "Voice Style & CFG",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = controlInstruction,
                onValueChange = {
                    controlInstruction = it
                    persistNow(nextControl = it)
                },
                label = { Text("Control instruction (optional)", color = TextSecondary) },
                placeholder = { Text("e.g. Warm calm male narrator, steady pace", color = TextMuted) },
                minLines = 1,
                maxLines = 3,
                shape = RoundedCornerShape(12.dp),
                colors = textFieldColors,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("voxcpm_control_input"),
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("CFG Guidance", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Text(
                    text = String.format(Locale.US, "%.1f", cfgValue),
                    style = MaterialTheme.typography.labelMedium,
                    color = EmberRed,
                )
            }
            Slider(
                value = cfgValue,
                onValueChange = { cfgValue = it },
                onValueChangeFinished = { persistNow(nextCfg = cfgValue) },
                valueRange = 1.0f..3.0f,
                colors = SliderDefaults.colors(
                    thumbColor = EmberRed,
                    activeTrackColor = EmberRed,
                    inactiveTrackColor = CardSurfaceElevated,
                ),
                modifier = Modifier.testTag("voxcpm_cfg_slider"),
            )

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Steady Pace Lock (1.0x တစ်မတ်တည်း)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = "Keeps every cloned line at uniform 1.0x speed. Adjust final speed after generating in Settings or Step 5 Render.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
                Switch(
                    checked = settings.voxCpmSteadyPace,
                    onCheckedChange = onToggleSteadyPace,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextPrimary,
                        checkedTrackColor = EmberRed,
                    ),
                    modifier = Modifier.testTag("voxcpm_steady_pace_switch"),
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Auto-Level Volume (အသံအတိုးအကျယ်ညှိ)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = "Levels every clip to uniform loudness so voice won't jump loud/quiet.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
                Switch(
                    checked = settings.normalizeVoiceLoudness,
                    onCheckedChange = onToggleNormalizeLoudness,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextPrimary,
                        checkedTrackColor = EmberRed,
                    ),
                    modifier = Modifier.testTag("voxcpm_normalize_switch"),
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "Clone Speed (Parallel Workers)",
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
            )
            Text(
                text = "Public Hugging Face Spaces automatically run 1x safe queue with auto-retry when busy. Use 2x/3x for self-hosted servers.",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
            )
            Spacer(Modifier.height(6.dp))
            SegmentedToggle(
                options = listOf("1x Safe", "2x Fast", "3x Turbo"),
                selectedIndex = (settings.voxCpmConcurrency - 1).coerceIn(0, 2),
                onSelect = { idx -> onSelectConcurrency(idx + 1) },
                testTagPrefix = "voxcpm_concurrency",
            )

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Skip Already Generated Clips",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = "Skips finished clips to resume faster if interrupted.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
                Switch(
                    checked = settings.skipExistingVoiceClips,
                    onCheckedChange = onToggleSkipExisting,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextPrimary,
                        checkedTrackColor = EmberRed,
                    ),
                    modifier = Modifier.testTag("voxcpm_skip_existing_switch"),
                )
            }
        }

        // Saved Reusable Voice Clones Library
        val savedClones = settings.savedVoiceClones
        DarkStudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bookmarks,
                        contentDescription = null,
                        tint = EmberRed,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = "Saved Voice Clones (သိမ်းထားသော အသံများ)",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Text(
                            text = "Reuse cloned voices across future videos with 1 tap.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    saveCloneNameInput = settings.voxCpmRefAudioName
                        .substringBeforeLast('.')
                        .takeIf { it.isNotBlank() && !it.startsWith("Recorded sample") }
                        .orEmpty()
                    showSaveCloneDialog = true
                },
                enabled = hasRefOrStyle && !uiState.isRecordingSample,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("voxcpm_save_clone_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.BookmarkAdd,
                    contentDescription = null,
                    tint = EmberRed,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("Save Current Voice to Library", color = TextPrimary)
            }

            if (savedClones.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "No saved voices yet. Pick/record a sample above and tap Save Current Voice to Library.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            } else {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    savedClones.forEach { clone ->
                        val isActive = clone.audioPath.isNotBlank() && clone.audioPath == settings.voxCpmRefAudioPath
                        val cloneFile = clone.audioPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
                        val isPlayingClone = cloneFile != null && uiState.playingAudioPath == cloneFile.absolutePath

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isActive) EmberSoft else ObsidianBg,
                            border = BorderStroke(1.dp, if (isActive) EmberRed else SubtleBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("saved_clone_card_${clone.id}"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = clone.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val meta = buildString {
                                        if (clone.audioDisplayName.isNotBlank()) append(clone.audioDisplayName)
                                        if (clone.controlInstruction.isNotBlank()) {
                                            if (isNotEmpty()) append(" • ")
                                            append(clone.controlInstruction)
                                        }
                                        if (isEmpty()) append("Saved style")
                                    }
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isActive) SuccessGreen else TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (cloneFile != null) {
                                    IconButton(
                                        onClick = { onTogglePlaySample(cloneFile.absolutePath) },
                                        modifier = Modifier.testTag("saved_clone_play_${clone.id}"),
                                    ) {
                                        Icon(
                                            imageVector = if (isPlayingClone) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isPlayingClone) "Stop ${clone.name}" else "Play ${clone.name}",
                                            tint = if (isPlayingClone) EmberRed else TextSecondary,
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = { onApplySavedClone(clone) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("saved_clone_use_${clone.id}"),
                                ) {
                                    Text(
                                        text = if (isActive) "Active" else "Use",
                                        color = if (isActive) SuccessGreen else EmberRed,
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteSavedClone(clone) },
                                    modifier = Modifier.testTag("saved_clone_delete_${clone.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "Delete ${clone.name}",
                                        tint = TextMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Server & Optional HF Token Card (Collapsible)
        DarkStudioCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showServerSettings = !showServerSettings }
                    .heightIn(min = 48.dp)
                    .padding(vertical = 4.dp)
                    .testTag("voxcpm_server_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("VoxCPM2 Server Settings", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        text = serverUrl.ifBlank { DEFAULT_VOXCPM2_SERVER_URL },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = if (showServerSettings) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (showServerSettings) "Collapse server settings" else "Expand server settings",
                    tint = TextSecondary,
                )
            }

            AnimatedVisibility(visible = showServerSettings) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = {
                            serverUrl = it
                            persistNow(nextServerUrl = it)
                        },
                        label = { Text("Gradio Space / Server URL", color = TextSecondary) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = textFieldColors,
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    serverUrl = DEFAULT_VOXCPM2_SERVER_URL
                                    persistNow(nextServerUrl = DEFAULT_VOXCPM2_SERVER_URL)
                                },
                                modifier = Modifier.testTag("voxcpm_reset_url_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Reset default VoxCPM2 URL",
                                    tint = TextSecondary,
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voxcpm_server_url_input"),
                    )
                    OutlinedTextField(
                        value = hfToken,
                        onValueChange = {
                            hfToken = it
                            persistNow(nextHfToken = it)
                        },
                        label = { Text("Hugging Face Token (optional)", color = TextSecondary) },
                        placeholder = { Text("hf_... for higher quota or private Space", color = TextMuted) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = textFieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voxcpm_hf_token_input"),
                    )
                    OutlinedButton(
                        onClick = onTestConnection,
                        enabled = !uiState.isTestingVoxCpm,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voxcpm_test_server_button"),
                    ) {
                        if (uiState.isTestingVoxCpm) {
                            CircularProgressIndicator(
                                color = EmberRed,
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Wifi,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("Test Server Connection", color = TextPrimary)
                    }
                }
            }
        }

        // Actions Card
        DarkStudioCard {
            if (uiState.isGenerating) {
                Text(
                    text = uiState.generationProgressText.ifBlank { "Cloning voice with VoxCPM2..." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                )
                Spacer(Modifier.height(8.dp))
                val frac = if (uiState.totalSegments > 0) {
                    uiState.currentSegmentIndex.toFloat() / uiState.totalSegments.toFloat()
                } else 0f
                if (uiState.totalSegments > 0) {
                    LinearProgressIndicator(
                        progress = { frac },
                        color = EmberRed,
                        trackColor = CardSurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                } else {
                    LinearProgressIndicator(
                        color = EmberRed,
                        trackColor = CardSurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                }
                Spacer(Modifier.height(12.dp))
                EmberGradientButton(
                    text = "Cancel VoxCPM2 Synthesis",
                    onClick = onCancelGenerate,
                    testTag = "voxcpm_cancel_button",
                )
            } else {
                OutlinedButton(
                    onClick = onPreviewVoxCpm,
                    enabled = hasRefOrStyle && !uiState.isRecordingSample,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("voxcpm_preview_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = EmberRed,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Preview Cloned Voice (Burmese)", color = TextPrimary)
                }
                Spacer(Modifier.height(10.dp))
                val hasPartial = totalCount > 0 && generatedCount in 1 until totalCount
                val allDone = totalCount > 0 && generatedCount >= totalCount
                EmberGradientButton(
                    text = when {
                        hasPartial -> tr(
                            "ရောက်တဲ့နေရာမှ ဆက်သွင်းမည် ($generatedCount/$totalCount)",
                            "Resume ($generatedCount/$totalCount) · VoxCPM2",
                        )
                        allDone -> tr(
                            "အစကနေ ပြန်သွင်းမည် (Restart)",
                            "Restart All from Start (VoxCPM2)",
                        )
                        generatedCount > 0 -> tr(
                            "ကျန်အသံများ ဆက်သွင်းရန် (VoxCPM2)",
                            "Clone Missing / Resume (VoxCPM2)",
                        )
                        else -> tr(
                            "အသံအားလုံး သွင်းရန် (VoxCPM2)",
                            "Generate All Voice Overs (VoxCPM2)",
                        )
                    },
                    icon = if (allDone) Icons.Rounded.Refresh else Icons.Rounded.RecordVoiceOver,
                    enabled = hasRefOrStyle && hasSegments && !uiState.isRecordingSample,
                    onClick = { onGenerateAll(allDone) },
                    testTag = "voxcpm_generate_all_button",
                )
                if (hasPartial || (generatedCount > 0 && !allDone)) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onGenerateAll(true) },
                        enabled = hasRefOrStyle && hasSegments && !uiState.isRecordingSample,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voxcpm_force_regen_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(tr("အစကနေ ပြန်သွင်းမည် (Restart)", "Restart All from Start"), color = TextSecondary)
                    }
                }
                if (!hasRefOrStyle) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Pick or record a voice sample above (or add a Voice Style instruction) to start cloning.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
            }
        }
    }

    if (showSaveCloneDialog) {
        AlertDialog(
            onDismissRequest = { showSaveCloneDialog = false },
            containerColor = CardSurface,
            title = { Text("Save Voice Clone", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Give this voice profile a name so you can reuse it on future videos.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    OutlinedTextField(
                        value = saveCloneNameInput,
                        onValueChange = { saveCloneNameInput = it },
                        label = { Text("Voice name", color = TextSecondary) },
                        placeholder = { Text("e.g. Burmese Narrator Male", color = TextMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = textFieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_clone_name_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = saveCloneNameInput.trim()
                        if (trimmed.isNotBlank()) {
                            onSaveVoiceClone(trimmed)
                            showSaveCloneDialog = false
                            saveCloneNameInput = ""
                        }
                    },
                    enabled = saveCloneNameInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = EmberRed),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("save_clone_confirm_button"),
                ) {
                    Text("Save", color = TextPrimary)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSaveCloneDialog = false },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("save_clone_cancel_button"),
                ) {
                    Text("Cancel", color = TextSecondary)
                }
            },
        )
    }
}
