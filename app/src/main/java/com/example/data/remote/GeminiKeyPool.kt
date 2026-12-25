package com.example.data.remote

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class GeminiKeyStatus {
    READY,
    RATE_LIMITED,
    INVALID,
}

/**
 * Thread-safe pool supporting up to [MAX_KEYS] (100) Gemini API keys with automatic
 * round-robin rotation and cooldown failover whenever any key hits daily quota / rate limit
 * (HTTP 429 / RESOURCE_EXHAUSTED) or is rejected as invalid (HTTP 401 / API_KEY_INVALID).
 */
object GeminiKeyPool {

    const val MAX_KEYS = 100

    private const val RATE_LIMIT_COOLDOWN_MS = 2 * 60 * 60 * 1000L // 2 hours (resets earlier if user re-tests or succeeds)
    private const val SHORT_RETRY_COOLDOWN_MS = 15 * 60 * 1000L // 15 minutes for temporary per-minute throttle
    private const val INVALID_COOLDOWN_MS = 24 * 60 * 60 * 1000L // 24 hours until replaced/re-tested

    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val keyStatuses = ConcurrentHashMap<String, GeminiKeyStatus>()
    private val roundRobinCursor = AtomicInteger(0)

    /**
     * Parses a raw text block containing 1 to 100 API keys separated by newlines, commas,
     * semicolons, or whitespace. Deduplicates while preserving order and caps at [MAX_KEYS].
     */
    fun parseKeys(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val seen = linkedSetOf<String>()
        raw.split(Regex("[\\r\\n,;\\s]+"))
            .asSequence()
            .map { it.trim() }
            .filter { it.length >= 10 && !it.startsWith("MY_GEMINI_API_KEY") }
            .forEach { key ->
                if (seen.size < MAX_KEYS) {
                    seen.add(key)
                }
            }
        return seen.toList()
    }

    /** Formats a key list as one key per line for durable storage. */
    fun encodeKeys(keys: List<String>): String =
        parseKeys(keys.joinToString("\n")).joinToString("\n")

    /** Merges newly pasted keys into an existing list without duplicates, capped at [MAX_KEYS]. */
    fun mergeKeys(existing: List<String>, rawAdditions: String): List<String> =
        parseKeys((existing + parseKeys(rawAdditions)).joinToString("\n"))

    /** Masks a key for safe UI display (e.g. `AIzaSy...9xQp`). */
    fun maskKey(key: String): String {
        val clean = key.trim()
        return if (clean.length <= 10) {
            "••••••"
        } else {
            "${clean.take(6)}…${clean.takeLast(4)}"
        }
    }

    /**
     * Returns keys ordered for failover:
     * 1) All healthy keys starting from the round-robin cursor.
     * 2) Cooled-down rate-limited keys ordered by earliest cooldown expiry (in case quotas reset).
     * Invalid keys are skipped unless every single key is marked invalid.
     */
    fun orderedCandidates(keys: List<String>, nowMs: Long = System.currentTimeMillis()): List<String> {
        val clean = parseKeys(keys.joinToString("\n"))
        if (clean.isEmpty()) return emptyList()
        if (clean.size == 1) return clean

        val healthy = mutableListOf<String>()
        val rateLimited = mutableListOf<Pair<String, Long>>()
        val invalid = mutableListOf<String>()

        for (k in clean) {
            val status = keyStatuses[k] ?: GeminiKeyStatus.READY
            val until = cooldownUntilMs[k] ?: 0L
            when {
                status == GeminiKeyStatus.INVALID && nowMs < until -> invalid.add(k)
                status == GeminiKeyStatus.RATE_LIMITED && nowMs < until -> rateLimited.add(k to until)
                else -> {
                    if (until in 1..nowMs) {
                        cooldownUntilMs.remove(k)
                        keyStatuses[k] = GeminiKeyStatus.READY
                    }
                    healthy.add(k)
                }
            }
        }

        val ordered = mutableListOf<String>()
        if (healthy.isNotEmpty()) {
            val start = (roundRobinCursor.getAndIncrement() and Int.MAX_VALUE) % healthy.size
            for (i in healthy.indices) {
                ordered.add(healthy[(start + i) % healthy.size])
            }
        }
        rateLimited.sortedBy { it.second }.forEach { ordered.add(it.first) }
        if (ordered.isEmpty()) {
            ordered.addAll(invalid)
        }
        return ordered
    }

    fun markSuccess(key: String) {
        val clean = key.trim()
        if (clean.isEmpty()) return
        cooldownUntilMs.remove(clean)
        keyStatuses[clean] = GeminiKeyStatus.READY
    }

    fun markRateLimited(key: String, errorMessage: String = "", nowMs: Long = System.currentTimeMillis()) {
        val clean = key.trim()
        if (clean.isEmpty()) return
        val isDaily = errorMessage.contains("per day", ignoreCase = true) ||
            errorMessage.contains("daily", ignoreCase = true) ||
            errorMessage.contains("limit: 0", ignoreCase = true)
        val cooldown = if (isDaily) RATE_LIMIT_COOLDOWN_MS else SHORT_RETRY_COOLDOWN_MS
        cooldownUntilMs[clean] = nowMs + cooldown
        keyStatuses[clean] = GeminiKeyStatus.RATE_LIMITED
    }

    fun markInvalid(key: String, nowMs: Long = System.currentTimeMillis()) {
        val clean = key.trim()
        if (clean.isEmpty()) return
        cooldownUntilMs[clean] = nowMs + INVALID_COOLDOWN_MS
        keyStatuses[clean] = GeminiKeyStatus.INVALID
    }

    fun statusFor(key: String, nowMs: Long = System.currentTimeMillis()): GeminiKeyStatus {
        val clean = key.trim()
        val status = keyStatuses[clean] ?: return GeminiKeyStatus.READY
        val until = cooldownUntilMs[clean] ?: 0L
        return if (nowMs < until) status else {
            cooldownUntilMs.remove(clean)
            keyStatuses[clean] = GeminiKeyStatus.READY
            GeminiKeyStatus.READY
        }
    }

    fun resetKeyStatus(key: String) {
        val clean = key.trim()
        cooldownUntilMs.remove(clean)
        keyStatuses.remove(clean)
    }

    fun resetAllStatuses() {
        cooldownUntilMs.clear()
        keyStatuses.clear()
    }

    fun isQuotaOrRateLimitError(httpCode: Int, message: String): Boolean {
        if (httpCode == 429) return true
        val lower = message.lowercase()
        return lower.contains("http 429") ||
            lower.contains("resource_exhausted") ||
            lower.contains("quota") ||
            lower.contains("rate limit") ||
            lower.contains("limit exceeded") ||
            lower.contains("too many requests") ||
            lower.contains("exceeded your current") ||
            lower.contains("per day") ||
            lower.contains("limit: 0")
    }

    fun isInvalidKeyError(httpCode: Int, message: String): Boolean {
        val lower = message.lowercase()
        if (httpCode == 401) return true
        if (lower.contains("http 401") || lower.contains("api_key_invalid") || lower.contains("api key not valid")) {
            return true
        }
        return httpCode == 403 && (lower.contains("api key") || lower.contains("permission_denied") || lower.contains("unregistered callers"))
    }

    fun shouldFailoverToNextKey(errorMessage: String): Boolean {
        val code = Regex("""HTTP\s+(\d{3})""").find(errorMessage)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        return isQuotaOrRateLimitError(code, errorMessage) || isInvalidKeyError(code, errorMessage)
    }

    fun recordError(key: String, errorMessage: String) {
        val code = Regex("""HTTP\s+(\d{3})""").find(errorMessage)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        when {
            isInvalidKeyError(code, errorMessage) -> markInvalid(key)
            isQuotaOrRateLimitError(code, errorMessage) -> markRateLimited(key, errorMessage)
        }
    }
}
