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
import com.example.data.local.ProjectEntity
import com.example.data.local.ProjectSegmentCount
import com.example.data.local.RecapDatabase
import com.example.data.local.SegmentEntity
import com.example.data.local.SettingsRepository
import com.example.data.local.StepStatus
import com.example.data.local.SyncMode
import com.example.data.local.TargetLanguage
import com.example.data.local.TranslationMode
import com.example.data.local.TranslationStyle
import com.example.data.remote.AssemblyAiService
import com.example.data.remote.BilibiliService
import com.example.data.remote.BilibiliVideoInfo
import com.example.data.remote.GeminiModelOption
import com.example.data.remote.GeminiTranslationService
import com.example.media.AudioExtractor
import com.example.media.FastVideoTools
import com.example.media.OnDeviceVideoRenderer
import com.example.media.RenderProgress
import com.example.media.SubtitleCue
import com.example.media.VideoMetadataHelper
import com.example.media.VideoProbeResult
import com.example.tts.NaraModelDownloader
import com.example.tts.NaraOnnxTtsEngine
import com.example.tts.VoiceDownloadProgress
import com.example.tts.VoiceProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class TranscriptionStage(val label: String) {
    EXTRACT("Extract"),
    PLAN("Plan"),
    TRANSCRIBE("Transcribe"),
    MERGE("Merge"),
}

data class ImportUiState(
    val isProbing: Boolean = false,
    val probeResult: VideoProbeResult? = null,
    val projectName: String = "",
    val betterMode: Boolean = false,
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
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

data class RenderUiState(
    val isRendering: Boolean = false,
    val progress: RenderProgress = RenderProgress(0, ""),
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
    val isSplitting: Boolean = false,
    val currentPart: Int = 0,
    val totalParts: Int = 0,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

data class CombineClipsUiState(
    val clips: List<VideoProbeResult> = emptyList(),
    val isCombining: Boolean = false,
    val progress: Int = 0,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

data class ThumbnailMakerUiState(
    val sourceBitmap: Bitmap? = null,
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
    private val modelDownloader = NaraModelDownloader(appContext)
    private val ttsEngine = NaraOnnxTtsEngine(modelDownloader)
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

    private val _transcriptionState = MutableStateFlow(TranscriptionUiState())
    val transcriptionState: StateFlow<TranscriptionUiState> = _transcriptionState.asStateFlow()

    private val _translationState = MutableStateFlow(
        TranslationUiState(availableModels = geminiService.defaultModels)
    )
    val translationState: StateFlow<TranslationUiState> = _translationState.asStateFlow()

    private val _voiceOverState = MutableStateFlow(VoiceOverUiState())
    val voiceOverState: StateFlow<VoiceOverUiState> = _voiceOverState.asStateFlow()

    private val _renderState = MutableStateFlow(RenderUiState())
    val renderState: StateFlow<RenderUiState> = _renderState.asStateFlow()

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

    private var transcriptionJob: Job? = null
    private var translationJob: Job? = null
    private var voiceJob: Job? = null
    private var renderJob: Job? = null
    private var frameExtractJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null

    init {
        refreshInstalledVoices()
    }

    fun observeProject(projectId: Long) = dao.observeProject(projectId)
    fun observeSegments(projectId: Long) = dao.observeSegments(projectId)

    // ==================== Settings & Keys ====================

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
                _translationState.update { it.copy(availableModels = models) }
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

    fun resetImportState() {
        _importState.value = ImportUiState()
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
                val newProject = ProjectEntity(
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
                )
                val id = dao.insertProject(newProject)
                _importState.update { it.copy(isCopying = false, copyProgress = 100) }
                onCreated(id)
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
        viewModelScope.launch {
            dao.deleteProjectById(project.id)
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
        if (transcriptionJob?.isActive == true) return
        transcriptionJob = viewModelScope.launch {
            val timerJob = launch {
                var sec = 0
                while (true) {
                    _transcriptionState.update { it.copy(elapsedSeconds = sec) }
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

                dao.updateProject(project.copy(step2Status = StepStatus.IN_PROGRESS.name))
                _transcriptionState.value = TranscriptionUiState(
                    isRunning = true,
                    activeStage = TranscriptionStage.EXTRACT,
                    statusMessage = "Extracting audio track locally...",
                )

                val projectDir = File(project.videoPath).parentFile ?: appContext.filesDir
                val audioFile = AudioExtractor.extractAudio(
                    videoFile = File(project.videoPath),
                    outputDir = projectDir,
                ) { pct ->
                    _transcriptionState.update {
                        it.copy(statusMessage = "Extracting audio... $pct%")
                    }
                }

                _transcriptionState.update {
                    it.copy(
                        activeStage = TranscriptionStage.PLAN,
                        statusMessage = "Uploading audio to AssemblyAI...",
                    )
                }

                val uploadUrl = assemblyAiService.uploadAudio(apiKey, audioFile) { pct ->
                    _transcriptionState.update {
                        it.copy(statusMessage = "Uploading audio... $pct%")
                    }
                }

                _transcriptionState.update {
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
                    _transcriptionState.update { it.copy(statusMessage = statusMsg) }
                }

                _transcriptionState.update {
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

                _transcriptionState.update {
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
                _transcriptionState.update {
                    it.copy(isRunning = false, statusMessage = "Cancelled")
                }
                throw e
            } catch (e: Exception) {
                dao.getProject(projectId)?.let { p ->
                    dao.updateProject(p.copy(step2Status = StepStatus.ERROR.name))
                }
                _transcriptionState.update {
                    it.copy(
                        isRunning = false,
                        errorMessage = e.localizedMessage ?: "Transcription failed.",
                    )
                }
            } finally {
                timerJob.cancel()
            }
        }
    }

    fun cancelTranscription() {
        transcriptionJob?.cancel()
        transcriptionJob = null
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

    fun refreshGeminiModels() {
        viewModelScope.launch {
            val apiKey = settingsRepo.getCurrentSettings().geminiApiKey
            if (apiKey.isBlank()) {
                _translationState.update {
                    it.copy(errorMessage = "Enter your GEMINI_API_KEY in Settings to refresh live models.")
                }
                return@launch
            }
            _translationState.update { it.copy(isRefreshingModels = true, errorMessage = null) }
            val result = geminiService.verifyAndFetchModels(apiKey)
            result.fold(
                onSuccess = { list ->
                    _translationState.update {
                        it.copy(
                            isRefreshingModels = false,
                            availableModels = list,
                            infoMessage = "Refreshed ${list.size} Gemini models",
                        )
                    }
                },
                onFailure = { err ->
                    _translationState.update {
                        it.copy(
                            isRefreshingModels = false,
                            errorMessage = err.localizedMessage ?: "Could not fetch Gemini models.",
                        )
                    }
                }
            )
        }
    }

    fun generateManualPrompt(project: ProjectEntity, segments: List<SegmentEntity>): String {
        val lang = TargetLanguage.valueOf(project.targetLanguage)
        val style = TranslationStyle.valueOf(project.translationStyle)
        val prompt = geminiService.buildManualPrompt(segments, lang, style)
        _translationState.update { it.copy(manualPromptPreview = prompt) }
        return prompt
    }

    fun applyManualJson(projectId: Long, rawJson: String) {
        viewModelScope.launch {
            try {
                val segments = dao.getSegments(projectId)
                if (segments.isEmpty()) error("No transcript segments available.")
                val parsed = geminiService.parseTranslatedJson(rawJson, 0, segments.size)
                if (parsed.isEmpty()) error("Could not recognize translated items in JSON.")

                segments.forEachIndexed { idx, seg ->
                    val translated = parsed[idx + 1]
                    if (!translated.isNullOrBlank()) {
                        dao.updateSegment(seg.copy(translatedText = translated))
                    }
                }
                val project = dao.getProject(projectId)
                if (project != null) {
                    dao.updateProject(
                        project.copy(
                            step3Status = StepStatus.COMPLETED.name,
                            step4Status = if (project.step4Status == StepStatus.LOCKED.name) StepStatus.READY.name else project.step4Status,
                            updatedAt = System.currentTimeMillis(),
                        )
                    )
                }
                _translationState.update {
                    it.copy(
                        errorMessage = null,
                        infoMessage = "Applied ${parsed.size} manual translations.",
                    )
                }
            } catch (e: Exception) {
                _translationState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Invalid JSON format.")
                }
            }
        }
    }

    fun startAutoTranslation(projectId: Long) {
        if (translationJob?.isActive == true) return
        translationJob = viewModelScope.launch {
            try {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                val segments = dao.getSegments(projectId)
                if (segments.isEmpty()) error("No transcript segments to translate.")

                val apiKey = settingsRepo.getCurrentSettings().geminiApiKey
                if (apiKey.isBlank()) {
                    error("GEMINI_API_KEY is missing. Please add it in Settings.")
                }

                dao.updateProject(project.copy(step3Status = StepStatus.IN_PROGRESS.name))
                val targetLang = TargetLanguage.valueOf(project.targetLanguage)
                val style = TranslationStyle.valueOf(project.translationStyle)
                val batchSize = 20
                var doneCount = 0

                _translationState.update {
                    it.copy(
                        isRunning = true,
                        progressText = "Translating 0 / ${segments.size} segments...",
                        errorMessage = null,
                        infoMessage = null,
                    )
                }

                val batches = segments.chunked(batchSize)
                var offset = 0
                for (batch in batches) {
                    val map = geminiService.translateBatch(
                        apiKey = apiKey,
                        segments = batch,
                        startIndexOffset = offset,
                        targetLanguage = targetLang,
                        style = style,
                        selectedModelId = project.translationModel,
                        availableModels = _translationState.value.availableModels,
                    )

                    batch.forEachIndexed { localIdx, seg ->
                        val oneBased = offset + localIdx + 1
                        val translated = map[oneBased]
                        if (!translated.isNullOrBlank()) {
                            dao.updateSegment(seg.copy(translatedText = translated))
                        }
                    }
                    offset += batch.size
                    doneCount += batch.size
                    _translationState.update {
                        it.copy(progressText = "Translated $doneCount / ${segments.size} segments...")
                    }
                }

                val latest = dao.getProject(projectId) ?: project
                dao.updateProject(
                    latest.copy(
                        step3Status = StepStatus.COMPLETED.name,
                        step4Status = if (latest.step4Status == StepStatus.LOCKED.name) StepStatus.READY.name else latest.step4Status,
                        updatedAt = System.currentTimeMillis(),
                    )
                )

                _translationState.update {
                    it.copy(
                        isRunning = false,
                        progressText = "Completed (${segments.size} segments)",
                        infoMessage = "Translation completed with Gemini.",
                    )
                }
            } catch (e: CancellationException) {
                dao.getProject(projectId)?.let { p ->
                    if (p.step3Status == StepStatus.IN_PROGRESS.name) {
                        dao.updateProject(p.copy(step3Status = StepStatus.READY.name))
                    }
                }
                _translationState.update { it.copy(isRunning = false, progressText = "Cancelled") }
                throw e
            } catch (e: Exception) {
                dao.getProject(projectId)?.let { p ->
                    dao.updateProject(p.copy(step3Status = StepStatus.ERROR.name))
                }
                _translationState.update {
                    it.copy(
                        isRunning = false,
                        errorMessage = e.localizedMessage ?: "Translation failed.",
                    )
                }
            }
        }
    }

    fun updateSegmentTranslatedText(segment: SegmentEntity, newText: String) {
        viewModelScope.launch {
            dao.updateSegment(segment.copy(translatedText = newText))
        }
    }

    fun clearTranslationMessages() {
        _translationState.update { it.copy(errorMessage = null, infoMessage = null) }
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

    fun previewVoiceSample(voiceId: String, speed: Float) {
        viewModelScope.launch {
            try {
                if (!modelDownloader.isVoiceInstalled(voiceId)) {
                    error("Download ${VoiceProfile.byId(voiceId).displayName} ONNX pack first.")
                }
                val sampleFile = File(appContext.cacheDir, "preview_${voiceId}.wav")
                val sampleText = "မင်္ဂလာပါ။ ကျွန်တော်တို့ ရုပ်ရှင်ဇာတ်လမ်းအကျဉ်းကို စတင်ကြည့်ရှုကြပါစို့။"
                _voiceOverState.update {
                    it.copy(generationProgressText = "Synthesizing preview on CPU...", errorMessage = null)
                }
                ttsEngine.synthesizeToWav(sampleText, voiceId, speed, sampleFile)
                _voiceOverState.update { it.copy(generationProgressText = "") }
                togglePlayAudio(sampleFile.absolutePath)
            } catch (e: Exception) {
                _voiceOverState.update {
                    it.copy(
                        generationProgressText = "",
                        errorMessage = e.localizedMessage ?: "Preview failed.",
                    )
                }
            }
        }
    }

    fun generateAllVoiceOvers(projectId: Long) {
        if (voiceJob?.isActive == true) return
        voiceJob = viewModelScope.launch {
            try {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                val segments = dao.getSegments(projectId)
                if (segments.isEmpty()) error("No segments found.")
                if (!modelDownloader.isVoiceInstalled(project.selectedVoiceId)) {
                    error("Please download the ${VoiceProfile.byId(project.selectedVoiceId).displayName} ONNX model pack first.")
                }

                dao.updateProject(project.copy(step4Status = StepStatus.IN_PROGRESS.name))
                val voiceDir = File(File(project.videoPath).parentFile ?: appContext.filesDir, "voiceovers").apply {
                    mkdirs()
                }

                _voiceOverState.update {
                    it.copy(
                        isGenerating = true,
                        currentSegmentIndex = 0,
                        totalSegments = segments.size,
                        generationProgressText = "Initializing Nara Mini v1 ONNX Runtime...",
                        errorMessage = null,
                        infoMessage = null,
                    )
                }

                segments.forEachIndexed { idx, seg ->
                    val textToSpeak = seg.translatedText.ifBlank { seg.sourceText }.trim()
                    if (textToSpeak.isNotBlank()) {
                        val wavFile = File(voiceDir, "seg_${seg.id}_${project.selectedVoiceId}.wav")
                        val durationMs = ttsEngine.synthesizeToWav(
                            text = textToSpeak,
                            voiceId = project.selectedVoiceId,
                            speed = project.voiceSpeed,
                            outputWavFile = wavFile,
                        ) { chunkIdx, chunkTotal ->
                            _voiceOverState.update {
                                it.copy(
                                    currentSegmentIndex = idx + 1,
                                    totalSegments = segments.size,
                                    generationProgressText =
                                        "Segment ${idx + 1}/${segments.size} (chunk $chunkIdx/$chunkTotal) • 24kHz Mono",
                                )
                            }
                        }
                        dao.updateSegment(
                            seg.copy(
                                voiceAudioPath = wavFile.absolutePath,
                                voiceDurationMs = durationMs,
                                voiceIdUsed = project.selectedVoiceId,
                            )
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

                _voiceOverState.update {
                    it.copy(
                        isGenerating = false,
                        generationProgressText = "Generated ${segments.size} voiceover clips (24 kHz Mono)",
                        infoMessage = "All voiceovers generated locally on CPU.",
                    )
                }
            } catch (e: CancellationException) {
                dao.getProject(projectId)?.let { p ->
                    if (p.step4Status == StepStatus.IN_PROGRESS.name) {
                        dao.updateProject(p.copy(step4Status = StepStatus.READY.name))
                    }
                }
                _voiceOverState.update { it.copy(isGenerating = false, generationProgressText = "Cancelled") }
                throw e
            } catch (e: Exception) {
                dao.getProject(projectId)?.let { p ->
                    dao.updateProject(p.copy(step4Status = StepStatus.ERROR.name))
                }
                _voiceOverState.update {
                    it.copy(
                        isGenerating = false,
                        errorMessage = e.localizedMessage ?: "Voiceover synthesis failed.",
                    )
                }
            }
        }
    }

    fun cancelVoiceGeneration() {
        voiceJob?.cancel()
        voiceJob = null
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

    fun startOnDeviceRender(projectId: Long, targetHeight: Int?) {
        if (renderJob?.isActive == true) return
        renderJob = viewModelScope.launch {
            try {
                val project = dao.getProject(projectId) ?: error("Project not found.")
                val segments = dao.getSegments(projectId)
                val syncMode = SyncMode.valueOf(project.syncMode)
                val currentSettings = settingsRepo.getCurrentSettings()

                dao.updateProject(project.copy(step5Status = StepStatus.IN_PROGRESS.name))
                _renderState.value = RenderUiState(
                    isRendering = true,
                    progress = RenderProgress(2, "Preparing local composition..."),
                )

                val exportDir = File(appContext.filesDir, "exports").apply { mkdirs() }
                val outFile = File(exportDir, "recap_${project.id}_${System.currentTimeMillis()}.mp4")

                videoRenderer.renderRecapVideo(
                    project = project,
                    segments = segments,
                    syncMode = syncMode,
                    burnSubtitles = project.burnSubtitles,
                    subtitleFontId = currentSettings.subtitleFontId,
                    subtitleFontSizePx = currentSettings.subtitleFontSizePx,
                    showSubtitleBackdrop = currentSettings.subtitleShowBackdrop,
                    originalAudioVolume = project.originalAudioVolume,
                    targetHeight = targetHeight,
                    outputFile = outFile,
                ) { prog ->
                    _renderState.update { it.copy(progress = prog) }
                }

                val latest = dao.getProject(projectId) ?: project
                dao.updateProject(
                    latest.copy(
                        step5Status = StepStatus.COMPLETED.name,
                        exportedVideoPath = outFile.absolutePath,
                        updatedAt = System.currentTimeMillis(),
                    )
                )

                _renderState.update {
                    it.copy(
                        isRendering = false,
                        progress = RenderProgress(100, "Rendered locally on device"),
                        infoMessage = "Video rendered on device successfully.",
                        errorMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                videoRenderer.cancelRender()
                dao.getProject(projectId)?.let { p ->
                    if (p.step5Status == StepStatus.IN_PROGRESS.name) {
                        dao.updateProject(p.copy(step5Status = StepStatus.READY.name))
                    }
                }
                _renderState.update { it.copy(isRendering = false) }
                throw e
            } catch (e: Exception) {
                dao.getProject(projectId)?.let { p ->
                    dao.updateProject(p.copy(step5Status = StepStatus.ERROR.name))
                }
                _renderState.update {
                    it.copy(
                        isRendering = false,
                        errorMessage = e.localizedMessage ?: "On-device rendering failed.",
                    )
                }
            }
        }
    }

    fun cancelRender() {
        videoRenderer.cancelRender()
        renderJob?.cancel()
        renderJob = null
    }

    fun saveRenderedVideoToGallery(project: ProjectEntity) {
        viewModelScope.launch {
            try {
                val file = File(project.exportedVideoPath)
                if (!file.exists()) error("Rendered MP4 file not found.")
                VideoMetadataHelper.saveVideoToGallery(appContext, file, project.name)
                _renderState.update {
                    it.copy(infoMessage = "Saved to Movies/RecapStudio in your Gallery.")
                }
            } catch (e: Exception) {
                _renderState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Failed to save to gallery.")
                }
            }
        }
    }

    fun clearRenderMessages() {
        _renderState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    fun clearVoiceOverMessages() {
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
            _episodeState.update { it.copy(errorMessage = null, infoMessage = null) }
            try {
                val probe = VideoMetadataHelper.probeVideo(appContext, uri)
                _episodeState.update { it.copy(probeResult = probe) }
            } catch (e: Exception) {
                _episodeState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Unable to open selected video.")
                }
            }
        }
    }

    fun cutAndSaveEpisodes(rangesMs: List<Pair<Long, Long>>) {
        val probe = _episodeState.value.probeResult ?: return
        if (rangesMs.isEmpty()) return

        viewModelScope.launch {
            _episodeState.update {
                it.copy(
                    isSplitting = true,
                    currentPart = 0,
                    totalParts = rangesMs.size,
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            try {
                val saved = FastVideoTools.splitVideoIntoEpisodes(
                    context = appContext,
                    sourceUri = probe.uri,
                    baseTitle = probe.displayName,
                    rangesMs = rangesMs,
                ) { idx, total ->
                    _episodeState.update { it.copy(currentPart = idx, totalParts = total) }
                }
                _episodeState.update {
                    it.copy(
                        isSplitting = false,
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

    fun clearEpisodeMessages() {
        _episodeState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    // ==================== Combine Clips ====================

    fun addCombineClips(uris: List<Uri>) {
        viewModelScope.launch {
            _combineState.update { it.copy(errorMessage = null, infoMessage = null) }
            try {
                val probed = uris.map { uri -> VideoMetadataHelper.probeVideo(appContext, uri) }
                _combineState.update { state ->
                    val merged = (state.clips + probed).take(30)
                    state.copy(clips = merged)
                }
            } catch (e: Exception) {
                _combineState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Failed reading one of the selected videos.")
                }
            }
        }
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

        viewModelScope.launch {
            _combineState.update {
                it.copy(isCombining = true, progress = 0, errorMessage = null, infoMessage = null)
            }
            try {
                FastVideoTools.combineVideos(
                    context = appContext,
                    clipUris = clips.map { it.uri },
                    outputTitle = "Combined_${clips.first().displayName}",
                ) { pct ->
                    _combineState.update { it.copy(progress = pct) }
                }
                _combineState.update {
                    it.copy(
                        isCombining = false,
                        progress = 100,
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

    fun clearCombineMessages() {
        _combineState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    // ==================== Thumbnail Maker ====================

    fun pickThumbnailVideo(uri: Uri) {
        viewModelScope.launch {
            _thumbnailState.update { it.copy(errorMessage = null, infoMessage = null) }
            try {
                val probe = VideoMetadataHelper.probeVideo(appContext, uri)
                _thumbnailState.update {
                    it.copy(
                        sourceBitmap = probe.previewThumbnail,
                        isVideoSource = true,
                        sourceDurationMs = probe.durationMs,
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
        viewModelScope.launch {
            _thumbnailState.update { it.copy(errorMessage = null, infoMessage = null) }
            try {
                val bmp = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    } ?: error("Failed reading selected image.")
                }
                _thumbnailState.update {
                    it.copy(
                        sourceBitmap = bmp,
                        isVideoSource = false,
                        sourceDurationMs = 0L,
                        currentPositionMs = 0L,
                        sourceUri = uri,
                    )
                }
            } catch (e: Exception) {
                _thumbnailState.update {
                    it.copy(errorMessage = e.localizedMessage ?: "Could not load image.")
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
    ): Bitmap {
        val outW = 1280
        val outH = 720
        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        // Center-crop source bitmap to 16:9 canvas
        val srcRatio = source.width.toFloat() / source.height.coerceAtLeast(1).toFloat()
        val dstRatio = outW.toFloat() / outH.toFloat()
        val dstRect = RectF(0f, 0f, outW.toFloat(), outH.toFloat())
        if (srcRatio > dstRatio) {
            val scaledW = outH * srcRatio
            val left = (outW - scaledW) / 2f
            dstRect.set(left, 0f, left + scaledW, outH.toFloat())
        } else {
            val scaledH = outW / srcRatio
            val top = (outH - scaledH) / 2f
            dstRect.set(0f, top, outW.toFloat(), top + scaledH)
        }
        canvas.drawBitmap(source, null, dstRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

        if (showScrim) {
            val scrimPaint = Paint().apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    outH.toFloat(),
                    intArrayOf(
                        AndroidColor.argb(40, 0, 0, 0),
                        AndroidColor.argb(70, 0, 0, 0),
                        AndroidColor.argb(230, 0, 0, 0),
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), scrimPaint)
        }

        val cleanBadge = badgeText.trim()
        if (cleanBadge.isNotEmpty()) {
            val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (accentColorArgb == AndroidColor.parseColor("#FFFF4D29")) {
                    AndroidColor.WHITE
                } else {
                    AndroidColor.parseColor("#0A0A0D")
                }
                textSize = 32f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val textW = badgeTextPaint.measureText(cleanBadge)
            val badgeRect = RectF(48f, 44f, 48f + textW + 48f, 44f + 56f)
            val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColorArgb }
            canvas.drawRoundRect(badgeRect, 18f, 18f, badgeBgPaint)
            canvas.drawText(cleanBadge, badgeRect.left + 24f, badgeRect.top + 39f, badgeTextPaint)
        }

        val cleanHeadline = headline.trim()
        if (cleanHeadline.isNotEmpty()) {
            val fontSize = when (sizeTier) {
                0 -> 54f
                1 -> 68f
                else -> 82f
            }
            val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.WHITE
                textSize = fontSize
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setShadowLayer(12f, 0f, 4f, AndroidColor.argb(240, 0, 0, 0))
            }
            val textMaxW = outW - 130
            val layout = StaticLayout.Builder
                .obtain(cleanHeadline, 0, cleanHeadline.length, headlinePaint, textMaxW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(8f, 1.0f)
                .setMaxLines(2)
                .build()

            val textTop = (outH - 48f - layout.height).coerceAtLeast(160f)
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColorArgb }
            canvas.drawRoundRect(
                RectF(48f, textTop + 4f, 62f, textTop + layout.height - 4f),
                7f,
                7f,
                barPaint
            )
            canvas.save()
            canvas.translate(84f, textTop)
            layout.draw(canvas)
            canvas.restore()
        }

        return output
    }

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
        stopAudioPlayback()
        ttsEngine.release()
    }
}
