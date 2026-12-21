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
import com.example.data.local.VOICE_ENGINE_MINIMAX
import com.example.data.local.VOICE_ENGINE_VOXCPM2
import com.example.data.remote.AssemblyAiService
import com.example.data.remote.BilibiliService
import com.example.data.remote.BilibiliVideoInfo
import com.example.data.remote.GeminiModelOption
import com.example.data.remote.GeminiThumbnailService
import com.example.data.remote.GeminiTranslationService
import com.example.data.remote.ThumbnailGenre
import com.example.data.remote.ThumbnailTextPosition
import com.example.data.remote.TranslationBatchResult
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
import com.example.tts.AudioLoudnessNormalizer
import com.example.tts.EdgeTtsClient
import com.example.tts.EdgeTtsRequest
import com.example.tts.EdgeTtsVoice
import com.example.tts.MiniMaxModel
import com.example.tts.MiniMaxVoiceClient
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
    val isRecordingSample: Boolean = false,
    val recordingSeconds: Int = 0,
    val isTestingVoxCpm: Boolean = false,
    val isTestingEdgeTts: Boolean = false,
    val isCloningMiniMax: Boolean = false,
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
)

data class BilibiliUiState(
    val lastInputUrl: String = "",
    val isFetching: Boolean = false,
    val currentInfo: BilibiliVideoInfo? = null,
    val history: List<BilibiliVideoInfo> = emptyList(),
    val selectedQn: Int = 64,
    val isDownloading: Boolean = false,
    val downloadProgress: Int = 0,
    val downloadStatusText: String = "",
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
    val generatedPosterBitmap: Bitmap? = null,
    val renderedCoverBitmap: Bitmap? = null,
    val selectedGenre: ThumbnailGenre = ThumbnailGenre.MURIM,
    val posterStyle: ThumbnailPosterStyle = ThumbnailPosterStyle.EPIC_DONGHUA,
    val textPosition: ThumbnailTextPosition = ThumbnailTextPosition.TOP_LEFT,
    val suggestedTitles: List<String> = emptyList(),
    val selectedTitle: String = "",
    val bottomHookText: String = "",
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

class RecapViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val dao = RecapDatabase.getInstance(appContext).recapDao()
    val settingsRepo = SettingsRepository(appContext)
    private val settingsRepoRef = settingsRepo
    private val assemblyAiService = AssemblyAiService()
    private val bilibiliService = BilibiliService()
    private val geminiService = GeminiTranslationService()
    private val thumbnailAiService = GeminiThumbnailService()
    private val modelDownloader = NaraModelDownloader(appContext)
    private val ttsEngine = NaraOnnxTtsEngine(modelDownloader)
    private val edgeTtsClient = EdgeTtsClient()
    private val miniMaxClient = MiniMaxVoiceClient()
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

    private val transcriptionJobs = mutableMapOf<Long, Job>()
    private val translationJobs = mutableMapOf<Long, Job>()
    private val voiceJobs = mutableMapOf<Long, Job>()
    private val renderJobs = mutableMapOf<Long, Job>()
    private val activeRenderers = mutableMapOf<Long, OnDeviceVideoRenderer>()
    private val ttsMutex = Mutex()
    private var frameExtractJob: Job? = null
    private var thumbnailPreviewJob: Job? = null
    private var episodeSplitJob: Job? = null
    private var combineClipsJob: Job? = null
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

    fun saveApiKeys(assemblyKey: String, geminiKey: String) {
        viewModelScope.launch {
            settingsRepo.saveApiKeys(assemblyKey, geminiKey)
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

    fun testGeminiKey(key: String) {
        viewModelScope.launch {
            _keyTestState.update { it.copy(geminiTesting = true, geminiResult = null, geminiSuccess = null) }
            val res = geminiService.verifyAndFetchModels(key)
            res.onSuccess { models ->
                _sharedGeminiModels.value = models
            }
            _keyTestState.update {
                it.copy(
                    geminiTesting = false,
                    geminiSuccess = res.isSuccess,
                    geminiResult = res.fold(
                        onSuccess = { models -> "Verified (${models.size} models available)" },
                        onFailure = { err -> err.localizedMessage ?: "Verification failed" }
                    )
                )
            }
        }
    }

    // ==================== Step 1: Video Import ====================

    fun resetImportState(isSubtitleMode: Boolean = false) {
        _importState.value = ImportUiState(isSubtitleMode = isSubtitleMode)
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
                val audioFile = AudioExtractor.extractAudio(
                    videoFile = File(project.videoPath),
                    outputDir = projectDir,
                ) { pct ->
                    RecapBackgroundService.updateTask(appContext, taskKey, "Transcribing $shortName • Audio $pct%")
                    updateTranscriptionState(projectId) {
                        it.copy(statusMessage = "Extracting audio... $pct%")
                    }
                }

                RecapBackgroundService.updateTask(appContext, taskKey, "Uploading audio: $shortName")
                updateTranscriptionState(projectId) {
                    it.copy(
                        activeStage = TranscriptionStage.PLAN,
                        statusMessage = "Uploading audio to AssemblyAI...",
                    )
                }

                val uploadUrl = assemblyAiService.uploadAudio(apiKey, audioFile) { pct ->
                    RecapBackgroundService.updateTask(appContext, taskKey, "Uploading $shortName • $pct%")
                    updateTranscriptionState(projectId) {
                        it.copy(statusMessage = "Uploading audio... $pct%")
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
                transcriptionJobs.remove(projectId)
                RecapBackgroundService.finishTask(appContext, taskKey)
            }
        }
        transcriptionJobs[projectId] = job
    }

    fun cancelTranscription(projectId: Long) {
        transcriptionJobs.remove(projectId)?.cancel()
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
            val apiKey = settingsRepo.getCurrentSettings().geminiApiKey
            if (apiKey.isBlank()) {
                updateTranslationState(projectId) {
                    it.copy(errorMessage = "Enter your GEMINI_API_KEY in Settings to refresh live models.")
                }
                return@launch
            }
            updateTranslationState(projectId) { it.copy(isRefreshingModels = true, errorMessage = null) }
            val result = geminiService.verifyAndFetchModels(apiKey)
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

    fun startAutoTranslation(projectId: Long) {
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

                val apiKey = settingsRepo.getCurrentSettings().geminiApiKey
                if (apiKey.isBlank()) {
                    error("GEMINI_API_KEY is missing. Please add it in Settings.")
                }

                val targetLang = TargetLanguage.valueOf(project.targetLanguage)
                val style = TranslationStyle.valueOf(project.translationStyle)
                val partSize = GeminiTranslationService.partSizeFor(style)

                // Exact per-line resume: skips every already-clean line even inside a half-finished part!
                val missingBatches = GeminiTranslationService.findContiguousMissingBatches(
                    segments = segments,
                    targetLanguage = targetLang,
                    maxBatchSize = partSize,
                )
                val alreadyCleanCount = segments.size - missingBatches.sumOf { it.size }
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
                        if (s.translatedText.isNotBlank()) {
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
                            apiKey = apiKey,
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
                        matched == 0 || (batchIds.size > GeminiTranslationService.SUB_BATCH_FALLBACK_SIZE && matched < (batchIds.size * 0.8))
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
                        if (batchIds.size > GeminiTranslationService.SUB_BATCH_FALLBACK_SIZE) true else throw e
                    }

                    if (failedOrIncomplete) {
                        val subBatches = batchIds.chunked(GeminiTranslationService.SUB_BATCH_FALLBACK_SIZE)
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
                                    apiKey = apiKey,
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

                val latest = dao.getProject(projectId) ?: project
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
                        infoMessage = "Translation completed with Gemini (${segments.size} segments).",
                    )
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
                dao.getProject(projectId)?.let { p ->
                    dao.updateProject(
                        p.copy(
                            step3Status = if (isOffline || isTimeout || latestSavedCount > 0) StepStatus.READY.name else StepStatus.ERROR.name,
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
                            isTimeout -> "Gemini တုံ့ပြန်ချိန် 60s ကျော်သွားပါတယ် — ပြန်နှိပ်ရင် $latestSavedCount / $totalSegmentCount နေရာကနေ ဆက်ဘာသာပြန်ပေးပါမယ်။"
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
        viewModelScope.launch {
            _voiceOverState.update { it.copy(errorMessage = null, infoMessage = null) }
            try {
                modelDownloader.downloadVoice(profile) { progress ->
                    _voiceOverState.update { it.copy(downloadProgress = progress) }
                }
                refreshInstalledVoices()
                _voiceOverState.update {
                    it.copy(
                        downloadProgress = null,
                        infoMessage = "${profile.displayName} (${profile.id}) ONNX voice pack ready.",
                    )
                }
            } catch (e: CancellationException) {
                _voiceOverState.update { it.copy(downloadProgress = null) }
                throw e
            } catch (e: Exception) {
                _voiceOverState.update {
                    it.copy(
                        downloadProgress = null,
                        errorMessage = e.localizedMessage ?: "Voice download failed.",
                    )
                }
            }
        }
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

    fun previewVoiceSample(projectId: Long, voiceId: String, speed: Float) {
        viewModelScope.launch {
            try {
                if (!modelDownloader.isVoiceInstalled(voiceId)) {
                    error("Download ${VoiceProfile.byId(voiceId).displayName} ONNX pack first.")
                }
                val sampleFile = File(appContext.cacheDir, "preview_${voiceId}.wav")
                val sampleText = "မင်္ဂလာပါ။ ကျွန်တော်တို့ ရုပ်ရှင်ဇာတ်လမ်းအကျဉ်းကို စတင်ကြည့်ရှုကြပါစို့။"
                updateVoiceOverProjectState(projectId) {
                    it.copy(generationProgressText = "Synthesizing preview on CPU...", errorMessage = null)
                }
                ttsMutex.withLock {
                    ttsEngine.synthesizeToWav(sampleText, voiceId, speed, sampleFile)
                }
                updateVoiceOverProjectState(projectId) { it.copy(generationProgressText = "") }
                togglePlayAudio(sampleFile.absolutePath)
            } catch (e: Exception) {
                updateVoiceOverProjectState(projectId) {
                    it.copy(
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

    fun saveMiniMaxConfig(apiKey: String, model: String, voiceId: String) {
        viewModelScope.launch {
            settingsRepo.saveMiniMaxConfig(apiKey, model, voiceId)
        }
    }

    fun importMiniMaxReferenceSample(projectId: Long, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val displayName = resolveUriDisplayName(uri).ifBlank { "minimax_sample.mp3" }
                val ext = displayName.substringAfterLast('.', "mp3")
                    .lowercase()
                    .takeIf { it in setOf("mp3", "m4a", "wav") }
                    ?: "mp3"
                val samplesDir = File(appContext.filesDir, "voice_samples").apply { mkdirs() }
                val dest = File(samplesDir, "minimax_ref.$ext")
                samplesDir.listFiles()?.forEach { old ->
                    if (old.name.startsWith("minimax_ref.") && old.absolutePath != dest.absolutePath) {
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
                if (dest.length() > 20L * 1024L * 1024L) {
                    dest.delete()
                    error("MiniMax audio sample must be 20 MB or smaller.")
                }
                settingsRepo.saveMiniMaxRefAudio(dest.absolutePath, displayName)
                val durSec = VoxCpm2Client.readAudioDurationMs(dest) / 1000f
                val durLabel = if (durSec > 0f) String.format(java.util.Locale.US, " (%.1fs)", durSec) else ""
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        errorMessage = null,
                        infoMessage = "MiniMax reference sample loaded: $displayName$durLabel",
                    )
                }
            } catch (e: Exception) {
                updateVoiceOverProjectState(projectId) {
                    it.copy(errorMessage = e.localizedMessage ?: "Could not import MiniMax audio sample.")
                }
            }
        }
    }

    fun clearMiniMaxReferenceSample() {
        viewModelScope.launch(Dispatchers.IO) {
            stopAudioPlayback()
            val current = settingsRepo.getCurrentSettings().minimaxRefAudioPath
            if (current.isNotBlank()) {
                runCatching { File(current).delete() }
            }
            settingsRepo.saveMiniMaxRefAudio("", "")
        }
    }

    fun cloneMiniMaxVoice(projectId: Long) {
        viewModelScope.launch {
            try {
                val s = settingsRepo.getCurrentSettings()
                if (s.minimaxApiKey.isBlank()) {
                    error("MiniMax API Key ထည့်ပေးပါ။")
                }
                val refFile = s.minimaxRefAudioPath.takeIf { it.isNotBlank() }?.let { File(it) }
                    ?.takeIf { it.exists() && it.length() > 1024L }
                    ?: error("Reference audio sample (10s–5m MP3/M4A/WAV) အရင်ရွေးပေးပါ။")

                _voiceOverState.update { it.copy(isCloningMiniMax = true) }
                updateVoiceOverProjectState(projectId) { it.copy(errorMessage = null, infoMessage = null) }

                val fileId = miniMaxClient.uploadVoiceSample(s.minimaxApiKey, refFile)
                val label = s.minimaxRefAudioName.substringBeforeLast('.').ifBlank { "recapvoice" }
                val newVoiceId = MiniMaxVoiceClient.buildSafeVoiceId(label)
                val clonedId = miniMaxClient.cloneVoice(s.minimaxApiKey, fileId, newVoiceId)
                settingsRepo.saveMiniMaxClonedVoiceId(clonedId)

                _voiceOverState.update { it.copy(isCloningMiniMax = false) }
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        errorMessage = null,
                        infoMessage = "MiniMax voice cloned! voice_id: $clonedId",
                    )
                }
            } catch (e: CancellationException) {
                _voiceOverState.update { it.copy(isCloningMiniMax = false) }
                throw e
            } catch (e: Exception) {
                _voiceOverState.update { it.copy(isCloningMiniMax = false) }
                updateVoiceOverProjectState(projectId) {
                    it.copy(errorMessage = e.localizedMessage ?: "MiniMax voice clone failed.")
                }
            }
        }
    }

    fun previewMiniMaxVoice(projectId: Long) {
        viewModelScope.launch {
            try {
                val s = settingsRepo.getCurrentSettings()
                val model = MiniMaxModel.byId(s.minimaxModel)
                val refFile = s.minimaxRefAudioPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = true,
                        generationProgressText = "Generating MiniMax preview (${model.label})...",
                        errorMessage = null,
                        infoMessage = null,
                    )
                }
                val sampleFile = File(appContext.cacheDir, "preview_minimax.wav")
                val sampleText = "မင်္ဂလာပါ။ ကျွန်တော်တို့ ရုပ်ရှင်ဇာတ်လမ်းအကျဉ်းကို စတင်ကြည့်ရှုကြပါစို့။"
                miniMaxClient.synthesizeToWav(
                    apiKey = s.minimaxApiKey,
                    model = model.id,
                    voiceId = s.minimaxVoiceId,
                    text = sampleText,
                    outputWavFile = sampleFile,
                    normalizeLoudness = s.normalizeVoiceLoudness,
                    sampleFileForAutoReclone = refFile,
                )
                updateVoiceOverProjectState(projectId) {
                    it.copy(
                        isGenerating = false,
                        generationProgressText = "",
                        infoMessage = "MiniMax preview ready (${model.label}).",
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
                        errorMessage = e.localizedMessage ?: "MiniMax preview failed.",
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
                val segments = dao.getSegments(projectId)
                if (segments.isEmpty()) error("No segments found.")
                val currentSettings = settingsRepo.getCurrentSettings()
                val skipExisting = currentSettings.skipExistingVoiceClips && !forceRegenerate
                val normalizeLoudness = currentSettings.normalizeVoiceLoudness
                val shortName = project.name.take(24)

                val voiceDir = File(File(project.videoPath).parentFile ?: appContext.filesDir, "voiceovers").apply {
                    mkdirs()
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

                        val semaphore = Semaphore(3)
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

                    VOICE_ENGINE_MINIMAX -> {
                        val apiKey = currentSettings.minimaxApiKey.trim()
                        val model = MiniMaxModel.byId(currentSettings.minimaxModel)
                        val voiceId = currentSettings.minimaxVoiceId.trim()
                        if (apiKey.isBlank()) error("MiniMax API Key ထည့်ပေးပါ။")
                        if (voiceId.isBlank()) error("Cloned voice_id မရှိသေးပါ။ အရင် Clone လုပ်ပေးပါ။")
                        val refFile = currentSettings.minimaxRefAudioPath.takeIf { it.isNotBlank() }
                            ?.let { File(it) }?.takeIf { it.exists() }
                        val miniMaxKey = "minimax:${model.id}:$voiceId"
                        val toProcess = segments.filter { seg ->
                            val text = seg.translatedText.ifBlank { seg.sourceText }.trim()
                            if (text.isBlank()) return@filter false
                            if (!skipExisting) return@filter true
                            val existingValid = seg.voiceIdUsed == miniMaxKey &&
                                seg.voiceAudioPath.isNotBlank() &&
                                File(seg.voiceAudioPath).let { it.exists() && it.length() > 100L }
                            !existingValid
                        }
                        val alreadyDone = segments.size - toProcess.size

                        RecapBackgroundService.updateTask(appContext, taskKey, "MiniMax: $shortName (${model.label})")
                        dao.updateProject(project.copy(step4Status = StepStatus.IN_PROGRESS.name))
                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                isGenerating = true,
                                currentSegmentIndex = alreadyDone,
                                totalSegments = segments.size,
                                generationProgressText = "MiniMax (${model.label}) • Starting synthesis...",
                                errorMessage = null,
                                infoMessage = null,
                            )
                        }

                        val semaphore = Semaphore(2)
                        val completedCounter = AtomicInteger(alreadyDone)
                        val generatedCounter = AtomicInteger(0)

                        coroutineScope {
                            toProcess.map { seg ->
                                async(Dispatchers.IO) {
                                    semaphore.withPermit {
                                        currentCoroutineContext().ensureActive()
                                        val textToSpeak = seg.translatedText.ifBlank { seg.sourceText }.trim()
                                        val wavFile = File(voiceDir, "seg_${seg.id}_minimax.wav")
                                        val durationMs = try {
                                            miniMaxClient.synthesizeToWav(
                                                apiKey = apiKey,
                                                model = model.id,
                                                voiceId = voiceId,
                                                text = textToSpeak,
                                                outputWavFile = wavFile,
                                                normalizeLoudness = normalizeLoudness,
                                                sampleFileForAutoReclone = refFile,
                                            )
                                        } catch (ce: CancellationException) {
                                            throw ce
                                        } catch (_: Exception) {
                                            delay(600L)
                                            currentCoroutineContext().ensureActive()
                                            miniMaxClient.synthesizeToWav(
                                                apiKey = apiKey,
                                                model = model.id,
                                                voiceId = voiceId,
                                                text = textToSpeak,
                                                outputWavFile = wavFile,
                                                normalizeLoudness = normalizeLoudness,
                                                sampleFileForAutoReclone = refFile,
                                            )
                                        }
                                        dao.updateSegment(
                                            seg.copy(
                                                voiceAudioPath = wavFile.absolutePath,
                                                voiceDurationMs = durationMs,
                                                voiceIdUsed = miniMaxKey,
                                            )
                                        )
                                        val doneNow = completedCounter.incrementAndGet()
                                        generatedCounter.incrementAndGet()
                                        RecapBackgroundService.updateTask(
                                            appContext,
                                            taskKey,
                                            "MiniMax $shortName • $doneNow/${segments.size}",
                                        )
                                        updateVoiceOverProjectState(projectId) {
                                            it.copy(
                                                currentSegmentIndex = doneNow,
                                                totalSegments = segments.size,
                                                generationProgressText =
                                                    "MiniMax (${model.label}) • $doneNow/${segments.size} (1.0x • leveled)...",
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
                                generationProgressText = "MiniMax ready ($genCount new, $alreadyDone skipped • 1.0x leveled)",
                                infoMessage = "All voiceovers synthesized with MiniMax (${model.label}).",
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

                        updateVoiceOverProjectState(projectId) {
                            it.copy(
                                isGenerating = true,
                                currentSegmentIndex = 0,
                                totalSegments = segments.size,
                                generationProgressText = "Waiting for local TTS engine...",
                                errorMessage = null,
                                infoMessage = null,
                            )
                        }

                        var skipped = 0
                        var generated = 0
                        segments.forEachIndexed { idx, seg ->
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
                                RecapBackgroundService.updateTask(
                                    appContext,
                                    taskKey,
                                    "Voice Over $shortName • ${idx + 1}/${segments.size}",
                                )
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
                    _voiceOverState.update { it.copy(playingAudioPath = null) }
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
                it.copy(errorMessage = err.localizedMessage ?: "Cannot play audio file.")
            }
        }
    }

    fun stopAudioPlayback() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        _voiceOverState.update { it.copy(playingAudioPath = null) }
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
                val offsetIndex = if (replaceExisting) 0 else current.photoOverlays.size
                val item = PhotoOverlayItem(
                    id = "photo_${System.currentTimeMillis()}",
                    path = dest.absolutePath,
                    name = name,
                    centerX = 0.25f + (offsetIndex * 0.08f).coerceAtMost(0.4f),
                    centerY = 0.24f + (offsetIndex * 0.06f).coerceAtMost(0.4f),
                    sizeFraction = 0.28f,
                    opacity = 1.0f,
                )
                val nextPhotos = if (replaceExisting) listOf(item) else current.photoOverlays + item
                settingsRepo.saveRenderStudioConfigJson(
                    current.copy(
                        photoOverlays = nextPhotos,
                        watermark = current.watermark.copy(logoEnabled = true),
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
                val info = bilibiliService.fetchVideoInfo(url)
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
                        errorMessage = e.localizedMessage ?: "Failed to fetch Bilibili link.",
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

    fun selectBilibiliQuality(qn: Int) {
        _bilibiliState.update { it.copy(selectedQn = qn) }
    }

    fun downloadSelectedBilibiliPages() {
        val current = _bilibiliState.value
        val info = current.currentInfo ?: return
        val pages = info.pages.filter { it.selected }
        if (pages.isEmpty()) return

        viewModelScope.launch {
            _bilibiliState.update {
                it.copy(
                    isDownloading = true,
                    downloadProgress = 0,
                    downloadStatusText = "Starting Bilibili download...",
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            try {
                pages.forEachIndexed { idx, page ->
                    bilibiliService.downloadPageToGallery(
                        context = appContext,
                        info = info,
                        page = page,
                        qn = current.selectedQn,
                    ) { pct ->
                        _bilibiliState.update {
                            it.copy(
                                downloadProgress = pct,
                                downloadStatusText = "Downloading part ${idx + 1}/${pages.size}: $pct%",
                            )
                        }
                    }
                }
                _bilibiliState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 100,
                        infoMessage = "Saved ${pages.size} video part(s) to Movies/RecapStudio.",
                    )
                }
            } catch (e: CancellationException) {
                _bilibiliState.update { it.copy(isDownloading = false) }
                throw e
            } catch (e: Exception) {
                _bilibiliState.update {
                    it.copy(
                        isDownloading = false,
                        errorMessage = e.localizedMessage ?: "Bilibili download failed.",
                    )
                }
            }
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
            try {
                val saved = FastVideoTools.splitVideoIntoEpisodes(
                    context = appContext,
                    sourceUri = probe.uri,
                    baseTitle = title.ifBlank { probe.displayName },
                    sourceSizeBytes = probe.fileSizeBytes,
                    rangesMs = rangesMs,
                ) { prog ->
                    _episodeState.update { it.copy(transferProgress = prog) }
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
            try {
                val output = FastVideoTools.combineVideos(
                    context = appContext,
                    clips = clips,
                    outputTitle = desiredName,
                ) { prog ->
                    _combineState.update { it.copy(transferProgress = prog) }
                }
                _combineState.update {
                    it.copy(
                        isCombining = false,
                        result = output,
                        infoMessage = "Combined ${clips.size} clips and saved to Movies/RecapStudio.",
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
            _thumbnailState.update { it.copy(errorMessage = null, infoMessage = null) }
            try {
                val probe = VideoMetadataHelper.probeVideo(appContext, uri)
                val firstThumb = probe.previewThumbnail
                _thumbnailState.update { prev ->
                    val nextRefs = if (firstThumb != null) {
                        (prev.referencePhotos + firstThumb).takeLast(4)
                    } else prev.referencePhotos
                    prev.copy(
                        sourceBitmap = firstThumb,
                        referencePhotos = nextRefs,
                        isVideoSource = true,
                        sourceDurationMs = probe.durationMs,
                        durationLabel = VideoMetadataHelper.formatDuration(probe.durationMs.coerceAtLeast(1000L)),
                        currentPositionMs = (probe.durationMs / 4L).coerceAtLeast(0L),
                        sourceUri = uri,
                    )
                }
            } catch (e: Exception) {
                _thumbnailState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Could not load video frame.")
                }
            }
        }
    }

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
                )
            }
            _thumbnailState.update { it.copy(renderedCoverBitmap = rendered) }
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
            val apiKey = settingsRepo.getCurrentSettings().geminiApiKey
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
                thumbnailAiService.generate15Titles(apiKey, photos, current.selectedGenre)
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

            // Run 3D Donghua Poster + YouTube Title/Description in parallel
            val posterDeferred = async {
                runCatching {
                    thumbnailAiService.generate3dDonghuaPosterResult(apiKey, photos, current.selectedGenre, chosenTitle)
                }
            }
            val metaDeferred = async {
                runCatching {
                    thumbnailAiService.generateYoutubeMetadata(apiKey, photos, current.selectedGenre, chosenTitle)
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
                    youtubeTitle = metaRes.getOrNull()?.title ?: chosenTitle,
                    youtubeDescription = metaRes.getOrNull()?.description ?: prev.youtubeDescription,
                    errorMessage = if (posterRes.isFailure) {
                        "AI Poster ဖန်တီးမရပါ: ${posterErr ?: "image model error"}"
                    } else {
                        null
                    },
                    infoMessage = when {
                        posterRes.isSuccess && metaRes.isSuccess -> "ခေါင်းစဉ် ၁၅ ခု၊ 3D Donghua Poster အသစ်$engineSuffix နဲ့ YouTube Title/Description အားလုံး အဆင်သင့်ဖြစ်ပါပြီ။"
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

    fun regenerateThumbnailPoster() {
        val current = _thumbnailState.value
        val photos = current.referencePhotos.ifEmpty { listOfNotNull(current.sourceBitmap) }
        if (photos.isEmpty()) return
        viewModelScope.launch {
            val apiKey = settingsRepo.getCurrentSettings().geminiApiKey
            if (apiKey.isBlank()) {
                _thumbnailState.update { it.copy(errorMessage = "GEMINI_API_KEY မရှိသေးပါ။") }
                return@launch
            }
            _thumbnailState.update { it.copy(isGeneratingPoster = true, errorMessage = null) }
            val res = runCatching {
                thumbnailAiService.generate3dDonghuaPosterResult(
                    apiKey,
                    photos,
                    current.selectedGenre,
                    current.selectedTitle.ifBlank { "Epic Donghua Recap" },
                )
            }
            _thumbnailState.update { prev ->
                res.fold(
                    onSuccess = { posterResult ->
                        val engineSuffix = if (posterResult.usedFreeFallback) " (Free Flux AI)" else ""
                        prev.copy(
                            isGeneratingPoster = false,
                            generatedPosterBitmap = posterResult.bitmap,
                            renderedCoverBitmap = null,
                            infoMessage = "3D Donghua Poster အသစ်$engineSuffix ဖန်တီးပြီးပါပြီ။",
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
            val apiKey = settingsRepo.getCurrentSettings().geminiApiKey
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
                    current.selectedTitle.ifBlank { "Epic Donghua Recap" },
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
                    )
                }
                FastVideoTools.saveThumbnailBitmapToGallery(
                    context = appContext,
                    bitmap = rendered,
                    title = headline.take(24).ifBlank { "RecapCover" },
                )
                _thumbnailState.update {
                    it.copy(
                        isBusy = false,
                        renderedCoverBitmap = rendered,
                        textPosition = position,
                        posterStyle = style,
                        bottomHookText = bottomHookText,
                        infoMessage = "Epic Donghua Thumbnail ကို Pictures/RecapStudio ထဲသို့ သိမ်းပြီးပါပြီ။",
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

    override fun onCleared() {
        super.onCleared()
        sampleRecorder.stop()
        stopAudioPlayback()
        ttsEngine.release()
    }
}
