package com.example.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class DeviceTtsVoiceInfo(
    val name: String,
    val displayName: String,
    val languageTag: String,
    val isBurmese: Boolean,
    val isOffline: Boolean,
)

/**
 * Free, zero-download wrapper over Android's built-in TextToSpeech engine.
 * Automatically surfaces Burmese (`my-MM` / `my`) voices installed on the device
 * (e.g. Google Speech Services, SM Myanmar TTS, Samsung TTS) plus other installed voices.
 */
class AndroidDeviceTtsClient(context: Context) {

    private val appContext = context.applicationContext
    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var initialized = false

    private suspend fun ensureReady(): TextToSpeech = withContext(Dispatchers.Main) {
        val current = tts
        if (current != null && initialized) return@withContext current

        suspendCancellableCoroutine { cont ->
            var instance: TextToSpeech? = null
            instance = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS && instance != null) {
                    tts = instance
                    initialized = true
                    if (cont.isActive) cont.resume(instance!!)
                } else {
                    if (cont.isActive) {
                        cont.resumeWithException(
                            IllegalStateException("ဖုန်းထဲက အသံအင်ဂျင် (TTS) ကို ဖွင့်လို့မရပါ။ Google Speech Services ကို စစ်ဆေးပေးပါ။")
                        )
                    }
                }
            }
            cont.invokeOnCancellation {
                if (!initialized) runCatching { instance?.shutdown() }
            }
        }
    }

    suspend fun listAvailableVoices(): List<DeviceTtsVoiceInfo> = runCatching {
        val engine = ensureReady()
        val allVoices: Set<Voice> = engine.voices.orEmpty()
        val mapped = allVoices.map { v ->
            val lang = v.locale?.language?.lowercase(Locale.US).orEmpty()
            val tag = v.locale?.toLanguageTag().orEmpty()
            val isMy = lang == "my" || lang == "mya" || tag.startsWith("my", ignoreCase = true)
            val label = buildString {
                append(v.locale?.displayLanguage?.ifBlank { tag } ?: tag)
                val country = v.locale?.displayCountry.orEmpty()
                if (country.isNotBlank()) append(" ($country)")
                append(" · ")
                append(v.name.substringAfterLast('-').ifBlank { v.name }.take(18))
            }
            DeviceTtsVoiceInfo(
                name = v.name,
                displayName = label,
                languageTag = tag,
                isBurmese = isMy,
                isOffline = !v.isNetworkConnectionRequired,
            )
        }
        mapped.sortedWith(
            compareByDescending<DeviceTtsVoiceInfo> { it.isBurmese }
                .thenByDescending { it.isOffline }
                .thenBy { it.languageTag }
                .thenBy { it.name }
        )
    }.getOrDefault(emptyList())

    suspend fun synthesizeToWav(
        text: String,
        preferredVoiceName: String,
        outputWavFile: File,
        normalizeLoudness: Boolean = true,
    ): Long {
        val trimmed = text.trim()
        require(trimmed.isNotBlank()) { "Text to synthesize is empty." }

        val engine = ensureReady()
        val parent = outputWavFile.parentFile ?: outputWavFile.absoluteFile.parentFile
        parent?.mkdirs()
        val tempWav = File(parent, "${outputWavFile.name}.sys.wav")
        if (tempWav.exists()) tempWav.delete()

        withContext(Dispatchers.Main) {
            val voices = engine.voices.orEmpty()
            val chosen = if (preferredVoiceName.isNotBlank()) {
                voices.firstOrNull { it.name == preferredVoiceName }
            } else null
                ?: voices.firstOrNull { it.locale?.language.equals("my", ignoreCase = true) }
                ?: voices.firstOrNull { it.locale?.language.equals("mya", ignoreCase = true) }

            if (chosen != null) {
                engine.voice = chosen
            } else {
                engine.language = Locale.forLanguageTag("my-MM")
            }
            engine.setSpeechRate(1.0f)
            engine.setPitch(1.0f)
        }

        val utteranceId = UUID.randomUUID().toString()
        suspendCancellableCoroutine<Unit> { cont ->
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) {
                    if (id == utteranceId && cont.isActive) cont.resume(Unit)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId && cont.isActive) {
                        cont.resumeWithException(IllegalStateException("ဖုန်း TTS အသံထုတ်ရာတွင် အမှားဖြစ်သွားပါတယ်။"))
                    }
                }

                override fun onError(id: String?, errorCode: Int) {
                    if (id == utteranceId && cont.isActive) {
                        cont.resumeWithException(IllegalStateException("ဖုန်း TTS အသံထုတ်မရပါ (code $errorCode)။"))
                    }
                }
            })
            cont.invokeOnCancellation {
                runCatching { engine.stop() }
            }
            val params = Bundle()
            val result = engine.synthesizeToFile(trimmed, params, tempWav, utteranceId)
            if (result != TextToSpeech.SUCCESS && cont.isActive) {
                cont.resumeWithException(IllegalStateException("ဖုန်း TTS စတင်လို့မရပါ။ ဖုန်းထဲက Text-to-Speech settings ကို စစ်ပေးပါ။"))
            }
        }

        return withContext(Dispatchers.IO) {
            if (!tempWav.exists() || tempWav.length() <= 44L) {
                error("ဖုန်း TTS အသံဖိုင် အလွတ်ဖြစ်နေပါတယ်။ ဖုန်း Settings > Text-to-Speech မှာ မြန်မာအသံ ထည့်ထားပြီးသားလား စစ်ပေးပါ။")
            }
            if (normalizeLoudness) {
                AudioLoudnessNormalizer.normalizeWav(tempWav, tempWav)
            }
            if (outputWavFile.exists()) outputWavFile.delete()
            if (!tempWav.renameTo(outputWavFile)) {
                tempWav.copyTo(outputWavFile, overwrite = true)
                tempWav.delete()
            }
            VoxCpm2Client.readAudioDurationMs(outputWavFile)
        }
    }

    fun release() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        initialized = false
    }
}
