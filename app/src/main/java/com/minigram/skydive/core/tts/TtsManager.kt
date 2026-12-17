package com.minigram.skydive.core.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Thin wrapper over the platform [TextToSpeech] engine — no key required, works offline
 * with the built-in voices. Supports barge-in: [stop] flushes playback and fires the
 * pending completion callback so awaiting coroutines resume immediately.
 */
class TtsManager(context: Context) : VoiceOutput {

    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    @Volatile private var rate = 1.0f
    private var languageTag: String = Locale.getDefault().toLanguageTag()
    private var pendingDone: (() -> Unit)? = null
    private var queued: Pair<String, (() -> Unit)>? = null
    private var utteranceSeq = 0

    private val _speaking = MutableStateFlow(false)
    override val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                applyLocale()
                tts?.setSpeechRate(rate)
                queued?.let { (text, cb) ->
                    queued = null
                    speakNow(text, cb)
                }
            } else {
                Log.w(TAG, "TextToSpeech init failed")
                queued?.let { (_, cb) -> queued = null; cb() }
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _speaking.value = true
            }

            override fun onDone(utteranceId: String?) {
                finishOnce()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                finishOnce()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                finishOnce()
            }
        })
    }

    override fun configure(languageTag: String, speechRate: Float) {
        this.languageTag = languageTag.ifBlank { Locale.getDefault().toLanguageTag() }
        this.rate = speechRate
        if (ready) {
            applyLocale()
            tts?.setSpeechRate(rate)
        }
    }

    private fun applyLocale() {
        val t = tts ?: return
        val wanted = Locale.forLanguageTag(languageTag)
        var res = t.setLanguage(wanted)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            res = t.setLanguage(Locale.ENGLISH)
        }
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            t.setLanguage(Locale.getDefault())
        }
    }

    /** Speaks [text]; [onDone] fires when playback finishes, is stopped, or fails. */
    override fun speak(text: String, onDone: () -> Unit) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            onDone()
            return
        }
        if (!ready) {
            queued = trimmed to onDone
            return
        }
        speakNow(trimmed, onDone)
    }

    private fun speakNow(text: String, onDone: () -> Unit) {
        val t = tts
        if (!ready || t == null) {
            onDone()
            return
        }
        pendingDone = onDone
        val id = "utt-${++utteranceSeq}"
        t.setSpeechRate(rate)
        val res = try {
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        } catch (e: Throwable) {
            TextToSpeech.ERROR
        }
        if (res != TextToSpeech.SUCCESS) {
            pendingDone = null
            onDone()
        }
    }

    /** Barge-in: flush the synthesizer and release whoever is awaiting completion. */
    override fun stop() {
        try {
            tts?.stop()
        } catch (t: Throwable) {
            /* ignore */
        }
        finishOnce()
    }

    private fun finishOnce() {
        _speaking.value = false
        val cb = pendingDone ?: return
        pendingDone = null
        cb()
    }

    override fun shutdown() {
        queued = null
        try {
            tts?.stop()
        } catch (t: Throwable) {
            /* ignore */
        }
        finishOnce()
        try {
            tts?.shutdown()
        } catch (t: Throwable) {
            /* ignore */
        }
        tts = null
        ready = false
    }

    companion object {
        private const val TAG = "SkyDiveTts"
    }
}
