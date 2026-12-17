package com.minigram.skydive.core.tts

import kotlinx.coroutines.flow.StateFlow

/**
 * Anything that turns reply text into audible speech. The engine picks the active
 * implementation from settings: the on-device [TtsManager] or [GroqVoicePlayer]
 * (Groq's cloud Orpheus voices), and both share the same barge-in contract —
 * [stop] must flush playback and fire the pending completion callback.
 */
interface VoiceOutput {
    val speaking: StateFlow<Boolean>

    /** Language tag + rate (0.5–2). Cloud engines apply the rate at request time. */
    fun configure(languageTag: String, speechRate: Float)

    fun speak(text: String, onDone: () -> Unit)

    fun stop()

    fun shutdown()
}
