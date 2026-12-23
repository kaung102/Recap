package com.example.media

import android.content.Context
import com.example.data.local.SegmentEntity
import com.example.data.remote.GeminiTranslationService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Lightweight per-project JSON cache mapping segment source lines to translated English subtitles
 * for the "English above Burmese" dual-subtitle mode without requiring a Room schema migration.
 */
object EnglishSubtitleCache {

    private const val BATCH_SIZE = 80

    private fun cacheFile(context: Context, projectId: Long): File {
        val dir = File(context.filesDir, "en_subs_cache").apply { mkdirs() }
        return File(dir, "project_${projectId}.json")
    }

    fun keyFor(segmentId: Long, sourceText: String): String =
        "${segmentId}_${sourceText.trim().hashCode()}"

    fun load(context: Context, projectId: Long): MutableMap<String, String> {
        val file = cacheFile(context, projectId)
        if (!file.exists()) return mutableMapOf()
        return runCatching {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val out = mutableMapOf<String, String>()
            val it = obj.keys()
            while (it.hasNext()) {
                val k = it.next()
                val v = obj.optString(k, "").trim()
                if (v.isNotBlank() && DualSubtitleHelper.isLikelyEnglish(v)) {
                    out[k] = v
                }
            }
            out
        }.getOrDefault(mutableMapOf())
    }

    fun save(context: Context, projectId: Long, entries: Map<String, String>) {
        runCatching {
            val obj = JSONObject()
            entries.forEach { (k, v) ->
                if (v.isNotBlank()) obj.put(k, v)
            }
            cacheFile(context, projectId).writeText(obj.toString(), Charsets.UTF_8)
        }
    }

    /**
     * Ensures English top-line subtitles exist for all segments whose source text is non-English
     * (e.g., Chinese, Japanese, Korean, Thai). Reuses cached lines and only calls Gemini for
     * missing segments.
     */
    suspend fun ensureEnglishSubtitles(
        context: Context,
        projectId: Long,
        segments: List<SegmentEntity>,
        apiKeys: List<String>,
        service: GeminiTranslationService = GeminiTranslationService(),
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): Map<Long, String> = withContext(Dispatchers.IO) {
        val cache = load(context, projectId)
        val result = mutableMapOf<Long, String>()
        val missing = mutableListOf<SegmentEntity>()

        for (seg in segments) {
            val src = seg.sourceText.trim()
            if (src.isBlank()) continue
            if (DualSubtitleHelper.isLikelyEnglish(src)) {
                result[seg.id] = src
                continue
            }
            val key = keyFor(seg.id, src)
            val cached = cache[key]
            if (!cached.isNullOrBlank()) {
                result[seg.id] = cached
            } else {
                missing.add(seg)
            }
        }

        if (missing.isEmpty() || apiKeys.isEmpty()) {
            return@withContext result
        }

        val total = missing.size
        var done = 0
        var cacheDirty = false
        for (chunk in missing.chunked(BATCH_SIZE)) {
            val payload = chunk.mapIndexed { idx, seg -> idx to seg.sourceText.trim() }
            val translated = service.translateLinesToEnglish(apiKeys, payload).getOrNull()
            if (!translated.isNullOrEmpty()) {
                chunk.forEachIndexed { idx, seg ->
                    val en = translated[idx]?.trim().orEmpty()
                    if (en.isNotBlank() && DualSubtitleHelper.isLikelyEnglish(en)) {
                        result[seg.id] = en
                        cache[keyFor(seg.id, seg.sourceText)] = en
                        cacheDirty = true
                    }
                }
            }
            done += chunk.size
            onProgress?.invoke(done, total)
        }

        if (cacheDirty) {
            save(context, projectId, cache)
        }
        result
    }
}
