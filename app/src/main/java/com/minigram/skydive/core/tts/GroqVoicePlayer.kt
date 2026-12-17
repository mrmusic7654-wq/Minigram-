package com.minigram.skydive.core.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.minigram.skydive.core.settings.AppSettings
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Groq cloud voices (Orpheus: `canopylabs/orpheus-v1-english`, voices hannah/troy/austin/…).
 *
 * POST {groq}/audio/speech → WAV → PCM-16 → [AudioTrack]. Requests run on a background
 * scope; [stop] is the barge-in path (cancels the HTTP call, halts playback, fires the
 * pending completion callback exactly once). If Groq fails (no key, quota, network) it
 * silently falls back to the on-device engine so replies are never swallowed.
 */
class GroqVoicePlayer(
    private val context: Context,
    private val settingsProvider: () -> AppSettings,
    private val fallback: VoiceOutput,
) : VoiceOutput {

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var job: Job? = null
    private var track: AudioTrack? = null
    private val cancelled = AtomicBoolean(false)
    private var pendingDone: (() -> Unit)? = null

    /** Bumped by every speak()/stop(): in-flight work with an older id must exit silently. */
    @Volatile
    private var sessionId = 0

    private val _speaking = MutableStateFlow(false)
    override val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    @Volatile
    private var languageTag: String = ""

    @Volatile
    private var rate: Float = 1.0f

    private var audioFocus: AudioManager.OnAudioFocusChangeListener? = null
    private var audioManager: AudioManager? = null

    override fun configure(languageTag: String, speechRate: Float) {
        this.languageTag = languageTag
        this.rate = speechRate
    }

    override fun speak(text: String, onDone: () -> Unit) {
        stopInternal() // finish whatever is playing first (bumps sessionId)
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            onDone()
            return
        }
        val id = synchronized(this) {
            cancelled.set(false)
            pendingDone = onDone
            sessionId
        }
        _speaking.value = true
        job = scope.launch { run(trimmed, id) }
    }

    override fun stop() = stopInternal()

    override fun shutdown() {
        stopInternal()
        scope.cancel()
    }

    private fun stale(id: Int): Boolean = cancelled.get() || id != sessionId

    private fun run(text: String, id: Int) {
        try {
            val settings = settingsProvider()
            val key = settings.effectiveGroqKey
            if (key.isBlank()) throw IOException("no Groq API key configured")
            val wav = fetchWav(
                text = text.take(9_000),
                voice = settings.groqVoice,
                key = key,
                language = languageTag,
                speed = rate,
            )
            if (stale(id)) return // superseded: a newer speak()/stop() owns the callback
            playWav(wav, id)
            if (!stale(id)) finishOnce()
        } catch (t: Throwable) {
            if (stale(id)) return
            Log.w(TAG, "Groq voice failed, falling back to Android TTS: ${t.message}")
            // Hand the original callback to the on-device engine — the reply still speaks.
            val cb = pendingDone
            pendingDone = null
            _speaking.value = false
            if (cb != null) {
                fallback.configure(languageTag, rate)
                fallback.speak(text, cb)
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // HTTP
    // -----------------------------------------------------------------------------------------

    private fun fetchWav(
        text: String,
        voice: String,
        key: String,
        language: String,
        speed: Float,
    ): ByteArray {
        val model = if (language.startsWith("ar")) ARABIC_MODEL else ENGLISH_MODEL
        val payload = JSONObject()
            .put("model", model)
            .put("voice", voice)
            .put("input", text)
            .put("response_format", "wav")
            .put("sample_rate", 24000)
            .put("speed", speed.coerceIn(0.5f, 5f).toDouble())
            .toString()
            .toRequestBody(JSON_MEDIA)
        val request = Request.Builder()
            .url("$GROQ_BASE/audio/speech")
            .addHeader("Authorization", "Bearer $key")
            .post(payload)
            .build()
        http.newCall(request).execute().use { resp ->
            val body = try {
                resp.body?.bytes()
            } catch (t: Throwable) {
                null
            }
            if (!resp.isSuccessful) {
                val msg = try {
                    JSONObject(String(body ?: ByteArray(0), Charsets.UTF_8))
                        .optJSONObject("error")?.optString("message") ?: "HTTP ${resp.code}"
                } catch (t: Throwable) {
                    "HTTP ${resp.code}"
                }
                throw IOException(msg)
            }
            return body ?: throw IOException("empty audio response")
        }
    }

    // -----------------------------------------------------------------------------------------
    // Playback
    // -----------------------------------------------------------------------------------------

    private fun playWav(bytes: ByteArray, id: Int) {
        val wav = parseWav(bytes) ?: throw IOException("unrecognized audio format")
        val frameSize = wav.channels * 2 // 16-bit PCM
        val channelMask = if (wav.channels >= 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(wav.sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) throw IOException("unsupported sample rate ${wav.sampleRate}")

        requestAudioFocus()
        val at = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(wav.sampleRate)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, 16_384))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = at
        try {
            at.play()
            val pcm = wav.pcm
            var offset = 0
            while (offset < pcm.size && !stale(id)) {
                // 8192 is a multiple of both mono (2) and stereo (4) frame sizes.
                val len = minOf(8192, pcm.size - offset)
                val wrote = at.write(pcm, offset, len)
                if (wrote <= 0) break
                offset += wrote
            }
            // Drain: wait until the hardware has consumed the frames we wrote.
            val totalFrames = pcm.size / frameSize
            var guard = 0
            while (!stale(id) && at.playbackHeadPosition < totalFrames && guard < 12_000) {
                guard++
                try {
                    Thread.sleep(25)
                } catch (e: InterruptedException) {
                    break
                }
            }
        } finally {
            try {
                at.pause()
                at.flush()
                at.release()
            } catch (t: Throwable) {
                /* ignore */
            }
            if (track === at) track = null
            abandonAudioFocus()
        }
    }

    private data class Wav(val pcm: ByteArray, val sampleRate: Int, val channels: Int)

    /** Minimal RIFF/WAVE reader: finds `fmt ` and `data` chunks, returns PCM-16 payload. */
    private fun parseWav(bytes: ByteArray): Wav? {
        if (bytes.size < 44) return null
        if (String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null
        fun u32(offset: Int): Int =
            (bytes[offset].toInt() and 0xff) or
                ((bytes[offset + 1].toInt() and 0xff) shl 8) or
                ((bytes[offset + 2].toInt() and 0xff) shl 16) or
                ((bytes[offset + 3].toInt() and 0xff) shl 24)
        fun u16(offset: Int): Int =
            (bytes[offset].toInt() and 0xff) or
                ((bytes[offset + 1].toInt() and 0xff) shl 8)

        var pos = 12
        var sampleRate = 24_000
        var channels = 1
        var pcm: ByteArray? = null
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val size = u32(pos + 4)
            if (size < 0 || pos + 8 + size > bytes.size + 1_000_000) break
            when (id) {
                "fmt " -> if (pos + 16 <= bytes.size) {
                    channels = maxOf(1, u16(pos + 10))
                    sampleRate = u32(pos + 12).coerceIn(4_000, 192_000)
                }

                "data" -> {
                    val start = pos + 8
                    val end = minOf(bytes.size, start + size)
                    if (end > start) pcm = bytes.copyOfRange(start, end)
                }
            }
            pos += 8 + size + (size and 1) // chunks are word-aligned
        }
        return pcm?.let { Wav(it, sampleRate, channels) }
    }

    // -----------------------------------------------------------------------------------------
    // Focus + cancellation
    // -----------------------------------------------------------------------------------------

    private fun requestAudioFocus() {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager = am
            val listener = AudioManager.OnAudioFocusChangeListener { /* duck/ignore */ }
            audioFocus = listener
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                listener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
            )
        } catch (t: Throwable) {
            /* ignore */
        }
    }

    private fun abandonAudioFocus() {
        try {
            @Suppress("DEPRECATION")
            audioManager?.abandonAudioFocus(audioFocus)
        } catch (t: Throwable) {
            /* ignore */
        }
        audioFocus = null
        audioManager = null
    }

    private fun stopInternal() {
        synchronized(this) { sessionId++ }
        cancelled.set(true)
        job?.cancel()
        job = null
        track?.let { at ->
            try {
                at.pause()
                at.flush()
                at.release()
            } catch (t: Throwable) {
                /* ignore */
            }
        }
        track = null
        finishOnce()
    }

    private fun finishOnce() {
        val cb = synchronized(this) {
            val c = pendingDone
            pendingDone = null
            c
        }
        _speaking.value = false
        cb?.invoke()
    }

    companion object {
        private const val TAG = "GroqVoice"
        private const val GROQ_BASE = "https://api.groq.com/openai/v1"
        private const val ENGLISH_MODEL = "canopylabs/orpheus-v1-english"
        private const val ARABIC_MODEL = "canopylabs/orpheus-arabic-saudi"
        private val JSON_MEDIA = "application/json".toMediaType()
    }
}
