package com.example.tts

import org.json.JSONArray
import org.json.JSONObject

data class SavedVoiceClone(
    val id: String,
    val name: String,
    val audioPath: String,
    val audioDisplayName: String,
    val controlInstruction: String = "",
    val promptText: String = "",
    val usePromptText: Boolean = false,
    val denoise: Boolean = true,
    val cfgValue: Float = 2.0f,
    val createdAt: Long = System.currentTimeMillis(),
) {
    companion object {
        fun encodeList(items: List<SavedVoiceClone>): String {
            val arr = JSONArray()
            for (item in items) {
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("name", item.name)
                        put("audioPath", item.audioPath)
                        put("audioDisplayName", item.audioDisplayName)
                        put("controlInstruction", item.controlInstruction)
                        put("promptText", item.promptText)
                        put("usePromptText", item.usePromptText)
                        put("denoise", item.denoise)
                        put("cfgValue", item.cfgValue.toDouble())
                        put("createdAt", item.createdAt)
                    }
                )
            }
            return arr.toString()
        }

        fun decodeList(rawJson: String): List<SavedVoiceClone> {
            val clean = rawJson.trim()
            if (clean.isBlank() || clean == "[]") return emptyList()
            return runCatching {
                val arr = JSONArray(clean)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id").trim()
                        val name = o.optString("name").trim()
                        if (id.isBlank() || name.isBlank()) continue
                        add(
                            SavedVoiceClone(
                                id = id,
                                name = name,
                                audioPath = o.optString("audioPath"),
                                audioDisplayName = o.optString("audioDisplayName"),
                                controlInstruction = o.optString("controlInstruction"),
                                promptText = o.optString("promptText"),
                                usePromptText = o.optBoolean("usePromptText", false),
                                denoise = o.optBoolean("denoise", true),
                                cfgValue = o.optDouble("cfgValue", 2.0).toFloat().coerceIn(1.0f, 3.0f),
                                createdAt = o.optLong("createdAt", 0L),
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
