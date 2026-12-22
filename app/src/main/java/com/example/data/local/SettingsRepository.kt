package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.data.remote.GeminiKeyPool
import com.example.tts.EdgeTtsVoice
import com.example.tts.GeminiTtsVoice
import com.example.tts.SavedVoiceClone
import com.example.ui.theme.DEFAULT_SUBTITLE_FONT_SIZE_PX
import com.example.ui.theme.DEFAULT_SUBTITLE_SHOW_BACKDROP
import com.example.ui.theme.MyanmarSubtitleFont
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "recap_settings")

const val VOICE_ENGINE_NARA = "nara"
const val VOICE_ENGINE_SYSTEM = "system"
const val VOICE_ENGINE_EDGE = "edge"
const val VOICE_ENGINE_GEMINI = "gemini"
const val VOICE_ENGINE_VOXCPM2 = "voxcpm2"
const val DEFAULT_VOXCPM2_SERVER_URL = "https://openbmb-voxcpm-demo.hf.space"
const val VIDEO_CODEC_H264 = "h264"
const val VIDEO_CODEC_HEVC = "hevc"
const val APP_LANG_MYANMAR = "my"
const val APP_LANG_ENGLISH = "en"

data class ApiKeySettings(
    val appLanguage: String = APP_LANG_MYANMAR,
    val assemblyAiApiKey: String = "",
    val geminiApiKey: String = "",
    val geminiApiKeysRaw: String = "",
    val preferredVoiceId: String = "shoon",
    val preferredSpeechSpeed: Float = 1.0f,
    val subtitleFontId: String = MyanmarSubtitleFont.NOTO_SANS.id,
    val subtitleFontSizePx: Float = DEFAULT_SUBTITLE_FONT_SIZE_PX,
    val subtitleShowBackdrop: Boolean = DEFAULT_SUBTITLE_SHOW_BACKDROP,
    val voiceEngine: String = VOICE_ENGINE_NARA,
    val voxCpmServerUrl: String = DEFAULT_VOXCPM2_SERVER_URL,
    val hfToken: String = "",
    val voxCpmRefAudioPath: String = "",
    val voxCpmRefAudioName: String = "",
    val voxCpmControlInstruction: String = "",
    val voxCpmPromptText: String = "",
    val voxCpmUsePromptText: Boolean = false,
    val voxCpmDenoise: Boolean = true,
    val voxCpmCfgValue: Float = 2.0f,
    val voxCpmSteadyPace: Boolean = true,
    val voxCpmConcurrency: Int = 1,
    val skipExistingVoiceClips: Boolean = true,
    val normalizeVoiceLoudness: Boolean = true,
    val edgeVoiceId: String = EdgeTtsVoice.DEFAULT_VOICE_ID,
    val edgePitchHz: Int = 0,
    val geminiTtsVoiceName: String = GeminiTtsVoice.DEFAULT_VOICE_NAME,
    val deviceTtsVoiceName: String = "",
    val savedVoiceClonesJson: String = "[]",
    val englishAboveBurmese: Boolean = false,
    val renderVoiceSpeed: Float = 1.0f,
    val renderVoicePitchSemitones: Float = 0f,
    val pauseBetweenLines: Boolean = false,
    val keepOriginalVideo: Boolean = false,
    val renderVideoCodec: String = VIDEO_CODEC_H264,
    val renderAspectRatioId: String = "original",
    val renderZoom: Float = 1.0f,
    val renderMirrorHorizontal: Boolean = false,
    val renderBackgroundBlur: Float = 0.45f,
    val renderLogoPath: String = "",
    val renderLogoName: String = "",
    val renderLogoScale: Float = 0.16f,
    val renderLogoAlpha: Float = 0.85f,
    val renderLogoCornerId: String = "top_right",
    val renderWatermarkText: String = "",
    val renderWatermarkAlpha: Float = 0.55f,
    val renderWatermarkCornerId: String = "top_left",
    val renderBgmPath: String = "",
    val renderBgmName: String = "",
    val renderBgmVolume: Float = 0.18f,
    val renderStudioConfigJson: String = "",
    val downloaderServerUrl: String = "",
    val downloaderServerToken: String = "",
) {
    val geminiApiKeys: List<String>
        get() = GeminiKeyPool.parseKeys(
            buildString {
                if (geminiApiKeysRaw.isNotBlank()) appendLine(geminiApiKeysRaw)
                if (geminiApiKey.isNotBlank()) appendLine(geminiApiKey)
            }
        )
    val hasAssemblyAiKey: Boolean get() = assemblyAiApiKey.isNotBlank()
    val hasGeminiKey: Boolean get() = geminiApiKeys.isNotEmpty()
    val isVoxCpm2Selected: Boolean get() = voiceEngine == VOICE_ENGINE_VOXCPM2
    val isEdgeTtsSelected: Boolean get() = voiceEngine == VOICE_ENGINE_EDGE
    val isGeminiTtsSelected: Boolean get() = voiceEngine == VOICE_ENGINE_GEMINI
    val isSystemTtsSelected: Boolean get() = voiceEngine == VOICE_ENGINE_SYSTEM
    val preferHevc: Boolean get() = renderVideoCodec == VIDEO_CODEC_HEVC
    val isBurmese: Boolean get() = appLanguage != APP_LANG_ENGLISH
    val savedVoiceClones: List<SavedVoiceClone> get() = SavedVoiceClone.decodeList(savedVoiceClonesJson)
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val ASSEMBLYAI_API_KEY = stringPreferencesKey("assemblyai_api_key")
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val GEMINI_API_KEYS_RAW = stringPreferencesKey("gemini_api_keys_raw")
        val PREFERRED_VOICE_ID = stringPreferencesKey("preferred_voice_id")
        val PREFERRED_SPEECH_SPEED = floatPreferencesKey("preferred_speech_speed")
        val SUBTITLE_FONT_ID = stringPreferencesKey("subtitle_font_id")
        val SUBTITLE_FONT_SIZE_PX = floatPreferencesKey("subtitle_font_size_px")
        val SUBTITLE_SHOW_BACKDROP = booleanPreferencesKey("subtitle_show_backdrop")
        val VOICE_ENGINE = stringPreferencesKey("voice_engine")
        val VOXCPM_SERVER_URL = stringPreferencesKey("voxcpm_server_url")
        val HF_TOKEN = stringPreferencesKey("hf_token")
        val VOXCPM_REF_AUDIO_PATH = stringPreferencesKey("voxcpm_ref_audio_path")
        val VOXCPM_REF_AUDIO_NAME = stringPreferencesKey("voxcpm_ref_audio_name")
        val VOXCPM_CONTROL_INSTRUCTION = stringPreferencesKey("voxcpm_control_instruction")
        val VOXCPM_PROMPT_TEXT = stringPreferencesKey("voxcpm_prompt_text")
        val VOXCPM_USE_PROMPT_TEXT = booleanPreferencesKey("voxcpm_use_prompt_text")
        val VOXCPM_DENOISE = booleanPreferencesKey("voxcpm_denoise")
        val VOXCPM_CFG_VALUE = floatPreferencesKey("voxcpm_cfg_value")
        val VOXCPM_STEADY_PACE = booleanPreferencesKey("voxcpm_steady_pace")
        val VOXCPM_CONCURRENCY = androidx.datastore.preferences.core.intPreferencesKey("voxcpm_concurrency")
        val SKIP_EXISTING_VOICE_CLIPS = booleanPreferencesKey("skip_existing_voice_clips")
        val NORMALIZE_VOICE_LOUDNESS = booleanPreferencesKey("normalize_voice_loudness")
        val EDGE_VOICE_ID = stringPreferencesKey("edge_voice_id")
        val EDGE_PITCH_HZ = androidx.datastore.preferences.core.intPreferencesKey("edge_pitch_hz")
        val GEMINI_TTS_VOICE_NAME = stringPreferencesKey("gemini_tts_voice_name")
        val DEVICE_TTS_VOICE_NAME = stringPreferencesKey("device_tts_voice_name")
        val ENGLISH_ABOVE_BURMESE = booleanPreferencesKey("english_above_burmese")
        val SAVED_VOICE_CLONES_JSON = stringPreferencesKey("saved_voice_clones_json")
        val RENDER_VOICE_SPEED = floatPreferencesKey("render_voice_speed")
        val RENDER_VOICE_PITCH = floatPreferencesKey("render_voice_pitch_semitones")
        val PAUSE_BETWEEN_LINES = booleanPreferencesKey("pause_between_lines")
        val KEEP_ORIGINAL_VIDEO = booleanPreferencesKey("keep_original_video")
        val RENDER_VIDEO_CODEC = stringPreferencesKey("render_video_codec")
        val RENDER_ASPECT_RATIO = stringPreferencesKey("render_aspect_ratio")
        val RENDER_ZOOM = floatPreferencesKey("render_zoom")
        val RENDER_MIRROR = booleanPreferencesKey("render_mirror_horizontal")
        val RENDER_BG_BLUR = floatPreferencesKey("render_background_blur")
        val RENDER_LOGO_PATH = stringPreferencesKey("render_logo_path")
        val RENDER_LOGO_NAME = stringPreferencesKey("render_logo_name")
        val RENDER_LOGO_SCALE = floatPreferencesKey("render_logo_scale")
        val RENDER_LOGO_ALPHA = floatPreferencesKey("render_logo_alpha")
        val RENDER_LOGO_CORNER = stringPreferencesKey("render_logo_corner")
        val RENDER_WATERMARK_TEXT = stringPreferencesKey("render_watermark_text")
        val RENDER_WATERMARK_ALPHA = floatPreferencesKey("render_watermark_alpha")
        val RENDER_WATERMARK_CORNER = stringPreferencesKey("render_watermark_corner")
        val RENDER_BGM_PATH = stringPreferencesKey("render_bgm_path")
        val RENDER_BGM_NAME = stringPreferencesKey("render_bgm_name")
        val RENDER_BGM_VOLUME = floatPreferencesKey("render_bgm_volume")
        val RENDER_STUDIO_CONFIG_JSON = stringPreferencesKey("render_studio_config_json")
        val DOWNLOADER_SERVER_URL = stringPreferencesKey("downloader_server_url")
        val DOWNLOADER_SERVER_TOKEN = stringPreferencesKey("downloader_server_token")
        val TRANSLATION_STORY_NOTES_MAP_JSON = stringPreferencesKey("translation_story_notes_map_json")
    }

    val settingsFlow: Flow<ApiKeySettings> = context.settingsDataStore.data.map { prefs ->
        val savedAssembly = prefs[Keys.ASSEMBLYAI_API_KEY].orEmpty().trim()
        val savedGemini = prefs[Keys.GEMINI_API_KEY].orEmpty().trim()
        val savedGeminiPoolRaw = prefs[Keys.GEMINI_API_KEYS_RAW].orEmpty()
        val defaultAssembly = cleanPlaceholderKey(BuildConfig.ASSEMBLYAI_API_KEY, "MY_ASSEMBLYAI_API_KEY")
        val defaultGemini = cleanPlaceholderKey(BuildConfig.GEMINI_API_KEY, "MY_GEMINI_API_KEY")
        val mergedGeminiPool = GeminiKeyPool.parseKeys(
            buildString {
                if (savedGeminiPoolRaw.isNotBlank()) appendLine(savedGeminiPoolRaw)
                if (savedGemini.isNotBlank()) appendLine(savedGemini)
                if (savedGeminiPoolRaw.isBlank() && savedGemini.isBlank() && defaultGemini.isNotBlank()) {
                    appendLine(defaultGemini)
                }
            }
        )

        ApiKeySettings(
            appLanguage = prefs[Keys.APP_LANGUAGE]?.takeIf { it == APP_LANG_ENGLISH || it == APP_LANG_MYANMAR } ?: APP_LANG_MYANMAR,
            assemblyAiApiKey = savedAssembly.ifBlank { defaultAssembly },
            geminiApiKey = mergedGeminiPool.firstOrNull().orEmpty(),
            geminiApiKeysRaw = GeminiKeyPool.encodeKeys(mergedGeminiPool),
            preferredVoiceId = prefs[Keys.PREFERRED_VOICE_ID] ?: "shoon",
            preferredSpeechSpeed = prefs[Keys.PREFERRED_SPEECH_SPEED] ?: 1.0f,
            subtitleFontId = prefs[Keys.SUBTITLE_FONT_ID] ?: MyanmarSubtitleFont.NOTO_SANS.id,
            subtitleFontSizePx = prefs[Keys.SUBTITLE_FONT_SIZE_PX] ?: DEFAULT_SUBTITLE_FONT_SIZE_PX,
            subtitleShowBackdrop = prefs[Keys.SUBTITLE_SHOW_BACKDROP] ?: DEFAULT_SUBTITLE_SHOW_BACKDROP,
            voiceEngine = when (prefs[Keys.VOICE_ENGINE]) {
                VOICE_ENGINE_SYSTEM -> VOICE_ENGINE_SYSTEM
                VOICE_ENGINE_EDGE -> VOICE_ENGINE_EDGE
                VOICE_ENGINE_GEMINI -> VOICE_ENGINE_GEMINI
                VOICE_ENGINE_VOXCPM2 -> VOICE_ENGINE_VOXCPM2
                else -> VOICE_ENGINE_NARA
            },
            voxCpmServerUrl = prefs[Keys.VOXCPM_SERVER_URL]?.trim().orEmpty().ifBlank { DEFAULT_VOXCPM2_SERVER_URL },
            hfToken = prefs[Keys.HF_TOKEN].orEmpty().trim(),
            voxCpmRefAudioPath = prefs[Keys.VOXCPM_REF_AUDIO_PATH].orEmpty(),
            voxCpmRefAudioName = prefs[Keys.VOXCPM_REF_AUDIO_NAME].orEmpty(),
            voxCpmControlInstruction = prefs[Keys.VOXCPM_CONTROL_INSTRUCTION].orEmpty(),
            voxCpmPromptText = prefs[Keys.VOXCPM_PROMPT_TEXT].orEmpty(),
            voxCpmUsePromptText = prefs[Keys.VOXCPM_USE_PROMPT_TEXT] ?: false,
            voxCpmDenoise = prefs[Keys.VOXCPM_DENOISE] ?: true,
            voxCpmCfgValue = prefs[Keys.VOXCPM_CFG_VALUE] ?: 2.0f,
            voxCpmSteadyPace = prefs[Keys.VOXCPM_STEADY_PACE] ?: true,
            voxCpmConcurrency = (prefs[Keys.VOXCPM_CONCURRENCY] ?: 1).coerceIn(1, 3),
            skipExistingVoiceClips = prefs[Keys.SKIP_EXISTING_VOICE_CLIPS] ?: true,
            normalizeVoiceLoudness = prefs[Keys.NORMALIZE_VOICE_LOUDNESS] ?: true,
            edgeVoiceId = prefs[Keys.EDGE_VOICE_ID]?.takeIf { it.isNotBlank() } ?: EdgeTtsVoice.DEFAULT_VOICE_ID,
            edgePitchHz = (prefs[Keys.EDGE_PITCH_HZ] ?: 0).coerceIn(-30, 30),
            geminiTtsVoiceName = prefs[Keys.GEMINI_TTS_VOICE_NAME]?.takeIf { it.isNotBlank() } ?: GeminiTtsVoice.DEFAULT_VOICE_NAME,
            deviceTtsVoiceName = prefs[Keys.DEVICE_TTS_VOICE_NAME].orEmpty().trim(),
            savedVoiceClonesJson = prefs[Keys.SAVED_VOICE_CLONES_JSON] ?: "[]",
            englishAboveBurmese = prefs[Keys.ENGLISH_ABOVE_BURMESE] ?: false,
            renderVoiceSpeed = prefs[Keys.RENDER_VOICE_SPEED] ?: 1.0f,
            renderVoicePitchSemitones = prefs[Keys.RENDER_VOICE_PITCH] ?: 0f,
            pauseBetweenLines = prefs[Keys.PAUSE_BETWEEN_LINES] ?: false,
            keepOriginalVideo = prefs[Keys.KEEP_ORIGINAL_VIDEO] ?: false,
            renderVideoCodec = prefs[Keys.RENDER_VIDEO_CODEC] ?: VIDEO_CODEC_H264,
            renderAspectRatioId = prefs[Keys.RENDER_ASPECT_RATIO] ?: "original",
            renderZoom = (prefs[Keys.RENDER_ZOOM] ?: 1.0f).coerceIn(1.0f, 1.6f),
            renderMirrorHorizontal = prefs[Keys.RENDER_MIRROR] ?: false,
            renderBackgroundBlur = (prefs[Keys.RENDER_BG_BLUR] ?: 0.45f).coerceIn(0f, 1f),
            renderLogoPath = prefs[Keys.RENDER_LOGO_PATH].orEmpty(),
            renderLogoName = prefs[Keys.RENDER_LOGO_NAME].orEmpty(),
            renderLogoScale = (prefs[Keys.RENDER_LOGO_SCALE] ?: 0.16f).coerceIn(0.08f, 0.35f),
            renderLogoAlpha = (prefs[Keys.RENDER_LOGO_ALPHA] ?: 0.85f).coerceIn(0.2f, 1.0f),
            renderLogoCornerId = prefs[Keys.RENDER_LOGO_CORNER] ?: "top_right",
            renderWatermarkText = prefs[Keys.RENDER_WATERMARK_TEXT].orEmpty(),
            renderWatermarkAlpha = (prefs[Keys.RENDER_WATERMARK_ALPHA] ?: 0.55f).coerceIn(0.15f, 0.9f),
            renderWatermarkCornerId = prefs[Keys.RENDER_WATERMARK_CORNER] ?: "top_left",
            renderBgmPath = prefs[Keys.RENDER_BGM_PATH].orEmpty(),
            renderBgmName = prefs[Keys.RENDER_BGM_NAME].orEmpty(),
            renderBgmVolume = (prefs[Keys.RENDER_BGM_VOLUME] ?: 0.18f).coerceIn(0f, 0.6f),
            renderStudioConfigJson = prefs[Keys.RENDER_STUDIO_CONFIG_JSON].orEmpty(),
            downloaderServerUrl = prefs[Keys.DOWNLOADER_SERVER_URL].orEmpty().trim().trimEnd('/'),
            downloaderServerToken = prefs[Keys.DOWNLOADER_SERVER_TOKEN].orEmpty().trim(),
        )
    }

    suspend fun getCurrentSettings(): ApiKeySettings = settingsFlow.first()

    suspend fun saveAppLanguage(languageCode: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.APP_LANGUAGE] = if (languageCode == APP_LANG_ENGLISH) APP_LANG_ENGLISH else APP_LANG_MYANMAR
        }
    }

    suspend fun saveApiKeys(assemblyAiKey: String, geminiKeysRaw: String) {
        val parsed = GeminiKeyPool.parseKeys(geminiKeysRaw)
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.ASSEMBLYAI_API_KEY] = assemblyAiKey.trim()
            prefs[Keys.GEMINI_API_KEY] = parsed.firstOrNull().orEmpty()
            prefs[Keys.GEMINI_API_KEYS_RAW] = GeminiKeyPool.encodeKeys(parsed)
        }
    }

    suspend fun saveGeminiApiKeys(keys: List<String>) {
        val parsed = GeminiKeyPool.parseKeys(keys.joinToString("\n"))
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.GEMINI_API_KEY] = parsed.firstOrNull().orEmpty()
            prefs[Keys.GEMINI_API_KEYS_RAW] = GeminiKeyPool.encodeKeys(parsed)
        }
    }

    suspend fun saveVoiceDefaults(voiceId: String, speed: Float) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_VOICE_ID] = voiceId
            prefs[Keys.PREFERRED_SPEECH_SPEED] = speed
        }
    }

    suspend fun saveSubtitleStyle(fontId: String, fontSizePx: Float, showBackdrop: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SUBTITLE_FONT_ID] = fontId
            prefs[Keys.SUBTITLE_FONT_SIZE_PX] = fontSizePx
            prefs[Keys.SUBTITLE_SHOW_BACKDROP] = showBackdrop
        }
    }

    suspend fun saveVoiceEngine(engine: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.VOICE_ENGINE] = when (engine) {
                VOICE_ENGINE_SYSTEM -> VOICE_ENGINE_SYSTEM
                VOICE_ENGINE_VOXCPM2 -> VOICE_ENGINE_VOXCPM2
                VOICE_ENGINE_EDGE -> VOICE_ENGINE_EDGE
                VOICE_ENGINE_GEMINI -> VOICE_ENGINE_GEMINI
                else -> VOICE_ENGINE_NARA
            }
        }
    }

    suspend fun saveVoxCpmReferenceAudio(path: String, displayName: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.VOXCPM_REF_AUDIO_PATH] = path
            prefs[Keys.VOXCPM_REF_AUDIO_NAME] = displayName
        }
    }

    suspend fun saveVoxCpmConfig(
        serverUrl: String,
        hfToken: String,
        controlInstruction: String,
        promptText: String,
        usePromptText: Boolean,
        denoise: Boolean,
        cfgValue: Float,
    ) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.VOXCPM_SERVER_URL] = serverUrl.trim().trimEnd('/').ifBlank { DEFAULT_VOXCPM2_SERVER_URL }
            prefs[Keys.HF_TOKEN] = hfToken.trim()
            prefs[Keys.VOXCPM_CONTROL_INSTRUCTION] = controlInstruction
            prefs[Keys.VOXCPM_PROMPT_TEXT] = promptText
            prefs[Keys.VOXCPM_USE_PROMPT_TEXT] = usePromptText
            prefs[Keys.VOXCPM_DENOISE] = denoise
            prefs[Keys.VOXCPM_CFG_VALUE] = cfgValue.coerceIn(1.0f, 3.0f)
        }
    }

    suspend fun saveRenderAudioCodec(
        voiceSpeed: Float,
        pitchSemitones: Float,
        videoCodec: String,
    ) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RENDER_VOICE_SPEED] = voiceSpeed.coerceIn(0.75f, 1.45f)
            prefs[Keys.RENDER_VOICE_PITCH] = pitchSemitones.coerceIn(-5f, 5f)
            prefs[Keys.RENDER_VIDEO_CODEC] = if (videoCodec == VIDEO_CODEC_HEVC) VIDEO_CODEC_HEVC else VIDEO_CODEC_H264
        }
    }

    suspend fun saveVoxCpmSteadyPace(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.VOXCPM_STEADY_PACE] = enabled
        }
    }

    suspend fun saveRenderVoiceSpeed(voiceSpeed: Float) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RENDER_VOICE_SPEED] = voiceSpeed.coerceIn(0.75f, 1.45f)
        }
    }

    suspend fun saveRenderVoicePitchSemitones(semitones: Float) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RENDER_VOICE_PITCH] = semitones.coerceIn(-5f, 5f)
        }
    }

    suspend fun savePauseBetweenLines(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.PAUSE_BETWEEN_LINES] = enabled
        }
    }

    suspend fun saveKeepOriginalVideo(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.KEEP_ORIGINAL_VIDEO] = enabled
        }
    }

    suspend fun saveVoiceClonesList(clones: List<SavedVoiceClone>) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SAVED_VOICE_CLONES_JSON] = SavedVoiceClone.encodeList(clones)
        }
    }

    suspend fun saveVoxCpmConcurrency(workers: Int) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.VOXCPM_CONCURRENCY] = workers.coerceIn(1, 3)
        }
    }

    suspend fun saveSkipExistingVoiceClips(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SKIP_EXISTING_VOICE_CLIPS] = enabled
        }
    }

    suspend fun saveNormalizeVoiceLoudness(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.NORMALIZE_VOICE_LOUDNESS] = enabled
        }
    }

    suspend fun saveEdgeTtsConfig(voiceId: String, pitchHz: Int) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.EDGE_VOICE_ID] = voiceId
            prefs[Keys.EDGE_PITCH_HZ] = pitchHz.coerceIn(-30, 30)
        }
    }

    suspend fun saveGeminiTtsVoice(voiceName: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.GEMINI_TTS_VOICE_NAME] = voiceName.trim().ifBlank { GeminiTtsVoice.DEFAULT_VOICE_NAME }
        }
    }

    suspend fun saveDeviceTtsVoice(voiceName: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.DEVICE_TTS_VOICE_NAME] = voiceName.trim()
        }
    }

    suspend fun saveEnglishAboveBurmese(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.ENGLISH_ABOVE_BURMESE] = enabled
        }
    }

    suspend fun saveRenderLook(
        aspectRatioId: String,
        zoom: Float,
        mirrorHorizontal: Boolean,
        backgroundBlur: Float,
    ) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RENDER_ASPECT_RATIO] = aspectRatioId
            prefs[Keys.RENDER_ZOOM] = zoom.coerceIn(1.0f, 1.6f)
            prefs[Keys.RENDER_MIRROR] = mirrorHorizontal
            prefs[Keys.RENDER_BG_BLUR] = backgroundBlur.coerceIn(0f, 1.0f)
        }
    }

    suspend fun saveRenderLogo(path: String, displayName: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RENDER_LOGO_PATH] = path
            prefs[Keys.RENDER_LOGO_NAME] = displayName
        }
    }

    suspend fun saveRenderLogoStyle(scale: Float, alpha: Float, cornerId: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RENDER_LOGO_SCALE] = scale.coerceIn(0.08f, 0.35f)
            prefs[Keys.RENDER_LOGO_ALPHA] = alpha.coerceIn(0.2f, 1.0f)
            prefs[Keys.RENDER_LOGO_CORNER] = cornerId
        }
    }

    suspend fun saveRenderWatermark(text: String, alpha: Float, cornerId: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RENDER_WATERMARK_TEXT] = text
            prefs[Keys.RENDER_WATERMARK_ALPHA] = alpha.coerceIn(0.15f, 0.9f)
            prefs[Keys.RENDER_WATERMARK_CORNER] = cornerId
        }
    }

    suspend fun saveRenderBgm(path: String, displayName: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RENDER_BGM_PATH] = path
            prefs[Keys.RENDER_BGM_NAME] = displayName
        }
    }

    suspend fun saveRenderBgmVolume(volume: Float) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RENDER_BGM_VOLUME] = volume.coerceIn(0f, 0.6f)
        }
    }

    suspend fun saveRenderStudioConfigJson(json: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.RENDER_STUDIO_CONFIG_JSON] = json
        }
    }

    suspend fun getProjectStoryNotes(projectId: Long): String? {
        val raw = context.settingsDataStore.data.first()[Keys.TRANSLATION_STORY_NOTES_MAP_JSON].orEmpty()
        if (raw.isBlank()) return null
        return runCatching {
            val map = org.json.JSONObject(raw)
            map.optString(projectId.toString()).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    suspend fun saveProjectStoryNotes(projectId: Long, notesJson: String) {
        if (notesJson.isBlank()) return
        context.settingsDataStore.edit { prefs ->
            val currentRaw = prefs[Keys.TRANSLATION_STORY_NOTES_MAP_JSON].orEmpty()
            val map = runCatching {
                if (currentRaw.isBlank()) org.json.JSONObject() else org.json.JSONObject(currentRaw)
            }.getOrElse { org.json.JSONObject() }
            map.put(projectId.toString(), notesJson)
            prefs[Keys.TRANSLATION_STORY_NOTES_MAP_JSON] = map.toString()
        }
    }

    suspend fun saveDownloaderServer(serverUrl: String, token: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.DOWNLOADER_SERVER_URL] = serverUrl.trim().trimEnd('/')
            prefs[Keys.DOWNLOADER_SERVER_TOKEN] = token.trim()
        }
    }

    private fun cleanPlaceholderKey(value: String?, placeholder: String): String {
        val trimmed = value?.trim().orEmpty()
        return if (trimmed.isBlank() || trimmed == placeholder) "" else trimmed
    }
}
