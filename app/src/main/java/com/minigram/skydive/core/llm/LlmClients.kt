package com.minigram.skydive.core.llm

import com.minigram.skydive.core.settings.AppSettings
import com.minigram.skydive.core.settings.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One chat turn. [imageB64] (JPEG) is attached only to the latest user message. */
data class LlmMessage(val role: String, val text: String, val imageB64: String? = null)

/**
 * Streaming BYOK chat client. Implementations speak SSE and push reply text through
 * [onDelta] as it arrives. JSON-in-text action fences work on every provider, so no
 * native tool-calling is required — tiny local models included.
 */
interface LlmClient {
    /**
     * Streams the reply through [onDelta]. Providers that expose a thinking process
     * (Groq GPT-OSS `reasoning_content`, Claude `thinking_delta`, Gemini thought parts)
     * push it through [onReasoning] instead — the engine shows it live while thinking.
     */
    suspend fun stream(
        settings: AppSettings,
        system: String,
        messages: List<LlmMessage>,
        onDelta: (String) -> Unit,
        onReasoning: (String) -> Unit = {},
    )

    fun cancel()

    /** One-shot connectivity check used by the Settings "Test" button. */
    suspend fun test(settings: AppSettings): String
}

object LlmClients {
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        // Never forward prompts or credentials to an unexpected redirect target.
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    fun forSettings(settings: AppSettings): LlmClient = when (settings.provider) {
        Provider.ANTHROPIC -> AnthropicClient(http)
        Provider.GEMINI -> GeminiClient(http)
        else -> OpenAiCompatClient(http) // OpenAI, OpenRouter, Groq, Ollama, LM Studio, vLLM…
    }

    internal fun validateEndpoint(settings: AppSettings) {
        val url = settings.baseUrl.toHttpUrlOrNull()
            ?: throw IOException("Invalid base URL. Use an http or https URL.")
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) {
            throw IOException("Base URL must not contain credentials, a query, or a fragment.")
        }
        if (!url.isHttps && (settings.provider != Provider.CUSTOM || settings.apiKey.isNotBlank())) {
            throw IOException("HTTPS is required for provider endpoints and API keys. A keyless custom server may use HTTP.")
        }
    }

    internal fun bodyString(resp: okhttp3.Response): String = try {
        resp.body?.string().orEmpty()
    } catch (t: Throwable) {
        ""
    }

    internal fun httpError(code: Int, body: String): IOException {
        val msg = try {
            JSONObject(body).optJSONObject("error")?.optString("message") ?: body.take(300)
        } catch (t: Throwable) {
            body.take(300)
        }
        return IOException("HTTP $code: $msg")
    }
}

// ---------------------------------------------------------------------------------------------
// OpenAI-compatible: POST {base}/chat/completions, `data:` SSE lines ending with [DONE]
// ---------------------------------------------------------------------------------------------
class OpenAiCompatClient(private val http: OkHttpClient) : LlmClient {

    @Volatile
    private var call: Call? = null

    override suspend fun stream(
        settings: AppSettings,
        system: String,
        messages: List<LlmMessage>,
        onDelta: (String) -> Unit,
        onReasoning: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        LlmClients.validateEndpoint(settings)
        val url = settings.baseUrl.trimEnd('/') + "/chat/completions"
        val payload = JSONObject().apply {
            put("model", settings.model)
            put("stream", true)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", system))
                messages.forEach { m ->
                    put(JSONObject().apply {
                        put("role", m.role)
                        if (m.imageB64 != null) {
                            put("content", JSONArray().apply {
                                put(JSONObject().put("type", "text").put("text", m.text))
                                put(
                                    JSONObject().put("type", "image_url").put(
                                        "image_url",
                                        JSONObject().put("url", "data:image/jpeg;base64,${m.imageB64}")
                                    )
                                )
                            })
                        } else {
                            put("content", m.text)
                        }
                    })
                }
            })
        }
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${settings.apiKey}")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        val c = http.newCall(req)
        call = c
        c.execute().use { resp ->
            if (!resp.isSuccessful) throw LlmClients.httpError(resp.code, LlmClients.bodyString(resp))
            val source = resp.body?.source() ?: throw IOException("empty response body")
            while (isActive) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.substring(5).trim()
                if (data.isEmpty()) continue
                if (data == "[DONE]") break
                val obj = try {
                    JSONObject(data)
                } catch (t: Throwable) {
                    continue
                }
                if (obj.has("error")) {
                    val err = obj.optJSONObject("error")
                    throw IOException(err?.optString("message") ?: "provider error")
                }
                val delta = obj.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
                if (delta != null) {
                    // Groq GPT-OSS / OpenAI-style reasoning streams.
                    val reasoning = delta.optString("reasoning_content")
                        .ifBlank { delta.optString("reasoning") }
                    if (reasoning.isNotEmpty()) onReasoning(reasoning)
                    val text = delta.optString("content")
                    if (text.isNotEmpty()) onDelta(text)
                }
            }
        }
        call = null
    }

    override fun cancel() {
        call?.cancel()
    }

    override suspend fun test(settings: AppSettings): String = withContext(Dispatchers.IO) {
        LlmClients.validateEndpoint(settings)
        val url = settings.baseUrl.trimEnd('/') + "/chat/completions"
        val payload = JSONObject()
            .put("model", settings.model)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Reply with the single word: pong")))
            .toString()
            .toRequestBody(JSON_MEDIA)
        val req = Request.Builder().url(url)
            .addHeader("Authorization", "Bearer ${settings.apiKey}")
            .post(payload)
            .build()
        http.newCall(req).execute().use { resp ->
            val body = LlmClients.bodyString(resp)
            if (!resp.isSuccessful) throw LlmClients.httpError(resp.code, body)
            val content = JSONObject(body)
                .optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
                ?.trim().orEmpty()
            content.ifBlank { "OK" }.take(80)
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json".toMediaType()
    }
}

// ---------------------------------------------------------------------------------------------
// Anthropic Messages API: POST {base}/v1/messages, `event:`/`data:` SSE
// ---------------------------------------------------------------------------------------------
class AnthropicClient(private val http: OkHttpClient) : LlmClient {

    @Volatile
    private var call: Call? = null

    private fun endpoint(base: String): String {
        val b = base.trimEnd('/')
        return if (b.endsWith("/v1")) "$b/messages" else "$b/v1/messages"
    }

    override suspend fun stream(
        settings: AppSettings,
        system: String,
        messages: List<LlmMessage>,
        onDelta: (String) -> Unit,
        onReasoning: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        LlmClients.validateEndpoint(settings)
        val payload = JSONObject().apply {
            put("model", settings.model)
            put("max_tokens", 4096)
            put("system", system)
            put("messages", JSONArray().apply {
                messages.forEach { m ->
                    put(JSONObject().apply {
                        put("role", m.role)
                        put("content", JSONArray().apply {
                            if (m.imageB64 != null) {
                                put(
                                    JSONObject().put("type", "image").put(
                                        "source",
                                        JSONObject()
                                            .put("type", "base64")
                                            .put("media_type", "image/jpeg")
                                            .put("data", m.imageB64)
                                    )
                                )
                            }
                            put(JSONObject().put("type", "text").put("text", m.text))
                        })
                    })
                }
            })
        }
        val req = Request.Builder()
            .url(endpoint(settings.baseUrl))
            .addHeader("x-api-key", settings.apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        val c = http.newCall(req)
        call = c
        c.execute().use { resp ->
            if (!resp.isSuccessful) throw LlmClients.httpError(resp.code, LlmClients.bodyString(resp))
            val source = resp.body?.source() ?: throw IOException("empty response body")
            while (isActive) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.substring(5).trim()
                if (data.isEmpty()) continue
                val obj = try {
                    JSONObject(data)
                } catch (t: Throwable) {
                    continue
                }
                when (obj.optString("type")) {
                    "content_block_delta" -> {
                        val delta = obj.optJSONObject("delta")
                        when (delta?.optString("type")) {
                            "text_delta" -> {
                                val text = delta.optString("text")
                                if (text.isNotEmpty()) onDelta(text)
                            }
                            "thinking_delta" -> {
                                val thinking = delta.optString("thinking")
                                if (thinking.isNotEmpty()) onReasoning(thinking)
                            }
                        }
                    }
                    "error" -> throw IOException(
                        obj.optJSONObject("error")?.optString("message") ?: "provider error"
                    )
                    "message_stop" -> break
                }
            }
        }
        call = null
    }

    override fun cancel() {
        call?.cancel()
    }

    override suspend fun test(settings: AppSettings): String = withContext(Dispatchers.IO) {
        LlmClients.validateEndpoint(settings)
        val payload = JSONObject()
            .put("model", settings.model)
            .put("max_tokens", 16)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Reply with the single word: pong")))
            .toString()
            .toRequestBody(JSON_MEDIA)
        val req = Request.Builder().url(endpoint(settings.baseUrl))
            .addHeader("x-api-key", settings.apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .post(payload)
            .build()
        http.newCall(req).execute().use { resp ->
            val body = LlmClients.bodyString(resp)
            if (!resp.isSuccessful) throw LlmClients.httpError(resp.code, body)
            val content = JSONObject(body)
                .optJSONArray("content")?.optJSONObject(0)?.optString("text")?.trim().orEmpty()
            content.ifBlank { "OK" }.take(80)
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json".toMediaType()
    }
}

// ---------------------------------------------------------------------------------------------
// Google Gemini: POST {base}/models/{model}:streamGenerateContent (key in header)
// ---------------------------------------------------------------------------------------------
class GeminiClient(private val http: OkHttpClient) : LlmClient {

    @Volatile
    private var call: Call? = null

    private fun modelPath(settings: AppSettings): String =
        settings.model.removePrefix("models/")

    private fun endpoint(settings: AppSettings, streaming: Boolean): String {
        val base = settings.baseUrl.trimEnd('/')
        val method = if (streaming) "streamGenerateContent?alt=sse" else "generateContent"
        return "$base/models/${modelPath(settings)}:$method"
    }

    private fun body(settings: AppSettings, system: String, messages: List<LlmMessage>): JSONObject =
        JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            put("contents", JSONArray().apply {
                messages.forEach { m ->
                    put(JSONObject().apply {
                        put("role", if (m.role == "assistant") "model" else "user")
                        put("parts", JSONArray().apply {
                            if (m.imageB64 != null) {
                                put(
                                    JSONObject().put("inline_data", JSONObject()
                                        .put("mime_type", "image/jpeg")
                                        .put("data", m.imageB64))
                                )
                            }
                            put(JSONObject().put("text", m.text))
                        })
                    })
                }
            })
        }

    override suspend fun stream(
        settings: AppSettings,
        system: String,
        messages: List<LlmMessage>,
        onDelta: (String) -> Unit,
        onReasoning: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        LlmClients.validateEndpoint(settings)
        val payload = body(settings, system, messages).toString().toRequestBody(JSON_MEDIA)
        val req = Request.Builder().url(endpoint(settings, streaming = true)).addHeader("x-goog-api-key", settings.apiKey).post(payload).build()

        val c = http.newCall(req)
        call = c
        c.execute().use { resp ->
            if (!resp.isSuccessful) throw LlmClients.httpError(resp.code, LlmClients.bodyString(resp))
            val source = resp.body?.source() ?: throw IOException("empty response body")
            while (isActive) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.substring(5).trim()
                if (data.isEmpty()) continue
                val obj = try {
                    JSONObject(data)
                } catch (t: Throwable) {
                    continue
                }
                if (obj.has("error")) {
                    throw IOException(obj.optJSONObject("error")?.optString("message") ?: "provider error")
                }
                val feedback = obj.optJSONObject("promptFeedback")
                if (feedback?.optString("blockReason").isNullOrBlank() != true) {
                    throw IOException("request blocked: ${feedback?.optString("blockReason")}")
                }
                val parts = obj.optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts") ?: continue
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val t = part.optString("text")
                    if (t.isEmpty()) continue
                    // Gemini marks its thinking parts with "thought": true.
                    if (part.optBoolean("thought", false)) onReasoning(t) else onDelta(t)
                }
            }
        }
        call = null
    }

    override fun cancel() {
        call?.cancel()
    }

    override suspend fun test(settings: AppSettings): String = withContext(Dispatchers.IO) {
        LlmClients.validateEndpoint(settings)
        val payload = body(
            settings,
            system = "",
            messages = listOf(LlmMessage("user", "Reply with the single word: pong"))
        ).toString().toRequestBody(JSON_MEDIA)
        val req = Request.Builder().url(endpoint(settings, streaming = false)).addHeader("x-goog-api-key", settings.apiKey).post(payload).build()
        http.newCall(req).execute().use { resp ->
            val bodyStr = LlmClients.bodyString(resp)
            if (!resp.isSuccessful) throw LlmClients.httpError(resp.code, bodyStr)
            val text = JSONObject(bodyStr)
                .optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")
                ?.optJSONObject(0)?.optString("text")?.trim().orEmpty()
            text.ifBlank { "OK" }.take(80)
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json".toMediaType()
    }
}
