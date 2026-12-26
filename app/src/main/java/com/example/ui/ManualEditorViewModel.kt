package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.media.ManualEditorExportResult
import com.example.media.ManualEditorExporter
import com.example.media.ManualEditorMath
import com.example.media.PhotoOverlayItem
import com.example.media.RenderStudioConfig
import com.example.media.TrimCutRange
import com.example.service.RecapBackgroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

data class ManualEditorUiState(
    val isLoadingSource: Boolean = false,
    val sourceVideoPath: String = "",
    val sourceThumbnailPath: String = "",
    val sourceTitle: String = "",
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val sourceDurationMs: Long = 0L,
    val sourceHasAudio: Boolean = true,
    val studioConfig: RenderStudioConfig = RenderStudioConfig(),
    val originalAudioVolume: Float = 1.0f,
    val bgmAudioPath: String = "",
    val bgmName: String = "",
    val bgmVolume: Float = 0.20f,
    val targetHeight: Int = 720,
    val pendingCutStartMs: Long? = null,
    val cutRanges: List<TrimCutRange> = emptyList(),
    val isExporting: Boolean = false,
    val exportPercent: Int = 0,
    val exportStatus: String = "",
    val exportResult: ManualEditorExportResult? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
) {
    val hasVideo: Boolean get() = sourceVideoPath.isNotBlank() && sourceDurationMs > 0L
    val keptSegments: List<Pair<Long, Long>>
        get() = ManualEditorMath.computeKeptSegments(sourceDurationMs, cutRanges)
    val keptDurationMs: Long
        get() = ManualEditorMath.computeTotalKeptDurationMs(sourceDurationMs, cutRanges)
    val cutDurationMs: Long
        get() = ManualEditorMath.computeTotalCutDurationMs(sourceDurationMs, cutRanges)
}

class ManualEditorViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(ManualEditorUiState())
    val uiState: StateFlow<ManualEditorUiState> = _uiState.asStateFlow()

    private val cancelFlag = AtomicBoolean(false)
    private var exportJob: Job? = null
    private val editorDir: File
        get() = File(getApplication<Application>().cacheDir, "manual_editor").apply { mkdirs() }

    companion object {
        private const val TASK_KEY = "manual_editor_export"
    }

    fun pickVideo(uri: Uri) {
        val app = getApplication<Application>()
        _uiState.update { it.copy(isLoadingSource = true, errorMessage = null, infoMessage = null, exportResult = null) }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val displayName = resolveDisplayName(app, uri)
                        ?.substringBeforeLast('.')
                        ?.ifBlank { "Video" }
                        ?: "Video"

                    val prevPath = _uiState.value.sourceVideoPath
                    if (prevPath.isNotBlank()) runCatching { File(prevPath).delete() }
                    val prevThumb = _uiState.value.sourceThumbnailPath
                    if (prevThumb.isNotBlank()) runCatching { File(prevThumb).delete() }

                    val dest = File(editorDir, "src_${System.currentTimeMillis()}.mp4")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { out -> input.copyTo(out) }
                    } ?: error("Cannot read selected video.")
                    check(dest.exists() && dest.length() > 0L) { "Selected video file is empty." }

                    val mmr = MediaMetadataRetriever()
                    try {
                        mmr.setDataSource(dest.absolutePath)
                        val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        val rawW = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
                        val rawH = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
                        val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                        val hasAudio = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                        val (w, h) = if (rot == 90 || rot == 270) rawH to rawW else rawW to rawH

                        val thumbFile = File(editorDir, "thumb_${System.currentTimeMillis()}.jpg")
                        val frame = mmr.getFrameAtTime(minOf(1_500_000L, (durMs * 500L).coerceAtLeast(0L)), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (frame != null) {
                            FileOutputStream(thumbFile).use { out ->
                                frame.compress(Bitmap.CompressFormat.JPEG, 82, out)
                            }
                            frame.recycle()
                        }

                        QuadSourceMeta(dest.absolutePath, if (thumbFile.exists()) thumbFile.absolutePath else "", displayName, w, h, durMs, hasAudio)
                    } finally {
                        runCatching { mmr.release() }
                    }
                }
            }.onSuccess { meta ->
                _uiState.update {
                    it.copy(
                        isLoadingSource = false,
                        sourceVideoPath = meta.videoPath,
                        sourceThumbnailPath = meta.thumbPath,
                        sourceTitle = meta.title,
                        sourceWidth = meta.width,
                        sourceHeight = meta.height,
                        sourceDurationMs = meta.durationMs,
                        sourceHasAudio = meta.hasAudio,
                        pendingCutStartMs = null,
                        cutRanges = emptyList(),
                        originalAudioVolume = if (meta.hasAudio) 1.0f else 0f,
                        exportResult = null,
                        infoMessage = "ဗီဒီယို တင်ပြီးပါပြီ — လိုအပ်သလို တည်းဖြတ်နိုင်ပါပြီ",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingSource = false,
                        errorMessage = "ဗီဒီယို ဖွင့်မရပါ: ${err.message}",
                    )
                }
            }
        }
    }

    fun updateStudioConfig(config: RenderStudioConfig) {
        _uiState.update { it.copy(studioConfig = config) }
    }

    fun addOverlayPhoto(uri: Uri, replaceLogo: Boolean = false) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val dest = File(editorDir, "ov_${System.currentTimeMillis()}.png")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { out -> input.copyTo(out) }
                    } ?: error("Cannot open image.")
                    val name = resolveDisplayName(app, uri).orEmpty().ifBlank { "Image" }
                    dest.absolutePath to name
                }
            }.onSuccess { (path, name) ->
                _uiState.update { state ->
                    val cfg = state.studioConfig
                    val newItem = PhotoOverlayItem(
                        id = "photo_${System.currentTimeMillis()}",
                        path = path,
                        name = name,
                        centerX = if (replaceLogo) 0.82f else 0.25f,
                        centerY = if (replaceLogo) 0.16f else 0.25f,
                        sizeFraction = if (replaceLogo) 0.18f else 0.22f,
                        opacity = if (replaceLogo) cfg.watermark.logoOpacity else 1.0f,
                        isWatermarkLogo = replaceLogo,
                    )
                    val updatedPhotos = if (replaceLogo) {
                        cfg.photoOverlays.filterNot { it.isWatermarkLogo } + newItem
                    } else {
                        cfg.photoOverlays + newItem
                    }
                    val updatedWm = if (replaceLogo) cfg.watermark.copy(logoEnabled = true) else cfg.watermark
                    state.copy(studioConfig = cfg.copy(photoOverlays = updatedPhotos, watermark = updatedWm))
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = "ပုံထည့်မရပါ: ${err.message}") }
            }
        }
    }

    fun pickBgm(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val dest = File(editorDir, "bgm_${System.currentTimeMillis()}.mp3")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { out -> input.copyTo(out) }
                    } ?: error("Cannot read audio file.")
                    val name = resolveDisplayName(app, uri).orEmpty().ifBlank { "Background Music" }
                    dest.absolutePath to name
                }
            }.onSuccess { (path, name) ->
                _uiState.update { it.copy(bgmAudioPath = path, bgmName = name, infoMessage = "BGM ထည့်ပြီးပါပြီ: $name") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = "BGM ဖတ်မရပါ: ${err.message}") }
            }
        }
    }

    fun clearBgm() {
        _uiState.update { it.copy(bgmAudioPath = "", bgmName = "") }
    }

    fun updateBgmVolume(vol: Float) {
        _uiState.update { it.copy(bgmVolume = vol.coerceIn(0f, 0.8f)) }
    }

    fun updateOriginalAudioVolume(vol: Float) {
        _uiState.update { it.copy(originalAudioVolume = vol.coerceIn(0f, 1f)) }
    }

    fun selectTargetHeight(height: Int) {
        _uiState.update { it.copy(targetHeight = height.coerceIn(480, 1080)) }
    }

    fun markCutStart(ms: Long) {
        val clamped = ms.coerceIn(0L, _uiState.value.sourceDurationMs)
        _uiState.update { it.copy(pendingCutStartMs = clamped, errorMessage = null) }
    }

    fun cancelPendingCut() {
        _uiState.update { it.copy(pendingCutStartMs = null) }
    }

    fun markCutEndAndAdd(endMs: Long) {
        val state = _uiState.value
        val start = state.pendingCutStartMs ?: return
        val s = minOf(start, endMs).coerceIn(0L, state.sourceDurationMs)
        val e = maxOf(start, endMs).coerceIn(0L, state.sourceDurationMs)
        if (e - s < ManualEditorMath.MIN_CUT_DURATION_MS) {
            _uiState.update { it.copy(errorMessage = "ဖြတ်မည့်အပိုင်း အနည်းဆုံး 0.3 စက္ကန့် ရှိရပါမည်") }
            return
        }
        val nextCuts = state.cutRanges + TrimCutRange(
            id = "cut_${System.currentTimeMillis()}_${state.cutRanges.size}",
            startMs = s,
            endMs = e,
        )
        if (ManualEditorMath.computeKeptSegments(state.sourceDurationMs, nextCuts).isEmpty()) {
            _uiState.update { it.copy(errorMessage = "ဗီဒီယိုတစ်ခုလုံးကို အကုန်ဖြတ်မရပါ") }
            return
        }
        _uiState.update {
            it.copy(
                pendingCutStartMs = null,
                cutRanges = nextCuts,
                errorMessage = null,
                infoMessage = "ဖြတ်ထားပြီး: ${ManualEditorMath.formatTimeMs(s)} → ${ManualEditorMath.formatTimeMs(e)}",
            )
        }
    }

    fun addQuickCutRange(startMs: Long, endMs: Long) {
        val state = _uiState.value
        val s = minOf(startMs, endMs).coerceIn(0L, state.sourceDurationMs)
        val e = maxOf(startMs, endMs).coerceIn(0L, state.sourceDurationMs)
        if (e - s < ManualEditorMath.MIN_CUT_DURATION_MS) return
        val nextCuts = state.cutRanges + TrimCutRange(
            id = "cut_${System.currentTimeMillis()}_${state.cutRanges.size}",
            startMs = s,
            endMs = e,
        )
        if (ManualEditorMath.computeKeptSegments(state.sourceDurationMs, nextCuts).isEmpty()) {
            _uiState.update { it.copy(errorMessage = "ဗီဒီယိုတစ်ခုလုံးကို အကုန်ဖြတ်မရပါ") }
            return
        }
        _uiState.update { it.copy(pendingCutStartMs = null, cutRanges = nextCuts, errorMessage = null) }
    }

    fun removeCutRange(id: String) {
        _uiState.update { it.copy(cutRanges = it.cutRanges.filterNot { c -> c.id == id }) }
    }

    fun undoLastCut() {
        _uiState.update {
            if (it.pendingCutStartMs != null) it.copy(pendingCutStartMs = null)
            else it.copy(cutRanges = it.cutRanges.dropLast(1))
        }
    }

    fun clearAllCuts() {
        _uiState.update { it.copy(pendingCutStartMs = null, cutRanges = emptyList()) }
    }

    fun exportVideo() {
        val state = _uiState.value
        if (state.isExporting || !state.hasVideo) return
        val kept = state.keptSegments
        if (kept.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "ထုတ်ရန် ကျန်ရှိသော ဗီဒီယိုအပိုင်း မရှိပါ") }
            return
        }

        cancelFlag.set(false)
        _uiState.update {
            it.copy(
                isExporting = true,
                exportPercent = 0,
                exportStatus = "စတင်နေပါသည်...",
                exportResult = null,
                errorMessage = null,
                infoMessage = null,
            )
        }
        val app = getApplication<Application>()
        RecapBackgroundService.updateTask(app, TASK_KEY, "Manual Edit Export 0%")

        exportJob = viewModelScope.launch {
            runCatching {
                ManualEditorExporter.exportEditedVideo(
                    context = app,
                    sourceVideoFile = File(state.sourceVideoPath),
                    sourceHasAudio = state.sourceHasAudio,
                    outputTitle = state.sourceTitle,
                    keptSegments = kept,
                    studioConfig = state.studioConfig,
                    originalAudioVolume = state.originalAudioVolume,
                    bgmAudioPath = state.bgmAudioPath,
                    bgmVolume = state.bgmVolume,
                    targetHeight = state.targetHeight,
                    isCancelled = cancelFlag,
                ) { pct, label ->
                    _uiState.update { it.copy(exportPercent = pct, exportStatus = label) }
                    RecapBackgroundService.updateTask(app, TASK_KEY, "Manual Edit $pct%")
                }
            }.onSuccess { res ->
                RecapBackgroundService.finishTask(app, TASK_KEY)
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportPercent = 100,
                        exportStatus = "ပြီးပါပြီ!",
                        exportResult = res,
                        infoMessage = "Movies/RecapStudio/${res.fileName} သိမ်းပြီးပါပြီ!",
                    )
                }
            }.onFailure { err ->
                RecapBackgroundService.finishTask(app, TASK_KEY)
                val msg = if (err is InterruptedException || cancelFlag.get()) {
                    "Export ကို ရပ်တန့်လိုက်ပါပြီ"
                } else {
                    "Export မအောင်မြင်ပါ: ${err.message}"
                }
                _uiState.update { it.copy(isExporting = false, errorMessage = msg) }
            }
        }
    }

    fun cancelExport() {
        cancelFlag.set(true)
        exportJob?.cancel()
    }

    fun editAgain() {
        _uiState.update { it.copy(exportResult = null, errorMessage = null, infoMessage = null) }
    }

    fun resetForNewVideo() {
        cancelExport()
        val prev = _uiState.value
        if (prev.sourceVideoPath.isNotBlank()) runCatching { File(prev.sourceVideoPath).delete() }
        if (prev.sourceThumbnailPath.isNotBlank()) runCatching { File(prev.sourceThumbnailPath).delete() }
        _uiState.value = ManualEditorUiState()
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    override fun onCleared() {
        cancelExport()
        super.onCleared()
    }

    private fun resolveDisplayName(app: Application, uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private data class QuadSourceMeta(
        val videoPath: String,
        val thumbPath: String,
        val title: String,
        val width: Int,
        val height: Int,
        val durationMs: Long,
        val hasAudio: Boolean,
    )
}
