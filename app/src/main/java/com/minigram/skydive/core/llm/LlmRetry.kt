package com.minigram.skydive.core.llm

/**
 * Transient-failure classification for bounded stream retries: rate limits (429),
 * server errors (5xx) and network blips get a couple of chances; auth/validation
 * errors fail fast.
 */
object LlmRetry {
    private val SERVER_ERROR = Regex("""HTTP 5\d\d""")
    private val TRANSIENT = listOf(
        "timeout", "timed out", "connection reset", "failed to connect",
        "unreachable", "broken pipe", "unexpected end of stream",
        "connection refused", "socket closed",
    )

    fun isRetryable(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        if (message.contains("HTTP 429")) return true
        if (SERVER_ERROR.containsMatchIn(message)) return true
        val lower = message.lowercase()
        return TRANSIENT.any { lower.contains(it) }
    }
}
