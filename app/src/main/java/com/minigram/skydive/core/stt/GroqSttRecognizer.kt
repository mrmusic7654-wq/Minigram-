package com.minigram.skydive.core.stt

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.log10
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * Cloud ear: an amplitude-VAD [AudioRecord] loop that streams each utterance to Groq's
 * Whisper endpoint (`whisper-large-v3-turbo`) and hands the transcript back through the
 * same [ContinuousSpeechRecognizer.Listener] contract as the on-device loop.
 *
 * Why bother: the Android SpeechRecognizer needs the Google speech service, has flaky
 * restart behavior on some devices and lower accuracy on noisy input. Groq Whisper works
 * anywhere there is network + a Groq key, with noticeably better accuracy. Trade-off:
 * no live partials, so barge-in reacts at the end of an utterance instead of mid-word.
 *
 * Recording runs on the caller's scope; transcription is a blocking OkHttp call moved to
 * [Dispatchers.IO]. A session counter drops every late callback after stop().
 */
class GroqSttRecognizer(
    private val context: Context,
    private val languageTag: () -> String,
    private val keyProvider: () -> String,
    private val listener: ContinuousSpeechRecognizer.Listener,
) : SttInput {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)

    @Volatile
    private var session = 0
    private var loopJob: Job? = null

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    override fun start() {
        if (!running.compareAndSet(false, true)) return
        session++
        val mySession = session
        listener.onSttState(SttState.LISTENING)
        loopJob = scope.launch { recordLoop(mySession) }
    }

    override fun stop() {
        running.set(false)
        session++
        loopJob?.cancel()
        loopJob = null
        listener.onSttState(SttState.IDLE)
    }

    /**
     * Transient mic failures (device busy, recorder not ready yet) used to kill the loop
     * forever while claiming "retrying…" — that silently broke hands-free mode. Come back
     * instead, as long as this session is still the live one.
     */
    private fun retryLoop(mySession: Int) {
        if (!running.get() || mySession != session) return
        loopJob = scope.launch { recordLoop(mySession) }
    }

    // -----------------------------------------------------------------------------------------
    // The loop
    // -----------------------------------------------------------------------------------------

    private suspend fun recordLoop(mySession: Int) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            listener.onSttError("Microphone permission was denied.", fatal = true)
            running.set(false)
            return
        }

        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf == AudioRecord.ERROR || minBuf == AudioRecord.ERROR_BAD_VALUE) {
            listener.onSttError("Groq Whisper: unsupported audio configuration on this device.", fatal = true)
            running.set(false)
            return
        }

        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, SAMPLE_MS * BYTES_PER_MS * 4)
            )
        } catch (t: Throwable) {
            Log.w(TAG, "AudioRecord create failed", t)
            listener.onSttError("Could not open the microphone — retrying…", fatal = false)
            delay(1_500)
            retryLoop(mySession)
            return
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            listener.onSttError("Microphone unavailable — retrying…", fatal = false)
            delay(1_500)
            retryLoop(mySession)
            return
        }

        try {
            record.startRecording()
        } catch (t: Throwable) {
            record.release()
            listener.onSttError("Microphone unavailable — retrying…", fatal = false)
            delay(1_500)
            retryLoop(mySession)
            return
        }

        try {
            while (running.get() && mySession == session) {
                listener.onSttState(SttState.LISTENING)
                val pcm = captureUtterance(record, sampleRate, mySession) ?: continue
                if (!running.get() || mySession != session) break
                // Transcribe in the background — the mic stays hot for the next utterance,
                // so there is no dead air while Whisper is thinking.
                scope.launch {
                    val text = transcribe(pcm, sampleRate, mySession) ?: return@launch
                    if (text.isNotBlank() && running.get() && mySession == session) {
                        listener.onFinal(text)
                    }
                }
            }
        } finally {
            try {
                record.stop()
            } catch (t: Throwable) {
                /* ignore */
            }
            record.release()
        }
    }

    /**
     * Blocks until one utterance is captured: armed until speech crosses the threshold,
     * then records until ~1.3s of silence (or a 30s cap). Returns null on stop/silence.
     */
    private suspend fun captureUtterance(
        record: AudioRecord,
        sampleRate: Int,
        mySession: Int,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val frameShorts = sampleRate / 10 // 100 ms frames
        val frame = ShortArray(frameShorts)
        val out = ByteArrayOutputStream()
        var armedRmsFrames = 0
        var started = false
        var speechMs = 0
        var silenceMs = 0

        while (running.get() && mySession == session && !Thread.currentThread().isInterrupted) {
            val read = record.read(frame, 0, frame.size)
            if (read <= 0) {
                delay(10)
                continue
            }
            val rms = rmsOf(frame, read) // 0..1 normalized amplitude
            publishRms(rms)

            if (!started) {
                if (rms >= SPEECH_START) {
                    armedRmsFrames++
                    if (armedRmsFrames >= 2) {
                        started = true
                        listener.onSttState(SttState.SPEECH)
                    }
                } else {
                    armedRmsFrames = 0
                }
                continue
            }

            // In speech — accumulate PCM16 little-endian bytes.
            val bytes = ByteArray(read * 2)
            for (i in 0 until read) {
                bytes[i * 2] = (frame[i].toInt() and 0xFF).toByte()
                bytes[i * 2 + 1] = ((frame[i].toInt() shr 8) and 0xFF).toByte()
            }
            out.write(bytes)
            speechMs += FRAME_MS
            silenceMs = if (rms >= SPEECH_START) 0 else silenceMs + FRAME_MS

            if (silenceMs >= END_SILENCE_MS || speechMs >= MAX_UTTERANCE_MS) break
        }

        if (!started) return@withContext null
        // < ~300 ms of audio is a click, not an utterance.
        if (out.size() < sampleRate * 2 * 3 / 10) return@withContext null
        out.toByteArray()
    }

    private fun publishRms(rms: Float) {
        // Map normalized RMS onto the Android-style dB range the orb mapping expects (-2..10).
        val db = (20.0 * log10((rms + 1e-5).toDouble()) + 40.0).toFloat().coerceIn(-2f, 10f)
        listener.onRms(db)
    }

    private fun rmsOf(frame: ShortArray, read: Int): Float {
        var sum = 0.0
        for (i in 0 until read) {
            val v = frame[i].toDouble()
            sum += v * v
        }
        val rms = kotlin.math.sqrt(sum / maxOf(1, read))
        return (rms / 32768.0).toFloat()
    }

    // -----------------------------------------------------------------------------------------
    // Transcription
    // -----------------------------------------------------------------------------------------

    private suspend fun transcribe(pcm: ByteArray, sampleRate: Int, mySession: Int): String? =
        withContext(Dispatchers.IO) {
            val key = keyProvider().trim()
            if (key.isEmpty()) {
                listener.onSttError("Groq API key missing — add it in Settings to use Whisper STT.", fatal = false)
                return@withContext null
            }

            val wav = pcmToWav(pcm, sampleRate)
            val language = languageTag().substringBefore('-').lowercase().takeIf {
                it.length == 2 && it.all { c -> c in 'a'..'z' }
            }

            val bodyBuilder = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("model", WHISPER_MODEL)
                .addFormDataPart("response_format", "json")
            if (language != null) bodyBuilder.addFormDataPart("language", language)
            bodyBuilder.addFormDataPart(
                "file",
                "utterance.wav",
                wav.toRequestBody("audio/wav".toMediaType())
            )

            val request = Request.Builder()
                .url(TRANSCRIPTIONS_URL)
                .header("Authorization", "Bearer $key")
                .post(bodyBuilder.build())
                .build()

            try {
                http.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        if (mySession == session && running.get()) {
                            listener.onSttError("Groq Whisper HTTP ${resp.code} — retrying…", fatal = false)
                        }
                        return@withContext null
                    }
                    JSONObject(body).optString("text").trim()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "transcription failed", t)
                if (mySession == session && running.get()) {
                    listener.onSttError("Groq Whisper network error — retrying…", fatal = false)
                }
                null
            }
        }

    /** 16-bit mono PCM → canonical 44-byte-header WAV. */
    private fun pcmToWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val header = ByteArray(44)
        fun put(offset: Int, value: Int, length: Int) {
            for (i in 0 until length) {
                header[offset + i] = ((value shr (8 * i)) and 0xFF).toByte()
            }
        }
        fun putAscii(offset: Int, text: String) {
            for (i in text.indices) header[offset + i] = text[i].code.toByte()
        }
        putAscii(0, "RIFF")
        put(4, 36 + pcm.size, 4)
        putAscii(8, "WAVE")
        putAscii(12, "fmt ")
        put(16, 16, 4)            // PCM chunk size
        put(20, 1, 2)             // PCM format
        put(22, channels, 2)
        put(24, sampleRate, 4)
        put(28, byteRate, 4)
        put(32, blockAlign, 2)
        put(34, bitsPerSample, 2)
        putAscii(36, "data")
        put(40, pcm.size, 4)
        return header + pcm
    }

    companion object {
        private const val TAG = "SkyDiveGroqStt"
        const val WHISPER_MODEL = "whisper-large-v3-turbo"
        private const val TRANSCRIPTIONS_URL = "https://api.groq.com/openai/v1/audio/transcriptions"
        private const val FRAME_MS = 100
        private const val SAMPLE_MS = 100
        private const val BYTES_PER_MS = 32 // 16 kHz × 2 bytes / 1000 ms
        private const val SPEECH_START = 0.02f // ~-34 dBFS — catch quiet speech
        private const val END_SILENCE_MS = 1_000 // end-of-speech latency
        private const val MAX_UTTERANCE_MS = 30_000
    }
}
