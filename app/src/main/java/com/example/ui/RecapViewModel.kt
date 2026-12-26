package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.ApiKeySettings
import com.example.data.local.DEFAULT_VOXCPM2_SERVER_URL
import com.example.data.local.ProjectEntity
import com.example.data.local.ProjectMode
import com.example.data.local.ProjectSegmentCount
import com.example.data.local.RecapDatabase
import com.example.data.local.SegmentEntity
import com.example.data.local.SettingsRepository
import com.example.data.local.StepStatus
import com.example.data.local.SyncMode
import com.example.data.local.TargetLanguage
import com.example.data.local.TranslationMode
import com.example.data.local.TranslationStyle
import com.example.data.local.VOICE_ENGINE_EDGE
import com.example.data.local.VOICE_ENGINE_GEMINI
import com.example.data.local.VOICE_ENGINE_SYSTEM
import com.example.data.local.VOICE_ENGINE_VOXCPM2
import com.example.data.remote.AssemblyAiService
import com.example.data.remote.BilibiliService
import com.example.data.remote.BilibiliVideoInfo
import com.example.data.remote.GeminiKeyPool
import com.example.data.remote.GeminiKeyStatus
import com.example.data.remote.GeminiModelOption
import com.example.data.remote.UniversalVideoDownloader
import com.example.data.remote.GeminiThumbnailService
import com.example.data.remote.GeminiTranslationService
import com.example.data.remote.ShortRecapScriptService
import com.example.data.remote.HookClipPlan
import com.example.data.remote.HookPlannerService
import com.example.data.remote.ThumbnailGenre
import com.example.data.remote.ThumbnailTextPosition
import com.example.data.remote.TranslationBatchResult
import com.example.data.remote.VideoThumbnailAnalysis
import com.example.ui.theme.MyanmarSubtitleFont
import com.example.media.AudioExtractor
import com.example.media.CombineOutputResult
import com.example.media.EpisodeOutputItem
import com.example.media.ExtractedVideoFrame
import com.example.media.FastVideoTools
import com.example.media.MediaTransferProgress
import com.example.media.AspectRatioPreset
import com.example.media.BurnIn
import com.example.media.FrameFillMode
import com.example.media.LookFilterPreset
import com.example.media.LookSpec
import com.example.media.MirrorMode
import com.example.media.OnDeviceVideoRenderer
import com.example.media.OverlayCorner
import com.example.media.OverlaySpec
import com.example.media.PhotoOverlayItem
import com.example.media.RenderProgress
import com.example.media.RenderSettings
import com.example.media.RenderStudioConfig
import com.example.media.SubtitleCue
import com.example.media.ThumbnailPosterRenderer
import com.example.media.ThumbnailPosterStyle
import com.example.media.VideoFrameExtractor
import com.example.media.VideoMetadataHelper
import com.example.media.VideoProbeResult
import com.example.service.RecapBackgroundService
import com.example.tts.AndroidDeviceTtsClient
import com.example.tts.AudioLoudnessNormalizer
import com.example.tts.DeviceTtsVoiceInfo
import com.example.tts.EdgeTtsClient
import com.example.tts.EdgeTtsRequest
import com.example.tts.EdgeTtsVoice
import com.example.tts.GeminiTtsClient
import com.example.tts.GeminiTtsRequest
import com.example.tts.GeminiTtsVoice
import com.example.tts.NaraModelDownloader
import com.example.tts.NaraOnnxTtsEngine
import com.example.tts.SavedVoiceClone
import com.example.tts.VoiceDownloadProgress
import com.example.tts.VoiceProfile
import com.example.tts.VoiceSampleRecorder
import com.example.tts.VoxCpm2Client
import com.example.tts.VoxCpm2RefMissingException
import com.example.tts.VoxCpm2Request
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

enum class TranscriptionStage(val label: String) {
    EXTRACT("အသံထုတ်"),
    PLAN("စီမံ"),
    TRANSCRIBE("စာဖော်"),
    MERGE("ပေါင်းစပ်"),
}

data class ImportUiState(
    val isProbing: Boolean = false,
    val probeResult: VideoProbeResult? = null,
    val projectName: String = "",
    val betterMode: Boolean = false,
    val isSubtitleMode: Boolean = false,
    val isShortRecapMode: Boolean = false,
    val isCopying: Boolean = false,
    val copyProgress: Int = 0,
    val errorMessage: String? = null,
)

data class TranscriptionUiState(
    val isRunning: Boolean = false,
    val activeStage: TranscriptionStage = TranscriptionStage.EXTRACT,
    val statusMessage: String = "",
    val elapsedSeconds: Int = 0,
    val errorMessage: String? = null,
)

data class TranslationUiState(
    val isRunning: Boolean = false,
    val progressText: String = "",
    val availableModels: List<GeminiModelOption> = emptyList(),
    val isRefreshingModels: Boolean = false,
    val manualPromptPreview: String = "",
    val manualStoryNotesJson: String? = null,
    val lastManualImportCount: Int? = null,
    val lastManualIgnoredOutsideCount: Int = 0,
    val lastManualIgnoredPartNumber: Int = 0,
    val lastManualMissingIds: List<Int> = emptyList(),
    val manualDeletedNotice: String? = null,
    val shortRecapTargetMinutes: Int = ShortRecapScriptService.DEFAULT_TARGET_MINUTES,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

data class VoiceOverUiState(
    val installedVoiceIds: Set<String> = emptySet(),
    val voiceSizes: Map<String, Long> = emptyMap(),
    val downloadProgress: VoiceDownloadProgress? = null,
    val isGenerating: Boolean = false,
    val generationProgressText: String = "",
    val currentSegmentIndex: Int = 0,
    val totalSegments: Int = 0,
    val playingAudioPath: String? = null,
    val previewingVoiceId: String? = null,
    val isSynthesizingPreview: Boolean = false,
    val isRecordingSample: Boolean = false,
    val recordingSeconds: Int = 0,
    val isTestingVoxCpm: Boolean = false,
    val isTestingEdgeTts: Boolean = false,
    val isTestingGeminiTts: Boolean = false,
    val deviceTtsVoices: List<DeviceTtsVoiceInfo> = emptyList(),
    val isLoadingDeviceVoices: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

data class RenderUiState(
    val isRendering: Boolean = false,
    val progress: RenderProgress = RenderProgress(0, ""),
    val extractedFrames: List<ExtractedVideoFrame> = emptyList(),
    val selectedFrameTimestampMs: Long? = null,
    val isExtractingFrames: Boolean = false,
    val showDoneScreen: Boolean = false,
    val savedToGallery: Boolean = false,
    val srtSaved: Boolean = false,
    val peakBatteryTempC: Float? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

data class KeyTestState(
    val assemblyTesting: Boolean = false,
    val assemblyResult: String? = null,
    val assemblySuccess: Boolean? = null,
    val geminiTesting: Boolean = false,
    val geminiResult: String? = null,
    val geminiSuccess: Boolean? = null,
    val geminiKeyStatuses: Map<String, GeminiKeyStatus> = emptyMap(),
)

data class BilibiliUiState(
    val lastInputUrl: String = "",
    val isFetching: Boolean = false,
    val currentInfo: BilibiliVideoInfo? = null,
    val history: List<BilibiliVideoInfo> = emptyList(),
    val selectedQn: Int = 64,
    val splitMode: com.example.data.remote.DownloadSplitMode = com.example.data.remote.DownloadSplitMode.BY_EPISODE,
    val splitMinutesText: String = "15",
    val customRangeStartText: String = "0:00",
    val customRangeEndText: String = "0:00",
    val downloadQueue: List<com.example.data.remote.DownloadQueueItem> = emptyList(),
    val isDownloading: Boolean = false,
    val downloadProgress: Int = 0,
    val downloadStatusText: String = "",
    val serverTesting: Boolean = false,
    val serverTestMessage: String? = null,
    val serverTestSuccess: Boolean? = null,
    val builtInEngineStatus: String? = null,
    val isUpdatingEngine: Boolean = false,
    val engineUpdateMessage: String? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

data class EpisodeMakerUiState(
    val probeResult: VideoProbeResult? = null,
    val isOpeningVideo: Boolean = false,
    val isSplitting: Boolean = false,
    val transferProgress: MediaTransferProgress = MediaTransferProgress(),
    val results: List<EpisodeOutputItem> = emptyList(),
    val tookSeconds: Long = 0L,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

data class CombineClipsUiState(
    val clips: List<VideoProbeResult> = emptyList(),
    val outputName: String = "",
    val availableStorageBytes: Long = 0L,
    val isReadingClips: Boolean = false,
    val isCombining: Boolean = false,
    val transferProgress: MediaTransferProgress = MediaTransferProgress(),
    val result: CombineOutputResult? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

data class ThumbnailMakerUiState(
    val sourceBitmap: Bitmap? = null,
    val referencePhotos: List<Bitmap> = emptyList(),
    val candidateVideoFrames: List<Bitmap> = emptyList(),
    val candidateFrameTimestampsMs: List<Long> = emptyList(),
    val bestFrameIndices: List<Int> = emptyList(),
    val videoAnalysis: VideoThumbnailAnalysis? = null,
    val isAnalyzingVideo: Boolean = false,
    val statusPanelText: String = "",
    val rewardPanelText: String = "",
    val showSystemPanels: Boolean = true,
    val showSystemHudRing: Boolean = false,
    val generatedPosterBitmap: Bitmap? = null,
    val renderedCoverBitmap: Bitmap? = null,
    val selectedGenre: ThumbnailGenre = ThumbnailGenre.MURIM,
    val posterStyle: ThumbnailPosterStyle = ThumbnailPosterStyle.EPIC_DONGHUA,
    val textPosition: ThumbnailTextPosition = ThumbnailTextPosition.TOP_LEFT,
    val suggestedTitles: List<String> = emptyList(),
    val selectedTitle: String = "",
    val bottomHookText: String = "",
    val storySummary: String = "",
    val customPosterPrompt: String = "",
    val styleReferenceBitmap: Bitmap? = null,
    val youtubeTitle: String = "",
    val youtubeDescription: String = "",
    val isGeneratingTitles: Boolean = false,
    val isGeneratingPoster: Boolean = false,
    val isGeneratingMetadata: Boolean = false,
    val durationLabel: String = "12:34",
    val isVideoSource: Boolean = false,
    val sourceDurationMs: Long = 0L,
    val currentPositionMs: Long = 0L,
    val sourceUri: Uri? = null,
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

data class SubtitleModeUiState(
    val videoProbe: VideoProbeResult? = null,
    val cues: List<SubtitleCue> = emptyList(),
    val subtitleSourceLabel: String = "",
    val isBurning: Boolean = false,
    val progress: Int = 0,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

data class HookMakerUiState(
    val sourceProjectId: Long? = null,
    val sourceUri: Uri? = null,
    val sourceTitle: String = "",
    val sourceDurationMs: Long = 0L,
    val cues: List<SubtitleCue> = emptyList(),
    val targetMinutes: Int = 5,
    val coldOpenHookSeconds: Int = 8,
    val clips: List<HookClipPlan> = emptyList(),
    val isAnalyzing: Boolean = false,
    val isExporting: Boolean = false,
    val exportPercent: Int = 0,
    val statusText: String = "",
    val planNote: String = "",
    val usedFallbackPlan: Boolean = false,
    val endingCtaEnabled: Boolean = true,
    val endingCtaText: String = FastVideoTools.DEFAULT_HOOK_CTA_TEXT,
    val endingCtaDurationSec: Int = 3,
    val shortsSafeCap: Boolean = true,
    val hookMode: com.example.data.remote.HookMode = com.example.data.remote.HookMode.STORY_SHORT,
    val shortsVertical916: Boolean = false,
    val burnPopCaptions: Boolean = false,
    val outputResult: CombineOutputResult? = null,
    val errorMessage: String? = null,
) {
    val subtitleCueCount: Int get() = cues.size
}

class RecapViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val dao = RecapDatabase.getInstance(appContext).recapDao()
    val settingsRepo = SettingsRepository(appContext)
    private val settingsRepoRef = settingsRepo
    private val assemblyAiService = AssemblyAiService()
    private val videoDownloader = UniversalVideoDownloader()
    private val geminiService = GeminiTranslationService()
    private val hookPlannerService = HookPlannerService()
    private val shortRecapService = ShortRecapScriptService()
    private val thumbnailAiService = GeminiThumbnailService()
    private val modelDownloader = NaraModelDownloader(appContext)
    private val ttsEngine = NaraOnnxTtsEngine(modelDownloader)
    private val edgeTtsClient = EdgeTtsClient()
    private val geminiTtsClient = GeminiTtsClient()
    private val deviceTtsClient = AndroidDeviceTtsClient(appContext)
    private val voxCpm2Client = VoxCpm2Client()
    private val sampleRecorder = VoiceSampleRecorder()
    private var sampleRecordJob: Job? = null
    private val videoRenderer = OnDeviceVideoRenderer(appContext)

    val projects: StateFlow<List<ProjectEntity>> = dao.observeAllProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val segmentCounts: StateFlow<Map<Long, Int>> = dao.observeSegmentCounts()
        .combine(MutableStateFlow(Unit)) { list: List<ProjectSegmentCount>, _ ->
            list.associate { it.projectId to it.count }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val settings: StateFlow<ApiKeySettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ApiKeySettings())

    private val _importState = MutableStateFlow(ImportUiState())
    val importState: StateFlow<ImportUiState> = _importState.asStateFlow()

    private val _transcriptionStates = MutableStateFlow<Map<Long, TranscriptionUiState>>(emptyMap())
    val transcriptionStates: StateFlow<Map<Long, TranscriptionUiState>> = _transcriptionStates.asStateFlow()

    private val _sharedGeminiModels = MutableStateFlow(geminiService.defaultModels)
    val sharedGeminiModels: StateFlow<List<GeminiModelOption>> = _sharedGeminiModels.asStateFlow()

    private val _translationStates = MutableStateFlow<Map<Long, TranslationUiState>>(emptyMap())
    val translationStates: StateFlow<Map<Long, TranslationUiState>> = _translationStates.asStateFlow()

    private val _voiceOverState = MutableStateFlow(VoiceOverUiState())
    val voiceOverState: StateFlow<VoiceOverUiState> = _voiceOverState.asStateFlow()

    private val _voiceOverStates = MutableStateFlow<Map<Long, VoiceOverUiState>>(emptyMap())
    val voiceOverStates: StateFlow<Map<Long, VoiceOverUiState>> = _voiceOverStates.asStateFlow()

    private val _renderStates = MutableStateFlow<Map<Long, RenderUiState>>(emptyMap())
    val renderStates: StateFlow<Map<Long, RenderUiState>> = _renderStates.asStateFlow()

    private val _keyTestState = MutableStateFlow(KeyTestState())
    val keyTestState: StateFlow<KeyTestState> = _keyTestState.asStateFlow()

    private val _bilibiliState = MutableStateFlow(BilibiliUiState())
    val bilibiliState: StateFlow<BilibiliUiState> = _bilibiliState.asStateFlow()

    private val _episodeState = MutableStateFlow(EpisodeMakerUiState())
    val episodeState: StateFlow<EpisodeMakerUiState> = _episodeState.asStateFlow()

    private val _combineState = MutableStateFlow(CombineClipsUiState())
    val combineState: StateFlow<CombineClipsUiState> = _combineState.asStateFlow()

    private val _thumbnailState = MutableStateFlow(ThumbnailMakerUiState())
    val thumbnailState: StateFlow<ThumbnailMakerUiState> = _thumbnailState.asStateFlow()

    private val _subtitleModeState = MutableStateFlow(SubtitleModeUiState())
    val subtitleModeState: StateFlow<SubtitleModeUiState> = _subtitleModeState.asStateFlow()

    private val _hookState = MutableStateFlow(HookMakerUiState())
    val hookState: StateFlow<HookMakerUiState> = _hookState.asStateFlow()

    private val transcriptionJobs = mutableMapOf<Long, Job>()
    private val transcriptionCancelFlags = mutableMapOf<Long, java.util.concurrent.atomic.AtomicBoolean>()
    private val transcriptionActiveCalls = mutableMapOf<Long, okhttp3.Call>()
    private val translationJobs = mutableMapOf<Long, Job>()
    private val voiceJobs = mutableMapOf<Long, Job>()
    private val renderJobs = mutableMapOf<Long, Job>()
    private val activeRenderers = mutableMapOf<Long, OnDeviceVideoRenderer>()
    private val ttsMutex = Mutex()
    private var frameExtractJob: Job? = null
    private var thumbnailPreviewJob: Job? = null
    private var episodeSplitJob: Job? = null
    private var combineClipsJob: Job? = null
    private var hookJob: Job? = null
    private var voiceDownloadJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null

    private fun updateTranscriptionState(
        projectId: Long,
        transform: (TranscriptionUiState) -> TranscriptionUiState,
    ) {
        _transcriptionStates.update { map ->
            val next = transform(map[projectId] ?: TranscriptionUiState())
            map + (projectId to next)
        }
    }

    private fun updateTranslationState(
        projectId: Long,
        transform: (TranslationUiState) -> TranslationUiState,
    ) {
        _translationStates.update { map ->
            val current = map[projectId] ?: TranslationUiState(availableModels = _sharedGeminiModels.value)
            map + (projectId to transform(current))
        }
    }

    private fun updateVoiceOverProjectState(
        projectId: Long,
        transform: (VoiceOverUiState) -> VoiceOverUiState,
    ) {
        _voiceOverStates.update { map ->
            val next = transform(map[projectId] ?: VoiceOverUiState())
            map + (projectId to next)
        }
    }

    private fun updateRenderState(
        projectId: Long,
        transform: (RenderUiState) -> RenderUiState,
    ) {
        _renderStates.update { map ->
            val next = transform(map[projectId] ?: RenderUiState())
            map + (projectId to next)
        }
    }

    init {
        refreshInstalledVoices()
    }

    fun observeProject(projectId: Long) = dao.observeProject(projectId)
    fun observeSegments(projectId: Long) = dao.observeSegments(projectId)

    // ==================== Settings & Keys ====================

    fun saveAppLanguage(languageCode: String) {
        viewModelScope.launch {
            settingsRepo.saveAppLanguage(languageCode)
        }
    }

    fun saveApiKeys(assemblyKey: String, geminiKeysRaw: String) {
        viewModelScope.launch {
            settingsRepo.saveApiKeys(assemblyKey, geminiKeysRaw)
            GeminiKeyPool.resetAllStatuses()
            _keyTestState.update { it.copy(geminiKeyStatuses = emptyMap()) }
        }
    }

    fun addGeminiApiKeys(rawAdditions: String) {
        viewModelScope.launch {
            val current = settingsRepo.getCurrentSettings().geminiApiKeys
            val merged = GeminiKeyPool.mergeKeys(current, rawAdditions)
            settingsRepo.saveGeminiApiKeys(merged)
            GeminiKeyPool.resetAllStatuses()
        }
    }

    fun removeGeminiApiKey(keyToRemove: String) {
        viewModelScope.launch {
            val remaining = settingsRepo.getCurrentSettings().geminiApiKeys.filterNot { it == keyToRemove }
            settingsRepo.saveGeminiApiKeys(remaining)
            GeminiKeyPool.resetKeyStatus(keyToRemove)
            _keyTestState.update { state ->
                state.copy(geminiKeyStatuses = state.geminiKeyStatuses - keyToRemove)
            }
        }
    }

    fun testAssemblyAiKey(key: String) {
        viewModelScope.launch {
            _keyTestState.update { it.copy(assemblyTesting = true, assemblyResult = null, assemblySuccess = null) }
            val res = assemblyAiService.verifyApiKey(key)
            _keyTestState.update {
                it.copy(
                    assemblyTesting = false,
                    assemblySuccess = res.isSuccess,
                    assemblyResult = res.getOrElse { err -> err.localizedMessage ?: "Verification failed" }
                )
            }
        }
    }

    fun testGeminiKey(rawKeysOrKey: String) {
        viewModelScope.launch {
            val savedKeys = settingsRepo.getCurrentSettings().geminiApiKeys
            val keysToTest = GeminiKeyPool.mergeKeys(savedKeys, rawKeysOrKey)
            if (keysToTest.isEmpty()) {
                _keyTestState.update {
                    it.copy(geminiTesting = false, geminiSuccess = false, geminiResult = "Gemini API Key ထည့်ပေးပါ။")
                }
                return@launch
            }
            _keyTestState.update { it.copy(geminiTesting = true, geminiResult = null, geminiSuccess = null) }

            val statusMap = linkedMapOf<String, GeminiKeyStatus>()
            var okCount = 0
            var limitCount = 0
            var invalidCount = 0
            var firstModels: List<GeminiModelOption>? = null

            for ((idx, k) in keysToTest.withIndex()) {
                _keyTestState.update {
                    it.copy(geminiResult = "Testing ${idx + 1}/${keysToTest.size}...", geminiKeyStatuses = statusMap.toMap())
                }
                val res = geminiService.verifyAndFetchModels(listOf(k))
                if (res.isSuccess) {
                    okCount++
                    statusMap[k] = GeminiKeyStatus.READY
                    GeminiKeyPool.markSuccess(k)
                    if (firstModels == null) firstModels = res.getOrNull()
                } else {
                    val msg = res.exceptionOrNull()?.message.orEmpty()
                    if (GeminiKeyPool.isQuotaOrRateLimitError(0, msg)) {
                        limitCount++
                        statusMap[k] = GeminiKeyStatus.RATE_LIMITED
                        GeminiKeyPool.markRateLimited(k, msg)
                    } else {
                        invalidCount++
                        statusMap[k] = GeminiKeyStatus.INVALID
                        GeminiKeyPool.markInvalid(k)
                    }
                }
            }

            firstModels?.let { _sharedGeminiModels.value = it }
            val summary = buildString {
                append("$okCount/${keysToTest.size} OK")
                if (limitCount > 0) append(" · $limitCount Limit")
                if (invalidCount > 0) append(" · $invalidCount Invalid")
                firstModels?.let { append(" (${it.size} models)") }
            }
            _keyTestState.update {
                it.copy(
                    geminiTesting = false,
                    geminiSuccess = okCount > 0,
                    geminiResult = summary,
                    geminiKeyStatuses = statusMap.toMap(),
                )
            }
        }
    }

    // ==================== Step 1: Video Import ====================

    fun resetImportState(isSubtitleMode: Boolean = false, isShortRecapMode: Boolean = false) {
        _importState.value = ImportUiState(
            isSubtitleMode = isSubtitleMode && !isShortRecapMode,
            isShortRecapMode = isShortRecapMode,
        )
    }

    fun onVideoSelected(uri: Uri) {
        viewModelScope.launch {
            _importState.update { it.copy(isProbing = true, errorMessage = null) }
            try {
                val probe = VideoMetadataHelper.probeVideo(appContext, uri)
                _importState.update { current ->
                    current.copy(
                        isProbing = false,
                        probeResult = probe,
                        projectName = current.projectName.ifBlank { probe.displayName },
                    )
                }
            } catch (e: Exception) {
                _importState.update {
                    it.copy(isProbing = false, errorMessage = e.localizedMessage ?: "Failed to read video metadata.")
                }
            }
        }
    }

    fun updateImportProjectName(name: String) {
        _importState.update { it.copy(projectName = name) }
    }

    fun updateImportBetterMode(enabled: Boolean) {
        _importState.update { it.copy(betterMode = enabled) }
    }

    fun createProjectFromImport(onCreated: (Long) -> Unit) {
        val state = _importState.value
        val probe = state.probeResult ?: return
        val cleanName = state.projectName.trim().ifBlank { probe.displayName }

        viewModelScope.launch {
            _importState.update { it.copy(isCopying = true, copyProgress = 0, errorMessage = null) }
            try {
                val folderKey = "proj_${System.currentTimeMillis()}"
                val (videoFile, thumbFile) = VideoMetadataHelper.copyVideoToWorkspace(
                    context = appContext,
                    sourceUri = probe.uri,
                    projectFolderName = folderKey,
                    totalBytesHint = probe.fileSizeBytes,
                    thumbnail = probe.previewThumbnail,
                ) { pct ->
                    _importState.update { it.copy(copyProgress = pct) }
                }

                val defaults = settingsRepo.getCurrentSettings()
                val newProject = if (state.isSubtitleMode) {
                    ProjectEntity(
                        name = cleanName,
                        videoPath = videoFile.absolutePath,
                        thumbnailPath = thumbFile?.absolutePath.orEmpty(),
                        durationMs = probe.durationMs,
                        width = probe.width,
                        height = probe.height,
                        fileSizeBytes = videoFile.length(),
                        hasAudio = probe.hasAudio,
                        betterMode = state.betterMode,
                        selectedVoiceId = defaults.preferredVoiceId,
                        voiceSpeed = 1.0f,
                        syncMode = SyncMode.TRIM_OR_HOLD.name,
                        translationStyle = TranslationStyle.TRANSLATE.name,
                        burnSubtitles = true,
                        originalAudioVolume = 1.0f,
                        step4Status = StepStatus.COMPLETED.name,
                        step5Status = StepStatus.LOCKED.name,
                        projectMode = ProjectMode.SUBTITLE.name,
                    )
                } else if (state.isShortRecapMode) {
                    ProjectEntity(
                        name = cleanName,
                        videoPath = videoFile.absolutePath,
                        thumbnailPath = thumbFile?.absolutePath.orEmpty(),
                        durationMs = probe.durationMs,
                        width = probe.width,
                        height = probe.height,
                        fileSizeBytes = videoFile.length(),
                        hasAudio = probe.hasAudio,
                        betterMode = state.betterMode,
                        selectedVoiceId = defaults.preferredVoiceId,
                        voiceSpeed = defaults.preferredSpeechSpeed,
                        translationStyle = TranslationStyle.RETELL.name,
                        originalAudioVolume = 0.0f,
                        projectMode = ProjectMode.SHORT_RECAP.name,
                    )
                } else {
                    ProjectEntity(
                        name = cleanName,
                        videoPath = videoFile.absolutePath,
                        thumbnailPath = thumbFile?.absolutePath.orEmpty(),
                        durationMs = probe.durationMs,
                        width = probe.width,
                        height = probe.height,
                        fileSizeBytes = videoFile.length(),
                        hasAudio = probe.hasAudio,
                        betterMode = state.betterMode,
                        selectedVoiceId = defaults.preferredVoiceId,
                        voiceSpeed = defaults.preferredSpeechSpeed,
                        projectMode = ProjectMode.DUBBING.name,
                    )
                }
                val id = dao.insertProject(newProject)
                _importState.update { it.copy(isCopying = false, copyProgress = 100) }
                onCreated(id)
                // Matching the Subtitle Mode video: auto-start transcription immediately when API key & audio exist.
                if (state.isSubtitleMode && defaults.hasAssemblyAiKey && probe.hasAudio) {
                    startTranscription(id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _importState.update {
                    it.copy(isCopying = false, errorMessage = e.localizedMessage ?: "Failed to copy video.")
                }
            }
        }
    }

    fun deleteProject(project: ProjectEntity) {
        val projectId = project.id
        transcriptionJobs.remove(projectId)?.cancel()
        translationJobs.remove(projectId)?.cancel()
        voiceJobs.remove(projectId)?.cancel()
        activeRenderers.remove(projectId)?.cancelRender()
        renderJobs.remove(projectId)?.cancel()
        _transcriptionStates.update { it - projectId }
        _translationStates.update { it - projectId }
        _voiceOverStates.update { it - projectId }
        _renderStates.update { it - projectId }

        viewModelScope.launch {
            dao.deleteProjectById(projectId)
            runCatching {
                File(project.videoPath).parentFile?.deleteRecursively()
            }
        }
    }

    fun renameProject(project: ProjectEntity, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            dao.updateProject(project.copy(name = trimmed, updatedAt = System.currentTimeMillis()))
        }
    }

    // ==================== Step 2: Transcription ====================

    fun updateSourceLanguage(project: ProjectEntity, langCode: String) {
        viewModelScope.launch {
            dao.updateProject(project.copy(sourceLanguage = langCode, updatedAt = System.currentTimeMillis()))
        }
    }

    fun startTranscription(projectId: Long) {
        if (transcriptionJobs[projectId]?.isActive == true) return
        val taskKey = "transcribe_$projectId"
        val job = viewModelScope.launch {
            val timerJob = launch {
                var sec = 0
                while (true) {
                    updateTranscriptionState(projectId) { it.copy(elapsedSeconds = sec) }
                    delay(1000L)
                    sec++
                }
            }

            val cancelFlag = java.util.concurrent.atomic.AtomicBoolean(false)
            transcriptionCancelFlags[projectId] = cancelFlag

            try {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                val apiKey = settingsRepo.getCurrentSettings().assemblyAiApiKey
                if (apiKey.isBlank()) {
                    error("ASSEMBLYAI_API_KEY is missing. Please add it in Settings.")
                }

                val shortName = project.name.take(24)
                RecapBackgroundService.updateTask(appContext, taskKey, "Transcribing: $shortName (extracting audio)")
                dao.updateProject(project.copy(step2Status = StepStatus.IN_PROGRESS.name))
                updateTranscriptionState(projectId) {
                    TranscriptionUiState(
                        isRunning = true,
                        activeStage = TranscriptionStage.EXTRACT,
                        statusMessage = "Extracting audio track locally...",
                    )
                }

                val projectDir = File(project.videoPath).parentFile ?: appContext.filesDir
                var lastExtractNotifyMs = 0L
                val audioFile = AudioExtractor.extractAudio(
                    videoFile = File(project.videoPath),
                    outputDir = projectDir,
                    durationMs = project.durationMs,
                    isCancelled = cancelFlag,
                ) { pct ->
                    if (!cancelFlag.get()) {
                        val now = System.currentTimeMillis()
                        if (now - lastExtractNotifyMs >= 450L || pct == 100) {
                            lastExtractNotifyMs = now
                            RecapBackgroundService.updateTask(appContext, taskKey, "Transcribing $shortName • Audio $pct%")
                        }
                        updateTranscriptionState(projectId) {
                            it.copy(statusMessage = "Extracting audio... $pct%")
                        }
                    }
                }

                if (cancelFlag.get()) throw CancellationException("Transcription cancelled.")

                RecapBackgroundService.updateTask(appContext, taskKey, "Uploading audio: $shortName")
                updateTranscriptionState(projectId) {
                    it.copy(
                        activeStage = TranscriptionStage.PLAN,
                        statusMessage = "Uploading audio to AssemblyAI...",
                    )
                }

                var lastUploadNotifyMs = 0L
                val uploadUrl = assemblyAiService.uploadAudio(
                    apiKey = apiKey,
                    audioFile = audioFile,
                    isCancelled = cancelFlag,
                    onActiveCall = { call ->
                        if (call != null) {
                            transcriptionActiveCalls[projectId] = call
                            if (cancelFlag.get()) call.cancel()
                        } else {
                            transcriptionActiveCalls.remove(projectId)
                        }
                    },
                ) { pct ->
                    if (!cancelFlag.get()) {
                        val now = System.currentTimeMillis()
                        if (now - lastUploadNotifyMs >= 450L || pct == 100) {
                            lastUploadNotifyMs = now
                            RecapBackgroundService.updateTask(appContext, taskKey, "Uploading $shortName • $pct%")
                        }
                        updateTranscriptionState(projectId) {
                            it.copy(statusMessage = "Uploading audio... $pct%")
                        }
                    }
                }

                RecapBackgroundService.updateTask(appContext, taskKey, "Transcribing speech: $shortName")
                updateTranscriptionState(projectId) {
                    it.copy(
                        activeStage = TranscriptionStage.TRANSCRIBE,
                        statusMessage = "Transcribing speech with AssemblyAI...",
                    )
                }

                val rawSegments = assemblyAiService.transcribeAudio(
                    apiKey = apiKey,
                    uploadUrl = uploadUrl,
                    sourceLanguage = project.sourceLanguage,
                    betterMode = project.betterMode,
                    isCancelled = cancelFlag,
                    onActiveCall = { call ->
                        if (call != null) {
                            transcriptionActiveCalls[projectId] = call
                            if (cancelFlag.get()) call.cancel()
                        } else {
                            transcriptionActiveCalls.remove(projectId)
                        }
                    },
                ) { statusMsg ->
                    RecapBackgroundService.updateTask(appContext, taskKey, "$shortName • $statusMsg")
                    updateTranscriptionState(projectId) { it.copy(statusMessage = statusMsg) }
                }

                updateTranscriptionState(projectId) {
                    it.copy(
                        activeStage = TranscriptionStage.MERGE,
                        statusMessage = "Merging ${rawSegments.size} subtitle segments...",
                    )
                }

                val entities = rawSegments.mapIndexed { idx, seg ->
                    SegmentEntity(
                        projectId = projectId,
                        orderIndex = idx,
                        startMs = seg.startMs,
                        endMs = seg.endMs,
                        sourceText = seg.text,
                    )
                }

                dao.deleteSegmentsForProject(projectId)
                dao.insertSegments(entities)
                val latest = dao.getProject(projectId) ?: project
                dao.updateProject(
                    latest.copy(
                        extractedAudioPath = audioFile.absolutePath,
                        step2Status = StepStatus.COMPLETED.name,
                        step3Status = if (latest.step3Status == StepStatus.LOCKED.name) StepStatus.READY.name else latest.step3Status,
                        updatedAt = System.currentTimeMillis(),
                    )
                )

                updateTranscriptionState(projectId) {
                    it.copy(
                        isRunning = false,
                        statusMessage = "Completed (${entities.size} segments)",
                        errorMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                dao.getProject(projectId)?.let { p ->
                    if (p.step2Status == StepStatus.IN_PROGRESS.name) {
                        dao.updateProject(p.copy(step2Status = StepStatus.READY.name))
                    }
                }
                updateTranscriptionState(projectId) {
                    it.copy(isRunning = false, statusMessage = "Cancelled")
                }
                throw e
            } catch (e: Exception) {
                dao.getProject(projectId)?.let { p ->
                    dao.updateProject(p.copy(step2Status = StepStatus.ERROR.name))
                }
                updateTranscriptionState(projectId) {
                    it.copy(
                        isRunning = false,
                        errorMessage = e.localizedMessage ?: "Transcription failed.",
                    )
                }
            } finally {
                timerJob.cancel()
                val wasRemoved = transcriptionCancelFlags.remove(projectId, cancelFlag)
                if (wasRemoved) {
                    transcriptionActiveCalls.remove(projectId)
                    transcriptionJobs.remove(projectId)
                    RecapBackgroundService.finishTask(appContext, taskKey)
                }
            }
        }
        transcriptionJobs[projectId] = job
    }

    fun cancelTranscription(projectId: Long) {
        transcriptionCancelFlags.remove(projectId)?.set(true)
        transcriptionActiveCalls.remove(projectId)?.cancel()
        transcriptionJobs.remove(projectId)?.cancel()
        RecapBackgroundService.finishTask(appContext, "transcribe_$projectId")
        updateTranscriptionState(projectId) {
            it.copy(
                isRunning = false,
                statusMessage = "ရပ်တန့်လိုက်ပါပြီ",
                errorMessage = null,
            )
        }
        viewModelScope.launch {
            dao.getProject(projectId)?.let { p ->
                if (p.step2Status == StepStatus.IN_PROGRESS.name) {
                    dao.updateProject(p.copy(step2Status = StepStatus.READY.name))
                }
            }
        }
    }

    fun clearTranscriptionError(projectId: Long) {
        updateTranscriptionState(projectId) { it.copy(errorMessage = null) }
    }

    fun updateSegmentSourceText(segment: SegmentEntity, newText: String) {
        viewModelScope.launch {
            dao.updateSegment(segment.copy(sourceText = newText))
        }
    }

    // ==================== Step 3: Translation ====================

    fun updateTranslationConfig(
        project: ProjectEntity,
        targetLanguage: TargetLanguage = TargetLanguage.valueOf(project.targetLanguage),
        mode: TranslationMode = TranslationMode.valueOf(project.translationMode),
        modelId: String = project.translationModel,
        style: TranslationStyle = TranslationStyle.valueOf(project.translationStyle),
    ) {
        viewModelScope.launch {
            if (style == TranslationStyle.RETELL) {
                // Retell is continuous narrator recap style; KOV cannot remain enabled.
                settingsRepo.saveKeepOriginalVideo(false)
            }
            dao.updateProject(
                project.copy(
                    targetLanguage = targetLanguage.name,
                    translationMode = mode.name,
                    translationModel = modelId,
                    translationStyle = style.name,
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    fun refreshGeminiModels(projectId: Long) {
        viewModelScope.launch {
            val apiKeys = settingsRepo.getCurrentSettings().geminiApiKeys
            if (apiKeys.isEmpty()) {
                updateTranslationState(projectId) {
                    it.copy(errorMessage = "Enter your GEMINI_API_KEY in Settings to refresh live models.")
                }
                return@launch
            }
            updateTranslationState(projectId) { it.copy(isRefreshingModels = true, errorMessage = null) }
            val result = geminiService.verifyAndFetchModels(apiKeys)
            result.fold(
                onSuccess = { list ->
                    _sharedGeminiModels.value = list
                    updateTranslationState(projectId) {
                        it.copy(
                            isRefreshingModels = false,
                            availableModels = list,
                            infoMessage = "Refreshed ${list.size} Gemini models",
                        )
                    }
                },
                onFailure = { err ->
                    updateTranslationState(projectId) {
                        it.copy(
                            isRefreshingModels = false,
                            errorMessage = err.localizedMessage ?: "Could not fetch Gemini models.",
                        )
                    }
                }
            )
        }
    }

    fun generateManualPrompt(
        project: ProjectEntity,
        segments: List<SegmentEntity>,
        partIndex: Int = 0,
    ): String {
        val lang = TargetLanguage.valueOf(project.targetLanguage)
        val style = TranslationStyle.valueOf(project.translationStyle)
        val parts = GeminiTranslationService.splitIntoManualParts(segments, project.durationMs)
        if (parts.isEmpty()) return ""
        val safePartIndex = partIndex.coerceIn(0, parts.lastIndex)
        val activePart = parts[safePartIndex]

        val previousLines = if (safePartIndex > 0) {
            val prevPart = parts[safePartIndex - 1]
            prevPart.segments
                .mapIndexed { localIdx, seg ->
                    Triple(prevPart.startOffset + localIdx, seg.sourceText, seg.translatedText)
                }
                .filter { it.third.isNotBlank() }
                .takeLast(GeminiTranslationService.PREVIOUS_LINES_CONTEXT_COUNT)
        } else {
            emptyList()
        }

        val savedNotes = _translationStates.value[project.id]?.manualStoryNotesJson
        val prompt = geminiService.buildPartPrompt(
            segments = activePart.segments,
            startIndexOffset = activePart.startOffset,
            partNumber = activePart.partNumber,
            totalParts = parts.size,
            targetLanguage = lang,
            style = style,
            previousTranslatedLines = previousLines,
            storyNotesJson = savedNotes,
        )
        updateTranslationState(project.id) { it.copy(manualPromptPreview = prompt) }
        return prompt
    }

    fun generateFixWrongLinesPrompt(
        project: ProjectEntity,
        segments: List<SegmentEntity>,
        problemIds: List<Int>,
    ): String {
        val lang = TargetLanguage.valueOf(project.targetLanguage)
        val style = TranslationStyle.valueOf(project.translationStyle)
        return geminiService.buildFixWrongLinesPrompt(segments, problemIds, lang, style)
    }

    fun deleteManualPart(projectId: Long, partIndex: Int) {
        viewModelScope.launch {
            try {
                val project = dao.getProject(projectId) ?: return@launch
                val segments = dao.getSegments(projectId)
                val parts = GeminiTranslationService.splitIntoManualParts(segments, project.durationMs)
                val safeIdx = partIndex.coerceIn(0, parts.lastIndex.coerceAtLeast(0))
                val targetPart = parts.getOrNull(safeIdx) ?: return@launch

                targetPart.segments.forEach { seg ->
                    if (seg.translatedText.isNotBlank()) {
                        dao.updateSegment(seg.copy(translatedText = ""))
                    }
                }
                dao.updateProject(
                    project.copy(
                        step3Status = StepStatus.READY.name,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
                updateTranslationState(projectId) {
                    it.copy(
                        manualDeletedNotice = "Part ${targetPart.partNumber} deleted (${targetPart.segments.size} lines). Copy it again to re-import.",
                        lastManualImportCount = null,
                        lastManualIgnoredOutsideCount = 0,
                        lastManualMissingIds = emptyList(),
                        errorMessage = null,
                        infoMessage = null,
                    )
                }
            } catch (e: Exception) {
                updateTranslationState(projectId) {
                    it.copy(errorMessage = e.localizedMessage ?: "Failed to clear part.")
                }
            }
        }
    }

    fun applyManualJson(projectId: Long, rawJson: String, partIndex: Int? = null) {
        viewModelScope.launch {
            try {
                val project = dao.getProject(projectId)
                val segments = dao.getSegments(projectId)
                if (segments.isEmpty()) error("No transcript segments available.")
                val targetLang = project?.let { TargetLanguage.valueOf(it.targetLanguage) } ?: TargetLanguage.MYANMAR

                val parts = GeminiTranslationService.splitIntoManualParts(segments, project?.durationMs ?: 0L)
                val activePart = if (partIndex != null && parts.isNotEmpty()) {
                    parts[partIndex.coerceIn(0, parts.lastIndex)]
                } else null

                val parsedResult = geminiService.parseTranslationResponse(
                    rawJson,
                    activePart?.startOffset ?: 0,
                    activePart?.segments?.size ?: segments.size,
                )
                val rawParsed = parsedResult.translations
                if (rawParsed.isEmpty()) error("Could not recognize translated items in JSON.")

                val partStartOffset = activePart?.startOffset ?: 0
                val partSize = activePart?.segments?.size ?: segments.size
                val partNumber = activePart?.partNumber ?: 1

                val filtered = GeminiTranslationService.filterManualTranslationsForPart(
                    rawTranslations = rawParsed,
                    isZeroBased = parsedResult.isZeroBased,
                    partStartOffset = partStartOffset,
                    partSize = partSize,
                )

                var updatedCount = 0
                filtered.acceptedInPart.forEach { (globalIdx, text) ->
                    val seg = segments.getOrNull(globalIdx)
                    if (seg != null) {
                        dao.updateSegment(seg.copy(translatedText = text))
                        updatedCount++
                    }
                }
                if (updatedCount == 0 && filtered.ignoredOutsidePartCount == 0) {
                    error("No matching segment IDs found in JSON (expected $partStartOffset to ${partStartOffset + partSize - 1}).")
                }

                val updatedSegments = dao.getSegments(projectId)
                val updatedParts = GeminiTranslationService.splitIntoManualParts(updatedSegments, project?.durationMs ?: 0L)
                val refreshedPart = if (partIndex != null && updatedParts.isNotEmpty()) {
                    updatedParts[partIndex.coerceIn(0, updatedParts.lastIndex)]
                } else null
                val partMissingIds = if (refreshedPart != null) {
                    GeminiTranslationService.findProblemSegmentIndices(
                        refreshedPart.segments,
                        refreshedPart.startOffset,
                        targetLang,
                    )
                } else {
                    GeminiTranslationService.findProblemSegmentIndices(updatedSegments, 0, targetLang)
                }

                val totalProblems = GeminiTranslationService.findProblemSegmentIndices(updatedSegments, 0, targetLang).size
                if (project != null) {
                    val allClean = totalProblems == 0
                    dao.updateProject(
                        project.copy(
                            step3Status = if (allClean) StepStatus.COMPLETED.name else StepStatus.READY.name,
                            step4Status = if (allClean && project.step4Status == StepStatus.LOCKED.name) StepStatus.READY.name else project.step4Status,
                            step5Status = if (allClean && project.isSubtitleMode() && project.step5Status == StepStatus.LOCKED.name) StepStatus.READY.name else project.step5Status,
                            updatedAt = System.currentTimeMillis(),
                        )
                    )
                }
                updateTranslationState(projectId) {
                    val nextNotes = parsedResult.notesJson ?: it.manualStoryNotesJson
                    it.copy(
                        manualStoryNotesJson = nextNotes,
                        lastManualImportCount = updatedCount,
                        lastManualIgnoredOutsideCount = filtered.ignoredOutsidePartCount,
                        lastManualIgnoredPartNumber = partNumber,
                        lastManualMissingIds = partMissingIds,
                        manualDeletedNotice = null,
                        errorMessage = if (updatedCount == 0 && filtered.ignoredOutsidePartCount > 0) {
                            "${filtered.ignoredOutsidePartCount} IDs were outside Part $partNumber and were ignored."
                        } else null,
                        infoMessage = if (partMissingIds.isEmpty() && filtered.ignoredOutsidePartCount == 0) {
                            "Part $partNumber imported ($updatedCount lines) · All clean!"
                        } else null,
                    )
                }
            } catch (e: Exception) {
                updateTranslationState(projectId) {
                    it.copy(errorMessage = e.localizedMessage ?: "Invalid JSON format.")
                }
            }
        }
    }

    fun cancelAutoTranslation(projectId: Long) {
        translationJobs.remove(projectId)?.cancel()
        updateTranslationState(projectId) {
            it.copy(
                isRunning = false,
                progressText = "Cancelled",
                errorMessage = null,
            )
        }
    }

    fun selectShortRecapTargetMinutes(projectId: Long, minutes: Int) {
        updateTranslationState(projectId) {
            it.copy(shortRecapTargetMinutes = minutes.coerceIn(5, 30))
        }
    }

    fun buildShortRecapManualPrompt(
        project: ProjectEntity,
        segments: List<SegmentEntity>,
        targetMinutes: Int,
    ): String {
        val targetLang = TargetLanguage.valueOf(project.targetLanguage)
        return ShortRecapScriptService.buildManualShortRecapPrompt(
            movieTitle = project.name,
            sourceSegments = segments,
            targetMinutes = targetMinutes,
            targetLanguage = targetLang,
        )
    }

    fun applyShortRecapManualJson(projectId: Long, rawJson: String, targetMinutes: Int) {
        viewModelScope.launch {
            runCatching {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                val sourceSegments = dao.getSegments(projectId)
                val targetLang = TargetLanguage.valueOf(project.targetLanguage)
                val beats = ShortRecapScriptService.parseShortRecapJson(rawJson, sourceSegments, targetLang)
                check(beats.isNotEmpty()) { "JSON ထဲက Recap စာကြောင်းတွေကို ဖတ်မရပါ" }
                val newSegments = ShortRecapScriptService.toSegmentEntities(projectId, beats)
                dao.deleteSegmentsForProject(projectId)
                dao.insertSegments(newSegments)
                dao.updateProject(
                    project.copy(
                        step3Status = StepStatus.COMPLETED.name,
                        step4Status = if (project.step4Status == StepStatus.LOCKED.name) StepStatus.READY.name else project.step4Status,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
                beats.size
            }.onSuccess { count ->
                updateTranslationState(projectId) {
                    it.copy(
                        errorMessage = null,
                        infoMessage = "Short Recap $count ခန်း ($targetMinutes မိနစ်စာ) ထည့်ပြီးပါပြီ!",
                    )
                }
            }.onFailure { err ->
                updateTranslationState(projectId) {
                    it.copy(errorMessage = err.message ?: "Short Recap JSON မမှန်ပါ")
                }
            }
        }
    }

    fun startShortRecapGeneration(projectId: Long, targetMinutes: Int) {
        if (translationJobs[projectId]?.isActive == true) return
        val taskKey = "translate_$projectId"
        val job = viewModelScope.launch {
            try {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                val sourceSegments = dao.getSegments(projectId)
                if (sourceSegments.isEmpty()) error("Transcription စာကြောင်းများ မရှိသေးပါ။ Step 2 ကို အရင်ပြီးအောင် လုပ်ပါ။")
                val apiKeys = settingsRepo.getCurrentSettings().geminiApiKeys
                val targetLang = TargetLanguage.valueOf(project.targetLanguage)

                updateTranslationState(projectId) {
                    it.copy(
                        isRunning = true,
                        shortRecapTargetMinutes = targetMinutes,
                        progressText = "AI က $targetMinutes မိနစ်စာ ဇာတ်လမ်းအနှစ်ချုပ် ရေးနေပါသည်...",
                        errorMessage = null,
                        infoMessage = null,
                    )
                }
                dao.updateProject(project.copy(step3Status = StepStatus.IN_PROGRESS.name))
                RecapBackgroundService.updateTask(appContext, taskKey, "Short Recap ${targetMinutes}m: ${project.name.take(20)}")

                val result = shortRecapService.generateShortRecap(
                    apiKeys = apiKeys,
                    preferredModelId = project.translationModel,
                    movieTitle = project.name,
                    sourceSegments = sourceSegments,
                    targetMinutes = targetMinutes,
                    targetLanguage = targetLang,
                ) { status ->
                    updateTranslationState(projectId) { it.copy(progressText = status) }
                }

                val newSegments = ShortRecapScriptService.toSegmentEntities(projectId, result.beats)
                dao.deleteSegmentsForProject(projectId)
                dao.insertSegments(newSegments)

                val latest = dao.getProject(projectId) ?: project
                dao.updateProject(
                    latest.copy(
                        step3Status = StepStatus.COMPLETED.name,
                        step4Status = if (latest.step4Status == StepStatus.LOCKED.name) StepStatus.READY.name else latest.step4Status,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
                updateTranslationState(projectId) {
                    it.copy(
                        isRunning = false,
                        progressText = "",
                        infoMessage = "$targetMinutes မိနစ်စာ Short Recap အခန်း ${newSegments.size} ခန်း ရေးပြီးပါပြီ (${result.modelUsed})! Step 4 Voice Over ကို တန်းသွားနိုင်ပါပြီ။",
                    )
                }
            } catch (e: CancellationException) {
                updateTranslationState(projectId) {
                    it.copy(isRunning = false, progressText = "", infoMessage = "Short Recap ရေးခြင်းကို ရပ်နားလိုက်ပါပြီ")
                }
                dao.getProject(projectId)?.let { p ->
                    dao.updateProject(p.copy(step3Status = StepStatus.READY.name))
                }
            } catch (e: Exception) {
                updateTranslationState(projectId) {
                    it.copy(
                        isRunning = false,
                        progressText = "",
                        errorMessage = e.localizedMessage ?: "Short Recap script generation failed.",
                    )
                }
                dao.getProject(projectId)?.let { p ->
                    dao.updateProject(p.copy(step3Status = StepStatus.ERROR.name))
                }
            } finally {
                RecapBackgroundService.finishTask(appContext, taskKey)
                translationJobs.remove(projectId)
            }
        }
        translationJobs[projectId] = job
    }

    fun startAutoTranslation(projectId: Long, forceRestart: Boolean = false) {
        if (translationJobs[projectId]?.isActive == true) return
        val taskKey = "translate_$projectId"
        val job = viewModelScope.launch {
            var latestSavedCount = 0
            var totalSegmentCount = 0
            try {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                val segments = dao.getSegments(projectId).toMutableList()
                totalSegmentCount = segments.size
                if (segments.isEmpty()) error("No transcript segments to translate.")

                val apiKeys = settingsRepo.getCurrentSettings().geminiApiKeys
                if (apiKeys.isEmpty()) {
                    error("GEMINI_API_KEY is missing. Please add it in Settings.")
                }

                val targetLang = TargetLanguage.valueOf(project.targetLanguage)
                val style = TranslationStyle.valueOf(project.translationStyle)
                val partSize = GeminiTranslationService.autoBatchSizeFor(style)

                // Exact per-line resume unless user explicitly asks to re-translate all from start
                val missingBatches = if (forceRestart) {
                    segments.indices.chunked(partSize)
                } else {
                    GeminiTranslationService.findContiguousMissingBatches(
                        segments = segments,
                        targetLanguage = targetLang,
                        maxBatchSize = partSize,
                    )
                }
                val alreadyCleanCount = if (forceRestart) {
                    0
                } else {
                    segments.size - missingBatches.sumOf { it.size }
                }
                latestSavedCount = alreadyCleanCount

                if (missingBatches.isEmpty()) {
                    dao.updateProject(
                        project.copy(
                            step3Status = StepStatus.COMPLETED.name,
                            step4Status = if (project.step4Status == StepStatus.LOCKED.name) StepStatus.READY.name else project.step4Status,
                            step5Status = if (project.isSubtitleMode() && project.step5Status == StepStatus.LOCKED.name) StepStatus.READY.name else project.step5Status,
                            updatedAt = System.currentTimeMillis(),
                        )
                    )
                    updateTranslationState(projectId) {
                        it.copy(
                            isRunning = false,
                            progressText = "Completed (${segments.size} segments)",
                            infoMessage = "စာကြောင်းအားလုံး (${segments.size}) ဘာသာပြန်ပြီးသားဖြစ်ပါတယ်။",
                        )
                    }
                    return@launch
                }

                val shortName = project.name.take(24)
                RecapBackgroundService.updateTask(appContext, taskKey, "Translating: $shortName")
                dao.updateProject(project.copy(step3Status = StepStatus.IN_PROGRESS.name))

                // Reload story notes persisted before an app kill or offline drop
                var storyNotesJson: String? = settingsRepo.getProjectStoryNotes(projectId)
                    ?: _translationStates.value[projectId]?.manualStoryNotesJson
                val totalBatches = missingBatches.size
                var doneCount = alreadyCleanCount

                fun buildPreviousLinesBefore(firstId: Int): List<Triple<Int, String, String>> {
                    val ctx = mutableListOf<Triple<Int, String, String>>()
                    var idx = firstId - 1
                    while (idx >= 0 && ctx.size < GeminiTranslationService.PREVIOUS_LINES_CONTEXT_COUNT) {
                        val s = segments[idx]
                        if (GeminiTranslationService.isValidTargetTranslation(s.translatedText, s.sourceText, targetLang)) {
                            ctx.add(0, Triple(idx, s.sourceText, s.translatedText))
                        }
                        idx--
                    }
                    return ctx
                }

                suspend fun applyResult(
                    batchIds: List<Int>,
                    result: TranslationBatchResult,
                ): Int {
                    if (!result.notesJson.isNullOrBlank()) {
                        storyNotesJson = result.notesJson
                        settingsRepo.saveProjectStoryNotes(projectId, result.notesJson)
                    }
                    var matched = 0
                    for (zeroId in batchIds) {
                        val seg = segments[zeroId]
                        val translated = if (result.isZeroBased) {
                            result.translations[zeroId]
                        } else {
                            result.translations[zeroId + 1] ?: result.translations[zeroId]
                        }
                        if (!translated.isNullOrBlank()) {
                            val updatedSeg = seg.copy(translatedText = translated)
                            dao.updateSegment(updatedSeg)
                            segments[zeroId] = updatedSeg
                            matched++
                        }
                    }
                    latestSavedCount = segments.count {
                        GeminiTranslationService.isValidTargetTranslation(it.translatedText, it.sourceText, targetLang)
                    }
                    return matched
                }

                val startBanner = if (alreadyCleanCount > 0) {
                    "Resuming from $alreadyCleanCount / ${segments.size} (Batch 1/$totalBatches)..."
                } else {
                    "Translating Part 1/$totalBatches (0 / ${segments.size})..."
                }
                updateTranslationState(projectId) {
                    it.copy(
                        isRunning = true,
                        manualStoryNotesJson = storyNotesJson ?: it.manualStoryNotesJson,
                        progressText = startBanner,
                        errorMessage = null,
                        infoMessage = null,
                    )
                }

                for ((batchIdx, batchIds) in missingBatches.withIndex()) {
                    val batchNumber = batchIdx + 1
                    val batchOffset = batchIds.first()
                    val batchSegments = batchIds.map { segments[it] }
                    val prevContext = buildPreviousLinesBefore(batchOffset)

                    RecapBackgroundService.updateTask(
                        appContext,
                        taskKey,
                        "Translating $shortName • $doneCount/${segments.size} (Batch $batchNumber/$totalBatches)",
                    )
                    updateTranslationState(projectId) {
                        it.copy(progressText = "Translating Part $batchNumber/$totalBatches ($doneCount / ${segments.size})...")
                    }

                    val failedOrIncomplete = try {
                        val result = geminiService.translateBatch(
                            apiKeys = apiKeys,
                            segments = batchSegments,
                            startIndexOffset = batchOffset,
                            targetLanguage = targetLang,
                            style = style,
                            selectedModelId = project.translationModel,
                            availableModels = _sharedGeminiModels.value,
                            partNumber = if (batchOffset > 0) batchNumber + 1 else 1,
                            totalParts = if (batchOffset > 0) totalBatches + 1 else totalBatches,
                            previousTranslatedLines = prevContext,
                            storyNotesJson = storyNotesJson,
                            onStatus = { status ->
                                updateTranslationState(projectId) {
                                    it.copy(progressText = "Translating Part $batchNumber/$totalBatches ($doneCount / ${segments.size}) · $status")
                                }
                            },
                        )
                        val matched = applyResult(batchIds, result)
                        matched == 0 || (batchIds.size > GeminiTranslationService.AUTO_SUB_BATCH_FALLBACK_SIZE && matched < (batchIds.size * 0.8))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val msg = e.message.orEmpty()
                        if (msg.contains("API_KEY_INVALID", ignoreCase = true) ||
                            msg.contains("API key not valid", ignoreCase = true) ||
                            msg.contains("HTTP 401")
                        ) {
                            throw e
                        }
                        if (batchIds.size > GeminiTranslationService.AUTO_SUB_BATCH_FALLBACK_SIZE) true else throw e
                    }

                    if (failedOrIncomplete) {
                        val subBatches = batchIds.chunked(GeminiTranslationService.AUTO_SUB_BATCH_FALLBACK_SIZE)
                        for ((subIdx, subIds) in subBatches.withIndex()) {
                            // Skip any sub-batch line that already came back cleanly!
                            val stillBad = subIds.filter { idx ->
                                !GeminiTranslationService.isValidTargetTranslation(segments[idx].translatedText, segments[idx].sourceText, targetLang)
                            }
                            if (stillBad.isEmpty()) continue
                            val subRuns = stillBad.fold(mutableListOf<MutableList<Int>>()) { acc, id ->
                                if (acc.isEmpty() || id != acc.last().last() + 1) {
                                    acc.add(mutableListOf(id))
                                } else {
                                    acc.last().add(id)
                                }
                                acc
                            }
                            for (runIds in subRuns) {
                                val runOffset = runIds.first()
                                val runSegs = runIds.map { segments[it] }
                                val runPrev = buildPreviousLinesBefore(runOffset)
                                updateTranslationState(projectId) {
                                    it.copy(
                                        progressText = "Retrying Part $batchNumber/$totalBatches (${subIdx + 1}/${subBatches.size}) · $latestSavedCount / ${segments.size}..."
                                    )
                                }
                                val subResult = geminiService.translateBatch(
                                    apiKeys = apiKeys,
                                    segments = runSegs,
                                    startIndexOffset = runOffset,
                                    targetLanguage = targetLang,
                                    style = style,
                                    selectedModelId = project.translationModel,
                                    availableModels = _sharedGeminiModels.value,
                                    partNumber = if (runOffset > 0) 2 else 1,
                                    totalParts = maxOf(totalBatches, 2),
                                    previousTranslatedLines = runPrev,
                                    storyNotesJson = storyNotesJson,
                                    onStatus = { status ->
                                        updateTranslationState(projectId) {
                                            it.copy(progressText = "Part $batchNumber/$totalBatches (${subIdx + 1}/${subBatches.size}) · $status")
                                        }
                                    },
                                )
                                applyResult(runIds, subResult)
                            }
                        }
                    }

                    doneCount = latestSavedCount
                    updateTranslationState(projectId) {
                        it.copy(
                            manualStoryNotesJson = storyNotesJson ?: it.manualStoryNotesJson,
                            progressText = "Translated $doneCount / ${segments.size} segments (Part $batchNumber/$totalBatches)...",
                        )
                    }
                }

                // Automatic catch-up passes for any missing, blank, copied, or CJK-leftover lines
                val maxCatchUpPasses = 2
                for (pass in 1..maxCatchUpPasses) {
                    val badIndices = GeminiTranslationService.findProblemSegmentIndices(segments, 0, targetLang)
                    if (badIndices.isEmpty()) break

                    val catchUpChunks = mutableListOf<List<Int>>()
                    var run = mutableListOf<Int>()
                    for (id in badIndices) {
                        if (run.isNotEmpty() && (id != run.last() + 1 || run.size >= 10)) {
                            catchUpChunks.add(run)
                            run = mutableListOf()
                        }
                        run.add(id)
                    }
                    if (run.isNotEmpty()) catchUpChunks.add(run)

                    var fixedAnyInPass = false
                    for ((chunkIdx, chunkIds) in catchUpChunks.withIndex()) {
                        currentCoroutineContext().ensureActive()
                        val chunkOffset = chunkIds.first()
                        val chunkSegs = chunkIds.map { segments[it] }
                        val chunkPrev = buildPreviousLinesBefore(chunkOffset)
                        val cjkNow = GeminiTranslationService.findProblemSegmentIndices(segments, 0, targetLang)
                            .count { GeminiTranslationService.containsCjkCharacters(segments[it].translatedText) }
                        RecapBackgroundService.updateTask(
                            appContext,
                            taskKey,
                            "Retrying remaining • ${badIndices.size} left (Pass $pass/$maxCatchUpPasses)",
                        )
                        updateTranslationState(projectId) {
                            it.copy(
                                progressText = if (cjkNow > 0) {
                                    "တရုတ်စာ/ကျန်နေသော စာကြောင်း ${badIndices.size} ကြောင်း ပြန်ဘာသာပြန်နေသည် (${chunkIdx + 1}/${catchUpChunks.size})..."
                                } else {
                                    "ကျန်နေသော စာကြောင်း ${badIndices.size} ကြောင်း ပြန်ဘာသာပြန်နေသည် (${chunkIdx + 1}/${catchUpChunks.size})..."
                                },
                            )
                        }
                        try {
                            val retryResult = geminiService.translateBatch(
                                apiKeys = apiKeys,
                                segments = chunkSegs,
                                startIndexOffset = chunkOffset,
                                targetLanguage = targetLang,
                                style = style,
                                selectedModelId = project.translationModel,
                                availableModels = _sharedGeminiModels.value,
                                partNumber = 1,
                                totalParts = 1,
                                previousTranslatedLines = chunkPrev,
                                storyNotesJson = storyNotesJson,
                                onStatus = { status ->
                                    updateTranslationState(projectId) {
                                        it.copy(progressText = "Retry $pass/$maxCatchUpPasses (${chunkIdx + 1}/${catchUpChunks.size}) · $status")
                                    }
                                },
                            )
                            val beforeCount = latestSavedCount
                            applyResult(chunkIds, retryResult)
                            if (latestSavedCount > beforeCount) fixedAnyInPass = true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val msg = e.message.orEmpty()
                            if (msg.contains("API_KEY_INVALID", ignoreCase = true) ||
                                msg.contains("API key not valid", ignoreCase = true) ||
                                msg.contains("HTTP 401")
                            ) {
                                throw e
                            }
                        }
                    }
                    doneCount = latestSavedCount
                    if (!fixedAnyInPass && pass >= 2) break
                }

                val remainingBad = GeminiTranslationService.findProblemSegmentIndices(segments, 0, targetLang)
                val cjkLeftoverCount = remainingBad.count {
                    GeminiTranslationService.containsCjkCharacters(segments[it].translatedText)
                }
                val latest = dao.getProject(projectId) ?: project
                if (remainingBad.isEmpty()) {
                    dao.updateProject(
                        latest.copy(
                            step3Status = StepStatus.COMPLETED.name,
                            step4Status = if (latest.step4Status == StepStatus.LOCKED.name) StepStatus.READY.name else latest.step4Status,
                            step5Status = if (latest.isSubtitleMode() && latest.step5Status == StepStatus.LOCKED.name) StepStatus.READY.name else latest.step5Status,
                            updatedAt = System.currentTimeMillis(),
                        )
                    )
                    updateTranslationState(projectId) {
                        it.copy(
                            isRunning = false,
                            progressText = "Completed (${segments.size} segments)",
                            errorMessage = null,
                            infoMessage = "ဘာသာပြန် ပြီးဆုံးပါပြီ (${segments.size} ကြောင်း)။",
                        )
                    }
                } else {
                    dao.updateProject(
                        latest.copy(
                            step3Status = StepStatus.READY.name,
                            updatedAt = System.currentTimeMillis(),
                        )
                    )
                    val detailBurmese = if (cjkLeftoverCount > 0) {
                        "စာကြောင်း ${remainingBad.size} ကြောင်း မပြီးသေးပါ (တရုတ်စာ $cjkLeftoverCount ကြောင်း ကျန်နေပါသေးသည်)။ ဆက်ဘာသာပြန်ရန်ကို နှိပ်ပြီး အဲ့စာကြောင်းတွေကို ပြန်ပြန်ပေးပါ။"
                    } else {
                        "စာကြောင်း ${remainingBad.size} ကြောင်း ကျန်နေပါသေးသည် ($doneCount / ${segments.size})။ ဆက်ဘာသာပြန်ရန်ကို နှိပ်ပြီး ဆက်ပြန်ပေးပါ။"
                    }
                    updateTranslationState(projectId) {
                        it.copy(
                            isRunning = false,
                            progressText = "Saved $doneCount / ${segments.size} (${remainingBad.size} left)",
                            infoMessage = null,
                            errorMessage = detailBurmese,
                        )
                    }
                }
            } catch (e: CancellationException) {
                dao.getProject(projectId)?.let { p ->
                    if (p.step3Status == StepStatus.IN_PROGRESS.name) {
                        dao.updateProject(p.copy(step3Status = StepStatus.READY.name))
                    }
                }
                updateTranslationState(projectId) {
                    it.copy(
                        isRunning = false,
                        progressText = "Saved $latestSavedCount / $totalSegmentCount",
                        infoMessage = if (latestSavedCount > 0) {
                            "$latestSavedCount / $totalSegmentCount နေရာအထိ သိမ်းထားပြီးပါပြီ။ Resume နှိပ်ရင် ရောက်တဲ့နေရာက ဆက်လုပ်ပေးပါမယ်။"
                        } else null,
                    )
                }
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage.orEmpty()
                val isOffline = e is java.net.UnknownHostException ||
                    e is java.net.ConnectException ||
                    msg.contains("Unable to resolve host", ignoreCase = true) ||
                    msg.contains("No address associated", ignoreCase = true)
                val isTimeout = e is java.net.SocketTimeoutException ||
                    msg.contains("timeout", ignoreCase = true)
                val isOverloaded = msg.contains("HTTP 503", ignoreCase = true) ||
                    msg.contains("high demand", ignoreCase = true) ||
                    msg.contains("overloaded", ignoreCase = true)
                dao.getProject(projectId)?.let { p ->
                    dao.updateProject(
                        p.copy(
                            step3Status = if (isOffline || isTimeout || isOverloaded || latestSavedCount > 0) StepStatus.READY.name else StepStatus.ERROR.name,
                            updatedAt = System.currentTimeMillis(),
                        )
                    )
                }
                updateTranslationState(projectId) {
                    it.copy(
                        isRunning = false,
                        progressText = if (latestSavedCount > 0) "Saved $latestSavedCount / $totalSegmentCount" else "",
                        errorMessage = when {
                            isOffline -> "လိုင်းပြတ်သွားပါတယ် — ပြန်ချိတ်ပြီး Resume နှိပ်ရင် $latestSavedCount / $totalSegmentCount နေရာကနေ ဆက်ဘာသာပြန်ပေးပါမယ်။"
                            isTimeout -> "Gemini တုံ့ပြန်ချိန် 120s ကျော်သွားပါတယ် — ပြန်နှိပ်ရင် $latestSavedCount / $totalSegmentCount နေရာကနေ ဆက်ဘာသာပြန်ပေးပါမယ်။"
                            isOverloaded -> "Gemini ဆာဗာ လူသုံးများနေပါတယ် (503) — Model အားလုံးကို အလိုအလျောက် ပြောင်းစမ်းပြီးပါပြီ။ စက္ကန့်အနည်းငယ်စောင့်ပြီး ပြန်နှိပ်ရင် $latestSavedCount / $totalSegmentCount နေရာကနေ ဆက်ဘာသာပြန်ပေးပါမယ်။"
                            else -> msg.ifBlank { "Translation failed." }
                        },
                    )
                }
            } finally {
                translationJobs.remove(projectId)
                RecapBackgroundService.finishTask(appContext, taskKey)
            }
        }
        translationJobs[projectId] = job
    }

    fun updateSegmentTranslatedText(segment: SegmentEntity, newText: String) {
        viewModelScope.launch {
            dao.updateSegment(segment.copy(translatedText = newText))
        }
    }

    fun clearTranslationMessages(projectId: Long) {
        updateTranslationState(projectId) { it.copy(errorMessage = null, infoMessage = null) }
    }

    // ==================== Step 4: Voice Over (Kokoro ONNX Nara Mini v1) ====================

    fun refreshInstalledVoices() {
        val installed = mutableSetOf<String>()
        val sizes = mutableMapOf<String, Long>()
        for (v in VoiceProfile.ALL_VOICES) {
            if (modelDownloader.isVoiceInstalled(v.id)) {
                installed.add(v.id)
            }
            sizes[v.id] = modelDownloader.getVoiceDiskSizeBytes(v.id)
        }
        _voiceOverState.update {
            it.copy(installedVoiceIds = installed, voiceSizes = sizes)
        }
    }

    fun downloadVoicePack(profile: VoiceProfile) {
        if (voiceDownloadJob?.isActive == true) return
        val taskKey = "download_voice_${profile.id}"
        voiceDownloadJob = viewModelScope.launch {
            _voiceOverState.update {
                it.copy(
                    downloadProgress = VoiceDownloadProgress(
                        voiceId = profile.id,
                        currentFile = "voice.json",
                        fileIndex = 1,
                        totalFiles = 3,
                        downloadedBytes = 0L,
                        totalBytes = profile.expectedFileBytes("voice.json"),
                        overallDownloadedBytes = 0L,
                        overallTotalBytes = profile.expectedSizeBytes,
                    ),
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            RecapBackgroundService.updateTask(
                appContext,
                taskKey,
                "${profile.displayName} • 0%",
            )
            try {
                modelDownloader.downloadVoice(profile) { progress ->
                    _voiceOverState.update { it.copy(downloadProgress = progress) }
                    val pct = (progress.overallFraction * 100).toInt().coerceIn(0, 100)
                    val doneMb = progress.overallDownloadedBytes / (1024f * 1024f)
                    val totalMb = progress.overallTotalBytes.coerceAtLeast(1L) / (1024f * 1024f)
                    RecapBackgroundService.updateTask(
                        appContext,
                        taskKey,
                        String.format(
                            java.util.Locale.US,
                            "%s • %.1f / %.0f MB (%d%%)",
                            profile.id,
                            doneMb,
                            totalMb,
                            pct,
                        ),
                    )
                }
                refreshInstalledVoices()
                _voiceOverState.update {
                    it.copy(
                        downloadProgress = null,
                        infoMessage = "${profile.displayName} ONNX အသံဖိုင် အသင့်ဖြစ်ပါပြီ။",
                    )
                }
            } catch (e: CancellationException) {
                _voiceOverState.update {
                    it.copy(
                        downloadProgress = null,
                        infoMessage = "ဒေါင်းလုဒ် ရပ်တန့်လိုက်ပါပြီ — ပြန်နှိပ်ရင် ဆက်ဒေါင်းပေးပါမယ်။",
                    )
                }
                throw e
            } catch (e: Exception) {
                _voiceOverState.update {
                    it.copy(
                        downloadProgress = null,
                        errorMessage = e.localizedMessage ?: "အသံဖိုင် ဒေါင်းလုဒ် မအောင်မြင်ပါ။",
                    )
                }
            } finally {
                voiceDownloadJob = null
                RecapBackgroundService.finishTask(appContext, taskKey)
            }
        }
    }

    fun cancelVoiceDownload() {
        voiceDownloadJob?.cancel()
        voiceDownloadJob = null
        _voiceOverState.update { it.copy(downloadProgress = null) }
    }

    fun deleteVoicePack(voiceId: String) {
        viewModelScope.launch {
            ttsEngine.release()
            modelDownloader.deleteVoice(voiceId)
            refreshInstalledVoices()
        }
    }

    fun selectVoiceProfile(project: ProjectEntity, voiceId: String) {
        viewModelScope.launch {
            dao.updateProject(project.copy(selectedVoiceId = voiceId, updatedAt = System.currentTimeMillis()))
            settingsRepo.saveVoiceDefaults(voiceId, project.voiceSpeed)
        }
    }

    fun updateVoiceSpeed(project: ProjectEntity, speed: Float) {
        viewModelScope.launch {
            dao.updateProject(project.copy(voiceSpeed = speed, updatedAt = System.currentTimeMillis()))
            settingsRepo.saveVoiceDefaults(project.selectedVoiceId, speed)
        }
    }

    fun cancelTranslation(projectId: Long) {
        translationJobs.remove(projectId)?.cancel()
        RecapBackgroundService.finishTask(appContext, "trans_$projectId")
        updateTranslationState(projectId) {
            it.copy(
                isRunning = false,
                progressText = "",
                infoMessage = "Translation ရပ်နားလိုက်ပါပြီ။",
            )
        }
        viewModelScope.launch {
            dao.getProject(projectId)?.let { proj ->
                if (proj.step3Status == StepStatus.IN_PROGRESS.name) {
                    dao.updateProject(proj.copy(step3Status = StepStatus.READY.name, updatedAt = System.currentTimeMillis()))
                }
            }
        }
    }

    fun previewVoiceSample(projectId: Long, voiceId: String, speed: Float) {
        val currentPath = File(appContext.cacheDir, "preview_${voiceId}.wav").absolutePath
        // Tap again while playing to stop immediately
        if (_voiceOverState.value.playingAudioPath == currentPath && _voiceOverState.value.previewingVoiceId == voiceId) {
            stopAudioPlayback()
            updateVoiceOverProjectState(projectId) {
                it.copy(previewingVoiceId = null, isSynthesizingPreview = false, generationProgressText = "")
            }
            return
        }
        viewModelScope.launch {
            try {
                if (!modelDownloader.isVoiceInstalled(voiceId)) {
                    error("ကျေးဇူးပြု၍ ${VoiceProfile.byId(voiceId).displayName} ONNX pack ကို အရင်ဒေါင်းလုဒ်လုပ်ပါ။")
                }
                val sampleFile = File(appContext.cacheDir, "preview_${voiceId}.wav")
                val sampleText = "မင်္ဂလာပါ။ ကျွန်တော်တို့ ရုပ်ရှင်ဇာတ်လမ်းအကျဉ်းကို စတင်ကြည့်ရှုကြပါစို့။"
                val hasCached = sampleFile.exists() && sampleFile.length() > 1024L
                if (!hasCached) {
                    updateVoiceOverProjectState(projectId) {
                        it.copy(
                            previewingVoiceId = voiceId,
                            isSynthesizingPreview = true,
                            generationProgressText = "Generating ${VoiceProfile.byId(voiceId).displayName} sample...",
                            errorMessage = null,
                        )
                    }
                    ttsMutex.withLock {
                        ttsEngine.synthesizeToWav(sampleText, voiceId, speed, sampleFile)
                    }
                }
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        previewingVoiceId = voiceId,
                        isSynthesizingPreview = false,
                        generationProgressText = "",
                        errorMessage = null,
                    )
                }
                togglePlayAudio(sampleFile.absolutePath)
            } catch (e: Exception) {
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        previewingVoiceId = null,
                        isSynthesizingPreview = false,
                        generationProgressText = "",
                        errorMessage = e.localizedMessage ?: "Preview failed.",
                    )
                }
            }
        }
    }

    fun setVoiceEngine(engine: String) {
        viewModelScope.launch {
            settingsRepo.saveVoiceEngine(engine)
        }
    }

    fun saveVoxCpmConfig(
        serverUrl: String,
        hfToken: String,
        controlInstruction: String,
        promptText: String,
        usePromptText: Boolean,
        denoise: Boolean,
        cfgValue: Float,
    ) {
        viewModelScope.launch {
            settingsRepo.saveVoxCpmConfig(
                serverUrl = serverUrl,
                hfToken = hfToken,
                controlInstruction = controlInstruction,
                promptText = promptText,
                usePromptText = usePromptText,
                denoise = denoise,
                cfgValue = cfgValue,
            )
        }
    }

    fun saveVoxCpmSteadyPace(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveVoxCpmSteadyPace(enabled)
        }
    }

    fun saveRenderVoiceSpeed(speed: Float) {
        viewModelScope.launch {
            settingsRepo.saveRenderVoiceSpeed(speed)
        }
    }

    fun saveRenderVoicePitchSemitones(semitones: Float) {
        viewModelScope.launch {
            settingsRepo.saveRenderVoicePitchSemitones(semitones)
        }
    }

    fun savePauseBetweenLines(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.savePauseBetweenLines(enabled)
        }
    }

    fun saveKeepOriginalVideo(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveKeepOriginalVideo(enabled)
        }
    }

    fun saveCurrentVoiceClone(projectId: Long, cloneName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cleanName = cloneName.trim()
                if (cleanName.isBlank()) error("Please enter a name for this voice clone.")
                val s = settingsRepo.getCurrentSettings()
                val srcFile = s.voxCpmRefAudioPath
                    .takeIf { it.isNotBlank() }
                    ?.let { File(it) }
                    ?.takeIf { it.exists() && it.length() > 0L }
                if (srcFile == null && s.voxCpmControlInstruction.isBlank()) {
                    error("Pick or record a voice sample (or enter a Voice Style) before saving.")
                }

                val clonesDir = File(appContext.filesDir, "voice_clones").apply { mkdirs() }
                val id = UUID.randomUUID().toString().take(12)
                var permanentPath = ""
                var displayName = s.voxCpmRefAudioName
                if (srcFile != null) {
                    val ext = srcFile.extension.lowercase()
                        .takeIf { it in setOf("wav", "mp3", "m4a", "ogg", "opus", "flac", "mp4") }
                        ?: "wav"
                    val destFile = File(clonesDir, "clone_${id}.$ext")
                    srcFile.copyTo(destFile, overwrite = true)
                    permanentPath = destFile.absolutePath
                    if (displayName.isBlank()) displayName = srcFile.name
                }

                val newClone = SavedVoiceClone(
                    id = id,
                    name = cleanName,
                    audioPath = permanentPath,
                    audioDisplayName = displayName,
                    controlInstruction = s.voxCpmControlInstruction.trim(),
                    promptText = s.voxCpmPromptText.trim(),
                    usePromptText = s.voxCpmUsePromptText,
                    denoise = s.voxCpmDenoise,
                    cfgValue = s.voxCpmCfgValue,
                    createdAt = System.currentTimeMillis(),
                )
                val updated = listOf(newClone) + s.savedVoiceClones
                settingsRepo.saveVoiceClonesList(updated)
                updateVoiceOverProjectState(projectId) {
                    it.copy(errorMessage = null, infoMessage = "Saved voice clone \"$cleanName\" for reuse in future videos.")
                }
            } catch (e: Exception) {
                updateVoiceOverProjectState(projectId) {
                    it.copy(errorMessage = e.localizedMessage ?: "Failed to save voice clone.")
                }
            }
        }
    }

    fun applySavedVoiceClone(projectId: Long, clone: SavedVoiceClone) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val s = settingsRepo.getCurrentSettings()
                val cloneFile = clone.audioPath.takeIf { it.isNotBlank() }?.let { File(it) }
                if (clone.audioPath.isNotBlank() && (cloneFile == null || !cloneFile.exists())) {
                    error("Saved audio file for \"${clone.name}\" was not found.")
                }
                settingsRepo.saveVoiceEngine(VOICE_ENGINE_VOXCPM2)
                settingsRepo.saveVoxCpmReferenceAudio(
                    path = cloneFile?.absolutePath.orEmpty(),
                    displayName = clone.audioDisplayName.ifBlank { clone.name },
                )
                settingsRepo.saveVoxCpmConfig(
                    serverUrl = s.voxCpmServerUrl,
                    hfToken = s.hfToken,
                    controlInstruction = clone.controlInstruction,
                    promptText = clone.promptText,
                    usePromptText = clone.usePromptText,
                    denoise = clone.denoise,
                    cfgValue = clone.cfgValue,
                )
                updateVoiceOverProjectState(projectId) {
                    it.copy(errorMessage = null, infoMessage = "Loaded saved voice: ${clone.name}")
                }
            } catch (e: Exception) {
                updateVoiceOverProjectState(projectId) {
                    it.copy(errorMessage = e.localizedMessage ?: "Could not load saved voice clone.")
                }
            }
        }
    }

    fun deleteSavedVoiceClone(clone: SavedVoiceClone) {
        viewModelScope.launch(Dispatchers.IO) {
            stopAudioPlayback()
            val s = settingsRepo.getCurrentSettings()
            val updated = s.savedVoiceClones.filterNot { it.id == clone.id }
            settingsRepo.saveVoiceClonesList(updated)

            // Only delete files stored inside our dedicated voice_clones directory
            if (clone.audioPath.isNotBlank()) {
                val clonesDir = File(appContext.filesDir, "voice_clones").canonicalPath
                val target = File(clone.audioPath)
                runCatching {
                    if (target.exists() && target.canonicalPath.startsWith(clonesDir)) {
                        target.delete()
                    }
                }
                if (s.voxCpmRefAudioPath == clone.audioPath) {
                    settingsRepo.saveVoxCpmReferenceAudio("", "")
                }
            }
        }
    }

    fun importVoxCpmReferenceSample(projectId: Long, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val displayName = resolveUriDisplayName(uri).ifBlank { "voice_sample.wav" }
                val ext = displayName.substringAfterLast('.', "wav")
                    .lowercase()
                    .takeIf { it in setOf("wav", "mp3", "m4a", "ogg", "opus", "flac", "mp4") }
                    ?: "wav"
                val samplesDir = File(appContext.filesDir, "voice_samples").apply { mkdirs() }
                val dest = File(samplesDir, "voxcpm_ref.$ext")
                // Remove old reference files with different extensions
                samplesDir.listFiles()?.forEach { old ->
                    if (old.name.startsWith("voxcpm_ref.") && old.absolutePath != dest.absolutePath) {
                        old.delete()
                    }
                }
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: error("Could not read selected audio file.")
                input.use { src ->
                    dest.outputStream().use { out ->
                        src.copyTo(out)
                    }
                }
                if (dest.length() < 1024L) {
                    dest.delete()
                    error("Selected audio file is empty or too short.")
                }
                settingsRepo.saveVoxCpmReferenceAudio(dest.absolutePath, displayName)
                val durSec = VoxCpm2Client.readAudioDurationMs(dest) / 1000f
                val durLabel = if (durSec > 0f) String.format(java.util.Locale.US, " (%.1fs)", durSec) else ""
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        errorMessage = null,
                        infoMessage = "Reference sample loaded: $displayName$durLabel",
                    )
                }
            } catch (e: Exception) {
                updateVoiceOverProjectState(projectId) {
                    it.copy(errorMessage = e.localizedMessage ?: "Could not import audio sample.")
                }
            }
        }
    }

    fun startRecordingVoxCpmSample(projectId: Long) {
        if (sampleRecordJob?.isActive == true) return
        stopAudioPlayback()
        sampleRecordJob = viewModelScope.launch {
            try {
                val samplesDir = File(appContext.filesDir, "voice_samples").apply { mkdirs() }
                val dest = File(samplesDir, "voxcpm_ref.wav")
                samplesDir.listFiles()?.forEach { old ->
                    if (old.name.startsWith("voxcpm_ref.") && old.absolutePath != dest.absolutePath) {
                        old.delete()
                    }
                }
                _voiceOverState.update {
                    it.copy(isRecordingSample = true, recordingSeconds = 0, errorMessage = null, infoMessage = null)
                }
                val durationMs = sampleRecorder.recordWav(dest) { sec ->
                    _voiceOverState.update { it.copy(recordingSeconds = sec) }
                }
                val label = String.format(java.util.Locale.US, "Recorded sample (%.1fs)", durationMs / 1000f)
                settingsRepo.saveVoxCpmReferenceAudio(dest.absolutePath, label)
                _voiceOverState.update {
                    it.copy(isRecordingSample = false, recordingSeconds = 0)
                }
                updateVoiceOverProjectState(projectId) {
                    it.copy(errorMessage = null, infoMessage = "Saved $label for VoxCPM2 cloning.")
                }
            } catch (e: CancellationException) {
                _voiceOverState.update { it.copy(isRecordingSample = false, recordingSeconds = 0) }
                throw e
            } catch (e: Exception) {
                _voiceOverState.update { it.copy(isRecordingSample = false, recordingSeconds = 0) }
                updateVoiceOverProjectState(projectId) {
                    it.copy(errorMessage = e.localizedMessage ?: "Voice recording failed.")
                }
            } finally {
                sampleRecordJob = null
            }
        }
    }

    fun stopRecordingVoxCpmSample() {
        sampleRecorder.stop()
    }

    fun clearVoxCpmReferenceSample() {
        viewModelScope.launch(Dispatchers.IO) {
            stopAudioPlayback()
            val current = settingsRepo.getCurrentSettings().voxCpmRefAudioPath
            if (current.isNotBlank()) {
                runCatching { File(current).delete() }
            }
            settingsRepo.saveVoxCpmReferenceAudio("", "")
        }
    }

    fun testVoxCpmConnection(projectId: Long) {
        viewModelScope.launch {
            val s = settingsRepo.getCurrentSettings()
            _voiceOverState.update { it.copy(isTestingVoxCpm = true) }
            updateVoiceOverProjectState(projectId) { it.copy(errorMessage = null, infoMessage = null) }
            val result = voxCpm2Client.testConnection(
                rawServerUrl = s.voxCpmServerUrl.ifBlank { DEFAULT_VOXCPM2_SERVER_URL },
                hfToken = s.hfToken,
            )
            _voiceOverState.update { it.copy(isTestingVoxCpm = false) }
            result.fold(
                onSuccess = { msg ->
                    updateVoiceOverProjectState(projectId) { it.copy(infoMessage = msg) }
                },
                onFailure = { err ->
                    updateVoiceOverProjectState(projectId) {
                        it.copy(errorMessage = err.localizedMessage ?: "Could not connect to VoxCPM2 server.")
                    }
                },
            )
        }
    }

    fun previewVoxCpmVoice(projectId: Long) {
        viewModelScope.launch {
            try {
                val s = settingsRepo.getCurrentSettings()
                val refFile = s.voxCpmRefAudioPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
                if (refFile == null && s.voxCpmControlInstruction.isBlank()) {
                    error("Add a voice sample (or enter a Voice Style description) first.")
                }
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = true,
                        generationProgressText = "Uploading sample & generating VoxCPM2 preview...",
                        errorMessage = null,
                        infoMessage = null,
                    )
                }
                val remoteRefPath = if (refFile != null) {
                    voxCpm2Client.uploadReferenceAudio(s.voxCpmServerUrl, s.hfToken, refFile)
                } else {
                    null
                }
                val sampleFile = File(appContext.cacheDir, "preview_voxcpm2.wav")
                val sampleText = "မင်္ဂလာပါ။ ကျွန်တော်တို့ ရုပ်ရှင်ဇာတ်လမ်းအကျဉ်းကို စတင်ကြည့်ရှုကြပါစို့။"
                voxCpm2Client.synthesizeWithRetry(
                    request = VoxCpm2Request(
                        serverUrl = s.voxCpmServerUrl,
                        hfToken = s.hfToken,
                        text = sampleText,
                        controlInstruction = s.voxCpmControlInstruction,
                        uploadedRefPath = remoteRefPath,
                        usePromptText = s.voxCpmUsePromptText,
                        promptText = s.voxCpmPromptText,
                        cfgValue = s.voxCpmCfgValue,
                        denoise = s.voxCpmDenoise,
                        steadyPaceLock = s.voxCpmSteadyPace,
                        normalizeLoudness = s.normalizeVoiceLoudness,
                    ),
                    outputWavFile = sampleFile,
                    maxAttempts = 6,
                    onRetry = { attempt, maxAttempts, waitSec, _ ->
                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                generationProgressText = "Server queue busy • waiting ${waitSec}s (retry $attempt/$maxAttempts)...",
                            )
                        }
                    },
                )
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = false,
                        generationProgressText = "",
                        infoMessage = "VoxCPM2 preview ready (48 kHz).",
                    )
                }
                togglePlayAudio(sampleFile.absolutePath)
            } catch (e: CancellationException) {
                updateVoiceOverProjectState(projectId) { it.copy(isGenerating = false, generationProgressText = "") }
                throw e
            } catch (e: Exception) {
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = false,
                        generationProgressText = "",
                        errorMessage = e.localizedMessage ?: "VoxCPM2 preview failed.",
                    )
                }
            }
        }
    }

    fun saveVoxCpmConcurrency(workers: Int) {
        viewModelScope.launch {
            settingsRepo.saveVoxCpmConcurrency(workers)
        }
    }

    fun saveSkipExistingVoiceClips(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveSkipExistingVoiceClips(enabled)
        }
    }

    fun saveNormalizeVoiceLoudness(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveNormalizeVoiceLoudness(enabled)
        }
    }

    fun saveEdgeTtsConfig(voiceId: String, pitchHz: Int) {
        viewModelScope.launch {
            settingsRepo.saveEdgeTtsConfig(voiceId, pitchHz)
        }
    }

    fun saveGeminiTtsVoice(voiceName: String) {
        viewModelScope.launch {
            settingsRepo.saveGeminiTtsVoice(voiceName)
        }
    }

    fun testGeminiTtsConnection(projectId: Long) {
        viewModelScope.launch {
            _voiceOverState.update { it.copy(isTestingGeminiTts = true) }
            updateVoiceOverProjectState(projectId) { it.copy(errorMessage = null, infoMessage = null) }
            val s = settingsRepo.getCurrentSettings()
            val result = geminiTtsClient.testConnection(s.geminiApiKeys, s.geminiTtsVoiceName)
            _voiceOverState.update { it.copy(isTestingGeminiTts = false) }
            result.fold(
                onSuccess = { msg ->
                    updateVoiceOverProjectState(projectId) { it.copy(infoMessage = msg) }
                },
                onFailure = { err ->
                    updateVoiceOverProjectState(projectId) {
                        it.copy(errorMessage = err.localizedMessage ?: "Could not connect to Google Gemini TTS.")
                    }
                },
            )
        }
    }

    fun previewGeminiTtsVoice(projectId: Long) {
        viewModelScope.launch {
            try {
                val s = settingsRepo.getCurrentSettings()
                val voice = GeminiTtsVoice.byName(s.geminiTtsVoiceName)
                if (!s.hasGeminiKey) {
                    updateVoiceOverProjectState(projectId) {
                        it.copy(errorMessage = "Settings မှာ Gemini API Key အရင်ထည့်ပေးပါ။")
                    }
                    return@launch
                }
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = true,
                        generationProgressText = "Generating Gemini TTS preview (${voice.displayName})...",
                        errorMessage = null,
                        infoMessage = null,
                    )
                }
                val sampleFile = File(appContext.cacheDir, "preview_gemini_${voice.name}.wav")
                geminiTtsClient.synthesizeToWav(
                    request = GeminiTtsRequest(
                        apiKey = s.geminiApiKey,
                        apiKeys = s.geminiApiKeys,
                        text = "မင်္ဂလာပါ။ ကျွန်တော်တို့ ရုပ်ရှင်ဇာတ်လမ်းအကျဉ်းကို စတင်ကြည့်ရှုကြပါစို့။",
                        voiceName = voice.name,
                        normalizeLoudness = s.normalizeVoiceLoudness,
                    ),
                    outputWavFile = sampleFile,
                )
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = false,
                        generationProgressText = "",
                        infoMessage = "Gemini TTS preview ready: ${voice.displayName}.",
                    )
                }
                togglePlayAudio(sampleFile.absolutePath)
            } catch (e: CancellationException) {
                updateVoiceOverProjectState(projectId) { it.copy(isGenerating = false, generationProgressText = "") }
                throw e
            } catch (e: Exception) {
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = false,
                        generationProgressText = "",
                        errorMessage = e.localizedMessage ?: "Gemini TTS preview failed.",
                    )
                }
            }
        }
    }

    fun testEdgeTtsConnection(projectId: Long) {
        viewModelScope.launch {
            _voiceOverState.update { it.copy(isTestingEdgeTts = true) }
            updateVoiceOverProjectState(projectId) { it.copy(errorMessage = null, infoMessage = null) }
            val result = edgeTtsClient.testConnection()
            _voiceOverState.update { it.copy(isTestingEdgeTts = false) }
            result.fold(
                onSuccess = { msg ->
                    updateVoiceOverProjectState(projectId) { it.copy(infoMessage = msg) }
                },
                onFailure = { err ->
                    updateVoiceOverProjectState(projectId) {
                        it.copy(errorMessage = err.localizedMessage ?: "Could not connect to Microsoft Edge TTS.")
                    }
                },
            )
        }
    }

    fun previewEdgeTtsVoice(projectId: Long) {
        viewModelScope.launch {
            try {
                val s = settingsRepo.getCurrentSettings()
                val voice = EdgeTtsVoice.byId(s.edgeVoiceId)
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = true,
                        generationProgressText = "Generating Edge TTS preview (${voice.displayName})...",
                        errorMessage = null,
                        infoMessage = null,
                    )
                }
                val sampleFile = File(appContext.cacheDir, "preview_edge_${voice.shortName}.wav")
                val sampleText = if (voice.shortName.startsWith("my-MM")) {
                    "မင်္ဂလာပါ။ ကျွန်တော်တို့ ရုပ်ရှင်ဇာတ်လမ်းအကျဉ်းကို စတင်ကြည့်ရှုကြပါစို့။"
                } else {
                    "Hello! Let's begin the movie recap narration at a steady pace."
                }
                edgeTtsClient.synthesizeToWav(
                    request = EdgeTtsRequest(
                        text = sampleText,
                        voiceId = voice.shortName,
                        ratePercent = 0,
                        pitchHz = s.edgePitchHz,
                        normalizeLoudness = s.normalizeVoiceLoudness,
                    ),
                    outputWavFile = sampleFile,
                )
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = false,
                        generationProgressText = "",
                        infoMessage = "Edge TTS preview ready: ${voice.displayName} (1.0x steady).",
                    )
                }
                togglePlayAudio(sampleFile.absolutePath)
            } catch (e: CancellationException) {
                updateVoiceOverProjectState(projectId) { it.copy(isGenerating = false, generationProgressText = "") }
                throw e
            } catch (e: Exception) {
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = false,
                        generationProgressText = "",
                        errorMessage = e.localizedMessage ?: "Edge TTS preview failed.",
                    )
                }
            }
        }
    }

    fun refreshDeviceTtsVoices() {
        viewModelScope.launch {
            _voiceOverState.update { it.copy(isLoadingDeviceVoices = true) }
            val voices = deviceTtsClient.listAvailableVoices()
            _voiceOverState.update {
                it.copy(
                    deviceTtsVoices = voices,
                    isLoadingDeviceVoices = false,
                )
            }
        }
    }

    fun saveDeviceTtsVoice(voiceName: String) {
        viewModelScope.launch {
            settingsRepo.saveDeviceTtsVoice(voiceName)
        }
    }

    fun previewDeviceTtsVoice(projectId: Long) {
        viewModelScope.launch {
            try {
                val s = settingsRepo.getCurrentSettings()
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = true,
                        generationProgressText = "ဖုန်း TTS အသံနမူနာ ထုတ်နေသည်...",
                        errorMessage = null,
                        infoMessage = null,
                    )
                }
                val sampleFile = File(appContext.cacheDir, "preview_device_tts.wav")
                val sampleText = "မင်္ဂလာပါ။ ကျွန်တော်တို့ ရုပ်ရှင်ဇာတ်လမ်းအကျဉ်းကို စတင်ကြည့်ရှုကြပါစို့။"
                deviceTtsClient.synthesizeToWav(
                    text = sampleText,
                    preferredVoiceName = s.deviceTtsVoiceName,
                    outputWavFile = sampleFile,
                    normalizeLoudness = s.normalizeVoiceLoudness,
                )
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = false,
                        generationProgressText = "",
                        infoMessage = "ဖုန်း TTS အသံနမူနာ အသင့်ဖြစ်ပါပြီ။",
                    )
                }
                togglePlayAudio(sampleFile.absolutePath)
            } catch (e: CancellationException) {
                updateVoiceOverProjectState(projectId) { it.copy(isGenerating = false, generationProgressText = "") }
                throw e
            } catch (e: Exception) {
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = false,
                        generationProgressText = "",
                        errorMessage = e.localizedMessage ?: "ဖုန်း TTS အသံနမူနာ ထုတ်မရပါ။",
                    )
                }
            }
        }
    }

    private fun resolveUriDisplayName(uri: Uri): String {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
        }.getOrNull().orEmpty()
    }

    fun generateAllVoiceOvers(projectId: Long, forceRegenerate: Boolean = false) {
        if (voiceJobs[projectId]?.isActive == true) return
        val taskKey = "voice_$projectId"
        val job = viewModelScope.launch {
            try {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                var segments = dao.getSegments(projectId)
                if (segments.isEmpty()) error("No segments found.")
                val currentSettings = settingsRepo.getCurrentSettings()
                val hasPartialProgress = segments.any {
                    it.voiceAudioPath.isNotBlank() && File(it.voiceAudioPath).let { f -> f.exists() && f.length() > 100L }
                } && segments.any {
                    it.voiceAudioPath.isBlank() || !File(it.voiceAudioPath).let { f -> f.exists() && f.length() > 100L }
                }
                val skipExisting = !forceRegenerate && (currentSettings.skipExistingVoiceClips || hasPartialProgress)
                val normalizeLoudness = currentSettings.normalizeVoiceLoudness
                val shortName = project.name.take(24)

                val voiceDir = File(File(project.videoPath).parentFile ?: appContext.filesDir, "voiceovers").apply {
                    mkdirs()
                }
                if (forceRegenerate) {
                    segments = segments.map { seg ->
                        if (seg.voiceAudioPath.isNotBlank()) {
                            runCatching { File(seg.voiceAudioPath).delete() }
                        }
                        val cleared = seg.copy(
                            voiceAudioPath = "",
                            voiceDurationMs = 0L,
                            voiceIdUsed = "",
                        )
                        dao.updateSegment(cleared)
                        cleared
                    }
                }

                when (currentSettings.voiceEngine) {
                    VOICE_ENGINE_VOXCPM2 -> {
                        val refFile = currentSettings.voxCpmRefAudioPath
                            .takeIf { it.isNotBlank() }
                            ?.let { File(it) }
                            ?.takeIf { it.exists() }
                        if (refFile == null && currentSettings.voxCpmControlInstruction.isBlank()) {
                            error("Please pick/record a voice sample or enter a Voice Style description for VoxCPM2.")
                        }

                        val toProcess = segments.filter { seg ->
                            val text = seg.translatedText.ifBlank { seg.sourceText }.trim()
                            if (text.isBlank()) return@filter false
                            if (!skipExisting) return@filter true
                            val existingValid = seg.voiceIdUsed == "voxcpm2" &&
                                seg.voiceAudioPath.isNotBlank() &&
                                File(seg.voiceAudioPath).let { it.exists() && it.length() > 100L }
                            !existingValid
                        }
                        val alreadyDone = segments.size - toProcess.size

                        val isPublicHf = VoxCpm2Client.isPublicHfSpaceUrl(currentSettings.voxCpmServerUrl)
                        val effectiveWorkers = if (isPublicHf) 1 else currentSettings.voxCpmConcurrency.coerceIn(1, 3)

                        RecapBackgroundService.updateTask(appContext, taskKey, "VoxCPM2 Voice Over: $shortName")
                        dao.updateProject(project.copy(step4Status = StepStatus.IN_PROGRESS.name))
                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                isGenerating = true,
                                currentSegmentIndex = alreadyDone,
                                totalSegments = segments.size,
                                generationProgressText = if (toProcess.isEmpty()) {
                                    "All VoxCPM2 clips already ready."
                                } else if (refFile != null && isPublicHf) {
                                    "Uploading sample once • HF Space safe 1x queue with auto-retry..."
                                } else if (refFile != null) {
                                    "Uploading sample once & starting ${effectiveWorkers}x fast clone..."
                                } else {
                                    "Connecting to VoxCPM2 server..."
                                },
                                errorMessage = null,
                                infoMessage = null,
                            )
                        }

                        if (toProcess.isNotEmpty()) {
                            val initialRemoteRefPath = if (refFile != null) {
                                voxCpm2Client.uploadReferenceAudio(
                                    rawServerUrl = currentSettings.voxCpmServerUrl,
                                    hfToken = currentSettings.hfToken,
                                    audioFile = refFile,
                                )
                            } else {
                                null
                            }
                            val remoteRefPathRef = AtomicReference<String?>(initialRemoteRefPath)
                            val reuploadMutex = Mutex()

                            val semaphore = Semaphore(effectiveWorkers)
                            val completedCounter = AtomicInteger(alreadyDone)
                            val generatedCounter = AtomicInteger(0)

                            coroutineScope {
                                toProcess.map { seg ->
                                    async(Dispatchers.IO) {
                                        semaphore.withPermit {
                                            currentCoroutineContext().ensureActive()
                                            val textToSpeak = seg.translatedText.ifBlank { seg.sourceText }.trim()
                                            val wavFile = File(voiceDir, "seg_${seg.id}_voxcpm2.wav")

                                            suspend fun runForCurrentRef(): Long {
                                                val request = VoxCpm2Request(
                                                    serverUrl = currentSettings.voxCpmServerUrl,
                                                    hfToken = currentSettings.hfToken,
                                                    text = textToSpeak,
                                                    controlInstruction = currentSettings.voxCpmControlInstruction,
                                                    uploadedRefPath = remoteRefPathRef.get(),
                                                    usePromptText = currentSettings.voxCpmUsePromptText,
                                                    promptText = currentSettings.voxCpmPromptText,
                                                    cfgValue = currentSettings.voxCpmCfgValue,
                                                    denoise = currentSettings.voxCpmDenoise,
                                                    steadyPaceLock = currentSettings.voxCpmSteadyPace,
                                                    normalizeLoudness = normalizeLoudness,
                                                )
                                                return voxCpm2Client.synthesizeWithRetry(
                                                    request = request,
                                                    outputWavFile = wavFile,
                                                    maxAttempts = if (isPublicHf) 8 else 5,
                                                    onRetry = { attempt, maxAttempts, waitSec, _ ->
                                                        val doneNow = completedCounter.get()
                                                        val waitLabel = "Queue busy ($doneNow/${segments.size}) • waiting ${waitSec}s (retry $attempt/$maxAttempts)..."
                                                        RecapBackgroundService.updateTask(
                                                            appContext,
                                                            taskKey,
                                                            "Voice Clone $shortName • $doneNow/${segments.size} (wait ${waitSec}s)",
                                                        )
                                                        updateVoiceOverProjectState(projectId) {
                                                            it.copy(generationProgressText = waitLabel)
                                                        }
                                                    },
                                                )
                                            }

                                            val durationMs = try {
                                                runForCurrentRef()
                                            } catch (ce: CancellationException) {
                                                throw ce
                                            } catch (_: VoxCpm2RefMissingException) {
                                                if (refFile != null) {
                                                    reuploadMutex.withLock {
                                                        val fresh = voxCpm2Client.uploadReferenceAudio(
                                                            rawServerUrl = currentSettings.voxCpmServerUrl,
                                                            hfToken = currentSettings.hfToken,
                                                            audioFile = refFile,
                                                        )
                                                        remoteRefPathRef.set(fresh)
                                                    }
                                                }
                                                runForCurrentRef()
                                            }
                                            dao.updateSegment(
                                                seg.copy(
                                                    voiceAudioPath = wavFile.absolutePath,
                                                    voiceDurationMs = durationMs,
                                                    voiceIdUsed = "voxcpm2",
                                                )
                                            )
                                            val doneNow = completedCounter.incrementAndGet()
                                            generatedCounter.incrementAndGet()
                                            val pct = if (segments.isNotEmpty()) (doneNow * 100) / segments.size else 0
                                            RecapBackgroundService.updateTask(
                                                appContext,
                                                taskKey,
                                                "Voice Clone $shortName • $pct% ($doneNow/${segments.size})",
                                            )
                                            updateVoiceOverProjectState(projectId) {
                                                it.copy(
                                                    currentSegmentIndex = doneNow,
                                                    totalSegments = segments.size,
                                                    generationProgressText =
                                                        "VoxCPM2 (${effectiveWorkers}x) • $doneNow/${segments.size} (1.0x • leveled)...",
                                                )
                                            }
                                            if (isPublicHf && doneNow < segments.size) {
                                                delay(1_200L)
                                            }
                                        }
                                    }
                                }.awaitAll()
                            }

                            val latest = dao.getProject(projectId) ?: project
                            dao.updateProject(
                                latest.copy(
                                    step4Status = StepStatus.COMPLETED.name,
                                    step5Status = if (latest.step5Status == StepStatus.LOCKED.name) StepStatus.READY.name else latest.step5Status,
                                    updatedAt = System.currentTimeMillis(),
                                )
                            )
                            val genCount = generatedCounter.get()
                            updateVoiceOverProjectState(projectId) {
                                it.copy(
                                    isGenerating = false,
                                    generationProgressText = "Cloned $genCount clips ($alreadyDone skipped) • Leveled 1.0x",
                                    infoMessage = "VoxCPM2 done ($genCount new, $alreadyDone skipped). Volume leveled & pace locked at 1.0x.",
                                )
                            }
                        } else {
                            val latest = dao.getProject(projectId) ?: project
                            dao.updateProject(
                                latest.copy(
                                    step4Status = StepStatus.COMPLETED.name,
                                    step5Status = if (latest.step5Status == StepStatus.LOCKED.name) StepStatus.READY.name else latest.step5Status,
                                    updatedAt = System.currentTimeMillis(),
                                )
                            )
                            updateVoiceOverProjectState(projectId) {
                                it.copy(
                                    isGenerating = false,
                                    generationProgressText = "All ${segments.size} VoxCPM2 clips already ready",
                                    infoMessage = "Skipped existing clips. Turn off 'Skip existing' or tap Regenerate All to re-clone.",
                                )
                            }
                        }
                        return@launch
                    }

                    VOICE_ENGINE_EDGE -> {
                        val voice = EdgeTtsVoice.byId(currentSettings.edgeVoiceId)
                        val edgeKey = "edge:${voice.shortName}"
                        val toProcess = segments.filter { seg ->
                            val text = seg.translatedText.ifBlank { seg.sourceText }.trim()
                            if (text.isBlank()) return@filter false
                            if (!skipExisting) return@filter true
                            val existingValid = seg.voiceIdUsed == edgeKey &&
                                seg.voiceAudioPath.isNotBlank() &&
                                File(seg.voiceAudioPath).let { it.exists() && it.length() > 100L }
                            !existingValid
                        }
                        val alreadyDone = segments.size - toProcess.size

                        RecapBackgroundService.updateTask(appContext, taskKey, "Edge TTS: $shortName (${voice.displayName})")
                        dao.updateProject(project.copy(step4Status = StepStatus.IN_PROGRESS.name))
                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                isGenerating = true,
                                currentSegmentIndex = alreadyDone,
                                totalSegments = segments.size,
                                generationProgressText = "Microsoft Edge TTS • Starting fast synthesis...",
                                errorMessage = null,
                                infoMessage = null,
                            )
                        }

                        val semaphore = Semaphore(5)
                        val completedCounter = AtomicInteger(alreadyDone)
                        val generatedCounter = AtomicInteger(0)

                        coroutineScope {
                            toProcess.map { seg ->
                                async(Dispatchers.IO) {
                                    semaphore.withPermit {
                                        currentCoroutineContext().ensureActive()
                                        val textToSpeak = seg.translatedText.ifBlank { seg.sourceText }.trim()
                                        val wavFile = File(voiceDir, "seg_${seg.id}_edge.wav")
                                        val req = EdgeTtsRequest(
                                            text = textToSpeak,
                                            voiceId = voice.shortName,
                                            ratePercent = 0,
                                            pitchHz = currentSettings.edgePitchHz,
                                            normalizeLoudness = normalizeLoudness,
                                        )
                                        val durationMs = try {
                                            edgeTtsClient.synthesizeToWav(req, wavFile)
                                        } catch (ce: CancellationException) {
                                            throw ce
                                        } catch (re: EdgeTtsClient.EdgeTtsHandshakeRejectedException) {
                                            throw re
                                        } catch (_: Exception) {
                                            delay(400L)
                                            currentCoroutineContext().ensureActive()
                                            edgeTtsClient.synthesizeToWav(req, wavFile)
                                        }
                                        dao.updateSegment(
                                            seg.copy(
                                                voiceAudioPath = wavFile.absolutePath,
                                                voiceDurationMs = durationMs,
                                                voiceIdUsed = edgeKey,
                                            )
                                        )
                                        val doneNow = completedCounter.incrementAndGet()
                                        generatedCounter.incrementAndGet()
                                        RecapBackgroundService.updateTask(
                                            appContext,
                                            taskKey,
                                            "Edge TTS $shortName • $doneNow/${segments.size}",
                                        )
                                        updateVoiceOverProjectState(projectId) {
                                            it.copy(
                                                currentSegmentIndex = doneNow,
                                                totalSegments = segments.size,
                                                generationProgressText =
                                                    "Edge TTS (${voice.displayName}) • $doneNow/${segments.size} (1.0x • leveled)...",
                                            )
                                        }
                                    }
                                }
                            }.awaitAll()
                        }

                        val latest = dao.getProject(projectId) ?: project
                        dao.updateProject(
                            latest.copy(
                                step4Status = StepStatus.COMPLETED.name,
                                step5Status = if (latest.step5Status == StepStatus.LOCKED.name) StepStatus.READY.name else latest.step5Status,
                                updatedAt = System.currentTimeMillis(),
                            )
                        )
                        val genCount = generatedCounter.get()
                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                isGenerating = false,
                                generationProgressText = "Edge TTS ready ($genCount new, $alreadyDone skipped • 1.0x leveled)",
                                infoMessage = "All voiceovers synthesized with Microsoft Edge TTS (${voice.displayName}).",
                            )
                        }
                        return@launch
                    }

                    VOICE_ENGINE_GEMINI -> {
                        val voice = GeminiTtsVoice.byName(currentSettings.geminiTtsVoiceName)
                        val geminiKey = "gemini:${voice.name}"
                        if (!currentSettings.hasGeminiKey) {
                            updateVoiceOverProjectState(projectId) {
                                it.copy(
                                    isGenerating = false,
                                    errorMessage = "Settings မှာ Gemini API Key အရင်ထည့်ပေးပါ။",
                                )
                            }
                            return@launch
                        }
                        val toProcess = segments.filter { seg ->
                            val text = seg.translatedText.ifBlank { seg.sourceText }.trim()
                            if (text.isBlank()) return@filter false
                            if (!skipExisting) return@filter true
                            val existingValid = seg.voiceIdUsed == geminiKey &&
                                seg.voiceAudioPath.isNotBlank() &&
                                File(seg.voiceAudioPath).let { it.exists() && it.length() > 100L }
                            !existingValid
                        }
                        val alreadyDone = segments.size - toProcess.size

                        RecapBackgroundService.updateTask(appContext, taskKey, "Gemini TTS: $shortName (${voice.displayName})")
                        dao.updateProject(project.copy(step4Status = StepStatus.IN_PROGRESS.name))
                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                isGenerating = true,
                                currentSegmentIndex = alreadyDone,
                                totalSegments = segments.size,
                                generationProgressText = "Google Gemini TTS • Starting synthesis...",
                                errorMessage = null,
                                infoMessage = null,
                            )
                        }

                        val geminiWorkers = currentSettings.geminiApiKeys.size.coerceIn(2, 4)
                        val semaphore = Semaphore(geminiWorkers)
                        val completedCounter = AtomicInteger(alreadyDone)
                        val generatedCounter = AtomicInteger(0)

                        coroutineScope {
                            toProcess.map { seg ->
                                async(Dispatchers.IO) {
                                    semaphore.withPermit {
                                        currentCoroutineContext().ensureActive()
                                        val textToSpeak = seg.translatedText.ifBlank { seg.sourceText }.trim()
                                        val wavFile = File(voiceDir, "seg_${seg.id}_gemini.wav")
                                        val req = GeminiTtsRequest(
                                            apiKey = currentSettings.geminiApiKey,
                                            apiKeys = currentSettings.geminiApiKeys,
                                            text = textToSpeak,
                                            voiceName = voice.name,
                                            normalizeLoudness = normalizeLoudness,
                                        )
                                        val durationMs = try {
                                            geminiTtsClient.synthesizeToWav(req, wavFile)
                                        } catch (ce: CancellationException) {
                                            throw ce
                                        } catch (ex: Exception) {
                                            val msg = ex.message.orEmpty()
                                            if (msg.contains("HTTP 401") || msg.contains("API_KEY_INVALID", ignoreCase = true)) {
                                                throw ex
                                            }
                                            delay(600L)
                                            currentCoroutineContext().ensureActive()
                                            geminiTtsClient.synthesizeToWav(req, wavFile)
                                        }
                                        dao.updateSegment(
                                            seg.copy(
                                                voiceAudioPath = wavFile.absolutePath,
                                                voiceDurationMs = durationMs,
                                                voiceIdUsed = geminiKey,
                                            )
                                        )
                                        val doneNow = completedCounter.incrementAndGet()
                                        generatedCounter.incrementAndGet()
                                        RecapBackgroundService.updateTask(
                                            appContext,
                                            taskKey,
                                            "Gemini TTS $shortName • $doneNow/${segments.size}",
                                        )
                                        updateVoiceOverProjectState(projectId) {
                                            it.copy(
                                                currentSegmentIndex = doneNow,
                                                totalSegments = segments.size,
                                                generationProgressText =
                                                    "Gemini TTS (${voice.displayName}) • $doneNow/${segments.size}...",
                                            )
                                        }
                                    }
                                }
                            }.awaitAll()
                        }

                        val latest = dao.getProject(projectId) ?: project
                        dao.updateProject(
                            latest.copy(
                                step4Status = StepStatus.COMPLETED.name,
                                step5Status = if (latest.step5Status == StepStatus.LOCKED.name) StepStatus.READY.name else latest.step5Status,
                                updatedAt = System.currentTimeMillis(),
                            )
                        )
                        val genCount = generatedCounter.get()
                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                isGenerating = false,
                                generationProgressText = "Gemini TTS ready ($genCount new, $alreadyDone skipped)",
                                infoMessage = "All voiceovers synthesized with Google Gemini TTS (${voice.displayName}).",
                            )
                        }
                        return@launch
                    }

                    VOICE_ENGINE_SYSTEM -> {
                        val voiceName = currentSettings.deviceTtsVoiceName.trim()
                        val sysKey = "system:${voiceName.ifBlank { "default-my" }}"
                        val toProcess = segments.filter { seg ->
                            val text = seg.translatedText.ifBlank { seg.sourceText }.trim()
                            if (text.isBlank()) return@filter false
                            if (!skipExisting) return@filter true
                            val existingValid = seg.voiceIdUsed == sysKey &&
                                seg.voiceAudioPath.isNotBlank() &&
                                File(seg.voiceAudioPath).let { it.exists() && it.length() > 100L }
                            !existingValid
                        }
                        val alreadyDone = segments.size - toProcess.size

                        RecapBackgroundService.updateTask(appContext, taskKey, "Phone TTS: $shortName")
                        dao.updateProject(project.copy(step4Status = StepStatus.IN_PROGRESS.name))
                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                isGenerating = true,
                                currentSegmentIndex = alreadyDone,
                                totalSegments = segments.size,
                                generationProgressText = "ဖုန်း TTS ဖြင့် အသံထုတ်နေသည်...",
                                errorMessage = null,
                                infoMessage = null,
                            )
                        }

                        var completedCount = alreadyDone
                        var generatedCount = 0
                        for (seg in toProcess) {
                            currentCoroutineContext().ensureActive()
                            val textToSpeak = seg.translatedText.ifBlank { seg.sourceText }.trim()
                            val wavFile = File(voiceDir, "seg_${seg.id}_system.wav")
                            val durationMs = deviceTtsClient.synthesizeToWav(
                                text = textToSpeak,
                                preferredVoiceName = voiceName,
                                outputWavFile = wavFile,
                                normalizeLoudness = normalizeLoudness,
                            )
                            dao.updateSegment(
                                seg.copy(
                                    voiceAudioPath = wavFile.absolutePath,
                                    voiceDurationMs = durationMs,
                                    voiceIdUsed = sysKey,
                                )
                            )
                            completedCount++
                            generatedCount++
                            val pct = ((completedCount * 100f) / segments.size.coerceAtLeast(1)).toInt()
                            RecapBackgroundService.updateTask(
                                appContext,
                                taskKey,
                                "Phone TTS $shortName • $completedCount/${segments.size} ($pct%)",
                            )
                            updateVoiceOverProjectState(projectId) {
                                it.copy(
                                    currentSegmentIndex = completedCount,
                                    totalSegments = segments.size,
                                    generationProgressText = "Phone TTS • $completedCount/${segments.size} ($pct%)...",
                                )
                            }
                        }

                        val latest = dao.getProject(projectId) ?: project
                        dao.updateProject(
                            latest.copy(
                                step4Status = StepStatus.COMPLETED.name,
                                step5Status = if (latest.step5Status == StepStatus.LOCKED.name) StepStatus.READY.name else latest.step5Status,
                                updatedAt = System.currentTimeMillis(),
                            )
                        )
                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                isGenerating = false,
                                generationProgressText = "Phone TTS ready ($generatedCount new, $alreadyDone skipped)",
                                infoMessage = "ဖုန်း TTS ဖြင့် အသံအားလုံး ထုတ်ပြီးပါပြီ။",
                            )
                        }
                        return@launch
                    }

                    else -> {
                        // Default: Nara Mini v1 local ONNX CPU synthesis (locked to steady 1.0x; volume leveled)
                        if (!modelDownloader.isVoiceInstalled(project.selectedVoiceId)) {
                            error("Please download the ${VoiceProfile.byId(project.selectedVoiceId).displayName} ONNX model pack first.")
                        }

                        RecapBackgroundService.updateTask(appContext, taskKey, "Voice Over: $shortName")
                        dao.updateProject(project.copy(step4Status = StepStatus.IN_PROGRESS.name))

                        val alreadyDoneNara = if (skipExisting) {
                            segments.count { seg ->
                                val text = seg.translatedText.ifBlank { seg.sourceText }.trim()
                                text.isBlank() || (
                                    seg.voiceIdUsed == project.selectedVoiceId &&
                                        seg.voiceAudioPath.isNotBlank() &&
                                        File(seg.voiceAudioPath).let { it.exists() && it.length() > 100L }
                                    )
                            }
                        } else {
                            0
                        }
                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                isGenerating = true,
                                currentSegmentIndex = alreadyDoneNara,
                                totalSegments = segments.size,
                                generationProgressText = if (alreadyDoneNara > 0) {
                                    "ရောက်တဲ့နေရာမှ ဆက်သွင်းနေသည် ($alreadyDoneNara/${segments.size})..."
                                } else {
                                    "Waiting for local TTS engine..."
                                },
                                errorMessage = null,
                                infoMessage = null,
                            )
                        }

                        var skipped = 0
                        var generated = 0
                        var lastNotifyMs = 0L
                        segments.forEachIndexed { idx, seg ->
                            currentCoroutineContext().ensureActive()
                            val textToSpeak = seg.translatedText.ifBlank { seg.sourceText }.trim()
                            if (textToSpeak.isNotBlank()) {
                                val existingValid = skipExisting &&
                                    seg.voiceIdUsed == project.selectedVoiceId &&
                                    seg.voiceAudioPath.isNotBlank() &&
                                    File(seg.voiceAudioPath).let { it.exists() && it.length() > 100L }
                                if (existingValid) {
                                    skipped++
                                    updateVoiceOverProjectState(projectId) {
                                        it.copy(currentSegmentIndex = idx + 1, totalSegments = segments.size)
                                    }
                                    return@forEachIndexed
                                }
                                val nowNotify = System.currentTimeMillis()
                                if (nowNotify - lastNotifyMs >= 350L || idx == segments.lastIndex) {
                                    lastNotifyMs = nowNotify
                                    RecapBackgroundService.updateTask(
                                        appContext,
                                        taskKey,
                                        "Voice Over $shortName • ${idx + 1}/${segments.size}",
                                    )
                                }
                                val wavFile = File(voiceDir, "seg_${seg.id}_${project.selectedVoiceId}.wav")
                                val durationMs = ttsMutex.withLock {
                                    ttsEngine.synthesizeToWav(
                                        text = textToSpeak,
                                        voiceId = project.selectedVoiceId,
                                        speed = 1.0f,
                                        outputWavFile = wavFile,
                                    ) { chunkIdx, chunkTotal ->
                                        updateVoiceOverProjectState(projectId) {
                                            it.copy(
                                                currentSegmentIndex = idx + 1,
                                                totalSegments = segments.size,
                                                generationProgressText =
                                                    "Segment ${idx + 1}/${segments.size} (chunk $chunkIdx/$chunkTotal) • 1.0x steady",
                                            )
                                        }
                                    }
                                }
                                if (normalizeLoudness) {
                                    AudioLoudnessNormalizer.normalizeWav(wavFile, wavFile)
                                }
                                dao.updateSegment(
                                    seg.copy(
                                        voiceAudioPath = wavFile.absolutePath,
                                        voiceDurationMs = durationMs,
                                        voiceIdUsed = project.selectedVoiceId,
                                    )
                                )
                                generated++
                            }
                        }

                        val latest = dao.getProject(projectId) ?: project
                        dao.updateProject(
                            latest.copy(
                                step4Status = StepStatus.COMPLETED.name,
                                step5Status = if (latest.step5Status == StepStatus.LOCKED.name) StepStatus.READY.name else latest.step5Status,
                                updatedAt = System.currentTimeMillis(),
                            )
                        )

                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                isGenerating = false,
                                generationProgressText = "Generated $generated clips ($skipped skipped) • 1.0x leveled",
                                infoMessage = "All voiceovers generated at steady 1.0x with uniform volume.",
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                dao.getProject(projectId)?.let { p ->
                    if (p.step4Status == StepStatus.IN_PROGRESS.name) {
                        dao.updateProject(p.copy(step4Status = StepStatus.READY.name))
                    }
                }
                updateVoiceOverProjectState(projectId) { it.copy(isGenerating = false, generationProgressText = "Cancelled") }
                throw e
            } catch (e: Exception) {
                dao.getProject(projectId)?.let { p ->
                    dao.updateProject(p.copy(step4Status = StepStatus.ERROR.name))
                }
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = false,
                        errorMessage = e.localizedMessage ?: "Voiceover synthesis failed.",
                    )
                }
            } finally {
                voiceJobs.remove(projectId)
                RecapBackgroundService.finishTask(appContext, taskKey)
            }
        }
        voiceJobs[projectId] = job
    }

    fun cancelVoiceGeneration(projectId: Long) {
        voiceJobs.remove(projectId)?.cancel()
        RecapBackgroundService.finishTask(appContext, "voice_$projectId")
        updateVoiceOverProjectState(projectId) {
            it.copy(isGenerating = false, generationProgressText = "ရပ်တန့်လိုက်ပါပြီ")
        }
        viewModelScope.launch {
            dao.getProject(projectId)?.let { p ->
                if (p.step4Status == StepStatus.IN_PROGRESS.name) {
                    dao.updateProject(p.copy(step4Status = StepStatus.READY.name))
                }
            }
        }
    }

    fun togglePlayAudio(path: String) {
        if (_voiceOverState.value.playingAudioPath == path) {
            stopAudioPlayback()
            return
        }
        stopAudioPlayback()
        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(path)
                setOnCompletionListener {
                    _voiceOverState.update { it.copy(playingAudioPath = null, previewingVoiceId = null) }
                    it.release()
                    if (mediaPlayer === it) mediaPlayer = null
                }
                prepare()
                start()
            }
            mediaPlayer = mp
            _voiceOverState.update { it.copy(playingAudioPath = path) }
        }.onFailure { err ->
            _voiceOverState.update {
                it.copy(
                    playingAudioPath = null,
                    previewingVoiceId = null,
                    errorMessage = err.localizedMessage ?: "Cannot play audio file.",
                )
            }
        }
    }

    fun stopAudioPlayback() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        _voiceOverState.update { it.copy(playingAudioPath = null, previewingVoiceId = null) }
    }

    // ==================== Step 5: On-Device Audio-Synced Video Render ====================

    fun updateRenderSettings(
        project: ProjectEntity,
        syncMode: SyncMode = SyncMode.valueOf(project.syncMode),
        burnSubtitles: Boolean = project.burnSubtitles,
        originalAudioVolume: Float = project.originalAudioVolume,
    ) {
        viewModelScope.launch {
            dao.updateProject(
                project.copy(
                    syncMode = syncMode.name,
                    burnSubtitles = burnSubtitles,
                    originalAudioVolume = originalAudioVolume,
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    fun saveSubtitleStyle(fontId: String, fontSizePx: Float, showBackdrop: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveSubtitleStyle(fontId, fontSizePx, showBackdrop)
        }
    }

    fun saveRenderAudioCodec(voiceSpeed: Float, pitchSemitones: Float, videoCodec: String) {
        viewModelScope.launch {
            settingsRepo.saveRenderAudioCodec(voiceSpeed, pitchSemitones, videoCodec)
        }
    }

    fun saveRenderLook(
        aspectRatioId: String,
        zoom: Float,
        mirrorHorizontal: Boolean,
        backgroundBlur: Float,
    ) {
        viewModelScope.launch {
            settingsRepo.saveRenderLook(aspectRatioId, zoom, mirrorHorizontal, backgroundBlur)
        }
    }

    fun saveRenderLogoStyle(scale: Float, alpha: Float, cornerId: String) {
        viewModelScope.launch {
            settingsRepo.saveRenderLogoStyle(scale, alpha, cornerId)
        }
    }

    fun saveRenderWatermark(text: String, alpha: Float, cornerId: String) {
        viewModelScope.launch {
            settingsRepo.saveRenderWatermark(text, alpha, cornerId)
        }
    }

    fun saveRenderBgmVolume(volume: Float) {
        viewModelScope.launch {
            settingsRepo.saveRenderBgmVolume(volume)
        }
    }

    fun saveRenderLogoFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val dir = File(appContext.filesDir, "overlays").apply { mkdirs() }
                val dest = File(dir, "render_logo_${System.currentTimeMillis()}.png")
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out -> input.copyTo(out) }
                } ?: error("Cannot read selected image")
                val name = resolveUriDisplayName(uri).ifBlank { "channel_logo.png" }
                settingsRepo.saveRenderLogo(dest.absolutePath, name)
            }
        }
    }

    fun clearRenderLogo() {
        viewModelScope.launch {
            settingsRepo.saveRenderLogo("", "")
        }
    }

    fun saveRenderBgmFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val dir = File(appContext.filesDir, "bgm").apply { mkdirs() }
                val name = resolveUriDisplayName(uri).ifBlank { "background_music.mp3" }
                val ext = name.substringAfterLast('.', "mp3").lowercase().take(5)
                val dest = File(dir, "render_bgm_${System.currentTimeMillis()}.$ext")
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out -> input.copyTo(out) }
                } ?: error("Cannot read selected audio file")
                settingsRepo.saveRenderBgm(dest.absolutePath, name)
            }
        }
    }

    fun clearRenderBgm() {
        viewModelScope.launch {
            settingsRepo.saveRenderBgm("", "")
        }
    }

    fun saveRenderStudioConfig(config: RenderStudioConfig) {
        viewModelScope.launch {
            settingsRepo.saveRenderStudioConfigJson(config.toJson())
        }
    }

    fun addRenderOverlayPhotoFromUri(uri: Uri, replaceExisting: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val dir = File(appContext.filesDir, "overlays").apply { mkdirs() }
                val dest = File(dir, "overlay_photo_${System.currentTimeMillis()}.png")
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out -> input.copyTo(out) }
                } ?: error("Cannot read selected image")
                val name = resolveUriDisplayName(uri).ifBlank { "overlay.png" }
                val current = RenderStudioConfig.fromJson(settingsRepo.getCurrentSettings().renderStudioConfigJson)
                val staticCount = current.photoOverlays.count { !it.isWatermarkLogo }
                val offsetIndex = if (replaceExisting) 0 else staticCount
                val item = PhotoOverlayItem(
                    id = "photo_${System.currentTimeMillis()}",
                    path = dest.absolutePath,
                    name = name,
                    centerX = if (replaceExisting) 0.50f else (0.25f + (offsetIndex * 0.08f).coerceAtMost(0.4f)),
                    centerY = if (replaceExisting) 0.22f else (0.24f + (offsetIndex * 0.06f).coerceAtMost(0.4f)),
                    sizeFraction = if (replaceExisting) 0.16f else 0.24f,
                    opacity = 1.0f,
                    isWatermarkLogo = replaceExisting,
                )
                val nextPhotos = if (replaceExisting) {
                    current.photoOverlays.filterNot { it.isWatermarkLogo } + item
                } else {
                    current.photoOverlays + item
                }
                settingsRepo.saveRenderStudioConfigJson(
                    current.copy(
                        photoOverlays = nextPhotos,
                        watermark = if (replaceExisting) {
                            current.watermark.copy(logoEnabled = true)
                        } else {
                            current.watermark
                        },
                        lockOverlays = false,
                    ).toJson()
                )
            }
        }
    }

    fun togglePauseRender(projectId: Long) {
        val renderer = activeRenderers[projectId] ?: return
        val nextPaused = !renderer.isPaused()
        renderer.setPaused(nextPaused)
        updateRenderState(projectId) { state ->
            state.copy(progress = state.progress.copy(isPaused = nextPaused))
        }
        val label = if (nextPaused) "Paused" else "Resuming..."
        RecapBackgroundService.updateTask(appContext, "render_$projectId", "$label • ${(_renderStates.value[projectId]?.progress?.percentage ?: 0)}%")
    }

    fun extractProjectThumbnailFrames(projectId: Long) {
        viewModelScope.launch {
            try {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                val sourceFile = project.exportedVideoPath
                    .takeIf { it.isNotBlank() }
                    ?.let { File(it) }
                    ?.takeIf { it.exists() }
                    ?: File(project.videoPath)
                if (!sourceFile.exists()) error("Video file not found for frame extraction.")

                updateRenderState(projectId) {
                    it.copy(isExtractingFrames = true, errorMessage = null, infoMessage = null)
                }
                val frames = VideoFrameExtractor.extractFrames(
                    videoFile = sourceFile,
                    durationMsHint = project.durationMs,
                    frameCount = 6,
                    maxWidthPx = 640,
                )
                if (frames.isEmpty()) error("Could not extract any frames from this video.")
                updateRenderState(projectId) {
                    it.copy(
                        isExtractingFrames = false,
                        extractedFrames = frames,
                        selectedFrameTimestampMs = frames.first().timestampMs,
                        infoMessage = "Extracted ${frames.size} thumbnail frames.",
                    )
                }
            } catch (e: Exception) {
                updateRenderState(projectId) {
                    it.copy(
                        isExtractingFrames = false,
                        errorMessage = e.localizedMessage ?: "Frame extraction failed.",
                    )
                }
            }
        }
    }

    fun extractCustomThumbnailFrame(projectId: Long, timestampMs: Long) {
        viewModelScope.launch {
            try {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                val sourceFile = project.exportedVideoPath
                    .takeIf { it.isNotBlank() }
                    ?.let { File(it) }
                    ?.takeIf { it.exists() }
                    ?: File(project.videoPath)
                if (!sourceFile.exists()) error("Video file not found for frame extraction.")

                updateRenderState(projectId) { it.copy(isExtractingFrames = true, errorMessage = null) }
                val frame = VideoFrameExtractor.extractFrameAt(
                    videoFile = sourceFile,
                    timestampMs = timestampMs,
                    maxWidthPx = 960,
                ) ?: error("Could not extract frame at ${VideoMetadataHelper.formatDuration(timestampMs)}.")

                updateRenderState(projectId) { current ->
                    val merged = (current.extractedFrames + frame)
                        .distinctBy { it.timestampMs }
                        .sortedBy { it.timestampMs }
                    current.copy(
                        isExtractingFrames = false,
                        extractedFrames = merged,
                        selectedFrameTimestampMs = frame.timestampMs,
                    )
                }
            } catch (e: Exception) {
                updateRenderState(projectId) {
                    it.copy(
                        isExtractingFrames = false,
                        errorMessage = e.localizedMessage ?: "Custom frame extraction failed.",
                    )
                }
            }
        }
    }

    fun selectExtractedFrame(projectId: Long, timestampMs: Long) {
        updateRenderState(projectId) { it.copy(selectedFrameTimestampMs = timestampMs) }
    }

    fun applyExtractedThumbnail(projectId: Long, timestampMs: Long, saveToGallery: Boolean) {
        viewModelScope.launch {
            try {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                val cached = _renderStates.value[projectId]?.extractedFrames
                    ?.firstOrNull { it.timestampMs == timestampMs }
                val sourceFile = project.exportedVideoPath
                    .takeIf { it.isNotBlank() }
                    ?.let { File(it) }
                    ?.takeIf { it.exists() }
                    ?: File(project.videoPath)

                // Re-extract high-res frame when saving to Gallery or if cache missed
                val hiResFrame = if (saveToGallery || cached == null) {
                    VideoFrameExtractor.extractFrameAt(sourceFile, timestampMs, maxWidthPx = 1280)
                } else {
                    null
                }
                val bitmapToSave = hiResFrame?.bitmap ?: cached?.bitmap
                    ?: error("Extract a frame first.")

                val projectDir = File(project.videoPath).parentFile ?: appContext.filesDir
                val thumbFile = File(projectDir, "thumb.jpg")
                VideoFrameExtractor.saveBitmapAsJpeg(bitmapToSave, thumbFile, quality = 92)

                dao.updateProject(
                    project.copy(
                        thumbnailPath = thumbFile.absolutePath,
                        updatedAt = System.currentTimeMillis(),
                    )
                )

                val msg = if (saveToGallery) {
                    VideoFrameExtractor.saveThumbnailToGallery(appContext, thumbFile, project.name)
                    "Thumbnail updated & saved to Pictures/RecapStudio."
                } else {
                    "Project thumbnail updated (${VideoMetadataHelper.formatDuration(timestampMs)})."
                }
                updateRenderState(projectId) {
                    it.copy(errorMessage = null, infoMessage = msg)
                }
            } catch (e: Exception) {
                updateRenderState(projectId) {
                    it.copy(errorMessage = e.localizedMessage ?: "Failed to save thumbnail.")
                }
            }
        }
    }

    fun startOnDeviceRender(projectId: Long, targetHeight: Int?) {
        if (renderJobs[projectId]?.isActive == true) return
        val renderer = OnDeviceVideoRenderer(appContext)
        activeRenderers[projectId] = renderer
        val taskKey = "render_$projectId"
        val job = viewModelScope.launch {
            try {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                val segments = dao.getSegments(projectId)
                val syncMode = SyncMode.valueOf(project.syncMode)
                val currentSettings = settingsRepo.getCurrentSettings()
                val shortName = project.name.take(24)

                RecapBackgroundService.updateTask(appContext, taskKey, "Rendering: $shortName (preparing)")
                dao.updateProject(project.copy(step5Status = StepStatus.IN_PROGRESS.name))
                var peakTempC = readBatteryTempC()
                updateRenderState(projectId) { prev ->
                    prev.copy(
                        isRendering = true,
                        showDoneScreen = false,
                        savedToGallery = false,
                        srtSaved = false,
                        peakBatteryTempC = peakTempC,
                        progress = RenderProgress(2, "Preparing local composition..."),
                        errorMessage = null,
                        infoMessage = null,
                    )
                }

                val exportDir = File(appContext.filesDir, "exports").apply { mkdirs() }
                val outFile = File(exportDir, "recap_${project.id}_${System.currentTimeMillis()}.mp4")

                val studio = RenderStudioConfig.fromJson(currentSettings.renderStudioConfigJson)
                val renderSettings = RenderSettings(
                    syncMode = syncMode,
                    burnIn = BurnIn(
                        enabled = project.burnSubtitles,
                        fontId = currentSettings.subtitleFontId,
                        fontSizePx = currentSettings.subtitleFontSizePx,
                        showBackdrop = currentSettings.subtitleShowBackdrop,
                        colorArgb = studio.subtitleColorArgb,
                        shortChunks = studio.subtitleShortChunks,
                        autoSaveSrt = studio.autoSaveSrt,
                        englishAboveBurmese = studio.englishAboveBurmese,
                        centerX = studio.subtitleCenterX,
                        centerY = studio.subtitleCenterY,
                    ),
                    overlay = OverlaySpec(
                        logoPath = currentSettings.renderLogoPath,
                        logoScale = currentSettings.renderLogoScale,
                        logoAlpha = currentSettings.renderLogoAlpha,
                        logoCorner = OverlayCorner.byId(currentSettings.renderLogoCornerId),
                        watermarkText = currentSettings.renderWatermarkText,
                        watermarkAlpha = currentSettings.renderWatermarkAlpha,
                        watermarkCorner = OverlayCorner.byId(currentSettings.renderWatermarkCornerId),
                        photoOverlays = studio.photoOverlays,
                        textOverlays = studio.textOverlays,
                        blurBox = studio.blurBox,
                        extraBlurBoxes = studio.extraBlurBoxes,
                        watermark = studio.watermark,
                        lockOverlays = studio.lockOverlays,
                    ),
                    look = LookSpec(
                        aspectRatio = AspectRatioPreset.byId(studio.aspectRatioId),
                        videoSize = studio.videoSize,
                        panX = studio.panX,
                        panY = studio.panY,
                        zoom = studio.zoom,
                        fillMode = FrameFillMode.byId(studio.fillModeId),
                        backgroundBlur = studio.backgroundBlur,
                        mirrorMode = MirrorMode.byId(studio.mirrorModeId),
                        motionEffect = studio.motionEffect,
                        grain = studio.grain,
                        hueDegrees = studio.hueDegrees,
                        filterPreset = LookFilterPreset.byId(studio.filterPresetId),
                    ),
                    originalAudioVolume = project.originalAudioVolume,
                    bgmAudioPath = currentSettings.renderBgmPath,
                    bgmVolume = currentSettings.renderBgmVolume,
                    targetHeight = targetHeight,
                    voiceSpeed = currentSettings.renderVoiceSpeed,
                    voicePitchSemitones = currentSettings.renderVoicePitchSemitones,
                    preferHevc = currentSettings.preferHevc,
                    normalizeVoiceLoudness = currentSettings.normalizeVoiceLoudness,
                    targetFps = if (targetHeight != null && targetHeight <= 720) 24 else 30,
                    isSubtitleMode = project.isSubtitleMode(),
                    keepOriginalVideo = currentSettings.keepOriginalVideo &&
                        !project.isSubtitleMode() &&
                        project.translationStyle != TranslationStyle.RETELL.name,
                    pauseBetweenLinesMs = if (currentSettings.pauseBetweenLines) 180L else 0L,
                )

                renderer.renderWithSettings(
                    project = project,
                    segments = segments,
                    settings = renderSettings,
                    outputFile = outFile,
                    apiKeys = currentSettings.geminiApiKeys,
                ) { prog ->
                    readBatteryTempC()?.let { t ->
                        if (peakTempC == null || t > (peakTempC ?: 0f)) peakTempC = t
                    }
                    val statusTag = if (prog.isPaused) "Paused" else prog.stageLabel
                    RecapBackgroundService.updateTask(
                        appContext,
                        taskKey,
                        "$shortName • ${prog.percentage}% ($statusTag)",
                    )
                    updateRenderState(projectId) {
                        it.copy(
                            progress = prog,
                            peakBatteryTempC = peakTempC,
                        )
                    }
                }

                val savedToGalleryOk = runCatching {
                    VideoMetadataHelper.saveVideoToGallery(appContext, outFile, project.name)
                    true
                }.getOrDefault(false)

                val latest = dao.getProject(projectId) ?: project
                dao.updateProject(
                    latest.copy(
                        step5Status = StepStatus.COMPLETED.name,
                        exportedVideoPath = outFile.absolutePath,
                        updatedAt = System.currentTimeMillis(),
                    )
                )

                val srtSavedNow = renderSettings.burnIn.autoSaveSrt || project.isSubtitleMode()
                updateRenderState(projectId) {
                    it.copy(
                        isRendering = false,
                        showDoneScreen = true,
                        savedToGallery = savedToGalleryOk,
                        srtSaved = srtSavedNow,
                        peakBatteryTempC = peakTempC,
                        progress = RenderProgress(100, "Rendered locally on device"),
                        infoMessage = if (savedToGalleryOk) "Video saved to Gallery." else "Video rendered on device successfully.",
                        errorMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                renderer.cancelRender()
                dao.getProject(projectId)?.let { p ->
                    if (p.step5Status == StepStatus.IN_PROGRESS.name) {
                        dao.updateProject(p.copy(step5Status = StepStatus.READY.name))
                    }
                }
                updateRenderState(projectId) { it.copy(isRendering = false) }
                throw e
            } catch (e: Exception) {
                dao.getProject(projectId)?.let { p ->
                    dao.updateProject(p.copy(step5Status = StepStatus.ERROR.name))
                }
                updateRenderState(projectId) {
                    it.copy(
                        isRendering = false,
                        errorMessage = e.localizedMessage ?: "On-device rendering failed.",
                    )
                }
            } finally {
                activeRenderers.remove(projectId)
                renderJobs.remove(projectId)
                RecapBackgroundService.finishTask(appContext, taskKey)
            }
        }
        renderJobs[projectId] = job
    }

    fun cancelRender(projectId: Long) {
        activeRenderers.remove(projectId)?.cancelRender()
        renderJobs.remove(projectId)?.cancel()
        RecapBackgroundService.finishTask(appContext, "render_$projectId")
        updateRenderState(projectId) {
            it.copy(isRendering = false, infoMessage = "Render ရပ်တန့်လိုက်ပါပြီ")
        }
        viewModelScope.launch {
            dao.getProject(projectId)?.let { p ->
                if (p.step5Status == StepStatus.IN_PROGRESS.name) {
                    dao.updateProject(p.copy(step5Status = StepStatus.READY.name))
                }
            }
        }
    }

    fun saveRenderedVideoToGallery(project: ProjectEntity) {
        val projectId = project.id
        viewModelScope.launch {
            try {
                val file = File(project.exportedVideoPath)
                if (!file.exists()) error("Rendered MP4 file not found.")
                VideoMetadataHelper.saveVideoToGallery(appContext, file, project.name)
                updateRenderState(projectId) {
                    it.copy(infoMessage = "Saved to Movies/RecapStudio in your Gallery.")
                }
            } catch (e: Exception) {
                updateRenderState(projectId) {
                    it.copy(errorMessage = e.localizedMessage ?: "Failed to save to gallery.")
                }
            }
        }
    }

    fun dismissRenderDoneScreen(projectId: Long) {
        updateRenderState(projectId) { it.copy(showDoneScreen = false) }
    }

    fun clearRenderMessages(projectId: Long) {
        updateRenderState(projectId) { it.copy(errorMessage = null, infoMessage = null) }
    }

    private fun readBatteryTempC(): Float? {
        return runCatching {
            val intent = appContext.registerReceiver(
                null,
                android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED),
            )
            val tenths = intent?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
            if (tenths > 0) tenths / 10f else null
        }.getOrNull()
    }

    fun clearVoiceOverMessages(projectId: Long) {
        updateVoiceOverProjectState(projectId) { it.copy(errorMessage = null, infoMessage = null) }
        _voiceOverState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    // ==================== Bilibili Downloader ====================

    fun fetchBilibiliVideo(url: String) {
        viewModelScope.launch {
            _bilibiliState.update {
                it.copy(
                    lastInputUrl = url,
                    isFetching = true,
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            try {
                val s = settingsRepo.getCurrentSettings()
                val info = videoDownloader.fetchVideoInfo(
                    rawInput = url,
                    customServerUrl = s.downloaderServerUrl,
                    customServerToken = s.downloaderServerToken,
                    context = appContext,
                )
                _bilibiliState.update { state ->
                    val updatedHistory = (listOf(info) + state.history.filterNot { it.bvid == info.bvid }).take(10)
                    state.copy(
                        isFetching = false,
                        currentInfo = info,
                        history = updatedHistory,
                    )
                }
            } catch (e: Exception) {
                _bilibiliState.update {
                    it.copy(
                        isFetching = false,
                        errorMessage = e.localizedMessage ?: "Failed to fetch video link.",
                    )
                }
            }
        }
    }

    fun toggleBilibiliPage(cid: Long) {
        _bilibiliState.update { state ->
            val info = state.currentInfo ?: return@update state
            val updated = info.copy(
                pages = info.pages.map { p ->
                    if (p.cid == cid) p.copy(selected = !p.selected) else p
                }
            )
            state.copy(currentInfo = updated)
        }
    }

    fun selectAllBilibiliPages(selected: Boolean) {
        _bilibiliState.update { state ->
            val info = state.currentInfo ?: return@update state
            state.copy(currentInfo = info.copy(pages = info.pages.map { it.copy(selected = selected) }))
        }
    }

    private val activeDownloadJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    fun selectBilibiliQuality(qn: Int) {
        _bilibiliState.update { it.copy(selectedQn = qn) }
    }

    fun selectDownloadSplitMode(mode: com.example.data.remote.DownloadSplitMode) {
        _bilibiliState.update { it.copy(splitMode = mode) }
    }

    fun updateDownloadSplitMinutes(raw: String) {
        _bilibiliState.update { it.copy(splitMinutesText = raw.filter { ch -> ch.isDigit() }.take(3)) }
    }

    fun updateDownloadCustomRange(startText: String, endText: String) {
        _bilibiliState.update {
            it.copy(
                customRangeStartText = startText.take(10),
                customRangeEndText = endText.take(10),
            )
        }
    }

    fun downloadSelectedBilibiliPages() {
        val current = _bilibiliState.value
        val info = current.currentInfo ?: return
        val pages = info.pages.filter { it.selected }
        if (pages.isEmpty()) return

        val splitMin = current.splitMinutesText.toIntOrNull()?.coerceIn(1, 240) ?: 15
        val startSec = com.example.data.remote.DownloadFormatUtils.parseClockSeconds(current.customRangeStartText)
        val endSec = com.example.data.remote.DownloadFormatUtils.parseClockSeconds(current.customRangeEndText)

        pages.forEach { page ->
            val id = "${info.bvid}_${page.cid}_${current.selectedQn}_${System.currentTimeMillis() % 100000}"
            val partialFile = File(appContext.cacheDir, "dl_part_$id.mp4")
            val item = com.example.data.remote.DownloadQueueItem(
                id = id,
                info = info,
                page = page,
                qn = current.selectedQn,
                splitMode = current.splitMode,
                splitMinutes = splitMin,
                customStartSec = startSec,
                customEndSec = endSec,
                status = com.example.data.remote.DownloadQueueStatus.STARTING,
                statusText = "Starting...",
                partialFilePath = partialFile.absolutePath,
            )
            _bilibiliState.update { st ->
                st.copy(
                    downloadQueue = listOf(item) + st.downloadQueue,
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            launchQueueItemJob(item)
        }
    }

    private fun launchQueueItemJob(item: com.example.data.remote.DownloadQueueItem) {
        val partialFile = File(item.partialFilePath ?: File(appContext.cacheDir, "dl_part_${item.id}.mp4").absolutePath)
        activeDownloadJobs[item.id]?.cancel()

        val taskKey = "video_dl_${item.id}"
        val shortTitle = item.info.title.ifBlank { item.page.title }.take(32)
        val job = viewModelScope.launch {
            updateQueueItem(item.id) {
                it.copy(
                    status = com.example.data.remote.DownloadQueueStatus.STARTING,
                    statusText = if (partialFile.exists() && partialFile.length() > 0L) "Resuming..." else "Starting...",
                    errorMessage = null,
                    canResume = false,
                )
            }
            RecapBackgroundService.updateTask(
                appContext,
                taskKey,
                "$shortTitle • 0% • ${if (partialFile.exists() && partialFile.length() > 0L) "Resuming..." else "Starting..."}",
            )
            syncLegacyDownloadBanner()

            try {
                val s = settingsRepo.getCurrentSettings()
                val savedCount = videoDownloader.downloadQueueItemWithSplit(
                    context = appContext,
                    item = item,
                    partialFile = partialFile,
                    customServerToken = s.downloaderServerToken,
                ) { t ->
                    val nextStatus = if (t.statusText.contains("Split", ignoreCase = true)) {
                        com.example.data.remote.DownloadQueueStatus.SPLITTING
                    } else {
                        com.example.data.remote.DownloadQueueStatus.DOWNLOADING
                    }
                    val statusLabel = t.statusText.ifBlank {
                        if (nextStatus == com.example.data.remote.DownloadQueueStatus.SPLITTING) "Splitting..." else "Downloading..."
                    }
                    updateQueueItem(item.id) { prev ->
                        prev.copy(
                            status = nextStatus,
                            progressPct = t.percent,
                            downloadedBytes = t.downloadedBytes.takeIf { it > 0L } ?: prev.downloadedBytes,
                            totalBytes = t.totalBytes.takeIf { it > 0L } ?: prev.totalBytes,
                            speedBytesPerSec = t.speedBytesPerSec,
                            etaSeconds = t.etaSeconds,
                            statusText = statusLabel,
                        )
                    }
                    val speedText = if (t.speedBytesPerSec > 0L) {
                        " • ${com.example.data.remote.DownloadFormatUtils.formatSpeed(t.speedBytesPerSec)}"
                    } else ""
                    val pct = t.percent.coerceIn(0, 100)
                    RecapBackgroundService.updateTask(
                        appContext,
                        taskKey,
                        "$shortTitle • $pct%$speedText • $statusLabel",
                    )
                    syncLegacyDownloadBanner()
                }
                updateQueueItem(item.id) { prev ->
                    prev.copy(
                        status = com.example.data.remote.DownloadQueueStatus.COMPLETED,
                        progressPct = 100,
                        downloadedBytes = prev.totalBytes.takeIf { it > 0L } ?: prev.downloadedBytes,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        savedCount = savedCount,
                        statusText = if (savedCount > 1) "Saved $savedCount clips to Movies/RecapStudio" else "Saved to Movies/RecapStudio",
                        canResume = false,
                    )
                }
                val doneMsg = if (savedCount > 1) {
                    "Saved $savedCount clips to Movies/RecapStudio."
                } else {
                    "Saved ${item.info.platformLabel} video to Movies/RecapStudio."
                }
                _bilibiliState.update { it.copy(infoMessage = doneMsg) }
                RecapBackgroundService.finishTask(appContext, taskKey)
                RecapBackgroundService.notifyResult(
                    context = appContext,
                    tag = taskKey,
                    success = true,
                    title = "Download ပြီးပါပြီ",
                    body = "$shortTitle • $doneMsg",
                )
            } catch (ce: CancellationException) {
                // Pause or Cancel handler already updated the target status cleanly
                RecapBackgroundService.finishTask(appContext, taskKey)
                throw ce
            } catch (e: Exception) {
                val hasPartial = partialFile.exists() && partialFile.length() > 1024L
                val errMsg = e.localizedMessage ?: "Download failed."
                updateQueueItem(item.id) { prev ->
                    prev.copy(
                        status = com.example.data.remote.DownloadQueueStatus.FAILED,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        errorMessage = errMsg,
                        statusText = errMsg,
                        canResume = hasPartial || prev.info.bvid.startsWith("BV") || !prev.page.directUrl.isNullOrBlank(),
                    )
                }
                RecapBackgroundService.finishTask(appContext, taskKey)
                RecapBackgroundService.notifyResult(
                    context = appContext,
                    tag = taskKey,
                    success = false,
                    title = "Download မအောင်မြင်ပါ",
                    body = "$shortTitle • $errMsg",
                )
            } finally {
                activeDownloadJobs.remove(item.id)
                RecapBackgroundService.finishTask(appContext, taskKey)
                syncLegacyDownloadBanner()
            }
        }
        activeDownloadJobs[item.id] = job
        syncLegacyDownloadBanner()
    }

    fun pauseDownloadItem(id: String) {
        val item = _bilibiliState.value.downloadQueue.firstOrNull { it.id == id } ?: return
        val supportsResume = !item.info.bvid.startsWith("ytdlp_") && !item.info.bvid.startsWith("tdlib_")
        updateQueueItem(id) { prev ->
            prev.copy(
                status = com.example.data.remote.DownloadQueueStatus.PAUSED,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                statusText = "Paused",
                canResume = supportsResume,
            )
        }
        activeDownloadJobs[id]?.cancel()
        RecapBackgroundService.finishTask(appContext, "video_dl_$id")
        syncLegacyDownloadBanner()
    }

    fun resumeDownloadItem(id: String) {
        val item = _bilibiliState.value.downloadQueue.firstOrNull { it.id == id } ?: return
        if (item.isActive) return
        launchQueueItemJob(item)
    }

    fun cancelDownloadItem(id: String) {
        val item = _bilibiliState.value.downloadQueue.firstOrNull { it.id == id } ?: return
        val supportsResume = !item.info.bvid.startsWith("ytdlp_") && !item.info.bvid.startsWith("tdlib_")
        updateQueueItem(id) { prev ->
            prev.copy(
                status = com.example.data.remote.DownloadQueueStatus.CANCELLED,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                statusText = "Cancelled",
                canResume = supportsResume,
            )
        }
        activeDownloadJobs[id]?.cancel()
        RecapBackgroundService.finishTask(appContext, "video_dl_$id")
        syncLegacyDownloadBanner()
    }

    fun dismissDownloadItem(id: String) {
        val item = _bilibiliState.value.downloadQueue.firstOrNull { it.id == id }
        activeDownloadJobs[id]?.cancel()
        RecapBackgroundService.finishTask(appContext, "video_dl_$id")
        item?.partialFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        _bilibiliState.update { st ->
            st.copy(downloadQueue = st.downloadQueue.filterNot { it.id == id })
        }
        syncLegacyDownloadBanner()
    }

    private fun updateQueueItem(
        id: String,
        transform: (com.example.data.remote.DownloadQueueItem) -> com.example.data.remote.DownloadQueueItem,
    ) {
        _bilibiliState.update { st ->
            st.copy(downloadQueue = st.downloadQueue.map { if (it.id == id) transform(it) else it })
        }
    }

    private fun syncLegacyDownloadBanner() {
        _bilibiliState.update { st ->
            val active = st.downloadQueue.firstOrNull { it.isActive }
            st.copy(
                isDownloading = active != null,
                downloadProgress = active?.progressPct ?: 0,
                downloadStatusText = active?.statusText.orEmpty(),
            )
        }
    }

    fun clearBilibiliHistory() {
        _bilibiliState.update { it.copy(history = emptyList()) }
    }

    fun removeBilibiliHistoryItem(bvid: String) {
        _bilibiliState.update { state ->
            state.copy(history = state.history.filterNot { it.bvid == bvid })
        }
    }

    fun clearBilibiliMessages() {
        _bilibiliState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    fun saveAndTestDownloaderServer(rawUrl: String, rawToken: String) {
        viewModelScope.launch {
            val normalized = com.example.data.remote.UniversalVideoDownloader.normalizeServerUrl(rawUrl)
            if (normalized == null) {
                _bilibiliState.update {
                    it.copy(
                        serverTesting = false,
                        serverTestSuccess = false,
                        serverTestMessage = "Server URL ထည့်ပေးပါ (ဥပမာ https://my-dl.onrender.com)",
                    )
                }
                return@launch
            }
            val cleanToken = rawToken.trim()
            settingsRepo.saveDownloaderServer(normalized, cleanToken)
            _bilibiliState.update {
                it.copy(
                    serverTesting = true,
                    serverTestSuccess = null,
                    serverTestMessage = "Testing $normalized...",
                )
            }
            val result = videoDownloader.testCustomServer(normalized, cleanToken)
            _bilibiliState.update {
                if (result.isSuccess) {
                    it.copy(
                        serverTesting = false,
                        serverTestSuccess = true,
                        serverTestMessage = result.getOrNull() ?: "Connected",
                    )
                } else {
                    it.copy(
                        serverTesting = false,
                        serverTestSuccess = false,
                        serverTestMessage = result.exceptionOrNull()?.localizedMessage ?: "Connection failed",
                    )
                }
            }
        }
    }

    fun clearDownloaderServer() {
        viewModelScope.launch {
            settingsRepo.saveDownloaderServer("", "")
            _bilibiliState.update {
                it.copy(
                    serverTesting = false,
                    serverTestSuccess = null,
                    serverTestMessage = "Cleared — using built-in yt-dlp engine.",
                )
            }
        }
    }

    val telegramAuthState: StateFlow<com.example.data.remote.TelegramAuthUiState> =
        com.example.data.remote.TelegramTdLibClient.authState

    fun connectTelegramApi(apiId: String, apiHash: String) {
        com.example.data.remote.TelegramTdLibClient.connectWithCredentials(appContext, apiId, apiHash)
    }

    fun submitTelegramPhone(phone: String) {
        com.example.data.remote.TelegramTdLibClient.submitPhoneNumber(phone)
    }

    fun submitTelegramCode(code: String) {
        com.example.data.remote.TelegramTdLibClient.submitAuthCode(code)
    }

    fun submitTelegramPassword(password: String) {
        com.example.data.remote.TelegramTdLibClient.submitTwoFactorPassword(password)
    }

    fun logoutTelegram() {
        com.example.data.remote.TelegramTdLibClient.logoutAndReset(appContext)
    }

    fun checkBuiltInYtDlpStatus() {
        com.example.data.remote.TelegramTdLibClient.tryRestoreSession(appContext)
        if (!_bilibiliState.value.builtInEngineStatus.isNullOrBlank()) return
        viewModelScope.launch {
            val label = com.example.data.remote.EmbeddedYtDlpEngine.getVersionLabel(appContext)
            _bilibiliState.update {
                it.copy(builtInEngineStatus = label ?: "Ready (auto-init on download)")
            }
        }
    }

    fun updateBuiltInYtDlp() {
        if (_bilibiliState.value.isUpdatingEngine) return
        viewModelScope.launch {
            _bilibiliState.update {
                it.copy(
                    isUpdatingEngine = true,
                    engineUpdateMessage = "Updating built-in yt-dlp...",
                )
            }
            val result = com.example.data.remote.EmbeddedYtDlpEngine.updateBinary(appContext)
            val refreshedVer = com.example.data.remote.EmbeddedYtDlpEngine.getVersionLabel(appContext)
            _bilibiliState.update {
                it.copy(
                    isUpdatingEngine = false,
                    builtInEngineStatus = refreshedVer ?: it.builtInEngineStatus,
                    engineUpdateMessage = result.getOrElse { e ->
                        e.localizedMessage ?: "Update failed — check internet connection."
                    },
                )
            }
        }
    }

    // ==================== Episode Maker ====================

    fun pickEpisodeSourceVideo(uri: Uri) {
        viewModelScope.launch {
            _episodeState.update {
                it.copy(
                    isOpeningVideo = true,
                    results = emptyList(),
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            try {
                val probe = VideoMetadataHelper.probeVideo(appContext, uri)
                _episodeState.update { it.copy(probeResult = probe, isOpeningVideo = false) }
            } catch (e: Exception) {
                _episodeState.update {
                    it.copy(
                        isOpeningVideo = false,
                        errorMessage = e.localizedMessage ?: "Unable to open selected video.",
                    )
                }
            }
        }
    }

    fun cutAndSaveEpisodes(title: String, rangesMs: List<Pair<Long, Long>>) {
        val probe = _episodeState.value.probeResult ?: return
        if (rangesMs.isEmpty()) return

        episodeSplitJob?.cancel()
        episodeSplitJob = viewModelScope.launch {
            val startedMs = System.currentTimeMillis()
            _episodeState.update {
                it.copy(
                    isSplitting = true,
                    results = emptyList(),
                    transferProgress = MediaTransferProgress(
                        percent = 0,
                        totalBytes = probe.fileSizeBytes,
                        activeIndex = 1,
                        totalItems = rangesMs.size,
                        activeLabel = "Part 1 of ${rangesMs.size}",
                        phase = "cut",
                    ),
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            val bgTaskKey = "episode_split"
            RecapBackgroundService.updateTask(appContext, bgTaskKey, "Part 1/${rangesMs.size} • 0%")
            try {
                val saved = FastVideoTools.splitVideoIntoEpisodes(
                    context = appContext,
                    sourceUri = probe.uri,
                    baseTitle = title.ifBlank { probe.displayName },
                    sourceSizeBytes = probe.fileSizeBytes,
                    rangesMs = rangesMs,
                ) { prog ->
                    _episodeState.update { it.copy(transferProgress = prog) }
                    RecapBackgroundService.updateTask(
                        appContext,
                        bgTaskKey,
                        "${prog.activeLabel.ifBlank { "Splitting" }} • ${prog.percent}%",
                    )
                }
                val tookSec = ((System.currentTimeMillis() - startedMs) / 1000L).coerceAtLeast(1L)
                _episodeState.update {
                    it.copy(
                        isSplitting = false,
                        results = saved,
                        tookSeconds = tookSec,
                        infoMessage = "Saved ${saved.size} episode(s) to Movies/RecapStudio.",
                    )
                }
            } catch (e: CancellationException) {
                _episodeState.update { it.copy(isSplitting = false) }
                throw e
            } catch (e: Exception) {
                _episodeState.update {
                    it.copy(
                        isSplitting = false,
                        errorMessage = e.localizedMessage ?: "Failed splitting video.",
                    )
                }
            } finally {
                RecapBackgroundService.finishTask(appContext, bgTaskKey)
            }
        }
    }

    fun cancelEpisodeSplit() {
        episodeSplitJob?.cancel()
        episodeSplitJob = null
        _episodeState.update { it.copy(isSplitting = false) }
    }

    fun editEpisodeAgain() {
        _episodeState.update { it.copy(results = emptyList(), errorMessage = null, infoMessage = null) }
    }

    fun resetEpisodeMaker() {
        episodeSplitJob?.cancel()
        episodeSplitJob = null
        _episodeState.value = EpisodeMakerUiState()
    }

    fun clearEpisodeMessages() {
        _episodeState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    // ==================== Combine Clips ====================

    fun refreshCombineStorage() {
        val freeBytes = FastVideoTools.getAvailableStorageBytes(appContext)
        _combineState.update { it.copy(availableStorageBytes = freeBytes) }
    }

    fun addCombineClips(uris: List<Uri>) {
        viewModelScope.launch {
            _combineState.update {
                it.copy(
                    isReadingClips = true,
                    result = null,
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            try {
                val probed = uris.map { uri -> VideoMetadataHelper.probeVideo(appContext, uri) }
                val freeBytes = FastVideoTools.getAvailableStorageBytes(appContext)
                _combineState.update { state ->
                    val merged = (state.clips + probed).take(30)
                    state.copy(
                        clips = merged,
                        isReadingClips = false,
                        availableStorageBytes = freeBytes,
                    )
                }
            } catch (e: Exception) {
                _combineState.update {
                    it.copy(
                        isReadingClips = false,
                        errorMessage = e.localizedMessage ?: "Failed reading one of the selected videos.",
                    )
                }
            }
        }
    }

    fun updateCombineOutputName(name: String) {
        _combineState.update { it.copy(outputName = name) }
    }

    fun moveCombineClip(fromIdx: Int, toIdx: Int) {
        _combineState.update { state ->
            val list = state.clips.toMutableList()
            if (fromIdx !in list.indices || toIdx !in list.indices) return@update state
            val item = list.removeAt(fromIdx)
            list.add(toIdx, item)
            state.copy(clips = list)
        }
    }

    fun removeCombineClip(index: Int) {
        _combineState.update { state ->
            val list = state.clips.toMutableList()
            if (index !in list.indices) return@update state
            list.removeAt(index)
            state.copy(clips = list)
        }
    }

    fun combineAndSaveClips() {
        val clips = _combineState.value.clips
        if (clips.size < 2) return
        val desiredName = _combineState.value.outputName.trim()
            .ifBlank { "Recap_${System.currentTimeMillis() % 10000}" }
        val estTotal = clips.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }

        combineClipsJob?.cancel()
        combineClipsJob = viewModelScope.launch {
            _combineState.update {
                it.copy(
                    isCombining = true,
                    result = null,
                    transferProgress = MediaTransferProgress(
                        percent = 0,
                        totalBytes = estTotal,
                        activeIndex = 1,
                        totalItems = clips.size,
                        activeLabel = "Clip 1 of ${clips.size}",
                        activeSubLabel = clips.first().displayName,
                        phase = "combine",
                    ),
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            val bgTaskKey = "combine_clips"
            RecapBackgroundService.updateTask(appContext, bgTaskKey, "Combining ${clips.size} clips • 0%")
            try {
                val output = FastVideoTools.combineVideos(
                    context = appContext,
                    clips = clips,
                    outputTitle = desiredName,
                ) { prog ->
                    _combineState.update { it.copy(transferProgress = prog) }
                    RecapBackgroundService.updateTask(
                        appContext,
                        bgTaskKey,
                        "${prog.activeLabel.ifBlank { "Combining" }} • ${prog.percent}%",
                    )
                }
                _combineState.update {
                    it.copy(
                        isCombining = false,
                        result = output,
                        infoMessage = "Combined ${clips.size} clips in ${output.tookSeconds}s (${output.engineLabel}) — saved to Movies/RecapStudio.",
                    )
                }
            } catch (e: CancellationException) {
                _combineState.update { it.copy(isCombining = false) }
                throw e
            } catch (e: Exception) {
                _combineState.update {
                    it.copy(
                        isCombining = false,
                        errorMessage = e.localizedMessage ?: "Failed combining clips.",
                    )
                }
            } finally {
                RecapBackgroundService.finishTask(appContext, bgTaskKey)
            }
        }
    }

    fun cancelCombineClips() {
        combineClipsJob?.cancel()
        combineClipsJob = null
        _combineState.update { it.copy(isCombining = false) }
    }

    fun resetCombineClips() {
        combineClipsJob?.cancel()
        combineClipsJob = null
        _combineState.value = CombineClipsUiState(
            availableStorageBytes = FastVideoTools.getAvailableStorageBytes(appContext)
        )
    }

    fun clearCombineMessages() {
        _combineState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    // ==================== Thumbnail Maker ====================

    fun pickThumbnailVideo(uri: Uri) {
        viewModelScope.launch {
            _thumbnailState.update {
                it.copy(
                    isBusy = true,
                    errorMessage = null,
                    infoMessage = null,
                    videoAnalysis = null,
                    bestFrameIndices = emptyList(),
                )
            }
            try {
                val probe = VideoMetadataHelper.probeVideo(appContext, uri)
                val durMs = probe.durationMs.coerceAtLeast(1000L)
                val extracted = withContext(Dispatchers.IO) {
                    val timestamps = VideoFrameExtractor.computeSampleTimestamps(durMs, frameCount = 8)
                    val retriever = MediaMetadataRetriever()
                    val pairs = mutableListOf<Pair<Long, Bitmap>>()
                    try {
                        retriever.setDataSource(appContext, uri)
                        for (ms in timestamps) {
                            val raw = retriever.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                ?: retriever.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                            if (raw != null) {
                                val scaled = scaleBitmapForThumbnailRef(raw, maxWidthPx = 640)
                                if (scaled !== raw) raw.recycle()
                                pairs.add(ms to scaled)
                            }
                        }
                    } finally {
                        runCatching { retriever.release() }
                    }
                    pairs
                }

                val frameBitmaps = extracted.map { it.second }
                val frameTimes = extracted.map { it.first }
                val initialRefs = when {
                    frameBitmaps.size >= 4 -> listOf(
                        frameBitmaps[0],
                        frameBitmaps[frameBitmaps.size / 3],
                        frameBitmaps[(frameBitmaps.size * 2) / 3],
                        frameBitmaps.last(),
                    )
                    frameBitmaps.isNotEmpty() -> frameBitmaps
                    probe.previewThumbnail != null -> listOf(probe.previewThumbnail)
                    else -> emptyList()
                }
                val firstThumb = initialRefs.firstOrNull() ?: probe.previewThumbnail

                _thumbnailState.update { prev ->
                    prev.copy(
                        isBusy = false,
                        sourceBitmap = firstThumb,
                        referencePhotos = initialRefs,
                        candidateVideoFrames = frameBitmaps,
                        candidateFrameTimestampsMs = frameTimes,
                        bestFrameIndices = emptyList(),
                        videoAnalysis = null,
                        generatedPosterBitmap = null,
                        renderedCoverBitmap = null,
                        posterStyle = ThumbnailPosterStyle.DONGHUA_SYSTEM,
                        isVideoSource = true,
                        sourceDurationMs = probe.durationMs,
                        durationLabel = VideoMetadataHelper.formatDuration(durMs),
                        currentPositionMs = (probe.durationMs / 4L).coerceAtLeast(0L),
                        sourceUri = uri,
                        infoMessage = if (frameBitmaps.isNotEmpty()) {
                            "Video ထဲမှ Frame ${frameBitmaps.size} ပုံ ထုတ်ယူပြီးပါပြီ။ \"Video ခွဲခြမ်းပြီး Thumbnail ထုတ်မည်\" ကို နှိပ်ပါ။"
                        } else {
                            "Video ဖွင့်ပြီးပါပြီ။ Frame များကို ရွေးချယ်နိုင်ပါသည်။"
                        },
                    )
                }
            } catch (e: Exception) {
                _thumbnailState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = e.localizedMessage ?: "Could not load video frame.",
                    )
                }
            }
        }
    }

    private fun scaleBitmapForThumbnailRef(source: Bitmap, maxWidthPx: Int): Bitmap {
        if (source.width <= maxWidthPx || maxWidthPx <= 0) return source
        val ratio = maxWidthPx.toFloat() / source.width.toFloat()
        val targetH = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, maxWidthPx, targetH, true)
    }

    fun selectCandidateVideoFrameAsPrimary(index: Int) {
        val prev = _thumbnailState.value
        val frame = prev.candidateVideoFrames.getOrNull(index) ?: return
        val tsMs = prev.candidateFrameTimestampsMs.getOrNull(index) ?: prev.currentPositionMs
        val updatedRefs = buildList {
            add(frame)
            prev.referencePhotos.forEach { if (it !== frame && size < 4) add(it) }
        }
        _thumbnailState.update {
            it.copy(
                sourceBitmap = frame,
                referencePhotos = updatedRefs,
                currentPositionMs = tsMs,
                infoMessage = "Frame #${index + 1} (${VideoMetadataHelper.formatDuration(tsMs)}) ကို အဓိက ကိုးကားပုံအဖြစ် ရွေးပြီးပါပြီ။",
            )
        }
    }

    fun updateThumbnailStatusPanelText(text: String) {
        _thumbnailState.update { it.copy(statusPanelText = text) }
    }

    fun updateThumbnailRewardPanelText(text: String) {
        _thumbnailState.update { it.copy(rewardPanelText = text) }
    }

    fun toggleThumbnailSystemPanels(show: Boolean) {
        _thumbnailState.update { it.copy(showSystemPanels = show) }
    }

    fun toggleThumbnailSystemHudRing(show: Boolean) {
        _thumbnailState.update { it.copy(showSystemHudRing = show) }
    }

    private fun parsePanelLines(raw: String): List<String> =
        raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(4).toList()

    fun pickThumbnailImage(uri: Uri) {
        addThumbnailReferenceImages(listOf(uri))
    }

    fun addThumbnailReferenceImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _thumbnailState.update { it.copy(errorMessage = null, infoMessage = null) }
            try {
                val loaded = withContext(Dispatchers.IO) {
                    uris.take(4).mapNotNull { uri ->
                        appContext.contentResolver.openInputStream(uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream)
                        }
                    }
                }
                if (loaded.isEmpty()) error("Failed reading selected image(s).")
                _thumbnailState.update { prev ->
                    val combined = (prev.referencePhotos + loaded).takeLast(4)
                    prev.copy(
                        sourceBitmap = loaded.last(),
                        referencePhotos = combined,
                        renderedCoverBitmap = null,
                        isVideoSource = false,
                        sourceDurationMs = 0L,
                        currentPositionMs = 0L,
                        sourceUri = uris.last(),
                    )
                }
            } catch (e: Exception) {
                _thumbnailState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Could not load image.")
                }
            }
        }
    }

    fun addCurrentVideoFrameToReferences() {
        val frame = _thumbnailState.value.sourceBitmap ?: return
        _thumbnailState.update { prev ->
            val updated = (prev.referencePhotos + frame).takeLast(4)
            prev.copy(
                referencePhotos = updated,
                infoMessage = "Reference ပုံထဲ ထည့်ပြီးပါပြီ (${updated.size}/4)။",
            )
        }
    }

    fun extractAuto4FramesFromThumbnailVideo() {
        val state = _thumbnailState.value
        val uri = state.sourceUri ?: return
        val durMs = state.sourceDurationMs
        if (!state.isVideoSource || durMs <= 0L) return

        viewModelScope.launch {
            _thumbnailState.update { it.copy(isBusy = true, errorMessage = null, infoMessage = null) }
            try {
                val fractions = listOf(0.15f, 0.35f, 0.60f, 0.82f)
                val frames = withContext(Dispatchers.IO) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(appContext, uri)
                        fractions.mapNotNull { f ->
                            val us = (durMs * f).toLong().coerceIn(0L, durMs) * 1000L
                            retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        }
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
                if (frames.isEmpty()) error("Video ထဲက Frame များ ထုတ်ယူမရပါ။")
                _thumbnailState.update { prev ->
                    prev.copy(
                        isBusy = false,
                        referencePhotos = frames.take(4),
                        sourceBitmap = frames.first(),
                        renderedCoverBitmap = null,
                        infoMessage = "Video ထဲက Frame ${frames.size} ပုံ အလိုအလျောက် ထုတ်ယူပြီးပါပြီ။",
                    )
                }
            } catch (e: Exception) {
                _thumbnailState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = e.localizedMessage ?: "Frame ၄ ပုံ ထုတ်ယူမရပါ။",
                    )
                }
            }
        }
    }

    fun removeThumbnailReferenceAt(index: Int) {
        _thumbnailState.update { prev ->
            if (index !in prev.referencePhotos.indices) return@update prev
            val next = prev.referencePhotos.toMutableList().apply { removeAt(index) }
            prev.copy(
                referencePhotos = next,
                sourceBitmap = if (next.isNotEmpty()) next.last() else prev.sourceBitmap,
            )
        }
    }

    fun selectThumbnailGenre(genre: ThumbnailGenre) {
        _thumbnailState.update { it.copy(selectedGenre = genre) }
    }

    fun selectThumbnailPosterStyle(style: ThumbnailPosterStyle) {
        _thumbnailState.update { it.copy(posterStyle = style) }
    }

    fun selectThumbnailTextPosition(position: ThumbnailTextPosition) {
        _thumbnailState.update { it.copy(textPosition = position) }
    }

    fun selectThumbnailHeadline(title: String) {
        _thumbnailState.update { it.copy(selectedTitle = title) }
    }

    fun updateThumbnailBottomHook(hook: String) {
        _thumbnailState.update { it.copy(bottomHookText = hook) }
    }

    fun refreshThumbnailLivePreview(
        headline: String,
        bottomHookText: String,
        badgeText: String,
        channelName: String,
        accentColorArgb: Int,
        showScrim: Boolean,
        sizeTier: Int,
        position: ThumbnailTextPosition,
        style: ThumbnailPosterStyle,
        statusPanelText: String = _thumbnailState.value.statusPanelText,
        rewardPanelText: String = _thumbnailState.value.rewardPanelText,
        showSystemPanels: Boolean = _thumbnailState.value.showSystemPanels,
        showSystemHudRing: Boolean = _thumbnailState.value.showSystemHudRing,
    ) {
        val base = _thumbnailState.value.generatedPosterBitmap ?: return
        thumbnailPreviewJob?.cancel()
        thumbnailPreviewJob = viewModelScope.launch {
            delay(140L)
            val fontId = settingsRepo.getCurrentSettings().subtitleFontId
            val rendered = withContext(Dispatchers.IO) {
                ThumbnailPosterRenderer.render(
                    context = appContext,
                    source = base,
                    headline = headline,
                    bottomHookText = bottomHookText,
                    badgeText = badgeText,
                    channelName = channelName,
                    accentColorArgb = accentColorArgb,
                    showScrim = showScrim,
                    sizeTier = sizeTier,
                    position = position,
                    fontId = fontId,
                    style = style,
                    statusPanelLines = parsePanelLines(statusPanelText),
                    rewardPanelLines = parsePanelLines(rewardPanelText),
                    showSystemPanels = showSystemPanels,
                    showSystemHudRing = showSystemHudRing,
                )
            }
            _thumbnailState.update { it.copy(renderedCoverBitmap = rendered) }
        }
    }

    /**
     * Full 3-step Video-to-Donghua-System Thumbnail workflow:
     * 1. Analyzes extracted video frames to find protagonist appearance, best reference frames,
     *    exciting scenes, status/reward panel lines, and Burmese Unicode headline + 15 titles.
     * 2. Generates a fresh 16:9 (1536x864) Donghua System key-art poster using the AI-picked
     *    reference frames and protagonist description.
     * 3. Generates YouTube Title & Description in parallel.
     */
    fun runVideoToDonghuaThumbnailWorkflow() {
        val current = _thumbnailState.value
        val framesToAnalyze = current.candidateVideoFrames.ifEmpty {
            current.referencePhotos.ifEmpty { listOfNotNull(current.sourceBitmap) }
        }
        if (framesToAnalyze.isEmpty()) {
            _thumbnailState.update { it.copy(errorMessage = "Video ဖိုင် (သို့) Frame ပုံများကို အရင်ရွေးပေးပါ။") }
            return
        }

        viewModelScope.launch {
            val apiKey = settingsRepo.getCurrentSettings().geminiApiKeysRaw
            if (apiKey.isBlank()) {
                _thumbnailState.update { it.copy(errorMessage = "GEMINI_API_KEY မရှိသေးပါ။ Settings မှာ အရင်ထည့်ပေးပါ။") }
                return@launch
            }
            _thumbnailState.update {
                it.copy(
                    isAnalyzingVideo = true,
                    isGeneratingTitles = true,
                    isGeneratingPoster = true,
                    isGeneratingMetadata = true,
                    posterStyle = ThumbnailPosterStyle.DONGHUA_SYSTEM,
                    errorMessage = null,
                    infoMessage = null,
                )
            }

            val analysis = try {
                thumbnailAiService.analyzeVideoForDonghuaThumbnail(
                    apiKey = apiKey,
                    candidateFrames = framesToAnalyze,
                    genre = current.selectedGenre,
                    storyContext = current.storySummary,
                )
            } catch (e: Exception) {
                _thumbnailState.update {
                    it.copy(
                        isAnalyzingVideo = false,
                        isGeneratingTitles = false,
                        isGeneratingPoster = false,
                        isGeneratingMetadata = false,
                        errorMessage = e.localizedMessage ?: "Video ကို ခွဲခြမ်းစိတ်ဖြာမရပါ။",
                    )
                }
                return@launch
            }

            val pickedRefs = buildList {
                analysis.bestFrameIndices.forEach { idx ->
                    framesToAnalyze.getOrNull(idx)?.let { if (!contains(it)) add(it) }
                }
                if (isEmpty()) addAll(framesToAnalyze.take(3))
            }.take(4)

            val chosenHeadline = analysis.headline.ifBlank { analysis.titles.firstOrNull().orEmpty() }
            val chosenHook = analysis.bottomHook.ifBlank { analysis.titles.getOrNull(1).orEmpty() }
            val mergedStory = analysis.storySummary.ifBlank { current.storySummary }

            _thumbnailState.update { prev ->
                prev.copy(
                    isAnalyzingVideo = false,
                    isGeneratingTitles = false,
                    videoAnalysis = analysis,
                    bestFrameIndices = analysis.bestFrameIndices,
                    referencePhotos = pickedRefs,
                    sourceBitmap = pickedRefs.firstOrNull() ?: prev.sourceBitmap,
                    storySummary = mergedStory,
                    statusPanelText = analysis.leftStatusPanel.joinToString("\n"),
                    rewardPanelText = analysis.rightRewardPanel.joinToString("\n"),
                    suggestedTitles = analysis.titles,
                    selectedTitle = chosenHeadline,
                    bottomHookText = chosenHook,
                    renderedCoverBitmap = null,
                )
            }

            val posterDeferred = async {
                runCatching {
                    thumbnailAiService.generate3dDonghuaPosterResult(
                        apiKey = apiKey,
                        referenceBitmaps = pickedRefs,
                        genre = current.selectedGenre,
                        selectedTitle = chosenHeadline,
                        storyContext = mergedStory,
                        posterStyle = ThumbnailPosterStyle.DONGHUA_SYSTEM,
                        protagonistDescription = analysis.protagonistAppearance,
                    )
                }
            }
            val metaDeferred = async {
                runCatching {
                    thumbnailAiService.generateYoutubeMetadata(
                        apiKey = apiKey,
                        referenceBitmaps = pickedRefs,
                        genre = current.selectedGenre,
                        selectedTitle = chosenHeadline,
                        storyContext = mergedStory,
                    )
                }
            }

            val posterRes = posterDeferred.await()
            val metaRes = metaDeferred.await()

            _thumbnailState.update { prev ->
                val posterResult = posterRes.getOrNull()
                val posterErr = posterRes.exceptionOrNull()?.localizedMessage?.take(220)
                val engineSuffix = if (posterResult?.usedFreeFallback == true) " (Free Flux AI)" else ""
                prev.copy(
                    isGeneratingPoster = false,
                    isGeneratingMetadata = false,
                    generatedPosterBitmap = posterResult?.bitmap,
                    youtubeTitle = metaRes.getOrNull()?.title ?: chosenHeadline,
                    youtubeDescription = metaRes.getOrNull()?.description ?: prev.youtubeDescription,
                    errorMessage = if (posterRes.isFailure) {
                        "AI Poster ဖန်တီးမရပါ: ${posterErr ?: "image model error"}"
                    } else {
                        null
                    },
                    infoMessage = when {
                        posterRes.isSuccess && metaRes.isSuccess -> "Video ခွဲခြမ်းမှု၊ Status/Reward Panels၊ 1536×864 Donghua System Poster$engineSuffix နဲ့ မြန်မာခေါင်းစဉ် အားလုံး အဆင်သင့်ဖြစ်ပါပြီ။"
                        posterRes.isFailure -> "Video ခွဲခြမ်းမှုနဲ့ မြန်မာခေါင်းစဉ်တွေ ထွက်လာပါပြီ။ Poster အတွက် Retry နှိပ်နိုင်သလို မူရင်း Frame ကိုလည်း သုံးနိုင်ပါသည်။"
                        else -> "1536×864 Donghua System Thumbnail$engineSuffix အဆင်သင့်ဖြစ်ပါပြီ။"
                    },
                )
            }
        }
    }

    fun generateThumbnailTitlesAndPoster() {
        val current = _thumbnailState.value
        val photos = current.referencePhotos.ifEmpty {
            listOfNotNull(current.sourceBitmap)
        }
        if (photos.isEmpty()) {
            _thumbnailState.update { it.copy(errorMessage = "ပုံ (သို့) Video Frame အနည်းဆုံး ၁ ပုံ အရင်ရွေးပေးပါ။") }
            return
        }
        viewModelScope.launch {
            val apiKey = settingsRepo.getCurrentSettings().geminiApiKeysRaw
            if (apiKey.isBlank()) {
                _thumbnailState.update { it.copy(errorMessage = "GEMINI_API_KEY မရှိသေးပါ။ Settings မှာ အရင်ထည့်ပေးပါ။") }
                return@launch
            }
            _thumbnailState.update {
                it.copy(
                    isGeneratingTitles = true,
                    isGeneratingPoster = true,
                    isGeneratingMetadata = true,
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            val titles = try {
                thumbnailAiService.generate15Titles(apiKey, photos, current.selectedGenre, current.storySummary)
            } catch (e: Exception) {
                _thumbnailState.update {
                    it.copy(
                        isGeneratingTitles = false,
                        isGeneratingPoster = false,
                        isGeneratingMetadata = false,
                        errorMessage = e.localizedMessage ?: "ခေါင်းစဉ် ၁၅ ခု ထုတ်လုပ်မရပါ။",
                    )
                }
                return@launch
            }
            val chosenTitle = titles.firstOrNull().orEmpty()
            val suggestedHook = titles.getOrNull(1).orEmpty()
            _thumbnailState.update { prev ->
                prev.copy(
                    isGeneratingTitles = false,
                    suggestedTitles = titles,
                    selectedTitle = chosenTitle,
                    bottomHookText = prev.bottomHookText.ifBlank { suggestedHook },
                    renderedCoverBitmap = null,
                )
            }

            val styleRef = current.styleReferenceBitmap
            val posterInputPhotos = if (styleRef != null) listOf(styleRef) + photos else photos

            // Run 3D Donghua Poster + YouTube Title/Description in parallel
            val posterDeferred = async {
                runCatching {
                    thumbnailAiService.generate3dDonghuaPosterResult(
                        apiKey = apiKey,
                        referenceBitmaps = posterInputPhotos,
                        genre = current.selectedGenre,
                        selectedTitle = chosenTitle,
                        storyContext = current.storySummary,
                        posterStyle = current.posterStyle,
                        protagonistDescription = current.videoAnalysis?.protagonistAppearance.orEmpty(),
                        customPrompt = current.customPosterPrompt,
                        hasStyleReference = styleRef != null,
                    )
                }
            }
            val metaDeferred = async {
                runCatching {
                    thumbnailAiService.generateYoutubeMetadata(
                        apiKey,
                        photos,
                        current.selectedGenre,
                        chosenTitle,
                        current.storySummary,
                    )
                }
            }

            val posterRes = posterDeferred.await()
            val metaRes = metaDeferred.await()

            _thumbnailState.update { prev ->
                val posterResult = posterRes.getOrNull()
                val posterErr = posterRes.exceptionOrNull()?.localizedMessage?.take(220)
                val engineSuffix = when {
                    posterResult?.usedFreeFallback == true && styleRef != null -> " (Free Flux AI • Style Vision ဖတ်ပြီး)"
                    posterResult?.usedFreeFallback == true -> " (Free Flux AI)"
                    else -> ""
                }
                prev.copy(
                    isGeneratingPoster = false,
                    isGeneratingMetadata = false,
                    generatedPosterBitmap = posterResult?.bitmap,
                    youtubeTitle = metaRes.getOrNull()?.title ?: chosenTitle,
                    youtubeDescription = metaRes.getOrNull()?.description ?: prev.youtubeDescription,
                    errorMessage = if (posterRes.isFailure) {
                        "AI Poster ဖန်တီးမရပါ: ${posterErr ?: "image model error"}"
                    } else {
                        null
                    },
                    infoMessage = when {
                        posterRes.isSuccess && metaRes.isSuccess -> "ခေါင်းစဉ် ၁၅ ခု၊ Poster အသစ်$engineSuffix နဲ့ YouTube Title/Description အားလုံး အဆင်သင့်ဖြစ်ပါပြီ။"
                        posterRes.isFailure -> "ခေါင်းစဉ် ၁၅ ခု ထွက်လာပါပြီ။ Poster အတွက် Retry ပြန်နှိပ်နိုင်သလို လိုအပ်ပါက မူရင်း Frame ကို ရွေးသုံးနိုင်ပါသည်။"
                        else -> "ခေါင်းစဉ် ၁၅ ခု နဲ့ Poster အသစ်$engineSuffix အဆင်သင့်ဖြစ်ပါပြီ။"
                    },
                )
            }
        }
    }

    fun useOriginalFrameAsThumbnailPoster() {
        val prev = _thumbnailState.value
        val frame = prev.sourceBitmap ?: prev.referencePhotos.lastOrNull() ?: return
        _thumbnailState.update {
            it.copy(
                generatedPosterBitmap = frame,
                renderedCoverBitmap = null,
                errorMessage = null,
                infoMessage = "မူရင်း Video Frame ကို ရွေးချယ်ပြီးပါပြီ။ မြန်မာစာ ရိုက်ထည့်နိုင်ပါသည်။",
            )
        }
    }

    fun updateThumbnailCustomPosterPrompt(prompt: String) {
        _thumbnailState.update { it.copy(customPosterPrompt = prompt.take(4000)) }
    }

    fun setThumbnailStyleReference(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                appContext.contentResolver.openInputStream(uri)?.use { stream ->
                    val raw = android.graphics.BitmapFactory.decodeStream(stream)
                    if (raw != null) {
                        val maxDim = 1024
                        val scale = minOf(1f, maxDim.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1).toFloat())
                        if (scale < 0.99f) {
                            val scaled = Bitmap.createScaledBitmap(
                                raw,
                                (raw.width * scale).toInt().coerceAtLeast(1),
                                (raw.height * scale).toInt().coerceAtLeast(1),
                                true,
                            )
                            if (scaled !== raw) raw.recycle()
                            scaled
                        } else {
                            raw
                        }
                    } else null
                }
            }.onSuccess { bmp ->
                if (bmp != null) {
                    _thumbnailState.update {
                        it.copy(
                            styleReferenceBitmap = bmp,
                            errorMessage = null,
                            infoMessage = "Style Reference ပုံ ထည့်ပြီးပါပြီ။ Prompt နဲ့တွဲပြီး ပုံပြောင်းနိုင်ပါပြီ။",
                        )
                    }
                }
            }.onFailure { e ->
                _thumbnailState.update { it.copy(errorMessage = e.localizedMessage ?: "Reference ပုံ ဖတ်မရပါ။") }
            }
        }
    }

    fun clearThumbnailStyleReference() {
        _thumbnailState.update { it.copy(styleReferenceBitmap = null) }
    }

    fun regenerateThumbnailPoster() {
        val current = _thumbnailState.value
        val basePhotos = current.referencePhotos.ifEmpty { listOfNotNull(current.sourceBitmap) }
        val styleRef = current.styleReferenceBitmap
        val photos = if (styleRef != null) listOf(styleRef) + basePhotos else basePhotos
        if (photos.isEmpty()) return
        viewModelScope.launch {
            val apiKey = settingsRepo.getCurrentSettings().geminiApiKeysRaw
            if (apiKey.isBlank()) {
                _thumbnailState.update { it.copy(errorMessage = "GEMINI_API_KEY မရှိသေးပါ။") }
                return@launch
            }
            _thumbnailState.update { it.copy(isGeneratingPoster = true, errorMessage = null) }
            val res = runCatching {
                thumbnailAiService.generate3dDonghuaPosterResult(
                    apiKey = apiKey,
                    referenceBitmaps = photos,
                    genre = current.selectedGenre,
                    selectedTitle = current.selectedTitle.ifBlank { "Epic Movie Recap" },
                    storyContext = current.storySummary,
                    posterStyle = current.posterStyle,
                    protagonistDescription = current.videoAnalysis?.protagonistAppearance.orEmpty(),
                    customPrompt = current.customPosterPrompt,
                    hasStyleReference = styleRef != null,
                )
            }
            _thumbnailState.update { prev ->
                res.fold(
                    onSuccess = { posterResult ->
                        val engineSuffix = when {
                            posterResult.usedFreeFallback && styleRef != null ->
                                " (Free Flux AI • Style Reference ကို Vision ဖြင့် ဖတ်ပြီး ထုတ်ပေးထားပါသည် — ပိုတူစေရန် Gemini Image quota ရှိသော key သုံးပါ)"
                            posterResult.usedFreeFallback ->
                                " (Free Flux AI)"
                            else ->
                                " (${posterResult.engineLabel})"
                        }
                        prev.copy(
                            isGeneratingPoster = false,
                            generatedPosterBitmap = posterResult.bitmap,
                            renderedCoverBitmap = null,
                            infoMessage = "Poster အသစ် ဖန်တီးပြီးပါပြီ။$engineSuffix",
                        )
                    },
                    onFailure = { e ->
                        prev.copy(
                            isGeneratingPoster = false,
                            errorMessage = e.localizedMessage ?: "Poster ဖန်တီးမရပါ။",
                        )
                    },
                )
            }
        }
    }

    fun regenerateYoutubeMetadata() {
        val current = _thumbnailState.value
        val photos = current.referencePhotos.ifEmpty { listOfNotNull(current.sourceBitmap) }
        viewModelScope.launch {
            val apiKey = settingsRepo.getCurrentSettings().geminiApiKeysRaw
            if (apiKey.isBlank()) {
                _thumbnailState.update { it.copy(errorMessage = "GEMINI_API_KEY မရှိသေးပါ။") }
                return@launch
            }
            _thumbnailState.update { it.copy(isGeneratingMetadata = true, errorMessage = null) }
            val res = runCatching {
                thumbnailAiService.generateYoutubeMetadata(
                    apiKey,
                    photos,
                    current.selectedGenre,
                    current.selectedTitle.ifBlank { "Epic Movie Recap" },
                    current.storySummary,
                )
            }
            _thumbnailState.update { prev ->
                res.fold(
                    onSuccess = { meta ->
                        prev.copy(
                            isGeneratingMetadata = false,
                            youtubeTitle = meta.title,
                            youtubeDescription = meta.description,
                            infoMessage = "YouTube Title & Description အသစ် ရေးပြီးပါပြီ။",
                        )
                    },
                    onFailure = { e ->
                        prev.copy(
                            isGeneratingMetadata = false,
                            errorMessage = e.localizedMessage ?: "ပြန်ရေးမရပါ။",
                        )
                    },
                )
            }
        }
    }

    fun updateThumbnailStorySummary(text: String) {
        _thumbnailState.update { it.copy(storySummary = text) }
    }

    fun burnBurmeseTextAndSaveThumbnail(
        headline: String,
        bottomHookText: String = "",
        badgeText: String,
        channelName: String = "",
        accentColorArgb: Int,
        showScrim: Boolean,
        sizeTier: Int,
        position: ThumbnailTextPosition,
        style: ThumbnailPosterStyle = _thumbnailState.value.posterStyle,
        statusPanelText: String = _thumbnailState.value.statusPanelText,
        rewardPanelText: String = _thumbnailState.value.rewardPanelText,
        showSystemPanels: Boolean = _thumbnailState.value.showSystemPanels,
        showSystemHudRing: Boolean = _thumbnailState.value.showSystemHudRing,
    ) {
        val state = _thumbnailState.value
        val base = state.generatedPosterBitmap ?: state.sourceBitmap ?: return
        viewModelScope.launch {
            _thumbnailState.update { it.copy(isBusy = true, errorMessage = null, infoMessage = null) }
            try {
                val fontId = settingsRepo.getCurrentSettings().subtitleFontId
                val rendered = withContext(Dispatchers.IO) {
                    ThumbnailPosterRenderer.render(
                        context = appContext,
                        source = base,
                        headline = headline,
                        bottomHookText = bottomHookText,
                        badgeText = badgeText,
                        channelName = channelName,
                        accentColorArgb = accentColorArgb,
                        showScrim = showScrim,
                        sizeTier = sizeTier,
                        position = position,
                        fontId = fontId,
                        style = style,
                        statusPanelLines = parsePanelLines(statusPanelText),
                        rewardPanelLines = parsePanelLines(rewardPanelText),
                        showSystemPanels = showSystemPanels,
                        showSystemHudRing = showSystemHudRing,
                    )
                }
                FastVideoTools.saveThumbnailBitmapToGallery(
                    context = appContext,
                    bitmap = rendered,
                    title = headline.take(24).ifBlank { "RecapCover" },
                )
                val resLabel = if (style == ThumbnailPosterStyle.DONGHUA_SYSTEM) "1536×864 Donghua System" else "1280×720 Epic Donghua"
                _thumbnailState.update {
                    it.copy(
                        isBusy = false,
                        renderedCoverBitmap = rendered,
                        textPosition = position,
                        posterStyle = style,
                        bottomHookText = bottomHookText,
                        infoMessage = "$resLabel Thumbnail ကို Pictures/RecapStudio ထဲသို့ သိမ်းပြီးပါပြီ။",
                    )
                }
            } catch (e: Exception) {
                _thumbnailState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = e.localizedMessage ?: "Failed exporting thumbnail.",
                    )
                }
            }
        }
    }

    fun seekThumbnailVideoFrame(positionMs: Long) {
        val uri = _thumbnailState.value.sourceUri ?: return
        _thumbnailState.update { it.copy(currentPositionMs = positionMs) }
        frameExtractJob?.cancel()
        frameExtractJob = viewModelScope.launch {
            delay(120L)
            val bmp = withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(appContext, uri)
                    retriever.getFrameAtTime(
                        positionMs.coerceAtLeast(0L) * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    )
                } finally {
                    runCatching { retriever.release() }
                }
            }
            if (bmp != null) {
                _thumbnailState.update { it.copy(sourceBitmap = bmp) }
            }
        }
    }

    fun exportThumbnailCover(
        headline: String,
        badgeText: String,
        accentColorArgb: Int,
        showScrim: Boolean,
        sizeTier: Int,
    ) {
        val bg = _thumbnailState.value.sourceBitmap ?: return
        viewModelScope.launch {
            _thumbnailState.update { it.copy(isBusy = true, errorMessage = null, infoMessage = null) }
            try {
                val rendered = withContext(Dispatchers.IO) {
                    renderCoverBitmap1280x720(bg, headline, badgeText, accentColorArgb, showScrim, sizeTier)
                }
                FastVideoTools.saveThumbnailBitmapToGallery(
                    context = appContext,
                    bitmap = rendered,
                    title = badgeText.ifBlank { "RecapCover" },
                )
                _thumbnailState.update {
                    it.copy(
                        isBusy = false,
                        infoMessage = "Saved 1280×720 cover to Pictures/RecapStudio.",
                    )
                }
            } catch (e: Exception) {
                _thumbnailState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = e.localizedMessage ?: "Failed exporting thumbnail.",
                    )
                }
            }
        }
    }

    private fun renderCoverBitmap1280x720(
        source: Bitmap,
        headline: String,
        badgeText: String,
        accentColorArgb: Int,
        showScrim: Boolean,
        sizeTier: Int,
        position: ThumbnailTextPosition = ThumbnailTextPosition.TOP_LEFT,
        fontId: String = MyanmarSubtitleFont.NOTO_SANS.id,
        bottomHookText: String = "",
        channelName: String = "",
        style: ThumbnailPosterStyle = ThumbnailPosterStyle.CLASSIC,
    ): Bitmap = ThumbnailPosterRenderer.render(
        context = appContext,
        source = source,
        headline = headline,
        bottomHookText = bottomHookText,
        badgeText = badgeText,
        channelName = channelName,
        accentColorArgb = accentColorArgb,
        showScrim = showScrim,
        sizeTier = sizeTier,
        position = position,
        fontId = fontId,
        style = style,
    )

    fun clearThumbnailMessages() {
        _thumbnailState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    // ==================== Subtitle Mode ====================

    fun pickSubtitleModeVideo(uri: Uri) {
        viewModelScope.launch {
            _subtitleModeState.update { it.copy(errorMessage = null, infoMessage = null) }
            try {
                val probe = VideoMetadataHelper.probeVideo(appContext, uri)
                _subtitleModeState.update { it.copy(videoProbe = probe) }
            } catch (e: Exception) {
                _subtitleModeState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Could not open video.")
                }
            }
        }
    }

    fun pickSubtitleModeSrt(uri: Uri) {
        viewModelScope.launch {
            _subtitleModeState.update { it.copy(errorMessage = null, infoMessage = null) }
            try {
                val raw = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Unable to read selected SRT file.")
                }
                val cues = FastVideoTools.parseSrt(raw)
                if (cues.isEmpty()) error("No valid SRT subtitle cues found in file.")
                _subtitleModeState.update {
                    it.copy(
                        cues = cues,
                        subtitleSourceLabel = ".SRT file",
                    )
                }
            } catch (e: Exception) {
                _subtitleModeState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Failed parsing SRT file.")
                }
            }
        }
    }

    fun importSubtitleCuesFromProject(project: ProjectEntity) {
        viewModelScope.launch {
            _subtitleModeState.update { it.copy(errorMessage = null, infoMessage = null) }
            try {
                val segs = dao.getSegments(project.id)
                val cues = segs.mapNotNull { seg ->
                    val txt = seg.translatedText.ifBlank { seg.sourceText }.trim()
                    if (txt.isBlank() || seg.endMs <= seg.startMs) null
                    else SubtitleCue(seg.startMs * 1000L, seg.endMs * 1000L, txt)
                }
                if (cues.isEmpty()) error("Selected project has no subtitle text.")
                _subtitleModeState.update {
                    it.copy(
                        cues = cues,
                        subtitleSourceLabel = project.name,
                    )
                }
            } catch (e: Exception) {
                _subtitleModeState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Failed importing project captions.")
                }
            }
        }
    }

    fun burnSubtitlesInSubtitleMode(
        fontId: String,
        fontSizePx: Float,
        showBackdrop: Boolean,
    ) {
        val state = _subtitleModeState.value
        val probe = state.videoProbe ?: return
        if (state.cues.isEmpty()) return

        viewModelScope.launch {
            settingsRepo.saveSubtitleStyle(fontId, fontSizePx, showBackdrop)
            _subtitleModeState.update {
                it.copy(isBurning = true, progress = 0, errorMessage = null, infoMessage = null)
            }
            try {
                FastVideoTools.burnSubtitlesToVideo(
                    context = appContext,
                    videoUri = probe.uri,
                    cues = state.cues,
                    fontSizeSp = fontSizePx,
                    showBackdrop = showBackdrop,
                    outputTitle = "${probe.displayName}_Subtitled",
                    subtitleFontId = fontId,
                ) { pct ->
                    _subtitleModeState.update { it.copy(progress = pct) }
                }
                _subtitleModeState.update {
                    it.copy(
                        isBurning = false,
                        progress = 100,
                        infoMessage = "Saved subtitled video to Movies/RecapStudio.",
                    )
                }
            } catch (e: CancellationException) {
                _subtitleModeState.update { it.copy(isBurning = false) }
                throw e
            } catch (e: Exception) {
                _subtitleModeState.update {
                    it.copy(
                        isBurning = false,
                        errorMessage = e.localizedMessage ?: "Failed burning subtitles.",
                    )
                }
            }
        }
    }

    fun clearSubtitleModeMessages() {
        _subtitleModeState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    // ---- Hook Trailer Mode ----

    fun selectHookProject(project: ProjectEntity) {
        viewModelScope.launch {
            try {
                val exportedFile = project.exportedVideoPath.takeIf { it.isNotBlank() }?.let { File(it) }
                val targetFile = if (exportedFile != null && exportedFile.exists() && exportedFile.length() > 1024L) {
                    exportedFile
                } else {
                    File(project.videoPath)
                }
                if (!targetFile.exists()) {
                    _hookState.update { it.copy(errorMessage = "Project video file not found on disk.") }
                    return@launch
                }
                val segs = dao.getSegments(project.id)
                val cues = segs.mapNotNull { seg ->
                    val txt = seg.translatedText.ifBlank { seg.sourceText }.trim()
                    if (txt.isBlank() || seg.endMs <= seg.startMs) null
                    else SubtitleCue(seg.startMs * 1000L, seg.endMs * 1000L, txt)
                }
                val probed = runCatching {
                    VideoMetadataHelper.probeVideo(appContext, Uri.fromFile(targetFile))
                }.getOrNull()
                val durMs = (probed?.durationMs ?: 0L).takeIf { it > 0L } ?: project.durationMs
                _hookState.update {
                    it.copy(
                        sourceProjectId = project.id,
                        sourceUri = Uri.fromFile(targetFile),
                        sourceTitle = project.name,
                        sourceDurationMs = durMs,
                        cues = cues,
                        clips = emptyList(),
                        planNote = "",
                        outputResult = null,
                        errorMessage = null,
                    )
                }
            } catch (e: Exception) {
                _hookState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Could not load project for Hook Mode.")
                }
            }
        }
    }

    fun pickHookVideo(uri: Uri) {
        viewModelScope.launch {
            try {
                val probe = VideoMetadataHelper.probeVideo(appContext, uri)
                _hookState.update {
                    it.copy(
                        sourceProjectId = null,
                        sourceUri = probe.uri,
                        sourceTitle = probe.displayName,
                        sourceDurationMs = probe.durationMs,
                        clips = emptyList(),
                        planNote = "",
                        outputResult = null,
                        errorMessage = null,
                    )
                }
            } catch (e: Exception) {
                _hookState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Failed reading selected video.")
                }
            }
        }
    }

    fun pickHookSrt(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }
                val parsed = FastVideoTools.parseSrt(text)
                if (parsed.isEmpty()) {
                    _hookState.update { it.copy(errorMessage = "SRT file contained no valid subtitle cues.") }
                } else {
                    _hookState.update {
                        it.copy(
                            cues = parsed,
                            errorMessage = null,
                            planNote = "Loaded ${parsed.size} subtitle cues from SRT.",
                        )
                    }
                }
            } catch (e: Exception) {
                _hookState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Failed reading SRT file.")
                }
            }
        }
    }

    fun selectHookTargetMinutes(minutes: Int) {
        _hookState.update { it.copy(targetMinutes = minutes.coerceIn(1, 10)) }
    }

    fun selectHookColdOpenSeconds(seconds: Int) {
        _hookState.update { it.copy(coldOpenHookSeconds = seconds.coerceIn(3, 15)) }
    }

    fun analyzeHookMoments() {
        val state = _hookState.value
        val uri = state.sourceUri ?: return
        hookJob?.cancel()
        hookJob = viewModelScope.launch {
            _hookState.update {
                it.copy(
                    isAnalyzing = true,
                    statusText = "Analyzing video hooks...",
                    errorMessage = null,
                    outputResult = null,
                )
            }
            try {
                val s = settingsRepo.getCurrentSettings()
                val res = hookPlannerService.planHooks(
                    apiKeys = s.geminiApiKeys,
                    cues = state.cues,
                    totalDurationMs = state.sourceDurationMs.coerceAtLeast(30_000L),
                    targetMinutes = state.targetMinutes,
                    hookMode = state.hookMode,
                    coldOpenHookSeconds = state.coldOpenHookSeconds,
                    onStatus = { msg -> _hookState.update { it.copy(statusText = msg) } },
                )
                _hookState.update {
                    it.copy(
                        isAnalyzing = false,
                        statusText = "",
                        clips = res.clips,
                        usedFallbackPlan = res.usedFallback,
                        planNote = "${res.summaryNote} (${res.modelUsed})",
                    )
                }
            } catch (e: CancellationException) {
                _hookState.update { it.copy(isAnalyzing = false, statusText = "") }
                throw e
            } catch (e: Exception) {
                _hookState.update {
                    it.copy(
                        isAnalyzing = false,
                        statusText = "",
                        errorMessage = e.localizedMessage ?: "Hook analysis failed (source: $uri).",
                    )
                }
            }
        }
    }

    fun toggleHookClip(clipId: String) {
        _hookState.update { state ->
            val singleSelect = state.hookMode == com.example.data.remote.HookMode.COLD_OPEN ||
                state.hookMode == com.example.data.remote.HookMode.DRAMA_SHORT
            if (singleSelect) {
                state.copy(clips = state.clips.map { it.copy(enabled = it.id == clipId) })
            } else {
                state.copy(clips = state.clips.map { if (it.id == clipId) it.copy(enabled = !it.enabled) else it })
            }
        }
    }

    fun adjustSelectedDramaClip(startMs: Long, durationMs: Long) {
        _hookState.update { state ->
            val safeTotal = state.sourceDurationMs.coerceAtLeast(15_000L)
            val (s, e) = com.example.data.remote.HookPlannerService.buildDramaShortRange(
                startMs = startMs,
                durationMs = durationMs,
                totalDurationMs = safeTotal,
            )
            if (state.clips.isEmpty()) {
                val manualClip = HookClipPlan(
                    id = "drama_manual_$s",
                    startMs = s,
                    endMs = e,
                    label = "ရွေးချယ်ထားသော ဒရာမာအခန်း",
                    reason = "အပိုင်းမဆက်ဘဲ 9:16 Short ဒေါင်လိုက် ထုတ်မည်",
                    enabled = true,
                )
                state.copy(clips = listOf(manualClip), errorMessage = null)
            } else {
                val activeId = state.clips.firstOrNull { it.enabled }?.id ?: state.clips.first().id
                state.copy(
                    clips = state.clips.map { clip ->
                        if (clip.id == activeId) {
                            clip.copy(startMs = s, endMs = e, enabled = true)
                        } else {
                            clip.copy(enabled = false)
                        }
                    },
                    errorMessage = null,
                )
            }
        }
    }

    fun moveHookClip(fromIndex: Int, toIndex: Int) {
        _hookState.update { state ->
            val list = state.clips.toMutableList()
            if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return@update state
            val moved = list.removeAt(fromIndex)
            list.add(toIndex, moved)
            state.copy(clips = list)
        }
    }

    fun toggleHookEndingCta(enabled: Boolean) {
        _hookState.update { it.copy(endingCtaEnabled = enabled) }
    }

    fun updateHookEndingCtaText(text: String) {
        _hookState.update { it.copy(endingCtaText = text.take(80)) }
    }

    fun selectHookEndingCtaDurationSec(seconds: Int) {
        _hookState.update { it.copy(endingCtaDurationSec = seconds.coerceIn(2, 6)) }
    }

    fun toggleHookShortsSafeCap(enabled: Boolean) {
        _hookState.update { it.copy(shortsSafeCap = enabled) }
    }

    fun selectHookMode(mode: com.example.data.remote.HookMode) {
        _hookState.update { state ->
            val wasSingle = state.hookMode == com.example.data.remote.HookMode.COLD_OPEN ||
                state.hookMode == com.example.data.remote.HookMode.DRAMA_SHORT
            val isColdOpen = mode == com.example.data.remote.HookMode.COLD_OPEN
            val isDramaShort = mode == com.example.data.remote.HookMode.DRAMA_SHORT
            val modeChanged = state.hookMode != mode
            val crossingSingle = wasSingle != (isColdOpen || isDramaShort) || (modeChanged && (isColdOpen || isDramaShort))
            val nextTarget = when {
                isDramaShort -> state.targetMinutes.coerceIn(1, 5).let { if (it > 3) 3 else it }
                mode == com.example.data.remote.HookMode.STORY_SHORT && state.targetMinutes > 3 -> 1
                else -> state.targetMinutes
            }
            state.copy(
                hookMode = mode,
                targetMinutes = nextTarget,
                clips = if (crossingSingle) emptyList() else state.clips,
                planNote = if (crossingSingle) "" else state.planNote,
                outputResult = if (crossingSingle) null else state.outputResult,
                shortsVertical916 = when {
                    isDramaShort -> true
                    else -> state.shortsVertical916
                },
                endingCtaEnabled = when {
                    isColdOpen || isDramaShort -> false
                    wasSingle -> true
                    else -> state.endingCtaEnabled
                },
                shortsSafeCap = when {
                    isColdOpen || isDramaShort -> false
                    wasSingle -> true
                    else -> state.shortsSafeCap
                },
            )
        }
    }

    fun toggleHookShortsVertical(enabled: Boolean) {
        _hookState.update { it.copy(shortsVertical916 = enabled) }
    }

    fun toggleHookPopCaptions(enabled: Boolean) {
        _hookState.update { it.copy(burnPopCaptions = enabled) }
    }

    fun exportHookTrailer() {
        val state = _hookState.value
        val sourceUri = state.sourceUri ?: return
        val enabled = state.clips.filter { it.enabled }
        if (enabled.isEmpty()) {
            _hookState.update { it.copy(errorMessage = "Select at least 1 hook clip.") }
            return
        }
        val isColdOpen = state.hookMode == com.example.data.remote.HookMode.COLD_OPEN
        val isDramaShort = state.hookMode == com.example.data.remote.HookMode.DRAMA_SHORT
        val taskKey = "hook_maker"
        hookJob?.cancel()
        hookJob = viewModelScope.launch {
            val taskPrefix = when {
                isColdOpen -> "Cold-Open Hook"
                isDramaShort -> "Drama Short 9:16"
                else -> "Hook Trailer"
            }
            RecapBackgroundService.updateTask(appContext, taskKey, "$taskPrefix: ${state.sourceTitle.take(24)}")
            _hookState.update {
                it.copy(
                    isExporting = true,
                    exportPercent = 0,
                    statusText = when {
                        isColdOpen -> "Preparing opening hook + full video..."
                        isDramaShort -> "Cutting dramatic scene as 9:16 vertical Short..."
                        else -> "Preparing hook clips..."
                    },
                    errorMessage = null,
                    outputResult = null,
                )
            }
            try {
                val baseTitle = state.sourceTitle.substringBeforeLast('.').ifBlank { "Recap" }
                val hookClip = enabled.first()
                val hookSec = (hookClip.durationMs / 1000L).coerceAtLeast(1L)
                val outTitle = when {
                    isColdOpen -> "${baseTitle}_ColdOpenHook_${hookSec}s"
                    isDramaShort -> "${baseTitle}_DramaShort_${(hookSec / 60L).coerceAtLeast(1L)}m"
                    else -> "${baseTitle}_Hook_${state.targetMinutes}m"
                }
                val ranges = when {
                    isColdOpen -> com.example.data.remote.HookPlannerService.buildColdOpenExportRanges(
                        hookStartMs = hookClip.startMs,
                        hookEndMs = hookClip.endMs,
                        fullDurationMs = state.sourceDurationMs.coerceAtLeast(hookClip.endMs),
                    )
                    isDramaShort -> listOf(
                        com.example.data.remote.HookPlannerService.buildDramaShortRange(
                            startMs = hookClip.startMs,
                            durationMs = hookClip.durationMs,
                            totalDurationMs = state.sourceDurationMs.coerceAtLeast(hookClip.endMs),
                        )
                    )
                    else -> enabled.map { it.startMs to it.endMs }
                }
                val ctaText = if (!isColdOpen && state.endingCtaEnabled) state.endingCtaText.trim() else ""
                val applyShortsCap = !isColdOpen && !isDramaShort && state.shortsSafeCap && state.targetMinutes <= 3
                val exportVertical916 = if (isDramaShort) true else state.shortsVertical916
                val result = FastVideoTools.buildHookTrailer(
                    context = appContext,
                    sourceUri = sourceUri,
                    outputTitle = outTitle,
                    rangesMs = ranges,
                    endingCtaText = ctaText,
                    endingCtaDurationSec = state.endingCtaDurationSec,
                    shortsSafeCap = applyShortsCap,
                    shortsVertical916 = exportVertical916,
                    popCaptionsCues = if (state.burnPopCaptions) state.cues else emptyList(),
                ) { prog ->
                    RecapBackgroundService.updateTask(appContext, taskKey, "$taskPrefix ${prog.percent}%")
                    _hookState.update {
                        it.copy(
                            exportPercent = prog.percent,
                            statusText = "${prog.activeLabel} (${prog.percent}%)",
                        )
                    }
                }
                _hookState.update {
                    it.copy(
                        isExporting = false,
                        exportPercent = 100,
                        statusText = "",
                        outputResult = result,
                    )
                }
            } catch (e: CancellationException) {
                _hookState.update { it.copy(isExporting = false, statusText = "") }
                throw e
            } catch (e: Exception) {
                _hookState.update {
                    it.copy(
                        isExporting = false,
                        statusText = "",
                        errorMessage = e.localizedMessage ?: "Failed to export Hook Trailer.",
                    )
                }
            } finally {
                RecapBackgroundService.finishTask(appContext, taskKey)
            }
        }
    }

    fun cancelHookExport() {
        hookJob?.cancel()
        _hookState.update { it.copy(isExporting = false, isAnalyzing = false, statusText = "") }
    }

    fun resetHookMaker() {
        hookJob?.cancel()
        _hookState.value = HookMakerUiState()
    }

    fun clearHookMessages() {
        _hookState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        sampleRecorder.stop()
        stopAudioPlayback()
        ttsEngine.release()
        deviceTtsClient.release()
    }
}
