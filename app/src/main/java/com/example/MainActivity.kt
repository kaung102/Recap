package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.RecapViewModel
import com.example.ui.i18n.LocalIsBurmese
import com.example.ui.i18n.trText
import com.example.ui.screens.BilibiliDownloaderScreen
import com.example.ui.screens.CombineClipsScreen
import com.example.ui.screens.EpisodeMakerScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeHubScreen
import com.example.ui.screens.HookMakerScreen
import com.example.ui.screens.ImportVideoScreen
import com.example.ui.screens.ProjectPipelineScreen
import com.example.ui.screens.RenderScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SubtitleModeScreen
import com.example.ui.screens.ThumbnailMakerScreen
import com.example.ui.screens.TranscriptionScreen
import com.example.ui.screens.TranslationScreen
import com.example.ui.ManualEditorViewModel
import com.example.ui.StoryPickerViewModel
import com.example.ui.screens.ManualEditorScreen
import com.example.ui.screens.StoryPickerScreen
import com.example.ui.screens.VoiceOverScreen
import com.example.ui.theme.RecapStudioTheme

private object Routes {
    const val HOME_HUB = "home_hub"
    const val HISTORY = "history"
    const val BILIBILI = "bilibili"
    const val EPISODE_MAKER = "episode_maker"
    const val COMBINE_CLIPS = "combine_clips"
    const val HOOK_MAKER = "hook_maker"
    const val THUMBNAIL_MAKER = "thumbnail_maker"
    const val SUBTITLE_MODE = "subtitle_mode"
    const val MANUAL_EDITOR = "manual_editor"
    const val IMPORT = "import"
    const val SETTINGS = "settings"
    const val PIPELINE = "pipeline/{projectId}"
    const val TRANSCRIPTION = "transcription/{projectId}"
    const val TRANSLATION = "translation/{projectId}"
    const val VOICEOVER = "voiceover/{projectId}"
    const val RENDER = "render/{projectId}"
    const val STORY_PICKER = "story_picker"
    const val STORYBOARD = "storyboard?projectId={projectId}"

    fun pipeline(id: Long) = "pipeline/$id"
    fun transcription(id: Long) = "transcription/$id"
    fun translation(id: Long) = "translation/$id"
    fun voiceover(id: Long) = "voiceover/$id"
    fun render(id: Long) = "render/$id"
    fun storyboard(projectId: Long = 0L) = "storyboard?projectId=$projectId"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            RecapStudioTheme {
                RecapStudioApp()
            }
        }
    }
}

@Composable
private fun RecapStudioApp(viewModel: RecapViewModel = viewModel()) {
    val navController = rememberNavController()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val segmentCounts by viewModel.segmentCounts.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val transcriptionStates by viewModel.transcriptionStates.collectAsStateWithLifecycle()
    val sharedGeminiModels by viewModel.sharedGeminiModels.collectAsStateWithLifecycle()
    val translationStates by viewModel.translationStates.collectAsStateWithLifecycle()
    val voiceOverState by viewModel.voiceOverState.collectAsStateWithLifecycle()
    val voiceOverStates by viewModel.voiceOverStates.collectAsStateWithLifecycle()
    val renderStates by viewModel.renderStates.collectAsStateWithLifecycle()
    val keyTestState by viewModel.keyTestState.collectAsStateWithLifecycle()
    val bilibiliState by viewModel.bilibiliState.collectAsStateWithLifecycle()
    val telegramAuthState by viewModel.telegramAuthState.collectAsStateWithLifecycle()
    val episodeState by viewModel.episodeState.collectAsStateWithLifecycle()
    val combineState by viewModel.combineState.collectAsStateWithLifecycle()
    val hookState by viewModel.hookState.collectAsStateWithLifecycle()
    val thumbnailState by viewModel.thumbnailState.collectAsStateWithLifecycle()
    val subtitleModeState by viewModel.subtitleModeState.collectAsStateWithLifecycle()
    val storyPickerViewModel: StoryPickerViewModel = viewModel()
    val storyPickerState by storyPickerViewModel.uiState.collectAsStateWithLifecycle()
    val manualEditorViewModel: ManualEditorViewModel = viewModel()
    val manualEditorState by manualEditorViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Ongoing background task notification falls back gracefully if denied */ }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    CompositionLocalProvider(LocalIsBurmese provides settings.isBurmese) {
        NavHost(
            navController = navController,
            startDestination = Routes.HOME_HUB,
        ) {
            composable(Routes.HOME_HUB) {
                HomeHubScreen(
                    projectCount = projects.size,
                    settings = settings,
                    onCreateDubbing = {
                        viewModel.resetImportState(isSubtitleMode = false)
                        navController.navigate(Routes.IMPORT)
                    },
                    onOpenBilibili = { navController.navigate(Routes.BILIBILI) },
                    onOpenEpisodeMaker = { navController.navigate(Routes.EPISODE_MAKER) },
                    onOpenThumbnailMaker = { navController.navigate(Routes.THUMBNAIL_MAKER) },
                    onOpenCombineClips = { navController.navigate(Routes.COMBINE_CLIPS) },
                    onOpenSubtitleMode = {
                        viewModel.resetImportState(isSubtitleMode = true)
                        navController.navigate(Routes.IMPORT)
                    },
                    onOpenHookMaker = { navController.navigate(Routes.HOOK_MAKER) },
                    onOpenStoryPicker = { navController.navigate(Routes.STORY_PICKER) },
                    onOpenManualEditor = { navController.navigate(Routes.MANUAL_EDITOR) },
                    onOpenShortRecap = {
                        viewModel.resetImportState(isSubtitleMode = false, isShortRecapMode = true)
                        navController.navigate(Routes.IMPORT)
                    },
                    onOpenHistory = { navController.navigate(Routes.HISTORY) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }

            composable(Routes.HISTORY) {
                val activeLabels = buildMap<Long, String> {
                    transcriptionStates.forEach { (id, st) ->
                        if (st.isRunning) put(id, trText(settings.isBurmese, "စာဖော်နေ...", "Transcribing..."))
                    }
                    translationStates.forEach { (id, st) ->
                        if (st.isRunning) put(id, trText(settings.isBurmese, "ဘာသာပြန်နေ...", "Translating..."))
                    }
                    voiceOverStates.forEach { (id, st) ->
                        if (st.isGenerating) put(id, trText(settings.isBurmese, "အသံသွင်းနေ...", "Voice Over..."))
                    }
                    renderStates.forEach { (id, st) ->
                        if (st.isRendering) put(
                            id,
                            trText(
                                settings.isBurmese,
                                "ထုတ်နေ ${st.progress.percentage}%",
                                "Rendering ${st.progress.percentage}%",
                            ),
                        )
                    }
                }
                HistoryScreen(
                    projects = projects,
                    segmentCounts = segmentCounts,
                    activeTaskLabels = activeLabels,
                    onBack = { navController.popBackStack() },
                    onCreateNew = {
                        viewModel.resetImportState()
                        navController.navigate(Routes.IMPORT)
                    },
                    onOpenProject = { projectId ->
                        navController.navigate(Routes.pipeline(projectId))
                    },
                    onDeleteProject = { proj -> viewModel.deleteProject(proj) },
                )
            }

            composable(Routes.BILIBILI) {
                BilibiliDownloaderScreen(
                    uiState = bilibiliState,
                    serverUrl = settings.downloaderServerUrl,
                    serverToken = settings.downloaderServerToken,
                    onSaveAndTestServer = { url, token -> viewModel.saveAndTestDownloaderServer(url, token) },
                    onClearServer = { viewModel.clearDownloaderServer() },
                    onCheckBuiltInEngine = { viewModel.checkBuiltInYtDlpStatus() },
                    onUpdateBuiltInEngine = { viewModel.updateBuiltInYtDlp() },
                    telegramAuthState = telegramAuthState,
                    onTelegramConnectApi = { apiId, apiHash -> viewModel.connectTelegramApi(apiId, apiHash) },
                    onTelegramSubmitPhone = { phone -> viewModel.submitTelegramPhone(phone) },
                    onTelegramSubmitCode = { code -> viewModel.submitTelegramCode(code) },
                    onTelegramSubmitPassword = { pass -> viewModel.submitTelegramPassword(pass) },
                    onTelegramLogout = { viewModel.logoutTelegram() },
                    onBack = { navController.popBackStack() },
                    onFetchLink = { url -> viewModel.fetchBilibiliVideo(url) },
                    onTogglePage = { cid -> viewModel.toggleBilibiliPage(cid) },
                    onSelectAllPages = { selected -> viewModel.selectAllBilibiliPages(selected) },
                    onSelectQuality = { qn -> viewModel.selectBilibiliQuality(qn) },
                    onDownloadSelected = { viewModel.downloadSelectedBilibiliPages() },
                    onSelectSplitMode = { mode -> viewModel.selectDownloadSplitMode(mode) },
                    onUpdateSplitMinutes = { raw -> viewModel.updateDownloadSplitMinutes(raw) },
                    onUpdateCustomRange = { start, end -> viewModel.updateDownloadCustomRange(start, end) },
                    onPauseItem = { id -> viewModel.pauseDownloadItem(id) },
                    onResumeItem = { id -> viewModel.resumeDownloadItem(id) },
                    onCancelItem = { id -> viewModel.cancelDownloadItem(id) },
                    onDismissItem = { id -> viewModel.dismissDownloadItem(id) },
                    onClearHistory = { viewModel.clearBilibiliHistory() },
                    onRemoveHistoryItem = { bvid -> viewModel.removeBilibiliHistoryItem(bvid) },
                    onClearMessages = { viewModel.clearBilibiliMessages() },
                )
            }

            composable(Routes.EPISODE_MAKER) {
                EpisodeMakerScreen(
                    uiState = episodeState,
                    onBack = { navController.popBackStack() },
                    onPickVideo = { uri -> viewModel.pickEpisodeSourceVideo(uri) },
                    onCutEpisodes = { title, ranges -> viewModel.cutAndSaveEpisodes(title, ranges) },
                    onCancelSplit = { viewModel.cancelEpisodeSplit() },
                    onEditAgain = { viewModel.editEpisodeAgain() },
                    onCutAnother = { viewModel.resetEpisodeMaker() },
                    onClearMessages = { viewModel.clearEpisodeMessages() },
                )
            }

            composable(Routes.COMBINE_CLIPS) {
                CombineClipsScreen(
                    uiState = combineState,
                    onBack = { navController.popBackStack() },
                    onAddClips = { uris -> viewModel.addCombineClips(uris) },
                    onMoveClip = { from, to -> viewModel.moveCombineClip(from, to) },
                    onRemoveClip = { idx -> viewModel.removeCombineClip(idx) },
                    onRefreshStorage = { viewModel.refreshCombineStorage() },
                    onUpdateOutputName = { name -> viewModel.updateCombineOutputName(name) },
                    onCombineAndSave = { viewModel.combineAndSaveClips() },
                    onCancelCombine = { viewModel.cancelCombineClips() },
                    onCombineMore = { viewModel.resetCombineClips() },
                    onClearMessages = { viewModel.clearCombineMessages() },
                )
            }

            composable(Routes.HOOK_MAKER) {
                HookMakerScreen(
                    uiState = hookState,
                    projects = projects,
                    onBack = { navController.popBackStack() },
                    onSelectProject = { proj -> viewModel.selectHookProject(proj) },
                    onPickVideo = { uri -> viewModel.pickHookVideo(uri) },
                    onPickSrt = { uri -> viewModel.pickHookSrt(uri) },
                    onSelectTargetMinutes = { mins -> viewModel.selectHookTargetMinutes(mins) },
                    onSelectColdOpenSeconds = { sec -> viewModel.selectHookColdOpenSeconds(sec) },
                    onAnalyzeHooks = { viewModel.analyzeHookMoments() },
                    onToggleClip = { id -> viewModel.toggleHookClip(id) },
                    onMoveClip = { from, to -> viewModel.moveHookClip(from, to) },
                    onToggleEndingCta = { enabled -> viewModel.toggleHookEndingCta(enabled) },
                    onUpdateEndingCtaText = { text -> viewModel.updateHookEndingCtaText(text) },
                    onSelectEndingCtaDurationSec = { sec -> viewModel.selectHookEndingCtaDurationSec(sec) },
                    onToggleShortsSafeCap = { enabled -> viewModel.toggleHookShortsSafeCap(enabled) },
                    onSelectHookMode = { mode -> viewModel.selectHookMode(mode) },
                    onToggleShortsVertical = { enabled -> viewModel.toggleHookShortsVertical(enabled) },
                    onTogglePopCaptions = { enabled -> viewModel.toggleHookPopCaptions(enabled) },
                    onAdjustDramaClip = { startMs, durMs -> viewModel.adjustSelectedDramaClip(startMs, durMs) },
                    onExportTrailer = { viewModel.exportHookTrailer() },
                    onCancelExport = { viewModel.cancelHookExport() },
                    onReset = { viewModel.resetHookMaker() },
                    onClearMessages = { viewModel.clearHookMessages() },
                )
            }

        composable(Routes.THUMBNAIL_MAKER) {
            ThumbnailMakerScreen(
                uiState = thumbnailState,
                onBack = { navController.popBackStack() },
                onPickVideo = { uri -> viewModel.pickThumbnailVideo(uri) },
                onAddImages = { uris -> viewModel.addThumbnailReferenceImages(uris) },
                onAddCurrentFrame = { viewModel.addCurrentVideoFrameToReferences() },
                onAutoExtract4Frames = { viewModel.extractAuto4FramesFromThumbnailVideo() },
                onSelectCandidateFrame = { idx -> viewModel.selectCandidateVideoFrameAsPrimary(idx) },
                onRemoveRefAt = { idx -> viewModel.removeThumbnailReferenceAt(idx) },
                onSeekVideoFrame = { posMs -> viewModel.seekThumbnailVideoFrame(posMs) },
                onSelectGenre = { genre -> viewModel.selectThumbnailGenre(genre) },
                onSelectPosterStyle = { style -> viewModel.selectThumbnailPosterStyle(style) },
                onSelectPosition = { pos -> viewModel.selectThumbnailTextPosition(pos) },
                onSelectTitle = { title -> viewModel.selectThumbnailHeadline(title) },
                onUpdateBottomHook = { hook -> viewModel.updateThumbnailBottomHook(hook) },
                onUpdateStorySummary = { summary -> viewModel.updateThumbnailStorySummary(summary) },
                onUpdateStatusPanelText = { txt -> viewModel.updateThumbnailStatusPanelText(txt) },
                onUpdateRewardPanelText = { txt -> viewModel.updateThumbnailRewardPanelText(txt) },
                onToggleSystemPanels = { show -> viewModel.toggleThumbnailSystemPanels(show) },
                onToggleSystemHudRing = { show -> viewModel.toggleThumbnailSystemHudRing(show) },
                onUpdateCustomPosterPrompt = { prompt -> viewModel.updateThumbnailCustomPosterPrompt(prompt) },
                onPickStyleReference = { uri -> viewModel.setThumbnailStyleReference(uri) },
                onClearStyleReference = { viewModel.clearThumbnailStyleReference() },
                onRefreshLivePreview = { headline, hook, badge, channel, accent, scrim, tier, position, style ->
                    viewModel.refreshThumbnailLivePreview(
                        headline = headline,
                        bottomHookText = hook,
                        badgeText = badge,
                        channelName = channel,
                        accentColorArgb = accent,
                        showScrim = scrim,
                        sizeTier = tier,
                        position = position,
                        style = style,
                    )
                },
                onRunVideoWorkflow = { viewModel.runVideoToDonghuaThumbnailWorkflow() },
                onGenerateAll = { viewModel.generateThumbnailTitlesAndPoster() },
                onRegeneratePoster = { viewModel.regenerateThumbnailPoster() },
                onUseOriginalFrame = { viewModel.useOriginalFrameAsThumbnailPoster() },
                onRegenerateMetadata = { viewModel.regenerateYoutubeMetadata() },
                onBurnBurmeseAndSave = { headline, hook, badge, channel, accent, scrim, tier, position, style ->
                    viewModel.burnBurmeseTextAndSaveThumbnail(
                        headline = headline,
                        bottomHookText = hook,
                        badgeText = badge,
                        channelName = channel,
                        accentColorArgb = accent,
                        showScrim = scrim,
                        sizeTier = tier,
                        position = position,
                        style = style,
                    )
                },
                onClearMessages = { viewModel.clearThumbnailMessages() },
            )
        }

        composable(Routes.SUBTITLE_MODE) {
            SubtitleModeScreen(
                uiState = subtitleModeState,
                projects = projects,
                segmentCounts = segmentCounts,
                settings = settings,
                onBack = { navController.popBackStack() },
                onPickVideo = { uri -> viewModel.pickSubtitleModeVideo(uri) },
                onPickSrtFile = { uri -> viewModel.pickSubtitleModeSrt(uri) },
                onImportFromProject = { proj -> viewModel.importSubtitleCuesFromProject(proj) },
                onUpdateSubtitleStyle = { fontId, fontPx, backdrop ->
                    viewModel.saveSubtitleStyle(fontId, fontPx, backdrop)
                },
                onBurnSubtitles = { fontId, fontPx, backdrop ->
                    viewModel.burnSubtitlesInSubtitleMode(fontId, fontPx, backdrop)
                },
                onClearMessages = { viewModel.clearSubtitleModeMessages() },
            )
        }

        composable(Routes.IMPORT) {
            ImportVideoScreen(
                state = importState,
                onBack = { navController.popBackStack() },
                onVideoPicked = { uri -> viewModel.onVideoSelected(uri) },
                onProjectNameChange = { name -> viewModel.updateImportProjectName(name) },
                onBetterModeChange = { enabled -> viewModel.updateImportBetterMode(enabled) },
                onCreateProject = {
                    viewModel.createProjectFromImport { newProjectId ->
                        navController.navigate(Routes.pipeline(newProjectId)) {
                            popUpTo(Routes.IMPORT) { inclusive = true }
                        }
                    }
                },
                onOpenQuickSrtBurner = {
                    navController.navigate(Routes.SUBTITLE_MODE)
                },
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                settings = settings,
                keyTestState = keyTestState,
                voiceOverState = voiceOverState,
                onBack = { navController.popBackStack() },
                onChangeAppLanguage = { lang -> viewModel.saveAppLanguage(lang) },
                onSaveKeys = { assemblyKey, geminiKey ->
                    viewModel.saveApiKeys(assemblyKey, geminiKey)
                },
                onAddGeminiKeys = { raw -> viewModel.addGeminiApiKeys(raw) },
                onRemoveGeminiKey = { key -> viewModel.removeGeminiApiKey(key) },
                onTestAssemblyKey = { key -> viewModel.testAssemblyAiKey(key) },
                onTestGeminiKey = { key -> viewModel.testGeminiKey(key) },
                onDownloadVoice = { voice -> viewModel.downloadVoicePack(voice) },
                onCancelDownloadVoice = { viewModel.cancelVoiceDownload() },
                onDeleteVoice = { voiceId -> viewModel.deleteVoicePack(voiceId) },
                onUpdateFinalVoiceSpeed = { speed -> viewModel.saveRenderVoiceSpeed(speed) },
                onToggleSteadyPace = { enabled -> viewModel.saveVoxCpmSteadyPace(enabled) },
                onToggleNormalizeLoudness = { enabled -> viewModel.saveNormalizeVoiceLoudness(enabled) },
            )
        }

        composable(
            route = Routes.PIPELINE,
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: return@composable
            val project by viewModel.observeProject(projectId).collectAsStateWithLifecycle(initialValue = null)
            val segments by viewModel.observeSegments(projectId).collectAsStateWithLifecycle(initialValue = emptyList())

            project?.let { proj ->
                val trState = transcriptionStates[projectId]
                val tlState = translationStates[projectId]
                val voState = voiceOverStates[projectId]
                val rState = renderStates[projectId]
                val voFraction = if (voState != null && voState.totalSegments > 0) {
                    (voState.currentSegmentIndex.toFloat() / voState.totalSegments.toFloat()).coerceIn(0f, 1f)
                } else 0f
                ProjectPipelineScreen(
                    project = proj,
                    segmentCount = segments.size,
                    transcriptionStatusText = trState?.statusMessage.orEmpty(),
                    transcriptionError = trState?.errorMessage,
                    isTranscribing = trState?.isRunning == true,
                    translationStatusText = tlState?.progressText.orEmpty(),
                    translationError = tlState?.errorMessage,
                    isTranslating = tlState?.isRunning == true,
                    voiceOverStatusText = voState?.generationProgressText.orEmpty(),
                    voiceOverProgressFraction = voFraction,
                    voiceOverError = voState?.errorMessage,
                    isGeneratingVoice = voState?.isGenerating == true,
                    renderPercent = rState?.progress?.percentage ?: 0,
                    renderStatusText = rState?.progress?.stageLabel.orEmpty(),
                    renderError = rState?.errorMessage,
                    isRendering = rState?.isRendering == true,
                    onBack = { navController.popBackStack() },
                    onOpenTranscription = { navController.navigate(Routes.transcription(projectId)) },
                    onOpenTranslation = { navController.navigate(Routes.translation(projectId)) },
                    onOpenVoiceOver = { navController.navigate(Routes.voiceover(projectId)) },
                    onOpenRender = { navController.navigate(Routes.render(projectId)) },
                    onCancelTranscription = { viewModel.cancelTranscription(projectId) },
                    onCancelTranslation = { viewModel.cancelTranslation(projectId) },
                    onCancelVoiceOver = { viewModel.cancelVoiceGeneration(projectId) },
                    onCancelRender = { viewModel.cancelRender(projectId) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
        }

        composable(
            route = Routes.TRANSCRIPTION,
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: return@composable
            val project by viewModel.observeProject(projectId).collectAsStateWithLifecycle(initialValue = null)
            val segments by viewModel.observeSegments(projectId).collectAsStateWithLifecycle(initialValue = emptyList())

            project?.let { proj ->
                val projTranscriptionState = transcriptionStates[projectId]
                    ?: com.example.ui.TranscriptionUiState()
                TranscriptionScreen(
                    project = proj,
                    segments = segments,
                    uiState = projTranscriptionState,
                    hasAssemblyAiKey = settings.hasAssemblyAiKey,
                    onBack = { navController.popBackStack() },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onSelectSourceLanguage = { code -> viewModel.updateSourceLanguage(proj, code) },
                    onStartTranscription = { viewModel.startTranscription(projectId) },
                    onCancelTranscription = { viewModel.cancelTranscription(projectId) },
                    onEditSegmentText = { seg, txt -> viewModel.updateSegmentSourceText(seg, txt) },
                    onClearError = { viewModel.clearTranscriptionError(projectId) },
                )
            }
        }

        composable(
            route = Routes.TRANSLATION,
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: return@composable
            val project by viewModel.observeProject(projectId).collectAsStateWithLifecycle(initialValue = null)
            val segments by viewModel.observeSegments(projectId).collectAsStateWithLifecycle(initialValue = emptyList())

            project?.let { proj ->
                val rawTransState = translationStates[projectId]
                    ?: com.example.ui.TranslationUiState(availableModels = sharedGeminiModels)
                val projTranslationState = rawTransState.copy(
                    availableModels = rawTransState.availableModels.ifEmpty { sharedGeminiModels }
                )
                TranslationScreen(
                    project = proj,
                    segments = segments,
                    uiState = projTranslationState,
                    hasGeminiKey = settings.hasGeminiKey,
                    onBack = { navController.popBackStack() },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onUpdateTargetLanguage = { lang ->
                        viewModel.updateTranslationConfig(proj, targetLanguage = lang)
                    },
                    onUpdateMode = { mode ->
                        viewModel.updateTranslationConfig(proj, mode = mode)
                    },
                    onSelectModel = { modelId ->
                        viewModel.updateTranslationConfig(proj, modelId = modelId)
                    },
                    onUpdateStyle = { style ->
                        viewModel.updateTranslationConfig(proj, style = style)
                    },
                    onRefreshModels = { viewModel.refreshGeminiModels(projectId) },
                    onStartAutoTranslate = { viewModel.startAutoTranslation(projectId) },
                    onForceRetranslateAll = { viewModel.startAutoTranslation(projectId, forceRestart = true) },
                    onCancelAutoTranslate = { viewModel.cancelAutoTranslation(projectId) },
                    onBuildManualPrompt = { partIndex -> viewModel.generateManualPrompt(proj, segments, partIndex) },
                    onBuildFixWrongLinesPrompt = { ids -> viewModel.generateFixWrongLinesPrompt(proj, segments, ids) },
                    onApplyManualJson = { raw, partIdx -> viewModel.applyManualJson(projectId, raw, partIdx) },
                    onDeleteManualPart = { partIdx -> viewModel.deleteManualPart(projectId, partIdx) },
                    onEditTranslatedText = { seg, txt -> viewModel.updateSegmentTranslatedText(seg, txt) },
                    onSelectShortRecapMinutes = { mins -> viewModel.selectShortRecapTargetMinutes(projectId, mins) },
                    onStartShortRecap = { mins -> viewModel.startShortRecapGeneration(projectId, mins) },
                    onBuildShortRecapManualPrompt = { mins -> viewModel.buildShortRecapManualPrompt(proj, segments, mins) },
                    onApplyShortRecapManualJson = { raw, mins -> viewModel.applyShortRecapManualJson(projectId, raw, mins) },
                    onClearMessages = { viewModel.clearTranslationMessages(projectId) },
                )
            }
        }

        composable(
            route = Routes.VOICEOVER,
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: return@composable
            val project by viewModel.observeProject(projectId).collectAsStateWithLifecycle(initialValue = null)
            val segments by viewModel.observeSegments(projectId).collectAsStateWithLifecycle(initialValue = emptyList())

            project?.let { proj ->
                val perProjectVoice = voiceOverStates[projectId] ?: com.example.ui.VoiceOverUiState()
                val mergedVoiceState = perProjectVoice.copy(
                    installedVoiceIds = voiceOverState.installedVoiceIds,
                    voiceSizes = voiceOverState.voiceSizes,
                    downloadProgress = voiceOverState.downloadProgress,
                    playingAudioPath = voiceOverState.playingAudioPath,
                    isRecordingSample = voiceOverState.isRecordingSample,
                    recordingSeconds = voiceOverState.recordingSeconds,
                    isTestingVoxCpm = voiceOverState.isTestingVoxCpm,
                    isTestingEdgeTts = voiceOverState.isTestingEdgeTts,
                    isTestingGeminiTts = voiceOverState.isTestingGeminiTts,
                    deviceTtsVoices = voiceOverState.deviceTtsVoices,
                    isLoadingDeviceVoices = voiceOverState.isLoadingDeviceVoices,
                    errorMessage = perProjectVoice.errorMessage ?: voiceOverState.errorMessage,
                    infoMessage = perProjectVoice.infoMessage ?: voiceOverState.infoMessage,
                )
                VoiceOverScreen(
                    project = proj,
                    segments = segments,
                    settings = settings,
                    uiState = mergedVoiceState,
                    onBack = {
                        viewModel.stopRecordingVoxCpmSample()
                        viewModel.stopAudioPlayback()
                        navController.popBackStack()
                    },
                    onChangeVoiceEngine = { engine -> viewModel.setVoiceEngine(engine) },
                    onSelectVoice = { id -> viewModel.selectVoiceProfile(proj, id) },
                    onDownloadVoice = { voice -> viewModel.downloadVoicePack(voice) },
                    onCancelDownloadVoice = { viewModel.cancelVoiceDownload() },
                    onDeleteVoice = { voiceId -> viewModel.deleteVoicePack(voiceId) },
                    onPreviewVoice = { id -> viewModel.previewVoiceSample(projectId, id, proj.voiceSpeed) },
                    onSpeedChange = { speed -> viewModel.updateVoiceSpeed(proj, speed) },
                    onImportSampleUri = { uri -> viewModel.importVoxCpmReferenceSample(projectId, uri) },
                    onStartRecordSample = { viewModel.startRecordingVoxCpmSample(projectId) },
                    onStopRecordSample = { viewModel.stopRecordingVoxCpmSample() },
                    onClearSample = { viewModel.clearVoxCpmReferenceSample() },
                    onSaveVoxCpmConfig = { url, token, control, prompt, usePrompt, denoise, cfg ->
                        viewModel.saveVoxCpmConfig(url, token, control, prompt, usePrompt, denoise, cfg)
                    },
                    onTestVoxCpm = { viewModel.testVoxCpmConnection(projectId) },
                    onPreviewVoxCpm = { viewModel.previewVoxCpmVoice(projectId) },
                    onToggleSteadyPace = { enabled -> viewModel.saveVoxCpmSteadyPace(enabled) },
                    onSelectVoxCpmConcurrency = { workers -> viewModel.saveVoxCpmConcurrency(workers) },
                    onToggleSkipExisting = { enabled -> viewModel.saveSkipExistingVoiceClips(enabled) },
                    onToggleNormalizeLoudness = { enabled -> viewModel.saveNormalizeVoiceLoudness(enabled) },
                    onRenderSpeedChange = { speed -> viewModel.saveRenderVoiceSpeed(speed) },
                    onRenderPitchChange = { st -> viewModel.saveRenderVoicePitchSemitones(st) },
                    onTogglePauseBetweenLines = { enabled -> viewModel.savePauseBetweenLines(enabled) },
                    onToggleKeepOriginalVideo = { enabled -> viewModel.saveKeepOriginalVideo(enabled) },
                    onSaveEdgeConfig = { voiceId, pitchHz -> viewModel.saveEdgeTtsConfig(voiceId, pitchHz) },
                    onTestEdgeTts = { viewModel.testEdgeTtsConnection(projectId) },
                    onPreviewEdgeTts = { viewModel.previewEdgeTtsVoice(projectId) },
                    onSelectGeminiVoice = { name -> viewModel.saveGeminiTtsVoice(name) },
                    onTestGeminiTts = { viewModel.testGeminiTtsConnection(projectId) },
                    onPreviewGeminiTts = { viewModel.previewGeminiTtsVoice(projectId) },
                    onRefreshDeviceVoices = { viewModel.refreshDeviceTtsVoices() },
                    onSelectDeviceVoice = { name -> viewModel.saveDeviceTtsVoice(name) },
                    onPreviewDeviceVoice = { viewModel.previewDeviceTtsVoice(projectId) },
                    onSaveVoiceClone = { name -> viewModel.saveCurrentVoiceClone(projectId, name) },
                    onApplySavedClone = { clone -> viewModel.applySavedVoiceClone(projectId, clone) },
                    onDeleteSavedClone = { clone -> viewModel.deleteSavedVoiceClone(clone) },
                    onGenerateAll = { force -> viewModel.generateAllVoiceOvers(projectId, forceRegenerate = force) },
                    onCancelGenerate = { viewModel.cancelVoiceGeneration(projectId) },
                    onTogglePlaySegment = { path -> viewModel.togglePlayAudio(path) },
                    onClearMessages = { viewModel.clearVoiceOverMessages(projectId) },
                )
            }
        }

        composable(
            route = Routes.RENDER,
            arguments = listOf(navArgument("projectId") { type = NavType.LongType })
        ) { entry ->
            val projectId = entry.arguments?.getLong("projectId") ?: return@composable
            val project by viewModel.observeProject(projectId).collectAsStateWithLifecycle(initialValue = null)
            val segments by viewModel.observeSegments(projectId).collectAsStateWithLifecycle(initialValue = emptyList())

            project?.let { proj ->
                val projRenderState = renderStates[projectId] ?: com.example.ui.RenderUiState()
                RenderScreen(
                    project = proj,
                    segments = segments,
                    settings = settings,
                    uiState = projRenderState,
                    onBack = { navController.popBackStack() },
                    onUpdateSettings = { syncMode, burnSub, origVol ->
                        viewModel.updateRenderSettings(proj, syncMode, burnSub, origVol)
                    },
                    onToggleKeepOriginalVideo = { enabled ->
                        viewModel.saveKeepOriginalVideo(enabled)
                    },
                    onUpdateSubtitleStyle = { fontId, fontPx, backdrop ->
                        viewModel.saveSubtitleStyle(fontId, fontPx, backdrop)
                    },
                    onUpdateStudioConfig = { cfg ->
                        viewModel.saveRenderStudioConfig(cfg)
                    },
                    onAddOverlayPhotoUri = { uri ->
                        viewModel.addRenderOverlayPhotoFromUri(uri)
                    },
                    onReplaceLogoUri = { uri ->
                        viewModel.addRenderOverlayPhotoFromUri(uri, replaceExisting = true)
                    },
                    onPickBgmUri = { uri -> viewModel.saveRenderBgmFromUri(uri) },
                    onClearBgm = { viewModel.clearRenderBgm() },
                    onUpdateBgmVolume = { vol -> viewModel.saveRenderBgmVolume(vol) },
                    onStartRender = { targetHeight ->
                        viewModel.startOnDeviceRender(projectId, targetHeight)
                    },
                    onTogglePauseRender = { viewModel.togglePauseRender(projectId) },
                    onCancelRender = { viewModel.cancelRender(projectId) },
                    onSaveToGallery = { viewModel.saveRenderedVideoToGallery(proj) },
                    onDismissDoneScreen = { viewModel.dismissRenderDoneScreen(projectId) },
                    onClearMessages = { viewModel.clearRenderMessages(projectId) },
                )
            }
        }

        composable(Routes.STORY_PICKER) {
            StoryPickerScreen(
                uiState = storyPickerState,
                hasGeminiKey = settings.hasGeminiKey,
                onBack = { navController.popBackStack() },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onSelectTab = { storyPickerViewModel.selectTab(it) },
                onUpdateUrlInput = { storyPickerViewModel.updateUrlInput(it) },
                onEvaluateLink = { storyPickerViewModel.evaluateLink(settings.geminiApiKeys) },
                onSendLinkToDownloader = { url ->
                    viewModel.fetchBilibiliVideo(url)
                    navController.navigate(Routes.BILIBILI)
                },
                onSelectGenre = { storyPickerViewModel.selectGenre(it) },
                onUpdateCustomGenreQuery = { storyPickerViewModel.updateCustomGenreQuery(it) },
                onSearchStories = { storyPickerViewModel.searchStories(settings.geminiApiKeys) },
                onClearError = { storyPickerViewModel.clearError() },
            )
        }

        composable(Routes.MANUAL_EDITOR) {
            ManualEditorScreen(
                uiState = manualEditorState,
                onBack = { navController.popBackStack() },
                onPickVideo = { uri -> manualEditorViewModel.pickVideo(uri) },
                onUpdateStudioConfig = { cfg -> manualEditorViewModel.updateStudioConfig(cfg) },
                onAddOverlayPhotoUri = { uri, isLogo -> manualEditorViewModel.addOverlayPhoto(uri, isLogo) },
                onPickBgmUri = { uri -> manualEditorViewModel.pickBgm(uri) },
                onClearBgm = { manualEditorViewModel.clearBgm() },
                onUpdateBgmVolume = { vol -> manualEditorViewModel.updateBgmVolume(vol) },
                onUpdateOriginalAudioVolume = { vol -> manualEditorViewModel.updateOriginalAudioVolume(vol) },
                onSelectTargetHeight = { h -> manualEditorViewModel.selectTargetHeight(h) },
                onMarkCutStart = { ms -> manualEditorViewModel.markCutStart(ms) },
                onCancelPendingCut = { manualEditorViewModel.cancelPendingCut() },
                onMarkCutEndAndAdd = { ms -> manualEditorViewModel.markCutEndAndAdd(ms) },
                onQuickCutRange = { s, e -> manualEditorViewModel.addQuickCutRange(s, e) },
                onRemoveCutRange = { id -> manualEditorViewModel.removeCutRange(id) },
                onUndoLastCut = { manualEditorViewModel.undoLastCut() },
                onClearAllCuts = { manualEditorViewModel.clearAllCuts() },
                onExportVideo = { manualEditorViewModel.exportVideo() },
                onCancelExport = { manualEditorViewModel.cancelExport() },
                onEditAgain = { manualEditorViewModel.editAgain() },
                onResetNewVideo = { manualEditorViewModel.resetForNewVideo() },
                onClearMessages = { manualEditorViewModel.clearMessages() },
            )
        }
    }
    }
}
