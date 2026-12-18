package com.minigram.skydive.core.stt

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

enum class SttState { IDLE, LISTENING, SPEECH }

/** Anything that can feed utterances into the engine (on-device loop or Groq Whisper). */
interface SttInput {
    fun start()
    fun stop()
}

/**
 * The "always-on ear": a restarting [SpeechRecognizer] loop.
 *
 * Android has no public always-on recognizer API, so we restart the session immediately
 * after every result/error — giving the hands-free feel of Skydive's background listening.
 * Partial results stream out live (used for the on-screen transcript and the stable-partial
 * "early start" heuristic), and [onRms] feeds the orb animation.
 *
 * All recognizer calls are marshalled to the main thread; a generation counter drops
 * late callbacks from destroyed recognizer instances.
 */
class ContinuousSpeechRecognizer(
    private val context: Context,
    private val languageTag: () -> String,
    private val listener: Listener,
) : SttInput {

    interface Listener {
        fun onSttState(state: SttState)
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onRms(db: Float)
        /** [fatal] = give up (permission/language missing); otherwise the loop keeps retrying. */
        fun onSttError(message: String, fatal: Boolean)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var generation = 0
    @Volatile private var active = false
    private var recognizer: SpeechRecognizer? = null
    private var pendingRestart: Runnable? = null
    private var lastErrorAt = 0L

    fun isAvailable(): Boolean = try {
        SpeechRecognizer.isRecognitionAvailable(context)
    } catch (t: Throwable) {
        false
    }

    override fun start() {
        if (active) return
        if (!isAvailable()) {
            listener.onSttError(
                "No speech recognition service found. Install/enable the Google app (or your keyboard's speech service), then retry.",
                fatal = true
            )
            return
        }
        active = true
        mainHandler.post { startListening() }
    }

    override fun stop() {
        active = false
        generation++
        mainHandler.removeCallbacksAndMessages(null)
        pendingRestart = null
        mainHandler.post {
            destroyRecognizer()
            listener.onSttState(SttState.IDLE)
        }
    }

    fun shutdown() = stop()

    private fun startListening() {
        if (!active) return
        // Fresh generation: onError/onResults arriving from the recognizer we are about to
        // destroy must not schedule a competing restart.
        val gen = ++generation
        destroyRecognizer()
        val r = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (t: Throwable) {
            Log.w(TAG, "createSpeechRecognizer failed", t)
            listener.onSttError("Speech recognizer unavailable on this device.", fatal = true)
            active = false
            return
        }
        recognizer = r
        r.setRecognitionListener(makeListener(gen))
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        try {
            listener.onSttState(SttState.LISTENING)
            r.startListening(intent)
        } catch (t: Throwable) {
            Log.w(TAG, "startListening failed", t)
            scheduleRestart(gen, 800)
        }
    }

    private fun scheduleRestart(gen: Int, delayMs: Long) {
        if (!active || gen != generation) return
        pendingRestart?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            if (active && gen == generation) startListening()
        }
        pendingRestart = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun destroyRecognizer() {
        val r = recognizer ?: return
        recognizer = null
        try {
            r.cancel()
        } catch (t: Throwable) {
            /* ignore */
        }
        try {
            r.destroy()
        } catch (t: Throwable) {
            /* ignore */
        }
    }

    private fun firstResult(bundle: android.os.Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull { !it.isNullOrBlank() }
            ?.trim()

    private fun makeListener(gen: Int) = object : RecognitionListener {
        private fun stale(): Boolean = !active || gen != generation

        override fun onReadyForSpeech(params: android.os.Bundle?) {
            if (!stale()) listener.onSttState(SttState.LISTENING)
        }

        override fun onBeginningOfSpeech() {
            if (!stale()) listener.onSttState(SttState.SPEECH)
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (!stale()) listener.onRms(rmsdB)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            if (!stale()) listener.onSttState(SttState.LISTENING)
        }

        override fun onError(error: Int) {
            if (stale()) return
            when (error) {
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                SpeechRecognizer.ERROR_NO_MATCH -> {
                    // Silence — completely normal in the loop.
                    listener.onSttState(SttState.LISTENING)
                    scheduleRestart(gen, 150)
                }

                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> scheduleRestart(gen, 400)

                SpeechRecognizer.ERROR_CLIENT -> scheduleRestart(gen, 300)

                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_SERVER -> {
                    // Rate-limit the toast: the loop retries every 1.5s regardless.
                    val now = System.currentTimeMillis()
                    if (now - lastErrorAt > 10_000) {
                        lastErrorAt = now
                        listener.onSttError("Speech service network error — retrying…", fatal = false)
                    }
                    scheduleRestart(gen, 1500)
                }

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    listener.onSttError("Microphone permission was denied.", fatal = true)
                    active = false
                    listener.onSttState(SttState.IDLE)
                }

                else -> {
                    // Includes language-not-supported / language-unavailable codes.
                    if (error >= 9) {
                        listener.onSttError(
                            "The selected language is not supported by this phone's speech service. Pick another language in Settings.",
                            fatal = true
                        )
                        active = false
                        listener.onSttState(SttState.IDLE)
                    } else {
                        listener.onSttError("Speech recognition error ($error) — retrying…", fatal = false)
                        scheduleRestart(gen, 1000)
                    }
                }
            }
        }

        override fun onPartialResults(partialResults: android.os.Bundle?) {
            if (stale()) return
            firstResult(partialResults)?.let { listener.onPartial(it) }
        }

        override fun onResults(results: android.os.Bundle?) {
            if (stale()) return
            val text = firstResult(results)
            listener.onSttState(SttState.LISTENING)
            if (!text.isNullOrBlank()) listener.onFinal(text)
            scheduleRestart(gen, 250)
        }

        override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
    }

    companion object {
        private const val TAG = "SkyDiveStt"
    }
}
