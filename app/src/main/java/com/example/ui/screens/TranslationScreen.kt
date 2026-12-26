package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import com.example.data.local.StepStatus
import com.example.data.local.TargetLanguage
import com.example.data.local.TranslationMode
import com.example.data.local.TranslationStyle
import com.example.data.remote.GeminiModelOption
import com.example.data.remote.GeminiTranslationService
import com.example.media.VideoMetadataHelper
import com.example.ui.TranslationUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.SegmentedToggle
import com.example.ui.components.SuccessStatusPill
import com.example.ui.components.TopStudioBar
import com.example.ui.i18n.LocalIsBurmese
import com.example.ui.i18n.tr
import com.example.ui.i18n.trText
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.CardSurfaceModal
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
import com.example.ui.theme.WarningAmberBg

@Composable
fun TranslationScreen(
    project: ProjectEntity,
    segments: List<SegmentEntity>,
    uiState: TranslationUiState,
    hasGeminiKey: Boolean,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onUpdateTargetLanguage: (TargetLanguage) -> Unit,
    onUpdateMode: (TranslationMode) -> Unit,
    onSelectModel: (String) -> Unit,
    onUpdateStyle: (TranslationStyle) -> Unit,
    onRefreshModels: () -> Unit,
    onStartAutoTranslate: () -> Unit,
    onForceRetranslateAll: () -> Unit = onStartAutoTranslate,
    onCancelAutoTranslate: () -> Unit = {},
    onBuildManualPrompt: (Int) -> String,
    onBuildFixWrongLinesPrompt: (List<Int>) -> String = { "" },
    onApplyManualJson: (String, Int) -> Unit,
    onDeleteManualPart: (Int) -> Unit = {},
    onEditTranslatedText: (SegmentEntity, String) -> Unit,
    onSelectShortRecapMinutes: (Int) -> Unit = {},
    onStartShortRecap: (Int) -> Unit = {},
    onBuildShortRecapManualPrompt: (Int) -> String = { "" },
    onApplyShortRecapManualJson: (String, Int) -> Unit = { _, _ -> },
    onClearMessages: () -> Unit,
) {
    val context = LocalContext.current
    val isBurmese = LocalIsBurmese.current
    var showModelDialog by remember { mutableStateOf(false) }
    var manualJsonInput by remember { mutableStateOf("") }
    var copiedNotice by remember { mutableStateOf(false) }
    var selectedPartIndex by remember { mutableIntStateOf(0) }
    var editingSegment by remember { mutableStateOf<SegmentEntity?>(null) }
    var editedTranslation by remember { mutableStateOf("") }

    val srtSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip")
    ) { uri ->
        if (uri != null) {
            val content = VideoMetadataHelper.buildSrtContent(segments, useTranslated = true)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            }
        }
    }

    val targetLang = TargetLanguage.valueOf(project.targetLanguage)
    val mode = TranslationMode.valueOf(project.translationMode)
    val style = TranslationStyle.valueOf(project.translationStyle)
    val selectedModelObj = uiState.availableModels.firstOrNull { it.id == project.translationModel }
        ?: uiState.availableModels.firstOrNull()
        ?: GeminiModelOption("auto", tr("Auto (အကောင်းဆုံး model ကို အလိုလို ရွေးမယ်)", "Auto (picks best model automatically)"))

    val translatedCount = remember(segments, targetLang) {
        segments.count {
            GeminiTranslationService.isValidTargetTranslation(it.translatedText, it.sourceText, targetLang)
        }
    }
    val cjkLeftoverCount = remember(segments) {
        segments.count { GeminiTranslationService.containsCjkCharacters(it.translatedText) }
    }
    val manualParts = remember(segments, project.durationMs) {
        GeminiTranslationService.splitIntoManualParts(segments, project.durationMs)
    }
    val partProblemIds = remember(manualParts, targetLang) {
        manualParts.map { part ->
            GeminiTranslationService.findProblemSegmentIndices(part.segments, part.startOffset, targetLang)
        }
    }
    val totalParts = manualParts.size.coerceAtLeast(1)
    // Highest unlocked part index: next part unlocks only after all previous parts pass validation with 0 bad lines.
    val unlockedUpToIndex = remember(partProblemIds) {
        val firstBad = partProblemIds.indexOfFirst { it.isNotEmpty() }
        if (firstBad == -1) (totalParts - 1) else firstBad
    }
    LaunchedEffect(unlockedUpToIndex) {
        if (selectedPartIndex > unlockedUpToIndex) {
            selectedPartIndex = unlockedUpToIndex
        } else if (selectedPartIndex < unlockedUpToIndex && partProblemIds.getOrNull(selectedPartIndex)?.isEmpty() == true) {
            selectedPartIndex = unlockedUpToIndex
        }
    }
    val safePartIndex = selectedPartIndex.coerceIn(0, unlockedUpToIndex.coerceAtMost(totalParts - 1))
    val activePart = manualParts.getOrNull(safePartIndex)
    val partStartId = activePart?.startOffset ?: 0
    val partEndId = activePart?.endOffsetInclusive ?: 0
    val partLineCount = activePart?.segments?.size ?: 0
    val activePartProblems = partProblemIds.getOrNull(safePartIndex).orEmpty()
    val activePartHasAnyText = activePart?.segments?.any { it.translatedText.isNotBlank() } == true
    val totalProblemCount = remember(partProblemIds) { partProblemIds.sumOf { it.size } }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = tr("အဆင့် ၃ · ဘာသာပြန်", "Step 3 · Translation"),
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("translation_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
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
                // Top Download SRT button (matching Screenshot 2)
                item {
                    EmberGradientButton(
                        text = tr("SRT ဖိုင် ဒေါင်းလုဒ်ဆွဲရန်", "Download SRT File"),
                        icon = Icons.Rounded.Download,
                        enabled = segments.isNotEmpty(),
                        onClick = {
                            val fileName = "${project.name.replace(" ", "_")}_${targetLang.code}.srt"
                            srtSaveLauncher.launch(fileName)
                        },
                        testTag = "download_srt_button",
                    )
                }

                // Target language card
                item {
                    DarkStudioCard {
                        Text(
                            text = tr("ဘာသာပြန်မည့် ဘာသာစကား", "Target Language"),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(12.dp))
                        SegmentedToggle(
                            options = listOf(tr("မြန်မာ", "Burmese"), tr("ထိုင်း", "Thai")),
                            selectedIndex = if (targetLang == TargetLanguage.MYANMAR) 0 else 1,
                            onSelect = { idx ->
                                onUpdateTargetLanguage(
                                    if (idx == 0) TargetLanguage.MYANMAR else TargetLanguage.THAI
                                )
                            },
                            testTagPrefix = "target_lang_toggle",
                        )
                    }
                }

                // Short Movie Recap Mode (10 / 15 / 20 min condensed Burmese narration)
                if (project.isShortRecapMode()) {
                    item {
                        val targetMins = uiState.shortRecapTargetMinutes
                        val shortRecapPrompt = remember(project.id, segments.size, targetMins, targetLang) {
                            if (segments.isNotEmpty()) onBuildShortRecapManualPrompt(targetMins) else ""
                        }
                        var shortRecapJsonInput by remember { mutableStateOf("") }
                        var shortPromptCopied by remember { mutableStateOf(false) }

                        DarkStudioCard(
                            containerColor = CardSurfaceElevated,
                            borderColor = EmberRed.copy(alpha = 0.45f),
                        ) {
                            Text(
                                text = tr("🎬 Short Movie Recap (${targetMins} မိနစ်စာ)", "🎬 Short Movie Recap (${targetMins} min)"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = tr(
                                    "ဇာတ်ကားရှည်ကို အစမှအဆုံး အရေးကြီးဆုံးအခန်းတွေပဲ ရွေးပြီး ${targetMins} မိနစ်စာ မြန်မာ Recap ပြောပြချက် အဖြစ် ချုံ့ရေးပေးပါမည်။ ပြီးရင် Step 4 နဲ့ Step 5 ကို ပုံမှန်အတိုင်း တန်းသွားနိုင်ပါသည်။",
                                    "Condenses the entire movie from opening to ending into a tight ${targetMins}-minute narrated recap. Then run Step 4 Voice & Step 5 Render as usual.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(10, 15, 20).forEach { mins ->
                                    val selected = targetMins == mins
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) EmberSoft else CardSurface,
                                        border = BorderStroke(1.dp, if (selected) EmberRed else SubtleBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onSelectShortRecapMinutes(mins) }
                                            .testTag("short_recap_min_$mins"),
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                                            Text(
                                                text = tr("$mins မိနစ်", "${mins}m"),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) TextPrimary else TextSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            if (uiState.isRunning) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CircularProgressIndicator(color = EmberRed, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Text(
                                        text = uiState.progressText.ifBlank { tr("AI က အနှစ်ချုပ် ရေးနေပါသည်...", "Generating short recap...") },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = onCancelAutoTranslate,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("short_recap_cancel_button"),
                                ) {
                                    Text(tr("ရပ်နားရန်", "Cancel"), color = TextPrimary)
                                }
                            } else {
                                EmberGradientButton(
                                    text = tr(
                                        "✨ $targetMins မိနစ်စာ အနှစ်ချုပ် ရေးမည် (AI)",
                                        "✨ Generate ${targetMins}m Short Recap",
                                    ),
                                    enabled = hasGeminiKey && segments.isNotEmpty(),
                                    onClick = { onStartShortRecap(targetMins) },
                                    testTag = "short_recap_generate_button",
                                )
                                if (!hasGeminiKey) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = tr("Gemini API key ထည့်ထားပါ (သို့) အောက်က Manual Copy ကို သုံးပါ။", "Add Gemini API key in Settings or use Manual Copy below."),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = WarningAmber,
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("Short Recap Prompt", shortRecapPrompt))
                                            shortPromptCopied = true
                                        },
                                        enabled = shortRecapPrompt.isNotBlank(),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SubtleBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("short_recap_copy_prompt"),
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (shortPromptCopied) tr("Copy ပြီးပြီ", "Copied!") else tr("Prompt Copy", "Copy Prompt"),
                                            color = TextPrimary,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = shortRecapJsonInput,
                                    onValueChange = { shortRecapJsonInput = it },
                                    placeholder = { Text(tr("ChatGPT/Gemini မှ ရလာသော JSON ကို ဒီမှာ Paste ထည့်ပါ...", "Paste JSON array from ChatGPT/Gemini here...")) },
                                    minLines = 2,
                                    maxLines = 5,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = EmberRed,
                                        unfocusedBorderColor = SubtleBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("short_recap_json_input"),
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = {
                                        onApplyShortRecapManualJson(shortRecapJsonInput, targetMins)
                                        shortRecapJsonInput = ""
                                    },
                                    enabled = shortRecapJsonInput.isNotBlank(),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.65f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("short_recap_apply_json"),
                                ) {
                                    Text(tr("JSON ထည့်သွင်းမည်", "Apply Short Recap JSON"), color = EmberRed, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                // Mode card (Auto | Manual)
                item {
                    DarkStudioCard {
                        Text(
                            text = tr("ဘာသာပြန်နည်း", "Translation Mode"),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = tr(
                                "Auto: API Key ဖြင့် အလိုအလျောက် ဘာသာပြန်မည်။ Manual: prompt ကို copy ယူ၊ တခြားနေရာမှာ ဘာသာပြန်ပြီး JSON ပြန်ထည့်ပါ။",
                                "Auto: Translate automatically with your API key. Manual: Copy prompt, translate externally, and paste JSON back.",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        SegmentedToggle(
                            options = listOf("Auto", "Manual"),
                            selectedIndex = if (mode == TranslationMode.AUTO) 0 else 1,
                            onSelect = { idx ->
                                onUpdateMode(
                                    if (idx == 0) TranslationMode.AUTO else TranslationMode.MANUAL
                                )
                            },
                            testTagPrefix = "translation_mode_toggle",
                        )
                    }
                }

                // Model selector card (shown in Auto mode, matching Screenshot 2)
                if (mode == TranslationMode.AUTO) {
                    item {
                        DarkStudioCard {
                            Text(
                                text = "Model",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ObsidianBg,
                                border = BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { showModelDialog = true }
                                    .testTag("open_model_selector"),
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = EmberRed,
                                        ) {
                                            Text(
                                                text = "Gemini",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = TextPrimary,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = onRefreshModels,
                                            modifier = Modifier.testTag("refresh_models_button"),
                                        ) {
                                            if (uiState.isRefreshingModels) {
                                                CircularProgressIndicator(
                                                    color = EmberRed,
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.Refresh,
                                                    contentDescription = "Refresh Gemini models",
                                                    tint = TextSecondary,
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = selectedModelObj.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }

                // Style card (shown separately in Auto mode; integrated directly inside Manual import card)
                if (mode == TranslationMode.AUTO) {
                    item {
                        DarkStudioCard {
                            Text(
                                text = tr("ပုံစံ (Style)", "Style"),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = tr(
                                    "Manual copy နဲ့ အတူတူဖြစ်တဲ့ prompt ကို သုံးပါသည်။",
                                    "Uses the exact same prompt as Manual copy.",
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(12.dp))
                            SegmentedToggle(
                                options = listOf("Translate", "Retell"),
                                selectedIndex = if (style == TranslationStyle.TRANSLATE) 0 else 1,
                                onSelect = { idx ->
                                    onUpdateStyle(
                                        if (idx == 0) TranslationStyle.TRANSLATE else TranslationStyle.RETELL
                                    )
                                },
                                testTagPrefix = "translation_style_toggle",
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (style == TranslationStyle.TRANSLATE) {
                                    tr(
                                        "Translate: မူရင်း ၄၀ မိနစ်ဆို ၄၀ မိနစ်ဝန်းကျင် ပြန်လိုချင်ရင် Step 4/5 မှာ Keep Original Video ဖွင့်ပါ။ မဖွင့်ရင် စကားမပြောတဲ့အခန်းတွေ ကျော်ပြီး ဇာတ်လမ်းတိုမည်။",
                                        "Translate: Enable Keep Original Video in Step 4/5 to keep original duration. Otherwise silent scenes are skipped.",
                                    )
                                } else {
                                    tr(
                                        "Retell (Recap Style): ဘေးသူက တောက်လျှောက်ပြောပြတဲ့ style မလို့ Keep Original Video ကို အလိုအလျောက် ပိတ်ထားပါသည်။",
                                        "Retell (Recap Style): Continuous narration style — Keep Original Video is automatically disabled.",
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }

                // Manual import card (matching Image 2 layout) OR Auto Translate CTA
                if (mode == TranslationMode.MANUAL) {
                    item {
                        DarkStudioCard {
                            Text(
                                text = tr("Manual ထည့်ရန်", "Manual Import"),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(4.dp))
                            val partSizeSummary = manualParts.joinToString("/") { it.segments.size.toString() }
                            Text(
                                text = tr(
                                    "စာကြောင်း ${segments.size} - အပိုင်း $totalParts ပိုင်း ($partSizeSummary)",
                                    "${segments.size} lines - $totalParts parts ($partSizeSummary)",
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = tr(
                                    "Prompt ကို Copy ယူ၊ တခြားနေရာမှာ ဘာသာပြန်ပြီး JSON ရလဒ်ကို အောက်မှာ ပြန်ထည့်ပါ။",
                                    "Copy the prompt, translate elsewhere, and paste the JSON result below.",
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(14.dp))

                            // Compact inline Style row matching Image 2
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Style",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TextSecondary,
                                )
                                Box(modifier = Modifier.width(196.dp)) {
                                    SegmentedToggle(
                                        options = listOf("Translate", "Retell"),
                                        selectedIndex = if (style == TranslationStyle.TRANSLATE) 0 else 1,
                                        onSelect = { idx ->
                                            onUpdateStyle(
                                                if (idx == 0) TranslationStyle.TRANSLATE else TranslationStyle.RETELL
                                            )
                                        },
                                        testTagPrefix = "manual_style_toggle",
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))

                            // Compact status rows for imported parts (with Re-copy & Delete)
                            manualParts.forEachIndexed { pIdx, part ->
                                val pTranslatedCount = part.segments.count { it.translatedText.isNotBlank() }
                                val pProblems = partProblemIds.getOrNull(pIdx).orEmpty()
                                val pClean = pProblems.isEmpty()
                                if (pTranslatedCount > 0 && (pClean || pIdx != safePartIndex)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Part ${part.partNumber} / $totalParts",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextPrimary,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        if (pClean) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = "Part imported",
                                                tint = SuccessGreen,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = "Imported ($pTranslatedCount / ${part.segments.size})",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = SuccessGreen,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        } else {
                                            Text(
                                                text = "($pTranslatedCount / ${part.segments.size})",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = WarningAmber,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                val prompt = onBuildManualPrompt(pIdx)
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                cm.setPrimaryClip(ClipData.newPlainText("Part ${part.partNumber} Prompt", prompt))
                                                selectedPartIndex = pIdx
                                                copiedNotice = true
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("recopy_part_${part.partNumber}_button"),
                                        ) {
                                            Text(tr("ပြန် Copy", "Re-copy"), color = TextSecondary, style = MaterialTheme.typography.labelLarge)
                                        }
                                        TextButton(
                                            onClick = {
                                                onDeleteManualPart(pIdx)
                                                selectedPartIndex = pIdx
                                                copiedNotice = false
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("delete_part_${part.partNumber}_button"),
                                        ) {
                                            Text(tr("ဖျက်မည်", "Delete"), color = ErrorCrimson, style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            EmberGradientButton(
                                text = if (copiedNotice) {
                                    "Copied Part ${safePartIndex + 1} / $totalParts (t$partStartId-t$partEndId)!"
                                } else {
                                    "Copy Part ${safePartIndex + 1} / $totalParts (t$partStartId-t$partEndId)"
                                },
                                icon = null,
                                enabled = segments.isNotEmpty(),
                                onClick = {
                                    val prompt = onBuildManualPrompt(safePartIndex)
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Recap Prompt", prompt))
                                    copiedNotice = true
                                },
                                testTag = "copy_manual_prompt_button",
                            )

                            // Amber pill badge for missing/wrong IDs in active part (tap to copy fix-only prompt!)
                            if (activePartHasAnyText && activePartProblems.isNotEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                val pillLabel = when {
                                    activePartProblems.size == 1 ->
                                        "Part ${safePartIndex + 1}: t${activePartProblems[0]} missing"
                                    activePartProblems.size <= 3 ->
                                        "Part ${safePartIndex + 1}: ${activePartProblems.joinToString(", ") { "t$it" }} missing"
                                    else ->
                                        "Part ${safePartIndex + 1}: t${activePartProblems[0]} (+${activePartProblems.size - 1}) missing"
                                }
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = WarningAmberBg,
                                    border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable {
                                            val prompt = onBuildFixWrongLinesPrompt(activePartProblems)
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("Fix Wrong Lines Prompt", prompt))
                                            copiedNotice = true
                                        }
                                        .testTag("copy_wrong_lines_button"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = pillLabel,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = WarningAmber,
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = "Copy missing lines prompt",
                                            tint = WarningAmber,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }

                            uiState.manualDeletedNotice?.let { deletedMsg ->
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = deletedMsg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
                            }

                            Spacer(Modifier.height(14.dp))
                            OutlinedTextField(
                                value = manualJsonInput,
                                onValueChange = { manualJsonInput = it },
                                label = { Text(tr("JSON ကို ဒီမှာ paste လုပ်ပါ", "Paste JSON here"), color = WarningAmber.copy(alpha = 0.85f)) },
                                placeholder = { Text("{\"translations\": [{\"id\": 0, \"text\": \"...\"}]}", color = TextMuted) },
                                minLines = 4,
                                maxLines = 8,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = ObsidianBg,
                                    unfocusedContainerColor = ObsidianBg,
                                    focusedBorderColor = EmberRed,
                                    unfocusedBorderColor = WarningAmber.copy(alpha = 0.45f),
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("manual_json_input"),
                            )
                            Spacer(Modifier.height(12.dp))
                            EmberGradientButton(
                                text = tr("JSON ထည့်သွင်းရန်", "Import JSON"),
                                enabled = manualJsonInput.isNotBlank(),
                                onClick = {
                                    val raw = manualJsonInput
                                    manualJsonInput = ""
                                    copiedNotice = false
                                    onApplyManualJson(raw, safePartIndex)
                                },
                                testTag = "apply_manual_json_button",
                            )

                            // Import summary + ignored outside-part warning + red missing ID note (matching Image 2)
                            if (uiState.lastManualImportCount != null) {
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    text = tr(
                                        "${uiState.lastManualImportCount} ကြောင်း ထည့်သွင်းပြီးပါပြီ",
                                        "Imported ${uiState.lastManualImportCount} lines",
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                            }
                            if (uiState.lastManualIgnoredOutsideCount > 0) {
                                Spacer(Modifier.height(10.dp))
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = WarningAmberBg,
                                    border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "${uiState.lastManualIgnoredOutsideCount} IDs were outside Part ${uiState.lastManualIgnoredPartNumber} and were ignored — paste them with their own part.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = WarningAmber,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }
                            val displayMissing = when {
                                activePartHasAnyText && activePartProblems.isNotEmpty() -> activePartProblems
                                uiState.lastManualMissingIds.isNotEmpty() -> uiState.lastManualMissingIds
                                else -> emptyList()
                            }
                            if (displayMissing.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                val missingLabel = if (displayMissing.size == 1) {
                                    "ID ${displayMissing[0]} missing"
                                } else {
                                    val sample = displayMissing.take(6).joinToString(", ")
                                    val more = if (displayMissing.size > 6) " (+${displayMissing.size - 6})" else ""
                                    "IDs $sample$more missing"
                                }
                                Text(
                                    text = missingLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ErrorCrimson,
                                )
                            }
                        }
                    }
                } else {
                    item {
                        if (uiState.isRunning) {
                            DarkStudioCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = uiState.progressText.ifBlank { tr("Gemini ဖြင့် ဘာသာပြန်နေပါသည်...", "Translating with Gemini...") },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = onCancelAutoTranslate,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("cancel_auto_translate_button"),
                                    ) {
                                        Text(tr("ရပ်မည်", "Stop"), color = ErrorCrimson, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    color = EmberRed,
                                    trackColor = CardSurfaceElevated,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                )
                            }
                        } else if (!hasGeminiKey) {
                            EmberGradientButton(
                                text = tr("Settings တွင် GEMINI_API_KEY ထည့်ရန်", "Add GEMINI_API_KEY in Settings"),
                                icon = Icons.Rounded.Settings,
                                onClick = onOpenSettings,
                                testTag = "open_settings_from_translation",
                            )
                        } else {
                            val hasPartial = (translatedCount > 0 || cjkLeftoverCount > 0) && totalProblemCount > 0
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                EmberGradientButton(
                                    text = when {
                                        hasPartial && cjkLeftoverCount > 0 -> tr(
                                            "ဆက်ဘာသာပြန်ရန် ($translatedCount/${segments.size} · တရုတ်စာ $cjkLeftoverCount ကျန်)",
                                            "Resume Translation ($translatedCount/${segments.size} · $cjkLeftoverCount Chinese left)",
                                        )
                                        hasPartial -> tr(
                                            "ဆက်ဘာသာပြန်ရန် ($translatedCount/${segments.size} · $totalProblemCount ကျန်)",
                                            "Resume Translation ($translatedCount/${segments.size} · $totalProblemCount left)",
                                        )
                                        translatedCount > 0 -> tr("ပြန်လည်ဘာသာပြန်ရန်", "Re-translate All")
                                        else -> tr("Gemini ဖြင့် ဘာသာပြန်ရန်", "Translate with Gemini")
                                    },
                                    onClick = if (hasPartial || translatedCount == 0) onStartAutoTranslate else onForceRetranslateAll,
                                    testTag = "translate_cta_button",
                                )
                                if (hasPartial) {
                                    OutlinedButton(
                                        onClick = onForceRetranslateAll,
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, SubtleBorder),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("retranslate_all_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = "Re-translate all from start",
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            tr(
                                                "အစကနေ အကုန်ပြန်ပြန်ရန် (${style.displayName})",
                                                "Re-translate All from Start (${style.displayName})",
                                            ),
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    }
                                    Text(
                                        text = tr(
                                            "စက်ရှင်းမိတာ / လိုင်းပြတ်တာဖြစ်လည်း ပြီးသားတွေကို မဖျက်ဘဲ ရောက်တဲ့နေရာကနေ ဆက်ဘာသာပြန်ပေးပါမယ်။ Style ပြောင်းထားရင် အစကနေ ပြန်ပြန်ရန်ကို နှိပ်ပါ။",
                                            "Resume keeps completed lines safe. After switching style, tap Re-translate All from Start.",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                }
                            }
                        }
                    }
                }

                uiState.errorMessage?.let { err ->
                    item {
                        ErrorBanner(message = err, onDismiss = onClearMessages)
                    }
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
                            Text(
                                text = info,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SuccessGreen,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                }

                // Bottom Status Pill Row (matching Screenshot 2: Completed | 394 segments)
                item {
                    DarkStudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (segments.isNotEmpty() && totalProblemCount == 0 && translatedCount == segments.size) {
                                SuccessStatusPill(tr("ပြီးပါပြီ", "Completed"))
                            } else {
                                Text(
                                    text = if (cjkLeftoverCount > 0) {
                                        tr(
                                            "$translatedCount / ${segments.size} ဘာသာပြန်ပြီး (တရုတ်စာ $cjkLeftoverCount ကျန်)",
                                            "$translatedCount / ${segments.size} translated ($cjkLeftoverCount Chinese left)",
                                        )
                                    } else {
                                        tr(
                                            "$translatedCount / ${segments.size} ဘာသာပြန်ပြီး",
                                            "$translatedCount / ${segments.size} translated",
                                        )
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (cjkLeftoverCount > 0) EmberRed else TextSecondary,
                                )
                            }
                            Text(
                                text = tr("စာကြောင်း ${segments.size} ကြောင်း", "${segments.size} lines"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                        }
                    }
                }

                itemsIndexed(segments, key = { _, seg -> seg.id }) { idx, seg ->
                    DarkStudioCard(
                        modifier = Modifier.testTag("translated_segment_$idx"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "#${idx + 1}  ${VideoMetadataHelper.formatSegmentTime(seg.startMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmberRed,
                            )
                            IconButton(
                                onClick = {
                                    editingSegment = seg
                                    editedTranslation = seg.translatedText.ifBlank { seg.sourceText }
                                },
                                modifier = Modifier.testTag("edit_translation_seg_$idx"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit translation",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Text(
                            text = seg.sourceText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        if (seg.translatedText.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = seg.translatedText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary,
                            )
                        }
                    }
                }
            }
        }
    }

    // Select Model Modal (matching Screenshot 1)
    if (showModelDialog) {
        SelectGeminiModelDialog(
            models = uiState.availableModels,
            selectedModelId = project.translationModel,
            onSelect = { modelId ->
                onSelectModel(modelId)
                showModelDialog = false
            },
            onDismiss = { showModelDialog = false },
        )
    }

    editingSegment?.let { seg ->
        AlertDialog(
            onDismissRequest = { editingSegment = null },
            containerColor = CardSurfaceElevated,
            title = { Text(tr("ဘာသာပြန် ပြင်ဆင်ရန်", "Edit Translation"), color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = editedTranslation,
                    onValueChange = { editedTranslation = it },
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
                        onEditTranslatedText(seg, editedTranslation.trim())
                        editingSegment = null
                    }
                ) {
                    Text(tr("သိမ်းမည်", "Save"), color = EmberRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingSegment = null }) {
                    Text(tr("ပယ်ဖျက်", "Cancel"), color = TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun SelectGeminiModelDialog(
    models: List<GeminiModelOption>,
    selectedModelId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    val filtered = remember(models, searchQuery) {
        if (searchQuery.isBlank()) models
        else models.filter {
            it.displayName.contains(searchQuery, ignoreCase = true) ||
                it.id.contains(searchQuery, ignoreCase = true)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardSurfaceModal,
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = tr("Model ရွေးရန်", "Select Model"),
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = tr("Model ${models.size} ခု ရနိုင်သည်", "${models.size} models available"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(tr("Model ရှာရန်", "Search models"), color = TextMuted) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = TextMuted)
                    },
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
                        .testTag("search_models_input"),
                )
                Spacer(Modifier.height(14.dp))

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    items(filtered, key = { it.id }) { model ->
                        val isSelected = model.id == selectedModelId
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) EmberSoft else CardSurface,
                            border = BorderStroke(
                                1.5.dp,
                                if (isSelected) EmberRed else SubtleBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSelect(model.id) }
                                .testTag("model_option_${model.id}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) EmberRed else CardSurfaceElevated),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Selected",
                                            tint = TextPrimary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = model.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = model.provider,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary,
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = SuccessGreenBg,
                                            border = BorderStroke(1.dp, SuccessGreenBorder),
                                        ) {
                                            Text(
                                                text = model.tierLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SuccessGreen,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
