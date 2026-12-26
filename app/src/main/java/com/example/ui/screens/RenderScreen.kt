package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.data.local.ApiKeySettings
import com.example.data.local.ProjectEntity
import com.example.data.local.SegmentEntity
import com.example.data.local.SyncMode
import com.example.data.local.TranslationStyle
import com.example.data.remote.GeminiTranslationService
import com.example.media.AspectRatioPreset
import com.example.media.DualSubtitleHelper
import com.example.media.EnglishSubtitleCache
import com.example.media.LookSpec
import com.example.media.RenderPipelineMath
import com.example.media.RenderStudioConfig
import com.example.media.SubtitleChunker
import com.example.media.VideoMetadataHelper
import com.example.ui.RenderUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.RenderDoneScreen
import com.example.ui.components.RenderPreviewPlayer
import com.example.ui.components.RenderProgressOverlay
import com.example.ui.components.RenderStudioTab
import com.example.ui.components.RenderToolPanelContent
import com.example.ui.components.SuccessStatusPill
import com.example.ui.components.TopStudioBar
import com.example.ui.components.WatermarksBottomSheet
import com.example.ui.i18n.LocalIsBurmese
import com.example.ui.i18n.tr
import com.example.ui.i18n.trText
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SAMPLE_MYANMAR_SUBTITLE
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.RenderPostShareHelper
import java.io.File

@Composable
fun RenderScreen(
    project: ProjectEntity,
    segments: List<SegmentEntity>,
    settings: ApiKeySettings,
    uiState: RenderUiState,
    onBack: () -> Unit,
    onUpdateSettings: (SyncMode, Boolean, Float) -> Unit,
    onToggleKeepOriginalVideo: (Boolean) -> Unit = {},
    onUpdateSubtitleStyle: (String, Float, Boolean) -> Unit,
    onUpdateStudioConfig: (RenderStudioConfig) -> Unit,
    onAddOverlayPhotoUri: (Uri) -> Unit,
    onReplaceLogoUri: (Uri) -> Unit = onAddOverlayPhotoUri,
    onPickBgmUri: (Uri) -> Unit,
    onClearBgm: () -> Unit,
    onUpdateBgmVolume: (Float) -> Unit,
    onStartRender: (Int?) -> Unit,
    onTogglePauseRender: () -> Unit,
    onCancelRender: () -> Unit,
    onSaveToGallery: () -> Unit,
    onDismissDoneScreen: () -> Unit = {},
    onClearMessages: () -> Unit,
) {
    val context = LocalContext.current
    val isBurmese = LocalIsBurmese.current
    val syncMode = SyncMode.valueOf(project.syncMode)
    val studioConfig = remember(settings.renderStudioConfigJson) {
        RenderStudioConfig.fromJson(settings.renderStudioConfigJson)
    }
    val latestStudioConfig by rememberUpdatedState(studioConfig)
    val latestOnUpdateStudioConfig by rememberUpdatedState(onUpdateStudioConfig)

    // Switch immediately into the full-screen live rendering progress view matching the video
    if (uiState.isRendering) {
        RenderProgressOverlay(
            thumbnailPath = project.thumbnailPath,
            progress = uiState.progress,
            onBack = onBack,
            onTogglePause = onTogglePauseRender,
            onStop = onCancelRender,
        )
        return
    }

    var activeTab by remember { mutableStateOf(RenderStudioTab.RATIO) }
    var isPreviewExpanded by remember { mutableStateOf(false) }
    var showWatermarksSheet by remember { mutableStateOf(false) }
    var selectedPhotoId by remember { mutableStateOf<String?>(null) }
    var selectedTextId by remember { mutableStateOf<String?>(null) }
    var selectedBlurBoxId by remember { mutableStateOf<String?>(null) }
    var selectedTargetHeight by remember { mutableStateOf<Int?>(720) }

    val readyVoiceClips = remember(segments) {
        segments.filter { it.voiceAudioPath.isNotBlank() && File(it.voiceAudioPath).exists() }
    }
    val rawVoiceMs = readyVoiceClips.sumOf { it.voiceDurationMs }
    val totalVoiceMs = (rawVoiceMs.toFloat() / settings.renderVoiceSpeed.coerceIn(0.75f, 1.45f)).toLong()
    // Prefer a line long enough to visibly demonstrate Short chunks vs Whole line in Preview
    val samplePreviewSeg = remember(segments) {
        val candidates = segments.filter { it.translatedText.isNotBlank() }
        candidates.firstOrNull { SubtitleChunker.splitIntoShortChunks(it.translatedText).size >= 2 }
            ?: candidates.maxByOrNull { it.translatedText.length }
            ?: segments.firstOrNull { it.sourceText.isNotBlank() }
    }
    var previewEnglishOverride by remember(project.id, samplePreviewSeg?.id, samplePreviewSeg?.sourceText) {
        val initial = if (samplePreviewSeg != null && DualSubtitleHelper.isLikelyEnglish(samplePreviewSeg.sourceText)) {
            samplePreviewSeg.sourceText.trim()
        } else if (samplePreviewSeg != null) {
            val cache = EnglishSubtitleCache.load(context, project.id)
            cache[EnglishSubtitleCache.keyFor(samplePreviewSeg.id, samplePreviewSeg.sourceText)].orEmpty()
        } else {
            ""
        }
        mutableStateOf(initial)
    }
    LaunchedEffect(
        project.id,
        samplePreviewSeg?.id,
        samplePreviewSeg?.sourceText,
        studioConfig.englishAboveBurmese,
        settings.geminiApiKeysRaw,
        settings.geminiApiKey,
    ) {
        val seg = samplePreviewSeg ?: return@LaunchedEffect
        if (!studioConfig.englishAboveBurmese) return@LaunchedEffect
        if (!DualSubtitleHelper.needsEnglishTranslation(seg.sourceText)) {
            previewEnglishOverride = seg.sourceText.trim()
            return@LaunchedEffect
        }
        val cache = EnglishSubtitleCache.load(context, project.id)
        val cacheKey = EnglishSubtitleCache.keyFor(seg.id, seg.sourceText)
        val existing = cache[cacheKey]
        if (!existing.isNullOrBlank()) {
            previewEnglishOverride = existing
            return@LaunchedEffect
        }
        if (settings.geminiApiKeys.isEmpty()) return@LaunchedEffect
        val translated = GeminiTranslationService()
            .translateLinesToEnglish(settings.geminiApiKeys, listOf(0 to seg.sourceText.trim()))
            .getOrNull()
            ?.get(0)
            ?.trim()
            .orEmpty()
        if (translated.isNotBlank() && DualSubtitleHelper.isLikelyEnglish(translated)) {
            cache[cacheKey] = translated
            EnglishSubtitleCache.save(context, project.id, cache)
            previewEnglishOverride = translated
        }
    }
    val previewSubtitleText = remember(samplePreviewSeg, studioConfig.englishAboveBurmese, previewEnglishOverride) {
        if (samplePreviewSeg != null) {
            DualSubtitleHelper.format(
                sourceText = samplePreviewSeg.sourceText,
                translatedText = samplePreviewSeg.translatedText,
                englishAboveBurmese = studioConfig.englishAboveBurmese,
                englishOverride = previewEnglishOverride,
            )
        } else {
            SAMPLE_MYANMAR_SUBTITLE
        }
    }

    val estDims = remember(project.width, project.height, studioConfig.aspectRatioId, settings.preferHevc, selectedTargetHeight) {
        RenderPipelineMath.computeOutputDimensions(
            displaySourceWidth = project.width,
            displaySourceHeight = project.height,
            look = LookSpec(aspectRatio = AspectRatioPreset.byId(studioConfig.aspectRatioId)),
            targetHeight = selectedTargetHeight,
            preferHevc = settings.preferHevc,
        )
    }
    val estSizeLabel = remember(totalVoiceMs, estDims) {
        RenderPipelineMath.formatEstimatedSizeLabel(totalVoiceMs.coerceAtLeast(10_000L), estDims)
    }

    val exportedFile = project.exportedVideoPath.takeIf { it.isNotBlank() }?.let { File(it) }
    val hasExportedVideo = exportedFile != null && exportedFile.exists()
    val isSubtitleMode = project.isSubtitleMode()

    // Show video-matched Done screen right after export finishes
    if (uiState.showDoneScreen && hasExportedVideo && exportedFile != null) {
        val ratioLabel = AspectRatioPreset.byId(studioConfig.aspectRatioId).label
        val doneDurMs = if (isSubtitleMode) project.durationMs else totalVoiceMs.coerceAtLeast(project.durationMs)
        val storySummary = remember(project.name, segments) {
            RenderPostShareHelper.buildStorySummary(project.name, segments)
        }
        RenderDoneScreen(
            exportedFile = exportedFile,
            aspectRatioLabel = ratioLabel,
            durationMs = doneDurMs,
            peakBatteryTempC = uiState.peakBatteryTempC,
            savedToGallery = uiState.savedToGallery,
            srtSaved = uiState.srtSaved,
            projectTitle = project.name,
            storySummary = storySummary,
            onBack = onBack,
            onEditAgain = onDismissDoneScreen,
            onSaveToGallery = onSaveToGallery,
        )
        return
    }

    val isRetellStyle = project.translationStyle == TranslationStyle.RETELL.name
    val effectiveKov = settings.keepOriginalVideo && !isSubtitleMode && !isRetellStyle
    val origAudioLabel = if (project.originalAudioVolume > 0.01f) {
        "${(project.originalAudioVolume * 100).toInt()}%"
    } else {
        tr("ပိတ်", "Off")
    }
    val kovLabel = when {
        isRetellStyle -> tr("ပိတ် (Retell)", "Off (Retell)")
        effectiveKov -> tr("ဖွင့်", "On")
        else -> tr("ပိတ်", "Off")
    }
    val canStartRender = if (isSubtitleMode) segments.isNotEmpty() else readyVoiceClips.isNotEmpty()

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = if (isSubtitleMode) {
                    tr("ဗီဒီယိုထုတ်ရန် (Step 4)", "Render Video (Step 4)")
                } else {
                    tr("ဗီဒီယိုထုတ်ရန် (Step 5)", "Render Video (Step 5)")
                },
                onBack = onBack,
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CardSurface)
                    .navigationBarsPadding(),
            ) {
                HorizontalDivider(color = SubtleBorder)

                // 10-Tab Horizontal Scrollable Icon Bar matching the reference video
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    RenderStudioTab.entries.forEach { tab ->
                        val active = tab == activeTab
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { activeTab = tab }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("render_tab_${tab.name.lowercase()}"),
                        ) {
                            val tabLabel = trText(isBurmese, tab.label, tab.enLabel)
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tabLabel,
                                tint = if (active) EmberRed else TextSecondary,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = tabLabel,
                                fontSize = 10.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) EmberRed else TextSecondary,
                            )
                        }
                    }
                }

                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.6f))

                // Pinned footer: Keep original video, Estimated size, Start render button
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!isSubtitleMode) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isRetellStyle) {
                                        onToggleKeepOriginalVideo(!settings.keepOriginalVideo)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("render_footer_kov_toggle"),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = tr("မူရင်းဗီဒီယို ထိန်း: ", "Keep original: "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
                                Text(
                                    text = kovLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (effectiveKov) EmberRed else TextPrimary,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val nextVol = if (isSubtitleMode) {
                                        when {
                                            project.originalAudioVolume >= 0.75f -> 0.50f
                                            project.originalAudioVolume >= 0.25f -> 0f
                                            else -> 1.0f
                                        }
                                    } else {
                                        when {
                                            project.originalAudioVolume < 0.01f -> 0.15f
                                            project.originalAudioVolume < 0.25f -> 0.30f
                                            else -> 0f
                                        }
                                    }
                                    onUpdateSettings(syncMode, project.burnSubtitles, nextVol)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("render_footer_orig_audio_toggle"),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = tr("မူရင်းအသံ: ", "Original audio: "),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                            Text(
                                text = origAudioLabel,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (project.originalAudioVolume > 0.01f) EmberRed else TextPrimary,
                            )
                        }
                    }
                    val estDurationMs = when {
                        isSubtitleMode -> project.durationMs
                        effectiveKov -> maxOf(project.durationMs, totalVoiceMs)
                        else -> totalVoiceMs
                    }
                    val subModeEst = remember(estDurationMs, estDims) {
                        RenderPipelineMath.formatEstimatedSizeLabel(estDurationMs.coerceAtLeast(10_000L), estDims)
                    }
                    Text(
                        text = tr("ခန့်မှန်း ဖိုင်အရွယ်အစား: $subModeEst", "Estimated size: $subModeEst"),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val presets = listOf(
                            480 to tr("⚡ အမြန်ဆုံး 480p", "⚡ Fast 480p"),
                            720 to tr("မြန် + HD 720p", "Fast 720p"),
                            null to tr("အပြည့် 1080p", "Full 1080p"),
                        )
                        presets.forEach { (heightVal, label) ->
                            val isSelected = selectedTargetHeight == heightVal
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) EmberSoft else CardSurface,
                                border = BorderStroke(1.dp, if (isSelected) EmberRed else SubtleBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { selectedTargetHeight = heightVal }
                                    .testTag("render_quality_${heightVal ?: "full"}"),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) TextPrimary else TextSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    EmberGradientButton(
                        text = when {
                            hasExportedVideo && selectedTargetHeight != null -> tr("အမြန် ပြန်ထုတ်မည် (${selectedTargetHeight}p)", "Fast Re-render (${selectedTargetHeight}p)")
                            hasExportedVideo -> tr("ဗီဒီယို ပြန်ထုတ်မည်", "Re-render Video")
                            selectedTargetHeight == 480 -> tr("⚡ အမြန်ဆုံး စတင်ထုတ်မည် (480p)", "⚡ Fast Render (480p)")
                            selectedTargetHeight == 720 -> tr("အမြန် HD စတင်ထုတ်မည် (720p)", "Fast HD Render (720p)")
                            else -> tr("ဗီဒီယို စတင်ထုတ်မည်", "Start Render")
                        },
                        icon = Icons.Rounded.Movie,
                        enabled = canStartRender,
                        onClick = { onStartRender(selectedTargetHeight) },
                        testTag = "start_render_button",
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = tr("ဖုန်းထဲမှာ တိုက်ရိုက် ထုတ်လုပ်နေပါသည်။", "Rendered directly on your device."),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        textAlign = TextAlign.Center,
                    )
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 620.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Interactive WYSIWYG Preview Player
                RenderPreviewPlayer(
                    videoPath = project.videoPath,
                    thumbnailPath = project.thumbnailPath,
                    sourceWidth = project.width,
                    sourceHeight = project.height,
                    durationMs = project.durationMs,
                    config = studioConfig,
                    burnSubtitles = project.burnSubtitles,
                    subtitleFontSizePx = settings.subtitleFontSizePx,
                    subtitleShowBackdrop = settings.subtitleShowBackdrop,
                    previewSubtitleText = previewSubtitleText,
                    selectedPhotoId = selectedPhotoId,
                    selectedTextId = selectedTextId,
                    selectedBlurBoxId = selectedBlurBoxId,
                    onSelectPhoto = {
                        selectedPhotoId = it
                        if (it != null) {
                            selectedTextId = null
                            selectedBlurBoxId = null
                        }
                    },
                    onSelectText = {
                        selectedTextId = it
                        if (it != null) {
                            selectedPhotoId = null
                            selectedBlurBoxId = null
                        }
                    },
                    onSelectBlurBox = {
                        selectedBlurBoxId = it
                        if (it != null) {
                            selectedPhotoId = null
                            selectedTextId = null
                        }
                    },
                    onMovePhoto = { id, cx, cy ->
                        val cur = latestStudioConfig
                        latestOnUpdateStudioConfig(
                            cur.copy(
                                photoOverlays = cur.photoOverlays.map {
                                    if (it.id == id) it.copy(centerX = cx, centerY = cy) else it
                                }
                            )
                        )
                    },
                    onMoveText = { id, cx, cy ->
                        val cur = latestStudioConfig
                        latestOnUpdateStudioConfig(
                            cur.copy(
                                textOverlays = cur.textOverlays.map {
                                    if (it.id == id) it.copy(centerX = cx, centerY = cy) else it
                                }
                            )
                        )
                    },
                    onMoveSubtitle = { cx, cy ->
                        val cur = latestStudioConfig
                        latestOnUpdateStudioConfig(
                            cur.copy(subtitleCenterX = cx, subtitleCenterY = cy)
                        )
                    },
                    onUpdateBlurBox = { l, t, w, h ->
                        val cur = latestStudioConfig
                        latestOnUpdateStudioConfig(
                            cur.copy(
                                blurBox = cur.blurBox.copy(left = l, top = t, width = w, height = h)
                            )
                        )
                    },
                    onUpdateBlurBoxById = { id, l, t, w, h ->
                        val cur = latestStudioConfig
                        latestOnUpdateStudioConfig(
                            cur.updateBlurBoxById(id) {
                                it.copy(left = l, top = t, width = w, height = h)
                            }
                        )
                    },
                    isExpanded = isPreviewExpanded,
                    onToggleExpand = { isPreviewExpanded = !isPreviewExpanded },
                )

                // Active Contextual Tool Panel Card
                RenderToolPanelContent(
                    activeTab = activeTab,
                    config = studioConfig,
                    thumbnailPath = project.thumbnailPath,
                    burnSubtitles = project.burnSubtitles,
                    subtitleFontSizePx = settings.subtitleFontSizePx,
                    subtitleShowBackdrop = settings.subtitleShowBackdrop,
                    bgmPath = settings.renderBgmPath,
                    bgmName = settings.renderBgmName,
                    bgmVolume = settings.renderBgmVolume,
                    selectedPhotoId = selectedPhotoId,
                    selectedTextId = selectedTextId,
                    selectedBlurBoxId = selectedBlurBoxId,
                    onUpdateConfig = onUpdateStudioConfig,
                    onToggleBurnSubtitles = { checked ->
                        onUpdateSettings(syncMode, checked, project.originalAudioVolume)
                    },
                    onUpdateSubtitleFontSize = { px ->
                        onUpdateSubtitleStyle(settings.subtitleFontId, px, settings.subtitleShowBackdrop)
                    },
                    onToggleSubtitleBackdrop = { on ->
                        onUpdateSubtitleStyle(settings.subtitleFontId, settings.subtitleFontSizePx, on)
                    },
                    onPickOverlayPhoto = onAddOverlayPhotoUri,
                    onSelectPhoto = { selectedPhotoId = it },
                    onSelectText = { selectedTextId = it },
                    onSelectBlurBox = { selectedBlurBoxId = it },
                    onPickBgm = onPickBgmUri,
                    onClearBgm = onClearBgm,
                    onUpdateBgmVolume = onUpdateBgmVolume,
                    onOpenWatermarksSheet = { showWatermarksSheet = true },
                )

                uiState.errorMessage?.let { err ->
                    ErrorBanner(message = err, onDismiss = onClearMessages)
                }

                uiState.infoMessage?.let { info ->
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

                // Completed Output Card
                if (hasExportedVideo && exportedFile != null) {
                    DarkStudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(tr("ထွက်လာသော ဗီဒီယို", "Exported Video"), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            SuccessStatusPill(VideoMetadataHelper.formatFileSize(exportedFile.length()))
                        }
                        Spacer(Modifier.height(10.dp))
                        InlineExoPreviewPlayer(
                            videoFile = exportedFile,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = EmberSoft,
                                border = BorderStroke(1.dp, EmberRed),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(onClick = onSaveToGallery)
                                    .testTag("save_to_gallery_button"),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, tint = EmberRed, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr("Gallery သိမ်းရန်", "Save to Gallery"), style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = CardSurfaceElevated,
                                border = BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            exportedFile,
                                        )
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "video/mp4"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(intent, trText(isBurmese, "ဗီဒီယို မျှဝေရန်", "Share Video"))
                                        )
                                    }
                                    .testTag("share_rendered_video_button"),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr("မျှဝေရန်", "Share"), style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                }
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
            onAddOverlayPhotoUri = onAddOverlayPhotoUri,
            onReplaceLogoUri = onReplaceLogoUri,
            onDismiss = { showWatermarksSheet = false },
        )
    }
}
