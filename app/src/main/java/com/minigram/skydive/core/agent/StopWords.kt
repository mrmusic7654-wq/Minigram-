package com.minigram.skydive.core.agent

/**
 * Kill-switch phrases — the phone analog of DeskDive's double-Escape and OpenDive's
 * spoken "stop": exact match on the normalized utterance only, so "stop the music"
 * stays an ordinary instruction the model can act on.
 */
object StopWords {
    private val WORDS = setOf(
        "stop", "stop it", "stop now", "stop that", "stop it now",
        "cancel", "abort", "halt", "enough", "that's enough",
        "never mind", "nevermind", "forget it", "quit", "kill it",
        "cut it", "stop the task", "stop what you're doing",
    )

    fun matches(text: String): Boolean {
        val norm = text.trim().lowercase().trimEnd('.', '!', '?', ',', ';')
        return norm in WORDS
    }
}
