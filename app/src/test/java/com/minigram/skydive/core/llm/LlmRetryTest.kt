package com.minigram.skydive.core.llm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmRetryTest {
    @Test
    fun transientFailuresAreRetryable() {
        assertTrue(LlmRetry.isRetryable("HTTP 429: rate limit exceeded"))
        assertTrue(LlmRetry.isRetryable("HTTP 503: service unavailable"))
        assertTrue(LlmRetry.isRetryable("connect timed out"))
        assertTrue(LlmRetry.isRetryable("Connection reset by peer"))
        assertTrue(LlmRetry.isRetryable("unexpected end of stream"))
    }

    @Test
    fun permanentFailuresAreNot() {
        assertFalse(LlmRetry.isRetryable("HTTP 401: unauthorized"))
        assertFalse(LlmRetry.isRetryable("HTTP 400: bad request"))
        assertFalse(LlmRetry.isRetryable("provider error"))
        assertFalse(LlmRetry.isRetryable(null))
        assertFalse(LlmRetry.isRetryable(""))
    }
}
