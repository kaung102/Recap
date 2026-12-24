package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.ProjectEntity
import com.example.data.local.RecapDatabase
import com.example.data.local.SegmentEntity
import com.example.data.local.SettingsRepository
import com.example.data.remote.GeminiThumbnailService
import com.example.media.StoryboardArtStyle
import com.example.media.StoryboardAspect
import com.example.media.StoryboardRecapRenderer
import com.example.media.StoryboardRenderRequest
import com.example.media.StoryboardSlideSpec
import com.example.media.VideoMetadataHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

data class StoryboardSlideUi(
    val id: String = UUID.randomUUID().toString(),
    val imagePath: String = "",
    val prompt: String = "",
    val captionBurmese: String = "",
    val startMs: Long = 0L,
    val endMs: Long = 5_000L,
    val isGenerating: Boolean = false,
    val engineLabel: String = "",
)

data class StoryboardRecapUiState(
    val projects: List<ProjectEntity> = emptyList(),
    val selectedProject: ProjectEntity? = null,
    val segments: List<SegmentEntity> = emptyList(),
    val voicedSegmentCount: Int = 0,
    val narrationDurationMs: Long = 0L,
    val aspect: StoryboardAspect = StoryboardAspect.LANDSCAPE_16_9,
    val artStyle: StoryboardArtStyle = StoryboardArtStyle.DONGHUA_3D,
    val targetSlideCount: Int = 6,
    val burnSubtitles: Boolean = true,
    val kenBurnsMotion: Boolean = true,
    val styleReferenceBitmap: Bitmap? = null,
    val bgmAudioPath: String = "",
    val bgmDisplayName: String = "",
    val bgmVolume: Float = 0.16f,
    val slides: List<StoryboardSlideUi> = emptyList(),
    val isGeneratingAll: Boolean = false,
    val generationPercent: Int = 0,
    val generationLabel: String = "",
    val isExporting: Boolean = false,
    val exportPercent: Int = 0,
    val exportLabel: String = "",
    val exportedGalleryUri: Uri? = null,
    val exportedFilePath: String = "",
    val exportedDurationMs: Long = 0L,
    val exportedSizeBytes: Long = 0L,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

class StoryboardRecapViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val dao = RecapDatabase.getInstance(appContext).recapDao()
    private val settingsRepo = SettingsRepository(appContext)
    private val geminiService = GeminiThumbnailService()

    private val _uiState = MutableStateFlow(StoryboardRecapUiState())
    val uiState: StateFlow<StoryboardRecapUiState> = _uiState.asStateFlow()

    private val workRoot: File
        get() = File(appContext.filesDir, "storyboard_recap").apply { mkdirs() }

    private var generateJob: Job? = null
    private var exportJob: Job? = null
    private val cancelExportFlag = AtomicBoolean(false)

    init {
        viewModelScope.launch {
            dao.observeAllProjects().collect { list ->
                _uiState.update { state ->
                    val updatedSelected = state.selectedProject?.let { sel ->
                        list.firstOrNull { it.id == sel.id }
                    }
                    state.copy(projects = list, selectedProject = updatedSelected)
                }
            }
        }
    }

    fun selectProject(projectId: Long) {
        viewModelScope.launch {
            val proj = dao.getProject(projectId) ?: return@launch
            val segs = dao.getSegments(projectId).sortedBy { it.orderIndex }
            val (timeline, durMs) = StoryboardRecapRenderer.buildNarrationTimeline(
                segments = segs,
                voiceSpeed = proj.voiceSpeed,
                pauseBetweenLinesMs = 120L,
            )
            _uiState.update { state ->
                val syncedSlides = if (state.slides.isNotEmpty()) {
                    redistributeUiSlides(state.slides, if (durMs > 0L) durMs else state.slides.size * 5_000L)
                } else emptyList()
                state.copy(
                    selectedProject = proj,
                    segments = segs,
                    voicedSegmentCount = timeline.size,
                    narrationDurationMs = durMs,
                    slides = syncedSlides,
                    exportedGalleryUri = null,
                    errorMessage = null,
                    infoMessage = null,
                )
            }
        }
    }

    fun ensureDefaultProjectLoaded(initialProjectId: Long) {
        viewModelScope.launch {
            if (initialProjectId > 0L) {
                selectProject(initialProjectId)
                return@launch
            }
            val current = _uiState.value.selectedProject
            if (current != null) return@launch
            val list = dao.observeAllProjects().first()
            if (list.isNotEmpty()) {
                selectProject(list.first().id)
            }
        }
    }

    fun setAspect(aspect: StoryboardAspect) {
        _uiState.update { it.copy(aspect = aspect) }
    }

    fun setArtStyle(style: StoryboardArtStyle) {
        _uiState.update { it.copy(artStyle = style) }
    }

    fun setTargetSlideCount(count: Int) {
        _uiState.update { it.copy(targetSlideCount = count.coerceIn(2, 16)) }
    }

    fun setBurnSubtitles(enabled: Boolean) {
        _uiState.update { it.copy(burnSubtitles = enabled) }
    }

    fun setKenBurnsMotion(enabled: Boolean) {
        _uiState.update { it.copy(kenBurnsMotion = enabled) }
    }

    fun setBgmVolume(volume: Float) {
        _uiState.update { it.copy(bgmVolume = volume.coerceIn(0f, 0.8f)) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    fun setStyleReference(uri: Uri) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                decodeUriBitmap(uri, maxDim = 1024)
            }
            if (bmp == null) {
                _uiState.update { it.copy(errorMessage = "Style Reference ပုံကို ဖတ်မရပါ။") }
                return@launch
            }
            _uiState.update {
                it.copy(
                    styleReferenceBitmap = bmp,
                    infoMessage = "Style Reference ပုံ ထည့်ပြီးပါပြီ။ AI slide အားလုံး ဒီ style နဲ့ တူညီအောင် ထုတ်ပေးပါမယ်။",
                    errorMessage = null,
                )
            }
        }
    }

    fun clearStyleReference() {
        _uiState.update { it.copy(styleReferenceBitmap = null) }
    }

    fun setBgmFromUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val displayName = resolveDisplayName(uri) ?: "BGM_Track.mp3"
                    val out = File(workRoot, "bgm_${System.currentTimeMillis()}.audio")
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(out).use { output -> input.copyTo(output) }
                    } ?: error("Audio stream error")
                    out.absolutePath to displayName
                }.getOrNull()
            }
            if (result == null) {
                _uiState.update { it.copy(errorMessage = "BGM အသံဖိုင်ကို ဖတ်မရပါ။") }
                return@launch
            }
            _uiState.update {
                it.copy(
                    bgmAudioPath = result.first,
                    bgmDisplayName = result.second,
                    errorMessage = null,
                )
            }
        }
    }

    fun clearBgm() {
        _uiState.update { it.copy(bgmAudioPath = "", bgmDisplayName = "") }
    }

    /**
     * Imports user's own original/licensed images via zero-permission Android Photo Picker
     * and evenly distributes them across the selected project's narration timeline.
     */
    fun addUserImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val state = _uiState.value
            val imported = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    saveUriImageToLocal(uri, maxDim = 1440)?.let { path ->
                        StoryboardSlideUi(
                            imagePath = path,
                            engineLabel = "My Image",
                        )
                    }
                }
            }
            if (imported.isEmpty()) {
                _uiState.update { it.copy(errorMessage = "ရွေးထားသော ပုံများကို ဖတ်မရပါ။") }
                return@launch
            }
            val merged = state.slides + imported
            val totalMs = if (state.narrationDurationMs > 0L) state.narrationDurationMs else merged.size * 5_000L
            val captionGroups = buildExcerptGroups(state.segments, merged.size)
            val redistributed = redistributeUiSlides(merged, totalMs).mapIndexed { idx, slide ->
                if (slide.captionBurmese.isBlank()) {
                    slide.copy(captionBurmese = captionGroups.getOrElse(idx) { "" }.take(120))
                } else slide
            }
            _uiState.update {
                it.copy(
                    slides = redistributed,
                    infoMessage = "ပုံ ${imported.size} ပုံ ထည့်ပြီးပါပြီ (စုစုပေါင်း ${redistributed.size} slides)။",
                    errorMessage = null,
                )
            }
        }
    }

    fun replaceSlideImage(slideId: String, uri: Uri) {
        viewModelScope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                saveUriImageToLocal(uri, maxDim = 1440)
            }
            if (savedPath == null) {
                _uiState.update { it.copy(errorMessage = "ပုံကို ပြောင်းမရပါ။") }
                return@launch
            }
            _uiState.update { state ->
                state.copy(
                    slides = state.slides.map {
                        if (it.id == slideId) it.copy(imagePath = savedPath, engineLabel = "My Image") else it
                    },
                    errorMessage = null,
                )
            }
        }
    }

    fun updateSlidePrompt(slideId: String, newPrompt: String) {
        _uiState.update { state ->
            state.copy(
                slides = state.slides.map { if (it.id == slideId) it.copy(prompt = newPrompt) else it }
            )
        }
    }

    fun moveSlide(slideId: String, delta: Int) {
        _uiState.update { state ->
            val list = state.slides.toMutableList()
            val idx = list.indexOfFirst { it.id == slideId }
            val target = idx + delta
            if (idx < 0 || target !in list.indices) return@update state
            val item = list.removeAt(idx)
            list.add(target, item)
            val totalMs = if (state.narrationDurationMs > 0L) state.narrationDurationMs else list.size * 5_000L
            state.copy(slides = redistributeUiSlides(list, totalMs))
        }
    }

    fun removeSlide(slideId: String) {
        _uiState.update { state ->
            val remaining = state.slides.filterNot { it.id == slideId }
            val totalMs = if (state.narrationDurationMs > 0L) state.narrationDurationMs else remaining.size * 5_000L
            state.copy(slides = redistributeUiSlides(remaining, totalMs))
        }
    }

    fun clearAllSlides() {
        _uiState.update { it.copy(slides = emptyList(), exportedGalleryUri = null) }
    }

    fun generateAiStoryboard() {
        val state = _uiState.value
        val segs = state.segments
        if (segs.isEmpty()) {
            _uiState.update {
                it.copy(errorMessage = "ပထမဆုံး စာသား/အသံပါတဲ့ Project တစ်ခု ရွေးပေးပါ (သို့) ကိုယ်ပိုင်ပုံများကို Pick Images ဖြင့် ထည့်ပါ။")
            }
            return
        }
        generateJob?.cancel()
        generateJob = viewModelScope.launch {
            try {
                val settings = settingsRepo.settingsFlow.first()
                val apiKey = settings.geminiApiKeysRaw.ifBlank { settings.geminiApiKey }
                val slideCount = state.targetSlideCount.coerceIn(2, 16)
                val totalMs = if (state.narrationDurationMs > 0L) state.narrationDurationMs else slideCount * 5_000L
                val excerpts = buildExcerptGroups(segs, slideCount)

                _uiState.update {
                    it.copy(
                        isGeneratingAll = true,
                        generationPercent = 5,
                        generationLabel = "ဇာတ်လမ်းအခန်း ${slideCount} ခန်း စီစဉ်နေသည်...",
                        errorMessage = null,
                        infoMessage = null,
                    )
                }

                val prompts = geminiService.buildStoryboardScenePrompts(
                    apiKey = apiKey,
                    sceneExcerpts = excerpts,
                    styleLabel = state.artStyle.label,
                )

                val initialSlides = redistributeUiSlides(
                    slides = List(slideCount) { idx ->
                        StoryboardSlideUi(
                            prompt = prompts.getOrElse(idx) { "" },
                            captionBurmese = excerpts.getOrElse(idx) { "" }.take(120),
                            isGenerating = true,
                        )
                    },
                    totalDurationMs = totalMs,
                )
                _uiState.update { it.copy(slides = initialSlides, generationPercent = 15) }

                val aspect = state.aspect
                val style = state.artStyle
                val refBmp = state.styleReferenceBitmap

                var generatedCount = 0
                for (idx in initialSlides.indices) {
                    val slide = initialSlides[idx]
                    _uiState.update {
                        it.copy(
                            generationLabel = "AI ပုံ ${idx + 1}/$slideCount ဖန်တီးနေသည်...",
                            generationPercent = 15 + ((idx.toFloat() / slideCount.toFloat()) * 80f).toInt(),
                        )
                    }
                    val result = runCatching {
                        geminiService.generateStoryboardIllustration(
                            apiKey = apiKey,
                            scenePrompt = slide.prompt,
                            styleSuffix = style.promptSuffix,
                            width = aspect.width,
                            height = aspect.height,
                            apiAspectRatio = aspect.apiRatio,
                            styleReferenceBitmap = refBmp,
                        )
                    }.getOrNull()

                    if (result != null) {
                        val savedPath = withContext(Dispatchers.IO) {
                            saveBitmapToFile(result.bitmap, "slide_${System.currentTimeMillis()}_$idx.jpg")
                        }
                        if (!result.bitmap.isRecycled) result.bitmap.recycle()
                        generatedCount++
                        _uiState.update { cur ->
                            cur.copy(
                                slides = cur.slides.map {
                                    if (it.id == slide.id) {
                                        it.copy(
                                            imagePath = savedPath,
                                            isGenerating = false,
                                            engineLabel = result.engineLabel,
                                        )
                                    } else it
                                }
                            )
                        }
                    } else {
                        _uiState.update { cur ->
                            cur.copy(
                                slides = cur.slides.map {
                                    if (it.id == slide.id) it.copy(isGenerating = false) else it
                                }
                            )
                        }
                    }
                }

                _uiState.update {
                    it.copy(
                        isGeneratingAll = false,
                        generationPercent = 100,
                        generationLabel = "",
                        infoMessage = if (generatedCount > 0) {
                            "Original Storyboard ပုံ $generatedCount/$slideCount ပုံ ဖန်တီးပြီးပါပြီ။"
                        } else {
                            null
                        },
                        errorMessage = if (generatedCount == 0) {
                            "AI ပုံထုတ်မရပါ။ Internet / VPN စစ်ဆေးပါ (သို့) ကိုယ်ပိုင်ပုံများ ထည့်သုံးနိုင်ပါတယ်။"
                        } else null,
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update { cur ->
                    cur.copy(
                        isGeneratingAll = false,
                        generationLabel = "",
                        slides = cur.slides.map { it.copy(isGenerating = false) },
                        infoMessage = "AI ပုံဖန်တီးခြင်းကို ရပ်နားလိုက်ပါပြီ။",
                    )
                }
            } catch (e: Exception) {
                _uiState.update { cur ->
                    cur.copy(
                        isGeneratingAll = false,
                        generationLabel = "",
                        slides = cur.slides.map { it.copy(isGenerating = false) },
                        errorMessage = e.localizedMessage ?: "AI Storyboard ဖန်တီးမရပါ။",
                    )
                }
            }
        }
    }

    fun cancelGeneration() {
        generateJob?.cancel()
    }

    fun regenerateSingleSlide(slideId: String) {
        val state = _uiState.value
        val target = state.slides.firstOrNull { it.id == slideId } ?: return
        viewModelScope.launch {
            _uiState.update { cur ->
                cur.copy(
                    slides = cur.slides.map { if (it.id == slideId) it.copy(isGenerating = true) else it },
                    errorMessage = null,
                )
            }
            try {
                val settings = settingsRepo.settingsFlow.first()
                val apiKey = settings.geminiApiKeysRaw.ifBlank { settings.geminiApiKey }
                val result = geminiService.generateStoryboardIllustration(
                    apiKey = apiKey,
                    scenePrompt = target.prompt.ifBlank { target.captionBurmese },
                    styleSuffix = state.artStyle.promptSuffix,
                    width = state.aspect.width,
                    height = state.aspect.height,
                    apiAspectRatio = state.aspect.apiRatio,
                    styleReferenceBitmap = state.styleReferenceBitmap,
                )
                val savedPath = withContext(Dispatchers.IO) {
                    saveBitmapToFile(result.bitmap, "slide_${System.currentTimeMillis()}_regen.jpg")
                }
                if (!result.bitmap.isRecycled) result.bitmap.recycle()
                _uiState.update { cur ->
                    cur.copy(
                        slides = cur.slides.map {
                            if (it.id == slideId) {
                                it.copy(
                                    imagePath = savedPath,
                                    isGenerating = false,
                                    engineLabel = result.engineLabel,
                                )
                            } else it
                        },
                        infoMessage = "Slide ပုံအသစ် ပြန်ထုတ်ပြီးပါပြီ။",
                    )
                }
            } catch (e: Exception) {
                _uiState.update { cur ->
                    cur.copy(
                        slides = cur.slides.map { if (it.id == slideId) it.copy(isGenerating = false) else it },
                        errorMessage = e.localizedMessage ?: "ပုံပြန်ထုတ်မရပါ။",
                    )
                }
            }
        }
    }

    fun exportStoryboardVideo() {
        val state = _uiState.value
        val readySlides = state.slides.filter { it.imagePath.isNotBlank() && File(it.imagePath).exists() }
        if (readySlides.isEmpty()) {
            _uiState.update {
                it.copy(errorMessage = "Export မလုပ်ခင် ပုံပါတဲ့ Storyboard slide အနည်းဆုံး ၁ ပုံ ထည့်ပေးပါ။")
            }
            return
        }
        cancelExportFlag.set(false)
        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExporting = true,
                    exportPercent = 2,
                    exportLabel = "Starting Storyboard render...",
                    exportedGalleryUri = null,
                    errorMessage = null,
                    infoMessage = null,
                )
            }
            val projName = state.selectedProject?.name ?: "Storyboard_Recap"
            val workDir = File(workRoot, "export_${System.currentTimeMillis()}").apply { mkdirs() }
            val outFile = File(workDir, "storyboard_final.mp4")

            try {
                val settings = settingsRepo.settingsFlow.first()
                val req = StoryboardRenderRequest(
                    slides = readySlides.map {
                        StoryboardSlideSpec(
                            id = it.id,
                            imagePath = it.imagePath,
                            prompt = it.prompt,
                            captionBurmese = it.captionBurmese,
                            startMs = it.startMs,
                            endMs = it.endMs,
                        )
                    },
                    voicedSegments = state.segments,
                    aspect = state.aspect,
                    burnSubtitles = state.burnSubtitles,
                    kenBurnsMotion = state.kenBurnsMotion,
                    voiceSpeed = state.selectedProject?.voiceSpeed ?: 1.0f,
                    normalizeVoiceLoudness = settings.normalizeVoiceLoudness,
                    bgmAudioPath = state.bgmAudioPath,
                    bgmVolume = state.bgmVolume,
                    outputTitle = "${projName}_Storyboard",
                )
                withContext(Dispatchers.IO) {
                    StoryboardRecapRenderer.renderToFile(
                        context = appContext,
                        request = req,
                        workDir = workDir,
                        outputMp4File = outFile,
                        isCancelled = cancelExportFlag,
                        onProgress = { pct, lbl ->
                            _uiState.update { cur ->
                                cur.copy(exportPercent = pct, exportLabel = lbl)
                            }
                        },
                    )
                }

                val savedUri = VideoMetadataHelper.saveVideoToGallery(
                    context = appContext,
                    videoFile = outFile,
                    displayTitle = "${projName}_Storyboard",
                )
                val sizeBytes = outFile.length()
                val finalDurMs = if (state.narrationDurationMs > 0L) {
                    state.narrationDurationMs
                } else {
                    readySlides.size * 5_000L
                }
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportPercent = 100,
                        exportLabel = "",
                        exportedGalleryUri = savedUri,
                        exportedFilePath = outFile.absolutePath,
                        exportedDurationMs = finalDurMs,
                        exportedSizeBytes = sizeBytes,
                        infoMessage = "Movies/RecapStudio ထဲသို့ Storyboard Video သိမ်းပြီးပါပြီ။",
                    )
                }
            } catch (_: InterruptedException) {
                _uiState.update {
                    it.copy(isExporting = false, exportLabel = "", infoMessage = "Export ကို ရပ်နားလိုက်ပါပြီ။")
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(isExporting = false, exportLabel = "", infoMessage = "Export ကို ရပ်နားလိုက်ပါပြီ။")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportLabel = "",
                        errorMessage = "Export မအောင်မြင်ပါ: ${e.localizedMessage ?: "Unknown error"}",
                    )
                }
            }
        }
    }

    fun cancelExport() {
        cancelExportFlag.set(true)
        exportJob?.cancel()
    }

    private fun buildExcerptGroups(segments: List<SegmentEntity>, targetCount: Int): List<String> {
        if (segments.isEmpty() || targetCount <= 0) return emptyList()
        val ordered = segments.sortedBy { it.orderIndex }
        val result = ArrayList<String>(targetCount)
        for (i in 0 until targetCount) {
            val start = (i * ordered.size) / targetCount
            val end = (((i + 1) * ordered.size) / targetCount).coerceAtLeast(start + 1).coerceAtMost(ordered.size)
            val text = ordered.subList(start, end)
                .map { it.translatedText.trim().ifBlank { it.sourceText.trim() } }
                .filter { it.isNotBlank() }
                .joinToString(" ")
            result.add(text)
        }
        return result
    }

    private fun redistributeUiSlides(
        slides: List<StoryboardSlideUi>,
        totalDurationMs: Long,
    ): List<StoryboardSlideUi> {
        if (slides.isEmpty()) return emptyList()
        val safeTotal = totalDurationMs.coerceAtLeast(slides.size * 2_000L)
        val perSlide = safeTotal / slides.size
        return slides.mapIndexed { idx, s ->
            val start = idx * perSlide
            val end = if (idx == slides.lastIndex) safeTotal else (idx + 1) * perSlide
            s.copy(startMs = start, endMs = end)
        }
    }

    private fun saveBitmapToFile(bitmap: Bitmap, fileName: String): String {
        val dir = File(workRoot, "slides").apply { mkdirs() }
        val out = File(dir, fileName)
        FileOutputStream(out).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
        }
        return out.absolutePath
    }

    private fun saveUriImageToLocal(uri: Uri, maxDim: Int): String? {
        val bmp = decodeUriBitmap(uri, maxDim) ?: return null
        val path = saveBitmapToFile(bmp, "user_${UUID.randomUUID().toString().take(8)}.jpg")
        if (!bmp.isRecycled) bmp.recycle()
        return path
    }

    private fun decodeUriBitmap(uri: Uri, maxDim: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            val longest = max(bounds.outWidth, bounds.outHeight)
            while (longest / sample > maxDim * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            appContext.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }.getOrNull()
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
